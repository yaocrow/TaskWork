package com.taskwork.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** How a scheduled task repeats after a run. */
enum class ScheduleRepeat(val label: String, val description: String) {
    NONE("不重复", "到点执行一次"),
    DAILY("每天", "每天同一时间执行"),
    WEEKLY("每周", "每周同一天同一时间执行");

    /**
     * Next occurrence after [triggerAt], moved forward until it is strictly after [now].
     * Uses the local calendar so daylight-saving transitions keep the wall-clock time.
     */
    fun nextAfter(triggerAt: Long, now: Long = System.currentTimeMillis()): Long {
        if (this == NONE) return 0L
        val zone = ZoneId.systemDefault()
        var next: ZonedDateTime = Instant.ofEpochMilli(triggerAt).atZone(zone)
        do {
            next = when (this) {
                DAILY -> next.plusDays(1)
                WEEKLY -> next.plusWeeks(1)
                NONE -> return 0L
            }
        } while (next.toInstant().toEpochMilli() <= now)
        return next.toInstant().toEpochMilli()
    }

    /**
     * The next slot to persist after a run. A manual "run now" before the planned slot keeps
     * that slot; a run that started at/after its slot advances the calendar.
     */
    fun nextSlotAfterRun(triggerAt: Long, now: Long): Long =
        if (this != NONE && triggerAt > now) triggerAt else nextAfter(triggerAt, now)

    companion object {
        fun fromName(raw: String?): ScheduleRepeat =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

/** Lifecycle of a scheduled Agent task. */
enum class ScheduledTaskStatus(val label: String) {
    SCHEDULED("等待执行"),
    RUNNING("执行中"),
    SUCCEEDED("已完成"),
    FAILED("执行失败"),
    CANCELLED("已取消"),
    INTERRUPTED("被系统中断");

    val isFinished: Boolean get() = this == SUCCEEDED || this == FAILED || this == INTERRUPTED

    companion object {
        fun fromName(raw: String?): ScheduledTaskStatus =
            entries.firstOrNull { it.name == raw } ?: SCHEDULED
    }
}

@Entity(tableName = "scheduled_tasks")
data class ScheduledTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val prompt: String,
    /** Next planned execution time. For a repeating task this rolls forward after each run. */
    val triggerAt: Long,
    val repeatRule: String = ScheduleRepeat.NONE.name,
    val status: String = ScheduledTaskStatus.SCHEDULED.name,
    /** Provider chosen when the task was created; 0 means "use the current default". */
    val providerId: Long = 0,
    val providerName: String = "",
    val modelName: String = "",
    /** The conversation created by the first execution; later repeats reuse it. */
    val conversationId: Long? = null,
    val createdAt: Long = 0,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val lastRunMessage: String? = null,
    val lastRunStatus: String? = null,
    val runCount: Int = 0
) {
    val repeat: ScheduleRepeat get() = ScheduleRepeat.fromName(repeatRule)
    val lifecycle: ScheduledTaskStatus get() = ScheduledTaskStatus.fromName(status)
}
