package com.novatv.app

import com.novatv.app.data.model.CanonicalMediaRequest
import com.novatv.app.data.model.CatalogResult
import com.novatv.app.data.model.EpisodeItem
import com.novatv.app.data.model.ExternalSubtitleTrack
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.HdrProfile
import com.novatv.app.data.model.IptvChannel
import com.novatv.app.data.model.IptvChannelCategory
import com.novatv.app.data.model.IptvOrgCatalog
import com.novatv.app.data.model.MediaDetails
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.PlayerLaunchRequest
import com.novatv.app.data.model.ResolutionOption
import com.novatv.app.data.model.StreamCandidate
import com.novatv.app.data.model.StreamFormat
import com.novatv.app.data.model.StreamSourceType
import com.novatv.app.data.model.StremioStreamOption
import com.novatv.app.data.model.UserPreferences
import com.novatv.app.data.model.VideoCodecType
import com.novatv.app.data.model.VideoResolutionTier
import com.novatv.app.data.playback.AdapterResolutionOutput
import com.novatv.app.data.playback.DeviceMediaCapabilities
import com.novatv.app.data.playback.FindAndPlayResolver
import com.novatv.app.data.playback.StreamMetadataParser
import com.novatv.app.data.playback.StreamQualityRanker
import com.novatv.app.data.playback.StreamSourceAdapter
import com.novatv.app.data.repository.CatalogRepository
import com.novatv.app.player.PlaybackFailoverStateMachine
import com.novatv.app.player.PlaybackTrackPolicy
import com.novatv.app.player.iptv.IptvChannelCurator
import com.novatv.app.ui.detail.MediaDetailViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Phase6FindAndPlayTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun canonicalMediaRequest_enforcesExactMovieAndEpisodeIdentityWithoutGenericSeriesFallback() {
        val movieReq = CanonicalMediaRequest(
            mediaKey = "movie_550",
            tmdbId = 550,
            imdbId = "tt0137523",
            mediaType = MediaType.MOVIE,
            title = "Fight Club"
        )
        assertEquals(listOf("tt0137523", "tmdb:550"), movieReq.toCanonicalCandidateIds())

        val episodeReq = CanonicalMediaRequest(
            mediaKey = "tv_1396_s2_e7",
            tmdbId = 1396,
            imdbId = "tt0903747",
            mediaType = MediaType.SERIES,
            title = "Breaking Bad",
            seasonNumber = 2,
            episodeNumber = 7
        )
        assertTrue(episodeReq.hasValidEpisodeIdentity)
        assertEquals(listOf("tt0903747:2:7", "tmdb:1396:2:7"), episodeReq.toCanonicalCandidateIds())

        val missingEpisodeReq = CanonicalMediaRequest(
            mediaKey = "tv_1396",
            tmdbId = 1396,
            imdbId = "tt0903747",
            mediaType = MediaType.SERIES,
            title = "Breaking Bad",
            extraCandidateIds = listOf("tt0903747", "tmdb:1396")
        )
        assertFalse(missingEpisodeReq.hasValidEpisodeIdentity)
        assertTrue(missingEpisodeReq.toCanonicalCandidateIds().isEmpty())
    }

    @Test
    fun streamQualityRanker_orders4kAbove1080pAbove720pAbove480pAndFiltersIncompatibleCodecs() {
        val sd = StreamMetadataParser.fromStremioStream(
            StremioStreamOption("a1", "Addon", "Movie 480p H264", "", "https://cdn.example.com/480.mp4", StreamFormat.MP4)
        )
        val hd = StreamMetadataParser.fromStremioStream(
            StremioStreamOption("a2", "Addon", "Movie 720p H264", "", "https://cdn.example.com/720.mp4", StreamFormat.MP4)
        )
        val fhd = StreamMetadataParser.fromStremioStream(
            StremioStreamOption("a3", "Addon", "Movie 1080p HEVC", "", "https://cdn.example.com/1080.mp4", StreamFormat.MP4)
        )
        val uhd = StreamMetadataParser.fromStremioStream(
            StremioStreamOption("a4", "Addon", "Movie 2160p 4K HDR10 HEVC", "", "https://cdn.example.com/2160.m3u8", StreamFormat.HLS)
        )
        val av1Only = StreamMetadataParser.fromStremioStream(
            StremioStreamOption("a5", "Addon", "Movie 4K AV1", "", "https://cdn.example.com/av1.mp4", StreamFormat.MP4)
        )

        val ranked4kDevice = StreamQualityRanker.rank(
            candidates = listOf(sd, hd, fhd, uhd, av1Only),
            capabilities = DeviceMediaCapabilities(
                maxSupportedResolution = VideoResolutionTier.UHD_4K,
                supportedCodecs = setOf(VideoCodecType.H264, VideoCodecType.HEVC, VideoCodecType.UNKNOWN),
                supportedHdrProfiles = setOf(HdrProfile.SDR, HdrProfile.HDR10)
            )
        )

        assertEquals(4, ranked4kDevice.size)
        assertEquals(VideoResolutionTier.UHD_4K, ranked4kDevice[0].candidate.resolution)
        assertEquals(VideoResolutionTier.FHD_1080P, ranked4kDevice[1].candidate.resolution)
        assertEquals(VideoResolutionTier.HD_720P, ranked4kDevice[2].candidate.resolution)
        assertEquals(VideoResolutionTier.SD_480P, ranked4kDevice[3].candidate.resolution)
        assertTrue(ranked4kDevice[0].candidate.isAdaptive)
        assertFalse(ranked4kDevice.any { it.candidate.codec == VideoCodecType.AV1 })
    }

    @Test
    fun findAndPlayResolver_queriesConcurrentlyIsolatesFailuresAndNeverSubstitutesSampleVideo() = runTest {
        val throwingAdapter = object : StreamSourceAdapter {
            override val adapterName: String = "Broken Adapter"
            override suspend fun resolve(request: CanonicalMediaRequest): AdapterResolutionOutput {
                throw IllegalStateException("Timeout 504")
            }
        }
        val healthyAdapter = object : StreamSourceAdapter {
            override val adapterName: String = "Healthy Adapter"
            override suspend fun resolve(request: CanonicalMediaRequest): AdapterResolutionOutput {
                return AdapterResolutionOutput(
                    adapterName = adapterName,
                    candidates = listOf(
                        StreamCandidate(
                            id = "hls_1",
                            sourceType = StreamSourceType.STREMIO_ADDON,
                            providerName = "Cinema Addon",
                            title = "1080p Master",
                            subtitle = "Adaptive",
                            streamUrl = "https://cdn.example.com/master.m3u8",
                            format = StreamFormat.HLS,
                            isAdaptive = true,
                            resolution = VideoResolutionTier.FHD_1080P,
                            codec = VideoCodecType.H264
                        )
                    )
                )
            }
        }

        val resolver = FindAndPlayResolver(adapters = listOf(throwingAdapter, healthyAdapter))
        val movieRequest = CanonicalMediaRequest(
            mediaKey = "movie_100",
            tmdbId = 100,
            imdbId = "tt0123456",
            mediaType = MediaType.MOVIE,
            title = "Example Film"
        )
        val result = resolver.resolve(movieRequest)
        assertTrue(result.isSuccess)
        assertEquals("https://cdn.example.com/master.m3u8", result.selectedSource?.candidate?.streamUrl)
        assertEquals(1, result.providerErrors.size)

        // When zero compatible sources exist, selectedSource MUST be null (never SampleStreams)
        val emptyResolver = FindAndPlayResolver(adapters = listOf(throwingAdapter))
        val emptyResult = emptyResolver.resolve(movieRequest)
        assertFalse(emptyResult.isSuccess)
        assertNull(emptyResult.selectedSource)
        assertTrue(emptyResult.rankedSources.isEmpty())
    }

    @Test
    fun playbackTrackPolicy_enablesAdaptiveBitrateSelectionForHlsAndDashMasterStreams() {
        val autoPolicy = PlaybackTrackPolicy.fromPreferences(
            UserPreferences(preferredResolution = ResolutionOption.AUTO)
        )
        assertTrue(autoPolicy.allowAdaptiveBitrate)
        assertEquals(Int.MAX_VALUE, autoPolicy.maxVideoWidth)
        assertEquals(Int.MAX_VALUE, autoPolicy.maxVideoHeight)

        val fhdCapPolicy = PlaybackTrackPolicy.fromPreferences(
            UserPreferences(preferredResolution = ResolutionOption.FHD_1080P, preferArabicSubtitles = true)
        )
        assertTrue(fhdCapPolicy.allowAdaptiveBitrate)
        assertEquals(1920, fhdCapPolicy.maxVideoWidth)
        assertEquals(1080, fhdCapPolicy.maxVideoHeight)
        assertEquals("ar", fhdCapPolicy.preferredTextLanguage)
    }

    @Test
    fun failoverStateMachine_preservesPositionBlacklistsFailedSourcesAndCapsRetries() {
        val ranked = StreamQualityRanker.rank(
            listOf(
                StreamCandidate("1", StreamSourceType.STREMIO_ADDON, "P1", "4K", "", "https://cdn.example.com/1.m3u8", StreamFormat.HLS, isAdaptive = true, resolution = VideoResolutionTier.UHD_4K),
                StreamCandidate("2", StreamSourceType.XTREAM_VOD, "P2", "1080p", "", "https://cdn.example.com/2.mp4", StreamFormat.MP4, resolution = VideoResolutionTier.FHD_1080P),
                StreamCandidate("3", StreamSourceType.IPTV_VOD, "P3", "720p", "", "https://cdn.example.com/3.mp4", StreamFormat.MP4, resolution = VideoResolutionTier.HD_720P)
            )
        )
        val machine = PlaybackFailoverStateMachine(
            rankedSources = ranked,
            initialUrl = "https://cdn.example.com/1.m3u8",
            maxAttempts = 8
        )

        val t1 = machine.recordPlaybackFailure(lastPositionMs = 95_000L, failureMessage = "HTTP 404")
        assertEquals("https://cdn.example.com/2.mp4", t1.nextSource?.candidate?.streamUrl)
        assertEquals(95_000L, t1.preservedPositionMs)
        assertTrue(machine.hasFailed("https://cdn.example.com/1.m3u8"))

        val t2 = machine.recordPlaybackFailure(lastPositionMs = 95_000L, failureMessage = "Codec error")
        assertEquals("https://cdn.example.com/3.mp4", t2.nextSource?.candidate?.streamUrl)
        assertEquals(95_000L, t2.preservedPositionMs)

        val t3 = machine.recordPlaybackFailure(lastPositionMs = 95_000L, failureMessage = "Socket timeout")
        assertNull(t3.nextSource)
        assertTrue(t3.exhaustedMessage != null)
        assertEquals(3, machine.totalAttempts)
    }

    @Test
    fun mediaDetailViewModel_launchesPlayerDirectlyWithoutSourceSelectionDialog() = runTest {
        val repo = FakeDetailCatalogRepository()
        val healthyAdapter = object : StreamSourceAdapter {
            override val adapterName: String = "Direct Adapter"
            override suspend fun resolve(request: CanonicalMediaRequest): AdapterResolutionOutput {
                return AdapterResolutionOutput(
                    adapterName = adapterName,
                    candidates = listOf(
                        StreamCandidate(
                            id = "best_4k",
                            sourceType = StreamSourceType.STREMIO_ADDON,
                            providerName = "Cinema",
                            title = "2160p",
                            subtitle = "",
                            streamUrl = "https://cdn.example.com/film_4k.m3u8",
                            format = StreamFormat.HLS,
                            isAdaptive = true,
                            resolution = VideoResolutionTier.UHD_4K,
                            subtitles = listOf(
                                ExternalSubtitleTrack(
                                    id = "ar_fixture",
                                    label = "Arabic",
                                    languageCode = "ar",
                                    url = "https://cdn.example.com/film_ar.srt"
                                )
                            )
                        )
                    )
                )
            }
        }

        val vm = MediaDetailViewModel(
            mediaType = MediaType.MOVIE,
            mediaId = 550,
            catalogRepository = repo,
            findAndPlayResolver = FindAndPlayResolver(adapters = listOf(healthyAdapter))
        )

        val launches = mutableListOf<PlayerLaunchRequest>()
        val collectUi = backgroundScope.launch { vm.uiState.collect() }
        val collectLaunch = backgroundScope.launch { vm.launchEvents.collect { launches += it } }
        advanceUntilIdle()

        vm.playPrimaryTitle()
        advanceUntilIdle()

        assertEquals(1, launches.size)
        assertEquals("https://cdn.example.com/film_4k.m3u8", launches.first().streamUrl)
        assertFalse(launches.first().isSampleDiagnostics)

        collectUi.cancel()
        collectLaunch.cancel()
    }

    @Test
    fun iptvCurator_keepsArabicChannelsAndSortsArabicFirstAcrossEveryCategory() {
        val mixed = listOf(
            IptvChannel(
                channelKey = "en_sport",
                sourceId = "iptv_org_sports",
                sourceName = "Sports",
                tvgId = "espn",
                name = "ESPN",
                logoUrl = "https://example.com/espn.png",
                streamUrl = "https://example.com/espn.m3u8",
                category = IptvChannelCategory.SPORTS,
                rawGroupTitle = "Sports",
                language = "English",
                country = "US",
                userAgent = null,
                isFavorite = false,
                lastWatchedAtEpochMs = 0L,
                epgNowTitle = null,
                epgNowWindow = null
            ),
            IptvChannel(
                channelKey = "ar_sport",
                sourceId = IptvOrgCatalog.ARABIC_SOURCE_ID,
                sourceName = "Arabic",
                tvgId = "ssc1",
                name = "SSC 1",
                logoUrl = null,
                streamUrl = "https://example.com/ssc1.m3u8",
                category = IptvChannelCategory.SPORTS,
                rawGroupTitle = "Sports",
                language = "Arabic",
                country = "SA",
                userAgent = null,
                isFavorite = false,
                lastWatchedAtEpochMs = 0L,
                epgNowTitle = null,
                epgNowWindow = null
            ),
            IptvChannel(
                channelKey = "ar_movie",
                sourceId = "iptv_org_movies",
                sourceName = "Movies",
                tvgId = "rotana",
                name = "روتانا سينما",
                logoUrl = null,
                streamUrl = "https://example.com/rotana.m3u8",
                category = IptvChannelCategory.MOVIES,
                rawGroupTitle = "Movies",
                language = "",
                country = "",
                userAgent = null,
                isFavorite = false,
                lastWatchedAtEpochMs = 0L,
                epgNowTitle = null,
                epgNowWindow = null
            )
        )

        val curated = IptvChannelCurator.curateEnabledChannels(mixed)
        assertEquals(3, curated.size)
        // Arabic channels come before non-Arabic channels globally and inside Sports
        val sports = curated.filter { it.category == IptvChannelCategory.SPORTS }
        assertEquals("ar_sport", sports.first().channelKey)
        assertEquals("en_sport", sports.last().channelKey)
        assertTrue(curated.take(2).all { IptvChannelCurator.isArabic(it) })
    }

    private class FakeDetailCatalogRepository : CatalogRepository {
        override fun observeFavorites(): Flow<List<MediaItem>> = MutableStateFlow(emptyList())
        override fun observeIsFavorite(mediaType: MediaType, mediaId: Int): Flow<Boolean> = MutableStateFlow(false)
        override fun observeRecentlyViewed(): Flow<List<MediaItem>> = MutableStateFlow(emptyList())
        override suspend fun toggleFavorite(item: MediaItem): Boolean = false
        override suspend fun recordRecentlyViewed(item: MediaItem) = Unit
        override suspend fun getTrendingMovies(forceRefresh: Boolean): CatalogResult<List<MediaItem>> = CatalogResult.Success(emptyList())
        override suspend fun getPopularMovies(page: Int, genreId: Int?, forceRefresh: Boolean): CatalogResult<List<MediaItem>> = CatalogResult.Success(emptyList())
        override suspend fun getPopularSeries(page: Int, genreId: Int?, forceRefresh: Boolean): CatalogResult<List<MediaItem>> = CatalogResult.Success(emptyList())
        override suspend fun getGenres(mediaType: MediaType): CatalogResult<List<Genre>> = CatalogResult.Success(emptyList())
        override suspend fun searchCatalog(query: String, page: Int): CatalogResult<List<MediaItem>> = CatalogResult.Success(emptyList())
        override suspend fun getMediaDetails(mediaType: MediaType, mediaId: Int): CatalogResult<MediaDetails> =
            CatalogResult.Success(
                MediaDetails(
                    id = mediaId,
                    mediaType = mediaType,
                    title = "Fight Club",
                    overview = "Test movie",
                    posterUrl = null,
                    backdropUrl = null,
                    tagline = "",
                    releaseDate = "1999-10-15",
                    releaseYear = "1999",
                    runtimeLabel = "139 min",
                    voteAverage = 8.8,
                    genres = emptyList(),
                    cast = emptyList(),
                    seasons = emptyList(),
                    imdbId = "tt0137523"
                )
            )
        override suspend fun getSeasonEpisodes(seriesId: Int, seasonNumber: Int): CatalogResult<List<EpisodeItem>> =
            CatalogResult.Success(emptyList())
    }
}
