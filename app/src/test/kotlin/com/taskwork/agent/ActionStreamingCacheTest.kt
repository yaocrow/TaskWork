package com.taskwork.agent

import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionStreamingCacheTest {

    private fun config(
        baseUrl: String = "http://10.0.2.2:18080",
        model: String = "mock",
        protocol: ProviderProtocol = ProviderProtocol.OLLAMA_CHAT
    ) = ProviderConfig(
        name = "Mock",
        type = ProviderType.OLLAMA,
        baseUrl = baseUrl,
        modelName = model,
        protocol = protocol
    )

    @Test
    fun marksOnlyMatchingProtocolEndpointAndModel() {
        ActionStreamingCache.clear()
        val first = config()
        ActionStreamingCache.markUnsupported(first)

        assertTrue(ActionStreamingCache.isUnsupported(first))
        assertFalse(ActionStreamingCache.isUnsupported(config(baseUrl = "http://10.0.2.2:11434")))
        assertFalse(ActionStreamingCache.isUnsupported(config(model = "other")))
        assertFalse(
            ActionStreamingCache.isUnsupported(config(protocol = ProviderProtocol.OPENAI_CHAT))
        )
    }

    @Test
    fun clearForgetsUnsupportedEndpoints() {
        ActionStreamingCache.clear()
        val config = config()
        ActionStreamingCache.markUnsupported(config)
        assertTrue(ActionStreamingCache.isUnsupported(config))
        ActionStreamingCache.clear()
        assertFalse(ActionStreamingCache.isUnsupported(config))
    }
}