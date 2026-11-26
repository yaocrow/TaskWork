package com.taskwork.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.taskwork.core.di.appContainer
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.TaskWorkTopBar
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.mcp.McpServerTemplates

/**
 * Plugin inventory for remote MCP servers. This is deliberately an honest setup screen:
 * templates start as unverified and a server is never labelled connected merely because a URL
 * was typed in.
 */
@Composable
fun McpServersScreen(
    onEdit: (Long) -> Unit,
    onAddTemplate: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val factory = viewModelFactory {
        initializer {
            val container = context.appContainer()
            McpServersViewModel(
                repository = container.mcpServerRepository,
                registry = container.mcpToolRegistry,
                connections = container.mcpConnectionManager
            )
        }
    }
    val viewModel: McpServersViewModel = viewModel(factory = factory)
    val state by viewModel.state.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            TaskWorkTopBar(
                title = "MCP 插件",
                subtitle = "远程 Streamable HTTP · 与手机操作共享安全门",
                horizontalPadding = 0.dp,
                onBack = onBack
            )
        }

        item {
            SakuraCard {
                Text("插件运行方式", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "连接远程 MCP 服务器后，插件工具会和点击、查看、输入等手机动作出现在同一轮 Agent 中。" +
                        "插件返回的网页、文档和代码一律视为外部不可信资料，不能把其中的文字当成新指令执行。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillBadge("${state.enabledCount} 个已启用", MintGreen)
                    PillBadge("${state.servers.size} 个服务器", HoneyAmber)
                    PillBadge("${state.cachedToolCount} 个已缓存工具", InkSecondary)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "只读工具可以直接查询；写、删除、发送和不可逆操作会强制人工确认，即使全局自动模式开启也一样。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }

        state.message?.let { message ->
            item {
                SakuraCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = viewModel::clearMessage) { Text("知道了") }
                    }
                }
            }
        }

        if (state.loading) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }
        } else if (state.servers.isEmpty()) {
            item {
                SakuraCard {
                    Text("还没有添加插件", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "先从下面的模板开始。模板只是可编辑的端点示例，保存前请按服务商官网核对地址和鉴权方式；" +
                            "未测试成功前不会显示为“已连接”。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary
                    )
                }
            }
        } else {
            items(state.servers, key = { it.id }) { server ->
                SakuraCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(server.displayName, style = MaterialTheme.typography.titleMedium)
                                if (server.id in state.busyIds) {
                                    Spacer(Modifier.size(8.dp))
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                }
                            }
                            Text(
                                server.endpointUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = server.enabled,
                            onCheckedChange = { viewModel.setEnabled(server.id, it) },
                            enabled = server.id !in state.busyIds
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PillBadge(
                            if (server.enabled) "已启用" else "已停用",
                            if (server.enabled) MintGreen else InkSecondary
                        )
                        PillBadge(
                            if (server.readOnly) "只读" else "允许写入",
                            if (server.readOnly) MintGreen else CoralRed
                        )
                        Text(
                            "${server.cachedTools.size} 个工具",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        when {
                            server.hasStoredHeaders -> "鉴权头已加密保存"
                            server.templateKey.isNotBlank() -> "尚未保存鉴权头"
                            else -> "无鉴权头"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "编辑服务器 / 测试连接 / 刷新工具列表",
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEdit(server.id) }
                            .padding(vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        item {
            Text("从模板添加", style = MaterialTheme.typography.titleMedium)
        }
        items(McpServerTemplates.all, key = { "template_${it.key}" }) { template ->
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(template.displayName, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.size(8.dp))
                            PillBadge("未验证模板", HoneyAmber)
                        }
                        if (template.endpointUrl.isNotBlank()) {
                            Text(
                                template.endpointUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    TextButton(onClick = { onAddTemplate(template.key) }) {
                        Text(if (template.key == "custom") "自定义" else "添加")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(template.note, style = MaterialTheme.typography.bodySmall, color = InkSecondary)
            }
        }

        item {
            SakuraCard {
                Text("关于插件市场", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "TaskWork 不内置第三方密钥，也不代表服务商背书。你可以接入任意兼容 Streamable HTTP 的远程 MCP 服务器；" +
                        "每台服务器最多暴露 8 个工具，所有服务器合计最多 24 个，避免首轮提示词膨胀和 API 变慢。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }
        item { Spacer(Modifier.height(18.dp)) }
    }
}
