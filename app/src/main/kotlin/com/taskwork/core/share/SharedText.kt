package com.taskwork.core.share

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/** One text/URL handed to TaskWork through Android's system share sheet. */
data class IncomingTextShare(
    val id: Long,
    val text: String,
    val subject: String? = null
)

/**
 * Pure normalization rules for shared text. Shared content is untrusted input: it is placed in
 * the composer only and is never sent to a model automatically.
 */
object SharedTextRules {
    const val MAX_CHARS = 20_000
    private const val TRUNCATION_SUFFIX = "…（分享内容过长，已截断）"

    fun clean(raw: String?): String? {
        val normalized = raw
            ?.replace("\u0000", "")
            ?.replace("\r\n", "\n")
            ?.trim()
            .orEmpty()
        if (normalized.isBlank()) return null
        if (normalized.length <= MAX_CHARS) return normalized
        val head = MAX_CHARS - TRUNCATION_SUFFIX.length
        return normalized.take(head.coerceAtLeast(0)) + TRUNCATION_SUFFIX
    }

    fun mergeDraft(existing: String, shared: String): String {
        val draft = existing.trimEnd()
        if (draft.isBlank()) return shared
        if (draft.endsWith(shared) || draft == shared) return draft
        return draft + "\n\n" + shared
    }
}

/**
 * Process-local hand-off between MainActivity (which receives the Android intent) and the
 * chat destination (which is the only screen allowed to consume it). Keeping this explicit
 * avoids stuffing long shared text into a navigation route.
 */
object IncomingTextShareBus {
    private val sequence = AtomicLong(0L)
    private val mutableShare = MutableStateFlow<IncomingTextShare?>(null)
    val share: StateFlow<IncomingTextShare?> = mutableShare.asStateFlow()

    fun submit(rawText: String?, subject: String? = null): Boolean {
        val clean = SharedTextRules.clean(rawText) ?: return false
        val cleanSubject = subject
            ?.trim()
            ?.take(120)
            ?.ifBlank { null }
        mutableShare.value = IncomingTextShare(
            id = sequence.incrementAndGet(),
            text = clean,
            subject = cleanSubject
        )
        return true
    }

    /** Consumes only the exact item the screen rendered, so a newer share is never lost. */
    fun consume(id: Long) {
        if (mutableShare.value?.id == id) mutableShare.value = null
    }
}
