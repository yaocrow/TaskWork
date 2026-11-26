package com.taskwork.core.share

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Builds the multi-message transcript used by copy, share and save-as-file. It stays a
 * pure text helper so the chat screen never has to duplicate role/timestamp formatting.
 */
object MessageBatchShareText {

    data class Entry(
        val role: String,
        val content: String,
        val createdAt: Long,
        val hasAttachment: Boolean = false
    )

    fun transcript(entries: List<Entry>): String {
        if (entries.isEmpty()) return ""
        return buildString {
            entries.forEachIndexed { index, entry ->
                if (index > 0) append('\n')
                append("## ${index + 1}. ${MessageShareText.roleLabel(entry.role)} · ")
                append(formatTime(entry.createdAt))
                append("\n\n")
                append(
                    when {
                        entry.content.isNotBlank() -> entry.content.trim()
                        entry.hasAttachment -> "[图片]"
                        else -> "[空消息]"
                    }
                )
                append("\n")
            }
        }
    }

    fun document(transcript: String, count: Int): String = buildString {
        append("# TaskWork 对话摘录\n\n")
        append("- 共 $count 条消息\n\n")
        append("---\n\n")
        append(transcript.trimEnd())
        append('\n')
    }

    fun fileName(epochMillis: Long): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA)
            .format(Date(epochMillis))
        return "TaskWork-对话摘录-$stamp.md"
    }

    private fun formatTime(epochMillis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(epochMillis))
}
