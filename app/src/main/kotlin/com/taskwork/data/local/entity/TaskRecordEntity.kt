package com.taskwork.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** A historical phone-control task / operation record shown on the home screen. */
@Entity(tableName = "task_records")
data class TaskRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** Full task text. [title] is truncated for display; retry needs the original prompt. */
    val taskPrompt: String? = null,
    val status: String,
    /** Conversation that owns this task; null for legacy or imported records. */
    val conversationId: Long? = null,
    val actionCount: Int = 0,
    /**
     * Persisted step statistics. [actionCount] is the agent's total step count; these
     * counters are the same values shown in the chat TaskPlanPanel. They let an old
     * conversation rebuild the statistics line after the process has died, when the
     * in-memory AgentEvent list is gone.
     */
    val stepTotal: Int = 0,
    val stepDone: Int = 0,
    val stepRetried: Int = 0,
    val stepDegraded: Int = 0,
    val stepFailed: Int = 0,
    val appPackage: String? = null,
    val summary: String? = null,
    /** Human-readable stage and step, e.g. "动作执行 · 第 3 步". */
    val diagnosisLocation: String? = null,
    val diagnosisDetail: String? = null,
    /** Newline-separated recent steps; failed lines start with "×". */
    val diagnosisSteps: String? = null,
    val totalTokens: Int = 0,
    val createdAt: Long = 0L,
    val finishedAt: Long? = null
)
