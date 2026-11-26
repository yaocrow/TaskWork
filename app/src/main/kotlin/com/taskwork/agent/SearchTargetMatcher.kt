package com.taskwork.agent

import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.ocr.OcrObservation

/**
 * Local, app-independent search evidence.
 *
 * A search field always contains the query; counting it as a result turns
 * "没有结果" into a false success. Only non-editable nodes can confirm a hit.
 * A no-result marker plus the same query in an editable field is evidence that
 * the search was submitted and the app explicitly reported an empty result.
 */
internal object SearchTargetMatcher {

    private val NO_RESULT_WORDS = listOf(
        "没有结果", "无结果", "未找到", "找不到", "没有找到",
        "no results", "no result", "nothing found", "no matches"
    )

    fun count(snapshot: ScreenSnapshot, target: String): Int =
        snapshot.flatNodes
            .filterNot { it.editable }
            .sumOf { node ->
                countOccurrences(
                    listOfNotNull(node.text, node.description, node.hint)
                        .joinToString(" "),
                    target
                )
            }

    /**
     * True when the current screen shows an explicit empty-result state for [target]
     * and the query is still present in an editable search field.
     */
    fun isSearchMiss(
        snapshot: ScreenSnapshot,
        target: String,
        ocr: OcrObservation? = null
    ): Boolean {
        if (channelConflict(snapshot, target, ocr) != null) return false
        if (!hasNoResultMarker(snapshot)) return false
        if (count(snapshot, target) == 0 && hasQueryInEditable(snapshot, target)) {
            return true
        }
        // A search page can keep the query as a non-editable toolbar title after the
        // editable field has gone away. That title is query evidence, not a result row.
        return hasTargetOnlyInHeader(snapshot, target)
    }

    /**
     * A real cross-channel conflict: the UI tree reports an explicit empty result, but the
     * local OCR of the same frame sees the target below the header area. The tree may be
     * truncated or a custom row may have no text node, so this must not be reported as
     * NOT_FOUND; the caller should defer to the model/vision instead of silently accepting
     * the tree-only verdict.
     */
    fun channelConflict(
        snapshot: ScreenSnapshot,
        target: String,
        ocr: OcrObservation?
    ): String? {
        if (ocr?.ok != true || !hasNoResultMarker(snapshot)) return null
        if (!ocrTargetBelowHeader(snapshot, target, ocr)) return null
        return "UI 树显示无结果，但 OCR 在结果区识别到「$target」"
    }

    private fun ocrTargetBelowHeader(
        snapshot: ScreenSnapshot,
        target: String,
        ocr: OcrObservation
    ): Boolean {
        val headerBottom = snapshot.displayBounds.top +
            (snapshot.displayBounds.height * 0.12).toInt()
        return ocr.lines.any { line ->
            !line.uncertain &&
                line.confidence >= 0.5f &&
                line.bounds.top > headerBottom &&
                countOccurrences(line.text, target) > 0
        }
    }

    private fun hasQueryInEditable(snapshot: ScreenSnapshot, target: String): Boolean {
        val normalizedTarget = normalize(target)
        if (normalizedTarget.isEmpty()) return false
        return snapshot.flatNodes.any { node ->
            node.editable && normalize(
                listOfNotNull(node.text, node.description, node.hint).joinToString(" ")
            ).contains(normalizedTarget)
        }
    }

    private fun hasTargetOnlyInHeader(snapshot: ScreenSnapshot, target: String): Boolean {
        val matches = snapshot.flatNodes.filterNot { it.editable }.filter { node ->
            countOccurrences(
                listOfNotNull(node.text, node.description, node.hint).joinToString(" "),
                target
            ) > 0
        }
        if (matches.isEmpty()) return false
        val headerBottom = snapshot.displayBounds.top +
            (snapshot.displayBounds.height * 0.12).toInt()
        return matches.all { node -> node.bounds.top <= headerBottom && !node.clickable }
    }

    private fun hasNoResultMarker(snapshot: ScreenSnapshot): Boolean =
        snapshot.flatNodes.any { node ->
            if (node.editable) return@any false
            val text = normalize(
                listOfNotNull(node.text, node.description, node.hint).joinToString(" ")
            )
            NO_RESULT_WORDS.any { word -> text.contains(normalize(word)) }
        }

    private fun countOccurrences(haystack: String, needle: String): Int {
        val target = normalize(needle)
        val text = normalize(haystack)
        if (target.isEmpty()) return 0
        var count = 0
        var start = 0
        while (true) {
            val index = text.indexOf(target, start)
            if (index < 0) break
            count++
            start = index + target.length
        }
        return count
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9\\u4e00-\\u9fa5]"), "")
}