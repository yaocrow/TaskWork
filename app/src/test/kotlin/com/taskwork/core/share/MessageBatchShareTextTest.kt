package com.taskwork.core.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageBatchShareTextTest {

    private fun entry(role: String, content: String, attachment: Boolean = false) =
        MessageBatchShareText.Entry(
            role = role,
            content = content,
            createdAt = 1_700_000_000_000L,
            hasAttachment = attachment
        )

    @Test
    fun transcriptKeepsOrderAndRoleLabels() {
        val text = MessageBatchShareText.transcript(
            listOf(
                entry("USER", "先查资料"),
                entry("ASSISTANT", "已经整理好了")
            )
        )
        assertTrue(text.contains("## 1. 提问"))
        assertTrue(text.contains("## 2. 回答"))
        assertTrue(text.indexOf("先查资料") < text.indexOf("已经整理好了"))
    }

    @Test
    fun attachmentOnlyEntryGetsAnImagePlaceholder() {
        val text = MessageBatchShareText.transcript(
            listOf(entry("USER", "", attachment = true))
        )
        assertTrue(text.contains("[图片]"))
    }

    @Test
    fun blankEntryStillRemainsVisible() {
        val text = MessageBatchShareText.transcript(listOf(entry("ASSISTANT", "   ")))
        assertTrue(text.contains("[空消息]"))
    }

    @Test
    fun emptySelectionProducesNoTranscript() {
        assertEquals("", MessageBatchShareText.transcript(emptyList()))
    }

    @Test
    fun documentAddsCountAndFileNameUsesMarkdown() {
        val transcript = MessageBatchShareText.transcript(listOf(entry("USER", "你好")))
        val document = MessageBatchShareText.document(transcript, count = 1)
        assertTrue(document.startsWith("# TaskWork 对话摘录"))
        assertTrue(document.contains("- 共 1 条消息"))
        assertTrue(document.contains("你好"))
        assertTrue(MessageBatchShareText.fileName(1_700_000_000_000L).endsWith(".md"))
        assertTrue(MessageBatchShareText.fileName(1_700_000_000_000L).startsWith("TaskWork-对话摘录-"))
    }
}
