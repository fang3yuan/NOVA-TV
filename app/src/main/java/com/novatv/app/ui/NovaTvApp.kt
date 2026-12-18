package com.novatv.app.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.rememberDrawerState
import com.novatv.app.core.navigation.NovaDestination
import com.novatv.app.core.navigation.NovaRoutes
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaGlassModalContainer
import com.novatv.app.core.ui.NovaNavigationScaffold
import com.novatv.app.core.ui.NovaPrimaryButton
import com.novatv.app.core.ui.NovaSecondaryButton
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.PlayerLaunchRequest
import com.novatv.app.data.model.WatchProgressItem
import com.novatv.app.di.AppContainer
import com.novatv.app.startup.StartupPhase
import com.novatv.app.ui.detail.MediaDetailScreen
import com.novatv.app.ui.detail.MediaDetailViewModel
import com.novatv.app.ui.home.HomeScreen
import com.novatv.app.ui.home.HomeViewModel
import com.novatv.app.ui.livetv.LiveTvScreen
import com.novatv.app.ui.livetv.LiveTvViewModel
import com.novatv.app.ui.movies.MoviesScreen
import com.novatv.app.ui.movies.MoviesViewModel
import com.novatv.app.ui.mylist.MyListScreen
import com.novatv.app.ui.mylist.MyListViewModel
import com.novatv.app.ui.player.PlayerScreen
import com.novatv.app.ui.player.PlayerViewModel
import com.novatv.app.ui.search.SearchScreen
import com.novatv.app.ui.search.SearchViewModel
import com.novatv.app.ui.settings.SettingsScreen
import com.novatv.app.ui.settings.SettingsViewModel
import com.novatv.app.ui.startup.NovaCinematicIntroOverlay

private val HomeSettleEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Root NOVA TV composable orchestrating the cinematic startup sequence,
 * translucent navigation scaffold, destinations, D-pad focus handoff,
 * and Android TV Back button behavior.
 */
@Composable
fun NovaTvApp(
    appContainer: AppContainer
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isDetailRoute = currentRoute?.startsWith("detail/") == true
    val isPlayerRoute = currentRoute == NovaRoutes.PLAYER
    val isFullscreenOverlayRoute = isDetailRoute || isPlayerRoute
    val currentDestination = NovaDestination.fromRoute(currentRoute)

    val preferences by appContainer.foundationRepository.preferences.collectAsStateWithLifecycle()
    val startupState by appContainer.startupCoordinator.uiState.collectAsStateWithLifecycle()
    val isStartupActive = startupState.phase != StartupPhase.COMPLETED
    val isStartupRevealing =
        startupState.phase == StartupPhase.TRANSITIONING || startupState.phase == StartupPhase.COMPLETED

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val railFocusRequesters = remember {
        NovaDestination.entries.associateWith { FocusRequester() }
    }
    val screenFocusRequesters = remember {
        NovaDestination.entries.associateWith { FocusRequester() }
    }

    var focusContentSignal by remember { mutableStateOf(!preferences.autoFocusNavRail) }
    var pendingGenreForMovies by remember { mutableStateOf<Genre?>(null) }
    var activePlayerRequest by remember { mutableStateOf<PlayerLaunchRequest?>(null) }
    var activeLiveChannelKey by remember { mutableStateOf<String?>(null) }
    var showExitDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current

    // Ensure background local initialization runs even if NovaTvApp is hosted directly in tests.
    LaunchedEffect(appContainer) {
        appContainer.beginStartupInitialization()
    }

    fun navigateTo(destination: NovaDestination, focusContent: Boolean = true) {
        if (isFullscreenOverlayRoute || destination != currentDestination) {
            navController.navigate(destination.route) {
                popUpTo(NovaDestination.HOME.route) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
        drawerState.setValue(DrawerValue.Closed)
        focusContentSignal = focusContent
    }

    fun openMediaDetails(item: MediaItem) {
        drawerState.setValue(DrawerValue.Closed)
        navController.navigate(NovaRoutes.mediaDetail(item.mediaType, item.id))
    }

    fun launchPlayer(request: PlayerLaunchRequest) {
        if (request.streamUrl.isBlank()) return
        activePlayerRequest = request
        activeLiveChannelKey = if (request.isLiveStream) request.liveChannelKey else null
        drawerState.setValue(DrawerValue.Closed)
        if (currentRoute != NovaRoutes.PLAYER) {
            navController.navigate(NovaRoutes.PLAYER) {
                launchSingleTop = true
            }
        }
    }

    var wasInPlayerRoute by remember { mutableStateOf(false) }
    LaunchedEffect(isPlayerRoute) {
        if (isPlayerRoute) {
            wasInPlayerRoute = true
        } else if (wasInPlayerRoute) {
            wasInPlayerRoute = false
            activeLiveChannelKey = null
            activePlayerRequest = null
        }
    }

    fun resumeWatchProgress(item: WatchProgressItem) {
        launchPlayer(
            PlayerLaunchRequest(
                mediaKey = item.mediaKey,
                tmdbId = item.tmdbId,
                mediaType = item.mediaType,
                seasonNumber = item.seasonNumber,
                episodeNumber = item.episodeNumber,
                title = item.title,
                subtitleLabel = item.subtitleLabel,
                posterUrl = item.posterUrl,
                backdropUrl = item.backdropUrl,
                streamUrl = item.streamUrl,
                isSampleDiagnostics = false
            )
        )
    }

    // Hand initial D-pad focus to the rail or Home only after startup dissolve finishes
    LaunchedEffect(isStartupActive) {
        if (!isStartupActive && preferences.autoFocusNavRail) {
            drawerState.setValue(DrawerValue.Open)
            runCatching { railFocusRequesters[NovaDestination.HOME]?.requestFocus() }
        }
    }

    BackHandler(enabled = !isStartupActive) {
        when {
            showExitDialog -> {
                showExitDialog = false
            }
            isFullscreenOverlayRoute -> {
                navController.popBackStack()
            }
            drawerState.currentValue == DrawerValue.Closed -> {
                drawerState.setValue(DrawerValue.Open)
                runCatching { railFocusRequesters[currentDestination]?.requestFocus() }
            }
            currentDestination != NovaDestination.HOME -> {
                navigateTo(NovaDestination.HOME, focusContent = false)
                drawerState.setValue(DrawerValue.Open)
                runCatching { railFocusRequesters[NovaDestination.HOME]?.requestFocus() }
            }
            else -> {
                showExitDialog = true
            }
        }
    }

    val transitionDuration = if (preferences.reducedMotion) 0 else 180
    val homeScale by animateFloatAsState(
        targetValue = if (isStartupRevealing || preferences.reducedMotion) 1f else 0.985f,
        animationSpec = tween(
            durationMillis = if (preferences.reducedMotion) 0 else 1050,
            easing = HomeSettleEasing
        ),
        label = "homeRevealScale"
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(NovaColors.Obsidian)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = homeScale
                        scaleY = homeScale
                    }
            ) {
                val navHostContent: @Composable () -> Unit = {
                    NavHost(
                        navController = navController,
                        startDestination = NovaDestination.HOME.route,
                        enterTransition = { fadeIn(animationSpec = tween(transitionDuration)) },
                        exitTransition = { fadeOut(animationSpec = tween(transitionDuration)) }
                    ) {
                        composable(NovaDestination.HOME.route) {
                            val homeViewModel: HomeViewModel = viewModel(factory = appContainer.viewModelFactory)
                            HomeScreen(
                                viewModel = homeViewModel,
                                initialFocusRequester = screenFocusRequesters.getValue(NovaDestination.HOME),
                                shouldRequestInitialFocus = !isStartupActive &&
                                    focusContentSignal &&
                                    currentDestination == NovaDestination.HOME,
                                onNavigateTo = { target -> navigateTo(target, focusContent = true) },
                                onMediaSelected = ::openMediaDetails,
                                onGenreSelected = { genre ->
                                    pendingGenreForMovies = genre
                                    navigateTo(NovaDestination.MOVIES, focusContent = true)
                                },
                                onResumeWatchItem = ::resumeWatchProgress,
                                onPlayRequest = ::launchPlayer
                            )
                        }

                        composable(NovaDestination.SEARCH.route) {
                            val searchViewModel: SearchViewModel = viewModel(factory = appContainer.viewModelFactory)
                            SearchScreen(
                                viewModel = searchViewModel,
                                initialFocusRequester = screenFocusRequesters.getValue(NovaDestination.SEARCH),
                                shouldRequestInitialFocus = !isStartupActive &&
                                    focusContentSignal &&
                                    currentDestination == NovaDestination.SEARCH,
                                onNavigateTo = { target -> navigateTo(target, focusContent = true) },
                                onMediaSelected = ::openMediaDetails
                            )
                        }

                        composable(NovaDestination.LIVE_TV.route) {
                            val liveTvViewModel: LiveTvViewModel = viewModel(factory = appContainer.viewModelFactory)
                            LaunchedEffect(activeLiveChannelKey) {
                                liveTvViewModel.markChannelPlaying(activeLiveChannelKey)
                            }
                            LiveTvScreen(
                                viewModel = liveTvViewModel,
                                initialFocusRequester = screenFocusRequesters.getValue(NovaDestination.LIVE_TV),
                                shouldRequestInitialFocus = !isStartupActive &&
                                    focusContentSignal &&
                                    currentDestination == NovaDestination.LIVE_TV,
                                onNavigateTo = { target -> navigateTo(target, focusContent = true) },
                                onPlayChannel = { request ->
                                    launchPlayer(request)
                                }
                            )
                        }

                        composable(NovaDestination.MOVIES.route) {
                            val moviesViewModel: MoviesViewModel = viewModel(factory = appContainer.viewModelFactory)
                            LaunchedEffect(pendingGenreForMovies) {
                                pendingGenreForMovies?.let { genre ->
                                    moviesViewModel.openWithGenre(genre)
                                    pendingGenreForMovies = null
                                }
                            }
                            MoviesScreen(
                                viewModel = moviesViewModel,
                                initialFocusRequester = screenFocusRequesters.getValue(NovaDestination.MOVIES),
                                shouldRequestInitialFocus = !isStartupActive &&
                                    focusContentSignal &&
                                    currentDestination == NovaDestination.MOVIES,
                                onNavigateTo = { target -> navigateTo(target, focusContent = true) },
                                onMediaSelected = ::openMediaDetails,
                                onPlayRequest = ::launchPlayer
                            )
                        }

                        composable(NovaDestination.MY_LIST.route) {
                            val myListViewModel: MyListViewModel = viewModel(factory = appContainer.viewModelFactory)
                            MyListScreen(
                                viewModel = myListViewModel,
                                initialFocusRequester = screenFocusRequesters.getValue(NovaDestination.MY_LIST),
                                shouldRequestInitialFocus = !isStartupActive &&
                                    focusContentSignal &&
                                    currentDestination == NovaDestination.MY_LIST,
                                onNavigateTo = { target -> navigateTo(target, focusContent = true) },
                                onMediaSelected = ::openMediaDetails
                            )
                        }

                        composable(NovaDestination.SETTINGS.route) {
                            val settingsViewModel: SettingsViewModel = viewModel(factory = appContainer.viewModelFactory)
                            SettingsScreen(
                                viewModel = settingsViewModel,
                                initialFocusRequester = screenFocusRequesters.getValue(NovaDestination.SETTINGS),
                                shouldRequestInitialFocus = !isStartupActive &&
                                    focusContentSignal &&
                                    currentDestination == NovaDestination.SETTINGS,
                                onOpenLiveTv = { navigateTo(NovaDestination.LIVE_TV, focusContent = true) }
                            )
                        }

                        composable(
                            route = NovaRoutes.MEDIA_DETAIL_PATTERN,
                            arguments = listOf(
                                navArgument("mediaType") { type = NavType.StringType },
                                navArgument("mediaId") { type = NavType.IntType }
                            )
                        ) { entry ->
                            val mediaType = MediaType.fromRoute(entry.arguments?.getString("mediaType"))
                            val mediaId = entry.arguments?.getInt("mediaId") ?: 0
                            val detailViewModel: MediaDetailViewModel = viewModel(
                                key = "detail_${mediaType.routeValue}_$mediaId",
                                factory = appContainer.mediaDetailViewModelFactory(mediaType, mediaId)
                            )
                            MediaDetailScreen(
                                viewModel = detailViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenSettings = { navigateTo(NovaDestination.SETTINGS, focusContent = true) },
                                onPlay = ::launchPlayer
                            )
                        }

                        composable(NovaRoutes.PLAYER) {
                            val request = activePlayerRequest
                            if (request == null || request.streamUrl.isBlank()) {
                                LaunchedEffect(Unit) {
                                    activeLiveChannelKey = null
                                    activePlayerRequest = null
                                    navController.popBackStack()
                                }
                            } else {
                                val playerViewModel: PlayerViewModel = viewModel(
                                    key = "player_${request.mediaKey}_${request.streamUrl}",
                                    factory = appContainer.playerViewModelFactory(
                                        request = request,
                                        onLiveChannelChanged = { channelKey -> activeLiveChannelKey = channelKey }
                                    )
                                )
                                PlayerScreen(
                                    viewModel = playerViewModel,
                                    onExit = {
                                        activeLiveChannelKey = null
                                        activePlayerRequest = null
                                        navController.popBackStack()
                                    }
                                )
                            }
                        }
                    }
                }

                if (isFullscreenOverlayRoute) {
                    navHostContent()
                } else {
                    NovaNavigationScaffold(
                        selectedDestination = currentDestination,
                        onDestinationSelected = { destination ->
                            navigateTo(destination, focusContent = true)
                        },
                        railFocusRequesters = railFocusRequesters,
                        drawerState = drawerState,
                        content = navHostContent
                    )
                }

                if (showExitDialog) {
                    ExitConfirmationOverlay(
                        onStay = { showExitDialog = false },
                        onExit = { (context as? Activity)?.finish() }
                    )
                }
            }

            if (isStartupActive) {
                NovaCinematicIntroOverlay(
                    startupState = startupState,
                    reducedMotion = preferences.reducedMotion,
                    onPlaybackReady = appContainer.startupCoordinator::onPlaybackReady,
                    onVideoEnded = appContainer.startupCoordinator::onVideoEnded,
                    onPlaybackError = appContainer.startupCoordinator::onPlaybackError,
                    onSkipIntro = appContainer.startupCoordinator::skipIntro,
                    onTransitionCompleted = appContainer.startupCoordinator::onTransitionCompleted
                )
            }
        }
    }
}

@Composable
private fun ExitConfirmationOverlay(
    onStay: () -> Unit,
    onExit: () -> Unit
) {
    val stayFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { stayFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NovaColors.ScrimDark),
        contentAlignment = Alignment.Center
    ) {
        NovaGlassModalContainer(
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.widthIn(min = 440.dp, max = 540.dp)
        ) {
            Column(
                modifier = Modifier.padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "هل تريد الخروج من نوفا TV؟",
                    style = MaterialTheme.typography.headlineLarge,
                    color = NovaColors.TextPrimary
                )
                Text(
                    text = "يمكنك العودة إلى الشاشة الرئيسية للتلفاز أو البقاء داخل التطبيق.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = NovaColors.TextSecondary
                )
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    NovaPrimaryButton(
                        text = "البقاء في التطبيق",
                        onClick = onStay,
                        modifier = Modifier.focusRequester(stayFocusRequester)
                    )
                    NovaSecondaryButton(
                        text = "خروج",
                        onClick = onExit
                    )
                }
            }
        }
    }
}
