package com.shify.app.engine

import android.content.Context
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.Level
import com.arthenica.ffmpegkit.ReturnCode
import com.shify.app.data.format.ConversionOptions
import com.shify.app.data.format.FormatDetector
import com.shify.app.data.format.FormatRegistry
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.settings.SpeedMode
import com.shify.app.data.storage.FolderPermissionStatus
import com.shify.app.data.storage.OutputManager
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

data class MediaConversionResult(
    val outputUriString: String,
    val outputName: String,
    val outputSizeBytes: Long,
    val outputFormat: String,
    val locationLabel: String,
    val codecUsed: String
)

internal data class VideoEncoderAttempt(
    val videoCodecArg: String,
    val label: String,
    val alignStep: Int,
    val extraArgs: List<String>
)

class FFmpegMediaEngine(context: Context) {

    private val appContext: Context = context.applicationContext

    fun isNativeAvailable(): Boolean {
        return try {
            FFmpegKitConfig.setLogLevel(Level.AV_LOG_WARNING)
            FFmpegKitConfig.getFFmpegVersion().isNotBlank()
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun convertMedia(
        file: FileItem,
        options: ConversionOptions,
        destinationMode: SaveDestinationMode = options.destinationMode ?: SaveDestinationMode.SHIFY_CONVERSATIONS,
        customFolderUriString: String? = options.customFolderUriString,
        destinationDirOverride: File? = null,
        fallbackFile: File? = null,
        onProgress: (Float, String) -> Unit
    ): Result<MediaConversionResult> {
        val targetNorm = FormatRegistry.normalizeFormatId(options.targetFormat)
        val compat = FormatRegistry.checkCompatibility(
            sourceFormat = file.extension,
            targetFormat = targetNorm,
            videoCodecId = options.videoCodecId,
            videoAudioCodecId = options.videoAudioCodecId
        )
        if (!compat.isSupported) {
            return Result.failure(IllegalArgumentException(compat.unavailableReason ?: "Unsupported conversion pair"))
        }

        if (destinationDirOverride == null && destinationMode == SaveDestinationMode.CUSTOM_FOLDER) {
            when (OutputManager.checkCustomFolderStatus(appContext, customFolderUriString)) {
                FolderPermissionStatus.NOT_SELECTED ->
                    return Result.failure(IllegalStateException("No custom folder selected"))
                FolderPermissionStatus.REVOKED ->
                    return Result.failure(IllegalStateException("Custom folder permission revoked — re-select folder"))
                FolderPermissionStatus.OK -> Unit
            }
        }

        if (!isNativeAvailable()) {
            return Result.failure(
                IllegalStateException("Native media engine unavailable on this device architecture (${android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"})")
            )
        }

        val estimatedOut = FormatRegistry.estimateOutputBytes(file, options)
        if (!OutputManager.hasEnoughStorage(appContext, estimatedOut)) {
            return Result.failure(IllegalStateException("Not enough storage space for conversion"))
        }

        val targetSpec = FormatRegistry.getFormatSpec(targetNorm)
            ?: return Result.failure(IllegalArgumentException("Unknown target format: $targetNorm"))

        var stagedInput: File? = null
        var tempOutput: File? = null

        try {
            coroutineContext.ensureActive()
            onProgress(0.05f, "Probing media streams")

            val inputUri = file.contentUriString?.let { Uri.parse(it) }
            val resolvedInput = resolveInputSource(file, inputUri, fallbackFile)
                ?: return Result.failure(IllegalStateException("Cannot open source media stream"))

            stagedInput = resolvedInput.stagedTempFile
            val inputPath = resolvedInput.ffmpegInputArg

            // Probe actual stream layout & duration from FFprobe
            val probe = probeStreams(inputPath)
            if (probe == null && resolvedInput.wasSafProtocol && inputUri != null) {
                // Retry via temporary local copy for non-seekable virtual SAF providers
                val fallbackStage = OutputManager.createStagingInputFile(appContext, inputUri, file.extension)
                if (fallbackStage != null) {
                    stagedInput = fallbackStage
                }
            }

            val finalInputPath = stagedInput?.absolutePath ?: inputPath
            val streamProbe = probe ?: probeStreams(finalInputPath)
                ?: return Result.failure(IllegalStateException("Corrupt header: unreadable media container"))

            val durationMs = streamProbe.durationMs.takeIf { it > 0L } ?: (file.durationMs ?: 0L)

            if (targetSpec.family == FileFamily.VIDEO && !streamProbe.hasVideo) {
                return Result.failure(IllegalStateException("Source file does not contain a video stream"))
            }
            if (targetSpec.family == FileFamily.AUDIO && !streamProbe.hasAudio) {
                return Result.failure(IllegalStateException("Source file does not contain an audio stream"))
            }

            coroutineContext.ensureActive()

            val targetExt = targetSpec.canonicalExtension
            val initialTemp = OutputManager.createTempFile(appContext, targetExt)
            tempOutput = initialTemp

            if (targetSpec.family == FileFamily.AUDIO) {
                val (args, codecLabel) = buildAudioCommand(
                    inputPath = finalInputPath,
                    outputPath = initialTemp.absolutePath,
                    targetNorm = targetNorm,
                    options = options
                )
                onProgress(0.10f, "Encoding $targetNorm ($codecLabel)")
                val execResult = runFFmpegCancellable(
                    args = args,
                    durationMs = durationMs,
                    onProgress = { pct ->
                        onProgress(0.10f + pct * 0.80f, "Encoding $targetNorm")
                    }
                )
                if (execResult.cancelled) {
                    throw CancellationException("Conversion cancelled")
                }
                if (!execResult.success) {
                    return Result.failure(IllegalStateException(execResult.errorSummary))
                }

                return finalizeValidatedMedia(
                    tempOutput = initialTemp,
                    file = file,
                    options = options,
                    targetNorm = targetNorm,
                    targetExt = targetExt,
                    codecLabel = codecLabel,
                    destinationMode = destinationMode,
                    customFolderUriString = customFolderUriString,
                    destinationDirOverride = destinationDirOverride,
                    expectVideo = false,
                    onProgress = onProgress
                ).also { if (it.isSuccess) tempOutput = null }
            } else {
                // Video conversion with hardware-first + safe software encoder fallback
                val attempts = buildVideoAttempts(
                    targetNorm = targetNorm,
                    options = options
                )
                var lastError = "Video encoding failed"
                var completedCodec: String? = null
                var currentVideoOut = initialTemp

                for ((attemptIdx, attempt) in attempts.withIndex()) {
                    coroutineContext.ensureActive()
                    if (attemptIdx > 0) {
                        currentVideoOut.delete()
                        currentVideoOut = OutputManager.createTempFile(appContext, targetExt)
                        tempOutput = currentVideoOut
                        onProgress(0.10f, "Retrying with software ${attempt.label}")
                    } else {
                        onProgress(0.10f, "Encoding $targetNorm (${attempt.label})")
                    }

                    val args = buildVideoCommand(
                        inputPath = finalInputPath,
                        outputPath = currentVideoOut.absolutePath,
                        targetNorm = targetNorm,
                        options = options,
                        hasAudioStream = streamProbe.hasAudio,
                        sourceWidth = streamProbe.width,
                        sourceHeight = streamProbe.height,
                        attempt = attempt
                    )

                    val execResult = runFFmpegCancellable(
                        args = args,
                        durationMs = durationMs,
                        onProgress = { pct ->
                            onProgress(0.10f + pct * 0.80f, "Encoding $targetNorm (${attempt.label})")
                        }
                    )
                    if (execResult.cancelled) {
                        throw CancellationException("Conversion cancelled")
                    }
                    if (execResult.success && currentVideoOut.exists() && currentVideoOut.length() > 0L) {
                        completedCodec = attempt.label
                        break
                    } else {
                        lastError = execResult.errorSummary
                    }
                }

                val codecUsed = completedCodec
                    ?: return Result.failure(IllegalStateException(lastError))

                return finalizeValidatedMedia(
                    tempOutput = currentVideoOut,
                    file = file,
                    options = options,
                    targetNorm = targetNorm,
                    targetExt = targetExt,
                    codecLabel = codecUsed,
                    destinationMode = destinationMode,
                    customFolderUriString = customFolderUriString,
                    destinationDirOverride = destinationDirOverride,
                    expectVideo = true,
                    onProgress = onProgress
                ).also { if (it.isSuccess) tempOutput = null }
            }
        } catch (e: CancellationException) {
            tempOutput?.delete()
            throw e
        } catch (e: Exception) {
            tempOutput?.delete()
            return Result.failure(e)
        } finally {
            stagedInput?.delete()
            tempOutput?.let { if (it.exists()) it.delete() }
        }
    }

    private suspend fun finalizeValidatedMedia(
        tempOutput: File,
        file: FileItem,
        options: ConversionOptions,
        targetNorm: String,
        targetExt: String,
        codecLabel: String,
        destinationMode: SaveDestinationMode,
        customFolderUriString: String?,
        destinationDirOverride: File?,
        expectVideo: Boolean,
        onProgress: (Float, String) -> Unit
    ): Result<MediaConversionResult> {
        coroutineContext.ensureActive()
        onProgress(0.92f, "Validating output file")

        if (!tempOutput.exists() || tempOutput.length() <= 0L) {
            return Result.failure(IllegalStateException("Generated output file is empty"))
        }

        val detected = FileInputStream(tempOutput).use {
            FormatDetector.detectFromStream(it, targetExt)
        }
        if (targetNorm == "MKV" && detected.format !in setOf("MKV", "WEBM")) {
            return Result.failure(IllegalStateException("Output container validation failed (got ${detected.format})"))
        } else if (targetNorm == "AAC" && detected.format !in setOf("AAC", "MP4")) {
            return Result.failure(IllegalStateException("Output AAC validation failed (got ${detected.format})"))
        }

        val verifyProbe = probeStreams(tempOutput.absolutePath)
            ?: return Result.failure(IllegalStateException("Output media header validation failed"))

        if (expectVideo && !verifyProbe.hasVideo) {
            return Result.failure(IllegalStateException("Output validation failed: missing video stream"))
        }
        if (!expectVideo && !verifyProbe.hasAudio) {
            return Result.failure(IllegalStateException("Output validation failed: missing audio stream"))
        }

        onProgress(0.96f, "Saving to destination")
        val baseName = options.customOutputBaseName?.takeIf { it.isNotBlank() } ?: file.name
        val savedResult = OutputManager.finalizeTempOutput(
            context = appContext,
            validatedTempFile = tempOutput,
            originalBaseName = baseName,
            targetFormat = targetNorm,
            destinationMode = destinationMode,
            customFolderUriString = customFolderUriString,
            destinationDirOverride = destinationDirOverride
        )

        return savedResult.map { saved ->
            onProgress(1.0f, "Completed")
            MediaConversionResult(
                outputUriString = saved.uriString,
                outputName = saved.displayName,
                outputSizeBytes = saved.sizeBytes,
                outputFormat = targetNorm,
                locationLabel = saved.locationLabel,
                codecUsed = codecLabel
            )
        }
    }

    private data class ResolvedInput(
        val ffmpegInputArg: String,
        val wasSafProtocol: Boolean = false,
        val stagedTempFile: File? = null
    )

    private fun resolveInputSource(file: FileItem, uri: Uri?, fallbackFile: File?): ResolvedInput? {
        if (fallbackFile != null && fallbackFile.exists()) {
            return ResolvedInput(fallbackFile.absolutePath)
        }
        if (uri == null) return null
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val path = uri.path ?: return null
            return File(path).takeIf { it.exists() }?.let { ResolvedInput(it.absolutePath) }
        }
        return try {
            val safParam = FFmpegKitConfig.getSafParameterForRead(appContext, uri)
            if (!safParam.isNullOrBlank()) {
                ResolvedInput(safParam, wasSafProtocol = true)
            } else {
                val staged = OutputManager.createStagingInputFile(appContext, uri, file.extension)
                staged?.let { ResolvedInput(it.absolutePath, stagedTempFile = it) }
            }
        } catch (_: Exception) {
            val staged = OutputManager.createStagingInputFile(appContext, uri, file.extension)
            staged?.let { ResolvedInput(it.absolutePath, stagedTempFile = it) }
        }
    }

    private data class ProbeInfo(
        val durationMs: Long,
        val hasVideo: Boolean,
        val hasAudio: Boolean,
        val width: Int?,
        val height: Int?
    )

    private fun probeStreams(path: String): ProbeInfo? {
        return try {
            val session = FFprobeKit.getMediaInformation(path, 5000)
            val info = session?.mediaInformation ?: return null
            val durationMs = ((info.duration?.toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
            val streams = info.streams ?: emptyList()
            val videoStream = streams.firstOrNull {
                it.type.equals("video", ignoreCase = true) &&
                    !(it.codec?.equals("mjpeg", ignoreCase = true) == true && streams.any { s -> s.type.equals("audio", ignoreCase = true) })
            }
            val audioStream = streams.firstOrNull { it.type.equals("audio", ignoreCase = true) }
            ProbeInfo(
                durationMs = durationMs,
                hasVideo = videoStream != null,
                hasAudio = audioStream != null,
                width = videoStream?.width?.toInt(),
                height = videoStream?.height?.toInt()
            )
        } catch (_: Throwable) {
            null
        }
    }

    internal fun buildAudioCommand(
        inputPath: String,
        outputPath: String,
        targetNorm: String,
        options: ConversionOptions
    ): Pair<Array<String>, String> {
        val args = mutableListOf("-y", "-i", inputPath, "-vn")

        if (options.speedMode.ffmpegThreads > 0) {
            args += listOf("-threads", options.speedMode.ffmpegThreads.toString())
        }
        args += listOf("-map_metadata", if (options.stripMetadata) "-1" else "0")

        val codecLabel: String
        when (targetNorm) {
            "MP3" -> {
                codecLabel = "LAME MP3"
                args += listOf("-c:a", "libmp3lame", "-b:a", "${options.audioBitrateKbps}k")
                // Standard MPEG-1 supports 32/44.1/48 kHz; clamp unsafe high rates
                val sr = options.audioSampleRateHz ?: 44100
                args += listOf("-ar", sr.coerceAtMost(48000).toString())
                options.audioChannels?.let { args += listOf("-ac", it.coerceIn(1, 2).toString()) }
                args += listOf("-f", "mp3")
            }
            "WAV" -> {
                codecLabel = "Linear PCM 16-bit"
                args += listOf("-c:a", "pcm_s16le")
                options.audioSampleRateHz?.let { args += listOf("-ar", it.toString()) }
                options.audioChannels?.let { args += listOf("-ac", it.coerceIn(1, 2).toString()) }
                args += listOf("-f", "wav")
            }
            "AAC" -> {
                codecLabel = "AAC ADTS"
                args += listOf("-c:a", "aac", "-b:a", "${options.audioBitrateKbps}k")
                options.audioSampleRateHz?.let { args += listOf("-ar", it.toString()) }
                options.audioChannels?.let { args += listOf("-ac", it.coerceIn(1, 2).toString()) }
                args += listOf("-f", "adts")
            }
            "FLAC" -> {
                codecLabel = "FLAC Lossless"
                args += listOf("-c:a", "flac", "-compression_level", options.flacCompressionLevel.coerceIn(0, 8).toString())
                options.audioSampleRateHz?.let { args += listOf("-ar", it.toString()) }
                options.audioChannels?.let { args += listOf("-ac", it.coerceIn(1, 2).toString()) }
                args += listOf("-f", "flac")
            }
            "OGG" -> {
                codecLabel = "Ogg Vorbis"
                args += listOf("-c:a", "libvorbis", "-b:a", "${options.audioBitrateKbps}k")
                options.audioSampleRateHz?.let { args += listOf("-ar", it.toString()) }
                options.audioChannels?.let { args += listOf("-ac", it.coerceIn(1, 2).toString()) }
                args += listOf("-f", "ogg")
            }
            else -> throw IllegalArgumentException("Unsupported audio target: $targetNorm")
        }

        args += outputPath
        return args.toTypedArray() to codecLabel
    }

    internal fun buildVideoAttempts(
        targetNorm: String,
        options: ConversionOptions
    ): List<VideoEncoderAttempt> {
        val defaultCodec = FormatRegistry.getVideoCodecsForContainer(targetNorm).firstOrNull()?.id ?: "H264"
        val requestedCodec = (options.videoCodecId ?: defaultCodec).uppercase(Locale.US)
        val resHeight = options.videoResolutionHeight ?: 1080
        val defaultKbps = when {
            resHeight >= 2160 -> 14_000
            resHeight >= 1080 -> 5_000
            resHeight >= 720 -> 2_800
            else -> 1_400
        }
        val speedFactor = when (options.speedMode) {
            SpeedMode.BATT -> 0.85
            SpeedMode.BALANCED -> 1.0
            SpeedMode.MAX -> 1.25
        }
        val videoKbps = (options.videoBitrateKbps ?: (defaultKbps * speedFactor).toInt()).coerceIn(400, 30_000)

        return when (requestedCodec) {
            "HEVC" -> listOf(
                VideoEncoderAttempt("hevc_mediacodec", "HEVC HW", 2, listOf("-b:v", "${videoKbps}k")),
                VideoEncoderAttempt("libkvazaar", "HEVC SW", 8, listOf("-b:v", "${videoKbps}k", "-pix_fmt", "yuv420p"))
            )
            "VP9" -> {
                val cpuUsed = when (options.speedMode) {
                    SpeedMode.BATT -> "6"
                    SpeedMode.BALANCED -> "5"
                    SpeedMode.MAX -> "4"
                }
                listOf(
                    VideoEncoderAttempt(
                        "libvpx-vp9",
                        "VP9",
                        2,
                        listOf("-b:v", "${videoKbps}k", "-deadline", "realtime", "-cpu-used", cpuUsed, "-row-mt", "1", "-pix_fmt", "yuv420p")
                    )
                )
            }
            "VP8" -> listOf(
                VideoEncoderAttempt(
                    "libvpx",
                    "VP8",
                    2,
                    listOf("-b:v", "${videoKbps}k", "-deadline", "realtime", "-cpu-used", "5", "-pix_fmt", "yuv420p")
                )
            )
            "MPEG4" -> listOf(
                VideoEncoderAttempt(
                    "mpeg4",
                    "MPEG-4",
                    2,
                    listOf("-b:v", "${videoKbps}k", "-pix_fmt", "yuv420p")
                )
            )
            else -> listOf( // H264
                VideoEncoderAttempt("h264_mediacodec", "H.264 HW", 2, listOf("-b:v", "${videoKbps}k")),
                VideoEncoderAttempt("libopenh264", "OpenH264", 2, listOf("-b:v", "${videoKbps}k", "-pix_fmt", "yuv420p"))
            )
        }
    }

    internal fun buildVideoCommand(
        inputPath: String,
        outputPath: String,
        targetNorm: String,
        options: ConversionOptions,
        hasAudioStream: Boolean,
        sourceWidth: Int?,
        sourceHeight: Int?,
        attempt: VideoEncoderAttempt
    ): Array<String> {
        val args = mutableListOf("-y", "-i", inputPath)

        if (options.speedMode.ffmpegThreads > 0) {
            args += listOf("-threads", options.speedMode.ffmpegThreads.toString())
        }

        // Explicit stream mapping & synchronization
        args += listOf("-map", "0:v:0")
        if (options.includeAudio && hasAudioStream) {
            args += listOf("-map", "0:a:0?")
        } else {
            args += "-an"
        }

        args += listOf("-map_metadata", if (options.stripMetadata) "-1" else "0")

        // Scaling preserving aspect ratio without upscaling & aligned to encoder requirements
        val align = attempt.alignStep.coerceAtLeast(2)
        val scaleFilter = if (options.videoResolutionHeight != null) {
            val targetH = options.videoResolutionHeight
            "scale=-$align:'min(ih,$targetH)',scale=trunc(iw/$align)*$align:trunc(ih/$align)*$align"
        } else {
            "scale=trunc(iw/$align)*$align:trunc(ih/$align)*$align"
        }
        args += listOf("-vf", scaleFilter)

        // Frame rate control
        if (options.videoFps != null) {
            args += listOf("-r", options.videoFps.toString(), "-fps_mode", "cfr")
        }

        // Video encoder args
        args += listOf("-c:v", attempt.videoCodecArg)
        args += attempt.extraArgs

        // Compatible audio stream encoder inside target container
        if (options.includeAudio && hasAudioStream) {
            val defaultAudio = FormatRegistry.getAudioCodecsForVideoContainer(targetNorm).firstOrNull()?.id ?: "AAC"
            val chosenAudio = (options.videoAudioCodecId ?: defaultAudio).uppercase(Locale.US)
            val audioKbps = options.audioBitrateKbps.coerceIn(96, 320)
            when (chosenAudio) {
                "PCM" -> args += listOf("-c:a", "pcm_s16le")
                "OPUS" -> args += listOf("-c:a", "libopus", "-b:a", "${audioKbps}k")
                "VORBIS" -> args += listOf("-c:a", "libvorbis", "-b:a", "${audioKbps}k")
                "FLAC" -> args += listOf("-c:a", "flac")
                "MP3" -> args += listOf("-c:a", "libmp3lame", "-b:a", "${audioKbps}k")
                else -> args += listOf("-c:a", "aac", "-b:a", "${audioKbps}k", "-ac", "2")
            }
        }

        // Container flags
        when (targetNorm) {
            "MP4" -> args += listOf("-movflags", "+faststart", "-f", "mp4")
            "MOV" -> args += listOf("-movflags", "+faststart", "-f", "mov")
            "MKV" -> args += listOf("-f", "matroska")
            "WEBM" -> args += listOf("-f", "webm")
        }

        args += outputPath
        return args.toTypedArray()
    }

    private data class FFmpegExecResult(
        val success: Boolean,
        val cancelled: Boolean,
        val errorSummary: String
    )

    private suspend fun runFFmpegCancellable(
        args: Array<String>,
        durationMs: Long,
        onProgress: (Float) -> Unit
    ): FFmpegExecResult = suspendCancellableCoroutine { cont ->
        val recentLogs = ArrayDeque<String>(24)
        var sessionRef: FFmpegSession? = null

        val session = FFmpegKit.executeWithArgumentsAsync(
            args,
            { completedSession ->
                val rc = completedSession.returnCode
                val ok = ReturnCode.isSuccess(rc)
                val cancelled = ReturnCode.isCancel(rc)
                val errorText = if (!ok && !cancelled) {
                    val lastErr = synchronized(recentLogs) {
                        recentLogs.lastOrNull { it.isNotBlank() }
                    }
                    extractConciseFailureReason(lastErr)
                } else ""
                if (cont.isActive) {
                    cont.resume(FFmpegExecResult(ok, cancelled, errorText))
                }
            },
            { log ->
                val msg = log.message?.trim()
                if (!msg.isNullOrBlank()) {
                    synchronized(recentLogs) {
                        if (recentLogs.size >= 24) recentLogs.removeFirst()
                        recentLogs.addLast(msg)
                    }
                }
            },
            { stats ->
                if (durationMs > 0L && stats.time > 0.0) {
                    val fraction = (stats.time / durationMs.toDouble()).toFloat().coerceIn(0.02f, 0.97f)
                    onProgress(fraction)
                }
            }
        )
        sessionRef = session
        cont.invokeOnCancellation {
            sessionRef?.let {
                try {
                    FFmpegKit.cancel(it.sessionId)
                } catch (_: Throwable) {}
            }
        }
    }

    internal fun extractConciseFailureReason(rawLog: String?): String {
        if (rawLog.isNullOrBlank()) return "Encoding failed"
        val lower = rawLog.lowercase(Locale.US)
        return when {
            lower.contains("no space left") -> "Not enough storage"
            lower.contains("permission denied") -> "Storage access denied"
            lower.contains("invalid data") || lower.contains("moov atom not found") -> "Corrupt media header"
            lower.contains("unknown encoder") || lower.contains("codec not currently supported") -> "Unsupported codec combination"
            else -> rawLog.take(72)
        }
    }
}
