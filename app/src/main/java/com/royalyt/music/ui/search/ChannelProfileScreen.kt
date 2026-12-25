package com.royalyt.music.ui.search

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.royalyt.music.data.repository.ChannelProfileTab
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.ui.components.HomeVideoShimmerCard
import com.royalyt.music.ui.components.NoNetworkConnectedBanner
import com.royalyt.music.ui.components.YouTubeFeedVideoCard
import com.royalyt.music.ui.home.ShortsShelfRow
import com.royalyt.music.ui.state.ChannelProfileUiState
import com.royalyt.music.ui.state.MusicUiState

/**
 * SN3, SN4, SN5, SN6, SN8, SN9, SN13, SN14, SN16, SN17 & SN22:
 * Official YouTube Channel Profile strictly backed by `channelId` (`browseId`).
 * - Clean tabs: Home, Videos, Shorts, Live
 * - Verified badge, real banner, avatar, handle, subscriber count, description + `...more` sheet
 * - Honest empty states ("No videos uploaded yet") & clean inline Retry UI on errors
 * - Zero fake padding, zero mixed keyword-search videos
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelProfileScreen(
    uiState: MusicUiState,
    channelState: ChannelProfileUiState,
    playbackState: PlaybackServiceState,
    onBack: () -> Unit,
    onSelectTab: (ChannelProfileTab) -> Unit,
    onToggleSubscribe: (String) -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onDownloadTrack: (TrackEntity) -> Unit,
    onMoreClick: (TrackEntity) -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenShorts: (List<TrackEntity>, Int) -> Unit = { _, _ -> },
    onVoteCommunityPoll: (String, Int) -> Unit = { _, _ -> },
    onSearchHashtag: (String) -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var showDescriptionSheet by remember { mutableStateOf(false) }

    val tabs = remember {
        listOf(
            ChannelProfileTab.HOME,
            ChannelProfileTab.VIDEOS,
            ChannelProfileTab.SHORTS,
            ChannelProfileTab.LIVE
        )
    }

    val officialChannelUrl = remember(channelState.channelId, channelState.channelHandle) {
        buildOfficialChannelUrl(channelState.channelId, channelState.channelHandle)
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = channelState.channelName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Bold
                        )
                        if (channelState.isVerified) {
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = "Verified channel",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("channel_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (officialChannelUrl.isNotBlank()) {
                        IconButton(
                            onClick = {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, officialChannelUrl)
                                }
                                runCatching { context.startActivity(Intent.createChooser(share, "Share Channel")) }
                            },
                            modifier = Modifier.testTag("channel_top_share_button")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share channel")
                        }
                    }
                    IconButton(
                        onClick = { onSelectTab(channelState.activeTab) },
                        modifier = Modifier.testTag("channel_refresh_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh channel")
                    }
                }
            )

            PullToRefreshBox(
                isRefreshing = channelState.isLoading && channelState.tracks.isNotEmpty(),
                onRefresh = { onSelectTab(channelState.activeTab) },
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!uiState.networkStatus.isOnline) {
                        item {
                            NoNetworkConnectedBanner(
                                downloadedCount = uiState.downloadedTracks.size,
                                onRetry = { onSelectTab(channelState.activeTab) },
                                onOpenDownloads = onOpenDownloads,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }

                    // SN17: Cached Channel Banner
                    if (channelState.bannerUrl.isNotBlank()) {
                        item(key = "channel_banner") {
                            val bannerReq = remember(context, channelState.bannerUrl) {
                                ImageRequest.Builder(context)
                                    .data(channelState.bannerUrl)
                                    .precision(Precision.INEXACT)
                                    .crossfade(false)
                                    .build()
                            }
                            AsyncImage(
                                model = bannerReq,
                                contentDescription = "${channelState.channelName} banner",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .aspectRatio(16f / 4.2f)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }

                    // Channel Identity Header
                    item(key = "channel_header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val avatarReq = remember(context, channelState.avatarUrl) {
                                    ImageRequest.Builder(context)
                                        .data(channelState.avatarUrl.ifBlank { R.drawable.royal_yt_logo })
                                        .size(192, 192)
                                        .precision(Precision.INEXACT)
                                        .crossfade(false)
                                        .build()
                                }
                                AsyncImage(
                                    model = avatarReq,
                                    contentDescription = channelState.channelName,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = channelState.channelName,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (channelState.isVerified) {
                                            Icon(
                                                imageVector = Icons.Rounded.Verified,
                                                contentDescription = "Verified",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    val metaLine = listOf(
                                        channelState.channelHandle,
                                        channelState.subscriberCountText,
                                        channelState.videoCountText
                                    ).filter { it.isNotBlank() }.joinToString(" • ")
                                    if (metaLine.isNotBlank()) {
                                        Text(
                                            text = metaLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // SN14: Description snippet with clickable `...more`
                            if (channelState.description.isNotBlank() || channelState.joinDateText.isNotBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { showDescriptionSheet = true }
                                        .padding(vertical = 4.dp)
                                        .testTag("channel_description_more_button"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = channelState.description.ifBlank { "About this channel" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "...more",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (channelState.isSubscribed) {
                                    OutlinedButton(
                                        onClick = { onToggleSubscribe(channelState.channelName) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("channel_subscribe_button")
                                    ) {
                                        Text("Subscribed")
                                    }
                                } else {
                                    Button(
                                        onClick = { onToggleSubscribe(channelState.channelName) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("channel_subscribe_button"),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                    ) {
                                        Text("Subscribe")
                                    }
                                }
                            }
                        }
                    }

                    // SN8: Native Channel Tabs (Home, Videos, Shorts, Live)
                    item(key = "channel_tabs") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(tabs, key = { it.name }) { tab ->
                                FilterChip(
                                    selected = channelState.activeTab == tab,
                                    onClick = { onSelectTab(tab) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("channel_tab_${tab.name.lowercase()}"),
                                    label = {
                                        Text(
                                            text = tab.label,
                                            fontWeight = if (channelState.activeTab == tab) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                )
                            }
                        }
                    }

                    when {
                        channelState.isLoading && channelState.tracks.isEmpty() -> {
                            items(3, key = { "ch_shimmer_$it" }) {
                                HomeVideoShimmerCard()
                            }
                        }
                        channelState.errorMessage != null || (uiState.channelTimedOut && channelState.tracks.isEmpty()) -> {
                            // SN22: Safe Retry UI — NEVER fill with fake keyword-search videos
                            item(key = "channel_error_retry") {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = channelState.errorMessage ?: "Connection timed out.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Button(
                                            onClick = { onSelectTab(channelState.activeTab) },
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("channel_retry_button")
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Retry")
                                        }
                                    }
                                }
                            }
                        }
                        channelState.tracks.isEmpty() -> {
                            // SN5: Honest empty state
                            item(key = "channel_empty_state") {
                                val emptyText = when (channelState.activeTab) {
                                    ChannelProfileTab.SHORTS -> "No Shorts uploaded yet"
                                    ChannelProfileTab.LIVE -> "No live streams yet"
                                    else -> "No videos uploaded yet"
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 48.dp)
                                        .testTag("channel_empty_state"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.VideoLibrary,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(40.dp)
                                        )
                                        Text(
                                            text = emptyText,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        channelState.activeTab == ChannelProfileTab.SHORTS -> {
                            item(key = "channel_shorts_shelf") {
                                ShortsShelfRow(
                                    shortsTracks = channelState.tracks,
                                    onOpenShort = { idx -> onOpenShorts(channelState.tracks, idx) },
                                    onMoreClick = onMoreClick
                                )
                            }
                        }
                        else -> {
                            items(
                                items = channelState.tracks,
                                key = { "ch_vid_${it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").ifBlank { it.id }}" }
                            ) { track ->
                                YouTubeFeedVideoCard(
                                    track = track,
                                    isCurrentlyPlaying = playbackState.currentTrack?.id == track.id,
                                    downloadProgress = uiState.activeDownloads[track.id],
                                    onPlayClick = { onPlayTrack(track) },
                                    onDownloadClick = { onDownloadTrack(track) },
                                    onMoreClick = { onMoreClick(track) },
                                    edgeToEdge = true
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDescriptionSheet) {
        ChannelDescriptionSheet(
            channelState = channelState,
            onClickHashtag = onSearchHashtag,
            onCopiedNotice = onShowMessage,
            onDismiss = { showDescriptionSheet = false }
        )
    }
}
