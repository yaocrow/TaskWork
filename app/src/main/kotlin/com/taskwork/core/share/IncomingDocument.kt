package com.taskwork.core.share

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/** One document handed to TaskWork through Android's system share sheet. */
data class IncomingDocumentShare(
    val id: Long,
    val uri: Uri,
    val mimeType: String?
)

/**
 * Process-local hand-off between MainActivity (which receives ACTION_SEND) and the chat
 * screen (which owns the document importer). The screen consumes the exact id it rendered,
 * so a newer share is never swallowed by an older one.
 */
object IncomingDocumentBus {
    private val sequence = AtomicLong(0L)
    private val mutableShare = MutableStateFlow<IncomingDocumentShare?>(null)
    val share: StateFlow<IncomingDocumentShare?> = mutableShare.asStateFlow()

    fun submit(uri: Uri, mimeType: String?): Boolean {
        if (uri.toString().isBlank()) return false
        mutableShare.value = IncomingDocumentShare(
            id = sequence.incrementAndGet(),
            uri = uri,
            mimeType = mimeType?.trim()?.take(120)?.ifBlank { null }
        )
        return true
    }

    fun consume(id: Long) {
        if (mutableShare.value?.id == id) mutableShare.value = null
    }
}
