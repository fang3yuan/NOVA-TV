package com.novatv.app.network.iptv

import com.novatv.app.data.local.CachedCatalogEntity
import com.novatv.app.data.local.NovaDao
import com.novatv.app.data.model.IptvChannelCategory
import com.novatv.app.data.model.IptvOrgCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class IptvOrgChannelDto(
    val id: String = "",
    val name: String = "",
    val country: String = "",
    val categories: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val logo: String? = null,
    @SerialName("is_nsfw") val isNsfw: Boolean = false
)

data class ChannelDirectoryMeta(
    val id: String,
    val name: String,
    val country: String,
    val primaryLanguage: String,
    val primaryCategory: IptvChannelCategory?,
    val logoUrl: String?
)

/**
 * Fetches & caches official IPTV-org channel directory metadata (`channels.json`) in Room
 * so playlists missing `tvg-country`, `tvg-language`, or `tvg-logo` are enriched without UI lag.
 */
class IptvMetadataService(
    private val okHttpClient: OkHttpClient,
    private val dao: NovaDao
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Volatile
    private var memoryCache: Map<String, ChannelDirectoryMeta>? = null

    suspend fun getDirectoryMetadata(): Map<String, ChannelDirectoryMeta> = withContext(Dispatchers.IO) {
        memoryCache?.let { return@withContext it }

        val now = System.currentTimeMillis()
        val cached = dao.getCacheEntry(CACHE_KEY)
        if (cached != null && now - cached.cachedAtEpochMs <= CACHE_TTL_MS) {
            val parsed = runCatching { decodeMetaMap(cached.payloadJson) }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                memoryCache = parsed
                return@withContext parsed
            }
        }

        val fetchedRaw = runCatching {
            val req = Request.Builder().url(IptvOrgCatalog.CHANNELS_API_URL).build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()

        if (!fetchedRaw.isNullOrBlank()) {
            val parsed = runCatching { decodeMetaMap(fetchedRaw) }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                dao.upsertCacheEntry(
                    CachedCatalogEntity(
                        cacheKey = CACHE_KEY,
                        payloadJson = fetchedRaw,
                        cachedAtEpochMs = now
                    )
                )
                memoryCache = parsed
                return@withContext parsed
            }
        }

        if (cached != null) {
            val stale = runCatching { decodeMetaMap(cached.payloadJson) }.getOrNull()
            if (!stale.isNullOrEmpty()) {
                memoryCache = stale
                return@withContext stale
            }
        }

        emptyMap()
    }

    private fun decodeMetaMap(rawJson: String): Map<String, ChannelDirectoryMeta> {
        val dtos = json.decodeFromString<List<IptvOrgChannelDto>>(rawJson)
        val map = HashMap<String, ChannelDirectoryMeta>(dtos.size)
        for (dto in dtos) {
            if (dto.id.isBlank() || dto.isNsfw) continue
            val cat = dto.categories.firstOrNull()?.let { IptvChannelCategory.fromRaw(it, dto.name) }
            val lang = dto.languages.firstOrNull()?.uppercase().orEmpty()
            map[dto.id.lowercase()] = ChannelDirectoryMeta(
                id = dto.id,
                name = dto.name,
                country = dto.country.uppercase(),
                primaryLanguage = lang,
                primaryCategory = cat,
                logoUrl = dto.logo?.takeIf { it.startsWith("http") }
            )
        }
        return map
    }

    companion object {
        private const val CACHE_KEY = "iptv_org_channels_directory_v1"
        private const val CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    }
}
