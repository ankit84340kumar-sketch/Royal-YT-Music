package com.royalyt.music.data.remote

import com.royalyt.music.data.local.*
import com.royalyt.music.data.remote.*
import com.royalyt.music.data.repository.*
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.NotificationChannelManager

import android.os.SystemClock
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Official-protocol YouTube Playback Telemetry Reporter (Part 5/5).
 *
 * Reports genuine online playback (audio mode, video mode, Shorts, and background playback)
 * back to YouTube using the user's real YouTube cookies + `SAPISIDHASH` authorization header so
 * Watch History on youtube.com, recommendations, and view counts stay in sync.
 *
 * Pings sent per playback session (sharing one random 16-character `cpn`):
 *  1. `videostatsPlaybackUrl` (+ `ptrackingUrl` if present): once when real playback starts.
 *  2. `atrUrl`: once after ~5 seconds of real active playback.
 *  3. `videostatsWatchtimeUrl`: every ~30 seconds of active playback, and immediately on
 *     pause, seek, stop/end/track switch, or app background transition, with accurate
 *     `st`/`et`, `cmt`, `len`, `state`, `ver=2`, and `cpn`.
 *
 * Strictly never pings for offline/downloaded local files or downloads.
 * All network I/O is asynchronous on [Dispatchers.IO] and 100% fail-silent — a failed ping
 * never stops, delays, or interrupts playback.
 */
class YouTubePlaybackTracker(
    private val isShortsSurface: Boolean = false
) {

    companion object {
        private const val CPN_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        private const val CPN_LENGTH = 16
        private const val WATCHTIME_INTERVAL_MS = 30_000L
        private const val ATR_DELAY_MS = 5_000L
        private const val TRACKING_CACHE_TTL_MS = 15 * 60 * 1000L
        private const val MWEB_CLIENT_VERSION = "2.20250310.01.00"
        private const val YOUTUBE_ORIGIN = "https://www.youtube.com"

        private val secureRandom = SecureRandom()

        private data class CachedTrackingEntry(
            val tracking: PlaybackTrackingUrls,
            val cachedAtMs: Long
        )

        private val trackingCache = LruCache<String, CachedTrackingEntry>(128)

        private val pingHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectionPool(ConnectionPool(8, 3, TimeUnit.MINUTES))
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .writeTimeout(8, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        fun generateCpn(): String {
            val sb = StringBuilder(CPN_LENGTH)
            for (i in 0 until CPN_LENGTH) {
                sb.append(CPN_ALPHABET[secureRandom.nextInt(CPN_ALPHABET.length)])
            }
            return sb.toString()
        }

        fun cacheTrackingUrls(tracking: PlaybackTrackingUrls) {
            if (tracking.videoId.length != 11 || !tracking.hasAnyUrl()) return
            synchronized(trackingCache) {
                val existing = trackingCache.get(tracking.videoId)
                // Never downgrade an authenticated tracking entry with an unauthenticated one
                if (existing != null &&
                    existing.tracking.isAuthenticated &&
                    !tracking.isAuthenticated &&
                    (System.currentTimeMillis() - existing.cachedAtMs) < TRACKING_CACHE_TTL_MS
                ) {
                    return
                }
                trackingCache.put(
                    tracking.videoId,
                    CachedTrackingEntry(tracking, System.currentTimeMillis())
                )
            }
        }

        fun getCachedTrackingUrls(videoId: String): PlaybackTrackingUrls? {
            if (videoId.length != 11) return null
            synchronized(trackingCache) {
                val entry = trackingCache.get(videoId) ?: return null
                if ((System.currentTimeMillis() - entry.cachedAtMs) < TRACKING_CACHE_TTL_MS) {
                    return entry.tracking
                }
                trackingCache.remove(videoId)
                return null
            }
        }

        /**
         * Fetches authenticated `playbackTracking` URLs directly from InnerTube `/youtubei/v1/player`
         * using the user's real YouTube cookies + `SAPISIDHASH` header so History attribution on
         * youtube.com works reliably even when the media stream itself came from ANDROID_VR/IOS/NewPipe.
         */
        private fun fetchAuthenticatedPlaybackTrackingSync(videoId: String): PlaybackTrackingUrls? {
            if (videoId.length != 11) return null
            val cookieHeader = YouTubeAuthSessionManager.syncFromSystemCookieManager()
            val hasAuthCookies = cookieHeader.isNotBlank() &&
                YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(cookieHeader)
            val sapisidHash = if (hasAuthCookies) {
                YouTubeAuthSessionManager.buildSapisidHashHeader(YOUTUBE_ORIGIN)
            } else {
                null
            }

            return try {
                val clientObj = JSONObject().apply {
                    put("clientName", "MWEB")
                    put("clientVersion", MWEB_CLIENT_VERSION)
                    put("hl", Locale.getDefault().language.ifBlank { "en" })
                    put("gl", Locale.getDefault().country.ifBlank { "IN" })
                    put("platform", "MOBILE")
                    put("userAgent", YouTubeAuthSessionManager.CLEAN_CHROME_MOBILE_USER_AGENT)
                }
                val payload = JSONObject().apply {
                    put("videoId", videoId)
                    put("racyCheckOk", false)
                    put("contentCheckOk", false)
                    put("context", JSONObject().apply { put("client", clientObj) })
                }

                val reqBuilder = Request.Builder()
                    .url("$YOUTUBE_ORIGIN/youtubei/v1/player?prettyPrint=false")
                    .header("User-Agent", YouTubeAuthSessionManager.CLEAN_CHROME_MOBILE_USER_AGENT)
                    .header("Content-Type", "application/json")
                    .header("Origin", YOUTUBE_ORIGIN)
                    .header("Referer", "$YOUTUBE_ORIGIN/watch?v=$videoId")
                    .header("X-YouTube-Client-Name", "2")
                    .header("X-YouTube-Client-Version", MWEB_CLIENT_VERSION)

                if (hasAuthCookies) {
                    reqBuilder.header("Cookie", cookieHeader)
                    reqBuilder.header("X-Origin", YOUTUBE_ORIGIN)
                    reqBuilder.header("X-Goog-AuthUser", "0")
                    if (!sapisidHash.isNullOrBlank()) {
                        reqBuilder.header("Authorization", sapisidHash)
                    }
                }

                pingHttpClient.newCall(
                    reqBuilder.post(payload.toString().toRequestBody("application/json".toMediaType())).build()
                ).execute().use { resp ->
                    if (!resp.isSuccessful) return null
                    val raw = resp.body?.string() ?: return null
                    val root = JSONObject(raw)
                    val trackingObj = root.optJSONObject("playbackTracking") ?: return null
                    val playbackUrl = trackingObj.optJSONObject("videostatsPlaybackUrl")
                        ?.optString("baseUrl", "")?.trim()?.takeIf { it.startsWith("http") }
                    val watchtimeUrl = trackingObj.optJSONObject("videostatsWatchtimeUrl")
                        ?.optString("baseUrl", "")?.trim()?.takeIf { it.startsWith("http") }
                    val ptrackingUrl = trackingObj.optJSONObject("ptrackingUrl")
                        ?.optString("baseUrl", "")?.trim()?.takeIf { it.startsWith("http") }
                    val atrUrl = trackingObj.optJSONObject("atrUrl")
                        ?.optString("baseUrl", "")?.trim()?.takeIf { it.startsWith("http") }
                    val lenSec = root.optJSONObject("videoDetails")
                        ?.optString("lengthSeconds", "0")
                        ?.toDoubleOrNull()
                        ?.coerceAtLeast(0.0)
                        ?: 0.0
                    val parsed = PlaybackTrackingUrls(
                        videoId = videoId,
                        videostatsPlaybackUrl = playbackUrl,
                        videostatsWatchtimeUrl = watchtimeUrl,
                        ptrackingUrl = ptrackingUrl,
                        atrUrl = atrUrl,
                        lengthSeconds = lenSec,
                        isAuthenticated = hasAuthCookies
                    )
                    if (parsed.hasAnyUrl()) {
                        cacheTrackingUrls(parsed)
                        parsed
                    } else {
                        null
                    }
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    private val trackerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateLock = Any()

    private class ActiveSession(
        val videoId: String,
        val cpn: String,
        val startedElapsedMs: Long,
        val isShort: Boolean,
        var trackingUrls: PlaybackTrackingUrls?,
        var durationSec: Double,
        var hasSentPlaybackStart: Boolean = false,
        var hasSentAtr: Boolean = false,
        var isCurrentlyPlaying: Boolean = false,
        var segmentStartSec: Double = 0.0,
        var lastKnownPositionSec: Double = 0.0,
        var lastPlayingTickElapsedMs: Long = 0L,
        var accumulatedActivePlayMs: Long = 0L,
        var lastWatchtimePingElapsedMs: Long = 0L,
        var isMuted: Boolean = false,
        var volumePercent: Int = 100
    )

    private var activeSession: ActiveSession? = null

    /**
     * Prepares tracking for a new online YouTube playback.
     * Immediately resets and stays disabled for offline/downloaded local files or non-YouTube URLs.
     * When switching Audio <-> Video mode on the SAME videoId, preserves the active session & `cpn`.
     */
    fun prepareSession(
        videoId: String,
        durationMs: Long,
        isLocalOrOffline: Boolean,
        streamUrl: String,
        initialTracking: PlaybackTrackingUrls? = null
    ) {
        val cleanId = videoId.trim()
        val isLocalSource = isLocalOrOffline ||
            streamUrl.startsWith("/") ||
            streamUrl.startsWith("file://", ignoreCase = true) ||
            streamUrl.startsWith("content://", ignoreCase = true)

        if (isLocalSource || cleanId.length != 11) {
            stopAndFlush(finalPositionMs = 0L, ended = false)
            return
        }

        val durSec = (durationMs.coerceAtLeast(0L) / 1000.0).takeIf { it > 0.0 }
            ?: initialTracking?.lengthSeconds?.takeIf { it > 0.0 }
            ?: 0.0

        val existingToFlush: Pair<ActiveSession, Double>?
        val sessionRef: ActiveSession
        val needsAuthFetch: Boolean

        synchronized(stateLock) {
            val current = activeSession
            // Preserve the exact same session + CPN when switching MP3 <-> MP4 on the same video
            if (current != null && current.videoId == cleanId) {
                if (durSec > 0.0) current.durationSec = durSec
                if (initialTracking != null && initialTracking.hasAnyUrl() &&
                    (current.trackingUrls == null || (initialTracking.isAuthenticated && current.trackingUrls?.isAuthenticated == false))
                ) {
                    current.trackingUrls = initialTracking
                }
                return
            }

            existingToFlush = if (current != null) current to current.lastKnownPositionSec else null

            val cached = getCachedTrackingUrls(cleanId)
            val bestInitial = when {
                initialTracking != null && initialTracking.isAuthenticated && initialTracking.hasAnyUrl() -> initialTracking
                cached != null && cached.isAuthenticated && cached.hasAnyUrl() -> cached
                initialTracking != null && initialTracking.hasAnyUrl() -> initialTracking
                cached != null && cached.hasAnyUrl() -> cached
                else -> null
            }

            sessionRef = ActiveSession(
                videoId = cleanId,
                cpn = generateCpn(),
                startedElapsedMs = SystemClock.elapsedRealtime(),
                isShort = isShortsSurface,
                trackingUrls = bestInitial,
                durationSec = durSec.takeIf { it > 0.0 } ?: (bestInitial?.lengthSeconds ?: 0.0)
            )
            activeSession = sessionRef
            needsAuthFetch = bestInitial == null ||
                (YouTubeAuthSessionManager.isLoggedIn && !bestInitial.isAuthenticated)
        }

        // Flush previous track cleanly if one was active
        existingToFlush?.let { (prev, prevPosSec) ->
            flushSessionWatchtimeAsync(
                session = prev,
                endPosSec = prevPosSec,
                stateLabel = "paused",
                isFinal = true
            )
        }

        // Fetch authenticated tracking URLs asynchronously off the playback path if needed
        if (needsAuthFetch) {
            trackerScope.launch {
                val fetched = fetchAuthenticatedPlaybackTrackingSync(cleanId) ?: return@launch
                var shouldFireStartNow = false
                var startPosSec = 0.0
                synchronized(stateLock) {
                    if (activeSession !== sessionRef) return@synchronized
                    sessionRef.trackingUrls = fetched
                    if (sessionRef.durationSec <= 0.0 && fetched.lengthSeconds > 0.0) {
                        sessionRef.durationSec = fetched.lengthSeconds
                    }
                    if (sessionRef.isCurrentlyPlaying && !sessionRef.hasSentPlaybackStart) {
                        sessionRef.hasSentPlaybackStart = true
                        shouldFireStartNow = true
                        startPosSec = sessionRef.lastKnownPositionSec
                    }
                }
                if (shouldFireStartNow) {
                    firePlaybackStartPings(sessionRef, startPosSec)
                }
            }
        }
    }

    /**
     * Called when ExoPlayer actually begins playing (`isPlaying == true`).
     * Fires `videostatsPlaybackUrl` (+ `ptrackingUrl`) once per session and begins the watchtime segment.
     */
    fun onPlaybackStartedOrResumed(
        positionMs: Long,
        durationMs: Long,
        isMuted: Boolean = false,
        volumePercent: Int = 100
    ) {
        val posSec = positionMs.coerceAtLeast(0L) / 1000.0
        val now = SystemClock.elapsedRealtime()
        var sessionForStartPing: ActiveSession? = null

        synchronized(stateLock) {
            val s = activeSession ?: return
            if (durationMs > 0L) s.durationSec = durationMs / 1000.0
            s.isMuted = isMuted
            s.volumePercent = volumePercent.coerceIn(0, 100)
            s.lastKnownPositionSec = posSec

            if (!s.isCurrentlyPlaying) {
                s.isCurrentlyPlaying = true
                s.segmentStartSec = posSec
                s.lastPlayingTickElapsedMs = now
                if (s.lastWatchtimePingElapsedMs == 0L) {
                    s.lastWatchtimePingElapsedMs = now
                }
            }

            if (!s.hasSentPlaybackStart && s.trackingUrls != null) {
                s.hasSentPlaybackStart = true
                sessionForStartPing = s
            }
        }

        sessionForStartPing?.let { s ->
            trackerScope.launch {
                firePlaybackStartPings(s, posSec)
            }
        }
    }

    /**
     * Called periodically (e.g. every ~500ms-1000ms from the player progress ticker) ONLY while
     * media is genuinely playing (`exoPlayer.isPlaying == true`).
     * Drives the ~5s `atrUrl` ping and the ~30s `videostatsWatchtimeUrl` periodic pings in both
     * foreground and background playback.
     */
    fun onPlaybackProgressTick(
        positionMs: Long,
        durationMs: Long,
        isActivelyPlaying: Boolean,
        isMuted: Boolean = false,
        volumePercent: Int = 100
    ) {
        if (!isActivelyPlaying) return
        val posSec = positionMs.coerceAtLeast(0L) / 1000.0
        val now = SystemClock.elapsedRealtime()

        var sessionForStartPing: ActiveSession? = null
        var sessionForAtrPing: ActiveSession? = null
        var watchtimeSnapshot: Triple<ActiveSession, Double, Double>? = null

        synchronized(stateLock) {
            val s = activeSession ?: return
            if (durationMs > 0L) s.durationSec = durationMs / 1000.0
            s.isMuted = isMuted
            s.volumePercent = volumePercent.coerceIn(0, 100)

            if (!s.isCurrentlyPlaying) {
                s.isCurrentlyPlaying = true
                s.segmentStartSec = posSec
                s.lastPlayingTickElapsedMs = now
                if (s.lastWatchtimePingElapsedMs == 0L) {
                    s.lastWatchtimePingElapsedMs = now
                }
            } else {
                val deltaMs = (now - s.lastPlayingTickElapsedMs).coerceIn(0L, 5_000L)
                s.accumulatedActivePlayMs += deltaMs
                s.lastPlayingTickElapsedMs = now
            }
            s.lastKnownPositionSec = posSec

            if (!s.hasSentPlaybackStart && s.trackingUrls != null) {
                s.hasSentPlaybackStart = true
                sessionForStartPing = s
            }

            if (s.hasSentPlaybackStart && !s.hasSentAtr &&
                s.accumulatedActivePlayMs >= ATR_DELAY_MS &&
                s.trackingUrls?.atrUrl != null
            ) {
                s.hasSentAtr = true
                sessionForAtrPing = s
            }

            if (s.hasSentPlaybackStart &&
                (now - s.lastWatchtimePingElapsedMs) >= WATCHTIME_INTERVAL_MS &&
                s.trackingUrls?.videostatsWatchtimeUrl != null
            ) {
                val st = s.segmentStartSec
                val et = posSec.coerceAtLeast(st)
                s.segmentStartSec = et
                s.lastWatchtimePingElapsedMs = now
                if (et > st + 0.25) {
                    watchtimeSnapshot = Triple(s, st, et)
                }
            }
        }

        sessionForStartPing?.let { s ->
            trackerScope.launch { firePlaybackStartPings(s, posSec) }
        }
        sessionForAtrPing?.let { s ->
            trackerScope.launch { fireAtrPing(s, posSec) }
        }
        watchtimeSnapshot?.let { (s, st, et) ->
            trackerScope.launch {
                fireWatchtimePing(
                    session = s,
                    stSec = st,
                    etSec = et,
                    cmtSec = et,
                    stateLabel = "playing",
                    isFinal = false
                )
            }
        }
    }

    /**
     * Called when playback pauses (user pause, audio focus loss, buffering pause, etc.).
     * Immediately flushes the watched segment with `state=paused`.
     */
    fun onPlaybackPaused(positionMs: Long) {
        val posSec = positionMs.coerceAtLeast(0L) / 1000.0
        val now = SystemClock.elapsedRealtime()
        var snapshot: Triple<ActiveSession, Double, Double>? = null

        synchronized(stateLock) {
            val s = activeSession ?: return
            if (!s.isCurrentlyPlaying) return
            val deltaMs = (now - s.lastPlayingTickElapsedMs).coerceIn(0L, 5_000L)
            s.accumulatedActivePlayMs += deltaMs
            s.isCurrentlyPlaying = false
            s.lastPlayingTickElapsedMs = now
            s.lastKnownPositionSec = posSec

            if (s.hasSentPlaybackStart && s.trackingUrls?.videostatsWatchtimeUrl != null) {
                val st = s.segmentStartSec
                val et = posSec.coerceAtLeast(st)
                s.segmentStartSec = et
                s.lastWatchtimePingElapsedMs = now
                if (et > st + 0.25) {
                    snapshot = Triple(s, st, et)
                }
            }
        }

        snapshot?.let { (s, st, et) ->
            trackerScope.launch {
                fireWatchtimePing(
                    session = s,
                    stSec = st,
                    etSec = et,
                    cmtSec = et,
                    stateLabel = "paused",
                    isFinal = false
                )
            }
        }
    }

    /**
     * Called right before a user seek jumps from [oldPositionMs] to [newPositionMs].
     * Flushes the pre-seek watched segment so `st`/`et` remain accurate, then anchors
     * the new segment at [newPositionMs].
     */
    fun onSeek(oldPositionMs: Long, newPositionMs: Long) {
        val oldSec = oldPositionMs.coerceAtLeast(0L) / 1000.0
        val newSec = newPositionMs.coerceAtLeast(0L) / 1000.0
        val now = SystemClock.elapsedRealtime()
        var snapshot: Triple<ActiveSession, Double, Double>? = null

        synchronized(stateLock) {
            val s = activeSession ?: return
            if (s.isCurrentlyPlaying && s.hasSentPlaybackStart && s.trackingUrls?.videostatsWatchtimeUrl != null) {
                val st = s.segmentStartSec
                val et = oldSec.coerceAtLeast(st)
                if (et > st + 0.5) {
                    snapshot = Triple(s, st, et)
                    s.lastWatchtimePingElapsedMs = now
                }
            }
            s.segmentStartSec = newSec
            s.lastKnownPositionSec = newSec
            s.lastPlayingTickElapsedMs = now
        }

        snapshot?.let { (s, st, et) ->
            trackerScope.launch {
                fireWatchtimePing(
                    session = s,
                    stSec = st,
                    etSec = et,
                    cmtSec = newSec,
                    stateLabel = if (s.isCurrentlyPlaying) "playing" else "paused",
                    isFinal = false
                )
            }
        }
    }

    /**
     * Called when the app moves to the background (`ON_STOP`).
     * Flushes the current watched segment immediately while keeping the session alive so
     * ongoing background / lock-screen playback keeps reporting every ~30s.
     */
    fun onAppBackgrounded(currentPositionMs: Long, isStillPlaying: Boolean) {
        val posSec = currentPositionMs.coerceAtLeast(0L) / 1000.0
        val now = SystemClock.elapsedRealtime()
        var snapshot: Triple<ActiveSession, Double, Double>? = null

        synchronized(stateLock) {
            val s = activeSession ?: return
            if (!s.hasSentPlaybackStart || s.trackingUrls?.videostatsWatchtimeUrl == null) return
            val st = s.segmentStartSec
            val et = posSec.coerceAtLeast(st)
            s.lastKnownPositionSec = et
            s.segmentStartSec = et
            s.lastWatchtimePingElapsedMs = now
            if (et > st + 0.25) {
                snapshot = Triple(s, st, et)
            }
        }

        snapshot?.let { (s, st, et) ->
            trackerScope.launch {
                fireWatchtimePing(
                    session = s,
                    stSec = st,
                    etSec = et,
                    cmtSec = et,
                    stateLabel = if (isStillPlaying) "playing" else "paused",
                    isFinal = !isStillPlaying
                )
            }
        }
    }

    /**
     * Called when playback stops, completes (`STATE_ENDED`), switches tracks, or the player is released.
     * Flushes final watchtime (`final=1`) and clears the active session.
     */
    fun stopAndFlush(finalPositionMs: Long, ended: Boolean) {
        val posSec = finalPositionMs.coerceAtLeast(0L) / 1000.0
        val sessionToFlush: ActiveSession?

        synchronized(stateLock) {
            sessionToFlush = activeSession
            activeSession = null
        }

        if (sessionToFlush != null) {
            val endSec = if (ended && sessionToFlush.durationSec > 0.0) {
                maxOf(posSec, sessionToFlush.durationSec)
            } else {
                maxOf(posSec, sessionToFlush.lastKnownPositionSec)
            }
            flushSessionWatchtimeAsync(
                session = sessionToFlush,
                endPosSec = endSec,
                stateLabel = if (ended) "ended" else "paused",
                isFinal = true
            )
        }
    }

    private fun flushSessionWatchtimeAsync(
        session: ActiveSession,
        endPosSec: Double,
        stateLabel: String,
        isFinal: Boolean
    ) {
        if (!session.hasSentPlaybackStart) return
        val st = session.segmentStartSec
        val et = endPosSec.coerceAtLeast(st)
        if (et <= st + 0.25 && !isFinal) return
        trackerScope.launch {
            fireWatchtimePing(
                session = session,
                stSec = st,
                etSec = et,
                cmtSec = et,
                stateLabel = stateLabel,
                isFinal = isFinal
            )
        }
    }

    private fun firePlaybackStartPings(session: ActiveSession, posSec: Double) {
        val urls = session.trackingUrls ?: return
        val rtSec = ((SystemClock.elapsedRealtime() - session.startedElapsedMs).coerceAtLeast(0L)) / 1000.0
        val cmtStr = formatSec(posSec)
        val lenStr = formatSec(session.durationSec)
        val rtStr = formatSec(rtSec)

        urls.videostatsPlaybackUrl?.let { base ->
            val params = linkedMapOf(
                "ns" to "yt",
                "ver" to "2",
                "cpn" to session.cpn,
                "cmt" to cmtStr,
                "rt" to rtStr,
                "lact" to "0",
                "state" to "playing",
                "muted" to if (session.isMuted) "1" else "0",
                "volume" to session.volumePercent.toString(),
                "c" to "MWEB",
                "cver" to MWEB_CLIENT_VERSION,
                "cbr" to "Chrome Mobile",
                "cos" to "Android",
                "feature" to if (session.isShort) "shorts" else "watch"
            )
            if (session.durationSec > 0.0) {
                params["len"] = lenStr
            }
            executeSilentPing(base, session.videoId, session.isShort, params)
        }

        urls.ptrackingUrl?.let { base ->
            val params = linkedMapOf(
                "ver" to "2",
                "cpn" to session.cpn,
                "cmt" to cmtStr,
                "pltype" to "content",
                "c" to "MWEB",
                "cver" to MWEB_CLIENT_VERSION
            )
            executeSilentPing(base, session.videoId, session.isShort, params)
        }
    }

    private fun fireAtrPing(session: ActiveSession, posSec: Double) {
        val base = session.trackingUrls?.atrUrl ?: return
        val rtSec = ((SystemClock.elapsedRealtime() - session.startedElapsedMs).coerceAtLeast(0L)) / 1000.0
        val params = linkedMapOf(
            "ns" to "yt",
            "ver" to "2",
            "cpn" to session.cpn,
            "cmt" to formatSec(posSec),
            "rt" to formatSec(rtSec),
            "lact" to session.accumulatedActivePlayMs.coerceAtLeast(1000L).toString(),
            "muted" to if (session.isMuted) "1" else "0",
            "volume" to session.volumePercent.toString(),
            "c" to "MWEB",
            "cver" to MWEB_CLIENT_VERSION,
            "cbr" to "Chrome Mobile",
            "cos" to "Android"
        )
        if (session.durationSec > 0.0) {
            params["len"] = formatSec(session.durationSec)
        }
        executeSilentPing(base, session.videoId, session.isShort, params)
    }

    private fun fireWatchtimePing(
        session: ActiveSession,
        stSec: Double,
        etSec: Double,
        cmtSec: Double,
        stateLabel: String,
        isFinal: Boolean
    ) {
        val base = session.trackingUrls?.videostatsWatchtimeUrl ?: return
        val rtSec = ((SystemClock.elapsedRealtime() - session.startedElapsedMs).coerceAtLeast(0L)) / 1000.0
        val safeEt = etSec.coerceAtLeast(stSec)
        val params = linkedMapOf(
            "ns" to "yt",
            "ver" to "2",
            "cpn" to session.cpn,
            "cmt" to formatSec(cmtSec),
            "st" to formatSec(stSec),
            "et" to formatSec(safeEt),
            "rt" to formatSec(rtSec),
            "rtn" to formatSec(rtSec + 30.0),
            "state" to stateLabel,
            "lact" to "1000",
            "muted" to if (session.isMuted) "1" else "0",
            "volume" to session.volumePercent.toString(),
            "c" to "MWEB",
            "cver" to MWEB_CLIENT_VERSION,
            "cbr" to "Chrome Mobile",
            "cos" to "Android",
            "feature" to if (session.isShort) "shorts" else "watch"
        )
        if (session.durationSec > 0.0) {
            params["len"] = formatSec(session.durationSec)
        }
        if (isFinal) {
            params["final"] = "1"
        }
        executeSilentPing(base, session.videoId, session.isShort, params)
    }

    private fun executeSilentPing(
        baseUrl: String,
        videoId: String,
        isShort: Boolean,
        params: Map<String, String>
    ) {
        try {
            val parsedUrl = baseUrl.toHttpUrlOrNull() ?: return
            val builder = parsedUrl.newBuilder()
            for ((k, v) in params) {
                builder.setQueryParameter(k, v)
            }
            val finalUrl = builder.build()

            val referer = if (isShort) {
                "$YOUTUBE_ORIGIN/shorts/$videoId"
            } else {
                "$YOUTUBE_ORIGIN/watch?v=$videoId"
            }

            val cookieHeader = YouTubeAuthSessionManager.syncFromSystemCookieManager()
            val sapisidHash = if (cookieHeader.isNotBlank()) {
                YouTubeAuthSessionManager.buildSapisidHashHeader(YOUTUBE_ORIGIN)
            } else {
                null
            }

            val reqBuilder = Request.Builder()
                .url(finalUrl)
                .get()
                .header("User-Agent", YouTubeAuthSessionManager.CLEAN_CHROME_MOBILE_USER_AGENT)
                .header("Origin", YOUTUBE_ORIGIN)
                .header("Referer", referer)
                .header("Accept", "*/*")

            if (cookieHeader.isNotBlank()) {
                reqBuilder.header("Cookie", cookieHeader)
                reqBuilder.header("X-Origin", YOUTUBE_ORIGIN)
                reqBuilder.header("X-Goog-AuthUser", "0")
                if (!sapisidHash.isNullOrBlank()) {
                    reqBuilder.header("Authorization", sapisidHash)
                }
            }

            pingHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                resp.body?.close()
            }
        } catch (_: Throwable) {
            // Silently ignore all ping errors — telemetry must never stop or delay playback.
        }
    }

    private fun formatSec(seconds: Double): String {
        val safe = if (seconds.isFinite() && seconds >= 0.0) seconds else 0.0
        return String.format(Locale.US, "%.3f", safe)
    }
}
