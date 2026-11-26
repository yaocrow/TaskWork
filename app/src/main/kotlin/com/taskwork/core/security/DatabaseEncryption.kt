package com.taskwork.core.security

import android.content.Context
import android.util.Log
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteDatabaseHook
import java.io.File
import java.io.RandomAccessFile

/**
 * One-time conversion of the pre-encryption `taskwork.db` into a SQLCipher database.
 *
 * SQLCipher cannot turn an existing plaintext file into an encrypted one in place: the key
 * has to be supplied when a database is first created. The supported route is to open the
 * plaintext file without a key, ATTACH a brand-new encrypted file, run
 * `sqlcipher_export('encrypted')`, then swap the files. Room is not open yet at this point,
 * so no connection can hold a stale handle.
 *
 * The original file is kept as a temporary plaintext backup only until the encrypted copy has
 * passed `PRAGMA integrity_check`; it is then overwritten with zeros and deleted. If the
 * process dies during the swap, [recoverInterruptedMigration] restores a consistent file on
 * the next launch instead of leaving the app with no database.
 */
object DatabaseEncryption {

    private const val TAG = "DatabaseEncryption"
    private const val DATABASE_NAME = "taskwork.db"
    private const val TEMP_ENCRYPTED_NAME = "taskwork.db.encrypted"
    private const val PLAINTEXT_BACKUP_NAME = "taskwork.db.plaintext-backup"
    private const val SQLITE_HEADER = "SQLite format 3\u0000"

    /**
     * @return true when the database on disk is encrypted and ready for the SQLCipher factory.
     *         false means there was no plaintext file to migrate (a fresh install).
     * @throws IllegalStateException when an existing plaintext database could not be migrated;
     *         callers should fall back to the plaintext opener rather than lose user data.
     */
    fun migrateIfNeeded(context: Context, passphrase: String): Boolean {
        SqlCipherNative.ensureLoaded()
        val databaseFile = context.getDatabasePath(DATABASE_NAME)
        val parent = databaseFile.parentFile ?: return false
        val encryptedFile = File(parent, TEMP_ENCRYPTED_NAME)
        val backupFile = File(parent, PLAINTEXT_BACKUP_NAME)

        recoverInterruptedMigration(databaseFile, encryptedFile, backupFile)

        if (!databaseFile.exists()) {
            // Fresh install: Room will create the encrypted file with the supplied key.
            backupFile.delete()
            encryptedFile.delete()
            return false
        }
        if (databaseFile.length() == 0L) {
            // A zero-byte leftover is not a database and must not block a fresh encrypted one.
            databaseFile.delete()
            backupFile.delete()
            encryptedFile.delete()
            return false
        }
        if (!looksLikePlaintextSqlite(databaseFile)) {
            // Already encrypted. Remove only a stale plaintext backup; an encrypted WAL is
            // legitimate recovery data and must be left for SQLite to replay.
            backupFile.delete()
            return true
        }

        Log.i(TAG, "Migrating plaintext database to SQLCipher")
        encryptedFile.delete()
        var source: SQLiteDatabase? = null
        try {
            // An empty key opens a standard SQLite file through SQLCipher.
            source = SQLiteDatabase.openDatabase(
                databaseFile.absolutePath,
                "",
                null as SQLiteDatabase.CursorFactory?,
                SQLiteDatabase.OPEN_READWRITE,
                null as SQLiteDatabaseHook?
            )
            source.rawExecSQL(
                "ATTACH DATABASE ? AS encrypted KEY ?",
                encryptedFile.absolutePath,
                passphrase
            )
            source.rawExecSQL("SELECT sqlcipher_export('encrypted')")
            source.rawExecSQL("DETACH DATABASE encrypted")
            source.close()
            source = null

            verifyEncryptedCopy(encryptedFile, passphrase)
            swapFiles(databaseFile, encryptedFile, backupFile)
            Log.i(TAG, "Plaintext database migration completed")
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Plaintext database migration failed; original file preserved", e)
            runCatching { source?.close() }
            encryptedFile.delete()
            // The original is untouched unless the failure happened during the final swap;
            // in that case recoverInterruptedMigration already restores it next launch.
            throw IllegalStateException("Database encryption migration failed", e)
        }
    }

    /** Returns true when [file] starts with the standard SQLite header (hence unencrypted). */
    fun looksLikePlaintextSqlite(file: File): Boolean {
        if (!file.isFile || file.length() < SQLITE_HEADER.length) return false
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(SQLITE_HEADER.length)
                raf.readFully(header)
                String(header, Charsets.UTF_8) == SQLITE_HEADER
            }
        }.getOrDefault(false)
    }

    private fun verifyEncryptedCopy(file: File, passphrase: String) {
        check(file.isFile && file.length() > 0) { "Encrypted database was not created" }
        val database = SQLiteDatabase.openDatabase(
            file.absolutePath,
            passphrase.toByteArray(Charsets.UTF_8),
            null as SQLiteDatabase.CursorFactory?,
            SQLiteDatabase.OPEN_READONLY,
            null as SQLiteDatabaseHook?
        )
        try {
            database.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                check(cursor.moveToFirst() && cursor.getString(0) == "ok") {
                    "Encrypted database failed integrity_check"
                }
            }
        } finally {
            database.close()
        }
    }

    private fun swapFiles(
        databaseFile: File,
        encryptedFile: File,
        backupFile: File
    ) {
        backupFile.delete()
        check(databaseFile.renameTo(backupFile)) {
            "Could not move the plaintext database aside"
        }
        if (!encryptedFile.renameTo(databaseFile)) {
            // Put the original back before reporting failure.
            backupFile.renameTo(databaseFile)
            error("Could not move the encrypted database into place")
        }
        // SQLite may have left WAL/SHM files for the old plaintext connection.
        deleteSqliteSiblings(databaseFile)
        securelyDelete(backupFile)
    }

    /**
     * Handles the narrow window between the two rename operations. A stale encrypted file is
     * only adopted when the primary file is missing; otherwise the original plaintext wins.
     */
    private fun recoverInterruptedMigration(
        databaseFile: File,
        encryptedFile: File,
        backupFile: File
    ) {
        if (!databaseFile.exists()) {
            when {
                encryptedFile.exists() && looksLikeEncrypted(encryptedFile) -> {
                    if (encryptedFile.renameTo(databaseFile)) {
                        Log.w(TAG, "Recovered encrypted database after interrupted swap")
                    }
                }
                backupFile.exists() -> {
                    if (backupFile.renameTo(databaseFile)) {
                        Log.w(TAG, "Restored plaintext database after interrupted swap")
                    }
                }
            }
        } else if (databaseFile.exists() && backupFile.exists()) {
            // The encrypted primary is already in place; the plaintext backup is residue.
            securelyDelete(backupFile)
        }
        if (databaseFile.exists() && databaseFile.length() > 0L &&
            !looksLikePlaintextSqlite(databaseFile)
        ) {
            encryptedFile.delete()
        }
    }

    private fun looksLikeEncrypted(file: File): Boolean =
        file.isFile && file.length() > 0 && !looksLikePlaintextSqlite(file)

    private fun deleteSqliteSiblings(databaseFile: File) {
        File(databaseFile.absolutePath + "-wal").delete()
        File(databaseFile.absolutePath + "-shm").delete()
        File(databaseFile.absolutePath + "-journal").delete()
    }

    /** Best-effort overwrite before unlink. Flash wear-levelling can retain old blocks. */
    private fun securelyDelete(file: File) {
        if (!file.isFile) {
            file.delete()
            return
        }
        runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                val zero = ByteArray(64 * 1024)
                var remaining = raf.length()
                raf.seek(0)
                while (remaining > 0) {
                    val chunk = minOf(remaining, zero.size.toLong()).toInt()
                    raf.write(zero, 0, chunk)
                    remaining -= chunk
                }
                raf.fd.sync()
            }
        }
        file.delete()
    }
}
