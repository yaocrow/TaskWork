package com.taskwork.ui.chat

import com.taskwork.data.local.entity.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageSearchTest {

    private fun message(id: Long, role: String, content: String) =
        MessageEntity(
            id = id,
            conversationId = 7L,
            role = role,
            content = content
        )

    @Test
    fun matchingIsCaseInsensitiveAndKeepsTranscriptOrder() {
        val messages = listOf(
            message(1, "USER", "请检查 Deployment 脚本"),
            message(2, "ASSISTANT", "这是 deployment 的结果"),
            message(3, "ASSISTANT", "无关内容")
        )

        val hits = filterChatMessages(messages, " deployment ")

        assertEquals(listOf(1L, 2L), hits.map { it.id })
    }

    @Test
    fun blankQueryMatchesNothing() {
        val messages = listOf(message(1, "USER", "hello"))
        assertTrue(filterChatMessages(messages, "   ").isEmpty())
    }

    @Test
    fun resultListIsCappedAtEightyMessages() {
        val messages = (1L..90L).map { message(it, "USER", "needle $it") }
        assertEquals(80, filterChatMessages(messages, "needle").size)
    }

    @Test
    fun snippetKeepsHitAndAddsContextEllipses() {
        val content = "开头 " + "甲".repeat(80) + " 关键错误在这里 " + "乙".repeat(80)
        val snippet = searchMessageSnippet(content, "关键错误")

        assertTrue(snippet.contains("关键错误"))
        assertTrue(snippet.startsWith("…"))
        assertTrue(snippet.endsWith("…"))
    }

    @Test
    fun whitespaceIsCollapsedWithoutLosingTheQuery() {
        val snippet = searchMessageSnippet("第一行\n\n    第二行 keyword", "keyword")
        assertEquals("第一行 第二行 keyword", snippet)
    }
}
