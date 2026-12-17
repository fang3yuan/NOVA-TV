package com.novatv.app.data.playback

import com.novatv.app.data.model.HdrProfile
import com.novatv.app.data.model.RankedStreamSource
import com.novatv.app.data.model.ResolutionOption
import com.novatv.app.data.model.StreamCandidate
import com.novatv.app.data.model.VideoCodecType
import com.novatv.app.data.model.VideoResolutionTier

/**
 * Ranks stream candidates deterministically using resolution tier (2160p > 1080p > 720p > 480p),
 * device codec compatibility, HDR support, adaptive streaming (single master stream vs fragmented renditions),
 * HTTPS stability, and provider health.
 */
object StreamQualityRanker {

    fun rank(
        candidates: List<StreamCandidate>,
        capabilities: DeviceMediaCapabilities = DeviceMediaCapabilities.DEFAULT_TV_4K,
        preferredResolution: ResolutionOption = ResolutionOption.AUTO,
        rememberedProviderName: String? = null
    ): List<RankedStreamSource> {
        if (candidates.isEmpty()) return emptyList()

        return candidates
            .distinctBy { normalizeDedupKey(it.streamUrl) }
            .map { evaluateCandidate(it, capabilities, preferredResolution, rememberedProviderName) }
            .filter { it.isCompatible }
            .sortedWith(
                compareByDescending<RankedStreamSource> { it.score }
                    .thenByDescending { it.candidate.resolution.rank }
                    .thenByDescending { it.candidate.isAdaptive }
                    .thenByDescending { it.candidate.isHttps }
                    .thenBy { it.candidate.id }
            )
    }

    fun evaluateCandidate(
        candidate: StreamCandidate,
        capabilities: DeviceMediaCapabilities = DeviceMediaCapabilities.DEFAULT_TV_4K,
        preferredResolution: ResolutionOption = ResolutionOption.AUTO,
        rememberedProviderName: String? = null
    ): RankedStreamSource {
        val cleanUrl = candidate.streamUrl.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            return RankedStreamSource(
                candidate = candidate,
                score = Int.MIN_VALUE,
                isCompatible = false,
                rejectionReason = "Unsupported non-HTTP(S) stream URL"
            )
        }

        if (!capabilities.supportsCodec(candidate.codec)) {
            return RankedStreamSource(
                candidate = candidate,
                score = Int.MIN_VALUE,
                isCompatible = false,
                rejectionReason = "${candidate.codec.label} hardware decoder unavailable"
            )
        }

        val notes = mutableListOf<String>()
        var score = 0

        // 1. Resolution ranking: 2160p/4K > 1080p > 720p > 480p
        val effectiveResScore = when (candidate.resolution) {
            VideoResolutionTier.UHD_4K -> {
                if (preferredResolution == ResolutionOption.FHD_1080P) {
                    notes += "4K downscaled to 1080p target"
                    2600
                } else if (!capabilities.supportsResolution(VideoResolutionTier.UHD_4K)) {
                    notes += "4K > panel cap"
                    2100
                } else {
                    4000
                }
            }
            VideoResolutionTier.FHD_1080P -> 3200
            VideoResolutionTier.HD_720P -> 2000
            VideoResolutionTier.SD_480P -> 1000
            VideoResolutionTier.UNKNOWN -> if (candidate.isAdaptive) 2800 else 1500
        }
        score += effectiveResScore

        // 2. Adaptive HLS / DASH master preference (single ABR stream)
        if (candidate.isAdaptive) {
            score += 450
            notes += "Adaptive ABR"
        }

        // 3. Codec efficiency
        score += when (candidate.codec) {
            VideoCodecType.AV1 -> 180
            VideoCodecType.HEVC -> 150
            VideoCodecType.VP9 -> 120
            VideoCodecType.H264 -> 90
            VideoCodecType.UNKNOWN -> 60
        }

        // 4. HDR profile compatibility (reward only when display supports it)
        if (candidate.hdrProfile != HdrProfile.SDR) {
            if (capabilities.supportsHdr(candidate.hdrProfile)) {
                score += when (candidate.hdrProfile) {
                    HdrProfile.DOLBY_VISION -> 220
                    HdrProfile.HDR10_PLUS -> 190
                    HdrProfile.HDR10 -> 160
                    HdrProfile.HLG -> 120
                    HdrProfile.SDR -> 0
                }
                notes += candidate.hdrProfile.label
            } else {
                // Penalize unsupported HDR tone-mapping vs native SDR on SDR displays
                score -= 120
                notes += "${candidate.hdrProfile.label} unsupported on display"
            }
        } else {
            score += 40
        }

        // 5. Native ExoPlayer direct stream priority above Cloud Web Embed routes + remembered provider boost
        val isEmbedSource = candidate.isEmbed || candidate.sourceType == com.novatv.app.data.model.StreamSourceType.WEB_EMBED
        if (!isEmbedSource) {
            score += 2500
        } else {
            notes += "Cloud Web Embed"
        }
        if (!rememberedProviderName.isNullOrBlank() &&
            candidate.providerName.equals(rememberedProviderName, ignoreCase = true)
        ) {
            score += 150
            notes += "Remembered source"
        }
        if (candidate.isHttps) score += 200
        score += candidate.sourceType.baseReliability
        score += candidate.availabilityScore.coerceIn(0, 200)

        return RankedStreamSource(
            candidate = candidate,
            score = score,
            isCompatible = true,
            compatibilityNotes = notes.joinToString(" · ")
        )
    }

    private fun normalizeDedupKey(url: String): String =
        url.trim().substringBefore('#').lowercase()
}
