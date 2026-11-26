package com.taskwork.ai.provider

import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.network.ChatChunk
import com.taskwork.ai.network.ChatCompletionRequest
import com.taskwork.ai.network.ChatCompletionResponse
import com.taskwork.ai.network.ErrorBody
import com.taskwork.ai.network.HttpExecutor
import com.taskwork.ai.network.HttpResult
import com.taskwork.ai.network.MessageContent
import com.taskwork.ai.network.OkHttpExecutor
import com.taskwork.ai.network.OkHttpStreamingExecutor
import com.taskwork.ai.network.OpenAiFunction
import com.taskwork.ai.network.OpenAiFunctionCall
import com.taskwork.ai.network.OpenAiTool
import com.taskwork.ai.network.OpenAiToolCall
import com.taskwork.ai.network.ProviderErrorKind
import com.taskwork.ai.network.ProviderException
import com.taskwork.ai.network.RequestMessage
import com.taskwork.ai.network.ResponseFormat
import com.taskwork.ai.network.StreamOptions
import com.taskwork.ai.network.StreamingExecutor
import com.taskwork.ai.network.UsageDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject

/**
 * Concrete provider for any OpenAI Chat Completions compatible endpoint.
 *
 * It knows nothing about which vendor it is talking to: the vendor is fully described by
 * [config] (base URL, model, key, capability flags).
 *
 * Capability flags are honoured rather than decorative:
 *  - `supportsStructuredOutput` decides whether `response_format=json_object` is sent;
 *  - `supportsStreaming` is honoured by the caller (chat picks stream vs. one-shot call);
 *  - `supportsVision` is honoured by the agent loop (no screenshot is taken/uploaded).
 */
class OpenAiCompatProvider(
    override val config: ProviderConfig,
    private val http: HttpExecutor,
    private val streaming: StreamingExecutor = OkHttpStreamingExecutor(OkHttpExecutor.defaultClient())
) : AIProvider {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    // ---- public API -----------------------------------------------------------------------------

    override suspend fun sendMessage(messages: List<ChatMessage>): ProviderReply =
        complete(messages, images = emptyList(), jsonMode = false)

    override suspend fun sendMultimodalMessage(request: MultimodalRequest): ProviderReply =
        complete(request.messages, request.images, jsonMode = false)

    override suspend fun requestAction(request: MultimodalRequest): ProviderReply {
        // Some gateways reject `response_format` and `tools` together. Native tool calling is
        // the stronger contract, so JSON mode is only used by the legacy action protocol.
        val jsonMode = config.capabilities.supportsStructuredOutput && request.tools.isEmpty()
        val reply = completeAction(
            messages = request.messages,
            images = request.images,
            jsonMode = jsonMode,
            tools = request.tools,
            fastMode = request.fastMode
        )
        // In json_object mode the whole content is the structured action payload; when the
        // endpoint cannot enforce JSON mode the prompt still asks for bare JSON, so the
        // agent parser strips fences as a fallback.
        return reply.copy(actionJson = if (reply.hasToolCalls) null else reply.text)
    }

    override val supportsActionStreaming: Boolean get() = true

    /**
     * Streams the same action request used by [requestAction]. Content deltas are
     * forwarded as they arrive; an OpenAI-compatible `delta.tool_calls` fragment is
     * forwarded once its argument object becomes complete JSON, which lets the agent
     * execute the first tool call before the stream has finished.
     */
    /** Qwen3-compatible gateways accept this switch inside the chat template. */
    private fun fastModeParams(request: MultimodalRequest): JsonObject? =
        if (request.fastMode) fastModeParamsForModel() else null

    private fun fastModeParamsForModel(): JsonObject? =
        if (config.modelName.contains("qwen", ignoreCase = true)) {
            JsonObject(mapOf("enable_thinking" to JsonPrimitive(false)))
        } else {
            null
        }

    override fun streamAction(request: MultimodalRequest): Flow<ProviderActionStreamEvent> = flow {
        requireKey()
        val baseRequest = ChatCompletionRequest(
            model = config.modelName,
            messages = toWireMessages(request.messages, request.images),
            chatTemplateKwargs = fastModeParams(request),
            responseFormat = if (config.capabilities.supportsStructuredOutput && request.tools.isEmpty()) {
                ResponseFormat.JSON_OBJECT
            } else {
                null
            },
            temperature = 0.0,
            maxTokens = ACTION_MAX_TOKENS,
            stream = true,
            tools = request.tools.takeIf { it.isNotEmpty() }?.map { tool ->
                OpenAiTool(
                    function = OpenAiFunction(
                        name = tool.name,
                        description = tool.description,
                        parameters = tool.parameters
                    )
                )
            },
            toolChoice = if (request.tools.isEmpty()) null else "auto"
        )
        val body = json.encodeToString(ChatCompletionRequest.serializer(), baseRequest)
        val content = StringBuilder()
        val toolState = sortedMapOf<Int, StreamToolAccum>()
        var usage = TokenUsage()
        var finishReason: String? = null
        streaming.streamLines(endpointUrl(), requestHeaders(), body).collect { line ->
            val payload = ProviderWireSupport.ssePayload(line) ?: return@collect
            val chunk = runCatching {
                json.decodeFromString(ChatChunk.serializer(), payload)
            }.getOrNull() ?: return@collect
            chunk.usage?.let { usage = it.asTokenUsage() }
            chunk.choices.forEach { choice ->
                choice.finishReason?.let { finishReason = it }
                val delta = choice.delta ?: return@forEach
                val text = delta.content
                if (!text.isNullOrEmpty()) {
                    content.append(text)
                    emit(ProviderActionStreamEvent.ContentDelta(text))
                }
                delta.toolCalls.orEmpty().forEach { fragment ->
                    val index = fragment.index
                    val state = toolState.getOrPut(index) { StreamToolAccum() }
                    fragment.id?.takeIf { it.isNotBlank() }?.let { state.id = it }
                    fragment.function?.name?.takeIf { it.isNotBlank() }?.let { state.name.append(it) }
                    fragment.function?.arguments?.let { state.arguments.append(it) }
                    if (!state.emitted && state.name.isNotEmpty() && isCompleteArguments(state.arguments.toString())) {
                        state.emitted = true
                        emit(
                            ProviderActionStreamEvent.ToolCallReady(
                                ToolCall(
                                    id = state.id ?: "openai_stream_$index",
                                    name = state.name.toString(),
                                    argumentsJson = state.arguments.toString()
                                )
                            )
                        )
                    }
                }
            }
        }
        val finalText = content.toString()
        val finalCalls = toolState.entries.map { (index, state) ->
            ToolCall(
                id = state.id ?: "openai_stream_$index",
                name = state.name.toString(),
                argumentsJson = state.arguments.toString().ifBlank { "{}" }
            )
        }
        emit(
            ProviderActionStreamEvent.Completed(
                ProviderReply(
                    text = finalText,
                    actionJson = finalText.takeIf { finalCalls.isEmpty() },
                    usage = usage,
                    finishReason = finishReason,
                    toolCalls = finalCalls,
                    providerName = config.name,
                    modelName = config.modelName
                )
            )
        )
    }

    private fun isCompleteArguments(raw: String): Boolean = runCatching {
        json.parseToJsonElement(raw) is kotlinx.serialization.json.JsonObject
    }.getOrDefault(false)

    private class StreamToolAccum {
        var id: String? = null
        val name = StringBuilder()
        val arguments = StringBuilder()
        var emitted: Boolean = false
    }

    /**
     * One action is a tiny JSON object. Generation time scales with output tokens, and most
     * of a phone-agent step's latency is generation, so the payload is capped hard: an
     * uncapped model can spend thousands of tokens (and many seconds) "thinking" about a
     * reply that should be ~60 characters.
     *
     * The cap is self-healing rather than a hard requirement:
     *  - a reasoning model counts hidden reasoning tokens against the cap and may return
     *    `finish_reason=length` with no usable content, and
     *  - a few gateways reject `max_tokens`/`temperature` outright with HTTP 400.
     * In either case the request is retried once without the optional parameters, and that
     * endpoint/model pair is remembered for the rest of the process so later steps do not
     * pay the retry cost again.
     */
    private suspend fun completeAction(
        messages: List<ChatMessage>,
        images: List<ImageRef>,
        jsonMode: Boolean,
        fastMode: Boolean = false,
        tools: List<ToolDefinition>
    ): ProviderReply {
        if (optionalParamsDisabled()) {
            return complete(messages, images, jsonMode, tools = tools, fastMode = fastMode)
        }
        val reply = try {
            complete(
                messages,
                images,
                jsonMode,
                maxTokensOverride = ACTION_MAX_TOKENS,
                temperature = 0.0,
                tools = tools,
                fastMode = fastMode,
            )
        } catch (e: ProviderException) {
            if (fastMode && isFastModeRejection(e)) {
                return complete(messages, images, jsonMode, tools = tools, fastMode = false)
            }
            if (isOptionalParamRejection(e)) {
                disableOptionalParams()
                return complete(messages, images, jsonMode, tools = tools, fastMode = fastMode)
            }
            throw e
        }
        if (reply.finishReason == "length" && !reply.hasToolCalls) {
            // The budget was consumed by hidden reasoning or a runaway thought: retry once
            // without the cap so the task can continue instead of failing every step.
            disableOptionalParams()
            return complete(messages, images, jsonMode, tools = tools, fastMode = fastMode)
        }
        return reply
    }

    /** True when the endpoint rejected `max_tokens`/`temperature` themselves. */
    private fun isOptionalParamRejection(e: ProviderException): Boolean {
        val message = e.message.orEmpty()
        return when (e.kind) {
            ProviderErrorKind.BAD_REQUEST ->
                message.contains("max_tokens") || message.contains("temperature") ||
                    message.contains("unsupported parameter") || message.contains("不支持")

            // An empty body capped at max_tokens: reasoning models can burn the budget
            // before emitting any visible content.
            ProviderErrorKind.EMPTY_RESPONSE ->
                message.contains("length") || message.contains("max_tokens")

            else -> false
        }
    }

    /** Some gateways validate chat_template_kwargs strictly; fall back to normal thinking. */
    private fun isFastModeRejection(e: ProviderException): Boolean {
        val message = e.message.orEmpty()
        return e.kind == ProviderErrorKind.BAD_REQUEST &&
            (message.contains("chat_template_kwargs") || message.contains("enable_thinking"))
    }

    private fun optionalParamKey(): String =
        "${config.baseUrl.trim().lowercase()}|${config.modelName.lowercase()}"

    private fun optionalParamsDisabled(): Boolean =
        rejectedOptionalParams.containsKey(optionalParamKey())

    private fun disableOptionalParams() {
        rejectedOptionalParams[optionalParamKey()] = true
    }

    /** Text-only compatibility view over [streamResponseWithUsage]. */
    override fun streamResponse(messages: List<ChatMessage>): Flow<String> =
        streamResponseWithUsage(messages)
            .filterIsInstance<ProviderStreamEvent.Text>()
            .map { it.text }

    /**
     * Real SSE streaming with a terminal usage chunk. OpenAI-compatible servers that do not
     * understand `stream_options.include_usage` are retried once without it; this keeps older
     * proxies working while newer ones return exact prompt/completion/cost data.
     */
    override fun streamResponseWithUsage(
        messages: List<ChatMessage>
    ): Flow<ProviderStreamEvent> = flow {
        requireKey()
        val baseRequest = ChatCompletionRequest(
            model = config.modelName,
            messages = toWireMessages(messages, emptyList()),
            stream = true
        )
        var includeUsage = true
        var emittedText = false
        var usage = TokenUsage()
        while (true) {
            val request = if (includeUsage) {
                baseRequest.copy(streamOptions = StreamOptions(includeUsage = true))
            } else {
                baseRequest
            }
            val body = json.encodeToString(ChatCompletionRequest.serializer(), request)
            try {
                streaming.streamLines(endpointUrl(), requestHeaders(), body).collect { line ->
                    val payload = ProviderWireSupport.ssePayload(line) ?: return@collect
                    val chunk = runCatching {
                        json.decodeFromString(ChatChunk.serializer(), payload)
                    }.getOrNull() ?: return@collect
                    chunk.usage?.let { usage = it.asTokenUsage() }
                    chunk.choices.forEach { choice ->
                        val text = choice.delta?.content
                        if (!text.isNullOrEmpty()) {
                            emittedText = true
                            emit(ProviderStreamEvent.Text(text))
                        }
                    }
                }
                break
            } catch (e: ProviderException) {
                // Retry only before any answer text is visible; replaying after output would
                // duplicate content in the chat bubble.
                if (includeUsage && !emittedText && e.kind == ProviderErrorKind.BAD_REQUEST) {
                    includeUsage = false
                } else {
                    throw e
                }
            }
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
            // A tiny request is enough to prove the key, endpoint and model name all work.
            val probe = complete(
                messages = listOf(ChatMessage(ChatRole.USER, "ping")),
                images = emptyList(),
                jsonMode = false,
                maxTokensOverride = 16
            )
            ConnectionResult(
                connected = true,
                message = "连接成功：模型返回 ${probe.text.take(40)}",
                capabilities = getModelCapabilities(),
                latencyMs = elapsedMsSince(startedAt)
            )
        } catch (e: ProviderException) {
            ConnectionResult(
                connected = false,
                message = e.message ?: e.kind.name,
                latencyMs = elapsedMsSince(startedAt)
            )
        } catch (e: Exception) {
            ConnectionResult(
                connected = false,
                message = e.message ?: e.javaClass.simpleName,
                latencyMs = elapsedMsSince(startedAt)
            )
        }
    }

    override fun getModelCapabilities() = config.capabilities

    // ---- request --------------------------------------------------------------------------------

    private fun requireKey() {
        if (config.apiKey.isNullOrEmpty() && config.needsApiKey) {
            throw ProviderException(
                ProviderErrorKind.AUTH,
                "供应商「${config.name}」未配置 API Key，请先在设置中填写"
            )
        }
    }

    /** `Authorization` plus user-supplied headers (custom headers win on conflict). */
    internal fun requestHeaders(): Map<String, String> = buildMap {
        if (!config.apiKey.isNullOrEmpty()) put("Authorization", "Bearer ${config.apiKey}")
        putAll(config.customHeaders)
    }

    private suspend fun complete(
        messages: List<ChatMessage>,
        images: List<ImageRef>,
        jsonMode: Boolean,
        maxTokensOverride: Int? = null,
        temperature: Double? = null,
        tools: List<ToolDefinition> = emptyList(),
        fastMode: Boolean = false,
    ): ProviderReply {
        requireKey()

        val request = ChatCompletionRequest(
            model = config.modelName,
            messages = toWireMessages(messages, images),
            chatTemplateKwargs = if (fastMode) fastModeParamsForModel() else null,
            responseFormat = if (jsonMode) ResponseFormat.JSON_OBJECT else null,
            temperature = temperature,
            maxTokens = maxTokensOverride,
            tools = tools.takeIf { it.isNotEmpty() }?.map { tool ->
                OpenAiTool(
                    function = OpenAiFunction(
                        name = tool.name,
                        description = tool.description,
                        parameters = tool.parameters
                    )
                )
            },
            toolChoice = if (tools.isEmpty()) null else "auto"
        )

        val body = json.encodeToString(ChatCompletionRequest.serializer(), request)
        val result = http.postWithHeaders(endpointUrl(), requestHeaders(), body)
        return decode(result)
    }

    private fun decode(result: HttpResult): ProviderReply {
        if (!result.hasResponse) {
            val kind = if (result.timedOut) ProviderErrorKind.TIMEOUT else ProviderErrorKind.NETWORK
            throw ProviderException(kind, result.networkError ?: "无法连接到模型服务")
        }

        val payload = result.body.orEmpty()
        return when (result.code) {
            in 200..299 -> parseSuccess(payload)
            429 -> throw ProviderException(
                ProviderErrorKind.RATE_LIMIT,
                vendorMessage(payload) ?: "请求过于频繁（限流），请稍后重试",
                429
            )

            401, 403 -> throw ProviderException(
                ProviderErrorKind.AUTH,
                vendorMessage(payload) ?: "API Key 无效或无权限（${result.code}）",
                result.code
            )

            in 500..599 -> throw ProviderException(
                ProviderErrorKind.SERVER,
                vendorMessage(payload) ?: "模型服务暂时异常（${result.code}）",
                result.code
            )

            else -> throw ProviderException(
                ProviderErrorKind.BAD_REQUEST,
                vendorMessage(payload) ?: "请求被拒绝（${result.code}）",
                result.code
            )
        }
    }

    private fun parseSuccess(payload: String): ProviderReply {
        val parsed = try {
            json.decodeFromString(ChatCompletionResponse.serializer(), payload)
        } catch (e: Exception) {
            throw ProviderException(
                ProviderErrorKind.PARSE,
                "无法解析模型响应：${e.message ?: "格式错误"}"
            )
        }

        val choice = parsed.choices.maxByOrNull { it.index }
        val content = choice?.message?.content.orEmpty()
        val toolCalls = choice?.message?.toolCalls.orEmpty().map { call ->
            ToolCall(
                id = call.id,
                name = call.function.name,
                argumentsJson = call.function.arguments.ifBlank { "{}" }
            )
        }
        if (content.isEmpty() && toolCalls.isEmpty()) {
            throw ProviderException(
                ProviderErrorKind.EMPTY_RESPONSE,
                "模型返回了空内容（finish_reason=${choice?.finishReason ?: "未知"}）"
            )
        }

        return ProviderReply(
            text = content,
            usage = parsed.usage.asTokenUsage(),
            finishReason = choice?.finishReason,
            toolCalls = toolCalls,
            providerName = config.name,
            modelName = config.modelName
        )
    }

    private fun UsageDto?.asTokenUsage(): TokenUsage = if (this == null) {
        TokenUsage()
    } else {
        TokenUsage(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            totalTokens = totalTokens,
            costUsd = (cost as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0,
            cachedPromptTokens = promptTokensDetails?.cachedTokens
                ?.takeIf { it > 0 } ?: promptCacheHitTokens
        )
    }
    // ---- mapping helpers --------------------------------------------------------------------------

    internal fun toWireMessages(
        messages: List<ChatMessage>,
        images: List<ImageRef>
    ): List<RequestMessage> {
        if (messages.isEmpty()) return emptyList()

        val dataUrls = images.map { "data:${it.mimeType};base64,${it.base64Jpeg}" }

        val mapped = messages.map { msg ->
            when {
                msg.role == ChatRole.TOOL -> RequestMessage(
                    role = "tool",
                    content = MessageContent.text(msg.content),
                    toolCallId = msg.toolCallId
                )

                msg.role == ChatRole.ASSISTANT && msg.toolCalls.isNotEmpty() -> RequestMessage(
                    role = "assistant",
                    content = msg.content.takeIf { it.isNotEmpty() }?.let(MessageContent::text),
                    toolCalls = msg.toolCalls.map { call ->
                        OpenAiToolCall(
                            id = call.id,
                            function = OpenAiFunctionCall(
                                name = call.name,
                                arguments = call.argumentsJson
                            )
                        )
                    }
                )

                else -> RequestMessage(
                    role = msg.role.name.lowercase(),
                    content = MessageContent.text(msg.content)
                )
            }
        }.toMutableList()

        // OpenAI convention: images ride on the last user turn, and only that turn switches
        // to the content-part array form.
        if (dataUrls.isNotEmpty()) {
            val lastUserIndex = mapped.indexOfLast { it.role == "user" }
            if (lastUserIndex >= 0) {
                val original = mapped[lastUserIndex]
                val text = original.content?.let { element ->
                    if (element is kotlinx.serialization.json.JsonPrimitive) element.content else ""
                }.orEmpty()
                mapped[lastUserIndex] = original.copy(
                    content = MessageContent.withImages(text, dataUrls)
                )
            } else {
                mapped.add(
                    RequestMessage(
                        role = "user",
                        content = MessageContent.withImages("", dataUrls)
                    )
                )
            }
        }
        return mapped
    }

    private fun endpointUrl(): String {
        val base = config.baseUrl.trim().trimEnd('/')
        return if (base.endsWith("/chat/completions")) base
        else "$base/chat/completions"
    }

    private fun vendorMessage(payload: String): String? = try {
        json.decodeFromString(ErrorBody.serializer(), payload).error?.message
    } catch (e: Exception) {
        null
    }

    companion object {
        /**
         * Output cap for one agent action. A valid action JSON is far below this; the cap
         * exists to stop verbose models from turning a 2-second step into a 15-second one.
         */
        const val ACTION_MAX_TOKENS = 512

        /**
         * Endpoint/model pairs known to reject the optional action parameters. Shared per
         * process so a strict gateway costs one retry in total, not one per task.
         */
        private val rejectedOptionalParams =
            java.util.concurrent.ConcurrentHashMap<String, Boolean>()

        internal fun elapsedMsSince(startedAtNanos: Long): Long =
            (System.nanoTime() - startedAtNanos) / 1_000_000
    }
}
