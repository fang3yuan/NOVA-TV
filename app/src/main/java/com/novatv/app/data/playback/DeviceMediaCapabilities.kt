package com.novatv.app.data.playback

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.Display
import com.novatv.app.data.model.HdrProfile
import com.novatv.app.data.model.VideoCodecType
import com.novatv.app.data.model.VideoResolutionTier

/**
 * Snapshot of hardware/display decode capabilities used by StreamQualityRanker
 * to prevent ranking unplayable codecs or unsupported HDR profiles above compatible streams.
 */
data class DeviceMediaCapabilities(
    val maxSupportedResolution: VideoResolutionTier,
    val supportedCodecs: Set<VideoCodecType>,
    val supportedHdrProfiles: Set<HdrProfile>
) {
    fun supportsResolution(tier: VideoResolutionTier): Boolean {
        if (tier == VideoResolutionTier.UNKNOWN) return true
        return tier.rank <= maxSupportedResolution.rank
    }

    fun supportsCodec(codec: VideoCodecType): Boolean {
        if (codec == VideoCodecType.UNKNOWN) return true
        return codec in supportedCodecs
    }

    fun supportsHdr(hdrProfile: HdrProfile): Boolean {
        if (hdrProfile == HdrProfile.SDR) return true
        return hdrProfile in supportedHdrProfiles
    }

    companion object {
        val DEFAULT_TV_4K = DeviceMediaCapabilities(
            maxSupportedResolution = VideoResolutionTier.UHD_4K,
            supportedCodecs = setOf(
                VideoCodecType.H264,
                VideoCodecType.HEVC,
                VideoCodecType.VP9,
                VideoCodecType.AV1,
                VideoCodecType.UNKNOWN
            ),
            supportedHdrProfiles = setOf(
                HdrProfile.SDR,
                HdrProfile.HLG,
                HdrProfile.HDR10,
                HdrProfile.HDR10_PLUS,
                HdrProfile.DOLBY_VISION
            )
        )

        val DEFAULT_TV_1080P_SDR = DeviceMediaCapabilities(
            maxSupportedResolution = VideoResolutionTier.FHD_1080P,
            supportedCodecs = setOf(
                VideoCodecType.H264,
                VideoCodecType.HEVC,
                VideoCodecType.VP9,
                VideoCodecType.UNKNOWN
            ),
            supportedHdrProfiles = setOf(HdrProfile.SDR)
        )

        @Suppress("DEPRECATION")
        fun inspect(context: Context): DeviceMediaCapabilities {
            val codecSet = mutableSetOf(VideoCodecType.UNKNOWN, VideoCodecType.H264)
            runCatching {
                val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                for (info in infos) {
                    if (info.isEncoder) continue
                    for (mime in info.supportedTypes) {
                        when (mime.lowercase()) {
                            MediaFormat.MIMETYPE_VIDEO_HEVC -> codecSet += VideoCodecType.HEVC
                            MediaFormat.MIMETYPE_VIDEO_VP9 -> codecSet += VideoCodecType.VP9
                            MediaFormat.MIMETYPE_VIDEO_AV1 -> codecSet += VideoCodecType.AV1
                            MediaFormat.MIMETYPE_VIDEO_AVC -> codecSet += VideoCodecType.H264
                        }
                    }
                }
            }

            val hdrSet = mutableSetOf(HdrProfile.SDR)
            var maxTier = VideoResolutionTier.FHD_1080P

            runCatching {
                val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
                if (display != null) {
                    val mode = display.mode
                    val maxDim = maxOf(mode.physicalWidth, mode.physicalHeight)
                    maxTier = when {
                        maxDim >= 3840 -> VideoResolutionTier.UHD_4K
                        maxDim >= 1920 -> VideoResolutionTier.FHD_1080P
                        else -> VideoResolutionTier.HD_720P
                    }
                    val hdrTypes: IntArray = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        mode.supportedHdrTypes
                    } else {
                        display.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
                    }
                    for (hdrType in hdrTypes) {
                        when (hdrType) {
                            Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> hdrSet += HdrProfile.DOLBY_VISION
                            Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> hdrSet += HdrProfile.HDR10_PLUS
                            Display.HdrCapabilities.HDR_TYPE_HDR10 -> hdrSet += HdrProfile.HDR10
                            Display.HdrCapabilities.HDR_TYPE_HLG -> hdrSet += HdrProfile.HLG
                        }
                    }
                }
            }

            return DeviceMediaCapabilities(
                maxSupportedResolution = maxTier,
                supportedCodecs = codecSet,
                supportedHdrProfiles = hdrSet
            )
        }
    }
}
