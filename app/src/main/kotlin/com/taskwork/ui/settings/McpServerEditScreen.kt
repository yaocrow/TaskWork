package com.taskwork.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavBackStackEntry
import com.taskwork.core.di.appContainer
import com.taskwork.core.ui.SecureScreen
import com.taskwork.core.ui.components.GradientButton
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.TaskWorkTopBar
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen

@Composable
fun McpServerEditScreen(
    onDone: () -> Unit
) {
    SecureScreen()
    val context = LocalContext.current
    val owner = LocalViewModelStoreOwner.current as NavBackStackEntry
    val serverId = owner.arguments?.getLong("id") ?: 0L
    val templateKey = owner.arguments?.getString("template").orEmpty()

    val factory = viewModelFactory {
        initializer {
            val container = context.appContainer()
            McpServerEditViewModel(
                serverId = serverId,
                templateKey = templateKey,
                repository = container.mcpServerRepository,
                registry = container.mcpToolRegistry,
                connections = container.mcpConnectionManager
            )
        }
    }
    val viewModel: McpServerEditViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(state.saved) {
        if (state.saved) onDone()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TaskWorkTopBar(
            title = when {
                serverId != 0L -> "编辑 MCP 插件"
                templateKey.isNotBlank() -> "添加 MCP 插件"
                else -> "自定义 MCP 服务器"
            },
            subtitle = "远程 Streamable HTTP · 插件结果按不可信数据处理",
            horizontalPadding = 0.dp,
            onBack = onDone
        )

        if (state.loading) {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("正在读取配置…", modifier = Modifier.weight(1f))
                }
            }
        }

        state.templateNote.takeIf { it.isNotBlank() }?.let { note ->
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PillBadge("未验证模板", HoneyAmber)
                    Spacer(Modifier.width(8.dp))
                    Text("端点可编辑", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                }
                Spacer(Modifier.height(6.dp))
                Text(note, style = MaterialTheme.typography.bodySmall, color = InkSecondary)
            }
        }

        SakuraCard {
            Text("基本信息", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            McpField(
                label = "显示名称",
                value = state.displayName,
                onChange = { value -> viewModel.update { it.copy(displayName = value) } }
            )
            McpField(
                label = "服务器标识（工具名前缀）",
                value = state.name,
                onChange = { value -> viewModel.update { it.copy(name = value) } }
            )
            Text(
                "工具会以 mcp__${state.name.ifBlank { "server" }}__tool 的形式暴露给模型，不能覆盖手机动作。",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
            Spacer(Modifier.height(8.dp))
            McpField(
                label = "HTTPS 端点",
                value = state.endpointUrl,
                onChange = { value -> viewModel.update { it.copy(endpointUrl = value) } }
            )
            Text(
                "只允许公网 https://；拒绝本机、局域网、链路本地/云元数据地址、URL 账号密码和 # 片段。",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
        }

        SakuraCard {
            Text("连接与权限", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            SwitchRow("启用服务器", state.enabled) { checked ->
                viewModel.update { it.copy(enabled = checked) }
            }
            SwitchRow("只读模式（隐藏写工具）", state.readOnly) { checked ->
                viewModel.update { it.copy(readOnly = checked) }
            }
            SwitchRow("写操作执行前人工确认", state.requireConfirmation) { checked ->
                viewModel.update { it.copy(requireConfirmation = checked) }
            }
            Text(
                "只读模式下，工具名带有 create/update/delete/send 等写语义的插件不会暴露给模型。" +
                    "删除、转账、付款等破坏性操作永远需要人工确认。",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.timeoutSeconds,
                    onValueChange = { value -> viewModel.update { it.copy(timeoutSeconds = value.filter(Char::isDigit)) } },
                    label = { Text("超时（秒）") },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Number
                    ),
                    singleLine = true
                )
                OutlinedTextField(
                    value = state.maxResponseKb,
                    onValueChange = { value -> viewModel.update { it.copy(maxResponseKb = value.filter(Char::isDigit)) } },
                    label = { Text("结果上限（KB）") },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Number
                    ),
                    singleLine = true
                )
            }
        }

        SakuraCard {
            Text("鉴权头", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            if (state.hasStoredHeaders) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PillBadge("已保存鉴权头", MintGreen)
                    Spacer(Modifier.width(8.dp))
                    Text("不会在界面回显明文", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                }
                Spacer(Modifier.height(6.dp))
            }
            OutlinedTextField(
                value = state.headersText,
                onValueChange = { value ->
                    viewModel.update { it.copy(headersText = value, clearStoredHeaders = false) }
                },
                label = { Text("每行一个 Name: value") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 7,
                singleLine = false,
                placeholder = { Text("Authorization: Bearer ...") }
            )
            Text(
                if (state.id == 0L) {
                    "密钥会用 Android Keystore 加密后保存到本地。没有鉴权头可以留空。"
                } else {
                    "留空保留已保存的鉴权头；输入新值会整体替换。密钥不会写入日志。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
            if (state.hasStoredHeaders) {
                SwitchRow("清除已保存的鉴权头", state.clearStoredHeaders) { checked ->
                    viewModel.update {
                        it.copy(clearStoredHeaders = checked, headersText = if (checked) "" else it.headersText)
                    }
                }
            }
        }

        SakuraCard {
            Text("工具白名单", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            SwitchRow("允许服务器声明的全部工具", state.allowAllTools) { checked ->
                viewModel.update { it.copy(allowAllTools = checked) }
            }
            if (!state.allowAllTools) {
                OutlinedTextField(
                    value = state.allowedToolsText,
                    onValueChange = { value -> viewModel.update { it.copy(allowedToolsText = value) } },
                    label = { Text("允许的工具（逗号或换行分隔）") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 6,
                    singleLine = false
                )
            }
            Text(
                "无论白名单如何设置，单服务器最多暴露 8 个工具，全部服务器合计最多 24 个。",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
        }

        SakuraCard {
            Text("连接测试与工具发现", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "测试不会保存配置。首次启用或任务开始时会拉取一次 tools/list，之后复用已缓存的工具目录和连接，" +
                    "避免每一步都重新握手。",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(
                    onClick = viewModel::testConnection,
                    enabled = !state.busy
                ) {
                    Text(if (state.isTesting) "测试中…" else "测试连接")
                }
                TextButton(
                    onClick = viewModel::refreshTools,
                    enabled = !state.busy
                ) {
                    Text(if (state.isRefreshing) "刷新中…" else "保存并刷新工具")
                }
            }
            if (state.testMessage.isNotBlank()) {
                Text(
                    buildString {
                        append(state.testMessage)
                        state.latencyMs?.let { append(" · 耗时 ${it} ms") }
                    },
                    color = if (state.testOk == true) MintGreen else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            state.message?.let { message ->
                Spacer(Modifier.height(4.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium)
            }
            state.visibleTools.takeIf { it.isNotEmpty() }?.let { tools ->
                Spacer(Modifier.height(10.dp))
                Text("工具预览（${tools.size}）", style = MaterialTheme.typography.labelLarge)
                tools.take(8).forEach { tool ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(tool.remoteName, style = MaterialTheme.typography.bodyMedium)
                            tool.description.takeIf { it.isNotBlank() }?.let { description ->
                                Text(
                                    description.take(100),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSecondary,
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                        PillBadge(
                            if (tool.looksReadOnly) "只读" else "需确认",
                            if (tool.looksReadOnly) MintGreen else CoralRed
                        )
                    }
                }
            }
        }

        state.error?.let { error ->
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        GradientButton(
            text = if (state.isSaving) "保存中…" else "保存配置",
            enabled = !state.busy
        ) { viewModel.save() }

        if (state.id != 0L) {
            TextButton(
                onClick = { confirmDelete = true },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Delete, contentDescription = null, tint = CoralRed)
                Spacer(Modifier.width(6.dp))
                Text("删除此 MCP 服务器", color = CoralRed)
            }
        }

        Spacer(Modifier.height(16.dp))
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除 MCP 服务器") },
            text = { Text("删除后会释放连接并清除本地鉴权头，确定继续吗？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete()
                }) { Text("删除", color = CoralRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun McpField(
    label: String,
    value: String,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}