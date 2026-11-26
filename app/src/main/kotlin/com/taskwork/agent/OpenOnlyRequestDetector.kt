package com.taskwork.agent

/**
 * Distinguishes "open the app" from "open the app and do something inside it".
 *
 * The old check split only on punctuation and "and/then". A task such as
 * "打开百度地图并搜索“南宁东站”" had no comma, so the whole sentence became the
 * first clause and was classified as open-only. The agent then stopped after the
 * launch step, even though the user asked for a search. This detector is
 * app-independent: it looks for a second action verb after the launch verb.
 */
internal object OpenOnlyRequestDetector {

    private val LAUNCH_PREFIX = Regex("^(open|launch|start|打开|启动|进入)\\s*", RegexOption.IGNORE_CASE)

    private val CLAUSE_BREAKS = listOf(
        "，", ",", "；", ";", "。",
        "然后", "接着", "并", "并且", "再", "之后", "后",
        " and ", " then ", " after "
    )

    /**
     * Verbs that mean the user wants something beyond merely launching the app.
     * "设置" is intentionally absent: "打开设置" is a launch-only task.
     */
    private val FOLLOW_UP_ACTIONS = Regex(
        """(?:搜索(?!定位|并启动|该应用|应用|并打开)|查找|搜一搜|输入|填写|发送|发消息|发条|发给|播放|下载|安装|购买|下单|支付|付款|转账|导航|路线|查看|选择|滑动|滚动|截图|复制|分享|关注|评论|回复|删除|修改|切换|返回|打开|进入(?!前台|主界面|应用界面|界面|首页|该应用|其主界面|页面|其)|点击|点按|点一下|双击|长按|拖动|买|刷|看|听|预约|提交|确认(?:订单|收货|支付|付款|购买|下单|提交|发送|删除|预约|预订)|拍照|扫一扫)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Some routers rewrite "打开 X" into "在这台 Android 手机上打开名为「X」的应用".
     * That template is launch-only only when nothing follows the app name. The old
     * unguarded prefix check classified the rewritten form as launch-only even when
     * the user had appended "找到按钮并点击", so the executor stopped after opening.
     */
    private val REWRITTEN_LAUNCH = Regex("""^(?:(?:目标|任务|指令)[：:]\s*)?(?:在这台|在手机上).*?打开名为.*?的应用""")
    /**
     * Some routers append an explicit execution boundary to a launch-only task, e.g.
     * "用户本次只要求打开应用，未要求任何点击、输入、滑动". The boundary contains the
     * words "点击/输入/滑动" as negations, so the normal action scan would reject the
     * shortcut. Trust an explicit "only open" statement unless the main instruction
     * before the boundary already contains an in-app action.
     */
    private val EXPLICIT_OPEN_ONLY = Regex(
        """(?:只|仅)(?:要求|需要|执行|进行|做|完成|需)[^。\n]{0,12}(?:打开|启动)(?:该|这个)?(?:应用|App|操作|目标页面)?""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Routers often append "目标结果/执行方式/交付/必达结果/finish 时" sections that describe
     * how the launch is confirmed or what the final answer should report. Such text can contain
     * navigation words as nouns ("返回启动结果"), which must not be mistaken for an in-app action.
     */
    private val DELIVERY_BOUNDARIES = listOf(
        "交付：", "交付:", "目标结果：", "目标结果:", "执行方式：", "执行方式:",
        "必达结果：", "必达结果:", "finish 时", "完成时"
    )

    private val ACTION_AFTER_LAUNCH = Regex(
        """(?:点击|点按|点一下|双击|长按|拖动|输入|填写|发送|发消息|滑动|滚动|搜索(?!定位|并启动|该应用|应用|并打开)|查找|查看|选择|播放|下载|购买|下单|支付|付款|导航|截图|复制|分享|关注|评论|回复|删除|修改|切换|提交|确认(?:订单|收货|支付|付款|购买|下单|提交|发送|删除|预约|预订)|拍照|扫一扫)""",
        RegexOption.IGNORE_CASE
    )

    private val NEGATED_CLAUSE = Regex(
        """(?:不要|不需要|不得|禁止|无需|请勿|不进行|不做|不执行|未要求|未|不打开|不点击|不输入|不滑动|不返回|不查看|别)""",
        RegexOption.IGNORE_CASE
    )
    private val ACTION_CLAUSE_SPLIT = Regex("""[，,；;。\n]""")

    /**
     * A router's negative boundary often lists action words ("不要点击、输入、滑动").
     * Split on punctuation and ignore wholly negated clauses so those nouns cannot turn
     * a pure launch into a follow-up task. A later positive clause still counts.
     */
    private fun hasInAppAction(text: String): Boolean =
        text.split(ACTION_CLAUSE_SPLIT).any { clause ->
            clause.isNotBlank() &&
                !NEGATED_CLAUSE.containsMatchIn(clause) &&
                ACTION_AFTER_LAUNCH.containsMatchIn(clause)
        }
    private fun hasFollowUpAction(text: String): Boolean =
        text.split(ACTION_CLAUSE_SPLIT).any { clause ->
            clause.isNotBlank() &&
                !NEGATED_CLAUSE.containsMatchIn(clause) &&
                FOLLOW_UP_ACTIONS.containsMatchIn(clause)
        }

    fun isOpenOnly(task: String): Boolean {
        val lower = task.trim().lowercase()
        if (lower.isEmpty()) return false
        val explicitOpenOnly = EXPLICIT_OPEN_ONLY.find(lower)
        if (explicitOpenOnly != null) {
            val beforeClaim = lower.substring(0, explicitOpenOnly.range.first)
            val beforeMain = DELIVERY_BOUNDARIES.fold(beforeClaim) { value, boundary ->
                value.substringBefore(boundary)
            }
            if (!hasInAppAction(beforeMain)) return true
        }

        // A launch request may be rewritten upstream into a full Chinese instruction.
        // Only the part after the app name decides whether anything else was requested.
        val rewritten = REWRITTEN_LAUNCH.find(lower)
        if (rewritten != null) {
            val tail = DELIVERY_BOUNDARIES.fold(
                lower.substring(rewritten.range.last + 1)
                    .substringBefore("执行边界")
                    .substringBefore("边界：")
            ) { value, boundary -> value.substringBefore(boundary) }
            return !hasFollowUpAction(tail)
        }

        val firstClause = CLAUSE_BREAKS
            .fold(lower) { value, separator -> value.substringBefore(separator) }

        if (!LAUNCH_PREFIX.containsMatchIn(firstClause)) return false
        // Anything after the first clause means the user asked for more than a launch.
        if (firstClause != lower) return false

        val remainder = LAUNCH_PREFIX.replace(lower, "")
        // A second action verb after the launch verb means this is not open-only.
        if (hasFollowUpAction(remainder)) return false
        return true
    }
}
