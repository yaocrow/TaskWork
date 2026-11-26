package com.taskwork.voice

import android.content.Context
import com.taskwork.voice.VoiceInputMode.AUTO
import com.taskwork.voice.VoiceInputMode.OFFLINE
import com.taskwork.voice.VoiceInputMode.SYSTEM
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Chooses the speech engine, keeps the (expensive) offline model warm, and exposes one state
 * stream for the composer UI. The controller is application-scoped so switching screens does
 * not throw away the loaded Vosk model.
 */
class VoiceInputController(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val offline = OfflineVoskEngine(appContext)
    private val system = SystemSpeechEngine(appContext)

    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state

    val modelStatus: StateFlow<VoiceModelStatus> = offline.status

    private var mode: VoiceInputMode = AUTO
    private var fallbackTried = false
    private var onPartial: ((String) -> Unit)? = null
    private var onFinal: ((String) -> Unit)? = null

    /** Loads the model in the background at app start; failures are surfaced on first use. */
    fun prewarm() {
        scope.launch { offline.prepare() }
    }

    fun start(
        requested: VoiceInputMode,
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit
    ) {
        if (_state.value.active) return
        mode = requested
        fallbackTried = false
        this.onPartial = onPartial
        this.onFinal = onFinal
        _state.value = VoiceUiState(VoicePhase.PREPARING, message = "正在准备语音识别…")
        when (requested) {
            OFFLINE -> offline.start(scope, callbacks())
            SYSTEM -> system.start(callbacks())
            // Auto always tries the bundled model first: it is free, private and predictable.
            // A load failure falls back to the vendor engine in onError().
            AUTO -> offline.start(scope, callbacks())
        }
    }

    fun stop() {
        offline.stop()
        system.stop()
    }

    fun cancel() {
        offline.cancel()
        system.cancel()
        onPartial = null
        onFinal = null
        _state.value = VoiceUiState()
    }

    fun clearError() {
        if (_state.value.phase == VoicePhase.ERROR) _state.value = VoiceUiState()
    }

    fun engineSummary(preference: VoiceInputMode): String = when (preference) {
        OFFLINE -> if (offline.isPrepared()) "离线模型已解包，可直接使用"
        else "首次使用会解包约 68MB 模型，之后完全离线"
        SYSTEM -> if (system.isAvailable()) "系统语音服务可用" else "这台手机没有系统语音服务"
        AUTO -> if (offline.isPrepared()) "优先离线，失败时回退系统"
        else "首次使用解包离线模型，失败时回退系统"
    }

    private fun callbacks(): VoiceEngineCallbacks = object : VoiceEngineCallbacks {
        override fun onPreparing(message: String) {
            _state.value = VoiceUiState(VoicePhase.PREPARING, message = message)
        }

        override fun onStarted(engineLabel: String) {
            _state.value = VoiceUiState(VoicePhase.LISTENING, engineLabel = engineLabel)
        }

        override fun onPartial(text: String) {
            _state.value = _state.value.copy(phase = VoicePhase.LISTENING, partial = text)
            onPartial?.invoke(text)
        }

        override fun onLevel(level: Float) {
            _state.value = _state.value.copy(level = level)
        }

        override fun onFinal(text: String) {
            _state.value = VoiceUiState()
            onFinal?.invoke(text)
        }

        override fun onError(message: String, canFallback: Boolean) {
            if (mode == AUTO && canFallback && !fallbackTried && system.isAvailable()) {
                fallbackTried = true
                _state.value = VoiceUiState(
                    VoicePhase.PREPARING,
                    message = "离线识别不可用，正在切换系统语音…"
                )
                system.start(this)
                return
            }
            _state.value = VoiceUiState(VoicePhase.ERROR, message = message)
        }
    }
}
