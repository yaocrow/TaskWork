package com.taskwork.core.security

/**
 * Progressive delay after repeated wrong app-lock PINs.
 *
 * Five free attempts are followed by a 30-second lockout; every later failure doubles the
 * delay (1, 2, 4, 8, 16 minutes) and is capped at 30 minutes. The attempt count is persisted
 * outside the UI so restarting the process does not reset the throttle.
 */
object AppLockAttemptPolicy {
    const val MAX_FREE_ATTEMPTS = 5
    const val BASE_LOCKOUT_MILLIS = 30_000L
    const val MAX_LOCKOUT_MILLIS = 30 * 60 * 1_000L
    private const val MAX_ESCALATION_STEPS = 6

    /** Zero below the free-attempt threshold, then 30s, 1m, 2m ... up to 30 minutes. */
    fun lockoutDurationMillis(failedAttempts: Int): Long {
        if (failedAttempts < MAX_FREE_ATTEMPTS) return 0L
        val step = (failedAttempts - MAX_FREE_ATTEMPTS).coerceIn(0, MAX_ESCALATION_STEPS)
        return (BASE_LOCKOUT_MILLIS shl step).coerceAtMost(MAX_LOCKOUT_MILLIS)
    }

    /** Whole seconds left, rounded up so the UI never shows "0 秒" while still locked. */
    fun remainingSeconds(lockoutUntil: Long, now: Long): Int {
        if (lockoutUntil <= now) return 0
        val seconds = (lockoutUntil - now + 999L) / 1_000L
        return seconds.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun formatRemaining(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        return when {
            safe < 60 -> "$safe 秒"
            safe % 60 == 0 -> "${safe / 60} 分钟"
            else -> "${safe / 60} 分 ${safe % 60} 秒"
        }
    }

    fun retryMessage(seconds: Int): String =
        "尝试次数过多，请在 ${formatRemaining(seconds)}后重试"
}
