package com.taskwork.agent

import com.taskwork.ai.provider.ToolCall
import com.taskwork.phone.model.ScrollDirection
import com.taskwork.phone.testNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TaskExecutionPlanTest {

    @Test
    fun parsesSupportedStepsAndDropsTheInitialActionPrefix() {
        val plan = TaskExecutionPlanParser.parse(
            """
            {
              "plan": [
                {"action":"open_app","name":"设置","expect":"设置"},
                {"action":"tap_text","text":"网络和互联网","expect":["网络","Internet"]},
                {"action":"input_text","target_text":"搜索","text":"Wi-Fi","expect":"Wi-Fi"},
                {"action":"press_enter","expect":"Wi-Fi"},
                {"action":"finish","message":"已打开 Wi-Fi 设置"}
              ]
            }
            """.trimIndent()
        )!!

        assertEquals(5, plan.size)
        val after = plan.withoutInitialActions(listOf(AgentAction.OpenApp(null, "设置")))
        assertEquals(4, after.size)
        assertTrue(after.steps[0].action is TaskPlanStepAction.TapText)
        assertEquals(listOf("网络", "Internet"), after.steps[0].expectedAny)
    }

    @Test
    fun rejectsCoordinateActionsAndInputWithoutTarget() {
        try {
            TaskExecutionPlanParser.parse(
                """[{"action":"tap","x":100,"y":200,"expect":"结果"}]"""
            )
            fail("coordinate plan must be rejected")
        } catch (_: TaskExecutionPlanParseException) {
        }

        try {
            TaskExecutionPlanParser.parse(
                """[{"action":"input_text","text":"Wi-Fi","expect":"结果"}]"""
            )
            fail("input without a stable field label must be rejected")
        } catch (_: TaskExecutionPlanParseException) {
        }
    }

    @Test
    fun finishMustBeLastAndPlanIsBounded() {
        try {
            TaskExecutionPlanParser.parse(
                """[{"action":"finish","message":"done"},{"action":"back"}]"""
            )
            fail("finish before the end must be rejected")
        } catch (_: TaskExecutionPlanParseException) {
        }

        val tooMany = (1..9).joinToString(",") {
            """{"action":"wait","ms":100,"expect":"x"}"""
        }
        try {
            TaskExecutionPlanParser.parse("[$tooMany]")
            fail("plan must be capped")
        } catch (_: TaskExecutionPlanParseException) {
        }
    }

    @Test
    fun findsOnlyAFullyClosedPlanInAStreamingBuffer() {
        val partial = """{"plan":[{"action":"tap_text","text":"A","expect":"B" """
        assertNull(TaskExecutionPlanParser.findCompletePlan(partial))

        val complete = """{"plan":[{"action":"tap_text","text":"A","expect":"B"}],"actions":[{"action":"wait","ms":1}]"""
        val plan = TaskExecutionPlanParser.findCompletePlan(complete)!!
        assertEquals(1, plan.size)
        assertTrue(plan.steps[0].action is TaskPlanStepAction.TapText)
    }

    @Test
    fun nativePlanToolSharesTheSameStrictPlanShape() {
        val spec = PhoneToolCatalog.toSpec(
            listOf(
                ToolCall("a", "plan_steps", """{"steps":[{"action":"open_app","name":"设置","expect":"设置"},{"action":"finish","message":"done"}]}"""),
                ToolCall("b", "tap_text", """{"text":"设置"}""")
            )
        )
        assertEquals(1, spec.actions.size)
        assertTrue(spec.actions[0] is AgentAction.TapText)
        assertEquals(2, spec.plan?.size)
        assertTrue(spec.plan!!.steps[0].action is TaskPlanStepAction.OpenApp)
    }

    @Test
    fun localInputResolutionRefusesAmbiguousFields() {
        val observation = testObservation(
            listOf(
                testNode(elementId = 1, text = "搜索", editable = true, hint = "搜索"),
                testNode(elementId = 2, text = "搜索", editable = true, hint = "搜索")
            )
        )
        val step = TaskExecutionStep(
            TaskPlanStepAction.InputText(targetText = "搜索", text = "Wi-Fi")
        )
        val result = LocalPlanResolver.resolve(step, observation)
        assertTrue(result is LocalPlanResolution.Missing)
    }

    @Test
    fun expectationMatchesTextAndForegroundPackage() {
        val observation = testObservation(
            listOf(testNode(elementId = 1, text = "Wi-Fi 已连接", clickable = true)),
            foreground = "com.android.settings"
        )
        val step = TaskExecutionStep(
            action = TaskPlanStepAction.TapText("Wi-Fi"),
            expectedAny = listOf("Wi-Fi 已连接"),
            expectedPackage = "com.android.settings"
        )
        assertTrue(LocalPlanResolver.expectationMet(step, observation))
        assertTrue(
            !LocalPlanResolver.expectationMet(
                step.copy(expectedPackage = "com.demo"),
                observation
            )
        )
    }
}
