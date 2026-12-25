package com.royalyt.music.ui.profile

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.WatchLater
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.royalyt.music.R
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.royalyt.music.data.local.FolderEntity
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.ui.components.HorizontalShelfShimmer
import com.royalyt.music.ui.library.PlaylistDetailSection
import com.royalyt.music.ui.library.PlaylistsOverviewSection
import com.royalyt.music.ui.state.HistoryCategoryFilter
import com.royalyt.music.ui.state.LibrarySectionTab
import com.royalyt.music.ui.state.ListeningStatsSummary
import com.royalyt.music.ui.state.MusicUiState
import com.royalyt.music.ui.state.SettingsSubPage

@Composable
fun ProfileScreen(
    uiState: MusicUiState,
    playbackState: PlaybackServiceState,
    onSignInWithGoogle: () -> Unit,
    onSignOut: () -> Unit,
    onOpenStatsRecap: () -> Unit,
    onOpenLibraryTab: (LibrarySectionTab, HistoryCategoryFilter?) -> Unit,
    onOpenSettingsPage: (SettingsSubPage) -> Unit,
    onOpenFolderDetail: (Long?) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onImportYouTubePlaylist: (String) -> Unit,
    onReorderFolderTracks: (Long, List<String>) -> Unit,
    onRemoveTrackFromPlaylist: (Long, TrackEntity) -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onMoreClick: (TrackEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var showPlaylistsManager by remember { mutableStateOf(false) }
    val activeFolder: FolderEntity? = uiState.activeFolderDetailId?.let { id ->
        uiState.folders.firstOrNull { it.folderId == id }
    }
    if (showPlaylistsManager || activeFolder != null) {
        BackHandler {
            if (activeFolder != null) onOpenFolderDetail(null) else showPlaylistsManager = false
        }
        Column(modifier = modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    if (activeFolder != null) onOpenFolderDetail(null) else showPlaylistsManager = false
                }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to You")
                }
                Text(
                    text = activeFolder?.name ?: "Playlists",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            if (activeFolder != null) {
                PlaylistDetailSection(
                    folder = activeFolder,
                    uiState = uiState,
                    playbackState = playbackState,
                    onBack = { onOpenFolderDetail(null) },
                    onPlayTrack = onPlayTrack,
                    onReorderTracks = { ids -> onReorderFolderTracks(activeFolder.folderId, ids) },
                    onRemoveTrackFromPlaylist = onRemoveTrackFromPlaylist,
                    onMoreClick = onMoreClick
                )
            } else {
                PlaylistsOverviewSection(
                    uiState = uiState,
                    onOpenFolder = { onOpenFolderDetail(it.folderId) },
                    onCreatePlaylist = onCreatePlaylist,
                    onRenamePlaylist = onRenamePlaylist,
                    onDeletePlaylist = onDeletePlaylist,
                    onImportYouTubePlaylist = onImportYouTubePlaylist
                )
            }
        }
        return
    }
    val account = uiState.accountProfile

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Account Identity Card (Google Credential Manager Only — Zero Password Forms)
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (account.isSignedIn && account.photoUrl.isNotBlank()) {
                            AsyncImage(
                                model = account.photoUrl,
                                contentDescription = account.displayName,
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (account.isSignedIn) account.displayName else "Sign in to view your history & liked videos",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (account.isSignedIn) {
                                    listOfNotNull(
                                        account.channelHandle.takeIf { it.isNotBlank() },
                                        account.email.takeIf { it.isNotBlank() }
                                    ).joinToString(" • ")
                                } else {
                                    "Your local downloads and Library stay available offline."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (account.isSignedIn) {
                        OutlinedButton(
                            onClick = onSignOut,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("google_sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sign Out")
                        }
                    } else {
                        Button(
                            onClick = onSignInWithGoogle,
                            enabled = !uiState.isSigningIn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("google_sign_in_button")
                        ) {
                            if (uiState.isSigningIn) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.5.dp
                                )
                            } else {
                                Text("Continue with Google")
                            }
                        }
                    }
                }
            }
        }

        // Listening Stats Card
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenStatsRecap)
                    .testTag("stats_recap_card"),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                RoundedCornerShape(12.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BarChart,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Your Listening Recap",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${uiState.statsSummary.totalMinutesPlayed} min listened • ${uiState.statsSummary.totalPlays} plays",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Account-Synced Shortcuts (Signed-In Only) vs Local Downloads Shortcut
        if (account.isSignedIn) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Watch History",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                    TextButton(
                        onClick = { onOpenLibraryTab(LibrarySectionTab.HISTORY, HistoryCategoryFilter.WATCH) },
                        modifier = Modifier.testTag("you_history_view_all_button")
                    ) {
                        Text("View all")
                    }
                }
            }
            if (uiState.isYouSyncing) {
                item {
                    HorizontalShelfShimmer()
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatCountCard(
                        title = "Watched",
                        value = "${uiState.playHistory.size}",
                        icon = Icons.Rounded.History,
                        onClick = { onOpenLibraryTab(LibrarySectionTab.HISTORY, HistoryCategoryFilter.WATCH) },
                        modifier = Modifier.weight(1f)
                    )
                    StatCountCard(
                        title = "Liked",
                        value = "${uiState.likeHistory.size}",
                        icon = Icons.Rounded.Favorite,
                        onClick = { onOpenLibraryTab(LibrarySectionTab.HISTORY, HistoryCategoryFilter.LIKES) },
                        modifier = Modifier.weight(1f)
                    )
                    StatCountCard(
                        title = "Downloads",
                        value = "${uiState.downloadedTracks.size}",
                        icon = Icons.Rounded.DownloadDone,
                        onClick = { onOpenLibraryTab(LibrarySectionTab.DOWNLOADS, null) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatCountCard(
                        title = "Watch later",
                        value = "${uiState.watchLaterTracks.size}",
                        icon = Icons.Rounded.WatchLater,
                        onClick = { onOpenLibraryTab(LibrarySectionTab.PLAYLISTS, null) },
                        modifier = Modifier.weight(1f)
                    )
                    StatCountCard(
                        title = "Subscriptions",
                        value = "${uiState.subscribedChannels.size}",
                        icon = Icons.Rounded.Subscriptions,
                        onClick = { onOpenLibraryTab(LibrarySectionTab.PLAYLISTS, null) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // SN57: Playlists Section strictly inside You Tab (including auto "Most Played" playlist)
        item {
            val mostPlayedTracks = remember(uiState.allTracks, uiState.reportedVideoIds) {
                uiState.allTracks
                    .filter { it.playCount > 0 && it.id !in uiState.reportedVideoIds }
                    .sortedByDescending { it.playCount }
                    .take(25)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Playlists",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                    )
                    TextButton(
                        onClick = { showPlaylistsManager = true },
                        modifier = Modifier.testTag("you_playlists_view_all_button")
                    ) {
                        Text("Manage (${uiState.folders.size})")
                    }
                }
                if (uiState.isYouSyncing && account.isSignedIn) {
                    HorizontalShelfShimmer()
                } else {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp)
                    ) {
                        // Auto-generated "Most Played" Playlist
                        item(key = "auto_most_played") {
                            Surface(
                                modifier = Modifier
                                    .width(156.dp)
                                    .clickable(enabled = mostPlayedTracks.isNotEmpty()) {
                                        mostPlayedTracks.firstOrNull()?.let { first ->
                                            onPlayTrack(first, mostPlayedTracks)
                                        }
                                    }
                                    .testTag("you_most_played_playlist_card"),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Most Played",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Most Played",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "${mostPlayedTracks.size} tracks • Auto",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        items(uiState.folders, key = { "you_folder_${it.folderId}" }) { folder ->
                            val count = uiState.folderCrossRefs.count { it.folderId == folder.folderId }
                            Surface(
                                modifier = Modifier
                                    .width(156.dp)
                                    .clickable { onOpenFolderDetail(folder.folderId) }
                                    .testTag("you_playlist_card_${folder.folderId}"),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Folder,
                                        contentDescription = folder.name,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = folder.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "$count tracks",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        item(key = "you_new_playlist_tile") {
                            Surface(
                                modifier = Modifier
                                    .width(136.dp)
                                    .clickable { showPlaylistsManager = true }
                                    .testTag("you_new_playlist_tile"),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "New Playlist",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "New Playlist",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "Create or import",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Settings & Pages",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp, start = 4.dp)
            )
        }

        item {
            ProfileNavRow(
                icon = Icons.Rounded.DownloadDone,
                title = "Downloads",
                subtitle = "${uiState.downloadedTracks.size} offline files saved",
                onClick = { onOpenLibraryTab(LibrarySectionTab.DOWNLOADS, null) }
            )
        }
        item {
            ProfileNavRow(
                icon = Icons.Rounded.Palette,
                title = "Appearance",
                subtitle = "${uiState.appearanceMode.label} • ${uiState.themeAccentColor.label}",
                onClick = { onOpenSettingsPage(SettingsSubPage.APPEARANCE) }
            )
        }
        item {
            ProfileNavRow(
                icon = Icons.Rounded.GraphicEq,
                title = "Playback & Audio",
                subtitle = "${uiState.defaultPlayerMode.label} • Background playback & quality",
                onClick = { onOpenSettingsPage(SettingsSubPage.PLAYBACK) }
            )
        }
        item {
            ProfileNavRow(
                icon = Icons.Rounded.Equalizer,
                title = "Advanced Audio",
                subtitle = "Skip Silence, SponsorBlock & Crossfade",
                onClick = { onOpenSettingsPage(SettingsSubPage.ADVANCED_AUDIO) }
            )
        }
        item {
            ProfileNavRow(
                icon = Icons.Rounded.Security,
                title = "Account & Preferences",
                subtitle = "Playback History, Search History & App Lock",
                onClick = { onOpenSettingsPage(SettingsSubPage.ACCOUNT_PREFS) }
            )
        }
        item {
            ProfileNavRow(
                icon = Icons.Rounded.PrivacyTip,
                title = "Privacy Policy",
                subtitle = "Ad-free local storage & permissions",
                onClick = { onOpenSettingsPage(SettingsSubPage.PRIVACY_POLICY) }
            )
        }
        item {
            ProfileNavRow(
                icon = Icons.Rounded.Gavel,
                title = "Terms of Service",
                subtitle = "User agreement & content policy",
                onClick = { onOpenSettingsPage(SettingsSubPage.TERMS_OF_SERVICE) }
            )
        }
        item {
            ProfileNavRow(
                icon = Icons.Rounded.Info,
                title = "About Royal YT Music",
                subtitle = "v6.0 • Developer info & website",
                onClick = { onOpenSettingsPage(SettingsSubPage.ABOUT) }
            )
        }
    }
}

@Composable
private fun ProfileNavRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("profile_row_${title.lowercase().replace(" ", "_").replace("&", "and")}"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatCountCard(
    title: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary)
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsRecapScreen(
    stats: ListeningStatsSummary,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("Listening Statistics", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${stats.totalMinutesPlayed}", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.primary)
                                Text("Minutes Played", style = MaterialTheme.typography.bodySmall)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${stats.totalPlays}", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.primary)
                                Text("Total Plays", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                if (stats.dailyMinutesLast7Days.isNotEmpty()) {
                    val maxMin = stats.dailyMinutesLast7Days.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Last 7 Days Activity", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                stats.dailyMinutesLast7Days.forEach { (day, mins) ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(day, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(42.dp))
                                        LinearProgressIndicator(
                                            progress = { (mins.toFloat() / maxMin.toFloat()).coerceIn(0f, 1f) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(8.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("${mins}m", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }

                if (stats.topArtists.isNotEmpty()) {
                    item {
                        Text("Top Artists", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    items(stats.topArtists) { (artist, mins) ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(artist, style = MaterialTheme.typography.titleSmall)
                                Text("$mins min", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                if (stats.topTracks.isNotEmpty()) {
                    item {
                        Text("Most Played Tracks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    items(stats.topTracks) { (track, count) ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                                    contentDescription = track.title,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text("${count}x", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
