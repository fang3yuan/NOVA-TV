package com.novatv.app.data.repository

import android.content.Context
import com.novatv.app.data.model.ExternalSubtitleTrack
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.SubtitleFormat
import com.novatv.app.network.NetworkClient
import com.novatv.app.network.subtitles.CompatibleSubtitleAddonClient
import com.novatv.app.network.subtitles.MissingOpenSubtitlesCredentialsException
import com.novatv.app.network.subtitles.OpenSubtitlesApiService
import com.novatv.app.network.subtitles.OpenSubtitlesDownloadRequest
import com.novatv.app.player.subtitles.SubtitleCueParser
import com.novatv.app.player.subtitles.TimedSubtitleCue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException
import java.io.IOException

sealed interface SubtitleProviderResult {
    data class Available(val tracks: List<ExternalSubtitleTrack>) : SubtitleProviderResult
    data object NoResults : SubtitleProviderResult
    data object MissingCredentials : SubtitleProviderResult
    data class Error(val message: String) : SubtitleProviderResult
}

interface SubtitleRepository {
    suspend fun searchProviderSubtitles(
        tmdbId: Int,
        query: String,
        mediaType: MediaType,
        seasonNumber: Int?,
        episodeNumber: Int?,
        preferArabic: Boolean,
        addonBaseUrl: String
    ): SubtitleProviderResult

    suspend fun loadSubtitleCues(track: ExternalSubtitleTrack): Result<List<TimedSubtitleCue>>
}

class RemoteSubtitleRepository(
    private val context: Context,
    private val openSubtitlesApi: OpenSubtitlesApiService,
    private val addonClient: CompatibleSubtitleAddonClient,
    private val rawOkHttpClient: OkHttpClient,
    private val networkClient: NetworkClient,
    private val addonRepository: AddonRepository? = null
) : SubtitleRepository {

    override suspend fun searchProviderSubtitles(
        tmdbId: Int,
        query: String,
        mediaType: MediaType,
        seasonNumber: Int?,
        episodeNumber: Int?,
        preferArabic: Boolean,
        addonBaseUrl: String
    ): SubtitleProviderResult {
        val collected = mutableListOf<ExternalSubtitleTrack>()
        var openSubtitlesMissingCreds = false
        var hasAnyAddonProvider = addonBaseUrl.isNotBlank()
        var lastError: String? = null

        val typeParam = if (mediaType == MediaType.MOVIE) "movie" else "episode"

        if (networkClient.hasOpenSubtitlesCredentials()) {
            try {
                var rawEntries = if (preferArabic) {
                    openSubtitlesApi.searchSubtitles(
                        tmdbId = tmdbId.takeIf { it > 0 },
                        query = query.takeIf { it.isNotBlank() },
                        languages = "ar",
                        type = typeParam,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber
                    ).data
                } else {
                    emptyList()
                }
                if (rawEntries.isEmpty()) {
                    rawEntries = openSubtitlesApi.searchSubtitles(
                        tmdbId = tmdbId.takeIf { it > 0 },
                        query = query.takeIf { it.isNotBlank() },
                        languages = if (preferArabic) "ar,en" else "en,ar",
                        type = typeParam,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber
                    ).data
                }

                // Rank Arabic first, keep up to 10 results, and never abort the whole loop if one file download fails.
                val candidateEntries = rawEntries
                    .sortedByDescending { it.attributes.language.startsWith("ar", ignoreCase = true) }
                    .take(10)
                candidateEntries.forEachIndexed { index, entry ->
                    val file = entry.attributes.files.firstOrNull() ?: return@forEachIndexed
                    val eagerLink = if (index < 2) {
                        runCatching {
                            openSubtitlesApi.requestDownloadLink(
                                OpenSubtitlesDownloadRequest(fileId = file.fileId)
                            ).link?.takeIf { it.isNotBlank() }
                        }.getOrNull()
                    } else {
                        null
                    }
                    val lang = entry.attributes.language.ifBlank { "en" }
                    val labelPrefix = if (lang.startsWith("ar", ignoreCase = true)) {
                        "العربية"
                    } else {
                        lang.uppercase()
                    }
                    val releaseNote = entry.attributes.release?.takeIf { it.isNotBlank() }
                        ?: file.fileName
                        ?: "OpenSubtitles"

                    collected.add(
                        ExternalSubtitleTrack(
                            id = "os_${entry.id}_${file.fileId}",
                            label = "$labelPrefix · $releaseNote",
                            languageCode = lang,
                            url = eagerLink.orEmpty(),
                            format = if (!eagerLink.isNullOrBlank()) SubtitleFormat.inferFromUrl(eagerLink) else SubtitleFormat.SRT,
                            providerName = "OpenSubtitles",
                            isRtl = lang.startsWith("ar", ignoreCase = true),
                            fileId = file.fileId
                        )
                    )
                }
            } catch (e: MissingOpenSubtitlesCredentialsException) {
                openSubtitlesMissingCreds = true
            } catch (e: HttpException) {
                lastError = "OpenSubtitles returned HTTP ${e.code()}."
            } catch (e: IOException) {
                lastError = "Unable to reach OpenSubtitles."
            }
        } else {
            openSubtitlesMissingCreds = true
        }

        if (addonBaseUrl.isNotBlank()) {
            try {
                val addonTracks = addonClient.fetchSubtitles(
                    addonBaseUrl = addonBaseUrl,
                    tmdbId = tmdbId,
                    mediaType = mediaType,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber
                )
                collected.addAll(addonTracks)
            } catch (e: IOException) {
                if (lastError == null) {
                    lastError = e.message ?: "Subtitle addon request failed."
                }
            }
        }

        if (addonRepository != null && tmdbId > 0) {
            val stremioType = if (mediaType == MediaType.MOVIE) "movie" else "series"
            val idCandidate = if (mediaType == MediaType.SERIES && seasonNumber != null && episodeNumber != null) {
                "tmdb:$tmdbId:$seasonNumber:$episodeNumber"
            } else {
                "tmdb:$tmdbId"
            }
            val lookup = addonRepository.fetchSubtitlesForTitle(
                type = stremioType,
                candidateIds = listOf(idCandidate, "tmdb:$tmdbId")
            )
            if (lookup.tracks.isNotEmpty() || lookup.providerErrors.isNotEmpty()) {
                hasAnyAddonProvider = true
            }
            collected.addAll(lookup.tracks)
            if (lastError == null && lookup.providerErrors.isNotEmpty()) {
                lastError = lookup.providerErrors.first()
            }
        }

        val deduped = collected.distinctBy { it.id.ifBlank { it.url } }
        val sorted = if (preferArabic) {
            deduped.sortedByDescending { it.languageCode.startsWith("ar", ignoreCase = true) }
        } else {
            deduped
        }

        return when {
            sorted.isNotEmpty() -> SubtitleProviderResult.Available(sorted)
            openSubtitlesMissingCreds && !hasAnyAddonProvider -> SubtitleProviderResult.MissingCredentials
            lastError != null -> SubtitleProviderResult.Error(lastError)
            else -> SubtitleProviderResult.NoResults
        }
    }

    override suspend fun loadSubtitleCues(track: ExternalSubtitleTrack): Result<List<TimedSubtitleCue>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolvedUrl = if (track.url.isNotBlank()) {
                    track.url
                } else if (track.fileId != null && networkClient.hasOpenSubtitlesCredentials()) {
                    val download = openSubtitlesApi.requestDownloadLink(
                        OpenSubtitlesDownloadRequest(fileId = track.fileId)
                    )
                    download.link?.takeIf { it.isNotBlank() }
                        ?: throw IOException("تعذر الحصول على رابط تحميل الترجمة من OpenSubtitles.")
                } else {
                    throw IOException("لا يوجد رابط صالح لملف الترجمة.")
                }

                val effectiveFormat = if (track.url.isBlank()) {
                    SubtitleFormat.inferFromUrl(resolvedUrl)
                } else {
                    track.format
                }

                val rawText = if (resolvedUrl.startsWith("asset:///")) {
                    val assetName = resolvedUrl.removePrefix("asset:///")
                    context.assets.open(assetName).use { SubtitleCueParser.decode(it.readBytes()) }
                } else {
                    if (!resolvedUrl.startsWith("https://") && !resolvedUrl.startsWith("http://")) {
                        throw IOException("Unsupported subtitle URL scheme.")
                    }
                    val request = Request.Builder().url(resolvedUrl).build()
                    rawOkHttpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IOException("Failed to fetch subtitle (HTTP ${response.code}).")
                        }
                        val body = response.body ?: throw IOException("Subtitle response was empty.")
                        val charsetName = body.contentType()?.charset(Charsets.UTF_8)?.name()
                        SubtitleCueParser.decode(body.bytes(), charsetName)
                    }
                }
                SubtitleCueParser.parse(rawText, effectiveFormat)
            }
        }
}
