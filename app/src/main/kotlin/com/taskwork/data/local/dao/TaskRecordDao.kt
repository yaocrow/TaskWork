package com.taskwork.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.taskwork.data.local.entity.TaskRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskRecordDao {

    @Query("SELECT * FROM task_records ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TaskRecordEntity>>

    @Query("SELECT * FROM task_records ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TaskRecordEntity>>

    @Query("SELECT * FROM task_records WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<TaskRecordEntity?>

    /** Latest run in a conversation, used to restore its statistics line after a restart. */
    @Query(
        "SELECT * FROM task_records WHERE conversationId = :conversationId " +
            "ORDER BY createdAt DESC, id DESC LIMIT 1"
    )
    fun observeLatestForConversation(conversationId: Long): Flow<TaskRecordEntity?>

    @Query("SELECT * FROM task_records ORDER BY createdAt DESC")
    suspend fun getAll(): List<TaskRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: TaskRecordEntity): Long

    /**
     * A run row is written as RUNNING before the loop starts. If the process is killed
     * mid-task that row would otherwise stay RUNNING forever, so startup sweeps it.
     */
    @Query(
        "UPDATE task_records SET status = :status, summary = :summary, " +
            "finishedAt = :finishedAt WHERE status = 'RUNNING'"
    )
    suspend fun markRunningAsInterrupted(status: String, summary: String, finishedAt: Long)
    @Query("DELETE FROM task_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** Deleting a chat must not leave a dead "open conversation" arrow on the home screen. */
    @Query("UPDATE task_records SET conversationId = NULL WHERE conversationId = :conversationId")
    suspend fun clearConversationLink(conversationId: Long)
}
