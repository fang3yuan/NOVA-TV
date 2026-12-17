package com.novatv.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaAccentTag
import com.novatv.app.core.ui.NovaPrimaryButton
import com.novatv.app.core.ui.NovaSecondaryButton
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

    DisposableEffect(Unit) {
        onDispose {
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
                if (keyEvent.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent true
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
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(20.dp),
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
        } else {
            // Fullscreen AndroidX Media3 PlayerView (hardware surface, non-focusable so Compose TV owns D-pad)
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = viewModel.playerController.player
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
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
                            bottom = if (controlsVisible) 180.dp else 44.dp,
                            start = 72.dp,
                            end = 72.dp
                        )
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        colors = SurfaceDefaults.colors(
                            containerColor = NovaColors.Obsidian.copy(alpha = 0.80f)
                        )
                    ) {
                        Text(
                            text = uiState.activeOverlayCueText,
                            color = Color(uiState.preferences.subtitleColor.argbHex),
                            fontSize = uiState.preferences.subtitleFontSize.sizeSp.sp,
                            lineHeight = (uiState.preferences.subtitleFontSize.sizeSp * 1.35f).sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        // Buffering Indicator
        if (!uiState.isEmbed && uiState.exoSnapshot.isBuffering && effectiveError == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(NovaColors.ScrimDark, shape = RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 14.dp)
            ) {
                Text(
                    text = "جاري تحميل البث...",
                    style = MaterialTheme.typography.titleMedium,
                    color = NovaColors.TextPrimary
                )
            }
        }

        // Failover transition toast
        uiState.failoverNotice?.let { notice ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp)
                    .background(NovaColors.IndigoSurface.copy(alpha = 0.92f), shape = RoundedCornerShape(12.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelLarge,
                    color = NovaColors.VioletTint
                )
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
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                    border = Border(
                        border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                        shape = RoundedCornerShape(20.dp)
                    ),
                    modifier = Modifier.widthIn(min = 460.dp, max = 580.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(32.dp),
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
                                NovaColors.Obsidian.copy(alpha = 0.85f),
                                Color.Transparent,
                                Color.Transparent,
                                NovaColors.Obsidian.copy(alpha = 0.94f)
                            )
                        )
                    )
                    .padding(horizontal = 40.dp, vertical = 28.dp)
            ) {
                // Top Header
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = uiState.title,
                            style = MaterialTheme.typography.headlineLarge,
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

                // Bottom Transport & Track Controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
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
                                    .height(6.dp)
                                    .background(NovaColors.IndigoElevated, RoundedCornerShape(3.dp))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(fraction)
                                        .fillMaxHeight()
                                        .background(NovaColors.PurplePrimary, RoundedCornerShape(3.dp))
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
                            NovaSecondaryButton(
                                text = "الترجمة",
                                leadingIcon = Icons.Rounded.ClosedCaption,
                                onClick = { viewModel.openPanel(PlayerPanel.SUBTITLES) }
                            )
                            if (!uiState.isLiveStream) {
                                NovaSecondaryButton(
                                    text = "المصادر",
                                    leadingIcon = Icons.Rounded.Link,
                                    onClick = { viewModel.openPanel(PlayerPanel.SOURCES) }
                                )
                            }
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

        // Side Drawer Panel for Audio, Subtitles/Sync/Providers, Sources, and Live Channels
        if (uiState.activePanel != PlayerPanel.NONE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NovaColors.ScrimDark),
                contentAlignment = Alignment.CenterEnd
            ) {
                Surface(
                    shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
                    colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoBase),
                    border = Border(
                        border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                        shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
                    ),
                    modifier = Modifier
                        .width(460.dp)
                        .fillMaxHeight()
                ) {
                    when (uiState.activePanel) {
                        PlayerPanel.AUDIO -> AudioTracksPanel(
                            uiState = uiState,
                            onSelectAudio = viewModel::selectAudioTrack,
                            onClose = viewModel::closePanel
                        )
                        PlayerPanel.SUBTITLES -> SubtitlesPanel(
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
            PanelOptionRow(
                title = track.label,
                trailing = if (selected) "نشط" else track.providerName,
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
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                        border = Border(
                            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                            shape = RoundedCornerShape(10.dp)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (customSubUrl.isEmpty()) {
                                Text(
                                    text = "https://.../arabic.srt",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NovaColors.TextMuted
                                )
                            }
                            BasicTextField(
                                value = customSubUrl,
                                onValueChange = { customSubUrl = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = NovaColors.TextPrimary
                                ),
                                cursorBrush = SolidColor(NovaColors.VioletSoft),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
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
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                    border = Border(
                        border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                        shape = RoundedCornerShape(10.dp)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        BasicTextField(
                            value = customUrl,
                            onValueChange = { customUrl = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = NovaColors.TextPrimary
                            ),
                            cursorBrush = SolidColor(NovaColors.VioletSoft),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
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
private fun PanelOptionRow(
    title: String,
    trailing: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) NovaColors.PurpleDeep else NovaColors.IndigoSurface,
            focusedContainerColor = NovaColors.PurplePrimary
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, if (selected) NovaColors.VioletSoft else NovaColors.IndigoBorder),
                shape = RoundedCornerShape(12.dp)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, NovaColors.TextPrimary),
                shape = RoundedCornerShape(12.dp)
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = NovaColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (trailing.isNotBlank()) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaColors.VioletTint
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
