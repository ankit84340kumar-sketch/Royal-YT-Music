package com.royalyt.music.data.repository

import com.royalyt.music.data.local.*
import com.royalyt.music.data.remote.*
import com.royalyt.music.data.repository.*
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.NotificationChannelManager

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

enum class DownloadQueueItemStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    MUXING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class DownloadProgressInfo(
    val trackId: String,
    val trackTitle: String,
    val artistName: String,
    val thumbnailUrl: String,
    val folderName: String,
    val progress: Float,
    val speedLabel: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val etaLabel: String = "",
    val formatBadge: String = "MP3",
    val status: DownloadQueueItemStatus = DownloadQueueItemStatus.DOWNLOADING
) {
    val percentageInt: Int
        get() = (progress.coerceIn(0f, 1f) * 100f).toInt()

    val sizeProgressLabel: String
        get() {
            if (totalBytes <= 0L && downloadedBytes <= 0L) return ""
            val dl = formatCompactBytes(downloadedBytes)
            val tot = if (totalBytes > 0L) formatCompactBytes(totalBytes) else "—"
            return "$dl / $tot"
        }

    companion object {
        fun formatCompactBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 MB"
            val mb = bytes.toDouble() / (1024.0 * 1024.0)
            return when {
                mb >= 1024.0 -> String.format(Locale.US, "%.2f GB", mb / 1024.0)
                mb >= 100.0 -> String.format(Locale.US, "%.1f MB", mb)
                mb >= 0.1 -> String.format(Locale.US, "%.2f MB", mb)
                else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
            }
        }
    }
}

data class FailedDownloadItem(
    val track: TrackEntity,
    val folder: FolderEntity,
    val formatOption: DownloadFormatOption,
    val errorReason: String
)

class MusicRepository(
    private val context: Context,
    private val musicDao: MusicDao
) {
    private val autoplayMixCounter = AtomicInteger(0)

    private val httpClient: OkHttpClient = YouTubeInnerTubeExtractor.buildResilientHttpClient()

    private val ytExtractor = YouTubeInnerTubeExtractor(
        appContext = context.applicationContext,
        httpClient = httpClient
    )

    private val localDownloadEngine = LocalMediaDownloadEngine(
        context = context.applicationContext,
        httpClient = httpClient,
        ytExtractor = ytExtractor,
        musicDao = musicDao
    )

    fun getLastDownloadFailureReason(trackId: String): String? =
        localDownloadEngine.getLastFailureReason(trackId)

    fun clearDownloadCancelFlag(trackId: String, clearPause: Boolean = false) =
        localDownloadEngine.clearCancelFlag(trackId, clearPause)

    fun pauseDownload(trackId: String) = localDownloadEngine.pause(trackId)

    fun resumeDownload(trackId: String) = localDownloadEngine.resume(trackId)

    fun cancelDownload(trackId: String) = localDownloadEngine.cancel(trackId)

    fun isDownloadPaused(trackId: String): Boolean = localDownloadEngine.isPaused(trackId)

    fun isDownloadCancelled(trackId: String): Boolean = localDownloadEngine.isCancelled(trackId)

    fun checkAvailableStorageBytes(targetDir: File): Long =
        localDownloadEngine.availableStorageBytes(targetDir)

    suspend fun auditAndCleanLocalStorage(): Int =
        localDownloadEngine.auditAndCleanLocalStorage()

    suspend fun cleanOrphanAndCorruptFiles(): Pair<Int, Long> =
        localDownloadEngine.cleanOrphanAndCorruptFiles()

    suspend fun getExactOfflineUsedBytes(): Long =
        localDownloadEngine.getExactOfflineUsedBytes()

    suspend fun wipeAllOfflineDownloads(): Pair<Int, Long> =
        localDownloadEngine.wipeAllOfflineDownloads()

    suspend fun updateTrackDuration(trackId: String, durationSec: Int) = withContext(Dispatchers.IO) {
        if (durationSec > 0) {
            musicDao.updateTrackDuration(trackId, durationSec)
        }
    }

    suspend fun resolveChannelMetaFromVideoId(videoId: String): CachedChannelMeta? =
        com.royalyt.music.data.remote.YouTubeChannelBrowseClient.resolveChannelMetaFromVideoId(videoId)

    val downloadQueueItems: Flow<List<DownloadQueueEntity>> = musicDao.observeDownloadQueue()

    val allTracks: Flow<List<TrackEntity>> = musicDao.observeAllTracks()
    val downloadedTracks: Flow<List<TrackEntity>> = musicDao.observeDownloadedTracks()
    val favoriteTracks: Flow<List<TrackEntity>> = musicDao.observeFavoriteTracks()
    val watchLaterTracks: Flow<List<TrackEntity>> = musicDao.observeWatchLaterTracks()
    val recentlyPlayedTracks: Flow<List<TrackEntity>> = musicDao.observeRecentlyPlayedTracks()
    val mostPlayedTracks: Flow<List<TrackEntity>> = musicDao.observeMostPlayedTracks()
    val playHistoryLog: Flow<List<PlayHistoryEntity>> = musicDao.observePlayHistoryLog()
    fun observePlayHistoryLogForAccount(accountKey: String): Flow<List<PlayHistoryEntity>> =
        musicDao.observePlayHistoryLogForAccount(accountKey.ifBlank { "guest" })
    val folders: Flow<List<FolderEntity>> = musicDao.observeFolders()
    val folderCrossRefs: Flow<List<FolderTrackCrossRef>> = musicDao.observeAllFolderCrossRefs()
    val searchHistory: Flow<List<SearchHistoryEntity>> = musicDao.observeSearchHistory()
    fun observeSearchHistoryForAccount(accountKey: String): Flow<List<SearchHistoryEntity>> =
        musicDao.observeSearchHistoryForAccount(accountKey.trim().lowercase(Locale.US).ifBlank { "guest" })
    val listeningEvents: Flow<List<ListeningEventEntity>> = musicDao.observeAllListeningEvents()
    val likeHistory: Flow<List<LikeHistoryEntity>> = musicDao.observeLikeHistory()
    val shareHistory: Flow<List<ShareHistoryEntity>> = musicDao.observeShareHistory()
    val commentHistory: Flow<List<CommentHistoryEntity>> = musicDao.observeCommentHistory()
    val downloadHistory: Flow<List<DownloadHistoryEntity>> = musicDao.observeDownloadHistory()

    fun getDeviceMusicStorageRoot(): File = localDownloadEngine.getMusicRootDir()

    fun getDeviceVideoStorageRoot(): File = localDownloadEngine.getVideoRootDir()

    fun getFolderDirectory(folderName: String, isVideo: Boolean = false): File =
        localDownloadEngine.getFolderDir(folderName, isVideo = isVideo)

    suspend fun initializeDefaultFoldersAndCatalog() = withContext(Dispatchers.IO) {
        if (musicDao.getFolderCount() == 0) {
            val defaultFolders = listOf(
                FolderEntity(
                    name = "Favorites",
                    description = "Liked songs & top vocals",
                    isSystemDefault = true
                ),
                FolderEntity(
                    name = "Bhojpuri & Magahi",
                    description = "Regional chartbusters & folk hits",
                    isSystemDefault = true
                ),
                FolderEntity(
                    name = "Hindi & Bollywood",
                    description = "Romantic melodies & originals",
                    isSystemDefault = true
                ),
                FolderEntity(
                    name = "Workout",
                    description = "High-energy gym & bass tracks",
                    isSystemDefault = true
                ),
                FolderEntity(
                    name = "Sad Songs",
                    description = "Late-night soulful acoustic ballads",
                    isSystemDefault = true
                )
            )
            defaultFolders.forEach { folder ->
                getFolderDirectory(folder.name)
                musicDao.insertFolder(folder)
            }
        }

        if (musicDao.getTrackCount() == 0) {
            val starterCatalog = buildVerifiedYouTubeAndAudioCatalog() +
                ytExtractor.getVerified24x7LiveAudioChannels(AudioQuality.HIGH_QUALITY)
            musicDao.insertTracksIgnore(starterCatalog)
        } else {
            musicDao.insertTracksIgnore(
                ytExtractor.getVerified24x7LiveAudioChannels(AudioQuality.HIGH_QUALITY)
            )
        }
    }

    data class HomeFeedSyncCursorResult(
        val tracks: List<TrackEntity>,
        val nextContinuationToken: String? = null,
        val seedQuery: String? = null,
        val seedCategory: String? = null,
        val anyRequestSucceeded: Boolean = false
    )

    data class HomePaginationPageResult(
        val tracks: List<TrackEntity>,
        val nextContinuationToken: String? = null,
        val requestSucceeded: Boolean = false
    )

    suspend fun syncYouTubeHomeFeed(
        quality: AudioQuality,
        queries: List<Pair<String, String>>,
        excludeVideoIds: Set<String> = emptySet(),
        demoteVideoIds: Set<String> = emptySet(),
        shuffleSeed: Int = 0
    ): List<TrackEntity> = syncYouTubeHomeFeedWithCursor(
        quality = quality,
        queries = queries,
        excludeVideoIds = excludeVideoIds,
        demoteVideoIds = demoteVideoIds,
        shuffleSeed = shuffleSeed
    ).tracks

    suspend fun syncYouTubeHomeFeedWithCursor(
        quality: AudioQuality,
        queries: List<Pair<String, String>>,
        excludeVideoIds: Set<String> = emptySet(),
        demoteVideoIds: Set<String> = emptySet(),
        shuffleSeed: Int = 0
    ): HomeFeedSyncCursorResult = withContext(Dispatchers.IO) {
        val effectiveQueries = queries.ifEmpty {
            listOf(
                "Latest Hindi Songs Official Audio" to "Hindi",
                "Trending Bollywood Superhit Songs" to "Hindi",
                "New Bhojpuri Hit Songs Official" to "Bhojpuri",
                "Latest Tamil Hit Songs Official Audio" to "Tamil"
            )
        }

        val seenInSync = HashSet<String>(excludeVideoIds)
        val buckets = mutableListOf<List<TrackEntity>>()
        val rng = java.util.Random((shuffleSeed.toLong() * 7919L) xor System.nanoTime())
        var bestToken: String? = null
        var bestQuery: String? = null
        var bestCategory: String? = null
        var anySucceeded = false

        coroutineScope {
            val ytDeferreds = effectiveQueries.map { (queryText, categoryTag) ->
                async {
                    try {
                        val page = ytExtractor.searchYouTubeTracksPage(
                            query = queryText,
                            quality = quality,
                            categoryLabel = categoryTag,
                            continuationToken = null
                        )
                        Triple(queryText to categoryTag, page, page.tracks.isNotEmpty())
                    } catch (_: Exception) {
                        Triple(queryText to categoryTag, null, false)
                    }
                }
            }

            val ytPages = ytDeferreds.awaitAll()
            val pendingTracks = mutableListOf<TrackEntity>()
            for ((queryPair, page, ok) in ytPages) {
                if (ok) anySucceeded = true
                val safePage = page ?: continue
                if (bestToken == null && !safePage.nextContinuationToken.isNullOrBlank()) {
                    bestToken = safePage.nextContinuationToken
                    bestQuery = queryPair.first
                    bestCategory = queryPair.second
                }
                for (track in ContentSafetyFilter.filterTracks(safePage.tracks)) {
                    val cleanVid = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
                    if (cleanVid.isNotEmpty() && seenInSync.add(track.youtubeVideoId) && seenInSync.add(cleanVid)) {
                        pendingTracks.add(track)
                    }
                }
            }

            if (pendingTracks.isNotEmpty()) {
                val mergedAll = upsertBatchAndPreserveState(pendingTracks)
                val onlineOnly = mergedAll.filter { !it.isDownloaded && !it.isLocal && it.localFilePath.isNullOrBlank() }
                val chunkSize = (onlineOnly.size / effectiveQueries.size.coerceAtLeast(1)).coerceAtLeast(4)
                onlineOnly.chunked(chunkSize).forEach { bucket ->
                    if (bucket.isNotEmpty()) {
                        buckets.add(bucket.shuffled(rng))
                    }
                }
            }
        }

        val interleaved = mutableListOf<TrackEntity>()
        val maxLen = buckets.maxOfOrNull { it.size } ?: 0
        for (idx in 0 until maxLen) {
            for (bucket in buckets) {
                if (idx < bucket.size) {
                    interleaved.add(bucket[idx])
                }
            }
        }

        val ordered = if (demoteVideoIds.isEmpty()) {
            interleaved
        } else {
            val cleanDemote = demoteVideoIds
                .map { it.removePrefix("yt_live_").removePrefix("yt_").trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            val (recentlySeen, brandNew) = interleaved.partition { track ->
                val clean = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
                clean in cleanDemote || track.id in cleanDemote
            }
            brandNew + recentlySeen
        }

        HomeFeedSyncCursorResult(
            tracks = ordered,
            nextContinuationToken = bestToken,
            seedQuery = bestQuery,
            seedCategory = bestCategory,
            anyRequestSucceeded = anySucceeded
        )
    }

    /**
     * Fetches one Home pagination page using either YouTube's real [continuationToken]
     * or a fresh category-locked keyword query. Always excludes [excludeVideoIds] and downloaded/local files.
     */
    suspend fun fetchHomePaginationPage(
        query: String,
        categoryLabel: String,
        continuationToken: String?,
        excludeVideoIds: Set<String>,
        quality: AudioQuality
    ): HomePaginationPageResult = withContext(Dispatchers.IO) {
        try {
            val page = ytExtractor.searchYouTubeTracksPage(
                query = query,
                quality = quality,
                categoryLabel = categoryLabel,
                continuationToken = continuationToken
            )
            val seen = HashSet<String>(excludeVideoIds)
            val freshRaw = ContentSafetyFilter.filterTracks(page.tracks).filter { track ->
                val cleanVid = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
                cleanVid.isNotEmpty() && cleanVid !in seen && seen.add(cleanVid) && seen.add(track.id)
            }
            val onlineOnly = if (freshRaw.isNotEmpty()) {
                upsertBatchAndPreserveState(freshRaw)
                    .filter { !it.isDownloaded && !it.isLocal && it.localFilePath.isNullOrBlank() }
            } else {
                emptyList()
            }
            HomePaginationPageResult(
                tracks = onlineOnly,
                nextContinuationToken = page.nextContinuationToken,
                requestSucceeded = page.tracks.isNotEmpty() || !page.nextContinuationToken.isNullOrBlank()
            )
        } catch (_: Exception) {
            HomePaginationPageResult(emptyList(), null, requestSucceeded = false)
        }
    }

    private suspend fun upsertBatchAndPreserveState(pendingTracks: List<TrackEntity>): List<TrackEntity> {
        val existingById = pendingTracks
            .map { it.id }
            .distinct()
            .chunked(400)
            .flatMap { chunk -> musicDao.getTracksByIds(chunk) }
            .associateBy { it.id }

        val mergedAll = pendingTracks.map { track ->
            val existing = existingById[track.id]
            if (existing != null) {
                track.copy(
                    isDownloaded = existing.isDownloaded,
                    localFilePath = existing.localFilePath,
                    downloadedFolderName = existing.downloadedFolderName,
                    fileSizeBytes = existing.fileSizeBytes,
                    downloadedMediaType = existing.downloadedMediaType,
                    downloadedMimeType = existing.downloadedMimeType,
                    mediaStoreUri = existing.mediaStoreUri,
                    isFavorite = existing.isFavorite,
                    playCount = existing.playCount,
                    lastPlayedAt = existing.lastPlayedAt,
                    downloadedAt = existing.downloadedAt,
                    lastPositionSec = existing.lastPositionSec,
                    isSavedWatchLater = existing.isSavedWatchLater,
                    viewCountText = track.viewCountText.ifBlank { existing.viewCountText },
                    publishedAgeText = track.publishedAgeText.ifBlank { existing.publishedAgeText }
                )
            } else {
                track
            }
        }
        musicDao.upsertTracks(mergedAll)
        return mergedAll
    }

    private suspend fun upsertAndMergeTrackState(track: TrackEntity): TrackEntity {
        val existing = musicDao.getTrackById(track.id)
        return if (existing != null) {
            val merged = track.copy(
                isDownloaded = existing.isDownloaded,
                localFilePath = existing.localFilePath,
                downloadedFolderName = existing.downloadedFolderName,
                fileSizeBytes = existing.fileSizeBytes,
                downloadedMediaType = existing.downloadedMediaType,
                downloadedMimeType = existing.downloadedMimeType,
                mediaStoreUri = existing.mediaStoreUri,
                isFavorite = existing.isFavorite,
                playCount = existing.playCount,
                lastPlayedAt = existing.lastPlayedAt,
                downloadedAt = existing.downloadedAt,
                lastPositionSec = existing.lastPositionSec,
                isSavedWatchLater = existing.isSavedWatchLater,
                viewCountText = track.viewCountText.ifBlank { existing.viewCountText },
                publishedAgeText = track.publishedAgeText.ifBlank { existing.publishedAgeText }
            )
            musicDao.upsertTrack(merged)
            merged
        } else {
            musicDao.upsertTrack(track)
            track
        }
    }

    suspend fun fetchLiveSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        if (ContentSafetyFilter.isBlockedQuery(query)) return@withContext emptyList()
        ytExtractor.fetchSearchSuggestions(query).filterNot { ContentSafetyFilter.isBlockedQuery(it) }
    }

    /**
     * Paginated YouTube search supporting YouTube InnerTube continuation tokens and
     * infinite scrolling across Home feed, Category tabs, and Search results.
     */
    suspend fun searchYouTubeAudioOnlyPage(
        query: String,
        quality: AudioQuality,
        categoryOverride: String = "YouTube Search",
        continuationToken: String? = null,
        recordSearchHistory: Boolean = false,
        accountKey: String = "guest"
    ): YouTubeSearchPage = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (ContentSafetyFilter.isBlockedQuery(cleanQuery)) {
            return@withContext YouTubeSearchPage(emptyList(), null)
        }
        val scopedKey = accountKey.trim().lowercase(Locale.US).ifBlank { "guest" }
        if (recordSearchHistory && cleanQuery.isNotEmpty() && continuationToken == null) {
            musicDao.insertSearchQuery(SearchHistoryEntity(query = cleanQuery, accountKey = scopedKey))
        }

        val page = ytExtractor.searchYouTubeTracksPage(
            query = cleanQuery,
            quality = quality,
            categoryLabel = categoryOverride,
            continuationToken = continuationToken
        )

        val safeTracks = ContentSafetyFilter.filterTracks(page.tracks)
        val safeChannels = ContentSafetyFilter.filterChannels(page.channels)
        if (safeTracks.isNotEmpty() || safeChannels.isNotEmpty()) {
            val persisted = safeTracks.map { track ->
                upsertAndMergeTrackState(track)
            }
            return@withContext YouTubeSearchPage(
                tracks = persisted,
                nextContinuationToken = page.nextContinuationToken,
                channels = safeChannels
            )
        }

        YouTubeSearchPage(emptyList(), null)
    }

    suspend fun fetchYouTubeShortsPage(
        query: String = "trending music shorts #shorts",
        quality: AudioQuality = AudioQuality.HIGH_QUALITY,
        continuationToken: String? = null
    ): YouTubeSearchPage = withContext(Dispatchers.IO) {
        if (ContentSafetyFilter.isBlockedQuery(query)) {
            return@withContext YouTubeSearchPage(emptyList(), null)
        }
        val page = ytExtractor.searchYouTubeShortsPage(
            query = query,
            quality = quality,
            continuationToken = continuationToken
        )
        val safeTracks = ContentSafetyFilter.filterTracks(page.tracks)
        if (safeTracks.isNotEmpty()) {
            val persisted = safeTracks.map { track -> upsertAndMergeTrackState(track) }
            return@withContext YouTubeSearchPage(persisted, page.nextContinuationToken)
        }
        YouTubeSearchPage(emptyList(), null)
    }

    suspend fun searchYouTubeAudioOnly(
        query: String,
        quality: AudioQuality,
        categoryOverride: String = "YouTube Search"
    ): List<TrackEntity> = withContext(Dispatchers.IO) {
        searchYouTubeAudioOnlyPage(
            query = query,
            quality = quality,
            categoryOverride = categoryOverride,
            continuationToken = null,
            recordSearchHistory = true
        ).tracks
    }

    val lastExtractionDiagnostic: String
        get() = ytExtractor.lastExtractionDiagnostic

    /**
     * Resolves the EXACT playable audio stream for [track] paired with its matched client `User-Agent`,
     * `Referer`, and `Origin` headers (`ResolvedAudioStream`).
     * - If the track is downloaded locally and the audio file exists on disk, returns the local file stream.
     * - Otherwise extracts and pre-flight verifies a working stream for [track.youtubeVideoId].
     * - NEVER falls back to fake audio, ringtones, or unrelated songs.
     */
    private fun inferMimeTypeFromLocalPath(path: String, isVideo: Boolean, storedMime: String): String {
        if (storedMime.isNotBlank()) return storedMime
        val lower = path.lowercase(Locale.US)
        return when {
            lower.endsWith(".mp4") -> if (isVideo) "video/mp4" else "audio/mp4"
            lower.endsWith(".m4a") -> "audio/mp4"
            lower.endsWith(".webm") || lower.endsWith(".opus") -> if (isVideo) "video/webm" else "audio/webm"
            lower.endsWith(".mp3") -> "audio/mpeg"
            isVideo -> "video/mp4"
            else -> "audio/mp4"
        }
    }

    /**
     * Resolves the EXACT playable audio stream for [track] paired with its matched client `User-Agent`,
     * `Referer`, and `Origin` headers (`ResolvedAudioStream`).
     * - Offline-first: If the track is downloaded locally and the file exists on disk and is > 4 KB,
     *   plays the local file directly without network access.
     * - If the file is missing or corrupt (<= 4 KB), resets the download flag in Room and streams instead.
     */
    suspend fun resolvePlayableAudioSource(
        track: TrackEntity,
        quality: AudioQuality,
        isOnline: Boolean,
        forceRefresh: Boolean = false
    ): ResolvedAudioStream? = withContext(Dispatchers.IO) {
        val localPath = track.localFilePath
        if (!localPath.isNullOrBlank()) {
            val sizeBytes = localDownloadEngine.getOfflineMediaSizeBytes(localPath)
            if (sizeBytes > LocalMediaDownloadEngine.MIN_VALID_MEDIA_BYTES) {
                val isVideoMedia = track.downloadedMediaType.equals("MP4", ignoreCase = true)
                val trueMime = if (LocalMediaDownloadEngine.isContentUri(localPath)) {
                    track.downloadedMimeType.takeIf { it.startsWith("audio/") || it.startsWith("video/") }
                        ?: if (isVideoMedia) "video/mp4" else "audio/mp4"
                } else {
                    inferMimeTypeFromLocalPath(File(localPath).name, isVideoMedia, track.downloadedMimeType)
                }
                return@withContext ExtractedAudioStream(
                    streamUrl = localPath,
                    userAgent = YouTubeInnerTubeExtractor.DEFAULT_STREAM_USER_AGENT,
                    clientName = if (track.id.startsWith("creator_")) "CreatorLocalMedia" else "OfflineStorage",
                    mimeType = trueMime,
                    contentLength = sizeBytes,
                    isLocalFile = true
                )
            } else if (track.isDownloaded) {
                if (!LocalMediaDownloadEngine.isContentUri(localPath)) {
                    runCatching { File(localPath).takeIf { it.exists() }?.delete() }
                }
                musicDao.clearDownloadStatus(track.id)
                AppDiagnosticLogger.logError("OfflinePlayback", "Reset missing/corrupt local audio file for ${track.title}")
            }
        } else if (track.isDownloaded) {
            musicDao.clearDownloadStatus(track.id)
        }

        if (!isOnline) {
            return@withContext null
        }

        ytExtractor.extractAudioOnlyStreamAsync(
            track = track,
            quality = quality,
            forceRefresh = forceRefresh
        )
    }

    /**
     * Resolves a native progressive MP4 video+audio stream for smooth zero-ad half-screen & full-screen
     * playback of YouTube MP4 videos, Movies, and Web MP4 sources.
     */
    suspend fun resolvePlayableVideoSource(
        track: TrackEntity,
        isOnline: Boolean,
        targetHeight: Int = 720,
        forceRefresh: Boolean = false
    ): ResolvedAudioStream? = withContext(Dispatchers.IO) {
        val localPath = track.localFilePath
        if (!localPath.isNullOrBlank()) {
            val isVideoFile = track.downloadedMediaType.equals("MP4", ignoreCase = true) ||
                track.downloadedMimeType.startsWith("video/", ignoreCase = true) ||
                localPath.endsWith(".mp4", ignoreCase = true) ||
                localPath.endsWith(".webm", ignoreCase = true)
            if (isVideoFile) {
                val sizeBytes = localDownloadEngine.getOfflineMediaSizeBytes(localPath)
                if (sizeBytes > LocalMediaDownloadEngine.MIN_VALID_MEDIA_BYTES) {
                    val trueMime = if (LocalMediaDownloadEngine.isContentUri(localPath)) {
                        track.downloadedMimeType.takeIf { it.startsWith("video/") } ?: "video/mp4"
                    } else {
                        inferMimeTypeFromLocalPath(File(localPath).name, isVideo = true, storedMime = track.downloadedMimeType)
                    }
                    return@withContext ExtractedAudioStream(
                        streamUrl = localPath,
                        userAgent = YouTubeInnerTubeExtractor.DEFAULT_STREAM_USER_AGENT,
                        clientName = "OfflineMp4Storage",
                        mimeType = trueMime,
                        contentLength = sizeBytes,
                        isLocalFile = true
                    )
                } else if (track.isDownloaded) {
                    if (!LocalMediaDownloadEngine.isContentUri(localPath)) {
                        runCatching { File(localPath).takeIf { it.exists() }?.delete() }
                    }
                    musicDao.clearDownloadStatus(track.id)
                    AppDiagnosticLogger.logError("OfflineVideoPlayback", "Reset missing/corrupt local MP4 file for ${track.title}")
                }
            }
        }

        if (!isOnline) return@withContext null

        ytExtractor.resolvePlayableVideoStreamAsync(
            track = track,
            targetHeight = targetHeight,
            forceRefresh = forceRefresh
        )
    }

    /**
     * Silently pre-extracts the next track's stream URL and preloads its initial audio chunks
     * into SimpleCache so track transitions are near-instant even on slow 4G.
     */
    suspend fun prefetchTrackStreamUrl(
        track: TrackEntity,
        quality: AudioQuality,
        isOnline: Boolean
    ) = withContext(Dispatchers.IO) {
        if (!isOnline || track.isDownloaded || track.isLocal) return@withContext
        try {
            val extracted = ytExtractor.extractAudioOnlyStreamAsync(
                track = track,
                quality = quality,
                forceRefresh = false
            )
            if (extracted != null && extracted.streamUrl.isNotBlank()) {
                val maxPrefetchBytes = if (com.royalyt.music.data.local.ActiveQualityPolicyHolder.isSlowNetwork) {
                    192L * 1024L
                } else {
                    384L * 1024L
                }
                kotlinx.coroutines.withTimeoutOrNull(6_000L) {
                    com.royalyt.music.service.playback.ExoPlayerFactory.preloadAudioPrefixToCache(
                        context = context,
                        streamUrl = extracted.streamUrl,
                        userAgent = extracted.userAgent,
                        referer = extracted.referer,
                        origin = extracted.origin,
                        cookieHeader = extracted.cookieHeader,
                        maxBytes = maxPrefetchBytes
                    )
                }
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Clean local-storage download entry point backed by [LocalMediaDownloadEngine].
     */
    suspend fun downloadTrackToFolderAsMp3(
        track: TrackEntity,
        folder: FolderEntity,
        quality: AudioQuality,
        onProgress: (DownloadProgressInfo) -> Unit
    ): LocalDownloadResult {
        val option = when (quality) {
            AudioQuality.DATA_SAVER -> DownloadFormatOption.MP3_SAVER_64
            else -> DownloadFormatOption.MP3_HIGH_160
        }
        return downloadTrackToFolderWithFormat(track, folder, option, onProgress = onProgress)
    }

    suspend fun downloadTrackToFolderWithFormat(
        track: TrackEntity,
        folder: FolderEntity,
        formatOption: DownloadFormatOption,
        permitLease: ConcurrencyPermitLease? = null,
        postIndividualNotifications: Boolean = false,
        onPolicyNetworkPause: (suspend (trackId: String, waitingForWifi: Boolean) -> Unit)? = null,
        onProgress: (DownloadProgressInfo) -> Unit
    ): LocalDownloadResult = localDownloadEngine.downloadTrack(
        track = track,
        folder = folder,
        formatOption = formatOption,
        permitLease = permitLease,
        postIndividualNotifications = postIndividualNotifications,
        onPolicyNetworkPause = onPolicyNetworkPause,
        onProgress = onProgress
    )

    suspend fun copyOrMoveTrackToFolder(
        track: TrackEntity,
        targetFolder: FolderEntity,
        sourceFolderIdToMoveFrom: Long? = null
    ): TrackEntity = withContext(Dispatchers.IO) {
        var updatedLocalPath = track.localFilePath
        var updatedFolderName = track.downloadedFolderName

        if (track.isDownloaded && !track.localFilePath.isNullOrBlank()) {
            if (LocalMediaDownloadEngine.isContentUri(track.localFilePath)) {
                updatedFolderName = targetFolder.name
                musicDao.updateDownloadStatus(
                    trackId = track.id,
                    isDownloaded = true,
                    localPath = updatedLocalPath,
                    folderName = updatedFolderName,
                    fileSize = track.fileSizeBytes,
                    bitrate = track.bitrateKbps,
                    mediaType = track.downloadedMediaType.ifBlank { "MP3" },
                    mimeType = track.downloadedMimeType,
                    mediaStoreUri = track.mediaStoreUri ?: updatedLocalPath
                )
            } else {
                val srcFile = File(track.localFilePath)
                if (srcFile.exists()) {
                    val isVideo = track.downloadedMediaType.equals("MP4", ignoreCase = true)
                    val destDir = getFolderDirectory(targetFolder.name, isVideo = isVideo)
                    val destFile = File(destDir, srcFile.name)
                    if (srcFile.absolutePath != destFile.absolutePath) {
                        srcFile.copyTo(destFile, overwrite = true)
                        if (sourceFolderIdToMoveFrom != null) {
                            srcFile.delete()
                        }
                    }
                    updatedLocalPath = destFile.absolutePath
                    updatedFolderName = targetFolder.name
                    musicDao.updateDownloadStatus(
                        trackId = track.id,
                        isDownloaded = true,
                        localPath = updatedLocalPath,
                        folderName = updatedFolderName,
                        fileSize = destFile.length(),
                        bitrate = track.bitrateKbps,
                        mediaType = track.downloadedMediaType.ifBlank { "MP3" },
                        mimeType = track.downloadedMimeType,
                        mediaStoreUri = track.mediaStoreUri
                    )
                }
            }
        }

        if (sourceFolderIdToMoveFrom != null && sourceFolderIdToMoveFrom != targetFolder.folderId) {
            musicDao.removeTrackFromFolder(sourceFolderIdToMoveFrom, track.id)
        }

        musicDao.addTrackToFolder(
            FolderTrackCrossRef(
                folderId = targetFolder.folderId,
                trackId = track.id,
                localFolderFilePath = updatedLocalPath
            )
        )

        track.copy(
            localFilePath = updatedLocalPath,
            downloadedFolderName = updatedFolderName
        )
    }

    suspend fun removeOfflineMp3(track: TrackEntity) = withContext(Dispatchers.IO) {
        val latest = musicDao.getTrackById(track.id) ?: track
        latest.localFilePath?.let { path ->
            if (LocalMediaDownloadEngine.isContentUri(path)) {
                localDownloadEngine.deleteMediaStoreEntryIfPresent(path)
            } else {
                val file = File(path)
                if (file.exists()) file.delete()
            }
        }
        val mediaUri = latest.mediaStoreUri ?: track.mediaStoreUri
        if (!mediaUri.isNullOrBlank() && mediaUri != latest.localFilePath) {
            localDownloadEngine.deleteMediaStoreEntryIfPresent(mediaUri)
        }
        musicDao.deleteDownloadQueueItem(track.id)
        musicDao.updateDownloadStatus(
            trackId = track.id,
            isDownloaded = false,
            localPath = null,
            folderName = null,
            fileSize = 0L,
            bitrate = track.bitrateKbps,
            mimeType = "",
            mediaStoreUri = null
        )
    }

    suspend fun toggleFavorite(track: TrackEntity) = withContext(Dispatchers.IO) {
        val nextFavorite = !track.isFavorite
        musicDao.upsertTrack(track.copy(isFavorite = nextFavorite))
        if (nextFavorite) {
            musicDao.upsertLikeHistory(
                LikeHistoryEntity(
                    targetId = track.id,
                    targetType = "TRACK",
                    youtubeVideoId = track.youtubeVideoId,
                    title = track.title,
                    artist = track.artist,
                    thumbnailUrl = track.thumbnailUrl,
                    durationSec = track.durationSec,
                    likedAt = System.currentTimeMillis()
                )
            )
        } else {
            musicDao.deleteLikeHistoryByTargetId(track.id)
        }
    }

    suspend fun setCommunityPostLikedHistory(
        postId: String,
        title: String,
        authorName: String,
        thumbnailUrl: String,
        isLiked: Boolean
    ) = withContext(Dispatchers.IO) {
        val targetId = "post_$postId"
        if (isLiked) {
            musicDao.upsertLikeHistory(
                LikeHistoryEntity(
                    targetId = targetId,
                    targetType = "POST",
                    youtubeVideoId = "",
                    title = title,
                    artist = authorName,
                    thumbnailUrl = thumbnailUrl,
                    durationSec = 0,
                    likedAt = System.currentTimeMillis()
                )
            )
        } else {
            musicDao.deleteLikeHistoryByTargetId(targetId)
        }
    }

    suspend fun removeLikeHistoryEntry(targetId: String) = withContext(Dispatchers.IO) {
        musicDao.deleteLikeHistoryByTargetId(targetId)
        if (!targetId.startsWith("post_")) {
            musicDao.updateFavoriteStatus(targetId, false)
        }
    }

    suspend fun clearAllLikeHistory() = withContext(Dispatchers.IO) {
        val allTracks = musicDao.getAllTracksOnce()
        allTracks.filter { it.isFavorite }.forEach {
            musicDao.updateFavoriteStatus(it.id, false)
        }
        musicDao.clearLikeHistory()
    }

    suspend fun recordShareHistory(
        track: TrackEntity,
        shareUrl: String,
        shareAction: String
    ) = withContext(Dispatchers.IO) {
        musicDao.insertShareHistory(
            ShareHistoryEntity(
                targetId = track.id,
                youtubeVideoId = track.youtubeVideoId,
                title = track.title,
                artist = track.artist,
                thumbnailUrl = track.thumbnailUrl,
                shareUrl = shareUrl,
                shareAction = shareAction,
                sharedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteShareHistoryEntry(shareId: Long) = withContext(Dispatchers.IO) {
        musicDao.deleteShareHistoryEntry(shareId)
    }

    suspend fun clearAllShareHistory() = withContext(Dispatchers.IO) {
        musicDao.clearShareHistory()
    }

    suspend fun recordCommentHistory(entry: CommentHistoryEntity) = withContext(Dispatchers.IO) {
        musicDao.upsertCommentHistory(entry)
    }

    suspend fun updateCommentHistoryLike(commentId: String, likeCount: Int, isLiked: Boolean) =
        withContext(Dispatchers.IO) {
            musicDao.updateCommentHistoryLike(commentId, likeCount, isLiked)
        }

    suspend fun deleteCommentHistoryEntry(commentId: String) = withContext(Dispatchers.IO) {
        musicDao.deleteCommentHistoryEntry(commentId)
    }

    suspend fun clearAllCommentHistory() = withContext(Dispatchers.IO) {
        musicDao.clearCommentHistory()
    }

    suspend fun recordDownloadHistory(
        track: TrackEntity,
        formatBadge: String,
        fileSizeBytes: Long,
        folderName: String,
        localFilePath: String?,
        status: String,
        errorReason: String = ""
    ) = withContext(Dispatchers.IO) {
        musicDao.insertDownloadHistory(
            DownloadHistoryEntity(
                trackId = track.id,
                youtubeVideoId = track.youtubeVideoId,
                title = track.title,
                artist = track.artist,
                thumbnailUrl = track.thumbnailUrl,
                formatBadge = formatBadge,
                fileSizeBytes = fileSizeBytes,
                folderName = folderName,
                localFilePath = localFilePath,
                status = status,
                errorReason = errorReason,
                downloadedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteDownloadHistoryEntry(downloadId: Long) = withContext(Dispatchers.IO) {
        musicDao.deleteDownloadHistoryEntry(downloadId)
    }

    suspend fun clearAllDownloadHistory() = withContext(Dispatchers.IO) {
        musicDao.clearDownloadHistory()
    }

    suspend fun recordSearchQueryEntry(entry: SearchHistoryEntity) = withContext(Dispatchers.IO) {
        val clean = entry.query.trim()
        if (clean.isEmpty()) return@withContext
        val scopedKey = entry.accountKey.trim().lowercase(Locale.US).ifBlank { "guest" }
        musicDao.insertSearchQuery(entry.copy(query = clean, accountKey = scopedKey))
    }

    suspend fun restoreSearchHistoryEntry(entry: SearchHistoryEntity) = withContext(Dispatchers.IO) {
        musicDao.insertSearchQuery(entry)
    }

    suspend fun restorePlayHistoryEntry(entry: PlayHistoryEntity) = withContext(Dispatchers.IO) {
        musicDao.insertPlayHistory(entry)
    }

    suspend fun restoreLikeHistoryEntry(entry: LikeHistoryEntity) = withContext(Dispatchers.IO) {
        musicDao.upsertLikeHistory(entry)
        if (!entry.targetId.startsWith("post_")) {
            musicDao.updateFavoriteStatus(entry.targetId, true)
        }
    }

    suspend fun restoreShareHistoryEntry(entry: ShareHistoryEntity) = withContext(Dispatchers.IO) {
        musicDao.insertShareHistory(entry)
    }

    suspend fun restoreCommentHistoryEntry(entry: CommentHistoryEntity) = withContext(Dispatchers.IO) {
        musicDao.upsertCommentHistory(entry)
    }

    suspend fun restoreDownloadHistoryEntry(entry: DownloadHistoryEntity) = withContext(Dispatchers.IO) {
        musicDao.insertDownloadHistory(entry)
    }

    suspend fun removeSingleTrackFromFolder(folderId: Long, trackId: String) = withContext(Dispatchers.IO) {
        musicDao.removeTrackFromFolder(folderId, trackId)
    }

    suspend fun restoreSingleTrackToFolder(
        folderId: Long,
        trackId: String,
        localFolderFilePath: String? = null
    ) = withContext(Dispatchers.IO) {
        musicDao.addTrackToFolder(
            FolderTrackCrossRef(
                folderId = folderId,
                trackId = trackId,
                localFolderFilePath = localFolderFilePath
            )
        )
    }

    suspend fun deleteDeviceLocalMediaFile(track: TrackEntity): Boolean = withContext(Dispatchers.IO) {
        var deleted = false
        val uriStr = track.mediaStoreUri ?: track.remoteAudioUrl.takeIf { it.startsWith("content://") }
        if (!uriStr.isNullOrBlank()) {
            runCatching {
                val rows = context.contentResolver.delete(Uri.parse(uriStr), null, null)
                if (rows > 0) deleted = true
            }
        }
        val path = track.localFilePath
        if (!deleted && !path.isNullOrBlank()) {
            runCatching {
                val f = File(path)
                if (!f.exists() || f.delete()) deleted = true
            }
        }
        deleted
    }

    suspend fun toggleWatchLater(track: TrackEntity) = withContext(Dispatchers.IO) {
        musicDao.upsertTrack(track.copy(isSavedWatchLater = !track.isSavedWatchLater))
    }

    suspend fun syncTrackPlaylistMemberships(
        track: TrackEntity,
        selectedFolderIds: Set<Long>,
        allFolders: List<FolderEntity>,
        saveToWatchLater: Boolean
    ): TrackEntity = withContext(Dispatchers.IO) {
        val updatedTrack = track.copy(isSavedWatchLater = saveToWatchLater)
        musicDao.upsertTrack(updatedTrack)
        for (folder in allFolders) {
            if (selectedFolderIds.contains(folder.folderId)) {
                musicDao.addTrackToFolder(
                    FolderTrackCrossRef(
                        folderId = folder.folderId,
                        trackId = track.id,
                        localFolderFilePath = track.localFilePath
                    )
                )
            } else {
                musicDao.removeTrackFromFolder(folder.folderId, track.id)
            }
        }
        updatedTrack
    }

    suspend fun recordTrackPlayed(
        track: TrackEntity,
        recordHistory: Boolean = true,
        accountKey: String = "guest"
    ) = withContext(Dispatchers.IO) {
        if (!recordHistory) return@withContext
        val now = System.currentTimeMillis()
        val scopedKey = accountKey.trim().lowercase(Locale.US).ifBlank { "guest" }
        musicDao.incrementPlayCount(track.id, now)
        musicDao.insertPlayHistory(
            PlayHistoryEntity(
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                thumbnailUrl = track.thumbnailUrl,
                durationSec = track.durationSec,
                playedAt = now,
                accountKey = scopedKey
            )
        )
    }

    suspend fun seedCloudWatchHistoryIfEmpty(
        accountKey: String,
        recentWatchTitles: List<String>
    ) = withContext(Dispatchers.IO) {
        val scopedKey = accountKey.trim().lowercase(Locale.US)
        if (scopedKey.isBlank() || scopedKey == "guest" || recentWatchTitles.isEmpty()) return@withContext
        if (musicDao.getPlayHistoryCountForAccount(scopedKey) > 0) return@withContext

        val catalogTracks = musicDao.getAllTracksOnce()
        val now = System.currentTimeMillis()
        recentWatchTitles.take(25).forEachIndexed { index, summary ->
            val cleanSummary = summary.trim()
            if (cleanSummary.isBlank()) return@forEachIndexed
            val parsedTitle = cleanSummary.substringBefore("—").trim().ifBlank { cleanSummary }
            val parsedArtist = cleanSummary.substringAfter("—", "").trim().ifBlank { "YouTube" }
            val matchedTrack = catalogTracks.firstOrNull {
                it.title.equals(parsedTitle, ignoreCase = true) ||
                    it.title.contains(parsedTitle, ignoreCase = true)
            }
            musicDao.insertPlayHistory(
                PlayHistoryEntity(
                    trackId = matchedTrack?.id ?: "cloud_hist_${scopedKey.hashCode()}_$index",
                    title = matchedTrack?.title ?: parsedTitle,
                    artist = matchedTrack?.artist ?: parsedArtist,
                    thumbnailUrl = matchedTrack?.thumbnailUrl.orEmpty(),
                    durationSec = matchedTrack?.durationSec ?: -1,
                    playedAt = now - (index * 60_000L),
                    accountKey = scopedKey
                )
            )
        }
    }

    suspend fun deletePlayHistoryEntry(historyId: Long) = withContext(Dispatchers.IO) {
        musicDao.deletePlayHistoryEntry(historyId)
    }

    suspend fun clearAllListeningHistory(accountKey: String? = null) = withContext(Dispatchers.IO) {
        val scopedKey = accountKey?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }
        if (scopedKey != null) {
            musicDao.clearPlayHistoryForAccount(scopedKey)
        } else {
            musicDao.clearAllPlayHistory()
            musicDao.resetAllPlayCounts()
        }
    }

    suspend fun clearAllSearchHistory(accountKey: String? = null) = withContext(Dispatchers.IO) {
        val scopedKey = accountKey?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }
        if (scopedKey != null) {
            musicDao.clearSearchHistoryForAccount(scopedKey)
        } else {
            musicDao.clearSearchHistory()
        }
    }

    suspend fun createFolder(name: String, description: String): Long = withContext(Dispatchers.IO) {
        getFolderDirectory(name)
        musicDao.insertFolder(
            FolderEntity(
                name = name.trim(),
                description = description.trim().ifEmpty { "Offline Collection" },
                isSystemDefault = false
            )
        )
    }

    suspend fun addTrackToFolder(folderId: Long, track: TrackEntity) = withContext(Dispatchers.IO) {
        upsertAndMergeTrackState(track)
        musicDao.addTrackToFolder(
            FolderTrackCrossRef(
                folderId = folderId,
                trackId = track.id,
                localFolderFilePath = track.localFilePath
            )
        )
    }

    suspend fun reorderTracksInFolder(
        folderId: Long,
        orderedTrackIds: List<String>
    ) = withContext(Dispatchers.IO) {
        if (orderedTrackIds.isEmpty()) return@withContext
        val existingByTrackId = musicDao.getCrossRefsForFolderOnce(folderId).associateBy { it.trackId }
        val baseTimestamp = System.currentTimeMillis()
        val updatedRefs = orderedTrackIds.distinct().mapIndexed { index, trackId ->
            val prev = existingByTrackId[trackId]
            FolderTrackCrossRef(
                folderId = folderId,
                trackId = trackId,
                localFolderFilePath = prev?.localFolderFilePath,
                addedAt = baseTimestamp - (index * 100L)
            )
        }
        musicDao.upsertFolderCrossRefs(updatedRefs)
    }

    suspend fun deleteFolder(folderId: Long) = withContext(Dispatchers.IO) {
        musicDao.deleteFolder(folderId)
    }

    suspend fun deleteSearchHistoryItem(query: String, accountKey: String? = null) = withContext(Dispatchers.IO) {
        val scopedKey = accountKey?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }
        if (scopedKey != null) {
            musicDao.deleteSearchQueryForAccount(scopedKey, query)
        } else {
            musicDao.deleteSearchQuery(query)
        }
    }

    /**
     * Fetches varied, category-aware autoplay recommendations blending YouTube Watch Up Next
     * tracks with rotating discovery queries so Auto-Next builds an ongoing varied playlist.
     */
    suspend fun getAutoplayRadioRecommendations(
        currentTrack: TrackEntity,
        activeCategory: String,
        excludeVideoIds: Set<String>,
        preferredCategories: List<String> = emptyList()
    ): List<TrackEntity> = withContext(Dispatchers.IO) {
        val topWeightedCat = preferredCategories
            .firstOrNull {
                it.isNotBlank() &&
                    !it.equals("All", ignoreCase = true) &&
                    !it.equals("For You", ignoreCase = true) &&
                    !it.equals("Play Weight", ignoreCase = true)
            }
        val categoryContext = when {
            activeCategory == "Play Weight" && !topWeightedCat.isNullOrBlank() -> topWeightedCat
            activeCategory != "For You" && activeCategory != "All" && activeCategory != "Favorites" && activeCategory != "Play Weight" -> activeCategory
            currentTrack.category.isNotBlank() &&
                !currentTrack.category.equals("YouTube Search", ignoreCase = true) &&
                !currentTrack.category.equals("Up Next", ignoreCase = true) &&
                !currentTrack.category.equals("History", ignoreCase = true) -> currentTrack.category
            !topWeightedCat.isNullOrBlank() -> topWeightedCat
            else -> "Hindi"
        }

        val cleanVid = currentTrack.youtubeVideoId
            .removePrefix("yt_live_")
            .removePrefix("yt_")
            .trim()
        val cleanArtist = currentTrack.artist.substringBefore(",").trim().ifBlank { categoryContext }
        val cleanTitle = currentTrack.title
            .replace(Regex("""[\(\[\|].*"""), "")
            .trim()
            .take(32)
            .ifBlank { cleanArtist }

        val seedWatchTracks = try {
            ytExtractor.fetchWatchVideoDetailsAsync(cleanVid, AudioQuality.HIGH_QUALITY)
                ?.relatedTracks
                ?.map { it.track }
                ?.filter {
                    it.id != currentTrack.id &&
                        it.youtubeVideoId.isNotBlank() &&
                        it.youtubeVideoId !in excludeVideoIds
                }
                .orEmpty()
        } catch (_: Exception) {
            emptyList()
        }

        val mixIndex = autoplayMixCounter.getAndIncrement()
        val rotatingQueries = listOf(
            "Top $categoryContext Hit Songs Official Audio",
            "Trending $categoryContext Mix New Releases",
            "$cleanTitle similar songs official audio",
            "$cleanArtist similar artists hit songs",
            "Popular $categoryContext Playlist Nonstop Hits",
            "Evergreen $categoryContext Melodies Audio",
            "Latest $categoryContext Chartbusters Official Audio",
            "Viral $categoryContext Chill & Party Songs"
        )
        val primaryQuery = rotatingQueries[mixIndex % rotatingQueries.size]
        val secondaryQuery = rotatingQueries[(mixIndex + 3) % rotatingQueries.size]

        val searchedPrimary = ytExtractor.searchYouTubeTracksPage(
            query = primaryQuery,
            quality = AudioQuality.HIGH_QUALITY,
            categoryLabel = categoryContext,
            continuationToken = null
        ).tracks

        val searchedSecondary = if (seedWatchTracks.size < 4) {
            ytExtractor.searchYouTubeTracksPage(
                query = secondaryQuery,
                quality = AudioQuality.HIGH_QUALITY,
                categoryLabel = categoryContext,
                continuationToken = null
            ).tracks
        } else {
            emptyList()
        }

        val seenIds = HashSet<String>(excludeVideoIds).apply {
            add(currentTrack.youtubeVideoId)
        }
        val combinedPool = mutableListOf<TrackEntity>()
        val maxSize = maxOf(seedWatchTracks.size, searchedPrimary.size, searchedSecondary.size)
        for (i in 0 until maxSize) {
            if (i < seedWatchTracks.size) {
                val t = seedWatchTracks[i]
                if (t.id != currentTrack.id && seenIds.add(t.youtubeVideoId)) combinedPool.add(t)
            }
            if (i < searchedPrimary.size) {
                val t = searchedPrimary[i]
                if (t.id != currentTrack.id && seenIds.add(t.youtubeVideoId)) combinedPool.add(t)
            }
            if (i < searchedSecondary.size) {
                val t = searchedSecondary[i]
                if (t.id != currentTrack.id && seenIds.add(t.youtubeVideoId)) combinedPool.add(t)
            }
        }

        // SN7–SN10: Rank by mood/language/related-artist vibe + enforce 1-2 track artist variety
        val vibeRanked = com.royalyt.music.ui.state.DailyMixEngine.generateSmartMixForTrack(
            seedTrack = currentTrack,
            candidateTracks = combinedPool,
            maxItems = 24
        )
        val finalSelection = ContentSafetyFilter.filterTracks(vibeRanked.ifEmpty { combinedPool })
        finalSelection.map { upsertAndMergeTrackState(it) }
    }

    suspend fun fetchWatchDetails(
        videoId: String,
        quality: AudioQuality = AudioQuality.HIGH_QUALITY
    ): WatchVideoDetails? = withContext(Dispatchers.IO) {
        val details = ytExtractor.fetchWatchVideoDetailsAsync(videoId, quality) ?: return@withContext null
        if (ContentSafetyFilter.isBlockedWatchDetails(details)) return@withContext null
        val mergedRelated = ContentSafetyFilter.filterRelatedTracks(details.relatedTracks).map { item ->
            val mergedTrack = upsertAndMergeTrackState(item.track)
            item.copy(track = mergedTrack)
        }
        details.copy(relatedTracks = mergedRelated)
    }

    suspend fun fetchCommentsPage(
        videoId: String,
        continuationToken: String? = null
    ): YouTubeCommentsPage = withContext(Dispatchers.IO) {
        ytExtractor.fetchYouTubeCommentsPageAsync(videoId, continuationToken)
    }

    suspend fun persistWatchRelatedTracks(items: List<RelatedWatchTrack>): List<RelatedWatchTrack> =
        withContext(Dispatchers.IO) {
            ContentSafetyFilter.filterRelatedTracks(items).map { item ->
                val mergedTrack = upsertAndMergeTrackState(item.track)
                item.copy(track = mergedTrack)
            }
        }

    suspend fun fetchRelatedContinuationPage(
        continuationToken: String,
        excludeVideoIds: Set<String>,
        quality: AudioQuality = AudioQuality.HIGH_QUALITY
    ): Pair<List<RelatedWatchTrack>, String?> = withContext(Dispatchers.IO) {
        val (rawItems, nextToken) = ytExtractor.fetchRelatedContinuationAsync(
            continuationToken = continuationToken,
            excludeVideoIds = excludeVideoIds,
            quality = quality
        )
        val merged = ContentSafetyFilter.filterRelatedTracks(rawItems).map { item ->
            item.copy(track = upsertAndMergeTrackState(item.track))
        }
        merged to nextToken
    }

    /**
     * SN-3 & SN-7: Unlimited Up Next Pagination below the player and inside Up Next Queue.
     * Uses an unbounded rotating query pool + cycle modifiers and multi-query fallback
     * so Up Next never freezes at 68 or 31 items.
     */
    suspend fun fetchInfiniteRelatedTracksPage(
        seedTrack: TrackEntity,
        pageIndex: Int,
        excludeVideoIds: Set<String>,
        quality: AudioQuality = AudioQuality.HIGH_QUALITY
    ): List<RelatedWatchTrack> = withContext(Dispatchers.IO) {
        val cleanArtist = seedTrack.artist.substringBefore(",").trim().ifBlank { "Trending" }
        val cleanTitle = seedTrack.title.replace(Regex("""[\(\[\|].*"""), "").trim().take(32).ifBlank { cleanArtist }
        val firstWordTitle = cleanTitle.split(" ").firstOrNull { it.length >= 3 } ?: cleanArtist
        val cat = seedTrack.category.takeIf {
            it.isNotBlank() && !it.equals("YouTube Search", ignoreCase = true) && !it.equals("Up Next", ignoreCase = true)
        } ?: "Music"

        val basePool = listOf(
            "$cleanArtist best songs videos",
            "$cleanTitle similar songs videos",
            "Top $cat trending videos songs",
            "$cleanArtist latest hits full video",
            "Popular $cat superhit videos",
            "Trending YouTube videos India $cat",
            "$cleanArtist official music video HD",
            "$cleanTitle remix cover acoustic",
            "$cleanArtist live performance concert",
            "Best of $cleanArtist jukebox hits",
            "$cat evergreen hit songs collection",
            "$firstWordTitle hit songs official video",
            "$cleanArtist new release songs",
            "Top 50 $cat songs nonstop",
            "$cleanArtist duet romantic songs",
            "$cat viral trending songs today",
            "$cleanArtist unplugged studio version",
            "$cleanTitle full audio lyrical video",
            "Superhit $cat party dance songs",
            "$cleanArtist soulful melodies hits",
            "Most viewed $cat songs YouTube",
            "$cleanArtist golden hits collection",
            "$firstWordTitle trending video songs",
            "Latest $cat chartbuster songs"
        )
        val cycleModifiers = listOf(
            "",
            "official",
            "HD",
            "full song",
            "hits",
            "nonstop",
            "collection",
            "2025",
            "2024",
            "classic",
            "unplugged",
            "mix"
        )

        val collected = mutableListOf<RelatedWatchTrack>()
        val seenIds = HashSet<String>(excludeVideoIds)

        for (attempt in 0 until 3) {
            val idx = pageIndex + attempt * 7
            val baseQuery = basePool[idx % basePool.size]
            val cycleMod = cycleModifiers[(idx / basePool.size) % cycleModifiers.size]
            val query = if (cycleMod.isBlank()) baseQuery else "$baseQuery $cycleMod"

            val page = ytExtractor.searchYouTubeTracksPage(
                query = query,
                quality = quality,
                categoryLabel = cat,
                continuationToken = null
            )
            val fresh = ContentSafetyFilter.filterTracks(page.tracks)
                .filter { it.youtubeVideoId.isNotBlank() && seenIds.add(it.youtubeVideoId) }
                .map { t ->
                    val persisted = upsertAndMergeTrackState(t)
                    RelatedWatchTrack(
                        track = persisted,
                        viewCountText = "",
                        uploadDateText = ""
                    )
                }
            collected.addAll(fresh)
            if (collected.size >= 8) break
        }
        collected
    }

    /**
     * SN2: Unlimited mood/language/category-matched Mix pagination for MixPlaylistSheet.
     * Always deduplicates strictly by videoId and rotates modifiers endlessly.
     */
    suspend fun fetchInfiniteMixTracksPage(
        seedTrack: TrackEntity,
        pageIndex: Int,
        excludeVideoIds: Set<String>,
        quality: AudioQuality = AudioQuality.HIGH_QUALITY
    ): List<TrackEntity> = withContext(Dispatchers.IO) {
        val detectedLang = com.royalyt.music.ui.state.DailyMixEngine.detectLanguage(
            seedTrack.title,
            seedTrack.artist,
            seedTrack.category
        )
        val detectedMood = com.royalyt.music.ui.state.DailyMixEngine.detectMood(
            seedTrack.title,
            seedTrack.artist,
            seedTrack.category
        )
        val cleanArtist = seedTrack.artist.substringBefore(",").trim().ifBlank { detectedLang ?: "Hindi" }
        val langTag = detectedLang ?: seedTrack.category.takeIf {
            it.isNotBlank() && !it.equals("YouTube Search", true) && !it.equals("Up Next", true) && !it.equals("All", true)
        } ?: "Hindi"
        val moodTag = detectedMood ?: "Hits"

        val baseQueries = listOf(
            "$langTag $moodTag songs official audio",
            "latest $langTag $moodTag hits playlist",
            "$cleanArtist similar $langTag songs",
            "best $langTag $moodTag nonstop mix",
            "trending $langTag $moodTag new releases",
            "evergreen $langTag $moodTag superhits",
            "top $langTag romantic and $moodTag songs",
            "$cleanArtist best $moodTag collection",
            "soulful $langTag $moodTag jukebox",
            "viral $langTag $moodTag songs today",
            "popular $langTag $moodTag melodies",
            "$langTag $moodTag acoustic unplugged"
        )
        val cycleMods = listOf("", "official", "HD", "full audio", "nonstop", "new", "classic", "hits", "2025", "2024", "special", "radio")

        val seen = HashSet<String>()
        excludeVideoIds.forEach { id ->
            val clean = id.removePrefix("yt_live_").removePrefix("yt_").trim()
            if (clean.isNotEmpty()) seen.add(clean)
            if (id.isNotBlank()) seen.add(id)
        }
        val seedClean = seedTrack.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        if (seedClean.isNotEmpty()) seen.add(seedClean)
        seen.add(seedTrack.id)

        val collected = mutableListOf<TrackEntity>()
        val rng = java.util.Random((pageIndex.toLong() * 48271L) xor System.nanoTime())
        for (attempt in 0 until 3) {
            val idx = pageIndex + attempt * 5
            val qBase = baseQueries[idx % baseQueries.size]
            val mod = cycleMods[(idx / baseQueries.size) % cycleMods.size]
            val query = if (mod.isBlank()) qBase else "$qBase $mod"
            val page = runCatching {
                ytExtractor.searchYouTubeTracksPage(
                    query = query,
                    quality = quality,
                    categoryLabel = langTag,
                    continuationToken = null
                )
            }.getOrNull() ?: continue
            val fresh = ContentSafetyFilter.filterTracks(page.tracks)
                .filter { t ->
                    val vid = t.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
                    vid.isNotEmpty() && seen.add(vid) && seen.add(t.id)
                }
                .map { upsertAndMergeTrackState(it) }
                .shuffled(rng)
            collected.addAll(fresh)
            if (collected.size >= 14) break
        }
        com.royalyt.music.ui.state.DailyMixEngine.applyArtistVariety(
            ranked = collected,
            seedArtist = seedTrack.artist,
            maxItems = collected.size,
            maxConsecutivePerArtist = 2
        )
    }

    /**
     * SN-25 & SN12: Search YouTube with type filter + duration filter.
     */
    suspend fun searchYouTubeWithFilter(
        query: String,
        filter: SearchFilterType,
        durationFilter: SearchDurationFilter = SearchDurationFilter.ANY,
        quality: AudioQuality,
        continuationToken: String? = null,
        recordSearchHistory: Boolean = false,
        accountKey: String = "guest"
    ): YouTubeSearchPage = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (ContentSafetyFilter.isBlockedQuery(cleanQuery)) {
            return@withContext YouTubeSearchPage(emptyList(), null)
        }
        val scopedKey = accountKey.trim().lowercase(Locale.US).ifBlank { "guest" }
        if (recordSearchHistory && cleanQuery.isNotEmpty() && continuationToken == null) {
            musicDao.insertSearchQuery(SearchHistoryEntity(query = cleanQuery, accountKey = scopedKey))
        }
        val baseQuery = when (filter) {
            SearchFilterType.ALL -> cleanQuery
            SearchFilterType.AUDIO -> "$cleanQuery official audio"
            SearchFilterType.VIDEOS -> "$cleanQuery full video"
            SearchFilterType.SHORTS -> "$cleanQuery #shorts"
            SearchFilterType.LIVE -> "$cleanQuery live stream"
            SearchFilterType.PLAYLISTS -> "$cleanQuery full playlist jukebox"
            SearchFilterType.CHANNELS -> cleanQuery
        }
        val effectiveQuery = when {
            filter == SearchFilterType.CHANNELS || filter == SearchFilterType.SHORTS -> baseQuery
            durationFilter == SearchDurationFilter.LONG -> "$baseQuery full length"
            else -> baseQuery
        }
        val (page, extraChannels) = coroutineScope {
            val mainDeferred = async {
                if (filter == SearchFilterType.SHORTS) {
                    ytExtractor.searchYouTubeShortsPage(
                        query = effectiveQuery,
                        quality = quality,
                        continuationToken = continuationToken
                    )
                } else {
                    ytExtractor.searchYouTubeTracksPage(
                        query = effectiveQuery,
                        quality = quality,
                        categoryLabel = if (filter == SearchFilterType.LIVE) "LIVE" else "YouTube Search",
                        continuationToken = continuationToken,
                        searchFilter = filter
                    )
                }
            }

            // Always search genuine original YouTube channels in parallel on initial queries
            val channelsDeferred = if (continuationToken == null &&
                cleanQuery.isNotBlank() &&
                filter != SearchFilterType.CHANNELS &&
                filter != SearchFilterType.SHORTS
            ) {
                async {
                    runCatching {
                        ytExtractor.searchYouTubeTracksPage(
                            query = cleanQuery,
                            quality = quality,
                            categoryLabel = "Channels",
                            continuationToken = null,
                            searchFilter = SearchFilterType.CHANNELS
                        ).channels
                    }.getOrDefault(emptyList())
                }
            } else null

            mainDeferred.await() to channelsDeferred?.await().orEmpty()
        }

        val durationMatchedTracks = when (durationFilter) {
            SearchDurationFilter.ANY -> page.tracks
            SearchDurationFilter.SHORT -> page.tracks.filter { it.durationSec in 1..240 }
            SearchDurationFilter.LONG -> page.tracks.filter { it.durationSec >= 1200 }
        }
        val persisted = ContentSafetyFilter.filterTracks(durationMatchedTracks)
            .map { upsertAndMergeTrackState(it) }
            .distinctBy { it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id } }

        val mergedChannels = YouTubeChannelBrowseClient.rankChannelsForQuery(
            channels = ContentSafetyFilter.filterChannels(page.channels + extraChannels),
            query = cleanQuery
        ).take(12)

        YouTubeSearchPage(
            tracks = persisted,
            nextContinuationToken = page.nextContinuationToken,
            channels = mergedChannels
        )
    }

    /**
     * SN3, SN4, SN5, SN6, SN8 & SN9: Strictly loads real YouTube channel data by `channelId` (`browseId`)
     * via InnerTube `/youtubei/v1/browse`. ZERO display-name keyword search fallback.
     */
    suspend fun fetchChannelBrowseTab(
        channelId: String,
        handleHint: String,
        tab: ChannelProfileTab,
        quality: AudioQuality = AudioQuality.HIGH_QUALITY
    ): Result<ChannelBrowseResult> = withContext(Dispatchers.IO) {
        val result = YouTubeChannelBrowseClient.fetchChannelTab(
            channelId = channelId,
            handleHint = handleHint,
            tab = tab,
            quality = quality
        )
        result.map { browse ->
            val persisted = ContentSafetyFilter.filterTracks(browse.tracks)
                .map { upsertAndMergeTrackState(it) }
                .distinctBy { it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id } }
            browse.copy(tracks = persisted)
        }
    }

    /**
     * Resolves a canonical `UC...` channel ID from a `@handle` or URL without keyword searching.
     */
    suspend fun resolveCanonicalChannelId(channelIdOrHandle: String, handleHint: String = ""): String? =
        YouTubeChannelBrowseClient.resolveCanonicalBrowseId(channelIdOrHandle, handleHint)

    data class PersistedCreatorMedia(
        val localPath: String,
        val durationSec: Int,
        val fileSizeBytes: Long
    )

    suspend fun insertTracksIgnore(tracks: List<TrackEntity>) = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) return@withContext
        tracks.forEach { t ->
            try {
                upsertAndMergeTrackState(t)
            } catch (_: Exception) {
            }
        }
    }

    suspend fun persistPickedCreatorMediaToInternalStorage(
        uriString: String,
        isShort: Boolean
    ): PersistedCreatorMedia? = withContext(Dispatchers.IO) {
        val trimmed = uriString.trim()
        if (!trimmed.startsWith("content://", ignoreCase = true) && !trimmed.startsWith("file://", ignoreCase = true)) {
            return@withContext null
        }
        try {
            val uri = Uri.parse(trimmed)
            val dir = File(context.filesDir, "creator_media").apply { mkdirs() }
            val ext = context.contentResolver.getType(uri)?.let { mime ->
                when {
                    mime.contains("mp4", true) -> "mp4"
                    mime.contains("webm", true) -> "webm"
                    mime.contains("mpeg", true) || mime.contains("mp3", true) -> "mp3"
                    mime.contains("audio", true) -> "m4a"
                    else -> "mp4"
                }
            } ?: "mp4"
            val destFile = File(dir, "creator_${if (isShort) "short" else "video"}_${System.currentTimeMillis()}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        output.write(buf, 0, r)
                    }
                    output.flush()
                }
            } ?: return@withContext null

            if (!destFile.exists() || destFile.length() <= 512L) {
                destFile.delete()
                return@withContext null
            }

            var durationSec = if (isShort) 45 else 180
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(destFile.absolutePath)
                val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                if (durMs != null && durMs > 1000L) {
                    durationSec = (durMs / 1000L).toInt().coerceAtLeast(1)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    mmr.release()
                } catch (_: Exception) {
                }
            }

            PersistedCreatorMedia(
                localPath = destFile.absolutePath,
                durationSec = durationSec,
                fileSizeBytes = destFile.length()
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun persistPickedImageToInternalStorage(uriString: String): String? = withContext(Dispatchers.IO) {
        val trimmed = uriString.trim()
        if (trimmed.isBlank()) return@withContext null
        if (trimmed.startsWith("/")) return@withContext trimmed.takeIf { File(it).exists() }
        if (!trimmed.startsWith("content://", ignoreCase = true) && !trimmed.startsWith("file://", ignoreCase = true)) {
            return@withContext trimmed
        }
        try {
            val uri = Uri.parse(trimmed)
            val dir = File(context.filesDir, "creator_media/images").apply { mkdirs() }
            val destFile = File(dir, "img_${System.currentTimeMillis()}_${uriString.hashCode().ushr(1)}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        output.write(buf, 0, r)
                    }
                    output.flush()
                }
            } ?: return@withContext null
            if (destFile.exists() && destFile.length() > 128L) destFile.absolutePath else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun resolvePlayableVideoStreamForShort(
        track: TrackEntity,
        targetHeight: Int = 720,
        forceRefresh: Boolean = false
    ): ExtractedAudioStream? = ytExtractor.resolvePlayableVideoStreamAsync(
        track = track,
        targetHeight = targetHeight,
        forceRefresh = forceRefresh
    )

    /**
     * SN-23: Dedicated Explore & Trending Hub category loader.
     */
    suspend fun fetchExploreTabTracks(
        tab: ExploreTrendingTab,
        quality: AudioQuality = AudioQuality.HIGH_QUALITY
    ): List<TrackEntity> = withContext(Dispatchers.IO) {
        val page = ytExtractor.searchYouTubeTracksPage(
            query = tab.searchQuery,
            quality = quality,
            categoryLabel = if (tab == ExploreTrendingTab.LIVE) "LIVE" else tab.label,
            continuationToken = null
        )
        ContentSafetyFilter.filterTracks(page.tracks).map { upsertAndMergeTrackState(it) }.distinctBy { it.youtubeVideoId }
    }

    /**
     * SN-10 & SN-12: Resolve a single YouTube videoId into a playable TrackEntity using Watch Details / Player metadata.
     */
    suspend fun resolveSingleVideoTrack(
        videoId: String,
        isShort: Boolean = false,
        isLive: Boolean = false,
        quality: AudioQuality = AudioQuality.HIGH_QUALITY
    ): TrackEntity = withContext(Dispatchers.IO) {
        val cleanVid = videoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        val existing = musicDao.getTrackById(if (isLive) "yt_live_$cleanVid" else "yt_$cleanVid")
            ?: musicDao.getTrackById("yt_$cleanVid")
        if (existing != null) return@withContext existing

        val details = try {
            ytExtractor.fetchWatchVideoDetailsAsync(cleanVid, quality)
        } catch (_: Exception) {
            null
        }
        val resolved = TrackEntity(
            id = if (isLive) "yt_live_$cleanVid" else "yt_$cleanVid",
            youtubeVideoId = cleanVid,
            title = details?.title?.takeIf { it.isNotBlank() } ?: "YouTube Video ($cleanVid)",
            artist = details?.channelName?.takeIf { it.isNotBlank() } ?: "YouTube",
            album = when {
                isLive -> "YouTube LIVE"
                isShort -> "YouTube Shorts"
                else -> "YouTube Direct Link"
            },
            durationSec = if (isLive) 0 else if (isShort) 45 else 240,
            thumbnailUrl = "https://i.ytimg.com/vi/$cleanVid/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://$cleanVid",
            category = when {
                isLive -> "LIVE"
                isShort -> "Shorts"
                else -> "YouTube"
            },
            bitrateKbps = quality.bitrateKbps
        )
        upsertAndMergeTrackState(resolved)
    }

    /**
     * SN-14: One-tap Save to Study List (auto-creates/uses "Study List" folder).
     */
    suspend fun saveTrackToStudyList(track: TrackEntity): Long = withContext(Dispatchers.IO) {
        val existing = musicDao.getFolderByNameOnce("Study List")
        val folderId = existing?.folderId ?: run {
            getFolderDirectory("Study List")
            musicDao.insertFolder(
                FolderEntity(
                    name = "Study List",
                    description = "Saved classes, lectures & study videos",
                    isSystemDefault = false
                )
            )
        }
        upsertAndMergeTrackState(track)
        musicDao.addTrackToFolder(
            FolderTrackCrossRef(
                folderId = folderId,
                trackId = track.id,
                localFolderFilePath = track.localFilePath
            )
        )
        folderId
    }

    /**
     * SN-27: Save playback progress (seconds) on TrackEntity so Watch History thumbnails show red resume bars.
     */
    suspend fun updateTrackPlaybackProgress(trackId: String, positionSec: Int) = withContext(Dispatchers.IO) {
        try {
            musicDao.updateTrackPlaybackProgress(trackId, positionSec.coerceAtLeast(0))
        } catch (_: Exception) {
        }
    }

    suspend fun recordListeningEvent(
        track: TrackEntity,
        durationPlayedSec: Int
    ) = withContext(Dispatchers.IO) {
        if (durationPlayedSec < 5) return@withContext
        musicDao.insertListeningEvent(
            ListeningEventEntity(
                trackId = track.id,
                youtubeVideoId = track.youtubeVideoId,
                title = track.title,
                artist = track.artist,
                thumbnailUrl = track.thumbnailUrl,
                durationPlayedSec = durationPlayedSec.coerceAtMost(7200),
                playedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun importYouTubePlaylist(
        playlistUrlOrId: String,
        quality: AudioQuality,
        onProgress: (loadedCount: Int, totalCount: Int, statusText: String) -> Unit
    ): Result<Pair<FolderEntity, Int>> = withContext(Dispatchers.IO) {
        try {
            val imported = ytExtractor.fetchYouTubePlaylistTracksAsync(
                playlistUrlOrId = playlistUrlOrId,
                quality = quality,
                onProgress = onProgress
            ) ?: return@withContext Result.failure(
                IllegalStateException("Could not load playlist. Make sure the playlist is Public or Unlisted.")
            )

            onProgress(imported.tracks.size, imported.tracks.size, "Saving ${imported.tracks.size} tracks to local library...")
            val baseName = imported.playlistTitle.trim().ifBlank { "YouTube Playlist" }
            val existingFolder = musicDao.getFolderByNameOnce(baseName)
            val folderId = existingFolder?.folderId ?: run {
                getFolderDirectory(baseName)
                musicDao.insertFolder(
                    FolderEntity(
                        name = baseName,
                        description = "Imported from YouTube (${imported.tracks.size} tracks)",
                        isSystemDefault = false
                    )
                )
            }
            val folder = musicDao.getFolderById(folderId) ?: FolderEntity(
                folderId = folderId,
                name = baseName,
                description = "Imported from YouTube (${imported.tracks.size} tracks)",
                isSystemDefault = false
            )

            imported.tracks.forEach { track ->
                val saved = upsertAndMergeTrackState(track)
                musicDao.addTrackToFolder(
                    FolderTrackCrossRef(
                        folderId = folderId,
                        trackId = saved.id
                    )
                )
            }

            Result.success(folder to imported.tracks.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportLibraryBackupJson(prefs: UserAppPrefs): String {
        return LibraryBackupManager.exportBackupJson(musicDao, prefs)
    }

    suspend fun restoreLibraryBackupJson(
        jsonText: String,
        prefsRepo: UserPreferencesRepository
    ): Result<BackupSummary> {
        return LibraryBackupManager.restoreBackupJson(jsonText, musicDao, prefsRepo)
    }

    /**
     * Starter catalog with 100% genuine, exact-matching YouTube videoIds for each song.
     */
    private fun buildVerifiedYouTubeAndAudioCatalog(): List<TrackEntity> =
        StarterCatalogData.buildVerifiedYouTubeAndAudioCatalog()
}
