package com.taskwork.core.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageShareTextTest {

    @Test
    fun roleLabelsAndFileNamesAreSafeForTheSystemPicker() {
        val stamp = 1_763_097_600_000L
        assertEquals("提问", MessageShareText.roleLabel("USER"))
        assertEquals("回答", MessageShareText.roleLabel("ASSISTANT"))
        val name = MessageShareText.fileName("USER", stamp)
        assertTrue(name.startsWith("TaskWork-提问-"))
        assertTrue(name.endsWith(".md"))
        assertTrue(name.none { it in "\\/:*?\"<>|" })
    }

    @Test
    fun documentKeepsRoleTimeAndOriginalContent() {
        val text = "第一行\n第二行"
        val document = MessageShareText.document("ASSISTANT", text, 1_763_097_600_000L)
        assertTrue(document.contains("角色：回答"))
        assertTrue(document.contains("第一行\n第二行"))
        assertTrue(document.endsWith("\n"))
    }

    @Test
    fun documentDoesNotDuplicateTrailingNewline() {
        val document = MessageShareText.document("USER", "内容\n", 1_763_097_600_000L)
        assertTrue(document.endsWith("内容\n"))
        assertEquals(1, Regex("\n$").findAll(document).count())
    }
}
