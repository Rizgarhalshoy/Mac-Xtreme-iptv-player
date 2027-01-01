package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AppPreferences
import com.example.data.local.AspectRatioMode
import com.example.data.local.BufferProfile
import com.example.data.local.DecoderMode
import com.example.data.local.PlayerEngineMode
import com.example.data.local.PortalEntity
import com.example.data.local.PortalType
import com.example.localization.AppLanguage
import com.example.localization.LocalAppStrings
import com.example.ui.components.PinDialog
import com.example.ui.components.PortalTypeBadge
import com.example.ui.components.QualityBadge
import com.example.ui.components.formatPortalExpiry
import com.example.ui.components.formatRemainingDaysLabel
import com.example.ui.components.isPortalExpired
import com.example.ui.components.isPortalExpiringSoon
import com.example.ui.components.portalHostDisplay
import com.example.ui.components.portalPrimaryCode
import com.example.ui.theme.AccentTheme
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
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.ThemeMode

@Composable
fun PortalsSettingsScreen(
    preferences: AppPreferences,
    portals: List<PortalEntity>,
    activePortal: PortalEntity?,
    isSyncing: Boolean = false,
    onBack: () -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onAddPortal: (PortalType) -> Unit,
    onBulkImport: () -> Unit = {},
    onDuplicatePortal: (PortalEntity) -> Unit = {},
    onEditPortal: (PortalEntity) -> Unit,
    onSwitchPortal: (Long) -> Unit,
    onSyncPortal: (PortalEntity) -> Unit,
    onDeletePortal: (PortalEntity) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit = {},
    onSelectAccentTheme: (AccentTheme) -> Unit,
    onSelectAspectRatio: (AspectRatioMode) -> Unit,
    onSelectPlayerEngine: (PlayerEngineMode) -> Unit = {},
    onSelectDecoderMode: (DecoderMode) -> Unit = {},
    onToggleTextureView: (Boolean) -> Unit = {},
    onSelectBufferProfile: (BufferProfile) -> Unit,
    onToggleExternalPlayer: (Boolean) -> Unit,
    onToggleAutoPlayLast: (Boolean) -> Unit,
    onToggleCompactMode: (Boolean) -> Unit,
    onSaveUserAgent: (String) -> Unit,
    onSetParentalPin: (String, Boolean) -> Unit,
    onToggleParental: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val strings = LocalAppStrings.current
    val context = LocalContext.current

    var portalToDelete by remember { mutableStateOf<PortalEntity?>(null) }
    var showPinSetupDialog by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var userAgentDraft by remember(preferences.userAgent) { mutableStateOf(preferences.userAgent) }
    var portalSearch by remember { mutableStateOf("") }
    var portalTypeFilter by remember { mutableStateOf<PortalType?>(null) }
    val isKurdish = preferences.language == AppLanguage.KURDISH
    val filteredPortals = remember(portals, portalSearch, portalTypeFilter) {
        portals.filter { p ->
            val matchType = portalTypeFilter == null || p.type == portalTypeFilter
            val q = portalSearch.trim()
            val matchQuery = q.isEmpty() ||
                p.name.contains(q, ignoreCase = true) ||
                p.serverUrl.contains(q, ignoreCase = true) ||
                p.macAddress.contains(q, ignoreCase = true) ||
                p.username.contains(q, ignoreCase = true)
            matchType && matchQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = strings.back,
                    tint = TextPrimary,
                )
            }
            Text(
                text = strings.settings,
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary,
            )
        }

        if (isSyncing) {
            LinearProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = ObsidianSurface,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Language Section
            item {
                SettingsSectionCard(title = strings.languageSection) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Language,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column {
                            Text(strings.languageTitle, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(strings.languageSubtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        AppLanguage.entries.forEach { lang ->
                            val selected = preferences.language == lang
                            Surface(
                                onClick = { onSelectLanguage(lang) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else ObsidianBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else ObsidianBorder,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_lang_${lang.code}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = lang.nativeLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.primary else TextPrimary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Portals Section (Unlimited Stalker, Xtream, M3U)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = "${strings.portalsSection} (${portals.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Text(
                                text = if (isKurdish) "بێ سنوور — کۆدی Xtream، MAC، یان M3U" else "Unlimited Xtream codes, MACs & links",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                            )
                        }
                        Button(
                            onClick = onBulkImport,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("settings_bulk_import_button"),
                        ) {
                            Icon(Icons.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isKurdish) "هاوردەکردنی بەکۆمەڵ" else "Bulk Import")
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onAddPortal(PortalType.STALKER) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("settings_add_portal_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.sourceTypeStalker)
                        }
                        OutlinedButton(
                            onClick = { onAddPortal(PortalType.XTREAM) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("settings_add_xtream_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.sourceTypeXtream)
                        }
                        OutlinedButton(
                            onClick = { onAddPortal(PortalType.M3U_URL) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ObsidianBorder),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.sourceTypeM3uUrl)
                        }
                    }

                    if (portals.size >= 2) {
                        OutlinedTextField(
                            value = portalSearch,
                            onValueChange = { portalSearch = it },
                            placeholder = {
                                Text(if (isKurdish) "گەڕان لە پۆرتاڵ، URL، MAC..." else "Search portal name, URL, MAC, user...")
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary)
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val filterOptions = listOf(
                                null to strings.allCategories,
                                PortalType.STALKER to strings.sourceTypeStalker,
                                PortalType.XTREAM to strings.sourceTypeXtream,
                                PortalType.M3U_URL to strings.sourceTypeM3uUrl,
                            )
                            filterOptions.forEach { (type, label) ->
                                FilterChip(
                                    selected = portalTypeFilter == type,
                                    onClick = { portalTypeFilter = type },
                                    label = { Text(label, maxLines = 1) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        containerColor = ObsidianSurfaceElevated,
                                        labelColor = TextSecondary,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            items(filteredPortals, key = { it.id }) { portal ->
                val isCurrent = activePortal?.id == portal.id
                PortalItemCard(
                    portal = portal,
                    isActive = isCurrent,
                    isKurdish = isKurdish,
                    onSelect = { onSwitchPortal(portal.id) },
                    onSync = { onSyncPortal(portal) },
                    onDuplicate = { onDuplicatePortal(portal) },
                    onEdit = { onEditPortal(portal) },
                    onDelete = { portalToDelete = portal },
                )
            }

            // Appearance Section
            item {
                SettingsSectionCard(title = strings.appearanceSection) {
                    Text(strings.themeModeTitle, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val themeOptions = listOf(
                            Triple(ThemeMode.DARK, strings.themeDark, Icons.Rounded.DarkMode),
                            Triple(ThemeMode.LIGHT, strings.themeLight, Icons.Rounded.LightMode),
                        )
                        themeOptions.forEach { (mode, label, icon) ->
                            val selected = preferences.themeMode == mode
                            Surface(
                                onClick = { onSelectThemeMode(mode) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else ObsidianBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else ObsidianBorder,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_theme_${mode.key}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (selected) MaterialTheme.colorScheme.primary else TextSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) MaterialTheme.colorScheme.primary else TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(strings.accentColorTitle, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AccentTheme.entries.forEach { theme ->
                            val selected = preferences.accentTheme == theme
                            val label = when (theme) {
                                AccentTheme.CYAN_SKY -> strings.accentCyan
                                AccentTheme.ELECTRIC_INDIGO -> strings.accentIndigo
                                AccentTheme.EMERALD_WAVE -> strings.accentEmerald
                                AccentTheme.AMBER_GOLD -> strings.accentAmber
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clickable { onSelectAccentTheme(theme) }
                                    .padding(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(theme.primary)
                                        .border(
                                            width = if (selected) 3.dp else 1.dp,
                                            color = if (selected) TextPrimary else ObsidianBorder,
                                            shape = CircleShape,
                                        )
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = label.take(7),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) theme.primary else TextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    SettingsToggleRow(
                        title = strings.compactModeTitle,
                        subtitle = strings.compactModeDesc,
                        checked = preferences.compactMode,
                        onCheckedChange = onToggleCompactMode,
                    )
                }
            }

            // Playback Section
            item {
                SettingsSectionCard(title = strings.playbackSection) {
                    Text(
                        text = if (isKurdish) "موتۆڕی پلەیەر" else "Video Player Engine",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val engines = listOf(
                            PlayerEngineMode.AUTO to if (isKurdish) "خۆکار (MPV + EXO)" else "Auto (MPV + EXO)",
                            PlayerEngineMode.MPV to if (isKurdish) "mpv HEVC/H.265" else "mpv-android HEVC/H.265",
                            PlayerEngineMode.EXO to "ExoPlayer Pro",
                        )
                        engines.forEach { (mode, label) ->
                            FilterChip(
                                selected = preferences.playerEngineMode == mode,
                                onClick = { onSelectPlayerEngine(mode) },
                                label = { Text(label, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                    containerColor = ObsidianBg,
                                    labelColor = TextSecondary,
                                ),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (isKurdish) "دیکۆدەری ڤیدیۆ" else "Video Decoder",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val decoders = listOf(
                            DecoderMode.HW_PLUS to "HW+ (Auto)",
                            DecoderMode.HW to "HW",
                            DecoderMode.SW to if (isKurdish) "SW (نەرمەکاڵا)" else "SW (FFmpeg)",
                        )
                        decoders.forEach { (mode, label) ->
                            FilterChip(
                                selected = preferences.decoderMode == mode,
                                onClick = { onSelectDecoderMode(mode) },
                                label = { Text(label, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                    containerColor = ObsidianBg,
                                    labelColor = TextSecondary,
                                ),
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    SettingsToggleRow(
                        title = if (isKurdish) "TextureView (چارەسەری شاشەی ڕەش)" else "TextureView (Black Screen Fix)",
                        subtitle = if (isKurdish) "بۆ شاشەی ڕەش لەسەر مۆبایل و تیڤی بە چالاک بیهێڵەرەوە" else "Keep enabled to prevent black screens in Compose overlays",
                        checked = preferences.useTextureView,
                        onCheckedChange = onToggleTextureView,
                    )

                    Spacer(Modifier.height(12.dp))
                    Text(strings.defaultAspectRatio, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val ratios = listOf(
                            AspectRatioMode.FIT to strings.aspectFit,
                            AspectRatioMode.FILL to strings.aspectFill,
                            AspectRatioMode.ZOOM to strings.aspectZoom,
                            AspectRatioMode.RATIO_16_9 to strings.aspect16_9,
                            AspectRatioMode.RATIO_4_3 to strings.aspect4_3,
                        )
                        ratios.forEach { (mode, label) ->
                            FilterChip(
                                selected = preferences.aspectRatioMode == mode,
                                onClick = { onSelectAspectRatio(mode) },
                                label = { Text(label, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                    containerColor = ObsidianBg,
                                    labelColor = TextSecondary,
                                ),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(strings.bufferProfile, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val profiles = listOf(
                            BufferProfile.LOW_LATENCY to strings.bufferLowLatency,
                            BufferProfile.NORMAL to strings.bufferNormal,
                            BufferProfile.STABLE to strings.bufferStable,
                            BufferProfile.ULTRA_4K to strings.bufferUltra4k,
                        )
                        profiles.forEach { (profile, label) ->
                            FilterChip(
                                selected = preferences.bufferProfile == profile,
                                onClick = { onSelectBufferProfile(profile) },
                                label = { Text(label, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                                    containerColor = ObsidianBg,
                                    labelColor = TextSecondary,
                                ),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    SettingsToggleRow(
                        title = strings.preferExternalPlayer,
                        subtitle = strings.preferExternalPlayerDesc,
                        checked = preferences.preferExternalPlayer,
                        onCheckedChange = onToggleExternalPlayer,
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingsToggleRow(
                        title = strings.autoPlayLastChannel,
                        subtitle = strings.autoPlayLastChannelDesc,
                        checked = preferences.autoPlayLastChannel,
                        onCheckedChange = onToggleAutoPlayLast,
                    )

                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = userAgentDraft,
                        onValueChange = { userAgentDraft = it },
                        label = { Text(strings.userAgentLabel) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFamily),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (userAgentDraft != preferences.userAgent) {
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = { onSaveUserAgent(userAgentDraft) }) {
                            Text(strings.save)
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showClearHistoryConfirm = true },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.clearHistory)
                    }
                }
            }

            // Parental Control Section
            item {
                SettingsSectionCard(title = strings.parentalSection) {
                    SettingsToggleRow(
                        title = strings.parentalControlTitle,
                        subtitle = strings.parentalControlDesc,
                        checked = preferences.parentalEnabled,
                        onCheckedChange = { enable ->
                            if (enable && preferences.parentalPin.isEmpty()) {
                                showPinSetupDialog = true
                            } else {
                                onToggleParental(enable)
                            }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { showPinSetupDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ObsidianBorder),
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.setPinTitle)
                    }
                }
            }

            // Legal Disclaimer & About
            item {
                SettingsSectionCard(title = strings.aboutSection) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "${strings.appName} • ${strings.versionLabel} 1.0.0",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    if (activePortal != null) {
                        val expiryLabel = formatPortalExpiry(activePortal, strings.unlimited, strings.unknown)
                        val expired = isPortalExpired(activePortal.expiryDate)
                        val expiringSoon = isPortalExpiringSoon(activePortal.expiryDate)
                        val isUnknown = activePortal.expiryDate.isBlank()
                        val expiryColor = when {
                            expired -> ErrorRose
                            expiringSoon -> RatingAmber
                            isUnknown -> TextSecondary
                            else -> OnlineEmerald
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ObsidianBg,
                            border = BorderStroke(1.dp, ObsidianBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = "${activePortal.name} (${activePortal.type.name})",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (activePortal.type == PortalType.M3U_FILE) {
                                        activePortal.localFileUri.substringAfterLast('/')
                                    } else {
                                        activePortal.serverUrl
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (expired) "${strings.expired}: $expiryLabel" else strings.expiresOn(expiryLabel),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = MonoFamily,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = expiryColor,
                                )
                                if (activePortal.maxConnections.isNotBlank()) {
                                    Text(
                                        text = strings.maxConnections("${activePortal.activeConnections.ifBlank { "0" }}/${activePortal.maxConnections}"),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                        color = TextSecondary,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ObsidianBg,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = strings.createdByText,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary,
                            )
                            Text(
                                text = strings.developerLink,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = MonoFamily,
                                    textDecoration = TextDecoration.Underline,
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clickable {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(strings.developerLink))
                                            )
                                        }
                                    }
                                    .padding(vertical = 4.dp)
                                    .testTag("about_developer_link"),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = strings.disclaimerTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = strings.disclaimerBody,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        }
    }

    portalToDelete?.let { portal ->
        AlertDialog(
            onDismissRequest = { portalToDelete = null },
            containerColor = ObsidianSurface,
            title = { Text(strings.delete, color = TextPrimary) },
            text = { Text(strings.deletePortalConfirm, color = TextSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeletePortal(portal)
                        portalToDelete = null
                    }
                ) { Text(strings.delete, color = ErrorRose) }
            },
            dismissButton = {
                TextButton(onClick = { portalToDelete = null }) {
                    Text(strings.cancel, color = TextSecondary)
                }
            },
        )
    }

    if (showClearHistoryConfirm) {
        AlertDialog(
            onDismissRequest = { showClearHistoryConfirm = false },
            containerColor = ObsidianSurface,
            title = { Text(strings.clearHistory, color = TextPrimary) },
            text = { Text(strings.clearHistoryConfirm, color = TextSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearHistory()
                        showClearHistoryConfirm = false
                    }
                ) { Text(strings.delete, color = ErrorRose) }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryConfirm = false }) {
                    Text(strings.cancel, color = TextSecondary)
                }
            },
        )
    }

    if (showPinSetupDialog) {
        PinDialog(
            title = strings.setPinTitle,
            onDismiss = { showPinSetupDialog = false },
            onSuccess = { pin ->
                onSetParentalPin(pin, true)
                showPinSetupDialog = false
            },
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PortalItemCard(
    portal: PortalEntity,
    isActive: Boolean,
    isKurdish: Boolean,
    onSelect: () -> Unit,
    onSync: () -> Unit,
    onDuplicate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val clipboard = LocalClipboardManager.current
    var revealCode by remember(portal.id) { mutableStateOf(false) }

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(18.dp),
        color = ObsidianSurfaceElevated,
        border = BorderStroke(
            1.dp,
            if (isActive) MaterialTheme.colorScheme.primary else ObsidianBorder,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PortalTypeBadge(portal.type)
                Text(
                    text = portal.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isActive) {
                    QualityBadge(
                        label = strings.portalActiveBadge,
                        containerColor = OnlineEmerald.copy(alpha = 0.16f),
                        contentColor = OnlineEmerald,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = portalHostDisplay(portal),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                color = TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (portal.type == PortalType.STALKER || portal.type == PortalType.XTREAM) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ObsidianBg,
                    border = BorderStroke(0.8.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (portal.type == PortalType.STALKER) "MAC: " else "USER: ",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                            color = TextTertiary,
                        )
                        Text(
                            text = portalPrimaryCode(portal, revealSensitive = revealCode),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = MonoFamily,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { revealCode = !revealCode }) {
                            Icon(
                                imageVector = if (revealCode) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (revealCode) "Hide code" else "Show code",
                                tint = TextSecondary,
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
                                contentDescription = "Copy server code",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            val expiryLabel = formatPortalExpiry(portal, strings.unlimited, strings.unknown)
            val daysLabel = remember(portal.expiryDate, isKurdish) {
                formatRemainingDaysLabel(portal.expiryDate, isKurdish)
            }
            val expired = isPortalExpired(portal.expiryDate)
            val expiringSoon = isPortalExpiringSoon(portal.expiryDate)
            val isUnknown = portal.expiryDate.isBlank()
            val expiryColor = when {
                expired -> ErrorRose
                expiringSoon -> RatingAmber
                isUnknown -> TextSecondary
                else -> OnlineEmerald
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QualityBadge(
                    label = if (expired) "${strings.expired}: $expiryLabel" else strings.expiresOn(expiryLabel),
                    containerColor = expiryColor.copy(alpha = 0.14f),
                    contentColor = expiryColor,
                )
                daysLabel?.let { dLabel ->
                    QualityBadge(
                        label = dLabel,
                        containerColor = expiryColor.copy(alpha = 0.22f),
                        contentColor = expiryColor,
                    )
                }
                if (portal.maxConnections.isNotBlank()) {
                    Text(
                        text = strings.maxConnections("${portal.activeConnections.ifBlank { "0" }}/${portal.maxConnections}"),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                        color = TextSecondary,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${strings.channelsCount(portal.liveCount)} • ${strings.moviesCount(portal.movieCount)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
                Row {
                    IconButton(onClick = onSync) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = strings.syncNow,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (portal.type != PortalType.M3U_FILE) {
                        IconButton(onClick = onDuplicate) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = if (isKurdish) "کۆدی تر بۆ هەمان سێرڤەر" else "Add another code for same server",
                                tint = TextSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = strings.edit,
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = strings.delete,
                            tint = ErrorRose,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
