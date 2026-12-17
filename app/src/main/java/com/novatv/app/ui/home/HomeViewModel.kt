package com.novatv.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.novatv.app.data.model.CatalogResult
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.WatchProgressItem
import com.novatv.app.data.repository.CatalogRepository
import com.novatv.app.data.repository.WatchProgressRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val isLoading: Boolean = true,
    val missingCredentials: Boolean = false,
    val errorMessage: String? = null,
    val featuredMovie: MediaItem? = null,
    val isFeaturedFavorite: Boolean = false,
    val continueWatching: List<WatchProgressItem> = emptyList(),
    val trendingMovies: List<MediaItem> = emptyList(),
    val popularSeries: List<MediaItem> = emptyList(),
    val recommendedCategories: List<Genre> = emptyList(),
    val recentlyViewed: List<MediaItem> = emptyList()
)

class HomeViewModel(
    private val catalogRepository: CatalogRepository,
    private val watchProgressRepository: WatchProgressRepository
) : ViewModel() {

    private val networkState = MutableStateFlow(HomeNetworkSnapshot())

    val uiState: StateFlow<HomeUiState> = combine(
        networkState,
        catalogRepository.observeFavorites(),
        catalogRepository.observeRecentlyViewed(),
        watchProgressRepository.observeContinueWatching()
    ) { snapshot, favorites, recentlyViewed, continueWatching ->
        val featured = snapshot.trendingMovies.firstOrNull()
        val featuredIsFav = featured != null && favorites.any { it.mediaKey == featured.mediaKey }
        HomeUiState(
            isLoading = snapshot.isLoading,
            missingCredentials = snapshot.missingCredentials,
            errorMessage = snapshot.errorMessage,
            featuredMovie = featured,
            isFeaturedFavorite = featuredIsFav,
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
            val genres = (genresResult as? CatalogResult.Success)?.data.orEmpty().take(10)

            networkState.value = HomeNetworkSnapshot(
                isLoading = false,
                missingCredentials = missingCreds && trending.isEmpty() && series.isEmpty(),
                errorMessage = if (trending.isEmpty() && series.isEmpty()) errorMsg else null,
                trendingMovies = trending,
                popularSeries = series,
                recommendedCategories = genres
            )
        }
    }

    fun toggleFeaturedFavorite() {
        val featured = uiState.value.featuredMovie ?: return
        viewModelScope.launch {
            catalogRepository.toggleFavorite(featured)
        }
    }

    fun clearContinueWatchingItem(mediaKey: String) {
        viewModelScope.launch {
            watchProgressRepository.clearProgress(mediaKey)
        }
    }

    private data class HomeNetworkSnapshot(
        val isLoading: Boolean = true,
        val missingCredentials: Boolean = false,
        val errorMessage: String? = null,
        val trendingMovies: List<MediaItem> = emptyList(),
        val popularSeries: List<MediaItem> = emptyList(),
        val recommendedCategories: List<Genre> = emptyList()
    )
}
