package com.taskwork.ai.model

/**
 * Domain representation of a configured AI provider.
 *
 * [type] is the vendor preset (drives naming and defaults); [protocol] is the actual wire
 * protocol sent over HTTP. They are separate so a gateway can reuse a vendor preset while
 * pointing at a different protocol, and so the factory has a single unambiguous switch.
 *
 * The [apiKey] is only ever populated in memory after decryption and must never
 * be written to source, logs, or ordinary persistent storage in plaintext.
 */
data class ProviderConfig(
    val id: Long = 0,
    val name: String,
    val type: ProviderType,
    val baseUrl: String,
    val modelName: String,
    val capabilities: ModelCapabilities = ModelCapabilities(),
    val apiKey: String? = null,
    val isDefault: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val protocol: ProviderProtocol = ProviderProtocol.OPENAI_CHAT,
    /** Extra HTTP headers, e.g. OpenRouter's HTTP-Referer/X-Title or a gateway token. */
    val customHeaders: Map<String, String> = emptyMap()
) {
    val hasApiKey: Boolean get() = !apiKey.isNullOrEmpty()

    /** Whether a missing key is a hard error for this provider. */
    val needsApiKey: Boolean
        get() = protocol != ProviderProtocol.OLLAMA_CHAT && type.requiresApiKey

    /** A stable one-line description for lists and diagnostics. */
    val summary: String get() = "${type.displayName} · ${protocol.shortName} · $modelName"
}
