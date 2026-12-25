package com.royalyt.music.ui.player.menu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.royalyt.music.service.playback.PlaybackServiceState
import com.royalyt.music.service.playback.SleepTimerOption
import com.royalyt.music.ui.state.HomeFeedCatalogs

/**
 * SN6, SN8 & SN10: Frosted water-glass Sleep Timer sheet inside `ui/player/menu/`.
 */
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
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = WaterGlassChrome.sheetContainerColor()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("menu_sleep_timer_sheet"),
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
                    .testTag("sleep_timer_start_custom_button")
            ) {
                Text("Start $customMinutes min Sleep Timer")
            }
        }
    }
}
