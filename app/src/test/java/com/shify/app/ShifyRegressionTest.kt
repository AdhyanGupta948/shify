package com.shify.app

import com.shify.app.data.db.ConversionHistoryDao
import com.shify.app.data.db.ConversionHistoryEntity
import com.shify.app.data.db.ConversionHistoryRepository
import com.shify.app.data.format.FileMetadataExtractor
import com.shify.app.data.format.FormatDetector
import com.shify.app.data.format.FormatRegistry
import com.shify.app.data.settings.OutputNaming
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.storage.OutputManager
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import com.shify.app.model.FileRegistry
import com.shify.app.model.SupportedFormatsData
import com.shify.app.ui.navigation.ShifyScreen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

class ShifyRegressionTest {

    private class ChunkedByteStream(private val data: ByteArray, private val chunkSize: Int) : InputStream() {
        private var pos = 0

        override fun read(): Int = if (pos < data.size) data[pos++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= data.size) return -1
            val count = minOf(len, chunkSize, data.size - pos)
            System.arraycopy(data, pos, b, off, count)
            pos += count
            return count
        }
    }

    private class FakeConversionHistoryDao : ConversionHistoryDao {
        private var nextId = 1L
        private val items = MutableStateFlow<List<ConversionHistoryEntity>>(emptyList())

        override suspend fun insert(entity: ConversionHistoryEntity): Long {
            val assignedId = if (entity.id == 0L) nextId++ else entity.id
            val stored = entity.copy(id = assignedId)
            items.value = items.value.filterNot { it.id == assignedId } + stored
            return assignedId
        }

        override fun getAll(): Flow<List<ConversionHistoryEntity>> =
            items.map { list -> list.sortedByDescending { it.timestampMillis } }

        override suspend fun getById(id: Long): ConversionHistoryEntity? =
            items.value.firstOrNull { it.id == id }

        override suspend fun deleteById(id: Long) {
            items.value = items.value.filterNot { it.id == id }
        }

        override suspend fun clearAll() {
            items.value = emptyList()
        }
    }

    @Test
    fun formatDetector_handlesPartialChunkedReads() {
        val pngHeader = byteArrayOf(
            0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
            0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte()
        )
        val detected = FormatDetector.detectFromStream(ChunkedByteStream(pngHeader, chunkSize = 1))
        assertEquals("PNG", detected.format)
        assertEquals("image/png", detected.mimeType)
        assertTrue(detected.isConfident)

        val movHeader = byteArrayOf(
            0x00, 0x00, 0x00, 0x14,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'q'.code.toByte(), 't'.code.toByte(), ' '.code.toByte(), ' '.code.toByte()
        )
        val detectedMov = FormatDetector.detectFromStream(ChunkedByteStream(movHeader, chunkSize = 2))
        assertEquals("MOV", detectedMov.format)
        assertEquals(FileFamily.VIDEO, detectedMov.family)
        assertTrue(detectedMov.isConfident)
    }

    @Test
    fun formatDetector_distinguishesMp3FromAacAdtsAndUnsupportedHeic() {
        val mp3Sync = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00)
        val detectedMp3 = FormatDetector.detectFromStream(ByteArrayInputStream(mp3Sync))
        assertEquals("MP3", detectedMp3.format)
        assertEquals("audio/mpeg", detectedMp3.mimeType)

        val aacAdts = byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x50.toByte(), 0x80.toByte())
        val detectedAac = FormatDetector.detectFromStream(ByteArrayInputStream(aacAdts))
        assertEquals("AAC", detectedAac.format)
        assertEquals("audio/aac", detectedAac.mimeType)
        assertEquals(FileFamily.AUDIO, detectedAac.family)

        val heicHeader = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'h'.code.toByte(), 'e'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte()
        )
        val detectedHeic = FormatDetector.detectFromStream(ByteArrayInputStream(heicHeader))
        assertEquals("HEIC", detectedHeic.format)
        assertFalse(detectedHeic.isSupported)
    }

    @Test
    fun formatDetector_emptyStreamFallsBackToExtension() {
        val detected = FormatDetector.detectFromStream(ByteArrayInputStream(ByteArray(0)), "webm")
        assertEquals("WEBM", detected.format)
        assertEquals("video/webm", detected.mimeType)
        assertEquals(FileFamily.VIDEO, detected.family)
        assertFalse(detected.isConfident)
    }

    @Test
    fun outputManager_sanitizesPathTraversalAndSpecialChars() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "shify_sec_test_${System.nanoTime()}")
        tempDir.mkdirs()
        try {
            val out1 = OutputManager.getUniqueOutputFile(tempDir, "../../etc/passwd", "webp")
            assertEquals(tempDir.canonicalFile, out1.parentFile?.canonicalFile)
            assertEquals("shify_converted_passwd.webp", out1.name)

            val out2 = OutputManager.getUniqueOutputFile(tempDir, "foo\\..\\bar:baz", "JPG")
            assertEquals(tempDir.canonicalFile, out2.parentFile?.canonicalFile)
            assertFalse(out2.name.contains(".."))
            assertFalse(out2.name.contains("/"))
            assertFalse(out2.name.contains("\\"))
            assertTrue(out2.name.startsWith(OutputNaming.PREFIX))
            assertTrue(out2.name.endsWith(".jpg"))

            val out3 = OutputManager.getUniqueOutputFile(tempDir, "...", "png")
            assertEquals("shify_converted_file.png", out3.name)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun outputManager_atomicMovePreservesExistingTargetWhenTempMissing() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "shify_move_test_${System.nanoTime()}")
        tempDir.mkdirs()
        try {
            val missingTemp = File(tempDir, "does_not_exist.tmp")
            val existingTarget = File(tempDir, "existing.webp").apply { writeText("keep-me") }

            val moved = OutputManager.atomicMove(missingTemp, existingTarget)
            assertFalse(moved)
            assertTrue(existingTarget.exists())
            assertEquals("keep-me", existingTarget.readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun outputManager_atomicMoveMovesValidTempFile() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "shify_move_ok_${System.nanoTime()}")
        tempDir.mkdirs()
        try {
            val tempFile = File(tempDir, "source.tmp").apply { writeText("payload") }
            val targetFile = File(tempDir, "sub/dest.webp")

            val moved = OutputManager.atomicMove(tempFile, targetFile)
            assertTrue(moved)
            assertTrue(targetFile.exists())
            assertEquals("payload", targetFile.readText())
            assertFalse(tempFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun fileMetadataExtractor_sanitizesUntrustedDisplayName() {
        assertEquals("photo.jpg", FileMetadataExtractor.sanitizeDisplayName("../../Download/photo.jpg", "fallback"))
        assertEquals("clip.mp4", FileMetadataExtractor.sanitizeDisplayName("C:\\temp\\clip.mp4", "fallback"))
        assertEquals("fallback", FileMetadataExtractor.sanitizeDisplayName("..", "fallback"))
        assertEquals("fallback", FileMetadataExtractor.sanitizeDisplayName("   ", "fallback"))
    }

    @Test
    fun fileRegistry_maintainsQueueStateAndOrder() {
        FileRegistry.clearQueue()
        val a = FileItem("test_a", "alpha", "jpg", 2048L, FileFamily.IMAGE, emptyList())
        val b = FileItem("test_b", "beta", "png", 4096L, FileFamily.IMAGE, emptyList())

        try {
            FileRegistry.enqueueAll(listOf(a, b, a))
            assertEquals(listOf("test_a", "test_b"), FileRegistry.queuedFiles.value.map { it.id })

            FileRegistry.removeFromQueue("test_a")
            assertEquals(listOf("test_b"), FileRegistry.queuedFiles.value.map { it.id })

            assertNotNull(FileRegistry.getFileOrNull("test_b"))
            assertNull(FileRegistry.findByFullName("nonexistent_file.xyz"))
        } finally {
            FileRegistry.remove("test_a")
            FileRegistry.remove("test_b")
            FileRegistry.clearQueue()
        }
    }

    @Test
    fun conversionHistoryRepository_formatsSizesAndDeletesCleanly() = runBlocking {
        val dao = FakeConversionHistoryDao()
        val repo = ConversionHistoryRepository(dao)

        val id1 = repo.recordConversion(
            filename = "big_photo.jpg",
            sourceFormat = "jpg",
            targetFormat = "webp",
            originalSizeBytes = 2L * 1024L * 1024L,
            outputSizeBytes = 512L * 1024L,
            status = "SUCCESS",
            family = FileFamily.IMAGE,
            outputFileName = "shify_converted_big_photo.webp",
            settingsSummary = "Q82"
        )
        val id2 = repo.recordConversion(
            filename = "huge_photo.png",
            sourceFormat = "png",
            targetFormat = "webp",
            originalSizeBytes = 4L * 1024L * 1024L,
            outputSizeBytes = 2L * 1024L * 1024L,
            status = "SUCCESS",
            family = FileFamily.IMAGE
        )
        val id3 = repo.recordConversion(
            filename = "corrupt.jpg",
            sourceFormat = "jpg",
            targetFormat = "png",
            originalSizeBytes = 1024L,
            outputSizeBytes = 0L,
            status = "FAILED",
            failReason = "corrupt header",
            family = FileFamily.IMAGE
        )

        val records = repo.historyRecords.first()
        assertEquals(3, records.size)
        val r1 = records.first { it.id == id1.toString() }
        val r2 = records.first { it.id == id2.toString() }
        val r3 = records.first { it.id == id3.toString() }

        assertEquals("JPG→WEBP", r1.pair)
        assertEquals("2.0 MB→512.0 KB", r1.sizes)
        assertEquals("shify_converted_big_photo.webp", r1.outputFileName)
        assertEquals("Q82", r1.settingsSummary)
        assertEquals("4.0→2.0 MB", r2.sizes)
        assertTrue(r3.isFailed)
        assertEquals("Failed", r3.sizes)
        assertEquals("corrupt header", r3.failReason)

        repo.clearHistory()
        assertTrue(repo.historyRecords.first().isEmpty())
    }

    @Test
    fun shifyScreen_encodesRouteArgumentsSafely() {
        val route = ShifyScreen.Complete.createRoute(batchId = "batch #1/2", historyId = 42L)
        assertEquals("complete/batch%20%231%2F2?historyId=42", route)
        assertFalse(route.contains("#"))
    }

    @Test
    fun supportedFormats_normalizesJpegAlias() {
        val jpegTargets = FormatRegistry.getCompatibleTargets("jpeg")
        assertEquals(listOf("PNG", "WEBP", "BMP"), jpegTargets)
        assertFalse(jpegTargets.contains("JPG"))
    }
}
