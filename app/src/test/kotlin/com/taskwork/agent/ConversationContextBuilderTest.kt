package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationContextBuilderTest {

    private fun msg(role: String, text: String) = ConversationContextBuilder.Message(role, text)

    @Test
    fun dropsTheTaskMessageThatWasJustWritten() {
        val context = ConversationContextBuilder.build(
            messages = listOf(
                msg("USER", "帮我做第一题"),
                msg("ASSISTANT", "【手机任务】已完成：答案 42"),
                msg("USER", "第 3 题也做了")
            ),
            currentTask = "第 3 题也做了"
        )
        assertTrue(context.contains("帮我做第一题"))
        assertTrue(context.contains("答案 42"))
        assertFalse(context.contains("第 3 题也做了"))
    }

    @Test
    fun keepsChronologicalOrderAndLabelsRoles() {
        val context = ConversationContextBuilder.build(
            messages = listOf(msg("USER", "一"), msg("USER", "二"), msg("USER", "三")),
            currentTask = ""
        )
        assertTrue(context.indexOf("一") < context.indexOf("二"))
        assertTrue(context.indexOf("二") < context.indexOf("三"))
        assertTrue(context.startsWith("用户：一"))
    }

    @Test
    fun emptyConversationProducesNothing() {
        assertEquals("", ConversationContextBuilder.build(emptyList(), "任务"))
        assertEquals(
            "",
            ConversationContextBuilder.build(listOf(msg("USER", "任务")), currentTask = "任务")
        )
    }

    @Test
    fun longHistoryIsCappedFromTheNewestEnd() {
        val messages = (1..20).map { msg("ASSISTANT", "第${it}条：" + "内容".repeat(120)) }
        val context = ConversationContextBuilder.build(messages, currentTask = "", maxChars = 300)
        assertTrue(context.length <= 320)
        // Newest message survives; the oldest is dropped first.
        assertTrue(context.contains("第20条"))
        assertFalse(context.contains("第1条"))
    }

    @Test
    fun newlinesAreFlattenedSoTheBlockStaysOneLinePerMessage() {
        val context = ConversationContextBuilder.build(
            messages = listOf(msg("ASSISTANT", "第一行\n第二行")),
            currentTask = ""
        )
        assertEquals("助手：第一行 第二行", context)
    }
}
