package com.taskwork.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.mcp.McpConnectionManager
import com.taskwork.mcp.McpServerConfig
import com.taskwork.mcp.McpServerRepository
import com.taskwork.mcp.McpServerTemplates
import com.taskwork.mcp.McpToolDescriptor
import com.taskwork.mcp.McpToolNames
import com.taskwork.mcp.McpToolRegistry
import com.taskwork.mcp.McpUrlPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.system.measureTimeMillis

data class McpServerFormState(
    val id: Long = 0L,
    val name: String = "",
    val displayName: String = "",
    val endpointUrl: String = "",
    val enabled: Boolean = false,
    val readOnly: Boolean = true,
    val requireConfirmation: Boolean = true,
    val timeoutSeconds: String = "30",
    val maxResponseKb: String = "64",
    val allowAllTools: Boolean = true,
    val allowedToolsText: String = "",
    val headersText: String = "",
    val hasStoredHeaders: Boolean = false,
    val clearStoredHeaders: Boolean = false,
    val templateKey: String = "",
    val templateNote: String = "",
    val cachedTools: List<McpToolDescriptor> = emptyList(),
    val probeTools: List<McpToolDescriptor>? = null,
    val loading: Boolean = false,
    val isSaving: Boolean = false,
    val isTesting: Boolean = false,
    val isRefreshing: Boolean = false,
    val testOk: Boolean? = null,
    val testMessage: String = "",
    val latencyMs: Long? = null,
    val message: String? = null,
    val error: String? = null,
    val saved: Boolean = false
) {
    val busy: Boolean get() = loading || isSaving || isTesting || isRefreshing
    val visibleTools: List<McpToolDescriptor>
        get() = probeTools ?: cachedTools
}

class McpServerEditViewModel(
    private val serverId: Long,
    templateKey: String,
    private val repository: McpServerRepository,
    private val registry: McpToolRegistry,
    private val connections: McpConnectionManager
) : ViewModel() {

    private val template = McpServerTemplates.byKey(templateKey)
    /** Decrypted only inside this ViewModel; never copied into [McpServerFormState]. */
    private var storedHeaders: Map<String, String> = emptyMap()

    private val _state = MutableStateFlow(
        template?.let { t ->
            McpServerFormState(
                name = t.name,
                displayName = t.displayName,
                endpointUrl = t.endpointUrl,
                headersText = t.headerTemplate,
                templateKey = t.key,
                templateNote = t.note
            )
        } ?: McpServerFormState(templateKey = templateKey)
    )
    val state: StateFlow<McpServerFormState> = _state

    init {
        if (serverId != 0L) loadExisting(serverId)
    }

    private fun loadExisting(id: Long) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val config = runCatching { repository.getServer(id, decryptHeaders = true) }.getOrNull()
            if (config == null) {
                _state.update { it.copy(loading = false, error = "服务器不存在或已被删除") }
                return@launch
            }
            storedHeaders = config.headers
            _state.update {
                it.copy(
                    id = config.id,
                    name = config.name,
                    displayName = config.displayName,
                    endpointUrl = config.endpointUrl,
                    enabled = config.enabled,
                    readOnly = config.readOnly,
                    requireConfirmation = config.requireConfirmation,
                    timeoutSeconds = (config.timeoutMs / 1000L).toString(),
                    maxResponseKb = (config.maxResponseBytes / 1024).toString(),
                    allowAllTools = config.allowAllTools,
                    allowedToolsText = config.allowedTools.sorted().joinToString("\n"),
                    headersText = "",
                    hasStoredHeaders = config.hasStoredHeaders,
                    templateKey = config.templateKey,
                    templateNote = McpServerTemplates.byKey(config.templateKey)?.note.orEmpty(),
                    cachedTools = config.cachedTools,
                    loading = false
                )
            }
        }
    }

    fun update(transform: (McpServerFormState) -> McpServerFormState) {
        _state.update(transform)
    }

    fun save() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, error = null, message = null) }
            val result = runCatching { persist() }
            _state.update { current ->
                result.fold(
                    onSuccess = { current.copy(saved = true, isSaving = false, message = "配置已保存") },
                    onFailure = { error ->
                        current.copy(
                            isSaving = false,
                            error = error.message ?: "保存失败"
                        )
                    }
                )
            }
        }
    }

    /**
     * Explicitly discovers tools while keeping the editor open. The handshake is reused by the
     * next task through [McpConnectionManager], so this button is a setup aid, not a per-task cost.
     */
    fun refreshTools() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(isRefreshing = true, error = null, message = null) }
            val result = runCatching {
                val id = persist(markSaved = false)
                registry.refresh(id)
            }
            val discovery = result.getOrNull()
            if (discovery != null && serverIdOrStateId() != 0L) {
                runCatching {
                    repository.getServer(serverIdOrStateId(), decryptHeaders = false)?.let { fresh ->
                        _state.update {
                            it.copy(
                                cachedTools = fresh.cachedTools,
                                hasStoredHeaders = fresh.hasStoredHeaders
                            )
                        }
                    }
                }
            }
            _state.update {
                it.copy(
                    isRefreshing = false,
                    message = if (discovery == null) null else if (discovery.ok) {
                        "工具列表已刷新：${discovery.tools.size} 个"
                    } else {
                        "已保存，但工具发现失败：${discovery.error}"
                    },
                    error = result.exceptionOrNull()?.message
                )
            }
        }
    }

    fun testConnection() {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update {
                it.copy(isTesting = true, testOk = null, testMessage = "", latencyMs = null, error = null)
            }
            val result = runCatching {
                val config = buildConfig(headersForTest())
                var discovery: com.taskwork.mcp.McpDiscoveryResult? = null
                val elapsed = measureTimeMillis {
                    discovery = connections.listTools(config)
                }
                if (config.id == 0L) runCatching { connections.close(0L) }
                discovery to elapsed
            }
            _state.update { current ->
                result.fold(
                    onSuccess = { (discovery, elapsed) ->
                        current.copy(
                            isTesting = false,
                            testOk = discovery?.ok == true,
                            testMessage = discovery?.error
                                ?: "连接成功，发现 ${discovery?.tools?.size ?: 0} 个工具",
                            latencyMs = elapsed,
                            probeTools = discovery?.tools ?: current.probeTools
                        )
                    },
                    onFailure = { error ->
                        current.copy(
                            isTesting = false,
                            testOk = false,
                            testMessage = error.message ?: "连接失败"
                        )
                    }
                )
            }
        }
    }

    fun delete() {
        if (serverIdOrStateId() == 0L || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, error = null) }
            val id = serverIdOrStateId()
            val result = runCatching {
                registry.invalidate(id)
                connections.close(id)
                repository.delete(id)
            }
            _state.update {
                if (result.isSuccess) {
                    it.copy(isSaving = false, saved = true, message = "服务器已删除")
                } else {
                    it.copy(isSaving = false, error = result.exceptionOrNull()?.message ?: "删除失败")
                }
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null, error = null) }
    }

    private suspend fun persist(markSaved: Boolean = false): Long {
        val headers = headersForSave()
        val config = buildConfig(headers ?: emptyMap())
        val id = repository.save(config, headers)
        registry.invalidate(id)
        connections.close(id)
        storedHeaders = repository.getServer(id, decryptHeaders = true)?.headers.orEmpty()
        val fresh = repository.getServer(id, decryptHeaders = false)
        _state.update {
            it.copy(
                id = id,
                headersText = if (it.clearStoredHeaders) "" else it.headersText,
                hasStoredHeaders = fresh?.hasStoredHeaders == true,
                clearStoredHeaders = false,
                cachedTools = fresh?.cachedTools.orEmpty(),
                enabled = config.enabled,
                saved = it.saved || markSaved
            )
        }
        return id
    }

    private fun buildConfig(headers: Map<String, String> = emptyMap()): McpServerConfig {
        val current = _state.value
        val endpoint = McpUrlPolicy.validate(current.endpointUrl)
        require(endpoint.valid) { endpoint.error ?: "服务器地址无效" }
        val display = current.displayName.trim()
        require(display.isNotEmpty()) { "显示名称不能为空" }
        val serverName = McpToolNames.safeSegment(current.name.ifBlank { display }, 24)
        val timeout = current.timeoutSeconds.toLongOrNull()?.times(1000L)
            ?.coerceIn(McpServerConfig.MIN_TIMEOUT_MS, McpServerConfig.MAX_TIMEOUT_MS)
            ?: McpServerConfig.DEFAULT_TIMEOUT_MS
        val responseBytes = current.maxResponseKb.toIntOrNull()?.times(1024)
            ?.coerceIn(
                McpServerConfig.MIN_MAX_RESPONSE_BYTES,
                McpServerConfig.MAX_MAX_RESPONSE_BYTES
            )
            ?: McpServerConfig.DEFAULT_MAX_RESPONSE_BYTES
        val allowed = parseAllowedTools(current.allowedToolsText)
        require(current.allowAllTools || allowed.isNotEmpty()) {
            "关闭“允许全部工具”后，至少填写一个工具名"
        }
        return McpServerConfig(
            id = current.id,
            name = serverName,
            displayName = display,
            endpointUrl = endpoint.normalized ?: current.endpointUrl.trim(),
            enabled = current.enabled,
            readOnly = current.readOnly,
            requireConfirmation = current.requireConfirmation,
            timeoutMs = timeout,
            maxResponseBytes = responseBytes,
            allowAllTools = current.allowAllTools,
            allowedTools = allowed,
            templateKey = current.templateKey,
            headers = headers,
            hasStoredHeaders = current.hasStoredHeaders,
            cachedTools = current.cachedTools
        )
    }

    private fun headersForTest(): Map<String, String> {
        val current = _state.value
        if (current.clearStoredHeaders) return emptyMap()
        if (current.headersText.isNotBlank()) return parseHeaders(current.headersText)
        return storedHeaders
    }

    private fun headersForSave(): Map<String, String>? {
        val current = _state.value
        return when {
            current.clearStoredHeaders -> emptyMap()
            current.headersText.isNotBlank() -> parseHeaders(current.headersText)
            current.id == 0L -> emptyMap()
            else -> null
        }
    }

    private fun parseHeaders(raw: String): Map<String, String> {
        val parsed = linkedMapOf<String, String>()
        raw.lineSequence().forEachIndexed { index, line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachIndexed
            val colon = trimmed.indexOf(':')
            require(colon > 0) { "鉴权头第 ${index + 1} 行格式应为 Name: value" }
            val name = trimmed.substring(0, colon).trim()
            val value = trimmed.substring(colon + 1).trim()
            require(name.isNotEmpty()) { "鉴权头第 ${index + 1} 行缺少名称" }
            require(value.isNotEmpty()) { "鉴权头第 ${index + 1} 行缺少值" }
            require(!value.contains("<YOUR_", ignoreCase = true)) {
                "请先把模板中的 <YOUR_...> 占位符替换成真实密钥"
            }
            require(!value.contains('\r') && !value.contains('\n')) {
                "鉴权头第 ${index + 1} 行不能包含换行"
            }
            parsed[name] = value
        }
        val safe = McpServerRepository.sanitizeHeaders(parsed)
        require(safe.size == parsed.size) {
            "鉴权头名称不合法，或使用了由客户端管理的头（Host、Content-Type 等）"
        }
        return safe
    }

    private fun parseAllowedTools(raw: String): Set<String> = raw
        .split('\n', ',', '，')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

    private fun serverIdOrStateId(): Long = _state.value.id
}
