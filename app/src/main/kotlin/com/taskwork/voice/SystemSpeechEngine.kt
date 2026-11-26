package com.taskwork.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Thin wrapper around the phone's own speech service. Vendors that ship a good offline
 * recogniser (Xiaomi, Huawei, Samsung, Google) can beat the bundled small model, but the
 * engine may require a network connection and its availability differs per device, so it is
 * an explicit user choice rather than the default.
 */
class SystemSpeechEngine(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(callbacks: VoiceEngineCallbacks) {
        main.post {
            if (!isAvailable()) {
                callbacks.onError("这台手机没有可用的系统语音识别服务，请改用离线识别。", false)
                return@post
            }
            releaseRecognizer()
            callbacks.onPreparing("正在启动系统语音识别…")
            val engine = try {
                SpeechRecognizer.createSpeechRecognizer(context)
            } catch (e: Exception) {
                callbacks.onError("无法启动系统语音识别：${e.message ?: "未知错误"}", true)
                return@post
            }
            recognizer = engine
            engine.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    callbacks.onStarted("系统")
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    callbacks.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() = Unit

                override fun onError(error: Int) {
                    callbacks.onError(errorText(error), recoverableFor(error))
                    releaseRecognizer()
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    callbacks.onFinal(VoiceTextNormalizer.normalize(text))
                    releaseRecognizer()
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (text.isNotBlank()) {
                        callbacks.onPartial(VoiceTextNormalizer.normalize(text))
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }
            try {
                engine.startListening(intent)
            } catch (e: Exception) {
                callbacks.onError("系统语音识别启动失败：${e.message ?: "未知错误"}", true)
                releaseRecognizer()
            }
        }
    }

    fun stop() {
        main.post { runCatching { recognizer?.stopListening() } }
    }

    fun cancel() {
        main.post {
            runCatching { recognizer?.cancel() }
            releaseRecognizer()
        }
    }

    private fun releaseRecognizer() {
        val engine = recognizer ?: return
        recognizer = null
        runCatching { engine.destroy() }
    }

    private fun recoverableFor(error: Int): Boolean = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
        SpeechRecognizer.ERROR_CLIENT -> true
        else -> false
    }

    private fun errorText(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "录音设备出错，请检查麦克风是否被其他应用占用。"
        SpeechRecognizer.ERROR_CLIENT -> "系统语音识别被中断，请重试。"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "没有麦克风权限，请在系统设置中允许 TaskWork 录音。"
        SpeechRecognizer.ERROR_NETWORK -> "系统语音识别需要网络，但当前网络不可用。"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "系统语音识别网络超时，请重试或改用离线识别。"
        SpeechRecognizer.ERROR_NO_MATCH -> "没有听清，请再说一次。"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "系统语音识别正忙，请稍后重试。"
        SpeechRecognizer.ERROR_SERVER -> "系统语音服务返回错误，请重试或改用离线识别。"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没有检测到说话声，请再说一次。"
        else -> "系统语音识别失败（错误码 $error），可改用离线识别。"
    }
}
