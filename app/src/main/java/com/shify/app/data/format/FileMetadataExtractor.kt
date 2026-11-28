package com.shify.app.data.format

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import com.shify.app.model.FileSpecRow
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

sealed class ImportResult {
    data class Success(val fileItem: FileItem) : ImportResult()
    data class Error(val displayName: String, val reason: String) : ImportResult()
}

object FileMetadataExtractor {

    private val idSequence = AtomicLong(0L)

    private val INSPECTED_EXIF_TAGS = listOf(
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_COLOR_SPACE
    )

    fun extractMetadataResult(context: Context, uri: Uri): ImportResult {
        val fallbackName = "file_${System.currentTimeMillis()}"
        var displayName = fallbackName
        var sizeBytes = 0L

        try {
            val projection = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex != -1 && !cursor.isNull(nameIndex)) {
                        val name = cursor.getString(nameIndex)
                        if (!name.isNullOrBlank()) {
                            displayName = sanitizeDisplayName(name, fallbackName)
                        }
                    }
                    if (sizeIndex != -1 && !cursor.isNull(sizeIndex)) {
                        sizeBytes = cursor.getLong(sizeIndex)
                    }
                }
            }
        } catch (_: SecurityException) {
            return ImportResult.Error(displayName, "Permission denied to read selected file")
        } catch (_: Exception) {
            // Fall through to stream check
        }

        if (sizeBytes <= 0L) {
            try {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) sizeBytes = afd.length
                }
            } catch (_: SecurityException) {
                return ImportResult.Error(displayName, "Permission denied to access file")
            } catch (_: Exception) {
                // Unknown stream length; measure from stream read if small or verify readability below
            }
        }

        // Handle scheme=file if shared directly & fallback filename resolution from URI path/segment
        if (sizeBytes <= 0L && uri.scheme.equals("file", ignoreCase = true)) {
            uri.path?.let { path ->
                val f = File(path)
                if (f.exists()) sizeBytes = f.length()
            }
        }
        if (displayName == fallbackName) {
            val candidate = if (uri.scheme.equals("file", ignoreCase = true)) {
                uri.path?.let { File(it).name }
            } else {
                uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
            }
            if (!candidate.isNullOrBlank()) {
                displayName = sanitizeDisplayName(candidate, fallbackName)
            }
        }

        val baseName = if (displayName.contains('.')) displayName.substringBeforeLast('.') else displayName
        val safeBaseName = baseName.ifBlank { fallbackName }
        val ext = if (displayName.contains('.')) displayName.substringAfterLast('.').lowercase(Locale.US) else ""

        // Verify readability and inspect magic bytes
        val detectedFormat = try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return ImportResult.Error(displayName, "Unable to open file stream")
            stream.use { input ->
                FormatDetector.detectFromStream(input, ext)
            }
        } catch (_: SecurityException) {
            return ImportResult.Error(displayName, "Permission denied reading file content")
        } catch (e: Exception) {
            return ImportResult.Error(displayName, e.message ?: "Unable to read file")
        }

        if (sizeBytes == 0L) {
            // Check whether file genuinely has 0 bytes
            val hasBytes = try {
                context.contentResolver.openInputStream(uri)?.use { it.read() != -1 } ?: false
            } catch (_: Exception) {
                false
            }
            if (!hasBytes) {
                return ImportResult.Error(displayName, "File is empty (0 bytes)")
            }
        }

        val specs = mutableListOf<FileSpecRow>()
        val isSupported = detectedFormat.isSupported && FormatRegistry.isSupportedInputFormat(detectedFormat.format)
        val unsupportedReason = if (!isSupported) {
            "Unsupported format (${detectedFormat.format.ifBlank { "unknown" }})"
        } else null

        var widthPx: Int? = null
        var heightPx: Int? = null
        var durationMs: Long? = null
        var sampleRateHz: Int? = null
        var channels: Int? = null
        var bitrateBps: Long? = null
        var videoFps: Float? = null
        var detectedCodec: String? = null
        var validationError: String? = null

        when (detectedFormat.family) {
            FileFamily.IMAGE -> {
                if (isSupported) {
                    val imgInfo = inspectImageDetails(context, uri, detectedFormat)
                    widthPx = imgInfo.width
                    heightPx = imgInfo.height
                    if (imgInfo.headerCorrupt) {
                        validationError = "Corrupted or unreadable image header"
                    }
                    specs.add(FileSpecRow("TYPE", "${detectedFormat.format} · Image"))
                    if (imgInfo.width > 0 && imgInfo.height > 0) {
                        val mp = (imgInfo.width.toDouble() * imgInfo.height) / 1_000_000.0
                        specs.add(FileSpecRow("SIZE", "${imgInfo.width} × ${imgInfo.height} px"))
                        specs.add(FileSpecRow("RESOLUTION", "%.1f MP".format(mp)))
                    }
                    specs.add(FileSpecRow("WEIGHT", FileItem.formatByteSize(sizeBytes)))
                    specs.add(FileSpecRow("COLOR", imgInfo.colorSummary))
                    if (imgInfo.exifCount > 0) {
                        specs.add(FileSpecRow("META", "${imgInfo.exifCount} EXIF fields"))
                    } else {
                        specs.add(FileSpecRow("META", "No EXIF fields"))
                    }
                    val formatSpec = FormatRegistry.getFormatSpec(detectedFormat.format)
                    val traits = buildString {
                        append(if (formatSpec?.isLossyByDefault == true) "Lossy" else "Lossless")
                        append(" · ")
                        append(if (imgInfo.hasAlpha) "with alpha" else "no alpha")
                    }
                    specs.add(FileSpecRow("TRAITS", traits))
                } else {
                    specs.add(FileSpecRow("TYPE", "${detectedFormat.format} · Unsupported"))
                    specs.add(FileSpecRow("WEIGHT", FileItem.formatByteSize(sizeBytes)))
                    specs.add(FileSpecRow("MIME", detectedFormat.mimeType))
                }
            }

            FileFamily.AUDIO -> {
                val mediaMeta = inspectAudioVideoDetails(context, uri, isVideo = false)
                durationMs = mediaMeta.durationMs
                sampleRateHz = mediaMeta.sampleRateHz
                channels = mediaMeta.channels
                bitrateBps = mediaMeta.bitrateBps
                detectedCodec = mediaMeta.audioCodec

                specs.add(FileSpecRow("TYPE", "${detectedFormat.format} · Audio"))
                mediaMeta.durationMs?.takeIf { it > 0L }?.let {
                    specs.add(FileSpecRow("DURATION", formatDuration(it)))
                }
                specs.add(FileSpecRow("WEIGHT", FileItem.formatByteSize(sizeBytes)))
                specs.add(FileSpecRow("CODEC", mediaMeta.audioCodec ?: detectedFormat.format))
                mediaMeta.sampleRateHz?.let { sr ->
                    val khz = sr / 1000.0
                    val srText = if (khz % 1.0 == 0.0) "${khz.toInt()}.0 kHz" else "%.1f kHz".format(khz)
                    specs.add(FileSpecRow("SAMPLE RATE", srText))
                }
                val channelText = when (mediaMeta.channels) {
                    1 -> "Mono 1.0"
                    2 -> "Stereo 2.0"
                    null -> null
                    else -> "${mediaMeta.channels} ch"
                }
                val bitrateText = mediaMeta.bitrateBps?.takeIf { it > 0L }?.let { "${it / 1000} kbps" }
                val traitsParts = listOfNotNull(
                    channelText,
                    bitrateText,
                    if (FormatRegistry.getFormatSpec(detectedFormat.format)?.supportsLossless == true) "lossless" else "lossy"
                )
                if (traitsParts.isNotEmpty()) {
                    specs.add(FileSpecRow("TRAITS", traitsParts.joinToString(" · ")))
                }
            }

            FileFamily.VIDEO -> {
                val mediaMeta = inspectAudioVideoDetails(context, uri, isVideo = true)
                widthPx = mediaMeta.width
                heightPx = mediaMeta.height
                durationMs = mediaMeta.durationMs
                sampleRateHz = mediaMeta.sampleRateHz
                channels = mediaMeta.channels
                bitrateBps = mediaMeta.bitrateBps
                videoFps = mediaMeta.fps
                detectedCodec = mediaMeta.videoCodec

                specs.add(FileSpecRow("TYPE", "${detectedFormat.format} · Video"))
                mediaMeta.durationMs?.takeIf { it > 0L }?.let {
                    specs.add(FileSpecRow("DURATION", formatDuration(it)))
                }
                specs.add(FileSpecRow("WEIGHT", FileItem.formatByteSize(sizeBytes)))
                if (mediaMeta.width != null && mediaMeta.height != null) {
                    val fpsPart = mediaMeta.fps?.takeIf { it > 0f }?.let { " @ ${it.toInt()}fps" } ?: ""
                    specs.add(FileSpecRow("RESOLUTION", "${mediaMeta.width} × ${mediaMeta.height}$fpsPart"))
                }
                specs.add(FileSpecRow("CODEC", mediaMeta.videoCodec ?: detectedFormat.format))
                val audioPart = if (mediaMeta.hasAudio) {
                    val ch = when (mediaMeta.channels) {
                        1 -> "mono audio"
                        2 -> "stereo audio"
                        else -> "audio"
                    }
                    mediaMeta.audioCodec?.let { "$it · $ch" } ?: ch
                } else {
                    "no audio stream"
                }
                val bitratePart = mediaMeta.bitrateBps?.takeIf { it > 0L }?.let { "${it / 1000} kbps" }
                specs.add(FileSpecRow("TRAITS", listOfNotNull(bitratePart, audioPart).joinToString(" · ")))
            }
        }

        if (validationError != null) {
            return ImportResult.Error(displayName, validationError)
        }

        val uniqueFileId = "import_${System.currentTimeMillis()}_${idSequence.incrementAndGet()}"
        val item = FileItem(
            id = uniqueFileId,
            name = safeBaseName,
            extension = detectedFormat.format.lowercase(Locale.US),
            sizeBytes = sizeBytes.coerceAtLeast(1L),
            family = detectedFormat.family,
            specs = specs,
            contentUriString = uri.toString(),
            mimeType = detectedFormat.mimeType,
            widthPx = widthPx,
            heightPx = heightPx,
            durationMs = durationMs,
            audioSampleRateHz = sampleRateHz,
            audioChannels = channels,
            bitrateBps = bitrateBps,
            videoFps = videoFps,
            detectedCodec = detectedCodec,
            isSupportedInput = isSupported,
            unsupportedReason = unsupportedReason
        )
        return ImportResult.Success(item)
    }

    /**
     * Backward-compatible wrapper returning a FileItem directly (for callers expecting a single object).
     */
    fun extractMetadata(context: Context, uri: Uri): FileItem {
        return when (val res = extractMetadataResult(context, uri)) {
            is ImportResult.Success -> res.fileItem
            is ImportResult.Error -> {
                val safeName = res.displayName.substringBeforeLast('.').ifBlank { "invalid_file" }
                val ext = res.displayName.substringAfterLast('.', "").lowercase(Locale.US)
                FileItem(
                    id = "invalid_${System.currentTimeMillis()}_${idSequence.incrementAndGet()}",
                    name = safeName,
                    extension = ext,
                    sizeBytes = 0L,
                    family = FormatRegistry.getFamily(ext) ?: FileFamily.IMAGE,
                    specs = listOf(FileSpecRow("ERROR", res.reason)),
                    contentUriString = uri.toString(),
                    isSupportedInput = false,
                    unsupportedReason = res.reason
                )
            }
        }
    }

    private data class ImageDetails(
        val width: Int,
        val height: Int,
        val colorSummary: String,
        val hasAlpha: Boolean,
        val exifCount: Int,
        val headerCorrupt: Boolean
    )

    private fun inspectImageDetails(context: Context, uri: Uri, detected: DetectedFormat): ImageDetails {
        var width = 0
        var height = 0
        var hasAlpha = FormatRegistry.getFormatSpec(detected.format)?.supportsAlpha == true
        var colorSummary = "sRGB · 24-bit"
        var exifCount = 0
        var headerCorrupt = false

        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(stream, null, options)
                width = options.outWidth
                height = options.outHeight
                if (width <= 0 || height <= 0) {
                    headerCorrupt = true
                }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    val config = options.outConfig
                    val colorSpace = options.outColorSpace?.name ?: "sRGB"
                    val depth = when (config) {
                        Bitmap.Config.RGBA_F16 -> "64-bit"
                        Bitmap.Config.ARGB_8888 -> if (hasAlpha) "32-bit" else "24-bit"
                        Bitmap.Config.RGB_565 -> {
                            hasAlpha = false
                            "16-bit"
                        }
                        else -> if (hasAlpha) "32-bit" else "24-bit"
                    }
                    colorSummary = "$colorSpace · $depth"
                }
            }
        } catch (_: Exception) {
            headerCorrupt = true
        }

        if (FormatRegistry.getFormatSpec(detected.format)?.supportsMetadata == true) {
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val exif = ExifInterface(stream)
                    exifCount = INSPECTED_EXIF_TAGS.count { tag ->
                        !exif.getAttribute(tag).isNullOrBlank()
                    }
                }
            } catch (_: Exception) {
                // Not all streams carry EXIF headers
            }
        }

        return ImageDetails(width, height, colorSummary, hasAlpha, exifCount, headerCorrupt)
    }

    private data class MediaDetails(
        val durationMs: Long? = null,
        val width: Int? = null,
        val height: Int? = null,
        val fps: Float? = null,
        val bitrateBps: Long? = null,
        val sampleRateHz: Int? = null,
        val channels: Int? = null,
        val videoCodec: String? = null,
        val audioCodec: String? = null,
        val hasAudio: Boolean = true
    )

    private fun inspectAudioVideoDetails(context: Context, uri: Uri, isVideo: Boolean): MediaDetails {
        var durationMs: Long? = null
        var width: Int? = null
        var height: Int? = null
        var bitrateBps: Long? = null
        var sampleRateHz: Int? = null
        var channels: Int? = null
        var fps: Float? = null
        var videoCodec: String? = null
        var audioCodec: String? = null
        var hasAudio = !isVideo

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
            if (isVideo) {
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                    ?.equals("yes", ignoreCase = true) ?: false
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                    val frames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull()
                    if (frames != null && frames > 0 && durationMs != null && durationMs > 0L) {
                        fps = (frames * 1000f) / durationMs.toFloat()
                    }
                }
            } else {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    sampleRateHz = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
                }
            }
        } catch (_: Exception) {
            // Fall through to FFprobe
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }

        // Supplement detailed codec, sample rate, channel count, and fps via FFprobeKit
        try {
            val probePath = when {
                uri.scheme.equals("file", ignoreCase = true) -> uri.path
                else -> FFmpegKitConfig.getSafParameterForRead(context, uri)
            }
            if (!probePath.isNullOrBlank()) {
                val info = FFprobeKit.getMediaInformation(probePath, 3000)?.mediaInformation
                if (info != null) {
                    if (durationMs == null || durationMs <= 0L) {
                        info.duration?.toDoubleOrNull()?.let { sec ->
                            durationMs = (sec * 1000.0).toLong()
                        }
                    }
                    if (bitrateBps == null || bitrateBps <= 0L) {
                        bitrateBps = info.bitrate?.toLongOrNull()
                    }
                    val streams = info.streams ?: emptyList()
                    val vStream = streams.firstOrNull { it.type.equals("video", ignoreCase = true) }
                    val aStream = streams.firstOrNull { it.type.equals("audio", ignoreCase = true) }

                    if (vStream != null) {
                        if (width == null) width = vStream.width?.toInt()
                        if (height == null) height = vStream.height?.toInt()
                        videoCodec = vStream.codec?.uppercase(Locale.US)
                        fps = fps ?: parseRationalFps(vStream.averageFrameRate ?: vStream.realFrameRate)
                    }
                    if (aStream != null) {
                        hasAudio = true
                        audioCodec = aStream.codec?.uppercase(Locale.US)
                        if (sampleRateHz == null) sampleRateHz = aStream.sampleRate?.toIntOrNull()
                        channels = aStream.getNumberProperty("channels")?.toInt()
                            ?: inferChannelsFromLayout(aStream.channelLayout)
                    } else if (isVideo) {
                        hasAudio = false
                    }
                }
            }
        } catch (_: Throwable) {
            // Unavailable on JVM unit-test host without native .so libraries
        }

        return MediaDetails(
            durationMs = durationMs,
            width = width,
            height = height,
            fps = fps,
            bitrateBps = bitrateBps,
            sampleRateHz = sampleRateHz,
            channels = channels,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
            hasAudio = hasAudio
        )
    }

    internal fun parseRationalFps(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        return if (raw.contains('/')) {
            val parts = raw.split('/')
            val num = parts.getOrNull(0)?.toFloatOrNull() ?: return null
            val den = parts.getOrNull(1)?.toFloatOrNull()?.takeIf { it > 0f } ?: return null
            num / den
        } else {
            raw.toFloatOrNull()
        }
    }

    private fun inferChannelsFromLayout(layout: String?): Int? {
        if (layout.isNullOrBlank()) return null
        val lower = layout.lowercase(Locale.US)
        return when {
            lower.contains("mono") -> 1
            lower.contains("stereo") -> 2
            lower.contains("5.1") -> 6
            lower.contains("7.1") -> 8
            else -> null
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, mins, secs)
        } else {
            "%02d:%02d".format(mins, secs)
        }
    }

    internal fun sanitizeDisplayName(rawName: String, fallback: String): String {
        val leaf = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace("\u0000", "")
            .trim()
        return if (leaf.isEmpty() || leaf == "." || leaf == "..") fallback else leaf
    }
}
