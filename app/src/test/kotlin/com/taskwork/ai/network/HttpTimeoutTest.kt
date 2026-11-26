package com.taskwork.ai.network

import org.junit.Assert.assertEquals
import org.junit.Test

class HttpTimeoutTest {
    @Test
    fun normalClientHasWholeCallDeadline() {
        assertEquals(30_000L, OkHttpExecutor.defaultClient().callTimeoutMillis.toLong())
    }

    @Test
    fun streamingClientDoesNotInheritActionDeadline() {
        assertEquals(0L, OkHttpExecutor.defaultStreamingClient().callTimeoutMillis.toLong())
        assertEquals(300_000L, OkHttpExecutor.defaultStreamingClient().readTimeoutMillis.toLong())
    }
}