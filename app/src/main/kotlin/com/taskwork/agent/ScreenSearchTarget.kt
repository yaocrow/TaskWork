package com.taskwork.agent

import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.model.ScreenSnapshot

/**
 * App-agnostic search-field detection for the local search fast path.
 *
 * The model is still responsible for opening an app and for tasks with follow-up actions.
 * Once a screen exposes an editable field whose own text/description/hint/view-id clearly
 * says "search", a simple search can be filled and submitted without another model round.
 * A plain EditText without search semantics is deliberately not guessed: it could be a
 * login field, a chat composer or a form field.
 */
object ScreenSearchTarget {
    private val SEARCH_WORDS = listOf("搜索", "查找", "search", "query", "find")

    fun findEditableSearchField(snapshot: ScreenSnapshot): ScreenNode? {
        val visible = snapshot.elements.filter { element ->
            element.enabled &&
                element.elementId > 0 &&
                !element.bounds.isEmpty &&
                !element.bounds.intersect(snapshot.displayBounds).isEmpty
        }
        return visible.firstOrNull { node ->
            node.editable &&
                !node.isSecretInput &&
                isSearchLike(node)
        }
    }

    /**
     * A clickable, non-editable search entry (a search bar or search icon) that opens the
     * app's search page. This is only used after the agent is already inside a target app,
     * and never on TaskWork itself, so a "搜索当前对话" icon is not mistaken for an app search.
     */
    fun findSearchEntry(snapshot: ScreenSnapshot): ScreenNode? {
        val visible = snapshot.flatNodes.filter { element ->
            element.enabled &&
                element.elementId > 0 &&
                element.clickable &&
                !element.editable &&
                !element.bounds.isEmpty &&
                !element.bounds.intersect(snapshot.displayBounds).isEmpty
        }
        // Search bars are often a clickable container with an unclickable title child
        // ("在设置中搜索", "搜索"). Match the subtree label, then prefer the smallest
        // clickable container so a whole-page clickable root is not chosen.
        return visible
            .filter { node -> subtreeHasSearchLabel(node) }
            .minByOrNull { node -> node.bounds.area }
    }

    private fun subtreeHasSearchLabel(node: ScreenNode): Boolean {
        val label = labelOf(node)
        val excluded = listOf(
            "历史", "记录", "结果", "当前对话", "对话", "清除", "取消", "返回"
        ).any { label.contains(it) }
        if (!excluded && isSearchLike(node)) return true
        return node.children.any { child -> subtreeHasSearchLabel(child) }
    }

    fun isSearchLike(node: ScreenNode): Boolean {
        val haystack = labelOf(node).lowercase()
        return SEARCH_WORDS.any { haystack.contains(it) }
    }

    private fun labelOf(node: ScreenNode): String =
        listOfNotNull(node.text, node.description, node.hint, node.viewId).joinToString(" ")
}