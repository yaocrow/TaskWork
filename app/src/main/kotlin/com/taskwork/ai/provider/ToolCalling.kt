package com.taskwork.ai.provider

import kotlinx.serialization.json.JsonObject

/**
 * One callable tool advertised to a model.
 *
 * [parameters] is a JSON Schema object (the same shape every wire protocol expects). Keeping
 * it as raw JSON rather than a Kotlin model lets one definition be projected into OpenAI,
 * Anthropic, Gemini and Ollama requests without lossy conversion.
 */
data class ToolDefinition(
    val name: String,
    val description: String,
    val parameters: JsonObject
)

/**
 * One tool invocation returned by a model.
 *
 * [argumentsJson] is kept as text because providers disagree on whether arguments are a JSON
 * string (OpenAI/Ollama) or an object (Anthropic/Gemini). The agent layer parses it once and
 * validates every field before anything touches the phone.
 */
data class ToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String = "{}"
)