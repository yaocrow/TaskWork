package com.taskwork.ai.provider

import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.network.HttpExecutor
import com.taskwork.ai.network.OkHttpExecutor
import com.taskwork.ai.network.OkHttpStreamingExecutor
import com.taskwork.ai.network.StreamingExecutor

/**
 * Builds the runtime provider graph from stored configuration.
 *
 * Ordering rules:
 *  - the explicitly selected provider (chat screen dropdown) is the primary;
 *  - otherwise the provider marked "default" in settings is the primary;
 *  - otherwise the first configured provider is the primary.
 *
 * Every remaining provider becomes a fallback, chained so a run can survive more than one
 * outage. One OkHttp connection pool is shared by all adapters.
 *
 * Protocol dispatch lives here and nowhere else: the UI stores a protocol enum, and this
 * factory turns it into the correct adapter (OpenAI-compatible, Anthropic Messages, Gemini
 * native or Ollama).
 */
class AIProviderFactory(
    private val http: HttpExecutor,
    private val streaming: StreamingExecutor
) {

    fun assemble(configs: List<ProviderConfig>): AIProvider? = assembleWithPrimary(null, configs)

    /** A single provider without failover, used by "test connection" and the chat path. */
    fun single(config: ProviderConfig): AIProvider =
        RetryingProvider(create(config))

    /** Model discovery reuses the shared HTTP executor (and its connection pool). */
    fun modelDiscovery(): ModelDiscoveryService = ModelDiscoveryService(http)

    /** Creates the adapter matching [ProviderConfig.protocol]. */
    fun create(config: ProviderConfig): AIProvider = when (config.protocol) {
        ProviderProtocol.OPENAI_CHAT -> OpenAiCompatProvider(config, http, streaming)
        ProviderProtocol.ANTHROPIC_MESSAGES -> AnthropicMessagesProvider(config, http, streaming)
        ProviderProtocol.GEMINI_NATIVE -> GeminiNativeProvider(config, http, streaming)
        ProviderProtocol.OLLAMA_CHAT -> OllamaProvider(config, http, streaming)
    }

    /**
     * @param primaryId provider explicitly chosen by the user for this request; null falls
     *   back to the provider flagged `isDefault`.
     */
    fun assembleWithPrimary(primaryId: Long?, configs: List<ProviderConfig>): AIProvider? {
        if (configs.isEmpty()) return null

        val primaryConfig = configs.firstOrNull { it.id == primaryId }
            ?: configs.firstOrNull { it.isDefault }
            ?: configs.first()

        // Prefer providers that actually have a key as backups; a keyless cloud provider would
        // fail immediately and just delay the chain. Local providers legitimately have no key.
        val backups = configs
            .filter { it.id != primaryConfig.id }
            .sortedByDescending { it.hasApiKey || !it.needsApiKey }

        return buildChain(listOf(primaryConfig) + backups)
    }

    /** Folds an ordered list into `primary -> Failover(backup1, Failover(backup2, ...))`. */
    private fun buildChain(ordered: List<ProviderConfig>): AIProvider {
        var provider: AIProvider = RetryingProvider(create(ordered.last()))
        for (index in ordered.size - 2 downTo 0) {
            provider = FailoverProvider(
                primary = RetryingProvider(create(ordered[index])),
                fallback = provider
            )
        }
        return provider
    }

    companion object {
        /**
         * Default factory sharing one connection pool. Streaming gets its own client derived
         * from the same pool so long generations are not cut off by the short read timeout.
         */
        fun create(): AIProviderFactory {
            val client = OkHttpExecutor.defaultClient()
            val streamingClient = OkHttpExecutor.defaultStreamingClient()
            return AIProviderFactory(
                http = OkHttpExecutor(client),
                streaming = OkHttpStreamingExecutor(streamingClient)
            )
        }
    }
}
