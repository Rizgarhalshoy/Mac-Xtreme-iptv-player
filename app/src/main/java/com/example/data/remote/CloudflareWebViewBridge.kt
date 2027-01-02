package com.example.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class WebViewFetchResult(
    val statusCode: Int,
    val contentType: String,
    val finalUrl: String,
    val bodyText: String,
    val bodyBytes: ByteArray? = null,
    val isCloudflareChallenge: Boolean = false,
)

/**
 * Coordinates a restricted, reusable Chromium WebView session so requests against strong
 * Cloudflare-protected portals (Bot Fight Mode / Under Attack / JA3-JA4 TLS fingerprint checks)
 * use Chromium's real BoringSSL TLS fingerprint, HTTP/2 SETTINGS, Client Hints, and cookies.
 *
 * Security guarantees:
 * - Never bypasses TLS/SSL errors (always calls handler.cancel()).
 * - Disables file/content access and mixed content.
 * - Strictly restricts navigation/fetches to the target host's registrable domain and Cloudflare.
 */
object CloudflareWebViewBridge {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionMutex = Mutex()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cookieJarRef: StalkerCookieJar? = null

    @Volatile
    private var webView: WebView? = null

    @Volatile
    private var currentLoadedOrigin: String? = null

    @Volatile
    private var currentAllowedBaseDomain: String = ""

    fun init(context: Context, cookieJar: StalkerCookieJar) {
        appContext = context.applicationContext
        cookieJarRef = cookieJar
    }

    /**
     * Normalizes Android WebView's User-Agent by removing the "; wv" token and "Version/4.0 "
     * while preserving the exact Chromium major version so Sec-CH-UA headers stay aligned.
     */
    fun cleanWebViewUserAgent(rawUa: String?): String {
        val ua = rawUa?.trim().orEmpty()
        if (ua.isBlank()) return ua
        return ua
            .replace("; wv)", ")")
            .replace("; wv;", ";")
            .replace(Regex("""Version/\d+\.\d+\s+"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    fun buildSecChUa(userAgent: String?): Map<String, String> {
        val ua = userAgent.orEmpty()
        val major = Regex("""Chrome/(\d+)""").find(ua)?.groupValues?.get(1) ?: return emptyMap()
        val isMobile = ua.contains("Mobile", ignoreCase = true) || ua.contains("Android", ignoreCase = true)
        return linkedMapOf(
            "Sec-CH-UA" to "\"Chromium\";v=\"$major\", \"Google Chrome\";v=\"$major\", \"Not-A.Brand\";v=\"99\"",
            "Sec-CH-UA-Mobile" to if (isMobile) "?1" else "?0",
            "Sec-CH-UA-Platform" to "\"Android\"",
        )
    }

    /**
     * Silently verifies a Cloudflare-protected URL inside the real Chromium engine,
     * imports resulting cookies + clean matching UA + Client Hints into StalkerCookieJar.
     *
     * Returns true if a valid session (or non-challenge page with fresh cookies) was established.
     */
    suspend fun ensureVerified(
        targetUrl: String,
        forceFreshClearance: Boolean = false,
        timeoutMs: Long = 16_000L,
    ): Boolean {
        val ctx = appContext ?: return false
        val jar = cookieJarRef ?: return false
        val cleanTarget = targetUrl.trim()
        val parsed = cleanTarget.toHttpUrlOrNull() ?: return false
        val normalizedUrl = if (parsed.scheme.equals("http", true) && parsed.port == 80) {
            parsed.newBuilder().scheme("https").port(443).build().toString()
        } else {
            cleanTarget
        }
        val baseDomain = StalkerCookieJar.registrableDomain(parsed.host)

        return sessionMutex.withLock {
            val oldClearance = if (forceFreshClearance) jar.getClearanceValue(normalizedUrl) else null
            if (forceFreshClearance) {
                jar.invalidateClearance(normalizedUrl)
                // Brief yield so Chromium's async CookieManager IPC commits Max-Age=0 before reload
                if (!oldClearance.isNullOrBlank()) {
                    kotlinx.coroutines.delay(150L)
                }
            }

            val candidates = buildList {
                add(normalizedUrl)
                if (cleanTarget != normalizedUrl) add(cleanTarget)
            }.distinct()

            for (candidate in candidates) {
                val ok = loadAndWaitForClearance(
                    ctx = ctx,
                    jar = jar,
                    url = candidate,
                    baseDomain = baseDomain,
                    oldClearance = oldClearance,
                    forceFreshClearance = forceFreshClearance,
                    timeoutMs = timeoutMs,
                )
                if (ok) return@withLock true
            }
            false
        }
    }

    /**
     * Executes a GET request inside the verified Chromium WebView session using native fetch()
     * so strong Cloudflare TLS-fingerprint (JA3/JA4) checks see genuine BoringSSL + HTTP/2.
     */
    suspend fun fetchText(
        url: String,
        referer: String? = null,
        accept: String = "*/*",
        timeoutMs: Long = 20_000L,
        autoVerifyIfNeeded: Boolean = true,
    ): WebViewFetchResult? {
        return fetchInternal(
            url = url,
            referer = referer,
            accept = accept,
            asBinary = false,
            maxBytes = 8 * 1024 * 1024,
            timeoutMs = timeoutMs,
            autoVerifyIfNeeded = autoVerifyIfNeeded,
        )
    }

    /**
     * Executes a binary GET (e.g. an HLS .ts/.m4s segment up to maxBytes) inside the verified
     * Chromium WebView session so segments protected by strong Cloudflare JA3/JA4 still play!
     */
    suspend fun fetchBytes(
        url: String,
        referer: String? = null,
        maxBytes: Int = 8 * 1024 * 1024,
        timeoutMs: Long = 22_000L,
    ): WebViewFetchResult? {
        return fetchInternal(
            url = url,
            referer = referer,
            accept = "*/*",
            asBinary = true,
            maxBytes = maxBytes,
            timeoutMs = timeoutMs,
            autoVerifyIfNeeded = false,
        )
    }

    private suspend fun fetchInternal(
        url: String,
        referer: String?,
        accept: String,
        asBinary: Boolean,
        maxBytes: Int,
        timeoutMs: Long,
        autoVerifyIfNeeded: Boolean,
    ): WebViewFetchResult? {
        val ctx = appContext ?: return null
        val jar = cookieJarRef ?: return null
        val parsed = url.toHttpUrlOrNull() ?: return null
        val origin = "${parsed.scheme}://${parsed.host}" +
            if ((parsed.scheme == "https" && parsed.port == 443) || (parsed.scheme == "http" && parsed.port == 80)) ""
            else ":${parsed.port}"
        val baseDomain = StalkerCookieJar.registrableDomain(parsed.host)

        val attempt = sessionMutex.withLock {
            val wv = withContext(Dispatchers.Main) { getOrCreateWebView(ctx, baseDomain) }
            // Ensure WebView is parked on the same origin so fetch() is same-origin with full cookies
            val currentOrigin = currentLoadedOrigin
            val needsOriginBootstrap = currentOrigin == null ||
                !StalkerCookieJar.registrableDomain(currentOrigin.toHttpUrlOrNull()?.host.orEmpty())
                    .equals(baseDomain, ignoreCase = true)
            if (needsOriginBootstrap) {
                val bootstrapUrl = if (autoVerifyIfNeeded) "$origin/" else url
                val ok = loadAndWaitForClearance(
                    ctx = ctx,
                    jar = jar,
                    url = bootstrapUrl,
                    baseDomain = baseDomain,
                    oldClearance = null,
                    forceFreshClearance = false,
                    timeoutMs = minOf(timeoutMs, 14_000L),
                )
                if (!ok && currentLoadedOrigin == null) {
                    return@withLock null
                }
            }

            runJsFetch(
                wv = wv,
                url = url,
                referer = referer,
                accept = accept,
                asBinary = asBinary,
                maxBytes = maxBytes,
                timeoutMs = timeoutMs,
            )
        } ?: return null

        if (attempt.isCloudflareChallenge && autoVerifyIfNeeded) {
            val verified = ensureVerified(
                targetUrl = "$origin/",
                forceFreshClearance = true,
                timeoutMs = 16_000L,
            )
            if (verified) {
                return sessionMutex.withLock {
                    val wv = withContext(Dispatchers.Main) { getOrCreateWebView(ctx, baseDomain) }
                    runJsFetch(
                        wv = wv,
                        url = url,
                        referer = referer,
                        accept = accept,
                        asBinary = asBinary,
                        maxBytes = maxBytes,
                        timeoutMs = timeoutMs,
                    )
                }
            }
        }

        // Sync fresh cookies captured during fetch back into OkHttp's StalkerCookieJar
        if (!attempt.isCloudflareChallenge && attempt.statusCode in 200..299) {
            syncCookiesToJar(url, baseDomain, jar, attempt.finalUrl)
        }
        return attempt
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun getOrCreateWebView(ctx: Context, baseDomain: String): WebView {
        currentAllowedBaseDomain = baseDomain
        webView?.let { existing ->
            return existing
        }
        val created = WebView(ctx).apply {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                val cleaned = cleanWebViewUserAgent(userAgentString)
                if (cleaned.isNotBlank()) userAgentString = cleaned
            }
        }
        webView = created
        return created
    }

    private suspend fun loadAndWaitForClearance(
        ctx: Context,
        jar: StalkerCookieJar,
        url: String,
        baseDomain: String,
        oldClearance: String?,
        forceFreshClearance: Boolean,
        timeoutMs: Long,
    ): Boolean {
        val done = CompletableDeferred<Boolean>()
        val settled = AtomicBoolean(false)
        val sawChallenge = AtomicBoolean(false)

        fun finish(result: Boolean) {
            if (settled.compareAndSet(false, true)) {
                done.complete(result)
            }
        }

        val wv = withContext(Dispatchers.Main) {
            getOrCreateWebView(ctx, baseDomain).apply {
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val reqUrl = request?.url?.toString().orEmpty()
                        val host = reqUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.US).orEmpty()
                        val allowed = host.isEmpty() ||
                            host == "challenges.cloudflare.com" ||
                            host.endsWith(".cloudflare.com") ||
                            (currentAllowedBaseDomain.isNotBlank() &&
                                (host == currentAllowedBaseDomain || host.endsWith(".$currentAllowedBaseDomain")))
                        return !allowed
                    }

                    override fun onReceivedSslError(
                        view: WebView?,
                        handler: SslErrorHandler?,
                        error: SslError?,
                    ) {
                        // Never bypass TLS verification
                        handler?.cancel()
                        finish(false)
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?,
                    ) {
                        if (request?.isForMainFrame != true) return
                        val code = errorResponse?.statusCode ?: 0
                        when {
                            code in 520..526 -> finish(false)
                            code == 403 || code == 503 -> sawChallenge.set(true)
                            code == 404 -> finish(false)
                        }
                    }

                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        if (finishedUrl.isNullOrBlank()) return
                        val parsed = finishedUrl.toHttpUrlOrNull()
                        if (parsed != null) {
                            val portPart = if ((parsed.scheme == "https" && parsed.port == 443) || (parsed.scheme == "http" && parsed.port == 80)) "" else ":${parsed.port}"
                            currentLoadedOrigin = "${parsed.scheme}://${parsed.host}$portPart"
                        }
                        val lowerTitle = view?.title.orEmpty().lowercase(Locale.US)
                        val isChallengeTitle = lowerTitle.contains("just a moment") ||
                            lowerTitle.contains("checking your browser") ||
                            lowerTitle.contains("attention required")
                        if (isChallengeTitle) {
                            sawChallenge.set(true)
                            return
                        }
                        val merged = readMergedCookies(finishedUrl, url, baseDomain)
                        val clearance = merged.entries.firstOrNull { it.key.equals("cf_clearance", true) }?.value
                        val hasFreshClearance = !clearance.isNullOrBlank() &&
                            (!forceFreshClearance || oldClearance.isNullOrBlank() || clearance != oldClearance)
                        if (hasFreshClearance || (!sawChallenge.get() && merged.isNotEmpty())) {
                            syncCookiesToJar(finishedUrl, baseDomain, jar, url, view?.settings?.userAgentString)
                            finish(true)
                        }
                    }
                }
                loadUrl(url)
            }
        }

        val startMs = System.currentTimeMillis()
        val pollResult = withTimeoutOrNull(timeoutMs) {
            while (!done.isCompleted) {
                kotlinx.coroutines.delay(550L)
                if (System.currentTimeMillis() - startMs < 1_100L) continue
                val currentUrl = withContext(Dispatchers.Main) { wv.url } ?: url
                val merged = readMergedCookies(currentUrl, url, baseDomain)
                val clearance = merged.entries.firstOrNull { it.key.equals("cf_clearance", true) }?.value
                val hasFresh = !clearance.isNullOrBlank() &&
                    (!forceFreshClearance || oldClearance.isNullOrBlank() || clearance != oldClearance)
                if (hasFresh) {
                    val ua = withContext(Dispatchers.Main) { wv.settings.userAgentString }
                    syncCookiesToJar(currentUrl, baseDomain, jar, url, ua)
                    finish(true)
                    break
                }
            }
            done.await()
        } ?: false

        return pollResult
    }

    private suspend fun runJsFetch(
        wv: WebView,
        url: String,
        referer: String?,
        accept: String,
        asBinary: Boolean,
        maxBytes: Int,
        timeoutMs: Long,
    ): WebViewFetchResult? {
        val reqId = "f_${System.nanoTime()}"
        val urlJson = JSONObject.quote(url)
        val acceptJson = JSONObject.quote(accept)
        val refJson = JSONObject.quote(referer.orEmpty())

        val script = """
            (function(){
              window.__cfBridge = window.__cfBridge || {};
              window.__cfBridge["$reqId"] = null;
              var ctrl = typeof AbortController !== 'undefined' ? new AbortController() : null;
              var timer = ctrl ? setTimeout(function(){ try{ctrl.abort();}catch(e){} }, $timeoutMs) : null;
              var opts = {
                method: 'GET',
                credentials: 'include',
                cache: 'no-store',
                headers: { 'Accept': $acceptJson }
              };
              if (ctrl) opts.signal = ctrl.signal;
              fetch($urlJson, opts).then(function(resp){
                if (timer) clearTimeout(timer);
                var ct = resp.headers.get('content-type') || '';
                var status = resp.status || 0;
                var fUrl = resp.url || $urlJson;
                var cfMit = resp.headers.get('cf-mitigated') || '';
                var srv = resp.headers.get('server') || '';
                var ray = resp.headers.get('cf-ray') || '';
                if (${if (asBinary) "true" else "false"}) {
                  return resp.arrayBuffer().then(function(buf){
                    if (buf.byteLength > $maxBytes) {
                      window.__cfBridge["$reqId"] = JSON.stringify({ ok:false, tooLarge:true, status:status, ct:ct, url:fUrl });
                      return;
                    }
                    var bytes = new Uint8Array(buf);
                    var chunks = [];
                    var step = 0x8000;
                    for (var i = 0; i < bytes.length; i += step) {
                      chunks.push(String.fromCharCode.apply(null, bytes.subarray(i, i + step)));
                    }
                    window.__cfBridge["$reqId"] = JSON.stringify({
                      ok:true, b64:btoa(chunks.join('')), status:status, ct:ct, url:fUrl,
                      cfMit:cfMit, srv:srv, ray:ray
                    });
                  });
                } else {
                  return resp.text().then(function(txt){
                    window.__cfBridge["$reqId"] = JSON.stringify({
                      ok:true, text:txt, status:status, ct:ct, url:fUrl,
                      cfMit:cfMit, srv:srv, ray:ray
                    });
                  });
                }
              }).catch(function(err){
                if (timer) clearTimeout(timer);
                window.__cfBridge["$reqId"] = JSON.stringify({ ok:false, err:String(err) });
              });
              return 'started';
            })();
        """.trimIndent()
        // Keep referer referenced only if caller requests logging; fetch() inherits document origin Referer automatically
        @Suppress("UNUSED_VARIABLE")
        val unusedRef = refJson

        val started = evalJs(wv, script) ?: return null
        if (!started.contains("started")) return null

        val rawResult = withTimeoutOrNull(timeoutMs + 2_000L) {
            while (true) {
                kotlinx.coroutines.delay(140L)
                val poll = evalJs(wv, "(function(){var v=window.__cfBridge&&window.__cfBridge[\"$reqId\"];if(v!=null){delete window.__cfBridge[\"$reqId\"];return v;}return '';})()")
                if (!poll.isNullOrBlank() && poll != "null" && poll != "\"\"") {
                    return@withTimeoutOrNull unquoteJsString(poll)
                }
            }
            @Suppress("UNREACHABLE_CODE")
            ""
        } ?: return null

        if (rawResult.isBlank()) return null
        val json = runCatching { JSONObject(rawResult) }.getOrNull() ?: return null
        if (!json.optBoolean("ok", false)) return null

        val status = json.optInt("status", 0)
        val ct = json.optString("ct", "")
        val finalUrl = json.optString("url", url).ifBlank { url }
        val cfMit = json.optString("cfMit", "")
        val srv = json.optString("srv", "")
        val ray = json.optString("ray", "")
        val isCfHdr = StalkerCookieJar.isCloudflareChallengeResponse(status, srv, ray, cfMit)

        return if (asBinary) {
            val b64 = json.optString("b64", "")
            val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
            val snippet = if (bytes.size <= 4096) String(bytes, Charsets.UTF_8) else String(bytes, 0, 2048, Charsets.UTF_8)
            val isCfBody = (status == 403 || status == 503 || ct.contains("text/html", true)) &&
                StalkerCookieJar.isCloudflareChallengeHtml(snippet)
            WebViewFetchResult(
                statusCode = status,
                contentType = ct,
                finalUrl = finalUrl,
                bodyText = if (isCfBody) snippet else "",
                bodyBytes = if (isCfBody) null else bytes,
                isCloudflareChallenge = isCfHdr || isCfBody,
            )
        } else {
            val text = json.optString("text", "")
            val isCfBody = StalkerCookieJar.isCloudflareChallengeHtml(text.take(4096))
            WebViewFetchResult(
                statusCode = status,
                contentType = ct,
                finalUrl = finalUrl,
                bodyText = text,
                isCloudflareChallenge = isCfHdr || isCfBody,
            )
        }
    }

    private suspend fun evalJs(wv: WebView, script: String): String? =
        suspendCancellableCoroutine { cont ->
            mainHandler.post {
                runCatching {
                    wv.evaluateJavascript(script) { value ->
                        if (cont.isActive) cont.resume(value)
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

    private fun unquoteJsString(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("\"")) return trimmed
        return runCatching {
            org.json.JSONArray("[$trimmed]").getString(0)
        }.getOrDefault(trimmed.trim('"'))
    }

    private fun readMergedCookies(vararg urls: String): LinkedHashMap<String, String> {
        val cm = CookieManager.getInstance()
        val list = buildList {
            urls.forEach { if (it.isNotBlank()) add(it) }
            val baseDomain = urls.firstNotNullOfOrNull { it.toHttpUrlOrNull()?.host }
                ?.let(StalkerCookieJar::registrableDomain)
                .orEmpty()
            if (baseDomain.isNotBlank()) add("https://$baseDomain/")
        }.distinct()
        val out = linkedMapOf<String, String>()
        for (u in list) {
            val raw = runCatching { cm.getCookie(u) }.getOrNull().orEmpty()
            raw.split(';').forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val k = part.substring(0, idx).trim()
                    val v = part.substring(idx + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
                }
            }
        }
        return out
    }

    private fun syncCookiesToJar(
        primaryUrl: String,
        baseDomain: String,
        jar: StalkerCookieJar,
        secondaryUrl: String? = null,
        userAgent: String? = null,
    ) {
        val cm = CookieManager.getInstance()
        runCatching { cm.flush() }
        val merged = readMergedCookies(primaryUrl, secondaryUrl.orEmpty())
        val combined = merged.entries.joinToString("; ") { (k, v) -> "$k=$v" }
        val cleanUa = cleanWebViewUserAgent(userAgent ?: webView?.settings?.userAgentString)
        if (combined.isNotBlank()) {
            jar.importCookieString(primaryUrl, combined, cleanUa.takeIf { it.isNotBlank() })
            if (!secondaryUrl.isNullOrBlank() &&
                StalkerCookieJar.registrableDomain(secondaryUrl.toHttpUrlOrNull()?.host.orEmpty())
                    .equals(baseDomain, ignoreCase = true)
            ) {
                jar.importCookieString(secondaryUrl, combined, cleanUa.takeIf { it.isNotBlank() })
            }
        }
        if (merged.keys.any { it.equals("cf_clearance", true) }) {
            jar.markCloudflareHost(primaryUrl)
            if (!cleanUa.isBlank()) {
                jar.setVerifiedUserAgent(primaryUrl, cleanUa)
            }
        }
    }

    private fun readMergedCookies(urlA: String, urlB: String, baseDomain: String): LinkedHashMap<String, String> {
        val cm = CookieManager.getInstance()
        val list = buildList {
            if (urlA.isNotBlank()) add(urlA)
            if (urlB.isNotBlank() &&
                StalkerCookieJar.registrableDomain(urlB.toHttpUrlOrNull()?.host.orEmpty())
                    .equals(baseDomain, ignoreCase = true)
            ) {
                add(urlB)
            }
            if (baseDomain.isNotBlank()) add("https://$baseDomain/")
        }.distinct()
        val out = linkedMapOf<String, String>()
        for (u in list) {
            val raw = runCatching { cm.getCookie(u) }.getOrNull().orEmpty()
            raw.split(';').forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val k = part.substring(0, idx).trim()
                    val v = part.substring(idx + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
                }
            }
        }
        return out
    }
}
