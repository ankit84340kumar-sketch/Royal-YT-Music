package com.royalyt.music.data.remote

import com.royalyt.music.data.local.AudioQuality
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.local.YouTubeAuthSessionManager
import com.royalyt.music.data.repository.CachedChannelMeta
import com.royalyt.music.data.repository.ChannelMetadataCache
import com.royalyt.music.data.repository.ChannelProfileTab
import com.royalyt.music.data.repository.ChannelSearchResult
import com.royalyt.music.util.network.ContentSafetyFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ChannelBrowseResult(
    val channelId: String,
    val channelName: String = "",
    val handle: String = "",
    val avatarUrl: String = "",
    val bannerUrl: String = "",
    val subscriberCountText: String = "",
    val videoCountText: String = "",
    val description: String = "",
    val joinDateText: String = "",
    val hashtags: List<String> = emptyList(),
    val isVerified: Boolean = false,
    val tracks: List<TrackEntity> = emptyList()
)

/**
 * SN3, SN4, SN5, SN6, SN7, SN8, SN9, SN16 & SN23:
 * Strictly loads authentic YouTube channel data using InnerTube `/youtubei/v1/browse`
 * by real `channelId` (`UC...` / `browseId`).
 *
 * ZERO keyword-search fallbacks:
 * - If a channel has 0 uploads -> returns an empty list honestly.
 * - If a channel has 1–2 uploads -> returns ONLY those 1–2 uploads.
 * - If a browse/network error occurs -> returns `Result.failure(...)` so UI displays Retry.
 * - Works identically whether logged in or logged out.
 */
object YouTubeChannelBrowseClient {

    private const val WEB_CLIENT_VERSION = "2.20241202.01.00"
    private const val PARAMS_VIDEOS = "EgZ2aWRlb3PyBgQKAjoA"
    private const val PARAMS_SHORTS = "EgZzaG9ydHPyBgUKA5oBAA%3D%3D"
    private const val PARAMS_LIVE = "EgdzdHJlYW1z8gYECgJ6AA%3D%3D"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(true)
            .build()
    }

    private val hashtagRegex = Regex("""#([A-Za-z0-9_\u0900-\u097F]+)""")

    fun isCanonicalChannelId(raw: String): Boolean {
        val clean = raw.trim()
        return clean.startsWith("UC") && clean.length >= 20 && clean.all { it.isLetterOrDigit() || it == '_' || it == '-' }
    }

    /**
     * Resolves a canonical `UC...` browseId from either a `UC...` ID, `@handle`, or channel URL.
     * NEVER performs a display-name keyword search.
     */
    suspend fun resolveCanonicalBrowseId(
        channelIdOrHandle: String,
        handleHint: String = ""
    ): String? = withContext(Dispatchers.IO) {
        val primary = channelIdOrHandle.trim()
        if (isCanonicalChannelId(primary)) return@withContext primary
        val cleanHandle = handleHint.trim().ifBlank { primary }
            .removePrefix("https://www.youtube.com/")
            .removePrefix("https://youtube.com/")
            .removePrefix("/")
            .trim()
        if (isCanonicalChannelId(cleanHandle)) return@withContext cleanHandle
        if (cleanHandle.isBlank()) return@withContext null

        val urlPath = when {
            cleanHandle.startsWith("@") -> "https://www.youtube.com/$cleanHandle"
            cleanHandle.startsWith("channel/", ignoreCase = true) -> "https://www.youtube.com/$cleanHandle"
            cleanHandle.startsWith("c/", ignoreCase = true) -> "https://www.youtube.com/$cleanHandle"
            cleanHandle.startsWith("user/", ignoreCase = true) -> "https://www.youtube.com/$cleanHandle"
            !cleanHandle.contains(' ') -> "https://www.youtube.com/@$cleanHandle"
            else -> return@withContext null
        }

        runCatching {
            val body = JSONObject().apply {
                put("url", urlPath)
                put("context", buildWebContext())
            }
            val raw = executeInnerTubePost("https://www.youtube.com/youtubei/v1/navigation/resolve_url?prettyPrint=false", body)
            Regex(""""browseId":"(UC[A-Za-z0-9_-]{18,})"""").find(raw)?.groupValues?.getOrNull(1)
        }.getOrNull()
    }

    /**
     * SN19: Resolves real `channelId` (`UC...`), channel name, and avatar URL from a videoId
     * using InnerTube `/youtubei/v1/next` (primary, includes avatar) with `/youtubei/v1/player` fallback.
     * Caches result in [ChannelMetadataCache].
     */
    suspend fun resolveChannelMetaFromVideoId(videoId: String): CachedChannelMeta? = withContext(Dispatchers.IO) {
        val cleanVid = ChannelMetadataCache.normalizeVideoId(videoId)
        if (cleanVid.length != 11) return@withContext null

        // Check /youtubei/v1/next first because it includes videoOwnerRenderer avatar + browseId
        val fromNext = runCatching {
            val payload = JSONObject().apply {
                put("videoId", cleanVid)
                put("context", buildWebContext())
            }
            val raw = executeInnerTubePost("https://www.youtube.com/youtubei/v1/next?prettyPrint=false", payload)
            val ownerIdx = raw.indexOf("\"videoOwnerRenderer\"")
            val ownerWindow = if (ownerIdx >= 0) raw.substring(ownerIdx, minOf(raw.length, ownerIdx + 2400)) else raw
            val chId = Regex(""""browseId":"(UC[A-Za-z0-9_-]{18,})"""").find(ownerWindow)?.groupValues?.getOrNull(1).orEmpty()
            val avatar = Regex(""""thumbnail":\{"thumbnails":\[\{"url":"((?:https?:)?//[^"]+)"""")
                .find(ownerWindow)?.groupValues?.getOrNull(1)
                ?.let { if (it.startsWith("//")) "https:$it" else it }
                .orEmpty()
            val name = Regex(""""title":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""")
                .find(ownerWindow)?.groupValues?.getOrNull(1)
                ?.let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }
                .orEmpty()
            if (isCanonicalChannelId(chId)) CachedChannelMeta(chId, avatar, name) else null
        }.getOrNull()

        if (fromNext != null) {
            ChannelMetadataCache.put(
                videoId = cleanVid,
                channelName = fromNext.channelName,
                channelId = fromNext.channelId,
                avatarUrl = fromNext.avatarUrl
            )
            return@withContext fromNext
        }

        // Fallback: /youtubei/v1/player videoDetails.channelId
        val fromPlayer = runCatching {
            val payload = JSONObject().apply {
                put("videoId", cleanVid)
                put("context", buildWebContext())
            }
            val raw = executeInnerTubePost("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", payload)
            val vdIdx = raw.indexOf("\"videoDetails\"")
            val vdWindow = if (vdIdx >= 0) raw.substring(vdIdx, minOf(raw.length, vdIdx + 2400)) else raw
            val chId = Regex(""""channelId":"(UC[A-Za-z0-9_-]{18,})"""").find(vdWindow)?.groupValues?.getOrNull(1).orEmpty()
            val name = Regex(""""author":"((?:\\.|[^"\\])*)"""").find(vdWindow)?.groupValues?.getOrNull(1)
                ?.let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }
                .orEmpty()
            if (isCanonicalChannelId(chId)) CachedChannelMeta(chId, "", name) else null
        }.getOrNull()

        if (fromPlayer != null) {
            ChannelMetadataCache.put(
                videoId = cleanVid,
                channelName = fromPlayer.channelName,
                channelId = fromPlayer.channelId,
                avatarUrl = fromPlayer.avatarUrl
            )
        }
        fromPlayer
    }

    /**
     * Fetches real channel profile metadata + tab uploads strictly by `browseId`.
     */
    suspend fun fetchChannelTab(
        channelId: String,
        handleHint: String,
        tab: ChannelProfileTab,
        quality: AudioQuality = AudioQuality.HIGH_QUALITY
    ): Result<ChannelBrowseResult> = withContext(Dispatchers.IO) {
        val canonicalId = resolveCanonicalBrowseId(channelId, handleHint)
            ?: return@withContext Result.failure(
                IllegalArgumentException("Channel ID unavailable. Open this channel from Search or a video.")
            )

        val tabParams = when (tab) {
            ChannelProfileTab.VIDEOS -> PARAMS_VIDEOS
            ChannelProfileTab.SHORTS -> PARAMS_SHORTS
            ChannelProfileTab.LIVE -> PARAMS_LIVE
            else -> null
        }

        try {
            val payload = JSONObject().apply {
                put("browseId", canonicalId)
                if (!tabParams.isNullOrBlank()) {
                    put("params", tabParams)
                }
                put("context", buildWebContext())
            }
            val raw = executeInnerTubePost(
                "https://www.youtube.com/youtubei/v1/browse?prettyPrint=false",
                payload
            )
            if (raw.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Empty channel response from YouTube."))
            }
            Result.success(parseBrowseResponse(raw, canonicalId, tab, quality))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseBrowseResponse(
        rawJson: String,
        canonicalId: String,
        tab: ChannelProfileTab,
        quality: AudioQuality
    ): ChannelBrowseResult {
        val name = extractFirst(
            rawJson,
            """"channelMetadataRenderer":\{.*?"title":"((?:\\.|[^"\\])*)"""",
            """"c4TabbedHeaderRenderer":\{.*?"title":"((?:\\.|[^"\\])*)"""",
            """"pageHeaderViewModel":\{.*?"title":\{"dynamicTextViewModel":\{"text":\{"content":"((?:\\.|[^"\\])*)""""
        ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }

        val vanityUrl = extractFirst(
            rawJson,
            """"vanityChannelUrl":"([^"]+)"""",
            """"canonicalBaseUrl":"(/[@A-Za-z0-9._-]+)""""
        )
        val handle = when {
            vanityUrl.contains("/@") -> "@${vanityUrl.substringAfter("/@").substringBefore("/")}"
            vanityUrl.startsWith("/@") -> vanityUrl.removePrefix("/")
            else -> ""
        }

        val description = extractFirst(
            rawJson,
            """"channelMetadataRenderer":\{.*?"description":"((?:\\.|[^"\\])*)""""
        ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }

        val subsText = extractFirst(
            rawJson,
            """"subscriberCountText":\{"simpleText":"([^"]+)"""",
            """"subscriberCountText":\{"runs":\[\{"text":"([^"]+)"""",
            """"content":"([0-9.,]+[KMB]?\s+subscribers?)""""
        ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }

        val videoCountText = extractFirst(
            rawJson,
            """"videosCountText":\{"runs":\[\{"text":"([^"]+)"""",
            """"content":"([0-9.,]+[KMB]?\s+videos?)""""
        ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }

        val joinDateText = extractFirst(
            rawJson,
            """"joinedDateText":\{"runs":\[.*?"text":"([^"]+)""""
        ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }

        val avatarUrl = Regex(""""avatar":\{"thumbnails":\[.*?"url":"((?:https?:)?//[^"]+)"""")
            .find(rawJson)?.groupValues?.getOrNull(1)
            ?.let { if (it.startsWith("//")) "https:$it" else it }
            .orEmpty()

        val bannerUrl = Regex(""""banner":\{"thumbnails":\[.*?"url":"((?:https?:)?//[^"]+)"""")
            .find(rawJson)?.groupValues?.getOrNull(1)
            ?.let { if (it.startsWith("//")) "https:$it" else it }
            .orEmpty()

        val isVerified = rawJson.contains("BADGE_STYLE_TYPE_VERIFIED") ||
            rawJson.contains("BADGE_STYLE_TYPE_VERIFIED_ARTIST")

        val hashtags = hashtagRegex.findAll(description)
            .map { "#${it.groupValues[1]}" }
            .distinct()
            .take(12)
            .toList()

        val items = when (tab) {
            ChannelProfileTab.SHORTS -> parseShortsItems(rawJson, canonicalId, name, quality)
            ChannelProfileTab.LIVE -> parseVideoItems(rawJson, canonicalId, name, quality, onlyLive = true)
            ChannelProfileTab.VIDEOS -> parseVideoItems(rawJson, canonicalId, name, quality, onlyLive = false)
            ChannelProfileTab.HOME -> {
                val vids = parseVideoItems(rawJson, canonicalId, name, quality, onlyLive = false)
                val shorts = parseShortsItems(rawJson, canonicalId, name, quality)
                (vids + shorts).distinctBy { it.youtubeVideoId }
            }
            else -> parseVideoItems(rawJson, canonicalId, name, quality, onlyLive = false)
        }

        val safeItems = ContentSafetyFilter.filterTracks(items).distinctBy { it.youtubeVideoId }

        ChannelMetadataCache.put(
            channelName = name,
            channelId = canonicalId,
            avatarUrl = avatarUrl
        )
        safeItems.forEach { t ->
            ChannelMetadataCache.put(
                videoId = t.youtubeVideoId,
                channelName = t.artist,
                channelId = canonicalId,
                avatarUrl = avatarUrl
            )
        }

        return ChannelBrowseResult(
            channelId = canonicalId,
            channelName = name,
            handle = handle,
            avatarUrl = avatarUrl,
            bannerUrl = bannerUrl,
            subscriberCountText = subsText,
            videoCountText = videoCountText,
            description = description,
            joinDateText = joinDateText,
            hashtags = hashtags,
            isVerified = isVerified,
            tracks = safeItems
        )
    }

    private fun parseVideoItems(
        rawJson: String,
        canonicalId: String,
        channelName: String,
        quality: AudioQuality,
        onlyLive: Boolean
    ): List<TrackEntity> {
        val results = mutableListOf<TrackEntity>()
        val seenIds = HashSet<String>()
        val regex = Regex(""""(?:videoRenderer|gridVideoRenderer)":\{"videoId":"([A-Za-z0-9_-]{11})"""")

        for (match in regex.findAll(rawJson)) {
            val videoId = match.groupValues[1]
            if (!seenIds.add(videoId)) continue
            val start = match.range.first
            val window = rawJson.substring(start, minOf(rawJson.length, start + 3800))

            // SN4 & SN6: Strict channelId owner match filter if owner browseId is present
            val ownerBrowseId = Regex(""""browseId":"(UC[A-Za-z0-9_-]{18,})"""").find(window)?.groupValues?.getOrNull(1)
            if (!ownerBrowseId.isNullOrBlank() && ownerBrowseId != canonicalId) {
                continue
            }

            val title = extractFirst(
                window,
                """"title":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""",
                """"title":\{"simpleText":"((?:\\.|[^"\\])*)""""
            ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }
            if (title.isBlank()) continue

            val isLive = window.contains("BADGE_STYLE_TYPE_LIVE_NOW") ||
                window.contains(""""isLive":true""") ||
                window.contains(""""style":"LIVE"""")
            if (onlyLive && !isLive) continue

            val extractedSec = YouTubeTextAndUrlHelpers.extractDurationSecondsFromWindow(window)
            val durationSec = if (isLive) {
                0
            } else if (extractedSec > 0) {
                extractedSec
            } else {
                if (window.contains("UPCOMING")) continue else -1
            }

            val views = extractFirst(
                window,
                """"shortViewCountText":\{[^}]*"simpleText":"([^"]+)"""",
                """"viewCountText":\{"simpleText":"([^"]+)""""
            ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }

            val published = extractFirst(
                window,
                """"publishedTimeText":\{"simpleText":"([^"]+)""""
            ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }

            val resolvedOwner = extractFirst(
                window,
                """"ownerText":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""",
                """"shortBylineText":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)""""
            ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }
                .ifBlank { channelName.ifBlank { "YouTube Channel" } }

            results.add(
                TrackEntity(
                    id = if (isLive) "yt_live_$videoId" else "yt_$videoId",
                    youtubeVideoId = videoId,
                    title = title,
                    artist = resolvedOwner,
                    album = if (isLive) "YouTube LIVE" else channelName.ifBlank { "Channel Upload" },
                    durationSec = durationSec,
                    thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    remoteAudioUrl = "yt_stream://$videoId",
                    category = if (isLive) "LIVE" else "Channel",
                    bitrateKbps = quality.bitrateKbps,
                    viewCountText = views,
                    publishedAgeText = published
                )
            )
        }
        return results
    }

    private fun parseShortsItems(
        rawJson: String,
        canonicalId: String,
        channelName: String,
        quality: AudioQuality
    ): List<TrackEntity> {
        val results = mutableListOf<TrackEntity>()
        val seenIds = HashSet<String>()

        // Classic reelItemRenderer + newer shortsLockupViewModel formats
        val reelRegex = Regex(""""reelItemRenderer":\{"videoId":"([A-Za-z0-9_-]{11})"""")
        for (match in reelRegex.findAll(rawJson)) {
            val videoId = match.groupValues[1]
            if (!seenIds.add(videoId)) continue
            val start = match.range.first
            val window = rawJson.substring(start, minOf(rawJson.length, start + 2200))

            val ownerBrowseId = Regex(""""browseId":"(UC[A-Za-z0-9_-]{18,})"""").find(window)?.groupValues?.getOrNull(1)
            if (!ownerBrowseId.isNullOrBlank() && ownerBrowseId != canonicalId) continue

            val title = extractFirst(
                window,
                """"headline":\{"simpleText":"((?:\\.|[^"\\])*)"""",
                """"accessibility":\{"accessibilityData":\{"label":"((?:\\.|[^"\\])*)""""
            ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }.ifBlank { "Short" }

            val views = extractFirst(
                window,
                """"viewCountText":\{"simpleText":"([^"]+)""""
            ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }

            results.add(
                TrackEntity(
                    id = "yt_$videoId",
                    youtubeVideoId = videoId,
                    title = title,
                    artist = channelName.ifBlank { "YouTube Channel" },
                    album = "Shorts",
                    durationSec = 45,
                    thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    remoteAudioUrl = "yt_stream://$videoId",
                    category = "Shorts",
                    bitrateKbps = quality.bitrateKbps,
                    viewCountText = views,
                    publishedAgeText = ""
                )
            )
        }

        val lockupRegex = Regex(""""shortsLockupViewModel":\{.*?"videoId":"([A-Za-z0-9_-]{11})"""")
        for (match in lockupRegex.findAll(rawJson)) {
            val videoId = match.groupValues[1]
            if (!seenIds.add(videoId)) continue
            val start = match.range.first
            val window = rawJson.substring(start, minOf(rawJson.length, start + 2200))

            val title = extractFirst(
                window,
                """"primaryText":\{"content":"((?:\\.|[^"\\])*)"""",
                """"accessibilityText":"((?:\\.|[^"\\])*)""""
            ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }.ifBlank { "Short" }

            val views = extractFirst(
                window,
                """"secondaryText":\{"content":"([^"]+)""""
            ).let { YouTubeTextAndUrlHelpers.unescapeJsonText(it).trim() }

            results.add(
                TrackEntity(
                    id = "yt_$videoId",
                    youtubeVideoId = videoId,
                    title = title,
                    artist = channelName.ifBlank { "YouTube Channel" },
                    album = "Shorts",
                    durationSec = 45,
                    thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    remoteAudioUrl = "yt_stream://$videoId",
                    category = "Shorts",
                    bitrateKbps = quality.bitrateKbps,
                    viewCountText = views,
                    publishedAgeText = ""
                )
            )
        }

        return results
    }

    /**
     * SN7, SN16 & SN23: Ranks matching channels with exact `@handle` / name matches first,
     * then by subscriber count descending, deduplicated strictly by `channelId`.
     */
    fun rankChannelsForQuery(channels: List<ChannelSearchResult>, query: String): List<ChannelSearchResult> {
        val normQuery = query.trim().lowercase(Locale.US)
        val normHandleQuery = normQuery.removePrefix("@")
        return channels
            .filter { it.channelId.isNotBlank() && it.channelName.isNotBlank() }
            .distinctBy { it.channelId.lowercase(Locale.US) }
            .sortedWith(
                compareByDescending<ChannelSearchResult> { ch ->
                    val h = ch.handle.trim().lowercase(Locale.US).removePrefix("@")
                    val n = ch.channelName.trim().lowercase(Locale.US)
                    when {
                        normHandleQuery.isNotBlank() && h == normHandleQuery -> 3
                        normQuery.isNotBlank() && n == normQuery -> 2
                        normQuery.isNotBlank() && (n.startsWith(normQuery) || h.startsWith(normHandleQuery)) -> 1
                        else -> 0
                    }
                }.thenByDescending { parseSubscriberCount(it.subscriberCountText) }
            )
    }

    fun parseSubscriberCount(text: String): Long {
        val cleaned = text.uppercase(Locale.US).replace(",", "")
        val match = Regex("""([0-9]+(?:\.[0-9]+)?)\s*([KMB]?)""").find(cleaned) ?: return 0L
        val num = match.groupValues[1].toDoubleOrNull() ?: return 0L
        val mult = when (match.groupValues[2]) {
            "B" -> 1_000_000_000.0
            "M" -> 1_000_000.0
            "K" -> 1_000.0
            else -> 1.0
        }
        return (num * mult).toLong()
    }

    private fun buildWebContext(): JSONObject = JSONObject().apply {
        put(
            "client",
            JSONObject().apply {
                put("clientName", "WEB")
                put("clientVersion", WEB_CLIENT_VERSION)
                put("hl", "en")
                put("gl", "IN")
            }
        )
    }

    private fun executeInnerTubePost(url: String, payload: JSONObject): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", YouTubeClientConfig.WEB_DESKTOP_USER_AGENT)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))

        val cookies = YouTubeAuthSessionManager.savedCookieHeader
        if (cookies.isNotBlank()) {
            builder.header("Cookie", cookies)
            YouTubeAuthSessionManager.buildSapisidHashHeader("https://www.youtube.com")?.let { auth ->
                builder.header("Authorization", auth)
                builder.header("X-Origin", "https://www.youtube.com")
            }
        }
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("YouTube returned HTTP ${resp.code}")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private fun extractFirst(source: String, vararg patterns: String): String {
        for (p in patterns) {
            val m = Regex(p).find(source)?.groupValues?.getOrNull(1)
            if (!m.isNullOrBlank()) return m
        }
        return ""
    }
}
