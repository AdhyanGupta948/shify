package com.shify.app.engine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.shify.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job

class ConversionWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        const val KEY_BATCH_ID = "BATCH_ID"
        const val CHANNEL_ID = "conversions_channel"
        const val NOTIFICATION_ID = 1001

        fun createNotificationChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Local Conversions",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Offline conversion job progress notifications"
                setShowBadge(false)
            }
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    override suspend fun doWork(): Result {
        val batchId = inputData.getString(KEY_BATCH_ID)
            ?: return Result.failure()

        createNotificationChannel(context)

        try {
            setForeground(createForegroundInfo("Preparing shift...", 0))
        } catch (_: Exception) {
            // Foreground privilege may be deferred on older OS / battery restrictions
        }

        val manager = ConversionManager.getInstance(context)
        val workerJob = currentCoroutineContext().job

        return try {
            manager.processBatchBlocking(
                batchId = batchId,
                currentJob = workerJob,
                isStoppedCheck = { isStopped },
                onProgressNotification = { filename, percent ->
                    try {
                        setForeground(createForegroundInfo(filename, percent))
                    } catch (_: Exception) {}
                }
            )
            Result.success()
        } catch (e: CancellationException) {
            Result.failure()
        } catch (_: Exception) {
            Result.failure()
        }
    }

    private fun createForegroundInfo(filename: String, progress: Int): ForegroundInfo {
        val clamped = progress.coerceIn(0, 100)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("SHIFY · Converting locally")
            .setContentText("$filename ($clamped%)")
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, clamped, clamped == 0)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }
}
