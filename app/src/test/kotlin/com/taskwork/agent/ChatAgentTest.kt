package com.taskwork.agent

import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.network.ProviderErrorKind
import com.taskwork.ai.network.ProviderException
import com.taskwork.ai.provider.AIProvider
import com.taskwork.ai.provider.ChatMessage
import com.taskwork.ai.provider.ChatRole
import com.taskwork.ai.provider.ConnectionResult
import com.taskwork.ai.provider.ImageRef
import com.taskwork.ai.provider.MultimodalRequest
import com.taskwork.ai.provider.ProviderReply
import com.taskwork.ai.provider.ToolCall
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Provider that records the routing request and returns a scripted decision. */
private class RoutingProvider(
    supportsToolCalling: Boolean = true,
    private val actionReply: (MultimodalRequest) -> ProviderReply = {
        error("native action not expected")
    },
    private val textReply: (List<ChatMessage>) -> ProviderReply = {
        error("text reply not expected")
    }
) : AIProvider {
    var actionCalls = 0
    var sendCalls = 0
    var lastAction: MultimodalRequest? = null
    var lastText: List<ChatMessage>? = null

    override val config = ProviderConfig(
        id = 1,
        name = "router",
        type = ProviderType.CUSTOM,
        baseUrl = "https://router.invalid",
        modelName = "router-model",
        capabilities = ModelCapabilities(supportsToolCalling = supportsToolCalling),
        apiKey = "test-key"
    )

    override suspend fun sendMessage(messages: List<ChatMessage>): ProviderReply {
        sendCalls++
        lastText = messages
        return textReply(messages)
    }

    override suspend fun sendMultimodalMessage(request: MultimodalRequest): ProviderReply =
        error("unused")

    override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flowOf()

    override suspend fun requestAction(request: MultimodalRequest): ProviderReply {
        actionCalls++
        lastAction = request
        return actionReply(request)
    }

    override suspend fun testConnection(): ConnectionResult = error("unused")

    override fun getModelCapabilities(): ModelCapabilities = config.capabilities
}

class ChatAgentTest {

    @Before
    fun resetToolCache() {
        ToolProtocolCache.clear()
    }

    @Test
    fun `route recommendation task gets a local no-navigation guard when user did not ask to navigate`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"打开百度地图，搜索南宁东站并查询路线方案"}"""
                        )
                    )
                )
            }
        )

        val decision = ChatAgent(provider).decide("我想去南宁东站，给我最近的方案")
        val task = (decision as ChatAgent.Decision.Phone).task
        assertTrue("task=$task", task.contains("不要点击「购买」"))
        assertTrue("task=$task", task.contains("开始导航"))
        assertTrue("task=$task", task.contains("只停在结果/详情/方案页"))
    }

    @Test
    fun `shopping comparison task gets a local read-only guard`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"打开购物 App，搜索蓝牙耳机并比较价格"}"""
                        )
                    )
                )
            }
        )

        val decision = ChatAgent(provider).decide("帮我看看哪个蓝牙耳机更便宜")
        val task = (decision as ChatAgent.Decision.Phone).task
        assertTrue(task.contains("不要点击「购买」"))
        assertTrue(task.contains("只停在结果/详情/方案页"))
    }

    @Test
    fun `explicit purchase request is not rewritten with a read-only guard`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"打开购物 App，购买蓝牙耳机"}"""
                        )
                    )
                )
            }
        )

        val decision = ChatAgent(provider).decide("帮我买这个蓝牙耳机")
        val task = (decision as ChatAgent.Decision.Phone).task
        assertEquals("打开购物 App，购买蓝牙耳机", task)
    }

    @Test
    fun `explicit navigation request is not rewritten with a no-navigation guard`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"打开百度地图，导航去南宁东站"}"""
                        )
                    )
                )
            }
        )

        val decision = ChatAgent(provider).decide("帮我导航去南宁东站")
        val task = (decision as ChatAgent.Decision.Phone).task
        assertEquals("打开百度地图，导航去南宁东站", task)
    }

    @Test
    fun `router prompt describes generic app task normalization`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = { ProviderReply(text = "CHAT") }
        )

        ChatAgent(provider).decide("我想去南宁东站，给我最近的方案")

        val system = provider.lastAction?.messages?.firstOrNull()?.content.orEmpty()
        assertTrue(system.contains("目标 App"))
        assertTrue(system.contains("执行边界"))
        assertTrue(system.contains("不把某个 App"))
        assertTrue(!system.contains("百度地图"))
        assertTrue(ChatAgent.PHONE_TASK_TOOL.description.contains("目标 App"))
        assertTrue(ChatAgent.PHONE_TASK_TOOL.description.contains("执行边界"))
        assertTrue(ChatAgent.PHONE_TASK_TOOL.description.contains("不能只复制用户原话"))
    }

    @Test
    fun `native phone tool routes to phone and preserves task`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"打开微信"}"""
                        )
                    )
                )
            }
        )

        val decision = ChatAgent(provider).decide(
            text = "打开微信",
            recent = listOf(ChatMessage(ChatRole.USER, "你好"))
        )

        assertTrue(decision is ChatAgent.Decision.Phone)
        assertEquals("打开微信", (decision as ChatAgent.Decision.Phone).task)
        assertEquals(1, provider.actionCalls)
        assertEquals(0, provider.sendCalls)
        assertEquals(
            ChatAgent.PHONE_TASK_TOOL.name,
            provider.lastAction?.tools?.single()?.name
        )
        assertTrue(
            provider.lastAction?.messages?.any {
                it.role == ChatRole.USER && it.content == "你好"
            } == true
        )
    }

    @Test
    fun `native phone tool keeps click after launch`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"打开 TaskWork Demo Target"}"""
                        )
                    )
                )
            }
        )

        val decision = ChatAgent(provider).decide(
            "打开 TaskWork Demo Target 然后点击 点击按钮"
        )

        assertTrue(decision is ChatAgent.Decision.Phone)
        assertEquals(
            "打开 TaskWork Demo Target 然后点击 点击按钮",
            (decision as ChatAgent.Decision.Phone).task
        )
    }

    @Test
    fun `native chat reply stays in chat`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = { ProviderReply(text = "CHAT") }
        )

        val decision = ChatAgent(provider).decide("今天星期几")

        assertTrue(decision is ChatAgent.Decision.Chat)
        assertEquals(1, provider.actionCalls)
    }

    @Test
    fun `empty native reply is undecided`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = { ProviderReply(text = "") }
        )

        val decision = ChatAgent(provider).decide("帮我看看这个")

        assertTrue(decision is ChatAgent.Decision.Undecided)
    }

    @Test
    fun `native routing forwards the attached reference image`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"点击参考图里的按钮"}"""
                        )
                    )
                )
            }
        )
        val image = ImageRef(base64Jpeg = "abc", widthPx = 100, heightPx = 200)

        val decision = ChatAgent(provider).decide(
            text = "点击这个按钮",
            images = listOf(image)
        )

        assertTrue(decision is ChatAgent.Decision.Phone)
        assertEquals(listOf(image), provider.lastAction?.images)
        assertTrue(
            provider.lastAction?.messages?.firstOrNull()?.content
                ?.contains("参考截图") == true
        )
    }

    @Test
    fun `json fallback routes a phone task without native tools`() = runBlocking {
        val provider = RoutingProvider(
            supportsToolCalling = false,
            textReply = { ProviderReply(text = "PHONE: 把字体调大") }
        )

        val decision = ChatAgent(provider).decide("把字体调大")

        assertTrue(decision is ChatAgent.Decision.Phone)
        assertEquals("把字体调大", (decision as ChatAgent.Decision.Phone).task)
        assertEquals(0, provider.actionCalls)
        assertEquals(1, provider.sendCalls)
        assertTrue(provider.lastText?.first()?.content?.contains("PHONE:") == true)
    }

    @Test
    fun `json fallback chat stays in chat`() = runBlocking {
        val provider = RoutingProvider(
            supportsToolCalling = false,
            textReply = { ProviderReply(text = "CHAT") }
        )

        val decision = ChatAgent(provider).decide("讲个笑话")

        assertTrue(decision is ChatAgent.Decision.Chat)
        assertEquals(1, provider.sendCalls)
    }

    @Test
    fun `prose refusal to a device command is undecided`() = runBlocking {
        val provider = RoutingProvider(
            supportsToolCalling = false,
            textReply = { ProviderReply(text = "我无法直接操控你的手机。") }
        )

        val decision = ChatAgent(provider).decide("打开微信")

        assertTrue(decision is ChatAgent.Decision.Undecided)
    }

    @Test
    fun `rejected native tools fall back to JSON and remember the endpoint`() = runBlocking {
        val provider = RoutingProvider(
            supportsToolCalling = true,
            actionReply = {
                throw ProviderException(
                    kind = ProviderErrorKind.BAD_REQUEST,
                    message = "tools are not supported"
                )
            },
            textReply = { ProviderReply(text = "CHAT") }
        )

        val decision = ChatAgent(provider).decide("你好")

        assertTrue(decision is ChatAgent.Decision.Chat)
        assertEquals(1, provider.actionCalls)
        assertEquals(1, provider.sendCalls)
        assertTrue(ToolProtocolCache.isUnsupported(provider.config))
    }

    @Test
    fun `malformed tool arguments fall back to the original text`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"""
                        )
                    )
                )
            }
        )

        val decision = ChatAgent(provider).decide("打开相册")

        assertTrue(decision is ChatAgent.Decision.Phone)
        assertEquals("打开相册", (decision as ChatAgent.Decision.Phone).task)
        assertEquals(0, provider.sendCalls)
    }

    @Test
    fun `structured confirmation fields render a canonical check clause`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"打开 Demo，连续点击「点击按钮」两次，读取页面上显示的列表点击次数计数，确认并汇报该次数是否为 2","confirm_label":"列表点击次数","confirm_expected":2,"click_target":"点击按钮","click_count":2}"""
                        )
                    )
                )
            }
        )

        val decision = ChatAgent(provider).decide("打开 Demo，点击「点击按钮」2 次，确认「列表点击次数」为 2")
        val task = (decision as ChatAgent.Decision.Phone).task
        assertTrue("task=$task", task.contains("完成后确认「列表点击次数」为 2。"))
        assertTrue(LocalCompletionRules.hasNumericConfirmation(task))
        assertTrue(LocalCompletionRules.numericConfirmationLabels(task).contains("列表点击次数"))
        // The paraphrased count is already parseable; no duplicate click clause is added.
        assertEquals(2, com.taskwork.phone.TaskClickIntent.requestedRepeatClicks(task))
        assertTrue(!task.contains("点击「点击按钮」2 次。"))
    }

    @Test
    fun `structured click count recovers a repeat intent the paraphrase dropped`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"打开 Demo，找到「点击按钮」并轻触它，然后核对计数","confirm_label":"列表点击次数","confirm_expected":3,"click_target":"点击按钮","click_count":3}"""
                        )
                    )
                )
            }
        )

        val decision = ChatAgent(provider).decide("打开 Demo，点击「点击按钮」3 次，确认列表点击次数为 3")
        val task = (decision as ChatAgent.Decision.Phone).task
        assertTrue("task=$task", task.contains("点击「点击按钮」3 次。"))
        assertEquals(3, com.taskwork.phone.TaskClickIntent.requestedRepeatClicks(task))
        assertTrue(task.contains("完成后确认「列表点击次数」为 3。"))
    }

    @Test
    fun `malformed structured field types degrade to absent fields`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(
                        ToolCall(
                            id = "call-1",
                            name = ChatAgent.PHONE_TASK_TOOL.name,
                            argumentsJson = """{"task":"打开设置","confirm_expected":"abc","confirm_label":{"x":1},"click_count":99}"""
                        )
                    )
                )
            }
        )

        val decision = ChatAgent(provider).decide("打开设置")
        assertEquals("打开设置", (decision as ChatAgent.Decision.Phone).task)
    }

    @Test
    fun `tool schema advertises the structured confirmation fields`() {
        val schema = ChatAgent.PHONE_TASK_TOOL.parameters.toString()
        assertTrue(schema.contains("confirm_label"))
        assertTrue(schema.contains("confirm_expected"))
        assertTrue(schema.contains("click_target"))
        assertTrue(schema.contains("click_count"))
    }

    @Test
    fun `unknown tool is undecided`() = runBlocking {
        val provider = RoutingProvider(
            actionReply = {
                ProviderReply(
                    text = "",
                    toolCalls = listOf(ToolCall("call-1", "other_tool", "{}"))
                )
            }
        )

        val decision = ChatAgent(provider).decide("打开设置")

        assertTrue(decision is ChatAgent.Decision.Undecided)
    }
}
