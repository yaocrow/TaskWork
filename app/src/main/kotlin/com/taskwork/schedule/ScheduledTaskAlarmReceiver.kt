package com.taskwork.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Exact-alarm receiver: hands the wake-up to WorkManager without doing work on the main thread. */
class ScheduledTaskAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RUN_SCHEDULED) return
        val id = intent.getLongExtra(ScheduledTaskWorker.KEY_TASK_ID, -1L)
        if (id <= 0L) return
        ScheduledTaskScheduler(context.applicationContext).triggerNow(id)
    }

    companion object {
        const val ACTION_RUN_SCHEDULED = "com.taskwork.action.RUN_SCHEDULED_AGENT_TASK"
    }
}
