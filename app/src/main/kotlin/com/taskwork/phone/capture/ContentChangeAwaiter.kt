package com.taskwork.phone.capture

import kotlinx.coroutines.delay

/**
 * Bounded wait for a visible content change after an action.
 *
 * Accessibility revision events are not guaranteed for an in-place label update (a counter,
 * toggle or selection). The post-action tree can therefore be captured before the app
 * recomposes even though the click succeeded. This policy lets the controller re-read the
 * tree until its content signature changes, then hand the updated snapshot to the model.
 */
data class ContentChangePolicy(
    val pollIntervalMs: Long = 40,
    val maxWaitMs: Long = 600
) {
    init {
        require(pollIntervalMs > 0)
        require(maxWaitMs > 0)
    }
}

enum class ContentChangeOutcome { CHANGED, UNCHANGED, CANCELLED }

data class ContentChangeReport(
    val outcome: ContentChangeOutcome,
    val polls: Int,
    val elapsedMs: Long
)

object ContentChangeAwaiter {

    suspend fun awaitChange(
        beforeSignature: Long,
        policy: ContentChangePolicy = ContentChangePolicy(),
        observeSignature: suspend () -> Long,
        now: () -> Long,
        isCancelled: () -> Boolean = { false },
        pause: suspend (Long) -> Unit = { delay(it) }
    ): ContentChangeReport {
        val startedAt = now()
        var polls = 0
        while (true) {
            if (isCancelled()) {
                return ContentChangeReport(
                    ContentChangeOutcome.CANCELLED, polls, now() - startedAt
                )
            }
            val signature = observeSignature()
            polls++
            val current = now()
            if (signature != beforeSignature) {
                return ContentChangeReport(
                    ContentChangeOutcome.CHANGED, polls, current - startedAt
                )
            }
            val elapsed = current - startedAt
            if (elapsed >= policy.maxWaitMs) {
                return ContentChangeReport(
                    ContentChangeOutcome.UNCHANGED, polls, elapsed
                )
            }
            val sleep = minOf(policy.pollIntervalMs, policy.maxWaitMs - elapsed)
                .coerceAtLeast(1)
            pause(sleep)
        }
    }
}
