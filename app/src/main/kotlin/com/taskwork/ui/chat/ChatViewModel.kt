package com.taskwork.ui.chat

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.agent.AgentEvent
import com.taskwork.agent.AnswerEntry
import com.taskwork.agent.AgentRunCoordinator
import com.taskwork.agent.TaskPlanSummary
import com.taskwork.agent.persistedTaskSummary
import com.taskwork.agent.FileHomeworkCheckpointStore
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderRoleResolver
import com.taskwork.ai.model.ResolvedProviderRoles
import com.taskwork.ai.network.ProviderException
import com.taskwork.ai.provider.AIProvider
import com.taskwork.ai.provider.AIProviderFactory
import com.taskwork.ai.provider.ChatHistoryWindow
import com.taskwork.ai.provider.ChatMessage
import com.taskwork.ai.provider.ChatRole
import com.taskwork.ai.provider.MultimodalRequest
import com.taskwork.ai.provider.ProviderStreamEvent
import com.taskwork.ai.provider.UsageSample
import com.taskwork.core.artifact.ArtifactDraftFactory
import com.taskwork.core.artifact.ArtifactFormats
import com.taskwork.core.artifact.ArtifactStore
import com.taskwork.core.document.DocumentAttachmentReader
import com.taskwork.core.document.DocumentExtraction
import com.taskwork.data.chat.ChatImageAttachment
import com.taskwork.data.chat.ChatImageStore
import com.taskwork.data.local.entity.ConversationEntity
import com.taskwork.data.local.entity.MessageEntity
import com.taskwork.data.local.entity.ScheduleRepeat
import com.taskwork.backup.BackupRepository
import com.taskwork.data.repository.ConversationRepository
import com.taskwork.data.repository.ConversationSearchHit
import com.taskwork.data.repository.MemoryRepository
import com.taskwork.data.prefs.AppPreferences
import com.taskwork.data.prompts.PromptTemplate
import com.taskwork.data.prompts.PromptTemplateCatalog
import com.taskwork.data.prompts.PromptTemplateRepository
import com.taskwork.data.repository.ProviderRepository
import com.taskwork.data.repository.ScheduledTaskRepository
import com.taskwork.data.repository.TaskRecordRepository
import com.taskwork.data.repository.UsageRepository
import com.taskwork.data.repository.UsageSource
import com.taskwork.agent.ChatAgent
import com.taskwork.agent.PhoneTaskIntent
import com.taskwork.phone.accessibility.AccessibilityStatus
import com.taskwork.voice.SpeakText
import com.taskwork.voice.SpeechOutput
import com.taskwork.voice.SpeechPlaybackState
import com.taskwork.voice.VoiceConversationPhase
import com.taskwork.voice.VoiceConversationSession
import com.taskwork.voice.VoiceConversationState
import com.taskwork.voice.VoiceInputController
import com.taskwork.voice.VoiceInputMode
import com.taskwork.voice.VoiceModelStatus
import com.taskwork.voice.VoicePhase
import com.taskwork.voice.VoiceUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A prepared transcript handed to the Android share sheet; it contains no API keys. */
data class ConversationShareRequest(
    val title: String,
    val markdown: String
)

/**
 * Everything needed to resume one user-confirmed phone task. The model may normalize [task],
 * but the preview and transcript must keep [displayText] as the user's own wording.
 */
data class PhoneTaskPreview(
    val task: String,
    val displayText: String,
    val referenceImage: ChatImageAttachment? = null,
    val appendUserMessage: Boolean = true,
    val restoreOnCancel: Boolean = false,
    val resumeSavedCheckpoint: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class ChatViewModel(
    private val appContext: Context,
    private val conversationRepository: ConversationRepository,
    private val providerRepository: ProviderRepository,
    private val providerFactory: AIProviderFactory,
    private val agentRunCoordinator: AgentRunCoordinator,
    private val usageRepository: UsageRepository,
    private val preferences: AppPreferences,
    private val promptTemplateRepository: PromptTemplateRepository,
    private val voiceInput: VoiceInputController,
    private val speechOutput: SpeechOutput,
    private val homeworkCheckpointStore: FileHomeworkCheckpointStore? = null,
    private val backupRepository: BackupRepository? = null,
    private val memoryRepository: MemoryRepository? = null,
    private val chatImageStore: ChatImageStore? = null,
    private val documentReader: DocumentAttachmentReader? = null,
    private val artifactStore: ArtifactStore? = null,
    private val taskRecordRepository: TaskRecordRepository? = null,
    private val scheduledTaskRepository: ScheduledTaskRepository? = null,
) : ViewModel() {

    val providers: StateFlow<List<ProviderConfig>> =
        providerRepository.observeProviders()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val selectedProviderId = MutableStateFlow<Long?>(null)
    private val conversationId = MutableStateFlow<Long?>(null)

    /**
     * Guards the "restore last conversation" startup against a resume request that already
     * picked a specific conversation: the explicit choice must win regardless of which
     * coroutine finishes first.
     */
    private val conversationLock = Any()
    private var explicitConversationSelected = false

    /**
     * The provider the UI should show as active: the user's explicit pick, otherwise the
     * provider flagged default, otherwise the first one configured.
     */
    val selectedProvider: StateFlow<ProviderConfig?> =
        combine(providers, selectedProviderId) { list, id ->
            list.firstOrNull { it.id == id }
                ?: list.firstOrNull { it.isDefault }
                ?: list.firstOrNull()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val input = MutableStateFlow("")

    /** Built-ins plus the user's saved instructions; safe to collect on the chat screen. */
    val promptTemplates: StateFlow<List<PromptTemplate>> =
        promptTemplateRepository.templates
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                PromptTemplateCatalog.builtIn
            )

    /** One image selected but not sent yet. It is already copied into app-private storage. */
    private val _pendingImage = MutableStateFlow<ChatImageAttachment?>(null)
    val pendingImage: StateFlow<ChatImageAttachment?> = _pendingImage

    private val _imageBusy = MutableStateFlow(false)
    val imageBusy: StateFlow<Boolean> = _imageBusy

    private val _documentBusy = MutableStateFlow(false)
    val documentBusy: StateFlow<Boolean> = _documentBusy

    // ---- voice --------------------------------------------------------------------------------

    val voiceState: StateFlow<VoiceUiState> = voiceInput.state
    val voiceModelStatus: StateFlow<VoiceModelStatus> = voiceInput.modelStatus
    val speechState: StateFlow<SpeechPlaybackState> = speechOutput.state
    val autoSpeakReplies: StateFlow<Boolean> = preferences.autoSpeakReplies
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val continuousVoiceEnabled: StateFlow<Boolean> = preferences.continuousVoiceEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val voiceConversationSession = VoiceConversationSession()
    private val _voiceConversation = MutableStateFlow(voiceConversationSession.state)
    val voiceConversation: StateFlow<VoiceConversationState> = _voiceConversation
    private var voiceChatVisible = false
    private var voiceRestartJob: Job? = null

    /** Text that was already in the composer when the microphone was pressed. */
    private var voiceBaseInput = ""

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    /** Single pending phone-task confirmation shared by every UI entry point. */
    private val _phonePreviewTask = MutableStateFlow<PhoneTaskPreview?>(null)
    val phonePreviewTask: StateFlow<PhoneTaskPreview?> = _phonePreviewTask

    private val _shareRequest = MutableStateFlow<ConversationShareRequest?>(null)
    val shareRequest: StateFlow<ConversationShareRequest?> = _shareRequest

    val conversations: StateFlow<List<ConversationEntity>> =
        conversationRepository.observeActiveConversations()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val archivedConversations: StateFlow<List<ConversationEntity>> =
        conversationRepository.observeArchivedConversations()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _historyQuery = MutableStateFlow("")
    val historyQuery: StateFlow<String> = _historyQuery

    private val _historyArchivedOnly = MutableStateFlow(false)
    val historyArchivedOnly: StateFlow<Boolean> = _historyArchivedOnly

    /**
     * Search runs locally only while the history panel is open, with a short debounce so
     * typing does not issue one SQLite scan per keystroke. Results are capped in the DAO.
     */
    val historySearchResults: StateFlow<List<ConversationSearchHit>> =
        combine(_historyQuery, _historyArchivedOnly) { query, archivedOnly ->
            query.trim() to archivedOnly
        }
            .debounce(160)
            .flatMapLatest { (query, archivedOnly) ->
                if (query.isBlank()) flowOf(emptyList())
                else conversationRepository.searchConversations(query, archivedOnly)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val messages: StateFlow<List<MessageEntity>> =
        conversationId
            .flatMapLatest { id ->
                if (id == null) flowOf(emptyList())
                else conversationRepository.observeMessages(id)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ---- phone task state ----------------------------------------------------------------------

    private val _isTaskRunning = MutableStateFlow(false)
    val isTaskRunning: StateFlow<Boolean> = _isTaskRunning

    private val _taskPaused = MutableStateFlow(false)
    val taskPaused: StateFlow<Boolean> = _taskPaused

    private val _taskStepMode = MutableStateFlow(false)
    val taskStepMode: StateFlow<Boolean> = _taskStepMode

    private val _taskStartedAt = MutableStateFlow<Long?>(null)
    val taskStartedAt: StateFlow<Long?> = _taskStartedAt

    private val _taskAnswers = MutableStateFlow<List<AnswerEntry>>(emptyList())
    val taskAnswers: StateFlow<List<AnswerEntry>> = _taskAnswers

    /** "雨课堂 · 作业答题页" badge while the current run is on a recognised page. */
    private val _taskRainClassroomPage = MutableStateFlow<String?>(null)
    val taskRainClassroomPage: StateFlow<String?> = _taskRainClassroomPage

    /** Local "已填/已选 x/y 题" hint for the current worksheet page. */
    private val _taskHomeworkAudit = MutableStateFlow<String?>(null)
    val taskHomeworkAudit: StateFlow<String?> = _taskHomeworkAudit

    /** Cross-screen "已见 x 题 · 完成 y" progress for the current run. */
    private val _taskHomeworkProgress = MutableStateFlow<String?>(null)
    val taskHomeworkProgress: StateFlow<String?> = _taskHomeworkProgress

    private val _taskEvents = MutableStateFlow<List<AgentEvent>>(emptyList())
    val taskEvents: StateFlow<List<AgentEvent>> = _taskEvents

    /**
     * Persisted record id for the live run. The task panel uses it only to read the newest
     * already-masked evidence frame for its preview; a missing id falls back to the designed
     * placeholder rather than showing an old task's screenshot.
     */
    private val _taskRecordId = MutableStateFlow<Long?>(null)
    val taskRecordId: StateFlow<Long?> = _taskRecordId

    /**
     * Compact task statistics persisted on the latest task record for this conversation.
     * The event rows are process-local; after a restart this is what lets the chat keep
     * the `共 N 步 · 完成…` line instead of falling back to the companion bar.
     */
    val savedTaskSummary: StateFlow<TaskPlanSummary?> =
        conversationId
            .flatMapLatest { id ->
                val repository = taskRecordRepository
                if (id == null || repository == null) {
                    flowOf(null)
                } else {
                    repository.observeLatestForConversation(id).map { record ->
                        record?.let {
                            persistedTaskSummary(
                                stepTotal = it.stepTotal,
                                stepDone = it.stepDone,
                                stepRetried = it.stepRetried,
                                stepDegraded = it.stepDegraded,
                                stepFailed = it.stepFailed,
                                completed = it.status == "COMPLETED"
                            )
                        }
                    }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Incremental assistant text while a reply is arriving; null when not generating. */
    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply

    /**
     * While a partially received answer is being resumed, this names the message row that
     * should be hidden from the transcript and replaced by the live streaming bubble.
     */
    private val _continuationSourceId = MutableStateFlow<Long?>(null)
    val continuationSourceId: StateFlow<Long?> = _continuationSourceId

    /** The last assistant row that ended because of a stop or network failure. */
    private val _interruptedMessageId = MutableStateFlow<Long?>(null)
    val interruptedMessageId: StateFlow<Long?> = _interruptedMessageId

    private var streamJob: Job? = null
    private var draftSaveJob: Job? = null
    private var voiceSpeechTimeoutJob: Job? = null

    /**
     * A text turn is currently waiting for [ChatAgent] to decide chat vs phone. The composer
     * stays usable but cannot start a second turn while the decision is in flight.
     */
    private val _isRouting = MutableStateFlow(false)
    val isRouting: StateFlow<Boolean> = _isRouting

    /** Text to restore if the user cancels while ChatAgent is still deciding. */
    private var routingDraft: String? = null

    init {
        // Surface microphone/model problems once, then clear them so a later retry can show
        // the same message again.
        viewModelScope.launch {
            voiceInput.state.collect { state ->
                if (state.phase == VoicePhase.ERROR && state.message.isNotBlank()) {
                    if (voiceConversationSession.state.active) {
                        voiceConversationSession.onError(state.message)
                        publishVoiceConversation()
                    }
                    _notice.value = state.message
                    voiceInput.clearError()
                }
            }
        }
        viewModelScope.launch {
            speechOutput.notice.collect { message ->
                if (!message.isNullOrBlank()) {
                    _notice.value = message
                    speechOutput.clearNotice()
                }
            }
        }
        // A failing TTS engine cannot invoke the end-of-utterance callback. Without this the
        // loop would sit in SPEAKING forever, so fail the session as soon as the engine says
        // it is unavailable.
        viewModelScope.launch {
            speechOutput.state.collect { state ->
                if (state == SpeechPlaybackState.UNAVAILABLE &&
                    voiceConversationSession.state.active &&
                    voiceConversationSession.state.phase == VoiceConversationPhase.SPEAKING
                ) {
                    voiceConversationSession.onError("系统朗读不可用，连续对话已暂停。")
                    publishVoiceConversation()
                }
            }
        }
        viewModelScope.launch {
            var previousEnabled: Boolean? = null
            preferences.continuousVoiceEnabled.collect { enabled ->
                // Starting a one-off loop from the chat chip is allowed even when the setting is
                // off. Only an actual on -> off change should tear an active loop down.
                if (previousEnabled == true && !enabled && voiceConversationSession.state.active) {
                    stopContinuousVoice(announce = false)
                }
                previousEnabled = enabled
            }
        }
    }

    init {
        // Restore the last conversation first, then attach to any run that is already alive.
        // Both live in one coroutine so the active run always wins over the saved id.
        viewModelScope.launch {
            try {
                val saved = preferences.lastConversationId.first()
                val active = agentRunCoordinator.state.value
                val savedExists = saved != null &&
                    conversationRepository.getConversation(saved) != null
                var draftToRestore: Long? = null
                synchronized(conversationLock) {
                    if (active == null && !explicitConversationSelected && savedExists) {
                        conversationId.value = saved
                        draftToRestore = saved
                    }
                }
                draftToRestore?.let { restoreDraft(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A missing/corrupt saved id should not prevent the chat from opening.
            }

            // The run outlives this ViewModel. When the chat screen is recreated, reattach to
            // the application-scoped state instead of showing "idle" while the phone is moving.
            var previousRunning = false
            agentRunCoordinator.state.collect { state ->
                if (state == null) {
                    _isTaskRunning.value = false
                    _taskRecordId.value = null
                    if (_notice.value == TaskStopNotice.STOPPING) {
                        _notice.value = TaskStopNotice.STOPPED
                    }
                    previousRunning = false
                    return@collect
                }
                _isTaskRunning.value = state.isRunning
                _taskPaused.value = state.isRunning && state.paused
                _taskStepMode.value = state.isRunning && state.stepMode
                _taskStartedAt.value = state.startedAt
                _taskAnswers.value = state.answers
                _taskRainClassroomPage.value = state.rainClassroomPage
                _taskHomeworkAudit.value = state.homeworkAudit
                _taskHomeworkProgress.value = state.homeworkProgress
                if (state.isRunning && conversationId.value == null) {
                    conversationId.value = state.conversationId
                }
                if (state.conversationId == conversationId.value) {
                    _taskRecordId.value = state.recordId
                    // The coordinator drops its event buffer when a run ends. Keep the last
                    // card in the chat so the completed beat and the step evidence stay
                    // visible; a new run or conversation explicitly clears it.
                    if (state.isRunning || state.events.isNotEmpty()) {
                        _taskEvents.value = state.events
                    }
                    if (previousRunning && !state.isRunning) {
                        state.lastSummary?.let { summary ->
                            val speak = runCatching { preferences.autoSpeakReplies.first() }
                                .getOrDefault(false)
                            if (speak) speechOutput.speak(summary)
                        }
                    }
                    if (!state.isRunning) {
                        val resolvedNotice = TaskStopNotice.resolveAfterEnd(_notice.value, state.lastSummary)
                        if (resolvedNotice != _notice.value) _notice.value = resolvedNotice
                    }
                }
                previousRunning = state.isRunning
            }
        }

        viewModelScope.launch {
            conversationId.collect { id ->
                runCatching { preferences.setLastConversationId(id) }
            }
        }
    }
    fun selectProvider(id: Long?) {
        selectedProviderId.value = id
    }

    fun updateInput(text: String) {
        input.value = text
        scheduleDraftSave()
    }

    /** Called when the composer leaves the screen or the app goes to background. */
    fun persistDraftNow() {
        saveDraftNow(conversationId.value, input.value)
    }

    /**
     * Stores the composer per conversation after a short idle period. Typing "你好" would
     * otherwise write six DataStore records and wake the disk on every character.
     */
    private fun scheduleDraftSave() {
        val id = conversationId.value
        val text = input.value
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch {
            delay(350)
            runCatching { preferences.setChatDraft(id, text) }
        }
    }

    private suspend fun restoreDraft(id: Long?) {
        if (input.value.isNotBlank()) return
        val draft = runCatching { preferences.chatDraft(id) }.getOrDefault("")
        // The DataStore read is asynchronous: the user may already have started typing.
        // Re-check immediately before writing so a late draft can never clobber new input.
        if (draft.isNotBlank() && conversationId.value == id && input.value.isBlank()) {
            input.value = draft
        }
    }

    private fun saveDraftNow(id: Long?, text: String) {
        draftSaveJob?.cancel()
        viewModelScope.launch {
            runCatching { preferences.setChatDraft(id, text) }
        }
    }

    /**
     * Imports text shared from another Android app into the composer. Existing drafts are
     * preserved and the shared content is never sent automatically.
     */
    fun importSharedText(text: String, subject: String? = null) {
        val clean = com.taskwork.core.share.SharedTextRules.clean(text) ?: return
        input.value = com.taskwork.core.share.SharedTextRules.mergeDraft(input.value, clean)
        scheduleDraftSave()
        _notice.value = if (subject.isNullOrBlank()) {
            "已导入分享内容，补充你的要求后点发送。"
        } else {
            "已导入「${subject.take(40)}」，补充要求后点发送。"
        }
    }
    /**
     * Copies a photo-picker URI into app-private storage and holds it for the next message.
     * The model capability check happens twice: here for immediate feedback and again in send()
     * in case the user switches to a text-only provider before tapping send.
     */
    fun attachImage(uri: Uri, resolver: ContentResolver) {
        if (_imageBusy.value || _documentBusy.value) return
        if (_isTaskRunning.value || agentRunCoordinator.state.value?.isRunning == true) {
            _notice.value = "手机任务正在运行，结束后再添加图片。"
            return
        }
        if (_streamingReply.value != null) {
            _notice.value = "请先停止当前回复，再添加图片。"
            return
        }
        val store = chatImageStore
        if (store == null) {
            _notice.value = "图片附件功能当前不可用。"
            return
        }
        _imageBusy.value = true
        viewModelScope.launch {
            try {
                // A share intent can arrive before this screen's provider flow has emitted
                // its first snapshot. Wait briefly instead of rejecting a valid image.
                val config = awaitSelectedConfig()
                if (config == null) {
                    _notice.value = "还没有可用的模型供应商，请先在「设置」中添加。"
                    return@launch
                }
                if (!config.capabilities.supportsVision) {
                    _notice.value = "当前模型未开启视觉能力，请先在「设置」里更换支持图片的模型。"
                    return@launch
                }
                val imported = store.importImage(resolver, uri)
                val previous = _pendingImage.value
                _pendingImage.value = imported
                if (previous != null && previous.path != imported.path) {
                    store.delete(previous.path)
                }
                _notice.value = "图片已附加，发送时会随消息一起上传给模型。"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "添加图片失败：${e.message ?: "未知错误"}"
            } finally {
                _imageBusy.value = false
            }
        }
    }

    private suspend fun awaitSelectedConfig(): ProviderConfig? {
        if (providers.value.isEmpty()) {
            withTimeoutOrNull(PROVIDER_LOAD_TIMEOUT_MS) {
                providers.first { it.isNotEmpty() }
            }
        }
        return activeConfig()
    }

    fun clearPendingImage() {
        val removed = _pendingImage.value
        _pendingImage.value = null
        if (removed != null) {
            viewModelScope.launch { chatImageStore?.delete(removed.path) }
        }
    }

    /**
     * Imports a user-picked PDF, Word/PowerPoint/Excel document, or plain-text/code file into
     * the draft. Parsing is local and only becomes model input when the user sends; no storage
     * permission, upload or background indexing is involved. PDF scan pages fall back to the
     * bundled offline OCR engine.
     */
    fun importDocumentFile(uri: Uri, resolver: ContentResolver) {
        if (_isTaskRunning.value || agentRunCoordinator.state.value?.isRunning == true) {
            _notice.value = "手机任务正在运行，结束后再导入文件。"
            return
        }
        if (_streamingReply.value != null) {
            _notice.value = "请先停止当前回复，再导入文件。"
            return
        }
        if (_documentBusy.value) return
        val reader = documentReader ?: run {
            _notice.value = "文档导入功能当前不可用。"
            return
        }
        _documentBusy.value = true
        _notice.value = "正在读取文件…"
        viewModelScope.launch {
            try {
                val extracted: DocumentExtraction = withContext(Dispatchers.IO) {
                    reader.read(uri, resolver) { progress -> _notice.value = progress }
                }
                val clipped = extracted.text.take(MAX_DOCUMENT_ATTACHMENT_CHARS)
                val truncated = clipped.length < extracted.text.length
                val block = buildString {
                    append("【本地文档：${extracted.name} · ${extracted.format}】")
                    if (extracted.note.isNotBlank()) append("\n").append(extracted.note)
                    append("\n\n")
                    if (extracted.codeLike) append("```\n")
                    append(clipped.trimEnd())
                    if (extracted.codeLike) append("\n```")
                    if (truncated) {
                        append("\n（文档较长，仅导入前 $MAX_DOCUMENT_ATTACHMENT_CHARS 字。）")
                    }
                }
                val merged = com.taskwork.core.share.SharedTextRules.mergeDraft(input.value, block)
                    .take(AppPreferences.MAX_CHAT_DRAFT_CHARS)
                input.value = merged
                scheduleDraftSave()
                _notice.value = if (truncated) {
                    "已解析「${extracted.name}」（${extracted.format}），导入前 $MAX_DOCUMENT_ATTACHMENT_CHARS 字。"
                } else {
                    "已解析「${extracted.name}」（${extracted.format}，${extracted.text.length} 字），发送前可继续补充要求。"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "导入文件失败：${e.message ?: "无法读取这个文件"}"
            } finally {
                _documentBusy.value = false
            }
        }
    }

    /**
     * Inserts a reusable instruction without sending it. Existing composer text is kept after
     * the template so the user can add their own question or paste the material to process.
     */
    fun applyPromptTemplate(template: PromptTemplate) {
        val instruction = template.prompt.trim()
        val current = input.value.trim()
        val merged = when {
            current.isBlank() -> instruction
            current.contains(instruction) -> current
            else -> "$instruction\n\n$current"
        }.take(AppPreferences.MAX_CHAT_DRAFT_CHARS)
        input.value = merged
        scheduleDraftSave()
        _notice.value = "已插入「${template.title}」，补充内容后发送。"
    }

    fun createPromptTemplate(title: String, prompt: String) {
        viewModelScope.launch {
            promptTemplateRepository.add(title, prompt).fold(
                onSuccess = { _notice.value = "已保存模板「${it.title}」" },
                onFailure = { _notice.value = "保存模板失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    /**
     * Turns a completed phone task into a reusable prompt. The prompt keeps the original
     * instruction (including the 手机任务 prefix) so applying it later still routes to the
     * phone agent; the title only takes the first clause and gets a numeric suffix on clash.
     */
    fun savePhoneTaskAsTemplate(taskText: String) {
        val prompt = PhoneTaskReuse.templatePrompt(taskText)
        if (prompt.isBlank()) {
            _notice.value = "没有可保存的任务指令。"
            return
        }
        val title = PhoneTaskReuse.templateTitle(
            taskText = prompt,
            existingTitles = promptTemplates.value.map { it.title }
        )
        createPromptTemplate(title, prompt)
    }

    fun updatePromptTemplate(id: String, title: String, prompt: String) {
        viewModelScope.launch {
            promptTemplateRepository.update(id, title, prompt).fold(
                onSuccess = { _notice.value = "模板已更新" },
                onFailure = { _notice.value = "更新模板失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    fun deletePromptTemplate(id: String, title: String) {
        viewModelScope.launch {
            promptTemplateRepository.delete(id).fold(
                onSuccess = { _notice.value = "已删除模板「$title」" },
                onFailure = { _notice.value = "删除模板失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    private fun discardPendingImage() {
        val removed = _pendingImage.value
        _pendingImage.value = null
        if (removed != null) {
            viewModelScope.launch { chatImageStore?.delete(removed.path) }
        }
    }

    // ---- voice ---------------------------------------------------------------------------------

    private fun publishVoiceConversation() {
        _voiceConversation.value = voiceConversationSession.state
    }

    /** The chat screen tells the loop whether it is actually on screen before auto-listening. */
    fun onChatVisible() {
        voiceChatVisible = true
    }

    /** Leaving the screen (or backgrounding the app) must not leave the microphone open. */
    fun onChatHidden() {
        voiceChatVisible = false
        if (voiceConversationSession.state.active) stopContinuousVoice(announce = false)
    }

    /** Pressing the microphone while it is already active stops the current utterance. */
    fun toggleVoiceInput() {
        when (voiceState.value.phase) {
            VoicePhase.LISTENING -> voiceInput.stop()
            VoicePhase.PREPARING -> cancelVoiceInput()
            else -> startVoiceInput()
        }
    }

    /** One-shot dictation. If "continuous voice" is enabled in settings this becomes a loop. */
    fun startVoiceInput() {
        startVoiceInputWith(continuousRequested = null)
    }

    /** Explicit "连续语音" entry: always starts a hands-free loop for this session. */
    fun startContinuousVoice() {
        startVoiceInputWith(continuousRequested = true)
    }

    private fun startVoiceInputWith(continuousRequested: Boolean?) {
        if (_documentBusy.value) {
            _notice.value = "正在解析文档，完成后再使用语音输入。"
            return
        }
        if (_isTaskRunning.value) {
            _notice.value = "手机任务正在运行，结束后再使用语音输入。"
            return
        }
        if (_streamingReply.value != null) {
            _notice.value = "正在生成回复，等回复结束后再说话。"
            return
        }
        if (voiceInput.state.value.active) return
        voiceRestartJob?.cancel()
        voiceSpeechTimeoutJob?.cancel()
        speechOutput.stop()
        val existing = input.value.trimEnd()
        voiceBaseInput = if (existing.isEmpty()) "" else "$existing "
        viewModelScope.launch {
            val mode = runCatching { preferences.voiceInputMode.first() }
                .getOrDefault(VoiceInputMode.AUTO)
            val continuous = continuousRequested ?: runCatching {
                preferences.continuousVoiceEnabled.first()
            }.getOrDefault(false)
            if (continuous) {
                voiceConversationSession.start()
                publishVoiceConversation()
            }
            launchVoiceEngine(mode)
        }
    }

    private fun launchVoiceEngine(mode: VoiceInputMode) {
        voiceInput.start(
            requested = mode,
            onPartial = { partial ->
                input.value = (voiceBaseInput + partial).trimStart()
            },
            onFinal = { text -> handleVoiceFinal(text) }
        )
    }

    private fun handleVoiceFinal(text: String) {
        if (voiceConversationSession.state.active) {
            val shouldSend = voiceConversationSession.onFinal(text)
            publishVoiceConversation()
            if (text.isBlank()) {
                input.value = voiceBaseInput.trimEnd()
                _notice.value = voiceConversationSession.state.message
                scheduleDraftSave()
                if (voiceConversationSession.state.phase == VoiceConversationPhase.LISTENING) {
                    scheduleVoiceRestart(delayMs = 700)
                }
                return
            }
            if (!shouldSend) return
            input.value = (voiceBaseInput + text).trim()
            _notice.value = null
            val started = sendInternal()
            if (!started) {
                voiceConversationSession.onError(
                    _notice.value ?: "消息没有发送成功，连续对话已暂停。"
                )
                publishVoiceConversation()
            } else if (voiceConversationSession.state.active) {
                // The original composer text was consumed by this turn. Later turns must
                // start from an empty base, otherwise every utterance would re-send it.
                voiceBaseInput = ""
            }
            return
        }
        if (text.isBlank()) {
            input.value = voiceBaseInput.trimEnd()
            _notice.value = "没有识别到语音，请再说一次，或改用键盘输入。"
        } else {
            input.value = (voiceBaseInput + text).trim()
            _notice.value = null
        }
        scheduleDraftSave()
    }

    /**
     * Opens the microphone again after the spoken reply finishes. The short delay lets the
     * TTS engine release the audio route; a still-running stream is given one more grace
     * period instead of starting a turn before the transcript is persisted.
     */
    private fun scheduleVoiceRestart(delayMs: Long = 320) {
        if (!voiceConversationSession.state.active) return
        voiceRestartJob?.cancel()
        voiceRestartJob = viewModelScope.launch {
            delay(delayMs)
            if (!voiceConversationSession.state.active || !voiceChatVisible) return@launch
            if (voiceInput.state.value.active) return@launch
            if (_streamingReply.value != null || _isTaskRunning.value) {
                delay(900)
            }
            if (!voiceConversationSession.state.active || !voiceChatVisible) return@launch
            if (voiceInput.state.value.active ||
                _streamingReply.value != null ||
                _isTaskRunning.value
            ) {
                return@launch
            }
            val mode = runCatching { preferences.voiceInputMode.first() }
                .getOrDefault(VoiceInputMode.AUTO)
            launchVoiceEngine(mode)
        }
    }

    private fun failVoiceTurn(message: String) {
        if (voiceConversationSession.state.active &&
            voiceConversationSession.state.phase == VoiceConversationPhase.THINKING
        ) {
            voiceConversationSession.onError(message)
            publishVoiceConversation()
        }
    }

    /**
     * The system TTS service can accept an utterance and then never report completion (for
     * example when its process is killed). A long reply is capped to about 600 characters,
     * so three minutes is already generous; past that the loop is resumed as an error instead
     * of waiting forever.
     */
    private fun armSpeechTimeout() {
        voiceSpeechTimeoutJob?.cancel()
        voiceSpeechTimeoutJob = viewModelScope.launch {
            delay(180_000)
            if (voiceConversationSession.state.active &&
                voiceConversationSession.state.phase == VoiceConversationPhase.SPEAKING
            ) {
                voiceConversationSession.onError("朗读超时，连续对话已暂停。")
                publishVoiceConversation()
                _notice.value = voiceConversationSession.state.message
                speechOutput.stop()
            }
        }
    }

    private fun onContinuousPlaybackFinished(success: Boolean) {
        if (!voiceConversationSession.state.active ||
            voiceConversationSession.state.phase != VoiceConversationPhase.SPEAKING
        ) {
            return
        }
        val shouldResume = voiceConversationSession.onPlaybackFinished(success)
        voiceSpeechTimeoutJob?.cancel()
        publishVoiceConversation()
        if (!shouldResume) {
            _notice.value = voiceConversationSession.state.message
            return
        }
        scheduleVoiceRestart()
    }

    /** Stops the hands-free loop, the microphone and any reply that is currently being read. */
    fun stopContinuousVoice(announce: Boolean = true) {
        voiceRestartJob?.cancel()
        voiceSpeechTimeoutJob?.cancel()
        voiceInput.cancel()
        speechOutput.stop()
        val wasListening = voiceConversationSession.state.listening
        if (voiceConversationSession.state.active) {
            if (wasListening) {
                input.value = voiceBaseInput.trimEnd()
                scheduleDraftSave()
            }
            voiceConversationSession.stop()
            publishVoiceConversation()
        }
        if (announce) _notice.value = "已结束连续对话。"
    }

    fun cancelVoiceInput() {
        if (voiceConversationSession.state.active) {
            stopContinuousVoice()
            return
        }
        voiceInput.cancel()
        input.value = voiceBaseInput.trimEnd()
        scheduleDraftSave()
    }

    fun onMicPermissionDenied() {
        if (voiceConversationSession.state.active) {
            voiceConversationSession.onError("没有麦克风权限，连续对话已暂停。")
            publishVoiceConversation()
        }
        _notice.value = "没有麦克风权限。请在系统设置 → 应用 → TaskWork → 权限中允许录音。"
    }

    fun speakMessage(text: String) {
        if (voiceConversationSession.state.active) stopContinuousVoice(announce = false)
        speechOutput.stop()
        speechOutput.speak(text)
    }

    fun stopSpeaking() {
        if (voiceConversationSession.state.active) stopContinuousVoice(announce = false)
        speechOutput.stop()
    }

    /**
     * Exports one conversation to the document the user picked. The write happens on the IO
     * dispatcher; a missing conversation or an unwritable document becomes a normal notice
     * instead of a crash.
     */
    fun exportConversationMarkdown(id: Long, resolver: ContentResolver, uri: Uri) {
        val repository = backupRepository ?: run {
            _notice.value = "导出功能不可用"
            return
        }
        viewModelScope.launch {
            val outcome = runCatching {
                val document = repository.exportConversationMarkdown(id)
                    ?: error("会话不存在或已被删除")
                withContext(Dispatchers.IO) {
                    val output = try {
                        resolver.openOutputStream(uri, "wt")
                    } catch (e: IllegalArgumentException) {
                        resolver.openOutputStream(uri, "w")
                    } ?: error("无法写入所选文件")
                    output.use { it.write(document.content.toByteArray(Charsets.UTF_8)) }
                }
                document
            }
            _notice.value = outcome.fold(
                onSuccess = { "已导出会话（${it.messages} 条消息）" },
                onFailure = { "导出失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    /** Saves a single message or another small text document chosen through SAF. */
    fun exportTextDocument(label: String, content: String, resolver: ContentResolver, uri: Uri) {
        viewModelScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    val output = try {
                        resolver.openOutputStream(uri, "wt")
                    } catch (e: IllegalArgumentException) {
                        resolver.openOutputStream(uri, "w")
                    } ?: error("无法写入所选文件")
                    output.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                }
            }
            _notice.value = outcome.fold(
                onSuccess = { "已保存$label" },
                onFailure = { "保存失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    /**
     * Turns one chat message into a durable artifact. The factory decides the suffix
     * (single code fence -> source file, Markdown table -> CSV, otherwise Markdown) and the
     * store writes it into the app-private library; no storage permission is involved.
     */
    fun saveMessageArtifact(role: String, content: String) {
        val store = artifactStore ?: run {
            _notice.value = "产物库当前不可用"
            return
        }
        if (content.isBlank()) {
            _notice.value = "这条消息没有可保存的内容"
            return
        }
        if (content.length > ArtifactFormats.MAX_CHARS) {
            _notice.value = "消息超过 ${ArtifactFormats.MAX_CHARS} 字，暂时无法存入产物库"
            return
        }
        viewModelScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    val draft = ArtifactDraftFactory.fromMessage(content, role)
                    store.save(draft.baseName, draft.extension, draft.content)
                }
            }
            _notice.value = outcome.fold(
                onSuccess = {
                    "已存入产物库：${it.fileName}（${it.kind.label}）。可在「设置 → 文件产物」中管理。"
                },
                onFailure = { "存入产物库失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    /**
     * Builds one conversation's Markdown and hands it to the share sheet through [shareRequest].
     * The UI opens the system chooser; this class never starts an Activity itself.
     */
    fun shareConversation(id: Long, title: String) {
        val repository = backupRepository ?: run {
            _notice.value = "分享功能不可用"
            return
        }
        _shareRequest.value = null
        viewModelScope.launch {
            val outcome = runCatching {
                repository.exportConversationMarkdown(id)
                    ?: error("会话不存在或已被删除")
            }
            outcome.fold(
                onSuccess = { document ->
                    if (document.content.length > MAX_SHARE_CHARS) {
                        // A huge EXTRA_TEXT can exceed the Binder transaction limit and crash
                        // the chooser; point the user at the file export path instead.
                        _notice.value = "会话太长，请用“导出 Markdown”保存后再分享"
                    } else {
                        _shareRequest.value = ConversationShareRequest(
                            title = title.ifBlank { "TaskWork 对话" },
                            markdown = document.content
                        )
                    }
                },
                onFailure = { _notice.value = "准备分享失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    fun clearShareRequest() {
        _shareRequest.value = null
    }

    fun clearNotice() {
        _notice.value = null
    }

    /** Starts a fresh conversation; the previous one stays in the database. */
    fun newConversation() {
        if (_documentBusy.value) {
            _notice.value = "文档还在解析，完成后再新建对话。"
            return
        }
        if (voiceConversationSession.state.active) stopContinuousVoice(announce = false)
        if (_streamingReply.value != null || _isTaskRunning.value) {
            _notice.value = "请先等待当前回复结束或停止任务。"
            return
        }
        val previousId = conversationId.value
        saveDraftNow(previousId, input.value)
        discardPendingImage()
        synchronized(conversationLock) {
            // A deliberate "new chat" must beat the asynchronous last-conversation restore,
            // including when this button is tapped immediately after process recreation.
            explicitConversationSelected = true
            conversationId.value = null
        }
        input.value = ""
        viewModelScope.launch { restoreDraft(null) }
        _taskEvents.value = emptyList()
        _taskRecordId.value = null
        _taskAnswers.value = emptyList()
        _taskRainClassroomPage.value = null
        _taskHomeworkAudit.value = null
        _taskHomeworkProgress.value = null
        _notice.value = null
    }

    /** Opens a stored conversation. Refuses while another conversation is being driven. */
    fun openConversation(id: Long) {
        if (_documentBusy.value) {
            _notice.value = "文档还在解析，完成后再切换对话。"
            return
        }
        if (voiceConversationSession.state.active) stopContinuousVoice(announce = false)
        if (id == conversationId.value) {
            synchronized(conversationLock) { explicitConversationSelected = true }
            return
        }
        if (_isTaskRunning.value || _streamingReply.value != null) {
            _notice.value = "当前有回复或手机任务在进行，结束后才能切换对话。"
            return
        }
        val previousId = conversationId.value
        saveDraftNow(previousId, input.value)
        discardPendingImage()
        synchronized(conversationLock) {
            // A user-visible history click must win over the asynchronous "last conversation"
            // restore in init.
            explicitConversationSelected = true
            conversationId.value = id
        }
        input.value = ""
        viewModelScope.launch { restoreDraft(id) }
        _taskEvents.value = emptyList()
        _taskRecordId.value = null
        _taskAnswers.value = emptyList()
        _taskRainClassroomPage.value = null
        _taskHomeworkAudit.value = null
        _taskHomeworkProgress.value = null
        _notice.value = null
    }

    fun deleteConversation(id: Long) {
        val run = agentRunCoordinator.state.value
        if (run?.isRunning == true && run.conversationId == id) {
            _notice.value = "该对话正在执行手机任务，停止任务后才能删除。"
            return
        }
        viewModelScope.launch {
            val attachmentPaths = runCatching {
                conversationRepository.getMessages(id).mapNotNull { it.attachmentPath }
            }.getOrDefault(emptyList())
            runCatching { conversationRepository.deleteConversation(id) }
            chatImageStore?.deleteAll(attachmentPaths)
            runCatching { preferences.clearChatDraft(id) }
            taskRecordRepository?.let { repo -> runCatching { repo.clearConversationLink(id) } }
            homeworkCheckpointStore?.let { store -> runCatching { store.clear(id) } }
            if (conversationId.value == id) {
                discardPendingImage()
                conversationId.value = null
                _interruptedMessageId.value = null
                _taskEvents.value = emptyList()
                _taskRecordId.value = null
                _taskAnswers.value = emptyList()
                _taskRainClassroomPage.value = null
                _taskHomeworkAudit.value = null
                _taskHomeworkProgress.value = null
                _notice.value = "对话已删除。"
            }
        }
    }

    /**
     * Removes one turn and every later turn. Deleting only a middle message would leave an
     * assistant reply answering a question that no longer exists, so the transcript always
     * forks from the deleted point. Attachment files for the removed range are cleaned too.
     */
    fun deleteMessageAndAfter(messageId: Long) {
        if (_isTaskRunning.value || agentRunCoordinator.state.value?.isRunning == true) {
            _notice.value = "手机任务正在运行，结束后再删除消息。"
            return
        }
        if (_streamingReply.value != null) {
            _notice.value = "请先停止当前回复，再删除消息。"
            return
        }
        val convoId = conversationId.value ?: return
        viewModelScope.launch {
            try {
                val entities = conversationRepository.getMessages(convoId)
                val index = entities.indexOfFirst { it.id == messageId }
                if (index < 0) {
                    _notice.value = "这条消息已经不存在，请刷新对话。"
                    return@launch
                }
                val target = entities[index]
                val removed = entities.drop(index)
                val attachmentPaths = removed.mapNotNull { it.attachmentPath }
                val deleted = conversationRepository.deleteMessageAndAfter(
                    conversationId = convoId,
                    messageId = messageId,
                    createdAt = target.createdAt
                )
                if (deleted) {
                    chatImageStore?.deleteAll(attachmentPaths)
                    val interrupted = _interruptedMessageId.value
                    if (interrupted != null && removed.any { it.id == interrupted }) {
                        _interruptedMessageId.value = null
                    }
                    _notice.value = "已删除 ${removed.size} 条消息。"
                } else {
                    _notice.value = "删除失败，消息可能已经发生变化。"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "删除消息失败：${e.message ?: "未知错误"}"
            }
        }
    }

    /**
     * Batch selection deletes exactly the chosen rows. This intentionally differs from
     * [deleteMessageAndAfter]: with several scattered selections a tail delete would remove
     * almost the whole transcript, which is not what the user selected.
     */
    fun deleteSelectedMessages(messageIds: Set<Long>) {
        if (messageIds.isEmpty()) return
        if (_isTaskRunning.value || agentRunCoordinator.state.value?.isRunning == true) {
            _notice.value = "手机任务正在运行，结束后再删除消息。"
            return
        }
        if (_streamingReply.value != null) {
            _notice.value = "请先停止当前回复，再删除消息。"
            return
        }
        val convoId = conversationId.value ?: return
        viewModelScope.launch {
            try {
                val entities = conversationRepository.getMessages(convoId)
                val selected = entities.filter { it.id in messageIds }
                if (selected.isEmpty()) {
                    _notice.value = "选中的消息已经不存在，请刷新对话。"
                    return@launch
                }
                val deleted = conversationRepository.deleteMessages(
                    conversationId = convoId,
                    ids = selected.map { it.id }
                )
                if (deleted > 0) {
                    val paths = selected.mapNotNull { it.attachmentPath }
                    val stillUsed = conversationRepository.getAttachmentPaths()
                    chatImageStore?.deleteAll(paths.filterNot { it in stillUsed })
                    val interrupted = _interruptedMessageId.value
                    if (interrupted != null && selected.any { it.id == interrupted }) {
                        _interruptedMessageId.value = null
                    }
                    _notice.value = "已删除 $deleted 条选中消息。"
                } else {
                    _notice.value = "删除失败，消息可能已经发生变化。"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "批量删除失败：${e.message ?: "未知错误"}"
            }
        }
    }

    fun renameConversation(id: Long, title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching { conversationRepository.renameConversation(id, trimmed.take(60)) }
        }
    }

    fun updateHistoryQuery(query: String) {
        _historyQuery.value = query.take(80)
    }

    fun setHistoryArchivedOnly(archivedOnly: Boolean) {
        _historyArchivedOnly.value = archivedOnly
    }

    fun clearHistorySearch() {
        _historyQuery.value = ""
    }

    fun setPinned(id: Long, pinned: Boolean) {
        viewModelScope.launch {
            runCatching { conversationRepository.setPinned(id, pinned) }
        }
    }

    fun setArchived(id: Long, archived: Boolean) {
        viewModelScope.launch {
            val result = runCatching { conversationRepository.setArchived(id, archived) }
            _notice.value = result.fold(
                onSuccess = {
                    if (archived) "对话已归档，可在「归档」中找回。"
                    else "已将对话移出归档。"
                },
                onFailure = { "整理对话失败：${it.message ?: "未知错误"}" }
            )
        }
    }
    // ---- chat ----------------------------------------------------------------------------------

    fun send() {
        // A manual send means the user is taking over from the hands-free loop. Stop the
        // microphone and any reply being read before starting this turn.
        if (voiceConversationSession.state.active) stopContinuousVoice(announce = false)
        sendInternal()
    }

    /**
     * The shared send path. Returns false only when the message was rejected before any
     * request started, so the voice loop can surface the same notice and stop cleanly.
     */
    private fun sendInternal(): Boolean {
        val text = input.value.trim()
        val pending = _pendingImage.value
        if (_documentBusy.value) {
            _notice.value = "文档还在解析，完成后再发送。"
            return false
        }
        if (text.isEmpty() && pending == null) return false
        if (_isTaskRunning.value || agentRunCoordinator.state.value?.isRunning == true) {
            _notice.value = "手机任务正在运行，请先停止它或在任务结束后再继续聊天。"
            return false
        }
        if (_streamingReply.value != null) {
            _notice.value = "请先停止当前回复，再发送新消息。"
            return false
        }
        if (_isRouting.value || streamJob?.isActive == true) {
            _notice.value = "上一条消息还在判断或生成，请稍候。"
            return false
        }

        val config = activeConfig()
        if (config == null) {
            _notice.value = "还没有可用的模型供应商，请先在「设置」中添加并填写 API Key。"
            return false
        }
        // A conversation keeps its latest user image for follow-up questions such as
        // "第二题是什么". That follow-up is still a vision turn, so it must obey the same
        // capability check and must not fail over to a text-only model.
        val hasImageContext = pending != null || conversationId.value?.let { id ->
            messages.value.any {
                it.conversationId == id &&
                    it.role == ChatRole.USER.name &&
                    !it.attachmentPath.isNullOrBlank()
            }
        } == true
        if (hasImageContext && !config.capabilities.supportsVision) {
            _notice.value = "当前模型不支持图片。请更换支持视觉的模型，或先移除图片。"
            return false
        }
        // Image turns use exactly one provider. A text failover could silently switch to a
        // model without vision and lose the attachment.
        val provider = if (hasImageContext) {
            providerFactory.single(config)
        } else {
            currentProvider()
        }
        if (provider == null) {
            _notice.value = "还没有可用的模型供应商，请先在「设置」中添加并填写 API Key。"
            return false
        }
        if (hasImageContext && provider.config.needsApiKey && !provider.config.hasApiKey) {
            _notice.value = "当前供应商没有 API Key，请先在「设置」中填写。"
            return false
        }

        // The old keyword gate is no longer the router. All text turns with an active
        // accessibility service go through ChatAgent below, which asks the model whether
        // this is a phone task. The local predicate is kept only for the disconnected
        // service hint: without a service there is nothing that could take over the phone.
        if (pending == null && !AccessibilityStatus.isReadyForTask(appContext) &&
            PhoneTaskIntent.looksLikePhoneTask(text)
        ) {
            _notice.value = "已识别为手机任务，但无障碍服务未连接，请先在「设置」中开启 TaskWork 无障碍服务。"
            return false
        }

        voiceInput.cancel()
        speechOutput.stop()
        _interruptedMessageId.value = null
        val outgoingText = text.ifBlank { "请查看这张图片。" }
        val draftId = conversationId.value
        draftSaveJob?.cancel()
        viewModelScope.launch { runCatching { preferences.clearChatDraft(draftId) } }
        input.value = ""
        _notice.value = null
        if (pending != null) _pendingImage.value = null

        // An image without any written instruction is a chat/vision turn, never a phone task.
        var routeAsAgent = text.isNotBlank() && AccessibilityStatus.isReadyForTask(appContext)
        routingDraft = text.takeIf { routeAsAgent }

        // An explicit "手机任务：" prefix is a deterministic takeover: the user already made
        // the chat-vs-phone decision, so no model routing may reclassify it. This also covers
        // a prefixed task with a reference image, which the strong-command bypass below skips.
        val explicitTask = if (routeAsAgent) PhoneTaskIntent.explicitPhoneTask(text) else null
        if (explicitTask != null) {
            routingDraft = null
            queuePhoneTaskPreview(
                task = explicitTask,
                displayText = text,
                referenceImage = pending,
                restoreOnCancel = true
            )
            return true
        }
        // A prefix whose body is empty or explicitly opts out is a chat turn, not a weak
        // phone hint. Drop the agent route before the model can reclassify it.
        if (PhoneTaskIntent.hasExplicitPhonePrefix(text)) {
            routeAsAgent = false
            routingDraft = null
        }

        // Strong, unambiguous device commands ("打开微信", "Open Settings...") do not need
        // a model round-trip before the confirmation sheet. Routing is the first place a
        // task used to lose 3-6 s, and there is no ambiguity for this narrow set. Anything
        // that is merely plausible still goes through ChatAgent below.
        if (routeAsAgent && pending == null &&
            PhoneTaskIntent.looksLikeStrongPhoneTask(text)
        ) {
            routingDraft = null
            queuePhoneTaskPreview(
                task = text,
                displayText = text,
                restoreOnCancel = true
            )
            return true
        }

        streamJob = viewModelScope.launch {
            try {
                if (routeAsAgent) {
                    _isRouting.value = true
                    val routeImages = pending
                        ?.let { attachment -> chatImageStore?.loadImageRef(attachment.path) }
                        ?.let(::listOf)
                        .orEmpty()
                    val decision = try {
                        val routerProvider = fastProviderFor(provider)
                        ChatAgent(routerProvider).decide(text, recentChatMessages(), routeImages)
                    } finally {
                        _isRouting.value = false
                    }
                    routingDraft = null
                    when (decision) {
                        is ChatAgent.Decision.Phone -> {
                            Log.i("TaskWorkRoute", "phone task=${decision.task}")
                            queuePhoneTaskPreview(
                                task = decision.task,
                                displayText = text,
                                referenceImage = pending,
                                restoreOnCancel = true
                            )
                            return@launch
                        }

                        is ChatAgent.Decision.Chat -> {
                            // The model is the primary router, but a small/local model can
                            // answer CHAT for an unambiguous device command. Only a narrow
                            // strong-signal set may override that, so a bare "搜索天气"
                            // still stays in chat instead of touching the phone.
                            if (PhoneTaskIntent.looksLikeStrongPhoneTask(text)) {
                                queuePhoneTaskPreview(
                                    task = text,
                                    displayText = text,
                                    referenceImage = pending,
                                    restoreOnCancel = true
                                )
                                return@launch
                            }
                        }

                        is ChatAgent.Decision.Undecided -> {
                            // The router is not allowed to swallow a clear device command.
                            // This is a failure fallback, not the primary routing rule.
                            if (PhoneTaskIntent.looksLikePhoneTask(text)) {
                                queuePhoneTaskPreview(
                                    task = text,
                                    displayText = text,
                                    referenceImage = pending,
                                    restoreOnCancel = true
                                )
                                return@launch
                            }
                        }
                    }
                }
                runChatTurn(outgoingText, config, provider, pending)
            } finally {
                _isRouting.value = false
                streamJob = null
            }
        }
        return true
    }

    /**
     * The model-backed decision is deliberately fed a short transcript. It is enough to
     * resolve follow-ups ("继续", "再点一下") without turning an ordinary turn into a full
     * history upload. Stored tool/progress rows are ignored.
     */
    private fun recentChatMessages(): List<ChatMessage> =
        messages.value.takeLast(6).mapNotNull { entity ->
            val role = runCatching { ChatRole.valueOf(entity.role) }.getOrNull()
                ?: return@mapNotNull null
            if (role != ChatRole.USER && role != ChatRole.ASSISTANT) return@mapNotNull null
            val content = entity.content.trim()
            if (content.isEmpty()) null else ChatMessage(role, content.take(800))
        }

    /**
     * Creates/uses the conversation, writes the user row, and streams the answer.
     *
     * Kept separate from [sendInternal] so the ChatAgent route can decide chat vs phone
     * before any message is committed. A phone decision must not leave a duplicate user
     * message in the transcript.
     */
    private suspend fun runChatTurn(
        outgoingText: String,
        config: ProviderConfig,
        provider: AIProvider,
        pending: ChatImageAttachment?
    ) {
        var convoId: Long? = null
        try {
            convoId = conversationId.value
            if (convoId == null) {
                convoId = conversationRepository.createConversation(
                    title = outgoingText.take(30).ifBlank { "图片对话" },
                    providerId = config.id,
                    modelName = config.modelName
                )
                conversationId.value = convoId
            }
            conversationRepository.addMessage(
                convoId,
                ChatRole.USER,
                outgoingText,
                attachmentPath = pending?.path
            )
            streamAssistantReply(convoId, config, provider)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProviderException) {
            _notice.value = "模型未响应：${e.message}"
            failVoiceTurn("模型未响应，连续对话已暂停。")
        } catch (e: Exception) {
            if (pending != null) _pendingImage.value = pending
            _notice.value = "请求失败：${e.message ?: "未知错误"}"
            failVoiceTurn("请求失败，连续对话已暂停。")
        }
    }

    /**
     * Resumes the last partially received answer. The assistant row is kept as a prefill
     * history message, and new tokens are appended to that same row instead of creating a
     * second, competing answer. Only available when the current provider supports streaming.
     */
    fun continueLastReply() {
        if (_isTaskRunning.value || agentRunCoordinator.state.value?.isRunning == true) {
            _notice.value = "手机任务正在运行，结束后再继续生成。"
            return
        }
        if (_streamingReply.value != null) {
            _notice.value = "请先停止当前回复，再继续生成。"
            return
        }
        val convoId = conversationId.value ?: run {
            _notice.value = "当前对话还没有可继续的回复。"
            return
        }
        val config = activeConfig() ?: run {
            _notice.value = "还没有可用的模型供应商，请先在「设置」中添加。"
            return
        }

        voiceInput.cancel()
        speechOutput.stop()
        _notice.value = null

        streamJob = viewModelScope.launch {
            try {
                val entities = conversationRepository.getMessages(convoId)
                val last = entities.lastOrNull()
                if (last?.role != ChatRole.ASSISTANT.name || last.content.isBlank()) {
                    _notice.value = "最后一条回复还没有可续写的内容。"
                    return@launch
                }
                if (entities.any {
                        it.role == ChatRole.USER.name && !it.attachmentPath.isNullOrBlank()
                    }
                ) {
                    _notice.value = "这条对话包含图片，暂不支持续写；请用「重试」重新生成完整回答。"
                    return@launch
                }
                val provider = currentProvider()
                if (provider == null) {
                    _notice.value = "还没有可用的模型供应商，请先在「设置」中添加。"
                    return@launch
                }
                if (!provider.config.capabilities.supportsStreaming) {
                    _notice.value = "当前模型不支持流式续写，请用「重试」重新生成完整回答。"
                    return@launch
                }
                if (config.needsApiKey && !config.hasApiKey) {
                    _notice.value = "当前供应商没有 API Key，请先在「设置」中填写。"
                    return@launch
                }
                streamAssistantReply(convoId, config, provider, continuation = last)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "继续生成失败：${e.message ?: "未知错误"}"
            } finally {
                streamJob = null
            }
        }
    }

    /**
     * Replaces any user turn and asks for a fresh answer. Everything after that turn is
     * removed first, so the transcript forks from that point instead of keeping a stale
     * answer or a later branch. Guarded like a normal send.
     */
    fun editUserMessageAndRegenerate(messageId: Long, newText: String) {
        if (_isTaskRunning.value || agentRunCoordinator.state.value?.isRunning == true) {
            _notice.value = "手机任务正在运行，结束后再编辑提问。"
            return
        }
        if (_streamingReply.value != null) {
            _notice.value = "请先停止当前回复，再编辑提问。"
            return
        }
        val convoId = conversationId.value ?: run {
            _notice.value = "当前对话还没有可编辑的提问。"
            return
        }
        val clean = com.taskwork.core.share.SharedTextRules.clean(newText)?.trim()
        if (clean.isNullOrBlank()) {
            _notice.value = "修改后的问题不能为空。"
            return
        }
        val config = activeConfig() ?: run {
            _notice.value = "还没有可用的模型供应商，请先在「设置」中添加。"
            return
        }

        voiceInput.cancel()
        speechOutput.stop()
        _notice.value = null
        _interruptedMessageId.value = null
        streamJob = viewModelScope.launch {
            try {
                val entities = conversationRepository.getMessages(convoId)
                val targetIndex = entities.indexOfFirst { it.id == messageId }
                if (targetIndex < 0) {
                    _notice.value = "只能编辑当前对话里的用户提问。"
                    return@launch
                }
                val target = entities[targetIndex]
                if (target.role != ChatRole.USER.name) {
                    _notice.value = "只能编辑当前对话里的用户提问。"
                    return@launch
                }
                // Only turns that survive the fork can require a vision model; a later image
                // is about to be deleted and must not force this branch onto a vision provider.
                val hasImageContext = entities.take(targetIndex + 1).any {
                    it.role == ChatRole.USER.name && !it.attachmentPath.isNullOrBlank()
                }
                if (hasImageContext && !config.capabilities.supportsVision) {
                    _notice.value = "这条对话包含图片，请先切换到支持视觉的模型。"
                    return@launch
                }
                val provider = if (hasImageContext) {
                    providerFactory.single(config)
                } else {
                    currentProvider()
                }
                if (provider == null) {
                    _notice.value = "还没有可用的模型供应商，请先在「设置」中添加。"
                    return@launch
                }
                if (config.needsApiKey && !config.hasApiKey) {
                    _notice.value = "当前供应商没有 API Key，请先在「设置」中填写。"
                    return@launch
                }
                val replaced = conversationRepository.replaceUserMessageAndDropAfter(
                    conversationId = convoId,
                    messageId = messageId,
                    createdAt = target.createdAt,
                    content = clean
                )
                if (!replaced) {
                    _notice.value = "这条提问已经发生变化，请重新打开对话后再试。"
                    return@launch
                }
                chatImageStore?.deleteAll(
                    entities.drop(targetIndex + 1).mapNotNull { it.attachmentPath }
                )
                // Editing a phone-task prompt used to bypass the router and ask the chat
                // model, which then denied that it could control the phone. Route an
                // unambiguous edited device command into the same confirmation state as a
                // normal send, without inserting the edited user row a second time.
                if (target.attachmentPath.isNullOrBlank() &&
                    AccessibilityStatus.isReadyForTask(appContext) &&
                    PhoneTaskIntent.looksLikeStrongPhoneTask(clean)
                ) {
                    queuePhoneTaskPreview(
                        task = clean,
                        displayText = clean,
                        appendUserMessage = false
                    )
                    return@launch
                }
                streamAssistantReply(convoId, config, provider)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "编辑并重发失败：${e.message ?: "未知错误"}"
            } finally {
                streamJob = null
            }
        }
    }

    /**
     * Replays the latest assistant turn without adding a duplicate user message. The last
     * assistant row is removed first so the transcript never shows two competing final
     * answers. If the last stored message is a user turn (for example the previous request
     * failed before any text arrived), this simply asks for the missing answer.
     */
    fun regenerateLastReply() {
        if (_isTaskRunning.value || agentRunCoordinator.state.value?.isRunning == true) {
            _notice.value = "手机任务正在运行，结束后再重新生成。"
            return
        }
        if (_streamingReply.value != null) {
            _notice.value = "请先停止当前回复，再重新生成。"
            return
        }
        val convoId = conversationId.value ?: run {
            _notice.value = "当前对话还没有可重新生成的回复。"
            return
        }
        val config = activeConfig() ?: run {
            _notice.value = "还没有可用的模型供应商，请先在「设置」中添加。"
            return
        }

        voiceInput.cancel()
        speechOutput.stop()
        _notice.value = null
        _interruptedMessageId.value = null

        streamJob = viewModelScope.launch {
            try {
                val entities = conversationRepository.getMessages(convoId)
                if (entities.isEmpty()) {
                    _notice.value = "当前对话还没有可重新生成的内容。"
                    return@launch
                }
                val hasImageContext = entities.any {
                    it.role == ChatRole.USER.name && !it.attachmentPath.isNullOrBlank()
                }
                if (hasImageContext && !config.capabilities.supportsVision) {
                    _notice.value = "这条对话包含图片，请先切换到支持视觉的模型。"
                    return@launch
                }
                val provider = if (hasImageContext) {
                    providerFactory.single(config)
                } else {
                    currentProvider()
                }
                if (provider == null) {
                    _notice.value = "还没有可用的模型供应商，请先在「设置」中添加。"
                    return@launch
                }
                if (config.needsApiKey && !config.hasApiKey) {
                    _notice.value = "当前供应商没有 API Key，请先在「设置」中填写。"
                    return@launch
                }
                // Remove only the last assistant reply. Earlier turns remain intact, and a
                // user turn at the end is kept so a failed request can be retried.
                val last = entities.lastOrNull()
                if (last?.role == ChatRole.ASSISTANT.name) {
                    conversationRepository.deleteMessage(last.id)
                }
                streamAssistantReply(convoId, config, provider)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "重新生成失败：${e.message ?: "未知错误"}"
            } finally {
                streamJob = null
            }
        }
    }

    /**
     * Runs one assistant turn for an existing user message. Shared by normal send and
     * "重新生成" so both paths use the same custom-instruction, memory, image, usage and
     * failure handling instead of drifting apart.
     */
    private suspend fun streamAssistantReply(
        convoId: Long,
        config: ProviderConfig,
        provider: AIProvider,
        continuation: MessageEntity? = null
    ) {
        val builder = StringBuilder(continuation?.content.orEmpty())
        val continuationStart = builder.length
        var streamUsage: UsageSample? = null
        // Show the combined text before the history/image reads so hiding the source row never
        // leaves a blank gap in the transcript.
        if (continuation != null) _streamingReply.value = builder.toString()
        _continuationSourceId.value = continuation?.id
        try {
            // Custom instructions are a chat-only system prompt; the phone agent has its own
            // safety-constrained prompt and must not inherit free-form user text.
            val customPrompt = runCatching { preferences.customSystemPrompt.first() }
                .getOrDefault("")
                .trim()
            // Long-term notes are reference data only. They are appended as a separate
            // system message after the user's own instructions.
            val memoryBlock = runCatching { memoryRepository?.promptBlock() }.getOrNull()
            val entities = conversationRepository.getMessages(convoId)
            val history = ChatHistoryWindow.take(
                buildList {
                    if (customPrompt.isNotEmpty()) {
                        add(ChatMessage(ChatRole.SYSTEM, customPrompt))
                    }
                    if (!memoryBlock.isNullOrBlank()) {
                        add(ChatMessage(ChatRole.SYSTEM, memoryBlock))
                    }
                    if (continuation != null) {
                        add(
                            ChatMessage(
                                ChatRole.SYSTEM,
                                "你上一条回答因中断只输出了一部分。请从断点处直接继续输出剩余内容，" +
                                    "不要重复前文，不要道歉，不要重述问题，也不要另起一个完整回答；" +
                                    "只输出新增内容。"
                            )
                        )
                    }
                    addAll(
                        entities.mapNotNull { entity ->
                            val role = runCatching { ChatRole.valueOf(entity.role) }.getOrNull()
                                ?: return@mapNotNull null
                            ChatMessage(role, entity.content)
                        }
                    )
                }
            )
            // Reuse the newest user image for follow-up questions such as "图中第二题是什么".
            // Older images stay on disk and in the transcript, but are not re-uploaded.
            val latestImagePath = entities.lastOrNull {
                it.role == ChatRole.USER.name && !it.attachmentPath.isNullOrBlank()
            }?.attachmentPath
            val images = listOfNotNull(latestImagePath?.let {
                chatImageStore?.loadImageRef(it)
            })
            if (latestImagePath != null && images.isEmpty()) {
                throw IllegalStateException("这条对话的图片文件已丢失，请重新附加图片后再发送。")
            }
            val activeProvider = if (images.isEmpty()) provider else providerFactory.single(config)
            if (images.isNotEmpty() && !activeProvider.config.capabilities.supportsVision) {
                throw IllegalStateException("当前模型不支持图片，请更换支持视觉的模型。")
            }

            _streamingReply.value = builder.toString()
            if (images.isNotEmpty()) {
                val reply = activeProvider.sendMultimodalMessage(
                    MultimodalRequest(messages = history, images = images)
                )
                builder.append(reply.text)
                _streamingReply.value = builder.toString()
                streamUsage = UsageSample(
                    providerName = reply.providerName.ifBlank { activeProvider.config.name },
                    modelName = reply.modelName.ifBlank { activeProvider.config.modelName },
                    usage = reply.usage
                )
            } else if (activeProvider.config.capabilities.supportsStreaming) {
                activeProvider.streamResponseWithUsage(history).collect { event ->
                    when (event) {
                        is ProviderStreamEvent.Text -> {
                            builder.append(event.text)
                            _streamingReply.value = builder.toString()
                        }

                        is ProviderStreamEvent.Usage -> streamUsage = event.sample
                    }
                }
            } else {
                val reply = activeProvider.sendMessage(history)
                builder.append(reply.text)
                _streamingReply.value = builder.toString()
                streamUsage = UsageSample(
                    providerName = reply.providerName
                        .ifBlank { activeProvider.config.name },
                    modelName = reply.modelName.ifBlank { activeProvider.config.modelName },
                    usage = reply.usage
                )
            }
            streamUsage?.let { recordChatUsage(it) }
            if (builder.isNotEmpty()) {
                val finalText = if (continuation != null) {
                    ContinuationText.merge(
                        continuation.content,
                        builder.toString().substring(continuationStart)
                    )
                } else {
                    builder.toString()
                }
                if (continuation != null) {
                    val updated = conversationRepository.updateMessageContent(
                        conversationId = convoId,
                        messageId = continuation.id,
                        content = finalText
                    )
                    // The row should still exist; if something removed it mid-stream, keep the
                    // completed text rather than silently dropping it.
                    if (!updated) {
                        conversationRepository.addMessage(
                            convoId,
                            ChatRole.ASSISTANT,
                            finalText
                        )
                    }
                } else {
                    conversationRepository.addMessage(convoId, ChatRole.ASSISTANT, finalText)
                }
                val speak = runCatching { preferences.autoSpeakReplies.first() }
                    .getOrDefault(false)
                val newText = if (continuation != null) {
                    finalText.substring(continuation.content.length)
                } else {
                    finalText
                }
                if (voiceConversationSession.state.active) {
                    // A continuous conversation always speaks the reply, even when the
                    // "auto speak" setting is off: the next turn depends on the user hearing it.
                    if (newText.isBlank() || SpeakText.plain(newText).isBlank()) {
                        voiceConversationSession.onReplyUnavailable()
                        publishVoiceConversation()
                    } else if (voiceConversationSession.onReplyReady()) {
                        publishVoiceConversation()
                        armSpeechTimeout()
                        speechOutput.speak(newText) { success ->
                            onContinuousPlaybackFinished(success)
                        }
                    }
                } else if (speak && newText.isNotBlank()) {
                    speechOutput.speak(newText)
                }
            } else if (voiceConversationSession.state.active) {
                voiceConversationSession.onReplyUnavailable("模型没有返回内容，连续对话已暂停。")
                publishVoiceConversation()
            }
            _interruptedMessageId.value = null
        } catch (e: CancellationException) {
            // "停止生成": keep whatever already arrived, then let cancellation through.
            _interruptedMessageId.value = saveInterruptedReply(convoId, continuation, builder)
            _notice.value = "已停止生成。"
            failVoiceTurn("已停止生成，连续对话已暂停。")
            throw e
        } catch (e: ProviderException) {
            _interruptedMessageId.value = saveInterruptedReply(convoId, continuation, builder)
            _notice.value = "模型未响应：${e.message}"
            failVoiceTurn("模型未响应，连续对话已暂停。")
        } catch (e: Exception) {
            _interruptedMessageId.value = saveInterruptedReply(convoId, continuation, builder)
            _notice.value = "请求失败：${e.message ?: "未知错误"}"
            failVoiceTurn("请求失败，连续对话已暂停。")
        } finally {
            _streamingReply.value = null
            _continuationSourceId.value = null
            streamJob = null
            // Safety net: a turn that never reached TTS must not leave the loop waiting.
            failVoiceTurn("本轮回复未能完成，连续对话已暂停。")
        }
    }

    /**
     * Persists a partial stream so a stopped or failed answer is not silently thrown away.
     * A resumed stream updates the original assistant row instead of creating a second answer.
     */
    private suspend fun saveInterruptedReply(
        convoId: Long,
        continuation: MessageEntity?,
        builder: StringBuilder
    ): Long? {
        if (builder.isEmpty()) return continuation?.id
        return withContext(NonCancellable) {
            if (continuation != null) {
                val addition = builder.toString().removePrefix(continuation.content)
                val finalText = ContinuationText.merge(continuation.content, addition)
                runCatching {
                    conversationRepository.updateMessageContent(
                        conversationId = convoId,
                        messageId = continuation.id,
                        content = finalText
                    )
                }
                continuation.id
            } else {
                runCatching {
                    conversationRepository.addMessage(
                        convoId,
                        ChatRole.ASSISTANT,
                        builder.toString()
                    )
                }.getOrNull()
            }
        }
    }

    /** Usage accounting is best-effort; the reply itself must never be lost to a DB failure. */
    private suspend fun recordChatUsage(sample: UsageSample) {
        try {
            usageRepository.record(sample, UsageSource.CHAT)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Ignore accounting failures.
        }
    }
    /** Cancels the in-flight reply; the socket is torn down by the streaming executor. */
    fun stopGeneration() {
        // If the user cancels while ChatAgent is still deciding, this is not a sent turn:
        // put the original text back so they can edit it instead of retyping from scratch.
        val restore = routingDraft.takeIf { _isRouting.value && input.value.isBlank() }
        streamJob?.cancel()
        streamJob = null
        _streamingReply.value = null
        routingDraft = null
        if (restore != null) input.value = restore
    }

    // ---- phone task -----------------------------------------------------------------------------

    /** Every interactive phone-task entry starts the run directly; no preview sheet. */
    fun requestPhoneTask(taskOverride: String? = null) {
        val task = taskOverride?.trim() ?: input.value.trim()
        queuePhoneTaskPreview(
            task = task,
            displayText = task,
            referenceImage = _pendingImage.value
        )
    }

    /** Re-runs a historical task and appends a fresh user bubble so the new run is traceable. */
    fun rerunPhoneTask(taskText: String) {
        queuePhoneTaskPreview(
            task = taskText,
            displayText = taskText,
            appendUserMessage = true
        )
    }

    /**
     * A recognized phone task now starts immediately. There is no "开始接管" confirmation
     * sheet any more: the router already decided this is a device task, and the user asked
     * for that action by sending the message. High-risk actions (pay/send/delete/...) still
     * pass through the existing safety gate before they execute.
     *
     * The method keeps its old name because typing, quick chips, retries and external
     * intents all funnel through it; only the final step changed from "show a preview" to
     * "start the run".
     */
    private fun queuePhoneTaskPreview(
        task: String,
        displayText: String,
        referenceImage: ChatImageAttachment? = null,
        appendUserMessage: Boolean = true,
        restoreOnCancel: Boolean = false,
        resumeSavedCheckpoint: Boolean = false
    ) {
        val clean = task.trim()
        if (clean.isEmpty()) {
            _notice.value = "请先在输入框写下要在手机上完成的任务，再发起手机操控。"
            return
        }
        viewModelScope.launch {
            launchPhoneTaskNow(
                task = clean,
                autoStarted = true,
                referenceImage = referenceImage,
                appendUserMessage = appendUserMessage,
                displayText = displayText.trim().ifBlank { clean },
                resumeSavedCheckpoint = resumeSavedCheckpoint
            )
        }
    }

    fun dismissPhoneTaskPreview() {
        val preview = _phonePreviewTask.value ?: return
        _phonePreviewTask.value = null
        if (preview.restoreOnCancel) {
            // A model-routed send already cleared the composer before proposing the preview.
            // Restore both text and attachment so cancelling never discards the user's draft.
            input.value = preview.displayText
            _pendingImage.value = preview.referenceImage
        }
    }

    fun confirmPhoneTask() {
        val preview = _phonePreviewTask.value ?: return
        _phonePreviewTask.value = null
        viewModelScope.launch {
            launchPhoneTaskNow(
                task = preview.task,
                referenceImage = preview.referenceImage,
                appendUserMessage = preview.appendUserMessage,
                displayText = preview.displayText,
                resumeSavedCheckpoint = preview.resumeSavedCheckpoint
            )
        }
    }

    /** Compatibility entry for existing callers; interactive launches still require confirmation. */
    fun launchPhoneTask(taskOverride: String? = null) {
        requestPhoneTask(taskOverride)
    }

    /** Opens a conversation and starts one phone task for trusted, non-interactive callers. */
    fun openConversationAndLaunch(
        conversationId: Long,
        task: String,
        resumeSavedCheckpoint: Boolean = false
    ) {
        openConversationAndPrepare(conversationId, task) { clean ->
            launchPhoneTaskNow(clean, resumeSavedCheckpoint = resumeSavedCheckpoint)
        }
    }

    /** Opens a conversation and presents the same confirmation used by typed and quick tasks. */
    fun openConversationAndPreview(
        conversationId: Long,
        task: String,
        resumeSavedCheckpoint: Boolean = false
    ) {
        openConversationAndPrepare(conversationId, task) { clean ->
            queuePhoneTaskPreview(
                task = clean,
                displayText = clean,
                resumeSavedCheckpoint = resumeSavedCheckpoint
            )
        }
    }

    private fun openConversationAndPrepare(
        conversationId: Long,
        task: String,
        action: suspend (String) -> Unit
    ) {
        val clean = task.trim()
        if (conversationId <= 0 && clean.isEmpty()) return
        viewModelScope.launch {
            if (_isTaskRunning.value || _streamingReply.value != null) {
                _notice.value = "当前有回复或手机任务在进行，结束后才能切换对话。"
                return@launch
            }
            if (conversationId > 0) {
                val exists = runCatching {
                    conversationRepository.getConversation(conversationId)
                }.getOrNull() != null
                if (!exists) {
                    _notice.value = "要打开的对话已不存在。"
                    return@launch
                }
                discardPendingImage()
                synchronized(conversationLock) {
                    explicitConversationSelected = true
                    this@ChatViewModel.conversationId.value = conversationId
                }
                _taskEvents.value = emptyList()
                _taskRecordId.value = null
                _taskAnswers.value = emptyList()
                _taskRainClassroomPage.value = null
                _taskHomeworkAudit.value = null
                _taskHomeworkProgress.value = null
                _notice.value = null
            } else if (clean.isNotEmpty()) {
                // Retrying a historical task that has no conversation must not append to a
                // different chat that happens to be open; start a fresh one first.
                newConversation()
            }
            if (clean.isNotEmpty()) action(clean)
        }
    }

    private suspend fun launchPhoneTaskNow(
        task: String,
        autoStarted: Boolean = false,
        referenceImage: ChatImageAttachment? = null,
        /** False when the edited user row already exists and must not be duplicated. */
        appendUserMessage: Boolean = true,
        /**
         * The user's own wording. [task] may be a normalized executable instruction from
         * ChatAgent (for example an implicit travel request expanded into a route query);
         * the transcript should still show what the user actually said.
         */
        displayText: String = task,
        /** Only an explicit “继续上次执行” entry sets this true. */
        resumeSavedCheckpoint: Boolean = false
    ) {
        if (_streamingReply.value != null) {
            _notice.value = "请先停止当前的模型回复，再发起手机任务。"
            return
        }
        if (!AccessibilityStatus.isReadyForTask(appContext)) {
            _notice.value = "无障碍服务未连接，请先在「设置」中开启 TaskWork 无障碍服务。"
            return
        }
        if (agentRunCoordinator.isRunning) {
            _notice.value = "已有手机操控任务在运行，请先停止它。"
            return
        }
        // Phone tasks use exactly the selected provider, not the chat failover chain. A
        // failover can silently switch to a text-only model or bill two requests for one
        // step, which would break vision and the local API budget.
        //
        // A retry from task history can reach this method before the provider flow has made
        // its first emission on a freshly created ViewModel. Waiting briefly for that first
        // snapshot avoids a false "没有可用的模型供应商" error on a configured device.
        val availableProviders = if (providers.value.isNotEmpty()) {
            providers.value
        } else {
            withTimeoutOrNull(PROVIDER_LOAD_TIMEOUT_MS) {
                providerRepository.observeProviders().first { it.isNotEmpty() }
            }.orEmpty()
        }
        val roles = phoneProviderRoles(availableProviders)
        val activeConfig = roles?.execution
            ?: availableProviders.firstOrNull { it.id == selectedProviderId.value }
            ?: availableProviders.firstOrNull { it.isDefault }
            ?: availableProviders.firstOrNull()
        val provider = activeConfig?.let { providerFactory.single(it) } ?: run {
            _notice.value = "还没有可用的模型供应商，请先在「设置」中添加并填写 API Key。"
            return
        }
        if (provider.config.needsApiKey && !provider.config.hasApiKey) {
            _notice.value = "当前供应商「${provider.config.name}」没有 API Key，请先在「设置」中填写。"
            return
        }
        val fastProvider = roles?.fast
            ?.takeIf { it.id != activeConfig.id && (!it.needsApiKey || it.hasApiKey) }
            ?.let { cfg -> providerFactory.single(cfg) }
        val verificationProvider = roles?.verification
            ?.takeIf { it.id != activeConfig.id && (!it.needsApiKey || it.hasApiKey) }
            ?.let { cfg -> providerFactory.single(cfg) }

        voiceInput.cancel()
        speechOutput.stop()
        if (voiceConversationSession.state.active) stopContinuousVoice(announce = false)
        // The attached image is part of the task when provided; keep the file so the user
        // message can show it and the coordinator can read it for the first decision.
        val referenceImageRef = referenceImage?.let { attachment ->
            chatImageStore?.loadImageRef(attachment.path)
        }
        if (referenceImage != null && referenceImageRef == null) {
            _notice.value = "无法读取附加图片，请重新选择后再发起手机任务。"
            _pendingImage.value = referenceImage
            return
        }
        if (referenceImage != null) _pendingImage.value = null else discardPendingImage()
        val clearedDraftId = conversationId.value
        draftSaveJob?.cancel()
        viewModelScope.launch { runCatching { preferences.clearChatDraft(clearedDraftId) } }
        input.value = ""
        _notice.value = null
        _taskEvents.value = emptyList()
        _taskRecordId.value = null
        _taskAnswers.value = emptyList()
        _taskRainClassroomPage.value = null
        _taskHomeworkAudit.value = null
        _taskHomeworkProgress.value = null

        val convoId = conversationId.value ?: conversationRepository.createConversation(
            title = displayText.take(30),
            providerId = activeConfig.id,
            modelName = activeConfig.modelName
        ).also { conversationId.value = it }
        if (appendUserMessage) {
            conversationRepository.addMessage(
                convoId,
                ChatRole.USER,
                displayText,
                attachmentPath = referenceImage?.path
            )
        }

        val started = agentRunCoordinator.start(
            task = task,
            conversationId = convoId,
            provider = provider,
            fastProvider = fastProvider,
            verificationProvider = verificationProvider,
            referenceImage = referenceImageRef,
            resumeSavedCheckpoint = resumeSavedCheckpoint
        )
        if (!started) {
            _notice.value = "已有手机操控任务在运行，本次未启动。"
        } else if (autoStarted) {
            _notice.value = "已自动接管手机执行：${task.take(24)}"
        }
    }

    /** User-initiated stop from the chat screen; the notification offers the same action. */
    fun stopTask() {
        agentRunCoordinator.stop()
        _notice.value = "正在停止任务…"
    }

    /**
     * Stores a future phone-agent run without touching the composer draft or creating a
     * conversation yet. The conversation and user prompt are created at execution time so a
     * schedule that is cancelled never leaves an empty chat behind. When a historical message
     * supplies its conversation id, later runs append to that conversation instead.
     */
    fun scheduleTask(
        prompt: String,
        triggerAt: Long,
        repeat: ScheduleRepeat,
        provider: ProviderConfig,
        conversationId: Long? = null
    ) {
        val clean = prompt.trim()
        if (clean.isEmpty()) {
            _notice.value = "请先写下要 Agent 执行的内容。"
            return
        }
        if (triggerAt <= System.currentTimeMillis()) {
            _notice.value = "执行时间需要至少在 1 分钟之后。"
            return
        }
        val repository = scheduledTaskRepository ?: run {
            _notice.value = "定时任务服务尚未初始化。"
            return
        }
        val targetConversationId = conversationId?.takeIf { it > 0L }
        viewModelScope.launch {
            runCatching {
                val title = clean.lineSequence()
                    .firstOrNull()
                    ?.trim()
                    ?.take(30)
                    ?.ifBlank { "定时手机任务" }
                    ?: "定时手机任务"
                repository.create(
                    prompt = clean,
                    title = title,
                    triggerAt = triggerAt,
                    repeat = repeat,
                    providerId = provider.id,
                    providerName = provider.name,
                    modelName = provider.modelName,
                    conversationId = targetConversationId
                )
            }.onSuccess {
                val repeatSuffix = if (repeat == ScheduleRepeat.NONE) {
                    " 执行。"
                } else {
                    "，之后${repeat.label}执行。"
                }
                val conversationSuffix = if (targetConversationId != null) {
                    "结果会追加到原对话。"
                } else {
                    ""
                }
                _notice.value = "已安排到 ${formatScheduleNoticeTime(triggerAt)}$repeatSuffix$conversationSuffix"
            }.onFailure {
                _notice.value = "创建定时任务失败：${it.message ?: it.javaClass.simpleName}"
            }
        }
    }

    private fun formatScheduleNoticeTime(epochMillis: Long): String =
        java.text.SimpleDateFormat("M 月 d 日 HH:mm", java.util.Locale.CHINA)
            .format(java.util.Date(epochMillis))

    /** Pause after the action that is currently in flight; nothing is cut off mid-tap. */
    fun pauseTask() {
        if (!_isTaskRunning.value) return
        agentRunCoordinator.pause()
        _notice.value = "将在当前动作完成后暂停。"
    }

    fun resumeTask() {
        if (!_isTaskRunning.value) return
        agentRunCoordinator.resume()
        _notice.value = "已继续执行。"
    }

    /** Allow exactly one more step, then pause again. */
    fun stepTask() {
        if (!_isTaskRunning.value) return
        agentRunCoordinator.stepOnce()
        _notice.value = "将执行一步，然后自动暂停。"
    }

    // ---- helpers ---------------------------------------------------------------------------------

    /** Effective execution/fast/verification providers for the next phone run. */
    private suspend fun phoneProviderRoles(
        all: List<ProviderConfig>
    ): ResolvedProviderRoles? = ProviderRoleResolver.resolve(
        configs = all,
        // An explicit chat selection remains the fallback when no execution role is set.
        executionProviderId = preferences.executionProviderId.first() ?: selectedProviderId.value,
        fastProviderId = preferences.fastProviderId.first(),
        verificationProviderId = preferences.verificationProviderId.first()
    )

    /** Routing and simple single-action tasks may use a cheaper model when configured. */
    private suspend fun fastProviderFor(execution: AIProvider): AIProvider {
        val fastId = preferences.fastProviderId.first() ?: return execution
        if (fastId == execution.config.id) return execution
        val config = providerRepository.observeProviders().first()
            .firstOrNull { it.id == fastId }
            ?: return execution
        if (config.needsApiKey && !config.hasApiKey) return execution
        return runCatching { providerFactory.single(config) }.getOrDefault(execution)
    }

    private fun selectedConfig(): ProviderConfig? {
        val all = providers.value
        if (all.isEmpty()) return null
        return all.firstOrNull { it.id == selectedProviderId.value }
            ?: all.firstOrNull { it.isDefault }
            ?: all.first()
    }

    private fun activeConfig(): ProviderConfig? = selectedConfig()

    override fun onCleared() {
        voiceInput.cancel()
        speechOutput.stop()
        super.onCleared()
    }

    /** Builds the provider graph honouring the chat selection; null when nothing is configured. */
    private fun currentProvider(): AIProvider? {
        val all = providers.value
        if (all.isEmpty()) return null
        return providerFactory.assembleWithPrimary(selectedProviderId.value, all)
    }

    private companion object {
        /** Long enough for Room's first provider emission on a freshly created ViewModel. */
        const val PROVIDER_LOAD_TIMEOUT_MS = 2_500L

        /** Long enough for lecture notes and contracts, while staying inside the draft cap. */
        const val MAX_DOCUMENT_ATTACHMENT_CHARS = 16_000
        const val MAX_SHARE_CHARS = 200_000
    }
}
