package com.novatv.app

import android.content.Context
import android.content.ContextWrapper
import com.novatv.app.data.local.CachedCatalogEntity
import com.novatv.app.data.local.FavoriteEntity
import com.novatv.app.data.local.IptvChannelEntity
import com.novatv.app.data.local.IptvPlaylistEntity
import com.novatv.app.data.local.NovaDao
import com.novatv.app.data.local.RecentlyViewedEntity
import com.novatv.app.data.local.StremioAddonEntity
import com.novatv.app.data.local.WatchProgressEntity
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.SubtitleFormat
import com.novatv.app.data.repository.RemoteSubtitleRepository
import com.novatv.app.data.repository.RoomWatchProgressRepository
import com.novatv.app.data.repository.SubtitleProviderResult
import com.novatv.app.network.NetworkClient
import com.novatv.app.network.NetworkConfig
import com.novatv.app.network.subtitles.CompatibleSubtitleAddonClient
import com.novatv.app.network.subtitles.OpenSubtitlesApiService
import com.novatv.app.network.subtitles.OpenSubtitlesAttributesDto
import com.novatv.app.network.subtitles.OpenSubtitlesDownloadRequest
import com.novatv.app.network.subtitles.OpenSubtitlesDownloadResponseDto
import com.novatv.app.network.subtitles.OpenSubtitlesFileDto
import com.novatv.app.network.subtitles.OpenSubtitlesItemDto
import com.novatv.app.network.subtitles.OpenSubtitlesSearchResponseDto
import com.novatv.app.network.tmdb.TmdbApiService
import com.novatv.app.player.subtitles.SubtitleCueParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3PlayerSubtitleTest {

    @Test
    fun subtitleCueParser_parsesArabicSrtAndAppliesSyncOffset() {
        val sampleSrt = """
            1
            00:00:01,000 --> 00:00:05,000
            مرحباً بكم في NOVA TV

            2
            00:00:06,500 --> 00:00:10,000
            <i>دعم الترجمة العربية</i>
        """.trimIndent()

        val cues = SubtitleCueParser.parse(sampleSrt, SubtitleFormat.SRT)
        assertEquals(2, cues.size)
        assertEquals("مرحباً بكم في NOVA TV", cues[0].text)
        assertEquals("دعم الترجمة العربية", cues[1].text)

        // No offset: active at 2000ms
        assertEquals("مرحباً بكم في NOVA TV", SubtitleCueParser.findActiveText(cues, 2_000L, 0L))

        // Positive +1500ms offset delays subtitle appearance (2000 - 1500 = 500 < 1000)
        assertEquals("", SubtitleCueParser.findActiveText(cues, 2_000L, 1_500L))
        assertEquals("مرحباً بكم في NOVA TV", SubtitleCueParser.findActiveText(cues, 3_000L, 1_500L))

        // Negative -500ms offset advances subtitle appearance (6000 - (-500) = 6500)
        assertEquals("دعم الترجمة العربية", SubtitleCueParser.findActiveText(cues, 6_000L, -500L))
    }

    @Test
    fun subtitleCueParser_parsesWebVttSkipsMetadataHeader() {
        val sampleVtt = """
            WEBVTT

            NOTE comment block

            00:01.000 --> 00:04.500 align:middle
            Welcome to Media3 playback
        """.trimIndent()

        val cues = SubtitleCueParser.parse(sampleVtt, SubtitleFormat.VTT)
        assertEquals(1, cues.size)
        assertEquals(1_000L, cues[0].startMs)
        assertEquals(4_500L, cues[0].endMs)
        assertEquals("Welcome to Media3 playback", cues[0].text)
    }

    @Test
    fun watchProgressRepository_enforcesThresholdAndCompletionCleanup() = runTest {
        val dao = InMemoryNovaDao()
        val repo = RoomWatchProgressRepository(dao = dao, clockMs = { 99_000L })

        // Under 2s threshold should be ignored
        repo.saveProgress(
            mediaKey = "movie_1",
            tmdbId = 1,
            mediaType = MediaType.MOVIE,
            seasonNumber = null,
            episodeNumber = null,
            title = "Short Attempt",
            subtitleLabel = "",
            posterUrl = null,
            backdropUrl = null,
            streamUrl = "https://example.com/a.mp4",
            positionMs = 1_500L,
            durationMs = 60_000L
        )
        assertNull(repo.getProgress("movie_1"))

        // Mid-stream progress should be persisted
        repo.saveProgress(
            mediaKey = "movie_1",
            tmdbId = 1,
            mediaType = MediaType.MOVIE,
            seasonNumber = null,
            episodeNumber = null,
            title = "Mid Stream",
            subtitleLabel = "Movie",
            posterUrl = null,
            backdropUrl = null,
            streamUrl = "https://example.com/a.mp4",
            positionMs = 30_000L,
            durationMs = 60_000L
        )
        assertEquals(30_000L, repo.getProgress("movie_1")?.positionMs)
        assertEquals(1, repo.observeContinueWatching().first().size)

        // Watching >= 95% clears Continue Watching entry
        repo.saveProgress(
            mediaKey = "movie_1",
            tmdbId = 1,
            mediaType = MediaType.MOVIE,
            seasonNumber = null,
            episodeNumber = null,
            title = "Mid Stream",
            subtitleLabel = "Movie",
            posterUrl = null,
            backdropUrl = null,
            streamUrl = "https://example.com/a.mp4",
            positionMs = 58_000L,
            durationMs = 60_000L
        )
        assertNull(repo.getProgress("movie_1"))
        assertTrue(repo.observeContinueWatching().first().isEmpty())
    }

    @Test
    fun subtitleRepository_honestlyReportsMissingCredentialsAndEmptyProviderResults() = runTest {
        val fakeContext = NoOpContext()
        val unconfiguredRepo = RemoteSubtitleRepository(
            context = fakeContext,
            openSubtitlesApi = FakeOpenSubtitlesApi(emptyList()),
            addonClient = CompatibleSubtitleAddonClient(OkHttpClient()),
            rawOkHttpClient = OkHttpClient(),
            networkClient = StubNetworkClient(hasOpenSubtitlesCreds = false)
        )

        val missingResult = unconfiguredRepo.searchProviderSubtitles(
            tmdbId = 550,
            query = "Test",
            mediaType = MediaType.MOVIE,
            seasonNumber = null,
            episodeNumber = null,
            preferArabic = true,
            addonBaseUrl = ""
        )
        assertEquals(SubtitleProviderResult.MissingCredentials, missingResult)

        // Configured key but API returns empty data -> must report NoResults, never fake subtitles
        val emptyApiRepo = RemoteSubtitleRepository(
            context = fakeContext,
            openSubtitlesApi = FakeOpenSubtitlesApi(emptyList()),
            addonClient = CompatibleSubtitleAddonClient(OkHttpClient()),
            rawOkHttpClient = OkHttpClient(),
            networkClient = StubNetworkClient(hasOpenSubtitlesCreds = true)
        )
        val noResult = emptyApiRepo.searchProviderSubtitles(
            tmdbId = 550,
            query = "Test",
            mediaType = MediaType.MOVIE,
            seasonNumber = null,
            episodeNumber = null,
            preferArabic = true,
            addonBaseUrl = ""
        )
        assertEquals(SubtitleProviderResult.NoResults, noResult)
    }

    @Test
    fun subtitleRepository_prioritizesArabicTracksWhenPreferArabicIsTrue() = runTest {
        val api = FakeOpenSubtitlesApi(
            listOf(
                OpenSubtitlesItemDto(
                    id = "1",
                    attributes = OpenSubtitlesAttributesDto(
                        language = "en",
                        release = "English.WEB",
                        files = listOf(OpenSubtitlesFileDto(fileId = 10, fileName = "en.srt"))
                    )
                ),
                OpenSubtitlesItemDto(
                    id = "2",
                    attributes = OpenSubtitlesAttributesDto(
                        language = "ar",
                        release = "Arabic.WEB",
                        files = listOf(OpenSubtitlesFileDto(fileId = 20, fileName = "ar.srt"))
                    )
                )
            )
        )
        val repo = RemoteSubtitleRepository(
            context = NoOpContext(),
            openSubtitlesApi = api,
            addonClient = CompatibleSubtitleAddonClient(OkHttpClient()),
            rawOkHttpClient = OkHttpClient(),
            networkClient = StubNetworkClient(hasOpenSubtitlesCreds = true)
        )

        val result = repo.searchProviderSubtitles(
            tmdbId = 100,
            query = "Sample",
            mediaType = MediaType.MOVIE,
            seasonNumber = null,
            episodeNumber = null,
            preferArabic = true,
            addonBaseUrl = ""
        )

        assertTrue(result is SubtitleProviderResult.Available)
        val tracks = (result as SubtitleProviderResult.Available).tracks
        assertEquals(2, tracks.size)
        assertEquals("ar", tracks.first().languageCode)
        assertTrue(tracks.first().isRtl)
    }

    private class NoOpContext : ContextWrapper(null)

    private class StubNetworkClient(
        private val hasOpenSubtitlesCreds: Boolean
    ) : NetworkClient {
        override val config = NetworkConfig()
        override val tmdbApiService: TmdbApiService
            get() = throw UnsupportedOperationException()
        override val openSubtitlesApiService: OpenSubtitlesApiService
            get() = throw UnsupportedOperationException()
        override val sharedOkHttpClient: OkHttpClient = OkHttpClient()
        override fun isNetworkAvailable(): Boolean = true
        override fun hasTmdbCredentials(): Boolean = false
        override fun hasOpenSubtitlesCredentials(): Boolean = hasOpenSubtitlesCreds
    }

    private class FakeOpenSubtitlesApi(
        private val items: List<OpenSubtitlesItemDto>
    ) : OpenSubtitlesApiService {
        override suspend fun searchSubtitles(
            tmdbId: Int?,
            query: String?,
            languages: String,
            type: String?,
            seasonNumber: Int?,
            episodeNumber: Int?
        ): OpenSubtitlesSearchResponseDto = OpenSubtitlesSearchResponseDto(data = items)

        override suspend fun requestDownloadLink(
            request: OpenSubtitlesDownloadRequest
        ): OpenSubtitlesDownloadResponseDto = OpenSubtitlesDownloadResponseDto(
            link = "https://subtitles.example.com/file_${request.fileId}.srt",
            fileName = "file_${request.fileId}.srt"
        )
    }

    private class InMemoryNovaDao : NovaDao {
        private val watchProgress = MutableStateFlow<List<WatchProgressEntity>>(emptyList())

        override fun observeFavorites(): Flow<List<FavoriteEntity>> = MutableStateFlow(emptyList())
        override fun observeIsFavorite(mediaKey: String): Flow<Boolean> = MutableStateFlow(false)
        override suspend fun isFavorite(mediaKey: String): Boolean = false
        override suspend fun upsertFavorite(entity: FavoriteEntity) = Unit
        override suspend fun deleteFavorite(mediaKey: String) = Unit
        override fun observeRecentlyViewed(): Flow<List<RecentlyViewedEntity>> = MutableStateFlow(emptyList())
        override suspend fun upsertRecentlyViewed(entity: RecentlyViewedEntity) = Unit
        override suspend fun trimRecentlyViewed() = Unit
        override suspend fun getCacheEntry(cacheKey: String): CachedCatalogEntity? = null
        override suspend fun upsertCacheEntry(entity: CachedCatalogEntity) = Unit
        override suspend fun pruneExpiredCache(thresholdEpochMs: Long) = Unit

        override fun observeContinueWatching(): Flow<List<WatchProgressEntity>> = watchProgress

        override suspend fun getWatchProgress(mediaKey: String): WatchProgressEntity? =
            watchProgress.value.firstOrNull { it.mediaKey == mediaKey }

        override suspend fun upsertWatchProgress(entity: WatchProgressEntity) {
            watchProgress.value = listOf(entity) + watchProgress.value.filterNot { it.mediaKey == entity.mediaKey }
        }

        override suspend fun deleteWatchProgress(mediaKey: String) {
            watchProgress.value = watchProgress.value.filterNot { it.mediaKey == mediaKey }
        }

        override fun observePlaylists(): Flow<List<IptvPlaylistEntity>> = MutableStateFlow(emptyList())
        override suspend fun getAllPlaylists(): List<IptvPlaylistEntity> = emptyList()
        override suspend fun getPlaylist(sourceId: String): IptvPlaylistEntity? = null
        override suspend fun upsertPlaylist(entity: IptvPlaylistEntity) = Unit
        override suspend fun insertPlaylistsIgnore(entities: List<IptvPlaylistEntity>) = Unit
        override suspend fun setPlaylistEnabled(sourceId: String, enabled: Boolean) = Unit
        override suspend fun deletePlaylist(sourceId: String) = Unit
        override fun observeEnabledChannels(): Flow<List<IptvChannelEntity>> = MutableStateFlow(emptyList())
        override suspend fun getFavoriteChannelFingerprints(): List<String> = emptyList()
        override suspend fun getWatchedChannelHistory(): List<IptvChannelEntity> = emptyList()
        override suspend fun deleteChannelsForSource(sourceId: String) = Unit
        override suspend fun insertChannels(entities: List<IptvChannelEntity>) = Unit
        override suspend fun setChannelFavoriteByFingerprint(streamFingerprint: String, favorite: Boolean) = Unit
        override suspend fun getChannelFavoriteStatus(channelKey: String): Boolean? = null
        override suspend fun getChannelFingerprint(channelKey: String): String? = null
        override suspend fun markChannelWatchedByFingerprint(streamFingerprint: String, watchedAt: Long) = Unit

        override fun observeAddons(): Flow<List<StremioAddonEntity>> = MutableStateFlow(emptyList())
        override suspend fun getEnabledAddons(): List<StremioAddonEntity> = emptyList()
        override suspend fun getAddon(addonUrl: String): StremioAddonEntity? = null
        override suspend fun upsertAddon(entity: StremioAddonEntity) = Unit
        override suspend fun setAddonEnabled(addonUrl: String, enabled: Boolean) = Unit
        override suspend fun deleteAddon(addonUrl: String) = Unit
        override suspend fun getCachedCatalogCount(): Int = 0
        override suspend fun clearAllCatalogCache() = Unit
        override suspend fun getWatchProgressCount(): Int = 0
        override suspend fun clearAllWatchProgress() = Unit
        override suspend fun getRecentlyViewedCount(): Int = 0
        override suspend fun clearAllRecentlyViewed() = Unit
    }
}
