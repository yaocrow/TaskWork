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

class GeminiNativeProviderTest {

    private val fake = FakeHttpExecutor()

    private fun config(
        baseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
        key: String? = "goog-key"
    ) = ProviderConfig(
        id = 2,
        name = "Gemini",
        type = ProviderType.GEMINI,
        baseUrl = baseUrl,
        modelName = "gemini-2.5-flash",
        capabilities = ModelCapabilities(
            supportsVision = true,
            supportsStructuredOutput = true,
            supportsStreaming = true
        ),
        apiKey = key,
        protocol = ProviderProtocol.GEMINI_NATIVE
    )

    private val success = """
        {"candidates":[{"content":{"role":"model","parts":[{"text":"你好"}]},"finishReason":"STOP"}],
         "usageMetadata":{"promptTokenCount":8,"candidatesTokenCount":4,"totalTokenCount":12}}
    """.trimIndent()

    @Test
    fun parsesSuccessAndUsesNativeEndpoint() = runBlocking {
        fake.enqueue(HttpResult(200, success))
        val reply = GeminiNativeProvider(config(), fake, FakeStreamingExecutor())
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "hi")))

        assertEquals("你好", reply.text)
        assertEquals(8, reply.usage.promptTokens)
        assertEquals(4, reply.usage.completionTokens)
        assertEquals(12, reply.usage.totalTokens)

        val call = fake.lastCall()
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            call.url
        )
        assertEquals("goog-key", call.headers["x-goog-api-key"])
        assertTrue(call.body.contains("\"contents\""))
    }

    @Test
    fun systemInstructionAndModelRoleAreMapped() = runBlocking {
        fake.enqueue(HttpResult(200, success))
        GeminiNativeProvider(config(), fake, FakeStreamingExecutor()).sendMessage(
            listOf(
                ChatMessage(ChatRole.SYSTEM, "你是手机助手"),
                ChatMessage(ChatRole.USER, "第一步"),
                ChatMessage(ChatRole.ASSISTANT, "好的"),
                ChatMessage(ChatRole.USER, "第二步")
            )
        )
        val body = fake.lastCall().body
        assertTrue(body.contains("\"systemInstruction\""))
        assertTrue(body.contains("\"role\":\"model\""))
        assertFalse(body.contains("\"role\":\"assistant\""))
        assertFalse(body.contains("\"role\":\"system\""))
    }

    @Test
    fun imageBecomesInlineDataPart() = runBlocking {
        fake.enqueue(HttpResult(200, success))
        GeminiNativeProvider(config(), fake, FakeStreamingExecutor()).sendMultimodalMessage(
            MultimodalRequest(
                listOf(ChatMessage(ChatRole.USER, "看屏幕")),
                listOf(ImageRef(base64Jpeg = "BBBB", mimeType = "image/jpeg"))
            )
        )
        val body = fake.lastCall().body
        assertTrue(body.contains("\"inlineData\""))
        assertTrue(body.contains("\"mimeType\":\"image/jpeg\""))
        assertTrue(body.contains("\"data\":\"BBBB\""))
    }

    @Test
    fun actionRequestsJsonMimeAndSmallBudget() = runBlocking {
        fake.enqueue(HttpResult(200, "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"{}\"}]},\"finishReason\":\"STOP\"}]}"))
        GeminiNativeProvider(config(), fake, FakeStreamingExecutor()).requestAction(
            MultimodalRequest(listOf(ChatMessage(ChatRole.USER, "动作")), emptyList())
        )
        val body = fake.lastCall().body
        assertTrue(body.contains("\"responseMimeType\":\"application/json\""))
        assertTrue(body.contains("\"maxOutputTokens\":512"))
        assertTrue(body.contains("\"temperature\":0.0"))
    }

    @Test
    fun blockedPromptIsClassified() = runBlocking {
        fake.enqueue(HttpResult(200, "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"},\"candidates\":[]}"))
        try {
            GeminiNativeProvider(config(), fake, FakeStreamingExecutor())
                .sendMessage(listOf(ChatMessage(ChatRole.USER, "x")))
            fail("expected BAD_REQUEST")
        } catch (e: ProviderException) {
            assertEquals(ProviderErrorKind.BAD_REQUEST, e.kind)
            assertTrue(e.message.orEmpty().contains("SAFETY"))
        }
    }

    @Test
    fun streamingEmitsCandidateTextAndTerminalUsage() = runBlocking {
        val streaming = FakeStreamingExecutor(
            listOf(
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"你\"}]}}]}",
                "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"好\"}]},\"finishReason\":\"STOP\"}]," +
                    "\"usageMetadata\":{\"promptTokenCount\":8,\"candidatesTokenCount\":3,\"totalTokenCount\":11}}"
            )
        )
        val events = GeminiNativeProvider(config(), fake, streaming)
            .streamResponseWithUsage(listOf(ChatMessage(ChatRole.USER, "hi")))
            .toList()

        assertEquals(
            listOf("你", "好"),
            events.filterIsInstance<ProviderStreamEvent.Text>().map { it.text }
        )
        val usage = events.filterIsInstance<ProviderStreamEvent.Usage>().single().sample
        assertEquals(8, usage.usage.promptTokens)
        assertEquals(3, usage.usage.completionTokens)
        assertEquals(11, usage.usage.totalTokens)
        assertTrue(streaming.calls.last().url.endsWith(":streamGenerateContent?alt=sse"))
        assertEquals("goog-key", streaming.calls.last().headers["x-goog-api-key"])
    }

    @Test
    fun missingKeyFailsBeforeNetwork() = runBlocking {
        try {
            GeminiNativeProvider(config(key = null), fake, FakeStreamingExecutor())
                .sendMessage(listOf(ChatMessage(ChatRole.USER, "x")))
            fail("expected AUTH")
        } catch (e: ProviderException) {
            assertEquals(ProviderErrorKind.AUTH, e.kind)
        }
        assertTrue(fake.calls.isEmpty())
    }
}
