package com.shify.app.model

data class FileSpecRow(
    val label: String,
    val value: String
)

data class FileItem(
    val id: String,
    val name: String,
    val extension: String,
    val sizeBytes: Long,
    val family: FileFamily,
    val specs: List<FileSpecRow>,
    val contentUriString: String? = null,
    val mimeType: String = "application/octet-stream",
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val durationMs: Long? = null,
    val audioSampleRateHz: Int? = null,
    val audioChannels: Int? = null,
    val bitrateBps: Long? = null,
    val videoFps: Float? = null,
    val detectedCodec: String? = null,
    val isSupportedInput: Boolean = true,
    val unsupportedReason: String? = null
) {
    val fullName: String get() = if (extension.isNotBlank()) "$name.$extension" else name
    val sizeFormatted: String get() = formatByteSize(sizeBytes)

    companion object {
        fun formatByteSize(bytes: Long): String {
            if (bytes < 0L) return "0 KB"
            val gb = bytes / (1024.0 * 1024.0 * 1024.0)
            if (gb >= 1.0) return "%.2f GB".format(gb)
            val mb = bytes / (1024.0 * 1024.0)
            if (mb >= 1.0) return "%.1f MB".format(mb)
            val kb = bytes / 1024.0
            if (kb >= 1.0) return "%.1f KB".format(kb)
            return "$bytes B"
        }
    }
}

data class ConversionJobRecord(
    val id: String,
    val filename: String,
    val pair: String, // e.g. "JPG→WEBP"
    val sizes: String, // e.g. "3.8→1.1 MB"
    val time: String, // e.g. "14:02"
    val family: FileFamily,
    val isFailed: Boolean = false,
    val failReason: String? = null,
    val isToday: Boolean = true,
    val outputUriString: String? = null,
    val sourceUriString: String? = null,
    val originalSizeBytes: Long = 0L,
    val outputSizeBytes: Long = 0L,
    val timestampMillis: Long = 0L,
    val settingsSummary: String = "",
    val targetFormat: String = "",
    val status: String = "SUCCESS",
    val outputFileName: String? = null
)
