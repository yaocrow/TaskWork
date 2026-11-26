package com.taskwork.ui.chat

import com.taskwork.core.ui.components.PopChip
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.HoneyAmberSoft
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.components.MascotAvatar
import com.taskwork.data.local.entity.ConversationEntity
import com.taskwork.data.repository.ConversationSearchHit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Searchable conversation history with pin/archive actions. The dialog receives only local
 * state and callbacks; it never performs network work or executes content from a conversation.
 */
@Composable
internal fun ConversationHistoryDialog(
    activeConversations: List<ConversationEntity>,
    archivedConversations: List<ConversationEntity>,
    searchResults: List<ConversationSearchHit>,
    query: String,
    archivedOnly: Boolean,
    onQueryChange: (String) -> Unit,
    onArchivedOnlyChange: (Boolean) -> Unit,
    onOpen: (ConversationEntity) -> Unit,
    onExport: (ConversationEntity) -> Unit,
    onShare: (ConversationEntity) -> Unit,
    onRename: (ConversationEntity) -> Unit,
    onDelete: (ConversationEntity) -> Unit,
    onTogglePin: (ConversationEntity) -> Unit,
    onToggleArchive: (ConversationEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val rows = if (query.isBlank()) {
        (if (archivedOnly) archivedConversations else activeConversations).map { conversation ->
            ConversationSearchHit(
                conversation = conversation,
                titleMatched = false,
                snippet = null
            )
        }
    } else {
        searchResults
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("历史对话")
                Text(
                    if (query.isBlank()) {
                        if (archivedOnly) "归档中的对话不会出现在普通列表"
                        else "可搜索标题和消息正文"
                    } else {
                        "找到 ${rows.size} 个匹配会话"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("搜索标题或消息内容") },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = InkSecondary)
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "清空搜索", tint = InkSecondary)
                            }
                        }
                    } else {
                        null
                    }
                )

                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PopChip(
                        selected = !archivedOnly,
                        onClick = { onArchivedOnlyChange(false) },
                        label = { Text("对话 ${activeConversations.size}") }
                    )
                    PopChip(
                        selected = archivedOnly,
                        onClick = { onArchivedOnlyChange(true) },
                        label = { Text("归档 ${archivedConversations.size}") }
                    )
                }
                Spacer(Modifier.height(8.dp))

                if (rows.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            when {
                                query.isNotBlank() -> "没有找到匹配的对话"
                                archivedOnly -> "还没有归档的对话"
                                else -> "还没有历史对话"
                            },
                            color = InkSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(rows, key = { it.conversation.id }) { hit ->
                            HistoryConversationRow(
                                hit = hit,
                                showingSearch = query.isNotBlank(),
                                archivedOnly = archivedOnly,
                                onOpen = onOpen,
                                onExport = onExport,
                                onShare = onShare,
                                onRename = onRename,
                                onDelete = onDelete,
                                onTogglePin = onTogglePin,
                                onToggleArchive = onToggleArchive
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun HistoryConversationRow(
    hit: ConversationSearchHit,
    showingSearch: Boolean,
    archivedOnly: Boolean,
    onOpen: (ConversationEntity) -> Unit,
    onExport: (ConversationEntity) -> Unit,
    onShare: (ConversationEntity) -> Unit,
    onRename: (ConversationEntity) -> Unit,
    onDelete: (ConversationEntity) -> Unit,
    onTogglePin: (ConversationEntity) -> Unit,
    onToggleArchive: (ConversationEntity) -> Unit
) {
    val entity = hit.conversation
    var menuOpen by remember(entity.id) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = androidx.compose.ui.semantics.Role.Button) { onOpen(entity) }
            .padding(start = 6.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(38.dp),
            contentAlignment = Alignment.Center
        ) {
            MascotAvatar(size = 35.dp, contentDescription = null)
            if (entity.pinned) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(17.dp)
                        .clip(CircleShape)
                        .background(HoneyAmberSoft)
                        .border(1.dp, CreamCard, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PushPin,
                        contentDescription = "已置顶",
                        tint = HoneyAmber,
                        modifier = Modifier.size(9.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))

        Column(Modifier.weight(1f)) {
            Text(
                entity.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall
            )
            if (showingSearch && hit.snippet != null) {
                Text(
                    hit.snippet,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                formatConversationTime(entity.updatedAt) +
                    if (entity.pinned) " · 置顶" else "",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
        }

        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "会话操作",
                    tint = InkSecondary
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false }
            ) {
                HistoryMenuItem(
                    icon = Icons.Default.PushPin,
                    label = if (entity.pinned) "取消置顶" else "置顶会话",
                    tint = if (entity.pinned) HoneyAmber else InkSecondary
                ) {
                    menuOpen = false
                    onTogglePin(entity)
                }
                HistoryMenuItem(
                    icon = if (archivedOnly) Icons.Default.Unarchive else Icons.Default.Archive,
                    label = if (archivedOnly) "移出归档" else "归档会话",
                    tint = InkSecondary
                ) {
                    menuOpen = false
                    onToggleArchive(entity)
                }
                HistoryMenuItem(
                    icon = Icons.Default.Share,
                    label = "分享到其他 App",
                    tint = InkSecondary
                ) {
                    menuOpen = false
                    onShare(entity)
                }
                HistoryMenuItem(
                    icon = Icons.Default.FileDownload,
                    label = "导出 Markdown",
                    tint = InkSecondary
                ) {
                    menuOpen = false
                    onExport(entity)
                }
                HistoryMenuItem(
                    icon = Icons.Default.Edit,
                    label = "重命名",
                    tint = InkSecondary
                ) {
                    menuOpen = false
                    onRename(entity)
                }
                HistoryMenuItem(
                    icon = Icons.Default.DeleteOutline,
                    label = "删除",
                    tint = CoralRed
                ) {
                    menuOpen = false
                    onDelete(entity)
                }
            }
        }
    }
}

@Composable
private fun HistoryMenuItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(label, color = tint)
            }
        },
        onClick = onClick
    )
}

private fun formatConversationTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))