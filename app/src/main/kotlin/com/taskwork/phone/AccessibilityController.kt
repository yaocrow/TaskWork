package com.taskwork.phone

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.taskwork.phone.model.DeviceContext
import com.taskwork.phone.model.SystemNavTarget
import com.taskwork.phone.accessibility.AccessibilityBridge
import com.taskwork.phone.accessibility.TaskWorkAccessibilityService
import com.taskwork.phone.actuator.ActionMethod
import com.taskwork.phone.actuator.ActionResult
import com.taskwork.phone.actuator.PhoneActuator
import com.taskwork.phone.capture.ActionSettlePolicy
import com.taskwork.phone.capture.ContentChangeAwaiter
import com.taskwork.phone.capture.ContentChangeOutcome
import com.taskwork.phone.capture.ContentChangePolicy
import com.taskwork.phone.capture.ContentSignature
import com.taskwork.phone.capture.PageContext
import com.taskwork.phone.capture.StabilityAwaiter
import com.taskwork.phone.capture.ObservationConsistency
import com.taskwork.phone.capture.ElementMatcher
import com.taskwork.phone.capture.StabilityOutcome
import com.taskwork.phone.capture.StabilityPolicy
import com.taskwork.phone.capture.UiTreeReader
import com.taskwork.phone.model.ElementKey
import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.model.ScrollContainerPicker
import com.taskwork.safety.ActionRisk
import com.taskwork.safety.RiskAssessment
import com.taskwork.safety.RiskLevel
import com.taskwork.safety.SafetyDecision
import com.taskwork.safety.SafetyGate
import com.taskwork.phone.ocr.OcrLimits
import com.taskwork.phone.ocr.OcrObservation
import com.taskwork.phone.ocr.OcrRecognizer
import com.taskwork.phone.ocr.OcrTrigger
import com.taskwork.phone.vision.ImageScaling
import com.taskwork.phone.vision.PrivacyMask
import com.taskwork.phone.vision.ScreenCapture
import com.taskwork.phone.vision.ScreenObservation
import com.taskwork.phone.vision.ScreenshotCapture
import com.taskwork.phone.stream.ScreenStreamBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Raised when the accessibility service is not connected. */
class AccessibilityNotConnectedException :
    IllegalStateException("无障碍服务未连接，无法读取或操控屏幕")

/** Raised when the caller references an element from a screen that is no longer current. */
class StaleScreenException(message: String = "屏幕已过期，请重新读取后再操作") :
    IllegalStateException(message)

/**
 * High-level orchestration facade. One element operation is a single closed loop:
 * fresh capture -> best-match element -> act -> await stability -> refresh snapshot.
 *
 * Exactly one device session may run at a time (an agent task or a self-test). [beginRun]
 * enforces that, so a settings-page self-test cannot reset a running task's budget or
 * steal its screen.
 *
 * All platform calls are forced onto the main thread; stability polling is event-driven
 * (accessibility structure revision), never a full tree re-read.
 */
class AccessibilityController(
    val safetyGate: SafetyGate = SafetyGate(),
    /** On-device OCR; null keeps the controller tree-only (used by tests and old callers). */
    private val ocrRecognizer: OcrRecognizer? = null
) {

    private val generation = AtomicLong(0)
    private val runActive = AtomicBoolean(false)

    @Volatile
    private var latestSnapshot: ScreenSnapshot? = null

    /**
     * Tree and image captured at a known structure revision. Both are only valid while the
     * revision is unchanged and the entry is younger than [OBSERVE_CACHE_WINDOW_MS].
     */
    private class CachedTree(
        val version: Long,
        val atUptime: Long,
        val snapshot: ScreenSnapshot
    )

    private class CachedImage(
        val version: Long,
        val atUptime: Long,
        val maxEdge: Int,
        val observation: ScreenObservation,
        /** Null when this frame was cached before OCR ran. */
        val ocr: OcrObservation? = null
    )

    @Volatile
    private var cachedTree: CachedTree? = null

    @Volatile
    private var cachedImage: CachedImage? = null

    /**
     * Last click whose post-action tree was unchanged. A second click on the exact same control
     * within ten seconds is suppressed: the handler already ran, and the stale tree is the only
     * reason the model is asking again.
     */
    private val clickRepeatGuard = ClickRepeatGuard()

    /**
     * Wall-clock of the last action that settled. A stream frame older than this must not be
     * handed to the model: it would show the pre-action screen and invite a duplicate action.
     */
    @Volatile
    private var lastActionAtUptime = 0L

    val latest: ScreenSnapshot? get() = latestSnapshot
    val isRunActive: Boolean get() = runActive.get()

    /** Claims the single device session. Returns false when another one owns it. */
    fun beginRun(label: String): Boolean {
        if (!runActive.compareAndSet(false, true)) return false
        val clickGuardEnabled = clickRepeatGuard.resetForTask(label)
        // Logging is evidence only; a local unit-test runtime has no android.util.Log.
        runCatching {
            Log.d(
                "TaskWorkPerf",
                "click_guard enabled=$clickGuardEnabled repeat_limit=${clickRepeatGuard.currentRepeatLimit} " +
                    "label=${label.take(40)}"
            )
        }
        safetyGate.budget.reset(label)
        return true
    }

    fun endRun() {
        runActive.set(false)
    }

    // ---- reading --------------------------------------------------------------------------------

    suspend fun captureSnapshot(): ScreenSnapshot = withContext(Dispatchers.Main.immediate) {
        val service = requireServiceReady()
        val versionBefore = AccessibilityBridge.structureVersion
        val cap = UiTreeReader.capture(service, generation.incrementAndGet())
        try {
            latestSnapshot = cap.snapshot
            cachedTree = CachedTree(versionBefore, SystemClock.uptimeMillis(), cap.snapshot)
            cap.snapshot
        } finally {
            cap.recycle()
        }
    }

    /**
     * Fused observation: UI tree + optional masked screenshot + optional local OCR of that
     * same frame.
     *
     * All three channels share one capture and one privacy mask, because a second screenshot
     * right after the first is rejected by the platform's screenshot throttle (650ms penalty).
     *
     * @param captureImage take a shot and encode a JPEG at [maxEdge] for the model.
     * @param ocr allow the local recogniser for this step. Whether it actually runs is
     *   decided by [OcrTrigger], so text-rich screens keep their low latency.
     * @param forceOcr run OCR even on a text-rich tree (used after the model asks to `look`).
     * @param probeSecure take one cheap capture purely to detect FLAG_SECURE without encoding
     *   a JPEG. Called once per foreground-app switch on text-only steps.
     */
    suspend fun observe(
        includeBitmap: Boolean = false,
        captureImage: Boolean = true,
        maxEdge: Int = ImageScaling.DEFAULT_MAX_EDGE,
        ocr: Boolean = false,
        forceOcr: Boolean = false,
        probeSecure: Boolean = false
    ): ScreenObservation = withContext(Dispatchers.Main.immediate) {
        // A package replace, UiAutomation hand-off (e.g. `uiautomator dump`) or system
        // rebind can leave the bridge empty for roughly one second. A task that happens to
        // observe in that window used to fail its first step with
        // AccessibilityNotConnectedException even though the service was already coming
        // back. Wait a bounded time for the live instance instead of turning a transient
        // rebind into a task failure.
        awaitServiceReconnect()
        repeat(MAX_OBSERVATION_ATTEMPTS) {
            // Live surfaces (maps/video/chat) can repaint forever. The wait uses only
            // structure-changing events, so background chrome cannot hold the target page
            // hostage; the tree cache still invalidates on those structural changes.
            val versionBeforeWait = AccessibilityBridge.structureVersion
            val treeStillFresh = cachedTree?.let {
                it.version == versionBeforeWait &&
                    SystemClock.uptimeMillis() - it.atUptime <= OBSERVE_CACHE_WINDOW_MS
            } == true
            // The previous observation already settled and the tree is still the same revision.
            // Polling for another debounce window would just add latency to a screen we are
            // about to reuse from cache anyway.
            if (!treeStillFresh) {
                awaitQuiet(abortAtStart = null, label = "observe")
            }
            val expectedPageVersion = AccessibilityBridge.pageVersion
            val candidate = try {
                observeOnce(
                    includeBitmap = includeBitmap,
                    captureImage = captureImage,
                    maxEdge = maxEdge,
                    ocr = ocr,
                    forceOcr = forceOcr,
                    probeSecure = probeSecure
                )
            } catch (e: AccessibilityNotConnectedException) {
                // The service can be torn down between the reconnect wait and the actual
                // tree read. Wait for the new instance and retry this observation instead
                // of surfacing a transient rebind as a task-level device error.
                Log.d("TaskWorkObserve", "service vanished during observe; retrying: ${e.message}")
                delay(SERVICE_RECONNECT_POLL_MS)
                return@repeat
            }
            val currentPageVersion = AccessibilityBridge.pageVersion
            val currentPackage = readCurrentForegroundPackage()
            if (ObservationConsistency.isPageCurrent(
                    expectedPageVersion = expectedPageVersion,
                    currentPageVersion = currentPageVersion,
                    expectedPackage = candidate.snapshot.foregroundPackage,
                    currentPackage = currentPackage
                )
            ) {
                return@withContext candidate
            }
            Log.d(
                "TaskWorkObserve",
                "stale page expected=$expectedPageVersion current=$currentPageVersion " +
                    "expectedPkg=${candidate.snapshot.foregroundPackage} currentPkg=$currentPackage"
            )
            // A suspended screenshot/OCR may describe a newer page than the tree and its masks.
            // Never expose that mixed observation to the model or to an upload path.
            candidate.capture?.bitmap?.recycle()
        }
        throw StaleScreenException("页面在读取期间持续变化，请重新读取屏幕")
    }

    private data class StreamFrame(val jpeg: ByteArray, val capturedAtUptime: Long)

    /**
     * P2.1 keyframe source. A frame older than [notBefore] by more than the tolerance is
     * skipped; the 5 fps service usually publishes a fresh one within a few hundred ms.
     * A static screen produces no new frames, so the newest recent frame is accepted as
     * the current picture rather than blocking every step on a needless screenshot.
     */
    private suspend fun awaitStreamFrame(
        notBefore: Long,
        allowOlder: Boolean = true,
        freshSince: Long? = null
    ): StreamFrame? {
        if (!ScreenStreamBus.running.value) return null
        val deadline = SystemClock.uptimeMillis() +
            if (freshSince != null) STREAM_FRAME_WAIT_FRESH_MS else STREAM_FRAME_WAIT_MS
        val earliest = when {
            freshSince != null -> freshSince
            allowOlder -> notBefore - STREAM_FRAME_TOLERANCE_MS
            else -> notBefore
        }
        while (true) {
            val jpeg = ScreenStreamBus.latestJpeg.value
            val at = ScreenStreamBus.latestJpegAtUptime.value
            if (jpeg != null && at > 0L && at >= earliest) {
                return StreamFrame(jpeg, at)
            }
            val now = SystemClock.uptimeMillis()
            if (now >= deadline) break
            delay(minOf(STREAM_FRAME_POLL_MS, deadline - now))
        }
        val jpeg = ScreenStreamBus.latestJpeg.value ?: return null
        val at = ScreenStreamBus.latestJpegAtUptime.value
        if (!ScreenStreamBus.running.value || at <= 0L || at < earliest) return null
        if (SystemClock.uptimeMillis() - at > STREAM_FRAME_MAX_AGE_MS) return null
        return StreamFrame(jpeg, at)
    }

    private suspend fun observeOnce(
        includeBitmap: Boolean,
        captureImage: Boolean,
        maxEdge: Int,
        ocr: Boolean,
        forceOcr: Boolean,
        probeSecure: Boolean
    ): ScreenObservation = withContext(Dispatchers.Main.immediate) {
        val service = requireServiceReady()
        val abortAtStart = AccessibilityBridge.currentAbortGeneration

        // Re-reading an unchanged tree is pure latency: a full traversal is tens to hundreds
        // of milliseconds of main-thread JNI work, and the structure revision only advances
        // on events that can change the tree.
        val versionNow = AccessibilityBridge.structureVersion
        val now = SystemClock.uptimeMillis()
        val reusedTree = cachedTree?.takeIf {
            it.version == versionNow && now - it.atUptime <= OBSERVE_CACHE_WINDOW_MS
        }
        val snapshot: ScreenSnapshot = if (reusedTree != null) {
            reusedTree.snapshot
        } else {
            val cap = UiTreeReader.capture(service, generation.incrementAndGet())
            try {
                cap.snapshot.also {
                    cachedTree = CachedTree(versionNow, SystemClock.uptimeMillis(), it)
                }
            } finally {
                cap.recycle()
            }
        }
        val previousPackage = latestSnapshot?.foregroundPackage
        latestSnapshot = snapshot

        val needOcr = ocr && (forceOcr || OcrTrigger.shouldRun(snapshot))
        // When the tree already labels the screen, the picture only adds layout/icon context.
        // A smaller edge cuts the screenshot encode + upload path without removing any text
        // the model can act on. Image-heavy/OCR screens keep the full requested edge.
        val captureEdge = if (captureImage && !needOcr && OcrTrigger.hasLegibleTree(snapshot)) {
            ImageScaling.textRichEdge(maxEdge)
        } else {
            maxEdge
        }
        if (!captureImage && !needOcr && !probeSecure) {
            return@withContext ScreenObservation(
                observationId = snapshot.generation,
                snapshot = snapshot,
                capture = null,
                capturedAtUptime = snapshot.capturedAtUptime
            )
        }

        // A shot taken for the same revision moments ago is still accurate. Bitmap previews
        // are never cached because the caller owns (and recycles) them.
        if (!includeBitmap) {
            val cached = cachedImage?.takeIf {
                it.version == versionNow && it.maxEdge == captureEdge &&
                    SystemClock.uptimeMillis() - it.atUptime <= OBSERVE_CACHE_WINDOW_MS &&
                    (!needOcr || it.ocr != null) &&
                    // A probe-only capture has geometry but no payload; it must never satisfy
                    // a step that actually wants an image for the model.
                    (!captureImage || it.observation.capture?.jpegBase64 != null)
            }
            if (cached != null) {
                return@withContext cached.observation.copy(ocr = cached.ocr ?: cached.observation.ocr)
            }
        }

        // One capture at the resolution this step actually needs: full OCR resolution when
        // OCR will run, the model's edge when only a picture is needed, 320px for a bare
        // FLAG_SECURE probe.
        val workingEdge = when {
            needOcr -> maxOf(maxEdge, OcrLimits.WORKING_MAX_EDGE)
            captureImage -> captureEdge
            else -> SECURE_PROBE_MAX_EDGE
        }
        val maskRegions = PrivacyMask.regionsOf(snapshot)
        val packageChanged = previousPackage != null &&
            previousPackage != snapshot.foregroundPackage
        // After an action, only a frame captured after that action may be shown. Otherwise the
        // model sees the old screen and repeats the action, which is exactly the failure mode
        // that produced multi-step scroll loops with the first stream integration.
        val actionFloor = lastActionAtUptime.takeIf {
            it > 0L && SystemClock.uptimeMillis() - it <= ACTION_FRESH_WINDOW_MS
        }
        val streamFrame = if (captureImage) {
            awaitStreamFrame(
                notBefore = snapshot.capturedAtUptime,
                allowOlder = !packageChanged,
                freshSince = actionFloor
            )
        } else {
            null
        }
        val shot = if (streamFrame != null) {
            ScreenshotCapture(service).captureFromJpeg(
                jpeg = streamFrame.jpeg,
                capturedAtUptime = streamFrame.capturedAtUptime,
                maxEdge = workingEdge,
                jpegMaxEdge = captureEdge,
                keepBitmap = needOcr || includeBitmap,
                maskRegions = maskRegions,
                displayBounds = snapshot.displayBounds,
                isAborted = {
                    AccessibilityBridge.currentAbortGeneration != abortAtStart
                }
            )
        } else {
            ScreenshotCapture(service).capture(
                maxEdge = workingEdge,
                jpegMaxEdge = if (captureImage) captureEdge else null,
                keepBitmap = needOcr || includeBitmap,
                maskRegions = maskRegions,
                displayBounds = snapshot.displayBounds,
                isAborted = {
                    AccessibilityBridge.currentAbortGeneration != abortAtStart
                }
            )
        }

        var ocrResult: OcrObservation? = null
        if (needOcr && shot.ok && !shot.secure) {
            val bitmap = shot.bitmap
            ocrResult = if (bitmap == null) {
                OcrObservation(error = "OCR 位图不可用")
            } else {
                val recognizer = ocrRecognizer
                if (recognizer == null) OcrObservation(error = "本地 OCR 未启用")
                else recognizer.recognize(
                    bitmap = bitmap,
                    displayBounds = snapshot.displayBounds,
                    treeTexts = treeTextsOf(snapshot)
                )
            }
        }

        if (!includeBitmap) {
            val payloadOnly = shot.copy(bitmap = null)
            shot.bitmap?.recycle()
            val observation = ScreenObservation(
                observationId = snapshot.generation,
                snapshot = snapshot,
                capture = payloadOnly,
                capturedAtUptime = snapshot.capturedAtUptime,
                ocr = ocrResult
            )
            if (payloadOnly.ok || ocrResult != null) {
                cachedImage = CachedImage(
                    version = versionNow,
                    atUptime = SystemClock.uptimeMillis(),
                    maxEdge = captureEdge,
                    observation = observation,
                    ocr = ocrResult
                )
            }
            return@withContext observation
        }
        ScreenObservation(
            observationId = snapshot.generation,
            snapshot = snapshot,
            capture = shot,
            capturedAtUptime = snapshot.capturedAtUptime,
            ocr = ocrResult
        )
    }

    /** Visible, secret-free text passed to OCR only to drop duplicates of a11y content. */
    private fun treeTextsOf(snapshot: ScreenSnapshot): List<String> {
        val display = snapshot.displayBounds
        val texts = ArrayList<String>(32)
        for (node in snapshot.flatNodes) {
            if (node.bounds.isEmpty || node.bounds.intersect(display).isEmpty) continue
            if (PrivacyMask.isSensitiveNode(node)) continue
            node.text?.let { texts += it }
            node.description?.let { texts += it }
        }
        return texts
    }
    /** Screenshot only; no tree. Used by the on-device vision self-check. */
    suspend fun captureScreen(maskSecrets: Boolean = true): ScreenCapture =
        withContext(Dispatchers.Main.immediate) {
            repeat(MAX_OBSERVATION_ATTEMPTS) {
                awaitQuiet(abortAtStart = null, label = "capture")
                val expectedPageVersion = AccessibilityBridge.pageVersion
                val expectedPackage = latestSnapshot?.foregroundPackage
                val candidate = captureScreenOnce(maskSecrets)
                if (ObservationConsistency.isPageCurrent(
                        expectedPageVersion = expectedPageVersion,
                        currentPageVersion = AccessibilityBridge.pageVersion,
                        expectedPackage = expectedPackage ?: latestSnapshot?.foregroundPackage,
                        currentPackage = readCurrentForegroundPackage()
                    )
                ) {
                    return@withContext candidate
                }
                candidate.bitmap?.recycle()
            }
            throw StaleScreenException("页面在截图期间持续变化，请重新读取屏幕")
        }

    private suspend fun captureScreenOnce(maskSecrets: Boolean): ScreenCapture =
        withContext(Dispatchers.Main.immediate) {
            val service = requireServiceReady()
            val abortAtStart = AccessibilityBridge.currentAbortGeneration
            // Mask regions and display bounds must come from the SAME snapshot as the capture,
            // otherwise rotation would map masks onto wrong pixels.
            var regions: List<ScreenRect> = emptyList()
            var bounds: ScreenRect? = null
            if (maskSecrets) {
                val cap = UiTreeReader.capture(service, generation.incrementAndGet())
                try {
                    val snapshot = cap.snapshot
                    latestSnapshot = snapshot
                    regions = PrivacyMask.regionsOf(snapshot)
                    bounds = snapshot.displayBounds
                } finally {
                    cap.recycle()
                }
            } else {
                bounds = latestSnapshot?.displayBounds
            }
            ScreenshotCapture(service).capture(
                maskRegions = regions,
                displayBounds = bounds,
                isAborted = {
                    AccessibilityBridge.currentAbortGeneration != abortAtStart
                }
            )
        }

    // ---- element actions ------------------------------------------------------------------------

    suspend fun clickElement(elementId: Int, preferNodeAction: Boolean = false): ActionResult =
        elementAction(
            elementId = elementId,
            actionLabel = "点击",
            assess = { node ->
                ActionRisk.assessElementAction(node.toRiskTarget(), latestSnapshot?.foregroundPackage)
            }
        ) { actuator, native -> actuator.click(native, preferNodeAction) }

    suspend fun longPressElement(elementId: Int): ActionResult =
        elementAction(
            elementId = elementId,
            actionLabel = "长按",
            assess = { node ->
                ActionRisk.assessElementAction(
                    node.toRiskTarget(), latestSnapshot?.foregroundPackage, isLongPress = true
                )
            }
        ) { actuator, native -> actuator.longClick(native) }

    suspend fun inputText(elementId: Int, text: String): ActionResult =
        elementAction(
            elementId = elementId,
            actionLabel = "输入文本",
            assess = { node -> ActionRisk.assessTextInput(node.toRiskTarget(), text) }
        ) { actuator, native -> actuator.setText(native, text) }

    suspend fun scrollElement(elementId: Int, direction: Int): ActionResult =
        elementAction(
            elementId = elementId,
            actionLabel = "滚动",
            assess = { ActionRisk.assessNavigation() },
            scrollDirection = direction
        ) { actuator, native -> actuator.scroll(native, direction) }

    // ---- batch (key-addressed) element actions ---------------------------------------------------
    //
    // A batched reply was planned against ONE snapshot. After the first action the numeric ids
    // the model saw can belong to different widgets, so every batched step is re-located by
    // its ElementKey on a fresh tree and only executed if the same widget is still present.

    suspend fun clickByKey(
        key: ElementKey,
        expectedPackage: String? = null
    ): ActionResult =
        elementActionByKey(
            key = key,
            expectedPackage = expectedPackage,
            actionLabel = "点击",
            assess = { node ->
                ActionRisk.assessElementAction(
                    node.toRiskTarget(), latestSnapshot?.foregroundPackage
                )
            }
        ) { actuator, native -> actuator.click(native) }

    suspend fun longPressByKey(
        key: ElementKey,
        expectedPackage: String? = null
    ): ActionResult =
        elementActionByKey(
            key = key,
            expectedPackage = expectedPackage,
            actionLabel = "长按",
            assess = { node ->
                ActionRisk.assessElementAction(
                    node.toRiskTarget(), latestSnapshot?.foregroundPackage, isLongPress = true
                )
            }
        ) { actuator, native -> actuator.longClick(native) }

    suspend fun inputTextByKey(
        key: ElementKey,
        text: String,
        expectedPackage: String? = null
    ): ActionResult =
        elementActionByKey(
            key = key,
            expectedPackage = expectedPackage,
            actionLabel = "输入文本",
            assess = { node -> ActionRisk.assessTextInput(node.toRiskTarget(), text) }
        ) { actuator, native -> actuator.setText(native, text) }

    suspend fun scrollByKey(
        key: ElementKey,
        direction: Int,
        expectedPackage: String? = null
    ): ActionResult =
        elementActionByKey(
            key = key,
            expectedPackage = expectedPackage,
            actionLabel = "滚动",
            assess = { ActionRisk.assessNavigation() },
            scrollDirection = direction
        ) { actuator, native -> actuator.scroll(native, direction) }

    // ---- coordinate actions ---------------------------------------------------------------------

    suspend fun tapAt(x: Int, y: Int): ActionResult = withGuardedActuator(
        actionLabel = "坐标点击",
        targetLabel = "($x, $y)",
        assess = { ActionRisk.assessCoordinateAction(latestSnapshot?.foregroundPackage) },
        clickSite = ClickRepeatGuard.coordinateSite(latestSnapshot?.foregroundPackage, x, y)
    ) { actuator -> actuator.tapAt(x, y) }

    /** Resolve the visible control under a finger point so repeated taps share one identity. */
    private fun clickSiteAt(
        snapshot: ScreenSnapshot?,
        x: Int,
        y: Int
    ): ClickRepeatGuard.Site? {
        val hit = snapshot?.elements
            ?.asSequence()
            ?.filter { !it.bounds.isEmpty && it.bounds.contains(x, y) }
            ?.minByOrNull { it.bounds.area }
            ?: return null
        return ClickRepeatGuard.siteOf(snapshot.foregroundPackage, hit.key)
    }

    /**
     * Coordinate focus + text entry for input boxes that have no element id in the tree.
     * The secret-field guard still runs inside [PhoneActuator.setText] after the focus tap.
     */
    suspend fun inputTextAt(x: Int, y: Int, text: String): ActionResult = withGuardedActuator(
        actionLabel = "坐标输入",
        targetLabel = "($x, $y)",
        assess = { ActionRisk.assessCoordinateAction(latestSnapshot?.foregroundPackage) }
    ) { actuator -> actuator.typeTextAt(x, y, text) }

    /**
     * Press enter/search on the focused input. If the IME action is unavailable, fall back to
     * tapping a visible search-labelled control from the latest snapshot; otherwise return the
     * truthful failure so the model can tap a different point.
     */
    suspend fun pressEnter(): ActionResult {
        val result = withGuardedActuator(
            actionLabel = "回车/搜索",
            targetLabel = "当前输入框",
            assess = { ActionRisk.assessCoordinateAction(latestSnapshot?.foregroundPackage) }
        ) { actuator -> actuator.pressEnter() }
        if (result.success) return result

        // The IME action is not available on every app (custom search fields, WebView,
        // some Chinese keyboards). Re-read the tree *after* the text was written, because
        // a search button may only appear once the field has content, and the visible
        // "搜索" label is often a non-clickable TextView inside a clickable container.
        val service = requireServiceReady()
        withContext(Dispatchers.Main.immediate) { refreshLatest(requireServiceReady()) }
        val controls = latestSnapshot?.let { SearchControlResolver.find(it) }.orEmpty()
        var lastFailure = "没有找到可点击的搜索按钮"
        controls.forEach { control ->
            val target = control.actionNode
            val clicked = try {
                if (target.elementId > 0) {
                    clickElement(target.elementId)
                } else {
                    tapAt(target.bounds.centerX, target.bounds.centerY)
                }
            } catch (e: StaleScreenException) {
                lastFailure = e.message ?: "搜索按钮已随页面变化"
                null
            }
            if (clicked?.success == true) {
                return clicked.copy(
                    message = "回车键不可用，已刷新读屏并点击「${control.label.ifBlank { "搜索" }}」：" +
                        clicked.message
                )
            }
            if (clicked != null) lastFailure = clicked.message
        }

        return result.copy(message = "${result.message}；备用搜索按钮未点击成功：$lastFailure")
    }

    suspend fun longPressAt(x: Int, y: Int): ActionResult = withGuardedActuator(
        actionLabel = "坐标长按",
        targetLabel = "($x, $y)",
        assess = { ActionRisk.assessCoordinateAction(latestSnapshot?.foregroundPackage) }
    ) { actuator -> actuator.longPressAt(x, y) }

    suspend fun swipe(
        x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long
    ): ActionResult = withGuardedActuator(
        actionLabel = "滑动",
        targetLabel = "($x1,$y1)→($x2,$y2)",
        assess = { ActionRisk.assessNavigation() }
    ) { actuator -> actuator.swipe(x1, y1, x2, y2, durationMs) }

    suspend fun openApp(query: String): ActionResult {
        awaitServiceReady()
        val result = withGuardedActuator(
            actionLabel = "打开应用",
            targetLabel = query,
            assess = { ActionRisk.assessNavigation() }
        ) { actuator -> actuator.launchApp(query) }

        val target = result.launchedPackage
        if (!result.success || target.isNullOrBlank()) return result

        // startActivity returns as soon as the launch intent is accepted. On a cold start
        // the splash/transition can outlive the next observation, which used to surface as
        // "页面在读取期间持续变化". Wait for the target window and for the page revision to
        // settle before the loop reads the screen.
        val waitedMs = awaitAppForeground(target)
        return if (waitedMs >= 0) {
            Log.d("TaskWorkObserve", "app launch target=$target settled in ${waitedMs}ms")
            result.copy(message = result.message + "；已等待前台稳定 ${waitedMs}ms")
        } else {
            Log.w(
                "TaskWorkObserve",
                "app launch target=$target did not reach foreground within ${APP_LAUNCH_WAIT_MS}ms"
            )
            result.copy(message = result.message + "；前台切换未在 ${APP_LAUNCH_WAIT_MS}ms 内确认")
        }
    }

    suspend fun back(): ActionResult = withGuardedActuator(
        actionLabel = "返回",
        targetLabel = "系统返回",
        assess = { ActionRisk.assessNavigation() }
    ) { actuator -> actuator.back() }

    suspend fun systemNav(target: SystemNavTarget): ActionResult {
        val label = when (target) {
            SystemNavTarget.HOME -> "回桌面"
            SystemNavTarget.RECENTS -> "最近任务"
            SystemNavTarget.NOTIFICATIONS -> "通知栏"
        }
        return withGuardedActuator(
            actionLabel = label,
            targetLabel = "系统导航",
            assess = { ActionRisk.assessNavigation() }
        ) { actuator -> actuator.systemAction(target) }
    }

    /**
     * Reads only coarse, non-identifying device facts. Battery and keyguard are available to the
     * accessibility service without extra runtime permissions; a failure returns only the time.
     */
    fun readDeviceContext(): DeviceContext {
        val ctx = requireService()
        val now = java.text.SimpleDateFormat(
            "yyyy-MM-dd HH:mm EEE",
            java.util.Locale.getDefault()
        ).format(java.util.Date())
        val battery = runCatching {
            ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) {
            (level * 100 / scale).coerceIn(0, 100)
        } else {
            null
        }
        val charging = when (battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING,
            BatteryManager.BATTERY_STATUS_FULL -> true
            BatteryManager.BATTERY_STATUS_DISCHARGING,
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> false
            else -> null
        }
        val locked = runCatching {
            (ctx.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager)
                ?.isKeyguardLocked
        }.getOrNull()
        return DeviceContext(
            localTime = now,
            batteryPercent = percent,
            charging = charging,
            screenLocked = locked
        )
    }

    // ---- internals ------------------------------------------------------------------------------

    private suspend fun elementAction(
        elementId: Int,
        actionLabel: String,
        assess: (com.taskwork.phone.model.ScreenNode) -> RiskAssessment,
        scrollDirection: Int? = null,
        block: suspend (PhoneActuator, AccessibilityNodeInfo) -> ActionResult
    ): ActionResult = withContext(Dispatchers.Main.immediate) {
        val target = latestSnapshot?.element(elementId)
            ?: throw StaleScreenException()
        val approvedPackage = latestSnapshot?.foregroundPackage

        // Safety is evaluated BEFORE the tree refresh: a high-risk action may wait up to 30 s
        // for the user, and the freshly captured tree would be stale by then anyway.
        val targetLabel = if (PrivacyMask.isSensitiveNode(target)) {
            "***（敏感字段）"
        } else {
            target.key.text
                ?: target.key.description
                ?: target.key.viewId
                ?: "#$elementId"
        }
        val originalAssessment = assess(target)
        val denial = guard(actionLabel, targetLabel, originalAssessment)
        if (denial != null) return@withContext denial

        val service = requireServiceReady()
        val abortAtStart = AccessibilityBridge.currentAbortGeneration
        val cap = UiTreeReader.capture(service, generation.incrementAndGet())
        try {
            val beforeSignature = ContentSignature.of(cap.snapshot)
            val beforePageContext = PageContext.signature(cap.snapshot)
            val repeatPageContext = PageContext.pageIdentity(cap.snapshot)
            // If the user spent time on the approval prompt and the foreground app changed,
            // the approval no longer describes what is under the finger. Refuse instead.
            val freshPackage = cap.snapshot.foregroundPackage
            if (approvedPackage != null && freshPackage != null && approvedPackage != freshPackage) {
                safetyGate.recordResult(false)
                return@withContext failedResult(
                    "等待确认期间前台应用已从 $approvedPackage 切换到 $freshPackage，未执行操作，请重新读取屏幕",
                    "SCREEN_CHANGED"
                )
            }

            // Only visible nodes are actionable. A recycled list row or another window can
            // expose an identical label while sitting outside the current display.
            val visibleCandidates = cap.snapshot.elements.filter { node ->
                !node.bounds.isEmpty &&
                    !node.bounds.intersect(cap.snapshot.displayBounds).isEmpty
            }
            val match = ElementMatcher.findBest(target.key, visibleCandidates)
            if (match == null) {
                safetyGate.recordResult(false)
                return@withContext failedResult(
                    "无法在当前界面重新定位该元素，未执行操作",
                    errorCode = "ELEMENT_NOT_FOUND"
                )
            }
            val clickSite = if (actionLabel == CLICK_LABEL) {
                ClickRepeatGuard.siteOf(cap.snapshot.foregroundPackage, match.node.key)
            } else {
                null
            }
            // Keep the semantic element path under the same task-level repeat cap. Without this
            // check an explicit repeat could exceed its budget whenever the model clicks by
            // element id instead of by coordinate.
            if (clickSite != null &&
                shouldSuppressRepeatClick(clickSite, repeatPageContext, targetLabel)
            ) {
                runCatching { refreshLatest(requireServiceReady()) }
                cachedTree = null
                cachedImage = null
                return@withContext suppressedClickResult(cap.snapshot.foregroundPackage, targetLabel)
            }
            // The approval prompt can stay open for up to a minute. Re-assess the node that
            // is actually under the finger now, not only the package: the same app may have
            // navigated from "下一步" to "立即支付" behind the prompt.
            if (ActionRisk.materiallyChanged(originalAssessment, assess(match.node))) {
                safetyGate.recordResult(false)
                return@withContext failedResult(
                    "等待确认期间该位置的含义已变化，未执行操作，请重新读取屏幕",
                    "SCREEN_CHANGED"
                )
            }

            val native = cap.nativeNode(match.node.ref)
                ?: run {
                    safetyGate.recordResult(false)
                    return@withContext failedResult(
                        "元素节点已失效，未执行操作",
                        errorCode = "NODE_UNAVAILABLE"
                    )
                }
            val page = scrollDirection?.let {
                ScrollContainerPicker.choosePage(cap.snapshot, match.node, it)
            }
            val actionNode = page
                ?.takeIf { it.ref != match.node.ref }
                ?.let { candidate -> cap.nativeNode(candidate.ref) }
                ?: native
            if (page != null && page.ref != match.node.ref) {
                Log.d(
                    "TaskWorkPerf",
                    "scroll_page target=#${match.node.elementId} " +
                        "page=#${page.elementId} bounds=${page.bounds}"
                )
            }
            val outcome = block(PhoneActuator(service), actionNode)
            if (outcome.success && clickSite != null) {
                noteRepeatClick(clickSite, targetLabel, repeatPageContext)
            }
            // Release the pre-action nodes before re-reading. Holding a window root from
            // before the click can keep the platform serving its cached (pre-click) subtree,
            // which is why a post-action capture still showed the old counter for tens of
            // seconds. The recycle is idempotent, so the finally block remains safe.
            cap.recycle()
            safetyGate.recordResult(outcome.success)
            if (outcome.success && outcome.needsRefresh) {
                if (awaitQuiet(abortAtStart, "after_action", ActionSettlePolicy.forAction(actionLabel)) == StabilityOutcome.CANCELLED) {
                    return@withContext failedResult(
                        "任务已中止（屏幕关闭或无障碍服务中断），请重新读屏",
                        "ABORTED"
                    )
                }
                val afterSignature = refreshLatest(requireServiceReady())
                var contentOutcome: ContentChangeOutcome? = null
                val repeatTargetClick = clickSite != null &&
                    clickRepeatGuard.isRepeatTarget(clickSite, targetLabel)
                val repeatBudgetSpent = repeatTargetClick && clickRepeatGuard.isRepeatBudgetSpent
                // The skip is only safe for an in-place update. A last click that navigates,
                // opens a dialog or switches app must keep the full content wait.
                val pageContextChanged =
                    beforePageContext != PageContext.signature(latestSnapshot)

                if (repeatBudgetSpent && !pageContextChanged) {
                    Log.d(
                        "TaskWorkPerf",
                        "state_change_skip label=$actionLabel reason=repeat_budget_spent " +
                            clickRepeatGuard.repeatDebugState()
                    )
                } else if (repeatBudgetSpent) {
                    Log.d(
                        "TaskWorkPerf",
                        "state_change_keep label=$actionLabel reason=page_context_changed " +
                            clickRepeatGuard.repeatDebugState()
                    )
                }
                if ((!repeatBudgetSpent || pageContextChanged) &&
                    shouldAwaitContentChange(actionLabel) &&
                    afterSignature == beforeSignature
                ) {
                    contentOutcome = awaitContentChange(abortAtStart, actionLabel, beforeSignature)
                    if (contentOutcome == ContentChangeOutcome.CANCELLED) {
                        return@withContext failedResult(
                            "任务已中止（屏幕关闭或无障碍服务中断），请重新读屏",
                            "ABORTED"
                        )
                    }
                }
                if (clickSite != null && clickRepeatGuard.currentRepeatLimit <= 1) {
                    when {
                        afterSignature != beforeSignature ||
                            contentOutcome == ContentChangeOutcome.CHANGED ->
                            clickRepeatGuard.clear()

                        contentOutcome == ContentChangeOutcome.UNCHANGED ->
                            clickRepeatGuard.rememberUnchanged(
                                clickSite,
                                SystemClock.uptimeMillis()
                            )
                    }
                }
            }
            if (outcome.success) markActionSettled()
            outcome
        } finally {
            cap.recycle()
        }
    }

    /**
     * Same contract as [elementAction], but the target is addressed by its stable identity
     * instead of a snapshot-local id. Used for the 2nd..Nth action of a batch.
     */
    private suspend fun elementActionByKey(
        key: ElementKey,
        expectedPackage: String?,
        actionLabel: String,
        assess: (com.taskwork.phone.model.ScreenNode) -> RiskAssessment,
        scrollDirection: Int? = null,
        block: suspend (PhoneActuator, AccessibilityNodeInfo) -> ActionResult
    ): ActionResult = withContext(Dispatchers.Main.immediate) {
        val service = requireServiceReady()
        val abortAtStart = AccessibilityBridge.currentAbortGeneration
        val cap = UiTreeReader.capture(service, generation.incrementAndGet())
        try {
            val snapshot = cap.snapshot
            val beforeSignature = ContentSignature.of(snapshot)
            val beforePageContext = PageContext.signature(snapshot)
            val repeatPageContext = PageContext.pageIdentity(snapshot)
            latestSnapshot = snapshot
            if (expectedPackage != null && snapshot.foregroundPackage != null &&
                expectedPackage != snapshot.foregroundPackage
            ) {
                return@withContext failedResult(
                    "批量动作执行期间前台应用已切换，剩余动作未执行，请重新读屏",
                    "SCREEN_CHANGED"
                )
            }
            val visible = snapshot.elements.filter { node ->
                !node.bounds.isEmpty &&
                    !node.bounds.intersect(snapshot.displayBounds).isEmpty
            }
            val match = ElementMatcher.findBest(key, visible)
                ?: return@withContext failedResult(
                    "界面已变化，找不到批量动作的目标元素，剩余动作未执行",
                    "ELEMENT_NOT_FOUND"
                )
            val targetLabel = if (PrivacyMask.isSensitiveNode(match.node)) {
                "***（敏感字段）"
            } else {
                match.node.key.text
                    ?: match.node.key.description
                    ?: match.node.key.viewId
                    ?: "#${match.node.elementId}"
            }
            val clickSite = if (actionLabel == CLICK_LABEL) {
                ClickRepeatGuard.siteOf(snapshot.foregroundPackage, match.node.key)
            } else {
                null
            }
            if (clickSite != null &&
                shouldSuppressRepeatClick(clickSite, repeatPageContext, targetLabel)
            ) {
                runCatching { refreshLatest(requireServiceReady()) }
                cachedTree = null
                cachedImage = null
                return@withContext suppressedClickResult(snapshot.foregroundPackage, targetLabel)
            }
            guard(actionLabel, targetLabel, assess(match.node))?.let { return@withContext it }
            val native = cap.nativeNode(match.node.ref)
                ?: return@withContext failedResult(
                    "目标元素已失效，剩余动作未执行",
                    "ELEMENT_GONE"
                )
            val page = scrollDirection?.let {
                ScrollContainerPicker.choosePage(snapshot, match.node, it)
            }
            val actionNode = page
                ?.takeIf { it.ref != match.node.ref }
                ?.let { candidate -> cap.nativeNode(candidate.ref) }
                ?: native
            if (page != null && page.ref != match.node.ref) {
                Log.d(
                    "TaskWorkPerf",
                    "scroll_page_key target=#${match.node.elementId} " +
                        "page=#${page.elementId} bounds=${page.bounds}"
                )
            }
            val outcome = block(PhoneActuator(service), actionNode)
            if (outcome.success && clickSite != null) {
                noteRepeatClick(clickSite, targetLabel, repeatPageContext)
            }
            // Release the pre-action nodes before re-reading. Holding a window root from
            // before the click can keep the platform serving its cached (pre-click) subtree,
            // which is why a post-action capture still showed the old counter for tens of
            // seconds. The recycle is idempotent, so the finally block remains safe.
            cap.recycle()
            safetyGate.recordResult(outcome.success)
            if (outcome.success && outcome.needsRefresh) {
                if (awaitQuiet(abortAtStart, "after_action", ActionSettlePolicy.forAction(actionLabel)) == StabilityOutcome.CANCELLED) {
                    return@withContext failedResult(
                        "任务已中止（屏幕关闭或无障碍服务中断），请重新读屏",
                        "ABORTED"
                    )
                }
                val afterSignature = refreshLatest(requireServiceReady())
                var contentOutcome: ContentChangeOutcome? = null
                val repeatTargetClick = clickSite != null &&
                    clickRepeatGuard.isRepeatTarget(clickSite, targetLabel)
                val repeatBudgetSpent = repeatTargetClick && clickRepeatGuard.isRepeatBudgetSpent
                // The skip is only safe for an in-place update. A last click that navigates,
                // opens a dialog or switches app must keep the full content wait.
                val pageContextChanged =
                    beforePageContext != PageContext.signature(latestSnapshot)
                if (repeatBudgetSpent && !pageContextChanged) {
                    Log.d(
                        "TaskWorkPerf",
                        "state_change_skip label=$actionLabel reason=repeat_budget_spent " +
                            clickRepeatGuard.repeatDebugState()
                    )
                } else if (repeatBudgetSpent) {
                    Log.d(
                        "TaskWorkPerf",
                        "state_change_keep label=$actionLabel reason=page_context_changed " +
                            clickRepeatGuard.repeatDebugState()
                    )
                }
                if ((!repeatBudgetSpent || pageContextChanged) &&
                    shouldAwaitContentChange(actionLabel) &&
                    afterSignature == beforeSignature
                ) {
                    contentOutcome = awaitContentChange(abortAtStart, actionLabel, beforeSignature)
                    if (contentOutcome == ContentChangeOutcome.CANCELLED) {
                        return@withContext failedResult(
                            "任务已中止（屏幕关闭或无障碍服务中断），请重新读屏",
                            "ABORTED"
                        )
                    }
                }
                if (clickSite != null && clickRepeatGuard.currentRepeatLimit <= 1) {
                    when {
                        afterSignature != beforeSignature ||
                            contentOutcome == ContentChangeOutcome.CHANGED ->
                            clickRepeatGuard.clear()

                        contentOutcome == ContentChangeOutcome.UNCHANGED ->
                            clickRepeatGuard.rememberUnchanged(
                                clickSite,
                                SystemClock.uptimeMillis()
                            )
                    }
                }
            }
            if (outcome.success) markActionSettled()
            outcome
        } finally {
            cap.recycle()
        }
    }

    private suspend fun withGuardedActuator(
        actionLabel: String,
        targetLabel: String,
        assess: () -> RiskAssessment,
        clickSite: ClickRepeatGuard.Site? = null,
        block: suspend (PhoneActuator) -> ActionResult
    ): ActionResult = withContext(Dispatchers.Main.immediate) {
        val assessment = assess()
        val approvedPackage = latestSnapshot?.foregroundPackage
        val beforeSignature = latestSnapshot?.let { ContentSignature.of(it) }
        val beforePageContext = PageContext.signature(latestSnapshot)
        val repeatPageContext = PageContext.pageIdentity(latestSnapshot)
        if (clickSite != null &&
            shouldSuppressRepeatClick(clickSite, repeatPageContext, targetLabel)
        ) {
            runCatching { refreshLatest(requireServiceReady()) }
            cachedTree = null
            cachedImage = null
            return@withContext suppressedClickResult(approvedPackage, targetLabel)
        }
        guard(actionLabel, targetLabel, assessment)?.let { return@withContext it }

        val service = requireServiceReady()
        val abortAtStart = AccessibilityBridge.currentAbortGeneration

        // A high-risk approval can keep us waiting for up to a minute. Re-read the screen
        // afterwards so an approval cannot be spent on a different app that came forward.
        if (assessment.level == RiskLevel.HIGH) {
            val check = UiTreeReader.capture(service, generation.incrementAndGet())
            try {
                val freshPackage = check.snapshot.foregroundPackage
                if (approvedPackage != null && freshPackage != null &&
                    approvedPackage != freshPackage
                ) {
                    safetyGate.recordResult(false)
                    return@withContext failedResult(
                        "等待确认期间前台应用已从 $approvedPackage 切换到 $freshPackage，未执行操作，请重新读取屏幕",
                        "SCREEN_CHANGED"
                    )
                }
            } finally {
                check.recycle()
            }
        }

        val actuator = PhoneActuator(service)
        val outcome = block(actuator)
        if (outcome.success && clickSite != null) {
            noteRepeatClick(clickSite, targetLabel, repeatPageContext)
        }
        safetyGate.recordResult(outcome.success)
        if (outcome.success && outcome.needsRefresh) {
            if (awaitQuiet(abortAtStart, "after_action", ActionSettlePolicy.forAction(actionLabel)) == StabilityOutcome.CANCELLED) {
                return@withContext failedResult(
                    "任务已中止（屏幕关闭或无障碍服务中断），请重新读屏",
                    "ABORTED"
                )
            }
            val afterSignature = refreshLatest(requireServiceReady())
            var contentOutcome: ContentChangeOutcome? = null
            val repeatTargetClick = clickSite != null &&
                clickRepeatGuard.isRepeatTarget(clickSite, targetLabel)
            val repeatBudgetSpent = repeatTargetClick && clickRepeatGuard.isRepeatBudgetSpent
            // Same guard as the element paths: only an in-place update may skip the wait.
            val pageContextChanged =
                beforePageContext != PageContext.signature(latestSnapshot)
            if (repeatBudgetSpent && !pageContextChanged) {
                Log.d(
                    "TaskWorkPerf",
                    "state_change_skip label=$actionLabel reason=repeat_budget_spent " +
                        clickRepeatGuard.repeatDebugState()
                )
            } else if (repeatBudgetSpent) {
                Log.d(
                    "TaskWorkPerf",
                    "state_change_keep label=$actionLabel reason=page_context_changed " +
                        clickRepeatGuard.repeatDebugState()
                )
            }
            if ((!repeatBudgetSpent || pageContextChanged) && actionLabel == "坐标点击" &&
                beforeSignature != null && afterSignature == beforeSignature
            ) {
                contentOutcome = awaitContentChange(abortAtStart, actionLabel, beforeSignature)
                if (contentOutcome == ContentChangeOutcome.CANCELLED) {
                    return@withContext failedResult(
                        "任务已中止（屏幕关闭或无障碍服务中断），请重新读屏",
                        "ABORTED"
                    )
                }
            }
            if (clickSite != null && clickRepeatGuard.currentRepeatLimit <= 1) {
                when {
                    beforeSignature != null && afterSignature != beforeSignature ||
                        contentOutcome == ContentChangeOutcome.CHANGED ->
                        clickRepeatGuard.clear()

                    contentOutcome == ContentChangeOutcome.UNCHANGED ->
                        clickRepeatGuard.rememberUnchanged(
                            clickSite,
                            SystemClock.uptimeMillis()
                        )
                }
            }
        }
        if (outcome.success) markActionSettled()
        outcome
    }

    /** @return null when the action may proceed, otherwise the refusal to hand back. */
    private suspend fun guard(
        actionLabel: String,
        targetLabel: String,
        assessment: RiskAssessment
    ): ActionResult? {
        val foreground = latestSnapshot?.foregroundPackage
        return when (
            val decision = safetyGate.check(actionLabel, targetLabel, assessment, foreground)
        ) {
            is SafetyDecision.Deny -> failedResult(decision.message, decision.errorCode)
            SafetyDecision.Allow -> null
        }
    }

    private fun shouldSuppressRepeatClick(
        site: ClickRepeatGuard.Site,
        pageContext: String,
        label: String
    ): Boolean {
        if (clickRepeatGuard.pageChangedSinceArmed(pageContext)) {
            Log.d(
                "TaskWorkPerf",
                "click_repeat_page_reset ${clickRepeatGuard.repeatDebugState()} " +
                    "label=${label.take(40)}"
            )
        }
        return clickRepeatGuard.shouldSuppress(site, SystemClock.uptimeMillis(), pageContext, label)
    }

    private fun noteRepeatClick(
        site: ClickRepeatGuard.Site,
        label: String,
        pageContext: String
    ) {
        clickRepeatGuard.noteClick(site, SystemClock.uptimeMillis(), pageContext, label)
        if (clickRepeatGuard.currentRepeatLimit > 1) {
            Log.d(
                "TaskWorkPerf",
                "click_repeat ${clickRepeatGuard.repeatDebugState()} label=${label.take(40)}"
            )
        }
    }

    /**
     * One refusal result for both guard modes. A single-click task is protected from a stale
     * tree; an explicit-repeat task has spent its count on the named target, so another tap on
     * that same target would exceed the instruction. Other controls remain clickable.
     */
    private fun suppressedClickResult(
        foregroundPackage: String?,
        targetLabel: String
    ): ActionResult {
        val limit = clickRepeatGuard.currentRepeatLimit
        val explicit = limit > 1
        val message = if (explicit) {
            "同一目标已按用户要求点击 $limit 次；已忽略对该目标的后续重复点击，请继续下一步或直接复核结果"
        } else {
            "上一次点击已执行；页面文案暂时没有刷新，已忽略对「${targetLabel.take(40)}」的重复点击，请直接复核当前结果"
        }
        Log.d(
            "TaskWorkPerf",
            "click_suppressed duplicate=true explicit=$explicit " +
                "${clickRepeatGuard.repeatDebugState()} label=${targetLabel.take(40)}"
        )
        return ActionResult(
            success = true,
            method = ActionMethod.NONE,
            message = message,
            durationMs = 0,
            foregroundPackage = foregroundPackage,
            needsRefresh = false
        )
    }

    private fun markActionSettled() {
        lastActionAtUptime = SystemClock.uptimeMillis()
        // A fast-path payload captured before this action must not satisfy the next look.
        cachedImage = null
    }

    /**
     * Waits for a page to stop producing structure events, with a hard cap.
     *
     * The timestamp comes from [AccessibilityBridge.lastStructureEventAt], not the generic
     * event counter: TaskWork's own chat, the IME and emulator chrome keep repainting while
     * a phone task runs in another app and must not hold the target page hostage.
     */
    private suspend fun awaitQuiet(
        abortAtStart: Long?,
        label: String,
        policy: StabilityPolicy = StabilityPolicy()
    ): StabilityOutcome {
        val startedAt = SystemClock.uptimeMillis()
        val outcome = StabilityAwaiter.awaitStable(
            policy = policy,
            now = { SystemClock.uptimeMillis() },
            lastEventAt = { AccessibilityBridge.lastStructureEventAt },
            eventVersion = { AccessibilityBridge.structureVersion },
            isCancelled = {
                abortAtStart != null &&
                    AccessibilityBridge.currentAbortGeneration != abortAtStart
            }
        )
        val now = SystemClock.uptimeMillis()
        val lastEvent = AccessibilityBridge.lastStructureEventAt
        val lastEventAgo = if (lastEvent <= 0L) "none" else "${(now - lastEvent).coerceAtLeast(0)}ms"
        Log.d(
            "TaskWorkPerf",
            "settle label=$label outcome=$outcome elapsed=${now - startedAt}ms " +
                "lastEventAgo=$lastEventAgo"
        )
        return outcome
    }

    private fun refreshLatest(service: TaskWorkAccessibilityService): Long {
        val versionBefore = AccessibilityBridge.structureVersion
        val cap = UiTreeReader.capture(service, generation.incrementAndGet())
        try {
            latestSnapshot = cap.snapshot
            cachedTree = CachedTree(versionBefore, SystemClock.uptimeMillis(), cap.snapshot)
            return ContentSignature.of(cap.snapshot)
        } finally {
            cap.recycle()
        }
    }

    private fun shouldAwaitContentChange(actionLabel: String): Boolean =
        actionLabel == "点击" || actionLabel == "坐标点击"

    /**
     * An in-place click may update a label without emitting a structure-revision event.
     * The immediately refreshed tree can then still show the pre-click text and make the
     * model repeat the click. Poll full trees for a bounded window until the content
     * signature changes, and publish the changed tree to the observation cache.
     */
    private suspend fun awaitContentChange(
        abortAtStart: Long?,
        label: String,
        beforeSignature: Long
    ): ContentChangeOutcome {
        val report = ContentChangeAwaiter.awaitChange(
            beforeSignature = beforeSignature,
            policy = ActionSettlePolicy.clickContent,
            observeSignature = {
                val service = requireServiceReady()
                val cap = UiTreeReader.capture(service, generation.incrementAndGet())
                try {
                    val signature = ContentSignature.of(cap.snapshot)
                    if (signature != beforeSignature) {
                        latestSnapshot = cap.snapshot
                        cachedTree = CachedTree(
                            AccessibilityBridge.structureVersion,
                            SystemClock.uptimeMillis(),
                            cap.snapshot
                        )
                        cachedImage = null
                    }
                    signature
                } finally {
                    cap.recycle()
                }
            },
            now = { SystemClock.uptimeMillis() },
            isCancelled = {
                abortAtStart != null &&
                    AccessibilityBridge.currentAbortGeneration != abortAtStart
            }
        )
        Log.d(
            "TaskWorkPerf",
            "state_change label=$label outcome=${report.outcome} polls=${report.polls} " +
                "elapsed=${report.elapsedMs}ms"
        )
        if (report.outcome == ContentChangeOutcome.UNCHANGED) {
            // The label may update just after our budget. Do not let observe reuse the
            // pre-action tree from the 2s cache; force one fresh read on the next step.
            cachedTree = null
        }
        return report.outcome
    }

    /**
     * The platform may unbind and rebind the accessibility service when another
     * UiAutomation client (adb `uiautomator`, test tooling, screen recorder) starts or
     * stops. The bridge is empty only for that short window. Waiting here keeps a real
     * task alive; if the service is genuinely disabled the timeout still surfaces the
     * original not-connected error instead of hanging forever.
     */
    private suspend fun awaitServiceReconnect() {
        if (AccessibilityBridge.isConnected) return
        val deadline = SystemClock.uptimeMillis() + SERVICE_RECONNECT_WAIT_MS
        while (!AccessibilityBridge.isConnected && SystemClock.uptimeMillis() < deadline) {
            delay(SERVICE_RECONNECT_POLL_MS)
        }
        if (!AccessibilityBridge.isConnected) return
        Log.d("TaskWorkObserve", "accessibility service reconnected; continuing observation")
    }

    /**
     * Public entry for the agent's execution boundary. A task can be paused while the system
     * rebinds the service, then resume directly into an action batch without an observe call.
     * Waiting here prevents that safe pause from turning into a device failure.
     */
    suspend fun awaitServiceReady() {
        awaitServiceReconnect()
    }

    /**
     * Waits until [target] owns the active window, then waits for the page revision to stop
     * moving. Returns elapsed time including the settle window, or -1 when the foreground
     * package never matched before [APP_LAUNCH_WAIT_MS].
     */
    private suspend fun awaitAppForeground(target: String): Long =
        withContext(Dispatchers.Main.immediate) {
            val startedAt = SystemClock.uptimeMillis()
            val deadline = startedAt + APP_LAUNCH_WAIT_MS
            while (SystemClock.uptimeMillis() < deadline) {
                if (AccessibilityBridge.activePackage() == target) break
                delay(APP_LAUNCH_POLL_MS)
            }
            if (AccessibilityBridge.activePackage() != target) return@withContext -1L

            awaitQuiet(
                abortAtStart = null,
                label = "app_launch",
                policy = APP_LAUNCH_STABILITY
            )
            SystemClock.uptimeMillis() - startedAt
        }

    private suspend fun requireServiceReady(): TaskWorkAccessibilityService {
        awaitServiceReconnect()
        return requireService()
    }

    private fun requireService(): TaskWorkAccessibilityService =
        AccessibilityBridge.service ?: throw AccessibilityNotConnectedException()

    /** The active application window, not the package of the latest event (which may be the IME). */
    private fun readCurrentForegroundPackage(): String? =
        AccessibilityBridge.activePackage()

    private companion object {
        /**
         * How long a capture for an unchanged structure may be reused. Long enough to cover
         * the loop's immediate re-observation, short enough that a visually animating screen
         * (video, canvas) still gets a fresh screenshot on the next step.
         */
        const val OBSERVE_CACHE_WINDOW_MS = 2_000L

        /** A page that keeps changing must not loop forever inside one observation call. */
        const val MAX_OBSERVATION_ATTEMPTS = 3

        /** Long edge of the throwaway capture used only to detect FLAG_SECURE. */
        const val SECURE_PROBE_MAX_EDGE = 320

        /** A stream frame at or after (tree time - this tolerance) is considered current. */
        const val STREAM_FRAME_TOLERANCE_MS = 300L

        /** Small wait for the 5 fps service to publish a frame newer than the tree read. */
        const val STREAM_FRAME_WAIT_MS = 350L

        /** After an action, wait long enough for the next frame even on a static 1 fps screen. */
        const val STREAM_FRAME_WAIT_FRESH_MS = 1_200L

        /** An action this recent makes every following observation require a post-action frame. */
        const val ACTION_FRESH_WINDOW_MS = 5_000L
        const val STREAM_FRAME_POLL_MS = 40L

        /** A stream frame older than this is treated as stale and a platform shot is used. */
        const val STREAM_FRAME_MAX_AGE_MS = 2_000L

        /** A transient accessibility rebind may take about a second on Android 15. */
        const val SERVICE_RECONNECT_WAIT_MS = 8_000L
        const val SERVICE_RECONNECT_POLL_MS = 100L

        /** Cold app launch: wait for the target window, then let its splash/transition settle. */
        const val APP_LAUNCH_WAIT_MS = 5_000L
        const val APP_LAUNCH_POLL_MS = 50L
        /**
         * After an action a window transition may take tens of milliseconds to publish its
         * first event. Wait that arrival window, then require 120ms of silence; the 800ms
         * ceiling lets a live animation hand control back instead of blocking forever.
         */

        /** The only click label that participates in the final duplicate-click guard. */
        private const val CLICK_LABEL = "点击"

        /** Cold launches often show a splash before the real tree; 150ms silence is enough. */
        val APP_LAUNCH_STABILITY = StabilityPolicy(
            pollIntervalMs = 30L,
            quietMs = 150L,
            maxWaitMs = 800L
        )
    }

    private fun failedResult(message: String, errorCode: String): ActionResult =
        ActionResult(
            success = false,
            method = ActionMethod.NONE,
            message = message,
            durationMs = 0,
            foregroundPackage = AccessibilityBridge.lastForegroundPackage,
            needsRefresh = false,
            errorCode = errorCode
        )
}










