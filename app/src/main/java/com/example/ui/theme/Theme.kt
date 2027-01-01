package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun KurdStbTheme(
    accentTheme: AccentTheme = AccentTheme.CYAN_SKY,
    content: @Composable () -> Unit,
) {
    val colorScheme = darkColorScheme(
        primary = accentTheme.primary,
        onPrimary = accentTheme.onPrimary,
        primaryContainer = accentTheme.primaryContainer,
        onPrimaryContainer = TextPrimary,
        secondary = accentTheme.secondary,
        onSecondary = TextPrimary,
        secondaryContainer = ObsidianSurfaceHighest,
        onSecondaryContainer = TextPrimary,
        tertiary = RatingAmber,
        onTertiary = ObsidianBg,
        background = ObsidianBg,
        onBackground = TextPrimary,
        surface = ObsidianSurface,
        onSurface = TextPrimary,
        surfaceVariant = ObsidianSurfaceElevated,
        onSurfaceVariant = TextSecondary,
        surfaceContainerLowest = ObsidianBg,
        surfaceContainerLow = ObsidianSurface,
        surfaceContainer = ObsidianSurfaceElevated,
        surfaceContainerHigh = ObsidianSurfaceHighest,
        surfaceContainerHighest = ColorMixHighest,
        outline = ObsidianBorder,
        outlineVariant = ObsidianBorderSubtle,
        error = ErrorRose,
        onError = ObsidianBg,
    )

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}

private val ColorMixHighest = androidx.compose.ui.graphics.Color(0xFF283750)
