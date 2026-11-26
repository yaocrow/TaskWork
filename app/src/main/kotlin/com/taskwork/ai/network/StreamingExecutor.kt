package com.taskwork.ai.network

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.job
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Transport seam for streaming requests. */
interface StreamingExecutor {

    /** OpenAI-style SSE stream reduced to text deltas. */
    fun stream(url: String, authHeader: String?, jsonBody: String): Flow<String> =
        streamWithHeaders(
            url,
            if (authHeader.isNullOrEmpty()) emptyMap() else mapOf("Authorization" to authHeader),
            jsonBody
        )

    /** OpenAI-style SSE stream with an arbitrary header map. */
    fun streamWithHeaders(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): Flow<String> = streamLines(url, headers, jsonBody).mapNotNull { line ->
        (SseParser.parseLine(line) as? SseEvent.Token)?.text
    }

    /**
     * Raw response lines. OpenAI/Anthropic/Gemini speak SSE (`data: {...}`), Ollama speaks
     * NDJSON (one JSON object per line), so higher layers decide how to decode each line.
     */
    fun streamLines(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): Flow<String> = throw UnsupportedOperationException("当前传输不支持原始流")
}

/**
 * Real streaming over OkHttp. The response body is read line by line, so tokens are emitted as
 * they arrive rather than after completion.
 *
 * Cancellation is real: when the collecting coroutine is cancelled (user pressed "停止生成",
 * chat screen left, ViewModel cleared) the underlying OkHttp call is cancelled immediately and
 * the socket is torn down instead of being read to completion in the background.
 */
class OkHttpStreamingExecutor(
    private val client: OkHttpClient
) : StreamingExecutor {

    override fun streamLines(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): Flow<String> = flow {
        val builder = Request.Builder().url(url)
        headers.forEach { (name, value) ->
            if (isSafeHeader(name, value)) builder.header(name, value)
        }
        builder.header("Accept", "text/event-stream")
        builder.post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))

        val call = client.newCall(builder.build())
        // Tear down the socket as soon as the consumer goes away.
        currentCoroutineContext().job.invokeOnCompletion { call.cancel() }

        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw ProviderException(
                        kindForStatus(resp.code),
                        "流式请求失败（HTTP ${resp.code}）",
                        resp.code
                    )
                }
                val source = resp.body.source()
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    emit(line)
                }
            }
        } catch (e: IOException) {
            // A cancelled call surfaces as an IOException; re-raise cancellation as such so
            // callers can distinguish "user stopped" from "network broke".
            currentCoroutineContext().ensureActive()
            throw ProviderException(
                ProviderErrorKind.NETWORK,
                "流式连接中断：${e.message ?: "网络错误"}"
            )
        }
    }.flowOn(Dispatchers.IO)

    private fun isSafeHeader(name: String, value: String): Boolean {
        if (name.isBlank() || value.isBlank()) return false
        if (!HEADER_NAME.matches(name.trim())) return false
        return !value.contains('\r') && !value.contains('\n')
    }

    private fun kindForStatus(code: Int): ProviderErrorKind = when (code) {
        429 -> ProviderErrorKind.RATE_LIMIT
        401, 403 -> ProviderErrorKind.AUTH
        in 500..599 -> ProviderErrorKind.SERVER
        else -> ProviderErrorKind.BAD_REQUEST
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val HEADER_NAME = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$")
    }
}
