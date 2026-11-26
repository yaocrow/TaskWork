package com.taskwork.data.repository

import com.taskwork.ai.provider.ChatRole
import com.taskwork.data.local.dao.ConversationDao
import com.taskwork.data.local.entity.ConversationEntity
import com.taskwork.data.local.entity.MessageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

data class ConversationSearchHit(
    val conversation: ConversationEntity,
    val titleMatched: Boolean,
    val snippet: String?
)

/** Pure search text rules, kept outside Room so they can be unit-tested on the JVM. */
object ConversationSearchText {
    const val MAX_QUERY_CHARS = 80
    const val MAX_SNIPPET_CHARS = 110

    fun normalizeQuery(raw: String): String? =
        raw.trim().take(MAX_QUERY_CHARS).ifBlank { null }

    fun cleanSnippet(raw: String?): String? {
        val oneLine = raw.orEmpty()
            .replace(Regex("\\s+"), " ")
            .trim()
        if (oneLine.isEmpty()) return null
        return if (oneLine.length <= MAX_SNIPPET_CHARS) {
            oneLine
        } else {
            oneLine.take(MAX_SNIPPET_CHARS - 1).trimEnd() + "…"
        }
    }
}

class ConversationRepository(
    private val dao: ConversationDao
) {
    fun observeActiveConversations(): Flow<List<ConversationEntity>> =
        dao.observeActiveConversations()

    fun observeArchivedConversations(): Flow<List<ConversationEntity>> =
        dao.observeArchivedConversations()

    fun observeAllConversations(): Flow<List<ConversationEntity>> =
        dao.observeAllConversations()

    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>> =
        dao.observeMessages(conversationId)

    /** Full ordered history for one conversation (callers should window it before sending). */
    suspend fun getMessages(conversationId: Long): List<MessageEntity> =
        dao.getMessages(conversationId)

    suspend fun getAttachmentPaths(): Set<String> =
        dao.getAttachmentPaths().filter { it.isNotBlank() }.toSet()

    suspend fun getConversation(conversationId: Long): ConversationEntity? =
        dao.getConversation(conversationId)

    /**
     * Reactive search: Room invalidates this flow when conversations or messages change, so
     * pin/archive/rename/delete are reflected immediately while the history panel is open.
     */
    fun searchConversations(
        rawQuery: String,
        archivedOnly: Boolean,
        limit: Int = SEARCH_RESULT_LIMIT
    ): Flow<List<ConversationSearchHit>> {
        val query = ConversationSearchText.normalizeQuery(rawQuery) ?: return flowOf(emptyList())
        return dao.searchConversations(
            query = query,
            archivedOnly = archivedOnly,
            limit = limit.coerceIn(1, SEARCH_RESULT_LIMIT)
        ).map { rows ->
            rows.map { row ->
                ConversationSearchHit(
                    conversation = row.conversation,
                    titleMatched = row.matchedInTitle,
                    snippet = ConversationSearchText.cleanSnippet(row.matchedSnippet)
                )
            }
        }
    }

    suspend fun createConversation(
        title: String,
        providerId: Long?,
        modelName: String?
    ): Long {
        val now = System.currentTimeMillis()
        return dao.insertConversation(
            ConversationEntity(
                title = title,
                providerId = providerId,
                modelName = modelName,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    suspend fun addMessage(
        conversationId: Long,
        role: ChatRole,
        content: String,
        attachmentPath: String? = null
    ): Long {
        val now = System.currentTimeMillis()
        val id = dao.insertMessage(
            MessageEntity(
                conversationId = conversationId,
                role = role.name,
                content = content,
                attachmentPath = attachmentPath,
                createdAt = now
            )
        )
        // Only refresh the activity timestamp; the title stays what the user's first
        // message said when the conversation was created.
        dao.touch(conversationId, updatedAt = now)
        return id
    }

    /** Removes one message without changing the conversation's title or other rows. */
    suspend fun deleteMessage(id: Long) = dao.deleteMessage(id)

    /**
     * Exact batch delete of selected rows, not a tail delete. Keeps the caller's
     * "delete only what I selected" promise; chunks stay below SQLite's bind limit.
     */
    suspend fun deleteMessages(conversationId: Long, ids: Collection<Long>): Int {
        if (ids.isEmpty()) return 0
        var deleted = 0
        for (chunk in ids.toList().chunked(500)) {
            deleted += dao.deleteMessagesInConversation(conversationId, chunk)
        }
        return deleted
    }

    /** Deletes one turn and everything after it; returns false if the target is gone. */
    suspend fun deleteMessageAndAfter(
        conversationId: Long,
        messageId: Long,
        createdAt: Long
    ): Boolean = dao.deleteMessageAndAfter(conversationId, messageId, createdAt)

    /** Replaces a resumed assistant answer in place, so it stays one message in history. */
    suspend fun updateMessageContent(
        conversationId: Long,
        messageId: Long,
        content: String
    ): Boolean {
        val updated = dao.updateMessageContent(
            messageId = messageId,
            conversationId = conversationId,
            content = content
        ) > 0
        if (updated) {
            dao.touch(conversationId, updatedAt = System.currentTimeMillis())
        }
        return updated
    }

    suspend fun replaceUserMessageAndDropAfter(        conversationId: Long,
        messageId: Long,
        createdAt: Long,
        content: String
    ): Boolean {
        val replaced = dao.replaceUserMessageAndDropAfter(
            conversationId = conversationId,
            messageId = messageId,
            createdAt = createdAt,
            content = content
        )
        if (replaced) {
            dao.touch(conversationId, updatedAt = System.currentTimeMillis())
        }
        return replaced
    }

    suspend fun renameConversation(conversationId: Long, title: String) {
        dao.rename(conversationId, title, System.currentTimeMillis())
    }

    suspend fun setPinned(conversationId: Long, pinned: Boolean) {
        dao.setPinned(conversationId, pinned)
    }

    suspend fun setArchived(conversationId: Long, archived: Boolean) {
        dao.setArchived(conversationId, if (archived) System.currentTimeMillis() else null)
    }

    suspend fun deleteConversation(id: Long) = dao.deleteConversation(id)

    companion object {
        const val SEARCH_RESULT_LIMIT = 100
    }
}