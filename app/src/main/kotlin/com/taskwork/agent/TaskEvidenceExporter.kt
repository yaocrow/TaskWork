package com.taskwork.agent

import com.taskwork.data.local.entity.TaskRecordEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds a self-contained evidence archive for one task record.
 *
 * A ZIP is deliberately used instead of extending the global backup schema: the global
 * backup is text-only and has a 32 MiB import ceiling, while screenshots are binary audit
 * artifacts. The archive carries a manifest so the images remain understandable after they
 * leave the app, and the original JPEG bytes are copied without re-encoding.
 */
object TaskEvidenceExporter {

    const val MIME_TYPE = "application/zip"

    /**
     * Writes `<taskId>-evidence-<timestamp>.zip` under [destinationDir].
     *
     * Returns null when there is nothing to export or the archive cannot be written. The
     * caller owns [destinationDir] and should pass a cache directory for transient shares.
     */
    fun export(
        record: TaskRecordEntity,
        items: List<TaskEvidence>,
        destinationDir: File,
        nowMillis: Long = System.currentTimeMillis()
    ): File? {
        val existing = items.filter { it.file.isFile && it.file.length() > 0L }
        if (existing.isEmpty()) return null
        if (!destinationDir.isDirectory && !destinationDir.mkdirs()) return null

        val target = File(destinationDir, "task-${record.id}-evidence-$nowMillis.zip")
        val temp = File(destinationDir, "${target.name}.tmp")
        return try {
            ZipOutputStream(temp.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.txt"))
                zip.write(buildManifest(record, existing, nowMillis).toByteArray(Charsets.UTF_8))
                zip.closeEntry()

                existing.forEachIndexed { index, item ->
                    val entryName = "screenshots/${index + 1}-${item.file.name}"
                    zip.putNextEntry(ZipEntry(entryName))
                    item.file.inputStream().buffered().use { input -> input.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            if (temp.renameTo(target)) {
                target
            } else {
                temp.delete()
                null
            }
        } catch (e: Exception) {
            runCatching { temp.delete() }
            null
        }
    }

    private fun buildManifest(
        record: TaskRecordEntity,
        items: List<TaskEvidence>,
        nowMillis: Long
    ): String = buildString {
        appendLine("TaskWork 截图证据")
        appendLine("任务记录 ID: ${record.id}")
        appendLine("状态: ${record.status}")
        appendLine("动作步数: ${record.actionCount}")
        appendLine("创建时间: ${formatTime(record.createdAt)}")
        appendLine("结束时间: ${formatTime(record.finishedAt ?: 0L)}")
        appendLine("导出时间: ${formatTime(nowMillis)}")
        appendLine("截图数量: ${items.size}")
        appendLine()
        items.forEachIndexed { index, item ->
            appendLine("[${index + 1}] ${item.file.name}")
            appendLine("    观察序号: ${item.observationId ?: "未解析"}")
            appendLine("    捕获时间: ${formatTime(item.capturedAtMillis ?: 0L)}")
            appendLine("    大小: ${item.file.length()} bytes")
        }
        appendLine()
        appendLine("说明: 截图是发送给模型的已遮罩 JPEG；ZIP 仅包含这些本地审计文件。")
    }

    private fun formatTime(value: Long): String {
        if (value <= 0L) return "未记录"
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(value))
    }
}
