package com.example.data.remote

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe in-memory CookieJar that preserves server session & Cloudflare cookies
 * (such as PHPSESSID, __cf_bm, cf_clearance, _cfuvid, and portal tokens) across
 * WebView verification -> Stalker handshake -> get_profile -> create_link -> live stream requests.
 *
 * Also binds the exact WebView User-Agent per host/domain because Cloudflare validates
 * cf_clearance against the User-Agent that completed the browser check.
 */
class StalkerCookieJar : CookieJar {

    private val store = ConcurrentHashMap<String, MutableMap<String, Cookie>>()
    private val verifiedUserAgents = ConcurrentHashMap<String, String>()
    private val verifiedTimestamps = ConcurrentHashMap<String, Long>()
    private val cloudflareHosts = ConcurrentHashMap<String, Boolean>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val hostKey = url.host.lowercase(Locale.US)
        val hostMap = store.getOrPut(hostKey) { ConcurrentHashMap() }
        val now = System.currentTimeMillis()
        for (cookie in cookies) {
            val lowerName = cookie.name.lowercase(Locale.US)
            if (lowerName == "cf_clearance" || lowerName == "__cf_bm" || lowerName == "_cfuvid") {
                markCloudflareHost(url.toString())
            }
            if (cookie.expiresAt < now || cookie.value.isEmpty() || cookie.value.equals("deleted", true)) {
                hostMap.remove(cookie.name)
            } else {
                hostMap[cookie.name] = cookie
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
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
     * registrable domain so sibling subdomains (e.g. portal.host -> cf.host) share them safely.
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
                    .apply { if (isCfCookie) secure() }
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
                setVerifiedUserAgent(rawUrl, userAgent)
            }
        }
        return imported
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
    }

    fun getVerifiedUserAgent(rawUrl: String): String? {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US) ?: return null
        val baseDomain = registrableDomain(host)
        return verifiedUserAgents[host] ?: verifiedUserAgents[baseDomain]
    }

    fun hasClearanceCookie(rawUrl: String): Boolean {
        val httpUrl = rawUrl.toHttpUrlOrNull() ?: return false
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
        cloudflareHosts[host] = true
        cloudflareHosts[registrableDomain(host)] = true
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
        if (baseDomain != host) {
            store.remove(baseDomain)
            verifiedUserAgents.remove(baseDomain)
            verifiedTimestamps.remove(baseDomain)
        }
    }

    companion object {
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
