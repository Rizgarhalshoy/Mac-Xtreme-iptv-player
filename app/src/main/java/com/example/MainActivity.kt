package com.example

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.ContentType
import com.example.localization.LocalAppLanguage
import com.example.localization.LocalAppStrings
import com.example.localization.stringsFor
import com.example.ui.components.AddEditPortalDialog
import com.example.ui.components.BulkImportPortalsDialog
import com.example.ui.components.KurdishSignatureBanner
import com.example.ui.components.PinDialog
import com.example.ui.components.QuickStreamDialog
import com.example.ui.screens.EpgGuideScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LiveTvScreen
import com.example.ui.screens.MediaDetailScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.screens.PortalsSettingsScreen
import com.example.ui.screens.VodGridScreen
import com.example.ui.theme.KurdStbTheme
import com.example.ui.theme.ErrorRose
import com.example.ui.theme.MonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.ThemeMode
import com.example.ui.viewmodel.AppOverlayScreen
import com.example.ui.viewmodel.MainTab
import com.example.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val container = (application as KurdStbApplication).container
        setContent {
            val viewModel: MainViewModel = viewModel(
                factory = MainViewModel.Factory(
                    repository = container.iptvRepository,
                    prefsRepo = container.preferencesRepository,
                )
            )
            KurdStbApp(
                viewModel = viewModel,
                okHttpClient = container.okHttpClient,
                localStreamProxy = container.localStreamProxy,
                stalkerCookieJar = container.stalkerCookieJar,
            )
        }
    }
}

private data class NavItem(
    val tab: MainTab,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
)

@Composable
fun KurdStbApp(
    viewModel: MainViewModel,
    okHttpClient: okhttp3.OkHttpClient,
    localStreamProxy: com.example.data.remote.LocalStreamProxy,
    stalkerCookieJar: com.example.data.remote.StalkerCookieJar,
) {
    val context = LocalContext.current
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val portals by viewModel.portals.collectAsStateWithLifecycle()
    val activePortal by viewModel.activePortal.collectAsStateWithLifecycle()
    val liveCategories by viewModel.liveCategories.collectAsStateWithLifecycle()
    val movieCategories by viewModel.movieCategories.collectAsStateWithLifecycle()
    val seriesCategories by viewModel.seriesCategories.collectAsStateWithLifecycle()
    val liveStreams by viewModel.liveStreams.collectAsStateWithLifecycle()
    val movieStreams by viewModel.movieStreams.collectAsStateWithLifecycle()
    val seriesStreams by viewModel.seriesStreams.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val watchHistory by viewModel.watchHistory.collectAsStateWithLifecycle()
    val epgPrograms by viewModel.epgPrograms.collectAsStateWithLifecycle()

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val currentOverlay by viewModel.currentOverlay.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val syncStatusText by viewModel.syncStatusText.collectAsStateWithLifecycle()
    val isLoadingCategory by viewModel.isLoadingCategory.collectAsStateWithLifecycle()
    val syncError by viewModel.syncError.collectAsStateWithLifecycle()
    val isResolvingStream by viewModel.isResolvingStream.collectAsStateWithLifecycle()
    val portalDialog by viewModel.portalDialog.collectAsStateWithLifecycle()
    val showQuickStreamDialog by viewModel.showQuickStreamDialog.collectAsStateWithLifecycle()
    val showBulkImportDialog by viewModel.showBulkImportDialog.collectAsStateWithLifecycle()
    val mediaDetailState by viewModel.mediaDetailState.collectAsStateWithLifecycle()

    val liveCategoryId by viewModel.liveCategoryId.collectAsStateWithLifecycle()
    val liveShowingCategories by viewModel.liveShowingCategories.collectAsStateWithLifecycle()
    val liveCategoriesGridMode by viewModel.liveCategoriesGridMode.collectAsStateWithLifecycle()
    val liveSearch by viewModel.liveSearch.collectAsStateWithLifecycle()
    val liveGridMode by viewModel.liveGridMode.collectAsStateWithLifecycle()

    val movieCategoryId by viewModel.movieCategoryId.collectAsStateWithLifecycle()
    val movieSearch by viewModel.movieSearch.collectAsStateWithLifecycle()
    val movieSort by viewModel.movieSort.collectAsStateWithLifecycle()

    val seriesCategoryId by viewModel.seriesCategoryId.collectAsStateWithLifecycle()
    val seriesSearch by viewModel.seriesSearch.collectAsStateWithLifecycle()
    val seriesSort by viewModel.seriesSort.collectAsStateWithLifecycle()

    val epgDayOffset by viewModel.epgDayOffset.collectAsStateWithLifecycle()
    val epgSearch by viewModel.epgSearch.collectAsStateWithLifecycle()
    val unlockedCategoryIds by viewModel.unlockedCategoryIds.collectAsStateWithLifecycle()
    val pendingUnlockCategoryId by viewModel.pendingUnlockCategoryId.collectAsStateWithLifecycle()

    val strings = remember(preferences.language) { stringsFor(preferences.language) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val isTelevision = remember(context) {
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    val isDarkTheme = preferences.themeMode == ThemeMode.DARK
    LaunchedEffect(isDarkTheme) {
        val activity = context as? ComponentActivity ?: return@LaunchedEffect
        val style = if (isDarkTheme) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    CompositionLocalProvider(
        LocalAppLanguage provides preferences.language,
        LocalAppStrings provides strings,
        LocalLayoutDirection provides preferences.language.layoutDirection,
    ) {
        KurdStbTheme(
            accentTheme = preferences.accentTheme,
            themeMode = preferences.themeMode,
        ) {
            val navItems = listOf(
                NavItem(MainTab.HOME, strings.navHome, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
                NavItem(MainTab.LIVE, strings.navLive, Icons.Rounded.LiveTv, Icons.Outlined.LiveTv, "nav_live"),
                NavItem(MainTab.MOVIES, strings.navMovies, Icons.Rounded.Movie, Icons.Outlined.Movie, "nav_movies"),
                NavItem(MainTab.SERIES, strings.navSeries, Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary, "nav_series"),
                NavItem(MainTab.GUIDE, strings.navGuide, Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth, "nav_guide"),
            )

            Box(modifier = Modifier.fillMaxSize().background(ObsidianBg)) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useRail = isTelevision || maxWidth >= 700.dp

                    Scaffold(
                        containerColor = ObsidianBg,
                        snackbarHost = {
                            SnackbarHost(snackbarHostState) { data ->
                                Snackbar(
                                    snackbarData = data,
                                    containerColor = ObsidianSurfaceElevated,
                                    contentColor = TextPrimary,
                                    actionColor = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                        bottomBar = {
                            if (!useRail) {
                                NavigationBar(
                                    containerColor = ObsidianSurface,
                                    contentColor = TextPrimary,
                                    windowInsets = WindowInsets.navigationBars,
                                ) {
                                    navItems.forEach { item ->
                                        val selected = selectedTab == item.tab
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = { viewModel.selectTab(item.tab) },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                    contentDescription = item.label,
                                                )
                                            },
                                            label = { Text(item.label, maxLines = 1) },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                                unselectedIconColor = TextSecondary,
                                                unselectedTextColor = TextSecondary,
                                            ),
                                            modifier = Modifier.testTag(item.tag),
                                        )
                                    }
                                }
                            }
                        },
                    ) { innerPadding ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .then(if (useRail) Modifier.statusBarsPadding() else Modifier),
                        ) {
                            if (useRail) {
                                NavigationRail(
                                    containerColor = ObsidianSurface,
                                    contentColor = TextPrimary,
                                    modifier = Modifier.fillMaxHeight(),
                                ) {
                                    navItems.forEach { item ->
                                        val selected = selectedTab == item.tab
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = { viewModel.selectTab(item.tab) },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                    contentDescription = item.label,
                                                )
                                            },
                                            label = { Text(item.label, maxLines = 1) },
                                            colors = NavigationRailItemDefaults.colors(
                                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                                unselectedIconColor = TextSecondary,
                                                unselectedTextColor = TextSecondary,
                                            ),
                                            modifier = Modifier.testTag(item.tag),
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .widthIn(max = if (useRail) 1600.dp else 680.dp)
                                        .then(
                                            if (isTelevision) Modifier.padding(horizontal = 20.dp, vertical = 12.dp) else Modifier
                                        ),
                                ) {
                                    KurdishSignatureBanner()
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth(),
                                    ) {
                                        Crossfade(targetState = selectedTab, label = "tab_crossfade") { tab ->
                                        when (tab) {
                                            MainTab.HOME -> HomeScreen(
                                                activePortal = activePortal,
                                                portals = portals,
                                                portalCount = portals.size,
                                                liveCount = liveStreams.size,
                                                movieCount = movieStreams.size,
                                                seriesCount = seriesStreams.size,
                                                favorites = favorites,
                                                watchHistory = watchHistory,
                                                isSyncing = isSyncing,
                                                syncStatusText = syncStatusText,
                                                isDarkTheme = isDarkTheme,
                                                onToggleTheme = viewModel::toggleThemeMode,
                                                onToggleLanguage = viewModel::toggleLanguage,
                                                onOpenSettings = viewModel::openSettings,
                                                onAddPortal = viewModel::openAddPortalDialog,
                                                onBulkImport = viewModel::openBulkImportDialog,
                                                onSwitchPortal = viewModel::switchPortal,
                                                onSyncPortal = viewModel::syncActivePortal,
                                                onOpenQuickStream = viewModel::openQuickStreamDialog,
                                                onNavigateTab = viewModel::selectTab,
                                                onPlayStream = { viewModel.playStreamItem(context, it) },
                                                onOpenMediaDetail = viewModel::openMediaDetail,
                                                onResumeHistory = { viewModel.resumeHistoryItem(context, it) },
                                            )

                                            MainTab.LIVE -> LiveTvScreen(
                                                categories = liveCategories,
                                                streams = liveStreams,
                                                epgPrograms = epgPrograms,
                                                selectedCategoryId = liveCategoryId,
                                                showingCategories = liveShowingCategories,
                                                categoriesGridMode = liveCategoriesGridMode,
                                                searchQuery = liveSearch,
                                                gridMode = liveGridMode,
                                                compactMode = preferences.compactMode,
                                                unlockedCategoryIds = unlockedCategoryIds,
                                                parentalEnabled = preferences.parentalEnabled,
                                                onSelectCategory = viewModel::setLiveCategory,
                                                onBackToCategories = viewModel::backToLiveCategories,
                                                onToggleCategoriesGridMode = viewModel::toggleLiveCategoriesGridMode,
                                                onSearchChange = viewModel::setLiveSearch,
                                                onToggleGridMode = viewModel::toggleLiveGridMode,
                                                onPlayChannel = { viewModel.playStreamItem(context, it) },
                                                onToggleFavorite = viewModel::toggleFavorite,
                                                onAddPortal = { viewModel.openAddPortalDialog() },
                                                isSyncing = isSyncing,
                                                isLoadingCategory = isLoadingCategory,
                                                syncStatusText = syncStatusText,
                                            )

                                            MainTab.MOVIES -> VodGridScreen(
                                                contentType = ContentType.MOVIE,
                                                categories = movieCategories,
                                                items = movieStreams,
                                                selectedCategoryId = movieCategoryId,
                                                searchQuery = movieSearch,
                                                sortMode = movieSort,
                                                onSelectCategory = viewModel::setMovieCategory,
                                                onSearchChange = viewModel::setMovieSearch,
                                                onSortChange = viewModel::setMovieSort,
                                                onItemClick = viewModel::openMediaDetail,
                                                onAddPortal = { viewModel.openAddPortalDialog() },
                                                isSyncing = isSyncing,
                                                isLoadingCategory = isLoadingCategory,
                                                syncStatusText = syncStatusText,
                                            )

                                            MainTab.SERIES -> VodGridScreen(
                                                contentType = ContentType.SERIES,
                                                categories = seriesCategories,
                                                items = seriesStreams,
                                                selectedCategoryId = seriesCategoryId,
                                                searchQuery = seriesSearch,
                                                sortMode = seriesSort,
                                                onSelectCategory = viewModel::setSeriesCategory,
                                                onSearchChange = viewModel::setSeriesSearch,
                                                onSortChange = viewModel::setSeriesSort,
                                                onItemClick = viewModel::openMediaDetail,
                                                onAddPortal = { viewModel.openAddPortalDialog() },
                                                isSyncing = isSyncing,
                                                isLoadingCategory = isLoadingCategory,
                                                syncStatusText = syncStatusText,
                                            )

                                            MainTab.GUIDE -> EpgGuideScreen(
                                                liveStreams = liveStreams,
                                                epgPrograms = epgPrograms,
                                                dayOffset = epgDayOffset,
                                                searchQuery = epgSearch,
                                                isSyncing = isSyncing,
                                                onSelectDayOffset = viewModel::setEpgDayOffset,
                                                onSearchChange = viewModel::setEpgSearch,
                                                onRefreshEpg = viewModel::refreshEpg,
                                                onPlayLive = { viewModel.playStreamItem(context, it) },
                                                onPlayCatchup = { ch, prog -> viewModel.playCatchup(context, ch, prog) },
                                            )
                                        }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Full-screen Overlays (Settings, Media Detail, Media3 Video Player)
                when (val overlay = currentOverlay) {
                    AppOverlayScreen.None -> Unit

                    AppOverlayScreen.Settings -> PortalsSettingsScreen(
                        preferences = preferences,
                        portals = portals,
                        activePortal = activePortal,
                        isSyncing = isSyncing,
                        onBack = viewModel::popOverlay,
                        onSelectLanguage = viewModel::setLanguage,
                        onAddPortal = viewModel::openAddPortalDialog,
                        onBulkImport = viewModel::openBulkImportDialog,
                        onDuplicatePortal = viewModel::openDuplicatePortalDialog,
                        onEditPortal = viewModel::openEditPortalDialog,
                        onSwitchPortal = viewModel::switchPortal,
                        onSyncPortal = viewModel::syncPortal,
                        onDeletePortal = viewModel::deletePortal,
                        onSelectThemeMode = viewModel::setThemeMode,
                        onSelectAccentTheme = viewModel::setAccentTheme,
                        onSelectAspectRatio = viewModel::setAspectRatio,
                        onSelectPlayerEngine = viewModel::setPlayerEngineMode,
                        onSelectDecoderMode = viewModel::setDecoderMode,
                        onToggleTextureView = viewModel::setUseTextureView,
                        onSelectBufferProfile = viewModel::setBufferProfile,
                        onToggleExternalPlayer = viewModel::setPreferExternalPlayer,
                        onToggleAutoPlayLast = viewModel::setAutoPlayLastChannel,
                        onToggleCompactMode = viewModel::setCompactMode,
                        onSaveUserAgent = viewModel::setUserAgent,
                        onSetParentalPin = viewModel::setParentalPin,
                        onToggleParental = viewModel::setParentalEnabled,
                        onClearHistory = viewModel::clearHistory,
                    )

                    is AppOverlayScreen.MediaDetail -> MediaDetailScreen(
                        item = overlay.item,
                        detailState = mediaDetailState,
                        onBack = viewModel::popOverlay,
                        onToggleFavorite = { viewModel.toggleFavorite(overlay.item) },
                        onPlayMovie = { ext -> viewModel.playStreamItem(context, overlay.item, forceExternal = ext) },
                        onSelectSeason = viewModel::selectSeason,
                        onPlayEpisode = { ep, ext -> viewModel.playEpisode(context, overlay.item, ep, forceExternal = ext) },
                    )

                    is AppOverlayScreen.Player -> {
                        val favState = remember(favorites, overlay.request.streamItemId) {
                            favorites.any { it.id == overlay.request.streamItemId }
                        }
                        val matchedStream = remember(liveStreams, movieStreams, overlay.request.streamItemId) {
                            liveStreams.firstOrNull { it.id == overlay.request.streamItemId }
                                ?: movieStreams.firstOrNull { it.id == overlay.request.streamItemId }
                        }
                        PlayerScreen(
                            request = overlay.request,
                            okHttpClient = okHttpClient,
                            localStreamProxy = localStreamProxy,
                            stalkerCookieJar = stalkerCookieJar,
                            portalVerifyUrl = activePortal?.serverUrl,
                            bufferProfile = preferences.bufferProfile,
                            defaultAspectRatio = preferences.aspectRatioMode,
                            defaultEngineMode = preferences.playerEngineMode,
                            defaultDecoderMode = preferences.decoderMode,
                            defaultUseTextureView = preferences.useTextureView,
                            liveChannels = liveStreams,
                            epgPrograms = epgPrograms,
                            isFavorite = favState,
                            onBack = viewModel::popOverlay,
                            onSaveProgress = { pos, dur -> viewModel.savePlaybackProgress(overlay.request, pos, dur) },
                            onToggleFavorite = { matchedStream?.let(viewModel::toggleFavorite) },
                            onZapChannel = { delta -> viewModel.zapChannel(context, overlay.request.streamItemId, delta) },
                            onSelectChannel = { ch -> viewModel.playStreamItem(context, ch) },
                            onOpenExternalPlayer = { url, title -> viewModel.launchExternalPlayer(context, url, title) },
                            onRefreshStreamLink = if (activePortal?.type == com.example.data.local.PortalType.STALKER && overlay.request.cmd.isNotBlank()) {
                                { onResult -> viewModel.refreshActivePlayerLink(overlay.request, onResult) }
                            } else null,
                            onEngineModeChanged = viewModel::setPlayerEngineMode,
                            onDecoderModeChanged = viewModel::setDecoderMode,
                            onUseTextureViewChanged = viewModel::setUseTextureView,
                        )
                    }
                }

                // Stream Resolving Scrim
                if (isResolvingStream) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                // Modals
                if (portalDialog.visible) {
                    AddEditPortalDialog(
                        editingPortal = portalDialog.editingPortal,
                        initialType = portalDialog.initialType,
                        onDismiss = viewModel::dismissPortalDialog,
                        onSaveAndSync = viewModel::saveAndSyncPortal,
                        onSaveOnly = viewModel::savePortalOnly,
                        onSaveAndAddAnother = viewModel::saveAndKeepAddingPortal,
                        isKurdish = preferences.language == com.example.localization.AppLanguage.KURDISH,
                    )
                }

                if (showBulkImportDialog) {
                    BulkImportPortalsDialog(
                        isKurdish = preferences.language == com.example.localization.AppLanguage.KURDISH,
                        onDismiss = viewModel::dismissBulkImportDialog,
                        onImport = viewModel::bulkImportPortals,
                    )
                }

                if (showQuickStreamDialog) {
                    QuickStreamDialog(
                        onDismiss = viewModel::dismissQuickStreamDialog,
                        onPlay = { url, title -> viewModel.playQuickStream(context, url, title) },
                    )
                }

                pendingUnlockCategoryId?.let { catId ->
                    PinDialog(
                        title = strings.enterPinTitle,
                        expectedPin = preferences.parentalPin,
                        onDismiss = viewModel::dismissUnlockDialog,
                        onSuccess = { viewModel.confirmUnlockCategory(catId) },
                    )
                }

                var cfVerifyPortal by remember { mutableStateOf<com.example.data.local.PortalEntity?>(null) }

                syncError?.let { err ->
                    val isKurdish = preferences.language == com.example.localization.AppLanguage.KURDISH
                    val altUrl = err.alternateSchemeUrl
                    val altSchemeLabel = if (altUrl?.startsWith("https://", true) == true) "HTTPS" else "HTTP"
                    val showCfCheck = (err.rawError.contains("Cloudflare", true) ||
                        err.friendlyMessage.contains("Cloudflare", true) ||
                        err.rawError.contains("cf-mitigated", true)) &&
                        listOf("520", "521", "522", "523", "524", "525", "526").none { err.rawError.contains("HTTP $it") }
                    AlertDialog(
                        onDismissRequest = viewModel::dismissSyncError,
                        containerColor = ObsidianSurface,
                        title = {
                            Text(
                                text = if (isKurdish) "سێنککردن سەرکەوتوو نەبوو" else "Sync Failed",
                                color = ErrorRose,
                                style = MaterialTheme.typography.titleLarge,
                            )
                        },
                        text = {
                            Column {
                                Text(
                                    text = err.friendlyMessage,
                                    color = TextPrimary,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                if (err.normalizedUrl.isNotBlank()) {
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = err.normalizedUrl,
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if (err.rawError.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = err.rawError,
                                        color = TextTertiary,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFamily),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if (showCfCheck) {
                                    Spacer(Modifier.height(10.dp))
                                    TextButton(
                                        onClick = {
                                            cfVerifyPortal = err.portal
                                            viewModel.dismissSyncError()
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = if (isKurdish) "پشکنینی Cloudflare بکە" else "Verify Cloudflare",
                                            color = com.example.ui.theme.OnlineEmerald,
                                        )
                                    }
                                }
                                if (altUrl != null) {
                                    Spacer(Modifier.height(6.dp))
                                    TextButton(
                                        onClick = { viewModel.retryWithAlternateScheme(err.portal, altUrl) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = if (isKurdish) "تاقیکردنەوە بە $altSchemeLabel" else "Try switching to $altSchemeLabel",
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    viewModel.dismissSyncError()
                                    viewModel.syncPortal(err.portal)
                                },
                            ) {
                                Text(strings.retry)
                            }
                        },
                        dismissButton = {
                            Row {
                                TextButton(
                                    onClick = {
                                        viewModel.dismissSyncError()
                                        viewModel.openEditPortalDialog(err.portal)
                                    },
                                ) {
                                    Text(strings.edit, color = MaterialTheme.colorScheme.primary)
                                }
                                TextButton(onClick = viewModel::dismissSyncError) {
                                    Text(strings.close, color = TextSecondary)
                                }
                            }
                        },
                    )
                }

                cfVerifyPortal?.let { portalToVerify ->
                    val targetUrl = com.example.data.remote.PortalUrlHelper.normalizeServerUrl(portalToVerify.serverUrl)
                    com.example.ui.components.CloudflareVerifyDialog(
                        initialUrl = targetUrl,
                        cookieJar = stalkerCookieJar,
                        isKurdish = preferences.language == com.example.localization.AppLanguage.KURDISH,
                        onVerified = {
                            cfVerifyPortal = null
                            viewModel.syncPortal(portalToVerify)
                        },
                        onDismiss = { cfVerifyPortal = null },
                    )
                }
            }
        }
    }
}
