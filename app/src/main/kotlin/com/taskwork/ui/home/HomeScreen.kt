package com.taskwork.ui.home

import com.taskwork.core.ui.components.PopStickerButton
import com.taskwork.core.ui.components.TornBottomShape
import com.taskwork.core.ui.components.RubberStamp
import com.taskwork.core.ui.components.BarcodeStrip
import androidx.compose.foundation.Image
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.res.painterResource
import com.taskwork.R
import com.taskwork.core.ui.theme.PopYellow
import com.taskwork.core.ui.theme.PopCyan
import com.taskwork.core.ui.theme.PopPink
import com.taskwork.core.ui.theme.PopInk
import com.taskwork.core.ui.theme.PopShadow
import com.taskwork.core.ui.theme.CreamBackground
import com.taskwork.core.ui.components.popRays
import com.taskwork.core.ui.components.popHalftone
import com.taskwork.core.ui.components.StreakStars
import com.taskwork.core.ui.components.StickerBadge
import com.taskwork.core.ui.components.PopTicket
import com.taskwork.core.ui.components.PopFace
import com.taskwork.core.ui.components.PopButton
import com.taskwork.core.ui.components.LogCell
import com.taskwork.core.ui.components.CompanionWidget
import com.taskwork.core.ui.components.HazardBar
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.offset
import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.taskwork.core.di.appViewModelFactory
import com.taskwork.core.ui.components.GradientButton
import com.taskwork.core.ui.components.MascotAvatar
import com.taskwork.core.ui.components.MascotFullBody
import com.taskwork.core.ui.components.MascotPersona
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.brandBrush
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.CreamCard
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.HoneyAmberSoft
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.core.ui.theme.MintGreenSoft
import com.taskwork.core.ui.theme.SakuraPinkSoft
import com.taskwork.core.ui.theme.SkyBlue
import com.taskwork.core.ui.theme.SkyBlueSoft
import com.taskwork.data.local.entity.ConversationEntity
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.local.entity.TaskRecordEntity
import com.taskwork.phone.accessibility.AccessibilityStatus
import com.taskwork.ui.schedule.formatScheduleDateShort
import com.taskwork.usage.UsageStatsCalculator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
/**
 * Extra room below the last home card. This is content padding, not a clipped dock: the feed
 * keeps the full viewport height, so a card is never sliced by an empty band above the tab bar.
 */
private val HomeFeedBottomInset = 100.dp

@Composable
fun HomeScreen(
    onNewTask: () -> Unit,
    onOpenConversation: (Long) -> Unit,
    onOpenTaskRecord: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenScheduledTasks: () -> Unit
) {
    val context = LocalContext.current
    val viewModel: HomeViewModel = viewModel(factory = appViewModelFactory(context))

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshAccessibility()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val provider by viewModel.defaultProvider.collectAsStateWithLifecycle()
    val recentTasks by viewModel.recentTasks.collectAsStateWithLifecycle()
    val continueConversation by viewModel.continueConversation.collectAsStateWithLifecycle()
    val accessibilityEnabled by viewModel.accessibilityEnabled.collectAsStateWithLifecycle()
    // The bridge is the live truth; the secure setting can lag after an adb/app rebind.
    // Poll it here because the service may finish binding after Home is already composed.
    var liveConnected by remember { mutableStateOf(AccessibilityStatus.isConnected()) }
    LaunchedEffect(Unit) {
        while (true) {
            liveConnected = AccessibilityStatus.isConnected()
            delay(1_000)
        }
    }
    val accessibilityConnected = accessibilityEnabled || liveConnected
    val scheduledTasks by viewModel.scheduledTasks.collectAsStateWithLifecycle()
    val landscapeHome = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val dutyDays = remember(recentTasks) {
        val set = HashSet<Long>()
        val cal = Calendar.getInstance()
        recentTasks.forEach { r ->
            cal.timeInMillis = r.createdAt
            set.add(cal.get(Calendar.YEAR) * 1000L + cal.get(Calendar.DAY_OF_YEAR))
        }
        val now = Calendar.getInstance()
        var count = 0
        for (i in 0 until 7) {
            val c = now.clone() as Calendar
            c.add(Calendar.DAY_OF_YEAR, -i)
            if (set.contains(c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR))) {
                count++
            } else {
                break
            }
        }
        count
    }

    val feedState = rememberLazyListState()
    var deleteTarget by remember { mutableStateOf<TaskRecordEntity?>(null) }
    val companionVisible by remember {
        derivedStateOf {
            feedState.layoutInfo.totalItemsCount > 0 && !feedState.canScrollForward
        }
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = feedState,
        // Keep the list's full viewport height. Reserving the companion band with modifier
        // padding clipped cards and left a large empty strip above the tab bar. Content padding
        // keeps every card scrollable and leaves the companion a resting band only at the end.
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            bottom = HomeFeedBottomInset
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item { Spacer(Modifier.height(8.dp)) }
        item { BrandHeader(days = dutyDays) }
        item {
            if (landscapeHome) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    Box(Modifier.weight(1.15f)) { HomeHero(onNewTask = onNewTask) }
                    Box(Modifier.weight(1f)) { DutyTicket(recentTasks, onNewTask, onOpenTaskRecord) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    HomeHero(onNewTask = onNewTask)
                    DutyTicket(recentTasks, onNewTask, onOpenTaskRecord)
                }
            }
        }
        val dutyLog = recentTasks.filter { it.status == "COMPLETED" }.take(3)
        if (dutyLog.isNotEmpty()) {
            item { DutyLogRow(dutyLog, onOpenTaskRecord) { deleteTarget = it } }
        }
        continueConversation?.let { entity ->
            item { ContinueConversationCard(entity, onOpenConversation) }
        }
        item {
            ScheduleSummaryCard(
                tasks = scheduledTasks,
                onOpenScheduledTasks = onOpenScheduledTasks
            )
        }
        item {
            ProviderCard(
                providerText = provider?.let { "${it.name} · ${it.modelName}" },
                ready = provider != null,
                onClick = onOpenSettings
            )
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("最近任务", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "每一次完成，都留在这里",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
                PillBadge("${recentTasks.size} 条", SkyBlue)
            }
        }
        if (recentTasks.isEmpty()) {
            item { EmptyTasks(onNewTask = onNewTask) }
        } else {
            items(recentTasks) { record ->
                RecentRecordItem(
                    record = record,
                    onOpen = { onOpenTaskRecord(record.id) },
                    onDelete = { deleteTarget = record }
                )
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
        if (companionVisible) {
            CompanionWidget(
                modifier = Modifier.fillMaxSize(),
                bottomReserved = 8.dp,
                autoGreeting = false,
                bubbleInDock = true
            )
        }
    }
    deleteTarget?.let { record ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除这条值班记录？") },
            text = {
                Text(
                    "「${record.title}」会从最近值班记录和最近任务中移除，且不可恢复。" +
                        if (record.status == "RUNNING" || record.status == "APPROVAL") {
                            "任务仍在运行，删除记录不会停止任务。"
                        } else {
                            "对话内容不会被删除。"
                        }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteTaskRecord(record.id)
                        deleteTarget = null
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
private fun BrandHeader(days: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PopFace(size = 52.dp)
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "TaskWork",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "你的 AI 手机协作搭档",
                style = MaterialTheme.typography.bodyMedium,
                color = InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            StickerBadge("值班中")
            Spacer(Modifier.height(4.dp))
            StreakStars(filled = days, starSize = 14.dp, gap = 3.dp)
        }
    }
}

@Composable
private fun HomeHero(onNewTask: () -> Unit) {
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (landscape) 150.dp else 210.dp)
            .zIndex(2f)
    ) {
        Image(
            painter = painterResource(R.drawable.hero_banner),
            contentDescription = "TaskWork 知性搭档主视觉",
            contentScale = ContentScale.Crop,
            alignment = BiasAlignment(1f, -0.68f),
            modifier = Modifier.fillMaxSize().clip(TornBottomShape)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth(if (landscape) 0.52f else 0.60f)
                .padding(start = 16.dp, top = 14.dp, bottom = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(PopYellow)
                    .border(2.dp, PopShadow, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    "\u201c${MascotPersona.presenceLine(hour)}\u201d",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = PopShadow,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "今天想让我\n帮你做什么？",
                style = (if (landscape) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium).copy(
                    shadow = Shadow(PopInk, Offset(2f, 2f), 0f)
                ),
                color = Color.White,
                fontWeight = FontWeight.Black
            )
            if (!landscape) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "说出目标，我会先看清屏幕，再一步一步完成。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 2
                )
            }
        }
        PopStickerButton(
            text = "开始新任务",
            onClick = onNewTask,
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = (-10).dp, y = 18.dp)
        )
    }
}

@Composable
private fun HeroPresenceLine(hour: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(MintGreen)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            "“${MascotPersona.presenceLine(hour)}”",
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 11.sp,
                lineHeight = 15.sp
            ),
            color = InkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ContinueConversationCard(
    conversation: ConversationEntity,
    onOpen: (Long) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(0.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                    haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                    onOpen(conversation.id)
                }
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(SkyBlueSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.History,
                    contentDescription = null,
                    tint = SkyBlue,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "继续上次对话",
                    style = MaterialTheme.typography.labelSmall,
                    color = SkyBlue
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    conversation.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "最近更新 ${formatTime(conversation.updatedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = SkyBlue,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ScheduleSummaryCard(
    tasks: List<ScheduledTaskEntity>,
    onOpenScheduledTasks: () -> Unit
) {
    val next = tasks.minByOrNull { it.triggerAt }
    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp), onClick = onOpenScheduledTasks) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(HoneyAmberSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.DateRange,
                    contentDescription = null,
                    tint = HoneyAmber
                )
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("定时任务", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (next == null) {
                        "让 Agent 到点自己执行"
                    } else {
                        "下次 ${formatScheduleDateShort(next.triggerAt)} · ${next.repeat.label}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.size(8.dp))
            PillBadge(
                if (tasks.isEmpty()) "安排" else "${tasks.size} 项",
                if (tasks.isEmpty()) InkSecondary else HoneyAmber
            )
            Spacer(Modifier.size(2.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = InkSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun ProviderCard(providerText: String?, ready: Boolean, onClick: () -> Unit) {
    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (ready) SkyBlueSoft else HoneyAmber.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (ready) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = if (ready) SkyBlue else HoneyAmber
                )
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("当前选用模型", style = MaterialTheme.typography.titleMedium)
                Text(
                    providerText ?: "还没有配置 AI Provider",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.size(8.dp))
            PillBadge(
                if (ready) "已就绪" else "待配置",
                if (ready) MintGreen else HoneyAmber
            )
            Spacer(Modifier.size(2.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = InkSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun PermissionCard(enabled: Boolean, onOpenSettings: () -> Unit) {
    SakuraCard(corner = 22.dp, contentPadding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (enabled) MintGreenSoft else SakuraPinkSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (enabled) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = if (enabled) MintGreen else CoralRed
                )
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("手机操控权限", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (enabled) "无障碍服务已开启并连接"
                    else "需要在系统设置中手动授权",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }
            Spacer(Modifier.size(8.dp))
            PillBadge(
                if (enabled) "已连接" else "未连接",
                if (enabled) MintGreen else CoralRed
            )
        }
        if (!enabled) {
            Spacer(Modifier.height(14.dp))
            GradientButton("去开启权限", onClick = onOpenSettings)
        }
    }
}

@Composable
private fun EmptyTasks(onNewTask: () -> Unit) {
    SakuraCard(
        corner = 22.dp,
        contentPadding = PaddingValues(16.dp),
        onClick = onNewTask
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MascotAvatar(size = 66.dp, contentDescription = null)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("还没有任务记录", style = MaterialTheme.typography.titleMedium)
                Text(
                    "点这里，从第一句话开始吧",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(brandBrush()),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = Color.White)
            }
        }
    }
}

@Composable
private fun RecentRecordItem(
    record: TaskRecordEntity,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = statusColor(record.status)
    val conversationId = record.conversationId?.takeIf { it > 0L }
    SakuraCard(
        corner = 22.dp,
        contentPadding = PaddingValues(16.dp),
        onClick = onOpen
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.History,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.size(11.dp))
            Text(
                record.title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.size(8.dp))
            StatusBadge(record.status)
            Spacer(Modifier.size(4.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "查看任务详情",
                tint = InkSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
        record.diagnosisLocation?.takeIf { it.isNotBlank() }?.let { location ->
            Spacer(Modifier.height(9.dp))
            Text(
                "诊断：$location",
                style = MaterialTheme.typography.labelMedium,
                color = if (record.status == "COMPLETED") InkSecondary else accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TaskRecordPresentation.resultSummary(record)?.let { summary ->
            Spacer(Modifier.height(9.dp))
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                color = InkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(9.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildString {
                    append(
                        TaskRecordPresentation.stepStatsText(record)
                            ?: "动作 ${record.actionCount}"
                    )
                    record.appPackage?.let { append(" · $it") }
                    if (record.totalTokens > 0) {
                        append(" · ${UsageStatsCalculator.formatTokens(record.totalTokens.toLong())} tokens")
                    }
                    if (conversationId != null) {
                        append(" · 可回到对话")
                    } else {
                        append(" · 点按查看详情")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.size(8.dp))
            Text(
                formatTime(record.createdAt),
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
            Spacer(Modifier.size(6.dp))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(CoralRed.copy(alpha = 0.12f))
                    .semantics { contentDescription = "删除任务记录" }
                    .clickable(
                        role = androidx.compose.ui.semantics.Role.Button,
                        onClickLabel = "删除任务记录"
                    ) { onDelete() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.DeleteOutline,
                    contentDescription = null,
                    tint = CoralRed,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
internal fun statusColor(status: String): Color = when (status) {
    "COMPLETED" -> MintGreen
    "NOT_FOUND" -> HoneyAmber
    "RUNNING" -> SkyBlue
    "APPROVAL", "FORBIDDEN", "MODEL_ERROR", "DEVICE_ERROR", "FAILED" -> CoralRed
    "CANCELLED" -> InkSecondary
    "NO_PROGRESS" -> HoneyAmber
    else -> HoneyAmber
}

@Composable
internal fun StatusBadge(status: String) {
    when (status) {
        "COMPLETED" -> PillBadge("已完成", MintGreen)
        "NOT_FOUND" -> PillBadge("未找到", HoneyAmber)
        "CANCELLED" -> PillBadge("已取消", InkSecondary)
        "BUDGET" -> PillBadge("超出预算", HoneyAmber)
        "TIMEOUT" -> PillBadge("超时", HoneyAmber)
        "APPROVAL", "FORBIDDEN" -> PillBadge("安全拦截", CoralRed)
        "SECURE_WINDOW" -> PillBadge("安全暂停", HoneyAmber)
        "MODEL_ERROR" -> PillBadge("模型错误", CoralRed)
        "NO_PROGRESS" -> PillBadge("没有进展", HoneyAmber)
        "DEVICE_ERROR" -> PillBadge("设备错误", CoralRed)
        "BUSY" -> PillBadge("设备忙", HoneyAmber)
        "RUNNING" -> PillBadge("运行中", SkyBlue)
        "INTERRUPTED" -> PillBadge("被中断", HoneyAmber)
        "VISION_REQUIRED" -> PillBadge("需要 Vision", HoneyAmber)
        "FAILED" -> PillBadge("失败", CoralRed)
        else -> PillBadge(status, MaterialTheme.colorScheme.primary)
    }
}

internal fun formatTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

@Composable
private fun DutyTicket(
    records: List<TaskRecordEntity>,
    onNewTask: () -> Unit,
    onOpen: (Long) -> Unit
) {
    val current = records.firstOrNull { it.status == "RUNNING" || it.status == "APPROVAL" }
        ?: records.firstOrNull()
    val stub = when (current?.status) {
        null -> "待命"
        "RUNNING" -> "运行中"
        "APPROVAL" -> "待接管"
        "COMPLETED" -> "已完成"
        else -> "值班中"
    }
    Box {
    PopTicket(
        stubText = stub,
        onClick = { if (current != null) onOpen(current.id) else onNewTask() }
    ) {
        Text(
            current?.title ?: "还没有任务，从第一句话开始",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Black,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(CreamBackground)
                .border(2.dp, PopInk, RoundedCornerShape(10.dp))
                .padding(8.dp)
        ) {
            Text(
                current?.let { TaskRecordPresentation.resultSummary(it) }
                    ?: "计划写好啦：你确认后我就出发。",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                current?.let { TaskRecordPresentation.stepStatsText(it) ?: "动作 ${it.actionCount}" } ?: "0 步",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                color = PopPink
            )
            Spacer(Modifier.width(8.dp))
            HazardBar(
                progress = current?.let { if (it.status == "COMPLETED") 1f else 0.35f } ?: 0f,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        BarcodeStrip()
    }
    if (current?.status == "COMPLETED") {
        RubberStamp(
            "已完成",
            modifier = Modifier.align(Alignment.TopEnd).offset(x = (-6).dp, y = 4.dp)
        )
    }
    }
}

@Composable
private fun DutyLogRow(
    records: List<TaskRecordEntity>,
    onOpen: (Long) -> Unit,
    onDelete: (TaskRecordEntity) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 8.dp
        val minCellWidth = 152.dp
        val requiredWidth = minCellWidth * records.size.toFloat() +
            gap * (records.size - 1).coerceAtLeast(0).toFloat()
        if (maxWidth >= requiredWidth) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                records.forEachIndexed { idx, r ->
                    LogCell(
                        time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(r.createdAt)),
                        title = r.title,
                        modifier = Modifier.weight(1f),
                        tilt = if (idx % 2 == 0) -1.6f else 1.4f,
                        onClick = { onOpen(r.id) },
                        onDelete = { onDelete(r) }
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "最近值班记录",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        color = PopInk
                    )
                    Spacer(Modifier.weight(1f))
                    StickerBadge("横滑看全部", color = PopCyan, rotate = 2f)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    itemsIndexed(records, key = { _, r -> r.id }) { idx, r ->
                        LogCell(
                            time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(r.createdAt)),
                            title = r.title,
                            modifier = Modifier.width(minCellWidth),
                            tilt = if (idx % 2 == 0) -1.6f else 1.4f,
                            onClick = { onOpen(r.id) },
                            onDelete = { onDelete(r) }
                        )
                    }
                }
            }
        }
    }
}
