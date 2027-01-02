package com.example.ui.player

import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.local.AspectRatioMode
import com.example.data.local.BufferProfile
import com.example.data.local.DecoderMode
import dev.jdtech.mpv.MPVLib
import java.util.Locale

class MpvPlayerController(internal val mpv: MPVLib) {

    fun play() {
        runCatching { mpv.setPropertyBoolean("pause", false) }
    }

    fun pause() {
        runCatching { mpv.setPropertyBoolean("pause", true) }
    }

    fun togglePlayPause() {
        runCatching {
            val paused = mpv.getPropertyBoolean("pause") ?: false
            mpv.setPropertyBoolean("pause", !paused)
        }
    }

    fun seekTo(positionMs: Long) {
        val seconds = (positionMs.coerceAtLeast(0L) / 1000.0).toString()
        runCatching { mpv.command(arrayOf("seek", seconds, "absolute")) }
    }

    fun selectAudioTrack(trackId: Int) {
        runCatching { mpv.setPropertyInt("aid", trackId) }
    }

    fun selectSubtitleTrack(trackId: Int) {
        runCatching { mpv.setPropertyInt("sid", trackId) }
    }

    fun disableSubtitles() {
        runCatching { mpv.setPropertyString("sid", "no") }
    }

    fun applyAspectRatio(mode: AspectRatioMode) {
        runCatching {
            when (mode) {
                AspectRatioMode.FIT -> {
                    mpv.setPropertyString("keepaspect", "yes")
                    mpv.setPropertyString("video-aspect-override", "-1")
                    mpv.setPropertyDouble("panscan", 0.0)
                }
                AspectRatioMode.FILL -> {
                    mpv.setPropertyString("keepaspect", "no")
                    mpv.setPropertyString("video-aspect-override", "-1")
                    mpv.setPropertyDouble("panscan", 0.0)
                }
                AspectRatioMode.ZOOM -> {
                    mpv.setPropertyString("keepaspect", "yes")
                    mpv.setPropertyString("video-aspect-override", "-1")
                    mpv.setPropertyDouble("panscan", 1.0)
                }
                AspectRatioMode.RATIO_16_9 -> {
                    mpv.setPropertyString("keepaspect", "yes")
                    mpv.setPropertyString("video-aspect-override", "16:9")
                    mpv.setPropertyDouble("panscan", 0.0)
                }
                AspectRatioMode.RATIO_4_3 -> {
                    mpv.setPropertyString("keepaspect", "yes")
                    mpv.setPropertyString("video-aspect-override", "4:3")
                    mpv.setPropertyDouble("panscan", 0.0)
                }
            }
        }
    }

    fun applyDecoderMode(decoderMode: DecoderMode, useTextureView: Boolean = false) {
        val hwdec = when (decoderMode) {
            DecoderMode.HW_PLUS -> if (useTextureView) "mediacodec-copy,auto-safe" else "mediacodec,mediacodec-copy,auto-safe"
            DecoderMode.HW -> if (useTextureView) "mediacodec-copy,auto-safe" else "mediacodec,auto-safe"
            DecoderMode.SW -> "no"
        }
        runCatching {
            mpv.setPropertyString("hwdec", hwdec)
        }
    }
}

@Composable
fun MpvPlayerSurface(
    url: String,
    headers: Map<String, String>,
    userAgentOverride: String?,
    bufferProfile: BufferProfile,
    decoderMode: DecoderMode,
    aspectRatioMode: AspectRatioMode,
    useTextureView: Boolean,
    isLive: Boolean,
    initialPositionMs: Long,
    reloadKey: Int,
    onControllerReady: (MpvPlayerController) -> Unit,
    onIsPlayingChanged: (Boolean) -> Unit,
    onBufferingChanged: (Boolean) -> Unit,
    onVideoFrameReady: () -> Unit,
    onResolutionChanged: (width: Int, height: Int) -> Unit,
    onTimeChanged: (positionMs: Long, durationMs: Long) -> Unit,
    onTracksUpdated: (audio: List<PlayerTrackOption>, subtitles: List<PlayerTrackOption>) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
    onFpsChanged: (Double) -> Unit = {},
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val latestIsPlaying by rememberUpdatedState(onIsPlayingChanged)
    val latestBuffering by rememberUpdatedState(onBufferingChanged)
    val latestFrameReady by rememberUpdatedState(onVideoFrameReady)
    val latestResolution by rememberUpdatedState(onResolutionChanged)
    val latestFps by rememberUpdatedState(onFpsChanged)
    val latestTime by rememberUpdatedState(onTimeChanged)
    val latestTracks by rememberUpdatedState(onTracksUpdated)
    val latestError by rememberUpdatedState(onError)
    val latestControllerReady by rememberUpdatedState(onControllerReady)
    val latestAspect by rememberUpdatedState(aspectRatioMode)

    var surfaceAttached by remember { mutableStateOf(false) }
    var activeSurface by remember { mutableStateOf<Surface?>(null) }

    val mpvState = remember(bufferProfile) {
        runCatching {
            val mpv = MPVLib.create(context.applicationContext)
                ?: error("MPVLib returned null during initialization")
            val hwdec = when (decoderMode) {
                DecoderMode.HW_PLUS -> if (useTextureView) "mediacodec-copy,auto-safe" else "mediacodec,mediacodec-copy,auto-safe"
                DecoderMode.HW -> if (useTextureView) "mediacodec-copy,auto-safe" else "mediacodec,auto-safe"
                DecoderMode.SW -> "no"
            }
            val cacheBytes = when (bufferProfile) {
                BufferProfile.LOW_LATENCY -> 24 * 1024 * 1024
                BufferProfile.NORMAL -> 64 * 1024 * 1024
                BufferProfile.STABLE -> 128 * 1024 * 1024
                BufferProfile.ULTRA_4K -> 220 * 1024 * 1024
            }
            val readaheadSecs = when (bufferProfile) {
                BufferProfile.LOW_LATENCY -> "8"
                BufferProfile.NORMAL -> "20"
                BufferProfile.STABLE -> "40"
                BufferProfile.ULTRA_4K -> "60"
            }
            // Universal video output: lowest-res legacy formats up to 4K HDR / HEVC / AV1
            mpv.setOptionString("vo", "gpu")
            mpv.setOptionString("gpu-context", "android")
            mpv.setOptionString("opengl-es", "yes")
            mpv.setOptionString("hwdec", hwdec)
            mpv.setOptionString("hwdec-codecs", "all")
            mpv.setOptionString("vd-lavc-threads", "0")
            mpv.setOptionString("vd-lavc-fast", "yes")
            mpv.setOptionString("vd-lavc-skiploopfilter", "nonref")
            mpv.setOptionString("video-sync", "audio")
            mpv.setOptionString("framedrop", "vo")
            mpv.setOptionString("profile", "fast")
            // Safe tone mapping across low-end GPUs, TV boxes, and non-HDR displays
            mpv.setOptionString("tone-mapping", "auto")
            mpv.setOptionString("hdr-compute-peak", "no")
            mpv.setOptionString("dither-depth", "auto")
            // Audio engine (PCM, AC3, EAC3, DTS, AAC, MP3, Opus, Vorbis, FLAC)
            mpv.setOptionString("ao", "audiotrack,opensles")
            mpv.setOptionString("audio-buffer", "0.2")
            mpv.setOptionString("audio-pitch-correction", "yes")
            mpv.setOptionString("force-window", "yes")
            mpv.setOptionString("keep-open", "no")
            mpv.setOptionString("ytdl", "no")
            mpv.setOptionString("sub-auto", "fuzzy")
            mpv.setOptionString("sub-fix-timing", "yes")
            mpv.setOptionString("blend-subtitles", "no")
            // Streaming resilience: MPEG-TS, HLS, DASH, RTSP/TCP, RTMP, FLV, AVI, MKV, MP4, WebM, MMS, UDP
            mpv.setOptionString("cache", "yes")
            mpv.setOptionString("cache-pause", "yes")
            mpv.setOptionString("cache-pause-wait", "0.5")
            mpv.setOptionString("cache-on-disk", "no")
            mpv.setOptionString("demuxer-readahead-secs", readaheadSecs)
            mpv.setOptionString("demuxer-max-bytes", "$cacheBytes")
            mpv.setOptionString("demuxer-max-back-bytes", "${cacheBytes / 2}")
            mpv.setOptionString("demuxer-lavf-probesize", "5000000")
            mpv.setOptionString("demuxer-lavf-analyzeduration", "3")
            // Only demuxer flags belong in demuxer-lavf-o (protocol reconnect options break HLS/MP4/proxy!)
            mpv.setOptionString("demuxer-lavf-o", "fflags=+genpts+discardcorrupt+igndts")
            mpv.setOptionString("hls-bitrate", "max")
            mpv.setOptionString("rtsp-transport", "tcp")
            mpv.setOptionString("network-timeout", "15")
            mpv.init()
            mpv.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            mpv.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            mpv.observeProperty("core-idle", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
            mpv.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            mpv.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            mpv.observeProperty("container-fps", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
            mpv.observeProperty("video-params/w", MPVLib.MpvFormat.MPV_FORMAT_INT64)
            mpv.observeProperty("video-params/h", MPVLib.MpvFormat.MPV_FORMAT_INT64)
            mpv.requestLogMessages("error")
            mpv
        }
    }

    val mpv = mpvState.getOrNull()
    val mpvAlive = remember(mpv) { booleanArrayOf(mpv != null) }

    LaunchedEffect(mpvState.exceptionOrNull()) {
        mpvState.exceptionOrNull()?.let { err ->
            latestError("mpv init failed: ${err.message ?: err::class.java.simpleName}")
        }
    }

    val controller = remember(mpv) { mpv?.let(::MpvPlayerController) }

    LaunchedEffect(controller) {
        if (controller != null) latestControllerReady(controller)
    }

    LaunchedEffect(controller, aspectRatioMode) {
        controller?.applyAspectRatio(aspectRatioMode)
    }

    LaunchedEffect(controller, decoderMode, useTextureView) {
        controller?.applyDecoderMode(decoderMode, useTextureView)
    }

    // Track last error log from libmpv
    val lastMpvLogError = remember { mutableStateOf<String?>(null) }

    DisposableEffect(mpv) {
        if (mpv == null) return@DisposableEffect onDispose {}
        surfaceAttached = false
        mpvAlive[0] = true

        var lastPosMs = 0L
        var lastDurMs = 0L
        var lastW = 0
        var lastH = 0
        var notifiedFrame = false
        var isDisposed = false

        fun readTracks() {
            val count = runCatching { mpv.getPropertyInt("track-list/count") }.getOrNull() ?: 0
            val audio = mutableListOf<PlayerTrackOption>()
            val subs = mutableListOf<PlayerTrackOption>()
            for (i in 0 until count) {
                val type = mpv.getPropertyString("track-list/$i/type").orEmpty()
                val id = mpv.getPropertyInt("track-list/$i/id") ?: continue
                val selected = mpv.getPropertyBoolean("track-list/$i/selected") ?: false
                val title = mpv.getPropertyString("track-list/$i/title").orEmpty()
                val lang = mpv.getPropertyString("track-list/$i/lang").orEmpty()
                val codec = mpv.getPropertyString("track-list/$i/codec").orEmpty().uppercase(Locale.US)
                val baseLabel = listOf(title, lang).filter { it.isNotBlank() }.joinToString(" • ")
                    .ifBlank { "Track $id" }
                val label = if (codec.isNotBlank()) "$baseLabel ($codec)" else baseLabel
                when (type) {
                    "audio" -> audio += PlayerTrackOption(id = id, label = label, isSelected = selected)
                    "sub" -> subs += PlayerTrackOption(id = id, label = label, isSelected = selected)
                }
            }
            latestTracks(audio, subs)
        }

        val logObserver = object : MPVLib.LogObserver {
            override fun logMessage(prefix: String, level: Int, text: String) {
                if (isDisposed) return
                if (level <= MPVLib.MpvLogLevel.MPV_LOG_LEVEL_ERROR) {
                    val clean = text.trim()
                    // Ignore subtitle & benign abort/cancel write errors triggered during channel zapping or stream replacement
                    val isBenign = clean.contains("subtitle", ignoreCase = true) ||
                        clean.contains("aborted", ignoreCase = true) ||
                        clean.contains("interrupted", ignoreCase = true)
                    if (clean.isNotBlank() && !isBenign) {
                        lastMpvLogError.value = clean.take(180)
                    }
                }
            }
        }

        val observer = object : MPVLib.EventObserver {
            override fun event(eventId: Int) {
                mainHandler.post {
                    if (isDisposed) return@post
                    when (eventId) {
                        MPVLib.MpvEvent.MPV_EVENT_START_FILE -> {
                            lastMpvLogError.value = null
                            notifiedFrame = false
                            lastW = 0
                            lastH = 0
                            lastPosMs = 0L
                            lastDurMs = 0L
                            latestBuffering(true)
                        }
                        MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> {
                            latestBuffering(false)
                            controller?.applyAspectRatio(latestAspect)
                            readTracks()
                        }
                        MPVLib.MpvEvent.MPV_EVENT_VIDEO_RECONFIG -> {
                            val w = runCatching { mpv.getPropertyInt("video-params/w") }.getOrNull() ?: 0
                            val h = runCatching { mpv.getPropertyInt("video-params/h") }.getOrNull() ?: 0
                            if (w > 0 && h > 0) {
                                lastW = w
                                lastH = h
                                latestResolution(w, h)
                                if (!notifiedFrame) {
                                    notifiedFrame = true
                                    latestFrameReady()
                                }
                            }
                        }
                        MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                            latestBuffering(false)
                            if (lastW > 0 && lastH > 0 && !notifiedFrame) {
                                notifiedFrame = true
                                latestFrameReady()
                            }
                        }
                        MPVLib.MpvEvent.MPV_EVENT_AUDIO_RECONFIG -> {
                            readTracks()
                        }
                    }
                }
            }

            override fun eventEndFile(reason: Int, error: Int) {
                mainHandler.post {
                    if (isDisposed) return@post
                    if (reason == MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR || error < 0) {
                        val detail = lastMpvLogError.value
                            ?: "mpv could not open or decode this stream (code $error)"
                        latestError(detail)
                    }
                }
            }

            override fun eventProperty(property: String, value: Boolean) {
                mainHandler.post {
                    if (isDisposed) return@post
                    when (property) {
                        "pause" -> latestIsPlaying(!value)
                        "paused-for-cache" -> latestBuffering(value)
                    }
                }
            }

            override fun eventProperty(property: String, value: Long) {
                mainHandler.post {
                    if (isDisposed) return@post
                    when (property) {
                        "video-params/w" -> {
                            lastW = value.toInt()
                            if (lastW > 0 && lastH > 0) {
                                latestResolution(lastW, lastH)
                                if (!notifiedFrame) {
                                    notifiedFrame = true
                                    latestFrameReady()
                                }
                            }
                        }
                        "video-params/h" -> {
                            lastH = value.toInt()
                            if (lastW > 0 && lastH > 0) {
                                latestResolution(lastW, lastH)
                                if (!notifiedFrame) {
                                    notifiedFrame = true
                                    latestFrameReady()
                                }
                            }
                        }
                    }
                }
            }

            override fun eventProperty(property: String, value: Double) {
                mainHandler.post {
                    if (isDisposed) return@post
                    when (property) {
                        "time-pos" -> {
                            lastPosMs = (value * 1000.0).toLong().coerceAtLeast(0L)
                            latestTime(lastPosMs, lastDurMs)
                            if (lastPosMs > 200L && lastW > 0 && !notifiedFrame) {
                                notifiedFrame = true
                                latestFrameReady()
                            }
                        }
                        "duration" -> {
                            lastDurMs = (value * 1000.0).toLong().coerceAtLeast(0L)
                            latestTime(lastPosMs, lastDurMs)
                        }
                        "container-fps" -> {
                            if (value in 1.0..240.0) {
                                latestFps(value)
                            }
                        }
                    }
                }
            }
        }

        mpv.addLogObserver(logObserver)
        mpv.addObserver(observer)

        onDispose {
            isDisposed = true
            mpvAlive[0] = false
            mainHandler.removeCallbacksAndMessages(null)
            runCatching { mpv.command(arrayOf("stop")) }
            runCatching { mpv.removeObserver(observer) }
            runCatching { mpv.removeLogObserver(logObserver) }
            runCatching { mpv.detachSurface() }
            runCatching { mpv.destroy() }
        }
    }

    // Load stream once surface is attached
    LaunchedEffect(mpv, url, reloadKey, surfaceAttached, userAgentOverride) {
        if (mpv == null || !surfaceAttached || url.isBlank()) return@LaunchedEffect
        lastMpvLogError.value = null
        latestBuffering(true)
        latestIsPlaying(true)

        val cleanUrl = url.trim()
        val isLoopbackProxy = cleanUrl.startsWith("http://127.0.0.1:", ignoreCase = true)

        runCatching {
            // Always clear previous list safely using change-list (avoids comma-splitting bugs in cookies/headers)
            runCatching { mpv.command(arrayOf("change-list", "http-header-fields", "clr", "")) }
            if (!isLoopbackProxy) {
                val lowerUrl = cleanUrl.lowercase(Locale.US)
                val isPlayPhp = lowerUrl.contains("/play/live.php") ||
                    lowerUrl.contains("/play/movie.php") ||
                    lowerUrl.contains("/play/series.php") ||
                    lowerUrl.contains("/streaming/clients_live.php") ||
                    lowerUrl.contains("/live/play/") ||
                    lowerUrl.contains("play_token=") ||
                    lowerUrl.contains("token=")
                val ua = userAgentOverride?.takeIf { it.isNotBlank() }
                    ?: headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                    ?: "VLC/3.0.20 LibVLC/3.0.20"
                mpv.setPropertyString("user-agent", ua)

                val referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value.orEmpty()
                mpv.setPropertyString("referrer", referer)

                headers.entries
                    .filterNot { (k, v) ->
                        v.isBlank() ||
                            k.equals("User-Agent", true) ||
                            k.equals("Referer", true) ||
                            k.equals("Connection", true) ||
                            k.equals("Accept-Encoding", true) ||
                            (isPlayPhp && (k.equals("Authorization", true) || k.equals("X-User-Agent", true)))
                    }
                    .forEach { (k, v) ->
                        runCatching {
                            mpv.command(arrayOf("change-list", "http-header-fields", "append", "$k: $v"))
                        }
                    }
            } else {
                mpv.setPropertyString("referrer", "")
            }

            if (!isLive && initialPositionMs > 0L) {
                mpv.setPropertyString("start", "${initialPositionMs / 1000.0}")
            } else {
                mpv.setPropertyString("start", "none")
            }

            mpv.setPropertyBoolean("pause", false)
            mpv.command(arrayOf("loadfile", cleanUrl, "replace"))
            controller?.applyAspectRatio(aspectRatioMode)
        }.onFailure { err ->
            latestError(err.message ?: "mpv failed to start stream")
        }
    }

    AndroidView(
        factory = { ctx ->
            FrameLayout(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
        },
        update = { container ->
            val currentMpv = mpv ?: return@AndroidView
            val currentTag = "${if (useTextureView) "tex" else "srf"}_${System.identityHashCode(currentMpv)}"
            if (container.tag == currentTag && container.childCount > 0) return@AndroidView

            container.removeAllViews()
            container.tag = currentTag
            surfaceAttached = false

            if (useTextureView) {
                val tv = TextureView(container.context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                            if (!mpvAlive[0]) return
                            activeSurface?.release()
                            val surface = Surface(st)
                            activeSurface = surface
                            runCatching {
                                currentMpv.attachSurface(surface)
                                currentMpv.setPropertyString("android-surface-size", "${width}x${height}")
                            }
                            surfaceAttached = true
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                            if (!mpvAlive[0]) return
                            runCatching {
                                currentMpv.setPropertyString("android-surface-size", "${width}x${height}")
                            }
                        }

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            surfaceAttached = false
                            if (mpvAlive[0]) {
                                runCatching { currentMpv.detachSurface() }
                            }
                            activeSurface?.release()
                            activeSurface = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    }
                }
                container.addView(tv)
            } else {
                val sv = SurfaceView(container.context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            if (!mpvAlive[0]) return
                            runCatching { currentMpv.attachSurface(holder.surface) }
                            surfaceAttached = true
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            if (!mpvAlive[0]) return
                            runCatching {
                                currentMpv.setPropertyString("android-surface-size", "${width}x${height}")
                            }
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            surfaceAttached = false
                            if (mpvAlive[0]) {
                                runCatching { currentMpv.detachSurface() }
                            }
                        }
                    })
                }
                container.addView(sv)
            }
        },
        modifier = modifier,
    )
}
