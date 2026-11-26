package com.taskwork.agent

/**
 * Accumulated completion state for every question seen during one homework run.
 *
 * The model only sees the current screen. On a long worksheet it can scroll past a blank
 * question and never come back, or it can forget that an earlier question was already
 * filled. This snapshot is local memory: it survives scrolling, element-id changes and
 * screen re-renders, and it never touches the device or the network.
 */
data class HomeworkProgressSnapshot(
    val seenQuestionNumbers: List<Int>,
    val completedQuestionNumbers: List<Int>,
    val incompleteQuestionNumbers: List<Int>,
    val visibleQuestionNumbers: List<Int>,
    val pendingElsewhere: List<Int>,
    /** True when this run picked up a previously saved checkpoint. */
    val restoredFromCheckpoint: Boolean = false
) {
    val seenCount: Int get() = seenQuestionNumbers.size
    val completedCount: Int get() = completedQuestionNumbers.size
    val pendingCount: Int get() = incompleteQuestionNumbers.size
    val hasPending: Boolean get() = incompleteQuestionNumbers.isNotEmpty()

    /** One-line badge for the task panel; null when no question has been tracked yet. */
    fun summary(): String? {
        if (seenQuestionNumbers.isEmpty()) return null
        return buildString {
            if (restoredFromCheckpoint) append("已恢复断点 · ")
            append("已见 ").append(seenCount).append(" 题 · 完成 ").append(completedCount)
            if (hasPending) {
                append(" · 待补 ").append(compactNumbers(incompleteQuestionNumbers))
            } else {
                append(" · 已见题目全部完成")
            }
        }
    }

    /** Rules injected into the Rain Classroom prompt; empty when nothing is tracked. */
    fun promptBlock(): String {
        if (seenQuestionNumbers.isEmpty()) return ""
        return buildString {
            appendLine("—— 跨屏作业进度（本地记忆，随滚动累计）——")
            if (restoredFromCheckpoint) {
                appendLine("已恢复断点（本地）：这些进度来自上次未完成任务（App 重启或任务中断前的本地断点）。" +
                    "先确认当前作业与上次是否同一份；如果不是，忽略旧记录，按新作业处理。")
            }
            append("本次任务已见 ").append(seenCount).append(" 题：本地确认完成 ")
                .append(completedCount).append(" 题，")
            if (hasPending) {
                append("仍有 ").append(pendingCount).append(" 题可能需要补。")
            } else {
                append("已见题目最后一次看到时都已填写。")
            }
            appendLine()
            if (hasPending) {
                appendLine("仍待补：${compactNumbers(incompleteQuestionNumbers)}。")
            }
            if (pendingElsewhere.isNotEmpty()) {
                appendLine("此前看到但不在当前屏的未完成题：${compactNumbers(pendingElsewhere)}。")
            }
            val currentIncomplete = incompleteQuestionNumbers.filter { it in visibleQuestionNumbers }
            if (currentIncomplete.isNotEmpty()) {
                appendLine("当前屏仍未完成：${compactNumbers(currentIncomplete)}。")
            }
            if (hasPending) {
                appendLine("规则：当前屏的题优先补完；当前屏没有可补的题时，向上滚动回到上面的题号补漏；滚动不等于完成。")
                appendLine("提交前必须先把这些题补完；没有明确提交要求时不要点击提交或交卷。")
            } else {
                appendLine("规则：已见题目都已填写，不要重复输入或覆盖；" +
                    "继续向下滚动检查还没出现过的题，确认后直接 finish。")
            }
        }
    }

    private fun compactNumbers(numbers: List<Int>): String {
        if (numbers.isEmpty()) return ""
        val shown = numbers.take(MAX_LISTED_NUMBERS)
        val suffix = if (numbers.size > shown.size) " 等 ${numbers.size} 题" else ""
        return "第" + shown.joinToString("、") + "题" + suffix
    }

    private companion object {
        const val MAX_LISTED_NUMBERS = 10
    }
}

/**
 * Per-run worksheet memory.
 *
 * The latest observation of a question wins: filling it clears the gap, and a later screen
 * that shows it blank again puts it back on the pending list. Questions are keyed by their
 * printed number, which is how students and Rain Classroom refer to them.
 */
class HomeworkProgressTracker(private val maxQuestions: Int = DEFAULT_MAX_QUESTIONS) {

    private data class Tracked(
        val number: Int,
        val complete: Boolean,
        val lastSeenStep: Int
    )

    private val states = LinkedHashMap<Int, Tracked>()
    private var restoredFromCheckpoint = false

    /** Seeds the tracker from a saved checkpoint; the next real observation still wins. */
    fun restore(checkpoint: HomeworkCheckpoint) {
        states.clear()
        val completed = checkpoint.completedQuestionNumbers.toSet()
        checkpoint.seenQuestionNumbers.distinct().forEach { number ->
            states[number] = Tracked(
                number = number,
                complete = number in completed,
                lastSeenStep = 0
            )
        }
        restoredFromCheckpoint = states.isNotEmpty()
    }

    /**
     * Updates the memory with one observation. Returns null until a worksheet question has
     * been seen. Non-homework screens are ignored but do not erase earlier progress.
     */
    fun observe(screen: RainClassroomScreen, stepNo: Int): HomeworkProgressSnapshot? {
        if (!screen.detected || !screen.isHomeworkPage || screen.questions.isEmpty()) {
            return snapshot()
        }
        val visible = screen.questions.map { it.number }.distinct()
        screen.questions.forEach { question ->
            states[question.number] = Tracked(
                number = question.number,
                complete = isComplete(question),
                lastSeenStep = stepNo
            )
        }
        while (states.size > maxQuestions) {
            val oldest = states.entries.minByOrNull { it.value.lastSeenStep }?.key ?: break
            states.remove(oldest)
        }
        return snapshot(visible)
    }

    /** Snapshot without a new observation, e.g. after leaving Rain Classroom mid-run. */
    fun snapshot(visible: List<Int> = emptyList()): HomeworkProgressSnapshot? {
        if (states.isEmpty()) return null
        val seen = states.keys.sorted()
        val completed = states.values.filter { it.complete }.map { it.number }.sorted()
        val incomplete = states.values.filterNot { it.complete }.map { it.number }.sorted()
        return HomeworkProgressSnapshot(
            seenQuestionNumbers = seen,
            completedQuestionNumbers = completed,
            incompleteQuestionNumbers = incomplete,
            visibleQuestionNumbers = visible,
            pendingElsewhere = incomplete.filterNot { it in visible },
            restoredFromCheckpoint = restoredFromCheckpoint
        )
    }

    companion object {
        const val DEFAULT_MAX_QUESTIONS = 150

        /** A question is complete when nothing visible is left blank or unselected. */
        fun isComplete(question: AssignmentQuestion): Boolean = when {
            question.emptyInputElementIds.isNotEmpty() -> false
            question.checkableOptionCount > 0 && question.selectedOptionCount == 0 -> false
            else -> true
        }
    }
}
