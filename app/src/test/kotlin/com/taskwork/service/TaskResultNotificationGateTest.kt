package com.taskwork.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskResultNotificationGateTest {

    @Test
    fun fastCompletionBeforeFirstRunningFramePosts() {
        assertTrue(TaskResultNotificationGate.shouldPost(endedRunId = 41L, lastNotifiedRunId = null))
    }

    @Test
    fun sameRunIsNotPostedTwice() {
        assertFalse(TaskResultNotificationGate.shouldPost(endedRunId = 41L, lastNotifiedRunId = 41L))
    }

    @Test
    fun aNewRunPostsAgain() {
        assertTrue(TaskResultNotificationGate.shouldPost(endedRunId = 42L, lastNotifiedRunId = 41L))
    }

    @Test
    fun invalidRunIdIsIgnored() {
        assertFalse(TaskResultNotificationGate.shouldPost(endedRunId = 0L, lastNotifiedRunId = null))
    }
}