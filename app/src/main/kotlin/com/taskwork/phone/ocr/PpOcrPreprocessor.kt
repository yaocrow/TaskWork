package com.taskwork.phone.ocr

data class PixelSize(val width: Int, val height: Int) {
    val area: Int get() = width * height
}

/**
 * Pre-processing for PP-OCR, written against plain ARGB int arrays so it can be unit tested
 * without Android and reused from the camera/screenshot path.
 *
 * Two different normalisations are required:
 *  - detector: ImageNet mean/std, NCHW;
 *  - recogniser: (x/255 - 0.5) / 0.5, NCHW (i.e. [-1, 1]).
 *
 * Mixing them up still "works" (no crash) but drops accuracy, so both are covered by tests.
 */
object PpOcrPreprocessor {

    private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    /** Detection input: longest side capped at [maxEdge], both sides rounded to [multiple]. */
    fun detInputSize(
        srcWidth: Int,
        srcHeight: Int,
        maxEdge: Int = OcrLimits.DETECT_MAX_EDGE,
        multiple: Int = 32
    ): PixelSize {
        require(srcWidth > 0 && srcHeight > 0)
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(srcWidth, srcHeight))
        var w = (srcWidth * scale).toInt().coerceAtLeast(multiple)
        var h = (srcHeight * scale).toInt().coerceAtLeast(multiple)
        w = ((w + multiple - 1) / multiple) * multiple
        h = ((h + multiple - 1) / multiple) * multiple
        return PixelSize(w, h)
    }

    /** Text-line input: height fixed to [targetHeight], width keeps aspect ratio. */
    fun textLineSize(
        srcWidth: Int,
        srcHeight: Int,
        targetHeight: Int = 48,
        minWidth: Int = 16,
        maxWidth: Int = 960
    ): PixelSize {
        require(srcWidth > 0 && srcHeight > 0)
        val width = (srcWidth.toLong() * targetHeight / srcHeight).toInt()
        return PixelSize(width.coerceIn(minWidth, maxWidth), targetHeight)
    }

    /**
     * Resizes ARGB pixels to the requested size. Uses area-averaging when shrinking (keepsthin
     * strokes instead of dropping every other pixel) and bilinear when enlarging (keeps glyph
     * edges smooth, which matters for the recogniser).
     */
    fun resize(pixels: IntArray, srcWidth: Int, srcHeight: Int, dstWidth: Int, dstHeight: Int): IntArray {
        require(pixels.size >= srcWidth * srcHeight)
        if (srcWidth == dstWidth && srcHeight == dstHeight) return pixels.copyOf(srcWidth * srcHeight)
        val out = IntArray(dstWidth * dstHeight)
        val shrinkX = srcWidth > dstWidth
        val shrinkY = srcHeight > dstHeight
        for (y in 0 until dstHeight) {
            val sy0 = y.toLong() * srcHeight
            val sy1 = (y + 1).toLong() * srcHeight
            val yStart = (sy0 / dstHeight).toInt().coerceIn(0, srcHeight - 1)
            val yEnd = ((sy1 + dstHeight - 1) / dstHeight).toInt().coerceIn(yStart + 1, srcHeight)
            for (x in 0 until dstWidth) {
                val sx0 = x.toLong() * srcWidth
                val sx1 = (x + 1).toLong() * srcWidth
                val xStart = (sx0 / dstWidth).toInt().coerceIn(0, srcWidth - 1)
                val xEnd = ((sx1 + dstWidth - 1) / dstWidth).toInt().coerceIn(xStart + 1, srcWidth)
                out[y * dstWidth + x] = if (shrinkX || shrinkY) {
                    averageBox(pixels, srcWidth, xStart, yStart, xEnd, yEnd)
                } else {
                    bilinear(pixels, srcWidth, srcHeight, sx0, sy0, dstWidth, dstHeight)
                }
            }
        }
        return out
    }

    private fun averageBox(pixels: IntArray, stride: Int, x0: Int, y0: Int, x1: Int, y1: Int): Int {
        var a = 0L
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0
        for (y in y0 until y1) {
            val row = y * stride
            for (x in x0 until x1) {
                val p = pixels[row + x]
                a += (p ushr 24) and 0xFF
                r += (p shr 16) and 0xFF
                g += (p shr 8) and 0xFF
                b += p and 0xFF
                n++
            }
        }
        if (n == 0) return 0xFF000000.toInt()
        return (((a / n).toInt() and 0xFF) shl 24) or
            (((r / n).toInt() and 0xFF) shl 16) or
            (((g / n).toInt() and 0xFF) shl 8) or
            ((b / n).toInt() and 0xFF)
    }

    private fun bilinear(
        pixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        sxScaled: Long,
        syScaled: Long,
        dstWidth: Int,
        dstHeight: Int
    ): Int {
        val fx = (sxScaled.toDouble() / dstWidth - 0.5).coerceIn(0.0, (srcWidth - 1).toDouble())
        val fy = (syScaled.toDouble() / dstHeight - 0.5).coerceIn(0.0, (srcHeight - 1).toDouble())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = minOf(x0 + 1, srcWidth - 1)
        val y1 = minOf(y0 + 1, srcHeight - 1)
        val tx = (fx - x0).toFloat()
        val ty = (fy - y0).toFloat()
        val p00 = pixels[y0 * srcWidth + x0]
        val p10 = pixels[y0 * srcWidth + x1]
        val p01 = pixels[y1 * srcWidth + x0]
        val p11 = pixels[y1 * srcWidth + x1]
        var out = 0xFF000000.toInt()
        for (shift in intArrayOf(16, 8, 0)) {
            val c00 = ((p00 shr shift) and 0xFF).toFloat()
            val c10 = ((p10 shr shift) and 0xFF).toFloat()
            val c01 = ((p01 shr shift) and 0xFF).toFloat()
            val c11 = ((p11 shr shift) and 0xFF).toFloat()
            val top = c00 + (c10 - c00) * tx
            val bottom = c01 + (c11 - c01) * tx
            val value = (top + (bottom - top) * ty).toInt().coerceIn(0, 255)
            out = out or (value shl shift)
        }
        return out
    }

    /** Normalised float pixel (0..255) helper shared by both normalisations. */
    private fun channel(pixel: Int, index: Int): Float = when (index) {
        0 -> ((pixel shr 16) and 0xFF).toFloat()
        1 -> ((pixel shr 8) and 0xFF).toFloat()
        else -> (pixel and 0xFF).toFloat()
    }

    /** NCHW ImageNet-normalised float tensor for the DB detector. */
    fun toDetTensor(
        pixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        dstWidth: Int,
        dstHeight: Int
    ): FloatArray {
        val resized = resize(pixels, srcWidth, srcHeight, dstWidth, dstHeight)
        val plane = dstWidth * dstHeight
        val out = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = resized[i]
            for (c in 0..2) {
                val v = channel(p, c) / 255f
                out[c * plane + i] = (v - MEAN[c]) / STD[c]
            }
        }
        return out
    }

    /** NCHW [-1, 1] float tensor for one cropped text line. */
    fun toRecTensor(
        pixels: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        dstWidth: Int,
        dstHeight: Int
    ): FloatArray {
        val resized = resize(pixels, srcWidth, srcHeight, dstWidth, dstHeight)
        val plane = dstWidth * dstHeight
        val out = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val p = resized[i]
            for (c in 0..2) {
                out[c * plane + i] = channel(p, c) / 127.5f - 1f
            }
        }
        return out
    }

    /**
     * Pads a batch of line tensors into one [batch, 3, height, maxWidth] buffer. Padding uses
     * -1 (black after denormalisation), matching PaddleOCR's zero-pixel padding.
     */
    fun padBatch(
        lines: List<FloatArray>,
        height: Int,
        lineWidths: List<Int>,
        maxWidth: Int
    ): FloatArray {
        require(lines.size == lineWidths.size) { "line/tensor count mismatch" }
        val batch = lines.size
        val out = FloatArray(batch * 3 * height * maxWidth) { -1f }
        for ((b, line) in lines.withIndex()) {
            val width = lineWidths[b]
            if (width <= 0) continue
            for (c in 0..2) {
                val srcBase = c * height * width
                val dstBase = (b * 3 + c) * height * maxWidth
                for (y in 0 until height) {
                    line.copyInto(
                        destination = out,
                        destinationOffset = dstBase + y * maxWidth,
                        startIndex = srcBase + y * width,
                        endIndex = srcBase + y * width + width
                    )
                }
            }
        }
        return out
    }
}

