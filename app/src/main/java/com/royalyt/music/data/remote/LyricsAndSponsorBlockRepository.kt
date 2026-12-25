package com.royalyt.music.data.remote

import com.royalyt.music.data.local.*
import com.royalyt.music.data.remote.*
import com.royalyt.music.data.repository.*
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.NotificationChannelManager

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class SyncedLyricLine(
    val timeMs: Long,
    val text: String
)

sealed class LyricsResult {
    data object Idle : LyricsResult()
    data object Loading : LyricsResult()
    data class Synced(
        val lines: List<SyncedLyricLine>,
        val trackName: String,
        val artistName: String
    ) : LyricsResult()
    data class Plain(
        val lyricsText: String,
        val trackName: String,
        val artistName: String
    ) : LyricsResult()
    data class NotFound(
        val message: String = "No lyrics available for this track"
    ) : LyricsResult()
}

data class SponsorSegment(
    val uuid: String,
    val category: String,
    val startMs: Long,
    val endMs: Long
) {
    val categoryDisplayLabel: String
        get() = when (category) {
            "sponsor" -> "Sponsor Ad"
            "selfpromo" -> "Promo Ad"
            "interaction" -> "Reminder"
            "intro" -> "Intro"
            "outro" -> "Outro"
            "music_offtopic" -> "Non-Music"
            else -> category.replaceFirstChar { it.uppercase() }
        }
}

/**
 * Fetches Live Synced Lyrics from LrcLib (`https://lrclib.net/api/`) and
 * SponsorBlock skip segments (`https://sponsor.ajay.app/api/skipSegments`)
 * with clean in-memory caching and graceful fallbacks.
 */
object LyricsAndSponsorBlockRepository {

    private const val LRCLIB_USER_AGENT = "RoyalYTMusic/1.0 (https://royalyt.music; Android)"
    private val ALL_SUPPORTED_SB_CATEGORIES = listOf(
        "sponsor",
        "selfpromo",
        "interaction",
        "intro",
        "outro",
        "music_offtopic"
    )

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val lyricsCache = ConcurrentHashMap<String, LyricsResult>()
    private val sponsorCache = ConcurrentHashMap<String, List<SponsorSegment>>()

    @Volatile
    private var offlineLyricsDir: File? = null

    fun initOfflineCache(context: Context) {
        offlineLyricsDir = File(context.applicationContext.filesDir, "lyrics_cache").apply {
            if (!exists()) mkdirs()
        }
    }

    suspend fun fetchLyrics(track: TrackEntity, forceRefresh: Boolean = false): LyricsResult = withContext(Dispatchers.IO) {
        val cacheKey = track.youtubeVideoId.ifBlank { track.id }
        if (!forceRefresh) {
            lyricsCache[cacheKey]?.let { cached ->
                if (cached !is LyricsResult.Loading && cached !is LyricsResult.NotFound) {
                    return@withContext cached
                }
            }
            readOfflineLyrics(cacheKey)?.let { diskCached ->
                lyricsCache[cacheKey] = diskCached
                return@withContext diskCached
            }
        } else {
            lyricsCache.remove(cacheKey)
        }

        val cleanTitle = cleanTrackTitleForLyrics(track.title)
        val cleanArtist = cleanArtistForLyrics(track.artist)

        // 1) Try exact LrcLib /api/get first
        val exactResult = fetchLrcLibExact(cleanTitle, cleanArtist, track.durationSec)
        if (exactResult is LyricsResult.Synced) {
            lyricsCache[cacheKey] = exactResult
            writeOfflineLyrics(cacheKey, exactResult)
            return@withContext exactResult
        }

        // 2) Try LrcLib /api/search with cleaned title + artist
        val searchQuery = listOf(cleanTitle, cleanArtist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val searchResult = fetchLrcLibSearch(searchQuery, track.durationSec)
        if (searchResult is LyricsResult.Synced) {
            lyricsCache[cacheKey] = searchResult
            writeOfflineLyrics(cacheKey, searchResult)
            return@withContext searchResult
        }

        // 3) Fallback: search by title alone if title + artist didn't yield synced lyrics
        val titleOnlyResult = if (cleanArtist.isNotBlank() && cleanTitle.length >= 3) {
            fetchLrcLibSearch(cleanTitle, track.durationSec)
        } else {
            null
        }

        // 4) Secondary open lyrics source fallback (lyrics.ovh) for Hindi/English/regional songs
        val secondaryPlainResult = if (titleOnlyResult !is LyricsResult.Synced &&
            exactResult !is LyricsResult.Plain &&
            searchResult !is LyricsResult.Plain &&
            cleanArtist.isNotBlank() &&
            cleanTitle.length >= 2
        ) {
            fetchLyricsOvhPlain(cleanArtist, cleanTitle)
        } else {
            null
        }

        val finalResult = when {
            titleOnlyResult is LyricsResult.Synced -> titleOnlyResult
            exactResult is LyricsResult.Plain -> exactResult
            searchResult is LyricsResult.Plain -> searchResult
            titleOnlyResult is LyricsResult.Plain -> titleOnlyResult
            secondaryPlainResult is LyricsResult.Plain -> secondaryPlainResult
            else -> LyricsResult.NotFound("No lyrics available for \"$cleanTitle\"")
        }

        if (finalResult is LyricsResult.Synced || finalResult is LyricsResult.Plain) {
            lyricsCache[cacheKey] = finalResult
            writeOfflineLyrics(cacheKey, finalResult)
        }
        finalResult
    }

    private fun fetchLyricsOvhPlain(artist: String, title: String): LyricsResult.Plain? {
        return try {
            val encodedArtist = URLEncoder.encode(artist, "UTF-8").replace("+", "%20")
            val encodedTitle = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
            val url = "https://api.lyrics.ovh/v1/$encodedArtist/$encodedTitle"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", LRCLIB_USER_AGENT)
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return null
                val text = JSONObject(body).optString("lyrics", "").trim()
                if (text.length < 20) return null
                LyricsResult.Plain(
                    lyricsText = text,
                    trackName = title,
                    artistName = artist
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun safeCacheFile(key: String): File? {
        val dir = offlineLyricsDir ?: return null
        val sanitized = key.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80)
        if (sanitized.isBlank()) return null
        return File(dir, "$sanitized.json")
    }

    private fun writeOfflineLyrics(key: String, result: LyricsResult) {
        try {
            val file = safeCacheFile(key) ?: return
            val json = JSONObject().apply {
                when (result) {
                    is LyricsResult.Synced -> {
                        put("type", "synced")
                        put("trackName", result.trackName)
                        put("artistName", result.artistName)
                        val arr = JSONArray()
                        for (line in result.lines) {
                            arr.put(JSONObject().apply {
                                put("t", line.timeMs)
                                put("s", line.text)
                            })
                        }
                        put("lines", arr)
                    }
                    is LyricsResult.Plain -> {
                        put("type", "plain")
                        put("trackName", result.trackName)
                        put("artistName", result.artistName)
                        put("text", result.lyricsText)
                    }
                    else -> return
                }
            }
            file.writeText(json.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun readOfflineLyrics(key: String): LyricsResult? {
        return try {
            val file = safeCacheFile(key) ?: return null
            if (!file.exists()) return null
            val json = JSONObject(file.readText(Charsets.UTF_8))
            val trackName = json.optString("trackName", "")
            val artistName = json.optString("artistName", "")
            when (json.optString("type", "")) {
                "synced" -> {
                    val arr = json.optJSONArray("lines") ?: return null
                    val lines = mutableListOf<SyncedLyricLine>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        lines.add(SyncedLyricLine(obj.optLong("t", 0L), obj.optString("s", "")))
                    }
                    if (lines.isEmpty()) null else LyricsResult.Synced(lines, trackName, artistName)
                }
                "plain" -> {
                    val text = json.optString("text", "")
                    if (text.isBlank()) null else LyricsResult.Plain(text, trackName, artistName)
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchLrcLibExact(
        trackName: String,
        artistName: String,
        durationSec: Int
    ): LyricsResult? {
        if (trackName.isBlank()) return null
        return try {
            val encodedTrack = URLEncoder.encode(trackName, "UTF-8")
            val encodedArtist = URLEncoder.encode(artistName, "UTF-8")
            val durationPart = if (durationSec in 20..1200) "&duration=$durationSec" else ""
            val url = "https://lrclib.net/api/get?track_name=$encodedTrack&artist_name=$encodedArtist$durationPart"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", LRCLIB_USER_AGENT)
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return null
                parseLrcLibJsonObject(JSONObject(body))
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchLrcLibSearch(query: String, targetDurationSec: Int): LyricsResult? {
        if (query.isBlank()) return null
        return try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val url = "https://lrclib.net/api/search?q=$encodedQuery"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", LRCLIB_USER_AGENT)
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank() || !body.trimStart().startsWith("[")) return null
                val arr = JSONArray(body)
                if (arr.length() == 0) return null

                var bestSynced: LyricsResult.Synced? = null
                var bestSyncedDiff = Int.MAX_VALUE
                var bestPlain: LyricsResult.Plain? = null

                for (i in 0 until arr.length().coerceAtMost(12)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val parsed = parseLrcLibJsonObject(obj) ?: continue
                    val dur = obj.optDouble("duration", 0.0).toInt()
                    val diff = if (targetDurationSec > 0 && dur > 0) {
                        kotlin.math.abs(dur - targetDurationSec)
                    } else {
                        100 + i
                    }
                    when (parsed) {
                        is LyricsResult.Synced -> {
                            if (diff < bestSyncedDiff) {
                                bestSynced = parsed
                                bestSyncedDiff = diff
                            }
                        }
                        is LyricsResult.Plain -> {
                            if (bestPlain == null) bestPlain = parsed
                        }
                        else -> Unit
                    }
                }
                bestSynced ?: bestPlain
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseLrcLibJsonObject(obj: JSONObject): LyricsResult? {
        val syncedRaw = obj.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        val plainRaw = obj.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        val trackName = obj.optString("trackName", obj.optString("name", ""))
        val artistName = obj.optString("artistName", "")

        if (!syncedRaw.isNullOrBlank()) {
            val parsedLines = parseLrcLines(syncedRaw)
            if (parsedLines.isNotEmpty()) {
                return LyricsResult.Synced(
                    lines = parsedLines,
                    trackName = trackName,
                    artistName = artistName
                )
            }
        }
        if (!plainRaw.isNullOrBlank()) {
            return LyricsResult.Plain(
                lyricsText = plainRaw.trim(),
                trackName = trackName,
                artistName = artistName
            )
        }
        return null
    }

    fun parseLrcLines(lrcContent: String): List<SyncedLyricLine> {
        val timestampRegex = Regex("""\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?]""")
        val result = mutableListOf<SyncedLyricLine>()

        lrcContent.lineSequence().forEach { rawLine ->
            val matches = timestampRegex.findAll(rawLine).toList()
            if (matches.isEmpty()) return@forEach
            val text = rawLine.replace(timestampRegex, "").trim()
            if (text.isBlank()) return@forEach

            for (m in matches) {
                val mins = m.groupValues[1].toLongOrNull() ?: continue
                val secs = m.groupValues[2].toLongOrNull() ?: continue
                val fracStr = m.groupValues.getOrNull(3).orEmpty()
                val millis = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                val totalMs = (mins * 60_000L) + (secs * 1_000L) + millis
                result.add(SyncedLyricLine(timeMs = totalMs, text = text))
            }
        }
        return result.sortedBy { it.timeMs }
    }

    fun cleanTrackTitleForLyrics(rawTitle: String): String {
        var cleaned = rawTitle
            .replace(Regex("""\s*[\(\[](?:Official|Lyric|Music|Audio|Video|Full|HD|4K|Remix|Live|Visualizer|Slowed|Reverb|Status|Shorts|Song|With Lyrics|Jukebox)[^\)\]]*[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[\|\-–—]\s*(?:Official|Full|Audio|Video|T-Series|Zee Music|Sony Music|YRF|Saregama|Speed Records|Desi Music|Wave Music|Tips Official|VEVO).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\b(?:ft\.?|feat\.?)\s+.*$""", RegexOption.IGNORE_CASE), "")
            .trim()
        // If YouTube title is "Artist - Song Name", keep right side when concise
        if (cleaned.contains(" - ")) {
            val parts = cleaned.split(" - ", limit = 2)
            if (parts.size == 2 && parts[1].trim().length >= 3) {
                cleaned = parts[1].trim()
            }
        }
        return cleaned.replace(Regex("\\s+"), " ").trim().ifBlank { rawTitle.trim() }
    }

    fun cleanArtistForLyrics(rawArtist: String): String {
        return rawArtist
            .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\b(?:VEVO|Official|Music|Records|Channel|Entertainment)\b""", RegexOption.IGNORE_CASE), "")
            .split(",", "&", "x", "feat.", "ft.")
            .firstOrNull()
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
    }

    /**
     * Fetches SponsorBlock segments for [videoId] and filters them by [enabledCategories].
     * All supported categories are fetched once per videoId and cached in memory.
     */
    suspend fun fetchSponsorSegments(
        videoId: String,
        enabledCategories: Set<String>
    ): List<SponsorSegment> = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.length < 8 || enabledCategories.isEmpty()) return@withContext emptyList()

        val allSegments = sponsorCache[cleanId] ?: run {
            val fetched = fetchAllSponsorSegmentsFromApi(cleanId)
            sponsorCache[cleanId] = fetched
            fetched
        }

        allSegments
            .filter { it.category in enabledCategories }
            .sortedBy { it.startMs }
    }

    private fun fetchAllSponsorSegmentsFromApi(videoId: String): List<SponsorSegment> {
        return try {
            val categoriesJson = JSONArray(ALL_SUPPORTED_SB_CATEGORIES).toString()
            val encodedCategories = URLEncoder.encode(categoriesJson, "UTF-8")
            val encodedVideoId = URLEncoder.encode(videoId, "UTF-8")
            val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$encodedVideoId&categories=$encodedCategories"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", LRCLIB_USER_AGENT)
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty()
                if (body.isBlank() || !body.trimStart().startsWith("[")) return emptyList()
                val arr = JSONArray(body)
                val segments = mutableListOf<SponsorSegment>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val category = obj.optString("category", "").trim()
                    val uuid = obj.optString("UUID", "${videoId}_$i")
                    val segArr = obj.optJSONArray("segment") ?: continue
                    if (segArr.length() < 2) continue
                    val startSec = segArr.optDouble(0, -1.0)
                    val endSec = segArr.optDouble(1, -1.0)
                    if (startSec >= 0.0 && endSec > startSec + 1.0) {
                        segments.add(
                            SponsorSegment(
                                uuid = uuid,
                                category = category,
                                startMs = (startSec * 1000.0).toLong(),
                                endMs = (endSec * 1000.0).toLong()
                            )
                        )
                    }
                }
                segments.sortedBy { it.startMs }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
