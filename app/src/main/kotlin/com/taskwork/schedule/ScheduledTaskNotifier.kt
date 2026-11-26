package com.taskwork.schedule

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import com.taskwork.MainActivity
import com.taskwork.R
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.local.entity.ScheduledTaskStatus

/** Notification surface for scheduled runs: one low-importance progress channel and one result channel. */
class ScheduledTaskNotifier(private val context: Context) {

    private val manager: NotificationManager? =
        context.getSystemService(NotificationManager::class.java)

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        manager?.createNotificationChannel(
            NotificationChannel(
                CHANNEL_PROGRESS,
                "定时任务执行中",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "定时 Agent 任务的前台执行状态"
                setShowBadge(false)
            }
        )
        manager?.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RESULT,
                "定时任务结果",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "定时 Agent 任务完成、失败或被中断的通知"
            }
        )
    }

    fun foregroundInfo(task: ScheduledTaskEntity, detail: String = "正在准备执行"): ForegroundInfo {
        ensureChannels()
        val notification = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(task.title.take(40))
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openConversationIntent(task.conversationId))
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ForegroundInfo(
                progressNotificationId(task.id),
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            ForegroundInfo(progressNotificationId(task.id), notification)
        }
    }

    fun notifyResult(task: ScheduledTaskEntity, status: ScheduledTaskStatus, message: String?) {
        ensureChannels()
        val success = status == ScheduledTaskStatus.SUCCEEDED
        val title = when {
            success -> "定时任务完成：${task.title}"
            status == ScheduledTaskStatus.INTERRUPTED -> "定时任务被中断：${task.title}"
            else -> "定时任务未完成：${task.title}"
        }
        val body = message?.trim()?.take(1_500)?.ifBlank { null }
            ?: if (success) "任务已执行完成" else "本次执行没有完成，可在任务列表查看"
        val notification = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.take(60))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openConversationIntent(task.conversationId))
            .build()
        manager?.notify(resultNotificationId(task.id), notification)
    }

    fun notifyBusy(task: ScheduledTaskEntity, reason: String) {
        ensureChannels()
        val notification = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("定时任务未能执行：${task.title}".take(60))
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openConversationIntent(task.conversationId))
            .build()
        manager?.notify(resultNotificationId(task.id), notification)
    }

    private fun openConversationIntent(conversationId: Long?): PendingIntent {
        val uri = if (conversationId != null && conversationId > 0) {
            Uri.parse("taskwork://chat?conversationId=$conversationId")
        } else {
            Uri.parse("taskwork://chat?continue=1")
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            data = uri
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            uri.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun progressNotificationId(id: Long): Int =
        7_000 + (id % 1_000L).toInt()

    private fun resultNotificationId(id: Long): Int =
        8_000 + (id % 1_000L).toInt()

    companion object {
        const val CHANNEL_PROGRESS = "scheduled_task_progress"
        const val CHANNEL_RESULT = "scheduled_task_result"
    }
}
