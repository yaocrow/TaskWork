package com.taskwork.data.local

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.taskwork.core.security.DatabaseEncryption
import com.taskwork.core.security.DatabaseKeyStore
import com.taskwork.core.security.SqlCipherNative
import com.taskwork.data.local.dao.ConversationDao
import com.taskwork.data.local.dao.McpServerDao
import com.taskwork.data.local.dao.MemoryDao
import com.taskwork.data.local.dao.ProviderDao
import com.taskwork.data.local.dao.ScheduledTaskDao
import com.taskwork.data.local.dao.ScheduledTaskRunDao
import com.taskwork.data.local.dao.TaskRecordDao
import com.taskwork.data.local.dao.UsageDao
import com.taskwork.data.local.entity.ConversationEntity
import com.taskwork.data.local.entity.McpServerEntity
import com.taskwork.data.local.entity.MemoryEntity
import com.taskwork.data.local.entity.MessageEntity
import com.taskwork.data.local.entity.ProviderEntity
import com.taskwork.data.local.entity.ScheduledTaskEntity
import com.taskwork.data.local.entity.ScheduledTaskRunEntity
import com.taskwork.data.local.entity.TaskRecordEntity
import com.taskwork.data.local.entity.UsageRecordEntity
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        ProviderEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        TaskRecordEntity::class,
        McpServerEntity::class,
        UsageRecordEntity::class,
        MemoryEntity::class,
        ScheduledTaskEntity::class,
        ScheduledTaskRunEntity::class
    ],
    version = 13,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    /** True when this process opened the file through SQLCipher with a Keystore-backed key. */
    var encryptionEnabled: Boolean = false
        internal set

    abstract fun providerDao(): ProviderDao
    abstract fun conversationDao(): ConversationDao
    abstract fun taskRecordDao(): TaskRecordDao
    abstract fun mcpServerDao(): McpServerDao
    abstract fun usageDao(): UsageDao
    abstract fun memoryDao(): MemoryDao
    abstract fun scheduledTaskDao(): ScheduledTaskDao
    abstract fun scheduledTaskRunDao(): ScheduledTaskRunDao

    companion object {
        /**
         * v1 -> v2 keeps every configured provider: the two new columns default to empty and
         * [com.taskwork.data.repository.ProviderRepository] derives the protocol from the
         * vendor type for those legacy rows.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE providers ADD COLUMN protocol TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE providers ADD COLUMN customHeadersJson TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `mcp_servers` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `endpointUrl` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `readOnly` INTEGER NOT NULL,
                        `requireConfirmation` INTEGER NOT NULL,
                        `timeoutMs` INTEGER NOT NULL,
                        `maxResponseBytes` INTEGER NOT NULL,
                        `allowAllTools` INTEGER NOT NULL,
                        `allowedToolsJson` TEXT NOT NULL,
                        `encryptedHeaders` TEXT NOT NULL,
                        `discoveredToolsJson` TEXT NOT NULL,
                        `templateKey` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE task_records ADD COLUMN conversationId INTEGER")
            }
        }
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN attachmentPath TEXT")
            }
        }
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `scheduled_tasks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `prompt` TEXT NOT NULL,
                        `triggerAt` INTEGER NOT NULL,
                        `repeatRule` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `providerId` INTEGER NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `modelName` TEXT NOT NULL,
                        `conversationId` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `startedAt` INTEGER,
                        `finishedAt` INTEGER,
                        `lastRunMessage` TEXT,
                        `lastRunStatus` TEXT,
                        `runCount` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE task_records ADD COLUMN taskPrompt TEXT")
            }
        }

        /**
         * Persisted step counters. Existing rows keep zeros, so legacy task records simply
         * have no compact statistics line; new runs write the real counts when they finish.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE task_records ADD COLUMN stepTotal INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE task_records ADD COLUMN stepDone INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE task_records ADD COLUMN stepRetried INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE task_records ADD COLUMN stepDegraded INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE task_records ADD COLUMN stepFailed INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE task_records ADD COLUMN diagnosisLocation TEXT")
                db.execSQL("ALTER TABLE task_records ADD COLUMN diagnosisDetail TEXT")
                db.execSQL("ALTER TABLE task_records ADD COLUMN diagnosisSteps TEXT")
            }
        }
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `scheduled_task_runs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER NOT NULL,
                        `triggerAt` INTEGER NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `finishedAt` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `message` TEXT,
                        `conversationId` INTEGER,
                        `stepCount` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_scheduled_task_runs_taskId_finishedAt` " +
                        "ON `scheduled_task_runs` (`taskId`, `finishedAt`)"
                )
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE conversations ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE conversations ADD COLUMN archivedAt INTEGER"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "index_conversations_pinned_archivedAt_updatedAt " +
                        "ON conversations (pinned, archivedAt, updatedAt)"
                )
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `memories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `key` TEXT NOT NULL,
                        `value` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_memories_key` " +
                        "ON `memories` (`key`)"
                )
            }
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `usage_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `modelName` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `promptTokens` INTEGER NOT NULL,
                        `completionTokens` INTEGER NOT NULL,
                        `totalTokens` INTEGER NOT NULL,
                        `costUsd` REAL NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_usage_records_createdAt` " +
                        "ON `usage_records` (`createdAt`)"
                )
            }
        }

        fun build(context: Context): AppDatabase {
            SqlCipherNative.ensureLoaded()
            val databaseFile = context.getDatabasePath("taskwork.db")
            val hadPlaintext = databaseFile.isFile &&
                DatabaseEncryption.looksLikePlaintextSqlite(databaseFile)
            val passphrase = runCatching {
                DatabaseKeyStore(context.applicationContext).getOrCreatePassphrase()
            }.getOrElse { error ->
                // Never fall back to an unencrypted open here: if the file is already
                // encrypted that would surface as a misleading "file is not a database".
                throw IllegalStateException("Unable to load the database key", error)
            }

            val migration = runCatching {
                DatabaseEncryption.migrateIfNeeded(context.applicationContext, passphrase)
            }
            val encrypted = migration.isSuccess
            migration.exceptionOrNull()?.let { error ->
                Log.e("AppDatabase", "Database encryption is not available this launch", error)
            }

            val builder = Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "taskwork.db"
            ).addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10,
                MIGRATION_10_11,
                MIGRATION_11_12,
                MIGRATION_12_13
            )
            if (encrypted) {
                builder.openHelperFactory(
                    SupportOpenHelperFactory(passphrase.toByteArray(Charsets.UTF_8))
                )
            } else if (!hadPlaintext) {
                // The key loaded but a file that is already encrypted could not be opened.
                // Opening it with the platform SQLite would corrupt or misread it.
                throw IllegalStateException(
                    "Encrypted database could not be prepared",
                    migration.exceptionOrNull()
                )
            }

            return builder.build().also { it.encryptionEnabled = encrypted }
        }
    }
}
