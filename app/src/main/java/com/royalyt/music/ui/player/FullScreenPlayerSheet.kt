package com.royalyt.music.ui.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.speech.RecognizerIntent
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.royalyt.music.R
import com.royalyt.music.data.local.CaptionPositionOption
import com.royalyt.music.data.local.PlayerMediaMode
import com.royalyt.music.data.local.RepeatMode
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.local.VideoPlaybackSettingsEntity
import com.royalyt.music.service.playback.CaptionAndVoiceEngine
import com.royalyt.music.service.playback.CaptionTrackOption
import com.royalyt.music.service.playback.CaptionVoiceController
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.service.playback.SUPPORTED_TRANSLATION_LANGUAGES
import com.royalyt.music.service.playback.SubtitleCue
import com.royalyt.music.service.playback.SubtitleStyleSettings
import com.royalyt.music.ui.player.menu.AudioVoiceSheet
import com.royalyt.music.ui.player.menu.CaptionsSettingsSheet
import com.royalyt.music.ui.player.menu.DisplaySettingsSheet
import com.royalyt.music.ui.player.menu.PlayerMoreMenuSheet
import com.royalyt.music.ui.player.menu.VideoQualitySheet as MenuVideoQualitySheet
import com.royalyt.music.ui.state.DailyMixEngine
import com.royalyt.music.ui.components.WatchMetadataShimmer
import com.royalyt.music.ui.state.HomeFeedCatalogs
import com.royalyt.music.ui.state.MusicUiState
import com.royalyt.music.ui.state.PlayerSheetOverlay
import com.royalyt.music.util.permissions.PermissionGateHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class VideoAspectMode(val label: String, val scaleX: Float, val scaleY: Float) {
    FIT("Fit", 1.0f, 1.0f),
    FILL("Fill", 1.32f, 1.32f),
    ZOOM("Zoom", 1.65f, 1.65f),
    STRETCH("Stretch", 1.24f, 1.0f),
    RATIO_16_9("16:9", 1.05f, 1.05f)
}

/**
 * YouTube-Style Sticky Top 16:9 Watch Page (SN1–SN22, SN31–SN46, SN48–SN55, SN64, SN75):
 * - Single MP4 stream plays directly with zero-reload Background Play handoff
 * - Edge-to-edge pinned 16:9 player above a single LazyColumn watch feed
 * - Supports AMOLED True Black (#000000) & Crisp Light (#FFFFFF) themes
 * - Full gestures: drag-to-minimize, double-tap ±10s, brightness/volume drag, pinch zoom,
 *   CC captions toggle, landscape fullscreen toggle, seekbar preview thumbnail, Kids screen lock
 */
@Composable
fun FullScreenPlayerSheet(
    track: TrackEntity,
    uiState: MusicUiState,
    playbackState: PlaybackServiceState,
    isInPipMode: Boolean,
    onCollapse: () -> Unit,
    onToggleMediaMode: (PlayerMediaMode) -> Unit,
    onEnterPipMode: () -> Unit,
    onLaunchFloatingPopup: () -> Unit,
    onBackgroundPlayZeroReload: () -> Unit,
    onAttachVideoSurface: (SurfaceView?) -> Unit,
    onDetachVideoSurface: (SurfaceView?) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onRewind10s: () -> Unit,
    onFastForward10s: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onScrubbingChanged: (Boolean) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleDislike: () -> Unit,
    onToggleWatchLater: () -> Unit,
    onToggleSubscribe: (String) -> Unit,
    onToggleCaptions: () -> Unit,
    onDownload: () -> Unit,
    onSaveToPlaylist: () -> Unit,
    onShare: () -> Unit,
    onRetryStream: () -> Unit,
    onUndoSponsorSkip: () -> Unit,
    onDismissSponsorBanner: () -> Unit,
    onOpenOverlay: (PlayerSheetOverlay) -> Unit,
    onOpenDescriptionSheet: () -> Unit,
    onOpenChannel: (String, String, String, String) -> Unit,
    onPlayRelatedTrack: (TrackEntity) -> Unit,
    onPlayNextRelated: (TrackEntity) -> Unit,
    onAddRelatedToQueue: (TrackEntity) -> Unit,
    onLoadMoreRelated: () -> Unit,
    onStartDynamicForwardSpeed: (Float, Boolean) -> Unit = { _, _ -> },
    onStartDynamicRewindLoop: (Float) -> Unit = {},
    onStopDynamicSpeed: () -> Unit = {},
    onSelectAudioTrack: (String?) -> Unit = {},
    onAudioDelayChange: (Long) -> Unit = {},
    onSetAbLoopA: () -> Unit = {},
    onSetAbLoopB: () -> Unit = {},
    onClearAbLoop: () -> Unit = {},
    onLoadVideoSettings: suspend (String) -> VideoPlaybackSettingsEntity? = { null },
    onSaveVideoSettings: (VideoPlaybackSettingsEntity) -> Unit = {},
    onPlayMixQueue: (TrackEntity, List<TrackEntity>) -> Unit = { first, _ -> onPlayRelatedTrack(first) },
    onLoadMoreMix: (TrackEntity, Set<String>) -> Unit = { _, _ -> },
    onSelectVideoQuality: (String) -> Unit = {},
    onSaveCaptionStyle: (CaptionPositionOption, Long, Float) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val activity = remember(context) { PermissionGateHelper.findActivity(context) }
    val scope = rememberCoroutineScope()
    val dragOffsetY = remember { Animatable(0f) }
    val listState = rememberLazyListState()

    val videoSettingsKey = remember(track.id, track.youtubeVideoId) {
        track.youtubeVideoId.ifBlank { track.id }
    }
    val isLocalOrOfflineVideo = remember(track.isDownloaded, track.localFilePath, track.youtubeVideoId) {
        track.isDownloaded ||
            !track.localFilePath.isNullOrBlank() ||
            track.id.startsWith("local_")
    }

    var isScreenLocked by remember { mutableStateOf(false) }
    var isLandscapeFullscreen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var showProControlsSheet by remember { mutableStateOf(false) }
    var showMenuQualitySheet by remember { mutableStateOf(false) }
    var showMenuCaptionsSheet by remember { mutableStateOf(false) }
    var showMenuAudioVoiceSheet by remember { mutableStateOf(false) }
    var showMenuDisplaySheet by remember { mutableStateOf(false) }
    var showMixSheet by remember { mutableStateOf(false) }
    var doubleTapForwardSec by remember { mutableIntStateOf(0) }
    var doubleTapRewindSec by remember { mutableIntStateOf(0) }
    var doubleTapForwardTrigger by remember { mutableIntStateOf(0) }
    var doubleTapRewindTrigger by remember { mutableIntStateOf(0) }
    var isScrubbing by remember(track.id) { mutableStateOf(false) }
    var scrubPositionMs by remember(track.id) { mutableFloatStateOf(playbackState.currentPositionMs.toFloat()) }
    var seekFeedbackText by remember { mutableStateOf<String?>(null) }
    var hudKind by remember { mutableStateOf<String?>(null) }
    var hudPercent by remember { mutableIntStateOf(50) }
    var aspectMode by remember(videoSettingsKey) { mutableStateOf(VideoAspectMode.FIT) }
    var pinchScale by remember(track.id) { mutableFloatStateOf(1f) }
    var colorGrading by remember { mutableStateOf(VideoColorGrading()) }
    var nightFilterEnabled by remember { mutableStateOf(false) }
    var nightFilterWarmth by remember { mutableFloatStateOf(0.22f) }

    // SN1 & SN2: Captions, Multi-Language Translation, Sync Delay, Styling & TTS Voice Controller
    var availableCaptionTracks by remember(track.id) { mutableStateOf<List<CaptionTrackOption>>(emptyList()) }
    var selectedCaptionTrackId by remember(track.id) { mutableStateOf<String?>(null) }
    var selectedTranslationLang by remember(videoSettingsKey) { mutableStateOf("orig") }
    var subtitleCues by remember(track.id) { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var subtitleDelayMs by remember(videoSettingsKey) { mutableLongStateOf(0L) }
    var subtitleStyle by remember {
        mutableStateOf(
            SubtitleStyleSettings(
                fontSizeSp = uiState.captionFontSizeSp,
                position = uiState.captionPosition,
                textColorHex = uiState.captionColorHex
            )
        )
    }
    LaunchedEffect(uiState.captionPosition, uiState.captionColorHex, uiState.captionFontSizeSp) {
        subtitleStyle = subtitleStyle.copy(
            fontSizeSp = uiState.captionFontSizeSp,
            position = uiState.captionPosition,
            textColorHex = uiState.captionColorHex
        )
    }
    var captionNotice by remember(track.id) { mutableStateOf<String?>(null) }
    var voiceTranslateTtsEnabled by remember { mutableStateOf(false) }
    var voiceController by remember { mutableStateOf<CaptionVoiceController?>(null) }

    // SN3 & SN4: Dynamic Speed gesture state
    var lastHapticSpeedStep by remember { mutableFloatStateOf(1.0f) }

    var didChangeOrientation by remember { mutableStateOf(false) }

    val persistCurrentVideoSettings: () -> Unit = {
        onSaveVideoSettings(
            VideoPlaybackSettingsEntity(
                videoId = videoSettingsKey,
                aspectMode = aspectMode.name,
                subtitleLang = selectedTranslationLang,
                audioLang = playbackState.selectedAudioLanguage.orEmpty(),
                subtitleDelayMs = subtitleDelayMs,
                audioDelayMs = playbackState.audioDelayMs,
                lastPositionMs = playbackState.currentPositionMs.coerceAtLeast(0L),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    // SAF zero-permission external .srt/.vtt/.ttml file picker (SN2)
    val externalSubtitleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val cues = CaptionAndVoiceEngine.loadExternalSubtitleUri(context, uri)
                if (cues.isNotEmpty()) {
                    subtitleCues = cues
                    val localOpt = CaptionTrackOption(
                        id = "ext_local_${uri.hashCode()}",
                        label = "External Subtitle",
                        languageCode = "orig",
                        baseUrl = "",
                        isLocalFile = true
                    )
                    availableCaptionTracks = listOf(localOpt) + availableCaptionTracks.filterNot { it.isLocalFile }
                    selectedCaptionTrackId = localOpt.id
                    if (!playbackState.captionsEnabled) onToggleCaptions()
                    captionNotice = "Loaded ${cues.size} subtitle lines"
                } else {
                    captionNotice = "Could not parse selected subtitle file (.srt/.vtt/.ttml)"
                }
            }
        }
    }

    // Optional Speech-to-Text helper for short local clips (SN2)
    val speechCaptionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (!spoken.isNullOrBlank()) {
                val startMs = playbackState.currentPositionMs.coerceAtLeast(0L)
                subtitleCues = subtitleCues + SubtitleCue(startMs, startMs + 4_500L, spoken)
                if (!playbackState.captionsEnabled) onToggleCaptions()
                captionNotice = "Added voice caption at ${HomeFeedCatalogs.formatMillis(startMs)}"
            }
        }
    }

    val setFullscreenOrientation: (Boolean) -> Unit = { landscape ->
        isLandscapeFullscreen = landscape
        didChangeOrientation = true
        activity?.requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    // SN5 (5): Release TTS, orientation lock, and any active rewind loop on exit or audio-only switch
    DisposableEffect(Unit) {
        onDispose {
            onStopDynamicSpeed()
            voiceController?.release()
            voiceController = null
            if (isLandscapeFullscreen || didChangeOrientation) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    LaunchedEffect(uiState.activePlayerMediaMode, voiceTranslateTtsEnabled) {
        if (!voiceTranslateTtsEnabled || uiState.activePlayerMediaMode != PlayerMediaMode.MP4) {
            voiceController?.release()
            voiceController = null
        } else if (voiceController == null) {
            voiceController = CaptionVoiceController(context).also {
                it.applyLanguage(selectedTranslationLang)
            }
        }
    }

    // SN5 (4): Restore per-video Room settings & load online/local captions
    LaunchedEffect(track.id, videoSettingsKey) {
        val saved = onLoadVideoSettings(videoSettingsKey)
        if (saved != null) {
            runCatching { aspectMode = VideoAspectMode.valueOf(saved.aspectMode) }
            selectedTranslationLang = saved.subtitleLang.ifBlank { "orig" }
            subtitleDelayMs = saved.subtitleDelayMs
            if (saved.audioLang.isNotBlank()) onSelectAudioTrack(saved.audioLang)
            if (saved.audioDelayMs != 0L) onAudioDelayChange(saved.audioDelayMs)
            // Restore exact resume timestamp if video is near start and has meaningful progress
            if (saved.lastPositionMs > 4_000L && playbackState.currentPositionMs < 2_500L) {
                onSeekTo(saved.lastPositionMs)
            }
        }
        // Auto-detect adjacent local .srt/.vtt file or fetch YouTube online captionTracks
        if (isLocalOrOfflineVideo) {
            val (fileName, localCues) = CaptionAndVoiceEngine.loadAdjacentLocalSubtitle(track.localFilePath)
            if (localCues.isNotEmpty()) {
                subtitleCues = localCues
                val opt = CaptionTrackOption("local_auto", fileName ?: "Local Subtitle", "orig", "", isLocalFile = true)
                availableCaptionTracks = listOf(opt)
                selectedCaptionTrackId = opt.id
                captionNotice = "Auto-loaded $fileName"
            }
        } else if (uiState.networkStatus.isOnline) {
            val remoteTracks = CaptionAndVoiceEngine.fetchYouTubeCaptionTracks(videoSettingsKey)
            availableCaptionTracks = remoteTracks
            val preferred = remoteTracks.firstOrNull { it.languageCode.startsWith("en") } ?: remoteTracks.firstOrNull()
            if (preferred != null) {
                selectedCaptionTrackId = preferred.id
                val (cues, notice) = CaptionAndVoiceEngine.fetchAndParseCaptionCues(preferred.baseUrl, selectedTranslationLang)
                subtitleCues = cues
                captionNotice = notice
            } else {
                subtitleCues = emptyList()
                captionNotice = "No captions available for this video"
            }
        }
    }

    // BackHandler stays right after effects
    BackHandler(enabled = !isInPipMode && isScreenLocked) {
        // Consume back while Kids Mode Screen Lock is active
    }
    BackHandler(enabled = !isInPipMode && !isScreenLocked) {
        when {
            isLandscapeFullscreen -> setFullscreenOrientation(false)
            uiState.activePlayerOverlay != PlayerSheetOverlay.NONE -> onOpenOverlay(PlayerSheetOverlay.NONE)
            else -> onCollapse()
        }
    }

    // SN22: Instantly reset scroll to top when switching to a related video
    LaunchedEffect(track.id) {
        listState.scrollToItem(0)
        controlsVisible = true
    }

    // Auto-hide video overlay controls after 3.5s while playing
    LaunchedEffect(controlsVisible, playbackState.isPlaying, isScrubbing) {
        if (controlsVisible && playbackState.isPlaying && !isScrubbing && uiState.activePlayerMediaMode == PlayerMediaMode.MP4) {
            delay(3_500L)
            controlsVisible = false
        }
    }

    LaunchedEffect(seekFeedbackText) {
        if (seekFeedbackText != null) {
            delay(900)
            seekFeedbackText = null
        }
    }

    LaunchedEffect(hudKind, hudPercent) {
        if (hudKind != null) {
            delay(1_100)
            hudKind = null
        }
    }

    // SN1: Auto-fade circular ±15s double-tap ripple overlays (~0.8s)
    LaunchedEffect(doubleTapForwardTrigger) {
        if (doubleTapForwardTrigger > 0) {
            delay(800L)
            doubleTapForwardSec = 0
        }
    }
    LaunchedEffect(doubleTapRewindTrigger) {
        if (doubleTapRewindTrigger > 0) {
            delay(800L)
            doubleTapRewindSec = 0
        }
    }

    // SN13: Keep screen awake ONLY while video is actively playing; clear when paused/backgrounded
    val keepVideoScreenOn = playbackState.isPlaying && uiState.activePlayerMediaMode == PlayerMediaMode.MP4
    DisposableEffect(activity, keepVideoScreenOn) {
        val window = activity?.window
        if (keepVideoScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // PiP Minimal Video Surface Mode
    if (isInPipMode) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            PlayerVideoSurfaceBox(
                onAttachVideoSurface = onAttachVideoSurface,
                onDetachVideoSurface = onDetachVideoSurface,
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    val durationMs = playbackState.durationMs.coerceAtLeast(1000L)
    val displayedPositionMs = if (isScrubbing) {
        scrubPositionMs.toLong()
    } else {
        playbackState.currentPositionMs.coerceIn(0L, durationMs)
    }

    val details = uiState.activeWatchDetails
    val chapters = details?.chapters.orEmpty()
    val channelName = details?.channelName?.ifBlank { track.artist } ?: track.artist
    val channelId = details?.channelId.orEmpty()
    val channelAvatarUrl = details?.channelAvatarUrl.orEmpty()
    val subscriberCountText = details?.subscriberCountText.orEmpty()
    val isSubscribed = uiState.subscribedChannels.any {
        it.equals(channelName, ignoreCase = true) || (channelId.isNotBlank() && it == channelId)
    }
    val isDisliked = uiState.dislikedVideoIds.contains(track.youtubeVideoId) ||
        uiState.dislikedVideoIds.contains(track.id)
    val isSavedToLibrary = uiState.watchLaterTracks.any { it.id == track.id }
    val localComments = remember(uiState.commentHistory, track.id) {
        uiState.commentHistory.filter { it.targetId == track.id }
    }
    val activeCleanVid = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
    val relatedVideos = remember(uiState.relatedInfiniteTracks, activeCleanVid) {
        uiState.relatedInfiniteTracks.filterNot {
            val vid = it.track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
            vid == activeCleanVid || it.track.id == track.id
        }
    }

    // SN17: Infinite scroll trigger near bottom of related feed
    val shouldLoadMoreRelated by remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = listState.layoutInfo.totalItemsCount
            total > 4 && lastVisible >= total - 3
        }
    }
    LaunchedEffect(shouldLoadMoreRelated) {
        if (shouldLoadMoreRelated && !uiState.isLoadingMoreRelated && uiState.networkStatus.isOnline) {
            onLoadMoreRelated()
        }
    }

    val topPlayerModifier = if (isLandscapeFullscreen) {
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    } else {
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color.Black)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = dragOffsetY.value.coerceAtLeast(0f)
                alpha = (1f - (dragOffsetY.value / 1400f)).coerceIn(0.68f, 1f)
            }
            .background(if (isLandscapeFullscreen) Color.Black else MaterialTheme.colorScheme.background)
            .then(if (isLandscapeFullscreen) Modifier else Modifier.systemBarsPadding())
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isLandscapeFullscreen) Modifier else Modifier.widthIn(max = 760.dp))
                .align(Alignment.TopCenter)
        ) {
            // SN4: Sticky Edge-to-Edge 16:9 Top Video Player Stage
            Box(
                modifier = topPlayerModifier
                    .clipToBounds()
                    .then(
                        if (isScreenLocked || isLandscapeFullscreen) {
                            Modifier
                        } else {
                            Modifier.pointerInput(track.id) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        scope.launch {
                                            if (dragOffsetY.value > 200f) {
                                                onCollapse()
                                                dragOffsetY.snapTo(0f)
                                            } else {
                                                dragOffsetY.animateTo(
                                                    0f,
                                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                                )
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch { dragOffsetY.animateTo(0f) }
                                    },
                                    onVerticalDrag = { _, dragAmount ->
                                        if (dragAmount > 0f || dragOffsetY.value > 0f) {
                                            val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                            scope.launch { dragOffsetY.snapTo(next) }
                                        }
                                    }
                                )
                            }
                        }
                    )
                    .pointerInput(track.id, isScreenLocked) {
                        if (!isScreenLocked) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.size >= 2) {
                                        val zoomChange = event.calculateZoom()
                                        if (zoomChange != 1f) {
                                            pinchScale = (pinchScale * zoomChange).coerceIn(1f, 2.5f)
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                    }
            ) {
                val effectiveScaleX = (aspectMode.scaleX * pinchScale).coerceIn(1f, 3.0f)
                val effectiveScaleY = (aspectMode.scaleY * pinchScale).coerceIn(1f, 3.0f)

                if (uiState.activePlayerMediaMode == PlayerMediaMode.MP4) {
                    PlayerVideoSurfaceBox(
                        onAttachVideoSurface = onAttachVideoSurface,
                        onDetachVideoSurface = onDetachVideoSurface,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = effectiveScaleX
                                scaleY = effectiveScaleY
                                alpha = (1f + colorGrading.brightness * 0.4f).coerceIn(0.62f, 1.0f)
                            }
                    )
                    // SN10 & SN18: Hold crisp thumbnail until first frame renders, then smooth 150ms crossfade
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !playbackState.hasRenderedFirstFrame,
                        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(0)),
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150))
                    ) {
                        AsyncImage(
                            model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                            contentDescription = track.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    // SN1 & SN2: Color Grading / Contrast / Saturation Tint & Night Eye-Comfort Filter
                    if (colorGrading.brightness != 0f || colorGrading.contrast != 1f || colorGrading.movieMode) {
                        val tintColor = when {
                            colorGrading.brightness < -0.02f -> Color.Black.copy(alpha = (-colorGrading.brightness).coerceIn(0f, 0.45f))
                            colorGrading.brightness > 0.02f -> Color.White.copy(alpha = (colorGrading.brightness * 0.45f).coerceIn(0f, 0.2f))
                            else -> Color.Transparent
                        }
                        if (tintColor != Color.Transparent) {
                            Box(modifier = Modifier.fillMaxSize().background(tintColor))
                        }
                        if (colorGrading.movieMode) {
                            Box(modifier = Modifier.fillMaxSize().background(Color(0xFF1A0E0A).copy(alpha = 0.08f)))
                        }
                    }
                    if (nightFilterEnabled) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFFFF8F00).copy(alpha = nightFilterWarmth.coerceIn(0.05f, 0.45f)))
                        )
                    }
                } else {
                    // Background Audio-Only Mode Preview Card inside the 16:9 stage
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                            contentDescription = track.title,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = 0.42f },
                            contentScale = ContentScale.Crop
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.72f),
                            modifier = Modifier
                                .clickable { onToggleMediaMode(PlayerMediaMode.MP4) }
                                .testTag("switch_back_to_video_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Headphones,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Audio Mode • Tap for Video",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                // SN3, SN4 & SN5 (1): Strictly 50% / 50% Split-Screen Gesture Layer (Disabled completely when Screen Locked)
                if (!isScreenLocked) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        // LEFT 50% (Camera side): Double-tap -15s | Vertical drag Brightness | Long-press+drag Left Dynamic Rewind (2x–5x)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .pointerInput(track.id) {
                                    detectTapGestures(
                                        onTap = { controlsVisible = !controlsVisible },
                                        onDoubleTap = {
                                            doubleTapForwardSec = 0
                                            doubleTapRewindSec += 15
                                            doubleTapRewindTrigger += 1
                                            onSeekTo((playbackState.currentPositionMs - 15_000L).coerceAtLeast(0L))
                                        }
                                    )
                                }
                                .pointerInput(track.id) {
                                    detectVerticalDragGestures { _, dragAmount ->
                                        adjustWindowBrightness(context, -dragAmount / 650f)?.let { pct ->
                                            hudKind = "brightness"
                                            hudPercent = pct
                                        }
                                    }
                                }
                                .pointerInput(track.id) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        var longPressActive = false
                                        var totalDragLeft = 0f
                                        val holdJob = scope.launch {
                                            delay(300L)
                                            longPressActive = true
                                            lastHapticSpeedStep = 2.0f
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onStartDynamicRewindLoop(2.0f)
                                        }
                                        try {
                                            do {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                if (change.pressed) {
                                                    val dx = change.positionChange().x
                                                    val dy = change.positionChange().y
                                                    if (!longPressActive && kotlin.math.abs(dy) > 14f) {
                                                        // User started immediate vertical brightness swipe -> cancel long-press
                                                        holdJob.cancel()
                                                    } else if (longPressActive) {
                                                        totalDragLeft = (totalDragLeft - dx).coerceAtLeast(0f)
                                                        val stepped = computeTelegramRewindSpeed(totalDragLeft)
                                                        if (stepped != lastHapticSpeedStep) {
                                                            lastHapticSpeedStep = stepped
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                        onStartDynamicRewindLoop(stepped)
                                                        change.consume()
                                                    }
                                                }
                                            } while (event.changes.any { it.id == down.id && it.pressed })
                                        } finally {
                                            holdJob.cancel()
                                            if (longPressActive) {
                                                onStopDynamicSpeed()
                                            }
                                        }
                                    }
                                }
                        )
                        // RIGHT 50% (Button side): Double-tap +15s | Vertical drag Volume | Long-press+drag Right Dynamic Forward (2x–5.5x)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .pointerInput(track.id) {
                                    detectTapGestures(
                                        onTap = { controlsVisible = !controlsVisible },
                                        onDoubleTap = {
                                            doubleTapRewindSec = 0
                                            doubleTapForwardSec += 15
                                            doubleTapForwardTrigger += 1
                                            onSeekTo((playbackState.currentPositionMs + 15_000L).coerceAtMost(durationMs))
                                        }
                                    )
                                }
                                .pointerInput(track.id) {
                                    detectVerticalDragGestures { _, dragAmount ->
                                        if (kotlin.math.abs(dragAmount) > 5f) {
                                            adjustMediaVolume(context, dragAmount < 0f)?.let { pct ->
                                                hudKind = "volume"
                                                hudPercent = pct
                                            }
                                        }
                                    }
                                }
                                .pointerInput(track.id, isLocalOrOfflineVideo) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        var longPressActive = false
                                        var totalDragRight = 0f
                                        val holdJob = scope.launch {
                                            delay(300L)
                                            longPressActive = true
                                            lastHapticSpeedStep = 2.0f
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onStartDynamicForwardSpeed(2.0f, isLocalOrOfflineVideo)
                                        }
                                        try {
                                            do {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                if (change.pressed) {
                                                    val dx = change.positionChange().x
                                                    val dy = change.positionChange().y
                                                    if (!longPressActive && kotlin.math.abs(dy) > 14f) {
                                                        // User started immediate vertical volume swipe -> cancel long-press
                                                        holdJob.cancel()
                                                    } else if (longPressActive) {
                                                        totalDragRight = (totalDragRight + dx).coerceAtLeast(0f)
                                                        val stepped = computeTelegramForwardSpeed(totalDragRight, isLocalOrOfflineVideo)
                                                        if (stepped != lastHapticSpeedStep) {
                                                            lastHapticSpeedStep = stepped
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                        onStartDynamicForwardSpeed(stepped, isLocalOrOfflineVideo)
                                                        change.consume()
                                                    }
                                                }
                                            } while (event.changes.any { it.id == down.id && it.pressed })
                                        } finally {
                                            holdJob.cancel()
                                            if (longPressActive) {
                                                onStopDynamicSpeed()
                                            }
                                        }
                                    }
                                }
                        )
                    }
                }

                // Smart Loading: Thin crimson buffering ring only while actively buffering
                if (playbackState.isBuffering && !playbackState.hasStreamError) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(38.dp)
                            .testTag("player_buffering_ring"),
                        strokeWidth = 2.8.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Stream Error Retry Overlay
                if (playbackState.hasStreamError) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 24.dp)
                        ) {
                            Text(
                                text = playbackState.streamErrorMessage ?: "Unable to play stream right now.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(onClick = onRetryStream) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Retry", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // SponsorBlock Skip Banner
                playbackState.sponsorSkipBanner?.let { banner ->
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = 0.86f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Skipped ${banner.segment.categoryDisplayLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                            Text(
                                text = "Undo",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable(onClick = onUndoSponsorSkip)
                            )
                            Text(
                                text = "✕",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.clickable(onClick = onDismissSponsorBanner)
                            )
                        }
                    }
                }

                // SN1, SN2 & SN5: Live Subtitle Overlay + Optional TTS Voice Dubbing
                if (playbackState.captionsEnabled && subtitleCues.isNotEmpty() && uiState.activePlayerMediaMode == PlayerMediaMode.MP4) {
                    val activeCue = remember(subtitleCues, playbackState.currentPositionMs, subtitleDelayMs) {
                        CaptionAndVoiceEngine.findActiveCue(subtitleCues, playbackState.currentPositionMs, subtitleDelayMs)
                    }
                    LaunchedEffect(activeCue?.text, voiceTranslateTtsEnabled) {
                        if (voiceTranslateTtsEnabled && activeCue != null) {
                            voiceController?.speakCueIfNew(activeCue.text)
                        }
                    }
                    if (activeCue != null) {
                        SubtitleOverlayText(
                            text = activeCue.text,
                            styleSettings = subtitleStyle,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }

                // SN4 (2): Top-center Floating Dynamic Speed Badge (`2.5x >>` or `<< 3.0x`)
                if (playbackState.dynamicSpeedActive) {
                    DynamicSpeedPillBadge(
                        speed = playbackState.dynamicSpeedValue,
                        isRewind = playbackState.dynamicSpeedIsRewind,
                        isMutedHighSpeed = playbackState.dynamicSpeedIsRewind || playbackState.dynamicSpeedValue > 2.5f,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                    )
                }

                // SN1: Crisp circular ripple `« 15s` / `15s »` double-tap seek overlays
                DoubleTapSeekRippleOverlay(
                    isForward = false,
                    cumulativeSeconds = doubleTapRewindSec,
                    visible = doubleTapRewindSec > 0,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 36.dp)
                )
                DoubleTapSeekRippleOverlay(
                    isForward = true,
                    cumulativeSeconds = doubleTapForwardSec,
                    visible = doubleTapForwardSec > 0,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 36.dp)
                )

                // Seek Feedback Toast / iPhone & MX-Style Vertical Brightness & Volume Pill HUD
                if (seekFeedbackText != null) {
                    Surface(
                        modifier = Modifier.align(Alignment.Center),
                        shape = RoundedCornerShape(20.dp),
                        color = Color.Black.copy(alpha = 0.8f)
                    ) {
                        Text(
                            text = seekFeedbackText.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                        )
                    }
                } else if (hudKind != null) {
                    VerticalLevelPillHud(
                        kind = hudKind.orEmpty(),
                        percent = hudPercent,
                        modifier = Modifier
                            .align(if (hudKind == "brightness") Alignment.CenterEnd else Alignment.CenterStart)
                            .padding(horizontal = 18.dp)
                    )
                }

                // SN54: Seekbar Thumbnail Preview Card while scrubbing
                if (isScrubbing) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 52.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Black.copy(alpha = 0.88f),
                        shadowElevation = 6.dp
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(4.dp)
                        ) {
                            AsyncImage(
                                model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                                contentDescription = null,
                                modifier = Modifier
                                    .size(width = 112.dp, height = 63.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Text(
                                text = HomeFeedCatalogs.formatMillis(displayedPositionMs),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(top = 3.dp)
                            )
                        }
                    }
                }

                // SN1: Unified Auto-Hiding Player Controls + Timestamps + Bottom Seekbar Overlay
                androidx.compose.animation.AnimatedVisibility(
                    visible = controlsVisible && !isScreenLocked && !playbackState.hasStreamError,
                    enter = fadeIn(animationSpec = tween(durationMillis = 180)),
                    exit = fadeOut(animationSpec = tween(durationMillis = 240)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.62f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.72f)
                                    )
                                )
                            )
                            .then(
                                if (isLandscapeFullscreen) {
                                    Modifier
                                        .displayCutoutPadding()
                                        .navigationBarsPadding()
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        // Top Controls Bar inside Video
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = {
                                    if (isLandscapeFullscreen) setFullscreenOrientation(false) else onCollapse()
                                },
                                modifier = Modifier.testTag("player_collapse_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Minimize player",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            // SN1 (2): Strictly 3 clean action buttons on top right (PiP/Floating, Lock, 3-Dots)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = onLaunchFloatingPopup,
                                    modifier = Modifier.testTag("player_pip_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PictureInPictureAlt,
                                        contentDescription = "PiP and floating box",
                                        tint = Color.White
                                    )
                                }
                                IconButton(
                                    onClick = { isScreenLocked = true },
                                    modifier = Modifier.testTag("player_lock_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = "Lock screen",
                                        tint = Color.White
                                    )
                                }
                                IconButton(
                                    onClick = { showProControlsSheet = true },
                                    modifier = Modifier.testTag("player_pro_more_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "More playback options",
                                        tint = Color.White
                                    )
                                }
                            }
                        }

                        // Center Transport Controls
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            IconButton(
                                onClick = onSkipPrevious,
                                modifier = Modifier.testTag("player_prev_button")
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(34.dp))
                            }
                            Surface(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onTogglePlayPause)
                                    .testTag("player_play_pause_button"),
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.62f)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (playbackState.isBuffering) {
                                        CircularProgressIndicator(modifier = Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
                                    } else {
                                        Icon(
                                            imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                            tint = Color.White,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = onSkipNext,
                                modifier = Modifier.testTag("player_next_button")
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(34.dp))
                            }
                        }

                        // Bottom Timestamps + Quality + Aspect + Fullscreen Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .padding(start = 12.dp, end = 4.dp, bottom = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${HomeFeedCatalogs.formatMillis(displayedPositionMs)} / ${
                                    if (playbackState.isLiveStream) "LIVE" else HomeFeedCatalogs.formatMillis(durationMs)
                                }",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onOpenOverlay(PlayerSheetOverlay.VIDEO_QUALITY) }
                                        .testTag("player_video_quality_chip"),
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color.Black.copy(alpha = 0.65f)
                                ) {
                                    Text(
                                        text = playbackState.videoQualityLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val entries = VideoAspectMode.entries
                                        aspectMode = entries[(aspectMode.ordinal + 1) % entries.size]
                                        pinchScale = 1f
                                        seekFeedbackText = "View: ${aspectMode.label}"
                                        persistCurrentVideoSettings()
                                    },
                                    modifier = Modifier.testTag("player_video_aspect_chip")
                                ) {
                                    Icon(Icons.Rounded.AspectRatio, contentDescription = "Aspect ratio", tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                                // SN45 & SN55: Landscape Fullscreen Toggle
                                IconButton(
                                    onClick = { setFullscreenOrientation(!isLandscapeFullscreen) },
                                    modifier = Modifier.testTag("player_fullscreen_button")
                                ) {
                                    Icon(
                                        imageVector = if (isLandscapeFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                        contentDescription = if (isLandscapeFullscreen) "Exit fullscreen" else "Fullscreen",
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }

                        // SN1: Bottom Edge Seekbar with Chapter Dots & A-B Loop Overlay (synced inside controlsVisible)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp)
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 2.dp)
                        ) {
                    Slider(
                        value = displayedPositionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                        onValueChange = {
                            if (isScreenLocked) return@Slider
                            isScrubbing = true
                            scrubPositionMs = it
                            onScrubbingChanged(true)
                        },
                        onValueChangeFinished = {
                            if (isScreenLocked) return@Slider
                            val target = scrubPositionMs.toLong().coerceIn(0L, durationMs)
                            isScrubbing = false
                            onScrubbingChanged(false)
                            onSeekTo(target)
                        },
                        enabled = !isScreenLocked,
                        valueRange = 0f..durationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("player_seek_slider")
                    )

                    val loopA = playbackState.abLoopStartMs
                    val loopB = playbackState.abLoopEndMs
                    if ((chapters.isNotEmpty() || loopA != null) && durationMs > 1000L) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp)
                                .align(Alignment.Center)
                                .padding(horizontal = 10.dp)
                        ) {
                            val cy = size.height / 2f
                            if (loopA != null) {
                                val ax = ((loopA.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)) * size.width
                                val bx = if (loopB != null) ((loopB.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)) * size.width else ax
                                if (bx > ax) {
                                    drawRect(
                                        color = Color(0xFF00E676).copy(alpha = 0.65f),
                                        topLeft = Offset(ax, cy - 2.5.dp.toPx()),
                                        size = Size(bx - ax, 5.dp.toPx())
                                    )
                                }
                            }
                            chapters.forEach { ch ->
                                val frac = ((ch.timestampSec * 1000f) / durationMs.toFloat()).coerceIn(0f, 1f)
                                if (frac > 0.01f && frac < 0.99f) {
                                    val x = frac * size.width
                                    // Crisp YouTube-style vertical chapter cut notch
                                    drawRect(
                                        color = Color.Black.copy(alpha = 0.85f),
                                        topLeft = Offset(x - 1.5.dp.toPx(), cy - 5.dp.toPx()),
                                        size = Size(3.dp.toPx(), 10.dp.toPx())
                                    )
                                    drawRect(
                                        color = Color.White.copy(alpha = 0.95f),
                                        topLeft = Offset(x - 0.75.dp.toPx(), cy - 4.dp.toPx()),
                                        size = Size(1.5.dp.toPx(), 8.dp.toPx())
                                    )
                                }
                            }
                        }
                    }
                }
                    }
                }
            }

            // SN5: Single Scrollable Watch Page Feed below the Sticky 16:9 Player
            if (!isLandscapeFullscreen) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("watch_page_lazy_column"),
                    contentPadding = PaddingValues(bottom = 28.dp)
                ) {
                    // SN7 & SN8: 2-line bold title + views • age • ...more
                    item(key = "watch_title_meta") {
                        WatchTitleAndMetadataSection(
                            title = details?.title?.ifBlank { track.title } ?: track.title,
                            viewCountText = details?.viewCountText.orEmpty().ifBlank { track.viewCountText },
                            uploadDateText = details?.uploadDateText.orEmpty().ifBlank { track.publishedAgeText },
                            onOpenDescription = onOpenDescriptionSheet
                        )
                    }

                    // SN9 & SN10: Channel Info Row + Persistent Pill Subscribe Button
                    item(key = "watch_channel_row") {
                        WatchChannelRow(
                            channelName = channelName,
                            channelAvatarUrl = channelAvatarUrl,
                            subscriberCountText = subscriberCountText,
                            isSubscribed = isSubscribed,
                            onOpenChannel = { onOpenChannel(channelName, channelId, channelAvatarUrl, subscriberCountText) },
                            onToggleSubscribe = { onToggleSubscribe(channelName) }
                        )
                    }

                    // SN11, SN41, SN42: Horizontal 6-Button Action Bar
                    item(key = "watch_action_bar") {
                        WatchActionBarRow(
                            likeCountText = details?.likeCountText.orEmpty(),
                            isLiked = uiState.favoriteTracks.any { it.id == track.id } || track.isFavorite,
                            isDisliked = isDisliked,
                            isSavedToLibrary = isSavedToLibrary,
                            isDownloaded = track.isDownloaded || uiState.downloadedTracks.any { it.id == track.id && it.isDownloaded },
                            onToggleLike = onToggleFavorite,
                            onToggleDislike = onToggleDislike,
                            onToggleSaveLibrary = onToggleWatchLater,
                            onBackgroundPlay = onBackgroundPlayZeroReload,
                            onSaveToPlaylist = onSaveToPlaylist,
                            onShare = onShare,
                            onDownload = onDownload
                        )
                    }

                    // SN12 & SN34: Rounded Comments Preview Card
                    item(key = "watch_comments_preview") {
                        WatchCommentsPreviewCard(
                            commentCountText = uiState.commentsTotalCountText.ifBlank { details?.commentCountText.orEmpty() },
                            topComment = uiState.videoComments.firstOrNull() ?: details?.comments?.firstOrNull(),
                            localCommentCount = localComments.size,
                            onOpenComments = { onOpenOverlay(PlayerSheetOverlay.COMMENTS) }
                        )
                    }

                    // SN108: Clickable Chapter Markers Strip
                    if (chapters.isNotEmpty() && durationMs > 1000L) {
                        item(key = "watch_chapters_strip") {
                            LazyRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp, bottom = 2.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(chapters, key = { "ch_${it.timestampSec}_${it.title}" }) { ch ->
                                    val chMs = (ch.timestampSec * 1000L).coerceIn(0L, durationMs)
                                    val isActiveChapter = playbackState.currentPositionMs >= chMs &&
                                        chapters.firstOrNull { (it.timestampSec * 1000L) > chMs }?.let { next ->
                                            playbackState.currentPositionMs < next.timestampSec * 1000L
                                        } != false
                                    Surface(
                                        onClick = { onSeekTo(chMs) },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isActiveChapter) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("player_chapter_chip_${ch.timestampSec}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = HomeFeedCatalogs.formatMillis(chMs),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = ch.title,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // SN15: Small spacing before unlimited full-width 16:9 related feed
                    item(key = "watch_related_spacer") {
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    // SN16, SN40, SN75: Unlimited Full-Width 16:9 Related Video Cards
                    items(
                        items = relatedVideos,
                        key = { "rel_${it.track.youtubeVideoId.ifBlank { it.track.id }}" }
                    ) { item ->
                        WatchRelatedVideoCard(
                            item = item,
                            onPlay = { onPlayRelatedTrack(item.track) },
                            onPlayNext = { onPlayNextRelated(item.track) },
                            onAddToQueue = { onAddRelatedToQueue(item.track) }
                        )
                    }

                    if (uiState.isWatchDetailsLoading && relatedVideos.isEmpty()) {
                        item(key = "watch_related_shimmer") {
                            WatchMetadataShimmer()
                        }
                    } else if (uiState.isLoadingMoreRelated) {
                        item(key = "watch_related_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }

        // SN6: Circular Mix (Wi-Fi/Radio style) floating button at bottom-right of watch page
        if (!isLandscapeFullscreen && !isInPipMode && !isScreenLocked) {
            Surface(
                onClick = { showMixSheet = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 16.dp, bottom = 18.dp)
                    .size(54.dp)
                    .testTag("watch_page_mix_fab"),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shadowElevation = 8.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.WifiTethering,
                        contentDescription = "Open Smart Mix Playlist",
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        // SN1 (3) & SN2: Right-to-Left Slide to Unlock overlay (prevents accidental touches)
        if (isScreenLocked) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { /* consume accidental taps while locked */ }
                        )
                    }
                    .testTag("player_screen_lock_overlay")
            ) {
                RightToLeftSlideToUnlockBar(
                    onUnlock = { isScreenLocked = false },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 32.dp)
                )
            }
        }

        // SN3 & SN5: Clean YouTube-style 3-Dots Menu Sheet + Modular Sub-Sheets
        if (showProControlsSheet) {
            val langLabel = SUPPORTED_TRANSLATION_LANGUAGES
                .firstOrNull { it.code == selectedTranslationLang }?.label?.substringBefore(" (") ?: "Original"
            val qualityValue = if (uiState.activePlayerMediaMode == PlayerMediaMode.MP3) {
                "Audio-Only"
            } else {
                playbackState.videoQualityLabel.ifBlank { "Auto" }
            }
            val captionsValue = if (playbackState.captionsEnabled) "On • $langLabel" else "Off"
            val audioValue = playbackState.selectedAudioLanguage?.uppercase()
                ?: if (voiceTranslateTtsEnabled) "Voice TTS" else "Default"
            val speedValue = "${playbackState.playbackSpeed}x"
            val sleepValue = playbackState.sleepTimerRemainingSec?.let { "${(it + 59) / 60}m" }
                ?: playbackState.sleepTimerOption.label
            PlayerMoreMenuSheet(
                qualityLabel = qualityValue,
                captionsLabel = captionsValue,
                speedLabel = speedValue,
                repeatEnabled = playbackState.repeatMode != RepeatMode.OFF,
                audioOnlyEnabled = uiState.activePlayerMediaMode == PlayerMediaMode.MP3,
                isLandscape = isLandscapeFullscreen,
                sleepTimerLabel = sleepValue,
                onOpenQuality = { showMenuQualitySheet = true },
                onOpenPlaybackSpeed = { onOpenOverlay(PlayerSheetOverlay.AUDIO_DSP) },
                onToggleRepeat = { onCycleRepeat() },
                onOpenCaptions = { showMenuCaptionsSheet = true },
                onToggleAudioOnly = { enable ->
                    onToggleMediaMode(if (enable) PlayerMediaMode.MP3 else PlayerMediaMode.MP4)
                },
                onOpenEqualizer = { onOpenOverlay(PlayerSheetOverlay.AUDIO_DSP) },
                onLockScreen = { isScreenLocked = true },
                onToggleRotate = { setFullscreenOrientation(!isLandscapeFullscreen) },
                onOpenSleepTimer = { onOpenOverlay(PlayerSheetOverlay.SLEEP_TIMER) },
                onDismiss = { showProControlsSheet = false }
            )
        }

        if (showMenuQualitySheet) {
            MenuVideoQualitySheet(
                currentQuality = playbackState.videoQualityLabel,
                isAudioOnlyActive = uiState.activePlayerMediaMode == PlayerMediaMode.MP3,
                onSelectQuality = { q ->
                    if (uiState.activePlayerMediaMode != PlayerMediaMode.MP4) {
                        onToggleMediaMode(PlayerMediaMode.MP4)
                    }
                    onSelectVideoQuality(q)
                },
                onSelectAudioOnly = {
                    onToggleMediaMode(PlayerMediaMode.MP3)
                },
                onDismiss = { showMenuQualitySheet = false }
            )
        }

        if (showMenuCaptionsSheet) {
            CaptionsSettingsSheet(
                isLocalVideo = isLocalOrOfflineVideo,
                captionsEnabled = playbackState.captionsEnabled,
                availableCaptionTracks = availableCaptionTracks,
                selectedCaptionTrackId = selectedCaptionTrackId,
                selectedTranslationLang = selectedTranslationLang,
                captionNotice = captionNotice,
                subtitleStyle = subtitleStyle,
                subtitleDelayMs = subtitleDelayMs,
                onToggleCaptions = { enable ->
                    if (playbackState.captionsEnabled != enable) onToggleCaptions()
                },
                onSelectCaptionTrack = { opt ->
                    selectedCaptionTrackId = opt.id
                    if (!opt.isLocalFile && opt.baseUrl.isNotBlank()) {
                        scope.launch {
                            val (cues, notice) = CaptionAndVoiceEngine.fetchAndParseCaptionCues(opt.baseUrl, selectedTranslationLang)
                            subtitleCues = cues
                            captionNotice = notice
                        }
                    }
                    if (!playbackState.captionsEnabled) onToggleCaptions()
                },
                onSelectTranslationLang = { langCode ->
                    selectedTranslationLang = langCode
                    voiceController?.applyLanguage(langCode)
                    val activeOpt = availableCaptionTracks.firstOrNull { it.id == selectedCaptionTrackId }
                        ?: availableCaptionTracks.firstOrNull { !it.isLocalFile }
                    if (activeOpt != null && activeOpt.baseUrl.isNotBlank()) {
                        scope.launch {
                            val (cues, notice) = CaptionAndVoiceEngine.fetchAndParseCaptionCues(activeOpt.baseUrl, langCode)
                            if (cues.isNotEmpty()) subtitleCues = cues
                            captionNotice = notice
                        }
                    }
                    if (!playbackState.captionsEnabled) onToggleCaptions()
                    persistCurrentVideoSettings()
                },
                onPickExternalSubtitleFile = {
                    runCatching { externalSubtitleLauncher.launch(arrayOf("*/*")) }
                },
                onRunLocalSpeechToCaption = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak dialogue to caption at current timestamp")
                    }
                    runCatching { speechCaptionLauncher.launch(intent) }.onFailure {
                        captionNotice = "Speech recognition unavailable on this device"
                    }
                },
                onSubtitleStyleChange = { next ->
                    subtitleStyle = next
                    onSaveCaptionStyle(next.position, next.textColorHex, next.fontSizeSp)
                },
                onSubtitleDelayChange = {
                    subtitleDelayMs = it
                    persistCurrentVideoSettings()
                },
                onDismiss = { showMenuCaptionsSheet = false }
            )
        }

        if (showMenuAudioVoiceSheet) {
            AudioVoiceSheet(
                availableAudioTracks = playbackState.availableAudioTracks,
                selectedAudioLang = playbackState.selectedAudioLanguage,
                selectedTranslationLang = selectedTranslationLang,
                voiceTranslateTtsEnabled = voiceTranslateTtsEnabled,
                audioDelayMs = playbackState.audioDelayMs,
                onSelectAudioTrack = { code ->
                    onSelectAudioTrack(code)
                    persistCurrentVideoSettings()
                },
                onToggleVoiceTranslateTts = { enable ->
                    voiceTranslateTtsEnabled = enable
                },
                onAudioDelayChange = {
                    onAudioDelayChange(it)
                    persistCurrentVideoSettings()
                },
                onOpenEqualizerBoost = { onOpenOverlay(PlayerSheetOverlay.AUDIO_DSP) },
                onDismiss = { showMenuAudioVoiceSheet = false }
            )
        }

        if (showMenuDisplaySheet) {
            DisplaySettingsSheet(
                aspectMode = aspectMode,
                isLandscape = isLandscapeFullscreen,
                colorGrading = colorGrading,
                nightFilterEnabled = nightFilterEnabled,
                nightFilterWarmth = nightFilterWarmth,
                abLoopStartMs = playbackState.abLoopStartMs,
                abLoopEndMs = playbackState.abLoopEndMs,
                onSelectAspectMode = { mode ->
                    aspectMode = mode
                    pinchScale = 1f
                    seekFeedbackText = "View: ${mode.label}"
                    persistCurrentVideoSettings()
                },
                onToggleRotate = { setFullscreenOrientation(!isLandscapeFullscreen) },
                onColorGradingChange = { colorGrading = it },
                onToggleNightFilter = { nightFilterEnabled = it },
                onNightWarmthChange = { nightFilterWarmth = it },
                onSetAbLoopA = onSetAbLoopA,
                onSetAbLoopB = onSetAbLoopB,
                onClearAbLoop = onClearAbLoop,
                onOpenEqualizer = { onOpenOverlay(PlayerSheetOverlay.AUDIO_DSP) },
                onDismiss = { showMenuDisplaySheet = false }
            )
        }

        // SN2, SN6 & SN7–SN10: Unlimited Infinite Smart Mood / Language Mix Playlist Sheet
        if (showMixSheet) {
            val extraForSeed = if (uiState.mixSeedTrackId == track.id) uiState.mixExtraTracks else emptyList()
            val smartMixTracks = remember(
                track.id,
                uiState.relatedInfiniteTracks,
                uiState.homeTracks,
                uiState.allTracks,
                extraForSeed,
                uiState.playHistory,
                uiState.dislikedVideoIds,
                uiState.reportedVideoIds,
                uiState.subscribedChannels
            ) {
                val relatedAsTracks = uiState.relatedInfiniteTracks.map { it.track }
                val basePool = (relatedAsTracks + uiState.homeTracks + uiState.allTracks)
                    .distinctBy { it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id } }
                val rankedBase = DailyMixEngine.generateSmartMixForTrack(
                    seedTrack = track,
                    candidateTracks = basePool,
                    playHistory = uiState.playHistory,
                    dislikedVideoIds = uiState.dislikedVideoIds,
                    reportedVideoIds = uiState.reportedVideoIds,
                    subscribedChannels = uiState.subscribedChannels,
                    maxItems = Int.MAX_VALUE
                )
                (rankedBase + extraForSeed)
                    .distinctBy { it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id } }
            }
            val currentMixIds = remember(smartMixTracks) {
                smartMixTracks.mapTo(HashSet()) { it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id } }
            }
            LaunchedEffect(track.id, showMixSheet) {
                if (showMixSheet && smartMixTracks.size < 20) {
                    onLoadMoreMix(track, currentMixIds)
                }
            }
            val vibeLabel = remember(track.id, track.title, track.artist, track.category) {
                DailyMixEngine.resolveTrackVibeLabel(track)
            }
            MixPlaylistSheet(
                seedTrack = track,
                vibeLabel = vibeLabel,
                mixTracks = smartMixTracks,
                currentTrackId = track.id,
                isLoadingMore = uiState.isLoadingMoreMix && uiState.mixSeedTrackId == track.id,
                loadMoreFailed = uiState.mixLoadMoreFailed && uiState.mixSeedTrackId == track.id,
                onLoadMoreMix = { onLoadMoreMix(track, currentMixIds) },
                onPlayTrack = { chosen, queue -> onPlayMixQueue(chosen, queue) },
                onPlayAllMix = { queue ->
                    queue.firstOrNull()?.let { first -> onPlayMixQueue(first, queue) }
                },
                onDismiss = { showMixSheet = false }
            )
        }
    }
}

