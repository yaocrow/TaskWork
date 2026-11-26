package com.taskwork.phone.vision

/**
 * Pure sizing math for screenshot downscaling, kept Android-free so it can be unit tested.
 *
 * Vision models do not benefit from a 1440×3200 screenshot: it costs bandwidth and tokens
 * while the UI text is already delivered by the accessibility tree. We therefore cap the
 * long edge.
 */
object ImageScaling {

    /** Default long-edge cap. 1024 keeps small text legible while cutting payload sharply. */
    const val DEFAULT_MAX_EDGE = 1024

    /**
     * Long-edge cap for screens whose text already comes from the accessibility tree.
     *
     * A 1080×1920 screen becomes 468×832 instead of 576×1024. The model still sees layout,
     * icons and controls, while every label it needs is in the textual element list. The
     * full 1024 edge is kept for image-heavy screens and when OCR is the only text source.
     */
    const val TEXT_RICH_MAX_EDGE = 832

    fun textRichEdge(maxEdge: Int): Int {
        val safe = if (maxEdge <= 0) DEFAULT_MAX_EDGE else maxEdge
        return minOf(safe, TEXT_RICH_MAX_EDGE)
    }

    data class Size(val width: Int, val height: Int)

    /**
     * Computes the target size preserving aspect ratio. Never upscales: if the source is
     * already within [maxEdge], the original size is returned unchanged.
     */
    fun targetSize(srcWidth: Int, srcHeight: Int, maxEdge: Int = DEFAULT_MAX_EDGE): Size {
        if (srcWidth <= 0 || srcHeight <= 0) return Size(0, 0)
        val safeMax = if (maxEdge <= 0) DEFAULT_MAX_EDGE else maxEdge
        val longEdge = maxOf(srcWidth, srcHeight)
        if (longEdge <= safeMax) return Size(srcWidth, srcHeight)

        val ratio = safeMax.toDouble() / longEdge.toDouble()
        val w = (srcWidth * ratio).toInt().coerceAtLeast(1)
        val h = (srcHeight * ratio).toInt().coerceAtLeast(1)
        return Size(w, h)
    }

    /** JPEG quality used for the model payload. 80 balances legibility and size. */
    const val JPEG_QUALITY = 80
}
