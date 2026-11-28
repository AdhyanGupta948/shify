package com.shify.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversion_jobs")
data class ConversionJobEntity(
    @PrimaryKey
    val jobId: String,
    val batchId: String,
    val fileId: String,
    val filename: String,
    val sourceUri: String?,
    val sourceFormat: String,
    val targetFormat: String,
    val family: String,
    val originalSizeBytes: Long,
    val optionsPayload: String,
    val state: String, // "QUEUED", "RUNNING", "DONE", "FAILED", "CANCELLED"
    val progress: Float = 0f,
    val stepDescription: String = "Queued",
    val outputPath: String? = null,
    val outputName: String? = null,
    val outputSizeBytes: Long = 0L,
    val failReason: String? = null,
    val destinationLabel: String = "DCIM/SHIFY Conversations",
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)
