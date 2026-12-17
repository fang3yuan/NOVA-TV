package com.novatv.app.network.subtitles

import com.novatv.app.data.model.ExternalSubtitleTrack
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.SubtitleFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

@Serializable
data class AddonSubtitleResponseDto(
    val subtitles: List<AddonSubtitleItemDto> = emptyList()
)

@Serializable
data class AddonSubtitleItemDto(
    val id: String = "",
    val url: String = "",
    val lang: String = "",
    val label: String? = null
)

/**
 * Client for compatible Stremio-protocol subtitle addons:
 *   GET {addonBaseUrl}/subtitles/{movie|series}/{id}.json
 */
class CompatibleSubtitleAddonClient(
    private val okHttpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchSubtitles(
        addonBaseUrl: String,
        tmdbId: Int,
        mediaType: MediaType,
        seasonNumber: Int?,
        episodeNumber: Int?
    ): List<ExternalSubtitleTrack> = withContext(Dispatchers.IO) {
        val cleanBase = addonBaseUrl.trim().removeSuffix("/")
        if (cleanBase.isEmpty()) return@withContext emptyList()
        if (!cleanBase.startsWith("https://") && !cleanBase.startsWith("http://")) {
            throw IOException("Subtitle addon URL must use http:// or https://")
        }

        val typeSegment = if (mediaType == MediaType.MOVIE) "movie" else "series"
        val idSegment = if (mediaType == MediaType.SERIES && seasonNumber != null && episodeNumber != null) {
            "tmdb:$tmdbId:$seasonNumber:$episodeNumber"
        } else {
            "tmdb:$tmdbId"
        }

        val url = "$cleanBase/subtitles/$typeSegment/$idSegment.json"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Subtitle addon returned HTTP ${response.code}")
            }
            val body = response.body?.string().orEmpty()
            val parsed = json.decodeFromString<AddonSubtitleResponseDto>(body)
            parsed.subtitles
                .filter { it.url.startsWith("http://") || it.url.startsWith("https://") }
                .mapIndexed { index, dto ->
                    val lang = dto.lang.ifBlank { "und" }
                    val displayLang = if (lang.startsWith("ar", ignoreCase = true)) "العربية ($lang)" else lang.uppercase()
                    ExternalSubtitleTrack(
                        id = dto.id.ifBlank { "addon_${index}_$lang" },
                        label = dto.label?.takeIf { it.isNotBlank() } ?: "$displayLang · Addon",
                        languageCode = lang,
                        url = dto.url,
                        format = SubtitleFormat.inferFromUrl(dto.url),
                        providerName = "Subtitle Addon",
                        isRtl = lang.startsWith("ar", ignoreCase = true)
                    )
                }
        }
    }
}
