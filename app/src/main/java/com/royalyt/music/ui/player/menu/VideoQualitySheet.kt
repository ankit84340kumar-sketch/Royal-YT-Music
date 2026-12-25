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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class QualityChoice(
    val label: String,
    val subtitle: String,
    val isAudioOnly: Boolean = false
)

private val PLAYER_QUALITY_CHOICES = listOf(
    QualityChoice("Auto", "Recommended for your connection"),
    QualityChoice("144p", "Ultra data saver"),
    QualityChoice("240p", "Low data usage"),
    QualityChoice("360p", "Standard smooth playback"),
    QualityChoice("480p", "Clear picture quality"),
    QualityChoice("720p", "Crisp HD video"),
    QualityChoice("1080p", "Sharp Full HD video"),
    QualityChoice("Audio Only", "Save data • Play audio stream only", isAudioOnly = true)
)

/**
 * SN6, SN8 & SN10: Frosted water-glass Video / Audio Quality selector bottom sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoQualitySheet(
    currentQuality: String,
    isAudioOnlyActive: Boolean,
    onSelectQuality: (String) -> Unit,
    onSelectAudioOnly: () -> Unit,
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
                .padding(bottom = 24.dp)
                .testTag("menu_video_quality_sheet")
        ) {
            Text(
                text = "Quality",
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
                Column {
                    PLAYER_QUALITY_CHOICES.forEachIndexed { idx, choice ->
                        val normCur = currentQuality.trim().lowercase()
                        val normChoice = choice.label.trim().lowercase()
                        val isSelected = if (choice.isAudioOnly) {
                            isAudioOnlyActive
                        } else {
                            !isAudioOnlyActive && (
                                normCur == normChoice ||
                                    (normChoice == "720p" && normCur.startsWith("720")) ||
                                    (normChoice == "1080p" && normCur.startsWith("1080"))
                                )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .clickable {
                                    if (choice.isAudioOnly) {
                                        onSelectAudioOnly()
                                    } else {
                                        onSelectQuality(choice.label)
                                    }
                                    onDismiss()
                                }
                                .padding(horizontal = 16.dp)
                                .testTag("quality_option_${normChoice.replace(Regex("[^a-z0-9]+"), "_")}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Start
                        ) {
                            Icon(
                                imageVector = if (choice.isAudioOnly) Icons.Rounded.MusicNote else Icons.Rounded.HighQuality,
                                contentDescription = null,
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = choice.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = choice.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        if (idx < PLAYER_QUALITY_CHOICES.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = WaterGlassChrome.dividerColor()
                            )
                        }
                    }
                }
            }
        }
    }
}
