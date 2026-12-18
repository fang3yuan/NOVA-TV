package com.novatv.app.core.ui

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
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
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.data.model.Genre
import com.novatv.app.data.model.MediaItem
import java.util.Locale

@Composable
fun NovaPosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: ((MediaItem) -> Unit)? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)

    Card(
        onClick = onClick,
        modifier = modifier
            .width(172.dp)
            .height(258.dp)
            .shadow(
                elevation = if (isFocused) 18.dp else 8.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.7f),
                spotColor = if (isFocused) NovaColors.SignatureViolet.copy(alpha = 0.25f) else Color.Black
            )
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
            if (item.posterUrl != null) {
                AsyncImage(
                    model = item.posterUrl,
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
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = NovaColors.TextMuted,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            // Soft cinematic vertical scrim + top edge specular sheen
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (isFocused) 0.08f else 0.03f),
                                Color.Transparent,
                                NovaColors.Obsidian.copy(alpha = 0.42f),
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
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = NovaColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val ratingText = if (item.voteAverage > 0.0) {
                    String.format(Locale.US, "★ %.1f", item.voteAverage)
                } else {
                    null
                }
                val metaParts = listOfNotNull(
                    item.mediaType.displayLabel,
                    item.releaseYear.takeIf { it.isNotBlank() },
                    ratingText
                )
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isFocused) NovaColors.VioletTint else NovaColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NovaMediaRow(
    title: String,
    subtitle: String,
    items: List<MediaItem>,
    onItemClick: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    onItemFocused: ((MediaItem) -> Unit)? = null
) {
    val firstItemRequester = remember { FocusRequester() }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 40.dp),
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
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = NovaColors.TextPrimary
                )
                Text(
                    text = subtitle,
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
                NovaPosterCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    onFocused = onItemFocused,
                    modifier = if (index == 0) Modifier.focusRequester(firstItemRequester) else Modifier
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NovaGenreRow(
    title: String,
    genres: List<Genre>,
    onGenreClick: (Genre) -> Unit,
    modifier: Modifier = Modifier
) {
    val firstItemRequester = remember { FocusRequester() }

    Column(
        modifier = modifier.fillMaxWidth(),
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
                    .height(20.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(novaBrandAccentBrush())
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = NovaColors.TextPrimary
            )
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .focusRestorer { firstItemRequester },
            contentPadding = PaddingValues(horizontal = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(
                items = genres,
                key = { _, genre -> genre.id }
            ) { index, genre ->
                val shape = RoundedCornerShape(16.dp)
                Card(
                    onClick = { onGenreClick(genre) },
                    modifier = Modifier
                        .width(198.dp)
                        .height(80.dp)
                        .then(if (index == 0) Modifier.focusRequester(firstItemRequester) else Modifier),
                    shape = CardDefaults.shape(shape = shape),
                    scale = CardDefaults.scale(focusedScale = 1.035f),
                    colors = CardDefaults.colors(
                        containerColor = NovaColors.GlassSurface,
                        focusedContainerColor = NovaColors.GlassFocused
                    ),
                    border = CardDefaults.border(
                        border = Border(
                            border = BorderStroke(1.dp, novaGlassBorderBrush(focused = false)),
                            shape = shape
                        ),
                        focusedBorder = Border(
                            border = BorderStroke(1.5.dp, novaGlassBorderBrush(focused = true)),
                            shape = shape
                        )
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(novaGlassSheenBrush(topAlpha = 0.08f, bottomAlpha = 0.03f))
                            .padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight(0.38f)
                                .clip(RoundedCornerShape(2.dp))
                                .background(novaBrandAccentBrush())
                        )
                        Text(
                            text = genre.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = NovaColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NovaLoadingShelfRow(
    title: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = NovaColors.TextPrimary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            repeat(5) {
                val shape = RoundedCornerShape(16.dp)
                Box(
                    modifier = Modifier
                        .width(172.dp)
                        .height(258.dp)
                        .clip(shape)
                        .background(NovaColors.GlassSurfaceSubtle)
                        .background(novaGlassSheenBrush(topAlpha = 0.06f, bottomAlpha = 0.02f))
                        .border(1.dp, NovaColors.GlassBorderSubtle, shape)
                )
            }
        }
    }
}

@Composable
fun NovaMissingCredentialsCard(
    onOpenSettings: () -> Unit,
    primaryFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    NovaScreenEmptyState(
        icon = Icons.Rounded.Key,
        eyebrow = "تفعيل دليل الأفلام",
        title = "دليل TMDB غير مفعّل حالياً",
        description = "يمكنك إضافة مفتاح TMDB أو تصفح مصادر الإضافات وحساب Xtream والقنوات المباشرة من قسم الإعدادات.",
        primaryActionLabel = "فتح الإعدادات",
        onPrimaryAction = onOpenSettings,
        primaryFocusRequester = primaryFocusRequester,
        modifier = modifier
    )
}

@Composable
fun NovaCatalogErrorCard(
    message: String,
    onRetry: () -> Unit,
    primaryFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    NovaGlassPanel(
        shape = RoundedCornerShape(20.dp),
        containerColor = NovaColors.GlassSurface,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(NovaColors.GlassSurfaceElevated)
                        .border(1.dp, novaGlassBorderBrush(focused = false), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WifiOff,
                        contentDescription = null,
                        tint = NovaColors.VioletSoft,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "تعذر تحميل الدليل",
                        style = MaterialTheme.typography.titleLarge,
                        color = NovaColors.TextPrimary
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NovaColors.TextSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.width(20.dp))
            NovaPrimaryButton(
                text = "إعادة المحاولة",
                leadingIcon = Icons.Rounded.Refresh,
                onClick = onRetry,
                modifier = if (primaryFocusRequester != null) {
                    Modifier.focusRequester(primaryFocusRequester)
                } else {
                    Modifier
                }
            )
        }
    }
}
