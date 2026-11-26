package com.taskwork.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.agent.AgentRunCoordinator
import com.taskwork.agent.AgentRunState
import com.taskwork.agent.AgentToolMode
import com.taskwork.agent.ProviderProbe
import com.taskwork.agent.ProviderProbeReport
import com.taskwork.agent.ScreenshotMode
import com.taskwork.agent.ToolProtocolCache
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.provider.AIProviderFactory
import com.taskwork.ai.provider.ImageRef
import com.taskwork.core.ui.theme.ThemeMode
import com.taskwork.data.local.entity.TaskRecordEntity
import com.taskwork.data.repository.ProviderRepository
import com.taskwork.data.repository.SettingsRepository
import com.taskwork.data.repository.TaskRecordRepository
import com.taskwork.phone.AccessibilityController
import com.taskwork.phone.AccessibilityNotConnectedException
import com.taskwork.phone.accessibility.AccessibilityStatus
import com.taskwork.phone.selftest.DeviceSelfTest
import com.taskwork.phone.selftest.SelfTestReport
import com.taskwork.phone.selftest.SelfTestStep
import com.taskwork.voice.SpeechOutput
import com.taskwork.voice.VoiceInputController
import com.taskwork.voice.VoiceInputMode
import com.taskwork.voice.VoiceModelStatus
import java.io.ByteArrayOutputStream
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Result of the real provider probe shown by the takeover self-check card. */
data class ProviderTestState(
    val running: Boolean = false,
    val report: ProviderProbeReport? = null,
    val notice: String? = null
)

/** Result of the on-device vision self-check, including a masked preview for human inspection. */
data class VisionSelfCheckResult(
    val running: Boolean = false,
    val ok: Boolean = false,
    val secure: Boolean = false,
    val message: String = "",
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val maskedRegions: Int = 0,
    val elapsedMs: Long = 0,
    val preview: Bitmap? = null,
    /** Recognised text shown to the user as proof the offline model works. */
    val ocrText: String = "",
    val ocrMs: Long = 0
)

class SettingsViewModel(
    private val appContext: Context,
    private val providerRepository: ProviderRepository,
    private val settingsRepository: SettingsRepository,
    private val accessibilityController: AccessibilityController,
    private val voiceInput: VoiceInputController,
    private val speechOutput: SpeechOutput,
    private val providerFactory: AIProviderFactory,
    private val agentRunCoordinator: AgentRunCoordinator,
    private val taskRecordRepository: TaskRecordRepository
) : ViewModel() {

    val providers: StateFlow<List<ProviderConfig>> =
        providerRepository.observeProviders()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** The application-scoped last phone run, including its terminal failure reason. */
    val latestPhoneRun: StateFlow<AgentRunState?> = agentRunCoordinator.state

    /**
     * Durable fallback for [latestPhoneRun].
     *
     * The coordinator state is process-local and is correctly empty after a restart. The
     * task record, however, survives in Room. This flow lets settings show the last run as
     * an audit record instead of pretending the device has never executed a phone task.
     */
    val recentPhoneTask: StateFlow<TaskRecordEntity?> =
        taskRecordRepository.observeRecent(1)
            .map { it.firstOrNull() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _providerTest = MutableStateFlow(ProviderTestState())
    val providerTest: StateFlow<ProviderTestState> = _providerTest

    private var providerTestJob: Job? = null
    private var providerTestGeneration = 0

    val maxActions: StateFlow<Int> =
        settingsRepository.maxActions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 50)

    val customSystemPrompt: StateFlow<String> =
        settingsRepository.customSystemPrompt
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val agentToolMode: StateFlow<AgentToolMode> =
        settingsRepository.agentToolMode
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AgentToolMode.AUTO)

    val maxApiRequests: StateFlow<Int> =
        settingsRepository.maxApiRequests.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 60)

    val maxRunSeconds: StateFlow<Int> =
        settingsRepository.maxRunSeconds.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 600)

    // Default mirrors AppPreferences: new installs confirm labeled high-risk actions.
    val highRiskApprovalEnabled: StateFlow<Boolean> =
        settingsRepository.highRiskApprovalEnabled
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    // Default mirrors AppPreferences: local OCR is on, upload is opt-in.
    val localOcrEnabled: StateFlow<Boolean> =
        settingsRepository.localOcrEnabled
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    // Default mirrors AppPreferences: upload is opt-in, so it starts off.
    val screenshotMode: StateFlow<ScreenshotMode> =
        settingsRepository.screenshotMode
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ScreenshotMode.DEFAULT)

    val voiceInputMode: StateFlow<VoiceInputMode> =
        settingsRepository.voiceInputMode
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VoiceInputMode.AUTO)

    val autoSpeakReplies: StateFlow<Boolean> =
        settingsRepository.autoSpeakReplies
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val continuousVoiceEnabled: StateFlow<Boolean> =
        settingsRepository.continuousVoiceEnabled
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val themeMode: StateFlow<ThemeMode> =
        settingsRepository.themeMode
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeMode.SYSTEM)

    val executionProviderId: StateFlow<Long?> =
        settingsRepository.executionProviderId
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val fastProviderId: StateFlow<Long?> =
        settingsRepository.fastProviderId
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val verificationProviderId: StateFlow<Long?> =
        settingsRepository.verificationProviderId
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val voiceModelStatus: StateFlow<VoiceModelStatus> = voiceInput.modelStatus

    private val _voiceEngineSummary = MutableStateFlow("")
    val voiceEngineSummary: StateFlow<String> = _voiceEngineSummary

    private val _speechNotice = MutableStateFlow<String?>(null)
    val speechNotice: StateFlow<String?> = _speechNotice

    init {
        viewModelScope.launch {
            combine(settingsRepository.voiceInputMode, voiceInput.modelStatus) { mode, status ->
                mode to status
            }.collect { (mode, status) ->
                _voiceEngineSummary.value = voiceInput.engineSummary(mode)
                if (status == VoiceModelStatus.READY &&
                    _speechNotice.value?.startsWith("正在后台准备") == true
                ) {
                    _speechNotice.value = null
                }
            }
        }
        viewModelScope.launch {
            speechOutput.notice.collect { message ->
                if (!message.isNullOrBlank()) {
                    _speechNotice.value = message
                    speechOutput.clearNotice()
                }
            }
        }
    }

    fun setVoiceInputMode(mode: VoiceInputMode) {
        viewModelScope.launch { settingsRepository.setVoiceInputMode(mode) }
    }

    fun setAutoSpeakReplies(value: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoSpeakReplies(value) }
    }

    fun setContinuousVoiceEnabled(value: Boolean) {
        viewModelScope.launch { settingsRepository.setContinuousVoiceEnabled(value) }
    }

    fun setThemeMode(value: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(value) }
    }

    fun prewarmVoiceModel() {
        voiceInput.prewarm()
        _speechNotice.value = "正在后台准备离线语音模型，首次需要几秒钟。"
    }

    fun testSpeech() {
        speechOutput.speak("你好，我是 TaskWork。语音朗读已经可以用了。")
    }

    var visionCheck by mutableStateOf<VisionSelfCheckResult?>(null)
        private set

    var deviceTest by mutableStateOf<SelfTestReport?>(null)
        private set
    var deviceTestRunning by mutableStateOf(false)
        private set

    private val _accessibilityEnabled = kotlinx.coroutines.flow.MutableStateFlow(
        AccessibilityStatus.isServiceEnabled(appContext)
    )

    /** Observable so the settings card updates when the user returns from system settings. */
    val accessibilityEnabled: StateFlow<Boolean> = _accessibilityEnabled

    fun refreshAccessibility() {
        _accessibilityEnabled.value = AccessibilityStatus.isServiceEnabled(appContext)
    }

    /**
     * Sends one minimal request to the selected provider. This is intentionally different from
     * the takeover checklist: the checklist reads local flags, while this method proves the key,
     * endpoint and model name over the real network. When native tools are expected it also asks
     * for one no-side-effect tool call, so a text-only reply is visible before a phone task runs.
     */
    fun testProviderConnection() {
        if (_providerTest.value.running) return
        val config = providers.value.firstOrNull { it.isDefault }
            ?: providers.value.firstOrNull()
        if (config == null) {
            _providerTest.value = ProviderTestState(
                report = ProviderProbeReport(
                    connected = false,
                    latencyMs = 0,
                    message = "还没有默认 Provider，先添加一个再测"
                )
            )
            return
        }
        if (config.needsApiKey && !config.hasApiKey) {
            _providerTest.value = ProviderTestState(
                report = ProviderProbeReport(
                    connected = false,
                    latencyMs = 0,
                    message = "未配置 API Key，无法请求接口"
                )
            )
            return
        }

        val includeToolProbe = when (agentToolMode.value) {
            AgentToolMode.NATIVE -> true
            AgentToolMode.JSON -> false
            AgentToolMode.AUTO -> config.capabilities.supportsToolCalling &&
                !ToolProtocolCache.isUnsupported(config)
        }
        _providerTest.value = ProviderTestState(running = true)
        val generation = ++providerTestGeneration
        providerTestJob = viewModelScope.launch {
            try {
                val visionImage = if (config.capabilities.supportsVision) {
                    runCatching { visionProbeImage() }.getOrNull()
                } else {
                    null
                }
                val report = ProviderProbe.run(
                    provider = providerFactory.single(config),
                    includeToolProbe = includeToolProbe,
                    includeVisionProbe = true,
                    visionImage = visionImage
                )
                if (generation == providerTestGeneration) {
                    _providerTest.value = ProviderTestState(report = report)
                }
            } catch (e: CancellationException) {
                if (generation == providerTestGeneration) {
                    _providerTest.value = ProviderTestState(notice = "测试已取消")
                }
            } catch (e: Exception) {
                if (generation == providerTestGeneration) {
                    _providerTest.value = ProviderTestState(
                        report = ProviderProbeReport(
                            connected = false,
                            latencyMs = 0,
                            message = "测试异常：${e.message ?: e.javaClass.simpleName}"
                        )
                    )
                }
            } finally {
                if (generation == providerTestGeneration) {
                    providerTestJob = null
                }
            }
        }
    }

    /**
     * A 320x120 white JPEG with the known string [ProviderProbe.VISION_PROBE_TEXT].
     * It contains no user data and is never persisted; it exists only to make the
     * provider prove that it can read pixels rather than merely accept an image field.
     */
    private fun visionProbeImage(): ImageRef {
        val width = 320
        val height = 120
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 72f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            canvas.drawText(ProviderProbe.VISION_PROBE_TEXT, 24f, 88f, paint)
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            val base64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            return ImageRef(
                base64Jpeg = base64,
                mimeType = "image/jpeg",
                widthPx = width,
                heightPx = height
            )
        } finally {
            bitmap.recycle()
        }
    }

    fun cancelProviderTest() {
        providerTestGeneration++
        providerTestJob?.cancel()
        providerTestJob = null
        _providerTest.value = ProviderTestState(notice = "测试已取消")
    }

    /**
     * Runs the full end-to-end self test against the bundled demo app. The demo app must
     * already be in the foreground, because that is the surface being operated.
     */
    fun runDeviceSelfTest() {
        if (deviceTestRunning) return
        deviceTestRunning = true
        deviceTest = null
        viewModelScope.launch {
            deviceTest = try {
                DeviceSelfTest(accessibilityController, appContext).run()
            } catch (e: AccessibilityNotConnectedException) {
                SelfTestReport(
                    steps = listOf(
                        SelfTestStep("前置检查", false, "无障碍服务未连接，请先在系统设置中开启 TaskWork", 0)
                    ),
                    totalMs = 0
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SelfTestReport(
                    steps = listOf(
                        SelfTestStep("自检异常", false, e.message ?: e.javaClass.simpleName, 0)
                    ),
                    totalMs = 0
                )
            } finally {
                deviceTestRunning = false
            }
        }
    }

    /**
     * Captures one real screenshot plus the UI tree, applies secret-region masking and
     * reports timing. This is the only way to prove the vision channel works on a device.
     */
    fun runVisionSelfCheck() {
        if (visionCheck?.running == true) return
        if (accessibilityController.isRunActive) {
            visionCheck = VisionSelfCheckResult(
                ok = false,
                message = "正在执行手机操控任务，请等任务结束后再运行视觉自检"
            )
            return
        }
        visionCheck = VisionSelfCheckResult(running = true, message = "正在截图…")
        viewModelScope.launch {
            try {
                val observation = accessibilityController.observe(includeBitmap = true)
                val capture = observation.capture
                val previous = visionCheck?.preview
                if (previous != null && previous !== capture?.bitmap) previous.recycle()
                visionCheck = when {
                    capture == null -> VisionSelfCheckResult(
                        ok = false,
                        message = "未取得截图（内部错误）"
                    )
                    capture.secure -> VisionSelfCheckResult(
                        ok = false,
                        secure = true,
                        message = "当前为安全窗口，系统拒绝截图；智能体应回退到 UI 树通道"
                    )
                    capture.ok -> VisionSelfCheckResult(
                        ok = true,
                        message = observation.summary(),
                        widthPx = capture.widthPx,
                        heightPx = capture.heightPx,
                        maskedRegions = capture.maskedRegions,
                        elapsedMs = capture.elapsedMs,
                        preview = capture.bitmap
                    )
                    else -> VisionSelfCheckResult(
                        ok = false,
                        message = capture.error ?: "截图失败"
                    )
                }
            } catch (e: AccessibilityNotConnectedException) {
                visionCheck = VisionSelfCheckResult(
                    ok = false,
                    message = "无障碍服务未连接，请先在系统设置中开启 TaskWork 无障碍服务"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                visionCheck = VisionSelfCheckResult(
                    ok = false,
                    message = "自检失败：${e.message ?: e.javaClass.simpleName}"
                )
            }
        }
    }

    /**
     * Runs the bundled PP-OCRv5 models against the current screen. Deliberately uses
     * captureImage=false: nothing is encoded for upload, only a local bitmap + local text.
     */
    fun runOcrSelfCheck() {
        if (visionCheck?.running == true) return
        if (accessibilityController.isRunActive) {
            visionCheck = VisionSelfCheckResult(
                ok = false,
                message = "正在执行手机操控任务，请等任务结束后再运行 OCR 自检"
            )
            return
        }
        visionCheck = VisionSelfCheckResult(running = true, message = "正在离线识别屏幕文字…")
        viewModelScope.launch {
            try {
                val observation = accessibilityController.observe(
                    includeBitmap = true,
                    captureImage = false,
                    ocr = true,
                    forceOcr = true
                )
                val capture = observation.capture
                val ocr = observation.ocr
                val previous = visionCheck?.preview
                if (previous != null && previous !== capture?.bitmap) previous.recycle()
                visionCheck = VisionSelfCheckResult(
                    ok = ocr?.ok == true,
                    secure = capture?.secure == true,
                    message = when {
                        capture?.secure == true -> "当前为安全窗口，系统拒绝截图，OCR 已跳过"
                        ocr == null -> "未取得 OCR 结果"
                        else -> ocr.summary()
                    },
                    widthPx = capture?.widthPx ?: 0,
                    heightPx = capture?.heightPx ?: 0,
                    maskedRegions = capture?.maskedRegions ?: 0,
                    elapsedMs = ocr?.elapsedMs ?: 0,
                    preview = capture?.bitmap,
                    ocrText = ocr?.text.orEmpty().take(MAX_OCR_PREVIEW_CHARS),
                    ocrMs = ocr?.elapsedMs ?: 0
                )
            } catch (e: AccessibilityNotConnectedException) {
                visionCheck = VisionSelfCheckResult(
                    ok = false,
                    message = "无障碍服务未连接，请先在系统设置中开启 TaskWork 无障碍服务"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                visionCheck = VisionSelfCheckResult(
                    ok = false,
                    message = "OCR 自检失败：${e.message ?: e.javaClass.simpleName}"
                )
            }
        }
    }

    fun clearVisionCheck() {
        visionCheck?.preview?.recycle()
        visionCheck = null
    }

    fun setDefault(id: Long) {
        viewModelScope.launch { providerRepository.setDefault(id) }
    }

    /** Assign one provider to a phone-agent role; tapping again clears the explicit role. */
    fun toggleExecutionRole(id: Long) {
        viewModelScope.launch {
            val current = executionProviderId.value
            settingsRepository.setExecutionProviderId(if (current == id) null else id)
        }
    }

    fun toggleFastRole(id: Long) {
        viewModelScope.launch {
            val current = fastProviderId.value
            settingsRepository.setFastProviderId(if (current == id) null else id)
        }
    }

    fun toggleVerificationRole(id: Long) {
        viewModelScope.launch {
            val current = verificationProviderId.value
            settingsRepository.setVerificationProviderId(if (current == id) null else id)
        }
    }

    fun deleteProvider(id: Long) {
        viewModelScope.launch {
            providerRepository.delete(id)
            // A deleted provider must not leave a stale role that silently falls back.
            if (executionProviderId.value == id) settingsRepository.setExecutionProviderId(null)
            if (fastProviderId.value == id) settingsRepository.setFastProviderId(null)
            if (verificationProviderId.value == id) settingsRepository.setVerificationProviderId(null)
        }
    }

    fun setMaxActions(value: Int) {
        viewModelScope.launch { settingsRepository.setMaxActions(value) }
    }

    fun setMaxApiRequests(value: Int) {
        viewModelScope.launch { settingsRepository.setMaxApiRequests(value) }
    }

    fun setMaxRunSeconds(value: Int) {
        viewModelScope.launch { settingsRepository.setMaxRunSeconds(value) }
    }

    fun setScreenshotMode(value: ScreenshotMode) {
        viewModelScope.launch { settingsRepository.setScreenshotMode(value) }
    }

    fun setLocalOcrEnabled(value: Boolean) {
        viewModelScope.launch { settingsRepository.setLocalOcrEnabled(value) }
    }

    fun setHighRiskApproval(value: Boolean) {
        viewModelScope.launch { settingsRepository.setHighRiskApprovalEnabled(value) }
    }

    fun setCustomSystemPrompt(value: String) {
        viewModelScope.launch { settingsRepository.setCustomSystemPrompt(value) }
    }

    fun setAgentToolMode(value: AgentToolMode) {
        viewModelScope.launch { settingsRepository.setAgentToolMode(value) }
    }

    private companion object {
        const val MAX_OCR_PREVIEW_CHARS = 1_200
    }

    override fun onCleared() {
        visionCheck?.preview?.recycle()
        super.onCleared()
    }
}


