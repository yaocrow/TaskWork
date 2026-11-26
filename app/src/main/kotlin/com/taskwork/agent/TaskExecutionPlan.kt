package com.taskwork.agent

import com.taskwork.ai.provider.ToolCall
import com.taskwork.phone.model.ScrollDirection
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * A short, model-authored plan for steps *after* the current decision.
 *
 * The plan is deliberately an execution hint, not a second action protocol: every step still
 * becomes an ordinary [AgentAction] and therefore still passes through PhoneToolCatalog ->
 * AgentEnvironment -> AccessibilityController -> SafetyGate. It cannot carry raw coordinates,
 * arbitrary element ids, or a bypassing command.
 *
 * A step is allowed to describe only stable, visible targets:
 *  - open_app by name;
 *  - tap_text by visible label;
 *  - input_text with a field label and the literal text;
 *  - scroll_to_text by visible label;
 *  - press_enter / wait / back / finish.
 *
 * `expect` is the local page check after the step. If the text/package does not appear, the
 * plan stops and the normal model loop resumes. This is what keeps the optimisation generic:
 * no package name, app layout or task-specific shortcut is baked into the executor.
 */
data class TaskExecutionPlan(
    val steps: List<TaskExecutionStep>
) {
    val size: Int get() = steps.size

    /**
     * Models often write the whole task plan, including the actions already present in this
     * reply. Drop that matching prefix so the local executor does not repeat them. Matching is
     * intentionally conservative; if anything is ambiguous, the plan is left untouched and
     * the normal page-expectation check will stop it.
     */
    fun withoutInitialActions(initial: List<AgentAction>): TaskExecutionPlan {
        var consumed = 0
        while (consumed < initial.size && consumed < steps.size) {
            val step = steps[consumed]
            if (!step.matches(initial[consumed])) break
            consumed++
        }
        return if (consumed == 0) this else copy(steps = steps.drop(consumed))
    }

    companion object {
        const val MAX_STEPS = 8
    }
}

private fun TaskExecutionStep.matches(action: AgentAction): Boolean {
    val step = this.action
    return when (action) {
        is AgentAction.OpenApp -> step is TaskPlanStepAction.OpenApp &&
            normalizePlanText(step.name) == normalizePlanText(action.name)

        is AgentAction.TapText -> step is TaskPlanStepAction.TapText &&
            normalizePlanText(step.text) == normalizePlanText(action.text)

        is AgentAction.InputText -> step is TaskPlanStepAction.InputText &&
            normalizePlanText(step.text) == normalizePlanText(action.text)

        is AgentAction.PressEnter -> step is TaskPlanStepAction.PressEnter
        is AgentAction.Back -> step is TaskPlanStepAction.Back
        is AgentAction.Wait -> step is TaskPlanStepAction.Wait && action.ms == step.ms
        is AgentAction.Finish -> step is TaskPlanStepAction.Finish
        is AgentAction.ScrollToText -> step is TaskPlanStepAction.ScrollToText &&
            normalizePlanText(step.text) == normalizePlanText(action.text)
        else -> false
    }
}

data class TaskExecutionStep(
    val action: TaskPlanStepAction,
    val expectedAny: List<String> = emptyList(),
    val expectedPackage: String? = null
)

sealed interface TaskPlanStepAction {
    data class OpenApp(val name: String) : TaskPlanStepAction
    data class TapText(val text: String, val index: Int = 1) : TaskPlanStepAction
    data class InputText(val targetText: String, val text: String) : TaskPlanStepAction
    data class ScrollToText(
        val text: String,
        val direction: Int = ScrollDirection.DOWN
    ) : TaskPlanStepAction

    data object PressEnter : TaskPlanStepAction
    data class Wait(val ms: Long) : TaskPlanStepAction
    data object Back : TaskPlanStepAction
    data class Finish(val message: String) : TaskPlanStepAction
}

class TaskExecutionPlanParseException(message: String) : IllegalArgumentException(message)

/** Strict parser for the compatibility JSON protocol and the native `plan_steps` tool. */
object TaskExecutionPlanParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(raw: JsonElement?): TaskExecutionPlan? {
        if (raw == null || raw is JsonNull) return null
        val array = when (raw) {
            is JsonArray -> raw
            is JsonObject -> (raw["steps"] ?: raw["plan"]) as? JsonArray
                ?: throw TaskExecutionPlanParseException("plan.steps 必须是数组")
            else -> throw TaskExecutionPlanParseException("plan 必须是数组或 {steps:[...]} 对象")
        }
        if (array.isEmpty()) return null
        if (array.size > TaskExecutionPlan.MAX_STEPS) {
            throw TaskExecutionPlanParseException(
                "计划最多 ${TaskExecutionPlan.MAX_STEPS} 步，收到 ${array.size} 步"
            )
        }

        var sawFinish = false
        val steps = array.mapIndexed { index, element ->
            val obj = element as? JsonObject
                ?: throw TaskExecutionPlanParseException("plan[$index] 不是 JSON 对象")
            if (sawFinish) {
                throw TaskExecutionPlanParseException("finish 必须是计划的最后一步")
            }
            val action = parseAction(obj, index)
            if (action is TaskPlanStepAction.Finish) sawFinish = true
            TaskExecutionStep(
                action = action,
                expectedAny = parseExpectedText(obj, index),
                expectedPackage = obj.string("expect_package", "expected_package")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            )
        }
        return TaskExecutionPlan(steps)
    }

    fun parse(raw: String?): TaskExecutionPlan? {
        if (raw.isNullOrBlank()) return null
        return parse(json.parseToJsonElement(raw))
    }

    fun parseToolCall(call: ToolCall): TaskExecutionPlan? {
        if (call.name != PhoneToolCatalog.PLAN_STEPS) {
            throw TaskExecutionPlanParseException("不是 plan_steps 工具调用")
        }
        val root = json.parseToJsonElement(call.argumentsJson.ifBlank { "{}" }) as? JsonObject
            ?: throw TaskExecutionPlanParseException("plan_steps 参数不是 JSON 对象")
        return parse(root["steps"])
    }

    /**
     * Extracts a complete `plan` value from a streaming JSON prefix.
     *
     * Action streaming starts executing as soon as the first action object is complete; waiting
     * for the final brace would lose the plan when an early open_app stops the stream. This
     * scanner only accepts a fully closed plan array/object, never a guessed prefix.
     */
    fun findCompletePlan(buffer: String): TaskExecutionPlan? {
        val key = Regex("\"plan\"\\s*:\\s*").find(buffer) ?: return null
        val start = key.range.last + 1
        if (start >= buffer.length) return null
        if (buffer[start] != '[' && buffer[start] != '{') return null
        var depth = 0
        var inString = false
        var escaped = false
        var i = start
        while (i < buffer.length) {
            val c = buffer[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                i++
                continue
            }
            when (c) {
                '"' -> inString = true
                '[', '{' -> depth++
                ']', '}' -> {
                    depth--
                    if (depth == 0) {
                        return runCatching {
                            parse(json.parseToJsonElement(buffer.substring(start, i + 1)))
                        }.getOrNull()
                    }
                }
            }
            i++
        }
        return null
    }

    private fun parseAction(obj: JsonObject, index: Int): TaskPlanStepAction {
        val name = obj.string("action")?.lowercase()
            ?: throw TaskExecutionPlanParseException("plan[$index] 缺少 action")
        return when (name) {
            "open_app", "launch_app", "start_app" -> {
                val app = obj.string("name", "app", "package")?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw TaskExecutionPlanParseException("open_app 缺少 name")
                TaskPlanStepAction.OpenApp(app)
            }

            "tap_text", "click_text", "tap_label", "click_label" -> {
                val text = obj.string("text", "label")?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw TaskExecutionPlanParseException("tap_text 缺少 text")
                if (text.length > MAX_TAP_TEXT_CHARS) {
                    throw TaskExecutionPlanParseException("tap_text 文字太长")
                }
                TaskPlanStepAction.TapText(
                    text = text,
                    index = (obj.long("index") ?: 1L).toInt().coerceAtLeast(1)
                )
            }

            "input_text", "type_text", "type" -> {
                val text = obj.string("text")?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw TaskExecutionPlanParseException("input_text 缺少 text")
                if (text.length > MAX_INPUT_TEXT_CHARS) {
                    throw TaskExecutionPlanParseException("input_text 文字太长")
                }
                val target = obj.string("target_text", "target", "field", "field_text")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw TaskExecutionPlanParseException(
                        "input_text 必须带 target_text（输入框的可见文字/提示），否则无法在后续页面安全定位"
                    )
                TaskPlanStepAction.InputText(target, text)
            }

            "scroll_to_text", "scroll_text", "find_by_scrolling" -> {
                val text = obj.string("text", "label")?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw TaskExecutionPlanParseException("scroll_to_text 缺少 text")
                if (text.length > MAX_TAP_TEXT_CHARS) {
                    throw TaskExecutionPlanParseException("scroll_to_text 文字太长")
                }
                TaskPlanStepAction.ScrollToText(
                    text = text,
                    direction = direction(obj.string("direction") ?: "down")
                )
            }

            "press_enter", "enter_key", "ime_enter" -> TaskPlanStepAction.PressEnter
            "wait" -> TaskPlanStepAction.Wait(
                (obj.long("ms") ?: 800L).coerceIn(0L, MAX_WAIT_MS)
            )

            "back", "press_back" -> TaskPlanStepAction.Back
            "finish", "done", "complete" -> TaskPlanStepAction.Finish(
                obj.string("message")?.take(MAX_FINISH_CHARS) ?: "任务已完成"
            )

            // Click/coordinate actions are intentionally rejected in a multi-screen plan:
            // their ids and pixels belong to the snapshot that produced this reply, not to the
            // page after an earlier open_app/tap. The normal model loop can still use them.
            "click", "tap", "tap_point", "swipe", "long_press", "long_press_coord",
            "input_text_at", "type_text_at" -> throw TaskExecutionPlanParseException(
                "plan 不支持 $name；请改用 tap_text/input_text(target_text)/scroll_to_text/back 等可重新定位的动作"
            )

            else -> throw TaskExecutionPlanParseException("plan[$index] 未知动作：$name")
        }
    }

    private fun parseExpectedText(obj: JsonObject, index: Int): List<String> {
        val value = obj["expect"] ?: obj["expected"] ?: return emptyList()
        val raw = when (value) {
            is JsonPrimitive -> listOfNotNull(value.contentOrNull)
            is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            else -> throw TaskExecutionPlanParseException("plan[$index].expect 必须是字符串或字符串数组")
        }
        return raw.map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.take(MAX_EXPECT_CHARS) }
            .distinct()
            .take(MAX_EXPECT_VALUES)
    }

    private fun direction(raw: String): Int = when (raw.lowercase()) {
        "down", "forward" -> ScrollDirection.DOWN
        "up", "backward" -> ScrollDirection.UP
        else -> throw TaskExecutionPlanParseException("无法识别滚动方向：$raw")
    }

    private fun JsonObject.string(vararg keys: String): String? {
        for (key in keys) {
            val value = this[key] as? JsonPrimitive ?: continue
            value.contentOrNull?.let { return it }
        }
        return null
    }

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

    private const val MAX_TAP_TEXT_CHARS = 120
    private const val MAX_INPUT_TEXT_CHARS = 4_000
    private const val MAX_FINISH_CHARS = 2_000
    private const val MAX_EXPECT_CHARS = 80
    private const val MAX_EXPECT_VALUES = 4
    private const val MAX_WAIT_MS = 10_000L
}

/** A plan step converted to the existing action/device path, or a truthful local stop. */
sealed interface LocalPlanResolution {
    data class Execute(val action: AgentAction) : LocalPlanResolution
    data class Finish(val message: String) : LocalPlanResolution
    data class Missing(val reason: String) : LocalPlanResolution
}

/**
 * Resolves plan steps against the *current* observation only. No future element id is trusted.
 * Ambiguous input fields are not guessed: the plan stops and the model gets a fresh page.
 */
object LocalPlanResolver {

    fun resolve(step: TaskExecutionStep, observation: AgentObservation): LocalPlanResolution =
        when (val action = step.action) {
            is TaskPlanStepAction.OpenApp -> LocalPlanResolution.Execute(
                AgentAction.OpenApp(null, action.name)
            )

            is TaskPlanStepAction.TapText -> {
                val target = TextTargetResolver.resolve(
                    observation = observation,
                    query = action.text,
                    index = action.index
                ) ?: return LocalPlanResolution.Missing(
                    "当前页面没有可点击文字「${action.text.take(40)}」"
                )
                val resolved = AgentAction.Tap(null, target.x, target.y)
                LocalPlanResolution.Execute(resolved)
            }

            is TaskPlanStepAction.InputText -> {
                val candidates = ScreenPromptBuilder.visibleElements(observation.snapshot)
                    .filter { node ->
                        node.editable && node.enabled && !node.isSecretInput &&
                            inputTargetMatches(node, action.targetText)
                    }
                when {
                    candidates.isEmpty() -> LocalPlanResolution.Missing(
                        "当前页面没有匹配「${action.targetText.take(40)}」的可编辑输入框"
                    )
                    candidates.size > 1 -> LocalPlanResolution.Missing(
                        "当前页面有 ${candidates.size} 个输入框匹配「${action.targetText.take(40)}」，不猜目标"
                    )
                    else -> {
                        val node = candidates.single()
                        if (node.elementId > 0) {
                            LocalPlanResolution.Execute(
                                AgentAction.InputText(null, node.elementId, action.text)
                            )
                        } else if (!node.bounds.isEmpty) {
                            LocalPlanResolution.Execute(
                                AgentAction.InputTextAt(
                                    null,
                                    node.bounds.centerX,
                                    node.bounds.centerY,
                                    action.text
                                )
                            )
                        } else {
                            LocalPlanResolution.Missing(
                                "输入框「${action.targetText.take(40)}」既没有 element_id 也没有可点击坐标"
                            )
                        }
                    }
                }
            }

            is TaskPlanStepAction.ScrollToText -> LocalPlanResolution.Execute(
                AgentAction.ScrollToText(
                    thought = null,
                    text = action.text,
                    direction = action.direction,
                    maxSwipes = 8
                )
            )

            TaskPlanStepAction.PressEnter -> LocalPlanResolution.Execute(
                AgentAction.PressEnter(null)
            )

            is TaskPlanStepAction.Wait -> LocalPlanResolution.Execute(
                AgentAction.Wait(null, action.ms)
            )

            TaskPlanStepAction.Back -> LocalPlanResolution.Execute(AgentAction.Back(null))

            is TaskPlanStepAction.Finish -> LocalPlanResolution.Finish(action.message)
        }

    fun expectationMet(step: TaskExecutionStep, observation: AgentObservation): Boolean {
        val expectedPackage = step.expectedPackage?.trim()?.takeIf { it.isNotEmpty() }
        if (expectedPackage != null && !packageMatches(observation.foregroundPackage, expectedPackage)) {
            return false
        }
        if (step.expectedAny.isEmpty()) return true

        val haystack = buildString {
            observation.snapshot.flatNodes.forEach { node ->
                listOfNotNull(node.text, node.description, node.hint).forEach {
                    append(it).append('\n')
                }
            }
            observation.ocr?.takeIf { it.ok }?.lines?.forEach { line ->
                append(line.text).append('\n')
            }
        }
        val normalizedHaystack = normalizePlanText(haystack)
        return step.expectedAny.any { expected ->
            normalizedHaystack.contains(normalizePlanText(expected))
        }
    }

    private fun inputTargetMatches(node: com.taskwork.phone.model.ScreenNode, target: String): Boolean {
        val labels = listOfNotNull(node.text, node.description, node.hint)
            .joinToString(" ")
        return normalizePlanText(labels).contains(normalizePlanText(target))
    }

    private fun packageMatches(actual: String?, expected: String): Boolean {
        val actualLower = actual?.lowercase() ?: return false
        val expectedLower = expected.lowercase()
        return actualLower == expectedLower || actualLower.contains(expectedLower)
    }
}

private fun normalizePlanText(value: String): String =
    value.replace('\n', ' ')
        .replace('\r', ' ')
        .replace(Regex("""\s+"""), "")
        .trim()
        .lowercase()
