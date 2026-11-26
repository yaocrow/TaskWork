package com.taskwork.ui.home

import android.content.Context
import androidx.lifecycle.ViewModel
import com.taskwork.agent.TaskEvidenceStore
import androidx.lifecycle.viewModelScope
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.data.local.entity.ConversationEntity
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.local.entity.ScheduledTaskStatus
import com.taskwork.data.local.entity.TaskRecordEntity
import com.taskwork.data.repository.ConversationRepository
import com.taskwork.data.repository.ProviderRepository
import com.taskwork.data.repository.ScheduledTaskRepository
import com.taskwork.data.repository.TaskRecordRepository
import com.taskwork.phone.accessibility.AccessibilityBridge
import com.taskwork.phone.accessibility.AccessibilityStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class HomeViewModel(
    private val appContext: Context,
    private val providerRepository: ProviderRepository,
    private val taskRecordRepository: TaskRecordRepository,
    conversationRepository: ConversationRepository,
    scheduledTaskRepository: ScheduledTaskRepository
) : ViewModel() {

    private val evidenceStore by lazy {
        TaskEvidenceStore(File(appContext.filesDir, "task-evidence"))
    }

    val defaultProvider: StateFlow<ProviderConfig?> =
        providerRepository.observeDefault()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val recentTasks: StateFlow<List<TaskRecordEntity>> =
        taskRecordRepository.observeRecent(5)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Removes one persisted run. The recent flows update as soon as Room emits. */
    fun deleteTaskRecord(id: Long) {
        if (id <= 0L) return
        viewModelScope.launch {
            runCatching { taskRecordRepository.delete(id) }
                .onSuccess { runCatching { evidenceStore.delete(id) } }
        }
    }

    val scheduledTasks: StateFlow<List<ScheduledTaskEntity>> =
        scheduledTaskRepository.observeAll()
            .map { tasks -> tasks.filter { it.lifecycle == ScheduledTaskStatus.SCHEDULED } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Newest active conversation, not simply the first row: pinned conversations sort
     * first in the database but "continue where you left off" must mean most recently
     * updated. Archived conversations never surface here.
     */
    val continueConversation: StateFlow<ConversationEntity?> =
        conversationRepository.observeActiveConversations()
            .map { conversations -> conversations.maxByOrNull { it.updatedAt } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _accessibilityEnabled = MutableStateFlow(false)
    val accessibilityEnabled: StateFlow<Boolean> = _accessibilityEnabled

    init {
        refreshAccessibility()
        // The service can finish binding while Home is already visible (for example when
        // the user returns from the system settings before the bridge emits). Re-read on
        // every connection change so the permission card cannot stay stale.
        viewModelScope.launch {
            AccessibilityBridge.connected.collect { refreshAccessibility() }
        }
    }

    fun refreshAccessibility() {
        _accessibilityEnabled.value = AccessibilityStatus.isReady(appContext)
    }
}
