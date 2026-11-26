package com.taskwork.phone.ocr

import android.graphics.Bitmap
import com.taskwork.phone.model.ScreenRect

/**
 * On-device OCR seam.
 *
 * Implementations must never throw and must never upload anything: a failure is reported as an
 * [OcrObservation] with [OcrObservation.error] set, and the agent silently falls back to the
 * accessibility tree.
 */
interface OcrRecognizer {
    suspend fun recognize(
        bitmap: Bitmap,
        displayBounds: ScreenRect,
        treeTexts: List<String> = emptyList(),
        timeoutMs: Long = OcrLimits.TIMEOUT_MS
    ): OcrObservation
}
