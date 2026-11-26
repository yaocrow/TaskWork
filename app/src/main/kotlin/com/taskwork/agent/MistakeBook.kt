package com.taskwork.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/** Result of applying one review outcome to a mistake. */
data class ReviewSchedule(
    val stage: Int,
    val nextReviewAt: Long
)

/**
 * One wrong question seen on a graded result page.
 *
 * [id] is a local fingerprint of number + prompt + correct answer, so the same question seen
 * again after re-opening the result page updates one row instead of piling up duplicates.
 *
 * Review fields were added after the first mistake book shipped. They all have defaults and
 * [version] stays at 1, so an existing mistake-book.json remains readable without migration.
 */
@Serializable
data class MistakeEntry(
    val id: String,
    val questionNumber: Int,
    val prompt: String,
    val yourAnswer: String? = null,
    val correctAnswer: String? = null,
    val sourceTask: String = "",
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val timesSeen: Int = 1,
    /** True when the student marked this question as understood. */
    val mastered: Boolean = false,
    /** 0 means new or reset; 1..4 is the number of successful spaced reviews. */
    val reviewStage: Int = 0,
    /** Epoch millis. 0 means "due now" for rows created before review scheduling existed. */
    val nextReviewAt: Long = 0L,
    val lastReviewedAt: Long = 0L,
    val version: Int = CURRENT_VERSION
) {
    fun isRecent(
        now: Long = System.currentTimeMillis(),
        maxAgeMs: Long = MAX_AGE_MS
    ): Boolean = lastSeenAt > 0 && now >= lastSeenAt && now - lastSeenAt <= maxAgeMs

    /** Due queue excludes mastered rows; a legacy row with no schedule is due immediately. */
    fun isDue(now: Long = System.currentTimeMillis()): Boolean =
        !mastered && (nextReviewAt <= 0L || now >= nextReviewAt)

    fun reviewPriority(now: Long = System.currentTimeMillis()): Int = when {
        mastered -> 2
        isDue(now) -> 0
        else -> 1
    }

    companion object {
        const val CURRENT_VERSION = 1
        const val MAX_AGE_MS = 365L * 24 * 60 * 60 * 1000
        const val MAX_ENTRIES = 500
        const val MAX_REVIEW_STAGE = 4
        const val DAY_MS = 24L * 60 * 60 * 1000

        /** Entering stage 1/2/3/4 schedules the next review in 1/3/7/15 days. */
        val REVIEW_INTERVALS_DAYS = listOf(1, 3, 7, 15)

        fun fingerprint(number: Int, prompt: String, correctAnswer: String?): String {
            val normalized = buildString {
                append(number).append('|')
                append(prompt.lowercase().replace(Regex("\\s+"), "").take(240))
                append('|')
                append(correctAnswer.orEmpty().lowercase().replace(Regex("\\s+"), "").take(120))
            }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(normalized.toByteArray(Charsets.UTF_8))
            return digest.take(12).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }
    }
}

/**
 * Pure spaced-repetition policy, kept separate from file I/O so every interval/reset rule is
 * covered by JVM tests.
 */
object MistakeReviewScheduler {
    fun afterCorrect(currentStage: Int, now: Long): ReviewSchedule {
        val nextStage = currentStage.coerceIn(0, MistakeEntry.MAX_REVIEW_STAGE - 1) + 1
        val days = MistakeEntry.REVIEW_INTERVALS_DAYS[nextStage - 1]
        return ReviewSchedule(nextStage, now + days * MistakeEntry.DAY_MS)
    }

    /** A missed review goes back to stage 0 and is shown again tomorrow. */
    fun afterWrong(now: Long): ReviewSchedule =
        ReviewSchedule(0, now + MistakeEntry.REVIEW_INTERVALS_DAYS.first() * MistakeEntry.DAY_MS)

    /** Un-mastering puts the question back into today's queue immediately. */
    fun whenUnmastered(now: Long): ReviewSchedule = ReviewSchedule(0, now)
}

/**
 * Local mistake book (错题本). One JSON file, private to the app, retained for a year.
 *
 * A damaged file is treated as empty; writes use a temporary file so a kill cannot truncate
 * the book.
 */
class FileMistakeBookStore(
    private val file: File,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
) {
    private val lock = Any()

    /**
     * Merges freshly parsed mistakes. Returns how many of them were new. Re-seeing a question
     * bumps [MistakeEntry.timesSeen] and refreshes the last-seen time without duplicating it
     * or discarding the review progress the student has already made.
     */
    suspend fun record(
        entries: List<MistakeEntry>,
        now: Long = System.currentTimeMillis()
    ): Int = withContext(Dispatchers.IO) {
        if (entries.isEmpty()) return@withContext 0
        synchronized(lock) {
            val existing = readRaw().associateBy { it.id }.toMutableMap()
            var added = 0
            entries.forEach { incoming ->
                val old = existing[incoming.id]
                existing[incoming.id] = if (old == null) {
                    added += 1
                    incoming.copy(
                        lastSeenAt = now,
                        nextReviewAt = incoming.nextReviewAt.takeIf { it > 0L } ?: now
                    )
                } else {
                    old.copy(
                        lastSeenAt = now,
                        timesSeen = old.timesSeen + 1,
                        prompt = incoming.prompt.ifBlank { old.prompt },
                        yourAnswer = incoming.yourAnswer ?: old.yourAnswer,
                        correctAnswer = incoming.correctAnswer ?: old.correctAnswer,
                        sourceTask = incoming.sourceTask.ifBlank { old.sourceTask },
                        // Re-opening a graded page must not undo spaced-review progress.
                        nextReviewAt = old.nextReviewAt.takeIf { it > 0L } ?: now
                    )
                }
            }
            val kept = existing.values
                .filter { it.isRecent(now) }
                .sortedWith(mistakeComparator(now))
                .take(MistakeEntry.MAX_ENTRIES)
            write(kept)
            added
        }
    }

    suspend fun list(now: Long = System.currentTimeMillis()): List<MistakeEntry> =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val existing = readRaw()
                val recent = existing.filter { it.isRecent(now) }
                    .sortedWith(mistakeComparator(now))
                if (recent.size != existing.size) runCatching { write(recent) }
                recent
            }
        }

    /**
     * Marks a question mastered, or re-opens it at stage 0. Re-opening intentionally puts it
     * in today's queue instead of silently scheduling it a day later.
     */
    suspend fun setMastered(
        id: String,
        mastered: Boolean,
        now: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val existing = readRaw()
            if (existing.any { it.id == id }) {
                runCatching {
                    val revised = existing.map { entry ->
                        if (entry.id != id) entry
                        else if (mastered) entry.copy(mastered = true)
                        else {
                            val schedule = MistakeReviewScheduler.whenUnmastered(now)
                            entry.copy(
                                mastered = false,
                                reviewStage = schedule.stage,
                                nextReviewAt = schedule.nextReviewAt
                            )
                        }
                    }
                    write(revised.sortedWith(mistakeComparator(now)))
                }
            }
        }
        Unit
    }

    /**
     * Applies one response to the spaced-review queue. Answers at stage 4 keep a 15-day
     * maintenance interval until the student explicitly marks the question mastered.
     */
    suspend fun recordReview(
        id: String,
        correct: Boolean,
        now: Long = System.currentTimeMillis()
    ): MistakeEntry? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val existing = readRaw()
            var updated: MistakeEntry? = null
            if (existing.any { it.id == id }) {
                runCatching {
                    val revised = existing.map { entry ->
                        if (entry.id != id) entry
                        else {
                            val schedule = if (correct) {
                                MistakeReviewScheduler.afterCorrect(entry.reviewStage, now)
                            } else {
                                MistakeReviewScheduler.afterWrong(now)
                            }
                            entry.copy(
                                mastered = false,
                                reviewStage = schedule.stage,
                                nextReviewAt = schedule.nextReviewAt,
                                lastReviewedAt = now
                            ).also { updated = it }
                        }
                    }
                    write(revised.sortedWith(mistakeComparator(now)))
                }
            }
            updated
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
        synchronized(lock) { runCatching { file.delete() } }
        Unit
    }

    private fun mistakeComparator(now: Long): Comparator<MistakeEntry> =
        compareBy<MistakeEntry>(
            { it.reviewPriority(now) },
            { if (it.nextReviewAt > 0L) it.nextReviewAt else Long.MAX_VALUE },
            { -it.lastSeenAt }
        )

    private fun readRaw(): List<MistakeEntry> {
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(MistakeEntry.serializer()), file.readText())
        }.getOrDefault(emptyList())
            .filter { it.version == MistakeEntry.CURRENT_VERSION }
    }

    private fun write(entries: List<MistakeEntry>) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        val text = json.encodeToString(ListSerializer(MistakeEntry.serializer()), entries)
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
