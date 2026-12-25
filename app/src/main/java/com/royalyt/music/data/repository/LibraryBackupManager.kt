package com.royalyt.music.data.repository

import com.royalyt.music.data.local.*
import com.royalyt.music.data.remote.*
import com.royalyt.music.data.repository.*
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.NotificationChannelManager

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BackupSummary(
    val trackCount: Int,
    val likedCount: Int,
    val playlistCount: Int,
    val historyCount: Int,
    val listeningEventCount: Int
)

/**
 * Schema-validated JSON Export & Restore manager for Royal YT Music libraries:
 * playlists/folders, liked songs, Watch Later, play history, listening stats events,
 * and user preferences — merging safely without clobbering existing local download paths.
 */
object LibraryBackupManager {

    private const val CURRENT_SCHEMA_VERSION = 1

    suspend fun exportBackupJson(
        musicDao: MusicDao,
        prefs: UserAppPrefs
    ): String = withContext(Dispatchers.IO) {
        val tracks = musicDao.getAllTracksOnce()
        val folders = musicDao.getAllFoldersOnce()
        val crossRefs = musicDao.getAllFolderCrossRefsOnce()
        val playHistory = musicDao.getAllPlayHistoryOnce()
        val listeningEvents = musicDao.getAllListeningEventsOnce()
        val downloadQueue = musicDao.getDownloadQueueOnce()

        val folderNameById = folders.associate { it.folderId to it.name }

        val root = JSONObject().apply {
            put("app", "Royal YT Music")
            put("schemaVersion", CURRENT_SCHEMA_VERSION)
            put("exportedAt", System.currentTimeMillis())

            put("preferences", JSONObject().apply {
                put("appearanceMode", prefs.appearanceMode.id)
                put("hybridEngineMode", prefs.hybridEngineMode.id)
                put("doubleTapSeekSeconds", prefs.doubleTapSeekSeconds)
                put("restrictedMode", prefs.restrictedMode)
                put("breakReminderEnabled", prefs.breakReminderEnabled)
                put("breakReminderMinutes", prefs.breakReminderMinutes)
                put("mobileQualityPref", prefs.mobileQualityPref.id)
                put("wifiQualityPref", prefs.wifiQualityPref.id)
                put("backgroundPlaybackMode", prefs.backgroundPlaybackMode.id)
                put("defaultPlayerMode", prefs.defaultPlayerMode.id)
                put("downloadFormat", prefs.downloadFormat.id)
                put("downloadOverWifiOnly", prefs.downloadOverWifiOnly)
                put("alsoSaveToMediaStore", prefs.alsoSaveToMediaStore)
                put("pauseWatchHistory", prefs.pauseWatchHistory)
                put("pauseSearchHistory", prefs.pauseSearchHistory)
                put("captionsEnabled", prefs.captionsEnabled)
                put("captionSize", prefs.captionSize.id)
                put("crossfadeSeconds", prefs.crossfadeSeconds)
                put("sponsorBlockEnabled", prefs.sponsorBlockEnabled)
                put("sponsorBlockCategories", JSONArray(prefs.sponsorBlockCategories.toList()))
                put("adaptiveQualityPolicy", prefs.adaptiveQualityPolicy.id)
                put("audioOnlyOnMobileData", prefs.audioOnlyOnMobileData)
                put("bluetoothAutoResumeEnabled", prefs.bluetoothAutoResumeEnabled)
                put("subscribedChannels", JSONArray(prefs.subscribedChannels.toList()))
                put("dislikedVideoIds", JSONArray(prefs.dislikedVideoIds.toList()))
            })

            put("tracks", JSONArray().apply {
                tracks.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("youtubeVideoId", t.youtubeVideoId)
                        put("title", t.title)
                        put("artist", t.artist)
                        put("album", t.album)
                        put("durationSec", t.durationSec)
                        put("thumbnailUrl", t.thumbnailUrl)
                        put("remoteAudioUrl", t.remoteAudioUrl)
                        put("isFavorite", t.isFavorite)
                        put("isSavedWatchLater", t.isSavedWatchLater)
                        put("category", t.category)
                        put("bitrateKbps", t.bitrateKbps)
                        put("playCount", t.playCount)
                        put("lastPlayedAt", t.lastPlayedAt)
                    })
                }
            })

            put("folders", JSONArray().apply {
                folders.forEach { f ->
                    put(JSONObject().apply {
                        put("name", f.name)
                        put("description", f.description)
                        put("isSystemDefault", f.isSystemDefault)
                        put("createdAt", f.createdAt)
                    })
                }
            })

            put("folderTracks", JSONArray().apply {
                crossRefs.forEach { ref ->
                    val folderName = folderNameById[ref.folderId] ?: return@forEach
                    put(JSONObject().apply {
                        put("folderName", folderName)
                        put("trackId", ref.trackId)
                        put("addedAt", ref.addedAt)
                    })
                }
            })

            put("playHistory", JSONArray().apply {
                playHistory.forEach { h ->
                    put(JSONObject().apply {
                        put("trackId", h.trackId)
                        put("title", h.title)
                        put("artist", h.artist)
                        put("thumbnailUrl", h.thumbnailUrl)
                        put("durationSec", h.durationSec)
                        put("playedAt", h.playedAt)
                    })
                }
            })

            put("listeningEvents", JSONArray().apply {
                listeningEvents.forEach { ev ->
                    put(JSONObject().apply {
                        put("trackId", ev.trackId)
                        put("youtubeVideoId", ev.youtubeVideoId)
                        put("title", ev.title)
                        put("artist", ev.artist)
                        put("thumbnailUrl", ev.thumbnailUrl)
                        put("durationPlayedSec", ev.durationPlayedSec)
                        put("playedAt", ev.playedAt)
                    })
                }
            })

            put("downloadQueue", JSONArray().apply {
                downloadQueue.forEach { q ->
                    put(JSONObject().apply {
                        put("trackId", q.trackId)
                        put("youtubeVideoId", q.youtubeVideoId)
                        put("title", q.title)
                        put("artist", q.artist)
                        put("album", q.album)
                        put("thumbnailUrl", q.thumbnailUrl)
                        put("durationSec", q.durationSec)
                        put("remoteAudioUrl", q.remoteAudioUrl)
                        put("category", q.category)
                        put("folderId", q.folderId)
                        put("folderName", q.folderName)
                        put("formatId", q.formatOptionId)
                        put("status", q.status)
                        put("retryCount", q.retryCount)
                        put("failureReason", q.errorReason)
                        put("enqueuedAt", q.queuedAt)
                    })
                }
            })
        }

        root.toString(2)
    }

    suspend fun restoreBackupJson(
        rawJson: String,
        musicDao: MusicDao,
        prefsRepo: UserPreferencesRepository
    ): Result<BackupSummary> = withContext(Dispatchers.IO) {
        try {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank() || !trimmed.startsWith("{")) {
                return@withContext Result.failure(IllegalArgumentException("Invalid backup file format"))
            }
            val root = JSONObject(trimmed)
            val schemaVersion = root.optInt("schemaVersion", -1)
            if (schemaVersion !in 1..CURRENT_SCHEMA_VERSION) {
                return@withContext Result.failure(
                    IllegalArgumentException("Unsupported backup schema version ($schemaVersion)")
                )
            }

            // 1) Merge tracks safely (preserve existing local download paths on this device)
            val tracksArr = root.optJSONArray("tracks") ?: JSONArray()
            var restoredTracks = 0
            var likedCount = 0
            for (i in 0 until tracksArr.length()) {
                val obj = tracksArr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val videoId = obj.optString("youtubeVideoId", "").trim()
                val title = obj.optString("title", "").trim()
                if (id.isEmpty() || videoId.isEmpty() || title.isEmpty()) continue

                val existing = musicDao.getTrackById(id)
                val incomingFav = obj.optBoolean("isFavorite", false)
                val incomingWatchLater = obj.optBoolean("isSavedWatchLater", false)
                if (incomingFav) likedCount++

                val merged = if (existing != null) {
                    existing.copy(
                        isFavorite = existing.isFavorite || incomingFav,
                        isSavedWatchLater = existing.isSavedWatchLater || incomingWatchLater,
                        playCount = maxOf(existing.playCount, obj.optInt("playCount", 0)),
                        lastPlayedAt = maxOf(existing.lastPlayedAt, obj.optLong("lastPlayedAt", 0L))
                    )
                } else {
                    TrackEntity(
                        id = id,
                        youtubeVideoId = videoId,
                        title = title,
                        artist = obj.optString("artist", "YouTube"),
                        album = obj.optString("album", "YouTube"),
                        durationSec = obj.optInt("durationSec", -1),
                        thumbnailUrl = obj.optString("thumbnailUrl", "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"),
                        remoteAudioUrl = obj.optString("remoteAudioUrl", "yt_stream://$videoId"),
                        isFavorite = incomingFav,
                        isSavedWatchLater = incomingWatchLater,
                        category = obj.optString("category", "Restored"),
                        bitrateKbps = obj.optInt("bitrateKbps", 320),
                        playCount = obj.optInt("playCount", 0),
                        lastPlayedAt = obj.optLong("lastPlayedAt", 0L)
                    )
                }
                musicDao.upsertTrack(merged)
                restoredTracks++
            }

            // 2) Merge folders / playlists by name
            val foldersArr = root.optJSONArray("folders") ?: JSONArray()
            val folderIdByLowerName = HashMap<String, Long>()
            musicDao.getAllFoldersOnce().forEach { existing ->
                folderIdByLowerName[existing.name.lowercase()] = existing.folderId
            }

            var playlistCount = 0
            for (i in 0 until foldersArr.length()) {
                val obj = foldersArr.optJSONObject(i) ?: continue
                val name = obj.optString("name", "").trim()
                if (name.isEmpty()) continue
                val key = name.lowercase()
                if (!folderIdByLowerName.containsKey(key)) {
                    val insertedId = musicDao.insertFolder(
                        FolderEntity(
                            name = name,
                            description = obj.optString("description", "Restored Playlist"),
                            isSystemDefault = obj.optBoolean("isSystemDefault", false),
                            createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                    folderIdByLowerName[key] = insertedId
                }
                playlistCount++
            }

            // 3) Merge folder-track cross refs
            val refsArr = root.optJSONArray("folderTracks") ?: JSONArray()
            for (i in 0 until refsArr.length()) {
                val obj = refsArr.optJSONObject(i) ?: continue
                val folderName = obj.optString("folderName", "").trim()
                val trackId = obj.optString("trackId", "").trim()
                if (folderName.isEmpty() || trackId.isEmpty()) continue
                val folderId = folderIdByLowerName[folderName.lowercase()] ?: continue
                musicDao.addTrackToFolder(
                    FolderTrackCrossRef(
                        folderId = folderId,
                        trackId = trackId,
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis())
                    )
                )
            }

            // 4) Merge play history without duplicating identical timestamps
            val existingHistoryKeys = musicDao.getAllPlayHistoryOnce()
                .map { "${it.trackId}_${it.playedAt}" }
                .toHashSet()
            val historyArr = root.optJSONArray("playHistory") ?: JSONArray()
            var historyRestored = 0
            for (i in 0 until historyArr.length()) {
                val obj = historyArr.optJSONObject(i) ?: continue
                val trackId = obj.optString("trackId", "").trim()
                val playedAt = obj.optLong("playedAt", 0L)
                if (trackId.isEmpty() || playedAt <= 0L) continue
                val key = "${trackId}_$playedAt"
                if (existingHistoryKeys.add(key)) {
                    musicDao.insertPlayHistory(
                        PlayHistoryEntity(
                            trackId = trackId,
                            title = obj.optString("title", "Unknown"),
                            artist = obj.optString("artist", "YouTube"),
                            thumbnailUrl = obj.optString("thumbnailUrl", ""),
                            durationSec = obj.optInt("durationSec", -1),
                            playedAt = playedAt
                        )
                    )
                    historyRestored++
                }
            }

            // 5) Merge listening events without duplicating timestamps
            val existingEventKeys = musicDao.getAllListeningEventsOnce()
                .map { "${it.trackId}_${it.playedAt}_${it.durationPlayedSec}" }
                .toHashSet()
            val eventsArr = root.optJSONArray("listeningEvents") ?: JSONArray()
            var eventsRestored = 0
            for (i in 0 until eventsArr.length()) {
                val obj = eventsArr.optJSONObject(i) ?: continue
                val trackId = obj.optString("trackId", "").trim()
                val playedAt = obj.optLong("playedAt", 0L)
                val sec = obj.optInt("durationPlayedSec", 0)
                if (trackId.isEmpty() || playedAt <= 0L || sec <= 0) continue
                val key = "${trackId}_${playedAt}_$sec"
                if (existingEventKeys.add(key)) {
                    musicDao.insertListeningEvent(
                        ListeningEventEntity(
                            trackId = trackId,
                            youtubeVideoId = obj.optString("youtubeVideoId", trackId.removePrefix("yt_")),
                            title = obj.optString("title", "Unknown"),
                            artist = obj.optString("artist", "YouTube"),
                            thumbnailUrl = obj.optString("thumbnailUrl", ""),
                            durationPlayedSec = sec,
                            playedAt = playedAt
                        )
                    )
                    eventsRestored++
                }
            }

            // 6) Restore user preferences if present
            root.optJSONObject("preferences")?.let { p ->
                val sbCats = mutableSetOf<String>()
                p.optJSONArray("sponsorBlockCategories")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optString(i)?.takeIf { it.isNotBlank() }?.let { sbCats.add(it) }
                    }
                }
                val subs = mutableSetOf<String>()
                p.optJSONArray("subscribedChannels")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optString(i)?.takeIf { it.isNotBlank() }?.let { subs.add(it) }
                    }
                }
                val dislikes = mutableSetOf<String>()
                p.optJSONArray("dislikedVideoIds")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optString(i)?.takeIf { it.isNotBlank() }?.let { dislikes.add(it) }
                    }
                }

                prefsRepo.restorePreferencesSnapshot(
                    UserAppPrefs(
                        appearanceMode = AppearanceMode.fromId(p.optString("appearanceMode")),
                        hybridEngineMode = HybridEngineMode.fromId(p.optString("hybridEngineMode")),
                        doubleTapSeekSeconds = p.optInt("doubleTapSeekSeconds", 10),
                        restrictedMode = p.optBoolean("restrictedMode", false),
                        breakReminderEnabled = p.optBoolean("breakReminderEnabled", false),
                        breakReminderMinutes = p.optInt("breakReminderMinutes", 60),
                        mobileQualityPref = VideoQualityPref.fromId(p.optString("mobileQualityPref")),
                        wifiQualityPref = VideoQualityPref.fromId(p.optString("wifiQualityPref")),
                        backgroundPlaybackMode = BackgroundPlaybackMode.fromId(p.optString("backgroundPlaybackMode")),
                        defaultPlayerMode = PlayerMediaMode.fromId(p.optString("defaultPlayerMode")),
                        downloadFormat = DownloadFormatOption.fromId(p.optString("downloadFormat")),
                        downloadOverWifiOnly = p.optBoolean("downloadOverWifiOnly", false),
                        alsoSaveToMediaStore = p.optBoolean("alsoSaveToMediaStore", true),
                        pauseWatchHistory = p.optBoolean("pauseWatchHistory", false),
                        pauseSearchHistory = p.optBoolean("pauseSearchHistory", false),
                        captionsEnabled = p.optBoolean("captionsEnabled", false),
                        captionSize = CaptionSizeOption.fromId(p.optString("captionSize")),
                        crossfadeSeconds = p.optInt("crossfadeSeconds", 0),
                        sponsorBlockEnabled = p.optBoolean("sponsorBlockEnabled", true),
                        sponsorBlockCategories = sbCats.ifEmpty { UserAppPrefs.DEFAULT_SPONSOR_BLOCK_CATEGORIES },
                        adaptiveQualityPolicy = AdaptiveQualityPolicy.fromId(p.optString("adaptiveQualityPolicy")),
                        audioOnlyOnMobileData = p.optBoolean("audioOnlyOnMobileData", false),
                        bluetoothAutoResumeEnabled = p.optBoolean("bluetoothAutoResumeEnabled", true),
                        subscribedChannels = subs,
                        dislikedVideoIds = dislikes
                    )
                )
            }

            // 7) Restore persisted download_queue items if present
            val queueArr = root.optJSONArray("downloadQueue") ?: JSONArray()
            for (i in 0 until queueArr.length()) {
                val obj = queueArr.optJSONObject(i) ?: continue
                val trackId = obj.optString("trackId", "").trim()
                if (trackId.isEmpty()) continue
                val existingTrack = musicDao.getTrackById(trackId)
                if (existingTrack?.isDownloaded == true) continue
                val folderName = obj.optString("folderName", "Favorites").ifBlank { "Favorites" }
                val folderId = folderIdByLowerName[folderName.lowercase()]
                    ?: obj.optLong("folderId", 1L).coerceAtLeast(1L)
                val videoId = obj.optString("youtubeVideoId", existingTrack?.youtubeVideoId ?: trackId.removePrefix("yt_"))
                musicDao.upsertDownloadQueueItem(
                    DownloadQueueEntity(
                        trackId = trackId,
                        youtubeVideoId = videoId,
                        title = obj.optString("title", existingTrack?.title ?: "YouTube Track"),
                        artist = obj.optString("artist", existingTrack?.artist ?: "YouTube"),
                        album = obj.optString("album", existingTrack?.album ?: "YouTube"),
                        thumbnailUrl = obj.optString("thumbnailUrl", existingTrack?.thumbnailUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"),
                        durationSec = obj.optInt("durationSec", existingTrack?.durationSec ?: -1),
                        remoteAudioUrl = obj.optString("remoteAudioUrl", existingTrack?.remoteAudioUrl ?: "yt_stream://$videoId"),
                        category = obj.optString("category", existingTrack?.category ?: "Restored"),
                        folderId = folderId,
                        folderName = folderName,
                        formatOptionId = obj.optString("formatId", DownloadFormatOption.MP3_HIGH_160.id),
                        status = obj.optString("status", DownloadQueueItemStatus.QUEUED.name),
                        errorReason = obj.optString("failureReason", ""),
                        retryCount = obj.optInt("retryCount", 0),
                        queuedAt = obj.optLong("enqueuedAt", System.currentTimeMillis())
                    )
                )
            }

            Result.success(
                BackupSummary(
                    trackCount = restoredTracks,
                    likedCount = likedCount,
                    playlistCount = playlistCount,
                    historyCount = historyRestored,
                    listeningEventCount = eventsRestored
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
