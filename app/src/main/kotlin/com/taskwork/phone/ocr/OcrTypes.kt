package com.taskwork.phone.ocr

import com.taskwork.phone.model.ScreenRect

/**
 * One recognised text line.
 *
 * [bounds] is already in *screen* coordinates (the same space the accessibility tree and the
 * tap actions use), not in screenshot pixels, so the model can tap a label that only exists
 * as pixels.
 */
data class OcrLine(
    val text: String,
    val confidence: Float,
    val bounds: ScreenRect,
    /** True when the line came from a rotated or otherwise uncertain detection. */
    val uncertain: Boolean = false
)

/**
 * Result of one on-device OCR pass.
 *
 * Deliberately Android-free: the agent loop, the prompt builder and the unit tests all see
 * exactly the same structure, and nothing here can carry a Bitmap or an upload payload.
 */
data class OcrObservation(
    val lines: List<OcrLine> = emptyList(),
    val elapsedMs: Long = 0L,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val source: String = SOURCE_LOCAL,
    /** Non-null when OCR could not run; callers must silently fall back to the UI tree. */
    val error: String? = null,
    /** True when the line budget was hit and lower-confidence lines were dropped. */
    val truncated: Boolean = false
) {
    val ok: Boolean get() = error == null && lines.isNotEmpty()

    val text: String get() = lines.joinToString("\n") { it.text }

    val charCount: Int get() = text.length

    fun summary(): String = when {
        error != null -> "本地 OCR 不可用：$error"
        lines.isEmpty() -> "本地 OCR 未识别到文字（${elapsedMs}ms）"
        else -> "本地 OCR ${lines.size} 行 / ${charCount} 字（${elapsedMs}ms）"
    }

    companion object {
        const val SOURCE_LOCAL = "本地 OCR（PP-OCRv5）"
    }
}

/** Hard limits for one pass; keep the prompt small and the latency predictable. */
object OcrLimits {
    /** Long edge of the bitmap handed to the detector. 960 is the PP-OCR default. */
    const val DETECT_MAX_EDGE = 960

    /** Working resolution cap of the OCR bitmap (the detector downscales internally). */
    const val WORKING_MAX_EDGE = 1600

    const val MAX_LINES = 120
    const val MAX_TEXT_CHARS = 8_000
    const val TIMEOUT_MS = 4_500L
}
