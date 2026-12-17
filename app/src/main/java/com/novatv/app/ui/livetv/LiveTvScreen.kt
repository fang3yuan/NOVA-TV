package com.novatv.app.ui.livetv

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.novatv.app.core.navigation.NovaDestination
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaAccentTag
import com.novatv.app.core.ui.NovaPrimaryButton
import com.novatv.app.core.ui.NovaSecondaryButton
import com.novatv.app.data.model.IptvChannel
import com.novatv.app.data.model.IptvChannelCategory
import com.novatv.app.data.model.IptvOrgCatalog
import com.novatv.app.data.model.IptvOrgPreset
import com.novatv.app.data.model.IptvPlaylistSource
import com.novatv.app.data.model.LiveTvSidebarSection
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.PlayerLaunchRequest
import com.novatv.app.data.model.toQueueItem
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun LiveTvScreen(
    viewModel: LiveTvViewModel,
    initialFocusRequester: FocusRequester,
    shouldRequestInitialFocus: Boolean,
    onNavigateTo: (NovaDestination) -> Unit,
    onPlayChannel: (PlayerLaunchRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val channelListState = rememberLazyListState(initialFirstVisibleItemIndex = uiState.savedScrollIndex)

    LaunchedEffect(shouldRequestInitialFocus) {
        viewModel.refreshConnectivity()
        if (shouldRequestInitialFocus) {
            runCatching { initialFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(channelListState) {
        snapshotFlow { channelListState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { idx ->
                viewModel.saveScrollIndex(idx)
            }
    }

    BackHandler(enabled = uiState.showPlaylistManager) {
        viewModel.closePlaylistManager()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NovaColors.Obsidian)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Left Categories Sidebar
            ChannelCategoriesSidebar(
                uiState = uiState,
                firstFocusRequester = initialFocusRequester,
                onSelectSection = viewModel::selectSidebarSection,
                onSelectCategory = viewModel::selectCategory,
                modifier = Modifier
                    .width(248.dp)
                    .fillMaxHeight()
            )

            // Main Channels Pane
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val activeHeading = uiState.selectedCategory?.label ?: uiState.selectedSidebarSection.label
                        Text(
                            text = "البث المباشر · $activeHeading",
                            style = MaterialTheme.typography.headlineLarge,
                            color = NovaColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val activeChannel = uiState.filteredChannels.firstOrNull {
                            it.channelKey == uiState.currentlyPlayingChannelKey
                        }
                        Text(
                            text = if (activeChannel != null) {
                                "يُعرض الآن: ${activeChannel.name}"
                            } else {
                                "${uiState.filteredChannels.size} قناة ظاهرة · ${uiState.enabledSources.size} مصدر مفعّل"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (activeChannel != null) NovaColors.VioletTint else NovaColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NovaAccentTag(
                            label = if (uiState.isNetworkConnected) "متصل" else "غير متصل",
                            highlighted = uiState.isNetworkConnected
                        )
                        NovaSecondaryButton(
                            text = if (uiState.isRefreshing) "جاري التحديث..." else "تحديث",
                            leadingIcon = Icons.Rounded.Refresh,
                            onClick = viewModel::refreshAllEnabled
                        )
                        NovaPrimaryButton(
                            text = "القوائم",
                            leadingIcon = Icons.Rounded.PlaylistAdd,
                            onClick = viewModel::openPlaylistManager
                        )
                    }
                }

                // Search & Secondary Filter Bar (Language, Country, Source)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                        border = Border(
                            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                            shape = RoundedCornerShape(12.dp)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = NovaColors.VioletSoft,
                                modifier = Modifier.size(18.dp)
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (uiState.searchQuery.isEmpty()) {
                                    Text(
                                        text = "ابحث عن قناة أو دولة أو لغة أو برنامج...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = NovaColors.TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = uiState.searchQuery,
                                    onValueChange = viewModel::onSearchQueryChanged,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = NovaColors.TextPrimary
                                    ),
                                    cursorBrush = SolidColor(NovaColors.VioletSoft),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    NovaSecondaryButton(
                        text = if (uiState.curatedTopAndArabicOnly) "العرض: العربية وأبرز القنوات" else "العرض: جميع القنوات",
                        onClick = viewModel::toggleCuratedTopAndArabicOnly
                    )
                    val displayLang = when (uiState.selectedLanguage) {
                        null -> "الكل"
                        "Arabic" -> "العربية"
                        else -> uiState.selectedLanguage!!
                    }
                    NovaSecondaryButton(
                        text = "اللغة: $displayLang",
                        onClick = viewModel::cycleLanguageFilter
                    )
                    NovaSecondaryButton(
                        text = "الدولة: ${uiState.selectedCountry ?: "الكل"}",
                        onClick = viewModel::cycleCountryFilter
                    )
                    val activeSourceLabel = uiState.enabledSources.firstOrNull {
                        it.sourceId == uiState.selectedSourceId
                    }?.name?.removePrefix("IPTV-org · ") ?: "الكل"
                    NovaSecondaryButton(
                        text = "المصدر: $activeSourceLabel",
                        onClick = viewModel::cycleSourceFilter
                    )
                }

                // Feedback Banners
                uiState.statusMessage?.let { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NovaColors.VioletTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                uiState.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NovaColors.SignaturePink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Channel List or Empty State
                if (uiState.totalEnabledChannels == 0) {
                    EmptyLiveTvCatalogCard(
                        presets = viewModel.presetCatalog(),
                        isRefreshing = uiState.isRefreshing,
                        onEnableStarterPack = viewModel::enableStarterPack,
                        onOpenPlaylistManager = viewModel::openPlaylistManager,
                        onEnablePreset = viewModel::enablePreset,
                        onBackHome = { onNavigateTo(NovaDestination.HOME) }
                    )
                } else if (uiState.filteredChannels.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                        border = Border(
                            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                            shape = RoundedCornerShape(16.dp)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "لا توجد قنوات مطابقة للتصفية الحالية",
                                style = MaterialTheme.typography.titleLarge,
                                color = NovaColors.TextPrimary
                            )
                            Text(
                                text = "جرّب مسح فلاتر اللغة أو الدولة أو البحث، أو اختر قسماً آخر من القائمة الجانبية.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaColors.TextSecondary
                            )
                            NovaPrimaryButton(
                                text = "إعادة ضبط الفلاتر",
                                onClick = viewModel::clearSecondaryFilters
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        state = channelListState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        itemsIndexed(
                            items = uiState.filteredChannels,
                            key = { _, channel -> channel.channelKey }
                        ) { index, channel ->
                            val isPlayingNow = channel.channelKey == uiState.currentlyPlayingChannelKey
                            ChannelListRow(
                                channel = channel,
                                isPlayingNow = isPlayingNow,
                                onPlay = {
                                    viewModel.markChannelPlaying(channel.channelKey)
                                    val queue = uiState.filteredChannels.map { it.toQueueItem() }
                                    val subParts = listOfNotNull(
                                        channel.category.label,
                                        channel.language.takeIf { it != "Unspecified" },
                                        channel.country.takeIf { it != "Global" }
                                    ).joinToString(" · ")
                                    val epg = listOfNotNull(
                                        channel.epgNowTitle?.takeIf { it.isNotBlank() },
                                        channel.epgNowWindow?.takeIf { it.isNotBlank() }
                                    ).joinToString(" · ").takeIf { it.isNotBlank() }

                                    onPlayChannel(
                                        PlayerLaunchRequest(
                                            mediaKey = "live_${channel.channelKey}",
                                            tmdbId = 0,
                                            mediaType = MediaType.SERIES,
                                            title = channel.name,
                                            subtitleLabel = subParts,
                                            posterUrl = channel.logoUrl,
                                            streamUrl = channel.streamUrl,
                                            isLiveStream = true,
                                            liveChannelKey = channel.channelKey,
                                            liveChannels = queue,
                                            initialLiveChannelIndex = index,
                                            epgSummary = epg,
                                            customUserAgent = channel.userAgent
                                        )
                                    )
                                },
                                onToggleFavorite = {
                                    viewModel.toggleChannelFavorite(channel.channelKey)
                                }
                            )
                        }
                    }
                }
            }
        }

        if (uiState.showPlaylistManager) {
            PlaylistManagerOverlay(
                playlists = uiState.playlists,
                presets = viewModel.presetCatalog(),
                isRefreshing = uiState.isRefreshing,
                statusMessage = uiState.statusMessage,
                errorMessage = uiState.errorMessage,
                onAddCustomPlaylist = viewModel::addCustomPlaylist,
                onEnablePreset = viewModel::enablePreset,
                onToggleEnabled = viewModel::togglePlaylistEnabled,
                onRefreshPlaylist = viewModel::refreshPlaylist,
                onRemovePlaylist = viewModel::removePlaylist,
                onClose = viewModel::closePlaylistManager
            )
        }
    }
}

@Composable
private fun ChannelCategoriesSidebar(
    uiState: LiveTvUiState,
    firstFocusRequester: FocusRequester,
    onSelectSection: (LiveTvSidebarSection) -> Unit,
    onSelectCategory: (IptvChannelCategory) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoBase),
        border = Border(
            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
            shape = RoundedCornerShape(18.dp)
        ),
        modifier = modifier
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = "القنوات",
                    style = MaterialTheme.typography.labelLarge,
                    color = NovaColors.VioletSoft,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            item(key = "sec_all") {
                SidebarCategoryItem(
                    label = LiveTvSidebarSection.ALL.label,
                    count = uiState.totalEnabledChannels,
                    selected = uiState.selectedCategory == null && uiState.selectedSidebarSection == LiveTvSidebarSection.ALL,
                    onClick = { onSelectSection(LiveTvSidebarSection.ALL) },
                    modifier = Modifier.focusRequester(firstFocusRequester)
                )
            }

            item(key = "sec_fav") {
                SidebarCategoryItem(
                    label = LiveTvSidebarSection.FAVORITES.label,
                    count = uiState.favoritesCount,
                    selected = uiState.selectedCategory == null && uiState.selectedSidebarSection == LiveTvSidebarSection.FAVORITES,
                    onClick = { onSelectSection(LiveTvSidebarSection.FAVORITES) }
                )
            }

            item(key = "sec_recent") {
                SidebarCategoryItem(
                    label = LiveTvSidebarSection.RECENTLY_WATCHED.label,
                    count = uiState.recentlyWatchedCount,
                    selected = uiState.selectedCategory == null && uiState.selectedSidebarSection == LiveTvSidebarSection.RECENTLY_WATCHED,
                    onClick = { onSelectSection(LiveTvSidebarSection.RECENTLY_WATCHED) }
                )
            }

            item {
                Text(
                    text = "الأقسام",
                    style = MaterialTheme.typography.labelLarge,
                    color = NovaColors.VioletSoft,
                    modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 2.dp)
                )
            }

            items(IptvChannelCategory.entries, key = { it.name }) { category ->
                SidebarCategoryItem(
                    label = category.label,
                    count = uiState.categoryCounts[category] ?: 0,
                    selected = uiState.selectedCategory == category,
                    onClick = { onSelectCategory(category) }
                )
            }
        }
    }
}

@Composable
private fun SidebarCategoryItem(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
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
                border = BorderStroke(2.dp, NovaColors.FocusBorder),
                shape = RoundedCornerShape(12.dp)
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = NovaColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = NovaColors.VioletTint
            )
        }
    }
}

@Composable
private fun ChannelListRow(
    channel: IptvChannel,
    isPlayingNow: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onPlay,
            modifier = Modifier.weight(1f),
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.015f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (isPlayingNow) NovaColors.PurpleDeep else NovaColors.IndigoSurface,
                focusedContainerColor = NovaColors.IndigoElevated
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(
                    border = BorderStroke(
                        1.dp,
                        if (isPlayingNow) NovaColors.VioletSoft else NovaColors.IndigoBorder
                    ),
                    shape = RoundedCornerShape(14.dp)
                ),
                focusedBorder = Border(
                    border = BorderStroke(2.dp, NovaColors.FocusBorder),
                    shape = RoundedCornerShape(14.dp)
                )
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(NovaColors.IndigoBase),
                    contentAlignment = Alignment.Center
                ) {
                    if (!channel.logoUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = channel.logoUrl,
                            contentDescription = channel.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Tv,
                            contentDescription = null,
                            tint = NovaColors.VioletSoft,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = NovaColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isPlayingNow) {
                            NovaAccentTag(label = "يعمل الآن", highlighted = true)
                        }
                    }

                    val meta = listOfNotNull(
                        channel.category.label,
                        when (channel.language) {
                            "Unspecified" -> null
                            "Arabic" -> "العربية"
                            else -> channel.language
                        },
                        channel.country.takeIf { it != "Global" },
                        channel.sourceName.removePrefix("IPTV-org · ")
                    ).joinToString(" · ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NovaColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (!channel.epgNowTitle.isNullOrBlank()) {
                        val epgLine = listOfNotNull(channel.epgNowTitle, channel.epgNowWindow).joinToString(" · ")
                        Text(
                            text = "البرنامج الحالي: $epgLine",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaColors.VioletTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "مشاهدة ${channel.name}",
                    tint = NovaColors.VioletSoft,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Surface(
            onClick = onToggleFavorite,
            shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (channel.isFavorite) NovaColors.PurpleDeep else NovaColors.IndigoSurface,
                focusedContainerColor = NovaColors.PurplePrimary
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(
                    border = BorderStroke(
                        1.dp,
                        if (channel.isFavorite) NovaColors.VioletSoft else NovaColors.IndigoBorder
                    ),
                    shape = RoundedCornerShape(14.dp)
                ),
                focusedBorder = Border(
                    border = BorderStroke(2.dp, NovaColors.FocusBorder),
                    shape = RoundedCornerShape(14.dp)
                )
            ),
            modifier = Modifier.size(width = 56.dp, height = 74.dp)
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (channel.isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = if (channel.isFavorite) "إزالة من المفضلة" else "إضافة للمفضلة",
                    tint = if (channel.isFavorite) NovaColors.TextPrimary else NovaColors.TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyLiveTvCatalogCard(
    presets: List<IptvOrgPreset>,
    isRefreshing: Boolean,
    onEnableStarterPack: () -> Unit,
    onOpenPlaylistManager: () -> Unit,
    onEnablePreset: (IptvOrgPreset) -> Unit,
    onBackHome: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
        border = Border(
            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
            shape = RoundedCornerShape(18.dp)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.LiveTv,
                    contentDescription = null,
                    tint = NovaColors.VioletSoft,
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = "البث التلفزيوني المباشر",
                    style = MaterialTheme.typography.labelLarge,
                    color = NovaColors.VioletSoft
                )
            }

            Text(
                text = "حمّل القنوات العربية والعالمية بنقرة واحدة",
                style = MaterialTheme.typography.headlineMedium,
                color = NovaColors.TextPrimary
            )

            Text(
                text = IptvOrgCatalog.USAGE_DISCLAIMER,
                style = MaterialTheme.typography.bodyMedium,
                color = NovaColors.TextSecondary
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NovaPrimaryButton(
                    text = if (isRefreshing) "جاري التحميل..." else "تحميل الحزمة الأساسية (العربية والرياضة)",
                    leadingIcon = Icons.Rounded.PlayArrow,
                    onClick = onEnableStarterPack
                )
                NovaSecondaryButton(
                    text = "إدارة القوائم ورابط M3U",
                    leadingIcon = Icons.Rounded.PlaylistAdd,
                    onClick = onOpenPlaylistManager
                )
                NovaSecondaryButton(
                    text = "الرئيسية",
                    onClick = onBackHome
                )
            }

            Text(
                text = "تفعيل سريع حسب القسم:",
                style = MaterialTheme.typography.labelLarge,
                color = NovaColors.VioletTint,
                modifier = Modifier.padding(top = 6.dp)
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(presets.take(7), key = { it.sourceId }) { preset ->
                    NovaSecondaryButton(
                        text = preset.categoryHint?.label ?: if (preset.sourceId == IptvOrgCatalog.ARABIC_SOURCE_ID) "القنوات العربية" else preset.name.removePrefix("IPTV-org · "),
                        leadingIcon = Icons.Rounded.Add,
                        onClick = { onEnablePreset(preset) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistManagerOverlay(
    playlists: List<IptvPlaylistSource>,
    presets: List<IptvOrgPreset>,
    isRefreshing: Boolean,
    statusMessage: String?,
    errorMessage: String?,
    onAddCustomPlaylist: (String, String) -> Unit,
    onEnablePreset: (IptvOrgPreset) -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onRefreshPlaylist: (String) -> Unit,
    onRemovePlaylist: (String) -> Unit,
    onClose: () -> Unit
) {
    var customName by remember { mutableStateOf("") }
    var customUrl by remember { mutableStateOf("") }
    val closeRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { closeRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NovaColors.ScrimDark),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoBase),
            border = Border(
                border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                shape = RoundedCornerShape(22.dp)
            ),
            modifier = Modifier
                .widthIn(min = 720.dp, max = 920.dp)
                .fillMaxHeight(0.88f)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "مصادر قوائم القنوات",
                                style = MaterialTheme.typography.headlineLarge,
                                color = NovaColors.TextPrimary
                            )
                            Text(
                                text = "أضف قوائم M3U/M3U8 مخصصة وتحكم في مصادر البث المباشر",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaColors.TextSecondary
                            )
                        }
                        NovaSecondaryButton(
                            text = "إغلاق",
                            leadingIcon = Icons.Rounded.Close,
                            onClick = onClose,
                            modifier = Modifier.focusRequester(closeRequester)
                        )
                    }
                }

                statusMessage?.let { msg ->
                    item {
                        Text(text = msg, style = MaterialTheme.typography.bodyMedium, color = NovaColors.VioletTint)
                    }
                }

                errorMessage?.let { err ->
                    item {
                        Text(text = err, style = MaterialTheme.typography.bodyMedium, color = NovaColors.SignaturePink)
                    }
                }

                // Add Custom Playlist Card
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                        border = Border(
                            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                            shape = RoundedCornerShape(16.dp)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "إضافة قائمة M3U / M3U8 مخصصة",
                                style = MaterialTheme.typography.titleMedium,
                                color = NovaColors.TextPrimary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                NovaTextFieldBox(
                                    value = customName,
                                    onValueChange = { customName = it },
                                    placeholder = "اسم القائمة (اختياري)",
                                    modifier = Modifier.weight(0.38f)
                                )
                                NovaTextFieldBox(
                                    value = customUrl,
                                    onValueChange = { customUrl = it },
                                    placeholder = "https://example.com/playlist.m3u8",
                                    modifier = Modifier.weight(0.62f)
                                )
                            }
                            NovaPrimaryButton(
                                text = if (isRefreshing) "جاري التحميل..." else "إضافة وتحميل القائمة",
                                leadingIcon = Icons.Rounded.Add,
                                onClick = {
                                    onAddCustomPlaylist(customName, customUrl)
                                    customName = ""
                                    customUrl = ""
                                }
                            )
                        }
                    }
                }

                // Active / Configured Playlists
                item {
                    Text(
                        text = "المصادر المضافة (${playlists.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = NovaColors.TextPrimary
                    )
                }

                items(playlists, key = { it.sourceId }) { source ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                        border = Border(
                            border = BorderStroke(
                                1.dp,
                                if (source.isEnabled) NovaColors.VioletSoft else NovaColors.IndigoBorder
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        text = source.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = NovaColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${source.channelCount} قناة · ${source.url}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = NovaColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                NovaAccentTag(
                                    label = if (source.isEnabled) "مفعّل" else "معطّل",
                                    highlighted = source.isEnabled
                                )
                            }

                            source.lastError?.let { err ->
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NovaColors.SignaturePink
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                NovaSecondaryButton(
                                    text = if (source.isEnabled) "تعطيل" else "تفعيل",
                                    onClick = { onToggleEnabled(source.sourceId, !source.isEnabled) }
                                )
                                NovaSecondaryButton(
                                    text = "تحديث",
                                    leadingIcon = Icons.Rounded.Refresh,
                                    onClick = { onRefreshPlaylist(source.sourceId) }
                                )
                                NovaSecondaryButton(
                                    text = if (source.isBuiltInCatalog) "مسح الذاكرة المؤقتة" else "حذف",
                                    leadingIcon = Icons.Rounded.Delete,
                                    onClick = { onRemovePlaylist(source.sourceId) }
                                )
                            }
                        }
                    }
                }

                // Quick Preset Catalog Info
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = IptvOrgCatalog.USAGE_DISCLAIMER,
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.TextMuted
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(presets, key = { "quick_${it.sourceId}" }) { preset ->
                                NovaSecondaryButton(
                                    text = "تحميل ${preset.categoryHint?.label ?: if (preset.sourceId == IptvOrgCatalog.ARABIC_SOURCE_ID) "العربية" else preset.name.removePrefix("IPTV-org · ")}",
                                    onClick = { onEnablePreset(preset) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NovaTextFieldBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoBase),
        border = Border(
            border = BorderStroke(1.dp, NovaColors.IndigoBorder),
            shape = RoundedCornerShape(10.dp)
        ),
        modifier = modifier.height(44.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = NovaColors.TextPrimary
                ),
                cursorBrush = SolidColor(NovaColors.VioletSoft),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
