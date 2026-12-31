package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CategoryEntity
import com.example.data.local.EpgProgramEntity
import com.example.data.local.StreamItemEntity
import com.example.localization.LocalAppStrings
import com.example.ui.components.DarkSearchBar
import com.example.ui.components.EmptySectionCard
import com.example.ui.components.QualityBadge
import com.example.ui.components.StreamLogoCard
import com.example.ui.components.extractQualityTag
import com.example.ui.components.tvFocusable
import com.example.ui.theme.CatchupTeal
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.RatingAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@Composable
fun LiveTvScreen(
    categories: List<CategoryEntity>,
    streams: List<StreamItemEntity>,
    epgPrograms: List<EpgProgramEntity>,
    selectedCategoryId: String,
    searchQuery: String,
    gridMode: Boolean,
    compactMode: Boolean,
    unlockedCategoryIds: Set<String>,
    parentalEnabled: Boolean,
    onSelectCategory: (String, Boolean) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleGridMode: () -> Unit,
    onPlayChannel: (StreamItemEntity) -> Unit,
    onToggleFavorite: (StreamItemEntity) -> Unit,
    onAddPortal: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val nowMs = remember { System.currentTimeMillis() }

    val currentProgramMap = remember(epgPrograms, nowMs) {
        epgPrograms
            .filter { it.startTimeMs <= nowMs && it.endTimeMs >= nowMs }
            .associateBy { it.channelEpgId }
    }

    val filteredStreams = remember(streams, selectedCategoryId, searchQuery) {
        streams.filter { item ->
            val matchesCat = when (selectedCategoryId) {
                "ALL" -> true
                "FAV" -> item.isFavorite
                else -> item.categoryId == selectedCategoryId
            }
            val matchesSearch = searchQuery.isBlank() ||
                item.title.contains(searchQuery, ignoreCase = true) ||
                item.categoryName.contains(searchQuery, ignoreCase = true)
            matchesCat && matchesSearch
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header + View Mode Toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = strings.navLive,
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                )
                Text(
                    text = strings.channelsCount(filteredStreams.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
            }
            IconButton(
                onClick = onToggleGridMode,
                modifier = Modifier.testTag("live_view_mode_toggle"),
            ) {
                Icon(
                    imageVector = if (gridMode) Icons.AutoMirrored.Rounded.FormatListBulleted else Icons.Rounded.GridView,
                    contentDescription = if (gridMode) strings.viewModeList else strings.viewModeGrid,
                    tint = TextPrimary,
                )
            }
        }

        // Search
        DarkSearchBar(
            query = searchQuery,
            hint = strings.searchChannelsHint,
            onQueryChange = onSearchChange,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(Modifier.height(10.dp))

        // Category Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                CategoryFilterChip(
                    label = strings.allCategories,
                    selected = selectedCategoryId == "ALL",
                    locked = false,
                    onClick = { onSelectCategory("ALL", false) },
                )
            }
            item {
                CategoryFilterChip(
                    label = strings.favorites,
                    selected = selectedCategoryId == "FAV",
                    locked = false,
                    onClick = { onSelectCategory("FAV", false) },
                )
            }
            items(categories, key = { it.id }) { cat ->
                val showLock = cat.isLocked && parentalEnabled && cat.remoteId !in unlockedCategoryIds
                CategoryFilterChip(
                    label = cat.name,
                    selected = selectedCategoryId == cat.remoteId,
                    locked = showLock,
                    onClick = { onSelectCategory(cat.remoteId, cat.isLocked) },
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (streams.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                EmptySectionCard(
                    icon = Icons.Rounded.LiveTv,
                    title = strings.emptyLiveTitle,
                    subtitle = strings.emptySectionHint,
                    actionLabel = strings.addPortal,
                    onAction = onAddPortal,
                )
            }
        } else if (filteredStreams.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                EmptySectionCard(
                    icon = if (selectedCategoryId == "FAV") Icons.Rounded.StarBorder else Icons.Rounded.LiveTv,
                    title = if (selectedCategoryId == "FAV") strings.noFavorites else strings.noResults,
                    subtitle = strings.searchChannelsHint,
                )
            }
        } else if (gridMode) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 148.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filteredStreams, key = { it.id }) { channel ->
                    LiveChannelGridCard(
                        channel = channel,
                        currentProgram = currentProgramMap[channel.epgChannelId],
                        onClick = { onPlayChannel(channel) },
                        onToggleFavorite = { onToggleFavorite(channel) },
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (compactMode) 6.dp else 9.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filteredStreams, key = { it.id }) { channel ->
                    LiveChannelRow(
                        channel = channel,
                        currentProgram = currentProgramMap[channel.epgChannelId],
                        compact = compactMode,
                        onClick = { onPlayChannel(channel) },
                        onToggleFavorite = { onToggleFavorite(channel) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterChip(
    label: String,
    selected: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = if (locked) {
            {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
        } else null,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
            selectedLabelColor = MaterialTheme.colorScheme.primary,
            containerColor = ObsidianSurfaceElevated,
            labelColor = TextSecondary,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = ObsidianBorder,
            selectedBorderColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@Composable
private fun LiveChannelRow(
    channel: StreamItemEntity,
    currentProgram: EpgProgramEntity?,
    compact: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val quality = extractQualityTag(channel.title)
    val now = System.currentTimeMillis()
    val progress = if (currentProgram != null && currentProgram.endTimeMs > currentProgram.startTimeMs) {
        ((now - currentProgram.startTimeMs).toFloat() / (currentProgram.endTimeMs - currentProgram.startTimeMs).toFloat())
            .coerceIn(0f, 1f)
    } else 0f

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusable(shape = RoundedCornerShape(16.dp), scaleFactor = 1.015f)
            .testTag("live_channel_row_${channel.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = channel.channelNumber.toString().padStart(3, '0'),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                color = TextTertiary,
                modifier = Modifier.width(30.dp),
            )
            StreamLogoCard(
                title = channel.title,
                logoUrl = channel.logoUrl,
                size = if (compact) 42.dp else 50.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = channel.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (quality != null) {
                        QualityBadge(label = quality)
                    }
                    if (channel.hasCatchup) {
                        QualityBadge(
                            label = "↺",
                            containerColor = CatchupTeal.copy(alpha = 0.16f),
                            contentColor = CatchupTeal,
                        )
                    }
                }
                if (currentProgram != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = currentProgram.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = ObsidianBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp),
                    )
                } else {
                    Text(
                        text = channel.categoryName,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = LocalAppStrings.current.favorites,
                    tint = if (channel.isFavorite) RatingAmber else TextTertiary,
                )
            }
        }
    }
}

@Composable
private fun LiveChannelGridCard(
    channel: StreamItemEntity,
    currentProgram: EpgProgramEntity?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier.tvFocusable(shape = RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "#${channel.channelNumber}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                    color = TextTertiary,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    Icon(
                        imageVector = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = LocalAppStrings.current.favorites,
                        tint = if (channel.isFavorite) RatingAmber else TextTertiary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            StreamLogoCard(
                title = channel.title,
                logoUrl = channel.logoUrl,
                size = 64.dp,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = channel.title,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = currentProgram?.title ?: channel.categoryName,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
