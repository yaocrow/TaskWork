package com.taskwork.ui.chat

import android.graphics.BitmapFactory
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taskwork.agent.TaskEvidenceStore
import com.taskwork.agent.TaskPlanSummary
import com.taskwork.agent.TaskStepStatus
import com.taskwork.agent.formatDuration
import com.taskwork.core.ui.components.MascotAvatar
import com.taskwork.core.ui.components.MascotExpression
import com.taskwork.core.ui.components.MascotFullBody
import com.taskwork.core.ui.components.brandBrush
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.InkPrimary
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.core.ui.theme.SakuraPink
import com.taskwork.core.ui.theme.SakuraPinkSoft
import com.taskwork.core.ui.theme.SoftOutline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The running task surface.
 *
 * The old row was a compact record: avatar, one quote and a step counter. That is right once
 * a run is history, but while the phone is being moved the person needs to know three things
 * at a glance: what the agent is looking at, how far it has gone, and how to stop it. This
 * card mirrors the approved visual reference — a large progress header, one live-looking
 * preview, the companion standing beside it, a step rail, and a single primary action.
 *
 * It deliberately has no fake task text. When no already-masked evidence frame exists, the
 * preview says it is reading the screen and shows the current step label instead of inventing
 * a Settings screen or a map.
 */
@Composable
internal fun TaskRunPanel(
    plan: TaskPlanSummary,
    paused: Boolean,
    stepMode: Boolean,
    elapsedSec: Long,
    expression: MascotExpression,
    quote: String,
    recordId: Long?,
    showPreview: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStep: () -> Unit,
    onStop: () -> Unit
) {
    val shape = RoundedCornerShape(30.dp)
    val preview = rememberTaskScreenshot(
        recordId = recordId,
        stepNo = plan.lastStepNo,
        status = plan.steps.lastOrNull()?.status,
        enabled = showPreview
    )
    val total = plan.stepCount.coerceAtLeast(1)
    val current = plan.lastStepNo.coerceIn(0, total)
    val currentStep = plan.steps.lastOrNull()
    val lastStepDone = plan.completed || currentStep?.status == TaskStepStatus.DONE
    // "Step 3 of 8" is a position, not a completion count. Treating the current step as
    // already done painted a full bar on the very first observation.
    val progress = when {
        plan.completed -> 1f
        plan.lastStepNo <= 0 -> 0f
        else -> ((current - if (lastStepDone) 1f else 0.55f) / total)
            .coerceIn(0.02f, 0.98f)
    }
    val currentLabel = currentStep?.actionLabel?.takeIf { it.isNotBlank() } ?: "读取屏幕"
    val title = when {
        paused -> "任务暂停中"
        stepMode -> "单步执行中"
        else -> "我正在看屏幕"
    }
    val subtitle = when {
        paused -> "停在这里，等你确认"
        stepMode -> "这一步走完，会先停住"
        elapsedSec > 0 -> "已用 $elapsedSec 秒 · 只看不点"
        else -> "先看清，再动手"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(12.dp, shape, clip = false)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        CreamCard,
                        SakuraPinkSoft.copy(alpha = 0.58f)
                    )
                )
            )
            .border(1.dp, SoftOutline, shape)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MascotAvatar(
                size = 44.dp,
                expression = expression,
                contentDescription = "任务状态：${expression.name}"
            )
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "第 ${current.coerceAtLeast(1)} 步 / 共 $total 步",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (paused) HoneyAmber else InkPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    if (plan.completed) "全部完成" else if (paused) "等你一下" else "正在执行",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(2.dp))
            IconButton(
                onClick = onToggleExpanded,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "收起步骤" else "展开步骤",
                    tint = InkSecondary
                )
            }
        }

        Spacer(Modifier.height(11.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(CircleShape)
                .background(InkSecondary.copy(alpha = 0.12f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(
                        Brush.horizontalGradient(
                            listOf(SakuraPink.copy(alpha = 0.82f), SakuraPink)
                        )
                    )
            )
        }

        Spacer(Modifier.height(13.dp))
        RunningPreview(
            preview = preview,
            currentLabel = currentLabel,
            quote = quote,
            current = current.coerceAtLeast(1),
            total = total,
            paused = paused
        )

        Spacer(Modifier.height(13.dp))
        TaskStepRail(plan = plan, paused = paused)

        Spacer(Modifier.height(11.dp))
        Text(
            when {
                paused -> "已暂停，等你确认后再继续。"
                stepMode -> "单步模式：这一步走完会先停住。"
                else -> "正在「$currentLabel」，有变化我会先停下来核对。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = InkSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TaskPillButton(
                text = if (paused) "继续任务" else "暂停任务",
                icon = if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                primary = true,
                modifier = Modifier.weight(1f),
                onClick = if (paused) onResume else onPause
            )
            Spacer(Modifier.width(9.dp))
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(CreamCard.copy(alpha = 0.88f))
                    .border(1.dp, SoftOutline, RoundedCornerShape(16.dp))
            ) {
                IconButton(onClick = onStep, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        Icons.Default.SkipNext,
                        contentDescription = "单步执行",
                        tint = InkSecondary
                    )
                }
            }
            Spacer(Modifier.width(9.dp))
            TaskPillButton(
                text = "停止",
                icon = Icons.Default.Stop,
                primary = false,
                modifier = Modifier.weight(0.78f),
                onClick = onStop
            )
        }

        if (expanded) {
            Spacer(Modifier.height(15.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(InkSecondary.copy(alpha = 0.15f))
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "执行明细",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            if (plan.steps.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "正在读取屏幕，第一步完成后这里会出现完整记录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            } else {
                Spacer(Modifier.height(8.dp))
                plan.steps.forEachIndexed { index, step ->
                    TaskStepRow(step = step, isLast = index == plan.steps.lastIndex)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "读屏 ${formatDuration(plan.observeMs)} · 模型 ${formatDuration(plan.modelMs)} · 执行 ${formatDuration(plan.executeMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
        }
    }
}

@Composable
private fun RunningPreview(
    preview: ImageBitmap?,
    currentLabel: String,
    quote: String,
    current: Int,
    total: Int,
    paused: Boolean
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(214.dp)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            CreamCard.copy(alpha = 0.92f),
                            SakuraPinkSoft.copy(alpha = 0.42f)
                        )
                    )
                )
                .border(1.dp, SoftOutline.copy(alpha = 0.72f), RoundedCornerShape(24.dp))
        ) {
            if (preview != null) {
                Image(
                    bitmap = preview,
                    contentDescription = "当前屏幕预览（隐私区域已遮挡）",
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                )
                // A warm wash keeps the captured app readable without the grey,
                // screenshot-viewer look the neutral black scrim used to give it.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CreamCard.copy(alpha = 0.04f))
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    CreamCard.copy(alpha = 0.24f),
                                    CreamCard.copy(alpha = 0.72f)
                                )
                            )
                        )
                )
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(start = 14.dp, top = 48.dp, end = 92.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveDot(paused = paused)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            if (paused) "等待你的确认" else "正在读取屏幕",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkSecondary
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        currentLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = InkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "第 $current 步 · 共 $total 步",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    Spacer(Modifier.height(11.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(3) { index ->
                            Box(
                                Modifier
                                    .height(5.dp)
                                    .width(if (index == 0) 44.dp else 26.dp)
                                    .clip(CircleShape)
                                    .background(
                                        InkSecondary.copy(alpha = if (index == 0) 0.18f else 0.10f)
                                    )
                            )
                        }
                    }
                }
                val scan = rememberInfiniteTransition(label = "task-scan")
                val scanY by scan.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        tween(2200),
                        RepeatMode.Reverse
                    ),
                    label = "task-scan-y"
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .offset(y = 16.dp + 178.dp * scanY)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color.Transparent,
                                    SakuraPink.copy(alpha = 0.34f),
                                    Color.Transparent
                                )
                            )
                        )
                )
            }

            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 10.dp, top = 10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CreamCard.copy(alpha = 0.88f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiveDot(paused = paused)
                Spacer(Modifier.width(5.dp))
                Text(
                    "屏幕预览",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
            }
        }

        Box(
            Modifier
                .align(if (preview != null) Alignment.TopStart else Alignment.BottomStart)
                .padding(
                    start = 11.dp,
                    top = if (preview != null) 42.dp else 0.dp,
                    bottom = if (preview != null) 0.dp else 11.dp,
                    end = 108.dp
                )
                .widthIn(max = 224.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(CreamCard.copy(alpha = 0.94f))
                .border(1.dp, SoftOutline.copy(alpha = 0.8f), RoundedCornerShape(15.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(
                "“$quote”",
                style = MaterialTheme.typography.bodySmall,
                color = InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        // The full body is the point of this surface: it makes the phone feel accompanied,
        // not merely instrumented. It breathes even while the screen is still, and leans
        // slightly when the run is paused, so the card never reads as a frozen illustration.
        val companionMotion = rememberInfiniteTransition(label = "task-companion")
        val breathe by companionMotion.animateFloat(
            initialValue = 0.986f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Reverse),
            label = "task-companion-breathe"
        )
        MascotFullBody(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 8.dp, y = 2.dp)
                .height(206.dp)
                .width(116.dp)
                .graphicsLayer {
                    scaleY = breathe
                    rotationZ = if (paused) -2.2f else 0f
                    transformOrigin = TransformOrigin(0.5f, 1f)
                },
            contentDescription = "TaskWork 红发猫耳助手站在屏幕旁"
        )
    }
}

@Composable
private fun LiveDot(paused: Boolean) {
    val transition = rememberInfiniteTransition(label = "task-live-dot")
    val pulse by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "task-live-dot-pulse"
    )
    Box(
        Modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(
                if (paused) HoneyAmber
                else SakuraPink.copy(alpha = if (paused) 1f else pulse)
            )
    )
}

internal fun friendlyAppName(raw: String): String {
    val name = raw.trim()
    if (name.isBlank() || !name.contains('.') || name.contains(' ')) return name
    val lower = name.lowercase()
    return when {
        "settings" in lower -> "设置"
        "chrome" in lower -> "Chrome"
        "mumu" in lower -> "应用商店"
        "tencent.mm" in lower -> "微信"
        "taobao" in lower -> "淘宝"
        "alipay" in lower -> "支付宝"
        "aweme" in lower -> "抖音"
        "xhs" in lower -> "小红书"
        "bilibili" in lower -> "哔哩哔哩"
        else -> name.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }
}

internal fun friendlyStepLabel(raw: String): String {
    val opened = raw.substringAfter("打开「", "").substringBefore("」", "")
    return if (opened.isNotBlank() && opened.contains('.') && !opened.contains(' ')) {
        raw.replace(opened, friendlyAppName(opened))
    } else {
        raw
    }
}

@Composable
internal fun TaskStepRail(plan: TaskPlanSummary, paused: Boolean) {
    val steps = plan.steps
    if (steps.isEmpty()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            TaskStepNode(
                stepNo = 1,
                label = "读取屏幕",
                status = TaskStepStatus.OBSERVING,
                current = true,
                paused = paused,
                settled = plan.completed
            )
        }
        return
    }
    if (steps.size <= 4) {
        Box(Modifier.fillMaxWidth()) {
            if (steps.size >= 2) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 15.dp)
                        .height(2.dp)
                        .background(SoftOutline.copy(alpha = 0.65f))
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Top
            ) {
                steps.forEach { step ->
                    TaskStepNode(
                        stepNo = step.stepNo,
                        label = friendlyStepLabel(step.actionLabel),
                        status = step.status,
                        current = step.stepNo == plan.lastStepNo && !plan.completed,
                        paused = paused,
                        settled = plan.completed
                    )
                }
            }
        }
        return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.Top
    ) {
        steps.forEachIndexed { index, step ->
            if (index > 0) {
                Box(
                    Modifier
                        .padding(top = 15.dp)
                        .width(12.dp)
                        .height(2.dp)
                        .background(
                            if (steps[index - 1].status == TaskStepStatus.DONE ||
                                step.stepNo <= plan.lastStepNo
                            ) {
                                SakuraPink.copy(alpha = 0.34f)
                            } else {
                                SoftOutline
                            }
                        )
                )
            }
            TaskStepNode(
                stepNo = step.stepNo,
                label = friendlyStepLabel(step.actionLabel),
                status = step.status,
                current = step.stepNo == plan.lastStepNo && !plan.completed,
                paused = paused,
                settled = plan.completed
            )
        }
    }
}

@Composable
private fun TaskStepNode(
    stepNo: Int,
    label: String,
    status: TaskStepStatus,
    current: Boolean,
    paused: Boolean,
    settled: Boolean = false
) {
    val failed = status == TaskStepStatus.FAILED && !settled
    val accent = when {
        failed -> CoralRed
        settled -> MintGreen
        status == TaskStepStatus.REPLANNED || status == TaskStepStatus.DEGRADED -> HoneyAmber
        status == TaskStepStatus.DONE -> MintGreen
        current && paused -> HoneyAmber
        current -> SakuraPink
        else -> InkSecondary.copy(alpha = 0.42f)
    }
    val fill = when {
        failed -> CoralRed.copy(alpha = 0.14f)
        settled -> MintGreen.copy(alpha = 0.16f)
        status == TaskStepStatus.DONE -> MintGreen.copy(alpha = 0.16f)
        status == TaskStepStatus.REPLANNED || status == TaskStepStatus.DEGRADED ->
            HoneyAmber.copy(alpha = 0.16f)
        current && paused -> HoneyAmber.copy(alpha = 0.18f)
        current -> SakuraPink.copy(alpha = 0.16f)
        else -> CreamCard.copy(alpha = 0.72f)
    }
    Column(
        Modifier.width(72.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(fill)
                .border(
                    width = if (current) 1.5.dp else 1.dp,
                    color = accent,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (status == TaskStepStatus.DONE || settled) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = "已完成",
                    tint = MintGreen,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Text(
                    stepNo.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = if (current) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = if (current) InkPrimary else InkSecondary,
            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun TaskPillButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val contentColor = if (primary) Color.White else CoralRed
    Box(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (primary) brandBrush() else SolidColor(CreamCard.copy(alpha = 0.88f)))
            .border(
                width = 1.dp,
                color = if (primary) Color.Transparent else CoralRed.copy(alpha = 0.32f),
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(17.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text,
                color = contentColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/**
 * Reads the newest already-masked evidence frame for this run. The evidence store has its own
 * retention window and is keyed by the persisted task record, so a preview can never fall
 * back to a previous task's screen just because the current one has no image.
 */
@Composable
private fun rememberTaskScreenshot(
    recordId: Long?,
    stepNo: Int,
    status: TaskStepStatus?,
    enabled: Boolean
): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(
        initialValue = null,
        recordId,
        stepNo,
        status,
        enabled
    ) {
        value = if (!enabled) {
            null
        } else {
            withContext(Dispatchers.IO) {
                val id = recordId ?: return@withContext null
                val file = TaskEvidenceStore(File(context.filesDir, "task-evidence")).latest(id)
                    ?: return@withContext null
                val options = BitmapFactory.Options().apply { inSampleSize = 1 }
                BitmapFactory.decodeFile(file.absolutePath, options)?.asImageBitmap()
            }
        }
    }
    return bitmap
}
