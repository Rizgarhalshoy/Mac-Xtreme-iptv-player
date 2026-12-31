package com.example.data.remote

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

data class StalkerSyncResult(
    val status: String,
    val expiryDate: String,
    val workingEndpoint: String,
    val categories: List<CategoryEntity>,
    val streams: List<StreamItemEntity>,
)

class StalkerPortalClient(private val okHttpClient: OkHttpClient) {

    private val tokenCache = mutableMapOf<Long, String>()
    private val endpointCache = mutableMapOf<Long, String>()

    private fun normalizedMac(mac: String): String =
        PortalUrlHelper.normalizeMacAddress(mac)

    private fun buildCookieHeader(portal: PortalEntity): String {
        val mac = normalizedMac(portal.macAddress)
        val macEncoded = URLEncoder.encode(mac, "UTF-8")
        return "mac=$macEncoded; stb_lang=en; timezone=UTC"
    }

    fun buildStreamHeaders(portal: PortalEntity, userAgent: String): Map<String, String> {
        val ua = userAgent.ifBlank {
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        }
        val origin = PortalUrlHelper.extractOrigin(PortalUrlHelper.normalizeServerUrl(portal.serverUrl))
        val headers = linkedMapOf(
            "User-Agent" to ua,
            "Cookie" to buildCookieHeader(portal),
            "Accept" to "*/*",
            "Connection" to "keep-alive",
        )
        if (!origin.isNullOrBlank()) {
            headers["Referer"] = "$origin/c/"
        }
        return headers
    }

    private suspend fun executeRaw(
        endpoint: String,
        portal: PortalEntity,
        query: String,
        token: String? = null,
        userAgent: String,
        includeJsFlag: Boolean = true,
    ): String = withContext(Dispatchers.IO) {
        val sep = if (endpoint.contains('?')) '&' else '?'
        val flag = if (includeJsFlag && !query.contains("JsHttpRequest")) "&JsHttpRequest=1-xml" else ""
        val url = "$endpoint$sep$query$flag"
        val origin = PortalUrlHelper.extractOrigin(endpoint)
        val ua = userAgent.ifBlank {
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("X-User-Agent", "Model: MAG254; Link: WiFi")
            .header("Accept", "*/*")
            .header("Cookie", buildCookieHeader(portal))
        if (!origin.isNullOrBlank()) {
            builder.header("Referer", "$origin/c/")
        }
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        okHttpClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            resp.body?.string().orEmpty()
        }
    }

    private fun parseJsonSafely(raw: String): JSONObject {
        val cleaned = raw
            .removePrefix("\uFEFF")
            .trim()
            .let { text ->
                val start = text.indexOf('{')
                val end = text.lastIndexOf('}')
                if (start >= 0 && end > start) text.substring(start, end + 1) else text
            }
        return JSONObject(cleaned)
    }

    /**
     * Automatically probes all common Stalker/Ministra endpoint URLs until one succeeds.
     */
    suspend fun handshake(portal: PortalEntity, userAgent: String): Pair<String, String> {
        val cachedEndpoint = endpointCache[portal.id]
        val candidates = buildList {
            if (!cachedEndpoint.isNullOrBlank()) add(cachedEndpoint)
            addAll(PortalUrlHelper.buildStalkerEndpoints(portal.serverUrl, portal.customEndpointPath))
        }.distinct()

        var lastError: Throwable? = null
        val snParam = if (portal.deviceSn.isNotBlank()) "&sn=${URLEncoder.encode(portal.deviceSn, "UTF-8")}" else ""
        val devParam = if (portal.deviceId.isNotBlank()) "&device_id=${URLEncoder.encode(portal.deviceId, "UTF-8")}" else ""

        for (endpoint in candidates) {
            for (useJsFlag in listOf(true, false)) {
                try {
                    val body = executeRaw(
                        endpoint = endpoint,
                        portal = portal,
                        query = "type=stb&action=handshake&token=$snParam$devParam",
                        userAgent = userAgent,
                        includeJsFlag = useJsFlag,
                    )
                    val json = parseJsonSafely(body)
                    val js = json.optJSONObject("js")
                    val token = js?.optString("token").orEmpty()
                    if (token.isNotBlank()) {
                        tokenCache[portal.id] = token
                        endpointCache[portal.id] = endpoint
                        return endpoint to token
                    }
                } catch (e: Throwable) {
                    lastError = e
                }
            }
        }
        throw IllegalStateException(
            lastError?.message ?: "Could not connect to Stalker portal endpoint"
        )
    }

    suspend fun syncCatalog(
        portal: PortalEntity,
        userAgent: String,
        favoriteLiveIds: Set<String> = emptySet(),
        favoriteMovieIds: Set<String> = emptySet(),
        favoriteSeriesIds: Set<String> = emptySet(),
    ): StalkerSyncResult {
        val (endpoint, token) = handshake(portal, userAgent)
        var expiryDate = ""
        var status = "Active"

        // Profile fetch (best effort)
        runCatching {
            val snParam = if (portal.deviceSn.isNotBlank()) "&sn=${URLEncoder.encode(portal.deviceSn, "UTF-8")}" else ""
            val devParam = if (portal.deviceId.isNotBlank()) "&device_id=${URLEncoder.encode(portal.deviceId, "UTF-8")}" else ""
            val profileBody = executeRaw(
                endpoint = endpoint,
                portal = portal,
                query = "type=stb&action=get_profile&stb_type=MAG254&ver=ImageDescription&num_banks=2&image_version=218$snParam$devParam",
                token = token,
                userAgent = userAgent,
            )
            val js = parseJsonSafely(profileBody).optJSONObject("js")
            if (js != null) {
                expiryDate = js.optString("expire_billing_date", "").ifBlank {
                    js.optString("phone", "")
                }
                if (js.optInt("status", 0) == 1) status = "Blocked"
            }
        }

        val categories = mutableListOf<CategoryEntity>()
        val streams = mutableListOf<StreamItemEntity>()

        // Live genres
        val genreMap = mutableMapOf<String, String>()
        runCatching {
            val body = executeRaw(endpoint, portal, "type=itv&action=get_genres", token, userAgent)
            val arr = parseJsonSafely(body).optJSONArray("js") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val title = obj.optString("title", "General")
                if (id.isNotBlank() && id != "*") {
                    genreMap[id] = title
                    categories += CategoryEntity(
                        portalId = portal.id,
                        remoteId = id,
                        name = title,
                        contentType = ContentType.LIVE,
                    )
                }
            }
        }

        // Live channels (get_all_channels with fallback to get_ordered_list)
        val liveAdded = mutableSetOf<String>()
        runCatching {
            val body = executeRaw(endpoint, portal, "type=itv&action=get_all_channels", token, userAgent)
            val dataArr = extractDataArray(parseJsonSafely(body))
            appendLiveChannels(dataArr, portal, genreMap, favoriteLiveIds, liveAdded, streams)
        }
        if (liveAdded.isEmpty()) {
            for (page in 1..10) {
                val pageArr = runCatching {
                    val body = executeRaw(
                        endpoint,
                        portal,
                        "type=itv&action=get_ordered_list&genre=*&force_ch_link_check=&fav=0&sortby=number&p=$page",
                        token,
                        userAgent,
                    )
                    extractDataArray(parseJsonSafely(body))
                }.getOrDefault(JSONArray())
                if (pageArr.length() == 0) break
                appendLiveChannels(pageArr, portal, genreMap, favoriteLiveIds, liveAdded, streams)
            }
        }

        // VOD categories & multi-page list
        val vodCatMap = mutableMapOf<String, String>()
        runCatching {
            val body = executeRaw(endpoint, portal, "type=vod&action=get_categories", token, userAgent)
            val arr = parseJsonSafely(body).optJSONArray("js") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val title = obj.optString("title", "Movies")
                if (id.isNotBlank() && id != "*") {
                    vodCatMap[id] = title
                    categories += CategoryEntity(
                        portalId = portal.id,
                        remoteId = id,
                        name = title,
                        contentType = ContentType.MOVIE,
                    )
                }
            }
        }
        val movieAdded = mutableSetOf<String>()
        for (page in 1..5) {
            val arr = runCatching {
                val body = executeRaw(endpoint, portal, "type=vod&action=get_ordered_list&p=$page&sortby=added", token, userAgent)
                extractDataArray(parseJsonSafely(body))
            }.getOrDefault(JSONArray())
            if (arr.length() == 0) break
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val id = m.optString("id")
                if (id.isBlank() || !movieAdded.add(id)) continue
                val catId = m.optString("category_id", "0")
                val cmd = m.optString("cmd", "")
                streams += StreamItemEntity(
                    portalId = portal.id,
                    remoteId = id,
                    contentType = ContentType.MOVIE,
                    title = m.optString("name", "Movie"),
                    categoryId = catId,
                    categoryName = vodCatMap[catId] ?: "Movies",
                    logoUrl = m.optString("screenshot_uri", ""),
                    cmd = cmd,
                    streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd),
                    plot = m.optString("description", ""),
                    year = m.optString("year", ""),
                    genre = m.optString("genres_str", ""),
                    director = m.optString("director", ""),
                    cast = m.optString("actors", ""),
                    rating = m.optString("rating_imdb", "0").replace(',', '.').toFloatOrNull()?.coerceIn(0f, 10f) ?: 0f,
                    isFavorite = id in favoriteMovieIds,
                )
            }
        }

        // Series categories & first pages (best effort for portals supporting type=series)
        val seriesCatMap = mutableMapOf<String, String>()
        runCatching {
            val body = executeRaw(endpoint, portal, "type=series&action=get_categories", token, userAgent)
            val arr = parseJsonSafely(body).optJSONArray("js") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val title = obj.optString("title", "Series")
                if (id.isNotBlank() && id != "*") {
                    seriesCatMap[id] = title
                    categories += CategoryEntity(
                        portalId = portal.id,
                        remoteId = id,
                        name = title,
                        contentType = ContentType.SERIES,
                    )
                }
            }
        }
        val seriesAdded = mutableSetOf<String>()
        for (page in 1..3) {
            val arr = runCatching {
                val body = executeRaw(endpoint, portal, "type=series&action=get_ordered_list&p=$page&sortby=added", token, userAgent)
                extractDataArray(parseJsonSafely(body))
            }.getOrDefault(JSONArray())
            if (arr.length() == 0) break
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val id = s.optString("id")
                if (id.isBlank() || !seriesAdded.add(id)) continue
                val catId = s.optString("category_id", "0")
                val cmd = s.optString("cmd", "")
                streams += StreamItemEntity(
                    portalId = portal.id,
                    remoteId = id,
                    contentType = ContentType.SERIES,
                    title = s.optString("name", "Series"),
                    categoryId = catId,
                    categoryName = seriesCatMap[catId] ?: "Series",
                    logoUrl = s.optString("screenshot_uri", ""),
                    cmd = cmd,
                    streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd),
                    plot = s.optString("description", ""),
                    year = s.optString("year", ""),
                    genre = s.optString("genres_str", ""),
                    director = s.optString("director", ""),
                    cast = s.optString("actors", ""),
                    rating = s.optString("rating_imdb", "0").replace(',', '.').toFloatOrNull()?.coerceIn(0f, 10f) ?: 0f,
                    isFavorite = id in favoriteSeriesIds,
                )
            }
        }

        return StalkerSyncResult(
            status = status,
            expiryDate = expiryDate,
            workingEndpoint = endpoint,
            categories = categories,
            streams = streams,
        )
    }

    private fun extractDataArray(json: JSONObject): JSONArray {
        val jsObj = json.optJSONObject("js")
        if (jsObj != null) {
            jsObj.optJSONArray("data")?.let { return it }
        }
        return json.optJSONArray("js") ?: JSONArray()
    }

    private fun appendLiveChannels(
        dataArr: JSONArray,
        portal: PortalEntity,
        genreMap: Map<String, String>,
        favoriteLiveIds: Set<String>,
        added: MutableSet<String>,
        out: MutableList<StreamItemEntity>,
    ) {
        for (i in 0 until dataArr.length()) {
            val ch = dataArr.optJSONObject(i) ?: continue
            val id = ch.optString("id")
            if (id.isBlank() || !added.add(id)) continue
            val genreId = ch.optString("tv_genre_id", "0")
            val cmd = ch.optString("cmd", "")
            out += StreamItemEntity(
                portalId = portal.id,
                remoteId = id,
                contentType = ContentType.LIVE,
                title = ch.optString("name", "Channel"),
                categoryId = genreId,
                categoryName = genreMap[genreId] ?: "Live",
                logoUrl = ch.optString("logo", ""),
                cmd = cmd,
                streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd),
                epgChannelId = ch.optString("xmltv_id", "").ifBlank { id },
                channelNumber = ch.optString("number").toIntOrNull() ?: (added.size),
                hasCatchup = ch.optInt("enable_tv_archive", 0) == 1,
                isFavorite = id in favoriteLiveIds,
            )
        }
    }

    suspend fun createLink(
        portal: PortalEntity,
        cmd: String,
        contentType: ContentType,
        userAgent: String,
    ): String {
        val fallbackUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd)
        val pair = runCatching {
            val ep = endpointCache[portal.id]
            val tok = tokenCache[portal.id]
            if (!ep.isNullOrBlank() && !tok.isNullOrBlank()) ep to tok else handshake(portal, userAgent)
        }.getOrElse {
            if (fallbackUrl.startsWith("http", ignoreCase = true)) return fallbackUrl
            throw it
        }

        val typeParam = when (contentType) {
            ContentType.LIVE -> "itv"
            ContentType.MOVIE -> "vod"
            ContentType.SERIES -> "vod"
        }
        val encodedCmd = URLEncoder.encode(cmd, "UTF-8")

        return runCatching {
            val body = executeRaw(
                endpoint = pair.first,
                portal = portal,
                query = "type=$typeParam&action=create_link&cmd=$encodedCmd&series=&forced_storage=0&disable_ad=0",
                token = pair.second,
                userAgent = userAgent,
            )
            val js = parseJsonSafely(body).optJSONObject("js")
            val cleaned = PortalUrlHelper.cleanStalkerCmdUrl(js?.optString("cmd", "").orEmpty())
            if (cleaned.startsWith("http", ignoreCase = true)) cleaned else fallbackUrl
        }.getOrElse {
            if (fallbackUrl.startsWith("http", ignoreCase = true)) fallbackUrl else throw it
        }
    }

    suspend fun fetchShortEpg(
        portal: PortalEntity,
        channelId: String,
        epgChannelId: String,
        userAgent: String,
    ): List<EpgProgramEntity> {
        val pair = runCatching {
            val ep = endpointCache[portal.id]
            val tok = tokenCache[portal.id]
            if (!ep.isNullOrBlank() && !tok.isNullOrBlank()) ep to tok else handshake(portal, userAgent)
        }.getOrNull() ?: return emptyList()

        val body = executeRaw(
            endpoint = pair.first,
            portal = portal,
            query = "type=itv&action=get_short_epg&ch_id=$channelId&size=12",
            token = pair.second,
            userAgent = userAgent,
        )
        val arr = parseJsonSafely(body).optJSONArray("js") ?: return emptyList()
        val result = mutableListOf<EpgProgramEntity>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val startSec = item.optString("start_timestamp").toLongOrNull() ?: continue
            val stopSec = item.optString("stop_timestamp").toLongOrNull() ?: continue
            result += EpgProgramEntity(
                portalId = portal.id,
                channelEpgId = epgChannelId,
                title = item.optString("name", ""),
                description = item.optString("descr", ""),
                startTimeMs = startSec * 1000L,
                endTimeMs = stopSec * 1000L,
                hasArchive = item.optInt("mark_archive", 0) == 1,
            )
        }
        return result
    }
}
