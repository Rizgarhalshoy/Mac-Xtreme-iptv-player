package com.example.ui.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.local.AspectRatioMode
import com.example.data.local.BufferProfile
import com.example.data.local.DecoderMode
import kotlinx.coroutines.delay
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IVLCVout
import org.videolan.libvlc.util.VLCVideoLayout

class VlcPlayerController(internal val mediaPlayer: MediaPlayer) {
    fun play() {
        runCatching { mediaPlayer.play() }
    }

    fun pause() {
        runCatching { mediaPlayer.pause() }
    }

    fun togglePlayPause() {
        runCatching {
            if (mediaPlayer.isPlaying) mediaPlayer.pause() else mediaPlayer.play()
        }
    }

    fun isPlaying(): Boolean = runCatching { mediaPlayer.isPlaying }.getOrDefault(false)

    fun currentPositionMs(): Long = runCatching { mediaPlayer.time.coerceAtLeast(0L) }.getOrDefault(0L)

    fun durationMs(): Long = runCatching { mediaPlayer.length.coerceAtLeast(0L) }.getOrDefault(0L)

    fun seekTo(positionMs: Long) {
        runCatching {
            mediaPlayer.time = positionMs.coerceAtLeast(0L)
        }
    }

    fun selectAudioTrack(trackId: Int) {
        runCatching { mediaPlayer.setAudioTrack(trackId) }
    }

    fun selectSubtitleTrack(trackId: Int) {
        runCatching { mediaPlayer.setSpuTrack(trackId) }
    }

    fun disableSubtitles() {
        runCatching { mediaPlayer.setSpuTrack(-1) }
    }
}

@Composable
fun VlcPlayerSurface(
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
    onControllerReady: (VlcPlayerController) -> Unit,
    onIsPlayingChanged: (Boolean) -> Unit,
    onBufferingChanged: (Boolean) -> Unit,
    onVideoFrameReady: () -> Unit,
    onResolutionChanged: (width: Int, height: Int) -> Unit,
    onTimeChanged: (positionMs: Long, durationMs: Long) -> Unit,
    onTracksUpdated: (audio: List<PlayerTrackOption>, subtitles: List<PlayerTrackOption>) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val currentOnIsPlaying = rememberUpdatedState(onIsPlayingChanged)
    val currentOnBuffering = rememberUpdatedState(onBufferingChanged)
    val currentOnVideoReady = rememberUpdatedState(onVideoFrameReady)
    val currentOnResolution = rememberUpdatedState(onResolutionChanged)
    val currentOnTime = rememberUpdatedState(onTimeChanged)
    val currentOnTracks = rememberUpdatedState(onTracksUpdated)
    val currentOnError = rememberUpdatedState(onError)

    val libVlc = remember(context, bufferProfile) {
        VlcPlayerEngine.createLibVlc(context, bufferProfile)
    }

    val vlcLayout = remember(context, useTextureView) {
        VLCVideoLayout(context)
    }

    val mediaPlayer = remember(libVlc, vlcLayout, useTextureView) {
        MediaPlayer(libVlc).apply {
            attachViews(vlcLayout, null, true, useTextureView)
        }
    }

    val controller = remember(mediaPlayer) {
        VlcPlayerController(mediaPlayer)
    }

    LaunchedEffect(controller) {
        onControllerReady(controller)
    }

    // Apply aspect ratio updates immediately without restarting playback
    LaunchedEffect(mediaPlayer, aspectRatioMode) {
        VlcPlayerEngine.applyAspectRatio(mediaPlayer, aspectRatioMode)
    }

    // Listen to LibVLC playback & video layout events
    DisposableEffect(mediaPlayer) {
        val voutCallback = object : IVLCVout.Callback {
            override fun onSurfacesCreated(vlcVout: IVLCVout?) = Unit
            override fun onSurfacesDestroyed(vlcVout: IVLCVout?) = Unit
        }
        runCatching {
            mediaPlayer.vlcVout.addCallback(voutCallback)
        }

        val listener = MediaPlayer.EventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Opening -> {
                    currentOnBuffering.value(true)
                }
                MediaPlayer.Event.Buffering -> {
                    currentOnBuffering.value(event.buffering < 100f)
                }
                MediaPlayer.Event.Playing -> {
                    currentOnIsPlaying.value(true)
                    currentOnBuffering.value(false)
                    refreshVlcTracks(mediaPlayer, currentOnTracks.value)
                    val track = runCatching { mediaPlayer.currentVideoTrack }.getOrNull()
                    if (track != null && track.width > 0 && track.height > 0) {
                        currentOnResolution.value(track.width, track.height)
                    }
                }
                MediaPlayer.Event.Paused -> {
                    currentOnIsPlaying.value(false)
                }
                MediaPlayer.Event.Stopped -> {
                    currentOnIsPlaying.value(false)
                }
                MediaPlayer.Event.Vout -> {
                    if (event.voutCount > 0) {
                        currentOnVideoReady.value()
                        currentOnBuffering.value(false)
                        val track = runCatching { mediaPlayer.currentVideoTrack }.getOrNull()
                        if (track != null && track.width > 0 && track.height > 0) {
                            currentOnResolution.value(track.width, track.height)
                        }
                        refreshVlcTracks(mediaPlayer, currentOnTracks.value)
                    }
                }
                MediaPlayer.Event.ESAdded,
                MediaPlayer.Event.ESSelected,
                MediaPlayer.Event.ESDeleted -> {
                    refreshVlcTracks(mediaPlayer, currentOnTracks.value)
                }
                MediaPlayer.Event.EncounteredError -> {
                    currentOnBuffering.value(false)
                    currentOnError.value("LibVLC could not open or decode this stream")
                }
                MediaPlayer.Event.EndReached -> {
                    currentOnIsPlaying.value(false)
                    currentOnBuffering.value(false)
                    if (isLive) {
                        currentOnError.value("Live stream ended or connection dropped")
                    }
                }
            }
        }
        mediaPlayer.setEventListener(listener)

        onDispose {
            runCatching {
                mediaPlayer.setEventListener(null)
                mediaPlayer.vlcVout.removeCallback(voutCallback)
                mediaPlayer.stop()
                mediaPlayer.detachViews()
                mediaPlayer.release()
            }
        }
    }

    // Release LibVLC native instance cleanly
    DisposableEffect(libVlc) {
        onDispose {
            runCatching { libVlc.release() }
        }
    }

    // Load & play media whenever URL, decoder, userAgent, or reloadKey changes
    LaunchedEffect(mediaPlayer, url, decoderMode, userAgentOverride, reloadKey) {
        if (url.isBlank()) return@LaunchedEffect
        currentOnBuffering.value(true)
        runCatching {
            mediaPlayer.stop()
            val media = VlcPlayerEngine.buildMedia(
                libVlc = libVlc,
                url = url,
                headers = headers,
                bufferProfile = bufferProfile,
                decoderMode = decoderMode,
                isLive = isLive,
                userAgentOverride = userAgentOverride,
            )
            mediaPlayer.media = media
            media.release()
            VlcPlayerEngine.applyAspectRatio(mediaPlayer, aspectRatioMode)
            mediaPlayer.play()
            if (initialPositionMs > 0L && !isLive) {
                delay(350L)
                mediaPlayer.time = initialPositionMs
            }
        }.onFailure { err ->
            currentOnBuffering.value(false)
            currentOnError.value(err.message ?: "LibVLC initialization failed")
        }
    }

    // Poll time & resolution smoothly
    LaunchedEffect(mediaPlayer, url, reloadKey) {
        while (true) {
            val pos = runCatching { mediaPlayer.time.coerceAtLeast(0L) }.getOrDefault(0L)
            val dur = runCatching { mediaPlayer.length.coerceAtLeast(0L) }.getOrDefault(0L)
            currentOnTime.value(pos, dur)
            val track = runCatching { mediaPlayer.currentVideoTrack }.getOrNull()
            if (track != null && track.width > 0 && track.height > 0) {
                currentOnResolution.value(track.width, track.height)
                currentOnVideoReady.value()
            }
            delay(500L)
        }
    }

    AndroidView(
        factory = { vlcLayout },
        modifier = modifier.fillMaxSize(),
    )
}

private fun refreshVlcTracks(
    mediaPlayer: MediaPlayer,
    onTracks: (audio: List<PlayerTrackOption>, subtitles: List<PlayerTrackOption>) -> Unit,
) {
    val activeAudioId = runCatching { mediaPlayer.audioTrack }.getOrDefault(-1)
    val audioList = runCatching { mediaPlayer.audioTracks }.getOrNull()
        ?.filter { it.id != -1 }
        ?.map { desc ->
            PlayerTrackOption(
                id = desc.id,
                label = desc.name ?: "Audio ${desc.id}",
                isSelected = desc.id == activeAudioId,
            )
        }
        .orEmpty()

    val activeSubId = runCatching { mediaPlayer.spuTrack }.getOrDefault(-1)
    val subList = runCatching { mediaPlayer.spuTracks }.getOrNull()
        ?.filter { it.id != -1 }
        ?.map { desc ->
            PlayerTrackOption(
                id = desc.id,
                label = desc.name ?: "Subtitle ${desc.id}",
                isSelected = desc.id == activeSubId,
            )
        }
        .orEmpty()

    onTracks(audioList, subList)
}
