package com.example.data.remote

import com.example.data.local.CategoryEntity
import com.example.data.local.ContentType
import com.example.data.local.StreamItemEntity
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest

data class M3uParseResult(
    val epgUrl: String?,
    val categories: List<CategoryEntity>,
    val streams: List<StreamItemEntity>,
)

object M3uParser {

    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")

    fun parse(
        portalId: Long,
        inputStream: InputStream,
        favoriteLiveIds: Set<String> = emptySet(),
        favoriteMovieIds: Set<String> = emptySet(),
        favoriteSeriesIds: Set<String> = emptySet(),
    ): M3uParseResult {
        var detectedEpgUrl: String? = null
        val categoriesMap = linkedMapOf<Pair<ContentType, String>, CategoryEntity>()
        val streams = mutableListOf<StreamItemEntity>()

        var pendingName = ""
        var pendingTvgId = ""
        var pendingLogo = ""
        var pendingGroup = "General"
        var pendingCatchupDays = 0
        var hasPending = false
        var liveCounter = 1
        var movieCounter = 1
        var seriesCounter = 1

        BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 16 * 1024).useLines { lines ->
            lines.forEach { rawLine ->
                val line = rawLine.removePrefix("\uFEFF").trim()
                if (line.isEmpty()) return@forEach

                when {
                    line.startsWith("#EXTM3U", ignoreCase = true) -> {
                        val attrs = extractAttributes(line)
                        detectedEpgUrl = attrs["url-tvg"]
                            ?: attrs["x-tvg-url"]
                            ?: attrs["tvg-url"]
                    }

                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        val attrs = extractAttributes(line)
                        val commaIdx = line.lastIndexOf(',')
                        val displayName = if (commaIdx >= 0 && commaIdx + 1 < line.length) {
                            line.substring(commaIdx + 1).trim()
                        } else {
                            ""
                        }
                        pendingTvgId = attrs["tvg-id"].orEmpty()
                        pendingLogo = attrs["tvg-logo"].orEmpty()
                        pendingGroup = attrs["group-title"].orEmpty().ifBlank { "General" }
                        pendingName = displayName.ifBlank { attrs["tvg-name"].orEmpty() }.ifBlank { "Channel" }
                        pendingCatchupDays = attrs["catchup-days"]?.toIntOrNull() ?: 0
                        hasPending = true
                    }

                    line.startsWith("#") -> {
                        // Skip metadata directives (#EXTGRP, #EXTVLCOPT, etc.)
                        if (line.startsWith("#EXTGRP:", ignoreCase = true)) {
                            val grp = line.substringAfter(':').trim()
                            if (grp.isNotBlank()) pendingGroup = grp
                        }
                    }

                    hasPending -> {
                        val url = line.substringBefore('|').trim()
                        if (url.isBlank()) {
                            hasPending = false
                            return@forEach
                        }
                        val contentType = detectContentType(pendingGroup, url)
                        val remoteId = stableHash("$contentType|$pendingName|$url")
                        val categoryKey = contentType to pendingGroup
                        categoriesMap.getOrPut(categoryKey) {
                            CategoryEntity(
                                portalId = portalId,
                                remoteId = stableHash("cat|$contentType|$pendingGroup"),
                                name = pendingGroup,
                                contentType = contentType,
                            )
                        }
                        val catRemoteId = categoriesMap[categoryKey]!!.remoteId
                        val number = when (contentType) {
                            ContentType.LIVE -> liveCounter++
                            ContentType.MOVIE -> movieCounter++
                            ContentType.SERIES -> seriesCounter++
                        }
                        val isFav = when (contentType) {
                            ContentType.LIVE -> remoteId in favoriteLiveIds
                            ContentType.MOVIE -> remoteId in favoriteMovieIds
                            ContentType.SERIES -> remoteId in favoriteSeriesIds
                        }

                        streams += StreamItemEntity(
                            portalId = portalId,
                            remoteId = remoteId,
                            contentType = contentType,
                            title = pendingName,
                            categoryId = catRemoteId,
                            categoryName = pendingGroup,
                            logoUrl = pendingLogo,
                            streamUrl = url,
                            epgChannelId = pendingTvgId.ifBlank { pendingName },
                            channelNumber = number,
                            containerExtension = extractExtension(url),
                            hasCatchup = pendingCatchupDays > 0,
                            catchupDays = pendingCatchupDays,
                            isFavorite = isFav,
                        )
                        hasPending = false
                        pendingName = ""
                        pendingTvgId = ""
                        pendingLogo = ""
                        pendingGroup = "General"
                        pendingCatchupDays = 0
                    }
                }
            }
        }

        return M3uParseResult(
            epgUrl = detectedEpgUrl?.takeIf { it.startsWith("http", ignoreCase = true) },
            categories = categoriesMap.values.toList(),
            streams = streams,
        )
    }

    private fun extractAttributes(line: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        attrRegex.findAll(line).forEach { match ->
            result[match.groupValues[1].lowercase()] = match.groupValues[2].trim()
        }
        return result
    }

    private fun detectContentType(group: String, url: String): ContentType {
        val lowerUrl = url.lowercase()
        val lowerGroup = group.lowercase()

        if (lowerUrl.contains("/series/") || lowerGroup.contains("series") || lowerGroup.contains("زنجیرە")) {
            return ContentType.SERIES
        }
        if (lowerUrl.contains("/movie/") ||
            lowerGroup.contains("vod") ||
            lowerGroup.contains("movie") ||
            lowerGroup.contains("film") ||
            lowerGroup.contains("فیلم")
        ) {
            return ContentType.MOVIE
        }
        val ext = extractExtension(lowerUrl)
        if (ext in listOf("mp4", "mkv", "avi", "mov", "wmv")) {
            return ContentType.MOVIE
        }
        return ContentType.LIVE
    }

    private fun extractExtension(url: String): String {
        val clean = url.substringBefore('?').substringBefore('#')
        val ext = clean.substringAfterLast('.', "")
        return if (ext.length in 2..5 && ext.all { it.isLetterOrDigit() }) ext.lowercase() else ""
    }

    private fun stableHash(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}
