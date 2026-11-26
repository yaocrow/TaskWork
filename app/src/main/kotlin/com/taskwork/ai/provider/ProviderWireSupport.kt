package com.taskwork.ai.provider

import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.network.HttpExecutor
import com.taskwork.ai.network.HttpResult
import com.taskwork.ai.network.ProviderErrorKind
import com.taskwork.ai.network.ProviderException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Small shared helpers for the native wire protocols. Keeping status classification and key
 * checks in one place means Anthropic, Gemini and Ollama report failures exactly like the
 * OpenAI adapter, so the failover layer and the UI behave consistently.
 */
internal object ProviderWireSupport {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun requireKey(config: ProviderConfig, headerName: String) {
        if (config.apiKey.isNullOrEmpty() && config.needsApiKey) {
            throw ProviderException(
                ProviderErrorKind.AUTH,
                "供应商「${config.name}」未配置 API Key（请求头 $headerName），请先在设置中填写"
            )
        }
    }

    /** Throws for non-2xx / transport errors; returns the response body for 2xx. */
    fun bodyOrThrow(result: HttpResult): String {
        if (!result.hasResponse) {
            val kind = if (result.timedOut) ProviderErrorKind.TIMEOUT else ProviderErrorKind.NETWORK
            throw ProviderException(kind, result.networkError ?: "无法连接到模型服务")
        }
        val payload = result.body.orEmpty()
        if (result.code in 200..299) return payload

        val message = vendorMessage(payload)
        throw when (result.code) {
            429 -> ProviderException(
                ProviderErrorKind.RATE_LIMIT,
                message ?: "请求过于频繁（限流），请稍后重试",
                429
            )

            401, 403 -> ProviderException(
                ProviderErrorKind.AUTH,
                message ?: "API Key 无效或无权限（${result.code}）",
                result.code
            )

            in 500..599 -> ProviderException(
                ProviderErrorKind.SERVER,
                message ?: "模型服务暂时异常（${result.code}）",
                result.code
            )

            else -> ProviderException(
                ProviderErrorKind.BAD_REQUEST,
                message ?: "请求被拒绝（${result.code}）",
                result.code
            )
        }
    }

    fun vendorMessage(payload: String): String? = try {
        when (val error = json.parseToJsonElement(payload).jsonObject["error"]) {
            is JsonObject -> error["message"]?.jsonPrimitive?.content
            is JsonPrimitive -> error.content
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    /**
     * Best-effort connection warm-up: a plain GET to the origin (no auth, no model call).
     * A 401/404 still proves the TCP + TLS + HTTP/2 path is ready, and OkHttp keeps the
     * connection in its pool for the real request.
     */
    suspend fun warmUp(executor: HttpExecutor, baseUrl: String) {
        val origin = originOf(baseUrl) ?: return
        runCatching { executor.get("$origin/", emptyMap()) }
    }

    /** scheme://host[:port] of a base URL; null for blank or non-HTTP input. */
    fun originOf(baseUrl: String): String? = try {
        val uri = java.net.URI(baseUrl.trim())
        val scheme = uri.scheme?.lowercase()
        val host = uri.host
        if ((scheme == "http" || scheme == "https") && !host.isNullOrBlank()) {
            buildString {
                append(scheme).append("://").append(host)
                if (uri.port > 0) append(':').append(uri.port)
            }
        } else {
            null
        }
    } catch (e: Exception) {
        null
    }
    fun elapsedMsSince(startedAtNanos: Long): Long =
        (System.nanoTime() - startedAtNanos) / 1_000_000

    /** Strips a trailing slash and an optional already-present path suffix. */
    fun joinEndpoint(baseUrl: String, suffix: String): String {
        val base = baseUrl.trim().trimEnd('/')
        if (base.endsWith(suffix, ignoreCase = true)) return base
        return "$base/${suffix.trimStart('/')}"
    }

    /** Removes a leading `data:` prefix and surrounding whitespace from an SSE line. */
    fun ssePayload(line: String): String? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith(":")) return null
        if (trimmed.startsWith("event:")) return null
        if (trimmed.startsWith("id:")) return null
        if (trimmed.startsWith("retry:")) return null
        val payload = if (trimmed.startsWith("data:")) trimmed.removePrefix("data:").trim() else trimmed
        if (payload.isEmpty() || payload == "[DONE]") return null
        return payload
    }
}
