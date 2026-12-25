package com.royalyt.music.ui.player.menu

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * SN8: Lightweight iPhone frosted water-glass surface styling helper.
 * Uses pure alpha translucency and subtle hairline borders (zero heavy blur/RenderEffect shaders)
 * so every menu sheet, button, and toggle runs smoothly at 120 FPS.
 */
object WaterGlassChrome {
    @Composable
    fun sheetContainerColor(): Color {
        return MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
    }

    @Composable
    fun cardContainerColor(): Color {
        return MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
    }

    @Composable
    fun hairlineBorder(): BorderStroke {
        return BorderStroke(
            width = 0.75.dp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
        )
    }

    @Composable
    fun dividerColor(): Color {
        return MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    }
}
