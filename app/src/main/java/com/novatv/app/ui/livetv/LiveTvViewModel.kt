package com.novatv.app.ui.livetv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.novatv.app.data.model.IptvChannel
import com.novatv.app.data.model.IptvChannelCategory
import com.novatv.app.data.model.IptvOrgCatalog
import com.novatv.app.data.model.IptvOrgPreset
import com.novatv.app.data.model.IptvPlaylistSource
import com.novatv.app.data.model.LiveTvSidebarSection
import com.novatv.app.data.repository.IptvRepository
import com.novatv.app.network.NetworkClient
import com.novatv.app.player.iptv.IptvChannelCurator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LiveTvUiState(
    val isNetworkConnected: Boolean = false,
    val playlists: List<IptvPlaylistSource> = emptyList(),
    val filteredChannels: List<IptvChannel> = emptyList(),
    val totalEnabledChannels: Int = 0,
    val favoritesCount: Int = 0,
    val recentlyWatchedCount: Int = 0,
    val categoryCounts: Map<IptvChannelCategory, Int> = emptyMap(),
    val availableLanguages: List<String> = emptyList(),
    val availableCountries: List<String> = emptyList(),
    val enabledSources: List<IptvPlaylistSource> = emptyList(),
    val selectedSidebarSection: LiveTvSidebarSection = LiveTvSidebarSection.ALL,
    val selectedCategory: IptvChannelCategory? = null,
    val selectedLanguage: String? = null,
    val selectedCountry: String? = null,
    val selectedSourceId: String? = null,
    val searchQuery: String = "",
    val curatedTopAndArabicOnly: Boolean = true,
    val currentlyPlayingChannelKey: String? = null,
    val showPlaylistManager: Boolean = false,
    val isRefreshing: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val savedScrollIndex: Int = 0
)

class LiveTvViewModel(
    private val networkClient: NetworkClient,
    private val iptvRepository: IptvRepository,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private val filterState = MutableStateFlow(FilterState())
    private val managerState = MutableStateFlow(ManagerState())

    init {
        viewModelScope.launch {
            managerState.value = managerState.value.copy(
                isRefreshing = true,
                statusMessage = "جاري تحميل القنوات العربية وأبرز القنوات..."
            )
            val results = iptvRepository.ensureAutoStarterSourcesLoaded()
            val loadedTotal = results.mapNotNull { it.getOrNull()?.channelCount }.sum()
            val anyFailed = results.isNotEmpty() && results.all { it.isFailure }
            managerState.value = managerState.value.copy(
                isRefreshing = false,
                statusMessage = if (loadedTotal > 0) {
                    "جاهز · القنوات العربية تتصدر كل قسم مع أبرز القنوات العالمية."
                } else {
                    null
                },
                errorMessage = if (anyFailed) {
                    "تعذر جلب القنوات التلقائية. تحقق من الاتصال أو اضغط تحديث."
                } else {
                    null
                }
            )
        }
    }

    val uiState: StateFlow<LiveTvUiState> = combine(
        iptvRepository.observePlaylists(),
        iptvRepository.observeEnabledChannels(),
        filterState,
        managerState
    ) { playlists, rawChannels, filter, manager ->
        val allChannels = if (filter.curatedTopAndArabicOnly) {
            IptvChannelCurator.curateEnabledChannels(rawChannels)
        } else {
            IptvChannelCurator.sortArabicFirst(rawChannels)
        }
        val enabledSources = playlists.filter { it.isEnabled }
        val categoryCounts = IptvChannelCategory.entries.associateWith { cat ->
            allChannels.count { it.category == cat }
        }
        val favoritesCount = allChannels.count { it.isFavorite }
        val recentlyWatchedCount = allChannels.count { it.lastWatchedAtEpochMs > 0L }

        val languages = allChannels.map { it.language }
            .filter { it.isNotBlank() && it != "Unspecified" }
            .distinct()
            .sortedWith(compareByDescending<String> { it.equals("Arabic", ignoreCase = true) }.thenBy { it })

        val countries = allChannels.map { it.country }
            .filter { it.isNotBlank() && it != "Global" }
            .distinct()
            .sorted()

        val baseList = when {
            filter.selectedCategory != null ->
                IptvChannelCurator.sortArabicFirst(allChannels.filter { it.category == filter.selectedCategory })
            filter.sidebarSection == LiveTvSidebarSection.FAVORITES ->
                IptvChannelCurator.sortArabicFirst(allChannels.filter { it.isFavorite })
            filter.sidebarSection == LiveTvSidebarSection.RECENTLY_WATCHED ->
                allChannels.filter { it.lastWatchedAtEpochMs > 0L }
                    .sortedByDescending { it.lastWatchedAtEpochMs }
            else -> IptvChannelCurator.sortArabicFirst(allChannels)
        }

        val query = filter.searchQuery.trim()
        val filtered = baseList.filter { ch ->
            (filter.selectedLanguage == null || ch.language.equals(filter.selectedLanguage, ignoreCase = true)) &&
                (filter.selectedCountry == null || ch.country.equals(filter.selectedCountry, ignoreCase = true)) &&
                (filter.selectedSourceId == null || ch.sourceId == filter.selectedSourceId) &&
                (query.isEmpty() ||
                    ch.name.contains(query, ignoreCase = true) ||
                    ch.rawGroupTitle.contains(query, ignoreCase = true) ||
                    ch.country.contains(query, ignoreCase = true) ||
                    ch.language.contains(query, ignoreCase = true) ||
                    (ch.epgNowTitle?.contains(query, ignoreCase = true) == true))
        }

        LiveTvUiState(
            isNetworkConnected = manager.isNetworkConnected,
            playlists = playlists,
            filteredChannels = filtered,
            totalEnabledChannels = allChannels.size,
            favoritesCount = favoritesCount,
            recentlyWatchedCount = recentlyWatchedCount,
            categoryCounts = categoryCounts,
            availableLanguages = languages,
            availableCountries = countries,
            enabledSources = enabledSources,
            selectedSidebarSection = filter.sidebarSection,
            selectedCategory = filter.selectedCategory,
            selectedLanguage = filter.selectedLanguage,
            selectedCountry = filter.selectedCountry,
            selectedSourceId = filter.selectedSourceId,
            searchQuery = filter.searchQuery,
            curatedTopAndArabicOnly = filter.curatedTopAndArabicOnly,
            currentlyPlayingChannelKey = manager.currentlyPlayingChannelKey,
            showPlaylistManager = manager.showPlaylistManager,
            isRefreshing = manager.isRefreshing,
            statusMessage = manager.statusMessage,
            errorMessage = manager.errorMessage,
            savedScrollIndex = filter.savedScrollIndex
        )
    }
        .flowOn(computeDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = LiveTvUiState(isNetworkConnected = networkClient.isNetworkAvailable())
        )

    fun refreshConnectivity() {
        managerState.value = managerState.value.copy(
            isNetworkConnected = networkClient.isNetworkAvailable()
        )
    }

    fun selectSidebarSection(section: LiveTvSidebarSection) {
        filterState.value = filterState.value.copy(
            sidebarSection = section,
            selectedCategory = null,
            savedScrollIndex = 0
        )
    }

    fun selectCategory(category: IptvChannelCategory) {
        filterState.value = filterState.value.copy(
            sidebarSection = LiveTvSidebarSection.ALL,
            selectedCategory = category,
            savedScrollIndex = 0
        )
    }

    fun onSearchQueryChanged(query: String) {
        filterState.value = filterState.value.copy(
            searchQuery = query,
            savedScrollIndex = 0
        )
    }

    fun cycleLanguageFilter() {
        val options = uiState.value.availableLanguages
        if (options.isEmpty()) return
        val current = filterState.value.selectedLanguage
        val next = when {
            current == null -> options.first()
            else -> {
                val idx = options.indexOf(current)
                if (idx < 0 || idx + 1 >= options.size) null else options[idx + 1]
            }
        }
        filterState.value = filterState.value.copy(selectedLanguage = next, savedScrollIndex = 0)
    }

    fun cycleCountryFilter() {
        val options = uiState.value.availableCountries
        if (options.isEmpty()) return
        val current = filterState.value.selectedCountry
        val next = when {
            current == null -> options.first()
            else -> {
                val idx = options.indexOf(current)
                if (idx < 0 || idx + 1 >= options.size) null else options[idx + 1]
            }
        }
        filterState.value = filterState.value.copy(selectedCountry = next, savedScrollIndex = 0)
    }

    fun cycleSourceFilter() {
        val options = uiState.value.enabledSources
        if (options.isEmpty()) return
        val currentId = filterState.value.selectedSourceId
        val nextId = when {
            currentId == null -> options.first().sourceId
            else -> {
                val idx = options.indexOfFirst { it.sourceId == currentId }
                if (idx < 0 || idx + 1 >= options.size) null else options[idx + 1].sourceId
            }
        }
        filterState.value = filterState.value.copy(selectedSourceId = nextId, savedScrollIndex = 0)
    }

    fun toggleCuratedTopAndArabicOnly() {
        filterState.value = filterState.value.copy(
            curatedTopAndArabicOnly = !filterState.value.curatedTopAndArabicOnly,
            savedScrollIndex = 0
        )
    }

    fun clearSecondaryFilters() {
        filterState.value = filterState.value.copy(
            selectedLanguage = null,
            selectedCountry = null,
            selectedSourceId = null,
            searchQuery = "",
            savedScrollIndex = 0
        )
    }

    fun saveScrollIndex(index: Int) {
        filterState.value = filterState.value.copy(savedScrollIndex = index.coerceAtLeast(0))
    }

    fun markChannelPlaying(channelKey: String?) {
        managerState.value = managerState.value.copy(currentlyPlayingChannelKey = channelKey)
        if (!channelKey.isNullOrBlank()) {
            viewModelScope.launch {
                iptvRepository.recordChannelWatched(channelKey)
            }
        }
    }

    fun toggleChannelFavorite(channelKey: String) {
        viewModelScope.launch {
            iptvRepository.toggleChannelFavorite(channelKey)
        }
    }

    fun openPlaylistManager() {
        managerState.value = managerState.value.copy(
            showPlaylistManager = true,
            errorMessage = null
        )
    }

    fun closePlaylistManager() {
        managerState.value = managerState.value.copy(showPlaylistManager = false)
    }

    fun addCustomPlaylist(name: String, url: String) {
        viewModelScope.launch {
            managerState.value = managerState.value.copy(
                isRefreshing = true,
                errorMessage = null,
                statusMessage = "جاري تحميل القائمة..."
            )
            iptvRepository.addCustomPlaylist(name, url)
                .onSuccess { summary ->
                    managerState.value = managerState.value.copy(
                        isRefreshing = false,
                        statusMessage = "تم تحميل ${summary.channelCount} قناة (تمت إزالة ${summary.duplicatesRemoved} مكررة).",
                        errorMessage = null
                    )
                }
                .onFailure { err ->
                    managerState.value = managerState.value.copy(
                        isRefreshing = false,
                        statusMessage = null,
                        errorMessage = err.message ?: "تعذر تحميل القائمة المخصصة."
                    )
                }
        }
    }

    fun enablePreset(preset: IptvOrgPreset) {
        viewModelScope.launch {
            managerState.value = managerState.value.copy(
                isRefreshing = true,
                errorMessage = null,
                statusMessage = "جاري جلب ${preset.name}..."
            )
            iptvRepository.enablePresetPlaylist(preset)
                .onSuccess { summary ->
                    managerState.value = managerState.value.copy(
                        isRefreshing = false,
                        statusMessage = "${preset.name}: ${summary.channelCount} قناة جاهزة.",
                        errorMessage = null
                    )
                }
                .onFailure { err ->
                    managerState.value = managerState.value.copy(
                        isRefreshing = false,
                        statusMessage = null,
                        errorMessage = err.message ?: "تعذر جلب ${preset.name}."
                    )
                }
        }
    }

    fun enableStarterPack() {
        viewModelScope.launch {
            managerState.value = managerState.value.copy(
                isRefreshing = true,
                errorMessage = null,
                statusMessage = "جاري تحميل الحزمة الأساسية (العربية، الرياضة، الأخبار، الأفلام، الأطفال)..."
            )
            val starterIds = setOf(
                "iptv_org_arabic",
                "iptv_org_sports",
                "iptv_org_news",
                "iptv_org_movies",
                "iptv_org_kids"
            )
            val targets = IptvOrgCatalog.presets.filter { it.sourceId in starterIds }
            var loadedChannels = 0
            var failures = 0
            targets.forEach { preset ->
                iptvRepository.enablePresetPlaylist(preset)
                    .onSuccess { loadedChannels += it.channelCount }
                    .onFailure { failures++ }
            }
            managerState.value = managerState.value.copy(
                isRefreshing = false,
                statusMessage = if (loadedChannels > 0) {
                    "الحزمة الأساسية جاهزة ($loadedChannels قناة)."
                } else {
                    null
                },
                errorMessage = if (loadedChannels == 0 && failures > 0) {
                    "تعذر جلب القنوات الأساسية. تحقق من الاتصال بالإنترنت."
                } else {
                    null
                }
            )
        }
    }

    fun togglePlaylistEnabled(sourceId: String, enabled: Boolean) {
        viewModelScope.launch {
            managerState.value = managerState.value.copy(
                isRefreshing = enabled,
                errorMessage = null,
                statusMessage = if (enabled) "جاري تفعيل المصدر..." else "تم تعطيل المصدر."
            )
            iptvRepository.setPlaylistEnabled(sourceId, enabled)
            if (filterState.value.selectedSourceId == sourceId && !enabled) {
                filterState.value = filterState.value.copy(selectedSourceId = null)
            }
            managerState.value = managerState.value.copy(isRefreshing = false)
        }
    }

    fun refreshPlaylist(sourceId: String) {
        viewModelScope.launch {
            managerState.value = managerState.value.copy(
                isRefreshing = true,
                errorMessage = null,
                statusMessage = "جاري تحديث القائمة..."
            )
            iptvRepository.refreshPlaylist(sourceId)
                .onSuccess { summary ->
                    managerState.value = managerState.value.copy(
                        isRefreshing = false,
                        statusMessage = "تم تحديث ${summary.channelCount} قناة.",
                        errorMessage = null
                    )
                }
                .onFailure { err ->
                    managerState.value = managerState.value.copy(
                        isRefreshing = false,
                        statusMessage = null,
                        errorMessage = err.message ?: "فشل التحديث."
                    )
                }
        }
    }

    fun refreshAllEnabled() {
        viewModelScope.launch {
            managerState.value = managerState.value.copy(
                isRefreshing = true,
                errorMessage = null,
                statusMessage = "جاري تحديث القوائم المفعلة..."
            )
            val results = iptvRepository.refreshAllEnabledPlaylists()
            val failures = results.count { it.isFailure }
            val loaded = results.mapNotNull { it.getOrNull()?.channelCount }.sum()
            managerState.value = managerState.value.copy(
                isRefreshing = false,
                statusMessage = if (results.isEmpty()) {
                    "لا توجد قوائم مفعلة. افتح إدارة القوائم لتفعيل القنوات أو إضافة رابط M3U."
                } else {
                    "تم تحديث $loaded قناة."
                },
                errorMessage = if (failures > 0) "فشل تحديث $failures مصدر." else null
            )
        }
    }

    fun removePlaylist(sourceId: String) {
        viewModelScope.launch {
            iptvRepository.removePlaylist(sourceId)
            if (filterState.value.selectedSourceId == sourceId) {
                filterState.value = filterState.value.copy(selectedSourceId = null)
            }
            managerState.value = managerState.value.copy(statusMessage = "تمت إزالة القائمة.")
        }
    }

    fun presetCatalog(): List<IptvOrgPreset> = IptvOrgCatalog.presets

    private data class FilterState(
        val sidebarSection: LiveTvSidebarSection = LiveTvSidebarSection.ALL,
        val selectedCategory: IptvChannelCategory? = null,
        val selectedLanguage: String? = null,
        val selectedCountry: String? = null,
        val selectedSourceId: String? = null,
        val searchQuery: String = "",
        val curatedTopAndArabicOnly: Boolean = true,
        val savedScrollIndex: Int = 0
    )

    private data class ManagerState(
        val isNetworkConnected: Boolean = false,
        val currentlyPlayingChannelKey: String? = null,
        val showPlaylistManager: Boolean = false,
        val isRefreshing: Boolean = false,
        val statusMessage: String? = null,
        val errorMessage: String? = null
    )
}
