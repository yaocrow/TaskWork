package com.taskwork.core.artifact

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArtifactStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun newStore(): ArtifactStore =
        ArtifactStore(File(temp.root, "artifacts"))

    @Test
    fun `save writes artifact and publishes it in the flow`() {
        val store = newStore()
        val artifact = store.save("周报 2026", "md", "# 周报\n\n本周完成 3 项。")

        assertEquals("md", artifact.extension)
        assertEquals(ArtifactKind.MARKDOWN, artifact.kind)
        assertTrue(artifact.fileName.endsWith(".md"))
        assertEquals(1, store.artifacts.value.size)
        assertEquals("# 周报\n\n本周完成 3 项。", store.read(artifact.id))
    }

    @Test
    fun `same title gets a unique suffix instead of overwriting`() {
        val store = newStore()
        val first = store.save("同名", "txt", "first")
        val second = store.save("同名", "txt", "second")

        assertFalse(first.fileName == second.fileName)
        assertEquals("first", store.read(first.id))
        assertEquals("second", store.read(second.id))
    }

    @Test
    fun `rename keeps extension and content and rejects traversal`() {
        val store = newStore()
        val artifact = store.save("旧名字", "csv", "a,b\n1,2")

        val renamed = store.rename(artifact.id, "新名字")
        assertNotNull(renamed)
        assertEquals("新名字.csv", renamed?.fileName)
        assertEquals("a,b\n1,2", store.read(renamed!!.id))

        val outside = File(temp.root, "outside.txt")
        outside.writeText("secret", Charsets.UTF_8)
        assertNull(store.read("../outside.txt"))
        assertFalse(store.delete("../outside.txt"))
        assertTrue(outside.exists())
    }

    @Test
    fun `delete removes the file and the listing entry`() {
        val store = newStore()
        val artifact = store.save("待删除", "txt", "bye")

        assertTrue(store.delete(artifact.id))
        assertNull(store.read(artifact.id))
        assertTrue(store.artifacts.value.isEmpty())
    }

    @Test
    fun `refresh ignores hidden partial files`() {
        val root = File(temp.root, "artifacts").apply { mkdirs() }
        val store = ArtifactStore(root)
        File(root, ".answer.md.part").writeText("incomplete", Charsets.UTF_8)
        File(root, "kept.txt").writeText("ok", Charsets.UTF_8)
        store.refresh()

        assertEquals(1, store.artifacts.value.size)
        assertEquals("kept.txt", store.artifacts.value.single().fileName)
    }

    @Test
    fun `content over the limit is rejected`() {
        val store = newStore()
        val tooLarge = "x".repeat(ArtifactFormats.MAX_CHARS + 1)
        var rejected = false
        try {
            store.save("太大", "txt", tooLarge)
        } catch (e: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
        assertTrue(store.artifacts.value.isEmpty())
    }
}
