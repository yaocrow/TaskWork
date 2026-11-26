package com.taskwork.ai.model

/**
 * Vendor preset catalogue, in the spirit of cc-switch: choosing a vendor fills in the
 * endpoint, wire protocol, a sensible default model and capability defaults in one tap.
 *
 * Every entry is a *preset*, not a hard-coded integration. Base URL and model stay editable,
 * so gateways, proxies and self-hosted deployments keep working. [CUSTOM] starts from the
 * OpenAI-compatible shape but lets the user pick any protocol explicitly.
 */
enum class ProviderType(
    val displayName: String,
    val protocol: ProviderProtocol,
    val suggestedBaseUrl: String,
    val defaultModel: String,
    val defaultVision: Boolean,
    val defaultToolCalling: Boolean,
    val defaultStructuredOutput: Boolean,
    val defaultStreaming: Boolean,
    val requiresApiKey: Boolean,
    val group: String,
    val note: String = ""
) {
    OPENAI(
        displayName = "OpenAI",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4.1",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "国际厂商"
    ),
    ANTHROPIC(
        displayName = "Anthropic Claude",
        protocol = ProviderProtocol.ANTHROPIC_MESSAGES,
        suggestedBaseUrl = "https://api.anthropic.com",
        defaultModel = "claude-sonnet-4-5",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = false,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "国际厂商",
        note = "Claude 原生 Messages 协议。此接口没有 response_format，结构化动作依靠提示词约束。"
    ),
    GEMINI(
        displayName = "Google Gemini",
        protocol = ProviderProtocol.GEMINI_NATIVE,
        suggestedBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-2.5-flash",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "国际厂商",
        note = "Gemini 原生 generateContent 协议。若你使用的是 /v1beta/openai 兼容端点，请在协议中改选 OpenAI。"
    ),
    XAI(
        displayName = "xAI Grok",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://api.x.ai/v1",
        defaultModel = "grok-4",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "国际厂商"
    ),
    MISTRAL(
        displayName = "Mistral",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://api.mistral.ai/v1",
        defaultModel = "pixtral-large-latest",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "国际厂商"
    ),
    GROQ(
        displayName = "Groq",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "meta-llama/llama-4-scout-17b-16e-instruct",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "国际厂商"
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "google/gemini-2.5-flash",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "聚合网关",
        note = "一个 Key 接通多家模型。可在模型列表里选择任意已开通的模型。"
    ),
    DEEPSEEK(
        displayName = "DeepSeek",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat",
        defaultVision = false,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "国内厂商",
        note = "DeepSeek 官方文本模型暂不接收图片，手机操控会退回无障碍文字模式。"
    ),
    MOONSHOT(
        displayName = "Moonshot Kimi",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://api.moonshot.cn/v1",
        defaultModel = "kimi-latest",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "国内厂商"
    ),
    QWEN(
        displayName = "阿里通义千问",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        defaultModel = "qwen-vl-max",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "国内厂商"
    ),
    ZHIPU(
        displayName = "智谱 GLM",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
        defaultModel = "glm-4.5v",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "国内厂商"
    ),
    SILICONFLOW(
        displayName = "硅基流动 SiliconFlow",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://api.siliconflow.cn/v1",
        defaultModel = "Qwen/Qwen2.5-VL-72B-Instruct",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "聚合网关"
    ),
    TOGETHER(
        displayName = "Together AI",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://api.together.xyz/v1",
        defaultModel = "meta-llama/Llama-4-Scout-17B-16E-Instruct",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "聚合网关"
    ),
    FIREWORKS(
        displayName = "Fireworks AI",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://api.fireworks.ai/inference/v1",
        defaultModel = "accounts/fireworks/models/llama4-scout-instruct-basic",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "聚合网关"
    ),
    CEREBRAS(
        displayName = "Cerebras",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "https://api.cerebras.ai/v1",
        defaultModel = "llama-4-scout-17b-16e-instruct",
        defaultVision = false,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "聚合网关",
        note = "Cerebras 以极低延迟见长，适合纯文字与无障碍模式。"
    ),
    OLLAMA(
        displayName = "Ollama（本机）",
        protocol = ProviderProtocol.OLLAMA_CHAT,
        suggestedBaseUrl = "http://127.0.0.1:11434",
        defaultModel = "llama3.2-vision",
        defaultVision = true,
        defaultToolCalling = false,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = false,
        group = "本地服务",
        note = "无需 API Key。Android 手机需能访问该地址；若 Ollama 跑在电脑上，请填写电脑的局域网 IP。"
    ),
    LM_STUDIO(
        displayName = "LM Studio（本机）",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "http://127.0.0.1:1234/v1",
        defaultModel = "",
        defaultVision = false,
        defaultToolCalling = false,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = false,
        group = "本地服务",
        note = "无需 API Key。模型名请点「获取模型」自动拉取。"
    ),
    CUSTOM(
        displayName = "自定义接口",
        protocol = ProviderProtocol.OPENAI_CHAT,
        suggestedBaseUrl = "",
        defaultModel = "",
        defaultVision = true,
        defaultToolCalling = true,
        defaultStructuredOutput = true,
        defaultStreaming = true,
        requiresApiKey = true,
        group = "自定义",
        note = "可对接 vLLM、OneAPI、New API、企业网关等。协议可在下方手动切换。"
    );

    /** Kept for source compatibility with earlier UI code; every preset is selectable now. */
    val supported: Boolean get() = true

    /**
     * Rows written before v0.6 have no protocol column. Gemini used to be configured through
     * its OpenAI-compatible endpoint, so that legacy shape must stay on OpenAI Chat.
     */
    fun legacyProtocol(storedBaseUrl: String): ProviderProtocol =
        if (this == GEMINI && storedBaseUrl.contains("/openai", ignoreCase = true)) {
            ProviderProtocol.OPENAI_CHAT
        } else {
            protocol
        }

    companion object {
        val selectable: List<ProviderType> get() = entries

        fun fromName(name: String?): ProviderType =
            entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) } ?: CUSTOM

        /** Grouped in catalogue order for the picker UI. */
        fun grouped(): List<Pair<String, List<ProviderType>>> =
            entries.groupBy { it.group }.map { (group, types) -> group to types }
    }
}
