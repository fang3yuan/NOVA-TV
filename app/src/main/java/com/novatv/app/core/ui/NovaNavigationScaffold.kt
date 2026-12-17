package com.novatv.app.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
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
 * Persistent left TV Navigation Rail built with Material 3 for TV NavigationDrawer.
 * Expands smoothly when focused and restores focus to the active destination.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NovaNavigationScaffold(
    selectedDestination: NovaDestination,
    onDestinationSelected: (NovaDestination) -> Unit,
    railFocusRequesters: Map<NovaDestination, FocusRequester>,
    drawerState: androidx.tv.material3.DrawerState,
    content: @Composable () -> Unit
) {
    NavigationDrawer(
        drawerState = drawerState,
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

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .background(NovaColors.IndigoBase)
            .padding(horizontal = 14.dp, vertical = 28.dp)
            .focusRestorer { activeRequester },
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = if (isExpanded) Alignment.Start else Alignment.CenterHorizontally
    ) {
        NovaBrandMark(
            compact = !isExpanded,
            modifier = Modifier.padding(horizontal = if (isExpanded) 10.dp else 0.dp)
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = if (isExpanded) Alignment.Start else Alignment.CenterHorizontally
        ) {
            NovaDestination.entries.forEach { destination ->
                val itemRequester = railFocusRequesters[destination] ?: FocusRequester()
                val isSelected = destination == selectedDestination

                NavigationDrawerItem(
                    selected = isSelected,
                    onClick = { onDestinationSelected(destination) },
                    modifier = Modifier
                        .then(if (isExpanded) Modifier.width(210.dp) else Modifier.width(56.dp))
                        .focusRequester(itemRequester),
                    shape = NavigationDrawerItemDefaults.shape(shape = RoundedCornerShape(12.dp)),
                    colors = NavigationDrawerItemDefaults.colors(
                        containerColor = NovaColors.IndigoBase,
                        contentColor = NovaColors.TextSecondary,
                        selectedContainerColor = NovaColors.IndigoElevated,
                        selectedContentColor = NovaColors.VioletTint,
                        focusedContainerColor = NovaColors.PurplePrimary,
                        focusedContentColor = NovaColors.TextPrimary,
                        focusedSelectedContainerColor = NovaColors.PurplePrimary,
                        focusedSelectedContentColor = NovaColors.TextPrimary
                    ),
                    border = NavigationDrawerItemDefaults.border(
                        focusedBorder = Border(
                            border = BorderStroke(2.dp, NovaColors.FocusBorder),
                            shape = RoundedCornerShape(12.dp)
                        ),
                        focusedSelectedBorder = Border(
                            border = BorderStroke(2.dp, NovaColors.TextPrimary),
                            shape = RoundedCornerShape(12.dp)
                        )
                    ),
                    leadingContent = {
                        Icon(
                            imageVector = destination.icon,
                            contentDescription = destination.label,
                            modifier = Modifier.size(22.dp)
                        )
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

        Spacer(modifier = Modifier.height(24.dp))
    }
}
