package com.taskwork.ai.provider

import com.taskwork.ai.network.ProviderException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

/**
 * Retries a provider call once when the failure is retryable and no byte was streamed.
 *
 * Agent planning is side-effect free: a timed-out [requestAction] can be asked again
 * without replaying a device action. This covers the common cold-start case where the
 * first multimodal call to a gateway times out and the immediate retry succeeds.
 */
class RetryingProvider(
    private val delegate: AIProvider,
    private val maxAttempts: Int = 2,
    private val retryDelayMs: Long = 250L
) : AIProvider {

    override val config = delegate.config

    private suspend fun <T> retry(block: suspend AIProvider.() -> T): T {
        var last: ProviderException? = null
        repeat(maxAttempts.coerceAtLeast(1)) { attempt ->
            try {
                return delegate.block()
            } catch (e: ProviderException) {
                last = e
                if (!e.kind.retryable || attempt == maxAttempts - 1) throw e
                delay(retryDelayMs)
            }
        }
        throw last ?: ProviderException(
            com.taskwork.ai.network.ProviderErrorKind.NETWORK,
            "provider retry exhausted"
        )
    }

    override suspend fun sendMessage(messages: List<ChatMessage>): ProviderReply =
        retry { sendMessage(messages) }

    override suspend fun sendMultimodalMessage(request: MultimodalRequest): ProviderReply =
        retry { sendMultimodalMessage(request) }

    override suspend fun requestAction(request: MultimodalRequest): ProviderReply =
        retry { requestAction(request) }

    override val supportsActionStreaming: Boolean
        get() = delegate.supportsActionStreaming

    override fun streamAction(request: MultimodalRequest): Flow<ProviderActionStreamEvent> =
        delegate.streamAction(request)

    override fun streamResponse(messages: List<ChatMessage>): Flow<String> =
        delegate.streamResponse(messages)

    override fun streamResponseWithUsage(messages: List<ChatMessage>): Flow<ProviderStreamEvent> =
        delegate.streamResponseWithUsage(messages)

    override suspend fun testConnection() = delegate.testConnection()

    override fun getModelCapabilities() = delegate.getModelCapabilities()
}