package com.taskwork.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.taskwork.agent.AgentToolMode
import com.taskwork.agent.ScreenshotMode
import com.taskwork.data.prompts.PromptTemplate
import com.taskwork.data.prompts.PromptTemplateCodec
import com.taskwork.core.ui.theme.ThemeMode
import com.taskwork.voice.VoiceInputMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "taskwork_prefs")

/** One atomic snapshot of the app-lock settings, including the persisted retry throttle. */
data class AppLockConfig(
    val enabled: Boolean,
    val pinHash: String,
    val pinSalt: String,
    val allowDeviceCredential: Boolean,
    val timeoutSeconds: Int,
    val failedAttempts: Int,
    val lockoutUntil: Long
) {
    val hasPin: Boolean get() = pinHash.isNotBlank() && pinSalt.isNotBlank()
}

/** Budget and privacy preferences. API keys are never stored here. */
class AppPreferences(private val context: Context) {

    val maxActions: Flow<Int> = context.dataStore.data.map { it[MAX_ACTIONS] ?: DEFAULT_MAX_ACTIONS }
    val maxApiRequests: Flow<Int> =
        context.dataStore.data.map { it[MAX_API_REQUESTS] ?: DEFAULT_MAX_API_REQUESTS }

    /** Active seconds for one task; pause time is excluded from this budget. */
    val maxRunSeconds: Flow<Int> =
        context.dataStore.data.map {
            (it[MAX_RUN_SECONDS_KEY] ?: DEFAULT_MAX_RUN_SECONDS)
                .coerceIn(MIN_RUN_SECONDS, MAX_RUN_SECONDS)
        }
    /**
     * Screenshot policy. Still opt-in: no screenshot ever leaves the device until the person
     * explicitly turns it on.
     *
     * The new key wins. The legacy boolean is only consulted for installs that predate the
     * three-way setting, so an upgrade keeps the switch the person already chose instead of
     * silently turning uploads back off.
     */
    val screenshotMode: Flow<ScreenshotMode> = context.dataStore.data.map { prefs ->
        prefs[SCREENSHOT_MODE]?.let(ScreenshotMode::fromName)
            ?: if (prefs[SCREENSHOT_UPLOAD] == true) ScreenshotMode.ON_DEMAND
            else ScreenshotMode.OFF
    }

    /** Legacy view kept for callers that only ask "may anything be uploaded?". */
    val screenshotUploadEnabled: Flow<Boolean> =
        screenshotMode.map { it.allowsUpload }

    /**
     * Whether labeled payment/messaging/deletion/call actions must wait for human approval.
     *
     * New installs default to true. An explicit saved false is honored for labeled targets;
     * coordinate taps and unlabeled controls are always confirmed in SafetyGate, regardless
     * of this setting, because there is no local label to verify.
     */
    val highRiskApprovalEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[HIGH_RISK_APPROVAL] ?: true }

    /** Free-form instructions prepended to chat requests (never to the phone-agent prompt). */
    val customSystemPrompt: Flow<String> =
        context.dataStore.data.map { it[CUSTOM_SYSTEM_PROMPT] ?: "" }

    /**
     * How the phone agent asks for actions. AUTO uses native tool calling when the selected
     * provider advertises it, and falls back to the structured-JSON protocol otherwise.
     */
    val agentToolMode: Flow<AgentToolMode> =
        context.dataStore.data.map { prefs ->
            AgentToolMode.fromName(prefs[AGENT_TOOL_MODE])
        }

    /**
     * On-device OCR (PP-OCRv5, offline). Default on: it is the feature that lets the agent
     * read image-based homework without uploading a screenshot, and it never leaves the
     * device. Turning it off returns to accessibility-tree-only reading.
     */
    val localOcrEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[LOCAL_OCR_ENABLED] ?: true }

    /**
     * Preferred speech input engine. AUTO tries the bundled offline model first and only
     * falls back to the vendor recogniser when the local model cannot start.
     */
    val voiceInputMode: Flow<VoiceInputMode> =
        context.dataStore.data.map { prefs ->
            VoiceInputMode.fromName(prefs[VOICE_INPUT_MODE])
        }

    /** Read assistant replies aloud after they finish. Off by default to avoid surprise audio. */
    val autoSpeakReplies: Flow<Boolean> =
        context.dataStore.data.map { it[AUTO_SPEAK_REPLIES] ?: false }

    /**
     * Makes a tap on the microphone start a hands-free conversation: the transcript is sent
     * automatically, the reply is read aloud, and the microphone reopens when playback ends.
     * Off by default because auto-sending speech is a behavioural change; the chat screen also
     * exposes an explicit one-tap entry that starts a loop without changing this default.
     */
    val continuousVoiceEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[CONTINUOUS_VOICE_ENABLED] ?: false }

    /**
     * Inject user-managed long-term memories into chat and phone-agent prompts. On by default
     * but empty until the user adds a note; turning it off hides every note immediately.
     */
    val memoryEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[MEMORY_ENABLED] ?: true }

    /** The conversation to reopen on next launch; null means start with a blank chat. */
    val lastConversationId: Flow<Long?> =
        context.dataStore.data.map { it[LAST_CONVERSATION_ID] }

    /** User-authored chat templates. Built-in templates are merged in by the catalog. */
    val customPromptTemplates: Flow<List<PromptTemplate>> =
        context.dataStore.data.map { PromptTemplateCodec.decode(it[PROMPT_TEMPLATES]) }

    /** Follow Android, force light, or force the starry dark palette. */
    val themeMode: Flow<ThemeMode> =
        context.dataStore.data.map { ThemeMode.fromName(it[THEME_MODE]) }

    /** Main phone-agent decision model; null means the provider marked default. */
    val executionProviderId: Flow<Long?> =
        context.dataStore.data.map { it[EXECUTION_PROVIDER_ID]?.takeIf { id -> id > 0L } }

    /** Cheap model for routing and single-action tasks; null falls back to execution. */
    val fastProviderId: Flow<Long?> =
        context.dataStore.data.map { it[FAST_PROVIDER_ID]?.takeIf { id -> id > 0L } }

    /** Independent completion reviewer; null falls back to execution. */
    val verificationProviderId: Flow<Long?> =
        context.dataStore.data.map { it[VERIFICATION_PROVIDER_ID]?.takeIf { id -> id > 0L } }

    /**
     * App lock is opt-in. When enabled, a four-to-eight digit PIN (only its salted PBKDF2
     * digest is stored here) guards the UI whenever the app returns from the background.
     */
    val appLockEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[APP_LOCK_ENABLED] ?: false }

    val appLockPinHash: Flow<String> =
        context.dataStore.data.map { it[APP_LOCK_PIN_HASH] ?: "" }

    val appLockPinSalt: Flow<String> =
        context.dataStore.data.map { it[APP_LOCK_PIN_SALT] ?: "" }

    /** Allows the system keyguard (PIN/pattern/password/biometric) as an unlock route. */
    val appLockDeviceCredentialEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[APP_LOCK_DEVICE_CREDENTIAL] ?: true }

    /** 0 means lock as soon as the app leaves the foreground. */
    val appLockTimeoutSeconds: Flow<Int> =
        context.dataStore.data.map { it[APP_LOCK_TIMEOUT_SECONDS] ?: DEFAULT_APP_LOCK_TIMEOUT }

    /**
     * Single snapshot used by the lock controller. Keeping every lock field in one map avoids
     * observing a hash from one edit together with an attempt count from another.
     */
    val appLockConfig: Flow<AppLockConfig> = context.dataStore.data.map { prefs ->
        AppLockConfig(
            enabled = prefs[APP_LOCK_ENABLED] ?: false,
            pinHash = prefs[APP_LOCK_PIN_HASH] ?: "",
            pinSalt = prefs[APP_LOCK_PIN_SALT] ?: "",
            allowDeviceCredential = prefs[APP_LOCK_DEVICE_CREDENTIAL] ?: true,
            timeoutSeconds = prefs[APP_LOCK_TIMEOUT_SECONDS] ?: DEFAULT_APP_LOCK_TIMEOUT,
            failedAttempts = (prefs[APP_LOCK_FAILED_ATTEMPTS] ?: 0).coerceAtLeast(0),
            lockoutUntil = (prefs[APP_LOCK_LOCKOUT_UNTIL] ?: 0L).coerceAtLeast(0L)
        )
    }

    suspend fun setMaxActions(value: Int) {
        context.dataStore.edit { it[MAX_ACTIONS] = value.coerceAtLeast(1) }
    }

    suspend fun setMaxApiRequests(value: Int) {
        context.dataStore.edit { it[MAX_API_REQUESTS] = value.coerceAtLeast(1) }
    }

    suspend fun setMaxRunSeconds(value: Int) {
        context.dataStore.edit {
            it[MAX_RUN_SECONDS_KEY] = value.coerceIn(MIN_RUN_SECONDS, MAX_RUN_SECONDS)
        }
    }

    suspend fun setScreenshotMode(value: ScreenshotMode) {
        context.dataStore.edit {
            it[SCREENSHOT_MODE] = value.name
            // Keep the legacy flag coherent for downgrades and for code that still reads it.
            it[SCREENSHOT_UPLOAD] = value.allowsUpload
        }
    }

    suspend fun setScreenshotUploadEnabled(value: Boolean) {
        setScreenshotMode(if (value) ScreenshotMode.ON_DEMAND else ScreenshotMode.OFF)
    }

    suspend fun setHighRiskApprovalEnabled(value: Boolean) {
        context.dataStore.edit { it[HIGH_RISK_APPROVAL] = value }
    }

    suspend fun setCustomSystemPrompt(value: String) {
        context.dataStore.edit { it[CUSTOM_SYSTEM_PROMPT] = value.take(MAX_SYSTEM_PROMPT_CHARS) }
    }

    suspend fun setAgentToolMode(value: AgentToolMode) {
        context.dataStore.edit { it[AGENT_TOOL_MODE] = value.name }
    }

    suspend fun setLocalOcrEnabled(value: Boolean) {
        context.dataStore.edit { it[LOCAL_OCR_ENABLED] = value }
    }

    suspend fun setVoiceInputMode(value: VoiceInputMode) {
        context.dataStore.edit { it[VOICE_INPUT_MODE] = value.name }
    }

    suspend fun setAutoSpeakReplies(value: Boolean) {
        context.dataStore.edit { it[AUTO_SPEAK_REPLIES] = value }
    }

    suspend fun setContinuousVoiceEnabled(value: Boolean) {
        context.dataStore.edit { it[CONTINUOUS_VOICE_ENABLED] = value }
    }

    suspend fun setMemoryEnabled(value: Boolean) {
        context.dataStore.edit { it[MEMORY_ENABLED] = value }
    }

    suspend fun setLastConversationId(value: Long?) {
        context.dataStore.edit { prefs ->
            if (value == null) prefs.remove(LAST_CONVERSATION_ID)
            else prefs[LAST_CONVERSATION_ID] = value
        }
    }

    suspend fun setCustomPromptTemplates(templates: List<PromptTemplate>) {
        context.dataStore.edit { prefs ->
            if (templates.isEmpty()) prefs.remove(PROMPT_TEMPLATES)
            else prefs[PROMPT_TEMPLATES] = PromptTemplateCodec.encode(templates)
        }
    }

    suspend fun setThemeMode(value: ThemeMode) {
        context.dataStore.edit { prefs -> prefs[THEME_MODE] = value.name }
    }

    suspend fun setExecutionProviderId(value: Long?) {
        context.dataStore.edit { prefs ->
            if (value == null || value <= 0L) prefs.remove(EXECUTION_PROVIDER_ID)
            else prefs[EXECUTION_PROVIDER_ID] = value
        }
    }

    suspend fun setFastProviderId(value: Long?) {
        context.dataStore.edit { prefs ->
            if (value == null || value <= 0L) prefs.remove(FAST_PROVIDER_ID)
            else prefs[FAST_PROVIDER_ID] = value
        }
    }

    suspend fun setVerificationProviderId(value: Long?) {
        context.dataStore.edit { prefs ->
            if (value == null || value <= 0L) prefs.remove(VERIFICATION_PROVIDER_ID)
            else prefs[VERIFICATION_PROVIDER_ID] = value
        }
    }

    suspend fun setAppLockEnabled(value: Boolean) {
        context.dataStore.edit { it[APP_LOCK_ENABLED] = value }
    }

    suspend fun setAppLockPin(hash: String, salt: String) {
        context.dataStore.edit { prefs ->
            prefs[APP_LOCK_PIN_HASH] = hash
            prefs[APP_LOCK_PIN_SALT] = salt
        }
    }

    suspend fun setAppLockDeviceCredentialEnabled(value: Boolean) {
        context.dataStore.edit { it[APP_LOCK_DEVICE_CREDENTIAL] = value }
    }

    suspend fun setAppLockAttemptState(failedAttempts: Int, lockoutUntil: Long) {
        context.dataStore.edit { prefs ->
            val attempts = failedAttempts.coerceAtLeast(0)
            val until = lockoutUntil.coerceAtLeast(0L)
            if (attempts == 0) prefs.remove(APP_LOCK_FAILED_ATTEMPTS)
            else prefs[APP_LOCK_FAILED_ATTEMPTS] = attempts
            if (until == 0L) prefs.remove(APP_LOCK_LOCKOUT_UNTIL)
            else prefs[APP_LOCK_LOCKOUT_UNTIL] = until
        }
    }

    suspend fun clearAppLockAttemptState() {
        context.dataStore.edit { prefs ->
            prefs.remove(APP_LOCK_FAILED_ATTEMPTS)
            prefs.remove(APP_LOCK_LOCKOUT_UNTIL)
        }
    }

    suspend fun setAppLockTimeoutSeconds(value: Int) {
        context.dataStore.edit { it[APP_LOCK_TIMEOUT_SECONDS] = value.coerceAtLeast(0) }
    }

    /**
     * A per-conversation composer draft. Key 0 holds the not-yet-created "new chat" draft; it
     * is intentionally small and never synchronized anywhere.
     */
    suspend fun chatDraft(conversationId: Long?): String =
        context.dataStore.data.first()[chatDraftKey(conversationId)] ?: ""

    suspend fun setChatDraft(conversationId: Long?, text: String) {
        val key = chatDraftKey(conversationId)
        context.dataStore.edit { prefs ->
            if (text.isBlank()) prefs.remove(key)
            else prefs[key] = text.take(MAX_CHAT_DRAFT_CHARS)
        }
    }

    suspend fun clearChatDraft(conversationId: Long?) {
        val key = chatDraftKey(conversationId)
        context.dataStore.edit { prefs -> prefs.remove(key) }
    }

    private fun chatDraftKey(conversationId: Long?): Preferences.Key<String> =
        stringPreferencesKey("chat_draft_${conversationId ?: 0L}")

    companion object {
        private val MAX_ACTIONS = intPreferencesKey("max_actions")
        private val MAX_API_REQUESTS = intPreferencesKey("max_api_requests")
        private val MAX_RUN_SECONDS_KEY = intPreferencesKey("max_run_seconds")
        private val SCREENSHOT_UPLOAD = booleanPreferencesKey("screenshot_upload_enabled")
        private val SCREENSHOT_MODE = stringPreferencesKey("screenshot_mode")
        private val LAST_CONVERSATION_ID = longPreferencesKey("last_conversation_id")
        private val PROMPT_TEMPLATES = stringPreferencesKey("prompt_templates")
        private val HIGH_RISK_APPROVAL = booleanPreferencesKey("high_risk_approval_enabled")
        private val CUSTOM_SYSTEM_PROMPT = stringPreferencesKey("custom_system_prompt")
        private val AGENT_TOOL_MODE = stringPreferencesKey("agent_tool_mode")
        private val LOCAL_OCR_ENABLED = booleanPreferencesKey("local_ocr_enabled")
        private val VOICE_INPUT_MODE = stringPreferencesKey("voice_input_mode")
        private val AUTO_SPEAK_REPLIES = booleanPreferencesKey("auto_speak_replies")
        private val CONTINUOUS_VOICE_ENABLED = booleanPreferencesKey("continuous_voice_enabled")
        private val MEMORY_ENABLED = booleanPreferencesKey("memory_enabled")
        private val THEME_MODE = stringPreferencesKey("theme_mode")
        private val EXECUTION_PROVIDER_ID = longPreferencesKey("execution_provider_id")
        private val FAST_PROVIDER_ID = longPreferencesKey("fast_provider_id")
        private val VERIFICATION_PROVIDER_ID = longPreferencesKey("verification_provider_id")
        private val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        private val APP_LOCK_PIN_HASH = stringPreferencesKey("app_lock_pin_hash")
        private val APP_LOCK_PIN_SALT = stringPreferencesKey("app_lock_pin_salt")
        private val APP_LOCK_DEVICE_CREDENTIAL =
            booleanPreferencesKey("app_lock_device_credential")
        private val APP_LOCK_TIMEOUT_SECONDS = intPreferencesKey("app_lock_timeout_seconds")
        private val APP_LOCK_FAILED_ATTEMPTS = intPreferencesKey("app_lock_failed_attempts")
        private val APP_LOCK_LOCKOUT_UNTIL = longPreferencesKey("app_lock_lockout_until")

        const val DEFAULT_MAX_ACTIONS = 50
        const val DEFAULT_MAX_API_REQUESTS = 60
        const val DEFAULT_MAX_RUN_SECONDS = 600
        const val MIN_RUN_SECONDS = 60
        const val MAX_RUN_SECONDS = 1_800
        const val MAX_SYSTEM_PROMPT_CHARS = 8_000
        const val MAX_CHAT_DRAFT_CHARS = 20_000
        const val DEFAULT_APP_LOCK_TIMEOUT = 30
    }
}


