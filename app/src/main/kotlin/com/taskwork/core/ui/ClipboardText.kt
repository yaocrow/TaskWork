package com.taskwork.core.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

/** Copies bounded text to the system clipboard and reports success without throwing. */
fun copyTextToClipboard(
    context: Context,
    text: String,
    successMessage: String = "已复制"
) {
    if (text.isBlank()) return
    val copied = runCatching {
        require(text.length <= MAX_CLIPBOARD_CHARS) { "内容过长" }
        val manager = context.getSystemService(ClipboardManager::class.java)
            ?: error("系统剪贴板不可用")
        manager.setPrimaryClip(ClipData.newPlainText("TaskWork", text))
    }.isSuccess
    Toast.makeText(
        context,
        if (copied) successMessage else "内容过长，无法复制",
        Toast.LENGTH_SHORT
    ).show()
}

private const val MAX_CLIPBOARD_CHARS = 1_000_000
