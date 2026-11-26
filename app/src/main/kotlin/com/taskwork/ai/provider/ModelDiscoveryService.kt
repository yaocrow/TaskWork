package com.taskwork.ai.provider

import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.network.HttpExecutor
import com.taskwork.ai.network.ProviderErrorKind
import com.taskwork.ai.network.ProviderException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One model exposed by a provider's discovery endpoint. */
data class DiscoveredModel(
    val id: String,
    val displayName: String? = null,
    val ownedBy: String? = null
) {
    val label: String get() = displayName?.takeIf { it.isNotBlank() && it != id } ?: id
}

/**
 * cc-switch style model discovery: ask the provider itself what it can serve instead of
 * making the user type model ids from memory.
 *
 *  - OpenAI-compatible: `GET {base}/models`
 *  - Anthropic:         `GET {base}/v1/models`
 *  - Gemini:            `GET {base}/models?pageSize=1000`
 *  - Ollama:            `GET {base}/api/tags`
 */
class ModelDiscoveryService(private val http: HttpExecutor) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun listModels(config: ProviderConfig): List<DiscoveredModel> {
        if (config.needsApiKey && config.apiKey.isNullOrEmpty()) {
            throw ProviderException(
                ProviderErrorKind.AUTH,
                "请先填写 API Key，再拉取模型列表"
            )
        }
        val (url, headers) = requestFor(config)
        val result = http.get(url, headers)
        val payload = ProviderWireSupport.bodyOrThrow(result)
        return parseModels(payload, config.protocol)
    }

    internal fun requestFor(config: ProviderConfig): Pair<String, Map<String, String>> {
        val base = config.baseUrl.trim().trimEnd('/')
        return when (config.protocol) {
            ProviderProtocol.OPENAI_CHAT -> {
                val root = if (base.endsWith("/chat/completions", ignoreCase = true)) {
                    base.removeSuffix("/chat/completions")
                } else {
                    base
                }
                val url = if (root.endsWith("/models", ignoreCase = true)) root else "$root/models"
                val headers = buildMap {
                    if (!config.apiKey.isNullOrEmpty()) put("Authorization", "Bearer ${config.apiKey}")
                    putAll(config.customHeaders)
                }
                url to headers
            }

            ProviderProtocol.ANTHROPIC_MESSAGES -> {
                val root = when {
                    base.endsWith("/v1/messages", ignoreCase = true) -> base.removeSuffix("/messages")
                    base.endsWith("/v1", ignoreCase = true) -> base
                    else -> "$base/v1"
                }
                val headers = buildMap {
                    if (!config.apiKey.isNullOrEmpty()) put("x-api-key", config.apiKey)
                    put("anthropic-version", "2023-06-01")
                    putAll(config.customHeaders)
                }
                "$root/models?limit=1000" to headers
            }

            ProviderProtocol.GEMINI_NATIVE -> {
                val apiRoot = when {
                    base.contains(":generateContent", ignoreCase = true) ->
                        base.substringBefore(":generateContent").replace(Regex("/models/[^/]+$"), "")
                    base.endsWith("/models", ignoreCase = true) -> base.removeSuffix("/models")
                    base.contains("/v1beta", ignoreCase = true) || base.contains("/v1", ignoreCase = true) -> base
                    else -> "$base/v1beta"
                }
                val headers = buildMap {
                    if (!config.apiKey.isNullOrEmpty()) put("x-goog-api-key", config.apiKey)
                    putAll(config.customHeaders)
                }
                "$apiRoot/models?pageSize=1000" to headers
            }

            ProviderProtocol.OLLAMA_CHAT -> {
                val url = when {
                    base.endsWith("/api/chat", ignoreCase = true) ->
                        base.removeSuffix("/api/chat") + "/api/tags"
                    base.endsWith("/api", ignoreCase = true) -> "$base/tags"
                    else -> "$base/api/tags"
                }
                url to config.customHeaders
            }
        }
    }

    internal fun parseModels(payload: String, protocol: ProviderProtocol): List<DiscoveredModel> {
        val root = try {
            json.parseToJsonElement(payload).jsonObject
        } catch (e: Exception) {
            throw ProviderException(
                ProviderErrorKind.PARSE,
                "模型列表格式无法解析：${e.message ?: "不是 JSON"}"
            )
        }

        val array = firstArray(root) ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val rawId = obj.string("id")
                ?: obj.string("name")
                ?: obj.string("model")
                ?: return@mapNotNull null
            if (protocol == ProviderProtocol.GEMINI_NATIVE) {
                val methods = (obj["supportedGenerationMethods"] as? JsonArray)
                    ?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }
                if (!methods.isNullOrEmpty() && "generateContent" !in methods) return@mapNotNull null
            }
            val id = if (protocol == ProviderProtocol.GEMINI_NATIVE) {
                rawId.removePrefix("models/")
            } else {
                rawId
            }
            if (id.isBlank()) return@mapNotNull null
            DiscoveredModel(
                id = id,
                displayName = obj.string("display_name") ?: obj.string("displayName"),
                ownedBy = obj.string("owned_by") ?: obj.string("ownedBy")
            )
        }
            .distinctBy { it.id }
            .sortedBy { it.id.lowercase() }
            .take(MAX_MODELS)
    }

    private fun firstArray(root: JsonObject): JsonArray? {
        for (key in listOf("data", "models", "items")) {
            val value = root[key] as? JsonArray
            if (value != null) return value
        }
        return null
    }

    private fun JsonObject.string(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } }.getOrNull()

    companion object {
        const val MAX_MODELS = 1000
    }
}
