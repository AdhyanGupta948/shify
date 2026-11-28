package com.shify.app

import com.shify.app.data.format.ConversionOptions
import com.shify.app.data.format.FormatDetector
import com.shify.app.data.format.FormatRegistry
import com.shify.app.data.settings.OutputNaming
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.storage.FolderPermissionStatus
import com.shify.app.data.storage.OutputManager
import com.shify.app.engine.ConversionOptionsCodec
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import com.shify.app.model.MockDataProvider
import com.shify.app.model.SupportedFormatsData
import com.shify.app.ui.theme.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class ShifyLogicTest {

    @Test
    fun testMotionTokens_DurationsAndExits() {
        assertEquals(120, Motion.Duration.micro)
        assertEquals(200, Motion.Duration.short)
        assertEquals(320, Motion.Duration.medium)
        assertEquals(500, Motion.Duration.long)

        assertTrue(Motion.Duration.microExit < Motion.Duration.micro)
        assertTrue(Motion.Duration.shortExit < Motion.Duration.short)
        assertTrue(Motion.Duration.mediumExit < Motion.Duration.medium)
        assertTrue(Motion.Duration.longExit < Motion.Duration.long)

        assertEquals(90, Motion.Duration.microExit)
        assertEquals(150, Motion.Duration.shortExit)
        assertEquals(240, Motion.Duration.mediumExit)
        assertEquals(375, Motion.Duration.longExit)
    }

    @Test
    fun testMotionTokens_SpringConstants() {
        assertEquals(0.75f, Motion.SpringSpec.DampingSnappy)
        assertEquals(500f, Motion.SpringSpec.StiffnessSnappy)
        assertEquals(0.55f, Motion.SpringSpec.DampingBouncy)
        assertEquals(300f, Motion.SpringSpec.StiffnessBouncy)
        assertEquals(1.0f, Motion.SpringSpec.DampingGentle)
        assertEquals(200f, Motion.SpringSpec.StiffnessGentle)
    }

    @Test
    fun testFormatDetector_AllSupportedMagicBytes() {
        // JPG
        val jpg = FormatDetector.detectFromStream(
            ByteArrayInputStream(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()))
        )
        assertEquals("JPG", jpg.format)
        assertEquals(FileFamily.IMAGE, jpg.family)
        assertTrue(jpg.isConfident)

        // PNG
        val png = FormatDetector.detectFromStream(
            ByteArrayInputStream(
                byteArrayOf(
                    0x89.toByte(), 0x50, 0x4E, 0x47,
                    0x0D, 0x0A, 0x1A, 0x0A
                )
            )
        )
        assertEquals("PNG", png.format)
        assertTrue(png.isConfident)

        // BMP
        val bmp = ByteArray(18).apply {
            this[0] = 'B'.code.toByte()
            this[1] = 'M'.code.toByte()
        }
        val detectedBmp = FormatDetector.detectFromStream(ByteArrayInputStream(bmp))
        assertEquals("BMP", detectedBmp.format)
        assertEquals("image/bmp", detectedBmp.mimeType)
        assertEquals(FileFamily.IMAGE, detectedBmp.family)
        assertTrue(detectedBmp.isConfident)

        // WEBP
        val webp = ByteArray(16).apply {
            this[0] = 'R'.code.toByte(); this[1] = 'I'.code.toByte()
            this[2] = 'F'.code.toByte(); this[3] = 'F'.code.toByte()
            this[8] = 'W'.code.toByte(); this[9] = 'E'.code.toByte()
            this[10] = 'B'.code.toByte(); this[11] = 'P'.code.toByte()
        }
        assertEquals("WEBP", FormatDetector.detectFromStream(ByteArrayInputStream(webp)).format)

        // WAV & FLAC & OGG
        val wav = ByteArray(16).apply {
            this[0] = 'R'.code.toByte(); this[1] = 'I'.code.toByte()
            this[2] = 'F'.code.toByte(); this[3] = 'F'.code.toByte()
            this[8] = 'W'.code.toByte(); this[9] = 'A'.code.toByte()
            this[10] = 'V'.code.toByte(); this[11] = 'E'.code.toByte()
        }
        assertEquals("WAV", FormatDetector.detectFromStream(ByteArrayInputStream(wav)).format)
        assertEquals("FLAC", FormatDetector.detectFromStream(ByteArrayInputStream("fLaC\u0000\u0000".toByteArray())).format)
        assertEquals("OGG", FormatDetector.detectFromStream(ByteArrayInputStream("OggS\u0000\u0002".toByteArray())).format)

        // MKV vs WEBM via EBML DocType
        val mkvHeader = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + "matroska".toByteArray()
        assertEquals("MKV", FormatDetector.detectFromStream(ByteArrayInputStream(mkvHeader)).format)

        val webmHeader = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + "webm".toByteArray()
        assertEquals("WEBM", FormatDetector.detectFromStream(ByteArrayInputStream(webmHeader)).format)
    }

    @Test
    fun testFormatRegistry_EnforcesHonestCompatibilityMatrix() {
        assertEquals(13, FormatRegistry.ALL_SPECS.size)

        val jpgTargets = SupportedFormatsData.getCompatibleTargets("JPG")
        assertEquals(listOf("PNG", "WEBP", "BMP"), jpgTargets)
        assertFalse(jpgTargets.contains("MP3"))
        assertFalse(jpgTargets.contains("MP4"))

        val wavTargets = SupportedFormatsData.getCompatibleTargets("WAV")
        assertEquals(listOf("MP3", "FLAC", "AAC", "OGG"), wavTargets)
        assertFalse(wavTargets.contains("PNG"))

        val movTargets = SupportedFormatsData.getCompatibleTargets("MOV")
        assertEquals(listOf("MP4", "MKV", "WEBM"), movTargets)
        assertFalse(movTargets.contains("MP3"))

        // Strict container-codec checks
        assertFalse(FormatRegistry.checkCompatibility("MP4", "WEBM", videoCodecId = "H264").isSupported)
        assertTrue(FormatRegistry.checkCompatibility("MP4", "WEBM", videoCodecId = "VP9", videoAudioCodecId = "OPUS").isSupported)
        assertFalse(FormatRegistry.checkCompatibility("MOV", "MP4", videoAudioCodecId = "FLAC").isSupported)
        assertTrue(FormatRegistry.checkCompatibility("MOV", "MKV", videoCodecId = "VP9", videoAudioCodecId = "FLAC").isSupported)
    }

    @Test
    fun testConversionOptionsSerializationRoundTrip() {
        val original = ConversionOptions(
            targetFormat = "MKV",
            qualityPercent = 90,
            resizeMaxEdgePx = 1080,
            stripMetadata = true,
            audioBitrateKbps = 256,
            audioSampleRateHz = 48000,
            audioChannels = 2,
            videoCodecId = "HEVC",
            videoResolutionHeight = 720,
            videoFps = 30,
            videoBitrateKbps = 3000,
            includeAudio = false,
            videoAudioCodecId = "OPUS",
            destinationMode = SaveDestinationMode.CUSTOM_FOLDER,
            customFolderUriString = "content://com.android.externalstorage.documents/tree/primary%3ADocuments",
            customFolderLabel = "Documents"
        )
        val encoded = ConversionOptionsCodec.encode(original)
        val decoded = ConversionOptionsCodec.decode(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun testOutputManager_UniqueNamingAndRename() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "shify_test_output_${System.currentTimeMillis()}")
        tempDir.mkdirs()
        try {
            val file1 = OutputManager.getUniqueOutputFile(tempDir, "sunset", "webp")
            assertEquals("shify_converted_sunset.webp", file1.name)
            file1.writeText("test")

            val file2 = OutputManager.getUniqueOutputFile(tempDir, "sunset", "webp")
            assertEquals("shify_converted_sunset (1).webp", file2.name)
            file2.writeText("test2")

            // Converting an already-prefixed filename must never stack prefixes
            val file3 = OutputManager.getUniqueOutputFile(tempDir, "shify_converted_sunset", "webp")
            assertEquals("shify_converted_sunset (2).webp", file3.name)

            val renamed = OutputManager.renameOutputFile(file1, "sunset_renamed")
            assertEquals("sunset_renamed.webp", renamed?.name)
            assertFalse(file1.exists())
            assertTrue(renamed?.exists() == true)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testOutputNaming_AndDestinationMode() {
        assertEquals("shify_converted_photo.png", OutputNaming.buildDisplayName("photo", "PNG"))
        assertEquals("shify_converted_song.wav", OutputNaming.buildDisplayName("song", "wav"))
        assertEquals("shify_converted_video.webm", OutputNaming.buildDisplayName("video", "WEBM"))
        assertEquals("shify_converted_photo.jpg", OutputNaming.buildDisplayName("shify_converted_photo", "JPG"))
        assertEquals("DCIM/SHIFY Conversations", SaveDestinationMode.SHIFY_CONVERSATIONS.defaultDisplayPath)
    }

    @Test
    fun testEstimateOutputBytes_ReasonableBounds() {
        val image = FileItem("i1", "photo", "png", 5_000_000L, FileFamily.IMAGE, emptyList(), widthPx = 2000, heightPx = 1500)
        val bmpEst = FormatRegistry.estimateOutputBytes(image, ConversionOptions("BMP"))
        val webpEst = FormatRegistry.estimateOutputBytes(image, ConversionOptions("WEBP", qualityPercent = 70))
        assertTrue("Uncompressed BMP estimate ($bmpEst) should exceed lossy WebP ($webpEst)", bmpEst > webpEst)

        val audio = FileItem("a1", "track", "wav", 30_000_000L, FileFamily.AUDIO, emptyList(), durationMs = 180_000L, audioSampleRateHz = 44100, audioChannels = 2)
        val mp3Est = FormatRegistry.estimateOutputBytes(audio, ConversionOptions("MP3", audioBitrateKbps = 192))
        val wavEst = FormatRegistry.estimateOutputBytes(audio, ConversionOptions("WAV"))
        assertTrue("WAV estimate ($wavEst) should exceed 192kbps MP3 ($mp3Est)", wavEst > mp3Est)
    }

    @Test
    fun testCategoryFamilyDetection() {
        assertEquals(FileFamily.IMAGE, SupportedFormatsData.getFamily("jpg"))
        assertEquals(FileFamily.IMAGE, SupportedFormatsData.getFamily("bmp"))
        assertEquals(FileFamily.AUDIO, SupportedFormatsData.getFamily("ogg"))
        assertEquals(FileFamily.VIDEO, SupportedFormatsData.getFamily("mkv"))
        assertEquals(5, MockDataProvider.INITIAL_LOG_RECORDS.size)
    }
}
