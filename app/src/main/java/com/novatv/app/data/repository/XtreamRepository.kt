package com.novatv.app.data.repository

import com.novatv.app.data.local.IptvChannelEntity
import com.novatv.app.data.local.IptvPlaylistEntity
import com.novatv.app.data.local.NovaDao
import com.novatv.app.data.local.XtreamCredentialStore
import com.novatv.app.data.model.IptvChannelCategory
import com.novatv.app.data.model.XtreamAccountInfo
import com.novatv.app.data.model.XtreamCategory
import com.novatv.app.data.model.XtreamCredentials
import com.novatv.app.data.model.XtreamEpisodeItem
import com.novatv.app.data.model.XtreamSeriesItem
import com.novatv.app.data.model.XtreamState
import com.novatv.app.data.model.XtreamVodItem
import com.novatv.app.network.xtream.XtreamApiClient
import com.novatv.app.player.iptv.M3uPlaylistParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

interface XtreamRepository {
    val state: StateFlow<XtreamState>
    suspend fun configureAndSyncLive(
        serverUrl: String,
        username: String,
        password: String
    ): Result<XtreamAccountInfo>
    suspend fun testExistingConnection(): Result<XtreamAccountInfo>
    suspend fun setEnabled(enabled: Boolean)
    suspend fun syncLiveChannels(): Result<Int>
    suspend fun getVodCategories(): Result<List<XtreamCategory>>
    suspend fun getVodCatalog(categoryId: String? = null): Result<List<XtreamVodItem>>
    suspend fun getSeriesCategories(): Result<List<XtreamCategory>>
    suspend fun getSeriesCatalog(categoryId: String? = null): Result<List<XtreamSeriesItem>>
    suspend fun getSeriesEpisodes(seriesId: Int): Result<List<XtreamEpisodeItem>>
    suspend fun clearCredentials()
}

/**
 * Coordinates encrypted Xtream Codes credential storage with authorized Live TV sync into Room
 * and on-demand VOD / Series catalog queries.
 */
class SecureXtreamRepository(
    private val credentialStore: XtreamCredentialStore,
    private val apiClient: XtreamApiClient,
    private val dao: NovaDao
) : XtreamRepository {

    private val _state = MutableStateFlow(loadInitialState())
    override val state: StateFlow<XtreamState> = _state.asStateFlow()

    private fun loadInitialState(): XtreamState {
        val creds = credentialStore.load()
        return if (creds == null) {
            XtreamState()
        } else {
            XtreamState(
                isConfigured = true,
                isEnabled = creds.isEnabled,
                serverUrl = creds.serverUrl,
                username = creds.username
            )
        }
    }

    override suspend fun configureAndSyncLive(
        serverUrl: String,
        username: String,
        password: String
    ): Result<XtreamAccountInfo> = withContext(Dispatchers.IO) {
        val normalized = apiClient.normalizeServerUrl(serverUrl).getOrElse { err ->
            _state.value = _state.value.copy(lastError = err.message)
            return@withContext Result.failure(err)
        }
        val creds = XtreamCredentials(
            serverUrl = normalized,
            username = username.trim(),
            password = password,
            isEnabled = true
        )
        _state.value = _state.value.copy(isConnecting = true, lastError = null)

        val authResult = apiClient.authenticate(creds)
        authResult.fold(
            onSuccess = { info ->
                credentialStore.save(creds)
                val syncedCount = syncLiveInternal(creds).getOrDefault(0)
                _state.value = XtreamState(
                    isConfigured = true,
                    isEnabled = true,
                    serverUrl = normalized,
                    username = creds.username,
                    accountInfo = info,
                    isConnecting = false,
                    lastSyncedEpochMs = if (syncedCount > 0) System.currentTimeMillis() else 0L,
                    syncedLiveCount = syncedCount,
                    lastError = null
                )
                Result.success(info)
            },
            onFailure = { err ->
                _state.value = _state.value.copy(
                    isConnecting = false,
                    lastError = err.message ?: "Unable to authenticate Xtream account."
                )
                Result.failure(err)
            }
        )
    }

    override suspend fun testExistingConnection(): Result<XtreamAccountInfo> = withContext(Dispatchers.IO) {
        val creds = credentialStore.load()
            ?: return@withContext Result.failure(IllegalStateException("Xtream account is not configured."))
        _state.value = _state.value.copy(isConnecting = true, lastError = null)
        apiClient.authenticate(creds).fold(
            onSuccess = { info ->
                _state.value = _state.value.copy(
                    isConnecting = false,
                    accountInfo = info,
                    lastError = null
                )
                Result.success(info)
            },
            onFailure = { err ->
                _state.value = _state.value.copy(
                    isConnecting = false,
                    lastError = err.message ?: "Xtream server check failed."
                )
                Result.failure(err)
            }
        )
    }

    override suspend fun setEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        credentialStore.setEnabled(enabled)
        dao.setPlaylistEnabled(XTREAM_LIVE_SOURCE_ID, enabled)
        _state.value = _state.value.copy(isEnabled = enabled)
    }

    override suspend fun syncLiveChannels(): Result<Int> = withContext(Dispatchers.IO) {
        val creds = credentialStore.load()
            ?: return@withContext Result.failure(IllegalStateException("Xtream account is not configured."))
        _state.value = _state.value.copy(isConnecting = true, lastError = null)
        val countResult = syncLiveInternal(creds)
        countResult.fold(
            onSuccess = { count ->
                _state.value = _state.value.copy(
                    isConnecting = false,
                    lastSyncedEpochMs = System.currentTimeMillis(),
                    syncedLiveCount = count,
                    lastError = null
                )
                Result.success(count)
            },
            onFailure = { err ->
                _state.value = _state.value.copy(
                    isConnecting = false,
                    lastError = err.message ?: "Failed to sync Xtream live channels."
                )
                Result.failure(err)
            }
        )
    }

    override suspend fun getVodCategories(): Result<List<XtreamCategory>> {
        val creds = requireEnabledCreds() ?: return Result.failure(IllegalStateException("Xtream is disabled or not configured."))
        return apiClient.getVodCategories(creds)
    }

    override suspend fun getVodCatalog(categoryId: String?): Result<List<XtreamVodItem>> {
        val creds = requireEnabledCreds() ?: return Result.failure(IllegalStateException("Xtream is disabled or not configured."))
        val cats = apiClient.getVodCategories(creds).getOrDefault(emptyList())
            .associate { it.categoryId to it.categoryName }
        return apiClient.getVodStreams(creds, cats, categoryId)
    }

    override suspend fun getSeriesCategories(): Result<List<XtreamCategory>> {
        val creds = requireEnabledCreds() ?: return Result.failure(IllegalStateException("Xtream is disabled or not configured."))
        return apiClient.getSeriesCategories(creds)
    }

    override suspend fun getSeriesCatalog(categoryId: String?): Result<List<XtreamSeriesItem>> {
        val creds = requireEnabledCreds() ?: return Result.failure(IllegalStateException("Xtream is disabled or not configured."))
        val cats = apiClient.getSeriesCategories(creds).getOrDefault(emptyList())
            .associate { it.categoryId to it.categoryName }
        return apiClient.getSeries(creds, cats, categoryId)
    }

    override suspend fun getSeriesEpisodes(seriesId: Int): Result<List<XtreamEpisodeItem>> {
        val creds = requireEnabledCreds() ?: return Result.failure(IllegalStateException("Xtream is disabled or not configured."))
        return apiClient.getSeriesEpisodes(creds, seriesId)
    }

    override suspend fun clearCredentials() = withContext(Dispatchers.IO) {
        credentialStore.clear()
        dao.removePlaylistAndChannels(XTREAM_LIVE_SOURCE_ID)
        _state.value = XtreamState()
    }

    private fun requireEnabledCreds(): XtreamCredentials? {
        val creds = credentialStore.load() ?: return null
        return creds.takeIf { it.isEnabled }
    }

    private suspend fun syncLiveInternal(creds: XtreamCredentials): Result<Int> {
        val categories = apiClient.getLiveCategories(creds).getOrDefault(emptyList())
            .associate { it.categoryId to it.categoryName }
        val channelsResult = apiClient.getLiveStreams(creds, categories)
        val liveChannels = channelsResult.getOrElse { return Result.failure(it) }

        val favFingerprints = dao.getFavoriteChannelFingerprints().toHashSet()
        val watchedMap = dao.getWatchedChannelHistory().associate {
            it.streamFingerprint to it.lastWatchedAtEpochMs
        }

        val entities = liveChannels.mapIndexed { index, ch ->
            val fingerprint = M3uPlaylistParser.normalizeStreamFingerprint(ch.streamUrl)
            val category = IptvChannelCategory.fromGroupAndName(ch.categoryName, ch.name)
            IptvChannelEntity(
                channelKey = "${XTREAM_LIVE_SOURCE_ID}::$fingerprint",
                sourceId = XTREAM_LIVE_SOURCE_ID,
                sourceName = "Xtream Live TV",
                tvgId = ch.epgChannelId,
                name = ch.name,
                logoUrl = ch.logoUrl,
                streamUrl = ch.streamUrl,
                streamFingerprint = fingerprint,
                category = category.name,
                rawGroupTitle = ch.categoryName,
                language = "Unspecified",
                country = "Global",
                userAgent = null,
                isFavorite = favFingerprints.contains(fingerprint),
                lastWatchedAtEpochMs = watchedMap[fingerprint] ?: 0L,
                epgNowTitle = null,
                epgNowWindow = null,
                sortOrder = index
            )
        }

        dao.upsertPlaylist(
            IptvPlaylistEntity(
                sourceId = XTREAM_LIVE_SOURCE_ID,
                name = "Xtream · ${creds.username}",
                // Never persist credentials in Room plaintext columns
                url = creds.serverUrl,
                isEnabled = creds.isEnabled,
                isBuiltInCatalog = false,
                categoryHint = null,
                epgUrl = null,
                channelCount = entities.size,
                lastRefreshedEpochMs = System.currentTimeMillis(),
                lastError = null
            )
        )
        dao.replaceChannelsForSource(XTREAM_LIVE_SOURCE_ID, entities)
        return Result.success(entities.size)
    }

    companion object {
        const val XTREAM_LIVE_SOURCE_ID = "xtream_live"
    }
}
