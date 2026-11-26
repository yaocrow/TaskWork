package com.taskwork.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

enum class SpeechPlaybackState { IDLE, SPEAKING, UNAVAILABLE }

/**
 * Reads assistant replies with the system TTS engine. Chinese voices ship with every
 * mainstream Chinese phone, so this costs no APK space; when a device lacks a voice pack the
 * UI gets an explicit "unavailable" state instead of silently doing nothing.
 */
class SpeechOutput(context: Context) {

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var initializing = false
    private var pendingAction: ((TextToSpeech) -> Unit)? = null
    private var utteranceSeq = 0
    private var currentUtteranceId: String? = null
    private var finishCallback: ((Boolean) -> Unit)? = null

    private val _state = MutableStateFlow(SpeechPlaybackState.IDLE)
    val state: StateFlow<SpeechPlaybackState> = _state

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    /**
     * Reads [text] aloud.
     *
     * [onFinished] is called exactly once when the utterance completes (`true`) or fails
     * (`false`). It is dropped by [stop], so an intentional interruption does not look like a
     * completed reply to a hands-free conversation.
     */
    fun speak(text: String, onFinished: ((Boolean) -> Unit)? = null) {
        val spoken = SpeakText.plain(text)
        if (spoken.isBlank()) return
        main.post { withEngine { tts -> enqueue(tts, spoken, onFinished) } }
    }

    fun stop() {
        main.post {
            pendingAction = null
            currentUtteranceId = null
            finishCallback = null
            runCatching { engine?.stop() }
            _state.value = SpeechPlaybackState.IDLE
        }
    }

    fun clearNotice() {
        _notice.value = null
    }

    fun release() {
        main.post {
            runCatching { engine?.stop() }
            runCatching { engine?.shutdown() }
            engine = null
            currentUtteranceId = null
            finishCallback = null
            _state.value = SpeechPlaybackState.IDLE
        }
    }

    private fun enqueue(tts: TextToSpeech, text: String, onFinished: ((Boolean) -> Unit)?) {
        utteranceSeq += 1
        val utteranceId = "taskwork-$utteranceSeq"
        currentUtteranceId = utteranceId
        finishCallback = onFinished
        val result = tts.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            utteranceId
        )
        if (result == TextToSpeech.ERROR) {
            currentUtteranceId = null
            finishCallback = null
            _state.value = SpeechPlaybackState.UNAVAILABLE
            _notice.value = "朗读失败：系统语音引擎没有接受这段文本。"
            onFinished?.invoke(false)
        } else {
            _state.value = SpeechPlaybackState.SPEAKING
        }
    }

    private fun finishUtterance(utteranceId: String?, success: Boolean) {
        if (utteranceId != null && utteranceId != currentUtteranceId) return
        if (utteranceId == null && currentUtteranceId == null) return
        currentUtteranceId = null
        val callback = finishCallback
        finishCallback = null
        _state.value = SpeechPlaybackState.IDLE
        callback?.invoke(success)
    }

    private fun withEngine(action: (TextToSpeech) -> Unit) {
        engine?.let {
            action(it)
            return
        }
        pendingAction = action
        if (initializing) return
        initializing = true
        engine = TextToSpeech(appContext) { status -> onInitialized(status) }
    }

    private fun onInitialized(status: Int) {
        initializing = false
        val tts = engine
        if (status != TextToSpeech.SUCCESS || tts == null) {
            _state.value = SpeechPlaybackState.UNAVAILABLE
            _notice.value = "系统朗读引擎初始化失败，请检查系统的文字转语音设置。"
            pendingAction = null
            return
        }
        val chinese = tts.setLanguage(Locale.SIMPLIFIED_CHINESE)
        val usable = chinese != TextToSpeech.LANG_MISSING_DATA &&
            chinese != TextToSpeech.LANG_NOT_SUPPORTED
        if (!usable) tts.setLanguage(Locale.getDefault())
        tts.setSpeechRate(1.03f)
        tts.setPitch(1.0f)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                main.post {
                    if (utteranceId != null && utteranceId == currentUtteranceId) {
                        _state.value = SpeechPlaybackState.SPEAKING
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                main.post { finishUtterance(utteranceId, success = true) }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                main.post { finishUtterance(utteranceId, success = false) }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                main.post { finishUtterance(utteranceId, success = false) }
            }
        })
        if (!usable) {
            _notice.value = "系统缺少中文语音包，朗读可能不准确。可在系统设置中安装中文 TTS 语音。"
        }
        val action = pendingAction
        pendingAction = null
        action?.invoke(tts)
    }
}
