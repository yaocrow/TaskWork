package com.taskwork.ai.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CircuitBreakerTest {

    private var clock = 0L
    private val breaker = CircuitBreaker(
        failureThreshold = 3,
        openDurationMs = 1000
    ) { clock }

    @Test
    fun startsClosedAndAllowsRequests() {
        assertEquals(CircuitBreaker.State.CLOSED, breaker.currentState())
        assertTrue(breaker.allowRequest())
    }

    @Test
    fun opensAfterThresholdFailures() {
        repeat(3) { breaker.recordFailure() }
        assertEquals(CircuitBreaker.State.OPEN, breaker.currentState())
        assertFalse(breaker.allowRequest())
    }

    @Test
    fun staysClosedBelowThreshold() {
        repeat(2) { breaker.recordFailure() }
        assertTrue(breaker.allowRequest())
        assertEquals(CircuitBreaker.State.CLOSED, breaker.currentState())
    }

    @Test
    fun successResetsFailureCount() {
        breaker.recordFailure()
        breaker.recordFailure()
        breaker.recordSuccess()
        breaker.recordFailure()
        breaker.recordFailure()
        // Only two failures since the reset; must still be closed.
        assertEquals(CircuitBreaker.State.CLOSED, breaker.currentState())
    }

    @Test
    fun openBreakerMovesToHalfOpenAfterCooldown() {
        repeat(3) { breaker.recordFailure() }
        assertFalse(breaker.allowRequest())

        clock = 1001
        assertTrue(breaker.allowRequest())
        assertEquals(CircuitBreaker.State.HALF_OPEN, breaker.currentState())
    }

    @Test
    fun halfOpenProbeSuccessCloses() {
        repeat(3) { breaker.recordFailure() }
        clock = 1001
        breaker.allowRequest() // half-open probe
        breaker.recordSuccess()
        assertEquals(CircuitBreaker.State.CLOSED, breaker.currentState())
    }

    @Test
    fun halfOpenProbeFailureReopens() {
        repeat(3) { breaker.recordFailure() }
        clock = 1001
        breaker.allowRequest()
        breaker.recordFailure()
        assertEquals(CircuitBreaker.State.OPEN, breaker.currentState())
    }
}
