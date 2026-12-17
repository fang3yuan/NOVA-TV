package com.novatv.app

import com.novatv.app.data.local.CachedCatalogEntity
import com.novatv.app.data.local.FavoriteEntity
import com.novatv.app.data.local.InMemoryXtreamCredentialStore
import com.novatv.app.data.local.IptvChannelEntity
import com.novatv.app.data.local.IptvPlaylistEntity
import com.novatv.app.data.local.NovaDao
import com.novatv.app.data.local.RecentlyViewedEntity
import com.novatv.app.data.local.StremioAddonEntity
import com.novatv.app.data.local.WatchProgressEntity
import com.novatv.app.data.model.AudioMode
import com.novatv.app.data.model.MetadataLanguage
import com.novatv.app.data.model.ResolutionOption
import com.novatv.app.data.model.ShelfSection
import com.novatv.app.data.model.SubtitleColor
import com.novatv.app.data.model.SubtitleFontSize
import com.novatv.app.data.model.UserPreferences
import com.novatv.app.data.model.XtreamCredentials
import com.novatv.app.data.repository.FoundationRepository
import com.novatv.app.data.repository.RoomAddonRepository
import com.novatv.app.data.repository.RoomCacheRepository
import com.novatv.app.data.repository.SecureXtreamRepository
import com.novatv.app.network.NetworkClient
import com.novatv.app.network.NetworkConfig
import com.novatv.app.network.addons.StremioAddonClient
import com.novatv.app.network.subtitles.OpenSubtitlesApiService
import com.novatv.app.network.tmdb.TmdbApiService
import com.novatv.app.network.xtream.XtreamApiClient
import com.novatv.app.ui.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Phase5AddonXtreamSettingsTest {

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
    fun stremioAddonClient_validatesUrlsAndRejectsMalformedManifests() {
        val client = StremioAddonClient(OkHttpClient())

        assertTrue(client.normalizeAddonBaseUrl("not-a-url").isFailure)
        assertTrue(client.normalizeAddonBaseUrl("ftp://addon.example.com").isFailure)
        assertTrue(client.normalizeAddonBaseUrl("https://user:pass@addon.example.com").isFailure)
        assertEquals(
            "https://addon.example.com",
            client.normalizeAddonBaseUrl("https://addon.example.com/manifest.json/").getOrNull()
        )

        val validManifest = client.parseManifest(
            """
            {
              "id": "org.example.cinema",
              "name": "Example Cinema",
              "version": "1.2.0",
              "types": ["movie", "series"],
              "resources": [
                "catalog",
                {"name": "stream", "types": ["movie"], "idPrefixes": ["tmdb:"]}
              ],
              "catalogs": [
                {"type": "movie", "id": "top", "name": "Featured Public Domain"}
              ]
            }
            """.trimIndent()
        )
        assertEquals("org.example.cinema", validManifest.id)
        assertTrue(validManifest.supportsResource("catalog", "movie"))
        assertTrue(validManifest.supportsResource("stream", "movie"))
        assertEquals(1, validManifest.catalogs.size)

        val malformedResult = runCatching { client.parseManifest("<html>502 Bad Gateway</html>") }
        assertTrue(malformedResult.isFailure)

        val missingResourcesResult = runCatching {
            client.parseManifest("""{"id":"x","name":"Missing","version":"1.0"}""")
        }
        assertTrue(missingResourcesResult.isFailure)
    }

    @Test
    fun addonRepository_isolatesUnavailableProviderSoHealthyAddonStillWorks() = runTest {
        val dao = InMemoryPhase5Dao()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(MockRoutingInterceptor { url ->
                when (url) {
                    "https://healthy.example/manifest.json" -> 200 to """
                        {
                          "id": "org.healthy",
                          "name": "Healthy Addon",
                          "version": "1.0.0",
                          "types": ["movie"],
                          "resources": ["stream", "subtitles"],
                          "catalogs": []
                        }
                    """.trimIndent()
                    "https://broken.example/manifest.json" -> 200 to """
                        {
                          "id": "org.broken",
                          "name": "Broken Addon",
                          "version": "1.0.0",
                          "types": ["movie"],
                          "resources": ["stream"],
                          "catalogs": []
                        }
                    """.trimIndent()
                    "https://healthy.example/stream/movie/tmdb%3A550.json" -> 200 to """
                        {
                          "streams": [
                            {"name": "1080p HLS", "url": "https://cdn.healthy.example/video.m3u8"}
                          ]
                        }
                    """.trimIndent()
                    "https://broken.example/stream/movie/tmdb%3A550.json" -> 503 to "Service Unavailable"
                    else -> 404 to "{}"
                }
            })
            .build()

        val repo = RoomAddonRepository(dao = dao, client = StremioAddonClient(mockHttp))
        assertTrue(repo.addAddon("https://healthy.example/manifest.json").isSuccess)
        assertTrue(repo.addAddon("https://broken.example").isSuccess)

        val lookup = repo.fetchStreamsForTitle("movie", listOf("tmdb:550"))
        assertEquals(1, lookup.streams.size)
        assertEquals("https://cdn.healthy.example/video.m3u8", lookup.streams.first().streamUrl)
        assertEquals(1, lookup.providerErrors.size)
        assertTrue(lookup.providerErrors.first().contains("Broken Addon"))
    }

    @Test
    fun xtreamRepository_rejectsInvalidAuthDoesNotPersistPlaintextPasswordAndWipesCleanly() = runTest {
        val dao = InMemoryPhase5Dao()
        val credStore = InMemoryXtreamCredentialStore()
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor(MockRoutingInterceptor { url ->
                when {
                    url.contains("password=wrong") -> 200 to """{"user_info":{"auth":0,"status":"Disabled"}}"""
                    url.contains("action=get_live_categories") -> 200 to """[{"category_id":"10","category_name":"News"}]"""
                    url.contains("action=get_live_streams") -> 200 to """[{"stream_id":901,"name":"Channel One","category_id":"10","epg_channel_id":"ch1"}]"""
                    url.contains("player_api.php") && url.contains("password=secret_pass") -> 200 to """
                        {
                          "user_info": {
                            "username": "alice",
                            "status": "Active",
                            "auth": 1,
                            "exp_date": "1893456000",
                            "active_cons": "0",
                            "max_connections": "2"
                          }
                        }
                    """.trimIndent()
                    else -> 404 to "{}"
                }
            })
            .build()

        val repo = SecureXtreamRepository(
            credentialStore = credStore,
            apiClient = XtreamApiClient(mockHttp),
            dao = dao
        )

        // Invalid URL rejected
        val invalidUrlRes = repo.configureAndSyncLive("ftp://bad.host", "alice", "secret_pass")
        assertTrue(invalidUrlRes.isFailure)
        assertNull(credStore.load())

        // Auth failure rejected cleanly without storing credentials
        val badAuthRes = repo.configureAndSyncLive("https://xtream.example", "alice", "wrong")
        assertTrue(badAuthRes.isFailure)
        assertNull(credStore.load())

        // Valid auth succeeds, syncs Live TV into Room without storing password in playlist row
        val okRes = repo.configureAndSyncLive("https://xtream.example", "alice", "secret_pass")
        assertTrue(okRes.isSuccess)
        val storedCreds = credStore.load()
        assertEquals("secret_pass", storedCreds?.password)

        val playlist = dao.getPlaylist(SecureXtreamRepository.XTREAM_LIVE_SOURCE_ID)
        assertEquals("https://xtream.example", playlist?.url)
        assertFalse(playlist?.url.orEmpty().contains("secret_pass"))
        assertEquals(1, dao.observeEnabledChannels().first().size)

        // Clear wipes both credential store and Room Xtream channels
        repo.clearCredentials()
        assertNull(credStore.load())
        assertNull(dao.getPlaylist(SecureXtreamRepository.XTREAM_LIVE_SOURCE_ID))
        assertEquals(0, dao.observeEnabledChannels().first().size)
    }

    @Test
    fun settingsViewModel_managesCacheClearingAndLanguagePreferences() = runTest {
        val dao = InMemoryPhase5Dao().apply {
            cachedCatalogCount = 4
            watchProgressCount = 2
            recentlyViewedCount = 3
        }
        val foundationRepo = FakeFoundationRepo()
        val cacheRepo = RoomCacheRepository(dao)
        val vm = SettingsViewModel(
            foundationRepository = foundationRepo,
            networkClient = StubNetClient(),
            cacheRepository = cacheRepo
        )
        val job = backgroundScope.launch { vm.uiState.collect() }
        advanceUntilIdle()

        assertEquals(4, vm.uiState.value.cacheSnapshot.cachedCatalogCount)
        assertEquals(2, vm.uiState.value.cacheSnapshot.watchProgressCount)

        vm.cycleMetadataLanguage()
        assertEquals(MetadataLanguage.AR_SA, foundationRepo.preferences.value.metadataLanguage)

        vm.clearCatalogCache()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.cacheSnapshot.cachedCatalogCount)
        assertEquals(2, vm.uiState.value.cacheSnapshot.watchProgressCount)

        vm.clearAllCaches()
        advanceUntilIdle()
        assertEquals(0, vm.uiState.value.cacheSnapshot.watchProgressCount)
        assertEquals(0, vm.uiState.value.cacheSnapshot.recentlyViewedCount)

        job.cancel()
    }

    private class MockRoutingInterceptor(
        private val handler: (String) -> Pair<Int, String>
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val url = chain.request().url.toString()
            val (code, body) = handler(url)
            return Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "Error")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private class StubNetClient : NetworkClient {
        override val config = NetworkConfig()
        override val tmdbApiService: TmdbApiService get() = throw UnsupportedOperationException()
        override val openSubtitlesApiService: OpenSubtitlesApiService get() = throw UnsupportedOperationException()
        override val sharedOkHttpClient: OkHttpClient = OkHttpClient()
        override fun isNetworkAvailable(): Boolean = true
        override fun hasTmdbCredentials(): Boolean = false
        override fun hasOpenSubtitlesCredentials(): Boolean = false
    }

    private class FakeFoundationRepo : FoundationRepository {
        override val preferences = MutableStateFlow(UserPreferences())
        override fun getFeaturedShowcase() = throw UnsupportedOperationException()
        override fun getHomeEmptyShelves(): List<ShelfSection> = emptyList()
        override fun updateResolution(option: ResolutionOption) = Unit
        override fun updateAudioMode(mode: AudioMode) = Unit
        override fun setAutoFocusNavRail(enabled: Boolean) = Unit
        override fun setReducedMotion(enabled: Boolean) = Unit
        override fun setPreferArabicSubtitles(enabled: Boolean) = Unit
        override fun updateSubtitleFontSize(size: SubtitleFontSize) = Unit
        override fun updateSubtitleColor(color: SubtitleColor) = Unit
        override fun updateSubtitleSyncOffsetMs(offsetMs: Long) = Unit
        override fun updateSubtitleAddonUrl(url: String) = Unit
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

    private class InMemoryPhase5Dao : NovaDao {
        private val addons = MutableStateFlow<List<StremioAddonEntity>>(emptyList())
        private val playlists = MutableStateFlow<List<IptvPlaylistEntity>>(emptyList())
        private val channels = MutableStateFlow<List<IptvChannelEntity>>(emptyList())
        var cachedCatalogCount = 0
        var watchProgressCount = 0
        var recentlyViewedCount = 0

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
        override fun observeContinueWatching(): Flow<List<WatchProgressEntity>> = MutableStateFlow(emptyList())
        override suspend fun getWatchProgress(mediaKey: String): WatchProgressEntity? = null
        override suspend fun upsertWatchProgress(entity: WatchProgressEntity) = Unit
        override suspend fun deleteWatchProgress(mediaKey: String) = Unit

        override fun observePlaylists(): Flow<List<IptvPlaylistEntity>> = playlists
        override suspend fun getAllPlaylists(): List<IptvPlaylistEntity> = playlists.value
        override suspend fun getPlaylist(sourceId: String): IptvPlaylistEntity? =
            playlists.value.firstOrNull { it.sourceId == sourceId }
        override suspend fun upsertPlaylist(entity: IptvPlaylistEntity) {
            playlists.value = listOf(entity) + playlists.value.filterNot { it.sourceId == entity.sourceId }
        }
        override suspend fun insertPlaylistsIgnore(entities: List<IptvPlaylistEntity>) = Unit
        override suspend fun setPlaylistEnabled(sourceId: String, enabled: Boolean) {
            playlists.value = playlists.value.map {
                if (it.sourceId == sourceId) it.copy(isEnabled = enabled) else it
            }
        }
        override suspend fun deletePlaylist(sourceId: String) {
            playlists.value = playlists.value.filterNot { it.sourceId == sourceId }
        }
        override fun observeEnabledChannels(): Flow<List<IptvChannelEntity>> = channels
        override suspend fun getFavoriteChannelFingerprints(): List<String> = emptyList()
        override suspend fun getWatchedChannelHistory(): List<IptvChannelEntity> = emptyList()
        override suspend fun deleteChannelsForSource(sourceId: String) {
            channels.value = channels.value.filterNot { it.sourceId == sourceId }
        }
        override suspend fun insertChannels(entities: List<IptvChannelEntity>) {
            channels.value = channels.value + entities
        }
        override suspend fun setChannelFavoriteByFingerprint(streamFingerprint: String, favorite: Boolean) = Unit
        override suspend fun getChannelFavoriteStatus(channelKey: String): Boolean? = null
        override suspend fun getChannelFingerprint(channelKey: String): String? = null
        override suspend fun markChannelWatchedByFingerprint(streamFingerprint: String, watchedAt: Long) = Unit

        override fun observeAddons(): Flow<List<StremioAddonEntity>> = addons
        override suspend fun getEnabledAddons(): List<StremioAddonEntity> = addons.value.filter { it.isEnabled }
        override suspend fun getAddon(addonUrl: String): StremioAddonEntity? =
            addons.value.firstOrNull { it.addonUrl == addonUrl }
        override suspend fun upsertAddon(entity: StremioAddonEntity) {
            addons.value = listOf(entity) + addons.value.filterNot { it.addonUrl == entity.addonUrl }
        }
        override suspend fun setAddonEnabled(addonUrl: String, enabled: Boolean) {
            addons.value = addons.value.map {
                if (it.addonUrl == addonUrl) it.copy(isEnabled = enabled) else it
            }
        }
        override suspend fun deleteAddon(addonUrl: String) {
            addons.value = addons.value.filterNot { it.addonUrl == addonUrl }
        }
        override suspend fun getCachedCatalogCount(): Int = cachedCatalogCount
        override suspend fun clearAllCatalogCache() { cachedCatalogCount = 0 }
        override suspend fun getWatchProgressCount(): Int = watchProgressCount
        override suspend fun clearAllWatchProgress() { watchProgressCount = 0 }
        override suspend fun getRecentlyViewedCount(): Int = recentlyViewedCount
        override suspend fun clearAllRecentlyViewed() { recentlyViewedCount = 0 }
    }
}
