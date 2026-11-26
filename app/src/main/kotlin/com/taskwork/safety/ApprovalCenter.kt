package com.taskwork.safety

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/** What the user is being asked to allow. One occurrence only, never a blanket grant. */
data class ApprovalRequest(
    val id: Long,
    val actionLabel: String,
    val targetLabel: String,
    val reason: String,
    val category: RiskCategory,
    val foregroundPackage: String?
)

enum class ApprovalOutcome {
    /** The user tapped allow. Valid for this one action. */
    APPROVED,

    /** The user refused, or refused by closing the prompt. */
    DENIED,

    /** Nobody answered in time. Treated exactly like a refusal. */
    TIMEOUT,

    /** Another approval is already waiting; the model cannot stack prompts. */
    BUSY
}

/**
 * The single place where a high-risk action waits for a human.
 *
 * Rules this enforces:
 *  - no answer means no permission (timeout == denial);
 *  - one prompt at a time, so a buggy loop cannot flood the UI;
 *  - the result applies to exactly one action; nothing is remembered.
 *
 * The agent runs on a background dispatcher while notification actions arrive on the main
 * thread. A lock protects the pending request/waiter pair so a late tap can never approve a
 * different request that reused the slot.
 */
object ApprovalCenter {

    // Start from wall-clock time so ids do not restart at 1 after a process death. A stale
    // notification from a previous process can therefore never match a new request id.
    private val seq = AtomicLong(System.currentTimeMillis())
    private val lock = Any()

    private val _pending = MutableStateFlow<ApprovalRequest?>(null)
    val pending: StateFlow<ApprovalRequest?> = _pending.asStateFlow()

    private var waiter: CompletableDeferred<Boolean>? = null

    suspend fun request(
        actionLabel: String,
        targetLabel: String,
        reason: String,
        category: RiskCategory,
        foregroundPackage: String?,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): ApprovalOutcome {
        val id = seq.incrementAndGet()
        val gate = CompletableDeferred<Boolean>()

        val busy = synchronized(lock) {
            if (waiter != null) {
                true
            } else {
                waiter = gate
                _pending.value = ApprovalRequest(
                    id = id,
                    actionLabel = actionLabel,
                    targetLabel = targetLabel,
                    reason = reason,
                    category = category,
                    foregroundPackage = foregroundPackage
                )
                false
            }
        }
        if (busy) return ApprovalOutcome.BUSY

        val answer = try {
            withTimeoutOrNull(timeoutMs) { gate.await() }
        } finally {
            synchronized(lock) {
                // Only clear our own slot. A late completion of an older request must not
                // remove a newer prompt that has already taken its place.
                if (waiter === gate) {
                    waiter = null
                    _pending.value = null
                }
            }
        }

        return when (answer) {
            true -> ApprovalOutcome.APPROVED
            false -> ApprovalOutcome.DENIED
            null -> ApprovalOutcome.TIMEOUT
        }
    }

    fun approve(id: Long) = answer(id, approved = true)

    fun deny(id: Long) = answer(id, approved = false)

    /** Cancels whatever is waiting, e.g. when the screen turns off. */
    fun cancelAll() {
        val gate = synchronized(lock) { waiter }
        if (gate != null && gate.isActive) gate.complete(false)
    }

    private fun answer(id: Long, approved: Boolean) {
        val gate = synchronized(lock) {
            if (_pending.value?.id == id) waiter else null
        }
        if (gate != null && gate.isActive) gate.complete(approved)
    }

    /** Long enough to find the notification shade, short enough to fail safe. */
    private const val DEFAULT_TIMEOUT_MS = 60_000L
}
