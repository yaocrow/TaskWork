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
import com.taskwork.phone.actuator.ActionMethod
import com.taskwork.phone.actuator.ActionResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Provider that returns scripted replies in order. */
private class ScriptedProvider(
    private val replies: ArrayDeque<ProviderReply>
) : AIProvider {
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

/** Environment whose observations and execution results are scripted. */
private class ScriptedEnvironment(
    private val observations: List<AgentObservation>,
    private val results: ArrayDeque<ActionResult>
) : AgentEnvironment {
    constructor(observation: AgentObservation, results: ArrayDeque<ActionResult>) :
        this(listOf(observation), results)

    val executed = mutableListOf<AgentAction>()
    var observeCount = 0
    val screenshotRequests = mutableListOf<Boolean>()
    var began = false
    var apiChecks = 0
    var apiBlockReason: String? = null

    override suspend fun beginTask(label: String) { began = true }
    override suspend fun observe(includeScreenshot: Boolean, forceOcr: Boolean): AgentObservation {
        val observation = observations[observeCount % observations.size]
        observeCount++
        screenshotRequests += includeScreenshot
        return observation
    }
    override suspend fun execute(action: AgentAction): ActionResult {
        executed.add(action)
        return if (results.isEmpty()) okResult() else results.removeFirst()
    }
    override suspend fun acquireApiRequest(): String? {
        apiChecks++
        return apiBlockReason
    }
}

private fun okResult() = ActionResult(
    true, ActionMethod.NODE_ACTION, "ok", 0, "com.demo", needsRefresh = true
)

private fun reply(json: String) = ProviderReply(text = json, actionJson = json)

class PhoneAgentTest {

    private val obs = testObservation(
        listOf(com.taskwork.phone.testNode(elementId = 1, text = "按钮", clickable = true))
    )

    @Test
    fun outcomeTimingTextSummarisesWhereTheStepSpentTime() {
        val outcome = AgentEvent.Outcome(
            stepNo = 3, success = true, message = "ok",
            observeMs = 90, modelMs = 2100, executeMs = 260
        )
        assertEquals("读屏 90ms · 模型 2.1s · 执行 260ms", outcome.timingText)
        assertEquals("", AgentEvent.Outcome(1, true, "ok").timingText)
    }

    @Test
    fun referenceImageIsSentAsTheFirstImageOnTheFirstDecision() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"finish","message":"已完成"}""")))
        )
        val env = ScriptedEnvironment(obs, ArrayDeque())
        val image = ImageRef(base64Jpeg = "reference", widthPx = 100, heightPx = 200)

        PhoneAgent(env, provider, referenceImage = image).run("按参考图操作").toList()

        val request = provider.requests.single()
        assertEquals(image, request.images.first())
        assertTrue(request.messages.any { it.content.contains("参考截图") })
    }

    @Test
    fun completionVerifierReceivesPageSnapshotsFromThisRun() = runBlocking {
        var capturedPriorEvidence: List<String>? = null
        val verifier = CompletionVerifier { _, _, _, priorEvidence, _ ->
            capturedPriorEvidence = priorEvidence
            CompletionVerification(approved = true, feedback = "已核对")
        }
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"finish","message":"已完成"}""")))
        )
        val env = ScriptedEnvironment(obs, ArrayDeque())

        PhoneAgent(env, provider, completionVerifier = verifier).run("任务").toList()

        val evidence = capturedPriorEvidence.orEmpty()
        assertTrue(evidence.isNotEmpty())
        assertTrue(evidence.last().contains("按钮"))
    }

    @Test
    fun finishesImmediatelyOnFinishAction() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"finish","message":"已完成"}""")))
        )
        val env = ScriptedEnvironment(obs, ArrayDeque())
        val verifier = CompletionVerifier { _, _, _, _, _ ->
            CompletionVerification(approved = true, feedback = "独立复核通过")
        }
        val events = PhoneAgent(env, provider, completionVerifier = verifier).run("任务").toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(StopReason.COMPLETED, ended.result.reason)
        assertEquals("已完成", ended.result.message)
        val verification = events.filterIsInstance<AgentEvent.Verification>().single()
        assertTrue(verification.approved)
        assertEquals(1, verification.stepNo)
        assertEquals("t", verification.providerName)
        assertEquals("m", verification.modelName)
        assertTrue(verification.feedback.contains("通过"))
        assertTrue(events.indexOf(verification) < events.indexOf(ended))
        assertTrue(env.began)
        assertEquals(0, env.executed.size)
    }

    @Test
    fun executesClickThenFinishes() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"click","element_id":1}"""),
                    reply("""{"action":"finish","message":"done"}""")
                )
            )
        )
        val env = ScriptedEnvironment(obs, ArrayDeque(listOf(okResult())))
        val events = PhoneAgent(env, provider).run("任务").toList()

        assertEquals(1, env.executed.size)
        assertTrue(env.executed[0] is AgentAction.Click)
        val ended = events.last() as AgentEvent.Ended
        assertEquals(StopReason.COMPLETED, ended.result.reason)
        assertEquals(2, ended.result.steps)
    }

    @Test
    fun openOnlyTaskFinishesRightAfterTheFirstSuccessfulLaunch() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"open_app","name":"作业帮"}""")))
        )
        val env = ScriptedEnvironment(obs, ArrayDeque(listOf(okResult())))
        val verifier = CompletionVerifier { _, _, _, _, _ ->
            CompletionVerification(approved = true, feedback = "独立复核通过")
        }

        val events = PhoneAgent(env, provider, completionVerifier = verifier)
            .run("打开作业帮")
            .toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(StopReason.COMPLETED, ended.result.reason)
        assertEquals(1, env.executed.size)
        assertTrue(events.filterIsInstance<AgentEvent.Verification>().single().approved)
        assertEquals(1, provider.requests.size)
    }

    @Test
    fun aRepeatedOpenAfterTheOnlyOpenClauseFinishesWithoutExecutingAnotherAction() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"open_app","name":"作业帮"}"""),
                    reply("""{"action":"open_app","name":"作业帮"}""")
                )
            )
        )
        val env = ScriptedEnvironment(obs, ArrayDeque(listOf(okResult())))
        val verifier = CompletionVerifier { _, _, _, _, _ ->
            CompletionVerification(approved = true, feedback = "独立复核通过")
        }

        val events = PhoneAgent(env, provider, completionVerifier = verifier)
            .run("打开作业帮")
            .toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(StopReason.COMPLETED, ended.result.reason)
        assertEquals(1, env.executed.size)
        assertTrue(events.filterIsInstance<AgentEvent.Verification>().single().approved)
    }

    @Test
    fun approvalDenialTerminates() = runBlocking {
        val denial = ActionResult(
            false, ActionMethod.NONE, "你拒绝了该操作", 0, "com.demo",
            needsRefresh = false, errorCode = "APPROVAL_DENIED"
        )
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"click","element_id":1}""")))
        )
        val env = ScriptedEnvironment(obs, ArrayDeque(listOf(denial)))
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertEquals(StopReason.APPROVAL, ended.result.reason)
        assertEquals(1, env.executed.size)
    }

    @Test
    fun nonTerminalFailureIsFedBackAndLoopContinues() = runBlocking {
        val fail = ActionResult(
            false, ActionMethod.NODE_ACTION, "找不到元素", 0, "com.demo",
            needsRefresh = false, errorCode = "ELEMENT_NOT_FOUND"
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"click","element_id":1}"""),
                    reply("""{"action":"click","element_id":1}"""),
                    reply("""{"action":"finish","message":"ok"}""")
                )
            )
        )
        val env = ScriptedEnvironment(obs, ArrayDeque(listOf(fail, okResult())))
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        // Recovered after the failure and finished; finish itself is not executed.
        assertEquals(StopReason.COMPLETED, ended.result.reason)
        assertEquals(2, env.executed.size)
    }

    @Test
    fun providerErrorStopsAsModelError() = runBlocking {
        val provider = object : AIProvider {
            override val config = ProviderConfig(
                id = 1, name = "t", type = ProviderType.CUSTOM,
                baseUrl = "u", modelName = "m", capabilities = ModelCapabilities(), apiKey = "k"
            )
            override suspend fun sendMessage(messages: List<ChatMessage>) = error("x")
            override suspend fun sendMultimodalMessage(request: MultimodalRequest) = error("x")
            override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flowOf()
            override suspend fun requestAction(request: MultimodalRequest): ProviderReply =
                throw RuntimeException("连接重置")
            override suspend fun testConnection(): ConnectionResult = error("x")
            override fun getModelCapabilities() = config.capabilities
        }
        val env = ScriptedEnvironment(obs, ArrayDeque())
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended
        assertEquals(StopReason.MODEL_ERROR, ended.result.reason)
    }

    @Test
    fun repeatedParseErrorsTerminate() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("garbage-1"), reply("garbage-2"), reply("garbage-3")
                )
            )
        )
        val env = ScriptedEnvironment(obs, ArrayDeque())
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended
        assertEquals(StopReason.MODEL_ERROR, ended.result.reason)
        assertEquals(0, env.executed.size)
    }

    @Test
    fun wholeRunTimeoutTerminates() = runBlocking {
        // Always asks for a click, never finish; with a tiny timeout the loop must stop.
        val infiniteProvider = object : AIProvider {
            override val config = ProviderConfig(
                id = 1, name = "t", type = ProviderType.CUSTOM,
                baseUrl = "u", modelName = "m", capabilities = ModelCapabilities(), apiKey = "k"
            )
            override suspend fun sendMessage(messages: List<ChatMessage>) = error("x")
            override suspend fun sendMultimodalMessage(request: MultimodalRequest) = error("x")
            override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flowOf()
            private var step = 0
            override suspend fun requestAction(request: MultimodalRequest): ProviderReply {
                // Alternate targets so the repeated-action brake does not fire first; the
                // intent of this test is the whole-run timeout.
                step++
                val id = if (step % 2 == 0) 2 else 1
                return reply("""{"action":"click","element_id":$id}""")
            }
            override suspend fun testConnection(): ConnectionResult = error("x")
            override fun getModelCapabilities() = config.capabilities
        }
        val twoTargets = testObservation(
            listOf(
                com.taskwork.phone.testNode(elementId = 1, text = "一", clickable = true),
                com.taskwork.phone.testNode(elementId = 2, text = "二", clickable = true)
            )
        )
        val env = ScriptedEnvironment(twoTargets, ArrayDeque(listOf(okResult())))
        val ended = PhoneAgent(env, infiniteProvider, maxRunMs = 1)
            .run("任务").toList().last() as AgentEvent.Ended
        assertEquals(StopReason.TIMEOUT, ended.result.reason)
    }

    @Test
    fun secureWindowPausesAutomation() = runBlocking {
        val secureObs = obs.copy(secureWindow = true)
        val provider = ScriptedProvider(ArrayDeque())
        val env = ScriptedEnvironment(secureObs, ArrayDeque())
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertEquals(StopReason.SECURE_WINDOW, ended.result.reason)
        // Nothing executes and the model is never called on a secure window.
        assertEquals(0, env.executed.size)
        assertEquals(0, env.apiChecks)
    }

    @Test
    fun apiBudgetExhaustionTerminates() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"click","element_id":1}""")))
        )
        val env = ScriptedEnvironment(obs, ArrayDeque())
        env.apiBlockReason = "模型请求次数已达上限"
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertEquals(StopReason.BUDGET, ended.result.reason)
        assertEquals(0, env.executed.size)
    }

    @Test
    fun opensAppBeforeActing() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"open_app","name":"作业帮"}"""),
                    reply("""{"action":"finish","message":"已打开"}""")
                )
            )
        )
        val env = ScriptedEnvironment(obs, ArrayDeque(listOf(okResult())))
        PhoneAgent(env, provider).run("打开作业帮").toList()

        assertEquals(1, env.executed.size)
        assertEquals("作业帮", (env.executed[0] as AgentAction.OpenApp).name)
    }
    @Test
    fun readsQuestionAndWritesAnswerWithDifferentTextInSameField() = runBlocking {
        // The core product loop: the model must see the question, then write an answer into
        // the app's input box. Two different answers in one field are progress, not a spin.
        val question = testObservation(
            listOf(
                com.taskwork.phone.testNode(elementId = 1, text = "3 + 4 = ?"),
                com.taskwork.phone.testNode(
                    elementId = 2, className = "android.widget.EditText", editable = true
                )
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"input_text","element_id":2,"text":"6"}"""),
                    reply("""{"action":"input_text","element_id":2,"text":"7"}"""),
                    reply("""{"action":"finish","message":"已填入答案 7"}""")
                )
            )
        )
        val env = ScriptedEnvironment(question, ArrayDeque(List(4) { okResult() }))
        val events = PhoneAgent(env, provider).run("算出这道题并把答案填进去").toList()

        val firstUserText = provider.requests.first().messages.last().content
        assertTrue("题目必须完整出现在提示中", firstUserText.contains("3 + 4 = ?"))
        // The write result itself carries the read-back verdict; the prompt must tell the
        // model to trust a verified write instead of spending an extra step re-checking it.
        val system = provider.requests.first().messages.first().content
        assertTrue("系统提示必须说明写入结果已校验", system.contains("已写入并已校验"))
        assertTrue("系统提示必须要求内容不一致时复查", system.contains("内容不一致"))
        assertEquals(2, env.executed.size)
        assertEquals("6", (env.executed[0] as AgentAction.InputText).text)
        assertEquals("7", (env.executed[1] as AgentAction.InputText).text)
        val ended = events.last() as AgentEvent.Ended
        assertEquals(StopReason.COMPLETED, ended.result.reason)
    }

    @Test
    fun blankCanvasWithoutVisionStopsWithActionableHint() = runBlocking {
        // A homework app drawn in a WebView/canvas can expose no text at all. Guessing with
        // blind taps is worse than telling the user to enable screenshots + a vision model.
        val blank = testObservation(
            listOf(com.taskwork.phone.testNode(elementId = 1, clickable = true))
        )
        val provider = ScriptedProvider(ArrayDeque())
        val env = ScriptedEnvironment(blank, ArrayDeque())
        val ended = PhoneAgent(env, provider, screenshotMode = ScreenshotMode.OFF)
            .run("看清题目并答题").toList().last() as AgentEvent.Ended

        assertEquals(StopReason.VISION_REQUIRED, ended.result.reason)
        assertTrue(ended.result.message.contains("截图上传"))
        assertEquals(0, env.executed.size)
    }
    @Test
    fun secretOnlyScreenWithoutVisionRequiresScreenshotInsteadOfBlindPrompt() = runBlocking {
        // A password/OTP screen may have plenty of nodes, but all of their text is masked or
        // sensitive. Treating that as "readable" would send an empty-looking prompt to a
        // text-only model and invite blind taps on a credential screen.
        val secretOnly = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1, className = "android.widget.EditText",
                    editable = true, password = true, text = "123456"
                ),
                com.taskwork.phone.testNode(elementId = 2, text = "验证码 654321")
            )
        )
        val provider = ScriptedProvider(ArrayDeque())
        val env = ScriptedEnvironment(secretOnly, ArrayDeque())
        val ended = PhoneAgent(env, provider, screenshotMode = ScreenshotMode.OFF)
            .run("继续").toList().last() as AgentEvent.Ended

        assertEquals(StopReason.VISION_REQUIRED, ended.result.reason)
        assertTrue(provider.requests.isEmpty())
        assertEquals(0, env.apiChecks)
    }

    @Test
    fun offscreenTextDoesNotCountAsReadableScreenContent() = runBlocking {
        val offscreen = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1, text = "看不见的题目",
                    bounds = com.taskwork.phone.model.ScreenRect(0, -500, 100, -400)
                )
            )
        )
        val provider = ScriptedProvider(ArrayDeque())
        val env = ScriptedEnvironment(offscreen, ArrayDeque())
        val ended = PhoneAgent(env, provider).run("答题").toList().last() as AgentEvent.Ended

        assertEquals(StopReason.VISION_REQUIRED, ended.result.reason)
        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun repeatedIdenticalActionTerminatesInsteadOfSpinning() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(List(10) { reply("""{"action":"click","element_id":1}""") })
        )
        val env = ScriptedEnvironment(obs, ArrayDeque(List(10) { okResult() }))
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertEquals(StopReason.MODEL_ERROR, ended.result.reason)
        assertTrue(ended.result.message.contains("同一个动作"))
        // Stopped before the 5th identical execution.
        assertEquals(4, env.executed.size)
    }

    @Test
    fun clickOnTheSearchBoxIsRetargetedToTheResultRowWithTheSameText() = runBlocking {
        val searchResultPage = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    className = "android.widget.EditText",
                    text = "南宁东站",
                    editable = true,
                    clickable = true,
                    bounds = com.taskwork.phone.model.ScreenRect(0, 100, 1080, 180)
                ),
                com.taskwork.phone.testNode(
                    elementId = 2,
                    className = "android.widget.TextView",
                    text = "南宁东站",
                    clickable = true,
                    bounds = com.taskwork.phone.model.ScreenRect(0, 300, 1080, 390)
                )
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"click","element_id":1}"""),
                    reply("""{"action":"finish","message":"已进入结果"}""")
                )
            )
        )
        val env = ScriptedEnvironment(
            searchResultPage,
            ArrayDeque(listOf(okResult(), okResult()))
        )
        PhoneAgent(env, provider, screenshotMode = ScreenshotMode.OFF).run("搜索南宁东站").toList()

        val first = env.executed.firstOrNull()
        assertTrue("first action should be a coordinate tap, got $first", first is AgentAction.Tap)
        assertEquals(345, (first as AgentAction.Tap).y)
    }

    @Test
    fun alternatingActionsBetweenTwoScreensTripThePageLevelBrake() = runBlocking {
        // Page identity is structural now: the two fixtures must differ in control layout,
        // not just in label text, to represent two genuinely different screens.
        val settingsPage = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1, text = "设置", clickable = true,
                    viewId = "com.android.settings:id/home_item", className = "android.widget.TextView"
                ),
                com.taskwork.phone.testNode(
                    elementId = 2, text = "搜索", clickable = true,
                    viewId = "com.android.settings:id/search_bar", className = "android.widget.TextView"
                )
            )
        )
        val searchPage = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1, text = "搜索设置", clickable = true, editable = true,
                    viewId = "com.android.settings.intelligence:id/search_src_text", className = "android.widget.EditText"
                ),
                com.taskwork.phone.testNode(
                    elementId = 2, text = "返回", clickable = true,
                    viewId = "com.android.settings.intelligence:id/back", className = "android.widget.ImageButton"
                )
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                List(20) { index ->
                    reply("""{"action":"click","element_id":${if (index % 2 == 0) 1 else 2}}""")
                }
            )
        )
        val env = ScriptedEnvironment(
            listOf(settingsPage, searchPage),
            ArrayDeque(List(20) { okResult() })
        )
        val ended = PhoneAgent(env, provider, screenshotMode = ScreenshotMode.OFF)
            .run("任务").toList().last() as AgentEvent.Ended

        assertEquals(StopReason.NO_PROGRESS, ended.result.reason)
        assertTrue(ended.result.message.contains("没有产生新进展"))
        // One generic recovery round is allowed first; the brake stops on the next loop
        // instead of spending the whole step budget.
        assertEquals(12, env.executed.size)
    }

    private fun batchObservation() = testObservation(
        listOf(
            com.taskwork.phone.testNode(elementId = 1, text = "提交", clickable = true),
            com.taskwork.phone.testNode(
                elementId = 2, className = "android.widget.EditText", editable = true
            ),
            com.taskwork.phone.testNode(
                elementId = 3, className = "android.widget.EditText", editable = true
            )
        )
    )

    @Test
    fun executesWholeBatchAndFinishesInOneRoundTrip() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """{"thought":"填两空","actions":[
                            {"action":"input_text","element_id":2,"text":"6"},
                            {"action":"input_text","element_id":3,"text":"7"},
                            {"action":"finish","message":"已填好"}
                        ]}"""
                    )
                )
            )
        )
        val env = ScriptedEnvironment(batchObservation(), ArrayDeque(List(2) { okResult() }))
        val events = PhoneAgent(env, provider).run("填答案").toList()

        assertEquals(2, env.executed.size)
        assertEquals("6", (env.executed[0] as AgentAction.InputText).text)
        assertEquals("7", (env.executed[1] as AgentAction.InputText).text)
        // One model request covers both inputs plus finish.
        assertEquals(1, provider.requests.size)
        val ended = events.last() as AgentEvent.Ended
        assertEquals(StopReason.COMPLETED, ended.result.reason)
        assertEquals("已填好", ended.result.message)
        assertEquals(1, ended.result.steps)
    }

    @Test
    fun batchStopsAtFirstFailureAndFeedsFailureIndexBack() = runBlocking {
        val fail = ActionResult(
            false, ActionMethod.NODE_ACTION, "找不到元素", 0, "com.demo",
            needsRefresh = false, errorCode = "ELEMENT_NOT_FOUND"
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """{"actions":[
                            {"action":"click","element_id":1},
                            {"action":"input_text","element_id":2,"text":"6"}
                        ]}"""
                    ),
                    reply("""{"action":"finish","message":"recovered"}""")
                )
            )
        )
        val env = ScriptedEnvironment(batchObservation(), ArrayDeque(listOf(okResult(), fail)))
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        // Both planned actions were attempted; the failure stopped nothing after it.
        assertEquals(2, env.executed.size)
        val secondRequest = provider.requests[1].messages.last().content
        assertTrue(secondRequest.contains("第 2/2"))
        assertEquals(StopReason.COMPLETED, ended.result.reason)
        assertEquals(2, ended.result.steps)
    }

    @Test
    fun failureBeforeFinishDoesNotCompleteTheTask() = runBlocking {
        val fail = ActionResult(
            false, ActionMethod.SET_TEXT, "写入失败", 0, "com.demo",
            needsRefresh = false, errorCode = "INPUT_FAILED"
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """{"actions":[
                            {"action":"input_text","element_id":2,"text":"6"},
                            {"action":"finish","message":"不该完成"}
                        ]}"""
                    ),
                    reply("""{"action":"finish","message":"重新完成"}""")
                )
            )
        )
        val env = ScriptedEnvironment(batchObservation(), ArrayDeque(listOf(fail)))
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertEquals(1, env.executed.size)
        assertEquals("重新完成", ended.result.message)
        assertEquals(2, ended.result.steps)
    }

    @Test
    fun finishCannotFollowAnUnverifiedClickInTheSameBatch() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """{"actions":[
                            {"action":"click","element_id":1},
                            {"action":"finish","message":"不该完成"}
                        ]}"""
                    ),
                    reply("""{"action":"finish","message":"确认后完成"}""")
                )
            )
        )
        val env = ScriptedEnvironment(batchObservation(), ArrayDeque())
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertEquals(0, env.executed.size)
        assertEquals("确认后完成", ended.result.message)
        assertTrue(provider.requests[1].messages.last().content.contains("finish 不能和点击"))
    }

    @Test
    fun invalidBatchTargetExecutesNothing() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """{"actions":[
                            {"action":"click","element_id":1},
                            {"action":"click","element_id":99}
                        ]}"""
                    ),
                    reply("""{"action":"finish","message":"ok"}""")
                )
            )
        )
        val env = ScriptedEnvironment(batchObservation(), ArrayDeque())
        PhoneAgent(env, provider).run("任务").toList()

        assertEquals(0, env.executed.size)
        val secondRequest = provider.requests[1].messages.last().content
        assertTrue(secondRequest.contains("整批动作均未执行"))
        assertTrue(secondRequest.contains("#99"))
    }

    @Test
    fun openAppCannotBeFollowedByElementActionInSameBatch() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """{"actions":[
                            {"action":"open_app","name":"作业帮"},
                            {"action":"click","element_id":1}
                        ]}"""
                    ),
                    reply("""{"action":"finish","message":"ok"}""")
                )
            )
        )
        val env = ScriptedEnvironment(batchObservation(), ArrayDeque())
        PhoneAgent(env, provider).run("打开作业帮并点击").toList()

        assertEquals(0, env.executed.size)
        assertTrue(
            provider.requests[1].messages.last().content.contains("open_app/back")
        )
    }

    @Test
    fun systemNavigationCannotBeFollowedByElementActionInSameBatch() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """{"actions":[
                            {"action":"press_home"},
                            {"action":"click","element_id":1}
                        ]}"""
                    ),
                    reply("""{"action":"finish","message":"ok"}""")
                )
            )
        )
        val env = ScriptedEnvironment(batchObservation(), ArrayDeque())
        PhoneAgent(env, provider).run("回到桌面再点一下").toList()

        assertEquals(0, env.executed.size)
        assertTrue(
            provider.requests[1].messages.last().content.contains("press_home")
        )
    }

    @Test
    fun terminalFailureInsideBatchStopsTheRun() = runBlocking {
        val denial = ActionResult(
            false, ActionMethod.NONE, "你拒绝了该操作", 0, "com.demo",
            needsRefresh = false, errorCode = "APPROVAL_DENIED"
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """{"actions":[
                            {"action":"click","element_id":1},
                            {"action":"click","element_id":2}
                        ]}"""
                    )
                )
            )
        )
        val env = ScriptedEnvironment(batchObservation(), ArrayDeque(listOf(okResult(), denial)))
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertEquals(StopReason.APPROVAL, ended.result.reason)
        assertEquals(2, env.executed.size)
    }

    @Test
    fun repeatedFailingBatchWithFinishStillTripsTheAntiSpinBrake() = runBlocking {
        val fail = ActionResult(
            false, ActionMethod.SET_TEXT, "写入失败", 0, "com.demo",
            needsRefresh = false, errorCode = "INPUT_FAILED"
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                List(10) {
                    reply(
                        """{"actions":[
                            {"action":"input_text","element_id":2,"text":"6"},
                            {"action":"finish","message":"不该完成"}
                        ]}"""
                    )
                }
            )
        )
        val env = ScriptedEnvironment(batchObservation(), ArrayDeque(List(10) { fail }))
        val ended = PhoneAgent(env, provider).run("任务").toList().last() as AgentEvent.Ended

        assertEquals(StopReason.MODEL_ERROR, ended.result.reason)
        assertTrue(ended.result.message.contains("同一组动作"))
        // The brake fires before the fifth identical batch is executed.
        assertEquals(4, env.executed.size)
    }


    // ---- v0.8 screenshot policy -----------------------------------------------------------

    /** Three visible text nodes with 240+ chars: a screen a text-only model can read. */
    private fun textRichObservation(): AgentObservation = testObservation(
        listOf(
            com.taskwork.phone.testNode(
                elementId = 1, text = "第一题：请计算下列各式的值并写出完整过程。".repeat(3),
                clickable = true
            ),
            com.taskwork.phone.testNode(
                elementId = 2, text = "第二题：阅读短文后回答问题，注意结合上下文分析。".repeat(3)
            ),
            com.taskwork.phone.testNode(
                elementId = 3, text = "第三题：判断下列说法是否正确，并说明理由。".repeat(3),
                editable = true
            )
        )
    )

    @Test
    fun onDemandSendsTheFirstScreenshotThenSkipsTextRichSteps() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"click","element_id":1}"""),
                    reply("""{"action":"finish","message":"done"}""")
                )
            )
        )
        val env = ScriptedEnvironment(textRichObservation(), ArrayDeque(listOf(okResult())))
        PhoneAgent(env, provider, screenshotMode = ScreenshotMode.ON_DEMAND)
            .run("任务").toList()

        assertEquals(listOf(true, false), env.screenshotRequests)
    }

    @Test
    fun alwaysModeRequestsAScreenshotOnEveryStep() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"click","element_id":1}"""),
                    reply("""{"action":"finish","message":"done"}""")
                )
            )
        )
        val env = ScriptedEnvironment(textRichObservation(), ArrayDeque(listOf(okResult())))
        PhoneAgent(env, provider, screenshotMode = ScreenshotMode.ALWAYS)
            .run("任务").toList()

        assertEquals(listOf(true, true), env.screenshotRequests)
    }

    @Test
    fun offModeNeverRequestsAScreenshot() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"click","element_id":1}"""),
                    reply("""{"action":"finish","message":"done"}""")
                )
            )
        )
        val env = ScriptedEnvironment(textRichObservation(), ArrayDeque(listOf(okResult())))
        PhoneAgent(env, provider, screenshotMode = ScreenshotMode.OFF)
            .run("任务").toList()

        assertEquals(listOf(false, false), env.screenshotRequests)
    }

    @Test
    fun lookRaisesAScreenshotRequestWithoutTouchingTheDevice() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"look"}"""),
                    reply("""{"action":"finish","message":"done"}""")
                )
            )
        )
        val env = ScriptedEnvironment(textRichObservation(), ArrayDeque())
        val events = PhoneAgent(env, provider, screenshotMode = ScreenshotMode.ON_DEMAND)
            .run("任务").toList()

        // Step 1 always carries a picture in ON_DEMAND; look keeps it for step 2.
        assertEquals(listOf(true, true), env.screenshotRequests)
        assertEquals(0, env.executed.size)
        assertTrue((events.last() as AgentEvent.Ended).result.completed)
    }

    @Test
    fun lookWithUploadsOffIsReportedThenFinishesFromText() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"look"}"""),
                    reply("""{"action":"finish","message":"done"}""")
                )
            )
        )
        val env = ScriptedEnvironment(textRichObservation(), ArrayDeque())
        val events = PhoneAgent(env, provider, screenshotMode = ScreenshotMode.OFF)
            .run("任务").toList()

        // A look is only a tool request. With uploads off the model is told that the
        // screenshot is unavailable, then finishes from the text observation instead
        // of failing the whole task with VISION_REQUIRED.
        assertEquals(StopReason.COMPLETED, (events.last() as AgentEvent.Ended).result.reason)
        assertTrue(events.filterIsInstance<AgentEvent.Outcome>()
            .any { it.message.contains("截图上传已关闭") })
        assertEquals(0, env.executed.size)
    }

    @Test
    fun visionBytesAppearInTheOutcomeTiming() {
        val outcome = AgentEvent.Outcome(
            stepNo = 1, success = true, message = "ok",
            observeMs = 120, modelMs = 1500, executeMs = 200, visionBytes = 98_304
        )
        assertTrue(outcome.timingText.contains("图片 96KB"))
    }


    @Test
    fun emitsARollbackCheckpointBeforeAnIrreversibleClick() = runBlocking {
        val submitScreen = testObservation(
            listOf(com.taskwork.phone.testNode(elementId = 1, text = "提交作业", clickable = true))
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"click","element_id":1}"""),
                    reply("""{"action":"finish","message":"done"}""")
                )
            )
        )
        val env = ScriptedEnvironment(submitScreen, ArrayDeque(listOf(okResult())))
        val events = PhoneAgent(env, provider, screenshotMode = ScreenshotMode.OFF)
            .run("提交作业").toList()

        val checkpoint = events.filterIsInstance<AgentEvent.Checkpoint>().single()
        assertEquals(1, checkpoint.stepNo)
        assertEquals("提交作业", checkpoint.actionLabel)
        assertEquals("com.demo", checkpoint.packageName)
        // The marker must come before the outcome of that step.
        assertTrue(events.indexOf(checkpoint) < events.indexOfFirst { it is AgentEvent.Outcome })
    }
    private fun gradedObservation() = testObservation(
        listOf(
            com.taskwork.phone.testNode(
                elementId = 1, text = "雨课堂",
                bounds = com.taskwork.phone.model.ScreenRect(0, 0, 1080, 90)
            ),
            com.taskwork.phone.testNode(
                elementId = 2, text = "第1题 1+1=?",
                bounds = com.taskwork.phone.model.ScreenRect(40, 120, 1040, 180)
            ),
            com.taskwork.phone.testNode(
                elementId = 3, text = "我的答案：A",
                bounds = com.taskwork.phone.model.ScreenRect(40, 200, 1040, 240)
            ),
            com.taskwork.phone.testNode(
                elementId = 4, text = "正确答案：B",
                bounds = com.taskwork.phone.model.ScreenRect(40, 250, 1040, 290)
            ),
            com.taskwork.phone.testNode(
                elementId = 5, text = "回答错误",
                bounds = com.taskwork.phone.model.ScreenRect(40, 300, 1040, 340)
            )
        ),
        foreground = "com.xuetangx.ykt"
    )

    private fun rainClassroomSubmitObservation() = testObservation(        listOf(
            com.taskwork.phone.testNode(
                elementId = 1, text = "雨课堂",
                bounds = com.taskwork.phone.model.ScreenRect(0, 0, 1080, 90)
            ),
            com.taskwork.phone.testNode(
                elementId = 2, text = "第1题 单选题 1+1=?",
                bounds = com.taskwork.phone.model.ScreenRect(40, 120, 1040, 180)
            ),
            com.taskwork.phone.testNode(
                elementId = 3, text = "提交作业", clickable = true,
                bounds = com.taskwork.phone.model.ScreenRect(760, 1800, 1040, 1880)
            )
        ),
        foreground = "com.xuetangx.ykt"
    )

    @Test
    fun rainClassroomSubmitIsBlockedWhenTaskDidNotAskToSubmit() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"click","element_id":3}"""),
                    reply("""{"action":"finish","message":"已填写"}""")
                )
            )
        )
        val env = ScriptedEnvironment(rainClassroomSubmitObservation(), ArrayDeque(listOf(okResult())))
        val events = PhoneAgent(env, provider, screenshotMode = ScreenshotMode.OFF)
            .run("帮我做雨课堂作业").toList()

        assertEquals(0, env.executed.size)
        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertTrue(ended.result.message.contains("未自动点击提交"))
        assertTrue(provider.requests.first().messages.last().content.contains("雨课堂作业模式"))
    }

    @Test
    fun rainClassroomSubmitReachesDeviceWhenTaskExplicitlyRequestsIt() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"click","element_id":3}"""),
                    reply("""{"action":"finish","message":"已提交"}""")
                )
            )
        )
        val env = ScriptedEnvironment(
            rainClassroomSubmitObservation(),
            ArrayDeque(listOf(okResult()))
        )
        val events = PhoneAgent(env, provider, screenshotMode = ScreenshotMode.OFF)
            .run("做完雨课堂作业并提交").toList()

        assertEquals(1, env.executed.size)
        assertEquals(3, (env.executed.single() as AgentAction.Click).elementId)
        assertTrue((events.last() as AgentEvent.Ended).result.completed)
    }

    @Test
    fun resumeTaskRestoresCheckpointAnswersAndProgress() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"finish","message":"继续完成"}""")))
        )
        val env = ScriptedEnvironment(rainClassroomSubmitObservation(), ArrayDeque(listOf(okResult())))
        val checkpoint = HomeworkCheckpoint(
            conversationId = 1L,
            savedAt = System.currentTimeMillis(),
            taskHint = "雨课堂作业",
            seenQuestionNumbers = listOf(1),
            completedQuestionNumbers = emptyList(),
            answers = listOf(AnswerEntry("第1题", "2"))
        )
        val saved = mutableListOf<Pair<HomeworkProgressSnapshot, List<AnswerEntry>>>()
        val events = PhoneAgent(
            env,
            provider,
            screenshotMode = ScreenshotMode.OFF,
            initialCheckpoint = checkpoint,
            onHomeworkProgress = { snapshot, answers -> saved += snapshot to answers }
        ).run("继续上次作业").toList()

        val user = provider.requests.first().messages.last().content
        assertTrue(user.contains("已恢复断点"))
        assertTrue(user.contains("第1题 → 2"))
        val observed = events.filterIsInstance<AgentEvent.Observed>().first()
        assertTrue(observed.homeworkProgress!!.startsWith("已恢复断点"))
        assertTrue(saved.isNotEmpty())
        assertTrue(saved.last().second.any { it.question == "第1题" && it.answer == "2" })
    }

    @Test
    fun gradedResultPageReportsWrongQuestionsLocally() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"finish","message":"看完了"}""")))
        )
        val env = ScriptedEnvironment(gradedObservation(), ArrayDeque(listOf(okResult())))
        val captured = mutableListOf<List<GradedQuestion>>()
        PhoneAgent(
            env,
            provider,
            screenshotMode = ScreenshotMode.OFF,
            onGradedResult = { captured += it }
        ).run("看看雨课堂批改结果").toList()

        assertTrue(captured.isNotEmpty())
        assertEquals(1, captured.first().size)
        assertEquals(1, captured.first().first().number)
        assertEquals("B", captured.first().first().correctAnswer)
    }

    @Test
    fun freshHomeworkTaskDoesNotInheritAnOldCheckpoint() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"finish","message":"已完成"}""")))
        )
        val env = ScriptedEnvironment(rainClassroomSubmitObservation(), ArrayDeque(listOf(okResult())))
        val checkpoint = HomeworkCheckpoint(
            conversationId = 1L,
            savedAt = System.currentTimeMillis(),
            taskHint = "雨课堂作业",
            seenQuestionNumbers = listOf(1),
            completedQuestionNumbers = emptyList(),
            answers = listOf(AnswerEntry("第1题", "2"))
        )
        PhoneAgent(
            env,
            provider,
            screenshotMode = ScreenshotMode.OFF,
            initialCheckpoint = checkpoint
        ).run("帮我做雨课堂作业").toList()

        val user = provider.requests.first().messages.last().content
        assertFalse(user.contains("已恢复断点"))
        assertFalse(user.contains("第1题 → 2"))
    }

    @Test
    fun gapCheckTaskStillBlocksSubmitAndPublishesLocalAudit() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"click","element_id":3}"""),
                    reply("""{"action":"finish","message":"已补完"}""")
                )
            )
        )
        val env = ScriptedEnvironment(rainClassroomSubmitObservation(), ArrayDeque(listOf(okResult())))
        val events = PhoneAgent(env, provider, screenshotMode = ScreenshotMode.OFF)
            .run("雨课堂查漏补缺").toList()

        assertEquals(0, env.executed.size)
        assertTrue(provider.requests.first().messages.last().content.contains("本地作业核对"))
        val observed = events.filterIsInstance<AgentEvent.Observed>().first()
        assertEquals("已填/已选 1/1 题", observed.homeworkAudit)
        assertEquals("已见 1 题 · 完成 1 · 已见题目全部完成", observed.homeworkProgress)
    }

    @Test
    fun noteAnswerIsRecordedAndInjectedIntoNextPrompt() = runBlocking {
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """{"thought":"答第一题","actions":[
                            {"action":"note_answer","question":"第1题","answer":"B","confidence":"high"},
                            {"action":"input_text","element_id":1,"text":"B"}
                        ]}"""
                    ),
                    reply("""{"action":"finish","message":"已填写"}""")
                )
            )
        )
        val env = ScriptedEnvironment(obs, ArrayDeque(listOf(okResult())))
        val events = PhoneAgent(env, provider).run("做作业").toList()

        val recorded = events.filterIsInstance<AgentEvent.AnswerRecorded>()
        assertEquals(1, recorded.size)
        assertEquals("第1题", recorded.single().entry.question)
        assertEquals("B", recorded.single().entry.answer)

        // The local note never reaches the device, but the text is typed normally.
        assertEquals(1, env.executed.size)
        assertTrue(env.executed.single() is AgentAction.InputText)

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.message.contains("已登记答案"))
        assertTrue(ended.result.message.contains("第1题 → B"))
        assertTrue(
            provider.requests[1].messages.last().content.contains("答题记录")
        )
    }
    @Test
    fun explicitNoResultPageEndsAsNotFoundInsteadOfCompleted() = runBlocking {
        val noResult = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    text = "Developer options",
                    className = "android.widget.AutoCompleteTextView",
                    editable = true
                ),
                com.taskwork.phone.testNode(elementId = 2, text = "没有结果")
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"finish","message":"已完成"}""")))
        )
        val verifier = CompletionVerifier { _, _, _, _, _ ->
            error("no-result evidence should not reach the model verifier")
        }

        val events = PhoneAgent(
            ScriptedEnvironment(noResult, ArrayDeque()),
            provider,
            completionVerifier = verifier
        ).run("搜索 Developer options").toList()

        val ended = events.last() as AgentEvent.Ended
        assertFalse(ended.result.completed)
        assertEquals(StopReason.NOT_FOUND, ended.result.reason)
        assertTrue(ended.result.message.contains("没有找到"))
        assertTrue(events.filterIsInstance<AgentEvent.Verification>().single().approved)
    }    @Test
    fun inputTextLabelUsesPayloadNotExistingFieldText() = runBlocking {
        val page = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    className = "android.widget.EditText",
                    text = "旧查询",
                    editable = true
                )
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"input_text","element_id":1,"text":"新查询"}"""),
                    reply("""{"action":"finish","message":"已完成"}""")
                )
            )
        )
        val events = PhoneAgent(
            ScriptedEnvironment(page, ArrayDeque(List(2) { okResult() })),
            provider
        ).run("搜索 新查询").toList()

        val decision = events.filterIsInstance<AgentEvent.Decision>().first()
        assertEquals("填写「新查询」", decision.actionLabel)
    }    @Test
    fun noResultAfterSearchSubmissionEndsLocallyWithoutAnotherModelRound() = runBlocking {
        val noResult = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    className = "android.widget.AutoCompleteTextView",
                    text = "Developer options",
                    editable = true
                ),
                com.taskwork.phone.testNode(elementId = 2, text = "没有结果")
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply("""{"action":"input_text","element_id":1,"text":"Developer options"}""")
                )
            )
        )
        val verifier = CompletionVerifier { _, _, _, _, _ ->
            error("local no-result evidence should not reach the model verifier")
        }

        val events = PhoneAgent(
            ScriptedEnvironment(noResult, ArrayDeque(listOf(okResult()))),
            provider,
            completionVerifier = verifier
        ).run("搜索 Developer options").toList()

        val ended = events.last() as AgentEvent.Ended
        assertFalse(ended.result.completed)
        assertEquals(StopReason.NOT_FOUND, ended.result.reason)
        assertTrue(ended.result.message.contains("没有找到"))
        assertEquals(1, provider.requests.size)
        assertEquals("无结果匹配", events.filterIsInstance<AgentEvent.Verification>().single().modelName)
    }    @Test
    fun localSearchFieldFillsAndSubmitsWithoutModelRound() = runBlocking {
        val searchScreen = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    className = "android.widget.EditText",
                    hint = "搜索设置项",
                    editable = true
                )
            )
        )
        val resultScreen = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    className = "android.widget.EditText",
                    hint = "搜索设置项",
                    editable = true
                ),
                com.taskwork.phone.testNode(
                    elementId = 2,
                    text = "Developer options",
                    clickable = true
                )
            )
        )
        val provider = ScriptedProvider(ArrayDeque())
        val environment = ScriptedEnvironment(
            listOf(searchScreen, resultScreen),
            ArrayDeque(listOf(okResult(), okResult()))
        )

        val events = PhoneAgent(
            environment,
            provider,
            completionVerifier = CompletionVerifier { _, _, _, _, _ ->
                error("local search result should not need a model verifier")
            }
        ).run("搜索 Developer options").toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(StopReason.COMPLETED, ended.result.reason)
        assertEquals(0, provider.requests.size)
        assertEquals(2, ended.result.steps)
        assertTrue(environment.executed[0] is AgentAction.InputText)
        assertEquals("Developer options", (environment.executed[0] as AgentAction.InputText).text)
        assertTrue(environment.executed[1] is AgentAction.PressEnter)
        assertTrue(
            events.filterIsInstance<AgentEvent.Decision>().first().modelMs == 0L
        )
    }    @Test
    fun localSearchEntryOpensThenFillsWithoutModelRound() = runBlocking {
        val entryScreen = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    className = "android.widget.TextView",
                    text = "搜索设置项",
                    clickable = true,
                    bounds = com.taskwork.phone.model.ScreenRect(40, 180, 1040, 280)
                )
            )
        )
        val searchScreen = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    className = "android.widget.EditText",
                    hint = "搜索设置项",
                    editable = true,
                    bounds = com.taskwork.phone.model.ScreenRect(40, 180, 1040, 280)
                )
            )
        )
        val resultScreen = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    className = "android.widget.EditText",
                    hint = "搜索设置项",
                    editable = true,
                    bounds = com.taskwork.phone.model.ScreenRect(40, 180, 1040, 280)
                ),
                com.taskwork.phone.testNode(
                    elementId = 2,
                    text = "Developer options",
                    clickable = true,
                    bounds = com.taskwork.phone.model.ScreenRect(40, 500, 1040, 600)
                )
            )
        )
        val provider = ScriptedProvider(ArrayDeque())
        val environment = ScriptedEnvironment(
            listOf(entryScreen, searchScreen, resultScreen),
            ArrayDeque(listOf(okResult(), okResult(), okResult()))
        )

        val events = PhoneAgent(
            environment,
            provider,
            completionVerifier = CompletionVerifier { _, _, _, _, _ ->
                error("local search result should not need a model verifier")
            }
        ).run("搜索 Developer options").toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(0, provider.requests.size)
        assertEquals(3, ended.result.steps)
        val entryTap = environment.executed[0] as AgentAction.Tap
        assertEquals(540, entryTap.x)
        assertEquals(230, entryTap.y)
        assertTrue(environment.executed[1] is AgentAction.InputText)
        assertTrue(environment.executed[2] is AgentAction.PressEnter)
    }
    @Test
    fun modelPlanRunsLocalStepsAndCutsDecisionRounds() = runBlocking {
        val first = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1, text = "开始", clickable = true
                )
            )
        )
        val second = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 2, text = "下一步", clickable = true
                )
            )
        )
        val third = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 3, text = "完成", clickable = true
                )
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """
                        {"thought":"先开始","actions":[{"action":"tap_text","text":"开始"}],
                         "plan":[
                           {"action":"tap_text","text":"下一步","expect":"完成"},
                           {"action":"finish","message":"已完成"}
                         ]}
                        """.trimIndent()
                    ),
                    reply("""{"action":"finish","message":"已完成"}""" )
                )
            )
        )
        val environment = ScriptedEnvironment(
            listOf(first, second, third),
            ArrayDeque(listOf(okResult(), okResult()))
        )
        val events = PhoneAgent(
            environment,
            provider,
            completionVerifier = CompletionVerifier { _, _, _, _, _ ->
                CompletionVerification(approved = true, feedback = "复核通过")
            }
        ).run("完成任务").toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(2, provider.requests.size)
        assertEquals(2, environment.executed.size)
        val localDecision = events.filterIsInstance<AgentEvent.Decision>()
            .first { it.thought.orEmpty().startsWith("本地计划") }
        assertEquals(0L, localDecision.modelMs)
        assertTrue(provider.requests[0].messages.last().content.contains("plan"))
    }

    @Test
    fun missingPlanTargetFallsBackToTheModelWithTheCurrentPage() = runBlocking {
        val first = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1, text = "开始", clickable = true
                )
            )
        )
        val second = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 2, text = "其他页面", clickable = true
                )
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """
                        {"thought":"先开始","actions":[{"action":"tap_text","text":"开始"}],
                         "plan":[{"action":"tap_text","text":"下一步","expect":"完成"}]}
                        """.trimIndent()
                    ),
                    reply("""{"action":"finish","message":"已完成"}""" )
                )
            )
        )
        val environment = ScriptedEnvironment(
            listOf(first, second),
            ArrayDeque(listOf(okResult()))
        )
        val events = PhoneAgent(environment, provider).run("完成任务").toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(2, provider.requests.size)
        assertEquals(1, environment.executed.size)
        assertTrue(
            provider.requests[1].messages.last().content.contains("本地计划")
        )
    }

    @Test
    fun planFinishWithUnmetExpectationFallsBackToTheModel() = runBlocking {
        val first = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1, text = "开始", clickable = true
                )
            )
        )
        val second = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 2, text = "其他页面", clickable = true
                )
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(
                listOf(
                    reply(
                        """
                        {"thought":"先开始","actions":[{"action":"tap_text","text":"开始"}],
                         "plan":[{"action":"finish","message":"已完成","expect":"完成页面"}]}
                        """.trimIndent()
                    ),
                    reply("""{"action":"finish","message":"已完成"}""" )
                )
            )
        )
        val environment = ScriptedEnvironment(
            listOf(first, second),
            ArrayDeque(listOf(okResult()))
        )
        val events = PhoneAgent(environment, provider).run("完成任务").toList()

        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(2, provider.requests.size)
        assertEquals(1, environment.executed.size)
        assertTrue(
            provider.requests[1].messages.last().content.contains("finish 步骤要求页面出现")
        )
    }

    @Test
    fun explicitOpenOnlyTaskLaunchesLocallyWithoutAModelRound() = runBlocking {
        val provider = ScriptedProvider(ArrayDeque())
        val environment = ScriptedEnvironment(
            testObservation(
                listOf(com.taskwork.phone.testNode(elementId = 1, text = "TaskWork")),
                foreground = "com.taskwork"
            ),
            ArrayDeque(
                listOf(
                    ActionResult(
                        success = true,
                        method = ActionMethod.APP_LAUNCH,
                        message = "已打开设置",
                        durationMs = 120,
                        foregroundPackage = "com.android.settings",
                        launchedPackage = "com.android.settings"
                    )
                )
            )
        )

        val events = PhoneAgent(environment, provider).run("打开设置").toList()

        assertTrue(provider.requests.isEmpty())
        assertEquals(1, environment.executed.size)
        val launched = environment.executed.single()
        assertTrue(launched is AgentAction.OpenApp)
        assertEquals("设置", (launched as AgentAction.OpenApp).name)
        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
    }

    @Test
    fun explicitScrollToTextRunsLocallyBeforeTheFirstModelRound() = runBlocking {
        val first = testObservation(
            listOf(com.taskwork.phone.testNode(elementId = 1, text = "WLAN")),
            foreground = "com.android.settings"
        )
        val second = testObservation(
            listOf(com.taskwork.phone.testNode(elementId = 2, text = "电池")),
            foreground = "com.android.settings",
            generation = 2L
        )
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"finish","message":"已找到电池"}""")))
        )
        val environment = ScriptedEnvironment(
            listOf(first, second),
            ArrayDeque(
                listOf(
                    ActionResult(
                        success = true,
                        method = ActionMethod.GESTURE,
                        message = "已滚动到电池",
                        durationMs = 80,
                        foregroundPackage = "com.android.settings"
                    )
                )
            )
        )

        val events = PhoneAgent(environment, provider)
            .run("在设置里向下滚动找到电池").toList()

        assertEquals(1, provider.requests.size)
        assertEquals(1, environment.executed.size)
        val scroll = environment.executed.single()
        assertTrue(scroll is AgentAction.ScrollToText)
        assertEquals("电池", (scroll as AgentAction.ScrollToText).text)
        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
    }

    @Test
    fun completeOpenAndScrollTaskFinishesLocallyWhenTargetIsVisible() = runBlocking {
        val first = testObservation(
            listOf(com.taskwork.phone.testNode(elementId = 1, text = "TaskWork")),
            foreground = "com.taskwork"
        )
        val second = testObservation(
            listOf(com.taskwork.phone.testNode(elementId = 2, text = "列表条目 1")),
            foreground = "com.taskwork.demotarget",
            generation = 2L
        )
        val third = testObservation(
            listOf(com.taskwork.phone.testNode(elementId = 3, text = "列表条目 20")),
            foreground = "com.taskwork.demotarget",
            generation = 3L
        )
        val provider = ScriptedProvider(ArrayDeque())
        val environment = ScriptedEnvironment(
            listOf(first, second, third),
            ArrayDeque(
                listOf(
                    ActionResult(
                        success = true,
                        method = ActionMethod.APP_LAUNCH,
                        message = "已打开 TaskWork Demo Target",
                        durationMs = 120,
                        foregroundPackage = "com.taskwork.demotarget",
                        launchedPackage = "com.taskwork.demotarget"
                    ),
                    ActionResult(
                        success = true,
                        method = ActionMethod.GESTURE,
                        message = "已滚动到 列表条目 20",
                        durationMs = 180,
                        foregroundPackage = "com.taskwork.demotarget"
                    )
                )
            )
        )

        val events = PhoneAgent(environment, provider)
            .run("帮我打开 TaskWork Demo Target 然后滚动找到 列表条目 20")
            .toList()

        assertTrue(provider.requests.isEmpty())
        assertEquals(2, environment.executed.size)
        assertTrue(environment.executed[0] is AgentAction.OpenApp)
        assertTrue(environment.executed[1] is AgentAction.ScrollToText)
        val verification = events.filterIsInstance<AgentEvent.Verification>().single()
        assertTrue(verification.approved)
        assertEquals("本地规则", verification.providerName)
        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
        assertEquals(StopReason.COMPLETED, ended.result.reason)
    }

    @Test
    fun localVerificationSkipsTheModelVerifierForAMatchingSwitch() = runBlocking {
        val switch = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    text = "Wi-Fi",
                    checkable = true,
                    checked = true,
                    clickable = true
                )
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"finish","message":"已开启"}""")))
        )
        var verifierCalls = 0
        val verifier = CompletionVerifier { _, _, _, _, _ ->
            verifierCalls++
            CompletionVerification(approved = true, feedback = "模型复核不应被调用")
        }

        val events = PhoneAgent(
            ScriptedEnvironment(switch, ArrayDeque()),
            provider,
            completionVerifier = verifier
        ).run("开启 Wi-Fi 开关").toList()

        assertEquals(0, verifierCalls)
        val verification = events.filterIsInstance<AgentEvent.Verification>().single()
        assertTrue(verification.approved)
        assertEquals(PhoneAgent.LOCAL_VERIFIER_PROVIDER, verification.providerName)
        val ended = events.last() as AgentEvent.Ended
        assertTrue(ended.result.completed)
    }

    @Test
    fun localVerificationFallsBackToTheModelWhenSwitchStateContradictsTheTask() = runBlocking {
        val switch = testObservation(
            listOf(
                com.taskwork.phone.testNode(
                    elementId = 1,
                    text = "Wi-Fi",
                    checkable = true,
                    checked = true,
                    clickable = true
                )
            )
        )
        val provider = ScriptedProvider(
            ArrayDeque(listOf(reply("""{"action":"finish","message":"已关闭"}""")))
        )
        var verifierCalls = 0
        val verifier = CompletionVerifier { _, _, _, _, _ ->
            verifierCalls++
            CompletionVerification(approved = false, feedback = "开关仍为开启")
        }

        val events = PhoneAgent(
            ScriptedEnvironment(switch, ArrayDeque()),
            provider,
            completionVerifier = verifier
        ).run("关闭 Wi-Fi 开关").toList()

        assertEquals(1, verifierCalls)
        val verification = events.filterIsInstance<AgentEvent.Verification>().single()
        assertFalse(verification.approved)
    }
}
