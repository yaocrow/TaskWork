package com.taskwork.ai.provider

/**
 * A classic three-state circuit breaker, applied to the primary provider.
 *
 * It stops us hammering a provider that is down: once the breaker is open, requests skip
 * straight to the fallback for a cooldown period, then one probe is allowed through.
 *
 * The clock is injected so timing behaviour is deterministic in unit tests.
 */
class CircuitBreaker(
    private val failureThreshold: Int = DEFAULT_FAILURE_THRESHOLD,
    private val openDurationMs: Long = DEFAULT_OPEN_DURATION_MS,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    enum class State { CLOSED, OPEN, HALF_OPEN }

    private var state: State = State.CLOSED
    private var failures: Int = 0
    private var openedAt: Long = 0L

    fun currentState(): State = state

    /**
     * @return true if a request may go to the primary. An OPEN breaker that has outlived its
     *   cooldown transitions to HALF_OPEN and lets one probe through.
     */
    fun allowRequest(): Boolean = when (state) {
        State.CLOSED, State.HALF_OPEN -> true
        State.OPEN -> {
            if (now() - openedAt >= openDurationMs) {
                state = State.HALF_OPEN
                true
            } else {
                false
            }
        }
    }

    fun recordSuccess() {
        state = State.CLOSED
        failures = 0
    }

    fun recordFailure() {
        when (state) {
            State.HALF_OPEN -> tripOpen()
            State.CLOSED -> {
                failures++
                if (failures >= failureThreshold) tripOpen()
            }
            State.OPEN -> Unit
        }
    }

    private fun tripOpen() {
        state = State.OPEN
        openedAt = now()
    }

    companion object {
        const val DEFAULT_FAILURE_THRESHOLD = 5
        const val DEFAULT_OPEN_DURATION_MS = 30_000L
    }
}
