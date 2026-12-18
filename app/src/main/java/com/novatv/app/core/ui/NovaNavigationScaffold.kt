package com.novatv.app.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.DrawerState
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.NavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.NavigationDrawerItemDefaults
import androidx.tv.material3.NavigationDrawerScope
import androidx.tv.material3.Text
import com.novatv.app.core.navigation.NovaDestination
import com.novatv.app.core.theme.NovaColors

/**
 * Lightweight, floating translucent glass TV navigation scaffold.
 * Collapses into a sleek floating glass icon rail when browsing content so artwork
 * takes center stage, and expands into a frosted glass drawer on D-pad focus / Back.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NovaNavigationScaffold(
    selectedDestination: NovaDestination,
    onDestinationSelected: (NovaDestination) -> Unit,
    railFocusRequesters: Map<NovaDestination, FocusRequester>,
    drawerState: DrawerState,
    content: @Composable () -> Unit
) {
    NavigationDrawer(
        drawerState = drawerState,
        scrimColor = NovaColors.ScrimDark,
        drawerContent = { drawerValue ->
            val isExpanded = drawerValue == DrawerValue.Open
            NovaDrawerContent(
                isExpanded = isExpanded,
                selectedDestination = selectedDestination,
                onDestinationSelected = onDestinationSelected,
                railFocusRequesters = railFocusRequesters
            )
        },
        content = content
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NavigationDrawerScope.NovaDrawerContent(
    isExpanded: Boolean,
    selectedDestination: NovaDestination,
    onDestinationSelected: (NovaDestination) -> Unit,
    railFocusRequesters: Map<NovaDestination, FocusRequester>
) {
    val activeRequester = railFocusRequesters[selectedDestination] ?: FocusRequester.Default
    val panelShape = RoundedCornerShape(if (isExpanded) 24.dp else 22.dp)
    val panelColor = if (isExpanded) NovaColors.GlassModal else NovaColors.GlassNavRail

    Box(
        modifier = Modifier
            .fillMaxHeight()
            .padding(
                start = 14.dp,
                end = if (isExpanded) 10.dp else 6.dp,
                top = 22.dp,
                bottom = 22.dp
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .shadow(
                    elevation = if (isExpanded) 24.dp else 10.dp,
                    shape = panelShape,
                    ambientColor = Color.Black.copy(alpha = 0.7f),
                    spotColor = NovaColors.SignatureViolet.copy(alpha = 0.14f)
                )
                .clip(panelShape)
                .background(panelColor)
                .background(novaGlassSheenBrush(topAlpha = 0.10f, bottomAlpha = 0.03f))
                .border(
                    width = 1.dp,
                    brush = novaGlassBorderBrush(focused = false),
                    shape = panelShape
                )
                .padding(horizontal = if (isExpanded) 14.dp else 8.dp, vertical = 22.dp)
                .focusRestorer { activeRequester },
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = if (isExpanded) Alignment.Start else Alignment.CenterHorizontally
        ) {
            NovaBrandMark(
                compact = !isExpanded,
                modifier = Modifier.padding(horizontal = if (isExpanded) 8.dp else 0.dp)
            )

            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = if (isExpanded) Alignment.Start else Alignment.CenterHorizontally
            ) {
                NovaDestination.entries.forEach { destination ->
                    val itemRequester = railFocusRequesters[destination] ?: FocusRequester()
                    val isSelected = destination == selectedDestination
                    val itemShape = RoundedCornerShape(14.dp)

                    NavigationDrawerItem(
                        selected = isSelected,
                        onClick = { onDestinationSelected(destination) },
                        modifier = Modifier
                            .then(if (isExpanded) Modifier.width(204.dp) else Modifier.width(48.dp))
                            .focusRequester(itemRequester),
                        shape = NavigationDrawerItemDefaults.shape(shape = itemShape),
                        colors = NavigationDrawerItemDefaults.colors(
                            containerColor = Color.Transparent,
                            contentColor = NovaColors.TextSecondary,
                            selectedContainerColor = NovaColors.GlassSurfaceElevated,
                            selectedContentColor = NovaColors.TextPrimary,
                            focusedContainerColor = NovaColors.TextPrimary,
                            focusedContentColor = NovaColors.Obsidian,
                            focusedSelectedContainerColor = NovaColors.TextPrimary,
                            focusedSelectedContentColor = NovaColors.Obsidian
                        ),
                        border = NavigationDrawerItemDefaults.border(
                            selectedBorder = Border(
                                border = BorderStroke(1.dp, novaGlassBorderBrush(focused = false)),
                                shape = itemShape
                            ),
                            focusedBorder = Border(
                                border = BorderStroke(1.5.dp, Color.White),
                                shape = itemShape
                            ),
                            focusedSelectedBorder = Border(
                                border = BorderStroke(1.5.dp, Color.White),
                                shape = itemShape
                            )
                        ),
                        leadingContent = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(16.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(novaBrandAccentBrush())
                                    )
                                }
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = destination.label,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    ) {
                        if (isExpanded) {
                            Text(
                                text = destination.label,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
