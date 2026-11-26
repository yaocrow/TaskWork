package com.taskwork.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.mcp.McpConnectionManager
import com.taskwork.mcp.McpServerConfig
import com.taskwork.mcp.McpServerRepository
import com.taskwork.mcp.McpToolRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class McpServersUiState(
    val servers: List<McpServerConfig> = emptyList(),
    val loading: Boolean = true,
    val busyIds: Set<Long> = emptySet(),
    val message: String? = null
) {
    val enabledCount: Int get() = servers.count { it.enabled }
    val cachedToolCount: Int get() = servers.sumOf { it.cachedTools.size }
}

/**
 * Plugin inventory. It only observes non-secret server metadata; decrypted auth headers are
 * never placed in a UI state object.
 */
class McpServersViewModel(
    private val repository: McpServerRepository,
    private val registry: McpToolRegistry,
    private val connections: McpConnectionManager
) : ViewModel() {

    private val _state = MutableStateFlow(McpServersUiState())
    val state: StateFlow<McpServersUiState> = _state

    init {
        viewModelScope.launch {
            repository.observeServers().collectLatest { servers ->
                _state.update { it.copy(servers = servers, loading = false) }
            }
        }
    }

    fun setEnabled(id: Long, enabled: Boolean) {
        if (id in _state.value.busyIds) return
        viewModelScope.launch {
            _state.update { it.copy(busyIds = it.busyIds + id, message = null) }
            val outcome = runCatching {
                repository.setEnabled(id, enabled)
                if (enabled) {
                    registry.refresh(id)
                } else {
                    registry.invalidate(id)
                    connections.close(id)
                    null
                }
            }
            val message = outcome.fold(
                onSuccess = { discovery ->
                    when {
                        discovery == null -> "已停用，连接与会话缓存已释放"
                        discovery.ok -> "已启用，发现 ${discovery.tools.size} 个工具"
                        else -> "已启用，但暂时无法发现工具：${discovery.error}"
                    }
                },
                onFailure = { error -> "操作失败：${error.message ?: "未知错误"}" }
            )
            _state.update { it.copy(busyIds = it.busyIds - id, message = message) }
        }
    }

    fun delete(id: Long) {
        if (id in _state.value.busyIds) return
        viewModelScope.launch {
            _state.update { it.copy(busyIds = it.busyIds + id, message = null) }
            val result = runCatching {
                registry.invalidate(id)
                connections.close(id)
                repository.delete(id)
            }
            _state.update {
                it.copy(
                    busyIds = it.busyIds - id,
                    message = result.fold(
                        onSuccess = { "服务器已删除" },
                        onFailure = { error -> "删除失败：${error.message ?: "未知错误"}" }
                    )
                )
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }
}