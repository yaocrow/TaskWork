package com.taskwork.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MistakeBookTest {

    private fun entry(
        id: String = "m1",
        number: Int = 1,
        prompt: String = "1+1=?",
        correct: String = "2",
        yours: String = "3",
        now: Long = System.currentTimeMillis()
    ) = MistakeEntry(
        id = id,
        questionNumber = number,
        prompt = prompt,
        yourAnswer = yours,
        correctAnswer = correct,
        sourceTask = "雨课堂作业",
        firstSeenAt = now,
        lastSeenAt = now
    )

    private fun tempFile(): File =
        File(Files.createTempDirectory("taskwork-mistakes").toFile(), "mistakes.json")

    @Test
    fun recordMergesRepeatedMistakesAndIncrementsCount() = runBlocking {
        val file = tempFile()
        try {
            val store = FileMistakeBookStore(file)
            store.record(listOf(entry()))
            val added = store.record(listOf(entry()))

            assertEquals(0, added)
            val rows = store.list()
            assertEquals(1, rows.size)
            assertEquals(2, rows.single().timesSeen)
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun fingerprintIsStableButChangesWithCorrectAnswer() {
        val a = MistakeEntry.fingerprint(3, "2+3=?", "5")
        val b = MistakeEntry.fingerprint(3, " 2 + 3 = ? ", "5")
        val c = MistakeEntry.fingerprint(3, "2+3=?", "6")
        assertEquals(a, b)
        assertNotEquals(a, c)
    }

    @Test
    fun masteredEntriesSortLastAndCanBeToggledBack() = runBlocking {
        val file = tempFile()
        try {
            val store = FileMistakeBookStore(file)
            store.record(listOf(entry(id = "a"), entry(id = "b", number = 2)))
            store.setMastered("a", true)

            val rows = store.list()
            assertEquals(listOf("b", "a"), rows.map { it.id })
            assertFalse(rows.first { it.id == "b" }.mastered)
            assertTrue(rows.first { it.id == "a" }.mastered)

            store.setMastered("a", false)
            assertFalse(store.list().first { it.id == "a" }.mastered)
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun deleteAndClearRemoveRows() = runBlocking {
        val file = tempFile()
        try {
            val store = FileMistakeBookStore(file)
            store.record(listOf(entry(id = "a"), entry(id = "b", number = 2)))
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
    fun entriesOlderThanAYearArePrunedOnRead() = runBlocking {
        val file = tempFile()
        try {
            val now = 1_700_000_000_000L
            val old = now - MistakeEntry.MAX_AGE_MS - 1L
            val store = FileMistakeBookStore(file)
            store.record(listOf(entry(id = "old")), now = old)
            store.record(listOf(entry(id = "fresh", number = 2)), now = now)

            assertEquals(listOf("fresh"), store.list(now).map { it.id })
            assertFalse(file.readText().contains("\"old\""))
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun corruptedFileIsTreatedAsEmpty() = runBlocking {
        val file = tempFile()
        try {
            file.writeText("{broken")
            val store = FileMistakeBookStore(file)
            assertTrue(store.list().isEmpty())
            store.record(listOf(entry()))
            assertEquals(1, store.list().size)
        } finally {
            file.parentFile?.deleteRecursively()
        }
    }
}