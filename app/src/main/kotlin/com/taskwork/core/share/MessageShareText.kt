package com.taskwork.core.share

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Builds the small, shareable Markdown document for one message. */
object MessageShareText {

    const val MAX_TEXT_SHARE_CHARS = 120_000

    fun roleLabel(role: String): String =
        if (role.equals("USER", ignoreCase = true)) "提问" else "回答"

    fun fileName(role: String, createdAt: Long): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(Date(createdAt))
        return "TaskWork-${roleLabel(role)}-$stamp.md"
    }

    fun document(role: String, content: String, createdAt: Long): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(createdAt))
        return buildString {
            append("# TaskWork 消息\n\n")
            append("- 角色：${roleLabel(role)}\n")
            append("- 时间：$stamp\n\n")
            append("---\n\n")
            append(content)
            if (!content.endsWith("\n")) append('\n')
        }
    }
}
