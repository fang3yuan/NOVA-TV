package com.novatv.app.data.model

import androidx.media3.common.MimeTypes
import kotlinx.serialization.Serializable

enum class StreamFormat(val label: String, val mimeType: String?) {
    AUTO("Auto Detect", null),
    HLS("HLS (.m3u8)", MimeTypes.APPLICATION_M3U8),
    DASH("DASH (.mpd)", MimeTypes.APPLICATION_MPD),
    MP4("MP4 (.mp4)", MimeTypes.VIDEO_MP4)
}

enum class SubtitleFormat(val label: String, val mimeType: String) {
    SRT("SubRip (.srt)", MimeTypes.APPLICATION_SUBRIP),
    VTT("WebVTT (.vtt)", MimeTypes.TEXT_VTT);

    companion object {
        fun inferFromUrl(url: String): SubtitleFormat =
            if (url.lowercase().contains(".vtt")) VTT else SRT
    }
}

@Serializable
data class ExternalSubtitleTrack(
    val id: String,
    val label: String,
    val languageCode: String,
    val url: String,
    val format: SubtitleFormat = SubtitleFormat.SRT,
    val providerName: String = "External",
    val isRtl: Boolean = languageCode.startsWith("ar", ignoreCase = true),
    val fileId: Int? = null
)

data class PlayerLaunchRequest(
    val mediaKey: String,
    val tmdbId: Int,
    val mediaType: MediaType,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val title: String,
    val subtitleLabel: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val streamUrl: String,
    val streamFormat: StreamFormat = StreamFormat.AUTO,
    val externalSubtitles: List<ExternalSubtitleTrack> = emptyList(),
    val isLiveStream: Boolean = false,
    val liveChannelKey: String? = null,
    val liveChannels: List<LiveChannelQueueItem> = emptyList(),
    val initialLiveChannelIndex: Int = -1,
    val epgSummary: String? = null,
    val customUserAgent: String? = null,
    val rankedSources: List<RankedStreamSource> = emptyList(),
    val isSampleDiagnostics: Boolean = false,
    val isEmbed: Boolean = false
)

data class AudioTrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val languageCode: String,
    val isSelected: Boolean
)

data class SubtitleTrackOption(
    val id: String,
    val groupIndex: Int?,
    val trackIndex: Int?,
    val label: String,
    val languageCode: String,
    val isRtl: Boolean,
    val isExternalCustom: Boolean,
    val externalUrl: String? = null,
    val externalFormat: SubtitleFormat? = null,
    val isSelected: Boolean
)

data class WatchProgressItem(
    val mediaKey: String,
    val tmdbId: Int,
    val mediaType: MediaType,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val title: String,
    val subtitleLabel: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val streamUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtEpochMs: Long
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Legal public sample streams and bundled test subtitles for verification.
 */
object SampleStreams {
    data class LegalSampleStream(
        val id: String,
        val name: String,
        val format: StreamFormat,
        val streamUrl: String,
        val licenseNote: String
    )

    val legalSamples: List<LegalSampleStream> = listOf(
        LegalSampleStream(
            id = "sample_hls_mux",
            name = "Sample HLS · Big Buck Bunny (1080p)",
            format = StreamFormat.HLS,
            streamUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            licenseNote = "Blender Foundation / Mux Public HLS Stream (CC BY 3.0)"
        ),
        LegalSampleStream(
            id = "sample_mp4_sintel",
            name = "Sample MP4 · Sintel Trailer (720p)",
            format = StreamFormat.MP4,
            streamUrl = "https://download.blender.org/durian/trailer/sintel_trailer-720p.mp4",
            licenseNote = "Blender Foundation Durian Open Movie (CC BY 3.0)"
        ),
        LegalSampleStream(
            id = "sample_hls_bipbop",
            name = "Sample HLS Multi-Track Stream",
            format = StreamFormat.HLS,
            streamUrl = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8",
            licenseNote = "Apple HTTP Live Streaming Public Example"
        ),
        LegalSampleStream(
            id = "sample_dash_tears",
            name = "Sample DASH Adaptive Stream",
            format = StreamFormat.DASH,
            streamUrl = "https://dash.akamaized.net/akamai/bbb_30fps/bbb_30fps.mpd",
            licenseNote = "Blender Foundation Big Buck Bunny (CC BY 3.0)"
        )
    )

    val bundledSampleSubtitles: List<ExternalSubtitleTrack> = listOf(
        ExternalSubtitleTrack(
            id = "bundled_ar_srt",
            label = "العربية (Sample Arabic SRT)",
            languageCode = "ar",
            url = "asset:///sample_ar.srt",
            format = SubtitleFormat.SRT,
            providerName = "Bundled Sample",
            isRtl = true
        ),
        ExternalSubtitleTrack(
            id = "bundled_en_vtt",
            label = "English (Sample WebVTT)",
            languageCode = "en",
            url = "asset:///sample_en.vtt",
            format = SubtitleFormat.VTT,
            providerName = "Bundled Sample",
            isRtl = false
        )
    )
}
