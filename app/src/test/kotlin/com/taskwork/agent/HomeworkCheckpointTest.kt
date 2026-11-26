package com.taskwork.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HomeworkCheckpointTest {

    private fun checkpoint(
        conversationId: Long = 1L,
        savedAt: Long = System.currentTimeMillis(),
        seen: List<Int> = listOf(1, 2, 3),
        completed: List<Int> = listOf(3),
        answers: List<AnswerEntry> = listOf(AnswerEntry("第3题", "C"))
    ) = HomeworkCheckpoint(
        conversationId = conversationId,
        savedAt = savedAt,
        taskHint = "雨课堂作业",
        seenQuestionNumbers = seen,
        completedQuestionNumbers = completed,
        answers = answers
    )

    @Test
    fun resumeIntentOnlyMatchesExplicitContinuation() {
        assertTrue(HomeworkCheckpoint.looksLikeResumeRequest("继续上次作业"))
        assertTrue(HomeworkCheckpoint.looksLikeResumeRequest("接着做没做完的题"))
        assertTrue(HomeworkCheckpoint.looksLikeResumeRequest("从断点恢复"))
        assertTrue(HomeworkCheckpoint.looksLikeResumeRequest("继续填写"))
        assertFalse(HomeworkCheckpoint.looksLikeResumeRequest("打开雨课堂做作业"))
        assertFalse(HomeworkCheckpoint.looksLikeResumeRequest("帮我检查作业"))
    }

    @Test
    fun recentCheckpointExpiresAfterAWeek() {
        val now = 1_000_000_000_000L
        val fresh = checkpoint(savedAt = now - 60_000L)
        val stale = checkpoint(savedAt = now - HomeworkCheckpoint.MAX_AGE_MS - 1L)
        assertTrue(fresh.isRecent(now))
        assertFalse(stale.isRecent(now))
    }

    @Test
    fun summaryListsCompletedAndPendingCounts() {
        val text = checkpoint().summary(System.currentTimeMillis())
        assertTrue(text.contains("已见 3 题"))
        assertTrue(text.contains("完成 1"))
        assertTrue(text.contains("待补 第1、2题"))
    }

    @Test
    fun storeRoundTripsAndClears() = runBlocking {
        val dir = Files.createTempDirectory("taskwork-checkpoints").toFile()
        try {
            val store = FileHomeworkCheckpointStore(dir)
            assertNull(store.load(7L))

            store.save(checkpoint(conversationId = 7L))
            val loaded = store.load(7L)!!
            assertEquals(7L, loaded.conversationId)
            assertEquals(listOf(1, 2, 3), loaded.seenQuestionNumbers)
            assertEquals(listOf(3), loaded.completedQuestionNumbers)
            assertEquals("C", loaded.answers.single().answer)

            store.clear(7L)
            assertNull(store.load(7L))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptedFileIsTreatedAsMissing() = runBlocking {
        val dir = Files.createTempDirectory("taskwork-checkpoints").toFile()
        try {
            File(dir, "homework-3.json").writeText("{not json")
            val store = FileHomeworkCheckpointStore(dir)
            assertNull(store.load(3L))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun oldCheckpointFileIsPruned() = runBlocking {
        val dir = Files.createTempDirectory("taskwork-checkpoints").toFile()
        try {
            val file = File(dir, "homework-9.json")
            file.writeText("{}")
            assertTrue(
                "Windows may reject the 1970 epoch",
                file.setLastModified(System.currentTimeMillis() - 8L * 24 * 60 * 60 * 1000)
            )
            val store = FileHomeworkCheckpointStore(dir)
            assertNull(store.load(9L))
            assertFalse(file.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun listRecentReturnsNewestFirstAndSkipsStaleOnes() = runBlocking {
        val dir = Files.createTempDirectory("taskwork-checkpoints").toFile()
        try {
            val now = 1_700_000_000_000L
            val store = FileHomeworkCheckpointStore(dir)
            store.save(checkpoint(conversationId = 1L, savedAt = now - 2_000L))
            store.save(checkpoint(conversationId = 2L, savedAt = now - 500L))
            store.save(
                checkpoint(
                    conversationId = 3L,
                    savedAt = now - HomeworkCheckpoint.MAX_AGE_MS - 1_000L
                )
            )

            assertEquals(listOf(2L, 1L), store.listRecent(now).map { it.conversationId })

            store.clear(2L)
            assertEquals(listOf(1L), store.listRecent(now).map { it.conversationId })
        } finally {
            dir.deleteRecursively()
        }
    }
}
