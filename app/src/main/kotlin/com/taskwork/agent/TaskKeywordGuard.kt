package com.taskwork.agent

/**
 * Keeps a model from "improving" a name the user already wrote.
 *
 * The model occasionally rewrites a proper noun into a lookalike even when the task string
 * is exact. A prompt rule alone cannot guarantee the bytes that reach the device, so the
 * last step before execution restores the literal keyword only when the model's text is a
 * near miss of it.
 *
 * This is deliberately narrow: unrelated text (an answer, a URL, a form value) is never
 * replaced, and a completely different keyword is left alone for the model to explain.
 */
object TaskKeywordGuard {

    private val QUOTED = Regex("""[「“"'《]([^」”"'》]{1,40})[」”"'》]""")

    private val CN_SEARCH = Regex(
        """(?:搜索|查找|搜)(?:一下)?[：:]?\s*([^，。；;、\s]+?)(?=并|然后|再|，|。|；|$)"""
    )

    private val QUOTED_INPUT = Regex(
        """(?:输入|填写)(?:一下)?(?:内容|文本|文字)?[：:]?[^\S]{0,4}[「“"'《]([^」”"'》]{1,80})"""
    )

    /** Bare ASCII values after 输入/填写, e.g. "输入TaskWork，然后..." or "fill in hello". */
    private val BARE_INPUT = Regex(
        """(?:输入|填写|fill\s+in|type)\s*(?:内容|文本|文字)?[：:]?\s*([A-Za-z0-9][A-Za-z0-9 ._@+\-]{0,60}?)(?=然后|再|，|。|；|;|$)""",
        RegexOption.IGNORE_CASE
    )

    private val EN_SEARCH = Regex(
        """(?:search|find)\s+(?:for\s+)?([A-Za-z0-9][A-Za-z0-9 .&'_-]{1,40}?)(?=\s+and\s+|\s+then\s+|[,.]|$)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Extracts a literal the user explicitly asked to type into a field. Quoted Chinese
     * text wins; an unquoted ASCII token after 输入/填写 is also treated as literal.
     * This is intentionally narrower than [extractKeyword]: it only applies to typing.
     */
    fun extractInputLiteral(task: String): String? {
        val clean = task.trim()
        if (clean.isEmpty()) return null
        QUOTED_INPUT.find(clean)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.trimEnd('。', '，', '；', ';', ',', '.')
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        BARE_INPUT.find(clean)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.trimEnd('。', '，', '；', ';', ',', '.')
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        return null
    }

    /**
     * Forces an explicit input literal over a model-produced field value. Unlike
     * [apply], this is not limited to near misses: the user already marked the exact
     * text, so an App name or a longer sentence must not leak into the field.
     */
    fun applyInputLiteral(action: AgentAction, literal: String?): AgentAction {
        if (literal.isNullOrBlank()) return action
        return when (action) {
            is AgentAction.InputText ->
                if (action.text == literal) action else action.copy(text = literal)
            is AgentAction.InputTextAt ->
                if (action.text == literal) action else action.copy(text = literal)
            else -> action
        }
    }

    /** Extracts the literal search phrase from a task. Quoted text wins because the user
     * explicitly marked it; otherwise the phrase after 搜索/查找 or search/find is used.
     */
    fun extractKeyword(task: String): String? {
        val clean = task.trim()
        if (clean.isEmpty()) return null

        QUOTED.find(clean)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.trimEnd('。', '，', '；', ';', ',', '.')
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }

        CN_SEARCH.find(clean)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.trimEnd('。', '，', '；', ';', ',', '.')
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }

        EN_SEARCH.find(clean)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.trimEnd('。', '，', '；', ';', ',', '.')
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }

        return null
    }

    /** Replaces only a near-miss text with the literal keyword; unrelated text is untouched. */
    fun apply(action: AgentAction, keyword: String?): AgentAction {
        if (keyword.isNullOrBlank()) return action
        return when (action) {
            is AgentAction.InputText -> {
                if (isNearMiss(action.text, keyword)) action.copy(text = keyword) else action
            }
            is AgentAction.InputTextAt -> {
                if (isNearMiss(action.text, keyword)) action.copy(text = keyword) else action
            }
            else -> action
        }
    }

    /**
     * True when [candidate] is one or two edits away from [keyword], or one is a prefix of
     * the other. That covers the common "one lookalike character" and "dropped suffix"
     * mistakes without touching a genuinely different value.
     */
    fun isNearMiss(candidate: String, keyword: String): Boolean {
        val a = candidate.trim()
        val b = keyword.trim()
        if (a.isEmpty() || b.isEmpty() || a == b) return false
        if (a.startsWith(b) || b.startsWith(a)) return true
        if (a.length == b.length) {
            var edits = 0
            for (i in a.indices) {
                if (a[i] != b[i]) {
                    edits += 1
                    if (edits > 2) return false
                }
            }
            return edits in 1..2
        }
        if (kotlin.math.abs(a.length - b.length) != 1) return false
        return oneDeletionApart(a, b) || oneDeletionApart(b, a)
    }

    private fun oneDeletionApart(longer: String, shorter: String): Boolean {
        if (longer.length != shorter.length + 1) return false
        var i = 0
        var j = 0
        var skipped = false
        while (i < longer.length && j < shorter.length) {
            if (longer[i] == shorter[j]) {
                i += 1
                j += 1
            } else if (!skipped) {
                skipped = true
                i += 1
            } else {
                return false
            }
        }
        return true
    }
}
