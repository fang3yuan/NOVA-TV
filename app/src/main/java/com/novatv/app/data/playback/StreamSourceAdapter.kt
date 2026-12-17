package com.novatv.app.data.playback

import com.novatv.app.data.model.CanonicalMediaRequest
import com.novatv.app.data.model.IptvChannelCategory
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.StreamCandidate
import com.novatv.app.data.model.StreamFormat
import com.novatv.app.data.model.StreamSourceType
import com.novatv.app.data.model.VideoCodecType
import com.novatv.app.data.model.VideoResolutionTier
import com.novatv.app.data.repository.AddonRepository
import com.novatv.app.data.repository.IptvRepository
import com.novatv.app.data.repository.XtreamRepository
import com.novatv.app.network.addons.StremioAddonClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.supervisorScope
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs

data class AdapterResolutionOutput(
    val adapterName: String,
    val candidates: List<StreamCandidate> = emptyList(),
    val errorMessage: String? = null
)

/**
 * Modular source adapter interface for Find & Play.
 * Implementations query a single legitimate source category concurrently and isolate failures.
 */
interface StreamSourceAdapter {
    val adapterName: String
    suspend fun resolve(request: CanonicalMediaRequest): AdapterResolutionOutput
}

class StremioStreamSourceAdapter(
    private val addonRepository: AddonRepository,
    private val okHttpClient: OkHttpClient? = null
) : StreamSourceAdapter {
    override val adapterName: String = "Stremio Addons"

    override suspend fun resolve(request: CanonicalMediaRequest): AdapterResolutionOutput {
        val candidateIds = request.toCanonicalCandidateIds()
        if (candidateIds.isEmpty()) {
            return AdapterResolutionOutput(
                adapterName = adapterName,
                candidates = emptyList(),
                errorMessage = if (request.mediaType == MediaType.SERIES) {
                    "Episode number and season number are required for series stream discovery."
                } else {
                    "No canonical movie ID available for addon stream discovery."
                }
            )
        }

        return runCatching {
            val lookup = addonRepository.fetchStreamsForTitle(
                type = request.stremioType,
                candidateIds = candidateIds
            )
            val rawMapped = lookup.streams.mapIndexed { idx, opt ->
                StreamMetadataParser.fromStremioStream(opt, idx)
            }
            val verified = resolveHostersAndProbe(rawMapped, okHttpClient)
            AdapterResolutionOutput(
                adapterName = adapterName,
                candidates = verified,
                errorMessage = lookup.providerErrors.firstOrNull()
            )
        }.getOrElse { err ->
            AdapterResolutionOutput(
                adapterName = adapterName,
                candidates = emptyList(),
                errorMessage = err.message ?: "Stremio addon lookup failed."
            )
        }
    }
}

/**
 * Built-in OpenStream Stremio presets (HdHub, YaStream) with HosterExtractors & Range Probe.
 */
class OpenStreamPresetAdapter(
    private val addonClient: StremioAddonClient,
    private val okHttpClient: OkHttpClient
) : StreamSourceAdapter {
    override val adapterName: String = "OpenStream Presets"

    override suspend fun resolve(request: CanonicalMediaRequest): AdapterResolutionOutput {
        val candidateIds = request.toCanonicalCandidateIds()
        if (candidateIds.isEmpty()) return AdapterResolutionOutput(adapterName = adapterName)

        return runCatching {
            val collected = supervisorScope {
                OpenStreamCatalog.stremioPresets.map { preset ->
                    async {
                        val baseUrl = preset.manifestUrl.removeSuffix("/manifest.json").trimEnd('/')
                        for (id in candidateIds) {
                            val opts = addonClient.fetchStreams(
                                baseUrl = baseUrl,
                                addonId = preset.id,
                                addonName = preset.name,
                                type = request.stremioType,
                                id = id
                            ).getOrDefault(emptyList())
                            if (opts.isNotEmpty()) {
                                val mapped = opts.mapIndexed { idx, opt ->
                                    StreamMetadataParser.fromStremioStream(opt, idx)
                                }
                                val verified = resolveHostersAndProbe(mapped, okHttpClient)
                                if (verified.isNotEmpty()) return@async verified
                            }
                        }
                        emptyList()
                    }
                }.awaitAll().flatten()
            }
            AdapterResolutionOutput(adapterName = adapterName, candidates = collected)
        }.getOrElse { err ->
            AdapterResolutionOutput(
                adapterName = adapterName,
                errorMessage = err.message ?: "OpenStream presets unavailable."
            )
        }
    }
}

/**
 * Curated OpenStream cloud web player routes (VidLink, Videasy, VidFast, VidRock, VidZee, VidPlus, VidJoy).
 * Enforces strict Movie or Season+Episode TMDB identifiers. Never acts as an episode substitute.
 */
class OpenStreamWebEmbedAdapter : StreamSourceAdapter {
    override val adapterName: String = "OpenStream Cloud Players"

    override suspend fun resolve(request: CanonicalMediaRequest): AdapterResolutionOutput {
        if (request.tmdbId <= 0) return AdapterResolutionOutput(adapterName = adapterName)
        if (request.mediaType == MediaType.SERIES && !request.hasValidEpisodeIdentity) {
            return AdapterResolutionOutput(adapterName = adapterName)
        }

        val candidates = OpenStreamCatalog.webRoutes.mapNotNull { route ->
            val embedUrl = route.buildUrl(request) ?: return@mapNotNull null
            if (!OpenStreamCatalog.isAllowedWebEmbedUrl(embedUrl)) return@mapNotNull null
            StreamCandidate(
                id = "openstream_embed_${route.id}_${request.mediaKey}",
                sourceType = StreamSourceType.WEB_EMBED,
                providerName = route.name,
                title = "${route.name} — تشغيل سحابي تلقائي",
                subtitle = route.descriptionAr,
                streamUrl = embedUrl,
                format = StreamFormat.HLS,
                isAdaptive = true,
                resolution = VideoResolutionTier.FHD_1080P,
                codec = VideoCodecType.H264,
                isHttps = true,
                availabilityScore = (40 - route.priority * 3).coerceAtLeast(10),
                isEmbed = true
            )
        }
        return AdapterResolutionOutput(adapterName = adapterName, candidates = candidates)
    }
}

internal suspend fun resolveHostersAndProbe(
    candidates: List<StreamCandidate>,
    okHttpClient: OkHttpClient?
): List<StreamCandidate> {
    if (okHttpClient == null || candidates.isEmpty()) return candidates

    val expanded = mutableListOf<StreamCandidate>()
    for (cand in candidates.take(12)) {
        val family = HosterExtractors.detectHoster(cand.streamUrl)
        if (family != null) {
            val extracted = runCatching {
                val reqBuilder = Request.Builder().url(cand.streamUrl)
                cand.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) emptyList()
                    else {
                        val finalUrl = resp.request.url.toString()
                        val html = resp.body?.string().orEmpty()
                        HosterExtractors.extractFromHtml(family, finalUrl, html)
                    }
                }
            }.getOrDefault(emptyList())

            if (extracted.isNotEmpty()) {
                extracted.forEachIndexed { idx, ex ->
                    val mergedHeaders = cand.headers + ex.headers
                    expanded += cand.copy(
                        id = "${cand.id}_host_$idx",
                        providerName = "${cand.providerName} · ${ex.host.name}",
                        streamUrl = ex.url,
                        format = if (ex.isHls) StreamFormat.HLS else StreamMetadataParser.inferFormat(ex.url),
                        isAdaptive = ex.isHls,
                        userAgent = mergedHeaders["User-Agent"] ?: cand.userAgent,
                        headers = mergedHeaders
                    )
                }
                continue
            }
        }
        expanded += cand
    }

    return supervisorScope {
        expanded.take(10).map { item ->
            async {
                val ok = StreamProbeHelper.probePlayableRangeHead(okHttpClient, item.streamUrl, item.headers)
                if (ok) item else null
            }
        }.awaitAll().filterNotNull()
    }
}

class XtreamStreamSourceAdapter(
    private val xtreamRepository: XtreamRepository
) : StreamSourceAdapter {
    override val adapterName: String = "Xtream Codes VOD"

    override suspend fun resolve(request: CanonicalMediaRequest): AdapterResolutionOutput {
        val state = xtreamRepository.state.value
        if (!state.isConfigured || !state.isEnabled) {
            return AdapterResolutionOutput(adapterName = adapterName)
        }

        return runCatching {
            val targetNorm = normalizeTitle(request.title)
            if (targetNorm.isBlank()) {
                return@runCatching AdapterResolutionOutput(adapterName = adapterName)
            }

            if (request.mediaType == MediaType.MOVIE) {
                val vodList = xtreamRepository.getVodCatalog().getOrElse { err ->
                    return@runCatching AdapterResolutionOutput(
                        adapterName = adapterName,
                        errorMessage = err.message ?: "Xtream VOD lookup failed."
                    )
                }
                val matched = vodList.filter { item ->
                    titlesMatch(targetNorm, request.releaseYear, item.name)
                }.map { vod ->
                    val ext = vod.containerExtension.uppercase().ifBlank { "STREAM" }
                    val metaText = "${vod.name} ${vod.containerExtension} ${vod.streamUrl}"
                    StreamCandidate(
                        id = "xtream_vod_${vod.streamId}",
                        sourceType = StreamSourceType.XTREAM_VOD,
                        providerName = "Xtream VOD",
                        title = "${vod.name} ($ext)",
                        subtitle = vod.categoryName.ifBlank { "Authorized Xtream Server" },
                        streamUrl = vod.streamUrl,
                        format = StreamMetadataParser.inferFormat(vod.streamUrl),
                        isAdaptive = StreamMetadataParser.isAdaptiveStream(
                            StreamMetadataParser.inferFormat(vod.streamUrl),
                            vod.streamUrl,
                            metaText
                        ),
                        resolution = StreamMetadataParser.parseResolution(metaText),
                        codec = StreamMetadataParser.parseCodec(metaText),
                        hdrProfile = StreamMetadataParser.parseHdrProfile(metaText),
                        isHttps = vod.streamUrl.startsWith("https://", ignoreCase = true),
                        availabilityScore = 110
                    )
                }
                AdapterResolutionOutput(adapterName = adapterName, candidates = matched)
            } else {
                if (!request.hasValidEpisodeIdentity) {
                    return@runCatching AdapterResolutionOutput(adapterName = adapterName)
                }
                val seriesList = xtreamRepository.getSeriesCatalog().getOrElse { err ->
                    return@runCatching AdapterResolutionOutput(
                        adapterName = adapterName,
                        errorMessage = err.message ?: "Xtream Series lookup failed."
                    )
                }
                val matchedSeries = seriesList.filter { ser ->
                    titlesMatch(targetNorm, request.releaseYear, ser.name)
                }.take(3)

                val episodes = mutableListOf<StreamCandidate>()
                for (series in matchedSeries) {
                    val eps = xtreamRepository.getSeriesEpisodes(series.seriesId).getOrDefault(emptyList())
                    eps.filter {
                        it.seasonNumber == request.seasonNumber && it.episodeNumber == request.episodeNumber
                    }.forEach { ep ->
                        val metaText = "${series.name} ${ep.title} ${ep.containerExtension} ${ep.streamUrl}"
                        episodes += StreamCandidate(
                            id = "xtream_ep_${series.seriesId}_${ep.seasonNumber}_${ep.episodeNumber}_${ep.id}",
                            sourceType = StreamSourceType.XTREAM_SERIES,
                            providerName = "Xtream Series",
                            title = "S${ep.seasonNumber} E${ep.episodeNumber} · ${ep.title}",
                            subtitle = series.name,
                            streamUrl = ep.streamUrl,
                            format = StreamMetadataParser.inferFormat(ep.streamUrl),
                            isAdaptive = StreamMetadataParser.isAdaptiveStream(
                                StreamMetadataParser.inferFormat(ep.streamUrl),
                                ep.streamUrl,
                                metaText
                            ),
                            resolution = StreamMetadataParser.parseResolution(metaText),
                            codec = StreamMetadataParser.parseCodec(metaText),
                            hdrProfile = StreamMetadataParser.parseHdrProfile(metaText),
                            isHttps = ep.streamUrl.startsWith("https://", ignoreCase = true),
                            availabilityScore = 110
                        )
                    }
                }
                AdapterResolutionOutput(adapterName = adapterName, candidates = episodes)
            }
        }.getOrElse { err ->
            AdapterResolutionOutput(
                adapterName = adapterName,
                errorMessage = err.message ?: "Xtream source adapter error."
            )
        }
    }
}

class IptvVodSourceAdapter(
    private val iptvRepository: IptvRepository
) : StreamSourceAdapter {
    override val adapterName: String = "User IPTV Playlists"

    override suspend fun resolve(request: CanonicalMediaRequest): AdapterResolutionOutput {
        return runCatching {
            val channels = iptvRepository.observeEnabledChannels().firstOrNull().orEmpty()
            if (channels.isEmpty()) {
                return@runCatching AdapterResolutionOutput(adapterName = adapterName)
            }
            val targetNorm = normalizeTitle(request.title)
            if (targetNorm.isBlank()) {
                return@runCatching AdapterResolutionOutput(adapterName = adapterName)
            }

            val vodMatches = channels.filter { ch ->
                val isVodGroup = ch.category == IptvChannelCategory.MOVIES ||
                    ch.category == IptvChannelCategory.SERIES ||
                    ch.rawGroupTitle.contains("vod", ignoreCase = true) ||
                    ch.rawGroupTitle.contains("movie", ignoreCase = true) ||
                    ch.rawGroupTitle.contains("film", ignoreCase = true) ||
                    ch.rawGroupTitle.contains("series", ignoreCase = true)
                val looksLikeOnDemandFile = ch.streamUrl.contains(".mp4", ignoreCase = true) ||
                    ch.streamUrl.contains(".mkv", ignoreCase = true) ||
                    ch.rawGroupTitle.contains("vod", ignoreCase = true)

                if (!isVodGroup && !looksLikeOnDemandFile) return@filter false

                if (request.mediaType == MediaType.SERIES) {
                    if (!request.hasValidEpisodeIdentity) return@filter false
                    val epTag1 = "s%02de%02d".format(request.seasonNumber, request.episodeNumber)
                    val epTag2 = "s${request.seasonNumber}e${request.episodeNumber}"
                    val epTag3 = "${request.seasonNumber}x${request.episodeNumber}"
                    val lowerName = ch.name.lowercase()
                    titlesMatch(targetNorm, "", ch.name) &&
                        (lowerName.contains(epTag1) || lowerName.contains(epTag2) || lowerName.contains(epTag3))
                } else {
                    titlesMatch(targetNorm, request.releaseYear, ch.name)
                }
            }.map { ch ->
                val metaText = "${ch.name} ${ch.rawGroupTitle} ${ch.streamUrl}"
                val fmt = StreamMetadataParser.inferFormat(ch.streamUrl, StreamFormat.AUTO)
                StreamCandidate(
                    id = "iptv_vod_${ch.channelKey.hashCode()}",
                    sourceType = StreamSourceType.IPTV_VOD,
                    providerName = ch.sourceName,
                    title = ch.name,
                    subtitle = ch.rawGroupTitle.ifBlank { ch.sourceName },
                    streamUrl = ch.streamUrl,
                    format = fmt,
                    userAgent = ch.userAgent,
                    isAdaptive = StreamMetadataParser.isAdaptiveStream(fmt, ch.streamUrl, metaText),
                    resolution = StreamMetadataParser.parseResolution(metaText),
                    codec = StreamMetadataParser.parseCodec(metaText),
                    hdrProfile = StreamMetadataParser.parseHdrProfile(metaText),
                    isHttps = ch.streamUrl.startsWith("https://", ignoreCase = true),
                    availabilityScore = 80
                )
            }

            AdapterResolutionOutput(adapterName = adapterName, candidates = vodMatches)
        }.getOrElse { err ->
            AdapterResolutionOutput(
                adapterName = adapterName,
                errorMessage = err.message ?: "IPTV playlist adapter error."
            )
        }
    }
}

internal fun normalizeTitle(raw: String): String {
    return raw.lowercase()
        .replace(Regex("""\b(2160p|1080p|720p|480p|4k|uhd|fhd|hd|hevc|x265|x264|h264|hdr10\+?|hdr|webrip|bluray)\b"""), " ")
        .replace(Regex("""s\d{1,2}e\d{1,2}"""), " ")
        .replace(Regex("""\(\d{4}\)"""), " ")
        .replace(Regex("""[^a-z0-9\p{IsArabic}]+"""), " ")
        .trim()
}

internal fun titlesMatch(normalizedTarget: String, releaseYear: String, candidateName: String): Boolean {
    val normCand = normalizeTitle(candidateName)
    if (normCand.isBlank() || normalizedTarget.isBlank()) return false
    if (normCand == normalizedTarget) return true
    if (normCand.startsWith("$normalizedTarget ") || normCand.endsWith(" $normalizedTarget")) {
        if (releaseYear.length == 4) {
            val yearMatch = Regex("""\b(19|20)\d{2}\b""").find(candidateName)?.value
            if (yearMatch != null && abs(yearMatch.toInt() - releaseYear.toInt()) > 1) {
                return false
            }
        }
        return true
    }
    return false
}
