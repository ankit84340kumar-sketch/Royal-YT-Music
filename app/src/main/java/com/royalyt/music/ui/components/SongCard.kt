package com.royalyt.music.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.repository.DownloadProgressInfo

/**
 * Modular entry point for the downsampled 120 FPS YouTube-style Song/Video card.
 */
@Composable
fun SongCard(
    track: TrackEntity,
    isCurrentlyPlaying: Boolean,
    downloadProgress: DownloadProgressInfo?,
    onPlayClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onMoreClick: () -> Unit,
    onArtistClick: () -> Unit,
    onLongPressQuickAction: (() -> Unit)? = null,
    isDarkTheme: Boolean = false,
    edgeToEdge: Boolean = false,
    modifier: Modifier = Modifier
) {
    YouTubeFeedVideoCard(
        track = track,
        isCurrentlyPlaying = isCurrentlyPlaying,
        downloadProgress = downloadProgress,
        onPlayClick = onPlayClick,
        onDownloadClick = onDownloadClick,
        onMoreClick = onMoreClick,
        onArtistClick = onArtistClick,
        onLongPressQuickAction = onLongPressQuickAction,
        isDarkTheme = isDarkTheme,
        edgeToEdge = edgeToEdge,
        modifier = modifier
    )
}
