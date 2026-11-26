package com.taskwork.ui.artifacts

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskwork.core.artifact.Artifact
import com.taskwork.core.artifact.ArtifactStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ArtifactNotice(val text: String, val error: Boolean = false)

class ArtifactsViewModel(private val store: ArtifactStore) : ViewModel() {

    val artifacts: StateFlow<List<Artifact>> = store.artifacts

    private val _notice = MutableStateFlow<ArtifactNotice?>(null)
    val notice: StateFlow<ArtifactNotice?> = _notice.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { store.refresh() } }
        }
    }

    fun deleteArtifact(artifact: Artifact) {
        viewModelScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    if (!store.delete(artifact.id)) error("文件不存在或已被移动")
                }
            }
            _notice.value = outcome.fold(
                onSuccess = { ArtifactNotice("已删除「${artifact.fileName}」") },
                onFailure = { ArtifactNotice("删除失败：${it.message ?: "未知错误"}", error = true) }
            )
        }
    }

    fun renameArtifact(artifact: Artifact, newBaseName: String) {
        if (newBaseName.isBlank()) {
            _notice.value = ArtifactNotice("名称不能为空", error = true)
            return
        }
        viewModelScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    store.rename(artifact.id, newBaseName)
                        ?: error("无法重命名这个文件")
                }
            }
            _notice.value = outcome.fold(
                onSuccess = { ArtifactNotice("已重命名为「${it.fileName}」") },
                onFailure = { ArtifactNotice("重命名失败：${it.message ?: "未知错误"}", error = true) }
            )
        }
    }

    /** Reads a bounded preview off the main thread; the dialog shows the truncation note. */
    suspend fun readArtifact(id: String, maxChars: Int = 20_000): String? = withContext(Dispatchers.IO) {
        store.read(id, maxChars)
    }

    fun exportArtifact(artifact: Artifact, resolver: ContentResolver, uri: Uri) {
        viewModelScope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    val file = store.fileFor(artifact.id) ?: error("文件不存在或已被移动")
                    val output = try {
                        resolver.openOutputStream(uri, "wt")
                    } catch (e: IllegalArgumentException) {
                        resolver.openOutputStream(uri, "w")
                    } ?: error("无法写入所选文件")
                    output.use { target ->
                        file.inputStream().use { source -> source.copyTo(target) }
                    }
                }
            }
            _notice.value = outcome.fold(
                onSuccess = { ArtifactNotice("已导出「${artifact.fileName}」") },
                onFailure = { ArtifactNotice("导出失败：${it.message ?: "未知错误"}", error = true) }
            )
        }
    }

    fun clearNotice() {
        _notice.value = null
    }
}
