package com.example.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Memory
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
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.foundation.layout.heightIn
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
import com.example.data.local.AspectRatioMode
import com.example.data.local.BufferProfile
import com.example.data.local.DecoderMode
import com.example.data.local.EpgProgramEntity
import com.example.data.local.PlayerEngineMode
import com.example.data.local.StreamItemEntity
import com.example.localization.LocalAppStrings
import com.example.ui.components.LiveIndicatorBadge
import com.example.ui.components.QualityBadge
import com.example.ui.components.StreamLogoCard
import com.example.ui.player.ExoPlayerController
import com.example.ui.player.ExoPlayerSurface
import com.example.ui.player.PlayerTrackOption
import com.example.ui.player.StreamPlayerEngine
import com.example.ui.theme.CatchupTeal
import com.example.ui.theme.ErrorRose
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.OnlineEmerald
import com.example.ui.theme.RatingAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.data.remote.LocalStreamProxy
import com.example.data.remote.PortalUrlHelper
import com.example.data.remote.StalkerCookieJar
import com.example.ui.components.CloudflareVerifyDialog
import com.example.ui.components.SilentCloudflareAutoVerify
import com.example.ui.viewmodel.PlaybackRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    request: PlaybackRequest,
    okHttpClient: OkHttpClient,
    localStreamProxy: LocalStreamProxy? = null,
    stalkerCookieJar: StalkerCookieJar? = null,
    portalVerifyUrl: String? = null,
    bufferProfile: BufferProfile,
    defaultAspectRatio: AspectRatioMode,
    defaultEngineMode: PlayerEngineMode = PlayerEngineMode.AUTO,
    defaultDecoderMode: DecoderMode = DecoderMode.HW_PLUS,
    defaultUseTextureView: Boolean = true,
    liveChannels: List<StreamItemEntity>,
    epgPrograms: List<EpgProgramEntity>,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onSaveProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onToggleFavorite: () -> Unit,
    onZapChannel: (delta: Int) -> Unit,
    onSelectChannel: (StreamItemEntity) -> Unit,
    onOpenExternalPlayer: (url: String, title: String) -> Unit,
    onRefreshStreamLink: (((Boolean, String?) -> Unit) -> Unit)? = null,
    onEngineModeChanged: (PlayerEngineMode) -> Unit = {},
    onDecoderModeChanged: (DecoderMode) -> Unit = {},
    onUseTextureViewChanged: (Boolean) -> Unit = {},
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val activity = context as? Activity

    BackHandler(onBack = onBack)

    var controlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var aspectMode by remember(defaultAspectRatio) { mutableStateOf(defaultAspectRatio) }
    var showChannelDrawer by remember { mutableStateOf(false) }
    var showTracksPanel by remember { mutableStateOf(false) }
    var audioTracks by remember { mutableStateOf<List<PlayerTrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<PlayerTrackOption>>(emptyList()) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var isLandscape by remember { mutableStateOf(false) }

    var activeDecoder by remember(request.streamUrl, defaultDecoderMode) { mutableStateOf(defaultDecoderMode) }
    var useTextureView by remember(defaultUseTextureView) { mutableStateOf(defaultUseTextureView) }

    var hasTriedSwFallback by remember(request.streamUrl) { mutableStateOf(false) }
    val effectiveReloadKey = reloadNonce + request.refreshNonce
    var hasRenderedVideoFrame by remember(request.streamUrl, activeDecoder, effectiveReloadKey) {
        mutableStateOf(false)
    }

    val recoveryAttempts = remember(request.streamUrl, request.headers, request.isLive) {
        StreamPlayerEngine.buildRecoveryAttempts(
            originalUrl = request.streamUrl,
            baseHeaders = request.headers,
            isLive = request.isLive,
        )
    }
    var attemptIndex by remember(request.streamUrl, request.refreshNonce) { mutableIntStateOf(0) }
    var recoveryLabel by remember(request.streamUrl, request.refreshNonce) { mutableStateOf<String?>(null) }
    var resolutionBadge by remember(request.streamUrl) { mutableStateOf<String?>(null) }
    var videoWidth by remember(request.streamUrl) { mutableIntStateOf(0) }
    var videoHeight by remember(request.streamUrl) { mutableIntStateOf(0) }
    var videoFps by remember(request.streamUrl) { mutableIntStateOf(0) }
    var behindLiveRetries by remember(request.streamUrl) { mutableIntStateOf(0) }
    var stalkerAutoRefreshCount by remember(request.streamItemId) { mutableIntStateOf(0) }
    var showCloudflareVerify by remember { mutableStateOf(false) }
    var isRunningSilentCfVerify by remember(request.streamItemId) {
        mutableStateOf(request.autoVerifyCloudflare && stalkerCookieJar != null)
    }
    var hasAttemptedSilentCfVerify by remember(request.streamItemId) {
        mutableStateOf(request.autoVerifyCloudflare && stalkerCookieJar != null)
    }
    var hasAutoOpenedCfDialog by remember(request.streamItemId) { mutableStateOf(false) }
    var pendingCfErrorText by remember(request.streamItemId) { mutableStateOf<String?>(null) }
    var cfErrorFromStreamHost by remember(request.streamItemId) { mutableStateOf(false) }
    var freshSessionHeaders by remember(request.streamUrl, request.refreshNonce) {
        mutableStateOf(request.headers)
    }

    val currentAttempt = recoveryAttempts.getOrElse(attemptIndex) { recoveryAttempts.first() }
    val activeStreamUrl = currentAttempt.url
    // Key by streamItemId (NOT streamUrl/effectiveReloadKey) so 2nd token refresh keeps direct ExoPlayer fallback active
    var bypassProxyForExo by remember(request.streamItemId) { mutableStateOf(false) }
    var detectedFormatOverride by remember(request.streamUrl, attemptIndex, effectiveReloadKey) {
        mutableStateOf<com.example.ui.player.StreamFormatHint?>(null)
    }
    var exoPlayableUrl by remember(localStreamProxy, currentAttempt, freshSessionHeaders, effectiveReloadKey, bypassProxyForExo) {
        mutableStateOf<String?>(if (localStreamProxy == null || bypassProxyForExo) currentAttempt.url else null)
    }
    LaunchedEffect(localStreamProxy, currentAttempt, freshSessionHeaders, effectiveReloadKey, bypassProxyForExo, isRunningSilentCfVerify, showCloudflareVerify) {
        if (isRunningSilentCfVerify || showCloudflareVerify) {
            exoPlayableUrl = null
            return@LaunchedEffect
        }
        val proxy = localStreamProxy
        val mergedHeaders = if (stalkerCookieJar != null) {
            stalkerCookieJar.applyFreshSessionToHeaders(currentAttempt.url, freshSessionHeaders)
        } else {
            freshSessionHeaders
        }
        val headers = StreamPlayerEngine.sanitizeHeaders(mergedHeaders, currentAttempt.userAgent)
        val isHttp = currentAttempt.url.startsWith("http://", true) ||
            currentAttempt.url.startsWith("https://", true)
        if (proxy == null || bypassProxyForExo || !isHttp) {
            exoPlayableUrl = currentAttempt.url
        } else {
            exoPlayableUrl = withContext(Dispatchers.IO) {
                proxy.register(currentAttempt.url, headers)
            }
        }
    }
    var lastSpecificError by remember(request.streamUrl) { mutableStateOf<String?>(null) }

    var exoController by remember { mutableStateOf<ExoPlayerController?>(null) }

    val playerFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { playerFocusRequester.requestFocus() }
    }

    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            onSaveProgress(positionMs, durationMs)
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    val currentEpg = remember(epgPrograms, request.epgChannelId) {
        val now = System.currentTimeMillis()
        epgPrograms.firstOrNull {
            it.channelEpgId == request.epgChannelId && it.startTimeMs <= now && it.endTimeMs >= now
        }
    }

    fun formatResolution(w: Int, h: Int, fps: Int = 0): String? {
        val res = when {
            w >= 7600 || h >= 4200 -> "8K"
            w >= 3800 || h >= 2100 -> "4K UHD"
            w >= 2500 || h >= 1400 -> "2K QHD"
            w >= 1900 || h >= 1000 -> "FHD 1080p"
            w >= 1200 || h >= 700 -> "HD 720p"
            h >= 400 -> "SD ${h}p"
            h > 0 -> "${h}p"
            else -> return null
        }
        return if (fps >= 45) "$res • ${fps}fps" else res
    }

    fun togglePlayPause() {
        exoController?.togglePlayPause()
    }

    fun seekTo(targetMs: Long) {
        val safeTarget = targetMs.coerceAtLeast(0L).let {
            if (durationMs > 0L) it.coerceAtMost(durationMs) else it
        }
        exoController?.seekTo(safeTarget)
    }

    fun isTokenizedStalkerStream(): Boolean {
        val lower = request.streamUrl.lowercase()
        return request.cmd.isNotBlank() && (
            request.isLive ||
                StreamPlayerEngine.requiresCookieHeader(request.headers) ||
                lower.contains("/play/live.php") ||
                lower.contains("/streaming/clients_live.php") ||
                lower.contains("/live/play/") ||
                lower.contains("play_token=") ||
                lower.contains("token=")
            )
    }

    fun isOrigin52xError(msg: String): Boolean {
        return listOf("HTTP 520", "HTTP 521", "HTTP 522", "HTTP 523", "HTTP 524", "HTTP 525", "HTTP 526")
            .any { msg.contains(it, ignoreCase = true) }
    }

    fun isGenuineCloudflareMsg(msg: String): Boolean {
        if (isOrigin52xError(msg)) return false
        return msg.contains("Cloudflare check required", ignoreCase = true) ||
            msg.contains("Cloudflare HTTP 403", ignoreCase = true) ||
            msg.contains("Cloudflare HTTP 503", ignoreCase = true) ||
            msg.contains("blocked by Cloudflare", ignoreCase = true)
    }

    fun startSilentCfVerify(errText: String, fromStreamHost: Boolean = false) {
        hasAttemptedSilentCfVerify = true
        isRunningSilentCfVerify = true
        pendingCfErrorText = errText
        cfErrorFromStreamHost = fromStreamHost
        playbackError = null
        isBuffering = true
        hasRenderedVideoFrame = false
        recoveryLabel = if (strings.back == "گەڕانەوە") "پشکنینی خۆکاری Cloudflare..." else "Auto-verifying Cloudflare..."
    }

    fun handleEngineError(errorMessage: String) {
        val isProxied = !bypassProxyForExo
        val proxyErr = if (isProxied) localStreamProxy?.lastUpstreamError else null
        val detailedMessage = when {
            !proxyErr.isNullOrBlank() -> proxyErr
            errorMessage.isNotBlank() -> errorMessage
            !lastSpecificError.isNullOrBlank() -> lastSpecificError!!
            else -> "Unable to play stream"
        }
        if (detailedMessage.isNotBlank()) {
            lastSpecificError = detailedMessage
        }

        // Stop immediately on HTTP 429 so we never spam a rate-limiting server or trigger an IP ban
        if (detailedMessage.contains("HTTP 429", ignoreCase = true)) {
            isBuffering = false
            recoveryLabel = null
            playbackError = detailedMessage
            return
        }

        // If proxy sniffed a different actual stream format (e.g. HLS behind .ts or TS behind .m3u8), apply it immediately!
        if (!bypassProxyForExo && localStreamProxy != null) {
            val activeProxyUrl = exoPlayableUrl
            val sniffed = activeProxyUrl?.let { localStreamProxy.getDetectedFormat(it) }
            val mappedHint = when (sniffed) {
                "HLS" -> com.example.ui.player.StreamFormatHint.HLS
                "MPEG_TS" -> com.example.ui.player.StreamFormatHint.MPEG_TS
                "DASH" -> com.example.ui.player.StreamFormatHint.DASH
                "PROGRESSIVE" -> com.example.ui.player.StreamFormatHint.PROGRESSIVE
                else -> null
            }
            val isParseErr = errorMessage.contains("Unsupported stream format", true) ||
                errorMessage.contains("PARSING", true) ||
                errorMessage.contains("UnrecognizedInputFormat", true) ||
                errorMessage.contains("EXTM3U", true)
            if (isParseErr && mappedHint != null && mappedHint != (detectedFormatOverride ?: currentAttempt.formatHint)) {
                detectedFormatOverride = mappedHint
                playbackError = null
                isBuffering = true
                hasRenderedVideoFrame = false
                recoveryLabel = "Format → ${mappedHint.name}"
                return
            }
        }

        // Automatically accept/refresh the WebView cookie session once on Cloudflare challenges,
        // HTTP 403/503, or HTTP 520-526 origin rejections so users don't have to tap Verify manually.
        val hitFromProxyStream = isProxied && localStreamProxy?.lastHitCloudflare == true
        val needsAutoSessionAccept = hitFromProxyStream ||
            isGenuineCloudflareMsg(detailedMessage) ||
            isOrigin52xError(detailedMessage) ||
            detailedMessage.contains("HTTP 403", ignoreCase = true) ||
            detailedMessage.contains("HTTP 503", ignoreCase = true)
        if (needsAutoSessionAccept && stalkerCookieJar != null && !hasAttemptedSilentCfVerify && !isRunningSilentCfVerify) {
            startSilentCfVerify(detailedMessage, fromStreamHost = hitFromProxyStream)
            return
        }

        val isTokenizedStalker = isTokenizedStalkerStream()
        val isResetOrProxyFailure = detailedMessage.contains("Connection reset", ignoreCase = true) ||
            detailedMessage.contains("SocketException", ignoreCase = true) ||
            detailedMessage.contains("EOFException", ignoreCase = true) ||
            detailedMessage.contains("Unexpected end of stream", ignoreCase = true) ||
            detailedMessage.contains("Stream entry expired", ignoreCase = true) ||
            detailedMessage.contains("Empty body", ignoreCase = true) ||
            detailedMessage.contains("Empty stream body", ignoreCase = true) ||
            detailedMessage.contains("HTTP 502", ignoreCase = true) ||
            detailedMessage.contains("HTTP 403", ignoreCase = true) ||
            detailedMessage.contains("HTTP 400", ignoreCase = true) ||
            isOrigin52xError(detailedMessage)

        // Auto-refresh stale Stalker play_token/create_link (up to 2x) on live token/origin errors
        val isServerOrTokenError = isResetOrProxyFailure ||
            listOf("404", "401", "456", "458", "token").any { detailedMessage.contains(it, ignoreCase = true) }
        if (isTokenizedStalker && isServerOrTokenError && stalkerAutoRefreshCount < 2 && onRefreshStreamLink != null) {
            stalkerAutoRefreshCount++
            localStreamProxy?.clearLastError()
            bypassProxyForExo = stalkerAutoRefreshCount >= 2 && isProxied
            playbackError = null
            isBuffering = true
            hasRenderedVideoFrame = false
            recoveryLabel = if (strings.back == "گەڕانەوە") "نوێکردنەوەی تۆکن..." else "Refreshing token..."
            onRefreshStreamLink.invoke { succeeded, refreshErr ->
                if (!succeeded) {
                    val errDetail = refreshErr.orEmpty()
                    if (stalkerCookieJar != null && isGenuineCloudflareMsg(errDetail) && !hasAttemptedSilentCfVerify && !isRunningSilentCfVerify) {
                        startSilentCfVerify(errDetail)
                    } else {
                        isBuffering = false
                        recoveryLabel = null
                        playbackError = errDetail.ifBlank { detailedMessage }
                    }
                }
            }
            return
        }

        if (!bypassProxyForExo && localStreamProxy != null && isResetOrProxyFailure) {
            localStreamProxy.clearLastError()
            bypassProxyForExo = true
            playbackError = null
            isBuffering = true
            hasRenderedVideoFrame = false
            recoveryLabel = "Direct ExoPlayer"
            return
        }

        val nextIdx = attemptIndex + 1
        val maxRetriesForThisError = if (isOrigin52xError(detailedMessage)) minOf(3, recoveryAttempts.size) else recoveryAttempts.size
        if (nextIdx < maxRetriesForThisError) {
            val nextAttempt = recoveryAttempts[nextIdx]
            attemptIndex = nextIdx
            recoveryLabel = nextAttempt.label.ifBlank { "Retry ${nextIdx + 1}" }
            playbackError = null
            isBuffering = true
            hasRenderedVideoFrame = false
            return
        }

        // Try software decoder fallback once for codec/decoder errors
        val isDecoderError = detailedMessage.contains("Codec", ignoreCase = true) ||
            detailedMessage.contains("DECOD", ignoreCase = true)
        if (isDecoderError && !hasTriedSwFallback && activeDecoder != DecoderMode.SW) {
            hasTriedSwFallback = true
            recoveryLabel = "SW Mode"
            isBuffering = true
            hasRenderedVideoFrame = false
            activeDecoder = DecoderMode.SW
            return
        }

        isBuffering = false
        recoveryLabel = null
        playbackError = detailedMessage
    }

    // Black-Screen Watchdog: if no video frame renders within 11s, first refresh Stalker token, then switch to SW decoder
    LaunchedEffect(request.streamUrl, activeDecoder, attemptIndex, effectiveReloadKey, hasRenderedVideoFrame, isRunningSilentCfVerify, showCloudflareVerify) {
        if (hasRenderedVideoFrame || playbackError != null || isRunningSilentCfVerify || showCloudflareVerify) return@LaunchedEffect
        delay(11_000L)
        if (hasRenderedVideoFrame || playbackError != null || isRunningSilentCfVerify || showCloudflareVerify) return@LaunchedEffect
        if (isTokenizedStalkerStream() && stalkerAutoRefreshCount < 1 && onRefreshStreamLink != null) {
            stalkerAutoRefreshCount++
            localStreamProxy?.clearLastError()
            recoveryLabel = if (strings.back == "گەڕانەوە") "نوێکردنەوەی تۆکن..." else "Refreshing token..."
            isBuffering = true
            onRefreshStreamLink.invoke { succeeded, refreshErr ->
                if (!succeeded) {
                    val errDetail = refreshErr.orEmpty()
                    if (stalkerCookieJar != null && isGenuineCloudflareMsg(errDetail) && !hasAttemptedSilentCfVerify && !isRunningSilentCfVerify) {
                        startSilentCfVerify(errDetail)
                    } else if (!hasTriedSwFallback && activeDecoder != DecoderMode.SW) {
                        hasTriedSwFallback = true
                        recoveryLabel = "Black screen fix → SW"
                        activeDecoder = DecoderMode.SW
                    }
                }
            }
        } else if (!hasTriedSwFallback && activeDecoder != DecoderMode.SW) {
            hasTriedSwFallback = true
            recoveryLabel = "Black screen fix → SW"
            isBuffering = true
            activeDecoder = DecoderMode.SW
        }
    }

    // Save VOD progress periodically
    LaunchedEffect(request.streamUrl, isPlaying) {
        while (true) {
            delay(6_000L)
            if (!request.isLive && positionMs > 0L) {
                onSaveProgress(positionMs, durationMs)
            }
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
                        togglePlayPause()
                        controlsVisible = true
                        true
                    }
                    Key.MediaPlay -> {
                        exoController?.play()
                        controlsVisible = true
                        true
                    }
                    Key.MediaPause -> {
                        exoController?.pause()
                        controlsVisible = true
                        true
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        if (showChannelDrawer || showTracksPanel) {
                            false
                        } else if (!controlsVisible) {
                            controlsVisible = true
                            true
                        } else {
                            togglePlayPause()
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
                            seekTo(positionMs - 10_000L)
                            controlsVisible = true
                            true
                        } else false
                    }
                    Key.DirectionRight, Key.MediaFastForward -> {
                        if (!showChannelDrawer && !showTracksPanel && !request.isLive) {
                            seekTo(positionMs + 10_000L)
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
        // Media3 ExoPlayer 1.11.2 Universal Video Engine
        val resolvedExoUrl = exoPlayableUrl
        if (resolvedExoUrl != null) {
            val proxiedAttempt = remember(currentAttempt, resolvedExoUrl, detectedFormatOverride) {
                currentAttempt.copy(
                    url = resolvedExoUrl,
                    formatHint = detectedFormatOverride ?: currentAttempt.formatHint,
                )
            }
            ExoPlayerSurface(
                okHttpClient = okHttpClient,
                bufferProfile = bufferProfile,
                decoderMode = activeDecoder,
                aspectRatioMode = aspectMode,
                useTextureView = useTextureView,
                attempt = proxiedAttempt,
                baseHeaders = freshSessionHeaders,
                initialPositionMs = request.initialPositionMs,
                isLive = request.isLive,
                reloadKey = effectiveReloadKey,
                onControllerReady = { exoController = it },
                onIsPlayingChanged = { isPlaying = it },
                onBufferingChanged = { buf -> if (playbackError == null) isBuffering = buf },
                onVideoFrameReady = {
                    hasRenderedVideoFrame = true
                    playbackError = null
                    recoveryLabel = null
                    behindLiveRetries = 0
                    isBuffering = false
                },
                onResolutionChanged = { w, h ->
                    videoWidth = w
                    videoHeight = h
                    resolutionBadge = formatResolution(w, h, videoFps)
                },
                onFpsChanged = { fps ->
                    val rounded = kotlin.math.round(fps).toInt()
                    if (rounded > 0) {
                        videoFps = rounded
                        resolutionBadge = formatResolution(videoWidth, videoHeight, rounded)
                    }
                },
                onTimeChanged = { pos, dur ->
                    positionMs = pos
                    durationMs = dur
                },
                onTracksUpdated = { a, s ->
                    audioTracks = a
                    subtitleTracks = s
                },
                onBehindLiveWindow = {
                    if (behindLiveRetries < 3) {
                        behindLiveRetries++
                        playbackError = null
                        isBuffering = true
                        true
                    } else {
                        false
                    }
                },
                onError = { err -> handleEngineError(StreamPlayerEngine.describePlaybackError(err)) },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Buffering Indicator with live Media3 ExoPlayer status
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
                    text = recoveryLabel?.let { "${strings.buffering} ($it)" }
                        ?: "${strings.buffering} • EXO ${activeDecoder.name.replace('_', '+')}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                )
            }
        }

        // Error Overlay with Retry, Engine Switch, SW Decoder & External VLC
        if (playbackError != null) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = ObsidianSurface.copy(alpha = 0.95f),
                border = BorderStroke(1.dp, ErrorRose.copy(alpha = 0.5f)),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp),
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
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(14.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val errText = playbackError.orEmpty()
                        val showCfVerifyBtn = stalkerCookieJar != null && (
                            localStreamProxy?.lastHitCloudflare == true ||
                                isOrigin52xError(errText) ||
                                errText.contains("Cloudflare", true) ||
                                errText.contains("HTTP 403", true) ||
                                errText.contains("HTTP 503", true)
                            )
                        if (showCfVerifyBtn) {
                            Surface(
                                onClick = { showCloudflareVerify = true },
                                shape = RoundedCornerShape(12.dp),
                                color = OnlineEmerald.copy(alpha = 0.2f),
                                border = BorderStroke(1.dp, OnlineEmerald.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("player_verify_cloudflare_button"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = OnlineEmerald, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = if (strings.back == "گەڕانەوە") "پشکنینی Cloudflare" else "Verify Cloudflare",
                                        color = OnlineEmerald,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                        Surface(
                            onClick = {
                                playbackError = null
                                lastSpecificError = null
                                localStreamProxy?.clearLastError()
                                recoveryLabel = null
                                hasTriedSwFallback = false
                                stalkerAutoRefreshCount = 0
                                hasAttemptedSilentCfVerify = false
                                hasAutoOpenedCfDialog = false
                                bypassProxyForExo = false
                                attemptIndex = 0
                                if (onRefreshStreamLink != null) {
                                    isBuffering = true
                                    recoveryLabel = if (strings.back == "گەڕانەوە") "نوێکردنەوەی تۆکن..." else "Refreshing token..."
                                    onRefreshStreamLink.invoke { succeeded, refreshErr ->
                                        if (!succeeded) {
                                            val errDetail = refreshErr.orEmpty()
                                            if (stalkerCookieJar != null && isGenuineCloudflareMsg(errDetail)) {
                                                startSilentCfVerify(errDetail)
                                            } else {
                                                recoveryLabel = null
                                                reloadNonce++
                                            }
                                        }
                                    }
                                } else {
                                    if (stalkerCookieJar != null) {
                                        freshSessionHeaders = stalkerCookieJar.applyFreshSessionToHeaders(activeStreamUrl, request.headers)
                                    }
                                    isBuffering = true
                                    reloadNonce++
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.heightIn(min = 48.dp),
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
                        val altFormatIdx = remember(recoveryAttempts, attemptIndex) {
                            recoveryAttempts.indexOfFirst {
                                it.url != currentAttempt.url &&
                                    (it.label.contains("HLS", true) || it.label.contains("MPEG-TS", true))
                            }
                        }
                        if (request.isLive && altFormatIdx >= 0 && altFormatIdx != attemptIndex) {
                            val altFormatLabel = if (currentAttempt.url.contains("m3u8", true)) "Try TS" else "Try HLS"
                            Surface(
                                onClick = {
                                    playbackError = null
                                    lastSpecificError = null
                                    localStreamProxy?.clearLastError()
                                    bypassProxyForExo = false
                                    isBuffering = true
                                    attemptIndex = altFormatIdx
                                    recoveryLabel = altFormatLabel
                                    reloadNonce++
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = ObsidianSurfaceElevated,
                                border = BorderStroke(1.dp, ObsidianBorder),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Rounded.Tv, contentDescription = null, tint = CatchupTeal, modifier = Modifier.size(18.dp))
                                    Text(altFormatLabel, color = TextPrimary)
                                }
                            }
                        }
                        if (activeDecoder != DecoderMode.SW) {
                            Surface(
                                onClick = {
                                    playbackError = null
                                    isBuffering = true
                                    activeDecoder = DecoderMode.SW
                                    attemptIndex = 0
                                    reloadNonce++
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = ObsidianSurfaceElevated,
                                border = BorderStroke(1.dp, ObsidianBorder),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Rounded.Memory, contentDescription = null, tint = RatingAmber, modifier = Modifier.size(18.dp))
                                    Text("SW Mode", color = TextPrimary)
                                }
                            }
                        }
                        Surface(
                            onClick = { onOpenExternalPlayer(activeStreamUrl, request.title) },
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
                                Text("External", color = TextPrimary)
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
                                Color.Black.copy(alpha = 0.12f),
                                Color.Black.copy(alpha = 0.86f),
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
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = strings.back, tint = Color.White)
                    }
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                            QualityBadge(
                                label = "EXO",
                                containerColor = OnlineEmerald.copy(alpha = 0.22f),
                                contentColor = OnlineEmerald,
                            )
                            resolutionBadge?.let { resLabel ->
                                val isUltra = resLabel.startsWith("4K") || resLabel.startsWith("8K")
                                QualityBadge(
                                    label = resLabel,
                                    containerColor = if (isUltra) RatingAmber.copy(alpha = 0.24f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                    contentColor = if (isUltra) RatingAmber else MaterialTheme.colorScheme.primary,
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
                        Icon(Icons.Rounded.Subtitles, contentDescription = strings.tracksTitle, tint = Color.White)
                    }
                    IconButton(onClick = { onOpenExternalPlayer(activeStreamUrl, request.title) }) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = strings.openExternalPlayer, tint = Color.White)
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
                            onClick = { seekTo(positionMs - 10_000L) },
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f)),
                        ) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "-10s", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }

                    IconButton(
                        onClick = { togglePlayPause() },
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
                            onClick = { seekTo(positionMs + 10_000L) },
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f)),
                        ) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "+10s", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }

                // Bottom Controls Bar (Engine, Decoder, Surface, Aspect, Rotate, Channels)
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
                                onValueChange = { seekTo(it.toLong()) },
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
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            // Active Engine Badge (Media3 ExoPlayer 1.11.2)
                            PlayerControlPill(
                                icon = Icons.Rounded.SwapHoriz,
                                label = "EXO 1.11.2",
                                accentBorder = true,
                                testTag = "player_engine_switch_button",
                                onClick = { onEngineModeChanged(PlayerEngineMode.EXO) },
                            )

                            // Decoder Switcher (HW+ -> HW -> SW)
                            PlayerControlPill(
                                icon = Icons.Rounded.Memory,
                                label = when (activeDecoder) {
                                    DecoderMode.HW_PLUS -> "HW+"
                                    DecoderMode.HW -> "HW"
                                    DecoderMode.SW -> "SW"
                                },
                                testTag = "player_decoder_switch_button",
                                onClick = {
                                    val modes = DecoderMode.entries
                                    val next = modes[(modes.indexOf(activeDecoder) + 1) % modes.size]
                                    activeDecoder = next
                                    playbackError = null
                                    isBuffering = true
                                    hasRenderedVideoFrame = false
                                    onDecoderModeChanged(next)
                                },
                            )

                            // Video Render Surface (TextureView <-> SurfaceView)
                            PlayerControlPill(
                                icon = Icons.Rounded.Tv,
                                label = if (useTextureView) "TEX" else "SRF",
                                testTag = "player_surface_switch_button",
                                onClick = {
                                    val next = !useTextureView
                                    useTextureView = next
                                    onUseTextureViewChanged(next)
                                },
                            )

                            // Aspect Ratio
                            val aspectLabel = when (aspectMode) {
                                AspectRatioMode.FIT -> strings.aspectFit
                                AspectRatioMode.FILL -> strings.aspectFill
                                AspectRatioMode.ZOOM -> strings.aspectZoom
                                AspectRatioMode.RATIO_16_9 -> strings.aspect16_9
                                AspectRatioMode.RATIO_4_3 -> strings.aspect4_3
                            }
                            PlayerControlPill(
                                icon = Icons.Rounded.AspectRatio,
                                label = aspectLabel,
                                onClick = {
                                    val modes = AspectRatioMode.entries
                                    aspectMode = modes[(modes.indexOf(aspectMode) + 1) % modes.size]
                                },
                            )

                            // Orientation toggle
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
                                Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                    Icon(Icons.Rounded.ScreenRotation, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        if (request.isLive && liveChannels.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                onClick = { showChannelDrawer = true },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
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

        // Audio / Subtitle Track Selector Panel (Media3 ExoPlayer 1.11.2)
        if (showTracksPanel) {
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
                    if (audioTracks.isEmpty()) {
                        Text(strings.noTracksAvailable, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    } else {
                        audioTracks.forEach { option ->
                            Surface(
                                onClick = {
                                    exoController?.selectAudioTrack(option)
                                    showTracksPanel = false
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (option.isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else ObsidianBg,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                            ) {
                                Text(
                                    text = option.label,
                                    color = if (option.isSelected) MaterialTheme.colorScheme.primary else TextPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(strings.subtitleTracks, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Surface(
                        onClick = {
                            exoController?.disableSubtitles()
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
                    subtitleTracks.forEach { option ->
                        Surface(
                            onClick = {
                                exoController?.selectSubtitleTrack(option)
                                showTracksPanel = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (option.isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else ObsidianBg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                        ) {
                            Text(
                                text = option.label,
                                color = if (option.isSelected) MaterialTheme.colorScheme.primary else TextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }

        if (isRunningSilentCfVerify && stalkerCookieJar != null) {
            val streamOrigin = PortalUrlHelper.extractOrigin(activeStreamUrl)
            val portalBase = portalVerifyUrl?.takeIf { it.isNotBlank() }
            val portalDomain = portalBase?.let { StalkerCookieJar.registrableDomain(PortalUrlHelper.extractHost(it)) }.orEmpty()
            val streamDomain = StalkerCookieJar.registrableDomain(PortalUrlHelper.extractHost(activeStreamUrl))
            val streamDifferentDomain = portalDomain.isNotBlank() && streamDomain.isNotBlank() &&
                !streamDomain.equals(portalDomain, ignoreCase = true)
            val resolvedVerifyTarget = when {
                cfErrorFromStreamHost && streamDifferentDomain && !streamOrigin.isNullOrBlank() -> "$streamOrigin/"
                !portalBase.isNullOrBlank() -> portalBase
                !streamOrigin.isNullOrBlank() -> "$streamOrigin/"
                else -> activeStreamUrl
            }
            val verifyAgeMs = stalkerCookieJar.getVerificationAgeMs(resolvedVerifyTarget)
            val explicitCfRejection = pendingCfErrorText?.let {
                isGenuineCloudflareMsg(it) || it.contains("403") || it.contains("503")
            } == true
            val is52xAttempt = pendingCfErrorText?.let { isOrigin52xError(it) } == true
            // On HTTP 520-526, keep existing fresh cookies (< 5 min) first so auto-accept can reuse them immediately!
            val shouldForceFresh = when {
                is52xAttempt && verifyAgeMs != null && verifyAgeMs < 300_000L -> false
                explicitCfRejection -> true
                verifyAgeMs == null || verifyAgeMs > 300_000L -> true
                else -> false
            }
            SilentCloudflareAutoVerify(
                targetUrl = resolvedVerifyTarget,
                alternateStreamUrl = activeStreamUrl,
                cookieJar = stalkerCookieJar,
                forceFreshClearance = shouldForceFresh,
                onResult = { succeeded, needsInteractive ->
                    isRunningSilentCfVerify = false
                    if (succeeded) {
                        pendingCfErrorText = null
                        cfErrorFromStreamHost = false
                        playbackError = null
                        lastSpecificError = null
                        localStreamProxy?.clearLastError()
                        hasTriedSwFallback = false
                        stalkerAutoRefreshCount = 0
                        bypassProxyForExo = false
                        attemptIndex = 0
                        freshSessionHeaders = stalkerCookieJar.applyFreshSessionToHeaders(activeStreamUrl, request.headers)
                        isBuffering = true
                        recoveryLabel = if (strings.back == "گەڕانەوە") "پەخش دەست پێ دەکات..." else "Verified • Playing..."
                        if (onRefreshStreamLink != null) {
                            onRefreshStreamLink.invoke { ok, _ ->
                                if (!ok) reloadNonce++
                            }
                        } else {
                            reloadNonce++
                        }
                    } else if (needsInteractive && !hasAutoOpenedCfDialog) {
                        hasAutoOpenedCfDialog = true
                        showCloudflareVerify = true
                    } else {
                        isBuffering = false
                        recoveryLabel = null
                        playbackError = pendingCfErrorText ?: "Cloudflare check required — tap Verify Cloudflare"
                    }
                },
            )
        }

        if (showCloudflareVerify && stalkerCookieJar != null) {
            val streamOrigin = PortalUrlHelper.extractOrigin(activeStreamUrl)
            val portalBase = portalVerifyUrl?.takeIf { it.isNotBlank() }
            val portalDomain = portalBase?.let { StalkerCookieJar.registrableDomain(PortalUrlHelper.extractHost(it)) }.orEmpty()
            val streamDomain = StalkerCookieJar.registrableDomain(PortalUrlHelper.extractHost(activeStreamUrl))
            val streamDifferentDomain = portalDomain.isNotBlank() && streamDomain.isNotBlank() &&
                !streamDomain.equals(portalDomain, ignoreCase = true)
            val resolvedVerifyTarget = when {
                cfErrorFromStreamHost && streamDifferentDomain && !streamOrigin.isNullOrBlank() -> "$streamOrigin/"
                !portalBase.isNullOrBlank() -> portalBase
                !streamOrigin.isNullOrBlank() -> "$streamOrigin/"
                else -> activeStreamUrl
            }
            CloudflareVerifyDialog(
                initialUrl = resolvedVerifyTarget,
                alternateStreamUrl = activeStreamUrl,
                cookieJar = stalkerCookieJar,
                isKurdish = strings.back == "گەڕانەوە",
                forceFreshClearance = !stalkerCookieJar.hasRecentVerification(resolvedVerifyTarget),
                onVerified = {
                    showCloudflareVerify = false
                    pendingCfErrorText = null
                    playbackError = null
                    lastSpecificError = null
                    localStreamProxy?.clearLastError()
                    hasTriedSwFallback = false
                    stalkerAutoRefreshCount = 0
                    bypassProxyForExo = false
                    attemptIndex = 0
                    freshSessionHeaders = stalkerCookieJar.applyFreshSessionToHeaders(activeStreamUrl, request.headers)
                    isBuffering = true
                    recoveryLabel = "Cloudflare verified"
                    if (onRefreshStreamLink != null) {
                        onRefreshStreamLink.invoke { succeeded, _ ->
                            if (!succeeded) {
                                reloadNonce++
                            }
                        }
                    } else {
                        reloadNonce++
                    }
                },
                onDismiss = {
                    showCloudflareVerify = false
                    isBuffering = false
                    recoveryLabel = null
                    if (playbackError == null) {
                        playbackError = pendingCfErrorText ?: "Cloudflare check required — tap Verify Cloudflare"
                    }
                },
            )
        }
    }
}

@Composable
private fun PlayerControlPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accentBorder: Boolean = false,
    testTag: String? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (accentBorder) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.55f),
        border = BorderStroke(
            1.dp,
            if (accentBorder) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.2f),
        ),
        modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (accentBorder) MaterialTheme.colorScheme.primary else Color.White,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
            )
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
