package com.taskwork.ui.schedule

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskwork.core.di.appViewModelFactory
import com.taskwork.core.ui.components.GradientButton
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.TaskWorkTopBar
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CoralRedSoft
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.HoneyAmberSoft
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.core.ui.theme.MintGreenSoft
import com.taskwork.core.ui.theme.SakuraPinkSoft
import com.taskwork.core.ui.theme.SkyBlue
import com.taskwork.core.ui.theme.SkyBlueSoft
import com.taskwork.core.ui.theme.SoftOutline
import com.taskwork.data.local.entity.ScheduleRepeat
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.local.entity.ScheduledTaskStatus
import com.taskwork.schedule.ScheduledTaskScheduler

@Composable
fun ScheduledTasksScreen(
    onBack: () -> Unit,
    onOpenConversation: (Long) -> Unit,
    onOpenDetail: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    initialPrompt: String = ""
) {
    val context = LocalContext.current
    val viewModel: ScheduledTasksViewModel = viewModel(factory = appViewModelFactory(context))
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val defaultProvider by viewModel.defaultProvider.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    var showSheet by rememberSaveable(initialPrompt) { mutableStateOf(initialPrompt.isNotBlank()) }
    var editingTask by remember { mutableStateOf<ScheduledTaskEntity?>(null) }
    var cancelTarget by remember { mutableStateOf<ScheduledTaskEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<ScheduledTaskEntity?>(null) }
    var exactAllowed by remember { mutableStateOf(ScheduledTaskScheduler(context).canScheduleExact()) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val allowed = ScheduledTaskScheduler(context).canScheduleExact()
        if (allowed != exactAllowed) {
            exactAllowed = allowed
            viewModel.rescheduleAll()
        }
    }

    Column(Modifier.fillMaxSize()) {
        TaskWorkTopBar(
            title = "定时任务",
            subtitle = "到点让 Agent 自己执行",
            onBack = onBack
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp)
        ) {
            item {
                SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(SkyBlueSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.DateRange,
                                contentDescription = null,
                                tint = SkyBlue,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("让 Agent 到点自己干活", fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "定时执行手机任务、每天打卡或每周固定操作；结果会追加到对应对话。",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    GradientButton(
                        text = "＋ 新建定时任务",
                        enabled = providers.isNotEmpty(),
                        onClick = { showSheet = true }
                    )
                    if (providers.isEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "还没有 Provider，先配置一个模型才能安排任务。",
                            style = MaterialTheme.typography.bodySmall,
                            color = CoralRed
                        )
                        TextButton(onClick = onOpenSettings) { Text("去设置 Provider") }
                    }
                }
            }

            if (!exactAllowed) {
                item {
                    Spacer(Modifier.height(12.dp))
                    SakuraCard(corner = 18.dp, contentPadding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Notifications,
                                contentDescription = null,
                                tint = HoneyAmber,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.size(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("系统未授予精确闹钟权限", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "任务仍会执行，但未授权时系统省电可能让它延后；授权后可按点触发，" +
                                        "WorkManager 仍会兜底。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSecondary
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            "android.settings.REQUEST_SCHEDULE_EXACT_ALARM",
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                }.onFailure {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_SETTINGS)
                                        )
                                    }
                                }
                            }
                        ) { Text("去授权") }
                    }
                }
            }

            notice?.let { message ->
                item {
                    Spacer(Modifier.height(12.dp))
                    SakuraCard(corner = 18.dp, contentPadding = PaddingValues(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                message,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                            TextButton(onClick = { viewModel.clearNotice() }) {
                                Text("知道了")
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已安排",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "${tasks.size} 项",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            if (tasks.isEmpty()) {
                item {
                    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(18.dp)) {
                        Text("还没有定时任务", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "在上方点「新建定时任务」，或者回到对话，把要执行的指令安排到未来。",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                }
            } else {
                items(tasks, key = { it.id }) { task ->
                    Spacer(Modifier.height(12.dp))
                    ScheduledTaskCard(
                        task = task,
                        onRunNow = { viewModel.runNow(task) },
                        onStop = { viewModel.stopRunning() },
                        onEdit = {
                            editingTask = task
                            showSheet = true
                        },
                        onCancel = { cancelTarget = task },
                        onDelete = { deleteTarget = task },
                        onOpenConversation = {
                            task.conversationId?.let(onOpenConversation)
                        },
                        onOpenDetail = { onOpenDetail(task.id) }
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showSheet || editingTask != null) {
        ScheduleTaskSheet(
            initialPrompt = initialPrompt,
            providers = providers,
            initialProviderId = defaultProvider?.id,
            editingTask = editingTask,
            onDismiss = {
                showSheet = false
                editingTask = null
            },
            onConfirm = { prompt, triggerAt, repeat, provider ->
                showSheet = false
                viewModel.create(prompt, triggerAt, repeat, provider)
            },
            onUpdate = { task, prompt, triggerAt, repeat, provider ->
                editingTask = null
                showSheet = false
                viewModel.update(task, prompt, triggerAt, repeat, provider)
            }
        )
    }

    if (cancelTarget != null) {
        AlertDialog(
            onDismissRequest = { cancelTarget = null },
            title = { Text("取消这个定时任务？") },
            text = {
                Text("「${cancelTarget?.title}」不会再自动执行。之后仍可重新创建。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        cancelTarget?.let { viewModel.cancel(it) }
                        cancelTarget = null
                    }
                ) { Text("取消任务") }
            },
            dismissButton = {
                TextButton(onClick = { cancelTarget = null }) { Text("保留") }
            }
        )
    }

    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除定时任务？") },
            text = {
                Text("「${deleteTarget?.title}」会从列表移除，执行历史会一并删除；对话内容保留。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget?.let { viewModel.delete(it) }
                        deleteTarget = null
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduledTaskCard(
    task: ScheduledTaskEntity,
    onRunNow: () -> Unit,
    onStop: () -> Unit,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onOpenConversation: () -> Unit,
    onOpenDetail: () -> Unit
) {
    val status = task.lifecycle
    val statusColor = scheduleStatusColor(status)
    val statusContainer = scheduleStatusContainer(status)
    val repeatLabel = task.repeat.label
    val isRunning = status == ScheduledTaskStatus.RUNNING

    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(statusContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    when (status) {
                        ScheduledTaskStatus.SCHEDULED ->
                            "下次执行：${formatScheduleDate(task.triggerAt)}"
                        ScheduledTaskStatus.RUNNING ->
                            "开始执行：${formatScheduleDate(task.startedAt ?: task.triggerAt)}"
                        else ->
                            "上次执行：${formatScheduleDate(task.finishedAt ?: task.triggerAt)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "重复：$repeatLabel" +
                        if (task.providerName.isNotBlank()) " · ${task.providerName}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
            }
            Spacer(Modifier.size(8.dp))
            PillBadge(status.label, statusColor, statusContainer)
        }

        Spacer(Modifier.height(12.dp))
        Text(
            task.prompt,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            color = InkPrimary
        )

        task.lastRunStatus?.let { lastRaw ->
            val last = ScheduledTaskStatus.fromName(lastRaw)
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(statusContainer.copy(alpha = 0.55f))
                    .padding(12.dp)
            ) {
                Text(
                    "上次：${last.label}" +
                        if (task.lastRunMessage.isNullOrBlank()) "" else " · ${task.lastRunMessage}",
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (status == ScheduledTaskStatus.SCHEDULED) {
                TextButton(onClick = onRunNow) { Text("立即执行") }
            }
            if (isRunning) {
                TextButton(onClick = onStop) { Text("停止", color = CoralRed) }
            } else {
                TextButton(onClick = onEdit) { Text("编辑") }
                if (status == ScheduledTaskStatus.SCHEDULED) TextButton(onClick = onCancel) { Text("取消") }
                TextButton(onClick = onDelete) { Text("删除", color = CoralRed) }
            }
            if (task.conversationId != null) {
                TextButton(onClick = onOpenConversation) { Text("打开对话") }
            }
            TextButton(onClick = onOpenDetail) { Text("执行历史") }
        }

        if (isRunning) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Agent 正在后台执行；可在系统通知里暂停或停止。",
                style = MaterialTheme.typography.labelSmall,
                color = HoneyAmber
            )
        }
    }
}

@Composable
internal fun scheduleStatusColor(status: ScheduledTaskStatus): Color = when (status) {
    ScheduledTaskStatus.SCHEDULED -> SkyBlue
    ScheduledTaskStatus.RUNNING -> HoneyAmber
    ScheduledTaskStatus.SUCCEEDED -> MintGreen
    ScheduledTaskStatus.FAILED, ScheduledTaskStatus.INTERRUPTED -> CoralRed
    ScheduledTaskStatus.CANCELLED -> InkSecondary
}

@Composable
internal fun scheduleStatusContainer(status: ScheduledTaskStatus): Color = when (status) {
    ScheduledTaskStatus.SCHEDULED -> SkyBlueSoft
    ScheduledTaskStatus.RUNNING -> HoneyAmberSoft
    ScheduledTaskStatus.SUCCEEDED -> MintGreenSoft
    ScheduledTaskStatus.FAILED, ScheduledTaskStatus.INTERRUPTED -> CoralRedSoft
    ScheduledTaskStatus.CANCELLED -> SoftOutline
}
