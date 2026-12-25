package com.royalyt.music.service.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import com.royalyt.music.data.local.ActiveQualityPolicyHolder
import com.royalyt.music.data.repository.AppDiagnosticLogger
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.remote.ResolvedAudioStream
import com.royalyt.music.data.remote.YouTubeInnerTubeExtractor
import java.io.File

/**
 * Configures Media3 ExoPlayer, 200 MB LRU SimpleCache, Data Saver adaptive buffer sizing,
 * merging DASH audio+video MediaSources, and local container MIME sniffing.
 */
@OptIn(UnstableApi::class)
object ExoPlayerFactory {

    private const val STREAM_DISK_CACHE_MAX_BYTES = 200L * 1024L * 1024L

    @Volatile
    private var sharedStreamCache: SimpleCache? = null
    private val streamCacheLock = Any()

    fun getOrCreateStreamCache(context: Context): SimpleCache? {
        sharedStreamCache?.let { return it }
        return synchronized(streamCacheLock) {
            sharedStreamCache?.let { return@synchronized it }
            try {
                val cacheDir = File(context.cacheDir, "royal_yt_exoplayer_stream_cache").apply {
                    if (!exists()) mkdirs()
                }
                val evictor = LeastRecentlyUsedCacheEvictor(STREAM_DISK_CACHE_MAX_BYTES)
                val dbProvider = StandaloneDatabaseProvider(context.applicationContext)
                SimpleCache(cacheDir, evictor, dbProvider).also { sharedStreamCache = it }
            } catch (e: Exception) {
                AppDiagnosticLogger.logError("ExoPlayerCache", "Could not init SimpleCache: ${e.message}", e)
                null
            }
        }
    }

    fun evictStreamCacheForVideoId(videoId: String) {
        val clean = videoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        if (clean.isBlank()) return
        try {
            val cache = sharedStreamCache ?: return
            cache.keys.filter { it.contains(clean) }.forEach { key ->
                runCatching { cache.removeResource(key) }
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Silently pre-caches the initial audio chunks (~320 KB) of the next queued track into SimpleCache
     * so pressing Next or auto-advancing starts near-instantly even on slow 4G.
     */
    fun preloadAudioPrefixToCache(
        context: Context,
        streamUrl: String,
        userAgent: String = YouTubeInnerTubeExtractor.DEFAULT_STREAM_USER_AGENT,
        referer: String = "",
        origin: String = "",
        cookieHeader: String = "",
        maxBytes: Long = 320L * 1024L
    ) {
        if (streamUrl.isBlank() ||
            !streamUrl.startsWith("http", ignoreCase = true) ||
            streamUrl.contains(".m3u8", ignoreCase = true)
        ) {
            return
        }
        val cache = getOrCreateStreamCache(context) ?: return
        runCatching {
            val headers = LinkedHashMap<String, String>().apply {
                put("Accept", "*/*")
                put("Connection", "keep-alive")
                if (referer.isNotBlank()) put("Referer", referer)
                if (origin.isNotBlank()) put("Origin", origin)
                if (cookieHeader.isNotBlank()) put("Cookie", cookieHeader)
            }
            val httpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent(userAgent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(5_000)
                .setReadTimeoutMs(8_000)
                .setDefaultRequestProperties(headers)
            val upstreamFactory = DefaultDataSource.Factory(context.applicationContext, httpFactory)
            val cacheKeyFactory = buildStableStreamCacheKeyFactory()
            val cacheDataSource = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setCacheKeyFactory(cacheKeyFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            val uri = Uri.parse(streamUrl)
            val dataSpec = DataSpec.Builder()
                .setUri(uri)
                .setPosition(0L)
                .setLength(maxBytes)
                .build()
            CacheWriter(cacheDataSource, dataSpec, null, null).cache()
        }
    }

    fun createPlayer(context: Context, trackSelector: DefaultTrackSelector): ExoPlayer {
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(YouTubeInnerTubeExtractor.DEFAULT_STREAM_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(25_000)
            .setDefaultRequestProperties(mapOf("Accept" to "*/*", "Connection" to "keep-alive"))

        val upstreamFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)
        val cache = getOrCreateStreamCache(context)
        val dataSourceFactory = if (cache != null) {
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setCacheKeyFactory(buildStableStreamCacheKeyFactory())
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            upstreamFactory
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(
            dataSourceFactory,
            DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
        ).setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))

        val isSlowOrDataSaver = ActiveQualityPolicyHolder.isSlowNetwork ||
            ActiveQualityPolicyHolder.resolveTargetBitrateKbps(160) <= 96
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000, // minBufferMs: steady floor
                if (isSlowOrDataSaver) 45_000 else 65_000, // maxBufferMs: generous read-ahead across 4G/5G/Wi-Fi
                750, // bufferForPlaybackMs: instant ~0.75s playback start
                1_500 // bufferForPlaybackAfterRebufferMs: rapid recovery on fluctuating 4G
            )
            .setBackBuffer(15_000, true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)

        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        return ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, false)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    fun buildPerStreamMediaSource(
        context: Context,
        track: TrackEntity,
        resolvedStream: ResolvedAudioStream,
        uri: Uri,
        mimeType: String?,
        isLocal: Boolean,
        isLiveStream: Boolean,
        bypassCache: Boolean
    ): MediaSource {
        val headerMap = LinkedHashMap<String, String>().apply {
            put("Accept", "*/*")
            put("Connection", "keep-alive")
            if (resolvedStream.referer.isNotBlank()) put("Referer", resolvedStream.referer)
            if (resolvedStream.origin.isNotBlank()) put("Origin", resolvedStream.origin)
            if (resolvedStream.cookieHeader.isNotBlank()) put("Cookie", resolvedStream.cookieHeader)
            resolvedStream.authorizationHeader?.takeIf { it.isNotBlank() }?.let { put("Authorization", it) }
        }

        val perStreamHttpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(resolvedStream.userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(25_000)
            .setDefaultRequestProperties(headerMap)

        val upstreamFactory = DefaultDataSource.Factory(context, perStreamHttpFactory)
        val sourceStr = resolvedStream.streamUrl
        val isHls = sourceStr.contains(".m3u8", ignoreCase = true) ||
            mimeType.orEmpty().contains("mpegURL", ignoreCase = true)
        val isThirdParty = resolvedStream.clientName.startsWith("Cobalt", ignoreCase = true)
        val streamCache = if (!isLocal && !isLiveStream && !isHls && !isThirdParty && !bypassCache) {
            getOrCreateStreamCache(context)
        } else {
            null
        }
        val dataSourceFactory = if (streamCache != null) {
            CacheDataSource.Factory()
                .setCache(streamCache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setCacheKeyFactory(buildStableStreamCacheKeyFactory())
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            upstreamFactory
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(
            dataSourceFactory,
            DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
        ).setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))

        val itemMetadata = androidx.media3.common.MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album.ifBlank { "Royal YT Music" })
            .setDisplayTitle(track.title)
            .setSubtitle(track.artist)
            .setIsPlayable(true)
            .apply {
                if (track.durationSec > 0) setDurationMs(track.durationSec.toLong() * 1000L)
                if (track.thumbnailUrl.startsWith("http", ignoreCase = true)) {
                    setArtworkUri(Uri.parse(track.thumbnailUrl))
                }
            }
            .build()

        val primaryItem = MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(uri)
            .setMediaMetadata(itemMetadata)
            .apply {
                if (!mimeType.isNullOrBlank()) setMimeType(mimeType)
                if (isLiveStream) {
                    setLiveConfiguration(
                        MediaItem.LiveConfiguration.Builder()
                            .setTargetOffsetMs(2_500L)
                            .setMinPlaybackSpeed(0.97f)
                            .setMaxPlaybackSpeed(1.03f)
                            .build()
                    )
                }
            }
            .build()

        val companionAudioUrl = resolvedStream.companionAudioStreamUrl?.takeIf { it.isNotBlank() && !isLocal }
        return if (companionAudioUrl != null) {
            val videoSource = mediaSourceFactory.createMediaSource(primaryItem)
            val audioMime = resolvedStream.companionAudioMimeType?.takeIf { it.startsWith("audio/") }
            val audioItem = MediaItem.Builder()
                .setMediaId("${track.id}_dash_audio")
                .setUri(Uri.parse(companionAudioUrl))
                .apply { if (!audioMime.isNullOrBlank()) setMimeType(audioMime) }
                .build()
            val audioSource = mediaSourceFactory.createMediaSource(audioItem)
            MergingMediaSource(true, true, videoSource, audioSource)
        } else {
            mediaSourceFactory.createMediaSource(primaryItem)
        }
    }

    fun sniffLocalContainerMimeType(file: File, isVideo: Boolean): String? {
        return try {
            val header = ByteArray(16)
            val bytesRead = file.inputStream().use { it.read(header) }
            if (bytesRead < 4) return null
            if (bytesRead >= 8 &&
                header[4] == 'f'.code.toByte() &&
                header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() &&
                header[7] == 'p'.code.toByte()
            ) {
                return if (isVideo) MimeTypes.VIDEO_MP4 else MimeTypes.AUDIO_MP4
            }
            if (header[0] == 0x1A.toByte() &&
                header[1] == 0x45.toByte() &&
                header[2] == 0xDF.toByte() &&
                header[3] == 0xA3.toByte()
            ) {
                return if (isVideo) MimeTypes.VIDEO_WEBM else MimeTypes.AUDIO_WEBM
            }
            if (header[0] == 'O'.code.toByte() &&
                header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() &&
                header[3] == 'S'.code.toByte()
            ) {
                return MimeTypes.AUDIO_OGG
            }
            val isId3 = header[0] == 'I'.code.toByte() &&
                header[1] == 'D'.code.toByte() &&
                header[2] == '3'.code.toByte()
            val isMpegSync = (header[0].toInt() and 0xFF) == 0xFF &&
                (header[1].toInt() and 0xE0) == 0xE0
            if (isId3 || isMpegSync) MimeTypes.AUDIO_MPEG else null
        } catch (_: Exception) {
            null
        }
    }

    private fun buildStableStreamCacheKeyFactory(): CacheKeyFactory = CacheKeyFactory { dataSpec ->
        dataSpec.key?.takeIf { it.isNotBlank() } ?: run {
            val uri = dataSpec.uri
            val idParam = uri.getQueryParameter("id")
            val itagParam = uri.getQueryParameter("itag")
            val mimeParam = uri.getQueryParameter("mime")
            if (!idParam.isNullOrBlank()) {
                "yt_stream_${idParam}_${itagParam.orEmpty()}_${mimeParam.orEmpty()}"
            } else {
                uri.toString()
            }
        }
    }
}
