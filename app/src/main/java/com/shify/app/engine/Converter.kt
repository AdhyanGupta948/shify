package com.shify.app.engine

import com.shify.app.data.db.ConversionJobEntity
import com.shify.app.data.format.ConversionOptions
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.settings.SpeedMode
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import java.net.URLDecoder
import java.net.URLEncoder

enum class JobStatus {
    QUEUED,
    RUNNING,
    DONE,
    FAILED,
    CANCELLED;

    companion object {
        fun fromString(raw: String): JobStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FAILED
    }
}

data class BatchConversionRequest(
    val file: FileItem,
    val options: ConversionOptions
)

data class BatchProgressSnapshot(
    val batchId: String,
    val jobs: List<ConversionJobEntity>,
    val overallProgressPercent: Int,
    val activeJob: ConversionJobEntity?,
    val completedCount: Int,
    val failedCount: Int,
    val cancelledCount: Int,
    val runningOrQueuedCount: Int
) {
    val totalCount: Int get() = jobs.size
    val isFinished: Boolean get() = jobs.isNotEmpty() && runningOrQueuedCount == 0
    val isAllFailed: Boolean get() = isFinished && completedCount == 0 && failedCount > 0
    val isCancelledWithoutSuccess: Boolean get() = isFinished && completedCount == 0 && failedCount == 0 && cancelledCount > 0
}

sealed class ConversionState {
    data class Queued(val file: FileItem, val targetFormat: String) : ConversionState()
    data class Running(
        val file: FileItem,
        val targetFormat: String,
        val progress: Float,
        val step: String
    ) : ConversionState()
    data class Done(
        val file: FileItem,
        val targetFormat: String,
        val outputName: String,
        val outputPath: String,
        val outputSizeBytes: Long
    ) : ConversionState()
    data class Failed(
        val file: FileItem,
        val targetFormat: String,
        val reason: String
    ) : ConversionState()
    data class Cancelled(val file: FileItem, val targetFormat: String) : ConversionState()
}

object ConversionOptionsCodec {
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun dec(s: String): String = URLDecoder.decode(s, "UTF-8")

    fun encode(options: ConversionOptions): String {
        val pairs = buildList {
            add("targetFormat=${enc(options.targetFormat)}")
            add("qualityPercent=${options.qualityPercent}")
            options.resizeMaxEdgePx?.let { add("resizeMaxEdgePx=$it") }
            add("stripMetadata=${options.stripMetadata}")
            add("audioBitrateKbps=${options.audioBitrateKbps}")
            options.audioSampleRateHz?.let { add("audioSampleRateHz=$it") }
            options.audioChannels?.let { add("audioChannels=$it") }
            add("flacCompressionLevel=${options.flacCompressionLevel}")
            options.videoCodecId?.let { add("videoCodecId=${enc(it)}") }
            options.videoResolutionHeight?.let { add("videoResolutionHeight=$it") }
            options.videoFps?.let { add("videoFps=$it") }
            options.videoBitrateKbps?.let { add("videoBitrateKbps=$it") }
            add("includeAudio=${options.includeAudio}")
            options.videoAudioCodecId?.let { add("videoAudioCodecId=${enc(it)}") }
            add("speedMode=${enc(options.speedMode.name)}")
            options.customOutputBaseName?.let { add("customOutputBaseName=${enc(it)}") }
            options.destinationMode?.let { add("destinationMode=${enc(it.name)}") }
            options.customFolderUriString?.let { add("customFolderUriString=${enc(it)}") }
            options.customFolderLabel?.let { add("customFolderLabel=${enc(it)}") }
        }
        return pairs.joinToString("&")
    }

    fun decode(payload: String, fallbackTargetFormat: String = "WEBP"): ConversionOptions {
        return try {
            val map = payload.split('&')
                .mapNotNull { entry ->
                    val idx = entry.indexOf('=')
                    if (idx <= 0) null
                    else entry.substring(0, idx) to dec(entry.substring(idx + 1))
                }
                .toMap()

            ConversionOptions(
                targetFormat = map["targetFormat"] ?: fallbackTargetFormat,
                qualityPercent = map["qualityPercent"]?.toIntOrNull() ?: 82,
                resizeMaxEdgePx = map["resizeMaxEdgePx"]?.toIntOrNull(),
                stripMetadata = map["stripMetadata"]?.toBooleanStrictOrNull() ?: false,
                audioBitrateKbps = map["audioBitrateKbps"]?.toIntOrNull() ?: 192,
                audioSampleRateHz = map["audioSampleRateHz"]?.toIntOrNull(),
                audioChannels = map["audioChannels"]?.toIntOrNull(),
                flacCompressionLevel = map["flacCompressionLevel"]?.toIntOrNull() ?: 5,
                videoCodecId = map["videoCodecId"],
                videoResolutionHeight = map["videoResolutionHeight"]?.toIntOrNull(),
                videoFps = map["videoFps"]?.toIntOrNull(),
                videoBitrateKbps = map["videoBitrateKbps"]?.toIntOrNull(),
                includeAudio = map["includeAudio"]?.toBooleanStrictOrNull() ?: true,
                videoAudioCodecId = map["videoAudioCodecId"],
                speedMode = SpeedMode.fromLabel(map["speedMode"] ?: SpeedMode.BALANCED.name),
                customOutputBaseName = map["customOutputBaseName"],
                destinationMode = map["destinationMode"]?.let { SaveDestinationMode.fromName(it) },
                customFolderUriString = map["customFolderUriString"],
                customFolderLabel = map["customFolderLabel"]
            )
        } catch (_: Exception) {
            ConversionOptions(targetFormat = fallbackTargetFormat)
        }
    }
}

fun ConversionJobEntity.resolvedFamily(): FileFamily {
    return try {
        FileFamily.valueOf(family)
    } catch (_: Exception) {
        FileFamily.IMAGE
    }
}
