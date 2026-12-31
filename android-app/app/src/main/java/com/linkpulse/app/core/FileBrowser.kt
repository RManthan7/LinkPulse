package com.linkpulse.app.core

import android.os.Environment
import com.linkpulse.app.data.FileCategory
import com.linkpulse.app.data.FileEntry
import java.io.File
import java.util.Locale

/**
 * Full Android filesystem browser including hidden `.` dotfiles (e.g. `.nomedia`).
 * Requires MANAGE_EXTERNAL_STORAGE on Android 11+ to inspect non-media dotfiles.
 */
object FileBrowser {

    fun isDotfile(name: String): Boolean =
        name.startsWith('.') && name != "." && name != ".."

    fun classify(name: String, isHidden: Boolean): FileCategory {
        if (isHidden || isDotfile(name)) return FileCategory.HIDDEN
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "dng", "raw" -> FileCategory.PHOTOS
            "mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v" -> FileCategory.VIDEOS
            "mp3", "m4a", "flac", "wav", "ogg", "opus", "aac" -> FileCategory.AUDIO
            else -> FileCategory.PHOTOS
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
        return if (idx == 0) "${bytes} B" else String.format(Locale.US, "%.1f %s", v, units[idx])
    }

    fun listDirectory(
        dir: File = Environment.getExternalStorageDirectory(),
        showHidden: Boolean = true,
    ): List<FileEntry> {
        val children = dir.listFiles() ?: return emptyList()
        return children
            .asSequence()
            .filter { it.isFile }
            .filter { file ->
                val hidden = file.isHidden || isDotfile(file.name)
                showHidden || !hidden
            }
            .sortedBy { it.name.lowercase(Locale.US) }
            .take(250)
            .map { file ->
                val hidden = file.isHidden || isDotfile(file.name)
                val rel = file.absolutePath.removePrefix(
                    Environment.getExternalStorageDirectory().absolutePath
                ).ifEmpty { "/" + file.name }
                FileEntry(
                    id = file.absolutePath,
                    name = file.name,
                    displayPath = rel,
                    absolutePath = file.absolutePath,
                    sizeBytes = file.length(),
                    sizeLabel = formatBytes(file.length()),
                    isHidden = hidden,
                    category = classify(file.name, hidden)
                )
            }
            .toList()
    }

    fun defaultSampleFiles(): List<FileEntry> = listOf(
        FileEntry(
            id = "f-1",
            name = "IMG_4821_RAW.dng",
            displayPath = "/DCIM/Camera",
            absolutePath = "/storage/emulated/0/DCIM/Camera/IMG_4821_RAW.dng",
            sizeBytes = 29_779_558L,
            sizeLabel = "28.4 MB",
            isHidden = false,
            category = FileCategory.PHOTOS
        ),
        FileEntry(
            id = "f-2",
            name = "Vacation_4K_Clip.mp4",
            displayPath = "/DCIM/Camera",
            absolutePath = "/storage/emulated/0/DCIM/Camera/Vacation_4K_Clip.mp4",
            sizeBytes = 1_610_612_736L,
            sizeLabel = "1.5 GB",
            isHidden = false,
            category = FileCategory.VIDEOS
        ),
        FileEntry(
            id = "f-3",
            name = "Voice_Memo.m4a",
            displayPath = "/Recordings",
            absolutePath = "/storage/emulated/0/Recordings/Voice_Memo.m4a",
            sizeBytes = 14_889_779L,
            sizeLabel = "14.2 MB",
            isHidden = false,
            category = FileCategory.AUDIO
        ),
        FileEntry(
            id = "f-4",
            name = ".nomedia",
            displayPath = "/Android/media/.nomedia",
            absolutePath = "/storage/emulated/0/Android/media/.nomedia",
            sizeBytes = 12_288L,
            sizeLabel = "12 KB",
            isHidden = true,
            category = FileCategory.HIDDEN
        ),
    )
}
