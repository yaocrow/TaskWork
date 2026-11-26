package com.taskwork.ui.artifacts

import android.content.ClipData
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.taskwork.core.artifact.Artifact
import com.taskwork.core.artifact.ArtifactFormats
import com.taskwork.core.artifact.ArtifactKind
import com.taskwork.core.di.appContainer
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.TaskWorkTopBar
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.Lavender
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.core.ui.theme.SakuraPinkSoft
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The artifact library: every file the user saved from an Agent reply, kept app-private and
 * manageable without a storage permission. Sharing and exporting always leave through a
 * FileProvider URI or the system document picker, never via a public app directory.
 */
@Composable
fun ArtifactsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer()
    val factory = viewModelFactory {
        initializer { ArtifactsViewModel(container.artifactStore) }
    }
    val viewModel: ArtifactsViewModel = viewModel(factory = factory)
    val artifacts by viewModel.artifacts.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()

    var detailTarget by remember { mutableStateOf<Artifact?>(null) }
    var detailContent by remember { mutableStateOf<String?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<Artifact?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<Artifact?>(null) }
    var exportTarget by remember { mutableStateOf<Artifact?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val target = exportTarget
        exportTarget = null
        if (uri != null && target != null) {
            viewModel.exportArtifact(target, context.contentResolver, uri)
        }
    }

    LaunchedEffect(detailTarget?.id) {
        val target = detailTarget
        if (target == null) {
            detailContent = null
            detailError = null
            detailLoading = false
            return@LaunchedEffect
        }
        detailLoading = true
        detailError = null
        detailContent = runCatching { viewModel.readArtifact(target.id) }.getOrNull()
        if (detailContent == null) detailError = "无法读取这个产物"
        detailLoading = false
    }

    fun shareArtifact(artifact: Artifact) {
        val file = container.artifactStore.fileFor(artifact.id)
        if (file == null) {
            Toast.makeText(context, "文件不存在或已被移动", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
        if (uri == null) {
            Toast.makeText(context, "无法准备分享文件", Toast.LENGTH_SHORT).show()
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = artifact.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, artifact.fileName)
            clipData = ClipData.newRawUri(artifact.fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(send, "分享产物"))
        }.onFailure {
            Toast.makeText(context, "没有可用的分享应用", Toast.LENGTH_SHORT).show()
        }
    }

    val totalBytes = artifacts.sumOf { it.sizeBytes }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            TaskWorkTopBar(
                title = "文件产物",
                subtitle = "Agent 生成的报告、表格和代码，统一保存在本机",
                horizontalPadding = 0.dp,
                onBack = onBack
            )
        }

        notice?.let { current ->
            item {
                SakuraCard {
                    Text(
                        current.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (current.error) CoralRed else MintGreen
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = viewModel::clearNotice) { Text("知道了") }
                }
            }
        }

        item {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(SakuraPinkSoft.copy(alpha = 0.55f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, tint = CoralRed)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("本机产物库", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "共 ${artifacts.size} 个 · 合计 ${ArtifactFormats.formatBytes(totalBytes)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                    PillBadge("仅本机", MintGreen)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "在聊天里打开一条 Agent 回复，选择「存入产物库」即可把 Markdown、CSV 或代码文件收进这里。文件位于应用私有目录，可预览、重命名、分享或导出，不进入系统媒体库。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }

        if (artifacts.isEmpty()) {
            item {
                SakuraCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = InkSecondary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("还没有文件产物", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "先让 Agent 写一份报告、表格或代码，再在消息分享对话框里存入产物库。",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                }
            }
        } else {
            items(artifacts, key = { it.id }) { artifact ->
                ArtifactCard(
                    artifact = artifact,
                    onClick = { detailTarget = artifact }
                )
            }
        }
    }

    detailTarget?.let { target ->
        ArtifactDetailDialog(
            artifact = target,
            content = detailContent,
            loading = detailLoading,
            error = detailError,
            onDismiss = { detailTarget = null },
            onShare = { shareArtifact(target) },
            onExport = {
                exportTarget = target
                runCatching { exportLauncher.launch(target.fileName) }
                    .onFailure {
                        exportTarget = null
                        Toast.makeText(context, "无法打开系统文件选择器", Toast.LENGTH_SHORT).show()
                    }
            },
            onRename = {
                renameTarget = target
                renameText = target.baseName
            },
            onDelete = { deleteTarget = target }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("重命名产物") },
            text = {
                Column {
                    Text(
                        "只修改名称，扩展名 .${target.extension} 保持不变。",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it.take(64) },
                        singleLine = true,
                        label = { Text("文件名") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameArtifact(target, renameText)
                        if (detailTarget?.id == target.id) detailTarget = null
                        renameTarget = null
                    },
                    enabled = renameText.isNotBlank()
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("取消") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除产物") },
            text = { Text("确定删除「${target.fileName}」吗？删除后无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteArtifact(target)
                        if (detailTarget?.id == target.id) detailTarget = null
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = CoralRed)
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ArtifactCard(artifact: Artifact, onClick: () -> Unit) {
    SakuraCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtifactKindBadge(artifact.kind)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    artifact.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${artifact.kind.label} · ${ArtifactFormats.formatBytes(artifact.sizeBytes)} · ${formatArtifactDate(artifact.modifiedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = InkSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ArtifactKindBadge(kind: ArtifactKind) {
    val color = kindColor(kind)
    Box(
        modifier = Modifier
            .size(46.dp)
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(15.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = when (kind) {
                ArtifactKind.CSV -> Icons.Default.TableChart
                ArtifactKind.CODE -> Icons.Default.Code
                ArtifactKind.JSON -> Icons.Default.DataObject
                ArtifactKind.MARKDOWN, ArtifactKind.TEXT -> Icons.Default.Description
                ArtifactKind.HTML -> Icons.Default.Description
                ArtifactKind.OTHER -> Icons.AutoMirrored.Filled.InsertDriveFile
            },
            contentDescription = kind.label,
            tint = color
        )
    }
}

@Composable
private fun ArtifactDetailDialog(
    artifact: Artifact,
    content: String?,
    loading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp).heightIn(max = 780.dp),
                shape = RoundedCornerShape(24.dp),
                color = CreamCard,
                tonalElevation = 3.dp
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ArtifactKindBadge(artifact.kind)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                artifact.fileName,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = InkPrimary
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "${artifact.kind.label} · ${ArtifactFormats.formatBytes(artifact.sizeBytes)} · ${formatArtifactDate(artifact.modifiedAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "关闭", tint = InkSecondary)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = SakuraPinkSoft.copy(alpha = 0.35f)
                    ) {
                        SelectionContainer {
                            Text(
                                when {
                                    loading -> "读取中…"
                                    error != null -> error
                                    content.isNullOrBlank() -> "（空文件）"
                                    else -> content
                                },
                                modifier = Modifier.padding(14.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = if (error != null) CoralRed else InkPrimary
                            )
                        }
                    }
                    if (!loading && error == null && (content?.length ?: 0) >= 20_000) {
                        Text(
                            "预览已截断到 20,000 字；分享或导出会保留完整文件。",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSecondary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onShare,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("分享")
                        }
                        OutlinedButton(
                            onClick = onExport,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("导出")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRename,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("重命名")
                        }
                        OutlinedButton(
                            onClick = onDelete,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralRed)
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("删除")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun kindColor(kind: ArtifactKind): Color = when (kind) {
    ArtifactKind.CSV -> HoneyAmber
    ArtifactKind.CODE -> Lavender
    ArtifactKind.JSON -> MintGreen
    ArtifactKind.HTML -> CoralRed
    ArtifactKind.MARKDOWN, ArtifactKind.TEXT, ArtifactKind.OTHER -> InkSecondary
}

private fun formatArtifactDate(timestamp: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
