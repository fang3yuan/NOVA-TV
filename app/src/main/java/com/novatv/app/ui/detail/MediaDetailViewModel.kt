package com.novatv.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.novatv.app.data.model.CanonicalMediaRequest
import com.novatv.app.data.model.CatalogResult
import com.novatv.app.data.model.EpisodeItem
import com.novatv.app.data.model.MediaDetails
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.PlayerLaunchRequest
import com.novatv.app.data.model.ExternalSubtitleTrack
import com.novatv.app.data.playback.FindAndPlayResolver
import com.novatv.app.data.playback.StremioStreamSourceAdapter
import com.novatv.app.data.repository.AddonRepository
import com.novatv.app.data.repository.CatalogRepository
import com.novatv.app.data.repository.FoundationRepository
import com.novatv.app.data.repository.SubtitleProviderResult
import com.novatv.app.data.repository.SubtitleRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MediaDetailUiState(
    val isLoading: Boolean = true,
    val missingCredentials: Boolean = false,
    val errorMessage: String? = null,
    val details: MediaDetails? = null,
    val isFavorite: Boolean = false,
    val selectedSeasonNumber: Int? = null,
    val episodes: List<EpisodeItem> = emptyList(),
    val isLoadingEpisodes: Boolean = false,
    val episodesError: String? = null,
    val isResolvingPlayback: Boolean = false,
    val resolvingTargetLabel: String? = null,
    val playbackResolutionError: String? = null,
    val providerNotices: List<String> = emptyList()
)

class MediaDetailViewModel(
    private val mediaType: MediaType,
    private val mediaId: Int,
    private val catalogRepository: CatalogRepository,
    private val addonRepository: AddonRepository? = null,
    private val findAndPlayResolver: FindAndPlayResolver? = null,
    private val subtitleRepository: SubtitleRepository? = null,
    private val foundationRepository: FoundationRepository? = null
) : ViewModel() {

    private val effectiveResolver: FindAndPlayResolver? by lazy {
        findAndPlayResolver ?: addonRepository?.let { repo ->
            FindAndPlayResolver(adapters = listOf(StremioStreamSourceAdapter(repo)))
        }
    }

    private val detailSnapshot = MutableStateFlow(DetailSnapshot())
    // One subtitle lookup per title/episode while this detail screen remains alive.
    private val arabicSubtitleCache = mutableMapOf<String, List<ExternalSubtitleTrack>>()

    private companion object {
        val ARABIC_SCRIPT = Regex("[\\u0600-\\u06FF]")
    }
    private val _launchEvents = MutableSharedFlow<PlayerLaunchRequest>(extraBufferCapacity = 1)
    val launchEvents: SharedFlow<PlayerLaunchRequest> = _launchEvents.asSharedFlow()

    val uiState: StateFlow<MediaDetailUiState> = combine(
        detailSnapshot,
        catalogRepository.observeIsFavorite(mediaType, mediaId)
    ) { snap, isFavorite ->
        MediaDetailUiState(
            isLoading = snap.isLoading,
            missingCredentials = snap.missingCredentials,
            errorMessage = snap.errorMessage,
            details = snap.details,
            isFavorite = isFavorite,
            selectedSeasonNumber = snap.selectedSeasonNumber,
            episodes = snap.episodes,
            isLoadingEpisodes = snap.isLoadingEpisodes,
            episodesError = snap.episodesError,
            isResolvingPlayback = snap.isResolvingPlayback,
            resolvingTargetLabel = snap.resolvingTargetLabel,
            playbackResolutionError = snap.playbackResolutionError,
            providerNotices = snap.providerNotices
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MediaDetailUiState()
    )

    init {
        loadDetails()
    }

    fun loadDetails() {
        viewModelScope.launch {
            detailSnapshot.value = DetailSnapshot(isLoading = true)
            when (val result = catalogRepository.getMediaDetails(mediaType, mediaId)) {
                is CatalogResult.Success -> {
                    val details = result.data
                    catalogRepository.recordRecentlyViewed(details.toSummary())

                    val defaultSeason = details.seasons
                        .firstOrNull { it.seasonNumber > 0 }?.seasonNumber
                        ?: details.seasons.firstOrNull()?.seasonNumber

                    detailSnapshot.value = DetailSnapshot(
                        isLoading = false,
                        details = details,
                        selectedSeasonNumber = defaultSeason
                    )

                    if (mediaType == MediaType.SERIES && defaultSeason != null) {
                        loadSeason(defaultSeason)
                    }
                }
                CatalogResult.MissingCredentials -> {
                    detailSnapshot.value = DetailSnapshot(
                        isLoading = false,
                        missingCredentials = true
                    )
                }
                is CatalogResult.Error -> {
                    detailSnapshot.value = DetailSnapshot(
                        isLoading = false,
                        errorMessage = result.message
                    )
                }
            }
        }
    }

    fun selectSeason(seasonNumber: Int) {
        if (detailSnapshot.value.selectedSeasonNumber == seasonNumber && detailSnapshot.value.episodes.isNotEmpty()) {
            return
        }
        loadSeason(seasonNumber)
    }

    fun toggleFavorite() {
        val summary = detailSnapshot.value.details?.toSummary() ?: return
        viewModelScope.launch {
            catalogRepository.toggleFavorite(summary)
        }
    }

    fun dismissPlaybackError() {
        detailSnapshot.value = detailSnapshot.value.copy(
            playbackResolutionError = null,
            providerNotices = emptyList()
        )
    }

    fun playPrimaryTitle() {
        val snap = detailSnapshot.value
        val details = snap.details ?: return
        if (mediaType == MediaType.SERIES) {
            val targetEpisode = snap.episodes.firstOrNull()
            if (targetEpisode == null) {
                detailSnapshot.value = snap.copy(
                    playbackResolutionError = "اختر حلقة محددة من القائمة أدناه بعد اكتمال التحميل.",
                    providerNotices = emptyList()
                )
                return
            }
            playEpisode(targetEpisode)
        } else {
            resolveAndLaunch(details = details, episode = null)
        }
    }

    fun playEpisode(episode: EpisodeItem) {
        val details = detailSnapshot.value.details ?: return
        resolveAndLaunch(details = details, episode = episode)
    }

    private fun resolveAndLaunch(details: MediaDetails, episode: EpisodeItem?) {
        val resolver = effectiveResolver
        if (resolver == null) {
            detailSnapshot.value = detailSnapshot.value.copy(
                playbackResolutionError = "لا توجد مصادر بث مفعّلة. فعّل الإضافات أو حساب Xtream أو قوائم IPTV من الإعدادات.",
                providerNotices = emptyList()
            )
            return
        }

        val targetLabel = if (episode != null) {
            "الموسم ${episode.seasonNumber} · الحلقة ${episode.episodeNumber} · ${episode.name}"
        } else {
            details.title
        }

        val subtitleLabel = if (episode != null) {
            "الموسم ${episode.seasonNumber} · الحلقة ${episode.episodeNumber} · ${episode.name}"
        } else {
            listOfNotNull(
                details.mediaType.displayLabel,
                details.releaseYear.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
        }

        val mediaKey = if (episode != null && details.mediaType == MediaType.SERIES) {
            "tv_${details.id}_s${episode.seasonNumber}_e${episode.episodeNumber}"
        } else {
            "${details.mediaType.routeValue}_${details.id}"
        }

        val canonicalRequest = CanonicalMediaRequest(
            mediaKey = mediaKey,
            tmdbId = details.id,
            imdbId = details.imdbId,
            mediaType = details.mediaType,
            title = details.title,
            seasonNumber = episode?.seasonNumber,
            episodeNumber = episode?.episodeNumber,
            releaseYear = details.releaseYear,
            posterUrl = details.posterUrl,
            backdropUrl = details.backdropUrl,
            subtitleLabel = subtitleLabel
        )

        viewModelScope.launch {
            detailSnapshot.value = detailSnapshot.value.copy(
                isResolvingPlayback = true,
                resolvingTargetLabel = targetLabel,
                playbackResolutionError = null,
                providerNotices = emptyList()
            )

            val result = resolver.resolve(canonicalRequest)
            val best = result.selectedSource

            detailSnapshot.value = detailSnapshot.value.copy(
                isResolvingPlayback = best != null,
                resolvingTargetLabel = if (best != null) "التحقق من وجود ترجمة عربية..." else null,
                playbackResolutionError = if (best == null) {
                    result.failureReason ?: "لا توجد مصادر تشغيل متوافقة حالياً."
                } else {
                    null
                },
                providerNotices = result.providerErrors
            )

            if (best != null) {

                val embeddedArabic = best.candidate.subtitles.filter {
                    it.languageCode.startsWith("ar", ignoreCase = true)
                }
                val arabicTracks = if (embeddedArabic.isNotEmpty()) {
                    embeddedArabic
                } else {
                    findArabicSubtitles(canonicalRequest)
                }

                if (arabicTracks.isEmpty()) {
                    detailSnapshot.value = detailSnapshot.value.copy(
                        isResolvingPlayback = false,
                        resolvingTargetLabel = null,
                        playbackResolutionError = "لم نتمكن من تأكيد وجود ترجمة عربية لهذا العنوان. لم نشغّل الفيديو لتجنب فتحه بلا ترجمة.",
                        providerNotices = listOf("يتم فحص نتائج الترجمة عند طلب التشغيل فقط، دون فحص جماعي للمكتبة أو تكرار الطلب تلقائياً.")
                    )
                    return@launch
                }

                resolver.rememberWorkingProvider(
                    mediaType = canonicalRequest.mediaType,
                    tmdbId = canonicalRequest.tmdbId,
                    providerName = best.candidate.providerName
                )
                // Keep Arabic subtitles available if playback has to fail over to another source.
                val playableRankedSources = result.rankedSources.map { ranked ->
                    ranked.copy(
                        candidate = ranked.candidate.copy(
                            subtitles = (ranked.candidate.subtitles + arabicTracks).distinctBy { it.url }
                        )
                    )
                }
                val selectedCandidate = playableRankedSources
                    .firstOrNull { it.candidate.id == best.candidate.id }
                    ?.candidate ?: best.candidate.copy(subtitles = arabicTracks)
                val playerSubtitle = listOfNotNull(
                    subtitleLabel.takeIf { it.isNotBlank() },
                    "${best.candidate.providerName} · ${best.qualityBadge}",
                    "ترجمة عربية"
                ).joinToString(" · ")

                detailSnapshot.value = detailSnapshot.value.copy(
                    isResolvingPlayback = false,
                    resolvingTargetLabel = null,
                    playbackResolutionError = null,
                    providerNotices = emptyList()
                )
                _launchEvents.emit(
                    PlayerLaunchRequest(
                        mediaKey = canonicalRequest.mediaKey,
                        tmdbId = canonicalRequest.tmdbId,
                        mediaType = canonicalRequest.mediaType,
                        seasonNumber = canonicalRequest.seasonNumber,
                        episodeNumber = canonicalRequest.episodeNumber,
                        title = canonicalRequest.title,
                        subtitleLabel = playerSubtitle,
                        posterUrl = canonicalRequest.posterUrl,
                        backdropUrl = canonicalRequest.backdropUrl,
                        streamUrl = selectedCandidate.streamUrl,
                        streamFormat = selectedCandidate.format,
                        externalSubtitles = selectedCandidate.subtitles,
                        customUserAgent = selectedCandidate.userAgent,
                        rankedSources = playableRankedSources,
                        isSampleDiagnostics = false,
                        isEmbed = selectedCandidate.isEmbed
                    )
                )
            }
        }
    }

    private suspend fun findArabicSubtitles(
        request: CanonicalMediaRequest
    ): List<ExternalSubtitleTrack> {
        val cached = arabicSubtitleCache[request.mediaKey]
        if (cached != null) return cached

        val repository = subtitleRepository ?: return emptyList()
        val preferences = foundationRepository?.preferences?.value ?: return emptyList()
        val result = repository.searchProviderSubtitles(
            tmdbId = request.tmdbId,
            query = request.title,
            mediaType = request.mediaType,
            seasonNumber = request.seasonNumber,
            episodeNumber = request.episodeNumber,
            preferArabic = true,
            addonBaseUrl = preferences.subtitleAddonUrl
        )
        val candidates = when (result) {
            is SubtitleProviderResult.Available -> result.tracks.filter {
                it.languageCode.startsWith("ar", ignoreCase = true)
            }.take(3)
            else -> emptyList()
        }
        val arabic = candidates.filter { track ->
            val cues = repository.loadSubtitleCues(track).getOrNull().orEmpty()
            cues.isNotEmpty() && cues.any { cue -> ARABIC_SCRIPT.containsMatchIn(cue.text) }
        }
        arabicSubtitleCache[request.mediaKey] = arabic
        return arabic
    }

    private fun loadSeason(seasonNumber: Int) {
        viewModelScope.launch {
            detailSnapshot.value = detailSnapshot.value.copy(
                selectedSeasonNumber = seasonNumber,
                isLoadingEpisodes = true,
                episodesError = null
            )
            when (val result = catalogRepository.getSeasonEpisodes(mediaId, seasonNumber)) {
                is CatalogResult.Success -> {
                    detailSnapshot.value = detailSnapshot.value.copy(
                        episodes = result.data,
                        isLoadingEpisodes = false
                    )
                }
                CatalogResult.MissingCredentials -> {
                    detailSnapshot.value = detailSnapshot.value.copy(
                        episodes = emptyList(),
                        isLoadingEpisodes = false,
                        episodesError = "يلزم تفعيل دليل TMDB لعرض قائمة الحلقات."
                    )
                }
                is CatalogResult.Error -> {
                    detailSnapshot.value = detailSnapshot.value.copy(
                        episodes = emptyList(),
                        isLoadingEpisodes = false,
                        episodesError = result.message
                    )
                }
            }
        }
    }

    private data class DetailSnapshot(
        val isLoading: Boolean = true,
        val missingCredentials: Boolean = false,
        val errorMessage: String? = null,
        val details: MediaDetails? = null,
        val selectedSeasonNumber: Int? = null,
        val episodes: List<EpisodeItem> = emptyList(),
        val isLoadingEpisodes: Boolean = false,
        val episodesError: String? = null,
        val isResolvingPlayback: Boolean = false,
        val resolvingTargetLabel: String? = null,
        val playbackResolutionError: String? = null,
        val providerNotices: List<String> = emptyList()
    )
}
