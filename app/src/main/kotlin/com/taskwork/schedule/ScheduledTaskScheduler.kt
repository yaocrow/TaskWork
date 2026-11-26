package com.taskwork.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.local.entity.ScheduledTaskStatus
import java.util.concurrent.TimeUnit

/**
 * Owns the two clocks behind a scheduled task:
 *  - an exact AlarmManager alarm for a prompt wake-up when the user has granted exact alarms;
 *  - a WorkManager fallback that survives reboot/process death. With exact-alarm access it
 *    is queued about 15 minutes after the requested time as a safety net; without it, the
 *    fallback becomes the primary trigger and may be deferred by Doze/battery policy.
 *
 * The alarm only enqueues an expedited Worker; the Worker itself owns the foreground execution.
 * This keeps alarm receiver code tiny and lets WorkManager deduplicate retries.
 */
class ScheduledTaskScheduler(private val context: Context) {

    fun schedule(
        task: ScheduledTaskEntity,
        replaceExisting: Boolean = true,
        appendAfterCurrent: Boolean = false
    ) {
        if (task.lifecycle != ScheduledTaskStatus.SCHEDULED) return
        val now = System.currentTimeMillis()
        if (task.triggerAt <= now) {
            triggerNow(task.id)
            return
        }
        enqueueFallback(task, replaceExisting, appendAfterCurrent)
        if (canScheduleExact()) {
            setExactAlarm(task)
        } else {
            cancelAlarm(task.id)
        }
    }

    fun triggerNow(id: Long) {
        cancelAlarm(id)
        val request = OneTimeWorkRequestBuilder<ScheduledTaskWorker>()
            .setInputData(workDataOf(ScheduledTaskWorker.KEY_TASK_ID to id))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(TAG)
            .build()
        runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueName(id),
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    fun cancel(id: Long) {
        runCatching {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueName(id))
        }
        cancelAlarm(id)
    }

    fun canScheduleExact(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val manager = context.getSystemService(AlarmManager::class.java) ?: return false
        return manager.canScheduleExactAlarms()
    }

    private fun enqueueFallback(
        task: ScheduledTaskEntity,
        replaceExisting: Boolean,
        appendAfterCurrent: Boolean
    ) {
        val now = System.currentTimeMillis()
        // When an exact alarm exists, WorkManager is a safety net rather than the primary
        // trigger. With no exact permission it becomes the trigger itself.
        val grace = if (canScheduleExact()) EXACT_FALLBACK_GRACE_MS else 0L
        val delay = (task.triggerAt + grace - now).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<ScheduledTaskWorker>()
            .setInputData(workDataOf(ScheduledTaskWorker.KEY_TASK_ID to task.id))
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .addTag(TAG)
            .build()
        val policy = when {
            // Called from inside the current worker when rolling a repeating task forward.
            // REPLACE would cancel the worker that is still finishing its own run.
            appendAfterCurrent -> ExistingWorkPolicy.APPEND_OR_REPLACE
            replaceExisting -> ExistingWorkPolicy.REPLACE
            else -> ExistingWorkPolicy.KEEP
        }
        runCatching {
            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueName(task.id),
                policy,
                request
            )
        }
    }

    private fun setExactAlarm(task: ScheduledTaskEntity) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            manager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                task.triggerAt,
                alarmIntent(task.id)
            )
        }
    }

    private fun cancelAlarm(id: Long) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching { manager.cancel(alarmIntent(id)) }
    }

    private fun alarmIntent(id: Long): PendingIntent {
        val requestCode = (id and 0x7FFF_FFFFL).toInt()
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, ScheduledTaskAlarmReceiver::class.java).apply {
                action = ScheduledTaskAlarmReceiver.ACTION_RUN_SCHEDULED
                putExtra(ScheduledTaskWorker.KEY_TASK_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val TAG = "scheduled_agent_task"
        private const val EXACT_FALLBACK_GRACE_MS = 15 * 60 * 1000L

        fun uniqueName(id: Long): String = "scheduled_agent_task_$id"
    }
}
