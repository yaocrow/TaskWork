package com.taskwork.agent

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfForegroundPauseGuardTest {

    @Test
    fun pausesOnTaskWorkAndResumesWhenTargetReturns() = runBlocking {
        var packageName = "com.baidu.BaiduMap"
        val control = RunControl()
        val guard = SelfForegroundPauseGuard(
            selfPackageName = "com.taskwork",
            foregroundPackage = { packageName },
            control = control,
            pollIntervalMs = 20L,
            resumeGraceMs = 0L
        )
        val job = launch { guard.run() }
        try {
            delay(100L)
            assertFalse(control.isPaused)

            packageName = "com.taskwork"
            delay(100L)
            assertTrue(control.isPaused)
            assertTrue(guard.isAutoPaused)

            packageName = "com.baidu.BaiduMap"
            delay(100L)
            assertFalse(control.isPaused)
            assertFalse(guard.isAutoPaused)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun manualResumeDoesNotGetImmediatelyAutoPausedAgain() = runBlocking {
        var packageName = "com.baidu.BaiduMap"
        val control = RunControl()
        val guard = SelfForegroundPauseGuard(
            selfPackageName = "com.taskwork",
            foregroundPackage = { packageName },
            control = control,
            pollIntervalMs = 20L,
            resumeGraceMs = 0L
        )
        val job = launch { guard.run() }
        try {
            delay(100L)
            packageName = "com.taskwork"
            delay(100L)
            assertTrue(control.isPaused)
            assertTrue(guard.isAutoPaused)

            control.requestResume()
            guard.releaseAutoPause()
            // Still on TaskWork for a moment while the activity moves to the background.
            delay(100L)
            assertFalse(control.isPaused)
            assertFalse(guard.isAutoPaused)

            packageName = "com.baidu.BaiduMap"
            delay(100L)
            assertFalse(control.isPaused)

            // Once the target has been observed again, leaving it for TaskWork pauses.
            packageName = "com.taskwork"
            delay(100L)
            assertTrue(control.isPaused)
            assertTrue(guard.isAutoPaused)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun doesNotPauseOnTheInitialTaskWorkScreen() = runBlocking {
        var packageName = "com.taskwork"
        val control = RunControl()
        val guard = SelfForegroundPauseGuard(
            selfPackageName = "com.taskwork",
            foregroundPackage = { packageName },
            control = control,
            pollIntervalMs = 20L,
            resumeGraceMs = 0L
        )
        val job = launch { guard.run() }
        try {
            delay(100L)
            assertFalse(control.isPaused)

            packageName = "com.baidu.BaiduMap"
            delay(100L)
            packageName = "com.taskwork"
            delay(100L)
            assertTrue(control.isPaused)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun manualPauseIsNotAutomaticallyResumed() = runBlocking {
        var packageName = "com.baidu.BaiduMap"
        val control = RunControl()
        val guard = SelfForegroundPauseGuard(
            selfPackageName = "com.taskwork",
            foregroundPackage = { packageName },
            control = control,
            pollIntervalMs = 20L,
            resumeGraceMs = 0L
        )
        val job = launch { guard.run() }
        try {
            delay(100L)
            control.requestPause()
            packageName = "com.taskwork"
            delay(100L)
            assertTrue(control.isPaused)
            assertFalse(guard.isAutoPaused)

            packageName = "com.baidu.BaiduMap"
            delay(100L)
            assertTrue(control.isPaused)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun waitsForTargetToSettleBeforeResuming() = runBlocking {
        var packageName = "com.baidu.BaiduMap"
        val control = RunControl()
        val guard = SelfForegroundPauseGuard(
            selfPackageName = "com.taskwork",
            foregroundPackage = { packageName },
            control = control,
            pollIntervalMs = 20L,
            resumeGraceMs = 200L
        )
        val job = launch { guard.run() }
        try {
            delay(100L)
            packageName = "com.taskwork"
            delay(100L)
            assertTrue(control.isPaused)

            packageName = "com.baidu.BaiduMap"
            delay(100L)
            assertTrue(control.isPaused)
            assertTrue(guard.isAutoPaused)

            delay(150L)
            assertFalse(control.isPaused)
            assertFalse(guard.isAutoPaused)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun doesNotResumeIntoADifferentApp() = runBlocking {
        var packageName = "com.baidu.BaiduMap"
        val control = RunControl()
        val guard = SelfForegroundPauseGuard(
            selfPackageName = "com.taskwork",
            foregroundPackage = { packageName },
            control = control,
            pollIntervalMs = 20L,
            resumeGraceMs = 0L
        )
        val job = launch { guard.run() }
        try {
            delay(100L)
            packageName = "com.taskwork"
            delay(100L)
            assertTrue(control.isPaused)

            packageName = "com.sohu.inputmethod.sogou.chuizi"
            delay(100L)
            assertTrue(control.isPaused)
            assertTrue(guard.isAutoPaused)
        } finally {
            job.cancel()
        }
    }
}
