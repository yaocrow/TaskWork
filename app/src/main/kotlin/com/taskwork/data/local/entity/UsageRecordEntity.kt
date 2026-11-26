package com.taskwork.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One provider reply that returned usage. A task step and a chat turn are both one row, so a
 * later screen can aggregate by day/provider without re-parsing conversation history.
 *
 * No prompt or completion text is stored here; only token counts and a small provider label.
 */
@Entity(
    tableName = "usage_records",
    indices = [Index(value = ["createdAt"])]
)
data class UsageRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerName: String,
    val modelName: String,
    /** "phone" for agent runs, "chat" for ordinary conversation replies. */
    val source: String,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    /** Exact USD cost reported by the provider; 0 when the protocol does not return cost. */
    val costUsd: Double = 0.0,
    val createdAt: Long = 0L
) {
    val billedTokens: Int
        get() = if (totalTokens > 0) totalTokens else promptTokens + completionTokens
}