package com.novatv.app.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class VideoResolutionTier(val rank: Int, val label: String, val maxWidth: Int, val maxHeight: Int) {
    UHD_4K(4, "2160p / 4K", 3840, 2160),
    FHD_1080P(3, "1080p", 1920, 1080),
    HD_720P(2, "720p", 1280, 720),
    SD_480P(1, "480p", 854, 480),
    UNKNOWN(0, "Auto", 0, 0)
}

@Serializable
enum class VideoCodecType(val label: String, val efficiencyRank: Int) {
    AV1("AV1", 4),
    HEVC("HEVC", 3),
    VP9("VP9", 2),
    H264("H.264", 1),
    UNKNOWN("Auto", 0)
}

@Serializable
enum class HdrProfile(val label: String, val rank: Int) {
    DOLBY_VISION("Dolby Vision", 4),
    HDR10_PLUS("HDR10+", 3),
    HDR10("HDR10", 2),
    HLG("HLG", 1),
    SDR("SDR", 0)
}

@Serializable
enum class StreamSourceType(val label: String, val baseReliability: Int) {
    XTREAM_VOD("Xtream VOD", 30),
    XTREAM_SERIES("Xtream Series", 30),
    STREMIO_ADDON("Stremio Addon", 25),
    IPTV_VOD("IPTV VOD", 15),
    DIRECT_URL("Direct URL", 10),
    WEB_EMBED("Cloud Web Player", 10),
    SAMPLE_DIAGNOSTIC("Sample Diagnostics", 0)
}

/**
 * Canonical title / episode identity sent into the Find & Play pipeline.
 * Episodes MUST carry exact seasonNumber + episodeNumber; generic series fallbacks are forbidden.
 */
data class CanonicalMediaRequest(
    val mediaKey: String,
    val tmdbId: Int,
    val imdbId: String? = null,
    val mediaType: MediaType,
    val title: String,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val releaseYear: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val subtitleLabel: String = "",
    val extraCandidateIds: List<String> = emptyList()
) {
    val stremioType: String
        get() = if (mediaType == MediaType.SERIES) "series" else "movie"

    val hasValidEpisodeIdentity: Boolean
        get() = mediaType == MediaType.SERIES &&
            seasonNumber != null &&
            episodeNumber != null &&
            seasonNumber >= 0 &&
            episodeNumber >= 0

    fun toCanonicalCandidateIds(): List<String> {
        val cleanImdb = imdbId?.trim()?.takeIf { it.startsWith("tt", ignoreCase = true) }
        val cleanTmdb = tmdbId.takeIf { it > 0 }
        return if (mediaType == MediaType.SERIES) {
            if (seasonNumber == null || episodeNumber == null || seasonNumber < 0 || episodeNumber < 0) {
                return extraCandidateIds.filter { isEpisodeScopedId(it) }.distinct()
            }
            buildList {
                if (cleanImdb != null) add("$cleanImdb:$seasonNumber:$episodeNumber")
                if (cleanTmdb != null) add("tmdb:$cleanTmdb:$seasonNumber:$episodeNumber")
                extraCandidateIds.filterTo(this) { isEpisodeScopedId(it) }
            }.distinct()
        } else {
            buildList {
                if (cleanImdb != null) add(cleanImdb)
                if (cleanTmdb != null) add("tmdb:$cleanTmdb")
                extraCandidateIds
                    .map { it.trim() }
                    .filterTo(this) { it.isNotBlank() && !isEpisodeScopedId(it) }
            }.distinct()
        }
    }

    companion object {
        private val EPISODE_ID_REGEX = Regex("""^(tt\d+|tmdb:\d+):\d+:\d+$""", RegexOption.IGNORE_CASE)

        fun isEpisodeScopedId(candidateId: String): Boolean =
            EPISODE_ID_REGEX.matches(candidateId.trim())
    }
}

@Serializable
data class StreamCandidate(
    val id: String,
    val sourceType: StreamSourceType,
    val providerName: String,
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val format: StreamFormat,
    val userAgent: String? = null,
    val isAdaptive: Boolean = false,
    val resolution: VideoResolutionTier = VideoResolutionTier.UNKNOWN,
    val codec: VideoCodecType = VideoCodecType.UNKNOWN,
    val hdrProfile: HdrProfile = HdrProfile.SDR,
    val isHttps: Boolean = streamUrl.startsWith("https://", ignoreCase = true),
    val audioLabel: String = "",
    val declaredBitrateKbps: Int = 0,
    val availabilityScore: Int = 100,
    val isEmbed: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<ExternalSubtitleTrack> = emptyList()
)

@Serializable
data class RankedStreamSource(
    val candidate: StreamCandidate,
    val score: Int,
    val isCompatible: Boolean = true,
    val compatibilityNotes: String = "",
    val rejectionReason: String? = null
) {
    val qualityBadge: String
        get() {
            val parts = buildList {
                if (candidate.isAdaptive && candidate.resolution == VideoResolutionTier.UNKNOWN) {
                    add("Adaptive ABR")
                } else if (candidate.resolution != VideoResolutionTier.UNKNOWN) {
                    add(candidate.resolution.label)
                }
                if (candidate.hdrProfile != HdrProfile.SDR) add(candidate.hdrProfile.label)
                if (candidate.codec != VideoCodecType.UNKNOWN) add(candidate.codec.label)
                if (candidate.isAdaptive && candidate.resolution != VideoResolutionTier.UNKNOWN) add("ABR")
            }
            return parts.joinToString(" · ").ifBlank { candidate.format.label }
        }
}

data class FindAndPlayResult(
    val canonicalRequest: CanonicalMediaRequest,
    val selectedSource: RankedStreamSource?,
    val rankedSources: List<RankedStreamSource>,
    val rejectedSources: List<RankedStreamSource> = emptyList(),
    val providerErrors: List<String> = emptyList(),
    val failureReason: String? = null
) {
    val isSuccess: Boolean get() = selectedSource != null
}
