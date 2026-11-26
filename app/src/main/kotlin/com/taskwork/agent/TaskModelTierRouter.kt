package com.taskwork.agent

/**
 * Conservative task-complexity gate for provider tiering.
 *
 * Only a single explicit action with no planning/comparison language is routed to the fast
 * model. Anything multi-step, ambiguous or analytical stays on the execution (large) model.
 * The gate is app-agnostic and does not inspect packages, screen contents or provider names.
 */
object TaskModelTierRouter {

    fun prefersFastModel(task: String): Boolean {
        val clean = task.trim()
        if (clean.isEmpty() || clean.length > MAX_SIMPLE_CHARS) return false
        if (MULTI_STEP.containsMatchIn(clean)) return false
        if (COMPLEX.containsMatchIn(clean)) return false
        val actions = ACTION.findAll(clean).count()
        return actions == 1
    }

    private const val MAX_SIMPLE_CHARS = 80

    private val MULTI_STEP = Regex(
        "(然后|接着|随后|之后|并且|同时|先.{0,30}再|" +
            "\\bthen\\b|\\bafter\\s+that\\b|\\band\\s+then\\b|\\bnext\\b|;|；)",
        RegexOption.IGNORE_CASE
    )

    private val COMPLEX = Regex(
        "(比较|对比|推荐|筛选|规划|分析|总结|权衡|方案|所有|全部|逐一|分别|每一个|多个|" +
            "第[一二三四五六七八九十0-9]+题|复杂|" +
            "\\bcompare\\b|\\bplan\\b|\\brecommend\\b|\\banaly[sz]e\\b|\\ball\\b|\\beach\\b)",
        RegexOption.IGNORE_CASE
    )

    private val ACTION = Regex(
        "(打开|开启|启用|关闭|关掉|停用|禁用|进入|点击|点开|前往|跳到|切换到|查看|显示|找到|" +
            "定位到|选择|输入|填写|搜索|发送|提交|返回|" +
            "\\bopen\\b|\\bturn\\s+on\\b|\\bturn\\s+off\\b|\\benable\\b|\\bdisable\\b|" +
            "\\bgo\\s+to\\b|\\btap\\b|\\bclick\\b|\\benter\\b|\\bview\\b|\\bshow\\b|" +
            "\\bfind\\b|\\btype\\b|\\bsearch\\b|\\bsend\\b|\\bsubmit\\b|\\bback\\b)",
        RegexOption.IGNORE_CASE
    )
}
