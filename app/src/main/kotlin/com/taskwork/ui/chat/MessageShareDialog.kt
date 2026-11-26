package com.taskwork.ui.chat

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.taskwork.core.share.MessageRedactor
import com.taskwork.core.share.MessageShareText
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.SakuraPinkSoft

@Composable
fun MessageShareDialog(
    role: String,
    text: String,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onExport: (String) -> Unit,
    onSaveArtifact: (String) -> Unit,
    title: String = ""
) {
    var redact by remember(text) { mutableStateOf(MessageRedactor.hasSensitive(text)) }
    val hasSensitive = remember(text) { MessageRedactor.hasSensitive(text) }
    val outgoing = remember(text, redact) {
        if (redact) MessageRedactor.redact(text) else text
    }
    val canShare = outgoing.length <= MessageShareText.MAX_TEXT_SHARE_CHARS
    val preview = remember(outgoing) {
        if (outgoing.length > 1_200) outgoing.take(1_200) + "\n\n…（预览已截断）" else outgoing
    }
    val roleLabel = MessageShareText.roleLabel(role)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp).heightIn(max = 640.dp),
                shape = RoundedCornerShape(24.dp),
                color = CreamCard,
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                title.ifBlank { "分享或保存这条$roleLabel" },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = InkPrimary
                            )
                            Text(
                                "分享前只在本地处理；存入产物库也只留在本机",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "关闭分享",
                                tint = InkSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = SakuraPinkSoft.copy(alpha = 0.35f)
                    ) {
                        Text(
                            preview,
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkPrimary,
                            maxLines = 12,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SakuraPinkSoft.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "隐藏敏感信息",
                                style = MaterialTheme.typography.labelLarge,
                                color = InkPrimary
                            )
                            Text(
                                if (hasSensitive) {
                                    "检测到手机号、邮箱或密钥，建议保持开启"
                                } else {
                                    "当前未检测到常见敏感信息"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = redact,
                            onCheckedChange = { redact = it },
                            enabled = hasSensitive
                        )
                    }
                    if (!hasSensitive) {
                        Text(
                            "没有可隐藏的内容时开关会保持关闭；仍可手动分享原文。",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSecondary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    if (!canShare) {
                        Text(
                            "消息超过 ${MessageShareText.MAX_TEXT_SHARE_CHARS} 字，请保存为文件再分享。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { onShare(outgoing) },
                        enabled = canShare,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Text(if (redact && hasSensitive) "分享打码后的文本" else "分享文本")
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onCopy(outgoing) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text("复制")
                        }
                        OutlinedButton(
                            onClick = { onExport(outgoing) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text("保存为文件")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onSaveArtifact(outgoing) },
                        enabled = outgoing.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            Icons.Default.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("存入产物库")
                    }
                    Text(
                        "自动识别为 Markdown、CSV 或源码文件；之后可在「设置 → 文件产物」中预览、重命名、分享或导出。",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }
    }
}
