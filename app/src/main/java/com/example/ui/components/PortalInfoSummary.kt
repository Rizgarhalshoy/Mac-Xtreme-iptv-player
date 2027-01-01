package com.example.ui.components

import com.example.data.local.PortalEntity
import java.text.SimpleDateFormat
import java.util.Locale

fun formatPortalExpiry(
    portal: PortalEntity,
    unlimitedLabel: String,
    unknownLabel: String,
): String {
    val raw = portal.expiryDate.trim()
    return when {
        raw.equals("Unlimited", ignoreCase = true) || raw.equals("Lifetime", ignoreCase = true) -> unlimitedLabel
        raw.isBlank() || raw.equals("null", ignoreCase = true) || raw == "0" || raw.startsWith("0000-00-00") -> unknownLabel
        else -> raw
    }
}

fun isPortalExpired(expiryDate: String): Boolean {
    val cleaned = expiryDate.trim()
    if (cleaned.isBlank() || cleaned.equals("Unlimited", ignoreCase = true) || cleaned.equals("Lifetime", ignoreCase = true) || cleaned.equals("null", ignoreCase = true)) {
        return false
    }
    val dateOnly = cleaned.take(10)
    return runCatching {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateOnly) ?: return false
        val endOfDayMs = parsed.time + 86_400_000L
        System.currentTimeMillis() > endOfDayMs
    }.getOrDefault(false)
}

fun isPortalExpiringSoon(expiryDate: String, thresholdDays: Int = 14): Boolean {
    val cleaned = expiryDate.trim()
    if (cleaned.isBlank() || cleaned.equals("Unlimited", ignoreCase = true) || cleaned.equals("Lifetime", ignoreCase = true) || cleaned.equals("null", ignoreCase = true)) {
        return false
    }
    val dateOnly = cleaned.take(10)
    return runCatching {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateOnly) ?: return false
        val diffMs = parsed.time + 86_400_000L - System.currentTimeMillis()
        diffMs in 0..(thresholdDays * 86_400_000L)
    }.getOrDefault(false)
}
