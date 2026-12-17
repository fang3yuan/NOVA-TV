package com.novatv.app.ui.home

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.novatv.app.core.navigation.NovaDestination
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaAccentTag
import com.novatv.app.core.ui.NovaBrandMark
import com.novatv.app.core.ui.NovaCatalogErrorCard
import com.novatv.app.core.ui.NovaGenreRow
import com.novatv.app.core.ui.NovaLoadingShelfRow
import com.novatv.app.core.ui.NovaMediaRow
import com.novatv.app.core.ui.NovaMissingCredentialsCard
import com.novatv.app.core.ui.NovaPrimaryButton
import com.novatv.app.core.ui.NovaSecondaryButton
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.WatchProgressItem
import com.novatv.app.ui.player.formatDuration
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
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val secondaryActionRequester = remember { FocusRequester() }

    LaunchedEffect(shouldRequestInitialFocus, uiState.isLoading) {
        if (shouldRequestInitialFocus && !uiState.isLoading) {
            runCatching { initialFocusRequester.requestFocus() }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(NovaColors.Obsidian),
        contentPadding = PaddingValues(top = 28.dp, bottom = 52.dp),
        verticalArrangement = Arrangement.spacedBy(32.dp)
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NovaAccentTag(label = "أفلام ومسلسلات", highlighted = false)
                }
            }
        }

        if (uiState.isLoading) {
            item(key = "home_loading_hero") {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                    border = Border(
                        border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                        shape = RoundedCornerShape(22.dp)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .padding(horizontal = 40.dp)
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(40.dp),
                        contentAlignment = Alignment.BottomStart
                    ) {
                        Text(
                            text = "جاري تحميل أبرز العروض...",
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
                        onResumeClick = onResumeWatchItem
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
                        onResumeClick = onResumeWatchItem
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
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                        border = Border(
                            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                            shape = RoundedCornerShape(22.dp)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .padding(horizontal = 40.dp)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (featured.backdropUrl != null) {
                                AsyncImage(
                                    model = featured.backdropUrl,
                                    contentDescription = featured.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(
                                                NovaColors.Obsidian.copy(alpha = 0.96f),
                                                NovaColors.IndigoBase.copy(alpha = 0.84f),
                                                NovaColors.Obsidian.copy(alpha = 0.25f)
                                            )
                                        )
                                    )
                            )

                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .fillMaxWidth(0.68f)
                                    .padding(horizontal = 40.dp, vertical = 32.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                val metaLine = listOfNotNull(
                                    "فيلم مميز",
                                    featured.releaseYear.takeIf { it.isNotBlank() },
                                    featured.voteAverage.takeIf { it > 0.0 }?.let {
                                        String.format(Locale.US, "★ %.1f", it)
                                    }
                                ).joinToString(" · ")

                                Text(
                                    text = metaLine,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = NovaColors.VioletSoft
                                )

                                Text(
                                    text = featured.title,
                                    style = MaterialTheme.typography.displayMedium,
                                    color = NovaColors.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Text(
                                    text = featured.overview.ifBlank { "لا يتوفر وصف متاح حالياً." },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = NovaColors.TextSecondary,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Row(
                                    modifier = Modifier.focusRestorer { initialFocusRequester },
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    NovaPrimaryButton(
                                        text = "عرض التفاصيل",
                                        leadingIcon = Icons.Rounded.Info,
                                        onClick = { onMediaSelected(featured) },
                                        modifier = Modifier.focusRequester(initialFocusRequester)
                                    )
                                    NovaSecondaryButton(
                                        text = if (uiState.isFeaturedFavorite) "في قائمتي" else "إضافة لقائمتي",
                                        leadingIcon = if (uiState.isFeaturedFavorite) {
                                            Icons.Rounded.Bookmark
                                        } else {
                                            Icons.Rounded.BookmarkBorder
                                        },
                                        onClick = viewModel::toggleFeaturedFavorite,
                                        modifier = Modifier.focusRequester(secondaryActionRequester)
                                    )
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
                        onResumeClick = onResumeWatchItem
                    )
                }
            }

            if (uiState.trendingMovies.isNotEmpty()) {
                item(key = "row_trending_movies") {
                    NovaMediaRow(
                        title = "أفلام رائجة",
                        subtitle = "الأفلام الأكثر مشاهدة هذا الأسبوع",
                        items = uiState.trendingMovies,
                        onItemClick = onMediaSelected
                    )
                }
            }

            if (uiState.popularSeries.isNotEmpty()) {
                item(key = "row_popular_series") {
                    NovaMediaRow(
                        title = "مسلسلات شائعة",
                        subtitle = "أبرز المسلسلات والمواسم الحالية",
                        items = uiState.popularSeries,
                        onItemClick = onMediaSelected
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
                    onItemClick = onMediaSelected
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NovaContinueWatchingRow(
    items: List<WatchProgressItem>,
    onResumeClick: (WatchProgressItem) -> Unit
) {
    val firstItemRequester = remember { FocusRequester() }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 40.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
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
                Card(
                    onClick = { onResumeClick(item) },
                    modifier = Modifier
                        .width(292.dp)
                        .height(172.dp)
                        .then(if (index == 0) Modifier.focusRequester(firstItemRequester) else Modifier),
                    shape = CardDefaults.shape(shape = RoundedCornerShape(14.dp)),
                    scale = CardDefaults.scale(focusedScale = 1.04f),
                    colors = CardDefaults.colors(
                        containerColor = NovaColors.IndigoSurface,
                        focusedContainerColor = NovaColors.IndigoElevated
                    ),
                    border = CardDefaults.border(
                        border = Border(
                            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                            shape = RoundedCornerShape(14.dp)
                        ),
                        focusedBorder = Border(
                            border = BorderStroke(2.5.dp, NovaColors.FocusBorder),
                            shape = RoundedCornerShape(14.dp)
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
                                    .background(NovaColors.IndigoElevated),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = NovaColors.VioletSoft,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            NovaColors.Obsidian.copy(alpha = 0.15f),
                                            NovaColors.Obsidian.copy(alpha = 0.55f),
                                            NovaColors.Obsidian.copy(alpha = 0.96f)
                                        )
                                    )
                                )
                        )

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
                                    .height(4.dp)
                                    .background(NovaColors.IndigoBase, RoundedCornerShape(2.dp))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(item.progressFraction)
                                        .fillMaxHeight()
                                        .background(NovaColors.PurplePrimary, RoundedCornerShape(2.dp))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
