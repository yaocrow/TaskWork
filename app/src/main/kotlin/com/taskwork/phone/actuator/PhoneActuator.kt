package com.taskwork.phone.actuator

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import com.taskwork.phone.model.SystemNavTarget
import com.taskwork.phone.accessibility.AccessibilityBridge
import com.taskwork.phone.model.ScrollDirection
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Coroutine-based actuator. Platform calls run on the main thread (the caller switches
 * there) and gesture completion is awaited with a timeout tied to the gesture duration
 * rather than a fixed multi-second latch.
 *
 * Resolution order for clicks: visible coordinate tap -> node standard action ->
 * bounded clickable ancestor. A gesture whose result is unknown is reported, never auto-retried.
 */
class PhoneActuator(private val initialService: AccessibilityService) {

    /**
     * Resolve the service at call time. The accessibility platform may destroy and rebind
     * the service while a task is between observation and action; holding the constructor
     * reference would dispatch the gesture into a dead instance (serviceInfo=null) and
     * report GESTURE_UNCONFIRMED even though a live bonded service exists.
     */
    private val service: AccessibilityService
        get() = AccessibilityBridge.service?.takeIf { it.serviceInfo != null }
            ?: initialService

    private val mainHandler = Handler(Looper.getMainLooper())

    // ---- node-based clicks ----------------------------------------------------------------------

    suspend fun click(node: AccessibilityNodeInfo, preferNodeAction: Boolean = false): ActionResult {
        val start = now()
        // Semantic clicks are used for text targets inside a clickable row. Some system
        // list/grid controls ignore synthetic touch but accept the row's ACTION_CLICK.
        if (preferNodeAction) {
            if (node.isEnabled && hasAction(node, AccessibilityNodeInfo.ACTION_CLICK) &&
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ) {
                return result(true, ActionMethod.NODE_ACTION, "节点点击成功（语义点击）", start)
            }
            val ancestor = clickableAncestor(node)
            try {
                if (ancestor != null && ancestor.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return result(true, ActionMethod.ANCESTOR_CLICK, "可点击父节点点击成功（语义点击）", start)
                }
            } finally {
                ancestor?.let { runCatching { it.recycle() } }
            }
        }
        val bounds = boundsOf(node)
        if (!bounds.isEmpty) {
            // A visible tap is the user-visible operation. Some Compose/custom views report
            // ACTION_CLICK success without invoking their onClick, so never trust that alone.
            val tap = tapAt(bounds.centerX(), bounds.centerY())
            if (tap.success) return tap.copy(durationMs = now() - start)
        }
        if (!preferNodeAction) {
            if (node.isEnabled && hasAction(node, AccessibilityNodeInfo.ACTION_CLICK)) {
                if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return result(true, ActionMethod.NODE_ACTION, "节点点击成功", start)
                }
            }
            val ancestor = clickableAncestor(node)
            try {
                if (ancestor != null && ancestor.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return result(true, ActionMethod.ANCESTOR_CLICK, "可点击父节点点击成功", start)
                }
            } finally {
                ancestor?.let { runCatching { it.recycle() } }
            }
        }
        return result(false, ActionMethod.NONE, "点击未能执行", start, errorCode = "CLICK_FAILED")
    }

    suspend fun longClick(node: AccessibilityNodeInfo): ActionResult {
        val start = now()
        val bounds = boundsOf(node)
        if (!bounds.isEmpty) {
            val press = longPressAt(bounds.centerX(), bounds.centerY())
            if (press.success) return press.copy(durationMs = now() - start)
        }
        if (node.isEnabled && hasAction(node, AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
            if (node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                return result(true, ActionMethod.NODE_ACTION, "节点长按成功", start)
            }
        }
        val ancestor = longClickableAncestor(node)
        try {
            if (ancestor != null && ancestor.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                return result(true, ActionMethod.ANCESTOR_CLICK, "可长按父节点长按成功", start)
            }
        } finally {
            ancestor?.let { runCatching { it.recycle() } }
        }
        return result(false, ActionMethod.NONE, "长按未能执行", start, errorCode = "LONG_PRESS_FAILED")
    }

    // ---- coordinate gestures --------------------------------------------------------------------

    suspend fun tapAt(x: Int, y: Int): ActionResult {
        val start = now()
        // A single-point stroke is accepted by most views but some system list/grid controls
        // only dispatch a click when the injected stream contains a real move sample. Keep the
        // movement inside touch slop so this remains a tap, not a drag.
        val path = Path().apply {
            moveTo((x - 1).toFloat(), (y - 1).toFloat())
            lineTo((x + 1).toFloat(), (y + 1).toFloat())
        }
        val result = gestureResult(
            awaitGesture(buildGesture(path, TAP_DURATION_MS), TAP_DURATION_MS + GESTURE_TIMEOUT_MARGIN),
            "坐标点击",
            start
        )
        Log.d(
            "TaskWorkGesture",
            "tapAt x=$x y=$y success=${result.success} code=${result.errorCode}"
        )
        return result
    }

    suspend fun longPressAt(x: Int, y: Int): ActionResult {
        val start = now()
        val duration = (ViewConfiguration.getLongPressTimeout() + LONG_PRESS_EXTRA).toLong()
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return gestureResult(
            awaitGesture(buildGesture(path, duration), duration + GESTURE_TIMEOUT_MARGIN),
            "长按",
            start
        )
    }

    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): ActionResult {
        val start = now()
        val clampedDuration = durationMs.coerceIn(MIN_SWIPE_MS, MAX_SWIPE_MS)
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        val outcome = awaitGesture(
            buildGesture(path, clampedDuration),
            clampedDuration + GESTURE_TIMEOUT_MARGIN
        )
        val result = gestureResult(outcome, "滑动", start)
        Log.d(
            "TaskWorkGesture",
            "swipe=($x1,$y1)->($x2,$y2) duration=${clampedDuration}ms " +
                "outcome=$outcome success=${result.success} " +
                "code=${result.errorCode ?: "-"} msg=${result.message}"
        )
        return result
    }

    // ---- scroll ---------------------------------------------------------------------------------

    suspend fun scroll(node: AccessibilityNodeInfo, direction: Int): ActionResult {
        val start = now()
        val b = boundsOf(node)
        val metrics = service.resources.displayMetrics
        val vertical = direction == ScrollDirection.DOWN ||
            direction == ScrollDirection.UP ||
            direction == ScrollDirection.FORWARD ||
            direction == ScrollDirection.BACKWARD
        val pageSized = vertical && !b.isEmpty &&
            b.height() >= metrics.heightPixels * PAGE_SCROLL_MIN_HEIGHT_RATIO &&
            b.width() >= metrics.widthPixels * PAGE_SCROLL_MIN_WIDTH_RATIO

        // A page-sized container must move by most of a viewport, not by one small node
        // increment. ACTION_SCROLL_FORWARD on a WebView/compose page often moves only a few
        // dozen pixels, which is exactly the "next question peeks in" failure. Prefer the
        // explicit page gesture; keep the node action as the fallback when the gesture fails.
        if (pageSized) {
            val (sx, sy, ex, ey) = pageScrollVector(b, direction)
            val page = swipe(sx, sy, ex, ey, PAGE_SCROLL_MS)
            if (page.success) {
                return page.copy(
                    message = "整页滚动成功（约 ${PAGE_SCROLL_RATIO_NUM}% 屏高，" +
                        "${page.durationMs}ms）"
                )
            }
        }

        // The platform stub only exposes FORWARD/BACKWARD; vertical/horizontal directions
        // are mapped onto them, with a drag gesture as fallback.
        val action = when (direction) {
            ScrollDirection.FORWARD, ScrollDirection.DOWN, ScrollDirection.RIGHT ->
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            ScrollDirection.BACKWARD, ScrollDirection.UP, ScrollDirection.LEFT ->
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else -> -1
        }
        if (action != -1 && hasAction(node, action) && node.performAction(action)) {
            return result(true, ActionMethod.NODE_ACTION, "节点滚动成功", start)
        }
        // Fallback: a drag gesture across the node bounds in the requested direction.
        val (sx, sy, ex, ey) = scrollVector(b, direction)
        return swipe(sx, sy, ex, ey, SCROLL_GESTURE_MS)
    }

    // ---- text input -----------------------------------------------------------------------------

    suspend fun setText(node: AccessibilityNodeInfo, text: String): ActionResult {
        val start = now()
        // Compose exposes the editable field as a parent EditText while its visible text
        // often lives in a non-editable child. Climb to the real EditText before writing.
        if (!node.isEditable &&
            !hasAction(node, AccessibilityNodeInfo.ACTION_SET_TEXT) &&
            !hasAction(node, AccessibilityNodeInfo.ACTION_PASTE)
        ) {
            val editableParent = generateSequence(node.parent) { it.parent }
                .firstOrNull {
                    it.isEditable ||
                        hasAction(it, AccessibilityNodeInfo.ACTION_SET_TEXT) ||
                        hasAction(it, AccessibilityNodeInfo.ACTION_PASTE)
                }
            if (editableParent != null) {
                return try {
                    setText(editableParent, text)
                } finally {
                    runCatching { editableParent.recycle() }
                }
            }
            // Some custom/Compose layouts expose a non-editable container whose real
            // EditText is a child, not an ancestor. Search a bounded subtree before
            // declaring the target unwritable.
            val editableDescendant = findEditableDescendant(node)
            if (editableDescendant != null) {
                return try {
                    setText(editableDescendant, text)
                } finally {
                    runCatching { editableDescendant.recycle() }
                }
            }
            return result(
                false, ActionMethod.NONE,
                "目标不是可编辑输入框，未写入文本",
                start, needsRefresh = false, errorCode = "NOT_EDITABLE"
            )
        }
        val secret = SecretInputGuard.isSecret(
            isPassword = node.isPassword,
            viewId = node.viewIdResourceName,
            hintText = if (android.os.Build.VERSION.SDK_INT >= 26) node.hintText?.toString() else null,
            text = node.text?.toString(),
            description = node.contentDescription?.toString()
        )
        if (secret) {
            return result(
                false, ActionMethod.NONE,
                "该输入框为密码/验证码/支付等敏感字段，TaskWork 不自动输入",
                start, needsRefresh = false, errorCode = "SECRET_INPUT_REFUSED"
            )
        }

        val bounds = boundsOf(node)
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text
            )
        }
        // Native EditTexts (for example Tieba's searchBox) honor ACTION_SET_TEXT directly.
        // Trying that first avoids a clipboard paste that can report success while the
        // visible field stays empty because the agent is not the foreground app.
        var method = ActionMethod.SET_TEXT
        var ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (ok) awaitTextSettled(node, text, "set_text")
        var landed = readText(node)
        var verified = textMatches(landed, text)

        // Compose/Flutter/WebView editors may need a real tap before they accept text,
        // and a clipboard paste is the fallback when ACTION_SET_TEXT only pretends to work.
        if (!verified && !bounds.isEmpty) {
            tapAt(bounds.centerX(), bounds.centerY())
            awaitFocusSettled("after_tap")
            runCatching { node.refresh() }
            runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
            // A Compose text field often ignores node actions on the tree node that was
            // discovered earlier. Prefer the node that actually owns input focus after the
            // tap, then try ACTION_SET_TEXT / ACTION_PASTE on it.
            val focused = findFocusedInput() ?: node
            method = ActionMethod.CLIPBOARD_PASTE
            val focusedSet = runCatching {
                focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }.getOrDefault(false)
            if (focusedSet) awaitTextSettled(focused, text, "focused_set_text")
            landed = readText(focused)
            verified = textMatches(landed, text)
            if (!verified) {
                ok = pasteViaClipboard(focused, text) || ok
                awaitTextSettled(focused, text, "clipboard_paste")
                landed = readText(focused)
                verified = textMatches(landed, text)
            }
            if (focused !== node) runCatching { focused.recycle() }
        }

        // If the paste path also failed to land, retry SET_TEXT on the refreshed node.
        if (!verified) {
            method = ActionMethod.SET_TEXT
            ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            awaitTextSettled(node, text, "retry_set_text")
            landed = readText(node)
            verified = textMatches(landed, text)
        }

        if (!ok) {
            return result(
                false, method,
                "文本写入失败（该输入框不接受自动写入，可尝试先 click 聚焦再重试）",
                start, errorCode = "SET_TEXT_FAILED"
            )
        }

        val message = when {
            landed == null -> "已提交写入，但该控件不支持读回校验，请在下一步检查界面"
            verified -> "文本已写入并已校验"
            landed.isEmpty() -> "已提交写入；该控件当前未回显文本，请在下一步复核界面"
            else -> "文本写入未被应用确认，读回内容是“${landed.ifBlank { "空" }}”，请检查"
        }
        if (landed != null && landed.isNotEmpty() && !verified) {
            return result(
                false, method, message, start, errorCode = "SET_TEXT_NOT_LANDED"
            )
        }
        return result(true, method, message, start)
    }

    /**
     * Wait for an input to take focus, but stop as soon as the focus probe succeeds.
     * FOCUS_SETTLE_MS is now an upper bound, not a guaranteed sleep.
     */
    private suspend fun awaitFocusSettled(label: String): Boolean {
        val startedAt = now()
        val ready = SettleWindow(
            timeoutMs = FOCUS_SETTLE_MS,
            pollIntervalMs = SETTLE_POLL_MS,
            clock = { now() },
            pause = { delay(it) }
        ).await { hasFocusedInput() }
        Log.d(PERF_TAG, "input settle focus=$label ready=$ready elapsed=${now() - startedAt}ms")
        return ready
    }

    /**
     * Wait until the expected text is readable from the target node, bounded by PASTE_SETTLE_MS.
     * ACTION_SET_TEXT/PASTE often lands synchronously; polling avoids the old unconditional sleep.
     */
    private suspend fun awaitTextSettled(
        node: AccessibilityNodeInfo,
        expected: String,
        label: String
    ): Boolean {
        val startedAt = now()
        val ready = SettleWindow(
            timeoutMs = PASTE_SETTLE_MS,
            pollIntervalMs = SETTLE_POLL_MS,
            clock = { now() },
            pause = { delay(it) }
        ).await { textMatches(readText(node), expected) }
        Log.d(PERF_TAG, "input settle text=$label ready=$ready elapsed=${now() - startedAt}ms")
        return ready
    }

    private fun hasFocusedInput(): Boolean {
        val node = findFocusedInput() ?: return false
        runCatching { node.recycle() }
        return true
    }

    private fun readText(node: AccessibilityNodeInfo): String? =
        runCatching {
            node.refresh()
            node.text?.toString()
        }.getOrNull()

    /** Bounded search for a real editable control under a non-editable container. */
    private fun findEditableDescendant(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var remaining = 48
        fun walk(parent: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
            if (depth >= 4 || remaining <= 0) return null
            val count = runCatching { parent.childCount }.getOrDefault(0)
            for (i in 0 until count) {
                if (remaining-- <= 0) return null
                val child = runCatching { parent.getChild(i) }.getOrNull() ?: continue
                if (child.isEditable ||
                    hasAction(child, AccessibilityNodeInfo.ACTION_SET_TEXT) ||
                    hasAction(child, AccessibilityNodeInfo.ACTION_PASTE)
                ) {
                    return child
                }
                val nested = walk(child, depth + 1)
                if (nested != null) return nested
                runCatching { child.recycle() }
            }
            return null
        }
        return walk(root, 0)
    }

    /**
     * Focus an input by coordinates, then write text. The tree often has no editable node for
     * WebView / Flutter / custom search boxes, so this is the only path that can fill them.
     */
    suspend fun typeTextAt(x: Int, y: Int, text: String): ActionResult {
        val start = now()
        val tap = tapAt(x, y)
        if (!tap.success) {
            return tap.copy(
                message = "坐标点击输入框失败：${tap.message}",
                durationMs = now() - start
            )
        }
        awaitFocusSettled("coordinates")
        val focus = findFocusedInput()
        if (focus == null) {
            return result(
                false, ActionMethod.NONE,
                "已点击 ($x,$y)，但这里没有获得焦点的输入框；请换一个输入框坐标或先点搜索框",
                start, errorCode = "COORD_INPUT_NO_FOCUS"
            )
        }
        return try {
            setText(focus, text).copy(durationMs = now() - start)
        } finally {
            runCatching { focus.recycle() }
        }
    }

    /** Press the IME action (enter/search) on the focused input. */
    suspend fun pressEnter(): ActionResult {
        val start = now()
        val focus = findFocusedInput()
        if (focus == null) {
            return result(
                false, ActionMethod.NONE,
                "当前没有获得焦点的输入框，无法按回车提交；请先点击输入框并输入文字",
                start, needsRefresh = false, errorCode = "PRESS_ENTER_NO_FOCUS"
            )
        }
        return try {
            val ok = runCatching {
                focus.performAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
                )
            }.getOrDefault(false)
            if (ok) {
                result(true, ActionMethod.NODE_ACTION, "已在输入框上按回车/搜索键", start)
            } else {
                result(
                    false, ActionMethod.NONE,
                    "当前输入框不支持回车/搜索键，请改为点击屏幕上的搜索按钮（tap_point）",
                    start, errorCode = "PRESS_ENTER_FAILED"
                )
            }
        } finally {
            runCatching { focus.recycle() }
        }
    }

    private fun findFocusedInput(): AccessibilityNodeInfo? {
        val candidates = listOfNotNull(
            runCatching { service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull(),
            runCatching {
                service.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            }.getOrNull()
        )
        return candidates.firstOrNull { node ->
            node.isEditable ||
                hasAction(node, AccessibilityNodeInfo.ACTION_SET_TEXT) ||
                hasAction(node, AccessibilityNodeInfo.ACTION_PASTE)
        }
    }

    private fun textMatches(landed: String?, expectedText: String): Boolean {
        val expected = normalizeForVerify(expectedText)
        val actual = landed?.let(::normalizeForVerify) ?: return false
        return actual == expected ||
            (expected.isNotEmpty() && actual.contains(expected.take(40)))
    }

    /** Whitespace-insensitive comparison; some editors reformat spaces or line breaks. */
    private fun normalizeForVerify(text: String): String =
        text.replace(Regex("\\s+"), "").lowercase()

    private fun pasteViaClipboard(node: AccessibilityNodeInfo, text: String): Boolean {        val clipboard = service.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        // The paste fallback needs the clipboard briefly. Keep whatever the user had and put
        // it back afterwards so the agent does not quietly destroy a copied link/password.
        val previous = runCatching { clipboard.primaryClip }.getOrNull()
        val copied = runCatching {
            clipboard.setPrimaryClip(ClipData.newPlainText("TaskWork", text))
        }.isSuccess
        if (!copied) return false
        return try {
            runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
            runCatching { node.performAction(AccessibilityNodeInfo.ACTION_PASTE) }.getOrDefault(false)
        } finally {
            runCatching {
                if (previous != null) {
                    clipboard.setPrimaryClip(previous)
                } else {
                    // Do not leave the agent's answer in the system clipboard when the user
                    // had nothing copied before. A copied homework answer is still user data.
                    clipboard.clearPrimaryClip()
                }
            }
        }
    }

    // ---- app launch -----------------------------------------------------------------------------

    /**
     * Resolve a human app name ("作业帮", "微信") or package name against the launcher.
     * Ambiguity is reported instead of opening a random app: guessing here could put the
     * agent into the wrong account/app and make every later action wrong too.
     */
    @Suppress("DEPRECATION")
    fun launchApp(query: String): ActionResult {
        val start = now()
        val wanted = query.trim()
        if (wanted.isEmpty()) {
            return result(false, ActionMethod.APP_LAUNCH, "应用名不能为空", start,
                needsRefresh = false, errorCode = "APP_NOT_FOUND")
        }

        val pm = service.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = LinkedHashMap<String, String>()
        runCatching {
            pm.queryIntentActivities(launcherIntent, 0).forEach { info ->
                val activity = info.activityInfo ?: return@forEach
                val pkg = activity.packageName ?: return@forEach
                if (pkg == service.packageName) return@forEach
                val label = runCatching { info.loadLabel(pm).toString() }
                    .getOrDefault(pkg)
                apps.putIfAbsent(pkg, label)
            }
        }

        var matchedByPinyin = false
        val resolved = when (val match = AppNameMatcher.resolve(wanted, apps)) {
            is AppNameMatcher.Result.Match -> match
            AppNameMatcher.Result.NotFound -> {
                // Some brands do not match the launcher label ("学堂在线" vs "雨课堂"),
                // but the package often preserves the brand's pinyin ("com.xuetangx.ykt").
                // This is a generic last chance; it still requires a unique best package.
                val pinyin = transliterateToLatin(wanted)
                val byPinyin = pinyin?.let { PackagePinyinMatcher.find(it, apps) }
                if (byPinyin != null) {
                    matchedByPinyin = true
                    AppNameMatcher.Result.Match(byPinyin, apps[byPinyin] ?: byPinyin)
                } else {
                    return result(
                        false, ActionMethod.APP_LAUNCH,
                        "没有找到名称包含「$wanted」的已安装应用；可先返回桌面，用元素点击找图标",
                        start, needsRefresh = false, errorCode = "APP_NOT_FOUND"
                    )
                }
            }
            is AppNameMatcher.Result.Ambiguous -> {
                val candidates = match.candidates
                    .joinToString("、") { (pkg, label) -> "$label($pkg)" }
                return result(
                    false, ActionMethod.APP_LAUNCH,
                    "「$wanted」匹配到多个应用：$candidates。请用更完整的名称或包名重试",
                    start, needsRefresh = false, errorCode = "APP_AMBIGUOUS"
                )
            }
        }

        val pkg = resolved.packageName
        val label = resolved.label
        val launch = pm.getLaunchIntentForPackage(pkg)
            ?: return result(
                false, ActionMethod.APP_LAUNCH,
                "「$label」没有可启动的入口", start,
                needsRefresh = false, errorCode = "APP_LAUNCH_FAILED"
            )
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { service.startActivity(launch) }
            .fold(
                onSuccess = {
                    result(
                        true, ActionMethod.APP_LAUNCH,
                        "已打开「$label」($pkg)" + if (matchedByPinyin) "（按拼音匹配）" else "",
                        start,
                        launchedPackage = pkg
                    )
                },
                onFailure = { e ->
                    result(
                        false, ActionMethod.APP_LAUNCH,
                        "启动「$label」失败：${e.message ?: e.javaClass.simpleName}",
                        start, needsRefresh = false, errorCode = "APP_LAUNCH_FAILED"
                    )
                }
            )
    }

    /**
     * Han-Latin transliteration is supplied by the platform's ICU data. Wrapped in
     * runCatching because some OEM builds omit the transliterator even on modern APIs.
     */
    private fun transliterateToLatin(text: String): String? = runCatching {
        val raw = android.icu.text.Transliterator
            .getInstance("Han-Latin")
            .transliterate(text)
        java.text.Normalizer
            .normalize(raw, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
    }.getOrNull()?.takeIf { value -> value.any { it.isLetter() } }
    // ---- global actions -------------------------------------------------------------------------

    fun back(): ActionResult {
        val start = now()
        val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        return if (ok) result(true, ActionMethod.GLOBAL_ACTION, "已返回", start)
        else result(false, ActionMethod.GLOBAL_ACTION, "返回动作未被系统接受", start, errorCode = "BACK_FAILED")
    }

    /** Home, recent apps, or the notification shade, always through the AccessibilityService. */
    fun systemAction(target: SystemNavTarget): ActionResult {
        val start = now()
        val code = when (target) {
            SystemNavTarget.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            SystemNavTarget.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
            SystemNavTarget.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
        }
        val (label, errorCode) = when (target) {
            SystemNavTarget.HOME -> "已回到桌面" to "HOME_FAILED"
            SystemNavTarget.RECENTS -> "已打开最近任务" to "RECENTS_FAILED"
            SystemNavTarget.NOTIFICATIONS -> "已打开通知栏" to "NOTIFICATIONS_FAILED"
        }
        return if (service.performGlobalAction(code)) {
            result(true, ActionMethod.GLOBAL_ACTION, label, start)
        } else {
            result(false, ActionMethod.GLOBAL_ACTION, "$label：系统未接受该动作", start, errorCode = errorCode)
        }
    }

    // ---- helpers --------------------------------------------------------------------------------

    /** How a dispatched gesture actually ended. ABORTED is distinct from a failed gesture. */
    private enum class GestureOutcome { COMPLETED, FAILED, TIMEOUT, ABORTED }

    /**
     * Waits for a gesture with a timeout tied to its duration. It also polls the bridge's
     * abort generation: when the screen goes off or the service dies, the wait ends at once
     * and is reported as ABORTED rather than as a failed action.
     */
    private suspend fun awaitGesture(
        gesture: android.accessibilityservice.GestureDescription,
        timeoutMs: Long
    ): GestureOutcome = suspendCancellableCoroutine { cont ->
        val abortGeneration = AccessibilityBridge.currentAbortGeneration
        val timeoutRunnable = Runnable {
            if (cont.isActive) cont.resume(GestureOutcome.TIMEOUT)
        }

        val abortPoller = object : Runnable {
            override fun run() {
                if (!cont.isActive) return
                if (AccessibilityBridge.currentAbortGeneration != abortGeneration) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    cont.resume(GestureOutcome.ABORTED)
                } else {
                    mainHandler.postDelayed(this, ABORT_POLL_MS)
                }
            }
        }

        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gesture: android.accessibilityservice.GestureDescription?) {
                mainHandler.removeCallbacks(timeoutRunnable)
                mainHandler.removeCallbacks(abortPoller)
                Log.d("TaskWorkGesture", "callback=completed")
                if (cont.isActive) cont.resume(GestureOutcome.COMPLETED)
            }

            override fun onCancelled(gesture: android.accessibilityservice.GestureDescription?) {
                mainHandler.removeCallbacks(timeoutRunnable)
                mainHandler.removeCallbacks(abortPoller)
                Log.d("TaskWorkGesture", "callback=cancelled")
                if (cont.isActive) cont.resume(GestureOutcome.FAILED)
            }
        }

        val liveService = service
        val dispatched = liveService.dispatchGesture(gesture, callback, mainHandler)
        Log.d(
            "TaskWorkGesture",
            "dispatch=$dispatched capabilities=${liveService.serviceInfo?.capabilities} " +
                "root=${liveService.rootInActiveWindow?.packageName?.toString() ?: "-"}"
        )
        if (!dispatched) {
            mainHandler.removeCallbacks(timeoutRunnable)
            mainHandler.removeCallbacks(abortPoller)
            if (cont.isActive) cont.resume(GestureOutcome.FAILED)
        } else {
            mainHandler.postDelayed(timeoutRunnable, timeoutMs)
            mainHandler.postDelayed(abortPoller, ABORT_POLL_MS)
        }
        cont.invokeOnCancellation {
            mainHandler.removeCallbacks(timeoutRunnable)
            mainHandler.removeCallbacks(abortPoller)
        }
    }

    private fun gestureResult(outcome: GestureOutcome, verb: String, start: Long): ActionResult =
        when (outcome) {
            GestureOutcome.COMPLETED ->
                result(true, ActionMethod.GESTURE, "${verb}成功", start)
            GestureOutcome.FAILED ->
                result(false, ActionMethod.GESTURE, "${verb}未被系统确认", start,
                    errorCode = "GESTURE_UNCONFIRMED")
            GestureOutcome.TIMEOUT ->
                result(false, ActionMethod.GESTURE, "${verb}超时未获确认", start,
                    errorCode = "GESTURE_TIMEOUT")
            GestureOutcome.ABORTED ->
                result(false, ActionMethod.GESTURE,
                    "任务已中止（屏幕关闭或服务中断）；${verb}结果未确认，可能已产生部分效果，请先重新读屏",
                    start, errorCode = "ABORTED")
        }

    private fun buildGesture(
        path: Path,
        durationMs: Long
    ): android.accessibilityservice.GestureDescription {
        val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(
            path, 0L, durationMs
        )
        return android.accessibilityservice.GestureDescription.Builder()
            .addStroke(stroke)
            .build()
    }

    private fun hasAction(node: AccessibilityNodeInfo, action: Int): Boolean =
        node.actionList.any { it.id == action }

    private fun clickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        walkAncestor(node) { it.isClickable && hasAction(it, AccessibilityNodeInfo.ACTION_CLICK) }

    private fun longClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        walkAncestor(node) { it.isLongClickable && hasAction(it, AccessibilityNodeInfo.ACTION_LONG_CLICK) }

    private fun walkAncestor(
        node: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        val visited = ArrayList<AccessibilityNodeInfo>()
        var current = node.parent
        var hops = 0
        while (current != null && hops < MAX_ANCESTOR_HOPS) {
            visited.add(current)
            if (predicate(current)) {
                val matched = current
                visited.forEach { if (it !== matched) runCatching { it.recycle() } }
                return matched
            }
            current = current.parent
            hops++
        }
        visited.forEach { runCatching { it.recycle() } }
        return null
    }

    private fun scrollVector(b: Rect, direction: Int): IntArray {
        val centerX = b.centerX()
        val centerY = b.centerY()
        val dx = (b.width() * SCROLL_RATIO_NUM / SCROLL_RATIO_DEN / 2)
        val dy = (b.height() * SCROLL_RATIO_NUM / SCROLL_RATIO_DEN / 2)
        return when (direction) {
            ScrollDirection.UP, ScrollDirection.BACKWARD ->
                intArrayOf(centerX, centerY - dy, centerX, centerY + dy)
            ScrollDirection.DOWN, ScrollDirection.FORWARD ->
                intArrayOf(centerX, centerY + dy, centerX, centerY - dy)
            ScrollDirection.LEFT ->
                intArrayOf(centerX + dx, centerY, centerX - dx, centerY)
            ScrollDirection.RIGHT ->
                intArrayOf(centerX - dx, centerY, centerX + dx, centerY)
            else -> intArrayOf(centerX, centerY + dy, centerX, centerY - dy)
        }
    }

    /**
     * Long, deliberate drag across most of a page. Unlike [scrollVector], this is not a
     * small list nudge: it deliberately leaves a visible overlap so the next question's
     * heading and first line stay on screen together.
     */
    private fun pageScrollVector(b: Rect, direction: Int): IntArray {
        val centerX = b.centerX()
        val centerY = b.centerY()
        val dx = b.width() * PAGE_SCROLL_RATIO_NUM / PAGE_SCROLL_RATIO_DEN / 2
        val dy = b.height() * PAGE_SCROLL_RATIO_NUM / PAGE_SCROLL_RATIO_DEN / 2
        return when (direction) {
            ScrollDirection.UP, ScrollDirection.BACKWARD ->
                intArrayOf(centerX, centerY - dy, centerX, centerY + dy)
            ScrollDirection.DOWN, ScrollDirection.FORWARD ->
                intArrayOf(centerX, centerY + dy, centerX, centerY - dy)
            else -> intArrayOf(centerX, centerY + dy, centerX, centerY - dy)
        }
    }

    private fun boundsOf(node: AccessibilityNodeInfo): Rect =
        Rect().also { node.getBoundsInScreen(it) }

    private fun now(): Long = android.os.SystemClock.uptimeMillis()

    private fun result(
        success: Boolean,
        method: ActionMethod,
        message: String,
        start: Long,
        needsRefresh: Boolean = true,
        errorCode: String? = null,
        launchedPackage: String? = null
    ): ActionResult = ActionResult(
        success = success,
        method = method,
        message = message,
        durationMs = now() - start,
        foregroundPackage = AccessibilityBridge.lastForegroundPackage,
        needsRefresh = needsRefresh,
        errorCode = errorCode,
        launchedPackage = launchedPackage
    )

    companion object {
        private const val TAP_DURATION_MS = 100L
        /** Upper bounds for conditional waits; SETTLE_POLL_MS controls responsiveness. */
        private const val FOCUS_SETTLE_MS = 250L
        private const val PASTE_SETTLE_MS = 350L
        private const val SETTLE_POLL_MS = 30L
        private const val PERF_TAG = "TaskWorkPerf"
        private const val LONG_PRESS_EXTRA = 500
        private const val GESTURE_TIMEOUT_MARGIN = 500L
        private const val MIN_SWIPE_MS = 100L
        private const val MAX_SWIPE_MS = 2000L
        private const val SCROLL_GESTURE_MS = 350L
        private const val MAX_ANCESTOR_HOPS = 3
        private const val SCROLL_RATIO_NUM = 7
        private const val SCROLL_RATIO_DEN = 10
        // A page turn leaves ~18% overlap, so the next question heading and first line are
        // visible together instead of showing only the border of the next card.
        private const val PAGE_SCROLL_RATIO_NUM = 82
        private const val PAGE_SCROLL_RATIO_DEN = 100
        private const val PAGE_SCROLL_MS = 450L
        private const val PAGE_SCROLL_MIN_HEIGHT_RATIO = 0.45f
        private const val PAGE_SCROLL_MIN_WIDTH_RATIO = 0.50f
        private const val ABORT_POLL_MS = 60L
    }
}
