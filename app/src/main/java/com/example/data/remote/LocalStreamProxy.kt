package com.example.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Loopback-only (127.0.0.1) HTTP stream relay backed by OkHttp + SmartDns.
 *
 * Ensures BOTH LibVLC and ExoPlayer receive:
 *  - Full Stalker/MAG headers (Cookie: mac=..., X-User-Agent, Authorization: Bearer, Referer, User-Agent)
 *  - SmartDns (Cloudflare/Google DoH fallback for blocked IPTV domains)
 *  - Reliable HTTP 301/302/307/308 redirect following with headers preserved
 *  - Automatic HLS (.m3u8) playlist URL rewriting so every segment carries the required headers
 *  - Exact upstream HTTP/HTML error diagnostics instead of vague "could not open stream" errors
 */
class LocalStreamProxy(baseClient: OkHttpClient) {

    data class ProxyTarget(
        val url: String,
        val headers: Map<String, String>,
    )

    private val streamClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    private val targets = ConcurrentHashMap<String, ProxyTarget>()
    private val insertionOrder = ArrayDeque<String>()
    private val orderLock = Any()

    private val executor: ExecutorService = Executors.newCachedThreadPool()
    private val lastErrorRef = AtomicReference<String?>(null)

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var port: Int = -1

    @Volatile
    private var running: Boolean = false

    val lastUpstreamError: String?
        get() = lastErrorRef.get()

    fun clearLastError() {
        lastErrorRef.set(null)
    }

    @Synchronized
    fun ensureStarted(): Int {
        if (running && serverSocket != null && port > 0) return port
        val socket = ServerSocket(0, 16, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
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
    ): String {
        val clean = url.trim()
        val lower = clean.lowercase(Locale.US)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return clean
        }
        val activePort = runCatching { ensureStarted() }.getOrElse { return clean }
        if (clearError) lastErrorRef.set(null)

        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        storeTarget(id, ProxyTarget(clean, headers))

        val pathOnly = lower.substringBefore('?').substringBefore('#')
        val ext = when {
            pathOnly.endsWith(".m3u8") || lower.contains("output=m3u8") || lower.contains("extension=m3u8") -> "m3u8"
            pathOnly.endsWith(".mpd") -> "mpd"
            pathOnly.endsWith(".mp4") -> "mp4"
            pathOnly.endsWith(".mkv") -> "mkv"
            else -> "ts"
        }
        return "http://127.0.0.1:$activePort/s/$id.$ext"
    }

    private fun storeTarget(id: String, target: ProxyTarget) {
        targets[id] = target
        synchronized(orderLock) {
            insertionOrder.addLast(id)
            while (insertionOrder.size > 300) {
                val old = insertionOrder.removeFirst()
                targets.remove(old)
            }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 30_000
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
            val response = runCatching {
                executeWithRedirects(target.url, target.headers, rangeHeader, method)
            }.getOrElse { err ->
                val host = runCatching { target.url.toHttpUrlOrNull()?.host }.getOrNull().orEmpty()
                val msg = "${err::class.java.simpleName}: ${err.message.orEmpty()}"
                lastErrorRef.compareAndSet(null, if (host.isNotBlank()) "$host — $msg" else msg)
                writeSimpleError(out, 502, "Bad Gateway", msg)
                return
            }

            response.use { resp ->
                val finalUrl = resp.request.url.toString()
                val code = resp.code
                val contentType = resp.header("Content-Type").orEmpty()

                if (!resp.isSuccessful) {
                    val snippet = runCatching {
                        resp.body?.string().orEmpty()
                            .replace(Regex("<[^>]+>"), " ")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                            .take(110)
                    }.getOrDefault("")
                    val host = resp.request.url.host
                    val detail = buildString {
                        append("HTTP $code")
                        if (host.isNotBlank()) append(" ($host)")
                        if (snippet.isNotBlank() && !snippet.equals("null", true)) append(": $snippet")
                    }
                    lastErrorRef.set(detail)
                    writeSimpleError(out, code, resp.message.ifBlank { "Error" }, detail)
                    return
                }

                if (method == "HEAD") {
                    val headOut = buildString {
                        append("HTTP/1.1 $code OK\r\n")
                        append("Content-Type: ${contentType.ifBlank { "video/mp2t" }}\r\n")
                        resp.header("Accept-Ranges")?.let { append("Accept-Ranges: $it\r\n") }
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(headOut.toByteArray(Charsets.ISO_8859_1))
                    out.flush()
                    return
                }

                val body = resp.body ?: run {
                    lastErrorRef.set("Empty stream body from ${resp.request.url.host}")
                    writeSimpleError(out, 502, "Bad Gateway", "Empty body")
                    return
                }

                val buffered = BufferedInputStream(body.byteStream(), 32 * 1024)
                buffered.mark(2048)
                val sniffBytes = ByteArray(1024)
                val sniffLen = buffered.read(sniffBytes).coerceAtLeast(0)
                buffered.reset()
                val headText = String(sniffBytes, 0, sniffLen, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
                val headLower = headText.lowercase(Locale.US)

                val isHtml = headLower.startsWith("<!doctype html") || headLower.startsWith("<html")
                if (isHtml) {
                    val host = resp.request.url.host
                    val msg = if (headLower.contains("cloudflare") || headLower.contains("cf-ray")) {
                        "Blocked by Cloudflare on $host"
                    } else {
                        "Server ($host) returned HTML page instead of live video"
                    }
                    lastErrorRef.set(msg)
                    writeSimpleError(out, 502, "Bad Gateway", msg)
                    return
                }

                val isM3u8 = headText.startsWith("#EXTM3U", ignoreCase = true) ||
                    contentType.contains("mpegurl", ignoreCase = true) ||
                    finalUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)

                if (isM3u8) {
                    val playlistText = buffered.readBytes().toString(Charsets.UTF_8)
                    val rewritten = rewriteHlsPlaylist(playlistText, finalUrl, target.headers)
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

                // Raw live MPEG-TS / video stream pass-through
                val resolvedContentType = when {
                    contentType.isBlank() || contentType.equals("application/octet-stream", true) -> "video/mp2t"
                    else -> contentType
                }
                val contentLen = body.contentLength()
                val headerStr = buildString {
                    append("HTTP/1.1 $code ${resp.message.ifBlank { "OK" }}\r\n")
                    append("Content-Type: $resolvedContentType\r\n")
                    if (contentLen > 0L) append("Content-Length: $contentLen\r\n")
                    resp.header("Content-Range")?.let { append("Content-Range: $it\r\n") }
                    resp.header("Accept-Ranges")?.let { append("Accept-Ranges: $it\r\n") }
                    append("Cache-Control: no-cache\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(headerStr.toByteArray(Charsets.ISO_8859_1))
                out.flush()

                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val read = buffered.read(buffer)
                    if (read == -1) break
                    runCatching {
                        out.write(buffer, 0, read)
                        out.flush()
                    }.onFailure {
                        return
                    }
                }
            }
        }
    }

    private fun executeWithRedirects(
        startUrl: String,
        headers: Map<String, String>,
        rangeHeader: String?,
        method: String,
    ): okhttp3.Response {
        var currentUrl = startUrl
        val startHost = startUrl.toHttpUrlOrNull()?.host.orEmpty()

        for (hop in 0..8) {
            val reqBuilder = Request.Builder().url(currentUrl)
            if (method == "HEAD") reqBuilder.head() else reqBuilder.get()

            val currentHost = currentUrl.toHttpUrlOrNull()?.host.orEmpty()
            headers.forEach { (k, v) ->
                if (v.isBlank() || k.equals("Connection", true)) return@forEach
                // Drop Bearer Authorization when hopping to a different CDN host
                if (k.equals("Authorization", true) && !currentHost.equals(startHost, true)) return@forEach
                reqBuilder.header(k, v)
            }
            if (!rangeHeader.isNullOrBlank()) {
                reqBuilder.header("Range", rangeHeader)
            }

            val resp = streamClient.newCall(reqBuilder.build()).execute()
            if (resp.code in setOf(301, 302, 303, 307, 308)) {
                val location = resp.header("Location")
                resp.close()
                if (location.isNullOrBlank()) return resp
                val next = currentUrl.toHttpUrlOrNull()?.resolve(location)?.toString() ?: location
                currentUrl = next
                continue
            }
            return resp
        }
        throw IllegalStateException("Too many stream redirects")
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
                        val rel = match.groupValues[1]
                        val abs = baseHttpUrl?.resolve(rel)?.toString() ?: rel
                        val proxied = register(abs, headers, clearError = false)
                        """URI="$proxied""""
                    }
                }
                else -> {
                    val abs = baseHttpUrl?.resolve(line)?.toString() ?: line
                    register(abs, headers, clearError = false)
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
