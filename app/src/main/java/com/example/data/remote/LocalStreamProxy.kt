package com.example.data.remote

import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.EOFException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ProtocolException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URL
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException

/**
 * Loopback-only (127.0.0.1) HTTP stream relay backed by HTTP/1.1 OkHttp + SmartDns
 * with progressive header/User-Agent fallback and raw HttpURLConnection fallback.
 *
 * Specifically solves IPTV edge-server "SocketException: Connection reset" errors caused by:
 *  - HTTP/2 or stale pooled sockets
 *  - Automatic Accept-Encoding: gzip on raw MPEG-TS streams
 *  - CDN/edge servers rejecting Stalker Cookie / X-User-Agent / Authorization headers
 *  - Non-standard HTTP/1.0 responses that OkHttp rejects
 */
class LocalStreamProxy(baseClient: OkHttpClient) {

    data class ProxyTarget(
        val url: String,
        val headers: Map<String, String>,
        val isPlaylistChild: Boolean = false,
    )

    private sealed class UpstreamResult {
        data class OkHttpResp(
            val response: okhttp3.Response,
            val finalUrl: String,
            val effectiveHeaders: Map<String, String> = emptyMap(),
        ) : UpstreamResult()
        data class BytesResp(
            val code: Int,
            val contentType: String,
            val bytes: ByteArray,
            val finalUrl: String,
            val effectiveHeaders: Map<String, String> = emptyMap(),
        ) : UpstreamResult()
        data class RawConn(val conn: HttpURLConnection, val stream: InputStream, val finalUrl: String) : UpstreamResult()
    }

    private data class RequestProfile(
        val label: String,
        val headers: Map<String, String>,
        val sendRange: Boolean,
        val useConnectionClose: Boolean,
        val useHttp2: Boolean = false,
        val sendIdentityEncoding: Boolean = true,
        val useSessionCookies: Boolean = true,
    )

    private val streamClient: OkHttpClient = baseClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    // Cookieless HTTP/1.1 client for clean fallback attempts when portal cookies trigger 403/520
    private val cookielessClient: OkHttpClient = baseClient.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    private val cookieJarRef: StalkerCookieJar? = baseClient.cookieJar as? StalkerCookieJar

    // Dedicated HTTP/2 + HTTP/1.1 keep-alive client that PRESERVES Cloudflare session cookies
    private val h2SessionClient: OkHttpClient = baseClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(4, 30, TimeUnit.SECONDS))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    // Cookieless HTTP/2 + HTTP/1.1 client for clean browser-shaped probe when cookies are not wanted
    private val h2CookielessClient: OkHttpClient = baseClient.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(4, 30, TimeUnit.SECONDS))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    private val targets = ConcurrentHashMap<String, ProxyTarget>()
    private val detectedFormats = ConcurrentHashMap<String, String>()
    private val insertionOrder = ArrayDeque<String>()
    private val orderLock = Any()

    private val executor: ExecutorService = Executors.newCachedThreadPool()
    private val lastErrorRef = AtomicReference<String?>(null)
    @Volatile
    private var lastHitCloudflareRef: Boolean = false

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var port: Int = -1

    @Volatile
    private var running: Boolean = false

    val lastUpstreamError: String?
        get() = lastErrorRef.get()

    val lastHitCloudflare: Boolean
        get() = lastHitCloudflareRef

    fun getDetectedFormat(proxyUrl: String): String? {
        val id = extractTargetId(proxyUrl) ?: return null
        return detectedFormats[id]
    }

    private fun extractTargetId(url: String): String? {
        if (!url.contains("/s/")) return null
        return url.substringAfter("/s/").substringBefore('?').substringBefore('.').takeIf { it.isNotBlank() }
    }

    fun clearLastError() {
        lastErrorRef.set(null)
        lastHitCloudflareRef = false
    }

    @Synchronized
    fun ensureStarted(): Int {
        if (running && serverSocket != null && port > 0) return port
        val socket = ServerSocket(0, 24, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        serverSocket = socket
        port = socket.localPort
        running = true
        executor.execute {
            while (running) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                executor.execute { handleClient(client) }
            }
        }
        return port
    }

    fun register(
        url: String,
        headers: Map<String, String>,
        clearError: Boolean = true,
        isPlaylistChild: Boolean = false,
    ): String {
        val clean = url.trim()
        val lower = clean.lowercase(Locale.US)
        if ((!lower.startsWith("http://") && !lower.startsWith("https://")) ||
            lower.startsWith("http://127.0.0.1:")
        ) {
            return clean
        }
        val activePort = runCatching { ensureStarted() }.getOrElse { return clean }
        if (clearError) {
            lastErrorRef.set(null)
            lastHitCloudflareRef = false
        }

        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        storeTarget(id, ProxyTarget(clean, headers, isPlaylistChild))

        val pathOnly = lower.substringBefore('?').substringBefore('#')
        val ext = when {
            pathOnly.endsWith(".m3u8") || lower.contains("output=m3u8") || lower.contains("extension=m3u8") -> ".m3u8"
            pathOnly.endsWith(".ts") || lower.contains("output=ts") || lower.contains("extension=ts") -> ".ts"
            pathOnly.endsWith(".mpd") || lower.contains("format=mpd") -> ".mpd"
            pathOnly.endsWith(".mp4") || pathOnly.endsWith(".m4v") -> ".mp4"
            pathOnly.endsWith(".mkv") -> ".mkv"
            pathOnly.endsWith(".webm") -> ".webm"
            pathOnly.endsWith(".flv") -> ".flv"
            pathOnly.endsWith(".avi") -> ".avi"
            pathOnly.endsWith(".mov") -> ".mov"
            pathOnly.endsWith(".wmv") || pathOnly.endsWith(".asf") -> ".wmv"
            pathOnly.endsWith(".mpg") || pathOnly.endsWith(".mpeg") || pathOnly.endsWith(".vob") -> ".mpg"
            pathOnly.endsWith(".3gp") -> ".3gp"
            pathOnly.endsWith(".aac") -> ".aac"
            pathOnly.endsWith(".mp3") -> ".mp3"
            pathOnly.endsWith(".flac") -> ".flac"
            pathOnly.endsWith(".ogg") || pathOnly.endsWith(".ogv") -> ".ogg"
            // Do NOT append a fake .ts extension — let Media3 inspect Content-Type header directly!
            else -> ""
        }
        return "http://127.0.0.1:$activePort/s/$id$ext"
    }

    private fun storeTarget(id: String, target: ProxyTarget) {
        targets[id] = target
        synchronized(orderLock) {
            insertionOrder.addLast(id)
            while (insertionOrder.size > 2500) {
                val old = insertionOrder.removeFirst()
                targets.remove(old)
                detectedFormats.remove(old)
            }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 35_000
            runCatching { sock.tcpNoDelay = true }
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.ISO_8859_1))
            val out = BufferedOutputStream(sock.getOutputStream())

            val requestLine = runCatching { reader.readLine() }.getOrNull() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.US)
            val path = parts[1].substringBefore('?')

            val clientHeaders = linkedMapOf<String, String>()
            while (true) {
                val line = runCatching { reader.readLine() }.getOrNull() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim()
                    val value = line.substring(colon + 1).trim()
                    clientHeaders[key] = value
                }
            }

            if (!path.startsWith("/s/")) {
                writeSimpleError(out, 404, "Not Found", "Invalid proxy path")
                return
            }
            val id = path.removePrefix("/s/").substringBefore('.')
            val target = targets[id]
            if (target == null) {
                writeSimpleError(out, 404, "Not Found", "Stream entry expired")
                return
            }

            val rangeHeader = clientHeaders.entries.firstOrNull { it.key.equals("Range", true) }?.value
            val isLikelyVod = target.url.substringBefore('?').lowercase(Locale.US).let {
                it.endsWith(".mp4") || it.endsWith(".mkv") || it.endsWith(".avi") ||
                    it.endsWith(".mov") || it.endsWith(".webm") || it.endsWith(".m4v") ||
                    it.endsWith(".wmv") || it.endsWith(".mpg") || it.endsWith(".mpeg") ||
                    it.endsWith(".3gp") || it.endsWith(".flv")
            }

            val upstream = runCatching {
                openUpstreamWithFallback(
                    startUrl = target.url,
                    baseHeaders = target.headers,
                    rangeHeader = rangeHeader,
                    method = method,
                    isLikelyVod = isLikelyVod,
                    isPlaylistChild = target.isPlaylistChild,
                )
            }.getOrElse { err ->
                val host = runCatching { target.url.toHttpUrlOrNull()?.host }.getOrNull().orEmpty()
                val msg = "${err::class.java.simpleName}: ${err.message.orEmpty()}"
                val full = if (host.isNotBlank()) "$host — $msg" else msg
                lastErrorRef.set(full)
                writeSimpleError(out, 502, "Bad Gateway", full)
                return
            }

            when (upstream) {
                is UpstreamResult.OkHttpResp -> {
                    upstream.response.use { resp ->
                        val isCfChallenge = StalkerCookieJar.isCloudflareChallengeResponse(
                            code = resp.code,
                            serverHeader = resp.header("Server"),
                            cfRayHeader = resp.header("CF-RAY"),
                            cfMitigatedHeader = resp.header("cf-mitigated"),
                        )
                        if (isCfChallenge) {
                            lastHitCloudflareRef = true
                            cookieJarRef?.markCloudflareHost(upstream.finalUrl)
                        }
                        streamResponseBody(
                            targetId = id,
                            code = resp.code,
                            message = resp.message.ifBlank { "OK" },
                            contentType = resp.header("Content-Type").orEmpty(),
                            contentLength = resp.body?.contentLength() ?: -1L,
                            contentRange = resp.header("Content-Range"),
                            acceptRanges = resp.header("Accept-Ranges"),
                            inputStream = resp.body?.byteStream(),
                            finalUrl = upstream.finalUrl,
                            targetHeaders = upstream.effectiveHeaders.ifEmpty { target.headers },
                            method = method,
                            isLikelyVod = isLikelyVod,
                            out = out,
                        )
                    }
                }
                is UpstreamResult.BytesResp -> {
                    streamResponseBody(
                        targetId = id,
                        code = upstream.code,
                        message = if (upstream.code in 200..299) "OK" else "Error",
                        contentType = upstream.contentType,
                        contentLength = upstream.bytes.size.toLong(),
                        contentRange = null,
                        acceptRanges = null,
                        inputStream = java.io.ByteArrayInputStream(upstream.bytes),
                        finalUrl = upstream.finalUrl,
                        targetHeaders = upstream.effectiveHeaders.ifEmpty { target.headers },
                        method = method,
                        isLikelyVod = isLikelyVod,
                        out = out,
                    )
                }
                is UpstreamResult.RawConn -> {
                    try {
                        streamResponseBody(
                            targetId = id,
                            code = upstream.conn.responseCode,
                            message = upstream.conn.responseMessage.orEmpty().ifBlank { "OK" },
                            contentType = upstream.conn.contentType.orEmpty(),
                            contentLength = upstream.conn.contentLengthLong,
                            contentRange = upstream.conn.getHeaderField("Content-Range"),
                            acceptRanges = upstream.conn.getHeaderField("Accept-Ranges"),
                            inputStream = upstream.stream,
                            finalUrl = upstream.finalUrl,
                            targetHeaders = target.headers,
                            method = method,
                            isLikelyVod = isLikelyVod,
                            out = out,
                        )
                    } finally {
                        runCatching { upstream.stream.close() }
                        runCatching { upstream.conn.disconnect() }
                    }
                }
            }
        }
    }

    private fun streamResponseBody(
        targetId: String,
        code: Int,
        message: String,
        contentType: String,
        contentLength: Long,
        contentRange: String?,
        acceptRanges: String?,
        inputStream: InputStream?,
        finalUrl: String,
        targetHeaders: Map<String, String>,
        method: String,
        isLikelyVod: Boolean,
        out: BufferedOutputStream,
    ) {
        if (code !in 200..299) {
            val parsedUrl = finalUrl.toHttpUrlOrNull()
            val host = parsedUrl?.host.orEmpty()
            val path = parsedUrl?.encodedPath.orEmpty().take(40)
            val detail = when (code) {
                429 -> buildString {
                    append("HTTP 429")
                    if (host.isNotBlank()) append(" ($host$path)")
                    append(" — Server rate-limited requests (wait a few seconds and retry)")
                }
                in 520..526 -> {
                    buildString {
                        append("Origin server error HTTP $code")
                        if (host.isNotBlank()) append(" ($host$path)")
                        append(" — Server closed or rejected connection")
                    }
                }
                else -> {
                    val rawErr = runCatching {
                        inputStream?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
                    }.getOrDefault("")
                    val isCfErrHtml = StalkerCookieJar.isCloudflareChallengeHtml(rawErr)
                    if (isCfErrHtml) {
                        lastHitCloudflareRef = true
                        cookieJarRef?.markCloudflareHost(finalUrl)
                    }
                    val snippet = rawErr
                        .replace(Regex("<[^>]+>"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                        .take(120)
                    buildString {
                        append(if (isCfErrHtml) "Cloudflare HTTP $code" else "HTTP $code")
                        if (host.isNotBlank()) append(" ($host)")
                        if (snippet.isNotBlank() && !snippet.equals("null", true)) append(": $snippet")
                    }
                }
            }
            lastErrorRef.set(detail)
            writeSimpleError(out, code, message, detail)
            return
        }

        if (method == "HEAD") {
            val resolvedHeadType = resolveContentType(contentType, finalUrl)
            val headOut = buildString {
                append("HTTP/1.1 $code OK\r\n")
                append("Content-Type: $resolvedHeadType\r\n")
                if (contentLength > 0L) append("Content-Length: $contentLength\r\n")
                acceptRanges?.let { append("Accept-Ranges: $it\r\n") }
                append("Connection: close\r\n\r\n")
            }
            out.write(headOut.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            return
        }

        if (inputStream == null) {
            val host = runCatching { finalUrl.toHttpUrlOrNull()?.host }.getOrNull().orEmpty()
            lastErrorRef.set("Empty stream body from $host")
            writeSimpleError(out, 502, "Bad Gateway", "Empty body")
            return
        }

        val buffered = BufferedInputStream(inputStream, 32 * 1024)
        buffered.mark(2048)
        val sniffBytes = ByteArray(1024)
        var sniffLen = 0
        // Loop read so slow first TCP packets never misclassify HLS (#EXTM3U) or HTML as MPEG-TS
        while (sniffLen < 512) {
            val n = runCatching { buffered.read(sniffBytes, sniffLen, sniffBytes.size - sniffLen) }.getOrDefault(-1)
            if (n <= 0) break
            sniffLen += n
            // Binary MPEG-TS sync byte 0x47 on byte 0 -> return immediately with zero latency
            if ((sniffBytes[0].toInt() and 0xFF) == 0x47) break
            if (sniffLen >= 12) {
                val preview = String(sniffBytes, 0, sniffLen, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
                if (preview.startsWith("#EXTM3U", true) || preview.startsWith("#EXT-X-", true)) break
                if (sniffLen >= 8 && sniffBytes[4] == 'f'.code.toByte() && sniffBytes[5] == 't'.code.toByte()) break
                if (sniffLen >= 4 && (sniffBytes[0].toInt() and 0xFF) == 0x1A && (sniffBytes[1].toInt() and 0xFF) == 0x45) break
            }
        }
        runCatching { buffered.reset() }
        val headText = String(sniffBytes, 0, sniffLen, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val headLower = headText.lowercase(Locale.US)

        val isHtml = headLower.startsWith("<!doctype html") || headLower.startsWith("<html")
        if (isHtml) {
            val host = runCatching { finalUrl.toHttpUrlOrNull()?.host }.getOrNull().orEmpty()
            val isCfHtml = StalkerCookieJar.isCloudflareChallengeHtml(headText)
            if (isCfHtml) {
                lastHitCloudflareRef = true
                cookieJarRef?.markCloudflareHost(finalUrl)
            }
            val msg = if (isCfHtml) {
                "Cloudflare check required on $host — tap Verify Cloudflare"
            } else {
                "Server ($host) returned HTML page instead of live video"
            }
            lastErrorRef.set(msg)
            writeSimpleError(out, 502, "Bad Gateway", msg)
            return
        }

        val looksBinaryTs = sniffLen >= 1 && (sniffBytes[0].toInt() and 0xFF) == 0x47
        val looksBinaryMp4 = sniffLen >= 8 &&
            sniffBytes[4] == 'f'.code.toByte() &&
            sniffBytes[5] == 't'.code.toByte() &&
            sniffBytes[6] == 'y'.code.toByte() &&
            sniffBytes[7] == 'p'.code.toByte()
        val looksBinaryMkv = sniffLen >= 4 &&
            (sniffBytes[0].toInt() and 0xFF) == 0x1A &&
            (sniffBytes[1].toInt() and 0xFF) == 0x45 &&
            (sniffBytes[2].toInt() and 0xFF) == 0xDF &&
            (sniffBytes[3].toInt() and 0xFF) == 0xA3
        val looksBinaryMedia = looksBinaryTs || looksBinaryMp4 || looksBinaryMkv

        val isM3u8 = !looksBinaryMedia && (
            headText.startsWith("#EXTM3U", ignoreCase = true) ||
                headText.startsWith("#EXT-X-", ignoreCase = true) ||
                headText.startsWith("#EXTINF:", ignoreCase = true)
            )

        if (isM3u8) {
            detectedFormats[targetId] = "HLS"
            val playlistBytes = readBoundedBytes(buffered, maxBytes = 4 * 1024 * 1024)
            val playlistText = playlistBytes.toString(Charsets.UTF_8)
            if (playlistText.isBlank()) {
                val host = runCatching { finalUrl.toHttpUrlOrNull()?.host }.getOrNull().orEmpty()
                val msg = "Empty HLS playlist from $host"
                lastErrorRef.set(msg)
                writeSimpleError(out, 502, "Bad Gateway", msg)
                return
            }
            // Valid HLS playlist received — clear stale error/CF flags!
            lastErrorRef.set(null)
            lastHitCloudflareRef = false
            val rewritten = rewriteHlsPlaylist(playlistText, finalUrl, targetHeaders)
            val payload = rewritten.toByteArray(Charsets.UTF_8)
            val headerStr = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: application/vnd.apple.mpegurl\r\n")
                append("Content-Length: ${payload.size}\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(headerStr.toByteArray(Charsets.ISO_8859_1))
            out.write(payload)
            out.flush()
            return
        }

        val resolvedContentType = when {
            looksBinaryTs -> {
                detectedFormats[targetId] = "MPEG_TS"
                "video/mp2t"
            }
            looksBinaryMp4 -> {
                detectedFormats[targetId] = "PROGRESSIVE"
                "video/mp4"
            }
            looksBinaryMkv -> {
                detectedFormats[targetId] = "PROGRESSIVE"
                "video/x-matroska"
            }
            else -> resolveContentType(contentType, finalUrl).also { resolved ->
                when {
                    resolved.contains("dash+xml", true) -> detectedFormats[targetId] = "DASH"
                    resolved.contains("mpegurl", true) -> detectedFormats[targetId] = "HLS"
                    resolved.contains("mp2t", true) -> detectedFormats[targetId] = "MPEG_TS"
                    resolved.startsWith("video/") -> detectedFormats[targetId] = "PROGRESSIVE"
                }
            }
        }
        // Real video bytes are flowing — clear any stale error/CF flags!
        lastErrorRef.set(null)
        lastHitCloudflareRef = false

        val statusLine = if (code == 206) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n"
        val isLiveTs = !isLikelyVod && (looksBinaryTs || resolvedContentType.contains("mp2t", true))
        val headerStr = buildString {
            append(statusLine)
            append("Content-Type: $resolvedContentType\r\n")
            if (contentLength > 0L && (!isLiveTs || code == 206)) append("Content-Length: $contentLength\r\n")
            contentRange?.let { append("Content-Range: $it\r\n") }
            acceptRanges?.let { if (!isLiveTs) append("Accept-Ranges: $it\r\n") }
            append("Cache-Control: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headerStr.toByteArray(Charsets.ISO_8859_1))
        out.flush()

        val buffer = ByteArray(32 * 1024)
        while (true) {
            val read = runCatching { buffered.read(buffer) }.getOrDefault(-1)
            if (read == -1) break
            runCatching {
                out.write(buffer, 0, read)
                out.flush()
            }.onFailure {
                return
            }
        }
    }

    private fun buildRequestProfiles(
        baseHeaders: Map<String, String>,
        isLikelyVod: Boolean,
    ): List<RequestProfile> {
        val cleanedBase = linkedMapOf<String, String>()
        baseHeaders.forEach { (k, v) ->
            if (v.isBlank() || k.equals("Connection", true) || k.equals("Accept-Encoding", true)) return@forEach
            cleanedBase[k] = v
        }
        val origUa = cleanedBase.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
            ?: "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"

        // Drops Authorization & X-User-Agent (many Stalker/Cloudflare media servers throw HTTP 520 on them)
        val noAuthOrXua = linkedMapOf<String, String>().apply {
            cleanedBase.forEach { (k, v) ->
                if (!k.equals("Authorization", true) && !k.equals("X-User-Agent", true)) {
                    put(k, v)
                }
            }
        }

        val cookieOnly = linkedMapOf<String, String>("User-Agent" to origUa, "Accept" to "*/*").apply {
            cleanedBase.entries.firstOrNull { it.key.equals("Cookie", true) }?.let { put("Cookie", it.value) }
            cleanedBase.entries.firstOrNull { it.key.equals("Referer", true) }?.let { put("Referer", it.value) }
        }

        // Some Stalker panels expect raw unencoded colons in Cookie: mac=00:1A:79:...
        val rawCookieHeader = cleanedBase.entries.firstOrNull { it.key.equals("Cookie", true) }?.value
            ?.replace("%3A", ":", ignoreCase = true)
        val unencodedCookie = if (!rawCookieHeader.isNullOrBlank() && rawCookieHeader != cleanedBase["Cookie"]) {
            linkedMapOf<String, String>("User-Agent" to origUa, "Accept" to "*/*", "Cookie" to rawCookieHeader).apply {
                cleanedBase.entries.firstOrNull { it.key.equals("Referer", true) }?.let { put("Referer", it.value) }
            }
        } else {
            null
        }

        val uaOnly = linkedMapOf(
            "User-Agent" to origUa,
            "Accept" to "*/*",
        )

        val vlcKeepAlive = linkedMapOf(
            "User-Agent" to "VLC/3.0.20 LibVLC/3.0.20",
            "Accept" to "*/*",
        )

        val ffmpegMinimal = linkedMapOf(
            "User-Agent" to "Lavf/61.7.100",
            "Accept" to "*/*",
        )

        val smartersMinimal = linkedMapOf(
            "User-Agent" to "IPTVSmartersPro",
            "Accept" to "*/*",
        )

        val chromeClean = linkedMapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
            "Accept" to "*/*",
        )

        val hasCookie = cleanedBase.keys.any { it.equals("Cookie", true) }
        val magStbProfile = if (hasCookie && !origUa.contains("MAG200", ignoreCase = true)) {
            linkedMapOf<String, String>(
                "User-Agent" to "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3",
                "X-User-Agent" to "Model: MAG254; Link: WiFi",
                "Accept" to "*/*",
            ).apply {
                cleanedBase.entries.firstOrNull { it.key.equals("Cookie", true) }?.let { put("Cookie", it.value) }
                cleanedBase.entries.firstOrNull { it.key.equals("Referer", true) }?.let { put("Referer", it.value) }
            }
        } else {
            null
        }

        return buildList {
            add(RequestProfile("full", cleanedBase, sendRange = isLikelyVod, useConnectionClose = false, useSessionCookies = true))
            if (magStbProfile != null) {
                add(RequestProfile("mag_stb", magStbProfile, sendRange = isLikelyVod, useConnectionClose = false, useSessionCookies = true))
            }
            add(RequestProfile("no_auth_xua", noAuthOrXua, sendRange = isLikelyVod, useConnectionClose = false, useSessionCookies = true))
            if (unencodedCookie != null) {
                add(RequestProfile("cookie_raw_mac", unencodedCookie, sendRange = false, useConnectionClose = false, useSessionCookies = false))
            }
            add(RequestProfile("cookie_only", cookieOnly, sendRange = false, useConnectionClose = true, useSessionCookies = false))
            add(RequestProfile("ua_only", uaOnly, sendRange = false, useConnectionClose = false, useSessionCookies = false))
            add(RequestProfile("vlc_keepalive", vlcKeepAlive, sendRange = false, useConnectionClose = false, useSessionCookies = false))
            add(RequestProfile("ffmpeg_clean", ffmpegMinimal, sendRange = false, useConnectionClose = true, useSessionCookies = false))
            add(RequestProfile("smarters_clean", smartersMinimal, sendRange = false, useConnectionClose = true, useSessionCookies = false))
            add(RequestProfile("h2_browser", chromeClean, sendRange = false, useConnectionClose = false, useHttp2 = true, sendIdentityEncoding = false, useSessionCookies = false))
        }
    }

    private fun resolveContentType(contentType: String, finalUrl: String): String {
        if (contentType.isNotBlank() && !contentType.equals("application/octet-stream", true)) {
            return contentType
        }
        val p = finalUrl.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        return when {
            p.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
            p.endsWith(".mp4") || p.endsWith(".m4v") -> "video/mp4"
            p.endsWith(".mkv") -> "video/x-matroska"
            p.endsWith(".webm") -> "video/webm"
            p.endsWith(".flv") -> "video/x-flv"
            p.endsWith(".avi") -> "video/x-msvideo"
            p.endsWith(".mov") -> "video/quicktime"
            p.endsWith(".wmv") || p.endsWith(".asf") -> "video/x-ms-wmv"
            p.endsWith(".mpg") || p.endsWith(".mpeg") || p.endsWith(".vob") -> "video/mpeg"
            p.endsWith(".3gp") -> "video/3gpp"
            p.endsWith(".mpd") -> "application/dash+xml"
            p.endsWith(".aac") -> "audio/aac"
            p.endsWith(".mp3") -> "audio/mpeg"
            p.endsWith(".flac") -> "audio/flac"
            p.endsWith(".ogg") || p.endsWith(".ogv") -> "audio/ogg"
            else -> "video/mp2t"
        }
    }

    private fun openUpstreamWithFallback(
        startUrl: String,
        baseHeaders: Map<String, String>,
        rangeHeader: String?,
        method: String,
        isLikelyVod: Boolean,
        isPlaylistChild: Boolean = false,
    ): UpstreamResult {
        val baseProfiles = buildRequestProfiles(baseHeaders, isLikelyVod)
        val vlcClean = baseProfiles.firstOrNull { it.label == "vlc_keepalive" }
            ?.copy(sendIdentityEncoding = false, useSessionCookies = false)
        val fullStb = baseProfiles.firstOrNull { it.label == "full" }
            ?.copy(sendIdentityEncoding = false, useSessionCookies = true)
        val magStb = baseProfiles.firstOrNull { it.label == "mag_stb" }
            ?.copy(sendIdentityEncoding = false, useSessionCookies = true)
        val lavfClean = baseProfiles.firstOrNull { it.label == "ffmpeg_clean" }
            ?.copy(sendIdentityEncoding = false, useSessionCookies = false)
        val lowerStartForHints = startUrl.lowercase(Locale.US)
        val looksLikeStalkerUrl = lowerStartForHints.contains("/play/live.php") ||
            lowerStartForHints.contains("/play/movie.php") ||
            lowerStartForHints.contains("/play/series.php") ||
            lowerStartForHints.contains("/portal.php") ||
            lowerStartForHints.contains("/server/load.php") ||
            baseHeaders.entries.any { it.key.equals("Cookie", true) && it.value.contains("mac=", true) }
        val verifiedUa = cookieJarRef?.getVerifiedUserAgent(startUrl)
            ?.let(CloudflareWebViewBridge::cleanWebViewUserAgent)
            ?.takeIf { it.isNotBlank() }
        val hasRealCfClearance = cookieJarRef?.hasClearanceCookie(startUrl) == true
        val hasVerifiedSession = hasRealCfClearance
        val browserCfH2 = if (hasRealCfClearance && !verifiedUa.isNullOrBlank()) {
            val origin = PortalUrlHelper.extractOrigin(
                if (startUrl.startsWith("http://", true)) PortalUrlHelper.toggleHttpScheme(startUrl) ?: startUrl else startUrl
            )
            val browserHeaders = linkedMapOf<String, String>(
                "User-Agent" to verifiedUa,
                "Accept" to "*/*",
                "Accept-Language" to "en-US,en;q=0.9",
                "Sec-Fetch-Dest" to "empty",
                "Sec-Fetch-Mode" to "cors",
                "Sec-Fetch-Site" to "same-origin",
            ).apply {
                CloudflareWebViewBridge.buildSecChUa(verifiedUa).forEach { (hk, hv) -> put(hk, hv) }
                if (!origin.isNullOrBlank()) {
                    put("Referer", if (looksLikeStalkerUrl) "$origin/c/" else "$origin/")
                }
                baseHeaders.entries.firstOrNull { it.key.equals("Cookie", true) }?.let {
                    if (it.value.isNotBlank()) put("Cookie", it.value)
                }
            }
            RequestProfile(
                label = "browser_cf_h2",
                headers = browserHeaders,
                sendRange = isLikelyVod,
                useConnectionClose = false,
                useHttp2 = true,
                sendIdentityEncoding = false,
                useSessionCookies = true,
            )
        } else {
            null
        }

        val h2Browser = baseProfiles.firstOrNull { it.label == "h2_browser" }
            ?.copy(
                headers = linkedMapOf<String, String>().apply {
                    baseProfiles.firstOrNull { it.label == "h2_browser" }?.headers?.let(::putAll)
                    put("Accept-Language", "en-US,en;q=0.9")
                    put("Sec-Fetch-Dest", "empty")
                    put("Sec-Fetch-Mode", "cors")
                    put("Sec-Fetch-Site", "same-origin")
                    PortalUrlHelper.extractOrigin(startUrl)?.let { put("Referer", "$it/c/") }
                },
                sendIdentityEncoding = false,
                useSessionCookies = false,
                useHttp2 = true,
            )

        // When Cloudflare clearance exists for this host, prefer HTTPS first so Secure cf_clearance cookies are sent.
        val toggledScheme = PortalUrlHelper.toggleHttpScheme(startUrl)
        val preferHttpsFirst = hasVerifiedSession &&
            startUrl.startsWith("http://", ignoreCase = true) &&
            toggledScheme?.startsWith("https://", ignoreCase = true) == true

        val candidateUrls = buildList {
            if (preferHttpsFirst && toggledScheme != null) {
                add(toggledScheme)
                add(startUrl)
            } else {
                add(startUrl)
                // Do NOT silently swap .m3u8 <-> .ts inside the proxy (causes MediaSource mismatch in ExoPlayer!).
                // Let StreamPlayerEngine / PlayerScreen own container-format URL switching cleanly.
                if (!isPlaylistChild) {
                    toggledScheme?.let(::add)
                }
            }
        }.distinct().take(2)

        val isKnownCfHost = cookieJarRef?.isCloudflareHost(startUrl) == true || hasVerifiedSession
        val lowerStart = startUrl.lowercase(Locale.US)
        // Drops Authorization, X-User-Agent, and browser Client Hints for clean HTTP/1.1 /play/live.php requests
        val noAuthOrXua = baseProfiles.firstOrNull { it.label == "no_auth_xua" }
            ?.let { p ->
                val cleanHeaders = linkedMapOf<String, String>()
                p.headers.forEach { (hk, hv) ->
                    if (!hk.startsWith("Sec-CH-UA", true) &&
                        !hk.startsWith("Sec-Fetch-", true) &&
                        !hk.equals("Accept-Language", true)
                    ) {
                        cleanHeaders[hk] = hv
                    }
                }
                p.copy(headers = cleanHeaders, useHttp2 = false, sendIdentityEncoding = false, useSessionCookies = true)
            }
        val hasStalkerCookie = baseHeaders.keys.any { it.equals("Cookie", true) }
        val isTokenizedStalkerUrl = hasStalkerCookie && (
            lowerStart.contains("/play/live.php") ||
                lowerStart.contains("/play/movie.php") ||
                lowerStart.contains("/play/series.php") ||
                lowerStart.contains("/streaming/clients_live.php") ||
                lowerStart.contains("/live/play/") ||
                lowerStart.contains("play_token=") ||
                lowerStart.contains("token=")
            )

        // Disciplined profile sequence works on XUI.ONE, Xtream-UI, Flussonic, Ministra & Cloudflare hosts
        // without triggering rate-limit bursts or HTTP 520 origin rejections on /play/live.php.
        fun buildProfilesForUrl(candidateUrl: String, isPrimaryUrl: Boolean): List<RequestProfile> {
            val isHttps = candidateUrl.startsWith("https://", ignoreCase = true)
            return if (isPrimaryUrl) {
                buildList {
                    if (isTokenizedStalkerUrl) {
                        // Send clean HTTP/1.1 Cookie + Player UA FIRST (NO HTTP/2, NO Sec-CH-UA*, NO Authorization/X-User-Agent)
                        // because Stalker/XUI PHP /play/live.php origins behind Cloudflare reject browser CORS/H2 headers with HTTP 520!
                        noAuthOrXua?.let(::add)
                        // Some origin servers throw HTTP 520 on oversized Cookie headers (e.g. cf_clearance + mac + session) —
                        // try clean cookieless VLC and Lavf next!
                        vlcClean?.let(::add)
                        lavfClean?.let(::add)
                    } else {
                        if (browserCfH2 != null) add(browserCfH2)
                        // Honor configured / IPTVSmartersPro User-Agent first for Xtream/M3U compatibility!
                        fullStb?.let(::add)
                        vlcClean?.let(::add)
                        if (isHttps && h2Browser != null && browserCfH2 == null) {
                            add(h2Browser)
                        } else if (magStb != null) {
                            add(magStb)
                        } else if (lavfClean != null) {
                            add(lavfClean)
                        }
                    }
                    if (isKnownCfHost && isHttps && h2Browser != null && !isTokenizedStalkerUrl && none { it.label == "h2_browser" }) {
                        add(h2Browser)
                    }
                }.distinctBy { it.label }.take(if (isPlaylistChild) 2 else if (isTokenizedStalkerUrl) 3 else 4).ifEmpty { baseProfiles.take(2) }
            } else {
                buildList {
                    if (isTokenizedStalkerUrl) {
                        noAuthOrXua?.let(::add)
                        vlcClean?.let(::add)
                    } else {
                        if (isHttps && browserCfH2 != null) add(browserCfH2)
                        if (isHttps && h2Browser != null && browserCfH2 == null) add(h2Browser)
                        vlcClean?.let(::add)
                        fullStb?.let(::add)
                    }
                }.distinctBy { it.label }.take(if (isTokenizedStalkerUrl) 2 else 3).ifEmpty { baseProfiles.take(2) }
            }
        }

        val retryableHttpCodes = setOf(
            400, 401, 403, 406, 408, 421, 456, 458,
            500, 502, 503, 504, 520, 521, 522, 523, 524, 525, 526,
        )

        var lastThrowable: Throwable? = null
        var lastHttpResp: okhttp3.Response? = null
        var lastHttpUrl: String = startUrl
        var hitRateLimit = false

        var lastHttpHeaders: Map<String, String> = emptyMap()
        var hitCloudflareChallenge = false

        for ((urlIndex, candidateUrl) in candidateUrls.withIndex()) {
            if (hitRateLimit || hitCloudflareChallenge) break
            val profilesToRun = buildProfilesForUrl(candidateUrl, isPrimaryUrl = (urlIndex == 0))
            for ((profileIdx, profile) in profilesToRun.withIndex()) {
                try {
                    val useH2ForThisUrl = profile.useHttp2 && candidateUrl.startsWith("https://", ignoreCase = true)
                    val (resp, finalUrl) = executeOkHttpWithRedirects(
                        startUrl = candidateUrl,
                        headers = profile.headers,
                        rangeHeader = if (profile.sendRange) rangeHeader else null,
                        method = method,
                        useConnectionClose = profile.useConnectionClose,
                        dropCookieOnRedirect = !profile.useSessionCookies,
                        useHttp2 = useH2ForThisUrl,
                        sendIdentityEncoding = profile.sendIdentityEncoding,
                        useSessionCookies = profile.useSessionCookies,
                    )
                    val isCfHdr = StalkerCookieJar.isCloudflareChallengeResponse(
                        code = resp.code,
                        serverHeader = resp.header("Server"),
                        cfRayHeader = resp.header("CF-RAY"),
                        cfMitigatedHeader = resp.header("cf-mitigated"),
                    )
                    val isCfBody = if (!resp.isSuccessful && (resp.code == 403 || resp.code == 503)) {
                        runCatching {
                            StalkerCookieJar.isCloudflareChallengeHtml(resp.peekBody(2048).string())
                        }.getOrDefault(false)
                    } else {
                        false
                    }
                    if (isCfHdr || isCfBody) {
                        lastHitCloudflareRef = true
                        hitCloudflareChallenge = true
                        cookieJarRef?.markCloudflareHost(finalUrl)
                    }
                    if (resp.isSuccessful) {
                        lastHttpResp?.close()
                        return UpstreamResult.OkHttpResp(resp, finalUrl, profile.headers)
                    }
                    lastHttpResp?.close()
                    lastHttpResp = resp
                    lastHttpUrl = finalUrl
                    lastHttpHeaders = profile.headers
                    // On strong Cloudflare JA3/JA4 TLS blocks, fetch HLS playlists & segments through real Chromium WebView!
                    if (hitCloudflareChallenge) {
                        val lowerFinal = finalUrl.lowercase(Locale.US)
                        val isHlsOrSegment = isPlaylistChild ||
                            lowerFinal.contains(".m3u8") ||
                            lowerFinal.contains("output=m3u8") ||
                            lowerFinal.contains("extension=m3u8") ||
                            lowerFinal.contains(".mpd")
                        if (isHlsOrSegment && method == "GET") {
                            val wvResult = runCatching {
                                kotlinx.coroutines.runBlocking {
                                    CloudflareWebViewBridge.fetchBytes(
                                        url = finalUrl,
                                        referer = profile.headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value,
                                        maxBytes = 8 * 1024 * 1024,
                                        timeoutMs = 20_000L,
                                    )
                                }
                            }.getOrNull()
                            if (wvResult != null && wvResult.statusCode in 200..299 && !wvResult.isCloudflareChallenge && wvResult.bodyBytes != null) {
                                resp.close()
                                lastHttpResp?.close()
                                lastHitCloudflareRef = false
                                lastErrorRef.set(null)
                                return UpstreamResult.BytesResp(
                                    code = wvResult.statusCode,
                                    contentType = wvResult.contentType,
                                    bytes = wvResult.bodyBytes,
                                    finalUrl = wvResult.finalUrl,
                                    effectiveHeaders = profile.headers,
                                )
                            }
                        }
                        return UpstreamResult.OkHttpResp(resp, finalUrl, profile.headers)
                    }
                    // Stop immediately on 429 so we never worsen a Cloudflare/server rate limit
                    if (resp.code == 429) {
                        hitRateLimit = true
                        return UpstreamResult.OkHttpResp(resp, finalUrl, profile.headers)
                    }
                    // Stop immediately on 401/404 for tokenized Stalker URLs so PlayerScreen refreshes the token cleanly!
                    if (isTokenizedStalkerUrl && resp.code in setOf(401, 404)) {
                        return UpstreamResult.OkHttpResp(resp, finalUrl, profile.headers)
                    }
                    if (resp.code !in retryableHttpCodes) {
                        return UpstreamResult.OkHttpResp(resp, finalUrl, profile.headers)
                    }
                    // Gentle spacing before retry on 520-526 / 502 / 503 to avoid bot-burst triggers
                    if (resp.code in 502..526 && profileIdx < profilesToRun.lastIndex) {
                        runCatching { Thread.sleep(250L) }
                    }
                } catch (e: Throwable) {
                    lastThrowable = e
                    val retryableErr = e is SocketException ||
                        e is EOFException ||
                        e is ProtocolException ||
                        e is SSLException ||
                        (e.message?.contains("reset", ignoreCase = true) == true) ||
                        (e.message?.contains("unexpected end of stream", ignoreCase = true) == true)
                    if (!retryableErr) {
                        if (urlIndex == candidateUrls.lastIndex) throw e else break
                    }
                }
            }

            // Do NOT retry the same single-use Stalker play_token on a second scheme if the origin already replied
            if (isTokenizedStalkerUrl && lastHttpResp != null) {
                break
            }

            // One final independent Java HttpURLConnection attempt on the primary URL only (skip on 429/CF & tokenized Stalker live URLs that need cookies)
            if (urlIndex == 0 && !hitRateLimit && !hitCloudflareChallenge && !isTokenizedStalkerUrl && lastHttpResp?.code !in setOf(404, 429)) {
                val rawAttempt = runCatching {
                    openRawHttpUrlConnection(
                        startUrl = candidateUrl,
                        userAgent = "VLC/3.0.20 LibVLC/3.0.20",
                        rangeHeader = if (isLikelyVod) rangeHeader else null,
                        method = method,
                    )
                }
                val raw = rawAttempt.getOrNull()
                if (raw != null) {
                    val rawCode = runCatching { raw.conn.responseCode }.getOrDefault(0)
                    if (rawCode in 200..299) {
                        lastHttpResp?.close()
                        return raw
                    }
                    if (rawCode == 429) {
                        hitRateLimit = true
                        return raw
                    }
                    runCatching { raw.stream.close() }
                    runCatching { raw.conn.disconnect() }
                } else if (lastThrowable == null) {
                    lastThrowable = rawAttempt.exceptionOrNull()
                }
            }
        }

        if (lastHttpResp != null) {
            return UpstreamResult.OkHttpResp(lastHttpResp, lastHttpUrl, lastHttpHeaders)
        }
        throw (lastThrowable ?: IllegalStateException("Stream connection failed"))
    }

    private fun executeOkHttpWithRedirects(
        startUrl: String,
        headers: Map<String, String>,
        rangeHeader: String?,
        method: String,
        useConnectionClose: Boolean,
        dropCookieOnRedirect: Boolean = false,
        useHttp2: Boolean = false,
        sendIdentityEncoding: Boolean = true,
        useSessionCookies: Boolean = true,
    ): Pair<okhttp3.Response, String> {
        var currentUrl = startUrl
        val startHost = startUrl.toHttpUrlOrNull()?.host.orEmpty()
        val client = when {
            useHttp2 && useSessionCookies -> h2SessionClient
            useHttp2 -> h2CookielessClient
            useSessionCookies -> streamClient
            else -> cookielessClient
        }

        for (hop in 0..8) {
            val reqBuilder = Request.Builder().url(currentUrl)
            if (method == "HEAD") reqBuilder.head() else reqBuilder.get()

            val currentHost = currentUrl.toHttpUrlOrNull()?.host.orEmpty()
            val crossHost = !currentHost.equals(startHost, true)
            val sameRegistrableDomain = StalkerCookieJar.registrableDomain(currentHost)
                .equals(StalkerCookieJar.registrableDomain(startHost), ignoreCase = true)
            val mergedCookies = linkedMapOf<String, String>()

            val currentIsHttps = currentUrl.startsWith("https://", ignoreCase = true)
            headers.forEach { (k, v) ->
                if (v.isBlank() || k.equals("Connection", true) || k.equals("Accept-Encoding", true)) return@forEach
                // Drop portal-specific auth headers when hopping to a different CDN host
                if (crossHost && (k.equals("Authorization", true) || k.equals("X-User-Agent", true))) {
                    return@forEach
                }
                // Never leak HTTPS-only browser Client Hints / Sec-Fetch headers onto plain HTTP edges
                if (!currentIsHttps && (k.startsWith("Sec-Fetch-", true) || k.startsWith("Sec-CH-UA", true))) {
                    return@forEach
                }
                // Never leak portal cookies/referer to an unrelated third-party CDN domain
                if (crossHost && !sameRegistrableDomain &&
                    (k.equals("Cookie", true) || k.equals("Referer", true))
                ) {
                    return@forEach
                }
                if (k.equals("Cookie", true)) {
                    v.split(';').forEach { part ->
                        val idx = part.indexOf('=')
                        if (idx > 0) {
                            val ck = part.substring(0, idx).trim()
                            val cv = part.substring(idx + 1).trim()
                            if (ck.isNotEmpty() && cv.isNotEmpty()) mergedCookies[ck] = cv
                        }
                    }
                    return@forEach
                }
                reqBuilder.header(k, v)
            }
            // OkHttp skips CookieJar when a manual Cookie header is attached — merge jar cookies explicitly!
            if (useSessionCookies && (!crossHost || sameRegistrableDomain)) {
                val hasActiveJarClearance = cookieJarRef?.hasClearanceCookie(currentUrl) == true
                if (cookieJarRef != null && !hasActiveJarClearance) {
                    // Never send a stale/invalidated cf_clearance copied from old request headers
                    mergedCookies.keys.removeIf { it.equals("cf_clearance", true) }
                }
                cookieJarRef?.getCookieMapFor(currentUrl)?.forEach { (ck, cv) ->
                    if (cv.isNotBlank()) mergedCookies[ck] = cv
                }
            } else if (crossHost && !sameRegistrableDomain && !dropCookieOnRedirect) {
                // Attach only cookies belonging specifically to the target CDN host
                cookieJarRef?.getCookieMapFor(currentUrl)?.forEach { (ck, cv) ->
                    if (cv.isNotBlank()) mergedCookies[ck] = cv
                }
            }
            if (mergedCookies.isNotEmpty()) {
                reqBuilder.header(
                    "Cookie",
                    mergedCookies.entries.joinToString("; ") { (ck, cv) -> "$ck=$cv" },
                )
            }
            if (sendIdentityEncoding) {
                reqBuilder.header("Accept-Encoding", "identity")
            }
            if (useConnectionClose) {
                reqBuilder.header("Connection", "close")
            }
            if (!rangeHeader.isNullOrBlank()) {
                reqBuilder.header("Range", rangeHeader)
            }

            val resp = client.newCall(reqBuilder.build()).execute()
            if (resp.code in setOf(301, 302, 303, 307, 308)) {
                val location = resp.header("Location")
                if (location.isNullOrBlank()) return resp to currentUrl
                resp.close()
                val safeLocation = location.trim().replace(" ", "%20")
                val next = currentUrl.toHttpUrlOrNull()?.resolve(safeLocation)?.toString() ?: safeLocation
                currentUrl = next
                continue
            }
            return resp to currentUrl
        }
        throw IllegalStateException("Too many stream redirects")
    }

    private fun openRawHttpUrlConnection(
        startUrl: String,
        userAgent: String,
        rangeHeader: String?,
        method: String,
    ): UpstreamResult.RawConn {
        var currentUrl = startUrl
        for (hop in 0..8) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                requestMethod = method
                useCaches = false
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Connection", "close")
                if (!rangeHeader.isNullOrBlank()) {
                    setRequestProperty("Range", rangeHeader)
                }
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                runCatching { conn.disconnect() }
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect missing Location header (HTTP $code)")
                }
                val safeLocation = location.trim().replace(" ", "%20")
                currentUrl = currentUrl.toHttpUrlOrNull()?.resolve(safeLocation)?.toString()
                    ?: URL(URL(currentUrl), safeLocation).toString()
                continue
            }
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            return UpstreamResult.RawConn(conn, stream, currentUrl)
        }
        throw IllegalStateException("Too many stream redirects")
    }

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray {
        val baos = java.io.ByteArrayOutputStream(8192)
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val read = runCatching { stream.read(buf, 0, toRead) }.getOrDefault(-1)
            if (read <= 0) break
            baos.write(buf, 0, read)
            total += read
        }
        return baos.toByteArray()
    }

    private fun rewriteHlsPlaylist(
        playlist: String,
        baseUrl: String,
        headers: Map<String, String>,
    ): String {
        val baseHttpUrl = baseUrl.toHttpUrlOrNull()
        val uriAttrRegex = Regex("""URI="([^"]+)"""")

        return playlist.lineSequence().joinToString("\n") { rawLine ->
            val line = rawLine.trim()
            when {
                line.isEmpty() -> rawLine
                line.startsWith("#") -> {
                    uriAttrRegex.replace(rawLine) { match ->
                        val rel = match.groupValues[1].trim().replace(" ", "%20")
                        val abs = baseHttpUrl?.resolve(rel)?.toString() ?: rel
                        val proxied = register(abs, headers, clearError = false, isPlaylistChild = true)
                        """URI="$proxied""""
                    }
                }
                else -> {
                    val safeLine = line.replace(" ", "%20")
                    val abs = baseHttpUrl?.resolve(safeLine)?.toString() ?: safeLine
                    register(abs, headers, clearError = false, isPlaylistChild = true)
                }
            }
        }
    }

    private fun writeSimpleError(out: BufferedOutputStream, code: Int, reason: String, message: String) {
        val body = message.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: text/plain; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        runCatching {
            out.write(headers.toByteArray(Charsets.ISO_8859_1))
            out.write(body)
            out.flush()
        }
    }
}
