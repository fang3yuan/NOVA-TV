package com.novatv.app.player

import com.novatv.app.data.model.AudioMode
import com.novatv.app.data.model.ResolutionOption
import com.novatv.app.data.model.UserPreferences

/**
 * Pure policy translating NOVA TV user resolution/audio preferences into Media3 DefaultTrackSelector
 * adaptive constraints so HLS/DASH master streams use native ABR without splitting renditions.
 */
data class AdaptiveTrackPolicySpec(
    val allowAdaptiveBitrate: Boolean,
    val maxVideoWidth: Int,
    val maxVideoHeight: Int,
    val maxAudioChannels: Int,
    val preferredTextLanguage: String
)

object PlaybackTrackPolicy {

    fun fromPreferences(preferences: UserPreferences): AdaptiveTrackPolicySpec {
        val (maxWidth, maxHeight) = when (preferences.preferredResolution) {
            ResolutionOption.AUTO -> Int.MAX_VALUE to Int.MAX_VALUE
            ResolutionOption.UHD_4K -> 3840 to 2160
            ResolutionOption.FHD_1080P -> 1920 to 1080
        }
        val maxChannels = when (preferences.audioMode) {
            AudioMode.STEREO -> 2
            AudioMode.AUTO, AudioMode.SURROUND -> Int.MAX_VALUE
        }
        return AdaptiveTrackPolicySpec(
            allowAdaptiveBitrate = true,
            maxVideoWidth = maxWidth,
            maxVideoHeight = maxHeight,
            maxAudioChannels = maxChannels,
            preferredTextLanguage = if (preferences.preferArabicSubtitles) "ar" else "en"
        )
    }

    fun formatActiveRenditionBadge(width: Int, height: Int, bitrateBps: Int, isAdaptive: Boolean): String {
        val resLabel = when {
            height >= 2000 || width >= 3800 -> "4K"
            height >= 1000 || width >= 1900 -> "1080p"
            height >= 700 || width >= 1200 -> "720p"
            height >= 400 -> "${height}p"
            else -> null
        }
        val mbps = if (bitrateBps > 0) String.format(java.util.Locale.US, "%.1f Mbps", bitrateBps / 1_000_000.0) else null
        return listOfNotNull(
            resLabel,
            mbps,
            if (isAdaptive) "ABR" else null
        ).joinToString(" · ")
    }
}
