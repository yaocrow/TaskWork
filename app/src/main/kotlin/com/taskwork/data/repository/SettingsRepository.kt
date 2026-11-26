package com.taskwork.data.repository

import com.taskwork.agent.AgentToolMode
import com.taskwork.agent.ScreenshotMode
import com.taskwork.core.ui.theme.ThemeMode
import com.taskwork.data.prefs.AppPreferences
import com.taskwork.voice.VoiceInputMode
import kotlinx.coroutines.flow.Flow

class SettingsRepository(
    private val preferences: AppPreferences
) {
    val maxActions: Flow<Int> = preferences.maxActions
    val maxApiRequests: Flow<Int> = preferences.maxApiRequests
    val maxRunSeconds: Flow<Int> = preferences.maxRunSeconds
    val screenshotMode: Flow<ScreenshotMode> = preferences.screenshotMode
    val screenshotUploadEnabled: Flow<Boolean> = preferences.screenshotUploadEnabled
    val highRiskApprovalEnabled: Flow<Boolean> = preferences.highRiskApprovalEnabled
    val customSystemPrompt: Flow<String> = preferences.customSystemPrompt
    val agentToolMode: Flow<AgentToolMode> = preferences.agentToolMode
    val localOcrEnabled: Flow<Boolean> = preferences.localOcrEnabled
    val voiceInputMode: Flow<VoiceInputMode> = preferences.voiceInputMode
    val autoSpeakReplies: Flow<Boolean> = preferences.autoSpeakReplies
    val continuousVoiceEnabled: Flow<Boolean> = preferences.continuousVoiceEnabled
    val memoryEnabled: Flow<Boolean> = preferences.memoryEnabled
    val themeMode: Flow<ThemeMode> = preferences.themeMode
    val executionProviderId: Flow<Long?> = preferences.executionProviderId
    val fastProviderId: Flow<Long?> = preferences.fastProviderId
    val verificationProviderId: Flow<Long?> = preferences.verificationProviderId
    val appLockEnabled: Flow<Boolean> = preferences.appLockEnabled
    val appLockPinHash: Flow<String> = preferences.appLockPinHash
    val appLockPinSalt: Flow<String> = preferences.appLockPinSalt
    val appLockDeviceCredentialEnabled: Flow<Boolean> =
        preferences.appLockDeviceCredentialEnabled
    val appLockTimeoutSeconds: Flow<Int> = preferences.appLockTimeoutSeconds

    suspend fun setMaxActions(value: Int) = preferences.setMaxActions(value)
    suspend fun setMaxApiRequests(value: Int) = preferences.setMaxApiRequests(value)
    suspend fun setMaxRunSeconds(value: Int) = preferences.setMaxRunSeconds(value)
    suspend fun setScreenshotMode(value: ScreenshotMode) = preferences.setScreenshotMode(value)
    suspend fun setScreenshotUploadEnabled(value: Boolean) =
        preferences.setScreenshotUploadEnabled(value)
    suspend fun setHighRiskApprovalEnabled(value: Boolean) =
        preferences.setHighRiskApprovalEnabled(value)
    suspend fun setCustomSystemPrompt(value: String) =
        preferences.setCustomSystemPrompt(value)
    suspend fun setAgentToolMode(value: AgentToolMode) =
        preferences.setAgentToolMode(value)

    suspend fun setLocalOcrEnabled(value: Boolean) =
        preferences.setLocalOcrEnabled(value)

    suspend fun setVoiceInputMode(value: VoiceInputMode) =
        preferences.setVoiceInputMode(value)

    suspend fun setAutoSpeakReplies(value: Boolean) =
        preferences.setAutoSpeakReplies(value)

    suspend fun setContinuousVoiceEnabled(value: Boolean) =
        preferences.setContinuousVoiceEnabled(value)

    suspend fun setMemoryEnabled(value: Boolean) =
        preferences.setMemoryEnabled(value)

    suspend fun setThemeMode(value: ThemeMode) = preferences.setThemeMode(value)

    suspend fun setExecutionProviderId(value: Long?) =
        preferences.setExecutionProviderId(value)

    suspend fun setFastProviderId(value: Long?) = preferences.setFastProviderId(value)

    suspend fun setVerificationProviderId(value: Long?) =
        preferences.setVerificationProviderId(value)

    suspend fun setAppLockEnabled(value: Boolean) = preferences.setAppLockEnabled(value)

    suspend fun setAppLockPin(hash: String, salt: String) =
        preferences.setAppLockPin(hash, salt)

    suspend fun setAppLockDeviceCredentialEnabled(value: Boolean) =
        preferences.setAppLockDeviceCredentialEnabled(value)

    suspend fun setAppLockTimeoutSeconds(value: Int) =
        preferences.setAppLockTimeoutSeconds(value)
}
