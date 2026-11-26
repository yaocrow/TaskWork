package com.taskwork.ui.chat

/**
 * Merges a resumed stream into the answer it continues.
 *
 * Some models answer "continue" by repeating the tail they were given before writing new
 * text. Appending that verbatim would duplicate sentences in the transcript, so the longest
 * meaningful suffix/prefix overlap is dropped. The minimum is deliberately long enough that
 * a coincidental one- or two-character match is never treated as repetition.
 */
object ContinuationText {

    const val MIN_OVERLAP = 16
    const val MAX_OVERLAP = 2_000

    fun merge(prefix: String, addition: String): String {
        if (prefix.isEmpty()) return addition
        if (addition.isEmpty()) return prefix
        val limit = minOf(prefix.length, addition.length, MAX_OVERLAP)
        var overlap = 0
        for (candidate in limit downTo MIN_OVERLAP) {
            if (prefix.regionMatches(prefix.length - candidate, addition, 0, candidate)) {
                overlap = candidate
                break
            }
        }
        return prefix + addition.drop(overlap)
    }
}
