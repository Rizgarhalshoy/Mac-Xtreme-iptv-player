package com.example.ui.player

import android.content.Context
import android.net.Uri
import com.example.data.local.AspectRatioMode
import com.example.data.local.BufferProfile
import com.example.data.local.DecoderMode
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer

object VlcPlayerEngine {

    fun createLibVlc(
        context: Context,
        bufferProfile: BufferProfile,
    ): LibVLC {
        val networkCacheMs = bufferProfile.playbackMs.coerceIn(1000, 6000)
        val options = arrayListOf(
            "--aout=opensles",
            "--no-audio-time-stretch",
            "--network-caching=$networkCacheMs",
            "--live-caching=$networkCacheMs",
            "--file-caching=2000",
            "--clock-jitter=0",
            "--clock-synchro=0",
            "--drop-late-frames",
            "--skip-frames",
            "--rtsp-tcp",
            "--http-reconnect",
            "--avcodec-fast",
            "--avcodec-skiploopfilter=1",
            "--no-stats",
            "--no-snapshot-preview",
        )
        return LibVLC(context.applicationContext, options)
    }

    fun buildMedia(
        libVlc: LibVLC,
        url: String,
        headers: Map<String, String>,
        bufferProfile: BufferProfile,
        decoderMode: DecoderMode,
        isLive: Boolean,
        userAgentOverride: String? = null,
    ): Media {
        val media = Media(libVlc, Uri.parse(url.trim()))

        when (decoderMode) {
            DecoderMode.HW -> {
                media.setHWDecoderEnabled(true, true)
            }
            DecoderMode.HW_PLUS -> {
                // Hardware decoding with automatic software FFmpeg fallback
                media.setHWDecoderEnabled(true, false)
            }
            DecoderMode.SW -> {
                // Pure software FFmpeg decoding (cures black screens on broken MediaCodec devices)
                media.setHWDecoderEnabled(false, false)
                media.addOption(":codec=avcodec,all")
            }
        }

        val networkCacheMs = bufferProfile.playbackMs.coerceIn(1000, 6000)
        media.addOption(":network-caching=$networkCacheMs")
        media.addOption(":live-caching=$networkCacheMs")
        media.addOption(":rtsp-tcp")
        media.addOption(":http-reconnect")
        if (isLive) {
            media.addOption(":http-continuous")
        }

        val isLoopbackProxy = url.trim().startsWith("http://127.0.0.1:", ignoreCase = true)
        if (!isLoopbackProxy) {
            val userAgent = userAgentOverride?.takeIf { it.isNotBlank() }
                ?: headers.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
                ?: "IPTVSmartersPro"
            // Sanitize semicolons/colons in UA only if needed; direct non-proxy HTTP URLs still work
            media.addOption(":http-user-agent=$userAgent")

            val referer = headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
            if (!referer.isNullOrBlank()) {
                media.addOption(":http-referrer=$referer")
            }
        }

        return media
    }

    fun applyAspectRatio(mediaPlayer: MediaPlayer, mode: AspectRatioMode) {
        val scale = when (mode) {
            AspectRatioMode.FIT -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
            AspectRatioMode.FILL -> MediaPlayer.ScaleType.SURFACE_FILL
            AspectRatioMode.ZOOM -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
            AspectRatioMode.RATIO_16_9 -> MediaPlayer.ScaleType.SURFACE_16_9
            AspectRatioMode.RATIO_4_3 -> MediaPlayer.ScaleType.SURFACE_4_3
        }
        runCatching {
            mediaPlayer.videoScale = scale
        }
    }
}
