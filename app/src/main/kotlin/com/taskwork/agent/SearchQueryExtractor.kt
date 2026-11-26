package com.taskwork.agent

/**
 * Extracts the search query from a natural-language task without app-specific rules.
 *
 * Search boxes often carry placeholder text such as "框中输入“南宁东站”" in the UI
 * tree. Treating that placeholder as the target makes the completion card wrong and can
 * make a later "no result" check compare against text that no result row ever contains.
 * Quoted queries are handled first, then colon/space forms, then the raw text is cleaned
 * of common input-box prefixes.
 */
internal object SearchQueryExtractor {

    private val QUOTED = Regex(
        """(?:搜索|查找|输入|search\s*(?:for)?)[^“”「」'"\n]{0,12}[“「'"]+([^”」'"\n]{1,30})[”」'"]+""",
        RegexOption.IGNORE_CASE
    )

    private val COLON = Regex(
        """(?:搜索|查找|输入)[：:]\s*([^，。；,;\n]{1,30})"""
    )

    private val ZH = Regex(
        """(?:搜索|查找)[\s　]*([^，。；,;\n]{1,30})"""
    )

    private val EN_FOR = Regex(
        """search\s+for\s+([^，。；,;\n]{1,30})""",
        RegexOption.IGNORE_CASE
    )

    private val EN = Regex(
        """search\s+([^，。；,;\n]{1,30})""",
        RegexOption.IGNORE_CASE
    )

    private val PREFIXES = listOf(
        "框中输入", "框输入", "框内输入", "框里输入", "栏输入", "栏内输入",
        "输入框中输入", "搜索框中输入", "在搜索框中输入", "在输入框中输入",
        "输入框", "搜索框", "框中", "框内", "栏内", "栏中", "一下"
    )

    private val TRAILING_ACTION = Regex(
        """(?:并|然后|再|之后|后)(?:打开|点击|点开|进入|查看|选择|导航|搜索|提交|确认)?$"""
    )

    fun fromTask(task: String): String? {
        val patterns = listOf(QUOTED, COLON, ZH, EN_FOR, EN)
        for (pattern in patterns) {
            val raw = pattern.find(task)?.groupValues?.getOrNull(1) ?: continue
            val cleaned = clean(raw)
            if (cleaned.length >= 2) return cleaned
        }
        return null
    }

    private fun clean(raw: String): String {
        var value = raw.trim().trim('“', '”', '"', '\'', '「', '」', '：', ':', '，', ',')
        PREFIXES.forEach { prefix ->
            if (value.startsWith(prefix)) value = value.removePrefix(prefix).trim()
        }
        value = value.trim('“', '”', '"', '\'', '「', '」', '：', ':', '，', ',')
        value = TRAILING_ACTION.replace(value, "").trim()
        return value.trim('“', '”', '"', '\'', '「', '」', '：', ':', '，', ',')
    }
}