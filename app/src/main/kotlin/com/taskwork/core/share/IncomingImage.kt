package com.taskwork.core.share

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/** One image (and an optional caption) handed to TaskWork through Android's share sheet. */
data class IncomingImageShare(
    val id: Long,
    val uri: Uri,
    val text: String?
)

/**
 * Process-local hand-off between MainActivity (which receives ACTION_SEND) and the chat
 * screen (which copies the image into app-private storage). The screen consumes the exact
 * id it rendered, so a newer share is never swallowed by an older one.
 */
object IncomingImageBus {
    private val sequence = AtomicLong(0L)
    private val mutableShare = MutableStateFlow<IncomingImageShare?>(null)
    val share: StateFlow<IncomingImageShare?> = mutableShare.asStateFlow()

    fun submit(uri: Uri, text: String? = null): Boolean {
        if (uri.toString().isBlank()) return false
        mutableShare.value = IncomingImageShare(
            id = sequence.incrementAndGet(),
            uri = uri,
            text = text?.trim()?.take(MAX_CAPTION_CHARS)?.ifBlank { null }
        )
        return true
    }

    fun consume(id: Long) {
        if (mutableShare.value?.id == id) mutableShare.value = null
    }

    private const val MAX_CAPTION_CHARS = 2000
}
