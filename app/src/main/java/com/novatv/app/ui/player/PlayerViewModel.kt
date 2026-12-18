package com.novatv.app.ui.player

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.novatv.app.data.model.AudioTrackOption
import com.novatv.app.data.model.ExternalSubtitleTrack
import com.novatv.app.data.model.LiveChannelQueueItem
import com.novatv.app.data.model.PlayerLaunchRequest
import com.novatv.app.data.model.RankedStreamSource
import com.novatv.app.data.model.SampleStreams
import com.novatv.app.data.model.StreamFormat
import com.novatv.app.data.model.SubtitleColor
import com.novatv.app.data.model.SubtitleFontSize
import com.novatv.app.data.model.SubtitleFormat
import com.novatv.app.data.model.SubtitleTrackOption
import com.novatv.app.data.model.UserPreferences
import com.novatv.app.data.playback.OpenStreamCatalog
import com.novatv.app.data.repository.FoundationRepository
import com.novatv.app.data.repository.IptvRepository
import com.novatv.app.data.repository.SubtitleProviderResult
import com.novatv.app.data.repository.SubtitleRepository
import com.novatv.app.data.repository.WatchProgressRepository
import com.novatv.app.player.ExoPlayerSnapshot
import com.novatv.app.player.NovaExoPlayerController
import com.novatv.app.player.PlaybackFailoverStateMachine
import com.novatv.app.player.subtitles.SubtitleCueParser
import com.novatv.app.player.subtitles.TimedSubtitleCue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class PlayerPanel {
    NONE,
    AUDIO,
    SUBTITLES,
    SOURCES,
    CHANNELS
}

enum class PlayerResizeMode(val label: String) {
    FIT("ملء الشاشة"),
    ZOOM("تمديد"),
    FILL("الحجم الأصلي")
}

data class PlayerUiState(
    val title: String = "",
    val subtitleLabel: String = "",
    val streamUrl: String = "",
    val streamFormat: StreamFormat = StreamFormat.AUTO,
    val isLiveStream: Boolean = false,
    val isEmbed: Boolean = false,
    val isSampleDiagnostics: Boolean = false,
    val resizeMode: PlayerResizeMode = PlayerResizeMode.FIT,
    val liveChannels: List<LiveChannelQueueItem> = emptyList(),
    val currentLiveChannelIndex: Int = -1,
    val activeLiveChannelKey: String? = null,
    val epgSummary: String? = null,
    val exoSnapshot: ExoPlayerSnapshot = ExoPlayerSnapshot(),
    val preferences: UserPreferences = UserPreferences(),
    val activePanel: PlayerPanel = PlayerPanel.NONE,
    val activeSubtitleTrackId: String? = null,
    val activeSubtitleIsRtl: Boolean = false,
    val customLoadedCues: List<TimedSubtitleCue> = emptyList(),
    val activeOverlayCueText: String = "",
    val availableExternalTracks: List<ExternalSubtitleTrack> = emptyList(),
    val rankedSources: List<RankedStreamSource> = emptyList(),
    val failedSourceUrls: Set<String> = emptySet(),
    val failoverNotice: String? = null,
    val exhaustedErrorMessage: String? = null,
    val providerSearchLoading: Boolean = false,
    val providerStatusMessage: String? = null,
    val resumeBannerText: String? = null
)

class PlayerViewModel(
    context: Context,
    private val launchRequest: PlayerLaunchRequest,
    private val foundationRepository: FoundationRepository,
    private val watchProgressRepository: WatchProgressRepository,
    private val subtitleRepository: SubtitleRepository,
    private val iptvRepository: IptvRepository? = null,
    private val onLiveChannelChanged: ((String) -> Unit)? = null
) : ViewModel() {

    val playerController = NovaExoPlayerController(context)

    private val failoverMachine = PlaybackFailoverStateMachine(
        rankedSources = launchRequest.rankedSources,
        initialUrl = launchRequest.streamUrl
    )
    private var lastHandledErrorSeq = 0L

    private val internalState = MutableStateFlow(
        InternalPlayerState(
            title = launchRequest.title,
            subtitleLabel = launchRequest.subtitleLabel,
            streamUrl = launchRequest.streamUrl,
            streamFormat = launchRequest.streamFormat,
            userAgent = launchRequest.customUserAgent,
            isLiveStream = launchRequest.isLiveStream,
            isEmbed = launchRequest.isEmbed || OpenStreamCatalog.isAllowedWebEmbedUrl(launchRequest.streamUrl),
            liveChannels = launchRequest.liveChannels,
            currentLiveChannelIndex = launchRequest.initialLiveChannelIndex,
            activeLiveChannelKey = launchRequest.liveChannelKey,
            epgSummary = launchRequest.epgSummary,
            availableExternalTracks = if (launchRequest.isSampleDiagnostics && !launchRequest.isLiveStream) {
                (launchRequest.externalSubtitles + SampleStreams.bundledSampleSubtitles).distinctBy { it.id }
            } else {
                launchRequest.externalSubtitles
            },
            rankedSources = launchRequest.rankedSources
        )
    )

    val uiState: StateFlow<PlayerUiState> = combine(
        playerController.snapshot,
        foundationRepository.preferences,
        internalState
    ) { exo, prefs, internal ->
        val overlayText = resolveOverlaySubtitle(
            exo = exo,
            internal = internal,
            syncOffsetMs = prefs.subtitleSyncOffsetMs
        )
        val isRtl = internal.activeExternalTrack?.isRtl
            ?: exo.embeddedSubtitleTracks.firstOrNull { it.isSelected }?.isRtl
            ?: prefs.preferArabicSubtitles

        PlayerUiState(
            title = internal.title,
            subtitleLabel = internal.subtitleLabel,
            streamUrl = internal.streamUrl,
            streamFormat = internal.streamFormat,
            isLiveStream = internal.isLiveStream,
            isEmbed = internal.isEmbed,
            isSampleDiagnostics = launchRequest.isSampleDiagnostics,
            resizeMode = internal.resizeMode,
            liveChannels = internal.liveChannels,
            currentLiveChannelIndex = internal.currentLiveChannelIndex,
            activeLiveChannelKey = internal.activeLiveChannelKey,
            epgSummary = internal.epgSummary,
            exoSnapshot = exo,
            preferences = prefs,
            activePanel = internal.activePanel,
            activeSubtitleTrackId = internal.activeSubtitleTrackId,
            activeSubtitleIsRtl = isRtl,
            customLoadedCues = internal.customLoadedCues,
            activeOverlayCueText = overlayText,
            availableExternalTracks = internal.availableExternalTracks,
            rankedSources = internal.rankedSources,
            failedSourceUrls = internal.failedSourceUrls,
            failoverNotice = internal.failoverNotice,
            exhaustedErrorMessage = internal.exhaustedErrorMessage,
            providerSearchLoading = internal.providerSearchLoading,
            providerStatusMessage = internal.providerStatusMessage,
            resumeBannerText = internal.resumeBannerText
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = PlayerUiState(
            title = launchRequest.title,
            subtitleLabel = launchRequest.subtitleLabel,
            streamUrl = launchRequest.streamUrl,
            streamFormat = launchRequest.streamFormat,
            isLiveStream = launchRequest.isLiveStream,
            isEmbed = launchRequest.isEmbed || OpenStreamCatalog.isAllowedWebEmbedUrl(launchRequest.streamUrl),
            isSampleDiagnostics = launchRequest.isSampleDiagnostics,
            liveChannels = launchRequest.liveChannels,
            currentLiveChannelIndex = launchRequest.initialLiveChannelIndex,
            activeLiveChannelKey = launchRequest.liveChannelKey,
            epgSummary = launchRequest.epgSummary,
            rankedSources = launchRequest.rankedSources
        )
    )

    init {
        startPlaybackWithSavedProgress()
        startProgressTicker()
        observeAutomaticFailover()
    }

    private fun observeAutomaticFailover() {
        viewModelScope.launch {
            playerController.snapshot.collect { snap ->
                val errorMsg = snap.errorMessage
                if (errorMsg != null && snap.errorEventSeq != lastHandledErrorSeq) {
                    lastHandledErrorSeq = snap.errorEventSeq
                    if (internalState.value.isLiveStream) return@collect

                    val currentUrl = internalState.value.streamUrl
                    val posMs = snap.currentPositionMs.coerceAtLeast(
                        internalState.value.lastKnownGoodPositionMs
                    )
                    val transition = failoverMachine.recordPlaybackFailure(
                        lastPositionMs = posMs,
                        failureMessage = errorMsg
                    )
                    val updatedFailed = internalState.value.failedSourceUrls + currentUrl.trim().lowercase()
                    val nextSource = transition.nextSource
                    if (nextSource != null) {
                        val prefs = foundationRepository.preferences.value
                        val nextIsEmbed = nextSource.candidate.isEmbed ||
                            OpenStreamCatalog.isAllowedWebEmbedUrl(nextSource.candidate.streamUrl)
                        internalState.value = internalState.value.copy(
                            streamUrl = nextSource.candidate.streamUrl,
                            streamFormat = nextSource.candidate.format,
                            userAgent = nextSource.candidate.userAgent,
                            isEmbed = nextIsEmbed,
                            failedSourceUrls = updatedFailed,
                            failoverNotice = transition.statusNotice,
                            exhaustedErrorMessage = null
                        )
                        if (nextIsEmbed) {
                            playerController.player.stop()
                            playerController.player.clearMediaItems()
                        } else {
                            playerController.prepareMedia(
                                streamUrl = nextSource.candidate.streamUrl,
                                streamFormat = nextSource.candidate.format,
                                externalSubtitles = nextSource.candidate.subtitles,
                                startPositionMs = transition.preservedPositionMs,
                                preferArabicSubtitles = prefs.preferArabicSubtitles,
                                isLiveStream = false,
                                userAgent = nextSource.candidate.userAgent,
                                preferences = prefs
                            )
                        }
                    } else {
                        internalState.value = internalState.value.copy(
                            failedSourceUrls = updatedFailed,
                            failoverNotice = null,
                            exhaustedErrorMessage = transition.exhaustedMessage ?: errorMsg
                        )
                    }
                } else if (snap.isPlaying && snap.currentPositionMs > 0L) {
                    internalState.value = internalState.value.copy(
                        lastKnownGoodPositionMs = snap.currentPositionMs,
                        exhaustedErrorMessage = null
                    )
                }
            }
        }
    }

    private fun startPlaybackWithSavedProgress() {
        viewModelScope.launch {
            val prefs = foundationRepository.preferences.value

            if (launchRequest.isLiveStream) {
                launchRequest.liveChannelKey?.let { key ->
                    onLiveChannelChanged?.invoke(key)
                    iptvRepository?.recordChannelWatched(key)
                }
                playerController.prepareMedia(
                    streamUrl = internalState.value.streamUrl,
                    streamFormat = internalState.value.streamFormat,
                    externalSubtitles = emptyList(),
                    startPositionMs = 0L,
                    preferArabicSubtitles = prefs.preferArabicSubtitles,
                    isLiveStream = true,
                    userAgent = internalState.value.userAgent,
                    preferences = prefs
                )
                return@launch
            }

            if (internalState.value.isEmbed) {
                playerController.player.stop()
                playerController.player.clearMediaItems()
                return@launch
            }

            val saved = watchProgressRepository.getProgress(launchRequest.mediaKey)
            val startPos = saved?.positionMs ?: 0L

            val resumeNote = if (startPos >= 5_000L) {
                "متابعة من ${formatDuration(startPos)}"
            } else {
                null
            }
            internalState.value = internalState.value.copy(
                resumeBannerText = resumeNote,
                lastKnownGoodPositionMs = startPos
            )

            playerController.prepareMedia(
                streamUrl = internalState.value.streamUrl,
                streamFormat = internalState.value.streamFormat,
                externalSubtitles = emptyList(),
                startPositionMs = startPos,
                preferArabicSubtitles = prefs.preferArabicSubtitles,
                isLiveStream = false,
                userAgent = internalState.value.userAgent,
                preferences = prefs
            )

            // Auto-select preferred Arabic or English subtitle if explicitly available for this title
            val preferredTrack = if (prefs.preferArabicSubtitles) {
                internalState.value.availableExternalTracks.firstOrNull {
                    it.languageCode.startsWith("ar", ignoreCase = true)
                } ?: internalState.value.availableExternalTracks.firstOrNull()
            } else {
                internalState.value.availableExternalTracks.firstOrNull {
                    it.languageCode.startsWith("en", ignoreCase = true)
                } ?: internalState.value.availableExternalTracks.firstOrNull()
            }
            if (preferredTrack != null) {
                selectExternalSubtitle(preferredTrack)
            }
        }
    }

    private fun startProgressTicker() {
        viewModelScope.launch {
            var ticks = 0
            while (isActive) {
                playerController.refreshPosition()
                ticks++
                if (!internalState.value.isLiveStream &&
                    ticks % 10 == 0 &&
                    playerController.snapshot.value.isPlaying
                ) {
                    persistWatchProgress()
                }
                delay(500L)
            }
        }
    }

    fun togglePlayPause() {
        playerController.togglePlayPause()
        if (!internalState.value.isLiveStream) {
            viewModelScope.launch { persistWatchProgress() }
        }
    }

    fun seekBy(deltaMs: Long) {
        if (internalState.value.isLiveStream) return
        playerController.seekBy(deltaMs)
        viewModelScope.launch { persistWatchProgress() }
    }

    fun switchLiveChannel(delta: Int) {
        val queue = internalState.value.liveChannels
        if (queue.isEmpty()) return
        val currentIdx = internalState.value.currentLiveChannelIndex.coerceAtLeast(0)
        val nextIdx = ((currentIdx + delta) % queue.size + queue.size) % queue.size
        selectLiveChannel(nextIdx)
    }

    fun selectLiveChannel(index: Int) {
        val queue = internalState.value.liveChannels
        val channel = queue.getOrNull(index) ?: return
        val subtitle = listOfNotNull(
            channel.categoryLabel.takeIf { it.isNotBlank() },
            channel.language.takeIf { it.isNotBlank() && it != "Unspecified" },
            channel.country.takeIf { it.isNotBlank() && it != "Global" }
        ).joinToString(" · ")

        internalState.value = internalState.value.copy(
            title = channel.name,
            subtitleLabel = subtitle,
            streamUrl = channel.streamUrl,
            streamFormat = StreamFormat.AUTO,
            userAgent = channel.userAgent,
            currentLiveChannelIndex = index,
            activeLiveChannelKey = channel.channelKey,
            epgSummary = channel.epgSummary,
            activePanel = PlayerPanel.NONE,
            providerStatusMessage = null
        )

        onLiveChannelChanged?.invoke(channel.channelKey)
        viewModelScope.launch {
            iptvRepository?.recordChannelWatched(channel.channelKey)
        }

        val prefs = foundationRepository.preferences.value
        playerController.prepareMedia(
            streamUrl = channel.streamUrl,
            streamFormat = StreamFormat.AUTO,
            externalSubtitles = emptyList(),
            startPositionMs = 0L,
            preferArabicSubtitles = prefs.preferArabicSubtitles,
            isLiveStream = true,
            userAgent = channel.userAgent,
            preferences = prefs
        )
    }

    fun cycleResizeMode() {
        val entries = PlayerResizeMode.entries
        val nextIndex = (entries.indexOf(internalState.value.resizeMode) + 1) % entries.size
        internalState.value = internalState.value.copy(resizeMode = entries[nextIndex])
    }

    fun openPanel(panel: PlayerPanel) {
        if (panel == PlayerPanel.SUBTITLES && internalState.value.isLiveStream) return
        internalState.value = internalState.value.copy(activePanel = panel)
    }

    fun closePanel() {
        internalState.value = internalState.value.copy(activePanel = PlayerPanel.NONE)
    }

    fun selectAudioTrack(option: AudioTrackOption) {
        playerController.selectAudioTrack(option)
    }

    fun disableSubtitles() {
        playerController.selectEmbeddedSubtitle(null)
        internalState.value = internalState.value.copy(
            activeSubtitleTrackId = null,
            activeExternalTrack = null,
            customLoadedCues = emptyList()
        )
    }

    fun selectEmbeddedSubtitle(option: SubtitleTrackOption) {
        playerController.selectEmbeddedSubtitle(option)
        internalState.value = internalState.value.copy(
            activeSubtitleTrackId = option.id,
            activeExternalTrack = null,
            customLoadedCues = emptyList()
        )
    }

    fun selectExternalSubtitle(track: ExternalSubtitleTrack) {
        playerController.selectEmbeddedSubtitle(null)
        viewModelScope.launch {
            internalState.value = internalState.value.copy(
                providerStatusMessage = "جاري تحميل ${track.label}..."
            )
            val result = subtitleRepository.loadSubtitleCues(track)
            result.onSuccess { cues ->
                internalState.value = internalState.value.copy(
                    activeSubtitleTrackId = track.id,
                    activeExternalTrack = track,
                    customLoadedCues = cues,
                    providerStatusMessage = if (cues.isEmpty()) {
                        "ملف الترجمة لا يحتوي على نصوص صالحة."
                    } else {
                        "تم تفعيل: ${track.label} (${cues.size} سطر)"
                    }
                )
            }.onFailure { err ->
                internalState.value = internalState.value.copy(
                    providerStatusMessage = err.message ?: "تعذر تحميل ملف الترجمة."
                )
            }
        }
    }

    fun attachExternalSubtitleUrl(rawUrl: String) {
        val cleaned = rawUrl.trim()
        if (!cleaned.startsWith("http://") && !cleaned.startsWith("https://")) {
            internalState.value = internalState.value.copy(
                providerStatusMessage = "أدخل رابط .srt أو .vtt يبدأ بـ http:// أو https://"
            )
            return
        }
        val format = SubtitleFormat.inferFromUrl(cleaned)
        val track = ExternalSubtitleTrack(
            id = "custom_${cleaned.hashCode()}",
            label = "ترجمة خارجية (${format.name})",
            languageCode = if (foundationRepository.preferences.value.preferArabicSubtitles) "ar" else "en",
            url = cleaned,
            format = format,
            providerName = "رابط مخصص"
        )
        internalState.value = internalState.value.copy(
            availableExternalTracks = (listOf(track) + internalState.value.availableExternalTracks)
                .distinctBy { it.id }
        )
        selectExternalSubtitle(track)
    }

    fun searchProviderSubtitles() {
        viewModelScope.launch {
            val prefs = foundationRepository.preferences.value
            internalState.value = internalState.value.copy(
                providerSearchLoading = true,
                providerStatusMessage = "جاري البحث عن ملفات الترجمة..."
            )

            when (
                val result = subtitleRepository.searchProviderSubtitles(
                    tmdbId = launchRequest.tmdbId,
                    query = internalState.value.title,
                    mediaType = launchRequest.mediaType,
                    seasonNumber = launchRequest.seasonNumber,
                    episodeNumber = launchRequest.episodeNumber,
                    preferArabic = prefs.preferArabicSubtitles,
                    addonBaseUrl = prefs.subtitleAddonUrl
                )
            ) {
                is SubtitleProviderResult.Available -> {
                    val orderedIncoming = if (prefs.preferArabicSubtitles) {
                        result.tracks.sortedByDescending {
                            it.languageCode.startsWith("ar", ignoreCase = true)
                        }
                    } else {
                        result.tracks
                    }
                    val merged = (orderedIncoming + internalState.value.availableExternalTracks)
                        .distinctBy { it.id }
                    val arCount = result.tracks.count {
                        it.languageCode.startsWith("ar", ignoreCase = true)
                    }
                    val msg = if (prefs.preferArabicSubtitles && arCount > 0) {
                        "تم العثور على $arCount ترجمة عربية (${result.tracks.size} إجمالاً) — اضغط على أي ترجمة لتحميلها وتفعيلها."
                    } else {
                        "تم العثور على ${result.tracks.size} ملف ترجمة — اضغط على أي ترجمة لتحميلها وتفعيلها."
                    }
                    internalState.value = internalState.value.copy(
                        providerSearchLoading = false,
                        availableExternalTracks = merged,
                        providerStatusMessage = msg
                    )
                }
                SubtitleProviderResult.NoResults -> {
                    internalState.value = internalState.value.copy(
                        providerSearchLoading = false,
                        providerStatusMessage = "لم يتم العثور على ترجمات لهذا العنوان."
                    )
                }
                SubtitleProviderResult.MissingCredentials -> {
                    internalState.value = internalState.value.copy(
                        providerSearchLoading = false,
                        providerStatusMessage = "لم يتم إعداد خدمة الترجمة بعد — يمكنك استخدام ترجمة خارجية أو إضافة ترجمات من الإعدادات."
                    )
                }
                is SubtitleProviderResult.Error -> {
                    internalState.value = internalState.value.copy(
                        providerSearchLoading = false,
                        providerStatusMessage = result.message
                    )
                }
            }
        }
    }

    fun failoverToNextSource() {
        if (internalState.value.isLiveStream) return
        val currentPos = playerController.snapshot.value.currentPositionMs.coerceAtLeast(
            internalState.value.lastKnownGoodPositionMs
        )
        val transition = failoverMachine.recordPlaybackFailure(
            lastPositionMs = currentPos,
            failureMessage = "تبديل يدوي للسيرفر التالي"
        )
        val next = transition.nextSource
        if (next != null) {
            switchRankedSource(next)
        } else {
            internalState.value = internalState.value.copy(
                failoverNotice = "لا توجد سيرفرات بديلة أخرى متاحة حالياً."
            )
        }
    }

    fun switchRankedSource(source: RankedStreamSource) {
        val cleaned = source.candidate.streamUrl.trim()
        val isEmbedSource = source.candidate.isEmbed || OpenStreamCatalog.isAllowedWebEmbedUrl(cleaned)
        val currentPos = if (internalState.value.isLiveStream) 0L else {
            playerController.snapshot.value.currentPositionMs.coerceAtLeast(
                internalState.value.lastKnownGoodPositionMs
            )
        }
        val preserved = failoverMachine.selectManualSource(cleaned, currentPos)
        val prefs = foundationRepository.preferences.value
        internalState.value = internalState.value.copy(
            streamUrl = cleaned,
            streamFormat = source.candidate.format,
            userAgent = source.candidate.userAgent,
            isEmbed = isEmbedSource,
            activePanel = PlayerPanel.NONE,
            failoverNotice = "تم التبديل إلى ${source.candidate.providerName} (${source.qualityBadge})",
            exhaustedErrorMessage = null,
            providerStatusMessage = null
        )
        if (isEmbedSource) {
            playerController.player.stop()
            playerController.player.clearMediaItems()
        } else {
            playerController.prepareMedia(
                streamUrl = cleaned,
                streamFormat = source.candidate.format,
                externalSubtitles = source.candidate.subtitles,
                startPositionMs = preserved,
                preferArabicSubtitles = prefs.preferArabicSubtitles,
                isLiveStream = internalState.value.isLiveStream,
                userAgent = source.candidate.userAgent,
                preferences = prefs
            )
        }
    }

    fun switchStreamSource(newUrl: String, format: StreamFormat = StreamFormat.AUTO) {
        val cleaned = newUrl.trim()
        if (!cleaned.startsWith("http://") && !cleaned.startsWith("https://")) {
            internalState.value = internalState.value.copy(
                providerStatusMessage = "يجب أن يبدأ رابط البث بـ http:// أو https://"
            )
            return
        }
        val currentPos = if (internalState.value.isLiveStream) 0L else {
            playerController.snapshot.value.currentPositionMs.coerceAtLeast(
                internalState.value.lastKnownGoodPositionMs
            )
        }
        val preserved = failoverMachine.selectManualSource(cleaned, currentPos)
        val prefs = foundationRepository.preferences.value
        val isEmbedSource = OpenStreamCatalog.isAllowedWebEmbedUrl(cleaned)
        internalState.value = internalState.value.copy(
            streamUrl = cleaned,
            streamFormat = format,
            isEmbed = isEmbedSource,
            activePanel = PlayerPanel.NONE,
            failoverNotice = null,
            exhaustedErrorMessage = null,
            providerStatusMessage = null
        )
        if (isEmbedSource) {
            playerController.player.stop()
            playerController.player.clearMediaItems()
        } else {
            playerController.prepareMedia(
                streamUrl = cleaned,
                streamFormat = format,
                externalSubtitles = emptyList(),
                startPositionMs = preserved,
                preferArabicSubtitles = prefs.preferArabicSubtitles,
                isLiveStream = internalState.value.isLiveStream,
                userAgent = internalState.value.userAgent,
                preferences = prefs
            )
        }
    }

    fun retryPlayback() {
        val currentPos = if (internalState.value.isLiveStream) 0L else {
            playerController.snapshot.value.currentPositionMs.coerceAtLeast(
                internalState.value.lastKnownGoodPositionMs
            )
        }
        val prefs = foundationRepository.preferences.value
        internalState.value = internalState.value.copy(
            exhaustedErrorMessage = null
        )
        playerController.prepareMedia(
            streamUrl = internalState.value.streamUrl,
            streamFormat = internalState.value.streamFormat,
            externalSubtitles = emptyList(),
            startPositionMs = currentPos,
            preferArabicSubtitles = prefs.preferArabicSubtitles,
            isLiveStream = internalState.value.isLiveStream,
            userAgent = internalState.value.userAgent,
            preferences = prefs
        )
    }

    fun adjustSubtitleSync(deltaMs: Long) {
        val updated = foundationRepository.preferences.value.subtitleSyncOffsetMs + deltaMs
        foundationRepository.updateSubtitleSyncOffsetMs(updated)
    }

    fun resetSubtitleSync() {
        foundationRepository.updateSubtitleSyncOffsetMs(0L)
    }

    fun toggleArabicPreference() {
        val next = !foundationRepository.preferences.value.preferArabicSubtitles
        foundationRepository.setPreferArabicSubtitles(next)
    }

    fun cycleSubtitleFontSize() {
        val entries = SubtitleFontSize.entries
        val idx = entries.indexOf(foundationRepository.preferences.value.subtitleFontSize)
        foundationRepository.updateSubtitleFontSize(entries[(idx + 1) % entries.size])
    }

    fun cycleSubtitleColor() {
        val entries = SubtitleColor.entries
        val idx = entries.indexOf(foundationRepository.preferences.value.subtitleColor)
        foundationRepository.updateSubtitleColor(entries[(idx + 1) % entries.size])
    }

    suspend fun persistWatchProgress() {
        if (internalState.value.isLiveStream) return
        playerController.refreshPosition()
        val snap = playerController.snapshot.value
        val state = internalState.value
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) {
            watchProgressRepository.saveProgress(
                mediaKey = launchRequest.mediaKey,
                tmdbId = launchRequest.tmdbId,
                mediaType = launchRequest.mediaType,
                seasonNumber = launchRequest.seasonNumber,
                episodeNumber = launchRequest.episodeNumber,
                title = state.title,
                subtitleLabel = state.subtitleLabel,
                posterUrl = launchRequest.posterUrl,
                backdropUrl = launchRequest.backdropUrl,
                streamUrl = state.streamUrl,
                positionMs = snap.currentPositionMs,
                durationMs = snap.durationMs
            )
        }
    }

    fun persistWatchProgressOnDispose() {
        if (internalState.value.isLiveStream) return
        playerController.refreshPosition()
        val snap = playerController.snapshot.value
        val state = internalState.value
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            watchProgressRepository.saveProgress(
                mediaKey = launchRequest.mediaKey,
                tmdbId = launchRequest.tmdbId,
                mediaType = launchRequest.mediaType,
                seasonNumber = launchRequest.seasonNumber,
                episodeNumber = launchRequest.episodeNumber,
                title = state.title,
                subtitleLabel = state.subtitleLabel,
                posterUrl = launchRequest.posterUrl,
                backdropUrl = launchRequest.backdropUrl,
                streamUrl = state.streamUrl,
                positionMs = snap.currentPositionMs,
                durationMs = snap.durationMs
            )
        }
    }

    override fun onCleared() {
        persistWatchProgressOnDispose()
        playerController.release()
        super.onCleared()
    }

    private fun resolveOverlaySubtitle(
        exo: ExoPlayerSnapshot,
        internal: InternalPlayerState,
        syncOffsetMs: Long
    ): String {
        return if (internal.activeExternalTrack != null) {
            SubtitleCueParser.findActiveText(
                cues = internal.customLoadedCues,
                positionMs = exo.currentPositionMs,
                syncOffsetMs = syncOffsetMs
            )
        } else {
            exo.embeddedSubtitleText
        }
    }

    private data class InternalPlayerState(
        val title: String,
        val subtitleLabel: String,
        val streamUrl: String,
        val streamFormat: StreamFormat,
        val userAgent: String? = null,
        val isLiveStream: Boolean = false,
        val isEmbed: Boolean = false,
        val resizeMode: PlayerResizeMode = PlayerResizeMode.FIT,
        val liveChannels: List<LiveChannelQueueItem> = emptyList(),
        val currentLiveChannelIndex: Int = -1,
        val activeLiveChannelKey: String? = null,
        val epgSummary: String? = null,
        val activePanel: PlayerPanel = PlayerPanel.NONE,
        val activeSubtitleTrackId: String? = null,
        val activeExternalTrack: ExternalSubtitleTrack? = null,
        val customLoadedCues: List<TimedSubtitleCue> = emptyList(),
        val availableExternalTracks: List<ExternalSubtitleTrack> = emptyList(),
        val rankedSources: List<RankedStreamSource> = emptyList(),
        val failedSourceUrls: Set<String> = emptySet(),
        val failoverNotice: String? = null,
        val exhaustedErrorMessage: String? = null,
        val lastKnownGoodPositionMs: Long = 0L,
        val providerSearchLoading: Boolean = false,
        val providerStatusMessage: String? = null,
        val resumeBannerText: String? = null
    )
}

fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
