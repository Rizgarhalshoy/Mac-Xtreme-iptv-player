package com.example.ui.components

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.remote.StalkerCookieJar
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.OnlineEmerald
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

/**
 * Interactive Chromium WebView verification dialog for Cloudflare-fronted portals and hosts.
 * Uses Android's real system WebView engine so the user can complete Cloudflare's standard
 * browser check and automatically transfer the resulting cf_clearance / __cf_bm session cookies
 * and matching browser User-Agent into StalkerCookieJar for smooth HTTP/2 playback.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CloudflareVerifyDialog(
    initialUrl: String,
    alternateStreamUrl: String? = null,
    cookieJar: StalkerCookieJar,
    isKurdish: Boolean,
    forceFreshClearance: Boolean = true,
    onVerified: (cookieCount: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val normalizedInitial = remember(initialUrl) {
        normalizeVerifyUrl(initialUrl, upgradeHttpToHttps = cookieJar.isCloudflareHost(initialUrl))
    }
    var activeUrl by remember(normalizedInitial) { mutableStateOf(normalizedInitial) }
    var progress by remember { mutableIntStateOf(0) }
    var statusText by remember {
        mutableStateOf(
            if (isKurdish) "چاوەڕوانی پشکنینی Cloudflare..." else "Loading host for Cloudflare check..."
        )
    }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var hasAutoFinished by remember(activeUrl) { mutableStateOf(false) }
    var triedAlternateScheme by remember(normalizedInitial) { mutableStateOf(false) }
    var initialClearance by remember(normalizedInitial) {
        mutableStateOf(
            if (forceFreshClearance) {
                cookieJar.getClearanceValue(initialUrl)
                    ?: alternateStreamUrl?.let(cookieJar::getClearanceValue)
            } else {
                null
            }
        )
    }

    val allowedBaseDomain = remember(initialUrl, alternateStreamUrl) {
        (initialUrl.toHttpUrlOrNull()?.host ?: alternateStreamUrl?.toHttpUrlOrNull()?.host)
            ?.let(StalkerCookieJar::registrableDomain)
            .orEmpty()
    }
    val altSharesDomain = remember(allowedBaseDomain, alternateStreamUrl) {
        val altHost = alternateStreamUrl?.toHttpUrlOrNull()?.host.orEmpty()
        allowedBaseDomain.isNotBlank() && altHost.isNotBlank() &&
            StalkerCookieJar.registrableDomain(altHost).equals(allowedBaseDomain, ignoreCase = true)
    }

    LaunchedEffect(normalizedInitial, forceFreshClearance) {
        if (forceFreshClearance) {
            cookieJar.invalidateClearance(initialUrl)
            if (altSharesDomain && !alternateStreamUrl.isNullOrBlank()) {
                cookieJar.invalidateClearance(alternateStreamUrl)
            }
        }
    }

    fun readMergedCookies(targetUrl: String): LinkedHashMap<String, String> {
        val cookieManager = CookieManager.getInstance()
        val urlsToRead = buildList {
            add(targetUrl)
            add(activeUrl)
            add(initialUrl)
            if (altSharesDomain && !alternateStreamUrl.isNullOrBlank()) add(alternateStreamUrl)
            if (allowedBaseDomain.isNotBlank()) add("https://$allowedBaseDomain/")
        }.distinct()
        val mergedCookies = linkedMapOf<String, String>()
        for (u in urlsToRead) {
            val raw = runCatching { cookieManager.getCookie(u) }.getOrNull().orEmpty()
            raw.split(';').forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val k = part.substring(0, idx).trim()
                    val v = part.substring(idx + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        mergedCookies[k] = v
                    }
                }
            }
        }
        return mergedCookies
    }

    fun captureAndFinish(targetUrl: String, isManual: Boolean): Boolean {
        val wv = webViewRef ?: return false
        val cookieManager = CookieManager.getInstance()
        val mergedCookies = readMergedCookies(targetUrl)
        val clearanceVal = mergedCookies.entries.firstOrNull { it.key.equals("cf_clearance", true) }?.value
        val hasFreshClearance = !clearanceVal.isNullOrBlank() &&
            (!forceFreshClearance || initialClearance.isNullOrBlank() || clearanceVal != initialClearance)
        val combined = mergedCookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
        val ua = com.example.data.remote.CloudflareWebViewBridge.cleanWebViewUserAgent(
            runCatching { wv.settings.userAgentString }.getOrNull()
        )

        val hasSessionCookies = mergedCookies.keys.any { k ->
            val l = k.lowercase(Locale.US)
            l == "cf_clearance" || l == "__cf_bm" || l == "_cfuvid" ||
                l == "phpsessid" || l == "mac" || l == "token" || l.startsWith("cf_")
        }
        val shouldAccept = isManual || hasFreshClearance || hasSessionCookies
        if (shouldAccept) {
            runCatching { cookieManager.flush() }
            var totalImported = 0
            if (combined.isNotBlank()) {
                totalImported += cookieJar.importCookieString(activeUrl, combined, ua)
                if (initialUrl != activeUrl) {
                    val initHost = initialUrl.toHttpUrlOrNull()?.host.orEmpty()
                    if (initHost.isNotBlank() &&
                        StalkerCookieJar.registrableDomain(initHost).equals(allowedBaseDomain, ignoreCase = true)
                    ) {
                        cookieJar.importCookieString(initialUrl, combined, ua)
                    }
                }
                if (altSharesDomain && !alternateStreamUrl.isNullOrBlank() && alternateStreamUrl != activeUrl) {
                    cookieJar.importCookieString(alternateStreamUrl, combined, ua)
                }
            }
            if (hasFreshClearance || !clearanceVal.isNullOrBlank() || hasSessionCookies) {
                cookieJar.markCloudflareHost(activeUrl)
                cookieJar.markCloudflareHost(initialUrl)
                if (altSharesDomain && !alternateStreamUrl.isNullOrBlank()) {
                    cookieJar.markCloudflareHost(alternateStreamUrl)
                }
            }
            onVerified(totalImported)
            return true
        }
        return false
    }

    // Periodically detect a FRESH cf_clearance cookie automatically (handles Turnstile JS redirects)
    LaunchedEffect(activeUrl, hasAutoFinished) {
        delay(1200L)
        while (!hasAutoFinished) {
            val current = webViewRef?.url ?: activeUrl
            val merged = readMergedCookies(current)
            val clearanceVal = merged.entries.firstOrNull { it.key.equals("cf_clearance", true) }?.value
            val isFresh = !clearanceVal.isNullOrBlank() &&
                (!forceFreshClearance || initialClearance.isNullOrBlank() || clearanceVal != initialClearance)
            if (isFresh) {
                hasAutoFinished = true
                statusText = if (isKurdish) "پشکنین سەرکەوتوو بوو! پەخش دەست پێ دەکات..." else "Verified! Resuming playback..."
                captureAndFinish(current, isManual = false)
                break
            }
            delay(850L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .heightIn(min = 420.dp, max = 640.dp),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = OnlineEmerald,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isKurdish) "پشکنینی Cloudflare" else "Cloudflare Check",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("cf_verify_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = if (isKurdish) "داخستن" else "Close",
                            tint = TextSecondary,
                        )
                    }
                }

                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                    )
                }

                // Embedded Chromium WebView
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                webViewRef = this
                                val cm = CookieManager.getInstance()
                                cm.setAcceptCookie(true)
                                cm.setAcceptThirdPartyCookies(this, true)
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                    allowFileAccess = false
                                    allowContentAccess = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    cacheMode = WebSettings.LOAD_DEFAULT
                                    val cleanedUa = com.example.data.remote.CloudflareWebViewBridge.cleanWebViewUserAgent(userAgentString)
                                    if (cleanedUa.isNotBlank()) userAgentString = cleanedUa
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                    }
                                }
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
                                            (allowedBaseDomain.isNotBlank() &&
                                                (host == allowedBaseDomain || host.endsWith(".$allowedBaseDomain")))
                                        return !allowed
                                    }

                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: android.webkit.SslErrorHandler?,
                                        error: android.net.http.SslError?,
                                    ) {
                                        handler?.cancel()
                                        if (!triedAlternateScheme && activeUrl.startsWith("https://", true)) {
                                            val httpFallback = com.example.data.remote.PortalUrlHelper.toggleHttpScheme(activeUrl)
                                            if (!httpFallback.isNullOrBlank()) {
                                                triedAlternateScheme = true
                                                activeUrl = httpFallback
                                                view?.tag = httpFallback
                                                view?.loadUrl(httpFallback)
                                            }
                                        }
                                    }

                                    override fun onReceivedHttpError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        errorResponse: android.webkit.WebResourceResponse?,
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            val code = errorResponse?.statusCode ?: 0
                                            if (code in 520..526) {
                                                statusText = if (isKurdish) {
                                                    "سێرڤەر هەڵەی HTTP $code گەڕاندەوە (ئەمە پشکنینی Cloudflare نییە)"
                                                } else {
                                                    "Origin server returned HTTP $code (not a Cloudflare check)"
                                                }
                                            } else if (code >= 400 && code != 403 && code != 503) {
                                                statusText = if (isKurdish) "هەڵەی HTTP $code" else "HTTP $code from server"
                                            }
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        val title = view?.title.orEmpty()
                                        val lowerTitle = title.lowercase(Locale.US)
                                        val isChallenge = lowerTitle.contains("just a moment") ||
                                            lowerTitle.contains("checking your browser") ||
                                            lowerTitle.contains("attention required")
                                        val merged = if (!url.isNullOrBlank()) readMergedCookies(url) else linkedMapOf()
                                        val clearanceVal = merged.entries.firstOrNull { it.key.equals("cf_clearance", true) }?.value
                                        val hasFreshClearance = !clearanceVal.isNullOrBlank() &&
                                            (!forceFreshClearance || initialClearance.isNullOrBlank() || clearanceVal != initialClearance)
                                        val hasAnySessionCookie = merged.keys.any { k ->
                                            val l = k.lowercase(Locale.US)
                                            l == "cf_clearance" || l == "__cf_bm" || l == "_cfuvid" ||
                                                l == "phpsessid" || l == "mac" || l == "token" || l.startsWith("cf_")
                                        }
                                        if (!url.isNullOrBlank() && !hasAutoFinished && !isChallenge && (hasFreshClearance || hasAnySessionCookie)) {
                                            hasAutoFinished = true
                                            statusText = if (isKurdish) "دانیشتن و کووکی بە خۆکاری قبوڵ کران!" else "Session accepted! Resuming..."
                                            view?.postDelayed({
                                                captureAndFinish(url, isManual = false)
                                            }, 350L)
                                            return
                                        }
                                        statusText = if (isChallenge) {
                                            if (isKurdish) "تکایە پشکنینی سەر شاشە تەواو بکە"
                                            else "Complete the check above to continue"
                                        } else if (title.isBlank() && !hasFreshClearance) {
                                            if (isKurdish) "پەڕە بەتاڵ بوو — سێرڤەر پشکنینی Cloudflareی نەگەڕاندەوە"
                                            else "No Cloudflare challenge shown (origin returned empty page)"
                                        } else {
                                            if (isKurdish) "ئامادەیە — کلیک لە بەکارهێنانی دانیشتن بکە"
                                            else "Page loaded — tap Use Session & Retry"
                                        }
                                    }
                                }
                                loadUrl(activeUrl)
                            }
                        },
                        update = { wv ->
                            if (wv.url != null && wv.url != activeUrl && wv.tag != activeUrl) {
                                wv.tag = activeUrl
                                wv.loadUrl(activeUrl)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Bottom actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val altVerifyUrl = alternateStreamUrl?.let {
                        normalizeVerifyUrl(it, upgradeHttpToHttps = cookieJar.isCloudflareHost(it))
                    }
                    if (!altVerifyUrl.isNullOrBlank() && altVerifyUrl != activeUrl) {
                        TextButton(
                            onClick = {
                                hasAutoFinished = false
                                activeUrl = altVerifyUrl
                                webViewRef?.tag = altVerifyUrl
                                webViewRef?.loadUrl(altVerifyUrl)
                            },
                            modifier = Modifier.testTag("cf_verify_switch_url_button"),
                        ) {
                            Text(
                                text = if (isKurdish) "لینکی پەخش" else "Stream URL",
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            hasAutoFinished = true
                            captureAndFinish(webViewRef?.url ?: activeUrl, isManual = true)
                        },
                        modifier = Modifier.testTag("cf_verify_use_session_button"),
                    ) {
                        Text(if (isKurdish) "بەکارهێنانی دانیشتن" else "Use Session & Retry")
                    }
                }
            }
        }
    }
}

/**
 * Silent offscreen Chromium WebView verifier that automatically obtains a FRESH Cloudflare
 * cf_clearance cookie + matching browser User-Agent:
 *  - Invalidates any expired/rejected cf_clearance first so it never returns a dead cookie.
 *  - Falls back across alternateUrl (e.g. portal root -> stream URL) if the first URL 404s.
 *  - Reports needsInteractive = true ONLY when a genuine Cloudflare JS/Turnstile challenge page
 *    was actually detected (never on HTTP 520-526 origin server errors or empty pages).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SilentCloudflareAutoVerify(
    targetUrl: String,
    alternateStreamUrl: String? = null,
    cookieJar: StalkerCookieJar,
    timeoutMs: Long = 16_000L,
    forceFreshClearance: Boolean = true,
    onResult: (succeeded: Boolean, needsInteractive: Boolean) -> Unit,
) {
    val allowedBaseDomain = remember(targetUrl, alternateStreamUrl) {
        (targetUrl.toHttpUrlOrNull()?.host ?: alternateStreamUrl?.toHttpUrlOrNull()?.host)
            ?.let(StalkerCookieJar::registrableDomain)
            .orEmpty()
    }
    val altSharesDomain = remember(allowedBaseDomain, alternateStreamUrl) {
        val altHost = alternateStreamUrl?.toHttpUrlOrNull()?.host.orEmpty()
        allowedBaseDomain.isNotBlank() && altHost.isNotBlank() &&
            StalkerCookieJar.registrableDomain(altHost).equals(allowedBaseDomain, ignoreCase = true)
    }
    val candidateUrls = remember(targetUrl, alternateStreamUrl, altSharesDomain) {
        buildList {
            add(normalizeVerifyUrl(targetUrl, upgradeHttpToHttps = true))
            val origTarget = targetUrl.trim()
            if (origTarget.startsWith("http://", true)) add(origTarget)
            if (altSharesDomain && !alternateStreamUrl.isNullOrBlank()) {
                val altHttps = normalizeVerifyUrl(alternateStreamUrl, upgradeHttpToHttps = true)
                add(altHttps)
                val altOrig = alternateStreamUrl.trim()
                if (altOrig.startsWith("http://", true)) add(altOrig)
            }
        }.filter { it.isNotBlank() }.distinct().take(3)
    }
    var candidateIdx by remember(candidateUrls) { mutableIntStateOf(0) }
    val activeVerifyUrl = candidateUrls.getOrElse(candidateIdx) { candidateUrls.first() }
    var webViewRef by remember(candidateUrls) { mutableStateOf<WebView?>(null) }
    var finished by remember(candidateUrls) { mutableStateOf(false) }
    var sawInteractiveChallenge by remember(candidateUrls) { mutableStateOf(false) }
    val oldClearance = remember(candidateUrls, forceFreshClearance) {
        if (forceFreshClearance) {
            cookieJar.getClearanceValue(targetUrl)
                ?: if (altSharesDomain) alternateStreamUrl?.let(cookieJar::getClearanceValue) else null
        } else {
            null
        }
    }
    var didInvalidate by remember(candidateUrls) { mutableStateOf(false) }

    fun readMergedCookies(currentUrl: String?): LinkedHashMap<String, String> {
        val cm = CookieManager.getInstance()
        val urlsToRead = buildList {
            if (!currentUrl.isNullOrBlank()) add(currentUrl)
            addAll(candidateUrls)
            add(targetUrl)
            if (altSharesDomain && !alternateStreamUrl.isNullOrBlank()) add(alternateStreamUrl)
            if (allowedBaseDomain.isNotBlank()) add("https://$allowedBaseDomain/")
        }.distinct()
        val mergedCookies = linkedMapOf<String, String>()
        for (u in urlsToRead) {
            val raw = runCatching { cm.getCookie(u) }.getOrNull().orEmpty()
            raw.split(';').forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val k = part.substring(0, idx).trim()
                    val v = part.substring(idx + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) mergedCookies[k] = v
                }
            }
        }
        return mergedCookies
    }

    fun hasSessionCookies(merged: Map<String, String>): Boolean =
        merged.keys.any { k ->
            val l = k.lowercase(Locale.US)
            l == "cf_clearance" || l == "__cf_bm" || l == "_cfuvid" ||
                l == "phpsessid" || l == "mac" || l == "token" || l.startsWith("cf_")
        }

    fun tryFinishWithCookies(currentUrl: String?, allowAnySessionCookie: Boolean): Boolean {
        if (finished || !didInvalidate) return finished
        val wv = webViewRef ?: return false
        val cm = CookieManager.getInstance()
        val mergedCookies = readMergedCookies(currentUrl)
        if (mergedCookies.isEmpty()) return false
        val clearanceVal = mergedCookies.entries.firstOrNull { it.key.equals("cf_clearance", true) }?.value
        val hasFreshClearance = !clearanceVal.isNullOrBlank() &&
            (!forceFreshClearance || oldClearance.isNullOrBlank() || clearanceVal != oldClearance)
        val hasUsableSession = allowAnySessionCookie && hasSessionCookies(mergedCookies)
        if (!hasFreshClearance && !hasUsableSession) return false

        finished = true
        runCatching { cm.flush() }
        val combined = mergedCookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
        val ua = com.example.data.remote.CloudflareWebViewBridge.cleanWebViewUserAgent(
            runCatching { wv.settings.userAgentString }.getOrNull()
        )
        cookieJar.importCookieString(activeVerifyUrl, combined, ua)
        cookieJar.importCookieString(targetUrl, combined, ua)
        if (altSharesDomain && !alternateStreamUrl.isNullOrBlank()) {
            cookieJar.importCookieString(alternateStreamUrl, combined, ua)
        }
        if (hasFreshClearance || !clearanceVal.isNullOrBlank() || hasUsableSession) {
            cookieJar.markCloudflareHost(targetUrl)
            if (altSharesDomain && !alternateStreamUrl.isNullOrBlank()) {
                cookieJar.markCloudflareHost(alternateStreamUrl)
            }
        }
        onResult(true, false)
        return true
    }

    var pageFinishedCleanly by remember(candidateUrls) { mutableStateOf(false) }

    fun advanceOrFail(reasonIsOriginError: Boolean) {
        if (finished) return
        if (!reasonIsOriginError && candidateIdx + 1 < candidateUrls.size) {
            val nextIdx = candidateIdx + 1
            candidateIdx = nextIdx
            pageFinishedCleanly = false
            webViewRef?.loadUrl(candidateUrls[nextIdx])
        } else {
            // Even on origin 520, if CookieManager already received valid session cookies, accept them automatically!
            if (tryFinishWithCookies(webViewRef?.url ?: activeVerifyUrl, allowAnySessionCookie = true)) {
                return
            }
            finished = true
            onResult(false, sawInteractiveChallenge && !reasonIsOriginError)
        }
    }

    LaunchedEffect(candidateUrls) {
        if (forceFreshClearance) {
            cookieJar.invalidateClearance(targetUrl)
            if (altSharesDomain && !alternateStreamUrl.isNullOrBlank()) {
                cookieJar.invalidateClearance(alternateStreamUrl)
            }
            if (!oldClearance.isNullOrBlank()) {
                delay(150L)
            }
        }
        didInvalidate = true

        // Fast path: if valid session/Cloudflare cookies are already stored in Android CookieManager
        // and we don't need to wipe them, accept them immediately without even reloading the page!
        if (!forceFreshClearance && webViewRef != null) {
            if (tryFinishWithCookies(activeVerifyUrl, allowAnySessionCookie = true)) {
                return@LaunchedEffect
            }
        }

        webViewRef?.loadUrl(activeVerifyUrl)

        val startMs = System.currentTimeMillis()
        // Wait at least 1.5s before polling so WebView actually hits the server & starts JS check
        delay(1500L)
        while (!finished && System.currentTimeMillis() - startMs < timeoutMs) {
            val current = webViewRef?.url ?: activeVerifyUrl
            val allowAny = pageFinishedCleanly && !sawInteractiveChallenge
            if (tryFinishWithCookies(current, allowAnySessionCookie = allowAny)) {
                return@LaunchedEffect
            }
            delay(600L)
        }
        if (!finished) {
            if (tryFinishWithCookies(webViewRef?.url ?: activeVerifyUrl, allowAnySessionCookie = !sawInteractiveChallenge)) {
                return@LaunchedEffect
            }
            finished = true
            onResult(false, sawInteractiveChallenge)
        }
    }

    DisposableEffect(candidateUrls) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    Box(
        modifier = Modifier
            .size(1.dp)
            .alpha(0f),
    ) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    webViewRef = this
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
                        val cleanedUa = com.example.data.remote.CloudflareWebViewBridge.cleanWebViewUserAgent(userAgentString)
                        if (cleanedUa.isNotBlank()) userAgentString = cleanedUa
                    }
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
                                (allowedBaseDomain.isNotBlank() &&
                                    (host == allowedBaseDomain || host.endsWith(".$allowedBaseDomain")))
                            return !allowed
                        }

                        override fun onReceivedSslError(
                            view: WebView?,
                            handler: android.webkit.SslErrorHandler?,
                            error: android.net.http.SslError?,
                        ) {
                            handler?.cancel()
                            advanceOrFail(reasonIsOriginError = false)
                        }

                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            errorResponse: android.webkit.WebResourceResponse?,
                        ) {
                            if (finished || request?.isForMainFrame != true) return
                            val code = errorResponse?.statusCode ?: 0
                            when {
                                code in 520..526 -> advanceOrFail(reasonIsOriginError = true)
                                code == 403 || code == 503 -> {
                                    // Cloudflare challenge pages often return HTTP 403/503 with JS — let WebView run it!
                                    sawInteractiveChallenge = true
                                }
                                code == 404 -> advanceOrFail(reasonIsOriginError = false)
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (finished || url.isNullOrBlank()) return
                            val lowerTitle = view?.title.orEmpty().lowercase(Locale.US)
                            val isChallenge = lowerTitle.contains("just a moment") ||
                                lowerTitle.contains("checking your browser") ||
                                lowerTitle.contains("attention required")
                            if (isChallenge) {
                                sawInteractiveChallenge = true
                            } else {
                                pageFinishedCleanly = true
                                view?.postDelayed({
                                    tryFinishWithCookies(url, allowAnySessionCookie = true)
                                }, 450L)
                            }
                        }
                    }
                    if (didInvalidate) {
                        loadUrl(activeVerifyUrl)
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun normalizeVerifyUrl(raw: String, upgradeHttpToHttps: Boolean): String {
    val clean = raw.trim()
    val parsed = clean.toHttpUrlOrNull() ?: return clean
    return if (upgradeHttpToHttps && parsed.scheme.equals("http", true) && parsed.port == 80) {
        parsed.newBuilder().scheme("https").port(443).build().toString()
    } else {
        clean
    }
}
