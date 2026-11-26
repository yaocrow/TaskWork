package com.taskwork.ui.home

import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskRetryPreflightTest {

    @Test
    fun allConditionsReadyAllowsRetry() {
        val preflight = evaluate(provider = provider(key = "sk-test"))
        assertTrue(preflight.canRetry)
        assertEquals("可以重试", preflight.summary)
        assertEquals(null, preflight.blockingReason)
    }

    @Test
    fun disabledAccessibilityBlocksWithServiceHint() {
        val preflight = evaluate(accessibilityEnabled = false, accessibilityConnected = false)
        assertFalse(preflight.canRetry)
        assertEquals(1, preflight.blockingCount)
        assertTrue(preflight.blockingReason.orEmpty().contains("未开启"))
    }

    @Test
    fun enabledButDisconnectedAccessibilityBlocksWithConnectionHint() {
        val preflight = evaluate(accessibilityEnabled = true, accessibilityConnected = false)
        assertFalse(preflight.canRetry)
        assertTrue(preflight.blockingReason.orEmpty().contains("未连接"))
    }

    @Test
    fun missingProviderBlocksBothModelAndKeyRows() {
        val preflight = evaluate(provider = null)
        assertFalse(preflight.canRetry)
        assertEquals(2, preflight.blockingCount)
        assertEquals("还差 2 项", preflight.summary)
        assertNotNull(preflight.blockingReason)
    }

    @Test
    fun missingKeyBlocksWhenProviderRequiresOne() {
        val preflight = evaluate(provider = provider(key = null))
        assertFalse(preflight.canRetry)
        assertTrue(preflight.blockingReason.orEmpty().contains("API Key"))
    }

    @Test
    fun runningAgentBlocksRetry() {
        val preflight = evaluate(agentRunning = true)
        assertFalse(preflight.canRetry)
        assertTrue(preflight.blockingReason.orEmpty().contains("已有手机任务"))
    }

    @Test
    fun missingTaskTextBlocksRetry() {
        val preflight = evaluate(hasTaskText = false)
        assertFalse(preflight.canRetry)
        assertTrue(preflight.blockingReason.orEmpty().contains("没有可重跑的指令"))
    }

    private fun evaluate(
        hasTaskText: Boolean = true,
        accessibilityEnabled: Boolean = true,
        accessibilityConnected: Boolean = true,
        provider: ProviderConfig? = provider(key = "sk-test"),
        agentRunning: Boolean = false
    ) = TaskRetryPreflightEvaluator.evaluate(
        hasTaskText = hasTaskText,
        accessibilityEnabled = accessibilityEnabled,
        accessibilityConnected = accessibilityConnected,
        provider = provider,
        agentRunning = agentRunning
    )

    private fun provider(key: String?) = ProviderConfig(
        id = 1L,
        name = "Test",
        type = ProviderType.OPENAI,
        baseUrl = "https://example.com",
        modelName = "test-model",
        capabilities = ModelCapabilities(),
        apiKey = key,
        protocol = ProviderProtocol.OPENAI_CHAT
    )
}
