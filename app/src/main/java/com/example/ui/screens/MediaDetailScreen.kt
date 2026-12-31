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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.local.ContentType
import com.example.data.local.StreamItemEntity
import com.example.data.remote.EpisodeItem
import com.example.localization.LocalAppStrings
import com.example.ui.components.PosterArtwork
import com.example.ui.components.QualityBadge
import com.example.ui.components.RatingPill
import com.example.ui.components.tvFocusable
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.RatingAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.MediaDetailState

@Composable
fun MediaDetailScreen(
    item: StreamItemEntity,
    detailState: MediaDetailState,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayMovie: (forceExternal: Boolean) -> Unit,
    onSelectSeason: (Int) -> Unit,
    onPlayEpisode: (EpisodeItem, forceExternal: Boolean) -> Unit,
) {
    BackHandler(onBack = onBack)
    val strings = LocalAppStrings.current
    val detail = detailState.detail
    val isSeries = item.contentType == ContentType.SERIES

    val plot = detail?.plot?.ifBlank { item.plot } ?: item.plot
    val genre = detail?.genre?.ifBlank { item.genre } ?: item.genre
    val cast = detail?.cast?.ifBlank { item.cast } ?: item.cast
    val director = detail?.director?.ifBlank { item.director } ?: item.director
    val duration = detail?.duration?.ifBlank { item.duration } ?: item.duration
    val year = detail?.year?.ifBlank { item.year } ?: item.year
    val rating = if ((detail?.rating ?: 0f) > 0f) detail!!.rating else item.rating
    val backdropUrl = detail?.backdropUrl?.ifBlank { item.logoUrl } ?: item.logoUrl

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        // Backdrop Hero
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(290.dp)
            ) {
                if (backdropUrl.isNotBlank()) {
                    AsyncImage(
                        model = backdropUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    ObsidianBg.copy(alpha = 0.45f),
                                    ObsidianBg.copy(alpha = 0.72f),
                                    ObsidianBg,
                                )
                            )
                        )
                )
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = ObsidianBg.copy(alpha = 0.65f),
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = strings.back,
                                tint = TextPrimary,
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = ObsidianBg.copy(alpha = 0.65f),
                    ) {
                        IconButton(onClick = onToggleFavorite) {
                            Icon(
                                imageVector = if (item.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = strings.favorites,
                                tint = if (item.isFavorite) RatingAmber else TextPrimary,
                            )
                        }
                    }
                }

                // Poster + Title Overlay
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    PosterArtwork(
                        title = item.title,
                        imageUrl = item.logoUrl,
                        cornerRadius = 14.dp,
                        modifier = Modifier
                            .width(108.dp)
                            .aspectRatio(2f / 3f),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (rating > 0f) RatingPill(rating)
                            if (year.isNotBlank()) QualityBadge(year)
                            if (duration.isNotBlank()) QualityBadge(duration)
                        }
                    }
                }
            }
        }

        // Actions
        item {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (!isSeries) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { onPlayMovie(false) },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("detail_play_button"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(strings.play, style = MaterialTheme.typography.labelLarge)
                        }
                        OutlinedButton(
                            onClick = { onPlayMovie(true) },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ObsidianBorder),
                            modifier = Modifier.height(50.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = strings.openExternalPlayer,
                                tint = TextPrimary,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }

                if (detailState.loading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (isSeries) strings.seriesEpisodesLoading else strings.detailsLoading,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }

                if (plot.isNotBlank()) {
                    Text(
                        text = plot,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    Spacer(Modifier.height(12.dp))
                }

                if (genre.isNotBlank()) {
                    MetaLine(label = strings.genre, value = genre)
                }
                if (director.isNotBlank()) {
                    MetaLine(label = strings.director, value = director)
                }
                if (cast.isNotBlank()) {
                    MetaLine(label = strings.cast, value = cast)
                }
            }
        }

        // Series Seasons & Episodes
        if (isSeries) {
            val seasonsMap = detail?.episodesBySeason.orEmpty()
            if (seasonsMap.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            text = strings.seasons,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasonsMap.keys.toList()) { seasonNum ->
                                FilterChip(
                                    selected = detailState.selectedSeason == seasonNum,
                                    onClick = { onSelectSeason(seasonNum) },
                                    label = { Text(strings.seasonLabel(seasonNum)) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        containerColor = ObsidianSurfaceElevated,
                                        labelColor = TextSecondary,
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = detailState.selectedSeason == seasonNum,
                                        borderColor = ObsidianBorder,
                                        selectedBorderColor = MaterialTheme.colorScheme.primary,
                                    ),
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
                val episodes = seasonsMap[detailState.selectedSeason].orEmpty()
                items(episodes, key = { it.id }) { ep ->
                    EpisodeRowCard(
                        episode = ep,
                        onPlay = { onPlayEpisode(ep, false) },
                        onPlayExternal = { onPlayEpisode(ep, true) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                    )
                }
            } else if (!detailState.loading) {
                item {
                    Text(
                        text = strings.noEpisodesFound,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MetaLine(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EpisodeRowCard(
    episode: EpisodeItem,
    onPlay: () -> Unit,
    onPlayExternal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalAppStrings.current
    Surface(
        onClick = onPlay,
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = modifier
            .fillMaxWidth()
            .tvFocusable(shape = RoundedCornerShape(16.dp), scaleFactor = 1.02f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(92.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0E1420)),
                contentAlignment = Alignment.Center,
            ) {
                if (episode.imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = episode.imageUrl,
                        contentDescription = episode.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = strings.play,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${strings.episodeLabel(episode.episodeNumber)} • ${episode.title}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (episode.duration.isNotBlank()) {
                    Text(
                        text = episode.duration,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (episode.plot.isNotBlank()) {
                    Text(
                        text = episode.plot,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onPlayExternal) {
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = strings.openExternalPlayer,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
