package com.taskwork.agent

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong

class TaskEvidenceStoreTest {
    private val root = createTempDir()
    private val clock = AtomicLong(1_000L)

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun savesMaskedPayloadAndReturnsNewestFirst() {
        val store = TaskEvidenceStore(root, maxPerTask = 2)
        val payload = Base64.getEncoder().encodeToString("jpeg-bytes".toByteArray())
        val first = store.save(7L, 1L, payload)
        val second = store.save(7L, 2L, payload)
        assertNotNull(first)
        assertNotNull(second)
        assertEquals(2, store.files(7L).size)
        assertEquals(second, store.latest(7L))
    }

    @Test
    fun prunesToTheRetentionWindow() {
        val store = TaskEvidenceStore(root, maxPerTask = 2)
        val payload = Base64.getEncoder().encodeToString("jpeg-bytes".toByteArray())
        repeat(3) { index ->
            val file = store.save(9L, index.toLong(), payload)
            assertNotNull(file)
            file!!.setLastModified(clock.addAndGet(1_000L))
        }
        assertEquals(2, store.files(9L).size)
        assertTrue(store.files(9L).all { it.isFile })
    }

    @Test
    fun rejectsEmptyPayloadAndInvalidKey() {
        val store = TaskEvidenceStore(root)
        assertNull(store.save(0L, 1L, "aGVsbG8="))
        assertNull(store.save(3L, 1L, ""))
        assertNull(store.save(3L, 1L, "not-base64!!!"))
        assertTrue(store.files(3L).isEmpty())
    }

    @Test
    fun itemsCarryObservationIdAndCaptureTime() {
        val store = TaskEvidenceStore(root)
        val payload = Base64.getEncoder().encodeToString("jpeg-bytes".toByteArray())
        val file = store.save(17L, 42L, payload)
        assertNotNull(file)

        val item = store.items(17L).single()
        assertEquals(42L, item.observationId)
        assertNotNull(item.capturedAtMillis)
        assertEquals(file, item.file)
    }

    @Test
    fun missingTaskDirectoryReadsAsEmpty() {
        val store = TaskEvidenceStore(root)
        assertTrue(store.files(404L).isEmpty())
        assertNull(store.latest(404L))
    }

    @Test
    fun deleteRemovesOnlyTheRequestedTask() {
        val store = TaskEvidenceStore(root)
        val payload = Base64.getEncoder().encodeToString("jpeg-bytes".toByteArray())
        assertNotNull(store.save(7L, 1L, payload))
        assertNotNull(store.save(8L, 1L, payload))

        assertTrue(store.delete(7L))
        assertTrue(store.files(7L).isEmpty())
        assertEquals(1, store.files(8L).size)
        assertFalse(store.delete(7L))
        assertFalse(store.delete(0L))
    }

    private fun createTempDir(): File =
        File.createTempFile("task-evidence-", "").let {
            it.delete()
            it.mkdirs()
            it
        }
}
