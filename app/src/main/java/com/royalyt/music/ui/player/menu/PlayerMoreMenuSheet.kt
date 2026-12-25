package com.royalyt.music.ui.player.menu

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * SN6, SN7 & SN8: Compact BG / Play Store-style 3-dots (`⋮`) menu styled with
 * lightweight frosted iPhone water-glass translucency (120 FPS, zero blur shaders).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerMoreMenuSheet(
    qualityLabel: String,
    captionsLabel: String,
    speedLabel: String,
    repeatEnabled: Boolean,
    audioOnlyEnabled: Boolean,
    isLandscape: Boolean,
    sleepTimerLabel: String,
    onOpenQuality: () -> Unit,
    onOpenPlaybackSpeed: () -> Unit,
    onToggleRepeat: (Boolean) -> Unit,
    onOpenCaptions: () -> Unit,
    onToggleAudioOnly: (Boolean) -> Unit,
    onOpenEqualizer: () -> Unit,
    onLockScreen: () -> Unit,
    onToggleRotate: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = WaterGlassChrome.sheetContainerColor()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp)
                .testTag("player_more_menu_sheet")
        ) {
            Text(
                text = "Options",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 6.dp),
                color = WaterGlassChrome.dividerColor()
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                shape = RoundedCornerShape(20.dp),
                color = WaterGlassChrome.cardContainerColor(),
                border = WaterGlassChrome.hairlineBorder()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    MoreMenuRow(
                        icon = Icons.Rounded.HighQuality,
                        title = "Quality",
                        value = qualityLabel.uppercase(),
                        testTag = "more_menu_quality",
                        onClick = { onDismiss(); onOpenQuality() }
                    )
                    GlassHairline()
                    MoreMenuRow(
                        icon = Icons.Rounded.Speed,
                        title = "Playback speed",
                        value = speedLabel.uppercase(),
                        testTag = "more_menu_speed",
                        onClick = { onDismiss(); onOpenPlaybackSpeed() }
                    )
                    GlassHairline()
                    MoreMenuSwitchRow(
                        icon = Icons.Rounded.Repeat,
                        title = "Repeat",
                        checked = repeatEnabled,
                        testTag = "more_menu_repeat_toggle",
                        onCheckedChange = onToggleRepeat
                    )
                    GlassHairline()
                    MoreMenuRow(
                        icon = Icons.Rounded.ClosedCaption,
                        title = "Caption",
                        value = captionsLabel,
                        testTag = "more_menu_captions",
                        onClick = { onDismiss(); onOpenCaptions() }
                    )
                    GlassHairline()
                    MoreMenuSwitchRow(
                        icon = Icons.Rounded.MusicNote,
                        title = "Audio Only",
                        checked = audioOnlyEnabled,
                        testTag = "more_menu_audio_only_toggle",
                        onCheckedChange = onToggleAudioOnly
                    )
                    GlassHairline()
                    MoreMenuRow(
                        icon = Icons.Rounded.Equalizer,
                        title = "Equalizer / Boost",
                        value = "300%",
                        testTag = "more_menu_equalizer",
                        onClick = { onDismiss(); onOpenEqualizer() }
                    )
                    GlassHairline()
                    MoreMenuRow(
                        icon = Icons.Rounded.Lock,
                        title = "Lock",
                        value = "",
                        testTag = "more_menu_lock",
                        onClick = { onDismiss(); onLockScreen() }
                    )
                    GlassHairline()
                    MoreMenuRow(
                        icon = Icons.Rounded.ScreenRotation,
                        title = if (isLandscape) "Portrait" else "Rotate / Fullscreen",
                        value = "",
                        testTag = "more_menu_rotate",
                        onClick = { onDismiss(); onToggleRotate() }
                    )
                    GlassHairline()
                    MoreMenuRow(
                        icon = Icons.Rounded.Bedtime,
                        title = "Sleep Timer",
                        value = sleepTimerLabel,
                        testTag = "more_menu_sleep_timer",
                        onClick = { onDismiss(); onOpenSleepTimer() }
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassHairline() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = WaterGlassChrome.dividerColor()
    )
}

@Composable
private fun MoreMenuRow(
    icon: ImageVector,
    title: String,
    value: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (value.isNotBlank()) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun MoreMenuSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
