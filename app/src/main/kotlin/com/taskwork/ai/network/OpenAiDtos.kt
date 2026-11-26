package com.taskwork.ai.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Wire types for the OpenAI Chat Completions protocol.
 *
 * The same DTOs work against every OpenAI-compatible endpoint (OpenAI, DeepSeek, Moonshot,
 * Zhipu, vLLM, Ollama's OpenAI bridge, ...), which is the whole point of standardising on
 * this protocol.
 *
 * `content` is a raw [JsonElement] on purpose:
 *  - plain text is sent as a JSON string (`"content": "hi"`), which every compatible
 *    endpoint accepts;
 *  - multimodal turns are sent as the OpenAI content-part array.
 *
 * The previous implementation always sent the array form, which some strict/legacy
 * compatible endpoints reject with HTTP 400.
 */

// ---- request ---------------------------------------------------------------------------------

@Serializable
data class ChatCompletionRequest(
    @SerialName("model") val model: String,
    @SerialName("messages") val messages: List<RequestMessage>,
    @SerialName("response_format") val responseFormat: ResponseFormat? = null,
    @SerialName("temperature") val temperature: Double? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null,
    @SerialName("stream") val stream: Boolean? = null,
    @SerialName("stream_options") val streamOptions: StreamOptions? = null,
    @SerialName("chat_template_kwargs") val chatTemplateKwargs: JsonObject? = null,
    @SerialName("tools") val tools: List<OpenAiTool>? = null,
    @SerialName("tool_choice") val toolChoice: String? = null
)

/** Opts a streaming request into the terminal usage chunk supported by OpenAI and compatibles. */
@Serializable
data class StreamOptions(
    @SerialName("include_usage") val includeUsage: Boolean = true
)

@Serializable
data class RequestMessage(
    @SerialName("role") val role: String,
    /** Null only for an assistant turn whose whole payload is [toolCalls]. */
    @SerialName("content") val content: JsonElement? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    @SerialName("tool_calls") val toolCalls: List<OpenAiToolCall>? = null
)

/** One function exposed to the model. */
@Serializable
data class OpenAiTool(
    @SerialName("type") val type: String = "function",
    @SerialName("function") val function: OpenAiFunction
)

@Serializable
data class OpenAiFunction(
    @SerialName("name") val name: String,
    @SerialName("description") val description: String,
    @SerialName("parameters") val parameters: JsonObject
)

/** A tool invocation in either an assistant reply or a replayed history message. */
@Serializable
data class OpenAiToolCall(
    @SerialName("id") val id: String,
    @SerialName("type") val type: String = "function",
    @SerialName("function") val function: OpenAiFunctionCall
)

@Serializable
data class OpenAiFunctionCall(
    @SerialName("name") val name: String,
    @SerialName("arguments") val arguments: String = "{}"
)

@Serializable
data class ContentPart(
    @SerialName("type") val type: String,
    @SerialName("text") val text: String? = null,
    @SerialName("image_url") val imageUrl: ImageUrlPart? = null
) {
    companion object {
        fun text(value: String): ContentPart =
            ContentPart(type = "text", text = value)

        /**
         * @param dataUrl a fully formed data URL, e.g.
         *   `data:image/jpeg;base64,/9j/4AAQ...`
         */
        fun image(dataUrl: String): ContentPart =
            ContentPart(type = "image_url", imageUrl = ImageUrlPart(url = dataUrl))
    }
}

@Serializable
data class ImageUrlPart(
    @SerialName("url") val url: String
)

@Serializable
data class ResponseFormat(
    @SerialName("type") val type: String
) {
    companion object {
        val JSON_OBJECT = ResponseFormat("json_object")
    }
}

/** Helpers that turn domain strings into the two wire shapes accepted by compatible APIs. */
object MessageContent {

    private val json = Json { encodeDefaults = false }

    /** `"content": "plain text"` — the portable form for text-only turns. */
    fun text(value: String): JsonElement = JsonPrimitive(value)

    /**
     * `"content": [{image_url...}, {type:"text"...}]` — only used when images are attached,
     * because the content-part form is required for multimodal turns.
     */
    fun withImages(text: String, dataUrls: List<String>): JsonElement {
        if (dataUrls.isEmpty()) return text(text)
        return buildJsonArray {
            dataUrls.forEach { url ->
                addJsonObject {
                    put("type", "image_url")
                    put(
                        "image_url",
                        buildJsonObject { put("url", url) }
                    )
                }
            }
            if (text.isNotEmpty()) {
                addJsonObject {
                    put("type", "text")
                    put("text", text)
                }
            }
        }
    }

    /** Converts a typed [ContentPart] list into the array form (kept for callers/tests). */
    fun parts(parts: List<ContentPart>): JsonElement =
        JsonArray(parts.map { json.encodeToJsonElement(ContentPart.serializer(), it) })
}

// ---- response --------------------------------------------------------------------------------

@Serializable
data class ChatCompletionResponse(
    @SerialName("choices") val choices: List<Choice> = emptyList(),
    @SerialName("usage") val usage: UsageDto? = null
)

@Serializable
data class Choice(
    @SerialName("index") val index: Int = 0,
    @SerialName("message") val message: ResponseMessage? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class ResponseMessage(
    @SerialName("role") val role: String? = null,
    @SerialName("content") val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<OpenAiToolCall>? = null
)

@Serializable
data class UsageDto(
    @SerialName("prompt_tokens") val promptTokens: Int = 0,
    @SerialName("completion_tokens") val completionTokens: Int = 0,
    @SerialName("total_tokens") val totalTokens: Int = 0,
    /** OpenRouter-compatible gateways may return the exact charge for this request. */
    @SerialName("cost") val cost: JsonElement? = null,
    /** OpenAI-compatible prompt-cache detail; cached tokens are a subset of prompt_tokens. */
    @SerialName("prompt_tokens_details") val promptTokensDetails: PromptTokensDetails? = null,
    /** DeepSeek-compatible direct cache counters. */
    @SerialName("prompt_cache_hit_tokens") val promptCacheHitTokens: Int = 0,
    @SerialName("prompt_cache_miss_tokens") val promptCacheMissTokens: Int = 0
)

@Serializable
data class PromptTokensDetails(
    @SerialName("cached_tokens") val cachedTokens: Int = 0
)

// ---- streaming chunks (SSE) ------------------------------------------------------------------

@Serializable
data class ChatChunk(
    @SerialName("choices") val choices: List<ChunkChoice> = emptyList(),
    /** Present on the final usage-only chunk when stream_options.include_usage is supported. */
    @SerialName("usage") val usage: UsageDto? = null
)

@Serializable
data class ChunkChoice(
    @SerialName("index") val index: Int = 0,
    @SerialName("delta") val delta: Delta? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class Delta(
    @SerialName("role") val role: String? = null,
    @SerialName("content") val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<ChunkToolCall>? = null
)

/** Incremental function call carried by an OpenAI-compatible streaming delta. */
@Serializable
data class ChunkToolCall(
    @SerialName("index") val index: Int = 0,
    @SerialName("id") val id: String? = null,
    @SerialName("function") val function: ChunkFunction? = null
)

@Serializable
data class ChunkFunction(
    @SerialName("name") val name: String? = null,
    @SerialName("arguments") val arguments: String? = null
)

@Serializable
data class ErrorBody(
    @SerialName("error") val error: ErrorDetail? = null
)

@Serializable
data class ErrorDetail(
    @SerialName("message") val message: String? = null,
    @SerialName("type") val type: String? = null,
    @SerialName("code") val code: String? = null
)
