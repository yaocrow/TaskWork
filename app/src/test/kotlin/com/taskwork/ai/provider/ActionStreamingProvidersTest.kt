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

class ActionStreamingProvidersTest {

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
        apiKey = "test-key",
        capabilities = ModelCapabilities(
            supportsVision = true,
            supportsStreaming = true,
            supportsToolCalling = true,
            supportsStructuredOutput = true
        ),
        protocol = protocol
    )

    private fun request() = MultimodalRequest(
        messages = listOf(ChatMessage(ChatRole.USER, "打开设置")),
        tools = emptyList()
    )

    @Test
    fun anthropicForwardsCompleteTextActionBeforeStreamEnds() = runBlocking {
        val lines = listOf(
            """data: {"type":"message_start","message":{"usage":{"input_tokens":10,"output_tokens":1}}}""",
            """data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"{\"thought\":\"go\",\"actions\":[{\"action\":\"wait\",\"ms\":200}]}"}}""",
            """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":5}}""",
            """data: {"type":"message_stop"}"""
        )
        val streaming = FakeStreamingExecutor(lines)
        val provider = AnthropicMessagesProvider(
            config(
                ProviderType.ANTHROPIC,
                ProviderProtocol.ANTHROPIC_MESSAGES,
                "https://api.anthropic.com",
                "claude-sonnet-4-5"
            ),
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
        assertEquals(10, completed.reply.usage.promptTokens)
        assertEquals(5, completed.reply.usage.completionTokens)
        assertTrue(streaming.calls.single().body.contains("\"stream\":true"))
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            streaming.calls.single().url
        )
    }

    @Test
    fun geminiForwardsFunctionCallAndTextAsStreamEvents() = runBlocking {
        val lines = listOf(
            """data: {"candidates":[{"content":{"parts":[{"text":"{\"thought\":\"go\",\"action\":\"wait\",\"ms\":200}"}]}}]}""",
            """data: {"candidates":[{"content":{"parts":[]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5,"totalTokenCount":15}}"""
        )
        val streaming = FakeStreamingExecutor(lines)
        val provider = GeminiNativeProvider(
            config(
                ProviderType.GEMINI,
                ProviderProtocol.GEMINI_NATIVE,
                "https://generativelanguage.googleapis.com",
                "gemini-2.5-flash"
            ),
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
        assertEquals("STOP", completed.reply.finishReason)
        assertTrue(streaming.calls.single().url.contains("streamGenerateContent?alt=sse"))
    }
}