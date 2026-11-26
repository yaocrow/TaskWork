package com.taskwork.ai.provider

import com.taskwork.ai.FakeHttpExecutor
import com.taskwork.ai.FakeStreamingExecutor
import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.network.HttpResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCallingWireTest {

    private val fake = FakeHttpExecutor()
    private val tools = listOf(
        ToolDefinition(
            name = "tap",
            description = "点击元素",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("element_id", buildJsonObject { put("type", "integer") })
                })
                put("required", kotlinx.serialization.json.buildJsonArray {
                    add(kotlinx.serialization.json.JsonPrimitive("element_id"))
                })
            }
        )
    )

    private fun config(type: ProviderType, protocol: ProviderProtocol) = ProviderConfig(
        id = 1,
        name = type.displayName,
        type = type,
        baseUrl = "https://example.test/v1",
        modelName = "test-model",
        capabilities = ModelCapabilities(
            supportsVision = true,
            supportsToolCalling = true,
            supportsStructuredOutput = true
        ),
        apiKey = "key",
        protocol = protocol
    )

    private val request = MultimodalRequest(
        messages = listOf(
            ChatMessage(ChatRole.SYSTEM, "系统规则"),
            ChatMessage(ChatRole.USER, "点一下")
        ),
        tools = tools
    )

    @Test
    fun openAiSendsToolsAndParsesToolCalls() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"choices":[{"index":0,"message":{"role":"assistant","content":null,"tool_calls":[{"id":"call_1","type":"function","function":{"name":"tap","arguments":"{\"element_id\":1}"}}]},"finish_reason":"tool_calls"}]}"""
            )
        )
        val reply = OpenAiCompatProvider(config(ProviderType.OPENAI, ProviderProtocol.OPENAI_CHAT), fake)
            .requestAction(request)

        val body = fake.lastCall().body
        assertTrue(body.contains("\"tools\":["))
        assertTrue(body.contains("\"tool_choice\":\"auto\""))
        assertFalse(body.contains("\"response_format\""))
        assertEquals(1, reply.toolCalls.size)
        assertEquals("call_1", reply.toolCalls[0].id)
        assertEquals("tap", reply.toolCalls[0].name)
        assertEquals("{\"element_id\":1}", reply.toolCalls[0].argumentsJson)
        assertEquals(null, reply.actionJson)
    }

    @Test
    fun openAiReplaysAssistantToolCallsAndToolResults() {
        val provider = OpenAiCompatProvider(
            config(ProviderType.OPENAI, ProviderProtocol.OPENAI_CHAT), fake
        )
        val wire = provider.toWireMessages(
            listOf(
                ChatMessage(
                    role = ChatRole.ASSISTANT,
                    content = "",
                    toolCalls = listOf(ToolCall("call_1", "tap", """{"element_id":1}"""))
                ),
                ChatMessage(
                    role = ChatRole.TOOL,
                    content = "ok",
                    toolCallId = "call_1",
                    toolName = "tap"
                )
            ),
            emptyList()
        )
        assertTrue(wire[0].toolCalls?.isNotEmpty() == true)
        assertEquals("call_1", wire[1].toolCallId)
        assertEquals("tool", wire[1].role)
    }

    @Test
    fun anthropicSendsToolsWithCacheBreakpointAndParsesToolUse() = runBlocking {
        val body = """{"content":[{"type":"tool_use","id":"toolu_1","name":"tap","input":{"element_id":1}}],"stop_reason":"tool_use"}"""
        fake.enqueue(HttpResult(200, body))
        val reply = AnthropicMessagesProvider(
            config(ProviderType.ANTHROPIC, ProviderProtocol.ANTHROPIC_MESSAGES),
            fake,
            FakeStreamingExecutor()
        ).requestAction(request)

        val sent = fake.lastCall().body
        assertTrue(sent.contains("\"tools\":["))
        assertTrue(sent.contains("\"input_schema\""))
        assertTrue(sent.contains("\"cache_control\":{\"type\":\"ephemeral\"}"))
        assertTrue(sent.contains("\"system\":["))
        assertEquals(1, reply.toolCalls.size)
        assertEquals("tap", reply.toolCalls[0].name)
        assertEquals("{\"element_id\":1}", reply.toolCalls[0].argumentsJson)
    }

    @Test
    fun geminiSendsFunctionDeclarationsAndParsesFunctionCall() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"candidates":[{"content":{"role":"model","parts":[{"functionCall":{"name":"tap","args":{"element_id":1}}}]},"finishReason":"STOP"}]}"""
            )
        )
        val reply = GeminiNativeProvider(
            config(ProviderType.GEMINI, ProviderProtocol.GEMINI_NATIVE),
            fake,
            FakeStreamingExecutor()
        ).requestAction(request)

        val sent = fake.lastCall().body
        assertTrue(sent.contains("\"functionDeclarations\""))
        assertFalse(sent.contains("\"responseMimeType\":\"application/json\""))
        assertEquals(1, reply.toolCalls.size)
        assertEquals("tap", reply.toolCalls[0].name)
        assertTrue(reply.toolCalls[0].id.startsWith("gemini_"))
    }

    @Test
    fun ollamaSendsToolsAndParsesToolCalls() = runBlocking {
        fake.enqueue(
            HttpResult(
                200,
                """{"message":{"role":"assistant","content":"","tool_calls":[{"function":{"name":"tap","arguments":{"element_id":1}}}]},"done":true}"""
            )
        )
        val reply = OllamaProvider(
            config(ProviderType.OLLAMA, ProviderProtocol.OLLAMA_CHAT),
            fake,
            FakeStreamingExecutor()
        ).requestAction(request)

        val sent = fake.lastCall().body
        assertTrue(sent.contains("\"tools\":["))
        assertFalse(sent.contains("\"format\":\"json\""))
        assertEquals(1, reply.toolCalls.size)
        assertEquals("tap", reply.toolCalls[0].name)
        assertTrue(reply.toolCalls[0].id.startsWith("ollama_"))
    }
}