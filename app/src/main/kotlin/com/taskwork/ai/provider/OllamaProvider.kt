package com.taskwork.ai.provider

import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.network.HttpExecutor
import com.taskwork.ai.network.ProviderErrorKind
import com.taskwork.ai.network.ProviderException
import com.taskwork.ai.network.StreamingExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Native Ollama adapter (`POST /api/chat`).
 *
 * Ollama needs no API key, accepts images as base64 strings on a message, and streams NDJSON
 * rather than SSE: one complete JSON object per line.
 *
 * Recent Ollama versions accept the same function-tool shape as OpenAI (`tools` in the request,
 * `message.tool_calls` in the reply). Older servers reject the field with HTTP 400; the agent
 * loop detects that and falls back to the compatible JSON action protocol for the rest of the
 * run instead of failing the task.
 */
class OllamaProvider(
    override val config: ProviderConfig,
    private val http: HttpExecutor,
    private val streaming: StreamingExecutor
) : AIProvider {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        isLenient = true
    }

    override suspend fun sendMessage(messages: List<ChatMessage>): ProviderReply =
        complete(messages, emptyList(), maxTokens = null, jsonMode = false, temperature = null)

    override suspend fun sendMultimodalMessage(request: MultimodalRequest): ProviderReply =
        complete(request.messages, request.images, maxTokens = null, jsonMode = false, temperature = null)

    override suspend fun requestAction(request: MultimodalRequest): ProviderReply {
        val reply = complete(
            request.messages,
            request.images,
            maxTokens = ACTION_MAX_TOKENS,
            jsonMode = config.capabilities.supportsStructuredOutput && request.tools.isEmpty(),
            temperature = 0.0,
            tools = request.tools
        )
        return reply.copy(actionJson = if (reply.hasToolCalls) null else reply.text)
    }

    override val supportsActionStreaming: Boolean get() = true

    /**
     * Ollama's NDJSON stream carries the same `message.content` and `message.tool_calls`
     * shape as the blocking reply. Content deltas are forwarded immediately; a tool call
     * that is already complete in a chunk is forwarded at the same point.
     */
    override fun streamAction(request: MultimodalRequest): Flow<ProviderActionStreamEvent> = flow {
        val body = json.encodeToString(
            OllamaRequest.serializer(),
            buildRequest(
                request.messages,
                request.images,
                maxTokens = ACTION_MAX_TOKENS,
                jsonMode = config.capabilities.supportsStructuredOutput && request.tools.isEmpty(),
                temperature = 0.0,
                tools = request.tools
            ).copy(stream = true)
        )
        val content = StringBuilder()
        val toolCalls = ArrayList<ToolCall>()
        val emittedToolKeys = HashSet<String>()
        var usage = TokenUsage()
        var done = false
        streaming.streamLines(endpointUrl(), requestHeaders(), body).collect { line ->
            if (line.isBlank()) return@collect
            val parsed = runCatching {
                json.decodeFromString(OllamaResponse.serializer(), line)
            }.getOrNull() ?: return@collect
            parsed.error?.let { throw ProviderException(ProviderErrorKind.BAD_REQUEST, it) }
            val text = parsed.message?.content.orEmpty()
            if (text.isNotEmpty()) {
                content.append(text)
                emit(ProviderActionStreamEvent.ContentDelta(text))
            }
            parsed.message?.toolCalls.orEmpty().forEachIndexed { index, call ->
                val normalized = ToolCall(
                    id = call.id ?: "ollama_stream_${index}_${call.function.name.hashCode()}",
                    name = call.function.name,
                    argumentsJson = call.function.arguments.toString()
                )
                val key = "${normalized.id}|${normalized.name}|${normalized.argumentsJson}"
                if (emittedToolKeys.add(key)) {
                    toolCalls += normalized
                    emit(ProviderActionStreamEvent.ToolCallReady(normalized))
                }
            }
            if (parsed.done) {
                done = true
                usage = TokenUsage(
                    promptTokens = parsed.promptEvalCount,
                    completionTokens = parsed.evalCount,
                    totalTokens = parsed.promptEvalCount + parsed.evalCount
                )
            }
        }
        val finalText = content.toString()
        emit(
            ProviderActionStreamEvent.Completed(
                ProviderReply(
                    text = finalText,
                    actionJson = finalText.takeIf { toolCalls.isEmpty() },
                    usage = usage,
                    finishReason = if (done) "stop" else null,
                    toolCalls = toolCalls,
                    providerName = config.name,
                    modelName = config.modelName
                )
            )
        )
    }

    override fun streamResponse(messages: List<ChatMessage>): Flow<String> =
        streamResponseWithUsage(messages)
            .filterIsInstance<ProviderStreamEvent.Text>()
            .map { it.text }

    /** Ollama reports final prompt/eval counts on the terminal `done: true` NDJSON object. */
    override fun streamResponseWithUsage(
        messages: List<ChatMessage>
    ): Flow<ProviderStreamEvent> = flow {
        val body = json.encodeToString(
            OllamaRequest.serializer(),
            buildRequest(messages, emptyList(), maxTokens = null, jsonMode = false, temperature = null)
                .copy(stream = true)
        )
        var usage = TokenUsage()
        streaming.streamLines(endpointUrl(), requestHeaders(), body).collect { line ->
            if (line.isBlank()) return@collect
            val parsed = runCatching {
                json.decodeFromString(OllamaResponse.serializer(), line)
            }.getOrNull() ?: return@collect
            parsed.error?.let { throw ProviderException(ProviderErrorKind.BAD_REQUEST, it) }
            if (parsed.done) {
                usage = TokenUsage(
                    promptTokens = parsed.promptEvalCount,
                    completionTokens = parsed.evalCount,
                    totalTokens = parsed.promptEvalCount + parsed.evalCount
                )
            }
            val text = parsed.message?.content
            if (!text.isNullOrEmpty()) emit(ProviderStreamEvent.Text(text))
        }
        if (usage.billedTokens > 0) {
            emit(ProviderStreamEvent.Usage(UsageSample(config.name, config.modelName, usage)))
        }
    }

    override suspend fun warmUp() {
        ProviderWireSupport.warmUp(http, config.baseUrl)
    }

    override suspend fun testConnection(): ConnectionResult {
        val startedAt = System.nanoTime()
        return try {
            val probe = complete(
                listOf(ChatMessage(ChatRole.USER, "ping")),
                emptyList(),
                maxTokens = 16,
                jsonMode = false,
                temperature = 0.0
            )
            ConnectionResult(
                connected = true,
                message = "Ollama 连接成功：${probe.text.take(40)}",
                capabilities = config.capabilities,
                latencyMs = ProviderWireSupport.elapsedMsSince(startedAt)
            )
        } catch (e: Exception) {
            ConnectionResult(
                connected = false,
                message = e.message ?: e.javaClass.simpleName,
                latencyMs = ProviderWireSupport.elapsedMsSince(startedAt)
            )
        }
    }

    override fun getModelCapabilities() = config.capabilities

    // ---- wire -----------------------------------------------------------------------------------

    internal fun buildRequest(
        messages: List<ChatMessage>,
        images: List<ImageRef>,
        maxTokens: Int?,
        jsonMode: Boolean,
        temperature: Double?,
        tools: List<ToolDefinition> = emptyList()
    ): OllamaRequest {
        val mapped = messages.map { message ->
            when {
                message.role == ChatRole.TOOL -> OllamaMessage(
                    role = "tool",
                    content = message.content
                )

                message.role == ChatRole.ASSISTANT && message.toolCalls.isNotEmpty() -> OllamaMessage(
                    role = "assistant",
                    content = message.content,
                    toolCalls = message.toolCalls.map { call ->
                        OllamaToolCall(
                            function = OllamaFunctionCall(
                                name = call.name,
                                arguments = parseArguments(call.argumentsJson)
                            )
                        )
                    }
                )

                else -> OllamaMessage(
                    role = when (message.role) {
                        ChatRole.ASSISTANT -> "assistant"
                        ChatRole.SYSTEM -> "system"
                        else -> "user"
                    },
                    content = message.content
                )
            }
        }.toMutableList()

        if (images.isNotEmpty()) {
            val encoded = images.map { it.base64Jpeg }
            val lastUser = mapped.indexOfLast { it.role == "user" }
            if (lastUser >= 0) {
                mapped[lastUser] = mapped[lastUser].copy(images = encoded)
            } else {
                mapped.add(OllamaMessage(role = "user", content = "", images = encoded))
            }
        }

        val options = if (maxTokens == null && temperature == null) null else OllamaOptions(
            temperature = temperature,
            numPredict = maxTokens
        )

        return OllamaRequest(
            model = config.modelName,
            messages = mapped,
            stream = false,
            format = if (jsonMode && tools.isEmpty()) "json" else null,
            options = options,
            tools = tools.takeIf { it.isNotEmpty() }?.map { tool ->
                OllamaTool(
                    function = OllamaFunction(
                        name = tool.name,
                        description = tool.description,
                        parameters = tool.parameters
                    )
                )
            }
        )
    }

    private suspend fun complete(
        messages: List<ChatMessage>,
        images: List<ImageRef>,
        maxTokens: Int?,
        jsonMode: Boolean,
        temperature: Double?,
        tools: List<ToolDefinition> = emptyList()
    ): ProviderReply {
        val request = buildRequest(messages, images, maxTokens, jsonMode, temperature, tools)
        val body = json.encodeToString(OllamaRequest.serializer(), request)
        val result = http.postWithHeaders(endpointUrl(), requestHeaders(), body)
        val payload = ProviderWireSupport.bodyOrThrow(result)
        return parseSuccess(payload)
    }

    private fun parseSuccess(payload: String): ProviderReply {
        val parsed = try {
            json.decodeFromString(OllamaResponse.serializer(), payload)
        } catch (e: Exception) {
            throw ProviderException(
                ProviderErrorKind.PARSE,
                "无法解析 Ollama 响应：${e.message ?: "格式错误"}"
            )
        }
        parsed.error?.let { throw ProviderException(ProviderErrorKind.BAD_REQUEST, "Ollama：$it") }
        val text = parsed.message?.content.orEmpty()
        val toolCalls = parsed.message?.toolCalls.orEmpty().mapIndexed { index, call ->
            ToolCall(
                id = call.id ?: "ollama_${index}_${call.function.name.hashCode()}",
                name = call.function.name,
                argumentsJson = call.function.arguments.toString()
            )
        }
        if (text.isBlank() && toolCalls.isEmpty()) {
            throw ProviderException(ProviderErrorKind.EMPTY_RESPONSE, "Ollama 返回了空内容")
        }
        return ProviderReply(
            text = text,
            usage = TokenUsage(
                promptTokens = parsed.promptEvalCount,
                completionTokens = parsed.evalCount,
                totalTokens = parsed.promptEvalCount + parsed.evalCount
            ),
            finishReason = if (parsed.done) "stop" else null,
            toolCalls = toolCalls,
            providerName = config.name,
            modelName = config.modelName
        )
    }

    private fun parseArguments(raw: String): JsonObject = runCatching {
        json.parseToJsonElement(raw.ifBlank { "{}" }).let {
            it as? JsonObject ?: JsonObject(emptyMap())
        }
    }.getOrElse { JsonObject(emptyMap()) }

    internal fun endpointUrl(): String {
        val base = config.baseUrl.trim().trimEnd('/')
        return if (base.endsWith("/api/chat", ignoreCase = true)) base else "$base/api/chat"
    }

    internal fun tagsUrl(): String {
        val base = config.baseUrl.trim().trimEnd('/')
        return when {
            base.endsWith("/api/chat", ignoreCase = true) -> base.removeSuffix("/api/chat") + "/api/tags"
            base.endsWith("/api", ignoreCase = true) -> "$base/tags"
            else -> "$base/api/tags"
        }
    }

    internal fun requestHeaders(): Map<String, String> = buildMap {
        if (!config.apiKey.isNullOrEmpty()) put("Authorization", "Bearer ${config.apiKey}")
        putAll(config.customHeaders)
    }

    companion object {
        const val ACTION_MAX_TOKENS = 512
    }
}

// ---- DTOs ---------------------------------------------------------------------------------------

@Serializable
internal data class OllamaRequest(
    @SerialName("model") val model: String,
    @SerialName("messages") val messages: List<OllamaMessage>,
    @SerialName("stream") val stream: Boolean = false,
    @SerialName("format") val format: String? = null,
    @SerialName("options") val options: OllamaOptions? = null,
    @SerialName("tools") val tools: List<OllamaTool>? = null
)

@Serializable
internal data class OllamaMessage(
    @SerialName("role") val role: String,
    @SerialName("content") val content: String = "",
    @SerialName("images") val images: List<String>? = null,
    @SerialName("tool_calls") val toolCalls: List<OllamaToolCall>? = null
)

@Serializable
internal data class OllamaTool(
    @SerialName("type") val type: String = "function",
    @SerialName("function") val function: OllamaFunction
)

@Serializable
internal data class OllamaFunction(
    @SerialName("name") val name: String,
    @SerialName("description") val description: String,
    @SerialName("parameters") val parameters: JsonObject
)

@Serializable
internal data class OllamaToolCall(
    @SerialName("id") val id: String? = null,
    @SerialName("type") val type: String = "function",
    @SerialName("function") val function: OllamaFunctionCall
)

@Serializable
internal data class OllamaFunctionCall(
    @SerialName("name") val name: String,
    @SerialName("arguments") val arguments: JsonObject = JsonObject(emptyMap())
)

@Serializable
internal data class OllamaOptions(
    @SerialName("temperature") val temperature: Double? = null,
    @SerialName("num_predict") val numPredict: Int? = null
)

@Serializable
internal data class OllamaResponse(
    @SerialName("message") val message: OllamaMessage? = null,
    @SerialName("done") val done: Boolean = false,
    @SerialName("prompt_eval_count") val promptEvalCount: Int = 0,
    @SerialName("eval_count") val evalCount: Int = 0,
    @SerialName("error") val error: String? = null
)