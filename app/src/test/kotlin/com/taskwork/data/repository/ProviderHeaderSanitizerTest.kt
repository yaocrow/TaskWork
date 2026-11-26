package com.taskwork.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ProviderHeaderSanitizerTest {

    @Test
    fun keepsWellFormedCustomHeaders() {
        val cleaned = ProviderRepository.sanitizeHeaders(
            mapOf(
                "HTTP-Referer" to "https://example.com",
                "X-Title" to "TaskWork"
            )
        )
        assertEquals("https://example.com", cleaned["HTTP-Referer"])
        assertEquals("TaskWork", cleaned["X-Title"])
    }

    @Test
    fun dropsHeaderInjectionAndTransportControlledNames() {
        val cleaned = ProviderRepository.sanitizeHeaders(
            mapOf(
                "X-Evil" to "value\r\nAuthorization: Bearer stolen",
                "Host" to "attacker.example",
                "Content-Length" to "999",
                "Bad Name" to "x",
                "" to "y"
            )
        )
        assertFalse(cleaned.containsKey("X-Evil"))
        assertFalse(cleaned.containsKey("Host"))
        assertFalse(cleaned.containsKey("Content-Length"))
        assertFalse(cleaned.containsKey("Bad Name"))
        assertEquals(0, cleaned.size)
    }

    @Test
    fun duplicateNamesAreCaseInsensitive() {
        val cleaned = ProviderRepository.sanitizeHeaders(
            mapOf("X-Test" to "a", "x-test" to "b")
        )
        assertEquals(1, cleaned.size)
    }
}
