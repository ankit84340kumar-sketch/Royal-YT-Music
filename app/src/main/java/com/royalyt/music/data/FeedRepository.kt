package com.royalyt.music.data

import com.royalyt.music.data.local.AudioQuality
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.repository.MusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Modular Home feed repository wrapper enforcing background IO execution
 * and a hard stream/network watchdog timeout so callers never stall the UI.
 */
class FeedRepository(
    private val musicRepository: MusicRepository
) {
    suspend fun fetchFreshHomeFeed(
        quality: AudioQuality,
        queries: List<Pair<String, String>>,
        excludeVideoIds: Set<String> = emptySet(),
        demoteVideoIds: Set<String> = emptySet(),
        shuffleSeed: Int = 0,
        timeoutMs: Long = FEED_WATCHDOG_TIMEOUT_MS
    ): List<TrackEntity> = withContext(Dispatchers.IO) {
        withTimeoutOrNull(timeoutMs) {
            musicRepository.syncYouTubeHomeFeed(
                quality = quality,
                queries = queries,
                excludeVideoIds = excludeVideoIds,
                demoteVideoIds = demoteVideoIds,
                shuffleSeed = shuffleSeed
            )
        }.orEmpty()
    }

    companion object {
        const val FEED_WATCHDOG_TIMEOUT_MS = 8_000L
    }
}
