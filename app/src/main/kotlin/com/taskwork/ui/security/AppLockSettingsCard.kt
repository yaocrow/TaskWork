package com.taskwork.ui.security

import com.taskwork.core.ui.components.PopChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Password
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskwork.core.security.AppLockController
import com.taskwork.core.security.AppLockPin
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen
import kotlinx.coroutines.launch

private enum class AppLockDialog { SET_PIN, CHANGE_PIN, DISABLE }

private data class AppLockTimeoutOption(val seconds: Int, val label: String)

private val timeoutOptions = listOf(
    AppLockTimeoutOption(0, "立即"),
    AppLockTimeoutOption(30, "30 秒"),
    AppLockTimeoutOption(60, "1 分钟"),
    AppLockTimeoutOption(300, "5 分钟")
)

@Composable
fun AppLockSettingsCard(
    controller: AppLockController,
    deviceCredentialAvailable: Boolean,
    databaseEncrypted: Boolean,
    modifier: Modifier = Modifier
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<AppLockDialog?>(null) }

    SakuraCard(modifier = modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("应用锁", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (state.enabled) "离开应用后按设定时间自动锁定" else "关闭时任何人拿到手机都能直接打开",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }
            Switch(
                checked = state.enabled,
                onCheckedChange = { wantEnabled ->
                    if (!wantEnabled) {
                        dialog = AppLockDialog.DISABLE
                    } else if (!state.hasPin) {
                        dialog = AppLockDialog.SET_PIN
                    } else {
                        // Already has a PIN: enable without forcing a re-entry.
                        scope.launch { controller.setEnabled(true) }
                    }
                }
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text(
                if (state.hasPin) "PIN 已设置，可随时修改" else "尚未设置 PIN",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { dialog = AppLockDialog.CHANGE_PIN }, enabled = state.hasPin) {
                Text("修改 PIN")
            }
        }
        Text(
            "连续输错 5 次会临时锁定；之后每次失败，等待时间都会延长，最多 30 分钟。",
            style = MaterialTheme.typography.bodySmall,
            color = InkSecondary
        )

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("允许设备锁屏验证", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (deviceCredentialAvailable) {
                        "使用系统 PIN / 图案 / 密码或生物识别解锁"
                    } else {
                        "设备尚未设置安全锁屏，暂时不可用"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
            Switch(
                checked = state.allowDeviceCredential && deviceCredentialAvailable,
                enabled = state.hasPin && deviceCredentialAvailable,
                onCheckedChange = { allowed ->
                    scope.launch { controller.setDeviceCredentialEnabled(allowed) }
                }
            )
        }

        Spacer(Modifier.height(8.dp))
        Text("自动锁定", style = MaterialTheme.typography.bodyLarge)
        Text(
            "从离开应用到需要重新解锁之间的宽限时间。图片选择器、系统分享等外部页面也会计时。",
            style = MaterialTheme.typography.bodySmall,
            color = InkSecondary
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            timeoutOptions.forEach { option ->
                PopChip(
                    selected = state.timeoutSeconds == option.seconds,
                    onClick = { scope.launch { controller.setTimeoutSeconds(option.seconds) } },
                    label = { Text(option.label) }
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillBadge(
                if (databaseEncrypted) "SQLCipher 数据库加密" else "数据库加密未生效",
                if (databaseEncrypted) MintGreen else CoralRed
            )
            Spacer(Modifier.size(8.dp))
            Text(
                if (databaseEncrypted) {
                    "聊天与任务数据以密文落盘，密钥由 Android Keystore 保护"
                } else {
                    "本次启动未能迁移明文数据库，原数据已保留，请重启重试"
                },
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
        }
        state.error?.let { message ->
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, color = CoralRed)
        }
    }

    dialog?.let { which ->
        AppLockPinDialog(
            mode = which,
            onDismiss = { dialog = null },
            onSubmit = { currentPin, newPin ->
                scope.launch {
                    when (which) {
                        AppLockDialog.SET_PIN -> {
                            if (!controller.setPin(newPin)) return@launch
                            controller.setEnabled(true)
                        }
                        AppLockDialog.CHANGE_PIN -> {
                            if (state.hasPin && !controller.verifyPin(currentPin)) {
                                controller.showError("当前 PIN 不正确")
                                return@launch
                            }
                            controller.setPin(newPin)
                        }
                        AppLockDialog.DISABLE -> {
                            if (!controller.verifyPin(currentPin)) {
                                controller.showError("当前 PIN 不正确，应用锁未关闭")
                                return@launch
                            }
                            controller.setEnabled(false)
                        }
                    }
                    dialog = null
                }
            }
        )
    }
}

@Composable
private fun AppLockPinDialog(
    mode: AppLockDialog,
    onDismiss: () -> Unit,
    onSubmit: (currentPin: String, newPin: String) -> Unit
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    val needsCurrent = mode == AppLockDialog.CHANGE_PIN || mode == AppLockDialog.DISABLE
    val needsNew = mode != AppLockDialog.DISABLE
    val title = when (mode) {
        AppLockDialog.SET_PIN -> "设置应用锁 PIN"
        AppLockDialog.CHANGE_PIN -> "修改应用锁 PIN"
        AppLockDialog.DISABLE -> "关闭应用锁"
    }
    val confirmLabel = when (mode) {
        AppLockDialog.SET_PIN -> "开启应用锁"
        AppLockDialog.CHANGE_PIN -> "保存新 PIN"
        AppLockDialog.DISABLE -> "验证并关闭"
    }

    fun submit() {
        localError = when {
            needsCurrent && !AppLockPin.isValid(currentPin) -> "请输入当前 4-8 位数字 PIN"
            needsNew && !AppLockPin.isValid(newPin) -> "新 PIN 需为 4-8 位数字"
            needsNew && newPin != confirmPin -> "两次输入的新 PIN 不一致"
            else -> null
        }
        if (localError == null) onSubmit(currentPin, newPin)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    when (mode) {
                        AppLockDialog.SET_PIN -> "PIN 只保存在本机，用于阻止他人直接打开聊天记录。"
                        AppLockDialog.CHANGE_PIN -> "先验证当前 PIN，再设置一个新的 4-8 位数字 PIN。"
                        AppLockDialog.DISABLE -> "验证当前 PIN 后关闭应用锁；数据库加密不受影响。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(10.dp))
                if (needsCurrent) {
                    PinField("当前 PIN", currentPin) { currentPin = it }
                }
                if (needsNew) {
                    PinField(if (needsCurrent) "新 PIN" else "PIN", newPin) { newPin = it }
                    Spacer(Modifier.height(8.dp))
                    PinField("再次输入", confirmPin) { confirmPin = it }
                }
                localError?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(message, style = MaterialTheme.typography.bodySmall, color = CoralRed)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun PinField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { next ->
            if (next.length <= AppLockPin.MAX_LENGTH && next.all { it in '0'..'9' }) onChange(next)
        },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        leadingIcon = { Icon(Icons.Filled.Password, contentDescription = null) },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.NumberPassword,
            imeAction = ImeAction.Next
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
