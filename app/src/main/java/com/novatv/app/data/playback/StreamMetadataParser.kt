package com.novatv.app.data.playback

import com.novatv.app.data.model.HdrProfile
import com.novatv.app.data.model.StreamCandidate
import com.novatv.app.data.model.StreamFormat
import com.novatv.app.data.model.StreamSourceType
import com.novatv.app.data.model.StremioStreamOption
import com.novatv.app.data.model.VideoCodecType
import com.novatv.app.data.model.VideoResolutionTier

/**
 * Normalizes raw provider metadata (title, description, URL) into structured quality,
 * codec, HDR, and adaptive ABR signals used by the Find & Play ranker.
 */
object StreamMetadataParser {

    private val BITRATE_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(mbps|kbps)""", RegexOption.IGNORE_CASE)

    fun fromStremioStream(option: StremioStreamOption, index: Int = 0): StreamCandidate {
        val combined = "${option.title} ${option.subtitle} ${option.streamUrl}"
        val format = inferFormat(option.streamUrl, option.format)
        val adaptive = isAdaptiveStream(format, option.streamUrl, combined)
        return StreamCandidate(
            id = "stremio_${option.addonId}_${option.streamUrl.hashCode()}_$index",
            sourceType = StreamSourceType.STREMIO_ADDON,
            providerName = option.addonName,
            title = option.title.ifBlank { option.addonName },
            subtitle = option.subtitle,
            streamUrl = option.streamUrl.trim(),
            format = format,
            userAgent = option.userAgent,
            isAdaptive = adaptive,
            resolution = parseResolution(combined),
            codec = parseCodec(combined),
            hdrProfile = parseHdrProfile(combined),
            isHttps = option.streamUrl.trim().startsWith("https://", ignoreCase = true),
            declaredBitrateKbps = parseBitrateKbps(combined),
            availabilityScore = 100,
            isEmbed = false,
            headers = option.headers,
            subtitles = option.subtitles
        )
    }

    fun inferFormat(url: String, hint: StreamFormat = StreamFormat.AUTO): StreamFormat {
        if (hint != StreamFormat.AUTO) return hint
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            clean.endsWith(".m3u8") || url.lowercase().contains(".m3u8") -> StreamFormat.HLS
            clean.endsWith(".mpd") || url.lowercase().contains(".mpd") -> StreamFormat.DASH
            clean.endsWith(".mp4") -> StreamFormat.MP4
            else -> StreamFormat.AUTO
        }
    }

    fun isAdaptiveStream(format: StreamFormat, url: String, metadataText: String = ""): Boolean {
        if (format == StreamFormat.HLS || format == StreamFormat.DASH) return true
        val lowerUrl = url.lowercase()
        val lowerMeta = metadataText.lowercase()
        return lowerUrl.contains(".m3u8") ||
            lowerUrl.contains(".mpd") ||
            lowerMeta.contains("adaptive") ||
            lowerMeta.contains("abr")
    }

    private val EXPLICIT_HEIGHT_REGEX = Regex("""(?:^|\D)(2160|1440|1080|720|480|360)p""", RegexOption.IGNORE_CASE)

    fun parseResolution(text: String): VideoResolutionTier {
        val explicitHeight = EXPLICIT_HEIGHT_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (explicitHeight != null) {
            return when {
                explicitHeight >= 2160 -> VideoResolutionTier.UHD_4K
                explicitHeight >= 1080 -> VideoResolutionTier.FHD_1080P
                explicitHeight >= 720 -> VideoResolutionTier.HD_720P
                else -> VideoResolutionTier.SD_480P
            }
        }
        val lower = text.lowercase()
        return when {
            Regex("""\b(4k|uhd)\b""").containsMatchIn(lower) -> VideoResolutionTier.UHD_4K
            Regex("""\b(fhd|full.?hd)\b""").containsMatchIn(lower) -> VideoResolutionTier.FHD_1080P
            Regex("""\bhd\b""").containsMatchIn(lower) -> VideoResolutionTier.HD_720P
            Regex("""\bsd\b""").containsMatchIn(lower) -> VideoResolutionTier.SD_480P
            else -> VideoResolutionTier.UNKNOWN
        }
    }

    fun parseCodec(text: String): VideoCodecType {
        val lower = text.lowercase()
        return when {
            lower.contains("av1") || lower.contains("av01") -> VideoCodecType.AV1
            lower.contains("hevc") || lower.contains("x265") || lower.contains("h265") || lower.contains("h.265") ->
                VideoCodecType.HEVC
            lower.contains("vp9") -> VideoCodecType.VP9
            lower.contains("h264") || lower.contains("h.264") || lower.contains("x264") || lower.contains("avc") ->
                VideoCodecType.H264
            else -> VideoCodecType.UNKNOWN
        }
    }

    fun parseHdrProfile(text: String): HdrProfile {
        val lower = text.lowercase()
        return when {
            lower.contains("dolby vision") || Regex("""\bdovi\b|\bdv\b""").containsMatchIn(lower) ->
                HdrProfile.DOLBY_VISION
            lower.contains("hdr10+") || lower.contains("hdr10plus") ->
                HdrProfile.HDR10_PLUS
            lower.contains("hdr10") || Regex("""\bhdr\b""").containsMatchIn(lower) ->
                HdrProfile.HDR10
            lower.contains("hlg") ->
                HdrProfile.HLG
            else -> HdrProfile.SDR
        }
    }

    fun parseBitrateKbps(text: String): Int {
        val match = BITRATE_REGEX.find(text) ?: return 0
        val value = match.groupValues[1].toDoubleOrNull() ?: return 0
        val unit = match.groupValues[2].lowercase()
        return if (unit == "mbps") (value * 1000).toInt() else value.toInt()
    }
}
