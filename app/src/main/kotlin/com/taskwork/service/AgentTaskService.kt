package com.taskwork.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.taskwork.MainActivity
import com.taskwork.R
import com.taskwork.agent.AgentRunCoordinator
import com.taskwork.agent.AgentRunResult
import com.taskwork.agent.AgentRunState
import com.taskwork.agent.StopReason
import com.taskwork.core.di.appContainer
import com.taskwork.safety.ApprovalCenter
import com.taskwork.safety.ApprovalRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the phone-control task alive while the user is inside the app being automated.
 *
 * Android treats a background process as disposable, so without a foreground service the
 * agent could be killed exactly when it opens another application. The notification also
 * gives the user a one-tap stop control from anywhere.
 *
 * A second, high-importance notification mirrors [ApprovalCenter] so a high-risk action can
 * be approved or refused from the shade without first finding and reopening TaskWork.
 */
class AgentTaskService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var coordinator: AgentRunCoordinator
    private var lastResultRunId: Long? = null

    override fun onCreate() {
        super.onCreate()
        coordinator = application.appContainer().agentRunCoordinator
        createChannels()

        scope.launch {
            coordinator.state.collect { state ->
                if (state == null || !state.isRunning) {
                    // The user usually ends up in the app the agent just operated. Keep a
                    // result notification so the task does not disappear without a trace.
                    // The service is started for a run, but a fast run (the local 404ms
                    // tail) can finish before this collector sees its first running frame.
                    // Do not require previous?.isRunning; otherwise the fastest tasks are
                    // exactly the ones whose completion notification is dropped.
                    val ended = state
                    val result = ended?.result
                    if (ended != null && result != null &&
                        TaskResultNotificationGate.shouldPost(ended.runId, lastResultRunId)
                    ) {
                        lastResultRunId = ended.runId
                        getSystemService(NotificationManager::class.java)
                            .notify(RESULT_NOTIFICATION_ID, buildResultNotification(ended, result))
                    }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    getSystemService(NotificationManager::class.java).apply {
                        cancel(RESULT_NOTIFICATION_ID)
                        notify(NOTIFICATION_ID, buildNotification(state))
                    }
                }
            }
        }
        scope.launch {
            ApprovalCenter.pending.collect { request ->
                val manager = getSystemService(NotificationManager::class.java)
                if (request == null) {
                    manager.cancel(APPROVAL_NOTIFICATION_ID)
                } else {
                    manager.notify(APPROVAL_NOTIFICATION_ID, buildApprovalNotification(request))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                coordinator.stop()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> coordinator.pause()
            ACTION_RESUME -> coordinator.resume()
            ACTION_STEP -> coordinator.stepOnce()
        }
        // Must happen within five seconds of startForegroundService, even if the run state
        // has not reached the collector yet.
        startForeground(NOTIFICATION_ID, buildNotification(coordinator.state.value))
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(state: AgentRunState?): Notification {
        val title = state?.let { "TaskWork 正在执行：${it.task.take(18)}" }
            ?: "TaskWork 正在准备任务"
        val text = state?.progressText ?: "正在连接无障碍服务…"

        val paused = state?.paused == true
        val stepMode = state?.stepMode == true
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(state?.isRunning == true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(openAppIntent())
        if (state?.isRunning == true) {
            builder.addAction(
                0,
                if (paused) "继续" else "暂停",
                controlIntent(if (paused) ACTION_RESUME else ACTION_PAUSE, if (paused) 3 else 2)
            )
            builder.addAction(
                0,
                if (stepMode) "单步执行中" else "单步",
                controlIntent(ACTION_STEP, 4)
            )
        }
        return builder.addAction(0, "停止任务", stopTaskIntent()).build()
    }

    private fun buildResultNotification(state: AgentRunState, result: AgentRunResult): Notification {
        val title = when (result.reason) {
            StopReason.COMPLETED -> "TaskWork 手机任务完成"
            StopReason.NOT_FOUND -> "TaskWork 搜索未找到"
            StopReason.CANCELLED -> "TaskWork 手机任务已停止"
            StopReason.NEEDS_USER -> "TaskWork 需要你登录/授权"
            else -> "TaskWork 手机任务未完成"
        }
        val detail = buildString {
            append(result.message)
            if (result.steps > 0) {
                append("\n共执行 ")
                append(result.steps)
                append(" 步。点按回到这次对话。")
            }
        }
        return NotificationCompat.Builder(this, RESULT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(result.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openConversationIntent(state.conversationId))
            .build()
    }

    private fun buildApprovalNotification(request: ApprovalRequest): Notification {
        // PendingIntent request codes are Int; mask the Long id instead of truncating a sign.
        val requestCode = (request.id and 0x7FFF_FFFFL).toInt()
        val approve = PendingIntent.getBroadcast(
            this,
            requestCode,
            Intent(this, ApprovalActionReceiver::class.java).apply {
                action = ApprovalActionReceiver.ACTION_APPROVE
                putExtra(ApprovalActionReceiver.EXTRA_REQUEST_ID, request.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val deny = PendingIntent.getBroadcast(
            this,
            (requestCode + 100_000) and 0x7FFF_FFFF,
            Intent(this, ApprovalActionReceiver::class.java).apply {
                action = ApprovalActionReceiver.ACTION_DENY
                putExtra(ApprovalActionReceiver.EXTRA_REQUEST_ID, request.id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, APPROVAL_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("需要你确认：${request.actionLabel}")
            .setContentText("目标「${request.targetLabel}」· ${request.reason}")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "AI 想要${request.actionLabel}「${request.targetLabel}」。\n" +
                        "${request.reason}\n" +
                        "批准只对这一次有效；1 分钟不处理视为拒绝。"
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            // A high-risk approval must not be actionable from a secure lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setAutoCancel(false)
            .setOngoing(true)
            .setContentIntent(openAppIntent())
            .addAction(0, "允许这一次", approve)
            .addAction(0, "拒绝", deny)
            .build()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun openConversationIntent(conversationId: Long): PendingIntent {
        if (conversationId <= 0) return openAppIntent()
        return PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("taskwork://chat?conversationId=$conversationId")
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun stopTaskIntent(): PendingIntent = controlIntent(ACTION_STOP, 1)

    private fun controlIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, AgentTaskService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun createChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "手机任务运行状态",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "显示正在执行的手机操控任务，并提供暂停、单步和停止按钮"
                setShowBadge(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                APPROVAL_CHANNEL_ID,
                "高风险操作确认",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "需要人工确认的支付、发送、删除等操作"
                enableVibration(true)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                RESULT_CHANNEL_ID,
                "手机任务结果",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "手机任务完成、停止或失败后的结果通知，点按可回到对话"
                setShowBadge(false)
            }
        )
    }

    companion object {
        private const val CHANNEL_ID = "agent_task"
        private const val APPROVAL_CHANNEL_ID = "agent_approval"
        private const val RESULT_CHANNEL_ID = "agent_result"
        private const val NOTIFICATION_ID = 41
        private const val APPROVAL_NOTIFICATION_ID = 42
        private const val RESULT_NOTIFICATION_ID = 43
        const val ACTION_STOP = "com.taskwork.action.STOP_AGENT_TASK"
        const val ACTION_PAUSE = "com.taskwork.action.PAUSE_AGENT_TASK"
        const val ACTION_RESUME = "com.taskwork.action.RESUME_AGENT_TASK"
        const val ACTION_STEP = "com.taskwork.action.STEP_AGENT_TASK"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AgentTaskService::class.java)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AgentTaskService::class.java))
        }
    }
}
