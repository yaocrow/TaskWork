package com.taskwork.ui.security

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.taskwork.core.security.AppLockAttemptPolicy
import com.taskwork.core.security.AppLockState
import com.taskwork.core.ui.components.GradientButton
import com.taskwork.core.ui.components.MascotAvatar
import com.taskwork.core.ui.theme.CreamBackground
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import kotlinx.coroutines.delay

/**
 * Full-screen lock surface. It is deliberately opaque and placed above the navigation host
 * so the chat UI keeps its back stack while it is hidden, but the lock screen owns every
 * touch, focus request and back press until the PIN or the system credential succeeds.
 */
@Composable
fun AppLockScreen(
    state: AppLockState,
    deviceCredentialAvailable: Boolean,
    databaseEncrypted: Boolean,
    onUnlock: (String) -> Unit,
    onDeviceCredential: () -> Unit,
    onClearError: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lockoutSeconds = state.lockoutRemainingSeconds(nowMillis)
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(state.lockoutUntil) {
        val until = state.lockoutUntil
        nowMillis = System.currentTimeMillis()
        if (until > 0L) {
            while (until > System.currentTimeMillis()) {
                delay(1_000)
                nowMillis = System.currentTimeMillis()
            }
            nowMillis = System.currentTimeMillis()
            // The controller keeps the expired deadline until the next attempt; drop its old
            // "try again in..." message as soon as the countdown reaches zero.
            onClearError()
        }
    }
    LaunchedEffect(lockoutSeconds, state.verifying) {
        if (lockoutSeconds == 0 && !state.verifying) focusRequester.requestFocus()
    }

    fun submit() {
        if (pin.length < 4 || state.verifying || lockoutSeconds > 0) return
        onUnlock(pin)
        pin = ""
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = CreamBackground
    ) {
        Box(Modifier.fillMaxSize()) {
            // An invisible tap target behind the PIN card consumes every tap on empty space,
            // so buttons in the still-composed nav host underneath can never be reached.
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { }
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp, vertical = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
            MascotAvatar(size = 96.dp)
            Spacer(Modifier.height(18.dp))
            Text(
                "TaskWork 已锁定",
                style = MaterialTheme.typography.headlineSmall,
                color = InkPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (databaseEncrypted) {
                    "聊天记录与本地资料已加密保存。输入应用锁 PIN 继续。"
                } else {
                    "应用锁已开启。输入应用锁 PIN 继续。"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = InkSecondary,
                textAlign = TextAlign.Center
            )
            if (!databaseEncrypted) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "本次启动数据库加密未生效，聊天数据可能仍以明文保存；请重启应用重试。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(26.dp))

            OutlinedTextField(
                value = pin,
                onValueChange = { value ->
                    if (value.length <= 8 && value.all { it in '0'..'9' }) {
                        pin = value
                        if (state.error != null) onClearError()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                label = { Text("应用锁 PIN") },
                placeholder = { Text("4-8 位数字") },
                singleLine = true,
                enabled = !state.verifying && lockoutSeconds == 0,
                isError = state.error != null || lockoutSeconds > 0,
                visualTransformation = PasswordVisualTransformation(),
                leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submit() })
            )
            if (lockoutSeconds > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    AppLockAttemptPolicy.retryMessage(lockoutSeconds),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                state.error?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            GradientButton(
                text = when {
                    state.verifying -> "验证中…"
                    lockoutSeconds > 0 -> "锁定中"
                    else -> "解锁"
                },
                enabled = pin.length >= 4 && !state.verifying && lockoutSeconds == 0,
                modifier = Modifier.fillMaxWidth(),
                onClick = { submit() }
            )
            Spacer(Modifier.height(12.dp))
            if (state.allowDeviceCredential) {
                if (deviceCredentialAvailable) {
                    OutlinedButton(
                        onClick = onDeviceCredential,
                        enabled = !state.verifying,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Fingerprint, contentDescription = null)
                        Spacer(Modifier.size(8.dp))
                        Text("用设备锁屏验证")
                    }
                } else {
                    Text(
                        "设备尚未设置锁屏，当前只能使用应用锁 PIN。",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.height(30.dp))
            Text(
                "PIN 仅以加盐哈希保存在本机，不会上传，也不会写进备份。" +
                    "连续输错 5 次会临时锁定，等待时间逐次延长；忘记 PIN 时，" +
                    "只能清除应用数据重新开始。",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            )
        }
        }
    }
}

@Composable
fun AppLockLoadingScreen() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = CreamBackground
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MascotAvatar(size = 80.dp)
                Spacer(Modifier.height(14.dp))
                CircularProgressIndicator()
                Spacer(Modifier.height(10.dp))
                Text("正在读取安全设置…", color = InkSecondary)
            }
        }
    }
}
