package com.royalyt.music.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.royalyt.music.R
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.remote.RelatedWatchTrack
import com.royalyt.music.data.remote.WatchVideoDetails
import com.royalyt.music.data.remote.YouTubeCommentPreview
import com.royalyt.music.ui.state.HomeFeedCatalogs
import com.royalyt.music.ui.theme.EmeraldOffline

/**
 * SN7 & SN8: YouTube-style 2-line bold title + views • age • clickable "...more" description line.
 */
@Composable
fun WatchTitleAndMetadataSection(
    title: String,
    viewCountText: String,
    uploadDateText: String,
    onOpenDescription: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDescription)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("watch_title_metadata_section")
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 18.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(5.dp))
        val metaLine = buildString {
            if (viewCountText.isNotBlank()) append(viewCountText)
            if (uploadDateText.isNotBlank()) {
                if (isNotEmpty()) append(" • ")
                append(uploadDateText)
            }
            if (isNotEmpty()) append("  ")
            append("...more")
        }
        Text(
            text = metaLine,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * SN9, SN10, SN28, SN32: Channel Info Row with circular avatar, name, subscriber count,
 * and right-side pill Subscribe / Subscribed button persisted locally in Room/DataStore.
 */
@Composable
fun WatchChannelRow(
    channelName: String,
    channelAvatarUrl: String,
    subscriberCountText: String,
    isSubscribed: Boolean,
    onOpenChannel: () -> Unit,
    onToggleSubscribe: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cleanName = channelName.ifBlank { "Creator" }
    val initial = cleanName.firstOrNull()?.uppercase() ?: "C"

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClick = onOpenChannel),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (channelAvatarUrl.isNotBlank()) {
                AsyncImage(
                    model = channelAvatarUrl,
                    contentDescription = cleanName,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = cleanName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subscriberCountText.isNotBlank()) {
                    Text(
                        text = subscriberCountText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .height(48.dp)
                .clip(CircleShape)
                .clickable(onClick = onToggleSubscribe)
                .testTag("watch_subscribe_button"),
            shape = CircleShape,
            color = if (isSubscribed) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.onBackground
            }
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isSubscribed) "Subscribed" else "Subscribe",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isSubscribed) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.background
                    }
                )
            }
        }
    }
}

/**
 * SN11, SN41, SN42: Horizontal scrollable 6-button YouTube-style Action Pill Bar:
 * Like (with live count), Dislike, Save to Library, Background Play (headphone), Save to playlist, Share.
 */
@Composable
fun WatchActionBarRow(
    likeCountText: String,
    isLiked: Boolean,
    isDisliked: Boolean,
    isSavedToLibrary: Boolean,
    isDownloaded: Boolean,
    onToggleLike: () -> Unit,
    onToggleDislike: () -> Unit,
    onToggleSaveLibrary: () -> Unit,
    onBackgroundPlay: () -> Unit,
    onSaveToPlaylist: () -> Unit,
    onShare: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Connected Like / Dislike Pill
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .height(48.dp)
                        .clickable(onClick = onToggleLike)
                        .padding(start = 14.dp, end = 12.dp)
                        .testTag("watch_like_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp,
                        contentDescription = if (isLiked) "Liked" else "Like",
                        tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = likeCountText.ifBlank { "Like" },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clickable(onClick = onToggleDislike)
                        .testTag("watch_dislike_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isDisliked) Icons.Rounded.ThumbDown else Icons.Outlined.ThumbDown,
                        contentDescription = if (isDisliked) "Disliked" else "Dislike",
                        tint = if (isDisliked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        WatchActionPill(
            icon = Icons.Rounded.Headphones,
            label = "Background Play",
            tint = MaterialTheme.colorScheme.primary,
            onClick = onBackgroundPlay,
            testTag = "watch_background_play_button"
        )

        WatchActionPill(
            icon = if (isSavedToLibrary) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
            label = if (isSavedToLibrary) "Saved" else "Save",
            tint = if (isSavedToLibrary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            onClick = onToggleSaveLibrary,
            testTag = "watch_save_library_button"
        )

        WatchActionPill(
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            label = "Playlist",
            onClick = onSaveToPlaylist,
            testTag = "watch_playlist_button"
        )

        WatchActionPill(
            icon = Icons.Rounded.Share,
            label = "Share",
            onClick = onShare,
            testTag = "watch_share_button"
        )

        WatchActionPill(
            icon = if (isDownloaded) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
            label = if (isDownloaded) "Downloaded" else "Download",
            tint = if (isDownloaded) EmeraldOffline else MaterialTheme.colorScheme.onSurface,
            onClick = onDownload,
            testTag = "watch_download_button"
        )
    }
}

@Composable
private fun WatchActionPill(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        modifier = Modifier
            .height(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(19.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

/**
 * SN12 & SN34: Rounded Comments Preview Card showing "Comments <count>", circular commenter avatar,
 * and 1-line top comment preview. Taps to open full Comments modal sheet.
 */
@Composable
fun WatchCommentsPreviewCard(
    commentCountText: String,
    topComment: YouTubeCommentPreview?,
    localCommentCount: Int,
    onOpenComments: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpenComments)
            .testTag("watch_comments_preview_card"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Comments",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val badge = commentCountText.ifBlank {
                    if (localCommentCount > 0) "$localCommentCount" else ""
                }
                if (badge.isNotBlank()) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (topComment != null && topComment.avatarUrl.isNotBlank()) {
                    AsyncImage(
                        model = topComment.avatarUrl,
                        contentDescription = topComment.author,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = topComment?.author?.firstOrNull()?.uppercase() ?: "C",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Text(
                    text = topComment?.text?.replace("\n", " ")?.trim()
                        ?: "Tap to view comments or add a note...",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (topComment != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * SN16, SN40, SN75: Full-width 16:9 Related Video Card with bottom-right duration badge,
 * channel avatar, title, views • age, and 3-dot overflow menu (Play Next & Add to Queue).
 */
@Composable
fun WatchRelatedVideoCard(
    item: RelatedWatchTrack,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val track = item.track
    val isLiveTrack = remember(track.id, track.category) {
        track.category.equals("LIVE", ignoreCase = true) || track.id.startsWith("yt_live_")
    }
    val durationLabel = remember(track.durationSec, isLiveTrack) {
        HomeFeedCatalogs.formatDurationBadge(track.durationSec, isLiveTrack)
    }
    val channelInitial = track.artist.firstOrNull()?.uppercase() ?: "Y"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(bottom = 16.dp)
            .testTag("watch_related_card_${track.youtubeVideoId}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
        ) {
            AsyncImage(
                model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                contentDescription = track.title,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop
            )
            if (durationLabel.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = if (isLiveTrack) Color(0xFFD93025) else Color.Black.copy(alpha = 0.78f)
                ) {
                    Text(
                        text = durationLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = channelInitial,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                val meta = buildString {
                    append(track.artist)
                    val views = item.viewCountText.ifBlank { track.viewCountText }
                    val age = item.uploadDateText.ifBlank { track.publishedAgeText }
                    if (views.isNotBlank()) append(" • $views")
                    if (age.isNotBlank()) append(" • $age")
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.testTag("related_more_button_${track.youtubeVideoId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "More options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Play Next") },
                        leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onPlayNext()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to Queue") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onAddToQueue()
                        }
                    )
                }
            }
        }
    }
}

/**
 * SN33 & SN64: Full Description Bottom Sheet with release date, views, likes,
 * clickable timestamps (e.g. 1:25 -> seek), and clickable #hashtags (search).
 */
@Suppress("DEPRECATION")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DescriptionBottomSheet(
    track: TrackEntity,
    details: WatchVideoDetails?,
    onDismiss: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSearchHashtag: (String) -> Unit
) {
    val description = details?.descriptionText.orEmpty().ifBlank { "No description provided for this video." }
    val primaryColor = MaterialTheme.colorScheme.primary
    val textColor = MaterialTheme.colorScheme.onSurface
    val timestampRegex = remember { Regex("""\b(\d{1,2}:)?\d{1,2}:\d{2}\b""") }

    val annotatedDescription = remember(description, primaryColor, textColor) {
        buildAnnotatedString {
            var cursor = 0
            val tokenRegex = Regex("""(\b(?:\d{1,2}:)?\d{1,2}:\d{2}\b|#[A-Za-z0-9_]{2,40})""")
            for (match in tokenRegex.findAll(description)) {
                if (match.range.first > cursor) {
                    withStyle(SpanStyle(color = textColor)) {
                        append(description.substring(cursor, match.range.first))
                    }
                }
                val token = match.value
                val tag = if (token.startsWith("#")) "HASHTAG" else "TIMESTAMP"
                pushStringAnnotation(tag = tag, annotation = token)
                withStyle(SpanStyle(color = primaryColor, fontWeight = FontWeight.SemiBold)) {
                    append(token)
                }
                pop()
                cursor = match.range.last + 1
            }
            if (cursor < description.length) {
                withStyle(SpanStyle(color = textColor)) {
                    append(description.substring(cursor))
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Description",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close description")
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                text = details?.title?.ifBlank { track.title } ?: track.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                DescriptionStatChip(label = "Likes", value = details?.likeCountText.orEmpty().ifBlank { "—" })
                DescriptionStatChip(label = "Views", value = details?.viewCountText.orEmpty().ifBlank { track.viewCountText.ifBlank { "—" } })
                DescriptionStatChip(label = "Released", value = details?.uploadDateText.orEmpty().ifBlank { track.publishedAgeText.ifBlank { "—" } })
            }

            if (!details?.hashtags.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    details?.hashtags.orEmpty().forEach { tag ->
                        Surface(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    onDismiss()
                                    onSearchHashtag(tag)
                                },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            ClickableText(
                text = annotatedDescription,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                onClick = { offset ->
                    annotatedDescription.getStringAnnotations(offset, offset).firstOrNull()?.let { ann ->
                        when (ann.tag) {
                            "TIMESTAMP" -> {
                                if (timestampRegex.matches(ann.item)) {
                                    val secs = parseTimestampToSeconds(ann.item)
                                    onSeekTo(secs * 1000L)
                                    onDismiss()
                                }
                            }
                            "HASHTAG" -> {
                                onDismiss()
                                onSearchHashtag(ann.item)
                            }
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun DescriptionStatChip(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun parseTimestampToSeconds(timestamp: String): Long {
    val parts = timestamp.trim().split(":").mapNotNull { it.toLongOrNull() }
    return when (parts.size) {
        3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
        2 -> parts[0] * 60L + parts[1]
        1 -> parts[0]
        else -> 0L
    }
}
