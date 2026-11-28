package com.shify.app.data.format

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.shify.app.model.FileFamily
import com.shify.app.model.FileItem
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs

data class FilePreviewResult(
    val bitmap: Bitmap? = null,
    val waveformBars: List<Float>? = null
)

object MediaPreviewLoader {

    suspend fun loadPreview(context: Context, file: FileItem, targetMaxPx: Int = 540): FilePreviewResult {
        val uriString = file.contentUriString ?: return FilePreviewResult()
        val uri = try {
            Uri.parse(uriString)
        } catch (_: Exception) {
            return FilePreviewResult()
        }

        return when (file.family) {
            FileFamily.IMAGE -> {
                FilePreviewResult(bitmap = loadSampledImageBitmap(context, uri, targetMaxPx))
            }
            FileFamily.VIDEO -> {
                FilePreviewResult(bitmap = loadVideoThumbnail(context, uri, targetMaxPx))
            }
            FileFamily.AUDIO -> {
                FilePreviewResult(waveformBars = sampleAudioEnvelope(context, uri))
            }
        }
    }

    private fun loadSampledImageBitmap(context: Context, uri: Uri, targetMaxPx: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStreamForUri(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > targetMaxPx * 2) {
                sample *= 2
            }

            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = openStreamForUri(context, uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return null

            val orientation = try {
                openStreamForUri(context, uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
                    ?: ExifInterface.ORIENTATION_NORMAL
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            applyExifOrientation(decoded, orientation)
        } catch (_: Exception) {
            null
        }
    }

    private fun loadVideoThumbnail(context: Context, uri: Uri, targetMaxPx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            if (uri.scheme.equals("file", ignoreCase = true) && uri.path != null) {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(context, uri)
            }
            val frame = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    -1L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    targetMaxPx,
                    targetMaxPx
                )
            } else {
                retriever.frameAtTime
            }
            frame
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {}
        }
    }

    /**
     * Reads packet energy across the audio stream via MediaExtractor to produce genuine visual envelope bars.
     */
    private fun sampleAudioEnvelope(context: Context, uri: Uri): List<Float>? {
        val extractor = MediaExtractor()
        return try {
            if (uri.scheme.equals("file", ignoreCase = true) && uri.path != null) {
                extractor.setDataSource(uri.path!!)
            } else {
                extractor.setDataSource(context, uri, null)
            }
            var audioTrackIndex = -1
            var durationUs = 0L
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    durationUs = if (format.containsKey(android.media.MediaFormat.KEY_DURATION)) {
                        format.getLong(android.media.MediaFormat.KEY_DURATION)
                    } else 0L
                    break
                }
            }
            if (audioTrackIndex == -1) return null
            extractor.selectTrack(audioTrackIndex)

            val barCount = 16
            val buf = ByteBuffer.allocate(8192)
            val energies = FloatArray(barCount)

            if (durationUs > 0L) {
                for (i in 0 until barCount) {
                    val seekUs = (durationUs * (i + 0.5) / barCount).toLong()
                    extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    buf.clear()
                    val size = extractor.readSampleData(buf, 0)
                    if (size > 0) {
                        energies[i] = byteSliceEnergy(buf, size)
                    } else {
                        energies[i] = 0.25f
                    }
                }
            } else {
                for (i in 0 until barCount) {
                    buf.clear()
                    val size = extractor.readSampleData(buf, 0)
                    energies[i] = if (size > 0) byteSliceEnergy(buf, size) else 0.25f
                    if (!extractor.advance()) break
                }
            }

            val maxVal = energies.maxOrNull()?.coerceAtLeast(0.01f) ?: 1f
            energies.map { (it / maxVal).coerceIn(0.18f, 1.0f) }
        } catch (_: Exception) {
            null
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {}
        }
    }

    private fun byteSliceEnergy(buf: ByteBuffer, count: Int): Float {
        var sum = 0L
        val limit = minOf(count, buf.capacity())
        for (i in 0 until limit) {
            sum += abs(buf.get(i).toInt())
        }
        return if (limit > 0) sum.toFloat() / (limit * 128f) else 0.2f
    }

    private fun openStreamForUri(context: Context, uri: Uri) =
        if (uri.scheme.equals("file", ignoreCase = true) && uri.path != null) {
            File(uri.path!!).takeIf { it.exists() }?.inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
        }

    internal fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return try {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) {
                bitmap.recycle()
            }
            rotated
        } catch (_: OutOfMemoryError) {
            bitmap
        }
    }
}
