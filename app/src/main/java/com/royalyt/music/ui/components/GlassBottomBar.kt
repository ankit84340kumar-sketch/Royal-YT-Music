package com.royalyt.music.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.royalyt.music.ui.state.MainTab

/**
 * Lightweight 120 FPS frosted glass Bottom Navigation Bar & adaptive Navigation Rail.
 */
@Composable
fun RoyalBottomNavBar(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationBar(
        modifier = modifier.frostedGlassBar(isTopBar = false),
        containerColor = Color.Transparent,
        tonalElevation = 0.dp
    ) {
        MainTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            val icon = when (tab) {
                MainTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
                MainTab.LIBRARY -> if (selected) Icons.Filled.LibraryMusic else Icons.Outlined.LibraryMusic
                MainTab.LOCAL -> if (selected) Icons.Filled.Folder else Icons.Outlined.Folder
                MainTab.PROFILE -> if (selected) Icons.Filled.Person else Icons.Outlined.Person
            }
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}"),
                icon = { Icon(imageVector = icon, contentDescription = tab.label) },
                label = {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                )
            )
        }
    }
}

@Composable
fun RoyalNavigationRail(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationRail(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        MainTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            val icon = when (tab) {
                MainTab.HOME -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
                MainTab.LIBRARY -> if (selected) Icons.Filled.LibraryMusic else Icons.Outlined.LibraryMusic
                MainTab.LOCAL -> if (selected) Icons.Filled.Folder else Icons.Outlined.Folder
                MainTab.PROFILE -> if (selected) Icons.Filled.Person else Icons.Outlined.Person
            }
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(tab) },
                modifier = Modifier.testTag("rail_tab_${tab.name.lowercase()}"),
                icon = { Icon(imageVector = icon, contentDescription = tab.label) },
                label = {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            )
        }
    }
}
