package com.taskwork.agent

import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.provider.AIProvider
import com.taskwork.ai.provider.ChatMessage
import com.taskwork.ai.provider.MultimodalRequest
import com.taskwork.ai.provider.ProviderReply
import com.taskwork.ai.provider.TokenUsage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class VerifierProvider(private val response: String) : AIProvider {
    val messages = mutableListOf<ChatMessage>()
    override val config = ProviderConfig(
        id = 1, name = "verifier", type = ProviderType.CUSTOM,
        baseUrl = "local", modelName = "model", capabilities = ModelCapabilities()
    )
    override suspend fun sendMessage(messages: List<ChatMessage>): ProviderReply {
        this.messages += messages
        return ProviderReply(
            text = response,
            usage = TokenUsage(promptTokens = 10, completionTokens = 2, totalTokens = 12),
            providerName = "verifier",
            modelName = "model"
        )
    }
    override suspend fun sendMultimodalMessage(request: MultimodalRequest) = sendMessage(request.messages)
    override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flowOf()
    override suspend fun requestAction(request: MultimodalRequest) = error("verifier must not request actions")
    override suspend fun testConnection() = error("unused")
    override fun getModelCapabilities() = config.capabilities
}

class ModelCompletionVerifierTest {

    @Test
    fun passVerdictUsesActionlessPromptAndRecordsUsage() = runBlocking {
        val provider = VerifierProvider("""{"approved":true,"feedback":"当前页面与目标一致"}""")
        val result = ModelCompletionVerifier(provider).verify(
            task = "打开设置",
            claimedMessage = "已打开",
            observation = testObservation(emptyList()),
            priorPageEvidence = listOf("第 2 步 页面快照：前台=com.android.settings；屏幕文字=设置"),
            recentHistory = listOf("open_app → ok")
        )

        assertTrue(result.approved)
        assertEquals(12, result.usage?.usage?.totalTokens)
        assertTrue(provider.messages.first().content.contains("CompletionVerifier"))
        assertFalse(provider.messages.first().content.contains("可用动作"))
        assertTrue(provider.messages.last().content.contains("打开设置"))
        assertTrue(provider.messages.last().content.contains("此前步骤实际观察到的页面证据"))
    }

    @Test
    fun retryVerdictRequiresConcreteFeedback() = runBlocking {
        val provider = VerifierProvider("""{"verdict":"RETRY","feedback":"仍停留在旧页面"}""")
        val result = ModelCompletionVerifier(provider).verify(
            "task", "done", testObservation(emptyList()), emptyList(), emptyList()
        )

        assertFalse(result.approved)
        assertEquals("仍停留在旧页面", result.feedback)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectionWithoutReasonIsNotAccepted() = runBlocking {
        val provider = VerifierProvider("""{"approved":false}""")
        ModelCompletionVerifier(provider).verify("task", "done", testObservation(emptyList()), emptyList(), emptyList())
        Unit
    }
}
