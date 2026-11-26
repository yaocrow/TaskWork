package com.taskwork.ai.provider

import com.taskwork.ai.FakeHttpExecutor
import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.network.HttpResult
import com.taskwork.ai.network.ProviderErrorKind
import com.taskwork.ai.network.ProviderException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ModelDiscoveryServiceTest {

    private val fake = FakeHttpExecutor()
    private val service = ModelDiscoveryService(fake)

    private fun config(
        type: ProviderType,
        protocol: ProviderProtocol,
        baseUrl: String,
        key: String? = "k"
    ) = ProviderConfig(
        id = 1,
        name = type.displayName,
        type = type,
        baseUrl = baseUrl,
        modelName = "m",
        capabilities = ModelCapabilities(),
        apiKey = key,
        protocol = protocol
    )

    @Test
    fun openAiCompatibleListsDataIds() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"data":[{"id":"z-model"},{"id":"a-model","owned_by":"vendor"}]}"""
            )
        )
        val models = service.listModels(
            config(ProviderType.OPENAI, ProviderProtocol.OPENAI_CHAT, "https://api.example.com/v1")
        )

        assertEquals(listOf("a-model", "z-model"), models.map { it.id })
        assertEquals("https://api.example.com/v1/models", fake.lastGet().url)
        assertEquals("Bearer k", fake.lastGet().headers["Authorization"])
    }

    @Test
    fun anthropicUsesNativeModelsEndpoint() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"data":[{"id":"claude-sonnet-4-5","display_name":"Claude Sonnet 4.5"}],"has_more":false}"""
            )
        )
        val models = service.listModels(
            config(ProviderType.ANTHROPIC, ProviderProtocol.ANTHROPIC_MESSAGES, "https://api.anthropic.com")
        )

        assertEquals("claude-sonnet-4-5", models.single().id)
        assertEquals("Claude Sonnet 4.5", models.single().displayName)
        assertEquals("https://api.anthropic.com/v1/models?limit=1000", fake.lastGet().url)
        assertEquals("k", fake.lastGet().headers["x-api-key"])
        assertEquals("2023-06-01", fake.lastGet().headers["anthropic-version"])
    }

    @Test
    fun geminiStripsPrefixAndFiltersUnsupportedModels() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"models":[
                    {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
                    {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]}
                ]}"""
            )
        )
        val models = service.listModels(
            config(
                ProviderType.GEMINI,
                ProviderProtocol.GEMINI_NATIVE,
                "https://generativelanguage.googleapis.com/v1beta"
            )
        )

        assertEquals(listOf("gemini-2.5-flash"), models.map { it.id })
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000",
            fake.lastGet().url
        )
        assertEquals("k", fake.lastGet().headers["x-goog-api-key"])
    }

    @Test
    fun ollamaReadsTagsWithoutAuth() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"models":[{"name":"llama3.2-vision:latest","model":"llama3.2-vision:latest"}]}"""
            )
        )
        val models = service.listModels(
            config(
                ProviderType.OLLAMA,
                ProviderProtocol.OLLAMA_CHAT,
                "http://127.0.0.1:11434",
                key = null
            )
        )

        assertEquals("llama3.2-vision:latest", models.single().id)
        assertEquals("http://127.0.0.1:11434/api/tags", fake.lastGet().url)
        assertTrue(fake.lastGet().headers.isEmpty())
    }

    @Test
    fun cloudProviderWithoutKeyFailsEarly() = runBlocking {
        try {
            service.listModels(
                config(ProviderType.OPENAI, ProviderProtocol.OPENAI_CHAT, "https://api.example.com/v1", key = null)
            )
            fail("expected AUTH")
        } catch (e: ProviderException) {
            assertEquals(ProviderErrorKind.AUTH, e.kind)
        }
        assertTrue(fake.getCalls.isEmpty())
    }

    @Test
    fun deduplicatesAndSortsModels() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"data":[{"id":"b"},{"id":"a"},{"id":"b","owned_by":"x"}]}"""
            )
        )
        val models = service.listModels(
            config(ProviderType.OPENAI, ProviderProtocol.OPENAI_CHAT, "https://api.example.com/v1")
        )
        assertEquals(listOf("a", "b"), models.map { it.id })
    }
    @Test
    fun toleratesFullChatCompletionsEndpoint() = runBlocking {
        fake.enqueue(HttpResult(200, """{"data":[{"id":"m"}]}"""))
        service.listModels(
            config(
                ProviderType.OPENAI,
                ProviderProtocol.OPENAI_CHAT,
                "https://api.example.com/v1/chat/completions"
            )
        )
        assertEquals("https://api.example.com/v1/models", fake.lastGet().url)
    }

    @Test
    fun toleratesFullGeminiGenerateContentEndpoint() = runBlocking {
        fake.enqueue(HttpResult(200, """{"models":[{"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]}]}"""))
        service.listModels(
            config(
                ProviderType.GEMINI,
                ProviderProtocol.GEMINI_NATIVE,
                "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
            )
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000",
            fake.lastGet().url
        )
    }
}
