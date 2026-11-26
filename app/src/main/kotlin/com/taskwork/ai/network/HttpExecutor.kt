package com.taskwork.ai.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The narrow transport seam the provider needs. Keeping it this small means the whole
 * request/response/failover logic can be unit tested with a fake executor instead of
 * a live network.
 */
interface HttpExecutor {
    suspend fun post(url: String, bearerToken: String?, jsonBody: String): HttpResult

    /** POST with a full header map (Anthropic's x-api-key, Gemini's x-goog-api-key, ...). */
    suspend fun postWithHeaders(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): HttpResult = post(url, authorization(headers), jsonBody)

    /** GET with headers, used by model discovery (`/models`, `/api/tags`). */
    suspend fun get(url: String, headers: Map<String, String>): HttpResult =
        HttpResult(0, null, networkError = "当前传输不支持 GET 请求")

    companion object {
        fun authorization(headers: Map<String, String>): String? =
            headers.entries.firstOrNull { it.key.equals("Authorization", ignoreCase = true) }?.value
    }
}

/**
 * @param code HTTP status when a response was received; 0 when the request never got one.
 */
data class HttpResult(
    val code: Int,
    val body: String?,
    val networkError: String? = null,
    val timedOut: Boolean = false,
    /** Wall-clock time spent on the request; useful for latency diagnostics. */
    val elapsedMs: Long = 0L
) {
    val hasResponse: Boolean get() = code > 0
}

/** OkHttp-backed transport. Timeouts are explicit so a hung endpoint cannot block the loop. */
class OkHttpExecutor(
    private val client: OkHttpClient = defaultClient()
) : HttpExecutor {

    /**
     * @param bearerToken the full Authorization header value, e.g. `Bearer sk-...`;
     *   null/blank means no auth header.
     */
    override suspend fun post(
        url: String,
        bearerToken: String?,
        jsonBody: String
    ): HttpResult = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url)
        if (!bearerToken.isNullOrEmpty()) builder.header("Authorization", bearerToken)
        builder.post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
        execute(builder.build())
    }

    override suspend fun postWithHeaders(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): HttpResult = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url)
        applyHeaders(builder, headers)
        builder.post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
        execute(builder.build())
    }

    override suspend fun get(
        url: String,
        headers: Map<String, String>
    ): HttpResult = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).get()
        applyHeaders(builder, headers)
        execute(builder.build())
    }

    private fun execute(request: Request): HttpResult {
        val startedAt = System.nanoTime()
        fun elapsed() = (System.nanoTime() - startedAt) / 1_000_000
        return try {
            client.newCall(request).execute().use { response ->
                HttpResult(
                    code = response.code,
                    body = response.body.string(),
                    elapsedMs = elapsed()
                )
            }
        } catch (e: SocketTimeoutException) {
            HttpResult(
                0,
                null,
                networkError = "请求超时：${e.message ?: "未在限定时间内响应"}",
                timedOut = true,
                elapsedMs = elapsed()
            )
        } catch (e: IOException) {
            HttpResult(
                0,
                null,
                networkError = "网络错误：${e.message ?: "无法连接到服务"}",
                elapsedMs = elapsed()
            )
        }
    }

    private fun applyHeaders(builder: Request.Builder, headers: Map<String, String>) {
        headers.forEach { (name, value) ->
            if (isSafeHeader(name, value)) builder.header(name, value)
        }
    }

    /** Last line of defence against header injection from a hand-edited config. */
    private fun isSafeHeader(name: String, value: String): Boolean {
        if (name.isBlank() || value.isBlank()) return false
        if (!HEADER_NAME.matches(name.trim())) return false
        if (name.trim().lowercase() in FORBIDDEN_HEADERS) return false
        return !value.contains('\r') && !value.contains('\n')
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val HEADER_NAME = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$")
        private val FORBIDDEN_HEADERS =
            setOf("host", "content-length", "content-type", "connection", "transfer-encoding")

        /** One client for normal (non-streaming) requests. */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            // Whole-call deadline: readTimeout only covers the gap between bytes, so a
            // gateway that trickles keep-alives can still hold a request open forever.
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        /**
         * Streaming needs a much longer read timeout: a single generation can legitimately
         * take minutes, and the 30s ceiling used for normal calls would cut it off mid-answer.
         */
        fun defaultStreamingClient(): OkHttpClient = defaultClient()
            .newBuilder()
            .readTimeout(STREAM_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            // Streaming is user-facing chat, not an agent action; it must not inherit the
            // short action-call deadline.
            .callTimeout(0, TimeUnit.SECONDS)
            .build()

        private const val CONNECT_TIMEOUT_SECONDS = 15L
        private const val READ_TIMEOUT_SECONDS = 60L
        private const val CALL_TIMEOUT_SECONDS = 30L
        private const val STREAM_READ_TIMEOUT_SECONDS = 300L
    }
}
