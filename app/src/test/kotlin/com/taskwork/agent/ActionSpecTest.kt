package com.taskwork.agent

import com.taskwork.ai.provider.ToolCall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionSpecTest {
    @Test
    fun `json and native tools produce identical normalized plan`() {
        val json = AgentActionParser.parseSpec(
            """{"actions":[{"action":"note_answer","question":"第1题","answer":"A"},{"action":"input_text","element_id":2,"text":"A"}]}"""
        )
        val native = PhoneToolCatalog.toSpec(
            listOf(
                ToolCall("1", "note_answer", """{"question":"第1题","answer":"A"}"""),
                ToolCall("2", "type_text", """{"element_id":2,"text":"A"}""")
            )
        )
        assertEquals(json.actions, native.actions)
        assertEquals(1, json.notes.size)
        assertEquals(1, json.deviceActions.size)
        assertTrue(json.deviceActions.single() is AgentAction.InputText)
    }

    @Test
    fun `both protocols reject finish before another action`() {
        val jsonError = runCatching {
            AgentActionParser.parseSpec(
                """{"actions":[{"action":"finish"},{"action":"click","element_id":1}]}"""
            )
        }.exceptionOrNull()
        val nativeError = runCatching {
            PhoneToolCatalog.toSpec(
                listOf(
                    ToolCall("1", "finish", "{}"),
                    ToolCall("2", "tap", """{"element_id":1}""")
                )
            )
        }.exceptionOrNull()
        assertTrue(jsonError is AgentActionParseException)
        assertTrue(nativeError is PhoneToolCallException)
        assertTrue(jsonError!!.message!!.contains("finish"))
        assertTrue(nativeError!!.message!!.contains("finish"))
    }

    @Test
    fun `both protocols reject mixed look and oversized batches`() {
        assertTrue(runCatching {
            AgentActionParser.parseSpec("""{"actions":[{"action":"look"},{"action":"wait"}]}""")
        }.exceptionOrNull() is AgentActionParseException)
        assertTrue(runCatching {
            PhoneToolCatalog.toSpec(
                listOf(ToolCall("1", "look", "{}"), ToolCall("2", "wait", "{}"))
            )
        }.exceptionOrNull() is PhoneToolCallException)

        val jsonBatch = (1..6).joinToString(",") { """{"action":"wait"}""" }
        assertTrue(runCatching {
            AgentActionParser.parseSpec("""{"actions":[$jsonBatch]}""")
        }.exceptionOrNull() is AgentActionParseException)
        assertTrue(runCatching {
            PhoneToolCatalog.toSpec((1..6).map { ToolCall("$it", "wait", "{}") })
        }.exceptionOrNull() is PhoneToolCallException)
    }

    @Test
    fun `spec separates finish notes device actions and look`() {
        val finish = AgentActionParser.parseSpec("""{"action":"finish","message":"done"}""")
        assertTrue(finish.onlyFinish)
        assertTrue(finish.deviceActions.isEmpty())
        assertFalse(finish.hasUnverifiedActionsBeforeFinish)

        val look = AgentActionParser.parseSpec("""{"action":"look"}""")
        assertTrue(look.lookOnly)

        val unverified = AgentActionParser.parseSpec(
            """{"actions":[{"action":"click","element_id":1},{"action":"finish"}]}"""
        )
        assertTrue(unverified.hasUnverifiedActionsBeforeFinish)
    }

    @Test
    fun `page switch only permits trailing waits`() {
        val valid = AgentActionParser.parseSpec(
            """{"actions":[{"action":"open_app","name":"browser"},{"action":"wait"}]}"""
        )
        assertFalse(valid.hasInvalidPageSwitchSequence)

        val invalid = AgentActionParser.parseSpec(
            """{"actions":[{"action":"open_app","name":"browser"},{"action":"click","element_id":1}]}"""
        )
        assertTrue(invalid.hasInvalidPageSwitchSequence)
    }
}
