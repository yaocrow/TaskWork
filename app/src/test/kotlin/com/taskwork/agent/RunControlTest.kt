package com.taskwork.agent

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RunControlTest {

    @Test
    fun pauseBlocksBeforeTheNextStepAndResumeContinues() = runTest {
        val control = RunControl()
        var entered = 0
        control.requestPause()
        launch {
            control.beforeStep()
            entered++
        }
        runCurrent()
        assertEquals(0, entered)
        assertEquals(RunControlMode.PAUSED, control.mode.value)

        control.requestResume()
        advanceUntilIdle()
        assertEquals(1, entered)
        assertEquals(RunControlMode.RUNNING, control.mode.value)
    }

    @Test
    fun singleStepRunsExactlyOneRoundThenPauses() = runTest {
        val control = RunControl()
        var entered = 0
        control.requestPause()
        launch {
            repeat(3) {
                control.beforeStep()
                entered++
                control.afterStep()
            }
        }
        runCurrent()
        assertEquals(0, entered)

        control.requestSingleStep()
        advanceUntilIdle()
        assertEquals(1, entered)
        assertEquals(RunControlMode.PAUSED, control.mode.value)

        control.requestResume()
        advanceUntilIdle()
        assertEquals(3, entered)
    }

    @Test
    fun resetReleasesAPausedWaiter() = runTest {
        val control = RunControl()
        var entered = false
        control.requestPause()
        launch {
            control.beforeStep()
            entered = true
        }
        runCurrent()
        assertFalse(entered)

        control.reset()
        advanceUntilIdle()
        assertTrue(entered)
        assertEquals(RunControlMode.RUNNING, control.mode.value)
    }

    @Test
    fun deadlineDoesNotCountPausedTime() = runTest {
        val control = RunControl()
        control.requestPause()
        var finished = false
        launch {
            withPausableDeadline<Unit>(200, control) {
                control.beforeStep()
                delay(150)
                finished = true
            }
        }
        advanceTimeBy(10_000)
        runCurrent()
        assertFalse("paused time must not consume the run budget", finished)

        control.requestResume()
        advanceUntilIdle()
        assertTrue(finished)
    }

    @Test
    fun deadlineStillFiresDuringActiveWork() = runTest {
        val control = RunControl()
        var timedOut = false
        launch {
            try {
                withPausableDeadline<Unit>(200, control) {
                    delay(30_000)
                }
            } catch (e: RunDeadlineExceeded) {
                timedOut = true
            }
        }
        advanceUntilIdle()
        assertTrue(timedOut)
    }
}
