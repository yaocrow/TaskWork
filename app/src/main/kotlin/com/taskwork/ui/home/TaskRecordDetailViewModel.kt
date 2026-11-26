package com.taskwork.ui.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.agent.AgentRunCoordinator
import com.taskwork.agent.RunCheckpointStore
import com.taskwork.agent.TaskEvidenceStore
import com.taskwork.agent.canResumeForRun
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.data.local.entity.TaskRecordEntity
import com.taskwork.data.repository.ProviderRepository
import com.taskwork.data.repository.TaskRecordRepository
import com.taskwork.phone.accessibility.AccessibilityBridge
import com.taskwork.phone.accessibility.AccessibilityStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class TaskRecordDetailViewModel(
    private val appContext: Context,
    private val repository: TaskRecordRepository,
    providerRepository: ProviderRepository,
    coordinator: AgentRunCoordinator,
    private val checkpointStore: RunCheckpointStore? = null
) : ViewModel() {

    private val evidenceStore by lazy {
        TaskEvidenceStore(File(appContext.filesDir, "task-evidence"))
    }

    private val _record = MutableStateFlow<TaskRecordEntity?>(null)
    val record: StateFlow<TaskRecordEntity?> = _record.asStateFlow()

    val provider: StateFlow<ProviderConfig?> = providerRepository.observeDefault()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val agentRunning: StateFlow<Boolean> = coordinator.state
        .map { it?.isRunning == true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _accessibilityEnabled = MutableStateFlow(false)
    val accessibilityEnabled: StateFlow<Boolean> = _accessibilityEnabled.asStateFlow()

    private val _accessibilityConnected = MutableStateFlow(false)
    val accessibilityConnected: StateFlow<Boolean> = _accessibilityConnected.asStateFlow()

    private val _canResumeSavedCheckpoint = MutableStateFlow(false)
    val canResumeSavedCheckpoint: StateFlow<Boolean> = _canResumeSavedCheckpoint.asStateFlow()

    private var boundId: Long = 0L
    private var job: Job? = null

    init {
        refreshAccessibility()
        viewModelScope.launch {
            AccessibilityBridge.connected.collect { refreshAccessibility() }
        }
    }

    fun bind(id: Long) {
        if (id <= 0L || (boundId == id && job?.isActive == true)) return
        boundId = id
        job?.cancel()
        job = viewModelScope.launch {
            repository.observeById(id).collect {
                _record.value = it
                refreshResumeOffer(it)
            }
        }
    }

    private suspend fun refreshResumeOffer(record: TaskRecordEntity?) {
        val prompt = record?.let(TaskRecordPresentation::retryPrompt)?.trim().orEmpty()
        val conversationId = record?.conversationId?.takeIf { it > 0L }
        val candidate = if (prompt.isNotEmpty() && conversationId != null) {
            runCatching { checkpointStore?.load(conversationId, prompt) }.getOrNull()
        } else {
            null
        }
        _canResumeSavedCheckpoint.value =
            candidate?.canResumeForRun(resumeSavedCheckpoint = true) == true
    }

    fun refreshAccessibility() {
        _accessibilityEnabled.value = AccessibilityStatus.isServiceEnabled(appContext)
        // Home uses AccessibilityStatus.isReady(), which reads isConnected() directly.
        // Reusing the bridge StateFlow alone made the preflight disagree with the home card.
        _accessibilityConnected.value = AccessibilityStatus.isConnected()
    }

    /** Deletes the bound record, then lets the caller leave the now-empty detail screen. */
    fun delete(recordId: Long, onDeleted: () -> Unit) {
        val id = recordId
        if (id <= 0L) return
        viewModelScope.launch {
            runCatching { repository.delete(id) }
                .onSuccess {
                    runCatching { evidenceStore.delete(id) }
                    onDeleted()
                }
        }
    }
}
