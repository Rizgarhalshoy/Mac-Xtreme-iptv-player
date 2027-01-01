package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Obsidian Cinematic Base Palette (MySTB-inspired)
val ObsidianBg = Color(0xFF090C12)
val ObsidianSurface = Color(0xFF111722)
val ObsidianSurfaceElevated = Color(0xFF182130)
val ObsidianSurfaceHighest = Color(0xFF212D42)
val ObsidianBorder = Color(0xFF283750)
val ObsidianBorderSubtle = Color(0xFF1C273A)

val TextPrimary = Color(0xFFF3F7FD)
val TextSecondary = Color(0xFF9EB0CA)
val TextTertiary = Color(0xFF6B7F9E)

// Status & Media Semantic Colors
val LiveRed = Color(0xFFF43F5E)
val OnlineEmerald = Color(0xFF10B981)
val RatingAmber = Color(0xFFF59E0B)
val CatchupTeal = Color(0xFF14B8A6)
val ErrorRose = Color(0xFFFB7185)

// User-Selectable Accent Themes
enum class AccentTheme(
    val key: String,
    val primary: Color,
    val primaryContainer: Color,
    val secondary: Color,
    val onPrimary: Color,
) {
    CYAN_SKY(
        key = "cyan_sky",
        primary = Color(0xFF38BDF8),
        primaryContainer = Color(0xFF0C4A6E),
        secondary = Color(0xFF6366F1),
        onPrimary = Color(0xFF031726),
    ),
    ELECTRIC_INDIGO(
        key = "electric_indigo",
        primary = Color(0xFF818CF8),
        primaryContainer = Color(0xFF312E81),
        secondary = Color(0xFF38BDF8),
        onPrimary = Color(0xFF0D0B2B),
    ),
    EMERALD_WAVE(
        key = "emerald_wave",
        primary = Color(0xFF34D399),
        primaryContainer = Color(0xFF064E3B),
        secondary = Color(0xFF0EA5E9),
        onPrimary = Color(0xFF032117),
    ),
    AMBER_GOLD(
        key = "amber_gold",
        primary = Color(0xFFFBBF24),
        primaryContainer = Color(0xFF78350F),
        secondary = Color(0xFFF97316),
        onPrimary = Color(0xFF241300),
    );

    companion object {
        fun fromKey(key: String): AccentTheme =
            entries.firstOrNull { it.key == key } ?: CYAN_SKY
    }
}
