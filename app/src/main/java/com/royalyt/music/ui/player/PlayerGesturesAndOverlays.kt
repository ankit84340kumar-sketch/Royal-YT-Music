package com.royalyt.music.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.royalyt.music.service.playback.SubtitleStyleSettings
import kotlinx.coroutines.launch
import java.util.Locale

private val FORWARD_SPEED_STEPS_ONLINE = floatArrayOf(2.0f, 2.5f, 3.0f, 4.0f)
private val FORWARD_SPEED_STEPS_LOCAL = floatArrayOf(2.0f, 2.5f, 3.0f, 4.0f, 5.0f, 5.5f)
private val REWIND_SPEED_STEPS = floatArrayOf(2.0f, 2.5f, 3.0f, 4.0f, 5.0f)

/**
 * SN3 & SN4: Maps horizontal drag distance (in px) to stepped Telegram-style speed levels.
 * Online streams cap at 4.0x; local/downloaded videos scale up to 5.5x forward and 5.0x rewind.
 */
fun computeTelegramForwardSpeed(dragRightPx: Float, isLocalOrOffline: Boolean): Float {
    val steps = if (isLocalOrOffline) FORWARD_SPEED_STEPS_LOCAL else FORWARD_SPEED_STEPS_ONLINE
    val idx = (dragRightPx.coerceAtLeast(0f) / 68f).toInt().coerceIn(0, steps.lastIndex)
    return steps[idx]
}

fun computeTelegramRewindSpeed(dragLeftPx: Float): Float {
    val idx = (dragLeftPx.coerceAtLeast(0f) / 68f).toInt().coerceIn(0, REWIND_SPEED_STEPS.lastIndex)
    return REWIND_SPEED_STEPS[idx]
}

/**
 * SN1 (4): iPhone / MX Player-style vertical pill slider for Brightness (left) and Volume (right).
 */
@Composable
fun VerticalLevelPillHud(
    kind: String,
    percent: Int,
    modifier: Modifier = Modifier
) {
    val clamped = percent.coerceIn(0, 100)
    val fraction = clamped / 100f
    Surface(
        modifier = modifier
            .width(44.dp)
            .testTag("player_vertical_hud_$kind"),
        shape = RoundedCornerShape(22.dp),
        color = Color.Black.copy(alpha = 0.78f),
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (kind == "brightness") Icons.Rounded.BrightnessHigh else Icons.Rounded.VolumeUp,
                contentDescription = kind,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(92.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = 0.25f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(fraction.coerceAtLeast(0.03f))
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            if (kind == "brightness") Color(0xFFFFD54F)
                            else MaterialTheme.colorScheme.primary
                        )
                )
            }
            Text(
                text = "$clamped",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
    }
}

/**
 * SN4 (2): Top-center floating dark speed pill badge (e.g., `2.5x >>` or `<< 3.0x`).
 */
@Composable
fun DynamicSpeedPillBadge(
    speed: Float,
    isRewind: Boolean,
    isMutedHighSpeed: Boolean,
    modifier: Modifier = Modifier
) {
    val speedLabel = String.format(Locale.US, "%.1fx", speed)
    val badgeText = if (isRewind) "<< $speedLabel" else "$speedLabel >>"
    Surface(
        modifier = modifier.testTag("player_dynamic_speed_badge"),
        shape = RoundedCornerShape(18.dp),
        color = Color.Black.copy(alpha = 0.86f),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            if (isMutedHighSpeed) {
                Text(
                    text = "Muted",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
        }
    }
}

/**
 * SN1 (4): Crisp circular ripple `« 15s` / `15s »` double-tap seek overlay
 * with cumulative seconds (`+30s`, `+45s`) fading smoothly over ~0.8s.
 */
@Composable
fun DoubleTapSeekRippleOverlay(
    isForward: Boolean,
    cumulativeSeconds: Int,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible && cumulativeSeconds > 0,
        enter = fadeIn(tween(110)) + scaleIn(tween(140), initialScale = 0.82f),
        exit = fadeOut(tween(260)),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(116.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.28f),
                            Color.Black.copy(alpha = 0.52f)
                        )
                    )
                )
                .testTag(if (isForward) "player_double_tap_forward_ripple" else "player_double_tap_rewind_ripple"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = if (isForward) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                    contentDescription = if (isForward) "Forward ${cumulativeSeconds}s" else "Rewind ${cumulativeSeconds}s",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
                Text(
                    text = if (isForward) "${cumulativeSeconds}s »" else "« ${cumulativeSeconds}s",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

/**
 * SN1 (3) & SN2: Horizontal Right → Left "Slide to Unlock" bar to prevent accidental touches.
 * Fires subtle haptic feedback and calls [onUnlock] when dragged at least 72% to the left.
 */
@Composable
fun RightToLeftSlideToUnlockBar(
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val thumbSizeDp = 48.dp
    val trackHeightDp = 56.dp
    val dragOffsetX = remember { Animatable(0f) } // negative = sliding Right -> Left
    var didUnlock by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .width(248.dp)
            .height(trackHeightDp)
            .testTag("player_slide_to_unlock_bar")
    ) {
        val maxTravelPx = with(density) { (maxWidth - thumbSizeDp - 8.dp).toPx() }.coerceAtLeast(1f)
        val progress = (-dragOffsetX.value / maxTravelPx).coerceIn(0f, 1f)

        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(999.dp),
            color = Color.Black.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
            shadowElevation = 8.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 16.dp)
                        .graphicsLayer { alpha = (1f - progress * 1.25f).coerceIn(0.15f, 1f) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Slide left to unlock",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }

                // Right-side draggable unlock knob (slides Right -> Left)
                Surface(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(thumbSizeDp)
                        .graphicsLayer {
                            translationX = dragOffsetX.value.coerceIn(-maxTravelPx, 0f)
                        }
                        .pointerInput(maxTravelPx) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (!didUnlock) {
                                        if (-dragOffsetX.value >= maxTravelPx * 0.70f) {
                                            didUnlock = true
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onUnlock()
                                        } else {
                                            scope.launch {
                                                dragOffsetX.animateTo(
                                                    0f,
                                                    spring(dampingRatio = Spring.DampingRatioMediumBouncy)
                                                )
                                            }
                                        }
                                    }
                                },
                                onDragCancel = {
                                    scope.launch {
                                        dragOffsetX.animateTo(
                                            0f,
                                            spring(dampingRatio = Spring.DampingRatioMediumBouncy)
                                        )
                                    }
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    if (didUnlock) return@detectHorizontalDragGestures
                                    change.consume()
                                    val next = (dragOffsetX.value + dragAmount).coerceIn(-maxTravelPx, 0f)
                                    scope.launch { dragOffsetX.snapTo(next) }
                                    if (-next >= maxTravelPx * 0.88f) {
                                        didUnlock = true
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onUnlock()
                                    }
                                }
                            )
                        }
                        .testTag("player_unlock_slider_thumb"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.LockOpen,
                            contentDescription = "Slide left to unlock screen",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * SN6 & SN9: Crisp subtitle caption overlay supporting Top/Middle/Bottom positions,
 * custom font size, custom text color, semi-transparent dark backdrop, and text shadow
 * so any chosen color stays readable over bright video scenes.
 */
@Composable
fun SubtitleOverlayText(
    text: String,
    styleSettings: SubtitleStyleSettings,
    modifier: Modifier = Modifier
) {
    if (text.isBlank()) return
    val alignment = when (styleSettings.position) {
        com.royalyt.music.data.local.CaptionPositionOption.TOP -> Alignment.TopCenter
        com.royalyt.music.data.local.CaptionPositionOption.MIDDLE -> Alignment.Center
        com.royalyt.music.data.local.CaptionPositionOption.BOTTOM -> Alignment.BottomCenter
    }
    val topPad = if (styleSettings.position == com.royalyt.music.data.local.CaptionPositionOption.TOP) 48.dp else 0.dp
    val bottomPad = if (styleSettings.position == com.royalyt.music.data.local.CaptionPositionOption.BOTTOM) {
        styleSettings.bottomMarginDp.dp
    } else {
        0.dp
    }
    val captionColor = Color(styleSettings.textColorHex.toInt())

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = topPad, bottom = bottomPad),
        contentAlignment = alignment
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = styleSettings.backgroundOpacity.coerceIn(0.25f, 1f)))
                .padding(horizontal = 10.dp, vertical = 4.dp)
                .testTag("player_subtitle_overlay")
        ) {
            Text(
                text = text,
                style = androidx.compose.ui.text.TextStyle(
                    fontSize = styleSettings.fontSizeSp.sp,
                    lineHeight = (styleSettings.fontSizeSp + 4f).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = captionColor,
                    textAlign = TextAlign.Center,
                    shadow = androidx.compose.ui.graphics.Shadow(
                        color = Color.Black.copy(alpha = 0.85f),
                        offset = androidx.compose.ui.geometry.Offset(1.5f, 1.5f),
                        blurRadius = 3f
                    )
                )
            )
        }
    }
}
