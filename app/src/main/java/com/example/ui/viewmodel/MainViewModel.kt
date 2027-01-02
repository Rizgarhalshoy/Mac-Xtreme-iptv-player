package com.example.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppPreferences
import com.example.data.local.AspectRatioMode
import com.example.data.local.BufferProfile
import com.example.data.local.CategoryEntity
import com.example.data.local.ContentType
import com.example.data.local.DecoderMode
import com.example.data.local.EpgProgramEntity
import com.example.data.local.PlayerEngineMode
import com.example.data.local.PortalEntity
import com.example.data.local.PortalType
import com.example.data.local.PreferencesRepository
import com.example.data.local.StreamItemEntity
import com.example.data.local.WatchHistoryEntity
import com.example.data.remote.CloudflareWebViewBridge
import com.example.data.remote.EpisodeItem
import com.example.data.remote.PortalUrlHelper
import com.example.data.remote.VodDetailInfo
import com.example.data.repository.IptvRepository
import com.example.localization.AppLanguage
import com.example.localization.stringsFor
import com.example.ui.theme.AccentTheme
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class MainTab {
    HOME,
    LIVE,
    MOVIES,
    SERIES,
    GUIDE,
}

enum class VodSortMode {
    RECENT,
    NAME,
    RATING,
}

data class PlaybackRequest(
    val streamKey: String,
    val streamItemId: Long,
    val contentType: ContentType,
    val title: String,
    val subtitle: String,
    val logoUrl: String,
    val streamUrl: String,
    val cmd: String = "",
    val initialPositionMs: Long = 0L,
    val isLive: Boolean = false,
    val isCatchup: Boolean = false,
    val epgChannelId: String = "",
    val headers: Map<String, String> = emptyMap(),
    val seriesEpisodeNumber: Int = 0,
    val refreshNonce: Int = 0,
    val autoVerifyCloudflare: Boolean = false,
)

sealed class AppOverlayScreen {
    data object None : AppOverlayScreen()
    data object Settings : AppOverlayScreen()
    data class MediaDetail(val item: StreamItemEntity) : AppOverlayScreen()
    data class Player(val request: PlaybackRequest) : AppOverlayScreen()
}

data class PortalDialogState(
    val visible: Boolean = false,
    val editingPortal: PortalEntity? = null,
    val initialType: PortalType = PortalType.STALKER,
)

data class MediaDetailState(
    val loading: Boolean = false,
    val detail: VodDetailInfo? = null,
    val selectedSeason: Int = 1,
    val error: String? = null,
)

data class SyncErrorInfo(
    val portal: PortalEntity,
    val normalizedUrl: String,
    val friendlyMessage: String,
    val rawError: String,
    val alternateSchemeUrl: String?,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val repository: IptvRepository,
    private val prefsRepo: PreferencesRepository,
) : ViewModel() {

    val preferences: StateFlow<AppPreferences> = prefsRepo.preferences
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())

    val portals: StateFlow<List<PortalEntity>> = repository.portals
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activePortal: StateFlow<PortalEntity?> = combine(portals, preferences) { list, prefs ->
        list.firstOrNull { it.id == prefs.activePortalId } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val activePortalIdFlow = activePortal
        .map { it?.id ?: -1L }
        .distinctUntilChanged()

    val liveCategories: StateFlow<List<CategoryEntity>> = activePortalIdFlow.flatMapLatest { id ->
        if (id > 0L) repository.observeCategories(id, ContentType.LIVE) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val movieCategories: StateFlow<List<CategoryEntity>> = activePortalIdFlow.flatMapLatest { id ->
        if (id > 0L) repository.observeCategories(id, ContentType.MOVIE) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val seriesCategories: StateFlow<List<CategoryEntity>> = activePortalIdFlow.flatMapLatest { id ->
        if (id > 0L) repository.observeCategories(id, ContentType.SERIES) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val liveStreams: StateFlow<List<StreamItemEntity>> = activePortalIdFlow.flatMapLatest { id ->
        if (id > 0L) repository.observeStreams(id, ContentType.LIVE) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val movieStreams: StateFlow<List<StreamItemEntity>> = activePortalIdFlow.flatMapLatest { id ->
        if (id > 0L) repository.observeStreams(id, ContentType.MOVIE) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val seriesStreams: StateFlow<List<StreamItemEntity>> = activePortalIdFlow.flatMapLatest { id ->
        if (id > 0L) repository.observeStreams(id, ContentType.SERIES) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favorites: StateFlow<List<StreamItemEntity>> = activePortalIdFlow.flatMapLatest { id ->
        if (id > 0L) repository.observeFavorites(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watchHistory: StateFlow<List<WatchHistoryEntity>> = activePortalIdFlow.flatMapLatest { id ->
        if (id > 0L) repository.observeWatchHistory(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val epgPrograms: StateFlow<List<EpgProgramEntity>> = activePortalIdFlow.flatMapLatest { id ->
        if (id > 0L) {
            val now = System.currentTimeMillis()
            repository.observeEpgInRange(
                portalId = id,
                fromMs = now - 30L * 60 * 60 * 1000,
                toMs = now + 48L * 60 * 60 * 1000,
            )
        } else {
            flowOf(emptyList())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Navigation & UI state
    private val _selectedTab = MutableStateFlow(MainTab.HOME)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _overlayStack = MutableStateFlow<List<AppOverlayScreen>>(emptyList())
    val overlayStack: StateFlow<List<AppOverlayScreen>> = _overlayStack.asStateFlow()

    val currentOverlay: StateFlow<AppOverlayScreen> = _overlayStack
        .map { it.lastOrNull() ?: AppOverlayScreen.None }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppOverlayScreen.None)

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncStatusText = MutableStateFlow("")
    val syncStatusText: StateFlow<String> = _syncStatusText.asStateFlow()

    private val _isLoadingCategory = MutableStateFlow(false)
    val isLoadingCategory: StateFlow<Boolean> = _isLoadingCategory.asStateFlow()

    private val inFlightCategoryLoads = mutableSetOf<String>()

    private val _syncError = MutableStateFlow<SyncErrorInfo?>(null)
    val syncError: StateFlow<SyncErrorInfo?> = _syncError.asStateFlow()

    private val _portalDialog = MutableStateFlow(PortalDialogState())
    val portalDialog: StateFlow<PortalDialogState> = _portalDialog.asStateFlow()

    private val _showQuickStreamDialog = MutableStateFlow(false)
    val showQuickStreamDialog: StateFlow<Boolean> = _showQuickStreamDialog.asStateFlow()

    private val _showBulkImportDialog = MutableStateFlow(false)
    val showBulkImportDialog: StateFlow<Boolean> = _showBulkImportDialog.asStateFlow()

    private val _mediaDetailState = MutableStateFlow(MediaDetailState())
    val mediaDetailState: StateFlow<MediaDetailState> = _mediaDetailState.asStateFlow()

    // Filter state
    private val _liveCategoryId = MutableStateFlow("ALL")
    val liveCategoryId: StateFlow<String> = _liveCategoryId.asStateFlow()

    private val _liveShowingCategories = MutableStateFlow(true)
    val liveShowingCategories: StateFlow<Boolean> = _liveShowingCategories.asStateFlow()

    private val _liveCategoriesGridMode = MutableStateFlow(true)
    val liveCategoriesGridMode: StateFlow<Boolean> = _liveCategoriesGridMode.asStateFlow()

    private val _liveSearch = MutableStateFlow("")
    val liveSearch: StateFlow<String> = _liveSearch.asStateFlow()

    private val _liveGridMode = MutableStateFlow(false)
    val liveGridMode: StateFlow<Boolean> = _liveGridMode.asStateFlow()

    private val _movieCategoryId = MutableStateFlow("ALL")
    val movieCategoryId: StateFlow<String> = _movieCategoryId.asStateFlow()

    private val _movieSearch = MutableStateFlow("")
    val movieSearch: StateFlow<String> = _movieSearch.asStateFlow()

    private val _movieSort = MutableStateFlow(VodSortMode.RECENT)
    val movieSort: StateFlow<VodSortMode> = _movieSort.asStateFlow()

    private val _seriesCategoryId = MutableStateFlow("ALL")
    val seriesCategoryId: StateFlow<String> = _seriesCategoryId.asStateFlow()

    private val _seriesSearch = MutableStateFlow("")
    val seriesSearch: StateFlow<String> = _seriesSearch.asStateFlow()

    private val _seriesSort = MutableStateFlow(VodSortMode.RECENT)
    val seriesSort: StateFlow<VodSortMode> = _seriesSort.asStateFlow()

    private val _epgDayOffset = MutableStateFlow(0) // -1 Yesterday, 0 Today, +1 Tomorrow
    val epgDayOffset: StateFlow<Int> = _epgDayOffset.asStateFlow()

    private val _epgSearch = MutableStateFlow("")
    val epgSearch: StateFlow<String> = _epgSearch.asStateFlow()

    private val _unlockedCategoryIds = MutableStateFlow<Set<String>>(emptySet())
    val unlockedCategoryIds: StateFlow<Set<String>> = _unlockedCategoryIds.asStateFlow()

    private val _pendingUnlockCategoryId = MutableStateFlow<String?>(null)
    val pendingUnlockCategoryId: StateFlow<String?> = _pendingUnlockCategoryId.asStateFlow()

    private val _isResolvingStream = MutableStateFlow(false)
    val isResolvingStream: StateFlow<Boolean> = _isResolvingStream.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    fun selectTab(tab: MainTab) {
        _selectedTab.value = tab
    }

    fun openSettings() {
        _overlayStack.value = _overlayStack.value + AppOverlayScreen.Settings
    }

    fun openMediaDetail(item: StreamItemEntity) {
        _overlayStack.value = _overlayStack.value + AppOverlayScreen.MediaDetail(item)
        _mediaDetailState.value = MediaDetailState(loading = true)
        val portal = activePortal.value
        val canFetchDetails = portal != null && (
            portal.type == PortalType.XTREAM ||
                (portal.type == PortalType.STALKER && item.contentType == ContentType.SERIES)
            )
        if (canFetchDetails) {
            viewModelScope.launch {
                runCatching {
                    repository.fetchVodDetails(portal, item, preferences.value.userAgent)
                }.onSuccess { detail ->
                    val firstSeason = detail?.episodesBySeason?.keys?.firstOrNull() ?: 1
                    _mediaDetailState.value = MediaDetailState(
                        loading = false,
                        detail = detail,
                        selectedSeason = firstSeason,
                    )
                }.onFailure { err ->
                    _mediaDetailState.value = MediaDetailState(
                        loading = false,
                        error = err.localizedMessage,
                    )
                }
            }
        } else {
            _mediaDetailState.value = MediaDetailState(loading = false)
        }
    }

    fun selectSeason(season: Int) {
        _mediaDetailState.value = _mediaDetailState.value.copy(selectedSeason = season)
    }

    fun popOverlay() {
        val current = _overlayStack.value
        if (current.isNotEmpty()) {
            _overlayStack.value = current.dropLast(1)
        }
    }

    fun setLiveCategory(catId: String, isLocked: Boolean) {
        val prefs = preferences.value
        if (isLocked && prefs.parentalEnabled && prefs.parentalPin.isNotEmpty() && catId !in _unlockedCategoryIds.value) {
            _pendingUnlockCategoryId.value = catId
        } else {
            _liveCategoryId.value = catId
            _liveSearch.value = ""
            _liveShowingCategories.value = false
            val catName = liveCategories.value.firstOrNull { it.remoteId == catId }?.name.orEmpty()
            triggerCategoryLoadIfNeeded(ContentType.LIVE, catId, catName)
        }
    }

    fun backToLiveCategories() {
        _liveSearch.value = ""
        _liveShowingCategories.value = true
    }

    fun toggleLiveCategoriesGridMode() {
        _liveCategoriesGridMode.value = !_liveCategoriesGridMode.value
    }

    fun dismissUnlockDialog() {
        _pendingUnlockCategoryId.value = null
    }

    fun confirmUnlockCategory(catId: String) {
        _unlockedCategoryIds.value = _unlockedCategoryIds.value + catId
        _liveCategoryId.value = catId
        _liveSearch.value = ""
        _liveShowingCategories.value = false
        _pendingUnlockCategoryId.value = null
        val catName = liveCategories.value.firstOrNull { it.remoteId == catId }?.name.orEmpty()
        triggerCategoryLoadIfNeeded(ContentType.LIVE, catId, catName)
    }

    fun setLiveSearch(q: String) { _liveSearch.value = q }
    fun toggleLiveGridMode() { _liveGridMode.value = !_liveGridMode.value }

    fun setMovieCategory(catId: String) {
        _movieCategoryId.value = catId
        val catName = movieCategories.value.firstOrNull { it.remoteId == catId }?.name.orEmpty()
        triggerCategoryLoadIfNeeded(ContentType.MOVIE, catId, catName)
    }
    fun setMovieSearch(q: String) { _movieSearch.value = q }
    fun setMovieSort(sort: VodSortMode) { _movieSort.value = sort }

    fun setSeriesCategory(catId: String) {
        _seriesCategoryId.value = catId
        val catName = seriesCategories.value.firstOrNull { it.remoteId == catId }?.name.orEmpty()
        triggerCategoryLoadIfNeeded(ContentType.SERIES, catId, catName)
    }
    fun setSeriesSearch(q: String) { _seriesSearch.value = q }
    fun setSeriesSort(sort: VodSortMode) { _seriesSort.value = sort }

    private fun triggerCategoryLoadIfNeeded(type: ContentType, catId: String, catName: String) {
        if (catId == "ALL" || catId == "FAV" || catId.isBlank()) return
        val portal = activePortal.value ?: return
        if (portal.type != PortalType.XTREAM && portal.type != PortalType.STALKER) return
        val hasItems = when (type) {
            ContentType.LIVE -> liveStreams.value.any { it.categoryId == catId }
            ContentType.MOVIE -> movieStreams.value.any { it.categoryId == catId }
            ContentType.SERIES -> seriesStreams.value.any { it.categoryId == catId }
        }
        if (hasItems) return
        val key = "${portal.id}_${type.name}_$catId"
        if (!inFlightCategoryLoads.add(key)) return
        viewModelScope.launch {
            _isLoadingCategory.value = true
            runCatching {
                repository.loadCategoryOnDemand(
                    portal = portal,
                    contentType = type,
                    categoryId = catId,
                    categoryName = catName,
                    userAgent = preferences.value.userAgent,
                )
            }
            inFlightCategoryLoads.remove(key)
            _isLoadingCategory.value = inFlightCategoryLoads.isNotEmpty()
        }
    }

    fun setEpgDayOffset(offset: Int) { _epgDayOffset.value = offset }
    fun setEpgSearch(q: String) { _epgSearch.value = q }

    // Language & Preferences
    fun setLanguage(lang: AppLanguage) {
        viewModelScope.launch { prefsRepo.setLanguage(lang) }
    }

    fun toggleLanguage() {
        val next = if (preferences.value.language == AppLanguage.KURDISH) {
            AppLanguage.ENGLISH
        } else {
            AppLanguage.KURDISH
        }
        setLanguage(next)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun toggleThemeMode() {
        val next = if (preferences.value.themeMode == ThemeMode.DARK) ThemeMode.LIGHT else ThemeMode.DARK
        setThemeMode(next)
    }

    fun setAccentTheme(theme: AccentTheme) {
        viewModelScope.launch { prefsRepo.setAccentTheme(theme) }
    }

    fun setAspectRatio(mode: AspectRatioMode) {
        viewModelScope.launch { prefsRepo.setAspectRatio(mode) }
    }

    fun setPlayerEngineMode(mode: PlayerEngineMode) {
        viewModelScope.launch { prefsRepo.setPlayerEngineMode(mode) }
    }

    fun setDecoderMode(mode: DecoderMode) {
        viewModelScope.launch { prefsRepo.setDecoderMode(mode) }
    }

    fun setUseTextureView(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setUseTextureView(enabled) }
    }

    fun setPreferExternalPlayer(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setPreferExternalPlayer(enabled) }
    }

    fun setAutoPlayLastChannel(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoPlayLastChannel(enabled) }
    }

    fun setBufferProfile(profile: BufferProfile) {
        viewModelScope.launch { prefsRepo.setBufferProfile(profile) }
    }

    fun setCompactMode(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setCompactMode(enabled) }
    }

    fun setUserAgent(userAgent: String) {
        viewModelScope.launch { prefsRepo.setUserAgent(userAgent) }
    }

    fun setParentalPin(pin: String, enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setParentalPin(pin, enabled)
            _unlockedCategoryIds.value = emptySet()
        }
    }

    fun setParentalEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setParentalEnabled(enabled)
            if (!enabled) _unlockedCategoryIds.value = emptySet()
        }
    }

    fun toggleCategoryLock(category: CategoryEntity) {
        viewModelScope.launch {
            repository.setCategoryLocked(category.id, !category.isLocked)
        }
    }

    // Portals
    fun openAddPortalDialog(type: PortalType = PortalType.STALKER) {
        _portalDialog.value = PortalDialogState(visible = true, editingPortal = null, initialType = type)
    }

    fun openEditPortalDialog(portal: PortalEntity) {
        _portalDialog.value = PortalDialogState(visible = true, editingPortal = portal, initialType = portal.type)
    }

    fun dismissPortalDialog() {
        _portalDialog.value = PortalDialogState(visible = false)
    }

    fun openQuickStreamDialog() { _showQuickStreamDialog.value = true }
    fun dismissQuickStreamDialog() { _showQuickStreamDialog.value = false }

    fun openBulkImportDialog() { _showBulkImportDialog.value = true }
    fun dismissBulkImportDialog() { _showBulkImportDialog.value = false }

    fun openDuplicatePortalDialog(portal: PortalEntity) {
        _portalDialog.value = PortalDialogState(
            visible = true,
            editingPortal = PortalEntity(
                id = 0L,
                name = "",
                type = portal.type,
                serverUrl = portal.serverUrl,
                epgUrl = portal.epgUrl,
                customEndpointPath = portal.customEndpointPath,
            ),
            initialType = portal.type,
        )
    }

    fun saveAndKeepAddingPortal(portal: PortalEntity) {
        val isKurdish = preferences.value.language == AppLanguage.KURDISH
        viewModelScope.launch {
            runCatching {
                val id = repository.savePortalOnly(portal.copy(id = 0L))
                if (preferences.value.activePortalId <= 0L) {
                    prefsRepo.setActivePortalId(id)
                }
            }.onSuccess {
                _messages.tryEmit(if (isKurdish) "پۆرتاڵ زیاد کرا" else "Portal added")
            }.onFailure { err ->
                _messages.tryEmit(err.message ?: "Save failed")
            }
        }
    }

    fun savePortalOnly(portal: PortalEntity) {
        _portalDialog.value = PortalDialogState(visible = false)
        val isKurdish = preferences.value.language == AppLanguage.KURDISH
        viewModelScope.launch {
            runCatching {
                val id = repository.savePortalOnly(portal)
                if (preferences.value.activePortalId <= 0L) {
                    prefsRepo.setActivePortalId(id)
                }
            }.onSuccess {
                _messages.tryEmit(if (isKurdish) "پۆرتاڵ پاشەکەوت کرا" else "Portal saved")
            }.onFailure { err ->
                _messages.tryEmit(err.message ?: "Save failed")
            }
        }
    }

    fun bulkImportPortals(rawText: String) {
        _showBulkImportDialog.value = false
        val isKurdish = preferences.value.language == AppLanguage.KURDISH
        val parsed = PortalUrlHelper.parseBulkPortals(rawText)
        if (parsed.isEmpty()) {
            _messages.tryEmit(if (isKurdish) "هیچ لینکێکی دروست نەدۆزرایەوە" else "No valid portal links found")
            return
        }
        viewModelScope.launch {
            runCatching {
                repository.saveBulkPortals(parsed)
            }.onSuccess { added ->
                _messages.tryEmit(
                    if (isKurdish) "$added پۆرتاڵی نوێ زیاد کرا (کۆی گشتی بێ سنوور)"
                    else "Added $added new portal(s) (unlimited supported)"
                )
            }.onFailure { err ->
                _messages.tryEmit(err.message ?: "Import failed")
            }
        }
    }

    fun refreshActivePlayerLink(
        request: PlaybackRequest,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> },
    ) {
        val portal = activePortal.value
        if (portal == null || portal.type != PortalType.STALKER || request.cmd.isBlank()) {
            onComplete(false, null)
            return
        }
        viewModelScope.launch {
            val result = runCatching {
                repository.resolvePlayableUrl(
                    portal,
                    StreamItemEntity(
                        id = request.streamItemId,
                        portalId = portal.id,
                        remoteId = "",
                        contentType = request.contentType,
                        title = request.title,
                        categoryId = "",
                        categoryName = "",
                        cmd = request.cmd,
                        streamUrl = request.streamUrl,
                    ),
                    preferences.value.userAgent,
                    forceRefresh = true,
                    seriesEpisodeNumber = request.seriesEpisodeNumber,
                )
            }
            val freshUrl = result.getOrNull()
            if (!freshUrl.isNullOrBlank()) {
                pushOrReplacePlayer(
                    request.copy(
                        streamUrl = freshUrl,
                        headers = repository.buildPlaybackHeaders(portal, preferences.value.userAgent, freshUrl),
                        refreshNonce = request.refreshNonce + 1,
                        autoVerifyCloudflare = false,
                    )
                )
                onComplete(true, null)
            } else {
                onComplete(false, result.exceptionOrNull()?.message)
            }
        }
    }

    fun dismissSyncError() {
        _syncError.value = null
    }

    fun retryWithAlternateScheme(portal: PortalEntity, alternateUrl: String) {
        _syncError.value = null
        saveAndSyncPortal(portal.copy(serverUrl = alternateUrl))
    }

    private fun formatSyncProgress(
        language: AppLanguage,
        stage: String,
        categoriesCount: Int,
        liveCount: Int,
        movieCount: Int,
        seriesCount: Int,
    ): String {
        val isKurdish = language == AppLanguage.KURDISH
        return when (stage) {
            "CATEGORIES" -> if (isKurdish) {
                "$categoriesCount بەش وەرگیرا • بارکردنی کەناڵ و فیلم..."
            } else {
                "$categoriesCount categories loaded • Loading channels & VOD..."
            }
            "LIVE" -> if (isKurdish) {
                "$categoriesCount بەش • $liveCount کەناڵ ئامادەیە..."
            } else {
                "$categoriesCount categories • $liveCount live ready..."
            }
            "MOVIE" -> if (isKurdish) {
                "$categoriesCount بەش • $liveCount کەناڵ • $movieCount فیلم..."
            } else {
                "$categoriesCount categories • $liveCount live • $movieCount movies..."
            }
            "SERIES" -> if (isKurdish) {
                "$categoriesCount بەش • $liveCount کەناڵ • $movieCount فیلم • $seriesCount زنجیرە"
            } else {
                "$categoriesCount categories • $liveCount live • $movieCount movies • $seriesCount series"
            }
            else -> if (isKurdish) {
                "بارکردنی بەشەکان لە سێرڤەر..."
            } else {
                "Loading categories from server..."
            }
        }
    }

    private fun isGenuineCloudflareMessage(detail: String): Boolean {
        if (detail.isBlank()) return false
        val is52x = listOf("HTTP 520", "HTTP 521", "HTTP 522", "HTTP 523", "HTTP 524", "HTTP 525", "HTTP 526")
            .any { detail.contains(it, ignoreCase = true) }
        return !is52x && detail.contains("Cloudflare", ignoreCase = true)
    }

    private fun isGenuineCloudflareError(err: Throwable): Boolean =
        isGenuineCloudflareMessage(err.message.orEmpty())

    fun saveAndSyncPortal(portal: PortalEntity) {
        _portalDialog.value = PortalDialogState(visible = false)
        _syncError.value = null
        _isSyncing.value = true
        val language = preferences.value.language
        val strings = stringsFor(language)
        _syncStatusText.value = formatSyncProgress(language, "INIT", 0, 0, 0, 0)
        val normalizedUrl = if (portal.type != PortalType.M3U_FILE) {
            PortalUrlHelper.normalizeServerUrl(portal.serverUrl)
        } else {
            portal.localFileUri
        }
        val normalizedPortal = portal.copy(
            serverUrl = if (portal.type != PortalType.M3U_FILE) normalizedUrl else portal.serverUrl,
            macAddress = PortalUrlHelper.normalizeMacAddress(portal.macAddress),
        )
        viewModelScope.launch {
            var savedPortalId = normalizedPortal.id
            val attempt = runCatching {
                repository.savePortalAndSync(
                    portal = normalizedPortal,
                    userAgent = preferences.value.userAgent,
                    onPortalSaved = { savedId ->
                        savedPortalId = savedId
                        viewModelScope.launch {
                            prefsRepo.setActivePortalId(savedId)
                            resetFilters()
                        }
                    },
                    onProgress = { stage, catCount, liveCount, movieCount, seriesCount ->
                        _syncStatusText.value = formatSyncProgress(
                            language, stage, catCount, liveCount, movieCount, seriesCount
                        )
                    },
                )
            }
            val finalResult = if (
                attempt.isFailure &&
                normalizedPortal.type != PortalType.M3U_FILE &&
                isGenuineCloudflareError(attempt.exceptionOrNull()!!)
            ) {
                _syncStatusText.value = if (language == AppLanguage.KURDISH) {
                    "پشکنینی خۆکاری Cloudflare..."
                } else {
                    "Auto-verifying Cloudflare..."
                }
                val verified = CloudflareWebViewBridge.ensureVerified(
                    targetUrl = normalizedUrl,
                    forceFreshClearance = true,
                )
                if (verified) {
                    val savedPortal = repository.getPortalById(savedPortalId)
                        ?: normalizedPortal.copy(id = savedPortalId)
                    runCatching {
                        repository.syncPortal(
                            portal = savedPortal,
                            userAgent = preferences.value.userAgent,
                            onProgress = { stage, catCount, liveCount, movieCount, seriesCount ->
                                _syncStatusText.value = formatSyncProgress(
                                    language, stage, catCount, liveCount, movieCount, seriesCount
                                )
                            },
                        )
                    }
                } else {
                    attempt
                }
            } else {
                attempt
            }
            finalResult.onSuccess { summary ->
                _messages.tryEmit(strings.syncSuccess(summary.liveCount, summary.movieCount, summary.seriesCount))
                val epgUrl = summary.epgUrlToLoad
                if (!epgUrl.isNullOrBlank()) {
                    // Refresh XMLTV EPG in the background without blocking UI or sync spinner
                    launch {
                        runCatching {
                            repository.refreshXmltvEpg(summary.portal.id, epgUrl, preferences.value.userAgent)
                        }
                    }
                }
            }.onFailure { err ->
                val friendly = formatNetworkError(err, normalizedUrl, language)
                _syncError.value = SyncErrorInfo(
                    portal = normalizedPortal.copy(id = savedPortalId),
                    normalizedUrl = normalizedUrl,
                    friendlyMessage = friendly,
                    rawError = "${err::class.java.simpleName}: ${err.message.orEmpty()}",
                    alternateSchemeUrl = if (normalizedPortal.type != PortalType.M3U_FILE) {
                        PortalUrlHelper.toggleHttpScheme(normalizedUrl)
                    } else null,
                )
                _messages.tryEmit(strings.syncFailed(friendly))
            }
            _isSyncing.value = false
            _syncStatusText.value = ""
        }
    }

    fun switchPortal(portalId: Long) {
        viewModelScope.launch {
            prefsRepo.setActivePortalId(portalId)
            resetFilters()
        }
    }

    fun syncActivePortal() {
        val portal = activePortal.value ?: return
        syncPortal(portal)
    }

    fun syncPortal(portal: PortalEntity) {
        if (_isSyncing.value) return
        _syncError.value = null
        _isSyncing.value = true
        val language = preferences.value.language
        val strings = stringsFor(language)
        _syncStatusText.value = formatSyncProgress(language, "INIT", 0, 0, 0, 0)
        val normalizedUrl = if (portal.type != PortalType.M3U_FILE) {
            PortalUrlHelper.normalizeServerUrl(portal.serverUrl)
        } else {
            portal.localFileUri
        }
        viewModelScope.launch {
            val attempt = runCatching {
                repository.syncPortal(
                    portal = portal,
                    userAgent = preferences.value.userAgent,
                    onProgress = { stage, catCount, liveCount, movieCount, seriesCount ->
                        _syncStatusText.value = formatSyncProgress(
                            language, stage, catCount, liveCount, movieCount, seriesCount
                        )
                    },
                )
            }
            val finalResult = if (
                attempt.isFailure &&
                portal.type != PortalType.M3U_FILE &&
                isGenuineCloudflareError(attempt.exceptionOrNull()!!)
            ) {
                _syncStatusText.value = if (language == AppLanguage.KURDISH) {
                    "پشکنینی خۆکاری Cloudflare..."
                } else {
                    "Auto-verifying Cloudflare..."
                }
                val verified = CloudflareWebViewBridge.ensureVerified(
                    targetUrl = normalizedUrl,
                    forceFreshClearance = true,
                )
                if (verified) {
                    runCatching {
                        repository.syncPortal(
                            portal = portal,
                            userAgent = preferences.value.userAgent,
                            onProgress = { stage, catCount, liveCount, movieCount, seriesCount ->
                                _syncStatusText.value = formatSyncProgress(
                                    language, stage, catCount, liveCount, movieCount, seriesCount
                                )
                            },
                        )
                    }
                } else {
                    attempt
                }
            } else {
                attempt
            }
            finalResult.onSuccess { summary ->
                _messages.tryEmit(strings.syncSuccess(summary.liveCount, summary.movieCount, summary.seriesCount))
                val epgUrl = summary.epgUrlToLoad
                if (!epgUrl.isNullOrBlank()) {
                    launch {
                        runCatching {
                            repository.refreshXmltvEpg(summary.portal.id, epgUrl, preferences.value.userAgent)
                        }
                    }
                }
            }.onFailure { err ->
                val friendly = formatNetworkError(err, normalizedUrl, language)
                _syncError.value = SyncErrorInfo(
                    portal = portal.copy(
                        serverUrl = if (portal.type != PortalType.M3U_FILE) normalizedUrl else portal.serverUrl,
                    ),
                    normalizedUrl = normalizedUrl,
                    friendlyMessage = friendly,
                    rawError = "${err::class.java.simpleName}: ${err.message.orEmpty()}",
                    alternateSchemeUrl = if (portal.type != PortalType.M3U_FILE) {
                        PortalUrlHelper.toggleHttpScheme(normalizedUrl)
                    } else null,
                )
                _messages.tryEmit(strings.syncFailed(friendly))
            }
            _isSyncing.value = false
            _syncStatusText.value = ""
        }
    }

    private fun formatNetworkError(err: Throwable, url: String, language: AppLanguage): String {
        val msg = err.message.orEmpty()
        val isNxDomain = msg.contains("NXDOMAIN", ignoreCase = true) ||
            msg.contains("does not exist", ignoreCase = true)
        val isNoDnsAccess = msg.contains("no internet or restricted network", ignoreCase = true)
        val isUnknownHost = err is java.net.UnknownHostException ||
            msg.contains("Unable to resolve host", ignoreCase = true) ||
            msg.contains("No address associated with hostname", ignoreCase = true)
        val isTimeout = err is java.net.SocketTimeoutException ||
            msg.contains("timeout", ignoreCase = true)
        val isRefused = err is java.net.ConnectException ||
            msg.contains("Connection refused", ignoreCase = true)
        val isSsl = err is javax.net.ssl.SSLException ||
            msg.contains("SSL", ignoreCase = true) ||
            msg.contains("certificate", ignoreCase = true)
        val isCloudflare = msg.contains("cloudflare", ignoreCase = true)
        val isAuth = msg.contains("Authentication failed", ignoreCase = true) ||
            msg.contains("Empty handshake token", ignoreCase = true)
        val isHttp403 = msg.startsWith("HTTP 403")
        val isHttp404 = msg.startsWith("HTTP 404")
        val isHttp401 = msg.startsWith("HTTP 401")

        return when (language) {
            AppLanguage.KURDISH -> when {
                isNxDomain -> "ئەم دۆمەینە بوونی نییە یان لەکارکەوتووە ($url). ڕاستیی لینکەکە بپشکنە یان لینکی نوێ لە فرۆشیارەکەت وەربگرە."
                isNoDnsAccess -> "ئەم ئامێرە/ئیمولەیتەرە ناتوانێت بگاتە DNS یان ئینتەرنێت سنووردارە. تکایە ئەپەکە لەسەر مۆبایل یان تیڤی ڕاستەقینە تاقیبکەرەوە."
                isUnknownHost -> "ناونیشانی سێرڤەر نەدۆزرایەوە ($url). ئینتەرنێت، VPN، یان ڕاستیی لینکەکە بپشکنە."
                isTimeout -> "سێرڤەر وەڵامی نەدایەوە (Timeout). سێرڤەرەکە خاوە یان داخراوە."
                isRefused -> "پەیوەندی لە لایەن سێرڤەرەوە ڕەتکرایەوە. پۆرت یان http/https بپشکنە."
                isSsl -> "کێشەی SSL/HTTPS لەگەڵ سێرڤەر. تکایە بە http:// تاقیبکەرەوە."
                isCloudflare -> "سێرڤەر بە پاراستنی Cloudflare بلۆک کراوە."
                isHttp401 -> "ناوی بەکارهێنەر، وشەی نهێنی، یان MAC ڕەتکرایەوە (HTTP 401)."
                isHttp403 -> "سێرڤەر ڕێگەی بە پەیوەندییەکە نەدا (HTTP 403). VPN یان MAC بپشکنە."
                isHttp404 -> "لینکی API لەسەر سێرڤەر نەدۆزرایەوە (HTTP 404). لینک یان جۆری پۆرتاڵەکە بپشکنە."
                isAuth -> "چوونەژوورەوە سەرکەوتوو نەبوو. یوزەر/پاسوۆرد یان MAC بپشکنە."
                else -> msg.ifBlank { "هەڵەی پەیوەندی" }
            }
            AppLanguage.ENGLISH -> when {
                isNxDomain -> "This domain does not exist or is offline ($url). Double-check spelling or ask your IPTV provider for the updated portal URL."
                isNoDnsAccess -> "This device or preview emulator cannot reach DNS / the internet. Install the APK on your real Android phone or TV to connect to live servers."
                isUnknownHost -> "Cannot resolve server hostname ($url). Check internet, URL spelling, or try a VPN (your ISP may be blocking it)."
                isTimeout -> "Connection timed out. The server is slow, offline, or blocked on your network."
                isRefused -> "Connection refused by server. Double-check the port and http/https."
                isSsl -> "SSL/HTTPS certificate error. Try switching to http:// instead."
                isCloudflare -> "Server is blocked by Cloudflare protection."
                isHttp401 -> "Unauthorized (HTTP 401). Check your username, password, or MAC address."
                isHttp403 -> "Access denied (HTTP 403). Your IP, User-Agent, or MAC may be blocked—try a VPN or check provider details."
                isHttp404 -> "Portal API endpoint not found (HTTP 404). Check the server URL, port, and portal type."
                isAuth -> "Authentication failed. Verify your credentials or active MAC address with your provider."
                else -> msg.ifBlank { "Connection error" }
            }
        }
    }

    fun deletePortal(portal: PortalEntity) {
        val strings = stringsFor(preferences.value.language)
        viewModelScope.launch {
            repository.deletePortal(portal)
            val remaining = portals.value.filter { it.id != portal.id }
            if (preferences.value.activePortalId == portal.id) {
                prefsRepo.setActivePortalId(remaining.firstOrNull()?.id ?: -1L)
                resetFilters()
            }
            _messages.tryEmit(strings.portalDeleted)
        }
    }

    fun refreshEpg() {
        val portal = activePortal.value ?: return
        val epgUrl = portal.epgUrl.ifBlank {
            if (portal.type == PortalType.XTREAM) {
                "${portal.serverUrl.trim().trimEnd('/')}/xmltv.php?username=${portal.username}&password=${portal.password}"
            } else {
                ""
            }
        }
        val strings = stringsFor(preferences.value.language)
        viewModelScope.launch {
            _isSyncing.value = true
            runCatching {
                if (epgUrl.isNotBlank()) {
                    repository.refreshXmltvEpg(portal.id, epgUrl, preferences.value.userAgent)
                } else {
                    0
                }
            }.onFailure { err ->
                _messages.tryEmit(strings.syncFailed(err.message ?: strings.unknown))
            }
            _isSyncing.value = false
        }
    }

    fun toggleFavorite(item: StreamItemEntity) {
        val strings = stringsFor(preferences.value.language)
        viewModelScope.launch {
            repository.toggleFavorite(item)
            val currentOverlay = _overlayStack.value.lastOrNull()
            if (currentOverlay is AppOverlayScreen.MediaDetail && currentOverlay.item.id == item.id) {
                _overlayStack.value = _overlayStack.value.dropLast(1) +
                    AppOverlayScreen.MediaDetail(item.copy(isFavorite = !item.isFavorite))
            }
            _messages.tryEmit(
                if (!item.isFavorite) strings.addedToFavorites else strings.removedFromFavorites
            )
        }
    }

    fun playStreamItem(
        context: Context,
        item: StreamItemEntity,
        forceExternal: Boolean = false,
        resumeMs: Long = 0L,
    ) {
        val portal = activePortal.value
        val strings = stringsFor(preferences.value.language)
        viewModelScope.launch {
            _isResolvingStream.value = true
            val resolvedResult = runCatching {
                repository.resolvePlayableUrl(portal, item, preferences.value.userAgent)
            }
            val resolvedUrl = resolvedResult.getOrElse { err ->
                _isResolvingStream.value = false
                val detail = err.message?.takeIf { it.isNotBlank() }.orEmpty()
                if (isGenuineCloudflareMessage(detail) && !forceExternal && !preferences.value.preferExternalPlayer) {
                    val fallbackUrl = item.streamUrl.ifBlank { portal?.serverUrl.orEmpty() }
                    val req = PlaybackRequest(
                        streamKey = "${item.contentType.name}_${item.id}",
                        streamItemId = item.id,
                        contentType = item.contentType,
                        title = item.title,
                        subtitle = item.categoryName,
                        logoUrl = item.logoUrl,
                        streamUrl = fallbackUrl,
                        cmd = item.cmd,
                        initialPositionMs = resumeMs,
                        isLive = item.contentType == ContentType.LIVE,
                        epgChannelId = item.epgChannelId,
                        headers = repository.buildPlaybackHeaders(portal, preferences.value.userAgent, fallbackUrl),
                        autoVerifyCloudflare = true,
                    )
                    pushOrReplacePlayer(req)
                    return@launch
                }
                _messages.tryEmit(detail.takeIf { it.isNotBlank() }?.let { "${strings.streamResolveError}: $it" } ?: strings.streamResolveError)
                return@launch
            }
            _isResolvingStream.value = false

            if (item.contentType == ContentType.LIVE) {
                prefsRepo.setLastChannelId(item.id)
            }

            if (forceExternal || preferences.value.preferExternalPlayer) {
                launchExternalPlayer(context, resolvedUrl, item.title)
                return@launch
            }

            val req = PlaybackRequest(
                streamKey = "${item.contentType.name}_${item.id}",
                streamItemId = item.id,
                contentType = item.contentType,
                title = item.title,
                subtitle = item.categoryName,
                logoUrl = item.logoUrl,
                streamUrl = resolvedUrl,
                cmd = item.cmd,
                initialPositionMs = resumeMs,
                isLive = item.contentType == ContentType.LIVE,
                epgChannelId = item.epgChannelId,
                headers = repository.buildPlaybackHeaders(portal, preferences.value.userAgent, resolvedUrl),
            )
            pushOrReplacePlayer(req)

            // Best effort short EPG fetch when tuning a live channel
            if (item.contentType == ContentType.LIVE && portal != null) {
                launch {
                    runCatching {
                        repository.fetchShortEpgForChannel(portal, item, preferences.value.userAgent)
                    }
                }
            }
        }
    }

    fun playEpisode(
        context: Context,
        series: StreamItemEntity,
        episode: EpisodeItem,
        forceExternal: Boolean = false,
    ) {
        val portal = activePortal.value
        val strings = stringsFor(preferences.value.language)
        viewModelScope.launch {
            val resolvedUrl = if (portal != null && portal.type == PortalType.STALKER && episode.cmd.isNotBlank()) {
                _isResolvingStream.value = true
                val res = runCatching {
                    repository.resolvePlayableUrl(
                        portal = portal,
                        item = series.copy(cmd = episode.cmd, streamUrl = episode.streamUrl),
                        userAgent = preferences.value.userAgent,
                        seriesEpisodeNumber = episode.seriesEpisodeNumber,
                    )
                }
                _isResolvingStream.value = false
                res.getOrElse { err ->
                    val detail = err.message?.takeIf { it.isNotBlank() }.orEmpty()
                    if (isGenuineCloudflareMessage(detail) && !forceExternal && !preferences.value.preferExternalPlayer) {
                        val fallbackUrl = episode.streamUrl.ifBlank { series.streamUrl.ifBlank { portal.serverUrl } }
                        val req = PlaybackRequest(
                            streamKey = "EP_${series.id}_${episode.id}",
                            streamItemId = series.id,
                            contentType = ContentType.SERIES,
                            title = series.title,
                            subtitle = "${strings.seasonLabel(episode.seasonNumber)} • ${strings.episodeLabel(episode.episodeNumber)} - ${episode.title}",
                            logoUrl = episode.imageUrl.ifBlank { series.logoUrl },
                            streamUrl = fallbackUrl,
                            cmd = episode.cmd,
                            isLive = false,
                            headers = repository.buildPlaybackHeaders(portal, preferences.value.userAgent, fallbackUrl),
                            seriesEpisodeNumber = episode.seriesEpisodeNumber,
                            autoVerifyCloudflare = true,
                        )
                        pushOrReplacePlayer(req)
                        return@launch
                    }
                    _messages.tryEmit(detail.takeIf { it.isNotBlank() }?.let { "${strings.streamResolveError}: $it" } ?: strings.streamResolveError)
                    return@launch
                }
            } else {
                episode.streamUrl
            }

            if (forceExternal || preferences.value.preferExternalPlayer) {
                launchExternalPlayer(context, resolvedUrl, "${series.title} - ${episode.title}")
                return@launch
            }
            val req = PlaybackRequest(
                streamKey = "EP_${series.id}_${episode.id}",
                streamItemId = series.id,
                contentType = ContentType.SERIES,
                title = series.title,
                subtitle = "${strings.seasonLabel(episode.seasonNumber)} • ${strings.episodeLabel(episode.episodeNumber)} - ${episode.title}",
                logoUrl = episode.imageUrl.ifBlank { series.logoUrl },
                streamUrl = resolvedUrl,
                cmd = episode.cmd,
                isLive = false,
                headers = repository.buildPlaybackHeaders(portal, preferences.value.userAgent, resolvedUrl),
                seriesEpisodeNumber = episode.seriesEpisodeNumber,
            )
            pushOrReplacePlayer(req)
        }
    }

    fun playCatchup(
        context: Context,
        channel: StreamItemEntity,
        program: EpgProgramEntity,
    ) {
        val portal = activePortal.value ?: return
        val url = repository.buildCatchupUrl(portal, channel, program)
        if (url.isNullOrBlank()) {
            playStreamItem(context, channel)
            return
        }
        val req = PlaybackRequest(
            streamKey = "CATCHUP_${channel.id}_${program.startTimeMs}",
            streamItemId = channel.id,
            contentType = ContentType.LIVE,
            title = program.title,
            subtitle = channel.title,
            logoUrl = channel.logoUrl,
            streamUrl = url,
            isLive = false,
            isCatchup = true,
            epgChannelId = channel.epgChannelId,
            headers = repository.buildPlaybackHeaders(portal, preferences.value.userAgent, url),
        )
        pushOrReplacePlayer(req)
    }

    fun playQuickStream(context: Context, url: String, title: String) {
        _showQuickStreamDialog.value = false
        val cleanUrl = PortalUrlHelper.normalizeServerUrl(url)
        if (cleanUrl.isBlank()) return
        val displayTitle = title.ifBlank { cleanUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Live Stream" } }
        if (preferences.value.preferExternalPlayer) {
            launchExternalPlayer(context, cleanUrl, displayTitle)
            return
        }
        val req = PlaybackRequest(
            streamKey = "DIRECT_${cleanUrl.hashCode()}",
            streamItemId = -1L,
            contentType = ContentType.LIVE,
            title = displayTitle,
            subtitle = cleanUrl,
            logoUrl = "",
            streamUrl = cleanUrl,
            isLive = cleanUrl.contains(".m3u8", ignoreCase = true) || cleanUrl.contains(".ts", ignoreCase = true) || cleanUrl.contains("/live/", ignoreCase = true),
            headers = repository.buildPlaybackHeaders(null, preferences.value.userAgent),
        )
        pushOrReplacePlayer(req)
    }

    fun resumeHistoryItem(context: Context, entry: WatchHistoryEntity) {
        val portal = activePortal.value
        val existingStream = when (entry.contentType) {
            ContentType.LIVE -> liveStreams.value.firstOrNull { it.id == entry.streamItemId }
            ContentType.MOVIE -> movieStreams.value.firstOrNull { it.id == entry.streamItemId }
            ContentType.SERIES -> seriesStreams.value.firstOrNull { it.id == entry.streamItemId }
        }
        if (existingStream != null && entry.contentType != ContentType.SERIES) {
            playStreamItem(context, existingStream, resumeMs = entry.positionMs)
            return
        }
        val req = PlaybackRequest(
            streamKey = entry.streamKey,
            streamItemId = entry.streamItemId,
            contentType = entry.contentType,
            title = entry.title,
            subtitle = entry.subtitle,
            logoUrl = entry.logoUrl,
            streamUrl = entry.streamUrl,
            cmd = entry.cmd,
            initialPositionMs = if (entry.contentType == ContentType.LIVE) 0L else entry.positionMs,
            isLive = entry.contentType == ContentType.LIVE,
            headers = repository.buildPlaybackHeaders(portal, preferences.value.userAgent, entry.streamUrl),
        )
        if (portal != null && portal.type == PortalType.STALKER && entry.cmd.isNotBlank()) {
            viewModelScope.launch {
                val url = runCatching {
                    repository.resolvePlayableUrl(
                        portal,
                        StreamItemEntity(
                            portalId = portal.id,
                            remoteId = "",
                            contentType = entry.contentType,
                            title = entry.title,
                            categoryId = "",
                            categoryName = "",
                            cmd = entry.cmd,
                            streamUrl = entry.streamUrl,
                        ),
                        preferences.value.userAgent,
                    )
                }.getOrDefault(entry.streamUrl)
                pushOrReplacePlayer(
                    req.copy(
                        streamUrl = url,
                        headers = repository.buildPlaybackHeaders(portal, preferences.value.userAgent, url),
                    )
                )
            }
        } else {
            pushOrReplacePlayer(req)
        }
    }

    fun savePlaybackProgress(req: PlaybackRequest, positionMs: Long, durationMs: Long) {
        val portalId = activePortal.value?.id ?: return
        if (req.streamItemId <= 0L) return
        viewModelScope.launch {
            repository.saveWatchProgress(
                portalId = portalId,
                streamKey = req.streamKey,
                streamItemId = req.streamItemId,
                contentType = req.contentType,
                title = req.title,
                subtitle = req.subtitle,
                logoUrl = req.logoUrl,
                streamUrl = req.streamUrl,
                cmd = req.cmd,
                positionMs = positionMs,
                durationMs = durationMs,
            )
        }
    }

    fun clearHistory() {
        val portalId = activePortal.value?.id ?: return
        val strings = stringsFor(preferences.value.language)
        viewModelScope.launch {
            repository.clearHistory(portalId)
            _messages.tryEmit(strings.historyCleared)
        }
    }

    fun zapChannel(context: Context, currentStreamId: Long, delta: Int) {
        val channels = liveStreams.value
        if (channels.isEmpty()) return
        val idx = channels.indexOfFirst { it.id == currentStreamId }
        val nextIdx = if (idx == -1) 0 else (idx + delta + channels.size) % channels.size
        playStreamItem(context, channels[nextIdx])
    }

    fun launchExternalPlayer(context: Context, url: String, title: String) {
        val strings = stringsFor(preferences.value.language)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), "video/*")
            putExtra("title", title)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, strings.openExternalPlayer))
        }.onFailure {
            _messages.tryEmit(strings.noExternalPlayerFound)
        }
    }

    private fun pushOrReplacePlayer(request: PlaybackRequest) {
        val stack = _overlayStack.value
        _overlayStack.value = if (stack.lastOrNull() is AppOverlayScreen.Player) {
            stack.dropLast(1) + AppOverlayScreen.Player(request)
        } else {
            stack + AppOverlayScreen.Player(request)
        }
    }

    private fun resetFilters() {
        _liveCategoryId.value = "ALL"
        _liveShowingCategories.value = true
        _movieCategoryId.value = "ALL"
        _seriesCategoryId.value = "ALL"
        _liveSearch.value = ""
        _movieSearch.value = ""
        _seriesSearch.value = ""
        _epgSearch.value = ""
    }

    class Factory(
        private val repository: IptvRepository,
        private val prefsRepo: PreferencesRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository, prefsRepo) as T
        }
    }
}
