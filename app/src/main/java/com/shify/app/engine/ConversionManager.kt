package com.shify.app.engine

import android.content.Context
import android.net.Uri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.shify.app.data.db.ConversionHistoryRepository
import com.shify.app.data.db.ConversionJobDao
import com.shify.app.data.db.ConversionJobEntity
import com.shify.app.data.db.ShifyDatabase
import com.shify.app.data.format.ConversionOptions
import com.shify.app.data.format.EngineKind
import com.shify.app.data.format.FileMetadataExtractor
import com.shify.app.data.format.FormatRegistry
import com.shify.app.data.settings.AppSettings
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.settings.SettingsRepository
import com.shify.app.data.storage.FolderPermissionStatus
import com.shify.app.data.storage.OutputManager
import com.shify.app.model.FileItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class ConversionManager(
    context: Context,
    private val historyRepository: ConversionHistoryRepository,
    private val jobDao: ConversionJobDao,
    private val settingsRepository: SettingsRepository,
    private val imageEngine: ImageConversionEngine,
    private val ffmpegEngine: FFmpegMediaEngine
) {

    private val appContext: Context = context.applicationContext
    private val activeBatchJobs = ConcurrentHashMap<String, Job>()
    private val cancelledBatches = ConcurrentHashMap.newKeySet<String>()
    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun recoverInterruptedStateAsync() {
        startupScope.launch {
            try {
                OutputManager.cleanupStaleTempFiles(appContext)
                val staleJobs = jobDao.getIncompleteJobs()
                if (staleJobs.isNotEmpty()) {
                    val wm = try {
                        WorkManager.getInstance(appContext)
                    } catch (_: Exception) {
                        null
                    }
                    val now = System.currentTimeMillis()
                    staleJobs.forEach { job ->
                        val workRunning = wm?.getWorkInfosForUniqueWork(workName(job.batchId))
                            ?.get()
                            ?.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } == true
                        if (!workRunning && !activeBatchJobs.containsKey(job.batchId)) {
                            val reason = "Interrupted before completion"
                            jobDao.markFailed(job.jobId, reason, now)
                            historyRepository.recordConversion(
                                filename = job.filename,
                                sourceFormat = job.sourceFormat,
                                targetFormat = job.targetFormat,
                                originalSizeBytes = job.originalSizeBytes,
                                outputSizeBytes = 0L,
                                status = "FAILED",
                                failReason = reason,
                                family = job.resolvedFamily(),
                                sourceUri = job.sourceUri,
                                settingsSummary = ConversionOptionsCodec.decode(job.optionsPayload, job.targetFormat).summarizeForHistory(),
                                optionsPayload = job.optionsPayload
                            )
                        }
                    }
                }
                val sevenDaysAgo = System.currentTimeMillis() - (7L * 24L * 3600L * 1000L)
                jobDao.pruneOldCompleted(sevenDaysAgo)
            } catch (_: Exception) {}
        }
    }

    suspend fun enqueueBatch(requests: List<BatchConversionRequest>): String {
        val batchId = "batch_${UUID.randomUUID().toString().take(12)}"
        val now = System.currentTimeMillis()
        val settings = settingsRepository.getCurrentSettings()

        val entities = requests.mapIndexed { index, req ->
            val destMode = req.options.destinationMode ?: settings.destinationMode
            val customUri = if (destMode == SaveDestinationMode.CUSTOM_FOLDER) {
                req.options.customFolderUriString ?: settings.customFolderUriString
            } else null
            val destLabel = if (destMode == SaveDestinationMode.CUSTOM_FOLDER) {
                req.options.customFolderLabel?.takeIf { it.isNotBlank() } ?: settings.customFolderLabel
            } else {
                SaveDestinationMode.SHIFY_CONVERSATIONS.defaultDisplayPath
            }

            val opts = req.options.copy(
                speedMode = settings.speedMode,
                stripMetadata = req.options.stripMetadata || settings.stripMetadata,
                destinationMode = destMode,
                customFolderUriString = customUri,
                customFolderLabel = destLabel
            )
            ConversionJobEntity(
                jobId = "${batchId}_$index",
                batchId = batchId,
                fileId = req.file.id,
                filename = req.file.fullName,
                sourceUri = req.file.contentUriString,
                sourceFormat = FormatRegistry.normalizeFormatId(req.file.extension),
                targetFormat = FormatRegistry.normalizeFormatId(opts.targetFormat),
                family = req.file.family.name,
                originalSizeBytes = req.file.sizeBytes,
                optionsPayload = ConversionOptionsCodec.encode(opts),
                state = JobStatus.QUEUED.name,
                progress = 0f,
                stepDescription = "Queued for conversion",
                destinationLabel = destLabel,
                createdAtMillis = now + index,
                updatedAtMillis = now
            )
        }

        jobDao.insertAll(entities)
        scheduleWorker(batchId)
        return batchId
    }

    suspend fun retryFromHistory(historyId: Long): String? = withContext(Dispatchers.IO) {
        val entity = historyRepository.getEntityById(historyId) ?: return@withContext null
        val srcUriString = entity.sourceUri ?: return@withContext null
        val uri = try {
            Uri.parse(srcUriString)
        } catch (_: Exception) {
            return@withContext null
        }
        val inspected = FileMetadataExtractor.extractMetadata(appContext, uri)
        if (!inspected.isSupportedInput) {
            return@withContext null
        }
        val options = if (!entity.optionsPayload.isNullOrBlank()) {
            ConversionOptionsCodec.decode(entity.optionsPayload, entity.targetFormat)
        } else {
            val defaults = settingsRepository.getCurrentSettings()
            ConversionOptions(
                targetFormat = entity.targetFormat,
                qualityPercent = defaults.defaultQuality,
                destinationMode = defaults.destinationMode,
                customFolderUriString = defaults.customFolderUriString,
                customFolderLabel = defaults.customFolderLabel
            )
        }
        enqueueBatch(listOf(BatchConversionRequest(inspected, options)))
    }

    suspend fun retryBatchJobs(batchId: String, jobId: String? = null) {
        cancelledBatches.remove(batchId)
        val now = System.currentTimeMillis()
        val jobs = jobDao.getBatch(batchId)
        val targets = if (jobId != null) {
            jobs.filter { it.jobId == jobId && it.state != JobStatus.DONE.name }
        } else {
            jobs.filter { it.state == JobStatus.FAILED.name || it.state == JobStatus.CANCELLED.name }
        }
        if (targets.isEmpty()) return

        targets.forEach {
            jobDao.resetForRetry(it.jobId, now)
        }
        scheduleWorker(batchId)
    }

    fun observeBatch(batchId: String): Flow<BatchProgressSnapshot> {
        return jobDao.observeBatch(batchId).map { jobs ->
            val completed = jobs.count { it.state == JobStatus.DONE.name }
            val failed = jobs.count { it.state == JobStatus.FAILED.name }
            val cancelled = jobs.count { it.state == JobStatus.CANCELLED.name }
            val remaining = jobs.count { it.state == JobStatus.QUEUED.name || it.state == JobStatus.RUNNING.name }

            val active = jobs.firstOrNull { it.state == JobStatus.RUNNING.name }
                ?: jobs.firstOrNull { it.state == JobStatus.QUEUED.name }
                ?: jobs.lastOrNull()

            val totalFraction = if (jobs.isEmpty()) {
                0f
            } else {
                jobs.sumOf { job ->
                    when (JobStatus.fromString(job.state)) {
                        JobStatus.DONE -> 1.0
                        JobStatus.RUNNING -> job.progress.toDouble().coerceIn(0.0, 1.0)
                        JobStatus.FAILED, JobStatus.CANCELLED -> 1.0
                        JobStatus.QUEUED -> 0.0
                    }
                }.toFloat() / jobs.size.toFloat()
            }

            BatchProgressSnapshot(
                batchId = batchId,
                jobs = jobs,
                overallProgressPercent = (totalFraction * 100f).toInt().coerceIn(0, 100),
                activeJob = active,
                completedCount = completed,
                failedCount = failed,
                cancelledCount = cancelled,
                runningOrQueuedCount = remaining
            )
        }
    }

    fun cancelBatch(batchId: String) {
        cancelledBatches.add(batchId)
        activeBatchJobs[batchId]?.cancel()
        try {
            WorkManager.getInstance(appContext).cancelUniqueWork(workName(batchId))
        } catch (_: Exception) {}
        startupScope.launch {
            jobDao.cancelRemainingInBatch(batchId, System.currentTimeMillis())
        }
    }

    private fun scheduleWorker(batchId: String) {
        val workRequest = OneTimeWorkRequestBuilder<ConversionWorker>()
            .setInputData(workDataOf(ConversionWorker.KEY_BATCH_ID to batchId))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            workName(batchId),
            ExistingWorkPolicy.REPLACE,
            workRequest
        )
    }

    private fun workName(batchId: String) = "shify_batch_$batchId"

    suspend fun processBatchBlocking(
        batchId: String,
        currentJob: Job? = null,
        isStoppedCheck: () -> Boolean = { false },
        destinationDirOverride: File? = null,
        onProgressNotification: suspend (filename: String, percent: Int) -> Unit = { _, _ -> }
    ) = withContext(Dispatchers.IO) {
        if (currentJob != null) {
            activeBatchJobs[batchId] = currentJob
        }
        cancelledBatches.remove(batchId)

        try {
            val settings = settingsRepository.getCurrentSettings()
            val pendingJobs = jobDao.getBatch(batchId)
                .filter { it.state == JobStatus.QUEUED.name || it.state == JobStatus.RUNNING.name }

            for (jobEntity in pendingJobs) {
                if (isStoppedCheck() || cancelledBatches.contains(batchId)) {
                    jobDao.cancelRemainingInBatch(batchId, System.currentTimeMillis())
                    return@withContext
                }

                val options = ConversionOptionsCodec.decode(jobEntity.optionsPayload, jobEntity.targetFormat)
                val fileItem = reconstructFileItem(jobEntity)

                val compatibility = FormatRegistry.checkCompatibility(
                    sourceFormat = jobEntity.sourceFormat,
                    targetFormat = jobEntity.targetFormat,
                    videoCodecId = options.videoCodecId,
                    videoAudioCodecId = options.videoAudioCodecId
                )
                if (!compatibility.isSupported) {
                    val reason = compatibility.unavailableReason ?: "Unsupported conversion combination"
                    jobDao.markFailed(jobEntity.jobId, reason, System.currentTimeMillis())
                    recordHistoryFailure(jobEntity, options, reason)
                    continue
                }

                val destMode = options.destinationMode ?: settings.destinationMode
                val customUri = if (destMode == SaveDestinationMode.CUSTOM_FOLDER) {
                    options.customFolderUriString ?: settings.customFolderUriString
                } else null

                if (destinationDirOverride == null && destMode == SaveDestinationMode.CUSTOM_FOLDER) {
                    when (OutputManager.checkCustomFolderStatus(appContext, customUri)) {
                        FolderPermissionStatus.NOT_SELECTED -> {
                            val reason = "No custom output folder selected"
                            jobDao.markFailed(jobEntity.jobId, reason, System.currentTimeMillis())
                            recordHistoryFailure(jobEntity, options, reason)
                            continue
                        }
                        FolderPermissionStatus.REVOKED -> {
                            val reason = "Custom folder permission revoked — re-select folder"
                            jobDao.markFailed(jobEntity.jobId, reason, System.currentTimeMillis())
                            recordHistoryFailure(jobEntity, options, reason)
                            continue
                        }
                        FolderPermissionStatus.OK -> Unit
                    }
                }

                var lastDbReportMs = 0L
                val jobTerminal = java.util.concurrent.atomic.AtomicBoolean(false)
                jobDao.updateProgress(
                    jobEntity.jobId,
                    JobStatus.RUNNING.name,
                    0.05f,
                    "Starting ${jobEntity.targetFormat}",
                    System.currentTimeMillis()
                )
                onProgressNotification(jobEntity.filename, 5)

                val progressHandler: (Float, String) -> Unit = { frac, step ->
                    val now = System.currentTimeMillis()
                    if (!jobTerminal.get() && (now - lastDbReportMs >= 90L || frac >= 0.99f)) {
                        lastDbReportMs = now
                        startupScope.launch {
                            if (!jobTerminal.get() && !cancelledBatches.contains(batchId)) {
                                jobDao.updateProgress(
                                    jobEntity.jobId,
                                    JobStatus.RUNNING.name,
                                    frac.coerceIn(0.05f, 0.98f),
                                    step,
                                    now
                                )
                            }
                        }
                    }
                }

                try {
                    val outcome = executeSingleConversionInternal(
                        file = fileItem,
                        options = options,
                        destinationMode = destMode,
                        customFolderUriString = customUri,
                        destinationDirOverride = destinationDirOverride,
                        fallbackFile = null,
                        onProgress = progressHandler
                    )
                    jobTerminal.set(true)

                    outcome.fold(
                        onSuccess = { done ->
                            // Ensure output file is verified saved cleanly before marking DONE
                            jobDao.upsert(
                                jobEntity.copy(
                                    state = JobStatus.DONE.name,
                                    progress = 1.0f,
                                    stepDescription = "Completed",
                                    outputPath = done.outputPath,
                                    outputName = done.outputName,
                                    outputSizeBytes = done.outputSizeBytes,
                                    destinationLabel = done.locationLabel,
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                            )

                            historyRepository.recordConversion(
                                filename = jobEntity.filename,
                                sourceFormat = jobEntity.sourceFormat,
                                targetFormat = jobEntity.targetFormat,
                                originalSizeBytes = jobEntity.originalSizeBytes,
                                outputSizeBytes = done.outputSizeBytes,
                                status = "SUCCESS",
                                outputUri = done.outputPath,
                                family = jobEntity.resolvedFamily(),
                                sourceUri = jobEntity.sourceUri,
                                outputFileName = done.outputName,
                                settingsSummary = "${options.summarizeForHistory()} · ${done.locationLabel}",
                                optionsPayload = jobEntity.optionsPayload
                            )
                            onProgressNotification(done.outputName, 100)
                        },
                        onFailure = { err ->
                            val reason = err.message?.takeIf { it.isNotBlank() } ?: "Conversion failed"
                            jobDao.markFailed(jobEntity.jobId, reason, System.currentTimeMillis())
                            recordHistoryFailure(jobEntity, options, reason)
                        }
                    )
                } catch (e: CancellationException) {
                    jobTerminal.set(true)
                    jobDao.cancelRemainingInBatch(batchId, System.currentTimeMillis())
                    historyRepository.recordConversion(
                        filename = jobEntity.filename,
                        sourceFormat = jobEntity.sourceFormat,
                        targetFormat = jobEntity.targetFormat,
                        originalSizeBytes = jobEntity.originalSizeBytes,
                        outputSizeBytes = 0L,
                        status = "CANCELLED",
                        failReason = "Cancelled by user",
                        family = jobEntity.resolvedFamily(),
                        sourceUri = jobEntity.sourceUri,
                        settingsSummary = options.summarizeForHistory(),
                        optionsPayload = jobEntity.optionsPayload
                    )
                    throw e
                }
            }
        } finally {
            activeBatchJobs.remove(batchId)
            cancelledBatches.remove(batchId)
        }
    }

    suspend fun executeSingleConversion(
        file: FileItem,
        options: ConversionOptions,
        destinationDirOverride: File? = null,
        fallbackFile: File? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): Result<InternalConversionDone> {
        val settings = settingsRepository.getCurrentSettings()
        val mode = options.destinationMode ?: settings.destinationMode
        val customUri = if (mode == SaveDestinationMode.CUSTOM_FOLDER) {
            options.customFolderUriString ?: settings.customFolderUriString
        } else null
        return executeSingleConversionInternal(
            file = file,
            options = options,
            destinationMode = mode,
            customFolderUriString = customUri,
            destinationDirOverride = destinationDirOverride,
            fallbackFile = fallbackFile,
            onProgress = onProgress
        )
    }

    data class InternalConversionDone(
        val outputName: String,
        val outputPath: String,
        val outputSizeBytes: Long,
        val locationLabel: String
    )

    private suspend fun executeSingleConversionInternal(
        file: FileItem,
        options: ConversionOptions,
        destinationMode: SaveDestinationMode,
        customFolderUriString: String?,
        destinationDirOverride: File?,
        fallbackFile: File?,
        onProgress: (Float, String) -> Unit
    ): Result<InternalConversionDone> {
        val targetNorm = FormatRegistry.normalizeFormatId(options.targetFormat)
        val compat = FormatRegistry.checkCompatibility(
            sourceFormat = file.extension,
            targetFormat = targetNorm,
            videoCodecId = options.videoCodecId,
            videoAudioCodecId = options.videoAudioCodecId
        )
        if (!compat.isSupported) {
            return Result.failure(IllegalArgumentException(compat.unavailableReason ?: "Unsupported conversion combination"))
        }

        val inputUri = file.contentUriString?.let { Uri.parse(it) }
        return when (compat.engine) {
            EngineKind.IMAGE_BITMAP -> {
                imageEngine.convertImage(
                    inputUri = inputUri,
                    fallbackFile = fallbackFile,
                    options = options,
                    destinationMode = destinationMode,
                    customFolderUriString = customFolderUriString,
                    destinationDirOverride = destinationDirOverride,
                    onProgress = onProgress,
                    outputBaseName = file.name
                ).map { res ->
                    InternalConversionDone(
                        outputName = res.outputName,
                        outputPath = res.outputUriString,
                        outputSizeBytes = res.outputSizeBytes,
                        locationLabel = res.locationLabel
                    )
                }
            }
            EngineKind.FFMPEG_AUDIO, EngineKind.FFMPEG_VIDEO -> {
                ffmpegEngine.convertMedia(
                    file = file,
                    options = options,
                    destinationMode = destinationMode,
                    customFolderUriString = customFolderUriString,
                    destinationDirOverride = destinationDirOverride,
                    fallbackFile = fallbackFile,
                    onProgress = onProgress
                ).map { res ->
                    InternalConversionDone(
                        outputName = res.outputName,
                        outputPath = res.outputUriString,
                        outputSizeBytes = res.outputSizeBytes,
                        locationLabel = res.locationLabel
                    )
                }
            }
            null -> Result.failure(IllegalStateException("No conversion engine registered for target $targetNorm"))
        }
    }

    private suspend fun recordHistoryFailure(
        job: ConversionJobEntity,
        options: ConversionOptions,
        reason: String
    ) {
        historyRepository.recordConversion(
            filename = job.filename,
            sourceFormat = job.sourceFormat,
            targetFormat = job.targetFormat,
            originalSizeBytes = job.originalSizeBytes,
            outputSizeBytes = 0L,
            status = "FAILED",
            failReason = reason,
            family = job.resolvedFamily(),
            sourceUri = job.sourceUri,
            settingsSummary = options.summarizeForHistory(),
            optionsPayload = job.optionsPayload
        )
    }

    private fun reconstructFileItem(entity: ConversionJobEntity): FileItem {
        return com.shify.app.model.FileRegistry.getFileOrNull(entity.fileId) ?: run {
            val base = entity.filename.substringBeforeLast('.')
            val ext = entity.filename.substringAfterLast('.', entity.sourceFormat).lowercase()
            FileItem(
                id = entity.fileId,
                name = base,
                extension = ext,
                sizeBytes = entity.originalSizeBytes,
                family = entity.resolvedFamily(),
                specs = emptyList(),
                contentUriString = entity.sourceUri
            )
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: ConversionManager? = null

        fun getInstance(context: Context): ConversionManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appContext = context.applicationContext
                    val db = ShifyDatabase.getInstance(appContext)
                    val repo = ConversionHistoryRepository(db.conversionHistoryDao())
                    val settingsRepo = SettingsRepository.getInstance(appContext)
                    val imgEngine = ImageConversionEngine(appContext)
                    val ffEngine = FFmpegMediaEngine(appContext)
                    ConversionManager(
                        context = appContext,
                        historyRepository = repo,
                        jobDao = db.conversionJobDao(),
                        settingsRepository = settingsRepo,
                        imageEngine = imgEngine,
                        ffmpegEngine = ffEngine
                    ).also { INSTANCE = it }
                }
            }
        }
    }
}
