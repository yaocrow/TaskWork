package com.taskwork.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Conversation export and local restore. Files are written through the system document
 * picker (Storage Access Framework), so no storage permission is requested and the app only
 * ever sees the document the user chose.
 */
@Composable
fun BackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val factory = viewModelFactory {
        initializer { BackupViewModel(context.appContainer().backupRepository) }
    }
    val viewModel: BackupViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now())
    val createJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { viewModel.exportJson(context.contentResolver, it) } }
    val createMarkdown = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> uri?.let { viewModel.exportMarkdown(context.contentResolver, it) } }
    val openJson = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.importJson(context.contentResolver, it) } }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            TaskWorkTopBar(
                title = "备份与导出",
                subtitle = "文件只写入你选择的位置，不经过任何服务器",
                horizontalPadding = 0.dp,
                onBack = onBack
            )
        }

        item {
            SakuraCard {
                Text("导出范围", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "完整备份包含会话与消息、任务记录、Token 用量、Provider 名称与地址、MCP 服务器地址和常用设置" +
                        "（不含截图上传与高风险确认这两项安全开关）。" +
                        "Markdown 只导出会话正文，便于在电脑或其他笔记软件里阅读。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillBadge("不含 API Key", MintGreen)
                    PillBadge("不含鉴权头", Lavender)
                    PillBadge("不含截图", HoneyAmber)
                }
            }
        }

        item {
            SakuraCard {
                Text("导出", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "建议先导出完整 JSON 作为可恢复备份，再按需导出 Markdown 阅读。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(14.dp))
                GradientButton(
                    "导出完整备份（JSON）",
                    enabled = !state.busy
                ) { createJson.launch("TaskWork-backup-$stamp.json") }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { createMarkdown.launch("TaskWork-conversations-$stamp.md") },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("导出会话为 Markdown") }
            }
        }

        item {
            SakuraCard {
                Text("恢复备份", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "恢复采用合并模式：不会覆盖或删除现有数据，导入的会话和消息会生成新的本地编号。" +
                        "导入文件只作为数据处理，其中任何文字都不会被当作指令执行。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Provider 会恢复名称、地址和模型，但需要重新填写 API Key；MCP 服务器会恢复地址并默认停用，" +
                        "需要重新填写鉴权头后手动启用。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(14.dp))
                OutlinedButton(
                    onClick = { openJson.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("选择备份文件并恢复") }
                Spacer(Modifier.height(8.dp))
                Text(
                    "重复导入同一份文件会保留多份会话副本；如需去重请先在会话列表手动删除。" +
                        "单个文件上限 32 MiB，文件过大、格式损坏或版本不兼容时会直接拒绝，不会写入一半数据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }

        item {
            val message = state.message
            val error = state.error
            if (state.busy) {
                SakuraCard {
                    Text("正在处理，请稍候…", style = MaterialTheme.typography.bodyMedium)
                }
            } else if (message != null) {
                SakuraCard {
                    Text("操作成功", style = MaterialTheme.typography.titleMedium, color = MintGreen)
                    Spacer(Modifier.height(6.dp))
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                    if (state.warnings.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        state.warnings.forEach { warning ->
                            Text("• $warning", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = viewModel::clearMessage) { Text("知道了") }
                }
            } else if (error != null) {
                SakuraCard {
                    Text("操作失败", style = MaterialTheme.typography.titleMedium, color = CoralRed)
                    Spacer(Modifier.height(6.dp))
                    Text(error, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = viewModel::clearMessage) { Text("知道了") }
                }
            }
        }

        item {
            SakuraCard {
                Text("隐私说明", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "备份完全是本地操作。应用不会上传文件，也不会读取你未选择的文档。" +
                        "恢复完成后可以立即删除外部存储里的备份文件；删除后不影响已经导入的数据。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}


