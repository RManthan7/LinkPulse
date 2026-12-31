package com.linkpulse.app.core

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.linkpulse.app.data.FileCategory
import com.linkpulse.app.data.FileEntry
import java.io.File
import java.util.Locale

/**
 * Real Android storage traversal including Photos, Videos, Audio, Documents, and hidden `.` dotfiles.
 * Contains ZERO hardcoded sample files.
 */
object FileBrowser {

    fun isDotfile(name: String): Boolean =
        name.startsWith('.') && name != "." && name != ".."

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }

    fun realBatteryPct(context: Context): Int? = runCatching {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt() else null
    }.getOrNull()

    fun realStorageStats(): Pair<Long, Long>? = runCatching {
        val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
        val free = stat.availableBytes
        val total = stat.totalBytes
        free to total
    }.getOrNull()

    fun classify(name: String, isHidden: Boolean): FileCategory {
        if (isHidden || isDotfile(name)) return FileCategory.HIDDEN
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "dng", "raw" -> FileCategory.PHOTOS
            "mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v" -> FileCategory.VIDEOS
            "mp3", "m4a", "flac", "wav", "ogg", "opus", "aac" -> FileCategory.AUDIO
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "json", "zip", "rar", "7z", "apk" ->
                FileCategory.DOCUMENTS
            else -> FileCategory.DOCUMENTS
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var v = bytes.toDouble()
        var idx = 0
        while (v >= 1024.0 && idx < units.lastIndex) {
            v /= 1024.0
            idx++
        }
        return if (idx == 0) "$bytes B" else String.format(Locale.US, "%.1f %s", v, units[idx])
    }

    fun listDirectory(
        dir: File = Environment.getExternalStorageDirectory(),
        showHidden: Boolean = true,
        category: FileCategory? = null,
    ): List<FileEntry> {
        val root = Environment.getExternalStorageDirectory().absolutePath
        val children = dir.listFiles() ?: return emptyList()
        return children
            .asSequence()
            .filter { file ->
                val hidden = file.isHidden || isDotfile(file.name)
                showHidden || !hidden
            }
            .map { file ->
                val hidden = file.isHidden || isDotfile(file.name)
                val rel = file.absolutePath.removePrefix(root).ifEmpty { "/" + file.name }
                FileEntry(
                    id = file.absolutePath,
                    name = file.name,
                    displayPath = rel,
                    absolutePath = file.absolutePath,
                    isDir = file.isDirectory,
                    sizeBytes = if (file.isFile) file.length() else 0L,
                    sizeLabel = if (file.isDirectory) "Folder" else formatBytes(file.length()),
                    modifiedMs = file.lastModified(),
                    isHidden = hidden,
                    category = if (file.isDirectory) {
                        if (hidden) FileCategory.HIDDEN else FileCategory.DOCUMENTS
                    } else {
                        classify(file.name, hidden)
                    }
                )
            }
            .filter { entry ->
                category == null || entry.isDir || entry.category == category
            }
            .sortedWith(compareByDescending<FileEntry> { it.isDir }.thenBy { it.name.lowercase(Locale.US) })
            .take(500)
            .toList()
    }

    /** Fast capped recursive scan for category tabs (Photos/Videos/Audio/Documents/Hidden .files). */
    fun scanByCategory(category: FileCategory, showHidden: Boolean, limit: Int = 200): List<FileEntry> {
        if (category == FileCategory.HIDDEN && !showHidden) return emptyList()
        val root = Environment.getExternalStorageDirectory()
        val results = mutableListOf<FileEntry>()
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(root to 0)

        while (queue.isNotEmpty() && results.size < limit) {
            val (dir, depth) = queue.removeFirst()
            if (depth > 4) continue
            val children = dir.listFiles() ?: continue
            for (file in children) {
                val hidden = file.isHidden || isDotfile(file.name)
                if (hidden && !showHidden) continue
                if (file.isDirectory) {
                    if (file.name == "proc" || file.name == "sys") continue
                    queue.add(file to depth + 1)
                } else {
                    val cat = classify(file.name, hidden)
                    if (cat == category) {
                        val rel = file.absolutePath.removePrefix(root.absolutePath).ifEmpty { "/" + file.name }
                        results.add(
                            FileEntry(
                                id = file.absolutePath,
                                name = file.name,
                                displayPath = rel,
                                absolutePath = file.absolutePath,
                                isDir = false,
                                sizeBytes = file.length(),
                                sizeLabel = formatBytes(file.length()),
                                modifiedMs = file.lastModified(),
                                isHidden = hidden,
                                category = cat
                            )
                        )
                        if (results.size >= limit) break
                    }
                }
            }
        }
        return results.sortedByDescending { it.modifiedMs }
    }

    fun receiveDirectory(): File {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "LinkPulse"
        )
        if (!dir.exists()) dir.mkdirs()
        return dir
    }
}
