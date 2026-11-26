package com.taskwork.ai.provider

import com.taskwork.ai.FakeHttpExecutor
import com.taskwork.ai.FakeStreamingExecutor
import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.network.HttpResult
import com.taskwork.ai.network.ProviderErrorKind
import com.taskwork.ai.network.ProviderException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AnthropicMessagesProviderTest {

    private val fake = FakeHttpExecutor()

    private fun config(
        baseUrl: String = "https://api.anthropic.com",
        key: String? = "sk-ant",
        vision: Boolean = true
    ) = ProviderConfig(
        id = 1,
        name = "Claude",
        type = ProviderType.ANTHROPIC,
        baseUrl = baseUrl,
        modelName = "claude-sonnet-4-5",
        capabilities = ModelCapabilities(supportsVision = vision, supportsStreaming = true),
        apiKey = key,
        protocol = ProviderProtocol.ANTHROPIC_MESSAGES
    )

    private val success = """
        {"id":"msg_1","type":"message","role":"assistant",
         "content":[{"type":"text","text":"你好"}],
         "usage":{"input_tokens":10,"output_tokens":5},
         "stop_reason":"end_turn"}
    """.trimIndent()

    @Test
    fun parsesSuccessAndSendsNativeHeaders() = runBlocking {
        fake.enqueue(HttpResult(200, success))
        val reply = AnthropicMessagesProvider(config(), fake, FakeStreamingExecutor())
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "在吗")))

        assertEquals("你好", reply.text)
        assertEquals(10, reply.usage.promptTokens)
        assertEquals(5, reply.usage.completionTokens)
        assertEquals(15, reply.usage.totalTokens)
        assertEquals("end_turn", reply.finishReason)

        val call = fake.lastCall()
        assertEquals("https://api.anthropic.com/v1/messages", call.url)
        assertEquals("sk-ant", call.headers["x-api-key"])
        assertEquals("2023-06-01", call.headers["anthropic-version"])
        assertFalse(call.headers.containsKey("Authorization"))
        assertTrue(call.body.contains("\"max_tokens\":4096"))
        assertTrue(call.body.contains("\"model\":\"claude-sonnet-4-5\""))
    }

    @Test
    fun systemPromptMovesToTopLevelField() = runBlocking {
        fake.enqueue(HttpResult(200, success))
        AnthropicMessagesProvider(config(), fake, FakeStreamingExecutor()).sendMessage(
            listOf(
                ChatMessage(ChatRole.SYSTEM, "你是手机助手"),
                ChatMessage(ChatRole.USER, "打开设置")
            )
        )
        val body = fake.lastCall().body
        assertTrue(body.contains("\"system\":\"你是手机助手\""))
        // Roles inside messages must be user/assistant only.
        assertFalse(body.contains("\"role\":\"system\""))
    }

    @Test
    fun adjacentSameRoleTurnsAreMerged() = runBlocking {
        fake.enqueue(HttpResult(200, success))
        AnthropicMessagesProvider(config(), fake, FakeStreamingExecutor()).sendMessage(
            listOf(
                ChatMessage(ChatRole.USER, "第一段"),
                ChatMessage(ChatRole.USER, "第二段")
            )
        )
        val body = fake.lastCall().body
        assertEquals(1, Regex("\"role\":\"user\"").findAll(body).count())
        assertTrue(body.contains("第一段\\n第二段"))
    }

    @Test
    fun imageBecomesBase64ContentBlock() = runBlocking {
        fake.enqueue(HttpResult(200, success))
        AnthropicMessagesProvider(config(), fake, FakeStreamingExecutor()).sendMultimodalMessage(
            MultimodalRequest(
                listOf(ChatMessage(ChatRole.USER, "看屏幕")),
                listOf(ImageRef(base64Jpeg = "AAAA", mimeType = "image/jpeg"))
            )
        )
        val body = fake.lastCall().body
        assertTrue(body.contains("\"type\":\"image\""))
        assertTrue(body.contains("\"media_type\":\"image/jpeg\""))
        assertTrue(body.contains("\"data\":\"AAAA\""))
        assertTrue(body.contains("\"text\":\"看屏幕\""))
    }

    @Test
    fun actionRequestUsesSmallBudgetAndReturnsActionJson() = runBlocking {
        fake.enqueue(HttpResult(200, "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"action\\\":\\\"wait\\\"}\"}],\"stop_reason\":\"end_turn\"}"))
        val reply = AnthropicMessagesProvider(config(), fake, FakeStreamingExecutor()).requestAction(
            MultimodalRequest(listOf(ChatMessage(ChatRole.USER, "做动作")), emptyList())
        )
        val body = fake.lastCall().body
        assertTrue(body.contains("\"max_tokens\":512"))
        assertTrue(body.contains("\"temperature\":0.0"))
        assertEquals("{\"action\":\"wait\"}", reply.actionJson)
    }

    @Test
    fun endpointDoesNotDuplicateV1() {
        assertEquals(
            "https://proxy.example/v1/messages",
            AnthropicMessagesProvider(config(baseUrl = "https://proxy.example/v1"), fake, FakeStreamingExecutor())
                .endpointUrl()
        )
    }

    @Test
    fun emptyContentIsClassified() = runBlocking {
        fake.enqueue(HttpResult(200, "{\"content\":[],\"stop_reason\":\"max_tokens\"}"))
        expectKind(ProviderErrorKind.EMPTY_RESPONSE)
    }

    @Test
    fun authErrorIsClassified() = runBlocking {
        fake.enqueue(HttpResult(401, "{\"error\":{\"message\":\"invalid x-api-key\"}}"))
        expectKind(ProviderErrorKind.AUTH)
    }

    @Test
    fun missingKeyFailsBeforeNetwork() = runBlocking {
        try {
            AnthropicMessagesProvider(config(key = null), fake, FakeStreamingExecutor())
                .sendMessage(listOf(ChatMessage(ChatRole.USER, "x")))
            fail("expected AUTH")
        } catch (e: ProviderException) {
            assertEquals(ProviderErrorKind.AUTH, e.kind)
        }
        assertTrue(fake.calls.isEmpty())
    }

    @Test
    fun streamParsesContentAndTerminalUsage() = runBlocking {
        val streaming = FakeStreamingExecutor(
            listOf(
                "event: message_start",
                "data: {\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":21,\"output_tokens\":1}}}",
                "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"你\"}}",
                "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"好\"}}",
                "data: {\"type\":\"message_delta\",\"usage\":{\"output_tokens\":9}}",
                "data: {\"type\":\"message_stop\"}"
            )
        )
        val events = AnthropicMessagesProvider(config(), fake, streaming)
            .streamResponseWithUsage(listOf(ChatMessage(ChatRole.USER, "hi")))
            .toList()

        assertEquals(
            listOf("你", "好"),
            events.filterIsInstance<ProviderStreamEvent.Text>().map { it.text }
        )
        val usage = events.filterIsInstance<ProviderStreamEvent.Usage>().single().sample
        assertEquals(21, usage.usage.promptTokens)
        assertEquals(9, usage.usage.completionTokens)
        assertEquals(30, usage.usage.totalTokens)
        val call = streaming.calls.last()
        assertEquals("sk-ant", call.headers["x-api-key"])
        assertTrue(call.body.contains("\"stream\":true"))
    }

    private suspend fun expectKind(expected: ProviderErrorKind) {
        try {
            AnthropicMessagesProvider(config(), fake, FakeStreamingExecutor())
                .sendMessage(listOf(ChatMessage(ChatRole.USER, "x")))
            fail("expected $expected")
        } catch (e: ProviderException) {
            assertEquals(expected, e.kind)
        }
    }
    @Test
    fun actionRequestAddsCacheControlToStableSystemPrefix() = runBlocking {
        fake.enqueue(HttpResult(200, success))
        AnthropicMessagesProvider(config(), fake, FakeStreamingExecutor()).requestAction(
            MultimodalRequest(
                messages = listOf(
                    ChatMessage(ChatRole.SYSTEM, "稳定系统前缀"),
                    ChatMessage(ChatRole.USER, "打开设置")
                )
            )
        )
        val body = fake.lastCall().body
        assertTrue(body.contains("\"cache_control\":{\"type\":\"ephemeral\"}"))
        assertTrue(body.contains("\"system\":[{"))
    }

    @Test
    fun parsesCacheReadAndCacheCreationUsage() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"id":"msg_2","type":"message","role":"assistant",
                   "content":[{"type":"text","text":"好"}],
                   "usage":{"input_tokens":10,"output_tokens":5,
                            "cache_creation_input_tokens":50,"cache_read_input_tokens":100},
                   "stop_reason":"end_turn"}"""
            )
        )
        val reply = AnthropicMessagesProvider(config(), fake, FakeStreamingExecutor())
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "在吗")))

        assertEquals(160, reply.usage.promptTokens)
        assertEquals(5, reply.usage.completionTokens)
        assertEquals(165, reply.usage.totalTokens)
        assertEquals(100, reply.usage.cachedPromptTokens)
        assertEquals(50, reply.usage.cacheCreationPromptTokens)
    }

    @Test
    fun streamParsesCacheReadUsage() = runBlocking {
        val streaming = FakeStreamingExecutor(
            listOf(
                "event: message_start",
                "data: {\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":5,\"output_tokens\":1,\"cache_read_input_tokens\":20,\"cache_creation_input_tokens\":10}}}",
                "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"好\"}}",
                "data: {\"type\":\"message_delta\",\"usage\":{\"output_tokens\":2}}",
                "data: {\"type\":\"message_stop\"}"
            )
        )
        val events = AnthropicMessagesProvider(config(), fake, streaming)
            .streamResponseWithUsage(listOf(ChatMessage(ChatRole.USER, "hi")))
            .toList()
        val usage = events.filterIsInstance<ProviderStreamEvent.Usage>().single().sample

        assertEquals(35, usage.usage.promptTokens)
        assertEquals(2, usage.usage.completionTokens)
        assertEquals(37, usage.usage.totalTokens)
        assertEquals(20, usage.usage.cachedPromptTokens)
        assertEquals(10, usage.usage.cacheCreationPromptTokens)
    }
}
