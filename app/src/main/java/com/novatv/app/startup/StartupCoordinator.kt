package com.novatv.app.startup

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

enum class StartupPhase {
    PLAYING_INTRO,
    HOLDING_FOR_INIT,
    TRANSITIONING,
    COMPLETED
}

data class StartupUiState(
    val phase: StartupPhase = StartupPhase.PLAYING_INTRO,
    val isLocalInitReady: Boolean = false,
    val isPlaybackReady: Boolean = false,
    val wasSkipped: Boolean = false,
    val hasPlaybackError: Boolean = false
)

/**
 * Process-scoped startup orchestrator ensuring:
 * 1) Local databases and repositories initialize asynchronously without blocking intro playback.
 * 2) External/TMDB network calls never gate transition into Home.
 * 3) Intro plays once per app session and never restarts on recomposition or Activity recreation.
 */
class StartupCoordinator(
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    enableIntro: Boolean = true
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val initStarted = AtomicBoolean(false)

    private val _uiState = MutableStateFlow(
        if (enableIntro) {
            StartupUiState(phase = StartupPhase.PLAYING_INTRO)
        } else {
            StartupUiState(
                phase = StartupPhase.COMPLETED,
                isLocalInitReady = true,
                isPlaybackReady = true
            )
        }
    )
    val uiState: StateFlow<StartupUiState> = _uiState.asStateFlow()

    /**
     * Runs essential local initialization (Room DB warm-up, preferences, credential store,
     * cached local state) on a background thread. Idempotent across recompositions.
     */
    fun beginLocalInitialization(initializer: suspend () -> Unit) {
        if (!initStarted.compareAndSet(false, true)) return
        scope.launch {
            runCatching { initializer() }
            _uiState.update { current ->
                val nextPhase = when (current.phase) {
                    StartupPhase.HOLDING_FOR_INIT -> StartupPhase.TRANSITIONING
                    else -> current.phase
                }
                current.copy(
                    isLocalInitReady = true,
                    phase = nextPhase
                )
            }
        }
    }

    fun onPlaybackReady() {
        _uiState.update { current ->
            if (current.isPlaybackReady) current else current.copy(isPlaybackReady = true)
        }
    }

    fun onVideoEnded() {
        _uiState.update { current ->
            if (current.phase == StartupPhase.TRANSITIONING || current.phase == StartupPhase.COMPLETED) {
                return@update current
            }
            val nextPhase = if (current.isLocalInitReady) {
                StartupPhase.TRANSITIONING
            } else {
                StartupPhase.HOLDING_FOR_INIT
            }
            current.copy(phase = nextPhase)
        }
    }

    fun onPlaybackError() {
        _uiState.update { current ->
            if (current.phase == StartupPhase.TRANSITIONING || current.phase == StartupPhase.COMPLETED) {
                return@update current
            }
            val nextPhase = if (current.isLocalInitReady) {
                StartupPhase.TRANSITIONING
            } else {
                StartupPhase.HOLDING_FOR_INIT
            }
            current.copy(
                hasPlaybackError = true,
                phase = nextPhase
            )
        }
    }

    fun skipIntro() {
        _uiState.update { current ->
            if (current.phase == StartupPhase.TRANSITIONING || current.phase == StartupPhase.COMPLETED) {
                return@update current
            }
            val nextPhase = if (current.isLocalInitReady) {
                StartupPhase.TRANSITIONING
            } else {
                StartupPhase.HOLDING_FOR_INIT
            }
            current.copy(
                wasSkipped = true,
                phase = nextPhase
            )
        }
    }

    fun onTransitionCompleted() {
        _uiState.update { current ->
            if (current.phase == StartupPhase.COMPLETED) {
                current
            } else {
                current.copy(phase = StartupPhase.COMPLETED)
            }
        }
    }
}
