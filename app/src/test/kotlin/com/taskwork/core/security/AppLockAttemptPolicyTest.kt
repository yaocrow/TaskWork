package com.taskwork.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockAttemptPolicyTest {

    @Test
    fun freeAttemptsHaveNoDelayAndFifthFailureStartsAtThirtySeconds() {
        assertEquals(0L, AppLockAttemptPolicy.lockoutDurationMillis(0))
        assertEquals(0L, AppLockAttemptPolicy.lockoutDurationMillis(4))
        assertEquals(30_000L, AppLockAttemptPolicy.lockoutDurationMillis(5))
    }

    @Test
    fun delayEscalatesAndCapsAtThirtyMinutes() {
        assertEquals(60_000L, AppLockAttemptPolicy.lockoutDurationMillis(6))
        assertEquals(120_000L, AppLockAttemptPolicy.lockoutDurationMillis(7))
        assertEquals(960_000L, AppLockAttemptPolicy.lockoutDurationMillis(10))
        assertEquals(
            AppLockAttemptPolicy.MAX_LOCKOUT_MILLIS,
            AppLockAttemptPolicy.lockoutDurationMillis(11)
        )
        assertEquals(
            AppLockAttemptPolicy.MAX_LOCKOUT_MILLIS,
            AppLockAttemptPolicy.lockoutDurationMillis(99)
        )
    }

    @Test
    fun remainingSecondsRoundsUpAndNeverGoesNegative() {
        val now = 1_000L
        assertEquals(0, AppLockAttemptPolicy.remainingSeconds(0L, now))
        assertEquals(0, AppLockAttemptPolicy.remainingSeconds(now - 1L, now))
        assertEquals(1, AppLockAttemptPolicy.remainingSeconds(now + 1L, now))
        assertEquals(30, AppLockAttemptPolicy.remainingSeconds(now + 30_000L, now))
        assertEquals(30, AppLockAttemptPolicy.remainingSeconds(now + 29_001L, now))
    }

    @Test
    fun formatsSecondsMinutesAndMixedDurations() {
        assertEquals("30 秒", AppLockAttemptPolicy.formatRemaining(30))
        assertEquals("1 分钟", AppLockAttemptPolicy.formatRemaining(60))
        assertEquals("1 分 30 秒", AppLockAttemptPolicy.formatRemaining(90))
        assertEquals("30 分钟", AppLockAttemptPolicy.formatRemaining(1_800))
        assertEquals("0 秒", AppLockAttemptPolicy.formatRemaining(-5))
        assertTrue(AppLockAttemptPolicy.retryMessage(30).contains("30 秒"))
    }
}
