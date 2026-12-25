package com.royalyt.music.ui.state

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.royalyt.music.data.local.AdaptiveQualityPolicy
import com.royalyt.music.data.local.AppearanceMode
import com.royalyt.music.data.local.AudioQuality
import com.royalyt.music.data.local.AudioSoundStyle
import com.royalyt.music.data.local.BackgroundPlaybackMode
import com.royalyt.music.data.local.CommentHistoryEntity
import com.royalyt.music.data.local.DownloadFormatOption
import com.royalyt.music.data.local.DownloadHistoryEntity
import com.royalyt.music.data.local.DownloadQueueEntity
import com.royalyt.music.data.local.FolderEntity
import com.royalyt.music.data.local.FolderTrackCrossRef
import com.royalyt.music.data.local.LikeHistoryEntity
import com.royalyt.music.data.local.PlayHistoryEntity
import com.royalyt.music.data.local.PlayerMediaMode
import com.royalyt.music.data.local.SearchHistoryEntity
import com.royalyt.music.data.local.ShareHistoryEntity
import com.royalyt.music.data.local.ThemeAccentColor
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.local.VideoQualityPref
import com.royalyt.music.data.remote.LyricsResult
import com.royalyt.music.data.remote.RelatedWatchTrack
import com.royalyt.music.data.remote.WatchVideoDetails
import com.royalyt.music.data.remote.YouTubeCommentPreview
import com.royalyt.music.data.repository.ChannelProfileTab
import com.royalyt.music.data.repository.ChannelSearchResult
import com.royalyt.music.data.repository.DownloadProgressInfo
import com.royalyt.music.data.repository.FailedDownloadItem
import com.royalyt.music.data.repository.GmailAccountProfile
import com.royalyt.music.data.repository.SearchDurationFilter
import com.royalyt.music.data.repository.SearchFilterType
import com.royalyt.music.util.network.NetworkStatus

enum class MainTab(val label: String) {
    HOME("Home"),
    LIBRARY("Library"),
    LOCAL("Local"),
    PROFILE("You")
}

enum class FullScreenRoute {
    NONE,
    SEARCH,
    SETTINGS,
    NOW_PLAYING,
    CHANNEL_PROFILE,
    STATS_RECAP
}

enum class SettingsSubPage(val title: String) {
    HUB("Settings"),
    APPEARANCE("Appearance"),
    PLAYBACK("Playback & Audio"),
    ADVANCED_AUDIO("Advanced Audio"),
    DOWNLOADS_STORAGE("Downloads & Storage"),
    ACCOUNT_PREFS("Account & Preferences"),
    BACKUP("Backup & Restore"),
    ABOUT("About Royal YT Music"),
    PRIVACY_POLICY("Privacy Policy"),
    TERMS_OF_SERVICE("Terms of Service")
}

enum class LibrarySectionTab(val label: String) {
    PLAYLISTS("Playlists"),
    DOWNLOADS("Downloads"),
    LOCAL_FILES("Local Files"),
    HISTORY("History")
}

enum class HistoryCategoryFilter(val label: String) {
    WATCH("Watch"),
    SEARCH("Search"),
    LIKES("Likes"),
    SHARES("Shares"),
    COMMENTS("Comments"),
    DOWNLOADS("Downloads")
}

enum class PlayerSheetOverlay {
    NONE,
    UP_NEXT_QUEUE,
    AUDIO_DSP,
    SLEEP_TIMER,
    LYRICS_AND_DETAILS,
    VIDEO_QUALITY,
    COMMENTS
}

@Immutable
data class ResumeLastSessionInfo(
    val trackId: String,
    val title: String,
    val artist: String,
    val thumbUrl: String,
    val positionMs: Long,
    val mediaMode: PlayerMediaMode
)

@Immutable
data class ListeningStatsSummary(
    val totalMinutesPlayed: Int = 0,
    val totalPlays: Int = 0,
    val topArtists: List<Pair<String, Int>> = emptyList(),
    val topTracks: List<Pair<TrackEntity, Int>> = emptyList(),
    val dailyMinutesLast7Days: List<Pair<String, Int>> = emptyList()
)

@Immutable
data class ActiveConversionState(
    val trackTitle: String = "",
    val progress: Float = 0f,
    val statusText: String = "",
    val isRunning: Boolean = false
)

@Immutable
data class ChannelProfileUiState(
    val channelId: String = "",
    val channelName: String = "",
    val channelHandle: String = "",
    val avatarUrl: String = "",
    val bannerUrl: String = "",
    val subscriberCountText: String = "",
    val videoCountText: String = "",
    val description: String = "",
    val joinDateText: String = "",
    val hashtags: List<String> = emptyList(),
    val isVerified: Boolean = false,
    val activeTab: ChannelProfileTab = ChannelProfileTab.HOME,
    val tracks: List<TrackEntity> = emptyList(),
    val isLoading: Boolean = false,
    val isSubscribed: Boolean = false,
    val errorMessage: String? = null
)

enum class NotificationAlertKind {
    VIDEO,
    DOWNLOAD,
    ERROR,
    GENERAL
}

@Immutable
data class AppNotificationAlert(
    val id: String,
    val title: String,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val kind: NotificationAlertKind = NotificationAlertKind.GENERAL,
    val trackId: String? = null,
    val thumbnailUrl: String = "",
    val requiresSignIn: Boolean = false
)

sealed interface UndoableDeleteAction {
    data class SearchHistory(val entry: SearchHistoryEntity) : UndoableDeleteAction
    data class WatchHistory(val entry: PlayHistoryEntity) : UndoableDeleteAction
    data class LikeHistory(val entry: LikeHistoryEntity) : UndoableDeleteAction
    data class ShareHistory(val entry: ShareHistoryEntity) : UndoableDeleteAction
    data class CommentHistory(val entry: CommentHistoryEntity) : UndoableDeleteAction
    data class DownloadHistory(val entry: DownloadHistoryEntity) : UndoableDeleteAction
    data class PlaylistTrack(val folderId: Long, val track: TrackEntity, val localPath: String? = null) : UndoableDeleteAction
}

@Immutable
data class MusicUiState(
    val selectedTab: MainTab = MainTab.HOME,
    val fullScreenRoute: FullScreenRoute = FullScreenRoute.NONE,
    val settingsSubPage: SettingsSubPage = SettingsSubPage.HUB,
    val selectedHomeCategory: String = "All",
    val selectedLibraryTab: LibrarySectionTab = LibrarySectionTab.HISTORY,
    val selectedHistoryFilter: HistoryCategoryFilter = HistoryCategoryFilter.WATCH,
    val activeFolderDetailId: Long? = null,
    val activePlayerMediaMode: PlayerMediaMode = PlayerMediaMode.MP3,
    val activePlayerOverlay: PlayerSheetOverlay = PlayerSheetOverlay.NONE,
    val isPipModeActive: Boolean = false,
    val appearanceMode: AppearanceMode = AppearanceMode.LIGHT,
    val themeAccentColor: ThemeAccentColor = ThemeAccentColor.BLUE,
    val networkStatus: NetworkStatus = NetworkStatus(),
    val autoRoutedOfflineToLibrary: Boolean = false,

    // Feeds & Catalog
    val homeTracks: List<TrackEntity> = emptyList(),
    val isFeedLoading: Boolean = false,
    val isRefreshingFeed: Boolean = false,
    val isLoadingMoreFeed: Boolean = false,
    val homeLoadMoreFailed: Boolean = false,
    val activeStreamQuality: AudioQuality = AudioQuality.HIGH_QUALITY,

    // Search
    val searchQuery: String = "",
    val searchFilter: SearchFilterType = SearchFilterType.ALL,
    val searchDurationFilter: SearchDurationFilter = SearchDurationFilter.ANY,
    val searchSuggestions: List<String> = emptyList(),
    val searchResults: List<TrackEntity> = emptyList(),
    val searchChannelResults: List<ChannelSearchResult> = emptyList(),
    val searchNextToken: String? = null,
    val isSearching: Boolean = false,
    val isLoadingMoreSearch: Boolean = false,
    val searchLoadMoreFailed: Boolean = false,

    // Library, Offline, Local & History
    val allTracks: List<TrackEntity> = emptyList(),
    val downloadedTracks: List<TrackEntity> = emptyList(),
    val favoriteTracks: List<TrackEntity> = emptyList(),
    val watchLaterTracks: List<TrackEntity> = emptyList(),
    val folders: List<FolderEntity> = emptyList(),
    val folderCrossRefs: List<FolderTrackCrossRef> = emptyList(),
    val localAudioTracks: List<TrackEntity> = emptyList(),
    val localVideoTracks: List<TrackEntity> = emptyList(),
    val isScanningLocalMedia: Boolean = false,
    val searchHistory: List<SearchHistoryEntity> = emptyList(),
    val playHistory: List<PlayHistoryEntity> = emptyList(),
    val likeHistory: List<LikeHistoryEntity> = emptyList(),
    val shareHistory: List<ShareHistoryEntity> = emptyList(),
    val commentHistory: List<CommentHistoryEntity> = emptyList(),
    val downloadHistory: List<DownloadHistoryEntity> = emptyList(),
    val downloadQueueItems: List<DownloadQueueEntity> = emptyList(),
    val activeDownloads: Map<String, DownloadProgressInfo> = emptyMap(),
    val failedDownloads: List<FailedDownloadItem> = emptyList(),
    val isPausedForWifi: Boolean = false,
    val activeConversion: ActiveConversionState = ActiveConversionState(),

    // Watch Details, Lyrics & Dynamic Theme
    val activeWatchDetails: WatchVideoDetails? = null,
    val isWatchDetailsLoading: Boolean = false,
    val relatedInfiniteTracks: List<RelatedWatchTrack> = emptyList(),
    val relatedContinuationToken: String? = null,
    val isLoadingMoreRelated: Boolean = false,
    val lyricsResult: LyricsResult = LyricsResult.Idle,
    val nowPlayingAccentColor: Color = Color(0xFF280D16),
    val videoComments: List<YouTubeCommentPreview> = emptyList(),
    val commentsNextToken: String? = null,
    val commentsTotalCountText: String = "",
    val isCommentsLoading: Boolean = false,

    // Channel Profile
    val channelProfile: ChannelProfileUiState = ChannelProfileUiState(),

    // Profile, Auth & Stats
    val accountProfile: GmailAccountProfile = GmailAccountProfile(),
    val isSigningIn: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val subscribedChannels: Set<String> = emptySet(),
    val dislikedVideoIds: Set<String> = emptySet(),
    val statsSummary: ListeningStatsSummary = ListeningStatsSummary(),
    val resumeLastSession: ResumeLastSessionInfo? = null,

    // Preferences & Settings
    val defaultPlayerMode: PlayerMediaMode = PlayerMediaMode.MP3,
    val downloadFormat: DownloadFormatOption = DownloadFormatOption.MP3_HIGH_160,
    val downloadOverWifiOnly: Boolean = false,
    val alsoSaveToMediaStore: Boolean = true,
    val adaptiveQualityPolicy: AdaptiveQualityPolicy = AdaptiveQualityPolicy.AUTO_ADAPTIVE,
    val audioOnlyOnMobileData: Boolean = false,
    val mobileQualityPref: VideoQualityPref = VideoQualityPref.AUTO,
    val wifiQualityPref: VideoQualityPref = VideoQualityPref.AUTO,
    val backgroundPlaybackMode: BackgroundPlaybackMode = BackgroundPlaybackMode.ALWAYS_ON,
    val doubleTapSeekSeconds: Int = 10,
    val crossfadeSeconds: Int = 0,
    val skipSilenceEnabled: Boolean = false,
    val sponsorBlockEnabled: Boolean = true,
    val restrictedMode: Boolean = false,
    val pauseWatchHistory: Boolean = false,
    val pauseSearchHistory: Boolean = false,
    val volumeBoostPercent: Int = 100,
    val toneVocalLevel: Int = 0,
    val musicBassLevel: Int = 0,
    val audioSoundStyle: AudioSoundStyle = AudioSoundStyle.CLEAN,
    val appCacheSizeBytes: Long = 0L,

    // Active Modals / Dialog Prompts
    val downloadPickerTrack: TrackEntity? = null,
    val duplicateDownloadPending: Triple<TrackEntity, Long, DownloadFormatOption>? = null,
    val folderPickerTrack: TrackEntity? = null,
    val optionsMenuTrack: TrackEntity? = null,
    val reportDialogTrack: TrackEntity? = null,
    val reportedVideoIds: Set<String> = emptySet(),
    val lastBackupAtMs: Long = 0L,
    val showDeveloperNoticeDialog: Boolean = true,
    val showNotificationsSheet: Boolean = false,
    val showDescriptionSheet: Boolean = false,
    val showLoginRequiredDialog: Boolean = false,
    val showNoNetworkDialog: Boolean = false,
    val appNotificationAlerts: List<AppNotificationAlert> = emptyList(),
    val isNotificationsRefreshing: Boolean = false,
    val playlistImportInProgress: Boolean = false,
    val playlistImportStatus: String = "",
    val feedTimedOut: Boolean = false,
    val searchTimedOut: Boolean = false,
    val channelTimedOut: Boolean = false,
    val isYouSyncing: Boolean = false,
    val showShortsPlayer: Boolean = false,
    val activeShortsTracks: List<TrackEntity> = emptyList(),
    val activeShortsStartIndex: Int = 0,
    val quickActionTrack: TrackEntity? = null,
    val communityPollVotes: Map<String, Int> = emptyMap(),
    val snackbarMessage: String? = null,
    val snackbarActionLabel: String? = null,
    val autoResumeAfterCall: Boolean = true,
    val pauseOnOtherAppAudio: Boolean = true,
    val playMusicDuringCall: Boolean = false,
    val playDuringCallAutoStop5Min: Boolean = true,
    val hasPromptedBatteryOptimization: Boolean = false,
    val showBatteryOptimizationPrompt: Boolean = false,
    val dailyMixSessionSeed: Int = 1,
    val mixSeedTrackId: String? = null,
    val mixExtraTracks: List<TrackEntity> = emptyList(),
    val isLoadingMoreMix: Boolean = false,
    val mixLoadMoreFailed: Boolean = false,
    val captionPosition: com.royalyt.music.data.local.CaptionPositionOption = com.royalyt.music.data.local.CaptionPositionOption.BOTTOM,
    val captionColorHex: Long = 0xFFFFFFFFL,
    val captionFontSizeSp: Float = 16f
) {
    val accountKey: String
        get() = accountProfile.email.trim().lowercase().takeIf { accountProfile.isSignedIn && it.isNotBlank() } ?: "guest"

    val totalDeviceStorageBytes: Long
        get() = downloadedTracks.sumOf { it.fileSizeBytes.coerceAtLeast(0L) }
}
