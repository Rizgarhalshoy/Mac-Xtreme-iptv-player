package com.example.data.remote

import android.util.Base64
import com.example.data.local.CategoryEntity
import com.example.data.local.ContentType
import com.example.data.local.EpgProgramEntity
import com.example.data.local.PortalEntity
import com.example.data.local.StreamItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class XtreamAccountInfo(
    val status: String,
    val expiryDate: String,
    val maxConnections: String,
    val activeConnections: String,
    val preferredLiveExt: String = "m3u8",
)

data class XtreamSyncResult(
    val accountInfo: XtreamAccountInfo,
    val categories: List<CategoryEntity>,
    val streams: List<StreamItemEntity>,
)

data class EpisodeItem(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val duration: String,
    val plot: String,
    val imageUrl: String,
    val streamUrl: String,
    val containerExtension: String,
)

data class VodDetailInfo(
    val plot: String,
    val genre: String,
    val cast: String,
    val director: String,
    val duration: String,
    val year: String,
    val rating: Float,
    val backdropUrl: String,
    val episodesBySeason: Map<Int, List<EpisodeItem>> = emptyMap(),
)

class XtreamApiClient(private val okHttpClient: OkHttpClient) {

    private fun resolveCredentials(portal: PortalEntity): ParsedXtreamLink {
        val parsed = PortalUrlHelper.tryParseXtreamLink(portal.serverUrl)
        val base = (parsed?.serverUrl ?: PortalUrlHelper.normalizeServerUrl(portal.serverUrl)).trimEnd('/')
        val user = portal.username.ifBlank { parsed?.username.orEmpty() }
        val pass = portal.password.ifBlank { parsed?.password.orEmpty() }
        return ParsedXtreamLink(serverUrl = base, username = user, password = pass)
    }

    private fun apiUrl(creds: ParsedXtreamLink, action: String? = null, extra: String = ""): String {
        val u = URLEncoder.encode(creds.username, "UTF-8")
        val p = URLEncoder.encode(creds.password, "UTF-8")
        val actionParam = if (action != null) "&action=$action" else ""
        return "${creds.serverUrl}/player_api.php?username=$u&password=$p$actionParam$extra"
    }

    private suspend fun getBody(url: String, userAgent: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent.ifBlank { "IPTVSmartersPro" })
            .header("Accept", "*/*")
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            resp.body?.string().orEmpty().removePrefix("\uFEFF").trim()
        }
    }

    suspend fun syncCatalog(
        portal: PortalEntity,
        userAgent: String,
        favoriteLiveIds: Set<String> = emptySet(),
        favoriteMovieIds: Set<String> = emptySet(),
        favoriteSeriesIds: Set<String> = emptySet(),
    ): XtreamSyncResult {
        val creds = resolveCredentials(portal)
        val authJson = JSONObject(getBody(apiUrl(creds), userAgent))
        val userInfo = authJson.optJSONObject("user_info")
            ?: throw IllegalStateException("Invalid Xtream Codes response")

        val authStr = userInfo.optString("auth", "0")
        val status = userInfo.optString("status", "Active")
        val isAuthorized = authStr == "1" || authStr.equals("true", ignoreCase = true) ||
            status.equals("Active", ignoreCase = true)
        if (!isAuthorized) {
            throw IllegalStateException("Authentication failed ($status)")
        }

        val expRaw = userInfo.optString("exp_date", "")
        val expTimestamp = if (expRaw.equals("null", true)) null else expRaw.toLongOrNull()
        val expDateStr = if (expTimestamp != null && expTimestamp > 0L) {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(expTimestamp * 1000L))
        } else {
            ""
        }

        // Detect preferred live format from allowed_output_formats
        val formatsArr = userInfo.optJSONArray("allowed_output_formats")
        val allowedFormats = buildList {
            if (formatsArr != null) {
                for (i in 0 until formatsArr.length()) {
                    add(formatsArr.optString(i).lowercase(Locale.US))
                }
            }
        }
        val liveExt = when {
            "m3u8" in allowedFormats -> "m3u8"
            "ts" in allowedFormats -> "ts"
            else -> "m3u8"
        }

        val accountInfo = XtreamAccountInfo(
            status = status,
            expiryDate = expDateStr,
            maxConnections = userInfo.optString("max_connections", "").takeUnless { it == "null" }.orEmpty(),
            activeConnections = userInfo.optString("active_cons", "").takeUnless { it == "null" }.orEmpty(),
            preferredLiveExt = liveExt,
        )

        val categories = mutableListOf<CategoryEntity>()
        val streams = mutableListOf<StreamItemEntity>()

        // Live Categories & Streams
        val liveCatNames = mutableMapOf<String, String>()
        runCatching {
            val arr = JSONArray(getBody(apiUrl(creds, "get_live_categories"), userAgent))
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("category_id")
                val name = obj.optString("category_name", "General")
                if (id.isNotBlank()) {
                    liveCatNames[id] = name
                    categories += CategoryEntity(
                        portalId = portal.id,
                        remoteId = id,
                        name = name,
                        contentType = ContentType.LIVE,
                    )
                }
            }
        }
        runCatching {
            val arr = JSONArray(getBody(apiUrl(creds, "get_live_streams"), userAgent))
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val streamId = obj.optString("stream_id")
                if (streamId.isBlank()) continue
                val catId = obj.optString("category_id", "0")
                val title = obj.optString("name", "Channel")
                val catchup = obj.optInt("tv_archive", 0) == 1
                val catchupDays = obj.optInt("tv_archive_duration", 0)
                streams += StreamItemEntity(
                    portalId = portal.id,
                    remoteId = streamId,
                    contentType = ContentType.LIVE,
                    title = title,
                    categoryId = catId,
                    categoryName = liveCatNames[catId] ?: "Live",
                    logoUrl = obj.optString("stream_icon", "").takeUnless { it == "null" }.orEmpty(),
                    streamUrl = "${creds.serverUrl}/live/${creds.username}/${creds.password}/$streamId.$liveExt",
                    epgChannelId = obj.optString("epg_channel_id", "").takeUnless { it == "null" }.orEmpty().ifBlank { streamId },
                    channelNumber = obj.optInt("num", i + 1),
                    hasCatchup = catchup,
                    catchupDays = catchupDays,
                    isFavorite = streamId in favoriteLiveIds,
                )
            }
        }

        // VOD Categories & Streams
        val vodCatNames = mutableMapOf<String, String>()
        runCatching {
            val arr = JSONArray(getBody(apiUrl(creds, "get_vod_categories"), userAgent))
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("category_id")
                val name = obj.optString("category_name", "Movies")
                if (id.isNotBlank()) {
                    vodCatNames[id] = name
                    categories += CategoryEntity(
                        portalId = portal.id,
                        remoteId = id,
                        name = name,
                        contentType = ContentType.MOVIE,
                    )
                }
            }
        }
        runCatching {
            val arr = JSONArray(getBody(apiUrl(creds, "get_vod_streams"), userAgent))
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val streamId = obj.optString("stream_id")
                if (streamId.isBlank()) continue
                val catId = obj.optString("category_id", "0")
                val ext = obj.optString("container_extension", "mp4").takeUnless { it.isBlank() || it == "null" } ?: "mp4"
                val rating = parseRating(obj.optString("rating", ""), obj.optDouble("rating_5based", 0.0))
                streams += StreamItemEntity(
                    portalId = portal.id,
                    remoteId = streamId,
                    contentType = ContentType.MOVIE,
                    title = obj.optString("name", "Movie"),
                    categoryId = catId,
                    categoryName = vodCatNames[catId] ?: "Movies",
                    logoUrl = obj.optString("stream_icon", "").takeUnless { it == "null" }.orEmpty(),
                    streamUrl = "${creds.serverUrl}/movie/${creds.username}/${creds.password}/$streamId.$ext",
                    containerExtension = ext,
                    rating = rating,
                    addedAt = obj.optString("added", "0").toLongOrNull() ?: 0L,
                    isFavorite = streamId in favoriteMovieIds,
                )
            }
        }

        // Series Categories & Streams
        val seriesCatNames = mutableMapOf<String, String>()
        runCatching {
            val arr = JSONArray(getBody(apiUrl(creds, "get_series_categories"), userAgent))
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("category_id")
                val name = obj.optString("category_name", "Series")
                if (id.isNotBlank()) {
                    seriesCatNames[id] = name
                    categories += CategoryEntity(
                        portalId = portal.id,
                        remoteId = id,
                        name = name,
                        contentType = ContentType.SERIES,
                    )
                }
            }
        }
        runCatching {
            val arr = JSONArray(getBody(apiUrl(creds, "get_series"), userAgent))
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val seriesId = obj.optString("series_id")
                if (seriesId.isBlank()) continue
                val catId = obj.optString("category_id", "0")
                val rating = parseRating(obj.optString("rating", ""), obj.optDouble("rating_5based", 0.0))
                val year = obj.optString("releaseDate", "").takeUnless { it == "null" }.orEmpty().take(4)
                streams += StreamItemEntity(
                    portalId = portal.id,
                    remoteId = seriesId,
                    contentType = ContentType.SERIES,
                    title = obj.optString("name", "Series"),
                    categoryId = catId,
                    categoryName = seriesCatNames[catId] ?: "Series",
                    logoUrl = obj.optString("cover", "").takeUnless { it == "null" }.orEmpty(),
                    plot = obj.optString("plot", "").takeUnless { it == "null" }.orEmpty(),
                    genre = obj.optString("genre", "").takeUnless { it == "null" }.orEmpty(),
                    cast = obj.optString("cast", "").takeUnless { it == "null" }.orEmpty(),
                    director = obj.optString("director", "").takeUnless { it == "null" }.orEmpty(),
                    year = year,
                    rating = rating,
                    addedAt = obj.optString("last_modified", "0").toLongOrNull() ?: 0L,
                    isFavorite = seriesId in favoriteSeriesIds,
                )
            }
        }

        return XtreamSyncResult(
            accountInfo = accountInfo,
            categories = categories,
            streams = streams,
        )
    }

    suspend fun fetchMovieInfo(portal: PortalEntity, vodId: String, userAgent: String): VodDetailInfo {
        val creds = resolveCredentials(portal)
        val body = getBody(apiUrl(creds, "get_vod_info", "&vod_id=$vodId"), userAgent)
        val root = JSONObject(body)
        val info = root.optJSONObject("info") ?: JSONObject()
        val backdrops = info.optJSONArray("backdrop_path")
        val backdrop = if (backdrops != null && backdrops.length() > 0) backdrops.optString(0) else info.optString("movie_image")
        return VodDetailInfo(
            plot = info.optString("plot", info.optString("description", "")),
            genre = info.optString("genre", ""),
            cast = info.optString("cast", info.optString("actors", "")),
            director = info.optString("director", ""),
            duration = info.optString("duration", ""),
            year = info.optString("releasedate", info.optString("release_date", "")).take(4),
            rating = parseRating(info.optString("rating", ""), 0.0),
            backdropUrl = backdrop,
        )
    }

    suspend fun fetchSeriesInfo(portal: PortalEntity, seriesId: String, userAgent: String): VodDetailInfo {
        val creds = resolveCredentials(portal)
        val body = getBody(apiUrl(creds, "get_series_info", "&series_id=$seriesId"), userAgent)
        val root = JSONObject(body)
        val info = root.optJSONObject("info") ?: JSONObject()
        val backdrops = info.optJSONArray("backdrop_path")
        val backdrop = if (backdrops != null && backdrops.length() > 0) backdrops.optString(0) else info.optString("cover")

        val episodesMap = sortedMapOf<Int, List<EpisodeItem>>()
        val episodesObj = root.optJSONObject("episodes")
        if (episodesObj != null) {
            val keys = episodesObj.keys()
            while (keys.hasNext()) {
                val seasonKey = keys.next()
                val seasonNum = seasonKey.toIntOrNull() ?: 1
                val arr = episodesObj.optJSONArray(seasonKey) ?: continue
                val list = mutableListOf<EpisodeItem>()
                for (i in 0 until arr.length()) {
                    val ep = arr.optJSONObject(i) ?: continue
                    val epId = ep.optString("id")
                    val ext = ep.optString("container_extension", "mp4").takeUnless { it.isBlank() || it == "null" } ?: "mp4"
                    val epInfo = ep.optJSONObject("info")
                    list += EpisodeItem(
                        id = epId,
                        seasonNumber = seasonNum,
                        episodeNumber = ep.optInt("episode_num", i + 1),
                        title = ep.optString("title", "Episode ${i + 1}"),
                        duration = epInfo?.optString("duration", "").orEmpty(),
                        plot = epInfo?.optString("plot", "").orEmpty(),
                        imageUrl = epInfo?.optString("movie_image", "").orEmpty(),
                        streamUrl = "${creds.serverUrl}/series/${creds.username}/${creds.password}/$epId.$ext",
                        containerExtension = ext,
                    )
                }
                episodesMap[seasonNum] = list
            }
        }

        return VodDetailInfo(
            plot = info.optString("plot", ""),
            genre = info.optString("genre", ""),
            cast = info.optString("cast", ""),
            director = info.optString("director", ""),
            duration = info.optString("episode_run_time", ""),
            year = info.optString("releaseDate", "").take(4),
            rating = parseRating(info.optString("rating", ""), 0.0),
            backdropUrl = backdrop,
            episodesBySeason = episodesMap,
        )
    }

    suspend fun fetchShortEpg(
        portal: PortalEntity,
        streamId: String,
        epgChannelId: String,
        userAgent: String,
    ): List<EpgProgramEntity> {
        val creds = resolveCredentials(portal)
        val body = getBody(apiUrl(creds, "get_short_epg", "&stream_id=$streamId&limit=16"), userAgent)
        val root = JSONObject(body)
        val listings = root.optJSONArray("epg_listings") ?: return emptyList()
        val result = mutableListOf<EpgProgramEntity>()
        for (i in 0 until listings.length()) {
            val item = listings.optJSONObject(i) ?: continue
            val title = decodeBase64Safe(item.optString("title"))
            val desc = decodeBase64Safe(item.optString("description"))
            val startMs = parseXtreamTime(item.optString("start_timestamp"), item.optString("start"))
            val endMs = parseXtreamTime(item.optString("stop_timestamp"), item.optString("end"))
            if (title.isNotBlank() && startMs > 0 && endMs > startMs) {
                result += EpgProgramEntity(
                    portalId = portal.id,
                    channelEpgId = epgChannelId,
                    title = title,
                    description = desc,
                    startTimeMs = startMs,
                    endTimeMs = endMs,
                    hasArchive = item.optInt("has_archive", 0) == 1,
                )
            }
        }
        return result
    }

    fun buildCatchupUrl(
        portal: PortalEntity,
        streamId: String,
        startTimeMs: Long,
        durationMinutes: Int,
    ): String {
        val creds = resolveCredentials(portal)
        val fmt = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val startStr = fmt.format(Date(startTimeMs))
        val dur = durationMinutes.coerceAtLeast(1)
        return "${creds.serverUrl}/timeshift/${creds.username}/${creds.password}/$dur/$startStr/$streamId.m3u8"
    }

    private fun parseRating(rawStr: String, fiveBased: Double): Float {
        val cleaned = rawStr.trim().replace(',', '.')
        val parsed = if (cleaned.isNotEmpty() && !cleaned.equals("N/A", true) && !cleaned.equals("null", true)) {
            cleaned.toFloatOrNull()
        } else null
        return (parsed ?: (fiveBased.toFloat() * 2f)).coerceIn(0f, 10f)
    }

    private fun decodeBase64Safe(raw: String): String {
        if (raw.isBlank()) return ""
        return try {
            val decoded = String(Base64.decode(raw, Base64.DEFAULT), Charsets.UTF_8)
            if (decoded.any { it.code < 9 }) raw else decoded
        } catch (_: Exception) {
            raw
        }
    }

    private fun parseXtreamTime(unixStr: String, isoStr: String): Long {
        unixStr.toLongOrNull()?.let { if (it > 0) return it * 1000L }
        return try {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(isoStr)?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }
}
