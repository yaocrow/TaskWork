package com.taskwork.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.taskwork.data.local.entity.ConversationEntity
import com.taskwork.data.local.entity.MessageEntity
import kotlinx.coroutines.flow.Flow

/** Room row used by the on-demand conversation search. */
data class ConversationSearchRow(
    @Embedded val conversation: ConversationEntity,
    val matchedInTitle: Boolean,
    val matchedSnippet: String?
)

@Dao
interface ConversationDao {

    @Query("SELECT * FROM conversations WHERE archivedAt IS NULL ORDER BY pinned DESC, updatedAt DESC")
    fun observeActiveConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE archivedAt IS NOT NULL ORDER BY pinned DESC, archivedAt DESC, updatedAt DESC")
    fun observeArchivedConversations(): Flow<List<ConversationEntity>>

    /** Used where titles are needed for archived conversations too (for example homework checkpoints). */
    @Query("SELECT * FROM conversations ORDER BY pinned DESC, updatedAt DESC")
    fun observeAllConversations(): Flow<List<ConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversation(conversation: ConversationEntity): Long

    /**
     * Bumps only the "last activity" timestamp. The title is set once at creation time and
     * must not be rewritten from message contents (the previous behaviour renamed every
     * conversation to the last message's first 20 characters).
     */
    @Query("UPDATE conversations SET updatedAt = :updatedAt WHERE id = :id")
    suspend fun touch(id: Long, updatedAt: Long)

    @Query("UPDATE conversations SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun rename(id: Long, title: String, updatedAt: Long)

    @Query("UPDATE conversations SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("UPDATE conversations SET archivedAt = :archivedAt WHERE id = :id")
    suspend fun setArchived(id: Long, archivedAt: Long?)

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getConversation(id: Long): ConversationEntity?

    /** One-shot read used by local backup; ordering matches the conversation list. */
    @Query("SELECT * FROM conversations ORDER BY pinned DESC, updatedAt DESC")
    suspend fun getAllConversations(): List<ConversationEntity>

    /** One-shot read of every message, grouped by conversation in [com.taskwork.backup.BackupRepository]. */
    @Query("SELECT * FROM messages ORDER BY conversationId ASC, createdAt ASC, id ASC")
    suspend fun getAllMessages(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC, id ASC")
    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>>

    /** One-shot read of the ordered history, used to build contextual requests. */
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC, id ASC")
    suspend fun getMessages(conversationId: Long): List<MessageEntity>

    /** Only attachment paths, used by startup orphan-file cleanup without loading message text. */
    @Query("SELECT attachmentPath FROM messages WHERE attachmentPath IS NOT NULL AND attachmentPath != ''")
    suspend fun getAttachmentPaths(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity): Long

    /** Removes exactly one stored message; used by "重新生成" before replaying the request. */
    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteMessage(id: Long)

    @Query("DELETE FROM messages WHERE id = :id AND conversationId = :conversationId")
    suspend fun deleteMessageInConversation(id: Long, conversationId: Long): Int

    /** Exact batch delete inside one conversation; callers chunk large selections. */
    @Query("DELETE FROM messages WHERE conversationId = :conversationId AND id IN (:ids)")
    suspend fun deleteMessagesInConversation(conversationId: Long, ids: List<Long>): Int

    /** Removes one turn and every later turn, keeping the conversation consistent. */
    @Transaction
    suspend fun deleteMessageAndAfter(
        conversationId: Long,
        messageId: Long,
        createdAt: Long
    ): Boolean {
        if (deleteMessageInConversation(messageId, conversationId) == 0) return false
        deleteMessagesAfter(conversationId, createdAt, messageId)
        return true
    }

    /** Replaces the text of the last user turn before regenerating its answer. */
    @Query("UPDATE messages SET content = :content WHERE id = :messageId AND role = 'USER'")
    suspend fun updateUserMessageContent(messageId: Long, content: String): Int

    /** Appends a resumed stream onto the assistant row it originally started in. */
    @Query("UPDATE messages SET content = :content WHERE id = :messageId AND conversationId = :conversationId")
    suspend fun updateMessageContent(
        messageId: Long,
        conversationId: Long,
        content: String
    ): Int

    /**
     * Drops every turn after the edited user message. The (createdAt, id) tuple is the same
     * ordering used by [observeMessages], so ties cannot remove an earlier message.
     */
    @Query(
        """
        DELETE FROM messages
        WHERE conversationId = :conversationId
          AND (
              createdAt > :createdAt
              OR (createdAt = :createdAt AND id > :messageId)
          )
        """
    )
    suspend fun deleteMessagesAfter(
        conversationId: Long,
        createdAt: Long,
        messageId: Long
    )

    /** Keeps the edited question and the earlier transcript atomically consistent. */
    @Transaction
    suspend fun replaceUserMessageAndDropAfter(
        conversationId: Long,
        messageId: Long,
        createdAt: Long,
        content: String
    ): Boolean {
        if (updateUserMessageContent(messageId, content) == 0) return false
        deleteMessagesAfter(conversationId, createdAt, messageId)
        return true
    }

    /**
     * Search is deliberately performed only while the history panel is open. It scans titles
     * and message bodies with SQLite's literal `instr`, so user input containing `%` or `_`
     * never behaves as a wildcard. Snippets are clipped in SQL to avoid loading full messages.
     */
    @Query(
        """
        SELECT c.*,
            CASE WHEN instr(lower(c.title), lower(:query)) > 0 THEN 1 ELSE 0 END AS matchedInTitle,
            (
                SELECT substr(
                    m.content,
                    max(1, instr(lower(m.content), lower(:query)) - 28),
                    120
                )
                FROM messages m
                WHERE m.conversationId = c.id
                  AND instr(lower(m.content), lower(:query)) > 0
                ORDER BY m.createdAt DESC, m.id DESC
                LIMIT 1
            ) AS matchedSnippet
        FROM conversations c
        WHERE (
            (:archivedOnly = 0 AND c.archivedAt IS NULL)
            OR (:archivedOnly = 1 AND c.archivedAt IS NOT NULL)
        )
        AND (
            instr(lower(c.title), lower(:query)) > 0
            OR EXISTS (
                SELECT 1 FROM messages m2
                WHERE m2.conversationId = c.id
                  AND instr(lower(m2.content), lower(:query)) > 0
            )
        )
        ORDER BY c.pinned DESC, c.updatedAt DESC
        LIMIT :limit
        """
    )
    fun searchConversations(
        query: String,
        archivedOnly: Boolean,
        limit: Int
    ): Flow<List<ConversationSearchRow>>

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)
}