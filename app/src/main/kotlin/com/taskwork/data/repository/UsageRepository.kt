package com.taskwork.data.repository

import com.taskwork.ai.provider.UsageSample
import com.taskwork.data.local.dao.UsageDao
import com.taskwork.data.local.entity.UsageRecordEntity
import kotlinx.coroutines.flow.Flow

/** Labels stored in [UsageRecordEntity.source]; the UI maps them to human-readable text. */
object UsageSource {
    const val PHONE = "phone"
    const val CHAT = "chat"
}

/**
 * Durable token accounting. Only usage returned by a provider is recorded; calls whose
 * protocol does not expose usage (for example some streaming replies) are simply absent
 * rather than estimated, so the totals never pretend to be exact when they are not.
 */
class UsageRepository(
    private val dao: UsageDao
) {
    fun observeAll(): Flow<List<UsageRecordEntity>> = dao.observeAll()

    suspend fun record(sample: UsageSample, source: String, now: Long = System.currentTimeMillis()): Long {
        val usage = sample.usage
        if (usage.billedTokens <= 0) return 0L
        return dao.insert(
            UsageRecordEntity(
                providerName = sample.providerName.ifBlank { "未命名 Provider" },
                modelName = sample.modelName,
                source = source,
                promptTokens = usage.promptTokens.coerceAtLeast(0),
                completionTokens = usage.completionTokens.coerceAtLeast(0),
                totalTokens = usage.billedTokens,
                costUsd = usage.costUsd.coerceAtLeast(0.0),
                createdAt = now
            )
        )
    }

    /** Keeps the local table bounded; 180 days is plenty for a usage trend screen. */
    suspend fun prune(now: Long = System.currentTimeMillis(), retentionDays: Long = 180L) {
        val cutoff = now - retentionDays * 24L * 60L * 60L * 1000L
        dao.deleteOlderThan(cutoff)
    }

    suspend fun clear() = dao.clear()
}