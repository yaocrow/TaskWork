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
import com.taskwork.phone.testNode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class InMemoryCheckpointStore : RunCheckpointStore {
    val saved = mutableListOf<RunCheckpoint>()
    override suspend fun load(conversationId: Long, task: String): RunCheckpoint? = null
    override suspend fun save(checkpoint: RunCheckpoint) { saved += checkpoint }
    override suspend fun clear(conversationId: Long, task: String) { saved.clear() }
}

private class CheckpointProvider(replies: List<String>) : AIProvider {
    private val replies = ArrayDeque(replies)
    val requests = mutableListOf<MultimodalRequest>()
    override val config = ProviderConfig(
        id = 1, name = "test", type = ProviderType.CUSTOM,
        baseUrl = "local", modelName = "model", capabilities = ModelCapabilities()
    )
    override suspend fun sendMessage(messages: List<ChatMessage>) = error("unused")
    override suspend fun sendMultimodalMessage(request: MultimodalRequest) = error("unused")
    override fun streamResponse(messages: List<ChatMessage>): Flow<String> = flowOf()
    override suspend fun requestAction(request: MultimodalRequest): ProviderReply {
        requests += request
        val text = replies.removeFirst()
        return ProviderReply(text = text, actionJson = text)
    }
    override suspend fun testConnection() = error("unused")
    override fun getModelCapabilities() = config.capabilities
}

private class CheckpointEnvironment(
    private val observation: AgentObservation,
    private val beforeExecute: () -> Unit = {}
) : AgentEnvironment {
    val executed = mutableListOf<AgentAction>()
    var observeCount = 0
    override suspend fun beginTask(label: String) = Unit
    override suspend fun observe(includeScreenshot: Boolean, forceOcr: Boolean): AgentObservation {
        observeCount++
        return observation
    }
    override suspend fun execute(action: AgentAction): ActionResult {
        beforeExecute()
        executed += action
        return ActionResult(true, ActionMethod.NODE_ACTION, "ok", 0, "com.demo")
    }
    override suspend fun acquireApiRequest(): String? = null
}

class RunCheckpointTest {

    @Rule @JvmField val temp = TemporaryFolder()

    private val observation = testObservation(
        listOf(testNode(elementId = 1, text = "按钮", clickable = true))
    )

    @Test
    fun fileStoreReplacesLoadsAndClearsCheckpoint() = runBlocking {
        val store = FileRunCheckpointStore(temp.newFolder("checkpoints"))
        val first = checkpoint(stepNo = 2, phase = RunCheckpointPhase.PLANNED)
        store.save(first)
        val second = first.copy(stepNo = 3, phase = RunCheckpointPhase.EXECUTING)
        store.save(second)

        assertEquals(second, store.load(7L, "open settings"))
        store.clear(7L, "open settings")
        assertNull(store.load(7L, "open settings"))
    }

    @Test
    fun executingRecoveryMarksOutcomeUnknown() {
        val recovered = checkpoint(phase = RunCheckpointPhase.EXECUTING).recoveryFeedback()
        assertTrue(recovered.contains("结果未知"))
        assertTrue(recovered.contains("不要盲目重复"))
        assertTrue(recovered.contains("点击按钮"))
    }

    @Test
    fun resumedExecutingCheckpointDoesNotReplayPendingAction() = runBlocking {
        val store = InMemoryCheckpointStore()
        val resume = checkpoint(phase = RunCheckpointPhase.EXECUTING)
        val provider = CheckpointProvider(listOf("""{"action":"finish","message":"done"}"""))
        val env = CheckpointEnvironment(observation)

        val events = PhoneAgent(
            env, provider,
            checkpointSession = RunCheckpointSession(store, runId = 9L, conversationId = 7L, startedAt = 100L, resume = resume)
        ).run("open settings").toList()

        val result = (events.last() as AgentEvent.Ended).result
        assertTrue(result.completed)
        assertEquals(4, result.steps)
        assertTrue(env.executed.isEmpty())
        assertTrue(provider.requests.single().messages.last().content.contains("结果未知"))
    }

    @Test
    fun executingCheckpointExistsBeforeDeviceAction() = runBlocking {
        val store = InMemoryCheckpointStore()
        val provider = CheckpointProvider(
            listOf(
                """{"action":"click","element_id":1}""",
                """{"action":"finish","message":"done"}"""
            )
        )
        var phaseAtExecution: RunCheckpointPhase? = null
        val env = CheckpointEnvironment(observation) {
            phaseAtExecution = store.saved.lastOrNull()?.phase
        }

        PhoneAgent(
            env, provider,
            checkpointSession = RunCheckpointSession(store, runId = 1L, conversationId = 7L, startedAt = 100L)
        ).run("open settings").toList()

        assertEquals(RunCheckpointPhase.EXECUTING, phaseAtExecution)
        assertEquals(1, env.executed.size)
        assertTrue(store.saved.any { it.phase == RunCheckpointPhase.PLANNED })
        assertTrue(store.saved.any { it.phase == RunCheckpointPhase.OUTCOME })
    }

    @Test
    fun rejectedFinishNeedsAnotherObservedStep() = runBlocking {
        val provider = CheckpointProvider(
            listOf(
                """{"action":"finish","message":"第一次完成"}""",
                """{"action":"finish","message":"第二次完成"}"""
            )
        )
        val env = CheckpointEnvironment(observation)
        var calls = 0
        val verifier = CompletionVerifier { _, _, _, _, _ ->
            calls++
            CompletionVerification(
                approved = calls > 1,
                feedback = if (calls == 1) "缺少当前页面证据" else "已核对"
            )
        }

        val events = PhoneAgent(env, provider, completionVerifier = verifier).run("task").toList()
        val result = (events.last() as AgentEvent.Ended).result

        assertTrue(result.completed)
        assertEquals("第二次完成", result.message)
        assertEquals(2, result.steps)
        assertEquals(2, calls)
        assertEquals(4, env.observeCount)
        assertTrue(provider.requests[1].messages.last().content.contains("缺少当前页面证据"))
        val verifications = events.filterIsInstance<AgentEvent.Verification>()
        assertEquals(2, verifications.size)
        assertFalse(verifications[0].approved)
        assertTrue(verifications[0].feedback.contains("缺少当前页面证据"))
        assertTrue(verifications[1].approved)
    }

    @Test
    fun verifierFailureCannotReportCompleted() = runBlocking {
        val provider = CheckpointProvider(listOf("""{"action":"finish","message":"done"}"""))
        val env = CheckpointEnvironment(observation)
        val verifier = CompletionVerifier { _, _, _, _, _ -> error("verifier unavailable") }

        val events = PhoneAgent(env, provider, completionVerifier = verifier).run("task").toList()
        val result = (events.last() as AgentEvent.Ended).result

        assertFalse(result.completed)
        assertEquals(StopReason.MODEL_ERROR, result.reason)
        assertTrue(result.message.contains("不能标记为已完成"))
        assertEquals(2, env.observeCount)
        val verification = events.filterIsInstance<AgentEvent.Verification>().single()
        assertFalse(verification.approved)
        assertTrue(verification.feedback.contains("不能标记为已完成"))
    }

    @Test
    fun checkpointWriteFailurePreventsDeviceAction() = runBlocking {
        val store = object : RunCheckpointStore {
            override suspend fun load(conversationId: Long, task: String): RunCheckpoint? = null
            override suspend fun save(checkpoint: RunCheckpoint) { error("disk full") }
            override suspend fun clear(conversationId: Long, task: String) = Unit
        }
        val provider = CheckpointProvider(listOf("""{"action":"click","element_id":1}"""))
        val env = CheckpointEnvironment(observation)

        val events = PhoneAgent(
            env, provider,
            checkpointSession = RunCheckpointSession(store, 1L, 7L, 100L)
        ).run("open settings").toList()

        val result = (events.last() as AgentEvent.Ended).result
        assertFalse(result.completed)
        assertTrue(env.executed.isEmpty())
    }

    @Test
    fun completedCheckpointCannotHijackAFreshTask() {
        val done = checkpoint(phase = RunCheckpointPhase.OUTCOME)
        assertFalse(done.canResumeAutomatically(now = 300L))
    }

    @Test
    fun plannedCheckpointIsNotAutoResumed() {
        val planned = checkpoint(phase = RunCheckpointPhase.PLANNED)
        assertFalse(planned.canResumeAutomatically(now = 300L))
    }

    @Test
    fun recentExecutingCheckpointIsRecoverable() {
        val executing = checkpoint(phase = RunCheckpointPhase.EXECUTING)
        assertTrue(executing.canResumeAutomatically(now = 300L))
    }

    @Test
    fun freshSendNeverResumesEvenDuringExecutingPhase() {
        val executing = checkpoint(phase = RunCheckpointPhase.EXECUTING)
        assertFalse(executing.canResumeForRun(resumeSavedCheckpoint = false, now = 300L))
    }

    @Test
    fun explicitResumeCanRecoverRecentExecutingCheckpoint() {
        val executing = checkpoint(phase = RunCheckpointPhase.EXECUTING)
        assertTrue(executing.canResumeForRun(resumeSavedCheckpoint = true, now = 300L))
    }

    @Test
    fun explicitResumeCanRecoverObservedOrPlannedCheckpoint() {
        assertTrue(
            checkpoint(phase = RunCheckpointPhase.OBSERVED)
                .canResumeForRun(resumeSavedCheckpoint = true, now = 300L)
        )
        assertTrue(
            checkpoint(phase = RunCheckpointPhase.PLANNED)
                .canResumeForRun(resumeSavedCheckpoint = true, now = 300L)
        )
    }

    @Test
    fun explicitResumeRejectsStaleCheckpoint() {
        val planned = checkpoint(phase = RunCheckpointPhase.PLANNED)
        val now = 200L + RUN_CHECKPOINT_RESUME_WINDOW_MS + 1_000L
        assertFalse(planned.canResumeForRun(resumeSavedCheckpoint = true, now))
    }

    @Test
    fun explicitResumeStillRejectsOutcomeCheckpoint() {
        val done = checkpoint(phase = RunCheckpointPhase.OUTCOME)
        assertFalse(done.canResumeForRun(resumeSavedCheckpoint = true, now = 300L))
    }

    @Test
    fun staleExecutingCheckpointIsNotRecoverable() {
        val executing = checkpoint(phase = RunCheckpointPhase.EXECUTING)
        val now = 200L + RUN_CHECKPOINT_RESUME_WINDOW_MS + 1_000L
        assertFalse(executing.canResumeAutomatically(now))
    }

    private fun checkpoint(stepNo: Int = 3, phase: RunCheckpointPhase) = RunCheckpoint(
        runId = 1L,
        task = "open settings",
        conversationId = 7L,
        startedAt = 100L,
        savedAt = 200L,
        stepNo = stepNo,
        phase = phase,
        history = listOf("第2步 打开设置 → ok"),
        pendingActions = listOf("点击按钮"),
        lastOutcome = "ok"
    )
}
