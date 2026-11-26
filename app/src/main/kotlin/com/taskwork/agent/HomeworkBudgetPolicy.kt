package com.taskwork.agent

/**
 * Budget policy for worksheet/homework runs.
 *
 * The default caps (50 actions / 60 API requests / 10 minutes) are tuned for short
 * navigation tasks. A worksheet can contain up to [HomeworkProgressTracker.DEFAULT_MAX_QUESTIONS]
 * questions and needs roughly two actions per question ("write answer" + "next question"),
 * so the untouched defaults cannot finish a long assignment.
 *
 * This only raises an *untouched* default budget. If the user has explicitly configured a
 * different cap, that choice stays authoritative; this policy never lowers a limit.
 */
object HomeworkBudgetPolicy {

    const val HOMEWORK_MAX_STEPS = 360
    const val HOMEWORK_MAX_API_REQUESTS = 360
    const val HOMEWORK_MAX_RUN_MS = 1_800_000L

    private val HOMEWORK_WORDS = listOf(
        "作业", "答题", "做题", "习题", "试卷", "刷题", "雨课堂",
        "homework", "assignment", "worksheet", "quiz"
    )

    /** True when the task wording describes a worksheet/answer task rather than navigation. */
    fun looksLikeHomeworkTask(task: String): Boolean {
        val normalized = task.lowercase()
        return HOMEWORK_WORDS.any(normalized::contains)
    }

    /**
     * Returns [base] unchanged unless this is a homework task using the stock defaults.
     * A user-configured value is never overridden.
     */
    fun effective(task: String, base: TaskLimits): TaskLimits {
        if (!looksLikeHomeworkTask(task)) return base
        if (!usesStockDefaults(base)) return base
        return base.copy(
            maxSteps = HOMEWORK_MAX_STEPS,
            maxApiRequests = HOMEWORK_MAX_API_REQUESTS,
            maxRunMs = HOMEWORK_MAX_RUN_MS
        )
    }

    private fun usesStockDefaults(base: TaskLimits): Boolean =
        base.maxSteps == TaskLimits.FALLBACK.maxSteps &&
            base.maxApiRequests == TaskLimits.FALLBACK.maxApiRequests &&
            base.maxRunMs == TaskLimits.FALLBACK.maxRunMs
}