package com.taskwork.ai.network

import kotlinx.serialization.json.Json

/** Result of interpreting one SSE line. */
sealed interface SseEvent {
    /** A piece of incremental text. */
    data class Token(val text: String) : SseEvent

    /** The terminal `[DONE]` marker. */
    data object Done : SseEvent

    /** Keep-alive, comment, empty line, or chunk without text. */
    data object Ignore : SseEvent
}

/**
 * Line-by-line SSE parser. It is a pure function of the wire text so the streaming protocol
 * is unit-testable without a socket.
 *
 * OpenAI-compatible servers emit lines such as:
 *   data: {"choices":[{"delta":{"content":"你"}}]}
 *   ...
 *   data: [DONE]
 */
object SseParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseLine(rawLine: String): SseEvent {
        val line = rawLine.trim()
        if (!line.startsWith(DATA_PREFIX)) return SseEvent.Ignore

        val payload = line.removePrefix(DATA_PREFIX).trim()
        if (payload.isEmpty()) return SseEvent.Ignore
        if (payload == DONE_MARKER) return SseEvent.Done

        val chunk = try {
            json.decodeFromString(ChatChunk.serializer(), payload)
        } catch (e: Exception) {
            // A single malformed chunk must not kill the whole stream.
            return SseEvent.Ignore
        }
        val content = chunk.choices.firstOrNull()?.delta?.content
        return if (content.isNullOrEmpty()) SseEvent.Ignore
        else SseEvent.Token(content)
    }

    private const val DATA_PREFIX = "data:"
    private const val DONE_MARKER = "[DONE]"
}
