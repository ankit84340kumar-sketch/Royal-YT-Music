package com.royalyt.music.ui.components

import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.royalyt.music.R
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.service.playback.PlaybackServiceState
import kotlinx.coroutines.launch
import kotlin.math.abs

private enum class DockedEdge { NONE, LEFT, RIGHT }

/**
 * SN1 & SN2: 120 FPS Floating Draggable Mini-Player Box (`graphicsLayer` + `Spring`).
 * - Strictly separates single-tap (`onOpenFullPlayer`) from drag gestures.
 * - Dragging Left or Right NEVER opens fullscreen.
 * - Dragging/pushing to the Left or Right edge docks into the arrow handle (`>` / `<`)
 *   and IMMEDIATELY pauses playback.
 * - Tapping `X` closes/dismisses completely.
 * - Tapping `Play / Pause` toggles playback.
 */
@Composable
fun FloatingMiniPlayerBox(
    track: TrackEntity,
    playbackState: PlaybackServiceState,
    isVideoMode: Boolean = false,
    onAttachVideoSurface: (SurfaceView?) -> Unit = {},
    onDetachVideoSurface: (SurfaceView?) -> Unit = {},
    onOpenFullPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPausePlayback: () -> Unit = { if (playbackState.isPlaying) onTogglePlayPause() },
    onClose: () -> Unit,
    extraBottomMarginDp: androidx.compose.ui.unit.Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    val boxWidthDp = 216.dp
    val boxHeightDp = 122.dp
    val handleWidthDp = 48.dp
    val handleHeightDp = 64.dp
    val edgePaddingDp = 12.dp
    val topMarginDp = 64.dp
    val bottomMarginDp = 92.dp + extraBottomMarginDp

    var dockedEdge by remember { mutableStateOf(DockedEdge.NONE) }
    var initializedPosition by remember { mutableStateOf(false) }

    LaunchedEffect(track.id) {
        dockedEdge = DockedEdge.NONE
    }

    val posX = remember { Animatable(0f) }
    val posY = remember { Animatable(0f) }
    val springSpec = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
    }

    val progress = if (playbackState.durationMs > 0L) {
        (playbackState.currentPositionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val parentW = with(density) { maxWidth.toPx() }
        val parentH = with(density) { maxHeight.toPx() }
        val boxW = with(density) { boxWidthDp.toPx() }
        val boxH = with(density) { boxHeightDp.toPx() }
        val handleW = with(density) { handleWidthDp.toPx() }
        val handleH = with(density) { handleHeightDp.toPx() }
        val pad = with(density) { edgePaddingDp.toPx() }
        val minTop = with(density) { topMarginDp.toPx() }
        val maxBottom = (parentH - boxH - with(density) { bottomMarginDp.toPx() }).coerceAtLeast(minTop)
        val maxRight = (parentW - boxW - pad).coerceAtLeast(pad)

        LaunchedEffect(parentW, parentH, maxBottom) {
            if (!initializedPosition && parentW > 0f && parentH > 0f) {
                posX.snapTo(maxRight)
                posY.snapTo(maxBottom)
                initializedPosition = true
            } else if (initializedPosition) {
                posX.snapTo(posX.value.coerceIn(pad, maxRight))
                posY.snapTo(posY.value.coerceIn(minTop, maxBottom))
            }
        }

        // Docked Edge Arrow Handle (`>` on left edge, `<` on right edge)
        AnimatedVisibility(
            visible = dockedEdge != DockedEdge.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.graphicsLayer {
                val handleY = (posY.value.coerceIn(minTop, maxBottom) + (boxH - handleH) / 2f)
                    .coerceIn(minTop, (parentH - handleH).coerceAtLeast(minTop))
                translationX = if (dockedEdge == DockedEdge.LEFT) 0f else (parentW - handleW).coerceAtLeast(0f)
                translationY = handleY
            }
        ) {
            Surface(
                modifier = Modifier
                    .width(handleWidthDp)
                    .height(handleHeightDp)
                    .clickable {
                        val restoreX = if (dockedEdge == DockedEdge.LEFT) pad else maxRight
                        dockedEdge = DockedEdge.NONE
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch { posX.animateTo(restoreX, springSpec) }
                    }
                    .testTag("floating_mini_restore_handle"),
                shape = if (dockedEdge == DockedEdge.LEFT) {
                    RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)
                } else {
                    RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
                },
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.94f),
                shadowElevation = 8.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (dockedEdge == DockedEdge.LEFT) {
                            Icons.Rounded.ChevronRight
                        } else {
                            Icons.Rounded.ChevronLeft
                        },
                        contentDescription = "Restore mini player",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }

        // 120 FPS Draggable Floating Video/Artwork Box (`graphicsLayer` only — zero layout thrash)
        AnimatedVisibility(
            visible = dockedEdge == DockedEdge.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.graphicsLayer {
                translationX = posX.value
                translationY = posY.value
            }
        ) {
            Surface(
                modifier = Modifier
                    .width(boxWidthDp)
                    .height(boxHeightDp)
                    // SN2: Strictly separate single-tap from horizontal/vertical drag
                    .pointerInput(onOpenFullPlayer) {
                        detectTapGestures(
                            onTap = { onOpenFullPlayer() }
                        )
                    }
                    .pointerInput(parentW, parentH, onPausePlayback) {
                        var totalDragX = 0f
                        var totalDragY = 0f
                        val velocityTracker = VelocityTracker()
                        detectDragGestures(
                            onDragStart = {
                                totalDragX = 0f
                                totalDragY = 0f
                                velocityTracker.resetTracking()
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                totalDragX += dragAmount.x
                                totalDragY += dragAmount.y
                                scope.launch {
                                    posX.snapTo(posX.value + dragAmount.x)
                                    posY.snapTo((posY.value + dragAmount.y).coerceIn(minTop, maxBottom))
                                }
                            },
                            onDragEnd = {
                                val velocity = velocityTracker.calculateVelocity()
                                val vx = velocity.x
                                val vy = velocity.y

                                val dockThresholdPx = boxW * 0.30f
                                val pushedPastLeftEdge = posX.value < -dockThresholdPx ||
                                    (vx < -850f && abs(vx) > abs(vy) * 1.15f && totalDragX < -boxW * 0.2f)
                                val pushedPastRightEdge = (posX.value + boxW) > (parentW + dockThresholdPx) ||
                                    (vx > 850f && abs(vx) > abs(vy) * 1.15f && totalDragX > boxW * 0.2f)

                                when {
                                    // SN1: Dragging to Left edge docks into `>` handle & pauses immediately
                                    pushedPastLeftEdge -> {
                                        dockedEdge = DockedEdge.LEFT
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onPausePlayback()
                                        scope.launch { posX.animateTo(pad, springSpec) }
                                    }
                                    // SN1: Dragging to Right edge docks into `<` handle & pauses immediately
                                    pushedPastRightEdge -> {
                                        dockedEdge = DockedEdge.RIGHT
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onPausePlayback()
                                        scope.launch { posX.animateTo(maxRight, springSpec) }
                                    }
                                    // Vertical fling Up -> snap to top corner
                                    vy < -650f || (totalDragY < -boxH * 0.45f && abs(vy) >= abs(vx)) -> {
                                        val targetX = if (posX.value + boxW / 2f < parentW / 2f) pad else maxRight
                                        scope.launch {
                                            launch { posX.animateTo(targetX, springSpec) }
                                            launch { posY.animateTo(minTop, springSpec) }
                                        }
                                    }
                                    // Vertical fling Down -> snap to bottom corner
                                    vy > 650f || (totalDragY > boxH * 0.45f && abs(vy) >= abs(vx)) -> {
                                        val targetX = if (posX.value + boxW / 2f < parentW / 2f) pad else maxRight
                                        scope.launch {
                                            launch { posX.animateTo(targetX, springSpec) }
                                            launch { posY.animateTo(maxBottom, springSpec) }
                                        }
                                    }
                                    else -> {
                                        val targetX = if (posX.value + boxW / 2f < parentW / 2f) pad else maxRight
                                        val targetY = posY.value.coerceIn(minTop, maxBottom)
                                        scope.launch {
                                            launch { posX.animateTo(targetX, springSpec) }
                                            launch { posY.animateTo(targetY, springSpec) }
                                        }
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    launch { posX.animateTo(posX.value.coerceIn(pad, maxRight), springSpec) }
                                    launch { posY.animateTo(posY.value.coerceIn(minTop, maxBottom), springSpec) }
                                }
                            }
                        )
                    }
                    .testTag("floating_mini_player_box"),
                shape = RoundedCornerShape(14.dp),
                color = Color.Black,
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                shadowElevation = 10.dp
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (isVideoMode) {
                        var heldMiniSurface by remember { mutableStateOf<SurfaceView?>(null) }
                        DisposableEffect(track.id) {
                            onDispose {
                                heldMiniSurface?.let { onDetachVideoSurface(it) }
                            }
                        }
                        AndroidView(
                            factory = { ctx ->
                                SurfaceView(ctx).also { sv ->
                                    heldMiniSurface = sv
                                    onAttachVideoSurface(sv)
                                }
                            },
                            update = { sv -> onAttachVideoSurface(sv) },
                            modifier = Modifier.fillMaxSize()
                        )
                        // SN10: Keep crisp thumbnail visible until the first video frame renders
                        if (!playbackState.hasRenderedFirstFrame) {
                            AsyncImage(
                                model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                                contentDescription = track.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                    } else {
                        AsyncImage(
                            model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                            contentDescription = track.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }

                    // Subtle scrim for crisp button contrast
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.35f),
                                        Color.Black.copy(alpha = 0.16f),
                                        Color.Black.copy(alpha = 0.65f)
                                    )
                                )
                            )
                    )

                    // Close (X) button
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .testTag("mini_player_close")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.62f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close floating player",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    // Center Play / Pause / Buffering
                    Box(
                        modifier = Modifier.align(Alignment.Center),
                        contentAlignment = Alignment.Center
                    ) {
                        if (playbackState.isBuffering) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.58f)),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                    color = Color.White
                                )
                            }
                        } else {
                            IconButton(
                                onClick = onTogglePlayPause,
                                modifier = Modifier.testTag("mini_player_play_pause")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.62f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (playbackState.isPlaying) {
                                            Icons.Rounded.Pause
                                        } else {
                                            Icons.Rounded.PlayArrow
                                        },
                                        contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Minimal title strip + thin progress bar
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.5.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.25f)
                    )
                }
            }
        }
    }
}
