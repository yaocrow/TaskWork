package com.taskwork.ai.provider

import com.taskwork.ai.network.ProviderException
import com.taskwork.safety.ActionAudit
import com.taskwork.safety.RiskAssessment
import com.taskwork.safety.RiskCategory
import com.taskwork.safety.RiskLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * Wraps a primary provider with automatic failover to a backup.
 *
 * A request is moved to the backup only when the primary reports a *retryable* failure
 * (network, timeout, 429, 5xx). Auth/request errors are not retried elsewhere, because a
 * bad key or a malformed request would fail identically on the backup.
 *
 * The breaker opens after repeated primary failures, so during an outage requests skip the
 * primary immediately instead of waiting for a timeout on every single step.
 *
 * Streaming has one extra rule: once any token has been shown to the user we never replay
 * the answer from the backup, because that would duplicate visible output. Failover only
 * happens if the stream died before emitting anything.
 */
class FailoverProvider(
    private val primary: AIProvider,
    private val fallback: AIProvider?,
    private val breaker: CircuitBreaker = CircuitBreaker()
) : AIProvider {

    override val config = primary.config

    /** How many times a request was actually moved to the backup. */
    @Volatile
    var failoverCount: Int = 0
        private set

    private suspend fun <T> route(block: suspend AIProvider.() -> T): T {
        if (breaker.allowRequest()) {
            try {
                val result = primary.block()
                breaker.recordSuccess()
                return result
            } catch (e: ProviderException) {
                breaker.recordFailure()
                if (e.kind.retryable && fallback != null) {
                    failoverCount++
                    auditFailover(e)
                    // Let the backup's own exception propagate; do not loop.
                    return fallback.block()
                }
                throw e
            }
        }

        // Breaker is open: skip the primary if a backup exists.
        if (fallback != null) {
            failoverCount++
            auditFailover(null)
            return fallback.block()
        }
        // No backup to fail over to: the primary is the only option.
        return primary.block()
    }

    private fun auditFailover(e: ProviderException?) {
        val assessment = RiskAssessment(
            RiskLevel.MEDIUM,
            RiskCategory.NONE,
            "主供应商不可用，已切换备用"
        )
        ActionAudit.record(
            action = "模型故障转移",
            target = e?.kind?.name ?: "熔断打开",
            assessment = assessment,
            verdict = "切换备用"
        )
    }

    // ---- every AIProvider method routes through the same logic ---------------------------------

    override suspend fun sendMessage(messages: List<ChatMessage>): ProviderReply =
        route { sendMessage(messages) }

    override suspend fun sendMultimodalMessage(request: MultimodalRequest): ProviderReply =
        route { sendMultimodalMessage(request) }

    override suspend fun requestAction(request: MultimodalRequest): ProviderReply =
        route { requestAction(request) }

    override val supportsActionStreaming: Boolean
        get() = primary.supportsActionStreaming || fallback?.supportsActionStreaming == true

    /**
     * Action streaming follows the same failover rule as text streaming: a fallback may
     * take over only while no action has been produced yet. Once a partial action reached
     * the agent loop, replaying it from another provider could execute a device operation
     * twice, so the failure is surfaced instead.
     */
    override fun streamAction(request: MultimodalRequest): Flow<ProviderActionStreamEvent> = flow {
        var emittedAny = false
        if (breaker.allowRequest()) {
            try {
                primary.streamAction(request).collect { event ->
                    emittedAny = true
                    emit(event)
                }
                breaker.recordSuccess()
                return@flow
            } catch (e: ProviderException) {
                breaker.recordFailure()
                if (e.kind.retryable && fallback != null && !emittedAny) {
                    failoverCount++
                    auditFailover(e)
                    fallback.streamAction(request).collect { emit(it) }
                    return@flow
                }
                throw e
            }
        }
        if (fallback != null) {
            failoverCount++
            auditFailover(null)
            fallback.streamAction(request).collect { emit(it) }
        } else {
            primary.streamAction(request).collect { emit(it) }
        }
    }

    override fun streamResponse(messages: List<ChatMessage>): Flow<String> =
        streamResponseWithUsage(messages)
            .filterIsInstance<ProviderStreamEvent.Text>()
            .map { it.text }

    /** Routes the full stream event including terminal usage through the same failover policy. */
    override fun streamResponseWithUsage(
        messages: List<ChatMessage>
    ): Flow<ProviderStreamEvent> = flow {
        var emittedAny = false

        if (breaker.allowRequest()) {
            try {
                primary.streamResponseWithUsage(messages).collect { event ->
                    emittedAny = true
                    emit(event)
                }
                breaker.recordSuccess()
                return@flow
            } catch (e: ProviderException) {
                breaker.recordFailure()
                // Never duplicate already-visible text: a mid-stream failure is surfaced.
                if (e.kind.retryable && fallback != null && !emittedAny) {
                    failoverCount++
                    auditFailover(e)
                    fallback.streamResponseWithUsage(messages).collect { emit(it) }
                    return@flow
                }
                throw e
            }
        }

        // Breaker open: skip the primary when a backup exists, otherwise use the primary.
        if (fallback != null) {
            failoverCount++
            auditFailover(null)
            fallback.streamResponseWithUsage(messages).collect { emit(it) }
        } else {
            primary.streamResponseWithUsage(messages).collect { emit(it) }
        }
    }

    override suspend fun testConnection() = primary.testConnection()

    override fun getModelCapabilities() = primary.getModelCapabilities()
}
