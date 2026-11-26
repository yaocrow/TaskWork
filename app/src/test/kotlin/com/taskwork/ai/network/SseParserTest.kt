package com.taskwork.ai.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SseParserTest {

    @Test
    fun extractsTokenFromDataLine() {
        val ev = SseParser.parseLine(
            """data: {"choices":[{"delta":{"content":"你好"}}]}"""
        )
        assertTrue(ev is SseEvent.Token)
        assertEquals("你好", (ev as SseEvent.Token).text)
    }

    @Test
    fun doneMarkerEndsStream() {
        assertEquals(SseEvent.Done, SseParser.parseLine("data: [DONE]"))
    }

    @Test
    fun commentAndEmptyAndEventLinesAreIgnored() {
        assertEquals(SseEvent.Ignore, SseParser.parseLine(""))
        assertEquals(SseEvent.Ignore, SseParser.parseLine(": keep-alive"))
        assertEquals(SseEvent.Ignore, SseParser.parseLine("event: message"))
    }

    @Test
    fun emptyDataPayloadIsIgnored() {
        assertEquals(SseEvent.Ignore, SseParser.parseLine("data: "))
    }

    @Test
    fun chunkWithoutContentIsIgnored() {
        val ev = SseParser.parseLine(
            """data: {"choices":[{"delta":{"role":"assistant"}}]}"""
        )
        assertEquals(SseEvent.Ignore, ev)
    }

    @Test
    fun malformedChunkIsIgnoredNotThrown() {
        assertEquals(SseEvent.Ignore, SseParser.parseLine("data: not-json"))
    }

    @Test
    fun handlesLeadingWhitespaceAndSpaceAfterColon() {
        val ev = SseParser.parseLine(
            "  data: {\"choices\":[{\"delta\":{\"content\":\"X\"}}]}"
        )
        assertEquals("X", (ev as SseEvent.Token).text)
    }

    @Test
    fun fullStreamAccumulatesInOrder() {
        val raw = listOf(
            """data: {"choices":[{"delta":{"content":"a"}}]}""",
            "",
            """data: {"choices":[{"delta":{"content":"b"}}]}""",
            "data: [DONE]"
        )
        val tokens = raw.map { SseParser.parseLine(it) }
            .filterIsInstance<SseEvent.Token>()
            .joinToString("") { it.text }
        assertEquals("ab", tokens)
    }
}
