package com.taskwork.agent

import com.taskwork.phone.model.ScrollDirection
import com.taskwork.phone.model.SystemNavTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentActionParserTest {

    @Test
    fun parsesClick() {
        val a = AgentActionParser.parse("""{"thought":"go","action":"click","element_id":3}""")
        assertTrue(a is AgentAction.Click)
        assertEquals(3, (a as AgentAction.Click).elementId)
        assertEquals("go", a.thought)
    }

    @Test
    fun parsesInputText() {
        val a = AgentActionParser.parse(
            """{"action":"input_text","element_id":2,"text":"你好"}"""
        ) as AgentAction.InputText
        assertEquals(2, a.elementId)
        assertEquals("你好", a.text)
    }

    @Test
    fun parsesLabelTapWithIndexAndExact() {
        val a = AgentActionParser.parse(
            """{"action":"tap_text","text":"搜索结果","index":2,"exact":true}"""
        ) as AgentAction.TapText
        assertEquals("搜索结果", a.text)
        assertEquals(2, a.index)
        assertTrue(a.exact)
    }

    @Test
    fun labelTapDefaultsToFirstContainsMatch() {
        val a = AgentActionParser.parse(
            """{"action":"click_text","text":"查看详情"}"""
        ) as AgentAction.TapText
        assertEquals(1, a.index)
        assertTrue(!a.exact)
    }

    @Test(expected = AgentActionParseException::class)
    fun labelTapWithoutTextThrows() {
        AgentActionParser.parse("""{"action":"tap_text"}""")
    }

    @Test
    fun parsesCoordinateInputAndEnter() {
        val input = AgentActionParser.parse(
            """{"action":"input_text_at","x":540,"y":1020,"text":"孙笑川"}"""
        ) as AgentAction.InputTextAt
        assertEquals(540, input.x)
        assertEquals(1020, input.y)
        assertEquals("孙笑川", input.text)

        assertTrue(AgentActionParser.parse("""{"action":"press_enter"}""") is AgentAction.PressEnter)
    }

    @Test
    fun mapsScrollDirections() {
        val down = AgentActionParser.parse("""{"action":"scroll","element_id":1,"direction":"down"}""")
            as AgentAction.Scroll
        assertEquals(ScrollDirection.DOWN, down.direction)

        val up = AgentActionParser.parse("""{"action":"scroll","element_id":1,"direction":"up"}""")
            as AgentAction.Scroll
        assertEquals(ScrollDirection.UP, up.direction)
    }

    @Test
    fun parsesScrollToTextWithDefaults() {
        val action = AgentActionParser.parse(
            """{"action":"scroll_to_text","text":"列表条目12"}"""
        ) as AgentAction.ScrollToText
        assertEquals("列表条目12", action.text)
        assertEquals(ScrollDirection.DOWN, action.direction)
        assertEquals(6, action.maxSwipes)
        assertEquals(1, action.index)
    }

    @Test
    fun parsesScrollToTextUpWithLimit() {
        val action = AgentActionParser.parse(
            """{"action":"scroll_to_text","text":"登录","direction":"up","max_swipes":3}"""
        ) as AgentAction.ScrollToText
        assertEquals("登录", action.text)
        assertEquals(ScrollDirection.UP, action.direction)
        assertEquals(3, action.maxSwipes)
    }

    @Test
    fun parsesSwipeWithDuration() {
        val a = AgentActionParser.parse(
            """{"action":"swipe","x1":1,"y1":2,"x2":3,"y2":4,"duration_ms":500}"""
        ) as AgentAction.Swipe
        assertEquals(500L, a.durationMs)
    }

    @Test
    fun parsesBackAndFinish() {
        assertTrue(AgentActionParser.parse("""{"action":"back"}""") is AgentAction.Back)
        val f = AgentActionParser.parse("""{"action":"finish","message":"done"}""")
            as AgentAction.Finish
        assertEquals("done", f.message)
    }

    @Test
    fun parsesSystemNavigationAliases() {
        assertEquals(
            SystemNavTarget.HOME,
            (AgentActionParser.parse("""{"action":"press_home"}""") as AgentAction.SystemNav).target
        )
        assertEquals(
            SystemNavTarget.RECENTS,
            (AgentActionParser.parse("""{"action":"recent_apps"}""") as AgentAction.SystemNav).target
        )
        assertEquals(
            SystemNavTarget.NOTIFICATIONS,
            (AgentActionParser.parse("""{"action":"open_notifications"}""") as AgentAction.SystemNav).target
        )
    }

    @Test
    fun parsesOpenAppByNameOrPackage() {
        val byName = AgentActionParser.parse(
            """{"action":"open_app","name":"作业帮"}"""
        ) as AgentAction.OpenApp
        assertEquals("作业帮", byName.name)

        val byPackage = AgentActionParser.parse(
            """{"action":"launch_app","package":"com.zuoyebang.airclass"}"""
        ) as AgentAction.OpenApp
        assertEquals("com.zuoyebang.airclass", byPackage.name)
    }
    @Test
    fun waitDefaultsWhenMsMissing() {
        val a = AgentActionParser.parse("""{"action":"wait"}""") as AgentAction.Wait
        assertEquals(800L, a.ms)
    }

    @Test
    fun acceptsCamelCaseFields() {
        val a = AgentActionParser.parse("""{"action":"click","elementId":7}""")
            as AgentAction.Click
        assertEquals(7, a.elementId)
    }

    @Test(expected = AgentActionParseException::class)
    fun missingActionThrows() {
        AgentActionParser.parse("""{"element_id":1}""")
    }

    @Test(expected = AgentActionParseException::class)
    fun missingElementIdThrows() {
        AgentActionParser.parse("""{"action":"click"}""")
    }

    @Test(expected = AgentActionParseException::class)
    fun unknownActionThrows() {
        AgentActionParser.parse("""{"action":"explode"}""")
    }

    @Test(expected = AgentActionParseException::class)
    fun invalidJsonThrows() {
        AgentActionParser.parse("not json")
    }

    @Test(expected = AgentActionParseException::class)
    fun blankThrows() {
        AgentActionParser.parse("")
    }

    @Test(expected = AgentActionParseException::class)
    fun badDirectionThrows() {
        AgentActionParser.parse("""{"action":"scroll","element_id":1,"direction":"sideways"}""")
    }

    @Test
    fun parsesBatchAndInheritsOuterThought() {
        val actions = AgentActionParser.parseBatch(
            """{"thought":"一次填两空","actions":[
                {"action":"input_text","element_id":1,"text":"6"},
                {"action":"click","element_id":2}
            ]}"""
        )
        assertEquals(2, actions.size)
        assertEquals("一次填两空", actions[0].thought)
        assertEquals("6", (actions[0] as AgentAction.InputText).text)
        assertTrue(actions[1] is AgentAction.Click)
    }

    @Test
    fun batchAllowsFinishOnlyAsLastAction() {
        val actions = AgentActionParser.parseBatch(
            """{"actions":[{"action":"back"},{"action":"finish","message":"done"}]}"""
        )
        assertEquals(2, actions.size)
        assertTrue(actions.last() is AgentAction.Finish)
    }

    @Test
    fun singleObjectStillParsesAsOneActionBatch() {
        val actions = AgentActionParser.parseBatch(
            """{"action":"click","element_id":3}"""
        )
        assertEquals(1, actions.size)
        assertTrue(actions.single() is AgentAction.Click)
    }

    @Test(expected = AgentActionParseException::class)
    fun finishInTheMiddleIsRejected() {
        AgentActionParser.parseBatch(
            """{"actions":[{"action":"finish","message":"x"},{"action":"back"}]}"""
        )
    }

    @Test(expected = AgentActionParseException::class)
    fun moreThanFiveActionsIsRejected() {
        AgentActionParser.parseBatch(
            """{"actions":[
                {"action":"back"},{"action":"back"},{"action":"back"},
                {"action":"back"},{"action":"back"},{"action":"back"}
            ]}"""
        )
    }

    @Test(expected = AgentActionParseException::class)
    fun emptyActionsArrayIsRejected() {
        AgentActionParser.parseBatch("""{"actions":[]}""")
    }

    @Test(expected = AgentActionParseException::class)
    fun nonObjectBatchElementIsRejected() {
        AgentActionParser.parseBatch("""{"actions":["click"]}""")
    }

    @Test(expected = AgentActionParseException::class)
    fun singleActionApiRejectsAMultiActionBatchWithAClearError() {
        AgentActionParser.parse(
            """{"actions":[{"action":"back"},{"action":"back"}]}"""
        )
    }


    @Test
    fun parsesLook() {
        val action = AgentActionParser.parse("""{"thought":"看不清","action":"look"}""")
        assertTrue(action is AgentAction.Look)
    }

    @Test
    fun rejectsLookInsideABatch() {
        try {
            AgentActionParser.parseBatch(
                """{"actions":[{"action":"look"},{"action":"back"}]}"""
            )
            org.junit.Assert.fail("look must be rejected in a batch")
        } catch (e: AgentActionParseException) {
            assertTrue(e.message!!.contains("look"))
        }
    }
}