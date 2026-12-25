package com.royalyt.music.data.repository

import com.royalyt.music.data.local.*
import com.royalyt.music.data.remote.*
import com.royalyt.music.data.repository.*
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.NotificationChannelManager

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import com.royalyt.music.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException
import kotlin.math.abs

/**
 * Typed outcome returned by [LocalMediaDownloadEngine.downloadTrack].
 */
sealed class LocalDownloadResult {
    data class Success(
        val updatedTrack: TrackEntity,
        val filePath: String,
        val fileSizeBytes: Long,
        val mimeType: String,
        val mediaStoreUri: String? = null,
        val fallbackNotice: String? = null
    ) : LocalDownloadResult()

    data object Cancelled : LocalDownloadResult()

    data class Failure(val reason: String) : LocalDownloadResult()
}

/**
 * Lease callback allowing a paused download to release its concurrency slot in `Semaphore(3)`
 * and re-acquire it when resumed so paused items never block queued downloads.
 */
interface ConcurrencyPermitLease {
    suspend fun releaseWhilePaused()
    suspend fun reacquireOnResume()
}

/**
 * High-speed parallel Range download engine for Royal YT Music.
 *
 * - Downloads each file using up to 6 parallel HTTP Range connections (8 MB parts) written
 *   directly into a pre-sized file via `RandomAccessFile`/`FileChannel` at exact byte offsets.
 * - Persists a small `.part` JSON metadata file of completed part indices so pause, app kill,
 *   or network drop resumes only the missing ranges.
 * - Uses one shared HTTP/2 pooled `OkHttpClient` across all concurrent downloads.
 * - Re-resolves fresh stream URLs mid-download on HTTP 403/410/expired URL up to 5 fresh resolves
 *   while preserving downloaded ranges; stops cleanly with the real failure reason after 5 failures.
 * - Saves finished MP3 to `Music/RoyalYTMusic` and MP4 to `Movies/RoyalYTMusic` via MediaStore
 *   (`IS_PENDING=1` -> `IS_PENDING=0`) and plays offline directly from the MediaStore URI without
 *   storing a duplicate in-app copy whenever MediaStore is enabled and readable.
 */
class LocalMediaDownloadEngine(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val ytExtractor: YouTubeInnerTubeExtractor,
    private val musicDao: MusicDao
) {
    companion object {
        const val DOWNLOAD_CHANNEL_ID = "royal_yt_local_downloads_v2"
        private const val DOWNLOAD_FAILURE_NOTIFICATION_BASE_ID = 7600
        private const val IO_BUFFER_BYTES = 128 * 1024
        private const val UI_EMIT_INTERVAL_MS = 250L
        private const val NOTIFICATION_THROTTLE_MS = 1000L
        private const val MIN_AUDIO_FREE_BYTES = 6L * 1024L * 1024L
        private const val MIN_VIDEO_FREE_BYTES = 20L * 1024L * 1024L
        const val MAX_OFFLINE_STORAGE_BYTES = 10L * 1024L * 1024L * 1024L // 10 GB max offline vault
        const val MIN_VALID_MEDIA_BYTES = 4096L
        private const val WAKE_LOCK_TIMEOUT_MS = 25 * 60 * 1000L
        private const val WAKE_LOCK_RENEW_INTERVAL_MS = 15 * 60 * 1000L

        const val PARALLEL_RANGE_CONNECTIONS = 6
        const val PART_CHUNK_BYTES = 8L * 1024L * 1024L // 8 MB parts
        const val MAX_FRESH_RESOLVES = 5

        const val ACTION_RETRY_FAILED_DOWNLOAD = "com.royalyt.music.action.RETRY_FAILED_DOWNLOAD"
        const val EXTRA_TRACK_ID = "extra_track_id"
        const val EXTRA_FOLDER_ID = "extra_folder_id"
        const val EXTRA_FORMAT_ID = "extra_format_id"

        /**
         * Single shared OkHttpClient with HTTP/2 multiplexing and a generous connection pool
         * sized for 3 concurrent downloads x 6 parallel Range connections.
         */
        val sharedDownloadHttpClient: OkHttpClient by lazy {
            val dispatcher = Dispatcher().apply {
                maxRequests = 48
                maxRequestsPerHost = 24
            }
            OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectionPool(ConnectionPool(24, 5, TimeUnit.MINUTES))
                .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        fun isContentUri(pathOrUri: String?): Boolean =
            !pathOrUri.isNullOrBlank() && pathOrUri.startsWith("content://", ignoreCase = true)

        fun getOfflineMediaSizeBytes(context: Context, pathOrUri: String?): Long {
            if (pathOrUri.isNullOrBlank()) return -1L
            return if (isContentUri(pathOrUri)) {
                try {
                    val uri = Uri.parse(pathOrUri)
                    var size = -1L
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        if (afd.length != AssetFileDescriptor.UNKNOWN_LENGTH && afd.length > 0L) {
                            size = afd.length
                        }
                    } ?: return -1L
                    if (size <= 0L) {
                        context.contentResolver.query(
                            uri,
                            arrayOf(MediaStore.MediaColumns.SIZE),
                            null,
                            null,
                            null
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                size = cursor.getLong(0)
                            }
                        }
                    }
                    if (size > 0L) size else MIN_VALID_MEDIA_BYTES
                } catch (_: Exception) {
                    -1L
                }
            } else {
                try {
                    val file = File(pathOrUri)
                    if (file.exists() && file.length() > 0L) file.length() else -1L
                } catch (_: Exception) {
                    -1L
                }
            }
        }
    }

    private val networkMonitor = NetworkMonitor(context.applicationContext)
    private val activeCallsByTrack = ConcurrentHashMap<String, CopyOnWriteArrayList<Call>>()
    private val pausedIds = ConcurrentHashMap<String, Boolean>()
    private val cancelledIds = ConcurrentHashMap<String, Boolean>()
    private val failureReasons = ConcurrentHashMap<String, String>()
    private val reservedBytesByTrack = ConcurrentHashMap<String, Long>()
    private val lastNotificationMsByTrack = ConcurrentHashMap<String, Long>()
    private val lastPoolEvictMs = AtomicLong(0L)

    @Volatile
    private var cachedLargeIcon: Bitmap? = null

    init {
        ensureNotificationChannel()
    }

    private fun isNetworkAllowedAndOnline(): Boolean {
        val status = networkMonitor.getCurrentNetworkStatus()
        if (!status.isOnline) return false
        val wifiOnly = ActiveQualityPolicyHolder.downloadOverWifiOnly
        return !wifiOnly || status.isWifi
    }

    private fun evictStaleDownloadSocketsIfNeeded() {
        val now = System.currentTimeMillis()
        val prev = lastPoolEvictMs.get()
        if (now - prev >= 1_500L && lastPoolEvictMs.compareAndSet(prev, now)) {
            runCatching { sharedDownloadHttpClient.connectionPool.evictAll() }
            runCatching { httpClient.connectionPool.evictAll() }
        }
    }

    private fun isTransientNetworkException(e: Throwable): Boolean {
        return e is SocketException ||
            e is SocketTimeoutException ||
            e is UnknownHostException ||
            e is ConnectException ||
            e is SSLException ||
            e is IOException
    }

    private suspend fun waitForNetworkSwitchIfNeeded(
        trackId: String,
        timeoutMs: Long = 10_000L,
        onWaitingStatus: ((String) -> Unit)? = null
    ): Boolean {
        if (isCancelled(trackId) || isPaused(trackId)) return false
        if (isNetworkAllowedAndOnline()) return true

        evictStaleDownloadSocketsIfNeeded()
        val initialStatus = networkMonitor.getCurrentNetworkStatus()
        val effectiveTimeout = if (ActiveQualityPolicyHolder.downloadOverWifiOnly && initialStatus.isOnline && !initialStatus.isWifi) {
            minOf(timeoutMs, 3_500L)
        } else {
            timeoutMs
        }
        val deadline = System.currentTimeMillis() + effectiveTimeout
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            if (isCancelled(trackId) || isPaused(trackId)) return false
            val status = networkMonitor.getCurrentNetworkStatus()
            val wifiOnly = ActiveQualityPolicyHolder.downloadOverWifiOnly
            if (status.isOnline && (!wifiOnly || status.isWifi)) {
                evictStaleDownloadSocketsIfNeeded()
                delay(350L)
                return true
            }
            val msg = if (wifiOnly && status.isOnline && !status.isWifi) {
                "Waiting for Wi-Fi…"
            } else {
                "Switching network (Wi-Fi / Mobile Data)…"
            }
            onWaitingStatus?.invoke(msg)
            delay(450L)
        }
        return isNetworkAllowedAndOnline()
    }

    private suspend fun awaitNetworkOrPauseCleanly(
        trackId: String,
        permitLease: ConcurrencyPermitLease?,
        handoffWaitMs: Long = 10_000L,
        onWaitingStatus: ((String) -> Unit)? = null,
        onPolicyNetworkPause: (suspend (String, Boolean) -> Unit)? = null
    ): Boolean {
        if (isCancelled(trackId)) return false
        if (isPaused(trackId)) {
            waitWhilePausedReleasingPermit(trackId, permitLease)
            return !isCancelled(trackId) && isNetworkAllowedAndOnline()
        }
        if (isNetworkAllowedAndOnline()) return true
        if (waitForNetworkSwitchIfNeeded(trackId, timeoutMs = handoffWaitMs, onWaitingStatus = onWaitingStatus)) {
            return true
        }
        if (isCancelled(trackId)) return false
        if (onPolicyNetworkPause != null) {
            val status = networkMonitor.getCurrentNetworkStatus()
            val waitingForWifi = ActiveQualityPolicyHolder.downloadOverWifiOnly && !status.isWifi
            onPolicyNetworkPause.invoke(trackId, waitingForWifi)
            waitWhilePausedReleasingPermit(trackId, permitLease)
            return !isCancelled(trackId)
        }
        return isNetworkAllowedAndOnline()
    }

    private fun registerActiveCall(trackId: String, call: Call) {
        val list = activeCallsByTrack.getOrPut(trackId) { CopyOnWriteArrayList() }
        list.add(call)
    }

    private fun unregisterActiveCall(trackId: String, call: Call) {
        activeCallsByTrack[trackId]?.remove(call)
    }

    private fun cancelActiveCallsForTrack(trackId: String) {
        val calls = activeCallsByTrack[trackId] ?: return
        for (c in calls) {
            try {
                c.cancel()
            } catch (_: Exception) {
            }
        }
        calls.clear()
    }

    private fun getLargeNotificationIcon(): Bitmap? {
        val existing = cachedLargeIcon
        if (existing != null && !existing.isRecycled) return existing
        return try {
            BitmapFactory.decodeResource(context.resources, R.drawable.royal_yt_logo)?.also {
                cachedLargeIcon = it
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getLastFailureReason(trackId: String): String? = failureReasons[trackId]

    fun isPaused(trackId: String): Boolean = pausedIds[trackId] == true

    fun isCancelled(trackId: String): Boolean = cancelledIds[trackId] == true

    fun clearCancelFlag(trackId: String, clearPause: Boolean = false) {
        cancelledIds.remove(trackId)
        if (clearPause) {
            pausedIds.remove(trackId)
        }
    }

    fun pause(trackId: String) {
        pausedIds[trackId] = true
    }

    fun resume(trackId: String) {
        pausedIds.remove(trackId)
    }

    fun cancel(trackId: String) {
        cancelledIds[trackId] = true
        pausedIds.remove(trackId)
        reservedBytesByTrack.remove(trackId)
        cancelActiveCallsForTrack(trackId)
        activeCallsByTrack.remove(trackId)
    }

    fun getMusicRootDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
            ?: File(context.filesDir, "Music")
        return File(base, "RoyalYTMusic").apply { if (!exists()) mkdirs() }
    }

    fun getVideoRootDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(context.filesDir, "Movies")
        return File(base, "RoyalYTMusic").apply { if (!exists()) mkdirs() }
    }

    fun getFolderDir(folderName: String, isVideo: Boolean): File {
        val safeFolder = sanitizeSegment(folderName, fallback = "Downloads", maxLen = 36)
        val root = if (isVideo) getVideoRootDir() else getMusicRootDir()
        return File(root, safeFolder).apply { if (!exists()) mkdirs() }
    }

    fun availableStorageBytes(dir: File): Long {
        return try {
            if (!dir.exists()) dir.mkdirs()
            StatFs(dir.absolutePath).availableBytes
        } catch (_: Exception) {
            Long.MAX_VALUE
        }
    }

    fun getOfflineMediaSizeBytes(pathOrUri: String?): Long =
        Companion.getOfflineMediaSizeBytes(context, pathOrUri)

    private fun totalReservedBytesExcluding(trackId: String): Long {
        var sum = 0L
        for ((k, v) in reservedBytesByTrack.entries) {
            if (k != trackId && v > 0L) sum += v
        }
        return sum
    }

    private fun checkAndReserveStorage(
        trackId: String,
        folderDir: File,
        neededBytes: Long
    ): String? {
        val rawAvailable = availableStorageBytes(folderDir)
        if (rawAvailable == Long.MAX_VALUE) {
            reservedBytesByTrack[trackId] = neededBytes
            return null
        }
        val otherReserved = totalReservedBytesExcluding(trackId)
        val effectiveFree = (rawAvailable - otherReserved).coerceAtLeast(0L)
        if (effectiveFree < neededBytes) {
            val needMb = String.format(Locale.US, "%.1f", neededBytes / (1024.0 * 1024.0))
            val freeMb = String.format(Locale.US, "%.1f", effectiveFree / (1024.0 * 1024.0))
            return "Not enough space — need $needMb MB, free $freeMb MB"
        }
        reservedBytesByTrack[trackId] = neededBytes
        return null
    }

    /**
     * Audits local & MediaStore downloads after startup:
     * - Verifies both app-owned paths and MediaStore `content://` URIs.
     * - Preserves `.dl` / `.part` files belonging to pending/paused queue items so app kill resumes
     *   only the missing ranges.
     */
    suspend fun auditAndCleanLocalStorage(): Int = withContext(Dispatchers.IO) {
        var cleanedCount = 0
        try {
            val activeQueueShortIds = musicDao.getDownloadQueueOnce()
                .filter {
                    it.status == DownloadQueueItemStatus.QUEUED.name ||
                        it.status == DownloadQueueItemStatus.DOWNLOADING.name ||
                        it.status == DownloadQueueItemStatus.PAUSED.name
                }
                .map { row ->
                    sanitizeSegment(row.trackId.takeLast(8), fallback = abs(row.trackId.hashCode()).toString(36), maxLen = 10)
                }
                .toSet()

            val downloaded = musicDao.getDownloadedTracksOnce()
            for (track in downloaded) {
                val path = track.localFilePath
                val sizeBytes = getOfflineMediaSizeBytes(path)
                val valid = !path.isNullOrBlank() && sizeBytes >= MIN_VALID_MEDIA_BYTES
                if (!valid) {
                    if (!path.isNullOrBlank() && !isContentUri(path)) {
                        runCatching { File(path).delete() }
                    }
                    musicDao.clearDownloadStatus(track.id)
                    cleanedCount++
                }
            }

            listOf(getMusicRootDir(), getVideoRootDir()).forEach { root ->
                root.walkTopDown().forEach { f ->
                    if (f.isFile) {
                        val isTemp = f.name.endsWith(".part") || f.name.endsWith(".dl") || f.name.endsWith(".tmp")
                        val belongsToPendingResume = isTemp && activeQueueShortIds.any { shortId ->
                            f.name.contains("_${shortId}_")
                        }
                        if (belongsToPendingResume) return@forEach

                        val isCorruptTiny = f.length() < MIN_VALID_MEDIA_BYTES
                        if (isTemp || isCorruptTiny) {
                            if (runCatching { f.delete() }.getOrDefault(false)) {
                                cleanedCount++
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AppDiagnosticLogger.logError("StorageAudit", "Failed auditing local storage", e)
        }
        cleanedCount
    }

    /**
     * Deletes orphan files that are not referenced by any downloaded track in Room,
     * as well as any stale temp or corrupt (< 4 KB) files.
     */
    suspend fun cleanOrphanAndCorruptFiles(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        var filesRemoved = 0
        var bytesFreed = 0L
        try {
            val downloaded = musicDao.getDownloadedTracksOnce()
            val validPaths = HashSet<String>()
            for (track in downloaded) {
                val path = track.localFilePath
                val isVideo = track.downloadedMediaType.equals("MP4", ignoreCase = true)
                val validSize = getOfflineMediaSizeBytes(path) >= MIN_VALID_MEDIA_BYTES
                val validMedia = validSize && !path.isNullOrBlank() && verifyMediaPathOrUriWithExtractor(path, isVideo)
                if (validMedia && !path.isNullOrBlank()) {
                    if (!isContentUri(path)) {
                        validPaths.add(File(path).absolutePath)
                    }
                } else {
                    if (!path.isNullOrBlank()) {
                        if (isContentUri(path)) {
                            deleteMediaStoreEntryIfPresent(path)
                        } else {
                            val file = File(path)
                            if (file.exists()) {
                                val len = file.length()
                                if (runCatching { file.delete() }.getOrDefault(false)) {
                                    filesRemoved++
                                    bytesFreed += len
                                }
                            }
                        }
                    }
                    musicDao.clearDownloadStatus(track.id)
                }
            }

            listOf(getMusicRootDir(), getVideoRootDir()).forEach { root ->
                root.walkTopDown().forEach { f ->
                    if (f.isFile && f.absolutePath !in validPaths) {
                        val len = f.length()
                        if (runCatching { f.delete() }.getOrDefault(false)) {
                            filesRemoved++
                            bytesFreed += len
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AppDiagnosticLogger.logError("StorageCleanup", "Failed cleaning orphan files", e)
        }
        filesRemoved to bytesFreed
    }

    /**
     * SN16: Computes the exact offline storage currently occupied by downloaded media
     * using real file lengths and MediaStore entry sizes strictly on Dispatchers.IO.
     */
    suspend fun getExactOfflineUsedBytes(): Long = withContext(Dispatchers.IO) {
        val seenPaths = HashSet<String>()
        var total = 0L
        runCatching {
            val downloaded = musicDao.getDownloadedTracksOnce()
            for (track in downloaded) {
                val path = track.localFilePath ?: track.mediaStoreUri
                if (!path.isNullOrBlank() && seenPaths.add(path)) {
                    val sz = getOfflineMediaSizeBytes(path)
                    total += if (sz > 0L) sz else track.fileSizeBytes.coerceAtLeast(0L)
                } else {
                    total += track.fileSizeBytes.coerceAtLeast(0L)
                }
            }
            listOf(getMusicRootDir(), getVideoRootDir()).forEach { root ->
                if (root.exists()) {
                    root.walkTopDown().forEach { f ->
                        if (f.isFile && seenPaths.add(f.absolutePath)) {
                            total += f.length().coerceAtLeast(0L)
                        }
                    }
                }
            }
        }
        total.coerceAtLeast(0L)
    }

    /**
     * SN6–SN7: Atomically wipes ALL offline downloads (physical files, MediaStore entries,
     * active download queue rows, and Room offline status flags) so storage returns to 0 B / 10 GB.
     */
    suspend fun wipeAllOfflineDownloads(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        var filesRemoved = 0
        var bytesFreed = 0L
        try {
            val downloaded = musicDao.getDownloadedTracksOnce()
            for (track in downloaded) {
                val localPath = track.localFilePath
                val mediaUri = track.mediaStoreUri
                if (!mediaUri.isNullOrBlank()) {
                    val sz = getOfflineMediaSizeBytes(mediaUri)
                    deleteMediaStoreEntryIfPresent(mediaUri)
                    if (sz > 0L) {
                        filesRemoved++
                        bytesFreed += sz
                    }
                }
                if (!localPath.isNullOrBlank()) {
                    if (isContentUri(localPath)) {
                        val sz = getOfflineMediaSizeBytes(localPath)
                        deleteMediaStoreEntryIfPresent(localPath)
                        if (sz > 0L) {
                            filesRemoved++
                            bytesFreed += sz
                        }
                    } else {
                        val file = File(localPath)
                        if (file.exists()) {
                            val len = file.length()
                            if (runCatching { file.delete() }.getOrDefault(false)) {
                                filesRemoved++
                                bytesFreed += len
                            }
                        }
                        deleteDataAndMeta(file)
                    }
                }
                musicDao.clearDownloadStatus(track.id)
            }

            listOf(getMusicRootDir(), getVideoRootDir()).forEach { root ->
                if (root.exists()) {
                    root.walkTopDown().forEach { f ->
                        if (f.isFile) {
                            val len = f.length()
                            if (runCatching { f.delete() }.getOrDefault(false)) {
                                filesRemoved++
                                bytesFreed += len
                            }
                        }
                    }
                }
            }

            // Clear queued/active/paused/failed queue entries
            musicDao.deleteDownloadQueueByStatus(DownloadQueueItemStatus.QUEUED.name)
            musicDao.deleteDownloadQueueByStatus(DownloadQueueItemStatus.DOWNLOADING.name)
            musicDao.deleteDownloadQueueByStatus(DownloadQueueItemStatus.PAUSED.name)
            musicDao.deleteDownloadQueueByStatus(DownloadQueueItemStatus.FAILED.name)
        } catch (e: Exception) {
            AppDiagnosticLogger.logError("StorageWipe", "Failed wiping offline downloads", e)
        }
        filesRemoved to bytesFreed
    }

    private fun metaFileFor(dataFile: File): File = File("${dataFile.absolutePath}.part")

    private fun deleteDataAndMeta(dataFile: File) {
        runCatching { if (dataFile.exists()) dataFile.delete() }
        val meta = metaFileFor(dataFile)
        runCatching { if (meta.exists()) meta.delete() }
        val tmpMeta = File("${meta.absolutePath}.tmp")
        runCatching { if (tmpMeta.exists()) tmpMeta.delete() }
    }

    private fun loadCompletedPartsFromMeta(
        dataFile: File,
        expectedTotalBytes: Long,
        expectedChunkSize: Long
    ): MutableSet<Int> {
        val metaFile = metaFileFor(dataFile)
        if (!dataFile.exists() || !metaFile.exists() || expectedTotalBytes <= 0L) return HashSet()
        if (dataFile.length() != expectedTotalBytes) return HashSet()
        return try {
            val json = JSONObject(metaFile.readText(Charsets.UTF_8))
            val savedTotal = json.optLong("totalBytes", -1L)
            val savedChunk = json.optLong("chunkSize", -1L)
            if (savedTotal != expectedTotalBytes || savedChunk != expectedChunkSize) {
                return HashSet()
            }
            val arr = json.optJSONArray("completedParts") ?: return HashSet()
            val partCount = ((expectedTotalBytes + expectedChunkSize - 1L) / expectedChunkSize).toInt()
            val set = HashSet<Int>(arr.length())
            for (i in 0 until arr.length()) {
                val idx = arr.optInt(i, -1)
                if (idx in 0 until partCount) {
                    set.add(idx)
                }
            }
            set
        } catch (_: Exception) {
            HashSet()
        }
    }

    private fun savePartMetadataAtomic(
        dataFile: File,
        totalBytes: Long,
        chunkSize: Long,
        completedParts: Set<Int>
    ) {
        val metaFile = metaFileFor(dataFile)
        val tmpFile = File("${metaFile.absolutePath}.tmp")
        try {
            val arr = JSONArray()
            completedParts.sorted().forEach { arr.put(it) }
            val json = JSONObject().apply {
                put("totalBytes", totalBytes)
                put("chunkSize", chunkSize)
                put("completedParts", arr)
            }
            tmpFile.writeText(json.toString(), Charsets.UTF_8)
            if (!tmpFile.renameTo(metaFile)) {
                tmpFile.copyTo(metaFile, overwrite = true)
                tmpFile.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun isDataFileAlreadyComplete(dataFile: File, expectedTotalBytes: Long): Boolean {
        if (expectedTotalBytes <= 0L || !dataFile.exists() || dataFile.length() != expectedTotalBytes) return false
        val completed = loadCompletedPartsFromMeta(dataFile, expectedTotalBytes, PART_CHUNK_BYTES)
        val partCount = ((expectedTotalBytes + PART_CHUNK_BYTES - 1L) / PART_CHUNK_BYTES).toInt()
        return partCount > 0 && completed.size >= partCount
    }

    /**
     * Sliding-window throughput estimator so speed (MB/s) and ETA stay responsive and accurate
     * even after pause/resume or parallel multi-range transfers.
     */
    private class SpeedAndEtaTracker {
        private val window = ArrayDeque<Pair<Long, Long>>() // (nanoTime, totalBytes)
        private var lastBytes = -1L

        @Synchronized
        fun reset(initialBytes: Long = 0L) {
            window.clear()
            lastBytes = initialBytes
            window.addLast(System.nanoTime() to initialBytes)
        }

        @Synchronized
        fun sample(bytesDone: Long, totalBytes: Long): Pair<String, String> {
            val now = System.nanoTime()
            if (bytesDone < lastBytes) {
                window.clear()
            }
            lastBytes = bytesDone
            window.addLast(now to bytesDone)
            val cutoffNs = now - 2_500_000_000L // 2.5s rolling window
            while (window.size > 2 && window.first().first < cutoffNs) {
                window.removeFirst()
            }

            val first = window.first()
            val dtSec = ((now - first.first) / 1_000_000_000.0).coerceAtLeast(0.15)
            val dBytes = (bytesDone - first.second).coerceAtLeast(0L)
            val bps = dBytes / dtSec
            val mbPerSec = bps / (1024.0 * 1024.0)
            val speedStr = when {
                mbPerSec >= 10.0 -> String.format(Locale.US, "%.1f MB/s", mbPerSec)
                mbPerSec >= 0.01 -> String.format(Locale.US, "%.2f MB/s", mbPerSec)
                else -> "0.00 MB/s"
            }

            val remaining = (totalBytes - bytesDone).coerceAtLeast(0L)
            val etaStr = if (remaining > 0L && bps > 2048.0) {
                val sec = (remaining / bps).toInt().coerceAtLeast(1)
                when {
                    sec >= 3600 -> "${sec / 3600}h ${(sec % 3600) / 60}m left"
                    sec >= 60 -> "${sec / 60}m ${sec % 60}s left"
                    else -> "${sec}s left"
                }
            } else ""
            return speedStr to etaStr
        }
    }

    /**
     * Downloads [track] as audio (MP3/M4A/WEBM) or video (MP4) using 6 parallel 8 MB Range
     * connections with `.part` range-resume metadata, up to 5 fresh URL resolves on 403/410,
     * and single-copy MediaStore output (`Music/RoyalYTMusic` / `Movies/RoyalYTMusic`).
     */
    suspend fun downloadTrack(
        track: TrackEntity,
        folder: FolderEntity,
        formatOption: DownloadFormatOption,
        permitLease: ConcurrencyPermitLease? = null,
        postIndividualNotifications: Boolean = false,
        onPolicyNetworkPause: (suspend (trackId: String, waitingForWifi: Boolean) -> Unit)? = null,
        onProgress: (DownloadProgressInfo) -> Unit
    ): LocalDownloadResult = withContext(Dispatchers.IO) {
        val isVideo = formatOption.isVideo
        val mediaTypeBadge = if (isVideo) "MP4" else "MP3"
        val qualityValue = formatOption.targetBitrateOrHeight
        val formatBadge = formatOption.badge
        val audioQuality = when (formatOption) {
            DownloadFormatOption.MP3_SAVER_64 -> AudioQuality.DATA_SAVER
            DownloadFormatOption.MP3_STANDARD_128 -> AudioQuality.STANDARD_MP3
            else -> AudioQuality.HIGH_QUALITY
        }
        val failNotifId = DOWNLOAD_FAILURE_NOTIFICATION_BASE_ID + (abs(track.id.hashCode()) % 500)

        clearCancelFlag(track.id, clearPause = false)
        failureReasons.remove(track.id)
        cancelNotification(failNotifId)

        if (isPaused(track.id)) {
            waitWhilePausedReleasingPermit(track.id, permitLease)
        }
        if (isCancelled(track.id)) {
            return@withContext LocalDownloadResult.Cancelled
        }

        fun emit(
            progress: Float,
            speed: String,
            downloadedBytes: Long,
            totalBytes: Long,
            eta: String = "",
            status: DownloadQueueItemStatus = if (isPaused(track.id)) DownloadQueueItemStatus.PAUSED else DownloadQueueItemStatus.DOWNLOADING
        ) {
            val info = DownloadProgressInfo(
                trackId = track.id,
                trackTitle = track.title,
                artistName = track.artist,
                thumbnailUrl = track.thumbnailUrl,
                folderName = folder.name,
                progress = progress.coerceIn(0f, 1f),
                speedLabel = speed,
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes,
                etaLabel = eta,
                formatBadge = formatBadge,
                status = status
            )
            onProgress(info)
            if (postIndividualNotifications) {
                postProgressNotificationThrottled(failNotifId, info)
            }
        }

        val folderDir = getFolderDir(folder.name, isVideo = isVideo)
        val initialNeeded = if (isVideo) MIN_VIDEO_FREE_BYTES else MIN_AUDIO_FREE_BYTES
        val initialSpaceErr = checkAndReserveStorage(track.id, folderDir, initialNeeded)
        if (initialSpaceErr != null) {
            failureReasons[track.id] = initialSpaceErr
            postFailureNotification(failNotifId, track, folder.folderId, formatOption, initialSpaceErr)
            AppDiagnosticLogger.logError("DownloadStorage", "${track.title}: $initialSpaceErr")
            return@withContext LocalDownloadResult.Failure(initialSpaceErr)
        }

        val safeTitle = sanitizeSegment(track.title, fallback = "Track", maxLen = 40)
        val shortId = sanitizeSegment(track.id.takeLast(8), fallback = abs(track.id.hashCode()).toString(36), maxLen = 10)
        val qualitySuffix = if (isVideo) "${qualityValue}p" else "${qualityValue}kbps"
        val baseFileStem = "${safeTitle}_${shortId}_${qualitySuffix}"
        val partDataFile = File(folderDir, "$baseFileStem.dl")
        val dashVideoFile = File(folderDir, "$baseFileStem.v.dl")
        val dashAudioFile = File(folderDir, "$baseFileStem.a.dl")

        fun cleanupAllTempFiles() {
            deleteDataAndMeta(partDataFile)
            deleteDataAndMeta(dashVideoFile)
            deleteDataAndMeta(dashAudioFile)
        }

        emit(0.01f, "Resolving $formatBadge…", 0L, 0L)

        val wakeLock = acquireDownloadWakeLock()
        val lastWakeRenewMs = AtomicLong(System.currentTimeMillis())
        val lastEmitMs = AtomicLong(0L)
        val speedTracker = SpeedAndEtaTracker()

        fun renewWakeLockIfNeeded() {
            val now = System.currentTimeMillis()
            val prev = lastWakeRenewMs.get()
            if (now - prev >= WAKE_LOCK_RENEW_INTERVAL_MS && lastWakeRenewMs.compareAndSet(prev, now)) {
                try {
                    wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MS)
                } catch (_: Exception) {
                }
            }
        }

        val excludedUrls = HashSet<String>()
        val excludedClients = HashSet<String>()

        try {
            var downloadCompleted = false
            var resolvedMime = if (isVideo) "video/mp4" else "audio/mp4"
            var failureMessage = "Could not download media stream"
            var fallbackNotice: String? = null
            var freshResolveCount = 0

            // Up to MAX_FRESH_RESOLVES (5) fresh stream resolves; no infinite retry loop.
            while (freshResolveCount < MAX_FRESH_RESOLVES) {
                currentCoroutineContext().ensureActive()
                if (isCancelled(track.id)) {
                    cleanupAllTempFiles()
                    return@withContext LocalDownloadResult.Cancelled
                }

                if (freshResolveCount > 0) {
                    emit(
                        progress = 0.03f,
                        speed = "Refreshing stream ($freshResolveCount/$MAX_FRESH_RESOLVES)…",
                        downloadedBytes = 0L,
                        totalBytes = 0L,
                        eta = ""
                    )
                    ytExtractor.invalidateAllCachedStreamsForVideo(track.youtubeVideoId)
                    delay(minOf(1_500L * freshResolveCount, 4_000L))
                    if (isCancelled(track.id)) {
                        cleanupAllTempFiles()
                        return@withContext LocalDownloadResult.Cancelled
                    }
                }

                if (!isNetworkAllowedAndOnline()) {
                    awaitNetworkOrPauseCleanly(
                        trackId = track.id,
                        permitLease = permitLease,
                        onWaitingStatus = { msg -> emit(0.02f, msg, 0L, 0L) },
                        onPolicyNetworkPause = onPolicyNetworkPause
                    )
                    if (isCancelled(track.id)) {
                        cleanupAllTempFiles()
                        return@withContext LocalDownloadResult.Cancelled
                    }
                }

                val forceRefresh = freshResolveCount > 0
                renewWakeLockIfNeeded()

                // Native YouTube stream resolution (Path B/C/D)

                // Path B: YouTube MP4 (DASH H.264 Video + AAC Audio mux via MediaMuxer) for 360p/480p/720p/1080p,
                // falling back cleanly to progressive muxed MP4 in Path C if merge fails.
                var attemptedHdDash = false
                var encounteredMidDownloadExpiry = false
                if (isVideo && qualityValue >= 360 && !isCancelled(track.id)) {
                    attemptedHdDash = true
                    val dashCandidates = ytExtractor.collectDashDualMp4CandidatesAsync(
                        track = track,
                        targetHeight = qualityValue,
                        forceRefresh = forceRefresh,
                        excludedUrls = excludedUrls,
                        excludedClients = excludedClients
                    )
                    var anyDashProbeOrTransferExpired = false
                    for (pair in dashCandidates.take(2)) {
                        if (isCancelled(track.id)) break

                        val isYtV = pair.videoStream.streamUrl.contains("googlevideo.com", ignoreCase = true) ||
                            pair.videoStream.streamUrl.contains("youtube.com", ignoreCase = true)
                        val isYtA = pair.audioStream.streamUrl.contains("googlevideo.com", ignoreCase = true) ||
                            pair.audioStream.streamUrl.contains("youtube.com", ignoreCase = true)
                        // Always probe both DASH streams with a 1-byte Range request before allocating/downloading
                        val vProbe = probeTotalSizeBytesWithHandoff(
                            trackId = track.id,
                            stream = pair.videoStream,
                            isYouTubeHost = isYtV,
                            permitLease = permitLease,
                            onPolicyNetworkPause = onPolicyNetworkPause,
                            onWaitingStatus = { msg -> emit(0.02f, msg, 0L, 0L) }
                        )
                        val vProbeTotal = vProbe.totalBytes
                        if (vProbeTotal < 0L) {
                            excludedUrls.add(pair.videoStream.streamUrl)
                            failureMessage = "Video stream probe HTTP ${-vProbeTotal} (${pair.videoStream.clientName})"
                            anyDashProbeOrTransferExpired = true
                            continue
                        }
                        if (vProbe.isTransientNetworkError && vProbeTotal == 0L) {
                            failureMessage = "Network handoff interrupted video probe"
                            anyDashProbeOrTransferExpired = true
                            continue
                        }
                        val aProbe = probeTotalSizeBytesWithHandoff(
                            trackId = track.id,
                            stream = pair.audioStream,
                            isYouTubeHost = isYtA,
                            permitLease = permitLease,
                            onPolicyNetworkPause = onPolicyNetworkPause,
                            onWaitingStatus = { msg -> emit(0.02f, msg, 0L, 0L) }
                        )
                        val aProbeTotal = aProbe.totalBytes
                        if (aProbeTotal < 0L) {
                            excludedUrls.add(pair.audioStream.streamUrl)
                            failureMessage = "Audio stream probe HTTP ${-aProbeTotal} (${pair.audioStream.clientName})"
                            anyDashProbeOrTransferExpired = true
                            continue
                        }
                        if (aProbe.isTransientNetworkError && aProbeTotal == 0L) {
                            failureMessage = "Network handoff interrupted audio probe"
                            anyDashProbeOrTransferExpired = true
                            continue
                        }
                        val vProbed = vProbeTotal.takeIf { it > 0L }
                            ?: pair.videoStream.contentLength.takeIf { it > 0L }
                            ?: YouTubeInnerTubeExtractor.extractClenFromStreamUrl(pair.videoStream.streamUrl).takeIf { it > 0L }
                        val aProbed = aProbeTotal.takeIf { it > 0L }
                            ?: pair.audioStream.contentLength.takeIf { it > 0L }
                            ?: YouTubeInnerTubeExtractor.extractClenFromStreamUrl(pair.audioStream.streamUrl).takeIf { it > 0L }

                        val vEst = vProbed ?: 16_000_000L
                        val aEst = aProbed ?: 3_000_000L
                        val combinedEst = vEst + aEst
                        val spaceErr = checkAndReserveStorage(track.id, folderDir, combinedEst + 8_000_000L)
                        if (spaceErr != null) {
                            failureMessage = spaceErr
                            break
                        }

                        val videoStreamWithLen = if (vProbed != null && pair.videoStream.contentLength <= 0L) {
                            pair.videoStream.copy(contentLength = vProbed)
                        } else pair.videoStream
                        val audioStreamWithLen = if (aProbed != null && pair.audioStream.contentLength <= 0L) {
                            pair.audioStream.copy(contentLength = aProbed)
                        } else pair.audioStream

                        speedTracker.reset()
                        val vRes = if (vProbed != null && isDataFileAlreadyComplete(dashVideoFile, vProbed)) {
                            StreamTransferOutcome.Success
                        } else {
                            downloadStreamParallelRange(
                                trackId = track.id,
                                stream = videoStreamWithLen,
                                dataFile = dashVideoFile,
                                folderDir = folderDir,
                                permitLease = permitLease,
                                onPolicyNetworkPause = onPolicyNetworkPause,
                                onRenewWakeLock = ::renewWakeLockIfNeeded,
                                onProgressBytes = { done, tot ->
                                    val now = System.currentTimeMillis()
                                    val prev = lastEmitMs.get()
                                    if (now - prev >= UI_EMIT_INTERVAL_MS && lastEmitMs.compareAndSet(prev, now)) {
                                        val exactV = if (tot > 0L) maxOf(tot, done) else maxOf(vEst, done)
                                        val exactCombined = exactV + aEst
                                        val frac = 0.02f + (done.toDouble() / exactV.toDouble()).toFloat().coerceIn(0f, 1f) * 0.75f
                                        val (spd, eta) = speedTracker.sample(done, exactCombined)
                                        emit(frac, spd, done, exactCombined, eta)
                                    }
                                }
                            )
                        }
                        when (vRes) {
                            StreamTransferOutcome.Cancelled -> {
                                cleanupAllTempFiles()
                                return@withContext LocalDownloadResult.Cancelled
                            }
                            is StreamTransferOutcome.UrlExpired -> {
                                // Keep dashVideoFile + .part metadata so fresh resolve continues the same file!
                                excludedUrls.add(pair.videoStream.streamUrl)
                                failureMessage = vRes.reason
                                encounteredMidDownloadExpiry = true
                                break
                            }
                            is StreamTransferOutcome.Failed -> {
                                excludedUrls.add(pair.videoStream.streamUrl)
                                failureMessage = vRes.reason
                                if (vRes.isStorageError) break
                                continue
                            }
                            StreamTransferOutcome.Success -> Unit
                        }

                        val actualVideoBytes = dashVideoFile.length().coerceAtLeast(vEst)
                        speedTracker.reset(actualVideoBytes)
                        val aRes = if (aProbed != null && isDataFileAlreadyComplete(dashAudioFile, aProbed)) {
                            StreamTransferOutcome.Success
                        } else {
                            downloadStreamParallelRange(
                                trackId = track.id,
                                stream = audioStreamWithLen,
                                dataFile = dashAudioFile,
                                folderDir = folderDir,
                                permitLease = permitLease,
                                onPolicyNetworkPause = onPolicyNetworkPause,
                                onRenewWakeLock = ::renewWakeLockIfNeeded,
                                onProgressBytes = { done, tot ->
                                    val now = System.currentTimeMillis()
                                    val prev = lastEmitMs.get()
                                    if (now - prev >= UI_EMIT_INTERVAL_MS && lastEmitMs.compareAndSet(prev, now)) {
                                        val exactA = if (tot > 0L) maxOf(tot, done) else maxOf(aEst, done)
                                        val exactCombined = actualVideoBytes + exactA
                                        val totalDone = actualVideoBytes + done
                                        val frac = 0.77f + (done.toDouble() / exactA.toDouble()).toFloat().coerceIn(0f, 1f) * 0.16f
                                        val (spd, eta) = speedTracker.sample(totalDone, exactCombined)
                                        emit(frac, spd, totalDone, exactCombined, eta)
                                    }
                                }
                            )
                        }
                        when (aRes) {
                            StreamTransferOutcome.Cancelled -> {
                                cleanupAllTempFiles()
                                return@withContext LocalDownloadResult.Cancelled
                            }
                            is StreamTransferOutcome.UrlExpired -> {
                                excludedUrls.add(pair.audioStream.streamUrl)
                                failureMessage = aRes.reason
                                encounteredMidDownloadExpiry = true
                                break
                            }
                            is StreamTransferOutcome.Failed -> {
                                excludedUrls.add(pair.audioStream.streamUrl)
                                failureMessage = aRes.reason
                                if (aRes.isStorageError) break
                                continue
                            }
                            StreamTransferOutcome.Success -> {
                                val totalRawBytes = dashVideoFile.length() + dashAudioFile.length()
                                emit(0.95f, "Finalizing HD MP4…", totalRawBytes, totalRawBytes, "Muxing", DownloadQueueItemStatus.MUXING)
                                deleteDataAndMeta(partDataFile)
                                val muxed = muxMp4VideoAndAudio(dashVideoFile, dashAudioFile, partDataFile)
                                deleteDataAndMeta(dashVideoFile)
                                deleteDataAndMeta(dashAudioFile)
                                if (muxed && partDataFile.exists() && partDataFile.length() >= MIN_VALID_MEDIA_BYTES &&
                                    verifyMediaFileWithExtractor(partDataFile, isVideo = true)
                                ) {
                                    downloadCompleted = true
                                    resolvedMime = "video/mp4"
                                    break
                                } else {
                                    deleteDataAndMeta(partDataFile)
                                    excludedUrls.add(pair.videoStream.streamUrl)
                                    excludedUrls.add(pair.audioStream.streamUrl)
                                    failureMessage = "HD MP4 mux verification failed"
                                }
                            }
                        }
                    }
                    if (!downloadCompleted && anyDashProbeOrTransferExpired) {
                        encounteredMidDownloadExpiry = true
                    }
                }

                if (downloadCompleted || failureMessage.startsWith("Not enough space", ignoreCase = true)) {
                    break
                }
                val hasPartialDashBytes = dashVideoFile.exists() && dashVideoFile.length() > 0L
                if (encounteredMidDownloadExpiry && hasPartialDashBytes && freshResolveCount < 1) {
                    freshResolveCount++
                    continue
                }

                // Path C: Direct stream candidates (Audio or progressive MP4)
                if (!isCancelled(track.id)) {
                    val candidates = if (isVideo) {
                        ytExtractor.collectVideoDownloadStreamCandidatesAsync(
                            track = track,
                            targetHeight = qualityValue,
                            forceRefresh = forceRefresh,
                            excludedUrls = excludedUrls,
                            excludedClients = excludedClients
                        )
                    } else {
                        ytExtractor.collectDownloadStreamCandidatesAsync(
                            track = track,
                            quality = audioQuality,
                            forceRefresh = forceRefresh,
                            excludedUrls = excludedUrls,
                            excludedClients = excludedClients
                        )
                    }.filter {
                        it.streamUrl.startsWith("http") &&
                            !it.streamUrl.contains(".m3u8", ignoreCase = true) &&
                            it.streamUrl !in excludedUrls
                    }.distinctBy { it.streamUrl }
                        .take(4)

                    if (candidates.isEmpty()) {
                        val attemptDiag = AppDiagnosticLogger.getLatestAttemptForVideo(track.youtubeVideoId)
                            ?.takeIf { !it.succeeded }
                            ?.toShortBannerReason()
                        failureMessage = attemptDiag?.takeIf { it.isNotBlank() }
                            ?: ytExtractor.lastExtractionDiagnostic.takeIf { it.isNotBlank() && !it.startsWith("OK") }
                            ?: "No downloadable stream found for this item"
                    } else {
                        for (candidate in candidates) {
                            if (isCancelled(track.id)) {
                                cleanupAllTempFiles()
                                return@withContext LocalDownloadResult.Cancelled
                            }
                            speedTracker.reset()
                            val outcome = downloadStreamParallelRange(
                                trackId = track.id,
                                stream = candidate,
                                dataFile = partDataFile,
                                folderDir = folderDir,
                                permitLease = permitLease,
                                onPolicyNetworkPause = onPolicyNetworkPause,
                                onRenewWakeLock = ::renewWakeLockIfNeeded,
                                onProgressBytes = { done, total ->
                                    val now = System.currentTimeMillis()
                                    val prev = lastEmitMs.get()
                                    if (now - prev >= UI_EMIT_INTERVAL_MS && lastEmitMs.compareAndSet(prev, now)) {
                                        val exactTotal = if (total > 0L) maxOf(total, done) else done
                                        val frac = if (exactTotal > 0L) {
                                            (done.toDouble() / exactTotal.toDouble()).toFloat().coerceIn(0.02f, 0.99f)
                                        } else 0.1f
                                        val (spd, eta) = speedTracker.sample(done, exactTotal)
                                        emit(frac, spd, done, exactTotal, eta)
                                    }
                                }
                            )
                            when (outcome) {
                                StreamTransferOutcome.Success -> {
                                    if (verifyMediaFileWithExtractor(partDataFile, isVideo)) {
                                        downloadCompleted = true
                                        resolvedMime = canonicalizeMimeType(candidate.mimeType, isVideo)
                                        if (attemptedHdDash && isVideo && qualityValue >= 480) {
                                            val height = inspectVideoHeight(partDataFile)
                                            if (height in 1..400) {
                                                fallbackNotice = "No compatible HD stream, saved 360p instead"
                                            }
                                        }
                                        break
                                    } else {
                                        deleteDataAndMeta(partDataFile)
                                        excludedUrls.add(candidate.streamUrl)
                                        excludedClients.add(candidate.clientName)
                                        failureMessage = "Stream failed media container verification"
                                    }
                                }
                                StreamTransferOutcome.Cancelled -> {
                                    cleanupAllTempFiles()
                                    return@withContext LocalDownloadResult.Cancelled
                                }
                                is StreamTransferOutcome.UrlExpired -> {
                                    // Preserve partDataFile + .part metadata so the next fresh resolve continues missing ranges
                                    // without blacklisting the working extractor client.
                                    excludedUrls.add(candidate.streamUrl)
                                    failureMessage = outcome.reason
                                    break
                                }
                                is StreamTransferOutcome.Failed -> {
                                    excludedUrls.add(candidate.streamUrl)
                                    excludedClients.add(candidate.clientName)
                                    failureMessage = outcome.reason
                                    if (outcome.isStorageError) break
                                }
                            }
                        }
                    }
                }

                if (downloadCompleted || failureMessage.startsWith("Not enough space", ignoreCase = true)) {
                    break
                }
                freshResolveCount++
            }

            if (isCancelled(track.id)) {
                cleanupAllTempFiles()
                return@withContext LocalDownloadResult.Cancelled
            }

            if (!downloadCompleted || !partDataFile.exists() || partDataFile.length() < MIN_VALID_MEDIA_BYTES) {
                val finalReason = if (freshResolveCount >= MAX_FRESH_RESOLVES && !failureMessage.contains("5 resolves", ignoreCase = true)) {
                    "$failureMessage (failed after $MAX_FRESH_RESOLVES fresh resolves)"
                } else {
                    failureMessage
                }
                failureReasons[track.id] = finalReason
                postFailureNotification(failNotifId, track, folder.folderId, formatOption, finalReason)
                AppDiagnosticLogger.logError("DownloadFailed", "${track.title}: $finalReason")
                return@withContext LocalDownloadResult.Failure(finalReason)
            }

            val realExtension = resolveContainerExtension(resolvedMime, isVideo)
            if (!isVideo) {
                // Embed title, artist, album, and cover art tags safely (validated by MediaExtractor)
                runCatching {
                    OfflineMediaStorageHelper.embedAudioTagsAndCoverArtSafely(
                        context = context,
                        httpClient = sharedDownloadHttpClient,
                        audioFile = partDataFile,
                        extension = realExtension,
                        track = track
                    )
                }
            }
            val displayFileName = "$baseFileStem.$realExtension"
            val finalSize = partDataFile.length()
            val now = System.currentTimeMillis()
            val finalSpeed = speedTracker.sample(finalSize, finalSize).first

            // Save to Phone Storage (Music/RoyalYTMusic or Movies/RoyalYTMusic):
            // - Android 10+ (API 29+): MediaStore IS_PENDING=1 -> IS_PENDING=0 + URI verification
            // - Android 7-9 (API 24-28): Public Music/RoyalYTMusic or Movies/RoyalYTMusic + MediaScanner (if granted)
            var storedLocalPath: String? = null
            var storedMediaStoreUri: String? = null

            if (ActiveQualityPolicyHolder.alsoSaveToMediaStore) {
                val publicSaved = OfflineMediaStorageHelper.saveToPublicCollection(
                    context = context,
                    sourceFile = partDataFile,
                    displayName = displayFileName,
                    track = track,
                    mimeType = resolvedMime,
                    isVideo = isVideo
                )
                if (publicSaved != null &&
                    getOfflineMediaSizeBytes(publicSaved.storedPath) >= MIN_VALID_MEDIA_BYTES
                ) {
                    storedLocalPath = publicSaved.storedPath
                    storedMediaStoreUri = publicSaved.mediaStoreUri
                    cleanupAllTempFiles()
                }
            }

            // Fallback to single app-owned copy only when public save is disabled, denied on API < 29, or fails
            if (storedLocalPath == null) {
                val targetFile = File(folderDir, displayFileName)
                if (targetFile.exists()) targetFile.delete()
                val promoted = partDataFile.renameTo(targetFile) || run {
                    try {
                        partDataFile.copyTo(targetFile, overwrite = true)
                        partDataFile.delete()
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
                deleteDataAndMeta(partDataFile)
                deleteDataAndMeta(dashVideoFile)
                deleteDataAndMeta(dashAudioFile)

                if (!promoted || !targetFile.exists() ||
                    !verifyMediaFileWithExtractor(targetFile, isVideo)
                ) {
                    runCatching { if (targetFile.exists()) targetFile.delete() }
                    val msg = "Failed to verify and save file to local storage"
                    failureReasons[track.id] = msg
                    postFailureNotification(failNotifId, track, folder.folderId, formatOption, msg)
                    AppDiagnosticLogger.logError("DownloadPromote", "${track.title}: $msg")
                    return@withContext LocalDownloadResult.Failure(msg)
                }
                storedLocalPath = targetFile.absolutePath
            }

            // Persist in Room ONLY after verification and final storage commit succeed
            musicDao.insertTrackIgnore(track)
            musicDao.updateDownloadStatus(
                trackId = track.id,
                isDownloaded = true,
                localPath = storedLocalPath,
                folderName = folder.name,
                fileSize = finalSize,
                bitrate = qualityValue,
                timestamp = now,
                mediaType = mediaTypeBadge,
                mimeType = resolvedMime,
                mediaStoreUri = storedMediaStoreUri
            )
            musicDao.addTrackToFolder(
                FolderTrackCrossRef(
                    folderId = folder.folderId,
                    trackId = track.id,
                    localFolderFilePath = storedLocalPath,
                    addedAt = now
                )
            )

            emit(
                progress = 1.0f,
                speed = finalSpeed,
                downloadedBytes = finalSize,
                totalBytes = finalSize,
                eta = "Completed",
                status = DownloadQueueItemStatus.COMPLETED
            )

            val updatedTrack = track.copy(
                isDownloaded = true,
                localFilePath = storedLocalPath,
                downloadedFolderName = folder.name,
                fileSizeBytes = finalSize,
                bitrateKbps = qualityValue,
                downloadedMediaType = mediaTypeBadge,
                downloadedMimeType = resolvedMime,
                mediaStoreUri = storedMediaStoreUri,
                downloadedAt = now
            )
            LocalDownloadResult.Success(
                updatedTrack = updatedTrack,
                filePath = storedLocalPath,
                fileSizeBytes = finalSize,
                mimeType = resolvedMime,
                mediaStoreUri = storedMediaStoreUri,
                fallbackNotice = fallbackNotice
            )
        } catch (ce: CancellationException) {
            if (isCancelled(track.id)) {
                cleanupAllTempFiles()
            }
            throw ce
        } catch (e: Exception) {
            if (isCancelled(track.id)) {
                cleanupAllTempFiles()
                return@withContext LocalDownloadResult.Cancelled
            }
            val msg = "Download interrupted (${e.message?.take(80) ?: e.javaClass.simpleName})"
            failureReasons[track.id] = msg
            postFailureNotification(failNotifId, track, folder.folderId, formatOption, msg)
            AppDiagnosticLogger.logError("DownloadException", "${track.title}: $msg", e)
            LocalDownloadResult.Failure(msg)
        } finally {
            cancelActiveCallsForTrack(track.id)
            activeCallsByTrack.remove(track.id)
            pausedIds.remove(track.id)
            cancelledIds.remove(track.id)
            reservedBytesByTrack.remove(track.id)
            lastNotificationMsByTrack.remove(track.id)
            releaseWakeLockSafely(wakeLock)
        }
    }

    private fun canonicalizeMimeType(rawMime: String, isVideo: Boolean): String {
        val lower = rawMime.substringBefore(';').trim().lowercase(Locale.US)
        return if (isVideo) {
            when {
                lower.contains("webm") -> "video/webm"
                else -> "video/mp4"
            }
        } else {
            when {
                lower.contains("mpeg") || lower.contains("mp3") -> "audio/mpeg"
                lower.contains("webm") || lower.contains("opus") -> "audio/webm"
                lower.contains("ogg") -> "audio/ogg"
                else -> "audio/mp4"
            }
        }
    }

    private fun resolveContainerExtension(mimeType: String, isVideo: Boolean): String {
        val lower = mimeType.lowercase(Locale.US)
        return if (isVideo) {
            if (lower.contains("webm")) "webm" else "mp4"
        } else {
            when {
                lower.contains("mpeg") || lower.contains("mp3") -> "mp3"
                lower.contains("ogg") -> "ogg"
                lower.contains("webm") || lower.contains("opus") -> "webm"
                else -> "m4a"
            }
        }
    }

    private sealed class StreamTransferOutcome {
        data object Success : StreamTransferOutcome()
        data object Cancelled : StreamTransferOutcome()
        data class UrlExpired(val httpCode: Int, val reason: String) : StreamTransferOutcome()
        data class Failed(val reason: String, val isStorageError: Boolean = false) : StreamTransferOutcome()
    }

    private suspend fun waitWhilePausedReleasingPermit(
        trackId: String,
        permitLease: ConcurrencyPermitLease?
    ) {
        if (!isPaused(trackId) || isCancelled(trackId)) return
        permitLease?.releaseWhilePaused()
        try {
            while (isPaused(trackId) && !isCancelled(trackId)) {
                delay(250L)
            }
        } finally {
            permitLease?.reacquireOnResume()
        }
    }

    private fun buildStreamRequest(
        stream: ResolvedAudioStream,
        isYouTubeHost: Boolean,
        rangeHeader: String?
    ): Request {
        val reqBuilder = Request.Builder()
            .url(stream.streamUrl)
            .header("User-Agent", stream.userAgent)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .header("Connection", "keep-alive")

        if (stream.referer.isNotBlank()) reqBuilder.header("Referer", stream.referer)
        if (stream.origin.isNotBlank()) reqBuilder.header("Origin", stream.origin)
        if (isYouTubeHost && stream.cookieHeader.isNotBlank()) {
            val upper = stream.streamUrl.uppercase(Locale.US)
            if (!upper.contains("C=ANDROID_VR") && !upper.contains("C=IOS") && !upper.contains("C=ANDROID&")) {
                reqBuilder.header("Cookie", stream.cookieHeader)
            }
        }
        val streamAuth = stream.authorizationHeader
        if (!streamAuth.isNullOrBlank()) {
            reqBuilder.header("Authorization", streamAuth)
        }
        if (!rangeHeader.isNullOrBlank()) {
            reqBuilder.header("Range", rangeHeader)
        }
        return reqBuilder.build()
    }

    private data class ProbeResult(
        val totalBytes: Long,
        val supportsRange: Boolean,
        val httpCode: Int = 0,
        val isTransientNetworkError: Boolean = false
    )

    /**
     * Probes total file size and Range support using a 1-byte Range request (`Range: bytes=0-0`),
     * with `HEAD` fallback only if Range returned 200 without Content-Range.
     * Negative `totalBytes` carries `-httpCode` on HTTP 401/403/404/410/429/5xx errors.
     */
    private fun probeTotalSizeBytes(stream: ResolvedAudioStream, isYouTubeHost: Boolean): ProbeResult {
        var getReturned200 = false
        var sawTransientNetworkError = false
        val req = buildStreamRequest(stream, isYouTubeHost, rangeHeader = "bytes=0-0")
        try {
            sharedDownloadHttpClient.newCall(req).execute().use { resp ->
                if (resp.code == 403 || resp.code == 410 || resp.code == 401 || resp.code == 404) {
                    return ProbeResult(-resp.code.toLong(), supportsRange = false, httpCode = resp.code)
                }
                val crTotal = resp.header("Content-Range")
                    ?.substringAfter('/', "")
                    ?.trim()
                    ?.toLongOrNull()
                    ?.takeIf { it > 0L }
                if (crTotal != null) {
                    return ProbeResult(crTotal, supportsRange = true, httpCode = resp.code)
                }
                if (resp.code == 206) {
                    val cl = resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                    if (cl != null) return ProbeResult(cl, supportsRange = true, httpCode = 206)
                }
                if (resp.code == 200) {
                    getReturned200 = true
                    val cl = resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L } ?: 0L
                    val acceptsRanges = resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                    if (cl > 0L) return ProbeResult(cl, supportsRange = acceptsRanges, httpCode = 200)
                    val isSingleUseTunnel = stream.clientName.contains("Cobalt", ignoreCase = true) ||
                        stream.clientName.contains("WebDL", ignoreCase = true)
                    if (isSingleUseTunnel) {
                        return ProbeResult(stream.contentLength.coerceAtLeast(0L), supportsRange = false, httpCode = 200)
                    }
                }
                if (!resp.isSuccessful) {
                    return ProbeResult(-resp.code.toLong(), supportsRange = false, httpCode = resp.code)
                }
            }
        } catch (e: Exception) {
            if (isTransientNetworkException(e)) {
                sawTransientNetworkError = true
                evictStaleDownloadSocketsIfNeeded()
            }
        }

        return try {
            val headBuilder = Request.Builder()
                .url(stream.streamUrl)
                .head()
                .header("User-Agent", stream.userAgent)
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
            if (stream.referer.isNotBlank()) headBuilder.header("Referer", stream.referer)
            if (stream.origin.isNotBlank()) headBuilder.header("Origin", stream.origin)
            sharedDownloadHttpClient.newCall(headBuilder.build()).execute().use { resp ->
                if (!getReturned200 && (resp.code == 403 || resp.code == 410 || resp.code == 401 || resp.code == 404)) {
                    return ProbeResult(-resp.code.toLong(), supportsRange = false, httpCode = resp.code)
                }
                if (getReturned200 && !resp.isSuccessful) {
                    return ProbeResult(0L, supportsRange = false, httpCode = 200)
                }
                val cl = resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L } ?: 0L
                val acceptsRanges = resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                ProbeResult(cl, supportsRange = acceptsRanges, httpCode = if (getReturned200) 200 else resp.code)
            }
        } catch (e: Exception) {
            if (getReturned200) {
                return ProbeResult(0L, supportsRange = false, httpCode = 200)
            }
            val transient = sawTransientNetworkError || isTransientNetworkException(e)
            if (transient) evictStaleDownloadSocketsIfNeeded()
            ProbeResult(0L, supportsRange = false, httpCode = 0, isTransientNetworkError = transient)
        }
    }

    private suspend fun probeTotalSizeBytesWithHandoff(
        trackId: String,
        stream: ResolvedAudioStream,
        isYouTubeHost: Boolean,
        permitLease: ConcurrencyPermitLease? = null,
        onPolicyNetworkPause: (suspend (String, Boolean) -> Unit)? = null,
        onWaitingStatus: ((String) -> Unit)? = null
    ): ProbeResult {
        var attempt = 0
        var lastResult = ProbeResult(0L, supportsRange = false)
        while (attempt < 3) {
            if (isCancelled(trackId)) return ProbeResult(0L, supportsRange = false)
            if (!isNetworkAllowedAndOnline()) {
                awaitNetworkOrPauseCleanly(
                    trackId = trackId,
                    permitLease = permitLease,
                    onWaitingStatus = onWaitingStatus,
                    onPolicyNetworkPause = onPolicyNetworkPause
                )
                if (isCancelled(trackId)) return ProbeResult(0L, supportsRange = false)
            }
            val res = probeTotalSizeBytes(stream, isYouTubeHost)
            lastResult = res
            if (!res.isTransientNetworkError || res.totalBytes != 0L) {
                return res
            }
            attempt++
            if (attempt < 3) {
                evictStaleDownloadSocketsIfNeeded()
                delay(500L * attempt)
                awaitNetworkOrPauseCleanly(
                    trackId = trackId,
                    permitLease = permitLease,
                    handoffWaitMs = 12_000L,
                    onWaitingStatus = onWaitingStatus,
                    onPolicyNetworkPause = onPolicyNetworkPause
                )
            }
        }
        return lastResult
    }

    /**
     * High-speed 6-connection parallel Range downloader (8 MB parts) writing directly into a
     * pre-sized file with `RandomAccessFile`/`FileChannel` at exact byte offsets and persisting
     * finished parts in a small `.part` metadata file for exact resume across pause, app kill,
     * network loss/switch (Mobile Data <-> Wi-Fi), or mid-download URL expiration.
     */
    private suspend fun downloadStreamParallelRange(
        trackId: String,
        stream: ResolvedAudioStream,
        dataFile: File,
        folderDir: File,
        permitLease: ConcurrencyPermitLease?,
        onPolicyNetworkPause: (suspend (String, Boolean) -> Unit)? = null,
        onRenewWakeLock: () -> Unit,
        onProgressBytes: (Long, Long) -> Unit
    ): StreamTransferOutcome {
        val isYouTubeHost = stream.streamUrl.contains("googlevideo.com", ignoreCase = true) ||
            stream.streamUrl.contains("youtube.com", ignoreCase = true)

        val probe = probeTotalSizeBytesWithHandoff(
            trackId = trackId,
            stream = stream,
            isYouTubeHost = isYouTubeHost,
            permitLease = permitLease,
            onPolicyNetworkPause = onPolicyNetworkPause
        )
        val probedTotal = probe.totalBytes
        val probedRange = probe.supportsRange
        if (probedTotal < 0L) {
            val httpCode = (-probedTotal).toInt()
            return StreamTransferOutcome.UrlExpired(
                httpCode = httpCode,
                reason = "1-byte Range probe failed with HTTP $httpCode (${stream.clientName})"
            )
        }
        if (probe.isTransientNetworkError && probedTotal == 0L) {
            return StreamTransferOutcome.UrlExpired(
                httpCode = 0,
                reason = "Network switched during stream probe (${stream.clientName})"
            )
        }

        val expectedTotal = probedTotal.takeIf { it > 0L }
            ?: stream.contentLength.takeIf { it > 0L }
            ?: YouTubeInnerTubeExtractor.extractClenFromStreamUrl(stream.streamUrl).takeIf { it > 0L }
            ?: 0L
        val supportsRange = probedRange || (isYouTubeHost && probedTotal > 0L)

        if (expectedTotal <= 0L) {
            return downloadStreamSingleConnectionFallback(
                trackId = trackId,
                stream = stream,
                dataFile = dataFile,
                folderDir = folderDir,
                permitLease = permitLease,
                onPolicyNetworkPause = onPolicyNetworkPause,
                onRenewWakeLock = onRenewWakeLock,
                onProgressBytes = onProgressBytes
            )
        }

        if (!supportsRange) {
            return downloadStreamSingleConnectionFallback(
                trackId = trackId,
                stream = stream,
                dataFile = dataFile,
                folderDir = folderDir,
                permitLease = permitLease,
                onPolicyNetworkPause = onPolicyNetworkPause,
                onRenewWakeLock = onRenewWakeLock,
                onProgressBytes = onProgressBytes
            )
        }

        val spaceErr = checkAndReserveStorage(trackId, folderDir, expectedTotal + 4L * 1024L * 1024L)
        if (spaceErr != null) {
            return StreamTransferOutcome.Failed(spaceErr, isStorageError = true)
        }

        val partCount = ((expectedTotal + PART_CHUNK_BYTES - 1L) / PART_CHUNK_BYTES).toInt().coerceAtLeast(1)
        val completedParts = loadCompletedPartsFromMeta(dataFile, expectedTotal, PART_CHUNK_BYTES)

        if (completedParts.size >= partCount && dataFile.exists() && dataFile.length() == expectedTotal) {
            onProgressBytes(expectedTotal, expectedTotal)
            return StreamTransferOutcome.Success
        }

        // Pre-size target data file cleanly using RandomAccessFile if not already matching
        try {
            if (!dataFile.exists() || dataFile.length() != expectedTotal) {
                completedParts.clear()
                dataFile.parentFile?.mkdirs()
                RandomAccessFile(dataFile, "rw").use { raf ->
                    raf.setLength(expectedTotal)
                }
                savePartMetadataAtomic(dataFile, expectedTotal, PART_CHUNK_BYTES, completedParts)
            }
        } catch (e: Exception) {
            return StreamTransferOutcome.Failed("Cannot allocate space: ${e.message ?: e.javaClass.simpleName}", isStorageError = true)
        }

        fun partByteLength(partIndex: Int): Long {
            val start = partIndex.toLong() * PART_CHUNK_BYTES
            val end = minOf(start + PART_CHUNK_BYTES - 1L, expectedTotal - 1L)
            return (end - start + 1L).coerceAtLeast(0L)
        }

        val completedBytesAtomic = AtomicLong(completedParts.sumOf { partByteLength(it) })
        val inFlightByPart = ConcurrentHashMap<Int, Long>()
        val queueLock = Any()
        val pendingParts = ArrayDeque<Int>().apply {
            for (idx in 0 until partCount) {
                if (idx !in completedParts) addLast(idx)
            }
        }
        val partFailureCounts = ConcurrentHashMap<Int, Int>()

        val abortOutcome = AtomicReference<StreamTransferOutcome?>(null)
        val serverRefusedRange = AtomicBoolean(false)
        val pauseGateMutex = Mutex()
        val networkWaitMutex = Mutex()

        fun reportCombinedProgress() {
            var inFlightSum = 0L
            for (v in inFlightByPart.values) {
                inFlightSum += v
            }
            val totalDone = (completedBytesAtomic.get() + inFlightSum).coerceIn(0L, expectedTotal)
            onProgressBytes(totalDone, expectedTotal)
        }

        reportCombinedProgress()

        val workerCount = minOf(PARALLEL_RANGE_CONNECTIONS, pendingParts.size).coerceAtLeast(1)
        coroutineScope {
            repeat(workerCount) {
                launch(Dispatchers.IO) {
                    val buffer = ByteArray(IO_BUFFER_BYTES)
                    while (abortOutcome.get() == null && !serverRefusedRange.get()) {
                        currentCoroutineContext().ensureActive()
                        if (isCancelled(trackId)) {
                            abortOutcome.compareAndSet(null, StreamTransferOutcome.Cancelled)
                            return@launch
                        }
                        if (isPaused(trackId)) {
                            // Coordinate single permit release across parallel workers while paused
                            pauseGateMutex.withLock {
                                waitWhilePausedReleasingPermit(trackId, permitLease)
                            }
                            if (isCancelled(trackId)) {
                                abortOutcome.compareAndSet(null, StreamTransferOutcome.Cancelled)
                                return@launch
                            }
                        }

                        if (!isNetworkAllowedAndOnline()) {
                            val recovered = networkWaitMutex.withLock {
                                awaitNetworkOrPauseCleanly(
                                    trackId = trackId,
                                    permitLease = null,
                                    handoffWaitMs = 10_000L,
                                    onPolicyNetworkPause = onPolicyNetworkPause
                                )
                            }
                            if (isPaused(trackId)) {
                                pauseGateMutex.withLock {
                                    waitWhilePausedReleasingPermit(trackId, permitLease)
                                }
                            } else if (!recovered && !isCancelled(trackId)) {
                                abortOutcome.compareAndSet(
                                    null,
                                    StreamTransferOutcome.Failed("No active network connection")
                                )
                                return@launch
                            }
                            if (isCancelled(trackId)) {
                                abortOutcome.compareAndSet(null, StreamTransferOutcome.Cancelled)
                                return@launch
                            }
                        }

                        val partIndex = synchronized(queueLock) {
                            if (pendingParts.isEmpty()) null else pendingParts.removeFirst()
                        } ?: return@launch

                        onRenewWakeLock()

                        val partStart = partIndex.toLong() * PART_CHUNK_BYTES
                        val partEnd = minOf(partStart + PART_CHUNK_BYTES - 1L, expectedTotal - 1L)
                        val expectedPartLen = partEnd - partStart + 1L

                        val req = buildStreamRequest(
                            stream = stream,
                            isYouTubeHost = isYouTubeHost,
                            rangeHeader = "bytes=$partStart-$partEnd"
                        )
                        val call = sharedDownloadHttpClient.newCall(req)
                        registerActiveCall(trackId, call)

                        var partCompleted = false
                        try {
                            call.execute().use { response ->
                                if (isCancelled(trackId)) {
                                    abortOutcome.compareAndSet(null, StreamTransferOutcome.Cancelled)
                                    return@use
                                }

                                // Mid-download URL expiry (403/410/401/404) -> trigger fresh resolve immediately
                                // (Also handles IP change on Wi-Fi <-> Mobile Data handoff cleanly while keeping .part!)
                                if (response.code == 403 || response.code == 410 || response.code == 401 || response.code == 404) {
                                    abortOutcome.compareAndSet(
                                        null,
                                        StreamTransferOutcome.UrlExpired(
                                            httpCode = response.code,
                                            reason = "Stream URL expired (HTTP ${response.code})"
                                        )
                                    )
                                    cancelActiveCallsForTrack(trackId)
                                    return@use
                                }

                                if (response.code == 200 && partCount > 1) {
                                    // Server ignored Range header; fall back cleanly to single stream
                                    serverRefusedRange.set(true)
                                    cancelActiveCallsForTrack(trackId)
                                    return@use
                                }

                                if (response.code != 206 && response.code != 200) {
                                    val tries = (partFailureCounts[partIndex] ?: 0) + 1
                                    partFailureCounts[partIndex] = tries
                                    if (tries >= 4) {
                                        abortOutcome.compareAndSet(
                                            null,
                                            StreamTransferOutcome.Failed("Server returned HTTP ${response.code}")
                                        )
                                        cancelActiveCallsForTrack(trackId)
                                    } else {
                                        synchronized(queueLock) { pendingParts.addLast(partIndex) }
                                        delay(350L * tries)
                                    }
                                    return@use
                                }

                                val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.US)
                                if (contentType.startsWith("text/") || contentType.contains("json") || contentType.contains("html")) {
                                    abortOutcome.compareAndSet(
                                        null,
                                        StreamTransferOutcome.UrlExpired(
                                            httpCode = response.code,
                                            reason = "Stream returned non-media response"
                                        )
                                    )
                                    cancelActiveCallsForTrack(trackId)
                                    return@use
                                }

                                val body = response.body ?: run {
                                    val tries = (partFailureCounts[partIndex] ?: 0) + 1
                                    partFailureCounts[partIndex] = tries
                                    if (tries >= 4) {
                                        abortOutcome.compareAndSet(null, StreamTransferOutcome.Failed("Empty stream response"))
                                        cancelActiveCallsForTrack(trackId)
                                    } else {
                                        synchronized(queueLock) { pendingParts.addLast(partIndex) }
                                    }
                                    return@use
                                }

                                var writtenForPart = 0L
                                RandomAccessFile(dataFile, "rw").use { raf ->
                                    val channel = raf.channel
                                    body.byteStream().use { input ->
                                        while (writtenForPart < expectedPartLen) {
                                            currentCoroutineContext().ensureActive()
                                            if (isCancelled(trackId)) {
                                                abortOutcome.compareAndSet(null, StreamTransferOutcome.Cancelled)
                                                return@use
                                            }
                                            if (isPaused(trackId)) {
                                                // Re-queue unfinished part cleanly so resume fetches only missing ranges
                                                inFlightByPart.remove(partIndex)
                                                synchronized(queueLock) { pendingParts.addFirst(partIndex) }
                                                return@use
                                            }
                                            if (abortOutcome.get() != null || serverRefusedRange.get()) {
                                                return@use
                                            }

                                            val remainingForPart = (expectedPartLen - writtenForPart)
                                                .coerceAtMost(buffer.size.toLong())
                                                .toInt()
                                            val read = input.read(buffer, 0, remainingForPart)
                                            if (read == -1) break

                                            val byteBuf = ByteBuffer.wrap(buffer, 0, read)
                                            var writeOffset = partStart + writtenForPart
                                            while (byteBuf.hasRemaining()) {
                                                val wrote = channel.write(byteBuf, writeOffset)
                                                if (wrote > 0) {
                                                    writeOffset += wrote
                                                }
                                            }
                                            writtenForPart += read
                                            inFlightByPart[partIndex] = writtenForPart
                                            reportCombinedProgress()
                                        }
                                    }
                                }

                                if (writtenForPart >= expectedPartLen) {
                                    partCompleted = true
                                    inFlightByPart.remove(partIndex)
                                    completedBytesAtomic.addAndGet(expectedPartLen)
                                    synchronized(queueLock) {
                                        completedParts.add(partIndex)
                                        savePartMetadataAtomic(dataFile, expectedTotal, PART_CHUNK_BYTES, completedParts)
                                    }
                                    reportCombinedProgress()
                                } else if (!isPaused(trackId) && !isCancelled(trackId) && abortOutcome.get() == null) {
                                    inFlightByPart.remove(partIndex)
                                    evictStaleDownloadSocketsIfNeeded()
                                    val tries = (partFailureCounts[partIndex] ?: 0) + 1
                                    partFailureCounts[partIndex] = tries
                                    if (tries >= 5) {
                                        abortOutcome.compareAndSet(
                                            null,
                                            StreamTransferOutcome.UrlExpired(
                                                httpCode = 206,
                                                reason = "Range part truncated before completion"
                                            )
                                        )
                                        cancelActiveCallsForTrack(trackId)
                                    } else {
                                        synchronized(queueLock) { pendingParts.addLast(partIndex) }
                                        delay(350L * tries)
                                    }
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            inFlightByPart.remove(partIndex)
                            if (isCancelled(trackId)) {
                                abortOutcome.compareAndSet(null, StreamTransferOutcome.Cancelled)
                                return@launch
                            }
                            if (abortOutcome.get() != null || serverRefusedRange.get()) {
                                return@launch
                            }
                            if (isTransientNetworkException(e)) {
                                evictStaleDownloadSocketsIfNeeded()
                                networkWaitMutex.withLock {
                                    awaitNetworkOrPauseCleanly(
                                        trackId = trackId,
                                        permitLease = null,
                                        handoffWaitMs = 10_000L,
                                        onPolicyNetworkPause = onPolicyNetworkPause
                                    )
                                }
                                if (isPaused(trackId)) {
                                    pauseGateMutex.withLock {
                                        waitWhilePausedReleasingPermit(trackId, permitLease)
                                    }
                                    synchronized(queueLock) { pendingParts.addFirst(partIndex) }
                                    continue
                                }
                            }
                            val tries = (partFailureCounts[partIndex] ?: 0) + 1
                            partFailureCounts[partIndex] = tries
                            if (tries >= 6) {
                                // Trigger UrlExpired so a fresh resolve binds cleanly to the new Wi-Fi/Cellular IP
                                // while preserving all already-downloaded 8 MB `.part` chunks!
                                abortOutcome.compareAndSet(
                                    null,
                                    StreamTransferOutcome.UrlExpired(
                                        httpCode = 0,
                                        reason = "Network switch interrupted transfer (${e.message?.take(50) ?: e.javaClass.simpleName})"
                                    )
                                )
                                cancelActiveCallsForTrack(trackId)
                            } else {
                                synchronized(queueLock) { pendingParts.addLast(partIndex) }
                                delay(450L * tries)
                            }
                        } finally {
                            unregisterActiveCall(trackId, call)
                            if (!partCompleted) {
                                inFlightByPart.remove(partIndex)
                            }
                        }
                    }
                }
            }
        }

        if (serverRefusedRange.get()) {
            deleteDataAndMeta(dataFile)
            return downloadStreamSingleConnectionFallback(
                trackId = trackId,
                stream = stream,
                dataFile = dataFile,
                folderDir = folderDir,
                permitLease = permitLease,
                onPolicyNetworkPause = onPolicyNetworkPause,
                onRenewWakeLock = onRenewWakeLock,
                onProgressBytes = onProgressBytes
            )
        }

        val failed = abortOutcome.get()
        if (failed != null) return failed
        if (isCancelled(trackId)) return StreamTransferOutcome.Cancelled

        val allDone = synchronized(queueLock) { completedParts.size >= partCount }
        return if (allDone && dataFile.exists() && dataFile.length() >= expectedTotal) {
            onProgressBytes(expectedTotal, expectedTotal)
            StreamTransferOutcome.Success
        } else {
            StreamTransferOutcome.Failed("Download ended with missing ranges")
        }
    }

    /**
     * Fallback single-connection transfer with automatic Mobile Data / Wi-Fi Range-append recovery.
     */
    private suspend fun downloadStreamSingleConnectionFallback(
        trackId: String,
        stream: ResolvedAudioStream,
        dataFile: File,
        folderDir: File,
        permitLease: ConcurrencyPermitLease?,
        onPolicyNetworkPause: (suspend (String, Boolean) -> Unit)? = null,
        onRenewWakeLock: () -> Unit,
        onProgressBytes: (Long, Long) -> Unit
    ): StreamTransferOutcome {
        val isYouTubeHost = stream.streamUrl.contains("googlevideo.com", ignoreCase = true) ||
            stream.streamUrl.contains("youtube.com", ignoreCase = true)
        var bytesWritten = if (dataFile.exists()) dataFile.length().coerceAtLeast(0L) else 0L
        var networkAttempts = 0
        var lastErrorMsg = "Network interrupted"

        while (networkAttempts < 4) {
            onRenewWakeLock()
            if (isCancelled(trackId)) return StreamTransferOutcome.Cancelled
            waitWhilePausedReleasingPermit(trackId, permitLease)
            if (isCancelled(trackId)) return StreamTransferOutcome.Cancelled
            if (!isNetworkAllowedAndOnline()) {
                awaitNetworkOrPauseCleanly(
                    trackId = trackId,
                    permitLease = permitLease,
                    handoffWaitMs = 10_000L,
                    onPolicyNetworkPause = onPolicyNetworkPause
                )
            }
            if (isCancelled(trackId)) return StreamTransferOutcome.Cancelled

            val rangeHdr = if (bytesWritten > 0L) "bytes=$bytesWritten-" else null
            val req = buildStreamRequest(stream, isYouTubeHost, rangeHeader = rangeHdr)
            val call = sharedDownloadHttpClient.newCall(req)
            registerActiveCall(trackId, call)

            try {
                call.execute().use { response ->
                    if (isCancelled(trackId)) return StreamTransferOutcome.Cancelled
                    if (response.code == 403 || response.code == 410 || response.code == 401 || response.code == 404) {
                        return StreamTransferOutcome.UrlExpired(response.code, "Stream URL expired (HTTP ${response.code})")
                    }
                    if (!response.isSuccessful && response.code != 206) {
                        return StreamTransferOutcome.Failed("Server returned HTTP ${response.code}")
                    }
                    val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.US)
                    if (contentType.startsWith("text/") || contentType.contains("json") || contentType.contains("html")) {
                        deleteDataAndMeta(dataFile)
                        return StreamTransferOutcome.UrlExpired(response.code, "Stream returned non-media response")
                    }
                    val body = response.body ?: return StreamTransferOutcome.Failed("Empty stream response")
                    val appendMode = response.code == 206 && bytesWritten > 0L
                    if (!appendMode) bytesWritten = 0L

                    val responseLen = response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                        ?: body.contentLength().takeIf { it > 0L }
                        ?: 0L
                    val totalExpected = if (appendMode && responseLen > 0L) bytesWritten + responseLen else responseLen
                    if (totalExpected > 0L) {
                        val spaceErr = checkAndReserveStorage(trackId, folderDir, (totalExpected - bytesWritten).coerceAtLeast(0L) + 4L * 1024L * 1024L)
                        if (spaceErr != null) return StreamTransferOutcome.Failed(spaceErr, isStorageError = true)
                    }

                    body.byteStream().use { input ->
                        FileOutputStream(dataFile, appendMode).use { output ->
                            val buffer = ByteArray(IO_BUFFER_BYTES)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                if (isCancelled(trackId)) {
                                    output.flush()
                                    return StreamTransferOutcome.Cancelled
                                }
                                if (isPaused(trackId)) {
                                    output.flush()
                                    waitWhilePausedReleasingPermit(trackId, permitLease)
                                    if (isCancelled(trackId)) return StreamTransferOutcome.Cancelled
                                }
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                bytesWritten += read
                                onProgressBytes(bytesWritten, totalExpected.coerceAtLeast(bytesWritten))
                            }
                            output.flush()
                        }
                    }

                    return if (bytesWritten >= MIN_VALID_MEDIA_BYTES) {
                        StreamTransferOutcome.Success
                    } else {
                        StreamTransferOutcome.Failed("Downloaded stream was empty or incomplete")
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (isCancelled(trackId)) return StreamTransferOutcome.Cancelled
                lastErrorMsg = "Network interrupted: ${e.message?.take(60) ?: e.javaClass.simpleName}"
                if (isTransientNetworkException(e) && networkAttempts < 3) {
                    evictStaleDownloadSocketsIfNeeded()
                    val wasAllowed = awaitNetworkOrPauseCleanly(
                        trackId = trackId,
                        permitLease = permitLease,
                        handoffWaitMs = 10_000L,
                        onPolicyNetworkPause = onPolicyNetworkPause
                    )
                    if (!wasAllowed && isCancelled(trackId)) return StreamTransferOutcome.Cancelled
                    if (!isPaused(trackId)) networkAttempts++
                    delay(500L)
                    continue
                }
                return StreamTransferOutcome.Failed(lastErrorMsg)
            } finally {
                unregisterActiveCall(trackId, call)
            }
        }
        return StreamTransferOutcome.Failed(lastErrorMsg)
    }

    fun verifyMediaFileWithExtractor(file: File, isVideo: Boolean): Boolean =
        OfflineMediaStorageHelper.verifyMediaFileWithExtractor(context, file, isVideo)

    fun verifyMediaPathOrUriWithExtractor(pathOrUri: String, isVideo: Boolean): Boolean =
        OfflineMediaStorageHelper.verifyMediaPathOrUriWithExtractor(context, pathOrUri, isVideo)

    private fun inspectVideoHeight(file: File): Int =
        OfflineMediaStorageHelper.inspectVideoHeight(file)

    /**
     * Verifies H.264/HEVC + AAC compatibility and muxes separate video + audio into an `.mp4` container.
     */
    private fun muxMp4VideoAndAudio(
        videoFile: File,
        audioFile: File,
        outputFile: File
    ): Boolean {
        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var started = false
        return try {
            if (!videoFile.exists() || videoFile.length() < MIN_VALID_MEDIA_BYTES ||
                !audioFile.exists() || audioFile.length() < MIN_VALID_MEDIA_BYTES
            ) {
                return false
            }
            videoExtractor = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
            audioExtractor = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }

            var vTrack = -1
            var vFormat: MediaFormat? = null
            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty().lowercase(Locale.US)
                if (mime == "video/avc" || mime == "video/mp4v-es" || mime == "video/hevc") {
                    vTrack = i
                    vFormat = fmt
                    break
                }
            }

            var aTrack = -1
            var aFormat: MediaFormat? = null
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty().lowercase(Locale.US)
                if (mime == "audio/mp4a-latm" || mime == "audio/aac") {
                    aTrack = i
                    aFormat = fmt
                    break
                }
            }
            if (vTrack < 0 || vFormat == null || aTrack < 0 || aFormat == null) return false

            videoExtractor.selectTrack(vTrack)
            audioExtractor.selectTrack(aTrack)

            if (outputFile.exists()) outputFile.delete()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxVideo = muxer.addTrack(vFormat)
            val muxAudio = muxer.addTrack(aFormat)
            muxer.start()
            started = true

            val maxVideoSample = if (vFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                runCatching { vFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
            } else 0
            val maxAudioSample = if (aFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                runCatching { aFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
            } else 0
            val bufferCapacity = maxOf(2 * 1024 * 1024, maxVideoSample, maxAudioSample)
            val buffer = ByteBuffer.allocateDirect(bufferCapacity)
            val info = MediaCodec.BufferInfo()

            var lastVideoPtsUs = -1L
            videoExtractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            while (true) {
                buffer.clear()
                val size = videoExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                val rawPts = videoExtractor.sampleTime.coerceAtLeast(0L)
                val monotonicPts = if (lastVideoPtsUs < 0L) rawPts else maxOf(lastVideoPtsUs + 1L, rawPts)
                lastVideoPtsUs = monotonicPts
                info.offset = 0
                info.size = size
                info.presentationTimeUs = monotonicPts
                info.flags = if ((videoExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else 0
                muxer.writeSampleData(muxVideo, buffer, info)
                videoExtractor.advance()
            }

            var lastAudioPtsUs = -1L
            audioExtractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            while (true) {
                buffer.clear()
                val size = audioExtractor.readSampleData(buffer, 0)
                if (size < 0) break
                val rawPts = audioExtractor.sampleTime.coerceAtLeast(0L)
                val monotonicPts = if (lastAudioPtsUs < 0L) rawPts else maxOf(lastAudioPtsUs + 1L, rawPts)
                lastAudioPtsUs = monotonicPts
                info.offset = 0
                info.size = size
                info.presentationTimeUs = monotonicPts
                info.flags = if ((audioExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else 0
                muxer.writeSampleData(muxAudio, buffer, info)
                audioExtractor.advance()
            }

            muxer.stop()
            started = false
            outputFile.exists() && outputFile.length() >= MIN_VALID_MEDIA_BYTES
        } catch (e: Exception) {
            AppDiagnosticLogger.logError("MediaMuxer", "Failed muxing MP4 streams", e)
            false
        } finally {
            runCatching { if (started) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor?.release() }
            runCatching { audioExtractor?.release() }
        }
    }

    fun deleteMediaStoreEntryIfPresent(mediaStoreUriString: String?) =
        OfflineMediaStorageHelper.deleteMediaStoreEntryIfPresent(context, mediaStoreUriString)

    private fun sanitizeSegment(raw: String, fallback: String, maxLen: Int): String =
        DownloadNotificationHelpers.sanitizeSegment(raw, fallback, maxLen)

    private fun acquireDownloadWakeLock(): PowerManager.WakeLock? {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RoyalYTMusic::LocalDownload")?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun releaseWakeLockSafely(wl: PowerManager.WakeLock?) {
        try {
            if (wl?.isHeld == true) wl.release()
        } catch (_: Exception) {
        }
    }

    private fun ensureNotificationChannel() {
        NotificationChannelManager.createAllChannels(context)
    }

    private fun postProgressNotificationThrottled(notificationId: Int, info: DownloadProgressInfo) {
        val isTerminal = info.status == DownloadQueueItemStatus.COMPLETED ||
            info.status == DownloadQueueItemStatus.FAILED
        val now = System.currentTimeMillis()
        if (!isTerminal) {
            val prev = lastNotificationMsByTrack[info.trackId] ?: 0L
            if (now - prev < NOTIFICATION_THROTTLE_MS) return
            lastNotificationMsByTrack[info.trackId] = now
        }
        DownloadNotificationHelpers.postProgressNotification(
            context = context,
            notificationId = notificationId,
            info = info,
            largeIcon = getLargeNotificationIcon()
        )
    }

    /**
     * Posts a clear failure notification `"Could not save <title>: <reason>"` with a Retry action button.
     */
    fun postFailureNotification(
        notificationId: Int,
        track: TrackEntity,
        folderId: Long,
        formatOption: DownloadFormatOption,
        reason: String
    ) {
        DownloadNotificationHelpers.postFailureNotification(
            context = context,
            notificationId = notificationId,
            track = track,
            folderId = folderId,
            formatOption = formatOption,
            reason = reason,
            largeIcon = getLargeNotificationIcon(),
            retryAction = ACTION_RETRY_FAILED_DOWNLOAD,
            extraTrackId = EXTRA_TRACK_ID,
            extraFolderId = EXTRA_FOLDER_ID,
            extraFormatId = EXTRA_FORMAT_ID
        )
    }

    private fun cancelNotification(notificationId: Int) {
        DownloadNotificationHelpers.cancelNotification(context, notificationId)
    }
}
