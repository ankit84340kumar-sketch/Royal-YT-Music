package com.royalyt.music.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.royalyt.music.R
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.ui.components.InlineRetryLoadMoreRow
import com.royalyt.music.ui.components.MixTrackShimmerRow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

/**
 * SN2, SN6 & SN7–SN10: Unlimited Infinite Mood & Language Mix Playlist Sheet
 * launched from the circular Mix (radio/Wi-Fi) button at the bottom-right of the watch page.
 * Automatically fetches & appends fresh deduplicated tracks near the bottom of the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixPlaylistSheet(
    seedTrack: TrackEntity,
    vibeLabel: String,
    mixTracks: List<TrackEntity>,
    currentTrackId: String?,
    isLoadingMore: Boolean = false,
    loadMoreFailed: Boolean = false,
    onLoadMoreMix: () -> Unit = {},
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onPlayAllMix: (List<TrackEntity>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    // SN4: Smart scroll prefetch threshold — load more 5 items before reaching the bottom
    LaunchedEffect(listState, mixTracks.size, isLoadingMore, loadMoreFailed) {
        snapshotFlow {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 5
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (!isLoadingMore && !loadMoreFailed && mixTracks.isNotEmpty()) {
                    onLoadMoreMix()
                }
            }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp)
                .testTag("mix_playlist_sheet")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Box(
                        modifier = Modifier.size(42.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WifiTethering,
                            contentDescription = "Mix Radio",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Mix • ${seedTrack.artist.ifBlank { "Smart Radio" }}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$vibeLabel • Infinite Radio",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("mix_sheet_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Mix")
                }
            }

            if (mixTracks.isNotEmpty()) {
                Button(
                    onClick = {
                        onPlayAllMix(mixTracks)
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .height(48.dp)
                        .testTag("mix_sheet_play_all_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Play Mix (${mixTracks.size}+ tracks)", fontWeight = FontWeight.SemiBold)
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                modifier = Modifier.padding(top = 4.dp)
            )

            if (mixTracks.isEmpty()) {
                if (isLoadingMore) {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        repeat(5) { MixTrackShimmerRow() }
                    }
                } else if (loadMoreFailed) {
                    InlineRetryLoadMoreRow(
                        message = "Could not load Mix • Slow network",
                        buttonLabel = "Retry",
                        onRetry = onLoadMoreMix,
                        testTag = "mix_empty_retry_row"
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp, horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Play or browse more songs to build a smart Mix for this vibe.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(400.dp),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    itemsIndexed(
                        items = mixTracks,
                        key = { _, t -> "mix_${t.youtubeVideoId.ifBlank { t.id }}" }
                    ) { index, item ->
                        val isPlaying = item.id == currentTrackId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isPlaying) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    }
                                )
                                .clickable {
                                    onPlayTrack(item, mixTracks)
                                    onDismiss()
                                }
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "${index + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isPlaying) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(24.dp)
                            )
                            val thumbReq = remember(context, item.thumbnailUrl) {
                                ImageRequest.Builder(context)
                                    .data(item.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo })
                                    .size(160, 100)
                                    .precision(Precision.INEXACT)
                                    .crossfade(false)
                                    .build()
                            }
                            AsyncImage(
                                model = thumbReq,
                                contentDescription = item.title,
                                modifier = Modifier
                                    .width(68.dp)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isPlaying) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.artist.ifBlank { "YouTube Music" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (isLoadingMore) {
                        items(count = 3, key = { idx -> "mix_shimmer_footer_$idx" }) {
                            MixTrackShimmerRow()
                        }
                    } else if (loadMoreFailed) {
                        item(key = "mix_load_more_retry_footer") {
                            InlineRetryLoadMoreRow(
                                message = "Slow network • Tap to load more Mix tracks",
                                buttonLabel = "Load More",
                                onRetry = onLoadMoreMix,
                                testTag = "mix_load_more_retry_row"
                            )
                        }
                    }
                }
            }
        }
    }
}
