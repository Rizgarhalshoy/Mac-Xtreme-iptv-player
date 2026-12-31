package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.EpgProgramEntity
import com.example.data.local.StreamItemEntity
import com.example.localization.LocalAppStrings
import com.example.ui.components.DarkSearchBar
import com.example.ui.components.EmptySectionCard
import com.example.ui.components.LiveIndicatorBadge
import com.example.ui.components.QualityBadge
import com.example.ui.components.StreamLogoCard
import com.example.ui.theme.CatchupTeal
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.ObsidianSurfaceHighest
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun EpgGuideScreen(
    liveStreams: List<StreamItemEntity>,
    epgPrograms: List<EpgProgramEntity>,
    dayOffset: Int,
    searchQuery: String,
    isSyncing: Boolean,
    onSelectDayOffset: (Int) -> Unit,
    onSearchChange: (String) -> Unit,
    onRefreshEpg: () -> Unit,
    onPlayLive: (StreamItemEntity) -> Unit,
    onPlayCatchup: (StreamItemEntity, EpgProgramEntity) -> Unit,
) {
    val strings = LocalAppStrings.current
    val nowMs = remember { System.currentTimeMillis() }

    val (dayStartMs, dayEndMs) = remember(dayOffset) {
        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, dayOffset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        start to cal.timeInMillis
    }

    val programsByChannel = remember(epgPrograms, dayStartMs, dayEndMs) {
        epgPrograms
            .filter { it.endTimeMs >= dayStartMs && it.startTimeMs <= dayEndMs }
            .groupBy { it.channelEpgId }
    }

    val filteredChannels = remember(liveStreams, searchQuery, programsByChannel) {
        liveStreams
            .filter { ch ->
                searchQuery.isBlank() ||
                    ch.title.contains(searchQuery, ignoreCase = true) ||
                    programsByChannel[ch.epgChannelId].orEmpty().any {
                        it.title.contains(searchQuery, ignoreCase = true)
                    }
            }
            .sortedByDescending { programsByChannel[it.epgChannelId].orEmpty().size }
            .take(80)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = strings.guideTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onRefreshEpg) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = strings.refreshEpg,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        DarkSearchBar(
            query = searchQuery,
            hint = strings.searchGuideHint,
            onQueryChange = onSearchChange,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(Modifier.height(10.dp))

        // Day Selector Tabs (Yesterday / Today / Tomorrow)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val days = listOf(
                -1 to strings.yesterday,
                0 to strings.today,
                1 to strings.tomorrow,
            )
            days.forEach { (offset, label) ->
                FilterChip(
                    selected = dayOffset == offset,
                    onClick = { onSelectDayOffset(offset) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                        containerColor = ObsidianSurfaceElevated,
                        labelColor = TextSecondary,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = dayOffset == offset,
                        borderColor = ObsidianBorder,
                        selectedBorderColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (epgPrograms.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                EmptySectionCard(
                    icon = Icons.Rounded.CalendarMonth,
                    title = strings.noEpgData,
                    subtitle = strings.loadXmltvHint,
                    actionLabel = strings.refreshEpg,
                    onAction = onRefreshEpg,
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filteredChannels, key = { it.id }) { channel ->
                    val progs = programsByChannel[channel.epgChannelId].orEmpty()
                    if (progs.isNotEmpty()) {
                        EpgChannelCard(
                            channel = channel,
                            programs = progs,
                            nowMs = nowMs,
                            onPlayLive = { onPlayLive(channel) },
                            onPlayCatchup = { prog -> onPlayCatchup(channel, prog) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EpgChannelCard(
    channel: StreamItemEntity,
    programs: List<EpgProgramEntity>,
    nowMs: Long,
    onPlayLive: () -> Unit,
    onPlayCatchup: (EpgProgramEntity) -> Unit,
) {
    val strings = LocalAppStrings.current
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                StreamLogoCard(
                    title = channel.title,
                    logoUrl = channel.logoUrl,
                    size = 42.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = channel.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = channel.categoryName,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
                if (channel.hasCatchup) {
                    QualityBadge(
                        label = strings.catchupBadge,
                        containerColor = CatchupTeal.copy(alpha = 0.16f),
                        contentColor = CatchupTeal,
                    )
                }
                Surface(
                    onClick = onPlayLive,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                ) {
                    Text(
                        text = strings.play,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(programs, key = { it.id }) { prog ->
                    val isLive = prog.startTimeMs <= nowMs && prog.endTimeMs >= nowMs
                    val isPast = prog.endTimeMs < nowMs
                    val canCatchup = isPast && (prog.hasArchive || channel.hasCatchup)
                    val progress = if (isLive && prog.endTimeMs > prog.startTimeMs) {
                        ((nowMs - prog.startTimeMs).toFloat() / (prog.endTimeMs - prog.startTimeMs).toFloat())
                            .coerceIn(0f, 1f)
                    } else 0f

                    Surface(
                        onClick = {
                            if (canCatchup) onPlayCatchup(prog) else onPlayLive()
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isLive) ObsidianSurfaceHighest else ObsidianBg.copy(alpha = 0.65f),
                        border = BorderStroke(
                            1.dp,
                            if (isLive) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else ObsidianBorder,
                        ),
                        modifier = Modifier.width(210.dp),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${timeFmt.format(Date(prog.startTimeMs))} – ${timeFmt.format(Date(prog.endTimeMs))}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                    color = if (isLive) MaterialTheme.colorScheme.primary else TextTertiary,
                                )
                                if (isLive) {
                                    LiveIndicatorBadge(strings.nowPlaying)
                                } else if (canCatchup) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = strings.watchCatchup,
                                        tint = CatchupTeal,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = prog.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (prog.description.isNotBlank()) {
                                Text(
                                    text = prog.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isLive) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { progress },
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = ObsidianBg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .background(ObsidianBg),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
