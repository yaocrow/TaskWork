package com.taskwork.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.agent.AgentRunCoordinator
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.local.entity.ScheduledTaskRunEntity
import com.taskwork.data.local.entity.ScheduledTaskStatus
import com.taskwork.data.repository.ScheduledTaskRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ScheduledTaskDetailViewModel(
    private val scheduledTaskRepository: ScheduledTaskRepository,
    private val coordinator: AgentRunCoordinator
) : ViewModel() {

    private val _task = MutableStateFlow<ScheduledTaskEntity?>(null)
    val task: StateFlow<ScheduledTaskEntity?> = _task.asStateFlow()

    private val _runs = MutableStateFlow<List<ScheduledTaskRunEntity>>(emptyList())
    val runs: StateFlow<List<ScheduledTaskRunEntity>> = _runs.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private var boundTaskId: Long = -1L
    private var observeJob: Job? = null

    fun bind(taskId: Long) {
        if (taskId <= 0L) {
            _task.value = null
            _runs.value = emptyList()
            _loaded.value = true
            return
        }
        if (taskId == boundTaskId) return
        boundTaskId = taskId
        _loaded.value = false
        _task.value = null
        _runs.value = emptyList()
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            launch {
                scheduledTaskRepository.observeTask(taskId).collect {
                    _task.value = it
                    _loaded.value = true
                }
            }
            launch {
                scheduledTaskRepository.observeRuns(taskId).collect { _runs.value = it }
            }
        }
    }

    fun clearNotice() {
        _notice.value = null
    }

    fun runNow() {
        val task = _task.value ?: return
        if (task.lifecycle != ScheduledTaskStatus.SCHEDULED) {
            _notice.value = "只有等待执行的任务可以立即执行。"
            return
        }
        if (coordinator.isRunning) {
            _notice.value = "已有 Agent 任务正在执行，请先停止它，再立即执行定时任务。"
            return
        }
        viewModelScope.launch {
            runCatching { scheduledTaskRepository.runNow(task.id) }
                .onSuccess { _notice.value = "已请求立即执行，正在准备…" }
                .onFailure { _notice.value = "启动失败：${it.message ?: it.javaClass.simpleName}" }
        }
    }

    fun stopRunning() {
        coordinator.stop()
        _notice.value = "正在停止后台任务…"
    }
}
