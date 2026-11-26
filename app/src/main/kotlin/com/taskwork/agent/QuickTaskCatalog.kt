package com.taskwork.agent

/**
 * One ready-made phone task shown as a one-tap chip above the composer.
 *
 * These are plain instructions, not a new execution path: tapping a chip calls exactly the
 * same request/preview/confirm flow as typing the text, so every safety check still applies.
 */
data class QuickTask(
    val id: String,
    val title: String,
    val instruction: String
)

object QuickTaskCatalog {

    val tasks: List<QuickTask> = listOf(
        QuickTask(
            id = "read_screen",
            title = "读屏整理",
            instruction = "读取当前屏幕的全部可见内容，按阅读顺序整理成文字，保留标题、列表、" +
                "按钮和输入框标签。不要点击、滚动或输入；整理完成后直接 finish。"
        ),
        QuickTask(
            id = "summarize_screen",
            title = "页面总结",
            instruction = "读取当前屏幕可见内容，用简短要点说明页面在做什么、有哪些关键信息、" +
                "下一步可以做什么。只读，不点击、不输入；完成 finish。"
        ),
        QuickTask(
            id = "inspect_controls",
            title = "查找入口",
            instruction = "观察当前屏幕，找出最重要的可点击入口和按钮，按优先级列出名称、" +
                "所在位置和用途。只读，不点击；如果信息不足，说明需要先进入哪个页面，" +
                "完成 finish。"
        ),
        QuickTask(
            id = "read_notifications",
            title = "查看通知",
            instruction = "使用 open_notifications 下拉打开系统通知栏，读取当前可见通知的标题、来源和关键内容，" +
                "按时间顺序汇总。不要点击通知、不要清除通知、不要操作快捷开关；完成后 finish。"
        ),
        QuickTask(
            id = "continue_form",
            title = "继续填写",
            instruction = "检查当前屏幕上的表单，找出仍然空白或未选的字段，结合已经填写的内容" +
                "补全合理内容；不要覆盖已有内容，不要提交。看不清时用 look。" +
                "完成 finish 并列出填写了哪些字段。"
        ),
        QuickTask(
            id = "check_missing",
            title = "检查遗漏",
            instruction = "只检查当前页面是否有空白输入框、未选项、未完成步骤或明显错误提示。" +
                "不要修改、不要点击提交；需要时滚动检查。完成 finish，列出遗漏和风险。"
        ),
        QuickTask(
            id = "scroll_read",
            title = "整页浏览",
            instruction = "从当前页面开始向下滚动，读取并汇总完整页面内容；遇到底部或无法继续时" +
                "停止。不要点击操作、输入或提交。完成 finish，按页面顺序整理内容。"
        ),
        QuickTask(
            id = "wait_loaded",
            title = "等待加载",
            instruction = "观察当前页面，如果还在加载就 wait，直到主要内容出现或明确失败；" +
                "然后总结当前页面状态和下一步可做的事，不要点击或输入。完成 finish。"
        ),
        QuickTask(
            id = "go_back",
            title = "返回上一页",
            instruction = "只执行一次 press_back 返回上一页，等待页面稳定后读取页面标题和主要" +
                "内容，确认返回成功。不要继续点击或输入；完成 finish。"
        )
    )

    fun byId(id: String): QuickTask? = tasks.firstOrNull { it.id == id }
}
