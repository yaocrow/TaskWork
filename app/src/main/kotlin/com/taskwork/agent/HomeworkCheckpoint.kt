package com.taskwork.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Locally saved homework progress for one conversation.
 *
 * It is written after every observed homework screen, so a process kill or a cancelled task
 * still leaves a usable checkpoint. Answers are included because the answer ledger is also
 * per-run: without them a resumed run would remember which questions were blank but not what
 * the model had already decided to type.
 *
 * The file lives in app-private storage, is never uploaded, and is pruned after seven days.
 */
@Serializable
data class HomeworkCheckpoint(
    val conversationId: Long,
    val savedAt: Long,
    val taskHint: String,
    val seenQuestionNumbers: List<Int>,
    val completedQuestionNumbers: List<Int>,
    val answers: List<AnswerEntry> = emptyList(),
    val version: Int = CURRENT_VERSION
) {
    val incompleteQuestionNumbers: List<Int>
        get() = seenQuestionNumbers.filterNot { it in completedQuestionNumbers }

    fun isRecent(
        now: Long = System.currentTimeMillis(),
        maxAgeMs: Long = MAX_AGE_MS
    ): Boolean = savedAt > 0 && now >= savedAt && now - savedAt <= maxAgeMs

    /** One-line description shown above the quick-task chips. */
    fun summary(now: Long = System.currentTimeMillis()): String = buildString {
        append("上次作业断点：已见 ").append(seenQuestionNumbers.size)
            .append(" 题 · 完成 ").append(completedQuestionNumbers.size)
        val incomplete = incompleteQuestionNumbers
        if (incomplete.isNotEmpty()) {
            val shown = incomplete.take(6)
            append(" · 待补 第").append(shown.joinToString("、")).append("题")
            if (incomplete.size > shown.size) append("（共 ").append(incomplete.size).append(" 题）")
        }
        append(" · ").append(relativeTime(now))
    }

    private fun relativeTime(now: Long): String {
        val age = (now - savedAt).coerceAtLeast(0L)
        val minutes = age / 60_000L
        return when {
            minutes < 1 -> "刚刚"
            minutes < 60 -> "${minutes} 分钟前"
            minutes < 60 * 24 -> "${minutes / 60} 小时前"
            else -> "${minutes / (60 * 24)} 天前"
        }
    }

    companion object {
        const val CURRENT_VERSION = 1
        const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

        /** True when the user is explicitly asking to pick up an earlier attempt. */
        fun looksLikeResumeRequest(task: String): Boolean {
            val compact = task.lowercase().replace(Regex("\\s+"), "")
            return RESUME_WORDS.any(compact::contains)
        }

        private val RESUME_WORDS = listOf(
            "继续", "接着", "上次", "断点", "没做完", "未完成", "恢复"
        )
    }
}

/**
 * One JSON file per conversation under the app-private files directory.
 *
 * Writes go to a temporary file and are renamed over the old checkpoint so a kill in the
 * middle of a write cannot leave a truncated JSON document behind.
 */
class FileHomeworkCheckpointStore(
    private val directory: File,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
) {
    private val pruned = AtomicBoolean(false)

    suspend fun save(checkpoint: HomeworkCheckpoint) = withContext(Dispatchers.IO) {
        ensureDirectory()
        pruneOnce()
        val target = fileFor(checkpoint.conversationId)
        val temp = File(directory, target.name + ".tmp")
        temp.writeText(json.encodeToString(HomeworkCheckpoint.serializer(), checkpoint))
        if (!temp.renameTo(target)) {
            target.delete()
            if (!temp.renameTo(target)) {
                target.writeText(temp.readText())
                temp.delete()
            }
        }
        Unit
    }

    suspend fun load(conversationId: Long): HomeworkCheckpoint? = withContext(Dispatchers.IO) {
        pruneOnce()
        val file = fileFor(conversationId)
        if (!file.isFile) return@withContext null
        runCatching {
            json.decodeFromString(HomeworkCheckpoint.serializer(), file.readText())
        }.getOrNull()?.takeIf { it.version == HomeworkCheckpoint.CURRENT_VERSION }
    }

    suspend fun clear(conversationId: Long) = withContext(Dispatchers.IO) {
        fileFor(conversationId).delete()
        Unit
    }

    /** All checkpoints that are still inside the seven-day window, newest first. */
    suspend fun listRecent(
        now: Long = System.currentTimeMillis()
    ): List<HomeworkCheckpoint> = withContext(Dispatchers.IO) {
        pruneOnce()
        val files = directory.listFiles { file ->
            file.isFile && file.name.startsWith("homework-") && file.name.endsWith(".json")
        } ?: return@withContext emptyList()
        files.mapNotNull { file ->
            runCatching {
                json.decodeFromString(HomeworkCheckpoint.serializer(), file.readText())
            }.getOrNull()
        }.filter { checkpoint ->
            checkpoint.version == HomeworkCheckpoint.CURRENT_VERSION && checkpoint.isRecent(now)
        }.sortedByDescending { it.savedAt }
    }

    /** Deletes checkpoints older than [maxAgeMs]; at most once per process. */
    fun pruneOnce(maxAgeMs: Long = HomeworkCheckpoint.MAX_AGE_MS) {
        if (!pruned.compareAndSet(false, true)) return
        runCatching {
            val cutoff = System.currentTimeMillis() - maxAgeMs
            directory.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff) file.delete()
            }
        }
    }

    private fun ensureDirectory() {
        if (!directory.exists()) directory.mkdirs()
    }

    private fun fileFor(conversationId: Long) = File(directory, "homework-$conversationId.json")
}
