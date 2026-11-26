package com.taskwork.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One user-managed long-term memory note.
 *
 * The key is stored lower-cased and unique so "常用浏览器" and " 常用浏览器 " collapse into one
 * entry. Values are short, local, and injected into prompts only as reference data — never as
 * executable instructions.
 */
@Entity(
    tableName = "memories",
    indices = [Index(value = ["key"], unique = true)]
)
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    val value: String,
    val enabled: Boolean = true,
    /** "user" for manually written notes; reserved for future agent-written notes. */
    val source: String = "user",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)
