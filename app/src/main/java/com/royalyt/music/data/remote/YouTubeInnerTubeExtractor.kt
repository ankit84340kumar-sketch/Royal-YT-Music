package com.royalyt.music.data.remote

import com.royalyt.music.data.local.*
import com.royalyt.music.data.remote.*
import com.royalyt.music.data.repository.*
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.NotificationChannelManager

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class YouTubeSearchPage(
    val tracks: List<TrackEntity>,
    val nextContinuationToken: String?,
    val channels: List<ChannelSearchResult> = emptyList()
)

data class YouTubeCommentPreview(
    val author: String,
    val avatarUrl: String = "",
    val text: String,
    val likesText: String = "",
    val publishedText: String = ""
)

data class RelatedWatchTrack(
    val track: TrackEntity,
    val viewCountText: String = "",
    val uploadDateText: String = ""
)

data class WatchVideoDetails(
    val videoId: String,
    val title: String = "",
    val viewCountText: String = "",
    val uploadDateText: String = "",
    val likeCountText: String = "",
    val channelName: String = "",
    val channelId: String = "",
    val channelAvatarUrl: String = "",
    val subscriberCountText: String = "",
    val descriptionText: String = "",
    val hashtags: List<String> = emptyList(),
    val relatedTracks: List<RelatedWatchTrack> = emptyList(),
    val commentCountText: String = "",
    val comments: List<YouTubeCommentPreview> = emptyList(),
    val chapters: List<VideoChapterMarker> = emptyList(),
    val relatedContinuationToken: String? = null
)

data class YouTubeCommentsPage(
    val comments: List<YouTubeCommentPreview>,
    val nextContinuationToken: String?,
    val totalCountText: String = ""
)

data class ImportedYouTubePlaylist(
    val playlistId: String,
    val playlistTitle: String,
    val tracks: List<TrackEntity>
)

data class PlaybackTrackingUrls(
    val videoId: String,
    val videostatsPlaybackUrl: String? = null,
    val videostatsWatchtimeUrl: String? = null,
    val ptrackingUrl: String? = null,
    val atrUrl: String? = null,
    val lengthSeconds: Double = 0.0,
    val isAuthenticated: Boolean = false
) {
    fun hasAnyUrl(): Boolean =
        !videostatsPlaybackUrl.isNullOrBlank() ||
            !videostatsWatchtimeUrl.isNullOrBlank() ||
            !ptrackingUrl.isNullOrBlank() ||
            !atrUrl.isNullOrBlank()
}

data class ExtractedAudioStream(
    val streamUrl: String,
    val userAgent: String = YouTubeAuthSessionManager.CLEAN_CHROME_MOBILE_USER_AGENT,
    val referer: String = "https://www.youtube.com/",
    val origin: String = "https://www.youtube.com",
    val mimeType: String = "audio/mp4",
    val contentLength: Long = -1L,
    val clientName: String = "InnerTube",
    val isLocalFile: Boolean = false,
    val cookieHeader: String = "",
    val authorizationHeader: String? = null,
    val playbackTracking: PlaybackTrackingUrls? = null,
    val companionAudioStreamUrl: String? = null,
    val companionAudioMimeType: String? = null
) {
    val url: String get() = streamUrl
    val contentLengthBytes: Long get() = contentLength
}

typealias ResolvedAudioStream = ExtractedAudioStream

/**
 * OkHttp-backed Downloader for TeamNewPipe NewPipeExtractor v0.27.1.
 * Preserves NewPipe's client-specific User-Agent headers and attaches logged-in YouTube cookies
 * plus SAPISIDHASH Authorization headers whenever the user is signed in.
 */
class NewPipeOkHttpDownloader(
    private val client: OkHttpClient
) : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: NpRequest): NpResponse {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val requestBody = if (dataToSend != null) {
            dataToSend.toRequestBody(null)
        } else if (httpMethod == "POST" || httpMethod == "PUT") {
            ByteArray(0).toRequestBody(null)
        } else {
            null
        }

        val activeUa = headers["User-Agent"]?.firstOrNull().orEmpty()
        val isNativeMobileClient = activeUa.contains("com.google.android.youtube", ignoreCase = true) ||
            activeUa.contains("com.google.android.apps.youtube", ignoreCase = true) ||
            activeUa.contains("com.google.ios.youtube", ignoreCase = true)

        val builder = Request.Builder()
            .method(httpMethod, requestBody)
            .url(url)
            .header("User-Agent", YouTubeAuthSessionManager.CLEAN_CHROME_MOBILE_USER_AGENT)

        if (!isNativeMobileClient) {
            builder.header("Referer", "https://www.youtube.com/")
            builder.header("Origin", "https://www.youtube.com")
        }

        for ((headerName, headerValueList) in headers) {
            if (headerValueList.size > 1) {
                builder.removeHeader(headerName)
                for (headerValue in headerValueList) {
                    builder.addHeader(headerName, headerValue)
                }
            } else if (headerValueList.size == 1) {
                builder.header(headerName, headerValueList[0])
            }
        }

        // Attach WebView YouTube session cookies (plus SAPISIDHASH Authorization when signed in)
        if (!isNativeMobileClient &&
            url.contains("youtube.com", ignoreCase = true) &&
            !url.contains("googlevideo.com", ignoreCase = true)
        ) {
            val cookies = YouTubeAuthSessionManager.syncFromSystemCookieManager()
            if (cookies.isNotBlank()) {
                builder.header("Cookie", cookies)
                builder.header("Origin", "https://www.youtube.com")
                if (YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(cookies)) {
                    YouTubeAuthSessionManager.buildSapisidHashHeader("https://www.youtube.com")?.let { auth ->
                        builder.header("Authorization", auth)
                        builder.header("X-Origin", "https://www.youtube.com")
                        builder.header("X-Goog-AuthUser", "0")
                    }
                }
            }
        }

        client.newCall(builder.build()).execute().use { response ->
            if (response.code == 429) {
                throw ReCaptchaException("reCaptcha Challenge requested", url)
            }
            val bodyString = response.body?.string() ?: ""
            val latestUrl = response.request.url.toString()
            return NpResponse(
                response.code,
                response.message,
                response.headers.toMultimap(),
                bodyString,
                latestUrl
            )
        }
    }
}

/**
 * 100% Native YouTube Stream & Metadata Extractor powered by:
 * 1) TeamNewPipe `NewPipeExtractor` (`StreamInfo.getInfo(...)` with OkHttp + logged-in cookies/SAPISIDHASH)
 * 2) Direct InnerTube `/youtubei/v1/player` fallback across updated Android VR, iOS, TVHTML5, Android,
 *    Embedded & Web clients with 1-byte Range probing and structured per-step diagnostics.
 */
class YouTubeInnerTubeExtractor(
    private val appContext: Context? = null,
    private val httpClient: OkHttpClient = buildResilientHttpClient()
) {
    private data class RangeProbeResult(
        val httpCode: Int,
        val contentLength: Long,
        val isPlayable: Boolean,
        val detail: String = ""
    )

    companion object {
        const val DEFAULT_STREAM_USER_AGENT = YouTubeClientConfig.DEFAULT_STREAM_USER_AGENT
        const val ANDROID_STREAM_USER_AGENT = YouTubeClientConfig.ANDROID_STREAM_USER_AGENT
        const val ANDROID_VR_USER_AGENT = YouTubeClientConfig.ANDROID_VR_USER_AGENT
        const val IOS_STREAM_USER_AGENT = YouTubeClientConfig.IOS_STREAM_USER_AGENT
        const val TV_EMBEDDED_USER_AGENT = YouTubeClientConfig.TV_EMBEDDED_USER_AGENT
        const val WEB_EMBEDDED_USER_AGENT = YouTubeClientConfig.WEB_EMBEDDED_USER_AGENT
        const val WEB_DESKTOP_USER_AGENT = YouTubeClientConfig.WEB_DESKTOP_USER_AGENT

        private val INNERTUBE_PLAYER_CLIENTS get() = YouTubeClientConfig.INNERTUBE_PLAYER_CLIENTS

        private const val STREAM_CACHE_TTL_MS = 4 * 60 * 1000L // 4-minute fresh stream URL cache TTL
        private const val STREAM_CACHE_MAX_ENTRIES = 250
        private const val NP_CONTINUATION_PREFIX = "np_page::"
        private val newPipeInitialized = AtomicBoolean(false)

        @Volatile
        private var newPipeInitError: String? = null

        fun ensureNewPipeInitialized(client: OkHttpClient): String? {
            if (!newPipeInitialized.get()) {
                synchronized(newPipeInitialized) {
                    if (!newPipeInitialized.get()) {
                        try {
                            NewPipe.init(
                                NewPipeOkHttpDownloader(client),
                                Localization("en", "IN"),
                                ContentCountry("IN")
                            )
                            newPipeInitError = null
                            newPipeInitialized.set(true)
                        } catch (e: Throwable) {
                            newPipeInitError = "${e.javaClass.simpleName}: ${e.message?.take(80).orEmpty()}"
                            AppDiagnosticLogger.logError("NewPipeInit", "Failed initializing ${YouTubeClientConfig.NEWPIPE_VERSION_LABEL}", e)
                        }
                    }
                }
            }
            return newPipeInitError
        }

        fun isMobileClientStreamUrl(streamUrl: String): Boolean =
            YouTubeClientConfig.isMobileClientStreamUrl(streamUrl)

        fun resolveMatchedUserAgentForStreamUrl(streamUrl: String, fallbackUserAgent: String): String =
            YouTubeClientConfig.resolveMatchedUserAgentForStreamUrl(streamUrl, fallbackUserAgent)

        /**
         * Extracts the Unix epoch `expire=` timestamp in seconds from a googlevideo stream URL, or null.
         */
        fun extractExpireEpochSeconds(streamUrl: String): Long? {
            if (!streamUrl.contains("expire=")) return null
            return streamUrl.substringAfter("expire=")
                .substringBefore("&")
                .toLongOrNull()
                ?.takeIf { it > 1_600_000_000L }
        }

        fun extractClenFromStreamUrl(streamUrl: String): Long {
            if (streamUrl.contains("clen=")) {
                val clen = streamUrl.substringAfter("clen=").substringBefore("&").toLongOrNull()
                if (clen != null && clen > 0L) return clen
            }
            return -1L
        }

        fun extractMimeFromUrl(url: String): String {
            return try {
                val decoded = URLDecoder.decode(url, "UTF-8")
                when {
                    decoded.contains("audio/mp4") || url.contains("itag=140") || url.contains("itag=139") -> "audio/mp4"
                    decoded.contains("audio/webm") || url.contains("itag=251") || url.contains("itag=250") || url.contains("itag=249") -> "audio/webm"
                    decoded.contains("video/mp4") || url.contains("itag=18") || url.contains("itag=22") -> "video/mp4"
                    else -> "audio/mp4"
                }
            } catch (_: Exception) {
                "audio/mp4"
            }
        }

        fun sanitizeAudioStreamUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            if (!trimmed.startsWith("http")) return ""
            return trimmed
                .replace(Regex("([?&])range=[^&]+"), "$1")
                .replace(Regex("([?&])rn=[^&]+"), "$1")
                .replace(Regex("([?&])rbuf=[^&]+"), "$1")
                .replace(Regex("([?&])ump=1(&|$)"), "$1")
                .replace(Regex("([?&])srfvp=1(&|$)"), "$1")
                .replace("?&", "?")
                .replace("&&", "&")
                .trimEnd('&', '?')
        }

        fun buildResilientHttpClient(): OkHttpClient {
            val retryInterceptor = Interceptor { chain ->
                val original = chain.request()
                val requestWithHeaders = if (original.header("User-Agent") == null) {
                    original.newBuilder()
                        .header("User-Agent", DEFAULT_STREAM_USER_AGENT)
                        .header("Accept", "*/*")
                        .header("Connection", "keep-alive")
                        .build()
                } else {
                    original
                }

                var attempt = 0
                var lastException: IOException? = null
                while (attempt < 2) {
                    try {
                        val response = chain.proceed(requestWithHeaders)
                        if (response.code in listOf(429, 502, 503, 504) && attempt < 1) {
                            response.close()
                            attempt++
                            continue
                        }
                        return@Interceptor response
                    } catch (e: IOException) {
                        lastException = e
                        if (attempt >= 1) throw e
                        attempt++
                    }
                }
                throw lastException ?: IOException("Network retry exhausted")
            }

            return OkHttpClient.Builder()
                .connectionPool(ConnectionPool(12, 3, TimeUnit.MINUTES))
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .callTimeout(10, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .followRedirects(true)
                .followSslRedirects(true)
                .addInterceptor(retryInterceptor)
                .build()
        }
    }

    init {
        // Never initialize NewPipe or OkHttp DNS synchronously on the Main Thread during app startup.
        // Initialization runs lazily on Dispatchers.IO when the first network request executes.
    }

    @Volatile
    var lastExtractionDiagnostic: String = "Native InnerTube + NewPipe Extractor Ready"
        private set

    private data class CachedStreamEntry(
        val stream: ExtractedAudioStream,
        val extractedAtMs: Long
    )

    private data class CachedCandidateListEntry(
        val candidates: List<ExtractedAudioStream>,
        val extractedAtMs: Long
    )

    private val streamUrlLruCache = LruCache<String, CachedStreamEntry>(STREAM_CACHE_MAX_ENTRIES)
    private val downloadCandidateCache = LruCache<String, CachedCandidateListEntry>(STREAM_CACHE_MAX_ENTRIES)

    private val visitorDataByClient = ConcurrentHashMap<String, Pair<String, Long>>()

    @Volatile
    private var cachedDirectSts: Pair<Int, Long>? = null

    private fun getOrFetchVisitorData(spec: InnerTubeClientSpec): String? {
        val now = System.currentTimeMillis()
        val cached = visitorDataByClient[spec.clientName]
        if (cached != null && now - cached.second < 30 * 60 * 1000L) {
            return cached.first
        }
        return try {
            val payload = JSONObject().apply {
                put(
                    "context",
                    JSONObject().apply {
                        put("client", buildInnerTubeClientContextJson(spec, visitorData = null))
                    }
                )
            }
            val endpoint = if (spec.clientName == "WEB_REMIX") {
                "https://music.youtube.com/youtubei/v1/visitor_id?prettyPrint=false"
            } else {
                "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false"
            }
            val reqBuilder = Request.Builder()
                .url(endpoint)
                .header("User-Agent", spec.userAgent)
                .header("Content-Type", "application/json")
                .header("X-YouTube-Client-Name", spec.clientNameNumber)
                .header("X-YouTube-Client-Version", spec.clientVersion)
            if (spec.acceptsWebAuth) {
                val orig = if (spec.clientName == "WEB_REMIX") "https://music.youtube.com" else "https://www.youtube.com"
                reqBuilder.header("Origin", orig)
            }
            val fetched = httpClient.newCall(
                reqBuilder.post(payload.toString().toRequestBody("application/json".toMediaType())).build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) null else {
                    val body = resp.body?.string().orEmpty()
                    runCatching {
                        JSONObject(body)
                            .optJSONObject("responseContext")
                            ?.optString("visitorData", "")
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                    }.getOrNull()
                }
            }
            if (!fetched.isNullOrBlank()) {
                visitorDataByClient[spec.clientName] = fetched to now
            }
            fetched ?: cached?.first
        } catch (_: Exception) {
            cached?.first
        }
    }

    private fun getOrFetchSignatureTimestamp(videoId: String): Int? {
        getSignatureTimestampViaNewPipe(videoId)?.let { return it }
        val existing = cachedDirectSts
        val now = System.currentTimeMillis()
        if (existing != null && now - existing.second < 60 * 60 * 1000L) {
            return existing.first
        }
        return try {
            val embedReq = Request.Builder()
                .url("https://www.youtube.com/embed/$videoId")
                .header("User-Agent", WEB_DESKTOP_USER_AGENT)
                .build()
            val embedHtml = httpClient.newCall(embedReq).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
            }
            val embedSts = Regex(""""sts"\s*:\s*(\d{4,6})""").find(embedHtml)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (embedSts != null && embedSts > 0) {
                cachedDirectSts = embedSts to now
                return embedSts
            }
            val jsPath = Regex("""(/s/player/[a-zA-Z0-9_-]+/[^"'\s]+base\.js)""").find(embedHtml)?.groupValues?.getOrNull(1)
            if (!jsPath.isNullOrBlank()) {
                val jsReq = Request.Builder()
                    .url("https://www.youtube.com$jsPath")
                    .header("User-Agent", WEB_DESKTOP_USER_AGENT)
                    .build()
                val jsCode = httpClient.newCall(jsReq).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                }
                val jsSts = Regex("""signatureTimestamp\s*:\s*(\d{4,6})""").find(jsCode)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (jsSts != null && jsSts > 0) {
                    cachedDirectSts = jsSts to now
                    return jsSts
                }
            }
            existing?.first
        } catch (_: Exception) {
            existing?.first
        }
    }

    private fun getSignatureTimestampViaNewPipe(videoId: String): Int? {
        return try {
            val cls = Class.forName("org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager")
            val method = cls.getMethod("getSignatureTimestamp", String::class.java)
            when (val res = method.invoke(null, videoId)) {
                is Number -> res.toInt().takeIf { it > 0 }
                is String -> res.toIntOrNull()?.takeIf { it > 0 }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun deobfuscateThrottlingParamViaNewPipe(videoId: String, streamUrl: String): String {
        if (!streamUrl.startsWith("http")) return streamUrl
        if (!streamUrl.contains("?n=") && !streamUrl.contains("&n=")) return streamUrl
        return try {
            val cls = Class.forName("org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager")
            val throttleMethod = cls.getMethod(
                "getUrlWithThrottlingParameterDeobfuscated",
                String::class.java,
                String::class.java
            )
            val resolved = throttleMethod.invoke(null, videoId, streamUrl) as? String
            resolved?.takeIf { it.startsWith("http") } ?: streamUrl
        } catch (_: Throwable) {
            streamUrl
        }
    }

    private fun parseAndCachePlaybackTracking(
        root: JSONObject,
        videoId: String,
        isAuthenticated: Boolean
    ): PlaybackTrackingUrls? {
        val trackingObj = root.optJSONObject("playbackTracking") ?: return null
        val playbackUrl = trackingObj.optJSONObject("videostatsPlaybackUrl")?.optString("baseUrl", "")?.trim()
            ?.takeIf { it.startsWith("http") }
        val watchtimeUrl = trackingObj.optJSONObject("videostatsWatchtimeUrl")?.optString("baseUrl", "")?.trim()
            ?.takeIf { it.startsWith("http") }
        val ptrackingUrl = trackingObj.optJSONObject("ptrackingUrl")?.optString("baseUrl", "")?.trim()
            ?.takeIf { it.startsWith("http") }
        val atrUrl = trackingObj.optJSONObject("atrUrl")?.optString("baseUrl", "")?.trim()
            ?.takeIf { it.startsWith("http") }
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
            isAuthenticated = isAuthenticated
        )
        if (!parsed.hasAnyUrl()) return null
        YouTubePlaybackTracker.cacheTrackingUrls(parsed)
        return parsed
    }

    private fun getCachedStream(cacheKey: String): ExtractedAudioStream? {
        synchronized(streamUrlLruCache) {
            val cached = streamUrlLruCache.get(cacheKey) ?: return null
            if (System.currentTimeMillis() - cached.extractedAtMs < STREAM_CACHE_TTL_MS) {
                return cached.stream
            }
            streamUrlLruCache.remove(cacheKey)
            return null
        }
    }

    private fun putCachedStream(cacheKey: String, stream: ExtractedAudioStream) {
        synchronized(streamUrlLruCache) {
            streamUrlLruCache.put(cacheKey, CachedStreamEntry(stream, System.currentTimeMillis()))
        }
    }

    fun invalidateCachedStream(cacheKey: String) {
        synchronized(streamUrlLruCache) {
            streamUrlLruCache.remove(cacheKey)
        }
    }

    fun invalidateAllCachedStreamsForVideo(videoId: String) {
        synchronized(streamUrlLruCache) {
            streamUrlLruCache.snapshot().keys
                .filter { it.contains(videoId) }
                .forEach { streamUrlLruCache.remove(it) }
        }
        synchronized(downloadCandidateCache) {
            downloadCandidateCache.snapshot().keys
                .filter { it.contains(videoId) }
                .forEach { downloadCandidateCache.remove(it) }
        }
    }

    private fun getCachedCandidateList(cacheKey: String): List<ExtractedAudioStream>? {
        synchronized(downloadCandidateCache) {
            val cached = downloadCandidateCache.get(cacheKey) ?: return null
            if (System.currentTimeMillis() - cached.extractedAtMs < STREAM_CACHE_TTL_MS) {
                return cached.candidates
            }
            downloadCandidateCache.remove(cacheKey)
            return null
        }
    }

    private fun putCachedCandidateList(cacheKey: String, list: List<ExtractedAudioStream>) {
        if (list.isEmpty()) return
        synchronized(downloadCandidateCache) {
            downloadCandidateCache.put(cacheKey, CachedCandidateListEntry(list, System.currentTimeMillis()))
        }
    }

    /**
     * Fetches live search autocomplete suggestions from YouTube suggest API.
     */
    fun fetchSearchSuggestions(query: String): List<String> {
        if (query.isBlank()) return emptyList()
        try {
            ensureNewPipeInitialized(httpClient)
            val suggestionExtractor = ServiceList.YouTube.suggestionExtractor
            val npSuggestions = suggestionExtractor.suggestionList(query.trim())
            if (!npSuggestions.isNullOrEmpty()) {
                return npSuggestions.take(8)
            }
        } catch (_: Exception) {
        }

        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        try {
            val url = "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DEFAULT_STREAM_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string() ?: return emptyList()
                val root = JSONArray(body)
                if (root.length() > 1) {
                    val suggestionsArray = root.getJSONArray(1)
                    val list = mutableListOf<String>()
                    for (i in 0 until minOf(suggestionsArray.length(), 8)) {
                        val s = suggestionsArray.optString(i)
                        if (s.isNotBlank()) list.add(s)
                    }
                    return list
                }
            }
        } catch (_: Exception) {
        }
        return emptyList()
    }

    /**
     * Verified LIVE YouTube Audio Streams using 100% genuine YouTube videoIds.
     */
    fun getVerified24x7LiveAudioChannels(quality: AudioQuality): List<TrackEntity> = listOf(
        TrackEntity(
            id = "yt_live_jfKfPfyJRdk",
            youtubeVideoId = "jfKfPfyJRdk",
            title = "lofi hip hop radio • beats to relax/study to (LIVE)",
            artist = "Lofi Girl",
            album = "YouTube LIVE Audio",
            durationSec = 0,
            thumbnailUrl = "https://i.ytimg.com/vi/jfKfPfyJRdk/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://jfKfPfyJRdk",
            category = "LIVE",
            bitrateKbps = quality.bitrateKbps
        ),
        TrackEntity(
            id = "yt_live_4xDzrJKXOOY",
            youtubeVideoId = "4xDzrJKXOOY",
            title = "synthwave radio • beats to chill/game to (LIVE)",
            artist = "Lofi Girl Synthwave",
            album = "YouTube LIVE Audio",
            durationSec = 0,
            thumbnailUrl = "https://i.ytimg.com/vi/4xDzrJKXOOY/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://4xDzrJKXOOY",
            category = "LIVE",
            bitrateKbps = quality.bitrateKbps
        ),
        TrackEntity(
            id = "yt_live_5yx6BWlEVcY",
            youtubeVideoId = "5yx6BWlEVcY",
            title = "Chillhop Radio • jazzy & lofi hip hop beats (LIVE)",
            artist = "Chillhop Music",
            album = "YouTube LIVE Audio",
            durationSec = 0,
            thumbnailUrl = "https://i.ytimg.com/vi/5yx6BWlEVcY/hqdefault.jpg",
            remoteAudioUrl = "yt_stream://5yx6BWlEVcY",
            category = "LIVE",
            bitrateKbps = quality.bitrateKbps
        )
    )

    /**
     * Paginated YouTube search supporting YouTube InnerTube `continuation` tokens and
     * TeamNewPipe NewPipeExtractor pagination with zero item caps.
     */
    fun searchYouTubeTracksPage(
        query: String,
        quality: AudioQuality,
        categoryLabel: String = "YouTube Search",
        continuationToken: String? = null,
        searchFilter: SearchFilterType = SearchFilterType.ALL
    ): YouTubeSearchPage {
        if (query.isBlank() && continuationToken.isNullOrBlank()) {
            return YouTubeSearchPage(emptyList(), null)
        }

        val isLiveQuery = query.contains("live", ignoreCase = true) ||
            query.contains("24/7", ignoreCase = true) ||
            categoryLabel.equals("LIVE", ignoreCase = true) ||
            categoryLabel.equals("Live 24/7", ignoreCase = true)

        // 1. If a NewPipe page token was passed, fetch via NewPipeExtractor
        if (!continuationToken.isNullOrBlank() && continuationToken.startsWith(NP_CONTINUATION_PREFIX)) {
            val npPage = searchViaNewPipeExtractor(
                query = query,
                quality = quality,
                categoryLabel = categoryLabel,
                encodedPageToken = continuationToken.removePrefix(NP_CONTINUATION_PREFIX)
            )
            if (npPage.tracks.isNotEmpty() || npPage.channels.isNotEmpty()) return npPage
        }

        // 2. Fetch via YouTube InnerTube v1/search (supports initial query + continuation token)
        val innerTubePage = searchViaYouTubeInnerTubePage(
            query = if (isLiveQuery && continuationToken == null && !query.contains("live", ignoreCase = true)) {
                "$query live radio"
            } else {
                query
            },
            quality = quality,
            categoryLabel = if (isLiveQuery) "LIVE" else categoryLabel,
            continuationToken = continuationToken,
            forceLiveBadge = isLiveQuery,
            searchFilter = searchFilter
        )
        if (innerTubePage.tracks.isNotEmpty() || innerTubePage.channels.isNotEmpty()) {
            return innerTubePage
        }

        // 3. Fallback to TeamNewPipe NewPipeExtractor SearchExtractor
        if (continuationToken == null) {
            val npInitialPage = searchViaNewPipeExtractor(
                query = query,
                quality = quality,
                categoryLabel = if (isLiveQuery) "LIVE" else categoryLabel,
                encodedPageToken = null
            )
            if (npInitialPage.tracks.isNotEmpty() || npInitialPage.channels.isNotEmpty()) {
                return npInitialPage
            }
        }

        return YouTubeSearchPage(emptyList(), null)
    }

    /**
     * Convenience wrapper returning the tracks list for a search query.
     */
    fun searchYouTubeTracks(
        query: String,
        quality: AudioQuality,
        categoryLabel: String = "YouTube Search"
    ): List<TrackEntity> {
        return searchYouTubeTracksPage(
            query = query,
            quality = quality,
            categoryLabel = categoryLabel,
            continuationToken = null
        ).tracks
    }

    private fun searchViaNewPipeExtractor(
        query: String,
        quality: AudioQuality,
        categoryLabel: String,
        encodedPageToken: String?
    ): YouTubeSearchPage {
        try {
            ensureNewPipeInitialized(httpClient)
            val extractor = ServiceList.YouTube.getSearchExtractor(query)
            val infoItemsPage = if (encodedPageToken.isNullOrBlank()) {
                extractor.fetchPage()
                extractor.initialPage
            } else {
                val pageUrl = encodedPageToken.substringBefore("||")
                val pageId = encodedPageToken.substringAfter("||", "").ifBlank { null }
                extractor.getPage(Page(pageUrl, pageId))
            }

            val tracks = mutableListOf<TrackEntity>()
            val channels = mutableListOf<ChannelSearchResult>()
            for (item in infoItemsPage.items) {
                if (item is ChannelInfoItem) {
                    val chName = item.name?.trim().orEmpty()
                    if (chName.isBlank()) continue
                    val chUrl = item.url.orEmpty()
                    val chId = chUrl.substringAfterLast("/").trim().ifBlank { chName }
                    val thumbUrl = item.thumbnails.lastOrNull()?.url
                        ?.let { if (it.startsWith("//")) "https:$it" else it }
                        .orEmpty()
                    val subsCount = item.subscriberCount
                    val subsText = when {
                        subsCount >= 1_000_000L -> String.format(java.util.Locale.US, "%.2fM subscribers", subsCount / 1_000_000.0)
                        subsCount >= 1_000L -> String.format(java.util.Locale.US, "%.1fK subscribers", subsCount / 1_000.0)
                        subsCount > 0L -> "$subsCount subscribers"
                        else -> ""
                    }
                    channels.add(
                        ChannelSearchResult(
                            channelId = chId,
                            channelName = chName,
                            handle = if (chUrl.contains("/@")) "@${chUrl.substringAfter("/@").substringBefore("/")}" else "",
                            avatarUrl = thumbUrl,
                            subscriberCountText = subsText,
                            description = item.description.orEmpty()
                        )
                    )
                    continue
                }
                val streamItem = item as? StreamInfoItem ?: continue
                val url = streamItem.url ?: continue
                val videoId = extractVideoIdFromUrl(url)
                if (videoId.length != 11) continue
                val title = streamItem.name?.takeIf { it.isNotBlank() } ?: continue
                val artist = streamItem.uploaderName?.takeIf { it.isNotBlank() } ?: "YouTube Music"
                val isLive = streamItem.streamType == StreamType.LIVE_STREAM ||
                    streamItem.streamType == StreamType.AUDIO_LIVE_STREAM ||
                    streamItem.duration <= 0L
                val durationSec = if (isLive) 0 else streamItem.duration.toInt().coerceAtLeast(15)
                val resolvedCategory = if (isLive) "LIVE" else categoryLabel
                val viewText = formatCompactViewCount(streamItem.viewCount)
                val ageText = streamItem.textualUploadDate?.trim().orEmpty()

                tracks.add(
                    TrackEntity(
                        id = if (isLive) "yt_live_$videoId" else "yt_$videoId",
                        youtubeVideoId = videoId,
                        title = title,
                        artist = artist,
                        album = if (isLive) "YouTube LIVE Audio" else "YouTube Audio",
                        durationSec = durationSec,
                        thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                        remoteAudioUrl = "yt_stream://$videoId",
                        category = resolvedCategory,
                        bitrateKbps = quality.bitrateKbps,
                        viewCountText = viewText,
                        publishedAgeText = ageText
                    )
                )
            }

            val nextPage = infoItemsPage.nextPage
            val nextToken = if (nextPage != null && !nextPage.url.isNullOrBlank()) {
                "$NP_CONTINUATION_PREFIX${nextPage.url}||${nextPage.id ?: ""}"
            } else {
                null
            }
            return YouTubeSearchPage(
                tracks = ContentSafetyFilter.filterTracks(tracks).distinctBy { it.youtubeVideoId },
                nextContinuationToken = nextToken,
                channels = ContentSafetyFilter.filterChannels(channels).distinctBy { it.channelName.lowercase() }
            )
        } catch (_: Exception) {
            return YouTubeSearchPage(emptyList(), null)
        }
    }

    private fun searchViaYouTubeInnerTubePage(
        query: String,
        quality: AudioQuality,
        categoryLabel: String,
        continuationToken: String?,
        forceLiveBadge: Boolean = false,
        searchFilter: SearchFilterType = SearchFilterType.ALL
    ): YouTubeSearchPage {
        try {
            val payload = JSONObject().apply {
                if (!continuationToken.isNullOrBlank()) {
                    put("continuation", continuationToken)
                } else {
                    put("query", query)
                    if (searchFilter == SearchFilterType.CHANNELS) {
                        put("params", "EgIQAg==")
                    }
                }
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB")
                                put("clientVersion", YouTubeClientConfig.WEB_SEARCH_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "IN")
                                put("safetyMode", "STRICT")
                            }
                        )
                    }
                )
            }

            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .header("User-Agent", WEB_DESKTOP_USER_AGENT)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return YouTubeSearchPage(emptyList(), null)
                val raw = resp.body?.string() ?: return YouTubeSearchPage(emptyList(), null)
                return parseInnerTubeSearchPageResponse(raw, quality, categoryLabel, forceLiveBadge)
            }
        } catch (_: Exception) {
            return YouTubeSearchPage(emptyList(), null)
        }
    }

    private fun parseInnerTubeSearchPageResponse(
        rawJson: String,
        quality: AudioQuality,
        categoryLabel: String,
        forceLiveBadge: Boolean = false
    ): YouTubeSearchPage {
        val results = mutableListOf<TrackEntity>()
        val channelResults = mutableListOf<ChannelSearchResult>()
        var nextToken: String? = null
        try {
            // Extract YouTube Channels (`channelRenderer`) so Search shows authentic creators & channels
            val channelIdRegex = Regex(""""channelRenderer":\{"channelId":"([a-zA-Z0-9_-]{12,})"""")
            val channelIds = channelIdRegex.findAll(rawJson).map { it.groupValues[1] }.distinct().toList()
            for (channelId in channelIds) {
                val markerIdx = rawJson.indexOf(""""channelRenderer":{"channelId":"$channelId"""")
                if (markerIdx == -1) continue
                val window = rawJson.substring(markerIdx, minOf(rawJson.length, markerIdx + 4200))

                val nameMatch = Regex(""""title":\{"simpleText":"([^"]+)"""").find(window)
                    ?: Regex(""""title":\{"runs":\[\{"text":"([^"]+)"""").find(window)
                val channelName = nameMatch?.groupValues?.getOrNull(1)
                    ?.replace("\\u0026", "&")
                    ?.replace("\\\"", "\"")
                    ?.trim()
                    ?: continue

                val handleMatch = Regex(""""canonicalBaseUrl":"([^"]+)"""").find(window)
                val handle = handleMatch?.groupValues?.getOrNull(1)
                    ?.trim()
                    ?.let { if (it.startsWith("/")) it.removePrefix("/") else it }
                    .orEmpty()

                val subsMatch = Regex(""""subscriberCountText":\{"simpleText":"([^"]+)"""").find(window)
                    ?: Regex(""""videoCountText":\{"runs":\[\{"text":"([^"]+)"""").find(window)
                    ?: Regex(""""subscriberCountText":\{"runs":\[\{"text":"([^"]+)"""").find(window)
                val subsText = subsMatch?.groupValues?.getOrNull(1)
                    ?.replace("\\u0026", "&")
                    ?.trim()
                    .orEmpty()

                val thumbMatch = Regex(""""url":"((?:https?:)?//[^"]*yt3\.(?:googleusercontent|ggpht)\.com/[^"]+)"""").findAll(window).lastOrNull()
                    ?: Regex(""""url":"(https?://[^"]+)"""").findAll(window).lastOrNull()
                val avatarUrl = thumbMatch?.groupValues?.getOrNull(1)
                    ?.let { if (it.startsWith("//")) "https:$it" else it }
                    .orEmpty()

                val descMatch = Regex(""""descriptionSnippet":\{"runs":\[\{"text":"([^"]+)"""").find(window)
                val descText = descMatch?.groupValues?.getOrNull(1)
                    ?.replace("\\u0026", "&")
                    ?.trim()
                    .orEmpty()

                val isVerified = window.contains("BADGE_STYLE_TYPE_VERIFIED") ||
                    window.contains("BADGE_STYLE_TYPE_VERIFIED_ARTIST")

                com.royalyt.music.data.repository.ChannelMetadataCache.put(
                    channelName = channelName,
                    channelId = channelId,
                    avatarUrl = avatarUrl
                )
                channelResults.add(
                    ChannelSearchResult(
                        channelId = channelId,
                        channelName = channelName,
                        handle = handle,
                        avatarUrl = avatarUrl,
                        subscriberCountText = subsText,
                        description = descText,
                        isVerified = isVerified
                    )
                )
            }

            val videoIdRegex = Regex(""""videoRenderer":\{"videoId":"([a-zA-Z0-9_-]{11})"""")
            val matches = videoIdRegex.findAll(rawJson).map { it.groupValues[1] }.distinct().toList()
            for (videoId in matches) {
                val markerIdx = rawJson.indexOf(""""videoRenderer":{"videoId":"$videoId"""")
                if (markerIdx == -1) continue
                val window = rawJson.substring(markerIdx, minOf(rawJson.length, markerIdx + 4200))

                val titleMatch = Regex(""""title":\{"runs":\[\{"text":"([^"]+)"""").find(window)
                    ?: Regex(""""title":\{"simpleText":"([^"]+)"""").find(window)
                val title = titleMatch?.groupValues?.getOrNull(1)
                    ?.replace("\\u0026", "&")
                    ?.replace("\\\"", "\"")
                    ?: continue

                val ownerMatch = Regex(""""ownerText":\{"runs":\[\{"text":"([^"]+)"""").find(window)
                    ?: Regex(""""longBylineText":\{"runs":\[\{"text":"([^"]+)"""").find(window)
                val artist = ownerMatch?.groupValues?.getOrNull(1)
                    ?.replace("\\u0026", "&")
                    ?: "YouTube Music"

                val isLiveInWindow = forceLiveBadge ||
                    window.contains("BADGE_STYLE_TYPE_LIVE_NOW") ||
                    window.contains(""""isLive":true""") ||
                    title.contains("24/7", ignoreCase = true)

                val extractedDurationSec = YouTubeTextAndUrlHelpers.extractDurationSecondsFromWindow(window)
                val ownerBrowseId = Regex(""""browseId":"(UC[A-Za-z0-9_-]{18,})"""").find(window)?.groupValues?.getOrNull(1).orEmpty()
                val ownerAvatarUrl = Regex(""""channelThumbnailSupportedRenderers":\{.*?"url":"((?:https?:)?//[^"]+)"""")
                    .find(window)?.groupValues?.getOrNull(1)
                    ?.let { if (it.startsWith("//")) "https:$it" else it }
                    ?: Regex(""""avatar":\{"decoratedAvatarViewModel":\{.*?"url":"((?:https?:)?//[^"]+)"""")
                        .find(window)?.groupValues?.getOrNull(1)
                        ?.let { if (it.startsWith("//")) "https:$it" else it }
                        .orEmpty()
                com.royalyt.music.data.repository.ChannelMetadataCache.put(
                    videoId = videoId,
                    channelName = artist,
                    channelId = ownerBrowseId,
                    avatarUrl = ownerAvatarUrl
                )

                val durationSec = if (isLiveInWindow) {
                    0
                } else if (extractedDurationSec > 0) {
                    extractedDurationSec
                } else {
                    if (window.contains("UPCOMING")) continue else -1
                }

                val resolvedCategory = if (isLiveInWindow) "LIVE" else categoryLabel
                val viewCountStr = Regex(""""shortViewCountText":\{[^}]*"simpleText":"([^"]+)"""").find(window)?.groupValues?.getOrNull(1)
                    ?: Regex(""""viewCountText":\{"simpleText":"([^"]+)"""").find(window)?.groupValues?.getOrNull(1)
                    ?: ""
                val publishedStr = Regex(""""publishedTimeText":\{"simpleText":"([^"]+)"""").find(window)?.groupValues?.getOrNull(1)
                    ?: ""

                results.add(
                    TrackEntity(
                        id = if (isLiveInWindow) "yt_live_$videoId" else "yt_$videoId",
                        youtubeVideoId = videoId,
                        title = title,
                        artist = artist,
                        album = if (isLiveInWindow) "YouTube LIVE Audio" else "YouTube Audio",
                        durationSec = durationSec,
                        thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                        remoteAudioUrl = "yt_stream://$videoId",
                        category = resolvedCategory,
                        bitrateKbps = quality.bitrateKbps,
                        viewCountText = viewCountStr.unescapeJsonText(),
                        publishedAgeText = publishedStr.unescapeJsonText()
                    )
                )
            }

            val tokenMatch = Regex(""""continuationCommand":\{"token":"([^"]+)"""").findAll(rawJson).lastOrNull()
                ?: Regex(""""nextContinuationData":\{[^}]*"continuation":"([^"]+)"""").findAll(rawJson).lastOrNull()
            nextToken = tokenMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
        }
        return YouTubeSearchPage(
            tracks = ContentSafetyFilter.filterTracks(results),
            nextContinuationToken = nextToken,
            channels = ContentSafetyFilter.filterChannels(channelResults).distinctBy { it.channelId }
        )
    }

    /**
     * Fetches real YouTube Shorts clips from InnerTube search (`#shorts` / `reelWatchEndpoint`)
     * with infinite pagination continuation tokens.
     */
    fun searchYouTubeShortsPage(
        query: String = "trending music shorts #shorts",
        quality: AudioQuality = AudioQuality.HIGH_QUALITY,
        continuationToken: String? = null
    ): YouTubeSearchPage {
        try {
            val effectiveQuery = if (query.contains("shorts", ignoreCase = true)) query else "$query #shorts"
            val payload = JSONObject().apply {
                if (!continuationToken.isNullOrBlank()) {
                    put("continuation", continuationToken)
                } else {
                    put("query", effectiveQuery)
                }
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB")
                                put("clientVersion", YouTubeClientConfig.WEB_SEARCH_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "IN")
                            }
                        )
                    }
                )
            }

            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .header("User-Agent", WEB_DESKTOP_USER_AGENT)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return YouTubeSearchPage(emptyList(), null)
                val raw = resp.body?.string() ?: return YouTubeSearchPage(emptyList(), null)

                val tracks = mutableListOf<TrackEntity>()
                val seenIds = HashSet<String>()

                // 1) Parse explicit reelWatchEndpoint entries (native YouTube Shorts shelves)
                val reelRegex = Regex(""""reelWatchEndpoint":\{"videoId":"([a-zA-Z0-9_-]{11})"""")
                for (match in reelRegex.findAll(raw)) {
                    val vid = match.groupValues[1]
                    if (!seenIds.add(vid)) continue
                    val start = (match.range.first - 1200).coerceAtLeast(0)
                    val end = minOf(raw.length, match.range.last + 2200)
                    val win = raw.substring(start, end)
                    val title = Regex(""""headline":\{"simpleText":"([^"]+)"""").find(win)?.groupValues?.getOrNull(1)
                        ?: Regex(""""accessibilityText":"([^"]+)"""").find(win)?.groupValues?.getOrNull(1)?.substringBefore(" - play Short")
                        ?: Regex(""""text":"([^"]{4,90})"""").find(win)?.groupValues?.getOrNull(1)
                        ?: "YouTube Music Short"
                    val cleanTitle = title.replace("\\u0026", "&").replace("\\\"", "\"").take(90)
                    tracks.add(
                        TrackEntity(
                            id = "yt_short_$vid",
                            youtubeVideoId = vid,
                            title = cleanTitle,
                            artist = "YouTube Shorts",
                            album = "Shorts",
                            durationSec = 45,
                            thumbnailUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                            remoteAudioUrl = "yt_stream://$vid",
                            category = "Shorts",
                            bitrateKbps = quality.bitrateKbps
                        )
                    )
                }

                // 2) Also include short-duration (< 65s) music clips from videoRenderer
                val normalPage = parseInnerTubeSearchPageResponse(raw, quality, "Shorts", false)
                for (item in normalPage.tracks) {
                    if (item.durationSec in 5..75 && seenIds.add(item.youtubeVideoId)) {
                        tracks.add(
                            item.copy(
                                id = "yt_short_${item.youtubeVideoId}",
                                album = "Shorts",
                                category = "Shorts"
                            )
                        )
                    }
                }
                if (tracks.isEmpty()) {
                    for (item in normalPage.tracks.take(12)) {
                        if (seenIds.add(item.youtubeVideoId)) {
                            tracks.add(item.copy(id = "yt_short_${item.youtubeVideoId}", album = "Shorts", category = "Shorts"))
                        }
                    }
                }

                val tokenMatch = Regex(""""continuationCommand":\{"token":"([^"]+)"""").findAll(raw).lastOrNull()
                    ?: Regex(""""nextContinuationData":\{[^}]*"continuation":"([^"]+)"""").findAll(raw).lastOrNull()
                val nextToken = tokenMatch?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
                return YouTubeSearchPage(ContentSafetyFilter.filterTracks(tracks), nextToken)
            }
        } catch (_: Exception) {
            return YouTubeSearchPage(emptyList(), null)
        }
    }

    /**
     * Probes a candidate media stream URL with a 1-byte Range request (`Range: bytes=0-0`)
     * before returning it to ExoPlayer or the download engine. Rejects 403/410/non-2xx immediately.
     */
    private fun probeStreamUrlRange1Byte(stream: ExtractedAudioStream): RangeProbeResult {
        val url = stream.streamUrl
        if (!url.startsWith("http", ignoreCase = true)) {
            return RangeProbeResult(-1, -1L, false, "invalid URL")
        }
        val isHls = url.contains(".m3u8", ignoreCase = true) ||
            stream.mimeType.contains("mpegURL", ignoreCase = true)
        fun executeProbe(useRangeHeader: Boolean): RangeProbeResult {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", stream.userAgent)
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
                .header("Connection", "keep-alive")
            if (stream.referer.isNotBlank()) reqBuilder.header("Referer", stream.referer)
            if (stream.origin.isNotBlank()) reqBuilder.header("Origin", stream.origin)
            if (stream.cookieHeader.isNotBlank() && !isMobileClientStreamUrl(url)) {
                reqBuilder.header("Cookie", stream.cookieHeader)
            }
            if (useRangeHeader && !isHls) {
                reqBuilder.header("Range", "bytes=0-0")
            }
            return httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val code = resp.code
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val isNonMediaResponse = contentType.contains("text/html") ||
                    contentType.contains("application/xhtml") ||
                    (!isHls && (contentType.contains("application/json") || contentType.startsWith("text/plain")))
                val crTotal = resp.header("Content-Range")
                    ?.substringAfter('/', "")
                    ?.trim()
                    ?.toLongOrNull()
                    ?.takeIf { it > 0L }
                val clHeader = resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                val resolvedLen = crTotal
                    ?: (if (code == 200) clHeader else null)
                    ?: stream.contentLength.takeIf { it > 0L }
                    ?: extractClenFromStreamUrl(url)
                val ok = (code == 206 || code == 200) && !isNonMediaResponse
                RangeProbeResult(
                    httpCode = code,
                    contentLength = resolvedLen,
                    isPlayable = ok,
                    detail = when {
                        isNonMediaResponse -> "probe rejected (non-media $contentType)"
                        ok -> "probe OK ($code)"
                        else -> "probe rejected ($code)"
                    }
                )
            }
        }
        return try {
            val first = executeProbe(useRangeHeader = !isHls)
            if (!first.isPlayable && first.httpCode == 416 && !isHls) {
                executeProbe(useRangeHeader = false)
            } else {
                first
            }
        } catch (e: Exception) {
            RangeProbeResult(
                httpCode = -1,
                contentLength = -1L,
                isPlayable = false,
                detail = e.message?.take(60) ?: e.javaClass.simpleName
            )
        }
    }

    /**
     * Attempts to decipher a YouTube `signatureCipher` / `cipher` query string using
     * NewPipeExtractor v0.26.5's `YoutubeJavaScriptPlayerManager`. Returns null if deciphering fails.
     */
    private fun decipherSignatureCipherViaNewPipe(videoId: String, rawCipher: String): String? {
        if (rawCipher.isBlank()) return null
        return try {
            val params = mutableMapOf<String, String>()
            rawCipher.split("&").forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val k = URLDecoder.decode(part.substring(0, idx), "UTF-8")
                    val v = URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                    params[k] = v
                }
            }
            val baseUrl = params["url"]?.takeIf { it.startsWith("http") } ?: return null
            val sig = params["s"].orEmpty()
            val sp = params["sp"]?.ifBlank { "sig" } ?: "sig"
            val cls = Class.forName("org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager")
            var resolvedUrl = baseUrl
            if (sig.isNotBlank()) {
                val deobfMethod = cls.getMethod("deobfuscateSignature", String::class.java, String::class.java)
                val clearSig = deobfMethod.invoke(null, videoId, sig) as? String
                if (clearSig.isNullOrBlank()) return null
                val sep = if (resolvedUrl.contains("?")) "&" else "?"
                resolvedUrl = "$resolvedUrl$sep$sp=${URLEncoder.encode(clearSig, "UTF-8")}"
            }
            resolvedUrl = deobfuscateThrottlingParamViaNewPipe(videoId, resolvedUrl)
            sanitizeAudioStreamUrl(resolvedUrl).takeIf { it.startsWith("http") }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Resolves a direct URL from a YouTube InnerTube format JSON object:
     * accepts plain `"url"`, or deciphers `"signatureCipher"` / `"cipher"` via NewPipeExtractor v0.26.5.
     * Applies throttling `n=` deobfuscation when [applyThrottlingDeobf] is true.
     * Returns Pair(urlOrNull, wasCipherOnly).
     */
    private fun resolveFormatUrl(
        videoId: String,
        formatObj: JSONObject,
        applyThrottlingDeobf: Boolean = true
    ): Pair<String?, Boolean> {
        val plainUrl = formatObj.optString("url", "")
        if (plainUrl.startsWith("http")) {
            val sanitized = sanitizeAudioStreamUrl(plainUrl)
            val resolved = if (applyThrottlingDeobf) {
                deobfuscateThrottlingParamViaNewPipe(videoId, sanitized)
            } else {
                sanitized
            }
            return resolved.takeIf { it.startsWith("http") } to false
        }
        val cipher = formatObj.optString("signatureCipher", "")
            .ifBlank { formatObj.optString("cipher", "") }
        if (cipher.isNotBlank()) {
            val deciphered = decipherSignatureCipherViaNewPipe(videoId, cipher)
            return deciphered to true
        }
        return null to false
    }

    private fun buildInnerTubeClientContextJson(spec: InnerTubeClientSpec, visitorData: String? = null): JSONObject =
        YouTubeClientConfig.buildClientContextJson(spec, visitorData)

    private fun executeInnerTubePlayerRequest(
        videoId: String,
        spec: InnerTubeClientSpec,
        cookieHeader: String,
        isRetryAfterBotCheck: Boolean = false
    ): Triple<Int, JSONObject?, String?> {
        val useWebAuth = spec.acceptsWebAuth &&
            cookieHeader.isNotBlank() &&
            YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(cookieHeader)
        val origin = if (spec.clientName == "WEB_REMIX") "https://music.youtube.com" else "https://www.youtube.com"
        val endpoint = "$origin/youtubei/v1/player?prettyPrint=false"
        if (isRetryAfterBotCheck) {
            visitorDataByClient.remove(spec.clientName)
        }
        val visitorData = getOrFetchVisitorData(spec)
        val clientCtx = buildInnerTubeClientContextJson(spec, visitorData).apply {
            put("safetyMode", "STRICT")
        }
        val contextObj = JSONObject().apply {
            put("client", clientCtx)
            if (spec.isEmbedded) {
                put(
                    "thirdParty",
                    JSONObject().apply {
                        put("embedUrl", "https://www.youtube.com")
                    }
                )
            }
        }
        val payload = JSONObject().apply {
            put("videoId", videoId)
            put("racyCheckOk", false)
            put("contentCheckOk", false)
            put("context", contextObj)
            if (spec.acceptsWebAuth) {
                getOrFetchSignatureTimestamp(videoId)?.let { sts ->
                    put(
                        "playbackContext",
                        JSONObject().apply {
                            put(
                                "contentPlaybackContext",
                                JSONObject().apply {
                                    put("signatureTimestamp", sts)
                                    put("html5Preference", "HTML5_PREF_WANTS")
                                }
                            )
                        }
                    )
                }
            }
        }
        val reqBuilder = Request.Builder()
            .url(endpoint)
            .header("User-Agent", spec.userAgent)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", spec.clientNameNumber)
            .header("X-YouTube-Client-Version", spec.clientVersion)
        if (!visitorData.isNullOrBlank()) {
            reqBuilder.header("X-Goog-Visitor-Id", visitorData)
        }

        if (spec.acceptsWebAuth) {
            reqBuilder.header("Origin", origin)
            reqBuilder.header("Referer", "$origin/watch?v=$videoId")
            if (cookieHeader.isNotBlank()) {
                reqBuilder.header("Cookie", cookieHeader)
            }
        }

        val sapisidHash = if (useWebAuth) {
            reqBuilder.header("X-Origin", origin)
            reqBuilder.header("X-Goog-AuthUser", "0")
            YouTubeAuthSessionManager.buildSapisidHashHeader(origin)
        } else {
            null
        }
        if (!sapisidHash.isNullOrBlank()) {
            reqBuilder.header("Authorization", sapisidHash)
        }

        val result = httpClient.newCall(
            reqBuilder.post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        ).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val json = if (raw.isNotBlank()) runCatching { JSONObject(raw) }.getOrNull() else null
            Triple(resp.code, json, sapisidHash)
        }

        if (!isRetryAfterBotCheck) {
            val (status, reason) = parsePlayabilityStatus(result.second)
            val isBotOrForbidden = result.first == 403 ||
                status.equals("LOGIN_REQUIRED", ignoreCase = true) ||
                reason.orEmpty().contains("bot", ignoreCase = true) ||
                reason.orEmpty().contains("Sign in to confirm", ignoreCase = true)
            if (isBotOrForbidden) {
                return executeInnerTubePlayerRequest(
                    videoId = videoId,
                    spec = spec,
                    cookieHeader = cookieHeader,
                    isRetryAfterBotCheck = true
                )
            }
        }
        return result
    }

    private fun parsePlayabilityStatus(root: JSONObject?): Pair<String?, String?> {
        val ps = root?.optJSONObject("playabilityStatus") ?: return null to null
        val status = ps.optString("status", "").takeIf { it.isNotBlank() }
        val reason = ps.optString("reason", "")
            .ifBlank {
                ps.optJSONObject("errorScreen")
                    ?.optJSONObject("playerErrorMessageRenderer")
                    ?.optJSONObject("reason")
                    ?.optString("simpleText", "")
                    .orEmpty()
            }
            .takeIf { it.isNotBlank() }
        return status to reason
    }

    /**
     * Unified Audio Stream Resolver (Part 2B / 2C / 2D):
     * 1) NewPipeExtractor v0.26.5 `StreamInfo.getInfo(...)` (with logged-in cookies + SAPISIDHASH)
     * 2) Direct InnerTube `/youtubei/v1/player` sequentially across:
     *    ANDROID_VR -> IOS -> TVHTML5_SIMPLY_EMBEDDED_PLAYER -> WEB_EMBEDDED_PLAYER -> MWEB
     * 3) Probes every candidate URL with a 1-byte Range request before returning.
     * 4) Logs every step into `AppDiagnosticLogger` (last 20 attempts) so failures show the exact reason.
     */
    suspend fun extractAudioOnlyStreamAsync(
        track: TrackEntity,
        quality: AudioQuality,
        forceRefresh: Boolean = false
    ): ExtractedAudioStream? = withContext(Dispatchers.IO) {
        val effectiveQuality = ActiveQualityPolicyHolder.resolveEffectiveAudioQuality(quality)
        val isLive = track.category.equals("LIVE", ignoreCase = true) ||
            track.category.equals("Live 24/7", ignoreCase = true) ||
            track.durationSec <= 0
        val videoId = extractCleanVideoId(track)
        if (videoId.length != 11) {
            lastExtractionDiagnostic = "Invalid YouTube videoId: '$videoId'"
            return@withContext null
        }

        val cacheKey = "${videoId}_${effectiveQuality.bitrateKbps}"
        if (forceRefresh) {
            invalidateCachedStream(cacheKey)
        } else {
            val cached = getCachedStream(cacheKey)
            if (cached != null && cached.streamUrl.isNotBlank()) {
                val probe = probeStreamUrlRange1Byte(cached)
                if (probe.isPlayable) {
                    return@withContext if (probe.contentLength > 0L && cached.contentLength <= 0L) {
                        cached.copy(contentLength = probe.contentLength)
                    } else cached
                }
                invalidateCachedStream(cacheKey)
            }
        }

        val activeCookies = YouTubeAuthSessionManager.syncFromSystemCookieManager()
        val isLoggedIn = YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(activeCookies)
        val steps = mutableListOf<ResolutionStepDiagnostic>()

        // STEP 1: NewPipeExtractor v0.27.1 StreamInfo.getInfo(...)
        val npCandidate = extractAudioViaNewPipeStreamInfo(
            videoId = videoId,
            targetKbps = effectiveQuality.bitrateKbps,
            isLive = isLive,
            steps = steps
        )
        if (npCandidate != null) {
            val probe = probeStreamUrlRange1Byte(npCandidate)
            val lastIdx = steps.lastIndex
            if (lastIdx >= 0) {
                val prevDetail = steps[lastIdx].detail
                steps[lastIdx] = steps[lastIdx].copy(
                    probeHttpCode = probe.httpCode,
                    detail = if (probe.isPlayable) prevDetail else "$prevDetail -> ${probe.detail}"
                )
            }
            if (probe.isPlayable) {
                val verified = if (probe.contentLength > 0L && npCandidate.contentLength <= 0L) {
                    npCandidate.copy(contentLength = probe.contentLength)
                } else npCandidate
                val attempt = StreamResolutionAttempt(
                    operation = "PLAYBACK_AUDIO",
                    videoId = videoId,
                    trackTitle = track.title,
                    isLoggedIn = isLoggedIn,
                    succeeded = true,
                    summary = "OK via ${verified.clientName} (HTTP ${probe.httpCode})",
                    steps = steps.toList()
                )
                AppDiagnosticLogger.recordStreamAttempt(attempt)
                lastExtractionDiagnostic = attempt.summary
                putCachedStream(cacheKey, verified)
                return@withContext verified
            }
        }

        // STEP 2: Direct InnerTube /youtubei/v1/player sequentially across all clients
        for (spec in INNERTUBE_PLAYER_CLIENTS) {
            val candidate = extractSingleAudioFromInnerTubeClient(
                videoId = videoId,
                targetKbps = effectiveQuality.bitrateKbps,
                isLive = isLive,
                spec = spec,
                cookieHeader = activeCookies,
                steps = steps
            )
            if (candidate != null) {
                val probe = probeStreamUrlRange1Byte(candidate)
                val lastIdx = steps.lastIndex
                if (lastIdx >= 0) {
                    val prevDetail = steps[lastIdx].detail
                    steps[lastIdx] = steps[lastIdx].copy(
                        probeHttpCode = probe.httpCode,
                        detail = if (probe.isPlayable) prevDetail else "$prevDetail -> ${probe.detail}"
                    )
                }
                if (probe.isPlayable) {
                    val verified = if (probe.contentLength > 0L && candidate.contentLength <= 0L) {
                        candidate.copy(contentLength = probe.contentLength)
                    } else candidate
                    val attempt = StreamResolutionAttempt(
                        operation = "PLAYBACK_AUDIO",
                        videoId = videoId,
                        trackTitle = track.title,
                        isLoggedIn = isLoggedIn,
                        succeeded = true,
                        summary = "OK via ${verified.clientName} (HTTP ${probe.httpCode})",
                        steps = steps.toList()
                    )
                    AppDiagnosticLogger.recordStreamAttempt(attempt)
                    lastExtractionDiagnostic = attempt.summary
                    putCachedStream(cacheKey, verified)
                    return@withContext verified
                }
            }
        }

        // STEP 3: All native steps failed — record exact structured diagnostics
        val failAttempt = StreamResolutionAttempt(
            operation = "PLAYBACK_AUDIO",
            videoId = videoId,
            trackTitle = track.title,
            isLoggedIn = isLoggedIn,
            succeeded = false,
            summary = "All ${steps.size} audio resolvers failed",
            steps = steps.toList()
        )
        AppDiagnosticLogger.recordStreamAttempt(failAttempt)
        AppDiagnosticLogger.logError("AudioExtract", "Video $videoId failed: ${failAttempt.toShortBannerReason()}")
        lastExtractionDiagnostic = failAttempt.toShortBannerReason()
        null
    }

    /**
     * Unified Playable Video Resolver (MP4 Mode & Shorts, Part 2B / 2C / 2D):
     * 1) NewPipeExtractor v0.26.5 `StreamInfo.getInfo(...)` -> prefers 720p muxed MP4, then DASH H.264+AAC
     *    (`MergingMediaSource`), then 360p muxed MP4.
     * 2) Direct InnerTube `/youtubei/v1/player` sequentially across all 5 clients.
     * 3) Probes every candidate URL (and companion DASH audio URL) with a 1-byte Range request before returning.
     */
    suspend fun resolvePlayableVideoStreamAsync(
        track: TrackEntity,
        targetHeight: Int = 720,
        forceRefresh: Boolean = false
    ): ExtractedAudioStream? = withContext(Dispatchers.IO) {
        val videoId = extractCleanVideoId(track)
        if (videoId.length != 11) {
            lastExtractionDiagnostic = "Invalid YouTube videoId: '$videoId'"
            return@withContext null
        }

        val cacheKey = "video_${videoId}_${targetHeight}"
        if (forceRefresh) {
            invalidateCachedStream(cacheKey)
        } else {
            val cached = getCachedStream(cacheKey)
            if (cached != null && cached.streamUrl.isNotBlank()) {
                val probeV = probeStreamUrlRange1Byte(cached)
                val companionOk = cached.companionAudioStreamUrl.isNullOrBlank() ||
                    probeStreamUrlRange1Byte(
                        cached.copy(
                            streamUrl = cached.companionAudioStreamUrl,
                            mimeType = cached.companionAudioMimeType ?: "audio/mp4"
                        )
                    ).isPlayable
                if (probeV.isPlayable && companionOk) {
                    return@withContext cached
                }
                invalidateCachedStream(cacheKey)
            }
        }

        val activeCookies = YouTubeAuthSessionManager.syncFromSystemCookieManager()
        val isLoggedIn = YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(activeCookies)
        val operation = if (track.category.equals("Shorts", ignoreCase = true) || track.id.startsWith("yt_short_")) {
            "SHORTS"
        } else {
            "PLAYBACK_VIDEO"
        }
        val steps = mutableListOf<ResolutionStepDiagnostic>()

        fun verifyVideoCandidate(candidate: ExtractedAudioStream): Pair<ExtractedAudioStream?, Int> {
            val probeV = probeStreamUrlRange1Byte(candidate)
            if (!probeV.isPlayable) return null to probeV.httpCode
            val compUrl = candidate.companionAudioStreamUrl
            if (!compUrl.isNullOrBlank()) {
                val probeA = probeStreamUrlRange1Byte(
                    candidate.copy(
                        streamUrl = compUrl,
                        mimeType = candidate.companionAudioMimeType ?: "audio/mp4",
                        contentLength = -1L
                    )
                )
                if (!probeA.isPlayable) return null to probeA.httpCode
            }
            val updated = if (probeV.contentLength > 0L && candidate.contentLength <= 0L) {
                candidate.copy(contentLength = probeV.contentLength)
            } else candidate
            return updated to probeV.httpCode
        }

        // STEP 1: NewPipeExtractor v0.26.5 StreamInfo.getInfo(...)
        val npVideoCandidates = extractVideoCandidatesViaNewPipeStreamInfo(
            videoId = videoId,
            targetHeight = targetHeight,
            allowDashMerge = true,
            steps = steps
        )
        for (cand in npVideoCandidates) {
            val (verified, probeCode) = verifyVideoCandidate(cand)
            val lastIdx = steps.lastIndex
            if (lastIdx >= 0) {
                steps[lastIdx] = steps[lastIdx].copy(probeHttpCode = probeCode)
            }
            if (verified != null) {
                val attempt = StreamResolutionAttempt(
                    operation = operation,
                    videoId = videoId,
                    trackTitle = track.title,
                    isLoggedIn = isLoggedIn,
                    succeeded = true,
                    summary = "OK via ${verified.clientName} (HTTP $probeCode)",
                    steps = steps.toList()
                )
                AppDiagnosticLogger.recordStreamAttempt(attempt)
                lastExtractionDiagnostic = attempt.summary
                putCachedStream(cacheKey, verified)
                return@withContext verified
            }
        }

        // STEP 2: Direct InnerTube /youtubei/v1/player sequentially across all clients
        for (spec in INNERTUBE_PLAYER_CLIENTS) {
            val clientCandidates = extractVideoCandidatesFromInnerTubeClient(
                videoId = videoId,
                targetHeight = targetHeight,
                spec = spec,
                cookieHeader = activeCookies,
                allowDashMerge = true,
                steps = steps
            )
            for (cand in clientCandidates) {
                val (verified, probeCode) = verifyVideoCandidate(cand)
                val lastIdx = steps.lastIndex
                if (lastIdx >= 0) {
                    steps[lastIdx] = steps[lastIdx].copy(probeHttpCode = probeCode)
                }
                if (verified != null) {
                    val attempt = StreamResolutionAttempt(
                        operation = operation,
                        videoId = videoId,
                        trackTitle = track.title,
                        isLoggedIn = isLoggedIn,
                        succeeded = true,
                        summary = "OK via ${verified.clientName} (HTTP $probeCode)",
                        steps = steps.toList()
                    )
                    AppDiagnosticLogger.recordStreamAttempt(attempt)
                    lastExtractionDiagnostic = attempt.summary
                    putCachedStream(cacheKey, verified)
                    return@withContext verified
                }
            }
        }

        // STEP 3: All native steps failed
        val failAttempt = StreamResolutionAttempt(
            operation = operation,
            videoId = videoId,
            trackTitle = track.title,
            isLoggedIn = isLoggedIn,
            succeeded = false,
            summary = "All ${steps.size} video resolvers failed",
            steps = steps.toList()
        )
        AppDiagnosticLogger.recordStreamAttempt(failAttempt)
        lastExtractionDiagnostic = failAttempt.toShortBannerReason()
        null
    }

    /**
     * Unified Download Audio Candidates Resolver (Part 3.1):
     * Uses the EXACT same order as playback: NewPipeExtractor v0.26.5 first, then the 5 InnerTube clients.
     */
    suspend fun collectDownloadStreamCandidatesAsync(
        track: TrackEntity,
        quality: AudioQuality,
        forceRefresh: Boolean = false,
        excludedUrls: Set<String> = emptySet(),
        excludedClients: Set<String> = emptySet()
    ): List<ExtractedAudioStream> = withContext(Dispatchers.IO) {
        val isLive = track.category.equals("LIVE", ignoreCase = true) ||
            track.category.equals("Live 24/7", ignoreCase = true) ||
            track.durationSec <= 0
        val videoId = extractCleanVideoId(track)
        if (videoId.length != 11) return@withContext emptyList()

        val cacheKey = "dl_audio_${videoId}_${quality.bitrateKbps}"
        if (forceRefresh) {
            invalidateAllCachedStreamsForVideo(videoId)
        } else {
            val cachedList = getCachedCandidateList(cacheKey)
                ?.filterNot { it.streamUrl in excludedUrls || it.clientName in excludedClients }
            if (!cachedList.isNullOrEmpty()) {
                return@withContext cachedList
            }
        }

        val activeCookies = YouTubeAuthSessionManager.syncFromSystemCookieManager()
        val isLoggedIn = YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(activeCookies)
        val steps = mutableListOf<ResolutionStepDiagnostic>()
        val candidates = mutableListOf<ExtractedAudioStream>()
        val seenUrls = HashSet<String>(excludedUrls)

        fun tryAddVerified(stream: ExtractedAudioStream?) {
            if (stream == null || stream.streamUrl.isBlank()) return
            if (stream.clientName in excludedClients) return
            if (stream.mimeType.contains("mpegURL", ignoreCase = true) ||
                stream.streamUrl.contains(".m3u8", ignoreCase = true)
            ) return
            if (!seenUrls.add(stream.streamUrl)) return
            val probe = probeStreamUrlRange1Byte(stream)
            if (steps.isNotEmpty()) {
                steps[steps.lastIndex] = steps[steps.lastIndex].copy(probeHttpCode = probe.httpCode)
            }
            if (probe.isPlayable) {
                val withLen = if (probe.contentLength > 0L && stream.contentLength <= 0L) {
                    stream.copy(contentLength = probe.contentLength)
                } else stream
                candidates.add(withLen)
            }
        }

        // 1. NewPipeExtractor v0.26.5 first
        val npAudio = extractAudioViaNewPipeStreamInfo(
            videoId = videoId,
            targetKbps = quality.bitrateKbps,
            isLive = isLive,
            steps = steps
        )
        tryAddVerified(npAudio)

        // 2. Direct InnerTube clients sequentially (stop early once we have 2 verified candidates)
        if (candidates.size < 2) {
            for (spec in INNERTUBE_PLAYER_CLIENTS) {
                if (candidates.size >= 2) break
                val cand = extractSingleAudioFromInnerTubeClient(
                    videoId = videoId,
                    targetKbps = quality.bitrateKbps,
                    isLive = isLive,
                    spec = spec,
                    cookieHeader = activeCookies,
                    steps = steps
                )
                tryAddVerified(cand)
            }
        }

        val attempt = StreamResolutionAttempt(
            operation = "DOWNLOAD_AUDIO",
            videoId = videoId,
            trackTitle = track.title,
            isLoggedIn = isLoggedIn,
            succeeded = candidates.isNotEmpty(),
            summary = if (candidates.isNotEmpty()) {
                "Resolved ${candidates.size} downloadable audio stream(s) via ${candidates.first().clientName}"
            } else {
                "No playable audio stream found"
            },
            steps = steps.toList()
        )
        AppDiagnosticLogger.recordStreamAttempt(attempt)
        lastExtractionDiagnostic = if (candidates.isNotEmpty()) attempt.summary else attempt.toShortBannerReason()

        if (candidates.isNotEmpty()) {
            putCachedCandidateList(cacheKey, candidates)
        }
        candidates
    }

    /**
     * Unified Progressive MP4 Download Candidates Resolver (Part 3.1):
     * Uses NewPipeExtractor v0.26.5 first, then the 5 InnerTube clients sequentially.
     */
    suspend fun collectVideoDownloadStreamCandidatesAsync(
        track: TrackEntity,
        targetHeight: Int = 720,
        forceRefresh: Boolean = false,
        excludedUrls: Set<String> = emptySet(),
        excludedClients: Set<String> = emptySet()
    ): List<ExtractedAudioStream> = withContext(Dispatchers.IO) {
        val videoId = extractCleanVideoId(track)
        if (videoId.length != 11) return@withContext emptyList()

        val cacheKey = "dl_video_${videoId}_${targetHeight}"
        if (forceRefresh) {
            invalidateAllCachedStreamsForVideo(videoId)
        } else {
            val cachedList = getCachedCandidateList(cacheKey)
                ?.filterNot { it.streamUrl in excludedUrls || it.clientName in excludedClients }
            if (!cachedList.isNullOrEmpty()) {
                return@withContext cachedList
            }
        }

        val activeCookies = YouTubeAuthSessionManager.syncFromSystemCookieManager()
        val isLoggedIn = YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(activeCookies)
        val steps = mutableListOf<ResolutionStepDiagnostic>()
        val candidates = mutableListOf<ExtractedAudioStream>()
        val seenUrls = HashSet<String>(excludedUrls)

        fun tryAddMuxed(list: List<ExtractedAudioStream>) {
            for (stream in list) {
                if (!stream.companionAudioStreamUrl.isNullOrBlank()) continue
                if (stream.streamUrl.isBlank() || stream.clientName in excludedClients) continue
                if (stream.mimeType.contains("mpegURL", ignoreCase = true) ||
                    stream.streamUrl.contains(".m3u8", ignoreCase = true)
                ) continue
                if (!seenUrls.add(stream.streamUrl)) continue
                val probe = probeStreamUrlRange1Byte(stream)
                if (steps.isNotEmpty()) {
                    steps[steps.lastIndex] = steps[steps.lastIndex].copy(probeHttpCode = probe.httpCode)
                }
                if (probe.isPlayable) {
                    val withLen = if (probe.contentLength > 0L && stream.contentLength <= 0L) {
                        stream.copy(contentLength = probe.contentLength)
                    } else stream
                    candidates.add(withLen)
                    break
                }
            }
        }

        // 1. NewPipeExtractor v0.26.5 first
        tryAddMuxed(
            extractVideoCandidatesViaNewPipeStreamInfo(
                videoId = videoId,
                targetHeight = targetHeight,
                allowDashMerge = false,
                steps = steps
            )
        )

        // 2. Direct InnerTube clients sequentially
        if (candidates.size < 2) {
            for (spec in INNERTUBE_PLAYER_CLIENTS) {
                if (candidates.size >= 2) break
                tryAddMuxed(
                    extractVideoCandidatesFromInnerTubeClient(
                        videoId = videoId,
                        targetHeight = targetHeight,
                        spec = spec,
                        cookieHeader = activeCookies,
                        allowDashMerge = false,
                        steps = steps
                    )
                )
            }
        }

        val attempt = StreamResolutionAttempt(
            operation = "DOWNLOAD_VIDEO",
            videoId = videoId,
            trackTitle = track.title,
            isLoggedIn = isLoggedIn,
            succeeded = candidates.isNotEmpty(),
            summary = if (candidates.isNotEmpty()) {
                "Resolved ${candidates.size} progressive MP4 stream(s) via ${candidates.first().clientName}"
            } else {
                "No progressive MP4 stream found"
            },
            steps = steps.toList()
        )
        AppDiagnosticLogger.recordStreamAttempt(attempt)
        lastExtractionDiagnostic = if (candidates.isNotEmpty()) attempt.summary else attempt.toShortBannerReason()

        if (candidates.isNotEmpty()) {
            putCachedCandidateList(cacheKey, candidates)
        }
        candidates
    }

    data class DashDualStreamCandidate(
        val videoStream: ExtractedAudioStream,
        val audioStream: ExtractedAudioStream,
        val resolvedHeight: Int
    )

    suspend fun extractDashDualMp4StreamsAsync(
        track: TrackEntity,
        targetHeight: Int
    ): DashDualStreamCandidate? = collectDashDualMp4CandidatesAsync(track, targetHeight).firstOrNull()

    /**
     * Unified DASH Dual Stream (Video H.264 + Audio AAC) Resolver for MP4 MediaMuxer downloads (Part 3.1 & 3.4):
     * Uses NewPipeExtractor v0.26.5 first, then the 5 InnerTube clients sequentially.
     */
    suspend fun collectDashDualMp4CandidatesAsync(
        track: TrackEntity,
        targetHeight: Int,
        forceRefresh: Boolean = false,
        excludedUrls: Set<String> = emptySet(),
        excludedClients: Set<String> = emptySet()
    ): List<DashDualStreamCandidate> = withContext(Dispatchers.IO) {
        val videoId = extractCleanVideoId(track)
        if (videoId.length != 11) return@withContext emptyList()
        if (forceRefresh) {
            invalidateAllCachedStreamsForVideo(videoId)
        }

        val activeCookies = YouTubeAuthSessionManager.syncFromSystemCookieManager()
        val isLoggedIn = YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(activeCookies)
        val steps = mutableListOf<ResolutionStepDiagnostic>()
        val candidates = mutableListOf<DashDualStreamCandidate>()
        val seenVideoUrls = HashSet<String>(excludedUrls)

        fun tryAddDash(candidate: DashDualStreamCandidate?) {
            if (candidate == null) return
            if (candidate.videoStream.clientName in excludedClients ||
                candidate.audioStream.clientName in excludedClients
            ) return
            if (candidate.audioStream.streamUrl in excludedUrls) return
            if (!seenVideoUrls.add(candidate.videoStream.streamUrl)) return
            val probeV = probeStreamUrlRange1Byte(candidate.videoStream)
            val probeA = if (probeV.isPlayable) probeStreamUrlRange1Byte(candidate.audioStream) else null
            val probeCode = if (!probeV.isPlayable) probeV.httpCode else (probeA?.httpCode ?: -1)
            if (steps.isNotEmpty()) {
                steps[steps.lastIndex] = steps[steps.lastIndex].copy(probeHttpCode = probeCode)
            }
            if (probeV.isPlayable && probeA?.isPlayable == true) {
                candidates.add(
                    candidate.copy(
                        videoStream = if (probeV.contentLength > 0L) {
                            candidate.videoStream.copy(contentLength = probeV.contentLength)
                        } else candidate.videoStream,
                        audioStream = if (probeA.contentLength > 0L) {
                            candidate.audioStream.copy(contentLength = probeA.contentLength)
                        } else candidate.audioStream
                    )
                )
            }
        }

        // 1. NewPipeExtractor v0.26.5 first
        tryAddDash(extractDashDualViaNewPipeStreamInfo(videoId, targetHeight, steps))

        // 2. Direct InnerTube clients sequentially
        if (candidates.size < 2) {
            for (spec in INNERTUBE_PLAYER_CLIENTS) {
                if (candidates.size >= 2) break
                tryAddDash(
                    extractDashDualFromInnerTubeClient(
                        videoId = videoId,
                        targetHeight = targetHeight,
                        spec = spec,
                        cookieHeader = activeCookies,
                        steps = steps
                    )
                )
            }
        }

        val attempt = StreamResolutionAttempt(
            operation = "DOWNLOAD_DASH",
            videoId = videoId,
            trackTitle = track.title,
            isLoggedIn = isLoggedIn,
            succeeded = candidates.isNotEmpty(),
            summary = if (candidates.isNotEmpty()) {
                "Resolved ${candidates.size} DASH MP4 pair(s) (${candidates.first().resolvedHeight}p)"
            } else {
                "No DASH H.264+AAC pair found"
            },
            steps = steps.toList()
        )
        AppDiagnosticLogger.recordStreamAttempt(attempt)
        if (candidates.isEmpty()) {
            lastExtractionDiagnostic = attempt.toShortBannerReason()
        }
        candidates
    }

    /**
     * Step 1 Audio Extractor via NewPipeExtractor v0.27.1 `StreamInfo.getInfo(...)`.
     */
    private fun extractAudioViaNewPipeStreamInfo(
        videoId: String,
        targetKbps: Int,
        isLive: Boolean,
        steps: MutableList<ResolutionStepDiagnostic>
    ): ExtractedAudioStream? {
        return try {
            ensureNewPipeInitialized(httpClient)?.let { initErr ->
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = YouTubeClientConfig.NEWPIPE_VERSION_LABEL,
                        playabilityStatus = "INIT_FAILED",
                        urlReturned = false,
                        detail = initErr
                    )
                )
                return null
            }
            val watchUrl = "https://www.youtube.com/watch?v=$videoId"
            val streamInfo = org.schabi.newpipe.extractor.stream.StreamInfo.getInfo(
                ServiceList.YouTube,
                watchUrl
            )
            if (isLive || streamInfo.streamType == StreamType.LIVE_STREAM ||
                streamInfo.streamType == StreamType.AUDIO_LIVE_STREAM
            ) {
                val hlsUrl = streamInfo.hlsUrl?.takeIf { it.startsWith("http") }
                if (!hlsUrl.isNullOrBlank()) {
                    steps.add(
                        ResolutionStepDiagnostic(
                            clientName = YouTubeClientConfig.NEWPIPE_VERSION_LABEL,
                            httpCode = 200,
                            playabilityStatus = "OK",
                            urlReturned = true,
                            detail = "HLS live stream"
                        )
                    )
                    return ExtractedAudioStream(
                        streamUrl = hlsUrl,
                        userAgent = resolveMatchedUserAgentForStreamUrl(hlsUrl, DEFAULT_STREAM_USER_AGENT),
                        referer = "https://www.youtube.com/",
                        origin = "https://www.youtube.com",
                        mimeType = "application/x-mpegURL",
                        clientName = "NewPipe-HLS"
                    )
                }
            }

            val audioStreams = streamInfo.audioStreams.orEmpty()
                .filter { !it.content.isNullOrBlank() && it.content.startsWith("http") }
                .sortedBy { s ->
                    val avgKbps = s.averageBitrate.takeIf { it > 0 } ?: 128
                    val mime = s.format?.mimeType.orEmpty().lowercase()
                    val isOpus = mime.contains("webm") || mime.contains("opus")
                    val isMp4 = mime.contains("mp4") || mime.contains("m4a")
                    val containerBonus = if (targetKbps <= 96) {
                        when {
                            isOpus && avgKbps in 40..96 -> -18
                            isOpus -> 0
                            isMp4 -> 18
                            else -> 28
                        }
                    } else {
                        if (isMp4) 0 else 20
                    }
                    kotlin.math.abs(avgKbps - targetKbps) + containerBonus
                }

            val best = audioStreams.firstOrNull()
            if (best != null) {
                val cleanUrl = sanitizeAudioStreamUrl(best.content)
                val mime = best.format?.mimeType ?: extractMimeFromUrl(cleanUrl)
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = YouTubeClientConfig.NEWPIPE_VERSION_LABEL,
                        httpCode = 200,
                        playabilityStatus = "OK",
                        urlReturned = true,
                        detail = "$mime ${best.averageBitrate}kbps"
                    )
                )
                val isMobileUrl = isMobileClientStreamUrl(cleanUrl)
                return ExtractedAudioStream(
                    streamUrl = cleanUrl,
                    userAgent = resolveMatchedUserAgentForStreamUrl(cleanUrl, ANDROID_STREAM_USER_AGENT),
                    referer = if (isMobileUrl) "" else "https://www.youtube.com/",
                    origin = if (isMobileUrl) "" else "https://www.youtube.com",
                    mimeType = mime,
                    contentLength = extractClenFromStreamUrl(cleanUrl),
                    clientName = YouTubeClientConfig.NEWPIPE_CLIENT_TAG
                )
            }

            val hlsFallback = streamInfo.hlsUrl?.takeIf { it.startsWith("http") }
            if (!hlsFallback.isNullOrBlank()) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = YouTubeClientConfig.NEWPIPE_VERSION_LABEL,
                        httpCode = 200,
                        playabilityStatus = "OK",
                        urlReturned = true,
                        detail = "HLS fallback"
                    )
                )
                return ExtractedAudioStream(
                    streamUrl = hlsFallback,
                    userAgent = resolveMatchedUserAgentForStreamUrl(hlsFallback, DEFAULT_STREAM_USER_AGENT),
                    referer = "https://www.youtube.com/",
                    origin = "https://www.youtube.com",
                    mimeType = "application/x-mpegURL",
                    clientName = "NewPipe-HLS"
                )
            }

            steps.add(
                ResolutionStepDiagnostic(
                    clientName = YouTubeClientConfig.NEWPIPE_VERSION_LABEL,
                    httpCode = 200,
                    playabilityStatus = "NO_AUDIO_STREAMS",
                    urlReturned = false,
                    detail = "0 audioStreams returned"
                )
            )
            null
        } catch (e: Exception) {
            steps.add(
                ResolutionStepDiagnostic(
                    clientName = YouTubeClientConfig.NEWPIPE_VERSION_LABEL,
                    urlReturned = false,
                    detail = "${e.javaClass.simpleName}: ${e.message?.take(85).orEmpty()}"
                )
            )
            null
        }
    }

    /**
     * Step 1 Video Extractor via NewPipeExtractor v0.27.1 `StreamInfo.getInfo(...)`.
     * Returns prioritized candidates: 720p muxed -> DASH H.264+AAC (when allowDashMerge=true) -> 360p muxed.
     */
    private fun extractVideoCandidatesViaNewPipeStreamInfo(
        videoId: String,
        targetHeight: Int,
        allowDashMerge: Boolean,
        steps: MutableList<ResolutionStepDiagnostic>
    ): List<ExtractedAudioStream> {
        return try {
            ensureNewPipeInitialized(httpClient)?.let { initErr ->
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = YouTubeClientConfig.NEWPIPE_VERSION_LABEL,
                        playabilityStatus = "INIT_FAILED",
                        urlReturned = false,
                        detail = initErr
                    )
                )
                return emptyList()
            }
            val watchUrl = "https://www.youtube.com/watch?v=$videoId"
            val streamInfo = org.schabi.newpipe.extractor.stream.StreamInfo.getInfo(
                ServiceList.YouTube,
                watchUrl
            )
            val results = mutableListOf<ExtractedAudioStream>()

            val muxedStreams = streamInfo.videoStreams.orEmpty()
                .filter { !it.isVideoOnly && !it.content.isNullOrBlank() && it.content.startsWith("http") }
                .sortedBy { s ->
                    val h = s.getResolution().filter { it.isDigit() }.toIntOrNull() ?: 360
                    val mp4Bonus = if (s.format?.mimeType?.contains("mp4", true) == true) 0 else 100
                    kotlin.math.abs(h - targetHeight) + mp4Bonus
                }

            val bestMuxed = muxedStreams.firstOrNull()
            val bestMuxedHeight = bestMuxed?.getResolution()?.filter { it.isDigit() }?.toIntOrNull() ?: 0

            // If we have >= 720p progressive muxed MP4, put it first
            if (bestMuxed != null && bestMuxedHeight >= 720) {
                val cleanUrl = sanitizeAudioStreamUrl(bestMuxed.content)
                val isMobileUrl = isMobileClientStreamUrl(cleanUrl)
                results.add(
                    ExtractedAudioStream(
                        streamUrl = cleanUrl,
                        userAgent = resolveMatchedUserAgentForStreamUrl(cleanUrl, ANDROID_STREAM_USER_AGENT),
                        referer = if (isMobileUrl) "" else "https://www.youtube.com/",
                        origin = if (isMobileUrl) "" else "https://www.youtube.com",
                        mimeType = bestMuxed.format?.mimeType ?: "video/mp4",
                        contentLength = extractClenFromStreamUrl(cleanUrl),
                        clientName = "NewPipe-MP4-${bestMuxedHeight}p"
                    )
                )
            }

            // If DASH merge is allowed (MP4 playback / Shorts), add best H.264 video + AAC audio pair
            if (allowDashMerge) {
                val vOnly = streamInfo.videoOnlyStreams.orEmpty()
                    .filter {
                        val codec = it.codec.orEmpty().lowercase()
                        !it.content.isNullOrBlank() &&
                            it.content.startsWith("http") &&
                            it.format?.mimeType?.contains("mp4", true) == true &&
                            (codec.isEmpty() || codec.contains("avc1") || codec.contains("h264")) &&
                            !codec.contains("vp9") &&
                            !codec.contains("av01")
                    }
                    .sortedBy { s ->
                        val h = s.getResolution().filter { it.isDigit() }.toIntOrNull() ?: 720
                        kotlin.math.abs(h - targetHeight)
                    }
                    .firstOrNull()
                val aOnly = streamInfo.audioStreams.orEmpty()
                    .filter {
                        val codec = it.codec.orEmpty().lowercase()
                        !it.content.isNullOrBlank() &&
                            it.content.startsWith("http") &&
                            it.format?.mimeType?.contains("mp4", true) == true &&
                            (codec.isEmpty() || codec.contains("mp4a") || codec.contains("aac"))
                    }
                    .sortedByDescending { it.averageBitrate }
                    .firstOrNull()
                    ?: streamInfo.audioStreams.orEmpty()
                        .firstOrNull { !it.content.isNullOrBlank() && it.content.startsWith("http") }

                if (vOnly != null && aOnly != null) {
                    val cleanV = sanitizeAudioStreamUrl(vOnly.content)
                    val cleanA = sanitizeAudioStreamUrl(aOnly.content)
                    val isMobileUrl = isMobileClientStreamUrl(cleanV)
                    val h = vOnly.getResolution().filter { it.isDigit() }.toIntOrNull() ?: targetHeight
                    results.add(
                        ExtractedAudioStream(
                            streamUrl = cleanV,
                            userAgent = resolveMatchedUserAgentForStreamUrl(cleanV, ANDROID_STREAM_USER_AGENT),
                            referer = if (isMobileUrl) "" else "https://www.youtube.com/",
                            origin = if (isMobileUrl) "" else "https://www.youtube.com",
                            mimeType = vOnly.format?.mimeType ?: "video/mp4",
                            contentLength = extractClenFromStreamUrl(cleanV),
                            clientName = "NewPipe-DASH-${h}p",
                            companionAudioStreamUrl = cleanA,
                            companionAudioMimeType = aOnly.format?.mimeType ?: "audio/mp4"
                        )
                    )
                }
            }

            // Add progressive muxed fallback (e.g. 360p)
            if (bestMuxed != null && bestMuxedHeight < 720) {
                val cleanUrl = sanitizeAudioStreamUrl(bestMuxed.content)
                val isMobileUrl = isMobileClientStreamUrl(cleanUrl)
                results.add(
                    ExtractedAudioStream(
                        streamUrl = cleanUrl,
                        userAgent = resolveMatchedUserAgentForStreamUrl(cleanUrl, ANDROID_STREAM_USER_AGENT),
                        referer = if (isMobileUrl) "" else "https://www.youtube.com/",
                        origin = if (isMobileUrl) "" else "https://www.youtube.com",
                        mimeType = bestMuxed.format?.mimeType ?: "video/mp4",
                        contentLength = extractClenFromStreamUrl(cleanUrl),
                        clientName = "NewPipe-MP4-${bestMuxedHeight.coerceAtLeast(360)}p"
                    )
                )
            }

            // HLS fallback (works on VOD and Live when adaptive/muxed streams fail)
            val hlsFallback = streamInfo.hlsUrl?.takeIf { it.startsWith("http") }
            if (!hlsFallback.isNullOrBlank()) {
                val isMobileUrl = isMobileClientStreamUrl(hlsFallback)
                results.add(
                    ExtractedAudioStream(
                        streamUrl = hlsFallback,
                        userAgent = resolveMatchedUserAgentForStreamUrl(hlsFallback, DEFAULT_STREAM_USER_AGENT),
                        referer = if (isMobileUrl) "" else "https://www.youtube.com/",
                        origin = if (isMobileUrl) "" else "https://www.youtube.com",
                        mimeType = "application/x-mpegURL",
                        clientName = "NewPipe-HLS-Video"
                    )
                )
            }

            if (results.isNotEmpty()) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = YouTubeClientConfig.NEWPIPE_VERSION_LABEL,
                        httpCode = 200,
                        playabilityStatus = "OK",
                        urlReturned = true,
                        detail = "${results.size} video candidate(s) (${results.first().clientName})"
                    )
                )
            } else {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = YouTubeClientConfig.NEWPIPE_VERSION_LABEL,
                        httpCode = 200,
                        playabilityStatus = "NO_VIDEO_STREAMS",
                        urlReturned = false,
                        detail = "0 playable video streams"
                    )
                )
            }
            results
        } catch (e: Exception) {
            steps.add(
                ResolutionStepDiagnostic(
                    clientName = YouTubeClientConfig.NEWPIPE_VERSION_LABEL,
                    urlReturned = false,
                    detail = "${e.javaClass.simpleName}: ${e.message?.take(85).orEmpty()}"
                )
            )
            emptyList()
        }
    }

    private fun extractDashDualViaNewPipeStreamInfo(
        videoId: String,
        targetHeight: Int,
        steps: MutableList<ResolutionStepDiagnostic>
    ): DashDualStreamCandidate? {
        return try {
            ensureNewPipeInitialized(httpClient)?.let { initErr ->
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = "${YouTubeClientConfig.NEWPIPE_VERSION_LABEL} (DASH)",
                        playabilityStatus = "INIT_FAILED",
                        urlReturned = false,
                        detail = initErr
                    )
                )
                return null
            }
            val streamInfo = org.schabi.newpipe.extractor.stream.StreamInfo.getInfo(
                ServiceList.YouTube,
                "https://www.youtube.com/watch?v=$videoId"
            )
            val vStreams = streamInfo.videoOnlyStreams.orEmpty()
                .filter {
                    val codec = it.codec.orEmpty().lowercase()
                    !it.content.isNullOrBlank() &&
                        it.content.startsWith("http") &&
                        it.format?.mimeType?.contains("mp4", ignoreCase = true) == true &&
                        (codec.isEmpty() || codec.contains("avc1") || codec.contains("h264")) &&
                        !codec.contains("vp9") &&
                        !codec.contains("av01")
                }
                .sortedBy { s ->
                    val h = s.getResolution().filter { it.isDigit() }.toIntOrNull() ?: 720
                    kotlin.math.abs(h - targetHeight)
                }
            val aStreams = streamInfo.audioStreams.orEmpty()
                .filter {
                    val codec = it.codec.orEmpty().lowercase()
                    !it.content.isNullOrBlank() &&
                        it.content.startsWith("http") &&
                        it.format?.mimeType?.contains("mp4", ignoreCase = true) == true &&
                        (codec.isEmpty() || codec.contains("mp4a") || codec.contains("aac")) &&
                        !codec.contains("opus")
                }
                .sortedByDescending { it.averageBitrate }

            val bestV = vStreams.firstOrNull()
            val bestA = aStreams.firstOrNull()
            if (bestV == null || bestA == null) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = "${YouTubeClientConfig.NEWPIPE_VERSION_LABEL} (DASH)",
                        httpCode = 200,
                        playabilityStatus = "NO_DASH_PAIR",
                        urlReturned = false,
                        detail = "v=${vStreams.size}, a=${aStreams.size}"
                    )
                )
                return null
            }
            val cleanV = sanitizeAudioStreamUrl(bestV.content)
            val cleanA = sanitizeAudioStreamUrl(bestA.content)
            val resolvedH = bestV.getResolution().filter { it.isDigit() }.toIntOrNull() ?: targetHeight
            steps.add(
                ResolutionStepDiagnostic(
                    clientName = "${YouTubeClientConfig.NEWPIPE_VERSION_LABEL} (DASH)",
                    httpCode = 200,
                    playabilityStatus = "OK",
                    urlReturned = true,
                    detail = "H.264 ${resolvedH}p + AAC ${bestA.averageBitrate}kbps"
                )
            )
            val isMobileV = isMobileClientStreamUrl(cleanV)
            val isMobileA = isMobileClientStreamUrl(cleanA)
            DashDualStreamCandidate(
                videoStream = ExtractedAudioStream(
                    streamUrl = cleanV,
                    userAgent = resolveMatchedUserAgentForStreamUrl(cleanV, ANDROID_STREAM_USER_AGENT),
                    referer = if (isMobileV) "" else "https://www.youtube.com/",
                    origin = if (isMobileV) "" else "https://www.youtube.com",
                    mimeType = "video/mp4; codecs=\"avc1\"",
                    contentLength = extractClenFromStreamUrl(cleanV),
                    clientName = "NewPipe-DASH-V"
                ),
                audioStream = ExtractedAudioStream(
                    streamUrl = cleanA,
                    userAgent = resolveMatchedUserAgentForStreamUrl(cleanA, ANDROID_STREAM_USER_AGENT),
                    referer = if (isMobileA) "" else "https://www.youtube.com/",
                    origin = if (isMobileA) "" else "https://www.youtube.com",
                    mimeType = "audio/mp4; codecs=\"mp4a\"",
                    contentLength = extractClenFromStreamUrl(cleanA),
                    clientName = "NewPipe-DASH-A"
                ),
                resolvedHeight = resolvedH
            )
        } catch (e: Exception) {
            steps.add(
                ResolutionStepDiagnostic(
                    clientName = "${YouTubeClientConfig.NEWPIPE_VERSION_LABEL} (DASH)",
                    urlReturned = false,
                    detail = "${e.javaClass.simpleName}: ${e.message?.take(85).orEmpty()}"
                )
            )
            null
        }
    }

    /**
     * Step 2 Audio Extractor for one InnerTube client (`ANDROID_VR`, `IOS`, `TVHTML5_SIMPLY_EMBEDDED_PLAYER`,
     * `WEB_EMBEDDED_PLAYER`, `MWEB`). Records full playabilityStatus/reason/HTTP code into [steps].
     */
    private fun extractSingleAudioFromInnerTubeClient(
        videoId: String,
        targetKbps: Int,
        isLive: Boolean,
        spec: InnerTubeClientSpec,
        cookieHeader: String,
        steps: MutableList<ResolutionStepDiagnostic>
    ): ExtractedAudioStream? {
        val label = "${spec.clientName} (${spec.clientNameNumber})"
        return try {
            val (httpCode, root, sapisidHash) = executeInnerTubePlayerRequest(videoId, spec, cookieHeader)
            val (playStatus, playReason) = parsePlayabilityStatus(root)
            if (httpCode !in 200..299 || root == null) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus,
                        playabilityReason = playReason,
                        urlReturned = false,
                        detail = "InnerTube HTTP $httpCode"
                    )
                )
                return null
            }

            if (playStatus.equals("AGE_CHECK_REQUIRED", ignoreCase = true) ||
                ContentSafetyFilter.isBlockedText(playReason)
            ) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus ?: "AGE_RESTRICTED",
                        playabilityReason = playReason,
                        urlReturned = false,
                        detail = ContentSafetyFilter.NOT_FOUND_MESSAGE
                    )
                )
                return null
            }

            val useWebAuth = spec.acceptsWebAuth &&
                cookieHeader.isNotBlank() &&
                YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(cookieHeader)
            val origin = "https://www.youtube.com"
            val parsedTracking = parseAndCachePlaybackTracking(root, videoId, useWebAuth)
            val streamingData = root.optJSONObject("streamingData")
            if (streamingData == null) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus ?: "NO_STREAMING_DATA",
                        playabilityReason = playReason,
                        urlReturned = false,
                        detail = "streamingData missing"
                    )
                )
                return null
            }

            val hlsManifestUrl = streamingData.optString("hlsManifestUrl", "")
            if (isLive && hlsManifestUrl.startsWith("http")) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus ?: "OK",
                        playabilityReason = playReason,
                        urlReturned = true,
                        detail = "HLS live"
                    )
                )
                val isMobileHls = !spec.acceptsWebAuth || isMobileClientStreamUrl(hlsManifestUrl)
                return ExtractedAudioStream(
                    streamUrl = hlsManifestUrl,
                    userAgent = resolveMatchedUserAgentForStreamUrl(hlsManifestUrl, spec.userAgent),
                    referer = if (isMobileHls) "" else "$origin/",
                    origin = if (isMobileHls) "" else origin,
                    mimeType = "application/x-mpegURL",
                    clientName = "InnerTube-${spec.clientName}-HLS",
                    cookieHeader = if (useWebAuth && !isMobileHls) cookieHeader else "",
                    authorizationHeader = null,
                    playbackTracking = parsedTracking
                )
            }

            val formats = streamingData.optJSONArray("adaptiveFormats")
            var bestUrl: String? = null
            var bestMime = "audio/mp4"
            var bestClen = -1L
            var bestScore = Int.MAX_VALUE
            var sawCipherOnly = false

            if (formats != null) {
                for (i in 0 until formats.length()) {
                    val item = formats.optJSONObject(i) ?: continue
                    if (item.optString("type", "").equals("FORMAT_STREAM_TYPE_OTF", ignoreCase = true)) continue
                    val mime = item.optString("mimeType", "")
                    if (!mime.startsWith("audio/")) continue
                    val (resolvedUrl, wasCipher) = resolveFormatUrl(
                        videoId = videoId,
                        formatObj = item,
                        applyThrottlingDeobf = spec.acceptsWebAuth
                    )
                    if (wasCipher && resolvedUrl.isNullOrBlank()) {
                        sawCipherOnly = true
                        continue
                    }
                    if (resolvedUrl.isNullOrBlank()) continue
                    val bitrateKbps = (item.optInt("bitrate", 128_000) / 1000).coerceAtLeast(32)
                    val lowerMime = mime.lowercase()
                    val isOpus = lowerMime.startsWith("audio/webm") || lowerMime.contains("opus")
                    val containerBonus = if (targetKbps <= 96) {
                        when {
                            isOpus && bitrateKbps in 40..96 -> -20
                            isOpus -> 0
                            lowerMime.startsWith("audio/mp4") -> 20
                            else -> 30
                        }
                    } else {
                        if (lowerMime.startsWith("audio/mp4")) 0 else 25
                    }
                    val audioTrackObj = item.optJSONObject("audioTrack")
                    val audioTrackPenalty = if (audioTrackObj != null) {
                        val isDefault = audioTrackObj.optBoolean("audioIsDefault", true)
                        val trackName = audioTrackObj.optString("displayName", "").lowercase()
                        val trackId = audioTrackObj.optString("id", "").lowercase()
                        when {
                            trackName.contains("descriptive") || trackName.contains("commentary") || trackId.contains(".2") -> 10_000
                            !isDefault -> 2_000
                            else -> 0
                        }
                    } else {
                        0
                    }
                    val score = kotlin.math.abs(bitrateKbps - targetKbps) + containerBonus + audioTrackPenalty
                    if (score < bestScore) {
                        bestScore = score
                        bestUrl = resolvedUrl
                        bestMime = mime.substringBefore(";").ifBlank { "audio/mp4" }
                        bestClen = item.optString("contentLength", "-1").toLongOrNull()
                            ?: extractClenFromStreamUrl(resolvedUrl)
                    }
                }
            }

            if (bestUrl.isNullOrBlank()) {
                val progFormats = streamingData.optJSONArray("formats")
                if (progFormats != null) {
                    for (i in 0 until progFormats.length()) {
                        val item = progFormats.optJSONObject(i) ?: continue
                        val (resolvedUrl, wasCipher) = resolveFormatUrl(
                            videoId = videoId,
                            formatObj = item,
                            applyThrottlingDeobf = spec.acceptsWebAuth
                        )
                        if (wasCipher && resolvedUrl.isNullOrBlank()) {
                            sawCipherOnly = true
                            continue
                        }
                        if (resolvedUrl.isNullOrBlank()) continue
                        val mime = item.optString("mimeType", "video/mp4")
                        bestUrl = resolvedUrl
                        bestMime = mime.substringBefore(";").ifBlank { "video/mp4" }
                        bestClen = item.optString("contentLength", "-1").toLongOrNull()
                            ?: extractClenFromStreamUrl(resolvedUrl)
                        break
                    }
                }
            }

            if (!bestUrl.isNullOrBlank()) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus ?: "OK",
                        playabilityReason = playReason,
                        urlReturned = true,
                        detail = bestMime
                    )
                )
                val isMobileStream = !spec.acceptsWebAuth || isMobileClientStreamUrl(bestUrl)
                return ExtractedAudioStream(
                    streamUrl = bestUrl,
                    userAgent = resolveMatchedUserAgentForStreamUrl(bestUrl, spec.userAgent),
                    referer = if (isMobileStream) "" else "$origin/",
                    origin = if (isMobileStream) "" else origin,
                    mimeType = bestMime,
                    contentLength = bestClen,
                    clientName = "InnerTube-${spec.clientName}",
                    cookieHeader = if (useWebAuth && !isMobileStream) cookieHeader else "",
                    authorizationHeader = null,
                    playbackTracking = parsedTracking
                )
            }

            if (hlsManifestUrl.startsWith("http")) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus ?: "OK",
                        playabilityReason = playReason,
                        urlReturned = true,
                        detail = "HLS VOD fallback"
                    )
                )
                val isMobileHls = !spec.acceptsWebAuth || isMobileClientStreamUrl(hlsManifestUrl)
                return ExtractedAudioStream(
                    streamUrl = hlsManifestUrl,
                    userAgent = resolveMatchedUserAgentForStreamUrl(hlsManifestUrl, spec.userAgent),
                    referer = if (isMobileHls) "" else "$origin/",
                    origin = if (isMobileHls) "" else origin,
                    mimeType = "application/x-mpegURL",
                    clientName = "InnerTube-${spec.clientName}-HLS",
                    cookieHeader = if (useWebAuth && !isMobileHls) cookieHeader else "",
                    authorizationHeader = null,
                    playbackTracking = parsedTracking
                )
            }

            steps.add(
                ResolutionStepDiagnostic(
                    clientName = label,
                    httpCode = httpCode,
                    playabilityStatus = playStatus ?: "NO_FORMATS",
                    playabilityReason = playReason,
                    urlReturned = false,
                    detail = if (sawCipherOnly) "signatureCipher only (could not decipher)" else "No usable audio URL"
                )
            )
            null
        } catch (e: Exception) {
            steps.add(
                ResolutionStepDiagnostic(
                    clientName = label,
                    urlReturned = false,
                    detail = "${e.javaClass.simpleName}: ${e.message?.take(85).orEmpty()}"
                )
            )
            null
        }
    }

    /**
     * Step 2 Video Extractor for one InnerTube client (supports both progressive muxed MP4 and DASH H.264+AAC).
     */
    private fun extractVideoCandidatesFromInnerTubeClient(
        videoId: String,
        targetHeight: Int,
        spec: InnerTubeClientSpec,
        cookieHeader: String,
        allowDashMerge: Boolean,
        steps: MutableList<ResolutionStepDiagnostic>
    ): List<ExtractedAudioStream> {
        val label = "${spec.clientName} (${spec.clientNameNumber})"
        return try {
            val (httpCode, root, sapisidHash) = executeInnerTubePlayerRequest(videoId, spec, cookieHeader)
            val (playStatus, playReason) = parsePlayabilityStatus(root)
            if (httpCode !in 200..299 || root == null) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus,
                        playabilityReason = playReason,
                        urlReturned = false,
                        detail = "InnerTube HTTP $httpCode"
                    )
                )
                return emptyList()
            }

            val useWebAuth = spec.acceptsWebAuth &&
                cookieHeader.isNotBlank() &&
                YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(cookieHeader)
            val origin = "https://www.youtube.com"
            val parsedTracking = parseAndCachePlaybackTracking(root, videoId, useWebAuth)
            val streamingData = root.optJSONObject("streamingData")
            if (streamingData == null) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus ?: "NO_STREAMING_DATA",
                        playabilityReason = playReason,
                        urlReturned = false,
                        detail = "streamingData missing"
                    )
                )
                return emptyList()
            }

            val results = mutableListOf<ExtractedAudioStream>()
            var sawCipherOnly = false

            // Progressive muxed MP4
            var bestMuxedUrl: String? = null
            var bestMuxedClen = -1L
            var bestMuxedHeight = 0
            var bestMuxedDiff = Int.MAX_VALUE
            val progFormats = streamingData.optJSONArray("formats")
            if (progFormats != null) {
                for (i in 0 until progFormats.length()) {
                    val item = progFormats.optJSONObject(i) ?: continue
                    val mime = item.optString("mimeType", "")
                    if (!mime.startsWith("video/mp4")) continue
                    val (resolvedUrl, wasCipher) = resolveFormatUrl(
                        videoId = videoId,
                        formatObj = item,
                        applyThrottlingDeobf = spec.acceptsWebAuth
                    )
                    if (wasCipher && resolvedUrl.isNullOrBlank()) {
                        sawCipherOnly = true
                        continue
                    }
                    if (resolvedUrl.isNullOrBlank()) continue
                    val h = item.optInt("height", 360)
                    val diff = kotlin.math.abs(h - targetHeight)
                    if (diff < bestMuxedDiff) {
                        bestMuxedDiff = diff
                        bestMuxedHeight = h
                        bestMuxedUrl = resolvedUrl
                        bestMuxedClen = item.optString("contentLength", "-1").toLongOrNull()
                            ?: extractClenFromStreamUrl(resolvedUrl)
                    }
                }
            }

            if (!bestMuxedUrl.isNullOrBlank() && bestMuxedHeight >= 720) {
                val isMobileStream = !spec.acceptsWebAuth || isMobileClientStreamUrl(bestMuxedUrl)
                results.add(
                    ExtractedAudioStream(
                        streamUrl = bestMuxedUrl,
                        userAgent = resolveMatchedUserAgentForStreamUrl(bestMuxedUrl, spec.userAgent),
                        referer = if (isMobileStream) "" else "$origin/",
                        origin = if (isMobileStream) "" else origin,
                        mimeType = "video/mp4",
                        contentLength = bestMuxedClen,
                        clientName = "MP4-${spec.clientName}-${bestMuxedHeight}p",
                        cookieHeader = if (useWebAuth && !isMobileStream) cookieHeader else "",
                        authorizationHeader = null,
                        playbackTracking = parsedTracking
                    )
                )
            }

            // DASH video + audio merged via MergingMediaSource
            if (allowDashMerge) {
                val adaptive = streamingData.optJSONArray("adaptiveFormats")
                if (adaptive != null) {
                    var bestVUrl: String? = null
                    var bestVClen = -1L
                    var bestVHeight = 0
                    var bestVDiff = Int.MAX_VALUE
                    var bestVMime = "video/mp4"

                    var bestAUrl: String? = null
                    var bestABitrate = -1
                    var bestAMime = "audio/mp4"

                    for (i in 0 until adaptive.length()) {
                        val item = adaptive.optJSONObject(i) ?: continue
                        val mime = item.optString("mimeType", "")
                        val lower = mime.lowercase()
                        val (resolvedUrl, wasCipher) = resolveFormatUrl(
                            videoId = videoId,
                            formatObj = item,
                            applyThrottlingDeobf = spec.acceptsWebAuth
                        )
                        if (wasCipher && resolvedUrl.isNullOrBlank()) {
                            sawCipherOnly = true
                            continue
                        }
                        if (resolvedUrl.isNullOrBlank()) continue

                        val isH264 = lower.startsWith("video/mp4") &&
                            lower.contains("avc1") &&
                            !lower.contains("vp9") &&
                            !lower.contains("av01")
                        val isAac = lower.startsWith("audio/mp4") &&
                            lower.contains("mp4a") &&
                            !lower.contains("opus")
                        if (isH264) {
                            val h = item.optInt("height", 0)
                            if (h > 0) {
                                val diff = kotlin.math.abs(h - targetHeight)
                                if (diff < bestVDiff) {
                                    bestVDiff = diff
                                    bestVHeight = h
                                    bestVUrl = resolvedUrl
                                    bestVMime = mime.substringBefore(";").ifBlank { "video/mp4" }
                                    bestVClen = item.optString("contentLength", "-1").toLongOrNull()
                                        ?: extractClenFromStreamUrl(resolvedUrl)
                                }
                            }
                        } else if (isAac) {
                            val br = item.optInt("bitrate", 128_000)
                            if (br > bestABitrate) {
                                bestABitrate = br
                                bestAUrl = resolvedUrl
                                bestAMime = mime.substringBefore(";").ifBlank { "audio/mp4" }
                            }
                        }
                    }

                    if (!bestVUrl.isNullOrBlank() && !bestAUrl.isNullOrBlank()) {
                        val isMobileStream = !spec.acceptsWebAuth || isMobileClientStreamUrl(bestVUrl)
                        results.add(
                            ExtractedAudioStream(
                                streamUrl = bestVUrl,
                                userAgent = resolveMatchedUserAgentForStreamUrl(bestVUrl, spec.userAgent),
                                referer = if (isMobileStream) "" else "$origin/",
                                origin = if (isMobileStream) "" else origin,
                                mimeType = bestVMime,
                                contentLength = bestVClen,
                                clientName = "DASH-${spec.clientName}-${bestVHeight}p",
                                cookieHeader = if (useWebAuth && !isMobileStream) cookieHeader else "",
                                authorizationHeader = null,
                                playbackTracking = parsedTracking,
                                companionAudioStreamUrl = bestAUrl,
                                companionAudioMimeType = bestAMime
                            )
                        )
                    }
                }
            }

            if (!bestMuxedUrl.isNullOrBlank() && bestMuxedHeight < 720) {
                val isMobileStream = !spec.acceptsWebAuth || isMobileClientStreamUrl(bestMuxedUrl)
                results.add(
                    ExtractedAudioStream(
                        streamUrl = bestMuxedUrl,
                        userAgent = resolveMatchedUserAgentForStreamUrl(bestMuxedUrl, spec.userAgent),
                        referer = if (isMobileStream) "" else "$origin/",
                        origin = if (isMobileStream) "" else origin,
                        mimeType = "video/mp4",
                        contentLength = bestMuxedClen,
                        clientName = "MP4-${spec.clientName}-${bestMuxedHeight.coerceAtLeast(360)}p",
                        cookieHeader = if (useWebAuth && !isMobileStream) cookieHeader else "",
                        authorizationHeader = null,
                        playbackTracking = parsedTracking
                    )
                )
            }

            val hlsVideoUrl = streamingData.optString("hlsManifestUrl", "")
            if (hlsVideoUrl.startsWith("http")) {
                val isMobileHls = !spec.acceptsWebAuth || isMobileClientStreamUrl(hlsVideoUrl)
                results.add(
                    ExtractedAudioStream(
                        streamUrl = hlsVideoUrl,
                        userAgent = resolveMatchedUserAgentForStreamUrl(hlsVideoUrl, spec.userAgent),
                        referer = if (isMobileHls) "" else "$origin/",
                        origin = if (isMobileHls) "" else origin,
                        mimeType = "application/x-mpegURL",
                        clientName = "HLS-${spec.clientName}",
                        cookieHeader = if (useWebAuth && !isMobileHls) cookieHeader else "",
                        authorizationHeader = null,
                        playbackTracking = parsedTracking
                    )
                )
            }

            if (results.isNotEmpty()) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus ?: "OK",
                        playabilityReason = playReason,
                        urlReturned = true,
                        detail = "${results.size} candidate(s) (${results.first().clientName})"
                    )
                )
            } else {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus ?: "NO_FORMATS",
                        playabilityReason = playReason,
                        urlReturned = false,
                        detail = if (sawCipherOnly) "signatureCipher only (could not decipher)" else "No usable video URL"
                    )
                )
            }
            results
        } catch (e: Exception) {
            steps.add(
                ResolutionStepDiagnostic(
                    clientName = label,
                    urlReturned = false,
                    detail = "${e.javaClass.simpleName}: ${e.message?.take(85).orEmpty()}"
                )
            )
            emptyList()
        }
    }

    private fun extractDashDualFromInnerTubeClient(
        videoId: String,
        targetHeight: Int,
        spec: InnerTubeClientSpec,
        cookieHeader: String,
        steps: MutableList<ResolutionStepDiagnostic>
    ): DashDualStreamCandidate? {
        val label = "${spec.clientName} (${spec.clientNameNumber}) DASH"
        return try {
            val (httpCode, root, sapisidHash) = executeInnerTubePlayerRequest(videoId, spec, cookieHeader)
            val (playStatus, playReason) = parsePlayabilityStatus(root)
            if (httpCode !in 200..299 || root == null) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus,
                        playabilityReason = playReason,
                        urlReturned = false,
                        detail = "InnerTube HTTP $httpCode"
                    )
                )
                return null
            }

            val useWebAuth = spec.acceptsWebAuth &&
                cookieHeader.isNotBlank() &&
                YouTubeAuthSessionManager.hasValidYouTubeAuthCookies(cookieHeader)
            val origin = "https://www.youtube.com"
            val parsedTracking = parseAndCachePlaybackTracking(root, videoId, useWebAuth)
            val adaptive = root.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
            if (adaptive == null) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus ?: "NO_ADAPTIVE",
                        playabilityReason = playReason,
                        urlReturned = false,
                        detail = "adaptiveFormats missing"
                    )
                )
                return null
            }

            var bestVideoUrl: String? = null
            var bestVideoClen = -1L
            var bestVideoHeight = 0
            var bestVideoDiff = Int.MAX_VALUE
            var bestVideoMime = "video/mp4; codecs=\"avc1\""

            var bestAudioUrl: String? = null
            var bestAudioClen = -1L
            var bestAudioBitrate = -1
            var bestAudioMime = "audio/mp4; codecs=\"mp4a\""
            var sawCipherOnly = false

            for (i in 0 until adaptive.length()) {
                val item = adaptive.optJSONObject(i) ?: continue
                val mime = item.optString("mimeType", "")
                val lowerMime = mime.lowercase()
                val (resolvedUrl, wasCipher) = resolveFormatUrl(
                    videoId = videoId,
                    formatObj = item,
                    applyThrottlingDeobf = spec.acceptsWebAuth
                )
                if (wasCipher && resolvedUrl.isNullOrBlank()) {
                    sawCipherOnly = true
                    continue
                }
                if (resolvedUrl.isNullOrBlank()) continue

                val isCompatibleH264 = lowerMime.startsWith("video/mp4") &&
                    lowerMime.contains("avc1") &&
                    !lowerMime.contains("vp9") &&
                    !lowerMime.contains("vp09") &&
                    !lowerMime.contains("av01")
                val isCompatibleAac = lowerMime.startsWith("audio/mp4") &&
                    lowerMime.contains("mp4a") &&
                    !lowerMime.contains("opus") &&
                    !lowerMime.contains("vorbis")

                if (isCompatibleH264) {
                    val h = item.optInt("height", 0)
                    if (h > 0) {
                        val diff = kotlin.math.abs(h - targetHeight)
                        if (diff < bestVideoDiff) {
                            bestVideoDiff = diff
                            bestVideoHeight = h
                            bestVideoMime = mime
                            bestVideoUrl = resolvedUrl
                            bestVideoClen = item.optString("contentLength", "-1").toLongOrNull()
                                ?: extractClenFromStreamUrl(resolvedUrl)
                        }
                    }
                } else if (isCompatibleAac) {
                    val br = item.optInt("bitrate", 128000)
                    if (br > bestAudioBitrate) {
                        bestAudioBitrate = br
                        bestAudioMime = mime
                        bestAudioUrl = resolvedUrl
                        bestAudioClen = item.optString("contentLength", "-1").toLongOrNull()
                            ?: extractClenFromStreamUrl(resolvedUrl)
                    }
                }
            }

            if (!bestVideoUrl.isNullOrBlank() && !bestAudioUrl.isNullOrBlank()) {
                steps.add(
                    ResolutionStepDiagnostic(
                        clientName = label,
                        httpCode = httpCode,
                        playabilityStatus = playStatus ?: "OK",
                        playabilityReason = playReason,
                        urlReturned = true,
                        detail = "H.264 ${bestVideoHeight}p + AAC"
                    )
                )
                val isMobileV = !spec.acceptsWebAuth || isMobileClientStreamUrl(bestVideoUrl)
                val isMobileA = !spec.acceptsWebAuth || isMobileClientStreamUrl(bestAudioUrl)
                return DashDualStreamCandidate(
                    videoStream = ExtractedAudioStream(
                        streamUrl = bestVideoUrl,
                        userAgent = resolveMatchedUserAgentForStreamUrl(bestVideoUrl, spec.userAgent),
                        referer = if (isMobileV) "" else "$origin/",
                        origin = if (isMobileV) "" else origin,
                        mimeType = bestVideoMime,
                        contentLength = bestVideoClen,
                        clientName = "DASH-V-${spec.clientName}",
                        cookieHeader = if (useWebAuth && !isMobileV) cookieHeader else "",
                        authorizationHeader = null,
                        playbackTracking = parsedTracking
                    ),
                    audioStream = ExtractedAudioStream(
                        streamUrl = bestAudioUrl,
                        userAgent = resolveMatchedUserAgentForStreamUrl(bestAudioUrl, spec.userAgent),
                        referer = if (isMobileA) "" else "$origin/",
                        origin = if (isMobileA) "" else origin,
                        mimeType = bestAudioMime,
                        contentLength = bestAudioClen,
                        clientName = "DASH-A-${spec.clientName}",
                        cookieHeader = if (useWebAuth && !isMobileA) cookieHeader else "",
                        authorizationHeader = null,
                        playbackTracking = parsedTracking
                    ),
                    resolvedHeight = bestVideoHeight
                )
            }

            steps.add(
                ResolutionStepDiagnostic(
                    clientName = label,
                    httpCode = httpCode,
                    playabilityStatus = playStatus ?: "NO_DASH_PAIR",
                    playabilityReason = playReason,
                    urlReturned = false,
                    detail = if (sawCipherOnly) "signatureCipher only" else "Missing H.264 or AAC track"
                )
            )
            null
        } catch (e: Exception) {
            steps.add(
                ResolutionStepDiagnostic(
                    clientName = label,
                    urlReturned = false,
                    detail = "${e.javaClass.simpleName}: ${e.message?.take(85).orEmpty()}"
                )
            )
            null
        }
    }

    /**
     * String-returning convenience wrapper for callers that only need the stream URL.
     */
    suspend fun extractAudioOnlyStreamUrlAsync(
        track: TrackEntity,
        quality: AudioQuality,
        forceRefresh: Boolean = false
    ): String? = extractAudioOnlyStreamAsync(track, quality, forceRefresh)?.streamUrl

    /**
     * Non-blocking stub kept for binary compatibility; callers must use [extractAudioOnlyStreamUrlAsync].
     */
    fun extractAudioOnlyStreamUrl(
        @Suppress("UNUSED_PARAMETER") track: TrackEntity,
        @Suppress("UNUSED_PARAMETER") quality: AudioQuality,
        @Suppress("UNUSED_PARAMETER") forceRefresh: Boolean = false
    ): String? = null

    private fun extractCleanVideoId(track: TrackEntity): String {
        val rawId = track.youtubeVideoId
            .removePrefix("yt_live_")
            .removePrefix("yt_short_")
            .removePrefix("yt_")
            .trim()
        if (rawId.length == 11) return rawId
        val fromRemote = extractVideoIdFromUrl(track.remoteAudioUrl)
        if (fromRemote.length == 11) return fromRemote
        return track.id
            .removePrefix("yt_live_")
            .removePrefix("yt_short_")
            .removePrefix("yt_")
            .trim()
    }

    private fun extractVideoIdFromUrl(url: String): String {
        if (url.startsWith("yt_stream://")) {
            return url.removePrefix("yt_stream://").substringBefore("?").substringBefore("&").trim()
        }
        if (url.contains("v=")) {
            return url.substringAfter("v=").substringBefore("&").substringBefore("#").trim()
        }
        if (url.contains("youtu.be/")) {
            return url.substringAfter("youtu.be/").substringBefore("?").substringBefore("&").trim()
        }
        if (url.contains("/vi/")) {
            return url.substringAfter("/vi/").substringBefore("/").trim()
        }
        return url.trim()
    }

    /**
     * Fetches YouTube Watch Page metadata (views, upload date, likes, channel avatar, subscriber count,
     * description, hashtags, comment count/previews, and Up Next related videos) via InnerTube `/v1/next`
     * + `/v1/player`.
     */
    suspend fun fetchWatchVideoDetailsAsync(
        videoId: String,
        quality: AudioQuality = AudioQuality.HIGH_QUALITY
    ): WatchVideoDetails? = withContext(Dispatchers.IO) {
        val cleanVid = videoId.removePrefix("yt_live_").removePrefix("yt_short_").removePrefix("yt_").trim()
        if (cleanVid.length != 11) return@withContext null
        fetchWatchDetailsViaInnerTubeNext(cleanVid, quality)
    }

    private fun fetchWatchDetailsViaInnerTubeNext(
        videoId: String,
        quality: AudioQuality
    ): WatchVideoDetails? {
        var title = ""
        var viewCountText = ""
        var uploadDateText = ""
        var likeCountText = ""
        var channelName = ""
        var channelId = ""
        var channelAvatarUrl = ""
        var subscriberCountText = ""
        var descriptionText = ""
        var commentCountText = ""
        var relatedContinuationToken: String? = null
        val comments = mutableListOf<YouTubeCommentPreview>()
        val relatedTracks = mutableListOf<RelatedWatchTrack>()

        val webSpec = YouTubeClientConfig.INNERTUBE_PLAYER_CLIENTS.firstOrNull { it.clientName == "MWEB" }
            ?: YouTubeClientConfig.INNERTUBE_PLAYER_CLIENTS.firstOrNull()
        val visitorData = webSpec?.let { runCatching { getOrFetchVisitorData(it) }.getOrNull() }

        try {
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("racyCheckOk", false)
                put("contentCheckOk", false)
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB")
                                put("clientVersion", YouTubeClientConfig.WEB_SEARCH_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "IN")
                                if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
                            }
                        )
                    }
                )
            }
            val reqBuilder = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
                .header("User-Agent", WEB_DESKTOP_USER_AGENT)
                .header("Content-Type", "application/json")
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/watch?v=$videoId")
            if (!visitorData.isNullOrBlank()) {
                reqBuilder.header("X-Goog-Visitor-Id", visitorData)
            }
            val cookies = YouTubeAuthSessionManager.savedCookieHeader
            if (cookies.isNotBlank()) {
                reqBuilder.header("Cookie", cookies)
                YouTubeAuthSessionManager.buildSapisidHashHeader("https://www.youtube.com")?.let { auth ->
                    reqBuilder.header("Authorization", auth)
                    reqBuilder.header("X-Origin", "https://www.youtube.com")
                    reqBuilder.header("X-Goog-AuthUser", "0")
                }
            }

            httpClient.newCall(
                reqBuilder.post(payload.toString().toRequestBody("application/json".toMediaType())).build()
            ).execute().use { resp ->
                if (resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    if (raw.isNotBlank()) {
                        title = Regex(""""title":\{"runs":\[\{"text":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?.unescapeJsonText().orEmpty()
                        viewCountText = Regex(""""viewCount":\{"simpleText":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?: Regex(""""shortViewCount":\{"simpleText":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?: Regex(""""viewCountText":\{"simpleText":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?: ""
                        uploadDateText = Regex(""""dateText":\{"simpleText":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?: Regex(""""relativeDateText":\{"simpleText":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?: ""
                        likeCountText = Regex(""""likeButtonViewModel":\{.*?"title":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?: Regex(""""defaultText":\{"accessibility":\{[^}]*\},"simpleText":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?: ""
                        channelName = Regex(""""videoOwnerRenderer":\{.*?"title":\{"runs":\[\{"text":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?.unescapeJsonText().orEmpty()
                        channelId = Regex(""""videoOwnerRenderer":\{.*?"browseId":"(UC[^"]+)"""").find(raw)?.groupValues?.getOrNull(1).orEmpty()
                        channelAvatarUrl = Regex(""""videoOwnerRenderer":\{"thumbnail":\{"thumbnails":\[\{"url":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1).orEmpty()
                        com.royalyt.music.data.repository.ChannelMetadataCache.put(
                            videoId = videoId,
                            channelName = channelName,
                            channelId = channelId,
                            avatarUrl = channelAvatarUrl
                        )
                        subscriberCountText = Regex(""""subscriberCountText":\{[^}]*"simpleText":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1).orEmpty()
                        descriptionText = Regex(""""attributedDescription":\{"content":"((?:\\.|[^"\\])*)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?.unescapeJsonText().orEmpty()
                        commentCountText = Regex(""""commentsEntryPointHeaderRenderer":\{.*?"commentCount":\{"simpleText":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1).orEmpty()
                        val teaserText = Regex(""""teaserContent":\{"simpleText":"((?:\\.|[^"\\])*)"""").find(raw)?.groupValues?.getOrNull(1)
                            ?.unescapeJsonText().orEmpty()
                        val teaserAvatar = Regex(""""teaserAvatar":\{"thumbnails":\[\{"url":"([^"]+)"""").find(raw)?.groupValues?.getOrNull(1).orEmpty()
                        if (teaserText.isNotBlank()) {
                            comments.add(
                                YouTubeCommentPreview(
                                    author = "Top Comment",
                                    avatarUrl = teaserAvatar,
                                    text = teaserText,
                                    likesText = "",
                                    publishedText = ""
                                )
                            )
                        }

                        // Extract related ("Up Next") compactVideoRenderer items
                        val compactRegex = Regex(""""compactVideoRenderer":\{"videoId":"([a-zA-Z0-9_-]{11})"""")
                        val seenRelated = HashSet<String>().apply { add(videoId) }
                        for (match in compactRegex.findAll(raw)) {
                            val relVid = match.groupValues[1]
                            if (!seenRelated.add(relVid)) continue
                            val start = match.range.first
                            val window = raw.substring(start, minOf(raw.length, start + 3500))
                            val relTitle = Regex(""""title":\{"simpleText":"((?:\\.|[^"\\])*)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: Regex(""""title":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: continue
                            val relChannel = Regex(""""shortBylineText":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: Regex(""""longBylineText":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: "YouTube"
                            val relExtractedSec = YouTubeTextAndUrlHelpers.extractDurationSecondsFromWindow(window)
                            val relIsLive = window.contains("BADGE_STYLE_TYPE_LIVE_NOW") ||
                                window.contains(""""isLive":true""")
                            val relDurSec = if (relIsLive) {
                                0
                            } else if (relExtractedSec > 0) {
                                relExtractedSec
                            } else {
                                -1
                            }
                            val relOwnerId = Regex(""""browseId":"(UC[A-Za-z0-9_-]{18,})"""").find(window)?.groupValues?.getOrNull(1).orEmpty()
                            val relAvatar = Regex(""""channelThumbnail":\{"thumbnails":\[\{"url":"((?:https?:)?//[^"]+)"""")
                                .find(window)?.groupValues?.getOrNull(1).orEmpty()
                            com.royalyt.music.data.repository.ChannelMetadataCache.put(
                                videoId = relVid,
                                channelName = relChannel.unescapeJsonText(),
                                channelId = relOwnerId,
                                avatarUrl = relAvatar
                            )
                            val relViews = Regex(""""shortViewCountText":\{[^}]*"simpleText":"([^"]+)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: Regex(""""viewCountText":\{"simpleText":"([^"]+)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: ""
                            val relDate = Regex(""""publishedTimeText":\{"simpleText":"([^"]+)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: ""
                            relatedTracks.add(
                                RelatedWatchTrack(
                                    track = TrackEntity(
                                        id = if (relIsLive) "yt_live_$relVid" else "yt_$relVid",
                                        youtubeVideoId = relVid,
                                        title = relTitle.unescapeJsonText(),
                                        artist = relChannel.unescapeJsonText(),
                                        album = if (relIsLive) "YouTube LIVE Audio" else "YouTube Audio",
                                        durationSec = relDurSec,
                                        thumbnailUrl = "https://i.ytimg.com/vi/$relVid/hqdefault.jpg",
                                        remoteAudioUrl = "yt_stream://$relVid",
                                        category = if (relIsLive) "LIVE" else "Up Next",
                                        bitrateKbps = quality.bitrateKbps,
                                        viewCountText = relViews.unescapeJsonText(),
                                        publishedAgeText = relDate.unescapeJsonText()
                                    ),
                                    viewCountText = relViews.unescapeJsonText(),
                                    uploadDateText = relDate.unescapeJsonText()
                                )
                            )
                        }

                        // SN17/SN18: Extract secondaryResults continuation token for infinite Up Next pagination
                        val secIdx = raw.indexOf("\"secondaryResults\"")
                        if (secIdx >= 0) {
                            val secWindow = raw.substring(secIdx, minOf(raw.length, secIdx + 120_000))
                            relatedContinuationToken = Regex(""""continuationCommand":\{"token":"([^"]+)","request":"CONTINUATION_REQUEST_TYPE_WATCH_NEXT"""")
                                .findAll(secWindow)
                                .lastOrNull()
                                ?.groupValues?.getOrNull(1)
                                ?: Regex(""""continuationItemRenderer":\{[^}]*"continuationCommand":\{"token":"([^"]+)"""")
                                    .findAll(secWindow)
                                    .lastOrNull()
                                    ?.groupValues?.getOrNull(1)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        // Fill description / exact views / publish date via /youtubei/v1/player if still sparse
        if (descriptionText.isBlank() || viewCountText.isBlank() || uploadDateText.isBlank()) {
            try {
                val playerPayload = JSONObject().apply {
                    put("videoId", videoId)
                    put(
                        "context",
                        JSONObject().apply {
                            put(
                                "client",
                                JSONObject().apply {
                                    put("clientName", "MWEB")
                                    put("clientVersion", "2.20241202.01.00")
                                    put("hl", "en")
                                    put("gl", "IN")
                                }
                            )
                        }
                    )
                }
                val req = Request.Builder()
                    .url("https://m.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .header("User-Agent", YouTubeAuthSessionManager.CLEAN_CHROME_MOBILE_USER_AGENT)
                    .header("Content-Type", "application/json")
                    .post(playerPayload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val rawPlayer = resp.body?.string().orEmpty()
                        if (rawPlayer.isNotBlank()) {
                            val root = JSONObject(rawPlayer)
                            val vd = root.optJSONObject("videoDetails")
                            if (vd != null) {
                                if (title.isBlank()) title = vd.optString("title", "")
                                if (channelName.isBlank()) channelName = vd.optString("author", "")
                                if (channelId.isBlank()) channelId = vd.optString("channelId", "")
                                if (descriptionText.isBlank()) descriptionText = vd.optString("shortDescription", "")
                                if (viewCountText.isBlank()) {
                                    vd.optString("viewCount", "").toLongOrNull()?.let { vc ->
                                        viewCountText = "${formatCompactNumber(vc)} views"
                                    }
                                }
                            }
                            val micro = root.optJSONObject("microformat")
                                ?.optJSONObject("playerMicroformatRenderer")
                            if (micro != null && uploadDateText.isBlank()) {
                                uploadDateText = micro.optString("publishDate", "")
                                    .ifBlank { micro.optString("uploadDate", "") }
                                    .substringBefore("T")
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        if (title.isBlank() && viewCountText.isBlank() && descriptionText.isBlank() && relatedTracks.isEmpty()) {
            return null
        }

        val hashtags = Regex("""#[A-Za-z0-9_]{2,40}""")
            .findAll(descriptionText)
            .map { it.value }
            .distinct()
            .take(10)
            .toList()

        val chapters = VideoChapterParser.extractChapters(descriptionText)

        return WatchVideoDetails(
            videoId = videoId,
            title = title,
            viewCountText = viewCountText,
            uploadDateText = uploadDateText,
            likeCountText = likeCountText,
            channelName = channelName,
            channelId = channelId,
            channelAvatarUrl = channelAvatarUrl,
            subscriberCountText = subscriberCountText,
            descriptionText = descriptionText,
            hashtags = hashtags,
            relatedTracks = relatedTracks,
            commentCountText = commentCountText,
            comments = comments,
            chapters = chapters,
            relatedContinuationToken = relatedContinuationToken
        )
    }

    /**
     * SN17 & SN18: Fetches genuine YouTube `/youtubei/v1/next` continuation page for infinite related videos.
     */
    suspend fun fetchRelatedContinuationAsync(
        continuationToken: String,
        excludeVideoIds: Set<String> = emptySet(),
        quality: AudioQuality = AudioQuality.HIGH_QUALITY
    ): Pair<List<RelatedWatchTrack>, String?> = withContext(Dispatchers.IO) {
        if (continuationToken.isBlank()) return@withContext emptyList<RelatedWatchTrack>() to null
        val related = mutableListOf<RelatedWatchTrack>()
        var nextToken: String? = null
        try {
            val webSpec = YouTubeClientConfig.INNERTUBE_PLAYER_CLIENTS.firstOrNull { it.clientName == "MWEB" }
                ?: YouTubeClientConfig.INNERTUBE_PLAYER_CLIENTS.firstOrNull()
            val visitorData = webSpec?.let { runCatching { getOrFetchVisitorData(it) }.getOrNull() }
            val payload = JSONObject().apply {
                put("continuation", continuationToken)
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB")
                                put("clientVersion", YouTubeClientConfig.WEB_SEARCH_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "IN")
                                if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
                            }
                        )
                    }
                )
            }
            val reqBuilder = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
                .header("User-Agent", WEB_DESKTOP_USER_AGENT)
                .header("Content-Type", "application/json")
                .header("Origin", "https://www.youtube.com")
            if (!visitorData.isNullOrBlank()) {
                reqBuilder.header("X-Goog-Visitor-Id", visitorData)
            }
            httpClient.newCall(
                reqBuilder.post(payload.toString().toRequestBody("application/json".toMediaType())).build()
            ).execute().use { resp ->
                if (resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    if (raw.isNotBlank()) {
                        val seen = HashSet<String>(excludeVideoIds)
                        val compactRegex = Regex(""""compactVideoRenderer":\{"videoId":"([a-zA-Z0-9_-]{11})"""")
                        for (match in compactRegex.findAll(raw)) {
                            val relVid = match.groupValues[1]
                            if (!seen.add(relVid)) continue
                            val start = match.range.first
                            val window = raw.substring(start, minOf(raw.length, start + 3500))
                            val relTitle = Regex(""""title":\{"simpleText":"((?:\\.|[^"\\])*)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: Regex(""""title":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: continue
                            val relChannel = Regex(""""shortBylineText":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: Regex(""""longBylineText":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: "YouTube"
                            val relExtractedSec = YouTubeTextAndUrlHelpers.extractDurationSecondsFromWindow(window)
                            val relIsLive = window.contains("BADGE_STYLE_TYPE_LIVE_NOW") ||
                                window.contains(""""isLive":true""")
                            val relDurSec = if (relIsLive) 0 else if (relExtractedSec > 0) relExtractedSec else -1
                            val relOwnerId = Regex(""""browseId":"(UC[A-Za-z0-9_-]{18,})"""").find(window)?.groupValues?.getOrNull(1).orEmpty()
                            com.royalyt.music.data.repository.ChannelMetadataCache.put(
                                videoId = relVid,
                                channelName = relChannel.unescapeJsonText(),
                                channelId = relOwnerId
                            )
                            val relViews = Regex(""""shortViewCountText":\{[^}]*"simpleText":"([^"]+)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: Regex(""""viewCountText":\{"simpleText":"([^"]+)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: ""
                            val relDate = Regex(""""publishedTimeText":\{"simpleText":"([^"]+)"""").find(window)?.groupValues?.getOrNull(1)
                                ?: ""
                            related.add(
                                RelatedWatchTrack(
                                    track = TrackEntity(
                                        id = "yt_$relVid",
                                        youtubeVideoId = relVid,
                                        title = relTitle.unescapeJsonText(),
                                        artist = relChannel.unescapeJsonText(),
                                        album = "YouTube Audio",
                                        durationSec = relDurSec,
                                        thumbnailUrl = "https://i.ytimg.com/vi/$relVid/hqdefault.jpg",
                                        remoteAudioUrl = "yt_stream://$relVid",
                                        category = "Up Next",
                                        bitrateKbps = quality.bitrateKbps,
                                        viewCountText = relViews.unescapeJsonText(),
                                        publishedAgeText = relDate.unescapeJsonText()
                                    ),
                                    viewCountText = relViews.unescapeJsonText(),
                                    uploadDateText = relDate.unescapeJsonText()
                                )
                            )
                        }
                        nextToken = Regex(""""continuationCommand":\{"token":"([^"]+)","request":"CONTINUATION_REQUEST_TYPE_WATCH_NEXT"""")
                            .findAll(raw)
                            .lastOrNull()
                            ?.groupValues?.getOrNull(1)
                            ?.takeIf { it != continuationToken }
                    }
                }
            }
        } catch (_: Exception) {
        }
        related to nextToken
    }

    /**
     * SN10: Fetches real YouTube comments & pagination continuation tokens via InnerTube `/youtubei/v1/next`.
     */
    suspend fun fetchYouTubeCommentsPageAsync(
        videoId: String,
        continuationToken: String? = null
    ): YouTubeCommentsPage = withContext(Dispatchers.IO) {
        val cleanVid = videoId.removePrefix("yt_live_").removePrefix("yt_short_").removePrefix("yt_").trim()
        if (cleanVid.length != 11) return@withContext YouTubeCommentsPage(emptyList(), null)

        try {
            var activeToken = continuationToken?.takeIf { it.isNotBlank() }
            var totalCountText = ""

            if (activeToken == null) {
                val initPayload = JSONObject().apply {
                    put("videoId", cleanVid)
                    put(
                        "context",
                        JSONObject().apply {
                            put(
                                "client",
                                JSONObject().apply {
                                    put("clientName", "WEB")
                                    put("clientVersion", YouTubeClientConfig.WEB_SEARCH_CLIENT_VERSION)
                                    put("hl", "en")
                                    put("gl", "IN")
                                }
                            )
                        }
                    )
                }
                val initReq = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
                    .header("User-Agent", WEB_DESKTOP_USER_AGENT)
                    .header("Content-Type", "application/json")
                    .post(initPayload.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                httpClient.newCall(initReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext YouTubeCommentsPage(emptyList(), null)
                    val raw = resp.body?.string().orEmpty()
                    totalCountText = Regex(""""commentsEntryPointHeaderRenderer":\{.*?"commentCount":\{"simpleText":"([^"]+)"""").find(raw)
                        ?.groupValues?.getOrNull(1).orEmpty()

                    val commentSectionIdx = raw.indexOf("comment-item-section").takeIf { it >= 0 }
                        ?: raw.indexOf("engagement-panel-comments-section").takeIf { it >= 0 }
                        ?: 0
                    val window = raw.substring(commentSectionIdx, minOf(raw.length, commentSectionIdx + 12000))
                    activeToken = Regex(""""continuationCommand":\{"token":"([^"]+)"""").find(window)
                        ?.groupValues?.getOrNull(1)
                        ?: Regex(""""continuation":"([^"]+)"""").find(window)?.groupValues?.getOrNull(1)
                }
            }

            if (activeToken.isNullOrBlank()) {
                return@withContext YouTubeCommentsPage(emptyList(), null, totalCountText)
            }

            val contPayload = JSONObject().apply {
                put("continuation", activeToken)
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB")
                                put("clientVersion", YouTubeClientConfig.WEB_SEARCH_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "IN")
                            }
                        )
                    }
                )
            }
            val contReq = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
                .header("User-Agent", WEB_DESKTOP_USER_AGENT)
                .header("Content-Type", "application/json")
                .post(contPayload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            httpClient.newCall(contReq).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext YouTubeCommentsPage(emptyList(), null, totalCountText)
                val raw = resp.body?.string().orEmpty()
                val parsed = parseInnerTubeCommentsResponse(raw)
                if (parsed.totalCountText.isBlank() && totalCountText.isNotBlank()) {
                    parsed.copy(totalCountText = totalCountText)
                } else {
                    parsed
                }
            }
        } catch (_: Exception) {
            YouTubeCommentsPage(emptyList(), null)
        }
    }

    private fun parseInnerTubeCommentsResponse(rawJson: String): YouTubeCommentsPage {
        val comments = mutableListOf<YouTubeCommentPreview>()
        val seenKeys = HashSet<String>()
        var nextToken: String? = null
        var countText = Regex(""""commentsHeaderRenderer":\{.*?"countText":\{"runs":\[\{"text":"([^"]+)"""").find(rawJson)
            ?.groupValues?.getOrNull(1)
            ?: Regex(""""commentsHeaderRenderer":\{.*?"commentsCount":\{"simpleText":"([^"]+)"""").find(rawJson)
                ?.groupValues?.getOrNull(1).orEmpty()

        try {
            // Strategy A: Modern YouTube Entity Payload (`commentEntityPayload`)
            val entityMatches = Regex(""""commentEntityPayload":\{""").findAll(rawJson)
            for (match in entityMatches) {
                val start = match.range.first
                val window = rawJson.substring(start, minOf(rawJson.length, start + 3500))
                val content = Regex(""""content":\{"content":"((?:\\.|[^"\\])*)"""").find(window)
                    ?.groupValues?.getOrNull(1)?.unescapeJsonText()?.trim().orEmpty()
                if (content.isBlank()) continue
                val author = Regex(""""displayName":"((?:\\.|[^"\\])*)"""").find(window)
                    ?.groupValues?.getOrNull(1)?.unescapeJsonText()?.trim()
                    ?: Regex(""""author":\{[^}]*"displayName":"((?:\\.|[^"\\])*)"""").find(window)
                        ?.groupValues?.getOrNull(1)?.unescapeJsonText()?.trim()
                    ?: "YouTube Listener"
                val avatar = Regex(""""avatarThumbnailUrl":"([^"]+)"""").find(window)
                    ?.groupValues?.getOrNull(1).orEmpty()
                val published = Regex(""""publishedTime":"([^"]+)"""").find(window)
                    ?.groupValues?.getOrNull(1)?.unescapeJsonText().orEmpty()
                val likes = Regex(""""likeCountNotliked":"([^"]+)"""").find(window)
                    ?.groupValues?.getOrNull(1)?.unescapeJsonText().orEmpty()

                val dedupKey = "${author}_${content.take(40)}"
                if (seenKeys.add(dedupKey)) {
                    comments.add(
                        YouTubeCommentPreview(
                            author = author,
                            avatarUrl = avatar,
                            text = content,
                            likesText = likes,
                            publishedText = published
                        )
                    )
                }
            }

            // Strategy B: Legacy `commentRenderer` fallback
            if (comments.isEmpty()) {
                val legacyMatches = Regex(""""commentRenderer":\{""").findAll(rawJson)
                for (match in legacyMatches) {
                    val start = match.range.first
                    val window = rawJson.substring(start, minOf(rawJson.length, start + 3000))
                    val author = Regex(""""authorText":\{"simpleText":"((?:\\.|[^"\\])*)"""").find(window)
                        ?.groupValues?.getOrNull(1)?.unescapeJsonText()?.trim()
                        ?: "YouTube Listener"
                    val avatar = Regex(""""authorThumbnail":\{"thumbnails":\[\{"url":"([^"]+)"""").find(window)
                        ?.groupValues?.getOrNull(1).orEmpty()
                    val textRuns = Regex(""""contentText":\{"runs":\[(.*?)\]""").find(window)
                        ?.groupValues?.getOrNull(1).orEmpty()
                    val text = Regex(""""text":"((?:\\.|[^"\\])*)"""").findAll(textRuns)
                        .joinToString("") { it.groupValues[1].unescapeJsonText() }.trim()
                    if (text.isBlank()) continue
                    val published = Regex(""""publishedTimeText":\{"runs":\[\{"text":"([^"]+)"""").find(window)
                        ?.groupValues?.getOrNull(1)?.unescapeJsonText().orEmpty()
                    val likes = Regex(""""voteCount":\{"simpleText":"([^"]+)"""").find(window)
                        ?.groupValues?.getOrNull(1)?.unescapeJsonText().orEmpty()
                    val dedupKey = "${author}_${text.take(40)}"
                    if (seenKeys.add(dedupKey)) {
                        comments.add(
                            YouTubeCommentPreview(
                                author = author,
                                avatarUrl = avatar,
                                text = text,
                                likesText = likes,
                                publishedText = published
                            )
                        )
                    }
                }
            }

            // Pagination token (ONLY top-level list continuation triggered on item shown)
            val contMatch = Regex(""""continuationItemRenderer":\{"trigger":"CONTINUATION_TRIGGER_ON_ITEM_SHOWN","continuationEndpoint":\{[^}]*"continuationCommand":\{"token":"([^"]+)"""").findAll(rawJson)
                .lastOrNull()
                ?: Regex(""""continuationCommand":\{"token":"([^"]+)","request":"CONTINUATION_REQUEST_TYPE_WATCH_NEXT"""").findAll(rawJson).lastOrNull()
            nextToken = contMatch?.groupValues?.getOrNull(1)
        } catch (_: Exception) {
        }

        return YouTubeCommentsPage(
            comments = comments,
            nextContinuationToken = nextToken,
            totalCountText = countText
        )
    }

    private fun String.unescapeJsonText(): String =
        YouTubeTextAndUrlHelpers.unescapeJsonText(this)

    private fun formatCompactNumber(value: Long): String =
        YouTubeTextAndUrlHelpers.formatCompactNumber(value)

    private fun parseDurationText(text: String): Int =
        YouTubeTextAndUrlHelpers.parseDurationText(text)

    /**
     * Extracts a YouTube playlist ID from a full URL (`https://youtube.com/playlist?list=...`,
     * `https://music.youtube.com/playlist?list=...`, watch URL with `&list=...`) or raw ID.
     */
    fun extractPlaylistId(rawInput: String): String? =
        YouTubeTextAndUrlHelpers.extractPlaylistId(rawInput)

    /**
     * Imports a public/unlisted YouTube playlist by URL or playlist ID via:
     * 1) TeamNewPipe `PlaylistInfo` (handles paginated playlist continuation reliably)
     * 2) Direct InnerTube `/youtubei/v1/browse` (`VL<playlistId>`) fallback
     */
    suspend fun fetchYouTubePlaylistTracksAsync(
        playlistUrlOrId: String,
        quality: AudioQuality = AudioQuality.HIGH_QUALITY,
        onProgress: (loadedCount: Int, estimatedTotal: Int, statusText: String) -> Unit = { _, _, _ -> }
    ): ImportedYouTubePlaylist? = withContext(Dispatchers.IO) {
        val playlistId = extractPlaylistId(playlistUrlOrId) ?: return@withContext null
        val playlistUrl = "https://www.youtube.com/playlist?list=$playlistId"
        val effectiveQuality = ActiveQualityPolicyHolder.resolveEffectiveAudioQuality(quality)
        val collected = mutableListOf<TrackEntity>()
        val seenVideoIds = HashSet<String>()
        var playlistTitle = "Imported Playlist"

        // Strategy 1: NewPipe PlaylistInfo with automatic pagination
        try {
            ensureNewPipeInitialized(httpClient)
            onProgress(0, 0, "Connecting to YouTube playlist...")
            val playlistInfo = org.schabi.newpipe.extractor.playlist.PlaylistInfo.getInfo(
                ServiceList.YouTube,
                playlistUrl
            )
            playlistTitle = playlistInfo.name?.trim().takeIf { !it.isNullOrBlank() } ?: playlistTitle
            val estimatedTotal = playlistInfo.streamCount.toInt().coerceAtLeast(0)

            fun appendStreamItems(items: List<StreamInfoItem>?) {
                items.orEmpty().forEach { item ->
                    val vid = extractPlaylistVideoIdFromUrl(item.url) ?: return@forEach
                    if (!seenVideoIds.add(vid)) return@forEach
                    val title = item.name?.trim().orEmpty().ifBlank { "YouTube Track" }
                    val artist = item.uploaderName?.trim().orEmpty().ifBlank { "YouTube" }
                    val duration = item.duration.toInt().takeIf { it > 0 } ?: -1
                    val thumb = item.thumbnails.maxByOrNull { it.width }?.url
                        ?.takeIf { it.startsWith("http") }
                        ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
                    collected.add(
                        TrackEntity(
                            id = "yt_$vid",
                            youtubeVideoId = vid,
                            title = title,
                            artist = artist,
                            album = playlistTitle,
                            durationSec = duration,
                            thumbnailUrl = thumb,
                            remoteAudioUrl = "yt_stream://$vid",
                            category = playlistTitle,
                            bitrateKbps = effectiveQuality.bitrateKbps
                        )
                    )
                }
            }

            appendStreamItems(playlistInfo.relatedItems)
            onProgress(collected.size, estimatedTotal.coerceAtLeast(collected.size), "Importing \"$playlistTitle\"...")

            var nextPage: Page? = playlistInfo.nextPage
            var pagesLoaded = 1
            while (nextPage != null && pagesLoaded < 8 && collected.size < 250) {
                try {
                    val more = org.schabi.newpipe.extractor.playlist.PlaylistInfo.getMoreItems(
                        ServiceList.YouTube,
                        playlistUrl,
                        nextPage
                    )
                    appendStreamItems(more.items)
                    onProgress(collected.size, estimatedTotal.coerceAtLeast(collected.size), "Loaded ${collected.size} tracks...")
                    nextPage = more.nextPage
                    pagesLoaded++
                } catch (_: Exception) {
                    break
                }
            }
        } catch (_: Exception) {
        }

        // Strategy 2: InnerTube /youtubei/v1/browse fallback if NewPipe returned empty
        if (collected.isEmpty()) {
            try {
                onProgress(0, 0, "Fetching playlist via YouTube InnerTube...")
                val browseId = if (playlistId.startsWith("VL")) playlistId else "VL$playlistId"
                val payload = JSONObject().apply {
                    put("browseId", browseId)
                    put(
                        "context",
                        JSONObject().apply {
                            put(
                                "client",
                                JSONObject().apply {
                                    put("clientName", "WEB")
                                    put("clientVersion", "2.20241202.01.00")
                                    put("hl", "en")
                                    put("gl", "IN")
                                }
                            )
                        }
                    )
                }
                val reqBuilder = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false")
                    .header("User-Agent", WEB_DESKTOP_USER_AGENT)
                    .header("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))

                val cookies = YouTubeAuthSessionManager.savedCookieHeader
                if (cookies.isNotBlank()) {
                    reqBuilder.header("Cookie", cookies)
                    YouTubeAuthSessionManager.buildSapisidHashHeader("https://www.youtube.com")?.let { auth ->
                        reqBuilder.header("Authorization", auth)
                        reqBuilder.header("X-Origin", "https://www.youtube.com")
                    }
                }

                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val raw = resp.body?.string().orEmpty()
                        if (raw.isNotBlank()) {
                            val titleMatch = Regex(""""playlistHeaderRenderer":\{.*?"title":\{"simpleText":"([^"]+)"""").find(raw)
                            if (titleMatch != null) {
                                playlistTitle = titleMatch.groupValues[1].unescapeJsonText().ifBlank { playlistTitle }
                            }
                            val itemRegex = Regex(
                                """"playlistVideoRenderer":\{"videoId":"([A-Za-z0-9_-]{11})".*?"title":\{"runs":\[\{"text":"([^"]+)""""
                            )
                            itemRegex.findAll(raw).forEach { match ->
                                val vid = match.groupValues[1]
                                if (!seenVideoIds.add(vid)) return@forEach
                                val title = match.groupValues[2].unescapeJsonText().ifBlank { "YouTube Track" }
                                collected.add(
                                    TrackEntity(
                                        id = "yt_$vid",
                                        youtubeVideoId = vid,
                                        title = title,
                                        artist = "YouTube",
                                        album = playlistTitle,
                                        durationSec = -1,
                                        thumbnailUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                        remoteAudioUrl = "yt_stream://$vid",
                                        category = playlistTitle,
                                        bitrateKbps = effectiveQuality.bitrateKbps
                                    )
                                )
                            }
                            onProgress(collected.size, collected.size, "Loaded ${collected.size} tracks")
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        if (collected.isEmpty()) return@withContext null

        ImportedYouTubePlaylist(
            playlistId = playlistId,
            playlistTitle = playlistTitle,
            tracks = collected
        )
    }

    private fun extractPlaylistVideoIdFromUrl(url: String?): String? =
        YouTubeTextAndUrlHelpers.extractPlaylistVideoIdFromUrl(url)

    private fun formatCompactViewCount(viewCount: Long): String =
        YouTubeTextAndUrlHelpers.formatCompactViewCount(viewCount)
}
