package com.taskwork.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.agent.AgentRunCoordinator
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.data.local.entity.ScheduleRepeat
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.repository.ProviderRepository
import com.taskwork.data.repository.ScheduledTaskRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ScheduledTasksViewModel(
    private val scheduledTaskRepository: ScheduledTaskRepository,
    providerRepository: ProviderRepository,
    private val coordinator: AgentRunCoordinator
) : ViewModel() {

    val tasks: StateFlow<List<ScheduledTaskEntity>> =
        scheduledTaskRepository.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val providers: StateFlow<List<ProviderConfig>> =
        providerRepository.observeProviders()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val defaultProvider: StateFlow<ProviderConfig?> =
        providerRepository.observeDefault()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    fun clearNotice() {
        _notice.value = null
    }

    fun create(
        prompt: String,
        triggerAt: Long,
        repeat: ScheduleRepeat,
        provider: ProviderConfig
    ) {
        viewModelScope.launch {
            runCatching {
                val title = prompt.lineSequence()
                    .firstOrNull()
                    ?.trim()
                    ?.take(30)
                    ?.ifBlank { "定时手机任务" }
                    ?: "定时手机任务"
                scheduledTaskRepository.create(
                    prompt = prompt,
                    title = title,
                    triggerAt = triggerAt,
                    repeat = repeat,
                    providerId = provider.id,
                    providerName = provider.name,
                    modelName = provider.modelName
                )
            }.onSuccess {
                _notice.value = "已安排：${formatScheduleDateShort(triggerAt)}" +
                    if (repeat == ScheduleRepeat.NONE) " 执行一次" else " 起重复执行"
            }.onFailure {
                _notice.value = "创建失败：${it.message ?: it.javaClass.simpleName}"
            }
        }
    }

    fun update(
        task: ScheduledTaskEntity,
        prompt: String,
        triggerAt: Long,
        repeat: ScheduleRepeat,
        provider: ProviderConfig
    ) {
        if (prompt.isBlank()) {
            _notice.value = "请先写下要 Agent 执行的内容。"
            return
        }
        if (triggerAt <= System.currentTimeMillis()) {
            _notice.value = "执行时间需要晚于现在。"
            return
        }
        viewModelScope.launch {
            runCatching {
                val title = prompt.lineSequence()
                    .firstOrNull()
                    ?.trim()
                    ?.take(30)
                    ?.ifBlank { "定时手机任务" }
                    ?: "定时手机任务"
                scheduledTaskRepository.update(
                    id = task.id,
                    prompt = prompt,
                    title = title,
                    triggerAt = triggerAt,
                    repeat = repeat,
                    providerId = provider.id,
                    providerName = provider.name,
                    modelName = provider.modelName
                )
            }.onSuccess { updated ->
                _notice.value = if (updated == null) {
                    "任务正在执行，暂时不能修改。"
                } else {
                    "已更新「${updated.title}」：${formatScheduleDateShort(triggerAt)}"
                }
            }.onFailure {
                _notice.value = "更新失败：${it.message ?: it.javaClass.simpleName}"
            }
        }
    }

    fun cancel(task: ScheduledTaskEntity) {
        viewModelScope.launch {
            runCatching { scheduledTaskRepository.cancel(task.id) }
                .onSuccess { _notice.value = "已取消「${task.title}」" }
                .onFailure { _notice.value = "取消失败：${it.message}" }
        }
    }

    fun delete(task: ScheduledTaskEntity) {
        viewModelScope.launch {
            runCatching { scheduledTaskRepository.delete(task.id) }
                .onSuccess { _notice.value = "已删除「${task.title}」" }
                .onFailure { _notice.value = "删除失败：${it.message}" }
        }
    }

    fun runNow(task: ScheduledTaskEntity) {
        if (coordinator.isRunning) {
            _notice.value = "已有 Agent 任务正在执行，请先停止它，再立即执行定时任务。"
            return
        }
        viewModelScope.launch {
            runCatching { scheduledTaskRepository.runNow(task.id) }
                .onSuccess { _notice.value = "已请求立即执行，正在准备…" }
                .onFailure { _notice.value = "启动失败：${it.message}" }
        }
    }

    fun stopRunning() {
        coordinator.stop()
        _notice.value = "正在停止后台任务…"
    }

    /** Re-project after returning from the exact-alarm permission screen. */
    fun rescheduleAll() {
        viewModelScope.launch {
            runCatching { scheduledTaskRepository.rescheduleAll() }
        }
    }
}
