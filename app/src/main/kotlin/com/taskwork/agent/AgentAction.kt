package com.taskwork.agent

import com.taskwork.phone.model.ScrollDirection
import com.taskwork.phone.model.SystemNavTarget

/**
 * One structured decision produced by the model for a single step.
 *
 * These are the only operations the model can request. Every one of them is executed through
 * [com.taskwork.phone.AccessibilityController], which forces the SafetyGate, so the model has
 * no path to an arbitrary or unguarded operation.
 *
 * The type is Android-free, so parsing and decision logic stay unit-testable on the JVM.
 */
sealed interface AgentAction {
    /** Short model reasoning, surfaced in the UI for transparency. Not used for execution. */
    val thought: String?

    /** Tap the numbered element. [semantic] prefers the node's ACTION_CLICK over synthetic touch. */
    data class Click(
        override val thought: String?,
        val elementId: Int,
        val semantic: Boolean = false
    ) : AgentAction

    /** Long-press the numbered element. */
    data class LongPress(override val thought: String?, val elementId: Int) : AgentAction

    /** Set text on an editable element. Secret fields are still blocked by the safety layer. */
    data class InputText(
        override val thought: String?,
        val elementId: Int,
        val text: String
    ) : AgentAction

    /**
     * Focus an input box by coordinates and then write text into it. Needed when an app
     * (WebView, Flutter, canvas, custom control) paints an input box that the accessibility
     * tree does not expose as an editable element.
     */
    data class InputTextAt(
        override val thought: String?,
        val x: Int,
        val y: Int,
        val text: String
    ) : AgentAction

    /**
     * Press the IME enter/search key on the focused input. Search boxes frequently have no
     * visible, clickable submit button in the tree, so typing alone cannot finish a search.
     */
    data class PressEnter(override val thought: String?) : AgentAction

    /** Scroll a scrollable element. [direction] is a [ScrollDirection] bit flag. */
    data class Scroll(
        override val thought: String?,
        val elementId: Int,
        val direction: Int
    ) : AgentAction

    /**
     * Scroll a container in small steps until [text] is visible. Unlike [Scroll], this action
     * checks the screen after each step, so a long list cannot be skipped in one big jump.
     */
    data class ScrollToText(
        override val thought: String?,
        val text: String,
        val direction: Int = ScrollDirection.DOWN,
        val maxSwipes: Int = 6,
        val index: Int = 1
    ) : AgentAction

    /** Tap an exact coordinate. */
    data class Tap(override val thought: String?, val x: Int, val y: Int) : AgentAction

    /**
     * Tap a visible label instead of guessing a coordinate. The loop resolves the label against
     * the current accessibility tree first, then against local OCR lines. Editable fields and
     * labels inside them are excluded, so a search box showing the same query is not mistaken
     * for the result row the user wants.
     */
    data class TapText(
        override val thought: String?,
        val text: String,
        val index: Int = 1,
        val exact: Boolean = false
    ) : AgentAction

    /** Long-press an exact coordinate. */
    data class LongPressCoord(
        override val thought: String?,
        val x: Int,
        val y: Int
    ) : AgentAction

    /** Drag from one point to another. */
    data class Swipe(
        override val thought: String?,
        val x1: Int,
        val y1: Int,
        val x2: Int,
        val y2: Int,
        val durationMs: Long
    ) : AgentAction

    /**
     * Launch an installed application by human-readable name (or package name). This is how
     * "帮我打开作业帮" works without making the model hunt for a launcher icon.
     */
    data class OpenApp(override val thought: String?, val name: String) : AgentAction
    /** System back. */
    data class Back(override val thought: String?) : AgentAction

    /**
     * System navigation that does not target a numbered element: return to the launcher,
     * open the recent-apps switcher, or pull down the notification shade. Every target still
     * passes through AccessibilityController and its SafetyGate.
     */
    data class SystemNav(
        override val thought: String?,
        val target: SystemNavTarget
    ) : AgentAction

    /** Wait for the UI to settle without touching it. */
    data class Wait(override val thought: String?, val ms: Long) : AgentAction

    /**
     * Ask for a screenshot of the current screen. Handled entirely by the loop: the next
     * observation carries an image, and nothing is touched on the device. Used in on-demand
     * screenshot mode when the text tree is not enough (image questions, icon-only UI).
     */
    data class Look(override val thought: String?) : AgentAction

    /**
     * Record one answer in the local answer ledger without touching the screen. Handled by the
     * loop like [Look]: the next prompt contains the ledger for verification. Valid inside a
     * batch, so a model can note an answer and type it in the same round trip.
     */
    data class NoteAnswer(
        override val thought: String?,
        val question: String,
        val answer: String,
        val confidence: String? = null
    ) : AgentAction

    /** The task is complete; [message] is shown to the user. */
    data class Finish(
        override val thought: String?,
        val message: String
    ) : AgentAction
}

class AgentActionParseException(message: String) : IllegalArgumentException(message)

/** Parses the model's JSON object into an [AgentAction], failing loudly on malformed input. */
object AgentActionParser {

    private val json = kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** Backwards-compatible entry point: exactly one action. */
    fun parse(raw: String?): AgentAction {
        val batch = parseBatch(raw)
        if (batch.size != 1) {
            throw AgentActionParseException("此接口只接受单个动作，收到 ${batch.size} 个；请改用 parseBatch")
        }
        return batch.single()
    }

    /**
     * Parses one model reply into 1..[MAX_BATCH_ACTIONS] actions.
     *
     * Accepted shapes:
     *  - {"action":"click","element_id":3}
     *  - {"thought":"...","actions":[{...},{...}]}
     *
     * A batch lets one model round trip cover several obvious steps (for example filling
     * three blanks), which is the difference between a 4-step and an 8-step task. Order is
     * preserved and `finish` may only be last, so nothing is silently dropped after it.
     */
    fun parseBatch(raw: String?): List<AgentAction> = parseSpec(raw).actions

    /** Parses the compatibility JSON protocol into the same validated plan as native tools. */
    fun parseSpec(raw: String?): ActionSpec {
        if (raw.isNullOrBlank()) {
            throw AgentActionParseException("模型没有返回动作内容")
        }
        val cleaned = stripCodeFence(raw)
        val root = try {
            json.parseToJsonElement(cleaned)
        } catch (e: Exception) {
            throw AgentActionParseException("动作不是合法 JSON：${e.message ?: "格式错误"}")
        }
        if (root !is kotlinx.serialization.json.JsonObject) {
            throw AgentActionParseException("动作必须是一个 JSON 对象")
        }

        val outerThought = root.string("thought")
        val batch = when (val rawActions = root["actions"]) {
            null -> listOf(parseOne(root, outerThought))
            is kotlinx.serialization.json.JsonArray -> rawActions.mapIndexed { index, element ->
                val obj = element as? kotlinx.serialization.json.JsonObject
                    ?: throw AgentActionParseException("actions[$index] 不是 JSON 对象")
                parseOne(obj, outerThought)
            }
            else -> throw AgentActionParseException("actions 必须是数组")
        }

        // plan is optional metadata. A malformed/unsafe plan must never invalidate the
        // current actions: the normal loop still has a valid single-step fallback.
        val plan = runCatching { TaskExecutionPlanParser.parse(root["plan"]) }.getOrNull()
        return ActionSpec.of(batch, ::AgentActionParseException, plan)
    }

    private fun parseOne(
        root: kotlinx.serialization.json.JsonObject,
        inheritedThought: String?
    ): AgentAction {
        val name = root.string("action")?.lowercase()
            ?: throw AgentActionParseException("缺少 action 字段，无法识别要执行的操作")
        val thought = root.string("thought") ?: inheritedThought

        return when (name) {
            "click", "tap_element" -> AgentAction.Click(thought, root.requireElementId())
            "long_press", "longpress" -> AgentAction.LongPress(thought, root.requireElementId())
            "input_text", "input", "type" -> AgentAction.InputText(
                thought,
                root.requireElementId(),
                root.string("text")
                    ?: throw AgentActionParseException("input_text 缺少 text 字段")
            )
            "input_text_at", "type_text_at", "input_at" -> AgentAction.InputTextAt(
                thought,
                root.requireInt("x"),
                root.requireInt("y"),
                root.string("text")
                    ?: throw AgentActionParseException("input_text_at 缺少 text 字段")
            )
            "press_enter", "enter_key", "ime_enter" -> AgentAction.PressEnter(thought)
            "scroll" -> AgentAction.Scroll(
                thought,
                root.requireElementId(),
                parseDirection(root.string("direction"))
            )
            "scroll_to_text", "scroll_text", "find_by_scrolling" -> {
                val text = (root.string("text") ?: root.string("label"))
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw AgentActionParseException("scroll_to_text 缺少 text（要滚动找到的文字）")
                AgentAction.ScrollToText(
                    thought = thought,
                    text = text,
                    direction = parseDirection(root.string("direction") ?: "down"),
                    maxSwipes = (root.long("max_swipes") ?: 6L).toInt().coerceIn(1, 10),
                    index = (root.long("index") ?: 1L).toInt().coerceAtLeast(1)
                )
            }
            "tap", "tap_coord" -> AgentAction.Tap(
                thought,
                root.requireInt("x"),
                root.requireInt("y")
            )
            "tap_text", "click_text", "tap_label", "click_label" -> AgentAction.TapText(
                thought = thought,
                text = (root.string("text") ?: root.string("label"))
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw AgentActionParseException("tap_text 缺少 text（要点击的可见文字）"),
                index = (root.long("index") ?: 1L).toInt().coerceAtLeast(1),
                exact = root.bool("exact") ?: false
            )
            "long_press_coord" -> AgentAction.LongPressCoord(
                thought,
                root.requireInt("x"),
                root.requireInt("y")
            )
            "swipe" -> AgentAction.Swipe(
                thought,
                root.requireInt("x1"),
                root.requireInt("y1"),
                root.requireInt("x2"),
                root.requireInt("y2"),
                (root.long("duration_ms") ?: DEFAULT_SWIPE_MS)
                    .coerceIn(MIN_SWIPE_MS, MAX_SWIPE_MS)
            )
            "open_app", "launch_app", "start_app" -> AgentAction.OpenApp(
                thought,
                (root.string("name") ?: root.string("app") ?: root.string("package"))
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw AgentActionParseException("open_app 缺少应用名称 name")
            )
            "back" -> AgentAction.Back(thought)
            "press_home", "home", "go_home" -> AgentAction.SystemNav(
                thought, SystemNavTarget.HOME
            )
            "open_recents", "recents", "recent_apps" -> AgentAction.SystemNav(
                thought, SystemNavTarget.RECENTS
            )
            "open_notifications", "notifications", "notification_shade" -> AgentAction.SystemNav(
                thought, SystemNavTarget.NOTIFICATIONS
            )
            "wait" -> AgentAction.Wait(
                thought,
                (root.long("ms") ?: DEFAULT_WAIT_MS).coerceIn(0L, MAX_WAIT_MS)
            )
            "look", "screenshot", "see_screen" -> AgentAction.Look(thought)
            "note_answer", "record_answer", "answer" -> {
                val question = root.string("question")?.trim().orEmpty()
                val answer = root.string("answer")?.trim().orEmpty()
                if (question.isEmpty()) {
                    throw AgentActionParseException("note_answer 缺少 question（题号或题目摘要）")
                }
                if (answer.isEmpty()) {
                    throw AgentActionParseException("note_answer 缺少 answer")
                }
                AgentAction.NoteAnswer(thought, question, answer, root.string("confidence"))
            }
            "finish", "done", "complete" -> AgentAction.Finish(
                thought,
                root.string("message") ?: "任务已完成"
            )
            else -> throw AgentActionParseException("未知动作类型：$name")
        }
    }

    private fun parseDirection(value: String?): Int = when (value?.lowercase()) {
        null, "down", "forward" -> ScrollDirection.DOWN
        "up", "backward" -> ScrollDirection.UP
        "left" -> ScrollDirection.LEFT
        "right" -> ScrollDirection.RIGHT
        else -> throw AgentActionParseException("无法识别滚动方向：$value")
    }

    // ---- tolerant field access (snake_case and camelCase) --------------------------------------

    private fun kotlinx.serialization.json.JsonObject.string(key: String): String? {
        val v = this[key] ?: this[key.toCamel()] ?: return null
        return (v as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull()
    }

    private fun kotlinx.serialization.json.JsonObject.requireElementId(): Int {
        val id = requireInt("element_id")
        if (id < 1) throw AgentActionParseException("element_id 必须从 1 开始，收到 $id")
        return id
    }

    /**
     * Some providers ignore response_format and wrap JSON in a markdown fence. Strip the
     * outermost fence so a correct action is not rejected three times and then aborted.
     */
    private fun stripCodeFence(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstLineEnd = trimmed.indexOf('\n')
        val body = if (firstLineEnd >= 0) trimmed.substring(firstLineEnd + 1) else trimmed
        val fenceEnd = body.lastIndexOf("```")
        return if (fenceEnd >= 0) body.substring(0, fenceEnd).trim() else body.trim()
    }

    private fun kotlinx.serialization.json.JsonObject.requireInt(key: String): Int =
        long(key)?.toInt()
            ?: throw AgentActionParseException("缺少整数字段 $key")

    private fun kotlinx.serialization.json.JsonObject.long(key: String): Long? {
        val v = (this[key] ?: this[key.toCamel()])
            as? kotlinx.serialization.json.JsonPrimitive ?: return null
        val text = v.contentOrNull() ?: return null
        return text.toLongOrNull() ?: text.toDoubleOrNull()?.toLong()
    }

    private fun kotlinx.serialization.json.JsonObject.bool(key: String): Boolean? {
        val v = (this[key] ?: this[key.toCamel()])
            as? kotlinx.serialization.json.JsonPrimitive ?: return null
        return when (v.contentOrNull()?.trim()?.lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            else -> null
        }
    }

    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNull(): String? =
        if (this is kotlinx.serialization.json.JsonNull) null else content

    private fun String.toCamel(): String {
        val parts = split('_')
        if (parts.size <= 1) return this
        return parts.first() + parts.drop(1).joinToString("") {
            it.replaceFirstChar { c -> c.uppercase() }
        }
    }

    private const val DEFAULT_SWIPE_MS = 400L
    private const val MIN_SWIPE_MS = 50L
    private const val MAX_SWIPE_MS = 5_000L
    private const val DEFAULT_WAIT_MS = 800L
    private const val MAX_WAIT_MS = 10_000L

    /** Upper bound for one batch reply; beyond this a model is usually guessing. */
    const val MAX_BATCH_ACTIONS = ActionSpec.MAX_ACTIONS
}
