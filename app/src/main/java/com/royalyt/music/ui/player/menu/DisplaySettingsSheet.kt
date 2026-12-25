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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.royalyt.music.ui.player.VideoAspectMode
import com.royalyt.music.ui.player.VideoColorGrading
import com.royalyt.music.ui.state.HomeFeedCatalogs
import java.util.Locale

/**
 * SN5: Dedicated Display, Aspect Ratio, Color Grading, Night Filter, A-B Loop & Equalizer shortcut sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisplaySettingsSheet(
    aspectMode: VideoAspectMode,
    isLandscape: Boolean,
    colorGrading: VideoColorGrading,
    nightFilterEnabled: Boolean,
    nightFilterWarmth: Float,
    abLoopStartMs: Long?,
    abLoopEndMs: Long?,
    onSelectAspectMode: (VideoAspectMode) -> Unit,
    onToggleRotate: () -> Unit,
    onColorGradingChange: (VideoColorGrading) -> Unit,
    onToggleNightFilter: (Boolean) -> Unit,
    onNightWarmthChange: (Float) -> Unit,
    onSetAbLoopA: () -> Unit,
    onSetAbLoopB: () -> Unit,
    onClearAbLoop: () -> Unit,
    onOpenEqualizer: () -> Unit,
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("menu_display_settings_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AspectRatio, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Display / Equalizer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            HorizontalDivider()

            Text("Aspect Ratio / Screen Fit", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(VideoAspectMode.entries) { mode ->
                    FilterChip(
                        selected = aspectMode == mode,
                        onClick = { onSelectAspectMode(mode) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("aspect_mode_chip_${mode.name.lowercase()}"),
                        label = { Text(mode.label) }
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onToggleRotate,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("pro_rotate_button")
                ) {
                    Icon(Icons.Rounded.ScreenRotation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isLandscape) "Portrait" else "Landscape")
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenEqualizer()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("display_open_eq_button")
                ) {
                    Icon(Icons.Rounded.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Equalizer")
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("Color Grading", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                TextButton(
                    onClick = { onColorGradingChange(VideoColorGrading()) },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Reset")
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val nextMovie = !colorGrading.movieMode
                        onColorGradingChange(
                            if (nextMovie) VideoColorGrading(brightness = 0.04f, contrast = 1.18f, saturation = 1.22f, movieMode = true)
                            else VideoColorGrading()
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Cinema Movie Preset", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = colorGrading.movieMode,
                    onCheckedChange = { enable ->
                        onColorGradingChange(
                            if (enable) VideoColorGrading(brightness = 0.04f, contrast = 1.18f, saturation = 1.22f, movieMode = true)
                            else VideoColorGrading()
                        )
                    }
                )
            }
            Text("Brightness (${(colorGrading.brightness * 100).toInt()}%)", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = colorGrading.brightness,
                onValueChange = { onColorGradingChange(colorGrading.copy(brightness = it)) },
                valueRange = -0.35f..0.35f
            )
            Text("Contrast (${String.format(Locale.US, "%.2f", colorGrading.contrast)}x)", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = colorGrading.contrast,
                onValueChange = { onColorGradingChange(colorGrading.copy(contrast = it)) },
                valueRange = 0.6f..1.6f
            )
            Text("Saturation (${String.format(Locale.US, "%.2f", colorGrading.saturation)}x)", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = colorGrading.saturation,
                onValueChange = { onColorGradingChange(colorGrading.copy(saturation = it)) },
                valueRange = 0f..1.8f
            )

            HorizontalDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleNightFilter(!nightFilterEnabled) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.NightsStay, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("Night / Eye Comfort Filter", style = MaterialTheme.typography.titleSmall)
                }
                Switch(checked = nightFilterEnabled, onCheckedChange = onToggleNightFilter)
            }
            if (nightFilterEnabled) {
                Slider(
                    value = nightFilterWarmth,
                    onValueChange = onNightWarmthChange,
                    valueRange = 0.08f..0.42f
                )
            }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Repeat, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                val aLbl = abLoopStartMs?.let { HomeFeedCatalogs.formatMillis(it) } ?: "--:--"
                val bLbl = abLoopEndMs?.let { HomeFeedCatalogs.formatMillis(it) } ?: "--:--"
                Text("A–B Repeat ($aLbl → $bLbl)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSetAbLoopA, modifier = Modifier.weight(1f).height(48.dp)) { Text("Set A") }
                Button(onClick = onSetAbLoopB, modifier = Modifier.weight(1f).height(48.dp)) { Text("Set B") }
                OutlinedButton(onClick = onClearAbLoop, modifier = Modifier.weight(1f).height(48.dp)) { Text("Clear") }
            }
        }
    }
}
