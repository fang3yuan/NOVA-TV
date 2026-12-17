package com.novatv.app

import com.novatv.app.data.model.AudioMode
import com.novatv.app.data.model.CatalogResult
import com.novatv.app.data.model.EpisodeItem
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.MediaDetails
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.MetadataLanguage
import com.novatv.app.data.model.ResolutionOption
import com.novatv.app.data.model.SeasonSummary
import com.novatv.app.data.model.SubtitleColor
import com.novatv.app.data.model.SubtitleFontSize
import com.novatv.app.data.model.UserPreferences
import com.novatv.app.data.model.WatchProgressItem
import com.novatv.app.data.repository.CatalogRepository
import com.novatv.app.data.repository.FoundationRepository
import com.novatv.app.data.repository.TmdbMapper
import com.novatv.app.data.repository.WatchProgressRepository
import com.novatv.app.network.NetworkClient
import com.novatv.app.network.NetworkConfig
import com.novatv.app.network.subtitles.OpenSubtitlesApiService
import com.novatv.app.network.tmdb.TmdbApiService
import com.novatv.app.network.tmdb.TmdbMediaSummaryDto
import com.novatv.app.ui.detail.MediaDetailViewModel
import com.novatv.app.ui.home.HomeViewModel
import com.novatv.app.ui.movies.MoviesViewModel
import com.novatv.app.ui.mylist.MyListViewModel
import com.novatv.app.ui.search.SearchViewModel
import com.novatv.app.ui.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FoundationUnitTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeFoundationRepository : FoundationRepository {
        override val preferences = MutableStateFlow(UserPreferences())
        override fun getFeaturedShowcase() = throw UnsupportedOperationException()
        override fun getHomeEmptyShelves() = emptyList<com.novatv.app.data.model.ShelfSection>()
        override fun updateResolution(option: ResolutionOption) {
            preferences.value = preferences.value.copy(preferredResolution = option)
        }
        override fun updateAudioMode(mode: AudioMode) {
            preferences.value = preferences.value.copy(audioMode = mode)
        }
        override fun setAutoFocusNavRail(enabled: Boolean) {
            preferences.value = preferences.value.copy(autoFocusNavRail = enabled)
        }
        override fun setReducedMotion(enabled: Boolean) {
            preferences.value = preferences.value.copy(reducedMotion = enabled)
        }
        override fun setPreferArabicSubtitles(enabled: Boolean) {
            preferences.value = preferences.value.copy(preferArabicSubtitles = enabled)
        }
        override fun updateSubtitleFontSize(size: SubtitleFontSize) {
            preferences.value = preferences.value.copy(subtitleFontSize = size)
        }
        override fun updateSubtitleColor(color: SubtitleColor) {
            preferences.value = preferences.value.copy(subtitleColor = color)
        }
        override fun updateSubtitleSyncOffsetMs(offsetMs: Long) {
            preferences.value = preferences.value.copy(subtitleSyncOffsetMs = offsetMs)
        }
        override fun updateSubtitleAddonUrl(url: String) {
            preferences.value = preferences.value.copy(subtitleAddonUrl = url)
        }
        override fun updateMetadataLanguage(language: MetadataLanguage) {
            preferences.value = preferences.value.copy(metadataLanguage = language)
        }
        override fun setUseAddonMetadata(enabled: Boolean) {
            preferences.value = preferences.value.copy(useAddonMetadata = enabled)
        }
        override fun setEnableXtreamIntegration(enabled: Boolean) {
            preferences.value = preferences.value.copy(enableXtreamIntegration = enabled)
        }
    }

    private class FakeNetworkClient(
        private val connected: Boolean,
        private val hasCreds: Boolean = false,
        private val hasOpenSubtitlesCreds: Boolean = false
    ) : NetworkClient {
        override val config = NetworkConfig()
        override val tmdbApiService: TmdbApiService
            get() = throw UnsupportedOperationException()
        override val openSubtitlesApiService: OpenSubtitlesApiService
            get() = throw UnsupportedOperationException()
        override val sharedOkHttpClient: OkHttpClient = OkHttpClient()
        override fun isNetworkAvailable(): Boolean = connected
        override fun hasTmdbCredentials(): Boolean = hasCreds
        override fun hasOpenSubtitlesCredentials(): Boolean = hasOpenSubtitlesCreds
    }

    private class FakeWatchProgressRepository : WatchProgressRepository {
        val itemsFlow = MutableStateFlow<List<WatchProgressItem>>(emptyList())

        override fun observeContinueWatching(): Flow<List<WatchProgressItem>> = itemsFlow

        override suspend fun getProgress(mediaKey: String): WatchProgressItem? =
            itemsFlow.value.firstOrNull { it.mediaKey == mediaKey }

        override suspend fun saveProgress(
            mediaKey: String,
            tmdbId: Int,
            mediaType: MediaType,
            seasonNumber: Int?,
            episodeNumber: Int?,
            title: String,
            subtitleLabel: String,
            posterUrl: String?,
            backdropUrl: String?,
            streamUrl: String,
            positionMs: Long,
            durationMs: Long
        ) {
            val item = WatchProgressItem(
                mediaKey = mediaKey,
                tmdbId = tmdbId,
                mediaType = mediaType,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                title = title,
                subtitleLabel = subtitleLabel,
                posterUrl = posterUrl,
                backdropUrl = backdropUrl,
                streamUrl = streamUrl,
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAtEpochMs = 1_000L
            )
            itemsFlow.value = listOf(item) + itemsFlow.value.filterNot { it.mediaKey == mediaKey }
        }

        override suspend fun clearProgress(mediaKey: String) {
            itemsFlow.value = itemsFlow.value.filterNot { it.mediaKey == mediaKey }
        }
    }

    private class FakeCatalogRepository(
        private val missingCredentials: Boolean = false
    ) : CatalogRepository {
        val favoritesFlow = MutableStateFlow<List<MediaItem>>(emptyList())
        val recentFlow = MutableStateFlow<List<MediaItem>>(emptyList())

        val sampleMovie = MediaItem(
            id = 101,
            mediaType = MediaType.MOVIE,
            title = "Sample Cinema",
            overview = "Overview",
            posterUrl = null,
            backdropUrl = null,
            releaseDate = "2025-04-01",
            releaseYear = "2025",
            voteAverage = 8.4,
            genreIds = listOf(28)
        )

        val sampleSeries = MediaItem(
            id = 202,
            mediaType = MediaType.SERIES,
            title = "Sample Series",
            overview = "Series overview",
            posterUrl = null,
            backdropUrl = null,
            releaseDate = "2024-09-10",
            releaseYear = "2024",
            voteAverage = 8.8,
            genreIds = listOf(18)
        )

        override fun observeFavorites(): Flow<List<MediaItem>> = favoritesFlow
        override fun observeIsFavorite(mediaType: MediaType, mediaId: Int): Flow<Boolean> =
            favoritesFlow.map { list -> list.any { it.mediaType == mediaType && it.id == mediaId } }

        override fun observeRecentlyViewed(): Flow<List<MediaItem>> = recentFlow

        override suspend fun toggleFavorite(item: MediaItem): Boolean {
            val current = favoritesFlow.value
            return if (current.any { it.mediaKey == item.mediaKey }) {
                favoritesFlow.value = current.filterNot { it.mediaKey == item.mediaKey }
                false
            } else {
                favoritesFlow.value = listOf(item) + current
                true
            }
        }

        override suspend fun recordRecentlyViewed(item: MediaItem) {
            recentFlow.value = listOf(item) + recentFlow.value.filterNot { it.mediaKey == item.mediaKey }
        }

        override suspend fun getTrendingMovies(forceRefresh: Boolean): CatalogResult<List<MediaItem>> =
            if (missingCredentials) CatalogResult.MissingCredentials else CatalogResult.Success(listOf(sampleMovie))

        override suspend fun getPopularMovies(page: Int, genreId: Int?, forceRefresh: Boolean) =
            if (missingCredentials) CatalogResult.MissingCredentials else CatalogResult.Success(listOf(sampleMovie))

        override suspend fun getPopularSeries(page: Int, genreId: Int?, forceRefresh: Boolean) =
            if (missingCredentials) CatalogResult.MissingCredentials else CatalogResult.Success(listOf(sampleSeries))

        override suspend fun getGenres(mediaType: MediaType) =
            if (missingCredentials) CatalogResult.MissingCredentials else CatalogResult.Success(listOf(Genre(28, "Action")))

        override suspend fun searchCatalog(query: String, page: Int): CatalogResult<List<MediaItem>> {
            if (missingCredentials) return CatalogResult.MissingCredentials
            val all = listOf(sampleMovie, sampleSeries)
            return CatalogResult.Success(all.filter { it.title.contains(query, ignoreCase = true) })
        }

        override suspend fun getMediaDetails(mediaType: MediaType, mediaId: Int): CatalogResult<MediaDetails> {
            if (missingCredentials) return CatalogResult.MissingCredentials
            return CatalogResult.Success(
                MediaDetails(
                    id = mediaId,
                    mediaType = mediaType,
                    title = if (mediaType == MediaType.MOVIE) sampleMovie.title else sampleSeries.title,
                    tagline = "Tagline",
                    overview = "Detailed synopsis",
                    posterUrl = null,
                    backdropUrl = null,
                    releaseDate = "2025-04-01",
                    releaseYear = "2025",
                    runtimeLabel = if (mediaType == MediaType.MOVIE) "2h 5m" else "2 Seasons",
                    voteAverage = 8.4,
                    genres = listOf(Genre(28, "Action")),
                    cast = emptyList(),
                    seasons = if (mediaType == MediaType.SERIES) {
                        listOf(SeasonSummary(1, "Season 1", 10, "2024-09-10", null, ""))
                    } else {
                        emptyList()
                    }
                )
            )
        }

        override suspend fun getSeasonEpisodes(seriesId: Int, seasonNumber: Int): CatalogResult<List<EpisodeItem>> {
            if (missingCredentials) return CatalogResult.MissingCredentials
            return CatalogResult.Success(
                listOf(
                    EpisodeItem(
                        id = 1,
                        episodeNumber = 1,
                        seasonNumber = seasonNumber,
                        name = "Pilot",
                        overview = "Opening episode",
                        airDate = "2024-09-10",
                        runtimeMinutes = 48,
                        stillUrl = null,
                        voteAverage = 8.5
                    )
                )
            )
        }
    }

    @Test
    fun homeViewModel_surfacesMissingCredentialsExplicitlyWithoutFabricatedData() = runTest {
        val repo = FakeCatalogRepository(missingCredentials = true)
        val watchRepo = FakeWatchProgressRepository()
        val viewModel = HomeViewModel(repo, watchRepo)
        val stateJob = backgroundScope.launch { viewModel.uiState.collect() }
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.missingCredentials)
        assertTrue(state.trendingMovies.isEmpty())
        assertTrue(state.popularSeries.isEmpty())
        stateJob.cancel()
    }

    @Test
    fun homeViewModel_populatesTrendingSeriesGenresAndContinueWatching() = runTest {
        val repo = FakeCatalogRepository(missingCredentials = false)
        val watchRepo = FakeWatchProgressRepository()
        watchRepo.saveProgress(
            mediaKey = "movie_101",
            tmdbId = 101,
            mediaType = MediaType.MOVIE,
            seasonNumber = null,
            episodeNumber = null,
            title = "Sample Cinema",
            subtitleLabel = "Movie · 2025",
            posterUrl = null,
            backdropUrl = null,
            streamUrl = "https://example.com/stream.m3u8",
            positionMs = 45_000L,
            durationMs = 120_000L
        )
        val viewModel = HomeViewModel(repo, watchRepo)
        val stateJob = backgroundScope.launch { viewModel.uiState.collect() }
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.missingCredentials)
        assertEquals("Sample Cinema", state.featuredMovie?.title)
        assertEquals(1, state.popularSeries.size)
        assertEquals("Action", state.recommendedCategories.first().name)
        assertEquals(1, state.continueWatching.size)
        assertEquals(45_000L, state.continueWatching.first().positionMs)
        stateJob.cancel()
    }

    @Test
    fun moviesViewModel_switchesBetweenMoviesAndSeries() = runTest {
        val repo = FakeCatalogRepository()
        val viewModel = MoviesViewModel(repo)
        advanceUntilIdle()

        assertEquals(MediaType.MOVIE, viewModel.uiState.value.selectedMediaType)
        assertEquals("Sample Cinema", viewModel.uiState.value.items.first().title)

        viewModel.selectMediaType(MediaType.SERIES)
        advanceUntilIdle()

        assertEquals(MediaType.SERIES, viewModel.uiState.value.selectedMediaType)
        assertEquals("Sample Series", viewModel.uiState.value.items.first().title)
    }

    @Test
    fun searchViewModel_filtersCatalogResults() = runTest {
        val repo = FakeCatalogRepository()
        val viewModel = SearchViewModel(repo)

        viewModel.onQueryChanged("Series")
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.results.size)
        assertEquals("Sample Series", viewModel.uiState.value.results.first().title)
    }

    @Test
    fun mediaDetailViewModel_recordsRecentlyViewedAndLoadsSeasonEpisodes() = runTest {
        val repo = FakeCatalogRepository()
        val viewModel = MediaDetailViewModel(MediaType.SERIES, 202, repo)
        val stateJob = backgroundScope.launch { viewModel.uiState.collect() }
        advanceUntilIdle()

        assertEquals(1, repo.recentFlow.value.size)
        assertEquals(1, viewModel.uiState.value.episodes.size)
        assertEquals("Pilot", viewModel.uiState.value.episodes.first().name)

        viewModel.toggleFavorite()
        advanceUntilIdle()
        assertEquals(1, repo.favoritesFlow.value.size)
        stateJob.cancel()
    }

    @Test
    fun tmdbMapper_skipsPersonResultsFromMultiSearch() {
        val personDto = TmdbMediaSummaryDto(id = 99, mediaType = "person", name = "Actor")
        val movieDto = TmdbMediaSummaryDto(
            id = 55,
            mediaType = "movie",
            title = "Real Film",
            releaseDate = "2024-05-01"
        )
        assertEquals(null, TmdbMapper.mapSummary(personDto))
        val mapped = TmdbMapper.mapSummary(movieDto)
        assertEquals("Real Film", mapped?.title)
        assertEquals("2024", mapped?.releaseYear)
    }

    @Test
    fun settingsViewModel_exposesCredentialsStatusAndUpdatesPreferences() {
        val repo = FakeFoundationRepository()
        val viewModel = SettingsViewModel(repo, FakeNetworkClient(connected = true, hasCreds = false))

        assertTrue(viewModel.uiState.value.isNetworkConnected)
        assertFalse(viewModel.uiState.value.hasTmdbCredentials)

        viewModel.cycleResolution()
        assertEquals(ResolutionOption.UHD_4K, repo.preferences.value.preferredResolution)

        viewModel.toggleReducedMotion()
        assertTrue(repo.preferences.value.reducedMotion)
    }
}
