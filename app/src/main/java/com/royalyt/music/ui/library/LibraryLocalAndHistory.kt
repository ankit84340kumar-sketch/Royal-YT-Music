package com.royalyt.music.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.royalyt.music.R
import com.royalyt.music.data.local.CommentHistoryEntity
import com.royalyt.music.data.local.DownloadHistoryEntity
import com.royalyt.music.data.local.LikeHistoryEntity
import com.royalyt.music.data.local.PlayHistoryEntity
import com.royalyt.music.data.local.SearchHistoryEntity
import com.royalyt.music.data.local.ShareHistoryEntity
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.ui.state.HistoryCategoryFilter
import com.royalyt.music.ui.state.HomeFeedCatalogs
import com.royalyt.music.ui.state.MusicUiState
import com.royalyt.music.util.permissions.PermissionGateHelper

enum class LocalMediaGroupFilter(val label: String) {
    ALL("All"),
    FOLDERS("Folders"),
    ARTISTS("Artists"),
    RECENT("Recently Added")
}

enum class OfflineSortOrder(val label: String) {
    NAME("Name"),
    DATE("Date"),
    SIZE("Size"),
    MOST_PLAYED("Most Played")
}

fun applyOfflineSearchAndSort(
    tracks: List<TrackEntity>,
    query: String,
    sortOrder: OfflineSortOrder
): List<TrackEntity> {
    val q = query.trim().lowercase()
    val filtered = if (q.isBlank()) tracks else tracks.filter {
        it.title.lowercase().contains(q) ||
            it.artist.lowercase().contains(q) ||
            it.album.lowercase().contains(q)
    }
    return when (sortOrder) {
        OfflineSortOrder.NAME -> filtered.sortedBy { it.title.lowercase() }
        OfflineSortOrder.DATE -> filtered.sortedByDescending { it.downloadedAt }
        OfflineSortOrder.SIZE -> filtered.sortedByDescending { it.fileSizeBytes }
        OfflineSortOrder.MOST_PLAYED -> filtered.sortedByDescending { it.playCount }
    }
}

@Composable
fun LocalFilesSection(
    uiState: MusicUiState,
    playbackState: PlaybackServiceState,
    onScanLocalMedia: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onConvertVideoToAudio: (TrackEntity) -> Unit,
    onRemoveFromAppList: (TrackEntity) -> Unit,
    onDeleteFromPhoneStorage: (TrackEntity) -> Unit
) {
    val context = LocalContext.current
    var pendingDeleteLocalTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var hasPermission by remember { mutableStateOf(PermissionGateHelper.hasLocalMediaPermission(context)) }
    var permanentlyDenied by remember {
        mutableStateOf(
            PermissionGateHelper.getLocalMediaPermissions().any { perm ->
                PermissionGateHelper.isPermanentlyDenied(context, perm)
            }
        )
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        results.forEach { (perm, granted) ->
            PermissionGateHelper.recordPermissionResult(context, perm, granted)
        }
        hasPermission = PermissionGateHelper.hasLocalMediaPermission(context)
        permanentlyDenied = !hasPermission && results.keys.any {
            PermissionGateHelper.isPermanentlyDenied(context, it)
        }
        if (hasPermission) {
            onScanLocalMedia()
        }
    }

    var selectedGroupFilter by remember { mutableStateOf(LocalMediaGroupFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(OfflineSortOrder.DATE) }

    val combinedLocal = remember(uiState.localAudioTracks, uiState.localVideoTracks, selectedGroupFilter, searchQuery, sortOrder) {
        val raw = uiState.localAudioTracks + uiState.localVideoTracks
        val grouped = when (selectedGroupFilter) {
            LocalMediaGroupFilter.ALL -> raw
            LocalMediaGroupFilter.FOLDERS -> raw.sortedWith(
                compareBy<TrackEntity> { (it.downloadedFolderName ?: "Local").lowercase() }
                    .thenBy { it.title.lowercase() }
            )
            LocalMediaGroupFilter.ARTISTS -> raw.sortedWith(
                compareBy<TrackEntity> { it.artist.lowercase() }
                    .thenBy { it.title.lowercase() }
            )
            LocalMediaGroupFilter.RECENT -> raw.sortedByDescending { it.downloadedAt }
        }
        applyOfflineSearchAndSort(grouped, searchQuery, sortOrder)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (uiState.isScanningLocalMedia) {
            item(key = "local_scan_linear_loader") {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .testTag("local_scan_progress_bar"),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (!hasPermission) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = "Scan Device Music & Videos",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Allow access to device audio & video files to play offline MP3, M4A, FLAC, and MP4 files or convert local videos into audio.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!permanentlyDenied) {
                            Button(
                                onClick = {
                                    mediaPermissionLauncher.launch(PermissionGateHelper.getLocalMediaPermissions())
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("grant_local_media_button")
                            ) {
                                Text("Allow Device Media Access")
                            }
                        } else {
                            OutlinedButton(
                                onClick = { PermissionGateHelper.openAppSettings(context) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Text("Open App Settings")
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${uiState.localAudioTracks.size} Audio • ${uiState.localVideoTracks.size} Videos",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onScanLocalMedia,
                        enabled = !uiState.isScanningLocalMedia,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (uiState.isScanningLocalMedia) "Scanning..." else "Rescan")
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search local songs or videos...") },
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
                        .testTag("local_offline_search_field")
                )
            }

            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(LocalMediaGroupFilter.entries) { filter ->
                        FilterChip(
                            selected = selectedGroupFilter == filter,
                            onClick = { selectedGroupFilter = filter },
                            modifier = Modifier.height(48.dp),
                            label = { Text(filter.label) }
                        )
                    }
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

            if (combinedLocal.isEmpty() && !uiState.isScanningLocalMedia) {
                item {
                    Text(
                        text = "No local audio or video files found on this device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                items(combinedLocal, key = { it.id }) { track ->
                    val isVideo = track.downloadedMimeType.startsWith("video/", true) ||
                        track.category.contains("Video", true)
                    val folderOrArtist = when (selectedGroupFilter) {
                        LocalMediaGroupFilter.FOLDERS -> track.downloadedFolderName?.ifBlank { "Local" } ?: "Local"
                        LocalMediaGroupFilter.ARTISTS -> track.artist.ifBlank { "Unknown Artist" }
                        else -> track.downloadedFolderName?.ifBlank { track.artist } ?: track.artist
                    }
                    val typeBadge = if (isVideo) "Video" else "Music"
                    val formattedDuration = HomeFeedCatalogs.formatDuration(track.durationSec)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayTrack(track, combinedLocal) }
                            .testTag("local_item_${track.id}"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = if (isVideo) 88.dp else 56.dp, height = 56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (track.thumbnailUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = track.thumbnailUrl,
                                        contentDescription = track.title,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.Audiotrack,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(3.dp),
                                    shape = RoundedCornerShape(4.dp),
                                    color = Color.Black.copy(alpha = 0.78f)
                                ) {
                                    Text(
                                        text = formattedDuration,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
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
                                Text(
                                    text = "$typeBadge • $formattedDuration • $folderOrArtist",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (track.fileSizeBytes > 0L) {
                                    Text(
                                        text = HomeFeedCatalogs.formatBytes(track.fileSizeBytes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isVideo) {
                                IconButton(onClick = { onConvertVideoToAudio(track) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Transform,
                                        contentDescription = "Extract audio from ${track.title}"
                                    )
                                }
                            }
                            IconButton(
                                onClick = { pendingDeleteLocalTrack = track },
                                modifier = Modifier.testTag("local_file_delete_${track.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove ${track.title}"
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteLocalTrack?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteLocalTrack = null },
            title = { Text("Remove Local File?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Choose how to remove \"${target.title}\":",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(
                        onClick = {
                            onRemoveFromAppList(target)
                            pendingDeleteLocalTrack = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("local_remove_from_list_button")
                    ) {
                        Text("Remove from app list only")
                    }
                    Button(
                        onClick = {
                            onDeleteFromPhoneStorage(target)
                            pendingDeleteLocalTrack = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("local_delete_from_device_button")
                    ) {
                        Text("Delete from phone storage")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteLocalTrack = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun HistoryVaultSection(
    uiState: MusicUiState,
    onSelectFilter: (HistoryCategoryFilter) -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onMoreClick: (TrackEntity) -> Unit,
    onDeleteWatchEntry: (PlayHistoryEntity) -> Unit,
    onDeleteSearchEntry: (SearchHistoryEntity) -> Unit,
    onDeleteLikeEntry: (LikeHistoryEntity) -> Unit,
    onDeleteShareEntry: (ShareHistoryEntity) -> Unit,
    onDeleteCommentEntry: (CommentHistoryEntity) -> Unit,
    onDeleteDownloadEntry: (DownloadHistoryEntity) -> Unit
) {
    val trackMap = remember(uiState.allTracks) { uiState.allTracks.associateBy { it.id } }
    var historySearchQuery by remember { mutableStateOf("") }
    val q = historySearchQuery.trim()

    val filteredWatch = remember(uiState.playHistory, q) {
        if (q.isEmpty()) uiState.playHistory
        else uiState.playHistory.filter { it.title.contains(q, true) || it.artist.contains(q, true) }
    }
    val filteredSearch = remember(uiState.searchHistory, q) {
        if (q.isEmpty()) uiState.searchHistory
        else uiState.searchHistory.filter { it.query.contains(q, true) }
    }
    val filteredLikes = remember(uiState.likeHistory, q) {
        if (q.isEmpty()) uiState.likeHistory
        else uiState.likeHistory.filter { it.title.contains(q, true) || it.artist.contains(q, true) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // v6: Inline Search history bar
        OutlinedTextField(
            value = historySearchQuery,
            onValueChange = { historySearchQuery = it },
            placeholder = { Text("Search history") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (historySearchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { historySearchQuery = "" },
                        modifier = Modifier.testTag("history_search_clear_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("history_inline_search_field")
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(HistoryCategoryFilter.entries) { filter ->
                FilterChip(
                    selected = uiState.selectedHistoryFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    modifier = Modifier.height(48.dp),
                    label = { Text(filter.label) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (uiState.selectedHistoryFilter) {
                HistoryCategoryFilter.WATCH -> {
                    if (filteredWatch.isNotEmpty()) {
                        item { HistoryHeaderText("Watch History (${filteredWatch.size})") }
                    }
                    items(filteredWatch, key = { it.historyId }) { entry ->
                        val track = trackMap[entry.trackId] ?: TrackEntity(
                            id = entry.trackId,
                            youtubeVideoId = entry.trackId.removePrefix("yt_").removePrefix("live_"),
                            title = entry.title,
                            artist = entry.artist,
                            album = "History",
                            durationSec = entry.durationSec,
                            thumbnailUrl = entry.thumbnailUrl,
                            remoteAudioUrl = ""
                        )
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlayTrack(track, listOf(track)) }
                                .testTag("watch_history_item_${entry.historyId}"),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 112.dp, height = 64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    AsyncImage(
                                        model = entry.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                                        contentDescription = entry.title,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                    Surface(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(4.dp),
                                        shape = RoundedCornerShape(4.dp),
                                        color = Color.Black.copy(alpha = 0.78f)
                                    ) {
                                        Text(
                                            text = HomeFeedCatalogs.formatDuration(entry.durationSec),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = buildString {
                                            append(entry.artist)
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
                                    Text(
                                        text = HomeFeedCatalogs.formatFriendlyHistoryTimestamp(entry.playedAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onMoreClick(track) },
                                    modifier = Modifier.testTag("watch_history_more_${entry.historyId}")
                                ) {
                                    Icon(Icons.Rounded.MoreVert, contentDescription = "More options")
                                }
                                IconButton(onClick = { onDeleteWatchEntry(entry) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove watch entry")
                                }
                            }
                        }
                    }
                }

                HistoryCategoryFilter.SEARCH -> {
                    if (filteredSearch.isNotEmpty()) {
                        item { HistoryHeaderText("Search History (${filteredSearch.size})") }
                    }
                    items(filteredSearch, key = { "${it.accountKey}_${it.query}" }) { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.query, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        text = HomeFeedCatalogs.formatFriendlyHistoryTimestamp(item.timestamp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteSearchEntry(item) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove search query")
                                }
                            }
                        }
                    }
                }

                HistoryCategoryFilter.LIKES -> {
                    if (filteredLikes.isNotEmpty()) {
                        item { HistoryHeaderText("Liked Tracks (${filteredLikes.size})") }
                    }
                    items(filteredLikes, key = { it.targetId }) { like ->
                        val track = trackMap[like.targetId]
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = track != null) { track?.let { onPlayTrack(it, listOf(it)) } },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = like.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                                    contentDescription = like.title,
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(like.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${like.artist} • ${HomeFeedCatalogs.formatFriendlyHistoryTimestamp(like.likedAt)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteLikeEntry(like) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove liked entry")
                                }
                            }
                        }
                    }
                }

                HistoryCategoryFilter.SHARES -> {
                    if (uiState.shareHistory.isNotEmpty()) {
                        item { HistoryHeaderText("Share History (${uiState.shareHistory.size})") }
                    }
                    items(uiState.shareHistory, key = { it.shareId }) { share ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(share.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${share.shareAction} • ${HomeFeedCatalogs.formatFriendlyHistoryTimestamp(share.sharedAt)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteShareEntry(share) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove share entry")
                                }
                            }
                        }
                    }
                }

                HistoryCategoryFilter.COMMENTS -> {
                    if (uiState.commentHistory.isNotEmpty()) {
                        item { HistoryHeaderText("Comments (${uiState.commentHistory.size})") }
                    }
                    items(uiState.commentHistory, key = { it.commentId }) { cmt ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cmt.targetTitle.ifBlank { cmt.targetId }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(cmt.text, style = MaterialTheme.typography.bodyMedium)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "${cmt.authorName} • ${HomeFeedCatalogs.formatFriendlyHistoryTimestamp(cmt.createdAtMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteCommentEntry(cmt) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove comment")
                                }
                            }
                        }
                    }
                }

                HistoryCategoryFilter.DOWNLOADS -> {
                    if (uiState.downloadHistory.isNotEmpty()) {
                        item { HistoryHeaderText("Download Log (${uiState.downloadHistory.size})") }
                    }
                    items(uiState.downloadHistory, key = { it.downloadId }) { dl ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(dl.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${dl.formatBadge} • ${dl.status} • ${HomeFeedCatalogs.formatFriendlyHistoryTimestamp(dl.downloadedAt)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteDownloadEntry(dl) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove download log entry")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryHeaderText(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}
