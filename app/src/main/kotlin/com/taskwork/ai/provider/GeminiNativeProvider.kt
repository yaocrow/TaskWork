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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Native Google Gemini adapter (`POST /v1beta/models/{model}:generateContent`).
 *
 * Gemini's request shape is close to Anthropic's but not identical: roles are `user`/`model`,
 * images are `inlineData` parts inside a content turn, and the system prompt lives in
 * `systemInstruction`. Structured output is requested with `responseMimeType=application/json`.
 *
 * Native tool calls use `functionDeclarations` in the request and `functionCall` parts in the
 * response. Gemini does not return a call id, so the adapter assigns a stable synthetic id for
 * the agent loop; ids only need to be unique within one reply because each phone step is a
 * fresh observation request.
 */
class GeminiNativeProvider(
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
        // Gemini can either force JSON or expose functions; it cannot do both in one request.
        val jsonMode = config.capabilities.supportsStructuredOutput && request.tools.isEmpty()
        val reply = try {
            complete(
                request.messages,
                request.images,
                maxTokens = ACTION_MAX_TOKENS,
                jsonMode = jsonMode,
                temperature = 0.0,
                tools = request.tools
            )
        } catch (e: ProviderException) {
            if (e.kind == ProviderErrorKind.EMPTY_RESPONSE &&
                e.message.orEmpty().contains("MAX_TOKENS", ignoreCase = true)
            ) {
                complete(
                    request.messages,
                    request.images,
                    maxTokens = ACTION_RETRY_TOKENS,
                    jsonMode = jsonMode,
                    temperature = 0.0,
                    tools = request.tools
                )
            } else {
                throw e
            }
        }
        return reply.copy(actionJson = if (reply.hasToolCalls) null else reply.text)
    }

    override val supportsActionStreaming: Boolean get() = true

    /**
     * Gemini SSE emits text parts and complete functionCall parts. Text is forwarded delta
     * by delta; each functionCall becomes executable as soon as its part arrives.
     */
    override fun streamAction(request: MultimodalRequest): Flow<ProviderActionStreamEvent> = flow {
        ProviderWireSupport.requireKey(config, "x-goog-api-key")
        val jsonMode = config.capabilities.supportsStructuredOutput && request.tools.isEmpty()
        val body = json.encodeToString(
            GeminiRequest.serializer(),
            buildRequest(
                request.messages,
                request.images,
                maxTokens = ACTION_MAX_TOKENS,
                jsonMode = jsonMode,
                temperature = 0.0,
                tools = request.tools
            )
        )
        val text = StringBuilder()
        val toolCalls = ArrayList<ToolCall>()
        val emittedToolKeys = HashSet<String>()
        var usage = TokenUsage()
        var finishReason: String? = null
        var done = false

        streaming.streamLines(streamEndpointUrl(), requestHeaders(), body).collect { line ->
            val payload = ProviderWireSupport.ssePayload(line) ?: return@collect
            val parsed = runCatching {
                json.decodeFromString(GeminiResponse.serializer(), payload)
            }.getOrNull() ?: return@collect
            parsed.promptFeedback?.blockReason?.let { reason ->
                throw ProviderException(ProviderErrorKind.BAD_REQUEST, "Gemini 拒绝生成：$reason")
            }
            parsed.usageMetadata?.let { reported ->
                usage = TokenUsage(
                    promptTokens = reported.promptTokenCount,
                    completionTokens = reported.candidatesTokenCount,
                    totalTokens = reported.totalTokenCount
                )
            }
            val candidate = parsed.candidates.firstOrNull()
            candidate?.finishReason?.let {
                finishReason = it
                done = true
            }
            candidate?.content?.parts.orEmpty().forEachIndexed { index, part ->
                part.text?.takeIf { it.isNotEmpty() }?.let {
                    text.append(it)
                    emit(ProviderActionStreamEvent.ContentDelta(it))
                }
                val call = part.functionCall ?: return@forEachIndexed
                val toolCall = ToolCall(
                    id = "gemini_stream_${index}_${call.name.hashCode()}",
                    name = call.name,
                    argumentsJson = call.args.toString()
                )
                if (emittedToolKeys.add(toolCall.id)) {
                    toolCalls += toolCall
                    emit(ProviderActionStreamEvent.ToolCallReady(toolCall))
                }
            }
        }

        val finalText = text.toString()
        emit(
            ProviderActionStreamEvent.Completed(
                ProviderReply(
                    text = finalText,
                    actionJson = finalText.takeIf { toolCalls.isEmpty() },
                    usage = usage,
                    finishReason = finishReason ?: if (done) "stop" else null,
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

    /**
     * Gemini puts cumulative usageMetadata on one or more stream chunks. The last reported
     * value is emitted once after the stream, so one chat turn creates one usage row.
     */
    override fun streamResponseWithUsage(
        messages: List<ChatMessage>
    ): Flow<ProviderStreamEvent> = flow {
        ProviderWireSupport.requireKey(config, "x-goog-api-key")
        val body = json.encodeToString(
            GeminiRequest.serializer(),
            buildRequest(messages, emptyList(), maxTokens = null, jsonMode = false, temperature = null)
        )
        var usage = TokenUsage()
        streaming.streamLines(streamEndpointUrl(), requestHeaders(), body).collect { line ->
            val payload = ProviderWireSupport.ssePayload(line) ?: return@collect
            val parsed = runCatching {
                json.decodeFromString(GeminiResponse.serializer(), payload)
            }.getOrNull() ?: return@collect
            parsed.promptFeedback?.blockReason?.let { reason ->
                throw ProviderException(ProviderErrorKind.BAD_REQUEST, "Gemini 拒绝生成：$reason")
            }
            parsed.usageMetadata?.let { reported ->
                usage = TokenUsage(
                    promptTokens = reported.promptTokenCount,
                    completionTokens = reported.candidatesTokenCount,
                    totalTokens = reported.totalTokenCount
                )
            }
            val text = parsed.candidates.firstOrNull()
                ?.content?.parts.orEmpty()
                .mapNotNull { it.text }
                .joinToString("")
            if (text.isNotEmpty()) emit(ProviderStreamEvent.Text(text))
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
                message = "Gemini 连接成功：${probe.text.take(40)}",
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
    ): GeminiRequest {
        val system = messages.filter { it.role == ChatRole.SYSTEM }
            .joinToString("\n\n") { it.content }
            .takeIf { it.isNotBlank() }

        val contents = mergeAdjacent(messages.filter { it.role != ChatRole.SYSTEM })
            .map { message ->
                when {
                    message.role == ChatRole.ASSISTANT && message.toolCalls.isNotEmpty() ->
                        GeminiContent(
                            role = "model",
                            parts = buildList {
                                if (message.content.isNotBlank()) {
                                    add(GeminiPart(text = message.content))
                                }
                                message.toolCalls.forEach { call ->
                                    add(
                                        GeminiPart(
                                            functionCall = GeminiFunctionCall(
                                                name = call.name,
                                                args = parseArguments(call.argumentsJson)
                                            )
                                        )
                                    )
                                }
                            }.ifEmpty { listOf(GeminiPart(text = " ")) }
                        )

                    message.role == ChatRole.TOOL -> GeminiContent(
                        role = "user",
                        parts = listOf(
                            GeminiPart(
                                functionResponse = GeminiFunctionResponse(
                                    name = message.toolName ?: "tool",
                                    response = buildJsonObject { put("result", message.content) }
                                )
                            )
                        )
                    )

                    else -> GeminiContent(
                        role = if (message.role == ChatRole.ASSISTANT) "model" else "user",
                        parts = listOf(GeminiPart(text = message.content.ifEmpty { " " }))
                    )
                }
            }.toMutableList()

        if (images.isNotEmpty()) {
            val imageParts = images.map { image ->
                GeminiPart(inlineData = GeminiInlineData(mimeType = image.mimeType, data = image.base64Jpeg))
            }
            val lastUser = contents.indexOfLast { it.role == "user" }
            if (lastUser >= 0) {
                contents[lastUser] = contents[lastUser].copy(parts = imageParts + contents[lastUser].parts)
            } else {
                contents.add(GeminiContent(role = "user", parts = imageParts))
            }
        }

        val generationConfig = if (maxTokens == null && temperature == null && !jsonMode) {
            null
        } else {
            GeminiGenerationConfig(
                temperature = temperature,
                maxOutputTokens = maxTokens,
                responseMimeType = if (jsonMode && tools.isEmpty()) "application/json" else null
            )
        }

        return GeminiRequest(
            systemInstruction = system?.let { GeminiContent(role = null, parts = listOf(GeminiPart(text = it))) },
            contents = contents,
            generationConfig = generationConfig,
            tools = tools.takeIf { it.isNotEmpty() }?.map { tool ->
                GeminiTool(
                    functionDeclarations = listOf(
                        GeminiFunctionDeclaration(
                            name = tool.name,
                            description = tool.description,
                            parameters = sanitizeSchema(tool.parameters)
                        )
                    )
                )
            }
        )
    }

    private fun mergeAdjacent(messages: List<ChatMessage>): List<ChatMessage> {
        val result = mutableListOf<ChatMessage>()
        for (message in messages) {
            val previous = result.lastOrNull()
            val sameRole = previous != null &&
                (previous.role == ChatRole.ASSISTANT) == (message.role == ChatRole.ASSISTANT) &&
                previous.role != ChatRole.TOOL && message.role != ChatRole.TOOL &&
                previous.toolCalls.isEmpty() && message.toolCalls.isEmpty()
            if (sameRole) {
                result[result.lastIndex] = previous.copy(
                    content = listOf(previous.content, message.content)
                        .filter { it.isNotBlank() }
                        .joinToString("\n")
                )
            } else {
                result.add(message)
            }
        }
        return result
    }

    private suspend fun complete(
        messages: List<ChatMessage>,
        images: List<ImageRef>,
        maxTokens: Int?,
        jsonMode: Boolean,
        temperature: Double?,
        tools: List<ToolDefinition> = emptyList()
    ): ProviderReply {
        ProviderWireSupport.requireKey(config, "x-goog-api-key")
        val request = buildRequest(messages, images, maxTokens, jsonMode, temperature, tools)
        val body = json.encodeToString(GeminiRequest.serializer(), request)
        val result = http.postWithHeaders(endpointUrl(), requestHeaders(), body)
        val payload = ProviderWireSupport.bodyOrThrow(result)
        return parseSuccess(payload)
    }

    private fun parseSuccess(payload: String): ProviderReply {
        val parsed = try {
            json.decodeFromString(GeminiResponse.serializer(), payload)
        } catch (e: Exception) {
            throw ProviderException(
                ProviderErrorKind.PARSE,
                "无法解析 Gemini 响应：${e.message ?: "格式错误"}"
            )
        }
        parsed.promptFeedback?.blockReason?.let { reason ->
            throw ProviderException(ProviderErrorKind.BAD_REQUEST, "Gemini 拒绝生成：$reason")
        }
        val candidate = parsed.candidates.firstOrNull()
        val parts = candidate?.content?.parts.orEmpty()
        val text = parts.mapNotNull { it.text }.joinToString("")
        val toolCalls = parts.mapIndexedNotNull { index, part ->
            val call = part.functionCall ?: return@mapIndexedNotNull null
            ToolCall(
                id = "gemini_${index}_${call.name.hashCode()}",
                name = call.name,
                argumentsJson = call.args.toString()
            )
        }
        if (text.isBlank() && toolCalls.isEmpty()) {
            throw ProviderException(
                ProviderErrorKind.EMPTY_RESPONSE,
                "Gemini 返回了空内容（finishReason=${candidate?.finishReason ?: "未知"}）"
            )
        }
        return ProviderReply(
            text = text,
            usage = TokenUsage(
                promptTokens = parsed.usageMetadata?.promptTokenCount ?: 0,
                completionTokens = parsed.usageMetadata?.candidatesTokenCount ?: 0,
                totalTokens = parsed.usageMetadata?.totalTokenCount ?: 0
            ),
            finishReason = candidate?.finishReason,
            toolCalls = toolCalls,
            providerName = config.name,
            modelName = config.modelName
        )
    }

    /**
     * Gemini's function schema is an OpenAPI subset and rejects a few JSON-Schema keywords
     * that OpenAI/Anthropic accept (most notably `additionalProperties`). Strip them so the
     * same catalogue can be projected into all four protocols.
     */
    private fun sanitizeSchema(schema: JsonObject): JsonObject = buildJsonObject {
        schema.forEach { (key, value) ->
            if (key == "additionalProperties" || key == "\$schema") return@forEach
            put(
                key,
                when (value) {
                    is JsonObject -> sanitizeSchema(value)
                    is JsonArray -> JsonArray(value.map { item ->
                        if (item is JsonObject) sanitizeSchema(item) else item
                    })
                    else -> value
                }
            )
        }
    }

    private fun parseArguments(raw: String): JsonObject = runCatching {
        json.parseToJsonElement(raw.ifBlank { "{}" }).jsonObject
    }.getOrElse { buildJsonObject { } }

    internal fun endpointUrl(): String = modelEndpoint("generateContent")

    internal fun streamEndpointUrl(): String = modelEndpoint("streamGenerateContent") + "?alt=sse"

    private fun modelEndpoint(method: String): String {
        val base = config.baseUrl.trim().trimEnd('/')
        val apiRoot = when {
            base.endsWith("/models", ignoreCase = true) -> base.removeSuffix("/models")
            base.contains("/v1beta", ignoreCase = true) || base.contains("/v1", ignoreCase = true) -> base
            else -> "$base/v1beta"
        }
        val model = config.modelName.trim().removePrefix("models/")
        return "$apiRoot/models/$model:$method"
    }

    internal fun requestHeaders(): Map<String, String> = buildMap {
        if (!config.apiKey.isNullOrEmpty()) put("x-goog-api-key", config.apiKey)
        putAll(config.customHeaders)
    }

    companion object {
        const val ACTION_MAX_TOKENS = 512
        const val ACTION_RETRY_TOKENS = 2048
    }
}

// ---- DTOs ---------------------------------------------------------------------------------------

@Serializable
internal data class GeminiRequest(
    @SerialName("systemInstruction") val systemInstruction: GeminiContent? = null,
    @SerialName("contents") val contents: List<GeminiContent>,
    @SerialName("generationConfig") val generationConfig: GeminiGenerationConfig? = null,
    @SerialName("tools") val tools: List<GeminiTool>? = null
)

@Serializable
internal data class GeminiContent(
    @SerialName("role") val role: String? = null,
    @SerialName("parts") val parts: List<GeminiPart> = emptyList()
)

@Serializable
internal data class GeminiPart(
    @SerialName("text") val text: String? = null,
    @SerialName("inlineData") val inlineData: GeminiInlineData? = null,
    @SerialName("functionCall") val functionCall: GeminiFunctionCall? = null,
    @SerialName("functionResponse") val functionResponse: GeminiFunctionResponse? = null
)

@Serializable
internal data class GeminiInlineData(
    @SerialName("mimeType") val mimeType: String,
    @SerialName("data") val data: String
)

@Serializable
internal data class GeminiTool(
    @SerialName("functionDeclarations") val functionDeclarations: List<GeminiFunctionDeclaration>
)

@Serializable
internal data class GeminiFunctionDeclaration(
    @SerialName("name") val name: String,
    @SerialName("description") val description: String,
    @SerialName("parameters") val parameters: JsonObject
)

@Serializable
internal data class GeminiFunctionCall(
    @SerialName("name") val name: String,
    @SerialName("args") val args: JsonObject = buildJsonObject { }
)

@Serializable
internal data class GeminiFunctionResponse(
    @SerialName("name") val name: String,
    @SerialName("response") val response: JsonObject
)

@Serializable
internal data class GeminiGenerationConfig(
    @SerialName("temperature") val temperature: Double? = null,
    @SerialName("maxOutputTokens") val maxOutputTokens: Int? = null,
    @SerialName("responseMimeType") val responseMimeType: String? = null
)

@Serializable
internal data class GeminiResponse(
    @SerialName("candidates") val candidates: List<GeminiCandidate> = emptyList(),
    @SerialName("usageMetadata") val usageMetadata: GeminiUsage? = null,
    @SerialName("promptFeedback") val promptFeedback: GeminiFeedback? = null
)

@Serializable
internal data class GeminiCandidate(
    @SerialName("content") val content: GeminiContent? = null,
    @SerialName("finishReason") val finishReason: String? = null
)

@Serializable
internal data class GeminiUsage(
    @SerialName("promptTokenCount") val promptTokenCount: Int = 0,
    @SerialName("candidatesTokenCount") val candidatesTokenCount: Int = 0,
    @SerialName("totalTokenCount") val totalTokenCount: Int = 0
)

@Serializable
internal data class GeminiFeedback(
    @SerialName("blockReason") val blockReason: String? = null
)