package com.royalyt.music.service.playback

import android.animation.ValueAnimator
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.royalyt.music.MainActivity
import com.royalyt.music.util.permissions.PermissionGateHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * SN1, SN2, SN29: True Draggable & Resizable Floating Video Popup Player over other apps
 * using WindowManager + SurfaceView bound cleanly to AudioPlaybackService.
 */
class FloatingPopupWindowService : Service() {

    companion object {
        const val ACTION_SHOW_POPUP = "com.royalyt.music.popup.ACTION_SHOW"
        const val ACTION_DISMISS_POPUP = "com.royalyt.music.popup.ACTION_DISMISS"
        const val EXTRA_OPEN_FULL_PLAYER = "com.royalyt.music.extra.OPEN_FULL_PLAYER"

        fun showPopup(context: Context) {
            val intent = Intent(context, FloatingPopupWindowService::class.java).apply {
                action = ACTION_SHOW_POPUP
            }
            runCatching { context.startService(intent) }
        }

        fun dismissPopup(context: Context) {
            val intent = Intent(context, FloatingPopupWindowService::class.java).apply {
                action = ACTION_DISMISS_POPUP
            }
            runCatching { context.stopService(intent) }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var windowManager: WindowManager? = null
    private var overlayRoot: FrameLayout? = null
    private var videoSurfaceView: SurfaceView? = null
    private var controlsOverlay: FrameLayout? = null
    private var playPauseBtn: ImageButton? = null
    private var titleLabel: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var playbackService: AudioPlaybackService? = null
    private var isBound = false
    private var stateObserverJob: Job? = null
    private var autoHideControlsJob: Job? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? AudioPlaybackService.LocalBinder ?: return
            val bound = binder.getService()
            playbackService = bound
            isBound = true
            bound.setFloatingPopupShowing(true)
            bound.setPreferVideoStream(true, reloadCurrentIfNeeded = false)
            videoSurfaceView?.let { bound.attachOfflineVideoSurface(it) }
            observePlaybackState()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            playbackService = null
            isBound = false
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISMISS_POPUP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!PermissionGateHelper.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        ensureOverlayCreated()
        bindToPlaybackService()
        return START_NOT_STICKY
    }

    private fun bindToPlaybackService() {
        if (isBound) {
            videoSurfaceView?.let { playbackService?.attachOfflineVideoSurface(it) }
            playbackService?.setFloatingPopupShowing(true)
            return
        }
        val intent = Intent(this, AudioPlaybackService::class.java)
        runCatching { bindService(intent, connection, Context.BIND_AUTO_CREATE) }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun ensureOverlayCreated() {
        if (overlayRoot != null) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: run {
            stopSelf()
            return
        }
        windowManager = wm

        val initialWidth = dp(264)
        val initialHeight = (initialWidth * 9) / 16
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            initialWidth,
            initialHeight,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS.inv().let { 0 },
            PixelFormat.TRANSLUCENT
        ).apply {
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
            gravity = Gravity.TOP or Gravity.START
            x = dp(20)
            y = dp(90)
        }
        layoutParams = params

        val root = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.argb(90, 255, 255, 255))
            }
            clipToOutline = true
            elevation = dp(10).toFloat()
        }

        val surface = SurfaceView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        videoSurfaceView = surface
        root.addView(surface)

        // Overlay HUD Controls (Auto-hide after 3.5s)
        val controls = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.argb(130, 0, 0, 0))
            visibility = View.VISIBLE
        }
        controlsOverlay = controls

        // Top Bar: Track Title + Expand + Close (X)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(4), dp(4))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        val titleTv = TextView(this).apply {
            text = AudioPlaybackService.playbackState.value.currentTrack?.title ?: "Royal YT Music"
            setTextColor(Color.WHITE)
            textSize = 11f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleLabel = titleTv
        topBar.addView(titleTv)

        val expandBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_crop)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = "Expand Full Screen"
            val size = dp(34)
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener {
                val launch = Intent(this@FloatingPopupWindowService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(EXTRA_OPEN_FULL_PLAYER, true)
                }
                runCatching { startActivity(launch) }
                stopSelf()
            }
        }
        topBar.addView(expandBtn)

        val closeBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setColorFilter(Color.WHITE)
            background = null
            contentDescription = "Close Popup"
            val size = dp(34)
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener {
                stopSelf()
            }
        }
        topBar.addView(closeBtn)
        controls.addView(topBar)

        // Center Play/Pause button
        val centerPlayBtn = ImageButton(this).apply {
            val isPlaying = AudioPlaybackService.playbackState.value.isPlaying
            setImageResource(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(170, 20, 20, 24))
            }
            contentDescription = "Play or Pause"
            val btnSize = dp(48)
            layoutParams = FrameLayout.LayoutParams(btnSize, btnSize, Gravity.CENTER)
            setOnClickListener {
                playbackService?.togglePlayPause() ?: run {
                    startService(Intent(this@FloatingPopupWindowService, AudioPlaybackService::class.java).apply {
                        action = AudioPlaybackService.ACTION_TOGGLE
                    })
                }
                scheduleControlsAutoHide()
            }
        }
        playPauseBtn = centerPlayBtn
        controls.addView(centerPlayBtn)

        // Bottom-Right Resize Handle
        val resizeHandle = TextView(this).apply {
            text = "⤢"
            setTextColor(Color.argb(220, 255, 255, 255))
            textSize = 14f
            gravity = Gravity.CENTER
            val hSize = dp(28)
            layoutParams = FrameLayout.LayoutParams(hSize, hSize, Gravity.BOTTOM or Gravity.END)
        }
        resizeHandle.setOnTouchListener(object : View.OnTouchListener {
            private var startTouchX = 0f
            private var startWidth = 0
            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startTouchX = event.rawX
                        startWidth = params.width
                        scheduleControlsAutoHide()
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val deltaX = (event.rawX - startTouchX).toInt()
                        val minW = dp(180)
                        val maxW = dp(380)
                        val nextW = (startWidth + deltaX).coerceIn(minW, maxW)
                        params.width = nextW
                        params.height = (nextW * 9) / 16
                        runCatching { wm.updateViewLayout(root, params) }
                        return true
                    }
                }
                return false
            }
        })
        controls.addView(resizeHandle)

        root.addView(controls)

        // SN57: Pinch-to-resize + Double-tap fullscreen + Drag & Tap on root container
        val expandToFullscreen: () -> Unit = {
            val launch = Intent(this@FloatingPopupWindowService, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_OPEN_FULL_PLAYER, true)
            }
            runCatching { startActivity(launch) }
            stopSelf()
        }

        val scaleDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val minW = dp(160)
                    val maxW = dp(390)
                    val nextW = (params.width * detector.scaleFactor).toInt().coerceIn(minW, maxW)
                    if (nextW != params.width) {
                        params.width = nextW
                        params.height = (nextW * 9) / 16
                        runCatching { wm.updateViewLayout(root, params) }
                    }
                    return true
                }
            }
        )

        val tapDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    toggleControlsVisibility()
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    expandToFullscreen()
                    return true
                }
            }
        )

        root.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var touchX = 0f
            private var touchY = 0f
            private var moved = false
            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                scaleDetector.onTouchEvent(event)
                if (scaleDetector.isInProgress) {
                    moved = true
                    return true
                }
                tapDetector.onTouchEvent(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt()
                        val dy = (event.rawY - touchY).toInt()
                        if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) {
                            moved = true
                            params.x = initialX + dx
                            params.y = initialY + dy
                            runCatching { wm.updateViewLayout(root, params) }
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (moved) {
                            snapToNearestScreenEdge(root, params, wm)
                        }
                        return true
                    }
                }
                return false
            }
        })

        overlayRoot = root
        runCatching { wm.addView(root, params) }.onFailure { stopSelf() }
        scheduleControlsAutoHide()
    }

    private fun snapToNearestScreenEdge(
        root: FrameLayout,
        params: WindowManager.LayoutParams,
        wm: WindowManager
    ) {
        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels.coerceAtLeast(params.width + dp(24))
        val screenH = metrics.heightPixels.coerceAtLeast(params.height + dp(80))
        val edgeMargin = dp(12)
        val centerX = params.x + (params.width / 2)
        val targetX = if (centerX < screenW / 2) {
            edgeMargin
        } else {
            (screenW - params.width - edgeMargin).coerceAtLeast(edgeMargin)
        }
        val minY = dp(40)
        val maxY = (screenH - params.height - dp(64)).coerceAtLeast(minY)
        params.y = params.y.coerceIn(minY, maxY)

        val startX = params.x
        ValueAnimator.ofInt(startX, targetX).apply {
            duration = 170L
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                if (overlayRoot != null && root.isAttachedToWindow) {
                    params.x = animator.animatedValue as Int
                    runCatching { wm.updateViewLayout(root, params) }
                }
            }
            start()
        }
    }

    private fun toggleControlsVisibility() {
        val controls = controlsOverlay ?: return
        if (controls.visibility == View.VISIBLE) {
            controls.visibility = View.GONE
            autoHideControlsJob?.cancel()
        } else {
            controls.visibility = View.VISIBLE
            scheduleControlsAutoHide()
        }
    }

    private fun scheduleControlsAutoHide() {
        autoHideControlsJob?.cancel()
        autoHideControlsJob = serviceScope.launch {
            delay(3_500L)
            controlsOverlay?.visibility = View.GONE
        }
    }

    private fun observePlaybackState() {
        stateObserverJob?.cancel()
        stateObserverJob = serviceScope.launch {
            AudioPlaybackService.playbackState.collect { st ->
                val track = st.currentTrack
                if (track == null) {
                    stopSelf()
                    return@collect
                }
                titleLabel?.text = track.title
                playPauseBtn?.setImageResource(
                    if (st.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                )
            }
        }
    }

    override fun onDestroy() {
        autoHideControlsJob?.cancel()
        stateObserverJob?.cancel()
        videoSurfaceView?.let { sv ->
            playbackService?.detachOfflineVideoSurface(sv)
        }
        playbackService?.setFloatingPopupShowing(false)
        if (isBound) {
            runCatching { unbindService(connection) }
            isBound = false
        }
        playbackService = null
        overlayRoot?.let { root ->
            runCatching { windowManager?.removeViewImmediate(root) }
        }
        overlayRoot = null
        videoSurfaceView = null
        controlsOverlay = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
