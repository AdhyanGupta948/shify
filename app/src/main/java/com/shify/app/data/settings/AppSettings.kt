package com.shify.app.data.settings

enum class SpeedMode(val label: String, val ffmpegThreads: Int) {
    BATT("BATT", 2),
    BALANCED("BALANCED", 4),
    MAX("MAX", 0);

    companion object {
        fun fromLabel(value: String?): SpeedMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: BALANCED
    }
}

enum class AnimationPreference(val label: String) {
    SYSTEM("SYSTEM"),
    REDUCED("REDUCED");

    companion object {
        fun fromName(value: String?): AnimationPreference =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SYSTEM
    }
}

enum class SaveDestinationMode(val label: String, val defaultDisplayPath: String) {
    SHIFY_CONVERSATIONS("SHIFY Conversations", "DCIM/SHIFY Conversations"),
    CUSTOM_FOLDER("Custom Folder", "Custom folder");

    companion object {
        fun fromName(value: String?): SaveDestinationMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SHIFY_CONVERSATIONS
    }
}

object OutputNaming {
    const val PREFIX = "shify_converted_"
    const val TEMPLATE_LABEL = "shify_converted_{name}"

    /**
     * Generates the canonical converted base filename: `shify_converted_<original_base>`.
     * Preserves original name excluding extension without duplicating the prefix if re-converted.
     */
    fun buildBaseName(originalBaseName: String): String {
        val raw = originalBaseName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        val stripped = raw
            .removePrefix(PREFIX)
            .trim()
            .let { if (it.isBlank() || it.all { ch -> ch == '.' }) "file" else it }
        return "$PREFIX$stripped"
    }

    fun buildDisplayName(originalBaseName: String, targetExtension: String): String {
        val base = buildBaseName(originalBaseName)
        val ext = targetExtension.trim().removePrefix(".").lowercase().ifBlank { "bin" }
        return "$base.$ext"
    }
}

data class AppSettings(
    val isBoneTheme: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val overwriteOriginals: Boolean = false,
    val speedMode: SpeedMode = SpeedMode.BALANCED,
    val destinationMode: SaveDestinationMode = SaveDestinationMode.SHIFY_CONVERSATIONS,
    val customFolderUriString: String? = null,
    val customFolderLabel: String = "Select folder",
    val defaultQuality: Int = 82,
    val stripMetadata: Boolean = false,
    val animationPreference: AnimationPreference = AnimationPreference.SYSTEM,
    val hasSeenSplash: Boolean = false
) {
    val activeDestinationLabel: String
        get() = when (destinationMode) {
            SaveDestinationMode.SHIFY_CONVERSATIONS -> SaveDestinationMode.SHIFY_CONVERSATIONS.defaultDisplayPath
            SaveDestinationMode.CUSTOM_FOLDER -> customFolderLabel.ifBlank { "Custom folder" }
        }
}
