package com.novatv.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.novatv.app.data.model.AudioTrackOption
import com.novatv.app.data.model.ExternalSubtitleTrack
import com.novatv.app.data.model.StreamFormat
import com.novatv.app.data.model.SubtitleTrackOption
import com.novatv.app.data.model.UserPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ExoPlayerSnapshot(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val isEnded: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val errorMessage: String? = null,
    val errorEventSeq: Long = 0L,
    val audioTracks: List<AudioTrackOption> = emptyList(),
    val embeddedSubtitleTracks: List<SubtitleTrackOption> = emptyList(),
    val embeddedSubtitleText: String = "",
    val activeVideoBadge: String = "",
    val hasAdaptiveVideoGroup: Boolean = false
)

@OptIn(UnstableApi::class)
class NovaExoPlayerController(
    context: Context
) {
    private val appContext = context.applicationContext

    val trackSelector = DefaultTrackSelector(
        appContext,
        AdaptiveTrackSelection.Factory()
    )

    private val defaultHttpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(DEFAULT_USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(30_000)

    private val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            15_000, // minimum buffer
            50_000, // maximum buffer
            2_500,  // start playback after initial buffering
            5_000   // resume after rebuffering
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    private val defaultMediaSourceFactory = DefaultMediaSourceFactory(
        DefaultDataSource.Factory(appContext, defaultHttpDataSourceFactory)
    )

    val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setTrackSelector(trackSelector)
        .setMediaSourceFactory(defaultMediaSourceFactory)
        .setLoadControl(loadControl)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private val _snapshot = MutableStateFlow(ExoPlayerSnapshot())
    val snapshot: StateFlow<ExoPlayerSnapshot> = _snapshot.asStateFlow()

    private var errorSequence = 0L

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _snapshot.value = _snapshot.value.copy(isPlaying = isPlaying)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _snapshot.value = _snapshot.value.copy(
                isBuffering = playbackState == Player.STATE_BUFFERING,
                isEnded = playbackState == Player.STATE_ENDED,
                durationMs = player.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L
            )
        }

        override fun onPlayerError(error: PlaybackException) {
            errorSequence++
            _snapshot.value = _snapshot.value.copy(
                isBuffering = false,
                isPlaying = false,
                errorMessage = mapPlaybackError(error),
                errorEventSeq = errorSequence
            )
        }

        override fun onTracksChanged(tracks: Tracks) {
            val audioList = mutableListOf<AudioTrackOption>()
            val subtitleList = mutableListOf<SubtitleTrackOption>()
            var videoBadge = ""
            var adaptiveVideo = false

            tracks.groups.forEachIndexed { groupIndex, group ->
                when (group.type) {
                    C.TRACK_TYPE_VIDEO -> {
                        if (group.length > 1) adaptiveVideo = true
                        for (i in 0 until group.length) {
                            if (group.isTrackSelected(i)) {
                                val fmt = group.getTrackFormat(i)
                                videoBadge = PlaybackTrackPolicy.formatActiveRenditionBadge(
                                    width = fmt.width,
                                    height = fmt.height,
                                    bitrateBps = fmt.bitrate,
                                    isAdaptive = adaptiveVideo
                                )
                                break
                            }
                        }
                    }

                    C.TRACK_TYPE_AUDIO -> {
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            val lang = format.language ?: "und"
                            val channels = format.channelCount.takeIf { it > 0 }?.let { "${it}ch" }
                            val baseLabel = format.label ?: lang.uppercase()
                            val fullLabel = listOfNotNull(baseLabel, channels).joinToString(" · ")
                            audioList.add(
                                AudioTrackOption(
                                    id = "audio_${groupIndex}_$i",
                                    groupIndex = groupIndex,
                                    trackIndex = i,
                                    label = fullLabel,
                                    languageCode = lang,
                                    isSelected = group.isTrackSelected(i)
                                )
                            )
                        }
                    }

                    C.TRACK_TYPE_TEXT -> {
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            val lang = format.language ?: "und"
                            val isArabic = lang.startsWith("ar", ignoreCase = true)
                            val label = format.label ?: if (isArabic) "العربية ($lang)" else lang.uppercase()
                            subtitleList.add(
                                SubtitleTrackOption(
                                    id = "sub_${groupIndex}_$i",
                                    groupIndex = groupIndex,
                                    trackIndex = i,
                                    label = label,
                                    languageCode = lang,
                                    isRtl = isArabic,
                                    isExternalCustom = false,
                                    isSelected = group.isTrackSelected(i)
                                )
                            )
                        }
                    }
                }
            }

            _snapshot.value = _snapshot.value.copy(
                audioTracks = audioList,
                embeddedSubtitleTracks = subtitleList,
                activeVideoBadge = videoBadge,
                hasAdaptiveVideoGroup = adaptiveVideo
            )
        }

        override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
            val text = cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n")
            _snapshot.value = _snapshot.value.copy(embeddedSubtitleText = text)
        }
    }

    init {
        player.addListener(listener)
    }

    fun applyTrackPolicy(preferences: UserPreferences) {
        val spec = PlaybackTrackPolicy.fromPreferences(preferences)
        val builder = trackSelector.parameters.buildUpon()
            .setPreferredTextLanguage(spec.preferredTextLanguage)
        if (spec.maxVideoWidth != Int.MAX_VALUE && spec.maxVideoHeight != Int.MAX_VALUE) {
            builder.setMaxVideoSize(spec.maxVideoWidth, spec.maxVideoHeight)
        } else {
            builder.clearVideoSizeConstraints()
        }
        if (spec.maxAudioChannels != Int.MAX_VALUE) {
            builder.setMaxAudioChannelCount(spec.maxAudioChannels)
        } else {
            builder.setMaxAudioChannelCount(Int.MAX_VALUE)
        }
        trackSelector.parameters = builder.build()
    }

    fun prepareMedia(
        streamUrl: String,
        streamFormat: StreamFormat,
        externalSubtitles: List<ExternalSubtitleTrack>,
        startPositionMs: Long,
        preferArabicSubtitles: Boolean,
        isLiveStream: Boolean = false,
        userAgent: String? = null,
        preferences: UserPreferences = UserPreferences(preferArabicSubtitles = preferArabicSubtitles)
    ) {
        val builder = MediaItem.Builder().setUri(Uri.parse(streamUrl))
        val inferredMime = streamFormat.mimeType ?: inferMimeType(streamUrl)
        if (inferredMime != null) {
            builder.setMimeType(inferredMime)
        }

        if (isLiveStream) {
            builder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(4_000L)
                    .build()
            )
        }

        val subtitleConfigs = externalSubtitles.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(sub.format.mimeType)
                .setLanguage(sub.languageCode)
                .setLabel(sub.label)
                .build()
        }
        builder.setSubtitleConfigurations(subtitleConfigs)

        applyTrackPolicy(preferences.copy(preferArabicSubtitles = preferArabicSubtitles))

        _snapshot.value = ExoPlayerSnapshot(
            isBuffering = true,
            errorMessage = null,
            errorEventSeq = errorSequence
        )

        val mediaItem = builder.build()
        player.playWhenReady = true
        if (!userAgent.isNullOrBlank()) {
            val httpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent(userAgent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(30_000)
            val dataSourceFactory = DefaultDataSource.Factory(appContext, httpFactory)
            val mediaSource = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(mediaItem)
            if (isLiveStream || startPositionMs <= 0L) {
                player.setMediaSource(mediaSource, /* resetPosition = */ true)
            } else {
                player.setMediaSource(mediaSource, startPositionMs)
            }
        } else if (isLiveStream || startPositionMs <= 0L) {
            player.setMediaItem(mediaItem, /* resetPosition = */ true)
        } else {
            player.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
        }

        player.prepare()
    }

    private fun mapPlaybackError(error: PlaybackException): String {
        val cause = error.cause
        if (cause is HttpDataSource.InvalidResponseCodeException) {
            return when (cause.responseCode) {
                403, 451 -> "Stream access restricted or geo-blocked in your region (HTTP ${cause.responseCode}). Try another channel."
                404, 410 -> "Broadcast stream is currently offline or unavailable (HTTP ${cause.responseCode})."
                in 500..599 -> "Remote broadcast server error (HTTP ${cause.responseCode}). Try again later."
                else -> "Upstream stream returned HTTP ${cause.responseCode}."
            }
        }
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Unable to connect to stream server. Check network or switch channels."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                "Stream format is unsupported or playlist manifest is malformed."
            else -> error.localizedMessage ?: "Playback failed (${error.errorCodeName})."
        }
    }

    fun refreshPosition() {
        val dur = player.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L
        _snapshot.value = _snapshot.value.copy(
            currentPositionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = dur
        )
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
            }
            player.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        if (deltaMs == 0L || player.currentMediaItem == null || player.isCurrentMediaItemLive) return
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val target = calculateSeekTarget(player.currentPosition, deltaMs, duration)
        if (target != player.currentPosition) player.seekTo(target)
        refreshPosition()
    }

    fun seekTo(positionMs: Long) {
        if (player.currentMediaItem == null || player.isCurrentMediaItemLive) return
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        val target = if (duration != null) positionMs.coerceIn(0L, duration)
            else positionMs.coerceAtLeast(0L)
        player.seekTo(target)
        refreshPosition()
    }

    fun selectAudioTrack(option: AudioTrackOption) {
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        val params = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
        player.trackSelectionParameters = params
    }

    fun selectEmbeddedSubtitle(option: SubtitleTrackOption?) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (option == null || option.groupIndex == null || option.trackIndex == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        }
        player.trackSelectionParameters = builder.build()
    }

    fun release() {
        player.removeListener(listener)
        player.release()
    }

    private fun inferMimeType(url: String): String? {
        val cleanPath = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            cleanPath.endsWith(".m3u8") || url.lowercase().contains(".m3u8") -> StreamFormat.HLS.mimeType
            cleanPath.endsWith(".mpd") || url.lowercase().contains(".mpd") -> StreamFormat.DASH.mimeType
            cleanPath.endsWith(".mp4") -> StreamFormat.MP4.mimeType
            else -> null
        }
    }

    companion object {
        private const val DEFAULT_USER_AGENT = "NovaTV/1.0 (AndroidTV; Media3 ExoPlayer)"
    }
}
