package com.novatv.app.ui.mylist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.novatv.app.core.navigation.NovaDestination
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaAccentTag
import com.novatv.app.core.ui.NovaAmbientBackdrop
import com.novatv.app.core.ui.NovaMediaRow
import com.novatv.app.core.ui.NovaScreenEmptyState
import com.novatv.app.data.model.MediaItem

@Composable
fun MyListScreen(
    viewModel: MyListViewModel,
    initialFocusRequester: FocusRequester,
    shouldRequestInitialFocus: Boolean,
    onNavigateTo: (NovaDestination) -> Unit,
    onMediaSelected: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var focusedBackdropUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(shouldRequestInitialFocus) {
        if (shouldRequestInitialFocus) {
            runCatching { initialFocusRequester.requestFocus() }
        }
    }

    val defaultBackdrop = uiState.favorites.firstOrNull()?.let { it.backdropUrl ?: it.posterUrl }
        ?: uiState.recentlyViewed.firstOrNull()?.let { it.backdropUrl ?: it.posterUrl }

    Box(modifier = modifier.fillMaxSize()) {
        NovaAmbientBackdrop(
            imageUrl = focusedBackdropUrl ?: defaultBackdrop,
            blurRadius = 30.dp,
            imageAlpha = 0.38f
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 32.dp, bottom = 52.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            item(key = "mylist_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 40.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "قائمتي",
                            style = MaterialTheme.typography.displayMedium,
                            color = NovaColors.TextPrimary
                        )
                        Text(
                            text = "المفضلة والأفلام والمسلسلات التي شاهدتها مؤخراً",
                            style = MaterialTheme.typography.bodyLarge,
                            color = NovaColors.TextSecondary
                        )
                    }
                    NovaAccentTag(label = "${uiState.favorites.size} مفضلة")
                }
            }

            if (uiState.favorites.isEmpty() && uiState.recentlyViewed.isEmpty()) {
                item(key = "mylist_empty_state") {
                    NovaScreenEmptyState(
                        icon = Icons.Rounded.BookmarkBorder,
                        eyebrow = "قائمة المشاهدة فارغة",
                        title = "لا توجد عناصر محفوظة بعد",
                        description = "احفظ الأفلام والمسلسلات من الرئيسية أو البحث أو صفحة التفاصيل لتجدها هنا بسرعة.",
                        primaryActionLabel = "استكشاف الرئيسية",
                        onPrimaryAction = { onNavigateTo(NovaDestination.HOME) },
                        secondaryActionLabel = "تصفح الأفلام",
                        onSecondaryAction = { onNavigateTo(NovaDestination.MOVIES) },
                        primaryFocusRequester = initialFocusRequester,
                        modifier = Modifier.padding(horizontal = 40.dp)
                    )
                }
            } else {
                if (uiState.favorites.isNotEmpty()) {
                    item(key = "mylist_favorites") {
                        NovaMediaRow(
                            title = "المفضلة",
                            subtitle = "الأفلام والمسلسلات المحفوظة",
                            items = uiState.favorites,
                            onItemClick = onMediaSelected,
                            onItemFocused = { focusedBackdropUrl = it.backdropUrl ?: it.posterUrl }
                        )
                    }
                }

                if (uiState.recentlyViewed.isNotEmpty()) {
                    item(key = "mylist_recent") {
                        NovaMediaRow(
                            title = "شُوهد مؤخراً",
                            subtitle = "عناوين فتحتها مؤخراً",
                            items = uiState.recentlyViewed,
                            onItemClick = onMediaSelected,
                            onItemFocused = { focusedBackdropUrl = it.backdropUrl ?: it.posterUrl }
                        )
                    }
                }
            }
        }
    }
}
