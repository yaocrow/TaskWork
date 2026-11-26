package com.taskwork.agent

import com.taskwork.phone.AccessibilityController
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerEnvironmentTest {

    @Test
    fun busyBeginDoesNotReleaseTheOtherSession() = runBlocking {
        val controller = AccessibilityController()
        assertTrue(controller.beginRun("self-test"))

        val environment = ControllerEnvironment(
            controller = controller,
            uploadPolicy = VisionUploadPolicy { false },
            limitSource = TaskLimitSource { TaskLimits(maxSteps = 10, maxApiRequests = 10) }
        )

        var busy = false
        try {
            environment.beginTask("agent")
        } catch (e: AgentRunBusyException) {
            busy = true
        }
        assertTrue(busy)

        // The finally block in PhoneAgent calls finishTask even after a failed beginTask.
        // That must not tear down the self-test's session.
        environment.finishTask()
        assertTrue(controller.isRunActive)

        controller.endRun()
        assertFalse(controller.isRunActive)
    }

    @Test
    fun cancellationWhileReadingLimitsReleasesTheSession() = runBlocking {
        val controller = AccessibilityController()
        val environment = ControllerEnvironment(
            controller = controller,
            uploadPolicy = VisionUploadPolicy { false },
            limitSource = TaskLimitSource { throw CancellationException("stopped") }
        )

        var cancelled = false
        try {
            environment.beginTask("agent")
        } catch (e: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertFalse(controller.isRunActive)
    }

    @Test
    fun successfulBeginIsReleasedExactlyOnce() = runBlocking {
        val controller = AccessibilityController()
        val environment = ControllerEnvironment(
            controller = controller,
            uploadPolicy = VisionUploadPolicy { false },
            limitSource = TaskLimitSource { TaskLimits(maxSteps = 10, maxApiRequests = 10) }
        )

        environment.beginTask("agent")
        assertTrue(controller.isRunActive)
        environment.finishTask()
        assertFalse(controller.isRunActive)

        // Calling finish twice must be harmless and must not affect a later owner.
        environment.finishTask()
        assertTrue(controller.beginRun("next owner"))
        controller.endRun()
    }
}
