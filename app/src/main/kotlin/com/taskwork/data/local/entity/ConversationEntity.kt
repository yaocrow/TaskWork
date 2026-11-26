package com.taskwork.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "conversations",
    indices = [Index(value = ["pinned", "archivedAt", "updatedAt"])]
)
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val providerId: Long? = null,
    val modelName: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** Pinned conversations stay above ordinary conversations in the history list. */
    val pinned: Boolean = false,
    /** Non-null when the conversation is hidden from the normal list. 0 is never persisted. */
    val archivedAt: Long? = null
)