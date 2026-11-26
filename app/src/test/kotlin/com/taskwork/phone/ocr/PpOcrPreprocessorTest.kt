package com.taskwork.phone.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class PpOcrPreprocessorTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun detInputSizeRoundsUpToMultipleOf32AndCapsLongEdge() {
        val size = PpOcrPreprocessor.detInputSize(1600, 720)
        assertEquals(960, size.width)
        assertEquals(448, size.height)
        assertEquals(0, size.width % 32)
        assertEquals(0, size.height % 32)
    }

    @Test
    fun detInputSizeNeverUpscalesSmallImages() {
        val size = PpOcrPreprocessor.detInputSize(200, 100)
        assertEquals(224, size.width)
        assertEquals(128, size.height)
    }

    @Test
    fun textLineSizeKeepsAspectRatio() {
        val size = PpOcrPreprocessor.textLineSize(100, 40, targetHeight = 48)
        assertEquals(120, size.width)
        assertEquals(48, size.height)
    }

    @Test
    fun textLineSizeClampsExtremeAspectRatios() {
        assertEquals(960, PpOcrPreprocessor.textLineSize(10_000, 40, maxWidth = 960).width)
        assertEquals(16, PpOcrPreprocessor.textLineSize(2, 400, minWidth = 16).width)
    }

    @Test
    fun detectorTensorUsesImageNetNormalisation() {
        // One white pixel, 1x1 destination.
        val white = IntArray(1) { argb(255, 255, 255, 255) }
        val tensor = PpOcrPreprocessor.toDetTensor(white, 1, 1, 1, 1)
        assertEquals(3, tensor.size)
        val expected = (1f - 0.485f) / 0.229f
        assertEquals(expected, tensor[0], 0.0005f)
        val expectedGreen = (1f - 0.456f) / 0.224f
        assertEquals(expectedGreen, tensor[1], 0.0005f)
    }

    @Test
    fun recogniserTensorNormalisesToMinusOneOne() {
        val white = IntArray(1) { argb(255, 255, 255, 255) }
        val black = IntArray(1) { argb(255, 0, 0, 0) }
        assertEquals(1f, PpOcrPreprocessor.toRecTensor(white, 1, 1, 1, 1)[0], 0.0001f)
        assertEquals(-1f, PpOcrPreprocessor.toRecTensor(black, 1, 1, 1, 1)[0], 0.0001f)
    }

    @Test
    fun resizeIdentityKeepsPixels() {
        val pixels = IntArray(4) { argb(255, it * 40, 10, 20) }
        val out = PpOcrPreprocessor.resize(pixels, 2, 2, 2, 2)
        assertEquals(pixels.toList(), out.toList())
    }

    @Test
    fun resizeDownscalesByAveraging() {
        // 2x2 checkerboard of black and white -> one grey average pixel.
        val pixels = intArrayOf(
            argb(255, 0, 0, 0), argb(255, 255, 255, 255),
            argb(255, 255, 255, 255), argb(255, 0, 0, 0)
        )
        val out = PpOcrPreprocessor.resize(pixels, 2, 2, 1, 1)
        val r = (out[0] shr 16) and 0xFF
        assertEquals(127.5, r.toDouble(), 2.0)
    }

    @Test
    fun padBatchFillsMissingWidthWithMinusOne() {
        val height = 1
        val line0 = floatArrayOf(10f, 11f, 20f, 21f, 30f, 31f)
        val line1 = floatArrayOf(40f, 41f, 42f, 50f, 51f, 52f, 60f, 61f, 62f)
        val out = PpOcrPreprocessor.padBatch(listOf(line0, line1), height, listOf(2, 3), 4)
        assertEquals(24, out.size)
        assertEquals(10f, out[0], 0f)
        assertEquals(11f, out[1], 0f)
        assertEquals(-1f, out[2], 0f)
        assertEquals(-1f, out[3], 0f)
        assertEquals(40f, out[12], 0f)
        assertEquals(42f, out[14], 0f)
        assertEquals(-1f, out[15], 0f)
    }
}
