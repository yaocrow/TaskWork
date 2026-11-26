package com.taskwork.phone.actuator

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettleWindowTest {

    @Test
    fun `returns immediately when the condition is already ready`() = runBlocking {
        var clock = 0L
        var probes = 0
        val ready = SettleWindow(
            timeoutMs = 250,
            pollIntervalMs = 30,
            clock = { clock },
            pause = { clock += it }
        ).await {
            probes++
            true
        }

        assertTrue(ready)
        assertEquals(0L, clock)
        assertEquals(1, probes)
    }

    @Test
    fun `returns as soon as focus becomes ready instead of sleeping the full window`() = runBlocking {
        var clock = 0L
        var probes = 0
        val ready = SettleWindow(
            timeoutMs = 250,
            pollIntervalMs = 30,
            clock = { clock },
            pause = { clock += it }
        ).await {
            probes++
            probes >= 3
        }

        assertTrue(ready)
        assertEquals(60L, clock)
        assertEquals(3, probes)
    }

    @Test
    fun `falls back at the upper bound when the condition never becomes ready`() = runBlocking {
        var clock = 0L
        var probes = 0
        val ready = SettleWindow(
            timeoutMs = 250,
            pollIntervalMs = 30,
            clock = { clock },
            pause = { clock += it }
        ).await {
            probes++
            false
        }

        assertFalse(ready)
        assertEquals(250L, clock)
        assertTrue("must keep probing during the window", probes > 1)
    }

    @Test
    fun `uses the remaining window when it is shorter than one poll interval`() = runBlocking {
        var clock = 0L
        var probes = 0
        val ready = SettleWindow(
            timeoutMs = 350,
            pollIntervalMs = 30,
            clock = { clock },
            pause = { clock += it }
        ).await {
            probes++
            clock >= 350
        }

        assertTrue(ready)
        assertEquals(350L, clock)
    }
}
