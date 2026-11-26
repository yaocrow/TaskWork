package com.taskwork.ui.chat

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.taskwork.data.local.entity.MessageEntity
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.SakuraPinkSoft
import kotlinx.coroutines.delay

/**
 * Finds a message inside the conversation that is currently open. Search is local and
 * case-insensitive; selecting a hit only scrolls the transcript, it never edits or resends.
 */
@Composable
internal fun ChatMessageSearchDialog(
    messages: List<MessageEntity>,
    onDismiss: () -> Unit,
    onSelect: (MessageEntity) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(160)
        runCatching { focusRequester.requestFocus() }
    }
    val normalized = query.trim()
    val matches = remember(normalized, messages) {
        filterChatMessages(messages, normalized)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("查找当前对话")
                Text(
                    if (normalized.isBlank()) "输入关键词，消息只会在这台手机上匹配"
                    else "找到 ${matches.size} 条匹配消息",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(80) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    singleLine = true,
                    placeholder = { Text("搜索消息内容") },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = InkSecondary)
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "清空搜索",
                                    tint = InkSecondary
                                )
                            }
                        }
                    } else {
                        null
                    }
                )
                Spacer(Modifier.height(8.dp))
                if (normalized.isNotBlank() && matches.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "当前对话没有匹配的消息",
                            color = InkSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else if (matches.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(matches, key = { it.id }) { message ->
                            SearchMessageRow(
                                message = message,
                                query = normalized,
                                onClick = {
                                    onSelect(message)
                                    onDismiss()
                                }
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
private fun SearchMessageRow(
    message: MessageEntity,
    query: String,
    onClick: () -> Unit
) {
    val assistant = message.role != "USER"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CreamCard)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(
                    if (assistant) SakuraPinkSoft else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (assistant) "T" else "你",
                style = MaterialTheme.typography.labelMedium,
                color = if (assistant) InkSecondary else MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (assistant) "TaskWork" else "你",
                style = MaterialTheme.typography.labelMedium,
                color = InkSecondary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                searchMessageSnippet(message.content, query),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val WHITESPACE = Regex("\\s+")

/**
 * Case-insensitive local matching, capped so a pathological transcript cannot build a
 * huge result list inside a dialog. Blank queries deliberately match nothing.
 */
internal fun filterChatMessages(
    messages: List<MessageEntity>,
    query: String
): List<MessageEntity> {
    val normalized = query.trim()
    if (normalized.isBlank()) return emptyList()
    return messages.asSequence()
        .filter { it.content.contains(normalized, ignoreCase = true) }
        .take(80)
        .toList()
}

internal fun searchMessageSnippet(content: String, query: String): String {
    val raw = content.replace(WHITESPACE, " ").trim()
    if (raw.isEmpty()) return "（空消息）"
    val index = raw.indexOf(query, ignoreCase = true)
    if (index < 0) return raw.take(120)
    val start = (index - 34).coerceAtLeast(0)
    val end = (index + query.length + 72).coerceAtMost(raw.length)
    return buildString {
        if (start > 0) append("…")
        append(raw.substring(start, end))
        if (end < raw.length) append("…")
    }
}
