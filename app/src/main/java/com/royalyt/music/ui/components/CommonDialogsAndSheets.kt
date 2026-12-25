package com.royalyt.music.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.royalyt.music.data.local.DownloadFormatOption
import com.royalyt.music.data.local.FolderEntity
import com.royalyt.music.data.local.FolderTrackCrossRef
import com.royalyt.music.data.local.TrackEntity

@Composable
fun DownloadFormatPickerDialog(
    track: TrackEntity,
    folders: List<FolderEntity>,
    defaultFormat: DownloadFormatOption,
    onDismiss: () -> Unit,
    onConfirm: (folderId: Long, format: DownloadFormatOption) -> Unit
) {
    var selectedFormat by remember(track.id) { mutableStateOf(defaultFormat) }
    var selectedFolderId by remember(track.id, folders) {
        mutableStateOf(folders.firstOrNull()?.folderId ?: 1L)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Download Offline",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (track.isDownloaded) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                        ) {
                            Text(
                                text = "Already saved offline on device (${track.downloadedMediaType})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Audio Formats",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                items(DownloadFormatOption.mp3Options) { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedFormat = option }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedFormat == option,
                            onClick = { selectedFormat = option }
                        )
                        Icon(
                            imageVector = Icons.Rounded.Audiotrack,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = option.formatEstimatedSize(track.durationSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    Text(
                        text = "Video Formats",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                items(DownloadFormatOption.mp4Options) { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedFormat = option }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedFormat == option,
                            onClick = { selectedFormat = option }
                        )
                        Icon(
                            imageVector = Icons.Rounded.Videocam,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = option.formatEstimatedSize(track.durationSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (folders.isNotEmpty()) {
                    item {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        Text(
                            text = "Save to Playlist Folder",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(folders) { folder ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedFolderId = folder.folderId }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedFolderId == folder.folderId,
                                onClick = { selectedFolderId = folder.folderId }
                            )
                            Text(
                                text = folder.name,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedFolderId, selectedFormat) },
                modifier = Modifier.testTag("confirm_download_button")
            ) {
                Text("Download")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun FolderPickerDialog(
    track: TrackEntity,
    folders: List<FolderEntity>,
    crossRefs: List<FolderTrackCrossRef>,
    onDismiss: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onSave: (selectedFolderIds: Set<Long>, saveWatchLater: Boolean) -> Unit
) {
    val initialSelected = remember(track.id, crossRefs) {
        crossRefs.filter { it.trackId == track.id }.map { it.folderId }.toSet()
    }
    var selectedIds by remember(track.id) { mutableStateOf(initialSelected) }
    var watchLater by remember(track.id) { mutableStateOf(track.isSavedWatchLater) }
    var newPlaylistName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save to Playlists", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        label = { Text("New playlist") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            if (newPlaylistName.isNotBlank()) {
                                onCreatePlaylist(newPlaylistName.trim())
                                newPlaylistName = ""
                            }
                        }
                    ) {
                        Text("Add")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.height(230.dp)) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { watchLater = !watchLater }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = watchLater, onCheckedChange = { watchLater = it })
                            Text("Watch Later", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    items(folders, key = { it.folderId }) { folder ->
                        val checked = selectedIds.contains(folder.folderId)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedIds = if (checked) selectedIds - folder.folderId else selectedIds + folder.folderId
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { next ->
                                    selectedIds = if (next) selectedIds + folder.folderId else selectedIds - folder.folderId
                                }
                            )
                            Text(folder.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(selectedIds, watchLater) },
                modifier = Modifier.testTag("save_playlist_memberships_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun PlaylistCreateRenameDialog(
    title: String,
    initialName: String = "",
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Playlist name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) onConfirm(name.trim())
                },
                enabled = name.isNotBlank()
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun PlaylistImportDialog(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit
) {
    var urlText by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import YouTube Playlist", style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(
                value = urlText,
                onValueChange = { urlText = it },
                label = { Text("Paste playlist URL or ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (urlText.isNotBlank()) onImport(urlText.trim())
                },
                enabled = urlText.isNotBlank()
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackOptionsSheet(
    track: TrackEntity,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit = {},
    onPlayInBackground: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleWatchLater: () -> Unit,
    onSaveToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onRemoveOffline: () -> Unit,
    onConvertMp4ToAudio: () -> Unit,
    onShare: () -> Unit,
    onShareOfflineFile: () -> Unit,
    onOpenChannel: () -> Unit,
    onReportTrack: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val canConvertVideoToAudio = !track.localFilePath.isNullOrBlank() &&
        (track.downloadedMediaType.contains("MP4", true) ||
            track.downloadedMimeType.startsWith("video/", true) ||
            track.localFilePath.endsWith(".mp4", true) ||
            track.category.contains("Video", true))

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SheetOptionRow(Icons.Rounded.Headphones, "Play in Background") {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onPlayInBackground()
                onDismiss()
            }
            SheetOptionRow(Icons.Rounded.QueueMusic, "Play Next") {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onPlayNext()
                onDismiss()
            }
            SheetOptionRow(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to Queue") {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onAddToQueue()
                onDismiss()
            }
            SheetOptionRow(
                if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (track.isFavorite) "Remove from Likes" else "Like Track"
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleFavorite()
                onDismiss()
            }
            SheetOptionRow(
                if (track.isSavedWatchLater) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                if (track.isSavedWatchLater) "Remove from Watch Later" else "Save to Watch Later"
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleWatchLater()
                onDismiss()
            }
            SheetOptionRow(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to Playlist") {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSaveToPlaylist()
            }
            if (!track.isDownloaded && !track.isLocal) {
                SheetOptionRow(Icons.Rounded.Download, "Download MP3 / MP4") {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onDownload()
                }
            }
            if (track.isDownloaded && !track.isLocal) {
                SheetOptionRow(Icons.Rounded.DeleteOutline, "Delete Offline File") {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onRemoveOffline()
                    onDismiss()
                }
            }
            if (canConvertVideoToAudio) {
                SheetOptionRow(Icons.Rounded.Transform, "Extract Audio (MP4 -> M4A)") {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onConvertMp4ToAudio()
                    onDismiss()
                }
            }
            if (track.isDownloaded || track.isLocal) {
                SheetOptionRow(Icons.Rounded.Share, "Share File (Offline)") {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onShareOfflineFile()
                    onDismiss()
                }
            }
            if (!track.isLocal) {
                SheetOptionRow(Icons.Rounded.PersonSearch, "View Channel (${track.artist})") {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenChannel()
                    onDismiss()
                }
                SheetOptionRow(Icons.Rounded.Share, "Share Link") {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onShare()
                    onDismiss()
                }
            }
            SheetOptionRow(Icons.Rounded.Flag, "Report Video / Song") {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onReportTrack()
            }
        }
    }
}

@Composable
private fun SheetOptionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
