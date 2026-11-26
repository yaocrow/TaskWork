package com.taskwork.ui.home

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskwork.agent.TaskEvidence
import com.taskwork.agent.TaskEvidenceExporter
import com.taskwork.agent.TaskEvidenceStore
import com.taskwork.core.di.appViewModelFactory
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.TaskWorkTopBar
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.core.ui.theme.SkyBlue
import com.taskwork.data.local.entity.TaskRecordEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TaskRecordDetailScreen(
    recordId: Long,
    onBack: () -> Unit,
    onOpenConversation: (Long) -> Unit,
    onRetryTask: (String, Long) -> Unit,
    onResumeTask: (String, Long) -> Unit
) {
    val context = LocalContext.current
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val viewModel: TaskRecordDetailViewModel = viewModel(factory = appViewModelFactory(context))
    val record by viewModel.record.collectAsStateWithLifecycle()
    val provider by viewModel.provider.collectAsStateWithLifecycle()
    val accessibilityEnabled by viewModel.accessibilityEnabled.collectAsStateWithLifecycle()
    val accessibilityConnected by viewModel.accessibilityConnected.collectAsStateWithLifecycle()
    val agentRunning by viewModel.agentRunning.collectAsStateWithLifecycle()
    val canResumeSavedCheckpoint by viewModel.canResumeSavedCheckpoint.collectAsStateWithLifecycle()
    var deleteTarget by remember(recordId) { mutableStateOf<TaskRecordEntity?>(null) }

    LaunchedEffect(recordId) { viewModel.bind(recordId) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshAccessibility()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(Modifier.fillMaxSize()) {
        TaskWorkTopBar(
            title = "任务详情",
            subtitle = record?.title ?: "完整诊断与执行结果",
            onBack = onBack
        )
        val item = record
        if (item == null) {
            SakuraCard(
                corner = 22.dp,
                contentPadding = PaddingValues(18.dp),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Text("没有找到这条任务记录", color = InkSecondary)
            }
        } else {
            val retryPrompt = TaskRecordPresentation.retryPrompt(item)
            val preflight = TaskRetryPreflightEvaluator.evaluate(
                hasTaskText = retryPrompt.isNotBlank(),
                accessibilityEnabled = accessibilityEnabled,
                accessibilityConnected = accessibilityConnected,
                provider = provider,
                agentRunning = agentRunning
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { RecordOverviewCard(item) }
                if (item.diagnosisDetail != null || item.diagnosisSteps != null) {
                    item { RecordEvidenceCard(item) }
                }
                item.taskPrompt?.takeIf { it.isNotBlank() }?.let { prompt ->
                    item { RecordPromptCard(prompt) }
                }
                if (item.diagnosisLocation != null || item.diagnosisDetail != null ||
                    item.diagnosisSteps != null
                ) {
                    item { RecordDiagnosisCard(item) }
                }
                item { RecordResultCard(item) }
                item { RetryPreflightCard(preflight) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (canResumeSavedCheckpoint) {
                            OutlinedButton(
                                onClick = {
                                    onResumeTask(retryPrompt, item.conversationId?.takeIf { it > 0L } ?: 0L)
                                },
                                enabled = preflight.canRetry,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Text("继续上次执行")
                            }
                            Text(
                                "沿用最近 10 分钟内、尚未结束的本地断点；开始前会重新读屏核对。",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                        }
                        Button(
                            onClick = {
                                onRetryTask(retryPrompt, item.conversationId?.takeIf { it > 0L } ?: 0L)
                            },
                            enabled = preflight.canRetry,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text("重新执行这个任务")
                        }
                        preflight.blockingReason?.let { reason ->
                            Text(
                                "暂时不能重试：$reason",
                                style = MaterialTheme.typography.bodySmall,
                                color = CoralRed
                            )
                        }
                        item.conversationId?.takeIf { it > 0L }?.let { conversationId ->
                            Button(
                                onClick = { onOpenConversation(conversationId) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Text("回到这次对话")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard?.setPrimaryClip(
                                    ClipData.newPlainText(
                                        "TaskWork 手机任务诊断",
                                        TaskRecordPresentation.clipboardText(item)
                                    )
                                )
                                Toast.makeText(context, "诊断已复制", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text("复制诊断")
                        }
                        OutlinedButton(
                            onClick = { deleteTarget = item },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralRed)
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text("删除这条任务记录")
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除这条任务记录？") },
            text = {
                Text(
                    "「${target.title}」会从最近值班记录和最近任务中移除，且不可恢复；已保留的步骤截图会一并删除。" +
                        if (target.status == "RUNNING" || target.status == "APPROVAL") {
                            "任务仍在运行，删除记录不会停止任务，后续步骤仍可能写入新的截图。"
                        } else {
                            "对话内容不会被删除。"
                        }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        viewModel.delete(target.id) { onBack() }
                    }
                ) { Text("删除", color = CoralRed) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("保留") }
            }
        )
    }
}

@Composable
private fun RetryPreflightCard(preflight: TaskRetryPreflight) {
    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "重试前检查",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = InkPrimary
            )
            Spacer(Modifier.weight(1f))
            PillBadge(
                preflight.summary,
                if (preflight.canRetry) MintGreen else CoralRed
            )
        }
        Spacer(Modifier.height(10.dp))
        preflight.checks.forEach { check ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    Modifier
                        .padding(top = 5.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (check.ready) MintGreen else CoralRed)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        check.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = InkPrimary
                    )
                    Text(
                        check.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordOverviewCard(record: TaskRecordEntity) {
    SakuraCard(corner = 24.dp, contentPadding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusBadge(record.status)
            Spacer(Modifier.width(8.dp))
            if (record.status == "COMPLETED" || record.status == "NOT_FOUND") {
                PillBadge("${record.actionCount} 步", SkyBlue)
            }
            if (TaskRecordPresentation.verificationApproved(record)) {
                Spacer(Modifier.width(6.dp))
                PillBadge("复核通过", MintGreen)
            }
            if (TaskRecordPresentation.screenshotEvidence(record)) {
                Spacer(Modifier.width(6.dp))
                PillBadge("截图", SkyBlue)
            }
            Spacer(Modifier.weight(1f))
            Text(
                formatTime(record.createdAt),
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            record.title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = InkPrimary
        )
        Spacer(Modifier.height(8.dp))
        Text(
            buildString {
                append(TaskRecordPresentation.stepStatsText(record) ?: "动作 ${record.actionCount}")
                record.appPackage?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                if (record.totalTokens > 0) {
                    append(" · ${record.totalTokens} tokens")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = InkSecondary
        )
    }
}

@Composable
private fun RecordEvidenceCard(record: TaskRecordEntity) {
    val context = LocalContext.current
    val verification = TaskRecordPresentation.verificationEvidence(record)
    val executionModel = TaskRecordPresentation.executionModel(record)
    val evidenceItems = remember(record.id, record.status, record.finishedAt) {
        TaskEvidenceStore(File(context.filesDir, "task-evidence")).items(record.id)
    }
    var previewItem by remember(record.id) { mutableStateOf<TaskEvidence?>(null) }
    var exportingEvidence by remember(record.id) { mutableStateOf(false) }
    val exportScope = rememberCoroutineScope()
    val verificationModel = verification?.let { item ->
        listOf(item.providerName, item.modelName)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .takeIf { it.isNotBlank() }
    }
    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "复核与证据",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = InkPrimary
            )
            Spacer(Modifier.weight(1f))
            when {
                verification?.approved == true -> PillBadge("复核通过", MintGreen)
                verification?.approved == false -> PillBadge("复核未通过", CoralRed)
                else -> PillBadge("未记录复核", SkyBlue)
            }
        }
        Spacer(Modifier.height(10.dp))
        EvidenceRow("执行模型", executionModel ?: verificationModel ?: "未记录")
        EvidenceRow("复核模型", verificationModel ?: "未记录")
        EvidenceRow(
            "复核结果",
            verification?.let { if (it.approved) "通过" else "未通过" } ?: "未记录独立复核"
        )
        verification?.feedback?.takeIf { it.isNotBlank() }?.let { feedback ->
            EvidenceRow("复核反馈", feedback)
        }
        EvidenceRow(
            "截图证据",
            when {
                evidenceItems.isNotEmpty() ->
                    "已保存 ${evidenceItems.size} 张 · " +
                        formatBytes(evidenceItems.sumOf { it.file.length() })
                TaskRecordPresentation.screenshotEvidence(record) -> "已请求截图，未保存文件"
                else -> "未记录截图"
            }
        )
        EvidenceRow("复核次数", verification?.attempts?.toString() ?: "未记录")
        if (evidenceItems.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "按捕获时间从新到旧，最多保留 ${TaskEvidenceStore.DEFAULT_MAX_PER_TASK} 张；编号是本次运行的观察序号。",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
            Spacer(Modifier.height(4.dp))
            evidenceItems.forEach { item ->
                EvidenceCaptureRow(item = item, onPreview = { previewItem = it })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    enabled = !exportingEvidence,
                    onClick = {
                        exportingEvidence = true
                        exportScope.launch {
                            try {
                                val archive = withContext(Dispatchers.IO) {
                                    TaskEvidenceExporter.export(
                                        record = record,
                                        items = evidenceItems,
                                        destinationDir = File(context.cacheDir, "evidence-export")
                                    )
                                }
                                if (archive == null) {
                                    Toast.makeText(context, "证据文件不存在或打包失败", Toast.LENGTH_SHORT).show()
                                } else {
                                    shareEvidenceArchive(context, archive)
                                }
                            } finally {
                                exportingEvidence = false
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 40.dp)
                ) {
                    Text(if (exportingEvidence) "正在打包…" else "导出证据 ZIP")
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "含 manifest.txt 与 ${evidenceItems.size} 张原图",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "完成复核为同一 Provider 的独立提示词与独立请求，不是第三方验证。",
            style = MaterialTheme.typography.labelSmall,
            color = InkSecondary
        )
    }
    previewItem?.let { item ->
        EvidencePreviewDialog(item = item, onDismiss = { previewItem = null })
    }
}

@Composable
private fun EvidenceCaptureRow(item: TaskEvidence, onPreview: (TaskEvidence) -> Unit) {
    val thumbnail = remember(item.file.absolutePath, item.file.length()) {
        decodeEvidenceThumbnail(item.file)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .clickable { onPreview(item) }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail,
                contentDescription = "截图证据缩略图",
                modifier = Modifier
                    .width(42.dp)
                    .height(76.dp)
                    .clip(RoundedCornerShape(6.dp)),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                Modifier
                    .width(42.dp)
                    .height(76.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text("无图", style = MaterialTheme.typography.labelSmall, color = InkSecondary)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "观察 #${item.observationId?.toString() ?: "未命名"}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = InkPrimary
            )
            Text(
                listOfNotNull(
                    formatEvidenceTime(item.capturedAtMillis),
                    formatBytes(item.file.length())
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
        }
        Text("查看", style = MaterialTheme.typography.labelMedium, color = CoralRed)
    }
}

@Composable
private fun EvidencePreviewDialog(item: TaskEvidence, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    "截图证据 · 观察 #${item.observationId?.toString() ?: "未命名"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )
                Text(
                    listOfNotNull(
                        formatEvidenceTime(item.capturedAtMillis),
                        formatBytes(item.file.length()),
                        item.file.name
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
                Spacer(Modifier.height(8.dp))
                val bitmap = remember(item.file.absolutePath, item.file.length()) {
                    BitmapFactory.decodeFile(item.file.absolutePath)
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "任务截图证据",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    Text("截图文件不可读取", color = CoralRed)
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text("关闭")
                }
            }
        }
    }
}

private fun decodeEvidenceThumbnail(file: File): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inSampleSize = 8 }
    val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }.getOrNull()
        ?: return null
    return bitmap.asImageBitmap()
}

private fun formatEvidenceTime(millis: Long?): String? =
    millis?.takeIf { it > 0L }?.let {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it))
    }

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L ->
        String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}

@Composable
private fun EvidenceRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            label,
            modifier = Modifier.width(72.dp),
            style = MaterialTheme.typography.labelMedium,
            color = InkSecondary
        )
        Spacer(Modifier.width(8.dp))
        Text(
            value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = InkPrimary
        )
    }
}

@Composable
private fun RecordPromptCard(prompt: String) {
    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp)) {
        Text(
            "任务原文",
            style = MaterialTheme.typography.labelMedium,
            color = InkSecondary
        )
        Spacer(Modifier.height(8.dp))
        Text(
            prompt,
            style = MaterialTheme.typography.bodyMedium,
            color = InkPrimary
        )
    }
}

@Composable
private fun RecordDiagnosisCard(record: TaskRecordEntity) {
    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "诊断",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = InkPrimary
            )
            Spacer(Modifier.weight(1f))
            record.diagnosisLocation?.let { location ->
                PillBadge(location, CoralRed)
            }
        }
        record.diagnosisDetail?.takeIf { it.isNotBlank() }?.let { detail ->
            Spacer(Modifier.height(10.dp))
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = InkSecondary)
        }
        val steps = record.diagnosisSteps
            ?.lines()
            ?.filter { it.isNotBlank() }
            .orEmpty()
        if (steps.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                "最近步骤",
                style = MaterialTheme.typography.labelMedium,
                color = InkSecondary
            )
            Spacer(Modifier.height(6.dp))
            steps.forEach { line ->
                val failed = line.startsWith("×")
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) CoralRed else InkSecondary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun RecordResultCard(record: TaskRecordEntity) {
    val result = TaskRecordPresentation.resultSummary(record)
    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp)) {
        Text(
            "结果",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = InkPrimary
        )
        Spacer(Modifier.height(8.dp))
        Text(
            result ?: "这次任务没有留下结果文本。",
            style = MaterialTheme.typography.bodyMedium,
            color = InkSecondary
        )
        record.finishedAt?.let { finishedAt ->
            Spacer(Modifier.height(10.dp))
            Text(
                "结束于 ${formatTime(finishedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
    }
}

private fun shareEvidenceArchive(context: Context, archive: File) {
    val uri = runCatching {
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            archive
        )
    }.getOrNull()
    if (uri == null) {
        Toast.makeText(context, "无法准备证据文件", Toast.LENGTH_SHORT).show()
        return
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = TaskEvidenceExporter.MIME_TYPE
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, archive.name)
        clipData = ClipData.newRawUri(archive.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(send, "分享截图证据"))
    }.onFailure {
        Toast.makeText(context, "没有可用的分享应用", Toast.LENGTH_SHORT).show()
    }
}
