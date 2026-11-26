package com.taskwork.agent

import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.provider.AIProvider
import com.taskwork.ai.provider.ChatMessage
import com.taskwork.ai.provider.ConnectionResult
import com.taskwork.ai.provider.ImageRef
import com.taskwork.ai.provider.MultimodalRequest
import com.taskwork.ai.provider.ProviderReply
import com.taskwork.ai.provider.ToolCall
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderProbeTest {

    private fun config(
        tools: Boolean = true,
        vision: Boolean = false,
        model: String = "probe-model"
    ) = ProviderConfig(
        name = "Probe",
        type = ProviderType.OPENAI,
        baseUrl = "https://example.test/v1",
        modelName = model,
        capabilities = ModelCapabilities(
            supportsVision = vision,
            supportsToolCalling = tools
        ),
        apiKey = "test-key"
    )

    private class FakeProvider(
        override val config: ProviderConfig,
        var connection: ConnectionResult = ConnectionResult(
            connected = true,
            message = "连接成功：ok",
            latencyMs = 25
        ),
        var toolCalls: List<ToolCall> = emptyList(),
        var connectionDelayMs: Long = 0,
        var multimodalText: String = "pong"
    ) : AIProvider {
        var actionCalls = 0
            private set
        var lastRequest: MultimodalRequest? = null
            private set
        var multimodalCalls = 0
            private set
        var lastMultimodalRequest: MultimodalRequest? = null
            private set

        override suspend fun sendMessage(messages: List<ChatMessage>) =
            ProviderReply(text = "pong")

        override suspend fun sendMultimodalMessage(request: MultimodalRequest): ProviderReply {
            multimodalCalls++
            lastMultimodalRequest = request
            return ProviderReply(text = multimodalText)
        }

        override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flowOf("pong")

        override suspend fun requestAction(request: MultimodalRequest): ProviderReply {
            actionCalls++
            lastRequest = request
            return ProviderReply(text = "", toolCalls = toolCalls)
        }

        override suspend fun testConnection(): ConnectionResult {
            if (connectionDelayMs > 0) delay(connectionDelayMs)
            return connection
        }

        override fun getModelCapabilities() = config.capabilities
    }

    @Test
    fun plainConnectivitySkipsTheToolProbe() = runBlocking {
        val provider = FakeProvider(config())
        val report = ProviderProbe.run(provider, includeToolProbe = false)

        assertTrue(report.connected)
        assertEquals(25L, report.latencyMs)
        assertEquals("连接成功：ok", report.message)
        assertNull(report.toolProtocol)
        assertNull(report.vision)
        assertEquals(0, provider.actionCalls)
    }

    @Test
    fun nativeToolProbeReportsARealToolCall() = runBlocking {
        val provider = FakeProvider(
            config(),
            toolCalls = listOf(ToolCall("call-1", "report_status", "{}"))
        )
        val report = ProviderProbe.run(provider, includeToolProbe = true)

        assertTrue(report.connected)
        val tool = report.toolProtocol
        assertTrue(tool?.ok == true)
        assertEquals("原生工具调用成功", tool?.message)
        assertEquals(1, provider.actionCalls)
        assertEquals("report_status", provider.lastRequest?.tools?.firstOrNull()?.name)
    }

    @Test
    fun proseReplyIsReportedAsAToolProtocolMiss() = runBlocking {
        val provider = FakeProvider(config(), toolCalls = emptyList())
        val report = ProviderProbe.run(provider, includeToolProbe = true)

        assertTrue(report.connected)
        assertFalse(report.toolProtocol?.ok == true)
        assertTrue(report.toolProtocol?.message?.contains("没有返回工具调用") == true)
    }

    @Test
    fun connectionFailureSkipsTheToolProbe() = runBlocking {
        val provider = FakeProvider(
            config(),
            connection = ConnectionResult(connected = false, message = "401 Unauthorized")
        )
        val report = ProviderProbe.run(provider, includeToolProbe = true)

        assertFalse(report.connected)
        assertEquals("401 Unauthorized", report.message)
        assertNull(report.toolProtocol)
        assertEquals(0, provider.actionCalls)
    }

    @Test
    fun timeoutIsReportedAsFailure() = runBlocking {
        val provider = FakeProvider(config(), connectionDelayMs = 5_000)
        val report = ProviderProbe.run(
            provider,
            includeToolProbe = false,
            timeoutMs = 50
        )

        assertFalse(report.connected)
        assertTrue(report.message.contains("超时"))
    }

    @Test
    fun visionProbeReadsKnownCharacters() = runBlocking {
        val provider = FakeProvider(config(vision = true, model = "vision-model"), multimodalText = "TW7K")
        val report = ProviderProbe.run(
            provider = provider,
            includeToolProbe = false,
            includeVisionProbe = true,
            visionImage = ImageRef(base64Jpeg = "ZmFrZQ==", widthPx = 320, heightPx = 120)
        )

        assertTrue(report.connected)
        assertTrue(report.vision?.supported == true)
        assertTrue(report.vision?.message?.contains("视觉实测通过") == true)
        assertEquals(1, provider.multimodalCalls)
        assertEquals(1, provider.lastMultimodalRequest?.images?.size)
    }

    @Test
    fun visionProbeRejectsAProseOnlyReplyAndMarksTheModelBlind() = runBlocking {
        val provider = FakeProvider(
            config(vision = true, model = "blind-model"),
            multimodalText = "I cannot see images."
        )
        val report = ProviderProbe.run(
            provider = provider,
            includeToolProbe = false,
            includeVisionProbe = true,
            visionImage = ImageRef(base64Jpeg = "ZmFrZQ==")
        )

        assertTrue(report.vision?.supported == false)
        assertTrue(report.vision?.message?.contains("视觉实测未通过") == true)
        assertTrue(VisionCapabilityCache.isConfirmedUnsupported(provider.config))
    }

    @Test
    fun visionProbeSkipsWhenModelDoesNotDeclareVision() = runBlocking {
        val provider = FakeProvider(config(vision = false, model = "text-model"))
        val report = ProviderProbe.run(
            provider = provider,
            includeToolProbe = false,
            includeVisionProbe = true,
            visionImage = ImageRef(base64Jpeg = "ZmFrZQ==")
        )

        assertFalse(report.vision?.supported == true)
        assertTrue(report.vision?.message?.contains("未声明视觉能力") == true)
        assertEquals(0, provider.multimodalCalls)
    }
}