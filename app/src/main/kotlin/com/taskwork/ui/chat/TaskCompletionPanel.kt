package com.taskwork.ui.chat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taskwork.agent.TaskPlanSummary
import com.taskwork.core.ui.components.MascotExpression
import com.taskwork.core.ui.components.MascotFullBody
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

/**
 * The completion surface. It is deliberately a summary, not a second result card:
 * the executor's full result remains in the message below, and “查看完整记录” scrolls
 * to it. The card only answers three questions at a glance: did it finish, was it
 * checked, and what does the companion want the user to do next.
 */
@Composable
internal fun TaskCompletionPanel(
    plan: TaskPlanSummary,
    result: PhoneTaskResultUi?,
    expression: MascotExpression,
    quote: String,
    onViewResult: () -> Unit,
    onNewTask: () -> Unit,
    onRerun: (() -> Unit)? = null,
    onSaveTemplate: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(30.dp)
    val verification = result?.verification ?: PhoneTaskVerification.NOT_RECORDED
    val rejected = verification == PhoneTaskVerification.REJECTED
    val approved = verification == PhoneTaskVerification.APPROVED
    val accent = when {
        rejected -> HoneyAmber
        approved -> MintGreen
        else -> InkSecondary
    }
    val accentSoft = when {
        rejected -> HoneyAmberSoft
        approved -> MintGreenSoft
        else -> CreamCard.copy(alpha = 0.9f)
    }
    val target = remember(plan.steps) {
        val raw = plan.steps.firstOrNull { it.actionLabel.contains("打开「") }
            ?.actionLabel
            ?.substringAfter("打开「")
            ?.substringBefore("」")
            ?.takeIf { it.isNotBlank() }
        if (raw == null) "手机任务" else friendlyAppName(raw)
    }
    val companionMotion = rememberInfiniteTransition(label = "completion-companion")
    val breathe by companionMotion.animateFloat(
        initialValue = 0.986f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Reverse),
        label = "completion-companion-breathe"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(12.dp, shape, clip = false)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        CreamCard,
                        SakuraPinkSoft.copy(alpha = 0.46f)
                    )
                )
            )
            .border(1.dp, SoftOutline, shape)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(accentSoft)
                    .border(1.dp, accent.copy(alpha = 0.8f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = "任务已完成",
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "任务完成",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "$target · 共 ${plan.stepCount} 步 · 完成 ${plan.doneCount}",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            VerificationPill(verification = verification, accent = accent, soft = accentSoft)
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TaskPillButton(
                text = "看记录",
                icon = Icons.Default.ExpandMore,
                primary = false,
                modifier = Modifier.weight(1f),
                onClick = onViewResult
            )
            if (onSaveTemplate != null) {
                TaskPillButton(
                    text = "存指令",
                    icon = Icons.Default.Add,
                    primary = false,
                    modifier = Modifier.weight(1f),
                    onClick = onSaveTemplate
                )
            }
            if (onRerun != null) {
                TaskPillButton(
                    text = "再跑一次",
                    icon = Icons.Default.Refresh,
                    primary = true,
                    modifier = Modifier.weight(1f),
                    onClick = onRerun
                )
            } else {
                TaskPillButton(
                    text = "新任务",
                    icon = Icons.Default.Add,
                    primary = true,
                    modifier = Modifier.weight(1f),
                    onClick = onNewTask
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(end = 104.dp)) {
                Text(
                    "结果",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    result?.conclusion?.takeIf { it.isNotBlank() }
                        ?: "任务已完成，完整结果在下方。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkPrimary,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                if (rejected) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "复核未通过" + (result?.verificationDetail?.let { " · $it" } ?: "，建议再看一眼"),
                        style = MaterialTheme.typography.labelSmall,
                        color = HoneyAmber,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            MascotFullBody(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 7.dp, y = 2.dp)
                    .height(174.dp)
                    .width(100.dp)
                    .graphicsLayer {
                        scaleY = breathe
                        rotationZ = if (approved) -1.2f else 0f
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    },
                contentDescription = "TaskWork 红发猫耳助手完成任务：${expression.name}"
            )
        }

        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CreamCard.copy(alpha = 0.88f))
                .border(1.dp, SoftOutline.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Text(
                "“${quote.ifBlank { "这一步走完，可以检查了。" }}”",
                style = MaterialTheme.typography.bodySmall,
                color = InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(10.dp))
        TaskStepRail(plan = plan, paused = false)
        if (plan.failedCount > 0) {
            Spacer(Modifier.height(4.dp))
            Text(
                "其中 ${plan.failedCount} 步失败后重试，任务最终完成。",
                style = MaterialTheme.typography.labelSmall,
                color = HoneyAmber,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

    }
}

@Composable
private fun VerificationPill(
    verification: PhoneTaskVerification,
    accent: androidx.compose.ui.graphics.Color,
    soft: androidx.compose.ui.graphics.Color
) {
    val label = when (verification) {
        PhoneTaskVerification.APPROVED -> "复核通过"
        PhoneTaskVerification.REJECTED -> "复核未通过"
        PhoneTaskVerification.NOT_RECORDED -> "复核未记录"
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(soft)
            .border(1.dp, accent.copy(alpha = 0.62f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = accent,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
