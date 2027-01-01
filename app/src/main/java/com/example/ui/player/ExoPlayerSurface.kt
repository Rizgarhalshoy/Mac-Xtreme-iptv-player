package com.example.ui.player

import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.data.local.AspectRatioMode
import com.example.data.local.BufferProfile
import com.example.data.local.DecoderMode
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient

class ExoPlayerController(internal val player: ExoPlayer) {
    fun play() { player.play() }
    fun pause() { player.pause() }
    fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
    }
    fun isPlaying(): Boolean = player.isPlaying
    fun currentPositionMs(): Long = player.currentPosition.coerceAtLeast(0L)
    fun durationMs(): Long = player.duration.coerceAtLeast(0L)
    fun seekTo(positionMs: Long) { player.seekTo(positionMs.coerceAtLeast(0L)) }

    fun selectAudioTrack(option: PlayerTrackOption) {
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    fun selectSubtitleTrack(option: PlayerTrackOption) {
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    fun disableSubtitles() {
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }
}

@OptIn(UnstableApi::class)
@Composable
fun ExoPlayerSurface(
    okHttpClient: OkHttpClient,
    bufferProfile: BufferProfile,
    decoderMode: DecoderMode,
    aspectRatioMode: AspectRatioMode,
    useTextureView: Boolean,
    attempt: PlaybackAttempt,
    baseHeaders: Map<String, String>,
    initialPositionMs: Long,
    isLive: Boolean,
    reloadKey: Int,
    onControllerReady: (ExoPlayerController) -> Unit,
    onIsPlayingChanged: (Boolean) -> Unit,
    onBufferingChanged: (Boolean) -> Unit,
    onVideoFrameReady: () -> Unit,
    onResolutionChanged: (width: Int, height: Int) -> Unit,
    onTimeChanged: (positionMs: Long, durationMs: Long) -> Unit,
    onTracksUpdated: (audio: List<PlayerTrackOption>, subtitles: List<PlayerTrackOption>) -> Unit,
    onBehindLiveWindow: () -> Boolean,
    onError: (PlaybackException) -> Unit,
    modifier: Modifier = Modifier,
    onFpsChanged: (Double) -> Unit = {},
) {
    val context = LocalContext.current
    val currentOnIsPlaying = rememberUpdatedState(onIsPlayingChanged)
    val currentOnBuffering = rememberUpdatedState(onBufferingChanged)
    val currentOnVideoReady = rememberUpdatedState(onVideoFrameReady)
    val currentOnResolution = rememberUpdatedState(onResolutionChanged)
    val currentOnTime = rememberUpdatedState(onTimeChanged)
    val currentOnTracks = rememberUpdatedState(onTracksUpdated)
    val currentOnBehindLive = rememberUpdatedState(onBehindLiveWindow)
    val currentOnError = rememberUpdatedState(onError)
    val currentOnFps = rememberUpdatedState(onFpsChanged)

    val exoPlayer = remember(attempt, bufferProfile, decoderMode, reloadKey) {
        StreamPlayerEngine.buildPlayer(
            context = context,
            okHttpClient = okHttpClient,
            bufferProfile = bufferProfile,
            decoderMode = decoderMode,
            attempt = attempt,
            baseHeaders = baseHeaders,
            initialPositionMs = initialPositionMs,
            isLive = isLive,
        )
    }

    val controller = remember(exoPlayer) { ExoPlayerController(exoPlayer) }

    LaunchedEffect(controller) {
        onControllerReady(controller)
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                currentOnIsPlaying.value(playing)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                currentOnBuffering.value(playbackState == Player.STATE_BUFFERING)
                if (playbackState == Player.STATE_READY) {
                    currentOnTime.value(exoPlayer.currentPosition.coerceAtLeast(0L), exoPlayer.duration.coerceAtLeast(0L))
                }
            }

            override fun onRenderedFirstFrame() {
                currentOnVideoReady.value()
                currentOnBuffering.value(false)
            }

            override fun onTracksChanged(tracks: Tracks) {
                val audio = mutableListOf<PlayerTrackOption>()
                val subs = mutableListOf<PlayerTrackOption>()
                tracks.groups.forEachIndexed { groupIdx, group ->
                    when (group.type) {
                        C.TRACK_TYPE_AUDIO -> {
                            val format = group.mediaTrackGroup.getFormat(0)
                            val label = format.label ?: format.language ?: "Audio ${audio.size + 1}"
                            audio += PlayerTrackOption(
                                id = groupIdx,
                                label = label,
                                isSelected = group.isSelected,
                                groupIndex = groupIdx,
                                trackIndex = 0,
                            )
                        }
                        C.TRACK_TYPE_TEXT -> {
                            val format = group.mediaTrackGroup.getFormat(0)
                            val label = format.label ?: format.language ?: "Subtitle ${subs.size + 1}"
                            subs += PlayerTrackOption(
                                id = groupIdx,
                                label = label,
                                isSelected = group.isSelected,
                                groupIndex = groupIdx,
                                trackIndex = 0,
                            )
                        }
                        C.TRACK_TYPE_VIDEO -> {
                            val format = group.mediaTrackGroup.getFormat(0)
                            if (group.isSelected && format.frameRate > 1f) {
                                currentOnFps.value(format.frameRate.toDouble())
                            }
                        }
                    }
                }
                currentOnTracks.value(audio, subs)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    currentOnResolution.value(videoSize.width, videoSize.height)
                    currentOnVideoReady.value()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && currentOnBehindLive.value()) {
                    exoPlayer.seekToDefaultPosition()
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                    return
                }
                currentOnError.value(error)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            currentOnTime.value(
                exoPlayer.currentPosition.coerceAtLeast(0L),
                exoPlayer.duration.coerceAtLeast(0L),
            )
            delay(500L)
        }
    }

    // Key AndroidView by useTextureView so switching TextureView <-> SurfaceView cleanly reinflates
    androidx.compose.runtime.key(useTextureView) {
        AndroidView(
            factory = { ctx ->
                val layoutRes = if (useTextureView) {
                    R.layout.view_exo_texture_player
                } else {
                    R.layout.view_exo_surface_player
                }
                (LayoutInflater.from(ctx).inflate(layoutRes, null) as PlayerView).apply {
                    useController = false
                    player = exoPlayer
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.resizeMode = when (aspectRatioMode) {
                    AspectRatioMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    AspectRatioMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    AspectRatioMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    AspectRatioMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                    AspectRatioMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = modifier.fillMaxSize(),
        )
    }
}
