package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionStreamParserTest {

    @Test
    fun findsCompleteFirstActionBeforeArrayCloses() {
        val buffer = """{"thought":"mock batch","actions":[{"action":"wait","ms":200}"""
        val ready = ActionStreamParser.findReady(buffer)
        assertEquals(1, ready.size)
        assertTrue(ready.single().action is AgentAction.Wait)
        assertEquals(200L, (ready.single().action as AgentAction.Wait).ms)
    }

    @Test
    fun findsCompleteSingleActionObject() {
        val buffer = """{"thought":"mock batch","actions":[{"action":"wait","ms":200}]}"""
        val ready = ActionStreamParser.findReady(buffer)
        assertEquals(1, ready.size)
        assertTrue(ready.single().action is AgentAction.Wait)
    }

    @Test
    fun findsTwoCompleteActions() {
        val buffer = """{"thought":"mock batch","actions":[{"action":"wait","ms":200},{"action":"wait","ms":300}]}"""
        val ready = ActionStreamParser.findReady(buffer)
        assertEquals(2, ready.size)
        assertEquals(300L, (ready[1].action as AgentAction.Wait).ms)
    }

    @Test
    fun ignoresIncompleteActionObject() {
        val buffer = """{"thought":"mock batch","actions":[{"action":"wait","ms":200"""
        assertTrue(ActionStreamParser.findReady(buffer).isEmpty())
    }

    @Test
    fun parsesTopLevelSingleAction() {
        val buffer = """{"action":"wait","ms":200}"""
        val ready = ActionStreamParser.findReady(buffer)
        assertEquals(1, ready.size)
        assertTrue(ready.single().action is AgentAction.Wait)
    }
}