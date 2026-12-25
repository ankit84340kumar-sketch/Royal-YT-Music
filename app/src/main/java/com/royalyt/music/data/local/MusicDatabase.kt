package com.royalyt.music.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

enum class RepeatMode {
    OFF, ALL, ONE
}

enum class AudioQuality(val label: String, val bitrateKbps: Int, val badge: String) {
    DATA_SAVER("Data Saver (64 kbps)", 64, "Audio 64k"),
    STANDARD_MP3("Standard (128 kbps)", 128, "Audio 128k"),
    HIGH_QUALITY("High Quality (256 kbps)", 256, "Audio 256k")
}

@Immutable
@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val youtubeVideoId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val thumbnailUrl: String,
    val remoteAudioUrl: String,
    val localFilePath: String? = null,
    val isDownloaded: Boolean = false,
    val downloadedFolderName: String? = null,
    val fileSizeBytes: Long = 0L,
    val isFavorite: Boolean = false,
    val isSavedWatchLater: Boolean = false,
    val downloadedMediaType: String = "Audio 160k",
    val category: String = "Trending",
    val bitrateKbps: Int = 256,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val downloadedAt: Long = 0L,
    val lastPositionSec: Int = 0,
    val downloadedMimeType: String = "",
    val mediaStoreUri: String? = null,
    val viewCountText: String = "",
    val publishedAgeText: String = ""
) {
    val isLocal: Boolean
        get() = id.startsWith("local_") || remoteAudioUrl.startsWith("content://") || remoteAudioUrl.startsWith("file://")
}

@Immutable
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val folderId: Long = 0L,
    val name: String,
    val description: String,
    val isSystemDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "folder_tracks",
    primaryKeys = ["folderId", "trackId"]
)
data class FolderTrackCrossRef(
    val folderId: Long,
    val trackId: String,
    val localFolderFilePath: String? = null,
    val addedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "play_history")
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val historyId: Long = 0L,
    val trackId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String,
    val durationSec: Int,
    val playedAt: Long = System.currentTimeMillis(),
    val accountKey: String = "guest"
)

@Immutable
@Entity(
    tableName = "search_history",
    primaryKeys = ["accountKey", "query"]
)
data class SearchHistoryEntity(
    val query: String,
    val timestamp: Long = System.currentTimeMillis(),
    val accountKey: String = "guest"
)

@Immutable
@Entity(tableName = "listening_events")
data class ListeningEventEntity(
    @PrimaryKey(autoGenerate = true) val eventId: Long = 0L,
    val trackId: String,
    val youtubeVideoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String,
    val durationPlayedSec: Int,
    val playedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "download_queue")
data class DownloadQueueEntity(
    @PrimaryKey val trackId: String,
    val youtubeVideoId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val thumbnailUrl: String,
    val durationSec: Int,
    val remoteAudioUrl: String,
    val category: String,
    val folderId: Long,
    val folderName: String,
    val formatOptionId: String,
    val status: String = "QUEUED",
    val errorReason: String = "",
    val retryCount: Int = 0,
    val queuedAt: Long = System.currentTimeMillis()
) {
    val formatId: String
        get() = formatOptionId

    fun toTrackEntity(): TrackEntity = TrackEntity(
        id = trackId,
        youtubeVideoId = youtubeVideoId,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        thumbnailUrl = thumbnailUrl,
        remoteAudioUrl = remoteAudioUrl,
        category = category
    )
}

@Immutable
@Entity(tableName = "like_history")
data class LikeHistoryEntity(
    @PrimaryKey val targetId: String,
    val targetType: String = "TRACK",
    val youtubeVideoId: String = "",
    val title: String,
    val artist: String,
    val thumbnailUrl: String = "",
    val durationSec: Int = 0,
    val likedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "share_history")
data class ShareHistoryEntity(
    @PrimaryKey(autoGenerate = true) val shareId: Long = 0L,
    val targetId: String,
    val youtubeVideoId: String = "",
    val title: String,
    val artist: String = "",
    val thumbnailUrl: String = "",
    val shareUrl: String,
    val shareAction: String = "Share",
    val sharedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "comment_history")
data class CommentHistoryEntity(
    @PrimaryKey val commentId: String,
    val targetId: String,
    val targetTitle: String = "",
    val authorName: String = "Guest",
    val authorEmail: String = "guest",
    val text: String,
    val isCommunityPost: Boolean = false,
    val parentCommentId: String? = null,
    val likeCount: Int = 1,
    val isLiked: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "download_history")
data class DownloadHistoryEntity(
    @PrimaryKey(autoGenerate = true) val downloadId: Long = 0L,
    val trackId: String,
    val youtubeVideoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String,
    val formatBadge: String,
    val fileSizeBytes: Long = 0L,
    val folderName: String = "Downloads",
    val localFilePath: String? = null,
    val status: String = "COMPLETED",
    val errorReason: String = "",
    val downloadedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "video_playback_settings")
data class VideoPlaybackSettingsEntity(
    @PrimaryKey val videoId: String,
    val aspectMode: String = "FIT",
    val subtitleLang: String = "orig",
    val audioLang: String = "",
    val subtitleDelayMs: Long = 0L,
    val audioDelayMs: Long = 0L,
    val lastPositionMs: Long = 0L,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Dao
interface MusicDao {
    @Query("SELECT * FROM tracks ORDER BY isDownloaded DESC, playCount DESC, title ASC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isDownloaded = 1 ORDER BY downloadedAt DESC")
    fun observeDownloadedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isFavorite = 1 ORDER BY lastPlayedAt DESC, title ASC")
    fun observeFavoriteTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isSavedWatchLater = 1 ORDER BY lastPlayedAt DESC, title ASC")
    fun observeWatchLaterTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE playCount > 0 ORDER BY lastPlayedAt DESC")
    fun observeRecentlyPlayedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC")
    fun observeMostPlayedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :trackId LIMIT 1")
    suspend fun getTrackById(trackId: String): TrackEntity?

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksOnce(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE isDownloaded = 1")
    suspend fun getDownloadedTracksOnce(): List<TrackEntity>

    @Query("SELECT COUNT(*) FROM tracks")
    suspend fun getTrackCount(): Int

    @Query("SELECT * FROM tracks WHERE id IN (:ids)")
    suspend fun getTracksByIds(ids: List<String>): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: TrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrackIgnore(track: TrackEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTracksIgnore(tracks: List<TrackEntity>)

    @Query(
        "UPDATE tracks SET isDownloaded = :isDownloaded, localFilePath = :localPath, " +
            "downloadedFolderName = :folderName, fileSizeBytes = :fileSize, downloadedAt = :timestamp, " +
            "bitrateKbps = :bitrate, downloadedMediaType = :mediaType, downloadedMimeType = :mimeType, " +
            "mediaStoreUri = :mediaStoreUri WHERE id = :trackId"
    )
    suspend fun updateDownloadStatus(
        trackId: String,
        isDownloaded: Boolean,
        localPath: String?,
        folderName: String?,
        fileSize: Long,
        bitrate: Int,
        timestamp: Long = System.currentTimeMillis(),
        mediaType: String = "Audio 160k",
        mimeType: String = "",
        mediaStoreUri: String? = null
    )

    @Query("UPDATE tracks SET mediaStoreUri = :mediaStoreUri WHERE id = :trackId")
    suspend fun updateMediaStoreUri(trackId: String, mediaStoreUri: String?)

    @Query(
        "UPDATE tracks SET isDownloaded = 0, localFilePath = NULL, downloadedFolderName = NULL, " +
            "fileSizeBytes = 0, downloadedAt = 0, downloadedMimeType = '', mediaStoreUri = NULL WHERE id = :trackId"
    )
    suspend fun clearDownloadStatus(trackId: String)

    @Query("UPDATE tracks SET isFavorite = :isFavorite WHERE id = :trackId")
    suspend fun updateFavoriteStatus(trackId: String, isFavorite: Boolean)

    @Query("UPDATE tracks SET isSavedWatchLater = :isSaved WHERE id = :trackId")
    suspend fun updateWatchLaterStatus(trackId: String, isSaved: Boolean)

    @Query("UPDATE tracks SET playCount = playCount + 1, lastPlayedAt = :timestamp WHERE id = :trackId")
    suspend fun incrementPlayCount(trackId: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE tracks SET lastPositionSec = :positionSec WHERE id = :trackId")
    suspend fun updateTrackPlaybackProgress(trackId: String, positionSec: Int)

    @Query("UPDATE tracks SET durationSec = :durationSec WHERE id = :trackId")
    suspend fun updateTrackDuration(trackId: String, durationSec: Int)

    @Query("UPDATE tracks SET playCount = 0, lastPlayedAt = 0, lastPositionSec = 0")
    suspend fun resetAllPlayCounts()

    @Query("SELECT * FROM download_queue ORDER BY queuedAt ASC")
    fun observeDownloadQueue(): Flow<List<DownloadQueueEntity>>

    @Query("SELECT * FROM download_queue ORDER BY queuedAt ASC")
    suspend fun getDownloadQueueOnce(): List<DownloadQueueEntity>

    @Query("SELECT * FROM download_queue WHERE trackId = :trackId LIMIT 1")
    suspend fun getDownloadQueueItemById(trackId: String): DownloadQueueEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownloadQueueItem(item: DownloadQueueEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownloadQueueItems(items: List<DownloadQueueEntity>)

    @Query("UPDATE download_queue SET status = :status, errorReason = :errorReason, retryCount = :retryCount WHERE trackId = :trackId")
    suspend fun updateDownloadQueueStatus(
        trackId: String,
        status: String,
        errorReason: String = "",
        retryCount: Int = 0
    )

    @Query("DELETE FROM download_queue WHERE trackId = :trackId")
    suspend fun deleteDownloadQueueItem(trackId: String)

    @Query("DELETE FROM download_queue WHERE status = :status")
    suspend fun deleteDownloadQueueByStatus(status: String)

    @Query("DELETE FROM download_queue")
    suspend fun clearDownloadQueue()

    @Query("SELECT * FROM play_history ORDER BY playedAt DESC")
    fun observePlayHistoryLog(): Flow<List<PlayHistoryEntity>>

    @Query("SELECT * FROM play_history WHERE accountKey = :accountKey ORDER BY playedAt DESC")
    fun observePlayHistoryLogForAccount(accountKey: String): Flow<List<PlayHistoryEntity>>

    @Query("SELECT COUNT(*) FROM play_history WHERE accountKey = :accountKey")
    suspend fun getPlayHistoryCountForAccount(accountKey: String): Int

    @Query("SELECT * FROM play_history ORDER BY playedAt DESC LIMIT 500")
    suspend fun getAllPlayHistoryOnce(): List<PlayHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlayHistory(entry: PlayHistoryEntity)

    @Query("DELETE FROM play_history WHERE historyId = :historyId")
    suspend fun deletePlayHistoryEntry(historyId: Long)

    @Query("DELETE FROM play_history WHERE accountKey = :accountKey")
    suspend fun clearPlayHistoryForAccount(accountKey: String)

    @Query("DELETE FROM play_history")
    suspend fun clearAllPlayHistory()

    @Query("SELECT * FROM listening_events ORDER BY playedAt DESC")
    fun observeAllListeningEvents(): Flow<List<ListeningEventEntity>>

    @Query("SELECT * FROM listening_events ORDER BY playedAt DESC LIMIT 2000")
    suspend fun getAllListeningEventsOnce(): List<ListeningEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertListeningEvent(event: ListeningEventEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertListeningEventsIgnore(events: List<ListeningEventEntity>)

    @Query("DELETE FROM listening_events")
    suspend fun clearAllListeningEvents()

    @Query("SELECT * FROM folders ORDER BY isSystemDefault DESC, createdAt ASC")
    fun observeFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY isSystemDefault DESC, createdAt ASC")
    suspend fun getAllFoldersOnce(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE folderId = :folderId LIMIT 1")
    suspend fun getFolderById(folderId: Long): FolderEntity?

    @Query("SELECT * FROM folders WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getFolderByNameOnce(name: String): FolderEntity?

    @Query("SELECT COUNT(*) FROM folders")
    suspend fun getFolderCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: FolderEntity): Long

    @Query("UPDATE folders SET name = :newName WHERE folderId = :folderId AND isSystemDefault = 0")
    suspend fun renameFolder(folderId: Long, newName: String)

    @Query("DELETE FROM folders WHERE folderId = :folderId")
    suspend fun deleteFolder(folderId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addTrackToFolder(crossRef: FolderTrackCrossRef)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolderCrossRefs(crossRefs: List<FolderTrackCrossRef>)

    @Query("SELECT * FROM folder_tracks WHERE folderId = :folderId")
    suspend fun getCrossRefsForFolderOnce(folderId: Long): List<FolderTrackCrossRef>

    @Query("DELETE FROM folder_tracks WHERE folderId = :folderId AND trackId = :trackId")
    suspend fun removeTrackFromFolder(folderId: Long, trackId: String)

    @Query("SELECT * FROM folder_tracks")
    fun observeAllFolderCrossRefs(): Flow<List<FolderTrackCrossRef>>

    @Query("SELECT * FROM folder_tracks")
    suspend fun getAllFolderCrossRefsOnce(): List<FolderTrackCrossRef>

    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT 50")
    fun observeSearchHistory(): Flow<List<SearchHistoryEntity>>

    @Query("SELECT * FROM search_history WHERE accountKey = :accountKey ORDER BY timestamp DESC LIMIT 50")
    fun observeSearchHistoryForAccount(accountKey: String): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSearchQuery(item: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun deleteSearchQuery(query: String)

    @Query("DELETE FROM search_history WHERE accountKey = :accountKey AND query = :query")
    suspend fun deleteSearchQueryForAccount(accountKey: String, query: String)

    @Query("DELETE FROM search_history WHERE accountKey = :accountKey")
    suspend fun clearSearchHistoryForAccount(accountKey: String)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    @Query("SELECT * FROM like_history ORDER BY likedAt DESC")
    fun observeLikeHistory(): Flow<List<LikeHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLikeHistory(entry: LikeHistoryEntity)

    @Query("DELETE FROM like_history WHERE targetId = :targetId")
    suspend fun deleteLikeHistoryByTargetId(targetId: String)

    @Query("DELETE FROM like_history")
    suspend fun clearLikeHistory()

    @Query("SELECT * FROM share_history ORDER BY sharedAt DESC LIMIT 500")
    fun observeShareHistory(): Flow<List<ShareHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertShareHistory(entry: ShareHistoryEntity)

    @Query("DELETE FROM share_history WHERE shareId = :shareId")
    suspend fun deleteShareHistoryEntry(shareId: Long)

    @Query("DELETE FROM share_history")
    suspend fun clearShareHistory()

    @Query("SELECT * FROM comment_history ORDER BY createdAtMs DESC LIMIT 500")
    fun observeCommentHistory(): Flow<List<CommentHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCommentHistory(entry: CommentHistoryEntity)

    @Query("UPDATE comment_history SET likeCount = :likeCount, isLiked = :isLiked WHERE commentId = :commentId")
    suspend fun updateCommentHistoryLike(commentId: String, likeCount: Int, isLiked: Boolean)

    @Query("DELETE FROM comment_history WHERE commentId = :commentId")
    suspend fun deleteCommentHistoryEntry(commentId: String)

    @Query("DELETE FROM comment_history")
    suspend fun clearCommentHistory()

    @Query("SELECT * FROM download_history ORDER BY downloadedAt DESC LIMIT 500")
    fun observeDownloadHistory(): Flow<List<DownloadHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownloadHistory(entry: DownloadHistoryEntity)

    @Query("DELETE FROM download_history WHERE downloadId = :downloadId")
    suspend fun deleteDownloadHistoryEntry(downloadId: Long)

    @Query("DELETE FROM download_history")
    suspend fun clearDownloadHistory()

    @Query("SELECT * FROM video_playback_settings WHERE videoId = :videoId LIMIT 1")
    suspend fun getVideoPlaybackSettings(videoId: String): VideoPlaybackSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideoPlaybackSettings(settings: VideoPlaybackSettingsEntity)
}

@Database(
    entities = [
        TrackEntity::class,
        FolderEntity::class,
        FolderTrackCrossRef::class,
        PlayHistoryEntity::class,
        SearchHistoryEntity::class,
        ListeningEventEntity::class,
        DownloadQueueEntity::class,
        LikeHistoryEntity::class,
        ShareHistoryEntity::class,
        CommentHistoryEntity::class,
        DownloadHistoryEntity::class,
        VideoPlaybackSettingsEntity::class
    ],
    version = 12,
    exportSchema = false
)
abstract class RoyalMusicDatabase : RoomDatabase() {
    abstract fun musicDao(): MusicDao

    companion object {
        @Volatile
        private var INSTANCE: RoyalMusicDatabase? = null

        fun getInstance(context: Context): RoyalMusicDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RoyalMusicDatabase::class.java,
                    "royal_yt_music.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {}
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {}
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `listening_events` (
                        `eventId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `youtubeVideoId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `thumbnailUrl` TEXT NOT NULL,
                        `durationPlayedSec` INTEGER NOT NULL,
                        `playedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `subscribed_channels` (
                        `channelKey` TEXT NOT NULL PRIMARY KEY,
                        `channelName` TEXT NOT NULL,
                        `avatarUrl` TEXT NOT NULL,
                        `subscriberCountText` TEXT NOT NULL,
                        `subscribedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                try {
                    db.execSQL("ALTER TABLE `tracks` ADD COLUMN `lastPositionSec` INTEGER NOT NULL DEFAULT 0")
                } catch (_: Exception) {
                }
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `play_history` ADD COLUMN `accountKey` TEXT NOT NULL DEFAULT 'guest'")
                } catch (_: Exception) {
                }
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `search_history_v7` (
                        `query` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `accountKey` TEXT NOT NULL DEFAULT 'guest',
                        PRIMARY KEY(`accountKey`, `query`)
                    )
                    """.trimIndent()
                )
                try {
                    db.execSQL(
                        """
                        INSERT OR IGNORE INTO `search_history_v7` (`query`, `timestamp`, `accountKey`)
                        SELECT `query`, `timestamp`, 'guest' FROM `search_history`
                        """.trimIndent()
                    )
                } catch (_: Exception) {
                }
                db.execSQL("DROP TABLE IF EXISTS `search_history`")
                db.execSQL("ALTER TABLE `search_history_v7` RENAME TO `search_history`")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `tracks` ADD COLUMN `downloadedMimeType` TEXT NOT NULL DEFAULT ''")
                } catch (_: Exception) {
                }
                try {
                    db.execSQL("ALTER TABLE `tracks` ADD COLUMN `mediaStoreUri` TEXT DEFAULT NULL")
                } catch (_: Exception) {
                }
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_queue` (
                        `trackId` TEXT NOT NULL PRIMARY KEY,
                        `youtubeVideoId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `thumbnailUrl` TEXT NOT NULL,
                        `durationSec` INTEGER NOT NULL,
                        `remoteAudioUrl` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `folderId` INTEGER NOT NULL,
                        `folderName` TEXT NOT NULL,
                        `formatOptionId` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `errorReason` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `queuedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("DROP TABLE IF EXISTS `subscribed_channels`")
                } catch (_: Exception) {
                }
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `like_history` (
                        `targetId` TEXT NOT NULL PRIMARY KEY,
                        `targetType` TEXT NOT NULL DEFAULT 'TRACK',
                        `youtubeVideoId` TEXT NOT NULL DEFAULT '',
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `thumbnailUrl` TEXT NOT NULL DEFAULT '',
                        `durationSec` INTEGER NOT NULL DEFAULT 0,
                        `likedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `share_history` (
                        `shareId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `targetId` TEXT NOT NULL,
                        `youtubeVideoId` TEXT NOT NULL DEFAULT '',
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL DEFAULT '',
                        `thumbnailUrl` TEXT NOT NULL DEFAULT '',
                        `shareUrl` TEXT NOT NULL,
                        `shareAction` TEXT NOT NULL DEFAULT 'Share',
                        `sharedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `comment_history` (
                        `commentId` TEXT NOT NULL PRIMARY KEY,
                        `targetId` TEXT NOT NULL,
                        `targetTitle` TEXT NOT NULL DEFAULT '',
                        `authorName` TEXT NOT NULL DEFAULT 'Guest',
                        `authorEmail` TEXT NOT NULL DEFAULT 'guest',
                        `text` TEXT NOT NULL,
                        `isCommunityPost` INTEGER NOT NULL DEFAULT 0,
                        `parentCommentId` TEXT DEFAULT NULL,
                        `likeCount` INTEGER NOT NULL DEFAULT 1,
                        `isLiked` INTEGER NOT NULL DEFAULT 1,
                        `createdAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_history` (
                        `downloadId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `youtubeVideoId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `thumbnailUrl` TEXT NOT NULL,
                        `formatBadge` TEXT NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL DEFAULT 0,
                        `folderName` TEXT NOT NULL DEFAULT 'Downloads',
                        `localFilePath` TEXT DEFAULT NULL,
                        `status` TEXT NOT NULL DEFAULT 'COMPLETED',
                        `errorReason` TEXT NOT NULL DEFAULT '',
                        `downloadedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                try {
                    val now = System.currentTimeMillis()
                    db.execSQL(
                        """
                        INSERT OR IGNORE INTO `like_history` (
                            `targetId`, `targetType`, `youtubeVideoId`, `title`, `artist`, `thumbnailUrl`, `durationSec`, `likedAt`
                        )
                        SELECT `id`, 'TRACK', `youtubeVideoId`, `title`, `artist`, `thumbnailUrl`, `durationSec`,
                            CASE WHEN `lastPlayedAt` > 0 THEN `lastPlayedAt` ELSE $now END
                        FROM `tracks` WHERE `isFavorite` = 1
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO `download_history` (
                            `trackId`, `youtubeVideoId`, `title`, `artist`, `thumbnailUrl`, `formatBadge`, `fileSizeBytes`, `folderName`, `localFilePath`, `status`, `errorReason`, `downloadedAt`
                        )
                        SELECT `id`, `youtubeVideoId`, `title`, `artist`, `thumbnailUrl`, `downloadedMediaType`, `fileSizeBytes`,
                            COALESCE(`downloadedFolderName`, 'Downloads'), `localFilePath`, 'COMPLETED', '',
                            CASE WHEN `downloadedAt` > 0 THEN `downloadedAt` ELSE $now END
                        FROM `tracks` WHERE `isDownloaded` = 1
                        """.trimIndent()
                    )
                } catch (_: Exception) {
                }
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `tracks` ADD COLUMN `viewCountText` TEXT NOT NULL DEFAULT ''")
                } catch (_: Exception) {
                }
                try {
                    db.execSQL("ALTER TABLE `tracks` ADD COLUMN `publishedAgeText` TEXT NOT NULL DEFAULT ''")
                } catch (_: Exception) {
                }
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `video_playback_settings` (
                        `videoId` TEXT NOT NULL,
                        `aspectMode` TEXT NOT NULL DEFAULT 'FIT',
                        `subtitleLang` TEXT NOT NULL DEFAULT 'orig',
                        `audioLang` TEXT NOT NULL DEFAULT '',
                        `subtitleDelayMs` INTEGER NOT NULL DEFAULT 0,
                        `audioDelayMs` INTEGER NOT NULL DEFAULT 0,
                        `lastPositionMs` INTEGER NOT NULL DEFAULT 0,
                        `updatedAtMs` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`videoId`)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}
