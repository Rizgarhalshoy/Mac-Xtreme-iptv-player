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

    @Volatile
    private var prefs: SharedPreferences? = null

    fun attachContext(context: Context) {
        if (prefs != null) return
        val appCtx = context.applicationContext
        val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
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
            } else {
                hostMap[cookie.name] = cookie
                if (isCloudflareCookieName(lowerName) || lowerName == "phpsessid") {
                    val baseMap = store.getOrPut(baseDomain) { ConcurrentHashMap() }
                    baseMap[cookie.name] = cookie
                }
                changed = true
            }
        }
        if (changed) persistToPrefs()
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
        val expiresAt = System.currentTimeMillis() + 24L * 60L * 60L * 1000L
        val hostMap = store.getOrPut(hostKey) { ConcurrentHashMap() }
        val baseMap = if (baseDomain != hostKey) store.getOrPut(baseDomain) { ConcurrentHashMap() } else hostMap

        for (pair in pairs) {
            val idx = pair.indexOf('=')
            val name = pair.substring(0, idx).trim()
            val value = pair.substring(idx + 1).trim()
            if (name.isEmpty() || value.isEmpty()) continue
            val isCfCookie = isCloudflareCookieName(name)
            val cookie = runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(if (isCfCookie || name.equals("PHPSESSID", true)) baseDomain else hostKey)
                    .path("/")
                    .expiresAt(expiresAt)
                    .apply { if (isCfCookie && httpUrl.isHttps) secure() }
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
            imported++
        }

        if (imported > 0) {
            val now = System.currentTimeMillis()
            verifiedTimestamps[hostKey] = now
            verifiedTimestamps[baseDomain] = now
            if (!userAgent.isNullOrBlank()) {
                val cleanUa = userAgent.trim()
                verifiedUserAgents[hostKey] = cleanUa
                verifiedUserAgents[baseDomain] = cleanUa
            }
            persistToPrefs()
        }
        return imported
    }

    /**
     * Lightly checks Android WebView's persistent CookieManager so cookies verified previously
     * or in another session are reused automatically without prompting again.
     */
    private fun syncFromAndroidCookieManager(rawUrl: String) {
        val httpUrl = rawUrl.toHttpUrlOrNull() ?: return
        val hostKey = httpUrl.host.lowercase(Locale.US)
        val now = System.currentTimeMillis()
        val lastSync = cookieManagerSyncTimestamps[hostKey] ?: 0L
        if (now - lastSync < 5_000L) return
        cookieManagerSyncTimestamps[hostKey] = now

        val rawCookies = runCatching {
            val cm = CookieManager.getInstance()
            val direct = cm.getCookie(rawUrl).orEmpty()
            val httpsOrigin = "https://$hostKey/"
            val httpsCookies = if (!httpUrl.isHttps) runCatching { cm.getCookie(httpsOrigin) }.getOrNull().orEmpty() else ""
            when {
                direct.isBlank() -> httpsCookies
                httpsCookies.isBlank() -> direct
                else -> "$direct; $httpsCookies"
            }
        }.getOrNull().orEmpty()

        if (rawCookies.isBlank()) return
        val baseDomain = registrableDomain(hostKey)
        val hostMap = store.getOrPut(hostKey) { ConcurrentHashMap() }
        val baseMap = if (baseDomain != hostKey) store.getOrPut(baseDomain) { ConcurrentHashMap() } else hostMap
        val expiresAt = now + 12L * 60L * 60L * 1000L
        var imported = false

        rawCookies.split(';').forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@forEach
            val name = pair.substring(0, idx).trim()
            val value = pair.substring(idx + 1).trim()
            if (name.isEmpty() || value.isEmpty()) return@forEach
            val isCfCookie = isCloudflareCookieName(name)
            // Keep existing fresh cookie unless missing or cf_clearance changed
            val existing = hostMap[name]
            if (existing != null && existing.value == value && existing.expiresAt > now) return@forEach
            val cookie = runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(if (isCfCookie || name.equals("PHPSESSID", true)) baseDomain else hostKey)
                    .path("/")
                    .expiresAt(expiresAt)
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

    fun setVerifiedUserAgent(rawUrl: String, userAgent: String) {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return
        val cleanUa = userAgent.trim()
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

    fun hasClearanceCookie(rawUrl: String): Boolean {
        val httpUrl = rawUrl.toHttpUrlOrNull() ?: return false
        syncFromAndroidCookieManager(rawUrl)
        val host = httpUrl.host.lowercase(Locale.US)
        val baseDomain = registrableDomain(host)
        val now = System.currentTimeMillis()
        return listOf(host, baseDomain).any { key ->
            val map = store[key] ?: return@any false
            map.values.any { cookie ->
                cookie.expiresAt >= now &&
                    cookie.name.equals("cf_clearance", true)
            }
        }
    }

    fun hasRecentVerification(rawUrl: String): Boolean {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return false
        val baseDomain = registrableDomain(host)
        val ts = verifiedTimestamps[host] ?: verifiedTimestamps[baseDomain] ?: return false
        return (System.currentTimeMillis() - ts) < 6L * 60L * 60L * 1000L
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
        if (baseDomain != host) {
            store.remove(baseDomain)
            verifiedUserAgents.remove(baseDomain)
            verifiedTimestamps.remove(baseDomain)
            cloudflareHosts.remove(baseDomain)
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
         * Returns true ONLY when an HTTP response is an actual Cloudflare block/challenge —
         * NOT on normal 200 OK video/JSON responses that happen to transit Cloudflare CDN.
         */
        fun isCloudflareChallengeResponse(
            code: Int,
            serverHeader: String?,
            cfRayHeader: String?,
            cfMitigatedHeader: String?,
        ): Boolean {
            if (!cfMitigatedHeader.isNullOrBlank()) return true
            val hasCfHeader = serverHeader?.contains("cloudflare", true) == true || !cfRayHeader.isNullOrBlank()
            if (code in 520..526 && (hasCfHeader || code == 520 || code == 521 || code == 522 || code == 524 || code == 525 || code == 526)) {
                return true
            }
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

