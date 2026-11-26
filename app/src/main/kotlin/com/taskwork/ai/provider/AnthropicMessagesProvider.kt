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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Native Anthropic Messages adapter (`POST /v1/messages`).
 *
 * Differences from OpenAI that this adapter owns:
 *  - authentication is `x-api-key`, not `Authorization: Bearer`;
 *  - the system prompt is a top-level `system` field, not a message;
 *  - content is an array of typed blocks, and images are base64 `image` blocks;
 *  - `max_tokens` is mandatory;
 *  - streaming deltas arrive as `content_block_delta.delta.text`.
 *
 * Tool-based agent runs also put `cache_control: ephemeral` on the system prompt and on the
 * last tool definition. Those two blocks are byte-identical on every step, so Claude can
 * reuse the prefill instead of re-reading the whole tool catalogue and screen rules. That is
 * the largest server-side latency saving available for a multi-step phone task.
 */
class AnthropicMessagesProvider(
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
        complete(messages, emptyList(), maxTokens = CHAT_MAX_TOKENS, temperature = null)

    override suspend fun sendMultimodalMessage(request: MultimodalRequest): ProviderReply =
        complete(request.messages, request.images, maxTokens = CHAT_MAX_TOKENS, temperature = null)

    override suspend fun requestAction(request: MultimodalRequest): ProviderReply {
        val reply = try {
            complete(
                request.messages,
                request.images,
                maxTokens = ACTION_MAX_TOKENS,
                temperature = 0.0,
                tools = request.tools,
                cacheSystem = true
            )
        } catch (e: ProviderException) {
            // Claude spends the mandatory budget on reasoning first; one larger retry keeps a
            // single step alive instead of failing the whole task.
            if (e.kind == ProviderErrorKind.EMPTY_RESPONSE &&
                e.message.orEmpty().contains("max_tokens")
            ) {
                complete(
                    request.messages,
                    request.images,
                    maxTokens = ACTION_RETRY_TOKENS,
                    temperature = 0.0,
                    tools = request.tools,
                    cacheSystem = true
                )
            } else {
                throw e
            }
        }
        return reply.copy(actionJson = if (reply.hasToolCalls) null else reply.text)
    }

    override val supportsActionStreaming: Boolean get() = true

    /**
     * Reads Anthropic's SSE stream and forwards text deltas immediately. A tool_use block
     * becomes executable only after content_block_stop, when its partial input JSON is
     * complete; text JSON is parsed incrementally by [com.taskwork.agent.ActionStreamParser].
     */
    override fun streamAction(request: MultimodalRequest): Flow<ProviderActionStreamEvent> = flow {
        ProviderWireSupport.requireKey(config, "x-api-key")
        val body = json.encodeToString(
            AnthropicRequest.serializer(),
            buildRequest(
                request.messages,
                request.images,
                maxTokens = ACTION_MAX_TOKENS,
                temperature = 0.0,
                tools = request.tools,
                cacheSystem = true
            ).copy(stream = true)
        )
        val text = StringBuilder()
        val toolCalls = ArrayList<ToolCall>()
        val pending = mutableMapOf<Int, PendingAnthropicTool>()
        val emittedToolKeys = HashSet<String>()
        var promptTokens = 0
        var completionTokens = 0
        var cacheCreationTokens = 0
        var cacheReadTokens = 0
        var finishReason: String? = null
        var done = false

        streaming.streamLines(endpointUrl(), requestHeaders(), body).collect { line ->
            val payload = ProviderWireSupport.ssePayload(line) ?: return@collect
            val root = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull()
                ?: return@collect
            when (root["type"]?.jsonPrimitive?.content) {
                "message_start" -> {
                    val usage = root["message"]?.jsonObject?.get("usage")?.jsonObject
                    usage?.get("input_tokens")?.jsonPrimitive?.content?.toIntOrNull()
                        ?.let { promptTokens = it }
                    usage?.get("output_tokens")?.jsonPrimitive?.content?.toIntOrNull()
                        ?.let { completionTokens = it }
                    usage?.get("cache_creation_input_tokens")?.jsonPrimitive?.content
                        ?.toIntOrNull()?.let { cacheCreationTokens = it }
                    usage?.get("cache_read_input_tokens")?.jsonPrimitive?.content
                        ?.toIntOrNull()?.let { cacheReadTokens = it }
                }

                "content_block_start" -> {
                    val index = root["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    val block = root["content_block"]?.jsonObject ?: return@collect
                    when (block["type"]?.jsonPrimitive?.content) {
                        "tool_use" -> {
                            val id = block["id"]?.jsonPrimitive?.content
                                ?: "anthropic_stream_$index"
                            val name = block["name"]?.jsonPrimitive?.content.orEmpty()
                            if (name.isNotBlank()) {
                                pending[index] = PendingAnthropicTool(id, name)
                            }
                        }

                        "text" -> block["text"]?.jsonPrimitive?.content
                            ?.takeIf { it.isNotEmpty() }?.let {
                                text.append(it)
                                emit(ProviderActionStreamEvent.ContentDelta(it))
                            }
                    }
                }

                "content_block_delta" -> {
                    val index = root["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    val delta = root["delta"]?.jsonObject ?: return@collect
                    when (delta["type"]?.jsonPrimitive?.content) {
                        "text_delta" -> delta["text"]?.jsonPrimitive?.content
                            ?.takeIf { it.isNotEmpty() }?.let {
                                text.append(it)
                                emit(ProviderActionStreamEvent.ContentDelta(it))
                            }

                        "input_json_delta" -> delta["partial_json"]?.jsonPrimitive?.content
                            ?.takeIf { it.isNotEmpty() }?.let {
                                pending[index]?.json?.append(it)
                            }
                    }
                }

                "content_block_stop" -> {
                    val index = root["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    val accumulated = pending.remove(index) ?: return@collect
                    val arguments = accumulated.json.toString().ifBlank { "{}" }
                    val call = ToolCall(
                        id = accumulated.id,
                        name = accumulated.name,
                        argumentsJson = arguments
                    )
                    if (emittedToolKeys.add(call.id)) {
                        toolCalls += call
                        emit(ProviderActionStreamEvent.ToolCallReady(call))
                    }
                }

                "message_delta" -> {
                    finishReason = root["delta"]?.jsonObject
                        ?.get("stop_reason")?.jsonPrimitive?.content
                    root["usage"]?.jsonObject?.get("output_tokens")?.jsonPrimitive?.content
                        ?.toIntOrNull()?.let { completionTokens = it }
                }

                "message_stop" -> done = true

                "error" -> {
                    val message = root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                    throw ProviderException(
                        ProviderErrorKind.SERVER,
                        message ?: "Anthropic 流式响应报错"
                    )
                }
            }
        }

        val finalText = text.toString()
        emit(
            ProviderActionStreamEvent.Completed(
                ProviderReply(
                    text = finalText,
                    actionJson = finalText.takeIf { toolCalls.isEmpty() },
                    usage = TokenUsage(
                        promptTokens = promptTokens + cacheCreationTokens + cacheReadTokens,
                        completionTokens = completionTokens,
                        totalTokens = promptTokens + cacheCreationTokens + cacheReadTokens + completionTokens,
                        cachedPromptTokens = cacheReadTokens,
                        cacheCreationPromptTokens = cacheCreationTokens
                    ),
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
     * Anthropic reports input tokens in `message_start` and cumulative output tokens in
     * `message_delta`, so usage is emitted once after the stream ends.
     */
    override fun streamResponseWithUsage(
        messages: List<ChatMessage>
    ): Flow<ProviderStreamEvent> = flow {
        ProviderWireSupport.requireKey(config, "x-api-key")
        val request = buildRequest(messages, emptyList(), maxTokens = CHAT_MAX_TOKENS, temperature = null)
            .copy(stream = true)
        val body = json.encodeToString(AnthropicRequest.serializer(), request)
        var promptTokens = 0
        var completionTokens = 0
        var cacheCreationTokens = 0
        var cacheReadTokens = 0
        streaming.streamLines(endpointUrl(), requestHeaders(), body).collect { line ->
            val payload = ProviderWireSupport.ssePayload(line) ?: return@collect
            val root = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull()
                ?: return@collect
            when (root["type"]?.jsonPrimitive?.content) {
                "message_start" -> {
                    val usage = root["message"]?.jsonObject?.get("usage")?.jsonObject
                    usage?.get("input_tokens")?.jsonPrimitive?.content?.toIntOrNull()
                        ?.let { promptTokens = it }
                    usage?.get("output_tokens")?.jsonPrimitive?.content?.toIntOrNull()
                        ?.let { completionTokens = it }
                    usage?.get("cache_creation_input_tokens")?.jsonPrimitive?.content
                        ?.toIntOrNull()?.let { cacheCreationTokens = it }
                    usage?.get("cache_read_input_tokens")?.jsonPrimitive?.content
                        ?.toIntOrNull()?.let { cacheReadTokens = it }
                }

                "content_block_delta" -> {
                    val delta = root["delta"]?.jsonObject ?: return@collect
                    val text = delta["text"]?.jsonPrimitive?.content
                    if (!text.isNullOrEmpty()) emit(ProviderStreamEvent.Text(text))
                }

                "message_delta" -> {
                    root["usage"]?.jsonObject?.get("output_tokens")?.jsonPrimitive?.content
                        ?.toIntOrNull()?.let { completionTokens = it }
                }

                "error" -> {
                    val message = root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                    throw ProviderException(
                        ProviderErrorKind.SERVER,
                        message ?: "Anthropic 流式响应报错"
                    )
                }

                else -> Unit
            }
        }
        if (promptTokens + completionTokens > 0) {
            emit(
                ProviderStreamEvent.Usage(
                    UsageSample(
                        config.name,
                        config.modelName,
                        TokenUsage(
                            promptTokens = promptTokens + cacheCreationTokens + cacheReadTokens,
                            completionTokens = completionTokens,
                            totalTokens = promptTokens + cacheCreationTokens + cacheReadTokens + completionTokens,
                            cachedPromptTokens = cacheReadTokens,
                            cacheCreationPromptTokens = cacheCreationTokens
                        )
                    )
                )
            )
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
                temperature = 0.0
            )
            ConnectionResult(
                connected = true,
                message = "Claude 连接成功：${probe.text.take(40)}",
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
        maxTokens: Int,
        temperature: Double?,
        tools: List<ToolDefinition> = emptyList(),
        cacheSystem: Boolean = false
    ): AnthropicRequest {
        val systemText = messages.filter { it.role == ChatRole.SYSTEM }
            .joinToString("\n\n") { it.content }
            .takeIf { it.isNotBlank() }

        val conversational = messages.filter { it.role != ChatRole.SYSTEM }
        val merged = mergeAdjacent(conversational)
        val mapped = merged.map { message ->
            when {
                message.role == ChatRole.ASSISTANT && message.toolCalls.isNotEmpty() ->
                    AnthropicMessage(
                        role = "assistant",
                        content = buildList {
                            if (message.content.isNotBlank()) {
                                add(AnthropicBlock(type = "text", text = message.content))
                            }
                            message.toolCalls.forEach { call ->
                                add(
                                    AnthropicBlock(
                                        type = "tool_use",
                                        id = call.id,
                                        name = call.name,
                                        input = parseArguments(call.argumentsJson)
                                    )
                                )
                            }
                        }.ifEmpty { listOf(AnthropicBlock(type = "text", text = " ")) }
                    )

                message.role == ChatRole.TOOL -> AnthropicMessage(
                    role = "user",
                    content = listOf(
                        AnthropicBlock(
                            type = "tool_result",
                            toolUseId = message.toolCallId,
                            content = message.content.ifEmpty { " " }
                        )
                    )
                )

                else -> AnthropicMessage(
                    role = if (message.role == ChatRole.ASSISTANT) "assistant" else "user",
                    content = listOf(
                        AnthropicBlock(type = "text", text = message.content.ifEmpty { " " })
                    )
                )
            }
        }.toMutableList()

        if (images.isNotEmpty()) {
            val block = images.map { image ->
                AnthropicBlock(
                    type = "image",
                    source = AnthropicImageSource(
                        mediaType = image.mimeType,
                        data = image.base64Jpeg
                    )
                )
            }
            val lastUser = mapped.indexOfLast { it.role == "user" }
            if (lastUser >= 0) {
                mapped[lastUser] = mapped[lastUser].copy(content = block + mapped[lastUser].content)
            } else {
                mapped.add(AnthropicMessage(role = "user", content = block))
            }
        }

        return AnthropicRequest(
            model = config.modelName,
            maxTokens = maxTokens,
            messages = mapped,
            system = systemBlock(systemText, cache = cacheSystem || tools.isNotEmpty()),
            temperature = temperature,
            tools = tools.mapIndexed { index, tool ->
                AnthropicTool(
                    name = tool.name,
                    description = tool.description,
                    inputSchema = tool.parameters,
                    // A cache breakpoint on the last tool covers the whole tool catalogue.
                    cacheControl = if (index == tools.lastIndex) EPHEMERAL else null
                )
            }.takeIf { it.isNotEmpty() }
        )
    }

    /** Anthropic requires alternating roles; fold adjacent same-role turns together. */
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
        maxTokens: Int,
        temperature: Double?,
        tools: List<ToolDefinition> = emptyList(),
        cacheSystem: Boolean = false
    ): ProviderReply {
        ProviderWireSupport.requireKey(config, "x-api-key")
        val request = buildRequest(messages, images, maxTokens, temperature, tools, cacheSystem)
        val body = json.encodeToString(AnthropicRequest.serializer(), request)
        val result = http.postWithHeaders(endpointUrl(), requestHeaders(), body)
        val payload = ProviderWireSupport.bodyOrThrow(result)
        return parseSuccess(payload)
    }

    private fun parseSuccess(payload: String): ProviderReply {
        val parsed = try {
            json.decodeFromString(AnthropicResponse.serializer(), payload)
        } catch (e: Exception) {
            throw ProviderException(
                ProviderErrorKind.PARSE,
                "无法解析 Claude 响应：${e.message ?: "格式错误"}"
            )
        }
        val text = parsed.content
            .filter { it.type == "text" }
            .mapNotNull { it.text }
            .joinToString("")
        val toolCalls = parsed.content
            .filter { it.type == "tool_use" }
            .mapIndexedNotNull { index, block ->
                val name = block.name ?: return@mapIndexedNotNull null
                ToolCall(
                    id = block.id ?: "tool_${index}_${name.hashCode()}",
                    name = name,
                    argumentsJson = (block.input ?: buildJsonObject { }).toString()
                )
            }
        if (text.isBlank() && toolCalls.isEmpty()) {
            throw ProviderException(
                ProviderErrorKind.EMPTY_RESPONSE,
                "Claude 返回了空内容（stop_reason=${parsed.stopReason ?: "未知"}）"
            )
        }
        val inputTokens = (parsed.usage?.inputTokens ?: 0) +
            (parsed.usage?.cacheCreationInputTokens ?: 0) +
            (parsed.usage?.cacheReadInputTokens ?: 0)
        return ProviderReply(
            text = text,
            usage = TokenUsage(
                promptTokens = inputTokens,
                completionTokens = parsed.usage?.outputTokens ?: 0,
                totalTokens = inputTokens + (parsed.usage?.outputTokens ?: 0),
                cachedPromptTokens = parsed.usage?.cacheReadInputTokens ?: 0,
                cacheCreationPromptTokens = parsed.usage?.cacheCreationInputTokens ?: 0
            ),
            finishReason = parsed.stopReason,
            toolCalls = toolCalls,
            providerName = config.name,
            modelName = config.modelName
        )
    }

    private fun parseArguments(raw: String): JsonObject = runCatching {
        json.parseToJsonElement(raw.ifBlank { "{}" }).jsonObject
    }.getOrElse { buildJsonObject { } }

    private fun systemBlock(text: String?, cache: Boolean): JsonElement? {
        if (text == null) return null
        if (!cache) return JsonPrimitive(text)
        return buildJsonArray {
            add(
                buildJsonObject {
                    put("type", "text")
                    put("text", text)
                    put("cache_control", buildJsonObject { put("type", "ephemeral") })
                }
            )
        }
    }

    internal fun endpointUrl(): String {
        val base = config.baseUrl.trim().trimEnd('/')
        return when {
            base.endsWith("/v1/messages", ignoreCase = true) -> base
            base.endsWith("/v1", ignoreCase = true) -> "$base/messages"
            else -> "$base/v1/messages"
        }
    }

    internal fun requestHeaders(): Map<String, String> = buildMap {
        if (!config.apiKey.isNullOrEmpty()) put("x-api-key", config.apiKey)
        put("anthropic-version", "2023-06-01")
        putAll(config.customHeaders)
    }

    companion object {
        const val CHAT_MAX_TOKENS = 4096
        const val ACTION_MAX_TOKENS = 512
        const val ACTION_RETRY_TOKENS = 2048
        private val EPHEMERAL = AnthropicCacheControl("ephemeral")
    }
}

// ---- DTOs ---------------------------------------------------------------------------------------

@Serializable
internal data class AnthropicRequest(
    @SerialName("model") val model: String,
    @SerialName("max_tokens") val maxTokens: Int,
    @SerialName("messages") val messages: List<AnthropicMessage>,
    @SerialName("system") val system: JsonElement? = null,
    @SerialName("temperature") val temperature: Double? = null,
    @SerialName("stream") val stream: Boolean? = null,
    @SerialName("tools") val tools: List<AnthropicTool>? = null
)

@Serializable
internal data class AnthropicMessage(
    @SerialName("role") val role: String,
    @SerialName("content") val content: List<AnthropicBlock>
)

@Serializable
internal data class AnthropicBlock(
    @SerialName("type") val type: String,
    @SerialName("text") val text: String? = null,
    @SerialName("source") val source: AnthropicImageSource? = null,
    @SerialName("id") val id: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("input") val input: JsonObject? = null,
    @SerialName("tool_use_id") val toolUseId: String? = null,
    @SerialName("content") val content: String? = null,
    @SerialName("cache_control") val cacheControl: AnthropicCacheControl? = null
)

@Serializable
internal data class AnthropicImageSource(
    @SerialName("type") val type: String = "base64",
    @SerialName("media_type") val mediaType: String,
    @SerialName("data") val data: String
)

@Serializable
internal data class AnthropicTool(
    @SerialName("name") val name: String,
    @SerialName("description") val description: String,
    @SerialName("input_schema") val inputSchema: JsonObject,
    @SerialName("cache_control") val cacheControl: AnthropicCacheControl? = null
)

@Serializable
internal data class AnthropicCacheControl(
    @SerialName("type") val type: String
)

@Serializable
internal data class AnthropicResponse(
    @SerialName("content") val content: List<AnthropicBlock> = emptyList(),
    @SerialName("usage") val usage: AnthropicUsage? = null,
    @SerialName("stop_reason") val stopReason: String? = null
)

@Serializable
internal data class AnthropicUsage(
    @SerialName("input_tokens") val inputTokens: Int = 0,
    @SerialName("output_tokens") val outputTokens: Int = 0,
    @SerialName("cache_creation_input_tokens") val cacheCreationInputTokens: Int = 0,
    @SerialName("cache_read_input_tokens") val cacheReadInputTokens: Int = 0
)

private data class PendingAnthropicTool(
    val id: String,
    val name: String,
    val json: StringBuilder = StringBuilder()
)
