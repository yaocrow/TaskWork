package com.taskwork.ai.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHistoryWindowTest {

    private fun user(id: Int) = ChatMessage(ChatRole.USER, "u$id")
    private fun assistant(id: Int) = ChatMessage(ChatRole.ASSISTANT, "a$id")

    @Test
    fun keepsEverythingWhenItFits() {
        val messages = listOf(user(1), assistant(1), user(2))
        assertEquals(messages, ChatHistoryWindow.take(messages, maxChars = 1000))
    }

    @Test
    fun emptyInputStaysEmpty() {
        assertTrue(ChatHistoryWindow.take(emptyList()).isEmpty())
    }

    @Test
    fun dropsOldestTurnsFirst() {
        val messages = (1..10).map { ChatMessage(ChatRole.USER, "x".repeat(100)) }
        val windowed = ChatHistoryWindow.take(messages, maxChars = 350)
        assertTrue(windowed.size < messages.size)
        // The newest turn must always survive.
        assertEquals(messages.last(), windowed.last())
    }

    @Test
    fun alwaysKeepsSystemPrompt() {
        val system = ChatMessage(ChatRole.SYSTEM, "you are helpful")
        val messages = listOf(system) + (1..20).map { ChatMessage(ChatRole.USER, "y".repeat(100)) }
        val windowed = ChatHistoryWindow.take(messages, maxChars = 500)
        assertEquals(system, windowed.first())
    }

    @Test
    fun clipsCurrentTurnWhenItAloneExceedsBudget() {
        val big = ChatMessage(ChatRole.USER, "z".repeat(5000))
        val windowed = ChatHistoryWindow.take(listOf(big), maxChars = 100)
        assertEquals(1, windowed.size)
        assertEquals(100, windowed.first().content.length)
    }

    @Test
    fun zeroBudgetStillReturnsCurrentTurn() {
        val messages = listOf(user(1), user(2))
        val windowed = ChatHistoryWindow.take(messages, maxChars = 0)
        assertEquals(listOf(messages.last()), windowed)
    }

    @Test
    fun windowKeepsOrderOfSurvivingTurns() {
        val messages = listOf(user(1), assistant(1), user(2), assistant(2))
        val windowed = ChatHistoryWindow.take(messages, maxChars = 4)
        val originalOrder = messages.filter { windowed.contains(it) }
        assertEquals(originalOrder, windowed)
        assertFalse(windowed.isEmpty())
    }
}
