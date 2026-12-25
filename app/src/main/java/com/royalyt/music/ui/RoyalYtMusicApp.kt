package com.royalyt.music.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.royalyt.music.data.local.AppearanceMode
import com.royalyt.music.data.local.PlayerMediaMode
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.ui.components.BiometricLockGateScreen
import com.royalyt.music.ui.components.DeveloperChangelogDialog
import com.royalyt.music.ui.components.DownloadFormatPickerDialog
import com.royalyt.music.ui.components.FolderPickerDialog
import com.royalyt.music.ui.components.FloatingMiniPlayerBox
import com.royalyt.music.ui.components.HomeTopBar
import com.royalyt.music.ui.components.LoginRequiredDiagnosticDialog
import com.royalyt.music.ui.components.NoNetworkConnectedDialog
import com.royalyt.music.ui.components.NotificationPermissionGateScreen
import com.royalyt.music.ui.components.NotificationsInboxSheet
import com.royalyt.music.ui.components.ReportTrackSheet
import com.royalyt.music.ui.components.RoyalBottomNavBar
import com.royalyt.music.ui.components.RoyalNavigationRail
import com.royalyt.music.ui.components.SectionTopBar
import com.royalyt.music.ui.components.StartIoBannerAd
import com.royalyt.music.ui.components.TrackOptionsSheet
import com.royalyt.music.ui.components.YouTubeStyleSplashOverlay
import com.royalyt.music.ui.home.HomeScreen
import com.royalyt.music.ui.home.QuickTrackActionSheet
import com.royalyt.music.ui.home.VerticalShortsPlayerModal
import java.io.File
import com.royalyt.music.ui.library.LibraryScreen
import com.royalyt.music.ui.library.LocalFilesSection
import com.royalyt.music.ui.player.AudioDspSheet
import com.royalyt.music.ui.player.CommentsBottomSheet
import com.royalyt.music.ui.player.DescriptionBottomSheet
import com.royalyt.music.ui.player.FullScreenPlayerSheet
import com.royalyt.music.ui.player.LyricsAndWatchDetailsSheet
import com.royalyt.music.ui.player.menu.SleepTimerSheet
import com.royalyt.music.ui.player.UpNextQueueSheet
import com.royalyt.music.ui.player.menu.VideoQualitySheet
import com.royalyt.music.ui.profile.ProfileScreen
import com.royalyt.music.ui.profile.StatsRecapScreen
import com.royalyt.music.ui.search.ChannelProfileScreen
import com.royalyt.music.ui.search.SearchScreen
import com.royalyt.music.ui.settings.SettingsScreen
import com.royalyt.music.ui.state.FullScreenRoute
import com.royalyt.music.ui.state.LibrarySectionTab
import com.royalyt.music.ui.state.MainTab
import com.royalyt.music.ui.state.MusicViewModel
import com.royalyt.music.ui.state.NotificationAlertKind
import com.royalyt.music.ui.state.PlayerSheetOverlay
import com.royalyt.music.ui.state.SettingsSubPage
import com.royalyt.music.util.ads.AdManager
import com.royalyt.music.util.permissions.PermissionGateHelper
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun RoyalYtMusicApp(
    viewModel: MusicViewModel,
    isInPipMode: Boolean,
    onEnterPipMode: () -> Unit,
    notificationResumeTick: Int = 0
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val tabPlaybackState by remember(viewModel) {
        viewModel.playbackState
            .map {
                com.royalyt.music.service.playback.PlaybackServiceState(
                    currentTrack = it.currentTrack,
                    isPlaying = it.isPlaying,
                    isBuffering = it.isBuffering,
                    queue = it.queue
                )
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = com.royalyt.music.service.playback.PlaybackServiceState())
    val snackbarHostState = remember { SnackbarHostState() }
    val systemDark = isSystemInDarkTheme()
    val isDarkTheme = when (uiState.appearanceMode) {
        AppearanceMode.DARK -> true
        AppearanceMode.LIGHT -> false
        AppearanceMode.SYSTEM -> systemDark
    }

    var hasNotifPermission by remember {
        mutableStateOf(PermissionGateHelper.isNotificationPermissionGranted(context))
    }
    LaunchedEffect(notificationResumeTick) {
        hasNotifPermission = PermissionGateHelper.isNotificationPermissionGranted(context)
    }
    var biometricUnlocked by rememberSaveable { mutableStateOf(false) }
    var showSplashOverlay by rememberSaveable { mutableStateOf(true) }
    var homeScrollToTopTrigger by remember { mutableStateOf(0) }
    var lastHomeTabTapMs by remember { mutableStateOf(0L) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val handleTabSelect: (MainTab) -> Unit = { tab ->
        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        if (tab == MainTab.HOME && uiState.selectedTab == MainTab.HOME) {
            val now = System.currentTimeMillis()
            if (now - lastHomeTabTapMs < 650L) {
                homeScrollToTopTrigger++
                viewModel.refreshHomeFeed()
                lastHomeTabTapMs = 0L
            } else {
                lastHomeTabTapMs = now
            }
        } else {
            lastHomeTabTapMs = 0L
            viewModel.selectTab(tab)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPermission = PermissionGateHelper.isNotificationPermissionGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.snackbarMessage, uiState.snackbarActionLabel) {
        val msg = uiState.snackbarMessage
        val actionLabel = uiState.snackbarActionLabel
        if (!msg.isNullOrBlank()) {
            val result = if (actionLabel != null) {
                withTimeoutOrNull(4000L) {
                    snackbarHostState.showSnackbar(
                        message = msg,
                        actionLabel = actionLabel,
                        duration = SnackbarDuration.Indefinite
                    )
                } ?: SnackbarResult.Dismissed
            } else {
                snackbarHostState.showSnackbar(
                    message = msg,
                    duration = SnackbarDuration.Short
                )
            }
            if (result == SnackbarResult.ActionPerformed && actionLabel == "Undo") {
                viewModel.undoLastDeletion()
            }
            viewModel.consumeSnackbar()
        }
    }

    // Gate 1 (SN27): Android 13+ Single Notification Permission Launch Gate
    if (!hasNotifPermission) {
        NotificationPermissionGateScreen(
            onPermissionGranted = { hasNotifPermission = true }
        )
        return
    }

    // Gate 2: Optional Biometric Lock Gate
    if (uiState.biometricLockEnabled && !biometricUnlocked) {
        BiometricLockGateScreen(
            onUnlocked = { biometricUnlocked = true }
        )
        return
    }

    fun shareTrack(track: TrackEntity) {
        val vid = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
        val url = if (vid.length == 11) "https://youtu.be/$vid" else track.remoteAudioUrl
        viewModel.recordTrackShare(track, url, "Share")
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, track.title)
            putExtra(Intent.EXTRA_TEXT, "${track.title} - ${track.artist}\n$url")
        }
        runCatching {
            context.startActivity(Intent.createChooser(sendIntent, "Share via"))
        }
    }

    fun shareOfflineFile(track: TrackEntity) {
        runCatching {
            val shareUri: Uri = when {
                !track.localFilePath.isNullOrBlank() && File(track.localFilePath).exists() -> {
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        File(track.localFilePath)
                    )
                }
                !track.mediaStoreUri.isNullOrBlank() -> Uri.parse(track.mediaStoreUri)
                track.remoteAudioUrl.startsWith("content://") -> Uri.parse(track.remoteAudioUrl)
                else -> error("Offline file not found on device")
            }
            val mime = track.downloadedMimeType.ifBlank {
                if (track.downloadedMediaType.contains("MP4", true) ||
                    track.localFilePath?.endsWith(".mp4", true) == true
                ) "video/mp4" else "audio/*"
            }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, shareUri)
                putExtra(Intent.EXTRA_SUBJECT, track.title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.recordTrackShare(track, shareUri.toString(), "Share Offline File")
            context.startActivity(Intent.createChooser(sendIntent, "Share offline file"))
        }.onFailure { err ->
            viewModel.showSnackbar("Could not share offline file: ${err.localizedMessage ?: "Unavailable"}")
        }
    }

    // SN27: Keep audio/floating video alive when user presses Back from root screen while playing
    BackHandler(
        enabled = uiState.fullScreenRoute == FullScreenRoute.NONE &&
            tabPlaybackState.currentTrack != null &&
            tabPlaybackState.isPlaying
    ) {
        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        if (uiState.activePlayerMediaMode == PlayerMediaMode.MP4 && PermissionGateHelper.canDrawOverlays(context)) {
            viewModel.launchFloatingPopup(context, onEnterPipMode)
        } else {
            PermissionGateHelper.findActivity(context)?.moveTaskToBack(true)
        }
    }

    val isWhatsNewPopupVisible = hasNotifPermission && uiState.showDeveloperNoticeDialog && !showSplashOverlay
    val adsSdkReady by AdManager.sdkReady.collectAsStateWithLifecycle()
    val isBannerVisible by AdManager.isBannerVisible.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isWhatsNewPopupVisible) {
                        Modifier.blur(16.dp)
                    } else {
                        Modifier
                    }
                )
        ) {
            val useNavRail = maxWidth >= 700.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    val isSignedIn = uiState.accountProfile.isSignedIn
                    val visibleAlerts = remember(uiState.appNotificationAlerts, isSignedIn) {
                        uiState.appNotificationAlerts.filter { !it.requiresSignIn || isSignedIn }
                    }
                    val badgeCount = if (isSignedIn) visibleAlerts.size else 0
                    val avatarUrl = if (isSignedIn) uiState.accountProfile.photoUrl else null
                    val avatarInitials = if (isSignedIn) {
                        uiState.accountProfile.displayName.ifBlank { uiState.accountProfile.email }
                    } else null
                    val onAvatarClick: (() -> Unit)? = if (isSignedIn) {
                        { viewModel.selectTab(MainTab.PROFILE) }
                    } else null

                    when (uiState.selectedTab) {
                        MainTab.HOME -> HomeTopBar(
                            isOnline = uiState.networkStatus.isOnline,
                            connectionLabel = uiState.networkStatus.label,
                            notificationCount = badgeCount,
                            onSearchClick = { viewModel.openSearchScreen() },
                            onNotificationsClick = { viewModel.setNotificationsSheetOpen(true) }
                        )
                        MainTab.LIBRARY -> SectionTopBar(
                            title = "Library",
                            profileInitials = avatarInitials,
                            profileAvatarUrl = avatarUrl,
                            onSearchClick = { viewModel.openSearchScreen() },
                            onSettingsClick = { viewModel.openSettingsScreen(SettingsSubPage.HUB) },
                            onProfileClick = onAvatarClick
                        )
                        MainTab.LOCAL -> SectionTopBar(
                            title = "Local",
                            profileInitials = avatarInitials,
                            profileAvatarUrl = avatarUrl,
                            onSearchClick = { viewModel.openSearchScreen() },
                            onSettingsClick = { viewModel.openSettingsScreen(SettingsSubPage.HUB) },
                            onProfileClick = onAvatarClick
                        )
                        MainTab.PROFILE -> SectionTopBar(
                            title = "You",
                            notificationCount = badgeCount,
                            profileInitials = avatarInitials,
                            profileAvatarUrl = avatarUrl,
                            onSearchClick = { viewModel.openSearchScreen() },
                            onNotificationsClick = { viewModel.setNotificationsSheetOpen(true) },
                            onSettingsClick = { viewModel.openSettingsScreen(SettingsSubPage.HUB) },
                            onProfileClick = onAvatarClick
                        )
                    }
                },
                bottomBar = {
                    if (!useNavRail) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (adsSdkReady &&
                                uiState.selectedTab == MainTab.HOME &&
                                uiState.networkStatus.isOnline &&
                                uiState.fullScreenRoute == FullScreenRoute.NONE &&
                                !isWhatsNewPopupVisible &&
                                !showSplashOverlay
                            ) {
                                StartIoBannerAd(placement = "home_bottom")
                            }
                            RoyalBottomNavBar(
                                selectedTab = uiState.selectedTab,
                                onSelectTab = handleTabSelect
                            )
                        }
                    }
                }
            ) { innerPadding ->
                val topInset = innerPadding.calculateTopPadding()
                val bottomInset = innerPadding.calculateBottomPadding()
                Row(
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (useNavRail) {
                        RoyalNavigationRail(
                            selectedTab = uiState.selectedTab,
                            onSelectTab = handleTabSelect,
                            modifier = Modifier.padding(top = topInset, bottom = bottomInset)
                        )
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        Crossfade(
                            targetState = uiState.selectedTab,
                            animationSpec = tween(durationMillis = 90),
                            label = "main_tab_crossfade"
                        ) { activeTab ->
                            when (activeTab) {
                                MainTab.HOME -> HomeScreen(
                                    uiState = uiState,
                                    playbackState = tabPlaybackState,
                                    onSelectCategory = { viewModel.selectHomeCategory(it) },
                                    onRefreshFeed = { viewModel.refreshHomeFeed() },
                                    onLoadMoreFeed = { viewModel.loadMoreHomeFeed() },
                                    onPlayTrack = { track -> viewModel.playTrack(track, openFullPlayer = true) },
                                    onResumeLastSession = { viewModel.resumeLastSavedSession() },
                                    onOpenDownloads = {
                                        viewModel.selectTab(MainTab.LIBRARY)
                                        viewModel.selectLibraryTab(LibrarySectionTab.DOWNLOADS)
                                    },
                                    onDownloadClick = { track -> viewModel.requestDownloadPicker(track) },
                                    onMoreClick = { track -> viewModel.openTrackOptions(track) },
                                    onQuickActionTrack = { track -> viewModel.openQuickActionSheet(track) },
                                    onOpenShorts = { tracks, idx -> viewModel.openShortsPlayer(tracks, idx) },
                                    onVoteCommunityPoll = { postId, idx -> viewModel.voteCommunityPoll(postId, idx) },
                                    onArtistClick = { track ->
                                        viewModel.openChannelProfile(
                                            name = track.artist,
                                            handle = "",
                                            avatarUrl = "",
                                            subs = "",
                                            videoIdHint = track.youtubeVideoId.ifBlank { track.id }
                                        )
                                    },
                                    onPlayMix = { mixTracks ->
                                        mixTracks.firstOrNull()?.let { first ->
                                            viewModel.playTrack(first, mixTracks, openFullPlayer = true)
                                        }
                                    },
                                    onShowMessage = { viewModel.showSnackbar(it) },
                                    scrollToTopTrigger = homeScrollToTopTrigger,
                                    isDarkTheme = isDarkTheme,
                                    contentTopPadding = topInset + 6.dp,
                                    contentBottomPadding = bottomInset + 88.dp
                                )

                                MainTab.LIBRARY -> LibraryScreen(
                                    modifier = Modifier.padding(top = topInset, bottom = bottomInset),
                                    uiState = uiState,
                                    playbackState = tabPlaybackState,
                                    onSelectLibraryTab = { viewModel.selectLibraryTab(it) },
                                    onSelectHistoryFilter = { viewModel.selectHistoryFilter(it) },
                                    onOpenFolderDetail = { viewModel.openFolderDetail(it) },
                                    onCreatePlaylist = { viewModel.createPlaylist(it) },
                                    onRenamePlaylist = { id, name -> viewModel.renamePlaylist(id, name) },
                                    onDeletePlaylist = { viewModel.deletePlaylist(it) },
                                    onImportYouTubePlaylist = { viewModel.importYouTubePlaylist(it) },
                                    onReorderFolderTracks = { folderId, ids -> viewModel.reorderFolderTracks(folderId, ids) },
                                    onRemoveTrackFromPlaylist = { folderId, track -> viewModel.removeTrackFromPlaylist(folderId, track) },
                                    onPlayTrack = { track, queue -> viewModel.playTrack(track, queue, openFullPlayer = false) },
                                    onDownloadMore = { track -> viewModel.openTrackOptions(track) },
                                    onPauseDownload = { viewModel.pauseDownload(it) },
                                    onResumeDownload = { viewModel.resumeDownload(it) },
                                    onCancelDownload = { viewModel.cancelDownload(it) },
                                    onRetryAllFailedDownloads = { viewModel.retryAllFailedDownloads() },
                                    onDismissFailedDownload = { viewModel.dismissFailedDownload(it) },
                                    onRemoveOfflineFile = { viewModel.removeOfflineDownload(it) },
                                    onConvertVideoToAudio = { viewModel.convertVideoToAudio(it) },
                                    onScanLocalMedia = { viewModel.scanDeviceLocalMedia() },
                                    onRemoveLocalFileFromList = { viewModel.removeLocalFileFromAppList(it) },
                                    onDeleteLocalFileFromStorage = { viewModel.deleteLocalFileFromPhoneStorage(it) },
                                    onDeleteWatchHistoryEntry = { viewModel.deleteWatchHistoryEntry(it) },
                                    onDeleteSearchHistoryEntry = { viewModel.deleteSearchHistoryEntry(it) },
                                    onDeleteLikeHistoryEntry = { viewModel.deleteLikeHistoryEntry(it) },
                                    onDeleteShareHistoryEntry = { viewModel.deleteShareHistoryEntry(it) },
                                    onDeleteCommentHistoryEntry = { viewModel.deleteCommentHistoryEntry(it) },
                                    onDeleteDownloadHistoryEntry = { viewModel.deleteDownloadHistoryEntry(it) }
                                )

                                MainTab.LOCAL -> Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(top = topInset, bottom = bottomInset)
                                ) {
                                    LocalFilesSection(
                                        uiState = uiState,
                                        playbackState = tabPlaybackState,
                                        onScanLocalMedia = { viewModel.scanDeviceLocalMedia() },
                                        onPlayTrack = { track, queue -> viewModel.playTrack(track, queue, openFullPlayer = true) },
                                        onConvertVideoToAudio = { viewModel.convertVideoToAudio(it) },
                                        onRemoveFromAppList = { viewModel.removeLocalFileFromAppList(it) },
                                        onDeleteFromPhoneStorage = { viewModel.deleteLocalFileFromPhoneStorage(it) }
                                    )
                                }

                                MainTab.PROFILE -> ProfileScreen(
                                    modifier = Modifier.padding(top = topInset, bottom = bottomInset),
                                    uiState = uiState,
                                    playbackState = tabPlaybackState,
                                    onSignInWithGoogle = { viewModel.signInWithGoogle(context) },
                                    onSignOut = { viewModel.signOutGoogle() },
                                    onOpenStatsRecap = { viewModel.openStatsRecapScreen() },
                                    onOpenLibraryTab = { libTab, histFilter ->
                                        viewModel.selectTab(MainTab.LIBRARY)
                                        viewModel.selectLibraryTab(libTab)
                                        if (histFilter != null) viewModel.selectHistoryFilter(histFilter)
                                    },
                                    onOpenSettingsPage = { page -> viewModel.openSettingsScreen(page) },
                                    onOpenFolderDetail = { viewModel.openFolderDetail(it) },
                                    onCreatePlaylist = { viewModel.createPlaylist(it) },
                                    onRenamePlaylist = { id, name -> viewModel.renamePlaylist(id, name) },
                                    onDeletePlaylist = { viewModel.deletePlaylist(it) },
                                    onImportYouTubePlaylist = { viewModel.importYouTubePlaylist(it) },
                                    onReorderFolderTracks = { folderId, ids -> viewModel.reorderFolderTracks(folderId, ids) },
                                    onRemoveTrackFromPlaylist = { folderId, track -> viewModel.removeTrackFromPlaylist(folderId, track) },
                                    onPlayTrack = { track, queue -> viewModel.playTrack(track, queue, openFullPlayer = true) },
                                    onMoreClick = { track -> viewModel.openTrackOptions(track) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Full-Screen Routes Overlay
        AnimatedVisibility(
            visible = uiState.fullScreenRoute == FullScreenRoute.SEARCH,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            SearchScreen(
                uiState = uiState,
                playbackState = tabPlaybackState,
                onBack = { viewModel.closeFullScreenRoute() },
                onQueryChange = { viewModel.updateSearchQuery(it) },
                onSearchSubmit = { viewModel.executeSearch(it) },
                onSelectFilter = { viewModel.setSearchFilter(it) },
                onSelectDurationFilter = { viewModel.setSearchDurationFilter(it) },
                onLoadMoreResults = { viewModel.loadMoreSearchResults() },
                onDeleteHistoryEntry = { viewModel.deleteSearchHistoryEntry(it) },
                onPlayTrack = { track -> viewModel.playTrack(track, openFullPlayer = true) },
                onDownloadTrack = { track -> viewModel.requestDownloadPicker(track) },
                onMoreClick = { track -> viewModel.openTrackOptions(track) },
                onOpenChannel = { ch ->
                    viewModel.openChannelProfile(
                        name = ch.channelName,
                        handle = ch.handle,
                        avatarUrl = ch.avatarUrl,
                        subs = ch.subscriberCountText,
                        channelId = ch.channelId
                    )
                },
                onArtistClick = { track ->
                    viewModel.openChannelProfile(
                        name = track.artist,
                        handle = "",
                        avatarUrl = "",
                        subs = "",
                        videoIdHint = track.youtubeVideoId.ifBlank { track.id }
                    )
                },
                onOpenDownloads = {
                    viewModel.closeFullScreenRoute()
                    viewModel.selectTab(MainTab.LIBRARY)
                    viewModel.selectLibraryTab(LibrarySectionTab.DOWNLOADS)
                },
                onShowHint = { viewModel.showSnackbar(it) }
            )
        }

        AnimatedVisibility(
            visible = uiState.fullScreenRoute == FullScreenRoute.CHANNEL_PROFILE,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            ChannelProfileScreen(
                uiState = uiState,
                channelState = uiState.channelProfile,
                playbackState = tabPlaybackState,
                onBack = { viewModel.closeFullScreenRoute() },
                onSelectTab = { viewModel.loadChannelTab(it) },
                onToggleSubscribe = { viewModel.toggleChannelSubscription(it) },
                onPlayTrack = { track -> viewModel.playTrack(track, uiState.channelProfile.tracks, openFullPlayer = true) },
                onDownloadTrack = { track -> viewModel.requestDownloadPicker(track) },
                onMoreClick = { track -> viewModel.openTrackOptions(track) },
                onOpenDownloads = {
                    viewModel.closeFullScreenRoute()
                    viewModel.selectTab(MainTab.LIBRARY)
                    viewModel.selectLibraryTab(LibrarySectionTab.DOWNLOADS)
                },
                onOpenShorts = { tracks, idx -> viewModel.openShortsPlayer(tracks, idx) },
                onVoteCommunityPoll = { postId, idx -> viewModel.voteCommunityPoll(postId, idx) },
                onSearchHashtag = { tag ->
                    viewModel.openSearchScreen()
                    viewModel.updateSearchQuery(tag)
                    viewModel.executeSearch(tag)
                },
                onShowMessage = { viewModel.showSnackbar(it) }
            )
        }

        AnimatedVisibility(
            visible = uiState.fullScreenRoute == FullScreenRoute.STATS_RECAP,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            StatsRecapScreen(
                stats = uiState.statsSummary,
                onBack = { viewModel.closeFullScreenRoute() }
            )
        }

        AnimatedVisibility(
            visible = uiState.fullScreenRoute == FullScreenRoute.SETTINGS,
            enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut()
        ) {
            SettingsScreen(
                uiState = uiState,
                onBack = { viewModel.closeFullScreenRoute() },
                onNavigatePage = { page -> viewModel.setSettingsSubPage(page) },
                onAppearanceChange = { viewModel.setAppearanceMode(it) },
                onAccentColorChange = { viewModel.setThemeAccentColor(it) },
                onDefaultModeChange = { viewModel.setDefaultPlayerMode(it) },
                onAdaptivePolicyChange = { viewModel.setAdaptiveQualityPolicy(it) },
                onStreamQualityChange = { viewModel.setStreamingAudioQuality(it) },
                onAudioOnlyMobileChange = { viewModel.setAudioOnlyOnMobileData(it) },
                onDownloadFormatChange = { viewModel.setDownloadFormat(it) },
                onDownloadWifiOnlyChange = { viewModel.setDownloadOverWifiOnly(it) },
                onSaveToMediaStoreChange = { viewModel.setAlsoSaveToMediaStore(it) },
                onBackgroundModeChange = { viewModel.setBackgroundPlaybackMode(it) },
                onCrossfadeChange = { viewModel.setCrossfadeSeconds(it) },
                onSkipSilenceChange = { viewModel.setSkipSilenceEnabled(it) },
                onSponsorBlockChange = { viewModel.setSponsorBlockEnabled(it) },
                onRestrictedModeChange = { viewModel.setRestrictedMode(it) },
                onPauseWatchHistoryChange = { viewModel.setPauseWatchHistory(it) },
                onPauseSearchHistoryChange = { viewModel.setPauseSearchHistory(it) },
                onBiometricLockChange = { viewModel.setBiometricLockEnabled(it) },
                onCleanOrphanFiles = { viewModel.cleanOrphanFiles() },
                onClearAllOfflineDownloads = { viewModel.clearAllOfflineDownloads() },
                onExportBackupUri = { uri -> viewModel.exportLibraryBackupToUri(context, uri) },
                onImportBackupUri = { uri -> viewModel.importLibraryBackupFromUri(context, uri) },
                onSubmitFeedback = { category, msg -> viewModel.submitUserFeedbackReport(category, msg) },
                onShowMessage = { viewModel.showSnackbar(it) },
                onAutoResumeAfterCallChange = { viewModel.setAutoResumeAfterCall(it) },
                onPauseOnOtherAppAudioChange = { viewModel.setPauseOnOtherAppAudio(it) },
                onPlayMusicDuringCallChange = { viewModel.setPlayMusicDuringCall(it) },
                onPlayDuringCallAutoStop5MinChange = { viewModel.setPlayDuringCallAutoStop5Min(it) }
            )
        }

        AnimatedVisibility(
            visible = uiState.fullScreenRoute == FullScreenRoute.NOW_PLAYING && tabPlaybackState.currentTrack != null,
            enter = slideInVertically(initialOffsetY = { it / 3 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 3 }) + fadeOut()
        ) {
            val fullPlaybackState by viewModel.playbackState.collectAsStateWithLifecycle()
            fullPlaybackState.currentTrack?.let { activeTrack ->
                FullScreenPlayerSheet(
                    track = activeTrack,
                    uiState = uiState,
                    playbackState = fullPlaybackState,
                    isInPipMode = isInPipMode,
                    onCollapse = { viewModel.setFullPlayerOpen(false) },
                    onToggleMediaMode = { viewModel.setActivePlayerMediaMode(it) },
                    onEnterPipMode = onEnterPipMode,
                    onLaunchFloatingPopup = { viewModel.launchFloatingPopup(context, onEnterPipMode) },
                    onBackgroundPlayZeroReload = { viewModel.switchToBackgroundAudioZeroReload() },
                    onAttachVideoSurface = { viewModel.attachVideoSurface(it) },
                    onDetachVideoSurface = { viewModel.detachVideoSurface(it) },
                    onTogglePlayPause = { viewModel.togglePlayPause() },
                    onSkipNext = { viewModel.skipNext() },
                    onSkipPrevious = { viewModel.skipPrevious() },
                    onRewind10s = { viewModel.rewind10s() },
                    onFastForward10s = { viewModel.fastForward10s() },
                    onSeekTo = { viewModel.seekTo(it) },
                    onScrubbingChanged = { viewModel.setUserScrubbing(it) },
                    onToggleShuffle = { viewModel.toggleShuffle() },
                    onCycleRepeat = { viewModel.cycleRepeatMode() },
                    onToggleFavorite = { viewModel.toggleFavorite(activeTrack) },
                    onToggleDislike = { viewModel.toggleDislike(activeTrack) },
                    onToggleWatchLater = { viewModel.toggleWatchLater(activeTrack) },
                    onToggleSubscribe = { chName -> viewModel.toggleChannelSubscription(chName) },
                    onToggleCaptions = { viewModel.toggleCaptions() },
                    onDownload = { viewModel.requestDownloadPicker(activeTrack) },
                    onSaveToPlaylist = { viewModel.requestFolderPicker(activeTrack) },
                    onShare = { shareTrack(activeTrack) },
                    onRetryStream = { viewModel.retryStream() },
                    onUndoSponsorSkip = { viewModel.undoSponsorSkip() },
                    onDismissSponsorBanner = { viewModel.dismissSponsorBanner() },
                    onOpenOverlay = { viewModel.setPlayerOverlay(it) },
                    onOpenDescriptionSheet = { viewModel.setDescriptionSheetOpen(true) },
                    onOpenChannel = { name, handleOrId, avatar, subs ->
                        val isCanonicalId = handleOrId.startsWith("UC") && handleOrId.length >= 20
                        viewModel.openChannelProfile(
                            name = name,
                            handle = if (isCanonicalId) "" else handleOrId,
                            avatarUrl = avatar,
                            subs = subs,
                            channelId = if (isCanonicalId) handleOrId else ""
                        )
                    },
                    onPlayRelatedTrack = { related -> viewModel.playTrack(related, openFullPlayer = true) },
                    onPlayNextRelated = { related -> viewModel.addTrackToQueueNext(related) },
                    onAddRelatedToQueue = { related -> viewModel.addTrackToQueueEnd(related) },
                    onLoadMoreRelated = { viewModel.loadMoreRelatedTracks() },
                    onStartDynamicForwardSpeed = { speed, isLocal -> viewModel.startDynamicForwardSpeed(speed, isLocal) },
                    onStartDynamicRewindLoop = { speed -> viewModel.startDynamicRewindLoop(speed) },
                    onStopDynamicSpeed = { viewModel.stopDynamicSpeedAndRestoreNormal() },
                    onSelectAudioTrack = { code -> viewModel.selectAudioTrackByLanguage(code) },
                    onAudioDelayChange = { ms -> viewModel.setAudioDelayMs(ms) },
                    onSetAbLoopA = { viewModel.setAbLoopA() },
                    onSetAbLoopB = { viewModel.setAbLoopB() },
                    onClearAbLoop = { viewModel.clearAbLoop() },
                    onLoadVideoSettings = { vid -> viewModel.getVideoPlaybackSettings(vid) },
                    onSaveVideoSettings = { settings -> viewModel.saveVideoPlaybackSettings(settings) },
                    onPlayMixQueue = { chosen, queue -> viewModel.playTrack(chosen, queue, openFullPlayer = true) },
                    onLoadMoreMix = { seed, existingIds -> viewModel.loadMoreMixTracks(seed, existingIds) },
                    onSelectVideoQuality = { quality -> viewModel.setVideoQualityLabel(quality) },
                    onSaveCaptionStyle = { pos, colorHex, fontSizeSp ->
                        viewModel.saveCaptionStyle(pos, colorHex, fontSizeSp)
                    }
                )
            }
        }

        // SN12: 120 FPS YouTube-style Floating Draggable Mini-Player Box with live video support
        val activeMiniTrack = tabPlaybackState.currentTrack
        if (activeMiniTrack != null &&
            uiState.fullScreenRoute != FullScreenRoute.NOW_PLAYING &&
            !isInPipMode
        ) {
            val miniPlaybackState by viewModel.playbackState.collectAsStateWithLifecycle()
            FloatingMiniPlayerBox(
                track = activeMiniTrack,
                playbackState = miniPlaybackState,
                isVideoMode = uiState.activePlayerMediaMode == PlayerMediaMode.MP4 && !activeMiniTrack.isLocal,
                onAttachVideoSurface = { viewModel.attachVideoSurface(it) },
                onDetachVideoSurface = { viewModel.detachVideoSurface(it) },
                onOpenFullPlayer = { viewModel.setFullPlayerOpen(true) },
                onTogglePlayPause = { viewModel.togglePlayPause() },
                onPausePlayback = { viewModel.pausePlayback() },
                onClose = { viewModel.closeMiniPlayer() },
                extraBottomMarginDp = if (isBannerVisible) 58.dp else 0.dp
            )
        }

        // Player Modals
        if (tabPlaybackState.currentTrack != null && uiState.activePlayerOverlay != PlayerSheetOverlay.NONE) {
            val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
            playbackState.currentTrack?.let { activeTrack ->
                when (uiState.activePlayerOverlay) {
                PlayerSheetOverlay.UP_NEXT_QUEUE -> UpNextQueueSheet(
                    playbackState = playbackState,
                    onDismiss = { viewModel.setPlayerOverlay(PlayerSheetOverlay.NONE) },
                    onPlayTrack = { viewModel.playTrack(it, playbackState.queue) },
                    onMoveItem = { from, to -> viewModel.moveTrackInQueue(from, to) },
                    onRemoveItem = { viewModel.removeTrackFromQueue(it) },
                    onToggleAutoplayRadio = { viewModel.toggleAutoplayRadio() }
                )
                PlayerSheetOverlay.AUDIO_DSP -> AudioDspSheet(
                    uiState = uiState,
                    playbackState = playbackState,
                    onDismiss = { viewModel.setPlayerOverlay(PlayerSheetOverlay.NONE) },
                    onApplyProfile = { boost, vocal, bass, style ->
                        viewModel.applyAudioDspProfile(boost, vocal, bass, style)
                    },
                    onSetEqualizerBand = { band, level -> viewModel.setEqualizerBand(band, level) },
                    onApplyEqPreset = { viewModel.applyEqualizerPreset(it) },
                    onSetSpeed = { viewModel.setPlaybackSpeed(it) },
                    onSetPitch = { viewModel.setPlaybackPitch(it) },
                    onSetSlowedReverbPreset = { viewModel.applySlowedReverbPreset() },
                    onToggleSkipSilence = { viewModel.setSkipSilenceEnabled(it) },
                    onSetCrossfadeSeconds = { viewModel.setCrossfadeSeconds(it) },
                    onSetAbLoopA = { viewModel.setAbLoopA() },
                    onSetAbLoopB = { viewModel.setAbLoopB() },
                    onClearAbLoop = { viewModel.clearAbLoop() }
                )
                PlayerSheetOverlay.SLEEP_TIMER -> SleepTimerSheet(
                    playbackState = playbackState,
                    onDismiss = { viewModel.setPlayerOverlay(PlayerSheetOverlay.NONE) },
                    onSelectOption = { viewModel.setSleepTimer(it) },
                    onSelectCustomMinutes = { viewModel.setCustomSleepTimerMinutes(it) }
                )
                PlayerSheetOverlay.LYRICS_AND_DETAILS -> LyricsAndWatchDetailsSheet(
                    track = activeTrack,
                    uiState = uiState,
                    playbackState = playbackState,
                    onDismiss = { viewModel.setPlayerOverlay(PlayerSheetOverlay.NONE) },
                    onSeekTo = { viewModel.seekTo(it) },
                    onPostComment = { text -> viewModel.postLocalComment(activeTrack, text) },
                    onPlayRelated = { related -> viewModel.playTrack(related, openFullPlayer = true) }
                )
                PlayerSheetOverlay.VIDEO_QUALITY -> VideoQualitySheet(
                    currentQuality = playbackState.videoQualityLabel,
                    isAudioOnlyActive = uiState.activePlayerMediaMode == PlayerMediaMode.MP3,
                    onDismiss = { viewModel.setPlayerOverlay(PlayerSheetOverlay.NONE) },
                    onSelectQuality = { quality ->
                        if (uiState.activePlayerMediaMode != PlayerMediaMode.MP4) {
                            viewModel.setActivePlayerMediaMode(PlayerMediaMode.MP4)
                        }
                        viewModel.setVideoQualityLabel(quality)
                    },
                    onSelectAudioOnly = {
                        viewModel.setActivePlayerMediaMode(PlayerMediaMode.MP3)
                    }
                )
                PlayerSheetOverlay.COMMENTS -> CommentsBottomSheet(
                    track = activeTrack,
                    liveComments = uiState.videoComments,
                    localComments = uiState.commentHistory.filter { it.targetId == activeTrack.id },
                    totalCountText = uiState.commentsTotalCountText,
                    hasMore = !uiState.commentsNextToken.isNullOrBlank(),
                    isLoading = uiState.isCommentsLoading,
                    onDismiss = { viewModel.setPlayerOverlay(PlayerSheetOverlay.NONE) },
                    onLoadMore = {
                        val vid = activeTrack.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
                        viewModel.loadCommentsForTrack(vid, loadMore = true)
                    },
                    onPostLocalComment = { text -> viewModel.postLocalComment(activeTrack, text) }
                )
                    PlayerSheetOverlay.NONE -> {}
                }
            }
        }

        // Global Dialogs & Track Options Sheet
        uiState.downloadPickerTrack?.let { target ->
            DownloadFormatPickerDialog(
                track = target,
                folders = uiState.folders,
                defaultFormat = uiState.downloadFormat,
                onDismiss = { viewModel.requestDownloadPicker(null) },
                onConfirm = { folderId, format ->
                    viewModel.enqueueTrackDownload(target, folderId, format)
                }
            )
        }

        uiState.duplicateDownloadPending?.let { (dupTrack, _, dupFormat) ->
            AlertDialog(
                onDismissRequest = { viewModel.dismissDuplicateDownload() },
                title = { Text("Already Downloaded") },
                text = {
                    Text("\"${dupTrack.title}\" is already saved or queued (${dupFormat.badge}). Do you want to download it again?")
                },
                confirmButton = {
                    Button(onClick = { viewModel.confirmDuplicateDownload() }) {
                        Text("Re-download")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.dismissDuplicateDownload() }) {
                        Text("Cancel")
                    }
                }
            )
        }

        uiState.folderPickerTrack?.let { target ->
            FolderPickerDialog(
                track = target,
                folders = uiState.folders,
                crossRefs = uiState.folderCrossRefs,
                onDismiss = { viewModel.requestFolderPicker(null) },
                onCreatePlaylist = { viewModel.createPlaylist(it) },
                onSave = { selectedIds, watchLater ->
                    viewModel.saveTrackPlaylistMemberships(target, selectedIds, watchLater)
                }
            )
        }

        uiState.optionsMenuTrack?.let { target ->
            TrackOptionsSheet(
                track = target,
                onDismiss = { viewModel.openTrackOptions(null) },
                onPlayNext = { viewModel.addTrackToQueueNext(target) },
                onAddToQueue = { viewModel.addTrackToQueueEnd(target) },
                onPlayInBackground = { viewModel.playInBackgroundAudio(target) },
                onToggleFavorite = { viewModel.toggleFavorite(target) },
                onToggleWatchLater = { viewModel.toggleWatchLater(target) },
                onSaveToPlaylist = { viewModel.requestFolderPicker(target) },
                onDownload = { viewModel.requestDownloadPicker(target) },
                onRemoveOffline = { viewModel.removeOfflineDownload(target) },
                onConvertMp4ToAudio = { viewModel.convertVideoToAudio(target) },
                onShare = { shareTrack(target) },
                onShareOfflineFile = { shareOfflineFile(target) },
                onOpenChannel = {
                    viewModel.openChannelProfile(
                        name = target.artist,
                        handle = "",
                        avatarUrl = "",
                        subs = "",
                        videoIdHint = target.youtubeVideoId.ifBlank { target.id }
                    )
                },
                onReportTrack = { viewModel.openReportTrackDialog(target) }
            )
        }

        uiState.reportDialogTrack?.let { target ->
            ReportTrackSheet(
                track = target,
                onDismiss = { viewModel.openReportTrackDialog(null) },
                onSubmitReport = { reportedTrack, reason, note ->
                    viewModel.submitTrackReport(reportedTrack, reason, note)
                }
            )
        }

        if (uiState.showNotificationsSheet) {
            val visibleAlerts = if (uiState.accountProfile.isSignedIn) {
                uiState.appNotificationAlerts
            } else {
                uiState.appNotificationAlerts.filterNot { it.requiresSignIn || it.kind == NotificationAlertKind.VIDEO }
            }
            NotificationsInboxSheet(
                alerts = visibleAlerts,
                onAlertClick = { alert ->
                    viewModel.setNotificationsSheetOpen(false)
                    when (alert.kind) {
                        NotificationAlertKind.VIDEO -> {
                            val track = alert.trackId?.let { id ->
                                uiState.homeTracks.firstOrNull { it.id == id }
                                    ?: uiState.allTracks.firstOrNull { it.id == id }
                            }
                            if (track != null) viewModel.playTrack(track, openFullPlayer = true)
                        }
                        NotificationAlertKind.DOWNLOAD -> {
                            viewModel.selectTab(MainTab.LIBRARY)
                            viewModel.selectLibraryTab(LibrarySectionTab.DOWNLOADS)
                        }
                        NotificationAlertKind.ERROR -> {
                            if (alert.trackId != null) {
                                viewModel.selectTab(MainTab.LIBRARY)
                                viewModel.selectLibraryTab(LibrarySectionTab.DOWNLOADS)
                            } else {
                                viewModel.retryStream()
                            }
                        }
                        NotificationAlertKind.GENERAL -> Unit
                    }
                },
                onDismissAlert = { id -> viewModel.dismissNotificationAlert(id) },
                isRefreshing = uiState.isNotificationsRefreshing,
                onRefresh = { viewModel.refreshNotificationsInbox() },
                onDismiss = { viewModel.setNotificationsSheetOpen(false) }
            )
        }

        // SN58: Long-press / Swipe Quick Playlist Action Sheet
        uiState.quickActionTrack?.let { target ->
            QuickTrackActionSheet(
                track = target,
                isSaved = uiState.watchLaterTracks.any { it.id == target.id },
                onDismiss = { viewModel.dismissQuickActionSheet() },
                onAddToPlaylist = { viewModel.requestFolderPicker(target) },
                onPlayNext = { viewModel.addTrackToQueueNext(target) },
                onToggleSave = { viewModel.toggleWatchLater(target) },
                onDownload = { viewModel.requestDownloadPicker(target) }
            )
        }

        // SN54: Smooth Vertical Shorts Player Modal
        AnimatedVisibility(
            visible = uiState.showShortsPlayer,
            enter = slideInVertically(initialOffsetY = { it / 4 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 4 }) + fadeOut()
        ) {
            VerticalShortsPlayerModal(
                shortsTracks = uiState.activeShortsTracks,
                startIndex = uiState.activeShortsStartIndex,
                onClose = { viewModel.closeShortsPlayer() },
                onOpenInFullPlayer = { track ->
                    viewModel.closeShortsPlayer()
                    viewModel.playTrack(track, uiState.activeShortsTracks, openFullPlayer = true)
                },
                onSaveToPlaylist = { track -> viewModel.requestFolderPicker(track) },
                onToggleLike = { track -> viewModel.toggleFavorite(track) },
                likedIds = uiState.favoriteTracks.map { it.id }.toSet()
            )
        }

        if (uiState.showDescriptionSheet) {
            tabPlaybackState.currentTrack?.let { activeTrack ->
                DescriptionBottomSheet(
                    track = activeTrack,
                    details = uiState.activeWatchDetails,
                    onDismiss = { viewModel.setDescriptionSheetOpen(false) },
                    onSeekTo = { viewModel.seekTo(it) },
                    onSearchHashtag = { tag -> viewModel.searchHashtag(tag) }
                )
            }
        }

        if (uiState.showLoginRequiredDialog) {
            LoginRequiredDiagnosticDialog(
                onDismiss = { viewModel.dismissLoginRequiredDialog() },
                onRetry = { viewModel.retryStream() },
                onSignIn = { viewModel.signInWithGoogle(context) }
            )
        }

        if (uiState.showNoNetworkDialog) {
            NoNetworkConnectedDialog(
                onDismiss = { viewModel.dismissNoNetworkDialog() },
                onRetry = { viewModel.refreshHomeFeed() },
                onOpenDownloads = {
                    viewModel.dismissNoNetworkDialog()
                    viewModel.selectTab(MainTab.LIBRARY)
                    viewModel.selectLibraryTab(LibrarySectionTab.DOWNLOADS)
                }
            )
        }

        if (isWhatsNewPopupVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.28f))
            )
            DeveloperChangelogDialog(
                onDismiss = { viewModel.dismissDeveloperNotice() },
                onShowMessage = { viewModel.showSnackbar(it) }
            )
        }

        // SN2.3: Polite one-time Unrestricted Battery prompt when enabling background playback
        if (uiState.showBatteryOptimizationPrompt && !showSplashOverlay) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { viewModel.dismissBatteryOptimizationPrompt() },
                title = { androidx.compose.material3.Text("Unrestricted Background Audio") },
                text = {
                    androidx.compose.material3.Text(
                        "To prevent Android from pausing or freezing Royal YT Music during lock-screen playback or incoming calls, you can allow Unrestricted battery usage."
                    )
                },
                confirmButton = {
                    androidx.compose.material3.Button(
                        onClick = {
                            viewModel.dismissBatteryOptimizationPrompt()
                            PermissionGateHelper.requestIgnoreBatteryOptimizations(context)
                        }
                    ) {
                        androidx.compose.material3.Text("Allow")
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(
                        onClick = { viewModel.dismissBatteryOptimizationPrompt() }
                    ) {
                        androidx.compose.material3.Text("Not Now")
                    }
                }
            )
        }

        // SN51: YouTube-Style AMOLED Black Splash Entry Overlay (logo scale-down + crimson sweep)
        if (showSplashOverlay) {
            YouTubeStyleSplashOverlay(
                onFinished = { showSplashOverlay = false }
            )
        }
    }
}
