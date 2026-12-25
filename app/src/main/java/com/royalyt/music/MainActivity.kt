package com.royalyt.music

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.app.assist.AssistContent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import android.net.Uri
import com.royalyt.music.data.local.AppearanceMode
import com.royalyt.music.data.local.PlayerMediaMode
import com.royalyt.music.data.repository.AppDiagnosticLogger
import com.royalyt.music.service.playback.FloatingPopupWindowService
import com.royalyt.music.ui.RoyalYtMusicApp
import com.royalyt.music.ui.state.FullScreenRoute
import com.royalyt.music.ui.state.MusicViewModel
import com.royalyt.music.ui.theme.RoyalYtMusicTheme
import com.royalyt.music.util.ads.AdManager

class MainActivity : FragmentActivity() {

    companion object {
        private const val ACTION_PIP_PREV = "com.royalyt.music.pip.ACTION_PREV"
        private const val ACTION_PIP_TOGGLE = "com.royalyt.music.pip.ACTION_TOGGLE"
        private const val ACTION_PIP_NEXT = "com.royalyt.music.pip.ACTION_NEXT"
    }

    private var activeViewModel: MusicViewModel? = null
    private var isInPipModeState by mutableStateOf(false)
    private var pipReceiverRegistered = false
    private var pendingDeepLinkUrl by mutableStateOf<String?>(null)
    private var pendingOpenFullPlayer by mutableStateOf(false)
    private var notificationPermissionResumeTick by mutableStateOf(0)

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val vm = activeViewModel ?: return
            when (intent?.action) {
                ACTION_PIP_PREV -> vm.skipPrevious()
                ACTION_PIP_TOGGLE -> vm.togglePlayPause()
                ACTION_PIP_NEXT -> vm.skipNext()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppDiagnosticLogger.installUncaughtExceptionHook()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                window.decorView.importantForContentCapture =
                    View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
            } catch (_: Exception) {
            }
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        configureHighRefreshRate()
        configureSmoothSplashTransition()
        registerPipControlReceiver()
        extractYouTubeUrlFromIntent(intent)?.let { pendingDeepLinkUrl = it }
        if (intent?.getBooleanExtra(FloatingPopupWindowService.EXTRA_OPEN_FULL_PLAYER, false) == true) {
            pendingOpenFullPlayer = true
        }

        setContent {
            val musicViewModel: MusicViewModel = viewModel()
            activeViewModel = musicViewModel
            val appearanceMode by remember(musicViewModel) {
                musicViewModel.uiState.map { it.appearanceMode }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = AppearanceMode.LIGHT)
            val accentColor by remember(musicViewModel) {
                musicViewModel.uiState.map { it.themeAccentColor }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = com.royalyt.music.data.local.ThemeAccentColor.BLUE)
            val activeMediaMode by remember(musicViewModel) {
                musicViewModel.uiState.map { it.activePlayerMediaMode }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = PlayerMediaMode.MP3)
            val activeRoute by remember(musicViewModel) {
                musicViewModel.uiState.map { it.fullScreenRoute }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = FullScreenRoute.NONE)
            val pipPlaybackSlice by remember(musicViewModel) {
                musicViewModel.playbackState
                    .map { it.isPlaying to it.currentTrack?.id }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = false to null)
            val isPipPlaying = pipPlaybackSlice.first
            val pipTrackId = pipPlaybackSlice.second

            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (appearanceMode) {
                AppearanceMode.LIGHT -> false
                AppearanceMode.DARK -> true
                AppearanceMode.SYSTEM -> systemDark
            }

            // SN-10: Dispatch any incoming YouTube deep link or shared URL directly into Royal YT Music
            LaunchedEffect(pendingDeepLinkUrl, pendingOpenFullPlayer) {
                val url = pendingDeepLinkUrl
                if (!url.isNullOrBlank()) {
                    pendingDeepLinkUrl = null
                    musicViewModel.handleIncomingYouTubeUrl(url)
                }
                if (pendingOpenFullPlayer) {
                    pendingOpenFullPlayer = false
                    musicViewModel.setFullPlayerOpen(true)
                }
            }

            LaunchedEffect(useDarkTheme) {
                val style = if (useDarkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = style,
                    navigationBarStyle = style
                )
            }

            // Keep Android 8+ Picture-in-Picture RemoteActions & Android 12+ auto-enter synced
            LaunchedEffect(isPipPlaying, pipTrackId, activeMediaMode, activeRoute) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isPipSupported()) {
                    val shouldAutoEnter = canAutoEnterMp4Pip()
                    try {
                        setPictureInPictureParams(
                            buildVideoPipParams(
                                isPlaying = isPipPlaying,
                                autoEnterEnabled = shouldAutoEnter
                            )
                        )
                    } catch (_: Exception) {
                    }
                }
            }

            RoyalYtMusicTheme(
                darkTheme = useDarkTheme,
                accentColor = accentColor
            ) {
                RoyalYtMusicApp(
                    viewModel = musicViewModel,
                    isInPipMode = isInPipModeState,
                    onEnterPipMode = { enterMp4PictureInPictureMode() },
                    notificationResumeTick = notificationPermissionResumeTick
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(FloatingPopupWindowService.EXTRA_OPEN_FULL_PLAYER, false)) {
            activeViewModel?.setFullPlayerOpen(true)
        }
        val url = extractYouTubeUrlFromIntent(intent)
        if (!url.isNullOrBlank()) {
            val vm = activeViewModel
            if (vm != null) {
                vm.handleIncomingYouTubeUrl(url)
            } else {
                pendingDeepLinkUrl = url
            }
        }
    }

    private fun extractYouTubeUrlFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        val rawCandidate = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty().take(4096)
                Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
                    .find(sharedText)?.value
            }
            else -> null
        } ?: return null

        val trimmed = rawCandidate.trim()
        if (trimmed.isEmpty() || trimmed.length > 2048) return null
        return try {
            val parsed = Uri.parse(trimmed)
            val scheme = parsed.scheme?.lowercase()
            val host = parsed.host?.lowercase()
            if ((scheme == "http" || scheme == "https") && !host.isNullOrBlank() && host.contains('.')) {
                trimmed
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun onProvideAssistContent(outContent: AssistContent?) {
        super.onProvideAssistContent(outContent)
        if (outContent != null) {
            outContent.webUri = null
            outContent.structuredData = null
            outContent.clipData = null
        }
    }

    override fun onStart() {
        super.onStart()
        FloatingPopupWindowService.dismissPopup(this)
        activeViewModel?.onAppForegroundChanged(true)
    }

    override fun onResume() {
        super.onResume()
        notificationPermissionResumeTick++
        AdManager.registerActivity(this)
    }

    override fun onPause() {
        AdManager.clearActivity(this)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            activeViewModel?.onAppForegroundChanged(false)
        }
    }

    override fun onDestroy() {
        AdManager.clearActivity(this)
        if (pipReceiverRegistered) {
            try {
                unregisterReceiver(pipActionReceiver)
            } catch (_: Exception) {
            }
            pipReceiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (canAutoEnterMp4Pip()) {
            enterMp4PictureInPictureMode()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState = isInPictureInPictureMode
        activeViewModel?.setPipModeActive(isInPictureInPictureMode)
    }

    private fun isPipSupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    private fun canAutoEnterMp4Pip(): Boolean {
        val vm = activeViewModel ?: return false
        val ui = vm.uiState.value
        val pb = vm.playbackState.value
        return pb.currentTrack != null &&
            pb.isPlaying &&
            ui.activePlayerMediaMode == PlayerMediaMode.MP4 &&
            ui.fullScreenRoute == FullScreenRoute.NOW_PLAYING
    }

    private fun enterMp4PictureInPictureMode() {
        if (!isPipSupported()) return
        val vm = activeViewModel ?: return
        val pb = vm.playbackState.value
        if (pb.currentTrack == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                // Ensure Now Playing + MP4 mode is active before entering PiP
                if (vm.uiState.value.activePlayerMediaMode != PlayerMediaMode.MP4) {
                    vm.setActivePlayerMediaMode(PlayerMediaMode.MP4)
                }
                if (vm.uiState.value.fullScreenRoute != FullScreenRoute.NOW_PLAYING) {
                    vm.setFullPlayerOpen(true)
                }
                enterPictureInPictureMode(
                    buildVideoPipParams(
                        isPlaying = pb.isPlaying,
                        autoEnterEnabled = true
                    )
                )
            } catch (_: Exception) {
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildVideoPipParams(
        isPlaying: Boolean,
        autoEnterEnabled: Boolean
    ): PictureInPictureParams {
        val prevAction = RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_media_previous),
            "Previous",
            "Previous track",
            pipPendingIntent(ACTION_PIP_PREV, 901)
        )
        val toggleIcon = if (isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val toggleLabel = if (isPlaying) "Pause" else "Play"
        val toggleAction = RemoteAction(
            Icon.createWithResource(this, toggleIcon),
            toggleLabel,
            toggleLabel,
            pipPendingIntent(ACTION_PIP_TOGGLE, 902)
        )
        val nextAction = RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_media_next),
            "Next",
            "Next track",
            pipPendingIntent(ACTION_PIP_NEXT, 903)
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(prevAction, toggleAction, nextAction))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnterEnabled)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun pipPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(action).setPackage(packageName)
        return PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun registerPipControlReceiver() {
        if (pipReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(ACTION_PIP_PREV)
                addAction(ACTION_PIP_TOGGLE)
                addAction(ACTION_PIP_NEXT)
            }
            ContextCompat.registerReceiver(
                this,
                pipActionReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            pipReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun configureHighRefreshRate() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val dm = getSystemService(DisplayManager::class.java)
                val targetDisplay = dm?.getDisplay(Display.DEFAULT_DISPLAY) ?: display
                val currentMode = targetDisplay?.mode
                val bestMode = targetDisplay?.supportedModes
                    ?.filter {
                        currentMode == null ||
                            (it.physicalWidth == currentMode.physicalWidth &&
                                it.physicalHeight == currentMode.physicalHeight)
                    }
                    ?.maxByOrNull { it.refreshRate }
                    ?: targetDisplay?.supportedModes?.maxByOrNull { it.refreshRate }
                if (bestMode != null) {
                    window.attributes = window.attributes.apply {
                        preferredDisplayModeId = bestMode.modeId
                        preferredRefreshRate = bestMode.refreshRate
                    }
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                window.attributes = window.attributes.apply {
                    preferredRefreshRate = 120f
                }
            }
        }
    }

    private fun configureSmoothSplashTransition() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                splashScreen.setOnExitAnimationListener { splashScreenView ->
                    splashScreenView.animate()
                        .alpha(0f)
                        .scaleX(1.04f)
                        .scaleY(1.04f)
                        .setDuration(220L)
                        .withEndAction { splashScreenView.remove() }
                        .start()
                }
            }
        }
    }
}
