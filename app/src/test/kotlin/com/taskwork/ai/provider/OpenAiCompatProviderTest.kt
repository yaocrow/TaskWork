package com.taskwork.ai.provider

import com.taskwork.ai.FakeHttpExecutor
import com.taskwork.ai.FakeStreamingExecutor
import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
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

class OpenAiCompatProviderTest {

    private val fake = FakeHttpExecutor()

    private fun config(
        id: Long = 1L,
        baseUrl: String = "https://api.example.com/v1",
        model: String = "test-model",
        key: String? = "secret-key"
    ) = ProviderConfig(
        id = id,
        name = "测试供应商",
        type = ProviderType.CUSTOM,
        baseUrl = baseUrl,
        modelName = model,
        capabilities = ModelCapabilities(supportsVision = true, supportsStructuredOutput = true),
        apiKey = key,
        isDefault = true
    )

    private val successBody = """
        {"choices":[{"index":0,"message":{"role":"assistant","content":"你好"},"finish_reason":"stop"}],
         "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}
    """.trimIndent()

    @Test
    fun parsesSuccessfulReply() = runBlocking {
        fake.enqueue(HttpResult(200, successBody))
        val reply = OpenAiCompatProvider(config(), fake)
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "在吗")))

        assertEquals("你好", reply.text)
        assertEquals(10, reply.usage.promptTokens)
        assertEquals(5, reply.usage.completionTokens)
        assertEquals(15, reply.usage.totalTokens)
        assertEquals("stop", reply.finishReason)
    }

    @Test
    fun parsesReportedCostAndAdapterIdentity() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"choices":[{"index":0,"message":{"role":"assistant","content":"hi"},"finish_reason":"stop"}],
                   "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15,"cost":0.0012}}"""
            )
        )
        val reply = OpenAiCompatProvider(config(), fake)
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "hi")))

        assertEquals(0.0012, reply.usage.costUsd, 0.0000001)
        assertEquals("测试供应商", reply.providerName)
        assertEquals("test-model", reply.modelName)
    }

    @Test
    fun nonNumericCostMetadataDoesNotBreakReply() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"choices":[{"index":0,"message":{"role":"assistant","content":"hi"},"finish_reason":"stop"}],
                   "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15,"cost":{"currency":"USD"}}}"""
            )
        )
        val reply = OpenAiCompatProvider(config(), fake)
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "hi")))

        assertEquals("hi", reply.text)
        assertEquals(0.0, reply.usage.costUsd, 0.0)
    }

    @Test
    fun buildsEndpointAndBearerHeader() = runBlocking {
        fake.enqueue(HttpResult(200, successBody))
        OpenAiCompatProvider(config(), fake)
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "hi")))

        val call = fake.lastCall()
        assertEquals("https://api.example.com/v1/chat/completions", call.url)
        assertEquals("Bearer secret-key", call.bearerToken)
        assertTrue(call.body.contains("\"model\":\"test-model\""))
    }

    @Test
    fun doesNotDuplicateChatPathWhenAlreadyPresent() = runBlocking {
        fake.enqueue(HttpResult(200, successBody))
        val cfg = config(baseUrl = "https://api.example.com/v1/chat/completions")
        OpenAiCompatProvider(cfg, fake).sendMessage(emptyList())
        // Empty messages still produce a call; URL must not gain a second path.
        assertEquals("https://api.example.com/v1/chat/completions", fake.lastCall().url)
    }

    @Test
    fun missingKeyThrowsAuth() = runBlocking {
        val cfg = config(key = null)
        try {
            OpenAiCompatProvider(cfg, fake).sendMessage(listOf())
            fail("expected ProviderException")
        } catch (e: ProviderException) {
            assertEquals(ProviderErrorKind.AUTH, e.kind)
        }
        Unit
    }

    @Test
    fun rateLimitClassified() = runBlocking {
        fake.enqueue(HttpResult(429, """{"error":{"message":"too many"}}"""))
        expectKind(ProviderErrorKind.RATE_LIMIT)
    }

    @Test
    fun authErrorClassified() = runBlocking {
        fake.enqueue(HttpResult(401, """{"error":{"message":"bad key"}}"""))
        expectKind(ProviderErrorKind.AUTH)
    }

    @Test
    fun serverErrorClassified() = runBlocking {
        fake.enqueue(HttpResult(503, """{"error":{"message":"down"}}"""))
        expectKind(ProviderErrorKind.SERVER)
    }

    @Test
    fun networkErrorClassified() = runBlocking {
        fake.enqueue(HttpResult(0, null, networkError = "无法连接"))
        expectKind(ProviderErrorKind.NETWORK)
    }

    @Test
    fun timeoutClassified() = runBlocking {
        fake.enqueue(HttpResult(0, null, timedOut = true, networkError = "超时"))
        expectKind(ProviderErrorKind.TIMEOUT)
    }

    @Test
    fun emptyContentClassified() = runBlocking {
        fake.enqueue(HttpResult(200, """{"choices":[{"index":0,"message":{"content":""},"finish_reason":"length"}]}"""))
        expectKind(ProviderErrorKind.EMPTY_RESPONSE)
    }

    @Test
    fun malformedJsonClassified() = runBlocking {
        fake.enqueue(HttpResult(200, "not-json"))
        expectKind(ProviderErrorKind.PARSE)
    }

    @Test
    fun vendorErrorMessageIsExtracted() = runBlocking {
        fake.enqueue(HttpResult(429, """{"error":{"message":"自定义限流提示"}}"""))
        try {
            OpenAiCompatProvider(config(), fake).sendMessage(listOf())
            fail("expected exception")
        } catch (e: ProviderException) {
            assertTrue(e.message!!.contains("自定义限流提示"))
        }
        Unit
    }

    @Test
    fun requestActionUsesJsonModeAndEchoesActionJson() = runBlocking {
        fake.enqueue(HttpResult(200, """{"choices":[{"index":0,"message":{"content":"{\"action\":\"done\"}"},"finish_reason":"stop"}]}"""))
        val reply = OpenAiCompatProvider(config(), fake).requestAction(
            MultimodalRequest(listOf(ChatMessage(ChatRole.USER, "做动作")), emptyList())
        )
        assertTrue(fake.lastCall().body.contains("\"response_format\":{\"type\":\"json_object\"}"))
        assertEquals("{\"action\":\"done\"}", reply.actionJson)
    }

    @Test
    fun multimodalRequestEmbedsBase64DataUrl() = runBlocking {
        fake.enqueue(HttpResult(200, successBody))
        val image = ImageRef(base64Jpeg = "AAAA", mimeType = "image/jpeg")
        OpenAiCompatProvider(config(), fake).sendMultimodalMessage(
            MultimodalRequest(
                listOf(ChatMessage(ChatRole.USER, "看这张图")),
                listOf(image)
            )
        )
        val body = fake.lastCall().body
        assertTrue(body.contains("data:image/jpeg;base64,AAAA"))
        assertTrue(body.contains("\"type\":\"image_url\""))
        // Image rides on the user turn and precedes the text.
        assertTrue(body.indexOf("image_url") < body.indexOf("看这张图"))
    }

    private suspend fun expectKind(expected: ProviderErrorKind) {
        try {
            OpenAiCompatProvider(config(), fake)
                .sendMessage(listOf(ChatMessage(ChatRole.USER, "x")))
            fail("expected ProviderException $expected")
        } catch (e: ProviderException) {
            assertEquals(expected, e.kind)
        }
    }

    @Test
    fun plainTextTurnUsesStringContent() = runBlocking {
        fake.enqueue(HttpResult(200, successBody))
        OpenAiCompatProvider(config(), fake)
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "在吗")))
        val body = fake.lastCall().body
        // Portable form: "content":"..." rather than an array of parts.
        assertTrue(body.contains("\"content\":\"在吗\""))
    }

    @Test
    fun actionRequestCapsOutputTokensForSpeed() = runBlocking {
        fake.enqueue(HttpResult(200, successBody))
        OpenAiCompatProvider(
            config(baseUrl = "https://cap.example.com/v1", model = "cap-model"), fake
        ).requestAction(MultimodalRequest(listOf(ChatMessage(ChatRole.USER, "做动作")), emptyList()))

        val body = fake.lastCall().body
        assertTrue(body.contains("\"max_tokens\":512"))
        assertTrue(body.contains("\"temperature\":0.0"))
    }

    @Test
    fun truncatedActionRetriesOnceWithoutTokenCap() = runBlocking {
        // Reasoning models can spend the whole cap on hidden reasoning and return nothing.
        fake.enqueue(
            HttpResult(
                200,
                """{"choices":[{"index":0,"message":{"content":""},"finish_reason":"length"}]}"""
            )
        )
        fake.enqueue(
            HttpResult(
                200,
                """{"choices":[{"index":0,"message":{"content":"{\"action\":\"wait\"}"},"finish_reason":"stop"}]}"""
            )
        )
        val reply = OpenAiCompatProvider(
            config(baseUrl = "https://reasoning.example.com/v1", model = "reasoning-model"), fake
        ).requestAction(MultimodalRequest(listOf(ChatMessage(ChatRole.USER, "做动作")), emptyList()))

        assertEquals(2, fake.calls.size)
        assertTrue(fake.calls[0].body.contains("\"max_tokens\":512"))
        assertFalse(fake.calls[1].body.contains("max_tokens"))
        assertEquals("{\"action\":\"wait\"}", reply.actionJson)
    }

    @Test
    fun rejectedOptionalParamsAreNotSentAgain() = runBlocking {
        fake.enqueue(HttpResult(400, """{"error":{"message":"Unsupported parameter: max_tokens"}}"""))
        fake.enqueue(HttpResult(200, successBody))
        fake.enqueue(HttpResult(200, successBody))
        val provider = OpenAiCompatProvider(
            config(baseUrl = "https://strict.example.com/v1", model = "strict-model"), fake
        )
        val request = MultimodalRequest(listOf(ChatMessage(ChatRole.USER, "做动作")), emptyList())

        provider.requestAction(request)
        provider.requestAction(request)

        assertFalse(fake.calls[1].body.contains("max_tokens"))
        assertFalse(fake.calls[2].body.contains("max_tokens"))
    }

    @Test
    fun structuredOutputFlagIsHonoured() = runBlocking {
        fake.enqueue(HttpResult(200, """{"choices":[{"index":0,"message":{"content":"{}"},"finish_reason":"stop"}]}"""))
        val noJsonMode = config().copy(
            capabilities = ModelCapabilities(supportsStructuredOutput = false)
        )
        OpenAiCompatProvider(noJsonMode, fake).requestAction(
            MultimodalRequest(listOf(ChatMessage(ChatRole.USER, "做动作")), emptyList())
        )
        assertFalse(fake.lastCall().body.contains("response_format"))
    }

    @Test
    fun streamingRequestsAndParsesTerminalUsage() = runBlocking {
        val streaming = FakeStreamingExecutor(
            listOf(
                """data: {"choices":[{"index":0,"delta":{"content":"你"}}]}""",
                """data: {"choices":[{"index":0,"delta":{"content":"好"}}]}""",
                """data: {"choices":[],"usage":{"prompt_tokens":12,"completion_tokens":7,"total_tokens":19,"cost":0.0004}}""",
                "data: [DONE]"
            )
        )
        val events = OpenAiCompatProvider(config(), fake, streaming)
            .streamResponseWithUsage(listOf(ChatMessage(ChatRole.USER, "hi")))
            .toList()

        assertEquals(
            "你好",
            events.filterIsInstance<ProviderStreamEvent.Text>().joinToString("") { it.text }
        )
        val usage = events.filterIsInstance<ProviderStreamEvent.Usage>().single().sample
        assertEquals("测试供应商", usage.providerName)
        assertEquals(19, usage.usage.totalTokens)
        assertEquals(0.0004, usage.usage.costUsd, 0.0000001)
        assertTrue(streaming.calls.single().body.contains("\"stream_options\":{\"include_usage\":true}"))
    }

    @Test
    fun streamingRetriesWithoutUsageOptionWhenProxyRejectsIt() = runBlocking {
        val streaming = FakeStreamingExecutor(
            lines = listOf("""data: {"choices":[{"index":0,"delta":{"content":"ok"}}]}"""),
            failureByCall = listOf(
                ProviderException(ProviderErrorKind.BAD_REQUEST, "unsupported stream_options"),
                null
            )
        )
        val events = OpenAiCompatProvider(config(), fake, streaming)
            .streamResponseWithUsage(listOf(ChatMessage(ChatRole.USER, "hi")))
            .toList()

        assertEquals("ok", events.filterIsInstance<ProviderStreamEvent.Text>().joinToString("") { it.text })
        assertEquals(2, streaming.calls.size)
        assertTrue(streaming.calls[0].body.contains("stream_options"))
        assertFalse(streaming.calls[1].body.contains("stream_options"))
    }
    @Test
    fun parsesOpenAiCachedPromptTokens() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"choices":[{"index":0,"message":{"role":"assistant","content":"hi"},"finish_reason":"stop"}],
                   "usage":{"prompt_tokens":100,"completion_tokens":5,"total_tokens":105,
                            "prompt_tokens_details":{"cached_tokens":80}}}"""
            )
        )
        val reply = OpenAiCompatProvider(config(), fake)
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "hi")))

        assertEquals(100, reply.usage.promptTokens)
        assertEquals(80, reply.usage.cachedPromptTokens)
        assertEquals(105, reply.usage.totalTokens)
    }

    @Test
    fun parsesDeepSeekPromptCacheHitTokens() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"choices":[{"index":0,"message":{"role":"assistant","content":"hi"},"finish_reason":"stop"}],
                   "usage":{"prompt_tokens":100,"completion_tokens":5,"total_tokens":105,
                            "prompt_cache_hit_tokens":70,"prompt_cache_miss_tokens":30}}"""
            )
        )
        val reply = OpenAiCompatProvider(config(), fake)
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "hi")))

        assertEquals(70, reply.usage.cachedPromptTokens)
        assertEquals(100, reply.usage.promptTokens)
    }

    @Test
    fun fastModeDisablesQwenThinkingOnlyWhenRequested() = runBlocking {
        val streaming = FakeStreamingExecutor(
            listOf(
                """data: {"choices":[{"index":0,"delta":{"content":"{}"}}]}""",
                "data: [DONE]"
            )
        )
        val request = MultimodalRequest(
            listOf(ChatMessage(ChatRole.USER, "hi")),
            fastMode = true
        )
        OpenAiCompatProvider(config(model = "qwen3.8-flash"), fake, streaming)
            .streamAction(request)
            .toList()

        assertTrue(
            streaming.calls.single().body.contains(
                "\"chat_template_kwargs\":{\"enable_thinking\":false}"
            )
        )
    }

    @Test
    fun fastModeLeavesNonQwenModelUntouched() = runBlocking {
        val streaming = FakeStreamingExecutor(
            listOf(
                """data: {"choices":[{"index":0,"delta":{"content":"{}"}}]}""",
                "data: [DONE]"
            )
        )
        val request = MultimodalRequest(
            listOf(ChatMessage(ChatRole.USER, "hi")),
            fastMode = true
        )
        OpenAiCompatProvider(config(model = "test-model"), fake, streaming)
            .streamAction(request)
            .toList()

        assertFalse(streaming.calls.single().body.contains("chat_template_kwargs"))
    }
}
