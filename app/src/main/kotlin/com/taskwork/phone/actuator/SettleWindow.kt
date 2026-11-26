package com.taskwork.phone.actuator

/**
 * Polls a condition until it becomes true or the bounded settle window expires.
 *
 * Focus/paste readiness is usually observable within a few milliseconds after the action, while
 * the old fixed sleeps always spent the full 250/350 ms. This keeps the same upper bound but
 * continues as soon as the UI reports the expected state.
 *
 * The clock and pause function are injectable so the JVM unit tests can prove early exit and
 * timeout fallback without sleeping in real time.
 */
internal class SettleWindow(
    private val timeoutMs: Long,
    private val pollIntervalMs: Long,
    private val clock: () -> Long,
    private val pause: suspend (Long) -> Unit
) {
    init {
        require(timeoutMs >= 0) { "timeoutMs must be non-negative" }
        require(pollIntervalMs > 0) { "pollIntervalMs must be positive" }
    }

    suspend fun await(condition: () -> Boolean): Boolean {
        val startedAt = clock()
        if (condition()) return true
        val deadline = startedAt + timeoutMs
        while (true) {
            val remaining = deadline - clock()
            if (remaining <= 0) return false
            pause(minOf(pollIntervalMs, remaining))
            if (condition()) return true
            if (clock() >= deadline) return false
        }
    }
}