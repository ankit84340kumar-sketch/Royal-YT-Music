package com.royalyt.music.ui.library

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.royalyt.music.R
import com.royalyt.music.data.local.FolderEntity
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.repository.DownloadQueueItemStatus
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.service.playback.QueueManager
import com.royalyt.music.ui.components.PlaylistCreateRenameDialog
import com.royalyt.music.ui.components.PlaylistImportDialog
import com.royalyt.music.ui.state.HomeFeedCatalogs
import com.royalyt.music.ui.state.MusicUiState
import com.royalyt.music.ui.theme.EmeraldOffline

@Composable
fun PlaylistsOverviewSection(
    uiState: MusicUiState,
    onOpenFolder: (FolderEntity) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onImportYouTubePlaylist: (String) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FolderEntity?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("create_playlist_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New Playlist")
                }
                OutlinedButton(
                    onClick = { showImportDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("import_playlist_button")
                ) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import URL")
                }
            }
        }

        if (uiState.playlistImportInProgress) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = uiState.playlistImportStatus,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        items(uiState.folders, key = { it.folderId }) { folder ->
            val count = uiState.folderCrossRefs.count { it.folderId == folder.folderId }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenFolder(folder) }
                    .testTag("playlist_folder_${folder.folderId}"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .background(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                RoundedCornerShape(12.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = folder.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$count tracks • ${folder.description}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!folder.isSystemDefault) {
                        IconButton(onClick = { renameTarget = folder }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Rename ${folder.name}")
                        }
                        IconButton(onClick = { onDeletePlaylist(folder.folderId) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete ${folder.name}")
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        PlaylistCreateRenameDialog(
            title = "Create Playlist",
            confirmLabel = "Create",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                onCreatePlaylist(name)
                showCreateDialog = false
            }
        )
    }

    renameTarget?.let { target ->
        PlaylistCreateRenameDialog(
            title = "Rename Playlist",
            initialName = target.name,
            confirmLabel = "Save",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                onRenamePlaylist(target.folderId, newName)
                renameTarget = null
            }
        )
    }

    if (showImportDialog) {
        PlaylistImportDialog(
            onDismiss = { showImportDialog = false },
            onImport = { url ->
                onImportYouTubePlaylist(url)
                showImportDialog = false
            }
        )
    }
}

@Composable
fun PlaylistDetailSection(
    folder: FolderEntity,
    uiState: MusicUiState,
    playbackState: PlaybackServiceState,
    onBack: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onReorderTracks: (List<String>) -> Unit,
    onRemoveTrackFromPlaylist: (Long, TrackEntity) -> Unit,
    onMoreClick: (TrackEntity) -> Unit
) {
    BackHandler(onBack = onBack)

    val trackLookup = remember(uiState.allTracks) { uiState.allTracks.associateBy { it.id } }
    val folderTracks = remember(uiState.folderCrossRefs, trackLookup, folder.folderId) {
        uiState.folderCrossRefs
            .filter { it.folderId == folder.folderId }
            .sortedBy { it.addedAt }
            .mapNotNull { trackLookup[it.trackId] }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to playlists")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = folder.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${folderTracks.size} tracks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (folderTracks.isNotEmpty()) {
                    Button(
                        onClick = { onPlayTrack(folderTracks.first(), folderTracks) },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Play All")
                    }
                }
            }
        }

        if (folderTracks.isEmpty()) {
            item {
                Text(
                    text = "No tracks saved in this playlist yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            itemsIndexed(folderTracks, key = { _, t -> t.id }) { index, track ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayTrack(track, folderTracks) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                            contentDescription = track.title,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (playbackState.currentTrack?.id == track.id) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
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
                        if (index > 0) {
                            IconButton(
                                onClick = {
                                    val reordered = QueueManager.moveItem(folderTracks, index, index - 1)
                                    onReorderTracks(reordered.map { it.id })
                                }
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                            }
                        }
                        if (index < folderTracks.lastIndex) {
                            IconButton(
                                onClick = {
                                    val reordered = QueueManager.moveItem(folderTracks, index, index + 1)
                                    onReorderTracks(reordered.map { it.id })
                                }
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                            }
                        }
                        IconButton(onClick = { onRemoveTrackFromPlaylist(folder.folderId, track) }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove ${track.title} from playlist")
                        }
                        IconButton(onClick = { onMoreClick(track) }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Options")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadsVaultSection(
    uiState: MusicUiState,
    playbackState: PlaybackServiceState,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRetryAllFailed: () -> Unit,
    onDismissFailed: (String) -> Unit,
    onRemoveOfflineFile: (TrackEntity) -> Unit,
    onConvertVideoToAudio: (TrackEntity) -> Unit
) {
    val activeList = remember(uiState.activeDownloads) { uiState.activeDownloads.values.toList() }
    var pendingDeleteDownload by remember { mutableStateOf<TrackEntity?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(OfflineSortOrder.DATE) }
    val filteredDownloads = remember(uiState.downloadedTracks, searchQuery, sortOrder) {
        applyOfflineSearchAndSort(uiState.downloadedTracks, searchQuery, sortOrder)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (uiState.isPausedForWifi) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Downloads paused: waiting for Wi-Fi (you can disable Wi-Fi-only in Settings).",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        if (activeList.isNotEmpty()) {
            item {
                Text(
                    text = "Active Downloads (${activeList.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(activeList, key = { it.trackId }) { info ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(
                                model = info.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                                contentDescription = info.trackTitle,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = info.trackTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${info.speedLabel} • ${info.percentageInt}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (info.status == DownloadQueueItemStatus.PAUSED) {
                                IconButton(onClick = { onResumeDownload(info.trackId) }) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume download")
                                }
                            } else {
                                IconButton(onClick = { onPauseDownload(info.trackId) }) {
                                    Icon(Icons.Rounded.Pause, contentDescription = "Pause download")
                                }
                            }
                            IconButton(onClick = { onCancelDownload(info.trackId) }) {
                                Icon(Icons.Rounded.Cancel, contentDescription = "Cancel download")
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { info.progress.coerceIn(0.02f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        if (uiState.failedDownloads.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Failed (${uiState.failedDownloads.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedButton(
                        onClick = onRetryAllFailed,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Retry All")
                    }
                }
            }
            items(uiState.failedDownloads, key = { it.track.id }) { failed ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(failed.track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            Text(
                                text = failed.errorReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { onDismissFailed(failed.track.id) }) {
                            Icon(Icons.Rounded.Cancel, contentDescription = "Dismiss error")
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Offline Vault (${uiState.downloadedTracks.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = HomeFeedCatalogs.formatBytes(uiState.totalDeviceStorageBytes),
                    style = MaterialTheme.typography.labelMedium,
                    color = EmeraldOffline
                )
            }
        }

        if (uiState.downloadedTracks.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search offline downloads...") },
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
                        .testTag("downloads_offline_search_field")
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

        if (filteredDownloads.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (uiState.downloadedTracks.isEmpty()) {
                            "No offline files saved yet. Tap the Download icon on any song or video to listen without internet."
                        } else {
                            "No offline downloads match \"$searchQuery\"."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            itemsIndexed(filteredDownloads, key = { _, t -> t.id }) { idx, track ->
                val serialQueue = filteredDownloads.drop(idx) + filteredDownloads.take(idx)
                val isVideoFile = track.downloadedMediaType.contains("MP4", true) ||
                    track.downloadedMimeType.startsWith("video/", true) ||
                    (track.localFilePath?.endsWith(".mp4", true) == true)

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayTrack(track, serialQueue) }
                        .testTag("offline_track_${track.id}"),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                            contentDescription = track.title,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (playbackState.currentTrack?.id == track.id) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.downloadedMediaType} • ${HomeFeedCatalogs.formatBytes(track.fileSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldOffline,
                                maxLines = 1
                            )
                        }
                        if (isVideoFile) {
                            IconButton(onClick = { onConvertVideoToAudio(track) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Transform,
                                    contentDescription = "Extract audio from video"
                                )
                            }
                        }
                        IconButton(
                            onClick = { pendingDeleteDownload = track },
                            modifier = Modifier.testTag("delete_download_${track.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete offline download"
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDeleteDownload?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteDownload = null },
            title = { Text("Delete Offline File?", fontWeight = FontWeight.Bold) },
            text = { Text("Remove \"${target.title}\" from offline downloads?") },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteDownload = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemoveOfflineFile(target)
                        pendingDeleteDownload = null
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("confirm_delete_download_button")
                ) {
                    Text("Delete")
                }
            }
        )
    }
}
