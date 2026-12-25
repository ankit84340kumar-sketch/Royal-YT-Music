package com.royalyt.music.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.royalyt.music.data.repository.SearchDurationFilter
import com.royalyt.music.data.repository.SearchFilterType

/**
 * SN9: Modular 3-dots search filter bottom sheet for SearchScreen.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchFilterSheet(
    currentQuery: String,
    selectedFilter: SearchFilterType,
    selectedDurationFilter: SearchDurationFilter,
    hasActiveFilter: Boolean,
    onSelectFilter: (SearchFilterType) -> Unit,
    onSelectDurationFilter: (SearchDurationFilter) -> Unit,
    onSearchFullMovies: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .testTag("search_filters_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Search Filters",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (hasActiveFilter) {
                    TextButton(
                        onClick = {
                            onSelectFilter(SearchFilterType.ALL)
                            onSelectDurationFilter(SearchDurationFilter.ANY)
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Reset")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            Text(
                text = "Content Type",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SearchFilterType.entries.forEach { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        modifier = Modifier.height(48.dp),
                        label = { Text(filter.label) }
                    )
                }
            }

            Text(
                text = "Duration",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SearchDurationFilter.entries.forEach { durationFilter ->
                    FilterChip(
                        selected = selectedDurationFilter == durationFilter,
                        onClick = { onSelectDurationFilter(durationFilter) },
                        modifier = Modifier.height(48.dp),
                        label = { Text(durationFilter.label) }
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = {
                        val movieQuery = if (currentQuery.contains("movie", ignoreCase = true)) {
                            currentQuery
                        } else {
                            "${currentQuery.trim()} full movie".trim()
                        }
                        onSearchFullMovies(movieQuery)
                        onDismiss()
                    },
                    modifier = Modifier.height(48.dp),
                    label = { Text("Full Movies") }
                )
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Apply", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
