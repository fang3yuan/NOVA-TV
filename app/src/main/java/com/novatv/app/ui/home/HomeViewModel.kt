package com.novatv.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.novatv.app.data.model.CanonicalMediaRequest
import com.novatv.app.data.model.CatalogResult
import com.novatv.app.data.model.ExternalSubtitleTrack
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.PlayerLaunchRequest
import com.novatv.app.data.model.WatchProgressItem
import com.novatv.app.data.playback.FindAndPlayResolver
import com.novatv.app.data.repository.CatalogRepository
import com.novatv.app.data.repository.FoundationRepository
import com.novatv.app.data.repository.SubtitleProviderResult
import com.novatv.app.data.repository.SubtitleRepository
import com.novatv.app.data.repository.WatchProgressRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val isLoading: Boolean = true,
    val missingCredentials: Boolean = false,
    val errorMessage: String? = null,
    val featuredMovie: MediaItem? = null,
    val featuredGenres: List<String> = emptyList(),
    val isFeaturedFavorite: Boolean = false,
    val isResolvingFeaturedPlayback: Boolean = false,
    val featuredPlaybackError: String? = null,
    val continueWatching: List<WatchProgressItem> = emptyList(),
    val trendingMovies: List<MediaItem> = emptyList(),
    val popularSeries: List<MediaItem> = emptyList(),
    val recommendedCategories: List<Genre> = emptyList(),
    val recentlyViewed: List<MediaItem> = emptyList()
)

class HomeViewModel(
    private val catalogRepository: CatalogRepository,
    private val watchProgressRepository: WatchProgressRepository,
    private val findAndPlayResolver: FindAndPlayResolver? = null,
    private val subtitleRepository: SubtitleRepository? = null,
    private val foundationRepository: FoundationRepository? = null
) : ViewModel() {

    private companion object {
        val ARABIC_SCRIPT = Regex("[\\u0600-\\u06FF]")
    }

    private val networkState = MutableStateFlow(HomeNetworkSnapshot())
    private val playbackState = MutableStateFlow(HomePlaybackSnapshot())
    private val _launchEvents = MutableSharedFlow<PlayerLaunchRequest>(extraBufferCapacity = 1)
    val launchEvents: SharedFlow<PlayerLaunchRequest> = _launchEvents.asSharedFlow()

    val uiState: StateFlow<HomeUiState> = combine(
        networkState,
        playbackState,
        catalogRepository.observeFavorites(),
        catalogRepository.observeRecentlyViewed(),
        watchProgressRepository.observeContinueWatching()
    ) { snapshot, playback, favorites, recentlyViewed, continueWatching ->
        val featured = snapshot.trendingMovies.firstOrNull()
        val featuredIsFav = featured != null && favorites.any { it.mediaKey == featured.mediaKey }
        val resolvedGenres = featured?.genreIds.orEmpty()
            .mapNotNull { id -> snapshot.genreMap[id] }
            .distinct()
            .take(3)

        HomeUiState(
            isLoading = snapshot.isLoading,
            missingCredentials = snapshot.missingCredentials,
            errorMessage = snapshot.errorMessage,
            featuredMovie = featured,
            featuredGenres = resolvedGenres,
            isFeaturedFavorite = featuredIsFav,
            isResolvingFeaturedPlayback = playback.isResolving,
            featuredPlaybackError = playback.errorMessage,
            continueWatching = continueWatching,
            trendingMovies = snapshot.trendingMovies,
            popularSeries = snapshot.popularSeries,
            recommendedCategories = snapshot.recommendedCategories,
            recentlyViewed = recentlyViewed
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState()
    )

    init {
        loadHomeCatalog()
    }

    fun loadHomeCatalog(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            networkState.value = networkState.value.copy(
                isLoading = true,
                missingCredentials = false,
                errorMessage = null
            )

            val trendingDeferred = async { catalogRepository.getTrendingMovies(forceRefresh) }
            val seriesDeferred = async { catalogRepository.getPopularSeries(forceRefresh = forceRefresh) }
            val genresDeferred = async { catalogRepository.getGenres(MediaType.MOVIE) }

            val trendingResult = trendingDeferred.await()
            val seriesResult = seriesDeferred.await()
            val genresResult = genresDeferred.await()

            val missingCreds = listOf(trendingResult, seriesResult, genresResult)
                .any { it is CatalogResult.MissingCredentials }

            val errorMsg = listOf(trendingResult, seriesResult, genresResult)
                .filterIsInstance<CatalogResult.Error>()
                .firstOrNull()?.message

            val trending = (trendingResult as? CatalogResult.Success)?.data.orEmpty()
            val series = (seriesResult as? CatalogResult.Success)?.data.orEmpty()
            val allGenres = (genresResult as? CatalogResult.Success)?.data.orEmpty()
            val genreMap = allGenres.associate { it.id to it.name }

            networkState.value = HomeNetworkSnapshot(
                isLoading = false,
                missingCredentials = missingCreds && trending.isEmpty() && series.isEmpty(),
                errorMessage = if (trending.isEmpty() && series.isEmpty()) errorMsg else null,
                trendingMovies = trending,
                popularSeries = series,
                recommendedCategories = allGenres.take(10),
                genreMap = genreMap
            )
        }
    }

    fun toggleFeaturedFavorite() {
        val featured = uiState.value.featuredMovie ?: return
        viewModelScope.launch {
            catalogRepository.toggleFavorite(featured)
        }
    }

    fun watchFeatured() {
        val featured = uiState.value.featuredMovie ?: return
        val resolver = findAndPlayResolver
        if (resolver == null) {
            playbackState.value = HomePlaybackSnapshot(
                errorMessage = "افتح التفاصيل لاختيار مصدر البث أو فعّل المصادر من الإعدادات."
            )
            return
        }

        val canonicalRequest = CanonicalMediaRequest(
            mediaKey = featured.mediaKey,
            tmdbId = featured.id,
            imdbId = null,
            mediaType = featured.mediaType,
            title = featured.title,
            releaseYear = featured.releaseYear,
            posterUrl = featured.posterUrl,
            backdropUrl = featured.backdropUrl,
            subtitleLabel = listOfNotNull(
                featured.mediaType.displayLabel,
                featured.releaseYear.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
        )

        viewModelScope.launch {
            playbackState.value = HomePlaybackSnapshot(isResolving = true)
            val details = (catalogRepository.getMediaDetails(featured.mediaType, featured.id) as? CatalogResult.Success)?.data
            val enrichedRequest = if (details?.imdbId != null) {
                canonicalRequest.copy(imdbId = details.imdbId)
            } else {
                canonicalRequest
            }

            val result = resolver.resolve(enrichedRequest)
            val best = result.selectedSource
            if (best == null) {
                playbackState.value = HomePlaybackSnapshot(
                    errorMessage = result.failureReason ?: "لا توجد مصادر تشغيل متوافقة حالياً."
                )
                return@launch
            }

            val embeddedArabic = best.candidate.subtitles.filter {
                it.languageCode.startsWith("ar", ignoreCase = true)
            }
            val arabicTracks = if (embeddedArabic.isNotEmpty()) {
                embeddedArabic
            } else {
                findArabicSubtitles(enrichedRequest)
            }

            if (arabicTracks.isEmpty()) {
                playbackState.value = HomePlaybackSnapshot(
                    errorMessage = "لم نتمكن من تأكيد وجود ترجمة عربية لهذا العنوان. يمكنك المراجعة من صفحة التفاصيل."
                )
                return@launch
            }

            resolver.rememberWorkingProvider(
                mediaType = enrichedRequest.mediaType,
                tmdbId = enrichedRequest.tmdbId,
                providerName = best.candidate.providerName
            )
            val playableRanked = result.rankedSources.map { ranked ->
                ranked.copy(
                    candidate = ranked.candidate.copy(
                        subtitles = (ranked.candidate.subtitles + arabicTracks).distinctBy { it.url }
                    )
                )
            }
            val selected = playableRanked
                .firstOrNull { it.candidate.id == best.candidate.id }
                ?.candidate ?: best.candidate.copy(subtitles = arabicTracks)

            val playerSubtitle = listOfNotNull(
                enrichedRequest.subtitleLabel.takeIf { it.isNotBlank() },
                "${best.candidate.providerName} · ${best.qualityBadge}",
                "ترجمة عربية"
            ).joinToString(" · ")

            playbackState.value = HomePlaybackSnapshot()
            _launchEvents.emit(
                PlayerLaunchRequest(
                    mediaKey = enrichedRequest.mediaKey,
                    tmdbId = enrichedRequest.tmdbId,
                    mediaType = enrichedRequest.mediaType,
                    title = enrichedRequest.title,
                    subtitleLabel = playerSubtitle,
                    posterUrl = enrichedRequest.posterUrl,
                    backdropUrl = enrichedRequest.backdropUrl,
                    streamUrl = selected.streamUrl,
                    streamFormat = selected.format,
                    externalSubtitles = selected.subtitles,
                    customUserAgent = selected.userAgent,
                    rankedSources = playableRanked,
                    isSampleDiagnostics = false,
                    isEmbed = selected.isEmbed
                )
            )
        }
    }

    fun dismissFeaturedPlaybackError() {
        playbackState.value = HomePlaybackSnapshot()
    }

    fun clearContinueWatchingItem(mediaKey: String) {
        viewModelScope.launch {
            watchProgressRepository.clearProgress(mediaKey)
        }
    }

    private suspend fun findArabicSubtitles(
        request: CanonicalMediaRequest
    ): List<ExternalSubtitleTrack> {
        val repository = subtitleRepository ?: return emptyList()
        val preferences = foundationRepository?.preferences?.value ?: return emptyList()
        val result = repository.searchProviderSubtitles(
            tmdbId = request.tmdbId,
            query = request.title,
            mediaType = request.mediaType,
            seasonNumber = request.seasonNumber,
            episodeNumber = request.episodeNumber,
            preferArabic = true,
            addonBaseUrl = preferences.subtitleAddonUrl
        )
        val candidates = when (result) {
            is SubtitleProviderResult.Available -> result.tracks.filter {
                it.languageCode.startsWith("ar", ignoreCase = true)
            }.take(3)
            else -> emptyList()
        }
        return candidates.filter { track ->
            val cues = repository.loadSubtitleCues(track).getOrNull().orEmpty()
            cues.isNotEmpty() && cues.any { cue -> ARABIC_SCRIPT.containsMatchIn(cue.text) }
        }
    }

    private data class HomeNetworkSnapshot(
        val isLoading: Boolean = true,
        val missingCredentials: Boolean = false,
        val errorMessage: String? = null,
        val trendingMovies: List<MediaItem> = emptyList(),
        val popularSeries: List<MediaItem> = emptyList(),
        val recommendedCategories: List<Genre> = emptyList(),
        val genreMap: Map<Int, String> = emptyMap()
    )

    private data class HomePlaybackSnapshot(
        val isResolving: Boolean = false,
        val errorMessage: String? = null
    )
}
