package com.taskwork.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.taskwork.data.local.entity.UsageRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UsageDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: UsageRecordEntity): Long

    @Query("SELECT * FROM usage_records ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<UsageRecordEntity>>

    @Query("SELECT * FROM usage_records ORDER BY createdAt DESC")
    suspend fun getAll(): List<UsageRecordEntity>

    @Query("DELETE FROM usage_records WHERE createdAt < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)

    @Query("DELETE FROM usage_records")
    suspend fun clear()
}
