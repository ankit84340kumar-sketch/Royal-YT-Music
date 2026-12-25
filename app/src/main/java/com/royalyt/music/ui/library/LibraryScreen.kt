package com.royalyt.music.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.royalyt.music.R
import com.royalyt.music.data.local.CommentHistoryEntity
import com.royalyt.music.data.local.DownloadHistoryEntity
import com.royalyt.music.data.local.FolderEntity
import com.royalyt.music.data.local.LikeHistoryEntity
import com.royalyt.music.data.local.PlayHistoryEntity
import com.royalyt.music.data.local.SearchHistoryEntity
import com.royalyt.music.data.local.ShareHistoryEntity
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.ui.state.HistoryCategoryFilter
import com.royalyt.music.ui.state.HomeFeedCatalogs
import com.royalyt.music.ui.state.LibrarySectionTab
import com.royalyt.music.ui.state.MusicUiState

private enum class SavedVideosSubTab(val label: String) {
    SAVED("Saved Later"),
    DOWNLOADS("Downloads")
}

@Composable
fun LibraryScreen(
    uiState: MusicUiState,
    playbackState: PlaybackServiceState,
    onSelectLibraryTab: (LibrarySectionTab) -> Unit,
    onSelectHistoryFilter: (HistoryCategoryFilter) -> Unit,
    onOpenFolderDetail: (Long?) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onImportYouTubePlaylist: (String) -> Unit,
    onReorderFolderTracks: (Long, List<String>) -> Unit,
    onRemoveTrackFromPlaylist: (Long, TrackEntity) -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onDownloadMore: (TrackEntity) -> Unit,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryAllFailedDownloads: () -> Unit,
    onDismissFailedDownload: (String) -> Unit,
    onRemoveOfflineFile: (TrackEntity) -> Unit,
    onConvertVideoToAudio: (TrackEntity) -> Unit,
    onScanLocalMedia: () -> Unit,
    onRemoveLocalFileFromList: (TrackEntity) -> Unit,
    onDeleteLocalFileFromStorage: (TrackEntity) -> Unit,
    onDeleteWatchHistoryEntry: (PlayHistoryEntity) -> Unit,
    onDeleteSearchHistoryEntry: (SearchHistoryEntity) -> Unit,
    onDeleteLikeHistoryEntry: (LikeHistoryEntity) -> Unit,
    onDeleteShareHistoryEntry: (ShareHistoryEntity) -> Unit,
    onDeleteCommentHistoryEntry: (CommentHistoryEntity) -> Unit,
    onDeleteDownloadHistoryEntry: (DownloadHistoryEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val isHistoryTab = uiState.selectedLibraryTab == LibrarySectionTab.HISTORY
    val selectedTopIndex = if (isHistoryTab) 0 else 1
    var savedSubTab by remember(uiState.selectedLibraryTab) {
        mutableIntStateOf(
            when (uiState.selectedLibraryTab) {
                LibrarySectionTab.DOWNLOADS -> SavedVideosSubTab.DOWNLOADS.ordinal
                else -> SavedVideosSubTab.SAVED.ordinal
            }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // v6: Two crisp top tabs — History and Saved videos
        TabRow(
            selectedTabIndex = selectedTopIndex,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            indicator = { tabPositions ->
                if (selectedTopIndex < tabPositions.size) {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTopIndex]),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        ) {
            Tab(
                selected = selectedTopIndex == 0,
                onClick = { onSelectLibraryTab(LibrarySectionTab.HISTORY) },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("library_tab_history"),
                text = {
                    Text(
                        text = "History",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selectedTopIndex == 0) FontWeight.Bold else FontWeight.Medium,
                        color = if (selectedTopIndex == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            )
            Tab(
                selected = selectedTopIndex == 1,
                onClick = {
                    if (isHistoryTab) {
                        onSelectLibraryTab(LibrarySectionTab.PLAYLISTS)
                        savedSubTab = SavedVideosSubTab.SAVED.ordinal
                    }
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("library_tab_saved_videos"),
                text = {
                    Text(
                        text = "Saved videos",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selectedTopIndex == 1) FontWeight.Bold else FontWeight.Medium,
                        color = if (selectedTopIndex == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            )
        }

        // Active MP4 -> M4A Audio Extraction Progress Card
        if (uiState.activeConversion.isRunning) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Converting: ${uiState.activeConversion.trackTitle}",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                        Text(
                            text = "${(uiState.activeConversion.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { uiState.activeConversion.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = uiState.activeConversion.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (isHistoryTab) {
            HistoryVaultSection(
                uiState = uiState,
                onSelectFilter = onSelectHistoryFilter,
                onPlayTrack = onPlayTrack,
                onMoreClick = onDownloadMore,
                onDeleteWatchEntry = onDeleteWatchHistoryEntry,
                onDeleteSearchEntry = onDeleteSearchHistoryEntry,
                onDeleteLikeEntry = onDeleteLikeHistoryEntry,
                onDeleteShareEntry = onDeleteShareHistoryEntry,
                onDeleteCommentEntry = onDeleteCommentHistoryEntry,
                onDeleteDownloadEntry = onDeleteDownloadHistoryEntry
            )
        } else {
            // Sub-filter row inside Saved videos (preserves Watch Later, Playlists, and Downloads)
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SavedVideosSubTab.entries) { sub ->
                    val selected = savedSubTab == sub.ordinal
                    FilterChip(
                        selected = selected,
                        onClick = {
                            savedSubTab = sub.ordinal
                            when (sub) {
                                SavedVideosSubTab.DOWNLOADS -> onSelectLibraryTab(LibrarySectionTab.DOWNLOADS)
                                SavedVideosSubTab.SAVED -> onSelectLibraryTab(LibrarySectionTab.PLAYLISTS)
                            }
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("saved_subtab_${sub.name.lowercase()}"),
                        label = {
                            Text(
                                text = when (sub) {
                                    SavedVideosSubTab.SAVED -> "Saved (${uiState.watchLaterTracks.size})"
                                    SavedVideosSubTab.DOWNLOADS -> "Downloads (${uiState.downloadedTracks.size})"
                                },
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

            when (SavedVideosSubTab.entries[savedSubTab]) {
                SavedVideosSubTab.SAVED -> {
                    SavedVideosListSection(
                        tracks = (uiState.watchLaterTracks + uiState.favoriteTracks).distinctBy { it.id },
                        playbackState = playbackState,
                        onPlayTrack = onPlayTrack,
                        onMoreClick = onDownloadMore
                    )
                }
                SavedVideosSubTab.DOWNLOADS -> {
                    DownloadsVaultSection(
                        uiState = uiState,
                        playbackState = playbackState,
                        onPlayTrack = onPlayTrack,
                        onPauseDownload = onPauseDownload,
                        onResumeDownload = onResumeDownload,
                        onCancelDownload = onCancelDownload,
                        onRetryAllFailed = onRetryAllFailedDownloads,
                        onDismissFailed = onDismissFailedDownload,
                        onRemoveOfflineFile = onRemoveOfflineFile,
                        onConvertVideoToAudio = onConvertVideoToAudio
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedVideosListSection(
    tracks: List<TrackEntity>,
    playbackState: PlaybackServiceState,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onMoreClick: (TrackEntity) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(OfflineSortOrder.DATE) }
    val displayTracks = remember(tracks, searchQuery, sortOrder) {
        applyOfflineSearchAndSort(tracks, searchQuery, sortOrder)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (tracks.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search saved videos & songs...") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("saved_offline_search_field")
                )
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(OfflineSortOrder.entries) { order ->
                        FilterChip(
                            selected = sortOrder == order,
                            onClick = { sortOrder = order },
                            modifier = Modifier.height(48.dp),
                            label = { Text("Sort: ${order.label}") }
                        )
                    }
                }
            }
        }
        if (displayTracks.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (tracks.isEmpty()) {
                            "No saved or liked videos yet. Tap Save or Like on any video to keep it here offline-ready."
                        } else {
                            "No saved items match \"$searchQuery\"."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(displayTracks, key = { "saved_${it.id}" }) { track ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayTrack(track, tracks) }
                        .testTag("saved_video_item_${track.id}"),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 120.dp, height = 68.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            AsyncImage(
                                model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                                contentDescription = track.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp),
                                shape = RoundedCornerShape(5.dp),
                                color = Color.Black.copy(alpha = 0.78f)
                            ) {
                                Text(
                                    text = HomeFeedCatalogs.formatDuration(track.durationSec),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (playbackState.currentTrack?.id == track.id) {
                                    MaterialTheme.colorScheme.primary
                                } else MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = buildString {
                                    append(track.artist)
                                    if (track.viewCountText.isNotBlank()) {
                                        append(" • ")
                                        append(track.viewCountText)
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onMoreClick(track) },
                            modifier = Modifier.testTag("saved_more_btn_${track.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More options for ${track.title}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
