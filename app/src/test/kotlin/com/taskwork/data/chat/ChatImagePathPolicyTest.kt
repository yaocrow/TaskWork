package com.taskwork.data.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatImagePathPolicyTest {

    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun acceptsOnlyDirectFilesInsideRoot() {
        val root = temporary.newFolder("chat-images")
        val image = File(root, "image.jpg").apply { writeText("jpeg") }

        assertTrue(ChatImagePathPolicy.isManagedFile(root, image))
        assertFalse(ChatImagePathPolicy.isManagedFile(root, root))
        assertFalse(ChatImagePathPolicy.isManagedFile(root, File(root, "missing.jpg")))
        assertFalse(ChatImagePathPolicy.isManagedFile(root, File(root, "nested/image.jpg")))
    }

    @Test
    fun rejectsSiblingDirectoryWithSamePrefix() {
        val root = temporary.newFolder("chat-images")
        val sibling = temporary.newFolder("chat-images-evil")
        val image = File(sibling, "image.jpg").apply { writeText("jpeg") }

        assertFalse(ChatImagePathPolicy.isManagedFile(root, image))
        assertFalse(ChatImagePathPolicy.isManagedPath(root, File(root, "../chat-images-evil/image.jpg").path))
        assertFalse(ChatImagePathPolicy.isManagedPath(root, ""))
    }
}
