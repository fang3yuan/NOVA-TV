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

        val languagesParam = if (preferArabic) "ar,en" else "en,ar"
        val typeParam = if (mediaType == MediaType.MOVIE) "movie" else "episode"

        if (networkClient.hasOpenSubtitlesCredentials()) {
            try {
                val response = openSubtitlesApi.searchSubtitles(
                    tmdbId = tmdbId.takeIf { it > 0 },
                    query = query.takeIf { it.isNotBlank() },
                    languages = languagesParam,
                    type = typeParam,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber
                )

                // Preference means rank Arabic first, not hide every non-Arabic fallback.
                val candidateEntries = response.data
                    .sortedByDescending { it.attributes.language.startsWith("ar", ignoreCase = true) }
                    .take(5)
                for (entry in candidateEntries) {
                    val file = entry.attributes.files.firstOrNull() ?: continue
                    val download = openSubtitlesApi.requestDownloadLink(
                        OpenSubtitlesDownloadRequest(fileId = file.fileId)
                    )
                    val link = download.link?.takeIf { it.isNotBlank() } ?: continue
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
                            url = link,
                            format = SubtitleFormat.inferFromUrl(link),
                            providerName = "OpenSubtitles",
                            isRtl = lang.startsWith("ar", ignoreCase = true)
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

        val deduped = collected.distinctBy { it.url }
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
                val rawText = if (track.url.startsWith("asset:///")) {
                    val assetName = track.url.removePrefix("asset:///")
                    context.assets.open(assetName).use { SubtitleCueParser.decode(it.readBytes()) }
                } else {
                    if (!track.url.startsWith("https://") && !track.url.startsWith("http://")) {
                        throw IOException("Unsupported subtitle URL scheme.")
                    }
                    val request = Request.Builder().url(track.url).build()
                    rawOkHttpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IOException("Failed to fetch subtitle (HTTP ${response.code}).")
                        }
                        val body = response.body ?: throw IOException("Subtitle response was empty.")
                    val charsetName = body.contentType()?.charset(Charsets.UTF_8)?.name()
                    SubtitleCueParser.decode(body.bytes(), charsetName)
                    }
                }
                SubtitleCueParser.parse(rawText, track.format)
            }
        }
}
