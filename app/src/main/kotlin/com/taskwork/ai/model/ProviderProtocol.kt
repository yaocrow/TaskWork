package com.taskwork.ai.model

/**
 * The wire protocol a provider speaks.
 *
 * Vendor identity (OpenAI, DeepSeek, Kimi, ...) and wire protocol are deliberately separate:
 * dozens of vendors expose the same OpenAI Chat Completions shape, while Anthropic, Google
 * Gemini and Ollama each have a native shape of their own. The provider factory dispatches on
 * this enum, so the UI never has to assemble protocol-specific JSON itself.
 */
enum class ProviderProtocol(
    val displayName: String,
    val shortName: String,
    val note: String
) {
    OPENAI_CHAT(
        displayName = "OpenAI Chat Completions",
        shortName = "OpenAI",
        note = "POST /chat/completions，兼容 OpenAI、DeepSeek、Kimi、通义、智谱、OpenRouter 等大多数服务"
    ),
    ANTHROPIC_MESSAGES(
        displayName = "Anthropic Messages",
        shortName = "Claude",
        note = "POST /v1/messages，Claude 原生协议（x-api-key + anthropic-version）"
    ),
    GEMINI_NATIVE(
        displayName = "Google Gemini 原生",
        shortName = "Gemini",
        note = "POST /models/{model}:generateContent，Gemini 原生协议（x-goog-api-key）"
    ),
    OLLAMA_CHAT(
        displayName = "Ollama 原生",
        shortName = "Ollama",
        note = "POST /api/chat，本机 Ollama 原生协议，无需 API Key"
    );

    companion object {
        fun fromName(name: String?): ProviderProtocol? =
            entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) }
    }
}
