package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.ContentType
import com.example.data.local.PortalEntity
import com.example.data.local.PortalType
import com.example.data.local.StreamItemEntity
import com.example.data.local.WatchHistoryEntity
import com.example.localization.LocalAppStrings
import com.example.ui.components.EmptySectionCard
import com.example.ui.components.LanguageTogglePill
import com.example.ui.components.LiveIndicatorBadge
import com.example.ui.components.PortalTypeBadge
import com.example.ui.components.PosterArtwork
import com.example.ui.components.SectionHeader
import com.example.ui.components.StreamLogoCard
import com.example.ui.components.tvFocusable
import com.example.ui.components.formatPortalCodeLabel
import com.example.ui.components.formatPortalDateTime
import com.example.ui.components.formatPortalExpiry
import com.example.ui.components.isPortalExpired
import com.example.ui.components.isPortalExpiringSoon
import com.example.ui.theme.CatchupTeal
import com.example.ui.theme.ErrorRose
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.OnlineEmerald
import com.example.ui.theme.RatingAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.viewmodel.MainTab

@Composable
fun HomeScreen(
    activePortal: PortalEntity?,
    portalCount: Int = 0,
    liveCount: Int,
    movieCount: Int,
    seriesCount: Int,
    favorites: List<StreamItemEntity>,
    watchHistory: List<WatchHistoryEntity>,
    isSyncing: Boolean,
    onToggleLanguage: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddPortal: (PortalType) -> Unit,
    onSyncPortal: () -> Unit,
    onOpenQuickStream: () -> Unit,
    onNavigateTab: (MainTab) -> Unit,
    onPlayStream: (StreamItemEntity) -> Unit,
    onOpenMediaDetail: (StreamItemEntity) -> Unit,
    onResumeHistory: (WatchHistoryEntity) -> Unit,
) {
    val strings = LocalAppStrings.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Top Header Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val logoPreviewPainter = if (LocalInspectionMode.current) {
                        painterResource(R.drawable.ic_mx_logo)
                    } else null
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF020A17),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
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
                    Column {
                        Text(
                            text = strings.appName,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                        )
                        Text(
                            text = strings.appSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LanguageTogglePill(onToggle = onToggleLanguage)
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

        // Hero Banner / Active Portal Status Card
        item {
            HeroPortalCard(
                activePortal = activePortal,
                portalCount = portalCount,
                liveCount = liveCount,
                movieCount = movieCount,
                seriesCount = seriesCount,
                isSyncing = isSyncing,
                onSyncPortal = onSyncPortal,
                onAddPortal = { onAddPortal(PortalType.STALKER) },
                onOpenSettings = onOpenSettings,
            )
        }

        if (activePortal == null) {
            // MySTB Multi-Source Quick Setup Cards
            item {
                SectionHeader(title = strings.addNewSource)
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SourceQuickCard(
                            icon = Icons.Rounded.Router,
                            title = strings.addStalkerTitle,
                            subtitle = strings.addStalkerDesc,
                            accent = MaterialTheme.colorScheme.primary,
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

            // Direct Stream URL launcher
            item {
                QuickStreamBanner(onClick = onOpenQuickStream)
            }

            // Empty Artwork Card + Disclaimer
            item {
                EmptySectionCard(
                    icon = Icons.Rounded.LiveTv,
                    title = strings.noPortalTitle,
                    subtitle = strings.playerDisclaimerShort,
                    showArtwork = true,
                )
            }
        } else {
            // Browse Sections Grid
            item {
                SectionHeader(title = strings.browseBySection)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SectionTileCard(
                        icon = Icons.Rounded.LiveTv,
                        title = strings.navLive,
                        countLabel = liveCount.toString(),
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = { onNavigateTab(MainTab.LIVE) },
                        modifier = Modifier.weight(1f),
                    )
                    SectionTileCard(
                        icon = Icons.Rounded.Movie,
                        title = strings.navMovies,
                        countLabel = movieCount.toString(),
                        accent = Color(0xFF818CF8),
                        onClick = { onNavigateTab(MainTab.MOVIES) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SectionTileCard(
                        icon = Icons.Rounded.VideoLibrary,
                        title = strings.navSeries,
                        countLabel = seriesCount.toString(),
                        accent = CatchupTeal,
                        onClick = { onNavigateTab(MainTab.SERIES) },
                        modifier = Modifier.weight(1f),
                    )
                    SectionTileCard(
                        icon = Icons.Rounded.CalendarMonth,
                        title = strings.navGuide,
                        countLabel = "EPG",
                        accent = RatingAmber,
                        onClick = { onNavigateTab(MainTab.GUIDE) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Quick Stream URL Shortcut
            item {
                QuickStreamBanner(onClick = onOpenQuickStream)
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
        }
    }
}

@Composable
private fun HeroPortalCard(
    activePortal: PortalEntity?,
    portalCount: Int,
    liveCount: Int,
    movieCount: Int,
    seriesCount: Int,
    isSyncing: Boolean,
    onSyncPortal: () -> Unit,
    onAddPortal: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_hero_cinema)
    } else null

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (activePortal == null) 196.dp else 198.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            AsyncImage(
                model = R.drawable.img_hero_cinema,
                contentDescription = null,
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                ObsidianBg.copy(alpha = 0.25f),
                                ObsidianBg.copy(alpha = 0.90f),
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (activePortal == null) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            text = "STALKER • XTREAM • M3U • EPG",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = MonoFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Column {
                        Text(
                            text = strings.welcomeTitle,
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = strings.welcomeDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            onClick = onAddPortal,
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("hero_add_portal_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = strings.addPortal,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PortalTypeBadge(type = activePortal.type)
                            val isActive = activePortal.status.equals("Active", ignoreCase = true) || activePortal.status.isBlank()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (isActive) OnlineEmerald else RatingAmber)
                                )
                                Text(
                                    text = if (isActive) strings.active else activePortal.status,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isActive) OnlineEmerald else RatingAmber,
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                onClick = onAddPortal,
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                modifier = Modifier.testTag("home_quick_add_portal_button"),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = strings.addPortal,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Surface(
                                onClick = onOpenSettings,
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianBg.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, ObsidianBorder),
                                modifier = Modifier.testTag("home_switch_portals_button"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = "${strings.portals} ($portalCount)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                    )
                                }
                            }
                            Surface(
                                onClick = onSyncPortal,
                                shape = RoundedCornerShape(10.dp),
                                color = ObsidianBg.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, ObsidianBorder),
                                modifier = Modifier.testTag("sync_portal_button"),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isSyncing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Sync,
                                            contentDescription = strings.syncNow,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Column {
                        Text(
                            text = activePortal.name,
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(onClick = onOpenSettings),
                        )
                        Spacer(Modifier.height(6.dp))
                        val expiryLabel = formatPortalExpiry(activePortal, strings.unlimited)
                        val expired = isPortalExpired(activePortal.expiryDate)
                        val expiringSoon = isPortalExpiringSoon(activePortal.expiryDate)
                        val expiryColor = when {
                            expired -> ErrorRose
                            expiringSoon -> RatingAmber
                            else -> OnlineEmerald
                        }
                        val codeLabel = formatPortalCodeLabel(activePortal)
                        val syncDate = formatPortalDateTime(activePortal.lastSyncedAt)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ObsidianBg.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, ObsidianBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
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
                                    if (activePortal.maxConnections.isNotBlank()) {
                                        Text(
                                            text = strings.maxConnections("${activePortal.activeConnections.ifBlank { "0" }}/${activePortal.maxConnections}"),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                            color = TextSecondary,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Text(
                                    text = codeLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (syncDate.isNotBlank()) {
                                    Text(
                                        text = "Date: $syncDate",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                        color = TextTertiary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                text = strings.channelsCount(liveCount),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = strings.moviesCount(movieCount),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFA5B4FC),
                            )
                            Text(
                                text = strings.seriesCount(seriesCount),
                                style = MaterialTheme.typography.labelMedium,
                                color = CatchupTeal,
                            )
                        }
                    }
                }
            }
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
        border = BorderStroke(1.dp, ObsidianBorder),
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
private fun SectionTileCard(
    icon: ImageVector,
    title: String,
    countLabel: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = modifier.tvFocusable(shape = RoundedCornerShape(18.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                )
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFamily),
                    color = accent,
                )
            }
        }
    }
}

@Composable
private fun QuickStreamBanner(onClick: () -> Unit) {
    val strings = LocalAppStrings.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurfaceElevated.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusable(shape = RoundedCornerShape(18.dp))
            .testTag("quick_stream_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.quickStreamTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                )
                Text(
                    text = strings.quickStreamSubtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = TextTertiary,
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
