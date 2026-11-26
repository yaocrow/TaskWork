package com.taskwork.usage

import com.taskwork.data.local.entity.UsageRecordEntity
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Summed token usage for a period. Long avoids overflow on long-lived installs. */
data class UsageAggregate(
    val requestCount: Int = 0,
    val promptTokens: Long = 0L,
    val completionTokens: Long = 0L,
    val totalTokens: Long = 0L,
    /** Only summed when the provider returned an exact per-request cost. */
    val costUsd: Double = 0.0
) {
    val isEmpty: Boolean get() = requestCount == 0 || totalTokens == 0L
}

data class ProviderUsage(
    val providerName: String,
    val modelName: String,
    val requestCount: Int,
    val totalTokens: Long,
    val costUsd: Double = 0.0,
    /** Fraction of the last-30-day total, 0f when the period is empty. */
    val share: Float
)

data class DailyUsage(
    val label: String,
    val totalTokens: Long,
    val isToday: Boolean
)

data class UsageStats(
    val today: UsageAggregate = UsageAggregate(),
    val week: UsageAggregate = UsageAggregate(),
    val month: UsageAggregate = UsageAggregate(),
    val allTime: UsageAggregate = UsageAggregate(),
    val providers: List<ProviderUsage> = emptyList(),
    val daily: List<DailyUsage> = emptyList(),
    val recent: List<UsageRecordEntity> = emptyList()
)

/**
 * Pure aggregation so the trend screen and JVM tests share exactly one implementation.
 * Periods are calendar-based in the device time zone, not rolling 24-hour windows.
 */
object UsageStatsCalculator {

    private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    fun build(
        records: List<UsageRecordEntity>,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): UsageStats {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val weekStart = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        val monthStart = today.minusDays(29).atStartOfDay(zone).toInstant().toEpochMilli()

        val monthRecords = records.filter { it.createdAt >= monthStart }
        val monthTotal = aggregate(monthRecords).totalTokens

        val providerMap = linkedMapOf<Pair<String, String>, MutableUsage>()
        monthRecords.forEach { record ->
            val key = record.providerName to record.modelName
            val bucket = providerMap.getOrPut(key) { MutableUsage() }
            bucket.count += 1
            bucket.tokens += record.billedTokens
            bucket.cost += record.costUsd
        }
        val providers = providerMap.entries
            .map { (key, value) ->
                ProviderUsage(
                    providerName = key.first,
                    modelName = key.second,
                    requestCount = value.count,
                    totalTokens = value.tokens,
                    costUsd = value.cost,
                    share = if (monthTotal > 0) value.tokens.toFloat() / monthTotal else 0f
                )
            }
            .sortedByDescending { it.totalTokens }
            .take(8)

        val daily = (6 downTo 0).map { offset ->
            val day = today.minusDays(offset.toLong())
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val tokens = records.asSequence()
                .filter { it.createdAt >= start && it.createdAt < end }
                .sumOf { it.billedTokens.toLong() }
            DailyUsage(
                label = if (offset == 0) "今天" else WEEKDAYS[day.dayOfWeek.value - 1],
                totalTokens = tokens,
                isToday = offset == 0
            )
        }

        return UsageStats(
            today = aggregate(records.filter { it.createdAt >= todayStart }),
            week = aggregate(records.filter { it.createdAt >= weekStart }),
            month = aggregate(monthRecords),
            allTime = aggregate(records),
            providers = providers,
            daily = daily,
            recent = records.sortedByDescending { it.createdAt }.take(12)
        )
    }

    private fun aggregate(records: List<UsageRecordEntity>): UsageAggregate {
        var count = 0
        var prompt = 0L
        var completion = 0L
        var total = 0L
        var cost = 0.0
        records.forEach { record ->
            count += 1
            prompt += record.promptTokens
            completion += record.completionTokens
            total += record.billedTokens
            cost += record.costUsd
        }
        return UsageAggregate(count, prompt, completion, total, cost)
    }

    private class MutableUsage {
        var count: Int = 0
        var tokens: Long = 0L
        var cost: Double = 0.0
    }

    /** Chinese-friendly compact number: 1,234 / 1.2万 / 3.4亿. */
    fun formatTokens(value: Long): String = when {
        value >= 100_000_000L -> String.format(Locale.CHINA, "%.1f亿", value / 100_000_000.0)
        value >= 10_000L -> String.format(Locale.CHINA, "%.1f万", value / 10_000.0)
        else -> String.format(Locale.CHINA, "%,d", value)
    }

    /** Percentage shown next to the provider breakdown. */
    fun formatShare(share: Float): String =
        String.format(Locale.CHINA, "%.1f%%", (share * 100f).coerceIn(0f, 100f))

    /** USD with enough precision for sub-cent mobile requests. */
    fun formatCost(value: Double): String = when {
        value >= 1.0 -> String.format(Locale.US, "\$%.2f", value)
        value >= 0.01 -> String.format(Locale.US, "\$%.3f", value)
        else -> String.format(Locale.US, "\$%.4f", value)
    }
}