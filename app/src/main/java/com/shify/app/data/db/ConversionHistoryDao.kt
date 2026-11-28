package com.shify.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversionHistoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ConversionHistoryEntity): Long

    @Query("SELECT * FROM conversion_history ORDER BY timestampMillis DESC")
    fun getAll(): Flow<List<ConversionHistoryEntity>>

    @Query("SELECT * FROM conversion_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ConversionHistoryEntity?

    @Query("DELETE FROM conversion_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM conversion_history")
    suspend fun clearAll()
}
