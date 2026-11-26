package com.taskwork.core.security

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseEncryptionTest {

    @Test
    fun detectsPlaintextSqliteHeader() {
        val file = tempFile("SQLite format 3\u0000" + "payload")
        try {
            assertTrue(DatabaseEncryption.looksLikePlaintextSqlite(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsEncryptedOrForeignFile() {
        val file = tempFile("ciphertext-not-sqlite")
        try {
            assertFalse(DatabaseEncryption.looksLikePlaintextSqlite(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsFileShorterThanSqliteHeader() {
        val file = tempFile("SQL")
        try {
            assertFalse(DatabaseEncryption.looksLikePlaintextSqlite(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsMissingFile() {
        val file = File.createTempFile("taskwork-missing", ".db")
        file.delete()
        assertFalse(DatabaseEncryption.looksLikePlaintextSqlite(file))
    }

    private fun tempFile(content: String): File =
        File.createTempFile("taskwork-db", ".db").apply { writeText(content) }
}
