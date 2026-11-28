package com.shify.app.data.storage

import android.Manifest
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.shify.app.BuildConfig
import com.shify.app.data.format.FormatRegistry
import com.shify.app.data.settings.OutputNaming
import com.shify.app.data.settings.SaveDestinationMode
import com.shify.app.data.settings.SettingsRepository
import com.shify.app.model.FileFamily
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

enum class FolderPermissionStatus {
    OK,
    REVOKED,
    NOT_SELECTED
}

data class StorageStats(
    val outputFileCount: Int,
    val outputBytes: Long,
    val tempCacheBytes: Long,
    val freeDeviceBytes: Long
)

data class SavedOutput(
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val locationLabel: String
)

object OutputManager {

    private val FILE_PROVIDER_AUTHORITY: String
        get() = "${BuildConfig.APPLICATION_ID}.fileprovider"
    const val SHIFY_CONVERSATIONS_FOLDER = "SHIFY Conversations"

    fun getOutputDirectory(context: Context): File {
        val dir = File(context.filesDir, "shifted")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * Resolves a unique non-colliding file inside a local directory following:
     * `shify_converted_originalfilename.ext`, appending ` (1)`, ` (2)` on collisions.
     */
    fun getUniqueOutputFile(
        directory: File,
        originalBaseName: String,
        extension: String
    ): File {
        val cleanOrig = sanitizeFileSegment(originalBaseName, "file")
        val base = sanitizeFileSegment(OutputNaming.buildBaseName(cleanOrig), "${OutputNaming.PREFIX}file")
        val cleanExt = sanitizeFileSegment(extension, "bin").lowercase()
        val canonicalDir = directory.canonicalFile
        if (!canonicalDir.exists()) canonicalDir.mkdirs()

        var candidate = File(canonicalDir, "$base.$cleanExt")
        var counter = 1
        while (candidate.exists()) {
            candidate = File(canonicalDir, "$base ($counter).$cleanExt")
            counter++
        }
        val canonicalCandidate = candidate.canonicalFile
        if (!canonicalCandidate.path.startsWith(canonicalDir.path + File.separator)) {
            throw SecurityException("Invalid output path outside target directory")
        }
        return candidate
    }

    /**
     * Picks the next unique filename given a set of already-existing filenames (case-insensitive).
     */
    internal fun pickNonCollidingName(
        baseName: String,
        extension: String,
        existingNames: Collection<String>
    ): String {
        val cleanBase = sanitizeFileSegment(baseName, "${OutputNaming.PREFIX}file")
        val cleanExt = sanitizeFileSegment(extension, "bin").lowercase()
        val existingLower = existingNames.mapTo(HashSet()) { it.lowercase() }

        val primary = "$cleanBase.$cleanExt"
        if (!existingLower.contains(primary.lowercase())) {
            return primary
        }
        var counter = 1
        while (true) {
            val candidate = "$cleanBase ($counter).$cleanExt"
            if (!existingLower.contains(candidate.lowercase())) {
                return candidate
            }
            counter++
        }
    }

    fun checkCustomFolderStatus(context: Context, treeUriString: String?): FolderPermissionStatus {
        if (treeUriString.isNullOrBlank()) return FolderPermissionStatus.NOT_SELECTED
        val uri = try {
            Uri.parse(treeUriString)
        } catch (_: Exception) {
            return FolderPermissionStatus.REVOKED
        }

        val hasPersistedGrant = try {
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        } catch (_: Exception) {
            false
        }
        val hasCallingGrant = try {
            context.checkCallingOrSelfUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) ==
                PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }

        val docWritable = try {
            val doc = DocumentFile.fromTreeUri(context, uri)
            doc != null && doc.exists() && doc.canWrite()
        } catch (_: Exception) {
            false
        }

        return if (docWritable && (hasPersistedGrant || hasCallingGrant)) {
            FolderPermissionStatus.OK
        } else {
            FolderPermissionStatus.REVOKED
        }
    }

    /**
     * Unified output finalization helper shared by every conversion engine.
     * Writes and validates the temp file into DCIM/SHIFY Conversations (default),
     * a custom SAF folder, or an explicit directory override for isolated unit tests.
     */
    fun finalizeTempOutput(
        context: Context,
        validatedTempFile: File,
        originalBaseName: String,
        targetFormat: String,
        destinationMode: SaveDestinationMode = SaveDestinationMode.SHIFY_CONVERSATIONS,
        customFolderUriString: String? = null,
        destinationDirOverride: File? = null
    ): Result<SavedOutput> {
        if (!validatedTempFile.exists() || validatedTempFile.length() <= 0L) {
            return Result.failure(IllegalStateException("Generated output file is empty"))
        }
        if (destinationDirOverride != null) {
            val cleanExt = FormatRegistry.getCanonicalExtension(targetFormat)
            val finalFile = getUniqueOutputFile(destinationDirOverride, originalBaseName, cleanExt)
            return if (atomicMove(validatedTempFile, finalFile) && finalFile.exists() && finalFile.length() > 0L) {
                Result.success(
                    SavedOutput(
                        uriString = finalFile.absolutePath,
                        displayName = finalFile.name,
                        sizeBytes = finalFile.length(),
                        locationLabel = destinationDirOverride.name
                    )
                )
            } else {
                Result.failure(IllegalStateException("Failed to finalize output file"))
            }
        }
        return saveToConfiguredDestination(
            context = context,
            validatedSourceFile = validatedTempFile,
            originalBaseName = originalBaseName,
            targetFormat = targetFormat,
            destinationMode = destinationMode,
            customFolderUriString = customFolderUriString
        ).also { res ->
            if (res.isSuccess && validatedTempFile.exists()) {
                validatedTempFile.delete()
            }
        }
    }

    /**
     * Saves a pre-validated temporary converted file to either:
     * - `DCIM/SHIFY Conversations` (Images & Video) / `Music/SHIFY Conversations` (Audio on scoped storage Q+), or
     * - The user's selected Custom SAF Folder.
     *
     * Verifies saved output existence and non-zero size before returning success.
     */
    fun saveToConfiguredDestination(
        context: Context,
        validatedSourceFile: File,
        originalBaseName: String,
        targetFormat: String,
        destinationMode: SaveDestinationMode,
        customFolderUriString: String?
    ): Result<SavedOutput> {
        if (!validatedSourceFile.exists() || validatedSourceFile.length() <= 0L) {
            return Result.failure(IllegalStateException("Converted output source missing or empty"))
        }

        val cleanOrig = sanitizeFileSegment(originalBaseName, "file")
        val canonicalBase = sanitizeFileSegment(
            OutputNaming.buildBaseName(cleanOrig),
            "${OutputNaming.PREFIX}file"
        )
        val cleanExt = FormatRegistry.getCanonicalExtension(targetFormat)
        val mimeType = FormatRegistry.getMimeType(targetFormat)

        return when (destinationMode) {
            SaveDestinationMode.CUSTOM_FOLDER -> {
                saveToCustomSafTree(
                    context = context,
                    sourceFile = validatedSourceFile,
                    canonicalBase = canonicalBase,
                    extension = cleanExt,
                    mimeType = mimeType,
                    treeUriString = customFolderUriString
                )
            }
            SaveDestinationMode.SHIFY_CONVERSATIONS -> {
                saveToDefaultShifyConversations(
                    context = context,
                    sourceFile = validatedSourceFile,
                    canonicalBase = canonicalBase,
                    extension = cleanExt,
                    targetFormat = targetFormat,
                    mimeType = mimeType
                )
            }
        }
    }

    private fun saveToCustomSafTree(
        context: Context,
        sourceFile: File,
        canonicalBase: String,
        extension: String,
        mimeType: String,
        treeUriString: String?
    ): Result<SavedOutput> {
        when (checkCustomFolderStatus(context, treeUriString)) {
            FolderPermissionStatus.NOT_SELECTED -> {
                return Result.failure(IllegalStateException("No custom folder selected"))
            }
            FolderPermissionStatus.REVOKED -> {
                return Result.failure(IllegalStateException("Custom folder permission revoked — re-select folder"))
            }
            FolderPermissionStatus.OK -> Unit
        }

        val treeUri = Uri.parse(treeUriString!!)
        val dir = DocumentFile.fromTreeUri(context, treeUri)
            ?: return Result.failure(IllegalStateException("Unable to access selected output folder"))

        val existingNames = try {
            dir.listFiles().mapNotNull { it.name }
        } catch (_: Exception) {
            emptyList()
        }
        val uniqueName = pickNonCollidingName(canonicalBase, extension, existingNames)

        val created = try {
            dir.createFile(mimeType, uniqueName)
        } catch (e: Exception) {
            return Result.failure(IllegalStateException("Failed to create file in custom folder: ${e.message}", e))
        } ?: return Result.failure(IllegalStateException("Could not create output file in custom folder"))

        return try {
            val outStream = context.contentResolver.openOutputStream(created.uri, "w")
                ?: throw IllegalStateException("Cannot open write stream in custom folder")
            outStream.use { dest ->
                FileInputStream(sourceFile).use { src ->
                    src.copyTo(dest)
                    dest.flush()
                }
            }
            val writtenSize = verifyWrittenUriSize(context, created.uri)
            if (writtenSize <= 0L) {
                created.delete()
                return Result.failure(IllegalStateException("Saved custom folder file is empty or unreadable"))
            }
            val actualName = queryDisplayName(context, created.uri) ?: created.name ?: uniqueName
            val label = SettingsRepository.formatTreeUriLabel(context, treeUri)
            Result.success(
                SavedOutput(
                    uriString = created.uri.toString(),
                    displayName = actualName,
                    sizeBytes = writtenSize,
                    locationLabel = label
                )
            )
        } catch (e: Exception) {
            try {
                created.delete()
            } catch (_: Exception) {}
            Result.failure(IllegalStateException(e.message ?: "Failed saving to custom folder", e))
        }
    }

    private fun saveToDefaultShifyConversations(
        context: Context,
        sourceFile: File,
        canonicalBase: String,
        extension: String,
        targetFormat: String,
        mimeType: String
    ): Result<SavedOutput> {
        val family = FormatRegistry.getFamily(targetFormat) ?: FileFamily.IMAGE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val (collectionUri, relativePath) = when (family) {
                FileFamily.IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                    "${Environment.DIRECTORY_DCIM}/$SHIFY_CONVERSATIONS_FOLDER"
                FileFamily.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                    "${Environment.DIRECTORY_DCIM}/$SHIFY_CONVERSATIONS_FOLDER"
                FileFamily.AUDIO -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to
                    "${Environment.DIRECTORY_MUSIC}/$SHIFY_CONVERSATIONS_FOLDER"
            }

            val resolver = context.contentResolver
            val existingNames = queryExistingMediaStoreNames(resolver, collectionUri, canonicalBase, extension, relativePath)
            val uniqueName = pickNonCollidingName(canonicalBase, extension, existingNames)

            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val uri = try {
                resolver.insert(collectionUri, contentValues)
            } catch (e: Exception) {
                return Result.failure(IllegalStateException("Storage insert failed: ${e.message}", e))
            } ?: return Result.failure(IllegalStateException("Unable to create file in $relativePath"))

            return try {
                val outStream = resolver.openOutputStream(uri, "w")
                    ?: throw IllegalStateException("Cannot open MediaStore output stream")
                outStream.use { dest ->
                    FileInputStream(sourceFile).use { src ->
                        src.copyTo(dest)
                        dest.flush()
                    }
                }

                val clearPending = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, clearPending, null, null)

                val verifiedSize = verifyWrittenUriSize(context, uri)
                if (verifiedSize <= 0L) {
                    resolver.delete(uri, null, null)
                    return Result.failure(IllegalStateException("Output validation failed after writing to $relativePath"))
                }
                val verifiedName = queryDisplayName(context, uri) ?: uniqueName
                Result.success(
                    SavedOutput(
                        uriString = uri.toString(),
                        displayName = verifiedName,
                        sizeBytes = verifiedSize,
                        locationLabel = relativePath
                    )
                )
            } catch (e: Exception) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Exception) {}
                Result.failure(IllegalStateException("Failed saving to $relativePath: ${e.message}", e))
            }
        } else {
            // Android 8.0-8.1 (API 26-28) legacy storage support with clean fallback
            val rootDirType = if (family == FileFamily.AUDIO) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_DCIM
            val relLabel = "$rootDirType/$SHIFY_CONVERSATIONS_FOLDER"
            val canWriteLegacyPublic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED

            val targetDir = if (canWriteLegacyPublic) {
                @Suppress("DEPRECATION")
                File(Environment.getExternalStoragePublicDirectory(rootDirType), SHIFY_CONVERSATIONS_FOLDER)
            } else {
                File(context.getExternalFilesDir(rootDirType) ?: getOutputDirectory(context), SHIFY_CONVERSATIONS_FOLDER)
            }
            if (!targetDir.exists()) targetDir.mkdirs()

            val uniqueName = pickNonCollidingName(
                canonicalBase,
                extension,
                targetDir.list()?.toList() ?: emptyList()
            )
            val destFile = File(targetDir, uniqueName)
            return try {
                FileInputStream(sourceFile).use { src ->
                    FileOutputStream(destFile).use { dst ->
                        src.copyTo(dst)
                        dst.flush()
                    }
                }
                if (!destFile.exists() || destFile.length() <= 0L) {
                    destFile.delete()
                    return Result.failure(IllegalStateException("Saved file verification failed"))
                }
                if (canWriteLegacyPublic) {
                    MediaScannerConnection.scanFile(context, arrayOf(destFile.absolutePath), arrayOf(mimeType), null)
                }
                val shareUri = try {
                    getShareableUri(context, destFile).toString()
                } catch (_: Exception) {
                    destFile.absolutePath
                }
                Result.success(
                    SavedOutput(
                        uriString = shareUri,
                        displayName = destFile.name,
                        sizeBytes = destFile.length(),
                        locationLabel = relLabel
                    )
                )
            } catch (e: Exception) {
                destFile.delete()
                Result.failure(IllegalStateException("Failed to save converted file: ${e.message}", e))
            }
        }
    }

    private fun queryExistingMediaStoreNames(
        resolver: android.content.ContentResolver,
        collectionUri: Uri,
        baseName: String,
        extension: String,
        relativePath: String
    ): List<String> {
        val names = mutableListOf<String>()
        try {
            val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            } else {
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
            }
            val args = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf("$baseName%.$extension", "%$relativePath%")
            } else {
                arrayOf("$baseName%.$extension")
            }
            resolver.query(collectionUri, projection, selection, args, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                if (idx != -1) {
                    while (cursor.moveToNext()) {
                        cursor.getString(idx)?.let { names.add(it) }
                    }
                }
            }
        } catch (_: Exception) {
            // Query unsupported by custom test provider; insert still generates unique row
        }
        return names
    }

    private fun verifyWrittenUriSize(context: Context, uri: Uri): Long {
        try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length > 0L) return afd.length
            }
        } catch (_: Exception) {}

        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (idx != -1 && c.moveToFirst() && !c.isNull(idx)) {
                    val s = c.getLong(idx)
                    if (s > 0L) return s
                }
            }
        } catch (_: Exception) {}

        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    val r = stream.read(buf)
                    if (r <= 0) break
                    total += r
                }
                total
            } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx != -1 && c.moveToFirst() && !c.isNull(idx)) c.getString(idx) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Renames an existing converted file whether stored via File path, MediaStore URI, or SAF DocumentFile URI.
     * Returns Pair(newUriOrPath, newDisplayName) or null on failure/collision.
     */
    fun renameOutput(context: Context, pathOrUri: String, newBaseName: String): Pair<String, String>? {
        val sanitized = sanitizeFileSegment(newBaseName, "")
        if (sanitized.isBlank()) return null

        if (pathOrUri.startsWith("content://")) {
            val uri = Uri.parse(pathOrUri)
            val currentName = queryDisplayName(context, uri)
                ?: DocumentFile.fromSingleUri(context, uri)?.name
                ?: return null
            val ext = currentName.substringAfterLast('.', "bin").lowercase()
            val targetName = "$sanitized.$ext"
            if (currentName == targetName) return pathOrUri to currentName

            // Try MediaStore DISPLAY_NAME update first if media URI
            if (uri.authority == MediaStore.AUTHORITY) {
                return try {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, targetName)
                    }
                    val updated = context.contentResolver.update(uri, values, null, null)
                    if (updated > 0) {
                        val confirmed = queryDisplayName(context, uri) ?: targetName
                        uri.toString() to confirmed
                    } else null
                } catch (_: Exception) {
                    null
                }
            }

            // Try SAF DocumentFile rename
            return try {
                val doc = DocumentFile.fromSingleUri(context, uri) ?: return null
                if (doc.renameTo(targetName)) {
                    doc.uri.toString() to (doc.name ?: targetName)
                } else null
            } catch (_: Exception) {
                null
            }
        } else {
            val renamed = renameOutputFile(File(pathOrUri), sanitized) ?: return null
            return renamed.absolutePath to renamed.name
        }
    }

    fun renameOutputFile(file: File, newBaseName: String): File? {
        if (!file.exists()) return null
        val parent = file.parentFile ?: return null
        val ext = file.extension.ifBlank { "bin" }
        val cleanBase = sanitizeFileSegment(newBaseName, file.nameWithoutExtension)
        var target = File(parent.canonicalFile, "$cleanBase.$ext")
        if (target.canonicalPath == file.canonicalPath) return file

        var counter = 1
        while (target.exists()) {
            target = File(parent.canonicalFile, "$cleanBase ($counter).$ext")
            counter++
        }
        if (!target.canonicalFile.path.startsWith(parent.canonicalFile.path + File.separator)) {
            return null
        }
        return if (file.renameTo(target)) target else null
    }

    internal fun sanitizeFileSegment(raw: String, fallback: String): String {
        val segment = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace("\u0000", "")
            .trim()
        if (segment.isBlank() || segment.all { it == '.' }) {
            return fallback
        }
        val cleaned = segment
            .replace(Regex("""\.{2,}"""), "_")
            .replace(Regex("""[/:*?"<>|\\]"""), "_")
            .trim()
            .trim('.')
        return cleaned.ifBlank { fallback }
    }

    fun getAvailableBytes(directory: File): Long {
        return try {
            if (!directory.exists()) directory.mkdirs()
            val statBytes = StatFs(directory.absolutePath).availableBytes
            if (statBytes > 0L) statBytes else directory.usableSpace
        } catch (_: Exception) {
            try {
                directory.usableSpace
            } catch (_: Exception) {
                Long.MAX_VALUE
            }
        }
    }

    fun hasEnoughStorage(context: Context, requiredEstimatedBytes: Long): Boolean {
        val dir = getOutputDirectory(context)
        val avail = getAvailableBytes(dir)
        val buffer = maxOf(requiredEstimatedBytes + 1024L * 1024L, (requiredEstimatedBytes * 1.25).toLong())
        return avail >= buffer
    }

    fun createTempFile(context: Context, extension: String): File {
        val cacheDir = File(context.cacheDir, "transfers")
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val cleanExt = sanitizeFileSegment(extension, "tmp").lowercase()
        return File.createTempFile("shift_tmp_", ".$cleanExt", cacheDir)
    }

    fun createStagingInputFile(context: Context, uri: Uri, extension: String): File? {
        val stageDir = File(context.cacheDir, "staged_inputs")
        if (!stageDir.exists()) stageDir.mkdirs()
        val cleanExt = sanitizeFileSegment(extension, "dat").lowercase()
        val stageFile = File.createTempFile("in_stage_", ".$cleanExt", stageDir)
        return try {
            val inStream = context.contentResolver.openInputStream(uri)
            if (inStream == null) {
                stageFile.delete()
                return null
            }
            inStream.use { src ->
                FileOutputStream(stageFile).use { dst ->
                    src.copyTo(dst)
                    dst.flush()
                }
            }
            if (stageFile.length() <= 0L) {
                stageFile.delete()
                null
            } else {
                stageFile
            }
        } catch (_: Exception) {
            stageFile.delete()
            null
        }
    }

    fun computeStorageStats(context: Context): StorageStats {
        val outputDir = getOutputDirectory(context)
        val outFiles = outputDir.listFiles()?.filter { it.isFile } ?: emptyList()
        val outBytes = outFiles.sumOf { it.length() }

        val cacheSubDirs = listOf("transfers", "samples", "staged_inputs", "previews")
        var tempBytes = 0L
        cacheSubDirs.forEach { name ->
            val sub = File(context.cacheDir, name)
            if (sub.exists()) {
                tempBytes += sub.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            }
        }

        return StorageStats(
            outputFileCount = outFiles.size,
            outputBytes = outBytes,
            tempCacheBytes = tempBytes,
            freeDeviceBytes = getAvailableBytes(outputDir)
        )
    }

    fun clearTemporaryCache(context: Context): Long {
        val cacheSubDirs = listOf("transfers", "samples", "staged_inputs", "previews")
        var freed = 0L
        cacheSubDirs.forEach { name ->
            val sub = File(context.cacheDir, name)
            if (sub.exists()) {
                sub.walkBottomUp().forEach { file ->
                    if (file.isFile) {
                        val len = file.length()
                        if (file.delete()) freed += len
                    } else if (file != sub) {
                        file.delete()
                    }
                }
            }
        }
        return freed
    }

    fun cleanupStaleTempFiles(context: Context, maxAgeMillis: Long = 3_600_000L) {
        val now = System.currentTimeMillis()
        listOf("transfers", "staged_inputs").forEach { name ->
            val sub = File(context.cacheDir, name)
            if (sub.exists()) {
                sub.listFiles()?.forEach { file ->
                    if (file.isFile && (now - file.lastModified()) > maxAgeMillis) {
                        file.delete()
                    }
                }
            }
        }
    }

    fun atomicMove(tempFile: File, targetFile: File): Boolean {
        if (!tempFile.exists()) return false
        if (tempFile.canonicalPath == targetFile.canonicalPath) return true

        val parentDir = targetFile.parentFile
        if (parentDir != null && !parentDir.exists()) {
            parentDir.mkdirs()
        }

        if (tempFile.renameTo(targetFile)) {
            return true
        }

        val stagingFile = File(parentDir ?: tempFile.parentFile, ".staging_${System.nanoTime()}_${targetFile.name}")
        return try {
            FileInputStream(tempFile).use { input ->
                FileOutputStream(stagingFile).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (stagingFile.renameTo(targetFile)) {
                tempFile.delete()
                true
            } else {
                stagingFile.delete()
                false
            }
        } catch (_: Exception) {
            stagingFile.delete()
            false
        }
    }

    fun getShareableUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
    }

    fun resolveShareUri(context: Context, pathOrUri: String?): Uri? {
        if (pathOrUri.isNullOrBlank()) return null
        return if (pathOrUri.startsWith("content://")) {
            val uri = Uri.parse(pathOrUri)
            if (doesOutputExist(context, pathOrUri)) uri else null
        } else {
            val file = File(pathOrUri)
            if (file.exists() && file.length() > 0L) getShareableUri(context, file) else null
        }
    }

    fun doesOutputExist(context: Context, pathOrUri: String?): Boolean {
        if (pathOrUri.isNullOrBlank()) return false
        return if (pathOrUri.startsWith("content://")) {
            val uri = Uri.parse(pathOrUri)
            try {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true }
                    ?: (context.contentResolver.openInputStream(uri)?.use { true } ?: false)
            } catch (_: Exception) {
                false
            }
        } else {
            val file = File(pathOrUri)
            file.exists() && file.length() > 0L
        }
    }

    fun createShareIntent(context: Context, file: File, mimeType: String): Intent {
        val uri = getShareableUri(context, file)
        return createShareIntentForUri(uri, mimeType)
    }

    fun createShareIntentForUri(uri: Uri, mimeType: String): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun createOpenIntent(context: Context, uriOrPath: String, mimeType: String): Intent? {
        val uri = resolveShareUri(context, uriOrPath) ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Copies any local output (file path OR content:// URI from MediaStore/SAF) to a CreateDocument destination URI.
     */
    fun exportToSafUri(context: Context, sourceUriOrPath: String, destinationUri: Uri): Boolean {
        return try {
            val inStream = if (sourceUriOrPath.startsWith("content://")) {
                context.contentResolver.openInputStream(Uri.parse(sourceUriOrPath))
            } else {
                val f = File(sourceUriOrPath)
                if (f.exists()) FileInputStream(f) else null
            } ?: return false

            val outStream = context.contentResolver.openOutputStream(destinationUri) ?: run {
                inStream.close()
                return false
            }

            inStream.use { src ->
                outStream.use { dst ->
                    src.copyTo(dst)
                    dst.flush()
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun exportToSafUri(context: Context, sourceFile: File, destinationUri: Uri): Boolean {
        if (!sourceFile.exists()) return false
        return exportToSafUri(context, sourceFile.absolutePath, destinationUri)
    }
}
