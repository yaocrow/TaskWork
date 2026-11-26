package com.taskwork.agent

import com.taskwork.ai.network.ProviderErrorKind
import com.taskwork.ai.network.ProviderException
import com.taskwork.ai.provider.AIProvider
import com.taskwork.ai.provider.ChatMessage
import com.taskwork.ai.provider.ChatRole
import com.taskwork.ai.provider.ImageRef
import com.taskwork.ai.provider.MultimodalRequest
import com.taskwork.ai.provider.ProviderReply
import com.taskwork.ai.provider.ToolCall
import com.taskwork.ai.provider.ToolDefinition
import com.taskwork.phone.TaskClickIntent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The single entry decision point for ordinary text turns.
 *
 * The old composer used a local keyword gate as the final router. That silently missed
 * perfectly ordinary phrasings and made "普通聊天也能操控手机" depend on a word list. This
 * agent asks the configured model, through a real tool call, whether the turn should be
 * handed to [PhoneAgent]. A chat reply and a phone task are the same decision surface now.
 *
 * The agent is intentionally thin: it does not execute phone actions itself and it never
 * writes to the conversation. [PhoneAgent] remains the execution engine. Keeping the
 * decision here means every future chat entry (text, voice, retry) can share one rule.
 */
class ChatAgent(private val provider: AIProvider) {

    sealed interface Decision {
        /** Answer in the normal chat stream. */
        data object Chat : Decision

        /** Hand the task to the phone executor. [task] is the original user text by default. */
        data class Phone(val task: String) : Decision

        /** The model could not produce a usable decision; callers may use a local fallback. */
        data class Undecided(val reason: String) : Decision
    }

    /**
     * Ask the model to route [text].
     *
     * A hard timeout bounds a slow/local provider; without it a normal chat turn could appear
     * frozen while waiting for a routing answer. The timeout returns [Decision.Undecided]
     * rather than throwing, so the caller can keep the chat usable.
     */
    suspend fun decide(
        text: String,
        recent: List<ChatMessage> = emptyList(),
        images: List<ImageRef> = emptyList()
    ): Decision {
        val clean = text.trim()
        if (clean.isEmpty()) return Decision.Chat
        return withTimeoutOrNull(ROUTE_TIMEOUT_MS) {
            decideWithinTimeout(clean, recent, images)
        } ?: Decision.Undecided("路由判断超时")
    }

    private suspend fun decideWithinTimeout(
        text: String,
        recent: List<ChatMessage>,
        images: List<ImageRef>
    ): Decision {
        val hasImages = images.isNotEmpty()
        val nativeTools = runCatching {
            provider.getModelCapabilities().supportsToolCalling
        }.getOrDefault(false) && !ToolProtocolCache.isUnsupported(provider.config)

        if (nativeTools) {
            try {
                val reply = provider.requestAction(
                    MultimodalRequest(
                        messages = routerMessages(text, recent, includeJsonInstruction = false, hasImages = hasImages),
                        images = images,
                        tools = listOf(PHONE_TASK_TOOL)
                    )
                )
                return parseReply(reply, text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isToolProtocolUnsupported(e)) {
                    return Decision.Undecided(e.message ?: e.javaClass.simpleName)
                }
                // The endpoint advertises tools but rejects the field. Remember it so the
                // next phone task does not pay the same failed request, then continue below.
                ToolProtocolCache.markUnsupported(provider.config)
            }
        }

        return try {
            val messages = routerMessages(text, recent, includeJsonInstruction = true, hasImages = hasImages)
            val reply = if (hasImages) {
                provider.sendMultimodalMessage(MultimodalRequest(messages = messages, images = images))
            } else {
                provider.sendMessage(messages)
            }
            parseTextReply(reply.text, text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Decision.Undecided(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun routerMessages(
        text: String,
        recent: List<ChatMessage>,
        includeJsonInstruction: Boolean,
        hasImages: Boolean
    ): List<ChatMessage> = buildList {
        add(ChatMessage(ChatRole.SYSTEM, systemPrompt(includeJsonInstruction, hasImages)))
        // A short transcript is enough to resolve "继续/再点一下/第 3 题也做了" without
        // turning every chat turn into a full-history upload.
        recent.takeLast(MAX_RECENT_MESSAGES).forEach { message ->
            if (message.role == ChatRole.USER || message.role == ChatRole.ASSISTANT) {
                val clean = message.content.trim()
                if (clean.isNotEmpty()) {
                    add(ChatMessage(message.role, clean.take(MAX_RECENT_CHARS)))
                }
            }
        }
        add(ChatMessage(ChatRole.USER, text))
    }

    private fun parseReply(reply: ProviderReply, original: String): Decision {
        val call = reply.toolCalls.firstOrNull { it.name == PHONE_TASK_TOOL.name }
        if (call != null) {
            return Decision.Phone(extractTask(call, original))
        }
        if (reply.toolCalls.isNotEmpty()) {
            return Decision.Undecided("模型调用了未知工具：${reply.toolCalls.first().name}")
        }
        return parseTextReply(reply.text, original)
    }

    private fun parseTextReply(raw: String, original: String): Decision {
        val text = raw.trim()
        if (text.isEmpty()) return Decision.Undecided("模型没有返回路由结果")

        // Native mode often answers a plain "CHAT"; JSON mode is asked to use the prefix.
        // Accept both so a gateway that silently ignores the format does not break routing.
        if (text.startsWith("PHONE:", ignoreCase = true)) {
            val task = text.substringAfter(':', "").trim()
            return Decision.Phone(normalizeTask(task.ifBlank { original }, original))
        }
        if (text.startsWith("CHAT", ignoreCase = true)) return Decision.Chat
        if (text.startsWith("手机:", ignoreCase = true) || text.startsWith("手机：")) {
            val task = text.substringAfter(':', text.substringAfter('：')).trim()
            return Decision.Phone(normalizeTask(task.ifBlank { original }, original))
        }
        // A gateway that ignores the one-line protocol and answers a clear device command
        // with prose ("我无法直接操控你的手机") must not be classified as chat: that is
        // exactly the failure this router exists to remove. Let the caller use its local
        // device-action fallback instead.
        if (PhoneTaskIntent.looksLikePhoneTask(original)) {
            return Decision.Undecided("模型没有按手机任务协议返回结果")
        }
        // A model that ignored the routing instruction and answered a normal question is
        // still safe to treat as chat; the normal streaming path will produce the real answer.
        return Decision.Chat
    }

    private fun extractTask(call: ToolCall, original: String): String {
        val args = runCatching {
            Json.parseToJsonElement(call.argumentsJson).jsonObject
        }.getOrNull()
        val task = args?.get("task")?.jsonPrimitive?.contentOrNull?.trim()
        val base = normalizeTask(task?.takeIf { it.isNotEmpty() } ?: original, original)
        return appendStructuredClauses(base, args)
    }

    /**
     * The router used to paraphrase the user's numeric confirmation into ever-new sentence
     * shapes that the local completion parser had to chase with regex patches. Structured
     * fields end that chase: the model reports label/expected/target/count as data, and this
     * local code renders one canonical sentence the parser is guaranteed to understand.
     * The canonical clause is additive; the model's own wording stays untouched.
     */
    private fun appendStructuredClauses(task: String, args: JsonObject?): String {
        if (args == null) return task
        val label = args.stringField("confirm_label")
            ?.trim()?.trim('「', '」', '“', '”', '"')?.replace("\n", "").orEmpty()
        val expected = args.intField("confirm_expected")
        val target = args.stringField("click_target")
            ?.trim()?.trim('「', '」', '“', '”', '"')?.replace("\n", "").orEmpty()
        val count = args.intField("click_count")
        val suffix = buildString {
            // Recover a repeat count the paraphrase dropped; an already-parseable count wins.
            if (target.length >= 2 && count != null &&
                count in 2..TaskClickIntent.MAX_REPEAT_CLICKS &&
                TaskClickIntent.requestedRepeatClicks(task) == 0
            ) {
                append("\n点击「").append(target).append("」").append(count).append(" 次。")
            }
            if (label.length >= 2 && expected != null && expected in 0..9999) {
                val canonical = "完成后确认「$label」为 $expected。"
                if (!task.contains(canonical)) {
                    append("\n").append(canonical)
                }
            }
        }
        return task + suffix
    }

    /** A malformed field type must degrade to "field absent", never break routing. */
    private fun JsonObject.stringField(name: String): String? =
        runCatching { this[name]?.jsonPrimitive?.contentOrNull }.getOrNull()

    private fun JsonObject.intField(name: String): Int? =
        runCatching { this[name]?.jsonPrimitive?.intOrNull }.getOrNull()

    /**
     * The router may shorten a multi-action request to just the app launch. That loses the
     * user's action chain and makes the executor believe the task ended after opening the
     * app. When the routed task is a prefix of the original and the dropped tail contains
     * an interaction verb, keep the original wording; the executor understands it as-is.
     */
    private fun preserveActionChain(task: String, original: String): String {
        val routed = task.trim()
        val source = original.trim()
        if (routed.isEmpty() || routed == source) return routed
        if (!source.startsWith(routed)) return routed
        val remainder = source.substring(routed.length)
        val dropsAction = listOf(
            "点击", "点按", "点一下", "长按", "输入", "填写", "滑动", "滚动",
            "返回", "打开", "启动", "发送", "搜索", "选择", "双击", "拖动"
        ).any { remainder.contains(it, ignoreCase = true) }
        return if (dropsAction) source else routed
    }

    /**
     * A model may omit the "do not commit" boundary when the user only asked for a
     * query, comparison, recommendation, or summary. Add a generic local guard so a
     * read-only request cannot silently turn into a purchase, payment, submission,
     * message send, deletion, booking, or navigation session. Explicit commit verbs
     * in the user's original message opt out; negated commit verbs do not.
     *
     * This is deliberately app-agnostic: the same rule covers maps, shopping,
     * messaging, files, settings, and any future app.
     */
    private fun normalizeTask(task: String, original: String): String {
        val taskToRun = preserveActionChain(task, original)
        val readOnlyIntent = listOf(
            "看看", "看一下", "查一下", "查询", "搜索", "比较", "对比", "推荐", "方案",
            "哪个", "哪家", "最近", "最快", "最便宜", "最省", "整理", "列出", "告诉我",
            "评价", "筛选", "总结"
        ).any { original.contains(it, ignoreCase = true) || taskToRun.contains(it, ignoreCase = true) }
        if (!readOnlyIntent) return taskToRun
        if (taskToRun.contains("只停在结果/详情/方案页")) return taskToRun

        val withoutNegation = listOf(
            "不要直接开始导航", "不要点击「开始导航」", "不要点击开始导航", "不要开始导航",
            "别开始导航", "不开始导航", "不要购买", "不要买", "别买", "不要下单",
            "不要支付", "不要付款", "不要提交", "不要发送", "不要发消息", "不要删除",
            "不要预约", "不要导航"
        ).fold(original) { acc, negative -> acc.replace(negative, "", ignoreCase = true) }
        val authorizedCommit = listOf(
            "购买", "买下", "买这个", "买它", "下单", "支付", "付款", "提交", "确认提交",
            "发送", "发消息", "发条", "回复", "删除", "清空", "预约", "预订", "叫车",
            "打车", "开始导航", "导航去", "关注", "点赞", "转发", "分享"
        ).any { withoutNegation.contains(it, ignoreCase = true) }
        if (authorizedCommit) return taskToRun

        return taskToRun.trimEnd() +
            "\n只停在结果/详情/方案页；不要点击「购买」「支付」「下单」「提交」「发送」「删除」「预约」「开始导航」等会改变外部状态的动作。把实际结论、关键数据和未做的事发给用户。"
    }

    private fun systemPrompt(includeJsonInstruction: Boolean, hasImages: Boolean): String = buildString {
        append(
            "你是 TaskWork 的 ChatAgent，负责判断一条用户消息应该由普通聊天回答，" +
                "还是交给手机无障碍执行器。\n" +
                "执行器运行在用户当前这台 Android 手机上。用户说“设置 / Settings”“Wi-Fi”“蓝牙”“显示”" +
                "“音量”“相机”“屏幕上的内容”等，默认指这台手机，不是 Windows/Mac 电脑。\n" +
                "规则：\n" +
                "1. 用户要求操作手机、设备、系统设置或某个 App/界面（打开、关闭、点击、输入、" +
                "滑动、返回、首页、切换、下载、安装、发送、登录、签到、截图等），调用 phone_task，task 保留用户原话和必要上下文。" +
                "用户用英文提出同样的手机目标，也按 phone_task 处理，不要把它当成电脑操作或知识问答。\n" +
                "2. 用户不一定使用命令句。只要用户表达的是一个需要手机 App 或系统完成的目标，" +
                "也调用 phone_task，并把原话归一化成完整可执行任务。目标可以是出行、购物比价、" +
                "查找或整理页面、发送或回复消息、预约、填写表单、修改设置等任一常见手机任务；" +
                "不要因为用户没有写“打开某个 App”就当成普通聊天。\n" +
                "3. 任务归一化必须写清：(a) 目标结果；(b) 目标 App：用户点名就用，未点名时" +
                "根据任务选择已安装的合适 App，无法判断时只打开候选或先向用户确认，不要猜；" +
                "(c) 对象和条件：目的地、商品、联系人、文件、页面、筛选条件等；" +
                "(d) 执行边界：用户只要求查询、比较、推荐或整理时，停在结果/详情/方案页，" +
                "不点击购买、支付、下单、提交、发送、删除、预约、开始导航等有外部副作用的动作；" +
                "用户明确授权才执行；" +
                "(e) 必达结果：finish 写出实际结论、关键数据、取舍和未执行的动作；" +
                "(f) 不把某个 App、某个页面或某条固定路径写死；当前页面与目标不符时先观察、" +
                "返回或重新打开，不要硬点。\n" +
                "4. 普通聊天、知识问答、解释、总结、翻译、写作、代码、建议、情绪表达，不调用工具，" +
                "只回复 CHAT。\n" +
                "5. 用户明确说不要操控手机、只聊天、别动手机时，只回复 CHAT。\n" +
                "6. 目标缺少关键对象（例如只说“我想去玩”没有目的地、只说“帮我买”没有商品）时" +
                "只回复 CHAT，请用户补充，不要猜。涉及付款、下单、发消息、删除、提交等有副作用" +
                "且用户没有明确授权的请求，也不要自行扩大任务。\n" +
                "7. 不要回答用户的问题，不要解释你的判断。不确定时回复 CHAT，不要猜。\n" +
                "8. 用户要求核对某个计数或数值时，除 task 外填写 confirm_label（屏幕上可见的字段标签，" +
                "来自用户原话）和 confirm_expected（期望数值）；要求重复点击同一目标时填写 " +
                "click_target（目标可见文字）和 click_count（次数）。没有这类要求就省略这些字段。\n"
        )
        if (hasImages) {
            append(
                "9. 用户附带了一张参考截图。若用户要求按图中的界面操作、点击图中的按钮或完成截图里的任务，" +
                    "按手机任务处理并调用 phone_task；task 要说明以参考截图为目标。只是询问图片内容时回复 CHAT。\n"
            )
        }
        if (includeJsonInstruction) {
            append(
                "当前接口没有工具调用能力。只输出一行：PHONE: <完整任务> 或 CHAT。" +
                    "任务含数字确认时，把用户写的确认短语原样保留在任务末尾。"
            )
        } else {
            append("有工具时优先使用 phone_task；没有工具时才按上面的文字规则输出。")
        }
    }

    private fun isToolProtocolUnsupported(error: Exception): Boolean {
        val providerError = error as? ProviderException ?: return false
        if (providerError.kind != ProviderErrorKind.BAD_REQUEST) return false
        val message = providerError.message.orEmpty().lowercase()
        return listOf("tool", "function", "tool_choice", "不支持").any(message::contains)
    }

    companion object {
        /** Keeps a slow local model from making an ordinary chat send look frozen. */
        private const val ROUTE_TIMEOUT_MS = 12_000L
        private const val MAX_RECENT_MESSAGES = 6
        private const val MAX_RECENT_CHARS = 800

        val PHONE_TASK_TOOL = ToolDefinition(
            name = "phone_task",
            description = "把用户消息归一化为一条可在手机上执行的通用任务。" +
                "明确要求操作手机、设备、系统设置或 App 的请求直接调用；" +
                "用户表达了一个需要手机 App 完成的目标（例如出行、购物比价、整理页面、" +
                "查找设置、发送或回复消息、预约、填写表单）也调用。" +
                "task 必须写清目标结果、目标 App、对象和条件、执行边界和要交付的结论，" +
                "不能只复制用户原话；用户只要求查询、比较、推荐或整理时，要写明停在结果页、" +
                "不执行购买、支付、下单、提交、发送、删除、预约、开始导航等有外部副作用的动作。" +
                "普通聊天、知识问答、写作、翻译、建议不要调用。" +
                "用户要求核对计数/数值时填写 confirm_label 与 confirm_expected；" +
                "要求重复点击同一目标时填写 click_target 与 click_count。",
            parameters = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("task") {
                        put("type", "string")
                        put(
                            "description",
                            "要交给手机执行的完整任务。写清目标结果、目标 App（用户未点名时选合适的已安装 App）、" +
                                "对象和条件、用户授权的动作边界，以及要交给用户的结论；不要写死某个 App 或某条固定路径。"
                        )
                    }
                    putJsonObject("confirm_label") {
                        put("type", "string")
                        put(
                            "description",
                            "用户要求核对的屏幕计数字段可见标签，例如「列表点击次数」。" +
                                "必须来自用户原话；任务没有数字确认时省略。"
                        )
                    }
                    putJsonObject("confirm_expected") {
                        put("type", "integer")
                        put("description", "该计数字段应达到的期望数值（0-9999）。")
                    }
                    putJsonObject("click_target") {
                        put("type", "string")
                        put("description", "用户要求重复点击的目标控件可见文字。没有重复点击时省略。")
                    }
                    putJsonObject("click_count") {
                        put("type", "integer")
                        put("description", "用户要求的点击次数（2-10）。没有重复点击时省略。")
                    }
                }
                putJsonArray("required") { add("task") }
            }
        )
    }
}
