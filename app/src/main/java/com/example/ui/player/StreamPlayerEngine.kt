package com.example.ui.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.smoothstreaming.SsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import com.example.data.local.BufferProfile
import com.example.data.local.DecoderMode
import com.example.data.remote.PortalUrlHelper
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class ActiveEngine(val shortLabel: String) {
    EXO("EXO"),
}

enum class StreamFormatHint {
    AUTO,
    HLS,
    MPEG_TS,
    DASH,
    RTSP,
    SMOOTH_STREAMING,
    PROGRESSIVE,
}

data class PlaybackAttempt(
    val url: String,
    val formatHint: StreamFormatHint,
    val userAgent: String,
    val useLegacyHttpStack: Boolean = false,
    val label: String = "",
)

data class PlayerTrackOption(
    val id: Int,
    val label: String,
    val isSelected: Boolean,
    val groupIndex: Int = -1,
    val trackIndex: Int = 0,
)

@OptIn(UnstableApi::class)
object StreamPlayerEngine {

    private val alternateUserAgents = listOf(
        "IPTVSmartersPro",
        "VLC/3.0.20 LibVLC/3.0.20",
        "Lavf/60.16.100",
        "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
    )

    fun requiresCookieHeader(headers: Map<String, String>): Boolean {
        return headers.entries.any { it.key.equals("Cookie", ignoreCase = true) && it.value.isNotBlank() }
    }

    fun isVlcOnlyFormat(url: String): Boolean {
        val clean = url.lowercase(Locale.US)
        val pathOnly = clean.substringBefore('?').substringBefore('#')
        return clean.startsWith("rtmp://") ||
            clean.startsWith("rtmps://") ||
            clean.startsWith("mms://") ||
            clean.startsWith("udp://") ||
            clean.startsWith("rtp://") ||
            pathOnly.endsWith(".avi") ||
            pathOnly.endsWith(".flv") ||
            pathOnly.endsWith(".wmv") ||
            pathOnly.endsWith(".divx") ||
            pathOnly.endsWith(".mpg") ||
            pathOnly.endsWith(".mpeg")
    }

    fun detectFormatHint(url: String, isLive: Boolean): StreamFormatHint {
        val clean = url.lowercase(Locale.US)
        val pathOnly = clean.substringBefore('?').substringBefore('#')
        return when {
            clean.startsWith("rtsp://") || clean.startsWith("rtsps://") ->
                StreamFormatHint.RTSP
            pathOnly.endsWith(".ism/manifest") || clean.contains("/manifest(") ->
                StreamFormatHint.SMOOTH_STREAMING
            pathOnly.endsWith(".m3u8") || clean.contains("output=m3u8") || clean.contains("extension=m3u8") ->
                StreamFormatHint.HLS
            pathOnly.endsWith(".mpd") || clean.contains("format=mpd") ->
                StreamFormatHint.DASH
            pathOnly.endsWith(".ts") || clean.contains("output=ts") || clean.contains("extension=ts") ||
                clean.contains("type=m3u_plus") ->
                StreamFormatHint.MPEG_TS
            pathOnly.endsWith(".mp4") || pathOnly.endsWith(".mkv") || pathOnly.endsWith(".avi") ||
                pathOnly.endsWith(".mov") || pathOnly.endsWith(".webm") || pathOnly.endsWith(".m4v") ||
                pathOnly.endsWith(".flv") || pathOnly.endsWith(".wmv") || pathOnly.endsWith(".mpg") ||
                pathOnly.endsWith(".mpeg") || pathOnly.endsWith(".3gp") || pathOnly.endsWith(".ogv") ->
                StreamFormatHint.PROGRESSIVE
            isLive -> StreamFormatHint.AUTO
            else -> StreamFormatHint.AUTO
        }
    }

    fun buildRecoveryAttempts(
        originalUrl: String,
        baseHeaders: Map<String, String>,
        isLive: Boolean,
        maxAttempts: Int = 8,
    ): List<PlaybackAttempt> {
        val cleanOriginal = originalUrl.trim()
        val primaryUa = baseHeaders.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?.takeIf { it.isNotBlank() }
            ?: "IPTVSmartersPro"
        val initialHint = detectFormatHint(cleanOriginal, isLive)
        val hasOneTimeToken = cleanOriginal.contains("play_token=", ignoreCase = true) ||
            cleanOriginal.contains("token=", ignoreCase = true)
        val altUrls = if (hasOneTimeToken) emptyList() else PortalUrlHelper.buildAlternativeLiveUrls(cleanOriginal)

        val attempts = linkedSetOf<PlaybackAttempt>()

        // 1. Primary URL with detected hint
        attempts += PlaybackAttempt(cleanOriginal, initialHint, primaryUa, false, "")

        // 2. Alternative format URLs (.m3u8 <-> .ts, output=, extension=)
        altUrls.forEach { alt ->
            val altHint = detectFormatHint(alt, isLive)
            val label = when (altHint) {
                StreamFormatHint.HLS -> "HLS (.m3u8)"
                StreamFormatHint.MPEG_TS -> "MPEG-TS (.ts)"
                else -> "Alt URL"
            }
            attempts += PlaybackAttempt(alt, altHint, primaryUa, false, label)
        }

        // 3. Explicit HLS / MPEG-TS override on primary URL (fixes extensionless live URLs!)
        if (isLive && initialHint != StreamFormatHint.RTSP && initialHint != StreamFormatHint.SMOOTH_STREAMING) {
            if (initialHint != StreamFormatHint.MPEG_TS) {
                attempts += PlaybackAttempt(cleanOriginal, StreamFormatHint.MPEG_TS, primaryUa, false, "MPEG-TS Mode")
            }
            if (initialHint != StreamFormatHint.HLS) {
                attempts += PlaybackAttempt(cleanOriginal, StreamFormatHint.HLS, primaryUa, false, "HLS Mode")
            }
        }

        // 4. Alternate User-Agents (fixes HTTP 403 / User-Agent blocks)
        val uaToTry = alternateUserAgents.filterNot { it.equals(primaryUa, ignoreCase = true) }
        uaToTry.take(2).forEach { ua ->
            val shortName = when {
                ua.startsWith("VLC", true) -> "VLC Agent"
                ua.startsWith("Lavf", true) -> "FFmpeg Agent"
                ua.startsWith("IPTVSmarters", true) -> "Smarters Agent"
                else -> "Browser Agent"
            }
            attempts += PlaybackAttempt(cleanOriginal, initialHint, ua, false, shortName)
        }

        // 5. Legacy HttpURLConnection stack (fixes non-standard HTTP/1.0 IPTV servers)
        if (!cleanOriginal.startsWith("rtsp", ignoreCase = true)) {
            attempts += PlaybackAttempt(cleanOriginal, initialHint, primaryUa, true, "Compat HTTP")
        }

        // 6. Alternate http <-> https scheme (no TLS bypass)
        if (!hasOneTimeToken) {
            PortalUrlHelper.toggleHttpScheme(cleanOriginal)?.let { toggled ->
                val schemeLabel = if (toggled.startsWith("https://", true)) "HTTPS" else "HTTP"
                attempts += PlaybackAttempt(toggled, detectFormatHint(toggled, isLive), primaryUa, false, schemeLabel)
            }
        }

        return attempts.toList().take(maxAttempts)
    }

    fun sanitizeHeaders(baseHeaders: Map<String, String>, userAgent: String): Map<String, String> {
        val cleaned = linkedMapOf<String, String>()
        baseHeaders.forEach { (k, v) ->
            // Drop hop-by-hop Connection header (breaks Cloudflare / HTTP/2 proxies!)
            if (k.equals("Connection", ignoreCase = true) ||
                k.equals("User-Agent", ignoreCase = true) ||
                v.isBlank()
            ) {
                return@forEach
            }
            cleaned[k] = v
        }
        cleaned["User-Agent"] = userAgent
        cleaned["Accept-Encoding"] = "identity"
        if (cleaned.keys.none { it.equals("Accept", ignoreCase = true) }) {
            cleaned["Accept"] = "*/*"
        }
        return cleaned
    }

    fun buildPlayer(
        context: Context,
        okHttpClient: OkHttpClient,
        bufferProfile: BufferProfile,
        decoderMode: DecoderMode,
        attempt: PlaybackAttempt,
        baseHeaders: Map<String, String>,
        initialPositionMs: Long,
        isLive: Boolean,
    ): ExoPlayer {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                bufferProfile.minMs,
                bufferProfile.maxMs,
                bufferProfile.playbackMs,
                (bufferProfile.playbackMs * 2).coerceAtMost(bufferProfile.maxMs),
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val extensionMode = when (decoderMode) {
            DecoderMode.SW -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            DecoderMode.HW_PLUS -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            DecoderMode.HW -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
        }
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(extensionMode)
            .setEnableDecoderFallback(true)
            .setEnableAudioFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(false)

        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setMaxVideoSize(8192, 4320)
                .setMaxVideoFrameRate(120)
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .setAllowVideoNonSeamlessAdaptiveness(true)
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedSampleRateAdaptiveness(true)
                .setAllowAudioMixedChannelCountAdaptiveness(true)
                .setTunnelingEnabled(false)
                .build()
        }

        val isLoopback = attempt.url.startsWith("http://127.0.0.1:", ignoreCase = true)
        val lowerAttempt = attempt.url.lowercase(Locale.US)
        val isPlayPhpDirect = !isLoopback && (
            lowerAttempt.contains("/play/live.php") ||
                lowerAttempt.contains("/play/movie.php") ||
                lowerAttempt.contains("/play/series.php") ||
                lowerAttempt.contains("/streaming/clients_live.php") ||
                lowerAttempt.contains("/live/play/") ||
                lowerAttempt.contains("play_token=") ||
                lowerAttempt.contains("token=")
            )
        val jar = okHttpClient.cookieJar as? com.example.data.remote.StalkerCookieJar
        val effectiveBaseHeaders = if (!isLoopback && jar != null) {
            jar.applyFreshSessionToHeaders(attempt.url, baseHeaders)
        } else {
            baseHeaders
        }
        val hasCfClearance = effectiveBaseHeaders.entries.any {
            it.key.equals("Cookie", true) && it.value.contains("cf_clearance=", true)
        }
        val verifiedJarUa = if (!isLoopback && hasCfClearance) jar?.getVerifiedUserAgent(attempt.url) else null
        val effectiveAttemptUa = verifiedJarUa?.takeIf { it.isNotBlank() } ?: attempt.userAgent
        val isCleanUaFallback = isPlayPhpDirect &&
            (attempt.label == "VLC Agent" || attempt.label == "FFmpeg Agent" || attempt.label == "Compat HTTP")
        val headers = when {
            isLoopback -> mapOf("User-Agent" to attempt.userAgent, "Accept" to "*/*")
            isPlayPhpDirect -> linkedMapOf("User-Agent" to attempt.userAgent, "Accept" to "*/*").apply {
                if (!isCleanUaFallback) {
                    effectiveBaseHeaders.entries.firstOrNull { it.key.equals("Cookie", true) && it.value.isNotBlank() }?.let {
                        put("Cookie", it.value)
                    }
                }
            }
            else -> sanitizeHeaders(effectiveBaseHeaders, effectiveAttemptUa)
        }
        val resolvedUa = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: effectiveAttemptUa

        val useKeepAlivePool = !isLoopback && !isPlayPhpDirect && (
            hasCfClearance ||
                attempt.formatHint == StreamFormatHint.HLS ||
                attempt.formatHint == StreamFormatHint.DASH ||
                attempt.url.startsWith("https://", true)
            )
        val dataSourceFactory: DataSource.Factory = if (attempt.useLegacyHttpStack) {
            DefaultHttpDataSource.Factory()
                .setUserAgent(resolvedUa)
                .setDefaultRequestProperties(headers)
                .setConnectTimeoutMs(12_000)
                .setReadTimeoutMs(30_000)
                .setAllowCrossProtocolRedirects(true)
        } else {
            val exoHttpClient = okHttpClient.newBuilder()
                .apply {
                    if (isCleanUaFallback) {
                        cookieJar(okhttp3.CookieJar.NO_COOKIES)
                    }
                }
                .protocols(
                    if (!isPlayPhpDirect && hasCfClearance && attempt.url.startsWith("https://", true)) {
                        listOf(Protocol.HTTP_2, Protocol.HTTP_1_1)
                    } else {
                        listOf(Protocol.HTTP_1_1)
                    }
                )
                .connectionPool(
                    if (useKeepAlivePool) ConnectionPool(4, 20, TimeUnit.SECONDS)
                    else ConnectionPool(0, 1, TimeUnit.SECONDS)
                )
                .retryOnConnectionFailure(true)
                .build()
            OkHttpDataSource.Factory(exoHttpClient)
                .setUserAgent(resolvedUa)
                .setDefaultRequestProperties(headers)
        }

        // Boosted extractors for messy live MPEG-TS streams (larger sync search window + DTS/AC3 flags)
        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS or
                    DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS
            )
            .setTsExtractorTimestampSearchBytes(TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES * 10)

        // Fail fast on loopback proxy errors, Cloudflare 403/503, expired tokens (401/404), 429, and origin 520-526
        // so PlayerScreen immediately triggers auto-verification / Stalker token refresh instead of stalling on black screen!
        val errorPolicy = object : DefaultLoadErrorHandlingPolicy(if (isLoopback) 0 else 2) {
            override fun getRetryDelayMsFor(loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val ex = loadErrorInfo.exception
                if (ex is HttpDataSource.InvalidResponseCodeException) {
                    if (ex.responseCode in setOf(400, 401, 403, 404, 429, 456, 458, 502, 503, 520, 521, 522, 523, 524, 525, 526)) {
                        return C.TIME_UNSET
                    }
                }
                if (isLoopback) return C.TIME_UNSET
                return super.getRetryDelayMsFor(loadErrorInfo)
            }
        }

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(Uri.parse(attempt.url))
        when (attempt.formatHint) {
            StreamFormatHint.HLS -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            StreamFormatHint.DASH -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            StreamFormatHint.MPEG_TS -> mediaItemBuilder.setMimeType(MimeTypes.VIDEO_MP2T)
            StreamFormatHint.SMOOTH_STREAMING -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_SS)
            StreamFormatHint.RTSP,
            StreamFormatHint.AUTO,
            StreamFormatHint.PROGRESSIVE -> Unit
        }
        val mediaItem = mediaItemBuilder.build()

        val mediaSource: MediaSource = when (attempt.formatHint) {
            StreamFormatHint.HLS -> HlsMediaSource.Factory(dataSourceFactory)
                .setAllowChunklessPreparation(true)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)

            StreamFormatHint.DASH -> DashMediaSource.Factory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)

            StreamFormatHint.RTSP -> RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)
                .setTimeoutMs(12_000L)
                .createMediaSource(mediaItem)

            StreamFormatHint.SMOOTH_STREAMING -> SsMediaSource.Factory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)

            StreamFormatHint.MPEG_TS -> ProgressiveMediaSource.Factory(dataSourceFactory, extractorsFactory)
                .setLoadErrorHandlingPolicy(errorPolicy)
                .createMediaSource(mediaItem)

            StreamFormatHint.AUTO, StreamFormatHint.PROGRESSIVE ->
                DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                    .setLoadErrorHandlingPolicy(errorPolicy)
                    .createMediaSource(mediaItem)
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                setMediaSource(mediaSource)
                if (initialPositionMs > 0L && !isLive) {
                    seekTo(initialPositionMs)
                }
                playWhenReady = true
                prepare()
            }
    }

    fun describePlaybackError(error: PlaybackException): String {
        val cause = error.cause
        if (cause is HttpDataSource.InvalidResponseCodeException) {
            return when (cause.responseCode) {
                401 -> "HTTP 401 — Unauthorized (check account or MAC)"
                403 -> "HTTP 403 — Access denied (IP/User-Agent blocked or token expired)"
                404 -> "HTTP 404 — Channel stream offline or link expired"
                429 -> "HTTP 429 — Server rate-limited requests (wait a few seconds and tap Retry)"
                456, 458 -> "HTTP ${cause.responseCode} — Provider session limit or geo-block"
                in 520..526 -> {
                    val uri = cause.dataSpec.uri
                    val hostPath = buildString {
                        uri.host?.let { append(it) }
                        uri.encodedPath?.take(40)?.let { append(it) }
                    }
                    if (hostPath.isNotBlank()) {
                        "Origin server error HTTP ${cause.responseCode} ($hostPath) — Server closed or rejected request"
                    } else {
                        "Origin server error HTTP ${cause.responseCode} — Server closed or rejected request"
                    }
                }
                in 500..599 -> "HTTP ${cause.responseCode} — Server error"
                else -> "HTTP ${cause.responseCode} — ${error.errorCodeName}"
            }
        }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
                "Network connection failed (server unreachable)"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Connection timed out (stream slow or offline)"
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED ->
                "HTTP stream blocked by system policy"
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
                "Unsupported stream format — trying alternate mode"
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED ->
                "Codec not supported by hardware — try SW Mode"
            else -> {
                val rootMsg = cause?.message?.takeIf { it.isNotBlank() }
                if (rootMsg != null) "${error.errorCodeName}: $rootMsg" else error.errorCodeName
            }
        }
    }
}
