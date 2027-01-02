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
    onVerified: (cookieCount: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var activeUrl by remember(initialUrl) { mutableStateOf(normalizeVerifyUrl(initialUrl)) }
    var progress by remember { mutableIntStateOf(0) }
    var statusText by remember {
        mutableStateOf(
            if (isKurdish) "چاوەڕوانی پشکنینی Cloudflare..." else "Loading host for Cloudflare check..."
        )
    }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var hasAutoFinished by remember(activeUrl) { mutableStateOf(false) }

    val allowedBaseDomain = remember(initialUrl) {
        initialUrl.toHttpUrlOrNull()?.host?.let(StalkerCookieJar::registrableDomain).orEmpty()
    }

    fun captureAndFinish(targetUrl: String, isManual: Boolean): Boolean {
        val wv = webViewRef ?: return false
        val cookieManager = CookieManager.getInstance()
        val urlsToRead = listOfNotNull(targetUrl, activeUrl, initialUrl, alternateStreamUrl).distinct()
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
        val combined = mergedCookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
        val hasClearance = mergedCookies.keys.any { it.equals("cf_clearance", true) }
        val ua = runCatching { wv.settings.userAgentString }.getOrNull()

        if (isManual || hasClearance) {
            runCatching { cookieManager.flush() }
            var totalImported = 0
            if (combined.isNotBlank()) {
                totalImported += cookieJar.importCookieString(activeUrl, combined, ua)
                if (!alternateStreamUrl.isNullOrBlank() && alternateStreamUrl != activeUrl) {
                    cookieJar.importCookieString(alternateStreamUrl, combined, ua)
                }
            }
            if (hasClearance) {
                cookieJar.markCloudflareHost(activeUrl)
                if (!alternateStreamUrl.isNullOrBlank()) {
                    cookieJar.markCloudflareHost(alternateStreamUrl)
                }
            }
            onVerified(totalImported)
            return true
        }
        return false
    }

    // Periodically detect cf_clearance completion automatically (handles Turnstile redirects without full reload)
    LaunchedEffect(activeUrl, hasAutoFinished) {
        while (!hasAutoFinished) {
            delay(1000L)
            val current = webViewRef?.url ?: activeUrl
            val cookies = runCatching { CookieManager.getInstance().getCookie(current) }.getOrNull().orEmpty()
            if (cookies.contains("cf_clearance=", ignoreCase = true)) {
                hasAutoFinished = true
                statusText = if (isKurdish) "پشکنین سەرکەوتوو بوو! پەخش دەست پێ دەکات..." else "Verified! Resuming playback..."
                captureAndFinish(current, isManual = false)
                break
            }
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
                                            } else if (code >= 400) {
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
                                        val rawCookies = if (!url.isNullOrBlank()) {
                                            runCatching {
                                                CookieManager.getInstance().getCookie(url)
                                            }.getOrNull().orEmpty()
                                        } else ""
                                        val hasClearance = rawCookies.contains("cf_clearance=", true)
                                        if (!url.isNullOrBlank() && !hasAutoFinished && hasClearance && !isChallenge) {
                                            hasAutoFinished = true
                                            captureAndFinish(url, isManual = false)
                                            return
                                        }
                                        statusText = if (isChallenge) {
                                            if (isKurdish) "تکایە پشکنینی سەر شاشە تەواو بکە"
                                            else "Complete the check above to continue"
                                        } else if (title.isBlank() && !hasClearance) {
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
                    val altVerifyUrl = alternateStreamUrl?.let(::normalizeVerifyUrl)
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
 * Silent offscreen Chromium WebView check that attempts to refresh a host's standard browser
 * session cookies automatically (with a short timeout) before interrupting the user with a popup.
 * Falls back to onResult(false) if an interactive challenge (e.g. checkbox) is required.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SilentCloudflareAutoVerify(
    targetUrl: String,
    alternateStreamUrl: String? = null,
    cookieJar: StalkerCookieJar,
    timeoutMs: Long = 8_500L,
    onResult: (succeeded: Boolean) -> Unit,
) {
    val verifyUrl = remember(targetUrl) { normalizeVerifyUrl(targetUrl) }
    val allowedBaseDomain = remember(targetUrl) {
        targetUrl.toHttpUrlOrNull()?.host?.let(StalkerCookieJar::registrableDomain).orEmpty()
    }
    var webViewRef by remember(verifyUrl) { mutableStateOf<WebView?>(null) }
    var finished by remember(verifyUrl) { mutableStateOf(false) }

    fun finishWithCookies(currentUrl: String?, requireClearance: Boolean): Boolean {
        if (finished) return true
        val wv = webViewRef ?: return false
        val cm = CookieManager.getInstance()
        val urlsToRead = listOfNotNull(currentUrl, verifyUrl, targetUrl, alternateStreamUrl).distinct()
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
        val hasClearance = mergedCookies.keys.any { it.equals("cf_clearance", true) }
        if (requireClearance && !hasClearance) return false

        finished = true
        runCatching { cm.flush() }
        val combined = mergedCookies.entries.joinToString("; ") { (k, v) -> "$k=$v" }
        val ua = runCatching { wv.settings.userAgentString }.getOrNull()
        if (combined.isNotBlank()) {
            cookieJar.importCookieString(verifyUrl, combined, ua)
            if (!alternateStreamUrl.isNullOrBlank() && alternateStreamUrl != verifyUrl) {
                cookieJar.importCookieString(alternateStreamUrl, combined, ua)
            }
        } else if (!ua.isNullOrBlank()) {
            cookieJar.setVerifiedUserAgent(verifyUrl, ua)
        }
        onResult(true)
        return true
    }

    LaunchedEffect(verifyUrl) {
        val startMs = System.currentTimeMillis()
        while (!finished && System.currentTimeMillis() - startMs < timeoutMs) {
            delay(650L)
            val current = webViewRef?.url ?: verifyUrl
            if (finishWithCookies(current, requireClearance = true)) {
                return@LaunchedEffect
            }
        }
        if (!finished) {
            finished = true
            onResult(false)
        }
    }

    DisposableEffect(verifyUrl) {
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

                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            errorResponse: android.webkit.WebResourceResponse?,
                        ) {
                            // Origin 520-526 errors cannot be resolved by a browser check — fail fast!
                            if (!finished && request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) in 520..526) {
                                finished = true
                                onResult(false)
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (finished || url.isNullOrBlank()) return
                            val lowerTitle = view?.title.orEmpty().lowercase(Locale.US)
                            val isChallenge = lowerTitle.contains("just a moment") ||
                                lowerTitle.contains("checking your browser") ||
                                lowerTitle.contains("attention required")
                            if (!isChallenge) {
                                finishWithCookies(url, requireClearance = true)
                            }
                        }
                    }
                    loadUrl(verifyUrl)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun normalizeVerifyUrl(raw: String): String {
    val clean = raw.trim()
    val parsed = clean.toHttpUrlOrNull() ?: return clean
    return if (parsed.scheme.equals("http", true) && (parsed.port == 80)) {
        parsed.newBuilder().scheme("https").port(443).build().toString()
    } else {
        clean
    }
}
