package com.novatv.app.data.playback

import com.novatv.app.data.model.CanonicalMediaRequest
import com.novatv.app.data.model.FindAndPlayResult
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.ResolutionOption
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope

/**
 * Orchestrates concurrent Find & Play discovery across enabled adapters,
 * deduplicates streams, ranks best compatible quality first, and isolates adapter failures.
 * Never invents streams and never falls back to SampleStreams.
 */
class FindAndPlayResolver(
    private val adapters: List<StreamSourceAdapter>,
    private val capabilitiesProvider: () -> DeviceMediaCapabilities = { DeviceMediaCapabilities.DEFAULT_TV_4K },
    private val preferredResolutionProvider: () -> ResolutionOption = { ResolutionOption.AUTO },
    private val streamCache: ResolvedStreamCache = ResolvedStreamCache(),
    private val circuitBreaker: ProviderCircuitBreaker = ProviderCircuitBreaker()
) {
    private val rememberedProviders = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun rememberWorkingProvider(mediaType: MediaType, tmdbId: Int, providerName: String) {
        if (tmdbId <= 0 || providerName.isBlank()) return
        rememberedProviders["${mediaType.name}:$tmdbId"] = providerName
    }

    fun clearCache() {
        streamCache.clear()
    }

    suspend fun resolve(request: CanonicalMediaRequest): FindAndPlayResult {
        if (request.mediaType == MediaType.SERIES && !request.hasValidEpisodeIdentity) {
            return FindAndPlayResult(
                canonicalRequest = request,
                selectedSource = null,
                rankedSources = emptyList(),
                failureReason = "Select a specific season and episode before resolving series playback."
            )
        }

        val capabilities = capabilitiesProvider()
        val preferredResolution = preferredResolutionProvider()
        val cacheKey = buildString {
            append(request.mediaType.name)
            append('|')
            append(request.tmdbId)
            append('|')
            append(request.seasonNumber ?: 0)
            append('x')
            append(request.episodeNumber ?: 0)
        }
        val remembered = rememberedProviders["${request.mediaType.name}:${request.tmdbId}"]
        val fingerprint = "${preferredResolution.name}|${remembered.orEmpty()}|${adapters.size}"

        streamCache.get(cacheKey, fingerprint)?.let { cached ->
            return cached
        }

        val eligibleAdapters = adapters.filterNot { circuitBreaker.isOpen(it.adapterName) }
        val outputs = supervisorScope {
            eligibleAdapters.map { adapter ->
                async {
                    runCatching { adapter.resolve(request) }.getOrElse { err ->
                        circuitBreaker.recordFailure(adapter.adapterName)
                        AdapterResolutionOutput(
                            adapterName = adapter.adapterName,
                            candidates = emptyList(),
                            errorMessage = err.message ?: "${adapter.adapterName} failed."
                        )
                    }
                }
            }.awaitAll()
        }

        outputs.forEach { out ->
            if (out.candidates.isNotEmpty()) {
                circuitBreaker.recordSuccess(out.adapterName)
            } else if (!out.errorMessage.isNullOrBlank()) {
                circuitBreaker.recordFailure(out.adapterName)
            }
        }

        val rawCandidates = outputs.flatMap { it.candidates }
        val errors = outputs.mapNotNull { out ->
            out.errorMessage?.takeIf { it.isNotBlank() }?.let { "${out.adapterName}: $it" }
        }.distinct()

        val evaluated = rawCandidates
            .distinctBy { it.streamUrl.trim().substringBefore('#').lowercase() }
            .map { StreamQualityRanker.evaluateCandidate(it, capabilities, preferredResolution, remembered) }

        val rejected = evaluated.filterNot { it.isCompatible }
        val ranked = StreamQualityRanker.rank(
            candidates = rawCandidates,
            capabilities = capabilities,
            preferredResolution = preferredResolution,
            rememberedProviderName = remembered
        )

        val failureReason = if (ranked.isEmpty()) {
            when {
                rejected.isNotEmpty() ->
                    "Found ${rejected.size} source(s), none compatible with this device (${rejected.first().rejectionReason})."
                errors.isNotEmpty() ->
                    errors.first()
                else ->
                    "No compatible stream sources found from enabled Stremio addons, Xtream, or IPTV sources."
            }
        } else {
            null
        }

        val result = FindAndPlayResult(
            canonicalRequest = request,
            selectedSource = ranked.firstOrNull(),
            rankedSources = ranked,
            rejectedSources = rejected,
            providerErrors = errors,
            failureReason = failureReason
        )
        if (result.isSuccess) {
            streamCache.put(cacheKey, fingerprint, result)
        }
        return result
    }
}
