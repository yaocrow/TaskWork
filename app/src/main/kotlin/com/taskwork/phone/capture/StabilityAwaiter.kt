package com.taskwork.phone.capture

import kotlinx.coroutines.delay

/**
 * Event-silence stability policy.
 *
 * A page is considered settled once the accessibility structure has produced no *new*
 * event for [quietMs]. The wait never blocks longer than [maxWaitMs], so a loading list or
 * an animation cannot stall one observation forever. [minWaitMs] gives callers a bounded
 * arrival window immediately after an action; without it a delay in the first window
 * event would be mistaken for an already-settled page.
 */
data class StabilityPolicy(
    val pollIntervalMs: Long = 30,
    val quietMs: Long = 150,
    val maxWaitMs: Long = 800,
    val minWaitMs: Long = 0
) {
    init {
        require(pollIntervalMs > 0)
        require(quietMs >= 0)
        require(maxWaitMs >= quietMs)
        require(minWaitMs >= 0)
    }
}

enum class StabilityOutcome { STABLE, TIMEOUT, CANCELLED }

/**
 * Deterministic event-quiet awaiter.
 *
 * The clock, event timestamp, event revision and pause function are injected so JVM tests
 * can prove the timing boundaries without a real sleep. Production passes the accessibility
 * uptime clock and `lastStructureEventAt`; only events that can change the target page
 * advance it, so background chat recomposition or system UI chrome cannot keep a page
 * "unstable" while a phone task runs in another app.
 */
object StabilityAwaiter {

    suspend fun awaitStable(
        policy: StabilityPolicy = StabilityPolicy(),
        now: () -> Long,
        lastEventAt: () -> Long,
        eventVersion: () -> Long = { 0L },
        isCancelled: () -> Boolean = { false },
        pause: suspend (Long) -> Unit = { delay(it) }
    ): StabilityOutcome {
        val startedAt = now()
        val deadline = startedAt + policy.maxWaitMs
        val startVersion = eventVersion()
        val initialEventAt = lastEventAt().coerceAtMost(startedAt)
        var anchor = if (initialEventAt > 0L) initialEventAt else startedAt
        var seenVersion = startVersion
        while (true) {
            if (isCancelled()) return StabilityOutcome.CANCELLED

            val current = now()
            val eventAt = lastEventAt().coerceAtMost(current)
            val currentVersion = eventVersion()
            if (currentVersion != seenVersion) {
                // The revision can change within the same uptime millisecond. Anchor at the
                // observation tick so a same-millisecond event still opens a full quiet window.
                seenVersion = currentVersion
                anchor = maxOf(anchor, eventAt, current)
            } else if (eventAt > anchor) {
                anchor = eventAt
            }

            val elapsed = current - startedAt
            val quietFor = current - anchor
            if (quietFor >= policy.quietMs && elapsed >= policy.minWaitMs) {
                return StabilityOutcome.STABLE
            }
            if (current >= deadline) {
                // The cap is a hard ceiling. A page that is still repainting is handed back
                // as TIMEOUT and observed once; the caller must never wait forever for silence.
                return StabilityOutcome.TIMEOUT
            }

            val remaining = deadline - current
            val sleep = minOf(policy.pollIntervalMs, remaining).coerceAtLeast(1)
            pause(sleep)
        }
    }
}



