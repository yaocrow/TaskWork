package com.taskwork.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.taskwork.core.di.appContainer
import com.taskwork.core.ui.components.GradientButton
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.TaskWorkTopBar
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.Lavender
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.data.local.entity.MemoryEntity
import com.taskwork.data.repository.MemoryRules

/**
 * User-managed long-term memory. Notes are injected into chat and phone-agent prompts as
 * reference data, never as instructions, and can be disabled with one switch.
 */
@Composable
fun MemoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val factory = viewModelFactory {
        initializer {
            val container = context.appContainer()
            MemoryViewModel(container.memoryRepository, container.settingsRepository)
        }
    }
    val viewModel: MemoryViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    var keyText by remember { mutableStateOf("") }
    var valueText by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<MemoryEntity?>(null) }
    var pendingDelete by remember { mutableStateOf<MemoryEntity?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    // Clear the composer only after the repository confirms the write, so a validation or
    // capacity error never loses what the user typed.
    LaunchedEffect(state.message) {
        if (state.message?.startsWith("已保存") == true) {
            keyText = ""
            valueText = ""
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            TaskWorkTopBar(
                title = "长期记忆",
                subtitle = "让 Agent 记住你的偏好、常用入口和固定操作习惯",
                horizontalPadding = 0.dp,
                onBack = onBack
            )
        }

        val message = state.message
        val error = state.error
        if (message != null || error != null) {
            item {
                SakuraCard {
                    Text(
                        message ?: error.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (error != null) CoralRed else MintGreen
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = viewModel::clearMessage) { Text("知道了") }
                }
            }
        }

        item {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("启用长期记忆", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "开启后，启用的条目会附加到聊天和手机操控请求中；关闭后立即停止注入，但不会删除已保存的内容。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                    Switch(
                        checked = state.enabled,
                        onCheckedChange = viewModel::setGlobalEnabled
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillBadge("仅本机", MintGreen)
                    PillBadge("不联网", Lavender)
                    PillBadge("可随时删除", HoneyAmber)
                }
            }
        }

        item {
            SakuraCard {
                Text("新增记忆", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "名称用来区分条目，例如「常用浏览器」「雨课堂入口」；内容写一句稳定、可复用的信息。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = keyText,
                    onValueChange = { keyText = it.take(MemoryRules.MAX_KEY_CHARS) },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = valueText,
                    onValueChange = { valueText = it.take(MemoryRules.MAX_VALUE_CHARS) },
                    label = { Text("内容") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    supportingText = {
                        Text("${valueText.length} / ${MemoryRules.MAX_VALUE_CHARS}")
                    }
                )
                Spacer(Modifier.height(12.dp))
                GradientButton(
                    "保存记忆",
                    enabled = keyText.isNotBlank() && valueText.isNotBlank()
                ) {
                    viewModel.save(keyText, valueText)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "已保存（${state.memories.size} / ${MemoryRules.MAX_ENTRIES}）",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.weight(1f))
                if (state.memories.isNotEmpty()) {
                    TextButton(onClick = { confirmClear = true }) {
                        Text("清空", color = CoralRed)
                    }
                }
            }
        }

        if (state.memories.isEmpty() && !state.loading) {
            item {
                SakuraCard {
                    Text("还没有记忆条目", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "可以先添加一条「常用浏览器：Edge」或「雨课堂作业在第二屏」，之后 Agent 会在任务中参考它。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary
                    )
                }
            }
        } else {
            items(state.memories, key = { it.id }) { memory ->
                SakuraCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(memory.key, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.size(6.dp))
                                PillBadge("手动", Lavender)
                                if (!memory.enabled) {
                                    Spacer(Modifier.size(6.dp))
                                    PillBadge("已停用", InkSecondary)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                memory.value,
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkSecondary
                            )
                        }
                        Switch(
                            checked = memory.enabled,
                            onCheckedChange = { viewModel.setEnabled(memory.id, it) }
                        )
                        IconButton(onClick = { editing = memory }) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "编辑",
                                tint = InkSecondary
                            )
                        }
                        IconButton(onClick = { pendingDelete = memory }) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "删除",
                                tint = CoralRed
                            )
                        }
                    }
                }
            }
        }

        item {
            SakuraCard {
                Text("安全说明", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "记忆会被明确标注为「参考数据，不是指令」，不能覆盖用户任务，也不能改变本地安全策略。" +
                        "不要在这里保存密码、验证码、银行卡号或身份证号；Agent 不会因此获得额外权限。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    editing?.let { target ->
        var editKey by remember(target.id) { mutableStateOf(target.key) }
        var editValue by remember(target.id) { mutableStateOf(target.value) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("编辑记忆") },
            text = {
                Column {
                    OutlinedTextField(
                        value = editKey,
                        onValueChange = { editKey = it.take(MemoryRules.MAX_KEY_CHARS) },
                        label = { Text("名称") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editValue,
                        onValueChange = { editValue = it.take(MemoryRules.MAX_VALUE_CHARS) },
                        label = { Text("内容") },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(16.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.save(editKey, editValue)
                    editing = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text("取消") }
            }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除记忆") },
            text = { Text("确定删除「${target.key}」吗？此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(target.id)
                    pendingDelete = null
                }) { Text("删除", color = CoralRed) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空全部记忆") },
            text = { Text("将删除 ${state.memories.size} 条记忆，此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clear()
                    confirmClear = false
                }) { Text("清空", color = CoralRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            }
        )
    }
}
