package com.taskwork.agent

/**
 * Local gate for the ordinary chat composer.
 *
 * The phone agent is expensive and can change the device, so this is deliberately
 * conservative: only clear device-action language is handed over automatically. Pure
 * knowledge questions ("怎么打开微信的扫一扫") and troubleshooting questions
 * ("登录失败怎么办") keep using the normal streaming chat path.
 */
object PhoneTaskIntent {

    private val actionWords = listOf(
        "打开", "关闭", "关掉", "点击", "点一下", "点开", "长按",
        "滑动", "滑到", "上滑", "下滑", "输入", "填写", "填入",
        "搜索", "搜一下", "发送", "发消息", "发一条", "发出去", "发给",
        "回复", "返回", "回到", "切换到", "切换回", "下载", "安装",
        "登录", "注册", "签到", "提交", "付款", "支付",
        "扫码", "扫一扫", "关注", "点赞", "评论", "收藏",
        "转发", "分享到", "截屏", "录屏", "调大", "调小",
        "静音", "连接", "连上", "断开", "开启", "启动",
        "填好", "选中", "选好", "勾选", "点选", "拖动", "拖到", "双击",
        "点首页", "点返回", "点按钮", "点图标", "点底部", "点顶部",
        "按首页", "按返回", "按按钮", "按一下", "刷抖音", "刷视频",
        "抢", "领一下", "领取", "打卡", "发朋友圈", "发笔记", "卸载", "授权"
    )

    private val appNames = listOf(
        "微信", "QQ", "抖音", "快手", "小红书", "淘宝", "天猫", "京东",
        "拼多多", "支付宝", "美团", "饿了么", "高德", "百度地图", "携程",
        "12306", "相机", "相册", "设置", "电话", "短信", "通讯录", "日历",
        "闹钟", "音乐", "视频", "浏览器", "B站", "哔哩哔哩", "微博", "知乎",
        "钉钉", "飞书", "企业微信", "学习通", "雨课堂", "备忘录", "计算器",
        "时钟", "天气", "邮件", "银行"
    )

    private val softActionWords = listOf(
        "弄", "处理", "操作", "设置", "调整", "改", "换", "删", "加", "保存"
    )

    /**
     * Action words that are unambiguous once an app name is present. Deliberately excludes
     * "搜索/搜一下": "搜索天气" can mean a web search, while "在微信里搜索" is a device task
     * and is covered by [inAppPattern] instead.
     */
    private val strongActionWords = listOf(
        "打开", "关闭", "关掉", "启动", "点击", "点一下", "点开", "长按",
        "滑动", "滑到", "上滑", "下滑", "输入", "填写", "填入",
        "发送", "发消息", "发一条", "发出去", "发给",
        "回复", "返回", "回到", "切换到", "切换回", "下载", "安装",
        "登录", "注册", "签到", "提交", "付款", "支付",
        "扫码", "扫一扫", "关注", "点赞", "评论", "收藏",
        "转发", "分享到", "截屏", "录屏", "调大", "调小",
        "静音", "连接", "连上", "断开", "开启",
        "填好", "选中", "选好", "勾选", "点选", "拖动", "拖到", "双击",
        "点首页", "点返回", "点按钮", "点图标", "点底部", "点顶部",
        "按首页", "按返回", "按按钮", "按一下", "刷抖音", "刷视频",
        "抢", "领一下", "领取", "打卡", "发朋友圈", "发笔记", "卸载", "授权"
    )

    private val inAppPattern = Regex("在.{1,12}(里|中)")

    /**
     * English task language. The executor only understands Chinese copy but the user may
     * write the goal in English; the router still has to hand it to the phone agent.
     */
    private val englishActionPattern = Regex(
        "(?i)\\b(open|launch|start|close|quit|tap|click|press|long[- ]press|" +
            "type|enter|input|fill|search|find|read|check|scroll|swipe|slide|" +
            "toggle|enable|disable|turn on|turn off|switch|go to|navigate|back|home|" +
            "send|reply|install|download|connect|disconnect|screenshot|record)\\b"
    )

    private val englishAppPattern = Regex(
        "(?i)\\b(settings|setting|wifi|wi-fi|bluetooth|airplane|brightness|volume|" +
            "camera|gallery|photos|calendar|clock|alarm|calculator|browser|chrome|" +
            "store|messages|contacts|files|maps|phone|screen|notification|theme|" +
            "dark mode|developer options|battery|storage)\\b"
    )

    /** "on my phone" / "on this device" makes an English sentence an explicit device task. */
    private val englishDevicePattern = Regex(
        "(?i)(on (my|this|the) (phone|device|android|screen)|in the (settings|app))"
    )

    private val personalRequestMarkers = listOf(
        "帮我", "替我", "给我", "你去", "现在去",
        "用手机", "在手机上", "手机上", "屏幕上",
        "当前页面", "这个页面", "界面里", "应用里", "App里", "app里"
    )

    private val questionOpeners = listOf(
        "怎么", "如何", "为什么", "什么是", "介绍", "解释", "说明",
        "总结", "翻译", "写", "讲", "列", "推荐", "有哪些",
        "能不能", "可以吗", "是否", "请教", "区别", "原理"
    )

    private val diagnosticWords = listOf(
        "报错", "错误", "失败", "怎么办", "异常", "无法", "不能",
        "没反应", "卡住", "闪退", "崩溃", "教程", "步骤"
    )

    private val codeMarkers = listOf(
        "```", "代码", "函数", "接口", "API", "编译", "算法", "SQL", "正则", "脚本"
    )

    private val contentMarkers = listOf(
        "写一条", "写一段", "写一篇", "写个", "写份", "写一个", "起草", "文案", "标题", "作文"
    )

    private val nonDevicePhrases = listOf(
        "打开思路", "打开格局", "打开话匣子", "打开心扉", "打开话题",
        "打开眼界", "打开市场", "打开局面"
    )

    private val optOutMarkers = listOf(
        "不要操控", "不用操控", "别操控", "不要操作手机", "不用操作手机",
        "不要动手机", "别动手机", "只聊天", "不要接管"
    )

    /**
     * Explicit user prefixes. "手机任务：" is the wording the product itself teaches, so it
     * must be at least as deterministic as the older "手机:" shorthand. Matching is done on
     * the trimmed text; the prefix check never consults the model.
     */
    private val explicitPrefixes = listOf("手机任务:", "手机任务：", "手机:", "手机：", "@手机")

    private fun hasExplicitPrefix(text: String): Boolean =
        explicitPrefixes.any { text.startsWith(it) } ||
            text.startsWith("PHONE:", ignoreCase = true)

    /** True when the trimmed message starts with one of the deterministic phone prefixes. */
    fun hasExplicitPhonePrefix(raw: String): Boolean = hasExplicitPrefix(raw.trim())

    /**
     * The deterministic takeover entry: when the user explicitly prefixed the message, the
     * body after the prefix is the task and no model routing is allowed to reclassify it.
     * Returns null when there is no prefix, the body is empty, or the body itself opts out
     * ("手机任务：不要操控手机，只聊天" stays a chat turn).
     */
    fun explicitPhoneTask(raw: String): String? {
        val text = raw.trim()
        if (!hasExplicitPrefix(text)) return null
        val body = when {
            text.startsWith("PHONE:", ignoreCase = true) -> text.substring("PHONE:".length)
            else -> explicitPrefixes.firstOrNull { text.startsWith(it) }
                ?.let { text.substring(it.length) }
                ?: return null
        }.trim()
        if (body.isEmpty()) return null
        if (optOutMarkers.any { body.contains(it, ignoreCase = true) }) return null
        return body
    }

    fun looksLikePhoneTask(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        if (hasExplicitPrefix(text)) return explicitPhoneTask(text) != null
        if (optOutMarkers.any { text.contains(it, ignoreCase = true) }) return false
        if (nonDevicePhrases.any { text.contains(it, ignoreCase = true) }) return false
        if (codeMarkers.any { text.contains(it, ignoreCase = true) }) return false
        if (contentMarkers.any { text.contains(it, ignoreCase = true) }) return false

        val personal = personalRequestMarkers.any { text.contains(it, ignoreCase = true) }
        val hasAction = actionWords.any { text.contains(it, ignoreCase = true) }
        val appTask = personal &&
            appNames.any { text.contains(it, ignoreCase = true) } &&
            softActionWords.any { text.contains(it, ignoreCase = true) }
        // English device commands ("Open Settings and read the CPU temperature") carry no
        // Chinese action word, so they need their own signal before the Chinese gate rejects
        // them and the message falls through to a plain chat answer.
        val englishDeviceTask = englishActionPattern.containsMatchIn(text) &&
            (englishAppPattern.containsMatchIn(text) || englishDevicePattern.containsMatchIn(text))
        if (!hasAction && !appTask && !englishDeviceTask) return false

        val asksQuestion = questionOpeners.any { text.contains(it, ignoreCase = true) }
        val hasQuestionMark = text.endsWith("?") || text.endsWith("？")
        val diagnostic = diagnosticWords.any { text.contains(it, ignoreCase = true) }

        // "怎么打开…" / "微信怎么发消息" without "帮我/在手机上" is a knowledge question.
        if (asksQuestion && !personal) return false
        // "登录失败怎么办" is troubleshooting, not a request to act, unless it is personal.
        if (diagnostic && !personal) return false
        // A bare question mark is only a task when the user also says "帮我/替我/…".
        if (hasQuestionMark && !personal) return false
        return true
    }

    /**
     * A deliberately narrower signal used only when the model itself answered `CHAT`.
     *
     * `looksLikePhoneTask` is broad enough to catch a bare "搜索天气" as a possible device
     * task, which is not safe to override a model decision with: it may mean a web search
     * in the chat. This method needs a personal request marker, an app name, or a clear
     * action+app pair, so it only overrides `CHAT` for commands that are unambiguous.
     */
    fun looksLikeStrongPhoneTask(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        if (!looksLikePhoneTask(text)) return false
        if (hasExplicitPrefix(text)) return explicitPhoneTask(text) != null
        if (nonDevicePhrases.any { text.contains(it, ignoreCase = true) }) return false
        if (codeMarkers.any { text.contains(it, ignoreCase = true) }) return false
        if (contentMarkers.any { text.contains(it, ignoreCase = true) }) return false

        val personal = personalRequestMarkers.any { text.contains(it, ignoreCase = true) }
        val action = actionWords.any { text.contains(it, ignoreCase = true) }
        val strongAction = strongActionWords.any { text.contains(it, ignoreCase = true) }
        val app = appNames.any { text.contains(it, ignoreCase = true) }
        val inApp = inAppPattern.containsMatchIn(text)
        val englishDeviceTask = englishActionPattern.containsMatchIn(text) &&
            (englishAppPattern.containsMatchIn(text) || englishDevicePattern.containsMatchIn(text))
        return (personal && (strongAction || app)) ||
            (app && strongAction) ||
            (inApp && action && app) ||
            englishDeviceTask
    }
}
