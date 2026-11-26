package com.taskwork.agent

import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.provider.AIProvider
import com.taskwork.ai.provider.ChatMessage
import com.taskwork.ai.provider.MultimodalRequest
import com.taskwork.ai.provider.ProviderReply
import com.taskwork.phone.actuator.ActionMethod
import com.taskwork.phone.actuator.ActionResult
import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.model.ScreenWindow
import com.taskwork.phone.ocr.OcrLine
import com.taskwork.phone.ocr.OcrObservation
import com.taskwork.phone.testNode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression for the local repeat-verification tail: the cheap second frame must fall back
 * to OCR when the confirmation counter exists only as pixels (WebView/Canvas/image text),
 * and must stay lightweight when the tree already carries the label.
 */
class PhoneAgentRepeatOcrTest {

    private class Provider(private val replies: ArrayDeque<ProviderReply>) : AIProvider {
        val requests = mutableListOf<MultimodalRequest>()
        override val config = ProviderConfig(
            id = 1, name = "t", type = ProviderType.CUSTOM,
            baseUrl = "u", modelName = "m",
            capabilities = ModelCapabilities(), apiKey = "k"
        )

        override suspend fun sendMessage(messages: List<ChatMessage>) = error("unused")
        override suspend fun sendMultimodalMessage(request: MultimodalRequest) = error("unused")
        override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flowOf()
        override suspend fun requestAction(request: MultimodalRequest): ProviderReply {
            requests += request
            return replies.removeFirst()
        }

        override suspend fun testConnection() = error("unused")
        override fun getModelCapabilities() = config.capabilities
    }

    private data class ObserveCall(val includeScreenshot: Boolean, val forceOcr: Boolean)

    /**
     * Observations are keyed by execution progress, not by a fragile global index:
     * before both clicks land the screen is plain; the first post-repeat frame with a
     * screenshot is verification attempt 1; a later tree-only frame is attempt 2.
     */
    private class Env(
        private val plain: AgentObservation,
        private val attemptOne: AgentObservation,
        private val attemptTwo: AgentObservation
    ) : AgentEnvironment {
        val executed = mutableListOf<AgentAction>()
        val calls = mutableListOf<ObserveCall>()

        override suspend fun beginTask(label: String) = Unit
        override suspend fun observe(includeScreenshot: Boolean, forceOcr: Boolean): AgentObservation {
            calls += ObserveCall(includeScreenshot, forceOcr)
            return when {
                executed.size < 2 -> plain
                includeScreenshot -> attemptOne
                else -> attemptTwo
            }
        }

        override suspend fun execute(action: AgentAction): ActionResult {
            executed += action
            return ActionResult(true, ActionMethod.NODE_ACTION, "ok", 0, "com.demo", needsRefresh = true)
        }

        override suspend fun acquireApiRequest(): String? = null
    }

    private val display = ScreenRect(0, 0, 1080, 1920)

    private fun observation(
        extraNodes: List<com.taskwork.phone.model.ScreenNode> = emptyList(),
        ocrText: String? = null,
        emptyOcr: Boolean = false
    ): AgentObservation {
        val button = testNode(elementId = 1, text = "点击按钮", clickable = true)
        val nodes = listOf(button) + extraNodes
        val root = testNode(className = "android.widget.FrameLayout", children = nodes)
        val snapshot = ScreenSnapshot(
            screenId = "s",
            generation = 1L,
            foregroundPackage = "com.demo",
            orientation = 0,
            displayBounds = display,
            windows = listOf(
                ScreenWindow(
                    windowId = 1, type = 1, packageName = "com.demo", title = "Demo",
                    layer = 0, bounds = display, isActive = true, root = root
                )
            ),
            flatNodes = nodes,
            truncated = false,
            nodeLimitReached = false,
            keyboardShown = false,
            capturedAtUptime = 0L
        )
        val ocr = when {
            ocrText != null -> OcrObservation(
                lines = ocrText.split("\n").map { line ->
                    OcrLine(line, 0.9f, ScreenRect(0, 0, 100, 40))
                }
            )
            emptyOcr -> OcrObservation(lines = emptyList())
            else -> null
        }
        return AgentObservation(
            generation = 1L,
            foregroundPackage = "com.demo",
            snapshot = snapshot,
            imageBase64 = null,
            secureWindow = false,
            hasVision = false,
            ocr = ocr
        )
    }

    private fun clickReply() = ProviderReply(
        text = """{"action":"click","element_id":1}""",
        actionJson = """{"action":"click","element_id":1}"""
    )

    private val task = "连续点击「点击按钮」两次，完成后确认「列表点击次数」为 2"

    @Test
    fun ocrOnlyCounterFallsBackToOcrOnTheSecondFrame() = runBlocking {
        val plain = observation()
        // Attempt 1: the counter is pixels only; OCR still reads the pre-settle value 1.
        val attemptOne = observation(ocrText = "点击按钮\n列表点击次数 1")
        // Attempt 2: must run OCR again, now reading the settled value 2.
        val attemptTwo = observation(ocrText = "点击按钮\n列表点击次数 2")
        val provider = Provider(ArrayDeque(listOf(clickReply(), clickReply())))
        val env = Env(plain, attemptOne, attemptTwo)

        val events = PhoneAgent(env, provider).run(task).toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(StopReason.COMPLETED, ended.result.reason)
        // The local tail closed the task; no third model round was needed.
        assertTrue(provider.requests.size <= 2)
        val fallback = env.calls.filter { !it.includeScreenshot }
        assertTrue("second frame must run OCR", fallback.any { it.forceOcr })
        assertTrue("second frame must not upload a screenshot", fallback.none { it.includeScreenshot })
    }

    @Test
    fun treeCounterKeepsTheSecondFrameLightweight() = runBlocking {
        val plain = observation()
        val counterOne = testNode(elementId = 2, text = "列表点击次数 1")
        val counterTwo = testNode(elementId = 2, text = "列表点击次数 2")
        val attemptOne = observation(extraNodes = listOf(counterOne), ocrText = "列表点击次数 1")
        val attemptTwo = observation(extraNodes = listOf(counterTwo))
        val provider = Provider(ArrayDeque(listOf(clickReply(), clickReply())))
        val env = Env(plain, attemptOne, attemptTwo)

        val events = PhoneAgent(env, provider).run(task).toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        val secondFrames = env.calls.filter { !it.includeScreenshot }
        assertTrue(secondFrames.isNotEmpty())
        assertTrue("label already in tree: no OCR re-run", secondFrames.none { it.forceOcr })
    }

    @Test
    fun settledTreeCounterStopsAfterFirstFrame() = runBlocking {
        val plain = observation()
        val counterTwo = testNode(elementId = 2, text = "列表点击次数 2")
        val attemptOne = observation(extraNodes = listOf(counterTwo))
        val attemptTwo = observation(extraNodes = listOf(counterTwo))
        val provider = Provider(ArrayDeque(listOf(clickReply(), clickReply())))
        val env = Env(plain, attemptOne, attemptTwo)

        val events = PhoneAgent(env, provider).run(task).toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        val secondFrames = env.calls.filter { !it.includeScreenshot }
        assertTrue("a settled tree counter needs only the first frame", secondFrames.isEmpty())
    }

    @Test
    fun zeroLineFirstOcrRetriesOnSecondFrame() = runBlocking {
        val plain = observation()
        // The counter may not be rendered yet: OCR ran but returned zero lines.
        val attemptOne = observation(emptyOcr = true)
        val attemptTwo = observation(ocrText = "点击按钮\n列表点击次数 2")
        val provider = Provider(ArrayDeque(listOf(clickReply(), clickReply())))
        val env = Env(plain, attemptOne, attemptTwo)

        val events = PhoneAgent(env, provider).run(task).toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        val fallback = env.calls.filter { !it.includeScreenshot }
        assertTrue("zero-line first OCR must still retry OCR", fallback.any { it.forceOcr })
    }

    @Test
    fun confirmationLabelsExposeTheParsedCounterName() {
        val labels = LocalCompletionRules.numericConfirmationLabels(task)
        assertTrue(labels.contains("列表点击次数"))
        assertFalse(labels.contains("该次数"))
    }
}