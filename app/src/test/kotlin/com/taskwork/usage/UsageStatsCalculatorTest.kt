package com.taskwork.usage

import com.taskwork.data.local.entity.UsageRecordEntity
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageStatsCalculatorTest {

    private val zone = ZoneId.of("UTC")
    private val now = Instant.parse("2026-11-13T12:00:00Z").toEpochMilli()

    private fun record(
        daysAgo: Long,
        provider: String = "OpenAI",
        model: String = "gpt-4o",
        prompt: Int = 100,
        completion: Int = 50,
        total: Int = 0,
        cost: Double = 0.0
    ): UsageRecordEntity {
        val created = Instant.parse("2026-11-13T12:00:00Z")
            .minusSeconds(daysAgo * 24 * 60 * 60)
            .toEpochMilli()
        return UsageRecordEntity(
            providerName = provider,
            modelName = model,
            source = "phone",
            promptTokens = prompt,
            completionTokens = completion,
            totalTokens = total,
            costUsd = cost,
            createdAt = created
        )
    }

    @Test
    fun calendarPeriodsAreSeparate() {
        val stats = UsageStatsCalculator.build(
            listOf(
                record(0),
                record(3),
                record(10),
                record(40)
            ),
            now = now,
            zone = zone
        )
        assertEquals(1, stats.today.requestCount)
        assertEquals(150L, stats.today.totalTokens)
        assertEquals(2, stats.week.requestCount)
        assertEquals(3, stats.month.requestCount)
        assertEquals(4, stats.allTime.requestCount)
    }

    @Test
    fun providerBreakdownIsSortedAndSharesSumToOne() {
        val stats = UsageStatsCalculator.build(
            listOf(
                record(0, provider = "A", total = 300),
                record(1, provider = "A", total = 100),
                record(2, provider = "B", total = 600)
            ),
            now = now,
            zone = zone
        )
        assertEquals("B", stats.providers.first().providerName)
        assertEquals(600L, stats.providers.first().totalTokens)
        val share = stats.providers.sumOf { it.share.toDouble() }
        assertTrue(share > 0.99 && share < 1.01)
    }

    @Test
    fun dailySeriesHasSevenDaysEndingToday() {
        val stats = UsageStatsCalculator.build(listOf(record(0, total = 42)), now = now, zone = zone)
        assertEquals(7, stats.daily.size)
        assertEquals("今天", stats.daily.last().label)
        assertEquals(42L, stats.daily.last().totalTokens)
        assertTrue(stats.daily.last().isToday)
    }

    @Test
    fun missingTotalIsDerivedWithoutDoubleCounting() {
        val stats = UsageStatsCalculator.build(
            listOf(record(0, prompt = 120, completion = 30, total = 0)),
            now = now,
            zone = zone
        )
        assertEquals(150L, stats.today.totalTokens)
    }

    @Test
    fun reportedCostIsSummedPerPeriodAndProvider() {
        val stats = UsageStatsCalculator.build(
            listOf(
                record(0, provider = "OpenRouter", total = 100, cost = 0.002),
                record(1, provider = "OpenRouter", total = 200, cost = 0.003),
                record(2, provider = "Plain", total = 300, cost = 0.0)
            ),
            now = now,
            zone = zone
        )
        assertEquals(0.005, stats.month.costUsd, 0.000001)
        assertEquals(0.005, stats.providers.first { it.providerName == "OpenRouter" }.costUsd, 0.000001)
        assertEquals(0.0, stats.providers.first { it.providerName == "Plain" }.costUsd, 0.000001)
    }

    @Test
    fun formattingUsesReadableChineseUnits() {
        assertEquals("999", UsageStatsCalculator.formatTokens(999))
        assertEquals("1.2万", UsageStatsCalculator.formatTokens(12_345))
        assertEquals("1.0亿", UsageStatsCalculator.formatTokens(100_000_000))
        assertEquals("50.0%", UsageStatsCalculator.formatShare(0.5f))
        assertEquals("\$0.012", UsageStatsCalculator.formatCost(0.012))
        assertEquals("\$1.23", UsageStatsCalculator.formatCost(1.234))
    }
}