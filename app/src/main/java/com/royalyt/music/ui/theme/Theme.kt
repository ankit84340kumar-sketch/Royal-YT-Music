package com.royalyt.music.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.royalyt.music.data.local.ThemeAccentColor

private fun buildDarkColorScheme(accent: ThemeAccentColor): ColorScheme {
    val (primary, secondary, containerText) = when (accent) {
        ThemeAccentColor.RED -> Triple(RoyalCrimson, YouTubeRed, RoyalGoldLight)
        ThemeAccentColor.BLUE -> Triple(RoyalCobalt, RoyalSkyBlue, Color(0xFF82B1FF))
        ThemeAccentColor.PURPLE -> Triple(RoyalNeonPurple, RoyalViolet, Color(0xFFEA80FC))
    }
    return darkColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = OledSurfaceElevated,
        onPrimaryContainer = containerText,
        secondary = secondary,
        onSecondary = Color.White,
        secondaryContainer = OledSurfaceElevated,
        onSecondaryContainer = primary,
        tertiary = EmeraldOffline,
        onTertiary = Color.White,
        background = OledBlack,
        onBackground = TextPrimary,
        surface = OledSurface,
        onSurface = TextPrimary,
        surfaceVariant = OledSurfaceElevated,
        onSurfaceVariant = TextSecondary,
        outline = DividerSubtle,
        error = RoyalCrimson,
        onError = Color.White
    )
}

private fun buildLightColorScheme(accent: ThemeAccentColor): ColorScheme {
    val (primary, secondary, primaryDark) = when (accent) {
        ThemeAccentColor.RED -> Triple(RoyalCrimson, YouTubeRed, RoyalCrimsonDark)
        ThemeAccentColor.BLUE -> Triple(RoyalCobalt, RoyalSkyBlue, RoyalCobaltDark)
        ThemeAccentColor.PURPLE -> Triple(RoyalNeonPurple, RoyalViolet, RoyalPurpleDark)
    }
    return lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = LightSurfaceElevated,
        onPrimaryContainer = primaryDark,
        secondary = secondary,
        onSecondary = Color.White,
        secondaryContainer = LightSurfaceElevated,
        onSecondaryContainer = primaryDark,
        tertiary = EmeraldOffline,
        onTertiary = Color.White,
        background = LightBackground,
        onBackground = LightTextPrimary,
        surface = LightSurface,
        onSurface = LightTextPrimary,
        surfaceVariant = LightSurfaceElevated,
        onSurfaceVariant = LightTextSecondary,
        outline = LightDividerSubtle,
        error = RoyalCrimson,
        onError = Color.White
    )
}

private val RoyalShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun RoyalYtMusicTheme(
    darkTheme: Boolean = false,
    accentColor: ThemeAccentColor = ThemeAccentColor.BLUE,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) buildDarkColorScheme(accentColor) else buildLightColorScheme(accentColor),
        typography = Typography,
        shapes = RoyalShapes,
        content = content
    )
}
