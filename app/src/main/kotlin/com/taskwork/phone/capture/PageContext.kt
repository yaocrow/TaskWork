package com.taskwork.phone.capture

import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.model.ScreenSnapshot

/**
 * Stable identity of the page context around an action.
 *
 * The post-click "skip the content wait" fast path is only safe for an in-place update
 * (a counter, toggle or selection). When the last requested click navigates to another
 * activity, opens a dialog or switches app, the window layout changes and the loop must
 * keep the full settling wait instead of racing the transition.
 *
 * Deliberately excludes text, window ids, layers and bounds: those churn during ordinary
 * recomposition or counter updates. Package, window type, title, active flag, the shallow
 * layout shape and interactive-node counts together distinguish an in-place update from
 * a navigation that keeps the same Activity title.
 */
object PageContext {

    fun signature(snapshot: ScreenSnapshot?): String {
        if (snapshot == null) return "none"
        val windows = snapshot.windows
            .map { window ->
                "${window.type}|${window.packageName.orEmpty()}|" +
                    "${window.title.orEmpty()}|${window.isActive}|" +
                    "root=${window.root?.let { layoutShape(it) } ?: "-"}"
            }
            .sorted()
        val clickable = snapshot.flatNodes.count { it.clickable }
        val scrollable = snapshot.flatNodes.count { it.scrollable }
        val editable = snapshot.flatNodes.count { it.editable }
        return buildString {
            append(snapshot.foregroundPackage.orEmpty())
            append('#')
            append(windows.size)
            append('#')
            append(windows.joinToString(";"))
            append("#nodes=")
            append(snapshot.flatNodes.size)
            append("#click=")
            append(clickable)
            append("#scroll=")
            append(scrollable)
            append("#edit=")
            append(editable)
        }
    }

    /** Shallow, text-free layout shape; class/view-id/child counts survive a counter update. */
    private fun layoutShape(node: ScreenNode, depth: Int = 0): String {
        val shape = buildString {
            append(node.className)
            append('|')
            append(node.viewId.orEmpty())
            append('|')
            append(node.children.size)
            append('|')
            append(if (node.clickable) '1' else '0')
            append(if (node.scrollable) '1' else '0')
            append(if (node.editable) '1' else '0')
        }
        if (depth >= 2) return shape
        return shape + "[" + node.children.take(8).joinToString(",") { child ->
            layoutShape(child, depth + 1)
        } + "]"
    }

    /**
     * Stable page identity for the explicit-repeat budget. Use only the active application
     * window, and only its package/title/class path: counter pixels, IME visibility, background
     * windows and node counts must not look like a navigation.
     */
    fun pageIdentity(snapshot: ScreenSnapshot?): String {
        if (snapshot == null) return "none"
        val activeApp = snapshot.windows.firstOrNull {
            it.type == TYPE_APPLICATION && it.isActive
        } ?: snapshot.windows.firstOrNull { it.type == TYPE_APPLICATION }
        activeApp ?: return "${snapshot.foregroundPackage.orEmpty()}#no-app-window"
        return buildString {
            append(activeApp.packageName.orEmpty())
            append('#')
            append(activeApp.title.orEmpty())
            append('#')
            append(activeApp.root?.let { classPath(it) } ?: "-")
        }
    }

    private fun classPath(node: ScreenNode, depth: Int = 0): String {
        val shape = node.className
        if (depth >= 3) return shape
        return shape + "[" + node.children.take(3).joinToString(",") { child ->
            classPath(child, depth + 1)
        } + "]"
    }

    /** True when the action stayed on the same page context (no navigation/dialog/app switch). */
    fun unchanged(before: ScreenSnapshot?, after: ScreenSnapshot?): Boolean =
        signature(before) == signature(after)

    private const val TYPE_APPLICATION = 1
}