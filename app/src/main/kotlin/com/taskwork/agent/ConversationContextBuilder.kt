package com.taskwork.agent

/**
 * Builds the compact "what happened earlier in this conversation" block that lets a follow-up
 * task such as "第 3 题也做了" refer to the previous run.
 *
 * Android-free on purpose: the windowing/truncation rules are fully unit tested. The history is
 * deliberately short — the current screen is always the source of truth, and every extra token
 * is paid again on every step of the run.
 */
object ConversationContextBuilder {

    data class Message(val role: String, val content: String)

    private const val MAX_MESSAGES = 5
    private const val MAX_CHARS_PER_MESSAGE = 160
    private const val MAX_TOTAL_CHARS = 700

    /**
     * @param messages full ordered conversation, oldest first, including the task message that
     *   was just written for the current run.
     * @param currentTask the task about to run; trailing copies of it are dropped so the same
     *   sentence is not sent twice.
     */
    fun build(
        messages: List<Message>,
        currentTask: String,
        maxChars: Int = MAX_TOTAL_CHARS
    ): String {
        val normalizedTask = currentTask.trim()
        val history = messages
            .dropLastWhile { it.role.equals("USER", ignoreCase = true) && it.content.trim() == normalizedTask }
            .takeLast(MAX_MESSAGES)
        if (history.isEmpty()) return ""

        val lines = ArrayList<String>(history.size)
        var used = 0
        for (message in history.asReversed()) {
            val role = if (message.role.equals("USER", ignoreCase = true)) "用户" else "助手"
            val text = message.content
                .replace('\r', ' ')
                .replace('\n', ' ')
                .trim()
                .let { if (it.length <= MAX_CHARS_PER_MESSAGE) it else it.take(MAX_CHARS_PER_MESSAGE) + "…" }
            if (text.isEmpty()) continue
            val line = "$role：$text"
            if (used + line.length + 1 > maxChars && lines.isNotEmpty()) break
            lines.add(line)
            used += line.length + 1
        }
        if (lines.isEmpty()) return ""
        return lines.asReversed().joinToString("\n")
    }
}
