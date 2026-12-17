package com.novatv.app.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.core.ui.NovaAccentTag
import com.novatv.app.core.ui.NovaCatalogErrorCard
import com.novatv.app.core.ui.NovaMissingCredentialsCard
import com.novatv.app.core.ui.NovaPrimaryButton
import com.novatv.app.core.ui.NovaSecondaryButton
import com.novatv.app.data.model.CastMember
import com.novatv.app.data.model.EpisodeItem
import com.novatv.app.data.model.MediaDetails
import com.novatv.app.data.model.MediaType
import com.novatv.app.data.model.PlayerLaunchRequest
import kotlinx.coroutines.flow.collectLatest
import java.util.Locale

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MediaDetailScreen(
    viewModel: MediaDetailViewModel,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlay: (PlayerLaunchRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playFocusRequester = remember { FocusRequester() }

    LaunchedEffect(viewModel) {
        viewModel.launchEvents.collectLatest { request ->
            onPlay(request)
        }
    }

    LaunchedEffect(uiState.isLoading, uiState.details != null) {
        if (!uiState.isLoading && uiState.details != null) {
            runCatching { playFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NovaColors.Obsidian)
    ) {
        when {
            uiState.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "جاري تحميل التفاصيل...",
                        style = MaterialTheme.typography.titleLarge,
                        color = NovaColors.TextSecondary
                    )
                }
            }
            uiState.missingCredentials -> {
                Box(modifier = Modifier.fillMaxSize().padding(40.dp)) {
                    NovaMissingCredentialsCard(onOpenSettings = onOpenSettings)
                }
            }
            uiState.errorMessage != null -> {
                Box(modifier = Modifier.fillMaxSize().padding(40.dp)) {
                    NovaCatalogErrorCard(
                        message = uiState.errorMessage.orEmpty(),
                        onRetry = viewModel::loadDetails
                    )
                }
            }
            uiState.details != null -> {
                val details = uiState.details!!
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 56.dp),
                    verticalArrangement = Arrangement.spacedBy(28.dp)
                ) {
                    item(key = "detail_hero") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(430.dp)
                        ) {
                            if (details.backdropUrl != null) {
                                AsyncImage(
                                    model = details.backdropUrl,
                                    contentDescription = details.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                NovaColors.Obsidian.copy(alpha = 0.55f),
                                                NovaColors.Obsidian.copy(alpha = 0.85f),
                                                NovaColors.Obsidian
                                            )
                                        )
                                    )
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 40.dp, vertical = 32.dp),
                                horizontalArrangement = Arrangement.spacedBy(32.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                                    border = Border(
                                        border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                                        shape = RoundedCornerShape(16.dp)
                                    ),
                                    modifier = Modifier
                                        .width(200.dp)
                                        .height(300.dp)
                                ) {
                                    if (details.posterUrl != null) {
                                        AsyncImage(
                                            model = details.posterUrl,
                                            contentDescription = details.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Movie,
                                                contentDescription = null,
                                                tint = NovaColors.TextMuted,
                                                modifier = Modifier.size(48.dp)
                                            )
                                        }
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    val ratingText = if (details.voteAverage > 0.0) {
                                        String.format(Locale.US, "★ %.1f", details.voteAverage)
                                    } else {
                                        null
                                    }
                                    val metadataLine = listOfNotNull(
                                        details.mediaType.displayLabel.uppercase(),
                                        details.releaseYear.takeIf { it.isNotBlank() },
                                        details.runtimeLabel.takeIf { it.isNotBlank() },
                                        ratingText
                                    ).joinToString(" · ")

                                    Text(
                                        text = metadataLine,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = NovaColors.VioletSoft
                                    )

                                    Text(
                                        text = details.title,
                                        style = MaterialTheme.typography.displayMedium,
                                        color = NovaColors.TextPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    if (details.genres.isNotEmpty()) {
                                        Text(
                                            text = details.genres.joinToString(" · ") { it.name },
                                            style = MaterialTheme.typography.labelLarge,
                                            color = NovaColors.VioletTint
                                        )
                                    }

                                    Text(
                                        text = details.overview.ifBlank { "لا يتوفر وصف متاح حالياً." },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = NovaColors.TextSecondary,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    Spacer(modifier = Modifier.height(4.dp))

                                    Row(
                                        modifier = Modifier.focusRestorer { playFocusRequester },
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        NovaPrimaryButton(
                                            text = if (uiState.isResolvingPlayback) "جاري البحث عن أفضل مصدر..." else "تشغيل",
                                            leadingIcon = Icons.Rounded.PlayArrow,
                                            onClick = viewModel::playPrimaryTitle,
                                            modifier = Modifier.focusRequester(playFocusRequester)
                                        )
                                        NovaSecondaryButton(
                                            text = if (uiState.isFavorite) "في قائمتي" else "إضافة لقائمتي",
                                            leadingIcon = if (uiState.isFavorite) {
                                                Icons.Rounded.Bookmark
                                            } else {
                                                Icons.Rounded.BookmarkBorder
                                            },
                                            onClick = viewModel::toggleFavorite
                                        )
                                        NovaSecondaryButton(
                                            text = "رجوع",
                                            leadingIcon = Icons.Rounded.ArrowBack,
                                            onClick = onBack
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (details.cast.isNotEmpty()) {
                        item(key = "detail_cast") {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(
                                    text = "طاقم التمثيل",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = NovaColors.TextPrimary,
                                    modifier = Modifier.padding(horizontal = 40.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 40.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    items(details.cast, key = { it.id }) { member ->
                                        CastCard(member = member)
                                    }
                                }
                            }
                        }
                    }

                    if (details.seasons.isNotEmpty()) {
                        item(key = "detail_seasons") {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Text(
                                    text = "المواسم والحلقات",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = NovaColors.TextPrimary,
                                    modifier = Modifier.padding(horizontal = 40.dp)
                                )

                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 40.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(details.seasons, key = { it.seasonNumber }) { season ->
                                        val isSelected =
                                            uiState.selectedSeasonNumber == season.seasonNumber
                                        Button(
                                            onClick = { viewModel.selectSeason(season.seasonNumber) },
                                            modifier = Modifier.height(42.dp),
                                            shape = ButtonDefaults.shape(shape = RoundedCornerShape(10.dp)),
                                            scale = ButtonDefaults.scale(focusedScale = 1.04f),
                                            colors = ButtonDefaults.colors(
                                                containerColor = if (isSelected) NovaColors.PurplePrimary else NovaColors.IndigoSurface,
                                                contentColor = NovaColors.TextPrimary,
                                                focusedContainerColor = NovaColors.VioletSoft,
                                                focusedContentColor = NovaColors.Obsidian
                                            ),
                                            border = ButtonDefaults.border(
                                                border = Border(
                                                    border = BorderStroke(1.dp, NovaColors.IndigoBorder),
                                                    shape = RoundedCornerShape(10.dp)
                                                ),
                                                focusedBorder = Border(
                                                    border = BorderStroke(2.dp, NovaColors.TextPrimary),
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                            )
                                        ) {
                                            Text(
                                                text = season.name,
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (uiState.isLoadingEpisodes) {
                            item(key = "episodes_loading") {
                                Text(
                                    text = "جاري تحميل الحلقات...",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = NovaColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 40.dp)
                                )
                            }
                        } else if (uiState.episodesError != null) {
                            item(key = "episodes_error") {
                                Text(
                                    text = uiState.episodesError.orEmpty(),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = NovaColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 40.dp)
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = uiState.episodes,
                                key = { _, episode -> episode.id }
                            ) { _, episode ->
                                EpisodeRowCard(
                                    episode = episode,
                                    onClick = { viewModel.playEpisode(episode) },
                                    modifier = Modifier.padding(horizontal = 40.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (uiState.isResolvingPlayback) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NovaColors.ScrimDark),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoSurface),
                    border = Border(
                        border = BorderStroke(1.dp, NovaColors.VioletSoft),
                        shape = RoundedCornerShape(18.dp)
                    ),
                    modifier = Modifier.widthIn(min = 420.dp, max = 560.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "محرك التشغيل التلقائي",
                            style = MaterialTheme.typography.labelLarge,
                            color = NovaColors.VioletSoft
                        )
                        Text(
                            text = uiState.resolvingTargetLabel ?: "جاري البحث عن المصادر...",
                            style = MaterialTheme.typography.headlineMedium,
                            color = NovaColors.TextPrimary
                        )
                        Text(
                            text = "جاري فحص الإضافات وXtream وقوائم IPTV لاختيار أعلى جودة متوافقة تلقائياً...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaColors.TextSecondary
                        )
                    }
                }
            }
        }

        uiState.playbackResolutionError?.let { resolutionErr ->
            PlaybackUnavailableOverlay(
                title = uiState.details?.title ?: "تعذر التشغيل",
                message = resolutionErr,
                providerNotices = uiState.providerNotices,
                onOpenSettings = {
                    viewModel.dismissPlaybackError()
                    onOpenSettings()
                },
                onDismiss = viewModel::dismissPlaybackError
            )
        }
    }
}

@Composable
private fun CastCard(member: CastMember) {
    Card(
        onClick = {},
        modifier = Modifier
            .width(156.dp)
            .height(228.dp),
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
                border = BorderStroke(2.dp, NovaColors.FocusBorder),
                shape = RoundedCornerShape(14.dp)
            )
        )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(152.dp)
                    .background(NovaColors.IndigoBase),
                contentAlignment = Alignment.Center
            ) {
                if (member.profileUrl != null) {
                    AsyncImage(
                        model = member.profileUrl,
                        contentDescription = member.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = NovaColors.TextMuted,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = member.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = NovaColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = member.character.ifBlank { "تمثيل" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episode: EpisodeItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = CardDefaults.shape(shape = RoundedCornerShape(14.dp)),
        scale = CardDefaults.scale(focusedScale = 1.015f),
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
                border = BorderStroke(2.dp, NovaColors.FocusBorder),
                shape = RoundedCornerShape(14.dp)
            )
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                colors = SurfaceDefaults.colors(containerColor = NovaColors.IndigoBase),
                modifier = Modifier
                    .width(176.dp)
                    .height(100.dp)
            ) {
                if (episode.stillUrl != null) {
                    AsyncImage(
                        model = episode.stillUrl,
                        contentDescription = episode.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = NovaColors.TextMuted,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val metaParts = listOfNotNull(
                    "الحلقة ${episode.episodeNumber}",
                    episode.runtimeMinutes?.let { "${it} دقيقة" },
                    episode.airDate.takeIf { it.isNotBlank() }
                )
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaColors.VioletSoft
                )
                Text(
                    text = episode.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = NovaColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = episode.overview.ifBlank { "لا يتوفر وصف للحلقة." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            NovaAccentTag(label = "تشغيل")
        }
    }
}

@Composable
private fun PlaybackUnavailableOverlay(
    title: String,
    message: String,
    providerNotices: List<String>,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }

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
            modifier = Modifier.widthIn(min = 480.dp, max = 640.dp)
        ) {
            Column(
                modifier = Modifier.padding(30.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "لا توجد مصادر متوافقة",
                    style = MaterialTheme.typography.labelLarge,
                    color = NovaColors.SignaturePink
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = NovaColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = NovaColors.TextSecondary
                )
                if (providerNotices.isNotEmpty()) {
                    Text(
                        text = providerNotices.first(),
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaColors.TextMuted
                    )
                }
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    NovaPrimaryButton(
                        text = "إعداد المصادر",
                        onClick = onOpenSettings
                    )
                    NovaSecondaryButton(
                        text = "إغلاق",
                        onClick = onDismiss,
                        modifier = Modifier.focusRequester(closeFocus)
                    )
                }
            }
        }
    }
}
