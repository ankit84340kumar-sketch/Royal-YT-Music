package com.royalyt.music.ui.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.royalyt.music.data.local.SearchHistoryEntity

/**
 * SN9: Modular recent search history section for SearchScreen's LazyColumn.
 * Strictly supports single-item delete via long-press (NO "Clear All").
 */
@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.searchHistorySection(
    trimmedQuery: String,
    matchingHistory: List<SearchHistoryEntity>,
    haptics: HapticFeedback,
    onSelectHistory: (String) -> Unit,
    onInsertHistory: (String) -> Unit,
    onRequestDelete: (SearchHistoryEntity) -> Unit
) {
    if (matchingHistory.isEmpty()) return

    item(key = "search_history_header") {
        Text(
            text = if (trimmedQuery.isBlank()) "Recent searches" else "Matching history",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }

    items(matchingHistory, key = { "hist_${it.accountKey}_${it.query}" }) { entry ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .combinedClickable(
                    onClick = { onSelectHistory(entry.query) },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onRequestDelete(entry)
                    }
                )
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = entry.query,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(
                onClick = { onInsertHistory(entry.query) },
                modifier = Modifier.testTag("fill_search_history_${entry.query.hashCode()}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.NorthWest,
                    contentDescription = "Insert ${entry.query}",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun DeleteSingleSearchEntryDialog(
    entry: SearchHistoryEntity,
    onDismiss: () -> Unit,
    onConfirmDelete: (SearchHistoryEntity) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove Search Entry?", fontWeight = FontWeight.Bold) },
        text = { Text("Remove \"${entry.query}\" from Search History?") },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Cancel")
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmDelete(entry)
                    onDismiss()
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("confirm_delete_search_entry_button")
            ) {
                Text("Remove")
            }
        }
    )
}
