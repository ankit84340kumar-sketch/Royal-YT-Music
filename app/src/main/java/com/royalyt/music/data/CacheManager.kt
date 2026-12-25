package com.royalyt.music.data

import android.content.Context
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Asynchronous cache sizing and cleanup helper executed strictly on [Dispatchers.IO].
 * Manages thumbnail disk/memory cache (`royal_yt_thumb_cache`) and app temporary cache files.
 */
object CacheManager {
    private const val THUMB_CACHE_DIR = "royal_yt_thumb_cache"

    suspend fun computeThumbnailCacheBytes(context: Context): Long = withContext(Dispatchers.IO) {
        directorySizeBytes(File(context.applicationContext.cacheDir, THUMB_CACHE_DIR))
    }

    suspend fun computeTotalCacheBytes(context: Context): Long = withContext(Dispatchers.IO) {
        directorySizeBytes(context.applicationContext.cacheDir)
    }

    @OptIn(ExperimentalCoilApi::class)
    suspend fun clearThumbnailCache(context: Context) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        runCatching {
            appContext.imageLoader.memoryCache?.clear()
            appContext.imageLoader.diskCache?.clear()
        }
        runCatching {
            val dir = File(appContext.cacheDir, THUMB_CACHE_DIR)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        }
    }

    suspend fun clearTemporaryCache(context: Context) = withContext(Dispatchers.IO) {
        clearThumbnailCache(context)
        val appContext = context.applicationContext
        runCatching {
            appContext.cacheDir.listFiles()?.forEach { child ->
                if (child.name != "royal_media_cache") {
                    child.deleteRecursively()
                }
            }
        }
    }

    suspend fun autoTrimCacheIfNeeded(
        context: Context,
        maxBytes: Long = 220L * 1024L * 1024L,
        targetBytes: Long = 150L * 1024L * 1024L
    ) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val thumbDir = File(appContext.cacheDir, THUMB_CACHE_DIR)
        if (!thumbDir.exists()) return@withContext
        val currentSize = directorySizeBytes(thumbDir)
        if (currentSize <= maxBytes) return@withContext
        val files = thumbDir.walkTopDown().filter { it.isFile }.sortedBy { it.lastModified() }.toList()
        var remaining = currentSize
        for (file in files) {
            if (remaining <= targetBytes) break
            val len = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) {
                remaining -= len
            }
        }
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) {
                total += file.length()
            }
        }
        return total
    }
}
