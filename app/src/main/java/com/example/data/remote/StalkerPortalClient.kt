package com.example.data.remote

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
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class StalkerSyncResult(
    val status: String,
    val expiryDate: String,
    val workingEndpoint: String,
    val categories: List<CategoryEntity>,
    val streams: List<StreamItemEntity> = emptyList(),
    val liveCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
)

class StalkerPortalClient(private val okHttpClient: OkHttpClient) {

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
            lowerUrl.contains("/streaming/clients_live.php") ||
            lowerUrl.contains("/live/play/") ||
            lowerUrl.contains("play_token=") ||
            lowerUrl.contains("token=")
        val baseUrl = endpointCache[portal.id] ?: PortalUrlHelper.normalizeServerUrl(portal.serverUrl)
        val origin = PortalUrlHelper.extractOrigin(PortalUrlHelper.normalizeServerUrl(portal.serverUrl))
        val jar = okHttpClient.cookieJar as? StalkerCookieJar
        val targetUrl = streamUrl.ifBlank { baseUrl }
        val httpsTargetUrl = if (targetUrl.startsWith("http://", true)) {
            PortalUrlHelper.toggleHttpScheme(targetUrl) ?: targetUrl
        } else {
            targetUrl
        }
        val targetCookies = jar?.getCookieMapFor(targetUrl).orEmpty()
        val httpsCookies = if (httpsTargetUrl != targetUrl) jar?.getCookieMapFor(httpsTargetUrl).orEmpty() else targetCookies
        val hasClearanceForUrl = targetCookies.keys.any { it.equals("cf_clearance", true) }
        val hasClearanceForHttps = httpsCookies.keys.any { it.equals("cf_clearance", true) }
        val verifiedUa = jar?.getVerifiedUserAgent(targetUrl)
        val useVerifiedUa = (hasClearanceForUrl || (hasClearanceForHttps && jar?.isCloudflareHost(targetUrl) == true)) &&
            !verifiedUa.isNullOrBlank()
        if (isPlayPhpOrTokenized) {
            val cleanVerifiedUa = if ((hasClearanceForUrl || hasClearanceForHttps) && !verifiedUa.isNullOrBlank()) {
                CloudflareWebViewBridge.cleanWebViewUserAgent(verifiedUa)
            } else {
                ""
            }
            val streamUa = when {
                cleanVerifiedUa.isNotBlank() -> cleanVerifiedUa
                userAgent.isNotBlank() &&
                    !userAgent.contains("MAG200", ignoreCase = true) &&
                    !userAgent.contains("; wv)", ignoreCase = true) -> userAgent
                else -> "VLC/3.0.20 LibVLC/3.0.20"
            }
            return linkedMapOf(
                "User-Agent" to streamUa,
                "Accept" to "*/*",
                "Cookie" to buildCookieHeader(
                    portal,
                    encodeMac = true,
                    targetUrl = if (hasClearanceForHttps && !hasClearanceForUrl) httpsTargetUrl else targetUrl,
                ),
            )
        }
        val ua = if (useVerifiedUa) verifiedUa!! else userAgent.ifBlank {
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        }
        val cookieLookupUrl = if (hasClearanceForHttps && !hasClearanceForUrl) httpsTargetUrl else baseUrl
        val headers = linkedMapOf(
            "User-Agent" to ua,
            "X-User-Agent" to "Model: MAG254; Link: WiFi",
            "Cookie" to buildCookieHeader(portal, encodeMac = true, targetUrl = cookieLookupUrl),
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
        client: OkHttpClient = okHttpClient,
    ): String = withContext(Dispatchers.IO) {
        val sep = if (endpoint.contains('?')) '&' else '?'
        val flag = if (includeJsFlag && !query.contains("JsHttpRequest")) "&JsHttpRequest=1-xml" else ""
        val rawUrl = "$endpoint$sep$query$flag"
        val jar = okHttpClient.cookieJar as? StalkerCookieJar
        // When a host has a Secure cf_clearance cookie, upgrade http -> https (port 80->443) so OkHttp sends it!
        val upgradedUrl = if (rawUrl.startsWith("http://", true) &&
            jar?.hasClearanceCookie(rawUrl) == true
        ) {
            PortalUrlHelper.toggleHttpScheme(rawUrl) ?: rawUrl
        } else {
            rawUrl
        }
        val url = upgradedUrl
        val origin = PortalUrlHelper.extractOrigin(url) ?: PortalUrlHelper.extractOrigin(endpoint)
        val hasRealClearanceOnUrl = jar?.getCookieMapFor(url)?.keys?.any { it.equals("cf_clearance", true) } == true
        val verifiedUa = jar?.getVerifiedUserAgent(url)?.takeIf { hasRealClearanceOnUrl }
        val ua = verifiedUa ?: userAgent.ifBlank {
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("X-User-Agent", "Model: MAG254; Link: WiFi")
            .header("Accept", "*/*")
            .header("Cookie", buildCookieHeader(portal, encodeMac = encodeMacCookie, targetUrl = url))
        if (hasRealClearanceOnUrl && !verifiedUa.isNullOrBlank()) {
            CloudflareWebViewBridge.buildSecChUa(verifiedUa).forEach { (hk, hv) ->
                builder.header(hk, hv)
            }
            builder.header("Accept-Language", "en-US,en;q=0.9")
        }
        if (!origin.isNullOrBlank()) {
            builder.header("Referer", "$origin/c/")
        }
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        var hitCloudflareError: IOException? = null
        val okText = client.newCall(builder.build()).execute().use { resp ->
            val isCfChallenge = StalkerCookieJar.isCloudflareChallengeResponse(
                code = resp.code,
                serverHeader = resp.header("Server"),
                cfRayHeader = resp.header("CF-RAY"),
                cfMitigatedHeader = resp.header("cf-mitigated"),
            )
            val bodyText = resp.body?.string().orEmpty()
            val isCfChallengeBody = StalkerCookieJar.isCloudflareChallengeHtml(bodyText)
            if (isCfChallenge || isCfChallengeBody) {
                jar?.markCloudflareHost(url)
            }
            if (!resp.isSuccessful) {
                val snippet = bodyText
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(100)
                val suffix = if (snippet.isNotBlank() && !snippet.equals("null", true)) " ($snippet)" else ""
                val isCf = isCfChallenge || isCfChallengeBody
                val prefix = if (isCf) "Cloudflare HTTP ${resp.code}" else "HTTP ${resp.code}"
                val err = IOException("$prefix$suffix")
                if (isCf) {
                    hitCloudflareError = err
                    return@use null
                }
                throw err
            }
            if (isCfChallengeBody) {
                hitCloudflareError = IOException("Cloudflare check required on portal")
                return@use null
            }
            bodyText
        }
        if (okText != null) return@withContext okText

        // Strong Cloudflare JA3/JA4 fallback: execute the request directly inside Chromium WebView!
        val wvResult = CloudflareWebViewBridge.fetchText(
            url = url,
            referer = origin?.let { "$it/c/" },
            accept = "*/*",
            timeoutMs = 22_000L,
            autoVerifyIfNeeded = true,
        )
        if (wvResult != null && wvResult.statusCode in 200..299 && !wvResult.isCloudflareChallenge) {
            return@withContext wvResult.bodyText
        }
        throw (hitCloudflareError ?: IOException("Cloudflare check required on portal"))
    }

    /**
     * Streams Stalker get_all_channels directly from the socket via JsonReader in 2000-row batches
     * so huge 50,000+ channel portals (30MB–60MB JSON) sync cleanly without OOM crashes.
     */
    private suspend fun streamAllLiveChannels(
        endpoint: String,
        portal: PortalEntity,
        query: String,
        token: String,
        userAgent: String,
        genreMap: MutableMap<String, String>,
        favoriteLiveIds: Set<String>,
        added: MutableSet<String>,
        epOrigin: String?,
        onBatch: suspend (batch: List<StreamItemEntity>, extraCats: List<CategoryEntity>) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        val sep = if (endpoint.contains('?')) '&' else '?'
        val rawUrl = "$endpoint$sep$query&JsHttpRequest=1-xml"
        val jar = okHttpClient.cookieJar as? StalkerCookieJar
        val url = if (rawUrl.startsWith("http://", true) && jar?.hasClearanceCookie(rawUrl) == true) {
            PortalUrlHelper.toggleHttpScheme(rawUrl) ?: rawUrl
        } else rawUrl
        val origin = PortalUrlHelper.extractOrigin(url) ?: PortalUrlHelper.extractOrigin(endpoint)
        val hasClearanceOnUrl = jar?.getCookieMapFor(url)?.keys?.any { it.equals("cf_clearance", true) } == true
        val verifiedUa = jar?.getVerifiedUserAgent(url)?.takeIf { hasClearanceOnUrl }
        val ua = verifiedUa ?: userAgent.ifBlank {
            "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("X-User-Agent", "Model: MAG254; Link: WiFi")
            .header("Accept", "*/*")
            .header("Cookie", buildCookieHeader(portal, encodeMac = true, targetUrl = url))
            .header("Authorization", "Bearer $token")
        if (hasClearanceOnUrl && !verifiedUa.isNullOrBlank()) {
            CloudflareWebViewBridge.buildSecChUa(verifiedUa).forEach { (hk, hv) -> builder.header(hk, hv) }
            builder.header("Accept-Language", "en-US,en;q=0.9")
        }
        if (!origin.isNullOrBlank()) builder.header("Referer", "$origin/c/")

        syncClient.newCall(builder.build()).execute().use { resp ->
            val isCfHdr = StalkerCookieJar.isCloudflareChallengeResponse(
                code = resp.code,
                serverHeader = resp.header("Server"),
                cfRayHeader = resp.header("CF-RAY"),
                cfMitigatedHeader = resp.header("cf-mitigated"),
            )
            if (isCfHdr) jar?.markCloudflareHost(url)
            if (!resp.isSuccessful) {
                throw IOException(if (isCfHdr) "Cloudflare HTTP ${resp.code}" else "HTTP ${resp.code}")
            }
            val body = resp.body ?: return@withContext 0
            val bis = java.io.BufferedInputStream(body.byteStream(), 64 * 1024)
            bis.mark(512)
            val peek = ByteArray(256)
            val peekLen = bis.read(peek)
            if (peekLen <= 0) return@withContext 0
            val head = String(peek, 0, peekLen, Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
            bis.reset()
            if (StalkerCookieJar.isCloudflareChallengeHtml(head)) {
                jar?.markCloudflareHost(url)
                throw IOException("Cloudflare check required on portal")
            }
            val reader = JsonReader(java.io.InputStreamReader(bis, Charsets.UTF_8))
            reader.isLenient = true

            fun JsonReader.nextSafeString(): String = when (peek()) {
                JsonToken.NULL -> { nextNull(); "" }
                JsonToken.BOOLEAN -> nextBoolean().toString()
                JsonToken.NUMBER -> nextString()
                JsonToken.STRING -> nextString()
                else -> { skipValue(); "" }
            }

            val batch = ArrayList<StreamItemEntity>(2000)
            val extraCats = ArrayList<CategoryEntity>(64)
            var count = 0

            suspend fun readChannelArray() {
                if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                    reader.skipValue()
                    return
                }
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var id = ""
                    var name = ""
                    var genreId = "0"
                    var cmd = ""
                    var logo = ""
                    var xmltvId = ""
                    var num = 0
                    var archive = 0
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "id" -> id = reader.nextSafeString().trim()
                            "name" -> name = reader.nextSafeString()
                            "tv_genre_id" -> genreId = reader.nextSafeString().trim().ifBlank { "0" }
                            "cmd" -> cmd = reader.nextSafeString()
                            "logo" -> logo = reader.nextSafeString()
                            "xmltv_id" -> xmltvId = reader.nextSafeString().takeUnless { it == "null" }.orEmpty()
                            "number" -> num = reader.nextSafeString().toIntOrNull() ?: 0
                            "enable_tv_archive" -> archive = reader.nextSafeString().toIntOrNull() ?: 0
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (id.isBlank() || !added.add(id)) continue
                    val resolvedGenre = genreMap[genreId] ?: run {
                        val newName = if (genreId == "0") "General" else "Live #$genreId"
                        genreMap[genreId] = newName
                        extraCats += CategoryEntity(
                            portalId = portal.id,
                            remoteId = genreId,
                            name = newName,
                            contentType = ContentType.LIVE,
                        )
                        newName
                    }
                    batch += StreamItemEntity(
                        portalId = portal.id,
                        remoteId = id,
                        contentType = ContentType.LIVE,
                        title = name.ifBlank { "Channel" },
                        categoryId = genreId,
                        categoryName = resolvedGenre,
                        logoUrl = resolveStalkerAssetUrl(logo, epOrigin),
                        cmd = cmd,
                        streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd, epOrigin),
                        epgChannelId = xmltvId.ifBlank { id },
                        channelNumber = if (num > 0) num else added.size,
                        hasCatchup = archive == 1,
                        isFavorite = id in favoriteLiveIds,
                    )
                    count++
                    if (batch.size >= 2000) {
                        val catsCopy = if (extraCats.isNotEmpty()) extraCats.toList().also { extraCats.clear() } else emptyList()
                        onBatch(batch.toList(), catsCopy)
                        batch.clear()
                    }
                }
                reader.endArray()
            }

            if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() == "js") {
                        when (reader.peek()) {
                            JsonToken.BEGIN_OBJECT -> {
                                reader.beginObject()
                                while (reader.hasNext()) {
                                    if (reader.nextName() == "data") readChannelArray() else reader.skipValue()
                                }
                                reader.endObject()
                            }
                            JsonToken.BEGIN_ARRAY -> readChannelArray()
                            else -> reader.skipValue()
                        }
                    } else {
                        reader.skipValue()
                    }
                }
                reader.endObject()
            }
            if (batch.isNotEmpty() || extraCats.isNotEmpty()) {
                onBatch(batch.toList(), extraCats.toList())
            }
            count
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
        val normalizedServer = PortalUrlHelper.normalizeServerUrl(portal.serverUrl)
        val toggledServer = PortalUrlHelper.toggleHttpScheme(normalizedServer)
        val jar = okHttpClient.cookieJar as? StalkerCookieJar
        val preferHttps = jar?.hasClearanceCookie(normalizedServer) == true &&
            normalizedServer.startsWith("http://", true) &&
            toggledServer?.startsWith("https://", true) == true
        val baseUrls = buildList {
            if (preferHttps && toggledServer != null) {
                add(toggledServer)
                add(normalizedServer)
            } else {
                add(normalizedServer)
                toggledServer?.let { add(it) }
            }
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
                            client = probeClient,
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
                        val msg = e.message.orEmpty()
                        // Fail immediately on genuine Cloudflare challenge or HTTP 429 so auto-verify runs instead of spamming endpoints!
                        if (msg.startsWith("Cloudflare HTTP 403", true) ||
                            msg.startsWith("Cloudflare HTTP 503", true) ||
                            msg.startsWith("HTTP 429", true) ||
                            msg.contains("blocked by Cloudflare", true)
                        ) {
                            throw e
                        }
                        // If 404, no need to retry other flags on the exact same path
                        if (msg.startsWith("HTTP 404")) {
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

    private fun parseStalkerCategories(
        rawBody: String,
        portalId: Long,
        contentType: ContentType,
        fallbackName: String,
    ): Pair<LinkedHashMap<String, String>, List<CategoryEntity>> {
        val map = linkedMapOf<String, String>()
        val list = mutableListOf<CategoryEntity>()
        val parsed = runCatching { parseJsonSafely(rawBody) }.getOrNull() ?: return map to list
        val arr = extractDataArray(parsed)
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").ifBlank { obj.optString("category_id") }.trim()
            val title = obj.optString("title")
                .ifBlank { obj.optString("name") }
                .ifBlank { obj.optString("category_name") }
                .ifBlank { obj.optString("alias") }
                .trim()
                .ifBlank { fallbackName }
            if (id.isNotBlank() && id != "*" && !map.containsKey(id)) {
                map[id] = title
                list += CategoryEntity(
                    portalId = portalId,
                    remoteId = id,
                    name = title,
                    contentType = contentType,
                )
            }
        }
        return map to list
    }

    suspend fun fetchCategoryStreams(
        portal: PortalEntity,
        contentType: ContentType,
        categoryId: String,
        categoryName: String,
        userAgent: String,
        favoriteIds: Set<String> = emptySet(),
        maxPages: Int = 10,
    ): List<StreamItemEntity> {
        val pair = runCatching {
            val ep = endpointCache[portal.id]
            val tok = tokenCache[portal.id]
            if (!ep.isNullOrBlank() && !tok.isNullOrBlank()) ep to tok else handshake(portal, userAgent)
        }.getOrNull() ?: return emptyList()
        val (endpoint, token) = pair
        ensureProfileInitialized(endpoint, portal, token, userAgent)
        val epOrigin = PortalUrlHelper.extractOrigin(endpoint)
        val isCfHost = (okHttpClient.cookieJar as? StalkerCookieJar)?.isCloudflareHost(endpoint) == true
        val encCat = URLEncoder.encode(categoryId, "UTF-8")
        val catMap = mutableMapOf(categoryId to categoryName.ifBlank { contentType.name })
        val added = mutableSetOf<String>()
        val out = mutableListOf<StreamItemEntity>()
        val extraCats = mutableListOf<CategoryEntity>()

        when (contentType) {
            ContentType.LIVE -> {
                fetchAllStalkerPages(
                    endpoint = endpoint,
                    portal = portal,
                    baseQuery = "type=itv&action=get_ordered_list&genre=$encCat&force_ch_link_check=&fav=0&sortby=number",
                    token = token,
                    userAgent = userAgent,
                    maxPages = maxPages,
                    isCfHost = isCfHost,
                ) { arr ->
                    val before = added.size
                    appendLiveChannels(arr, portal, catMap, favoriteIds, added, out, epOrigin, extraCats)
                    added.size - before
                }
            }
            ContentType.MOVIE -> {
                fetchAllStalkerPages(
                    endpoint = endpoint,
                    portal = portal,
                    baseQuery = "type=vod&action=get_ordered_list&category=$encCat&sortby=added",
                    token = token,
                    userAgent = userAgent,
                    maxPages = maxPages,
                    isCfHost = isCfHost,
                ) { arr ->
                    var addedCount = 0
                    for (i in 0 until arr.length()) {
                        val m = arr.optJSONObject(i) ?: continue
                        val id = m.optString("id")
                        if (id.isBlank() || !added.add(id)) continue
                        val cmd = m.optString("cmd", "")
                        val rawPoster = m.optString("screenshot_uri", "").ifBlank { m.optString("poster", "") }
                        out += StreamItemEntity(
                            portalId = portal.id,
                            remoteId = id,
                            contentType = ContentType.MOVIE,
                            title = m.optString("name", "Movie"),
                            categoryId = categoryId,
                            categoryName = categoryName.ifBlank { "Movies" },
                            logoUrl = resolveStalkerAssetUrl(rawPoster, epOrigin),
                            cmd = cmd,
                            streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd, epOrigin),
                            plot = m.optString("description", ""),
                            year = m.optString("year", ""),
                            genre = m.optString("genres_str", ""),
                            director = m.optString("director", ""),
                            cast = m.optString("actors", ""),
                            rating = m.optString("rating_imdb", "0").replace(',', '.').toFloatOrNull()?.coerceIn(0f, 10f) ?: 0f,
                            isFavorite = id in favoriteIds,
                        )
                        addedCount++
                    }
                    addedCount
                }
            }
            ContentType.SERIES -> {
                fetchAllStalkerPages(
                    endpoint = endpoint,
                    portal = portal,
                    baseQuery = "type=series&action=get_ordered_list&category=$encCat&sortby=added",
                    token = token,
                    userAgent = userAgent,
                    maxPages = maxPages,
                    isCfHost = isCfHost,
                ) { arr ->
                    var addedCount = 0
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        val id = s.optString("id")
                        if (id.isBlank() || !added.add(id)) continue
                        val cmd = s.optString("cmd", "")
                        val rawPoster = s.optString("screenshot_uri", "").ifBlank { s.optString("poster", "") }
                        out += StreamItemEntity(
                            portalId = portal.id,
                            remoteId = id,
                            contentType = ContentType.SERIES,
                            title = s.optString("name", "Series"),
                            categoryId = categoryId,
                            categoryName = categoryName.ifBlank { "Series" },
                            logoUrl = resolveStalkerAssetUrl(rawPoster, epOrigin),
                            cmd = cmd,
                            streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd, epOrigin),
                            plot = s.optString("description", ""),
                            year = s.optString("year", ""),
                            genre = s.optString("genres_str", ""),
                            director = s.optString("director", ""),
                            cast = s.optString("actors", ""),
                            rating = s.optString("rating_imdb", "0").replace(',', '.').toFloatOrNull()?.coerceIn(0f, 10f) ?: 0f,
                            isFavorite = id in favoriteIds,
                        )
                        addedCount++
                    }
                    addedCount
                }
            }
        }
        return out
    }

    suspend fun syncCatalog(
        portal: PortalEntity,
        userAgent: String,
        favoriteLiveIds: Set<String> = emptySet(),
        favoriteMovieIds: Set<String> = emptySet(),
        favoriteSeriesIds: Set<String> = emptySet(),
        onCategoriesReady: suspend (
            status: String,
            expiryDate: String,
            workingEndpoint: String,
            categories: List<CategoryEntity>,
        ) -> Unit = { _, _, _, _ -> },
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
    ): StalkerSyncResult {
        val (endpoint, token) = handshake(portal, userAgent)
        ensureProfileInitialized(endpoint, portal, token, userAgent)
        val epOrigin = PortalUrlHelper.extractOrigin(endpoint)
        val isCfHost = (okHttpClient.cookieJar as? StalkerCookieJar)?.isCloudflareHost(endpoint) == true

        var expiryDate = ""
        var status = "Active"

        val snParam = if (portal.deviceSn.isNotBlank()) "&sn=${URLEncoder.encode(portal.deviceSn, "UTF-8")}" else ""
        val devParam = if (portal.deviceId.isNotBlank()) "&device_id=${URLEncoder.encode(portal.deviceId, "UTF-8")}" else ""
        val macNorm = normalizedMac(portal.macAddress)
        val macParam = if (macNorm.isNotBlank()) "&mac=${URLEncoder.encode(macNorm, "UTF-8")}" else ""

        // PHASE 1: Fetch account info + ALL 3 server category lists
        suspend fun fetchAccountInfoPair(): Pair<String, String> {
            var localStatus = "Active"
            var localExpiry = ""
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
                        client = probeClient,
                    )
                }.getOrNull() ?: continue
                val root = runCatching { parseJsonSafely(body) }.getOrNull() ?: continue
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
                    if (obj.optInt("status", 0) == 1 && localStatus == "Active") {
                        localStatus = "Blocked"
                    }
                    if (localExpiry.isBlank()) {
                        localExpiry = extractExpiryFromJson(obj)
                    }
                }
                if (localExpiry.isNotBlank()) break
            }
            return localStatus to localExpiry
        }

        val (infoPair, liveCatsPair, vodCatsPair, seriesCatsPair) = if (isCfHost) {
            // Keep Cloudflare hosts sequential to avoid HTTP 429 rate-limit bans
            val info = fetchAccountInfoPair()
            val liveCRes = runCatching {
                executeRaw(endpoint, portal, "type=itv&action=get_genres", token, userAgent, client = probeClient)
            }
            liveCRes.exceptionOrNull()?.let { err ->
                if (err.message.orEmpty().contains("Cloudflare", true)) throw err
            }
            val liveC = liveCRes.map { parseStalkerCategories(it, portal.id, ContentType.LIVE, "General") }
                .getOrDefault(linkedMapOf<String, String>() to emptyList())
            val vodC = runCatching {
                executeRaw(endpoint, portal, "type=vod&action=get_categories", token, userAgent, client = probeClient)
            }.map { parseStalkerCategories(it, portal.id, ContentType.MOVIE, "Movies") }
                .getOrDefault(linkedMapOf<String, String>() to emptyList())
            val serC = runCatching {
                executeRaw(endpoint, portal, "type=series&action=get_categories", token, userAgent, client = probeClient)
            }.map { parseStalkerCategories(it, portal.id, ContentType.SERIES, "Series") }
                .getOrDefault(linkedMapOf<String, String>() to emptyList())
            Quad(info, liveC, vodC, serC)
        } else {
            coroutineScope {
                val infoDef = async { fetchAccountInfoPair() }
                val liveDef = async {
                    runCatching {
                        executeRaw(endpoint, portal, "type=itv&action=get_genres", token, userAgent, client = probeClient)
                    }
                }
                val vodDef = async {
                    runCatching {
                        executeRaw(endpoint, portal, "type=vod&action=get_categories", token, userAgent, client = probeClient)
                    }.map { parseStalkerCategories(it, portal.id, ContentType.MOVIE, "Movies") }
                        .getOrDefault(linkedMapOf<String, String>() to emptyList())
                }
                val serDef = async {
                    runCatching {
                        executeRaw(endpoint, portal, "type=series&action=get_categories", token, userAgent, client = probeClient)
                    }.map { parseStalkerCategories(it, portal.id, ContentType.SERIES, "Series") }
                        .getOrDefault(linkedMapOf<String, String>() to emptyList())
                }
                val liveCRes = liveDef.await()
                liveCRes.exceptionOrNull()?.let { err ->
                    if (err.message.orEmpty().contains("Cloudflare", true)) throw err
                }
                val liveC = liveCRes.map { parseStalkerCategories(it, portal.id, ContentType.LIVE, "General") }
                    .getOrDefault(linkedMapOf<String, String>() to emptyList())
                Quad(infoDef.await(), liveC, vodDef.await(), serDef.await())
            }
        }

        status = infoPair.first
        expiryDate = infoPair.second

        val genreMap = java.util.concurrent.ConcurrentHashMap(liveCatsPair.first)
        val vodCatMap = java.util.concurrent.ConcurrentHashMap(vodCatsPair.first)
        val seriesCatMap = java.util.concurrent.ConcurrentHashMap(seriesCatsPair.first)
        val allCategories = (liveCatsPair.second + vodCatsPair.second + seriesCatsPair.second).toMutableList()

        // Publish categories & expiry IMMEDIATELY to Room/UI
        onCategoriesReady(status, expiryDate, endpoint, allCategories.toList())

        // PHASE 2: Stream-parse Live channels in 2000-row batches directly into Room!
        onSectionBegin(ContentType.LIVE)
        var liveCount = 0
        val liveAdded = mutableSetOf<String>()
        for (q in listOf(
            "type=itv&action=get_all_channels",
            "type=itv&action=get_all_channels&force_ch_link_check=0",
        )) {
            val res = runCatching {
                streamAllLiveChannels(
                    endpoint = endpoint,
                    portal = portal,
                    query = q,
                    token = token,
                    userAgent = userAgent,
                    genreMap = genreMap,
                    favoriteLiveIds = favoriteLiveIds,
                    added = liveAdded,
                    epOrigin = epOrigin,
                    onBatch = { batch, extra ->
                        liveCount += batch.size
                        allCategories += extra
                        onSectionBatch(ContentType.LIVE, batch, extra, liveCount)
                    },
                )
            }
            res.exceptionOrNull()?.let { err ->
                if (err.message.orEmpty().contains("Cloudflare", true)) {
                    // Fallback through executeRaw (which routes through Chromium WebView bridge!)
                    val fallbackBody = runCatching { executeRaw(endpoint, portal, q, token, userAgent, client = syncClient) }.getOrNull()
                    if (!fallbackBody.isNullOrBlank()) {
                        val parsedArr = runCatching { extractDataArray(parseJsonSafely(fallbackBody)) }.getOrNull()
                        if (parsedArr != null && parsedArr.length() > 0) {
                            val chunk = mutableListOf<StreamItemEntity>()
                            val extra = mutableListOf<CategoryEntity>()
                            appendLiveChannels(parsedArr, portal, genreMap, favoriteLiveIds, liveAdded, chunk, epOrigin, extra)
                            if (chunk.isNotEmpty()) {
                                liveCount += chunk.size
                                allCategories += extra
                                onSectionBatch(ContentType.LIVE, chunk, extra, liveCount)
                            }
                        }
                    }
                }
            }
            if (liveAdded.isNotEmpty()) break
        }
        if (liveAdded.isEmpty()) {
            // On Cloudflare hosts with no get_all_channels, only pre-fetch first pages (avoid 1500+ requests/429 ban!)
            // Remaining categories load on demand instantly when tapped.
            val pageCap = if (isCfHost && genreMap.isNotEmpty()) 12 else 1500
            val chunk = mutableListOf<StreamItemEntity>()
            val extra = mutableListOf<CategoryEntity>()
            fetchAllStalkerPages(
                endpoint = endpoint,
                portal = portal,
                baseQuery = "type=itv&action=get_ordered_list&genre=*&force_ch_link_check=&fav=0&sortby=number",
                token = token,
                userAgent = userAgent,
                maxPages = pageCap,
                isCfHost = isCfHost,
            ) { arr ->
                val before = liveAdded.size
                appendLiveChannels(arr, portal, genreMap, favoriteLiveIds, liveAdded, chunk, epOrigin, extra)
                liveAdded.size - before
            }
            if (chunk.isNotEmpty() || extra.isNotEmpty()) {
                liveCount += chunk.size
                allCategories += extra
                onSectionBatch(ContentType.LIVE, chunk, extra, liveCount)
            }
        }
        if (liveAdded.isEmpty() && genreMap.isNotEmpty() && !isCfHost) {
            val chunk = mutableListOf<StreamItemEntity>()
            val extra = mutableListOf<CategoryEntity>()
            for (genreId in genreMap.keys.toList().take(30)) {
                val encGenre = URLEncoder.encode(genreId, "UTF-8")
                fetchAllStalkerPages(
                    endpoint = endpoint,
                    portal = portal,
                    baseQuery = "type=itv&action=get_ordered_list&genre=$encGenre&force_ch_link_check=&fav=0&sortby=number",
                    token = token,
                    userAgent = userAgent,
                    maxPages = 20,
                    isCfHost = isCfHost,
                ) { arr ->
                    val before = liveAdded.size
                    appendLiveChannels(arr, portal, genreMap, favoriteLiveIds, liveAdded, chunk, epOrigin, extra)
                    liveAdded.size - before
                }
            }
            if (chunk.isNotEmpty() || extra.isNotEmpty()) {
                liveCount += chunk.size
                allCategories += extra
                onSectionBatch(ContentType.LIVE, chunk, extra, liveCount)
            }
        }
        onSectionFinish(ContentType.LIVE, liveCount)

        // PHASE 3: Fetch VOD & Series (keep page caps disciplined on Cloudflare hosts; full browsing works via loadCategoryOnDemand!)
        suspend fun fetchVodSection(): Triple<List<StreamItemEntity>, List<StreamItemEntity>, Pair<List<CategoryEntity>, List<CategoryEntity>>> {
            val movieList = mutableListOf<StreamItemEntity>()
            val seriesFromVod = mutableListOf<StreamItemEntity>()
            val extraMovieCats = mutableListOf<CategoryEntity>()
            val extraSeriesCats = mutableListOf<CategoryEntity>()
            val movieAdded = mutableSetOf<String>()
            val seriesAdded = mutableSetOf<String>()

            fun appendVodArray(arr: JSONArray): Int {
                var addedCount = 0
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val id = m.optString("id").trim()
                    if (id.isBlank()) continue
                    val isSeriesItem = m.optInt("is_series", 0) == 1 ||
                        m.optString("is_series", "0") == "1" ||
                        m.optInt("series", 0) == 1
                    if (isSeriesItem) {
                        if (!seriesAdded.add(id)) continue
                    } else {
                        if (!movieAdded.add(id)) continue
                    }
                    val catId = m.optString("category_id", "0").trim().ifBlank { "0" }
                    val resolvedCatName = if (isSeriesItem) {
                        seriesCatMap[catId] ?: vodCatMap[catId] ?: run {
                            val newName = if (catId == "0") "Series" else "Series #$catId"
                            seriesCatMap[catId] = newName
                            extraSeriesCats += CategoryEntity(portalId = portal.id, remoteId = catId, name = newName, contentType = ContentType.SERIES)
                            newName
                        }
                    } else {
                        vodCatMap[catId] ?: run {
                            val newName = if (catId == "0") "Movies" else "Movies #$catId"
                            vodCatMap[catId] = newName
                            extraMovieCats += CategoryEntity(portalId = portal.id, remoteId = catId, name = newName, contentType = ContentType.MOVIE)
                            newName
                        }
                    }
                    val cmd = m.optString("cmd", "")
                    val rawPoster = m.optString("screenshot_uri", "").ifBlank { m.optString("poster", "") }
                    val entity = StreamItemEntity(
                        portalId = portal.id,
                        remoteId = id,
                        contentType = if (isSeriesItem) ContentType.SERIES else ContentType.MOVIE,
                        title = m.optString("name", if (isSeriesItem) "Series" else "Movie"),
                        categoryId = catId,
                        categoryName = resolvedCatName,
                        logoUrl = resolveStalkerAssetUrl(rawPoster, epOrigin),
                        cmd = cmd,
                        streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd, epOrigin),
                        plot = m.optString("description", ""),
                        year = m.optString("year", ""),
                        genre = m.optString("genres_str", ""),
                        director = m.optString("director", ""),
                        cast = m.optString("actors", ""),
                        rating = m.optString("rating_imdb", "0").replace(',', '.').toFloatOrNull()?.coerceIn(0f, 10f) ?: 0f,
                        isFavorite = if (isSeriesItem) id in favoriteSeriesIds else id in favoriteMovieIds,
                    )
                    if (isSeriesItem) seriesFromVod += entity else movieList += entity
                    addedCount++
                }
                return addedCount
            }

            val vodCap = if (isCfHost && vodCatMap.isNotEmpty()) 15 else 250
            fetchAllStalkerPages(
                endpoint = endpoint,
                portal = portal,
                baseQuery = "type=vod&action=get_ordered_list&category=*&sortby=added",
                token = token,
                userAgent = userAgent,
                maxPages = vodCap,
                isCfHost = isCfHost,
                onPage = ::appendVodArray,
            )
            if (movieAdded.isEmpty() && seriesAdded.isEmpty()) {
                fetchAllStalkerPages(
                    endpoint = endpoint,
                    portal = portal,
                    baseQuery = "type=vod&action=get_ordered_list&sortby=added",
                    token = token,
                    userAgent = userAgent,
                    maxPages = vodCap,
                    isCfHost = isCfHost,
                    onPage = ::appendVodArray,
                )
            }
            if (movieAdded.isEmpty() && vodCatMap.isNotEmpty() && !isCfHost) {
                for (catId in vodCatMap.keys.toList().take(20)) {
                    val encCat = URLEncoder.encode(catId, "UTF-8")
                    fetchAllStalkerPages(
                        endpoint = endpoint,
                        portal = portal,
                        baseQuery = "type=vod&action=get_ordered_list&category=$encCat&sortby=added",
                        token = token,
                        userAgent = userAgent,
                        maxPages = 20,
                        isCfHost = isCfHost,
                        onPage = ::appendVodArray,
                    )
                }
            }
            return Triple(movieList, seriesFromVod, extraMovieCats to extraSeriesCats)
        }

        suspend fun fetchDedicatedSeriesSection(): Pair<List<StreamItemEntity>, List<CategoryEntity>> {
            val seriesList = mutableListOf<StreamItemEntity>()
            val extraSeriesCats = mutableListOf<CategoryEntity>()
            val added = mutableSetOf<String>()

            fun appendSeriesArray(arr: JSONArray): Int {
                var addedCount = 0
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    val id = s.optString("id").trim()
                    if (id.isBlank() || !added.add(id)) continue
                    val catId = s.optString("category_id", "0").trim().ifBlank { "0" }
                    val resolvedCatName = seriesCatMap[catId] ?: run {
                        val newName = if (catId == "0") "Series" else "Series #$catId"
                        seriesCatMap[catId] = newName
                        extraSeriesCats += CategoryEntity(portalId = portal.id, remoteId = catId, name = newName, contentType = ContentType.SERIES)
                        newName
                    }
                    val cmd = s.optString("cmd", "")
                    val rawPoster = s.optString("screenshot_uri", "").ifBlank { s.optString("poster", "") }
                    seriesList += StreamItemEntity(
                        portalId = portal.id,
                        remoteId = id,
                        contentType = ContentType.SERIES,
                        title = s.optString("name", "Series"),
                        categoryId = catId,
                        categoryName = resolvedCatName,
                        logoUrl = resolveStalkerAssetUrl(rawPoster, epOrigin),
                        cmd = cmd,
                        streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd, epOrigin),
                        plot = s.optString("description", ""),
                        year = s.optString("year", ""),
                        genre = s.optString("genres_str", ""),
                        director = s.optString("director", ""),
                        cast = s.optString("actors", ""),
                        rating = s.optString("rating_imdb", "0").replace(',', '.').toFloatOrNull()?.coerceIn(0f, 10f) ?: 0f,
                        isFavorite = id in favoriteSeriesIds,
                    )
                    addedCount++
                }
                return addedCount
            }

            val seriesCap = if (isCfHost && seriesCatMap.isNotEmpty()) 12 else 200
            fetchAllStalkerPages(
                endpoint = endpoint,
                portal = portal,
                baseQuery = "type=series&action=get_ordered_list&category=*&sortby=added",
                token = token,
                userAgent = userAgent,
                maxPages = seriesCap,
                isCfHost = isCfHost,
                onPage = ::appendSeriesArray,
            )
            if (added.isEmpty()) {
                fetchAllStalkerPages(
                    endpoint = endpoint,
                    portal = portal,
                    baseQuery = "type=series&action=get_ordered_list&sortby=added",
                    token = token,
                    userAgent = userAgent,
                    maxPages = seriesCap,
                    isCfHost = isCfHost,
                    onPage = ::appendSeriesArray,
                )
            }
            if (added.isEmpty() && seriesCatMap.isNotEmpty() && !isCfHost) {
                for (catId in seriesCatMap.keys.toList().take(20)) {
                    val encCat = URLEncoder.encode(catId, "UTF-8")
                    fetchAllStalkerPages(
                        endpoint = endpoint,
                        portal = portal,
                        baseQuery = "type=series&action=get_ordered_list&category=$encCat&sortby=added",
                        token = token,
                        userAgent = userAgent,
                        maxPages = 15,
                        isCfHost = isCfHost,
                        onPage = ::appendSeriesArray,
                    )
                }
            }
            return seriesList to extraSeriesCats
        }

        val (vodResult, dedicatedSeriesResult) = if (isCfHost) {
            val v = fetchVodSection()
            onStreamsSectionReady(ContentType.MOVIE, v.first, v.third.first)
            val s = fetchDedicatedSeriesSection()
            v to s
        } else {
            coroutineScope {
                val vodDef = async {
                    val v = fetchVodSection()
                    onStreamsSectionReady(ContentType.MOVIE, v.first, v.third.first)
                    v
                }
                val serDef = async { fetchDedicatedSeriesSection() }
                vodDef.await() to serDef.await()
            }
        }

        val movieCount = vodResult.first.size
        val mergedSeries = buildList {
            val seen = mutableSetOf<String>()
            for (item in vodResult.second + dedicatedSeriesResult.first) {
                if (seen.add(item.remoteId)) add(item)
            }
        }
        val seriesCount = mergedSeries.size
        val mergedExtraSeriesCats = vodResult.third.second + dedicatedSeriesResult.second
        onStreamsSectionReady(ContentType.SERIES, mergedSeries, mergedExtraSeriesCats)

        allCategories += vodResult.third.first
        allCategories += mergedExtraSeriesCats

        return StalkerSyncResult(
            status = status,
            expiryDate = expiryDate,
            workingEndpoint = endpoint,
            categories = allCategories,
            streams = emptyList(),
            liveCount = liveCount,
            movieCount = movieCount,
            seriesCount = seriesCount,
        )
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private suspend fun fetchAllStalkerPages(
        endpoint: String,
        portal: PortalEntity,
        baseQuery: String,
        token: String,
        userAgent: String,
        maxPages: Int,
        isCfHost: Boolean,
        onPage: (JSONArray) -> Int,
    ) {
        // Fetch page 1 first to discover exact total_pages and fail fast on empty/429
        val hitRateLimit = java.util.concurrent.atomic.AtomicBoolean(false)
        val firstParsed = runCatching {
            val body = executeRaw(endpoint, portal, "$baseQuery&p=1", token, userAgent)
            parseJsonSafely(body)
        }.onFailure { err ->
            if (err.message?.startsWith("HTTP 429") == true) hitRateLimit.set(true)
        }.getOrNull()
        if (hitRateLimit.get() || firstParsed == null) return

        val firstArr = extractDataArray(firstParsed)
        if (firstArr.length() == 0) return
        val firstAdded = onPage(firstArr)
        if (firstAdded == 0) return

        var totalPages = maxPages
        var hasKnownTotal = false
        val jsObj = firstParsed.optJSONObject("js")
        if (jsObj != null) {
            val totalItems = jsObj.optString("total_items", "0").toIntOrNull() ?: 0
            val maxPerPage = jsObj.optString("max_page_items", "0").toIntOrNull() ?: 0
            if (totalItems > 0 && maxPerPage > 0) {
                totalPages = ((totalItems + maxPerPage - 1) / maxPerPage).coerceAtMost(maxPages)
                hasKnownTotal = true
            }
        }
        if (totalPages <= 1) return

        val batchSize = if (isCfHost || !hasKnownTotal) 1 else 4
        var consecutiveEmpty = 0
        var page = 2
        while (page <= totalPages) {
            val endPage = (page + batchSize - 1).coerceAtMost(totalPages)
            val batchResults = if (batchSize == 1) {
                val res = runCatching {
                    val body = executeRaw(endpoint, portal, "$baseQuery&p=$page", token, userAgent)
                    parseJsonSafely(body)
                }.onFailure { err ->
                    if (err.message?.startsWith("HTTP 429") == true) hitRateLimit.set(true)
                }.getOrNull()
                listOf(res)
            } else {
                coroutineScope {
                    (page..endPage).map { p ->
                        async {
                            runCatching {
                                val body = executeRaw(endpoint, portal, "$baseQuery&p=$p", token, userAgent)
                                parseJsonSafely(body)
                            }.onFailure { err ->
                                if (err.message?.startsWith("HTTP 429") == true) hitRateLimit.set(true)
                            }.getOrNull()
                        }
                    }.awaitAll()
                }
            }
            if (hitRateLimit.get()) break

            var stopLoop = false
            for (parsed in batchResults) {
                if (parsed == null) {
                    stopLoop = true
                    break
                }
                val arr = extractDataArray(parsed)
                if (arr.length() == 0) {
                    stopLoop = true
                    break
                }
                val added = onPage(arr)
                if (added == 0) {
                    consecutiveEmpty++
                    if (consecutiveEmpty >= 2) {
                        stopLoop = true
                        break
                    }
                } else {
                    consecutiveEmpty = 0
                }
            }
            if (stopLoop) break
            page = endPage + 1
            if (isCfHost && page <= totalPages) {
                kotlinx.coroutines.delay(50L)
            }
        }
    }

    private fun resolveStalkerAssetUrl(raw: String, origin: String?): String {
        val cleaned = raw.trim().takeUnless { it.isBlank() || it.equals("null", true) } ?: return ""
        return if (cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true)) {
            cleaned
        } else {
            PortalUrlHelper.cleanStalkerCmdUrl(cleaned, origin)
        }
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
        genreMap: MutableMap<String, String>,
        favoriteLiveIds: Set<String>,
        added: MutableSet<String>,
        out: MutableList<StreamItemEntity>,
        epOrigin: String? = null,
        extraCats: MutableList<CategoryEntity>? = null,
    ) {
        for (i in 0 until dataArr.length()) {
            val ch = dataArr.optJSONObject(i) ?: continue
            val id = ch.optString("id").trim()
            if (id.isBlank() || !added.add(id)) continue
            val genreId = ch.optString("tv_genre_id", "0").trim().ifBlank { "0" }
            val resolvedGenreName = genreMap[genreId] ?: run {
                val newName = if (genreId == "0") "General" else "Live #$genreId"
                genreMap[genreId] = newName
                extraCats?.add(
                    CategoryEntity(
                        portalId = portal.id,
                        remoteId = genreId,
                        name = newName,
                        contentType = ContentType.LIVE,
                    )
                )
                newName
            }
            val cmd = ch.optString("cmd", "")
            val rawLogo = ch.optString("logo", "")
            out += StreamItemEntity(
                portalId = portal.id,
                remoteId = id,
                contentType = ContentType.LIVE,
                title = ch.optString("name", "Channel"),
                categoryId = genreId,
                categoryName = resolvedGenreName,
                logoUrl = resolveStalkerAssetUrl(rawLogo, epOrigin),
                cmd = cmd,
                streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd, epOrigin),
                epgChannelId = ch.optString("xmltv_id", "").takeUnless { it == "null" }.orEmpty().ifBlank { id },
                channelNumber = ch.optString("number").toIntOrNull() ?: added.size,
                hasCatchup = ch.optInt("enable_tv_archive", 0) == 1,
                isFavorite = id in favoriteLiveIds,
            )
        }
    }

    suspend fun fetchSeriesInfo(
        portal: PortalEntity,
        seriesId: String,
        fallbackCmd: String,
        userAgent: String,
    ): VodDetailInfo {
        val (endpoint, token) = runCatching {
            val ep = endpointCache[portal.id]
            val tok = tokenCache[portal.id]
            if (!ep.isNullOrBlank() && !tok.isNullOrBlank()) ep to tok else handshake(portal, userAgent)
        }.getOrElse {
            return VodDetailInfo(plot = "", genre = "", cast = "", director = "", duration = "", year = "", rating = 0f, backdropUrl = "")
        }
        ensureProfileInitialized(endpoint, portal, token, userAgent)
        val epOrigin = PortalUrlHelper.extractOrigin(endpoint)
        val encMovieId = URLEncoder.encode(seriesId, "UTF-8")
        val episodesMap = sortedMapOf<Int, MutableList<EpisodeItem>>()

        for (typeParam in listOf("series", "vod")) {
            val seasonsJson = runCatching {
                val body = executeRaw(endpoint, portal, "type=$typeParam&action=get_ordered_list&movie_id=$encMovieId&p=1&sortby=added", token, userAgent)
                parseJsonSafely(body)
            }.getOrNull() ?: continue
            val seasonsArr = extractDataArray(seasonsJson)
            if (seasonsArr.length() == 0) continue

            for (i in 0 until seasonsArr.length()) {
                val item = seasonsArr.optJSONObject(i) ?: continue
                val isSeason = item.optInt("is_season", 0) == 1 ||
                    item.optString("is_season", "0") == "1" ||
                    item.has("series") && item.optJSONArray("series") != null
                if (isSeason) {
                    val seasonId = item.optString("id")
                    val seasonNum = item.optString("season_number")
                        .toIntOrNull()
                        ?: Regex("""\d+""").find(item.optString("name", ""))?.value?.toIntOrNull()
                        ?: (i + 1)
                    val seasonCmd = item.optString("cmd", fallbackCmd)
                    val seriesNums = item.optJSONArray("series")
                    if (seriesNums != null && seriesNums.length() > 0) {
                        val list = episodesMap.getOrPut(seasonNum) { mutableListOf() }
                        for (j in 0 until seriesNums.length()) {
                            val epNum = seriesNums.optInt(j, j + 1)
                            list += EpisodeItem(
                                id = "${seasonId}_$epNum",
                                seasonNumber = seasonNum,
                                episodeNumber = epNum,
                                title = "Episode $epNum",
                                duration = "",
                                plot = "",
                                imageUrl = resolveStalkerAssetUrl(item.optString("screenshot_uri", ""), epOrigin),
                                streamUrl = "",
                                containerExtension = "ts",
                                cmd = seasonCmd,
                                seriesEpisodeNumber = epNum,
                            )
                        }
                    } else if (seasonId.isNotBlank()) {
                        val encSeason = URLEncoder.encode(seasonId, "UTF-8")
                        val epArr = runCatching {
                            val body = executeRaw(
                                endpoint,
                                portal,
                                "type=$typeParam&action=get_ordered_list&movie_id=$encMovieId&season_id=$encSeason&p=1&sortby=added",
                                token,
                                userAgent,
                            )
                            extractDataArray(parseJsonSafely(body))
                        }.getOrDefault(JSONArray())
                        val list = episodesMap.getOrPut(seasonNum) { mutableListOf() }
                        for (j in 0 until epArr.length()) {
                            val ep = epArr.optJSONObject(j) ?: continue
                            val epId = ep.optString("id", "${seasonId}_${j + 1}")
                            val epNum = ep.optString("series_number")
                                .toIntOrNull()
                                ?: Regex("""\d+""").find(ep.optString("name", ""))?.value?.toIntOrNull()
                                ?: (j + 1)
                            val epCmd = ep.optString("cmd", seasonCmd)
                            list += EpisodeItem(
                                id = epId,
                                seasonNumber = seasonNum,
                                episodeNumber = epNum,
                                title = ep.optString("name", "Episode $epNum"),
                                duration = ep.optString("time", ""),
                                plot = ep.optString("description", ""),
                                imageUrl = resolveStalkerAssetUrl(ep.optString("screenshot_uri", ""), epOrigin),
                                streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(epCmd, epOrigin),
                                containerExtension = "mp4",
                                cmd = epCmd,
                                seriesEpisodeNumber = epNum,
                            )
                        }
                    }
                } else {
                    val epId = item.optString("id", "ep_${i + 1}")
                    val epNum = item.optString("series_number").toIntOrNull() ?: (i + 1)
                    val epCmd = item.optString("cmd", fallbackCmd)
                    val list = episodesMap.getOrPut(1) { mutableListOf() }
                    list += EpisodeItem(
                        id = epId,
                        seasonNumber = 1,
                        episodeNumber = epNum,
                        title = item.optString("name", "Episode $epNum"),
                        duration = item.optString("time", ""),
                        plot = item.optString("description", ""),
                        imageUrl = resolveStalkerAssetUrl(item.optString("screenshot_uri", ""), epOrigin),
                        streamUrl = PortalUrlHelper.cleanStalkerCmdUrl(epCmd, epOrigin),
                        containerExtension = "mp4",
                        cmd = epCmd,
                        seriesEpisodeNumber = epNum,
                    )
                }
            }
            if (episodesMap.isNotEmpty()) break
        }

        return VodDetailInfo(
            plot = "",
            genre = "",
            cast = "",
            director = "",
            duration = "",
            year = "",
            rating = 0f,
            backdropUrl = "",
            episodesBySeason = episodesMap.mapValues { (_, list) -> list.sortedBy { it.episodeNumber } },
        )
    }

    suspend fun createLink(
        portal: PortalEntity,
        cmd: String,
        contentType: ContentType,
        userAgent: String,
        forceRefresh: Boolean = false,
        seriesEpisodeNumber: Int = 0,
    ): String {
        val origin = PortalUrlHelper.extractOrigin(PortalUrlHelper.normalizeServerUrl(portal.serverUrl))
        val fallbackUrl = PortalUrlHelper.cleanStalkerCmdUrl(cmd, origin)
        val typeParam = when (contentType) {
            ContentType.LIVE -> "itv"
            ContentType.MOVIE -> "vod"
            ContentType.SERIES -> "vod"
        }
        val seriesParam = if (seriesEpisodeNumber > 0) seriesEpisodeNumber.toString() else ""
        // Use %20 instead of + so strict Stalker/Ministra PHP panels parse "ffmpeg http://..." cleanly
        val encodedCmd = URLEncoder.encode(cmd.trim(), "UTF-8").replace("+", "%20")
        val queryVariants = buildList {
            add("type=$typeParam&action=create_link&cmd=$encodedCmd&series=$seriesParam&forced_storage=0&disable_ad=0&download=0")
            add("type=$typeParam&action=create_link&cmd=$encodedCmd&series=$seriesParam&forced_storage=0&disable_ad=0")
            if (contentType == ContentType.SERIES) {
                add("type=series&action=create_link&cmd=$encodedCmd&series=$seriesParam&forced_storage=0&disable_ad=0")
            }
            add("type=$typeParam&action=create_link&cmd=$encodedCmd&forced_storage=undefined&disable_ad=0")
            add("type=$typeParam&action=create_link&cmd=$encodedCmd")
            val cleanedOnly = PortalUrlHelper.cleanStalkerCmdUrl(cmd, origin)
            if (cleanedOnly != cmd.trim() && cleanedOnly.isNotBlank()) {
                val encClean = URLEncoder.encode(cleanedOnly, "UTF-8").replace("+", "%20")
                add("type=$typeParam&action=create_link&cmd=$encClean&series=$seriesParam&forced_storage=0&disable_ad=0&download=0")
            }
        }

        var cloudflareError: Throwable? = null
        suspend fun attemptWithPair(endpoint: String, token: String): String? {
            ensureProfileInitialized(endpoint, portal, token, userAgent)
            val epOrigin = PortalUrlHelper.extractOrigin(endpoint) ?: origin
            for (useJsFlag in listOf(true, false)) {
                for (query in queryVariants) {
                    var hitRateLimit = false
                    var hitAuthExpired = false
                    var hitCloudflare = false
                    val url = runCatching {
                        val body = executeRaw(
                            endpoint = endpoint,
                            portal = portal,
                            query = query,
                            token = token,
                            userAgent = userAgent,
                            includeJsFlag = useJsFlag,
                        )
                        val lowerBody = body.lowercase(Locale.US)
                        if (StalkerCookieJar.isCloudflareChallengeHtml(body)) {
                            throw IOException("Cloudflare check required on portal")
                        }
                        if (lowerBody.contains("authorization failed") || lowerBody.contains("access denied")) {
                            hitAuthExpired = true
                            return@runCatching null
                        }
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
                        val msg = err.message.orEmpty()
                        if (msg.startsWith("HTTP 429", true)) {
                            hitRateLimit = true
                        } else if (msg.startsWith("HTTP 401", true)) {
                            hitAuthExpired = true
                        } else if (msg.startsWith("Cloudflare HTTP 403", true) ||
                            msg.startsWith("Cloudflare HTTP 503", true) ||
                            msg.contains("Cloudflare check required", true) ||
                            msg.contains("blocked by Cloudflare", true)
                        ) {
                            hitCloudflare = true
                            cloudflareError = err
                        }
                    }.getOrNull()
                    if (!url.isNullOrBlank()) return url
                    if (hitRateLimit || hitAuthExpired || hitCloudflare) return null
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
            cloudflareError?.let { throw it }
            // Cached token may be expired — force a fresh handshake + get_profile!
            tokenCache.remove(portal.id)
            profiledTokens.remove(portal.id)
        }

        val freshPair = runCatching {
            handshake(portal, userAgent)
        }.getOrElse { err ->
            val msg = err.message.orEmpty()
            val isCfErr = msg.contains("Cloudflare", true)
            if (isCfErr) throw err
            if (isPlayableScheme(fallbackUrl)) return fallbackUrl
            throw err
        }

        attemptWithPair(freshPair.first, freshPair.second)?.let { return it }
        cloudflareError?.let { throw it }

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
