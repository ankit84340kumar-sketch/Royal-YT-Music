package com.royalyt.music.data.repository

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class CachedChannelMeta(
    val channelId: String = "",
    val avatarUrl: String = "",
    val channelName: String = ""
)

/**
 * Lightweight, zero-migration in-memory + disk cache mapping YouTube videoIds and
 * normalized channel names to real YouTube channel IDs (`UC...`) and avatar URLs.
 */
object ChannelMetadataCache {
    private const val CACHE_FILE_NAME = "channel_meta_cache.json"
    private const val MAX_VIDEO_ENTRIES = 1200
    private const val MAX_ARTIST_ENTRIES = 600

    private val videoCache = ConcurrentHashMap<String, CachedChannelMeta>()
    private val artistCache = ConcurrentHashMap<String, CachedChannelMeta>()
    private val initialized = AtomicBoolean(false)
    private val persistScheduled = AtomicBoolean(false)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cacheFile: File? = null

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun init(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val file = File(context.applicationContext.filesDir, CACHE_FILE_NAME)
        cacheFile = file
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            root.optJSONObject("videos")?.let { vids ->
                val keys = vids.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val obj = vids.optJSONObject(k) ?: continue
                    videoCache[k] = CachedChannelMeta(
                        channelId = obj.optString("id"),
                        avatarUrl = obj.optString("av"),
                        channelName = obj.optString("n")
                    )
                }
            }
            root.optJSONObject("artists")?.let { arts ->
                val keys = arts.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val obj = arts.optJSONObject(k) ?: continue
                    artistCache[k] = CachedChannelMeta(
                        channelId = obj.optString("id"),
                        avatarUrl = obj.optString("av"),
                        channelName = obj.optString("n")
                    )
                }
            }
            if (videoCache.isNotEmpty() || artistCache.isNotEmpty()) {
                _version.value = _version.value + 1
            }
        }
    }

    fun normalizeVideoId(raw: String): String =
        raw.removePrefix("yt_live_").removePrefix("yt_short_").removePrefix("yt_").trim()

    fun normalizeArtistKey(raw: String): String =
        raw.trim().lowercase(Locale.US)

    fun put(
        videoId: String = "",
        channelName: String = "",
        channelId: String = "",
        avatarUrl: String = ""
    ) {
        val cleanVid = normalizeVideoId(videoId)
        val cleanArtist = normalizeArtistKey(channelName)
        val cleanId = channelId.trim()
        val cleanAvatar = avatarUrl.trim().let { if (it.startsWith("//")) "https:$it" else it }
            .takeIf { it.startsWith("http", ignoreCase = true) }.orEmpty()
        if (cleanId.isBlank() && cleanAvatar.isBlank()) return

        var changed = false
        if (cleanVid.length == 11) {
            val prev = videoCache[cleanVid]
            val merged = CachedChannelMeta(
                channelId = cleanId.ifBlank { prev?.channelId.orEmpty() },
                avatarUrl = cleanAvatar.ifBlank { prev?.avatarUrl.orEmpty() },
                channelName = channelName.trim().ifBlank { prev?.channelName.orEmpty() }
            )
            if (merged != prev) {
                if (videoCache.size > MAX_VIDEO_ENTRIES) {
                    videoCache.keys.take(200).forEach { videoCache.remove(it) }
                }
                videoCache[cleanVid] = merged
                changed = true
            }
        }
        if (cleanArtist.isNotBlank() &&
            cleanArtist != "youtube" &&
            cleanArtist != "youtube music" &&
            cleanArtist != "youtube channel" &&
            cleanArtist != "unknown artist"
        ) {
            val prev = artistCache[cleanArtist]
            val merged = CachedChannelMeta(
                channelId = cleanId.ifBlank { prev?.channelId.orEmpty() },
                avatarUrl = cleanAvatar.ifBlank { prev?.avatarUrl.orEmpty() },
                channelName = channelName.trim().ifBlank { prev?.channelName.orEmpty() }
            )
            if (merged != prev) {
                if (artistCache.size > MAX_ARTIST_ENTRIES) {
                    artistCache.keys.take(100).forEach { artistCache.remove(it) }
                }
                artistCache[cleanArtist] = merged
                changed = true
            }
        }
        if (changed) {
            _version.value = _version.value + 1
            schedulePersist()
        }
    }

    fun getAvatarUrl(videoId: String, artistName: String): String {
        val cleanVid = normalizeVideoId(videoId)
        if (cleanVid.length == 11) {
            videoCache[cleanVid]?.avatarUrl?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val cleanArtist = normalizeArtistKey(artistName)
        if (cleanArtist.isNotBlank()) {
            artistCache[cleanArtist]?.avatarUrl?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    fun getChannelId(videoId: String, artistName: String): String {
        val cleanVid = normalizeVideoId(videoId)
        if (cleanVid.length == 11) {
            videoCache[cleanVid]?.channelId?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val cleanArtist = normalizeArtistKey(artistName)
        if (cleanArtist.isNotBlank()) {
            artistCache[cleanArtist]?.channelId?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    private fun schedulePersist() {
        val target = cacheFile ?: return
        if (!persistScheduled.compareAndSet(false, true)) return
        ioScope.launch {
            kotlinx.coroutines.delay(1_500L)
            persistScheduled.set(false)
            runCatching {
                val root = JSONObject()
                val vids = JSONObject()
                videoCache.entries.take(MAX_VIDEO_ENTRIES).forEach { (k, v) ->
                    vids.put(k, JSONObject().apply {
                        if (v.channelId.isNotBlank()) put("id", v.channelId)
                        if (v.avatarUrl.isNotBlank()) put("av", v.avatarUrl)
                        if (v.channelName.isNotBlank()) put("n", v.channelName)
                    })
                }
                val arts = JSONObject()
                artistCache.entries.take(MAX_ARTIST_ENTRIES).forEach { (k, v) ->
                    arts.put(k, JSONObject().apply {
                        if (v.channelId.isNotBlank()) put("id", v.channelId)
                        if (v.avatarUrl.isNotBlank()) put("av", v.avatarUrl)
                        if (v.channelName.isNotBlank()) put("n", v.channelName)
                    })
                }
                root.put("videos", vids)
                root.put("artists", arts)
                target.writeText(root.toString(), Charsets.UTF_8)
            }
        }
    }
}
