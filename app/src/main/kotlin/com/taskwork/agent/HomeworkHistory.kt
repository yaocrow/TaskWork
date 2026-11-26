package com.taskwork.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * One finished homework run, kept for the local "homework history" list.
 *
 * The record is written when a run that had worksheet progress ends, including cancelled
 * and interrupted runs. It never leaves the device: answers stay in the same private JSON
 * file as the rest of the history.
 */
@Serializable
data class HomeworkHistoryEntry(
    val id: String,
    val runId: Long,
    val conversationId: Long,
    val taskHint: String,
    val startedAt: Long,
    val finishedAt: Long,
    /** SUBMITTED, COMPLETED, or the run's stop reason (CANCELLED, TIMEOUT, ...). */
    val status: String,
    /** Latest Rain Classroom page label, when one was recognised. */
    val page: String? = null,
    val seenQuestionNumbers: List<Int> = emptyList(),
    val completedQuestionNumbers: List<Int> = emptyList(),
    val answers: List<AnswerEntry> = emptyList(),
    val version: Int = CURRENT_VERSION
) {
    val seenCount: Int get() = seenQuestionNumbers.size
    val completedCount: Int get() = completedQuestionNumbers.size
    val answerCount: Int get() = answers.size

    fun isRecent(
        now: Long = System.currentTimeMillis(),
        maxAgeMs: Long = MAX_AGE_MS
    ): Boolean = finishedAt > 0 && now >= finishedAt && now - finishedAt <= maxAgeMs

    companion object {
        const val CURRENT_VERSION = 1
        const val MAX_AGE_MS = 90L * 24 * 60 * 60 * 1000
        const val MAX_ENTRIES = 200

        const val STATUS_SUBMITTED = "SUBMITTED"
        const val STATUS_COMPLETED = "COMPLETED"
    }
}

/**
 * A single JSON document holding the local homework history, newest first.
 *
 * Writes go through a temporary file so a kill during a write cannot corrupt the list.
 * A damaged file is treated as empty rather than blocking the app.
 */
class FileHomeworkHistoryStore(
    private val file: File,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
) {
    private val lock = Any()

    suspend fun record(entry: HomeworkHistoryEntry) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val existing = readRaw()
            val merged = (listOf(entry) + existing.filterNot { it.id == entry.id })
                .take(HomeworkHistoryEntry.MAX_ENTRIES)
            write(merged)
        }
        Unit
    }

    /** Entries inside the retention window, newest first; stale entries are pruned. */
    suspend fun list(
        now: Long = System.currentTimeMillis()
    ): List<HomeworkHistoryEntry> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val existing = readRaw()
            val recent = existing.filter { it.isRecent(now) }
                .sortedByDescending { it.finishedAt }
            if (recent.size != existing.size) {
                runCatching { write(recent) }
            }
            recent
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val existing = readRaw()
            if (existing.any { it.id == id }) {
                runCatching { write(existing.filterNot { it.id == id }) }
            }
        }
        Unit
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            runCatching { file.delete() }
        }
        Unit
    }

    private fun readRaw(): List<HomeworkHistoryEntry> {
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(HomeworkHistoryEntry.serializer()), file.readText())
        }.getOrDefault(emptyList())
            .filter { it.version == HomeworkHistoryEntry.CURRENT_VERSION }
    }

    private fun write(entries: List<HomeworkHistoryEntry>) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        val text = json.encodeToString(ListSerializer(HomeworkHistoryEntry.serializer()), entries)
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.delete()
            if (!temp.renameTo(file)) {
                file.writeText(text)
                temp.delete()
            }
        }
    }
}