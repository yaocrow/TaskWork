package com.taskwork.agent

import com.taskwork.phone.AccessibilityController
import com.taskwork.phone.StaleScreenException
import com.taskwork.phone.actuator.ActionMethod
import com.taskwork.phone.model.ElementKey
import com.taskwork.phone.actuator.ActionResult
import com.taskwork.phone.model.ScrollDirection
import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.vision.ImageScaling
import com.taskwork.phone.vision.ScreenObservation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * One action plus the identity of the element it targets *in the observation the model saw*.
 *
 * A batch is planned against one snapshot. Between two actions the screen may change, so a
 * numeric id is no longer trustworthy; [targetKey] lets the device layer re-find the same
 * widget by view id / label / class before acting, instead of tapping whatever now happens
 * to own that number.
 */
data class PlannedAction(
    val action: AgentAction,
    val targetKey: ElementKey? = null,
    /**
     * Foreground package captured when the batch was planned. Later actions are refused if
     * the app changed underneath them, even when a lookalike element exists in the new app.
     */
    val targetPackage: String? = null
)

/**
 * The seam between the loop and the device. The loop talks only to this interface, so a fake
 * environment can drive the whole state machine in unit tests without Android.
 */
interface AgentEnvironment {
    suspend fun beginTask(label: String)

    /**
     * Reads the current screen.
     *
     * [includeScreenshot] is the loop decision for this step. The production environment
     * still ANDs it with the user policy and the model vision capability, so a bug in the
     * loop can never upload an image the user disabled.
     */
    suspend fun observe(
        includeScreenshot: Boolean = false,
        /** Force the local OCR pass even when the accessibility tree looks text-rich. */
        forceOcr: Boolean = false
    ): AgentObservation
    suspend fun execute(action: AgentAction): ActionResult

    /**
     * Executes one model reply containing up to [AgentActionParser.MAX_BATCH_ACTIONS] actions.
     * Stops at the first failure so the caller can feed the partial result back instead of
     * firing the rest against a screen that no longer matches the plan.
     *
     * The default implementation is plain per-action execution, which is what the unit-test
     * fakes rely on; the production environment overrides it with key-based re-location.
     */
    suspend fun executeBatch(
        steps: List<PlannedAction>,
        /** Checked before each action so a pause requested mid-batch stops at a safe boundary. */
        beforeEach: suspend () -> Unit = {}
    ): List<ActionResult> {
        if (steps.isEmpty()) return emptyList()
        val results = ArrayList<ActionResult>(steps.size)
        for (step in steps) {
            beforeEach()
            val result = execute(step.action)
            results += result
            if (!result.success) break
        }
        return results
    }

    /** Reserves one model request against the API budget; null when allowed. */
    suspend fun acquireApiRequest(): String?

    /** Releases the exclusive device session. Always called, including on failure. */
    suspend fun finishTask() = Unit
}

/** Raised when another task or self-test already owns the accessibility controller. */
class AgentRunBusyException(message: String) : IllegalStateException(message)

/**
 * Decides whether a screenshot may leave the device for a given run. Kept as a narrow seam so
 * the production policy (user opt-in, default off) can be replaced by a fake in tests.
 */
fun interface VisionUploadPolicy {
    suspend fun isUploadEnabled(): Boolean
}

/**
 * Whether the on-device OCR pass may run. Read once per observation so the user's switch takes
 * effect on the next step without restarting the task.
 */
fun interface OcrEnabledPolicy {
    suspend fun isEnabled(): Boolean
}

/**
 * Production environment backed by the real [AccessibilityController]. Every screen-touching
 * action therefore goes through the controller and its SafetyGate; the loop cannot bypass it.
 */
class ControllerEnvironment(
    private val controller: AccessibilityController,
    private val uploadPolicy: VisionUploadPolicy,
    private val limitSource: TaskLimitSource,
    /** On-device OCR switch; disabled by default so old wiring keeps its exact behaviour. */
    private val ocrPolicy: OcrEnabledPolicy = OcrEnabledPolicy { false },
    /**
     * When the active model has no image input capability, screenshots are never captured:
     * paying the encode + upload cost for an image the model cannot read is pure waste, and
     * sending it to a text-only endpoint fails outright on strict servers.
     */
    private val modelSupportsVision: Boolean = true,
    /** Long edge cap for the screenshot sent to the model (provider capability, may be null). */
    private val visionMaxEdge: Int? = null,
    /** Local masked-screenshot archive; null in tests and direct constructions. */
    private val evidenceStore: TaskEvidenceStore? = null,
    /** Task-record id (or run id fallback) used as the evidence directory key. */
    private val evidenceTaskKey: Long = 0L
) : AgentEnvironment {

    private companion object {
        /** Target errors that are worth one local re-locate/scroll retry. */
        val RECOVERABLE_TARGET_ERRORS = setOf("ELEMENT_NOT_FOUND", "NODE_UNAVAILABLE")

        /** Upper bound on automatic recovery attempts for one model batch. */
        const val MAX_RECOVERIES = 2

        /** A read-only observation may be retried when the page is still transitioning. */
        const val MAX_STALE_OBSERVE_RETRIES = 2
        const val STALE_OBSERVE_RETRY_DELAY_MS = 700L
    }

    /**
     * True only while this environment owns the controller session. This matters because
     * [AgentEnvironment.finishTask] is called from a `finally` block even when acquiring the
     * session failed; releasing an unrelated self-test/run in that case would be a race.
     */
    @Volatile
    private var holdsRun = false

    /** Foreground package of the previous observation, used to probe protected windows once. */
    private var lastObservedPackage: String? = null

    override suspend fun beginTask(label: String) {
        if (!controller.beginRun(label)) {
            throw AgentRunBusyException("已有手机操控任务在运行，请先停止它")
        }
        holdsRun = true
        try {
            // Apply the user's configured caps for this run. A read failure falls back to safe
            // defaults rather than silently leaving the hard ceiling in place.
            val limits = try {
                limitSource.limits()
            } catch (e: CancellationException) {
                // Never turn cancellation into a fallback: the run is being stopped.
                throw e
            } catch (e: Exception) {
                TaskLimits.FALLBACK
            }
            val effectiveLimits = HomeworkBudgetPolicy.effective(label, limits)
            controller.safetyGate.budget.configure(effectiveLimits.maxSteps, effectiveLimits.maxApiRequests)
        } catch (t: Throwable) {
            // The session was acquired but initialization failed, so release only our own
            // acquisition. A subsequent finishTask() is then a harmless no-op.
            holdsRun = false
            controller.endRun()
            throw t
        }
    }

    override suspend fun observe(includeScreenshot: Boolean, forceOcr: Boolean): AgentObservation {
        // Honour the opt-in switch at the source: when upload is off (or this step only needs
        // the tree) we do not encode a JPEG at all, so no image payload is ever produced.
        val policyAllows = try {
            uploadPolicy.isUploadEnabled()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        val ocrAllowed = try {
            ocrPolicy.isEnabled()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        val wantImage = includeScreenshot && modelSupportsVision && policyAllows
        val edge = visionMaxEdge?.takeIf { it > 0 } ?: ImageScaling.DEFAULT_MAX_EDGE

        // FLAG_SECURE can only be detected by attempting a capture. Do it once per app switch
        // instead of every step, and let the same capture serve OCR when OCR is needed. This
        // keeps the "pause on protected window" guard without paying for two screenshots.
        val packageNow = controller.latest?.foregroundPackage
        val probeSecure = !wantImage &&
            (policyAllows && modelSupportsVision || ocrAllowed) &&
            packageNow != lastObservedPackage

        var observation: ScreenObservation? = null
        var staleAttempts = 0
        while (observation == null) {
            try {
                observation = controller.observe(
                    captureImage = wantImage,
                    maxEdge = edge,
                    ocr = ocrAllowed,
                    forceOcr = forceOcr,
                    probeSecure = probeSecure
                )
            } catch (e: StaleScreenException) {
                if (++staleAttempts > MAX_STALE_OBSERVE_RETRIES) throw e
                // A cold app launch or a page transition can outlive one observation. This
                // retry is read-only and bounded; actions are never replayed here.
                delay(STALE_OBSERVE_RETRY_DELAY_MS)
            }
        }
        val obs = checkNotNull(observation)
        if (probeSecure) lastObservedPackage = obs.snapshot.foregroundPackage

        val imageBase64 = if (wantImage) obs.capture?.jpegBase64 else null
        val foregroundPackage = obs.snapshot.foregroundPackage
        if (imageBase64 != null && evidenceStore != null && evidenceTaskKey > 0L &&
            foregroundPackage != "com.taskwork"
        ) {
            // Archive the exact masked payload the model received. Disk work is off the main
            // thread and best effort: evidence storage must never fail an agent run.
            // A frame of TaskWork itself is never task evidence: it would put the chat UI
            // inside the chat UI's preview, and it would hide the last real screen as soon
            // as the user returns to the app.
            withContext(Dispatchers.IO) {
                runCatching {
                    evidenceStore.save(evidenceTaskKey, obs.observationId, imageBase64)
                }
            }
        }
        return AgentObservation(
            generation = obs.observationId,
            foregroundPackage = obs.snapshot.foregroundPackage,
            snapshot = obs.snapshot,
            imageBase64 = imageBase64,
            secureWindow = obs.secureWindow,
            hasVision = wantImage && obs.hasVision && imageBase64 != null,
            ocr = obs.ocr,
            deviceContext = runCatching { controller.readDeviceContext() }.getOrNull()
        )
    }
    override suspend fun executeBatch(
        steps: List<PlannedAction>,
        beforeEach: suspend () -> Unit
    ): List<ActionResult> {
        if (steps.isEmpty()) return emptyList()
        val results = ArrayList<ActionResult>(steps.size)
        var recoveries = 0
        for ((index, step) in steps.withIndex()) {
            beforeEach()
            // A paused task may resume after the system unbound/rebound the accessibility
            // service. The observe path already waits, but a resumed batch can go straight
            // into an action, so the same bounded wait belongs here too.
            controller.awaitServiceReady()
            // If an earlier action switched apps, stop before a coordinate/gesture action too.
            // Key-addressed actions are checked again against the fresh tree inside the
            // controller, but a tap/swipe has no element identity to verify.
            if (index > 0 && step.targetPackage != null) {
                val currentPackage = controller.latest?.foregroundPackage
                if (currentPackage != null && currentPackage != step.targetPackage) {
                    results += ActionResult(
                        success = false,
                        method = ActionMethod.NONE,
                        message = "批量动作执行期间前台应用已切换，剩余动作未执行，请重新读屏",
                        durationMs = 0,
                        foregroundPackage = currentPackage,
                        needsRefresh = false,
                        errorCode = "SCREEN_CHANGED"
                    )
                    break
                }
            }
            var result = runStep(step, index)
            if (!result.success && result.errorCode in RECOVERABLE_TARGET_ERRORS &&
                recoveries < MAX_RECOVERIES
            ) {
                recoveries++
                result = recoverMissingTarget(step) ?: result
            }
            results += result
            if (!result.success) break
        }
        return results
    }

    /**
     * The first action can use the numeric id from the observation that produced the plan:
     * latestSnapshot is that same snapshot, so re-capturing before it would add a full UI
     * traversal to every round. Later actions are addressed by ElementKey because the first
     * one may already have changed the tree.
     */
    private suspend fun runStep(
        step: PlannedAction,
        index: Int,
        forceByKey: Boolean = false
    ): ActionResult {
        val key = step.targetKey
        if (key == null || (!forceByKey && index == 0)) return execute(step.action)
        val expectedPackage = step.targetPackage
        return when (val action = step.action) {
            is AgentAction.Click -> controller.clickByKey(key, expectedPackage)
            is AgentAction.LongPress -> controller.longPressByKey(key, expectedPackage)
            is AgentAction.InputText ->
                controller.inputTextByKey(key, action.text, expectedPackage)
            is AgentAction.Scroll -> controller.scrollByKey(key, action.direction, expectedPackage)
            else -> execute(action)
        }
    }

    /**
     * One cheap local recovery for a stale target. A whole model round trip (1-3s) is far more
     * expensive than a fresh tree read plus one retry, and list rows that scrolled out of view
     * are the most common cause of ELEMENT_NOT_FOUND.
     *
     * Bounded by [MAX_RECOVERIES] per batch. Returns null when recovery was not possible, so
     * the caller keeps the original, truthful failure.
     */
    private suspend fun recoverMissingTarget(step: PlannedAction): ActionResult? {
        if (step.targetKey == null) return null
        try {
            controller.observe(captureImage = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The normal re-location below still gets a chance to report a truthful device error.
        }
        val reLocated = runStep(step, index = 1, forceByKey = true)
        if (reLocated.success) {
            return reLocated.copy(message = "界面刷新后已自动重试成功：${reLocated.message}")
        }
        val snapshot = controller.latest ?: return reLocated
        val container = ScrollRecovery.chooseContainer(snapshot) ?: return reLocated
        val scrolled = controller.scrollElement(container.elementId, ScrollDirection.DOWN)
        if (!scrolled.success) return reLocated
        val afterScroll = runStep(step, index = 1, forceByKey = true)
        if (afterScroll.success) {
            return afterScroll.copy(
                message = "目标原本不在视野内，已自动向下滚动并重试成功：${afterScroll.message}"
            )
        }
        return afterScroll.copy(
            message = "${afterScroll.message}（已自动滚动查找仍未找到，目标可能在其他页面）"
        )
    }

    override suspend fun acquireApiRequest(): String? =
        controller.safetyGate.budget.acquireApiRequest()

    override suspend fun finishTask() {
        if (!holdsRun) return
        holdsRun = false
        controller.endRun()
    }

    override suspend fun execute(action: AgentAction): ActionResult = when (action) {
        is AgentAction.Click -> controller.clickElement(
            action.elementId,
            // Only planner-labelled semantic targets skip synthetic touch. Applying
            // ACTION_CLICK to every numbered element kept Compose counters stale: the
            // handler ran, but the accessibility node cache was not invalidated for tens
            // of seconds, so the next observation showed the pre-click label and the
            // model clicked a second time. A real touch produces the normal event path.
            preferNodeAction = action.semantic
        )
        is AgentAction.LongPress -> controller.longPressElement(action.elementId)
        is AgentAction.InputText -> controller.inputText(action.elementId, action.text)
        is AgentAction.InputTextAt -> controller.inputTextAt(action.x, action.y, action.text)
        is AgentAction.PressEnter -> controller.pressEnter()
        is AgentAction.Scroll -> controller.scrollElement(action.elementId, action.direction)
        is AgentAction.ScrollToText -> scrollToText(action)
        is AgentAction.Tap -> controller.tapAt(action.x, action.y)
        is AgentAction.TapText -> ActionResult(
            success = false,
            method = ActionMethod.NONE,
            message = "当前屏幕没有找到文字「${action.text.take(40)}」；请先 look/scroll 查看，" +
                "或改用元素编号/tap_point；不要重复同一文字",
            durationMs = 0,
            foregroundPackage = controller.latest?.foregroundPackage,
            needsRefresh = true,
            errorCode = "TEXT_TARGET_NOT_FOUND"
        )
        is AgentAction.LongPressCoord -> controller.longPressAt(action.x, action.y)
        is AgentAction.Swipe -> controller.swipe(
            action.x1, action.y1, action.x2, action.y2, action.durationMs
        )
        is AgentAction.OpenApp -> controller.openApp(action.name)
        is AgentAction.Back -> controller.back()
        is AgentAction.SystemNav -> controller.systemNav(action.target)
        is AgentAction.Wait -> {
            delay(action.ms)
            ActionResult(
                success = true,
                method = ActionMethod.NONE,
                message = "等待 ${action.ms}ms",
                durationMs = action.ms,
                foregroundPackage = controller.latest?.foregroundPackage,
                needsRefresh = false
            )
        }
        // Look is handled by the loop before it reaches execution: it only requests that the
        // next observation carries an image and never touches the device.
        is AgentAction.Look -> ActionResult(
            success = true,
            method = ActionMethod.NONE,
            message = "已请求屏幕截图，下一步提供",
            durationMs = 0,
            foregroundPackage = controller.latest?.foregroundPackage,
            needsRefresh = false
        )
        // NoteAnswer is recorded by the loop and never touches the device. This branch keeps
        // the sealed type total for direct callers such as tests.
        is AgentAction.NoteAnswer -> ActionResult(
            success = true,
            method = ActionMethod.NONE,
            message = "已记录答案",
            durationMs = 0,
            foregroundPackage = controller.latest?.foregroundPackage,
            needsRefresh = false
        )
        // Finish is handled by the loop before it reaches execution.
        is AgentAction.Finish -> ActionResult(
            success = true,
            method = ActionMethod.NONE,
            message = action.message,
            durationMs = 0,
            foregroundPackage = controller.latest?.foregroundPackage,
            needsRefresh = false
        )
    }

    /**
     * Finds a scrollable container, moves it in small vertical steps, and checks the visible
     * labels after every step. This is deliberately local: the model only names the text, and
     * the device layer decides how far to move and when to stop. It avoids the long-list
     * failure where one ACTION_SCROLL_FORWARD jumps past the target row.
     */
    private suspend fun scrollToText(action: AgentAction.ScrollToText): ActionResult {
        val text = action.text.trim()
        if (text.isEmpty()) {
            return ActionResult(
                success = false,
                method = ActionMethod.NONE,
                message = "scroll_to_text 没有要查找的文字",
                durationMs = 0,
                foregroundPackage = controller.latest?.foregroundPackage,
                needsRefresh = false,
                errorCode = "TEXT_TARGET_NOT_FOUND"
            )
        }
        val started = System.currentTimeMillis()
        var lastForeground: String? = controller.latest?.foregroundPackage

        // One accessibility read per probe: the previous loop observed once to resolve the
        // target and then observed again to find the scroll container, doubling the tree
        // walk before every swipe. Keep the same observation for both decisions.
        data class Probe(val observation: AgentObservation, val found: Boolean)

        suspend fun probe(): Probe {
            val observation = observe(includeScreenshot = false)
            lastForeground = observation.foregroundPackage
            val found = TextTargetResolver.resolve(
                observation = observation,
                query = text,
                index = action.index
            ) != null
            return Probe(observation, found)
        }

        probe().let { initial ->
            if (initial.found) {
                return ActionResult(
                    success = true,
                    method = ActionMethod.NONE,
                    message = "目标「${text.take(40)}」已在屏幕上",
                    durationMs = System.currentTimeMillis() - started,
                    foregroundPackage = initial.observation.foregroundPackage,
                    needsRefresh = true
                )
            }
        }

        val primary = if (action.direction == ScrollDirection.UP ||
            action.direction == ScrollDirection.BACKWARD
        ) {
            ScrollDirection.UP
        } else {
            ScrollDirection.DOWN
        }
        val opposite = if (primary == ScrollDirection.UP) ScrollDirection.DOWN else ScrollDirection.UP
        // A named target can be above or below the current viewport. The model's direction is
        // only a hint; a one-direction-only search is how a field just above the fold gets
        // "not found" and then the agent scrolls away from it forever.
        for (direction in listOf(primary, opposite)) {
            repeat(action.maxSwipes) {
                val current = probe()
                if (current.found) {
                    return ActionResult(
                        success = true,
                        method = ActionMethod.NONE,
                        message = "已滚动到「${text.take(40)}」，目标已出现在屏幕上",
                        durationMs = System.currentTimeMillis() - started,
                        foregroundPackage = current.observation.foregroundPackage,
                        needsRefresh = true
                    )
                }
                val snapshot = current.observation.snapshot
                var container: ScreenNode? = null
                if (snapshot != null) {
                    val display = snapshot.displayBounds
                    for (node in snapshot.flatNodes) {
                        val visible = !node.bounds.isEmpty &&
                            !node.bounds.intersect(display).isEmpty
                        val bigEnough = node.bounds.height >= display.height / 5
                        if (node.scrollable && visible && bigEnough &&
                            (container == null || node.bounds.area > container!!.bounds.area)
                        ) {
                            container = node
                        }
                    }
                }
                if (container == null) {
                    return ActionResult(
                        success = false,
                        method = ActionMethod.NONE,
                        message = "当前页面没有可滚动容器，无法继续查找「${text.take(40)}」",
                        durationMs = System.currentTimeMillis() - started,
                        foregroundPackage = lastForeground,
                        needsRefresh = true,
                        errorCode = "NOT_SCROLLABLE"
                    )
                }
                val bounds = container.bounds
                val x = bounds.centerX
                val fromY: Int
                val toY: Int
                if (direction == ScrollDirection.UP) {
                    fromY = bounds.top + bounds.height / 4
                    toY = bounds.bottom - bounds.height / 4
                } else {
                    fromY = bounds.bottom - bounds.height / 4
                    toY = bounds.top + bounds.height / 4
                }
                val moved = controller.swipe(x, fromY, x, toY, 350)
                if (!moved.success) return moved
                // 250ms is enough for the list to settle on the emulator; the old 350ms
                // added a full extra second across two swipes without improving hit rate.
                delay(250)
            }
        }
        probe().let { final ->
            if (final.found) {
                return ActionResult(
                    success = true,
                    method = ActionMethod.NONE,
                    message = "已滚动到「${text.take(40)}」，目标已出现在屏幕上",
                    durationMs = System.currentTimeMillis() - started,
                    foregroundPackage = final.observation.foregroundPackage,
                    needsRefresh = true
                )
            }
        }
        return ActionResult(
            success = false,
            method = ActionMethod.NONE,
            message = "上下两个方向各滚动 ${action.maxSwipes} 次后仍未找到「${text.take(40)}」",
            durationMs = System.currentTimeMillis() - started,
            foregroundPackage = lastForeground,
            needsRefresh = true,
            errorCode = "TEXT_TARGET_NOT_FOUND"
        )
    }

}



