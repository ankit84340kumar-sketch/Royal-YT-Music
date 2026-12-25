package com.royalyt.music.ui.state

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.view.SurfaceView
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.royalyt.music.auth.GoogleCredentialAuthHelper
import com.royalyt.music.auth.GoogleSignInOutcome
import com.royalyt.music.data.local.AdaptiveQualityPolicy
import com.royalyt.music.data.local.ActiveQualityPolicyHolder
import com.royalyt.music.data.local.AppearanceMode
import com.royalyt.music.data.local.AudioQuality
import com.royalyt.music.data.local.AudioSoundStyle
import com.royalyt.music.data.local.BackgroundPlaybackMode
import com.royalyt.music.data.local.CommentHistoryEntity
import com.royalyt.music.data.local.DownloadFormatOption
import com.royalyt.music.data.local.DownloadHistoryEntity
import com.royalyt.music.data.local.FolderEntity
import com.royalyt.music.data.local.LikeHistoryEntity
import com.royalyt.music.data.local.LocalMediaScanner
import com.royalyt.music.data.local.PlayHistoryEntity
import com.royalyt.music.data.local.PlayerMediaMode
import com.royalyt.music.data.local.RoyalMusicDatabase
import com.royalyt.music.data.local.SearchHistoryEntity
import com.royalyt.music.data.local.ShareHistoryEntity
import com.royalyt.music.data.local.ThemeAccentColor
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.local.UserPreferencesRepository
import com.royalyt.music.data.local.VideoPlaybackSettingsEntity
import com.royalyt.music.data.local.VideoQualityPref
import java.util.concurrent.atomic.AtomicInteger
import com.royalyt.music.data.remote.LyricsAndSponsorBlockRepository
import com.royalyt.music.data.remote.LyricsResult
import com.royalyt.music.data.repository.ChannelProfileTab
import com.royalyt.music.data.repository.CloudProfileSyncRepository
import com.royalyt.music.data.repository.DownloadProgressStore
import com.royalyt.music.data.repository.GmailAccountProfile
import com.royalyt.music.data.repository.LibraryBackupManager
import com.royalyt.music.data.repository.MusicRepository
import com.royalyt.music.data.repository.ParsedYouTubeLink
import com.royalyt.music.data.repository.SearchDurationFilter
import com.royalyt.music.data.repository.SearchFilterType
import com.royalyt.music.data.repository.YouTubeLinkParser
import com.royalyt.music.service.download.DownloadForegroundService
import com.royalyt.music.service.download.DownloadServiceEvent
import com.royalyt.music.service.playback.AudioPlaybackService
import com.royalyt.music.service.playback.FloatingPopupWindowService
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.service.playback.QueueManager
import com.royalyt.music.service.playback.SleepTimerOption
import com.royalyt.music.util.ads.AdManager
import com.royalyt.music.util.ads.AdTargetingManager
import com.royalyt.music.util.converter.Mp4ConversionResult
import com.royalyt.music.util.converter.Mp4ToAudioConverter
import com.royalyt.music.util.network.ContentSafetyFilter
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.permissions.PermissionGateHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MusicViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val database = RoyalMusicDatabase.getInstance(appContext)
    private val musicDao = database.musicDao()
    private val repository = MusicRepository(appContext, musicDao)
    private val prefsRepo = UserPreferencesRepository(appContext)
    private val cloudSyncRepo = CloudProfileSyncRepository(appContext)
    private val networkMonitor = NetworkMonitor(appContext)

    private val _uiState = MutableStateFlow(MusicUiState())
    val uiState: StateFlow<MusicUiState> = _uiState.asStateFlow()
    val playbackState: StateFlow<PlaybackServiceState> = AudioPlaybackService.playbackState

    private var playbackService: AudioPlaybackService? = null
    private var isServiceBound = false
    private var pendingRestoredSession: Boolean = false
    private var suggestionJob: Job? = null
    private var feedSyncJob: Job? = null
    private var watchDetailsJob: Job? = null
    private var commentsJob: Job? = null
    private var lastObservedTrackId: String? = null
    private var wasOnlineBefore: Boolean = true
    private var isAppInForeground: Boolean = true
    private val homeRefreshSeed = AtomicInteger(((System.currentTimeMillis() xor System.nanoTime()).toInt() and 0x7FFF) + 1)
    private var homeLoadMorePage: Int = 0
    private var homeLoadMoreJob: Job? = null
    private var homePaginationToken: String? = null
    private var homePaginationQuery: String? = null
    private var homePaginationCategory: String? = null
    private val homeFeedSessionGeneration = AtomicInteger(0)
    private val lastRefreshVideoIdsByCategory = HashMap<String, List<String>>()
    private val lastRefreshQueriesByCategory = HashMap<String, Set<String>>()
    private var latestCategoryAffinityScores: Map<String, Int> = emptyMap()
    private var latestArtistAffinityScores: Map<String, Int> = emptyMap()
    private var latestRecentlyShownHomeIds: List<String> = emptyList()
    private var pendingUndoAction: UndoableDeleteAction? = null
    private var relatedPageIndex: Int = 0
    private var relatedPaginationJob: Job? = null
    private var mixPageIndex: Int = 0
    private var mixPaginationJob: Job? = null
    private var searchLoadMorePage: Int = 0
    private var searchPaginationJob: Job? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? AudioPlaybackService.LocalBinder ?: return
            val boundService = binder.getService()
            playbackService = boundService
            isServiceBound = true
            configurePlaybackServiceCallbacks(boundService)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isServiceBound = false
            playbackService = null
        }
    }

    init {
        observeNetworkChanges()
        observeDatabaseAndPrefs()
        observeDownloadSignals()
        observeCurrentTrackForDetailsAndTheme()
        bootstrapCatalogAndResumeState()
        viewModelScope.launch {
            delay(220L)
            bindPlaybackService()
        }
    }

    private fun bindPlaybackService() {
        val intent = Intent(appContext, AudioPlaybackService::class.java)
        appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    private fun configurePlaybackServiceCallbacks(service: AudioPlaybackService) {
        val currentState = _uiState.value
        service.setBackgroundPlaybackMode(currentState.backgroundPlaybackMode)
        service.setCrossfadeSeconds(currentState.crossfadeSeconds)
        service.setSkipSilenceEnabled(currentState.skipSilenceEnabled)
        service.updateAudioFocusPreferences(
            autoResumeAfterCall = currentState.autoResumeAfterCall,
            pauseOnOtherAppAudio = currentState.pauseOnOtherAppAudio,
            playMusicDuringCall = currentState.playMusicDuringCall,
            playDuringCallAutoStop5Min = currentState.playDuringCallAutoStop5Min
        )
        service.setSponsorBlockConfig(currentState.sponsorBlockEnabled, setOf("sponsor", "selfpromo", "intro", "outro", "music_offtopic"))
        service.applyIosAudioProfile(
            volumeBoostPercent = currentState.volumeBoostPercent,
            toneVocalLevel = currentState.toneVocalLevel,
            musicBassLevel = currentState.musicBassLevel,
            soundStyle = currentState.audioSoundStyle,
            allowAutoEngineUpgrade = true
        )
        if (isAppInForeground) {
            service.handleAppForegroundTransition()
        } else {
            service.handleAppBackgroundTransition()
        }

        service.audioSourceResolver = { track ->
            repository.resolvePlayableAudioSource(
                track = track,
                quality = resolveEffectiveQuality(),
                isOnline = _uiState.value.networkStatus.isOnline,
                forceRefresh = false
            )
        }
        service.audioSourceRefreshResolver = { track ->
            repository.resolvePlayableAudioSource(
                track = track,
                quality = resolveEffectiveQuality(),
                isOnline = _uiState.value.networkStatus.isOnline,
                forceRefresh = true
            )
        }
        service.videoSourceResolver = { track ->
            repository.resolvePlayableVideoSource(
                track = track,
                isOnline = _uiState.value.networkStatus.isOnline,
                targetHeight = if (_uiState.value.adaptiveQualityPolicy == AdaptiveQualityPolicy.ALWAYS_DATA_SAVER) 360 else 720,
                forceRefresh = false
            )
        }
        service.videoSourceRefreshResolver = { track ->
            repository.resolvePlayableVideoSource(
                track = track,
                isOnline = _uiState.value.networkStatus.isOnline,
                targetHeight = if (_uiState.value.adaptiveQualityPolicy == AdaptiveQualityPolicy.ALWAYS_DATA_SAVER) 360 else 720,
                forceRefresh = true
            )
        }
        service.onPrefetchNextTrackCallback = { nextTrack ->
            repository.prefetchTrackStreamUrl(
                track = nextTrack,
                quality = resolveEffectiveQuality(),
                isOnline = _uiState.value.networkStatus.isOnline
            )
        }
        service.onTrackPlayedCallback = { track ->
            viewModelScope.launch(Dispatchers.IO) {
                val state = _uiState.value
                repository.recordTrackPlayed(
                    track = track,
                    recordHistory = !state.pauseWatchHistory,
                    accountKey = state.accountKey
                )
                prefsRepo.recordPlayWeight(track.category, track.artist, track.title, 2)
                prefsRepo.recordGuestTopicInterest(track.category, track.artist, track.title)
            }
        }
        service.onRealDurationDiscoveredCallback = { track, realDurationSec ->
            if (realDurationSec > 0 && track.durationSec <= 0) {
                viewModelScope.launch(Dispatchers.IO) {
                    repository.updateTrackDuration(track.id, realDurationSec)
                }
                _uiState.update { state ->
                    state.copy(
                        searchResults = state.searchResults.map {
                            if (it.id == track.id) it.copy(durationSec = realDurationSec) else it
                        }
                    )
                }
            }
        }
        service.onFetchAutoplayRadioTracks = { seedTrack ->
            repository.getAutoplayRadioRecommendations(
                currentTrack = seedTrack,
                activeCategory = _uiState.value.selectedHomeCategory,
                excludeVideoIds = service.getPlayedSessionVideoIds(),
                preferredCategories = listOf(_uiState.value.selectedHomeCategory)
            )
        }
        service.onListeningSecondsLoggedCallback = { track, seconds ->
            viewModelScope.launch(Dispatchers.IO) {
                repository.recordListeningEvent(track, seconds)
                val state = _uiState.value
                if (!state.pauseWatchHistory && seconds >= 5) {
                    val alreadyLatest = state.playHistory.firstOrNull()?.let {
                        it.trackId == track.id && (System.currentTimeMillis() - it.playedAt) < 25_000L
                    } == true
                    if (!alreadyLatest) {
                        repository.recordTrackPlayed(
                            track = track,
                            recordHistory = true,
                            accountKey = state.accountKey
                        )
                    }
                }
            }
        }
        service.onSessionSnapshotPersistCallback = { track, posMs, _ ->
            viewModelScope.launch(Dispatchers.IO) {
                prefsRepo.saveLastPlayedSession(
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    thumbUrl = track.thumbnailUrl,
                    positionMs = posMs,
                    mediaMode = _uiState.value.activePlayerMediaMode,
                    queueTracks = playbackState.value.queue,
                    playbackSpeed = playbackState.value.playbackSpeed
                )
                runCatching {
                    val key = track.youtubeVideoId.ifBlank { track.id }
                    val existing = musicDao.getVideoPlaybackSettings(key)
                    musicDao.upsertVideoPlaybackSettings(
                        (existing ?: com.royalyt.music.data.local.VideoPlaybackSettingsEntity(videoId = key)).copy(
                            lastPositionMs = posMs.coerceAtLeast(0L),
                            updatedAtMs = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
        service.onWatchDetailsExtractedCallback = { details ->
            _uiState.update { it.copy(activeWatchDetails = details, isWatchDetailsLoading = false) }
        }
        service.onStreamErrorCallback = { msg ->
            showSnackbar(msg)
        }
        service.onOfflineFallbackToDownloadsCallback = {
            routeOfflineToDownloads()
        }
    }

    private fun observeNetworkChanges() {
        val initial = networkMonitor.currentStatus()
        wasOnlineBefore = initial.isOnline
        ActiveQualityPolicyHolder.updateNetworkStatus(
            isWifi = initial.isWifiOrUnmetered,
            isMeteredMobile = initial.isMetered,
            downstreamBandwidthKbps = initial.downstreamBandwidthKbps,
            isSlowNetwork = initial.isSlowNetwork
        )
        _uiState.update { it.copy(networkStatus = initial) }

        viewModelScope.launch {
            networkMonitor.statusFlow.collect { status ->
                val prevSlow = ActiveQualityPolicyHolder.isSlowNetwork
                ActiveQualityPolicyHolder.updateNetworkStatus(
                    isWifi = status.isWifiOrUnmetered,
                    isMeteredMobile = status.isMetered,
                    downstreamBandwidthKbps = status.downstreamBandwidthKbps,
                    isSlowNetwork = status.isSlowNetwork
                )
                val wasOffline = !wasOnlineBefore
                wasOnlineBefore = status.isOnline
                val connectivityImproved = (wasOffline && status.isOnline) || (prevSlow && !status.isSlowNetwork && status.isOnline)
                val retryHomeLoadMore = connectivityImproved && _uiState.value.homeLoadMoreFailed
                val retrySearchLoadMore = connectivityImproved && _uiState.value.searchLoadMoreFailed
                _uiState.update { state ->
                    val shouldAutoReturnHome = wasOffline && status.isOnline && state.autoRoutedOfflineToLibrary
                    state.copy(
                        networkStatus = status,
                        activeStreamQuality = resolveEffectiveQuality(),
                        selectedTab = if (shouldAutoReturnHome) MainTab.HOME else state.selectedTab,
                        autoRoutedOfflineToLibrary = if (shouldAutoReturnHome) false else state.autoRoutedOfflineToLibrary,
                        showNoNetworkDialog = if (status.isOnline) false else state.showNoNetworkDialog,
                        feedTimedOut = if (wasOffline && status.isOnline) false else state.feedTimedOut,
                        homeLoadMoreFailed = if (connectivityImproved) false else state.homeLoadMoreFailed,
                        searchLoadMoreFailed = if (connectivityImproved) false else state.searchLoadMoreFailed,
                        mixLoadMoreFailed = if (connectivityImproved) false else state.mixLoadMoreFailed
                    )
                }
                // SN8/SN122: Auto-retry feed/pagination cleanly when connectivity returns or improves.
                if (wasOffline && status.isOnline) {
                    if (_uiState.value.homeTracks.isEmpty() || _uiState.value.feedTimedOut) {
                        refreshHomeFeed()
                    } else if (retryHomeLoadMore) {
                        loadMoreHomeFeed()
                    }
                } else if (retryHomeLoadMore) {
                    loadMoreHomeFeed()
                }
                if (retrySearchLoadMore) {
                    loadMoreSearchResults()
                }
            }
        }
    }

    @Suppress("OPT_IN_USAGE")
    private fun observeDatabaseAndPrefs() {
        viewModelScope.launch {
            prefsRepo.userPrefsFlow
                .map { prefs ->
                    val firebaseUser = runCatching {
                        GoogleCredentialAuthHelper.currentFirebaseUserSnapshot()
                    }.getOrNull()
                    val account = if (firebaseUser != null) {
                        GmailAccountProfile(
                            uid = firebaseUser.uid,
                            email = firebaseUser.email,
                            displayName = firebaseUser.displayName,
                            channelHandle = "@" + firebaseUser.email.substringBefore("@"),
                            photoUrl = firebaseUser.photoUrl,
                            isFirebaseVerified = true,
                            isSignedIn = true
                        )
                    } else {
                        GmailAccountProfile()
                    }
                    prefs to account
                }
                .flowOn(Dispatchers.IO)
                .collect { (prefs, account) ->
                    ContentSafetyFilter.isRestrictedModeEnabled = prefs.restrictedMode

                val resumeInfo = if (prefs.lastPlayedTrackId.isNotBlank() && prefs.lastPlayedTrackTitle.isNotBlank()) {
                    ResumeLastSessionInfo(
                        trackId = prefs.lastPlayedTrackId,
                        title = prefs.lastPlayedTrackTitle,
                        artist = prefs.lastPlayedTrackArtist,
                        thumbUrl = prefs.lastPlayedTrackThumb,
                        positionMs = prefs.lastPlayedPositionMs,
                        mediaMode = prefs.lastPlayedMediaMode
                    )
                } else null

                latestCategoryAffinityScores = prefs.playWeightCategoryScores
                latestArtistAffinityScores = prefs.playWeightArtistScores
                latestRecentlyShownHomeIds = prefs.recentlyShownHomeIds

                val reportedIds = prefs.reportedVideoIds
                _uiState.update { state ->
                    state.copy(
                        appearanceMode = prefs.appearanceMode,
                        themeAccentColor = prefs.themeAccentColor,
                        reportedVideoIds = reportedIds,
                        lastBackupAtMs = prefs.lastBackupEpochMs,
                        homeTracks = filterTracksByCategory(state.homeTracks, state.selectedHomeCategory, reportedIds),
                        searchResults = state.searchResults.filterNot { isTrackReported(it, reportedIds) },
                        defaultPlayerMode = prefs.defaultPlayerMode,
                        downloadFormat = prefs.downloadFormat,
                        downloadOverWifiOnly = prefs.downloadOverWifiOnly,
                        alsoSaveToMediaStore = prefs.alsoSaveToMediaStore,
                        adaptiveQualityPolicy = prefs.adaptiveQualityPolicy,
                        audioOnlyOnMobileData = prefs.audioOnlyOnMobileData,
                        mobileQualityPref = prefs.mobileQualityPref,
                        wifiQualityPref = prefs.wifiQualityPref,
                        backgroundPlaybackMode = prefs.backgroundPlaybackMode,
                        doubleTapSeekSeconds = prefs.doubleTapSeekSeconds,
                        crossfadeSeconds = prefs.crossfadeSeconds,
                        skipSilenceEnabled = prefs.skipSilenceEnabled,
                        sponsorBlockEnabled = prefs.sponsorBlockEnabled,
                        autoResumeAfterCall = prefs.autoResumeAfterCall,
                        pauseOnOtherAppAudio = prefs.pauseOnOtherAppAudio,
                        playMusicDuringCall = prefs.playMusicDuringCall,
                        playDuringCallAutoStop5Min = prefs.playDuringCallAutoStop5Min,
                        hasPromptedBatteryOptimization = prefs.hasPromptedBatteryOptimization,
                        restrictedMode = prefs.restrictedMode,
                        pauseWatchHistory = prefs.pauseWatchHistory,
                        pauseSearchHistory = prefs.pauseSearchHistory,
                        biometricLockEnabled = prefs.biometricLockEnabled,
                        subscribedChannels = prefs.subscribedChannels,
                        dislikedVideoIds = prefs.dislikedVideoIds,
                        volumeBoostPercent = prefs.volumeBoostPercent,
                        toneVocalLevel = prefs.toneVocalLevel,
                        musicBassLevel = prefs.musicBassLevel,
                        audioSoundStyle = prefs.audioSoundStyle,
                        accountProfile = account,
                        resumeLastSession = resumeInfo,
                        activeStreamQuality = resolveEffectiveQuality(),
                        captionPosition = prefs.captionPosition,
                        captionColorHex = prefs.captionColorHex,
                        captionFontSizeSp = prefs.captionFontSizeSp
                    )
                }
                playbackService?.setSkipSilenceEnabled(prefs.skipSilenceEnabled)
                playbackService?.updateAudioFocusPreferences(
                    autoResumeAfterCall = prefs.autoResumeAfterCall,
                    pauseOnOtherAppAudio = prefs.pauseOnOtherAppAudio,
                    playMusicDuringCall = prefs.playMusicDuringCall,
                    playDuringCallAutoStop5Min = prefs.playDuringCallAutoStop5Min
                )
                playbackService?.setCaptionsEnabled(prefs.captionsEnabled)

                if (!pendingRestoredSession && prefs.lastPlayedTrackId.isNotBlank() && playbackState.value.currentTrack == null) {
                    pendingRestoredSession = true
                    val restoredTrack = musicDao.getTrackById(prefs.lastPlayedTrackId)
                        ?: prefs.lastQueueTracks.firstOrNull { it.id == prefs.lastPlayedTrackId }
                    if (restoredTrack != null) {
                        playbackService?.prepareRestoredTrack(
                            track = restoredTrack,
                            newQueue = prefs.lastQueueTracks.ifEmpty { listOf(restoredTrack) },
                            positionMs = prefs.lastPlayedPositionMs,
                            preferVideo = prefs.lastPlayedMediaMode == PlayerMediaMode.MP4
                        )
                        playbackService?.setPlaybackSpeed(prefs.lastPlaybackSpeed)
                        _uiState.update { it.copy(activePlayerMediaMode = prefs.lastPlayedMediaMode) }
                    }
                }
            }
        }

        @OptIn(FlowPreview::class)
        viewModelScope.launch {
            combine(
                repository.allTracks,
                repository.downloadedTracks,
                repository.favoriteTracks,
                repository.watchLaterTracks,
                repository.folders
            ) { all, downloaded, favorites, watchLater, folders ->
                LibraryGroupA(all, downloaded, favorites, watchLater, folders)
            }
                .debounce(160L)
                .collect { group ->
                    _uiState.update { state ->
                        val onlineOnlyHome = if (state.homeTracks.isEmpty()) {
                            filterTracksByCategory(group.all, state.selectedHomeCategory)
                        } else {
                            state.homeTracks.filterNot { isDownloadedOrLocal(it) }
                        }
                        state.copy(
                            allTracks = group.all,
                            downloadedTracks = group.downloaded,
                            favoriteTracks = group.favorites,
                            watchLaterTracks = group.watchLater,
                            folders = group.folders,
                            homeTracks = onlineOnlyHome
                        )
                    }
                }
        }

        @OptIn(FlowPreview::class)
        viewModelScope.launch {
            combine(
                repository.folderCrossRefs,
                repository.likeHistory,
                repository.shareHistory,
                repository.commentHistory,
                repository.downloadHistory
            ) { crossRefs, likes, shares, comments, downloads ->
                LibraryGroupB(crossRefs, likes, shares, comments, downloads)
            }
                .debounce(160L)
                .collect { group ->
                    _uiState.update { state ->
                        state.copy(
                            folderCrossRefs = group.crossRefs,
                            likeHistory = group.likes,
                            shareHistory = group.shares,
                            commentHistory = group.comments,
                            downloadHistory = group.downloads
                        )
                    }
                }
        }

        viewModelScope.launch {
            _uiState.map { it.accountKey }.distinctUntilChanged()
                .flatMapLatest { key -> repository.observePlayHistoryLogForAccount(key) }
                .collect { history -> _uiState.update { it.copy(playHistory = history) } }
        }

        viewModelScope.launch {
            _uiState.map { it.accountKey }.distinctUntilChanged()
                .flatMapLatest { key -> repository.observeSearchHistoryForAccount(key) }
                .collect { history -> _uiState.update { it.copy(searchHistory = history) } }
        }

        viewModelScope.launch {
            combine(
                repository.listeningEvents,
                repository.allTracks
            ) { events, tracks ->
                StatsAggregator.buildSummary(events, tracks.associateBy { it.id })
            }
                .flowOn(Dispatchers.IO)
                .collect { summary ->
                    _uiState.update { it.copy(statsSummary = summary) }
                }
        }

        viewModelScope.launch {
            repository.downloadQueueItems.collect { items ->
                _uiState.update { it.copy(downloadQueueItems = items) }
            }
        }
    }

    private fun observeDownloadSignals() {
        viewModelScope.launch {
            DownloadProgressStore.detailsMap.collect { map ->
                _uiState.update { it.copy(activeDownloads = map) }
            }
        }
        viewModelScope.launch {
            DownloadForegroundService.failedDownloads.collect { list ->
                _uiState.update { it.copy(failedDownloads = list) }
            }
        }
        viewModelScope.launch {
            DownloadForegroundService.isPausedForWifi.collect { paused ->
                _uiState.update { it.copy(isPausedForWifi = paused) }
            }
        }
        viewModelScope.launch {
            DownloadForegroundService.events.collect { event ->
                when (event) {
                    is DownloadServiceEvent.Completed -> {
                        pushAppNotificationAlert(
                            title = "Download complete",
                            message = "${event.track.title} (${event.format.badge}) saved for offline playback.",
                            kind = NotificationAlertKind.DOWNLOAD,
                            trackId = event.track.id,
                            thumbnailUrl = event.track.thumbnailUrl
                        )
                        showSnackbar("Downloaded ${event.track.title} (${event.format.badge})")
                    }
                    is DownloadServiceEvent.Failed -> {
                        pushAppNotificationAlert(
                            title = "Download failed • Tap to retry",
                            message = "${event.track.title}: ${event.reason}",
                            kind = NotificationAlertKind.ERROR,
                            trackId = event.track.id,
                            thumbnailUrl = event.track.thumbnailUrl
                        )
                        showSnackbar("Download failed: ${event.reason}")
                    }
                    is DownloadServiceEvent.StatusNotice ->
                        showSnackbar(event.message)
                    else -> {}
                }
            }
        }
    }

    private fun observeCurrentTrackForDetailsAndTheme() {
        viewModelScope.launch {
            playbackState.map { it.currentTrack }.distinctUntilChanged { a, b -> a?.id == b?.id }
                .collect { track ->
                    if (track == null || track.id == lastObservedTrackId) return@collect
                    lastObservedTrackId = track.id

                    // Dynamic Artwork Accent Color (SN48)
                    launch {
                        val accent = ArtworkThemeExtractor.extractDominantColor(appContext, track.thumbnailUrl)
                        _uiState.update { it.copy(nowPlayingAccentColor = accent) }
                    }

                    // Synced Lyrics & Watch Details
                    watchDetailsJob?.cancel()
                    commentsJob?.cancel()
                    relatedPaginationJob?.cancel()
                    relatedPageIndex = 0
                    mixPaginationJob?.cancel()
                    mixPageIndex = 0
                    _uiState.update {
                        it.copy(
                            videoComments = emptyList(),
                            commentsNextToken = null,
                            commentsTotalCountText = "",
                            relatedContinuationToken = null,
                            isCommentsLoading = false,
                            mixSeedTrackId = track.id,
                            mixExtraTracks = emptyList(),
                            isLoadingMoreMix = false
                        )
                    }
                    watchDetailsJob = launch {
                        _uiState.update { it.copy(isWatchDetailsLoading = true, lyricsResult = LyricsResult.Loading) }
                        val lyrics = LyricsAndSponsorBlockRepository.fetchLyrics(track)
                        if (playbackState.value.currentTrack?.id != track.id) return@launch
                        _uiState.update { it.copy(lyricsResult = lyrics) }

                        val vid = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
                        if (vid.length == 11 && _uiState.value.networkStatus.isOnline && !track.isLocal) {
                            val details = repository.fetchWatchDetails(vid, resolveEffectiveQuality())
                            if (playbackState.value.currentTrack?.id != track.id) return@launch
                            _uiState.update { state ->
                                state.copy(
                                    activeWatchDetails = details,
                                    relatedInfiniteTracks = details?.relatedTracks.orEmpty(),
                                    relatedContinuationToken = details?.relatedContinuationToken,
                                    videoComments = details?.comments.orEmpty(),
                                    commentsTotalCountText = details?.commentCountText.orEmpty(),
                                    isWatchDetailsLoading = false
                                )
                            }
                        } else {
                            _uiState.update {
                                it.copy(
                                    activeWatchDetails = null,
                                    relatedInfiniteTracks = emptyList(),
                                    relatedContinuationToken = null,
                                    videoComments = emptyList(),
                                    commentsNextToken = null,
                                    commentsTotalCountText = "",
                                    isWatchDetailsLoading = false
                                )
                            }
                        }
                    }
                }
        }
        // SN71: Watch for LOGIN_REQUIRED / bot check stream failures to show diagnostic dialog
        viewModelScope.launch {
            playbackState.map { it.hasStreamError to it.streamErrorMessage.orEmpty() }
                .distinctUntilChanged()
                .collect { (hasErr, msg) ->
                    if (hasErr && (
                            msg.contains("LOGIN_REQUIRED", ignoreCase = true) ||
                                msg.contains("sign in", ignoreCase = true) ||
                                msg.contains("bot", ignoreCase = true)
                            )
                    ) {
                        _uiState.update { it.copy(showLoginRequiredDialog = true) }
                    }
                }
        }
    }

    private fun bootstrapCatalogAndResumeState() {
        pushAppNotificationAlert(
            title = "Royal YT Music Native Engine Active",
            message = "Streaming with 120Hz smooth playback, zero WebView overhead, and offline Media3 support."
        )
        viewModelScope.launch(Dispatchers.IO) {
            delay(180L)
            withTimeoutOrNull(4_000L) {
                repository.initializeDefaultFoldersAndCatalog()
            }
            withTimeoutOrNull(4_000L) {
                repository.auditAndCleanLocalStorage()
            }
            runCatching { DownloadForegroundService.resumePendingQueue(appContext) }
            withTimeoutOrNull(4_000L) {
                refreshAppCacheSizeInternal()
            }
            if (PermissionGateHelper.hasLocalMediaPermission(appContext)) {
                withTimeoutOrNull(4_000L) {
                    scanDeviceLocalMedia()
                }
            }
            if (networkMonitor.currentStatus().isOnline) {
                refreshHomeFeed(isColdStart = true)
            }
        }
    }

    private fun resolveEffectiveQuality(): AudioQuality {
        val st = _uiState.value
        val base = if (st.networkStatus.isWifiOrUnmetered) {
            when (st.wifiQualityPref) {
                VideoQualityPref.DATA_SAVER -> AudioQuality.DATA_SAVER
                else -> AudioQuality.HIGH_QUALITY
            }
        } else {
            when (st.mobileQualityPref) {
                VideoQualityPref.DATA_SAVER -> AudioQuality.DATA_SAVER
                VideoQualityPref.HIGH -> AudioQuality.HIGH_QUALITY
                VideoQualityPref.AUTO -> AudioQuality.STANDARD_MP3
            }
        }
        return ActiveQualityPolicyHolder.resolveEffectiveAudioQuality(base)
    }

    // --- Navigation ---
    fun selectTab(tab: MainTab) {
        _uiState.update {
            it.copy(
                selectedTab = tab,
                fullScreenRoute = FullScreenRoute.NONE,
                autoRoutedOfflineToLibrary = false
            )
        }
        if (tab == MainTab.LOCAL && PermissionGateHelper.hasLocalMediaPermission(appContext)) {
            scanDeviceLocalMedia()
        }
    }

    fun selectHomeCategory(category: String) {
        val current = _uiState.value.selectedHomeCategory
        if (category == current && _uiState.value.homeTracks.isNotEmpty() && !_uiState.value.feedTimedOut) {
            // Re-tapping active chip triggers a fresh SAME-category refresh
            refreshHomeFeed(category = category, isColdStart = false)
            return
        }
        homeLoadMoreJob?.cancel()
        feedSyncJob?.cancel()
        homeFeedSessionGeneration.incrementAndGet()
        homeLoadMorePage = 0
        homePaginationToken = null
        homePaginationQuery = null
        homePaginationCategory = category
        _uiState.update { state ->
            state.copy(
                selectedHomeCategory = category,
                homeTracks = if (category != current) {
                    filterTracksByCategory(state.allTracks, category, state.reportedVideoIds)
                } else {
                    state.homeTracks
                },
                isLoadingMoreFeed = false,
                homeLoadMoreFailed = false,
                feedTimedOut = false
            )
        }
        refreshHomeFeed(category = category, isColdStart = true)
        AdTargetingManager.recordCategoryView(appContext, category)
        if (category != current && _uiState.value.networkStatus.isOnline) {
            AdManager.ensureHomeNativeAds(appContext, category)
        }
    }

    fun openSearchScreen() {
        _uiState.update { it.copy(fullScreenRoute = FullScreenRoute.SEARCH) }
    }

    fun openSettingsScreen(page: SettingsSubPage = SettingsSubPage.HUB) {
        _uiState.update {
            it.copy(
                fullScreenRoute = FullScreenRoute.SETTINGS,
                settingsSubPage = page
            )
        }
        refreshAppCacheSize()
    }

    fun setSettingsSubPage(page: SettingsSubPage) {
        _uiState.update { it.copy(settingsSubPage = page) }
        if (page == SettingsSubPage.DOWNLOADS_STORAGE) {
            refreshAppCacheSize()
        }
    }

    fun openStatsRecapScreen() {
        _uiState.update { it.copy(fullScreenRoute = FullScreenRoute.STATS_RECAP) }
    }

    fun closeFullScreenRoute() {
        _uiState.update {
            it.copy(
                fullScreenRoute = FullScreenRoute.NONE,
                activePlayerOverlay = PlayerSheetOverlay.NONE
            )
        }
    }

    fun setFullPlayerOpen(open: Boolean) {
        if (open &&
            _uiState.value.activePlayerMediaMode == PlayerMediaMode.MP4 &&
            playbackState.value.isBackgroundVideoDecodingPaused
        ) {
            playbackService?.resumeVideoTrackKeepStream()
        }
        _uiState.update {
            it.copy(
                fullScreenRoute = if (open) FullScreenRoute.NOW_PLAYING else FullScreenRoute.NONE,
                activePlayerOverlay = if (open) it.activePlayerOverlay else PlayerSheetOverlay.NONE
            )
        }
    }

    fun setPlayerOverlay(overlay: PlayerSheetOverlay) {
        _uiState.update { it.copy(activePlayerOverlay = overlay) }
        if (overlay == PlayerSheetOverlay.COMMENTS) {
            val currentTrack = playbackState.value.currentTrack
            val vid = currentTrack?.youtubeVideoId?.removePrefix("yt_live_")?.removePrefix("yt_")?.trim().orEmpty()
            if (vid.length == 11 && _uiState.value.networkStatus.isOnline && _uiState.value.videoComments.size <= 3) {
                loadCommentsForTrack(vid, loadMore = false)
            }
        }
    }

    fun setPipModeActive(active: Boolean) {
        _uiState.update { it.copy(isPipModeActive = active) }
        playbackService?.setSystemPipShowing(active)
    }

    fun onAppForegroundChanged(inForeground: Boolean) {
        isAppInForeground = inForeground
        if (inForeground) {
            playbackService?.handleAppForegroundTransition()
        } else {
            playbackService?.handleAppBackgroundTransition()
        }
    }

    fun launchFloatingPopup(context: Context, onPipFallback: () -> Unit) {
        if (_uiState.value.activePlayerMediaMode != PlayerMediaMode.MP4) {
            setActivePlayerMediaMode(PlayerMediaMode.MP4)
        }
        if (PermissionGateHelper.canDrawOverlays(context)) {
            FloatingPopupWindowService.showPopup(context)
            PermissionGateHelper.findActivity(context)?.moveTaskToBack(true)
        } else {
            PermissionGateHelper.requestOverlayPermission(context)
            showSnackbar("Allow Display over other apps for floating popup player")
            onPipFallback()
        }
    }

    fun setVideoQualityLabel(label: String) {
        playbackService?.setVideoQualityLabel(label, reloadIfVideoActive = true)
        showSnackbar("Video quality: $label")
    }

    fun saveCaptionStyle(
        position: com.royalyt.music.data.local.CaptionPositionOption,
        colorHex: Long,
        fontSizeSp: Float
    ) {
        val clamped = fontSizeSp.coerceIn(11f, 26f)
        _uiState.update {
            it.copy(
                captionPosition = position,
                captionColorHex = colorHex,
                captionFontSizeSp = clamped
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.saveCaptionPosition(position)
            prefsRepo.saveCaptionColorHex(colorHex)
            prefsRepo.saveCaptionFontSizeSp(clamped)
        }
    }

    fun selectLibraryTab(tab: LibrarySectionTab) {
        _uiState.update { it.copy(selectedLibraryTab = tab, activeFolderDetailId = null) }
        if (tab == LibrarySectionTab.LOCAL_FILES && PermissionGateHelper.hasLocalMediaPermission(appContext)) {
            scanDeviceLocalMedia()
        }
    }

    fun selectHistoryFilter(filter: HistoryCategoryFilter) {
        _uiState.update { it.copy(selectedHistoryFilter = filter) }
    }

    fun openFolderDetail(folderId: Long?) {
        _uiState.update { it.copy(activeFolderDetailId = folderId) }
    }

    fun routeOfflineToDownloads() {
        _uiState.update {
            it.copy(
                selectedTab = MainTab.LIBRARY,
                selectedLibraryTab = LibrarySectionTab.DOWNLOADS,
                activeFolderDetailId = null,
                fullScreenRoute = FullScreenRoute.NONE,
                autoRoutedOfflineToLibrary = true
            )
        }
    }

    // --- Home Feed & Pagination ---
    fun refreshHomeFeed(
        category: String = _uiState.value.selectedHomeCategory,
        isColdStart: Boolean = false
    ) {
        val lockedCategory = category.ifBlank { "All" }
        homeLoadMoreJob?.cancel()
        feedSyncJob?.cancel()
        val generation = homeFeedSessionGeneration.incrementAndGet()
        homeLoadMorePage = 0
        homePaginationToken = null
        homePaginationQuery = null
        homePaginationCategory = lockedCategory

        if (!_uiState.value.networkStatus.isOnline) {
            _uiState.update {
                it.copy(
                    selectedHomeCategory = lockedCategory,
                    isFeedLoading = false,
                    isRefreshingFeed = false,
                    isLoadingMoreFeed = false,
                    homeLoadMoreFailed = false,
                    homeTracks = filterTracksByCategory(it.allTracks, lockedCategory, it.reportedVideoIds)
                )
            }
            return
        }

        val candidateSeed = homeRefreshSeed.addAndGet(kotlin.random.Random.nextInt(3, 37))
        val prevShownForCategory = synchronized(lastRefreshVideoIdsByCategory) {
            lastRefreshVideoIdsByCategory[lockedCategory].orEmpty()
        }
        val prevQueriesForCategory = synchronized(lastRefreshQueriesByCategory) {
            lastRefreshQueriesByCategory[lockedCategory].orEmpty()
        }

        feedSyncJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val (effectiveSeed, persistedRecentIds) = prefsRepo.readAndAdvanceHomeFeedSeed(candidateSeed)
                val demoteIds = (persistedRecentIds + latestRecentlyShownHomeIds + prevShownForCategory).toSet()
                val queries = HomeFeedCatalogs.queriesForCategory(
                    category = lockedCategory,
                    refreshSeed = effectiveSeed,
                    preferredCategoryScores = latestCategoryAffinityScores,
                    preferredArtistScores = latestArtistAffinityScores,
                    excludeQueries = prevQueriesForCategory
                )
                synchronized(lastRefreshQueriesByCategory) {
                    lastRefreshQueriesByCategory[lockedCategory] = queries.map { it.first }.toSet()
                }
                if (generation != homeFeedSessionGeneration.get()) return@launch

                _uiState.update {
                    it.copy(
                        selectedHomeCategory = lockedCategory,
                        isFeedLoading = isColdStart || it.homeTracks.isEmpty(),
                        isRefreshingFeed = true,
                        isLoadingMoreFeed = false,
                        feedTimedOut = false,
                        homeLoadMoreFailed = false,
                        dailyMixSessionSeed = kotlin.math.abs(effectiveSeed) + 1
                    )
                }

                val syncResultOrNull = withTimeoutOrNull(9_000L) {
                    runCatching {
                        repository.syncYouTubeHomeFeedWithCursor(
                            quality = resolveEffectiveQuality(),
                            queries = queries,
                            demoteVideoIds = demoteIds,
                            shuffleSeed = effectiveSeed
                        )
                    }.getOrNull()
                }

                if (generation != homeFeedSessionGeneration.get()) return@launch

                val timedOut = syncResultOrNull == null
                val synced = syncResultOrNull?.tracks.orEmpty()
                if (!syncResultOrNull?.nextContinuationToken.isNullOrBlank()) {
                    homePaginationToken = syncResultOrNull?.nextContinuationToken
                    homePaginationQuery = syncResultOrNull?.seedQuery
                    homePaginationCategory = syncResultOrNull?.seedCategory ?: lockedCategory
                }

                var topShownToPersist: List<String> = emptyList()
                _uiState.update { state ->
                    if (state.selectedHomeCategory != lockedCategory) return@update state
                    val filteredSynced = synced
                        .filterNot { isTrackReported(it, state.reportedVideoIds) || isDownloadedOrLocal(it) }
                        .distinctBy { it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id } }

                    // Rotate unseen tracks ahead of previously displayed tracks strictly within lockedCategory
                    val prevSet = prevShownForCategory.toSet()
                    val rotatedSynced = if (prevSet.isNotEmpty() && filteredSynced.size > 4) {
                        val (seenBefore, brandNew) = filteredSynced.partition {
                            val vid = it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id }
                            vid in prevSet
                        }
                        if (brandNew.isNotEmpty()) brandNew + seenBefore else filteredSynced.shuffled(
                            java.util.Random(effectiveSeed.toLong() xor System.nanoTime())
                        )
                    } else {
                        filteredSynced
                    }

                    val list = rotatedSynced.ifEmpty {
                        val fallback = filterTracksByCategory(state.allTracks, lockedCategory, state.reportedVideoIds)
                        fallback.shuffled(java.util.Random(effectiveSeed.toLong() xor System.nanoTime()))
                    }

                    topShownToPersist = list.take(20).map {
                        it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id }
                    }
                    state.copy(
                        homeTracks = list,
                        isFeedLoading = false,
                        isRefreshingFeed = false,
                        feedTimedOut = timedOut && list.isEmpty(),
                        dailyMixSessionSeed = kotlin.math.abs(effectiveSeed) + 1
                    )
                }

                if (topShownToPersist.isNotEmpty()) {
                    synchronized(lastRefreshVideoIdsByCategory) {
                        val updated = (topShownToPersist + prevShownForCategory).distinct().take(120)
                        lastRefreshVideoIdsByCategory[lockedCategory] = updated
                    }
                    prefsRepo.recordRecentlyShownHomeVideoIds(topShownToPersist, maxCount = 40)
                }
            } finally {
                if (generation == homeFeedSessionGeneration.get()) {
                    _uiState.update {
                        if (it.isFeedLoading || it.isRefreshingFeed) {
                            it.copy(isFeedLoading = false, isRefreshingFeed = false)
                        } else it
                    }
                }
            }
        }
    }

    fun loadMoreHomeFeed() {
        val state = _uiState.value
        if (state.isLoadingMoreFeed || state.isRefreshingFeed) return
        if (!state.networkStatus.isOnline) {
            _uiState.update { it.copy(homeLoadMoreFailed = true) }
            return
        }
        val lockedCategory = state.selectedHomeCategory.ifBlank { "All" }
        val generation = homeFeedSessionGeneration.get()

        homeLoadMoreJob?.cancel()
        homeLoadMoreJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingMoreFeed = true, homeLoadMoreFailed = false) }
            var totalAppended = 0

            try {
                val reported = _uiState.value.reportedVideoIds
                val exclude = _uiState.value.homeTracks.mapTo(HashSet()) {
                    it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id }
                }.apply { addAll(reported) }

                // Up to 5 fast rounds: consume YouTube continuationToken first, then rotate strictly category-locked queries
                for (attempt in 0 until 5) {
                    if (generation != homeFeedSessionGeneration.get()) break
                    val activeToken = homePaginationToken?.takeIf { it.isNotBlank() }
                    val (queryText, queryCategory) = if (activeToken != null && !homePaginationQuery.isNullOrBlank()) {
                        homePaginationQuery!! to (homePaginationCategory ?: lockedCategory)
                    } else {
                        val idx = homeLoadMorePage++
                        val seed = homeRefreshSeed.addAndGet(kotlin.random.Random.nextInt(1, 13))
                        HomeFeedCatalogs.nextPaginationQueryForCategory(
                            category = lockedCategory,
                            rotationIndex = idx,
                            seed = seed
                        )
                    }

                    val pageResultOrNull = withTimeoutOrNull(6_500L) {
                        repository.fetchHomePaginationPage(
                            query = queryText,
                            categoryLabel = queryCategory,
                            continuationToken = activeToken,
                            excludeVideoIds = exclude,
                            quality = resolveEffectiveQuality()
                        )
                    }

                    if (generation != homeFeedSessionGeneration.get()) break

                    if (pageResultOrNull == null) {
                        // Drop stalled continuation token so next attempt rotates to a fresh keyword query
                        homePaginationToken = null
                        homePaginationQuery = null
                        continue
                    }

                    // Advance or clear continuation cursor cleanly
                    if (!pageResultOrNull.nextContinuationToken.isNullOrBlank() && pageResultOrNull.tracks.isNotEmpty()) {
                        homePaginationToken = pageResultOrNull.nextContinuationToken
                        homePaginationQuery = queryText
                        homePaginationCategory = queryCategory
                    } else {
                        homePaginationToken = null
                        homePaginationQuery = null
                    }

                    val freshTracks = pageResultOrNull.tracks.filter { t ->
                        val cleanVid = t.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { t.id }
                        !isTrackReported(t, reported) &&
                            !isDownloadedOrLocal(t) &&
                            cleanVid.isNotEmpty() &&
                            exclude.add(cleanVid)
                    }

                    if (freshTracks.isNotEmpty()) {
                        totalAppended += freshTracks.size
                        // Stream immediately to UI — never stall waiting for all rounds to finish
                        _uiState.update { s ->
                            if (s.selectedHomeCategory != lockedCategory || generation != homeFeedSessionGeneration.get()) {
                                return@update s
                            }
                            val merged = (s.homeTracks + freshTracks).distinctBy {
                                it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id }
                            }
                            s.copy(homeTracks = merged, homeLoadMoreFailed = false)
                        }
                        if (totalAppended >= 10) break
                    }
                }
            } finally {
                if (generation == homeFeedSessionGeneration.get()) {
                    _uiState.update { s ->
                        s.copy(
                            isLoadingMoreFeed = false,
                            homeLoadMoreFailed = totalAppended == 0
                        )
                    }
                }
            }
        }
    }

    /**
     * SN1/SN2/SN5: Unlimited infinite Mix pagination for MixPlaylistSheet.
     * Fetches mood/language/category-matched tracks on Dispatchers.IO and deduplicates strictly by videoId.
     */
    fun loadMoreMixTracks(seedTrack: TrackEntity, currentDisplayedIds: Set<String> = emptySet()) {
        val state = _uiState.value
        if (state.isLoadingMoreMix && state.mixSeedTrackId == seedTrack.id) return
        if (!state.networkStatus.isOnline) {
            _uiState.update { it.copy(mixSeedTrackId = seedTrack.id, mixLoadMoreFailed = true) }
            return
        }
        val existingIds = HashSet<String>(currentDisplayedIds).apply {
            state.mixExtraTracks.forEach {
                val vid = it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
                if (vid.isNotEmpty()) add(vid)
                add(it.id)
            }
            val seedVid = seedTrack.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
            if (seedVid.isNotEmpty()) add(seedVid)
            add(seedTrack.id)
            addAll(state.reportedVideoIds)
            addAll(state.dislikedVideoIds)
        }
        val pageIdx = mixPageIndex++
        mixPaginationJob?.cancel()
        mixPaginationJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingMoreMix = true, mixLoadMoreFailed = false, mixSeedTrackId = seedTrack.id) }
            val freshOrNull = withTimeoutOrNull(10_000L) {
                runCatching {
                    repository.fetchInfiniteMixTracksPage(
                        seedTrack = seedTrack,
                        pageIndex = pageIdx,
                        excludeVideoIds = existingIds,
                        quality = resolveEffectiveQuality()
                    )
                }.getOrNull()
            }

            _uiState.update { st ->
                if (st.mixSeedTrackId != seedTrack.id) {
                    return@update st.copy(isLoadingMoreMix = false)
                }
                val fresh = freshOrNull.orEmpty()
                val seen = st.mixExtraTracks.mapTo(HashSet()) {
                    it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id }
                }
                existingIds.forEach { seen.add(it) }
                val unique = fresh.filter { cand ->
                    val clean = cand.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { cand.id }
                    clean.isNotEmpty() && seen.add(clean)
                }
                st.copy(
                    mixExtraTracks = st.mixExtraTracks + unique,
                    isLoadingMoreMix = false,
                    mixLoadMoreFailed = freshOrNull == null || (unique.isEmpty() && !st.networkStatus.isOnline)
                )
            }
        }
    }

    private fun isTrackReported(track: TrackEntity, reportedIds: Set<String>): Boolean {
        if (reportedIds.isEmpty()) return false
        val clean = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        return clean in reportedIds || track.id in reportedIds
    }

    private fun isDownloadedOrLocal(track: TrackEntity): Boolean =
        track.isDownloaded || track.isLocal || !track.localFilePath.isNullOrBlank()

    private fun filterTracksByCategory(
        tracks: List<TrackEntity>,
        category: String,
        reportedIds: Set<String> = _uiState.value.reportedVideoIds
    ): List<TrackEntity> {
        // Strictly keep downloaded/local files out of the Home tab feed
        val safe = ContentSafetyFilter.filterTracks(tracks)
            .filterNot { isTrackReported(it, reportedIds) || isDownloadedOrLocal(it) }
        if (category == "All") return safe
        val matched = safe.filter {
            it.category.equals(category, ignoreCase = true) ||
                it.title.contains(category, ignoreCase = true)
        }
        // Strictly NEVER leak unrelated languages into locked categories (Bhojpuri, Hindi, Tamil, etc.)
        return if (HomeFeedCatalogs.isStrictLockedCategory(category)) {
            matched
        } else {
            matched.ifEmpty { safe }
        }
    }

    // --- Playback Controls ---
    fun playTrack(
        track: TrackEntity,
        queue: List<TrackEntity> = emptyList(),
        openFullPlayer: Boolean = false
    ) {
        if (ContentSafetyFilter.isTrackBlocked(track)) {
            showSnackbar(ContentSafetyFilter.NOT_FOUND_MESSAGE)
            return
        }
        val state = _uiState.value
        if (!track.isDownloaded && !track.isLocal && !state.networkStatus.isOnline) {
            showSnackbar("Offline mode: Opening your Downloads")
            routeOfflineToDownloads()
            return
        }
        val serviceIntent = Intent(appContext, AudioPlaybackService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { appContext.startForegroundService(serviceIntent) }
        } else {
            runCatching { appContext.startService(serviceIntent) }
        }

        val resolvedQueue = queue.ifEmpty {
            listOf(track) + state.homeTracks.filter { it.id != track.id }.take(20)
        }
        if (openFullPlayer &&
            _uiState.value.activePlayerMediaMode == PlayerMediaMode.MP4 &&
            playbackState.value.isBackgroundVideoDecodingPaused
        ) {
            playbackService?.resumeVideoTrackKeepStream()
        }
        playbackService?.playTrack(track, resolvedQueue)
        AdTargetingManager.recordCategoryView(appContext, track.category)
        if (openFullPlayer) {
            _uiState.update { it.copy(fullScreenRoute = FullScreenRoute.NOW_PLAYING) }
        }
    }

    fun playInBackgroundAudio(track: TrackEntity) {
        _uiState.update { it.copy(activePlayerMediaMode = PlayerMediaMode.MP3, optionsMenuTrack = null) }
        playbackService?.setPreferVideoStream(preferVideo = false, reloadCurrentIfNeeded = false)
        playTrack(track, openFullPlayer = false)
        showSnackbar("Playing audio in background: ${track.title}")
    }

    /**
     * SN1–SN3, SN35–SN37: Zero-reload Background Audio Handoff.
     * Switches the currently playing MP4 video stream straight to background audio
     * by disabling C.TRACK_TYPE_VIDEO and minimizing without reloading or buffering.
     */
    fun switchToBackgroundAudioZeroReload() {
        val current = playbackState.value.currentTrack ?: return
        playbackService?.switchToBackgroundAudioKeepStream()
        _uiState.update {
            it.copy(
                fullScreenRoute = FullScreenRoute.NONE,
                activePlayerOverlay = PlayerSheetOverlay.NONE
            )
        }
        showSnackbar("Background audio active: ${current.title}")
    }

    fun toggleMiniPlayerAudioOnlyMode() {
        val service = playbackService ?: return
        if (playbackState.value.isBackgroundVideoDecodingPaused) {
            service.resumeVideoTrackKeepStream()
            showSnackbar("Video stream resumed")
        } else {
            service.switchToBackgroundAudioKeepStream()
            showSnackbar("Audio-only background mode enabled")
        }
    }

    fun resumeLastSavedSession() {
        val saved = _uiState.value.resumeLastSession ?: return
        viewModelScope.launch {
            val track = musicDao.getTrackById(saved.trackId)
                ?: _uiState.value.allTracks.firstOrNull { it.id == saved.trackId }
                ?: return@launch
            _uiState.update { it.copy(activePlayerMediaMode = saved.mediaMode) }
            playbackService?.setPreferVideoStream(saved.mediaMode == PlayerMediaMode.MP4, reloadCurrentIfNeeded = false)
            playbackService?.playTrack(track, listOf(track))
            delay(400)
            if (saved.positionMs > 1500L) {
                playbackService?.seekTo(saved.positionMs)
            }
        }
    }

    fun togglePlayPause() {
        val service = playbackService
        if (service != null) {
            service.togglePlayPause()
        } else {
            resumeLastSavedSession()
        }
    }

    fun pausePlayback() {
        playbackService?.pausePlayback(byUser = true)
    }

    fun skipNext() { playbackService?.skipToNext() }
    fun skipPrevious() { playbackService?.skipToPrevious() }
    fun seekTo(positionMs: Long) { playbackService?.seekTo(positionMs) }
    fun seekByDelta(deltaMs: Long) { playbackService?.seekByDelta(deltaMs) }
    fun rewind10s() { playbackService?.seekByDelta(-(_uiState.value.doubleTapSeekSeconds * 1000L)) }
    fun fastForward10s() { playbackService?.seekByDelta(_uiState.value.doubleTapSeekSeconds * 1000L) }
    fun setUserScrubbing(scrubbing: Boolean) { playbackService?.setUserScrubbing(scrubbing) }
    fun toggleShuffle() { playbackService?.toggleShuffle() }
    fun cycleRepeatMode() { playbackService?.cycleRepeatMode() }
    fun toggleAutoplayRadio() { playbackService?.toggleAutoplayRadio() }
    fun retryStream() { playbackService?.retryCurrentTrackStream() }
    fun closeMiniPlayer() { playbackService?.closeAndStopPlayback() }
    fun undoSponsorSkip() { playbackService?.undoLastSponsorSkip() }
    fun dismissSponsorBanner() { playbackService?.dismissSponsorSkipBanner() }

    fun setActivePlayerMediaMode(mode: PlayerMediaMode) {
        val current = _uiState.value.activePlayerMediaMode
        _uiState.update { it.copy(activePlayerMediaMode = mode) }
        if (mode == PlayerMediaMode.MP4 && playbackState.value.isBackgroundVideoDecodingPaused) {
            playbackService?.resumeVideoTrackKeepStream()
        }
        playbackService?.setPreferVideoStream(
            preferVideo = mode == PlayerMediaMode.MP4,
            reloadCurrentIfNeeded = current != mode
        )
    }

    fun attachVideoSurface(surfaceView: SurfaceView?) {
        playbackService?.attachOfflineVideoSurface(surfaceView)
    }

    fun detachVideoSurface(surfaceView: SurfaceView?) {
        playbackService?.detachOfflineVideoSurface(surfaceView)
    }

    fun addTrackToQueueNext(track: TrackEntity) {
        playbackService?.addTrackToQueueNext(track)
        showSnackbar("Playing next: ${track.title}")
    }

    fun addTrackToQueueEnd(track: TrackEntity) {
        playbackService?.appendTracksToQueue(listOf(track))
        showSnackbar("Added to queue: ${track.title}")
    }

    fun toggleCaptions() {
        val next = !playbackState.value.captionsEnabled
        playbackService?.setCaptionsEnabled(next)
        viewModelScope.launch { prefsRepo.saveCaptionsEnabled(next) }
        showSnackbar(if (next) "Captions enabled" else "Captions turned off")
    }

    fun setDescriptionSheetOpen(open: Boolean) {
        _uiState.update { it.copy(showDescriptionSheet = open) }
    }

    fun dismissLoginRequiredDialog() {
        _uiState.update { it.copy(showLoginRequiredDialog = false) }
    }

    fun searchHashtag(tag: String) {
        val clean = tag.trim()
        if (clean.isEmpty()) return
        _uiState.update {
            it.copy(
                showDescriptionSheet = false,
                fullScreenRoute = FullScreenRoute.SEARCH,
                searchQuery = clean
            )
        }
        executeSearch(clean)
    }

    fun loadMoreRelatedTracks() {
        val seed = playbackState.value.currentTrack ?: return
        if (_uiState.value.isLoadingMoreRelated || !_uiState.value.networkStatus.isOnline) return
        val existingIds = _uiState.value.relatedInfiniteTracks
            .mapTo(HashSet()) { it.track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim() }
        existingIds.add(seed.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim())

        relatedPaginationJob?.cancel()
        relatedPaginationJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingMoreRelated = true) }
            val quality = resolveEffectiveQuality()
            val token = _uiState.value.relatedContinuationToken

            val (contTracks, nextToken) = if (!token.isNullOrBlank()) {
                repository.fetchRelatedContinuationPage(token, existingIds, quality)
            } else {
                emptyList<com.royalyt.music.data.remote.RelatedWatchTrack>() to null
            }

            val finalBatch = if (contTracks.isNotEmpty()) {
                contTracks
            } else {
                val fallback = repository.fetchInfiniteRelatedTracksPage(
                    seedTrack = seed,
                    pageIndex = relatedPageIndex++,
                    excludeVideoIds = existingIds,
                    quality = quality
                )
                fallback
            }

            if (playbackState.value.currentTrack?.id != seed.id) {
                _uiState.update { it.copy(isLoadingMoreRelated = false) }
                return@launch
            }
            _uiState.update { st ->
                val seen = st.relatedInfiniteTracks.mapTo(HashSet()) { it.track.youtubeVideoId }
                val unique = finalBatch.filter { it.track.youtubeVideoId.isNotBlank() && seen.add(it.track.youtubeVideoId) }
                st.copy(
                    relatedInfiniteTracks = st.relatedInfiniteTracks + unique,
                    relatedContinuationToken = nextToken,
                    isLoadingMoreRelated = false
                )
            }
        }
    }

    fun moveTrackInQueue(fromIndex: Int, toIndex: Int) {
        playbackService?.moveTrackInQueue(fromIndex, toIndex)
    }

    fun removeTrackFromQueue(trackId: String) {
        playbackService?.removeTrackFromQueue(trackId)
    }

    fun clearUpNextQueue() {
        playbackService?.clearUpNextQueue()
    }

    fun applyAudioDspProfile(
        volumeBoostPercent: Int,
        toneVocalLevel: Int,
        musicBassLevel: Int,
        soundStyle: AudioSoundStyle
    ) {
        _uiState.update {
            it.copy(
                volumeBoostPercent = volumeBoostPercent.coerceIn(0, 300),
                toneVocalLevel = toneVocalLevel.coerceIn(-10, 10),
                musicBassLevel = musicBassLevel.coerceIn(-10, 10),
                audioSoundStyle = soundStyle
            )
        }
        playbackService?.applyIosAudioProfile(volumeBoostPercent, toneVocalLevel, musicBassLevel, soundStyle, true)
        viewModelScope.launch {
            prefsRepo.saveIosAudioProfile(volumeBoostPercent, toneVocalLevel, musicBassLevel, soundStyle)
        }
    }

    fun setEqualizerBand(bandIndex: Int, levelMb: Int) { playbackService?.setEqualizerBandLevel(bandIndex, levelMb) }
    fun applyEqualizerPreset(presetName: String) { playbackService?.applyEqualizerPreset(presetName) }
    fun setBassBoostStrength(strength: Int) { playbackService?.setBassBoostStrength(strength) }
    fun setPlaybackSpeed(speed: Float) {
        playbackService?.setPlaybackSpeed(speed)
        val cur = playbackState.value.currentTrack
        if (cur != null) {
            viewModelScope.launch {
                prefsRepo.saveLastPlayedSession(
                    trackId = cur.id,
                    title = cur.title,
                    artist = cur.artist,
                    thumbUrl = cur.thumbnailUrl,
                    positionMs = playbackState.value.currentPositionMs,
                    mediaMode = _uiState.value.activePlayerMediaMode,
                    playbackSpeed = speed
                )
            }
        }
    }
    fun setPlaybackPitch(pitch: Float) { playbackService?.setPlaybackPitch(pitch) }

    fun applySlowedReverbPreset() {
        applyAudioDspProfile(
            volumeBoostPercent = _uiState.value.volumeBoostPercent,
            toneVocalLevel = 0,
            musicBassLevel = 2,
            soundStyle = AudioSoundStyle.LO_FI
        )
        playbackService?.setPlaybackSpeedAndPitch(0.85f, 0.90f)
        showSnackbar("Slowed + Reverb preset applied")
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        _uiState.update { it.copy(skipSilenceEnabled = enabled) }
        playbackService?.setSkipSilenceEnabled(enabled)
        viewModelScope.launch { prefsRepo.saveSkipSilenceEnabled(enabled) }
    }

    fun setAbLoopA() {
        playbackService?.setAbLoopPointA()
        showSnackbar("Loop start (A) marked")
    }

    fun setAbLoopB() {
        playbackService?.setAbLoopPointB()
        showSnackbar("Loop end (B) active")
    }

    fun clearAbLoop() {
        playbackService?.clearAbLoop()
        showSnackbar("A-B Loop cleared")
    }

    fun loadCommentsForTrack(videoId: String, loadMore: Boolean = false) {
        val cleanId = videoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        if (cleanId.length != 11 || !_uiState.value.networkStatus.isOnline) return
        val token = if (loadMore) _uiState.value.commentsNextToken else null
        if (loadMore && token.isNullOrBlank()) return

        commentsJob?.cancel()
        commentsJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isCommentsLoading = true) }
            val page = runCatching {
                repository.fetchCommentsPage(cleanId, token)
            }.getOrNull()
            _uiState.update { st ->
                val combined = if (loadMore) {
                    (st.videoComments + page?.comments.orEmpty()).distinctBy { "${it.author}:${it.text}" }
                } else {
                    page?.comments.orEmpty().ifEmpty { st.videoComments }
                }
                st.copy(
                    videoComments = combined,
                    commentsNextToken = page?.nextContinuationToken,
                    commentsTotalCountText = page?.totalCountText?.ifBlank { st.commentsTotalCountText } ?: st.commentsTotalCountText,
                    isCommentsLoading = false
                )
            }
        }
    }

    fun setSleepTimer(option: SleepTimerOption) { playbackService?.setSleepTimerOption(option) }
    fun setCustomSleepTimerMinutes(minutes: Int) { playbackService?.setCustomSleepTimerMinutes(minutes) }

    // --- Search & Deep Links ---
    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        suggestionJob?.cancel()
        if (query.trim().length < 2) {
            _uiState.update { it.copy(searchSuggestions = emptyList()) }
            return
        }
        suggestionJob = viewModelScope.launch(Dispatchers.IO) {
            delay(250L)
            if (_uiState.value.networkStatus.isOnline) {
                val suggestions = repository.fetchLiveSearchSuggestions(query)
                _uiState.update { it.copy(searchSuggestions = suggestions) }
            }
        }
    }

    fun setSearchFilter(filter: SearchFilterType) {
        _uiState.update { it.copy(searchFilter = filter) }
        if (_uiState.value.searchQuery.isNotBlank()) {
            executeSearch(_uiState.value.searchQuery)
        }
    }

    fun setSearchDurationFilter(durationFilter: SearchDurationFilter) {
        _uiState.update { it.copy(searchDurationFilter = durationFilter) }
        if (_uiState.value.searchQuery.isNotBlank()) {
            executeSearch(_uiState.value.searchQuery)
        }
    }

    fun executeSearch(rawQuery: String = _uiState.value.searchQuery) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return
        if (ContentSafetyFilter.isBlockedQuery(query)) {
            showSnackbar(ContentSafetyFilter.NOT_FOUND_MESSAGE)
            return
        }
        val parsed = YouTubeLinkParser.parse(query)
        if (parsed != null) {
            handleParsedYouTubeLink(parsed)
            return
        }
        AdTargetingManager.updateSearchKeywordContext(query)
        if (_uiState.value.networkStatus.isOnline) {
            AdManager.ensureSearchNativeAds(appContext, query)
        }
        val accountKey = _uiState.value.accountKey
        val shouldRecordSearch = !_uiState.value.pauseSearchHistory
        if (!_uiState.value.networkStatus.isOnline) {
            if (shouldRecordSearch) {
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        repository.recordSearchQueryEntry(
                            com.royalyt.music.data.local.SearchHistoryEntity(
                                query = query,
                                accountKey = accountKey
                            )
                        )
                    }
                }
            }
            val localMatches = _uiState.value.downloadedTracks.filter {
                it.title.contains(query, true) || it.artist.contains(query, true)
            }
            _uiState.update { it.copy(searchResults = localMatches, isSearching = false) }
            if (localMatches.isEmpty()) showSnackbar("Offline: search matches only saved files")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            if (shouldRecordSearch) {
                runCatching {
                    repository.recordSearchQueryEntry(
                        com.royalyt.music.data.local.SearchHistoryEntity(
                            query = query,
                            accountKey = accountKey
                        )
                    )
                }
            }
            _uiState.update {
                it.copy(
                    searchQuery = query,
                    isSearching = true,
                    searchSuggestions = emptyList(),
                    searchTimedOut = false
                )
            }
            val pageOrNull = withTimeoutOrNull(9_000L) {
                runCatching {
                    repository.searchYouTubeWithFilter(
                        query = query,
                        filter = _uiState.value.searchFilter,
                        durationFilter = _uiState.value.searchDurationFilter,
                        quality = resolveEffectiveQuality(),
                        continuationToken = null,
                        recordSearchHistory = !_uiState.value.pauseSearchHistory,
                        accountKey = _uiState.value.accountKey
                    )
                }.getOrNull()
            }
            _uiState.update {
                if (pageOrNull == null) {
                    it.copy(isSearching = false, searchTimedOut = true)
                } else {
                    it.copy(
                        searchResults = pageOrNull.tracks,
                        searchChannelResults = pageOrNull.channels,
                        searchNextToken = pageOrNull.nextContinuationToken,
                        isSearching = false,
                        searchTimedOut = false,
                        searchLoadMoreFailed = false
                    )
                }
            }
            searchLoadMorePage = 0
        }
    }

    fun loadMoreSearchResults() {
        val state = _uiState.value
        val baseQuery = state.searchQuery.trim()
        if (baseQuery.isBlank() || state.isLoadingMoreSearch) return
        if (!state.networkStatus.isOnline) {
            _uiState.update { it.copy(searchLoadMoreFailed = true) }
            return
        }
        val token = state.searchNextToken
        val searchModifiers = listOf(
            "official audio", "new songs", "hits", "remix", "HD", "playlist", "nonstop",
            "live", "acoustic", "romantic", "trending", "best", "full", "classic", "jukebox", "viral"
        )
        searchPaginationJob?.cancel()
        searchPaginationJob = viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingMoreSearch = true, searchLoadMoreFailed = false) }
            val existingIds = state.searchResults.mapTo(HashSet()) {
                it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id }
            }
            val collected = mutableListOf<TrackEntity>()
            var nextToken: String? = token
            var timedOut = false

            // SN1/SN5: Use continuation token first, then endlessly rotate related keywords when token runs out
            for (attempt in 0 until 3) {
                val effectiveQuery = if (nextToken != null && attempt == 0) {
                    baseQuery
                } else {
                    val mod = searchModifiers[searchLoadMorePage++ % searchModifiers.size]
                    "$baseQuery $mod"
                }
                val pageOrNull = withTimeoutOrNull(9_000L) {
                    runCatching {
                        repository.searchYouTubeWithFilter(
                            query = effectiveQuery,
                            filter = state.searchFilter,
                            durationFilter = state.searchDurationFilter,
                            quality = resolveEffectiveQuality(),
                            continuationToken = if (attempt == 0) nextToken else null,
                            recordSearchHistory = false,
                            accountKey = state.accountKey
                        )
                    }.getOrNull()
                }
                if (pageOrNull == null) {
                    timedOut = true
                    break
                }
                nextToken = pageOrNull.nextContinuationToken
                val unique = pageOrNull.tracks.filter { t ->
                    val clean = t.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { t.id }
                    clean.isNotEmpty() && existingIds.add(clean)
                }
                collected.addAll(unique)
                if (collected.size >= 8) break
            }

            _uiState.update { s ->
                val merged = (s.searchResults + collected).distinctBy {
                    it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id }
                }
                s.copy(
                    searchResults = merged,
                    searchNextToken = nextToken,
                    isLoadingMoreSearch = false,
                    searchLoadMoreFailed = collected.isEmpty() && (timedOut || !s.networkStatus.isOnline)
                )
            }
        }
    }

    fun handleIncomingYouTubeUrl(url: String) {
        val parsed = YouTubeLinkParser.parse(url) ?: run {
            showSnackbar("Unsupported link format")
            return
        }
        handleParsedYouTubeLink(parsed)
    }

    private fun handleParsedYouTubeLink(parsed: ParsedYouTubeLink) {
        viewModelScope.launch {
            when (parsed) {
                is ParsedYouTubeLink.Video -> {
                    val track = repository.resolveSingleVideoTrack(parsed.videoId, parsed.isShort, parsed.isLive, resolveEffectiveQuality())
                    playTrack(track, listOf(track), openFullPlayer = true)
                }
                is ParsedYouTubeLink.Playlist -> {
                    importYouTubePlaylist(parsed.rawUrl)
                }
                is ParsedYouTubeLink.Channel -> {
                    openChannelProfile(parsed.channelHandleOrName, "@${parsed.channelHandleOrName}", "", "")
                }
            }
        }
    }

    fun openChannelProfile(
        name: String,
        handle: String,
        avatarUrl: String,
        subs: String,
        channelId: String = "",
        videoIdHint: String = ""
    ) {
        val cleanName = name.trim().ifBlank { "Channel" }
        val cleanVid = com.royalyt.music.data.repository.ChannelMetadataCache.normalizeVideoId(videoIdHint)
        val cachedId = channelId.trim().ifBlank {
            com.royalyt.music.data.repository.ChannelMetadataCache.getChannelId(cleanVid, cleanName)
        }
        val cachedAvatar = avatarUrl.trim().ifBlank {
            com.royalyt.music.data.repository.ChannelMetadataCache.getAvatarUrl(cleanVid, cleanName)
        }
        val isSub = cleanName in _uiState.value.subscribedChannels ||
            (cachedId.isNotBlank() && cachedId in _uiState.value.subscribedChannels)
        _uiState.update {
            it.copy(
                fullScreenRoute = FullScreenRoute.CHANNEL_PROFILE,
                channelTimedOut = false,
                channelProfile = ChannelProfileUiState(
                    channelId = cachedId,
                    channelName = cleanName,
                    channelHandle = handle,
                    avatarUrl = cachedAvatar,
                    subscriberCountText = subs,
                    activeTab = ChannelProfileTab.HOME,
                    tracks = emptyList(),
                    isLoading = true,
                    isSubscribed = isSub,
                    errorMessage = null
                )
            )
        }
        if (cachedId.isNotBlank() || handle.isNotBlank()) {
            loadChannelTab(ChannelProfileTab.HOME)
        } else if (cleanVid.length == 11) {
            // SN19: Resolve real channelId (UC...) & avatar from videoId in background before failing
            viewModelScope.launch {
                val resolved = withTimeoutOrNull(8_000L) {
                    repository.resolveChannelMetaFromVideoId(cleanVid)
                }
                if (resolved != null && resolved.channelId.isNotBlank()) {
                    _uiState.update { state ->
                        state.copy(
                            channelProfile = state.channelProfile.copy(
                                channelId = resolved.channelId,
                                channelName = resolved.channelName.ifBlank { state.channelProfile.channelName },
                                avatarUrl = resolved.avatarUrl.ifBlank { state.channelProfile.avatarUrl }
                            )
                        )
                    }
                    loadChannelTab(ChannelProfileTab.HOME)
                } else {
                    _uiState.update { state ->
                        state.copy(
                            channelProfile = state.channelProfile.copy(
                                isLoading = false,
                                errorMessage = "Channel ID unavailable. Please open this channel from Search or a video."
                            )
                        )
                    }
                }
            }
        } else {
            loadChannelTab(ChannelProfileTab.HOME)
        }
    }

    fun loadChannelTab(tab: ChannelProfileTab) {
        val current = _uiState.value.channelProfile
        val targetId = current.channelId.trim()
        val handleHint = current.channelHandle.trim()
        if (targetId.isBlank() && handleHint.isBlank()) {
            _uiState.update {
                it.copy(
                    channelTimedOut = false,
                    channelProfile = it.channelProfile.copy(
                        activeTab = tab,
                        tracks = emptyList(),
                        isLoading = false,
                        errorMessage = "Channel ID unavailable. Please open this channel from Search or a video."
                    )
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    channelTimedOut = false,
                    channelProfile = it.channelProfile.copy(
                        activeTab = tab,
                        tracks = emptyList(),
                        isLoading = true,
                        errorMessage = null
                    )
                )
            }
            val resultOrTimeout = withTimeoutOrNull(10_000L) {
                repository.fetchChannelBrowseTab(
                    channelId = targetId,
                    handleHint = handleHint,
                    tab = tab,
                    quality = resolveEffectiveQuality()
                )
            }
            _uiState.update { state ->
                when {
                    resultOrTimeout == null -> state.copy(
                        channelTimedOut = true,
                        channelProfile = state.channelProfile.copy(
                            isLoading = false,
                            errorMessage = "Connection timed out while loading channel."
                        )
                    )
                    resultOrTimeout.isFailure -> state.copy(
                        channelTimedOut = false,
                        channelProfile = state.channelProfile.copy(
                            tracks = emptyList(),
                            isLoading = false,
                            errorMessage = resultOrTimeout.exceptionOrNull()?.message
                                ?: "Unable to load channel right now. Tap Retry."
                        )
                    )
                    else -> {
                        val browse = resultOrTimeout.getOrThrow()
                        state.copy(
                            channelTimedOut = false,
                            channelProfile = state.channelProfile.copy(
                                channelId = browse.channelId.ifBlank { state.channelProfile.channelId },
                                channelName = browse.channelName.ifBlank { state.channelProfile.channelName },
                                channelHandle = browse.handle.ifBlank { state.channelProfile.channelHandle },
                                avatarUrl = browse.avatarUrl.ifBlank { state.channelProfile.avatarUrl },
                                bannerUrl = browse.bannerUrl.ifBlank { state.channelProfile.bannerUrl },
                                subscriberCountText = browse.subscriberCountText.ifBlank { state.channelProfile.subscriberCountText },
                                videoCountText = browse.videoCountText.ifBlank { state.channelProfile.videoCountText },
                                description = browse.description.ifBlank { state.channelProfile.description },
                                joinDateText = browse.joinDateText.ifBlank { state.channelProfile.joinDateText },
                                hashtags = browse.hashtags.ifEmpty { state.channelProfile.hashtags },
                                isVerified = browse.isVerified || state.channelProfile.isVerified,
                                tracks = browse.tracks,
                                isLoading = false,
                                errorMessage = null
                            )
                        )
                    }
                }
            }
        }
    }

    // --- SN54 Shorts, SN56 Community Polls, SN58 Quick Action Sheet & Smart Loading ---
    fun openShortsPlayer(tracks: List<TrackEntity>, startIndex: Int) {
        if (tracks.isEmpty()) return
        _uiState.update {
            it.copy(
                showShortsPlayer = true,
                activeShortsTracks = tracks,
                activeShortsStartIndex = startIndex.coerceIn(0, tracks.lastIndex)
            )
        }
    }

    fun closeShortsPlayer() {
        _uiState.update { it.copy(showShortsPlayer = false) }
    }

    fun openQuickActionSheet(track: TrackEntity) {
        _uiState.update { it.copy(quickActionTrack = track) }
    }

    fun dismissQuickActionSheet() {
        _uiState.update { it.copy(quickActionTrack = null) }
    }

    fun voteCommunityPoll(postId: String, optionIndex: Int) {
        _uiState.update { state ->
            state.copy(communityPollVotes = state.communityPollVotes + (postId to optionIndex))
        }
    }

    fun refreshNotificationsInbox() {
        viewModelScope.launch {
            _uiState.update { it.copy(isNotificationsRefreshing = true) }
            delay(500L)
            _uiState.update { it.copy(isNotificationsRefreshing = false) }
        }
    }

    fun toggleChannelSubscription(channelName: String) {
        viewModelScope.launch {
            val nowSub = prefsRepo.toggleSubscribedChannel(channelName)
            _uiState.update {
                it.copy(channelProfile = it.channelProfile.copy(isSubscribed = nowSub))
            }
            showSnackbar(if (nowSub) "Subscribed to $channelName" else "Unsubscribed from $channelName")
        }
    }

    // --- Downloads, Offline Vault, MP4 Converter & Local Files ---
    fun requestDownloadPicker(track: TrackEntity?) {
        _uiState.update { it.copy(downloadPickerTrack = track, optionsMenuTrack = null) }
        if (track != null && _uiState.value.networkStatus.isOnline) {
            AdManager.prepareInterstitialForDownload(appContext)
        }
    }

    fun requestFolderPicker(track: TrackEntity?) {
        _uiState.update { it.copy(folderPickerTrack = track, optionsMenuTrack = null) }
    }

    fun openTrackOptions(track: TrackEntity?) {
        _uiState.update { it.copy(optionsMenuTrack = track) }
    }

    fun enqueueTrackDownload(
        track: TrackEntity,
        folderId: Long,
        format: DownloadFormatOption,
        bypassDuplicateCheck: Boolean = false
    ) {
        if (ContentSafetyFilter.isTrackBlocked(track)) {
            showSnackbar(ContentSafetyFilter.NOT_FOUND_MESSAGE)
            return
        }
        val alreadyOnDisk = (track.isDownloaded && !track.localFilePath.isNullOrBlank()) ||
            _uiState.value.downloadedTracks.any { it.id == track.id && it.isDownloaded && !it.localFilePath.isNullOrBlank() }
        val alreadyQueuedOrActive = DownloadProgressStore.detailsMap.value.containsKey(track.id)
        if (!bypassDuplicateCheck && (alreadyOnDisk || alreadyQueuedOrActive)) {
            _uiState.update {
                it.copy(
                    downloadPickerTrack = null,
                    duplicateDownloadPending = Triple(track, folderId, format)
                )
            }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            // SN16: Pre-download exact 10 GB storage vault check
            val currentUsedBytes = repository.getExactOfflineUsedBytes()
            val estimatedNewBytes = format.estimateSizeBytes(track.durationSec)
            val maxBytes = com.royalyt.music.data.repository.LocalMediaDownloadEngine.MAX_OFFLINE_STORAGE_BYTES
            if (currentUsedBytes + estimatedNewBytes > maxBytes) {
                val usedStr = HomeFeedCatalogs.formatStorageBytesExact(currentUsedBytes)
                _uiState.update { it.copy(downloadPickerTrack = null, duplicateDownloadPending = null) }
                showSnackbar("10 GB download limit reached ($usedStr / 10 GB). Free space in Settings → Downloads.")
                return@launch
            }
            repository.insertTracksIgnore(listOf(track))
            val targetFolder = _uiState.value.folders.firstOrNull { it.folderId == folderId }
                ?: _uiState.value.folders.firstOrNull()
                ?: FolderEntity(folderId = 1L, name = "Favorites", description = "", isSystemDefault = true)
            DownloadForegroundService.enqueueDownload(appContext, track.id, targetFolder.folderId, format)
            _uiState.update { it.copy(downloadPickerTrack = null, duplicateDownloadPending = null) }
            showSnackbar("Downloading ${track.title} (${format.badge})")
            val isAudioOnlyActive = playbackState.value.isPlaying &&
                _uiState.value.activePlayerMediaMode != PlayerMediaMode.MP4
            AdManager.onDownloadTapped(
                isForeground = isAppInForeground,
                isAudioOnlyActive = isAudioOnlyActive
            )
        }
    }

    fun confirmDuplicateDownload() {
        val pending = _uiState.value.duplicateDownloadPending ?: return
        _uiState.update { it.copy(duplicateDownloadPending = null) }
        enqueueTrackDownload(pending.first, pending.second, pending.third, bypassDuplicateCheck = true)
    }

    fun dismissDuplicateDownload() {
        _uiState.update { it.copy(duplicateDownloadPending = null) }
    }

    fun pauseDownload(trackId: String) = DownloadForegroundService.sendTrackAction(appContext, DownloadForegroundService.ACTION_PAUSE_TRACK, trackId)
    fun resumeDownload(trackId: String) = DownloadForegroundService.sendTrackAction(appContext, DownloadForegroundService.ACTION_RESUME_TRACK, trackId)
    fun cancelDownload(trackId: String) = DownloadForegroundService.sendTrackAction(appContext, DownloadForegroundService.ACTION_CANCEL_TRACK, trackId)
    fun retryAllFailedDownloads() = DownloadForegroundService.sendGlobalAction(appContext, DownloadForegroundService.ACTION_RETRY_ALL_FAILED)
    fun dismissFailedDownload(trackId: String) = DownloadForegroundService.dismissFailedDownload(trackId)

    fun removeOfflineDownload(track: TrackEntity) {
        viewModelScope.launch {
            repository.removeOfflineMp3(track)
            showSnackbar("Removed offline file for ${track.title}")
        }
    }

    fun convertVideoToAudio(track: TrackEntity) {
        val source = track.localFilePath ?: track.mediaStoreUri
        if (source.isNullOrBlank()) {
            showSnackbar("Download this MP4 video first to extract offline audio")
            return
        }
        if (_uiState.value.activeConversion.isRunning) {
            showSnackbar("Another audio conversion is currently running")
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeConversion = ActiveConversionState(
                        trackTitle = track.title,
                        progress = 0.05f,
                        statusText = "Starting extraction...",
                        isRunning = true
                    ),
                    optionsMenuTrack = null
                )
            }
            val result = Mp4ToAudioConverter.convertToAudio(
                context = appContext,
                sourcePathOrUri = source,
                desiredTitle = track.title
            ) { progress, status ->
                _uiState.update {
                    it.copy(activeConversion = ActiveConversionState(track.title, progress, status, true))
                }
            }
            _uiState.update { it.copy(activeConversion = ActiveConversionState()) }
            when (result) {
                is Mp4ConversionResult.Success -> {
                    showSnackbar("Saved audio: ${result.outputDisplayName}")
                    if (PermissionGateHelper.hasLocalMediaPermission(appContext)) {
                        scanDeviceLocalMedia()
                    }
                }
                is Mp4ConversionResult.Failure -> {
                    showSnackbar("Conversion failed: ${result.reason}")
                }
            }
        }
    }

    fun scanDeviceLocalMedia() {
        if (!PermissionGateHelper.hasLocalMediaPermission(appContext)) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningLocalMedia = true) }
            val scanned = LocalMediaScanner.scanDeviceMedia(appContext)
            _uiState.update {
                it.copy(
                    localAudioTracks = scanned.audioTracks,
                    localVideoTracks = scanned.videoTracks,
                    isScanningLocalMedia = false
                )
            }
        }
    }

    // --- Playlists & Interactions & Local History ---
    fun createPlaylist(name: String, description: String = "") {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            repository.createFolder(clean, description)
            showSnackbar("Created playlist \"$clean\"")
        }
    }

    fun renamePlaylist(folderId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            musicDao.renameFolder(folderId, clean)
            showSnackbar("Renamed playlist to \"$clean\"")
        }
    }

    fun deletePlaylist(folderId: Long) {
        viewModelScope.launch {
            repository.deleteFolder(folderId)
            _uiState.update { state ->
                state.copy(activeFolderDetailId = if (state.activeFolderDetailId == folderId) null else state.activeFolderDetailId)
            }
            showSnackbar("Playlist deleted")
        }
    }

    fun saveTrackPlaylistMemberships(track: TrackEntity, folderIds: Set<Long>, watchLater: Boolean) {
        viewModelScope.launch {
            repository.syncTrackPlaylistMemberships(track, folderIds, _uiState.value.folders, watchLater)
            _uiState.update { it.copy(folderPickerTrack = null) }
            showSnackbar("Saved to playlists")
        }
    }

    fun reorderFolderTracks(folderId: Long, orderedTrackIds: List<String>) {
        viewModelScope.launch {
            QueueManager.persistFolderTrackOrder(musicDao, folderId, orderedTrackIds)
        }
    }

    fun importYouTubePlaylist(urlOrId: String) {
        if (!_uiState.value.networkStatus.isOnline) {
            showSnackbar("Connect to the internet to import a playlist")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(playlistImportInProgress = true, playlistImportStatus = "Fetching playlist tracks...") }
            val result = repository.importYouTubePlaylist(urlOrId, resolveEffectiveQuality()) { loaded, total, text ->
                _uiState.update { it.copy(playlistImportStatus = "$text ($loaded/${total.coerceAtLeast(1)})") }
            }
            _uiState.update { it.copy(playlistImportInProgress = false, playlistImportStatus = "") }
            result.onSuccess { (folder, count) ->
                showSnackbar("Imported $count tracks into \"${folder.name}\"")
            }.onFailure { err ->
                showSnackbar(err.localizedMessage ?: "Could not import playlist")
            }
        }
    }

    fun toggleFavorite(track: TrackEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.toggleFavorite(track)
            playbackService?.syncUpdatedQueueTrack(track.copy(isFavorite = !track.isFavorite))
        }
    }

    fun toggleDislike(track: TrackEntity) {
        val vid = track.youtubeVideoId.ifBlank { track.id }
        val currentlyDisliked = _uiState.value.dislikedVideoIds.contains(vid)
        viewModelScope.launch(Dispatchers.IO) {
            prefsRepo.setVideoDisliked(vid, !currentlyDisliked)
            if (!currentlyDisliked && track.isFavorite) {
                repository.toggleFavorite(track)
                playbackService?.syncUpdatedQueueTrack(track.copy(isFavorite = false))
            }
            showSnackbar(if (!currentlyDisliked) "Marked as disliked" else "Dislike removed")
        }
    }

    fun toggleWatchLater(track: TrackEntity) {
        viewModelScope.launch(Dispatchers.IO) { repository.toggleWatchLater(track) }
    }

    fun recordTrackShare(track: TrackEntity, shareUrl: String, actionLabel: String = "Share") {
        viewModelScope.launch(Dispatchers.IO) { repository.recordShareHistory(track, shareUrl, actionLabel) }
    }

    fun postLocalComment(track: TrackEntity, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val account = _uiState.value.accountProfile
        val authorName = account.displayName.ifBlank { "Guest User" }
        val authorEmail = account.email.ifBlank { "guest" }
        viewModelScope.launch(Dispatchers.IO) {
            repository.recordCommentHistory(
                CommentHistoryEntity(
                    commentId = "cmt_${System.currentTimeMillis()}",
                    targetId = track.id,
                    targetTitle = track.title,
                    authorName = authorName,
                    authorEmail = authorEmail,
                    text = clean
                )
            )
            showSnackbar("Comment saved to local history")
        }
    }

    fun deleteSearchHistoryItem(query: String) {
        val entry = _uiState.value.searchHistory.firstOrNull { it.query == query }
        if (entry != null) {
            deleteSearchHistoryEntry(entry)
        } else {
            viewModelScope.launch { repository.deleteSearchHistoryItem(query, _uiState.value.accountKey) }
        }
    }

    fun deleteSearchHistoryEntry(entry: SearchHistoryEntity) {
        viewModelScope.launch {
            repository.deleteSearchHistoryItem(entry.query, entry.accountKey)
            pendingUndoAction = UndoableDeleteAction.SearchHistory(entry)
            showSnackbar("Removed \"${entry.query}\"", actionLabel = "Undo")
        }
    }

    fun deleteWatchHistoryEntry(historyId: Long) {
        val entry = _uiState.value.playHistory.firstOrNull { it.historyId == historyId }
        if (entry != null) {
            deleteWatchHistoryEntry(entry)
        } else {
            viewModelScope.launch { repository.deletePlayHistoryEntry(historyId) }
        }
    }

    fun deleteWatchHistoryEntry(entry: PlayHistoryEntity) {
        viewModelScope.launch {
            repository.deletePlayHistoryEntry(entry.historyId)
            pendingUndoAction = UndoableDeleteAction.WatchHistory(entry)
            showSnackbar("Removed from Watch History", actionLabel = "Undo")
        }
    }

    fun deleteLikeHistoryEntry(entry: LikeHistoryEntity) {
        viewModelScope.launch {
            repository.removeLikeHistoryEntry(entry.targetId)
            pendingUndoAction = UndoableDeleteAction.LikeHistory(entry)
            showSnackbar("Removed from Likes", actionLabel = "Undo")
        }
    }

    fun deleteShareHistoryEntry(entry: ShareHistoryEntity) {
        viewModelScope.launch {
            repository.deleteShareHistoryEntry(entry.shareId)
            pendingUndoAction = UndoableDeleteAction.ShareHistory(entry)
            showSnackbar("Removed Share Entry", actionLabel = "Undo")
        }
    }

    fun deleteCommentHistoryEntry(entry: CommentHistoryEntity) {
        viewModelScope.launch {
            repository.deleteCommentHistoryEntry(entry.commentId)
            pendingUndoAction = UndoableDeleteAction.CommentHistory(entry)
            showSnackbar("Removed Comment", actionLabel = "Undo")
        }
    }

    fun deleteDownloadHistoryEntry(entry: DownloadHistoryEntity) {
        viewModelScope.launch {
            repository.deleteDownloadHistoryEntry(entry.downloadId)
            pendingUndoAction = UndoableDeleteAction.DownloadHistory(entry)
            showSnackbar("Removed Download Log", actionLabel = "Undo")
        }
    }

    fun removeTrackFromPlaylist(folderId: Long, track: TrackEntity) {
        viewModelScope.launch {
            val crossRef = _uiState.value.folderCrossRefs.firstOrNull {
                it.folderId == folderId && it.trackId == track.id
            }
            repository.removeSingleTrackFromFolder(folderId, track.id)
            pendingUndoAction = UndoableDeleteAction.PlaylistTrack(folderId, track, crossRef?.localFolderFilePath)
            showSnackbar("Removed from playlist", actionLabel = "Undo")
        }
    }

    fun undoLastDeletion() {
        val action = pendingUndoAction ?: return
        pendingUndoAction = null
        viewModelScope.launch {
            when (action) {
                is UndoableDeleteAction.SearchHistory -> repository.restoreSearchHistoryEntry(action.entry)
                is UndoableDeleteAction.WatchHistory -> repository.restorePlayHistoryEntry(action.entry)
                is UndoableDeleteAction.LikeHistory -> repository.restoreLikeHistoryEntry(action.entry)
                is UndoableDeleteAction.ShareHistory -> repository.restoreShareHistoryEntry(action.entry)
                is UndoableDeleteAction.CommentHistory -> repository.restoreCommentHistoryEntry(action.entry)
                is UndoableDeleteAction.DownloadHistory -> repository.restoreDownloadHistoryEntry(action.entry)
                is UndoableDeleteAction.PlaylistTrack -> repository.restoreSingleTrackToFolder(
                    action.folderId,
                    action.track.id,
                    action.localPath
                )
            }
            showSnackbar("Restored item")
        }
    }

    fun removeLocalFileFromAppList(track: TrackEntity) {
        _uiState.update { state ->
            state.copy(
                localAudioTracks = state.localAudioTracks.filterNot { it.id == track.id },
                localVideoTracks = state.localVideoTracks.filterNot { it.id == track.id }
            )
        }
        showSnackbar("Removed \"${track.title}\" from app list")
    }

    fun deleteLocalFileFromPhoneStorage(track: TrackEntity) {
        viewModelScope.launch {
            val deleted = repository.deleteDeviceLocalMediaFile(track)
            if (deleted) {
                _uiState.update { state ->
                    state.copy(
                        localAudioTracks = state.localAudioTracks.filterNot { it.id == track.id },
                        localVideoTracks = state.localVideoTracks.filterNot { it.id == track.id }
                    )
                }
                showSnackbar("Deleted \"${track.title}\" from phone storage")
            } else {
                showSnackbar("Permission or Android scoped lock prevented file deletion")
            }
        }
    }

    fun openReportTrackDialog(track: TrackEntity?) {
        _uiState.update { it.copy(reportDialogTrack = track, optionsMenuTrack = null) }
    }

    fun submitTrackReport(track: TrackEntity, reason: String, note: String) {
        val cleanVid = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        viewModelScope.launch {
            prefsRepo.addReportedVideoId(cleanVid.ifBlank { track.id })
            _uiState.update { state ->
                state.copy(
                    reportDialogTrack = null,
                    homeTracks = state.homeTracks.filterNot { it.id == track.id || it.youtubeVideoId == track.youtubeVideoId },
                    searchResults = state.searchResults.filterNot { it.id == track.id || it.youtubeVideoId == track.youtubeVideoId }
                )
            }
            playbackService?.removeTrackFromQueue(track.id)
            pushAppNotificationAlert(
                title = "Track Reported",
                message = "Hidden \"${track.title}\" ($reason)${if (note.isNotBlank()) ": $note" else ""}"
            )
            showSnackbar("Reported ($reason) • Hidden from feed")
        }
    }

    // --- Google Sign-In (CredentialManager + Firebase + Firestore) ---
    fun signInWithGoogle(activityContext: Context) {
        if (_uiState.value.isSigningIn) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSigningIn = true) }
            when (val outcome = GoogleCredentialAuthHelper.signInInteractiveWithGooglePicker(activityContext)) {
                is GoogleSignInOutcome.Success -> {
                    val profile = GmailAccountProfile(
                        uid = outcome.uid,
                        email = outcome.email,
                        displayName = outcome.displayName,
                        channelHandle = "@" + outcome.email.substringBefore("@"),
                        photoUrl = outcome.photoUrl,
                        isFirebaseVerified = true,
                        isSignedIn = true
                    )
                    _uiState.update { it.copy(accountProfile = profile, isSigningIn = false, isYouSyncing = true) }
                    prefsRepo.saveYouTubeAuthCookies(
                        cookieHeader = "",
                        verifiedEmail = outcome.email,
                        verifiedName = outcome.displayName,
                        verifiedHandle = profile.channelHandle,
                        verifiedAvatarUrl = outcome.photoUrl
                    )
                    cloudSyncRepo.syncSignedInUserProfile(
                        com.royalyt.music.data.local.UserAppPrefs(
                            biometricLockEnabled = _uiState.value.biometricLockEnabled,
                            subscribedChannels = _uiState.value.subscribedChannels
                        )
                    )
                    _uiState.update { it.copy(isYouSyncing = false) }
                    showSnackbar("Signed in as ${outcome.displayName}")
                }
                is GoogleSignInOutcome.Cancelled -> {
                    _uiState.update { it.copy(isSigningIn = false) }
                }
                is GoogleSignInOutcome.NoCredentials -> {
                    _uiState.update { it.copy(isSigningIn = false) }
                    showSnackbar(outcome.message)
                }
                is GoogleSignInOutcome.Error -> {
                    _uiState.update { it.copy(isSigningIn = false) }
                    showSnackbar(outcome.message)
                }
            }
        }
    }

    fun signOutGoogle() {
        viewModelScope.launch {
            GoogleCredentialAuthHelper.signOut(appContext)
            prefsRepo.clearYouTubeAuthCookies()
            _uiState.update { state ->
                state.copy(
                    accountProfile = GmailAccountProfile(),
                    appNotificationAlerts = state.appNotificationAlerts.filterNot {
                        it.requiresSignIn || it.kind == NotificationAlertKind.VIDEO
                    },
                    showNotificationsSheet = false
                )
            }
            showSnackbar("Signed out")
        }
    }

    // --- Settings Persistence ---
    fun setAppearanceMode(mode: AppearanceMode) = viewModelScope.launch { prefsRepo.saveAppearanceMode(mode) }
    fun setThemeAccentColor(accentColor: ThemeAccentColor) = viewModelScope.launch { prefsRepo.saveThemeAccentColor(accentColor) }
    fun setDefaultPlayerMode(mode: PlayerMediaMode) = viewModelScope.launch { prefsRepo.saveDefaultPlayerMode(mode) }
    fun setDownloadFormat(option: DownloadFormatOption) = viewModelScope.launch { prefsRepo.saveDownloadFormat(option) }
    fun setDownloadOverWifiOnly(enabled: Boolean) = viewModelScope.launch { prefsRepo.saveDownloadOverWifiOnly(enabled) }
    fun setAlsoSaveToMediaStore(enabled: Boolean) = viewModelScope.launch { prefsRepo.saveAlsoSaveToMediaStore(enabled) }
    fun dismissNoNetworkDialog() {
        _uiState.update { it.copy(showNoNetworkDialog = false) }
    }

    fun setStreamingAudioQuality(quality: AudioQuality) {
        val policy = when (quality) {
            AudioQuality.DATA_SAVER -> AdaptiveQualityPolicy.ALWAYS_DATA_SAVER
            AudioQuality.STANDARD_MP3 -> AdaptiveQualityPolicy.AUTO_ADAPTIVE
            AudioQuality.HIGH_QUALITY -> AdaptiveQualityPolicy.ALWAYS_HIGH_QUALITY
        }
        viewModelScope.launch {
            prefsRepo.saveAdaptiveQualityPolicy(policy)
        }
        _uiState.update { it.copy(activeStreamQuality = quality, adaptiveQualityPolicy = policy) }
        showSnackbar("Streaming quality set to ${quality.label}")
    }

    fun setAdaptiveQualityPolicy(policy: AdaptiveQualityPolicy) = viewModelScope.launch { prefsRepo.saveAdaptiveQualityPolicy(policy) }
    fun setAudioOnlyOnMobileData(enabled: Boolean) = viewModelScope.launch { prefsRepo.saveAudioOnlyOnMobileData(enabled) }
    fun setBackgroundPlaybackMode(mode: BackgroundPlaybackMode) {
        playbackService?.setBackgroundPlaybackMode(mode)
        viewModelScope.launch(Dispatchers.IO) { prefsRepo.saveBackgroundPlaybackMode(mode) }
        val s = _uiState.value
        if (mode != BackgroundPlaybackMode.OFF &&
            !s.hasPromptedBatteryOptimization &&
            !PermissionGateHelper.isIgnoringBatteryOptimizations(appContext)
        ) {
            _uiState.update { it.copy(showBatteryOptimizationPrompt = true) }
        }
    }

    fun dismissBatteryOptimizationPrompt() {
        _uiState.update {
            it.copy(
                showBatteryOptimizationPrompt = false,
                hasPromptedBatteryOptimization = true
            )
        }
        viewModelScope.launch(Dispatchers.IO) { prefsRepo.markBatteryOptimizationPrompted() }
    }

    fun setAutoResumeAfterCall(enabled: Boolean) {
        _uiState.update { it.copy(autoResumeAfterCall = enabled) }
        val s = _uiState.value
        playbackService?.updateAudioFocusPreferences(enabled, s.pauseOnOtherAppAudio, s.playMusicDuringCall, s.playDuringCallAutoStop5Min)
        viewModelScope.launch(Dispatchers.IO) { prefsRepo.saveAutoResumeAfterCall(enabled) }
    }

    fun setPauseOnOtherAppAudio(enabled: Boolean) {
        _uiState.update { it.copy(pauseOnOtherAppAudio = enabled) }
        val s = _uiState.value
        playbackService?.updateAudioFocusPreferences(s.autoResumeAfterCall, enabled, s.playMusicDuringCall, s.playDuringCallAutoStop5Min)
        viewModelScope.launch(Dispatchers.IO) { prefsRepo.savePauseOnOtherAppAudio(enabled) }
    }

    fun setPlayMusicDuringCall(enabled: Boolean) {
        _uiState.update { it.copy(playMusicDuringCall = enabled) }
        val s = _uiState.value
        playbackService?.updateAudioFocusPreferences(s.autoResumeAfterCall, s.pauseOnOtherAppAudio, enabled, s.playDuringCallAutoStop5Min)
        viewModelScope.launch(Dispatchers.IO) { prefsRepo.savePlayMusicDuringCall(enabled) }
    }

    fun setPlayDuringCallAutoStop5Min(enabled: Boolean) {
        _uiState.update { it.copy(playDuringCallAutoStop5Min = enabled) }
        val s = _uiState.value
        playbackService?.updateAudioFocusPreferences(s.autoResumeAfterCall, s.pauseOnOtherAppAudio, s.playMusicDuringCall, enabled)
        viewModelScope.launch(Dispatchers.IO) { prefsRepo.savePlayDuringCallAutoStop5Min(enabled) }
    }
    fun setDoubleTapSeekSeconds(seconds: Int) = viewModelScope.launch { prefsRepo.saveDoubleTapSeekSeconds(seconds) }
    fun setCrossfadeSeconds(seconds: Int) {
        playbackService?.setCrossfadeSeconds(seconds)
        viewModelScope.launch { prefsRepo.saveCrossfadeSeconds(seconds) }
    }
    fun setSponsorBlockEnabled(enabled: Boolean) {
        playbackService?.setSponsorBlockConfig(enabled, setOf("sponsor", "selfpromo", "intro", "outro", "music_offtopic"))
        viewModelScope.launch { prefsRepo.saveSponsorBlockEnabled(enabled) }
    }
    fun setRestrictedMode(enabled: Boolean) {
        ContentSafetyFilter.isRestrictedModeEnabled = enabled
        viewModelScope.launch { prefsRepo.saveRestrictedMode(enabled) }
        refreshHomeFeed()
    }
    fun setPauseWatchHistory(paused: Boolean) = viewModelScope.launch { prefsRepo.savePauseWatchHistory(paused) }
    fun setPauseSearchHistory(paused: Boolean) = viewModelScope.launch { prefsRepo.savePauseSearchHistory(paused) }
    fun setBiometricLockEnabled(enabled: Boolean) = viewModelScope.launch { prefsRepo.saveBiometricLockEnabled(enabled) }

    fun dismissDeveloperNotice() {
        _uiState.update { it.copy(showDeveloperNoticeDialog = false) }
    }

    fun setNotificationsSheetOpen(open: Boolean) {
        _uiState.update { it.copy(showNotificationsSheet = open) }
    }

    fun dismissNotificationAlert(alertId: String) {
        _uiState.update { state ->
            state.copy(appNotificationAlerts = state.appNotificationAlerts.filterNot { it.id == alertId })
        }
    }

    fun pushAppNotificationAlert(
        title: String,
        message: String,
        kind: NotificationAlertKind = NotificationAlertKind.GENERAL,
        trackId: String? = null,
        thumbnailUrl: String = "",
        requiresSignIn: Boolean = false
    ) {
        if (requiresSignIn && !_uiState.value.accountProfile.isSignedIn) return
        val alert = AppNotificationAlert(
            id = "alert_${System.currentTimeMillis()}_${title.hashCode()}",
            title = title,
            message = message,
            kind = kind,
            trackId = trackId,
            thumbnailUrl = thumbnailUrl,
            requiresSignIn = requiresSignIn
        )
        _uiState.update { state ->
            state.copy(appNotificationAlerts = (listOf(alert) + state.appNotificationAlerts).take(30))
        }
    }

    fun submitUserFeedbackReport(category: String, message: String) {
        val cleanMsg = message.trim()
        if (cleanMsg.isEmpty()) return
        pushAppNotificationAlert(
            title = "Feedback Sent ($category)",
            message = "Logged to diagnostics: $cleanMsg"
        )
        android.util.Log.i("UserFeedback", "[$category] $cleanMsg")
        showSnackbar("Thank you! Your $category report has been saved.")
    }

    fun cleanOrphanFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            val (count, freedStorage) = repository.cleanOrphanAndCorruptFiles()
            val cacheFreed = clearDirContentsBytes(appContext.cacheDir)
            refreshAppCacheSizeInternal()
            val totalFreed = freedStorage + cacheFreed
            showSnackbar("Cleaned $count files & cache (${HomeFeedCatalogs.formatBytes(totalFreed)} freed)")
        }
    }

    /**
     * SN6–SN7: Atomic full wipe of ALL offline downloads (physical files, active jobs,
     * MediaStore copies, and offline DB rows) so storage resets cleanly to 0 B / 10 GB.
     */
    fun clearAllOfflineDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            DownloadForegroundService.sendGlobalAction(appContext, DownloadForegroundService.ACTION_CANCEL_ALL)
            val (count, freedBytes) = repository.wipeAllOfflineDownloads()
            refreshAppCacheSizeInternal()
            val freedLabel = HomeFeedCatalogs.formatStorageBytesExact(freedBytes)
            showSnackbar("Cleared $count offline files ($freedLabel freed). Storage: 0 B / 10 GB")
        }
    }

    fun refreshAppCacheSize() {
        viewModelScope.launch(Dispatchers.IO) {
            refreshAppCacheSizeInternal()
        }
    }

    private fun refreshAppCacheSizeInternal() {
        val bytes = computeDirSizeBytes(appContext.cacheDir)
        _uiState.update { it.copy(appCacheSizeBytes = bytes) }
    }

    private fun computeDirSizeBytes(dir: java.io.File?): Long =
        MusicCacheAndBackupHelpers.computeDirSizeBytes(dir)

    private fun clearDirContentsBytes(dir: java.io.File?): Long =
        MusicCacheAndBackupHelpers.clearDirContentsBytes(dir)

    fun exportLibraryBackupToUri(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val prefs = MusicCacheAndBackupHelpers.buildUserAppPrefsSnapshot(_uiState.value)
                val json = LibraryBackupManager.exportBackupJson(musicDao, prefs)
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Unable to open backup destination")
            }.onSuccess {
                prefsRepo.markBackupExportedNow()
                showSnackbar("Library backup exported successfully")
            }.onFailure { err ->
                showSnackbar("Backup export failed: ${err.localizedMessage ?: "Unknown error"}")
            }
        }
    }

    fun importLibraryBackupFromUri(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.use { ins ->
                    ins.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Unable to read selected backup file")
                LibraryBackupManager.restoreBackupJson(raw, musicDao, prefsRepo).getOrThrow()
            }.onSuccess { summary ->
                showSnackbar("Restored ${summary.trackCount} tracks & ${summary.playlistCount} playlists")
            }.onFailure { err ->
                showSnackbar("Restore failed: ${err.localizedMessage ?: "Invalid backup"}")
            }
        }
    }

    fun startDynamicForwardSpeed(speed: Float, isLocalOrOffline: Boolean) {
        playbackService?.startDynamicForwardSpeed(speed, isLocalOrOffline)
    }

    fun startDynamicRewindLoop(speed: Float) {
        playbackService?.startDynamicRewindLoop(speed)
    }

    fun stopDynamicSpeedAndRestoreNormal() {
        playbackService?.stopDynamicSpeedAndRestoreNormal()
    }

    fun selectAudioTrackByLanguage(langCode: String?) {
        playbackService?.selectAudioTrackByLanguage(langCode)
    }

    fun setAudioDelayMs(delayMs: Long) {
        playbackService?.setAudioDelayMs(delayMs)
    }

    suspend fun getVideoPlaybackSettings(videoId: String): VideoPlaybackSettingsEntity? {
        if (videoId.isBlank()) return null
        return runCatching { musicDao.getVideoPlaybackSettings(videoId) }.getOrNull()
    }

    fun saveVideoPlaybackSettings(settings: VideoPlaybackSettingsEntity) {
        if (settings.videoId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                musicDao.upsertVideoPlaybackSettings(
                    settings.copy(updatedAtMs = System.currentTimeMillis())
                )
            }
        }
    }

    fun showSnackbar(message: String?, actionLabel: String? = null) {
        _uiState.update { it.copy(snackbarMessage = message, snackbarActionLabel = actionLabel) }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null, snackbarActionLabel = null) }
    }

    override fun onCleared() {
        super.onCleared()
        if (isServiceBound) {
            runCatching { appContext.unbindService(serviceConnection) }
            isServiceBound = false
        }
    }

    private data class LibraryGroupA(
        val all: List<TrackEntity>,
        val downloaded: List<TrackEntity>,
        val favorites: List<TrackEntity>,
        val watchLater: List<TrackEntity>,
        val folders: List<FolderEntity>
    )

    private data class LibraryGroupB(
        val crossRefs: List<com.royalyt.music.data.local.FolderTrackCrossRef>,
        val likes: List<com.royalyt.music.data.local.LikeHistoryEntity>,
        val shares: List<com.royalyt.music.data.local.ShareHistoryEntity>,
        val comments: List<com.royalyt.music.data.local.CommentHistoryEntity>,
        val downloads: List<com.royalyt.music.data.local.DownloadHistoryEntity>
    )
}
