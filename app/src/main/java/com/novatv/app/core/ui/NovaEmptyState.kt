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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.novatv.app.core.theme.NovaColors
import com.novatv.app.data.model.EmptyShelfSlot
import com.novatv.app.data.model.ShelfSection

/**
 * TV-optimized translucent glass empty-state shelf with focus restoration.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NovaEmptyShelfRow(
    section: ShelfSection,
    onSlotSelected: (EmptyShelfSlot) -> Unit,
    onLeftBoundary: (() -> Unit)? = null,
    modifier: Modifier = Modifier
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
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = NovaColors.TextPrimary
                )
                Text(
                    text = section.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaColors.TextSecondary
                )
            }
            Text(
                text = section.stateLabel,
                style = MaterialTheme.typography.labelMedium,
                color = NovaColors.TextMuted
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
                items = section.slots,
                key = { _, slot -> slot.id }
            ) { index, slot ->
                var isFocused by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(16.dp)

                Card(
                    onClick = { onSlotSelected(slot) },
                    modifier = Modifier
                        .width(280.dp)
                        .height(156.dp)
                        .then(if (index == 0) Modifier.focusRequester(firstItemRequester) else Modifier)
                        .focusProperties {
                            if (index == 0 && onLeftBoundary != null) {
                                // Standard directional boundary behavior for left rail access
                            }
                        }
                        .onFocusChanged { isFocused = it.isFocused },
                    shape = CardDefaults.shape(shape = shape),
                    scale = CardDefaults.scale(focusedScale = 1.03f),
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
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(novaGlassSheenBrush(topAlpha = if (isFocused) 0.14f else 0.08f))
                            .padding(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = slot.slotLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isFocused) NovaColors.VioletSoft else NovaColors.TextMuted
                                )
                                if (isFocused) {
                                    Text(
                                        text = "اختر",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = NovaColors.VioletTint
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = slot.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = NovaColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = slot.helperText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NovaColors.TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Translucent glass empty state container for TV destinations.
 */
@Composable
fun NovaScreenEmptyState(
    icon: ImageVector,
    eyebrow: String,
    title: String,
    description: String,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    primaryFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    NovaGlassPanel(
        shape = RoundedCornerShape(22.dp),
        containerColor = NovaColors.GlassSurface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 36.dp, vertical = 34.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(NovaColors.GlassSurfaceElevated)
                    .border(
                        width = 1.dp,
                        brush = novaGlassBorderBrush(focused = false),
                        shape = RoundedCornerShape(16.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = NovaColors.VioletSoft,
                    modifier = Modifier.size(28.dp)
                )
            }

            Text(
                text = eyebrow,
                style = MaterialTheme.typography.labelLarge,
                color = NovaColors.VioletSoft
            )

            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                color = NovaColors.TextPrimary
            )

            Text(
                text = description,
                style = MaterialTheme.typography.bodyLarge,
                color = NovaColors.TextSecondary,
                modifier = Modifier.fillMaxWidth(0.75f)
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NovaPrimaryButton(
                    text = primaryActionLabel,
                    onClick = onPrimaryAction,
                    modifier = if (primaryFocusRequester != null) {
                        Modifier.focusRequester(primaryFocusRequester)
                    } else {
                        Modifier
                    }
                )
                if (secondaryActionLabel != null && onSecondaryAction != null) {
                    NovaSecondaryButton(
                        text = secondaryActionLabel,
                        onClick = onSecondaryAction
                    )
                }
            }
        }
    }
}
