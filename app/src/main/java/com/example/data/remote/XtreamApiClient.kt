package com.example.data.remote

import android.util.Base64
import com.example.data.local.CategoryEntity
import com.example.data.local.ContentType
import com.example.data.local.EpgProgramEntity
import com.example.data.local.PortalEntity
import com.example.data.local.StreamItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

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
    val resolvedServerUrl: String = "",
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
    val cmd: String = "",
    val seriesEpisodeNumber: Int = 0,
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

    private val preferredLiveExtByPortal = java.util.concurrent.ConcurrentHashMap<Long, String>()

    private val probeClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private fun encodePathSegment(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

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

    private fun buildUserAgents(preferredUa: String): List<String> {
        val defaults = listOf(
            "IPTVSmartersPro",
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
        )
        return buildList {
            // Many Xtream panels block MAG STB User-Agent on player_api.php, so try IPTV Smarters first
            if (preferredUa.isNotBlank() && !preferredUa.contains("MAG200", ignoreCase = true)) {
                add(preferredUa)
            }
            addAll(defaults)
            if (preferredUa.isNotBlank()) add(preferredUa)
        }.distinct()
    }

    private suspend fun getBody(
        url: String,
        userAgent: String,
        client: OkHttpClient = okHttpClient,
    ): String = withContext(Dispatchers.IO) {
        val jar = okHttpClient.cookieJar as? StalkerCookieJar
        val effectiveUrl = if (url.startsWith("http://", true) && jar?.hasClearanceCookie(url) == true) {
            PortalUrlHelper.toggleHttpScheme(url) ?: url
        } else {
            url
        }
        val hasClearanceOnUrl = jar?.getCookieMapFor(effectiveUrl)?.keys?.any { it.equals("cf_clearance", true) } == true
        val verifiedUa = jar?.getVerifiedUserAgent(effectiveUrl)?.takeIf { hasClearanceOnUrl }
        val uaCandidates = buildList {
            if (!verifiedUa.isNullOrBlank()) add(verifiedUa)
            addAll(buildUserAgents(userAgent))
        }.distinct()
        var lastError: Throwable? = null
        for (ua in uaCandidates) {
            try {
                val req = Request.Builder()
                    .url(effectiveUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "application/json, text/plain, */*")
                    .build()
                val text = client.newCall(req).execute().use { resp ->
                    val isCfChallenge = StalkerCookieJar.isCloudflareChallengeResponse(
                        code = resp.code,
                        serverHeader = resp.header("Server"),
                        cfRayHeader = resp.header("CF-RAY"),
                        cfMitigatedHeader = resp.header("cf-mitigated"),
                    )
                    val bodyText = resp.body?.string().orEmpty().removePrefix("\uFEFF").trim()
                    val isCfBody = StalkerCookieJar.isCloudflareChallengeHtml(bodyText)
                    if (isCfChallenge || isCfBody) jar?.markCloudflareHost(effectiveUrl)
                    if (!resp.isSuccessful) {
                        val prefix = if (isCfChallenge || isCfBody) "Cloudflare HTTP ${resp.code}" else "HTTP ${resp.code}"
                        throw IOException(prefix)
                    }
                    bodyText
                }
                if (text.isNotEmpty() && !looksLikeHtml(text)) {
                    return@withContext text
                }
                lastError = IllegalStateException(
                    if (StalkerCookieJar.isCloudflareChallengeHtml(text)) {
                        jar?.markCloudflareHost(effectiveUrl)
                        "Server blocked by Cloudflare protection"
                    } else if (text.isEmpty()) {
                        "Empty response from server"
                    } else {
                        "Server returned HTML instead of API JSON"
                    }
                )
            } catch (e: UnknownHostException) {
                throw e
            } catch (e: SSLException) {
                throw e
            } catch (e: ConnectException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                val msg = e.message.orEmpty()
                if (msg.startsWith("HTTP 429") || msg.startsWith("Cloudflare HTTP 403") || msg.startsWith("Cloudflare HTTP 503")) throw e
                val retryable = msg.startsWith("HTTP 401") ||
                    msg.startsWith("HTTP 403") ||
                    msg.startsWith("HTTP 406")
                if (!retryable) {
                    throw e
                }
            }
        }
        throw (lastError ?: IllegalStateException("Connection error"))
    }

    private fun looksLikeHtml(text: String): Boolean {
        val head = text.take(120).lowercase(Locale.US)
        return head.startsWith("<!doctype html") || head.startsWith("<html")
    }

    private fun parseXtreamCategories(
        rawBody: String,
        portalId: Long,
        contentType: ContentType,
        fallbackName: String,
    ): Pair<LinkedHashMap<String, String>, List<CategoryEntity>> {
        val map = linkedMapOf<String, String>()
        val list = mutableListOf<CategoryEntity>()
        val arr = runCatching { JSONArray(rawBody) }.getOrNull() ?: return map to list
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("category_id").ifBlank { obj.optString("id") }.trim()
            val name = obj.optString("category_name")
                .ifBlank { obj.optString("name") }
                .ifBlank { obj.optString("title") }
                .trim()
                .ifBlank { fallbackName }
            if (id.isNotBlank() && !map.containsKey(id)) {
                map[id] = name
                list += CategoryEntity(
                    portalId = portalId,
                    remoteId = id,
                    name = name,
                    contentType = contentType,
                )
            }
        }
        return map to list
    }

    private fun parseXtreamLiveArray(
        arr: JSONArray,
        portalId: Long,
        creds: ParsedXtreamLink,
        liveExt: String,
        catNames: MutableMap<String, String>,
        favoriteIds: Set<String>,
        addedIds: MutableSet<String>,
        outStreams: MutableList<StreamItemEntity>,
        extraCats: MutableList<CategoryEntity>,
    ) {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val streamId = obj.optString("stream_id").trim()
            if (streamId.isBlank() || !addedIds.add(streamId)) continue
            val catId = obj.optString("category_id", "0").trim().ifBlank { "0" }
            val resolvedCatName = catNames[catId] ?: run {
                val fromStream = obj.optString("category_name", "").takeUnless { it.isBlank() || it.equals("null", true) }
                val newName = fromStream ?: if (catId == "0") "General" else "Live #$catId"
                catNames[catId] = newName
                extraCats += CategoryEntity(
                    portalId = portalId,
                    remoteId = catId,
                    name = newName,
                    contentType = ContentType.LIVE,
                )
                newName
            }
            val title = obj.optString("name", "Channel")
            val catchup = obj.optInt("tv_archive", 0) == 1
            val catchupDays = obj.optInt("tv_archive_duration", 0)
            outStreams += StreamItemEntity(
                portalId = portalId,
                remoteId = streamId,
                contentType = ContentType.LIVE,
                title = title,
                categoryId = catId,
                categoryName = resolvedCatName,
                logoUrl = obj.optString("stream_icon", "").takeUnless { it == "null" }.orEmpty(),
                streamUrl = "${creds.serverUrl}/live/${encodePathSegment(creds.username)}/${encodePathSegment(creds.password)}/$streamId.$liveExt",
                epgChannelId = obj.optString("epg_channel_id", "").takeUnless { it == "null" }.orEmpty().ifBlank { streamId },
                channelNumber = obj.optInt("num", addedIds.size),
                hasCatchup = catchup,
                catchupDays = catchupDays,
                isFavorite = streamId in favoriteIds,
            )
        }
    }

    private fun parseXtreamVodArray(
        arr: JSONArray,
        portalId: Long,
        creds: ParsedXtreamLink,
        catNames: MutableMap<String, String>,
        favoriteIds: Set<String>,
        addedIds: MutableSet<String>,
        outStreams: MutableList<StreamItemEntity>,
        extraCats: MutableList<CategoryEntity>,
    ) {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val streamId = obj.optString("stream_id").trim()
            if (streamId.isBlank() || !addedIds.add(streamId)) continue
            val catId = obj.optString("category_id", "0").trim().ifBlank { "0" }
            val resolvedCatName = catNames[catId] ?: run {
                val fromStream = obj.optString("category_name", "").takeUnless { it.isBlank() || it.equals("null", true) }
                val newName = fromStream ?: if (catId == "0") "Movies" else "Movies #$catId"
                catNames[catId] = newName
                extraCats += CategoryEntity(
                    portalId = portalId,
                    remoteId = catId,
                    name = newName,
                    contentType = ContentType.MOVIE,
                )
                newName
            }
            val ext = obj.optString("container_extension", "mp4").takeUnless { it.isBlank() || it == "null" } ?: "mp4"
            val rating = parseRating(obj.optString("rating", ""), obj.optDouble("rating_5based", 0.0))
            outStreams += StreamItemEntity(
                portalId = portalId,
                remoteId = streamId,
                contentType = ContentType.MOVIE,
                title = obj.optString("name", "Movie"),
                categoryId = catId,
                categoryName = resolvedCatName,
                logoUrl = obj.optString("stream_icon", "").takeUnless { it == "null" }.orEmpty(),
                streamUrl = "${creds.serverUrl}/movie/${encodePathSegment(creds.username)}/${encodePathSegment(creds.password)}/$streamId.$ext",
                containerExtension = ext,
                rating = rating,
                addedAt = obj.optString("added", "0").toLongOrNull() ?: 0L,
                isFavorite = streamId in favoriteIds,
            )
        }
    }

    private fun parseXtreamSeriesArray(
        arr: JSONArray,
        portalId: Long,
        catNames: MutableMap<String, String>,
        favoriteIds: Set<String>,
        addedIds: MutableSet<String>,
        outStreams: MutableList<StreamItemEntity>,
        extraCats: MutableList<CategoryEntity>,
    ) {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val seriesId = obj.optString("series_id").trim()
            if (seriesId.isBlank() || !addedIds.add(seriesId)) continue
            val catId = obj.optString("category_id", "0").trim().ifBlank { "0" }
            val resolvedCatName = catNames[catId] ?: run {
                val fromStream = obj.optString("category_name", "").takeUnless { it.isBlank() || it.equals("null", true) }
                val newName = fromStream ?: if (catId == "0") "Series" else "Series #$catId"
                catNames[catId] = newName
                extraCats += CategoryEntity(
                    portalId = portalId,
                    remoteId = catId,
                    name = newName,
                    contentType = ContentType.SERIES,
                )
                newName
            }
            val rating = parseRating(obj.optString("rating", ""), obj.optDouble("rating_5based", 0.0))
            val year = obj.optString("releaseDate", "").takeUnless { it == "null" }.orEmpty().take(4)
            outStreams += StreamItemEntity(
                portalId = portalId,
                remoteId = seriesId,
                contentType = ContentType.SERIES,
                title = obj.optString("name", "Series"),
                categoryId = catId,
                categoryName = resolvedCatName,
                logoUrl = obj.optString("cover", "").takeUnless { it == "null" }.orEmpty(),
                plot = obj.optString("plot", "").takeUnless { it == "null" }.orEmpty(),
                genre = obj.optString("genre", "").takeUnless { it == "null" }.orEmpty(),
                cast = obj.optString("cast", "").takeUnless { it == "null" }.orEmpty(),
                director = obj.optString("director", "").takeUnless { it == "null" }.orEmpty(),
                year = year,
                rating = rating,
                addedAt = obj.optString("last_modified", "0").toLongOrNull() ?: 0L,
                isFavorite = seriesId in favoriteIds,
            )
        }
    }

    suspend fun fetchCategoryStreams(
        portal: PortalEntity,
        contentType: ContentType,
        categoryId: String,
        categoryName: String,
        userAgent: String,
        favoriteIds: Set<String> = emptySet(),
    ): List<StreamItemEntity> {
        val creds = resolveCredentials(portal)
        val encCat = URLEncoder.encode(categoryId, "UTF-8")
        val catNames = mutableMapOf(categoryId to categoryName.ifBlank { contentType.name })
        val addedIds = mutableSetOf<String>()
        val outStreams = mutableListOf<StreamItemEntity>()
        val extraCats = mutableListOf<CategoryEntity>()
        val action = when (contentType) {
            ContentType.LIVE -> "get_live_streams"
            ContentType.MOVIE -> "get_vod_streams"
            ContentType.SERIES -> "get_series"
        }
        val body = getBody(apiUrl(creds, action, "&category_id=$encCat"), userAgent)
        val arr = JSONArray(body)
        val liveExt = preferredLiveExtByPortal[portal.id] ?: "ts"
        when (contentType) {
            ContentType.LIVE -> parseXtreamLiveArray(arr, portal.id, creds, liveExt, catNames, favoriteIds, addedIds, outStreams, extraCats)
            ContentType.MOVIE -> parseXtreamVodArray(arr, portal.id, creds, catNames, favoriteIds, addedIds, outStreams, extraCats)
            ContentType.SERIES -> parseXtreamSeriesArray(arr, portal.id, catNames, favoriteIds, addedIds, outStreams, extraCats)
        }
        return outStreams
    }

    suspend fun syncCatalog(
        portal: PortalEntity,
        userAgent: String,
        favoriteLiveIds: Set<String> = emptySet(),
        favoriteMovieIds: Set<String> = emptySet(),
        favoriteSeriesIds: Set<String> = emptySet(),
        onAccountAndCategoriesReady: suspend (
            accountInfo: XtreamAccountInfo,
            resolvedServerUrl: String,
            categories: List<CategoryEntity>,
        ) -> Unit = { _, _, _ -> },
        onStreamsSectionReady: suspend (
            type: ContentType,
            streams: List<StreamItemEntity>,
            extraCategories: List<CategoryEntity>,
        ) -> Unit = { _, _, _ -> },
    ): XtreamSyncResult {
        val initialCreds = resolveCredentials(portal)
        val serverCandidates = buildList {
            add(initialCreds.serverUrl)
            PortalUrlHelper.toggleHttpScheme(initialCreds.serverUrl)?.let { add(it) }
        }.filter { it.isNotBlank() }.distinct()

        var activeCreds = initialCreds
        var authJson: JSONObject? = null
        var lastError: Throwable? = null

        for (candidateBase in serverCandidates) {
            val testCreds = initialCreds.copy(serverUrl = candidateBase)
            try {
                val rawBody = getBody(apiUrl(testCreds), userAgent, client = probeClient)
                val parsedJson = JSONObject(rawBody)
                activeCreds = testCreds
                authJson = parsedJson
                break
            } catch (e: UnknownHostException) {
                throw e
            } catch (e: SSLException) {
                lastError = e
            } catch (e: ConnectException) {
                lastError = e
            } catch (e: Throwable) {
                lastError = e
                val fallback = trySyncViaGetPhp(
                    creds = testCreds,
                    portalId = portal.id,
                    userAgent = userAgent,
                    favoriteLiveIds = favoriteLiveIds,
                    favoriteMovieIds = favoriteMovieIds,
                    favoriteSeriesIds = favoriteSeriesIds,
                )
                if (fallback != null) {
                    onAccountAndCategoriesReady(fallback.accountInfo, fallback.resolvedServerUrl, fallback.categories)
                    onStreamsSectionReady(ContentType.LIVE, fallback.streams.filter { it.contentType == ContentType.LIVE }, emptyList())
                    onStreamsSectionReady(ContentType.MOVIE, fallback.streams.filter { it.contentType == ContentType.MOVIE }, emptyList())
                    onStreamsSectionReady(ContentType.SERIES, fallback.streams.filter { it.contentType == ContentType.SERIES }, emptyList())
                    return fallback
                }
                break
            }
        }

        val resolvedAuthJson = authJson ?: throw (lastError ?: IllegalStateException("Invalid Xtream Codes response"))
        val creds = activeCreds
        val userInfo = resolvedAuthJson.optJSONObject("user_info")
            ?: throw IllegalStateException("Invalid Xtream Codes response (missing user_info)")

        val authStr = userInfo.optString("auth", "0")
        val status = userInfo.optString("status", "Active")
        val isAuthorized = authStr == "1" || authStr.equals("true", ignoreCase = true) ||
            status.equals("Active", ignoreCase = true)
        if (!isAuthorized) {
            throw IllegalStateException("Authentication failed ($status)")
        }

        val expRaw = listOf("exp_date", "exp_timestamp", "expire_date", "end_date", "expiration")
            .firstOrNull { key ->
                userInfo.has(key) && !userInfo.isNull(key) && userInfo.optString(key, "").trim().let {
                    it.isNotBlank() && !it.equals("null", true)
                }
            }?.let { userInfo.optString(it, "").trim() }.orEmpty()
        val expIsExplicitNull = userInfo.has("exp_date") && (userInfo.isNull("exp_date") ||
            userInfo.optString("exp_date", "").trim().equals("null", true))
        val expTimestamp = expRaw.toLongOrNull()
        val expDateStr = when {
            expTimestamp != null && expTimestamp > 100_000_000L -> {
                val millis = if (expTimestamp > 99_999_999_999L) expTimestamp else expTimestamp * 1000L
                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
            }
            expRaw.equals("unlimited", true) || expRaw.equals("lifetime", true) -> "Unlimited"
            expRaw.isNotBlank() && expRaw != "0" && !expRaw.startsWith("0000-00-00") -> expRaw
            expIsExplicitNull -> "Unlimited"
            else -> ""
        }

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
            else -> "ts"
        }
        preferredLiveExtByPortal[portal.id] = liveExt

        val accountInfo = XtreamAccountInfo(
            status = status,
            expiryDate = expDateStr,
            maxConnections = userInfo.optString("max_connections", "").takeUnless { it == "null" }.orEmpty(),
            activeConnections = userInfo.optString("active_cons", "").takeUnless { it == "null" }.orEmpty(),
            preferredLiveExt = liveExt,
        )

        // PHASE 1: Fetch ALL 3 category lists IN PARALLEL and publish IMMEDIATELY (~0.5–1.5s)
        val (liveCatPair, vodCatPair, seriesCatPair) = coroutineScope {
            val liveCatDef = async {
                runCatching {
                    getBody(apiUrl(creds, "get_live_categories"), userAgent, client = probeClient)
                }.map { parseXtreamCategories(it, portal.id, ContentType.LIVE, "General") }
                    .getOrDefault(linkedMapOf<String, String>() to emptyList())
            }
            val vodCatDef = async {
                runCatching {
                    getBody(apiUrl(creds, "get_vod_categories"), userAgent, client = probeClient)
                }.map { parseXtreamCategories(it, portal.id, ContentType.MOVIE, "Movies") }
                    .getOrDefault(linkedMapOf<String, String>() to emptyList())
            }
            val seriesCatDef = async {
                runCatching {
                    getBody(apiUrl(creds, "get_series_categories"), userAgent, client = probeClient)
                }.map { parseXtreamCategories(it, portal.id, ContentType.SERIES, "Series") }
                    .getOrDefault(linkedMapOf<String, String>() to emptyList())
            }
            Triple(liveCatDef.await(), vodCatDef.await(), seriesCatDef.await())
        }

        val liveCatNames = liveCatPair.first.toMutableMap()
        val vodCatNames = vodCatPair.first.toMutableMap()
        val seriesCatNames = seriesCatPair.first.toMutableMap()
        val allCategories = (liveCatPair.second + vodCatPair.second + seriesCatPair.second).toMutableList()

        onAccountAndCategoriesReady(accountInfo, creds.serverUrl, allCategories.toList())

        // PHASE 2: Fetch Live, Movies, and Series streams IN PARALLEL and commit each section as it finishes
        suspend fun fetchPerCategoryFallback(
            catIds: List<String>,
            action: String,
        ): List<JSONArray> = coroutineScope {
            val semaphore = Semaphore(4)
            catIds.map { catId ->
                async {
                    semaphore.withPermit {
                        runCatching {
                            val enc = URLEncoder.encode(catId, "UTF-8")
                            JSONArray(getBody(apiUrl(creds, action, "&category_id=$enc"), userAgent))
                        }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }

        val (liveRes, vodRes, seriesRes) = coroutineScope {
            val liveJob = async {
                val sectionStreams = mutableListOf<StreamItemEntity>()
                val extraCats = mutableListOf<CategoryEntity>()
                val added = mutableSetOf<String>()
                runCatching {
                    parseXtreamLiveArray(
                        JSONArray(getBody(apiUrl(creds, "get_live_streams"), userAgent)),
                        portal.id, creds, liveExt, liveCatNames, favoriteLiveIds, added, sectionStreams, extraCats,
                    )
                }
                if (added.isEmpty() && liveCatNames.isNotEmpty()) {
                    fetchPerCategoryFallback(liveCatNames.keys.toList(), "get_live_streams").forEach { arr ->
                        parseXtreamLiveArray(arr, portal.id, creds, liveExt, liveCatNames, favoriteLiveIds, added, sectionStreams, extraCats)
                    }
                }
                onStreamsSectionReady(ContentType.LIVE, sectionStreams, extraCats)
                sectionStreams to extraCats
            }

            val vodJob = async {
                val sectionStreams = mutableListOf<StreamItemEntity>()
                val extraCats = mutableListOf<CategoryEntity>()
                val added = mutableSetOf<String>()
                runCatching {
                    parseXtreamVodArray(
                        JSONArray(getBody(apiUrl(creds, "get_vod_streams"), userAgent)),
                        portal.id, creds, vodCatNames, favoriteMovieIds, added, sectionStreams, extraCats,
                    )
                }
                if (added.isEmpty() && vodCatNames.isNotEmpty()) {
                    fetchPerCategoryFallback(vodCatNames.keys.toList(), "get_vod_streams").forEach { arr ->
                        parseXtreamVodArray(arr, portal.id, creds, vodCatNames, favoriteMovieIds, added, sectionStreams, extraCats)
                    }
                }
                onStreamsSectionReady(ContentType.MOVIE, sectionStreams, extraCats)
                sectionStreams to extraCats
            }

            val seriesJob = async {
                val sectionStreams = mutableListOf<StreamItemEntity>()
                val extraCats = mutableListOf<CategoryEntity>()
                val added = mutableSetOf<String>()
                runCatching {
                    parseXtreamSeriesArray(
                        JSONArray(getBody(apiUrl(creds, "get_series"), userAgent)),
                        portal.id, seriesCatNames, favoriteSeriesIds, added, sectionStreams, extraCats,
                    )
                }
                if (added.isEmpty() && seriesCatNames.isNotEmpty()) {
                    fetchPerCategoryFallback(seriesCatNames.keys.toList(), "get_series").forEach { arr ->
                        parseXtreamSeriesArray(arr, portal.id, seriesCatNames, favoriteSeriesIds, added, sectionStreams, extraCats)
                    }
                }
                onStreamsSectionReady(ContentType.SERIES, sectionStreams, extraCats)
                sectionStreams to extraCats
            }

            Triple(liveJob.await(), vodJob.await(), seriesJob.await())
        }

        allCategories += liveRes.second
        allCategories += vodRes.second
        allCategories += seriesRes.second
        val allStreams = liveRes.first + vodRes.first + seriesRes.first

        return XtreamSyncResult(
            accountInfo = accountInfo,
            categories = allCategories,
            streams = allStreams,
            resolvedServerUrl = creds.serverUrl,
        )
    }

    private suspend fun trySyncViaGetPhp(
        creds: ParsedXtreamLink,
        portalId: Long,
        userAgent: String,
        favoriteLiveIds: Set<String>,
        favoriteMovieIds: Set<String>,
        favoriteSeriesIds: Set<String>,
    ): XtreamSyncResult? = withContext(Dispatchers.IO) {
        val u = URLEncoder.encode(creds.username, "UTF-8")
        val p = URLEncoder.encode(creds.password, "UTF-8")
        val url = "${creds.serverUrl}/get.php?username=$u&password=$p&type=m3u_plus&output=ts"
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", buildUserAgents(userAgent).first())
                .header("Accept", "*/*")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.isEmpty()) return@use null
                val parsed = M3uParser.parse(
                    portalId = portalId,
                    inputStream = ByteArrayInputStream(bytes),
                    favoriteLiveIds = favoriteLiveIds,
                    favoriteMovieIds = favoriteMovieIds,
                    favoriteSeriesIds = favoriteSeriesIds,
                )
                if (parsed.streams.isEmpty()) return@use null
                XtreamSyncResult(
                    accountInfo = XtreamAccountInfo(
                        status = "Active",
                        expiryDate = "",
                        maxConnections = "",
                        activeConnections = "",
                    ),
                    categories = parsed.categories,
                    streams = parsed.streams,
                    resolvedServerUrl = creds.serverUrl,
                )
            }
        }.getOrNull()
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
                        streamUrl = "${creds.serverUrl}/series/${encodePathSegment(creds.username)}/${encodePathSegment(creds.password)}/$epId.$ext",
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
        return "${creds.serverUrl}/timeshift/${encodePathSegment(creds.username)}/${encodePathSegment(creds.password)}/$dur/$startStr/$streamId.m3u8"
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
