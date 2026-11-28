package com.shify.app.data.db

import android.content.Context
import com.shify.app.model.ConversionJobRecord
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ConversionHistoryRepository(private val dao: ConversionHistoryDao) {

    val historyRecords: Flow<List<ConversionJobRecord>> = dao.getAll().map { entities ->
        if (entities.isEmpty()) {
            emptyList()
        } else {
            val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
            val nowCal = Calendar.getInstance()
            val itemCal = Calendar.getInstance()
            val nowYear = nowCal.get(Calendar.YEAR)
            val nowDay = nowCal.get(Calendar.DAY_OF_YEAR)
            entities.map { entity ->
                entity.toRecord(timeFormat, itemCal, nowYear, nowDay)
            }
        }
    }

    suspend fun getEntityById(id: Long): ConversionHistoryEntity? = dao.getById(id)

    suspend fun recordConversion(
        filename: String,
        sourceFormat: String,
        targetFormat: String,
        originalSizeBytes: Long,
        outputSizeBytes: Long,
        status: String,
        outputUri: String? = null,
        failReason: String? = null,
        family: FileFamily = FileFamily.IMAGE,
        sourceUri: String? = null,
        outputFileName: String? = null,
        settingsSummary: String = "",
        optionsPayload: String? = null
    ): Long {
        val entity = ConversionHistoryEntity(
            filename = filename,
            sourceFormat = sourceFormat.uppercase(),
            targetFormat = targetFormat.uppercase(),
            originalSizeBytes = originalSizeBytes,
            outputSizeBytes = outputSizeBytes,
            status = status,
            timestampMillis = System.currentTimeMillis(),
            outputUri = outputUri,
            failReason = failReason,
            family = family.name,
            sourceUri = sourceUri,
            outputFileName = outputFileName,
            settingsSummary = settingsSummary,
            optionsPayload = optionsPayload
        )
        return dao.insert(entity)
    }

    suspend fun deleteRecord(id: Long) {
        dao.deleteById(id)
    }

    suspend fun clearHistory() {
        dao.clearAll()
    }

    private fun ConversionHistoryEntity.toRecord(
        timeFormat: SimpleDateFormat,
        itemCal: Calendar,
        nowYear: Int,
        nowDay: Int
    ): ConversionJobRecord {
        val origMb = originalSizeBytes / (1024.0 * 1024.0)
        val outMb = outputSizeBytes / (1024.0 * 1024.0)
        val origStr = when {
            origMb >= 1.0 && outMb >= 1.0 -> "%.1f".format(origMb)
            else -> FileItem.formatByteSize(originalSizeBytes)
        }
        val outStr = FileItem.formatByteSize(outputSizeBytes)

        val timeStr = timeFormat.format(Date(timestampMillis))

        itemCal.timeInMillis = timestampMillis
        val isToday = nowYear == itemCal.get(Calendar.YEAR) &&
            nowDay == itemCal.get(Calendar.DAY_OF_YEAR)

        val resolvedFamily = try {
            FileFamily.valueOf(family)
        } catch (_: Exception) {
            FileFamily.IMAGE
        }

        val statusLabel = when (status) {
            "SUCCESS" -> "$origStr→$outStr"
            "CANCELLED" -> "Cancelled"
            else -> "Failed"
        }

        return ConversionJobRecord(
            id = id.toString(),
            filename = filename,
            pair = "$sourceFormat→$targetFormat",
            sizes = statusLabel,
            time = timeStr,
            family = resolvedFamily,
            isFailed = status != "SUCCESS",
            failReason = failReason,
            isToday = isToday,
            outputUriString = outputUri,
            sourceUriString = sourceUri,
            originalSizeBytes = originalSizeBytes,
            outputSizeBytes = outputSizeBytes,
            timestampMillis = timestampMillis,
            settingsSummary = settingsSummary,
            targetFormat = targetFormat,
            status = status,
            outputFileName = outputFileName
        )
    }

    companion object {
        @Volatile
        private var INSTANCE: ConversionHistoryRepository? = null

        fun getInstance(context: Context): ConversionHistoryRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val db = ShifyDatabase.getInstance(context)
                    ConversionHistoryRepository(db.conversionHistoryDao()).also { INSTANCE = it }
                }
            }
        }
    }
}
