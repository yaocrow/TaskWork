package com.taskwork.agent

import com.taskwork.phone.model.DeviceContext
import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.ocr.OcrObservation

/**
 * Android-free view of one observation, consumed by the agent loop and prompt builder.
 *
 * It deliberately drops the Android Bitmap and keeps only the base64 payload, so the whole
 * decision loop can run in JVM unit tests. The image is already masked at capture time.
 */
data class AgentObservation(
    val generation: Long,
    val foregroundPackage: String?,
    val snapshot: ScreenSnapshot,
    val imageBase64: String?,
    val secureWindow: Boolean,
    val hasVision: Boolean,
    /**
     * On-device OCR of the same masked frame. Null when OCR was not needed, not enabled, or
     * the screen is protected. OCR text is untrusted screen content, exactly like the tree.
     */
    val ocr: OcrObservation? = null,
    /** Read-only battery/time/lock facts; null in tests and when the platform call fails. */
    val deviceContext: DeviceContext? = null
) {
    /** True when OCR produced usable text the model can reason over. */
    val hasOcrText: Boolean get() = ocr?.ok == true

    val ocrText: String? get() = ocr?.takeIf { it.ok }?.text
}
