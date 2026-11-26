package com.taskwork.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HomeworkHistoryTest {

    private fun entry(
        id: String = "run-1",
        runId: Long = 1L,
        finishedAt: Long = System.currentTimeMillis(),
        status: String = HomeworkHistoryEntry.STATUS_COMPLETED,
        answers: List<AnswerEntry> = listOf(AnswerEntry("第1题", "A"))
    ) = HomeworkHistoryEntry(
        id = id,
        runId = runId,
        conversationId = 1L,
        taskHint = "雨课堂作业",
        startedAt = finishedAt - 60_000L,
        finishedAt = finishedAt,
        status = status,
        page = "作业答题页",
        seenQuestionNumbers = listOf(1, 2),
        completedQuestionNumbers = listOf(1),
        answers = answers
    )

    private fun tempFile(): File =
        File(Files.createTempDirectory("taskwork-history").toFile(), "history.json")

    @Test
    fun recordsEntriesNewestFirstAndSurvivesReload() = runBlocking {
        val file = tempFile()
        try {
            val now = System.currentTimeMillis()
            val store = FileHomeworkHistoryStore(file)
            store.record(entry(id = "a", runId = 1L, finishedAt = now - 1_000L))
            store.record(entry(id = "b", runId = 2L, finishedAt = now))

            val reloaded = FileHomeworkHistoryStore(file).list(now)
            assertEquals(listOf("b", "a"), reloaded.map { it.id })
            assertEquals("A", reloaded.first().answers.single().answer)
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun recordingTheSameRunReplacesTheOlderRow() = runBlocking {
        val file = tempFile()
        try {
            val now = System.currentTimeMillis()
            val store = FileHomeworkHistoryStore(file)
            store.record(entry(id = "same", runId = 9L, finishedAt = now - 5_000L))
            store.record(
                entry(
                    id = "same",
                    runId = 9L,
                    finishedAt = now,
                    status = HomeworkHistoryEntry.STATUS_SUBMITTED
                )
            )

            val rows = store.list(now)
            assertEquals(1, rows.size)
            assertEquals(HomeworkHistoryEntry.STATUS_SUBMITTED, rows.single().status)
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun entriesOlderThanNinetyDaysArePruned() = runBlocking {
        val file = tempFile()
        try {
            val now = 1_700_000_000_000L
            val store = FileHomeworkHistoryStore(file)
            store.record(
                entry(
                    id = "old",
                    finishedAt = now - HomeworkHistoryEntry.MAX_AGE_MS - 1L
                )
            )
            store.record(entry(id = "fresh", finishedAt = now - 1_000L))

            assertEquals(listOf("fresh"), store.list(now).map { it.id })
            val text = file.readText()
            assertFalse(text.contains("\"old\""))
            assertTrue(text.contains("\"fresh\""))
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun deleteRemovesOneEntryAndClearRemovesAll() = runBlocking {
        val file = tempFile()
        try {
            val store = FileHomeworkHistoryStore(file)
            store.record(entry(id = "a", runId = 1L))
            store.record(entry(id = "b", runId = 2L))

            store.delete("a")
            assertEquals(listOf("b"), store.list().map { it.id })

            store.clear()
            assertTrue(store.list().isEmpty())
            assertFalse(file.exists())
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun corruptedHistoryFileIsTreatedAsEmpty() = runBlocking {
        val file = tempFile()
        try {
            file.writeText("{broken")
            val store = FileHomeworkHistoryStore(file)
            assertTrue(store.list().isEmpty())
            store.record(entry(id = "fresh"))
            assertEquals(1, store.list().size)
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }
}