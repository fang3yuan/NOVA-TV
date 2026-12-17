package com.novatv.app.player

import com.novatv.app.data.model.RankedStreamSource

/**
 * Pure JVM failover state machine for automatic multi-source recovery:
 * - Marks failed source URLs so they are never retried in a loop.
 * - Advances to the next best eligible ranked source.
 * - Preserves intended media playback position across failover switches.
 * - Enforces a bounded maxAttempts cap and never fabricates sample video fallbacks.
 */
data class FailoverTransition(
    val nextSource: RankedStreamSource?,
    val preservedPositionMs: Long,
    val attemptNumber: Int,
    val statusNotice: String?,
    val exhaustedMessage: String?
)

class PlaybackFailoverStateMachine(
    private val rankedSources: List<RankedStreamSource>,
    initialUrl: String,
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS
) {
    private val failedUrls = linkedSetOf<String>()
    private var currentUrl: String = normalizeUrl(initialUrl)
    private var attemptsUsed: Int = 1

    val failedSourceCount: Int get() = failedUrls.size
    val totalAttempts: Int get() = attemptsUsed

    fun hasFailed(url: String): Boolean = normalizeUrl(url) in failedUrls

    fun remainingEligibleSources(): List<RankedStreamSource> =
        rankedSources.filter { normalizeUrl(it.candidate.streamUrl) !in failedUrls }

    fun recordPlaybackFailure(
        lastPositionMs: Long,
        failureMessage: String
    ): FailoverTransition {
        if (currentUrl.isNotBlank()) {
            failedUrls += currentUrl
        }
        val preservedPos = lastPositionMs.coerceAtLeast(0L)

        if (attemptsUsed >= maxAttempts) {
            return FailoverTransition(
                nextSource = null,
                preservedPositionMs = preservedPos,
                attemptNumber = attemptsUsed,
                statusNotice = null,
                exhaustedMessage = "Stopped automatic failover after $attemptsUsed attempts ($failureMessage)."
            )
        }

        val next = rankedSources.firstOrNull { source ->
            val key = normalizeUrl(source.candidate.streamUrl)
            key.isNotBlank() && key !in failedUrls
        }

        if (next == null) {
            return FailoverTransition(
                nextSource = null,
                preservedPositionMs = preservedPos,
                attemptNumber = attemptsUsed,
                statusNotice = null,
                exhaustedMessage = if (rankedSources.isEmpty()) {
                    failureMessage
                } else {
                    "All ${rankedSources.size} compatible stream source(s) failed ($failureMessage)."
                }
            )
        }

        attemptsUsed++
        currentUrl = normalizeUrl(next.candidate.streamUrl)
        return FailoverTransition(
            nextSource = next,
            preservedPositionMs = preservedPos,
            attemptNumber = attemptsUsed,
            statusNotice = "Source failed · Switching to ${next.candidate.providerName} (${next.qualityBadge}) [$attemptsUsed/$maxAttempts]",
            exhaustedMessage = null
        )
    }

    fun selectManualSource(streamUrl: String, currentPositionMs: Long): Long {
        currentUrl = normalizeUrl(streamUrl)
        return currentPositionMs.coerceAtLeast(0L)
    }

    private fun normalizeUrl(url: String): String = url.trim().lowercase()

    companion object {
        const val DEFAULT_MAX_ATTEMPTS = 8
    }
}
