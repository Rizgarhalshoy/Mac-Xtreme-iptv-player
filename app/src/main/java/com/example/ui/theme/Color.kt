package com.example.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

enum class ThemeMode(val key: String) {
    DARK("dark"),
    LIGHT("light");

    companion object {
        fun fromKey(key: String): ThemeMode =
            entries.firstOrNull { it.key == key } ?: DARK
    }
}

data class AppColorPalette(
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHighest: Color,
    val border: Color,
    val borderSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
)

val DarkAppPalette = AppColorPalette(
    bg = Color(0xFF090C12),
    surface = Color(0xFF111722),
    surfaceElevated = Color(0xFF182130),
    surfaceHighest = Color(0xFF212D42),
    border = Color(0xFF283750),
    borderSubtle = Color(0xFF1C273A),
    textPrimary = Color(0xFFF3F7FD),
    textSecondary = Color(0xFF9EB0CA),
    textTertiary = Color(0xFF6B7F9E),
)

val LightAppPalette = AppColorPalette(
    bg = Color(0xFFF3F6FB),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceHighest = Color(0xFFE7EEF7),
    border = Color(0xFFCBD5E1),
    borderSubtle = Color(0xFFE2E8F0),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    textTertiary = Color(0xFF64748B),
)

val LocalAppColors = compositionLocalOf { DarkAppPalette }
val LocalIsDarkTheme = compositionLocalOf { true }

// Dynamic theme-aware surface & typography tokens (switches automatically between Dark & Light)
val ObsidianBg: Color
    @Composable @ReadOnlyComposable get() = LocalAppColors.current.bg

val ObsidianSurface: Color
    @Composable @ReadOnlyComposable get() = LocalAppColors.current.surface

val ObsidianSurfaceElevated: Color
    @Composable @ReadOnlyComposable get() = LocalAppColors.current.surfaceElevated

val ObsidianSurfaceHighest: Color
    @Composable @ReadOnlyComposable get() = LocalAppColors.current.surfaceHighest

val ObsidianBorder: Color
    @Composable @ReadOnlyComposable get() = LocalAppColors.current.border

val ObsidianBorderSubtle: Color
    @Composable @ReadOnlyComposable get() = LocalAppColors.current.borderSubtle

val TextPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalAppColors.current.textPrimary

val TextSecondary: Color
    @Composable @ReadOnlyComposable get() = LocalAppColors.current.textSecondary

val TextTertiary: Color
    @Composable @ReadOnlyComposable get() = LocalAppColors.current.textTertiary

// Status & Media Semantic Colors
val LiveRed = Color(0xFFF43F5E)
val OnlineEmerald = Color(0xFF10B981)
val RatingAmber = Color(0xFFF59E0B)
val CatchupTeal = Color(0xFF14B8A6)
val ErrorRose = Color(0xFFE11D48)

// User-Selectable Accent Themes
enum class AccentTheme(
    val key: String,
    val primary: Color,
    val primaryContainer: Color,
    val secondary: Color,
    val onPrimary: Color,
    val lightPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimary: Color,
) {
    CYAN_SKY(
        key = "cyan_sky",
        primary = Color(0xFF38BDF8),
        primaryContainer = Color(0xFF0C4A6E),
        secondary = Color(0xFF6366F1),
        onPrimary = Color(0xFF031726),
        lightPrimary = Color(0xFF0284C7),
        lightPrimaryContainer = Color(0xFFE0F2FE),
        lightOnPrimary = Color(0xFFFFFFFF),
    ),
    ELECTRIC_INDIGO(
        key = "electric_indigo",
        primary = Color(0xFF818CF8),
        primaryContainer = Color(0xFF312E81),
        secondary = Color(0xFF38BDF8),
        onPrimary = Color(0xFF0D0B2B),
        lightPrimary = Color(0xFF4F46E5),
        lightPrimaryContainer = Color(0xFFE0E7FF),
        lightOnPrimary = Color(0xFFFFFFFF),
    ),
    EMERALD_WAVE(
        key = "emerald_wave",
        primary = Color(0xFF34D399),
        primaryContainer = Color(0xFF064E3B),
        secondary = Color(0xFF0EA5E9),
        onPrimary = Color(0xFF032117),
        lightPrimary = Color(0xFF059669),
        lightPrimaryContainer = Color(0xFFD1FAE5),
        lightOnPrimary = Color(0xFFFFFFFF),
    ),
    AMBER_GOLD(
        key = "amber_gold",
        primary = Color(0xFFFBBF24),
        primaryContainer = Color(0xFF78350F),
        secondary = Color(0xFFF97316),
        onPrimary = Color(0xFF241300),
        lightPrimary = Color(0xFFD97706),
        lightPrimaryContainer = Color(0xFFFEF3C7),
        lightOnPrimary = Color(0xFFFFFFFF),
    );

    companion object {
        fun fromKey(key: String): AccentTheme =
            entries.firstOrNull { it.key == key } ?: CYAN_SKY
    }
}
