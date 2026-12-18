package com.novatv.app

import com.novatv.app.startup.StartupCoordinator
import com.novatv.app.startup.StartupPhase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class StartupCoordinatorTest {

    @Test
    fun whenLocalInitFinishesBeforeVideoEnds_transitionsOnVideoEndedAndCompletes() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = StartupCoordinator(ioDispatcher = dispatcher, enableIntro = true)

        assertEquals(StartupPhase.PLAYING_INTRO, coordinator.uiState.value.phase)
        assertFalse(coordinator.uiState.value.isLocalInitReady)

        coordinator.beginLocalInitialization {
            // Local preferences, DB, and repositories warm up offline
        }
        advanceUntilIdle()

        assertTrue(coordinator.uiState.value.isLocalInitReady)
        assertEquals(StartupPhase.PLAYING_INTRO, coordinator.uiState.value.phase)

        coordinator.onPlaybackReady()
        assertTrue(coordinator.uiState.value.isPlaybackReady)

        coordinator.onVideoEnded()
        assertEquals(StartupPhase.TRANSITIONING, coordinator.uiState.value.phase)

        coordinator.onTransitionCompleted()
        assertEquals(StartupPhase.COMPLETED, coordinator.uiState.value.phase)
    }

    @Test
    fun whenVideoEndsBeforeLocalInit_holdsForInitThenTransitionsWhenReady() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = StartupCoordinator(ioDispatcher = dispatcher, enableIntro = true)
        val gate = CompletableDeferred<Unit>()

        coordinator.beginLocalInitialization {
            gate.await()
        }
        advanceUntilIdle()

        assertFalse(coordinator.uiState.value.isLocalInitReady)

        coordinator.onVideoEnded()
        assertEquals(StartupPhase.HOLDING_FOR_INIT, coordinator.uiState.value.phase)

        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(coordinator.uiState.value.isLocalInitReady)
        assertEquals(StartupPhase.TRANSITIONING, coordinator.uiState.value.phase)

        coordinator.onTransitionCompleted()
        assertEquals(StartupPhase.COMPLETED, coordinator.uiState.value.phase)
    }

    @Test
    fun beginLocalInitialization_isIdempotentAndRecoversFromInitializerException() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = StartupCoordinator(ioDispatcher = dispatcher, enableIntro = true)
        val executions = AtomicInteger(0)

        coordinator.beginLocalInitialization {
            executions.incrementAndGet()
            error("Simulated local cache warmup failure")
        }
        coordinator.beginLocalInitialization {
            executions.incrementAndGet()
        }
        advanceUntilIdle()

        assertEquals(1, executions.get())
        assertTrue(coordinator.uiState.value.isLocalInitReady)

        coordinator.onVideoEnded()
        assertEquals(StartupPhase.TRANSITIONING, coordinator.uiState.value.phase)
    }

    @Test
    fun skipIntro_and_onPlaybackError_transitionCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)

        val skippedCoordinator = StartupCoordinator(ioDispatcher = dispatcher, enableIntro = true)
        skippedCoordinator.beginLocalInitialization {}
        advanceUntilIdle()
        skippedCoordinator.skipIntro()
        assertTrue(skippedCoordinator.uiState.value.wasSkipped)
        assertEquals(StartupPhase.TRANSITIONING, skippedCoordinator.uiState.value.phase)

        val errorCoordinator = StartupCoordinator(ioDispatcher = dispatcher, enableIntro = true)
        errorCoordinator.onPlaybackError()
        assertTrue(errorCoordinator.uiState.value.hasPlaybackError)
        assertEquals(StartupPhase.HOLDING_FOR_INIT, errorCoordinator.uiState.value.phase)

        errorCoordinator.beginLocalInitialization {}
        advanceUntilIdle()
        assertEquals(StartupPhase.TRANSITIONING, errorCoordinator.uiState.value.phase)
    }

    @Test
    fun disabledIntro_startsDirectlyCompleted() {
        val coordinator = StartupCoordinator(enableIntro = false)
        assertEquals(StartupPhase.COMPLETED, coordinator.uiState.value.phase)
        assertTrue(coordinator.uiState.value.isLocalInitReady)
        assertTrue(coordinator.uiState.value.isPlaybackReady)
    }
}
