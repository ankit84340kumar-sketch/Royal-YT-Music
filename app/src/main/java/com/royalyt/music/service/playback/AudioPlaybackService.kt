package com.royalyt.music.service.playback

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import java.util.Locale
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.royalyt.music.MainActivity
import com.royalyt.music.R
import com.royalyt.music.data.local.ActivePlaybackEngine
import com.royalyt.music.data.repository.AppDiagnosticLogger
import com.royalyt.music.data.local.AudioSoundStyle
import com.royalyt.music.data.local.BackgroundPlaybackMode
import com.royalyt.music.data.local.HybridEngineMode
import com.royalyt.music.data.local.RepeatMode
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.remote.ResolvedAudioStream
import com.royalyt.music.data.remote.WatchVideoDetails
import com.royalyt.music.data.remote.YouTubeInnerTubeExtractor
import com.royalyt.music.data.remote.YouTubePlaybackTracker
import com.royalyt.music.data.repository.LocalMediaDownloadEngine
import com.royalyt.music.service.audio_effects.PlaybackAudioEffectsController
import com.royalyt.music.util.network.NetworkMonitor
import com.royalyt.music.util.network.NetworkStatus
import com.royalyt.music.util.permissions.NotificationChannelManager
import com.royalyt.music.util.permissions.PermissionGateHelper
import com.royalyt.music.widget.MusicPlayerWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Uninterrupted 100% Native Background & Lock-Screen Media3 ExoPlayer Service.
 * Zero WebView / zero fallback web views — direct YouTube stream resolution & local MediaStore/offline playback.
 */
@OptIn(UnstableApi::class)
class AudioPlaybackService : MediaSessionService() {

    companion object {
        const val CHANNEL_ID = NotificationChannelManager.CHANNEL_PLAYBACK
        const val NOTIFICATION_ID = 7001

        const val ACTION_PLAY = "com.royalyt.music.service.ACTION_PLAY"
        const val ACTION_PAUSE = "com.royalyt.music.service.ACTION_PAUSE"
        const val ACTION_TOGGLE = "com.royalyt.music.service.ACTION_TOGGLE"
        const val ACTION_NEXT = "com.royalyt.music.service.ACTION_NEXT"
        const val ACTION_PREV = "com.royalyt.music.service.ACTION_PREV"
        const val ACTION_REWIND_10 = "com.royalyt.music.service.ACTION_REWIND_10"
        const val ACTION_FAST_FORWARD_10 = "com.royalyt.music.service.ACTION_FAST_FORWARD_10"
        const val ACTION_SHUFFLE = "com.royalyt.music.service.ACTION_SHUFFLE"
        const val ACTION_REPEAT = "com.royalyt.music.service.ACTION_REPEAT"
        const val ACTION_CLOSE = "com.royalyt.music.service.ACTION_CLOSE"
        const val ACTION_STOP = "com.royalyt.music.service.ACTION_STOP"
        const val ACTION_OPEN_POPUP = "com.royalyt.music.service.ACTION_OPEN_POPUP"

        private const val MAX_STREAM_RECOVERY_ATTEMPTS = 3
        private const val MAX_CONSECUTIVE_TRACK_FAILURES = 2

        fun getOrCreateStreamCache(context: Context): SimpleCache? =
            ExoPlayerFactory.getOrCreateStreamCache(context)

        private val _playbackState = MutableStateFlow(PlaybackServiceState())
        val playbackState: StateFlow<PlaybackServiceState> = _playbackState.asStateFlow()
    }

    inner class LocalBinder : Binder() {
        fun getService(): AudioPlaybackService = this@AudioPlaybackService
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val youtubePlaybackTracker = YouTubePlaybackTracker(isShortsSurface = false)
    private val audioEffectsController = PlaybackAudioEffectsController()
    private val statsAndSponsor = SponsorAndStatsController(serviceScope) { onListeningSecondsLoggedCallback }

    private var exoPlayer: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var attachedVideoSurfaceView: SurfaceView? = null
    private var media3Session: MediaSession? = null
    private var forwardingSessionPlayer: ForwardingPlayer? = null
    private var currentMedia3Metadata: MediaMetadata = MediaMetadata.EMPTY
    private var networkMonitor: NetworkMonitor? = null
    private var networkObserverJob: Job? = null
    private var audioManager: AudioManager? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var defaultCrownBitmap: Bitmap? = null
    private var activeTrackArtworkBitmap: Bitmap? = null

    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var artworkFetchJob: Job? = null
    private var playLoadJob: Job? = null
    private var streamRecoveryJob: Job? = null
    private var streamExpiryRenewalJob: Job? = null
    private var prefetchNextTrackJob: Job? = null
    private var proactiveAutoplayExpansionJob: Job? = null
    private var crossfadeFadeInJob: Job? = null
    private var dynamicRewindJob: Job? = null
    @Volatile private var savedSpeedBeforeDynamic: Float = 1.0f
    @Volatile private var savedPitchBeforeDynamic: Float = 1.0f
    @Volatile private var savedMuteBeforeDynamic: Boolean = false
    @Volatile private var wasDynamicSpeedActive: Boolean = false

    @Volatile private var activeSourceUrl: String? = null
    @Volatile private var streamRecoveryAttemptCount: Int = 0
    @Volatile private var consecutiveTrackFailureCount: Int = 0
    @Volatile private var waitingForNetworkRecovery: Boolean = false
    @Volatile private var networkRecoveryPositionMs: Long = 0L
    @Volatile private var activeStreamExpireEpochSec: Long? = null
    @Volatile private var isPlayerMutedFlag: Boolean = false
    @Volatile private var isPausedByUser: Boolean = false
    @Volatile private var pausedDueToAudioDisconnect: Boolean = false
    @Volatile private var stoppedByTaskSwipe: Boolean = false
    @Volatile private var seekLockUntilElapsedMs: Long = 0L
    @Volatile private var pendingSeekTargetMs: Long = -1L
    @Volatile private var isUserScrubbing: Boolean = false
    @Volatile private var lastSessionPersistElapsedMs: Long = 0L
    @Volatile private var lastMediaSessionShuffle: Boolean? = null
    @Volatile private var lastMediaSessionRepeat: RepeatMode? = null
    @Volatile private var preferVideoStream: Boolean = false
    @Volatile private var pendingFadeInOnNextStart: Boolean = false
    @Volatile private var crossfadeTriggeredForTrackId: String? = null
    @Volatile private var prefetchedNextForTrackId: String? = null
    @Volatile private var hasRecordedCurrentTrackPlay: Boolean = false
    @Volatile private var isFloatingPopupShowing: Boolean = false
    @Volatile private var isSystemPipShowing: Boolean = false
    @Volatile private var isAppInForegroundFlag: Boolean = true
    @Volatile private var isScreenInteractive: Boolean = true
    private var screenStateReceiverRegistered = false
    private var noisyReceiverRegistered = false
    private var callAutoStopJob: Job? = null
    private var duckRestoreJob: Job? = null
    private var mediaButtonTapJob: Job? = null
    private var firstFrameWatchdogJob: Job? = null
    private var h264FallbackAttemptedForTrackId: String? = null
    private var mediaButtonTapCount: Int = 0
    private var audioFocusRequest: AudioFocusRequest? = null
    private var audioModeListenerAny: Any? = null
    private var audioRecordingCallbackAny: Any? = null
    @Volatile private var hasAudioFocus: Boolean = false
    @Volatile private var pausedByCallOrTransientFocus: Boolean = false
    @Volatile private var isAudioDucked: Boolean = false
    @Volatile private var autoResumeAfterCallPref: Boolean = true
    @Volatile private var pauseOnOtherAppAudioPref: Boolean = true
    @Volatile private var playMusicDuringCallPref: Boolean = false
    @Volatile private var playDuringCallAutoStop5MinPref: Boolean = true
    @Volatile private var lastKnownAudioMode: Int = AudioManager.MODE_NORMAL

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (_playbackState.value.isPlaying) {
                    pausedDueToAudioDisconnect = true
                    pausedByCallOrTransientFocus = false
                    pausePlayback(byUser = true)
                }
            }
        }
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        // Dispatch safely onto main handler without blocking the binder thread
        mainHandler.post { handleAudioFocusChange(focusChange) }
    }

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    updateBackgroundVideoDecodingState()
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractive = true
                    updateBackgroundVideoDecodingState()
                }
            }
        }
    }

    private val playedSessionVideoIds = LinkedHashSet<String>()

    var audioSourceResolver: (suspend (TrackEntity) -> ResolvedAudioStream?)? = null
    var audioSourceRefreshResolver: (suspend (TrackEntity) -> ResolvedAudioStream?)? = null
    var videoSourceResolver: (suspend (TrackEntity) -> ResolvedAudioStream?)? = null
    var videoSourceRefreshResolver: (suspend (TrackEntity) -> ResolvedAudioStream?)? = null
    var streamDiagnosticProvider: (() -> String)? = null
    var onPrefetchNextTrackCallback: (suspend (TrackEntity) -> Unit)? = null
    var onTrackPlayedCallback: ((TrackEntity) -> Unit)? = null
    var onRealDurationDiscoveredCallback: ((TrackEntity, Int) -> Unit)? = null
    var onFetchAutoplayRadioTracks: (suspend (TrackEntity) -> List<TrackEntity>)? = null
    var onStreamErrorCallback: ((String) -> Unit)? = null
    var onPlayerClosedCallback: (() -> Unit)? = null
    var onOfflineFallbackToDownloadsCallback: (() -> Unit)? = null
    var onWatchDetailsExtractedCallback: ((WatchVideoDetails) -> Unit)? = null
    var onListeningSecondsLoggedCallback: ((TrackEntity, Int) -> Unit)? = null
    var onSessionSnapshotPersistCallback: ((TrackEntity, Long, Boolean) -> Unit)? = null

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post { block() }
    }

    fun getPlayedSessionVideoIds(): Set<String> = synchronized(playedSessionVideoIds) { playedSessionVideoIds.toSet() }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            val removedExternal = removedDevices?.any { isTrustedExternalAudioDevice(it) } == true
            if (removedExternal && (_playbackState.value.isPlaying || _playbackState.value.isBuffering) && !hasExternalAudioOutputConnected()) {
                pausedDueToAudioDisconnect = true
                pausePlayback(byUser = true)
            }
        }
    }

    private val exoPlayerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = exoPlayer ?: return
            val track = _playbackState.value.currentTrack ?: return
            val isExplicitLive = track.category.equals("LIVE", ignoreCase = true) || track.category.equals("Live 24/7", ignoreCase = true)

            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (isPausedByUser) {
                        player.playWhenReady = false
                        player.pause()
                        return
                    }
                    _playbackState.update {
                        it.copy(isBuffering = true, hasStreamError = false, streamErrorMessage = null, currentPositionMs = player.currentPosition.coerceAtLeast(0L))
                    }
                }
                Player.STATE_READY -> {
                    streamRecoveryAttemptCount = 0
                    consecutiveTrackFailureCount = 0
                    waitingForNetworkRecovery = false
                    if (isPausedByUser) {
                        player.playWhenReady = false
                        player.pause()
                    }
                    val exoDur = player.duration.takeIf { it > 0L && it != C.TIME_UNSET }
                    val resolvedIsLive = if (exoDur != null) false else isExplicitLive
                    val realDuration = exoDur ?: if (resolvedIsLive) 3_600_000L else (track.durationSec * 1000L).coerceAtLeast(1000L)
                    if (exoDur != null && !resolvedIsLive && track.durationSec <= 0) {
                        val discoveredSec = (exoDur / 1000L).toInt()
                        if (discoveredSec > 0) {
                            onRealDurationDiscoveredCallback?.invoke(track, discoveredSec)
                        }
                    }
                    val sessionId = player.audioSessionId
                    if (sessionId != C.AUDIO_SESSION_ID_UNSET && sessionId > 0) applyAllAudioEffectsNow()
                    val playingNow = !isPausedByUser && (player.isPlaying || player.playWhenReady)
                    val rawPos = player.currentPosition.coerceAtLeast(0L)
                    val nowElapsed = SystemClock.elapsedRealtime()
                    val pos = if (isUserScrubbing) _playbackState.value.currentPositionMs
                    else if (nowElapsed < seekLockUntilElapsedMs && pendingSeekTargetMs >= 0L) {
                        if (kotlin.math.abs(rawPos - pendingSeekTargetMs) <= 2_800L) {
                            seekLockUntilElapsedMs = 0L
                            pendingSeekTargetMs = -1L
                            rawPos
                        } else _playbackState.value.currentPositionMs
                    } else rawPos

                    _playbackState.update { state ->
                        state.copy(
                            isPlaying = playingNow,
                            isBuffering = false,
                            isPausedByUser = isPausedByUser,
                            hasStreamError = false,
                            streamErrorMessage = null,
                            currentPositionMs = pos,
                            durationMs = realDuration,
                            isLiveStream = resolvedIsLive,
                            audioSessionId = sessionId.coerceAtLeast(0),
                            activeSourceLabel = when {
                                track.isLocal -> "Device Storage"
                                track.isDownloaded -> "Offline ${track.downloadedMediaType} (${track.downloadedFolderName ?: "Downloads"})"
                                resolvedIsLive -> "Live Audio Stream"
                                state.isNativeVideoStream -> "Video • ${state.videoQualityLabel}"
                                else -> "Audio • ${track.bitrateKbps} kbps"
                            }
                        )
                    }
                    updateMediaSessionMetadata(track)
                    updateMediaSessionCustomLayout()
                    promoteToForegroundNotification()
                    if (playingNow && !player.isPlayingAd) checkAndAutoSkipSponsorSegment(pos)
                    if (playingNow && !hasRecordedCurrentTrackPlay) {
                        hasRecordedCurrentTrackPlay = true
                        onTrackPlayedCallback?.invoke(track)
                        triggerNextTrackPrefetch(track)
                    }
                    if (playingNow && _playbackState.value.isNativeVideoStream && !_playbackState.value.hasRenderedFirstFrame) {
                        scheduleFirstFrameH264Watchdog(track)
                    }
                }
                Player.STATE_ENDED -> {
                    val finalPos = player.currentPosition.coerceAtLeast(0L)
                    youtubePlaybackTracker.stopAndFlush(finalPositionMs = finalPos, ended = true)
                    if (!isPausedByUser) handleTrackCompletion()
                }
                else -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = exoPlayer ?: return
            if (isPlaying && isPausedByUser) {
                player.playWhenReady = false
                player.pause()
                return
            }
            val pos = player.currentPosition.coerceAtLeast(0L)
            val dur = player.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: _playbackState.value.durationMs
            if (isPlaying) {
                val muted = isPlayerMutedFlag || player.volume <= 0.01f
                val volPct = if (muted) 0 else (player.volume * 100f).toInt().coerceIn(0, 100)
                youtubePlaybackTracker.onPlaybackStartedOrResumed(pos, dur, muted, volPct)
            } else {
                youtubePlaybackTracker.onPlaybackPaused(pos)
            }
            _playbackState.update {
                it.copy(isPlaying = isPlaying, isBuffering = if (isPlaying) false else it.isBuffering, isPausedByUser = isPausedByUser, currentPositionMs = pos)
            }
            if (_playbackState.value.currentTrack != null) updateNotificationOnly()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            val player = exoPlayer ?: return
            when (playbackSuppressionReason) {
                Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS -> {
                    _playbackState.update { it.copy(isPlaying = false, isBuffering = false, currentPositionMs = player.currentPosition.coerceAtLeast(0L)) }
                    if (_playbackState.value.currentTrack != null) updateNotificationOnly()
                }
                Player.PLAYBACK_SUPPRESSION_REASON_NONE -> {
                    if (!isPausedByUser && !pausedDueToAudioDisconnect && player.isPlaying) {
                        _playbackState.update { it.copy(isPlaying = true, isBuffering = false, currentPositionMs = player.currentPosition.coerceAtLeast(0L)) }
                        if (_playbackState.value.currentTrack != null) updateNotificationOnly()
                    }
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) {
                if (pausedDueToAudioDisconnect || isPausedByUser) {
                    exoPlayer?.let { it.playWhenReady = false; it.pause() }
                    return
                }
                isPausedByUser = false
                _playbackState.update { it.copy(isPausedByUser = false, currentPositionMs = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: it.currentPositionMs) }
                return
            }
            if (!playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)) {
                isPausedByUser = true
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) pausedDueToAudioDisconnect = true
                val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _playbackState.value.currentPositionMs
                youtubePlaybackTracker.onPlaybackPaused(pos)
                _playbackState.value.currentTrack?.let { maybePersistSessionSnapshot(it, pos, force = true) }
                _playbackState.update { it.copy(isPlaying = false, isBuffering = false, isPausedByUser = true, currentPositionMs = pos) }
                if (_playbackState.value.currentTrack != null) updateNotificationOnly()
                releaseHardwareLocks()
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val discovered = mutableListOf<AudioTrackOption>()
            val seenLangs = LinkedHashSet<String>()
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_AUDIO) continue
                val mediaGroup = group.mediaTrackGroup
                for (i in 0 until mediaGroup.length) {
                    val fmt = mediaGroup.getFormat(i)
                    val code = fmt.language?.trim()?.lowercase().orEmpty().ifBlank { "und" }
                    val key = "${code}_${fmt.label.orEmpty()}"
                    if (!seenLangs.add(key)) continue
                    val displayLang = fmt.label?.takeIf { it.isNotBlank() }
                        ?: if (code != "und") Locale.forLanguageTag(code).displayLanguage.ifBlank { code.uppercase() }
                        else "Default Audio"
                    discovered.add(AudioTrackOption(id = key, label = displayLang, languageCode = code))
                }
            }
            _playbackState.update { it.copy(availableAudioTracks = discovered) }
        }

        override fun onRenderedFirstFrame() {
            firstFrameWatchdogJob?.cancel()
            _playbackState.update { it.copy(hasRenderedFirstFrame = true) }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (isPausedByUser) return
            val track = _playbackState.value.currentTrack ?: return
            val savedPositionMs = exoPlayer?.currentPosition?.coerceAtLeast(0L)?.takeIf { it > 0L }
                ?: _playbackState.value.currentPositionMs.coerceAtLeast(0L)
            handleSelfHealingStreamError(track, savedPositionMs)
        }
    }

    /**
     * SN10 & SN18: If a device decoder (e.g. AV1/VP9) fails to render the first frame within 4.5s
     * while video is actively playing, prioritize H.264 (`video/avc`) and retry once cleanly.
     */
    private fun scheduleFirstFrameH264Watchdog(track: TrackEntity) {
        if (h264FallbackAttemptedForTrackId == track.id) return
        firstFrameWatchdogJob?.cancel()
        firstFrameWatchdogJob = serviceScope.launch {
            delay(4_500L)
            val st = _playbackState.value
            if (st.currentTrack?.id == track.id && st.isNativeVideoStream && st.isPlaying && !st.hasRenderedFirstFrame) {
                h264FallbackAttemptedForTrackId = track.id
                runCatching {
                    trackSelector?.let { ts ->
                        ts.setParameters(
                            ts.buildUponParameters()
                                .setPreferredVideoMimeType(androidx.media3.common.MimeTypes.VIDEO_H264)
                                .setMaxVideoSize(1280, 720)
                        )
                    }
                    attachedVideoSurfaceView?.let { sv ->
                        exoPlayer?.clearVideoSurfaceView(sv)
                        exoPlayer?.setVideoSurfaceView(sv)
                    }
                    val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: st.currentPositionMs
                    attemptEngineANativePlayback(track, pos, allowWhenPaused = false)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        networkMonitor = NetworkMonitor(applicationContext)
        initCpuAndWifiLocks()
        setMediaNotificationProvider(object : MediaNotification.Provider {
            override fun createNotification(
                mediaSession: MediaSession,
                customLayout: ImmutableList<CommandButton>,
                actionFactory: MediaNotification.ActionFactory,
                onNotificationChangedCallback: MediaNotification.Provider.Callback
            ): MediaNotification {
                val notification = PlaybackNotificationHelper.buildMediaNotification(
                    this@AudioPlaybackService,
                    _playbackState.value,
                    mediaSession,
                    activeTrackArtworkBitmap ?: defaultCrownBitmap
                )
                return MediaNotification(NOTIFICATION_ID, notification)
            }

            override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean {
                when (action) {
                    ACTION_SHUFFLE -> toggleShuffle()
                    ACTION_REPEAT -> cycleRepeatMode()
                    ACTION_CLOSE -> closeAndStopPlayback()
                    else -> return false
                }
                return true
            }
        })
        ioScope.launch {
            runCatching { PlaybackNotificationHelper.createNotificationChannel(this@AudioPlaybackService) }
            val decoded = runCatching {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = 2
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeResource(resources, R.drawable.royal_yt_logo, opts)
            }.getOrNull() ?: renderVectorToBitmap(R.drawable.ic_notif_play, 192, 192)
            if (decoded != null) {
                defaultCrownBitmap = decoded
                if (activeTrackArtworkBitmap == null) {
                    activeTrackArtworkBitmap = decoded
                }
            }
        }
        mainHandler.post {
            initExoPlayerEngine()
            initMediaSession()
            runCatching { audioManager?.registerAudioDeviceCallback(audioDeviceCallback, mainHandler) }
            registerNoisyAudioReceiver()
            registerCallAndMicMonitors()
            registerScreenStateReceiver()
            observeNetworkChangesForPlayback()
            startProgressTicker()
        }
    }

    private fun initExoPlayerEngine() {
        if (exoPlayer != null) return
        val ts = trackSelector ?: DefaultTrackSelector(this).also { trackSelector = it }
        exoPlayer = ExoPlayerFactory.createPlayer(this, ts).apply {
            addListener(exoPlayerListener)
            skipSilenceEnabled = _playbackState.value.skipSilenceEnabled
            attachedVideoSurfaceView?.let { setVideoSurfaceView(it) }
        }
    }

    private fun initMediaSession() {
        val player = exoPlayer ?: return
        val wrapper = object : ForwardingPlayer(player) {
            override fun getAvailableCommands(): Player.Commands =
                super.getAvailableCommands().buildUpon().addAll(
                    Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP,
                    Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD,
                    Player.COMMAND_SET_SHUFFLE_MODE, Player.COMMAND_SET_REPEAT_MODE,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_METADATA, Player.COMMAND_GET_TIMELINE
                ).build()
            override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
            override fun play() = resumePlayback()
            override fun pause() = pausePlayback(byUser = true)
            override fun stop() = closeAndStopPlayback()
            override fun seekToNext() = skipToNext()
            override fun seekToNextMediaItem() = skipToNext()
            override fun seekToPrevious() = skipToPrevious()
            override fun seekToPreviousMediaItem() = skipToPrevious()
            override fun seekBack() = rewind10Seconds()
            override fun seekForward() = fastForward10Seconds()
            override fun getSeekBackIncrement(): Long = 10_000L
            override fun getSeekForwardIncrement(): Long = 10_000L
            override fun seekTo(positionMs: Long) = this@AudioPlaybackService.seekTo(positionMs)
            override fun seekTo(mediaItemIndex: Int, positionMs: Long) = this@AudioPlaybackService.seekTo(positionMs)
            override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled != _playbackState.value.isShuffleEnabled) toggleShuffle()
            }
            override fun getShuffleModeEnabled(): Boolean = _playbackState.value.isShuffleEnabled
            override fun setRepeatMode(repeatMode: Int) = cycleRepeatMode()
            override fun getRepeatMode(): Int = when (_playbackState.value.repeatMode) {
                RepeatMode.OFF -> Player.REPEAT_MODE_OFF
                RepeatMode.ALL -> Player.REPEAT_MODE_ALL
                RepeatMode.ONE -> Player.REPEAT_MODE_ONE
            }
            override fun getDuration(): Long {
                val real = super.getDuration()
                if (real > 0L && real != C.TIME_UNSET) return real
                val stateDur = _playbackState.value.durationMs
                return if (stateDur > 1L) stateDur else C.TIME_UNSET
            }
            override fun getMediaMetadata(): MediaMetadata =
                if (currentMedia3Metadata != MediaMetadata.EMPTY) currentMedia3Metadata else super.getMediaMetadata()
            override fun getPlaylistMetadata(): MediaMetadata =
                if (currentMedia3Metadata != MediaMetadata.EMPTY) currentMedia3Metadata else super.getPlaylistMetadata()
            override fun getCurrentMediaItem(): MediaItem? {
                val base = super.getCurrentMediaItem()
                return if (base != null && currentMedia3Metadata != MediaMetadata.EMPTY) {
                    base.buildUpon().setMediaMetadata(currentMedia3Metadata).build()
                } else base
            }
        }
        forwardingSessionPlayer = wrapper
        val pendingIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val shuffleCmd = SessionCommand(ACTION_SHUFFLE, Bundle.EMPTY)
        val repeatCmd = SessionCommand(ACTION_REPEAT, Bundle.EMPTY)
        val closeCmd = SessionCommand(ACTION_CLOSE, Bundle.EMPTY)
        media3Session = MediaSession.Builder(this, wrapper)
            .setId("RoyalYTMusicSession")
            .setSessionActivity(pendingIntent)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                    val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(shuffleCmd).add(repeatCmd).add(closeCmd).build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(cmds)
                        .setAvailablePlayerCommands(wrapper.availableCommands)
                        .build()
                }
                override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                    when (customCommand.customAction) {
                        ACTION_SHUFFLE -> toggleShuffle()
                        ACTION_REPEAT -> cycleRepeatMode()
                        ACTION_CLOSE -> closeAndStopPlayback()
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                override fun onMediaButtonEvent(session: MediaSession, controllerInfo: MediaSession.ControllerInfo, intent: Intent): Boolean {
                    val event = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (event != null && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        when (event.keyCode) {
                            KeyEvent.KEYCODE_HEADSETHOOK,
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                handleHeadsetMultiTap()
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                skipToNext(); return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                skipToPrevious(); return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                resumePlayback(); return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                pausePlayback(byUser = true); return true
                            }
                        }
                    }
                    return super.onMediaButtonEvent(session, controllerInfo, intent)
                }
            })
            .build()
            .also {
                addSession(it)
                it.setCustomLayout(PlaybackNotificationHelper.buildCustomLayoutButtons(_playbackState.value))
            }
    }

    override fun onBind(intent: Intent?): IBinder {
        val action = intent?.action
        if (action == SERVICE_INTERFACE || action == "android.media.browse.MediaBrowserService") {
            return super.onBind(intent) ?: binder
        }
        return binder
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = media3Session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == Intent.ACTION_MEDIA_BUTTON) super.onStartCommand(intent, flags, startId)
        when (action) {
            ACTION_PLAY -> resumePlayback()
            ACTION_PAUSE -> pausePlayback(byUser = true)
            ACTION_TOGGLE -> togglePlayPause()
            ACTION_NEXT -> skipToNext()
            ACTION_PREV -> skipToPrevious()
            ACTION_REWIND_10 -> rewind10Seconds()
            ACTION_FAST_FORWARD_10 -> fastForward10Seconds()
            ACTION_SHUFFLE -> toggleShuffle()
            ACTION_REPEAT -> cycleRepeatMode()
            ACTION_OPEN_POPUP -> handleOpenPopupNotificationAction()
            ACTION_CLOSE, ACTION_STOP -> closeAndStopPlayback()
        }
        if (_playbackState.value.currentTrack != null && !isPausedByUser) {
            promoteToForegroundNotification()
        } else if (_playbackState.value.currentTrack != null && action != null) {
            updateNotificationOnly()
        } else if (action != null && action != ACTION_CLOSE && action != ACTION_STOP) {
            runCatching {
                val n = PlaybackNotificationHelper.buildMediaNotification(this, _playbackState.value, media3Session, activeTrackArtworkBitmap ?: defaultCrownBitmap)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                else startForeground(NOTIFICATION_ID, n)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
                else @Suppress("DEPRECATION") stopForeground(true)
            }
            stopSelfResult(startId)
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stoppedByTaskSwipe = true
        PermissionGateHelper.clearBackgroundPlaybackKillMarkers(this)
        val activeState = _playbackState.value
        val curPos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: activeState.currentPositionMs
        activeState.currentTrack?.let { maybePersistSessionSnapshot(it, curPos, force = true) }
        if (!activeState.isPlaying) {
            releaseHardwareLocks()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    fun playTrack(track: TrackEntity, newQueue: List<TrackEntity> = emptyList(), initialResumePositionMs: Long = 0L) {
        val prevPos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _playbackState.value.currentPositionMs
        ioScope.launch {
            runCatching { youtubePlaybackTracker.stopAndFlush(prevPos, ended = false) }
        }
        statsAndSponsor.startNewTrackStats(track)
        if (track.youtubeVideoId.isNotBlank()) {
            synchronized(playedSessionVideoIds) {
                playedSessionVideoIds.add(track.youtubeVideoId)
                if (playedSessionVideoIds.size > 500) playedSessionVideoIds.iterator().let { if (it.hasNext()) { it.next(); it.remove() } }
            }
        }
        isPausedByUser = false
        pausedDueToAudioDisconnect = false
        waitingForNetworkRecovery = false
        crossfadeTriggeredForTrackId = null
        playLoadJob?.cancel()
        proactiveAutoplayExpansionJob?.cancel()
        streamRecoveryJob?.cancel()
        streamExpiryRenewalJob?.cancel()
        isUserScrubbing = false
        seekLockUntilElapsedMs = 0L
        pendingSeekTargetMs = -1L
        streamRecoveryAttemptCount = 0
        acquireHardwareLocks()
        hasRecordedCurrentTrackPlay = true
        ioScope.launch {
            runCatching { onTrackPlayedCallback?.invoke(track) }
        }
        if (!pendingFadeInOnNextStart) restoreActivePlayerVolume()
        runCatching { exoPlayer?.apply { playWhenReady = false; pause(); stop(); clearMediaItems() } }

        val updatedQueue = (if (newQueue.isNotEmpty()) newQueue
        else if (_playbackState.value.queue.any { it.id == track.id }) _playbackState.value.queue
        else _playbackState.value.queue + track).distinctBy { it.youtubeVideoId.ifBlank { it.id } }

        val isExplicitLive = track.category.equals("LIVE", ignoreCase = true) || track.category.equals("Live 24/7", ignoreCase = true)
        val isLocalTrack = (track.isDownloaded || track.isLocal) && !track.localFilePath.isNullOrBlank()
        val isVideoAsset = track.category.equals("Movies", ignoreCase = true) ||
            (isLocalTrack && (track.downloadedMediaType.equals("MP4", ignoreCase = true) || track.downloadedMimeType.startsWith("video/", ignoreCase = true)))
        val wantsNativeVideo = preferVideoStream || isVideoAsset
        val startPosMs = initialResumePositionMs.coerceAtLeast(0L)

        firstFrameWatchdogJob?.cancel()
        h264FallbackAttemptedForTrackId = null
        runCatching {
            trackSelector?.let { ts ->
                ts.setParameters(ts.buildUponParameters().setPreferredVideoMimeType(null))
            }
        }
        _playbackState.update {
            it.copy(
                currentTrack = track,
                queue = updatedQueue,
                isPlaying = false,
                isBuffering = true,
                isPausedByUser = false,
                hasStreamError = false,
                streamErrorMessage = null,
                isLiveStream = isExplicitLive,
                isNativeVideoStream = wantsNativeVideo,
                hasRenderedFirstFrame = false,
                abLoopStartMs = null,
                abLoopEndMs = null,
                currentPositionMs = startPosMs,
                durationMs = if (isExplicitLive) 3_600_000L else (track.durationSec * 1000L).coerceAtLeast(1000L),
                activeEngine = ActivePlaybackEngine.ENGINE_A_NATIVE,
                activeSourceLabel = when {
                    track.isLocal -> "Device Media"
                    isLocalTrack -> "Offline Storage • ${track.bitrateKbps} kbps"
                    wantsNativeVideo -> "Native Video"
                    isExplicitLive -> "Live Stream"
                    else -> "Native Audio"
                },
                sponsorSkipBanner = null
            )
        }
        // SN2: Proactively expand infinite queue when within the last 2–3 tracks
        val activeIdx = updatedQueue.indexOfFirst { it.id == track.id }
        if (_playbackState.value.isAutoplayRadioEnabled &&
            !track.isLocal &&
            activeIdx >= 0 &&
            updatedQueue.size - 1 - activeIdx <= 2
        ) {
            proactivelyAppendRadioQueueTracks(track)
        }
        ioScope.launch {
            runCatching { maybePersistSessionSnapshot(track, startPosMs, force = true) }
        }
        loadSponsorSegmentsForTrack(track)
        activeTrackArtworkBitmap = defaultCrownBitmap
        updateMediaSessionMetadata(track)
        updateMediaSessionCustomLayout()
        promoteToForegroundNotification()
        fetchAndApplyLockScreenArtwork(track)
        triggerNextTrackPrefetch(track)

        playLoadJob = serviceScope.launch { attemptEngineANativePlayback(track, startPosMs) }
    }

    fun prepareRestoredTrack(track: TrackEntity, newQueue: List<TrackEntity> = emptyList(), positionMs: Long = 0L, preferVideo: Boolean = false) = runOnMain {
        if (_playbackState.value.currentTrack != null) return@runOnMain
        isPausedByUser = true
        pausedDueToAudioDisconnect = false
        waitingForNetworkRecovery = false
        preferVideoStream = preferVideo
        activeSourceUrl = null
        activeStreamExpireEpochSec = null
        val restoredQueue = (if (newQueue.isNotEmpty()) newQueue else listOf(track)).distinctBy { it.youtubeVideoId.ifBlank { it.id } }
        val safePos = positionMs.coerceAtLeast(0L)
        val estDur = (track.durationSec * 1000L).coerceAtLeast(safePos + 1000L).coerceAtLeast(1000L)
        val isLocalTrack = (track.isDownloaded || track.isLocal) && !track.localFilePath.isNullOrBlank()
        _playbackState.update {
            it.copy(
                currentTrack = track, queue = restoredQueue, isPlaying = false, isBuffering = false, isPausedByUser = true,
                hasStreamError = false, streamErrorMessage = null, currentPositionMs = safePos, durationMs = estDur,
                isNativeVideoStream = preferVideo,
                activeSourceLabel = if (isLocalTrack) "Restored • Offline ${track.downloadedMediaType}" else "Restored • Tap Play to resume"
            )
        }
        activeTrackArtworkBitmap = defaultCrownBitmap
        updateMediaSessionMetadata(track)
        updateMediaSessionCustomLayout()
        fetchAndApplyLockScreenArtwork(track)
        MusicPlayerWidgetProvider.updateAllWidgets(this, _playbackState.value, activeTrackArtworkBitmap)
    }

    fun closeAndStopPlayback() {
        PermissionGateHelper.clearBackgroundPlaybackKillMarkers(this)
        val stopPos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _playbackState.value.currentPositionMs
        youtubePlaybackTracker.stopAndFlush(stopPos, ended = false)
        statsAndSponsor.clearAll()
        isPausedByUser = true
        pausedDueToAudioDisconnect = false
        waitingForNetworkRecovery = false
        playLoadJob?.cancel(); streamRecoveryJob?.cancel(); streamExpiryRenewalJob?.cancel()
        artworkFetchJob?.cancel(); sleepTimerJob?.cancel(); crossfadeFadeInJob?.cancel(); firstFrameWatchdogJob?.cancel()
        h264FallbackAttemptedForTrackId = null
        restoreActivePlayerVolume()
        runCatching { exoPlayer?.apply { playWhenReady = false; pause(); stop(); clearMediaItems() } }
        activeSourceUrl = null
        activeStreamExpireEpochSec = null
        currentMedia3Metadata = MediaMetadata.EMPTY
        streamRecoveryAttemptCount = 0
        hasRecordedCurrentTrackPlay = false
        releaseHardwareLocks()
        _playbackState.update {
            it.copy(
                currentTrack = null, queue = emptyList(), isPlaying = false, isBuffering = false, isPausedByUser = true,
                hasStreamError = false, streamErrorMessage = null, currentPositionMs = 0L, durationMs = 1L,
                activeSourceLabel = "Stopped", sleepTimerOption = SleepTimerOption.OFF, sleepTimerRemainingSec = null,
                sleepTimerCustomMinutes = null, sponsorSkipBanner = null, hasRenderedFirstFrame = false
            )
        }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching { (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(NOTIFICATION_ID) }
        MusicPlayerWidgetProvider.updateAllWidgets(this, _playbackState.value, null)
        onPlayerClosedCallback?.invoke()
    }

    private suspend fun attemptEngineANativePlayback(
        track: TrackEntity,
        resumePositionMs: Long,
        allowWhenPaused: Boolean = false,
        bypassCache: Boolean = false
    ) {
        val isLocalMp4 = (track.isDownloaded || track.isLocal) && track.downloadedMediaType.equals("MP4", ignoreCase = true)
        val slowNetworkAutoAudioOnly = !isLocalMp4 &&
            !track.category.equals("Movies", ignoreCase = true) &&
            com.royalyt.music.data.local.ActiveQualityPolicyHolder.shouldPreferAudioOnlyOnSlowNetworkNow()
        val wantsVideo = (preferVideoStream && !slowNetworkAutoAudioOnly) ||
            track.category.equals("Movies", ignoreCase = true) ||
            isLocalMp4
        val resolveStartMs = System.currentTimeMillis()
        val resolved = runCatching {
            withTimeoutOrNull(38_000L) {
                if (wantsVideo && videoSourceResolver != null) videoSourceResolver?.invoke(track) ?: audioSourceResolver?.invoke(track)
                else audioSourceResolver?.invoke(track)
            }
        }.getOrElse { if (it is CancellationException) throw it else null }

        if ((!allowWhenPaused && isPausedByUser) || _playbackState.value.currentTrack?.id != track.id) return
        if (resolved != null && resolved.url.isNotBlank()) {
            startExoPlayerWithSource(track, resolved, resumePositionMs, allowWhenPaused, bypassCache)
            return
        }

        val elapsed = System.currentTimeMillis() - resolveStartMs
        val latestFailed = AppDiagnosticLogger.getLatestAttemptForVideo(track.youtubeVideoId)?.let { !it.succeeded && (System.currentTimeMillis() - it.timestampMs) < 12_000L } == true
        if (!bypassCache && !latestFailed && elapsed < 25_000L) {
            ExoPlayerFactory.evictStreamCacheForVideoId(track.youtubeVideoId.ifBlank { track.id })
            val refreshed = runCatching {
                withTimeoutOrNull(32_000L) {
                    if (wantsVideo && videoSourceRefreshResolver != null) videoSourceRefreshResolver?.invoke(track) ?: audioSourceRefreshResolver?.invoke(track)
                    else audioSourceRefreshResolver?.invoke(track)
                }
            }.getOrElse { if (it is CancellationException) throw it else null }
            if ((!allowWhenPaused && isPausedByUser) || _playbackState.value.currentTrack?.id != track.id) return
            if (refreshed != null && refreshed.url.isNotBlank()) {
                startExoPlayerWithSource(track, refreshed, resumePositionMs, allowWhenPaused, bypassCache = true)
                return
            }
        }
        markStreamLoadError(track, streamDiagnosticProvider?.invoke())
    }

    private fun startExoPlayerWithSource(
        track: TrackEntity,
        resolvedStream: ResolvedAudioStream,
        resumePositionMs: Long = 0L,
        allowWhenPaused: Boolean = false,
        bypassCache: Boolean = false
    ) {
        if (!allowWhenPaused && isPausedByUser) return
        try {
            acquireHardwareLocks()
            initExoPlayerEngine()
            val player = exoPlayer ?: return
            val sourcePath = resolvedStream.streamUrl
            activeSourceUrl = sourcePath
            val isContentUri = sourcePath.startsWith("content://", ignoreCase = true)
            val isLocalFile = !isContentUri && (sourcePath.startsWith("/") || sourcePath.startsWith("file://", ignoreCase = true) ||
                (resolvedStream.isLocalFile && !sourcePath.startsWith("http", ignoreCase = true)))
            val isLocal = resolvedStream.isLocalFile || isContentUri || isLocalFile
            val cleanVideoId = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
            youtubePlaybackTracker.prepareSession(cleanVideoId, (track.durationSec * 1000L).coerceAtLeast(0L), isLocal, sourcePath, resolvedStream.playbackTracking)

            val localFile = if (isLocalFile) File(sourcePath.removePrefix("file://")) else null
            val uri = if (localFile != null) Uri.fromFile(localFile) else Uri.parse(sourcePath)
            val isVideoTrack = resolvedStream.mimeType.startsWith("video/", ignoreCase = true) ||
                sourcePath.contains("mime=video", ignoreCase = true) ||
                (isLocal && track.downloadedMediaType.equals("MP4", ignoreCase = true))
            val sniffedMime = if (localFile != null && localFile.exists()) {
                ExoPlayerFactory.sniffLocalContainerMimeType(localFile, isVideoTrack)
                    ?: track.downloadedMimeType.takeIf { it.startsWith("audio/") || it.startsWith("video/") }
                    ?: resolvedStream.mimeType.takeIf { it.startsWith("audio/") || it.startsWith("video/") }
            } else {
                resolvedStream.mimeType.takeIf { it.startsWith("audio/") || it.startsWith("video/") }
                    ?: track.downloadedMimeType.takeIf { it.startsWith("audio/") || it.startsWith("video/") }
            }

            val mediaSource = ExoPlayerFactory.buildPerStreamMediaSource(
                this, track, resolvedStream, uri, sniffedMime, isLocal, _playbackState.value.isLiveStream, bypassCache
            )
            _playbackState.update { it.copy(activeEngine = ActivePlaybackEngine.ENGINE_A_NATIVE, isNativeVideoStream = isVideoTrack) }
            if (isVideoTrack && isAppInForegroundFlag && isScreenInteractive && !_playbackState.value.isBackgroundVideoDecodingPaused) {
                runCatching {
                    trackSelector?.let { ts ->
                        ts.parameters = ts.buildUponParameters()
                            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                            .build()
                    }
                }
            }
            attachedVideoSurfaceView?.let { sv ->
                if (isVideoTrack && !_playbackState.value.isBackgroundVideoDecodingPaused) {
                    player.setVideoSurfaceView(sv)
                } else {
                    runCatching { player.clearVideoSurfaceView(sv) }
                }
            }
            player.skipSilenceEnabled = _playbackState.value.skipSilenceEnabled
            player.playbackParameters = PlaybackParameters(
                _playbackState.value.playbackSpeed,
                _playbackState.value.playbackPitch
            )
            if (resumePositionMs > 0L) player.setMediaSource(mediaSource, resumePositionMs) else player.setMediaSource(mediaSource)
            player.prepare()
            applyAllAudioEffectsNow()
            player.playWhenReady = !isPausedByUser
            if (!isPausedByUser) player.play()

            if (!isLocal) {
                activeStreamExpireEpochSec = YouTubeInnerTubeExtractor.extractExpireEpochSeconds(resolvedStream.streamUrl)
                scheduleProactiveStreamExpiryRenewal(track, resolvedStream)
            } else {
                activeStreamExpireEpochSec = null
                streamExpiryRenewalJob?.cancel()
            }
        } catch (e: Exception) {
            markStreamLoadError(track, e.javaClass.simpleName)
        }
    }

    private fun scheduleProactiveStreamExpiryRenewal(track: TrackEntity, resolvedStream: ResolvedAudioStream) {
        streamExpiryRenewalJob?.cancel()
        val expireSec = YouTubeInnerTubeExtractor.extractExpireEpochSeconds(resolvedStream.streamUrl) ?: return
        val renewDelayMs = ((expireSec - (System.currentTimeMillis() / 1000L) - 60L).coerceAtLeast(15L)) * 1000L
        streamExpiryRenewalJob = serviceScope.launch {
            delay(renewDelayMs)
            val current = _playbackState.value.currentTrack ?: return@launch
            if (current.id != track.id) return@launch
            val wantsVideo = _playbackState.value.isNativeVideoStream || preferVideoStream
            val fresh = runCatching {
                withTimeoutOrNull(20_000L) {
                    if (wantsVideo && videoSourceRefreshResolver != null) videoSourceRefreshResolver?.invoke(current) ?: audioSourceRefreshResolver?.invoke(current)
                    else audioSourceRefreshResolver?.invoke(current)
                }
            }.getOrElse { if (it is CancellationException) throw it else null } ?: return@launch
            if (fresh.url.isBlank() || _playbackState.value.currentTrack?.id != track.id || isPausedByUser) return@launch
            val resumePos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _playbackState.value.currentPositionMs.coerceAtLeast(0L)
            startExoPlayerWithSource(current, fresh, resumePos, bypassCache = true)
        }
    }

    private fun handleSelfHealingStreamError(track: TrackEntity, savedPositionMs: Long) {
        if (isPausedByUser) return
        val isLive = track.category.equals("Live 24/7", ignoreCase = true) || track.durationSec <= 0
        val resumePos = if (isLive) 0L else savedPositionMs
        ExoPlayerFactory.evictStreamCacheForVideoId(track.youtubeVideoId.ifBlank { track.id })

        val localPath = track.localFilePath
        if ((track.isDownloaded || track.isLocal) && !localPath.isNullOrBlank() && activeSourceUrl != localPath) {
            val offlineSize = LocalMediaDownloadEngine.getOfflineMediaSizeBytes(this, localPath)
            if (offlineSize > 4096L) {
                startExoPlayerWithSource(
                    track,
                    ResolvedAudioStream(
                        streamUrl = localPath,
                        userAgent = YouTubeInnerTubeExtractor.DEFAULT_STREAM_USER_AGENT,
                        clientName = "OfflineStorage",
                        mimeType = track.downloadedMimeType.ifBlank { if (track.downloadedMediaType.equals("MP4", true)) "video/mp4" else "audio/mp4" },
                        contentLength = offlineSize,
                        isLocalFile = true
                    ),
                    resumePos
                )
                return
            }
        }
        if (networkMonitor?.isCurrentlyOnline() == false && !track.isDownloaded && !track.isLocal) {
            waitingForNetworkRecovery = true
            networkRecoveryPositionMs = resumePos
            _playbackState.update { it.copy(isPlaying = false, isBuffering = true, hasStreamError = false, streamErrorMessage = null, currentPositionMs = resumePos, activeSourceLabel = "Waiting for network…") }
            updateNotificationOnly()
            return
        }
        if (streamRecoveryAttemptCount < MAX_STREAM_RECOVERY_ATTEMPTS) {
            streamRecoveryAttemptCount++
            val attempt = streamRecoveryAttemptCount
            // SN28: Safe video degradation — step down HD -> 360p on retry 2, then Audio-only on final retry
            val currentlyVideo = preferVideoStream || _playbackState.value.isNativeVideoStream || track.category.equals("Movies", ignoreCase = true)
            if (currentlyVideo && attempt == 2) {
                setVideoQualityLabel("360p", reloadIfVideoActive = false)
            } else if (currentlyVideo && attempt >= MAX_STREAM_RECOVERY_ATTEMPTS) {
                preferVideoStream = false
            }
            val wantsVideo = preferVideoStream || track.category.equals("Movies", ignoreCase = true)
            _playbackState.update {
                it.copy(
                    isBuffering = true,
                    currentPositionMs = resumePos,
                    activeSourceLabel = when {
                        currentlyVideo && !wantsVideo -> "Fallback to Audio stream…"
                        currentlyVideo && attempt == 2 -> "Stepping down to 360p…"
                        else -> "Refreshing stream…"
                    }
                )
            }
            updateNotificationOnly()
            streamRecoveryJob?.cancel()
            streamRecoveryJob = serviceScope.launch {
                delay(250L * attempt)
                if (isPausedByUser || _playbackState.value.currentTrack?.id != track.id) return@launch
                val fresh = runCatching {
                    withTimeoutOrNull(20_000L) {
                        if (wantsVideo && videoSourceRefreshResolver != null) videoSourceRefreshResolver?.invoke(track) ?: audioSourceRefreshResolver?.invoke(track)
                        else audioSourceRefreshResolver?.invoke(track)
                    }
                }.getOrElse { if (it is CancellationException) throw it else null }
                if (isPausedByUser || _playbackState.value.currentTrack?.id != track.id) return@launch
                if (fresh != null && fresh.url.isNotBlank()) startExoPlayerWithSource(track, fresh, resumePos, bypassCache = true)
                else markStreamLoadError(track, streamDiagnosticProvider?.invoke())
            }
            return
        }
        markStreamLoadError(track, streamDiagnosticProvider?.invoke())
    }

    private fun markStreamLoadError(track: TrackEntity, diagnosticReason: String? = null) {
        val attemptReason = AppDiagnosticLogger.getLatestAttemptForVideo(track.youtubeVideoId)?.takeIf { !it.succeeded }?.toShortBannerReason()
        val cleanReason = attemptReason?.takeIf { it.isNotBlank() } ?: diagnosticReason?.takeIf { it.isNotBlank() && !it.startsWith("OK") }
        consecutiveTrackFailureCount++
        AppDiagnosticLogger.logError("Playback", "Track '${track.title}' failed (${cleanReason ?: "stream error"})")
        val queue = _playbackState.value.queue
        if (consecutiveTrackFailureCount < MAX_CONSECUTIVE_TRACK_FAILURES && queue.size > 1 && !isPausedByUser) {
            onStreamErrorCallback?.invoke("This track is unavailable • Skipping…")
            skipToNext()
            return
        }
        val msg = if (cleanReason != null) "Playback failed: $cleanReason" else "Unable to load stream — Tap Retry"
        runCatching { exoPlayer?.apply { playWhenReady = false; stop() } }
        _playbackState.update { it.copy(isPlaying = false, isBuffering = false, hasStreamError = true, streamErrorMessage = msg, activeSourceLabel = msg) }
        updateNotificationOnly()
        releaseHardwareLocks()
        onStreamErrorCallback?.invoke("$msg (${track.title})")
    }

    fun retryCurrentTrackStream() {
        val current = _playbackState.value.currentTrack ?: return
        isPausedByUser = false
        streamRecoveryAttemptCount = 0
        playLoadJob?.cancel(); streamRecoveryJob?.cancel(); streamExpiryRenewalJob?.cancel()
        ExoPlayerFactory.evictStreamCacheForVideoId(current.youtubeVideoId.ifBlank { current.id })
        val savedPos = _playbackState.value.currentPositionMs.coerceAtLeast(0L)
        _playbackState.update { it.copy(isBuffering = true, isPausedByUser = false, hasStreamError = false, streamErrorMessage = null, activeSourceLabel = "Retrying stream…") }
        playLoadJob = serviceScope.launch { attemptEngineANativePlayback(current, savedPos, bypassCache = true) }
    }

    fun togglePlayPause() {
        val state = _playbackState.value
        if (state.currentTrack == null) return
        if (state.hasStreamError) retryCurrentTrackStream()
        else if (state.isPlaying) pausePlayback(byUser = true)
        else resumePlayback()
    }

    fun resumePlayback() {
        val state = _playbackState.value
        val current = state.currentTrack ?: return
        isPausedByUser = false
        pausedDueToAudioDisconnect = false
        waitingForNetworkRecovery = false
        restoreActivePlayerVolume()
        val expireSec = activeStreamExpireEpochSec
        val isRemoteExpired = !current.isDownloaded && !current.isLocal && expireSec != null && (System.currentTimeMillis() / 1000L) >= (expireSec - 45L)
        if (state.hasStreamError || activeSourceUrl == null || isRemoteExpired) {
            retryCurrentTrackStream()
            return
        }
        val player = exoPlayer
        if (player == null || player.playbackState == Player.STATE_IDLE) {
            retryCurrentTrackStream()
            return
        }
        try {
            val inCall = isDeviceInVoiceOrVoipCall()
            if (inCall && !playMusicDuringCallPref) {
                pausedByCallOrTransientFocus = true
                _playbackState.update { it.copy(isPlaying = false, isBuffering = false) }
                return
            }
            if (!(inCall && playMusicDuringCallPref)) {
                val granted = requestStrictAudioFocus()
                if (!granted && pauseOnOtherAppAudioPref) {
                    return
                }
            } else if (playDuringCallAutoStop5MinPref) {
                armCallForcePlayAutoStopTimer()
            }
            pausedByCallOrTransientFocus = false
            acquireHardwareLocks()
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
            player.skipSilenceEnabled = state.skipSilenceEnabled
            player.playbackParameters = PlaybackParameters(state.playbackSpeed, state.playbackPitch)
            player.playWhenReady = true
            player.play()
            _playbackState.update { it.copy(isPlaying = true, isBuffering = false, isPausedByUser = false, hasStreamError = false, streamErrorMessage = null, currentPositionMs = player.currentPosition.coerceAtLeast(0L)) }
            promoteToForegroundNotification()
        } catch (_: Exception) {
            retryCurrentTrackStream()
        }
    }

    fun pausePlayback(byUser: Boolean = true) {
        statsAndSponsor.flushListeningSeconds()
        if (byUser) {
            isPausedByUser = true
            pausedByCallOrTransientFocus = false
            waitingForNetworkRecovery = false
            playLoadJob?.cancel(); streamRecoveryJob?.cancel()
            callAutoStopJob?.cancel()
            abandonStrictAudioFocus()
        }
        runCatching {
            exoPlayer?.apply { playWhenReady = false; pause() }
            val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _playbackState.value.currentPositionMs
            val activeTrack = _playbackState.value.currentTrack
            ioScope.launch {
                runCatching { PermissionGateHelper.clearBackgroundPlaybackKillMarkers(this@AudioPlaybackService) }
                runCatching { youtubePlaybackTracker.onPlaybackPaused(pos) }
                activeTrack?.let { maybePersistSessionSnapshot(it, pos, force = true) }
            }
            _playbackState.update { it.copy(isPlaying = false, isBuffering = false, isPausedByUser = isPausedByUser, currentPositionMs = pos) }
            if (activeTrack != null) updateNotificationOnly()
            releaseHardwareLocks()
        }
    }

    fun seekTo(positionMs: Long) = runOnMain {
        val state = _playbackState.value
        if (state.isLiveStream) { isUserScrubbing = false; return@runOnMain }
        val player = exoPlayer
        val dur = resolveEffectiveDurationMs(state, player)
        val target = positionMs.coerceIn(0L, dur)
        pendingSeekTargetMs = target
        seekLockUntilElapsedMs = SystemClock.elapsedRealtime() + 2_400L
        isUserScrubbing = false
        if (player != null) {
            val oldPos = player.currentPosition.coerceAtLeast(0L)
            if (player.playbackState == Player.STATE_ENDED && !isPausedByUser) player.playWhenReady = true
            player.seekTo(target)
            youtubePlaybackTracker.onSeek(oldPos, target)
        }
        _playbackState.update { it.copy(currentPositionMs = target, durationMs = dur) }
        state.currentTrack?.let { maybePersistSessionSnapshot(it, target, force = true) }
        if (state.currentTrack != null) updateNotificationOnly()
    }

    fun seekByDelta(deltaMs: Long) = runOnMain {
        val state = _playbackState.value
        if (state.currentTrack == null || state.isLiveStream) return@runOnMain
        val basePos = resolveSeekBasePositionMs(state, exoPlayer)
        val maxDur = resolveEffectiveDurationMs(state, exoPlayer)
        seekTo((basePos + deltaMs).coerceIn(0L, maxDur))
    }

    fun rewind10Seconds() = seekByDelta(-10_000L)
    fun fastForward10Seconds() = seekByDelta(10_000L)

    fun setUserScrubbing(scrubbing: Boolean) {
        isUserScrubbing = scrubbing
        if (scrubbing) seekLockUntilElapsedMs = SystemClock.elapsedRealtime() + 4_000L
    }

    fun skipToNext() = runOnMain {
        val state = _playbackState.value
        val queue = state.queue.distinctBy { it.youtubeVideoId.ifBlank { it.id } }
        if (queue.isEmpty()) return@runOnMain
        val current = state.currentTrack
        val playedSnapshot = getPlayedSessionVideoIds()
        val nextTrack = if (state.isShuffleEnabled && queue.size > 1) {
            val unplayed = queue.filter { it.id != current?.id && it.youtubeVideoId !in playedSnapshot }
            if (unplayed.isNotEmpty()) unplayed.random()
            else if (state.isAutoplayRadioEnabled && current != null) { triggerAutoplayRadioExpansion(current); return@runOnMain }
            else {
                synchronized(playedSessionVideoIds) {
                    playedSessionVideoIds.clear()
                    current?.youtubeVideoId?.takeIf { it.isNotBlank() }?.let { playedSessionVideoIds.add(it) }
                }
                queue.filter { it.id != current?.id }.randomOrNull() ?: queue.first()
            }
        } else {
            val idx = queue.indexOfFirst { it.id == current?.id }
            val immediateNext = if (idx in 0 until queue.lastIndex) queue[idx + 1].takeIf { it.id != current?.id } else null
            val nextAnyUnplayed = if (immediateNext == null) queue.firstOrNull { it.id != current?.id && it.youtubeVideoId !in playedSnapshot } else null
            when {
                immediateNext != null -> immediateNext
                nextAnyUnplayed != null -> nextAnyUnplayed
                state.isAutoplayRadioEnabled && current != null -> { triggerAutoplayRadioExpansion(current); return@runOnMain }
                else -> queue.firstOrNull { it.id != current?.id } ?: queue.first()
            }
        }
        playTrack(nextTrack, queue)
    }

    fun skipToPrevious() = runOnMain {
        val state = _playbackState.value
        if (resolveSeekBasePositionMs(state, exoPlayer) > 4000L) { seekTo(0L); return@runOnMain }
        val queue = state.queue.distinctBy { it.youtubeVideoId.ifBlank { it.id } }
        if (queue.isEmpty()) return@runOnMain
        if (queue.size == 1) { seekTo(0L); return@runOnMain }
        val idx = queue.indexOfFirst { it.id == state.currentTrack?.id }
        playTrack(if (idx <= 0) queue.last() else queue[idx - 1], queue)
    }

    private fun triggerAutoplayRadioExpansion(currentTrack: TrackEntity) {
        proactiveAutoplayExpansionJob?.cancel()
        proactiveAutoplayExpansionJob = serviceScope.launch {
            val queue = _playbackState.value.queue
            val recommendations = runCatching { onFetchAutoplayRadioTracks?.invoke(currentTrack) ?: emptyList() }.getOrDefault(emptyList())
            if (isPausedByUser) return@launch
            if (recommendations.isNotEmpty()) {
                val existingIds = queue.map { it.youtubeVideoId }.toSet()
                val fresh = recommendations.filter { it.id != currentTrack.id && it.youtubeVideoId.isNotBlank() && it.youtubeVideoId !in existingIds }
                val expanded = (queue + fresh).distinctBy { it.youtubeVideoId }
                val nextToPlay = fresh.firstOrNull() ?: recommendations.firstOrNull { it.id != currentTrack.id } ?: currentTrack
                playTrack(nextToPlay, expanded)
            } else if (queue.size > 1) {
                val idx = queue.indexOfFirst { it.id == currentTrack.id }
                playTrack(if (idx in 0 until queue.lastIndex) queue[idx + 1] else queue.first(), queue)
            } else if (_playbackState.value.repeatMode == RepeatMode.ALL && queue.isNotEmpty()) {
                playTrack(queue.first(), queue)
            } else {
                isPausedByUser = true
                _playbackState.update { it.copy(isPlaying = false, isPausedByUser = true, currentPositionMs = 0L) }
                updateNotificationOnly(); releaseHardwareLocks()
            }
        }
    }

    private fun proactivelyAppendRadioQueueTracks(seedTrack: TrackEntity) {
        proactiveAutoplayExpansionJob?.cancel()
        proactiveAutoplayExpansionJob = ioScope.launch {
            val recommendations = runCatching {
                onFetchAutoplayRadioTracks?.invoke(seedTrack) ?: emptyList()
            }.getOrDefault(emptyList())
            if (recommendations.isEmpty()) return@launch
            _playbackState.update { st ->
                val seen = st.queue.mapTo(HashSet()) {
                    it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id }
                }
                val fresh = recommendations.filter { cand ->
                    val clean = cand.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { cand.id }
                    clean.isNotEmpty() && seen.add(clean)
                }
                if (fresh.isEmpty()) st else st.copy(queue = st.queue + fresh)
            }
        }
    }

    private fun handleTrackCompletion() {
        if (isPausedByUser) return
        val state = _playbackState.value
        if (state.sleepTimerOption == SleepTimerOption.END_OF_TRACK) {
            isPausedByUser = true
            _playbackState.update { it.copy(isPlaying = false, isPausedByUser = true, currentPositionMs = 0L, sleepTimerOption = SleepTimerOption.OFF, sleepTimerRemainingSec = null) }
            updateNotificationOnly(); releaseHardwareLocks(); return
        }
        when (state.repeatMode) {
            RepeatMode.ONE -> state.currentTrack?.let { playTrack(it, state.queue) }
            RepeatMode.ALL -> skipToNext()
            RepeatMode.OFF -> {
                val queue = state.queue
                if (state.isShuffleEnabled && queue.size > 1) { skipToNext(); return }
                val idx = queue.indexOfFirst { it.id == state.currentTrack?.id }
                if (idx != -1 && idx + 1 < queue.size) playTrack(queue[idx + 1], queue)
                else if (state.isAutoplayRadioEnabled && state.currentTrack != null) triggerAutoplayRadioExpansion(state.currentTrack)
                else {
                    isPausedByUser = true
                    _playbackState.update { it.copy(isPlaying = false, isPausedByUser = true, currentPositionMs = 0L) }
                    updateNotificationOnly(); releaseHardwareLocks()
                }
            }
        }
    }

    fun toggleShuffle() {
        _playbackState.update { it.copy(isShuffleEnabled = !it.isShuffleEnabled) }
        updateMediaSessionCustomLayout()
        if (_playbackState.value.currentTrack != null) updateNotificationOnly()
    }

    fun cycleRepeatMode() {
        _playbackState.update { state ->
            val next = when (state.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            state.copy(repeatMode = next)
        }
        updateMediaSessionCustomLayout()
        if (_playbackState.value.currentTrack != null) updateNotificationOnly()
    }

    fun toggleAutoplayRadio() = _playbackState.update { it.copy(isAutoplayRadioEnabled = !it.isAutoplayRadioEnabled) }

    fun addTrackToQueueNext(track: TrackEntity) {
        if (track.youtubeVideoId.isNotBlank()) synchronized(playedSessionVideoIds) { playedSessionVideoIds.remove(track.youtubeVideoId) }
        _playbackState.update { state ->
            val existing = state.queue.filter { it.id != track.id }.toMutableList()
            val idx = existing.indexOfFirst { it.id == state.currentTrack?.id }
            if (idx != -1) existing.add(idx + 1, track) else existing.add(track)
            state.copy(queue = existing)
        }
    }

    fun removeTrackFromQueue(trackId: String) {
        _playbackState.update { state ->
            if (state.currentTrack?.id == trackId) state else state.copy(queue = state.queue.filterNot { it.id == trackId })
        }
    }

    fun moveTrackInQueue(fromIndex: Int, toIndex: Int) {
        _playbackState.update { state -> state.copy(queue = QueueManager.moveItem(state.queue, fromIndex, toIndex)) }
    }

    fun clearUpNextQueue() {
        val current = _playbackState.value.currentTrack
        _playbackState.update { it.copy(queue = if (current != null) listOf(current) else emptyList()) }
    }

    fun syncUpdatedQueueTrack(updatedTrack: TrackEntity) {
        _playbackState.update { state ->
            state.copy(
                currentTrack = if (state.currentTrack?.id == updatedTrack.id) updatedTrack else state.currentTrack,
                queue = state.queue.map { if (it.id == updatedTrack.id) updatedTrack else it }
            )
        }
    }

    fun appendTracksToQueue(newTracks: List<TrackEntity>) {
        if (newTracks.isEmpty()) return
        _playbackState.update { state ->
            val existingIds = state.queue.mapTo(HashSet()) { it.youtubeVideoId }
            state.currentTrack?.youtubeVideoId?.let { existingIds.add(it) }
            val unique = newTracks.filter { it.youtubeVideoId.isNotBlank() && existingIds.add(it.youtubeVideoId) }
            if (unique.isEmpty()) state else state.copy(queue = state.queue + unique)
        }
    }

    fun setPreferVideoStream(preferVideo: Boolean, reloadCurrentIfNeeded: Boolean = false) {
        preferVideoStream = preferVideo
        if (!reloadCurrentIfNeeded) return
        val state = _playbackState.value
        val current = state.currentTrack ?: return
        val isLocalMp4 = (current.isDownloaded || current.isLocal) && current.downloadedMediaType.equals("MP4", ignoreCase = true)
        if (isLocalMp4) {
            attachedVideoSurfaceView?.let { sv ->
                runCatching {
                    if (preferVideo) {
                        exoPlayer?.clearVideoSurfaceView(sv)
                        exoPlayer?.setVideoSurfaceView(sv)
                    } else {
                        exoPlayer?.clearVideoSurfaceView(sv)
                    }
                }
            }
            _playbackState.update { it.copy(isNativeVideoStream = preferVideo, hasRenderedFirstFrame = if (preferVideo) false else it.hasRenderedFirstFrame) }
            applyAllAudioEffectsNow()
            return
        }
        val savedPos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: state.currentPositionMs.coerceAtLeast(0L)
        if (preferVideo != state.isNativeVideoStream) {
            if (!preferVideo) attachedVideoSurfaceView?.let { sv -> runCatching { exoPlayer?.clearVideoSurfaceView(sv) } }
            _playbackState.update { it.copy(isBuffering = true, hasStreamError = false, streamErrorMessage = null, hasRenderedFirstFrame = false) }
            playLoadJob?.cancel()
            playLoadJob = serviceScope.launch { attemptEngineANativePlayback(current, savedPos, allowWhenPaused = true) }
        } else if (preferVideo) {
            attachedVideoSurfaceView?.let { sv ->
                runCatching {
                    exoPlayer?.clearVideoSurfaceView(sv)
                    exoPlayer?.setVideoSurfaceView(sv)
                }
            }
        }
    }

    fun attachOfflineVideoSurface(surfaceView: SurfaceView?) {
        runCatching {
            if (surfaceView != null) {
                val changedSurface = attachedVideoSurfaceView !== surfaceView
                attachedVideoSurfaceView = surfaceView
                if (changedSurface) {
                    exoPlayer?.clearVideoSurface()
                }
                exoPlayer?.setVideoSurfaceView(surfaceView)
            } else {
                val prev = attachedVideoSurfaceView
                attachedVideoSurfaceView = null
                if (prev != null) exoPlayer?.clearVideoSurfaceView(prev) else exoPlayer?.clearVideoSurface()
            }
        }
    }

    fun detachOfflineVideoSurface(surfaceView: SurfaceView?) {
        if (surfaceView == null) return
        runCatching {
            if (attachedVideoSurfaceView === surfaceView) {
                attachedVideoSurfaceView = null
                exoPlayer?.clearVideoSurfaceView(surfaceView)
            }
        }
    }

    fun pauseForShortsTab() = pausePlayback(byUser = true)

    fun setVideoQualityLabel(label: String, reloadIfVideoActive: Boolean = false) {
        val normalized = label.trim().lowercase()
        val prevNorm = _playbackState.value.videoQualityLabel.trim().lowercase()
        val changed = prevNorm != normalized
        _playbackState.update { it.copy(videoQualityLabel = label) }
        val maxH = when {
            normalized.startsWith("144") -> 144
            normalized.startsWith("240") -> 240
            normalized.startsWith("360") -> 360
            normalized.startsWith("480") -> 480
            normalized.startsWith("720") -> 720
            normalized.startsWith("1080") -> 1080
            normalized.contains("2160") || normalized.startsWith("4k") -> 2160
            else -> Int.MAX_VALUE
        }
        runCatching {
            trackSelector?.let { ts ->
                val b = ts.buildUponParameters()
                if (maxH == Int.MAX_VALUE) {
                    b.clearVideoSizeConstraints()
                } else {
                    b.setMaxVideoSize(Int.MAX_VALUE, maxH)
                }
                ts.parameters = b.build()
            }
        }
        if (reloadIfVideoActive && changed) {
            val state = _playbackState.value
            val current = state.currentTrack
            val isLocalMp4 = current != null && (current.isDownloaded || current.isLocal) && current.downloadedMediaType.equals("MP4", true)
            if (current != null && (state.isNativeVideoStream || preferVideoStream) && !isLocalMp4) {
                val exactPosMs = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: state.currentPositionMs.coerceAtLeast(0L)
                // Only reload stream URL if current stream is progressive/fixed-res and doesn't already adapt seamlessly
                val isAdaptiveStream = exoPlayer?.currentTracks?.groups?.any { g ->
                    g.type == C.TRACK_TYPE_VIDEO && g.length > 1
                } == true
                if (!isAdaptiveStream) {
                    playLoadJob?.cancel()
                    playLoadJob = serviceScope.launch {
                        attemptEngineANativePlayback(current, exactPosMs, allowWhenPaused = true)
                    }
                }
            }
        }
    }

    fun setCaptionsEnabled(enabled: Boolean, preferredLang: String? = null) {
        _playbackState.update { it.copy(captionsEnabled = enabled) }
        runCatching {
            trackSelector?.let { ts ->
                val b = ts.buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabled)
                if (enabled) {
                    if (!preferredLang.isNullOrBlank()) {
                        b.setPreferredTextLanguage(preferredLang)
                    } else {
                        b.setPreferredTextLanguages("en", "hi")
                    }
                } else {
                    b.setPreferredTextLanguage(null)
                }
                ts.parameters = b.build()
            }
        }
    }

    /**
     * SN1–SN3, SN35–SN37: Zero-reload Background Audio Handoff.
     * Keeps the active MP4 stream running at the exact current timestamp by detaching
     * the video SurfaceView and disabling C.TRACK_TYPE_VIDEO without re-buffering or switching to MP3.
     */
    fun switchToBackgroundAudioKeepStream() {
        runCatching {
            attachedVideoSurfaceView?.let { sv ->
                exoPlayer?.clearVideoSurfaceView(sv)
            }
            exoPlayer?.clearVideoSurface()
            trackSelector?.let { ts ->
                ts.parameters = ts.buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .build()
            }
        }
        _playbackState.update { it.copy(isBackgroundVideoDecodingPaused = true) }
        if (_playbackState.value.isPlaying) {
            PermissionGateHelper.setBackgroundPlaybackArmed(this, true)
            promoteToForegroundNotification()
        }
    }

    /**
     * Re-enables video decoding on the active single MP4 stream when returning to video watch view.
     */
    fun resumeVideoTrackKeepStream() {
        runCatching {
            trackSelector?.let { ts ->
                ts.parameters = ts.buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                    .build()
            }
            attachedVideoSurfaceView?.let { sv ->
                exoPlayer?.setVideoSurfaceView(sv)
            }
        }
        _playbackState.update { it.copy(isBackgroundVideoDecodingPaused = false) }
    }

    fun setPlayerMuted(muted: Boolean) {
        isPlayerMutedFlag = muted
        runCatching { exoPlayer?.volume = audioEffectsController.computeEffectiveBaseVolumeFraction(_playbackState.value, muted) }
        if (!muted) applyAllAudioEffectsNow()
    }

    fun setAudioTrackLanguage(language: String) {
        val code = when (language.lowercase()) {
            "hindi" -> "hi"
            "english" -> "en"
            "bhojpuri" -> "bho"
            "magahi" -> "mag"
            "marathi" -> "mr"
            "default", "original", "" -> null
            else -> language.lowercase()
        }
        selectAudioTrackByLanguage(code)
    }

    fun selectAudioTrackByLanguage(langCode: String?) {
        _playbackState.update { it.copy(selectedAudioLanguage = langCode) }
        runCatching {
            trackSelector?.let { ts ->
                val b = ts.buildUponParameters()
                if (langCode.isNullOrBlank() || langCode == "und") {
                    b.setPreferredAudioLanguage(null)
                } else {
                    b.setPreferredAudioLanguage(langCode)
                }
                ts.parameters = b.build()
            }
        }
    }

    fun setAudioDelayMs(delayMs: Long) {
        _playbackState.update { it.copy(audioDelayMs = delayMs.coerceIn(-5_000L, 5_000L)) }
    }

    /**
     * SN3, SN4 & SN5: Telegram-style dynamic forward speed hold+drag.
     * - Caps online streams at 4.0x to prevent buffering; allows up to 5.5x on local/downloaded files.
     * - Preserves vocal pitch up to 2.5x and soft-mutes above 2.5x to prevent audio clipping.
     */
    fun startDynamicForwardSpeed(speed: Float, isLocalOrOffline: Boolean) = runOnMain {
        dynamicRewindJob?.cancel()
        dynamicRewindJob = null
        val maxCap = if (isLocalOrOffline) 5.5f else 4.0f
        val clamped = speed.coerceIn(1.5f, maxCap)
        if (!wasDynamicSpeedActive) {
            savedSpeedBeforeDynamic = _playbackState.value.playbackSpeed
            savedPitchBeforeDynamic = _playbackState.value.playbackPitch
            savedMuteBeforeDynamic = isPlayerMutedFlag
            wasDynamicSpeedActive = true
        }
        val shouldSoftMute = clamped > 2.5f
        runCatching {
            exoPlayer?.let { p ->
                // Preserve natural vocal pitch (1.0f) while accelerating forward
                p.playbackParameters = PlaybackParameters(clamped, 1.0f)
                p.volume = if (shouldSoftMute) 0f else audioEffectsController.computeEffectiveBaseVolumeFraction(_playbackState.value, savedMuteBeforeDynamic)
                if (!p.isPlaying && !isPausedByUser) p.play()
            }
        }
        _playbackState.update {
            it.copy(dynamicSpeedActive = true, dynamicSpeedValue = clamped, dynamicSpeedIsRewind = false)
        }
    }

    /**
     * SN3, SN4 & SN5: Smooth Telegram-style high-frequency rewind seek loop (160ms steps, up to 5.0x).
     * Automatically soft-mutes audio during rewind loops to prevent harsh audio clipping.
     */
    fun startDynamicRewindLoop(speed: Float) = runOnMain {
        val clamped = speed.coerceIn(2.0f, 5.0f)
        if (!wasDynamicSpeedActive) {
            savedSpeedBeforeDynamic = _playbackState.value.playbackSpeed
            savedPitchBeforeDynamic = _playbackState.value.playbackPitch
            savedMuteBeforeDynamic = isPlayerMutedFlag
            wasDynamicSpeedActive = true
        }
        runCatching {
            exoPlayer?.volume = 0f
            exoPlayer?.playbackParameters = PlaybackParameters(1.0f, 1.0f)
        }
        _playbackState.update {
            it.copy(dynamicSpeedActive = true, dynamicSpeedValue = clamped, dynamicSpeedIsRewind = true)
        }
        if (dynamicRewindJob?.isActive != true) {
            dynamicRewindJob = serviceScope.launch {
                val stepDelayMs = 160L
                while (isActive) {
                    val activeSpeed = _playbackState.value.dynamicSpeedValue.coerceIn(2.0f, 5.0f)
                    val deltaMs = (activeSpeed * stepDelayMs).toLong()
                    runOnMain {
                        val player = exoPlayer ?: return@runOnMain
                        val current = player.currentPosition.coerceAtLeast(0L)
                        val target = (current - deltaMs).coerceAtLeast(0L)
                        player.seekTo(target)
                        _playbackState.update { s -> s.copy(currentPositionMs = target) }
                    }
                    delay(stepDelayMs)
                }
            }
        }
    }

    /**
     * Immediately restores normal 1x (or previous user speed) and audio volume on finger release.
     */
    fun stopDynamicSpeedAndRestoreNormal() = runOnMain {
        dynamicRewindJob?.cancel()
        dynamicRewindJob = null
        if (wasDynamicSpeedActive) {
            val restoreSpeed = savedSpeedBeforeDynamic.coerceIn(0.5f, 2.0f)
            val restorePitch = savedPitchBeforeDynamic.coerceIn(0.5f, 1.5f)
            val restoreMute = savedMuteBeforeDynamic
            wasDynamicSpeedActive = false
            runCatching {
                exoPlayer?.playbackParameters = PlaybackParameters(restoreSpeed, restorePitch)
                exoPlayer?.volume = audioEffectsController.computeEffectiveBaseVolumeFraction(_playbackState.value, restoreMute)
            }
            if (!restoreMute) applyAllAudioEffectsNow()
        }
        _playbackState.update {
            it.copy(dynamicSpeedActive = false, dynamicSpeedValue = 1.0f, dynamicSpeedIsRewind = false)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 2.0f)
        val pitch = _playbackState.value.playbackPitch
        _playbackState.update { it.copy(playbackSpeed = clamped) }
        runCatching { exoPlayer?.playbackParameters = PlaybackParameters(clamped, pitch) }
    }

    fun setPlaybackPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 1.5f)
        val speed = _playbackState.value.playbackSpeed
        _playbackState.update { it.copy(playbackPitch = clamped) }
        runCatching { exoPlayer?.playbackParameters = PlaybackParameters(speed, clamped) }
    }

    fun setPlaybackSpeedAndPitch(speed: Float, pitch: Float) {
        val clampedSpeed = speed.coerceIn(0.25f, 2.0f)
        val clampedPitch = pitch.coerceIn(0.5f, 1.5f)
        _playbackState.update { it.copy(playbackSpeed = clampedSpeed, playbackPitch = clampedPitch) }
        runCatching { exoPlayer?.playbackParameters = PlaybackParameters(clampedSpeed, clampedPitch) }
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        _playbackState.update { it.copy(skipSilenceEnabled = enabled) }
        runCatching { exoPlayer?.skipSilenceEnabled = enabled }
    }

    fun setAbLoopPointA() = runOnMain {
        val pos = resolveSeekBasePositionMs(_playbackState.value, exoPlayer)
        _playbackState.update { state ->
            val end = state.abLoopEndMs?.takeIf { it > pos + 500L }
            state.copy(abLoopStartMs = pos, abLoopEndMs = end)
        }
    }

    fun setAbLoopPointB() = runOnMain {
        val pos = resolveSeekBasePositionMs(_playbackState.value, exoPlayer)
        _playbackState.update { state ->
            val start = state.abLoopStartMs ?: 0L
            if (pos <= start + 500L) {
                state.copy(abLoopStartMs = pos, abLoopEndMs = null)
            } else {
                state.copy(abLoopStartMs = start, abLoopEndMs = pos)
            }
        }
    }

    fun clearAbLoop() {
        _playbackState.update { it.copy(abLoopStartMs = null, abLoopEndMs = null) }
    }

    fun setFloatingPopupShowing(showing: Boolean) {
        isFloatingPopupShowing = showing
        _playbackState.update { it.copy(isFloatingPopupActive = showing) }
        updateBackgroundVideoDecodingState()
    }

    fun setSystemPipShowing(showing: Boolean) {
        isSystemPipShowing = showing
        updateBackgroundVideoDecodingState()
    }

    fun handleAppForegroundTransition() {
        isAppInForegroundFlag = true
        updateBackgroundVideoDecodingState()
    }

    private fun updateBackgroundVideoDecodingState() {
        val shouldDisableVideo = !isScreenInteractive ||
            (!isAppInForegroundFlag && !isFloatingPopupShowing && !isSystemPipShowing)
        if (_playbackState.value.isBackgroundVideoDecodingPaused == shouldDisableVideo) return
        _playbackState.update { it.copy(isBackgroundVideoDecodingPaused = shouldDisableVideo) }
        runCatching {
            trackSelector?.let { ts ->
                ts.parameters = ts.buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, shouldDisableVideo)
                    .build()
            }
            val player = exoPlayer
            val sv = attachedVideoSurfaceView
            if (player != null && sv != null) {
                if (shouldDisableVideo) {
                    player.clearVideoSurfaceView(sv)
                } else if (_playbackState.value.isNativeVideoStream || preferVideoStream) {
                    player.setVideoSurfaceView(sv)
                }
            }
        }
    }

    private fun registerScreenStateReceiver() {
        if (screenStateReceiverRegistered) return
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            ContextCompat.registerReceiver(
                this,
                screenStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            screenStateReceiverRegistered = true
        }
    }

    fun setCrossfadeSeconds(seconds: Int) = _playbackState.update { it.copy(crossfadeSeconds = seconds.coerceIn(0, 12)) }
    fun setBackgroundPlaybackMode(mode: BackgroundPlaybackMode) = _playbackState.update { it.copy(backgroundPlaybackMode = mode) }
    fun setHybridEngineMode(@Suppress("UNUSED_PARAMETER") mode: HybridEngineMode) = _playbackState.update { it.copy(hybridEngineMode = HybridEngineMode.NATIVE_FIRST) }
    fun setBluetoothAutoResumeEnabled(@Suppress("UNUSED_PARAMETER") enabled: Boolean) = _playbackState.update { it.copy(isBluetoothAutoResumeEnabled = false) }
    fun switchActiveEngine(@Suppress("UNUSED_PARAMETER") targetEngine: ActivePlaybackEngine) = retryCurrentTrackStream()

    fun handleAppBackgroundTransition() {
        isAppInForegroundFlag = false
        val state = _playbackState.value
        val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: state.currentPositionMs
        if (!state.isPlaying) {
            youtubePlaybackTracker.onAppBackgrounded(pos, false)
            updateBackgroundVideoDecodingState()
            return
        }
        val willPause = when (state.backgroundPlaybackMode) {
            BackgroundPlaybackMode.ALWAYS_ON -> false
            BackgroundPlaybackMode.OFF -> true
            BackgroundPlaybackMode.HEADPHONES_OR_SPEAKERS -> !hasExternalAudioOutputConnected()
        }
        if (willPause) {
            pausePlayback(byUser = true)
            PermissionGateHelper.clearBackgroundPlaybackKillMarkers(this)
        } else {
            PermissionGateHelper.setBackgroundPlaybackArmed(this, true)
            youtubePlaybackTracker.onAppBackgrounded(pos, true)
            updateBackgroundVideoDecodingState()
        }
    }

    fun setSponsorBlockConfig(enabled: Boolean, categories: Set<String>) {
        statsAndSponsor.configureSponsorBlock(enabled, categories, _playbackState.value.currentTrack) {
            _playbackState.update { it.copy(sponsorSkipBanner = null) }
        }
    }

    fun undoLastSponsorSkip() {
        val seg = statsAndSponsor.consumeLastSkippedForUndo(_playbackState.value.sponsorSkipBanner?.segment) ?: return
        _playbackState.update { it.copy(sponsorSkipBanner = null) }
        seekTo(seg.startMs.coerceAtLeast(0L))
    }

    fun dismissSponsorSkipBanner() = _playbackState.update { it.copy(sponsorSkipBanner = null) }

    fun applyIosAudioProfile(volumeBoostPercent: Int, toneVocalLevel: Int, musicBassLevel: Int, soundStyle: AudioSoundStyle, allowAutoEngineUpgrade: Boolean = true) {
        _playbackState.update {
            it.copy(
                volumeBoostPercent = volumeBoostPercent.coerceIn(0, 300),
                toneVocalLevel = toneVocalLevel.coerceIn(-10, 10),
                musicBassLevel = musicBassLevel.coerceIn(-10, 10),
                audioSoundStyle = soundStyle,
                isAntiDistortionLimiterActive = true
            )
        }
        applyAllAudioEffectsNow()
    }

    fun setEqualizerBandLevel(bandIndex: Int, levelMb: Int) {
        val clamped = levelMb.coerceIn(-1500, 1500).toShort()
        _playbackState.update { state ->
            val updated = state.eqBands.map { if (it.bandIndex.toInt() == bandIndex) it.copy(levelMb = clamped) else it }
            val anyNonZero = updated.any { it.levelMb != 0.toShort() }
            state.copy(eqBands = updated, eqPresetName = if (anyNonZero) "Custom DSP" else "Flat", audioSoundStyle = if (anyNonZero) AudioSoundStyle.CUSTOM else state.audioSoundStyle)
        }
        applyAllAudioEffectsNow()
    }

    fun applyEqualizerPreset(presetName: String) {
        val levels: List<Short> = when (presetName) {
            "Royal Studio" -> listOf(300, 150, 0, 200, 300)
            "Extreme Bass" -> listOf(1250, 850, 100, 200, 350)
            "Vocal & Acoustic" -> listOf(-250, 200, 850, 950, 350)
            "Workout Phonk" -> listOf(1100, 600, -200, 700, 1050)
            "Lo-Fi Warmth" -> listOf(600, 450, 100, -350, -600)
            else -> listOf(0, 0, 0, 0, 0)
        }
        val style = when (presetName) {
            "Lo-Fi Warmth" -> AudioSoundStyle.LO_FI
            "Extreme Bass", "Workout Phonk" -> AudioSoundStyle.DJ_SONG
            "Flat" -> AudioSoundStyle.CLEAN
            else -> AudioSoundStyle.CUSTOM
        }
        _playbackState.update { state ->
            state.copy(eqBands = state.eqBands.mapIndexed { idx, b -> b.copy(levelMb = levels.getOrElse(idx) { 0 }) }, eqPresetName = presetName, audioSoundStyle = style)
        }
        applyAllAudioEffectsNow()
    }

    fun setBassBoostStrength(strength: Int) {
        _playbackState.update { it.copy(bassBoostStrength = strength.coerceIn(0, 1000)) }
        applyAllAudioEffectsNow()
    }

    fun setSleepTimerOption(option: SleepTimerOption) {
        sleepTimerJob?.cancel(); restoreActivePlayerVolume()
        if (option == SleepTimerOption.OFF || option == SleepTimerOption.END_OF_TRACK) {
            _playbackState.update { it.copy(sleepTimerOption = option, sleepTimerRemainingSec = null, sleepTimerCustomMinutes = null) }
            return
        }
        option.minutes?.let { startSleepTimerCountdown(option, it, null) }
    }

    fun setCustomSleepTimerMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(1, 360)
        sleepTimerJob?.cancel(); restoreActivePlayerVolume()
        startSleepTimerCountdown(SleepTimerOption.CUSTOM, clamped, clamped)
    }

    private fun startSleepTimerCountdown(option: SleepTimerOption, minutes: Int, customMinutes: Int?) {
        val totalSeconds = minutes * 60
        _playbackState.update { it.copy(sleepTimerOption = option, sleepTimerRemainingSec = totalSeconds, sleepTimerCustomMinutes = customMinutes) }
        sleepTimerJob = serviceScope.launch {
            var remaining = totalSeconds
            while (remaining > 0 && isActive) {
                if (remaining <= 8) {
                    val startVol = remaining.toFloat() / 8f
                    val endVol = (remaining - 1).coerceAtLeast(0).toFloat() / 8f
                    for (sub in 0 until 5) {
                        if (!isActive) break
                        runCatching { exoPlayer?.volume = (startVol + (endVol - startVol) * (sub / 5f)).coerceIn(0f, 1f) }
                        delay(200L)
                    }
                } else delay(1000L)
                remaining--
                _playbackState.update { it.copy(sleepTimerRemainingSec = remaining) }
            }
            if (remaining <= 0 && isActive) {
                runCatching { exoPlayer?.volume = 0f }
                pausePlayback(byUser = true)
                delay(150L)
                restoreActivePlayerVolume()
                _playbackState.update { it.copy(sleepTimerOption = SleepTimerOption.OFF, sleepTimerRemainingSec = null, sleepTimerCustomMinutes = null) }
            }
        }
    }

    private fun applyAllAudioEffectsNow() {
        audioEffectsController.attachOrUpdate(exoPlayer, _playbackState.value, isPlayerMutedFlag, crossfadeFadeInJob?.isActive != true)
    }

    private fun restoreActivePlayerVolume() {
        crossfadeFadeInJob?.cancel()
        runCatching { exoPlayer?.volume = audioEffectsController.computeEffectiveBaseVolumeFraction(_playbackState.value, isPlayerMutedFlag) }
        applyAllAudioEffectsNow()
    }

    private fun loadSponsorSegmentsForTrack(track: TrackEntity) {
        _playbackState.update { it.copy(sponsorSkipBanner = null) }
        statsAndSponsor.loadForTrack(track) { readyTrack ->
            val player = exoPlayer
            if (_playbackState.value.currentTrack?.id == readyTrack.id && player != null && player.isPlaying && !isPausedByUser && !player.isPlayingAd) {
                checkAndAutoSkipSponsorSegment(player.currentPosition.coerceAtLeast(0L))
            }
        }
    }

    private fun checkAndAutoSkipSponsorSegment(positionMs: Long) {
        val state = _playbackState.value
        val match = statsAndSponsor.findSkippableSegment(positionMs, state.isLiveStream) ?: return
        val player = exoPlayer
        val dur = player?.duration?.takeIf { it > 0L && it != C.TIME_UNSET } ?: state.durationMs
        if (dur > 2_000L && match.endMs >= (dur - 800L)) {
            if (state.repeatMode == RepeatMode.ONE) { seekTo(0L); if (!isPausedByUser) { player?.playWhenReady = true; player?.play() } }
            else { youtubePlaybackTracker.stopAndFlush(positionMs, true); handleTrackCompletion() }
        } else {
            seekTo(match.endMs)
            if (!isPausedByUser && player != null) { player.playWhenReady = true; if (!player.isPlaying) player.play() }
        }
        _playbackState.update { it.copy(sponsorSkipBanner = SponsorSkipBanner(match)) }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = serviceScope.launch {
            while (isActive) {
                runCatching {
                    val state = _playbackState.value
                    val now = SystemClock.elapsedRealtime()
                    state.sponsorSkipBanner?.let { if (now - it.skippedAtElapsedMs > 6_000L) _playbackState.update { s -> s.copy(sponsorSkipBanner = null) } }
                    val player = exoPlayer
                    if (player != null && state.isPlaying && !isPausedByUser && !player.isPlayingAd) {
                        val rawPos = player.currentPosition.coerceAtLeast(0L)
                        val dur = player.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: state.durationMs
                        val pos = if (isUserScrubbing) state.currentPositionMs
                        else if (now < seekLockUntilElapsedMs && pendingSeekTargetMs >= 0L) {
                            if (kotlin.math.abs(rawPos - pendingSeekTargetMs) <= 2_800L && player.playbackState == Player.STATE_READY) {
                                seekLockUntilElapsedMs = 0L; pendingSeekTargetMs = -1L; rawPos
                            } else state.currentPositionMs
                        } else rawPos
                        _playbackState.update { it.copy(currentPositionMs = pos, durationMs = dur) }
                        val loopA = state.abLoopStartMs
                        val loopB = state.abLoopEndMs
                        if (loopA != null && loopB != null && loopB > loopA + 400L && pos >= loopB) {
                            seekTo(loopA)
                        }
                        state.currentTrack?.let { track ->
                            checkAndAutoSkipSponsorSegment(pos)
                            statsAndSponsor.tickListening(track, isActivelyPlaying = true)
                            if (player.isPlaying && !isPausedByUser) {
                                val muted = isPlayerMutedFlag || player.volume <= 0.01f
                                youtubePlaybackTracker.onPlaybackProgressTick(pos, dur, true, muted, if (muted) 0 else (player.volume * 100f).toInt().coerceIn(0, 100))
                            }
                            maybePersistSessionSnapshot(track, pos)
                            val cfSec = state.crossfadeSeconds
                            val remMs = dur - pos
                            val reached80Pct = dur > 10_000L && pos >= (dur * 0.80f).toLong()
                            if (!state.isLiveStream && state.repeatMode != RepeatMode.ONE && reached80Pct && prefetchedNextForTrackId != track.id && state.queue.size > 1) {
                                prefetchedNextForTrackId = track.id
                                triggerNextTrackPrefetch(track)
                            }
                            if (cfSec > 0 && !state.isLiveStream && state.repeatMode != RepeatMode.ONE && dur > (cfSec * 1000L + 5000L) && state.queue.size > 1 && remMs in 1L..(cfSec * 1000L)) {
                                player.volume = (remMs.toFloat() / (cfSec * 1000f)).coerceIn(0.06f, 1.0f)
                                if (remMs <= 550L && crossfadeTriggeredForTrackId != track.id) {
                                    crossfadeTriggeredForTrackId = track.id; pendingFadeInOnNextStart = true; skipToNext()
                                }
                            }
                        }
                    }
                }
                delay(250L)
            }
        }
    }

    private fun observeNetworkChangesForPlayback() {
        networkObserverJob?.cancel()
        val monitor = networkMonitor ?: return
        networkObserverJob = serviceScope.launch {
            var prevStatus: NetworkStatus? = null
            monitor.networkStatusFlow.collect { status ->
                val active = _playbackState.value.currentTrack
                if (status.isOnline && waitingForNetworkRecovery && active != null && !isPausedByUser) {
                    waitingForNetworkRecovery = false
                    streamRecoveryAttemptCount = 0
                    val pos = networkRecoveryPositionMs.coerceAtLeast(_playbackState.value.currentPositionMs)
                    ExoPlayerFactory.evictStreamCacheForVideoId(active.youtubeVideoId.ifBlank { active.id })
                    _playbackState.update { it.copy(isBuffering = true, hasStreamError = false, streamErrorMessage = null, activeSourceLabel = "Reconnected (${status.label})…") }
                    playLoadJob?.cancel(); streamRecoveryJob?.cancel()
                    playLoadJob = serviceScope.launch { attemptEngineANativePlayback(active, pos, bypassCache = true) }
                } else if (prevStatus?.isOnline == true && status.isOnline && (prevStatus?.isWifi != status.isWifi) && active != null && !active.isDownloaded && !isPausedByUser && _playbackState.value.hasStreamError) {
                    val pos = _playbackState.value.currentPositionMs.coerceAtLeast(0L)
                    streamRecoveryAttemptCount = 0
                    playLoadJob?.cancel()
                    playLoadJob = serviceScope.launch { attemptEngineANativePlayback(active, pos, bypassCache = true) }
                }
                if (status.isOnline) {
                    applyAdaptiveNetworkVideoConstraints(status)
                }
                prevStatus = status
            }
        }
    }

    /**
     * SN21: Scales adaptive video resolution automatically on Auto mode:
     * - Slow/congested network -> cap at 360p for zero-stall playback
     * - Fast 5G/Wi-Fi -> allow up to 1080p HD
     */
    private fun applyAdaptiveNetworkVideoConstraints(status: NetworkStatus) {
        val currentQuality = _playbackState.value.videoQualityLabel.lowercase(java.util.Locale.US)
        if (currentQuality.isNotBlank() && !currentQuality.startsWith("auto")) return
        val maxH = when {
            status.isSlowNetwork -> 360
            status.isWifi -> 1080
            else -> 720
        }
        runOnMain {
            runCatching {
                trackSelector?.let { ts ->
                    ts.parameters = ts.buildUponParameters()
                        .setMaxVideoSize(Int.MAX_VALUE, maxH)
                        .build()
                }
            }
        }
    }

    /**
     * Safe Android Auto / automotive MediaSession browse list exposing active queue and downloaded tracks.
     */
    fun getAndroidAutoBrowseItems(): List<TrackEntity> {
        val state = _playbackState.value
        val ordered = LinkedHashMap<String, TrackEntity>()
        state.currentTrack?.let { ordered[it.id] = it }
        state.queue.forEach { ordered[it.id] = it }
        return ordered.values.toList()
    }

    private fun triggerNextTrackPrefetch(currentTrack: TrackEntity) {
        prefetchNextTrackJob?.cancel()
        val queue = _playbackState.value.queue
        if (queue.size <= 1) return
        val idx = queue.indexOfFirst { it.id == currentTrack.id }
        val candidates = if (idx in 0 until queue.lastIndex) queue.subList(idx + 1, minOf(idx + 3, queue.size)).filter { !it.isDownloaded } else emptyList()
        if (candidates.isEmpty()) return
        prefetchNextTrackJob = serviceScope.launch(Dispatchers.IO) {
            for (c in candidates) { if (!isActive) break; runCatching { onPrefetchNextTrackCallback?.invoke(c) } }
        }
    }

    private fun resolveEffectiveDurationMs(state: PlaybackServiceState, player: ExoPlayer?): Long {
        val pd = player?.duration?.takeIf { it > 0L && it != C.TIME_UNSET }
        return pd ?: state.durationMs.takeIf { it > 0L } ?: ((state.currentTrack?.durationSec ?: 0) * 1000L).coerceAtLeast(1000L)
    }

    private fun resolveSeekBasePositionMs(state: PlaybackServiceState, player: ExoPlayer?): Long {
        if (SystemClock.elapsedRealtime() < seekLockUntilElapsedMs && pendingSeekTargetMs >= 0L) return pendingSeekTargetMs
        return player?.currentPosition?.coerceAtLeast(0L) ?: state.currentPositionMs.coerceAtLeast(0L)
    }

    private fun maybePersistSessionSnapshot(track: TrackEntity, positionMs: Long, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && (now - lastSessionPersistElapsedMs < 5_000L || positionMs < 1_000L)) return
        lastSessionPersistElapsedMs = now
        runCatching { onSessionSnapshotPersistCallback?.invoke(track, positionMs.coerceAtLeast(0L), preferVideoStream || _playbackState.value.isNativeVideoStream) }
    }

    private fun fetchAndApplyLockScreenArtwork(track: TrackEntity) {
        artworkFetchJob?.cancel()
        if (!track.thumbnailUrl.startsWith("http")) return
        artworkFetchJob = serviceScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                var conn: HttpURLConnection? = null
                runCatching {
                    conn = (URL(track.thumbnailUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000; readTimeout = 5000
                        setRequestProperty("User-Agent", YouTubeInnerTubeExtractor.DEFAULT_STREAM_USER_AGENT)
                        doInput = true; connect()
                    }
                    val bytes = conn?.inputStream?.use { it.readBytes() } ?: return@runCatching null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    val maxDim = 512
                    while ((bounds.outWidth / sample) > maxDim || (bounds.outHeight / sample) > maxDim) {
                        sample *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sample.coerceAtLeast(1)
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                }.getOrNull().also {
                    runCatching { conn?.disconnect() }
                }
            }
            if (bmp != null && _playbackState.value.currentTrack?.id == track.id) {
                activeTrackArtworkBitmap = bmp
                updateMediaSessionMetadata(track)
                updateNotificationOnly()
            }
        }
    }

    fun updateAudioFocusPreferences(
        autoResumeAfterCall: Boolean,
        pauseOnOtherAppAudio: Boolean,
        playMusicDuringCall: Boolean,
        playDuringCallAutoStop5Min: Boolean
    ) {
        autoResumeAfterCallPref = autoResumeAfterCall
        pauseOnOtherAppAudioPref = pauseOnOtherAppAudio
        playMusicDuringCallPref = playMusicDuringCall
        playDuringCallAutoStop5MinPref = playDuringCallAutoStop5Min
        if (!playMusicDuringCall || !playDuringCallAutoStop5Min) {
            callAutoStopJob?.cancel()
        }
    }

    private fun isDeviceInVoiceOrVoipCall(): Boolean = runCatching {
        val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        mode == AudioManager.MODE_RINGTONE ||
            mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION
    }.getOrDefault(false)

    private fun requestStrictAudioFocus(): Boolean {
        val am = audioManager ?: return true
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val req = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(true)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener, mainHandler)
                    .build()
                    .also { audioFocusRequest = it }
                val res = am.requestAudioFocus(req)
                hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                hasAudioFocus
            } else {
                @Suppress("DEPRECATION")
                val res = am.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
                hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                hasAudioFocus
            }
        }.getOrDefault(true)
    }

    private fun abandonStrictAudioFocus() {
        val am = audioManager ?: return
        hasAudioFocus = false
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusChangeListener)
            }
        }
    }

    private fun handleAudioFocusChange(focusChange: Int) {
        val wasPlaying = _playbackState.value.isPlaying
        val inCall = isDeviceInVoiceOrVoipCall()
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasAudioFocus = false
                if (inCall && playMusicDuringCallPref) {
                    if (playDuringCallAutoStop5MinPref) armCallForcePlayAutoStopTimer()
                    return
                }
                if (inCall) {
                    if (wasPlaying) pausedByCallOrTransientFocus = true
                    pausePlayback(byUser = false)
                } else if (pauseOnOtherAppAudioPref) {
                    pausedByCallOrTransientFocus = false
                    pausePlayback(byUser = true)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasAudioFocus = false
                if (inCall && playMusicDuringCallPref) {
                    if (playDuringCallAutoStop5MinPref) armCallForcePlayAutoStopTimer()
                    return
                }
                if (wasPlaying) {
                    pausedByCallOrTransientFocus = true
                    pausePlayback(byUser = false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (wasPlaying && !isPlayerMutedFlag) {
                    isAudioDucked = true
                    runCatching { exoPlayer?.volume = 0.25f }
                    duckRestoreJob?.cancel()
                    duckRestoreJob = serviceScope.launch {
                        delay(1_800L)
                        if (isAudioDucked) {
                            isAudioDucked = false
                            restoreActivePlayerVolume()
                        }
                    }
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasAudioFocus = true
                duckRestoreJob?.cancel()
                if (isAudioDucked) {
                    isAudioDucked = false
                    restoreActivePlayerVolume()
                }
                if (pausedByCallOrTransientFocus &&
                    autoResumeAfterCallPref &&
                    !isPausedByUser &&
                    !pausedDueToAudioDisconnect &&
                    !isDeviceInVoiceOrVoipCall()
                ) {
                    pausedByCallOrTransientFocus = false
                    resumePlayback()
                }
            }
        }
    }

    private fun armCallForcePlayAutoStopTimer() {
        callAutoStopJob?.cancel()
        callAutoStopJob = serviceScope.launch {
            delay(5L * 60L * 1000L)
            if (isDeviceInVoiceOrVoipCall() && _playbackState.value.isPlaying) {
                pausePlayback(byUser = true)
            }
        }
    }

    private fun registerNoisyAudioReceiver() {
        if (noisyReceiverRegistered) return
        runCatching {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            ContextCompat.registerReceiver(this, becomingNoisyReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            noisyReceiverRegistered = true
        }
    }

    private fun registerCallAndMicMonitors() {
        val am = audioManager ?: return
        lastKnownAudioMode = runCatching { am.mode }.getOrDefault(AudioManager.MODE_NORMAL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val listener = AudioManager.OnModeChangedListener { newMode ->
                    mainHandler.post { handleAudioModeChanged(newMode) }
                }
                am.addOnModeChangedListener(ContextCompat.getMainExecutor(this), listener)
                audioModeListenerAny = listener
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                val recCallback = object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                        val otherAppUsingMic = !configs.isNullOrEmpty() && configs.any { cfg ->
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) !cfg.isClientSilenced else true
                        }
                        if (otherAppUsingMic && _playbackState.value.isPlaying) {
                            mainHandler.post {
                                if (!isDeviceInVoiceOrVoipCall() || !playMusicDuringCallPref) {
                                    pausedByCallOrTransientFocus = true
                                    pausePlayback(byUser = false)
                                }
                            }
                        }
                    }
                }
                am.registerAudioRecordingCallback(recCallback, mainHandler)
                audioRecordingCallbackAny = recCallback
            }
        }
    }

    private fun handleAudioModeChanged(newMode: Int) {
        val wasCall = lastKnownAudioMode == AudioManager.MODE_RINGTONE ||
            lastKnownAudioMode == AudioManager.MODE_IN_CALL ||
            lastKnownAudioMode == AudioManager.MODE_IN_COMMUNICATION
        val isNowCall = newMode == AudioManager.MODE_RINGTONE ||
            newMode == AudioManager.MODE_IN_CALL ||
            newMode == AudioManager.MODE_IN_COMMUNICATION
        lastKnownAudioMode = newMode

        if (isNowCall && !wasCall) {
            if (!playMusicDuringCallPref) {
                if (_playbackState.value.isPlaying) {
                    pausedByCallOrTransientFocus = true
                    pausePlayback(byUser = false)
                }
            } else if (playDuringCallAutoStop5MinPref && _playbackState.value.isPlaying) {
                armCallForcePlayAutoStopTimer()
            }
        } else if (!isNowCall && wasCall) {
            callAutoStopJob?.cancel()
            if (pausedByCallOrTransientFocus &&
                autoResumeAfterCallPref &&
                !isPausedByUser &&
                !pausedDueToAudioDisconnect
            ) {
                pausedByCallOrTransientFocus = false
                resumePlayback()
            }
        }
    }

    /**
     * SN4.3: Bluetooth / wired headset single=Play/Pause, double=Next, triple=Previous.
     */
    private fun handleHeadsetMultiTap() {
        mediaButtonTapCount++
        mediaButtonTapJob?.cancel()
        mediaButtonTapJob = serviceScope.launch {
            delay(320L)
            val taps = mediaButtonTapCount
            mediaButtonTapCount = 0
            when {
                taps >= 3 -> skipToPrevious()
                taps == 2 -> skipToNext()
                else -> togglePlayPause()
            }
        }
    }

    private fun updateMediaSessionMetadata(track: TrackEntity) {
        val bmp = activeTrackArtworkBitmap ?: defaultCrownBitmap
        val isVideo = _playbackState.value.isNativeVideoStream
        // SN2.1: Offload JPEG artwork compression strictly onto Dispatchers.IO to eliminate ANRs
        ioScope.launch {
            val meta = PlaybackNotificationHelper.buildMedia3Metadata(track, bmp, isVideo)
            currentMedia3Metadata = meta
            mainHandler.post {
                runCatching { exoPlayer?.playlistMetadata = meta }
            }
        }
    }

    private fun updateMediaSessionCustomLayout() {
        val state = _playbackState.value
        if (state.isShuffleEnabled != lastMediaSessionShuffle || state.repeatMode != lastMediaSessionRepeat) {
            lastMediaSessionShuffle = state.isShuffleEnabled; lastMediaSessionRepeat = state.repeatMode
            runCatching { media3Session?.setCustomLayout(PlaybackNotificationHelper.buildCustomLayoutButtons(state)) }
        }
    }

    private fun promoteToForegroundNotification() {
        if (_playbackState.value.currentTrack == null) return
        try {
            val n = PlaybackNotificationHelper.buildMediaNotification(this, _playbackState.value, media3Session, activeTrackArtworkBitmap ?: defaultCrownBitmap)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOTIFICATION_ID, n)
        } catch (_: Exception) { updateNotificationOnly() }
        MusicPlayerWidgetProvider.updateAllWidgets(this, _playbackState.value, activeTrackArtworkBitmap)
    }

    private fun updateNotificationOnly() {
        if (_playbackState.value.currentTrack == null) return
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID, PlaybackNotificationHelper.buildMediaNotification(this, _playbackState.value, media3Session, activeTrackArtworkBitmap ?: defaultCrownBitmap))
        }
        MusicPlayerWidgetProvider.updateAllWidgets(this, _playbackState.value, activeTrackArtworkBitmap)
    }

    private fun isTrustedExternalAudioDevice(dev: AudioDeviceInfo): Boolean =
        AudioHardwareHelpers.isTrustedExternalAudioDevice(dev)

    private fun hasExternalAudioOutputConnected(): Boolean =
        AudioHardwareHelpers.hasExternalAudioOutputConnected(audioManager)

    private fun initCpuAndWifiLocks() {
        cpuWakeLock = AudioHardwareHelpers.createCpuWakeLock(this)
        wifiLock = AudioHardwareHelpers.createWifiLock(this)
    }

    private fun acquireHardwareLocks() {
        runCatching { if (cpuWakeLock?.isHeld == false) cpuWakeLock?.acquire(6 * 60 * 60 * 1000L) }
        runCatching { if (wifiLock?.isHeld == false) wifiLock?.acquire() }
    }

    private fun releaseHardwareLocks() {
        runCatching { if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
    }

    private fun handleOpenPopupNotificationAction() {
        if (PermissionGateHelper.canDrawOverlays(this)) {
            setPreferVideoStream(true, reloadCurrentIfNeeded = true)
            FloatingPopupWindowService.showPopup(this)
        } else {
            val openAppIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(FloatingPopupWindowService.EXTRA_OPEN_FULL_PLAYER, true)
            }
            runCatching { startActivity(openAppIntent) }
        }
    }

    private fun renderVectorToBitmap(drawableId: Int, width: Int, height: Int): Bitmap? =
        AudioHardwareHelpers.renderVectorToBitmap(this, drawableId, width, height)

    override fun onDestroy() {
        val state = _playbackState.value
        if (state.isPlaying && !isPausedByUser && state.currentTrack != null && !stoppedByTaskSwipe) {
            PermissionGateHelper.markBackgroundPlaybackKilledBySystem(this)
        } else {
            PermissionGateHelper.clearBackgroundPlaybackKillMarkers(this)
        }
        val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: state.currentPositionMs
        val lastTrack = state.currentTrack
        val tracker = youtubePlaybackTracker
        val snapshotCb = onSessionSnapshotPersistCallback
        val isVideo = preferVideoStream || state.isNativeVideoStream
        if (lastTrack != null || pos > 0L) {
            CoroutineScope(Dispatchers.IO).launch {
                runCatching {
                    if (lastTrack != null && snapshotCb != null) {
                        snapshotCb.invoke(lastTrack, pos.coerceAtLeast(0L), isVideo)
                    }
                }
                runCatching { tracker.stopAndFlush(pos, false) }
            }
        }
        statsAndSponsor.clearAll()
        networkObserverJob?.cancel(); progressJob?.cancel(); sleepTimerJob?.cancel(); artworkFetchJob?.cancel()
        playLoadJob?.cancel(); streamRecoveryJob?.cancel(); streamExpiryRenewalJob?.cancel(); crossfadeFadeInJob?.cancel()
        dynamicRewindJob?.cancel(); callAutoStopJob?.cancel(); duckRestoreJob?.cancel(); mediaButtonTapJob?.cancel(); firstFrameWatchdogJob?.cancel()
        abandonStrictAudioFocus()
        runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (audioModeListenerAny as? AudioManager.OnModeChangedListener)?.let {
                runCatching { audioManager?.removeOnModeChangedListener(it) }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            (audioRecordingCallbackAny as? AudioManager.AudioRecordingCallback)?.let {
                runCatching { audioManager?.unregisterAudioRecordingCallback(it) }
            }
        }
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        if (screenStateReceiverRegistered) {
            runCatching { unregisterReceiver(screenStateReceiver) }
            screenStateReceiverRegistered = false
        }
        media3Session?.let { runCatching { removeSession(it); it.release() } }
        media3Session = null; forwardingSessionPlayer = null
        runCatching { audioEffectsController.release(); exoPlayer?.removeListener(exoPlayerListener); exoPlayer?.stop(); exoPlayer?.release() }
        exoPlayer = null
        releaseHardwareLocks()
        serviceScope.cancel()
        ioScope.cancel()
        super.onDestroy()
    }
}
