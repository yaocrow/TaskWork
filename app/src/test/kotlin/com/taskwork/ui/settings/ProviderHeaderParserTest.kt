package com.taskwork.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderHeaderParserTest {

    @Test
    fun parsesOneHeaderPerLine() {
        val parsed = ProviderEditViewModel.parseHeaders(
            "X-Title: TaskWork\nHTTP-Referer: https://example.com\n"
        )
        assertEquals("TaskWork", parsed["X-Title"])
        assertEquals("https://example.com", parsed["HTTP-Referer"])
    }

    @Test
    fun keepsColonsInsideValueAndSkipsMalformedLines() {
        val parsed = ProviderEditViewModel.parseHeaders(
            "Authorization: Bearer abc:def\nnot-a-header\n: empty-name\nX-Ok: value"
        )
        assertEquals("Bearer abc:def", parsed["Authorization"])
        assertEquals("value", parsed["X-Ok"])
        assertEquals(2, parsed.size)
    }

    @Test
    fun blankInputYieldsEmptyMap() {
        assertTrue(ProviderEditViewModel.parseHeaders("   \n\n").isEmpty())
    }
}
