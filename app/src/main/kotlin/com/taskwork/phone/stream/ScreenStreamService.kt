package com.taskwork.phone.stream

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.taskwork.R
import java.io.ByteArrayOutputStream

/**
 * P2.0 screen-stream service.
 *
 * It owns a single MediaProjection session and publishes downscaled preview frames
 * to [ScreenStreamBus]. It intentionally does not upload frames and does not inject
 * gestures; the AI control loop remains in the existing accessibility kernel.
 */
class ScreenStreamService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var handlerThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var viewer: ScreenStreamServer? = null
    @Volatile
    private var intentionalStop = false
    private var lastFrameAtMillis = 0L
    private var fpsWindowStartMillis = 0L
    private var framesInWindow = 0
    private var currentFps = 0

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            intentionalStop = true
            ScreenStreamBus.clearError()
            ScreenStreamBus.markRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) {
            ScreenStreamBus.fail("屏幕预览服务收到未知指令")
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData = IntentCompat.getParcelableExtra(
            intent,
            EXTRA_RESULT_DATA,
            Intent::class.java
        )
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            ScreenStreamBus.fail("没有获得屏幕共享授权")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!startForegroundSafely()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startProjection(resultCode, resultData)
        return START_NOT_STICKY
    }

    private fun startForegroundSafely(): Boolean {
        val notification = buildNotification()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (error: RuntimeException) {
            ScreenStreamBus.fail(
                "无法启动屏幕预览前台服务：${error.message ?: "系统拒绝"}"
            )
            false
        }
    }

    private fun startProjection(resultCode: Int, resultData: Intent) {
        if (projection != null) return
        val manager = getSystemService(MediaProjectionManager::class.java)
        val newProjection = try {
            manager.getMediaProjection(resultCode, resultData)
        } catch (error: RuntimeException) {
            ScreenStreamBus.fail("无法创建屏幕共享：${error.message ?: "系统拒绝"}")
            stopSelf()
            return
        }
        if (newProjection == null) {
            ScreenStreamBus.fail("系统没有返回屏幕共享会话")
            stopSelf()
            return
        }
        projection = newProjection

        // Android 14 requires the callback to be registered before createVirtualDisplay.
        newProjection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    if (!intentionalStop) {
                        ScreenStreamBus.fail("系统已停止屏幕共享")
                    } else {
                        ScreenStreamBus.markRunning(false)
                    }
                    stopSelf()
                }
            },
            Handler(mainLooper)
        )

        val metrics = resources.displayMetrics
        // Half resolution is enough for a phone-sized preview and keeps per-frame
        // memory/CPU well below the full 1080x1920 emulator surface.
        val width = (metrics.widthPixels / 2).coerceAtLeast(1)
        val height = (metrics.heightPixels / 2).coerceAtLeast(1)
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        val thread = HandlerThread("TaskWorkScreenStream").also { it.start() }
        handlerThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler

        reader.setOnImageAvailableListener({ source ->
            handleImage(source)
        }, handler)

        virtualDisplay = newProjection.createVirtualDisplay(
            "TaskWorkScreenStream",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
        viewer = ScreenStreamServer().also { it.start() }
        ScreenStreamBus.markRunning(true)
        ScreenStreamBus.clearError()
    }

    /**
     * P2.4: MediaProjection's virtual display is sized once at start. A navigation
     * app can switch the device to landscape, and the old portrait-sized reader then
     * letterboxes the landscape window. Recreate the reader and resize the same
     * virtual display when the configuration reports a different screen size.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val metrics = resources.displayMetrics
        val width = (metrics.widthPixels / 2).coerceAtLeast(1)
        val height = (metrics.heightPixels / 2).coerceAtLeast(1)
        val current = imageReader
        if (current != null && current.width == width && current.height == height) return
        captureHandler?.post { reconfigureStream(width, height, metrics.densityDpi) }
    }

    private fun reconfigureStream(width: Int, height: Int, densityDpi: Int) {
        val display = virtualDisplay ?: return
        val oldReader = imageReader ?: return
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ source ->
            handleImage(source)
        }, captureHandler)
        try {
            display.setSurface(null)
            display.resize(width, height, densityDpi)
            display.surface = reader.surface
        } catch (error: RuntimeException) {
            runCatching {
                display.resize(oldReader.width, oldReader.height, densityDpi)
                display.surface = oldReader.surface
            }
            runCatching { reader.close() }
            ScreenStreamBus.fail("旋转后重建屏幕流失败：${error.message ?: "未知错误"}")
            return
        }
        imageReader = reader
        oldReader.setOnImageAvailableListener(null, null)
        runCatching { oldReader.close() }
        ScreenStreamBus.clearError()
    }

    private fun handleImage(source: ImageReader) {
        val image = try {
            source.acquireLatestImage()
        } catch (_: IllegalStateException) {
            null
        } ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameAtMillis < MIN_FRAME_INTERVAL_MS) return
            lastFrameAtMillis = now

            val bitmap = imageToBitmap(image)
            if (fpsWindowStartMillis == 0L) fpsWindowStartMillis = now
            framesInWindow += 1
            if (now - fpsWindowStartMillis >= 1_000L) {
                currentFps = framesInWindow
                framesInWindow = 0
                fpsWindowStartMillis = now
                ScreenStreamBus.setFps(currentFps)
            }
            val jpeg = encodeJpeg(bitmap)
            ScreenStreamBus.publishFrame(
                jpeg = jpeg,
                framesPerSecond = currentFps,
                atUptime = SystemClock.uptimeMillis()
            )
            bitmap.recycle()
        } catch (error: RuntimeException) {
            ScreenStreamBus.fail("读取屏幕帧失败：${error.message ?: "未知错误"}")
        } finally {
            image.close()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val width = image.width
        val height = image.height
        val rowPadding = rowStride - pixelStride * width
        val paddedWidth = width + rowPadding / pixelStride

        val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        if (paddedWidth == width) return padded

        val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
        padded.recycle()
        return cropped
    }

    private fun encodeJpeg(bitmap: Bitmap): ByteArray? {
        val output = ByteArrayOutputStream()
        return if (bitmap.compress(Bitmap.CompressFormat.JPEG, 72, output)) {
            output.toByteArray()
        } else {
            null
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, ScreenStreamActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, ScreenStreamService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("实时屏幕预览")
            .setContentText("仅在本机预览，不上传、不执行动作")
            .setContentIntent(openPendingIntent)
            .addAction(R.drawable.ic_notification, "停止预览", stopPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "实时屏幕预览",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "MediaProjection 屏幕流的前台服务通知"
                    setShowBadge(false)
                }
            )
        }
    }

    override fun onDestroy() {
        intentionalStop = true
        ScreenStreamBus.markRunning(false)
        captureHandler?.removeCallbacksAndMessages(null)
        imageReader?.setOnImageAvailableListener(null, null)
        virtualDisplay?.release()
        imageReader?.close()
        viewer?.stop()
        viewer = null
        runCatching { projection?.stop() }
        projection = null
        virtualDisplay = null
        imageReader = null
        captureHandler = null
        handlerThread?.quitSafely()
        handlerThread = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.taskwork.phone.stream.START"
        const val ACTION_STOP = "com.taskwork.phone.stream.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private const val CHANNEL_ID = "screen_stream"
        private const val NOTIFICATION_ID = 1201
        private const val REQUEST_OPEN = 1202
        private const val REQUEST_STOP = 1203

        /** 5 fps preview; the AI loop will sample keyframes separately. */
        private const val MIN_FRAME_INTERVAL_MS = 200L

        fun start(context: Context, resultCode: Int, resultData: Intent) {
            val intent = Intent(context, ScreenStreamService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, resultData)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenStreamService::class.java))
        }
    }
}
