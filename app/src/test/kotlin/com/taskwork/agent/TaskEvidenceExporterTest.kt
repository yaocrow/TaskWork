package com.taskwork.agent

import com.taskwork.data.local.entity.TaskRecordEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class TaskEvidenceExporterTest {
    private val root = createTempDir()

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun archiveContainsManifestAndOriginalJpegBytes() {
        val first = File(root, "step-00016-1794753306505.jpg").apply {
            writeBytes("first-jpeg".toByteArray())
        }
        val second = File(root, "step-00017-1794753310347.jpg").apply {
            writeBytes("second-jpeg".toByteArray())
        }
        val record = TaskRecordEntity(
            id = 42L,
            title = "Screenshot the bottom nav labels.",
            status = "COMPLETED",
            actionCount = 7,
            createdAt = 1_000L,
            finishedAt = 2_000L
        )
        val outDir = File(root, "out")

        val archive = TaskEvidenceExporter.export(
            record = record,
            items = listOf(
                TaskEvidence(second, 17L, 1_794_753_310_347L),
                TaskEvidence(first, 16L, 1_794_753_306_505L)
            ),
            destinationDir = outDir,
            nowMillis = 1_794_753_400_000L
        )

        assertNotNull(archive)
        ZipFile(archive!!).use { zip ->
            val entries = zip.entries().asSequence().toList()
            assertEquals(3, entries.size)
            assertEquals("manifest.txt", entries.first().name)
            val manifest = zip.getInputStream(zip.getEntry("manifest.txt"))
                .bufferedReader()
                .readText()
            assertTrue(manifest.contains("任务记录 ID: 42"))
            assertTrue(manifest.contains("观察序号: 17"))
            assertTrue(manifest.contains("观察序号: 16"))
            assertTrue(manifest.contains("截图数量: 2"))
            assertTrue(
                "manifest must not embed the task prompt",
                !manifest.contains("Screenshot the bottom nav labels.")
            )

            val firstEntry = entries.first { it.name.startsWith("screenshots/1-") }
            assertEquals(
                "second-jpeg",
                zip.getInputStream(firstEntry).bufferedReader().readText()
            )
            val secondEntry = entries.first { it.name.startsWith("screenshots/2-") }
            assertEquals(
                "first-jpeg",
                zip.getInputStream(secondEntry).bufferedReader().readText()
            )
        }
    }

    @Test
    fun emptyOrMissingEvidenceReturnsNull() {
        val record = TaskRecordEntity(id = 7L, title = "empty", status = "FAILED")
        assertNull(
            TaskEvidenceExporter.export(
                record = record,
                items = emptyList(),
                destinationDir = File(root, "out")
            )
        )
        assertNull(
            TaskEvidenceExporter.export(
                record = record,
                items = listOf(TaskEvidence(File(root, "missing.jpg"), 1L, 1L)),
                destinationDir = File(root, "out")
            )
        )
    }

    private fun createTempDir(): File =
        File.createTempFile("task-evidence-export-", "").let {
            it.delete()
            it.mkdirs()
            it
        }
}
