package com.linkpulse.app.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.linkpulse.app.data.FileCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lightweight off-main-thread thumbnail cache for Android Photos & Videos.
 * Keeps memory footprint tiny with a capped 64-entry LRU cache.
 */
object ThumbnailCache {
    private val cache = LruCache<String, Bitmap>(64)

    fun getCached(path: String): Bitmap? = cache.get(path)

    suspend fun load(path: String, category: FileCategory): Bitmap? {
        cache.get(path)?.let { return it }
        return withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.exists() || !file.isFile) return@withContext null

            val bmp = runCatching {
                when (category) {
                    FileCategory.PHOTOS -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            ThumbnailUtils.createImageThumbnail(file, Size(128, 128), null)
                        } else {
                            decodeSampledImage(file, 128, 128)
                        }
                    }
                    FileCategory.VIDEOS -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            ThumbnailUtils.createVideoThumbnail(file, Size(128, 128), null)
                        } else {
                            @Suppress("DEPRECATION")
                            ThumbnailUtils.createVideoThumbnail(
                                file.absolutePath,
                                MediaStore.Images.Thumbnails.MINI_KIND
                            )
                        }
                    }
                    else -> null
                }
            }.getOrNull()

            if (bmp != null) cache.put(path, bmp)
            bmp
        }
    }

    private fun decodeSampledImage(file: File, reqW: Int, reqH: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var inSampleSize = 1
        while (opts.outHeight / inSampleSize > reqH * 2 || opts.outWidth / inSampleSize > reqW * 2) {
            inSampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }
}
