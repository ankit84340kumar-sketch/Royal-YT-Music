package com.royalyt.music.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.royalyt.music.R
import com.royalyt.music.ui.theme.AmberWarning
import com.royalyt.music.ui.theme.EmeraldOffline

/**
 * Lightweight 120 FPS iPhone-style Frosted White / Liquid Water Glass surface.
 * Uses pure translucent gradient + hairline specular border (zero real-time GPU blur shader stalls).
 */
@Composable
internal fun Modifier.frostedGlassBar(isTopBar: Boolean): Modifier {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val glassBrush = androidx.compose.runtime.remember(isDark, isTopBar) {
        if (isDark) {
            if (isTopBar) {
                Brush.verticalGradient(
                    colors = listOf(Color(0xD90E1117), Color(0xBD090B0F))
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(Color(0xBD090B0F), Color(0xDF0E1117))
                )
            }
        } else {
            if (isTopBar) {
                Brush.verticalGradient(
                    colors = listOf(Color(0xDEFFFFFF), Color(0xC2F1F6FF))
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(Color(0xC0F1F6FF), Color(0xE2FFFFFF))
                )
            }
        }
    }
    val edgeHighlight = if (isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.90f)
    val hairlineBorder = if (isDark) Color.White.copy(alpha = 0.10f) else Color(0x3D94ADD4)

    return this
        .background(glassBrush)
        .drawBehind {
            val stroke = 1.dp.toPx()
            if (isTopBar) {
                drawLine(
                    color = edgeHighlight,
                    start = Offset(0f, size.height - stroke * 1.5f),
                    end = Offset(size.width, size.height - stroke * 1.5f),
                    strokeWidth = stroke
                )
                drawLine(
                    color = hairlineBorder,
                    start = Offset(0f, size.height - stroke * 0.5f),
                    end = Offset(size.width, size.height - stroke * 0.5f),
                    strokeWidth = stroke
                )
            } else {
                drawLine(
                    color = hairlineBorder,
                    start = Offset(0f, stroke * 0.5f),
                    end = Offset(size.width, stroke * 0.5f),
                    strokeWidth = stroke
                )
                drawLine(
                    color = edgeHighlight,
                    start = Offset(0f, stroke * 1.5f),
                    end = Offset(size.width, stroke * 1.5f),
                    strokeWidth = stroke
                )
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoyalTopAppBar(
    isOnline: Boolean,
    connectionLabel: String,
    notificationCount: Int,
    profileInitials: String,
    profileAvatarUrl: String?,
    onSearchClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    onProfileClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TopAppBar(
        modifier = modifier.frostedGlassBar(isTopBar = true),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.onBackground
        ),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.royal_yt_logo),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(
                                    color = if (isOnline) EmeraldOffline else AmberWarning,
                                    shape = CircleShape
                                )
                        )
                        Text(
                            text = if (isOnline) connectionLabel else "Offline Mode",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        actions = {
            IconButton(
                onClick = onSearchClick,
                modifier = Modifier.testTag("top_search_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search music and videos"
                )
            }
            IconButton(
                onClick = onNotificationsClick,
                modifier = Modifier.testTag("top_notifications_button")
            ) {
                Box {
                    Icon(
                        imageVector = Icons.Rounded.Notifications,
                        contentDescription = "Notifications"
                    )
                    if (notificationCount > 0) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .align(Alignment.TopEnd)
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                        )
                    }
                }
            }
            IconButton(
                onClick = onProfileClick,
                modifier = Modifier.testTag("top_profile_button")
            ) {
                if (!profileAvatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = profileAvatarUrl,
                        contentDescription = "Open profile",
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = profileInitials.take(1).uppercase().ifBlank { "G" },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            IconButton(
                onClick = onSettingsClick,
                modifier = Modifier.testTag("top_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Open settings"
                )
            }
        }
    )
}

/**
 * Home Top Bar (Left: logo + title + live network dot; Right: Search & Notifications only).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeTopBar(
    isOnline: Boolean,
    connectionLabel: String,
    notificationCount: Int,
    onSearchClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TopAppBar(
        modifier = modifier.frostedGlassBar(isTopBar = true),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.onBackground
        ),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.royal_yt_logo),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(
                                    color = if (isOnline) EmeraldOffline else AmberWarning,
                                    shape = CircleShape
                                )
                        )
                        Text(
                            text = if (isOnline) connectionLabel.ifBlank { "Online" } else "Offline",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        actions = {
            IconButton(
                onClick = onSearchClick,
                modifier = Modifier.testTag("home_search_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search music and videos",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            IconButton(
                onClick = onNotificationsClick,
                modifier = Modifier.testTag("home_notifications_button")
            ) {
                Box {
                    Icon(
                        imageVector = Icons.Rounded.Notifications,
                        contentDescription = "Notifications",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                    if (notificationCount > 0) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .align(Alignment.TopEnd)
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                        )
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SectionTopBar(
    title: String,
    notificationCount: Int = 0,
    profileInitials: String? = null,
    profileAvatarUrl: String? = null,
    onSearchClick: (() -> Unit)? = null,
    onNotificationsClick: (() -> Unit)? = null,
    onSettingsClick: (() -> Unit)? = null,
    onProfileClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    TopAppBar(
        modifier = modifier.frostedGlassBar(isTopBar = true),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.onBackground
        ),
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        actions = {
            if (onSearchClick != null) {
                IconButton(
                    onClick = onSearchClick,
                    modifier = Modifier.testTag("section_search_button")
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = "Search")
                }
            }
            if (onNotificationsClick != null) {
                IconButton(
                    onClick = onNotificationsClick,
                    modifier = Modifier.testTag("section_notifications_button")
                ) {
                    Box {
                        Icon(Icons.Rounded.Notifications, contentDescription = "Notifications")
                        if (notificationCount > 0) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .align(Alignment.TopEnd)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                            )
                        }
                    }
                }
            }
            if (onSettingsClick != null) {
                IconButton(
                    onClick = onSettingsClick,
                    modifier = Modifier.testTag("section_settings_button")
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                }
            }
            if (onProfileClick != null) {
                IconButton(
                    onClick = onProfileClick,
                    modifier = Modifier.testTag("section_profile_avatar_button")
                ) {
                    if (!profileAvatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = profileAvatarUrl,
                            contentDescription = "Google account",
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = profileInitials.orEmpty().take(1).uppercase().ifBlank { "G" },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    )
}
