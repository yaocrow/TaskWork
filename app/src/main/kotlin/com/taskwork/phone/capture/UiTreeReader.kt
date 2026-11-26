package com.taskwork.phone.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.taskwork.phone.model.ElementKey
import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.model.ScreenWindow
import com.taskwork.phone.model.ScreenSnapshot

/**
 * Reads the current accessibility windows into an immutable [ScreenSnapshot] in a single
 * traversal. Invisible/empty branches are pruned, node/depth/window counts are bounded,
 * and truncation is reported explicitly rather than silently dropping content.
 */
object UiTreeReader {

    const val MAX_NODES = 1500
    const val MAX_DEPTH = 60
    const val MAX_WINDOWS = 6
    private const val TYPE_APPLICATION = 1

    /**
     * Holds one capture: the immutable snapshot plus the platform objects that must stay
     * alive until the caller finishes acting on them.
     */
    class CaptureResult internal constructor(
        val snapshot: ScreenSnapshot,
        private val nativeNodes: List<AccessibilityNodeInfo>,
        private val nativeWindows: List<android.view.accessibility.AccessibilityWindowInfo>
    ) {
        @Volatile
        private var recycled = false

        fun nativeNode(ref: Int): AccessibilityNodeInfo? = nativeNodes.getOrNull(ref)

        fun recycle() {
            if (recycled) return
            recycled = true
            nativeNodes.forEach { runCatching { it.recycle() } }
            nativeWindows.forEach { runCatching { it.recycle() } }
        }
    }

    private class Counter {
        var nodes = 0
        var elements = 0
        var limitReached = false
    }

    fun capture(service: AccessibilityService, generation: Long): CaptureResult {
        val startedAtUptime = android.os.SystemClock.uptimeMillis()
        val a11yWindows: List<android.view.accessibility.AccessibilityWindowInfo> =
            service.windows ?: emptyList()

        val nativeNodes = ArrayList<AccessibilityNodeInfo>()
        val nativeWindows = ArrayList<android.view.accessibility.AccessibilityWindowInfo>()
        val screenWindows = ArrayList<ScreenWindow>()
        val flatNodes = ArrayList<ScreenNode>()
        val counter = Counter()
        var truncated = false

        val displayMetrics = service.resources.displayMetrics
        val displayBounds = ScreenRect(0, 0, displayMetrics.widthPixels, displayMetrics.heightPixels)
        val orientation = service.resources.configuration.orientation

        a11yWindows.forEachIndexed { index, window ->
            if (index >= MAX_WINDOWS) {
                truncated = true
                return@forEachIndexed
            }
            nativeWindows.add(window)
            // The IME is a separate window full of key labels; including it would flood the
            // prompt with "q w e r" and let the model click keys instead of setting text.
            if (window.type ==
                android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
            ) {
                return@forEachIndexed
            }
            val root: AccessibilityNodeInfo = window.root ?: return@forEachIndexed
            // Compose text-only recompositions do not bump structureVersion. Without this, a
            // repeated read can keep the previous counter value even though the pixels changed.
            runCatching { root.refresh() }
            val rootNode = buildNode(
                root,
                depth = 0,
                counter = counter,
                nativeNodes = nativeNodes,
                flatNodes = flatNodes,
                display = displayBounds
            )
            val windowBounds = Rect().also { window.getBoundsInScreen(it) }.toScreenRect()
            if (rootNode != null) {
                screenWindows.add(
                    ScreenWindow(
                        windowId = window.id,
                        type = window.type,
                        packageName = root.packageName?.toString(),
                        title = window.title?.toString(),
                        layer = window.layer,
                        bounds = windowBounds,
                        isActive = window.isActive,
                        root = rootNode
                    )
                )
            }
        }

        if (counter.limitReached) truncated = true

        val foregroundPackage = resolveForeground(screenWindows)
        val keyboardShown = a11yWindows.any {
            it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
        }

        val snapshot = ScreenSnapshot(
            screenId = "s$generation",
            generation = generation,
            foregroundPackage = foregroundPackage,
            orientation = orientation,
            displayBounds = displayBounds,
            windows = screenWindows,
            flatNodes = flatNodes,
            truncated = truncated,
            nodeLimitReached = counter.limitReached,
            keyboardShown = keyboardShown,
            capturedAtUptime = android.os.SystemClock.uptimeMillis()
        )
        android.util.Log.d(
            "TaskWorkPerf",
            "tree nodes=${counter.nodes} elements=${counter.elements} " +
                "ms=${android.os.SystemClock.uptimeMillis() - startedAtUptime} " +
                "truncated=$truncated windows=${screenWindows.size}"
        )
        return CaptureResult(snapshot, nativeNodes, nativeWindows)
    }

    private fun buildNode(
        node: AccessibilityNodeInfo,
        depth: Int,
        counter: Counter,
        nativeNodes: ArrayList<AccessibilityNodeInfo>,
        flatNodes: ArrayList<ScreenNode>,
        display: ScreenRect
    ): ScreenNode? {
        if (counter.limitReached) return null
        if (counter.nodes >= MAX_NODES) {
            counter.limitReached = true
            return null
        }

        val bounds = Rect().also { node.getBoundsInScreen(it) }.toScreenRect()
        // A subtree that is wholly outside the display cannot be tapped and is filtered out
        // of every prompt anyway. Prune it before reading its children: long WebViews and
        // RecyclerViews otherwise pay dozens of binder calls per off-screen row on every step.
        // Empty bounds are kept because some WebView/custom views report no geometry while
        // still exposing readable text.
        if (!bounds.isEmpty && bounds.intersect(display).isEmpty) {
            return null
        }
        val childNodes = ArrayList<ScreenNode>()
        if (depth < MAX_DEPTH) {
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                val built = buildNode(child, depth + 1, counter, nativeNodes, flatNodes, display)
                if (built != null) childNodes.add(built)
            }
        }

        val text = node.text?.toString()?.takeIf { it.isNotBlank() }
        val desc = node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
        val className = node.className?.toString().orEmpty()
        // Hint text is needed to classify secret input fields before screenshot masking.
        val hint = node.hintText?.toString()?.takeIf { it.isNotBlank() }
        // Note: the installed platform stub does not expose AccessibilityNodeInfo.getRoleDescription;
        // roleHint is therefore left null in this environment.
        val roleHint: String? = null

        val key = ElementKey(
            viewId = node.viewIdResourceName,
            className = className,
            roleHint = roleHint,
            text = text,
            description = desc,
            hint = hint,
            bounds = bounds,
            depth = depth
        )

        val ref = nativeNodes.size
        nativeNodes.add(node)
        counter.nodes++

        val clickable = node.isClickable
        val longClickable = node.isLongClickable
        val editable = node.isEditable
        val scrollable = node.isScrollable
        val checkable = node.isCheckable
        val checked = node.isChecked
        val selected = node.isSelected
        val focused = node.isFocused
        val enabledNode = node.isEnabled
        val password = node.isPassword
        val heading = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) node.isHeading else false
        val showingHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.isShowingHintText else false
        val interactive = clickable || longClickable || editable || scrollable ||
            checkable || heading || text != null || desc != null
        val elementId = if (interactive) {
            counter.elements++
            counter.elements
        } else {
            0
        }

        val screenNode = ScreenNode(
            ref = ref,
            elementId = elementId,
            key = key,
            children = childNodes,
            clickable = clickable,
            longClickable = longClickable,
            editable = editable,
            scrollable = scrollable,
            checkable = checkable,
            checked = checked,
            selected = selected,
            focused = focused,
            enabled = enabledNode,
            password = password,
            heading = heading,
            showingHint = showingHint,
            // These two fields are not consumed anywhere in the agent/prompt path. Reading
            // node.actions / node.actionList for every node added two binder round trips per
            // node on the main thread; keep the model fields at zero instead.
            scrollDirections = 0,
            supportedActions = 0
        )

        // Prune empty structural leaves that carry no usable content. A labelled but
        // non-clickable leaf is kept: login gates often expose only a caption such as
        // "手机号注册" while the actual button is an unlabelled custom view. Dropping the
        // caption hides the only readable evidence of a credential wall from detection.
        if (!interactive && childNodes.isEmpty() && hint == null) {
            return null
        }

        flatNodes.add(screenNode)
        return screenNode
    }

    /**
     * Prefer the active application window. The focused window can be the IME, which would
     * otherwise make the prompt claim "foreground app: Gboard" and break risk classification.
     */
    private fun resolveForeground(windows: List<ScreenWindow>): String? {
        windows.firstOrNull { it.type == TYPE_APPLICATION && it.isActive }?.let { return it.packageName }
        windows.firstOrNull { it.isActive && !it.isInputMethod }?.let { return it.packageName }
        windows.firstOrNull { it.type == TYPE_APPLICATION }?.let { return it.packageName }
        return windows.firstOrNull { !it.isInputMethod }?.packageName
    }

    private fun Rect.toScreenRect(): ScreenRect = ScreenRect(left, top, right, bottom)
}
