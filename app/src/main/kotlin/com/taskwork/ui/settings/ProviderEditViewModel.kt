package com.taskwork.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import com.taskwork.ai.provider.AIProviderFactory
import com.taskwork.ai.provider.ConnectionResult
import com.taskwork.ai.provider.ModelDiscoveryService
import com.taskwork.data.repository.ProviderRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProviderFormState(
    val id: Long = 0,
    val name: String = "",
    val type: ProviderType = ProviderType.OPENAI,
    val protocol: ProviderProtocol = ProviderProtocol.OPENAI_CHAT,
    val baseUrl: String = "",
    val modelName: String = "",
    val apiKey: String = "",
    val supportsVision: Boolean = false,
    val supportsToolCalling: Boolean = false,
    val supportsStructuredOutput: Boolean = true,
    val supportsStreaming: Boolean = true,
    val contextWindow: String = "",
    val maxImageSize: String = "",
    val customHeadersText: String = "",
    val isDefault: Boolean = false,
    val hasStoredKey: Boolean = false,
    val requiresApiKey: Boolean = true,
    val isSaving: Boolean = false,
    val saved: Boolean = false,
    val isTesting: Boolean = false,
    val testOk: Boolean? = null,
    val testMessage: String? = null,
    val latencyMs: Long? = null,
    val isFetchingModels: Boolean = false,
    val models: List<String> = emptyList(),
    val modelFetchError: String? = null,
    val error: String? = null
)

class ProviderEditViewModel(
    private val providerId: Long,
    private val preset: ProviderType?,
    private val repository: ProviderRepository,
    private val providerFactory: AIProviderFactory,
    private val modelDiscovery: ModelDiscoveryService
) : ViewModel() {

    private val _state = MutableStateFlow(ProviderFormState(id = providerId))
    val state: StateFlow<ProviderFormState> = _state

    /** Decrypted key of an existing row; never copied into [ProviderFormState]. */
    private var storedApiKey: String? = null

    init {
        if (providerId != 0L) {
            loadExisting()
        } else if (preset != null) {
            applyPreset(preset, forceName = true)
        }
    }

    private fun loadExisting() {
        viewModelScope.launch {
            val config = repository.getProvider(providerId) ?: return@launch
            storedApiKey = config.apiKey
            _state.value = ProviderFormState(
                id = config.id,
                name = config.name,
                type = config.type,
                protocol = config.protocol,
                baseUrl = config.baseUrl,
                modelName = config.modelName,
                apiKey = "",
                supportsVision = config.capabilities.supportsVision,
                supportsToolCalling = config.capabilities.supportsToolCalling,
                supportsStructuredOutput = config.capabilities.supportsStructuredOutput,
                supportsStreaming = config.capabilities.supportsStreaming,
                contextWindow = config.capabilities.contextWindow?.toString().orEmpty(),
                maxImageSize = config.capabilities.maxImageSize?.toString().orEmpty(),
                customHeadersText = config.customHeaders.entries.joinToString("\n") { (k, v) -> "$k: $v" },
                isDefault = config.isDefault,
                hasStoredKey = config.hasApiKey,
                requiresApiKey = config.needsApiKey
            )
        }
    }

    fun update(transform: (ProviderFormState) -> ProviderFormState) {
        _state.update(transform)
    }

    /** Choosing a vendor preset fills endpoint, protocol, model and capability defaults. */
    fun selectType(type: ProviderType) {
        _state.update { current ->
            val fillBase = current.baseUrl.isBlank() ||
                current.baseUrl.trim() == current.type.suggestedBaseUrl
            val fillModel = current.modelName.isBlank() ||
                current.modelName.trim() == current.type.defaultModel
            val fillName = current.name.isBlank() ||
                current.name.trim() == current.type.displayName
            current.copy(
                type = type,
                protocol = type.protocol,
                baseUrl = if (fillBase) type.suggestedBaseUrl else current.baseUrl,
                modelName = if (fillModel) type.defaultModel else current.modelName,
                name = if (fillName) type.displayName else current.name,
                supportsVision = type.defaultVision,
                supportsToolCalling = type.defaultToolCalling,
                supportsStructuredOutput = type.defaultStructuredOutput,
                supportsStreaming = type.defaultStreaming,
                requiresApiKey = type.requiresApiKey,
                models = emptyList(),
                modelFetchError = null,
                error = null
            )
        }
    }

    /** Only meaningful for [ProviderType.CUSTOM]; other presets own their protocol. */
    fun selectProtocol(protocol: ProviderProtocol) {
        _state.update {
            it.copy(
                protocol = protocol,
                requiresApiKey = protocol != ProviderProtocol.OLLAMA_CHAT && it.type.requiresApiKey,
                models = emptyList(),
                modelFetchError = null
            )
        }
    }

    fun fetchModels() {
        val config = buildConfig(apiKey = effectiveKey(), requireModel = false) ?: run {
            _state.update { it.copy(error = "请先填写名称、接口地址和模型名称") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isFetchingModels = true, modelFetchError = null, error = null) }
            runCatching { modelDiscovery.listModels(config) }
                .onSuccess { discovered ->
                    val ids = discovered.map { it.id }
                    _state.update { current ->
                        current.copy(
                            isFetchingModels = false,
                            models = ids,
                            modelName = current.modelName.ifBlank { ids.firstOrNull().orEmpty() },
                            modelFetchError = if (ids.isEmpty()) "服务返回了空模型列表" else null
                        )
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            isFetchingModels = false,
                            modelFetchError = e.message ?: "拉取失败"
                        )
                    }
                }
        }
    }

    fun testConnection() {
        val config = buildConfig(apiKey = effectiveKey()) ?: run {
            _state.update { it.copy(error = "请先填写完整的名称、接口地址和模型名称") }
            return
        }
        if (config.needsApiKey && config.apiKey.isNullOrEmpty()) {
            _state.update {
                it.copy(error = "测试连接需要 API Key（已保存的密钥只用于本机请求，不会回显）")
            }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(isTesting = true, testOk = null, testMessage = null, latencyMs = null, error = null)
            }
            val startedAt = System.nanoTime()
            val result = runCatching { providerFactory.single(config).testConnection() }
                .getOrElse { e -> ConnectionResult(false, e.message ?: "测试失败") }
            val measured = result.latencyMs ?: ((System.nanoTime() - startedAt) / 1_000_000)
            _state.update {
                it.copy(
                    isTesting = false,
                    testOk = result.connected,
                    testMessage = result.message,
                    latencyMs = measured
                )
            }
        }
    }

    fun save() {
        val s = _state.value
        if (s.name.isBlank() || s.baseUrl.isBlank() || s.modelName.isBlank()) {
            _state.update { it.copy(error = "名称、接口地址和模型名称为必填项") }
            return
        }
        if (!s.baseUrl.trim().startsWith("http://") && !s.baseUrl.trim().startsWith("https://")) {
            _state.update { it.copy(error = "接口地址需要以 https:// 或 http:// 开头") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, error = null) }
            runCatching { repository.save(buildConfig(apiKey = s.apiKey.ifEmpty { null })!!) }
                .onSuccess {
                    _state.update { it.copy(isSaving = false, saved = true) }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(isSaving = false, error = "保存失败：${e.message ?: "未知错误"}")
                    }
                }
        }
    }

    private fun effectiveKey(): String? = _state.value.apiKey.ifEmpty { storedApiKey }

    private fun applyPreset(type: ProviderType, forceName: Boolean) {
        _state.update {
            it.copy(
                type = type,
                protocol = type.protocol,
                name = if (forceName || it.name.isBlank()) type.displayName else it.name,
                baseUrl = type.suggestedBaseUrl,
                modelName = type.defaultModel,
                supportsVision = type.defaultVision,
                supportsToolCalling = type.defaultToolCalling,
                supportsStructuredOutput = type.defaultStructuredOutput,
                supportsStreaming = type.defaultStreaming,
                requiresApiKey = type.requiresApiKey
            )
        }
    }

    /**
     * Builds the domain config from the form. For saving, pass `apiKey = null` to keep the
     * stored secret; for probing, pass the decrypted stored key explicitly.
     * `isDefault` is deliberately not taken from the form — [ProviderRepository] owns it.
     */
    internal fun buildConfig(apiKey: String?, requireModel: Boolean = true): ProviderConfig? {
        val s = _state.value
        if (s.name.isBlank() || s.baseUrl.isBlank()) return null
        if (requireModel && s.modelName.isBlank()) return null
        return ProviderConfig(
            id = s.id,
            name = s.name.trim(),
            type = s.type,
            baseUrl = s.baseUrl.trim(),
            modelName = s.modelName.trim().ifBlank { "unknown" },
            capabilities = ModelCapabilities(
                supportsVision = s.supportsVision,
                supportsToolCalling = s.supportsToolCalling,
                supportsStructuredOutput = s.supportsStructuredOutput,
                supportsStreaming = s.supportsStreaming,
                maxImageSize = s.maxImageSize.toIntOrNull(),
                contextWindow = s.contextWindow.toIntOrNull()
            ),
            apiKey = apiKey,
            isDefault = s.isDefault,
            protocol = s.protocol,
            customHeaders = parseHeaders(s.customHeadersText)
        )
    }

    companion object {
        /** Parses the advanced header editor: one `Name: value` per line. */
        fun parseHeaders(text: String): Map<String, String> =
            text.lineSequence()
                .mapNotNull { line ->
                    val colon = line.indexOf(':')
                    if (colon <= 0) return@mapNotNull null
                    val name = line.substring(0, colon).trim()
                    val value = line.substring(colon + 1).trim()
                    if (name.isEmpty() || value.isEmpty()) null else name to value
                }
                .toMap()
    }
}
