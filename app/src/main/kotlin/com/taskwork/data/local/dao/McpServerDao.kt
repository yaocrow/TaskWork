package com.taskwork.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.taskwork.data.local.entity.McpServerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface McpServerDao {
    @Query("SELECT * FROM mcp_servers ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<McpServerEntity>>

    @Query("SELECT * FROM mcp_servers ORDER BY updatedAt DESC")
    suspend fun getAll(): List<McpServerEntity>

    @Query("SELECT * FROM mcp_servers WHERE enabled = 1 ORDER BY updatedAt DESC")
    suspend fun getEnabled(): List<McpServerEntity>

    @Query("SELECT * FROM mcp_servers WHERE id = :id")
    suspend fun getById(id: Long): McpServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: McpServerEntity): Long

    @Update
    suspend fun update(entity: McpServerEntity)

    @Query("DELETE FROM mcp_servers WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query(
        "UPDATE mcp_servers SET discoveredToolsJson = :toolsJson, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateDiscoveredTools(id: Long, toolsJson: String, updatedAt: Long)
}