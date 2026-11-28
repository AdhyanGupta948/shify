package com.shify.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversionJobDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(jobs: List<ConversionJobEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: ConversionJobEntity)

    @Query("SELECT * FROM conversion_jobs WHERE batchId = :batchId ORDER BY createdAtMillis ASC")
    fun observeBatch(batchId: String): Flow<List<ConversionJobEntity>>

    @Query("SELECT * FROM conversion_jobs WHERE batchId = :batchId ORDER BY createdAtMillis ASC")
    suspend fun getBatch(batchId: String): List<ConversionJobEntity>

    @Query("SELECT * FROM conversion_jobs WHERE jobId = :jobId LIMIT 1")
    suspend fun getById(jobId: String): ConversionJobEntity?

    @Query("SELECT * FROM conversion_jobs WHERE state IN ('QUEUED', 'RUNNING')")
    suspend fun getIncompleteJobs(): List<ConversionJobEntity>

    @Query(
        "UPDATE conversion_jobs SET state = :state, progress = :progress, stepDescription = :step, " +
            "updatedAtMillis = :updatedAt WHERE jobId = :jobId AND state IN ('QUEUED', 'RUNNING')"
    )
    suspend fun updateProgress(jobId: String, state: String, progress: Float, step: String, updatedAt: Long)

    @Query(
        "UPDATE conversion_jobs SET state = 'DONE', progress = 1.0, stepDescription = 'Completed', " +
            "outputPath = :outputPath, outputName = :outputName, outputSizeBytes = :outputSizeBytes, " +
            "updatedAtMillis = :updatedAt WHERE jobId = :jobId"
    )
    suspend fun markDone(jobId: String, outputPath: String, outputName: String, outputSizeBytes: Long, updatedAt: Long)

    @Query(
        "UPDATE conversion_jobs SET state = 'FAILED', stepDescription = 'Failed', " +
            "failReason = :reason, updatedAtMillis = :updatedAt WHERE jobId = :jobId"
    )
    suspend fun markFailed(jobId: String, reason: String, updatedAt: Long)

    @Query(
        "UPDATE conversion_jobs SET state = 'CANCELLED', stepDescription = 'Cancelled', " +
            "updatedAtMillis = :updatedAt WHERE batchId = :batchId AND state IN ('QUEUED', 'RUNNING')"
    )
    suspend fun cancelRemainingInBatch(batchId: String, updatedAt: Long)

    @Query("UPDATE conversion_jobs SET state = 'QUEUED', progress = 0.0, stepDescription = 'Queued', failReason = NULL, updatedAtMillis = :updatedAt WHERE jobId = :jobId")
    suspend fun resetForRetry(jobId: String, updatedAt: Long)

    @Query("DELETE FROM conversion_jobs WHERE updatedAtMillis < :cutoffMillis AND state NOT IN ('QUEUED', 'RUNNING')")
    suspend fun pruneOldCompleted(cutoffMillis: Long)
}
