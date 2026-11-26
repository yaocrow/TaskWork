package com.taskwork.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taskwork.core.ui.components.GradientButton
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CoralRedSoft
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.HoneyAmberSoft
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.core.ui.theme.MintGreenSoft
import com.taskwork.core.ui.theme.SakuraPinkSoft
import com.taskwork.core.ui.theme.SoftOutline

/** Visual tone of a finished phone task; it never decides whether the task succeeded. */
enum class PhoneTaskResultTone { SUCCESS, WARNING, DANGER }

/**
 * The chat-side projection of a finished phone task. It is intentionally small: the
 * executor owns the real result, and the UI only formats the message it already received.
 */
/** Explicit completion-verification evidence; absence is not silently treated as approval. */
enum class PhoneTaskVerification { APPROVED, REJECTED, NOT_RECORDED }

data class PhoneTaskResultUi(
    val statusLabel: String,
    val reason: String,
    val conclusion: String,
    val steps: Int?,
    val tone: PhoneTaskResultTone,
    val verification: PhoneTaskVerification = PhoneTaskVerification.NOT_RECORDED,
    val verificationDetail: String? = null
)

private val HEADER = Regex("""【手机任务】([^（(]+)[（(]([A-Z_]+)[）)]""")
private val STEP_COUNT = Regex("""共执行\s*(\d+)\s*步""")
private val VERIFICATION = Regex("""(?m)^完成复核：(通过|未通过)(?:\s*·\s*(.+))?$""")

/**
 * Parses the existing assistant result message instead of adding a second persistence
 * model. Old conversations therefore get the card too, and a future structured result
 * can be added behind the same renderer.
 */
fun parsePhoneTaskResult(text: String): PhoneTaskResultUi? {
    if (!text.trimStart().startsWith("【手机任务】")) return null
    val header = HEADER.find(text) ?: return null
    val statusLabel = header.groupValues[1].trim().ifBlank { "任务结束" }
    val reason = header.groupValues[2].trim()
    val body = text.substring(header.range.last + 1)
        .lineSequence()
        .map { it.trim() }
        .filterNot { it.isBlank() }
        .filterNot { it.startsWith("共执行 ") && it.contains("步") }
        .filterNot { it.startsWith("诊断：") }
        .filterNot { it.startsWith("最近回退点：") }
        .filterNot { it.startsWith("完成复核：") }
        .filterNot { it == "任务记录已保存。" }
        .joinToString("\n")
        .trim()
    val steps = STEP_COUNT.find(text)?.groupValues?.get(1)?.toIntOrNull()
    val verificationMatch = VERIFICATION.find(text)
    val verification = when (verificationMatch?.groupValues?.get(1)) {
        "通过" -> PhoneTaskVerification.APPROVED
        "未通过" -> PhoneTaskVerification.REJECTED
        else -> PhoneTaskVerification.NOT_RECORDED
    }
    val tone = when {
        reason == "COMPLETED" && verification == PhoneTaskVerification.REJECTED ->
            PhoneTaskResultTone.WARNING
        reason == "NOT_FOUND" -> PhoneTaskResultTone.WARNING
        reason == "COMPLETED" -> PhoneTaskResultTone.SUCCESS
        reason == "CANCELLED" -> PhoneTaskResultTone.WARNING
        else -> PhoneTaskResultTone.DANGER
    }
    return PhoneTaskResultUi(
        statusLabel = statusLabel,
        reason = reason,
        conclusion = body.ifBlank { "任务已结束，过程记录在上方任务卡里。" }
            .replace("**", "")
            .replace("`", ""),
        steps = steps,
        tone = tone,
        verification = verification,
        verificationDetail = verificationMatch?.groupValues?.get(2)
            ?.trim()
            ?.replace("**", "")
            ?.replace("`", "")
            ?.takeIf { it.isNotBlank() }
    )
}

@Composable
fun PhoneTaskResultContent(
    result: PhoneTaskResultUi,
    onRerun: (() -> Unit)? = null,
    onSaveTemplate: (() -> Unit)? = null
) {
    val accent = when (result.tone) {
        PhoneTaskResultTone.SUCCESS -> MintGreen
        PhoneTaskResultTone.WARNING -> HoneyAmber
        PhoneTaskResultTone.DANGER -> CoralRed
    }
    val container = when (result.tone) {
        PhoneTaskResultTone.SUCCESS -> MintGreenSoft
        PhoneTaskResultTone.WARNING -> HoneyAmberSoft
        PhoneTaskResultTone.DANGER -> CoralRedSoft
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(container),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when (result.tone) {
                        PhoneTaskResultTone.SUCCESS -> Icons.Default.CheckCircle
                        PhoneTaskResultTone.WARNING -> Icons.Default.WarningAmber
                        PhoneTaskResultTone.DANGER -> Icons.Default.ErrorOutline
                    },
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(Modifier.size(7.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "手机任务结果",
                    style = MaterialTheme.typography.labelLarge,
                    color = InkPrimary
                )
                Text(
                    result.reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = container,
                contentColor = accent
            ) {
                Text(
                    result.statusLabel,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(7.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(SakuraPinkSoft.copy(alpha = 0.35f))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                result.conclusion,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                color = InkPrimary,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(Modifier.height(7.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ResultMetric(
                label = "步骤",
                value = result.steps?.toString() ?: "—",
                accent = accent
            )
            val verificationAccent = when (result.verification) {
                PhoneTaskVerification.APPROVED -> MintGreen
                PhoneTaskVerification.REJECTED -> CoralRed
                PhoneTaskVerification.NOT_RECORDED -> HoneyAmber
            }
            ResultMetric(
                label = "复核",
                value = when (result.verification) {
                    PhoneTaskVerification.APPROVED -> "通过"
                    PhoneTaskVerification.REJECTED -> "未通过"
                    PhoneTaskVerification.NOT_RECORDED -> "未记录"
                },
                accent = verificationAccent
            )
        }
        result.verificationDetail?.let { detail ->
            Spacer(Modifier.height(7.dp))
            Text(
                "复核证据：$detail",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
        if (onRerun != null || onSaveTemplate != null) {
            Spacer(Modifier.height(7.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                onRerun?.let { rerun ->
                    OutlinedButton(
                        onClick = rerun,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, CoralRed.copy(alpha = 0.4f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = null,
                            tint = CoralRed,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.size(5.dp))
                        Text("再跑一次", color = CoralRed)
                    }
                }
                onSaveTemplate?.let { save ->
                    TextButton(
                        onClick = save,
                        colors = ButtonDefaults.textButtonColors(contentColor = InkSecondary),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.size(5.dp))
                        Text("存为指令")
                    }
                }
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                "步骤记录在上方任务卡；需要继续，直接告诉我。",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
    }
}

@Composable
private fun ResultMetric(label: String, value: String, accent: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(CreamCard)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = InkSecondary
        )
        Spacer(Modifier.size(4.dp))
        Text(
            value,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun PreviewChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(CreamCard)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = CoralRed, modifier = Modifier.size(13.dp))
        Spacer(Modifier.size(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = InkSecondary)
    }
}

/**
 * One confirmation before a typed phone task starts. It deliberately describes only what
 * the app can promise locally: the original wording, the ability to pause, and the
 * actions that will still require approval. Target-app detection stays in the agent.
 */
@Composable
fun PhoneTaskPreviewDialog(
    task: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CreamCard,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(SakuraPinkSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = CoralRed,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(Modifier.size(10.dp))
                Column {
                    Text("我先和你确认一下", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "只看清楚再开始，不替你乱点",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
            }
        },
        text = {
            Column {
                Text(
                    "要执行的原话",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SakuraPinkSoft.copy(alpha = 0.42f))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        task,
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkPrimary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "我会先识别目标 App，再开始操作。开始后可随时暂停；遇到购买、支付、发送、提交、删除、预约或开始导航等最终动作，我会停下来让你确认。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                Spacer(Modifier.height(7.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PreviewChip(Icons.Default.PauseCircle, "可随时暂停")
                    PreviewChip(Icons.Default.Lock, "敏感动作先确认")
                }
                Spacer(Modifier.height(7.dp))
                Surface(
                    color = HoneyAmberSoft.copy(alpha = 0.38f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = null,
                            tint = HoneyAmber,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            "边界：不替你执行购买、支付、发送、提交、删除、预约或开始导航；这类动作会先确认。",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSecondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            GradientButton(
                text = "开始接管",
                modifier = Modifier.padding(horizontal = 4.dp)
            ) { onConfirm() }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text("取消", color = InkSecondary)
            }
        }
    )
}
