package com.royalyt.music.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.royalyt.music.R
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.repository.ChannelMetadataCache
import com.royalyt.music.data.repository.DownloadProgressInfo
import com.royalyt.music.ui.state.HomeFeedCatalogs
import com.royalyt.music.ui.theme.EmeraldOffline

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun YouTubeFeedVideoCard(
    track: TrackEntity,
    isCurrentlyPlaying: Boolean,
    downloadProgress: DownloadProgressInfo?,
    onPlayClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onMoreClick: () -> Unit,
    onArtistClick: (() -> Unit)? = null,
    onLongPressQuickAction: (() -> Unit)? = null,
    isDarkTheme: Boolean = false,
    edgeToEdge: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val cleanVid = remember(track.youtubeVideoId, track.id) {
        track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
    }
    var useStandardFallback by remember(track.id) { androidx.compose.runtime.mutableStateOf(false) }
    val resolvedThumbModel: Any = remember(track.thumbnailUrl, cleanVid, useStandardFallback) {
        when {
            !useStandardFallback && cleanVid.length == 11 && !track.isDownloaded ->
                com.royalyt.music.RoyalThumbnailHelper.hdUrl(cleanVid, track.thumbnailUrl)
            cleanVid.length == 11 && !track.isDownloaded ->
                com.royalyt.music.RoyalThumbnailHelper.standardUrl(cleanVid, track.thumbnailUrl)
            track.thumbnailUrl.isNotBlank() -> track.thumbnailUrl
            else -> R.drawable.royal_yt_logo
        }
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onPlayClick,
                onLongClick = {
                    if (onLongPressQuickAction != null) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPressQuickAction()
                    } else {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onMoreClick()
                    }
                }
            )
            .testTag("feed_card_${track.id}"),
        shape = if (edgeToEdge) RoundedCornerShape(0.dp) else RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                val imageRequest = remember(context, resolvedThumbModel) {
                    ImageRequest.Builder(context)
                        .data(resolvedThumbModel)
                        .size(640, 360)
                        .precision(coil.size.Precision.INEXACT)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = imageRequest,
                    onError = {
                        if (!useStandardFallback && cleanVid.length == 11) {
                            useStandardFallback = true
                        }
                    },
                    contentDescription = track.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                if (isDarkTheme) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.14f))
                    )
                }

                // Top-left Playing / Offline / Category badge
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isCurrentlyPlaying) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "PLAYING",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    if (track.isDownloaded) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color.Black.copy(alpha = 0.72f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Offline saved",
                                    tint = EmeraldOffline,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = track.downloadedMediaType.ifBlank { "Offline" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                // Bottom-right duration / LIVE badge (SN1–SN3: never show fake 3:35 or false LIVE)
                val isLiveTrack = remember(track.id, track.category) {
                    track.category.equals("LIVE", ignoreCase = true) ||
                        track.id.startsWith("yt_live_")
                }
                val durationBadgeText = remember(track.durationSec, isLiveTrack) {
                    HomeFeedCatalogs.formatDurationBadge(track.durationSec, isLiveTrack)
                }
                if (durationBadgeText.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp),
                        shape = RoundedCornerShape(6.dp),
                        color = if (isLiveTrack) {
                            Color(0xFFD93025)
                        } else {
                            Color.Black.copy(alpha = 0.78f)
                        }
                    ) {
                        Text(
                            text = durationBadgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val artistInitial = remember(track.artist) {
                    track.artist.trim().take(1).uppercase().ifBlank { "R" }
                }
                val metaVersion by ChannelMetadataCache.version.collectAsStateWithLifecycle()
                val channelAvatarUrl = remember(track.youtubeVideoId, track.artist, metaVersion) {
                    ChannelMetadataCache.getAvatarUrl(track.youtubeVideoId, track.artist)
                }
                var avatarLoadFailed by remember(channelAvatarUrl) { mutableStateOf(false) }
                val metadataLine = remember(
                    track.artist,
                    track.viewCountText,
                    track.durationSec,
                    track.category,
                    track.publishedAgeText
                ) {
                    buildString {
                        append(track.artist)
                        val viewsOrCategory = track.viewCountText.ifBlank {
                            if (track.durationSec > 0) {
                                HomeFeedCatalogs.formatDurationBadge(track.durationSec, false)
                            } else {
                                track.category
                            }
                        }
                        if (viewsOrCategory.isNotBlank()) {
                            append(" • ")
                            append(viewsOrCategory)
                        }
                        if (track.publishedAgeText.isNotBlank()) {
                            append(" • ")
                            append(track.publishedAgeText)
                        }
                    }
                }
                Surface(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .then(
                            if (onArtistClick != null) Modifier.clickable(onClick = onArtistClick)
                            else Modifier
                        ),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (channelAvatarUrl.isNotBlank() && !avatarLoadFailed) {
                            val avatarRequest = remember(context, channelAvatarUrl) {
                                ImageRequest.Builder(context)
                                    .data(channelAvatarUrl)
                                    .size(96, 96)
                                    .precision(coil.size.Precision.INEXACT)
                                    .crossfade(false)
                                    .build()
                            }
                            AsyncImage(
                                model = avatarRequest,
                                onError = { avatarLoadFailed = true },
                                contentDescription = track.artist,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Text(
                                text = artistInitial,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = metadataLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (downloadProgress != null) {
                    Box(
                        modifier = Modifier.size(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            progress = { downloadProgress.progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    IconButton(
                        onClick = onDownloadClick,
                        modifier = Modifier.testTag("download_btn_${track.id}")
                    ) {
                        Icon(
                            imageVector = if (track.isDownloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                            contentDescription = if (track.isDownloaded) "Downloaded" else "Download ${track.title}",
                            tint = if (track.isDownloaded) EmeraldOffline else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier.testTag("more_btn_${track.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Track options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
