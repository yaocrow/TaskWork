package com.taskwork.ai.provider

import com.taskwork.ai.FakeHttpExecutor
import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.network.StreamingExecutor
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AIProviderFactoryTest {

    private val fake = FakeHttpExecutor()
    private val fakeStreaming = object : StreamingExecutor {
        override fun stream(url: String, authHeader: String?, jsonBody: String) =
            flowOf<String>()
    }
    private val factory = AIProviderFactory(fake, fakeStreaming)

    private fun cfg(id: Long, isDefault: Boolean) = ProviderConfig(
        id = id,
        name = "p$id",
        type = ProviderType.CUSTOM,
        baseUrl = "https://$id.example/v1",
        modelName = "m$id",
        capabilities = ModelCapabilities(),
        apiKey = "k",
        isDefault = isDefault
    )

    @Test
    fun emptyConfigReturnsNull() {
        assertNull(factory.assemble(emptyList()))
    }

    @Test
    fun singleProviderGetsRetryWrapperWithoutFailover() {
        val result = factory.assemble(listOf(cfg(1, isDefault = true)))
        assertTrue(result is RetryingProvider)
        assertEquals(1L, result!!.config.id)
    }

    @Test
    fun singleAlsoGetsRetryWrapper() {
        val result = factory.single(cfg(3, isDefault = true))
        assertTrue(result is RetryingProvider)
        assertEquals(3L, result.config.id)
    }

    @Test
    fun defaultProviderBecomesPrimaryInsideFailover() {
        val result = factory.assemble(
            listOf(cfg(1, isDefault = false), cfg(2, isDefault = true))
        )
        assertTrue(result is FailoverProvider)
        assertEquals(2L, result!!.config.id) // primary is the default
    }

    @Test
    fun firstProviderIsPrimaryWhenNoDefault() {
        val result = factory.assemble(
            listOf(cfg(1, isDefault = false), cfg(2, isDefault = false))
        )
        assertTrue(result is FailoverProvider)
        assertEquals(1L, result!!.config.id)
    }

    @Test
    fun protocolSelectsNativeAdapter() {
        val base = cfg(1, isDefault = true)
        assertTrue(factory.create(base) is OpenAiCompatProvider)
        assertTrue(
            factory.create(
                base.copy(type = ProviderType.ANTHROPIC, protocol = ProviderProtocol.ANTHROPIC_MESSAGES)
            ) is AnthropicMessagesProvider
        )
        assertTrue(
            factory.create(
                base.copy(type = ProviderType.GEMINI, protocol = ProviderProtocol.GEMINI_NATIVE)
            ) is GeminiNativeProvider
        )
        assertTrue(
            factory.create(
                base.copy(type = ProviderType.OLLAMA, protocol = ProviderProtocol.OLLAMA_CHAT)
            ) is OllamaProvider
        )
    }
}
