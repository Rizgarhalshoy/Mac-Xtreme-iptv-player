package com.example.data.remote

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe in-memory CookieJar that preserves server session cookies
 * (such as PHPSESSID, __cf_bm, cf_clearance, and portal tokens) across
 * Stalker/Ministra handshake -> get_profile -> create_link -> stream requests.
 */
class StalkerCookieJar : CookieJar {

    private val store = ConcurrentHashMap<String, MutableMap<String, Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val hostKey = url.host.lowercase()
        val hostMap = store.getOrPut(hostKey) { ConcurrentHashMap() }
        val now = System.currentTimeMillis()
        for (cookie in cookies) {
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
        val reqHost = url.host.lowercase()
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

    fun getCookieMapFor(rawUrl: String): Map<String, String> {
        val httpUrl = rawUrl.toHttpUrlOrNull() ?: return emptyMap()
        return loadForRequest(httpUrl).associate { it.name to it.value }
    }

    fun clearHost(rawUrl: String) {
        val host = rawUrl.toHttpUrlOrNull()?.host?.lowercase() ?: return
        store.remove(host)
    }
}
