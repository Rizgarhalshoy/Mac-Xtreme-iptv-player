package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.ContentType
import com.example.data.local.PortalEntity
import com.example.data.local.PortalType
import com.example.data.local.StreamItemEntity
import com.example.data.local.WatchHistoryEntity
import com.example.localization.AppLanguage
import com.example.localization.LocalAppLanguage
import com.example.localization.LocalAppStrings
import com.example.ui.components.EmptySectionCard
import com.example.ui.components.LanguageTogglePill
import com.example.ui.components.LiveIndicatorBadge
import com.example.ui.components.PortalTypeBadge
import com.example.ui.components.PosterArtwork
import com.example.ui.components.QualityBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.StreamLogoCard
import com.example.ui.components.formatPortalExpiry
import com.example.ui.components.formatRemainingDaysLabel
import com.example.ui.components.isPortalExpired
import com.example.ui.components.isPortalExpiringSoon
import com.example.ui.components.portalHostDisplay
import com.example.ui.components.portalPrimaryCode
import com.example.ui.components.tvFocusable
import com.example.ui.theme.CatchupTeal
import com.example.ui.theme.ErrorRose
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.OnlineEmerald
import com.example.ui.theme.OutfitFamily
import com.example.ui.theme.RatingAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.viewmodel.MainTab

private val LiveTileGradient = listOf(Color(0xFF0EA5E9), Color(0xFF1D4ED8))
private val MoviesTileGradient = listOf(Color(0xFFF97316), Color(0xFFBE123C))
private val SeriesTileGradient = listOf(Color(0xFF8B5CF6), Color(0xFF4338CA))

@Composable
fun HomeScreen(
    activePortal: PortalEntity?,
    portals: List<PortalEntity> = emptyList(),
    portalCount: Int = portals.size,
    liveCount: Int,
    movieCount: Int,
    seriesCount: Int,
    favorites: List<StreamItemEntity>,
    watchHistory: List<WatchHistoryEntity>,
    isSyncing: Boolean,
    syncStatusText: String = "",
    isDarkTheme: Boolean = true,
    onToggleTheme: () -> Unit = {},
    onToggleLanguage: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddPortal: (PortalType) -> Unit,
    onBulkImport: () -> Unit = {},
    onSwitchPortal: (Long) -> Unit = {},
    onSyncPortal: () -> Unit,
    onOpenQuickStream: () -> Unit,
    onNavigateTab: (MainTab) -> Unit,
    onPlayStream: (StreamItemEntity) -> Unit,
    onOpenMediaDetail: (StreamItemEntity) -> Unit,
    onResumeHistory: (WatchHistoryEntity) -> Unit,
) {
    val strings = LocalAppStrings.current
    val isKurdish = LocalAppLanguage.current == AppLanguage.KURDISH

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Smarters Pro Top Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    val logoPreviewPainter = if (LocalInspectionMode.current) {
                        painterResource(R.drawable.ic_mx_logo)
                    } else null
                    Surface(
                        shape = RoundedCornerShape(13.dp),
                        color = Color(0xFF020A17),
                        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                        modifier = Modifier.size(44.dp),
                    ) {
                        AsyncImage(
                            model = R.drawable.ic_mx_logo,
                            contentDescription = strings.appName,
                            placeholder = logoPreviewPainter,
                            error = logoPreviewPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.appName,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = if (isKurdish) MaterialTheme.typography.titleMedium.fontFamily else OutfitFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "SD • HD • FHD • 4K",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = MonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.5.sp,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextTertiary,
                            )
                            Text(
                                text = "SMARTERS PRO UI",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = MonoFamily,
                                    fontSize = 9.sp,
                                ),
                                color = TextSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    LanguageTogglePill(onToggle = onToggleLanguage)
                    IconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier.testTag("home_theme_toggle_button"),
                    ) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = if (isDarkTheme) strings.themeLight else strings.themeDark,
                            tint = if (isDarkTheme) RatingAmber else MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("home_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = strings.settings,
                            tint = TextPrimary,
                        )
                    }
                }
            }
        }

        // Iconic Smarters Pro Big 3 Gradient Tiles (Live TV, Movies, Series)
        item {
            SmartersHeroTiles(
                liveLabel = strings.navLive,
                moviesLabel = strings.navMovies,
                seriesLabel = strings.navSeries,
                liveCount = liveCount,
                movieCount = movieCount,
                seriesCount = seriesCount,
                isSyncing = isSyncing,
                isKurdish = isKurdish,
                onOpenLive = { onNavigateTab(MainTab.LIVE) },
                onOpenMovies = { onNavigateTab(MainTab.MOVIES) },
                onOpenSeries = { onNavigateTab(MainTab.SERIES) },
            )
        }

        if (isSyncing && syncStatusText.isNotBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF0E1B30),
                    border = BorderStroke(1.dp, Color(0xFF3B82F6).copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF38BDF8),
                            )
                            Text(
                                text = syncStatusText,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color(0xFFE0F2FE),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        LinearProgressIndicator(
                            color = Color(0xFF38BDF8),
                            trackColor = Color(0xFF1E3A5F),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                        )
                    }
                }
            }
        }

        // Smarters Pro 4 Quick Action Buttons (EPG Guide, Add MAC/XT, Bulk Codes, Direct URL)
        item {
            SmartersActionStrip(
                epgLabel = strings.navGuide,
                addLabel = if (isKurdish) "زیادکردن" else "Add Code",
                bulkLabel = if (isKurdish) "بەکۆمەڵ" else "Bulk Add",
                directLabel = if (isKurdish) "لینکی ڕاست" else "Direct URL",
                onOpenEpg = { onNavigateTab(MainTab.GUIDE) },
                onAddPortal = { onAddPortal(PortalType.STALKER) },
                onBulkImport = onBulkImport,
                onOpenQuickStream = onOpenQuickStream,
            )
        }

        // Active Server Code & Expiration Card OR Quick Setup Sources
        if (activePortal != null) {
            item {
                ActiveServerCodeCard(
                    portal = activePortal,
                    portalCount = portalCount,
                    isSyncing = isSyncing,
                    isKurdish = isKurdish,
                    onSyncPortal = onSyncPortal,
                    onAddPortal = { onAddPortal(PortalType.STALKER) },
                    onOpenSettings = onOpenSettings,
                )
            }

            // Saved Servers & Expiration Switcher (Unlimited Portals)
            if (portals.size > 1) {
                item {
                    SectionHeader(
                        title = if (isKurdish) "سێرڤەر و کۆدە پاشەکەوتکراوەکان (${portals.size})" else "Saved Servers & Expiration (${portals.size})",
                        actionText = strings.portals,
                        onActionClick = onOpenSettings,
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(portals, key = { it.id }) { p ->
                            SavedServerExpiryMiniCard(
                                portal = p,
                                isActive = p.id == activePortal.id,
                                isKurdish = isKurdish,
                                onClick = { onSwitchPortal(p.id) },
                            )
                        }
                    }
                }
            }
        } else {
            item {
                SectionHeader(title = strings.addNewSource)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SourceQuickCard(
                            icon = Icons.Rounded.Router,
                            title = strings.addStalkerTitle,
                            subtitle = strings.addStalkerDesc,
                            accent = Color(0xFF38BDF8),
                            onClick = { onAddPortal(PortalType.STALKER) },
                            modifier = Modifier.weight(1f).testTag("quick_add_stalker"),
                        )
                        SourceQuickCard(
                            icon = Icons.Rounded.Wifi,
                            title = strings.addXtreamTitle,
                            subtitle = strings.addXtreamDesc,
                            accent = Color(0xFF818CF8),
                            onClick = { onAddPortal(PortalType.XTREAM) },
                            modifier = Modifier.weight(1f).testTag("quick_add_xtream"),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SourceQuickCard(
                            icon = Icons.Rounded.Link,
                            title = strings.addM3uTitle,
                            subtitle = strings.addM3uDesc,
                            accent = CatchupTeal,
                            onClick = { onAddPortal(PortalType.M3U_URL) },
                            modifier = Modifier.weight(1f).testTag("quick_add_m3u_url"),
                        )
                        SourceQuickCard(
                            icon = Icons.Rounded.FolderOpen,
                            title = strings.addM3uFileTitle,
                            subtitle = strings.addM3uFileDesc,
                            accent = RatingAmber,
                            onClick = { onAddPortal(PortalType.M3U_FILE) },
                            modifier = Modifier.weight(1f).testTag("quick_add_m3u_file"),
                        )
                    }
                }
            }
        }

        // Format Engine Capabilities Strip (SD, HD, FHD, 4K, HEVC, MPV+EXO)
        item {
            FormatSupportStrip()
        }

        // Continue Watching
        if (watchHistory.isNotEmpty()) {
            item {
                SectionHeader(title = strings.continueWatching)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(watchHistory.take(12), key = { it.id }) { entry ->
                        ContinueWatchingCard(
                            entry = entry,
                            onClick = { onResumeHistory(entry) },
                        )
                    }
                }
            }
        }

        // Favorite Channels
        if (favorites.isNotEmpty()) {
            item {
                SectionHeader(
                    title = strings.favoriteChannels,
                    actionText = strings.allCategories,
                    onActionClick = { onNavigateTab(MainTab.LIVE) },
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(favorites.take(15), key = { it.id }) { item ->
                        FavoriteQuickCard(
                            item = item,
                            onClick = {
                                if (item.contentType == ContentType.LIVE) {
                                    onPlayStream(item)
                                } else {
                                    onOpenMediaDetail(item)
                                }
                            },
                        )
                    }
                }
            }
        }

        // Empty artwork card when no portal configured
        if (activePortal == null) {
            item {
                EmptySectionCard(
                    icon = Icons.Rounded.LiveTv,
                    title = strings.noPortalTitle,
                    subtitle = strings.playerDisclaimerShort,
                    showArtwork = true,
                )
            }
        }
    }
}

@Composable
private fun SmartersHeroTiles(
    liveLabel: String,
    moviesLabel: String,
    seriesLabel: String,
    liveCount: Int,
    movieCount: Int,
    seriesCount: Int,
    isSyncing: Boolean,
    isKurdish: Boolean,
    onOpenLive: () -> Unit,
    onOpenMovies: () -> Unit,
    onOpenSeries: () -> Unit,
) {
    val pulseTransition = rememberInfiniteTransition(label = "live_dot_pulse")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dot_alpha",
    )

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val wideLayout = maxWidth >= 600.dp
        if (wideLayout) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SmartersGradientTile(
                    title = liveLabel,
                    subtitle = if (isKurdish) "پەخشی ڕاستەوخۆ" else "Live Channels",
                    count = liveCount,
                    icon = Icons.Rounded.LiveTv,
                    gradientColors = LiveTileGradient,
                    showLiveDot = true,
                    liveDotAlpha = dotAlpha,
                    isSyncing = isSyncing,
                    onClick = onOpenLive,
                    modifier = Modifier.weight(1.2f).height(166.dp).testTag("smarters_tile_live"),
                )
                SmartersGradientTile(
                    title = moviesLabel,
                    subtitle = if (isKurdish) "فیلمەکانی 4K/FHD" else "VOD Cinema",
                    count = movieCount,
                    icon = Icons.Rounded.Movie,
                    gradientColors = MoviesTileGradient,
                    onClick = onOpenMovies,
                    modifier = Modifier.weight(1f).height(166.dp).testTag("smarters_tile_movies"),
                )
                SmartersGradientTile(
                    title = seriesLabel,
                    subtitle = if (isKurdish) "زنجیرە تەلەفزیۆنییەکان" else "TV Shows",
                    count = seriesCount,
                    icon = Icons.Rounded.VideoLibrary,
                    gradientColors = SeriesTileGradient,
                    onClick = onOpenSeries,
                    modifier = Modifier.weight(1f).height(166.dp).testTag("smarters_tile_series"),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SmartersGradientTile(
                    title = liveLabel,
                    subtitle = if (isKurdish) "پەخشی ڕاستەوخۆ • SD / HD / FHD / 4K" else "Live Channels • SD / HD / FHD / 4K",
                    count = liveCount,
                    icon = Icons.Rounded.LiveTv,
                    gradientColors = LiveTileGradient,
                    showLiveDot = true,
                    liveDotAlpha = dotAlpha,
                    isSyncing = isSyncing,
                    onClick = onOpenLive,
                    modifier = Modifier.fillMaxWidth().height(126.dp).testTag("smarters_tile_live"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SmartersGradientTile(
                        title = moviesLabel,
                        subtitle = if (isKurdish) "فیلم • VOD" else "Movies • VOD",
                        count = movieCount,
                        icon = Icons.Rounded.Movie,
                        gradientColors = MoviesTileGradient,
                        onClick = onOpenMovies,
                        modifier = Modifier.weight(1f).height(124.dp).testTag("smarters_tile_movies"),
                    )
                    SmartersGradientTile(
                        title = seriesLabel,
                        subtitle = if (isKurdish) "زنجیرەکان" else "Seasons & Eps",
                        count = seriesCount,
                        icon = Icons.Rounded.VideoLibrary,
                        gradientColors = SeriesTileGradient,
                        onClick = onOpenSeries,
                        modifier = Modifier.weight(1f).height(124.dp).testTag("smarters_tile_series"),
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartersGradientTile(
    title: String,
    subtitle: String,
    count: Int,
    icon: ImageVector,
    gradientColors: List<Color>,
    showLiveDot: Boolean = false,
    liveDotAlpha: Float = 1f,
    isSyncing: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = gradientColors.first(),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
        shadowElevation = 6.dp,
        modifier = modifier.tvFocusable(shape = RoundedCornerShape(22.dp)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(gradientColors)),
        ) {
            // Subtle glossy diagonal sheen
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.16f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.24f),
                            )
                        )
                    )
            )
            // Oversized decorative watermark icon
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.14f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(96.dp)
                    .offset(x = 16.dp, y = 16.dp),
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Color.White.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = title,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.28f),
                        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.28f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (showLiveDot) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .alpha(liveDotAlpha)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFF4D6D))
                                )
                            }
                            if (isSyncing && showLiveDot) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.5.dp,
                                    color = Color.White,
                                )
                            } else {
                                Text(
                                    text = "$count",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = MonoFamily,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
                Column {
                    Text(
                        text = title.uppercase(),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = OutfitFamily,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartersActionStrip(
    epgLabel: String,
    addLabel: String,
    bulkLabel: String,
    directLabel: String,
    onOpenEpg: () -> Unit,
    onAddPortal: () -> Unit,
    onBulkImport: () -> Unit,
    onOpenQuickStream: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SmartersMiniTile(
            icon = Icons.Rounded.CalendarMonth,
            label = epgLabel,
            accent = RatingAmber,
            onClick = onOpenEpg,
            modifier = Modifier.weight(1f).testTag("action_epg_tile"),
        )
        SmartersMiniTile(
            icon = Icons.Rounded.Add,
            label = addLabel,
            accent = OnlineEmerald,
            onClick = onAddPortal,
            modifier = Modifier.weight(1f).testTag("hero_add_portal_button"),
        )
        SmartersMiniTile(
            icon = Icons.Rounded.PlaylistAdd,
            label = bulkLabel,
            accent = Color(0xFF818CF8),
            onClick = onBulkImport,
            modifier = Modifier.weight(1f).testTag("home_bulk_import_button"),
        )
        SmartersMiniTile(
            icon = Icons.Rounded.PlayArrow,
            label = directLabel,
            accent = Color(0xFF38BDF8),
            onClick = onOpenQuickStream,
            modifier = Modifier.weight(1f).testTag("quick_stream_banner"),
        )
    }
}

@Composable
private fun SmartersMiniTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
        modifier = modifier.tvFocusable(shape = RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ActiveServerCodeCard(
    portal: PortalEntity,
    portalCount: Int,
    isSyncing: Boolean,
    isKurdish: Boolean,
    onSyncPortal: () -> Unit,
    onAddPortal: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val clipboard = LocalClipboardManager.current
    var revealCode by remember(portal.id) { mutableStateOf(false) }

    val expiryLabel = formatPortalExpiry(portal, strings.unlimited, strings.unknown)
    val daysRemaining = remember(portal.expiryDate, isKurdish) {
        formatRemainingDaysLabel(portal.expiryDate, isKurdish)
    }
    val expired = isPortalExpired(portal.expiryDate)
    val expiringSoon = isPortalExpiringSoon(portal.expiryDate)
    val isUnknown = portal.expiryDate.isBlank()
    val expiryColor = when {
        expired -> Color(0xFFFB7185)
        expiringSoon -> RatingAmber
        isUnknown -> Color(0xFFB6C4D8)
        else -> Color(0xFF34D399)
    }

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_hero_cinema)
    } else null

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF101622),
        border = BorderStroke(1.dp, Color(0xFF283750)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            AsyncImage(
                model = R.drawable.img_hero_cinema,
                contentDescription = null,
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.28f),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFF090D16).copy(alpha = 0.94f),
                                Color(0xFF0D1422).copy(alpha = 0.85f),
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        PortalTypeBadge(type = portal.type)
                        Text(
                            text = portal.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color(0xFFF3F7FD),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(onClick = onOpenSettings),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            onClick = onOpenSettings,
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF162033),
                            border = BorderStroke(1.dp, Color(0xFF283750)),
                            modifier = Modifier.testTag("home_switch_portals_button"),
                        ) {
                            Text(
                                text = "${strings.portals} ($portalCount)",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color(0xFFF3F7FD),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            )
                        }
                        Surface(
                            onClick = onSyncPortal,
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                            modifier = Modifier.testTag("sync_portal_button"),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = Color(0xFF38BDF8),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Sync,
                                        contentDescription = strings.syncNow,
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Server Host & Code Box (MAC / Xtream Username)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF0A0E17).copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, Color(0xFF22304A)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = portalHostDisplay(portal),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                color = Color(0xFF9EB0CA),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = portalPrimaryCode(portal, revealSensitive = revealCode),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = MonoFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = Color(0xFF38BDF8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (portal.type == PortalType.STALKER || portal.type == PortalType.XTREAM) {
                            IconButton(onClick = { revealCode = !revealCode }) {
                                Icon(
                                    imageVector = if (revealCode) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (revealCode) "Hide code" else "Show code",
                                    tint = Color(0xFF9EB0CA),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    val value = if (portal.type == PortalType.STALKER) portal.macAddress else portal.username
                                    if (value.isNotBlank()) clipboard.setText(AnnotatedString(value))
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy code",
                                    tint = Color(0xFF38BDF8),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // Expiration Date + Days Remaining + Connections Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = expiryColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (expired) "${strings.expired}: $expiryLabel" else strings.expiresOn(expiryLabel),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = MonoFamily,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = expiryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        daysRemaining?.let { daysText ->
                            QualityBadge(
                                label = daysText,
                                containerColor = expiryColor.copy(alpha = 0.16f),
                                contentColor = expiryColor,
                            )
                        }
                        if (portal.maxConnections.isNotBlank()) {
                            QualityBadge(
                                label = "${portal.activeConnections.ifBlank { "0" }}/${portal.maxConnections}",
                                containerColor = Color(0xFF1E293B),
                                contentColor = Color(0xFFE2E8F0),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedServerExpiryMiniCard(
    portal: PortalEntity,
    isActive: Boolean,
    isKurdish: Boolean,
    onClick: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val expired = isPortalExpired(portal.expiryDate)
    val expiringSoon = isPortalExpiringSoon(portal.expiryDate)
    val expiryColor = when {
        expired -> ErrorRose
        expiringSoon -> RatingAmber
        else -> OnlineEmerald
    }
    val badgeText = formatRemainingDaysLabel(portal.expiryDate, isKurdish)
        ?: formatPortalExpiry(portal, strings.unlimited, strings.unknown)

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else ObsidianBorder,
        ),
        modifier = Modifier
            .width(196.dp)
            .tvFocusable(shape = RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                PortalTypeBadge(type = portal.type)
                if (isActive) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = strings.active,
                        tint = OnlineEmerald,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = portal.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = portalPrimaryCode(portal, revealSensitive = false),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            QualityBadge(
                label = badgeText,
                containerColor = expiryColor.copy(alpha = 0.14f),
                contentColor = expiryColor,
            )
        }
    }
}

@Composable
private fun FormatSupportStrip() {
    val tags = listOf(
        "SD" to Color(0xFF94A3B8),
        "HD" to Color(0xFF38BDF8),
        "FHD 1080p" to Color(0xFF818CF8),
        "4K UHD" to RatingAmber,
        "HEVC/H.265" to OnlineEmerald,
        "HLS • TS • MKV" to CatchupTeal,
        "EXO • Media3 1.11.2" to Color(0xFF38BDF8),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tags.forEach { (label, color) ->
            QualityBadge(
                label = label,
                containerColor = color.copy(alpha = 0.12f),
                contentColor = color,
            )
        }
    }
}

@Composable
private fun SourceQuickCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.3f)),
        modifier = modifier.tvFocusable(shape = RoundedCornerShape(18.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    entry: WatchHistoryEntity,
    onClick: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val progress = if (entry.durationMs > 0L) {
        (entry.positionMs.toFloat() / entry.durationMs.toFloat()).coerceIn(0.03f, 1f)
    } else 0f

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .width(176.dp)
            .tvFocusable(shape = RoundedCornerShape(16.dp)),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            ) {
                PosterArtwork(
                    title = entry.title,
                    imageUrl = entry.logoUrl,
                    cornerRadius = 0.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                ) {
                    if (entry.contentType == ContentType.LIVE) {
                        LiveIndicatorBadge(strings.liveBadge)
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = strings.play,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (progress > 0f && entry.contentType != ContentType.LIVE) {
                LinearProgressIndicator(
                    progress = { progress },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = ObsidianBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.subtitle.isNotBlank()) {
                    Text(
                        text = entry.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoriteQuickCard(
    item: StreamItemEntity,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .width(126.dp)
            .tvFocusable(shape = RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                StreamLogoCard(
                    title = item.title,
                    logoUrl = item.logoUrl,
                    size = 56.dp,
                )
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = RatingAmber,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(16.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
