package com.taskwork.agent

import com.taskwork.ai.provider.ToolCall
import com.taskwork.ai.provider.ToolDefinition
import com.taskwork.phone.model.ScrollDirection
import com.taskwork.phone.model.SystemNavTarget
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * The fixed native-tool catalogue exposed to a model during a phone task.
 *
 * This is deliberately small and stable. Tool names, descriptions and schemas sit at the very
 * front of every request, so changing them invalidates provider-side prompt caches and makes
 * every step slower. Add a tool only when the product genuinely needs it.
 *
 * Every tool maps to an [AgentAction]; no tool can name a shell command, package-private API or
 * raw accessibility primitive. Execution still goes through the environment's SafetyGate.
 */
object PhoneToolCatalog {

    const val TAP = "tap"
    const val TAP_POINT = "tap_point"
    const val TAP_TEXT = "tap_text"
    const val TYPE_TEXT = "type_text"
    const val TYPE_TEXT_AT = "type_text_at"
    const val PRESS_ENTER = "press_enter"
    const val SCROLL = "scroll"
    const val SCROLL_TO_TEXT = "scroll_to_text"
    const val OPEN_APP = "open_app"
    const val PRESS_BACK = "press_back"
    const val PRESS_HOME = "press_home"
    const val OPEN_RECENTS = "open_recents"
    const val OPEN_NOTIFICATIONS = "open_notifications"
    const val WAIT = "wait"
    const val LOOK = "look"
    const val NOTE_ANSWER = "note_answer"
    const val SWIPE = "swipe"
    const val FINISH = "finish"
    const val PLAN_STEPS = "plan_steps"

    /** One reply with more than this many calls is treated as a runaway plan. */
    const val MAX_TOOL_CALLS = ActionSpec.MAX_ACTIONS

    val tools: List<ToolDefinition> = listOf(
        ToolDefinition(
            name = TAP,
            description = "点击当前元素清单中的元素。长按设置 long_press=true。",
            parameters = objectSchema(required = listOf("element_id")) { props ->
                props["element_id"] = intProp("元素编号，来自本轮元素清单", minimum = 1)
                props["long_press"] = boolProp("是否长按，默认 false")
            }
        ),
        ToolDefinition(
            name = TAP_POINT,
            description = "按坐标点击屏幕。目标没有 element_id（WebView/Flutter/图标按钮/自绘控件）时使用；" +
                "坐标取当前元素清单顶部给出的屏幕尺寸和截图位置。",
            parameters = objectSchema(required = listOf("x", "y")) { props ->
                props["x"] = intProp("横坐标，从屏幕左边缘算起", minimum = 0)
                props["y"] = intProp("纵坐标，从屏幕上边缘算起", minimum = 0)
            }
        ),
        ToolDefinition(
            name = TAP_TEXT,
            description = "按屏幕上可见的文字点击目标，优先于坐标猜测。适用于列表项、搜索结果、按钮、" +
                "OCR 只有文字没有 element_id 的控件。本地会在无障碍树和 OCR 中查找文字，" +
                "并自动避开输入框；同文多处时用 index 选第几个。",
            parameters = objectSchema(required = listOf("text")) { props ->
                props["text"] = stringProp("要点击的可见文字，尽量写完整；不要只写一个宽泛的字")
                props["index"] = intProp("同文目标的第几个，默认 1", minimum = 1)
                props["exact"] = boolProp("是否要求整段文字完全相等，默认 false（包含即可）")
            }
        ),
        ToolDefinition(
            name = TYPE_TEXT,
            description = "直接向输入框写入文字并替换原内容。不需要先点击；密码/验证码/支付字段会被本地拒绝。",
            parameters = objectSchema(required = listOf("element_id", "text")) { props ->
                props["element_id"] = intProp("输入框元素编号", minimum = 1)
                props["text"] = stringProp("要写入的完整文字，最多 4000 字")
            }
        ),
        ToolDefinition(
            name = TYPE_TEXT_AT,
            description = "输入框没有 element_id 时使用：先按坐标点击输入框，再把文字写进去。适用于 WebView、Flutter、自绘搜索框。",
            parameters = objectSchema(required = listOf("x", "y", "text")) { props ->
                props["x"] = intProp("输入框中心的横坐标", minimum = 0)
                props["y"] = intProp("输入框中心的纵坐标", minimum = 0)
                props["text"] = stringProp("要写入的完整文字，最多 4000 字")
            }
        ),
        ToolDefinition(
            name = PRESS_ENTER,
            description = "在已聚焦的输入框上按回车/搜索键，用来提交搜索或发送。输入文字后使用；" +
                "如果 App 的搜索按钮在元素清单里，也可以直接 tap 它。",
            parameters = objectSchema { }
        ),
        ToolDefinition(
            name = SCROLL,
            description = "滚动可滚动容器。翻到下一题/下一屏时选占屏幕主要面积的可滚动容器并向下，执行一次整页翻动；只有长列表找特定项才小步滚动。方向为 up/down/left/right。",
            parameters = objectSchema(required = listOf("element_id", "direction")) { props ->
                props["element_id"] = intProp("可滚动元素编号", minimum = 1)
                props["direction"] = enumProp(listOf("down", "up", "left", "right"), "滚动方向")
            }
        ),
        ToolDefinition(
            name = SCROLL_TO_TEXT,
            description = "只在长列表里找特定条目时使用：小步滚动并逐次核对，直到指定文字出现。" +
                "翻下一题/下一屏不要用它，直接用 scroll 整页翻动。找到后可再用 tap_text 点击。",
            parameters = objectSchema(required = listOf("text")) { props ->
                props["text"] = stringProp("要滚动找到的可见文字，例如 列表条目12")
                props["direction"] = enumProp(listOf("down", "up"), "滚动方向，默认 down")
                props["max_swipes"] = intProp("最多小步滚动次数，默认 6，最大 10", minimum = 1, maximum = 10)
            }
        ),
        ToolDefinition(
            name = OPEN_APP,
            description = "按名称或包名启动已安装应用。打开后先等待，下一轮重新观察。",
            parameters = objectSchema(required = listOf("name")) { props ->
                props["name"] = stringProp("应用名或包名，例如 作业帮")
            }
        ),
        ToolDefinition(
            name = PRESS_BACK,
            description = "按系统返回键。会切换页面，之后先等待并重新观察。",
            parameters = objectSchema { }
        ),
        ToolDefinition(
            name = PRESS_HOME,
            description = "回到系统桌面。会离开当前应用，下一轮重新观察。",
            parameters = objectSchema { }
        ),
        ToolDefinition(
            name = OPEN_RECENTS,
            description = "打开最近任务/应用切换器。会离开当前页面，下一轮重新观察。",
            parameters = objectSchema { }
        ),
        ToolDefinition(
            name = OPEN_NOTIFICATIONS,
            description = "下拉打开系统通知栏。可查看通知、快捷开关或点击通知进入应用；下一轮重新观察。",
            parameters = objectSchema { }
        ),
        ToolDefinition(
            name = WAIT,
            description = "等待页面加载，不触碰屏幕。默认 800ms，最多 10000ms。",
            parameters = objectSchema { props ->
                props["ms"] = intProp("等待毫秒数", minimum = 0, maximum = 10_000)
            }
        ),
        ToolDefinition(
            name = LOOK,
            description = "获取当前屏幕截图。只在屏幕文字不足（题目是图片、按钮只有图标、图表）时使用；" +
                "单独调用，下一轮会附上截图。",
            parameters = objectSchema { }
        ),
        ToolDefinition(
            name = SWIPE,
            description = "坐标滑动，仅在元素清单里找不到目标时使用。坐标取当前截图/显示区域。",
            parameters = objectSchema(required = listOf("x1", "y1", "x2", "y2")) { props ->
                props["x1"] = intProp("起点横坐标", minimum = 0)
                props["y1"] = intProp("起点纵坐标", minimum = 0)
                props["x2"] = intProp("终点横坐标", minimum = 0)
                props["y2"] = intProp("终点纵坐标", minimum = 0)
                props["duration_ms"] = intProp("滑动时长，默认 400ms", minimum = 50, maximum = 5_000)
            }
        ),
        ToolDefinition(
            name = NOTE_ANSWER,
            description = "在本地记录一道题的题号/题目摘要和答案，不触碰屏幕。作业或答题任务在输入答案前调用；" +
                "同一题再次记录会覆盖旧答案。记录内容会出现在下一轮提示和最终结果里。",
            parameters = objectSchema(required = listOf("question", "answer")) { props ->
                props["question"] = stringProp("题号或题目摘要，例如 第3题 12+7=?")
                props["answer"] = stringProp("答案，尽量简短")
                props["confidence"] = enumProp(
                    listOf("high", "medium", "low"),
                    "把握程度；不确定时用 low，最终结果会提醒用户核对"
                )
            }
        ),
        ToolDefinition(
            name = FINISH,
            description = "任务已完成时调用。message 写给用户看，说明结果或答案。",
            parameters = objectSchema(required = listOf("message")) { props ->
                props["message"] = stringProp("完成摘要")
            }
        ),
        ToolDefinition(
            name = PLAN_STEPS,
            description = "可选，仅首轮调用：在提交当前动作的同时，给出当前动作之后 2–8 步的本地执行计划。" +
                "每一步只能使用 open_app / tap_text / input_text（必须带 target_text）/ scroll_to_text / " +
                "press_enter / wait / back / finish；不要使用 element_id 或坐标。" +
                "expect 写执行后屏幕上应出现的短文字；页面不符、目标找不到或出现弹窗时本地会停止并交回模型。",
            parameters = objectSchema(required = listOf("steps")) { props ->
                props["steps"] = buildJsonObject {
                    put("type", "array")
                    put("description", "当前 actions 之后的步骤；不要重复本轮动作")
                    put("minItems", 1)
                    put("maxItems", TaskExecutionPlan.MAX_STEPS)
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put(
                                "action",
                                enumProp(
                                    listOf(
                                        "open_app", "tap_text", "input_text",
                                        "scroll_to_text", "press_enter", "wait", "back", "finish"
                                    ),
                                    "步骤动作"
                                )
                            )
                            put("name", stringProp("open_app 的应用名/包名"))
                            put("text", stringProp("tap_text 的文字，或 input_text 要写入的文字"))
                            put("target_text", stringProp("input_text 必填：输入框的可见文字/提示"))
                            put("index", intProp("tap_text 同文第几个，默认 1", minimum = 1))
                            put("direction", enumProp(listOf("down", "up"), "scroll_to_text 方向"))
                            put("ms", intProp("wait 毫秒", minimum = 0, maximum = 10_000))
                            put("message", stringProp("finish 给用户的结果摘要"))
                            put("expect", stringProp("执行后屏幕上应出现的短文字，可写多个用数组"))
                            put("expect_package", stringProp("执行后前台包名（可省略）"))
                        })
                        put("additionalProperties", false)
                        put("required", buildJsonArray { add(JsonPrimitive("action")) })
                    })
                }
            }
        )
    )
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Converts provider-neutral tool calls into validated actions.
     *
     * @throws PhoneToolCallException when a name, argument or ordering is invalid. The loop
     *   feeds the message back to the model and counts it as a parse error, so a hallucinated
     *   call never reaches the device.
     */
    fun toActions(calls: List<ToolCall>): List<AgentAction> = toSpec(calls).actions

    fun toSpec(calls: List<ToolCall>): ActionSpec {
        if (calls.isEmpty()) throw PhoneToolCallException("模型没有调用任何工具")
        if (calls.size > MAX_TOOL_CALLS + 1) {
            throw PhoneToolCallException(
                "一次返回了 ${calls.size} 个工具调用，超过上限 ${MAX_TOOL_CALLS + 1}" +
                    "（最多 $MAX_TOOL_CALLS 个动作 + 1 个 plan_steps）"
            )
        }
        val planCalls = calls.filter { it.name == PLAN_STEPS }
        if (planCalls.size > 1) throw PhoneToolCallException("plan_steps 一次只能调用一次")
        val actionCalls = calls.filterNot { it.name == PLAN_STEPS }
        if (actionCalls.isEmpty()) {
            throw PhoneToolCallException("plan_steps 不能单独提交；本轮至少还要有一个实际动作")
        }
        if (actionCalls.size > MAX_TOOL_CALLS) {
            throw PhoneToolCallException(
                "一次返回了 ${actionCalls.size} 个动作，超过上限 $MAX_TOOL_CALLS"
            )
        }
        val plan = planCalls.firstOrNull()?.let { call ->
            runCatching { TaskExecutionPlanParser.parseToolCall(call) }.getOrNull()
        }
        val actions = actionCalls.map { call -> toAction(call) }
        return ActionSpec.of(actions, ::PhoneToolCallException, plan)
    }

    private fun toAction(call: ToolCall): AgentAction {
        val args = parseArgs(call)
        return when (call.name) {
            TAP -> {
                val id = requireElementId(args)
                if (args.bool("long_press", "longPress") == true) {
                    AgentAction.LongPress(null, id)
                } else {
                    AgentAction.Click(null, id)
                }
            }

            TYPE_TEXT -> {
                val text = args.string("text")
                    ?: throw PhoneToolCallException("type_text 缺少 text")
                if (text.length > MAX_TEXT_CHARS) {
                    throw PhoneToolCallException("text 超过 $MAX_TEXT_CHARS 字，请缩短后再输入")
                }
                AgentAction.InputText(null, requireElementId(args), text)
            }

            TYPE_TEXT_AT -> {
                val text = args.string("text")
                    ?: throw PhoneToolCallException("type_text_at 缺少 text")
                if (text.length > MAX_TEXT_CHARS) {
                    throw PhoneToolCallException("text 超过 $MAX_TEXT_CHARS 字，请缩短后再输入")
                }
                AgentAction.InputTextAt(
                    thought = null,
                    x = args.requireInt("x"),
                    y = args.requireInt("y"),
                    text = text
                )
            }

            TAP_POINT -> AgentAction.Tap(
                thought = null,
                x = args.requireInt("x"),
                y = args.requireInt("y")
            )

            TAP_TEXT -> {
                val text = (args.string("text") ?: args.string("label"))
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw PhoneToolCallException("tap_text 缺少 text")
                if (text.length > MAX_TAP_TEXT_CHARS) {
                    throw PhoneToolCallException("tap_text 的 text 超过 $MAX_TAP_TEXT_CHARS 字，请写更准确的可见文字")
                }
                AgentAction.TapText(
                    thought = null,
                    text = text,
                    index = (args.long("index") ?: 1L).toInt().coerceAtLeast(1),
                    exact = args.bool("exact") == true
                )
            }

            PRESS_ENTER -> AgentAction.PressEnter(null)

            SCROLL -> AgentAction.Scroll(
                thought = null,
                elementId = requireElementId(args),
                direction = direction(args.string("direction"))
            )

            SCROLL_TO_TEXT -> {
                val text = (args.string("text") ?: args.string("label"))
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw PhoneToolCallException("scroll_to_text 缺少 text")
                if (text.length > MAX_TAP_TEXT_CHARS) {
                    throw PhoneToolCallException(
                        "scroll_to_text 的 text 超过 $MAX_TAP_TEXT_CHARS 字，请写更准确的可见文字"
                    )
                }
                AgentAction.ScrollToText(
                    thought = null,
                    text = text,
                    direction = direction(args.string("direction") ?: "down"),
                    maxSwipes = (args.long("max_swipes") ?: 6L).toInt().coerceIn(1, 10)
                )
            }

            OPEN_APP -> {
                val name = args.string("name")?.trim().orEmpty()
                if (name.isEmpty()) throw PhoneToolCallException("open_app 缺少应用名称 name")
                AgentAction.OpenApp(null, name)
            }

            PRESS_BACK -> AgentAction.Back(null)

            PRESS_HOME -> AgentAction.SystemNav(null, SystemNavTarget.HOME)

            OPEN_RECENTS -> AgentAction.SystemNav(null, SystemNavTarget.RECENTS)

            OPEN_NOTIFICATIONS -> AgentAction.SystemNav(null, SystemNavTarget.NOTIFICATIONS)

            WAIT -> AgentAction.Wait(
                thought = null,
                ms = (args.long("ms") ?: DEFAULT_WAIT_MS).coerceIn(0L, MAX_WAIT_MS)
            )

            LOOK -> AgentAction.Look(null)

            NOTE_ANSWER -> {
                val question = args.string("question")?.trim().orEmpty()
                val answer = args.string("answer")?.trim().orEmpty()
                if (question.isEmpty()) throw PhoneToolCallException("note_answer 缺少 question")
                if (answer.isEmpty()) throw PhoneToolCallException("note_answer 缺少 answer")
                if (question.length > MAX_NOTE_QUESTION_CHARS) {
                    throw PhoneToolCallException("question 超过 $MAX_NOTE_QUESTION_CHARS 字，请只写题号或摘要")
                }
                if (answer.length > MAX_NOTE_ANSWER_CHARS) {
                    throw PhoneToolCallException("answer 超过 $MAX_NOTE_ANSWER_CHARS 字，请精简答案")
                }
                AgentAction.NoteAnswer(
                    thought = null,
                    question = question,
                    answer = answer,
                    confidence = args.string("confidence")
                )
            }

            SWIPE -> AgentAction.Swipe(
                thought = null,
                x1 = args.requireInt("x1"),
                y1 = args.requireInt("y1"),
                x2 = args.requireInt("x2"),
                y2 = args.requireInt("y2"),
                durationMs = (args.long("duration_ms") ?: DEFAULT_SWIPE_MS)
                    .coerceIn(MIN_SWIPE_MS, MAX_SWIPE_MS)
            )

            FINISH -> AgentAction.Finish(
                thought = null,
                message = args.string("message")?.take(MAX_FINISH_CHARS) ?: "任务已完成"
            )

            else -> throw PhoneToolCallException("未知工具：${call.name}")
        }
    }

    private fun parseArgs(call: ToolCall): JsonObject {
        val raw = call.argumentsJson.trim()
        val parsed = runCatching {
            json.parseToJsonElement(raw.ifBlank { "{}" })
        }.getOrNull()
        if (parsed is JsonObject) return parsed

        // Some OpenAI-compatible gateways occasionally emit a finish call whose message
        // contains unescaped quotes or a missing closing brace. For finish the message is
        // the whole product output, so recover it instead of failing the entire task on a
        // formatting glitch. Other tools keep the strict parser: a broken target id or
        // coordinate must never be guessed.
        if (call.name == FINISH) {
            if (parsed is JsonPrimitive && parsed.isString) {
                return buildJsonObject { put("message", parsed.content) }
            }
            lenientFinishMessage(raw)?.let { message ->
                return buildJsonObject { put("message", message) }
            }
        }

        throw PhoneToolCallException("工具 ${call.name} 的参数不是合法 JSON")
    }

    /**
     * Best-effort recovery for a malformed finish message. It only ever extracts the
     * user-facing result text; it cannot turn into a click, text input or any other action.
     */
    private fun lenientFinishMessage(raw: String): String? {
        if (raw.isBlank()) return null
        val key = raw.indexOf("\"message\"")
        if (key >= 0) {
            val colon = raw.indexOf(':', key)
            if (colon >= 0) {
                var body = raw.substring(colon + 1).trim()
                if (body.startsWith("\"")) body = body.removePrefix("\"")
                body = body.trimEnd()
                if (body.endsWith("}")) body = body.dropLast(1).trimEnd()
                if (body.endsWith("\"")) body = body.dropLast(1)
                body = body
                    .replace("\\n", "\n")
                    .replace("\\r", "")
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                    .trim()
                if (body.isNotBlank()) return body.take(MAX_FINISH_CHARS)
            }
        }
        if (!raw.startsWith("{") && !raw.startsWith("[")) {
            return raw.take(MAX_FINISH_CHARS).ifBlank { null }
        }
        return null
    }

    private fun requireElementId(args: JsonObject): Int {
        val id = args.int("element_id", "elementId")
            ?: throw PhoneToolCallException("缺少 element_id")
        if (id < 1) throw PhoneToolCallException("element_id 必须从 1 开始")
        return id
    }

    private fun direction(raw: String?): Int = when (raw?.lowercase()) {
        "down", "forward" -> ScrollDirection.DOWN
        "up", "backward" -> ScrollDirection.UP
        "left" -> ScrollDirection.LEFT
        "right" -> ScrollDirection.RIGHT
        else -> throw PhoneToolCallException("无法识别滚动方向：$raw")
    }

    // ---- schema helpers -------------------------------------------------------------------------

    private fun objectSchema(
        required: List<String> = emptyList(),
        properties: (MutableMap<String, JsonObject>) -> Unit
    ): JsonObject {
        val props = linkedMapOf<String, JsonObject>()
        properties(props)
        return buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject { props.forEach { (name, schema) -> put(name, schema) } })
            put("additionalProperties", false)
            if (required.isNotEmpty()) {
                put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
            }
        }
    }

    private fun stringProp(description: String): JsonObject = buildJsonObject {
        put("type", "string")
        put("description", description)
    }

    private fun boolProp(description: String): JsonObject = buildJsonObject {
        put("type", "boolean")
        put("description", description)
    }

    private fun intProp(description: String, minimum: Int? = null, maximum: Int? = null): JsonObject =
        buildJsonObject {
            put("type", "integer")
            put("description", description)
            minimum?.let { put("minimum", it) }
            maximum?.let { put("maximum", it) }
        }

    private fun enumProp(values: List<String>, description: String): JsonObject = buildJsonObject {
        put("type", "string")
        put("description", description)
        put("enum", JsonArray(values.map { JsonPrimitive(it) }))
    }

    private fun JsonObject.string(vararg keys: String): String? {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            value.contentOrNull?.let { return it }
        }
        return null
    }

    private fun JsonObject.bool(vararg keys: String): Boolean? {
        return string(*keys)?.toBooleanStrictOrNull()
    }

    private fun JsonObject.int(vararg keys: String): Int? = long(*keys)?.toInt()

    private fun JsonObject.long(vararg keys: String): Long? {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            value.contentOrNull?.let { text ->
                text.toLongOrNull()?.let { return it }
                text.toDoubleOrNull()?.toLong()?.let { return it }
            }
        }
        return null
    }

    private fun JsonObject.requireInt(key: String): Int =
        long(key)?.toInt() ?: throw PhoneToolCallException("缺少整数字段 $key")

    private const val MAX_TEXT_CHARS = 4_000
    private const val MAX_TAP_TEXT_CHARS = 120
    private const val MAX_NOTE_QUESTION_CHARS = 120
    private const val MAX_NOTE_ANSWER_CHARS = 400
    private const val MAX_FINISH_CHARS = 2_000
    private const val DEFAULT_WAIT_MS = 800L
    private const val MAX_WAIT_MS = 10_000L
    private const val DEFAULT_SWIPE_MS = 400L
    private const val MIN_SWIPE_MS = 50L
    private const val MAX_SWIPE_MS = 5_000L
}

class PhoneToolCallException(message: String) : IllegalArgumentException(message)