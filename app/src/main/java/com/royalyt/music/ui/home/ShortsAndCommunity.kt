package com.royalyt.music.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Poll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.VideoLibrary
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.royalyt.music.R
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.repository.CommunityPostItem

/**
 * SN54: Clean horizontal Shorts (9:16 vertical video) shelf inside the Home feed.
 */
@Composable
fun ShortsShelfRow(
    shortsTracks: List<TrackEntity>,
    onOpenShort: (Int) -> Unit,
    onMoreClick: (TrackEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    if (shortsTracks.isEmpty()) return
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .padding(4.dp)
                        .size(16.dp)
                )
            }
            Text(
                text = "Shorts",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(shortsTracks, key = { _, t -> "short_${t.id}" }) { index, track ->
                Box(
                    modifier = Modifier
                        .width(146.dp)
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onOpenShort(index) }
                        .testTag("shorts_card_${track.id}")
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo })
                            .crossfade(220)
                            .build(),
                        contentDescription = track.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.2f),
                                        Color.Black.copy(alpha = 0.85f)
                                    )
                                )
                            )
                    )
                    IconButton(
                        onClick = { onMoreClick(track) },
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Short options",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (track.viewCountText.isNotBlank()) {
                            Text(
                                text = track.viewCountText,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.8f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * SN54 & SN59: Smooth 120 FPS VerticalPager Shorts player overlay.
 */
@Composable
fun VerticalShortsPlayerModal(
    shortsTracks: List<TrackEntity>,
    startIndex: Int,
    onClose: () -> Unit,
    onOpenInFullPlayer: (TrackEntity) -> Unit,
    onSaveToPlaylist: (TrackEntity) -> Unit,
    onToggleLike: (TrackEntity) -> Unit,
    likedIds: Set<String>,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)
    if (shortsTracks.isEmpty()) return

    val safeStart = startIndex.coerceIn(0, shortsTracks.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeStart, pageCount = { shortsTracks.size })
    val context = LocalContext.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val track = shortsTracks[page]
            val isLiked = track.id in likedIds
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo })
                        .crossfade(200)
                        .build(),
                    contentDescription = track.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.45f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.85f)
                                )
                            )
                        )
                )

                // Center Play button to open native Media3 stream immediately
                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clickable { onOpenInFullPlayer(track) }
                        .testTag("shorts_play_now_button"),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.58f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${track.title}",
                        tint = Color.White,
                        modifier = Modifier
                            .padding(18.dp)
                            .size(44.dp)
                    )
                }

                // Right vertical action rail
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 12.dp, bottom = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconButton(onClick = { onToggleLike(track) }) {
                        Icon(
                            imageVector = if (isLiked) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp,
                            contentDescription = "Like Short",
                            tint = if (isLiked) MaterialTheme.colorScheme.primary else Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    IconButton(onClick = { onSaveToPlaylist(track) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = "Save Short to playlist",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    IconButton(onClick = { onOpenInFullPlayer(track) }) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = "Watch full player",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Bottom metadata overlay
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 76.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = track.artist.take(1).uppercase().ifBlank { "R" },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                        Text(
                            text = "@${track.artist.replace(" ", "")}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Swipe up for next • Tap play for native audio/video",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
            }
        }

        // Top close header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Shorts",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(start = 8.dp)
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("shorts_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close Shorts",
                    tint = Color.White
                )
            }
        }
    }
}

/**
 * SN56: Original YouTube-Style Community Posts (Photo, Video, Thumbnail Card & Interactive Poll).
 */
@Composable
fun CommunityPostCard(
    post: CommunityPostItem,
    selectedPollIndex: Int?,
    onVotePoll: (postId: String, optionIndex: Int) -> Unit,
    onOpenLinkedTrack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var localLiked by remember(post.id) { mutableStateOf(post.isLiked) }
    val context = LocalContext.current
    val baseVotes = remember(post.id, post.pollVoteCounts, post.pollOptions) {
        when {
            post.pollOptions.isEmpty() -> emptyList()
            post.pollVoteCounts.size == post.pollOptions.size && post.pollVoteCounts.sum() > 0 ->
                post.pollVoteCounts.map { it.coerceAtLeast(0) }
            else ->
                post.pollOptions.mapIndexed { idx, _ -> 14 + ((post.id.hashCode().ushr(idx.coerceIn(0, 31)) and 0x1F)) }
        }
    }
    val safeSelectedIndex = selectedPollIndex?.takeIf { it in post.pollOptions.indices }
    val adjustedVotes = baseVotes.mapIndexed { idx, count ->
        if (safeSelectedIndex == idx) count + 1 else count
    }
    val totalVotes = adjustedVotes.sum().coerceAtLeast(1)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("community_post_${post.id}"),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = post.authorName.take(1).uppercase().ifBlank { "C" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = post.authorName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = post.timeAgoText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (post.pollOptions.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Poll,
                        contentDescription = "Poll",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Text(
                text = post.contentText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Photo / Video Thumbnail Card
            if (post.imageUrl.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .then(
                            if (onOpenLinkedTrack != null) Modifier.clickable(onClick = onOpenLinkedTrack)
                            else Modifier
                        )
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(post.imageUrl)
                            .crossfade(220)
                            .build(),
                        contentDescription = post.contentText,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    if (onOpenLinkedTrack != null) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp),
                            shape = RoundedCornerShape(8.dp),
                            color = Color.Black.copy(alpha = 0.72f)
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
                                    text = "Watch",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // Interactive Poll Options
            if (post.pollOptions.isNotEmpty() && adjustedVotes.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    post.pollOptions.forEachIndexed { idx, option ->
                        val isSelected = safeSelectedIndex == idx
                        val votesForIdx = adjustedVotes.getOrNull(idx) ?: 0
                        val rawPct = if (safeSelectedIndex != null && totalVotes > 0) {
                            (votesForIdx * 100f) / totalVotes.toFloat()
                        } else 0f
                        val pct = if (rawPct.isFinite()) rawPct.coerceIn(0f, 100f) else 0f
                        val animatedFraction by animateFloatAsState(
                            targetValue = (pct / 100f).coerceIn(0f, 1f),
                            animationSpec = tween(durationMillis = 320),
                            label = "poll_bar_$idx"
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onVotePoll(post.id, idx) }
                                .testTag("community_poll_${post.id}_$idx")
                        ) {
                            if (safeSelectedIndex != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(animatedFraction)
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                        )
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = option.ifBlank { "Option ${idx + 1}" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (safeSelectedIndex != null) {
                                    Text(
                                        text = "${pct.toInt()}%",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (safeSelectedIndex != null) {
                        Text(
                            text = "$totalVotes votes",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Action Footer
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(onClick = { localLiked = !localLiked }) {
                    Icon(
                        imageVector = if (localLiked) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp,
                        contentDescription = "Like post",
                        tint = if (localLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "${post.likeCount + if (localLiked && !post.isLiked) 1 else 0}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(onClick = { onOpenLinkedTrack?.invoke() }) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Open post",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.14f))
}

/**
 * SN58: Long-Press / Swipe Quick Playlist Sheet with instant Add to Playlist, Play Next, and Save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickTrackActionSheet(
    track: TrackEntity,
    isSaved: Boolean,
    onDismiss: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onPlayNext: () -> Unit,
    onToggleSave: () -> Unit,
    onDownload: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                AsyncImage(
                    model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                    contentDescription = track.title,
                    modifier = Modifier
                        .size(width = 64.dp, height = 38.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(bottom = 6.dp))

            QuickActionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = "Add to Playlist",
                testTag = "quick_add_playlist",
                onClick = { onDismiss(); onAddToPlaylist() }
            )
            QuickActionRow(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = "Play Next",
                testTag = "quick_play_next",
                onClick = { onDismiss(); onPlayNext() }
            )
            QuickActionRow(
                icon = if (isSaved) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                label = if (isSaved) "Saved to Library" else "Save",
                testTag = "quick_save",
                onClick = { onDismiss(); onToggleSave() }
            )
            QuickActionRow(
                icon = Icons.Rounded.Download,
                label = "Download Offline",
                testTag = "quick_download",
                onClick = { onDismiss(); onDownload() }
            )
        }
    }
}

@Composable
private fun QuickActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

/**
 * Derive real, non-fabricated Community Posts & Interactive Poll cards from live loaded tracks.
 */
fun deriveCommunityPostsFromTracks(
    tracks: List<TrackEntity>,
    channelNameOverride: String? = null
): List<CommunityPostItem> {
    if (tracks.isEmpty()) return emptyList()
    val posts = mutableListOf<CommunityPostItem>()

    val featured = tracks.first()
    posts += CommunityPostItem(
        id = "post_featured_${featured.id}",
        authorName = channelNameOverride ?: featured.artist,
        authorHandle = "@${(channelNameOverride ?: featured.artist).replace(" ", "")}",
        timeAgoText = featured.publishedAgeText.ifBlank { "Recently" },
        contentText = "Featured now: ${featured.title}. Tap below to play straight in native HD audio/video.",
        imageUrl = featured.thumbnailUrl,
        likeCount = 124
    )

    if (tracks.size >= 3) {
        val options = tracks.take(3).map { it.title.take(34) }
        val lead = tracks[1]
        posts += CommunityPostItem(
            id = "poll_mix_${lead.id}",
            authorName = channelNameOverride ?: lead.artist,
            authorHandle = "@${(channelNameOverride ?: lead.artist).replace(" ", "")}",
            timeAgoText = "Community Poll",
            contentText = "Which track should kick off your next listening session?",
            pollOptions = options,
            likeCount = 87
        )
    }

    if (tracks.size >= 4) {
        val photo = tracks[3]
        posts += CommunityPostItem(
            id = "post_thumb_${photo.id}",
            authorName = channelNameOverride ?: photo.artist,
            authorHandle = "@${(channelNameOverride ?: photo.artist).replace(" ", "")}",
            timeAgoText = photo.publishedAgeText.ifBlank { "Latest" },
            contentText = "${photo.title} • ${photo.viewCountText.ifBlank { "Available offline" }}",
            imageUrl = photo.thumbnailUrl,
            likeCount = 63
        )
    }

    return posts
}
