package com.taskwork.schedule

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.taskwork.core.di.appContainer
import com.taskwork.data.local.entity.ScheduledTaskStatus

/**
 * WorkManager entry point. It only resolves the row and promotes the process to foreground;
 * [ScheduledTaskRunner] owns the actual Agent lifecycle and database transitions.
 */
class ScheduledTaskWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): ListenableWorker.Result {
        val id = inputData.getLong(KEY_TASK_ID, -1L)
        if (id <= 0L) return ListenableWorker.Result.success()
        val container = applicationContext.appContainer()
        val task = container.scheduledTaskRepository.get(id)
            ?: return ListenableWorker.Result.success()
        if (task.lifecycle != ScheduledTaskStatus.SCHEDULED) {
            return ListenableWorker.Result.success()
        }
        runCatching {
            setForeground(
                container.scheduledTaskNotifier.foregroundInfo(
                    task,
                    "定时任务已到点，正在准备执行"
                )
            )
        }
        return container.scheduledTaskRunner.run(id)
    }

    companion object {
        const val KEY_TASK_ID = "scheduled_task_id"
    }
}
