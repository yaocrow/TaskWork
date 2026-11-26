package com.taskwork.core.di

import android.content.Context
import com.taskwork.agent.AgentRunCoordinator
import com.taskwork.agent.FileHomeworkCheckpointStore
import com.taskwork.agent.FileHomeworkHistoryStore
import com.taskwork.agent.FileMistakeBookStore
import com.taskwork.agent.TaskLimitSource
import com.taskwork.agent.TaskLimits
import com.taskwork.agent.TaskEvidenceStore
import com.taskwork.agent.VisionUploadPolicy
import com.taskwork.core.artifact.ArtifactStore
import com.taskwork.core.security.SecretCipher
import com.taskwork.core.security.AppLockController
import com.taskwork.core.document.DocumentAttachmentReader
import com.taskwork.ai.provider.AIProviderFactory
import com.taskwork.backup.BackupRepository
import com.taskwork.data.chat.ChatImageStore
import com.taskwork.data.local.AppDatabase
import com.taskwork.data.prefs.AppPreferences
import com.taskwork.data.prompts.PromptTemplateRepository
import com.taskwork.data.repository.ConversationRepository
import com.taskwork.data.repository.MemoryRepository
import com.taskwork.data.repository.ProviderRepository
import com.taskwork.data.repository.ScheduledTaskRepository
import com.taskwork.data.repository.SettingsRepository
import com.taskwork.data.repository.TaskRecordRepository
import com.taskwork.data.repository.UsageRepository
import com.taskwork.mcp.McpConnectionManager
import com.taskwork.mcp.McpServerRepository
import com.taskwork.mcp.McpToolExecutor
import com.taskwork.mcp.McpToolRegistry
import com.taskwork.phone.AccessibilityController
import com.taskwork.phone.vision.LocalOcrEngine
import com.taskwork.safety.SafetyGate
import com.taskwork.schedule.ScheduledTaskNotifier
import com.taskwork.schedule.ScheduledTaskRunner
import com.taskwork.schedule.ScheduledTaskScheduler
import com.taskwork.service.AgentTaskService
import com.taskwork.voice.SpeechOutput
import com.taskwork.voice.VoiceInputController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

/** Manual dependency container, created once in the Application. */
class AppContainer(context: Context) {

    private val database: AppDatabase = AppDatabase.build(context)

    /** Whether the Room file is actually opened through SQLCipher in this process. */
    val databaseEncryptionEnabled: Boolean = database.encryptionEnabled

    /** Durable token accounting; independent of the MCP/plugin lifecycle. */
    val usageRepository: UsageRepository = UsageRepository(database.usageDao())
    private val secretCipher: SecretCipher = SecretCipher()
    val preferences: AppPreferences = AppPreferences(context)

    /** Application-scoped background work; MCP warm-up must not die with a screen. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** PIN-gated UI lock and its background-timeout state machine. */
    val appLockController: AppLockController = AppLockController(preferences, appScope)

    /**
     * The interactive approval prompt is opt-in (default off): the user asked for the agent
     * to finish tasks without stopping for confirmation. Hard-forbidden actions (credentials,
     * system permission dialogs, factory reset) are still blocked regardless of this switch.
     */
    /**
     * PP-OCRv5 running on-device through ONNX Runtime. Models are bundled in assets, so this
     * works offline and no screen pixels ever leave the phone for OCR.
     */
    val ocrEngine: LocalOcrEngine = LocalOcrEngine(context.applicationContext)

    /** Local PDF/Office text extraction; scanned PDF pages reuse [ocrEngine]. */
    val documentReader: DocumentAttachmentReader =
        DocumentAttachmentReader(context.applicationContext, ocrEngine)

    /**
     * Offline speech input (bundled Vosk model) and system TTS. Both are application-scoped:
     * the speech model stays warm between screens and replies can be read aloud from any tab.
     */
    val voiceInput: VoiceInputController = VoiceInputController(context.applicationContext)
    val speechOutput: SpeechOutput = SpeechOutput(context.applicationContext)

    val accessibilityController: AccessibilityController = AccessibilityController(
        ocrRecognizer = ocrEngine,
        safetyGate = SafetyGate(
            requireHighRiskApproval = {
                try {
                    preferences.highRiskApprovalEnabled.first()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // If the preference cannot be read, fall back to the safer interactive
                    // behavior instead of silently auto-approving a payment or deletion.
                    true
                }
            }
        )
    )

    /**
     * Production vision policy: anything except OFF allows a screenshot to leave the device.
     * The per-step decision (on demand vs every step) is made by the agent loop.
     */
    val visionUploadPolicy: VisionUploadPolicy = VisionUploadPolicy {
        preferences.screenshotMode.first().allowsUpload
    }

    /** Reads the user-configured step/API/time caps once when a task starts. */
    val taskLimitSource: TaskLimitSource = TaskLimitSource {
        TaskLimits(
            maxSteps = settingsRepository.maxActions.first(),
            maxApiRequests = settingsRepository.maxApiRequests.first(),
            maxRunMs = settingsRepository.maxRunSeconds.first().toLong() * 1_000L
        )
    }

    /** Shared factory: one OkHttp connection pool for every provider. */
    val providerFactory: AIProviderFactory = AIProviderFactory.create()

    val modelDiscovery: com.taskwork.ai.provider.ModelDiscoveryService = providerFactory.modelDiscovery()

    val mcpServerRepository: McpServerRepository =
        McpServerRepository(database.mcpServerDao(), secretCipher)

    val mcpConnectionManager: McpConnectionManager = McpConnectionManager()

    val mcpToolRegistry: McpToolRegistry =
        McpToolRegistry(mcpServerRepository, mcpConnectionManager)

    val mcpToolExecutor: McpToolExecutor = McpToolExecutor(
        repository = mcpServerRepository,
        registry = mcpToolRegistry,
        connections = mcpConnectionManager,
        safetyGate = accessibilityController.safetyGate
    )

    /**
     * Warm enabled MCP connections once per process so the first agent turn does not pay the
     * full TLS/handshake/tools-list cost. Failures are intentionally silent: opening the app or
     * starting a task must never depend on a third-party plugin being reachable.
     */
    init {
        appScope.launch {
            runCatching { mcpToolRegistry.warmUpEnabled() }
        }
        appScope.launch {
            runCatching { usageRepository.prune() }
        }
    }
    val providerRepository: ProviderRepository =
        ProviderRepository(database.providerDao(), secretCipher)

    val conversationRepository: ConversationRepository =
        ConversationRepository(database.conversationDao())

    /** App-private copies of images selected for multimodal chat. */
    val chatImageStore: ChatImageStore = ChatImageStore(
        File(context.applicationContext.filesDir, "chat-images")
    )

    /**
     * Saved Agent outputs (Markdown reports, CSV tables, source files). Files live in the
     * app-private files dir rather than Room so they survive independently of conversations
     * and can be handed to the system through the FileProvider.
     */
    val artifactStore: ArtifactStore = ArtifactStore(
        File(context.applicationContext.filesDir, "artifacts")
    )

    val taskRecordRepository: TaskRecordRepository =
        TaskRecordRepository(database.taskRecordDao())

    /** Exact alarm + WorkManager projection for scheduled Agent runs. */
    val scheduledTaskScheduler: ScheduledTaskScheduler =
        ScheduledTaskScheduler(context.applicationContext)

    val scheduledTaskNotifier: ScheduledTaskNotifier =
        ScheduledTaskNotifier(context.applicationContext)

    val scheduledTaskRepository: ScheduledTaskRepository =
        ScheduledTaskRepository(
            database.scheduledTaskDao(),
            database.scheduledTaskRunDao(),
            scheduledTaskScheduler
        )

    val settingsRepository: SettingsRepository =
        SettingsRepository(preferences)

    /** Built-in and user-authored chat instructions shown in the composer template sheet. */
    val promptTemplateRepository: PromptTemplateRepository =
        PromptTemplateRepository(preferences)

    /** Local conversation export / restore. No network access and no secrets included. */
    val backupRepository: BackupRepository =
        BackupRepository(database, settingsRepository)

    /** User-managed long-term notes injected into chat and phone-agent prompts. */
    val memoryRepository: MemoryRepository =
        MemoryRepository(database.memoryDao(), preferences)

    /** Per-conversation homework checkpoints for resuming after a kill or interruption. */
    val homeworkCheckpointStore: FileHomeworkCheckpointStore = FileHomeworkCheckpointStore(
        File(context.applicationContext.filesDir, "homework-checkpoints")
    )

    /** Generic durable phone-run checkpoints shared with explicit same-task retries. */
    val runCheckpointStore: com.taskwork.agent.FileRunCheckpointStore =
        com.taskwork.agent.FileRunCheckpointStore(
            File(context.applicationContext.filesDir, "run-checkpoints")
        )

    /** Local 90-day homework history shown on the 作业 tab. */
    val homeworkHistoryStore: FileHomeworkHistoryStore = FileHomeworkHistoryStore(
        File(context.applicationContext.filesDir, "homework-history.json")
    )

    /** Local mistake book filled from graded result pages. */
    val mistakeBookStore: FileMistakeBookStore = FileMistakeBookStore(
        File(context.applicationContext.filesDir, "mistake-book.json")
    )
    /**
     * Application-scoped owner of the phone-control job. The foreground service is started
     * from here so the run survives leaving the chat screen.
     */
    val agentRunCoordinator: AgentRunCoordinator = AgentRunCoordinator(
        controller = accessibilityController,
        uploadPolicy = visionUploadPolicy,
        limitSource = taskLimitSource,
        conversationRepository = conversationRepository,
        taskRecordRepository = taskRecordRepository,
        usageRepository = usageRepository,
        toolModeSource = { preferences.agentToolMode.first() },
        screenshotModeSource = { preferences.screenshotMode.first() },
        ocrEnabledSource = { preferences.localOcrEnabled.first() },
        warmUpOcr = { ocrEngine.warmUp() },
        homeworkCheckpointStore = homeworkCheckpointStore,
        homeworkHistoryStore = homeworkHistoryStore,
        mistakeBookStore = mistakeBookStore,
        externalToolHost = mcpToolExecutor,
        memoryPrompt = { memoryRepository.promptBlock() },
        runCheckpointStore = runCheckpointStore,
        evidenceStore = TaskEvidenceStore(
            File(context.applicationContext.filesDir, "task-evidence")
        ),
        selfPackageName = context.packageName,
        onRunningChanged = { running ->
            if (running) AgentTaskService.start(context.applicationContext)
            else AgentTaskService.stop(context.applicationContext)
        }
    )

    /** Background entry point used by [com.taskwork.schedule.ScheduledTaskWorker]. */
    val scheduledTaskRunner: ScheduledTaskRunner = ScheduledTaskRunner(
        context = context.applicationContext,
        scheduledTaskRepository = scheduledTaskRepository,
        providerRepository = providerRepository,
        providerFactory = providerFactory,
        settingsRepository = settingsRepository,
        conversationRepository = conversationRepository,
        coordinator = agentRunCoordinator,
        notifier = scheduledTaskNotifier
    )
}
