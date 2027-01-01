package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CategoryEntity
import com.example.data.local.EpgProgramEntity
import com.example.data.local.StreamItemEntity
import com.example.localization.AppLanguage
import com.example.localization.LocalAppLanguage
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

private data class LiveCategoryDisplayItem(
    val remoteId: String,
    val title: String,
    val count: Int,
    val isLocked: Boolean,
    val showLockBadge: Boolean,
    val icon: ImageVector,
    val accentColor: Color,
)

@Composable
fun LiveTvScreen(
    categories: List<CategoryEntity>,
    streams: List<StreamItemEntity>,
    epgPrograms: List<EpgProgramEntity>,
    selectedCategoryId: String,
    showingCategories: Boolean,
    categoriesGridMode: Boolean,
    searchQuery: String,
    gridMode: Boolean,
    compactMode: Boolean,
    unlockedCategoryIds: Set<String>,
    parentalEnabled: Boolean,
    onSelectCategory: (String, Boolean) -> Unit,
    onBackToCategories: () -> Unit,
    onToggleCategoriesGridMode: () -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleGridMode: () -> Unit,
    onPlayChannel: (StreamItemEntity) -> Unit,
    onToggleFavorite: (StreamItemEntity) -> Unit,
    onAddPortal: () -> Unit,
    isSyncing: Boolean = false,
    isLoadingCategory: Boolean = false,
    syncStatusText: String = "",
) {
    val strings = LocalAppStrings.current
    val isKurdish = LocalAppLanguage.current == AppLanguage.KURDISH
    val nowMs = remember { System.currentTimeMillis() }
    var categorySearch by remember { mutableStateOf("") }

    // Hardware/gesture/TV Back returns from Channels view to Categories view
    BackHandler(enabled = !showingCategories) {
        onBackToCategories()
    }

    val currentProgramMap = remember(epgPrograms, nowMs) {
        epgPrograms
            .filter { it.startTimeMs <= nowMs && it.endTimeMs >= nowMs }
            .associateBy { it.channelEpgId }
    }

    val categoryCounts = remember(streams) {
        streams.groupingBy { it.categoryId }.eachCount()
    }

    val favCount = remember(streams) {
        streams.count { it.isFavorite }
    }

    val primaryAccent = MaterialTheme.colorScheme.primary
    val categoryItems = remember(categories, streams.size, favCount, categoryCounts, unlockedCategoryIds, parentalEnabled, primaryAccent, strings) {
        buildList {
            add(
                LiveCategoryDisplayItem(
                    remoteId = "ALL",
                    title = strings.allCategories,
                    count = streams.size,
                    isLocked = false,
                    showLockBadge = false,
                    icon = Icons.Rounded.LiveTv,
                    accentColor = primaryAccent,
                )
            )
            add(
                LiveCategoryDisplayItem(
                    remoteId = "FAV",
                    title = strings.favorites,
                    count = favCount,
                    isLocked = false,
                    showLockBadge = false,
                    icon = Icons.Rounded.Star,
                    accentColor = RatingAmber,
                )
            )
            categories.forEach { cat ->
                val showLock = cat.isLocked && parentalEnabled && cat.remoteId !in unlockedCategoryIds
                add(
                    LiveCategoryDisplayItem(
                        remoteId = cat.remoteId,
                        title = cat.name,
                        count = categoryCounts[cat.remoteId] ?: 0,
                        isLocked = cat.isLocked,
                        showLockBadge = showLock,
                        icon = if (showLock) Icons.Rounded.Lock else Icons.Rounded.Folder,
                        accentColor = if (showLock) RatingAmber else CatchupTeal,
                    )
                )
            }
        }
    }

    val filteredCategories = remember(categoryItems, categorySearch) {
        val q = categorySearch.trim()
        if (q.isEmpty()) categoryItems
        else categoryItems.filter { it.title.contains(q, ignoreCase = true) }
    }

    val selectedCategoryTitle = remember(selectedCategoryId, categories, strings) {
        when (selectedCategoryId) {
            "ALL" -> strings.allCategories
            "FAV" -> strings.favorites
            else -> categories.firstOrNull { it.remoteId == selectedCategoryId }?.name ?: strings.navLive
        }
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

    if (streams.isEmpty() && categories.isEmpty() && !isSyncing) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.navLive,
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                )
            }
            Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                EmptySectionCard(
                    icon = Icons.Rounded.LiveTv,
                    title = strings.emptyLiveTitle,
                    subtitle = strings.emptySectionHint,
                    actionLabel = strings.addPortal,
                    onAction = onAddPortal,
                )
            }
        }
        return
    }

    if (showingCategories) {
        // ===== CATEGORIES GRID / LIST VIEW =====
        Column(modifier = Modifier.fillMaxSize()) {
            if (isSyncing || isLoadingCategory) {
                LinearProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = ObsidianSurfaceElevated,
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                )
                if (syncStatusText.isNotBlank()) {
                    Text(
                        text = syncStatusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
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
                        text = if (isKurdish) {
                            "${categories.size} بەش • ${streams.size} کەناڵ"
                        } else {
                            "${categories.size} categories • ${streams.size} channels"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
                IconButton(
                    onClick = onToggleCategoriesGridMode,
                    modifier = Modifier.testTag("live_category_view_toggle"),
                ) {
                    Icon(
                        imageVector = if (categoriesGridMode) {
                            Icons.AutoMirrored.Rounded.FormatListBulleted
                        } else {
                            Icons.Rounded.GridView
                        },
                        contentDescription = if (categoriesGridMode) strings.viewModeList else strings.viewModeGrid,
                        tint = TextPrimary,
                    )
                }
            }

            DarkSearchBar(
                query = categorySearch,
                hint = if (isKurdish) "گەڕان لە بەشەکاندا..." else "Search categories...",
                onQueryChange = { categorySearch = it },
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            Spacer(Modifier.height(12.dp))

            if (filteredCategories.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    EmptySectionCard(
                        icon = Icons.Rounded.Folder,
                        title = strings.noResults,
                        subtitle = if (isKurdish) "گەڕان لە بەشەکاندا..." else "Search categories...",
                    )
                }
            } else if (categoriesGridMode) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filteredCategories, key = { it.remoteId }) { cat ->
                        CategoryGridCard(
                            item = cat,
                            channelsLabel = strings.channelsCount(cat.count),
                            onClick = { onSelectCategory(cat.remoteId, cat.isLocked) },
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filteredCategories, key = { it.remoteId }) { cat ->
                        CategoryListRow(
                            item = cat,
                            channelsLabel = strings.channelsCount(cat.count),
                            onClick = { onSelectCategory(cat.remoteId, cat.isLocked) },
                        )
                    }
                }
            }
        }
    } else {
        // ===== SELECTED CATEGORY CHANNELS VIEW =====
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBackToCategories,
                    modifier = Modifier.testTag("live_back_to_categories_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = strings.back,
                        tint = TextPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedCategoryTitle,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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

            DarkSearchBar(
                query = searchQuery,
                hint = strings.searchChannelsHint,
                onQueryChange = onSearchChange,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            Spacer(Modifier.height(10.dp))

            if (isSyncing || isLoadingCategory) {
                LinearProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = ObsidianSurfaceElevated,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(3.dp),
                )
                Spacer(Modifier.height(6.dp))
            }

            if (filteredStreams.isEmpty() && (isSyncing || isLoadingCategory)) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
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
}

@Composable
private fun CategoryGridCard(
    item: LiveCategoryDisplayItem,
    channelsLabel: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusable(shape = RoundedCornerShape(18.dp), scaleFactor = 1.03f)
            .testTag("live_category_grid_${item.remoteId}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(item.accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = item.accentColor,
                        modifier = Modifier.size(22.dp),
                    )
                }
                QualityBadge(
                    label = item.count.toString(),
                    containerColor = ObsidianBg,
                    contentColor = TextSecondary,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = channelsLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CategoryListRow(
    item: LiveCategoryDisplayItem,
    channelsLabel: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusable(shape = RoundedCornerShape(16.dp), scaleFactor = 1.015f)
            .testTag("live_category_row_${item.remoteId}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(item.accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = null,
                    tint = item.accentColor,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = channelsLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                )
            }
            QualityBadge(
                label = item.count.toString(),
                containerColor = ObsidianBg,
                contentColor = item.accentColor,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = TextTertiary,
            )
        }
    }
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
