package com.taskwork.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.taskwork.core.di.appContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Wall-clock alarms do not survive a reboot and can drift after a manual clock change.
 * WorkManager has its own reboot receiver; this one re-arms our exact AlarmManager layer.
 */
class ScheduledTaskBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in handledActions) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                context.appContainer().scheduledTaskRepository.rescheduleAll()
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val handledActions = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        )
    }
}
