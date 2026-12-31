package com.example.data.remote

import android.net.Uri
import java.util.Locale

data class ParsedXtreamLink(
    val serverUrl: String,
    val username: String,
    val password: String,
)

object PortalUrlHelper {

    /**
     * Normalizes ANY user-entered MAC address or device code.
     * - If the input contains exactly 12 hex characters (ignoring :, -, ., spaces, etc.),
     *   it formats cleanly as XX:XX:XX:XX:XX:XX uppercase.
     * - Otherwise preserves the trimmed manual code so non-standard provider MACs also work.
     */
    fun normalizeMacAddress(raw: String): String {
        val trimmed = stripInvisibleAndConvertDigits(raw).trim()
        if (trimmed.isEmpty()) return ""
        val hexOnly = trimmed.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        val nonHexSeparators = trimmed.all {
            it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '-' || it == '.' || it == ' ' || it == '_'
        }
        return if (hexOnly.length == 12 && nonHexSeparators) {
            hexOnly.uppercase(Locale.US).chunked(2).joinToString(":")
        } else {
            trimmed.uppercase(Locale.US)
        }
    }

    /**
     * Normalizes any server/portal URL:
     * - Strips invisible Unicode bidi/zero-width marks often copied from Telegram/WhatsApp
     * - Converts Arabic/Persian/Kurdish digits to ASCII digits
     * - Fixes malformed schemes like http:/host, http//host, http://http://host
     * - Prepends http:// if scheme is missing
     */
    fun normalizeServerUrl(raw: String): String {
        var cleaned = stripInvisibleAndConvertDigits(raw)
            .trim()
            .trim('"', '\'', '`', '<', '>', ',', ';')
            .replace(Regex("""\s+"""), "")
        if (cleaned.isEmpty()) return ""

        // Fix common typos when typing/pasting manually on mobile/TV keyboards
        cleaned = cleaned
            .replace(Regex("""^(https?)//""", RegexOption.IGNORE_CASE), "$1://")
            .replace(Regex("""^(https?):/([^/])""", RegexOption.IGNORE_CASE), "$1://$2")
            .replace(Regex("""^(https?):\\+""", RegexOption.IGNORE_CASE), "$1://")
            .replace("\\", "/")

        // Strip accidental duplicate schemes (e.g. http://http://server.com)
        while (cleaned.contains(Regex("""^https?://https?://""", RegexOption.IGNORE_CASE))) {
            cleaned = cleaned.replaceFirst(Regex("""^https?://""", RegexOption.IGNORE_CASE), "")
        }

        if (!cleaned.startsWith("http://", ignoreCase = true) &&
            !cleaned.startsWith("https://", ignoreCase = true)
        ) {
            cleaned = "http://$cleaned"
        }

        // Remove trailing dot on bare hostnames if accidentally pasted (e.g. http://host.com./c/)
        cleaned = cleaned.replace(Regex("""^(https?://[^/:]+)\.(?=[:/]|$)""", RegexOption.IGNORE_CASE), "$1")

        return cleaned.trimEnd('/')
    }

    private fun stripInvisibleAndConvertDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                // Zero-width spaces, BOM, LTR/RTL directional marks & isolates
                '\u200B', '\u200C', '\u200D', '\u200E', '\u200F',
                '\u202A', '\u202B', '\u202C', '\u202D', '\u202E',
                '\u2060', '\u2066', '\u2067', '\u2068', '\u2069',
                '\uFEFF', '\u00AD' -> continue
                '\u00A0' -> sb.append(' ')
                in '\u0660'..'\u0669' -> sb.append(('0' + (ch - '\u0660')))
                in '\u06F0'..'\u06F9' -> sb.append(('0' + (ch - '\u06F0')))
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Builds all plausible Stalker/Ministra portal API endpoints from any user URL:
     * handles /c/, /c/index.html, /stalker_portal/c/, /portal.php, /server/load.php,
     * /ministra/, bare host:port, or explicit customEndpointPath.
     */
    fun buildStalkerEndpoints(rawUrl: String, customPath: String = ""): List<String> {
        val normalized = normalizeServerUrl(rawUrl)
        if (normalized.isBlank()) return emptyList()

        val candidates = linkedSetOf<String>()

        if (customPath.isNotBlank()) {
            val path = customPath.trim().let { if (it.startsWith("/")) it else "/$it" }
            val origin = extractOrigin(normalized)
            if (origin != null) {
                candidates += "$origin$path"
            }
        }

        val lower = normalized.lowercase(Locale.US)
        if (lower.endsWith(".php") || lower.contains(".php?")) {
            candidates += normalized.substringBefore('?')
        }

        // Strip known frontend suffixes like /c, /c/index.html, /index.html
        val base = normalized
            .replace(Regex("""/c/index\.html?$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""/index\.html?$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""/c$""", RegexOption.IGNORE_CASE), "")
            .trimEnd('/')

        val origin = extractOrigin(base)

        candidates += "$base/portal.php"
        candidates += "$base/server/load.php"
        candidates += "$base/stalker_portal/server/load.php"
        candidates += "$base/c/portal.php"
        candidates += "$base/stalker_portal/c/portal.php"
        candidates += "$base/ministra/portal.php"
        candidates += "$base/portal/portal.php"
        candidates += "$base/load.php"
        candidates += "$base/magload.php"

        if (origin != null && origin != base) {
            candidates += "$origin/portal.php"
            candidates += "$origin/server/load.php"
            candidates += "$origin/stalker_portal/server/load.php"
            candidates += "$origin/c/portal.php"
            candidates += "$origin/ministra/portal.php"
            candidates += "$origin/load.php"
        }

        return candidates.toList()
    }

    /**
     * Parses a pasted Xtream Codes URL (get.php, player_api.php, xmltv.php, or /live/user/pass/...)
     * and extracts base server URL, username, and password automatically.
     */
    fun tryParseXtreamLink(raw: String): ParsedXtreamLink? {
        val normalized = normalizeServerUrl(raw)
        if (normalized.isBlank()) return null

        return runCatching {
            val uri = Uri.parse(normalized)
            val scheme = uri.scheme ?: "http"
            val authority = uri.authority ?: return@runCatching null
            val origin = "$scheme://$authority"

            val qUser = uri.getQueryParameter("username")
            val qPass = uri.getQueryParameter("password")
            if (!qUser.isNullOrBlank() && !qPass.isNullOrBlank()) {
                val rawPath = uri.encodedPath.orEmpty()
                val subPath = rawPath
                    .replace(Regex("""/(player_api|get|xmltv|panel_api)\.php$""", RegexOption.IGNORE_CASE), "")
                    .trimEnd('/')
                val baseServer = if (subPath.isNotEmpty() && subPath != "/") "$origin$subPath" else origin
                return@runCatching ParsedXtreamLink(
                    serverUrl = baseServer,
                    username = qUser.trim(),
                    password = qPass.trim(),
                )
            }

            // Support /live/user/pass/123.ts or /movie/user/pass/123.mp4 style
            val segments = uri.pathSegments
            if (segments.size >= 3 && segments[0].lowercase(Locale.US) in setOf("live", "movie", "series")) {
                return@runCatching ParsedXtreamLink(
                    serverUrl = origin,
                    username = segments[1],
                    password = segments[2],
                )
            }

            null
        }.getOrNull()
    }

    /**
     * Returns alternative live stream format URL (.m3u8 <-> .ts) for seamless fallback.
     */
    fun buildAlternativeLiveUrl(url: String): String? {
        val clean = url.substringBefore('?')
        val query = if (url.contains('?')) "?${url.substringAfter('?')}" else ""
        return when {
            clean.endsWith(".m3u8", ignoreCase = true) -> clean.dropLast(5) + ".ts" + query
            clean.endsWith(".ts", ignoreCase = true) -> clean.dropLast(3) + ".m3u8" + query
            else -> null
        }
    }

    fun extractOrigin(url: String): String? {
        return runCatching {
            val uri = Uri.parse(url)
            val scheme = uri.scheme ?: return@runCatching null
            val authority = uri.authority ?: return@runCatching null
            "$scheme://$authority"
        }.getOrNull()
    }

    fun extractHost(url: String): String {
        return runCatching {
            Uri.parse(normalizeServerUrl(url)).host.orEmpty()
        }.getOrDefault("")
    }

    fun toggleHttpScheme(url: String): String? {
        val normalized = normalizeServerUrl(url)
        return when {
            normalized.startsWith("http://", ignoreCase = true) -> "https://" + normalized.substring(7)
            normalized.startsWith("https://", ignoreCase = true) -> "http://" + normalized.substring(8)
            else -> null
        }
    }

    /**
     * Cleans Stalker cmd prefixes like "ffmpeg ", "ffrt ", "ffrt2 ", "ffrt3 ", "auto ".
     */
    fun cleanStalkerCmdUrl(rawCmd: String): String {
        return rawCmd.trim()
            .replace(Regex("""^(ffmpeg|ffrt\d*|auto|cmd)\s+""", RegexOption.IGNORE_CASE), "")
            .trim()
    }
}
