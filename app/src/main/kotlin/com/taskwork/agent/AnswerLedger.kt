package com.taskwork.agent

import kotlinx.serialization.Serializable

/** One answer the model recorded locally while working through a question or worksheet. */
@Serializable
data class AnswerEntry(
    val question: String,
    val answer: String,
    /** Free-form hint from the model: high / medium / low. Null means unspecified. */
    val confidence: String? = null
) {
    val isLowConfidence: Boolean
        get() = confidence?.lowercase() in LOW_CONFIDENCE

    private companion object {
        val LOW_CONFIDENCE = setOf("low", "低", "不确定")
    }
}

/**
 * Per-run answer notebook.
 *
 * The agent loop is stateless between model calls except for the short action history. On a
 * long worksheet that is not enough: after scrolling, the model can forget which questions it
 * already answered and either skip one or overwrite a correct answer. This ledger is a compact,
 * local record injected into every prompt and shown in the task panel.
 *
 * It never touches the device and is included in generic run checkpoints so an explicit
 * same-task recovery can restore the notebook without restoring stale element ids or images.
 */
class AnswerLedger(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) {

    private val entries = LinkedHashMap<String, AnswerEntry>()

    val size: Int get() = entries.size
    fun isEmpty(): Boolean = entries.isEmpty()
    fun snapshot(): List<AnswerEntry> = entries.values.toList()

    /**
     * Records one answer. Recording the same question again replaces the old answer instead of
     * duplicating it (a retry after a failed verification is normal).
     */
    fun record(question: String, answer: String, confidence: String? = null): AnswerEntry {
        val cleanQuestion = question.trim().replace(Regex("\\s+"), " ").take(MAX_QUESTION_CHARS)
        val cleanAnswer = answer.trim().take(MAX_ANSWER_CHARS)
        require(cleanQuestion.isNotEmpty()) { "question must not be blank" }
        require(cleanAnswer.isNotEmpty()) { "answer must not be blank" }

        val entry = AnswerEntry(
            question = cleanQuestion,
            answer = cleanAnswer,
            confidence = confidence?.trim()?.takeIf { it.isNotEmpty() }?.take(12)
        )
        entries[questionKey(cleanQuestion)] = entry
        while (entries.size > maxEntries) {
            entries.remove(entries.keys.first())
        }
        return entry
    }

    /**
     * Seeds the ledger from a saved homework checkpoint. Blank entries are skipped and a later
     * entry for the same question replaces an earlier one, matching [record].
     */
    fun restore(saved: List<AnswerEntry>) {
        saved.takeLast(maxEntries).forEach { entry ->
            val question = entry.question.trim()
            val answer = entry.answer.trim()
            if (question.isEmpty() || answer.isEmpty()) return@forEach
            entries[questionKey(question)] = entry.copy(question = question, answer = answer)
        }
    }

    /** Compact block appended to the user prompt; empty when nothing has been recorded yet. */
    fun promptSection(): String {
        if (entries.isEmpty()) return ""
        return buildString {
            appendLine("—— 答题记录（本地登记；只供核对，不代表已经成功输入）——")
            entries.values.forEachIndexed { index, entry ->
                append(index + 1).append(". ").appendLine(entry.render())
            }
        }
    }

    /** Plain list used in the final result message and the task panel. */
    fun summary(): String = entries.values
        .mapIndexed { index, entry -> "${index + 1}. ${entry.render()}" }
        .joinToString("\n")

    companion object {
        const val DEFAULT_MAX_ENTRIES = 50
        private const val MAX_QUESTION_CHARS = 120
        private const val MAX_ANSWER_CHARS = 400

        /**
         * Merges one entry into an immutable list for UI state, replacing an earlier answer to
         * the same question and keeping the original ordering.
         */
        fun merge(existing: List<AnswerEntry>, entry: AnswerEntry): List<AnswerEntry> {
            val key = questionKey(entry.question)
            if (existing.none { questionKey(it.question) == key }) return existing + entry
            return existing.map { if (questionKey(it.question) == key) entry else it }
        }

        /**
         * "第3题 12+7=?" and a bare "3" identify the same question; a sentence that merely
         * starts with a number ("12+7=?") does not, because it has no number separator.
         */
        fun questionKey(question: String): String {
            val normalized = normalizeDigits(question.trim())
            Regex("^第\\s*(\\d{1,3})\\s*题").find(normalized)?.let {
                return "n:" + it.groupValues[1]
            }
            Regex("^(\\d{1,3})\\s*[.、:：)）]").find(normalized)?.let {
                return "n:" + it.groupValues[1]
            }
            if (normalized.matches(Regex("\\d{1,3}"))) return "n:$normalized"
            return "q:" + normalized.lowercase().take(48)
        }

        private fun normalizeDigits(text: String): String = buildString(text.length) {
            for (ch in text) {
                append(if (ch in '０'..'９') ('0' + (ch - '０')) else ch)
            }
        }
    }
}

private fun AnswerEntry.render(): String {
    val confidence = when {
        confidence.isNullOrBlank() -> ""
        isLowConfidence -> "（低置信度，建议核对）"
        else -> ""
    }
    return "$question → $answer$confidence"
}
