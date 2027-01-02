package com.example.data.remote

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe persistent CookieJar that preserves server session & Cloudflare cookies
 * (such as PHPSESSID, __cf_bm, cf_clearance, _cfuvid, and portal tokens) across
 * app restarts, WebView verification -> Stalker handshake -> get_profile -> create_link -> live streams.
 *
 * Also binds the exact WebView User-Agent per host/domain because Cloudflare validates
 * cf_clearance against the User-Agent that completed the browser check.
 */
class StalkerCookieJar : CookieJar {

    private val store = ConcurrentHashMap<String, MutableMap<String, Cookie>>()
    private val verifiedUserAgents = ConcurrentHashMap<String, String>()
    private val verifiedTimestamps = ConcurrentHashMap<String, Long>()
    private val cloudflareHosts = ConcurrentHashMap<String, Boolean>()
    private val cookieManagerSyncTimestamps = ConcurrentHashMap<String, Long>()
    private val clearanceInvalidatedAt = ConcurrentHashMap<String, Long>()

    @Volatile
    private var prefs: SharedPreferences? = null

    fun attachContext(context: Context) {
        if (prefs != null) return
        val appCtx = context.applicationContext
        val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        runCatching {
            CookieManager.getInstance().setAcceptCookie(true)
        }
        restoreFromPrefs(sp)
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val hostKey = url.host.lowercase(Locale.US)
        val baseDomain = registrableDomain(hostKey)
        val hostMap = store.getOrPut(hostKey) { ConcurrentHashMap() }
        val now = System.currentTimeMillis()
        var changed = false
        for (cookie in cookies) {
            val lowerName = cookie.name.lowercase(Locale.US)
            if (isCloudflareCookieName(lowerName)) {
                cloudflareHosts[hostKey] = true
                cloudflareHosts[baseDomain] = true
                changed = true
            }
            if (cookie.expiresAt < now || cookie.value.isEmpty() || cookie.value.equals("deleted", true)) {
                if (hostMap.remove(cookie.name) != null) changed = true
                if (lowerName == "cf_clearance") {
                    store[baseDomain]?.remove(cookie.name)
                }
            } else {
                hostMap[cookie.name] = cookie
                if (lowerName == "cf_clearance") {
                    clearanceInvalidatedAt.remove(hostKey)
                    clearanceInvalidatedAt.remove(baseDomain)
                }
                if (isCloudflareCookieName(lowerName) || lowerName == "phpsessid") {
                    val baseMap = store.getOrPut(baseDomain) { ConcurrentHashMap() }
                    baseMap[cookie.name] = cookie
                }
                changed = true
            }
        }
        if (changed) {
            mirrorCookiesToAndroidCookieManager(url, cookies)
            persistToPrefs()
        }
    }

    private fun mirrorCookiesToAndroidCookieManager(url: HttpUrl, cookies: List<Cookie>) {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            var shouldFlush = false
            val origin = "${url.scheme}://${url.host}"
            for (cookie in cookies) {
                val lowerName = cookie.name.lowercase(Locale.US)
                val isSessionOrCf = isCloudflareCookieName(lowerName) ||
                    lowerName == "phpsessid" ||
                    lowerName == "mac" ||
                    lowerName == "token"
                if (!isSessionOrCf) continue
                val setCookieLine = buildString {
                    append("${cookie.name}=${cookie.value}; Path=${cookie.path}")
                    if (cookie.domain.isNotBlank()) append("; Domain=${cookie.domain}")
                    if (cookie.secure) append("; Secure")
                    if (cookie.httpOnly) append("; HttpOnly")
                }
                cm.setCookie(origin, setCookieLine)
                shouldFlush = true
            }
            if (shouldFlush) {
                cm.flush()
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        syncFromAndroidCookieManager(url.toString())
        val now = System.currentTimeMillis()
        val matched = linkedMapOf<String, Cookie>()
        val reqHost = url.host.lowercase(Locale.US)
        for ((hostKey, hostMap) in store) {
            val hostMatch = reqHost == hostKey || reqHost.endsWith(".$hostKey")
            if (!hostMatch) continue
            val iterator = hostMap.entries.iterator()
            while (iterator.hasNext()) {
                val (name, cookie) = iterator.next()
                if (cookie.expiresAt < now) {
                    iterator.remove()
                } else if (cookie.matches(url)) {
                    matched[name] = cookie
                }
            }
        }
        return matched.values.toList()
    }

    /**
     * Imports raw "Cookie" header text from Android WebView's CookieManager for the given URL.
     * Cloudflare cookies (cf_clearance, __cf_bm, _cfuvid) and session IDs are scoped to the
     * registrable domain so sibling subdomains (e.g. portal.host -> edge.host) share them safely.
     */
    fun importCookieString(rawUrl: String, cookieHeader: String, userAgent: String? = null): Int {
        val httpUrl = rawUrl.toHttpUrlOrNull() ?: return 0
        val hostKey = httpUrl.host.lowercase(Locale.US)
        val baseDomain = registrableDomain(hostKey)
        val pairs = cookieHeader.split(';')
            .map { it.trim() }
            .filter { it.contains('=') }
        if (pairs.isEmpty()) return 0

        var imported = 0
        // Cloudflare cf_clearance typically expires sooner than 24h; track fresh TTL safely
        val defaultExpiresAt = System.currentTimeMillis() + 6L * 60L * 60L * 1000L
        val cfExpiresAt = System.currentTimeMillis() + 2L * 60L * 60L * 1000L
        val hostMap = store.getOrPut(hostKey) { ConcurrentHashMap() }
        val baseMap = if (baseDomain != hostKey) store.getOrPut(baseDomain) { ConcurrentHashMap() } else hostMap

        for (pair in pairs) {
            val idx = pair.indexOf('=')
            val name = pair.substring(0, idx).trim()
            val value = pair.substring(idx + 1).trim()
            if (name.isEmpty() || value.isEmpty()) continue
            val isCfCookie = isCloudflareCookieName(name)
            val isClearance = name.equals("cf_clearance", true)
            val existingSecure = hostMap[name]?.secure == true || baseMap[name]?.secure == true
            val shouldBeSecure = isCfCookie && (httpUrl.isHttps || existingSecure)
            val cookie = runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(if (isCfCookie || name.equals("PHPSESSID", true)) baseDomain else hostKey)
                    .path("/")
                    .expiresAt(if (isClearance) cfExpiresAt else defaultExpiresAt)
                    .apply { if (shouldBeSecure) secure() }
                    .build()
            }.getOrNull() ?: continue

            hostMap[name] = cookie
            if (isCfCookie || name.equals("PHPSESSID", true)) {
                baseMap[name] = cookie
            }
            if (isCfCookie) {
                cloudflareHosts[hostKey] = true
                cloudflareHosts[baseDomain] = true
            }
            if (isClearance) {
                clearanceInvalidatedAt.remove(hostKey)
                clearanceInvalidatedAt.remove(baseDomain)
            }
            imported++
        }

        if (imported > 0) {
            val now = System.currentTimeMillis()
            verifiedTimestamps[hostKey] = now
            verifiedTimestamps[baseDomain] = now
            if (!userAgent.isNullOrBlank()) {
                val cleanUa = CloudflareWebViewBridge.cleanWebViewUserAgent(userAgent)
                if (cleanUa.isNotBlank()) {
                    verifiedUserAgents[hostKey] = cleanUa
                    verifiedUserAgents[baseDomain] = cleanUa
                }
            }
            persistToPrefs()
        }
        return imported
    }

    /**
     * Lightly checks Android WebView's persistent CookieManager so cookies verified previously
     * or on a sibling subdomain of the same registrable domain are reused automatically.
     */
    private fun syncFromAndroidCookieManager(rawUrl: String) {
        val httpUrl = rawUrl.toHttpUrlOrNull() ?: return
        val hostKey = httpUrl.host.lowercase(Locale.US)
        val baseDomain = registrableDomain(hostKey)
        val now = System.currentTimeMillis()
        // Avoid re-importing a dead cf_clearance cookie right after we invalidated it
        val invalidatedTs = maxOf(
            clearanceInvalidatedAt[hostKey] ?: 0L,
            clearanceInvalidatedAt[baseDomain] ?: 0L,
        )
        if (now - invalidatedTs < 15_000L) return

        val lastSync = cookieManagerSyncTimestamps[hostKey] ?: 0L
        if (now - lastSync < 5_000L) return
        cookieManagerSyncTimestamps[hostKey] = now

        val urlsToCheck = buildList {
            add(rawUrl)
            if (!httpUrl.isHttps) add("https://$hostKey/")
            if (baseDomain != hostKey) {
                add("https://$baseDomain/")
            }
        }.distinct()

        val rawCookies = runCatching {
            val cm = CookieManager.getInstance()
            urlsToCheck.mapNotNull { u ->
                runCatching { cm.getCookie(u) }.getOrNull()?.takeIf { it.isNotBlank() }
            }.joinToString("; ")
        }.getOrNull().orEmpty()

        if (rawCookies.isBlank()) return
        val hostMap = store.getOrPut(hostKey) { ConcurrentHashMap() }
        val baseMap = if (baseDomain != hostKey) store.getOrPut(baseDomain) { ConcurrentHashMap() } else hostMap
        val expiresAt = now + 2L * 60L * 60L * 1000L
        var imported = false

        rawCookies.split(';').forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@forEach
            val name = pair.substring(0, idx).trim()
            val value = pair.substring(idx + 1).trim()
            if (name.isEmpty() || value.isEmpty()) return@forEach
            val isCfCookie = isCloudflareCookieName(name)
            // Keep existing fresh cookie unless missing or value changed
            val existing = hostMap[name]
            if (existing != null && existing.value == value && existing.expiresAt > now) return@forEach
            val cookie = runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(if (isCfCookie || name.equals("PHPSESSID", true)) baseDomain else hostKey)
                    .path("/")
                    .expiresAt(expiresAt)
                    .apply { if (isCfCookie && (httpUrl.isHttps || existing?.secure == true)) secure() }
                    .build()
            }.getOrNull() ?: return@forEach
            hostMap[name] = cookie
            if (isCfCookie || name.equals("PHPSESSID", true)) {
                baseMap[name] = cookie
            }
            if (isCfCookie) {
                cloudflareHosts[hostKey] = true
                cloudflareHosts[baseDomain] = true
            }
            imported = true
        }
        if (imported) {
            persistToPrefs()
        }
    }

    fun getCookieMapFor(rawUrl: String): Map<String, String> {
        val httpUrl = rawUrl.toHttpUrlOrNull() ?: return emptyMap()
        return loadForRequest(httpUrl).associate { it.name to it.value }
    }

    /**
     * Merges fresh cookies and matching verified WebView User-Agent from this jar into an
     * existing header map. If upgrading http -> https for a Cloudflare host, reads cookies
     * using the https URL so Secure cf_clearance cookies are included consistently.
     */
    fun applyFreshSessionToHeaders(rawUrl: String, baseHeaders: Map<String, String>): Map<String, String> {
        val httpUrl = rawUrl.toHttpUrlOrNull() ?: return baseHeaders
        val out = linkedMapOf<String, String>()
        val mergedCookies = linkedMapOf<String, String>()
        baseHeaders.forEach { (k, v) ->
            if (v.isBlank() || k.equals("Connection", true)) return@forEach
            if (k.equals("Cookie", true)) {
                v.split(';').forEach { part ->
                    val idx = part.indexOf('=')
                    if (idx > 0) {
                        val ck = part.substring(0, idx).trim()
                        val cv = part.substring(idx + 1).trim()
                        if (ck.isNotEmpty() && cv.isNotEmpty()) mergedCookies[ck] = cv
                    }
                }
            } else {
                out[k] = v
            }
        }
        val effectiveCookieUrl = if (!httpUrl.isHttps && hasClearanceCookie(rawUrl)) {
            PortalUrlHelper.toggleHttpScheme(rawUrl) ?: rawUrl
        } else {
            rawUrl
        }
        val jarCookies = getCookieMapFor(effectiveCookieUrl)
        jarCookies.forEach { (ck, cv) ->
            if (cv.isNotBlank()) mergedCookies[ck] = cv
        }
        if (mergedCookies.isNotEmpty()) {
            out["Cookie"] = mergedCookies.entries.joinToString("; ") { (ck, cv) -> "$ck=$cv" }
        }
        val lowerRaw = rawUrl.lowercase()
        val isPlayPhpMedia = lowerRaw.contains("/play/live.php") ||
            lowerRaw.contains("/play/movie.php") ||
            lowerRaw.contains("/play/series.php") ||
            lowerRaw.contains("/streaming/clients_live.php") ||
            lowerRaw.contains("play_token=")
        val hasClearanceInMerged = mergedCookies.keys.any { it.equals("cf_clearance", true) }
        if (!isPlayPhpMedia && hasClearanceCookie(rawUrl) && hasClearanceInMerged) {
            getVerifiedUserAgent(rawUrl)?.let { ua ->
                val cleanUa = CloudflareWebViewBridge.cleanWebViewUserAgent(ua)
                out["User-Agent"] = cleanUa
                CloudflareWebViewBridge.buildSecChUa(cleanUa).forEach { (k, v) ->
                    if (out.keys.none { it.equals(k, true) }) {
                        out[k] = v
                    }
                }
            }
        }
        return out
    }

    fun setVerifiedUserAgent(rawUrl: String, userAgent: String) {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return
        val cleanUa = CloudflareWebViewBridge.cleanWebViewUserAgent(userAgent)
        if (cleanUa.isEmpty()) return
        val baseDomain = registrableDomain(host)
        verifiedUserAgents[host] = cleanUa
        verifiedUserAgents[baseDomain] = cleanUa
        val now = System.currentTimeMillis()
        verifiedTimestamps[host] = now
        verifiedTimestamps[baseDomain] = now
        persistToPrefs()
    }

    fun getVerifiedUserAgent(rawUrl: String): String? {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return null
        val baseDomain = registrableDomain(host)
        return verifiedUserAgents[host] ?: verifiedUserAgents[baseDomain]
    }

    fun getClearanceValue(rawUrl: String): String? {
        val httpUrl = rawUrl.toHttpUrlOrNull() ?: return null
        syncFromAndroidCookieManager(rawUrl)
        if (!httpUrl.isHttps) {
            PortalUrlHelper.toggleHttpScheme(rawUrl)?.let { syncFromAndroidCookieManager(it) }
        }
        val host = httpUrl.host.lowercase(Locale.US)
        val baseDomain = registrableDomain(host)
        val now = System.currentTimeMillis()
        for (key in listOf(host, baseDomain)) {
            val map = store[key] ?: continue
            val found = map.values.firstOrNull { cookie ->
                cookie.expiresAt >= now && cookie.name.equals("cf_clearance", true)
            }
            if (found != null) return found.value
        }
        return null
    }

    fun hasClearanceCookie(rawUrl: String): Boolean = !getClearanceValue(rawUrl).isNullOrBlank()

    /**
     * Evicts a stale/rejected cf_clearance cookie for the host and registrable domain
     * (in both OkHttp jar and Android WebView CookieManager) so auto-verification obtains
     * a brand-new token instead of immediately re-using the expired one.
     */
    fun invalidateClearance(rawUrl: String) {
        val httpUrl = rawUrl.toHttpUrlOrNull() ?: return
        val host = httpUrl.host.lowercase(Locale.US)
        val baseDomain = registrableDomain(host)
        val now = System.currentTimeMillis()
        clearanceInvalidatedAt[host] = now
        clearanceInvalidatedAt[baseDomain] = now
        cookieManagerSyncTimestamps.remove(host)
        cookieManagerSyncTimestamps.remove(baseDomain)
        listOf(host, baseDomain).forEach { key ->
            val map = store[key]
            map?.keys?.toList()?.forEach { name ->
                if (name.equals("cf_clearance", true)) {
                    map.remove(name)
                }
            }
            verifiedTimestamps.remove(key)
        }
        runCatching {
            val cm = CookieManager.getInstance()
            val origins = listOf("https://$host", "http://$host", "https://$baseDomain", "http://$baseDomain").distinct()
            for (origin in origins) {
                cm.setCookie(origin, "cf_clearance=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
                cm.setCookie(origin, "cf_clearance=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Domain=.$baseDomain")
                cm.setCookie(origin, "cf_clearance=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure")
                cm.setCookie(origin, "cf_clearance=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Domain=.$baseDomain; Secure")
            }
            cm.flush()
        }
        persistToPrefs()
    }

    fun hasRecentVerification(rawUrl: String): Boolean {
        val age = getVerificationAgeMs(rawUrl) ?: return false
        return age < 6L * 60L * 60L * 1000L
    }

    fun getVerificationAgeMs(rawUrl: String): Long? {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return null
        val baseDomain = registrableDomain(host)
        val ts = verifiedTimestamps[host] ?: verifiedTimestamps[baseDomain] ?: return null
        return (System.currentTimeMillis() - ts).coerceAtLeast(0L)
    }

    fun markCloudflareHost(rawUrl: String) {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return
        val baseDomain = registrableDomain(host)
        val isNew = cloudflareHosts[host] != true || cloudflareHosts[baseDomain] != true
        cloudflareHosts[host] = true
        cloudflareHosts[baseDomain] = true
        if (isNew) persistToPrefs()
    }

    fun isCloudflareHost(rawUrl: String): Boolean {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return false
        return cloudflareHosts[host] == true || cloudflareHosts[registrableDomain(host)] == true
    }

    fun clearHost(rawUrl: String) {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return
        val baseDomain = registrableDomain(host)
        store.remove(host)
        verifiedUserAgents.remove(host)
        verifiedTimestamps.remove(host)
        cloudflareHosts.remove(host)
        clearanceInvalidatedAt.remove(host)
        if (baseDomain != host) {
            store.remove(baseDomain)
            verifiedUserAgents.remove(baseDomain)
            verifiedTimestamps.remove(baseDomain)
            cloudflareHosts.remove(baseDomain)
            clearanceInvalidatedAt.remove(baseDomain)
        }
        persistToPrefs()
    }

    private fun restoreFromPrefs(sp: SharedPreferences) {
        val now = System.currentTimeMillis()
        runCatching {
            val uaJson = sp.getString(KEY_UAS, null)
            if (!uaJson.isNullOrBlank()) {
                val obj = JSONObject(uaJson)
                obj.keys().forEach { k ->
                    val v = obj.optString(k)
                    if (v.isNotBlank()) verifiedUserAgents[k] = v
                }
            }
            val tsJson = sp.getString(KEY_TIMESTAMPS, null)
            if (!tsJson.isNullOrBlank()) {
                val obj = JSONObject(tsJson)
                obj.keys().forEach { k ->
                    val v = obj.optLong(k, 0L)
                    if (v > 0L && now - v < 24L * 60L * 60L * 1000L) {
                        verifiedTimestamps[k] = v
                    }
                }
            }
            val cfHostsJson = sp.getString(KEY_CF_HOSTS, null)
            if (!cfHostsJson.isNullOrBlank()) {
                val arr = JSONArray(cfHostsJson)
                for (i in 0 until arr.length()) {
                    val h = arr.optString(i)
                    if (h.isNotBlank()) cloudflareHosts[h] = true
                }
            }
            val cookiesJson = sp.getString(KEY_COOKIES, null)
            if (!cookiesJson.isNullOrBlank()) {
                val root = JSONObject(cookiesJson)
                root.keys().forEach { hostKey ->
                    val arr = root.optJSONArray(hostKey) ?: return@forEach
                    val map = store.getOrPut(hostKey) { ConcurrentHashMap() }
                    for (i in 0 until arr.length()) {
                        val c = arr.optJSONObject(i) ?: continue
                        val exp = c.optLong("exp", 0L)
                        if (exp < now) continue
                        val name = c.optString("n")
                        val value = c.optString("v")
                        val domain = c.optString("d").ifBlank { hostKey }
                        val path = c.optString("p").ifBlank { "/" }
                        val secure = c.optBoolean("s", false)
                        if (name.isBlank() || value.isBlank()) continue
                        val cookie = runCatching {
                            Cookie.Builder()
                                .name(name)
                                .value(value)
                                .domain(domain)
                                .path(path)
                                .expiresAt(exp)
                                .apply { if (secure) secure() }
                                .build()
                        }.getOrNull() ?: continue
                        map[name] = cookie
                    }
                }
            }
        }
    }

    private fun persistToPrefs() {
        val sp = prefs ?: return
        val now = System.currentTimeMillis()
        runCatching {
            val uaObj = JSONObject()
            verifiedUserAgents.forEach { (k, v) -> uaObj.put(k, v) }

            val tsObj = JSONObject()
            verifiedTimestamps.forEach { (k, v) ->
                if (now - v < 24L * 60L * 60L * 1000L) tsObj.put(k, v)
            }

            val cfArr = JSONArray()
            cloudflareHosts.forEach { (k, v) -> if (v) cfArr.put(k) }

            val cookiesRoot = JSONObject()
            store.forEach { (hostKey, map) ->
                val arr = JSONArray()
                map.values.forEach { cookie ->
                    if (cookie.expiresAt < now) return@forEach
                    arr.put(
                        JSONObject().apply {
                            put("n", cookie.name)
                            put("v", cookie.value)
                            put("d", cookie.domain)
                            put("p", cookie.path)
                            put("exp", cookie.expiresAt)
                            put("s", cookie.secure)
                        }
                    )
                }
                if (arr.length() > 0) cookiesRoot.put(hostKey, arr)
            }

            sp.edit()
                .putString(KEY_UAS, uaObj.toString())
                .putString(KEY_TIMESTAMPS, tsObj.toString())
                .putString(KEY_CF_HOSTS, cfArr.toString())
                .putString(KEY_COOKIES, cookiesRoot.toString())
                .apply()
        }
    }

    companion object {
        private const val PREFS_NAME = "stalker_cf_session_prefs"
        private const val KEY_UAS = "verified_uas"
        private const val KEY_TIMESTAMPS = "verified_ts"
        private const val KEY_CF_HOSTS = "cf_hosts"
        private const val KEY_COOKIES = "cookies_json"

        private val COMPOUND_TLDS = setOf(
            "co.uk", "org.uk", "ac.uk", "gov.uk",
            "com.tr", "net.tr", "org.tr",
            "com.au", "net.au", "org.au",
            "com.br", "co.in", "co.id", "co.za", "co.jp",
        )

        fun isCloudflareCookieName(name: String): Boolean {
            val lower = name.lowercase(Locale.US)
            return lower == "cf_clearance" || lower == "__cf_bm" || lower == "_cfuvid" || lower.startsWith("__cf")
        }

        /**
         * Returns true ONLY when an HTTP response is an actual Cloudflare browser/JS challenge —
         * NOT on normal 200 OK CDN responses and NOT on 520-526 origin server errors
         * (which show a blank/error page in WebView because the origin server reset/rejected the request).
         */
        fun isCloudflareChallengeResponse(
            code: Int,
            serverHeader: String?,
            cfRayHeader: String?,
            cfMitigatedHeader: String?,
        ): Boolean {
            if (!cfMitigatedHeader.isNullOrBlank()) return true
            val hasCfHeader = serverHeader?.contains("cloudflare", true) == true || !cfRayHeader.isNullOrBlank()
            if ((code == 403 || code == 503) && hasCfHeader) {
                return true
            }
            return false
        }

        fun isCloudflareChallengeHtml(htmlSnippet: String): Boolean {
            if (htmlSnippet.isBlank()) return false
            val lower = htmlSnippet.lowercase(Locale.US)
            val isHtml = lower.contains("<!doctype html") || lower.contains("<html")
            if (!isHtml) return false
            return lower.contains("just a moment") ||
                lower.contains("checking your browser") ||
                lower.contains("attention required") ||
                lower.contains("challenge-platform") ||
                lower.contains("turnstile") ||
                lower.contains("cf-challenge") ||
                lower.contains("cf_chl_") ||
                (lower.contains("cloudflare") && (lower.contains("ray id") || lower.contains("security check") || lower.contains("enable javascript")))
        }

        fun registrableDomain(host: String): String {
            val clean = host.trim().trimEnd('.').lowercase(Locale.US)
            if (clean.isEmpty()) return clean
            // IPv4 literal — never trim octets
            if (clean.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$"""))) return clean
            val parts = clean.split('.')
            if (parts.size <= 2) return clean
            val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
            return if (lastTwo in COMPOUND_TLDS && parts.size >= 3) {
                "${parts[parts.size - 3]}.$lastTwo"
            } else {
                lastTwo
            }
        }
    }
}

