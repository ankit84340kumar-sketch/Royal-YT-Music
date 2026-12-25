package com.royalyt.music.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Custom Royal YT Music branded Refresh pill button for the Home feed.
 * Uses GPU-only rotation via graphicsLayer for smooth 120 FPS animation.
 */
@Composable
fun RoyalRefreshButton(
    isRefreshing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val rotation = if (isRefreshing) {
        val transition = rememberInfiniteTransition(label = "royal_refresh_spin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 720, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "royal_refresh_angle"
        )
        angle
    } else {
        0f
    }

    val primary = MaterialTheme.colorScheme.primary
    val gradient = Brush.horizontalGradient(
        colors = listOf(primary, primary.copy(alpha = 0.82f))
    )

    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(enabled = !isRefreshing) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .testTag("royal_home_refresh_button"),
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
    ) {
        Box(
            modifier = Modifier
                .background(gradient)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh Home Feed",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = rotation }
                )
                Text(
                    text = if (isRefreshing) "Refreshing" else "Refresh",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}

/**
 * Custom Royal YT Music Pull-to-Refresh indicator styled as a lightweight frosted pill
 * (replaces generic default Material spinner).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoyalPullRefreshIndicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier
) {
    val pullFraction = state.distanceFraction.coerceIn(0f, 1.4f)
    if (!isRefreshing && pullFraction <= 0.02f) return

    val spinAngle = if (isRefreshing) {
        val transition = rememberInfiniteTransition(label = "royal_pull_spin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 700, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "royal_pull_angle"
        )
        angle
    } else {
        pullFraction * 270f
    }

    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier
            .graphicsLayer {
                translationY = (pullFraction * 28f).coerceAtMost(36f)
                alpha = if (isRefreshing) 1f else (pullFraction * 1.4f).coerceIn(0f, 1f)
                val sc = if (isRefreshing) 1f else (0.78f + pullFraction * 0.22f).coerceIn(0.78f, 1f)
                scaleX = sc
                scaleY = sc
            }
            .testTag("royal_pull_refresh_indicator"),
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, primary.copy(alpha = 0.35f)),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .background(primary.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refreshing",
                    tint = primary,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = spinAngle }
                )
            }
            Text(
                text = when {
                    isRefreshing -> "Loading fresh songs..."
                    pullFraction >= 1f -> "Release to refresh"
                    else -> "Pull for fresh songs"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
