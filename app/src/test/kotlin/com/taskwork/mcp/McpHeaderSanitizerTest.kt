package com.taskwork.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpHeaderSanitizerTest {

    @Test
    fun removesClientManagedHeadersAndInvalidValues() {
        val clean = McpServerRepository.sanitizeHeaders(
            mapOf(
                "Authorization" to "Bearer abc",
                "X-Api-Key" to "key",
                "Host" to "evil.example",
                "Content-Type" to "text/plain",
                "X-Bad" to "line\ninjection",
                "Empty" to ""
            )
        )
        assertEquals(mapOf("Authorization" to "Bearer abc", "X-Api-Key" to "key"), clean)
    }

    @Test
    fun headerNamesAreCaseInsensitiveAndLimited() {
        val headers = linkedMapOf<String, String>()
        (1..20).forEach { headers["X-Header-$it"] = "v$it" }
        headers["x-header-1"] = "duplicate-case"
        val clean = McpServerRepository.sanitizeHeaders(headers)
        assertEquals(16, clean.size)
        assertEquals("v1", clean["X-Header-1"])
    }

    @Test
    fun rejectsInjectionCharacters() {
        assertFalse(McpServerRepository.sanitizeHeaders(mapOf("X-Test" to "a\rb")).containsKey("X-Test"))
        assertTrue(McpServerRepository.sanitizeHeaders(mapOf("X-Test" to "ok")).containsKey("X-Test"))
    }
}