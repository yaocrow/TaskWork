package com.taskwork.ui.settings

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.backup.BackupCodec
import com.taskwork.backup.BackupRepository
import com.taskwork.backup.BackupValidationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.IOException

data class BackupUiState(
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val warnings: List<String> = emptyList()
)

/**
 * All file I/O happens on [Dispatchers.IO]. The selected URI comes from the system document
 * picker, so the app needs no storage permission and can only touch the file the user picked.
 */
class BackupViewModel(
    private val repository: BackupRepository
) : ViewModel() {

    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state

    fun exportJson(resolver: ContentResolver, uri: Uri) {
        runExport(resolver, uri, "已导出完整备份") { repository.exportJsonDocument() }
    }

    fun exportMarkdown(resolver: ContentResolver, uri: Uri) {
        runExport(resolver, uri, "已导出会话 Markdown") { repository.exportMarkdownDocument() }
    }

    private fun runExport(
        resolver: ContentResolver,
        uri: Uri,
        label: String,
        build: suspend () -> com.taskwork.backup.BackupExport
    ) {
        if (_state.value.busy) return
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busy = true, message = null, error = null, warnings = emptyList()) }
            val result = runCatching {
                val document = build()
                writeText(resolver, uri, document.content)
                "$label：${document.conversations} 个会话、${document.messages} 条消息，" +
                    "共 ${formatBytes(document.byteSize)}（不含 API Key 与鉴权头）"
            }
            _state.update {
                result.fold(
                    onSuccess = { message -> it.copy(busy = false, message = message) },
                    onFailure = { error -> it.copy(busy = false, error = describe(error)) }
                )
            }
        }
    }

    fun importJson(resolver: ContentResolver, uri: Uri) {
        if (_state.value.busy) return
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(busy = true, message = null, error = null, warnings = emptyList()) }
            val result = runCatching {
                val (text, byteSize) = readLimited(resolver, uri)
                repository.importJson(text, byteSize)
            }
            _state.update {
                result.fold(
                    onSuccess = { summary ->
                        it.copy(
                            busy = false,
                            message = summary.toDisplayText(),
                            warnings = summary.warnings
                        )
                    },
                    onFailure = { error -> it.copy(busy = false, error = describe(error)) }
                )
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null, error = null, warnings = emptyList()) }
    }

    private fun readLimited(resolver: ContentResolver, uri: Uri): Pair<String, Long> {
        val stream = resolver.openInputStream(uri)
            ?: throw IOException("无法打开所选文件")
        stream.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                total += read
                if (total > BackupCodec.MAX_IMPORT_BYTES) {
                    throw BackupValidationException(
                        "备份文件超过 ${BackupCodec.MAX_IMPORT_BYTES / 1024 / 1024} MiB 上限，已拒绝读取"
                    )
                }
                buffer.write(chunk, 0, read)
            }
            val bytes = buffer.toByteArray()
            return String(bytes, Charsets.UTF_8) to bytes.size.toLong()
        }
    }

    private fun writeText(resolver: ContentResolver, uri: Uri, text: String) {
        // "wt" truncates before writing; a few document providers only accept "w".
        val output = try {
            resolver.openOutputStream(uri, "wt")
        } catch (e: IllegalArgumentException) {
            resolver.openOutputStream(uri, "w")
        } ?: throw IOException("无法写入所选文件")
        output.use {
            it.write(text.toByteArray(Charsets.UTF_8))
            it.flush()
        }
    }

    private fun describe(error: Throwable): String = when (error) {
        is BackupValidationException -> "无法导入：${error.message}"
        is SecurityException -> "没有读写该文件的权限，请重新选择文件"
        is IOException -> "文件读写失败：${error.message ?: "请检查存储空间"}"
        else -> "操作失败：${error.message ?: error.javaClass.simpleName}"
    }

    private fun formatBytes(bytes: Int): String = when {
        bytes >= 1024 * 1024 -> String.format(java.util.Locale.ROOT, "%.1f MiB", bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> String.format(java.util.Locale.ROOT, "%.1f KiB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

