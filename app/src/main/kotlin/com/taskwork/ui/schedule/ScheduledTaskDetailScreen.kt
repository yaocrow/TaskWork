package com.taskwork.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskwork.core.di.appViewModelFactory
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.TaskWorkTopBar
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.SoftOutline
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.local.entity.ScheduledTaskRunEntity
import com.taskwork.data.local.entity.ScheduledTaskStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduledTaskDetailScreen(
    taskId: Long,
    onBack: () -> Unit,
    onOpenConversation: (Long) -> Unit
) {
    val context = LocalContext.current
    val viewModel: ScheduledTaskDetailViewModel = viewModel(factory = appViewModelFactory(context))
    val task by viewModel.task.collectAsStateWithLifecycle()
    val runs by viewModel.runs.collectAsStateWithLifecycle()
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()

    LaunchedEffect(taskId) { viewModel.bind(taskId) }

    Column(Modifier.fillMaxSize()) {
        TaskWorkTopBar(
            title = "执行历史",
            subtitle = task?.title ?: "每次执行的结果都保留在这里",
            onBack = onBack
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp)
        ) {
            notice?.let { message ->
                item {
                    SakuraCard(corner = 18.dp, contentPadding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                message,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                            TextButton(onClick = viewModel::clearNotice) { Text("知道了") }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }

            if (!loaded) {
                item {
                    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(18.dp)) {
                        Text("正在读取执行记录…", color = InkSecondary)
                    }
                }
            } else if (task == null) {
                item {
                    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(18.dp)) {
                        Text("任务不存在或已被删除", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "它可能已经从定时任务列表里删除；删除时执行历史也会一并清理。",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                }
            } else {
                val current = task!!
                item {
                    TaskSummaryCard(
                        task = current,
                        onRunNow = viewModel::runNow,
                        onStop = viewModel::stopRunning,
                        onOpenConversation = {
                            current.conversationId?.let(onOpenConversation)
                        }
                    )
                    Spacer(Modifier.height(20.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            tint = InkSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            "执行记录",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            "${runs.size} 次",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSecondary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (runs.isEmpty()) {
                    item {
                        SakuraCard(corner = 22.dp, contentPadding = PaddingValues(18.dp)) {
                            Text("还没有执行记录", fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "到点执行或点「立即执行」后，每次成功、失败或中断都会出现在这里；" +
                                    "执行失败的前置检查也会保留原因。",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                        }
                    }
                } else {
                    items(runs, key = { it.id }) { run ->
                        Spacer(Modifier.height(12.dp))
                        RunHistoryCard(
                            run = run,
                            onOpenConversation = {
                                run.conversationId?.let(onOpenConversation)
                            }
                        )
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskSummaryCard(
    task: ScheduledTaskEntity,
    onRunNow: () -> Unit,
    onStop: () -> Unit,
    onOpenConversation: () -> Unit
) {
    val status = task.lifecycle
    val statusColor = scheduleStatusColor(status)
    val statusContainer = scheduleStatusContainer(status)
    var promptExpanded by rememberSaveable(task.id) { mutableStateOf(false) }
    val promptLong = task.prompt.length > 180 || task.prompt.count { it == '\n' } > 5

    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    taskTimeLabel(task),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "重复：${task.repeat.label}" +
                        if (task.providerName.isNotBlank()) " · ${task.providerName}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
            }
            Spacer(Modifier.size(8.dp))
            PillBadge(status.label, statusColor, statusContainer)
        }

        Spacer(Modifier.height(12.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(SoftOutline.copy(alpha = 0.22f))
                .padding(12.dp)
        ) {
            Text(
                "任务指令",
                style = MaterialTheme.typography.labelMedium,
                color = InkSecondary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                task.prompt,
                style = MaterialTheme.typography.bodySmall,
                color = InkPrimary,
                maxLines = if (promptExpanded) Int.MAX_VALUE else 6,
                overflow = TextOverflow.Ellipsis
            )
            if (promptLong) {
                TextButton(onClick = { promptExpanded = !promptExpanded }) {
                    Text(if (promptExpanded) "收起指令" else "展开完整指令")
                }
            }
        }

        if (task.lastRunStatus != null) {
            Spacer(Modifier.height(8.dp))
            val last = ScheduledTaskStatus.fromName(task.lastRunStatus)
            Text(
                "最近一次：${last.label}" +
                    if (task.lastRunMessage.isNullOrBlank()) "" else " · ${task.lastRunMessage}",
                style = MaterialTheme.typography.labelSmall,
                color = scheduleStatusColor(last),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (status == ScheduledTaskStatus.SCHEDULED) {
                TextButton(onClick = onRunNow) { Text("立即执行") }
            }
            if (status == ScheduledTaskStatus.RUNNING) {
                TextButton(onClick = onStop) { Text("停止", color = CoralRed) }
            }
            if (task.conversationId != null) {
                TextButton(onClick = onOpenConversation) { Text("打开对话") }
            }
        }

        if (status == ScheduledTaskStatus.RUNNING) {
            Text(
                "Agent 正在后台执行；新的执行记录会在完成或失败后出现在下方。",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunHistoryCard(
    run: ScheduledTaskRunEntity,
    onOpenConversation: () -> Unit
) {
    val status = run.lifecycle
    val statusColor = scheduleStatusColor(status)
    val statusContainer = scheduleStatusContainer(status)
    var messageExpanded by rememberSaveable(run.id) { mutableStateOf(false) }
    val message = run.message?.takeIf { it.isNotBlank() }
        ?: if (status == ScheduledTaskStatus.SUCCEEDED) "任务已完成" else "没有返回结果"
    val messageLong = message.length > 160 || message.count { it == '\n' } > 4

    SakuraCard(corner = 20.dp, contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillBadge(status.label, statusColor, statusContainer)
            Spacer(Modifier.weight(1f))
            Text(
                formatScheduleDate(run.finishedAt),
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "开始 ${formatScheduleDate(run.startedAt)} · 耗时 ${formatScheduleDuration(run)}" +
                if (run.stepCount > 0) " · ${run.stepCount} 步" else "",
            style = MaterialTheme.typography.labelSmall,
            color = InkSecondary
        )
        if (run.triggerAt > 0L) {
            Spacer(Modifier.height(2.dp))
            Text(
                "原计划 ${formatScheduleDate(run.triggerAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(statusContainer.copy(alpha = 0.52f))
                .padding(12.dp)
        ) {
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = InkPrimary,
                maxLines = if (messageExpanded) Int.MAX_VALUE else 6,
                overflow = TextOverflow.Ellipsis
            )
            if (messageLong) {
                TextButton(onClick = { messageExpanded = !messageExpanded }) {
                    Text(if (messageExpanded) "收起结果" else "展开完整结果")
                }
            }
        }
        if (run.conversationId != null) {
            TextButton(onClick = onOpenConversation) { Text("打开这次对话") }
        }
    }
}

private fun taskTimeLabel(task: ScheduledTaskEntity): String = when (task.lifecycle) {
    ScheduledTaskStatus.SCHEDULED -> "下次执行：${formatScheduleDate(task.triggerAt)}"
    ScheduledTaskStatus.RUNNING -> "开始执行：${formatScheduleDate(task.startedAt ?: task.triggerAt)}"
    ScheduledTaskStatus.CANCELLED ->
        task.finishedAt?.let { "取消于：${formatScheduleDate(it)}" } ?: "已取消"
    else -> "上次执行：${formatScheduleDate(task.finishedAt ?: task.triggerAt)}"
}

private fun formatScheduleDuration(run: ScheduledTaskRunEntity): String {
    val totalSeconds = run.durationMs / 1_000L
    if (totalSeconds < 60L) return "${totalSeconds} 秒"
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    if (minutes < 60L) return "${minutes} 分 ${seconds} 秒"
    val hours = minutes / 60L
    return "${hours} 小时 ${minutes % 60L} 分"
}
