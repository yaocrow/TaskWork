package com.taskwork

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskwork.core.share.IncomingDocumentBus
import com.taskwork.core.share.IncomingImageBus
import com.taskwork.core.share.IncomingTextShareBus
import com.taskwork.core.ui.components.AnimeBackground
import com.taskwork.core.ui.theme.TaskWorkTheme
import com.taskwork.core.ui.theme.ThemeMode
import com.taskwork.navigation.TaskWorkNavHost
import com.taskwork.ui.safety.ApprovalHost
import com.taskwork.ui.security.AppLockLoadingScreen
import com.taskwork.ui.security.AppLockScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Device keyguard result; an OK result is the only way this path unlocks the app. */
    private val deviceCredentialLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val controller = (application as TaskWorkApplication).container.appLockController
        if (result.resultCode == RESULT_OK) controller.unlock()
        else controller.clearError()
    }

    /** Incremented by launcher shortcuts, the widget and the Quick Settings tile. */
    private val newChatRequests = MutableStateFlow(0)

    /** "继续上次" asks for the regular chat destination, which restores the last conversation. */
    private val continueChatRequests = MutableStateFlow(0)

    /** A scheduled-task result notification asks for a specific conversation. */
    private val openConversationRequests = MutableStateFlow(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        requestNotificationPermissionIfNeeded()
        val app = application as TaskWorkApplication
        val deviceCredentialAvailable =
            getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        if (savedInstanceState == null) {
            captureIncomingShare(intent)
            if (wantsNewChat(intent)) newChatRequests.value += 1
            if (wantsContinueChat(intent)) continueChatRequests.value += 1
            requestedConversation(intent)?.let(::requestOpenConversation)
        }
        setContent {
            val requestCount by newChatRequests.collectAsStateWithLifecycle()
            val continueCount by continueChatRequests.collectAsStateWithLifecycle()
            val conversationId by openConversationRequests.collectAsStateWithLifecycle()
            val themeMode by app.container.preferences.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val lockState by app.container.appLockController.state
                .collectAsStateWithLifecycle()
            // While application lock is on, keep chat content out of screenshots and the
            // recents thumbnail, both of which would otherwise expose the exact messages
            // the lock is meant to hide.
            LaunchedEffect(lockState.enabled) {
                if (lockState.enabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            val scope = rememberCoroutineScope()
            TaskWorkTheme(themeMode = themeMode) {
                AnimeBackground {
                    Box(Modifier.fillMaxSize()) {
                        // Keep the navigation back stack alive while locked, but remove the
                        // hidden app's semantics so TalkBack cannot read it behind the gate.
                        val hideContent = !lockState.initialized || lockState.locked
                        Box(
                            Modifier
                                .fillMaxSize()
                                .then(
                                    if (hideContent) Modifier.clearAndSetSemantics { }
                                    else Modifier
                                )
                        ) {
                            TaskWorkNavHost(
                                newChatRequest = requestCount,
                                continueChatRequest = continueCount,
                                openConversationRequest = conversationId
                            )
                        }
                        if (!lockState.initialized) {
                            AppLockLoadingScreen()
                        } else if (lockState.locked) {
                            // The navigation host stays composed underneath so unlocking
                            // returns to the same screen and conversation. The opaque lock
                            // surface owns all touch, focus and back handling until unlock.
                            BackHandler(enabled = true) { }
                            AppLockScreen(
                                state = lockState,
                                deviceCredentialAvailable = deviceCredentialAvailable,
                                databaseEncrypted = app.container.databaseEncryptionEnabled,
                                onUnlock = { pin ->
                                    scope.launch {
                                        app.container.appLockController.verifyAndUnlock(pin)
                                    }
                                },
                                onDeviceCredential = ::requestDeviceCredential,
                                onClearError = app.container.appLockController::clearError
                            )
                        } else {
                            // High-risk actions block here until a human answers.
                            ApprovalHost()
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as TaskWorkApplication).container.appLockController.onActivityStarted()
    }

    override fun onStop() {
        super.onStop()
        (application as TaskWorkApplication).container.appLockController.onActivityStopped()
    }

    /**
     * Shows the system keyguard credential UI. This is intentionally the platform
     * KeyguardManager route rather than a custom biometric dialog: it works with the
     * device PIN/pattern/password and any enrolled biometric, needs no extra dependency,
     * and cannot be spoofed by an overlay in this app.
     */
    private fun requestDeviceCredential() {
        val controller = (application as TaskWorkApplication).container.appLockController
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isDeviceSecure) {
            controller.showError("设备尚未设置安全锁屏，请先设置系统 PIN 或密码")
            return
        }
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            "解锁 TaskWork",
            "验证设备锁屏后进入应用"
        )
        if (intent == null) {
            controller.showError("无法打开设备验证，请使用应用锁 PIN")
            return
        }
        runCatching { deviceCredentialLauncher.launch(intent) }
            .onFailure { controller.showError("无法打开设备验证：${it.message ?: "未知错误"}") }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureIncomingShare(intent)
        if (wantsNewChat(intent)) newChatRequests.value += 1
        if (wantsContinueChat(intent)) continueChatRequests.value += 1
        requestedConversation(intent)?.let(::requestOpenConversation)
    }

    /**
     * A StateFlow cannot re-emit an unchanged value. Alternating the sign keeps repeated taps
     * on the same notification as distinct navigation requests; the NavHost reads the absolute
     * value.
     */
    private fun requestOpenConversation(id: Long) {
        openConversationRequests.value =
            if (openConversationRequests.value == id) -id else id
    }

    private fun wantsNewChat(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        return data.scheme == "taskwork" &&
            data.host == "chat" &&
            data.getQueryParameter("new") == "1"
    }

    private fun wantsContinueChat(intent: Intent?): Boolean {
        val data = intent?.data ?: return false
        return data.scheme == "taskwork" &&
            data.host == "chat" &&
            data.getQueryParameter("continue") == "1"
    }

    private fun requestedConversation(intent: Intent?): Long? {
        val data = intent?.data ?: return null
        if (data.scheme != "taskwork" || data.host != "chat") return null
        return data.getQueryParameter("conversationId")
            ?.toLongOrNull()
            ?.takeIf { it > 0 }
    }

    /**
     * Converts ACTION_SEND text, an image, or a supported document into composer content; no
     * automatic model request. An image or document URI is kept process-local until the chat
     * screen consumes it.
     */
    private fun captureIncomingShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val type = intent.type.orEmpty()
        if (type.startsWith("text/", ignoreCase = true)) {
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            val subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()
            IncomingTextShareBus.submit(text, subject)
            return
        }
        val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            ?: intent.data
            ?: return
        if (type.startsWith("image/", ignoreCase = true)) {
            val caption = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            IncomingImageBus.submit(stream, caption)
        } else {
            IncomingDocumentBus.submit(stream, type)
        }
    }

    /**
     * Android 13+ hides the foreground-service notification without this runtime grant.
     * The task itself still runs, but the user would lose the always-available stop button,
     * so ask once when the app opens.
     */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
    }

    private companion object {
        const val REQUEST_NOTIFICATIONS = 41
    }
}
