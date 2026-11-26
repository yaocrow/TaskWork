package com.taskwork.schedule

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import androidx.work.ListenableWorker
import com.taskwork.ai.model.ProviderConfig
import com.taskwork.ai.model.ProviderRoleResolver
import com.taskwork.ai.provider.AIProviderFactory
import com.taskwork.ai.provider.ChatRole
import com.taskwork.agent.AgentRunCoordinator
import com.taskwork.agent.AgentRunResult
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.local.entity.ScheduledTaskStatus
import com.taskwork.data.repository.ConversationRepository
import com.taskwork.data.repository.ProviderRepository
import com.taskwork.data.repository.ScheduledTaskRepository
import com.taskwork.data.repository.SettingsRepository
import com.taskwork.phone.accessibility.AccessibilityStatus
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Executes one scheduled occurrence. It intentionally re-checks every precondition the
 * interactive "手机操控" button checks: a background run must not bypass accessibility or
 * provider requirements, and it must not stack a second run onto an already running one.
 */
class ScheduledTaskRunner(
    private val context: Context,
    private val scheduledTaskRepository: ScheduledTaskRepository,
    private val providerRepository: ProviderRepository,
    private val providerFactory: AIProviderFactory,
    private val settingsRepository: SettingsRepository,
    private val conversationRepository: ConversationRepository,
    private val coordinator: AgentRunCoordinator,
    private val notifier: ScheduledTaskNotifier
) {

    suspend fun run(id: Long): ListenableWorker.Result {
        val task = scheduledTaskRepository.get(id)
            ?: return ListenableWorker.Result.success()
        if (task.lifecycle != ScheduledTaskStatus.SCHEDULED) {
            return ListenableWorker.Result.success()
        }

        val unlocked = context.getSystemService(KeyguardManager::class.java)
            ?.isKeyguardLocked != true
        val interactive = context.getSystemService(PowerManager::class.java)
            ?.isInteractive != false
        if (!unlocked) {
            return fail(task, "手机处于锁屏状态，无法在后台操控屏幕。请解锁后点「立即执行」。")
        }
        if (!interactive) {
            return fail(task, "屏幕已关闭，无法在后台操控屏幕。请点亮屏幕后点「立即执行」。")
        }
        if (!AccessibilityStatus.isReady(context)) {
            return fail(task, "无障碍服务未开启或未连接。请到系统设置开启 TaskWork 无障碍服务后重试。")
        }
        if (coordinator.isRunning) {
            return fail(task, "已有另一个 Agent 任务正在执行，本次定时任务已跳过。")
        }

        val allProviders = providerRepository.observeProviders().first()
        val roles = ProviderRoleResolver.resolve(
            configs = allProviders,
            executionProviderId = task.providerId.takeIf { it > 0L }
                ?: settingsRepository.executionProviderId.first(),
            fastProviderId = settingsRepository.fastProviderId.first(),
            verificationProviderId = settingsRepository.verificationProviderId.first()
        )
        val provider = roles?.execution
            ?: resolveProvider(task)
            ?: return fail(task, "找不到可用的模型 Provider，请先在设置中配置并选择默认模型。")
        if (provider.needsApiKey && !provider.hasApiKey) {
            return fail(task, "Provider「${provider.name}」缺少 API Key，无法在后台执行。")
        }

        scheduledTaskRepository.markRunning(id)
        val existingConversationId = task.conversationId?.takeIf { candidate ->
            runCatching { conversationRepository.getConversation(candidate) }.getOrNull() != null
        }
        val conversationId = existingConversationId ?: runCatching {
            conversationRepository.createConversation(
                title = task.title.take(40),
                providerId = provider.id,
                modelName = provider.modelName
            )
        }.getOrNull()
        if (conversationId == null) {
            return fail(task, "无法创建任务会话，本次执行已取消。")
        }
        if (task.conversationId != conversationId) {
            scheduledTaskRepository.bindConversation(id, conversationId)
        }
        runCatching {
            conversationRepository.addMessage(
                conversationId = conversationId,
                role = ChatRole.USER,
                content = task.prompt
            )
        }

        val aiProvider = runCatching { providerFactory.single(provider) }.getOrNull()
            ?: return fail(task, "无法初始化 Provider「${provider.name}」。")
        val fastProvider = roles?.fast
            ?.takeIf { it.id != provider.id && (!it.needsApiKey || it.hasApiKey) }
            ?.let { cfg -> runCatching { providerFactory.single(cfg) }.getOrNull() }
        val verificationProvider = roles?.verification
            ?.takeIf { it.id != provider.id && (!it.needsApiKey || it.hasApiKey) }
            ?.let { cfg -> runCatching { providerFactory.single(cfg) }.getOrNull() }
        val started = coordinator.start(
            task = task.prompt,
            conversationId = conversationId,
            provider = aiProvider,
            fastProvider = fastProvider,
            verificationProvider = verificationProvider
        )
        if (!started) {
            return fail(task, "Agent 正忙，本次定时任务未能启动。")
        }
        val runId = coordinator.state.value?.runId
            ?: return fail(task, "Agent 启动状态异常，本次定时任务未能执行。")

        val terminal = withTimeoutOrNull(MAX_RUN_MS) {
            coordinator.state
                .filter { it?.runId == runId && !it.isRunning }
                .first()
        }
        if (terminal == null) {
            coordinator.stop()
            return fail(task, "任务执行超过 ${MAX_RUN_MS / 60_000} 分钟，已停止并记录为失败。", conversationId)
        }
        val result = terminal.result
            ?: AgentRunResult(
                completed = false,
                reason = com.taskwork.agent.StopReason.CANCELLED,
                message = "任务被中断，没有返回结果。",
                steps = terminal.stepCount
            )
        val status = if (result.completed) {
            ScheduledTaskStatus.SUCCEEDED
        } else {
            ScheduledTaskStatus.FAILED
        }
        val message = resultSummary(result)
        scheduledTaskRepository.finish(
            id = id,
            status = status,
            message = message,
            steps = result.steps,
            now = System.currentTimeMillis()
        )
        // finish() may have changed the row to its next scheduled slot; re-read so the
        // notification title and deep link still point at the conversation that just ran.
        val finished = scheduledTaskRepository.get(id) ?: task
        notifier.notifyResult(finished.copy(conversationId = conversationId), status, message)
        return ListenableWorker.Result.success()
    }

    private suspend fun resolveProvider(task: ScheduledTaskEntity): ProviderConfig? {
        if (task.providerId > 0) {
            providerRepository.getProvider(task.providerId)?.let { return it }
        }
        return providerRepository.observeDefault().first()
    }

    private suspend fun fail(
        task: ScheduledTaskEntity,
        reason: String,
        conversationId: Long? = task.conversationId
    ): ListenableWorker.Result {
        scheduledTaskRepository.finish(
            id = task.id,
            status = ScheduledTaskStatus.FAILED,
            message = reason,
            now = System.currentTimeMillis()
        )
        notifier.notifyBusy(task.copy(conversationId = conversationId), reason)
        return ListenableWorker.Result.failure()
    }

    private fun resultSummary(result: AgentRunResult): String {
        val base = result.message.trim().ifBlank {
            if (result.completed) "任务已完成" else "任务未完成"
        }
        return if (result.steps > 0) "$base\n共 ${result.steps} 步。" else base
    }

    companion object {
        private const val MAX_RUN_MS = 45 * 60 * 1_000L
    }
}
