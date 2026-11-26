package com.taskwork.phone

import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.model.ScreenSnapshot

/**
 * Finds the control that submits a search, without knowing any app's layout.
 *
 * Many apps expose the visible word "搜索"/"search" on a `TextView` or icon label while the
 * actual click handler sits on an ancestor container. The old fallback only looked at
 * `clickable` nodes, so it missed exactly those apps. This resolver walks the captured tree,
 * finds a search-labelled node, and maps it to the nearest reasonably-sized clickable ancestor.
 *
 * It is deliberately pure Kotlin: the same rules are unit-testable and do not depend on the
 * foreground package, a resource id, or a specific search screen.
 */
internal object SearchControlResolver {

    data class Control(
        /** Node that carried the visible "搜索"/"search" label. */
        val labelNode: ScreenNode,
        /** Node to click when it has an element id, otherwise its bounds centre is tapped. */
        val actionNode: ScreenNode,
        val viaClickableAncestor: Boolean
    ) {
        val label: String get() = labelOf(labelNode)
    }

    fun find(snapshot: ScreenSnapshot, limit: Int = 3): List<Control> {
        if (limit <= 0) return emptyList()
        val display = snapshot.displayBounds
        if (display.isEmpty) return emptyList()

        val parentOf = HashMap<ScreenNode, ScreenNode>()
        snapshot.flatNodes.forEach { parent ->
            parent.children.forEach { child -> parentOf[child] = parent }
        }

        val scored = ArrayList<Pair<Control, Int>>()
        snapshot.flatNodes.forEach { node ->
            if (node.editable || node.password) return@forEach
            if (node.bounds.isEmpty) return@forEach
            if (node.bounds.intersect(display).isEmpty) return@forEach
            val label = labelOf(node)
            if (!isSearchLabel(label)) return@forEach

            val clickableAncestor = nearestClickableAncestor(node, parentOf, display)
            val actionNode = clickableAncestor ?: node
            // A bare heading such as "搜索历史" is filtered by isSearchLabel; a node without
            // any number or clickable ancestor is still useful because tapping its centre
            // usually bubbles to the real button in Android's view hierarchy.
            val control = Control(
                labelNode = node,
                actionNode = actionNode,
                viaClickableAncestor = clickableAncestor != null
            )
            scored += control to score(node, actionNode, display)
        }

        return scored
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { it.actionNode.key.fingerprint() }
            .take(limit)
    }

    /** The nearest clickable ancestor that is still a control-sized region. */
    private fun nearestClickableAncestor(
        node: ScreenNode,
        parentOf: Map<ScreenNode, ScreenNode>,
        display: com.taskwork.phone.model.ScreenRect
    ): ScreenNode? {
        var current = parentOf[node]
        var hops = 0
        while (current != null && hops < MAX_ANCESTOR_HOPS) {
            if (current.clickable && current.enabled && !current.editable &&
                !current.bounds.isEmpty &&
                current.bounds.area <= display.area * MAX_CONTROL_AREA_RATIO
            ) {
                return current
            }
            current = parentOf[current]
            hops++
        }
        return null
    }

    private fun score(labelNode: ScreenNode, actionNode: ScreenNode, display: com.taskwork.phone.model.ScreenRect): Int {
        val normalized = normalize(labelOf(labelNode))
        var score = when {
            normalized == "搜索" || normalized == "search" || normalized == "go" ||
                normalized == "前往" -> 100
            normalized.contains("搜索") -> 82
            normalized.contains("search") -> 72
            normalized == "go" -> 60
            else -> 50
        }
        if (labelNode.clickable) score += 12
        if (actionNode.clickable) score += 8
        if (actionNode.elementId > 0) score += 4
        if (actionNode.bounds.area <= display.area / 6) score += 4
        if (normalize(labelOf(labelNode)).length > 12) score -= 6
        return score
    }

    private fun labelOf(node: ScreenNode): String =
        listOfNotNull(node.text, node.description, node.hint)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")

    private fun isSearchLabel(raw: String): Boolean {
        val text = normalize(raw)
        if (text.isEmpty()) return false
        if (EXCLUDED_ANY.any { text.contains(it) }) return false
        if (text == "go" || text == "前往") return true
        if (text.contains("搜索")) return true
        if (text.contains("search")) return true
        return false
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("""\s+"""), "")

    private const val MAX_ANCESTOR_HOPS = 4
    private const val MAX_CONTROL_AREA_RATIO = 0.32

    private val EXCLUDED_ANY = listOf(
        "搜索历史", "搜索记录", "搜索发现", "热门搜索", "搜索设置", "搜索帮助",
        "搜索栏", "搜索框", "搜索建议", "搜索提示", "搜索范围",
        "searchhistory", "searchrecord", "recentsearch", "searchsetting",
        "searchhelp", "searchresult", "searchsuggestion", "searchfilter"
    )
}
