package com.taskwork.ui.home

import com.taskwork.ai.model.ProviderConfig

data class RetryCheck(
    val id: String,
    val label: String,
    val ready: Boolean,
    val detail: String
)

data class TaskRetryPreflight(
    val checks: List<RetryCheck>
) {
    val canRetry: Boolean get() = checks.all { it.ready }
    val blockingCount: Int get() = checks.count { !it.ready }
    val summary: String
        get() = if (canRetry) "可以重试" else "还差 $blockingCount 项"

    val blockingReason: String?
        get() = checks.filter { !it.ready }
            .joinToString("；") { "${it.label}：${it.detail}" }
            .ifBlank { null }
}

/**
 * The same conditions `ChatViewModel.launchPhoneTaskNow()` enforces, evaluated before the
 * user leaves the detail page. This is a pure function so the UI and tests share one source.
 */
object TaskRetryPreflightEvaluator {

    fun evaluate(
        hasTaskText: Boolean,
        accessibilityEnabled: Boolean,
        accessibilityConnected: Boolean,
        provider: ProviderConfig?,
        agentRunning: Boolean
    ): TaskRetryPreflight {
        val accessibilityReady = accessibilityEnabled && accessibilityConnected
        val accessibilityDetail = when {
            !accessibilityEnabled -> "未开启，请到系统设置打开 TaskWork 无障碍服务"
            !accessibilityConnected -> "已开启但未连接，回系统设置确认服务状态"
            else -> "已连接"
        }
        val keyReady = provider != null && (!provider.needsApiKey || provider.hasApiKey)
        val keyDetail = when {
            provider == null -> "先选择默认供应商"
            !provider.needsApiKey -> "当前供应商不需要 API Key"
            provider.hasApiKey -> "已填写"
            else -> "当前供应商没有 API Key"
        }
        return TaskRetryPreflight(
            checks = listOf(
                RetryCheck(
                    id = "task",
                    label = "任务原文",
                    ready = hasTaskText,
                    detail = if (hasTaskText) "已保留完整指令" else "没有可重跑的指令"
                ),
                RetryCheck(
                    id = "accessibility",
                    label = "无障碍服务",
                    ready = accessibilityReady,
                    detail = accessibilityDetail
                ),
                RetryCheck(
                    id = "provider",
                    label = "默认模型",
                    ready = provider != null,
                    detail = provider?.let { "${it.name} · ${it.modelName}" } ?: "未设置默认供应商"
                ),
                RetryCheck(
                    id = "apiKey",
                    label = "API Key",
                    ready = keyReady,
                    detail = keyDetail
                ),
                RetryCheck(
                    id = "agent",
                    label = "任务占用",
                    ready = !agentRunning,
                    detail = if (agentRunning) "已有手机任务在运行，先停止它" else "当前空闲"
                )
            )
        )
    }
}
