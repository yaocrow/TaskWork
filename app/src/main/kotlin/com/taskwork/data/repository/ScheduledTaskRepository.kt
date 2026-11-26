package com.taskwork.data.repository

import com.taskwork.data.local.dao.ScheduledTaskDao
import com.taskwork.data.local.dao.ScheduledTaskRunDao
import com.taskwork.data.local.entity.ScheduleRepeat
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.local.entity.ScheduledTaskRunEntity
import com.taskwork.data.local.entity.ScheduledTaskStatus
import com.taskwork.schedule.ScheduledTaskScheduler
import kotlinx.coroutines.flow.Flow

/**
 * Durable scheduled-task state. Every transition that changes the next trigger also updates
 * the alarm/WorkManager pair, so the database stays the source of truth and the scheduler is
 * a pure projection of it.
 */
class ScheduledTaskRepository(
    private val dao: ScheduledTaskDao,
    private val runDao: ScheduledTaskRunDao,
    private val scheduler: ScheduledTaskScheduler
) {

    fun observeAll(): Flow<List<ScheduledTaskEntity>> = dao.observeAll()

    fun observeTask(id: Long): Flow<ScheduledTaskEntity?> = dao.observeById(id)

    fun observeRuns(id: Long): Flow<List<ScheduledTaskRunEntity>> = runDao.observeByTask(id)

    suspend fun get(id: Long): ScheduledTaskEntity? = dao.getById(id)

    suspend fun create(
        prompt: String,
        title: String,
        triggerAt: Long,
        repeat: ScheduleRepeat,
        providerId: Long,
        providerName: String,
        modelName: String,
        conversationId: Long? = null,
        now: Long = System.currentTimeMillis()
    ): Long {
        val safeTrigger = triggerAt.coerceAtLeast(now + 30_000L)
        val task = ScheduledTaskEntity(
            title = title.trim().ifBlank { prompt.trim().take(28) },
            prompt = prompt.trim(),
            triggerAt = safeTrigger,
            repeatRule = repeat.name,
            status = ScheduledTaskStatus.SCHEDULED.name,
            providerId = providerId,
            providerName = providerName,
            modelName = modelName,
            conversationId = conversationId?.takeIf { it > 0L },
            createdAt = now
        )
        val id = dao.insert(task)
        scheduler.schedule(task.copy(id = id))
        return id
    }

    suspend fun markRunning(id: Long, startedAt: Long = System.currentTimeMillis()) {
        dao.markRunning(id, startedAt)
    }

    /** Edits an existing task and re-queues it under the new trigger. */
    suspend fun update(
        id: Long,
        prompt: String,
        title: String,
        triggerAt: Long,
        repeat: ScheduleRepeat,
        providerId: Long,
        providerName: String,
        modelName: String,
        now: Long = System.currentTimeMillis()
    ): ScheduledTaskEntity? {
        val task = dao.getById(id) ?: return null
        if (task.lifecycle == ScheduledTaskStatus.RUNNING) return null
        val safeTrigger = triggerAt.coerceAtLeast(now + 30_000L)
        val updated = task.copy(
            title = title.trim().ifBlank { prompt.trim().take(28) },
            prompt = prompt.trim(),
            triggerAt = safeTrigger,
            repeatRule = repeat.name,
            status = ScheduledTaskStatus.SCHEDULED.name,
            providerId = providerId,
            providerName = providerName,
            modelName = modelName,
            startedAt = null,
            finishedAt = null
        )
        dao.update(updated)
        scheduler.cancel(id)
        scheduler.schedule(updated)
        return updated
    }

    suspend fun bindConversation(id: Long, conversationId: Long) {
        val task = dao.getById(id) ?: return
        dao.update(task.copy(conversationId = conversationId))
    }

    /**
     * Persists one execution outcome. A repeating task rolls its next trigger forward and
     * returns to SCHEDULED while retaining the last result; a one-shot task becomes terminal.
     */
    suspend fun finish(
        id: Long,
        status: ScheduledTaskStatus,
        message: String?,
        steps: Int = 0,
        now: Long = System.currentTimeMillis()
    ): ScheduledTaskEntity? {
        val task = dao.getById(id) ?: return null
        if (task.lifecycle == ScheduledTaskStatus.CANCELLED) return task
        val summary = message?.trim()?.take(2_000)?.ifBlank { null }
        recordRun(
            task = task,
            status = status,
            message = summary,
            startedAt = task.startedAt ?: now,
            finishedAt = now,
            steps = steps
        )
        val repeat = task.repeat
        if (repeat != ScheduleRepeat.NONE) {
            // A manual "run now" before the next slot must not consume that slot. Only a run
            // that actually reached (or passed) its planned time advances the calendar.
            val next = repeat.nextSlotAfterRun(task.triggerAt, now)
            val updated = task.copy(
                status = ScheduledTaskStatus.SCHEDULED.name,
                triggerAt = next,
                startedAt = null,
                finishedAt = now,
                lastRunStatus = status.name,
                lastRunMessage = summary
            )
            dao.update(updated)
            // This runs inside the worker that just completed. Append keeps that worker alive
            // while queueing the next slot; REPLACE would cancel the current unique work.
            scheduler.schedule(updated, replaceExisting = false, appendAfterCurrent = true)
            return updated
        }
        val updated = task.copy(
            status = status.name,
            finishedAt = now,
            startedAt = null,
            lastRunStatus = status.name,
            lastRunMessage = summary
        )
        dao.update(updated)
        return updated
    }

    suspend fun cancel(id: Long, now: Long = System.currentTimeMillis()) {
        val task = dao.getById(id) ?: return
        if (task.lifecycle == ScheduledTaskStatus.RUNNING) return
        dao.markCancelled(id, now)
        scheduler.cancel(id)
    }

    suspend fun delete(id: Long) {
        scheduler.cancel(id)
        runDao.deleteByTask(id)
        dao.deleteById(id)
    }

    suspend fun runNow(id: Long) {
        val task = dao.getById(id) ?: return
        if (task.lifecycle != ScheduledTaskStatus.SCHEDULED) return
        scheduler.triggerNow(id)
    }

    /**
     * Called on app start: WorkManager persists, but re-projecting is cheap and heals drift.
     * Use [replaceExisting] = false on startup so a worker that has just begun is never
     * cancelled by a concurrent reschedule; the permission screen uses the default replace.
     */
    suspend fun rescheduleAll(replaceExisting: Boolean = true) {
        dao.getScheduled().forEach { scheduler.schedule(it, replaceExisting) }
    }

    /**
     * A RUNNING row can only be left behind by process death or force-stop. Recover it so the
     * list never shows a permanent spinner; repeating tasks continue with their next slot.
     */
    suspend fun recoverInterrupted(now: Long = System.currentTimeMillis()) {
        val interrupted = dao.getRunning()
        interrupted.forEach { task ->
            val message = "上次执行被系统中断（应用进程退出）"
            recordRun(
                task = task,
                status = ScheduledTaskStatus.INTERRUPTED,
                message = message,
                startedAt = task.startedAt ?: now,
                finishedAt = now,
                steps = 0
            )
            if (task.repeat != ScheduleRepeat.NONE) {
                val next = task.repeat.nextSlotAfterRun(task.triggerAt, now)
                val updated = task.copy(
                    status = ScheduledTaskStatus.SCHEDULED.name,
                    triggerAt = next,
                    startedAt = null,
                    finishedAt = now,
                    lastRunStatus = ScheduledTaskStatus.INTERRUPTED.name,
                    lastRunMessage = message
                )
                dao.update(updated)
                scheduler.schedule(updated)
            } else {
                dao.update(
                    task.copy(
                        status = ScheduledTaskStatus.INTERRUPTED.name,
                        startedAt = null,
                        finishedAt = now,
                        lastRunStatus = ScheduledTaskStatus.INTERRUPTED.name,
                        lastRunMessage = message
                    )
                )
            }
        }
    }

    private suspend fun recordRun(
        task: ScheduledTaskEntity,
        status: ScheduledTaskStatus,
        message: String?,
        startedAt: Long,
        finishedAt: Long,
        steps: Int
    ) {
        // History is best-effort: a failed insert must never leave the task row RUNNING.
        runCatching {
            runDao.insert(
                ScheduledTaskRunEntity(
                    taskId = task.id,
                    triggerAt = task.triggerAt,
                    startedAt = startedAt,
                    finishedAt = finishedAt,
                    status = status.name,
                    message = message,
                    conversationId = task.conversationId,
                    stepCount = steps.coerceAtLeast(0)
                )
            )
            runDao.trimToLatest(task.id, MAX_RUN_HISTORY)
        }
    }

    companion object {
        /** Keep the detail screen useful without letting a daily task grow forever. */
        private const val MAX_RUN_HISTORY = 100
    }
}
