package com.taskwork.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.taskwork.data.local.entity.ScheduledTaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduledTaskDao {

    @Query(
        "SELECT * FROM scheduled_tasks " +
            "ORDER BY CASE status WHEN 'SCHEDULED' THEN 0 WHEN 'RUNNING' THEN 1 ELSE 2 END, " +
            "CASE WHEN status IN ('SCHEDULED', 'RUNNING') THEN triggerAt ELSE 0 END ASC, " +
            "finishedAt DESC, createdAt DESC"
    )
    fun observeAll(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id")
    suspend fun getById(id: Long): ScheduledTaskEntity?

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id")
    fun observeById(id: Long): Flow<ScheduledTaskEntity?>

    @Query("SELECT * FROM scheduled_tasks WHERE status = 'SCHEDULED'")
    suspend fun getScheduled(): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_tasks WHERE status = 'RUNNING'")
    suspend fun getRunning(): List<ScheduledTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: ScheduledTaskEntity): Long

    @Update
    suspend fun update(task: ScheduledTaskEntity)

    @Query(
        "UPDATE scheduled_tasks SET status = 'RUNNING', startedAt = :startedAt, " +
            "runCount = runCount + 1 WHERE id = :id"
    )
    suspend fun markRunning(id: Long, startedAt: Long)

    @Query(
        "UPDATE scheduled_tasks SET status = 'CANCELLED', finishedAt = :finishedAt " +
            "WHERE id = :id"
    )
    suspend fun markCancelled(id: Long, finishedAt: Long)

    @Query("DELETE FROM scheduled_tasks WHERE id = :id")
    suspend fun deleteById(id: Long)
}
