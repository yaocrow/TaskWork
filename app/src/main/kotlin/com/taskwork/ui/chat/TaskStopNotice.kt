package com.taskwork.ui.chat

/**
 * Resolves the transient "stopping" banner once the run has actually ended.
 *
 * The stop request is optimistic: [ChatViewModel.stopTask] flips the notice
 * immediately, but the agent may need a model round-trip before it can unwind.
 * If the run then ends without another notice, the old text must not stay on
 * screen forever.
 */
internal object TaskStopNotice {
    const val STOPPING = "正在停止任务…"
    const val STOPPED = "任务已停止"

    fun resolveAfterEnd(current: String?, summary: String?): String? {
        val cleanSummary = summary?.trim()?.takeIf { it.isNotEmpty() }
        if (current == null) return cleanSummary
        if (current != STOPPING) return current
        return cleanSummary ?: STOPPED
    }
}