package com.taskwork.phone.selftest

import android.os.SystemClock
import android.util.Log
import com.taskwork.phone.AccessibilityController
import com.taskwork.phone.accessibility.AccessibilityBridge
import com.taskwork.phone.model.ScrollDirection
import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.vision.ScreenCapture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One measured step of the device self-test. */
data class SelfTestStep(
    val name: String,
    val passed: Boolean,
    val detail: String,
    val elapsedMs: Long
)

/** Full result, formatted for on-screen display and for pasting back into a report. */
data class SelfTestReport(
    val steps: List<SelfTestStep>,
    val totalMs: Long
) {
    val passed: Int get() = steps.count { it.passed }
    val allPassed: Boolean get() = steps.isNotEmpty() && steps.all { it.passed }

    fun toText(): String = buildString {
        appendLine("TaskWork 设备自检报告")
        appendLine("总计 ${steps.size} 项，通过 $passed 项，总耗时 ${totalMs} ms")
        appendLine()
        steps.forEachIndexed { index, step ->
            val mark = if (step.passed) "PASS" else "FAIL"
            appendLine("${index + 1}. [$mark] ${step.name} — ${step.elapsedMs} ms")
            appendLine("   ${step.detail}")
        }
    }
}

/**
 * End-to-end self test against the bundled demo target app.
 *
 * It exercises the real production path (tree capture, element matching, actuator,
 * stability wait, screenshot) rather than mocks, so the numbers below are the numbers the
 * phone actually produced. Nothing here touches a third-party app.
 */
class DeviceSelfTest(
    private val controller: AccessibilityController,
    private val appContext: android.content.Context
) {

    suspend fun run(): SelfTestReport = withContext(Dispatchers.Main.immediate) {
        val startedAt = SystemClock.uptimeMillis()
        // The self test drives the real screen, so it must own the single device session.
        if (!controller.beginRun("端到端自检")) {
            return@withContext SelfTestReport(
                steps = listOf(
                    SelfTestStep(
                        name = "前置检查",
                        passed = false,
                        detail = "已有手机操控任务正在运行，请先停止后再自检",
                        elapsedMs = 0
                    )
                ),
                totalMs = 0
            )
        }
        try {
            val steps = ArrayList<SelfTestStep>()

            // A hung accessibility call must not leave the user staring at a spinner forever.
            val completed = withTimeoutOrNull(TOTAL_TIMEOUT_MS) { runGuarded(steps) }
            if (completed == null) {
                steps += SelfTestStep(
                    name = "整体超时",
                    passed = false,
                    detail = "自检超过 ${TOTAL_TIMEOUT_MS / 1000} 秒未完成，已中断",
                    elapsedMs = SystemClock.uptimeMillis() - startedAt
                )
            }

            val report = SelfTestReport(steps, SystemClock.uptimeMillis() - startedAt)
            returnToHost()
            report
        } finally {
            controller.endRun()
        }
    }

    /**
     * Brings the demo app to the foreground. The self test operates whatever is on screen, so
     * it must be the demo app, not TaskWork's own settings page.
     */
    private suspend fun ensureTargetForeground(): Boolean {
        val launch = appContext.packageManager.getLaunchIntentForPackage(TARGET_PACKAGE)
            ?: android.content.Intent().setClassName(
                TARGET_PACKAGE,
                "$TARGET_PACKAGE.DemoTargetActivity"
            )
        // Reset the demo counters, text and scroll position on every run. Without this a
        // previous run can leave the list scrolled past the click/long-press controls.
        launch.action = TARGET_RESET_ACTION
        launch.addFlags(
            android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or
                android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
        )
        val started = runCatching { appContext.startActivity(launch) }
        if (started.isFailure) {
            Log.w("TaskWorkSelfTest", "start target failed", started.exceptionOrNull())
        }
        delay(TARGET_RESET_SETTLE_MS)
        val deadline = SystemClock.uptimeMillis() + TARGET_SWITCH_WAIT_MS
        var lastPackage: String? = null
        while (SystemClock.uptimeMillis() < deadline) {
            lastPackage = AccessibilityBridge.activePackage()
            if (lastPackage == TARGET_PACKAGE) break
            delay(TARGET_SWITCH_POLL_MS)
        }
        if (lastPackage != TARGET_PACKAGE) return false

        // A reset intent is delivered through onNewIntent when the target is already open.
        // That can land after the fixed settle delay, which would wipe the first clicks
        // *after* the test tapped them. Wait until the visible state really is the reset
        // state: both counters zero and the input field empty.
        val resetDeadline = SystemClock.uptimeMillis() + TARGET_RESET_WAIT_MS
        while (SystemClock.uptimeMillis() < resetDeadline) {
            val snap = runCatching { controller.captureSnapshot() }.getOrNull()
            if (snap != null && snap.foregroundPackage == TARGET_PACKAGE) {
                val clickText = snap.flatNodes.firstOrNull {
                    it.text?.startsWith("点击按钮") == true
                }?.text
                val longText = snap.flatNodes.firstOrNull {
                    it.text?.startsWith("长按此区域") == true
                }?.text
                val inputText = snap.flatNodes.firstOrNull { it.editable }?.text
                val clickZero = clickText == null || countOf(clickText) == 0
                val longZero = longText == null || countOf(longText) == 0
                if (clickZero && longZero && inputText.isNullOrEmpty()) return true
            }
            delay(TARGET_RESET_POLL_MS)
        }
        Log.w("TaskWorkSelfTest", "target reset not observed before timeout")
        return false
    }

    /** Best effort: bring TaskWork back so the result is visible. Fails silently if blocked. */
    private fun returnToHost() {
        runCatching {
            val intent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
                ?: return@runCatching
            intent.addFlags(
                android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                    android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            appContext.startActivity(intent)
        }
    }

    private suspend fun runGuarded(steps: MutableList<SelfTestStep>) {
        // ---- 0. make sure the demo app is the surface under test -------------------------------
        if (!ensureTargetForeground()) {
            steps += SelfTestStep(
                name = "前置检查",
                passed = false,
                detail = "未能进入或重置「TaskWork 测试目标」应用，请确认目标已安装且无障碍服务可用",
                elapsedMs = 0
            )
            return
        }

        // ---- 1. preconditions + tree capture ---------------------------------------------------
        val captureStart = SystemClock.uptimeMillis()
        var first = controller.captureSnapshot()
        first = dismissImeIfVisible(first)
        val captureMs = SystemClock.uptimeMillis() - captureStart

        if (first.foregroundPackage != TARGET_PACKAGE) {
            steps += SelfTestStep(
                name = "前置检查",
                passed = false,
                detail = "未能切换到测试目标应用（当前前台：${first.foregroundPackage ?: "未知"}）；" +
                    "请确认已安装测试目标后重试",
                elapsedMs = captureMs
            )
            return
        }

        steps += SelfTestStep(
            name = "读取屏幕（UI 树）",
            passed = true,
            detail = "窗口 ${first.windows.size} 个，元素 ${first.elements.size} 个，" +
                "节点总数 ${first.flatNodes.size}，" +
                if (first.truncated) "已达节点上限" else "未截断",
            elapsedMs = captureMs
        )

        // ---- 2. click --------------------------------------------------------------------------
        steps += clickStep(first)

        // ---- 3. long press --------------------------------------------------------------------
        steps += longPressStep()

        // ---- 4. text input --------------------------------------------------------------------
        steps += inputStep()

        // ---- 5. page scroll + swipe -----------------------------------------------------------
        steps += pageScrollStep()
        steps += swipeStep()

        // ---- 6. screenshot --------------------------------------------------------------------
        steps += screenshotStep()
    }

    private suspend fun clickStep(snapshot: ScreenSnapshot): SelfTestStep {
        val start = SystemClock.uptimeMillis()
        val button = snapshot.flatNodes.firstOrNull { it.text?.startsWith("点击按钮") == true }
            ?: return SelfTestStep("点击", false, "未找到『点击按钮』控件", SystemClock.uptimeMillis() - start)
        val before = countOf(button.text)
        val action = controller.clickElement(button.elementId)
        delay(UI_SETTLE_MS)
        val after = controller.captureSnapshot()
        val newText = after.flatNodes.firstOrNull { it.text?.startsWith("点击按钮") == true }?.text
        val afterCount = countOf(newText)
        val passed = action.success && before != null && afterCount != null && afterCount == before + 1
        return SelfTestStep(
            name = "点击按钮",
            passed = passed,
            detail = if (passed) "计数 $before → $afterCount，操作 $action"
            else "操作 $action；计数 $before → $afterCount（期望 ${before?.plus(1)}）",
            elapsedMs = SystemClock.uptimeMillis() - start
        )
    }

    private suspend fun longPressStep(): SelfTestStep {
        val start = SystemClock.uptimeMillis()
        val snapshot = controller.latest
            ?: return SelfTestStep("长按", false, "无可用屏幕快照", SystemClock.uptimeMillis() - start)
        val target = snapshot.flatNodes.firstOrNull { it.text?.startsWith("长按此区域") == true }
            ?: return SelfTestStep("长按", false, "未找到长按区域", SystemClock.uptimeMillis() - start)
        val before = countOf(target.text)
        val action = controller.longPressElement(target.elementId)
        delay(UI_SETTLE_MS)
        val after = controller.captureSnapshot()
        val newText = after.flatNodes.firstOrNull { it.text?.startsWith("长按此区域") == true }?.text
        val afterCount = countOf(newText)
        val passed = action.success && before != null && afterCount != null && afterCount == before + 1
        return SelfTestStep(
            name = "长按区域",
            passed = passed,
            detail = if (passed) "计数 $before → $afterCount，操作 $action"
            else "操作 $action；计数 $before → $afterCount（期望 ${before?.plus(1)}）",
            elapsedMs = SystemClock.uptimeMillis() - start
        )
    }

    private suspend fun inputStep(): SelfTestStep {
        val start = SystemClock.uptimeMillis()
        val snapshot = controller.latest
            ?: return SelfTestStep("文本输入", false, "无可用屏幕快照", SystemClock.uptimeMillis() - start)
        val field = snapshot.flatNodes.firstOrNull { it.editable }
            ?: return SelfTestStep("文本输入", false, "未找到可编辑输入框", SystemClock.uptimeMillis() - start)
        // Tap first so Compose/Flutter editors actually take keyboard focus; ACTION_SET_TEXT
        // alone can return success without changing the visible value on those views.
        val focus = controller.tapAt(field.bounds.centerX, field.bounds.centerY)
        delay(UI_SETTLE_MS)
        val action = controller.inputText(field.elementId, EXPECTED_INPUT)
        delay(UI_SETTLE_MS)
        val after = dismissImeIfVisible(controller.captureSnapshot())
        val written = after.flatNodes.firstOrNull { it.editable }?.text
        val passed = focus.success && action.success && written == EXPECTED_INPUT
        return SelfTestStep(
            name = "文本输入",
            passed = passed,
            detail = if (passed) "输入成功，读回『$written』"
            else "聚焦 $focus；操作 $action；读回『${written ?: "空"}』（期望『$EXPECTED_INPUT』）",
            elapsedMs = SystemClock.uptimeMillis() - start
        )
    }

    private suspend fun pageScrollStep(): SelfTestStep {
        val start = SystemClock.uptimeMillis()
        val snapshot = dismissImeIfVisible(
            controller.latest
                ?: return SelfTestStep("整页滚动", false, "无可用屏幕快照", SystemClock.uptimeMillis() - start)
        )
        val scrollable = snapshot.flatNodes
            .filter { it.elementId > 0 && it.scrollable && it.enabled }
            .filter { !it.bounds.isEmpty && !it.bounds.intersect(snapshot.displayBounds).isEmpty }
            .maxByOrNull { it.bounds.area }
            ?: return SelfTestStep("整页滚动", false, "未找到可滚动容器", SystemClock.uptimeMillis() - start)
        val beforeItems = visibleListItems(snapshot)
        val beforeIndex = listIndex(beforeItems.firstOrNull())
        if (beforeItems.isEmpty() || beforeIndex == null) {
            return SelfTestStep("整页滚动", false, "未找到『列表条目』内容", SystemClock.uptimeMillis() - start)
        }
        val action = controller.scrollElement(scrollable.elementId, ScrollDirection.DOWN)
        delay(UI_SETTLE_MS)
        val after = controller.captureSnapshot()
        val afterItems = visibleListItems(after)
        val afterIndex = listIndex(afterItems.firstOrNull())
        val jump = if (afterIndex != null) afterIndex - beforeIndex else 0
        // A page turn must move several rows at once. A node-level small scroll changes the
        // first visible row by one at most, which is the reported "only a sliver appears".
        val passed = action.success && afterIndex != null && jump >= 3
        return SelfTestStep(
            name = "整页向下滚动",
            passed = passed,
            detail = if (passed) {
                "首项 列表条目 $beforeIndex → 列表条目 $afterIndex（前进 $jump 项），$action"
            } else {
                "操作 $action；首项 列表条目 $beforeIndex → " +
                    (afterIndex?.let { "列表条目 $it（前进 $jump 项，期望至少 3 项）" } ?: "无可见条目")
            },
            elapsedMs = SystemClock.uptimeMillis() - start
        )
    }

    private fun listIndex(text: String?): Int? =
        Regex("列表条目\\s*(\\d+)").find(text ?: "")?.groupValues?.getOrNull(1)?.toIntOrNull()
    private suspend fun swipeStep(): SelfTestStep {
        val start = SystemClock.uptimeMillis()
        val snapshot = dismissImeIfVisible(
            controller.latest
                ?: return SelfTestStep("滑动", false, "无可用屏幕快照", SystemClock.uptimeMillis() - start)
        )
        val bounds = snapshot.displayBounds
        if (bounds.isEmpty) {
            return SelfTestStep("滑动", false, "屏幕尺寸不可用", SystemClock.uptimeMillis() - start)
        }
        val beforeItems = visibleListItems(snapshot)
        if (beforeItems.isEmpty()) {
            return SelfTestStep("滑动", false, "未找到『列表条目』内容", SystemClock.uptimeMillis() - start)
        }
        val x = bounds.centerX
        val fromY = (bounds.top + bounds.height * 0.72f).toInt()
        val toY = (bounds.top + bounds.height * 0.32f).toInt()
        val action = controller.swipe(x, fromY, x, toY, SWIPE_DURATION_MS)
        val after = controller.captureSnapshot()
        val afterItems = visibleListItems(after)
        val passed = action.success && afterItems != beforeItems
        return SelfTestStep(
            name = "上滑列表",
            passed = passed,
            detail = if (passed) "可见项 ${beforeItems.first()} → ${afterItems.first()}（共 ${afterItems.size} 项）"
            else "操作 $action；可见项未变化（首项 ${beforeItems.first()}）",
            elapsedMs = SystemClock.uptimeMillis() - start
        )
    }

    private suspend fun screenshotStep(): SelfTestStep {
        val start = SystemClock.uptimeMillis()
        val capture: ScreenCapture = controller.captureScreen(maskSecrets = true)
        val elapsed = SystemClock.uptimeMillis() - start
        val passed = capture.ok
        val detail = when {
            capture.ok -> "截图 ${capture.widthPx}×${capture.heightPx}，遮挡 ${capture.maskedRegions} 处，" +
                "编码后 ${capture.jpegBase64?.length ?: 0} 字符，" +
                if (capture.throttled) "遇到系统节流后重试成功" else "一次成功"
            capture.secure -> "系统拒绝截图（安全窗口）"
            else -> capture.error ?: "截图失败"
        }
        return SelfTestStep(
            name = "屏幕截图",
            passed = passed,
            detail = detail,
            elapsedMs = elapsed
        )
    }

    private fun visibleListItems(snapshot: ScreenSnapshot): List<String> =
        snapshot.flatNodes
            .mapNotNull { it.text }
            .filter { it.startsWith("列表条目") }
            .toList()

    /**
     * A visible IME window sits above the demo list and swallows the swipe target. Back hides
     * the keyboard without leaving the demo app; re-capture afterwards so later steps use the
     * restored layout.
     */
    private suspend fun dismissImeIfVisible(snapshot: ScreenSnapshot): ScreenSnapshot {
        if (snapshot.windows.none { it.isInputMethod && !it.bounds.isEmpty }) return snapshot
        controller.back()
        delay(IME_SETTLE_MS)
        return controller.captureSnapshot()
    }

    private fun countOf(text: String?): Int? =
        Regex("(\\d+)").find(text ?: "")?.groupValues?.getOrNull(1)?.toIntOrNull()

    companion object {
        /** Bundle id of the bundled, safe demo app this self test drives. */
        const val TARGET_PACKAGE = "com.taskwork.demotarget"
        private const val TARGET_RESET_ACTION = "com.taskwork.demotarget.RESET"
        private const val EXPECTED_INPUT = "TaskWork自检"
        private const val SWIPE_DURATION_MS = 400L
        private const val UI_SETTLE_MS = 500L
        private const val IME_SETTLE_MS = 300L
        private const val TARGET_RESET_SETTLE_MS = 1200L
        private const val TARGET_RESET_WAIT_MS = 3000L
        private const val TARGET_RESET_POLL_MS = 200L
        private const val TOTAL_TIMEOUT_MS = 90_000L
        /** Time allowed for the demo app to come to the foreground after launch. */
        private const val TARGET_SWITCH_WAIT_MS = 4_000L
        private const val TARGET_SWITCH_POLL_MS = 200L
    }
}

