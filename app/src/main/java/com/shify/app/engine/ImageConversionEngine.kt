package com.shify.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.shify.app.data.format.ConversionOptions
import com.shify.app.data.format.FormatDetector
import com.shify.app.data.format.FormatRegistry
import com.shify.app.data.format.MediaPreviewLoader
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.storage.FolderPermissionStatus
import com.shify.app.data.storage.OutputManager
import kotlinx.coroutines.ensureActive
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

data class ImageConversionResult(
    val outputUriString: String,
    val outputName: String,
    val outputSizeBytes: Long,
    val outputFormat: String,
    val locationLabel: String,
    val width: Int,
    val height: Int
)

class ImageConversionEngine(context: Context) {

    private val appContext: Context = context.applicationContext

    private val PRESERVED_EXIF_TAGS = listOf(
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_FLASH,
        ExifInterface.TAG_ARTIST,
        ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF
    )

    suspend fun convertImage(
        inputUri: Uri?,
        fallbackFile: File? = null,
        options: ConversionOptions,
        destinationMode: SaveDestinationMode = options.destinationMode ?: SaveDestinationMode.SHIFY_CONVERSATIONS,
        customFolderUriString: String? = options.customFolderUriString,
        destinationDirOverride: File? = null,
        onProgress: (Float, String) -> Unit = { _, _ -> },
        outputBaseName: String? = null
    ): Result<ImageConversionResult> {
        val targetNorm = FormatRegistry.normalizeFormatId(options.targetFormat)
        val spec = FormatRegistry.getFormatSpec(targetNorm)
        if (spec == null || targetNorm !in setOf("JPG", "PNG", "WEBP", "BMP")) {
            return Result.failure(IllegalArgumentException("Unsupported image target format: ${options.targetFormat}"))
        }
        val normalizedExt = spec.canonicalExtension

        if (destinationDirOverride == null && destinationMode == SaveDestinationMode.CUSTOM_FOLDER) {
            when (OutputManager.checkCustomFolderStatus(appContext, customFolderUriString)) {
                FolderPermissionStatus.NOT_SELECTED ->
                    return Result.failure(IllegalStateException("No custom folder selected"))
                FolderPermissionStatus.REVOKED ->
                    return Result.failure(IllegalStateException("Custom folder permission revoked — re-select folder"))
                FolderPermissionStatus.OK -> Unit
            }
        }

        var tempFile: File? = null
        try {
            coroutineContext.ensureActive()
            onProgress(0.08f, "Analyzing image stream")

            fun openStream(): InputStream? {
                return when {
                    fallbackFile != null && fallbackFile.exists() -> FileInputStream(fallbackFile)
                    inputUri != null && inputUri.scheme.equals("file", ignoreCase = true) && inputUri.path != null -> {
                        File(inputUri.path!!).takeIf { it.exists() }?.let { FileInputStream(it) }
                    }
                    inputUri != null -> appContext.contentResolver.openInputStream(inputUri)
                    else -> null
                }
            }

            // 1. Measure dimensions cleanly with inJustDecodeBounds
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val probeStream = openStream()
                ?: return Result.failure(IllegalStateException("Cannot open input stream for image"))
            probeStream.use { BitmapFactory.decodeStream(it, null, bounds) }

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return Result.failure(IllegalStateException("Corrupt header: unreadable image dimensions"))
            }

            // Pre-flight storage check
            val maxEdgeTarget = options.resizeMaxEdgePx ?: maxOf(bounds.outWidth, bounds.outHeight)
            val estRatio = (minOf(maxEdgeTarget, maxOf(bounds.outWidth, bounds.outHeight)).toDouble() /
                maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)).let { it * it }
            val estimatedOut = if (targetNorm == "BMP") {
                (bounds.outWidth.toLong() * bounds.outHeight.toLong() * 3L * estRatio).toLong().coerceAtLeast(4096L)
            } else {
                (bounds.outWidth.toLong() * bounds.outHeight.toLong() * 2L * estRatio).toLong().coerceAtLeast(4096L)
            }
            if (!OutputManager.hasEnoughStorage(appContext, estimatedOut)) {
                return Result.failure(IllegalStateException("Not enough storage space for output image"))
            }

            // 2. Read EXIF orientation & metadata tags before decode
            var sourceOrientation = ExifInterface.ORIENTATION_NORMAL
            val capturedTags = mutableMapOf<String, String>()
            if (targetNorm in setOf("JPG", "PNG", "WEBP")) {
                try {
                    openStream()?.use { exifStream ->
                        val exif = ExifInterface(exifStream)
                        sourceOrientation = exif.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        )
                        if (!options.stripMetadata) {
                            PRESERVED_EXIF_TAGS.forEach { tag ->
                                exif.getAttribute(tag)?.takeIf { it.isNotBlank() }?.let { value ->
                                    capturedTags[tag] = value
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Stream may lack EXIF
                }
            }

            coroutineContext.ensureActive()
            onProgress(0.25f, "Decoding image frames")

            // 3. Calculate OOM-safe inSampleSize respecting resize preset + heap headroom
            val maxSafeDim = options.resizeMaxEdgePx?.coerceAtLeast(512) ?: 4096
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sampleSize * 2) >= maxSafeDim) {
                sampleSize *= 2
            }
            while (((bounds.outWidth / sampleSize).toLong() * (bounds.outHeight / sampleSize).toLong() * 4L) > 64L * 1024L * 1024L) {
                sampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            val decodeStream = openStream()
                ?: return Result.failure(IllegalStateException("Cannot reopen input stream"))
            val rawDecoded = decodeStream.use { BitmapFactory.decodeStream(it, null, decodeOptions) }
                ?: return Result.failure(IllegalStateException("Image decoding failed: file may be corrupted"))

            coroutineContext.ensureActive()
            onProgress(0.45f, "Orienting & resizing")

            var orientedBitmap: Bitmap = MediaPreviewLoader.applyExifOrientation(rawDecoded, sourceOrientation)
            var resizedBitmap: Bitmap = orientedBitmap
            var finalBitmap: Bitmap = orientedBitmap

            val outWidth: Int
            val outHeight: Int

            try {
                // 4. Exact aspect-ratio preserving resize if requested
                val targetMaxEdge = options.resizeMaxEdgePx
                if (targetMaxEdge != null && maxOf(orientedBitmap.width, orientedBitmap.height) > targetMaxEdge) {
                    val scale = targetMaxEdge.toDouble() / maxOf(orientedBitmap.width, orientedBitmap.height).toDouble()
                    val dstW = (orientedBitmap.width * scale).roundToInt().coerceAtLeast(1)
                    val dstH = (orientedBitmap.height * scale).roundToInt().coerceAtLeast(1)
                    resizedBitmap = Bitmap.createScaledBitmap(orientedBitmap, dstW, dstH, true)
                }

                coroutineContext.ensureActive()
                onProgress(0.62f, "Processing color space")

                // 5. Flatten alpha cleanly on solid white when target does not support transparency (JPG, BMP)
                finalBitmap = if (!spec.supportsAlpha && (resizedBitmap.hasAlpha() || resizedBitmap.config == Bitmap.Config.ARGB_8888)) {
                    val opaqueBitmap = Bitmap.createBitmap(
                        resizedBitmap.width,
                        resizedBitmap.height,
                        Bitmap.Config.ARGB_8888
                    )
                    val canvas = Canvas(opaqueBitmap)
                    canvas.drawColor(Color.WHITE)
                    canvas.drawBitmap(resizedBitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                    opaqueBitmap
                } else {
                    resizedBitmap
                }

                outWidth = finalBitmap.width
                outHeight = finalBitmap.height

                coroutineContext.ensureActive()
                onProgress(0.78f, "Encoding $targetNorm")

                val createdTemp = OutputManager.createTempFile(appContext, normalizedExt)
                tempFile = createdTemp

                if (targetNorm == "BMP") {
                    BufferedOutputStream(FileOutputStream(createdTemp), 32_768).use { outStream ->
                        encodeBitmapToBmp(finalBitmap, outStream)
                        outStream.flush()
                    }
                } else {
                    val compressFormat: Bitmap.CompressFormat = when (targetNorm) {
                        "PNG" -> Bitmap.CompressFormat.PNG
                        "JPG" -> Bitmap.CompressFormat.JPEG
                        "WEBP" -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                if (options.qualityPercent >= 100) Bitmap.CompressFormat.WEBP_LOSSLESS
                                else Bitmap.CompressFormat.WEBP_LOSSY
                            } else {
                                @Suppress("DEPRECATION")
                                Bitmap.CompressFormat.WEBP
                            }
                        }
                        else -> Bitmap.CompressFormat.JPEG
                    }
                    val qualityParam = options.qualityPercent.coerceIn(1, 100)
                    BufferedOutputStream(FileOutputStream(createdTemp), 32_768).use { outStream ->
                        val compressed = finalBitmap.compress(compressFormat, qualityParam, outStream)
                        if (!compressed) {
                            createdTemp.delete()
                            return Result.failure(IllegalStateException("Failed to encode $targetNorm output"))
                        }
                        outStream.flush()
                    }
                }
            } finally {
                if (finalBitmap !== resizedBitmap && !finalBitmap.isRecycled) finalBitmap.recycle()
                if (resizedBitmap !== orientedBitmap && !resizedBitmap.isRecycled) resizedBitmap.recycle()
                if (!orientedBitmap.isRecycled) orientedBitmap.recycle()
            }

            coroutineContext.ensureActive()

            val generatedTemp = tempFile
                ?: return Result.failure(IllegalStateException("Temporary output file missing"))

            // 6. Write preserved EXIF tags if applicable & not stripped
            if (!options.stripMetadata && capturedTags.isNotEmpty() && targetNorm in setOf("JPG", "PNG", "WEBP")) {
                try {
                    val outExif = ExifInterface(generatedTemp.absolutePath)
                    capturedTags.forEach { (tag, value) ->
                        outExif.setAttribute(tag, value)
                    }
                    outExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                    outExif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, outWidth.toString())
                    outExif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, outHeight.toString())
                    outExif.saveAttributes()
                } catch (_: Exception) {}
            }

            coroutineContext.ensureActive()
            onProgress(0.90f, "Validating output file")

            // 7. Validate generated output (non-empty + magic bytes + decodable dimensions)
            if (!generatedTemp.exists() || generatedTemp.length() <= 0L) {
                generatedTemp.delete()
                return Result.failure(IllegalStateException("Generated output file is empty"))
            }

            val detected = FileInputStream(generatedTemp).use { stream ->
                FormatDetector.detectFromStream(stream, normalizedExt)
            }
            if (detected.format != targetNorm) {
                generatedTemp.delete()
                return Result.failure(
                    IllegalStateException("Output validation failed: expected $targetNorm but got ${detected.format}")
                )
            }

            val verifyBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            FileInputStream(generatedTemp).use { BitmapFactory.decodeStream(it, null, verifyBounds) }
            if (verifyBounds.outWidth != outWidth || verifyBounds.outHeight != outHeight) {
                generatedTemp.delete()
                return Result.failure(IllegalStateException("Output image integrity verification failed"))
            }

            // 8. Save into configured MediaStore / SAF destination as `shify_converted_<name>.<ext>`
            onProgress(0.95f, "Saving to destination")
            val originalBase = options.customOutputBaseName?.takeIf { it.isNotBlank() }
                ?: outputBaseName?.takeIf { it.isNotBlank() }
                ?: fallbackFile?.name?.substringBeforeLast('.')
                ?: inputUri?.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                ?: "file_${System.currentTimeMillis()}"

            val savedResult = OutputManager.finalizeTempOutput(
                context = appContext,
                validatedTempFile = generatedTemp,
                originalBaseName = originalBase,
                targetFormat = targetNorm,
                destinationMode = destinationMode,
                customFolderUriString = customFolderUriString,
                destinationDirOverride = destinationDirOverride
            )
            tempFile = null

            return savedResult.fold(
                onSuccess = { saved ->
                    onProgress(1.00f, "Completed")
                    Result.success(
                        ImageConversionResult(
                            outputUriString = saved.uriString,
                            outputName = saved.displayName,
                            outputSizeBytes = saved.sizeBytes,
                            outputFormat = targetNorm,
                            locationLabel = saved.locationLabel,
                            width = outWidth,
                            height = outHeight
                        )
                    )
                },
                onFailure = { err ->
                    generatedTemp.delete()
                    Result.failure(err)
                }
            )
        } catch (e: CancellationException) {
            tempFile?.delete()
            throw e
        } catch (e: OutOfMemoryError) {
            tempFile?.delete()
            return Result.failure(IllegalStateException("Insufficient memory to process image", e))
        } catch (e: Exception) {
            tempFile?.delete()
            return Result.failure(e)
        } finally {
            tempFile?.let { if (it.exists()) it.delete() }
        }
    }

    /**
     * Pure Kotlin streaming 24-bit uncompressed BI_RGB BMP encoder.
     */
    internal fun encodeBitmapToBmp(bitmap: Bitmap, out: OutputStream) {
        val width = bitmap.width
        val height = bitmap.height
        val rowDataSize = width * 3
        val rowPadding = (4 - (rowDataSize % 4)) % 4
        val paddedRowSize = rowDataSize + rowPadding
        val pixelArraySize = paddedRowSize * height
        val fileSize = 54 + pixelArraySize

        val header = ByteBuffer.allocate(54).order(ByteOrder.LITTLE_ENDIAN).apply {
            put('B'.code.toByte())
            put('M'.code.toByte())
            putInt(fileSize)
            putShort(0)
            putShort(0)
            putInt(54)

            putInt(40)
            putInt(width)
            putInt(height)
            putShort(1)
            putShort(24)
            putInt(0)
            putInt(pixelArraySize)
            putInt(2835)
            putInt(2835)
            putInt(0)
            putInt(0)
        }
        out.write(header.array())

        val rowPixels = IntArray(width)
        val rowBytes = ByteArray(paddedRowSize)
        for (y in (height - 1) downTo 0) {
            bitmap.getPixels(rowPixels, 0, width, 0, y, width, 1)
            var outIdx = 0
            for (x in 0 until width) {
                val px = rowPixels[x]
                rowBytes[outIdx++] = (px and 0xFF).toByte()
                rowBytes[outIdx++] = ((px shr 8) and 0xFF).toByte()
                rowBytes[outIdx++] = ((px shr 16) and 0xFF).toByte()
            }
            for (p in 0 until rowPadding) {
                rowBytes[outIdx++] = 0
            }
            out.write(rowBytes)
        }
    }
}
