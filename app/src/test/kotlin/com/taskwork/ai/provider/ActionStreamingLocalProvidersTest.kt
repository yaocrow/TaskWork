package com.taskwork.ai.provider

import com.taskwork.ai.FakeHttpExecutor
import com.taskwork.ai.FakeStreamingExecutor
import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionStreamingLocalProvidersTest {

    private fun config(
        type: ProviderType,
        protocol: ProviderProtocol,
        baseUrl: String,
        model: String
    ) = ProviderConfig(
        id = 1,
        name = type.displayName,
        type = type,
        baseUrl = baseUrl,
        modelName = model,
        apiKey = if (protocol == ProviderProtocol.OLLAMA_CHAT) null else "test-key",
        capabilities = ModelCapabilities(
            supportsVision = true,
            supportsToolCalling = true,
            supportsStructuredOutput = true,
            supportsStreaming = true
        ),
        protocol = protocol
    )

    private fun request() = MultimodalRequest(
        messages = listOf(ChatMessage(ChatRole.USER, "打开设置")),
        tools = emptyList()
    )

    @Test
    fun ollamaForwardsNdjsonContentBeforeDone() = runBlocking {
        val lines = listOf(
            """{"message":{"role":"assistant","content":"{\"thought\":\"go\",\"actions\":[{\"action\":\"wait\",\"ms\":200}]}"},"done":false}""",
            """{"message":{"role":"assistant","content":""},"done":true,"prompt_eval_count":10,"eval_count":5}"""
        )
        val streaming = FakeStreamingExecutor(lines)
        val provider = OllamaProvider(
            config(ProviderType.OLLAMA, ProviderProtocol.OLLAMA_CHAT, "http://10.0.2.2:18080", "mock"),
            FakeHttpExecutor(),
            streaming
        )

        val events = provider.streamAction(request()).toList()
        val text = events.filterIsInstance<ProviderActionStreamEvent.ContentDelta>()
            .joinToString("") { it.text }
        val completed = events.filterIsInstance<ProviderActionStreamEvent.Completed>().single()

        assertTrue(provider.supportsActionStreaming)
        assertTrue(text.contains("\"action\":\"wait\""))
        assertEquals(text, completed.reply.actionJson)
        assertEquals(15, completed.reply.usage.totalTokens)
        assertTrue(streaming.calls.single().body.contains("\"stream\":true"))
        assertEquals("http://10.0.2.2:18080/api/chat", streaming.calls.single().url)
    }

    @Test
    fun openAiForwardsSseContentBeforeDone() = runBlocking {
        val lines = listOf(
            """data: {"choices":[{"delta":{"content":"{\"thought\":\"go\",\"actions\":[{\"action\":\"wait\",\"ms\":200}]}"},"finish_reason":null}]}""",
            """data: {"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}""",
            """data: [DONE]"""
        )
        val streaming = FakeStreamingExecutor(lines)
        val provider = OpenAiCompatProvider(
            config(ProviderType.OPENAI, ProviderProtocol.OPENAI_CHAT, "https://api.openai.com/v1", "gpt-4.1"),
            FakeHttpExecutor(),
            streaming
        )

        val events = provider.streamAction(request()).toList()
        val text = events.filterIsInstance<ProviderActionStreamEvent.ContentDelta>()
            .joinToString("") { it.text }
        val completed = events.filterIsInstance<ProviderActionStreamEvent.Completed>().single()

        assertTrue(provider.supportsActionStreaming)
        assertTrue(text.contains("\"action\":\"wait\""))
        assertEquals(text, completed.reply.actionJson)
        assertEquals(15, completed.reply.usage.totalTokens)
        assertTrue(streaming.calls.single().body.contains("\"stream\":true"))
        assertEquals("https://api.openai.com/v1/chat/completions", streaming.calls.single().url)
    }
}