package com.taskwork.ai.provider

import com.taskwork.ai.model.ModelCapabilities
import com.taskwork.ai.model.ProviderConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * A single chat turn.
 *
 * [toolCallId] is set on a [ChatRole.TOOL] result; [toolCalls] is set on an assistant turn that
 * requested tools. Both default to empty so every existing text-only caller stays source
 * compatible.
 */
data class ChatMessage(
    val role: ChatRole,
    val content: String,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolCalls: List<ToolCall> = emptyList()
)

enum class ChatRole { SYSTEM, USER, ASSISTANT, TOOL }

/** Reference to an image supplied to a vision model. The bytes are not persisted by default. */
data class ImageRef(
    val base64Jpeg: String,
    val mimeType: String = "image/jpeg",
    val widthPx: Int? = null,
    val heightPx: Int? = null
)

/**
 * Multimodal request: text plus zero or more images and, optionally, a native tool catalogue.
 *
 * When [tools] is empty the provider behaves exactly as before (plain completion). When it is
 * non-empty the provider sends the native tool schema for its protocol and parses tool calls
 * out of the reply. The agent layer still executes every call through SafetyGate.
 */
data class MultimodalRequest(
    val messages: List<ChatMessage>,
    val images: List<ImageRef> = emptyList(),
    val tools: List<ToolDefinition> = emptyList(),
    /** Ask a compatible thinking model to skip hidden reasoning for routine action steps. */
    val fastMode: Boolean = false
)

/** Token accounting returned by the provider. */
data class TokenUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    /** Exact cost reported by the provider (OpenRouter and some gateways); 0 when unknown. */
    val costUsd: Double = 0.0,
    /** Input tokens served from a provider-side prompt cache (OpenAI/DeepSeek/Anthropic). */
    val cachedPromptTokens: Int = 0,
    /** Input tokens written into a provider-side cache (Anthropic cache_creation_input_tokens). */
    val cacheCreationPromptTokens: Int = 0
) {
    /**
     * Some gateways omit `total_tokens` but still return the prompt/completion split. Never
     * double-count: prefer the server's total, otherwise derive it from the two components.
     */
    val billedTokens: Int
        get() = if (totalTokens > 0) totalTokens else promptTokens + completionTokens
}

/** One provider reply's usage together with the adapter that actually served it. */
data class UsageSample(
    val providerName: String,
    val modelName: String,
    val usage: TokenUsage
)
/**
 * Incremental stream output. Usage is emitted only after the protocol reports it, normally at
 * the end of the stream. Providers without a usage channel only emit [Text].
 */
sealed interface ProviderStreamEvent {
    data class Text(val text: String) : ProviderStreamEvent

    data class Usage(val sample: UsageSample) : ProviderStreamEvent
}

/**
 * Incremental decision output. [ContentDelta] and [ToolCallReady] may arrive before the
 * model has finished the reply, so the agent loop can execute a complete first action
 * without waiting for the whole batch. [Completed] is always emitted last and carries the
 * same normalized reply the non-streaming path would return.
 */
sealed interface ProviderActionStreamEvent {
    data class ContentDelta(val text: String) : ProviderActionStreamEvent

    data class ToolCallReady(val call: ToolCall) : ProviderActionStreamEvent

    data class Completed(val reply: ProviderReply) : ProviderActionStreamEvent
}

/**
 * Normalized reply from a provider.
 *
 * [actionJson] carries an optional structured action for the legacy JSON protocol.
 * [toolCalls] carries native tool invocations. At most one of the two is populated by an
 * action request.
 */
data class ProviderReply(
    val text: String,
    val actionJson: String? = null,
    val usage: TokenUsage = TokenUsage(),
    val finishReason: String? = null,
    val toolCalls: List<ToolCall> = emptyList(),
    /** Adapter that produced this reply; preserved through failover for honest accounting. */
    val providerName: String = "",
    val modelName: String = ""
) {
    val hasToolCalls: Boolean get() = toolCalls.isNotEmpty()
}

/** Result of a connectivity/capability check. */
data class ConnectionResult(
    val connected: Boolean,
    val message: String,
    val capabilities: ModelCapabilities? = null,
    /** End-to-end round trip of the probe request, when one was made. */
    val latencyMs: Long? = null
)

/**
 * Unified provider abstraction (project specification section 5.1).
 * Concrete network implementations are added in stage 4 and later.
 */
interface AIProvider {
    val config: ProviderConfig

    suspend fun sendMessage(messages: List<ChatMessage>): ProviderReply

    suspend fun sendMultimodalMessage(request: MultimodalRequest): ProviderReply

    fun streamResponse(messages: List<ChatMessage>): Flow<String>

    /**
     * Streams text and, when the wire protocol reports it, one terminal usage sample.
     *
     * The default keeps every existing provider source-compatible by treating its text-only
     * stream as a sequence of [ProviderStreamEvent.Text]. Adapters can override this method to
     * expose exact token usage without changing the public text-stream API.
     */
    fun streamResponseWithUsage(messages: List<ChatMessage>): Flow<ProviderStreamEvent> =
        streamResponse(messages).map { ProviderStreamEvent.Text(it) }

    suspend fun requestAction(request: MultimodalRequest): ProviderReply

    /**
     * Whether this adapter can stream an action reply. The default is false so every
     * provider keeps the existing non-streaming path; adapters opt in explicitly.
     */
    val supportsActionStreaming: Boolean get() = false

    /**
     * Streams one action reply. The default implementation is a compatibility fallback:
     * it performs the ordinary blocking request and emits only [ProviderActionStreamEvent.Completed].
     * Callers must check [supportsActionStreaming] before relying on incremental execution.
     */
    fun streamAction(request: MultimodalRequest): Flow<ProviderActionStreamEvent> = flow {
        emit(ProviderActionStreamEvent.Completed(requestAction(request)))
    }

    /**
     * Opens (or reuses) the TLS/HTTP connection to the provider host without generating
     * anything. The first real request of a task then skips DNS + handshake, which is
     * typically 200-600ms on a mobile network. Failures are ignored by the caller.
     */
    suspend fun warmUp() = Unit
    suspend fun testConnection(): ConnectionResult

    fun getModelCapabilities(): ModelCapabilities
}
