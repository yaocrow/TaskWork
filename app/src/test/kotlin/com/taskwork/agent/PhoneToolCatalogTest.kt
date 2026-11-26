package com.taskwork.agent

import com.taskwork.ai.provider.ToolCall
import com.taskwork.phone.model.SystemNavTarget
import com.taskwork.phone.model.ScrollDirection
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PhoneToolCatalogTest {

    @Test
    fun catalogueHasStableNamesAndObjectSchemas() {
        val names = PhoneToolCatalog.tools.map { it.name }
        assertEquals(
            listOf("tap", "tap_point", "tap_text", "type_text", "type_text_at", "press_enter", "scroll", "scroll_to_text", "open_app", "press_back", "press_home", "open_recents", "open_notifications", "wait", "look", "swipe", "note_answer", "finish", "plan_steps"),
            names
        )
        PhoneToolCatalog.tools.forEach { tool ->
            val schema = tool.parameters
            assertEquals("object", schema["type"]?.jsonPrimitive?.content)
            assertTrue("${tool.name} needs properties", schema["properties"] != null)
        }
    }

    @Test
    fun noteAnswerMapsToLedgerActionAndCanShareABatch() {
        val actions = PhoneToolCatalog.toActions(
            listOf(
                ToolCall("1", "note_answer", """{"question":"第2题","answer":"C","confidence":"low"}"""),
                ToolCall("2", "type_text", """{"element_id":2,"text":"C"}""")
            )
        )
        val note = actions[0] as AgentAction.NoteAnswer
        assertEquals("第2题", note.question)
        assertEquals("C", note.answer)
        assertEquals("low", note.confidence)
        assertTrue(actions[1] is AgentAction.InputText)
    }

    @Test
    fun tapMapsToClickAndLongPress() {
        val click = PhoneToolCatalog.toActions(
            listOf(ToolCall("1", "tap", """{"element_id":3}"""))
        ).single()
        assertTrue(click is AgentAction.Click)
        assertEquals(3, (click as AgentAction.Click).elementId)

        val long = PhoneToolCatalog.toActions(
            listOf(ToolCall("2", "tap", """{"elementId":4,"long_press":true}"""))
        ).single()
        assertTrue(long is AgentAction.LongPress)
        assertEquals(4, (long as AgentAction.LongPress).elementId)
    }

    @Test
    fun typeScrollOpenBackAndWaitMapToActions() {
        val actions = PhoneToolCatalog.toActions(
            listOf(
                ToolCall("1", "type_text", """{"element_id":2,"text":"42"}"""),
                ToolCall("2", "scroll", """{"element_id":5,"direction":"up"}"""),
                ToolCall("3", "open_app", """{"name":"作业帮"}"""),
                ToolCall("4", "press_back", "{}"),
                ToolCall("5", "wait", """{"ms":1500}""")
            )
        )
        assertTrue(actions[0] is AgentAction.InputText)
        assertEquals("42", (actions[0] as AgentAction.InputText).text)
        assertEquals(ScrollDirection.UP, (actions[1] as AgentAction.Scroll).direction)
        assertEquals("作业帮", (actions[2] as AgentAction.OpenApp).name)
        assertTrue(actions[3] is AgentAction.Back)
        assertEquals(1500L, (actions[4] as AgentAction.Wait).ms)
    }

    @Test
    fun scrollToTextMapsToDedicatedAction() {
        val action = PhoneToolCatalog.toActions(
            listOf(
                ToolCall(
                    "1",
                    "scroll_to_text",
                    """{"text":"列表条目12","direction":"up","max_swipes":3}"""
                )
            )
        ).single() as AgentAction.ScrollToText
        assertEquals("列表条目12", action.text)
        assertEquals(ScrollDirection.UP, action.direction)
        assertEquals(3, action.maxSwipes)
    }

    @Test
    fun systemNavigationToolsMapToGuardedNavigationActions() {
        val components = PhoneToolCatalog.toActions(
            listOf(
                ToolCall("1", "press_home", "{}"),
                ToolCall("2", "open_recents", "{}"),
                ToolCall("3", "open_notifications", "{}")
            )
        )
        assertEquals(SystemNavTarget.HOME, (components[0] as AgentAction.SystemNav).target)
        assertEquals(SystemNavTarget.RECENTS, (components[1] as AgentAction.SystemNav).target)
        assertEquals(SystemNavTarget.NOTIFICATIONS, (components[2] as AgentAction.SystemNav).target)
    }

    @Test
    fun swipeFinishesWithClampedDuration() {
        val action = PhoneToolCatalog.toActions(
            listOf(
                ToolCall(
                    "1",
                    "swipe",
                    """{"x1":10,"y1":20,"x2":30,"y2":40,"duration_ms":99999}"""
                )
            )
        ).single() as AgentAction.Swipe
        assertEquals(10, action.x1)
        assertEquals(40, action.y2)
        assertEquals(5_000L, action.durationMs)
    }

    @Test
    fun finishMustBeTheLastCall() {
        try {
            PhoneToolCatalog.toActions(
                listOf(
                    ToolCall("1", "finish", """{"message":"done"}"""),
                    ToolCall("2", "tap", """{"element_id":1}""")
                )
            )
            fail("expected PhoneToolCallException")
        } catch (e: PhoneToolCallException) {
            assertTrue(e.message.orEmpty().contains("finish"))
        }
    }

    @Test
    fun unknownToolAndMissingArgumentsAreRejected() {
        try {
            PhoneToolCatalog.toActions(listOf(ToolCall("1", "shell", "{}")))
            fail("expected rejection")
        } catch (e: PhoneToolCallException) {
            assertTrue(e.message.orEmpty().contains("未知工具"))
        }

        try {
            PhoneToolCatalog.toActions(listOf(ToolCall("1", "tap", "{}")))
            fail("expected rejection")
        } catch (e: PhoneToolCallException) {
            assertTrue(e.message.orEmpty().contains("element_id"))
        }
    }

    @Test
    fun malformedArgumentsAreRejected() {
        try {
            PhoneToolCatalog.toActions(listOf(ToolCall("1", "tap", "not-json")))
            fail("expected rejection")
        } catch (e: PhoneToolCallException) {
            assertTrue(e.message.orEmpty().contains("JSON"))
        }
    }

    @Test
    fun malformedFinishMessageIsRecoveredInsteadOfFailingTheTask() {
        val action = PhoneToolCatalog.toActions(
            listOf(
                ToolCall(
                    "1",
                    "finish",
                    """{"message":"推荐路线：当前路线 571公里 / 6小时11分 / ¥262"""
                )
            )
        ).single() as AgentAction.Finish
        assertTrue(action.message.contains("571公里"))
        assertTrue(action.message.contains("¥262"))
    }

    @Test
    fun oversizedBatchIsRejected() {
        val calls = (1..6).map { ToolCall(it.toString(), "press_back", "{}") }
        try {
            PhoneToolCatalog.toActions(calls)
            fail("expected rejection")
        } catch (e: PhoneToolCallException) {
            assertTrue(e.message.orEmpty().contains("超过上限"))
        }
    }

    @Test
    fun coordinateInputAndEnterMapToActions() {
        val actions = PhoneToolCatalog.toActions(
            listOf(
                ToolCall("1", "tap_point", """{"x":540,"y":1020}"""),
                ToolCall("2", "type_text_at", """{"x":540,"y":1020,"text":"孙笑川"}"""),
                ToolCall("3", "press_enter", "{}")
            )
        )
        val tap = actions[0] as AgentAction.Tap
        assertEquals(540, tap.x)
        assertEquals(1020, tap.y)
        val input = actions[1] as AgentAction.InputTextAt
        assertEquals("孙笑川", input.text)
        assertTrue(actions[2] is AgentAction.PressEnter)
    }

    @Test
    fun labelTapMapsToTapText() {
        val actions = PhoneToolCatalog.toActions(
            listOf(
                ToolCall("1", "tap_text", """{"text":"进入该吧","index":1}""")
            )
        )
        val tap = actions.single() as AgentAction.TapText
        assertEquals("进入该吧", tap.text)
        assertEquals(1, tap.index)
    }

    @Test
    fun oversizedLabelTapIsRejected() {
        try {
            PhoneToolCatalog.toActions(
                listOf(ToolCall("1", "tap_text", """{"text":"${"字".repeat(121)}"}""" ))
            )
            fail("expected rejection")
        } catch (e: PhoneToolCallException) {
            assertTrue(e.message.orEmpty().contains("120"))
        }
    }

    @Test
    fun coordinateInputRequiresText() {
        try {
            PhoneToolCatalog.toActions(
                listOf(ToolCall("1", "type_text_at", """{"x":10,"y":20}"""))
            )
            fail("expected rejection")
        } catch (e: PhoneToolCallException) {
            assertTrue(e.message.orEmpty().contains("text"))
        }
    }

    @Test
    fun schemaRequiredFieldsAreExplicit() {
        val tap = PhoneToolCatalog.tools.first { it.name == "tap" }.parameters
        val required = tap["required"]?.jsonArray ?: error("missing required")
        assertEquals(1, required.size)
        assertTrue(tap.toString().contains("element_id"))
    }


    @Test
    fun lookMapsToTheScreenshotAction() {
        val action = PhoneToolCatalog.toActions(listOf(ToolCall("1", "look", "{}"))).single()
        assertTrue(action is AgentAction.Look)
    }

    @Test
    fun lookCannotBeMixedWithRealActions() {
        try {
            PhoneToolCatalog.toActions(
                listOf(
                    ToolCall("1", "look", "{}"),
                    ToolCall("2", "press_back", "{}")
                )
            )
            fail("look must not be combined with other tools")
        } catch (e: PhoneToolCallException) {
            assertTrue(e.message!!.contains("look"))
        }
    }
}