package com.novatv.app

import com.novatv.app.data.model.IptvChannel
import com.novatv.app.data.model.IptvChannelCategory
import com.novatv.app.data.model.IptvOrgCatalog
import com.novatv.app.data.model.IptvOrgPreset
import com.novatv.app.data.model.IptvPlaylistSource
import com.novatv.app.data.model.LiveTvSidebarSection
import com.novatv.app.data.repository.IptvRepository
import com.novatv.app.data.repository.PlaylistRefreshSummary
import com.novatv.app.network.NetworkClient
import com.novatv.app.network.NetworkConfig
import com.novatv.app.network.subtitles.OpenSubtitlesApiService
import com.novatv.app.network.tmdb.TmdbApiService
import com.novatv.app.player.iptv.IptvChannelCurator
import com.novatv.app.player.iptv.M3uPlaylistParser
import com.novatv.app.player.iptv.XmltvEpgParser
import com.novatv.app.ui.livetv.LiveTvViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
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
class Phase4IptvTest {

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
    fun m3uParser_extractsMetadataDeduplicatesAndNormalizesCategories() {
        val sampleM3u = """
            #EXTM3U url-tvg="https://example.com/epg.xml"
            #EXTINF:-1 tvg-id="aljazeera.qa" tvg-logo="https://example.com/aj.png" tvg-language="Arabic" tvg-country="QA" group-title="News",Al Jazeera Arabic
            https://live.example.com/aj/index.m3u8
            #EXTINF:-1 tvg-id="" group-title="Sports",Al Jazeera Arabic Duplicate
            https://live.example.com/aj/index.m3u8
            #EXTINF:-1 tvg-id="nasa.us" tvg-language="English" tvg-country="US" group-title="Documentary",NASA TV
            #EXTVLCOPT:http-user-agent=NovaTV-Tester/1.0
            https://live.example.com/nasa/master.m3u8
            #EXTINF:-1 group-title="Kids",Space Cartoon
            https://live.example.com/kids/stream.m3u8
            #EXTINF:-1 group-title="Invalid",Bad FTP Line
            ftp://invalid.example.com/stream.ts
        """.trimIndent()

        val parsed = M3uPlaylistParser.parse(sampleM3u)
        assertEquals("https://example.com/epg.xml", parsed.epgUrl)
        assertEquals(4, parsed.totalEntriesSeen)
        assertEquals(1, parsed.duplicatesRemoved)
        assertEquals(3, parsed.channels.size)

        val first = parsed.channels[0]
        assertEquals("Al Jazeera Arabic", first.name)
        assertEquals(IptvChannelCategory.NEWS, first.category)
        assertEquals("Arabic", first.language)
        assertEquals("QA", first.country)
        assertEquals("https://example.com/aj.png", first.logoUrl)

        val second = parsed.channels[1]
        assertEquals(IptvChannelCategory.DOCUMENTARY, second.category)
        assertEquals("NovaTV-Tester/1.0", second.userAgent)

        val third = parsed.channels[2]
        assertEquals(IptvChannelCategory.KIDS, third.category)
    }

    @Test
    fun xmltvParser_matchesCurrentProgramWithoutFabricatingOutOfWindowGuide() {
        val nowMs = 1_765_872_000_000L // 2025-12-16 08:00:00 UTC
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <programme start="20251216073000 +0000" stop="20251216090000 +0000" channel="news.qa">
                <title>Morning World Bulletin</title>
                <desc>Live global coverage</desc>
              </programme>
              <programme start="20251216110000 +0000" stop="20251216120000 +0000" channel="future.us">
                <title>Later Broadcast</title>
              </programme>
            </tv>
        """.trimIndent()

        val current = XmltvEpgParser.parseCurrentPrograms(xml, nowEpochMs = nowMs)
        assertEquals(1, current.size)
        assertEquals("Morning World Bulletin", current["news.qa"]?.title)
        assertFalse(current.containsKey("future.us"))
    }

    @Test
    fun iptvOrgCatalog_containsAllRequestedOfficialCategoryAndLanguageUrls() {
        val urls = IptvOrgCatalog.presets.map { it.url }.toSet()
        assertTrue(urls.contains("https://iptv-org.github.io/iptv/categories/sports.m3u"))
        assertTrue(urls.contains("https://iptv-org.github.io/iptv/categories/news.m3u"))
        assertTrue(urls.contains("https://iptv-org.github.io/iptv/categories/movies.m3u"))
        assertTrue(urls.contains("https://iptv-org.github.io/iptv/categories/series.m3u"))
        assertTrue(urls.contains("https://iptv-org.github.io/iptv/categories/entertainment.m3u"))
        assertTrue(urls.contains("https://iptv-org.github.io/iptv/categories/kids.m3u"))
        assertTrue(urls.contains("https://iptv-org.github.io/iptv/languages/ara.m3u"))
        assertTrue(urls.contains("https://iptv-org.github.io/iptv/index.m3u"))
    }

    @Test
    fun liveTvViewModel_filtersByCategoryLanguageCountryFavoritesAndPreservesPlayingChannel() = runTest {
        val repo = FakeIptvRepository()
        val vm = LiveTvViewModel(StubNetworkClient(), repo, testDispatcher)
        val collectJob = backgroundScope.launch { vm.uiState.collect() }
        advanceUntilIdle()
        withTimeout(5_000L) { vm.uiState.first { it.totalEnabledChannels == 3 } }

        assertEquals(3, vm.uiState.value.totalEnabledChannels)

        // Category filtering
        vm.selectCategory(IptvChannelCategory.SPORTS)
        advanceUntilIdle()
        withTimeout(5_000L) {
            vm.uiState.first { it.selectedCategory == IptvChannelCategory.SPORTS && it.filteredChannels.size == 1 }
        }
        assertEquals(1, vm.uiState.value.filteredChannels.size)
        assertEquals("Sports Arena", vm.uiState.value.filteredChannels.first().name)

        // Back to All & search
        vm.selectSidebarSection(LiveTvSidebarSection.ALL)
        vm.onSearchQueryChanged("NASA")
        advanceUntilIdle()
        withTimeout(5_000L) { vm.uiState.first { it.searchQuery == "NASA" && it.filteredChannels.size == 1 } }
        assertEquals(1, vm.uiState.value.filteredChannels.size)

        vm.clearSecondaryFilters()
        advanceUntilIdle()

        // Favorite + Recently watched + Currently playing
        vm.toggleChannelFavorite("ch_news")
        vm.markChannelPlaying("ch_news")
        advanceUntilIdle()
        withTimeout(5_000L) { vm.uiState.first { it.currentlyPlayingChannelKey == "ch_news" } }
        assertEquals("ch_news", vm.uiState.value.currentlyPlayingChannelKey)

        vm.selectSidebarSection(LiveTvSidebarSection.FAVORITES)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.filteredChannels.size)
        assertEquals("ch_news", vm.uiState.value.filteredChannels.first().channelKey)

        vm.selectSidebarSection(LiveTvSidebarSection.RECENTLY_WATCHED)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.filteredChannels.size)

        // Language cycle
        vm.selectSidebarSection(LiveTvSidebarSection.ALL)
        vm.cycleLanguageFilter() // Arabic
        advanceUntilIdle()
        assertEquals("Arabic", vm.uiState.value.selectedLanguage)
        assertEquals(1, vm.uiState.value.filteredChannels.size)

        collectJob.cancel()
    }

    @Test
    fun curator_removesBlockedOrRadioClutterDeduplicatesVariantsAndCapsPerCategory() {
        val noisyChannels = mutableListOf(
            IptvChannel(
                channelKey = "ar_1",
                sourceId = IptvOrgCatalog.ARABIC_SOURCE_ID,
                sourceName = "IPTV-org · Arabic",
                tvgId = "AlJazeera.qa@SD",
                name = "Al Jazeera (360p)",
                logoUrl = null,
                streamUrl = "http://example.com/aj_360.m3u8",
                category = IptvChannelCategory.NEWS,
                rawGroupTitle = "News",
                language = "Arabic",
                country = "QA",
                userAgent = null,
                isFavorite = false,
                lastWatchedAtEpochMs = 0L,
                epgNowTitle = null,
                epgNowWindow = null
            ),
            IptvChannel(
                channelKey = "ar_2",
                sourceId = IptvOrgCatalog.ARABIC_SOURCE_ID,
                sourceName = "IPTV-org · Arabic",
                tvgId = "AlJazeera.qa@HD",
                name = "Al Jazeera (1080p)",
                logoUrl = "https://example.com/aj.png",
                streamUrl = "https://example.com/aj_1080.m3u8",
                category = IptvChannelCategory.NEWS,
                rawGroupTitle = "News",
                language = "Arabic",
                country = "QA",
                userAgent = null,
                isFavorite = false,
                lastWatchedAtEpochMs = 0L,
                epgNowTitle = null,
                epgNowWindow = null
            ),
            IptvChannel(
                channelKey = "ar_blocked",
                sourceId = IptvOrgCatalog.ARABIC_SOURCE_ID,
                sourceName = "IPTV-org · Arabic",
                tvgId = "Blocked.eg@SD",
                name = "Local TV [Geo-blocked]",
                logoUrl = null,
                streamUrl = "https://example.com/blocked.m3u8",
                category = IptvChannelCategory.ENTERTAINMENT,
                rawGroupTitle = "General",
                language = "Arabic",
                country = "EG",
                userAgent = null,
                isFavorite = false,
                lastWatchedAtEpochMs = 0L,
                epgNowTitle = null,
                epgNowWindow = null
            )
        )

        repeat(25) { idx ->
            noisyChannels += IptvChannel(
                channelKey = "sp_$idx",
                sourceId = "iptv_org_sports",
                sourceName = "IPTV-org · Sports",
                tvgId = "Sport$idx.uk@SD",
                name = "Regional Sport $idx",
                logoUrl = "https://example.com/s$idx.png",
                streamUrl = "https://example.com/s$idx.m3u8",
                category = IptvChannelCategory.SPORTS,
                rawGroupTitle = "Sports",
                language = "English",
                country = "UK",
                userAgent = null,
                isFavorite = false,
                lastWatchedAtEpochMs = 0L,
                epgNowTitle = null,
                epgNowWindow = null
            )
        }

        val curated = IptvChannelCurator.curateEnabledChannels(noisyChannels)
        assertTrue(curated.any { it.channelKey == "ar_2" })
        assertFalse(curated.any { it.channelKey == "ar_1" })
        assertFalse(curated.any { it.channelKey == "ar_blocked" })
        assertEquals(8, curated.count { it.sourceId == "iptv_org_sports" })
    }

    private class StubNetworkClient : NetworkClient {
        override val config = NetworkConfig()
        override val tmdbApiService: TmdbApiService get() = throw UnsupportedOperationException()
        override val openSubtitlesApiService: OpenSubtitlesApiService get() = throw UnsupportedOperationException()
        override val sharedOkHttpClient: OkHttpClient = OkHttpClient()
        override fun isNetworkAvailable(): Boolean = true
        override fun hasTmdbCredentials(): Boolean = false
        override fun hasOpenSubtitlesCredentials(): Boolean = false
    }

    private class FakeIptvRepository : IptvRepository {
        private val playlistsFlow = MutableStateFlow(
            listOf(
                IptvPlaylistSource(
                    sourceId = "src_1",
                    name = "Test Playlist",
                    url = "https://example.com/list.m3u",
                    isEnabled = true,
                    isBuiltInCatalog = false,
                    categoryHint = null,
                    epgUrl = null,
                    channelCount = 3,
                    lastRefreshedEpochMs = 100L,
                    lastError = null
                )
            )
        )

        private val channelsFlow = MutableStateFlow(
            listOf(
                IptvChannel(
                    channelKey = "ch_sports",
                    sourceId = "src_1",
                    sourceName = "Test Playlist",
                    tvgId = "sports.1",
                    name = "Sports Arena",
                    logoUrl = null,
                    streamUrl = "https://example.com/sports.m3u8",
                    category = IptvChannelCategory.SPORTS,
                    rawGroupTitle = "Sports",
                    language = "English",
                    country = "UK",
                    userAgent = null,
                    isFavorite = false,
                    lastWatchedAtEpochMs = 0L,
                    epgNowTitle = null,
                    epgNowWindow = null
                ),
                IptvChannel(
                    channelKey = "ch_news",
                    sourceId = "src_1",
                    sourceName = "Test Playlist",
                    tvgId = "news.ar",
                    name = "Arabic News",
                    logoUrl = null,
                    streamUrl = "https://example.com/news.m3u8",
                    category = IptvChannelCategory.NEWS,
                    rawGroupTitle = "News",
                    language = "Arabic",
                    country = "QA",
                    userAgent = null,
                    isFavorite = false,
                    lastWatchedAtEpochMs = 0L,
                    epgNowTitle = "Evening Bulletin",
                    epgNowWindow = "19:00 - 20:00"
                ),
                IptvChannel(
                    channelKey = "ch_doc",
                    sourceId = "src_1",
                    sourceName = "Test Playlist",
                    tvgId = "nasa.us",
                    name = "NASA Public",
                    logoUrl = null,
                    streamUrl = "https://example.com/nasa.m3u8",
                    category = IptvChannelCategory.DOCUMENTARY,
                    rawGroupTitle = "Documentary",
                    language = "English",
                    country = "US",
                    userAgent = null,
                    isFavorite = false,
                    lastWatchedAtEpochMs = 0L,
                    epgNowTitle = null,
                    epgNowWindow = null
                )
            )
        )

        override fun observePlaylists(): Flow<List<IptvPlaylistSource>> = playlistsFlow
        override fun observeEnabledChannels(): Flow<List<IptvChannel>> = channelsFlow
        override suspend fun ensurePresetsSeeded() = Unit

        override suspend fun addCustomPlaylist(name: String, url: String): Result<PlaylistRefreshSummary> =
            Result.success(PlaylistRefreshSummary("custom", 1, 0, 0))

        override suspend fun enablePresetPlaylist(preset: IptvOrgPreset): Result<PlaylistRefreshSummary> =
            Result.success(PlaylistRefreshSummary(preset.sourceId, 1, 0, 0))

        override suspend fun setPlaylistEnabled(sourceId: String, enabled: Boolean) = Unit
        override suspend fun refreshPlaylist(sourceId: String): Result<PlaylistRefreshSummary> =
            Result.success(PlaylistRefreshSummary(sourceId, 3, 0, 0))

        override suspend fun refreshAllEnabledPlaylists(): List<Result<PlaylistRefreshSummary>> = emptyList()
        override suspend fun removePlaylist(sourceId: String) = Unit

        override suspend fun toggleChannelFavorite(channelKey: String): Boolean {
            var next = false
            channelsFlow.value = channelsFlow.value.map { ch ->
                if (ch.channelKey == channelKey) {
                    next = !ch.isFavorite
                    ch.copy(isFavorite = next)
                } else {
                    ch
                }
            }
            return next
        }

        override suspend fun recordChannelWatched(channelKey: String) {
            channelsFlow.value = channelsFlow.value.map { ch ->
                if (ch.channelKey == channelKey) ch.copy(lastWatchedAtEpochMs = 5_000L) else ch
            }
        }
    }
}
