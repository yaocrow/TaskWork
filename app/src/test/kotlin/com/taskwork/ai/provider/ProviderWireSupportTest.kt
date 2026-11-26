package com.taskwork.ai.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderWireSupportTest {

    @Test
    fun originDropsPathAndQuery() {
        assertEquals(
            "https://api.openai.com",
            ProviderWireSupport.originOf("https://api.openai.com/v1/chat/completions")
        )
        assertEquals(
            "https://dashscope.aliyuncs.com",
            ProviderWireSupport.originOf("  https://dashscope.aliyuncs.com/compatible-mode/v1  ")
        )
    }

    @Test
    fun originKeepsExplicitPort() {
        assertEquals("http://127.0.0.1:11434", ProviderWireSupport.originOf("http://127.0.0.1:11434/api"))
        assertEquals("https://gw.example.com:8443", ProviderWireSupport.originOf("https://gw.example.com:8443/v1"))
    }

    @Test
    fun originRejectsNonHttpInput() {
        assertNull(ProviderWireSupport.originOf(""))
        assertNull(ProviderWireSupport.originOf("not a url"))
        assertNull(ProviderWireSupport.originOf("ftp://example.com/x"))
    }
}
