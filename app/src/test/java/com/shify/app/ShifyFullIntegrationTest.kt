package com.shify.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shify.app.data.db.ConversionHistoryRepository
import com.shify.app.data.db.ShifyDatabase
import com.shify.app.data.format.ConversionOptions
import com.shify.app.data.format.FileMetadataExtractor
import com.shify.app.data.format.FormatDetector
import com.shify.app.data.format.ImportResult
import com.shify.app.data.settings.AnimationPreference
import com.shify.app.data.settings.OutputNaming
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.settings.SettingsRepository
import com.shify.app.data.settings.SpeedMode
import com.shify.app.data.storage.FolderPermissionStatus
import com.shify.app.data.storage.OutputManager
import com.shify.app.engine.ConversionManager
import com.shify.app.engine.FFmpegMediaEngine
import com.shify.app.engine.ImageConversionEngine
import com.shify.app.engine.JobStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShifyFullIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: ShifyDatabase
    private lateinit var workDir: File
    private lateinit var testOutputDir: File
    private lateinit var dataStoreDir: File
    private lateinit var settingsScope: CoroutineScope

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ShifyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        workDir = File(context.cacheDir, "integration_test_${System.nanoTime()}").apply { mkdirs() }
        testOutputDir = File(workDir, "outputs").apply { mkdirs() }
        dataStoreDir = File(workDir, "datastore").apply { mkdirs() }
        settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        db.close()
        OutputManager.getOutputDirectory(context).deleteRecursively()
        OutputManager.clearTemporaryCache(context)
        workDir.deleteRecursively()
        settingsScope.cancel()
    }

    private fun createSamplePngFile(name: String, width: Int = 200, height: Int = 100, transparentCorners: Boolean = false): File {
        val file = File(workDir, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (transparentCorners) {
            bmp.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(bmp)
            val paint = android.graphics.Paint().apply { color = Color.RED }
            canvas.drawRect(width * 0.25f, height * 0.25f, width * 0.75f, height * 0.75f, paint)
        } else {
            bmp.eraseColor(Color.rgb(40, 120, 220))
        }
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        return file
    }

    private fun createSampleJpgFile(name: String, width: Int = 160, height: Int = 120, exifMake: String? = null): File {
        val file = File(workDir, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(255, 138, 91))
        }
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        bmp.recycle()
        if (exifMake != null) {
            val exif = ExifInterface(file.absolutePath)
            exif.setAttribute(ExifInterface.TAG_MAKE, exifMake)
            exif.saveAttributes()
        }
        return file
    }

    @Test
    fun imageEngine_convertsPngToJpgWithWhiteAlphaCompositeAndValidates() = runTest {
        val srcPng = createSamplePngFile("alpha_logo.png", width = 120, height = 80, transparentCorners = true)
        val initialBytes = srcPng.readBytes()
        val engine = ImageConversionEngine(context)

        val result = engine.convertImage(
            inputUri = Uri.fromFile(srcPng),
            options = ConversionOptions(targetFormat = "JPG", qualityPercent = 85),
            destinationDirOverride = testOutputDir,
            outputBaseName = "alpha_logo"
        )

        assertTrue("PNG -> JPG conversion failed: ${result.exceptionOrNull()}", result.isSuccess)
        val converted = result.getOrThrow()
        assertEquals("shify_converted_alpha_logo.jpg", converted.outputName)
        val outFile = File(converted.outputUriString)
        assertTrue(outFile.exists())
        assertTrue(converted.outputSizeBytes > 0L)
        assertEquals("JPG", converted.outputFormat)
        assertEquals(120, converted.width)
        assertEquals(80, converted.height)

        // Original source file must never be renamed or mutated
        assertTrue(srcPng.exists())
        assertEquals("alpha_logo.png", srcPng.name)
        assertEquals(initialBytes.size, srcPng.readBytes().size)

        // Check genuine JPG magic bytes
        val detected = FileInputStream(outFile).use { FormatDetector.detectFromStream(it) }
        assertEquals("JPG", detected.format)

        // Transparent corner at (0, 0) must composite cleanly onto white, not turn black
        val outBmp = BitmapFactory.decodeFile(outFile.absolutePath)
        assertNotNull(outBmp)
        val cornerColor = outBmp!!.getPixel(0, 0)
        assertTrue("Expected bright white corner after alpha composite, got ${Integer.toHexString(cornerColor)}", Color.red(cornerColor) > 240 && Color.green(cornerColor) > 240 && Color.blue(cornerColor) > 240)
        outBmp.recycle()
    }

    @Test
    fun imageEngine_convertsPngToBmpAndBackToPngRoundTrip() = runTest {
        val srcPng = createSamplePngFile("raster_sample.png", width = 101, height = 65)
        val engine = ImageConversionEngine(context)

        val bmpResult = engine.convertImage(
            inputUri = Uri.fromFile(srcPng),
            options = ConversionOptions(targetFormat = "BMP"),
            destinationDirOverride = testOutputDir,
            outputBaseName = "raster_sample"
        )
        assertTrue("PNG -> BMP failed: ${bmpResult.exceptionOrNull()}", bmpResult.isSuccess)
        val bmpOut = bmpResult.getOrThrow()
        assertEquals("shify_converted_raster_sample.bmp", bmpOut.outputName)
        val bmpFile = File(bmpOut.outputUriString)
        assertTrue(bmpFile.exists())
        assertEquals(101, bmpOut.width)
        assertEquals(65, bmpOut.height)

        val detectedBmp = FileInputStream(bmpFile).use { FormatDetector.detectFromStream(it) }
        assertEquals("BMP", detectedBmp.format)

        // Now convert generated BMP -> PNG cleanly and confirm readable dimensions match
        val pngRoundTrip = engine.convertImage(
            inputUri = Uri.fromFile(bmpFile),
            options = ConversionOptions(targetFormat = "PNG"),
            destinationDirOverride = testOutputDir,
            outputBaseName = "raster_roundtrip"
        )
        assertTrue("BMP -> PNG failed: ${pngRoundTrip.exceptionOrNull()}", pngRoundTrip.isSuccess)
        val pngOut = pngRoundTrip.getOrThrow()
        assertEquals("shify_converted_raster_roundtrip.png", pngOut.outputName)
        assertEquals(101, pngOut.width)
        assertEquals(65, pngOut.height)
    }

    @Test
    fun imageEngine_preservesAspectRatioOnResizeAndHandlesExifStripSetting() = runTest {
        val srcJpg = createSampleJpgFile("camera.jpg", width = 400, height = 200, exifMake = "SHIFY_CAM")
        val engine = ImageConversionEngine(context)

        // Keep EXIF
        val keptResult = engine.convertImage(
            inputUri = Uri.fromFile(srcJpg),
            options = ConversionOptions(targetFormat = "JPG", qualityPercent = 82, resizeMaxEdgePx = 100, stripMetadata = false),
            destinationDirOverride = testOutputDir,
            outputBaseName = "camera_kept"
        ).getOrThrow()
        assertEquals(100, keptResult.width)
        assertEquals(50, keptResult.height)
        assertEquals("SHIFY_CAM", ExifInterface(keptResult.outputUriString).getAttribute(ExifInterface.TAG_MAKE))

        // Strip EXIF
        val strippedResult = engine.convertImage(
            inputUri = Uri.fromFile(srcJpg),
            options = ConversionOptions(targetFormat = "JPG", qualityPercent = 82, resizeMaxEdgePx = 100, stripMetadata = true),
            destinationDirOverride = testOutputDir,
            outputBaseName = "camera_stripped"
        ).getOrThrow()
        assertNull(ExifInterface(strippedResult.outputUriString).getAttribute(ExifInterface.TAG_MAKE))
    }

    @Test
    fun imageEngine_rejectsCorruptInputAndLeavesZeroTempFiles() = runTest {
        val corruptFile = File(workDir, "corrupt.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x00, 0x11, 0x22, 0x33))
        }
        val engine = ImageConversionEngine(context)
        val result = engine.convertImage(
            inputUri = Uri.fromFile(corruptFile),
            options = ConversionOptions(targetFormat = "PNG"),
            destinationDirOverride = testOutputDir
        )
        assertTrue("Corrupt image must fail conversion", result.isFailure)
        val transfersDir = File(context.cacheDir, "transfers")
        val leftoverTemps = transfersDir.listFiles()?.size ?: 0
        assertEquals("No leaked temp files on failure", 0, leftoverTemps)
    }

    @Test
    fun fileMetadataExtractor_validatesRealImageAndRejectsEmptyFiles() {
        val validPng = createSamplePngFile("meta_check.png", width = 320, height = 180)
        val successOutcome = FileMetadataExtractor.extractMetadataResult(context, Uri.fromFile(validPng))
        assertTrue(successOutcome is ImportResult.Success)
        val item = (successOutcome as ImportResult.Success).fileItem
        assertEquals("png", item.extension)
        assertEquals(320, item.widthPx)
        assertEquals(180, item.heightPx)
        assertTrue(item.isSupportedInput)

        val emptyFile = File(workDir, "empty.jpg").apply { createNewFile() }
        val errorOutcome = FileMetadataExtractor.extractMetadataResult(context, Uri.fromFile(emptyFile))
        assertTrue("0-byte file must return ImportResult.Error", errorOutcome is ImportResult.Error)
    }

    @Test
    fun settingsRepository_persistsAllPreferencesAndSaveDestinationAcrossReads() = runTest {
        val testFile = File(dataStoreDir, "test_prefs.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = settingsScope, produceFile = { testFile })
        val repo = SettingsRepository.createForTest(context, store)

        val initial = repo.getCurrentSettings()
        assertEquals(SaveDestinationMode.SHIFY_CONVERSATIONS, initial.destinationMode)
        assertEquals("DCIM/SHIFY Conversations", initial.activeDestinationLabel)
        assertFalse(initial.hasSeenSplash)

        val customUri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FSHIFY")
        repo.setBoneTheme(true)
        repo.setHapticsEnabled(false)
        repo.setOverwriteOriginals(false)
        repo.setSpeedMode(SpeedMode.MAX)
        repo.setDefaultQuality(95)
        repo.setStripMetadata(true)
        repo.setAnimationPreference(AnimationPreference.REDUCED)
        repo.setCustomFolderDestination(customUri, "Documents/SHIFY", setAsDefaultMode = true)
        repo.setHasSeenSplash(true)

        val loadedCustom = repo.getCurrentSettings()
        assertTrue(loadedCustom.isBoneTheme)
        assertFalse(loadedCustom.hapticsEnabled)
        assertEquals(SpeedMode.MAX, loadedCustom.speedMode)
        assertEquals(95, loadedCustom.defaultQuality)
        assertTrue(loadedCustom.stripMetadata)
        assertEquals(AnimationPreference.REDUCED, loadedCustom.animationPreference)
        assertEquals(SaveDestinationMode.CUSTOM_FOLDER, loadedCustom.destinationMode)
        assertEquals(customUri.toString(), loadedCustom.customFolderUriString)
        assertEquals("Documents/SHIFY", loadedCustom.customFolderLabel)
        assertEquals("Documents/SHIFY", loadedCustom.activeDestinationLabel)
        assertTrue(loadedCustom.hasSeenSplash)

        // Switching back to SHIFY Conversations preserves saved custom folder for quick toggle
        repo.setDefaultDestinationToShify()
        val loadedDefault = repo.getCurrentSettings()
        assertEquals(SaveDestinationMode.SHIFY_CONVERSATIONS, loadedDefault.destinationMode)
        assertEquals("DCIM/SHIFY Conversations", loadedDefault.activeDestinationLabel)
        assertEquals(customUri.toString(), loadedDefault.customFolderUriString)
    }

    @Test
    fun brandDrawables_inflateAdaptiveIconMonochromeSplashAndNotificationVectors() {
        val launcher = androidx.core.content.ContextCompat.getDrawable(context, R.mipmap.ic_launcher)
        assertNotNull(launcher)
        assertTrue(launcher is android.graphics.drawable.AdaptiveIconDrawable)
        val adaptive = launcher as android.graphics.drawable.AdaptiveIconDrawable
        assertNotNull(adaptive.background)
        assertNotNull(adaptive.foreground)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            assertNotNull(adaptive.monochrome)
        }
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.mipmap.ic_launcher_round))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_splash_logo))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_notification))
    }

    @Test
    fun ffmpegEngine_buildsStrictCodecCompatibleCommands() {
        val ff = FFmpegMediaEngine(context)

        val (mp3Args, mp3Label) = ff.buildAudioCommand(
            "/in/song.wav", "/out/song.mp3", "MP3",
            ConversionOptions("MP3", audioBitrateKbps = 320, audioSampleRateHz = 96000, audioChannels = 2, stripMetadata = true)
        )
        assertEquals("LAME MP3", mp3Label)
        assertTrue(mp3Args.contains("libmp3lame"))
        assertTrue(mp3Args.contains("320k"))
        assertTrue("MP3 must clamp >48kHz to 48000", mp3Args.contains("48000"))
        assertTrue(mp3Args.contains("-1")) // metadata stripped

        val webmAttempts = ff.buildVideoAttempts("WEBM", ConversionOptions("WEBM", videoCodecId = "VP9", videoResolutionHeight = 720))
        assertEquals("libvpx-vp9", webmAttempts.first().videoCodecArg)

        val webmArgs = ff.buildVideoCommand(
            "/in/clip.mp4", "/out/clip.webm", "WEBM",
            ConversionOptions("WEBM", videoCodecId = "VP9", videoResolutionHeight = 720, includeAudio = true, videoAudioCodecId = "OPUS", videoFps = 30),
            hasAudioStream = true, sourceWidth = 1920, sourceHeight = 1080, attempt = webmAttempts.first()
        )
        assertTrue(webmArgs.contains("libopus"))
        assertTrue(webmArgs.contains("webm"))
        assertTrue(webmArgs.any { it.contains("min(ih,720)") })
        assertTrue(webmArgs.contains("30"))
        assertFalse("WEBM must never carry AAC audio", webmArgs.contains("aac"))
    }

    @Test
    fun conversionManager_executesBatchNamingCollisionsHistoryAndSupportsCancel() = runTest {
        val testFile = File(dataStoreDir, "batch_prefs.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = settingsScope, produceFile = { testFile })
        val settingsRepo = SettingsRepository.createForTest(context, store)
        val historyRepo = ConversionHistoryRepository(db.conversionHistoryDao())
        val jobDao = db.conversionJobDao()
        val manager = ConversionManager(
            context = context,
            historyRepository = historyRepo,
            jobDao = jobDao,
            settingsRepository = settingsRepo,
            imageEngine = ImageConversionEngine(context),
            ffmpegEngine = FFmpegMediaEngine(context)
        )

        val png1 = createSamplePngFile("batch_one.png", width = 90, height = 90)
        val jpg2 = createSampleJpgFile("batch_two.jpg", width = 120, height = 80)

        val item1 = (FileMetadataExtractor.extractMetadataResult(context, Uri.fromFile(png1)) as ImportResult.Success).fileItem
        val item2 = (FileMetadataExtractor.extractMetadataResult(context, Uri.fromFile(jpg2)) as ImportResult.Success).fileItem

        val batchId = "batch_test_1"
        val now = System.currentTimeMillis()
        val job1 = com.shify.app.data.db.ConversionJobEntity(
            jobId = "j1", batchId = batchId, fileId = item1.id, filename = item1.fullName,
            sourceUri = item1.contentUriString, sourceFormat = "PNG", targetFormat = "JPG",
            family = "IMAGE", originalSizeBytes = item1.sizeBytes,
            optionsPayload = com.shify.app.engine.ConversionOptionsCodec.encode(ConversionOptions("JPG", qualityPercent = 80)),
            state = JobStatus.QUEUED.name, createdAtMillis = now, updatedAtMillis = now
        )
        val job2 = com.shify.app.data.db.ConversionJobEntity(
            jobId = "j2", batchId = batchId, fileId = item2.id, filename = item2.fullName,
            sourceUri = item2.contentUriString, sourceFormat = "JPG", targetFormat = "BMP",
            family = "IMAGE", originalSizeBytes = item2.sizeBytes,
            optionsPayload = com.shify.app.engine.ConversionOptionsCodec.encode(ConversionOptions("BMP")),
            state = JobStatus.QUEUED.name, createdAtMillis = now + 1, updatedAtMillis = now + 1
        )
        jobDao.insertAll(listOf(job1, job2))

        manager.processBatchBlocking(batchId, destinationDirOverride = testOutputDir)

        val snapshot = manager.observeBatch(batchId).first()
        assertEquals(2, snapshot.completedCount)
        assertEquals(0, snapshot.failedCount)
        assertTrue(snapshot.isFinished)
        assertEquals("shify_converted_batch_one.jpg", snapshot.jobs.first { it.jobId == "j1" }.outputName)
        assertEquals("shify_converted_batch_two.bmp", snapshot.jobs.first { it.jobId == "j2" }.outputName)

        val history = historyRepo.historyRecords.first()
        assertEquals(2, history.size)
        assertTrue(history.all { !it.isFailed && it.outputUriString != null && it.outputFileName?.startsWith(OutputNaming.PREFIX) == true })

        // Running a duplicate batch on the same files must auto-number (1) cleanly
        val dupBatchId = "batch_test_dup"
        jobDao.insertAll(
            listOf(
                job1.copy(jobId = "jd1", batchId = dupBatchId, state = JobStatus.QUEUED.name),
                job2.copy(jobId = "jd2", batchId = dupBatchId, state = JobStatus.QUEUED.name)
            )
        )
        manager.processBatchBlocking(dupBatchId, destinationDirOverride = testOutputDir)
        val dupSnap = manager.observeBatch(dupBatchId).first()
        assertEquals("shify_converted_batch_one (1).jpg", dupSnap.jobs.first { it.jobId == "jd1" }.outputName)
        assertEquals("shify_converted_batch_two (1).bmp", dupSnap.jobs.first { it.jobId == "jd2" }.outputName)

        // Original inputs remain intact
        assertTrue(png1.exists() && jpg2.exists())

        // Verify cancel cleanly stops active batch job
        val batchCancel = "batch_cancel"
        jobDao.insertAll(listOf(job1.copy(jobId = "jc1", batchId = batchCancel, state = JobStatus.QUEUED.name)))
        var caughtCancel = false
        val jobHandle = launch {
            try {
                manager.processBatchBlocking(batchCancel, isStoppedCheck = { true }, destinationDirOverride = testOutputDir)
            } catch (_: CancellationException) {
                caughtCancel = true
            }
        }
        jobHandle.join()
        val cancelledSnap = manager.observeBatch(batchCancel).first()
        assertEquals(JobStatus.CANCELLED.name, cancelledSnap.jobs.first().state)
        assertFalse(caughtCancel)

        // Verify partial failure batch isolation (1 corrupt + 1 valid) and history recording
        val corruptUri = Uri.fromFile(File(workDir, "missing_input.png"))
        val partialBatch = "batch_partial"
        val badJob = job1.copy(
            jobId = "jp_bad", batchId = partialBatch, fileId = "bad_id",
            filename = "missing_input.png", sourceUri = corruptUri.toString(),
            state = JobStatus.QUEUED.name
        )
        val goodJob = job2.copy(
            jobId = "jp_good", batchId = partialBatch, state = JobStatus.QUEUED.name
        )
        jobDao.insertAll(listOf(badJob, goodJob))
        manager.processBatchBlocking(partialBatch, destinationDirOverride = testOutputDir)

        val partialSnap = manager.observeBatch(partialBatch).first()
        assertEquals(1, partialSnap.completedCount)
        assertEquals(1, partialSnap.failedCount)
        assertFalse(partialSnap.isAllFailed)
        assertTrue(partialSnap.isFinished)
    }

    @Test
    fun outputManager_savesToMediaStoreShifyConversationsWithScopedStorageAndCollisionHandling() = runTest {
        val provider = FakeMediaProvider(File(workDir, "mediastore_backing").apply { mkdirs() })
        val providerInfo = android.content.pm.ProviderInfo().apply {
            authority = MediaStore.AUTHORITY
            exported = true
        }
        provider.attachInfo(context, providerInfo)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        val tempPng = createSamplePngFile("temp_photo.png", width = 64, height = 64)
        val res1 = OutputManager.saveToConfiguredDestination(
            context = context,
            validatedSourceFile = tempPng,
            originalBaseName = "vacation_photo",
            targetFormat = "PNG",
            destinationMode = SaveDestinationMode.SHIFY_CONVERSATIONS,
            customFolderUriString = null
        )
        assertTrue("MediaStore Image save failed: ${res1.exceptionOrNull()}", res1.isSuccess)
        val out1 = res1.getOrThrow()
        assertEquals("shify_converted_vacation_photo.png", out1.displayName)
        assertEquals("DCIM/SHIFY Conversations", out1.locationLabel)
        assertTrue(out1.uriString.startsWith("content://media/"))
        assertTrue(OutputManager.doesOutputExist(context, out1.uriString))

        val row1 = provider.rows[Uri.parse(out1.uriString)]
        assertNotNull(row1)
        assertEquals("DCIM/SHIFY Conversations", row1!!.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
        assertEquals(0, row1.getAsInteger(MediaStore.MediaColumns.IS_PENDING))

        // Second save of same photo must auto-number to (1) instead of overwriting
        val res2 = OutputManager.saveToConfiguredDestination(
            context = context,
            validatedSourceFile = tempPng,
            originalBaseName = "vacation_photo",
            targetFormat = "PNG",
            destinationMode = SaveDestinationMode.SHIFY_CONVERSATIONS,
            customFolderUriString = null
        )
        assertTrue(res2.isSuccess)
        assertEquals("shify_converted_vacation_photo (1).png", res2.getOrThrow().displayName)

        // Video saves under DCIM/SHIFY Conversations
        val fakeVid = File(workDir, "temp_clip.webm").apply { writeBytes(ByteArray(256) { 0x1A }) }
        val vidRes = OutputManager.saveToConfiguredDestination(
            context = context,
            validatedSourceFile = fakeVid,
            originalBaseName = "clip",
            targetFormat = "WEBM",
            destinationMode = SaveDestinationMode.SHIFY_CONVERSATIONS,
            customFolderUriString = null
        )
        assertTrue(vidRes.isSuccess)
        assertEquals("shify_converted_clip.webm", vidRes.getOrThrow().displayName)
        assertEquals("DCIM/SHIFY Conversations", vidRes.getOrThrow().locationLabel)

        // Audio obeys Android Q+ Scoped Storage MediaStore.Audio rule (Music/SHIFY Conversations)
        val fakeWav = File(workDir, "temp_song.wav").apply { writeBytes("RIFF1234WAVEfmt ".toByteArray()) }
        val audRes = OutputManager.saveToConfiguredDestination(
            context = context,
            validatedSourceFile = fakeWav,
            originalBaseName = "song",
            targetFormat = "WAV",
            destinationMode = SaveDestinationMode.SHIFY_CONVERSATIONS,
            customFolderUriString = null
        )
        assertTrue(audRes.isSuccess)
        assertEquals("shify_converted_song.wav", audRes.getOrThrow().displayName)
        assertEquals("Music/SHIFY Conversations", audRes.getOrThrow().locationLabel)

        // Rename & SAF export work directly on content:// MediaStore URI
        val renamed = OutputManager.renameOutput(context, out1.uriString, "shify_converted_renamed_photo")
        assertNotNull(renamed)
        assertEquals("shify_converted_renamed_photo.png", renamed!!.second)

        val exportedFile = File(workDir, "exported_copy.png")
        assertTrue(OutputManager.exportToSafUri(context, out1.uriString, Uri.fromFile(exportedFile)))
        assertTrue(exportedFile.exists() && exportedFile.length() == tempPng.length())
    }

    @Test
    fun customFolderMode_detectsMissingOrRevokedPermissionAndFailsCleanly() = runTest {
        assertEquals(FolderPermissionStatus.NOT_SELECTED, OutputManager.checkCustomFolderStatus(context, null))
        val ungrantedTree = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FMissing"
        assertEquals(FolderPermissionStatus.REVOKED, OutputManager.checkCustomFolderStatus(context, ungrantedTree))

        val srcPng = createSamplePngFile("revoked_case.png", width = 64, height = 64)
        val engine = ImageConversionEngine(context)
        val failRes = engine.convertImage(
            inputUri = Uri.fromFile(srcPng),
            options = ConversionOptions(
                targetFormat = "JPG",
                destinationMode = SaveDestinationMode.CUSTOM_FOLDER,
                customFolderUriString = ungrantedTree
            ),
            destinationMode = SaveDestinationMode.CUSTOM_FOLDER,
            customFolderUriString = ungrantedTree
        )
        assertTrue("Conversion without custom folder grant must fail cleanly", failRes.isFailure)
        assertTrue(failRes.exceptionOrNull()?.message?.contains("revoked", ignoreCase = true) == true)
    }

    @Test
    fun imageEngine_convertsJpgToWebpLossyAndLossless() = runTest {
        val srcJpg = createSampleJpgFile("photo_src.jpg", width = 160, height = 120)
        val engine = ImageConversionEngine(context)

        val lossyRes = engine.convertImage(
            inputUri = Uri.fromFile(srcJpg),
            options = ConversionOptions("WEBP", qualityPercent = 75),
            destinationDirOverride = testOutputDir,
            outputBaseName = "photo_lossy"
        ).getOrThrow()
        assertEquals("WEBP", lossyRes.outputFormat)
        assertEquals(160, lossyRes.width)
        assertEquals(120, lossyRes.height)
        assertEquals("WEBP", FileInputStream(lossyRes.outputUriString).use { FormatDetector.detectFromStream(it) }.format)

        val losslessRes = engine.convertImage(
            inputUri = Uri.fromFile(srcJpg),
            options = ConversionOptions("WEBP", qualityPercent = 100),
            destinationDirOverride = testOutputDir,
            outputBaseName = "photo_lossless"
        ).getOrThrow()
        assertEquals("WEBP", losslessRes.outputFormat)
        assertTrue(losslessRes.outputSizeBytes > 0L)
    }

    @Test
    fun outputManager_rejectsImpossibleStorageRequirement() {
        assertFalse(OutputManager.hasEnoughStorage(context, Long.MAX_VALUE / 2))
    }

    private class FakeMediaProvider(private val backingDir: File) : ContentProvider() {
        private val idGen = AtomicLong(1L)
        val rows = LinkedHashMap<Uri, ContentValues>()
        private val files = LinkedHashMap<Uri, File>()

        override fun onCreate(): Boolean = true

        @Synchronized
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val id = idGen.getAndIncrement()
            val itemUri = uri.buildUpon().appendPath(id.toString()).build()
            val stored = ContentValues(values ?: ContentValues())
            rows[itemUri] = stored
            files[itemUri] = File(backingDir, "media_$id.bin").apply { createNewFile() }
            return itemUri
        }

        @Synchronized
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val f = files[uri] ?: throw java.io.FileNotFoundException("Missing $uri")
            val pfdMode = when {
                mode.contains("w") ->
                    ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
                else -> ParcelFileDescriptor.MODE_READ_ONLY
            }
            return ParcelFileDescriptor.open(f, pfdMode)
        }

        @Synchronized
        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cols = projection?.takeIf { it.isNotEmpty() } ?: arrayOf(
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE
            )
            val cursor = MatrixCursor(cols)

            val entries = if (rows.containsKey(uri)) {
                listOfNotNull(rows[uri]?.let { uri to it })
            } else {
                val relFilter = if (selection?.contains(MediaStore.MediaColumns.RELATIVE_PATH) == true) {
                    selectionArgs?.lastOrNull()?.trim('%')
                } else null
                rows.entries
                    .filter { it.key.toString().startsWith(uri.toString()) }
                    .filter {
                        relFilter == null ||
                            (it.value.getAsString(MediaStore.MediaColumns.RELATIVE_PATH)
                                ?.contains(relFilter, ignoreCase = true) == true)
                    }
                    .map { it.key to it.value }
            }

            entries.forEach { (itemUri, values) ->
                val f = files[itemUri]
                val rowVals = cols.map { col ->
                    when (col) {
                        MediaStore.MediaColumns.DISPLAY_NAME, OpenableColumns.DISPLAY_NAME ->
                            values.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)
                        MediaStore.MediaColumns.SIZE, OpenableColumns.SIZE ->
                            f?.length() ?: 0L
                        MediaStore.MediaColumns.RELATIVE_PATH ->
                            values.getAsString(MediaStore.MediaColumns.RELATIVE_PATH)
                        MediaStore.MediaColumns.IS_PENDING ->
                            values.getAsInteger(MediaStore.MediaColumns.IS_PENDING) ?: 0
                        else -> values.get(col)
                    }
                }.toTypedArray()
                cursor.addRow(rowVals)
            }
            return cursor
        }

        @Synchronized
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            val existing = rows[uri] ?: return 0
            values?.keySet()?.forEach { key ->
                existing.put(key, values.get(key)?.toString())
                if (key == MediaStore.MediaColumns.IS_PENDING) {
                    existing.put(key, values.getAsInteger(key))
                }
            }
            return 1
        }

        @Synchronized
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            rows.remove(uri)
            files.remove(uri)?.delete()
            return 1
        }

        override fun getType(uri: Uri): String? = rows[uri]?.getAsString(MediaStore.MediaColumns.MIME_TYPE)
    }
}
