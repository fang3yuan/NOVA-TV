package com.novatv.app.ui.movies

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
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
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.novatv.app.core.navigation.NovaDestination
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaAmbientBackdrop
import com.novatv.app.core.ui.NovaCatalogErrorCard
import com.novatv.app.core.ui.NovaGlassCardSurface
import com.novatv.app.core.ui.NovaGlassModalContainer
import com.novatv.app.core.ui.NovaLoadingShelfRow
import com.novatv.app.core.ui.NovaMissingCredentialsCard
import com.novatv.app.core.ui.NovaPosterCard
import com.novatv.app.core.ui.NovaScreenEmptyState
import com.novatv.app.core.ui.NovaSecondaryButton
import com.novatv.app.core.ui.novaGlassBorderBrush
import com.novatv.app.core.ui.novaGlassSheenBrush
import com.novatv.app.data.model.MediaItem
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.PlayerLaunchRequest
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MoviesScreen(
    viewModel: MoviesViewModel,
    initialFocusRequester: FocusRequester,
    shouldRequestInitialFocus: Boolean,
    onNavigateTo: (NovaDestination) -> Unit,
    onMediaSelected: (MediaItem) -> Unit,
    onPlayRequest: ((PlayerLaunchRequest) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var focusedBackdropUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.launchEvents.collectLatest { req ->
            onPlayRequest?.invoke(req)
        }
    }

    LaunchedEffect(shouldRequestInitialFocus) {
        if (shouldRequestInitialFocus) {
            runCatching { initialFocusRequester.requestFocus() }
        }
    }

    val defaultBackdrop = uiState.items.firstOrNull()?.let { it.backdropUrl ?: it.posterUrl }
        ?: uiState.addonItems.firstOrNull()?.let { it.backgroundUrl ?: it.posterUrl }
        ?: uiState.xtreamVodItems.firstOrNull()?.posterUrl
        ?: uiState.xtreamSeriesItems.firstOrNull()?.coverUrl

    Box(modifier = modifier.fillMaxSize()) {
        NovaAmbientBackdrop(
            imageUrl = focusedBackdropUrl ?: defaultBackdrop,
            blurRadius = 30.dp,
            imageAlpha = 0.36f
        )

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 172.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 40.dp, vertical = 30.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(key = "catalog_header", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val heading = when (uiState.sourceMode) {
                        CatalogSourceMode.TMDB ->
                            if (uiState.selectedMediaType == MediaType.MOVIE) "الأفلام" else "المسلسلات"
                        CatalogSourceMode.ADDONS -> "كتالوجات الإضافات"
                        CatalogSourceMode.XTREAM ->
                            if (uiState.xtreamType == XtreamCatalogType.VOD) "أفلام Xtream" else "مسلسلات Xtream"
                    }
                    val sub = when (uiState.sourceMode) {
                        CatalogSourceMode.TMDB ->
                            uiState.selectedGenre?.let { "تصفية حسب: ${it.name}" }
                                ?: "تصفح أحدث الإصدارات والتصنيفات الشائعة"
                        CatalogSourceMode.ADDONS ->
                            "استعراض العناوين المتاحة من الإضافات المفعّلة"
                        CatalogSourceMode.XTREAM ->
                            "أفلام ومسلسلات عند الطلب من خادم Xtream الخاص بك"
                    }
                    Text(
                        text = heading,
                        style = MaterialTheme.typography.displayMedium,
                        color = NovaColors.TextPrimary
                    )
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodyLarge,
                        color = NovaColors.TextSecondary
                    )
                }
            }

            item(key = "catalog_source_switcher", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRestorer { initialFocusRequester },
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CatalogSourceMode.entries.forEachIndexed { index, mode ->
                        val isSelected = uiState.sourceMode == mode
                        FilterChipButton(
                            label = mode.label,
                            selected = isSelected,
                            onClick = { viewModel.selectSourceMode(mode) },
                            modifier = if (index == 0) Modifier.focusRequester(initialFocusRequester) else Modifier
                        )
                    }
                }
            }

            when (uiState.sourceMode) {
                CatalogSourceMode.TMDB -> {
                    item(key = "catalog_type_tabs", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MediaType.entries.forEach { mediaType ->
                                FilterChipButton(
                                    label = if (mediaType == MediaType.MOVIE) "الأفلام الشائعة" else "المسلسلات الشائعة",
                                    selected = uiState.selectedMediaType == mediaType,
                                    onClick = { viewModel.selectMediaType(mediaType) }
                                )
                            }
                        }
                    }

                    if (uiState.genres.isNotEmpty()) {
                        item(key = "catalog_genre_chips", span = { GridItemSpan(maxLineSpan) }) {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item(key = "genre_all") {
                                    FilterChipButton(
                                        label = "جميع التصنيفات",
                                        selected = uiState.selectedGenre == null,
                                        onClick = { viewModel.selectGenre(null) }
                                    )
                                }
                                items(uiState.genres, key = { it.id }) { genre ->
                                    FilterChipButton(
                                        label = genre.name,
                                        selected = uiState.selectedGenre?.id == genre.id,
                                        onClick = { viewModel.selectGenre(genre) }
                                    )
                                }
                            }
                        }
                    }

                    when {
                        uiState.isLoading -> {
                            item(key = "catalog_loading", span = { GridItemSpan(maxLineSpan) }) {
                                NovaLoadingShelfRow(
                                    title = "جاري تحميل الدليل...",
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                        uiState.missingCredentials -> {
                            item(key = "catalog_missing_creds", span = { GridItemSpan(maxLineSpan) }) {
                                NovaMissingCredentialsCard(
                                    onOpenSettings = { onNavigateTo(NovaDestination.SETTINGS) }
                                )
                            }
                        }
                        uiState.errorMessage != null -> {
                            item(key = "catalog_error", span = { GridItemSpan(maxLineSpan) }) {
                                NovaCatalogErrorCard(
                                    message = uiState.errorMessage.orEmpty(),
                                    onRetry = viewModel::retry
                                )
                            }
                        }
                        uiState.items.isEmpty() -> {
                            item(key = "catalog_empty", span = { GridItemSpan(maxLineSpan) }) {
                                NovaScreenEmptyState(
                                    icon = Icons.Rounded.Movie,
                                    eyebrow = "لا توجد نتائج",
                                    title = "لا توجد عناوين مطابقة لهذا التصنيف",
                                    description = "جرّب العودة إلى جميع التصنيفات أو تصفح العروض الشائعة في الرئيسية.",
                                    primaryActionLabel = "إعادة ضبط التصفية",
                                    onPrimaryAction = { viewModel.selectGenre(null) },
                                    secondaryActionLabel = "العودة للرئيسية",
                                    onSecondaryAction = { onNavigateTo(NovaDestination.HOME) }
                                )
                            }
                        }
                        else -> {
                            itemsIndexed(
                                items = uiState.items,
                                key = { _, item -> item.mediaKey }
                            ) { _, item ->
                                NovaPosterCard(
                                    item = item,
                                    onClick = { onMediaSelected(item) },
                                    onFocused = { focusedBackdropUrl = it.backdropUrl ?: it.posterUrl }
                                )
                            }

                            item(key = "catalog_load_more", span = { GridItemSpan(maxLineSpan) }) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp),
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    NovaSecondaryButton(
                                        text = if (uiState.isLoadingMore) "جاري التحميل..." else "تحميل المزيد",
                                        onClick = viewModel::loadNextPage
                                    )
                                }
                            }
                        }
                    }
                }

                CatalogSourceMode.ADDONS -> {
                    if (uiState.addonCatalogTabs.isEmpty()) {
                        item(key = "addons_empty", span = { GridItemSpan(maxLineSpan) }) {
                            NovaScreenEmptyState(
                                icon = Icons.Rounded.Extension,
                                eyebrow = "الإضافات",
                                title = "لا توجد كتالوجات إضافات مفعّلة",
                                description = "أضف إضافات Stremio وفعّلها من الإعدادات > إدارة الإضافات.",
                                primaryActionLabel = "فتح إدارة الإضافات",
                                onPrimaryAction = { onNavigateTo(NovaDestination.SETTINGS) },
                                secondaryActionLabel = "العودة للدليل الرئيسي",
                                onSecondaryAction = { viewModel.selectSourceMode(CatalogSourceMode.TMDB) }
                            )
                        }
                    } else {
                        item(key = "addon_catalog_tabs", span = { GridItemSpan(maxLineSpan) }) {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(uiState.addonCatalogTabs, key = { it.tabKey }) { tab ->
                                    FilterChipButton(
                                        label = "${tab.addonName}: ${tab.catalog.name}",
                                        selected = uiState.selectedAddonTabKey == tab.tabKey,
                                        onClick = { viewModel.selectAddonCatalog(tab) }
                                    )
                                }
                            }
                        }

                        when {
                            uiState.isLoadingAddonCatalog -> {
                                item(key = "addon_loading", span = { GridItemSpan(maxLineSpan) }) {
                                    NovaLoadingShelfRow(title = "جاري تحميل دليل الإضافة...")
                                }
                            }
                            uiState.addonCatalogError != null -> {
                                item(key = "addon_error", span = { GridItemSpan(maxLineSpan) }) {
                                    NovaCatalogErrorCard(
                                        message = uiState.addonCatalogError.orEmpty(),
                                        onRetry = viewModel::retry
                                    )
                                }
                            }
                            uiState.addonItems.isEmpty() -> {
                                item(key = "addon_no_items", span = { GridItemSpan(maxLineSpan) }) {
                                    NovaScreenEmptyState(
                                        icon = Icons.Rounded.Extension,
                                        eyebrow = "كتالوج الإضافة",
                                        title = "هذا القسم لا يحتوي على عناوين حالياً",
                                        description = "اختر قسماً آخر أو تحقق من الإضافة في الإعدادات.",
                                        primaryActionLabel = "إعادة المحاولة",
                                        onPrimaryAction = viewModel::retry
                                    )
                                }
                            }
                            else -> {
                                items(uiState.addonItems, key = { "${it.type}:${it.id}" }) { meta ->
                                    ExternalPosterCard(
                                        title = meta.name,
                                        subtitle = listOfNotNull(
                                            if (meta.type.equals("series", ignoreCase = true)) "مسلسل" else "فيلم",
                                            meta.releaseInfo.takeIf { it.isNotBlank() },
                                            meta.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
                                        ).joinToString(" · "),
                                        posterUrl = meta.posterUrl,
                                        onFocused = { focusedBackdropUrl = meta.backgroundUrl ?: meta.posterUrl },
                                        onClick = {
                                            val tmdbMatch = Regex("""^tmdb:(\d+)$""", RegexOption.IGNORE_CASE).find(meta.id)
                                            if (tmdbMatch != null) {
                                                val numericId = tmdbMatch.groupValues[1].toIntOrNull() ?: 0
                                                onMediaSelected(
                                                    MediaItem(
                                                        id = numericId,
                                                        mediaType = if (meta.type.equals("series", ignoreCase = true)) {
                                                            MediaType.SERIES
                                                        } else {
                                                            MediaType.MOVIE
                                                        },
                                                        title = meta.name,
                                                        overview = meta.description,
                                                        posterUrl = meta.posterUrl,
                                                        backdropUrl = meta.backgroundUrl,
                                                        releaseDate = meta.releaseInfo,
                                                        releaseYear = meta.releaseInfo.take(4),
                                                        voteAverage = meta.rating.toDoubleOrNull() ?: 0.0
                                                    )
                                                )
                                            } else {
                                                viewModel.launchAddonItem(meta)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                CatalogSourceMode.XTREAM -> {
                    if (!uiState.isXtreamAvailable) {
                        item(key = "xtream_unconfigured", span = { GridItemSpan(maxLineSpan) }) {
                            NovaScreenEmptyState(
                                icon = Icons.Rounded.Tv,
                                eyebrow = "حساب XTREAM",
                                title = "حساب Xtream غير مفعّل أو غير مسجل",
                                description = "أدخل بيانات خادم Xtream Codes الخاصة بك في الإعدادات لعرض الأفلام والمسلسلات.",
                                primaryActionLabel = "إعداد Xtream",
                                onPrimaryAction = { onNavigateTo(NovaDestination.SETTINGS) },
                                secondaryActionLabel = "العودة للدليل الرئيسي",
                                onSecondaryAction = { viewModel.selectSourceMode(CatalogSourceMode.TMDB) }
                            )
                        }
                    } else {
                        item(key = "xtream_type_tabs", span = { GridItemSpan(maxLineSpan) }) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                XtreamCatalogType.entries.forEach { xt ->
                                    FilterChipButton(
                                        label = xt.label,
                                        selected = uiState.xtreamType == xt,
                                        onClick = { viewModel.selectXtreamType(xt) }
                                    )
                                }
                            }
                        }

                        if (uiState.xtreamCategories.isNotEmpty()) {
                            item(key = "xtream_cat_chips", span = { GridItemSpan(maxLineSpan) }) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    item(key = "xtream_cat_all") {
                                        FilterChipButton(
                                            label = "جميع التصنيفات",
                                            selected = uiState.selectedXtreamCategoryId == null,
                                            onClick = { viewModel.selectXtreamCategory(null) }
                                        )
                                    }
                                    items(uiState.xtreamCategories, key = { it.categoryId }) { cat ->
                                        FilterChipButton(
                                            label = cat.categoryName,
                                            selected = uiState.selectedXtreamCategoryId == cat.categoryId,
                                            onClick = { viewModel.selectXtreamCategory(cat.categoryId) }
                                        )
                                    }
                                }
                            }
                        }

                        when {
                            uiState.isLoadingXtream -> {
                                item(key = "xtream_loading", span = { GridItemSpan(maxLineSpan) }) {
                                    NovaLoadingShelfRow(title = "جاري تحميل مكتبة Xtream...")
                                }
                            }
                            uiState.xtreamError != null -> {
                                item(key = "xtream_error", span = { GridItemSpan(maxLineSpan) }) {
                                    NovaCatalogErrorCard(
                                        message = uiState.xtreamError.orEmpty(),
                                        onRetry = viewModel::retry
                                    )
                                }
                            }
                            uiState.xtreamType == XtreamCatalogType.VOD -> {
                                if (uiState.xtreamVodItems.isEmpty()) {
                                    item(key = "xtream_vod_empty", span = { GridItemSpan(maxLineSpan) }) {
                                        NovaScreenEmptyState(
                                            icon = Icons.Rounded.Movie,
                                            eyebrow = "أفلام XTREAM",
                                            title = "لا توجد أفلام متاحة",
                                            description = "لم يعثر الخادم على أفلام في هذا التصنيف.",
                                            primaryActionLabel = "جميع التصنيفات",
                                            onPrimaryAction = { viewModel.selectXtreamCategory(null) }
                                        )
                                    }
                                } else {
                                    items(uiState.xtreamVodItems, key = { it.streamId }) { vod ->
                                        ExternalPosterCard(
                                            title = vod.name,
                                            subtitle = "${vod.categoryName} · ${vod.containerExtension.uppercase()}",
                                            posterUrl = vod.posterUrl,
                                            onFocused = { focusedBackdropUrl = vod.posterUrl },
                                            onClick = {
                                                onPlayRequest?.invoke(viewModel.buildPlayerRequestForVod(vod))
                                            }
                                        )
                                    }
                                }
                            }
                            else -> {
                                if (uiState.xtreamSeriesItems.isEmpty()) {
                                    item(key = "xtream_series_empty", span = { GridItemSpan(maxLineSpan) }) {
                                        NovaScreenEmptyState(
                                            icon = Icons.Rounded.Tv,
                                            eyebrow = "مسلسلات XTREAM",
                                            title = "لا توجد مسلسلات متاحة",
                                            description = "لم يعثر الخادم على مسلسلات في هذا التصنيف.",
                                            primaryActionLabel = "جميع التصنيفات",
                                            onPrimaryAction = { viewModel.selectXtreamCategory(null) }
                                        )
                                    }
                                } else {
                                    items(uiState.xtreamSeriesItems, key = { it.seriesId }) { series ->
                                        ExternalPosterCard(
                                            title = series.name,
                                            subtitle = series.categoryName,
                                            posterUrl = series.coverUrl,
                                            onFocused = { focusedBackdropUrl = series.coverUrl },
                                            onClick = { viewModel.openXtreamSeriesEpisodes(series) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (uiState.isResolvingAddonPlayback) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NovaColors.ScrimDark),
                contentAlignment = Alignment.Center
            ) {
                NovaGlassModalContainer(shape = RoundedCornerShape(18.dp)) {
                    Text(
                        text = "جاري البحث تلقائياً عن أفضل مصدر وجودة متوافقة...",
                        style = MaterialTheme.typography.titleMedium,
                        color = NovaColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp)
                    )
                }
            }
        }

        uiState.addonPlaybackError?.let { err ->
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
                        modifier = Modifier.padding(28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "تعذر التشغيل",
                            style = MaterialTheme.typography.labelLarge,
                            color = NovaColors.SignaturePink
                        )
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyLarge,
                            color = NovaColors.TextSecondary
                        )
                        NovaSecondaryButton(
                            text = "إغلاق",
                            onClick = viewModel::dismissAddonPlaybackError
                        )
                    }
                }
            }
        }

        uiState.xtreamSeriesModal?.let { modal ->
            XtreamEpisodesPickerDialog(
                state = modal,
                onDismiss = viewModel::dismissXtreamSeriesModal,
                onSelectEpisode = { episode ->
                    val req = viewModel.buildPlayerRequestForXtreamEpisode(modal.series, episode)
                    viewModel.dismissXtreamSeriesModal()
                    onPlayRequest?.invoke(req)
                }
            )
        }
    }
}

@Composable
private fun ExternalPosterCard(
    title: String,
    subtitle: String,
    posterUrl: String?,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.67f)
            .shadow(
                elevation = if (isFocused) 18.dp else 8.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.7f),
                spotColor = if (isFocused) NovaColors.SignatureViolet.copy(alpha = 0.25f) else Color.Black
            )
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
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
            if (!posterUrl.isNullOrBlank()) {
                AsyncImage(
                    model = posterUrl,
                    contentDescription = title,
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
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = NovaColors.TextMuted,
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
                                Color.White.copy(alpha = if (isFocused) 0.08f else 0.03f),
                                Color.Transparent,
                                NovaColors.Obsidian.copy(alpha = 0.45f),
                                NovaColors.Obsidian.copy(alpha = 0.94f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = NovaColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isFocused) NovaColors.VioletTint else NovaColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun XtreamEpisodesPickerDialog(
    state: XtreamSeriesDialogState,
    onDismiss: () -> Unit,
    onSelectEpisode: (com.novatv.app.data.model.XtreamEpisodeItem) -> Unit
) {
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
            modifier = Modifier.widthIn(min = 520.dp, max = 680.dp)
        ) {
            Column(
                modifier = Modifier.padding(30.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = state.series.name,
                    style = MaterialTheme.typography.headlineMedium,
                    color = NovaColors.TextPrimary
                )
                when {
                    state.isLoading -> {
                        Text(
                            text = "جاري تحميل الحلقات من خادم Xtream...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.VioletSoft
                        )
                    }
                    state.errorMessage != null -> {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.TextSecondary
                        )
                    }
                    state.episodes.isEmpty() -> {
                        Text(
                            text = "لا توجد حلقات متاحة لهذا المسلسل.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.TextSecondary
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.height(260.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(state.episodes, key = { it.id }) { ep ->
                                NovaGlassCardSurface(
                                    onClick = { onSelectEpisode(ep) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "الموسم ${ep.seasonNumber} · الحلقة ${ep.episodeNumber} · ${ep.title}",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = NovaColors.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (ep.durationLabel.isNotBlank()) {
                                                Text(
                                                    text = ep.durationLabel,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = NovaColors.TextSecondary
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "تشغيل",
                                            tint = NovaColors.VioletTint
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                NovaSecondaryButton(
                    text = "إغلاق",
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(closeFocus)
                )
            }
        }
    }
}

@Composable
private fun FilterChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    Button(
        onClick = onClick,
        modifier = modifier.height(42.dp),
        shape = ButtonDefaults.shape(shape = shape),
        scale = ButtonDefaults.scale(focusedScale = 1.03f),
        colors = ButtonDefaults.colors(
            containerColor = if (selected) {
                NovaColors.PurplePrimary.copy(alpha = 0.85f)
            } else {
                NovaColors.GlassSurfaceSubtle
            },
            contentColor = NovaColors.TextPrimary,
            focusedContainerColor = NovaColors.TextPrimary,
            focusedContentColor = NovaColors.Obsidian
        ),
        border = ButtonDefaults.border(
            border = Border(
                border = BorderStroke(1.dp, novaGlassBorderBrush(focused = selected)),
                shape = shape
            ),
            focusedBorder = Border(
                border = BorderStroke(1.5.dp, Color.White),
                shape = shape
            )
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge
        )
    }
}
