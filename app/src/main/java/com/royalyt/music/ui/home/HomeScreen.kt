package com.royalyt.music.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.royalyt.music.R
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.ui.components.HomeVideoShimmerCard
import com.royalyt.music.ui.components.InlineRetryLoadMoreRow
import com.royalyt.music.ui.components.NoInternetRetryCard
import com.royalyt.music.ui.components.NoNetworkConnectedBanner
import com.royalyt.music.ui.components.RoyalPullRefreshIndicator
import com.royalyt.music.ui.components.RoyalRefreshButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.royalyt.music.ui.components.ShortsShelfShimmer
import com.royalyt.music.ui.components.StartIoNativeAdCard
import com.royalyt.music.ui.components.YouTubeFeedVideoCard
import com.royalyt.music.ui.state.HomeFeedCatalogs
import com.royalyt.music.ui.state.MusicUiState
import com.royalyt.music.ui.theme.AmberWarning
import com.royalyt.music.util.ads.AdManager
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: MusicUiState,
    playbackState: PlaybackServiceState,
    onSelectCategory: (String) -> Unit,
    onRefreshFeed: () -> Unit,
    onLoadMoreFeed: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onResumeLastSession: () -> Unit,
    onOpenDownloads: () -> Unit,
    onDownloadClick: (TrackEntity) -> Unit,
    onMoreClick: (TrackEntity) -> Unit,
    onQuickActionTrack: (TrackEntity) -> Unit = onMoreClick,
    onOpenShorts: (List<TrackEntity>, Int) -> Unit = { _, _ -> },
    onVoteCommunityPoll: (String, Int) -> Unit = { _, _ -> },
    onArtistClick: (TrackEntity) -> Unit,
    onPlayMix: (List<TrackEntity>) -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    scrollToTopTrigger: Int = 0,
    isDarkTheme: Boolean = false,
    contentTopPadding: Dp = 6.dp,
    contentBottomPadding: Dp = 104.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val gridState = rememberLazyGridState()
    val coroutineScope = rememberCoroutineScope()
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    val triggerRoyalRefresh: () -> Unit = {
        coroutineScope.launch {
            if (gridState.firstVisibleItemIndex > 0) {
                gridState.animateScrollToItem(0)
            }
        }
        onRefreshFeed()
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            gridState.animateScrollToItem(0)
        }
    }

    // Strictly online-only tracks on Home tab, deduplicated by normalized videoId for stable LazyGrid keys
    val onlineHomeTracks = remember(uiState.homeTracks) {
        uiState.homeTracks
            .filter { !it.isDownloaded && !it.isLocal && it.localFilePath.isNullOrBlank() }
            .distinctBy { it.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim().ifBlank { it.id } }
    }
    val sdkReady by AdManager.sdkReady.collectAsStateWithLifecycle()
    val homeNativeAds by AdManager.homeNativeAds.collectAsStateWithLifecycle()
    LaunchedEffect(
        sdkReady,
        uiState.selectedHomeCategory,
        uiState.networkStatus.isOnline,
        onlineHomeTracks.size
    ) {
        if (sdkReady && uiState.networkStatus.isOnline && onlineHomeTracks.size >= 5) {
            AdManager.ensureHomeNativeAds(context, uiState.selectedHomeCategory)
        }
    }
    LaunchedEffect(gridState, sdkReady, uiState.selectedHomeCategory, uiState.networkStatus.isOnline, homeNativeAds.isEmpty()) {
        if (!sdkReady || !uiState.networkStatus.isOnline || homeNativeAds.isNotEmpty()) return@LaunchedEffect
        snapshotFlow { gridState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .filter { it >= 2 && onlineHomeTracks.size >= 5 }
            .collect {
                AdManager.ensureHomeNativeAds(context, uiState.selectedHomeCategory)
            }
    }
    val onlinePoolTracks = remember(uiState.allTracks, onlineHomeTracks) {
        (onlineHomeTracks + uiState.allTracks.filter { !it.isDownloaded && !it.isLocal && it.localFilePath.isNullOrBlank() })
            .distinctBy { it.id }
    }

    val shortsTracks = remember(onlineHomeTracks, onlinePoolTracks) {
        val candidates = onlineHomeTracks.ifEmpty { onlinePoolTracks }
        candidates.filter { it.durationSec in 1..120 || it.category.equals("Shorts", ignoreCase = true) }
            .ifEmpty { candidates.take(8) }
            .take(12)
    }

    val communityPosts = remember(onlineHomeTracks, onlinePoolTracks) {
        deriveCommunityPostsFromTracks(onlineHomeTracks.ifEmpty { onlinePoolTracks })
    }

    // Reliable endless pagination: triggers 5 items before the bottom whenever idle and online
    LaunchedEffect(
        gridState,
        onlineHomeTracks.size,
        uiState.selectedHomeCategory,
        uiState.isLoadingMoreFeed,
        uiState.isRefreshingFeed,
        uiState.homeLoadMoreFailed,
        uiState.networkStatus.isOnline
    ) {
        snapshotFlow {
            val total = gridState.layoutInfo.totalItemsCount
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 5
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (onlineHomeTracks.isNotEmpty() &&
                    uiState.networkStatus.isOnline &&
                    !uiState.isRefreshingFeed &&
                    !uiState.isLoadingMoreFeed &&
                    !uiState.homeLoadMoreFailed
                ) {
                    onLoadMoreFeed()
                }
            }
    }

    // Matched, downsampled Coil prefetch (max 3 ahead) — zero duplicate full-res decode storm
    LaunchedEffect(gridState, onlineHomeTracks) {
        val loader = Coil.imageLoader(context)
        snapshotFlow { gridState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstVisible ->
                val start = (firstVisible + 2).coerceAtLeast(0)
                val end = (start + 3).coerceAtMost(onlineHomeTracks.size)
                for (i in start until end) {
                    val track = onlineHomeTracks[i]
                    val cleanVid = track.youtubeVideoId.removePrefix("yt_live_").removePrefix("yt_").trim()
                    val targetUrl = if (cleanVid.length == 11) {
                        com.royalyt.music.RoyalThumbnailHelper.hdUrl(cleanVid, track.thumbnailUrl)
                    } else {
                        track.thumbnailUrl
                    }
                    if (targetUrl.isNotBlank()) {
                        loader.enqueue(
                            ImageRequest.Builder(context)
                                .data(targetUrl)
                                .size(640, 360)
                                .precision(Precision.INEXACT)
                                .crossfade(false)
                                .build()
                        )
                    }
                }
            }
    }

    BackHandler(
        enabled = playbackState.currentTrack == null || !playbackState.isPlaying
    ) {
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs < 2000L) {
            com.royalyt.music.util.permissions.PermissionGateHelper.findActivity(context)?.finish()
        } else {
            lastBackPressMs = now
            onShowMessage("Press back again to exit")
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columns = if (maxWidth >= 700.dp) 2 else 1
        val edgeToEdge = columns == 1

        val pullRefreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshingFeed && onlineHomeTracks.isNotEmpty(),
            onRefresh = triggerRoyalRefresh,
            state = pullRefreshState,
            indicator = {
                RoyalPullRefreshIndicator(
                    state = pullRefreshState,
                    isRefreshing = uiState.isRefreshingFeed && onlineHomeTracks.isNotEmpty(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = contentTopPadding)
                )
            },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = if (edgeToEdge) 0.dp else 12.dp,
                    end = if (edgeToEdge) 0.dp else 12.dp,
                    top = contentTopPadding,
                    bottom = contentBottomPadding
                ),
                horizontalArrangement = Arrangement.spacedBy(if (edgeToEdge) 0.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // SN11: Clean YouTube-style category chip bar (Pull-to-Refresh handles refresh)
                item(key = "home_category_bar", span = { GridItemSpan(columns) }, contentType = "chips") {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(
                            items = HomeFeedCatalogs.homeCategories,
                            key = { "chip_$it" }
                        ) { category ->
                            val selected = category == uiState.selectedHomeCategory
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectCategory(category) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("home_chip_${category.lowercase()}"),
                                label = {
                                    Text(
                                        text = category,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                )
                            )
                        }
                    }
                }

                // SN119 & SN120: Unified No Network Banner + Offline Downloads directly on Home
                if (!uiState.networkStatus.isOnline) {
                    item(span = { GridItemSpan(columns) }) {
                        NoNetworkConnectedBanner(
                            downloadedCount = uiState.downloadedTracks.size,
                            onRetry = onRefreshFeed,
                            onOpenDownloads = onOpenDownloads,
                            modifier = Modifier.padding(horizontal = if (edgeToEdge) 12.dp else 0.dp)
                        )
                    }
                }

                // SN11: Fresh video/song cards show directly beneath the top category chips

                // Keep downloaded songs strictly inside the Downloads folder (NOT listed on Home tab)
                if (!uiState.networkStatus.isOnline) {
                    item(key = "home_offline_redirect_card", span = { GridItemSpan(columns) }, contentType = "offline_card") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (edgeToEdge) 12.dp else 0.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column(
                                modifier = Modifier.padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DownloadDone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(34.dp)
                                )
                                Text(
                                    text = "Downloads are saved in your Downloads folder",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (uiState.downloadedTracks.isNotEmpty()) {
                                        "You have ${uiState.downloadedTracks.size} offline songs ready in Library → Downloads."
                                    } else {
                                        "Connect to Wi-Fi or Mobile Data to stream unlimited songs on Home."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (uiState.downloadedTracks.isNotEmpty()) {
                                    Button(
                                        onClick = onOpenDownloads,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("home_open_downloads_folder_button")
                                    ) {
                                        Icon(Icons.Rounded.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Open Downloads Folder", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                } else if (uiState.isFeedLoading && onlineHomeTracks.isEmpty()) {
                    // Smart Shimmer Skeletons (Initial load) or 9s Timeout Card
                    items(count = 3, span = { GridItemSpan(columns) }) {
                        HomeVideoShimmerCard()
                    }
                    item(span = { GridItemSpan(columns) }) {
                        ShortsShelfShimmer()
                    }
                } else if (uiState.feedTimedOut && onlineHomeTracks.isEmpty()) {
                    item(span = { GridItemSpan(columns) }, contentType = "retry") {
                        NoInternetRetryCard(
                            downloadedCount = uiState.downloadedTracks.size,
                            onRetry = triggerRoyalRefresh,
                            onOpenDownloads = onOpenDownloads
                        )
                    }
                } else if (onlineHomeTracks.isEmpty()) {
                    item(span = { GridItemSpan(columns) }, contentType = "empty") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "No tracks loaded yet",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                RoyalRefreshButton(
                                    isRefreshing = uiState.isRefreshingFeed,
                                    onClick = triggerRoyalRefresh
                                )
                            }
                        }
                    }
                } else if (uiState.selectedHomeCategory == "Community") {
                    // Dedicated Community Posts & Polls tab view (SN56)
                    items(
                        items = communityPosts,
                        key = { it.id },
                        span = { GridItemSpan(columns) },
                        contentType = { "community" }
                    ) { post ->
                        val linkedTrack = onlineHomeTracks.firstOrNull { post.id.endsWith(it.id) }
                        CommunityPostCard(
                            post = post,
                            selectedPollIndex = uiState.communityPollVotes[post.id],
                            onVotePoll = onVoteCommunityPoll,
                            onOpenLinkedTrack = linkedTrack?.let { t -> { onPlayTrack(t) } }
                        )
                    }
                } else {
                    // Shorts shelf right at top when "Shorts" chip selected
                    if (uiState.selectedHomeCategory == "Shorts" && shortsTracks.isNotEmpty()) {
                        item(key = "shorts_shelf_top", span = { GridItemSpan(columns) }, contentType = "shorts") {
                            ShortsShelfRow(
                                shortsTracks = shortsTracks,
                                onOpenShort = { idx -> onOpenShorts(shortsTracks, idx) },
                                onMoreClick = onQuickActionTrack
                            )
                        }
                    }

                    // SN2: Official YouTube-style shimmer skeleton banner on pull-to-refresh
                    if (uiState.isRefreshingFeed && onlineHomeTracks.isNotEmpty()) {
                        items(
                            count = 2,
                            key = { "refresh_shimmer_$it" },
                            span = { GridItemSpan(columns) },
                            contentType = { "shimmer" }
                        ) {
                            HomeVideoShimmerCard()
                        }
                    }

                    // Main Full-Width Edge-to-Edge 16:9 YouTube Cards with Start.io Native Ad after every 7 items (7, 14, 21, ...)
                    onlineHomeTracks.forEachIndexed { index, track ->
                        val stableKey = track.youtubeVideoId
                            .removePrefix("yt_live_")
                            .removePrefix("yt_")
                            .trim()
                            .ifBlank { track.id }
                        item(key = stableKey, contentType = "video_card") {
                            YouTubeFeedVideoCard(
                                track = track,
                                isCurrentlyPlaying = playbackState.currentTrack?.id == track.id,
                                downloadProgress = uiState.activeDownloads[track.id],
                                onPlayClick = { onPlayTrack(track) },
                                onDownloadClick = { onDownloadClick(track) },
                                onMoreClick = { onMoreClick(track) },
                                onArtistClick = { onArtistClick(track) },
                                onLongPressQuickAction = { onQuickActionTrack(track) },
                                isDarkTheme = isDarkTheme,
                                edgeToEdge = edgeToEdge
                            )
                        }

                        if ((index + 1) % 7 == 0 && uiState.networkStatus.isOnline && homeNativeAds.isNotEmpty()) {
                            val slotIndex = (index + 1) / 7 - 1
                            val nativeAd = homeNativeAds[slotIndex % homeNativeAds.size]
                            item(
                                key = "home_native_ad_slot_$slotIndex",
                                span = { GridItemSpan(columns) },
                                contentType = "native_ad"
                            ) {
                                StartIoNativeAdCard(
                                    nativeAd = nativeAd,
                                    isDarkTheme = isDarkTheme,
                                    edgeToEdge = edgeToEdge,
                                    slotTag = "home_native_ad_$slotIndex"
                                )
                            }
                        }
                    }

                    // Insert Shorts Shelf cleanly on All/Videos feeds (SN54)
                    if (uiState.selectedHomeCategory == "All" && shortsTracks.isNotEmpty()) {
                        item(key = "shorts_shelf_inline", span = { GridItemSpan(columns) }, contentType = "shorts") {
                            ShortsShelfRow(
                                shortsTracks = shortsTracks,
                                onOpenShort = { idx -> onOpenShorts(shortsTracks, idx) },
                                onMoreClick = onQuickActionTrack
                            )
                        }
                    }

                    // Insert interactive Community Post / Poll card inside All feed (SN56)
                    if (uiState.selectedHomeCategory == "All" && communityPosts.isNotEmpty()) {
                        item(key = "community_poll_inline", span = { GridItemSpan(columns) }, contentType = "community") {
                            val pollPost = communityPosts.firstOrNull { it.pollOptions.isNotEmpty() } ?: communityPosts.first()
                            val linked = onlineHomeTracks.firstOrNull { pollPost.id.endsWith(it.id) }
                            CommunityPostCard(
                                post = pollPost,
                                selectedPollIndex = uiState.communityPollVotes[pollPost.id],
                                onVotePoll = onVoteCommunityPoll,
                                onOpenLinkedTrack = linked?.let { t -> { onPlayTrack(t) } }
                            )
                        }
                    }
                }

                // SN2 & SN8: Official YouTube-style shimmer skeletons for pagination, or inline Retry row on timeout
                if (uiState.isLoadingMoreFeed) {
                    items(
                        count = 2,
                        key = { "load_more_shimmer_$it" },
                        span = { GridItemSpan(columns) },
                        contentType = { "shimmer" }
                    ) {
                        HomeVideoShimmerCard()
                    }
                } else if (uiState.homeLoadMoreFailed && onlineHomeTracks.isNotEmpty()) {
                    item(key = "home_load_more_retry", span = { GridItemSpan(columns) }, contentType = "retry_footer") {
                        InlineRetryLoadMoreRow(
                            message = if (uiState.networkStatus.isOnline) "Slow network • Tap to load more songs" else "Offline • Tap to retry",
                            buttonLabel = "Load More",
                            onRetry = onLoadMoreFeed,
                            testTag = "home_load_more_retry_row"
                        )
                    }
                }
            }
        }
    }
}
