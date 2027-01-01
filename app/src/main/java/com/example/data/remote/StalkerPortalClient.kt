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
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLException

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
    private val profiledTokens = mutableMapOf<Long, String>()

    private fun normalizedMac(mac: String): String =
        PortalUrlHelper.normalizeMacAddress(mac)

    private fun sha256Upper(value: String): String {
        val bytes = java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02X".format(it) }
    }

    private fun derivedSn(portal: PortalEntity): String {
        if (portal.deviceSn.isNotBlank()) return portal.deviceSn.trim()
        val mac = normalizedMac(portal.macAddress)
        return sha256Upper("sn:$mac").take(13)
    }

    private fun derivedDeviceId(portal: PortalEntity): String {
        if (portal.deviceId.isNotBlank()) return portal.deviceId.trim()
        val mac = normalizedMac(portal.macAddress)
        return sha256Upper("dev1:$mac")
    }

    private fun derivedDeviceId2(portal: PortalEntity): String {
        val mac = normalizedMac(portal.macAddress)
        return sha256Upper("dev2:$mac")
    }

    private fun buildCookieHeader(portal: PortalEntity, encodeMac: Boolean = true, targetUrl: String? = null): String {
        val mac = normalizedMac(portal.macAddress)
        val macValue = if (encodeMac) URLEncoder.encode(mac, "UTF-8") else mac
        val cookies = linkedMapOf(
            "mac" to macValue,
            "stb_lang" to "en",
            "timezone" to "UTC",
        )
        val jar = okHttpClient.cookieJar
        if (jar is StalkerCookieJar && !targetUrl.isNullOrBlank()) {
            jar.getCookieMapFor(targetUrl).forEach { (k, v) ->
                if (!cookies.containsKey(k) && v.isNotBlank()) {
                    cookies[k] = v
                }
            }
        }
        return cookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    fun buildStreamHeaders(portal: PortalEntity, userAgent: String, streamUrl: String = ""): Map<String, String> {
        val lowerUrl = streamUrl.lowercase(Locale.US)
        val isPlayPhpOrTokenized = lowerUrl.contains("/play/live.php") ||
            lowerUrl.contains("/play/movie.php") ||
            lowerUrl.contains("/play/series.php") ||
            lowerUrl.contains("play_token=")
        val baseUrl = endpointCache[portal.id] ?: PortalUrlHelper.normalizeServerUrl(portal.serverUrl)
        val origin = PortalUrlHelper.extractOrigin(PortalUrlHelper.normalizeServerUrl(portal.serverUrl))
        val jar = okHttpClient.cookieJar as? StalkerCookieJar
        val targetUrl = streamUrl.ifBlank { baseUrl }
        val verifiedUa = jar?.getVerifiedUserAgent(targetUrl)
        val hasCfClearance = jar?.hasClearanceCookie(targetUrl) == true
        if (isPlayPhpOrTokenized) {
            return linkedMapOf(
                "User-Agent" to (verifiedUa?.takeIf { hasCfClearance || jar?.hasRecentVerification(targetUrl) == true }
                    ?: "VLC/3.0.20 LibVLC/3.0.20"),
                "Accept" to "*/*",
                "Cookie" to buildCookieHeader(portal, encodeMac = true, targetUrl = targetUrl),
            ).apply {
                if (hasCfClearance && !origin.isNullOrBlank()) {
                    put("Referer", "$origin/c/")
                    put("Accept-Language", "en-US,en;q=0.9")
                }
            }
        }
        val ua = verifiedUa?.takeIf { hasCfClearance } ?: userAgent.ifBlank {
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        }
        val headers = linkedMapOf(
            "User-Agent" to ua,
            "X-User-Agent" to "Model: MAG254; Link: WiFi",
            "Cookie" to buildCookieHeader(portal, encodeMac = true, targetUrl = baseUrl),
            "Accept" to "*/*",
        )
        if (!origin.isNullOrBlank()) {
            headers["Referer"] = "$origin/c/"
        }
        tokenCache[portal.id]?.takeIf { it.isNotBlank() }?.let { token ->
            headers["Authorization"] = "Bearer $token"
        }
        return headers
    }

    private suspend fun ensureProfileInitialized(
        endpoint: String,
        portal: PortalEntity,
        token: String,
        userAgent: String,
    ) {
        if (profiledTokens[portal.id] == token) return
        val macNorm = normalizedMac(portal.macAddress)
        val macParam = if (macNorm.isNotBlank()) "&mac=${URLEncoder.encode(macNorm, "UTF-8")}" else ""
        val sn = URLEncoder.encode(derivedSn(portal), "UTF-8")
        val dev1 = URLEncoder.encode(derivedDeviceId(portal), "UTF-8")
        val dev2 = URLEncoder.encode(derivedDeviceId2(portal), "UTF-8")
        val ts = System.currentTimeMillis() / 1000L
        val ver = URLEncoder.encode(
            "ImageDescription: 0.2.18-r23-250; ImageDate: Wed Aug 29 10:49:26 EEST 2018; PORTAL version: 5.3.0; API Version: JS API version: 343; STB API version: 146; Player Engine version: 0x58c",
            "UTF-8",
        )
        val profileQuery =
            "type=stb&action=get_profile&hd=1&ver=$ver&num_banks=2&sn=$sn&stb_type=MAG254" +
                "&client_type=STB&image_version=218&video_out=hdmi&device_id=$dev1&device_id2=$dev2" +
                "&signature=&auth_second_step=1&hw_version=1.7-BD-00&not_valid_token=0" +
                "&timestamp=$ts&api_signature=263$macParam"
        runCatching {
            executeRaw(
                endpoint = endpoint,
                portal = portal,
                query = profileQuery,
                token = token,
                userAgent = userAgent,
                includeJsFlag = true,
            )
            profiledTokens[portal.id] = token
        }
    }

    private suspend fun executeRaw(
        endpoint: String,
        portal: PortalEntity,
        query: String,
        token: String? = null,
        userAgent: String,
        includeJsFlag: Boolean = true,
        encodeMacCookie: Boolean = true,
    ): String = withContext(Dispatchers.IO) {
        val sep = if (endpoint.contains('?')) '&' else '?'
        val flag = if (includeJsFlag && !query.contains("JsHttpRequest")) "&JsHttpRequest=1-xml" else ""
        val url = "$endpoint$sep$query$flag"
        val origin = PortalUrlHelper.extractOrigin(endpoint)
        val jar = okHttpClient.cookieJar as? StalkerCookieJar
        val verifiedUa = jar?.getVerifiedUserAgent(url)?.takeIf { jar.hasClearanceCookie(url) }
        val ua = verifiedUa ?: userAgent.ifBlank {
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("X-User-Agent", "Model: MAG254; Link: WiFi")
            .header("Accept", "*/*")
            .header("Cookie", buildCookieHeader(portal, encodeMac = encodeMacCookie, targetUrl = url))
        if (!origin.isNullOrBlank()) {
            builder.header("Referer", "$origin/c/")
        }
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        okHttpClient.newCall(builder.build()).execute().use { resp ->
            val isCfResp = resp.header("Server")?.contains("cloudflare", true) == true ||
                !resp.header("CF-RAY").isNullOrBlank() ||
                resp.code in 520..526
            if (isCfResp) {
                jar?.markCloudflareHost(url)
            }
            val bodyText = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val snippet = bodyText
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(100)
                val suffix = if (snippet.isNotBlank() && !snippet.equals("null", true)) " ($snippet)" else ""
                val prefix = if (isCfResp && resp.code in 520..526) "Cloudflare HTTP ${resp.code}" else "HTTP ${resp.code}"
                throw IOException("$prefix$suffix")
            }
            bodyText
        }
    }

    private fun parseJsonSafely(raw: String): JSONObject {
        val trimmed = raw.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) {
            throw IllegalStateException("Empty response from portal")
        }
        val cleaned = trimmed.let { text ->
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start >= 0 && end > start) text.substring(start, end + 1) else text
        }
        if (!cleaned.startsWith("{")) {
            val preview = trimmed
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(100)
            throw IllegalStateException(
                if (trimmed.contains("cloudflare", true) || trimmed.contains("cf-ray", true)) {
                    "Portal blocked by Cloudflare protection"
                } else {
                    "Portal returned non-JSON response: $preview"
                }
            )
        }
        return JSONObject(cleaned)
    }

    /**
     * Automatically probes common Stalker/Ministra endpoint URLs until one succeeds.
     * Fast-fails on UnknownHostException and automatically tries the alternate scheme (http <-> https)
     * on SSL/connection errors without disabling TLS verification.
     */
    suspend fun handshake(portal: PortalEntity, userAgent: String): Pair<String, String> {
        val cachedEndpoint = endpointCache[portal.id]
        val baseUrls = buildList {
            add(PortalUrlHelper.normalizeServerUrl(portal.serverUrl))
            PortalUrlHelper.toggleHttpScheme(portal.serverUrl)?.let { add(it) }
        }.filter { it.isNotBlank() }.distinct()

        var lastError: Throwable? = null
        val snParam = if (portal.deviceSn.isNotBlank()) "&sn=${URLEncoder.encode(portal.deviceSn, "UTF-8")}" else ""
        val devParam = if (portal.deviceId.isNotBlank()) "&device_id=${URLEncoder.encode(portal.deviceId, "UTF-8")}" else ""

        for ((urlIdx, baseUrl) in baseUrls.withIndex()) {
            val candidates = buildList {
                if (urlIdx == 0 && !cachedEndpoint.isNullOrBlank()) add(cachedEndpoint)
                addAll(PortalUrlHelper.buildStalkerEndpoints(baseUrl, portal.customEndpointPath))
            }.distinct()

            var consecutiveNetworkFailures = 0
            for (endpoint in candidates) {
                // Only try alternate scheme on SSL/connect failure (skip redundant tries on 404/JSON)
                val attempts = listOf(
                    Triple(true, true, "type=stb&action=handshake&token=$snParam$devParam"),
                    Triple(false, true, "type=stb&action=handshake&token=&prehash=0$snParam$devParam"),
                    Triple(true, false, "type=stb&action=handshake&token=$snParam$devParam"),
                )
                var moveToNextEndpoint = false
                for ((useJsFlag, encodeMac, query) in attempts) {
                    if (moveToNextEndpoint) break
                    try {
                        val body = executeRaw(
                            endpoint = endpoint,
                            portal = portal,
                            query = query,
                            userAgent = userAgent,
                            includeJsFlag = useJsFlag,
                            encodeMacCookie = encodeMac,
                        )
                        val json = parseJsonSafely(body)
                        val js = json.optJSONObject("js")
                        val token = js?.optString("token").orEmpty()
                        if (token.isNotBlank()) {
                            tokenCache[portal.id] = token
                            endpointCache[portal.id] = endpoint
                            return endpoint to token
                        }
                        lastError = IllegalStateException("Empty handshake token (check MAC address or portal URL)")
                    } catch (e: UnknownHostException) {
                        // Every candidate path shares this hostname — fail immediately!
                        endpointCache.remove(portal.id)
                        throw e
                    } catch (e: SSLException) {
                        lastError = e
                        consecutiveNetworkFailures = 99
                        moveToNextEndpoint = true
                    } catch (e: ConnectException) {
                        lastError = e
                        consecutiveNetworkFailures++
                        moveToNextEndpoint = true
                    } catch (e: SocketTimeoutException) {
                        lastError = e
                        consecutiveNetworkFailures++
                        moveToNextEndpoint = true
                    } catch (e: Throwable) {
                        lastError = e
                        // If 404, no need to retry other flags on the exact same path
                        if (e.message?.startsWith("HTTP 404") == true) {
                            moveToNextEndpoint = true
                        }
                    }
                }
                if (consecutiveNetworkFailures >= 2) {
                    // Break inner endpoint loop to try alternate http/https scheme if available
                    break
                }
            }
            // Only try the alternate scheme if the first scheme failed at transport/TLS level
            if (urlIdx == 0 && lastError !is SSLException && lastError !is ConnectException && lastError !is SocketTimeoutException) {
                break
            }
        }
        endpointCache.remove(portal.id)
        throw (lastError ?: IllegalStateException("Could not connect to Stalker portal endpoint"))
    }

    suspend fun syncCatalog(
        portal: PortalEntity,
        userAgent: String,
        favoriteLiveIds: Set<String> = emptySet(),
        favoriteMovieIds: Set<String> = emptySet(),
        favoriteSeriesIds: Set<String> = emptySet(),
    ): StalkerSyncResult {
        val (endpoint, token) = handshake(portal, userAgent)
        ensureProfileInitialized(endpoint, portal, token, userAgent)
        var expiryDate = ""
        var status = "Active"

        // Profile & account expiration fetch (try multiple Stalker/Ministra endpoints)
        runCatching {
            val snParam = if (portal.deviceSn.isNotBlank()) "&sn=${URLEncoder.encode(portal.deviceSn, "UTF-8")}" else ""
            val devParam = if (portal.deviceId.isNotBlank()) "&device_id=${URLEncoder.encode(portal.deviceId, "UTF-8")}" else ""
            val macNorm = normalizedMac(portal.macAddress)
            val macParam = if (macNorm.isNotBlank()) "&mac=${URLEncoder.encode(macNorm, "UTF-8")}" else ""

            val infoQueries = listOf(
                "type=account_info&action=get_main_info$macParam",
                "type=stb&action=get_profile&stb_type=MAG254&ver=ImageDescription&num_banks=2&image_version=218&auth_second_step=1$snParam$devParam$macParam",
                "type=account_info&action=get_profile$macParam",
            )

            for (q in infoQueries) {
                val body = runCatching {
                    executeRaw(
                        endpoint = endpoint,
                        portal = portal,
                        query = q,
                        token = token,
                        userAgent = userAgent,
                    )
                }.getOrNull() ?: continue

                val root = parseJsonSafely(body)
                val candidates = buildList {
                    root.optJSONObject("js")?.let { js ->
                        add(js)
                        js.optJSONObject("account_info")?.let(::add)
                        js.optJSONObject("user_info")?.let(::add)
                        js.optJSONObject("profile")?.let(::add)
                    }
                    add(root)
                }

                for (obj in candidates) {
                    if (obj.optInt("status", 0) == 1 && status == "Active") {
                        status = "Blocked"
                    }
                    if (expiryDate.isBlank()) {
                        expiryDate = extractExpiryFromJson(obj)
                    }
                }
                if (expiryDate.isNotBlank()) break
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
        forceRefresh: Boolean = false,
    ): String {
        val origin = PortalUrlHelper.extractOrigin(PortalUrlHelper.normalizeServerUrl(portal.serverUrl))
        val fallbackUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd, origin)
        val typeParam = when (contentType) {
            ContentType.LIVE -> "itv"
            ContentType.MOVIE -> "vod"
            ContentType.SERIES -> "vod"
        }
        val encodedCmd = URLEncoder.encode(cmd.trim(), "UTF-8")
        val queryVariants = buildList {
            add("type=$typeParam&action=create_link&cmd=$encodedCmd&series=&forced_storage=0&disable_ad=0")
            if (contentType == ContentType.SERIES) {
                add("type=series&action=create_link&cmd=$encodedCmd&series=&forced_storage=0&disable_ad=0")
            }
            add("type=$typeParam&action=create_link&cmd=$encodedCmd&forced_storage=undefined&disable_ad=0")
            add("type=$typeParam&action=create_link&cmd=$encodedCmd")
            val cleanedOnly = PortalUrlHelper.cleanStalkerCmdUrl(cmd, origin)
            if (cleanedOnly != cmd.trim() && cleanedOnly.isNotBlank()) {
                val encClean = URLEncoder.encode(cleanedOnly, "UTF-8")
                add("type=$typeParam&action=create_link&cmd=$encClean&series=&forced_storage=0&disable_ad=0")
            }
        }

        suspend fun attemptWithPair(endpoint: String, token: String): String? {
            ensureProfileInitialized(endpoint, portal, token, userAgent)
            val epOrigin = PortalUrlHelper.extractOrigin(endpoint) ?: origin
            for (useJsFlag in listOf(true, false)) {
                for (query in queryVariants) {
                    var hitRateLimit = false
                    val url = runCatching {
                        val body = executeRaw(
                            endpoint = endpoint,
                            portal = portal,
                            query = query,
                            token = token,
                            userAgent = userAgent,
                            includeJsFlag = useJsFlag,
                        )
                        val parsed = parseJsonSafely(body)
                        val jsObj = parsed.optJSONObject("js")
                        val rawResult = when {
                            jsObj != null -> {
                                listOf("cmd", "url", "stream_url", "link")
                                    .firstNotNullOfOrNull { key -> jsObj.optString(key, "").takeIf { it.isNotBlank() && !it.equals("null", true) } }
                                    .orEmpty()
                            }
                            else -> parsed.optString("js", "").takeIf { !it.equals("null", true) }.orEmpty()
                        }
                        val cleaned = PortalUrlHelper.cleanStalkerCmdUrl(rawResult, epOrigin)
                        if (isPlayableScheme(cleaned)) cleaned else null
                    }.onFailure { err ->
                        if (err.message?.startsWith("HTTP 429") == true) {
                            hitRateLimit = true
                        }
                    }.getOrNull()
                    if (!url.isNullOrBlank()) return url
                    if (hitRateLimit) return null
                }
            }
            return null
        }

        if (forceRefresh) {
            tokenCache.remove(portal.id)
            profiledTokens.remove(portal.id)
        }

        val cachedEp = endpointCache[portal.id]
        val cachedTok = tokenCache[portal.id]
        if (!cachedEp.isNullOrBlank() && !cachedTok.isNullOrBlank()) {
            attemptWithPair(cachedEp, cachedTok)?.let { return it }
            // Cached token may be expired — force a fresh handshake + get_profile!
            tokenCache.remove(portal.id)
            profiledTokens.remove(portal.id)
        }

        val freshPair = runCatching {
            handshake(portal, userAgent)
        }.getOrElse { err ->
            if (isPlayableScheme(fallbackUrl)) return fallbackUrl
            throw err
        }

        attemptWithPair(freshPair.first, freshPair.second)?.let { return it }

        if (isPlayableScheme(fallbackUrl)) return fallbackUrl
        throw IllegalStateException("Portal did not return a playable stream URL for this channel")
    }

    private fun isPlayableScheme(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("rtmp://") ||
            lower.startsWith("rtmps://") ||
            lower.startsWith("rtsp://") ||
            lower.startsWith("mms://") ||
            lower.startsWith("udp://") ||
            lower.startsWith("rtp://")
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

    private fun extractExpiryFromJson(obj: JSONObject): String {
        val keys = listOf(
            "expire_billing_date",
            "expire_date",
            "exp_date",
            "end_date",
            "tariff_expired_date",
            "account_end_date",
            "billing_date",
            "valid_until",
            "phone",
            "expiration",
            "expiry",
        )
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val raw = obj.optString(key, "").trim()
            val parsed = formatServerExpiryDate(raw)
            if (parsed.isNotBlank()) return parsed
        }
        val msg = obj.optString("msg", "").trim()
        if (msg.isNotBlank() && !msg.equals("null", true)) {
            val fromMsg = extractDatePattern(msg)
            if (fromMsg.isNotBlank()) return fromMsg
        }
        return ""
    }

    private fun formatServerExpiryDate(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.isBlank() ||
            cleaned.equals("null", true) ||
            cleaned.equals("none", true) ||
            cleaned == "0" ||
            cleaned == "-" ||
            cleaned.startsWith("0000-00-00")
        ) {
            return ""
        }
        if (cleaned.equals("unlimited", true) || cleaned.equals("lifetime", true)) {
            return "Unlimited"
        }
        val numeric = cleaned.toLongOrNull()
        if (numeric != null && numeric > 100_000_000L) {
            val millis = if (numeric > 99_999_999_999L) numeric else numeric * 1000L
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
        }
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd",
            "MMMM d, yyyy, h:mm a",
            "MMMM d, yyyy, hh:mm a",
            "MMMM d, yyyy",
            "MMM d, yyyy, h:mm a",
            "MMM d, yyyy",
            "d MMMM yyyy, h:mm a",
            "d MMMM yyyy",
            "dd.MM.yyyy HH:mm:ss",
            "dd.MM.yyyy",
            "dd/MM/yyyy HH:mm:ss",
            "dd/MM/yyyy",
            "dd-MM-yyyy",
            "yyyy/MM/dd",
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { isLenient = true }.parse(cleaned)
            }.getOrNull()
            if (parsed != null) {
                return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(parsed)
            }
        }
        return extractDatePattern(cleaned)
    }

    private fun extractDatePattern(text: String): String {
        val iso = Regex("""(20\d{2}[-/.]\d{1,2}[-/.]\d{1,2})""").find(text)?.groupValues?.get(1)
        if (!iso.isNullOrBlank()) {
            val norm = iso.replace('.', '-').replace('/', '-')
            val parsed = runCatching { SimpleDateFormat("yyyy-M-d", Locale.US).parse(norm) }.getOrNull()
            return if (parsed != null) SimpleDateFormat("yyyy-MM-dd", Locale.US).format(parsed) else norm
        }
        val dmy = Regex("""(\d{1,2}[-/.]\d{1,2}[-/.]20\d{2})""").find(text)?.groupValues?.get(1)
        if (!dmy.isNullOrBlank()) {
            val norm = dmy.replace('.', '-').replace('/', '-')
            val parsed = runCatching { SimpleDateFormat("d-M-yyyy", Locale.US).parse(norm) }.getOrNull()
            return if (parsed != null) SimpleDateFormat("yyyy-MM-dd", Locale.US).format(parsed) else norm
        }
        val monthName = Regex("""([A-Za-z]{3,9}\s+\d{1,2},?\s+20\d{2})""").find(text)?.groupValues?.get(1)
        if (!monthName.isNullOrBlank()) {
            val cleanedMonth = monthName.replace(",", "")
            for (pat in listOf("MMMM d yyyy", "MMM d yyyy")) {
                val parsed = runCatching { SimpleDateFormat(pat, Locale.US).parse(cleanedMonth) }.getOrNull()
                if (parsed != null) return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(parsed)
            }
        }
        return ""
    }
}
