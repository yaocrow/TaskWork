package com.taskwork.phone.vision

import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.ocr.OcrObservation

/**
 * One fused observation: the accessibility tree plus an optional masked screenshot.
 *
 * Keeping both channels in one object prevents the classic bug where the image and the
 * element ids come from two different moments in time. The optional [ocr] block was produced
 * from the *same* masked frame, so it can never contain a credential that the screenshot
 * blackout hid.
 */
data class ScreenObservation(
    val observationId: Long,
    val snapshot: ScreenSnapshot,
    val capture: ScreenCapture?,
    val capturedAtUptime: Long,
    /** Local OCR of the same frame; null when OCR was not requested or not needed. */
    val ocr: OcrObservation? = null
) {
    /** True when a usable (already masked) screenshot exists alongside the tree. */
    val hasVision: Boolean get() = capture?.ok == true

    /** True when the platform refused the capture because the window is protected. */
    val secureWindow: Boolean get() = capture?.secure == true

    /** Short human-readable summary; never contains node text or key material. */
    fun summary(): String {
        val win = snapshot.windows.size
        val elems = snapshot.elements.size
        val shot = capture?.let {
            val source = if (it.fromStream) "实时帧" else "截图"
            if (it.secure) "截图被系统拒绝（安全窗口）"
            else if (it.ok) "$source ${it.widthPx}×${it.heightPx}，遮挡 ${it.maskedRegions} 处，${it.elapsedMs}ms"
            else it.error ?: "$source 失败"
        } ?: "无截图"
        val ocrText = ocr?.let { "；${it.summary()}" } ?: ""
        return "窗口 $win 个，元素 $elems 个；$shot$ocrText"
    }
}
