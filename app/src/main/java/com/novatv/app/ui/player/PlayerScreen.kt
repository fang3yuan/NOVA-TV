package com.novatv.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaAccentTag
import com.novatv.app.core.ui.NovaGlassCardSurface
import com.novatv.app.core.ui.NovaGlassModalContainer
import com.novatv.app.core.ui.NovaGlassPanel
import com.novatv.app.core.ui.NovaPrimaryButton
import com.novatv.app.core.ui.NovaSecondaryButton
import com.novatv.app.core.ui.novaBrandAccentBrush
import com.novatv.app.core.ui.novaGlassBorderBrush
import com.novatv.app.core.ui.novaGlassSheenBrush
import com.novatv.app.data.model.LiveChannelQueueItem
import com.novatv.app.data.model.SampleStreams
import com.novatv.app.data.model.StreamFormat
import com.novatv.app.data.playback.OpenStreamCatalog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteractionTick by remember { mutableStateOf(0) }
    val playPauseRequester = remember { FocusRequester() }
    val retryRequester = remember { FocusRequester() }

    val effectiveError = uiState.exhaustedErrorMessage ?: uiState.exoSnapshot.errorMessage

    // Auto-hide HUD after 5 seconds while playing and no side panel is open
    LaunchedEffect(controlsVisible, uiState.exoSnapshot.isPlaying, uiState.activePanel, lastInteractionTick) {
        if (controlsVisible && uiState.exoSnapshot.isPlaying && uiState.activePanel == PlayerPanel.NONE) {
            delay(5_000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(controlsVisible, uiState.activePanel, effectiveError) {
        if (effectiveError != null) {
            runCatching { retryRequester.requestFocus() }
        } else if (controlsVisible && uiState.activePanel == PlayerPanel.NONE) {
            runCatching { playPauseRequester.requestFocus() }
        }
    }

    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            viewModel.persistWatchProgressOnDispose()
        }
    }

    fun exitPlayer() {
        coroutineScope.launch {
            viewModel.persistWatchProgress()
            onExit()
        }
    }

    BackHandler {
        when {
            uiState.activePanel != PlayerPanel.NONE -> viewModel.closePanel()
            controlsVisible -> controlsVisible = false
            else -> exitPlayer()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                // Android TV remotes emit repeated KeyDown events while a key is held.
                // Handle only the initial press so one press produces one seek/action.
                lastInteractionTick++

                if (uiState.activePanel == PlayerPanel.NONE && effectiveError == null) {
                    when (keyEvent.key) {
                        Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                            controlsVisible = true
                            viewModel.togglePlayPause()
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaFastForward -> {
                            controlsVisible = true
                            if (!uiState.isLiveStream) viewModel.seekBy(10_000L)
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaRewind -> {
                            controlsVisible = true
                            if (!uiState.isLiveStream) viewModel.seekBy(-10_000L)
                            return@onPreviewKeyEvent true
                        }
                        Key.MediaNext, Key.ChannelUp -> {
                            if (uiState.isLiveStream && uiState.liveChannels.size > 1) {
                                controlsVisible = true
                                viewModel.switchLiveChannel(1)
                                return@onPreviewKeyEvent true
                            }
                        }
                        Key.MediaPrevious, Key.ChannelDown -> {
                            if (uiState.isLiveStream && uiState.liveChannels.size > 1) {
                                controlsVisible = true
                                viewModel.switchLiveChannel(-1)
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                }

                if (!controlsVisible && uiState.activePanel == PlayerPanel.NONE && effectiveError == null) {
                    when (keyEvent.key) {
                        Key.DirectionCenter, Key.Enter -> {
                            controlsVisible = true
                            viewModel.togglePlayPause()
                            true
                        }
                        Key.DirectionLeft -> {
                            controlsVisible = true
                            if (!uiState.isLiveStream) viewModel.seekBy(-10_000L)
                            true
                        }
                        Key.DirectionRight -> {
                            controlsVisible = true
                            if (!uiState.isLiveStream) viewModel.seekBy(10_000L)
                            true
                        }
                        Key.DirectionUp -> {
                            controlsVisible = true
                            if (uiState.isLiveStream && uiState.liveChannels.size > 1) {
                                viewModel.switchLiveChannel(1)
                            }
                            true
                        }
                        Key.DirectionDown -> {
                            controlsVisible = true
                            if (uiState.isLiveStream && uiState.liveChannels.size > 1) {
                                viewModel.switchLiveChannel(-1)
                            }
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        if (uiState.isEmbed && OpenStreamCatalog.isAllowedWebEmbedUrl(uiState.streamUrl)) {
            AndroidView(
                factory = { ctx ->
                    android.webkit.WebView(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.userAgentString =
                            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                        webChromeClient = android.webkit.WebChromeClient()
                        webViewClient = object : android.webkit.WebViewClient() {
                            private val blockedAdHosts = listOf(
                                "adsco.re", "yamaexchange.com", "doubleclick.net",
                                "googlesyndication.com", "popads.net", "popcash.net", "exoclick.com"
                            )

                            override fun shouldInterceptRequest(
                                view: android.webkit.WebView?,
                                request: android.webkit.WebResourceRequest?
                            ): android.webkit.WebResourceResponse? {
                                val host = request?.url?.host?.lowercase().orEmpty()
                                if (blockedAdHosts.any { host == it || host.endsWith(".$it") }) {
                                    return android.webkit.WebResourceResponse(
                                        "text/plain",
                                        "utf-8",
                                        java.io.ByteArrayInputStream(ByteArray(0))
                                    )
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: android.webkit.WebView?,
                                request: android.webkit.WebResourceRequest?
                            ): Boolean {
                                val nextUrl = request?.url?.toString().orEmpty()
                                val host = request?.url?.host?.lowercase().orEmpty()
                                return !(nextUrl.startsWith("https://") &&
                                    (host in OpenStreamCatalog.allowedEmbedHosts ||
                                        nextUrl == uiState.streamUrl))
                            }
                        }
                        keepScreenOn = true
                        loadUrl(uiState.streamUrl)
                    }
                },
                update = { webView ->
                    if (webView.url != uiState.streamUrl && OpenStreamCatalog.isAllowedWebEmbedUrl(uiState.streamUrl)) {
                        webView.loadUrl(uiState.streamUrl)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (uiState.activePanel == PlayerPanel.NONE) {
                NovaGlassPanel(
                    shape = RoundedCornerShape(18.dp),
                    containerColor = NovaColors.GlassNavRail,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (uiState.rankedSources.size > 1) {
                            NovaSecondaryButton(
                                text = "السيرفر التالي",
                                leadingIcon = Icons.Rounded.Refresh,
                                onClick = viewModel::failoverToNextSource
                            )
                        }
                        NovaSecondaryButton(
                            text = "المصادر (${uiState.rankedSources.size})",
                            leadingIcon = Icons.Rounded.Link,
                            onClick = { viewModel.openPanel(PlayerPanel.SOURCES) }
                        )
                        NovaSecondaryButton(
                            text = "رجوع",
                            leadingIcon = Icons.Rounded.ArrowBack,
                            onClick = ::exitPlayer
                        )
                    }
                }
            }
        } else {
            // Fullscreen AndroidX Media3 PlayerView (hardware surface, non-focusable so Compose TV owns D-pad)
            val exoResizeMode = when (uiState.resizeMode) {
                PlayerResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                PlayerResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                PlayerResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            }
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = viewModel.playerController.player
                        useController = false
                        resizeMode = exoResizeMode
                        subtitleView?.visibility = android.view.View.GONE
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        isFocusable = false
                        isFocusableInTouchMode = false
                        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        keepScreenOn = true
                    }
                },
                update = { view ->
                    view.player = viewModel.playerController.player
                    if (view.resizeMode != exoResizeMode) {
                        view.resizeMode = exoResizeMode
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Synchronized Arabic RTL / LTR Subtitle Overlay
        if (uiState.activeOverlayCueText.isNotBlank()) {
            val layoutDir = if (uiState.activeSubtitleIsRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            bottom = if (controlsVisible) 210.dp else 48.dp,
                            start = 72.dp,
                            end = 72.dp
                        )
                ) {
                    val subtitleShape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .clip(subtitleShape)
                            .background(NovaColors.GlassModal)
                            .border(
                                width = 1.dp,
                                brush = novaGlassBorderBrush(focused = false),
                                shape = subtitleShape
                            )
                            .padding(horizontal = 22.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = uiState.activeOverlayCueText,
                            color = Color(uiState.preferences.subtitleColor.argbHex),
                            fontSize = uiState.preferences.subtitleFontSize.sizeSp.sp,
                            lineHeight = (uiState.preferences.subtitleFontSize.sizeSp * 1.35f).sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Buffering Indicator
        if (!uiState.isEmbed && uiState.exoSnapshot.isBuffering && effectiveError == null) {
            NovaGlassModalContainer(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 26.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(novaBrandAccentBrush())
                    )
                    Text(
                        text = "جاري تحميل البث...",
                        style = MaterialTheme.typography.titleMedium,
                        color = NovaColors.TextPrimary
                    )
                }
            }
        }

        // Failover transition toast
        uiState.failoverNotice?.let { notice ->
            NovaGlassModalContainer(
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(novaBrandAccentBrush())
                    )
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.labelLarge,
                        color = NovaColors.VioletTint
                    )
                }
            }
        }

        // Error State
        effectiveError?.let { errorMsg ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NovaColors.ScrimDark),
                contentAlignment = Alignment.Center
            ) {
                NovaGlassModalContainer(
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.widthIn(min = 460.dp, max = 580.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(34.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "خطأ في التشغيل",
                            style = MaterialTheme.typography.labelLarge,
                            color = NovaColors.SignaturePink
                        )
                        Text(
                            text = "تعذر تشغيل هذا المصدر",
                            style = MaterialTheme.typography.headlineLarge,
                            color = NovaColors.TextPrimary
                        )
                        Text(
                            text = errorMsg,
                            style = MaterialTheme.typography.bodyLarge,
                            color = NovaColors.TextSecondary
                        )
                        Row(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            NovaPrimaryButton(
                                text = "إعادة المحاولة",
                                leadingIcon = Icons.Rounded.Refresh,
                                onClick = viewModel::retryPlayback,
                                modifier = Modifier.focusRequester(retryRequester)
                            )
                            if (uiState.isLiveStream && uiState.liveChannels.size > 1) {
                                NovaSecondaryButton(
                                    text = "القناة التالية",
                                    leadingIcon = Icons.Rounded.SkipNext,
                                    onClick = { viewModel.switchLiveChannel(1) }
                                )
                            } else {
                                NovaSecondaryButton(
                                    text = "تغيير المصدر",
                                    leadingIcon = Icons.Rounded.Link,
                                    onClick = { viewModel.openPanel(PlayerPanel.SOURCES) }
                                )
                            }
                            NovaSecondaryButton(
                                text = "رجوع",
                                leadingIcon = Icons.Rounded.ArrowBack,
                                onClick = ::exitPlayer
                            )
                        }
                    }
                }
            }
        }

        // TV Player HUD Controls
        AnimatedVisibility(
            visible = !uiState.isEmbed && controlsVisible && uiState.activePanel == PlayerPanel.NONE && effectiveError == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                NovaColors.Obsidian.copy(alpha = 0.82f),
                                Color.Transparent,
                                Color.Transparent,
                                NovaColors.Obsidian.copy(alpha = 0.92f)
                            )
                        )
                    )
                    .padding(horizontal = 36.dp, vertical = 26.dp)
            ) {
                // Top Frosted Header Bar
                NovaGlassPanel(
                    shape = RoundedCornerShape(20.dp),
                    containerColor = NovaColors.GlassNavRail,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = uiState.title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = NovaColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val infoParts = listOfNotNull(
                                uiState.subtitleLabel.takeIf { it.isNotBlank() },
                                uiState.epgSummary?.takeIf { it.isNotBlank() }?.let { "الآن: $it" },
                                uiState.resumeBannerText
                            )
                            if (infoParts.isNotEmpty()) {
                                Text(
                                    text = infoParts.joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NovaColors.VioletTint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        NovaAccentTag(
                            label = when {
                                uiState.isLiveStream && uiState.liveChannels.isNotEmpty() ->
                                    "مباشر · قناة ${uiState.currentLiveChannelIndex + 1}/${uiState.liveChannels.size}"
                                uiState.isLiveStream -> "بث مباشر"
                                uiState.exoSnapshot.activeVideoBadge.isNotBlank() -> uiState.exoSnapshot.activeVideoBadge
                                uiState.preferences.subtitleSyncOffsetMs != 0L ->
                                    "تزامن ${uiState.preferences.subtitleSyncOffsetMs}ms"
                                else -> "جودة تلقائية"
                            },
                            highlighted = uiState.isLiveStream
                        )
                    }
                }

                // Bottom Frosted Transport & Track Console
                NovaGlassPanel(
                    shape = RoundedCornerShape(22.dp),
                    containerColor = NovaColors.GlassNavRail,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (uiState.isLiveStream) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = uiState.epgSummary ?: "بث مباشر · استخدم أعلى / أسفل لتبديل القنوات",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = NovaColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            val posMs = uiState.exoSnapshot.currentPositionMs
                            val durMs = uiState.exoSnapshot.durationMs
                            val fraction = if (durMs > 0L) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(NovaColors.GlassBorderSubtle)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(fraction)
                                            .fillMaxHeight()
                                            .background(novaBrandAccentBrush(), RoundedCornerShape(3.dp))
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = formatDuration(posMs),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = NovaColors.TextPrimary
                                    )
                                    Text(
                                        text = if (durMs > 0L) formatDuration(durMs) else "بث مباشر",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = NovaColors.TextSecondary
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (uiState.isLiveStream) {
                                    NovaSecondaryButton(
                                        text = "القناة -",
                                        leadingIcon = Icons.Rounded.SkipPrevious,
                                        onClick = {
                                            lastInteractionTick++
                                            viewModel.switchLiveChannel(-1)
                                        }
                                    )
                                    NovaPrimaryButton(
                                        text = if (uiState.exoSnapshot.isPlaying) "إيقاف مؤقت" else "تشغيل",
                                        leadingIcon = if (uiState.exoSnapshot.isPlaying) {
                                            Icons.Rounded.Pause
                                        } else {
                                            Icons.Rounded.PlayArrow
                                        },
                                        onClick = {
                                            lastInteractionTick++
                                            viewModel.togglePlayPause()
                                        },
                                        modifier = Modifier.focusRequester(playPauseRequester)
                                    )
                                    NovaSecondaryButton(
                                        text = "القناة +",
                                        leadingIcon = Icons.Rounded.SkipNext,
                                        onClick = {
                                            lastInteractionTick++
                                            viewModel.switchLiveChannel(1)
                                        }
                                    )
                                } else {
                                    NovaSecondaryButton(
                                        text = "-10ث",
                                        leadingIcon = Icons.Rounded.FastRewind,
                                        onClick = {
                                            lastInteractionTick++
                                            viewModel.seekBy(-10_000L)
                                        }
                                    )
                                    NovaPrimaryButton(
                                        text = if (uiState.exoSnapshot.isPlaying) "إيقاف مؤقت" else "تشغيل",
                                        leadingIcon = if (uiState.exoSnapshot.isPlaying) {
                                            Icons.Rounded.Pause
                                        } else {
                                            Icons.Rounded.PlayArrow
                                        },
                                        onClick = {
                                            lastInteractionTick++
                                            viewModel.togglePlayPause()
                                        },
                                        modifier = Modifier.focusRequester(playPauseRequester)
                                    )
                                    NovaSecondaryButton(
                                        text = "+10ث",
                                        leadingIcon = Icons.Rounded.FastForward,
                                        onClick = {
                                            lastInteractionTick++
                                            viewModel.seekBy(10_000L)
                                        }
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (uiState.isLiveStream && uiState.liveChannels.isNotEmpty()) {
                                    NovaSecondaryButton(
                                        text = "القنوات",
                                        leadingIcon = Icons.Rounded.LiveTv,
                                        onClick = { viewModel.openPanel(PlayerPanel.CHANNELS) }
                                    )
                                }
                                NovaSecondaryButton(
                                    text = "الصوت",
                                    leadingIcon = Icons.Rounded.Audiotrack,
                                    onClick = { viewModel.openPanel(PlayerPanel.AUDIO) }
                                )
                                if (!uiState.isLiveStream) {
                                    NovaSecondaryButton(
                                        text = "الترجمة",
                                        leadingIcon = Icons.Rounded.ClosedCaption,
                                        onClick = { viewModel.openPanel(PlayerPanel.SUBTITLES) }
                                    )
                                }
                                if (!uiState.isLiveStream) {
                                    NovaSecondaryButton(
                                        text = "المصادر",
                                        leadingIcon = Icons.Rounded.Link,
                                        onClick = { viewModel.openPanel(PlayerPanel.SOURCES) }
                                    )
                                }
                                NovaSecondaryButton(
                                    text = uiState.resizeMode.label,
                                    leadingIcon = if (uiState.resizeMode == PlayerResizeMode.FIT) {
                                        Icons.Rounded.Fullscreen
                                    } else {
                                        Icons.Rounded.FullscreenExit
                                    },
                                    onClick = {
                                        lastInteractionTick++
                                        viewModel.cycleResizeMode()
                                    }
                                )
                                NovaSecondaryButton(
                                    text = "خروج",
                                    leadingIcon = Icons.Rounded.ArrowBack,
                                    onClick = ::exitPlayer
                                )
                            }
                        }
                    }
                }
            }
        }

        // Frosted Glass Side Drawer Panel for Audio, Subtitles/Sync/Providers, Sources, and Live Channels
        if (uiState.activePanel != PlayerPanel.NONE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NovaColors.ScrimDark),
                contentAlignment = Alignment.CenterEnd
            ) {
                NovaGlassModalContainer(
                    shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
                    modifier = Modifier
                        .width(468.dp)
                        .fillMaxHeight()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(novaGlassSheenBrush(topAlpha = 0.08f, bottomAlpha = 0.04f))
                    ) {
                        when (uiState.activePanel) {
                            PlayerPanel.AUDIO -> AudioTracksPanel(
                                uiState = uiState,
                                onSelectAudio = viewModel::selectAudioTrack,
                                onClose = viewModel::closePanel
                            )
                            PlayerPanel.SUBTITLES -> if (!uiState.isLiveStream) {
                                SubtitlesPanel(
                                    uiState = uiState,
                                    onDisableSubtitles = viewModel::disableSubtitles,
                                    onSelectEmbedded = viewModel::selectEmbeddedSubtitle,
                                    onSelectExternal = viewModel::selectExternalSubtitle,
                                    onSearchProviders = viewModel::searchProviderSubtitles,
                                    onAttachUrl = viewModel::attachExternalSubtitleUrl,
                                    onAdjustSync = viewModel::adjustSubtitleSync,
                                    onResetSync = viewModel::resetSubtitleSync,
                                    onToggleArabic = viewModel::toggleArabicPreference,
                                    onCycleFontSize = viewModel::cycleSubtitleFontSize,
                                    onCycleColor = viewModel::cycleSubtitleColor,
                                    onClose = viewModel::closePanel
                                )
                            }
                            PlayerPanel.SOURCES -> SourcesPanel(
                                uiState = uiState,
                                onSelectRankedSource = viewModel::switchRankedSource,
                                onSelectStream = viewModel::switchStreamSource,
                                onClose = viewModel::closePanel
                            )
                            PlayerPanel.CHANNELS -> LiveChannelsPanel(
                                channels = uiState.liveChannels,
                                currentIndex = uiState.currentLiveChannelIndex,
                                onSelectChannel = viewModel::selectLiveChannel,
                                onClose = viewModel::closePanel
                            )
                            PlayerPanel.NONE -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioTracksPanel(
    uiState: PlayerUiState,
    onSelectAudio: (com.novatv.app.data.model.AudioTrackOption) -> Unit,
    onClose: () -> Unit
) {
    val firstRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstRequester.requestFocus() } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "المسارات الصوتية",
                    style = MaterialTheme.typography.headlineMedium,
                    color = NovaColors.TextPrimary
                )
                NovaSecondaryButton(
                    text = "إغلاق",
                    onClick = onClose,
                    modifier = Modifier.focusRequester(firstRequester)
                )
            }
        }

        if (uiState.exoSnapshot.audioTracks.isEmpty()) {
            item {
                Text(
                    text = "لا توجد مسارات صوتية بديلة في هذا البث.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = NovaColors.TextSecondary
                )
            }
        } else {
            items(uiState.exoSnapshot.audioTracks, key = { it.id }) { track ->
                PanelOptionRow(
                    title = track.label,
                    trailing = if (track.isSelected) "نشط" else track.languageCode.uppercase(),
                    selected = track.isSelected,
                    onClick = { onSelectAudio(track) }
                )
            }
        }
    }
}

@Composable
private fun SubtitlesPanel(
    uiState: PlayerUiState,
    onDisableSubtitles: () -> Unit,
    onSelectEmbedded: (com.novatv.app.data.model.SubtitleTrackOption) -> Unit,
    onSelectExternal: (com.novatv.app.data.model.ExternalSubtitleTrack) -> Unit,
    onSearchProviders: () -> Unit,
    onAttachUrl: (String) -> Unit,
    onAdjustSync: (Long) -> Unit,
    onResetSync: () -> Unit,
    onToggleArabic: () -> Unit,
    onCycleFontSize: () -> Unit,
    onCycleColor: () -> Unit,
    onClose: () -> Unit
) {
    val firstRequester = remember { FocusRequester() }
    var customSubUrl by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { runCatching { firstRequester.requestFocus() } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "الترجمة والتزامن",
                    style = MaterialTheme.typography.headlineMedium,
                    color = NovaColors.TextPrimary
                )
                NovaSecondaryButton(
                    text = "إغلاق",
                    onClick = onClose,
                    modifier = Modifier.focusRequester(firstRequester)
                )
            }
        }

        item {
            PanelOptionRow(
                title = "إيقاف الترجمة",
                trailing = if (uiState.activeSubtitleTrackId == null) "نشط" else "",
                selected = uiState.activeSubtitleTrackId == null,
                onClick = onDisableSubtitles
            )
        }

        items(uiState.exoSnapshot.embeddedSubtitleTracks, key = { it.id }) { track ->
            val selected = uiState.activeSubtitleTrackId == track.id
            PanelOptionRow(
                title = track.label,
                trailing = if (selected) "نشط" else "مدمج",
                selected = selected,
                onClick = { onSelectEmbedded(track) }
            )
        }

        items(uiState.availableExternalTracks, key = { it.id }) { track ->
            val selected = uiState.activeSubtitleTrackId == track.id
            val trailingLabel = when {
                selected -> "نشط"
                track.url.isBlank() && track.fileId != null -> "تحميل وتفعيل"
                else -> track.providerName
            }
            PanelOptionRow(
                title = track.label,
                trailing = trailingLabel,
                selected = selected,
                onClick = { onSelectExternal(track) }
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            NovaPrimaryButton(
                text = if (uiState.providerSearchLoading) "جاري البحث..." else "البحث عن ترجمات عربية",
                leadingIcon = Icons.Rounded.Search,
                onClick = onSearchProviders,
                modifier = Modifier.fillMaxWidth()
            )
        }

        uiState.providerStatusMessage?.let { status ->
            item {
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.VioletTint
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "رابط ترجمة خارجي (.srt / .vtt)",
                    style = MaterialTheme.typography.labelLarge,
                    color = NovaColors.TextSecondary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassInputField(
                        value = customSubUrl,
                        placeholder = "https://.../arabic.srt",
                        onValueChange = { customSubUrl = it },
                        modifier = Modifier.weight(1f)
                    )
                    NovaSecondaryButton(
                        text = "تحميل",
                        onClick = { onAttachUrl(customSubUrl) }
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "توقيت الترجمة (${uiState.preferences.subtitleSyncOffsetMs} مللي ثانية)",
                    style = MaterialTheme.typography.labelLarge,
                    color = NovaColors.TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NovaSecondaryButton(text = "-250ms", onClick = { onAdjustSync(-250L) })
                    NovaSecondaryButton(text = "ضبط", onClick = onResetSync)
                    NovaSecondaryButton(text = "+250ms", onClick = { onAdjustSync(250L) })
                }
            }
        }

        item {
            PanelOptionRow(
                title = "تفضيل الترجمة العربية",
                trailing = if (uiState.preferences.preferArabicSubtitles) "مفعل" else "معطل",
                selected = uiState.preferences.preferArabicSubtitles,
                onClick = onToggleArabic
            )
        }

        item {
            PanelOptionRow(
                title = "حجم خط الترجمة",
                trailing = uiState.preferences.subtitleFontSize.label,
                selected = false,
                onClick = onCycleFontSize
            )
        }

        item {
            PanelOptionRow(
                title = "لون خط الترجمة",
                trailing = uiState.preferences.subtitleColor.label,
                selected = false,
                onClick = onCycleColor
            )
        }
    }
}

@Composable
private fun SourcesPanel(
    uiState: PlayerUiState,
    onSelectRankedSource: (com.novatv.app.data.model.RankedStreamSource) -> Unit,
    onSelectStream: (String, StreamFormat) -> Unit,
    onClose: () -> Unit
) {
    val firstRequester = remember { FocusRequester() }
    var customUrl by remember(uiState.streamUrl) { mutableStateOf(uiState.streamUrl) }

    LaunchedEffect(Unit) { runCatching { firstRequester.requestFocus() } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "مصادر البث المتوفرة",
                    style = MaterialTheme.typography.headlineMedium,
                    color = NovaColors.TextPrimary
                )
                NovaSecondaryButton(
                    text = "إغلاق",
                    onClick = onClose,
                    modifier = Modifier.focusRequester(firstRequester)
                )
            }
        }

        if (uiState.rankedSources.isNotEmpty()) {
            items(uiState.rankedSources, key = { it.candidate.id }) { source ->
                val normalized = source.candidate.streamUrl.trim().lowercase()
                val active = uiState.streamUrl.trim().lowercase() == normalized
                val failed = normalized in uiState.failedSourceUrls
                val statusText = when {
                    active -> "قيد التشغيل · ${source.qualityBadge}"
                    failed -> "تعطل · ${source.qualityBadge}"
                    else -> source.qualityBadge
                }
                PanelOptionRow(
                    title = "${source.candidate.providerName} · ${source.candidate.title}",
                    trailing = statusText,
                    selected = active,
                    onClick = { onSelectRankedSource(source) }
                )
            }
        } else if (uiState.isSampleDiagnostics) {
            items(SampleStreams.legalSamples, key = { it.id }) { sample ->
                val active = uiState.streamUrl == sample.streamUrl
                PanelOptionRow(
                    title = sample.name,
                    trailing = if (active) "قيد التشغيل" else sample.format.label,
                    selected = active,
                    onClick = { onSelectStream(sample.streamUrl, sample.format) }
                )
            }
        } else {
            item {
                Text(
                    text = "يتم اختيار أفضل جودة متوافقة تلقائياً. يمكنك أيضاً لصق رابط بث مباشر أدناه.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextSecondary
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "رابط بث خارجي (HLS / DASH / MP4)",
                    style = MaterialTheme.typography.labelLarge,
                    color = NovaColors.TextSecondary
                )
                GlassInputField(
                    value = customUrl,
                    placeholder = "https://...",
                    onValueChange = { customUrl = it },
                    modifier = Modifier.fillMaxWidth()
                )
                NovaPrimaryButton(
                    text = "تشغيل الرابط",
                    onClick = { onSelectStream(customUrl, StreamFormat.AUTO) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun GlassInputField(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(shape)
            .background(if (isFocused) NovaColors.GlassFocused else NovaColors.GlassSurfaceSubtle)
            .border(
                width = if (isFocused) 1.5.dp else 1.dp,
                brush = novaGlassBorderBrush(focused = isFocused),
                shape = shape
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = NovaColors.TextMuted
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = NovaColors.TextPrimary
            ),
            cursorBrush = SolidColor(NovaColors.SignaturePink),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused }
        )
    }
}

@Composable
private fun PanelOptionRow(
    title: String,
    trailing: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    NovaGlassCardSurface(
        onClick = onClick,
        selected = selected,
        shape = RoundedCornerShape(14.dp),
        focusedScale = 1.02f,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(18.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(novaBrandAccentBrush())
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = NovaColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (trailing.isNotBlank()) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) NovaColors.SignaturePink else NovaColors.VioletTint
                )
            }
        }
    }
}

@Composable
private fun LiveChannelsPanel(
    channels: List<LiveChannelQueueItem>,
    currentIndex: Int,
    onSelectChannel: (Int) -> Unit,
    onClose: () -> Unit
) {
    val firstRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstRequester.requestFocus() } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "تبديل القناة",
                    style = MaterialTheme.typography.headlineMedium,
                    color = NovaColors.TextPrimary
                )
                NovaSecondaryButton(
                    text = "إغلاق",
                    onClick = onClose,
                    modifier = Modifier.focusRequester(firstRequester)
                )
            }
        }

        itemsIndexed(channels, key = { idx, item -> "${idx}_${item.channelKey}" }) { idx, channel ->
            val selected = idx == currentIndex
            PanelOptionRow(
                title = channel.name,
                trailing = if (selected) "قيد التشغيل" else channel.categoryLabel,
                selected = selected,
                onClick = { onSelectChannel(idx) }
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
