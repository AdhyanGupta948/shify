package com.shify.app.data.format

import com.shify.app.model.FileFamily
import java.io.InputStream

data class DetectedFormat(
    val format: String, // Normalized ID e.g. JPG, PNG, WEBP, BMP, MP3, WAV, FLAC, AAC, OGG, MP4, MOV, MKV, WEBM
    val mimeType: String,
    val family: FileFamily,
    val isConfident: Boolean,
    val isSupported: Boolean = true
)

object FormatDetector {

    /**
     * Inspects magic bytes from an input stream to identify the genuine file format.
     * Does not trust file extensions alone.
     */
    fun detectFromStream(inputStream: InputStream, fallbackExtension: String? = null): DetectedFormat {
        val header = ByteArray(128)
        var totalRead = 0
        try {
            while (totalRead < header.size) {
                val read = inputStream.read(header, totalRead, header.size - totalRead)
                if (read == -1) break
                totalRead += read
            }
        } catch (_: Exception) {
            if (totalRead == 0) totalRead = -1
        }
        return detectFromHeaderBytes(header, totalRead, fallbackExtension)
    }

    internal fun detectFromHeaderBytes(
        header: ByteArray,
        bytesRead: Int,
        fallbackExtension: String? = null
    ): DetectedFormat {
        if (bytesRead >= 2) {
            // BMP: "BM" (42 4D)
            if (header[0] == 'B'.code.toByte() && header[1] == 'M'.code.toByte() && bytesRead >= 14) {
                return DetectedFormat("BMP", "image/bmp", FileFamily.IMAGE, isConfident = true)
            }
        }

        if (bytesRead >= 3) {
            // JPEG: FF D8 FF
            if (header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
                return DetectedFormat("JPG", "image/jpeg", FileFamily.IMAGE, isConfident = true)
            }

            // PNG: 89 50 4E 47 0D 0A 1A 0A
            if (bytesRead >= 8 &&
                header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
                header[2] == 0x4E.toByte() && header[3] == 0x47.toByte() &&
                header[4] == 0x0D.toByte() && header[5] == 0x0A.toByte() &&
                header[6] == 0x1A.toByte() && header[7] == 0x0A.toByte()
            ) {
                return DetectedFormat("PNG", "image/png", FileFamily.IMAGE, isConfident = true)
            }

            // GIF (Explicitly detected as unsupported output/animated container or handled honestly)
            if (bytesRead >= 6) {
                val sig = String(header, 0, 6, Charsets.US_ASCII)
                if (sig == "GIF87a" || sig == "GIF89a") {
                    return DetectedFormat("GIF", "image/gif", FileFamily.IMAGE, isConfident = true, isSupported = false)
                }
            }

            // RIFF containers: WEBP vs WAV
            if (bytesRead >= 12 &&
                header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte()
            ) {
                val formType = String(header, 8, 4, Charsets.US_ASCII)
                if (formType == "WEBP") {
                    return DetectedFormat("WEBP", "image/webp", FileFamily.IMAGE, isConfident = true)
                }
                if (formType == "WAVE") {
                    return DetectedFormat("WAV", "audio/wav", FileFamily.AUDIO, isConfident = true)
                }
            }

            // FLAC: "fLaC"
            if (bytesRead >= 4 &&
                header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() &&
                header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte()
            ) {
                return DetectedFormat("FLAC", "audio/flac", FileFamily.AUDIO, isConfident = true)
            }

            // OGG: "OggS"
            if (bytesRead >= 4 &&
                header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()
            ) {
                return DetectedFormat("OGG", "audio/ogg", FileFamily.AUDIO, isConfident = true)
            }

            // MP3 ("ID3" tag or MPEG sync frame) vs ADTS AAC (FF F0..FF F9 with layer bits == 00)
            if (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) {
                return DetectedFormat("MP3", "audio/mpeg", FileFamily.AUDIO, isConfident = true)
            }
            if (header[0] == 0xFF.toByte()) {
                val b1 = header[1].toInt() and 0xFF
                if ((b1 and 0xF6) == 0xF0) {
                    return DetectedFormat("AAC", "audio/aac", FileFamily.AUDIO, isConfident = true)
                }
                if ((b1 and 0xE0) == 0xE0 && (b1 and 0x06) == 0x02) {
                    return DetectedFormat("MP3", "audio/mpeg", FileFamily.AUDIO, isConfident = true)
                }
            }

            // EBML (Matroska MKV vs WebM): 1A 45 DF A3
            if (bytesRead >= 4 &&
                header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() &&
                header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte()
            ) {
                val asciiWindow = String(header, 0, bytesRead, Charsets.ISO_8859_1).lowercase()
                return when {
                    asciiWindow.contains("matroska") ->
                        DetectedFormat("MKV", "video/x-matroska", FileFamily.VIDEO, isConfident = true)
                    asciiWindow.contains("webm") ->
                        DetectedFormat("WEBM", "video/webm", FileFamily.VIDEO, isConfident = true)
                    fallbackExtension.equals("mkv", ignoreCase = true) ->
                        DetectedFormat("MKV", "video/x-matroska", FileFamily.VIDEO, isConfident = true)
                    else ->
                        DetectedFormat("WEBM", "video/webm", FileFamily.VIDEO, isConfident = true)
                }
            }

            // ISO Base Media File Format (MP4, MOV, M4A, HEIC)
            if (bytesRead >= 12) {
                val boxType = String(header, 4, 4, Charsets.US_ASCII)
                if (boxType == "ftyp" || boxType == "moov" || boxType == "wide" || boxType == "mdat") {
                    val subBrand = String(header, 8, 4, Charsets.US_ASCII)
                    return when {
                        subBrand.startsWith("qt") ->
                            DetectedFormat("MOV", "video/quicktime", FileFamily.VIDEO, isConfident = true)
                        subBrand.startsWith("M4A") ->
                            DetectedFormat("AAC", "audio/mp4", FileFamily.AUDIO, isConfident = true)
                        subBrand.startsWith("heic") || subBrand.startsWith("heix") ||
                            subBrand.startsWith("mif1") || subBrand.startsWith("msf1") ->
                            DetectedFormat("HEIC", "image/heic", FileFamily.IMAGE, isConfident = true, isSupported = false)
                        else ->
                            DetectedFormat("MP4", "video/mp4", FileFamily.VIDEO, isConfident = true)
                    }
                }
            }
        }

        return detectFromExtension(fallbackExtension ?: "")
    }

    fun detectFromExtension(extension: String): DetectedFormat {
        val clean = extension.trim().uppercase().removePrefix(".")
        val spec = FormatRegistry.getFormatSpec(clean)
        if (spec != null) {
            return DetectedFormat(
                format = spec.id,
                mimeType = spec.mimeTypes.first(),
                family = spec.family,
                isConfident = false,
                isSupported = true
            )
        }
        return DetectedFormat(
            format = clean.ifBlank { "UNKNOWN" },
            mimeType = "application/octet-stream",
            family = FileFamily.IMAGE,
            isConfident = false,
            isSupported = false
        )
    }
}
