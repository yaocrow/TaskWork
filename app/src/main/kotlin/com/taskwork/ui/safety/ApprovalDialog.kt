package com.taskwork.ui.safety

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.brandBrush
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.SoftOutline
import com.taskwork.safety.ApprovalCenter
import com.taskwork.safety.RiskCategory

/**
 * The human-in-the-loop prompt for high-risk actions.
 *
 * It is a modal dialog on purpose: while it is open the agent is blocked, and if nobody
 * answers within the timeout the request expires as a refusal.
 */
@Composable
fun ApprovalHost() {
    val pending by ApprovalCenter.pending.collectAsStateWithLifecycle()
    val request = pending ?: return

    Dialog(onDismissRequest = { ApprovalCenter.deny(request.id) }) {
        SakuraCard(corner = 26.dp) {
            Text("需要你确认一步操作", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            Text(
                "AI 想要${request.actionLabel}「${request.targetLabel}」",
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(8.dp))
            Text(request.reason, style = MaterialTheme.typography.bodyMedium, color = InkSecondary)
            Spacer(Modifier.height(8.dp))
            Text(
                "类别：${categoryLabel(request.category)}" +
                    (request.foregroundPackage?.let { " · 应用：$it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "批准只对本次这一下有效，不会记住；1 分钟不操作视为拒绝；也可以直接从通知栏操作。",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DialogButton("拒绝", Modifier.weight(1f), filled = false) {
                    ApprovalCenter.deny(request.id)
                }
                DialogButton("允许这一次", Modifier.weight(1f), filled = true) {
                    ApprovalCenter.approve(request.id)
                }
            }
        }
    }
}

@Composable
private fun DialogButton(text: String, modifier: Modifier, filled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (filled) brandBrush() else SolidColor(SoftOutline))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        Text(
            text,
            color = if (filled) Color.White else InkSecondary,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

private fun categoryLabel(category: RiskCategory): String = when (category) {
    RiskCategory.PAYMENT -> "资金相关"
    RiskCategory.MESSAGING -> "对外发送"
    RiskCategory.DELETION -> "删除/注销"
    RiskCategory.CALL -> "拨打电话"
    RiskCategory.CREDENTIAL -> "密码/验证码"
    RiskCategory.SYSTEM -> "系统权限"
    RiskCategory.UNKNOWN_TARGET -> "目标不明"
    RiskCategory.NONE -> "普通"
}


