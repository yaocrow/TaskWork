package com.taskwork.agent

import com.taskwork.ai.provider.ChatRole
import com.taskwork.ai.provider.MultimodalRequest
import java.security.MessageDigest

/**
 * A deterministic fingerprint of the cacheable prefix: the system prompt and the tool
 * catalogue, in wire order. It is deliberately independent of user messages, screenshots,
 * timestamps and current screen state, so a provider can reuse the same prefix across steps
 * of one run.
 */
data class PromptPrefixFingerprint(
    val systemHash: String,
    val toolsHash: String,
    val prefixHash: String,
    val systemChars: Int,
    val toolCount: Int
)

object PromptPrefixCache {

    fun fingerprint(request: MultimodalRequest): PromptPrefixFingerprint {
        val systemText = request.messages
            .filter { it.role == ChatRole.SYSTEM }
            .joinToString("\u0000") { it.content }
        val toolsText = request.tools.joinToString("\u0000") { tool ->
            buildString {
                append(tool.name)
                append('\u001f')
                append(tool.description)
                append('\u001f')
                append(tool.parameters.toString())
            }
        }
        val prefixText = "$systemText\u0000$toolsText"
        return PromptPrefixFingerprint(
            systemHash = sha256(systemText),
            toolsHash = sha256(toolsText),
            prefixHash = sha256(prefixText),
            systemChars = systemText.length,
            toolCount = request.tools.size
        )
    }

    /** Short digest used in perf logs; never contains prompt text, only a stable hash. */
    fun short(value: String, length: Int = 12): String = value.take(length)

    private fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(
            text.toByteArray(Charsets.UTF_8)
        )
        return bytes.joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xff)
        }
    }
}