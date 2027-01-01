package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CategoryEntity
import com.example.data.local.ContentType
import com.example.data.local.StreamItemEntity
import com.example.localization.LocalAppStrings
import com.example.ui.components.DarkSearchBar
import com.example.ui.components.EmptySectionCard
import com.example.ui.components.PosterArtwork
import com.example.ui.components.RatingPill
import com.example.ui.components.tvFocusable
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.RatingAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.VodSortMode

@Composable
fun VodGridScreen(
    contentType: ContentType,
    categories: List<CategoryEntity>,
    items: List<StreamItemEntity>,
    selectedCategoryId: String,
    searchQuery: String,
    sortMode: VodSortMode,
    onSelectCategory: (String) -> Unit,
    onSearchChange: (String) -> Unit,
    onSortChange: (VodSortMode) -> Unit,
    onItemClick: (StreamItemEntity) -> Unit,
    onAddPortal: () -> Unit,
    isSyncing: Boolean = false,
    isLoadingCategory: Boolean = false,
    syncStatusText: String = "",
) {
    val strings = LocalAppStrings.current
    val isSeries = contentType == ContentType.SERIES

    val filtered = remember(items, selectedCategoryId, searchQuery, sortMode) {
        val base = items.filter { item ->
            val matchCat = when (selectedCategoryId) {
                "ALL" -> true
                "FAV" -> item.isFavorite
                else -> item.categoryId == selectedCategoryId
            }
            val matchSearch = searchQuery.isBlank() ||
                item.title.contains(searchQuery, ignoreCase = true) ||
                item.genre.contains(searchQuery, ignoreCase = true)
            matchCat && matchSearch
        }
        when (sortMode) {
            VodSortMode.RECENT -> base.sortedByDescending { it.addedAt }
            VodSortMode.NAME -> base.sortedBy { it.title.lowercase() }
            VodSortMode.RATING -> base.sortedByDescending { it.rating }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (isSyncing || isLoadingCategory) {
            androidx.compose.material3.LinearProgressIndicator(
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
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = if (isSeries) strings.navSeries else strings.navMovies,
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                )
                Text(
                    text = if (isSeries) strings.seriesCount(filtered.size) else strings.moviesCount(filtered.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val sorts = listOf(
                    VodSortMode.RECENT to strings.sortRecent,
                    VodSortMode.RATING to strings.sortRating,
                    VodSortMode.NAME to strings.sortName,
                )
                sorts.forEach { (mode, label) ->
                    Surface(
                        onClick = { onSortChange(mode) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (sortMode == mode) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                        } else {
                            ObsidianSurfaceElevated
                        },
                        border = BorderStroke(
                            1.dp,
                            if (sortMode == mode) MaterialTheme.colorScheme.primary else ObsidianBorder,
                        ),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (sortMode == mode) MaterialTheme.colorScheme.primary else TextSecondary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        DarkSearchBar(
            query = searchQuery,
            hint = if (isSeries) strings.searchSeriesHint else strings.searchMoviesHint,
            onQueryChange = onSearchChange,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(Modifier.height(10.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                VodChip(strings.allCategories, selectedCategoryId == "ALL") { onSelectCategory("ALL") }
            }
            item {
                VodChip(strings.favorites, selectedCategoryId == "FAV") { onSelectCategory("FAV") }
            }
            items(categories, key = { it.id }) { cat ->
                VodChip(cat.name, selectedCategoryId == cat.remoteId) { onSelectCategory(cat.remoteId) }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (items.isEmpty() && categories.isEmpty() && !isSyncing) {
            Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                EmptySectionCard(
                    icon = if (isSeries) Icons.Rounded.VideoLibrary else Icons.Rounded.Movie,
                    title = if (isSeries) strings.emptySeriesTitle else strings.emptyMoviesTitle,
                    subtitle = strings.emptySectionHint,
                    actionLabel = strings.addPortal,
                    onAction = onAddPortal,
                )
            }
        } else if (filtered.isEmpty() && (isSyncing || isLoadingCategory)) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                EmptySectionCard(
                    icon = if (isSeries) Icons.Rounded.VideoLibrary else Icons.Rounded.Movie,
                    title = if (selectedCategoryId == "FAV") strings.noFavorites else strings.noResults,
                    subtitle = if (isSeries) strings.searchSeriesHint else strings.searchMoviesHint,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 114.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filtered, key = { it.id }) { item ->
                    PosterGridCard(item = item, onClick = { onItemClick(item) })
                }
            }
        }
    }
}

@Composable
private fun VodChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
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
private fun PosterGridCard(
    item: StreamItemEntity,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier.tvFocusable(shape = RoundedCornerShape(14.dp), scaleFactor = 1.04f),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
            ) {
                PosterArtwork(
                    title = item.title,
                    imageUrl = item.logoUrl,
                    cornerRadius = 0.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                if (item.rating > 0f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                    ) {
                        RatingPill(item.rating)
                    }
                }
                if (item.isFavorite) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = RatingAmber,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(18.dp),
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.year.isNotBlank()) {
                    Text(
                        text = item.year,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
            }
        }
    }
}
