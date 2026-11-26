package com.taskwork.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSearchTextTest {

    @Test
    fun `query is trimmed and length-limited`() {
        assertEquals("雨课堂", ConversationSearchText.normalizeQuery("  雨课堂  "))
        assertEquals(
            ConversationSearchText.MAX_QUERY_CHARS,
            ConversationSearchText.normalizeQuery("q".repeat(200))?.length
        )
    }

    @Test
    fun `blank query does not start a search`() {
        assertNull(ConversationSearchText.normalizeQuery(""))
        assertNull(ConversationSearchText.normalizeQuery("   "))
    }

    @Test
    fun `sqlite wildcard characters are preserved as literal query text`() {
        assertEquals("100%_完成", ConversationSearchText.normalizeQuery(" 100%_完成 "))
    }

    @Test
    fun `snippet collapses newlines and whitespace`() {
        assertEquals(
            "第一行 第二行 雨课堂作业",
            ConversationSearchText.cleanSnippet("  第一行\n第二行\t雨课堂作业  ")
        )
    }

    @Test
    fun `long snippet is clipped with an ellipsis`() {
        val snippet = ConversationSearchText.cleanSnippet("答".repeat(300))!!
        assertEquals(ConversationSearchText.MAX_SNIPPET_CHARS, snippet.length)
        assertTrue(snippet.endsWith("…"))
    }

    @Test
    fun `empty snippet returns null`() {
        assertNull(ConversationSearchText.cleanSnippet(null))
        assertNull(ConversationSearchText.cleanSnippet(" \n\t "))
    }
}