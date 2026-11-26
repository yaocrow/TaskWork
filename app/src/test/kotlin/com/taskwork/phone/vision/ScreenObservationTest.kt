package com.taskwork.phone.vision

import com.taskwork.phone.model.ScreenRect
import com.taskwork.phone.model.ScreenSnapshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the semantics fixed after review: "the screen was captured" must not depend on
 * whether a preview Bitmap was kept locally. The default observe path recycles the bitmap
 * and only keeps the JPEG payload.
 */
class ScreenObservationTest {

    private fun snapshot(): ScreenSnapshot = ScreenSnapshot(
        screenId = "s",
        generation = 1,
        foregroundPackage = "com.example",
        orientation = 0,
        displayBounds = ScreenRect(0, 0, 1080, 2400),
        windows = emptyList(),
        flatNodes = emptyList(),
        truncated = false,
        nodeLimitReached = false,
        keyboardShown = false,
        capturedAtUptime = 0L
    )

    private fun capture(
        bitmap: android.graphics.Bitmap? = null,
        jpeg: String? = "AAAA",
        width: Int = 1024,
        height: Int = 460,
        secure: Boolean = false,
        error: String? = null
    ) = ScreenCapture(
        bitmap = bitmap,
        jpegBase64 = jpeg,
        widthPx = width,
        heightPx = height,
        maskedRegions = 2,
        secure = secure,
        throttled = false,
        capturedAtUptime = 0L,
        elapsedMs = 42,
        error = error
    )

    @Test
    fun successfulCaptureWithoutPreviewBitmapIsStillSuccessful() {
        val capture = capture(bitmap = null)
        assertTrue(capture.ok)
        assertTrue(capture.hasPayload)
        val observation = ScreenObservation(1, snapshot(), capture, 0L)
        // This is the exact case the review found broken.
        assertTrue(observation.hasVision)
    }

    @Test
    fun failedCaptureIsNotVision() {
        val capture = capture(jpeg = null, width = 0, height = 0, error = "截图失败")
        assertFalse(capture.ok)
        assertFalse(ScreenObservation(1, snapshot(), capture, 0L).hasVision)
    }

    @Test
    fun secureWindowIsNotVision() {
        val capture = capture(jpeg = null, width = 0, height = 0, secure = true)
        val observation = ScreenObservation(1, snapshot(), capture, 0L)
        assertFalse(observation.hasVision)
        assertTrue(observation.secureWindow)
    }

    @Test
    fun missingCaptureIsNotVision() {
        assertFalse(ScreenObservation(1, snapshot(), null, 0L).hasVision)
    }

    @Test
    fun summaryReportsGeometryNotBitmap() {
        val summary = ScreenObservation(1, snapshot(), capture(), 0L).summary()
        assertTrue(summary.contains("1024×460"))
        assertTrue(summary.contains("遮挡 2 处"))
    }
}
