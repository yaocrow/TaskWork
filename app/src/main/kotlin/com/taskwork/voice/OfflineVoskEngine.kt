package com.taskwork.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/** Callbacks shared by the offline and system speech engines. All are delivered on the main thread. */
interface VoiceEngineCallbacks {
    fun onPreparing(message: String)
    fun onStarted(engineLabel: String)
    fun onPartial(text: String)
    fun onLevel(level: Float)
    fun onFinal(text: String)
    fun onError(message: String, canFallback: Boolean)
}

/**
 * Fully offline Chinese speech recognition using Vosk's small Mandarin model.
 *
 * The model lives in assets and is copied to filesDir once (about 68 MB). After that the
 * recogniser loads from disk in roughly a second and every utterance is decoded locally, so
 * voice input keeps working on a plane or with mobile data off and no audio ever leaves the
 * phone.
 */
class OfflineVoskEngine(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private val modelMutex = Mutex()
    private val _status = MutableStateFlow(VoiceModelStatus.UNKNOWN)
    val status: StateFlow<VoiceModelStatus> = _status

    @Volatile
    private var model: Model? = null

    private var job: Job? = null
    private val stopRequested = AtomicBoolean(false)
    private val cancelRequested = AtomicBoolean(false)

    private val modelDir: File
        get() = File(context.filesDir, MODEL_DIR)

    fun isPrepared(): Boolean = File(modelDir, MARKER).isFile

    /** Loads the model ahead of time so the first microphone tap is instant. */
    suspend fun prepare() {
        try {
            ensureModel()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Record the failure so Settings does not stay on "preparing" forever.
            _status.value = VoiceModelStatus.FAILED
        }
    }

    fun start(scope: CoroutineScope, callbacks: VoiceEngineCallbacks) {
        if (job?.isActive == true) return
        stopRequested.set(false)
        cancelRequested.set(false)
        job = scope.launch {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                callbacks.onError("没有麦克风权限，请在系统设置中允许 TaskWork 录音。", false)
                return@launch
            }
            post {
                callbacks.onPreparing(
                    if (isPrepared()) "正在加载离线语音模型…"
                    else "首次使用：正在解包离线语音模型（约 68MB，只需一次）…"
                )
            }
            val loaded = try {
                ensureModel()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                // JNA surfaces a missing/incompatible libvosk.so as UnsatisfiedLinkError,
                // which is an Error rather than an Exception. Treat it like any other load
                // failure so AUTO mode can fall back to the vendor recogniser.
                _status.value = VoiceModelStatus.FAILED
                post {
                    callbacks.onError(
                        "离线语音模型加载失败：${e.message ?: e.javaClass.simpleName}",
                        true
                    )
                }
                return@launch
            }
            // The audio loop blocks on AudioRecord.read(); it must never run on the main
            // dispatcher or the whole chat UI freezes while the user is speaking.
            withContext(Dispatchers.IO) { runRecognition(loaded, callbacks) }
        }
    }

    fun stop() {
        stopRequested.set(true)
    }

    fun cancel() {
        cancelRequested.set(true)
        stopRequested.set(true)
        // Drop the job as well so an immediate second tap can start a fresh utterance
        // instead of being rejected by the isActive guard.
        job?.cancel()
        job = null
    }

    private suspend fun ensureModel(): Model {
        model?.let { return it }
        return modelMutex.withLock {
            model?.let { return@withLock it }
            _status.value = VoiceModelStatus.PREPARING
            val loaded = withContext(Dispatchers.IO) {
                val dir = modelDir
                val marker = File(dir, MARKER)
                if (!marker.isFile) {
                    if (dir.exists()) dir.deleteRecursively()
                    dir.mkdirs()
                    // Copy the model ourselves into internal storage. The helper that ships
                    // with Vosk targets externalFilesDir and insists on a "uuid" file that the
                    // public model archives do not contain, which makes it fail on first run.
                    copyAssetDir(context.assets, ASSET_DIR, dir)
                    marker.writeText(MODEL_VERSION)
                }
                LibVosk.setLogLevel(LogLevel.WARNINGS)
                try {
                    Model(dir.absolutePath)
                } catch (t: Throwable) {
                    // A half-written or incompatible copy must be re-extracted next time.
                    marker.delete()
                    throw t
                }
            }
            model = loaded
            _status.value = VoiceModelStatus.READY
            loaded
        }
    }

    private suspend fun runRecognition(loaded: Model, callbacks: VoiceEngineCallbacks) {
        val recognizer = try {
            Recognizer(loaded, SAMPLE_RATE.toFloat())
        } catch (e: Exception) {
            post { callbacks.onError("无法启动离线识别：${e.message ?: "模型损坏"}", true) }
            return
        }
        var record: AudioRecord? = null
        var finalText = ""
        var lastPartial = ""
        var endpoint = false
        var failed = false
        try {
            val minBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val bufferBytes = maxOf(minBytes, SAMPLE_RATE * 2 * 2)
            record = openRecord(bufferBytes)
            if (record == null) {
                post { callbacks.onError("麦克风被占用或不可用，请稍后重试。", true) }
                return
            }
            record.startRecording()
            post { callbacks.onStarted("离线") }

            val buffer = ShortArray(1600) // 100 ms at 16 kHz
            val startedAt = SystemClock.elapsedRealtime()
            var lastVoiceAt = startedAt
            var speechSeen = false
            var lastLevelPost = 0L

            while (!stopRequested.get() && !cancelRequested.get()) {
                if (SystemClock.elapsedRealtime() - startedAt > MAX_UTTERANCE_MS) break
                val read = try {
                    record.read(buffer, 0, buffer.size)
                } catch (e: Exception) {
                    failed = true
                    post { callbacks.onError("读取麦克风失败：${e.message ?: "未知错误"}", false) }
                    break
                }
                if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_DEAD_OBJECT) {
                    failed = true
                    post { callbacks.onError("录音通道被系统中断，请重试。", false) }
                    break
                }
                if (read <= 0) continue
                val now = SystemClock.elapsedRealtime()
                val level = rms(buffer, read)
                if (level > VOICE_THRESHOLD) {
                    lastVoiceAt = now
                    speechSeen = true
                }
                if (now - lastLevelPost > 80) {
                    lastLevelPost = now
                    post { callbacks.onLevel(level.coerceIn(0f, 1f)) }
                }
                val finished = runCatching { recognizer.acceptWaveForm(buffer, read) }
                    .getOrDefault(false)
                if (finished) {
                    endpoint = true
                    break
                }
                val partial = parseJson(recognizer.partialResult, "partial")
                if (partial.isNotBlank() && partial != lastPartial) {
                    lastPartial = partial
                    val normalized = VoiceTextNormalizer.normalize(partial)
                    post { callbacks.onPartial(normalized) }
                }
                if (!speechSeen && now - startedAt > NO_SPEECH_TIMEOUT_MS) break
                if (speechSeen && now - lastVoiceAt > SILENCE_STOP_MS) break
            }

            if (!cancelRequested.get()) {
                val raw = if (endpoint) parseJson(recognizer.result, "text")
                else parseJson(recognizer.finalResult, "text")
                finalText = VoiceTextNormalizer.normalize(if (raw.isBlank()) lastPartial else raw)
            }
        } catch (e: SecurityException) {
            failed = true
            post { callbacks.onError("没有麦克风权限，请在系统设置中允许 TaskWork 录音。", false) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            failed = true
            post { callbacks.onError("语音识别出错：${e.message ?: e.javaClass.simpleName}", false) }
        } finally {
            runCatching { record?.stop() }
            runCatching { record?.release() }
            runCatching { recognizer.close() }
        }
        if (!cancelRequested.get() && !failed) {
            post { callbacks.onFinal(finalText) }
        }
    }

    private fun openRecord(bufferBytes: Int): AudioRecord? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("RECORD_AUDIO not granted")
        }
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val record = try {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
            } catch (e: Exception) {
                null
            }
            if (record != null && record.state == AudioRecord.STATE_INITIALIZED) return record
            runCatching { record?.release() }
        }
        return null
    }

    private fun rms(buffer: ShortArray, length: Int): Float {
        if (length <= 0) return 0f
        var sum = 0.0
        for (i in 0 until length) {
            val v = buffer[i].toDouble() / 32768.0
            sum += v * v
        }
        return (sqrt(sum / length) * 8.0).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Recursively copies an asset directory into [target]. AssetManager reports a plain file
     * and an empty directory with the same empty list, so a leaf is always copied as a file.
     */
    private fun copyAssetDir(assets: android.content.res.AssetManager, source: String, target: File) {
        val children = assets.list(source).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            assets.open(source).use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            }
            return
        }
        target.mkdirs()
        for (child in children) {
            copyAssetDir(assets, "$source/$child", File(target, child))
        }
    }

    private fun parseJson(json: String?, key: String): String =
        runCatching { JSONObject(json.orEmpty()).optString(key, "") }.getOrDefault("").trim()

    private fun post(block: () -> Unit) {
        main.post(block)
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val ASSET_DIR = "models/asr/vosk-cn-small"
        const val MODEL_DIR = "speech/vosk-cn-small"
        const val MARKER = ".taskwork-model-v1"
        const val MODEL_VERSION = "vosk-model-small-cn-0.22"
        const val VOICE_THRESHOLD = 0.045f
        const val SILENCE_STOP_MS = 2_200L
        const val NO_SPEECH_TIMEOUT_MS = 6_000L
        const val MAX_UTTERANCE_MS = 60_000L
    }
}
