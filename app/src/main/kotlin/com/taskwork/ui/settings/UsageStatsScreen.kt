package com.taskwork.ui.settings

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.taskwork.core.di.appContainer
import com.taskwork.core.ui.components.PillBadge
import com.taskwork.core.ui.components.SakuraCard
import com.taskwork.core.ui.components.TaskWorkTopBar
import com.taskwork.core.ui.components.brandBrush
import com.taskwork.core.ui.theme.CoralRed
import com.taskwork.core.ui.theme.HoneyAmber
import com.taskwork.core.ui.theme.InkSecondary
import com.taskwork.core.ui.theme.Lavender
import com.taskwork.core.ui.theme.MintGreen
import com.taskwork.core.ui.theme.SakuraPink
import com.taskwork.core.ui.theme.SkyBlue
import com.taskwork.data.local.entity.UsageRecordEntity
import com.taskwork.data.repository.UsageSource
import com.taskwork.usage.DailyUsage
import com.taskwork.usage.ProviderUsage
import com.taskwork.usage.UsageAggregate
import com.taskwork.usage.UsageStats
import com.taskwork.usage.UsageStatsCalculator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Local-only token accounting. It shows what providers actually returned; streaming replies
 * that do not include usage are left out rather than estimated from character counts.
 */
@Composable
fun UsageStatsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val factory = viewModelFactory {
        initializer {
            UsageStatsViewModel(context.appContainer().usageRepository)
        }
    }
    val viewModel: UsageStatsViewModel = viewModel(factory = factory)
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            TaskWorkTopBar(
                title = "Token 用量",
                subtitle = "本机统计 · 不上传提示词和回复正文",
                horizontalPadding = 0.dp,
                onBack = onBack
            )
        }

        item {
            SakuraCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("统计口径", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    PillBadge("本地存储", MintGreen)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "记录服务商返回 usage 的手机任务和对话请求，只保存 token 数、Provider、模型与时间。" +
                        "流式对话会在服务商回传 usage 时自动记录；协议没有 usage 时仍不做字数估算。" +
                        "费用只在使用服务商回传 cost 时显示（例如 OpenRouter），其余显示 token。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillBadge("${stats.allTime.requestCount} 次请求", HoneyAmber)
                    PillBadge("保留 180 天", Lavender)
                }
            }
        }

        item {
            SakuraCard {
                Text("用量概览", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PeriodTile("今日", stats.today, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    PeriodTile("近 7 天", stats.week, SkyBlue, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PeriodTile("近 30 天", stats.month, Lavender, Modifier.weight(1f))
                    PeriodTile("全部", stats.allTime, MintGreen, Modifier.weight(1f))
                }
            }
        }

        item {
            SakuraCard {
                Text("最近 7 天", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(14.dp))
                WeeklyBars(stats.daily)
            }
        }

        if (stats.providers.isNotEmpty()) {
            item {
                SakuraCard {
                    Text("按 Provider / 模型", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "近 30 天，按消耗 token 从高到低排列。",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    stats.providers.forEachIndexed { index, provider ->
                        if (index > 0) Spacer(Modifier.height(14.dp))
                        ProviderRow(provider)
                    }
                }
            }
        }

        item {
            SakuraCard {
                Text("最近记录", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                if (stats.recent.isEmpty()) {
                    Text(
                        "还没有记录。完成一次手机任务，或使用不支持流式的模型聊一次，这里就会出现用量。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary
                    )
                } else {
                    stats.recent.forEachIndexed { index, record ->
                        if (index > 0) Spacer(Modifier.height(10.dp))
                        RecentRow(record)
                    }
                }
            }
        }

        item {
            TextButton(
                onClick = { confirmClear = true },
                modifier = Modifier.fillMaxWidth(),
                enabled = stats.allTime.requestCount > 0
            ) {
                Text("清空本地用量统计", color = CoralRed)
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空用量统计？") },
            text = { Text("只会删除本机保存的 token 记录，不影响对话、任务记录和 Provider 配置。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clear()
                    confirmClear = false
                }) { Text("清空", color = CoralRed) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun PeriodTile(
    label: String,
    aggregate: UsageAggregate,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(tint.copy(alpha = 0.10f))
            .padding(12.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = InkSecondary)
        Spacer(Modifier.height(3.dp))
        Text(
            UsageStatsCalculator.formatTokens(aggregate.totalTokens),
            style = MaterialTheme.typography.headlineSmall,
            color = tint
        )
        Text(
            "${aggregate.requestCount} 次请求",
            style = MaterialTheme.typography.labelSmall,
            color = InkSecondary
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "入 ${UsageStatsCalculator.formatTokens(aggregate.promptTokens)} · " +
                "出 ${UsageStatsCalculator.formatTokens(aggregate.completionTokens)}",
            style = MaterialTheme.typography.labelSmall,
            color = InkSecondary
        )
        if (aggregate.costUsd > 0.0) {
            Text(
                "费用 ${UsageStatsCalculator.formatCost(aggregate.costUsd)}",
                style = MaterialTheme.typography.labelSmall,
                color = HoneyAmber
            )
        }
    }
}

@Composable
private fun WeeklyBars(days: List<DailyUsage>) {
    val max = days.maxOfOrNull { it.totalTokens }?.coerceAtLeast(1L) ?: 1L
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        days.forEach { day ->
            val ratio = (day.totalTokens.toFloat() / max).coerceIn(0f, 1f)
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    if (day.totalTokens > 0) UsageStatsCalculator.formatTokens(day.totalTokens) else "·",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (day.isToday) MaterialTheme.colorScheme.primary else InkSecondary,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width(22.dp)
                        .height((8 + 72 * ratio).dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (day.isToday) brandBrush()
                            else androidx.compose.ui.graphics.SolidColor(SkyBlue.copy(alpha = 0.30f))
                        )
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    day.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (day.isToday) MaterialTheme.colorScheme.primary else InkSecondary
                )
            }
        }
    }
}

@Composable
private fun ProviderRow(provider: ProviderUsage) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(provider.providerName, style = MaterialTheme.typography.bodyLarge)
                Text(
                    provider.modelName.ifBlank { "未标注模型" } +
                        " · ${provider.requestCount} 次 · " +
                        UsageStatsCalculator.formatShare(provider.share),
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    UsageStatsCalculator.formatTokens(provider.totalTokens),
                    style = MaterialTheme.typography.titleMedium,
                    color = Lavender
                )
                if (provider.costUsd > 0.0) {
                    Text(
                        UsageStatsCalculator.formatCost(provider.costUsd),
                        style = MaterialTheme.typography.labelSmall,
                        color = HoneyAmber
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(InkSecondary.copy(alpha = 0.12f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(provider.share.coerceIn(0.02f, 1f))
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(brandBrush())
            )
        }
    }
}

@Composable
private fun RecentRow(record: UsageRecordEntity) {
    val formatter = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm") }
    val time = remember(record.createdAt) {
        Instant.ofEpochMilli(record.createdAt)
            .atZone(ZoneId.systemDefault())
            .format(formatter)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "${record.providerName} · ${record.modelName.ifBlank { "未标注模型" }}",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "$time · ${if (record.source == UsageSource.PHONE) "手机任务" else "对话"}",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                UsageStatsCalculator.formatTokens(record.billedTokens.toLong()),
                style = MaterialTheme.typography.bodyMedium,
                color = SkyBlue
            )
            if (record.costUsd > 0.0) {
                Text(
                    UsageStatsCalculator.formatCost(record.costUsd),
                    style = MaterialTheme.typography.labelSmall,
                    color = HoneyAmber
                )
            }
        }
    }
}