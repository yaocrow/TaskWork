package com.taskwork.phone.vision

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageScalingTest {

    @Test
    fun keepsOriginalSizeWhenWithinLimit() {
        val size = ImageScaling.targetSize(1000, 800, maxEdge = 1024)
        assertEquals(1000, size.width)
        assertEquals(800, size.height)
    }

    @Test
    fun shrinksLandscapeProportionally() {
        // 2400x1080 phone screenshot, long edge capped at 1024
        val size = ImageScaling.targetSize(2400, 1080, maxEdge = 1024)
        assertEquals(1024, size.width)
        assertEquals(460, size.height)
    }

    @Test
    fun shrinksPortraitProportionally() {
        val size = ImageScaling.targetSize(1080, 2400, maxEdge = 1024)
        assertEquals(460, size.width)
        assertEquals(1024, size.height)
    }

    @Test
    fun neverProducesZeroDimension() {
        val size = ImageScaling.targetSize(10000, 3, maxEdge = 1024)
        assertEquals(1024, size.width)
        assertEquals(1, size.height) // 3 * 0.1024 = 0.3 -> clamped to 1
    }

    @Test
    fun textRichScreensUseTheSmallerEdge() {
        assertEquals(832, ImageScaling.textRichEdge(1024))
        assertEquals(832, ImageScaling.textRichEdge(0))
        assertEquals(800, ImageScaling.textRichEdge(800))
    }

    @Test
    fun handlesInvalidInput() {
        val size = ImageScaling.targetSize(0, 100)
        assertEquals(0, size.width)
        assertEquals(0, size.height)
    }
}
