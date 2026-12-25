package com.royalyt.music.ui.player.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.royalyt.music.data.local.CaptionPositionOption
import com.royalyt.music.service.playback.CaptionTrackOption
import com.royalyt.music.service.playback.SUPPORTED_TRANSLATION_LANGUAGES
import com.royalyt.music.service.playback.SubtitleStyleSettings
import kotlin.math.abs

private val CAPTION_COLOR_SWATCHES: List<Pair<String, Long>> = listOf(
    "White" to 0xFFFFFFFFL,
    "Yellow" to 0xFFFFEB3BL,
    "Cyan" to 0xFF40C4FFL,
    "Green" to 0xFF69F0AEL,
    "Orange" to 0xFFFFAB40L,
    "Pink" to 0xFFFF80ABL
)

/**
 * SN6, SN7, SN8 & SN9: Frosted water-glass Captions sheet with:
 * - Multi-language live translation
 * - 3 Positions (Top, Middle, Bottom)
 * - Font Size (Small, Medium, Large) + slider
 * - Custom Text Color picker (applied consistently across all languages and persisted in DataStore)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptionsSettingsSheet(
    isLocalVideo: Boolean,
    captionsEnabled: Boolean,
    availableCaptionTracks: List<CaptionTrackOption>,
    selectedCaptionTrackId: String?,
    selectedTranslationLang: String,
    captionNotice: String?,
    subtitleStyle: SubtitleStyleSettings,
    subtitleDelayMs: Long,
    onToggleCaptions: (Boolean) -> Unit,
    onSelectCaptionTrack: (CaptionTrackOption) -> Unit,
    onSelectTranslationLang: (String) -> Unit,
    onPickExternalSubtitleFile: () -> Unit,
    onRunLocalSpeechToCaption: () -> Unit,
    onSubtitleStyleChange: (SubtitleStyleSettings) -> Unit,
    onSubtitleDelayChange: (Long) -> Unit,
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
                .testTag("menu_captions_settings_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clickable { onToggleCaptions(!captionsEnabled) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.ClosedCaption, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Captions (CC)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Switch(checked = captionsEnabled, onCheckedChange = onToggleCaptions)
            }

            if (!captionNotice.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = WaterGlassChrome.cardContainerColor(),
                    border = WaterGlassChrome.hairlineBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = captionNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPickExternalSubtitleFile,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("load_external_srt_button")
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Load .srt/.vtt", maxLines = 1)
                }
                if (isLocalVideo) {
                    OutlinedButton(
                        onClick = onRunLocalSpeechToCaption,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("local_speech_caption_button")
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Voice Caption", maxLines = 1)
                    }
                }
            }

            if (availableCaptionTracks.isNotEmpty()) {
                Text("Available Tracks", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(availableCaptionTracks, key = { it.id }) { trackOpt ->
                        FilterChip(
                            selected = selectedCaptionTrackId == trackOpt.id,
                            onClick = { onSelectCaptionTrack(trackOpt) },
                            modifier = Modifier.height(48.dp),
                            label = { Text(trackOpt.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Translate, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text("Live Translate To", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SUPPORTED_TRANSLATION_LANGUAGES, key = { it.code }) { lang ->
                    FilterChip(
                        selected = selectedTranslationLang == lang.code,
                        onClick = { onSelectTranslationLang(lang.code) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("caption_lang_${lang.code}"),
                        label = { Text(lang.label) }
                    )
                }
            }

            HorizontalDivider(color = WaterGlassChrome.dividerColor())

            // SN6: 3 Position choices (Top, Middle, Bottom)
            Text("Caption Position", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptionPositionOption.entries.forEach { pos ->
                    FilterChip(
                        selected = subtitleStyle.position == pos,
                        onClick = { onSubtitleStyleChange(subtitleStyle.copy(position = pos)) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("caption_pos_${pos.id.lowercase()}"),
                        label = { Text(pos.label, maxLines = 1) }
                    )
                }
            }

            // SN6: Font size choices + fine slider
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Font Size", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("${subtitleStyle.fontSizeSp.toInt()} sp", color = MaterialTheme.colorScheme.primary)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Small" to 13f, "Medium" to 16f, "Large" to 20f).forEach { (lbl, sp) ->
                    FilterChip(
                        selected = abs(subtitleStyle.fontSizeSp - sp) < 1f,
                        onClick = { onSubtitleStyleChange(subtitleStyle.copy(fontSizeSp = sp)) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("caption_size_${lbl.lowercase()}"),
                        label = { Text(lbl, maxLines = 1) }
                    )
                }
            }
            Slider(
                value = subtitleStyle.fontSizeSp,
                onValueChange = { onSubtitleStyleChange(subtitleStyle.copy(fontSizeSp = it)) },
                valueRange = 11f..26f
            )

            // SN6 & SN7: Custom Text Color picker
            Text("Text Color", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CAPTION_COLOR_SWATCHES.forEach { (name, hex) ->
                    val isSelected = subtitleStyle.textColorHex == hex
                    val swatchColor = Color(hex.toInt())
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(
                                width = if (isSelected) 3.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            )
                            .clickable { onSubtitleStyleChange(subtitleStyle.copy(textColorHex = hex)) }
                            .testTag("caption_color_${name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "$name selected",
                                tint = Color.Black,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = WaterGlassChrome.dividerColor())

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Subtitle Sync Delay", style = MaterialTheme.typography.titleSmall)
                Text("${if (subtitleDelayMs > 0) "+" else ""}${subtitleDelayMs} ms", color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = subtitleDelayMs.toFloat(),
                onValueChange = { onSubtitleDelayChange((it / 100f).toInt() * 100L) },
                valueRange = -5000f..5000f
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Backdrop Opacity", style = MaterialTheme.typography.titleSmall)
                Text("${(subtitleStyle.backgroundOpacity * 100).toInt()}%", color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = subtitleStyle.backgroundOpacity,
                onValueChange = { onSubtitleStyleChange(subtitleStyle.copy(backgroundOpacity = it)) },
                valueRange = 0.25f..1f
            )
        }
    }
}
