package com.taskwork.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.taskwork.data.local.entity.ScheduledTaskRunEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduledTaskRunDao {

    @Query(
        "SELECT * FROM scheduled_task_runs WHERE taskId = :taskId " +
            "ORDER BY finishedAt DESC, id DESC"
    )
    fun observeByTask(taskId: Long): Flow<List<ScheduledTaskRunEntity>>

    @Insert
    suspend fun insert(run: ScheduledTaskRunEntity): Long

    @Query(
        "DELETE FROM scheduled_task_runs WHERE taskId = :taskId AND id NOT IN (" +
            "SELECT id FROM scheduled_task_runs WHERE taskId = :taskId " +
            "ORDER BY finishedAt DESC, id DESC LIMIT :keep)"
    )
    suspend fun trimToLatest(taskId: Long, keep: Int)

    @Query("DELETE FROM scheduled_task_runs WHERE taskId = :taskId")
    suspend fun deleteByTask(taskId: Long)
}
