package com.taskwork.ui.chat

import com.taskwork.data.prompts.PromptTemplateRules

/**
 * Pure naming rules for turning a completed phone task into a reusable prompt.
 * They live outside the ViewModel so the prefix/suffix behavior is testable without Android.
 */
object PhoneTaskReuse {

    private val TASK_PREFIX = Regex("""^\s*手机任务\s*[：:]\s*""")
    private val WHITESPACE = Regex("""\s+""")

    fun templatePrompt(taskText: String): String =
        taskText.trim().take(PromptTemplateRules.MAX_PROMPT_CHARS)

    /**
     * A short, readable title from the first clause. Existing titles get a full-width
     * numeric suffix, and the final title always stays within the repository limit.
     */
    fun templateTitle(taskText: String, existingTitles: List<String>): String {
        val normalized = taskText.trim()
            .replace(TASK_PREFIX, "")
            .replace(WHITESPACE, " ")
            .trim()
        val base = normalized
            .substringBefore('，')
            .substringBefore('。')
            .substringBefore('；')
            .trim()
            .ifBlank { "手机任务" }
            .take(PromptTemplateRules.MAX_TITLE_CHARS)
            .trim()
            .ifBlank { "手机任务" }
        if (!isTaken(base, existingTitles)) return base

        for (index in 2..99) {
            val suffix = "（$index）"
            val candidate = base
                .take((PromptTemplateRules.MAX_TITLE_CHARS - suffix.length).coerceAtLeast(1))
                .trimEnd() + suffix
            if (!isTaken(candidate, existingTitles)) return candidate
        }
        return base
    }

    private fun isTaken(candidate: String, existingTitles: List<String>): Boolean =
        existingTitles.any { it.trim().equals(candidate.trim(), ignoreCase = true) }
}