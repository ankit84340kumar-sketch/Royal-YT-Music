package com.royalyt.music.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import com.royalyt.music.data.local.AudioSoundStyle
import com.royalyt.music.data.local.CommentHistoryEntity
import com.royalyt.music.data.local.TrackEntity
import com.royalyt.music.data.remote.LyricsResult
import com.royalyt.music.data.remote.YouTubeCommentPreview
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.service.playback.SleepTimerOption
import com.royalyt.music.ui.state.HomeFeedCatalogs
import com.royalyt.music.ui.state.MusicUiState
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpNextQueueSheet(
    playbackState: PlaybackServiceState,
    onDismiss: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onRemoveItem: (String) -> Unit,
    onToggleAutoplayRadio: () -> Unit
) {
    val queue = playbackState.queue
    val currentId = playbackState.currentTrack?.id

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Up Next (${queue.size})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Autoplay Radio ${if (playbackState.isAutoplayRadioEnabled) "ON" else "OFF"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = playbackState.isAutoplayRadioEnabled,
                    onCheckedChange = { onToggleAutoplayRadio() }
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            LazyColumn(
                modifier = Modifier.height(380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(queue, key = { idx, t -> "${idx}_${t.id}" }) { index, track ->
                    val isCurrent = track.id == currentId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayTrack(track) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                            contentDescription = track.title,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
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
                            IconButton(onClick = { onMoveItem(index, index - 1) }) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                            }
                        }
                        if (index < queue.lastIndex) {
                            IconButton(onClick = { onMoveItem(index, index + 1) }) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                            }
                        }
                        if (!isCurrent) {
                            IconButton(onClick = { onRemoveItem(track.id) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove from queue")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioDspSheet(
    uiState: MusicUiState,
    playbackState: PlaybackServiceState,
    onDismiss: () -> Unit,
    onApplyProfile: (boostPercent: Int, vocal: Int, bass: Int, style: AudioSoundStyle) -> Unit,
    onSetEqualizerBand: (bandIndex: Int, levelMb: Int) -> Unit,
    onApplyEqPreset: (String) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetPitch: (Float) -> Unit,
    onSetSlowedReverbPreset: () -> Unit,
    onToggleSkipSilence: (Boolean) -> Unit,
    onSetCrossfadeSeconds: (Int) -> Unit,
    onSetAbLoopA: () -> Unit,
    onSetAbLoopB: () -> Unit,
    onClearAbLoop: () -> Unit
) {
    var boostPct by remember(uiState.volumeBoostPercent) { mutableFloatStateOf(uiState.volumeBoostPercent.toFloat()) }
    var vocalLvl by remember(uiState.toneVocalLevel) { mutableFloatStateOf(uiState.toneVocalLevel.toFloat()) }
    var bassLvl by remember(uiState.musicBassLevel) { mutableFloatStateOf(uiState.musicBassLevel.toFloat()) }
    var style by remember(uiState.audioSoundStyle) { mutableStateOf(uiState.audioSoundStyle) }
    var speedVal by remember(playbackState.playbackSpeed) { mutableFloatStateOf(playbackState.playbackSpeed) }
    var pitchVal by remember(playbackState.playbackPitch) { mutableFloatStateOf(playbackState.playbackPitch) }

    val eqPresets = remember { listOf("Flat", "Bass Boost", "Rock", "Pop", "Classical", "Dance") }
    val speeds = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }
    val crossfadeOptions = remember { listOf(0, 2, 3, 5) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Studio Audio, Pitch & Effects",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            // 0% - 300% Loudness Boost
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Volume Boost", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "${boostPct.toInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = boostPct,
                onValueChange = { boostPct = it },
                onValueChangeFinished = {
                    onApplyProfile(boostPct.toInt(), vocalLvl.toInt(), bassLvl.toInt(), style)
                },
                valueRange = 0f..300f
            )

            // Sound Styles + Slowed+Reverb one-tap preset
            Text("Sound Presets", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AudioSoundStyle.entries) { entry ->
                    FilterChip(
                        selected = style == entry,
                        onClick = {
                            style = entry
                            onApplyProfile(boostPct.toInt(), vocalLvl.toInt(), bassLvl.toInt(), style)
                        },
                        modifier = Modifier.height(48.dp),
                        label = { Text(entry.label) }
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    style = AudioSoundStyle.LO_FI
                    speedVal = 0.85f
                    pitchVal = 0.90f
                    onSetSlowedReverbPreset()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("slowed_reverb_preset_button")
            ) {
                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("One-Tap Slowed + Reverb (0.85x + Deep Hall)")
            }

            // Vocal Clarity & Music Bass
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Vocal Clarity", style = MaterialTheme.typography.titleSmall)
                Text("${vocalLvl.toInt()}", style = MaterialTheme.typography.labelLarge)
            }
            Slider(
                value = vocalLvl,
                onValueChange = { vocalLvl = it },
                onValueChangeFinished = {
                    style = AudioSoundStyle.CUSTOM
                    onApplyProfile(boostPct.toInt(), vocalLvl.toInt(), bassLvl.toInt(), style)
                },
                valueRange = -10f..10f
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Deep Bass", style = MaterialTheme.typography.titleSmall)
                Text("${bassLvl.toInt()}", style = MaterialTheme.typography.labelLarge)
            }
            Slider(
                value = bassLvl,
                onValueChange = { bassLvl = it },
                onValueChangeFinished = {
                    style = AudioSoundStyle.CUSTOM
                    onApplyProfile(boostPct.toInt(), vocalLvl.toInt(), bassLvl.toInt(), style)
                },
                valueRange = -10f..10f
            )

            HorizontalDivider()

            // Speed & Pitch (SN14)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Playback Speed", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = String.format(Locale.US, "%.2fx", speedVal),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(speeds) { sp ->
                    FilterChip(
                        selected = kotlin.math.abs(speedVal - sp) < 0.03f,
                        onClick = {
                            speedVal = sp
                            onSetSpeed(sp)
                        },
                        modifier = Modifier.height(48.dp),
                        label = { Text("${sp}x") }
                    )
                }
            }
            Slider(
                value = speedVal,
                onValueChange = { speedVal = (it * 20f).roundToInt() / 20f },
                onValueChangeFinished = { onSetSpeed(speedVal) },
                valueRange = 0.5f..2.0f
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Playback Pitch", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = String.format(Locale.US, "%.2fx", pitchVal),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (kotlin.math.abs(pitchVal - 1.0f) >= 0.02f) {
                        TextButton(onClick = {
                            pitchVal = 1.0f
                            onSetPitch(1.0f)
                        }) {
                            Text("Reset")
                        }
                    }
                }
            }
            Slider(
                value = pitchVal,
                onValueChange = { pitchVal = (it * 20f).roundToInt() / 20f },
                onValueChangeFinished = { onSetPitch(pitchVal) },
                valueRange = 0.5f..1.5f
            )

            // Skip Silence & Crossfade (SN15, SN16)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleSkipSilence(!uiState.skipSilenceEnabled) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Skip Silence", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Trim silent pauses in podcasts & vocals",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.skipSilenceEnabled,
                    onCheckedChange = onToggleSkipSilence
                )
            }

            Text("Crossfade Transition", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(crossfadeOptions) { sec ->
                    FilterChip(
                        selected = uiState.crossfadeSeconds == sec,
                        onClick = { onSetCrossfadeSeconds(sec) },
                        modifier = Modifier.height(48.dp),
                        label = { Text(if (sec == 0) "Off" else "${sec}s") }
                    )
                }
            }

            // A-B Repeat Loop (SN17)
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("A-B Repeat Loop", style = MaterialTheme.typography.titleSmall)
                    val aLabel = playbackState.abLoopStartMs?.let { HomeFeedCatalogs.formatMillis(it) } ?: "--:--"
                    val bLabel = playbackState.abLoopEndMs?.let { HomeFeedCatalogs.formatMillis(it) } ?: "--:--"
                    Text(
                        text = "A: $aLabel  ->  B: $bLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Icon(Icons.Rounded.Repeat, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onSetAbLoopA,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) { Text("Set A") }
                OutlinedButton(
                    onClick = onSetAbLoopB,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) { Text("Set B") }
                TextButton(
                    onClick = onClearAbLoop,
                    enabled = playbackState.abLoopStartMs != null || playbackState.abLoopEndMs != null,
                    modifier = Modifier.height(48.dp)
                ) { Text("Clear") }
            }

            HorizontalDivider()

            // Equalizer Presets & 5-Band EQ
            Text("5-Band Equalizer (${playbackState.eqPresetName})", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(eqPresets) { preset ->
                    FilterChip(
                        selected = playbackState.eqPresetName.equals(preset, true),
                        onClick = { onApplyEqPreset(preset) },
                        modifier = Modifier.height(48.dp),
                        label = { Text(preset) }
                    )
                }
            }

            playbackState.eqBands.forEach { band ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = band.label,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.width(64.dp)
                    )
                    Slider(
                        value = band.levelMb.toFloat(),
                        onValueChange = { v -> onSetEqualizerBand(band.bandIndex.toInt(), v.toInt()) },
                        valueRange = band.minLevelMb.toFloat()..band.maxLevelMb.toFloat(),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoQualitySheet(
    currentQuality: String,
    onDismiss: () -> Unit,
    onSelectQuality: (String) -> Unit
) {
    val options = remember {
        listOf(
            "Auto" to "Adaptive smooth streaming based on network",
            "1080p" to "Full HD crisp picture quality",
            "720p" to "HD balanced clarity & speed",
            "480p" to "Standard definition",
            "360p" to "Medium data saver resolution",
            "144p" to "Ultra low bandwidth mode"
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Hd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = "Video Stream Quality",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "Applies immediately to active video playback",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

            options.forEach { (quality, desc) ->
                val selected = currentQuality.equals(quality, ignoreCase = true)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onSelectQuality(quality)
                            onDismiss()
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = quality,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected $quality",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsBottomSheet(
    track: TrackEntity,
    liveComments: List<YouTubeCommentPreview>,
    localComments: List<CommentHistoryEntity>,
    totalCountText: String,
    hasMore: Boolean,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onLoadMore: () -> Unit,
    onPostLocalComment: (String) -> Unit
) {
    var commentDraft by remember { mutableStateOf("") }
    var sortNewest by remember { mutableStateOf(false) }

    val sortedLiveComments = remember(liveComments, sortNewest) {
        if (sortNewest) liveComments.asReversed() else liveComments
    }
    val sortedLocalComments = remember(localComments, sortNewest) {
        if (sortNewest) localComments.sortedByDescending { it.createdAtMs } else localComments
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (totalCountText.isNotBlank()) "Comments ($totalCountText)" else "Comments",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close comments")
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !sortNewest,
                    onClick = { sortNewest = false },
                    label = { Text("Top") },
                    modifier = Modifier.testTag("comments_sort_top")
                )
                FilterChip(
                    selected = sortNewest,
                    onClick = { sortNewest = true },
                    label = { Text("Newest") },
                    modifier = Modifier.testTag("comments_sort_newest")
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = commentDraft,
                    onValueChange = { commentDraft = it },
                    placeholder = { Text("Add a local note or comment...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        if (commentDraft.isNotBlank()) {
                            onPostLocalComment(commentDraft)
                            commentDraft = ""
                        }
                    },
                    modifier = Modifier.testTag("post_comment_sheet_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Post comment")
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (sortedLocalComments.isNotEmpty()) {
                    item {
                        Text(
                            text = "Your Notes (${sortedLocalComments.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(sortedLocalComments, key = { it.commentId }) { cmt ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "${cmt.authorName} • ${HomeFeedCatalogs.formatRelativeTime(cmt.createdAtMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(cmt.text, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                if (sortedLiveComments.isNotEmpty()) {
                    item {
                        Text(
                            text = if (sortNewest) "Newest Comments" else "Top Comments",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    itemsIndexed(sortedLiveComments, key = { idx, c -> "${idx}_${c.author}_${c.text.hashCode()}" }) { _, cmt ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AsyncImage(
                                model = cmt.avatarUrl.ifBlank { R.drawable.royal_yt_logo },
                                contentDescription = cmt.author,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(17.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = buildString {
                                        append(cmt.author)
                                        if (cmt.publishedText.isNotBlank()) {
                                            append(" • ")
                                            append(cmt.publishedText)
                                        }
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(cmt.text, style = MaterialTheme.typography.bodyMedium)
                                if (cmt.likesText.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ThumbUp,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = cmt.likesText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (!isLoading && localComments.isEmpty()) {
                    item {
                        Text(
                            text = "No comments available yet for this video.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 20.dp)
                        )
                    }
                }

                if (isLoading) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                    }
                } else if (hasMore) {
                    item {
                        OutlinedButton(
                            onClick = onLoadMore,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Load More Comments")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(
    playbackState: PlaybackServiceState,
    onDismiss: () -> Unit,
    onSelectOption: (SleepTimerOption) -> Unit,
    onSelectCustomMinutes: (Int) -> Unit
) {
    var customMinutes by remember { mutableIntStateOf(playbackState.sleepTimerCustomMinutes ?: 25) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Sleep Timer",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            playbackState.sleepTimerRemainingSec?.let { sec ->
                Text(
                    text = "Remaining: ${HomeFeedCatalogs.formatDuration(sec)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SleepTimerOption.entries.filter { it != SleepTimerOption.CUSTOM }) { opt ->
                    FilterChip(
                        selected = playbackState.sleepTimerOption == opt,
                        onClick = {
                            onSelectOption(opt)
                            onDismiss()
                        },
                        modifier = Modifier.height(48.dp),
                        label = { Text(opt.label) }
                    )
                }
            }
            Text("Custom Duration: $customMinutes min", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = customMinutes.toFloat(),
                onValueChange = { customMinutes = it.toInt().coerceIn(5, 180) },
                valueRange = 5f..180f
            )
            Button(
                onClick = {
                    onSelectCustomMinutes(customMinutes)
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Start $customMinutes min Sleep Timer")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsAndWatchDetailsSheet(
    track: TrackEntity,
    uiState: MusicUiState,
    playbackState: PlaybackServiceState,
    onDismiss: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPostComment: (String) -> Unit,
    onPlayRelated: (TrackEntity) -> Unit
) {
    var commentDraft by remember { mutableStateOf("") }
    val posMs = playbackState.currentPositionMs

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .height(460.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    text = "Lyrics & Track Details",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            // Live Synced or Plain Lyrics
            when (val res = uiState.lyricsResult) {
                is LyricsResult.Loading -> item {
                    Text("Searching synced lyrics...", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is LyricsResult.Synced -> {
                    val activeIndex = res.lines.indexOfLast { it.timeMs <= posMs }.coerceAtLeast(0)
                    itemsIndexed(res.lines) { idx, line ->
                        val active = idx == activeIndex
                        Text(
                            text = line.text,
                            style = if (active) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSeekTo(line.timeMs) }
                                .padding(vertical = 4.dp)
                        )
                    }
                }
                is LyricsResult.Plain -> item {
                    Text(res.lyricsText, style = MaterialTheme.typography.bodyMedium)
                }
                is LyricsResult.NotFound -> item {
                    Text(res.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is LyricsResult.Idle -> {}
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text("Add Local Note / Comment", style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = commentDraft,
                        onValueChange = { commentDraft = it },
                        placeholder = { Text("Write a note or comment...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (commentDraft.isNotBlank()) {
                                onPostComment(commentDraft)
                                commentDraft = ""
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Post comment")
                    }
                }
            }

            if (uiState.relatedInfiniteTracks.isNotEmpty()) {
                item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text("Related Tracks", style = MaterialTheme.typography.titleSmall)
                }
                items(uiState.relatedInfiniteTracks.take(10), key = { it.track.id }) { related ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onPlayRelated(related.track)
                                onDismiss()
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = related.track.thumbnailUrl.ifBlank { R.drawable.royal_yt_logo },
                            contentDescription = related.track.title,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(related.track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(related.track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
