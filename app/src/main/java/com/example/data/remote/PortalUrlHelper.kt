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
    fun buildAlternativeLiveUrl(url: String): String? =
        buildAlternativeLiveUrls(url).firstOrNull()

    /**
     * Returns all plausible alternate live stream URLs (.m3u8 <-> .ts, output=, extension=,
     * and extensionless Xtream /live/user/pass/12345 URLs).
     */
    fun buildAlternativeLiveUrls(url: String): List<String> {
        val clean = url.substringBefore('?')
        val query = if (url.contains('?')) "?${url.substringAfter('?')}" else ""
        val out = linkedSetOf<String>()
        when {
            clean.endsWith(".m3u8", ignoreCase = true) -> out += clean.dropLast(5) + ".ts" + query
            clean.endsWith(".ts", ignoreCase = true) -> out += clean.dropLast(3) + ".m3u8" + query
            clean.contains("/live/", ignoreCase = true) && !clean.substringAfterLast('/').contains('.') -> {
                out += "$clean.ts$query"
                out += "$clean.m3u8$query"
            }
        }
        if (query.contains("output=m3u8", ignoreCase = true)) {
            out += clean + query.replace(Regex("output=m3u8", RegexOption.IGNORE_CASE), "output=ts")
        } else if (query.contains("output=ts", ignoreCase = true)) {
            out += clean + query.replace(Regex("output=ts", RegexOption.IGNORE_CASE), "output=m3u8")
        }
        if (query.contains("extension=m3u8", ignoreCase = true)) {
            out += clean + query.replace(Regex("extension=m3u8", RegexOption.IGNORE_CASE), "extension=ts")
        } else if (query.contains("extension=ts", ignoreCase = true)) {
            out += clean + query.replace(Regex("extension=ts", RegexOption.IGNORE_CASE), "extension=m3u8")
        }
        out.remove(url)
        return out.toList()
    }

    /**
     * Parses unlimited pasted lines of mixed Stalker MAC, Xtream Codes, and M3U links:
     * - Stalker:  "http://host:8080/c | 00:1A:79:XX:XX:XX" (or space / comma / tab / semicolon)
     * - Xtream:   full get.php/player_api.php/live URL OR "http://host:8080 | user | pass"
     * - M3U URL:  "http://host/playlist.m3u8"
     */
    fun parseBulkPortals(rawText: String): List<com.example.data.local.PortalEntity> {
        val results = mutableListOf<com.example.data.local.PortalEntity>()
        val lines = stripInvisibleAndConvertDigits(rawText).lineSequence()
        var stalkerIndex = 1
        var xtreamIndex = 1
        var m3uIndex = 1

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isBlank() || line.startsWith("#")) continue

            // Try pipe/semicolon/comma/tab separated formats first
            val parts = line.split(Regex("""\s*[|;,\t]\s*""")).filter { it.isNotBlank() }
            if (parts.size >= 3) {
                val url = normalizeServerUrl(parts[0])
                val user = parts[1].trim()
                val pass = parts[2].trim()
                if (url.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                    val host = extractHost(url).ifBlank { "Xtream #$xtreamIndex" }
                    results += com.example.data.local.PortalEntity(
                        name = "$host #$xtreamIndex",
                        type = com.example.data.local.PortalType.XTREAM,
                        serverUrl = url,
                        username = user,
                        password = pass,
                    )
                    xtreamIndex++
                    continue
                }
            }

            if (parts.size == 2) {
                val url = normalizeServerUrl(parts[0])
                val mac = normalizeMacAddress(parts[1])
                if (url.isNotBlank() && mac.isNotBlank()) {
                    val host = extractHost(url).ifBlank { "Stalker #$stalkerIndex" }
                    results += com.example.data.local.PortalEntity(
                        name = "$host #$stalkerIndex",
                        type = com.example.data.local.PortalType.STALKER,
                        serverUrl = url,
                        macAddress = mac,
                    )
                    stalkerIndex++
                    continue
                }
            }

            // Try space-separated "URL MAC"
            val macInlineRegex = Regex("""(\S+)\s+([0-9A-Fa-f]{2}(?:[:-][0-9A-Fa-f]{2}){5}|[0-9A-Fa-f]{12})""")
            val macMatch = macInlineRegex.find(line)
            if (macMatch != null) {
                val url = normalizeServerUrl(macMatch.groupValues[1])
                val mac = normalizeMacAddress(macMatch.groupValues[2])
                if (url.isNotBlank() && mac.isNotBlank()) {
                    val host = extractHost(url).ifBlank { "Stalker #$stalkerIndex" }
                    results += com.example.data.local.PortalEntity(
                        name = "$host #$stalkerIndex",
                        type = com.example.data.local.PortalType.STALKER,
                        serverUrl = url,
                        macAddress = mac,
                    )
                    stalkerIndex++
                    continue
                }
            }

            // Try full Xtream link (get.php, player_api.php, /live/user/pass/...)
            val parsedXtream = tryParseXtreamLink(line)
            if (parsedXtream != null) {
                val host = extractHost(parsedXtream.serverUrl).ifBlank { "Xtream #$xtreamIndex" }
                results += com.example.data.local.PortalEntity(
                    name = "$host #$xtreamIndex",
                    type = com.example.data.local.PortalType.XTREAM,
                    serverUrl = parsedXtream.serverUrl,
                    username = parsedXtream.username,
                    password = parsedXtream.password,
                )
                xtreamIndex++
                continue
            }

            // Fallback: standalone M3U URL
            val normalizedUrl = normalizeServerUrl(line)
            if (normalizedUrl.contains(".") || normalizedUrl.contains(":")) {
                val host = extractHost(normalizedUrl).ifBlank { "M3U #$m3uIndex" }
                results += com.example.data.local.PortalEntity(
                    name = "$host #$m3uIndex",
                    type = com.example.data.local.PortalType.M3U_URL,
                    serverUrl = normalizedUrl,
                )
                m3uIndex++
            }
        }
        return results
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
        val uri = runCatching { Uri.parse(normalized) }.getOrNull() ?: return null
        val port = uri.port
        return when {
            normalized.startsWith("http://", ignoreCase = true) && (port == -1 || port == 80) -> {
                val withoutScheme = normalized.substring(7).replaceFirst(Regex("""^([^/:]+):80(?=/|$)"""), "$1")
                "https://$withoutScheme"
            }
            normalized.startsWith("https://", ignoreCase = true) && (port == -1 || port == 443) -> {
                val withoutScheme = normalized.substring(8).replaceFirst(Regex("""^([^/:]+):443(?=/|$)"""), "$1")
                "http://$withoutScheme"
            }
            else -> null
        }
    }

    /**
     * Cleans Stalker cmd prefixes like "ffmpeg ", "ffrt ", "ffrt2 ", "ffrt3 ", "auto ".
     * Also fixes relative paths ("/ch/123") or "localhost" URLs returned by some Stalker panels.
     */
    fun cleanStalkerCmdUrl(rawCmd: String, portalOrigin: String? = null): String {
        var cleaned = rawCmd
            .replace("\r", "")
            .replace("\n", "")
            .trim()
            .trim('"', '\'')
            .replace("\\/", "/")
            .replace("\\u0026", "&")
        // Strip repeated prefixes like "ffmpeg http://..." or "auto ffrt2 http://..."
        var previous: String
        do {
            previous = cleaned
            cleaned = cleaned
                .replace(Regex("""^(ffmpeg|ffrt\d*|auto|cmd|sol|solution|ext|vlc|gst)\s+""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""^solution=[^\s]+\s+""", RegexOption.IGNORE_CASE), "")
                .trim()
                .trim('"', '\'')
        } while (cleaned != previous)

        // Resolve localhost / 0.0.0.0 / protocol-relative / relative URLs returned by Ministra/Stalker panels
        val origin = portalOrigin?.trimEnd('/')
        if (!origin.isNullOrBlank()) {
            val scheme = if (origin.startsWith("https://", ignoreCase = true)) "https:" else "http:"
            val loopbackRegex = Regex("""^https?://(localhost|127\.0\.0\.1|0\.0\.0\.0)(:\d+)?(/.*)?$""", RegexOption.IGNORE_CASE)
            val match = loopbackRegex.matchEntire(cleaned)
            cleaned = when {
                match != null -> origin + match.groupValues[3].ifBlank { "/" }
                cleaned.startsWith("//") -> "$scheme$cleaned"
                cleaned.startsWith("/") -> "$origin$cleaned"
                else -> cleaned
            }
        }
        return cleaned.replace(" ", "%20")
    }
}
