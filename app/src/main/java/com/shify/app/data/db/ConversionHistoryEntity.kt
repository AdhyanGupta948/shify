package com.shify.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversion_history")
data class ConversionHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val filename: String,
    val sourceFormat: String,
    val targetFormat: String,
    val originalSizeBytes: Long,
    val outputSizeBytes: Long,
    val status: String, // "SUCCESS", "FAILED", "CANCELLED"
    val timestampMillis: Long,
    val outputUri: String?,
    val failReason: String?,
    val family: String, // "IMAGE", "AUDIO", "VIDEO"
    val sourceUri: String? = null,
    val outputFileName: String? = null,
    val settingsSummary: String = "",
    val optionsPayload: String? = null
)
