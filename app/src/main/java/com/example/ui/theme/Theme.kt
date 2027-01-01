package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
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
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit,
) {
    val isDark = themeMode == ThemeMode.DARK
    val palette = if (isDark) DarkAppPalette else LightAppPalette

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = accentTheme.primary,
            onPrimary = accentTheme.onPrimary,
            primaryContainer = accentTheme.primaryContainer,
            onPrimaryContainer = palette.textPrimary,
            secondary = accentTheme.secondary,
            onSecondary = palette.textPrimary,
            secondaryContainer = palette.surfaceHighest,
            onSecondaryContainer = palette.textPrimary,
            tertiary = RatingAmber,
            onTertiary = palette.bg,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            surfaceContainerLowest = palette.bg,
            surfaceContainerLow = palette.surface,
            surfaceContainer = palette.surfaceElevated,
            surfaceContainerHigh = palette.surfaceHighest,
            surfaceContainerHighest = palette.border,
            outline = palette.border,
            outlineVariant = palette.borderSubtle,
            error = Color(0xFFFB7185),
            onError = palette.bg,
        )
    } else {
        lightColorScheme(
            primary = accentTheme.lightPrimary,
            onPrimary = accentTheme.lightOnPrimary,
            primaryContainer = accentTheme.lightPrimaryContainer,
            onPrimaryContainer = palette.textPrimary,
            secondary = accentTheme.secondary,
            onSecondary = Color.White,
            secondaryContainer = palette.surfaceHighest,
            onSecondaryContainer = palette.textPrimary,
            tertiary = RatingAmber,
            onTertiary = Color.White,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceHighest,
            onSurfaceVariant = palette.textSecondary,
            surfaceContainerLowest = palette.bg,
            surfaceContainerLow = palette.surface,
            surfaceContainer = palette.surfaceElevated,
            surfaceContainerHigh = palette.surfaceHighest,
            surfaceContainerHighest = palette.borderSubtle,
            outline = palette.border,
            outlineVariant = palette.borderSubtle,
            error = ErrorRose,
            onError = Color.White,
        )
    }

    CompositionLocalProvider(
        LocalAppColors provides palette,
        LocalIsDarkTheme provides isDark,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
