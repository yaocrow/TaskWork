package com.taskwork.data.repository

import com.taskwork.data.local.dao.TaskRecordDao
import com.taskwork.data.local.entity.TaskRecordEntity
import kotlinx.coroutines.flow.Flow

class TaskRecordRepository(
    private val dao: TaskRecordDao
) {
    fun observeAll(): Flow<List<TaskRecordEntity>> = dao.observeAll()

    fun observeRecent(limit: Int = 5): Flow<List<TaskRecordEntity>> =
        dao.observeRecent(limit)

    fun observeById(id: Long): Flow<TaskRecordEntity?> = dao.observeById(id)

    fun observeLatestForConversation(conversationId: Long): Flow<TaskRecordEntity?> =
        dao.observeLatestForConversation(conversationId)

    suspend fun add(record: TaskRecordEntity): Long = dao.insert(record)

    suspend fun delete(id: Long) = dao.deleteById(id)

    suspend fun clearConversationLink(conversationId: Long) =
        dao.clearConversationLink(conversationId)

    /** Called once at app start to close runs orphaned by process death. */
    suspend fun markInterrupted() = dao.markRunningAsInterrupted(
        status = "INTERRUPTED",
        summary = "应用进程在任务完成前被终止；再次执行时会从当前屏幕重新开始，不沿用旧步骤",
        finishedAt = System.currentTimeMillis()
    )
}


