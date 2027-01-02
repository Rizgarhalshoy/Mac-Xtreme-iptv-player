package com.example.data.remote

import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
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
    val streams: List<StreamItemEntity> = emptyList(),
    val resolvedServerUrl: String = "",
    val liveCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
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
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val syncClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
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
        var hitCloudflare = false
        for (ua in uaCandidates) {
            try {
                val reqBuilder = Request.Builder()
                    .url(effectiveUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "application/json, text/plain, */*")
                if (hasClearanceOnUrl && !verifiedUa.isNullOrBlank() && ua == verifiedUa) {
                    CloudflareWebViewBridge.buildSecChUa(ua).forEach { (hk, hv) ->
                        reqBuilder.header(hk, hv)
                    }
                    reqBuilder.header("Accept-Language", "en-US,en;q=0.9")
                }
                val text = client.newCall(reqBuilder.build()).execute().use { resp ->
                    val isCfChallenge = StalkerCookieJar.isCloudflareChallengeResponse(
                        code = resp.code,
                        serverHeader = resp.header("Server"),
                        cfRayHeader = resp.header("CF-RAY"),
                        cfMitigatedHeader = resp.header("cf-mitigated"),
                    )
                    val bodyText = resp.body?.string().orEmpty().removePrefix("\uFEFF").trim()
                    val isCfBody = StalkerCookieJar.isCloudflareChallengeHtml(bodyText)
                    if (isCfChallenge || isCfBody) {
                        hitCloudflare = true
                        jar?.markCloudflareHost(effectiveUrl)
                    }
                    if (!resp.isSuccessful) {
                        val prefix = if (isCfChallenge || isCfBody) "Cloudflare HTTP ${resp.code}" else "HTTP ${resp.code}"
                        throw IOException(prefix)
                    }
                    bodyText
                }
                if (text.isNotEmpty() && !looksLikeHtml(text)) {
                    return@withContext text
                }
                if (StalkerCookieJar.isCloudflareChallengeHtml(text)) {
                    hitCloudflare = true
                    jar?.markCloudflareHost(effectiveUrl)
                }
                lastError = IllegalStateException(
                    if (hitCloudflare) {
                        "Server blocked by Cloudflare protection"
                    } else if (text.isEmpty()) {
                        "Empty response from server"
                    } else {
                        "Server returned HTML instead of API JSON"
                    }
                )
                if (hitCloudflare) break
            } catch (e: UnknownHostException) {
                throw e
            } catch (e: SSLException) {
                throw e
            } catch (e: ConnectException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                val msg = e.message.orEmpty()
                if (msg.startsWith("HTTP 429")) throw e
                if (msg.startsWith("Cloudflare HTTP 403") || msg.startsWith("Cloudflare HTTP 503")) {
                    hitCloudflare = true
                    break
                }
                val retryable = msg.startsWith("HTTP 401") ||
                    msg.startsWith("HTTP 403") ||
                    msg.startsWith("HTTP 406")
                if (!retryable) {
                    throw e
                }
            }
        }
        // Fallback through real Chromium WebView session to bypass strong Cloudflare JA3/JA4 TLS blocks!
        if (hitCloudflare) {
            val wv = CloudflareWebViewBridge.fetchText(
                url = effectiveUrl,
                accept = "application/json, text/plain, */*",
                timeoutMs = 22_000L,
                autoVerifyIfNeeded = true,
            )
            if (wv != null && wv.statusCode in 200..299 && !wv.isCloudflareChallenge) {
                val cleaned = wv.bodyText.removePrefix("\uFEFF").trim()
                if (cleaned.isNotEmpty() && !looksLikeHtml(cleaned)) {
                    return@withContext cleaned
                }
            }
        }
        throw (lastError ?: IllegalStateException("Connection error"))
    }

    private suspend fun streamParseXtreamEndpoint(
        url: String,
        userAgent: String,
        contentType: ContentType,
        portalId: Long,
        creds: ParsedXtreamLink,
        liveExt: String,
        catNames: MutableMap<String, String>,
        favoriteIds: Set<String>,
        addedIds: MutableSet<String>,
        onBatch: suspend (batch: List<StreamItemEntity>, extraCats: List<CategoryEntity>) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        val jar = okHttpClient.cookieJar as? StalkerCookieJar
        val effectiveUrl = if (url.startsWith("http://", true) && jar?.hasClearanceCookie(url) == true) {
            PortalUrlHelper.toggleHttpScheme(url) ?: url
        } else {
            url
        }
        val hasClearanceOnUrl = jar?.getCookieMapFor(effectiveUrl)?.keys?.any { it.equals("cf_clearance", true) } == true
        val verifiedUa = jar?.getVerifiedUserAgent(effectiveUrl)?.takeIf { hasClearanceOnUrl }
        val ua = verifiedUa ?: buildUserAgents(userAgent).first()
        val reqBuilder = Request.Builder()
            .url(effectiveUrl)
            .header("User-Agent", ua)
            .header("Accept", "application/json, text/plain, */*")
        if (hasClearanceOnUrl && !verifiedUa.isNullOrBlank()) {
            CloudflareWebViewBridge.buildSecChUa(verifiedUa).forEach { (hk, hv) ->
                reqBuilder.header(hk, hv)
            }
            reqBuilder.header("Accept-Language", "en-US,en;q=0.9")
        }

        val resp = syncClient.newCall(reqBuilder.build()).execute()
        resp.use { r ->
            val isCfHdr = StalkerCookieJar.isCloudflareChallengeResponse(
                code = r.code,
                serverHeader = r.header("Server"),
                cfRayHeader = r.header("CF-RAY"),
                cfMitigatedHeader = r.header("cf-mitigated"),
            )
            if (isCfHdr) jar?.markCloudflareHost(effectiveUrl)
            if (!r.isSuccessful) {
                throw IOException(if (isCfHdr) "Cloudflare HTTP ${r.code}" else "HTTP ${r.code}")
            }
            val body = r.body ?: throw IOException("Empty response from server")
            val bis = java.io.BufferedInputStream(body.byteStream(), 64 * 1024)
            bis.mark(512)
            val peekBuf = ByteArray(256)
            val peekLen = bis.read(peekBuf)
            if (peekLen <= 0) return@withContext 0
            val head = String(peekBuf, 0, peekLen, Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
            bis.reset()
            if (looksLikeHtml(head)) {
                val isCfBody = StalkerCookieJar.isCloudflareChallengeHtml(head)
                if (isCfBody) jar?.markCloudflareHost(effectiveUrl)
                throw IOException(if (isCfBody) "Cloudflare check required" else "Server returned HTML instead of API JSON")
            }
            val reader = JsonReader(java.io.InputStreamReader(bis, Charsets.UTF_8))
            reader.isLenient = true
            streamReadJsonArray(
                reader = reader,
                contentType = contentType,
                portalId = portalId,
                creds = creds,
                liveExt = liveExt,
                catNames = catNames,
                favoriteIds = favoriteIds,
                addedIds = addedIds,
                onBatch = onBatch,
            )
        }
    }

    private suspend fun streamReadJsonArray(
        reader: JsonReader,
        contentType: ContentType,
        portalId: Long,
        creds: ParsedXtreamLink,
        liveExt: String,
        catNames: MutableMap<String, String>,
        favoriteIds: Set<String>,
        addedIds: MutableSet<String>,
        onBatch: suspend (batch: List<StreamItemEntity>, extraCats: List<CategoryEntity>) -> Unit,
    ): Int {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) return 0
        val batch = ArrayList<StreamItemEntity>(2000)
        val extraCats = ArrayList<CategoryEntity>(64)
        var total = 0
        val encodedUser = encodePathSegment(creds.username)
        val encodedPass = encodePathSegment(creds.password)

        fun JsonReader.nextSafeString(): String = when (peek()) {
            JsonToken.NULL -> { nextNull(); "" }
            JsonToken.BOOLEAN -> nextBoolean().toString()
            JsonToken.NUMBER -> nextString()
            JsonToken.STRING -> nextString()
            else -> { skipValue(); "" }
        }

        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            var id = ""
            var name = ""
            var catId = "0"
            var catNameFromItem = ""
            var icon = ""
            var epgId = ""
            var num = 0
            var tvArchive = 0
            var tvArchiveDur = 0
            var ext = "mp4"
            var ratingStr = ""
            var rating5 = 0.0
            var addedLong = 0L
            var plot = ""
            var genre = ""
            var cast = ""
            var director = ""
            var releaseDate = ""

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "stream_id" -> if (contentType != ContentType.SERIES) id = reader.nextSafeString().trim() else reader.skipValue()
                    "series_id" -> if (contentType == ContentType.SERIES) id = reader.nextSafeString().trim() else reader.skipValue()
                    "name" -> name = reader.nextSafeString()
                    "category_id" -> catId = reader.nextSafeString().trim().ifBlank { "0" }
                    "category_name" -> catNameFromItem = reader.nextSafeString().takeUnless { it.equals("null", true) }.orEmpty()
                    "stream_icon" -> if (contentType != ContentType.SERIES) icon = reader.nextSafeString().takeUnless { it == "null" }.orEmpty() else reader.skipValue()
                    "cover" -> if (contentType == ContentType.SERIES) icon = reader.nextSafeString().takeUnless { it == "null" }.orEmpty() else reader.skipValue()
                    "epg_channel_id" -> epgId = reader.nextSafeString().takeUnless { it == "null" }.orEmpty()
                    "num" -> num = reader.nextSafeString().toIntOrNull() ?: 0
                    "tv_archive" -> tvArchive = reader.nextSafeString().toIntOrNull() ?: 0
                    "tv_archive_duration" -> tvArchiveDur = reader.nextSafeString().toIntOrNull() ?: 0
                    "container_extension" -> ext = reader.nextSafeString().takeUnless { it.isBlank() || it == "null" } ?: "mp4"
                    "rating" -> ratingStr = reader.nextSafeString()
                    "rating_5based" -> rating5 = reader.nextSafeString().toDoubleOrNull() ?: 0.0
                    "added", "last_modified" -> addedLong = reader.nextSafeString().toLongOrNull() ?: 0L
                    "plot" -> plot = reader.nextSafeString().takeUnless { it == "null" }.orEmpty()
                    "genre" -> genre = reader.nextSafeString().takeUnless { it == "null" }.orEmpty()
                    "cast" -> cast = reader.nextSafeString().takeUnless { it == "null" }.orEmpty()
                    "director" -> director = reader.nextSafeString().takeUnless { it == "null" }.orEmpty()
                    "releaseDate" -> releaseDate = reader.nextSafeString().takeUnless { it == "null" }.orEmpty().take(4)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            if (id.isBlank() || !addedIds.add(id)) continue
            val resolvedCatName = catNames[catId] ?: run {
                val defaultLabel = when (contentType) {
                    ContentType.LIVE -> if (catId == "0") "General" else "Live #$catId"
                    ContentType.MOVIE -> if (catId == "0") "Movies" else "Movies #$catId"
                    ContentType.SERIES -> if (catId == "0") "Series" else "Series #$catId"
                }
                val newName = catNameFromItem.ifBlank { defaultLabel }
                catNames[catId] = newName
                extraCats += CategoryEntity(
                    portalId = portalId,
                    remoteId = catId,
                    name = newName,
                    contentType = contentType,
                )
                newName
            }

            val item = when (contentType) {
                ContentType.LIVE -> StreamItemEntity(
                    portalId = portalId,
                    remoteId = id,
                    contentType = ContentType.LIVE,
                    title = name.ifBlank { "Channel" },
                    categoryId = catId,
                    categoryName = resolvedCatName,
                    logoUrl = icon,
                    streamUrl = "${creds.serverUrl}/live/$encodedUser/$encodedPass/$id.$liveExt",
                    epgChannelId = epgId.ifBlank { id },
                    channelNumber = if (num > 0) num else addedIds.size,
                    hasCatchup = tvArchive == 1,
                    catchupDays = tvArchiveDur,
                    isFavorite = id in favoriteIds,
                )
                ContentType.MOVIE -> StreamItemEntity(
                    portalId = portalId,
                    remoteId = id,
                    contentType = ContentType.MOVIE,
                    title = name.ifBlank { "Movie" },
                    categoryId = catId,
                    categoryName = resolvedCatName,
                    logoUrl = icon,
                    streamUrl = "${creds.serverUrl}/movie/$encodedUser/$encodedPass/$id.$ext",
                    containerExtension = ext,
                    rating = parseRating(ratingStr, rating5),
                    addedAt = addedLong,
                    isFavorite = id in favoriteIds,
                )
                ContentType.SERIES -> StreamItemEntity(
                    portalId = portalId,
                    remoteId = id,
                    contentType = ContentType.SERIES,
                    title = name.ifBlank { "Series" },
                    categoryId = catId,
                    categoryName = resolvedCatName,
                    logoUrl = icon,
                    plot = plot,
                    genre = genre,
                    cast = cast,
                    director = director,
                    year = releaseDate,
                    rating = parseRating(ratingStr, rating5),
                    addedAt = addedLong,
                    isFavorite = id in favoriteIds,
                )
            }
            batch += item
            total++
            if (batch.size >= 2000) {
                val catsCopy = if (extraCats.isNotEmpty()) extraCats.toList().also { extraCats.clear() } else emptyList()
                onBatch(batch.toList(), catsCopy)
                batch.clear()
            }
        }
        reader.endArray()
        if (batch.isNotEmpty() || extraCats.isNotEmpty()) {
            onBatch(batch.toList(), extraCats.toList())
        }
        return total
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
        onSectionBegin: suspend (type: ContentType) -> Unit = {},
        onSectionBatch: suspend (
            type: ContentType,
            batch: List<StreamItemEntity>,
            extraCategories: List<CategoryEntity>,
            runningCount: Int,
        ) -> Unit = { _, _, _, _ -> },
        onSectionFinish: suspend (type: ContentType, totalCount: Int) -> Unit = { _, _ -> },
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
                val msg = e.message.orEmpty()
                if (msg.contains("Cloudflare", true)) {
                    throw e
                }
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
                    val l = fallback.streams.filter { it.contentType == ContentType.LIVE }
                    val m = fallback.streams.filter { it.contentType == ContentType.MOVIE }
                    val s = fallback.streams.filter { it.contentType == ContentType.SERIES }
                    onStreamsSectionReady(ContentType.LIVE, l, emptyList())
                    onStreamsSectionReady(ContentType.MOVIE, m, emptyList())
                    onStreamsSectionReady(ContentType.SERIES, s, emptyList())
                    return fallback.copy(liveCount = l.size, movieCount = m.size, seriesCount = s.size)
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

        val isCfHost = (okHttpClient.cookieJar as? StalkerCookieJar)?.isCloudflareHost(creds.serverUrl) == true

        // PHASE 1: Fetch ALL 3 category lists (sequentially on Cloudflare hosts to avoid HTTP 429)
        val (liveCatPair, vodCatPair, seriesCatPair) = if (isCfHost) {
            val l = runCatching { getBody(apiUrl(creds, "get_live_categories"), userAgent, client = probeClient) }
                .map { parseXtreamCategories(it, portal.id, ContentType.LIVE, "General") }
                .getOrDefault(linkedMapOf<String, String>() to emptyList())
            val v = runCatching { getBody(apiUrl(creds, "get_vod_categories"), userAgent, client = probeClient) }
                .map { parseXtreamCategories(it, portal.id, ContentType.MOVIE, "Movies") }
                .getOrDefault(linkedMapOf<String, String>() to emptyList())
            val s = runCatching { getBody(apiUrl(creds, "get_series_categories"), userAgent, client = probeClient) }
                .map { parseXtreamCategories(it, portal.id, ContentType.SERIES, "Series") }
                .getOrDefault(linkedMapOf<String, String>() to emptyList())
            Triple(l, v, s)
        } else {
            coroutineScope {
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
        }

        val liveCatNames = java.util.concurrent.ConcurrentHashMap(liveCatPair.first)
        val vodCatNames = java.util.concurrent.ConcurrentHashMap(vodCatPair.first)
        val seriesCatNames = java.util.concurrent.ConcurrentHashMap(seriesCatPair.first)
        val allCategories = (liveCatPair.second + vodCatPair.second + seriesCatPair.second).toMutableList()

        onAccountAndCategoriesReady(accountInfo, creds.serverUrl, allCategories.toList())

        // PHASE 2: Stream-parse Live, Movies, and Series directly into Room in 2000-row batches!
        // Uses constant ~5MB RAM even for 50,000+ channels and 200,000+ movies/series.
        suspend fun syncSectionStreaming(
            type: ContentType,
            action: String,
            catNames: MutableMap<String, String>,
            favIds: Set<String>,
        ): Int {
            onSectionBegin(type)
            val added = mutableSetOf<String>()
            var runningCount = 0
            val batchCallback: suspend (List<StreamItemEntity>, List<CategoryEntity>) -> Unit = { batch, extra ->
                runningCount += batch.size
                allCategories += extra
                onSectionBatch(type, batch, extra, runningCount)
            }
            val streamedOk = runCatching {
                streamParseXtreamEndpoint(
                    url = apiUrl(creds, action),
                    userAgent = userAgent,
                    contentType = type,
                    portalId = portal.id,
                    creds = creds,
                    liveExt = liveExt,
                    catNames = catNames,
                    favoriteIds = favIds,
                    addedIds = added,
                    onBatch = batchCallback,
                )
            }.isSuccess

            if (!streamedOk && added.isEmpty()) {
                // WebView fallback for strong Cloudflare JA3/JA4 block on catalog endpoint
                runCatching {
                    val body = getBody(apiUrl(creds, action), userAgent, client = syncClient)
                    val reader = JsonReader(java.io.StringReader(body))
                    reader.isLenient = true
                    streamReadJsonArray(
                        reader = reader,
                        contentType = type,
                        portalId = portal.id,
                        creds = creds,
                        liveExt = liveExt,
                        catNames = catNames,
                        favoriteIds = favIds,
                        addedIds = added,
                        onBatch = batchCallback,
                    )
                }
            }
            // If giant bulk endpoint is disabled by provider, skip hammering 500+ categories on CF hosts
            // (loadCategoryOnDemand loads any tapped category instantly!).
            if (added.isEmpty() && catNames.isNotEmpty() && !isCfHost && catNames.size <= 120) {
                val semaphore = Semaphore(4)
                coroutineScope {
                    catNames.keys.toList().map { catId ->
                        async {
                            semaphore.withPermit {
                                runCatching {
                                    val enc = URLEncoder.encode(catId, "UTF-8")
                                    getBody(apiUrl(creds, action, "&category_id=$enc"), userAgent, client = probeClient)
                                }.getOrNull()
                            }
                        }
                    }.awaitAll().filterNotNull().forEach { body ->
                        runCatching {
                            val reader = JsonReader(java.io.StringReader(body))
                            reader.isLenient = true
                            streamReadJsonArray(
                                reader = reader,
                                contentType = type,
                                portalId = portal.id,
                                creds = creds,
                                liveExt = liveExt,
                                catNames = catNames,
                                favoriteIds = favIds,
                                addedIds = added,
                                onBatch = batchCallback,
                            )
                        }
                    }
                }
            }
            onSectionFinish(type, runningCount)
            return runningCount
        }

        // Run sequentially so huge 50k+ servers never spike RAM or trigger Cloudflare 429 rate-limits!
        val liveCount = syncSectionStreaming(ContentType.LIVE, "get_live_streams", liveCatNames, favoriteLiveIds)
        val movieCount = syncSectionStreaming(ContentType.MOVIE, "get_vod_streams", vodCatNames, favoriteMovieIds)
        val seriesCount = syncSectionStreaming(ContentType.SERIES, "get_series", seriesCatNames, favoriteSeriesIds)

        return XtreamSyncResult(
            accountInfo = accountInfo,
            categories = allCategories,
            streams = emptyList(),
            resolvedServerUrl = creds.serverUrl,
            liveCount = liveCount,
            movieCount = movieCount,
            seriesCount = seriesCount,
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
