package com.taskwork.agent

import com.taskwork.ai.provider.AIProvider
import com.taskwork.ai.provider.ImageRef
import com.taskwork.ai.provider.TokenUsage
import com.taskwork.ai.provider.ChatRole
import com.taskwork.data.local.entity.TaskRecordEntity
import com.taskwork.data.repository.ConversationRepository
import com.taskwork.data.repository.TaskRecordRepository
import com.taskwork.data.repository.UsageRepository
import com.taskwork.data.repository.UsageSource
import com.taskwork.phone.AccessibilityController
import com.taskwork.phone.accessibility.AccessibilityBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * A snapshot of the one phone-operating run this process knows about.
 *
 * The run is intentionally application-scoped: the agent keeps working while the user
 * switches to the app being automated, presses Home, or the chat screen is recreated.
 * The UI only observes this state, it does not own the coroutine that drives the phone.
 */
data class AgentRunState(
    val runId: Long,
    val task: String,
    val conversationId: Long,
    val providerName: String,
    val startedAt: Long,
    val isRunning: Boolean,
    val events: List<AgentEvent> = emptyList(),
    val result: AgentRunResult? = null,
    val lastSummary: String? = null,
    /** True while the loop waits at the pause gate. */
    val paused: Boolean = false,
    /** True when the pause was caused by TaskWork itself being in the foreground. */
    val autoPaused: Boolean = false,
    /** True when the user asked for exactly one step at a time. */
    val stepMode: Boolean = false,
    /** Answers recorded by the model for this run, newest answer per question. */
    val answers: List<AnswerEntry> = emptyList(),
    /** Latest Rain Classroom page label; null when the foreground screen is not Rain Classroom. */
    val rainClassroomPage: String? = null,
    /** Latest local completion hint for a worksheet page, if one was recognised. */
    val homeworkAudit: String? = null,
    /** Cross-screen worksheet progress accumulated during this run. */
    val homeworkProgress: String? = null,
    /** Markers recorded before irreversible actions, newest last. */
    val checkpoints: List<AgentEvent.Checkpoint> = emptyList(),
    /** Model ID actually used for this run; empty for legacy/incomplete state. */
    val providerModelName: String = "",
    /**
     * Persisted task-record id for this run. The evidence store is keyed by it, so the UI can
     * read the newest already-masked screenshot without inventing a second capture path.
     * Null until the record row exists (or forever when the record insert failed).
     */
    val recordId: Long? = null
) {
    val stepCount: Int get() = events.lastOrNull()?.stepNo ?: 0

    /** One-line progress text used by the notification and the chat status card. */
    val progressText: String
        get() = when (val event = events.lastOrNull()) {
            null -> "正在准备…"
            is AgentEvent.Observed -> {
                val ocr = event.ocrSummary
                if (ocr.isEmpty()) "第 ${event.stepNo} 步：分析屏幕"
                else "第 ${event.stepNo} 步：分析屏幕（$ocr）"
            }
            is AgentEvent.Decision -> "第 ${event.stepNo} 步：${event.actionLabel}"
            is AgentEvent.Outcome -> {
                val base = if (event.success) "第 ${event.stepNo} 步完成：${event.message}"
                else "第 ${event.stepNo} 步失败：${event.message}"
                val timing = event.timingText
                if (timing.isEmpty()) base else "$base（$timing）"
            }
            is AgentEvent.AnswerRecorded -> "第 ${event.stepNo} 步：已记录答案 ${event.entry.question}"
            is AgentEvent.Checkpoint -> "第 ${event.stepNo} 步：即将执行「${event.actionLabel}」"
            is AgentEvent.Verification -> if (event.approved) {
                "完成复核通过：${event.providerName} · ${event.modelName}"
            } else {
                "完成复核未通过，继续核对"
            }
            is AgentEvent.Ended -> event.result.message
        }.let {
            when {
                autoPaused -> "已自动暂停（TaskWork 在前台）· $it"
                paused -> "暂停中 · $it"
                else -> it
            }
        }
}

/**
 * Owns the single phone-control job for the whole application.
 *
 * Why this exists: the previous implementation kept the loop in `viewModelScope`. Opening
 * another app (the normal thing to do in this product) can destroy the chat activity, and
 * Android may then cancel the task halfway through. The coordinator survives screen and
 * activity changes for as long as the process lives; [AgentTaskService] keeps the process
 * in the foreground and gives the user a stop button from the notification shade.
 */
class AgentRunCoordinator(
    private val controller: AccessibilityController,
    private val uploadPolicy: VisionUploadPolicy,
    private val limitSource: TaskLimitSource,
    private val conversationRepository: ConversationRepository,
    private val taskRecordRepository: TaskRecordRepository,
    /** Durable token accounting; null keeps direct test construction lightweight. */
    private val usageRepository: UsageRepository? = null,
    /** Reads the user preference once per run; a failure falls back to AUTO. */
    private val toolModeSource: suspend () -> AgentToolMode = { AgentToolMode.AUTO },
    /** Reads the screenshot policy once per run; a failure falls back to the privacy default. */
    private val screenshotModeSource: suspend () -> ScreenshotMode = { ScreenshotMode.DEFAULT },
    /** Reads the on-device OCR switch once per run. */
    private val ocrEnabledSource: suspend () -> Boolean = { false },
    /** Warms the OCR models while the first screen is being read; best effort only. */
    private val warmUpOcr: suspend () -> Unit = {},
    /** Conversation-scoped homework checkpoints; null in tests and previews. */
    private val homeworkCheckpointStore: FileHomeworkCheckpointStore? = null,
    /** Local 90-day homework history; null in tests and previews. */
    private val homeworkHistoryStore: FileHomeworkHistoryStore? = null,
    /** Local mistake book; null in tests and previews. */
    private val mistakeBookStore: FileMistakeBookStore? = null,
    /** Optional remote MCP executor. Phone actions still use the accessibility controller. */
    private val externalToolHost: ExternalToolHost? = null,
    /** Reads the user's long-term memory block once per run; null means no memories. */
    private val memoryPrompt: suspend () -> String? = { null },
    /** Durable general-run checkpoints; null keeps direct coordinator tests lightweight. */
    private val runCheckpointStore: RunCheckpointStore? = null,
    /** Local masked-screenshot archive; null in tests and previews. */
    private val evidenceStore: TaskEvidenceStore? = null,
    /** Independent completion stage; replaceable only for focused coordinator tests. */
    private val completionVerifierFactory: (AIProvider) -> CompletionVerifier = ::ModelCompletionVerifier,
    /** Production starts/stops the foreground service; tests can pass a no-op. */
    private val onRunningChanged: (Boolean) -> Unit = {},
    /**
     * TaskWork's own package. When set, opening TaskWork while a run is active pauses the
     * loop until the target app is back in front. Null keeps previews and tests inert.
     */
    private val selfPackageName: String? = null
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val runIds = AtomicLong(0)
    private val runSlot = RunSlot(scope, onRunningChanged)
    private val _state = MutableStateFlow<AgentRunState?>(null)
    val state: StateFlow<AgentRunState?> = _state.asStateFlow()

    /** Only one run can own the lease, so one guard reference is enough. */
    @Volatile
    private var foregroundPauseGuard: SelfForegroundPauseGuard? = null

    val isRunning: Boolean get() = runSlot.isRunning

    /**
     * Starts one run. Returns false when another task is already active; callers should
     * surface that instead of silently queueing or racing two accessibility sessions.
     */
    fun start(
        task: String,
        conversationId: Long,
        provider: AIProvider,
        /** Optional fast model for single-action tasks; null falls back to [provider]. */
        fastProvider: AIProvider? = null,
        /** Optional independent reviewer; null falls back to [provider]. */
        verificationProvider: AIProvider? = null,
        /** Optional screenshot attached by the user; shown to the model only on step 1. */
        referenceImage: ImageRef? = null,
        /**
         * New tasks must never inherit an old screen. Only an explicit resume entry point may
         * pass true; ordinary sends use false and clear any stale checkpoint for this task.
         */
        resumeSavedCheckpoint: Boolean = false
    ): Boolean {
        val runId = runIds.incrementAndGet()
        val startedAt = System.currentTimeMillis()
        // Simple single-action tasks can use the fast model; multi-step and planning tasks
        // stay on the execution model. The router is deliberately conservative.
        val decisionProvider = fastProvider
            ?.takeIf { TaskModelTierRouter.prefersFastModel(task) }
            ?: provider
        return runSlot.start(
            runId = runId,
            onStart = {
                _state.value = AgentRunState(
                    runId = runId,
                    task = task,
                    conversationId = conversationId,
                    providerName = decisionProvider.config.name,
                    providerModelName = decisionProvider.config.modelName,
                    startedAt = startedAt,
                    isRunning = true
                )
            },
            body = {
                execute(
                    runId, task, conversationId, decisionProvider, verificationProvider,
                    startedAt, referenceImage, resumeSavedCheckpoint
                )
            }
        )
    }

    /** User-initiated stop. The final bookkeeping still runs in a non-cancellable block. */
    fun stop() {
        runSlot.stop()
        AccessibilityBridge.abort()
    }

    /** Finish the action already in flight, then wait before the next step. */
    fun pause() {
        foregroundPauseGuard?.releaseAutoPause()
        runSlot.pause()
    }

    fun resume() {
        foregroundPauseGuard?.releaseAutoPause()
        runSlot.resume()
    }

    /** Execute one more step, then pause again. */
    fun stepOnce() {
        foregroundPauseGuard?.releaseAutoPause()
        runSlot.stepOnce()
    }

    private suspend fun execute(
        runId: Long,
        task: String,
        conversationId: Long,
        provider: AIProvider,
        verificationProvider: AIProvider?,
        startedAt: Long,
        referenceImage: ImageRef?,
        resumeSavedCheckpoint: Boolean
    ) {
        var recordId: Long? = null
        var finalResult: AgentRunResult? = null
        var lastPackage: String? = null
        var runUsage = TokenUsage()
        // Final homework snapshot for the history entry, updated by the agent callback.
        var lastHomeworkProgress: HomeworkProgressSnapshot? = null
        var lastHomeworkAnswers: List<AnswerEntry> = emptyList()
        var foregroundGuardJob: Job? = null
        var foregroundGuard: SelfForegroundPauseGuard? = null

        try {
            recordId = runCatching {
                taskRecordRepository.add(
                    TaskRecordEntity(
                        title = task.take(40),
                        taskPrompt = task,
                        status = RUNNING_STATUS,
                        conversationId = conversationId,
                        createdAt = startedAt
                    )
                )
            }.getOrNull()
            recordId?.let { id -> updateState(runId) { it.copy(recordId = id) } }

            // Warm the TLS/HTTP connection while the first screen is being read. The first
            // model request then reuses the pooled connection instead of paying DNS + TLS.
            // Best effort only: a failed warm-up must never affect the task.
            scope.launch { runCatching { provider.warmUp() } }

            val toolMode = try {
                toolModeSource()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AgentToolMode.AUTO
            }
            // Load the OCR graphs in parallel with the first observation: session creation
            // costs 200-400ms and must not land on the first real recognition.
            val ocrEnabled = try {
                ocrEnabledSource()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (ocrEnabled) scope.launch { runCatching { warmUpOcr() } }

            val screenshotMode = try {
                screenshotModeSource()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ScreenshotMode.DEFAULT
            }
            // Follow-up tasks ("第 3 题也做了") need a compact memory of this conversation.
            // A read failure must never block the run: context is an optimisation only.
            val previousContext = try {
                val messages = conversationRepository.getMessages(conversationId)
                ConversationContextBuilder.build(
                    messages = messages.map {
                        ConversationContextBuilder.Message(it.role, it.content)
                    },
                    currentTask = task
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ""
            }

            // Long-term notes are injected once per run. They are reference data only and
            // must never be able to block a task if the local store fails to read.
            val memoryBlock = try {
                memoryPrompt()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }

            // Read the run budget once for the loop deadline. The environment reads the same
            // source again for the per-action caps; keeping both on the user's setting means a
            // ten-minute task is not cut off by the old hard-coded five-minute limit.
            val runLimits = try {
                HomeworkBudgetPolicy.effective(task, limitSource.limits())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HomeworkBudgetPolicy.effective(task, TaskLimits.FALLBACK)
            }

            val control = RunControl { mode ->
                updateState(runId) { current ->
                    current.copy(
                        paused = mode == RunControlMode.PAUSED,
                        stepMode = mode == RunControlMode.STEP
                    )
                }
            }
            if (!runSlot.attachControl(runId, control)) return


            // A checkpoint is only applied when the new task explicitly asks to resume;
            // otherwise a different assignment in the same conversation could inherit old answers.
            val savedCheckpoint = homeworkCheckpointStore?.let { store ->
                runCatching { store.load(conversationId) }.getOrNull()
            }?.takeIf { it.isRecent() }

            // A fresh send is a fresh task. It must never inherit old step numbers, pending
            // actions or element ids from a previous run of the same wording. Only an explicit
            // resume entry point may load a saved checkpoint, and even then only the ambiguous
            // EXECUTING phase within the recovery window is safe.
            val now = System.currentTimeMillis()
            val checkpointStore = runCheckpointStore
            val checkpointCandidate = if (resumeSavedCheckpoint) {
                runCatching { checkpointStore?.load(conversationId, task) }.getOrNull()
            } else {
                null
            }
            val resumeCheckpoint = checkpointCandidate?.takeIf {
                it.canResumeForRun(resumeSavedCheckpoint, now)
            }
            if (checkpointStore != null) {
                val shouldClear = checkpointCandidate != null && resumeCheckpoint == null ||
                    !resumeSavedCheckpoint
                if (shouldClear) {
                    runCatching { checkpointStore.clear(conversationId, task) }
                }
            }

            val agent = PhoneAgent(
                environment = ControllerEnvironment(
                    controller = controller,
                    uploadPolicy = uploadPolicy,
                    limitSource = limitSource,
                    ocrPolicy = OcrEnabledPolicy { ocrEnabled },
                    modelSupportsVision = provider.config.capabilities.supportsVision,
                    visionMaxEdge = provider.config.capabilities.maxImageSize,
                    evidenceStore = evidenceStore,
                    evidenceTaskKey = recordId ?: runId
                ),
                provider = provider,
                maxRunMs = runLimits.maxRunMs,
                toolMode = toolMode,
                screenshotMode = screenshotMode,
                previousContext = previousContext,
                referenceImage = referenceImage,
                control = control,
                externalToolHost = externalToolHost,
                memoryBlock = memoryBlock,
                initialCheckpoint = savedCheckpoint,
                onHomeworkProgress = { snapshot, answers ->
                    lastHomeworkProgress = snapshot
                    lastHomeworkAnswers = answers
                    homeworkCheckpointStore?.let { store ->
                        runCatching {
                            store.save(
                                HomeworkCheckpoint(
                                    conversationId = conversationId,
                                    savedAt = System.currentTimeMillis(),
                                    taskHint = task.take(60),
                                    seenQuestionNumbers = snapshot.seenQuestionNumbers,
                                    completedQuestionNumbers = snapshot.completedQuestionNumbers,
                                    answers = answers
                                )
                            )
                        }
                    }
                },
                onUsage = { sample ->
                    runUsage = TokenUsage(
                        promptTokens = runUsage.promptTokens + sample.usage.promptTokens,
                        completionTokens = runUsage.completionTokens + sample.usage.completionTokens,
                        totalTokens = runUsage.totalTokens + sample.usage.billedTokens
                    )
                    usageRepository?.record(sample, UsageSource.PHONE)
                },
                onGradedResult = { wrongQuestions ->
                    mistakeBookStore?.let { store ->
                        val now = System.currentTimeMillis()
                        val entries = wrongQuestions.map { question ->
                            MistakeEntry(
                                id = MistakeEntry.fingerprint(
                                    question.number,
                                    question.prompt,
                                    question.correctAnswer
                                ),
                                questionNumber = question.number,
                                prompt = question.prompt,
                                yourAnswer = question.yourAnswer,
                                correctAnswer = question.correctAnswer,
                                sourceTask = task.take(60),
                                firstSeenAt = now,
                                lastSeenAt = now
                            )
                        }
                        runCatching { store.record(entries) }
                    }
                },
                checkpointSession = runCheckpointStore?.let { store ->
                    RunCheckpointSession(
                        store = store,
                        runId = runId,
                        conversationId = conversationId,
                        startedAt = startedAt,
                        resume = resumeCheckpoint
                    )
                },
                completionVerifier = completionVerifierFactory(verificationProvider ?: provider)
            )

            foregroundGuard = selfPackageName?.takeIf { it.isNotBlank() }?.let { self ->
                SelfForegroundPauseGuard(
                    selfPackageName = self,
                    foregroundPackage = {
                        // activePackage is authoritative. Do not fall back to
                        // lastForegroundPackage here: it can still name the previous task's
                        // target while TaskWork is the current task-entry screen. That stale
                        // value arms `leftSelf` immediately and auto-pauses a new run before
                        // its first action.
                        AccessibilityBridge.activePackage()
                    },
                    control = control,
                    onAutoPauseChanged = { auto ->
                        updateState(runId) { current ->
                            current.copy(
                                autoPaused = auto,
                                paused = if (auto) true else current.paused
                            )
                        }
                    }
                ).also { guard ->
                    foregroundPauseGuard = guard
                    foregroundGuardJob = scope.launch { guard.run() }
                }
            }

            agent.run(task).collect { event ->
                when (event) {
                    is AgentEvent.Observed -> android.util.Log.d(
                        "TaskWorkPerf",
                        "observe step=${event.stepNo} ocr=${event.ocrMs}ms lines=${event.ocrLines} " +
                            "elements=${event.elementCount} vision=${event.hasVision}"
                    )
                    is AgentEvent.Outcome -> android.util.Log.d(
                        "TaskWorkPerf",
                        "step=${event.stepNo} observe=${event.observeMs}ms model=${event.modelMs}ms " +
                            "execute=${event.executeMs}ms image=${event.visionBytes}B success=${event.success}"
                    )
                    is AgentEvent.Decision -> if (event.modelMs > 0) {
                        android.util.Log.d(
                            "TaskWorkPerf",
                            "decision step=${event.stepNo} model=${event.modelMs}ms " +
                                "label=${event.actionLabel.take(120)}"
                        )
                    }
                    is AgentEvent.Verification -> android.util.Log.d(
                        "TaskWorkPerf",
                        "verify step=${event.stepNo} approved=${event.approved} " +
                            "elapsed=${event.elapsedMs}ms"
                    )
                    else -> Unit
                }
                if (event is AgentEvent.Observed) {
                    lastPackage = event.foregroundPackage ?: lastPackage
                }
                if (event is AgentEvent.Ended) finalResult = event.result
                if (event is AgentEvent.Checkpoint) {
                    updateState(runId) { current ->
                        current.copy(checkpoints = current.checkpoints + event)
                    }
                }
                updateState(runId) { current ->
                    current.copy(
                        events = (current.events + event).takeLast(MAX_RETAINED_EVENTS),
                        answers = if (event is AgentEvent.AnswerRecorded) {
                            AnswerLedger.merge(current.answers, event.entry)
                        } else {
                            current.answers
                        },
                        rainClassroomPage = if (event is AgentEvent.Observed) {
                            event.rainClassroomPage
                        } else {
                            current.rainClassroomPage
                        },
                        homeworkAudit = if (event is AgentEvent.Observed) {
                            event.homeworkAudit
                        } else {
                            current.homeworkAudit
                        },
                        homeworkProgress = if (event is AgentEvent.Observed) {
                            event.homeworkProgress
                        } else {
                            current.homeworkProgress
                        },
                        isRunning = event !is AgentEvent.Ended,
                        result = if (event is AgentEvent.Ended) event.result else current.result
                    )
                }
            }
        } catch (e: CancellationException) {
            finalResult = AgentRunResult(
                completed = false,
                reason = StopReason.CANCELLED,
                message = "任务已被用户停止",
                steps = _state.value?.stepCount ?: 0
            )
            throw e
        } catch (e: Exception) {
            finalResult = AgentRunResult(
                completed = false,
                reason = StopReason.DEVICE_ERROR,
                message = "任务执行中断：${e.message ?: e.javaClass.simpleName}",
                steps = _state.value?.stepCount ?: 0
            )
        } finally {
            withContext(NonCancellable) {
                val result = finalResult ?: AgentRunResult(
                    completed = false,
                    reason = StopReason.CANCELLED,
                    message = "任务被中断",
                    steps = _state.value?.stepCount ?: 0
                )
                if (result.completed) {
                    runCatching { runCheckpointStore?.clear(conversationId, task) }
                }
                persistFinish(recordId, conversationId, task, startedAt, lastPackage, result, runUsage)
                recordHomeworkHistory(
                    runId = runId,
                    conversationId = conversationId,
                    task = task,
                    startedAt = startedAt,
                    result = result,
                    progress = lastHomeworkProgress,
                    answers = lastHomeworkAnswers
                )
                // A graded/submitted result means this assignment is finished; keeping the
                // checkpoint would offer a stale resume next time.
                if (result.completed &&
                    _state.value?.rainClassroomPage == RainClassroomPage.RESULT.label
                ) {
                    homeworkCheckpointStore?.let { store ->
                        runCatching { store.clear(conversationId) }
                    }
                }
                appendResultMessage(conversationId, result)
                val summary = describeResult(result)
                updateState(runId) { current ->
                    current.copy(
                        isRunning = false,
                        result = result,
                        lastSummary = summary
                    )
                }
                foregroundGuardJob?.cancel()
                foregroundGuard?.releaseAutoPause()
                foregroundGuardJob = null
                foregroundGuard = null
                foregroundPauseGuard = null
                runSlot.finish(runId)
                updateState(runId) { current ->
                    current.copy(paused = false, autoPaused = false, stepMode = false)
                }
            }
        }
    }

    /**
     * Appends a history row for runs that actually saw worksheet questions. Cancelled or
     * failed runs are kept too, so "上次只做到第 6 题" remains visible; runs with no homework
     * progress are ignored.
     */
    private suspend fun recordHomeworkHistory(
        runId: Long,
        conversationId: Long,
        task: String,
        startedAt: Long,
        result: AgentRunResult,
        progress: HomeworkProgressSnapshot?,
        answers: List<AnswerEntry>
    ) {
        val store = homeworkHistoryStore ?: return
        if (progress == null || progress.seenQuestionNumbers.isEmpty()) return
        val page = _state.value?.rainClassroomPage
        val gradeSubmitted = result.completed && page == RainClassroomPage.RESULT.label
        val status = when {
            gradeSubmitted -> HomeworkHistoryEntry.STATUS_SUBMITTED
            result.completed -> HomeworkHistoryEntry.STATUS_COMPLETED
            else -> result.reason.name
        }
        // Merge the last observation's ledger with per-event answers so an answer recorded
        // right before finish is still in the history.
        val mergedAnswers = (_state.value?.answers ?: emptyList()).fold(answers) { acc, entry ->
            AnswerLedger.merge(acc, entry)
        }
        runCatching {
            store.record(
                HomeworkHistoryEntry(
                    id = "run-$runId-${System.currentTimeMillis()}",
                    runId = runId,
                    conversationId = conversationId,
                    taskHint = task.take(60),
                    startedAt = startedAt,
                    finishedAt = System.currentTimeMillis(),
                    status = status,
                    page = page,
                    seenQuestionNumbers = progress.seenQuestionNumbers,
                    completedQuestionNumbers = progress.completedQuestionNumbers,
                    answers = mergedAnswers
                )
            )
        }
    }

    private suspend fun persistFinish(
        recordId: Long?,
        conversationId: Long,
        task: String,
        startedAt: Long,
        appPackage: String?,
        result: AgentRunResult,
        usage: TokenUsage
    ) {
        val state = _state.value
        // Task history labels this value as both “动作” and “N 步”; counting Decision/Outcome
        // events made one model round look like two steps and disagreed with result.steps.
        val actionCount = result.steps
        val plan = state?.events?.let { TaskTimeline.build(it) }
        val persistedStepTotal = plan?.stepCount?.takeIf { it > 0 } ?: actionCount
        val diagnosis = state?.let {
            PhoneRunDiagnostics.summarize(it.copy(isRunning = false, result = result))
        }
        val summary = buildString {
            append(result.message)
            state?.checkpoints?.lastOrNull()?.let {
                append("\n可回退点：第 ${it.stepNo} 步「${it.actionLabel}」")
            }
        }
        val currentState = state
        val executorDetail = currentState?.providerName?.takeIf { it.isNotBlank() }?.let { name ->
            buildString {
                append("执行模型：$name")
                currentState.providerModelName.takeIf { it.isNotBlank() }?.let { append(" · $it") }
            }
        }
        val diagnosisDetail = listOfNotNull(executorDetail, diagnosis?.detail)
            .joinToString("\n")
            .take(700)
            .ifBlank { null }
        runCatching {
            taskRecordRepository.add(
                TaskRecordEntity(
                    id = recordId ?: 0L,
                    title = task.take(40),
                    taskPrompt = task,
                    status = result.reason.name,
                    conversationId = conversationId,
                    actionCount = actionCount,
                    stepTotal = persistedStepTotal,
                    stepDone = plan?.doneCount ?: 0,
                    stepRetried = plan?.replannedCount ?: 0,
                    stepDegraded = plan?.degradedCount ?: 0,
                    stepFailed = plan?.failedCount ?: 0,
                    appPackage = appPackage,
                    totalTokens = usage.billedTokens,
                    summary = summary,
                    diagnosisLocation = diagnosis?.location,
                    diagnosisDetail = diagnosisDetail,
                    diagnosisSteps = diagnosis?.let(PhoneRunDiagnostics::timelineForRecord),
                    createdAt = startedAt,
                    finishedAt = System.currentTimeMillis()
                )
            )
        }
    }

    /** Structured diagnosis is stored in the task record's dedicated columns. */
    private fun recentDiagnosis(result: AgentRunResult): PhoneRunDiagnosis? =
        _state.value?.let {
            PhoneRunDiagnostics.summarize(it.copy(isRunning = false, result = result))
        }

    private suspend fun appendResultMessage(conversationId: Long, result: AgentRunResult) {
        val verification = _state.value?.events
            ?.filterIsInstance<AgentEvent.Verification>()
            ?.lastOrNull()
        runCatching {
            conversationRepository.addMessage(
                conversationId,
                ChatRole.ASSISTANT,
                buildString {
                    append("【手机任务】")
                    when {
                        result.reason == StopReason.NOT_FOUND -> append("未找到")
                        result.completed -> append("已完成")
                        else -> append("已停止")
                    }
                    append("（${result.reason.name}）\n")
                    append(result.message)
                    append("\n共执行 ${result.steps} 步。")
                    verification?.let { check ->
                        append("\n完成复核：${if (check.approved) "通过" else "未通过"}")
                        val evidence = listOf(check.providerName, check.modelName, check.feedback)
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .joinToString(" · ")
                        if (evidence.isNotEmpty()) append(" · $evidence")
                    }
                    if (!result.completed) {
                        recentDiagnosis(result)?.let { diagnosis ->
                            append("\n诊断：${diagnosis.location} — ${diagnosis.detail.take(300)}")
                        }
                    }
                    _state.value?.checkpoints?.lastOrNull()?.let { checkpoint ->
                        append("\n最近回退点：第 ${checkpoint.stepNo} 步「${checkpoint.actionLabel}」" +
                            (checkpoint.packageName?.let { "（$it）" } ?: "") +
                            "。如果结果不对，可在该页面尝试返回或撤销。")
                    }
                    if (result.reason == StopReason.CANCELLED) {
                        append("\n任务记录已保存。")
                    }
                }
            )
        }
    }

    private fun describeResult(result: AgentRunResult): String = when (result.reason) {
        StopReason.COMPLETED -> "任务完成：${result.message}"
        StopReason.NOT_FOUND -> "未找到：${result.message}"
        StopReason.BUDGET -> "已停止：${result.message}"
        StopReason.APPROVAL, StopReason.FORBIDDEN -> "安全拦截：${result.message}"
        StopReason.SECURE_WINDOW -> "安全暂停：${result.message}"
        StopReason.TIMEOUT -> "已超时：${result.message}"
        StopReason.NO_PROGRESS -> "没有进展：${result.message}"
        StopReason.NEEDS_USER -> "需要你操作：${result.message}"
        StopReason.MODEL_ERROR -> "模型错误：${result.message}"
        StopReason.DEVICE_ERROR -> "设备错误：${result.message}"
        StopReason.BUSY -> "无法开始：${result.message}"
        StopReason.CANCELLED -> "任务已停止"
        StopReason.VISION_REQUIRED -> "需要视觉能力：${result.message}"
    }

    private inline fun updateState(runId: Long, crossinline transform: (AgentRunState) -> AgentRunState) {
        _state.update { current ->
            if (current != null && current.runId == runId) transform(current) else current
        }
    }

    companion object {
        private const val RUNNING_STATUS = "RUNNING"
        private const val MAX_RETAINED_EVENTS = 200
    }
}


