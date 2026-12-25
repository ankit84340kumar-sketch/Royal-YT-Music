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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.royalyt.music.service.playback.AudioTrackOption
import com.royalyt.music.service.playback.SUPPORTED_TRANSLATION_LANGUAGES

/**
 * SN5: Dedicated Audio Track, Voice Translate (TTS) & Sync Delay bottom sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioVoiceSheet(
    availableAudioTracks: List<AudioTrackOption>,
    selectedAudioLang: String?,
    selectedTranslationLang: String,
    voiceTranslateTtsEnabled: Boolean,
    audioDelayMs: Long,
    onSelectAudioTrack: (String?) -> Unit,
    onToggleVoiceTranslateTts: (Boolean) -> Unit,
    onAudioDelayChange: (Long) -> Unit,
    onOpenEqualizerBoost: () -> Unit,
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("menu_audio_voice_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Audio / Voice", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            HorizontalDivider()

            Text("Audio Language Track", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (availableAudioTracks.isEmpty()) {
                Text(
                    text = "Single default audio track detected on this stream.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedAudioLang.isNullOrBlank(),
                            onClick = { onSelectAudioTrack(null) },
                            modifier = Modifier.height(48.dp),
                            label = { Text("Auto Default") }
                        )
                    }
                    items(availableAudioTracks, key = { it.id }) { aTrack ->
                        FilterChip(
                            selected = selectedAudioLang == aTrack.languageCode,
                            onClick = { onSelectAudioTrack(aTrack.languageCode) },
                            modifier = Modifier.height(48.dp),
                            label = { Text(aTrack.label) }
                        )
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleVoiceTranslateTts(!voiceTranslateTtsEnabled) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Voice Translate (Caption TTS)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Reads translated captions aloud in ${SUPPORTED_TRANSLATION_LANGUAGES.firstOrNull { it.code == selectedTranslationLang }?.label ?: "selected language"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = voiceTranslateTtsEnabled, onCheckedChange = onToggleVoiceTranslateTts)
            }

            HorizontalDivider()

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Audio Sync Delay", style = MaterialTheme.typography.titleSmall)
                Text("${if (audioDelayMs > 0) "+" else ""}${audioDelayMs} ms", color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = audioDelayMs.toFloat(),
                onValueChange = { onAudioDelayChange((it / 50f).toInt() * 50L) },
                valueRange = -2000f..2000f
            )

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenEqualizerBoost()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("audio_voice_open_eq_button")
            ) {
                Icon(Icons.Rounded.Equalizer, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Equalizer & 300% Volume Boost")
            }
        }
    }
}
