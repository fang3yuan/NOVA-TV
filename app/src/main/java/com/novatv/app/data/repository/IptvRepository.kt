package com.novatv.app.data.repository

import android.content.Context
import com.novatv.app.data.local.IptvChannelEntity
import com.novatv.app.data.local.IptvPlaylistEntity
import com.novatv.app.data.local.NovaDao
import com.novatv.app.data.model.EpgProgram
import com.novatv.app.data.model.IptvChannel
import com.novatv.app.data.model.IptvChannelCategory
import com.novatv.app.data.model.IptvOrgCatalog
import com.novatv.app.data.model.IptvOrgPreset
import com.novatv.app.data.model.IptvPlaylistSource
import com.novatv.app.network.NetworkClient
import com.novatv.app.network.iptv.IptvMetadataService
import com.novatv.app.player.iptv.M3uPlaylistParser
import com.novatv.app.player.iptv.XmltvEpgParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

data class PlaylistRefreshSummary(
    val sourceId: String,
    val channelCount: Int,
    val duplicatesRemoved: Int,
    val epgMatchedCount: Int
)

interface IptvRepository {
    fun observePlaylists(): Flow<List<IptvPlaylistSource>>
    fun observeEnabledChannels(): Flow<List<IptvChannel>>
    suspend fun ensurePresetsSeeded()
    suspend fun ensureAutoStarterSourcesLoaded(): List<Result<PlaylistRefreshSummary>> = emptyList()
    suspend fun addCustomPlaylist(name: String, url: String): Result<PlaylistRefreshSummary>
    suspend fun enablePresetPlaylist(preset: IptvOrgPreset): Result<PlaylistRefreshSummary>
    suspend fun setPlaylistEnabled(sourceId: String, enabled: Boolean)
    suspend fun refreshPlaylist(sourceId: String): Result<PlaylistRefreshSummary>
    suspend fun refreshAllEnabledPlaylists(): List<Result<PlaylistRefreshSummary>>
    suspend fun removePlaylist(sourceId: String)
    suspend fun toggleChannelFavorite(channelKey: String): Boolean
    suspend fun recordChannelWatched(channelKey: String)
}

/**
 * Room-backed IPTV playlist & channel repository.
 * Automatically seeds and fetches starter Arabic + category sources on first run,
 * streams M3U/XMLTV payloads on Dispatchers.IO, deduplicates channels across playlists,
 * enriches metadata via optional IPTV-org directory cache, and preserves favorites/watch history.
 */
class RoomIptvRepository(
    private val dao: NovaDao,
    private val networkClient: NetworkClient,
    private val metadataService: IptvMetadataService,
    context: Context? = null
) : IptvRepository {

    private val prefs = context?.applicationContext
        ?.getSharedPreferences(IPTV_PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var autoSeedAttemptedInMemory = false

    override fun observePlaylists(): Flow<List<IptvPlaylistSource>> =
        dao.observePlaylists().map { list ->
            list.map { entity ->
                IptvPlaylistSource(
                    sourceId = entity.sourceId,
                    name = entity.name,
                    url = entity.url,
                    isEnabled = entity.isEnabled,
                    isBuiltInCatalog = entity.isBuiltInCatalog,
                    categoryHint = entity.categoryHint,
                    epgUrl = entity.epgUrl,
                    channelCount = entity.channelCount,
                    lastRefreshedEpochMs = entity.lastRefreshedEpochMs,
                    lastError = entity.lastError
                )
            }
        }

    override fun observeEnabledChannels(): Flow<List<IptvChannel>> =
        dao.observeEnabledChannels()
            .map { entities ->
                // Cross-source deduplication preserving Arabic classification, richest metadata, favorite status, and recent timestamp
                val byStream = LinkedHashMap<String, IptvChannelEntity>(entities.size)
                for (entity in entities) {
                    val existing = byStream[entity.streamFingerprint]
                    if (existing == null) {
                        byStream[entity.streamFingerprint] = entity
                    } else {
                        val incomingIsArabicSource = entity.sourceId == IptvOrgCatalog.ARABIC_SOURCE_ID
                        val incomingHasArabicLang = entity.language.contains("arab", ignoreCase = true) ||
                            entity.language.equals("ara", ignoreCase = true)
                        val existingHasArabicLang = existing.language.contains("arab", ignoreCase = true) ||
                            existing.language.equals("ara", ignoreCase = true)
                        byStream[entity.streamFingerprint] = existing.copy(
                            sourceId = if (incomingIsArabicSource) entity.sourceId else existing.sourceId,
                            sourceName = if (incomingIsArabicSource) entity.sourceName else existing.sourceName,
                            logoUrl = existing.logoUrl ?: entity.logoUrl,
                            tvgId = existing.tvgId.ifBlank { entity.tvgId },
                            language = when {
                                existingHasArabicLang -> existing.language
                                incomingHasArabicLang || incomingIsArabicSource -> "Arabic"
                                existing.language == "Unspecified" -> entity.language
                                else -> existing.language
                            },
                            country = if (existing.country == "Global") entity.country else existing.country,
                            epgNowTitle = existing.epgNowTitle ?: entity.epgNowTitle,
                            epgNowWindow = existing.epgNowWindow ?: entity.epgNowWindow,
                            isFavorite = existing.isFavorite || entity.isFavorite,
                            lastWatchedAtEpochMs = maxOf(existing.lastWatchedAtEpochMs, entity.lastWatchedAtEpochMs)
                        )
                    }
                }
                byStream.values.map { entity -> entity.toDomain() }
            }
            .flowOn(Dispatchers.Default)

    override suspend fun ensurePresetsSeeded() = withContext(Dispatchers.IO) {
        val seeds = IptvOrgCatalog.presets.map { preset ->
            IptvPlaylistEntity(
                sourceId = preset.sourceId,
                name = preset.name,
                url = preset.url,
                isEnabled = preset.sourceId in IptvOrgCatalog.starterPresetIds,
                isBuiltInCatalog = true,
                categoryHint = preset.categoryHint?.name,
                epgUrl = null,
                channelCount = 0,
                lastRefreshedEpochMs = 0L,
                lastError = null
            )
        }
        dao.insertPlaylistsIgnore(seeds)
    }

    override suspend fun ensureAutoStarterSourcesLoaded(): List<Result<PlaylistRefreshSummary>> =
        withContext(Dispatchers.IO) {
            ensurePresetsSeeded()

            val alreadySeeded = prefs?.getBoolean(KEY_AUTO_SEEDED, false) ?: autoSeedAttemptedInMemory
            val currentPlaylists = dao.getAllPlaylists()
            val arabicPlaylist = currentPlaylists.firstOrNull { it.sourceId == IptvOrgCatalog.ARABIC_SOURCE_ID }
            val arabicMissingOrEmpty = arabicPlaylist != null && arabicPlaylist.isEnabled && arabicPlaylist.channelCount == 0
            val hasLoadedChannels = currentPlaylists.any { it.isEnabled && it.channelCount > 0 }

            if (alreadySeeded && hasLoadedChannels && !arabicMissingOrEmpty) {
                return@withContext emptyList()
            }

            // If existing database had starter playlists seeded with isEnabled = false and 0 channels, auto-enable them once
            if (!alreadySeeded && currentPlaylists.none { it.isEnabled }) {
                IptvOrgCatalog.starterPresetIds.forEach { sourceId ->
                    dao.setPlaylistEnabled(sourceId, true)
                }
            }

            val targets = dao.getAllPlaylists().filter {
                it.isEnabled && it.channelCount == 0 && it.sourceId in IptvOrgCatalog.starterPresetIds
            }.sortedByDescending { it.sourceId == IptvOrgCatalog.ARABIC_SOURCE_ID }

            if (targets.isEmpty()) {
                if (hasLoadedChannels && !arabicMissingOrEmpty) markAutoSeeded()
                return@withContext emptyList()
            }

            val results = coroutineScope {
                targets.map { playlist ->
                    async { refreshPlaylist(playlist.sourceId) }
                }.awaitAll()
            }

            val arabicLoaded = dao.getPlaylist(IptvOrgCatalog.ARABIC_SOURCE_ID)?.channelCount?.let { it > 0 } ?: true
            if (results.any { it.isSuccess } && arabicLoaded) {
                markAutoSeeded()
            }
            results
        }

    private fun markAutoSeeded() {
        autoSeedAttemptedInMemory = true
        prefs?.edit()?.putBoolean(KEY_AUTO_SEEDED, true)?.apply()
    }

    override suspend fun addCustomPlaylist(name: String, url: String): Result<PlaylistRefreshSummary> =
        withContext(Dispatchers.IO) {
            val cleanedUrl = url.trim()
            if (!cleanedUrl.startsWith("http://", ignoreCase = true) &&
                !cleanedUrl.startsWith("https://", ignoreCase = true)
            ) {
                return@withContext Result.failure(
                    IllegalArgumentException("Playlist URL must begin with http:// or https://")
                )
            }
            val cleanedName = name.trim().ifBlank { derivePlaylistName(cleanedUrl) }
            val sourceId = "custom_${M3uPlaylistParser.normalizeStreamFingerprint(cleanedUrl).take(12)}"
            val existing = dao.getPlaylist(sourceId)
            val entity = IptvPlaylistEntity(
                sourceId = sourceId,
                name = cleanedName,
                url = cleanedUrl,
                isEnabled = true,
                isBuiltInCatalog = existing?.isBuiltInCatalog ?: false,
                categoryHint = existing?.categoryHint,
                epgUrl = existing?.epgUrl,
                channelCount = existing?.channelCount ?: 0,
                lastRefreshedEpochMs = existing?.lastRefreshedEpochMs ?: 0L,
                lastError = null
            )
            dao.upsertPlaylist(entity)
            refreshPlaylist(sourceId)
        }

    override suspend fun enablePresetPlaylist(preset: IptvOrgPreset): Result<PlaylistRefreshSummary> =
        withContext(Dispatchers.IO) {
            ensurePresetsSeeded()
            dao.setPlaylistEnabled(preset.sourceId, true)
            refreshPlaylist(preset.sourceId)
        }

    override suspend fun setPlaylistEnabled(sourceId: String, enabled: Boolean) =
        withContext(Dispatchers.IO) {
            markAutoSeeded()
            dao.setPlaylistEnabled(sourceId, enabled)
            if (enabled) {
                val playlist = dao.getPlaylist(sourceId)
                if (playlist != null && playlist.channelCount == 0) {
                    refreshPlaylist(sourceId)
                }
            }
        }

    override suspend fun refreshPlaylist(sourceId: String): Result<PlaylistRefreshSummary> =
        withContext(Dispatchers.IO) {
            val playlist = dao.getPlaylist(sourceId)
                ?: return@withContext Result.failure(IllegalStateException("Playlist source not found."))

            if (!networkClient.isNetworkAvailable()) {
                val msg = "No internet connection available to refresh ${playlist.name}."
                dao.upsertPlaylist(playlist.copy(lastError = msg))
                return@withContext Result.failure(IllegalStateException(msg))
            }

            try {
                val categoryHint = playlist.categoryHint?.let { name ->
                    IptvChannelCategory.entries.firstOrNull { it.name == name }
                }
                val languageHint = IptvOrgCatalog.presets
                    .firstOrNull { it.sourceId == playlist.sourceId }
                    ?.languageHint

                val request = Request.Builder().url(playlist.url).build()
                val parsed = networkClient.sharedOkHttpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Playlist returned HTTP ${resp.code}.")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty playlist response body.")
                    BufferedReader(InputStreamReader(body.byteStream(), StandardCharsets.UTF_8)).use { reader ->
                        M3uPlaylistParser.parse(reader, categoryHint, languageHint)
                    }
                }

                if (parsed.channels.isEmpty()) {
                    val msg = "No valid HTTP/HLS/MP4 stream entries found in ${playlist.name}."
                    dao.upsertPlaylist(playlist.copy(lastError = msg, channelCount = 0))
                    return@withContext Result.failure(IllegalStateException(msg))
                }

                // Preserve existing favorites & recently watched timestamps across refreshes
                val favoriteFingerprints = dao.getFavoriteChannelFingerprints().toHashSet()
                val watchedMap = dao.getWatchedChannelHistory().associate {
                    it.streamFingerprint to it.lastWatchedAtEpochMs
                }

                // Optional enrichment from cached/fetched IPTV-org directory
                val directoryMeta = runCatching { metadataService.getDirectoryMetadata() }.getOrDefault(emptyMap())

                // Optional EPG fetch when playlist exposes url-tvg / x-tvg-url
                val resolvedEpgUrl = parsed.epgUrl ?: playlist.epgUrl
                val epgMap: Map<String, EpgProgram> = if (!resolvedEpgUrl.isNullOrBlank()) {
                    fetchXmltvSafely(resolvedEpgUrl)
                } else {
                    emptyMap()
                }

                var epgMatches = 0
                val channelEntities = parsed.channels.mapIndexed { index, ch ->
                    val meta = ch.tvgId.takeIf { it.isNotBlank() }?.let { directoryMeta[it.lowercase()] }
                    val finalCategory = if (ch.category == IptvChannelCategory.OTHER && meta?.primaryCategory != null) {
                        meta.primaryCategory
                    } else {
                        ch.category
                    }
                    val finalLanguage = if (ch.language == "Unspecified" && !meta?.primaryLanguage.isNullOrBlank()) {
                        meta!!.primaryLanguage
                    } else {
                        ch.language
                    }
                    val finalCountry = if (ch.country == "Global" && !meta?.country.isNullOrBlank()) {
                        meta!!.country
                    } else {
                        ch.country
                    }
                    val finalLogo = ch.logoUrl ?: meta?.logoUrl
                    val epg = ch.tvgId.takeIf { it.isNotBlank() }?.let { epgMap[it] }
                    if (epg != null) epgMatches++

                    IptvChannelEntity(
                        channelKey = "${playlist.sourceId}::${ch.normalizedStreamKey}",
                        sourceId = playlist.sourceId,
                        sourceName = playlist.name,
                        tvgId = ch.tvgId,
                        name = ch.name,
                        logoUrl = finalLogo,
                        streamUrl = ch.streamUrl,
                        streamFingerprint = ch.normalizedStreamKey,
                        category = finalCategory.name,
                        rawGroupTitle = ch.rawGroupTitle,
                        language = finalLanguage,
                        country = finalCountry,
                        userAgent = ch.userAgent,
                        isFavorite = favoriteFingerprints.contains(ch.normalizedStreamKey),
                        lastWatchedAtEpochMs = watchedMap[ch.normalizedStreamKey] ?: 0L,
                        epgNowTitle = epg?.title,
                        epgNowWindow = epg?.formatWindow(),
                        sortOrder = index
                    )
                }

                dao.replaceChannelsForSource(playlist.sourceId, channelEntities)
                dao.upsertPlaylist(
                    playlist.copy(
                        isEnabled = true,
                        epgUrl = resolvedEpgUrl,
                        channelCount = channelEntities.size,
                        lastRefreshedEpochMs = System.currentTimeMillis(),
                        lastError = null
                    )
                )

                Result.success(
                    PlaylistRefreshSummary(
                        sourceId = playlist.sourceId,
                        channelCount = channelEntities.size,
                        duplicatesRemoved = parsed.duplicatesRemoved,
                        epgMatchedCount = epgMatches
                    )
                )
            } catch (e: Exception) {
                val msg = e.message ?: "Unable to parse playlist ${playlist.name}."
                dao.upsertPlaylist(playlist.copy(lastError = msg))
                Result.failure(IllegalStateException(msg, e))
            }
        }

    override suspend fun refreshAllEnabledPlaylists(): List<Result<PlaylistRefreshSummary>> =
        withContext(Dispatchers.IO) {
            val enabled = dao.getAllPlaylists().filter { it.isEnabled }
            coroutineScope {
                enabled.map { playlist ->
                    async { refreshPlaylist(playlist.sourceId) }
                }.awaitAll()
            }
        }

    override suspend fun removePlaylist(sourceId: String) = withContext(Dispatchers.IO) {
        markAutoSeeded()
        val playlist = dao.getPlaylist(sourceId) ?: return@withContext
        if (playlist.isBuiltInCatalog) {
            dao.deleteChannelsForSource(sourceId)
            dao.upsertPlaylist(
                playlist.copy(
                    isEnabled = false,
                    channelCount = 0,
                    lastRefreshedEpochMs = 0L,
                    lastError = null
                )
            )
        } else {
            dao.removePlaylistAndChannels(sourceId)
        }
    }

    override suspend fun toggleChannelFavorite(channelKey: String): Boolean = withContext(Dispatchers.IO) {
        val current = dao.getChannelFavoriteStatus(channelKey) ?: false
        val fingerprint = dao.getChannelFingerprint(channelKey) ?: return@withContext false
        val next = !current
        dao.setChannelFavoriteByFingerprint(fingerprint, next)
        next
    }

    override suspend fun recordChannelWatched(channelKey: String) = withContext(Dispatchers.IO) {
        val fingerprint = dao.getChannelFingerprint(channelKey) ?: return@withContext
        dao.markChannelWatchedByFingerprint(fingerprint, System.currentTimeMillis())
    }

    private fun fetchXmltvSafely(epgUrl: String): Map<String, EpgProgram> {
        if (!epgUrl.startsWith("http://", ignoreCase = true) &&
            !epgUrl.startsWith("https://", ignoreCase = true)
        ) {
            return emptyMap()
        }
        return runCatching {
            val req = Request.Builder().url(epgUrl).build()
            networkClient.sharedOkHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyMap()
                val body = resp.body ?: return emptyMap()
                val rawStream = if (epgUrl.substringBefore('?').endsWith(".gz", ignoreCase = true)) {
                    java.util.zip.GZIPInputStream(body.byteStream())
                } else {
                    body.byteStream()
                }
                InputStreamReader(rawStream, StandardCharsets.UTF_8).use { reader ->
                    XmltvEpgParser.parseCurrentPrograms(reader)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun derivePlaylistName(url: String): String {
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        val file = url.substringAfterLast('/').substringBefore('?').trim()
        return listOfNotNull(
            file.takeIf { it.isNotBlank() },
            host.takeIf { it.isNotBlank() }
        ).joinToString(" · ").ifBlank { "Custom Playlist" }
    }

    private fun IptvChannelEntity.toDomain(): IptvChannel {
        val parsedCategory = IptvChannelCategory.entries.firstOrNull { it.name == category }
            ?: IptvChannelCategory.OTHER
        return IptvChannel(
            channelKey = channelKey,
            sourceId = sourceId,
            sourceName = sourceName,
            tvgId = tvgId,
            name = name,
            logoUrl = logoUrl,
            streamUrl = streamUrl,
            category = parsedCategory,
            rawGroupTitle = rawGroupTitle,
            language = language,
            country = country,
            userAgent = userAgent,
            isFavorite = isFavorite,
            lastWatchedAtEpochMs = lastWatchedAtEpochMs,
            epgNowTitle = epgNowTitle,
            epgNowWindow = epgNowWindow
        )
    }

    companion object {
        private const val IPTV_PREFS_NAME = "nova_tv_iptv_state"
        private const val KEY_AUTO_SEEDED = "auto_starter_seeded_v1"
    }
}
