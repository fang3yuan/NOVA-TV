package com.novatv.app.data.repository

import com.novatv.app.data.local.NovaDao
import com.novatv.app.data.local.StremioAddonEntity
import com.novatv.app.data.model.ExternalSubtitleTrack
import com.novatv.app.data.model.InstalledAddon
import com.novatv.app.data.model.PersistedAddonDescriptor
import com.novatv.app.data.model.PersistedCatalogDto
import com.novatv.app.data.model.PersistedResourceDto
import com.novatv.app.data.model.StremioCatalogDef
import com.novatv.app.data.model.StremioManifest
import com.novatv.app.data.model.StremioMetaItem
import com.novatv.app.data.model.StremioResourceDef
import com.novatv.app.data.model.StremioStreamOption
import com.novatv.app.network.addons.StremioAddonClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class AddonStreamsLookupResult(
    val streams: List<StremioStreamOption> = emptyList(),
    val providerErrors: List<String> = emptyList()
)

data class AddonSubtitlesLookupResult(
    val tracks: List<ExternalSubtitleTrack> = emptyList(),
    val providerErrors: List<String> = emptyList()
)

interface AddonRepository {
    fun observeAddons(): Flow<List<InstalledAddon>>
    suspend fun addAddon(rawUrl: String): Result<InstalledAddon>
    suspend fun refreshAddon(addonUrl: String): Result<InstalledAddon>
    suspend fun setAddonEnabled(addonUrl: String, enabled: Boolean)
    suspend fun removeAddon(addonUrl: String)

    suspend fun queryCatalog(
        addonUrl: String,
        type: String,
        catalogId: String,
        search: String? = null,
        genre: String? = null
    ): Result<List<StremioMetaItem>>

    suspend fun fetchMetaForTitle(
        type: String,
        candidateIds: List<String>
    ): StremioMetaItem?

    suspend fun fetchStreamsForTitle(
        type: String,
        candidateIds: List<String>
    ): AddonStreamsLookupResult

    suspend fun fetchSubtitlesForTitle(
        type: String,
        candidateIds: List<String>
    ): AddonSubtitlesLookupResult
}

/**
 * Room-backed repository managing user-added Stremio addons.
 * Zero hardcoded providers; every addon failure is isolated so other NOVA TV modules stay healthy.
 */
class RoomAddonRepository(
    private val dao: NovaDao,
    private val client: StremioAddonClient,
    private val clockMs: () -> Long = System::currentTimeMillis
) : AddonRepository {

    private val json = Json { ignoreUnknownKeys = true }

    override fun observeAddons(): Flow<List<InstalledAddon>> =
        dao.observeAddons().map { entities -> entities.map { it.toDomain() } }

    override suspend fun addAddon(rawUrl: String): Result<InstalledAddon> = withContext(Dispatchers.IO) {
        val result = client.fetchManifest(rawUrl)
        result.fold(
            onSuccess = { (baseUrl, manifest) ->
                val existing = dao.getAddon(baseUrl)
                val entity = manifest.toEntity(
                    baseUrl = baseUrl,
                    isEnabled = existing?.isEnabled ?: true,
                    checkedAt = clockMs(),
                    lastError = null
                )
                dao.upsertAddon(entity)
                Result.success(entity.toDomain())
            },
            onFailure = { error ->
                Result.failure(error)
            }
        )
    }

    override suspend fun refreshAddon(addonUrl: String): Result<InstalledAddon> = withContext(Dispatchers.IO) {
        val existing = dao.getAddon(addonUrl)
            ?: return@withContext Result.failure(IllegalStateException("Addon not found."))

        val result = client.fetchManifest(addonUrl)
        result.fold(
            onSuccess = { (baseUrl, manifest) ->
                val updated = manifest.toEntity(
                    baseUrl = baseUrl,
                    isEnabled = existing.isEnabled,
                    checkedAt = clockMs(),
                    lastError = null
                )
                dao.upsertAddon(updated)
                Result.success(updated.toDomain())
            },
            onFailure = { err ->
                val failed = existing.copy(
                    lastCheckedEpochMs = clockMs(),
                    lastError = err.message ?: "Addon manifest unavailable."
                )
                dao.upsertAddon(failed)
                Result.failure(err)
            }
        )
    }

    override suspend fun setAddonEnabled(addonUrl: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        dao.setAddonEnabled(addonUrl, enabled)
    }

    override suspend fun removeAddon(addonUrl: String) = withContext(Dispatchers.IO) {
        dao.deleteAddon(addonUrl)
    }

    override suspend fun queryCatalog(
        addonUrl: String,
        type: String,
        catalogId: String,
        search: String?,
        genre: String?
    ): Result<List<StremioMetaItem>> = withContext(Dispatchers.IO) {
        client.fetchCatalog(
            baseUrl = addonUrl,
            type = type,
            catalogId = catalogId,
            search = search,
            genre = genre
        )
    }

    override suspend fun fetchMetaForTitle(
        type: String,
        candidateIds: List<String>
    ): StremioMetaItem? = withContext(Dispatchers.IO) {
        if (candidateIds.isEmpty()) return@withContext null
        val enabled = dao.getEnabledAddons()
            .map { it.toDomain() }
            .filter { it.supportsResource("meta", type) }

        for (addon in enabled) {
            val matchingIds = pickCompatibleIds(addon, "meta", type, candidateIds)
            for (matchingId in matchingIds) {
                val meta = client.fetchMeta(addon.addonUrl, type, matchingId).getOrNull()
                if (meta != null) return@withContext meta
            }
        }
        null
    }

    override suspend fun fetchStreamsForTitle(
        type: String,
        candidateIds: List<String>
    ): AddonStreamsLookupResult = withContext(Dispatchers.IO) {
        if (candidateIds.isEmpty()) return@withContext AddonStreamsLookupResult()
        val streamAddons = dao.getEnabledAddons()
            .map { it.toDomain() }
            .filter { it.supportsResource("stream", type) }

        if (streamAddons.isEmpty()) return@withContext AddonStreamsLookupResult()

        val errors = mutableListOf<String>()
        val results = supervisorScope {
            streamAddons.map { addon ->
                async {
                    val compatibleIds = pickCompatibleIds(addon, "stream", type, candidateIds)
                    if (compatibleIds.isEmpty()) {
                        return@async Result.success(emptyList())
                    }
                    var lastFailure: Throwable? = null
                    for (targetId in compatibleIds) {
                        val res = client.fetchStreams(
                            baseUrl = addon.addonUrl,
                            addonId = addon.manifestId,
                            addonName = addon.name,
                            type = type,
                            id = targetId
                        )
                        if (res.isSuccess) {
                            val list = res.getOrDefault(emptyList())
                            if (list.isNotEmpty()) {
                                return@async Result.success(list)
                            }
                        } else {
                            lastFailure = res.exceptionOrNull()
                        }
                    }
                    if (lastFailure != null) {
                        synchronized(errors) {
                            errors.add("${addon.name}: ${lastFailure.message ?: "Unavailable"}")
                        }
                        Result.failure(lastFailure)
                    } else {
                        Result.success(emptyList())
                    }
                }
            }.awaitAll()
        }

        val collected = results
            .flatMap { it.getOrDefault(emptyList()) }
            .distinctBy { it.streamUrl }

        AddonStreamsLookupResult(
            streams = collected,
            providerErrors = errors
        )
    }

    override suspend fun fetchSubtitlesForTitle(
        type: String,
        candidateIds: List<String>
    ): AddonSubtitlesLookupResult = withContext(Dispatchers.IO) {
        if (candidateIds.isEmpty()) return@withContext AddonSubtitlesLookupResult()
        val subtitleAddons = dao.getEnabledAddons()
            .map { it.toDomain() }
            .filter { it.supportsResource("subtitles", type) }

        if (subtitleAddons.isEmpty()) return@withContext AddonSubtitlesLookupResult()

        val errors = mutableListOf<String>()
        val results = supervisorScope {
            subtitleAddons.map { addon ->
                async {
                    val compatibleIds = pickCompatibleIds(addon, "subtitles", type, candidateIds)
                    if (compatibleIds.isEmpty()) {
                        return@async Result.success(emptyList())
                    }
                    var lastFailure: Throwable? = null
                    for (targetId in compatibleIds) {
                        val res = client.fetchSubtitles(
                            baseUrl = addon.addonUrl,
                            addonName = addon.name,
                            type = type,
                            id = targetId
                        )
                        if (res.isSuccess) {
                            val list = res.getOrDefault(emptyList())
                            if (list.isNotEmpty()) {
                                return@async Result.success(list)
                            }
                        } else {
                            lastFailure = res.exceptionOrNull()
                        }
                    }
                    if (lastFailure != null) {
                        synchronized(errors) {
                            errors.add("${addon.name}: ${lastFailure.message ?: "Unavailable"}")
                        }
                        Result.failure(lastFailure)
                    } else {
                        Result.success(emptyList())
                    }
                }
            }.awaitAll()
        }

        val tracks = results
            .flatMap { it.getOrDefault(emptyList()) }
            .distinctBy { it.url }

        AddonSubtitlesLookupResult(
            tracks = tracks,
            providerErrors = errors
        )
    }

    private fun pickCompatibleIds(
        addon: InstalledAddon,
        resourceName: String = "stream",
        mediaType: String? = null,
        candidateIds: List<String>
    ): List<String> {
        val cleaned = candidateIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleaned.isEmpty()) return emptyList()

        val resourcePrefixes = addon.resources
            .firstOrNull {
                it.name.equals(resourceName, ignoreCase = true) &&
                    (mediaType == null || it.types.isEmpty() || it.types.any { t -> t.equals(mediaType, ignoreCase = true) })
            }
            ?.idPrefixes
            .orEmpty()
        val prefixes = (resourcePrefixes + addon.idPrefixes).distinct()
        if (prefixes.isEmpty()) return cleaned
        return cleaned.filter { id ->
            prefixes.any { prefix -> id.startsWith(prefix, ignoreCase = true) }
        }
    }

    private fun StremioManifest.toEntity(
        baseUrl: String,
        isEnabled: Boolean,
        checkedAt: Long,
        lastError: String?
    ): StremioAddonEntity {
        val descriptor = PersistedAddonDescriptor(
            resources = resources.map {
                PersistedResourceDto(name = it.name, types = it.types, idPrefixes = it.idPrefixes)
            },
            types = types,
            catalogs = catalogs.map {
                PersistedCatalogDto(
                    type = it.type,
                    id = it.id,
                    name = it.name,
                    genres = it.genres,
                    supportsSearch = it.supportsSearch
                )
            },
            idPrefixes = idPrefixes
        )
        return StremioAddonEntity(
            addonUrl = baseUrl,
            manifestId = id,
            name = name,
            version = version,
            description = description,
            logoUrl = logoUrl,
            isEnabled = isEnabled,
            descriptorJson = json.encodeToString(descriptor),
            lastCheckedEpochMs = checkedAt,
            lastError = lastError
        )
    }

    private fun StremioAddonEntity.toDomain(): InstalledAddon {
        val descriptor = runCatching {
            json.decodeFromString<PersistedAddonDescriptor>(descriptorJson)
        }.getOrDefault(PersistedAddonDescriptor())

        return InstalledAddon(
            addonUrl = addonUrl,
            manifestId = manifestId,
            name = name,
            version = version,
            description = description,
            logoUrl = logoUrl,
            isEnabled = isEnabled,
            resources = descriptor.resources.map {
                StremioResourceDef(name = it.name, types = it.types, idPrefixes = it.idPrefixes)
            },
            types = descriptor.types,
            catalogs = descriptor.catalogs.map {
                StremioCatalogDef(
                    type = it.type,
                    id = it.id,
                    name = it.name,
                    genres = it.genres,
                    supportsSearch = it.supportsSearch
                )
            },
            idPrefixes = descriptor.idPrefixes,
            lastCheckedEpochMs = lastCheckedEpochMs,
            lastError = lastError
        )
    }
}
