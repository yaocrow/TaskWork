package com.taskwork.agent

/**
 * Extracts deterministic task segments that are safe to execute without a model round.
 *
 * This object only reads the user's sentence. It does not know any package name, app layout
 * or screen coordinates, and every extracted target is still resolved by the existing
 * accessibility layer before anything is launched, typed or scrolled.
 */
internal object LocalMacroExtractor {

    private val openVerbs = listOf("打开", "启动", "进入", "点开", "使用")
    private val openPrefixes = listOf("请帮我", "请你", "帮我一下", "帮我", "麻烦", "能不能", "可以", "请")
    private val openStops = listOf(
        "并", "然后", "再", "之后", "后", "里", "中", "内",
        "搜索", "查找", "查看", "点击", "点开", "选择", "输入", "返回",
        "聊天", "消息", "记录", "页面", "功能",
        "，", "。", ",", ";", "；", "!", "！", "?", "？"
    )
    private val nonAppPhrases = setOf(
        "思路", "格局", "话匣子", "心扉", "话题", "眼界", "市场", "局面",
        "设置里的深色主题", "蓝牙", "无线网络"
    )

    private val namedOpen = Regex(
        """(?:打开|启动|进入|点开)\s*名为\s*[「“"']?([^」”"'，。；\n]{1,24})"""
    )

    /** "打开设置并搜索 W" -> "设置"; returns null when the sentence is not an open command. */
    fun explicitOpenApp(task: String): String? {
        val text = task.trim()
        if (text.isEmpty()) return null

        val named = namedOpen.find(text)?.groupValues?.getOrNull(1)?.let(::clean)
        if (named != null && isPlausibleApp(named)) return named

        val chinese = openVerbs.joinToString("|")
        val prefix = openPrefixes.joinToString("|")
        val stop = openStops.joinToString("|") { Regex.escape(it) }
        val match = Regex(
            """^(?:$prefix)?\s*(?:$chinese)\s*(?:一下|下)?\s*([^，。；,;!?！？\n]{1,40}?)(?=$stop|$)"""
        ).find(text) ?: return null
        val candidate = cleanOpenCandidate(match.groupValues[1])
        return candidate.takeIf { isPlausibleApp(it) }
    }

    /** English form: "Open Settings and search for W" -> "Settings". */
    fun explicitOpenAppEnglish(task: String): String? {
        val match = Regex(
            """(?i)^(?:please\s+)?(?:open|launch|start)\s+(?:the\s+)?([a-z0-9][a-z0-9 ._\-]{0,31}?)(?=\s+(?:and|then|to|search|find)\b|[,.;!?]|$)"""
        ).find(task.trim()) ?: return null
        val candidate = cleanOpenCandidate(match.groupValues[1])
        return candidate.takeIf { isPlausibleApp(it) }
    }

    /**
     * "滚动找到电池" / "在设置里向下滚动找到电池" -> "电池".
     * A bare "滚动到页面底部" is not a text target and returns null.
     */
    fun explicitScrollTarget(task: String): String? {
        val patterns = listOf(
            Regex("""(?:滚动|下滑|上滑|翻页|scroll)\s*(?:页面|列表)?\s*(?:找到|查找|寻找|定位到|滚动到|滑到)\s*[「“'"]?([^」”'，。；,;!?！？\n]{1,30}?)(?=\s*(?:并|然后|再|之后|点击|点开|选择|输入|返回|打开|关闭|提交|播放|复制)|\s*[」”'\"]?\s*$)""", RegexOption.IGNORE_CASE),
            Regex("""(?:找到|查找|寻找)\s*[「“'"]?([^」”'，。；,;!?！？\n]{1,30})[」”'"]?\s*(?:并|然后|再)?\s*(?:滚动|下滑|上滑|翻页)""", RegexOption.IGNORE_CASE),
            Regex("""(?:scroll)\s+(?:down|up)?\s*(?:to|until|and\s+find|to\s+find)\s+([a-z0-9][a-z0-9 _\-]{1,30})""", RegexOption.IGNORE_CASE)
        )
        for (pattern in patterns) {
            val candidate = pattern.find(task)?.groupValues?.getOrNull(1)?.let(::clean) ?: continue
            if (candidate.isNotBlank() &&
                !candidate.contains("页面底部") &&
                !candidate.contains("底部") &&
                !candidate.contains("顶部") &&
                !candidate.contains("下一页") &&
                !candidate.contains("上一页")
            ) {
                return candidate.take(30)
            }
        }
        return null
    }

    /**
     * True only when the sentence is a complete "open app + scroll to text" recipe.
     * Such a task has no follow-up click/input/submit, so a visible target is the
     * objective end state and no extra model round is needed to confirm it.
     */
    fun isOpenAndScrollOnlyRequest(task: String): Boolean {
        val open = explicitOpenApp(task) ?: explicitOpenAppEnglish(task) ?: return false
        val scroll = explicitScrollTarget(task) ?: return false
        var residual = task.trim()
        residual = residual.replace(open, "", ignoreCase = true)
        residual = residual.replace(scroll, "", ignoreCase = true)
        residual = residual.replace(
            Regex(
                "(?i)(请帮我|请你|帮我一下|帮我|麻烦|能不能|可以|请|" +
                    "打开|启动|进入|点开|使用|open|launch|start|" +
                    "然后|并且|并|之后|再|滚动|下滑|上滑|翻页|scroll|" +
                    "找到|查找|寻找|定位到|滚动到|滑到|until|to|and|find)"
            ),
            ""
        )
        residual = residual.replace(Regex("[\\s，。；,;!?！？]"), "")
        return residual.isBlank()
    }

    private val actionWordStarts = listOf(
        "看", "查", "找", "点", "选", "输", "返", "聊", "问", "试",
        "滚", "滑", "翻", "打开", "关闭", "提交", "搜索"
    )

    /** Device-location phrases inserted before the app name by some task rewriters. */
    private val LOCATIVE_PREFIX = Regex(
        """^(?:(?:在这台|在当前|在这部|在)?(?:Android|安卓)?手机(?:上|里|中)(?:的)?|本机(?:上|里|中)(?:的)?)\s*""",
        RegexOption.IGNORE_CASE
    )

    private fun cleanOpenCandidate(raw: String): String {
        var candidate = clean(raw)
        if (candidate.isEmpty()) return candidate
        // Rewritten launch sentences often insert a device prefix before the app name,
        // e.g. "打开手机上的 TaskWork Demo Target". It is a location, not the app.
        candidate = LOCATIVE_PREFIX.replace(candidate, "").trim()
        if (candidate.isEmpty()) return candidate
        val first = candidate.first()
        val latinStart = first.code < 128 && first.isLetterOrDigit()
        if (!latinStart) {
            // Chinese app names do not contain spaces; a space starts the next clause.
            candidate = candidate.substringBefore(' ').substringBefore('\t')
        } else {
            val tokens = candidate.split(Regex("\\s+")).filter { it.isNotBlank() }
            val kept = mutableListOf<String>()
            for (token in tokens) {
                val leadingCjk = token.firstOrNull()?.code?.let { it in 0x4E00..0x9FFF } == true
                if (kept.isNotEmpty() && leadingCjk &&
                    actionWordStarts.any { token.startsWith(it) }
                ) {
                    break
                }
                kept += token
            }
            candidate = kept.joinToString(" ")
        }
        return candidate.trim()
    }

    private fun clean(raw: String): String = raw.trim()
        .trim('「', '」', '“', '”', '\'', '"')
        .removeSuffix("的应用")
        .removeSuffix("应用")
        .removeSuffix("App")
        .removeSuffix("app")
        .trim()

    private fun isPlausibleApp(candidate: String): Boolean =
        candidate.length in 1..24 &&
            candidate !in nonAppPhrases &&
            !candidate.startsWith("一下") &&
            !candidate.startsWith("下")
}
