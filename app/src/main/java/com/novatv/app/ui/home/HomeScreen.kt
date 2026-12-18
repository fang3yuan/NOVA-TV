package com.novatv.app.ui.home

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.novatv.app.core.navigation.NovaDestination
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaAccentTag
import com.novatv.app.core.ui.NovaAmbientBackdrop
import com.novatv.app.core.ui.NovaBrandMark
import com.novatv.app.core.ui.NovaCatalogErrorCard
import com.novatv.app.core.ui.NovaGenreRow
import com.novatv.app.core.ui.NovaGlassModalContainer
import com.novatv.app.core.ui.NovaGlassPanel
import com.novatv.app.core.ui.NovaLoadingShelfRow
import com.novatv.app.core.ui.NovaMediaRow
import com.novatv.app.core.ui.NovaMissingCredentialsCard
import com.novatv.app.core.ui.NovaPrimaryButton
import com.novatv.app.core.ui.NovaSecondaryButton
import com.novatv.app.core.ui.novaBrandAccentBrush
import com.novatv.app.core.ui.novaGlassBorderBrush
import com.novatv.app.core.ui.novaGlassSheenBrush
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.PlayerLaunchRequest
import com.novatv.app.data.model.WatchProgressItem
import com.novatv.app.ui.player.formatDuration
import kotlinx.coroutines.flow.collectLatest
import java.util.Locale

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    initialFocusRequester: FocusRequester,
    shouldRequestInitialFocus: Boolean,
    onNavigateTo: (NovaDestination) -> Unit,
    onMediaSelected: (MediaItem) -> Unit,
    onGenreSelected: (Genre) -> Unit,
    onResumeWatchItem: (WatchProgressItem) -> Unit,
    onPlayRequest: ((PlayerLaunchRequest) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val detailsActionRequester = remember { FocusRequester() }
    val favoriteActionRequester = remember { FocusRequester() }
    var focusedBackdropUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.launchEvents.collectLatest { req ->
            onPlayRequest?.invoke(req)
        }
    }

    LaunchedEffect(shouldRequestInitialFocus, uiState.isLoading) {
        if (shouldRequestInitialFocus && !uiState.isLoading) {
            runCatching { initialFocusRequester.requestFocus() }
        }
    }

    val activeBackdropUrl = focusedBackdropUrl
        ?: uiState.featuredMovie?.backdropUrl
        ?: uiState.featuredMovie?.posterUrl

    Box(modifier = modifier.fillMaxSize()) {
        NovaAmbientBackdrop(
            imageUrl = activeBackdropUrl,
            blurRadius = 32.dp,
            imageAlpha = 0.44f
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 24.dp, bottom = 56.dp),
            verticalArrangement = Arrangement.spacedBy(30.dp)
        ) {
            item(key = "home_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 40.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NovaBrandMark()
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NovaAccentTag(label = "أفلام ومسلسلات", highlighted = false)
                    }
                }
            }

            if (uiState.isLoading) {
                item(key = "home_loading_hero") {
                    NovaGlassPanel(
                        shape = RoundedCornerShape(24.dp),
                        containerColor = NovaColors.GlassSurfaceSubtle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(372.dp)
                            .padding(horizontal = 40.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(40.dp),
                            contentAlignment = Alignment.BottomStart
                        ) {
                            Text(
                                text = "جاري تجهيز العروض...",
                                style = MaterialTheme.typography.titleLarge,
                                color = NovaColors.TextSecondary
                            )
                        }
                    }
                }
                item(key = "home_loading_row_1") {
                    NovaLoadingShelfRow(title = "أفلام رائجة")
                }
                item(key = "home_loading_row_2") {
                    NovaLoadingShelfRow(title = "مسلسلات شائعة")
                }
            } else if (uiState.missingCredentials) {
                if (uiState.continueWatching.isNotEmpty()) {
                    item(key = "row_continue_watching_offline") {
                        NovaContinueWatchingRow(
                            items = uiState.continueWatching,
                            onResumeClick = onResumeWatchItem,
                            onFocused = { item -> focusedBackdropUrl = item.backdropUrl ?: item.posterUrl }
                        )
                    }
                }

                item(key = "home_missing_credentials") {
                    NovaMissingCredentialsCard(
                        onOpenSettings = { onNavigateTo(NovaDestination.SETTINGS) },
                        primaryFocusRequester = initialFocusRequester,
                        modifier = Modifier.padding(horizontal = 40.dp)
                    )
                }
            } else if (uiState.errorMessage != null) {
                if (uiState.continueWatching.isNotEmpty()) {
                    item(key = "row_continue_watching_err") {
                        NovaContinueWatchingRow(
                            items = uiState.continueWatching,
                            onResumeClick = onResumeWatchItem,
                            onFocused = { item -> focusedBackdropUrl = item.backdropUrl ?: item.posterUrl }
                        )
                    }
                }

                item(key = "home_error") {
                    NovaCatalogErrorCard(
                        message = uiState.errorMessage.orEmpty(),
                        onRetry = { viewModel.loadHomeCatalog(forceRefresh = true) },
                        primaryFocusRequester = initialFocusRequester,
                        modifier = Modifier.padding(horizontal = 40.dp)
                    )
                }
            } else {
                uiState.featuredMovie?.let { featured ->
                    item(key = "featured_movie_hero") {
                        val heroShape = RoundedCornerShape(24.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(384.dp)
                                .padding(horizontal = 40.dp)
                                .shadow(
                                    elevation = 24.dp,
                                    shape = heroShape,
                                    ambientColor = Color.Black.copy(alpha = 0.78f),
                                    spotColor = NovaColors.SignatureViolet.copy(alpha = 0.20f)
                                )
                                .clip(heroShape)
                                .background(NovaColors.GlassSurface)
                                .border(
                                    width = 1.dp,
                                    brush = novaGlassBorderBrush(focused = false),
                                    shape = heroShape
                                )
                        ) {
                            if (featured.backdropUrl != null || featured.posterUrl != null) {
                                AsyncImage(
                                    model = featured.backdropUrl ?: featured.posterUrl,
                                    contentDescription = featured.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            // Dual-layer cinematic scrim ensuring crisp contrast under RTL text on right side
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(
                                                NovaColors.Obsidian.copy(alpha = 0.18f),
                                                NovaColors.MidnightCanvas.copy(alpha = 0.68f),
                                                NovaColors.Obsidian.copy(alpha = 0.94f)
                                            )
                                        )
                                    )
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                NovaColors.Obsidian.copy(alpha = 0.35f),
                                                NovaColors.Obsidian.copy(alpha = 0.90f)
                                            )
                                        )
                                    )
                            )

                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth(0.66f)
                                    .padding(horizontal = 36.dp, vertical = 32.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                val genreLabel = uiState.featuredGenres.joinToString(" · ")
                                    .ifBlank { featured.mediaType.displayLabel }
                                val ratingText = featured.voteAverage.takeIf { it > 0.0 }?.let {
                                    String.format(Locale.US, "★ %.1f", it)
                                }
                                val metaLine = listOfNotNull(
                                    genreLabel,
                                    featured.releaseYear.takeIf { it.isNotBlank() },
                                    ratingText
                                ).joinToString("  ·  ")

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(18.dp)
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(novaBrandAccentBrush())
                                    )
                                    Text(
                                        text = metaLine,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = NovaColors.VioletTint,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Text(
                                    text = featured.title,
                                    style = MaterialTheme.typography.displayMedium,
                                    color = NovaColors.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (featured.overview.isNotBlank()) {
                                    Text(
                                        text = featured.overview,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = NovaColors.TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(modifier = Modifier.height(2.dp))

                                Row(
                                    modifier = Modifier.focusRestorer { initialFocusRequester },
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    NovaPrimaryButton(
                                        text = if (uiState.isResolvingFeaturedPlayback) "جاري التحضير..." else "مشاهدة",
                                        leadingIcon = Icons.Rounded.PlayArrow,
                                        onClick = {
                                            focusedBackdropUrl = featured.backdropUrl ?: featured.posterUrl
                                            viewModel.watchFeatured()
                                        },
                                        modifier = Modifier
                                            .focusRequester(initialFocusRequester)
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    focusedBackdropUrl = featured.backdropUrl ?: featured.posterUrl
                                                }
                                            }
                                    )
                                    NovaSecondaryButton(
                                        text = "عرض التفاصيل",
                                        leadingIcon = Icons.Rounded.Info,
                                        onClick = { onMediaSelected(featured) },
                                        modifier = Modifier
                                            .focusRequester(detailsActionRequester)
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    focusedBackdropUrl = featured.backdropUrl ?: featured.posterUrl
                                                }
                                            }
                                    )
                                    Surface(
                                        onClick = viewModel::toggleFeaturedFavorite,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .focusRequester(favoriteActionRequester),
                                        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
                                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                                        colors = ClickableSurfaceDefaults.colors(
                                            containerColor = if (uiState.isFeaturedFavorite) {
                                                NovaColors.PurpleDeep.copy(alpha = 0.65f)
                                            } else {
                                                NovaColors.GlassSurface
                                            },
                                            focusedContainerColor = NovaColors.GlassFocused
                                        ),
                                        border = ClickableSurfaceDefaults.border(
                                            border = Border(
                                                border = BorderStroke(1.dp, novaGlassBorderBrush(focused = false)),
                                                shape = RoundedCornerShape(14.dp)
                                            ),
                                            focusedBorder = Border(
                                                border = BorderStroke(1.5.dp, novaGlassBorderBrush(focused = true)),
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                        )
                                    ) {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (uiState.isFeaturedFavorite) {
                                                    Icons.Rounded.Bookmark
                                                } else {
                                                    Icons.Rounded.BookmarkBorder
                                                },
                                                contentDescription = if (uiState.isFeaturedFavorite) "في قائمتي" else "إضافة لقائمتي",
                                                tint = NovaColors.TextPrimary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (uiState.continueWatching.isNotEmpty()) {
                    item(key = "row_continue_watching") {
                        NovaContinueWatchingRow(
                            items = uiState.continueWatching,
                            onResumeClick = onResumeWatchItem,
                            onFocused = { item -> focusedBackdropUrl = item.backdropUrl ?: item.posterUrl }
                        )
                    }
                }

                if (uiState.trendingMovies.isNotEmpty()) {
                    item(key = "row_trending_movies") {
                        NovaMediaRow(
                            title = "أفلام رائجة",
                            subtitle = "الأكثر مشاهدة هذا الأسبوع",
                            items = uiState.trendingMovies,
                            onItemClick = onMediaSelected,
                            onItemFocused = { item -> focusedBackdropUrl = item.backdropUrl ?: item.posterUrl }
                        )
                    }
                }

                if (uiState.popularSeries.isNotEmpty()) {
                    item(key = "row_popular_series") {
                        NovaMediaRow(
                            title = "مسلسلات شائعة",
                            subtitle = "أبرز المسلسلات والمواسم الحالية",
                            items = uiState.popularSeries,
                            onItemClick = onMediaSelected,
                            onItemFocused = { item -> focusedBackdropUrl = item.backdropUrl ?: item.posterUrl }
                        )
                    }
                }

                if (uiState.recommendedCategories.isNotEmpty()) {
                    item(key = "row_recommended_categories") {
                        NovaGenreRow(
                            title = "تصنيفات مقترحة",
                            genres = uiState.recommendedCategories,
                            onGenreClick = onGenreSelected
                        )
                    }
                }
            }

            if (uiState.recentlyViewed.isNotEmpty()) {
                item(key = "row_recently_viewed") {
                    NovaMediaRow(
                        title = "شُوهد مؤخراً",
                        subtitle = "العودة سريعاً إلى العناوين التي استعرضتها",
                        items = uiState.recentlyViewed,
                        onItemClick = onMediaSelected,
                        onItemFocused = { item -> focusedBackdropUrl = item.backdropUrl ?: item.posterUrl }
                    )
                }
            }
        }

        if (uiState.isResolvingFeaturedPlayback) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NovaColors.ScrimDark),
                contentAlignment = Alignment.Center
            ) {
                NovaGlassModalContainer(
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.widthIn(min = 380.dp, max = 520.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "تجهيز العرض",
                            style = MaterialTheme.typography.labelLarge,
                            color = NovaColors.VioletSoft
                        )
                        Text(
                            text = uiState.featuredMovie?.title.orEmpty(),
                            style = MaterialTheme.typography.headlineMedium,
                            color = NovaColors.TextPrimary
                        )
                        Text(
                            text = "جاري البحث عن أفضل جودة وترجمة متوافقة...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.TextSecondary
                        )
                    }
                }
            }
        }

        uiState.featuredPlaybackError?.let { errorMsg ->
            val closeFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NovaColors.ScrimDark),
                contentAlignment = Alignment.Center
            ) {
                NovaGlassModalContainer(
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.widthIn(min = 460.dp, max = 600.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(30.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "تعذر التشغيل المباشر",
                            style = MaterialTheme.typography.labelLarge,
                            color = NovaColors.SignaturePink
                        )
                        Text(
                            text = errorMsg,
                            style = MaterialTheme.typography.bodyLarge,
                            color = NovaColors.TextSecondary
                        )
                        Row(
                            modifier = Modifier.padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            uiState.featuredMovie?.let { featured ->
                                NovaPrimaryButton(
                                    text = "عرض التفاصيل",
                                    onClick = {
                                        viewModel.dismissFeaturedPlaybackError()
                                        onMediaSelected(featured)
                                    }
                                )
                            }
                            NovaSecondaryButton(
                                text = "الإعدادات",
                                onClick = {
                                    viewModel.dismissFeaturedPlaybackError()
                                    onNavigateTo(NovaDestination.SETTINGS)
                                }
                            )
                            NovaSecondaryButton(
                                text = "إغلاق",
                                onClick = viewModel::dismissFeaturedPlaybackError,
                                modifier = Modifier.focusRequester(closeFocus)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NovaContinueWatchingRow(
    items: List<WatchProgressItem>,
    onResumeClick: (WatchProgressItem) -> Unit,
    onFocused: ((WatchProgressItem) -> Unit)? = null
) {
    val firstItemRequester = remember { FocusRequester() }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(novaBrandAccentBrush())
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "متابعة المشاهدة",
                    style = MaterialTheme.typography.titleLarge,
                    color = NovaColors.TextPrimary
                )
                Text(
                    text = "استكمل المشاهدة من آخر نقطة توقفت عندها",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextSecondary
                )
            }
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .focusRestorer { firstItemRequester },
            contentPadding = PaddingValues(horizontal = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            itemsIndexed(
                items = items,
                key = { _, item -> item.mediaKey }
            ) { index, item ->
                var isFocused by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(18.dp)

                Card(
                    onClick = { onResumeClick(item) },
                    modifier = Modifier
                        .width(296.dp)
                        .height(174.dp)
                        .shadow(
                            elevation = if (isFocused) 18.dp else 8.dp,
                            shape = shape,
                            ambientColor = Color.Black.copy(alpha = 0.72f),
                            spotColor = if (isFocused) NovaColors.SignatureViolet.copy(alpha = 0.25f) else Color.Black
                        )
                        .then(if (index == 0) Modifier.focusRequester(firstItemRequester) else Modifier)
                        .onFocusChanged { state ->
                            isFocused = state.isFocused
                            if (state.isFocused) {
                                onFocused?.invoke(item)
                            }
                        },
                    shape = CardDefaults.shape(shape = shape),
                    scale = CardDefaults.scale(focusedScale = 1.035f),
                    colors = CardDefaults.colors(
                        containerColor = NovaColors.GlassSurface,
                        focusedContainerColor = NovaColors.GlassSurfaceElevated
                    ),
                    border = CardDefaults.border(
                        border = Border(
                            border = BorderStroke(1.dp, novaGlassBorderBrush(focused = false)),
                            shape = shape
                        ),
                        focusedBorder = Border(
                            border = BorderStroke(1.8.dp, novaGlassBorderBrush(focused = true)),
                            shape = shape
                        )
                    )
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val imageUrl = item.backdropUrl ?: item.posterUrl
                        if (imageUrl != null) {
                            AsyncImage(
                                model = imageUrl,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(NovaColors.IndigoElevated)
                                    .background(novaGlassSheenBrush()),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = NovaColors.VioletSoft,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            NovaColors.Obsidian.copy(alpha = 0.45f),
                                            NovaColors.Obsidian.copy(alpha = 0.94f)
                                        )
                                    )
                                )
                        )

                        // Frosted play badge
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(NovaColors.GlassSurface)
                                .border(
                                    width = 1.dp,
                                    brush = novaGlassBorderBrush(focused = isFocused),
                                    shape = RoundedCornerShape(10.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = NovaColors.TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = NovaColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val detailLine = listOfNotNull(
                                item.subtitleLabel.takeIf { it.isNotBlank() },
                                "استكمال ${formatDuration(item.positionMs)}"
                            ).joinToString(" · ")
                            Text(
                                text = detailLine,
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaColors.VioletTint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color.White.copy(alpha = 0.16f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(item.progressFraction)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(novaBrandAccentBrush())
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
