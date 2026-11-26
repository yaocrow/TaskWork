package com.taskwork.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One execution attempt of a scheduled task. The task row keeps only the latest result, so
 * this table is the durable history shown by the detail screen.
 */
@Entity(
    tableName = "scheduled_task_runs",
    indices = [Index(value = ["taskId", "finishedAt"])]
)
data class ScheduledTaskRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    /** The planned slot this attempt belonged to. */
    val triggerAt: Long,
    val startedAt: Long,
    val finishedAt: Long,
    val status: String,
    val message: String? = null,
    val conversationId: Long? = null,
    val stepCount: Int = 0
) {
    val lifecycle: ScheduledTaskStatus get() = ScheduledTaskStatus.fromName(status)

    /** A clock change or corrupt row must not display a negative duration. */
    val durationMs: Long get() = (finishedAt - startedAt).coerceAtLeast(0L)
}
