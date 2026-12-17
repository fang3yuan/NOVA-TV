package com.novatv.app.ui.movies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.novatv.app.data.model.CanonicalMediaRequest
import com.novatv.app.data.model.CatalogResult
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.PlayerLaunchRequest
import com.novatv.app.data.model.StreamFormat
import com.novatv.app.data.model.StremioCatalogDef
import com.novatv.app.data.model.StremioMetaItem
import com.novatv.app.data.model.XtreamCategory
import com.novatv.app.data.model.XtreamEpisodeItem
import com.novatv.app.data.model.XtreamSeriesItem
import com.novatv.app.data.model.XtreamVodItem
import com.novatv.app.data.playback.FindAndPlayResolver
import com.novatv.app.data.playback.StremioStreamSourceAdapter
import com.novatv.app.data.repository.AddonRepository
import com.novatv.app.data.repository.CatalogRepository
import com.novatv.app.data.repository.XtreamRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

enum class CatalogSourceMode(val label: String) {
    TMDB("دليل TMDB"),
    ADDONS("مصادر الإضافات"),
    XTREAM("أفلام ومسلسلات Xtream")
}

enum class XtreamCatalogType(val label: String) {
    VOD("الأفلام (VOD)"),
    SERIES("المسلسلات")
}

data class AddonCatalogTab(
    val addonUrl: String,
    val addonName: String,
    val catalog: StremioCatalogDef
) {
    val tabKey: String = "$addonUrl::${catalog.type}::${catalog.id}"
}

data class XtreamSeriesDialogState(
    val series: XtreamSeriesItem,
    val isLoading: Boolean = true,
    val episodes: List<XtreamEpisodeItem> = emptyList(),
    val errorMessage: String? = null
)

data class MoviesUiState(
    val sourceMode: CatalogSourceMode = CatalogSourceMode.TMDB,
    // TMDB state
    val selectedMediaType: MediaType = MediaType.MOVIE,
    val selectedGenre: Genre? = null,
    val genres: List<Genre> = emptyList(),
    val items: List<MediaItem> = emptyList(),
    val currentPage: Int = 1,
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val missingCredentials: Boolean = false,
    val errorMessage: String? = null,
    // Stremio Addons catalog state
    val addonCatalogTabs: List<AddonCatalogTab> = emptyList(),
    val selectedAddonTabKey: String? = null,
    val addonItems: List<StremioMetaItem> = emptyList(),
    val isLoadingAddonCatalog: Boolean = false,
    val addonCatalogError: String? = null,
    val isResolvingAddonPlayback: Boolean = false,
    val addonPlaybackError: String? = null,
    // Xtream VOD & Series state
    val isXtreamAvailable: Boolean = false,
    val xtreamType: XtreamCatalogType = XtreamCatalogType.VOD,
    val xtreamCategories: List<XtreamCategory> = emptyList(),
    val selectedXtreamCategoryId: String? = null,
    val xtreamVodItems: List<XtreamVodItem> = emptyList(),
    val xtreamSeriesItems: List<XtreamSeriesItem> = emptyList(),
    val isLoadingXtream: Boolean = false,
    val xtreamError: String? = null,
    val xtreamSeriesModal: XtreamSeriesDialogState? = null
)

class MoviesViewModel(
    private val catalogRepository: CatalogRepository,
    private val addonRepository: AddonRepository? = null,
    private val xtreamRepository: XtreamRepository? = null,
    private val findAndPlayResolver: FindAndPlayResolver? = null
) : ViewModel() {

    private val effectiveResolver: FindAndPlayResolver? by lazy {
        findAndPlayResolver ?: addonRepository?.let { repo ->
            FindAndPlayResolver(adapters = listOf(StremioStreamSourceAdapter(repo)))
        }
    }

    private val _uiState = MutableStateFlow(MoviesUiState())
    val uiState: StateFlow<MoviesUiState> = _uiState.asStateFlow()

    private val _launchEvents = MutableSharedFlow<PlayerLaunchRequest>(extraBufferCapacity = 1)
    val launchEvents: SharedFlow<PlayerLaunchRequest> = _launchEvents.asSharedFlow()

    init {
        loadCatalog(mediaType = MediaType.MOVIE, genre = null)
        observeExternalSources()
    }

    private fun observeExternalSources() {
        addonRepository?.let { repo ->
            viewModelScope.launch {
                repo.observeAddons().collectLatest { addons ->
                    val tabs = addons
                        .filter { it.isEnabled }
                        .flatMap { addon ->
                            addon.catalogs.map { cat ->
                                AddonCatalogTab(
                                    addonUrl = addon.addonUrl,
                                    addonName = addon.name,
                                    catalog = cat
                                )
                            }
                        }
                    val currentSelected = _uiState.value.selectedAddonTabKey
                    val validSelected = tabs.firstOrNull { it.tabKey == currentSelected }?.tabKey
                        ?: tabs.firstOrNull()?.tabKey
                    _uiState.value = _uiState.value.copy(
                        addonCatalogTabs = tabs,
                        selectedAddonTabKey = validSelected
                    )
                    if (_uiState.value.sourceMode == CatalogSourceMode.ADDONS && validSelected != null) {
                        tabs.firstOrNull { it.tabKey == validSelected }?.let { loadAddonCatalog(it) }
                    }
                }
            }
        }

        xtreamRepository?.let { repo ->
            viewModelScope.launch {
                repo.state.collectLatest { xState ->
                    val available = xState.isConfigured && xState.isEnabled
                    _uiState.value = _uiState.value.copy(isXtreamAvailable = available)
                    if (_uiState.value.sourceMode == CatalogSourceMode.XTREAM && available) {
                        loadXtreamCatalog(_uiState.value.xtreamType, _uiState.value.selectedXtreamCategoryId)
                    }
                }
            }
        }
    }

    fun selectSourceMode(mode: CatalogSourceMode) {
        if (_uiState.value.sourceMode == mode) return
        _uiState.value = _uiState.value.copy(sourceMode = mode)
        when (mode) {
            CatalogSourceMode.TMDB -> {
                if (_uiState.value.items.isEmpty()) {
                    loadCatalog(_uiState.value.selectedMediaType, _uiState.value.selectedGenre)
                }
            }
            CatalogSourceMode.ADDONS -> {
                val tab = _uiState.value.addonCatalogTabs.firstOrNull {
                    it.tabKey == _uiState.value.selectedAddonTabKey
                } ?: _uiState.value.addonCatalogTabs.firstOrNull()
                if (tab != null) {
                    loadAddonCatalog(tab)
                }
            }
            CatalogSourceMode.XTREAM -> {
                if (_uiState.value.isXtreamAvailable) {
                    loadXtreamCatalog(_uiState.value.xtreamType, _uiState.value.selectedXtreamCategoryId)
                }
            }
        }
    }

    fun selectMediaType(mediaType: MediaType) {
        if (_uiState.value.sourceMode == CatalogSourceMode.TMDB &&
            _uiState.value.selectedMediaType == mediaType &&
            _uiState.value.items.isNotEmpty()
        ) return
        loadCatalog(mediaType = mediaType, genre = null)
    }

    fun selectGenre(genre: Genre?) {
        loadCatalog(mediaType = _uiState.value.selectedMediaType, genre = genre)
    }

    fun openWithGenre(genre: Genre) {
        _uiState.value = _uiState.value.copy(sourceMode = CatalogSourceMode.TMDB)
        loadCatalog(mediaType = MediaType.MOVIE, genre = genre)
    }

    fun retry() {
        when (_uiState.value.sourceMode) {
            CatalogSourceMode.TMDB -> loadCatalog(
                mediaType = _uiState.value.selectedMediaType,
                genre = _uiState.value.selectedGenre,
                forceRefresh = true
            )
            CatalogSourceMode.ADDONS -> {
                val tab = _uiState.value.addonCatalogTabs.firstOrNull {
                    it.tabKey == _uiState.value.selectedAddonTabKey
                }
                if (tab != null) loadAddonCatalog(tab)
            }
            CatalogSourceMode.XTREAM -> {
                loadXtreamCatalog(_uiState.value.xtreamType, _uiState.value.selectedXtreamCategoryId)
            }
        }
    }

    fun selectAddonCatalog(tab: AddonCatalogTab) {
        _uiState.value = _uiState.value.copy(selectedAddonTabKey = tab.tabKey)
        loadAddonCatalog(tab)
    }

    fun launchAddonItem(item: StremioMetaItem) {
        if (item.type.equals("series", ignoreCase = true) &&
            !CanonicalMediaRequest.isEpisodeScopedId(item.id)
        ) {
            _uiState.value = _uiState.value.copy(
                addonPlaybackError = "افتح ${item.name} في صفحة التفاصيل لاختيار الموسم والحلقة قبل التشغيل."
            )
            return
        }
        val resolver = effectiveResolver
        if (resolver == null) {
            _uiState.value = _uiState.value.copy(
                addonPlaybackError = "لا توجد إضافات بث مفعّلة في الإعدادات."
            )
            return
        }

        val tmdbNumeric = Regex("""^tmdb:(\d+)""").find(item.id)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val imdbPart = item.id.substringBefore(':').takeIf { it.startsWith("tt", ignoreCase = true) }
        val request = CanonicalMediaRequest(
            mediaKey = "addon_${item.type}_${item.id}",
            tmdbId = tmdbNumeric,
            imdbId = imdbPart,
            mediaType = if (item.type.equals("series", ignoreCase = true)) MediaType.SERIES else MediaType.MOVIE,
            title = item.name,
            releaseYear = item.releaseInfo.take(4),
            posterUrl = item.posterUrl,
            backdropUrl = item.backgroundUrl,
            extraCandidateIds = listOf(item.id)
        )

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isResolvingAddonPlayback = true,
                addonPlaybackError = null
            )
            val result = resolver.resolve(request)
            val best = result.selectedSource
            _uiState.value = _uiState.value.copy(
                isResolvingAddonPlayback = false,
                addonPlaybackError = if (best == null) {
                    result.failureReason ?: "لا توجد مصادر تشغيل متوافقة لـ ${item.name}."
                } else {
                    null
                }
            )
            if (best != null) {
                resolver.rememberWorkingProvider(
                    mediaType = request.mediaType,
                    tmdbId = request.tmdbId,
                    providerName = best.candidate.providerName
                )
                _launchEvents.emit(
                    PlayerLaunchRequest(
                        mediaKey = request.mediaKey,
                        tmdbId = request.tmdbId,
                        mediaType = request.mediaType,
                        title = item.name,
                        subtitleLabel = "${best.candidate.providerName} · ${best.qualityBadge}",
                        posterUrl = item.posterUrl,
                        backdropUrl = item.backgroundUrl,
                        streamUrl = best.candidate.streamUrl,
                        streamFormat = best.candidate.format,
                        externalSubtitles = best.candidate.subtitles,
                        customUserAgent = best.candidate.userAgent,
                        rankedSources = result.rankedSources,
                        isSampleDiagnostics = false,
                        isEmbed = best.candidate.isEmbed
                    )
                )
            }
        }
    }

    fun dismissAddonPlaybackError() {
        _uiState.value = _uiState.value.copy(addonPlaybackError = null)
    }

    fun selectXtreamType(type: XtreamCatalogType) {
        if (_uiState.value.xtreamType == type) return
        _uiState.value = _uiState.value.copy(xtreamType = type, selectedXtreamCategoryId = null)
        loadXtreamCatalog(type, null)
    }

    fun selectXtreamCategory(categoryId: String?) {
        _uiState.value = _uiState.value.copy(selectedXtreamCategoryId = categoryId)
        loadXtreamCatalog(_uiState.value.xtreamType, categoryId)
    }

    fun openXtreamSeriesEpisodes(series: XtreamSeriesItem) {
        val repo = xtreamRepository ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                xtreamSeriesModal = XtreamSeriesDialogState(series = series, isLoading = true)
            )
            val res = repo.getSeriesEpisodes(series.seriesId)
            _uiState.value = _uiState.value.copy(
                xtreamSeriesModal = XtreamSeriesDialogState(
                    series = series,
                    isLoading = false,
                    episodes = res.getOrDefault(emptyList()),
                    errorMessage = res.exceptionOrNull()?.message
                )
            )
        }
    }

    fun dismissXtreamSeriesModal() {
        _uiState.value = _uiState.value.copy(xtreamSeriesModal = null)
    }

    fun buildPlayerRequestForVod(item: XtreamVodItem): PlayerLaunchRequest = PlayerLaunchRequest(
        mediaKey = "xtream_vod_${item.streamId}",
        tmdbId = 0,
        mediaType = MediaType.MOVIE,
        title = item.name,
        subtitleLabel = "${item.categoryName} · ${item.containerExtension.uppercase()}",
        posterUrl = item.posterUrl,
        streamUrl = item.streamUrl,
        streamFormat = inferFormat(item.streamUrl)
    )

    fun buildPlayerRequestForXtreamEpisode(
        series: XtreamSeriesItem,
        episode: XtreamEpisodeItem
    ): PlayerLaunchRequest = PlayerLaunchRequest(
        mediaKey = "xtream_ep_${series.seriesId}_${episode.id}",
        tmdbId = 0,
        mediaType = MediaType.SERIES,
        seasonNumber = episode.seasonNumber,
        episodeNumber = episode.episodeNumber,
        title = series.name,
        subtitleLabel = "الموسم ${episode.seasonNumber} · الحلقة ${episode.episodeNumber} · ${episode.title}",
        posterUrl = series.coverUrl,
        streamUrl = episode.streamUrl,
        streamFormat = inferFormat(episode.streamUrl)
    )

    fun loadNextPage() {
        val state = _uiState.value
        if (state.sourceMode != CatalogSourceMode.TMDB ||
            state.isLoading || state.isLoadingMore || state.missingCredentials
        ) return
        val nextPage = state.currentPage + 1
        viewModelScope.launch {
            _uiState.value = state.copy(isLoadingMore = true)
            val result = fetchPage(state.selectedMediaType, state.selectedGenre?.id, nextPage, false)
            if (result is CatalogResult.Success && result.data.isNotEmpty()) {
                val merged = (state.items + result.data).distinctBy { it.mediaKey }
                _uiState.value = _uiState.value.copy(
                    items = merged,
                    currentPage = nextPage,
                    isLoadingMore = false
                )
            } else {
                _uiState.value = _uiState.value.copy(isLoadingMore = false)
            }
        }
    }

    private fun loadAddonCatalog(tab: AddonCatalogTab) {
        val repo = addonRepository ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                selectedAddonTabKey = tab.tabKey,
                isLoadingAddonCatalog = true,
                addonCatalogError = null
            )
            val res = repo.queryCatalog(
                addonUrl = tab.addonUrl,
                type = tab.catalog.type,
                catalogId = tab.catalog.id
            )
            res.fold(
                onSuccess = { metas ->
                    _uiState.value = _uiState.value.copy(
                        addonItems = metas,
                        isLoadingAddonCatalog = false,
                        addonCatalogError = null
                    )
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(
                        addonItems = emptyList(),
                        isLoadingAddonCatalog = false,
                        addonCatalogError = err.message ?: "تعذر تحميل دليل الإضافة."
                    )
                }
            )
        }
    }

    private fun loadXtreamCatalog(type: XtreamCatalogType, categoryId: String?) {
        val repo = xtreamRepository ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoadingXtream = true,
                xtreamError = null
            )
            if (type == XtreamCatalogType.VOD) {
                val catsDeferred = async { repo.getVodCategories() }
                val itemsDeferred = async { repo.getVodCatalog(categoryId) }
                val cats = catsDeferred.await().getOrDefault(emptyList())
                val itemsRes = itemsDeferred.await()
                _uiState.value = _uiState.value.copy(
                    xtreamCategories = cats.take(18),
                    xtreamVodItems = itemsRes.getOrDefault(emptyList()),
                    isLoadingXtream = false,
                    xtreamError = itemsRes.exceptionOrNull()?.message
                )
            } else {
                val catsDeferred = async { repo.getSeriesCategories() }
                val itemsDeferred = async { repo.getSeriesCatalog(categoryId) }
                val cats = catsDeferred.await().getOrDefault(emptyList())
                val itemsRes = itemsDeferred.await()
                _uiState.value = _uiState.value.copy(
                    xtreamCategories = cats.take(18),
                    xtreamSeriesItems = itemsRes.getOrDefault(emptyList()),
                    isLoadingXtream = false,
                    xtreamError = itemsRes.exceptionOrNull()?.message
                )
            }
        }
    }

    private fun loadCatalog(
        mediaType: MediaType,
        genre: Genre?,
        forceRefresh: Boolean = false
    ) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                selectedMediaType = mediaType,
                selectedGenre = genre,
                isLoading = true,
                missingCredentials = false,
                errorMessage = null
            )

            val genresDeferred = async { catalogRepository.getGenres(mediaType) }
            val itemsDeferred = async { fetchPage(mediaType, genre?.id, 1, forceRefresh) }

            val genresResult = genresDeferred.await()
            val itemsResult = itemsDeferred.await()

            val genres = (genresResult as? CatalogResult.Success)?.data.orEmpty().take(12)

            when (itemsResult) {
                is CatalogResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        genres = genres,
                        items = itemsResult.data,
                        currentPage = 1,
                        isLoading = false
                    )
                }
                CatalogResult.MissingCredentials -> {
                    _uiState.value = _uiState.value.copy(
                        genres = genres,
                        items = emptyList(),
                        isLoading = false,
                        missingCredentials = true
                    )
                }
                is CatalogResult.Error -> {
                    _uiState.value = _uiState.value.copy(
                        genres = genres,
                        items = emptyList(),
                        isLoading = false,
                        errorMessage = itemsResult.message
                    )
                }
            }
        }
    }

    private suspend fun fetchPage(
        mediaType: MediaType,
        genreId: Int?,
        page: Int,
        forceRefresh: Boolean
    ): CatalogResult<List<MediaItem>> {
        return when (mediaType) {
            MediaType.MOVIE -> catalogRepository.getPopularMovies(page, genreId, forceRefresh)
            MediaType.SERIES -> catalogRepository.getPopularSeries(page, genreId, forceRefresh)
        }
    }

    private fun inferFormat(url: String): StreamFormat {
        val lower = url.lowercase()
        return when {
            lower.contains(".m3u8") -> StreamFormat.HLS
            lower.contains(".mpd") -> StreamFormat.DASH
            lower.contains(".mp4") -> StreamFormat.MP4
            else -> StreamFormat.AUTO
        }
    }
}
