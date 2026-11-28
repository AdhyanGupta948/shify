package com.shify.app.data.format

import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.settings.SpeedMode
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import kotlin.math.roundToLong

enum class EngineKind(val label: String) {
    IMAGE_BITMAP("Android Bitmap / BMP Encoder"),
    FFMPEG_AUDIO("FFmpeg 8.1 Audio Pipeline"),
    FFMPEG_VIDEO("FFmpeg 8.1 Video + MediaCodec Pipeline")
}

data class CodecOption(
    val id: String,
    val label: String,
    val isLossy: Boolean,
    val note: String
)

data class FormatSpec(
    val id: String,
    val displayName: String,
    val canonicalExtension: String,
    val acceptedExtensions: Set<String>,
    val mimeTypes: List<String>,
    val family: FileFamily,
    val engine: EngineKind,
    val compatibleTargets: List<String>,
    val supportedVideoCodecs: List<CodecOption> = emptyList(),
    val supportedAudioCodecs: List<CodecOption> = emptyList(),
    val isLossyByDefault: Boolean,
    val supportsLossless: Boolean,
    val supportsAlpha: Boolean,
    val supportsMetadata: Boolean,
    val supportsQualityControl: Boolean,
    val tagline: String,
    val limitations: List<String> = emptyList()
)

enum class ImageResizePreset(val label: String, val maxEdgePx: Int?) {
    ORIGINAL("ORIG", null),
    PX_2048("2048PX", 2048),
    PX_1080("1080PX", 1080),
    PX_720("720PX", 720)
}

enum class VideoResolutionPreset(val label: String, val targetHeight: Int?) {
    ORIGINAL("ORIG", null),
    HD_1080P("1080P", 1080),
    HD_720P("720P", 720),
    SD_480P("480P", 480)
}

enum class VideoFpsOption(val label: String, val fps: Int?) {
    ORIGINAL("ORIG", null),
    FPS_24("24", 24),
    FPS_30("30", 30),
    FPS_60("60", 60)
}

enum class AudioSampleRateOption(val label: String, val hz: Int?) {
    ORIGINAL("ORIG", null),
    HZ_44100("44.1K", 44100),
    HZ_48000("48K", 48000)
}

enum class AudioChannelsOption(val label: String, val channels: Int?) {
    ORIGINAL("ORIG", null),
    STEREO("STEREO", 2),
    MONO("MONO", 1)
}

data class ConversionOptions(
    val targetFormat: String,
    val qualityPercent: Int = 82,
    val resizeMaxEdgePx: Int? = null,
    val stripMetadata: Boolean = false,
    val audioBitrateKbps: Int = 192,
    val audioSampleRateHz: Int? = null,
    val audioChannels: Int? = null,
    val flacCompressionLevel: Int = 5,
    val videoCodecId: String? = null,
    val videoResolutionHeight: Int? = null,
    val videoFps: Int? = null,
    val videoBitrateKbps: Int? = null,
    val includeAudio: Boolean = true,
    val videoAudioCodecId: String? = null,
    val speedMode: SpeedMode = SpeedMode.BALANCED,
    val customOutputBaseName: String? = null,
    val destinationMode: SaveDestinationMode? = null,
    val customFolderUriString: String? = null,
    val customFolderLabel: String? = null
) {
    fun summarizeForHistory(): String {
        val fmt = FormatRegistry.normalizeFormatId(targetFormat)
        val spec = FormatRegistry.getFormatSpec(fmt) ?: return fmt
        return when (spec.family) {
            FileFamily.IMAGE -> buildList {
                if (spec.supportsQualityControl) add("Q$qualityPercent") else add("Lossless")
                if (resizeMaxEdgePx != null) add("${resizeMaxEdgePx}px")
                if (stripMetadata) add("NoEXIF")
            }.joinToString(" · ")
            FileFamily.AUDIO -> buildList {
                if (spec.isLossyByDefault) add("${audioBitrateKbps}kbps") else add("Lossless")
                audioSampleRateHz?.let { add("${it / 1000.0}kHz") }
                when (audioChannels) {
                    1 -> add("Mono")
                    2 -> add("Stereo")
                }
            }.joinToString(" · ")
            FileFamily.VIDEO -> buildList {
                val codec = videoCodecId ?: spec.supportedVideoCodecs.firstOrNull()?.id ?: "H264"
                add(codec)
                add(videoResolutionHeight?.let { "${it}p" } ?: "Orig")
                videoFps?.let { add("${it}fps") }
                if (!includeAudio) add("Muted")
            }.joinToString(" · ")
        }
    }
}

data class ConversionCompatibility(
    val sourceFormat: String,
    val targetFormat: String,
    val isSupported: Boolean,
    val engine: EngineKind?,
    val isLossy: Boolean,
    val warnings: List<String> = emptyList(),
    val unavailableReason: String? = null
)

/**
 * Single centralized registry governing every supported input format, output format,
 * codec pairing, option set, known limitations, and size estimation across SHIFY.
 */
object FormatRegistry {

    private val CODEC_AAC = CodecOption("AAC", "AAC", isLossy = true, note = "Standard MPEG-4 audio")
    private val CODEC_PCM = CodecOption("PCM", "PCM", isLossy = false, note = "Uncompressed linear PCM")
    private val CODEC_MP3 = CodecOption("MP3", "MP3", isLossy = true, note = "LAME MPEG Layer III")
    private val CODEC_FLAC = CodecOption("FLAC", "FLAC", isLossy = false, note = "Lossless compressed audio")
    private val CODEC_VORBIS = CodecOption("VORBIS", "VORBIS", isLossy = true, note = "Ogg Vorbis open audio")
    private val CODEC_OPUS = CodecOption("OPUS", "OPUS", isLossy = true, note = "Modern low-latency Opus")

    private val CODEC_H264 = CodecOption("H264", "H.264", isLossy = true, note = "Hardware MediaCodec / OpenH264")
    private val CODEC_HEVC = CodecOption("HEVC", "H.265", isLossy = true, note = "Hardware HEVC / Kvazaar")
    private val CODEC_MPEG4 = CodecOption("MPEG4", "MPEG-4", isLossy = true, note = "Fast software MPEG-4 Part 2")
    private val CODEC_VP9 = CodecOption("VP9", "VP9", isLossy = true, note = "Royalty-free libvpx-vp9")
    private val CODEC_VP8 = CodecOption("VP8", "VP8", isLossy = true, note = "Legacy fast WebM VP8")

    val IMAGE_SPECS: List<FormatSpec> = listOf(
        FormatSpec(
            id = "JPG",
            displayName = "JPEG",
            canonicalExtension = "jpg",
            acceptedExtensions = setOf("jpg", "jpeg"),
            mimeTypes = listOf("image/jpeg"),
            family = FileFamily.IMAGE,
            engine = EngineKind.IMAGE_BITMAP,
            compatibleTargets = listOf("PNG", "WEBP", "BMP"),
            isLossyByDefault = true,
            supportsLossless = false,
            supportsAlpha = false,
            supportsMetadata = true,
            supportsQualityControl = true,
            tagline = "Universal standard",
            limitations = listOf("No alpha channel; transparency flattens onto white")
        ),
        FormatSpec(
            id = "PNG",
            displayName = "PNG",
            canonicalExtension = "png",
            acceptedExtensions = setOf("png"),
            mimeTypes = listOf("image/png"),
            family = FileFamily.IMAGE,
            engine = EngineKind.IMAGE_BITMAP,
            compatibleTargets = listOf("JPG", "WEBP", "BMP"),
            isLossyByDefault = false,
            supportsLossless = true,
            supportsAlpha = true,
            supportsMetadata = true,
            supportsQualityControl = false,
            tagline = "Lossless · alpha",
            limitations = listOf("Lossless compression; larger files for photographs")
        ),
        FormatSpec(
            id = "WEBP",
            displayName = "WebP",
            canonicalExtension = "webp",
            acceptedExtensions = setOf("webp"),
            mimeTypes = listOf("image/webp"),
            family = FileFamily.IMAGE,
            engine = EngineKind.IMAGE_BITMAP,
            compatibleTargets = listOf("JPG", "PNG", "BMP"),
            isLossyByDefault = true,
            supportsLossless = true,
            supportsAlpha = true,
            supportsMetadata = true,
            supportsQualityControl = true,
            tagline = "Smaller · alpha",
            limitations = listOf("Quality 100 writes lossless WebP on Android 11+")
        ),
        FormatSpec(
            id = "BMP",
            displayName = "BMP",
            canonicalExtension = "bmp",
            acceptedExtensions = setOf("bmp", "dib"),
            mimeTypes = listOf("image/bmp", "image/x-ms-bmp"),
            family = FileFamily.IMAGE,
            engine = EngineKind.IMAGE_BITMAP,
            compatibleTargets = listOf("JPG", "PNG", "WEBP"),
            isLossyByDefault = false,
            supportsLossless = true,
            supportsAlpha = false,
            supportsMetadata = false,
            supportsQualityControl = false,
            tagline = "Uncompressed raster",
            limitations = listOf("Uncompressed 24-bit bitmap; strips alpha & EXIF")
        )
    )

    val AUDIO_SPECS: List<FormatSpec> = listOf(
        FormatSpec(
            id = "MP3",
            displayName = "MP3",
            canonicalExtension = "mp3",
            acceptedExtensions = setOf("mp3"),
            mimeTypes = listOf("audio/mpeg"),
            family = FileFamily.AUDIO,
            engine = EngineKind.FFMPEG_AUDIO,
            compatibleTargets = listOf("WAV", "FLAC", "AAC", "OGG"),
            supportedAudioCodecs = listOf(CODEC_MP3),
            isLossyByDefault = true,
            supportsLossless = false,
            supportsAlpha = false,
            supportsMetadata = true,
            supportsQualityControl = true,
            tagline = "Universal audio",
            limitations = listOf("Supports mono/stereo; max 48 kHz standard MPEG-1")
        ),
        FormatSpec(
            id = "WAV",
            displayName = "WAV",
            canonicalExtension = "wav",
            acceptedExtensions = setOf("wav", "wave"),
            mimeTypes = listOf("audio/wav", "audio/x-wav"),
            family = FileFamily.AUDIO,
            engine = EngineKind.FFMPEG_AUDIO,
            compatibleTargets = listOf("MP3", "FLAC", "AAC", "OGG"),
            supportedAudioCodecs = listOf(CODEC_PCM),
            isLossyByDefault = false,
            supportsLossless = true,
            supportsAlpha = false,
            supportsMetadata = true,
            supportsQualityControl = false,
            tagline = "Uncompressed PCM",
            limitations = listOf("Large uncompressed 16-bit PCM files")
        ),
        FormatSpec(
            id = "AAC",
            displayName = "AAC",
            canonicalExtension = "aac",
            acceptedExtensions = setOf("aac", "m4a"),
            mimeTypes = listOf("audio/aac", "audio/mp4"),
            family = FileFamily.AUDIO,
            engine = EngineKind.FFMPEG_AUDIO,
            compatibleTargets = listOf("MP3", "WAV", "FLAC", "OGG"),
            supportedAudioCodecs = listOf(CODEC_AAC),
            isLossyByDefault = true,
            supportsLossless = false,
            supportsAlpha = false,
            supportsMetadata = true,
            supportsQualityControl = true,
            tagline = "High efficiency",
            limitations = listOf("Encoded as ADTS AAC stream")
        ),
        FormatSpec(
            id = "FLAC",
            displayName = "FLAC",
            canonicalExtension = "flac",
            acceptedExtensions = setOf("flac"),
            mimeTypes = listOf("audio/flac"),
            family = FileFamily.AUDIO,
            engine = EngineKind.FFMPEG_AUDIO,
            compatibleTargets = listOf("MP3", "WAV", "AAC", "OGG"),
            supportedAudioCodecs = listOf(CODEC_FLAC),
            isLossyByDefault = false,
            supportsLossless = true,
            supportsAlpha = false,
            supportsMetadata = true,
            supportsQualityControl = true,
            tagline = "Bit-perfect lossless",
            limitations = listOf("Lossless archive; ignores bitrate")
        ),
        FormatSpec(
            id = "OGG",
            displayName = "OGG",
            canonicalExtension = "ogg",
            acceptedExtensions = setOf("ogg", "oga"),
            mimeTypes = listOf("audio/ogg"),
            family = FileFamily.AUDIO,
            engine = EngineKind.FFMPEG_AUDIO,
            compatibleTargets = listOf("MP3", "WAV", "FLAC", "AAC"),
            supportedAudioCodecs = listOf(CODEC_VORBIS, CODEC_OPUS),
            isLossyByDefault = true,
            supportsLossless = false,
            supportsAlpha = false,
            supportsMetadata = true,
            supportsQualityControl = true,
            tagline = "Open Ogg Vorbis",
            limitations = listOf("Uses open-source Vorbis encoder")
        )
    )

    val VIDEO_SPECS: List<FormatSpec> = listOf(
        FormatSpec(
            id = "MP4",
            displayName = "MP4",
            canonicalExtension = "mp4",
            acceptedExtensions = setOf("mp4", "m4v"),
            mimeTypes = listOf("video/mp4"),
            family = FileFamily.VIDEO,
            engine = EngineKind.FFMPEG_VIDEO,
            compatibleTargets = listOf("MOV", "MKV", "WEBM"),
            supportedVideoCodecs = listOf(CODEC_H264, CODEC_HEVC, CODEC_MPEG4),
            supportedAudioCodecs = listOf(CODEC_AAC),
            isLossyByDefault = true,
            supportsLossless = false,
            supportsAlpha = false,
            supportsMetadata = true,
            supportsQualityControl = true,
            tagline = "Universal playback",
            limitations = listOf("MP4 container restricts audio to AAC; faststart enabled")
        ),
        FormatSpec(
            id = "MOV",
            displayName = "MOV",
            canonicalExtension = "mov",
            acceptedExtensions = setOf("mov"),
            mimeTypes = listOf("video/quicktime"),
            family = FileFamily.VIDEO,
            engine = EngineKind.FFMPEG_VIDEO,
            compatibleTargets = listOf("MP4", "MKV", "WEBM"),
            supportedVideoCodecs = listOf(CODEC_H264, CODEC_HEVC, CODEC_MPEG4),
            supportedAudioCodecs = listOf(CODEC_AAC, CODEC_PCM),
            isLossyByDefault = true,
            supportsLossless = false,
            supportsAlpha = false,
            supportsMetadata = true,
            supportsQualityControl = true,
            tagline = "QuickTime stream",
            limitations = listOf("Hardware H.264/HEVC or MPEG-4 with AAC/PCM audio")
        ),
        FormatSpec(
            id = "MKV",
            displayName = "MKV",
            canonicalExtension = "mkv",
            acceptedExtensions = setOf("mkv"),
            mimeTypes = listOf("video/x-matroska"),
            family = FileFamily.VIDEO,
            engine = EngineKind.FFMPEG_VIDEO,
            compatibleTargets = listOf("MP4", "MOV", "WEBM"),
            supportedVideoCodecs = listOf(CODEC_H264, CODEC_HEVC, CODEC_VP9, CODEC_MPEG4),
            supportedAudioCodecs = listOf(CODEC_AAC, CODEC_OPUS, CODEC_VORBIS, CODEC_FLAC, CODEC_MP3),
            isLossyByDefault = true,
            supportsLossless = false,
            supportsAlpha = false,
            supportsMetadata = true,
            supportsQualityControl = true,
            tagline = "Flexible container",
            limitations = listOf("Flexible Matroska muxer; broad codec pairing")
        ),
        FormatSpec(
            id = "WEBM",
            displayName = "WebM",
            canonicalExtension = "webm",
            acceptedExtensions = setOf("webm"),
            mimeTypes = listOf("video/webm"),
            family = FileFamily.VIDEO,
            engine = EngineKind.FFMPEG_VIDEO,
            compatibleTargets = listOf("MP4", "MOV", "MKV"),
            supportedVideoCodecs = listOf(CODEC_VP9, CODEC_VP8),
            supportedAudioCodecs = listOf(CODEC_OPUS, CODEC_VORBIS),
            isLossyByDefault = true,
            supportsLossless = false,
            supportsAlpha = false,
            supportsMetadata = true,
            supportsQualityControl = true,
            tagline = "Open web video",
            limitations = listOf("WebM requires VP8/VP9 video + Opus/Vorbis audio")
        )
    )

    val ALL_SPECS: List<FormatSpec> = IMAGE_SPECS + AUDIO_SPECS + VIDEO_SPECS
    private val SPEC_BY_ID: Map<String, FormatSpec> = ALL_SPECS.associateBy { it.id }
    private val EXT_TO_ID: Map<String, String> = buildMap {
        ALL_SPECS.forEach { spec ->
            spec.acceptedExtensions.forEach { ext -> put(ext.lowercase(), spec.id) }
        }
    }

    fun normalizeFormatId(raw: String): String {
        val clean = raw.trim().uppercase().removePrefix(".")
        return EXT_TO_ID[clean.lowercase()] ?: clean
    }

    fun isSupportedInputFormat(rawFormatOrExt: String): Boolean {
        val norm = normalizeFormatId(rawFormatOrExt)
        return SPEC_BY_ID.containsKey(norm)
    }

    fun getFormatSpec(rawFormatOrExt: String): FormatSpec? {
        return SPEC_BY_ID[normalizeFormatId(rawFormatOrExt)]
    }

    fun getFamily(rawFormatOrExt: String): FileFamily? {
        return getFormatSpec(rawFormatOrExt)?.family
    }

    fun getMimeType(rawFormatOrExt: String): String {
        return getFormatSpec(rawFormatOrExt)?.mimeTypes?.firstOrNull() ?: "application/octet-stream"
    }

    fun getCanonicalExtension(rawFormatOrExt: String): String {
        return getFormatSpec(rawFormatOrExt)?.canonicalExtension ?: rawFormatOrExt.lowercase().removePrefix(".")
    }

    fun getCompatibleTargets(sourceFormat: String): List<String> {
        return getFormatSpec(sourceFormat)?.compatibleTargets ?: emptyList()
    }

    /**
     * Computes genuinely compatible target formats across a batch of one or more files.
     * For single files or mixed-same-family batches, returns all valid target formats for the family.
     */
    fun getCompatibleTargetsForBatch(files: List<FileItem>): List<String> {
        if (files.isEmpty()) return emptyList()
        if (files.size == 1) return getCompatibleTargets(files.first().extension)

        val families = files.map { it.family }.toSet()
        if (families.size != 1) {
            return emptyList()
        }
        val family = families.first()
        val allInFamily = ALL_SPECS.filter { it.family == family }.map { it.id }
        val distinctSources = files.map { normalizeFormatId(it.extension) }.toSet()
        // If all items share the exact same format, exclude that format; otherwise offer any target in family
        // where at least one file differs (items already in target are handled honestly or skipped/re-encoded).
        return if (distinctSources.size == 1) {
            getCompatibleTargets(distinctSources.first())
        } else {
            allInFamily
        }
    }

    fun getVideoCodecsForContainer(containerFormat: String): List<CodecOption> {
        return getFormatSpec(containerFormat)?.supportedVideoCodecs ?: emptyList()
    }

    fun getAudioCodecsForVideoContainer(containerFormat: String): List<CodecOption> {
        return getFormatSpec(containerFormat)?.supportedAudioCodecs ?: emptyList()
    }

    fun checkCompatibility(
        sourceFormat: String,
        targetFormat: String,
        videoCodecId: String? = null,
        videoAudioCodecId: String? = null
    ): ConversionCompatibility {
        val srcId = normalizeFormatId(sourceFormat)
        val dstId = normalizeFormatId(targetFormat)
        val srcSpec = SPEC_BY_ID[srcId]
            ?: return ConversionCompatibility(
                sourceFormat = srcId,
                targetFormat = dstId,
                isSupported = false,
                engine = null,
                isLossy = true,
                unavailableReason = "Unsupported source format: $sourceFormat"
            )
        val dstSpec = SPEC_BY_ID[dstId]
            ?: return ConversionCompatibility(
                sourceFormat = srcId,
                targetFormat = dstId,
                isSupported = false,
                engine = null,
                isLossy = true,
                unavailableReason = "Unsupported target format: $targetFormat"
            )

        if (srcSpec.family != dstSpec.family) {
            return ConversionCompatibility(
                sourceFormat = srcId,
                targetFormat = dstId,
                isSupported = false,
                engine = null,
                isLossy = true,
                unavailableReason = "Cannot convert ${srcSpec.family.label} ($srcId) to ${dstSpec.family.label} ($dstId)"
            )
        }

        if (srcId == dstId && srcSpec.family != FileFamily.VIDEO) {
            // Re-encoding same image/audio format with resize/bitrate change can work, but Setup excludes identical default target unless batch
        }

        val warnings = mutableListOf<String>()
        if (srcSpec.family == FileFamily.IMAGE) {
            if (srcSpec.supportsAlpha && !dstSpec.supportsAlpha) {
                warnings += "$dstId does not support transparency; alpha flattens to white"
            }
            if (srcSpec.supportsMetadata && !dstSpec.supportsMetadata) {
                warnings += "$dstId does not preserve EXIF metadata"
            }
        }

        if (srcSpec.family == FileFamily.VIDEO) {
            if (videoCodecId != null && dstSpec.supportedVideoCodecs.none { it.id.equals(videoCodecId, ignoreCase = true) }) {
                return ConversionCompatibility(
                    sourceFormat = srcId,
                    targetFormat = dstId,
                    isSupported = false,
                    engine = dstSpec.engine,
                    isLossy = dstSpec.isLossyByDefault,
                    unavailableReason = "Codec $videoCodecId is incompatible with $dstId container"
                )
            }
            if (videoAudioCodecId != null && dstSpec.supportedAudioCodecs.none { it.id.equals(videoAudioCodecId, ignoreCase = true) }) {
                return ConversionCompatibility(
                    sourceFormat = srcId,
                    targetFormat = dstId,
                    isSupported = false,
                    engine = dstSpec.engine,
                    isLossy = dstSpec.isLossyByDefault,
                    unavailableReason = "Audio codec $videoAudioCodecId is incompatible with $dstId container"
                )
            }
        }

        return ConversionCompatibility(
            sourceFormat = srcId,
            targetFormat = dstId,
            isSupported = true,
            engine = dstSpec.engine,
            isLossy = dstSpec.isLossyByDefault,
            warnings = warnings
        )
    }

    /**
     * Estimates honest output size based on real input file metadata and active conversion options.
     */
    fun estimateOutputBytes(file: FileItem, options: ConversionOptions): Long {
        val dstId = normalizeFormatId(options.targetFormat)
        val dstSpec = getFormatSpec(dstId) ?: return file.sizeBytes
        val origBytes = file.sizeBytes.coerceAtLeast(1024L)

        return when (file.family) {
            FileFamily.IMAGE -> {
                val width = file.widthPx ?: 1600
                val height = file.heightPx ?: 1200
                val scaleFactor = if (options.resizeMaxEdgePx != null && maxOf(width, height) > options.resizeMaxEdgePx) {
                    val ratio = options.resizeMaxEdgePx.toDouble() / maxOf(width, height).toDouble()
                    (ratio * ratio).coerceIn(0.05, 1.0)
                } else {
                    1.0
                }
                val pixelCount = (width.toLong() * height.toLong() * scaleFactor).coerceAtLeast(10_000.0)
                val q = options.qualityPercent.coerceIn(10, 100) / 100.0
                when (dstId) {
                    "BMP" -> (pixelCount * 3.0 + 54.0).roundToLong().coerceAtLeast(1024L)
                    "PNG" -> {
                        val base = if (file.extension.equals("png", ignoreCase = true)) {
                            origBytes * scaleFactor
                        } else {
                            // Uncompressed BMP -> PNG shrinks; JPEG -> PNG expands
                            if (file.extension.equals("bmp", ignoreCase = true)) origBytes * 0.45 * scaleFactor
                            else (origBytes * 2.4 * scaleFactor).coerceAtLeast(pixelCount * 0.85)
                        }
                        base.roundToLong().coerceAtLeast(1024L)
                    }
                    "WEBP" -> {
                        val bpp = 0.14 + (q * 0.38)
                        val est = (pixelCount * bpp).coerceAtMost(origBytes * scaleFactor * if (q >= 0.99) 0.95 else 0.72)
                        est.roundToLong().coerceAtLeast(1024L)
                    }
                    else -> { // JPG
                        val bpp = 0.18 + (q * 0.46)
                        val est = (pixelCount * bpp).coerceAtMost(origBytes * scaleFactor * if (file.extension.equals("png", ignoreCase = true)) 0.60 else 0.95)
                        est.roundToLong().coerceAtLeast(1024L)
                    }
                }
            }
            FileFamily.AUDIO -> {
                val durationSec = ((file.durationMs ?: 180_000L) / 1000.0).coerceAtLeast(1.0)
                val channels = options.audioChannels ?: file.audioChannels ?: 2
                val sr = options.audioSampleRateHz ?: file.audioSampleRateHz ?: 44100
                when (dstId) {
                    "WAV" -> (durationSec * sr * channels * 2.0 + 44.0).roundToLong().coerceAtLeast(4096L)
                    "FLAC" -> {
                        val rawPcm = durationSec * sr * channels * 2.0
                        (rawPcm * 0.56).roundToLong().coerceAtLeast(4096L)
                    }
                    else -> { // MP3, AAC, OGG
                        val bps = options.audioBitrateKbps * 1000.0
                        ((bps / 8.0) * durationSec).roundToLong().coerceAtLeast(2048L)
                    }
                }
            }
            FileFamily.VIDEO -> {
                val durationSec = ((file.durationMs ?: 45_000L) / 1000.0).coerceAtLeast(1.0)
                val targetHeight = options.videoResolutionHeight ?: file.heightPx ?: 1080
                val defaultVideoKbps = options.videoBitrateKbps ?: when {
                    targetHeight >= 2160 -> 14_000
                    targetHeight >= 1080 -> 5_000
                    targetHeight >= 720 -> 2_800
                    else -> 1_400
                }
                val codecMultiplier = when (options.videoCodecId?.uppercase()) {
                    "HEVC", "VP9" -> 0.72
                    "MPEG4" -> 1.25
                    else -> 1.0
                }
                val audioKbps = if (!options.includeAudio) 0.0
                else if (options.videoAudioCodecId.equals("PCM", ignoreCase = true)) 1411.0
                else 128.0
                val totalKbps = (defaultVideoKbps * codecMultiplier) + audioKbps
                ((totalKbps * 1000.0 / 8.0) * durationSec).roundToLong().coerceAtLeast(8192L)
            }
        }
    }
}
