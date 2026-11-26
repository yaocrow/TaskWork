package com.taskwork.phone.stream

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-local hand-off between the MediaProjection foreground service and the
 * preview/agent readers. It carries only the already-encoded preview JPEG so a
 * consumer cannot accidentally retain (or mutate) a bitmap owned by the capture
 * thread; the AI loop decodes and masks its own copy before any upload.
 */
object ScreenStreamBus {

    private val _running = MutableStateFlow(false)
    val running = _running.asStateFlow()

    private val _latestJpeg = MutableStateFlow<ByteArray?>(null)
    val latestJpeg = _latestJpeg.asStateFlow()

    private val _latestJpegAtUptime = MutableStateFlow(0L)
    val latestJpegAtUptime = _latestJpegAtUptime.asStateFlow()

    private val _fps = MutableStateFlow(0)
    val fps = _fps.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _serverError = MutableStateFlow<String?>(null)
    val serverError = _serverError.asStateFlow()

    fun markRunning(value: Boolean) {
        _running.value = value
        if (!value) {
            _latestJpeg.value = null
            _latestJpegAtUptime.value = 0L
            _fps.value = 0
        }
    }

    fun publishFrame(
        jpeg: ByteArray?,
        framesPerSecond: Int,
        atUptime: Long = SystemClock.uptimeMillis()
    ) {
        _latestJpeg.value = jpeg
        _latestJpegAtUptime.value = atUptime
        _fps.value = framesPerSecond.coerceAtLeast(0)
        _error.value = null
    }

    fun setFps(framesPerSecond: Int) {
        _fps.value = framesPerSecond.coerceAtLeast(0)
    }

    fun markServerReady() {
        _serverError.value = null
    }

    fun serverFail(message: String) {
        _serverError.value = message
    }

    fun fail(message: String) {
        _error.value = message
        _running.value = false
        _latestJpeg.value = null
        _latestJpegAtUptime.value = 0L
        _fps.value = 0
    }

    fun clearError() {
        _error.value = null
    }
}
