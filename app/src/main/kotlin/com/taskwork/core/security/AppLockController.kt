package com.taskwork.core.security

import com.taskwork.data.prefs.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class AppLockState(
    /** False until the persisted configuration has been read once. */
    val initialized: Boolean = false,
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val hasPin: Boolean = false,
    val allowDeviceCredential: Boolean = true,
    val timeoutSeconds: Int = AppPreferences.DEFAULT_APP_LOCK_TIMEOUT,
    val failedAttempts: Int = 0,
    val lockoutUntil: Long = 0L,
    val verifying: Boolean = false,
    val error: String? = null
) {
    /** Whole seconds until another PIN can be tried; zero when no lockout is active. */
    fun lockoutRemainingSeconds(now: Long = System.currentTimeMillis()): Int =
        AppLockAttemptPolicy.remainingSeconds(lockoutUntil, now)
}

/**
 * Owns the in-memory lock state and the lifecycle transition rules.
 *
 * Keeping this outside the Activity means a configuration change (rotation, dark-mode
 * recomposition) cannot silently unlock the app, and the same state can be observed by the
 * settings screen without duplicating the PIN logic.
 */
class AppLockController(
    private val preferences: AppPreferences,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val _state = MutableStateFlow(AppLockState())
    val state: StateFlow<AppLockState> = _state

    private var foreground = false
    private var backgroundAt: Long? = null
    private val verificationMutex = Mutex()

    init {
        scope.launch {
            preferences.appLockConfig
                .catch {
                    _state.update {
                        it.copy(initialized = true, error = "无法读取应用锁设置，请重启应用后重试")
                    }
                }
                .collect { config ->
                    val configured = config.enabled && config.hasPin
                    val firstRead = !_state.value.initialized
                    val lockOnFirstRead =
                        firstRead && configured && foreground && backgroundAt == null
                    // A stale deadline is ignored, but the attempt count is kept so the next
                    // wrong PIN continues the escalation instead of starting from five free tries.
                    val activeLockout = config.lockoutUntil.takeIf { it > clock() } ?: 0L
                    _state.update { current ->
                        current.copy(
                            initialized = true,
                            enabled = configured,
                            hasPin = config.hasPin,
                            allowDeviceCredential = config.allowDeviceCredential,
                            timeoutSeconds = config.timeoutSeconds,
                            failedAttempts = config.failedAttempts,
                            lockoutUntil = activeLockout,
                            locked = when {
                                !configured -> false
                                firstRead -> lockOnFirstRead
                                else -> current.locked
                            }
                        )
                    }
                }
        }
    }

    /** Called from Activity.onStart after super.onStart(). */
    fun onActivityStarted() {
        foreground = true
        val current = _state.value
        if (current.initialized && current.enabled) {
            val backgroundedAt = backgroundAt
            val elapsed = backgroundedAt?.let { clock() - it } ?: Long.MAX_VALUE
            val timeoutMillis = current.timeoutSeconds.coerceAtLeast(0) * 1_000L
            if (backgroundedAt == null || elapsed >= timeoutMillis) {
                lock()
            }
        }
        backgroundAt = null
    }

    /** Called from Activity.onStop after super.onStop(). */
    fun onActivityStopped() {
        foreground = false
        val current = _state.value
        if (!current.initialized || !current.enabled) {
            backgroundAt = clock()
            return
        }
        backgroundAt = clock()
        if (current.timeoutSeconds <= 0) lock()
    }

    fun unlock() {
        _state.update {
            it.copy(
                locked = false,
                verifying = false,
                error = null,
                failedAttempts = 0,
                lockoutUntil = 0L
            )
        }
        backgroundAt = null
        scope.launch { runCatching { preferences.clearAppLockAttemptState() } }
    }

    fun showError(message: String) {
        _state.update { it.copy(verifying = false, error = message) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    suspend fun verifyAndUnlock(pin: String): Boolean = verificationMutex.withLock {
        _state.update { it.copy(verifying = true, error = null) }
        val now = clock()
        val remaining = AppLockAttemptPolicy.remainingSeconds(_state.value.lockoutUntil, now)
        if (remaining > 0) {
            _state.update {
                it.copy(
                    verifying = false,
                    error = AppLockAttemptPolicy.retryMessage(remaining)
                )
            }
            return@withLock false
        }
        val valid = runCatching { verifyPin(pin) }.getOrDefault(false)
        if (valid) {
            _state.update {
                it.copy(
                    locked = false,
                    verifying = false,
                    error = null,
                    failedAttempts = 0,
                    lockoutUntil = 0L
                )
            }
            runCatching { preferences.clearAppLockAttemptState() }
            true
        } else {
            val attempts = _state.value.failedAttempts + 1
            val lockoutMillis = AppLockAttemptPolicy.lockoutDurationMillis(attempts)
            val lockoutUntil = if (lockoutMillis > 0L) now + lockoutMillis else 0L
            val lockoutSeconds =
                AppLockAttemptPolicy.remainingSeconds(lockoutUntil, now)
            _state.update {
                it.copy(
                    verifying = false,
                    failedAttempts = attempts,
                    lockoutUntil = lockoutUntil,
                    error = if (lockoutSeconds > 0) {
                        AppLockAttemptPolicy.retryMessage(lockoutSeconds)
                    } else {
                        "PIN 不正确，请重试"
                    }
                )
            }
            runCatching { preferences.setAppLockAttemptState(attempts, lockoutUntil) }
            false
        }
    }

    /** Verifies the current PIN without changing lock state. Used by settings dialogs. */
    suspend fun verifyPin(pin: String): Boolean {
        val hash = preferences.appLockPinHash.first()
        val salt = preferences.appLockPinSalt.first()
        if (hash.isBlank() || salt.isBlank()) return false
        val saltBytes = AppLockPin.decode(salt) ?: return false
        val expected = AppLockPin.decode(hash) ?: return false
        return withContext(Dispatchers.Default) {
            AppLockPin.verify(pin, saltBytes, expected)
        }
    }

    /** Stores a new PIN. The caller must have verified the old one when changing it. */
    suspend fun setPin(newPin: String): Boolean {
        if (!AppLockPin.isValid(newPin)) {
            _state.update { it.copy(error = "PIN 需为 4-8 位数字") }
            return false
        }
        val salt = AppLockPin.newSalt()
        val hash = withContext(Dispatchers.Default) { AppLockPin.hash(newPin, salt) }
        preferences.setAppLockPin(AppLockPin.encode(hash), AppLockPin.encode(salt))
        runCatching { preferences.clearAppLockAttemptState() }
        _state.update {
            it.copy(
                hasPin = true,
                failedAttempts = 0,
                lockoutUntil = 0L,
                error = null
            )
        }
        return true
    }

    suspend fun setEnabled(enabled: Boolean): Boolean {
        if (enabled && !_state.value.hasPin) {
            _state.update { it.copy(error = "请先设置解锁 PIN") }
            return false
        }
        preferences.setAppLockEnabled(enabled)
        if (!enabled) {
            runCatching { preferences.clearAppLockAttemptState() }
            _state.update {
                it.copy(
                    enabled = false,
                    locked = false,
                    error = null,
                    failedAttempts = 0,
                    lockoutUntil = 0L
                )
            }
        }
        return true
    }

    suspend fun setDeviceCredentialEnabled(enabled: Boolean) {
        preferences.setAppLockDeviceCredentialEnabled(enabled)
    }

    suspend fun setTimeoutSeconds(seconds: Int) {
        preferences.setAppLockTimeoutSeconds(seconds)
    }

    private fun lock() {
        if (_state.value.enabled) {
            _state.update { it.copy(locked = true, error = null) }
        }
    }
}
