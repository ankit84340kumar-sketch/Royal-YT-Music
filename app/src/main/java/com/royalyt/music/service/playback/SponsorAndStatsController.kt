package com.royalyt.music.service.playback

import android.os.SystemClock
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.local.UserAppPrefs
import com.royalyt.music.data.remote.LyricsAndSponsorBlockRepository
import com.royalyt.music.data.remote.SponsorSegment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Manages SponsorBlock segment lookup & skip state plus listening time accumulation
 * cleanly outside the main playback service body.
 */
class SponsorAndStatsController(
    private val scope: CoroutineScope,
    private val onListeningSecondsLogged: () -> ((TrackEntity, Int) -> Unit)?
) {
    private var sponsorFetchJob: Job? = null

    @Volatile
    var sponsorBlockEnabled: Boolean = true
        private set

    @Volatile
    var sponsorBlockCategories: Set<String> = UserAppPrefs.DEFAULT_SPONSOR_BLOCK_CATEGORIES
        private set

    @Volatile
    private var activeSponsorSegments: List<SponsorSegment> = emptyList()
    private val suppressedSegmentUuids = HashSet<String>()

    @Volatile
    var lastSkippedSegment: SponsorSegment? = null
        private set

    private var activeListeningTrack: TrackEntity? = null
    private var accumulatedListeningMs: Long = 0L
    private var lastTickElapsedMs: Long = 0L
    private var reportedFiveSecForTrackId: String? = null

    fun configureSponsorBlock(
        enabled: Boolean,
        categories: Set<String>,
        currentTrack: TrackEntity?,
        onClearBanner: () -> Unit
    ) {
        sponsorBlockEnabled = enabled
        sponsorBlockCategories = categories
        if (!enabled) {
            activeSponsorSegments = emptyList()
            onClearBanner()
        } else if (currentTrack != null) {
            loadForTrack(currentTrack) {}
        }
    }

    fun loadForTrack(
        track: TrackEntity,
        onSegmentsReady: (TrackEntity) -> Unit
    ) {
        sponsorFetchJob?.cancel()
        activeSponsorSegments = emptyList()
        suppressedSegmentUuids.clear()
        lastSkippedSegment = null

        if (!sponsorBlockEnabled || sponsorBlockCategories.isEmpty()) return
        val vid = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        if (vid.length != 11) return

        sponsorFetchJob = scope.launch {
            val segments = LyricsAndSponsorBlockRepository.fetchSponsorSegments(
                videoId = vid,
                enabledCategories = sponsorBlockCategories
            )
            activeSponsorSegments = segments
            onSegmentsReady(track)
        }
    }

    fun findSkippableSegment(positionMs: Long, isLiveStream: Boolean): SponsorSegment? {
        if (!sponsorBlockEnabled || activeSponsorSegments.isEmpty() || isLiveStream) return null
        val match = activeSponsorSegments.firstOrNull { seg ->
            seg.uuid !in suppressedSegmentUuids &&
                positionMs >= seg.startMs &&
                positionMs < (seg.endMs - 550L)
        } ?: return null
        suppressedSegmentUuids.add(match.uuid)
        lastSkippedSegment = match
        return match
    }

    fun consumeLastSkippedForUndo(bannerSegment: SponsorSegment?): SponsorSegment? {
        val seg = lastSkippedSegment ?: bannerSegment ?: return null
        suppressedSegmentUuids.add(seg.uuid)
        lastSkippedSegment = null
        return seg
    }

    fun resetSponsorState() {
        sponsorFetchJob?.cancel()
        activeSponsorSegments = emptyList()
        suppressedSegmentUuids.clear()
        lastSkippedSegment = null
    }

    fun startNewTrackStats(track: TrackEntity) {
        flushListeningSeconds()
        activeListeningTrack = track
        accumulatedListeningMs = 0L
        lastTickElapsedMs = 0L
        reportedFiveSecForTrackId = null
    }

    fun tickListening(track: TrackEntity, isActivelyPlaying: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (activeListeningTrack?.id != track.id) {
            flushListeningSeconds()
            activeListeningTrack = track
            accumulatedListeningMs = 0L
            lastTickElapsedMs = if (isActivelyPlaying) now else 0L
            reportedFiveSecForTrackId = null
            return
        }
        if (isActivelyPlaying) {
            if (lastTickElapsedMs > 0L) {
                val delta = (now - lastTickElapsedMs).coerceIn(0L, 2_500L)
                accumulatedListeningMs += delta
            }
            lastTickElapsedMs = now
            // SN26: Guarantee Watch History & listening event is logged once >5s passes
            if (accumulatedListeningMs >= 5_000L && reportedFiveSecForTrackId != track.id) {
                reportedFiveSecForTrackId = track.id
                val secToLog = (accumulatedListeningMs / 1000L).toInt().coerceAtLeast(5)
                accumulatedListeningMs -= secToLog * 1000L
                onListeningSecondsLogged()?.invoke(track, secToLog)
            } else if (accumulatedListeningMs >= 60_000L) {
                val secToLog = (accumulatedListeningMs / 1000L).toInt()
                accumulatedListeningMs -= secToLog * 1000L
                onListeningSecondsLogged()?.invoke(track, secToLog)
            }
        } else {
            lastTickElapsedMs = 0L
        }
    }

    fun flushListeningSeconds() {
        val track = activeListeningTrack
        val sec = (accumulatedListeningMs / 1000L).toInt()
        accumulatedListeningMs = 0L
        lastTickElapsedMs = 0L
        if (track != null && sec >= 5) {
            onListeningSecondsLogged()?.invoke(track, sec)
        }
    }

    fun clearAll() {
        flushListeningSeconds()
        activeListeningTrack = null
        resetSponsorState()
    }
}
