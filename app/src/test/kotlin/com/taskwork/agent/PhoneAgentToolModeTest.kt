package com.taskwork.agent

import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.network.ProviderErrorKind
import com.taskwork.ai.network.ProviderException
import com.taskwork.ai.provider.AIProvider
import com.taskwork.ai.provider.ChatMessage
import com.taskwork.ai.provider.ConnectionResult
import com.taskwork.ai.provider.MultimodalRequest
import com.taskwork.ai.provider.ProviderReply
import com.taskwork.ai.provider.ToolCall
import com.taskwork.phone.actuator.ActionMethod
import com.taskwork.phone.actuator.ActionResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class ToolScriptProvider(
    private val replies: ArrayDeque<ProviderReply>,
    private val toolCalling: Boolean,
    private val firstError: ProviderException? = null
) : AIProvider {
    val requests = mutableListOf<MultimodalRequest>()

    override val config = ProviderConfig(
        id = 1,
        name = "tool-test",
        type = ProviderType.CUSTOM,
        baseUrl = "https://example.test/v1",
        modelName = "m",
        capabilities = ModelCapabilities(
            supportsToolCalling = toolCalling,
            supportsVision = false
        ),
        apiKey = "k"
    )

    override suspend fun sendMessage(messages: List<ChatMessage>) = error("unused")
    override suspend fun sendMultimodalMessage(request: MultimodalRequest) = error("unused")
    override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flowOf()
    override suspend fun requestAction(request: MultimodalRequest): ProviderReply {
        requests += request
        if (requests.size == 1 && firstError != null) throw firstError
        return replies.removeFirst()
    }

    override suspend fun testConnection() = error("unused")
    override fun getModelCapabilities() = config.capabilities
}

private class ToolEnvironment(
    private val observation: AgentObservation,
    private val results: ArrayDeque<ActionResult> = ArrayDeque()
) : AgentEnvironment {
    val executed = mutableListOf<AgentAction>()
    var observeCount = 0
    val screenshotRequests = mutableListOf<Boolean>()
    var beginCount = 0

    override suspend fun beginTask(label: String) { beginCount++ }
    override suspend fun observe(includeScreenshot: Boolean, forceOcr: Boolean): AgentObservation {
        observeCount++
        screenshotRequests += includeScreenshot
        return observation
    }

    override suspend fun execute(action: AgentAction): ActionResult {
        executed += action
        return if (results.isEmpty()) {
            ActionResult(true, ActionMethod.NODE_ACTION, "ok", 0, "com.demo", needsRefresh = true)
        } else {
            results.removeFirst()
        }
    }

    override suspend fun acquireApiRequest(): String? = null
}

private fun toolReply(vararg calls: ToolCall) =
    ProviderReply(text = "", toolCalls = calls.toList())

private fun jsonReply(json: String) = ProviderReply(text = json, actionJson = json)

class PhoneAgentToolModeTest {

    @Before
    fun resetToolProtocolCache() {
        ToolProtocolCache.clear()
    }

    private val obs = testObservation(
        listOf(com.taskwork.phone.testNode(elementId = 1, text = "按钮", clickable = true))
    )

    @Test
    fun autoModeUsesNativeToolsAndExecutesThem() = runBlocking {
        val provider = ToolScriptProvider(
            ArrayDeque(
                listOf(
                    toolReply(ToolCall("c1", "tap", """{"element_id":1}""")),
                    toolReply(ToolCall("c2", "finish", """{"message":"完成了"}"""))
                )
            ),
            toolCalling = true
        )
        val env = ToolEnvironment(obs)
        val events = PhoneAgent(env, provider).run("点一下").toList()

        assertTrue(provider.requests.all { it.tools.isNotEmpty() })
        assertEquals(1, env.executed.size)
        assertTrue(env.executed[0] is AgentAction.Click)
        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(StopReason.COMPLETED, ended.result.reason)
        assertEquals("完成了", ended.result.message)
    }

    @Test
    fun autoModeFallsBackToJsonWhenCapabilityIsFalse() = runBlocking {
        val provider = ToolScriptProvider(
            ArrayDeque(listOf(jsonReply("""{"action":"finish","message":"ok"}"""))),
            toolCalling = false
        )
        val env = ToolEnvironment(obs)
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertTrue(provider.requests.single().tools.isEmpty())
        assertTrue(ended.result.completed)
        assertEquals(0, env.executed.size)
    }

    @Test
    fun nativeModeCanBeForcedForGatewaysWithoutCapabilityFlags() = runBlocking {
        val provider = ToolScriptProvider(
            ArrayDeque(listOf(toolReply(ToolCall("c1", "finish", """{"message":"ok"}"""))))
            , toolCalling = false
        )
        val env = ToolEnvironment(obs)
        val ended = PhoneAgent(env, provider, toolMode = AgentToolMode.NATIVE)
            .run("任务").toList().last() as AgentEvent.Ended

        assertTrue(provider.requests.single().tools.isNotEmpty())
        assertTrue(ended.result.completed)
    }

    @Test
    fun rejectedToolsAutomaticallySwitchToJson() = runBlocking {
        val provider = ToolScriptProvider(
            ArrayDeque(listOf(jsonReply("""{"action":"finish","message":"已回退"}"""))),
            toolCalling = false,
            firstError = ProviderException(
                ProviderErrorKind.BAD_REQUEST,
                "unsupported parameter: tools"
            )
        )
        val env = ToolEnvironment(obs)
        val ended = PhoneAgent(env, provider, toolMode = AgentToolMode.NATIVE)
            .run("任务").toList().last() as AgentEvent.Ended

        assertEquals(2, provider.requests.size)
        assertTrue(provider.requests[0].tools.isNotEmpty())
        assertTrue(provider.requests[1].tools.isEmpty())
        assertTrue(ended.result.completed)
        assertEquals("已回退", ended.result.message)
        assertEquals(2, env.observeCount)
    }

    @Test
    fun unsupportedToolsAreRememberedAcrossRuns() = runBlocking {
        val first = ToolScriptProvider(
            ArrayDeque(listOf(jsonReply("""{"action":"finish","message":"ok"}"""))),
            toolCalling = false,
            firstError = ProviderException(
                ProviderErrorKind.BAD_REQUEST,
                "unsupported field: tools"
            )
        )
        PhoneAgent(ToolEnvironment(obs), first, toolMode = AgentToolMode.NATIVE)
            .run("第一次").toList()
        assertTrue(ToolProtocolCache.isUnsupported(first.config))

        val second = ToolScriptProvider(
            ArrayDeque(listOf(jsonReply("""{"action":"finish","message":"ok"}"""))),
            toolCalling = false
        )
        PhoneAgent(ToolEnvironment(obs), second, toolMode = AgentToolMode.NATIVE)
            .run("第二次").toList()

        // The second run starts in JSON mode and never pays the failed tools request again.
        assertTrue(second.requests.single().tools.isEmpty())
    }

    @Test
    fun nativeTextActionJsonIsAcceptedWithoutProtocolSwitch() = runBlocking {
        val payload = """{"action":"finish","message":"直接解析"}"""
        val provider = ToolScriptProvider(
            ArrayDeque(listOf(ProviderReply(text = payload, actionJson = payload))),
            toolCalling = true
        )
        val env = ToolEnvironment(obs)
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertEquals(1, provider.requests.size)
        assertTrue(provider.requests.single().tools.isNotEmpty())
        assertTrue(ended.result.completed)
        assertEquals("直接解析", ended.result.message)
        assertEquals(0, env.executed.size)
    }

    @Test
    fun textOnlyReplyFallsBackToJsonInsteadOfRetryingThreeTimes() = runBlocking {
        val provider = ToolScriptProvider(
            ArrayDeque(
                listOf(
                    ProviderReply(text = "我先点一下"),
                    jsonReply("""{"action":"finish","message":"已回退"}""")
                )
            ),
            toolCalling = true
        )
        val env = ToolEnvironment(obs)
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertEquals(2, provider.requests.size)
        assertTrue(provider.requests[0].tools.isNotEmpty())
        assertTrue(provider.requests[1].tools.isEmpty())
        assertTrue(ended.result.completed)
        assertEquals("已回退", ended.result.message)
        assertEquals(0, env.executed.size)
        assertEquals(2, env.observeCount)
    }
}
