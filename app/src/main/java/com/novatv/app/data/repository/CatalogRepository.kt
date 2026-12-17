package com.novatv.app.data.repository

import com.novatv.app.data.local.CachedCatalogEntity
import com.novatv.app.data.local.NovaDao
import com.novatv.app.data.model.CatalogResult
import com.novatv.app.data.model.EpisodeItem
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.MediaDetails
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.MediaType
import com.novatv.app.network.NetworkClient
import com.novatv.app.network.tmdb.MissingTmdbCredentialsException
import com.novatv.app.network.tmdb.TmdbApiService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException

interface CatalogRepository {
    fun observeFavorites(): Flow<List<MediaItem>>
    fun observeIsFavorite(mediaType: MediaType, mediaId: Int): Flow<Boolean>
    fun observeRecentlyViewed(): Flow<List<MediaItem>>

    suspend fun toggleFavorite(item: MediaItem): Boolean
    suspend fun recordRecentlyViewed(item: MediaItem)

    suspend fun getTrendingMovies(forceRefresh: Boolean = false): CatalogResult<List<MediaItem>>
    suspend fun getPopularMovies(page: Int = 1, genreId: Int? = null, forceRefresh: Boolean = false): CatalogResult<List<MediaItem>>
    suspend fun getPopularSeries(page: Int = 1, genreId: Int? = null, forceRefresh: Boolean = false): CatalogResult<List<MediaItem>>
    suspend fun getGenres(mediaType: MediaType): CatalogResult<List<Genre>>
    suspend fun searchCatalog(query: String, page: Int = 1): CatalogResult<List<MediaItem>>
    suspend fun getMediaDetails(mediaType: MediaType, mediaId: Int): CatalogResult<MediaDetails>
    suspend fun getSeasonEpisodes(seriesId: Int, seasonNumber: Int): CatalogResult<List<EpisodeItem>>
}

class TmdbCatalogRepository(
    private val api: TmdbApiService,
    private val dao: NovaDao,
    private val networkClient: NetworkClient,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : CatalogRepository {

    private val json = Json { ignoreUnknownKeys = true }

    override fun observeFavorites(): Flow<List<MediaItem>> =
        dao.observeFavorites().map { list -> list.map(TmdbMapper::fromFavoriteEntity) }

    override fun observeIsFavorite(mediaType: MediaType, mediaId: Int): Flow<Boolean> =
        dao.observeIsFavorite("${mediaType.routeValue}:$mediaId")

    override fun observeRecentlyViewed(): Flow<List<MediaItem>> =
        dao.observeRecentlyViewed().map { list -> list.map(TmdbMapper::fromRecentlyViewedEntity) }

    override suspend fun toggleFavorite(item: MediaItem): Boolean {
        return if (dao.isFavorite(item.mediaKey)) {
            dao.deleteFavorite(item.mediaKey)
            false
        } else {
            dao.upsertFavorite(TmdbMapper.toFavoriteEntity(item, clockMs()))
            true
        }
    }

    override suspend fun recordRecentlyViewed(item: MediaItem) {
        dao.upsertRecentlyViewed(TmdbMapper.toRecentlyViewedEntity(item, clockMs()))
        dao.trimRecentlyViewed()
    }

    override suspend fun getTrendingMovies(forceRefresh: Boolean): CatalogResult<List<MediaItem>> {
        return cachedFetch(
            cacheKey = "trending_movies_v1",
            ttlMs = CATALOG_CACHE_TTL_MS,
            forceRefresh = forceRefresh,
            serializer = { items -> json.encodeToString(items) },
            deserializer = { raw -> json.decodeFromString(raw) },
            remoteCall = {
                api.getTrendingMovies().results.mapNotNull { dto ->
                    TmdbMapper.mapSummary(dto, fallbackType = MediaType.MOVIE)
                }
            }
        )
    }

    override suspend fun getPopularMovies(
        page: Int,
        genreId: Int?,
        forceRefresh: Boolean
    ): CatalogResult<List<MediaItem>> {
        val key = "popular_movies_g${genreId ?: "all"}_p$page"
        return cachedFetch(
            cacheKey = key,
            ttlMs = CATALOG_CACHE_TTL_MS,
            forceRefresh = forceRefresh,
            serializer = { items -> json.encodeToString(items) },
            deserializer = { raw -> json.decodeFromString(raw) },
            remoteCall = {
                val response = if (genreId == null) {
                    api.getPopularMovies(page = page)
                } else {
                    api.discoverMoviesByGenre(genreId = genreId, page = page)
                }
                response.results.mapNotNull { dto ->
                    TmdbMapper.mapSummary(dto, fallbackType = MediaType.MOVIE)
                }
            }
        )
    }

    override suspend fun getPopularSeries(
        page: Int,
        genreId: Int?,
        forceRefresh: Boolean
    ): CatalogResult<List<MediaItem>> {
        val key = "popular_series_g${genreId ?: "all"}_p$page"
        return cachedFetch(
            cacheKey = key,
            ttlMs = CATALOG_CACHE_TTL_MS,
            forceRefresh = forceRefresh,
            serializer = { items -> json.encodeToString(items) },
            deserializer = { raw -> json.decodeFromString(raw) },
            remoteCall = {
                val response = if (genreId == null) {
                    api.getPopularSeries(page = page)
                } else {
                    api.discoverSeriesByGenre(genreId = genreId, page = page)
                }
                response.results.mapNotNull { dto ->
                    TmdbMapper.mapSummary(dto, fallbackType = MediaType.SERIES)
                }
            }
        )
    }

    override suspend fun getGenres(mediaType: MediaType): CatalogResult<List<Genre>> {
        val key = "genres_${mediaType.routeValue}"
        return cachedFetch(
            cacheKey = key,
            ttlMs = GENRE_CACHE_TTL_MS,
            forceRefresh = false,
            serializer = { genres -> json.encodeToString(genres) },
            deserializer = { raw -> json.decodeFromString(raw) },
            remoteCall = {
                val response = when (mediaType) {
                    MediaType.MOVIE -> api.getMovieGenres()
                    MediaType.SERIES -> api.getTvGenres()
                }
                response.genres.map(TmdbMapper::mapGenre)
            }
        )
    }

    override suspend fun searchCatalog(query: String, page: Int): CatalogResult<List<MediaItem>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return CatalogResult.Success(emptyList())
        if (!networkClient.hasTmdbCredentials()) return CatalogResult.MissingCredentials

        return try {
            val results = api.searchMulti(query = trimmed, page = page)
                .results
                .mapNotNull { dto -> TmdbMapper.mapSummary(dto) }
            CatalogResult.Success(results)
        } catch (t: Throwable) {
            mapThrowableToError(t)
        }
    }

    override suspend fun getMediaDetails(
        mediaType: MediaType,
        mediaId: Int
    ): CatalogResult<MediaDetails> {
        val key = "detail_${mediaType.routeValue}_$mediaId"
        return cachedFetch(
            cacheKey = key,
            ttlMs = DETAIL_CACHE_TTL_MS,
            forceRefresh = false,
            serializer = { details -> json.encodeToString(details) },
            deserializer = { raw -> json.decodeFromString(raw) },
            remoteCall = {
                when (mediaType) {
                    MediaType.MOVIE -> TmdbMapper.mapMovieDetails(api.getMovieDetails(mediaId))
                    MediaType.SERIES -> TmdbMapper.mapTvDetails(api.getTvDetails(mediaId))
                }
            }
        )
    }

    override suspend fun getSeasonEpisodes(
        seriesId: Int,
        seasonNumber: Int
    ): CatalogResult<List<EpisodeItem>> {
        val key = "season_${seriesId}_$seasonNumber"
        return cachedFetch(
            cacheKey = key,
            ttlMs = DETAIL_CACHE_TTL_MS,
            forceRefresh = false,
            serializer = { episodes -> json.encodeToString(episodes) },
            deserializer = { raw -> json.decodeFromString(raw) },
            remoteCall = {
                api.getSeasonDetails(seriesId = seriesId, seasonNumber = seasonNumber)
                    .episodes
                    .map(TmdbMapper::mapEpisode)
            }
        )
    }

    private suspend inline fun <T> cachedFetch(
        cacheKey: String,
        ttlMs: Long,
        forceRefresh: Boolean,
        crossinline serializer: (T) -> String,
        crossinline deserializer: (String) -> T,
        crossinline remoteCall: suspend () -> T
    ): CatalogResult<T> {
        val now = clockMs()
        val cached = dao.getCacheEntry(cacheKey)
        if (!forceRefresh && cached != null && (now - cached.cachedAtEpochMs) <= ttlMs) {
            runCatching { deserializer(cached.payloadJson) }.getOrNull()?.let { parsed ->
                return CatalogResult.Success(parsed, fromCache = true)
            }
        }

        if (!networkClient.hasTmdbCredentials()) {
            // If offline/unconfigured, still allow returning cached metadata if previously fetched;
            // otherwise report missing credentials explicitly.
            cached?.let { entry ->
                runCatching { deserializer(entry.payloadJson) }.getOrNull()?.let { parsed ->
                    return CatalogResult.Success(parsed, fromCache = true)
                }
            }
            return CatalogResult.MissingCredentials
        }

        return try {
            val fresh = remoteCall()
            dao.upsertCacheEntry(
                CachedCatalogEntity(
                    cacheKey = cacheKey,
                    payloadJson = serializer(fresh),
                    cachedAtEpochMs = now
                )
            )
            CatalogResult.Success(fresh, fromCache = false)
        } catch (t: Throwable) {
            cached?.let { entry ->
                runCatching { deserializer(entry.payloadJson) }.getOrNull()?.let { parsed ->
                    return CatalogResult.Success(parsed, fromCache = true)
                }
            }
            mapThrowableToError(t)
        }
    }

    private fun <T> mapThrowableToError(t: Throwable): CatalogResult<T> {
        return when (t) {
            is MissingTmdbCredentialsException -> CatalogResult.MissingCredentials
            is HttpException -> {
                if (t.code() == 401) {
                    CatalogResult.Error("TMDB rejected the API key (HTTP 401). Verify your credentials.")
                } else {
                    CatalogResult.Error("TMDB request failed (HTTP ${t.code()}).")
                }
            }
            is IOException -> CatalogResult.Error(
                message = "Unable to reach TMDB. Check your TV internet connection.",
                isNetworkError = true
            )
            else -> CatalogResult.Error(t.message ?: "Unexpected metadata loading error.")
        }
    }

    private companion object {
        const val CATALOG_CACHE_TTL_MS = 30 * 60 * 1000L
        const val DETAIL_CACHE_TTL_MS = 60 * 60 * 1000L
        const val GENRE_CACHE_TTL_MS = 24 * 60 * 60 * 1000L
    }
}
