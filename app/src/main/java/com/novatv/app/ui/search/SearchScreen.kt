package com.novatv.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.novatv.app.core.navigation.NovaDestination
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaAmbientBackdrop
import com.novatv.app.core.ui.NovaCatalogErrorCard
import com.novatv.app.core.ui.NovaLoadingShelfRow
import com.novatv.app.core.ui.NovaMissingCredentialsCard
import com.novatv.app.core.ui.NovaPosterCard
import com.novatv.app.core.ui.NovaPrimaryButton
import com.novatv.app.core.ui.NovaScreenEmptyState
import com.novatv.app.core.ui.NovaSecondaryButton
import com.novatv.app.core.ui.novaGlassBorderBrush
import com.novatv.app.core.ui.novaGlassSheenBrush
import com.novatv.app.data.model.MediaItem

@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    initialFocusRequester: FocusRequester,
    shouldRequestInitialFocus: Boolean,
    onNavigateTo: (NovaDestination) -> Unit,
    onMediaSelected: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var inputFocused by remember { mutableStateOf(false) }
    var focusedBackdropUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(shouldRequestInitialFocus) {
        if (shouldRequestInitialFocus) {
            runCatching { initialFocusRequester.requestFocus() }
        }
    }

    val defaultBackdrop = uiState.results.firstOrNull()?.let { it.backdropUrl ?: it.posterUrl }

    Box(modifier = modifier.fillMaxSize()) {
        NovaAmbientBackdrop(
            imageUrl = focusedBackdropUrl ?: defaultBackdrop,
            blurRadius = 30.dp,
            imageAlpha = 0.36f
        )

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 172.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 40.dp, vertical = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item(key = "search_header", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "بحث",
                        style = MaterialTheme.typography.displayMedium,
                        color = NovaColors.TextPrimary
                    )
                    Text(
                        text = "ابحث عن الأفلام والمسلسلات بسهولة",
                        style = MaterialTheme.typography.bodyLarge,
                        color = NovaColors.TextSecondary
                    )
                }
            }

            item(key = "search_input_row", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val inputShape = RoundedCornerShape(16.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .clip(inputShape)
                            .background(if (inputFocused) NovaColors.GlassFocused else NovaColors.GlassSurface)
                            .background(novaGlassSheenBrush(topAlpha = if (inputFocused) 0.14f else 0.08f))
                            .border(
                                width = if (inputFocused) 1.5.dp else 1.dp,
                                brush = novaGlassBorderBrush(focused = inputFocused),
                                shape = inputShape
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = if (inputFocused) NovaColors.VioletSoft else NovaColors.TextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (uiState.query.isEmpty()) {
                                    Text(
                                        text = "اكتب اسم الفيلم أو المسلسل...",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = NovaColors.TextMuted
                                    )
                                }
                                BasicTextField(
                                    value = uiState.query,
                                    onValueChange = viewModel::onQueryChanged,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        color = NovaColors.TextPrimary
                                    ),
                                    cursorBrush = SolidColor(NovaColors.VioletSoft),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { viewModel.submitSearch() }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(initialFocusRequester)
                                        .onFocusChanged { inputFocused = it.isFocused }
                                )
                            }
                        }
                    }

                    NovaPrimaryButton(
                        text = "بحث",
                        leadingIcon = Icons.Rounded.Search,
                        onClick = viewModel::submitSearch
                    )

                    if (uiState.query.isNotEmpty()) {
                        NovaSecondaryButton(
                            text = "مسح",
                            leadingIcon = Icons.Rounded.Close,
                            onClick = viewModel::clearQuery
                        )
                    }
                }
            }

            when {
                uiState.isLoading -> {
                    item(key = "search_loading", span = { GridItemSpan(maxLineSpan) }) {
                        NovaLoadingShelfRow(title = "جاري البحث...")
                    }
                }
                uiState.missingCredentials -> {
                    item(key = "search_missing_creds", span = { GridItemSpan(maxLineSpan) }) {
                        NovaMissingCredentialsCard(
                            onOpenSettings = { onNavigateTo(NovaDestination.SETTINGS) }
                        )
                    }
                }
                uiState.errorMessage != null -> {
                    item(key = "search_error", span = { GridItemSpan(maxLineSpan) }) {
                        NovaCatalogErrorCard(
                            message = uiState.errorMessage.orEmpty(),
                            onRetry = viewModel::submitSearch
                        )
                    }
                }
                !uiState.hasSearched -> {
                    item(key = "search_prompt", span = { GridItemSpan(maxLineSpan) }) {
                        NovaScreenEmptyState(
                            icon = Icons.Rounded.Search,
                            eyebrow = "البحث جاهز",
                            title = "أدخل اسم فيلم أو مسلسل",
                            description = "استخدم جهاز التحكم للبحث عن الأفلام والمسلسلات وتفاصيل المواسم وطاقم العمل.",
                            primaryActionLabel = "تصفح الأفلام",
                            onPrimaryAction = { onNavigateTo(NovaDestination.MOVIES) },
                            secondaryActionLabel = "العودة للرئيسية",
                            onSecondaryAction = { onNavigateTo(NovaDestination.HOME) }
                        )
                    }
                }
                uiState.results.isEmpty() -> {
                    item(key = "search_empty", span = { GridItemSpan(maxLineSpan) }) {
                        NovaScreenEmptyState(
                            icon = Icons.Rounded.Search,
                            eyebrow = "لا توجد نتائج",
                            title = "لم يتم العثور على نتائج لـ \"${uiState.query.trim()}\"",
                            description = "تأكد من كتابة الاسم أو جرّب كلمة أقصر.",
                            primaryActionLabel = "مسح البحث",
                            onPrimaryAction = viewModel::clearQuery,
                            secondaryActionLabel = "تصفح الشائع",
                            onSecondaryAction = { onNavigateTo(NovaDestination.MOVIES) }
                        )
                    }
                }
                else -> {
                    items(
                        items = uiState.results,
                        key = { it.mediaKey }
                    ) { item ->
                        NovaPosterCard(
                            item = item,
                            onClick = { onMediaSelected(item) },
                            onFocused = { focusedBackdropUrl = it.backdropUrl ?: it.posterUrl }
                        )
                    }
                }
            }
        }
    }
}
