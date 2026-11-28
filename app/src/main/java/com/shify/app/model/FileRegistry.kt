package com.shify.app.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections

object FileRegistry {
    private val lock = Any()
    private val fileMap: MutableMap<String, FileItem> = Collections.synchronizedMap(LinkedHashMap())
    private val _queuedFiles = MutableStateFlow<List<FileItem>>(emptyList())
    val queuedFiles: StateFlow<List<FileItem>> = _queuedFiles.asStateFlow()

    fun register(file: FileItem) {
        synchronized(lock) {
            fileMap[file.id] = file
        }
    }

    fun registerAll(files: List<FileItem>) {
        synchronized(lock) {
            files.forEach { fileMap[it.id] = it }
        }
    }

    fun enqueue(file: FileItem) {
        synchronized(lock) {
            fileMap[file.id] = file
            if (_queuedFiles.value.none { it.id == file.id }) {
                _queuedFiles.value = _queuedFiles.value + file
            }
        }
    }

    fun enqueueAll(files: List<FileItem>) {
        synchronized(lock) {
            files.forEach { fileMap[it.id] = it }
            val existingIds = _queuedFiles.value.mapTo(HashSet()) { it.id }
            val existingUris = _queuedFiles.value.mapNotNullTo(HashSet()) { it.contentUriString }
            val toAppend = files.filter { file ->
                val uriOk = file.contentUriString == null || existingUris.add(file.contentUriString)
                existingIds.add(file.id) && uriOk
            }
            if (toAppend.isNotEmpty()) {
                _queuedFiles.value = _queuedFiles.value + toAppend
            }
        }
    }

    fun removeFromQueue(id: String) {
        synchronized(lock) {
            _queuedFiles.value = _queuedFiles.value.filterNot { it.id == id }
        }
    }

    fun clearQueue() {
        synchronized(lock) {
            _queuedFiles.value = emptyList()
        }
    }

    fun getFileOrNull(id: String): FileItem? {
        synchronized(lock) {
            return fileMap[id]
        }
    }

    fun getFile(id: String): FileItem {
        synchronized(lock) {
            return fileMap[id] ?: _queuedFiles.value.firstOrNull { it.id == id }
                ?: FileItem(
                    id = id,
                    name = "missing_file",
                    extension = "",
                    sizeBytes = 0L,
                    family = FileFamily.IMAGE,
                    specs = listOf(FileSpecRow("STATUS", "File unavailable")),
                    isSupportedInput = false,
                    unsupportedReason = "File no longer in active session"
                )
        }
    }

    fun findByFullName(fullName: String): FileItem? {
        synchronized(lock) {
            return fileMap.values.firstOrNull { it.fullName.equals(fullName, ignoreCase = true) }
        }
    }

    fun findByUri(uriString: String): FileItem? {
        synchronized(lock) {
            return fileMap.values.firstOrNull { it.contentUriString == uriString }
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            fileMap.remove(id)
            _queuedFiles.value = _queuedFiles.value.filterNot { it.id == id }
        }
    }

    fun getAll(): List<FileItem> {
        synchronized(lock) {
            return fileMap.values.toList()
        }
    }
}
