package com.novatv.app.di

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.novatv.app.data.local.AndroidKeystoreXtreamCredentialStore
import com.novatv.app.data.local.NovaDatabase
import com.novatv.app.data.local.XtreamCredentialStore
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.PlayerLaunchRequest
import com.novatv.app.data.playback.DeviceMediaCapabilities
import com.novatv.app.data.playback.FindAndPlayResolver
import com.novatv.app.data.playback.IptvVodSourceAdapter
import com.novatv.app.data.playback.OpenStreamPresetAdapter
import com.novatv.app.data.playback.OpenStreamWebEmbedAdapter
import com.novatv.app.data.playback.StreamSourceAdapter
import com.novatv.app.data.playback.StremioStreamSourceAdapter
import com.novatv.app.data.playback.XtreamStreamSourceAdapter
import com.novatv.app.data.repository.AddonRepository
import com.novatv.app.data.repository.CacheRepository
import com.novatv.app.data.repository.CatalogRepository
import com.novatv.app.data.repository.FoundationRepository
import com.novatv.app.data.repository.IptvRepository
import com.novatv.app.data.repository.LocalFoundationRepository
import com.novatv.app.data.repository.RemoteSubtitleRepository
import com.novatv.app.data.repository.RoomAddonRepository
import com.novatv.app.data.repository.RoomCacheRepository
import com.novatv.app.data.repository.RoomIptvRepository
import com.novatv.app.data.repository.RoomWatchProgressRepository
import com.novatv.app.data.repository.SecureXtreamRepository
import com.novatv.app.data.repository.SubtitleRepository
import com.novatv.app.data.repository.TmdbCatalogRepository
import com.novatv.app.data.repository.WatchProgressRepository
import com.novatv.app.data.repository.XtreamRepository
import com.novatv.app.network.AndroidNetworkClient
import com.novatv.app.network.NetworkClient
import com.novatv.app.network.addons.StremioAddonClient
import com.novatv.app.network.iptv.IptvMetadataService
import com.novatv.app.network.subtitles.CompatibleSubtitleAddonClient
import com.novatv.app.network.xtream.XtreamApiClient
import com.novatv.app.startup.StartupCoordinator
import com.novatv.app.ui.detail.MediaDetailViewModel
import com.novatv.app.ui.home.HomeViewModel
import com.novatv.app.ui.livetv.LiveTvViewModel
import com.novatv.app.ui.movies.MoviesViewModel
import com.novatv.app.ui.mylist.MyListViewModel
import com.novatv.app.ui.player.PlayerViewModel
import com.novatv.app.ui.search.SearchViewModel
import com.novatv.app.ui.settings.SettingsViewModel

/**
 * Manual dependency container wired across Phases 1 through 5 plus cinematic startup.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val startupCoordinator: StartupCoordinator by lazy {
        StartupCoordinator()
    }

    val foundationRepository: FoundationRepository by lazy {
        LocalFoundationRepository(appContext)
    }

    val networkClient: NetworkClient by lazy {
        AndroidNetworkClient(appContext)
    }

    val novaDatabase: NovaDatabase by lazy {
        NovaDatabase.build(appContext)
    }

    val addonClient: StremioAddonClient by lazy {
        StremioAddonClient(networkClient.sharedOkHttpClient)
    }

    val addonRepository: AddonRepository by lazy {
        RoomAddonRepository(
            dao = novaDatabase.novaDao(),
            client = addonClient
        )
    }

    val xtreamCredentialStore: XtreamCredentialStore by lazy {
        AndroidKeystoreXtreamCredentialStore(appContext)
    }

    val xtreamApiClient: XtreamApiClient by lazy {
        XtreamApiClient(networkClient.sharedOkHttpClient)
    }

    val xtreamRepository: XtreamRepository by lazy {
        SecureXtreamRepository(
            credentialStore = xtreamCredentialStore,
            apiClient = xtreamApiClient,
            dao = novaDatabase.novaDao()
        )
    }

    val cacheRepository: CacheRepository by lazy {
        RoomCacheRepository(novaDatabase.novaDao())
    }

    val catalogRepository: CatalogRepository by lazy {
        TmdbCatalogRepository(
            api = networkClient.tmdbApiService,
            dao = novaDatabase.novaDao(),
            networkClient = networkClient
        )
    }

    val watchProgressRepository: WatchProgressRepository by lazy {
        RoomWatchProgressRepository(dao = novaDatabase.novaDao())
    }

    val subtitleRepository: SubtitleRepository by lazy {
        RemoteSubtitleRepository(
            context = appContext,
            openSubtitlesApi = networkClient.openSubtitlesApiService,
            addonClient = CompatibleSubtitleAddonClient(networkClient.sharedOkHttpClient),
            rawOkHttpClient = networkClient.sharedOkHttpClient,
            networkClient = networkClient,
            addonRepository = addonRepository
        )
    }

    val iptvMetadataService: IptvMetadataService by lazy {
        IptvMetadataService(
            okHttpClient = networkClient.sharedOkHttpClient,
            dao = novaDatabase.novaDao()
        )
    }

    val iptvRepository: IptvRepository by lazy {
        RoomIptvRepository(
            dao = novaDatabase.novaDao(),
            networkClient = networkClient,
            metadataService = iptvMetadataService,
            context = appContext
        )
    }

    val deviceMediaCapabilities: DeviceMediaCapabilities by lazy {
        DeviceMediaCapabilities.inspect(appContext)
    }

    val streamSourceAdapters: List<StreamSourceAdapter> by lazy {
        listOf(
            StremioStreamSourceAdapter(addonRepository, networkClient.sharedOkHttpClient),
            OpenStreamPresetAdapter(addonClient, networkClient.sharedOkHttpClient),
            XtreamStreamSourceAdapter(xtreamRepository),
            IptvVodSourceAdapter(iptvRepository),
            OpenStreamWebEmbedAdapter()
        )
    }

    val findAndPlayResolver: FindAndPlayResolver by lazy {
        FindAndPlayResolver(
            adapters = streamSourceAdapters,
            capabilitiesProvider = { deviceMediaCapabilities },
            preferredResolutionProvider = { foundationRepository.preferences.value.preferredResolution }
        )
    }

    fun beginStartupInitialization() {
        startupCoordinator.beginLocalInitialization {
            // Warm up preferences, local Room DB, and encrypted credential store off the main thread.
            // Zero external network requests are awaited here so offline launch never blocks startup.
            foundationRepository.preferences.value
            runCatching { novaDatabase.openHelper.writableDatabase }
            runCatching { xtreamCredentialStore.load() }
            runCatching { addonRepository }
            runCatching { iptvRepository }
        }
    }

    val viewModelFactory: ViewModelProvider.Factory by lazy {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return when {
                    modelClass.isAssignableFrom(HomeViewModel::class.java) ->
                        HomeViewModel(
                            catalogRepository = catalogRepository,
                            watchProgressRepository = watchProgressRepository,
                            findAndPlayResolver = findAndPlayResolver,
                            subtitleRepository = subtitleRepository,
                            foundationRepository = foundationRepository
                        ) as T
                    modelClass.isAssignableFrom(LiveTvViewModel::class.java) ->
                        LiveTvViewModel(networkClient, iptvRepository) as T
                    modelClass.isAssignableFrom(MoviesViewModel::class.java) ->
                        MoviesViewModel(
                            catalogRepository = catalogRepository,
                            addonRepository = addonRepository,
                            xtreamRepository = xtreamRepository,
                            findAndPlayResolver = findAndPlayResolver
                        ) as T
                    modelClass.isAssignableFrom(SearchViewModel::class.java) ->
                        SearchViewModel(catalogRepository) as T
                    modelClass.isAssignableFrom(MyListViewModel::class.java) ->
                        MyListViewModel(catalogRepository) as T
                    modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
                        SettingsViewModel(
                            foundationRepository = foundationRepository,
                            networkClient = networkClient,
                            addonRepository = addonRepository,
                            xtreamRepository = xtreamRepository,
                            iptvRepository = iptvRepository,
                            cacheRepository = cacheRepository
                        ) as T
                    else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                }
            }
        }
    }

    fun mediaDetailViewModelFactory(mediaType: MediaType, mediaId: Int): ViewModelProvider.Factory {
        return object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(MediaDetailViewModel::class.java)) {
                    return MediaDetailViewModel(
                        mediaType = mediaType,
                        mediaId = mediaId,
                        catalogRepository = catalogRepository,
                        addonRepository = addonRepository,
                        findAndPlayResolver = findAndPlayResolver,
                        subtitleRepository = subtitleRepository,
                        foundationRepository = foundationRepository
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }

    fun playerViewModelFactory(
        request: PlayerLaunchRequest,
        onLiveChannelChanged: ((String) -> Unit)? = null
    ): ViewModelProvider.Factory {
        return object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(PlayerViewModel::class.java)) {
                    return PlayerViewModel(
                        context = appContext,
                        launchRequest = request,
                        foundationRepository = foundationRepository,
                        watchProgressRepository = watchProgressRepository,
                        subtitleRepository = subtitleRepository,
                        iptvRepository = iptvRepository,
                        onLiveChannelChanged = onLiveChannelChanged
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }
}
