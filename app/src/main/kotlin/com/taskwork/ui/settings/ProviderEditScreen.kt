package com.taskwork.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavBackStackEntry
import com.taskwork.ai.model.ProviderProtocol
import com.taskwork.ai.model.ProviderType
import com.taskwork.core.di.appContainer
import com.taskwork.core.ui.SecureScreen
import com.taskwork.core.ui.components.GradientButton
import com.taskwork.core.ui.components.TaskWorkTopBar
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderEditScreen(
    onDone: () -> Unit
) {
    SecureScreen()
    val context = LocalContext.current
    val owner = LocalViewModelStoreOwner.current as NavBackStackEntry
    val providerId = owner.arguments?.getLong("id") ?: 0L
    val presetName = owner.arguments?.getString("preset").orEmpty()
    val preset = presetName.takeIf { it.isNotBlank() }?.let { ProviderType.fromName(it) }

    val factory = viewModelFactory {
        initializer {
            val container = context.appContainer()
            ProviderEditViewModel(
                providerId = providerId,
                preset = preset,
                repository = container.providerRepository,
                providerFactory = container.providerFactory,
                modelDiscovery = container.modelDiscovery
            )
        }
    }
    val viewModel: ProviderEditViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved) {
        if (state.saved) onDone()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TaskWorkTopBar(
            title = when {
                providerId == 0L && preset != null -> "添加 ${state.type.displayName}"
                providerId == 0L -> "添加 Provider"
                state.isDefault -> "编辑 Provider（默认）"
                else -> "编辑 Provider"
            },
            subtitle = "API Key 只保存在本机，此页禁止系统截屏",
            horizontalPadding = 0.dp,
            onBack = onDone
        )

        Text("厂商预设", style = MaterialTheme.typography.titleMedium)
        TypeSelector(state.type) { t -> viewModel.selectType(t) }

        Text(
            state.type.note.ifEmpty { state.protocol.note },
            color = InkSecondary,
            style = MaterialTheme.typography.bodySmall
        )

        Text("协议", style = MaterialTheme.typography.titleMedium)
        ProtocolSelector(state.protocol) { p -> viewModel.selectProtocol(p) }
        Text(
            state.protocol.note,
            color = InkSecondary,
            style = MaterialTheme.typography.bodySmall
        )

        TextField(state.name, "名称") { v -> viewModel.update { it.copy(name = v) } }

        TextField(state.baseUrl, "接口地址 Base URL") { v ->
            viewModel.update { it.copy(baseUrl = v) }
        }

        if (state.baseUrl.trim().startsWith("http://", ignoreCase = true)) {
            Text(
                "这个地址使用明文 HTTP，API Key、题目截图和作答内容可能被同一网络中的其他人截获。" +
                    "只建议连接本机或可信局域网服务。",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.weight(1f)) {
                TextField(state.modelName, "模型名称") { v ->
                    viewModel.update { it.copy(modelName = v) }
                }
            }
            TextButton(
                onClick = { viewModel.fetchModels() },
                enabled = !state.isFetchingModels
            ) {
                Text(if (state.isFetchingModels) "拉取中…" else "获取模型")
            }
        }

        state.modelFetchError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        if (state.models.isNotEmpty()) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }) {
                    Text("选择已发现模型（${state.models.size}）")
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    modifier = Modifier.heightIn(max = 420.dp)
                ) {
                    state.models.take(300).forEach { model ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    model,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace
                                )
                            },
                            onClick = {
                                viewModel.update { it.copy(modelName = model) }
                                expanded = false
                            }
                        )
                    }
                    if (state.models.size > 300) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("仅显示前 300 个，共 ${state.models.size} 个") },
                            onClick = { expanded = false }
                        )
                    }
                }
            }
        }

        OutlinedTextField(
            value = state.apiKey,
            onValueChange = { v -> viewModel.update { it.copy(apiKey = v) } },
            label = {
                Text(
                    when {
                        !state.requiresApiKey -> "API Key（本地服务可留空）"
                        providerId == 0L -> "API Key"
                        else -> "API Key（留空则保持不变）"
                    }
                )
            },
            modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true
        )

        Text("高级：自定义请求头", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = state.customHeadersText,
            onValueChange = { v -> viewModel.update { it.copy(customHeadersText = v) } },
            label = { Text("每行一个，例如 X-Title: TaskWork") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 5
        )
        Text(
            "可用于 OpenRouter 的 HTTP-Referer/X-Title、企业网关的额外鉴权头等。Host、Content-Length 等传输头会被忽略。",
            style = MaterialTheme.typography.bodySmall,
            color = InkSecondary
        )

        Text(
            "模型能力",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 4.dp)
        )

        SwitchRow("支持图片输入 Vision", state.supportsVision) { v ->
            viewModel.update { it.copy(supportsVision = v) }
        }
        SwitchRow("支持工具调用 Tool Calling", state.supportsToolCalling) { v ->
            viewModel.update { it.copy(supportsToolCalling = v) }
        }
        SwitchRow("支持结构化输出", state.supportsStructuredOutput) { v ->
            viewModel.update { it.copy(supportsStructuredOutput = v) }
        }
        SwitchRow("支持流式输出", state.supportsStreaming) { v ->
            viewModel.update { it.copy(supportsStreaming = v) }
        }

        OutlinedTextField(
            value = state.contextWindow,
            onValueChange = { v -> viewModel.update { it.copy(contextWindow = v) } },
            label = { Text("上下文窗口（可选，整数）") },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true
        )

        OutlinedTextField(
            value = state.maxImageSize,
            onValueChange = { v -> viewModel.update { it.copy(maxImageSize = v) } },
            label = { Text("最大图片尺寸（可选，整数）") },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true
        )

        state.testMessage?.let { message ->
            Text(
                text = buildString {
                    append(message)
                    state.latencyMs?.let { append(" · 耗时 ${it} ms") }
                },
                color = if (state.testOk == true) MintGreen else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        state.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium)
        }

        GradientButton(
            text = if (state.isTesting) "测试中…" else "测试连接",
            enabled = !state.isTesting && !state.isSaving
        ) { viewModel.testConnection() }

        GradientButton(
            text = if (state.isSaving) "保存中…" else "保存",
            enabled = !state.isSaving
        ) { viewModel.save() }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun TextField(
    value: String,
    label: String,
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
private fun TypeSelector(selected: ProviderType, onSelect: (ProviderType) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedTextField(
            value = selected.displayName,
            onValueChange = {},
            readOnly = true,
            label = { Text("厂商 / 预设") },
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true }
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 480.dp)
        ) {
            ProviderType.grouped().forEach { (group, types) ->
                Text(
                    group,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                types.forEach { type ->
                    DropdownMenuItem(
                        text = { Text(type.displayName) },
                        onClick = {
                            onSelect(type)
                            expanded = false
                        }
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun ProtocolSelector(selected: ProviderProtocol, onSelect: (ProviderProtocol) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedTextField(
            value = selected.displayName,
            onValueChange = {},
            readOnly = true,
            label = { Text("协议") },
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true }
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ProviderProtocol.entries.forEach { protocol ->
                DropdownMenuItem(
                    text = { Text(protocol.displayName) },
                    onClick = {
                        onSelect(protocol)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
