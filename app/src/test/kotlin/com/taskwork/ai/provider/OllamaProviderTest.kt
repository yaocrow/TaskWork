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

class OllamaProviderTest {

    private val fake = FakeHttpExecutor()

    private fun config() = ProviderConfig(
        id = 3,
        name = "Ollama",
        type = ProviderType.OLLAMA,
        baseUrl = "http://127.0.0.1:11434",
        modelName = "llama3.2-vision",
        capabilities = ModelCapabilities(
            supportsVision = true,
            supportsStructuredOutput = true,
            supportsStreaming = true
        ),
        apiKey = null,
        protocol = ProviderProtocol.OLLAMA_CHAT
    )

    @Test
    fun parsesSuccessWithoutApiKey() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"message":{"role":"assistant","content":"你好"},"done":true,
                   "prompt_eval_count":7,"eval_count":3}"""
            )
        )
        val reply = OllamaProvider(config(), fake, FakeStreamingExecutor())
            .sendMessage(listOf(ChatMessage(ChatRole.USER, "hi")))

        assertEquals("你好", reply.text)
        assertEquals(7, reply.usage.promptTokens)
        assertEquals(3, reply.usage.completionTokens)
        assertEquals(10, reply.usage.totalTokens)

        val call = fake.lastCall()
        assertEquals("http://127.0.0.1:11434/api/chat", call.url)
        assertFalse(call.headers.containsKey("Authorization"))
        assertTrue(call.body.contains("\"stream\":false"))
    }

    @Test
    fun imagesRideOnTheUserMessage() = runBlocking {
        fake.enqueue(HttpResult(200, """{"message":{"role":"assistant","content":"ok"},"done":true}"""))
        OllamaProvider(config(), fake, FakeStreamingExecutor()).sendMultimodalMessage(
            MultimodalRequest(
                listOf(ChatMessage(ChatRole.USER, "看屏幕")),
                listOf(ImageRef(base64Jpeg = "CCCC", mimeType = "image/jpeg"))
            )
        )
        val body = fake.lastCall().body
        assertTrue(body.contains("\"images\":[\"CCCC\"]"))
        assertTrue(body.contains("\"content\":\"看屏幕\""))
    }

    @Test
    fun actionUsesJsonFormatAndPredictionCap() = runBlocking {
        fake.enqueue(HttpResult(200, """{"message":{"role":"assistant","content":"{}"},"done":true}"""))
        OllamaProvider(config(), fake, FakeStreamingExecutor()).requestAction(
            MultimodalRequest(listOf(ChatMessage(ChatRole.USER, "动作")), emptyList())
        )
        val body = fake.lastCall().body
        assertTrue(body.contains("\"format\":\"json\""))
        assertTrue(body.contains("\"num_predict\":512"))
        assertTrue(body.contains("\"temperature\":0.0"))
    }

    @Test
    fun errorStringIsClassified() = runBlocking {
        fake.enqueue(HttpResult(200, """{"error":"model 'missing' not found"}"""))
        try {
            OllamaProvider(config(), fake, FakeStreamingExecutor())
                .sendMessage(listOf(ChatMessage(ChatRole.USER, "x")))
            fail("expected BAD_REQUEST")
        } catch (e: ProviderException) {
            assertEquals(ProviderErrorKind.BAD_REQUEST, e.kind)
            assertTrue(e.message.orEmpty().contains("missing"))
        }
    }

    @Test
    fun streamingParsesNdjsonAndTerminalUsage() = runBlocking {
        val streaming = FakeStreamingExecutor(
            listOf(
                "{\"message\":{\"role\":\"assistant\",\"content\":\"你\"},\"done\":false}",
                "{\"message\":{\"role\":\"assistant\",\"content\":\"好\"},\"done\":false}",
                "{\"message\":{\"role\":\"assistant\",\"content\":\"\"},\"done\":true," +
                    "\"prompt_eval_count\":6,\"eval_count\":4}"
            )
        )
        val events = OllamaProvider(config(), fake, streaming)
            .streamResponseWithUsage(listOf(ChatMessage(ChatRole.USER, "hi")))
            .toList()

        assertEquals(
            listOf("你", "好"),
            events.filterIsInstance<ProviderStreamEvent.Text>().map { it.text }
        )
        val usage = events.filterIsInstance<ProviderStreamEvent.Usage>().single().sample
        assertEquals(6, usage.usage.promptTokens)
        assertEquals(4, usage.usage.completionTokens)
        assertEquals(10, usage.usage.totalTokens)
        assertEquals("http://127.0.0.1:11434/api/chat", streaming.calls.last().url)
        assertTrue(streaming.calls.last().body.contains("\"stream\":true"))
    }
}
