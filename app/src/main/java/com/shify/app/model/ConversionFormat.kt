package com.shify.app.model

import androidx.compose.ui.graphics.Color
import com.shify.app.data.format.FormatRegistry
import com.shify.app.ui.theme.ColorFormatAudio
import com.shify.app.ui.theme.ColorFormatImage
import com.shify.app.ui.theme.ColorFormatVideo

enum class FileFamily(val label: String) {
    IMAGE("Image"),
    AUDIO("Audio"),
    VIDEO("Video")
}

data class FormatTileSpec(
    val format: String,
    val family: FileFamily,
    val targets: List<String>
) {
    val targetsDisplay: String get() = "→ " + targets.joinToString(" ")
}

/**
 * Compatibility facade backed by the single central FormatRegistry.
 */
object SupportedFormatsData {
    val IMAGE_FORMATS: List<FormatTileSpec>
        get() = FormatRegistry.IMAGE_SPECS.map {
            FormatTileSpec(it.id, it.family, it.compatibleTargets)
        }

    val AUDIO_FORMATS: List<FormatTileSpec>
        get() = FormatRegistry.AUDIO_SPECS.map {
            FormatTileSpec(it.id, it.family, it.compatibleTargets)
        }

    val VIDEO_FORMATS: List<FormatTileSpec>
        get() = FormatRegistry.VIDEO_SPECS.map {
            FormatTileSpec(it.id, it.family, it.compatibleTargets)
        }

    val ALL_TILES: List<FormatTileSpec>
        get() = IMAGE_FORMATS + AUDIO_FORMATS + VIDEO_FORMATS

    val TOTAL_FORMAT_COUNT: Int
        get() = FormatRegistry.ALL_SPECS.size

    fun getFamily(format: String): FileFamily {
        return FormatRegistry.getFamily(format) ?: FileFamily.IMAGE
    }

    fun getFamilyColor(family: FileFamily): Color {
        return when (family) {
            FileFamily.IMAGE -> ColorFormatImage
            FileFamily.AUDIO -> ColorFormatAudio
            FileFamily.VIDEO -> ColorFormatVideo
        }
    }

    fun getCompatibleTargets(sourceFormat: String): List<String> {
        return FormatRegistry.getCompatibleTargets(sourceFormat)
    }
}
