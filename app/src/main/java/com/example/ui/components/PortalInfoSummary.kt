package com.example.ui.components

import com.example.data.local.PortalEntity
import com.example.data.local.PortalType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatPortalDateTime(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(epochMs))
}

fun formatPortalDateOnly(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMs))
}

fun formatPortalExpiry(portal: PortalEntity, unlimitedLabel: String): String {
    val raw = portal.expiryDate.trim()
    return when {
        raw.isBlank() || raw.equals("null", ignoreCase = true) || raw == "0" || raw.startsWith("0000-00-00") -> unlimitedLabel
        raw.equals("Unlimited", ignoreCase = true) -> unlimitedLabel
        else -> raw
    }
}

fun isPortalExpired(expiryDate: String): Boolean {
    val cleaned = expiryDate.trim()
    if (cleaned.isBlank() || cleaned.equals("Unlimited", ignoreCase = true) || cleaned.equals("null", ignoreCase = true)) {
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
    if (cleaned.isBlank() || cleaned.equals("Unlimited", ignoreCase = true) || cleaned.equals("null", ignoreCase = true)) {
        return false
    }
    val dateOnly = cleaned.take(10)
    return runCatching {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dateOnly) ?: return false
        val diffMs = parsed.time + 86_400_000L - System.currentTimeMillis()
        diffMs in 0..(thresholdDays * 86_400_000L)
    }.getOrDefault(false)
}

fun formatPortalCodeLabel(portal: PortalEntity): String {
    return when (portal.type) {
        PortalType.STALKER -> {
            val mac = portal.macAddress.trim()
            if (mac.isNotBlank()) "MAC: $mac" else "MAC: -"
        }
        PortalType.XTREAM -> {
            val user = portal.username.trim().ifBlank { "-" }
            val pass = portal.password.trim()
            if (pass.isNotBlank()) "Code: $user / $pass" else "User: $user"
        }
        PortalType.M3U_URL -> "M3U URL"
        PortalType.M3U_FILE -> portal.localFileUri.substringAfterLast('/').ifBlank { "Local M3U" }
    }
}
