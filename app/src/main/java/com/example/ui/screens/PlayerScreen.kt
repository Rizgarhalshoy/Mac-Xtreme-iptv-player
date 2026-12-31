package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.data.local.AspectRatioMode
import com.example.data.local.BufferProfile
import com.example.data.local.EpgProgramEntity
import com.example.data.local.StreamItemEntity
import com.example.data.remote.PortalUrlHelper
import com.example.localization.LocalAppStrings
import com.example.ui.components.LiveIndicatorBadge
import com.example.ui.components.QualityBadge
import com.example.ui.components.StreamLogoCard
import com.example.ui.theme.CatchupTeal
import com.example.ui.theme.ErrorRose
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.RatingAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.PlaybackRequest
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    request: PlaybackRequest,
    okHttpClient: OkHttpClient,
    bufferProfile: BufferProfile,
    defaultAspectRatio: AspectRatioMode,
    liveChannels: List<StreamItemEntity>,
    epgPrograms: List<EpgProgramEntity>,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onSaveProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onToggleFavorite: () -> Unit,
    onZapChannel: (delta: Int) -> Unit,
    onSelectChannel: (StreamItemEntity) -> Unit,
    onOpenExternalPlayer: (url: String, title: String) -> Unit,
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val activity = context as? Activity

    BackHandler {
        onBack()
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var aspectMode by remember(defaultAspectRatio) { mutableStateOf(defaultAspectRatio) }
    var showChannelDrawer by remember { mutableStateOf(false) }
    var showTracksPanel by remember { mutableStateOf(false) }
    var currentTracks by remember { mutableStateOf(Tracks.EMPTY) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var isLandscape by remember { mutableStateOf(false) }
    var activeStreamUrl by remember(request.streamUrl) { mutableStateOf(request.streamUrl) }
    var triedFallback by remember(request.streamUrl) { mutableStateOf(false) }
    var resolutionBadge by remember(request.streamUrl) { mutableStateOf<String?>(null) }
    val playerFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { playerFocusRequester.requestFocus() }
    }

    val currentEpg = remember(epgPrograms, request.epgChannelId) {
        val now = System.currentTimeMillis()
        epgPrograms.firstOrNull {
            it.channelEpgId == request.epgChannelId && it.startTimeMs <= now && it.endTimeMs >= now
        }
    }

    val exoPlayer = remember(activeStreamUrl, bufferProfile, reloadNonce) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                bufferProfile.minMs,
                bufferProfile.maxMs,
                bufferProfile.playbackMs,
                bufferProfile.playbackMs,
            )
            .build()

        // Enable hardware + software decoder fallback for 4K / HEVC / H.265 / AV1 streams
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)

        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setMaxVideoSize(4096, 2160)
                .setMaxVideoFrameRate(60)
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .setAllowVideoNonSeamlessAdaptiveness(true)
                .build()
        }

        val dsFactory = OkHttpDataSource.Factory(okHttpClient)
            .setDefaultRequestProperties(request.headers)

        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dsFactory)

        ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(activeStreamUrl))
                if (request.initialPositionMs > 0L && !request.isLive) {
                    seekTo(request.initialPositionMs)
                }
                playWhenReady = true
                prepare()
            }
    }

    // Keep screen on + release cleanly + restore orientation
    DisposableEffect(exoPlayer) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    playbackError = null
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                currentTracks = tracks
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val h = videoSize.height
                val w = videoSize.width
                resolutionBadge = when {
                    w >= 3800 || h >= 2100 -> "4K UHD"
                    w >= 2500 || h >= 1400 -> "2K"
                    w >= 1900 || h >= 1000 -> "FHD"
                    w >= 1200 || h >= 700 -> "HD"
                    h > 0 -> "${h}p"
                    else -> null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Automatic .m3u8 <-> .ts live stream fallback before showing error!
                if (request.isLive && !triedFallback) {
                    val altUrl = PortalUrlHelper.buildAlternativeLiveUrl(activeStreamUrl)
                    if (altUrl != null) {
                        triedFallback = true
                        playbackError = null
                        isBuffering = true
                        activeStreamUrl = altUrl
                        return
                    }
                }
                isBuffering = false
                playbackError = error.localizedMessage ?: strings.playbackErrorTitle
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            onSaveProgress(exoPlayer.currentPosition, exoPlayer.duration.coerceAtLeast(0L))
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Poll playback position & periodically persist progress
    LaunchedEffect(exoPlayer) {
        var tick = 0
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            if (tick % 10 == 0 && !request.isLive && positionMs > 0L) {
                onSaveProgress(positionMs, durationMs)
            }
            tick++
            delay(500L)
        }
    }

    // Auto-hide controls
    LaunchedEffect(controlsVisible, isPlaying, showChannelDrawer, showTracksPanel) {
        if (controlsVisible && isPlaying && !showChannelDrawer && !showTracksPanel) {
            delay(4500L)
            controlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerFocusRequester)
            .focusTarget()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (keyEvent.key) {
                    Key.Back -> {
                        when {
                            showChannelDrawer -> { showChannelDrawer = false; true }
                            showTracksPanel -> { showTracksPanel = false; true }
                            else -> false
                        }
                    }
                    Key.MediaPlayPause, Key.Spacebar -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        controlsVisible = true
                        true
                    }
                    Key.MediaPlay -> { exoPlayer.play(); controlsVisible = true; true }
                    Key.MediaPause -> { exoPlayer.pause(); controlsVisible = true; true }
                    Key.DirectionCenter, Key.Enter -> {
                        if (showChannelDrawer || showTracksPanel) {
                            false
                        } else if (!controlsVisible) {
                            controlsVisible = true
                            true
                        } else {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            true
                        }
                    }
                    Key.ChannelUp -> {
                        if (request.isLive && liveChannels.size > 1) {
                            onZapChannel(1)
                            true
                        } else false
                    }
                    Key.ChannelDown -> {
                        if (request.isLive && liveChannels.size > 1) {
                            onZapChannel(-1)
                            true
                        } else false
                    }
                    Key.DirectionUp -> {
                        if (!showChannelDrawer && !showTracksPanel && !controlsVisible && request.isLive && liveChannels.size > 1) {
                            onZapChannel(1)
                            true
                        } else false
                    }
                    Key.DirectionDown -> {
                        if (!showChannelDrawer && !showTracksPanel && !controlsVisible && request.isLive && liveChannels.size > 1) {
                            onZapChannel(-1)
                            true
                        } else false
                    }
                    Key.DirectionLeft, Key.MediaRewind -> {
                        if (!showChannelDrawer && !showTracksPanel && !request.isLive) {
                            exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                            controlsVisible = true
                            true
                        } else false
                    }
                    Key.DirectionRight, Key.MediaFastForward -> {
                        if (!showChannelDrawer && !showTracksPanel && !request.isLive) {
                            val target = (exoPlayer.currentPosition + 10_000L).let {
                                if (durationMs > 0L) it.coerceAtMost(durationMs) else it
                            }
                            exoPlayer.seekTo(target)
                            controlsVisible = true
                            true
                        } else false
                    }
                    Key.Menu, Key.Info, Key.Guide -> {
                        if (request.isLive && liveChannels.isNotEmpty()) {
                            showChannelDrawer = !showChannelDrawer
                            controlsVisible = true
                            true
                        } else {
                            controlsVisible = !controlsVisible
                            true
                        }
                    }
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (showChannelDrawer) {
                    showChannelDrawer = false
                } else if (showTracksPanel) {
                    showTracksPanel = false
                } else {
                    controlsVisible = !controlsVisible
                }
            },
    ) {
        // Real Media3 Video Surface
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    player = exoPlayer
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.resizeMode = when (aspectMode) {
                    AspectRatioMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    AspectRatioMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    AspectRatioMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    AspectRatioMode.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                    AspectRatioMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Buffering Indicator
        if (isBuffering && playbackError == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = strings.buffering,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                )
            }
        }

        // Error Overlay
        if (playbackError != null) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianSurface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, ErrorRose.copy(alpha = 0.5f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp),
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = strings.playbackErrorTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = ErrorRose,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = playbackError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            onClick = {
                                playbackError = null
                                reloadNonce++
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                                Text(strings.retry, color = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                        Surface(
                            onClick = { onOpenExternalPlayer(request.streamUrl, request.title) },
                            shape = RoundedCornerShape(12.dp),
                            color = ObsidianSurfaceElevated,
                            border = BorderStroke(1.dp, ObsidianBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                                Text("VLC", color = TextPrimary)
                            }
                        }
                    }
                }
            }
        }

        // Auto-Hiding Cinema Controls Overlay
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.72f),
                                Color.Black.copy(alpha = 0.15f),
                                Color.Black.copy(alpha = 0.82f),
                            )
                        )
                    )
                    .safeDrawingPadding(),
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("player_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = strings.back,
                            tint = Color.White,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = request.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (request.isLive) {
                                LiveIndicatorBadge(strings.liveBadge)
                            } else if (request.isCatchup) {
                                QualityBadge(
                                    label = strings.catchupBadge,
                                    containerColor = CatchupTeal.copy(alpha = 0.25f),
                                    contentColor = CatchupTeal,
                                )
                            }
                            resolutionBadge?.let { resLabel ->
                                QualityBadge(
                                    label = resLabel,
                                    containerColor = if (resLabel == "4K UHD") RatingAmber.copy(alpha = 0.24f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                    contentColor = if (resLabel == "4K UHD") RatingAmber else MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        val sub = currentEpg?.title ?: request.subtitle
                        if (sub.isNotBlank()) {
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (request.streamItemId > 0L) {
                        IconButton(onClick = onToggleFavorite) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = strings.favorites,
                                tint = if (isFavorite) RatingAmber else Color.White,
                            )
                        }
                    }
                    IconButton(onClick = { showTracksPanel = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Subtitles,
                            contentDescription = strings.tracksTitle,
                            tint = Color.White,
                        )
                    }
                    IconButton(onClick = { onOpenExternalPlayer(request.streamUrl, request.title) }) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInNew,
                            contentDescription = strings.openExternalPlayer,
                            tint = Color.White,
                        )
                    }
                }

                // Center Playback Controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    if (request.isLive && liveChannels.size > 1) {
                        IconButton(
                            onClick = { onZapChannel(-1) },
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f)),
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = strings.previous, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    } else if (!request.isLive) {
                        IconButton(
                            onClick = { exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)) },
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f)),
                        ) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "-10s", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }

                    IconButton(
                        onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                        modifier = Modifier
                            .size(66.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .testTag("player_play_pause_button"),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) strings.pause else strings.play,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(36.dp),
                        )
                    }

                    if (request.isLive && liveChannels.size > 1) {
                        IconButton(
                            onClick = { onZapChannel(1) },
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f)),
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = strings.next, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    } else if (!request.isLive) {
                        IconButton(
                            onClick = {
                                val target = (exoPlayer.currentPosition + 10_000L).let {
                                    if (durationMs > 0L) it.coerceAtMost(durationMs) else it
                                }
                                exoPlayer.seekTo(target)
                            },
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f)),
                        ) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "+10s", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }

                // Bottom Controls Bar
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    if (!request.isLive && durationMs > 0L) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = formatDuration(positionMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                color = Color.White,
                            )
                            Slider(
                                value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                                valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                                onValueChange = { exoPlayer.seekTo(it.toLong()) },
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = formatDuration(durationMs),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                color = TextSecondary,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                onClick = {
                                    val modes = AspectRatioMode.entries
                                    aspectMode = modes[(modes.indexOf(aspectMode) + 1) % modes.size]
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Black.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(Icons.Rounded.AspectRatio, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    val aspectLabel = when (aspectMode) {
                                        AspectRatioMode.FIT -> strings.aspectFit
                                        AspectRatioMode.FILL -> strings.aspectFill
                                        AspectRatioMode.ZOOM -> strings.aspectZoom
                                        AspectRatioMode.RATIO_16_9 -> strings.aspect16_9
                                        AspectRatioMode.RATIO_4_3 -> strings.aspect4_3
                                    }
                                    Text(aspectLabel, style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                            }

                            Surface(
                                onClick = {
                                    isLandscape = !isLandscape
                                    activity?.requestedOrientation = if (isLandscape) {
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    } else {
                                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Black.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                    Icon(Icons.Rounded.ScreenRotation, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        if (request.isLive && liveChannels.isNotEmpty()) {
                            Surface(
                                onClick = { showChannelDrawer = true },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                    Text(strings.channelListDrawer, style = MaterialTheme.typography.labelSmall, color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Slide-out Channel Drawer for Live TV zapping
        if (showChannelDrawer) {
            Surface(
                color = ObsidianSurface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(290.dp)
                    .safeDrawingPadding(),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Text(
                        text = strings.channelListDrawer,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.padding(16.dp),
                    )
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(liveChannels, key = { it.id }) { ch ->
                            val selected = ch.id == request.streamItemId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent)
                                    .clickable {
                                        showChannelDrawer = false
                                        onSelectChannel(ch)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                StreamLogoCard(title = ch.title, logoUrl = ch.logoUrl, size = 36.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ch.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.primary else TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = ch.categoryName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Audio / Subtitle Track Selector Panel
        if (showTracksPanel) {
            val audioGroups = currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            val textGroups = currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = ObsidianSurface.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, ObsidianBorder),
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(320.dp)
                    .padding(16.dp),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(strings.tracksTitle, style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    Spacer(Modifier.height(12.dp))
                    Text(strings.audioTracks, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    if (audioGroups.isEmpty()) {
                        Text(strings.noTracksAvailable, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    } else {
                        audioGroups.forEachIndexed { idx, group ->
                            val format = group.mediaTrackGroup.getFormat(0)
                            val label = format.label ?: format.language ?: "${strings.defaultTrack} ${idx + 1}"
                            val isSelected = group.isSelected
                            Surface(
                                onClick = {
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                                        .build()
                                    showTracksPanel = false
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else ObsidianBg,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(strings.subtitleTracks, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Surface(
                        onClick = {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                            showTracksPanel = false
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                    ) {
                        Text(
                            text = strings.disableSubtitles,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                    textGroups.forEachIndexed { idx, group ->
                        val format = group.mediaTrackGroup.getFormat(0)
                        val label = format.label ?: format.language ?: "Subtitle ${idx + 1}"
                        val isSelected = group.isSelected
                        Surface(
                            onClick = {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                                    .build()
                                showTracksPanel = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else ObsidianBg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}
