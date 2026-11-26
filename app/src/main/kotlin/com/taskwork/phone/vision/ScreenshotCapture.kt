package com.taskwork.phone.vision

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import android.view.Display
import androidx.core.graphics.scale
import com.taskwork.phone.model.ScreenRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * One screenshot result. [bitmap] is the downscaled, already-masked ARGB image and is owned
 * by the caller (recycle it). [jpegBase64] is the ready-to-send payload.
 *
 * [secure] means the platform refused the capture because the front window is protected;
 * nothing was captured in that case, and the AI must fall back to the UI tree.
 */
data class ScreenCapture(
    val bitmap: Bitmap?,
    val jpegBase64: String?,
    val widthPx: Int,
    val heightPx: Int,
    val maskedRegions: Int,
    val secure: Boolean,
    val throttled: Boolean,
    val capturedAtUptime: Long,
    val elapsedMs: Long,
    val error: String?,
    /** True when this payload came from the P2.1 real-time keyframe path. */
    val fromStream: Boolean = false
) {
    /**
     * True when the screen was actually captured. This is deliberately about geometry, not
     * about [bitmap]: the bitmap is recycled (or never kept) on the default path, so judging
     * success by a nullable preview would report a successful capture as a failure.
     */
    val ok: Boolean get() = widthPx > 0 && heightPx > 0

    /** True when a payload exists to hand to a model. */
    val hasPayload: Boolean get() = jpegBase64 != null
}

/**
 * Native screenshot channel via [AccessibilityService.takeScreenshot] (API 30+).
 *
 * Differences from the reference implementation this stage optimises against:
 *  - system screenshot throttling is handled by a suspending delay, never Thread.sleep;
 *  - the hardware buffer is copied to a software bitmap and released immediately;
 *  - secret input regions are painted out *before* encoding, so no unmasked bytes exist
 *    in memory for the upload path.
 */
class ScreenshotCapture(private val service: AccessibilityService) {

    suspend fun capture(
        /** Cap of the working (and OCR) bitmap. */
        maxEdge: Int = ImageScaling.DEFAULT_MAX_EDGE,
        /** Cap of the JPEG handed to the model; null skips encoding entirely. */
        jpegMaxEdge: Int? = maxEdge,
        jpegQuality: Int = ImageScaling.JPEG_QUALITY,
        maskRegions: List<ScreenRect> = emptyList(),
        displayBounds: ScreenRect? = null,
        /** Keep the masked bitmap for on-device OCR / preview; the caller must recycle it. */
        keepBitmap: Boolean = false,
        isAborted: () -> Boolean = { false }
    ): ScreenCapture {
        val started = SystemClock.uptimeMillis()
        var throttled = false

        repeat(MAX_ATTEMPTS) { attempt ->
            if (isAborted()) {
                return failure("任务已中止，未截图", started, throttled, secure = false)
            }

            // The platform callback can in principle never arrive; bound the wait so a stuck
            // screenshot request cannot block the whole task.
            val raw = withTimeoutOrNull(CALLBACK_TIMEOUT_MS) { takeOnce() }
                ?: Raw(
                    bitmap = null,
                    timestamp = SystemClock.uptimeMillis(),
                    secure = false,
                    tooSoon = false,
                    error = "截图回调超时（系统未响应）"
                )
            when {
                raw.secure -> {
                    return failure(
                        "当前窗口为安全窗口（如密码/支付页），系统拒绝截图；只能依赖 UI 树",
                        started, throttled, secure = true
                    )
                }

                raw.bitmap != null -> {
                    // Scaling, masking and JPEG encoding are CPU work: keep them off the main thread
                    // so the accessibility loop never stalls.
                    val processed = withContext(Dispatchers.Default) {
                        process(raw.bitmap, maxEdge, jpegMaxEdge, jpegQuality, maskRegions, displayBounds, keepBitmap)
                    }
                    return ScreenCapture(
                        bitmap = processed.bitmap,
                        jpegBase64 = processed.base64,
                        widthPx = processed.width,
                        heightPx = processed.height,
                        maskedRegions = maskRegions.size,
                        secure = false,
                        throttled = throttled,
                        capturedAtUptime = raw.timestamp,
                        elapsedMs = SystemClock.uptimeMillis() - started,
                        error = null
                    )
                }

                raw.tooSoon -> {
                    throttled = true
                    if (attempt < MAX_ATTEMPTS - 1) delay(THROTTLE_WAIT_MS)
                    else return failure("系统截图间隔限制，多次重试仍失败", started, throttled, secure = false)
                }

                else -> {
                    if (attempt < MAX_ATTEMPTS - 1) delay(SHORT_RETRY_MS)
                    else return failure(raw.error ?: "截图失败", started, throttled, secure = false)
                }
            }
        }
        return failure("截图失败", started, throttled, secure = false)
    }

    /**
     * Builds a model/OCR observation from a frame already captured by the real-time
     * screen stream. The JPEG is decoded, downscaled and masked exactly like a platform
     * screenshot; callers must not upload [jpeg] directly because the service encodes
     * the unmasked preview for the local viewer.
     */
    suspend fun captureFromJpeg(
        jpeg: ByteArray,
        capturedAtUptime: Long,
        maxEdge: Int = ImageScaling.DEFAULT_MAX_EDGE,
        jpegMaxEdge: Int? = maxEdge,
        jpegQuality: Int = ImageScaling.JPEG_QUALITY,
        maskRegions: List<ScreenRect> = emptyList(),
        displayBounds: ScreenRect? = null,
        keepBitmap: Boolean = false,
        isAborted: () -> Boolean = { false }
    ): ScreenCapture {
        val started = SystemClock.uptimeMillis()
        if (isAborted()) {
            return failure("任务已中止，未使用实时帧", started, throttled = false, secure = false)
        }
        val decoded = withContext(Dispatchers.Default) {
            runCatching {
                android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            }.getOrNull()
        } ?: return failure("实时帧解码失败", started, throttled = false, secure = false)

        val processed = withContext(Dispatchers.Default) {
            process(decoded, maxEdge, jpegMaxEdge, jpegQuality, maskRegions, displayBounds, keepBitmap)
        }
        if (processed.width <= 0 || processed.height <= 0 || processed.base64 == null) {
            return failure("实时帧处理失败", started, throttled = false, secure = false)
        }
        return ScreenCapture(
            bitmap = processed.bitmap,
            jpegBase64 = processed.base64,
            widthPx = processed.width,
            heightPx = processed.height,
            maskedRegions = maskRegions.size,
            secure = false,
            throttled = false,
            capturedAtUptime = capturedAtUptime,
            elapsedMs = SystemClock.uptimeMillis() - started,
            error = null,
            fromStream = true
        )
    }

    private class Raw(
        val bitmap: Bitmap?,
        val timestamp: Long,
        val secure: Boolean,
        val tooSoon: Boolean,
        val error: String?
    )

    private suspend fun takeOnce(): Raw = suspendCancellableCoroutine { cont ->
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                val buffer = result.hardwareBuffer
                val bitmap = try {
                    val wrapped = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                    // Hardware bitmaps cannot be compressed; copy into software memory.
                    wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                } catch (e: Exception) {
                    null
                } finally {
                    runCatching { buffer.close() }
                }
                if (cont.isActive) {
                    cont.resume(
                        Raw(
                            bitmap = bitmap,
                            timestamp = result.timestamp,
                            secure = false,
                            tooSoon = false,
                            error = if (bitmap == null) "截图解码失败" else null
                        )
                    )
                } else {
                    // The waiter already gave up (timeout/cancel). Release what we just decoded.
                    bitmap?.recycle()
                }
            }

            override fun onFailure(errorCode: Int) {
                // ERROR_TAKE_SCREENSHOT_SECURE_WINDOW only exists from API 34, so it is guarded;
                // on older releases a protected window simply reports a generic failure.
                val secure = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW
                val tooSoon = errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT
                if (cont.isActive) {
                    cont.resume(
                        Raw(
                            bitmap = null,
                            timestamp = SystemClock.uptimeMillis(),
                            secure = secure,
                            tooSoon = tooSoon,
                            error = "截图失败（错误码 $errorCode）"
                        )
                    )
                }
            }
        }
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback)
        } catch (e: Exception) {
            if (cont.isActive) {
                cont.resume(
                    Raw(null, SystemClock.uptimeMillis(), false, false,
                        "截图调用异常：${e.message ?: e.javaClass.simpleName}")
                )
            }
        }
    }

    private class Processed(val bitmap: Bitmap?, val base64: String?, val width: Int, val height: Int)

    private fun process(
        source: Bitmap,
        maxEdge: Int,
        jpegMaxEdge: Int?,
        quality: Int,
        maskRegions: List<ScreenRect>,
        displayBounds: ScreenRect?,
        keepBitmap: Boolean
    ): Processed {
        var working: Bitmap = source
        try {
            val target = ImageScaling.targetSize(source.width, source.height, maxEdge)
            if (target.width != source.width || target.height != source.height) {
                working = source.scale(target.width, target.height, filter = true)
                if (working !== source) source.recycle()
            }

            if (maskRegions.isNotEmpty()) {
                // Image space may differ from screen space; derive factors from the display bounds.
                val scaleX = if (displayBounds != null && displayBounds.width > 0)
                    working.width.toFloat() / displayBounds.width else 1f
                val scaleY = if (displayBounds != null && displayBounds.height > 0)
                    working.height.toFloat() / displayBounds.height else 1f
                val canvas = Canvas(working)
                val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
                for (region in maskRegions) {
                    val r = PrivacyMask.toImageRect(region, scaleX, scaleY, working.width, working.height)
                    if (!r.isEmpty) {
                        canvas.drawRect(
                            r.left.toFloat(), r.top.toFloat(),
                            r.right.toFloat(), r.bottom.toFloat(), paint
                        )
                    }
                }
            }

            var base64: String? = null
            var outWidth = working.width
            var outHeight = working.height
            if (jpegMaxEdge != null && jpegMaxEdge > 0) {
                // Encode from a second, smaller bitmap when the OCR working copy is larger
                // than what the model should receive. The mask is already painted in, so the
                // downscale cannot expose anything the blackout covered.
                val jpegSize = ImageScaling.targetSize(working.width, working.height, jpegMaxEdge)
                val encoded = if (jpegSize.width != working.width || jpegSize.height != working.height) {
                    working.scale(jpegSize.width, jpegSize.height, filter = true)
                } else {
                    working
                }
                val bytes = ByteArrayOutputStream()
                encoded.compress(Bitmap.CompressFormat.JPEG, quality, bytes)
                base64 = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
                bytes.close()
                outWidth = encoded.width
                outHeight = encoded.height
                if (encoded !== working) encoded.recycle()
            }

            val kept: Bitmap?
            if (keepBitmap) {
                kept = working
            } else {
                working.recycle()
                kept = null
            }
            return Processed(kept, base64, outWidth, outHeight)
        } catch (e: Exception) {
            if (working !== source) runCatching { working.recycle() }
            runCatching { source.recycle() }
            return Processed(null, null, 0, 0)
        }
    }
    private fun failure(message: String, started: Long, throttled: Boolean, secure: Boolean) =
        ScreenCapture(
            bitmap = null,
            jpegBase64 = null,
            widthPx = 0,
            heightPx = 0,
            maskedRegions = 0,
            secure = secure,
            throttled = throttled,
            capturedAtUptime = SystemClock.uptimeMillis(),
            elapsedMs = SystemClock.uptimeMillis() - started,
            error = message
        )

    companion object {
        private const val MAX_ATTEMPTS = 3
        /** Conservative spacing used only after the platform reports the interval is too short. */
        private const val THROTTLE_WAIT_MS = 650L
        private const val SHORT_RETRY_MS = 200L
        /** Upper bound for one platform screenshot callback. */
        private const val CALLBACK_TIMEOUT_MS = 3_000L
    }
}


