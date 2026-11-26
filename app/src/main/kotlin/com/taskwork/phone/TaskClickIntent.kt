package com.taskwork.phone

/**
 * Recognises a user instruction that explicitly requires more than one click on the same target.
 *
 * The click-repeat guard exists to protect "只点击一次" tasks from a stale accessibility tree.
 * It must not override the opposite intent: when the user asks for two clicks, a double click,
 * or repeated clicks, suppressing the second action would execute the task incorrectly.
 *
 * This is deliberately a small local language check, not a general task parser. It only decides
 * whether the guard should stay armed for this run; all execution and risk checks stay unchanged.
 */
internal object TaskClickIntent {

    private val negatedClick = Regex(
        """(?:不要|不得|不准|禁止|避免|勿|别)\s*(?:再|重复|连续|反复|多次)?\s*(?:点击|点按|单击|轻点)(?:第?[0-9一二三四五六七八九十]+次|一次|一下)?"""
    )

    private val doubleClick = Regex("""双击|双点""")

    private val repeatVerb = Regex(
        """(?:连续|反复|多次|重复|重新|再次?)\s*(?:点击|点按|单击|轻点)"""
    )

    private val againOnce = Regex("""再\s*点\s*(?:一次|一下)""")

    /**
     * A count immediately after a click verb, e.g. "点击按钮 3 次" or "连续点击两次".
     * The window is bounded so a later sentence like "确认已点击次数为 2" does not become
     * a repeat instruction for this button.
     */
    private val chineseCount = Regex(
        """(?:点击|点按|单击|轻点)[^。！？；\n]{0,40}?([0-9一二三四五六七八九十两]+)\s*(?:次|下)"""
    )

    private val englishCount = Regex(
        """(?:click|tap)[^.!?;\n]{0,40}?(\d+)(?:times|clicks?)""",
        RegexOption.IGNORE_CASE
    )

    private val englishTwice = Regex(
        """(?:click|tap)[^.!?;\n]{0,40}?twice""",
        RegexOption.IGNORE_CASE
    )

    private val chineseDigits = mapOf(
        "一" to 1, "两" to 2, "二" to 2, "三" to 3, "四" to 4,
        "五" to 5, "六" to 6, "七" to 7, "八" to 8, "九" to 9, "十" to 10
    )

    /** Matches the task step budget, so a malformed count cannot create a click storm. */
    const val MAX_REPEAT_CLICKS = 10

    /**
     * The number of clicks the user asked for, or 0 when this is a normal single-click task.
     * Ambiguous repeat verbs ("连续点击", "重复点击", "再次点击") mean two, because that is the
     * smallest useful repeat and anything beyond it is still guarded.
     */
    fun requestedRepeatClicks(task: String): Int {
        val positive = positiveText(task)
        if (positive.isEmpty()) return 0

        if (doubleClick.containsMatchIn(positive)) return 2

        val counted = listOfNotNull(
            chineseCount.find(positive)?.groupValues?.getOrNull(1)?.let(::parseCount),
            englishCount.find(positive)?.groupValues?.getOrNull(1)?.toIntOrNull()
        ).maxOrNull() ?: 0
        if (counted >= 2) return counted.coerceAtMost(MAX_REPEAT_CLICKS)

        return when {
            againOnce.containsMatchIn(positive) -> 2
            repeatVerb.containsMatchIn(positive) -> 2
            englishTwice.containsMatchIn(positive) -> 2
            else -> 0
        }
    }

    fun requestsRepeatedClick(task: String): Boolean = requestedRepeatClicks(task) >= 2

    private fun positiveText(task: String): String {
        val compact = task.replace(Regex("""\s+"""), "")
        if (compact.isEmpty()) return ""
        // "不要重复点击" is the opposite of a repeat request. Remove those clauses before
        // looking for positive intent so the safety guard is not disabled by a prohibition.
        return compact.replace(negatedClick, "")
    }

    private fun parseCount(raw: String): Int? {
        raw.toIntOrNull()?.let { return it }
        if (raw == "十") return 10
        // Only ordinary one-character counts are needed by these instructions. Anything
        // longer (e.g. "二十三") is left unrecognised rather than guessed.
        return chineseDigits[raw]
    }
}
