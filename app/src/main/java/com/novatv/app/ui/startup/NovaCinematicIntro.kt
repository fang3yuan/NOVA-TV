package com.novatv.app.ui.startup

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.RawResourceDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.novatv.app.R
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaBrandMark
import com.novatv.app.core.ui.novaGlassBorderBrush
import com.novatv.app.startup.StartupPhase
import com.novatv.app.startup.StartupUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val CinematicEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Full-screen synchronized video + audio cinematic startup overlay.
 *
 * Uses a TextureView-backed ExoPlayer for video (R.raw.nova_intro_video, 1280x720 VP9, ~9.1s)
 * synchronized with a dedicated ExoPlayer for audio (R.raw.nova_intro_audio, 48kHz stereo MP3, ~10.05s).
 * TextureView participates in Compose's graphicsLayer so the final NOVA logo frame dissolves
 * smoothly into the emerging Home screen beneath it without popping or black-frame flashes.
 */
@OptIn(UnstableApi::class)
@Composable
fun NovaCinematicIntroOverlay(
    startupState: StartupUiState,
    reducedMotion: Boolean,
    onPlaybackReady: () -> Unit,
    onVideoEnded: () -> Unit,
    onPlaybackError: () -> Unit,
    onSkipIntro: () -> Unit,
    onTransitionCompleted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val skipFocusRequester = remember { FocusRequester() }
    val currentPhase by rememberUpdatedState(startupState.phase)

    var showSkipHint by remember { mutableStateOf(false) }
    var syncStarted by remember { mutableStateOf(false) }
    var videoReady by remember { mutableStateOf(false) }
    var audioReady by remember { mutableStateOf(false) }

    val overlayAlpha = remember { Animatable(1f) }
    val videoScale = remember { Animatable(1f) }
    val logoEchoAlpha = remember { Animatable(0f) }

    val videoPlayer = remember {
        ExoPlayer.Builder(context.applicationContext).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = false
        }
    }
    val audioPlayer = remember {
        ExoPlayer.Builder(context.applicationContext).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            volume = 1f
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = false
        }
    }

    // Prepare both raw resources concurrently and start synchronized at PTS 0
    LaunchedEffect(Unit) {
        val videoUri = RawResourceDataSource.buildRawResourceUri(R.raw.nova_intro_video)
        val audioUri = RawResourceDataSource.buildRawResourceUri(R.raw.nova_intro_audio)
        videoPlayer.setMediaItem(MediaItem.fromUri(videoUri))
        audioPlayer.setMediaItem(MediaItem.fromUri(audioUri))
        videoPlayer.prepare()
        audioPlayer.prepare()
    }

    // Attach listeners with full error & state handling
    DisposableEffect(videoPlayer, audioPlayer) {
        val videoListener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        videoReady = true
                        if (audioReady && !syncStarted && currentPhase == StartupPhase.PLAYING_INTRO) {
                            syncStarted = true
                            videoPlayer.seekTo(0L)
                            audioPlayer.seekTo(0L)
                            videoPlayer.play()
                            audioPlayer.play()
                            onPlaybackReady()
                        }
                    }
                    Player.STATE_ENDED -> {
                        onVideoEnded()
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                onPlaybackError()
            }
        }

        val audioListener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    audioReady = true
                    if (videoReady && !syncStarted && currentPhase == StartupPhase.PLAYING_INTRO) {
                        syncStarted = true
                        videoPlayer.seekTo(0L)
                        audioPlayer.seekTo(0L)
                        videoPlayer.play()
                        audioPlayer.play()
                        onPlaybackReady()
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // If audio fails alone, allow video intro to continue gracefully
                audioReady = true
                if (videoReady && !syncStarted && currentPhase == StartupPhase.PLAYING_INTRO) {
                    syncStarted = true
                    videoPlayer.seekTo(0L)
                    videoPlayer.play()
                    onPlaybackReady()
                }
            }
        }

        videoPlayer.addListener(videoListener)
        audioPlayer.addListener(audioListener)

        onDispose {
            videoPlayer.removeListener(videoListener)
            audioPlayer.removeListener(audioListener)
            runCatching { videoPlayer.clearVideoSurface() }
            runCatching { videoPlayer.stop() }
            runCatching { audioPlayer.stop() }
            runCatching { videoPlayer.release() }
            runCatching { audioPlayer.release() }
        }
    }

    // Lifecycle synchronization: never keep playing audio in background or duplicate playback
    DisposableEffect(lifecycleOwner, videoPlayer, audioPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    runCatching {
                        videoPlayer.pause()
                        audioPlayer.pause()
                    }
                }
                Lifecycle.Event.ON_START -> {
                    if (syncStarted && currentPhase == StartupPhase.PLAYING_INTRO) {
                        runCatching {
                            val pos = videoPlayer.currentPosition.coerceAtLeast(0L)
                            audioPlayer.seekTo(pos)
                            videoPlayer.play()
                            audioPlayer.play()
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Request focus so remote skip works immediately during PLAYING_INTRO
    LaunchedEffect(startupState.phase) {
        if (startupState.phase == StartupPhase.PLAYING_INTRO) {
            runCatching { skipFocusRequester.requestFocus() }
        }
    }

    // Reveal subtle skip hint after 2 seconds and guard against stalled codecs
    LaunchedEffect(startupState.phase) {
        if (startupState.phase == StartupPhase.PLAYING_INTRO) {
            delay(2_000L)
            if (startupState.phase == StartupPhase.PLAYING_INTRO) {
                showSkipHint = true
            }
            // Watchdog: if video still hasn't reached READY after 3s, recover cleanly
            delay(1_200L)
            if (!syncStarted && startupState.phase == StartupPhase.PLAYING_INTRO) {
                onPlaybackError()
            }
            // Watchdog: upper bound safety (11.5s) in case STATE_ENDED wasn't dispatched
            delay(8_300L)
            if (startupState.phase == StartupPhase.PLAYING_INTRO) {
                onVideoEnded()
            }
        }
    }

    // Stage 3 — Seamless dissolve handoff + smooth audio tail fade-out
    LaunchedEffect(startupState.phase, startupState.wasSkipped) {
        when (startupState.phase) {
            StartupPhase.HOLDING_FOR_INIT -> {
                showSkipHint = false
                // Gentle brand presence on top of held final frame while local DB finishes
                logoEchoAlpha.animateTo(0.85f, tween(durationMillis = 320))
            }
            StartupPhase.TRANSITIONING -> {
                showSkipHint = false
                val durationMs = when {
                    reducedMotion -> 180
                    startupState.wasSkipped -> 480
                    else -> 1150
                }
                val startVolume = audioPlayer.volume.coerceIn(0f, 1f)

                val audioFadeJob = launch {
                    val steps = 16
                    val stepDelay = (durationMs * 0.85f / steps).toLong().coerceAtLeast(16L)
                    for (i in 1..steps) {
                        val factor = 1f - (i.toFloat() / steps.toFloat())
                        runCatching { audioPlayer.volume = startVolume * factor * factor }
                        delay(stepDelay)
                    }
                    runCatching {
                        audioPlayer.volume = 0f
                        audioPlayer.pause()
                    }
                }

                val scaleJob = launch {
                    if (!reducedMotion) {
                        videoScale.animateTo(
                            targetValue = 1.032f,
                            animationSpec = tween(durationMillis = durationMs, easing = CinematicEase)
                        )
                    }
                }

                val echoJob = launch {
                    if (startupState.hasPlaybackError) {
                        logoEchoAlpha.snapTo(1f)
                    }
                    logoEchoAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = (durationMs * 0.7f).toInt(), easing = CinematicEase)
                    )
                }

                overlayAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = durationMs, easing = CinematicEase)
                )

                audioFadeJob.join()
                scaleJob.join()
                echoJob.join()
                runCatching {
                    videoPlayer.stop()
                    audioPlayer.stop()
                }
                onTransitionCompleted()
            }
            else -> Unit
        }
    }

    val allowSkipInput = startupState.phase == StartupPhase.PLAYING_INTRO

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = overlayAlpha.value
                scaleX = videoScale.value
                scaleY = videoScale.value
            }
            .background(NovaColors.Obsidian)
            .then(
                if (allowSkipInput) {
                    Modifier
                        .focusRequester(skipFocusRequester)
                        .focusable()
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (keyEvent.key) {
                                Key.DirectionCenter,
                                Key.Enter,
                                Key.NumPadEnter,
                                Key.Back,
                                Key.Escape,
                                Key.Spacebar,
                                Key.MediaPlayPause,
                                Key.ButtonA,
                                Key.ButtonB -> {
                                    onSkipIntro()
                                    true
                                }
                                else -> false
                            }
                        }
                } else {
                    Modifier
                }
            )
    ) {
        if (!startupState.hasPlaybackError) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        isOpaque = false
                        keepScreenOn = true
                        videoPlayer.setVideoTextureView(this)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Subtle atmospheric perimeter vignette matching Home's midnight obsidian tone
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Transparent,
                            NovaColors.Obsidian.copy(alpha = 0.55f)
                        )
                    )
                )
        )

        // Fallback / minimal hold logo echo (visible only if codec failed or holding for local init)
        if (startupState.hasPlaybackError || logoEchoAlpha.value > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (startupState.hasPlaybackError && startupState.phase != StartupPhase.TRANSITIONING) 1f else logoEchoAlpha.value),
                contentAlignment = Alignment.Center
            ) {
                NovaBrandMark()
            }
        }

        // Whisper-quiet remote skip pill
        AnimatedVisibility(
            visible = showSkipHint && startupState.phase == StartupPhase.PLAYING_INTRO,
            enter = fadeIn(animationSpec = tween(420)),
            exit = fadeOut(animationSpec = tween(220)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 40.dp, bottom = 34.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(NovaColors.GlassSurfaceSubtle)
                    .border(1.dp, novaGlassBorderBrush(focused = false), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(NovaColors.SignatureRose)
                )
                Text(
                    text = "اضغط موافق للتخطي",
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaColors.TextSecondary.copy(alpha = 0.85f)
                )
            }
        }
    }
}
