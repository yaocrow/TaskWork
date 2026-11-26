package com.taskwork.agent

/**
 * The user-configured limits for one task run. Read at task start and applied to the local
 * budget; the model cannot raise them.
 */
data class TaskLimits(
    val maxSteps: Int,
    val maxApiRequests: Int,
    /** Active time for one run; pause time is not counted. */
    val maxRunMs: Long = DEFAULT_MAX_RUN_MS
) {
    init {
        require(maxSteps >= 1) { "maxSteps must be at least 1" }
        require(maxApiRequests >= 1) { "maxApiRequests must be at least 1" }
        require(maxRunMs >= MIN_RUN_MS) { "maxRunMs must be at least $MIN_RUN_MS" }
    }

    companion object {
        /** Ten minutes by default: enough for a normal navigation task, still bounded. */
        const val DEFAULT_MAX_RUN_MS = 600_000L
        const val MIN_RUN_MS = 60_000L

        /** Fallback used if a preference cannot be read; mirrors the hard default budget. */
        val FALLBACK = TaskLimits(
            maxSteps = 50,
            maxApiRequests = 60,
            maxRunMs = DEFAULT_MAX_RUN_MS
        )
    }
}

/**
 * Supplies the limits for the task that is about to start. Kept as a narrow seam (like
 * [VisionUploadPolicy]) so production can read preferences while tests use a fixed value.
 */
fun interface TaskLimitSource {
    suspend fun limits(): TaskLimits
}
