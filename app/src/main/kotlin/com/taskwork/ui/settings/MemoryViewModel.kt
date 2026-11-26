package com.taskwork.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.data.local.entity.MemoryEntity
import com.taskwork.data.repository.MemoryRepository
import com.taskwork.data.repository.MemoryRules
import com.taskwork.data.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MemoryUiState(
    val memories: List<MemoryEntity> = emptyList(),
    val enabled: Boolean = true,
    val loading: Boolean = true,
    val message: String? = null,
    val error: String? = null
)

class MemoryViewModel(
    private val repository: MemoryRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow(MemoryUiState())
    val state: StateFlow<MemoryUiState> = _state

    init {
        viewModelScope.launch {
            combine(repository.observeAll(), settingsRepository.memoryEnabled) { list, enabled ->
                list to enabled
            }.collect { (list, enabled) ->
                _state.update { it.copy(memories = list, enabled = enabled, loading = false) }
            }
        }
    }

    fun save(key: String, value: String) {
        viewModelScope.launch {
            val result = runCatching { repository.save(key, value) }
            _state.update {
                result.fold(
                    onSuccess = { message ->
                        it.copy(message = "已保存「${MemoryRules.normalizeKey(key)}」", error = null)
                    },
                    onFailure = { error ->
                        it.copy(error = error.message ?: "保存失败", message = null)
                    }
                )
            }
        }
    }

    fun setGlobalEnabled(value: Boolean) {
        viewModelScope.launch {
            runCatching { settingsRepository.setMemoryEnabled(value) }
                .onFailure { error ->
                    _state.update { it.copy(error = error.message ?: "开关保存失败") }
                }
        }
    }

    fun setEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            runCatching { repository.setEnabled(id, enabled) }
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch {
            runCatching { repository.delete(id) }
                .onSuccess { _state.update { it.copy(message = "记忆已删除", error = null) } }
                .onFailure { error ->
                    _state.update { it.copy(error = error.message ?: "删除失败") }
                }
        }
    }

    fun clear() {
        viewModelScope.launch {
            runCatching { repository.clear() }
                .onSuccess { _state.update { it.copy(message = "已清空全部记忆", error = null) } }
                .onFailure { error ->
                    _state.update { it.copy(error = error.message ?: "清空失败") }
                }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null, error = null) }
    }
}
