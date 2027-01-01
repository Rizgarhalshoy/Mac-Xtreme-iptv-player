package com.example.ui.components

import com.example.data.local.PortalEntity
import com.example.data.local.PortalType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private const val DAY_MS = 86_400_000L

fun parsePortalExpiryMs(expiryDate: String): Long? {
    val cleaned = expiryDate.trim()
    if (cleaned.isBlank() ||
        cleaned.equals("Unlimited", ignoreCase = true) ||
        cleaned.equals("Lifetime", ignoreCase = true) ||
        cleaned.equals("null", ignoreCase = true) ||
        cleaned == "0" ||
        cleaned.startsWith("0000-00-00")
    ) {
        return null
    }
    // Support raw Unix timestamps (seconds or millis)
    if (cleaned.all { it.isDigit() }) {
        val num = cleaned.toLongOrNull() ?: return null
        if (num <= 0L) return null
        return if (num > 10_000_000_000L) num else num * 1000L
    }
    val dateOnly = cleaned.take(10)
    return runCatching {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateOnly) ?: return null
        parsed.time + DAY_MS
    }.getOrNull()
}

fun formatPortalExpiry(
    portal: PortalEntity,
    unlimitedLabel: String,
    unknownLabel: String,
): String {
    val raw = portal.expiryDate.trim()
    return when {
        raw.equals("Unlimited", ignoreCase = true) || raw.equals("Lifetime", ignoreCase = true) -> unlimitedLabel
        raw.isBlank() || raw.equals("null", ignoreCase = true) || raw == "0" || raw.startsWith("0000-00-00") -> unknownLabel
        raw.all { it.isDigit() } -> {
            val ms = parsePortalExpiryMs(raw) ?: return unknownLabel
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))
        }
        else -> raw
    }
}

fun formatRemainingDaysLabel(
    expiryDate: String,
    isKurdish: Boolean,
): String? {
    val expiryMs = parsePortalExpiryMs(expiryDate) ?: return null
    val diffMs = expiryMs - System.currentTimeMillis()
    val days = diffMs / DAY_MS
    return when {
        diffMs < 0L -> {
            val ago = abs(days).coerceAtLeast(1L)
            if (isKurdish) "بەسەرچوو (${ago} ڕۆژ)" else "Expired ${ago}d ago"
        }
        days == 0L -> if (isKurdish) "ئەمڕۆ تەواودەبێت" else "Expires today"
        else -> if (isKurdish) "$days ڕۆژ ماوە" else "${days}d left"
    }
}

fun isPortalExpired(expiryDate: String): Boolean {
    val expiryMs = parsePortalExpiryMs(expiryDate) ?: return false
    return System.currentTimeMillis() > expiryMs
}

fun isPortalExpiringSoon(expiryDate: String, thresholdDays: Int = 14): Boolean {
    val expiryMs = parsePortalExpiryMs(expiryDate) ?: return false
    val diffMs = expiryMs - System.currentTimeMillis()
    return diffMs in 0..(thresholdDays * DAY_MS)
}

fun portalPrimaryCode(portal: PortalEntity, revealSensitive: Boolean): String {
    return when (portal.type) {
        PortalType.STALKER -> {
            val mac = portal.macAddress.trim()
            if (mac.isBlank()) "—"
            else if (revealSensitive || mac.length <= 11) mac
            else "${mac.take(8)}:••:••:••"
        }
        PortalType.XTREAM -> {
            val user = portal.username.trim()
            if (user.isBlank()) "—"
            else if (revealSensitive || user.length <= 5) user
            else "${user.take(3)}•••${user.takeLast(1)}"
        }
        PortalType.M3U_URL -> portal.serverUrl.substringAfter("://").substringBefore('/').ifBlank { "M3U" }
        PortalType.M3U_FILE -> portal.localFileUri.substringAfterLast('/').ifBlank { "FILE" }
    }
}

fun portalHostDisplay(portal: PortalEntity): String {
    return if (portal.type == PortalType.M3U_FILE) {
        portal.localFileUri.substringAfterLast('/').ifBlank { "Local M3U File" }
    } else {
        portal.serverUrl
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
            .ifBlank { portal.serverUrl }
    }
}
