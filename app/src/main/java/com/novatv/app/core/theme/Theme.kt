package com.novatv.app.core.theme

import androidx.compose.runtime.Composable
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

private val NovaDarkColorScheme = darkColorScheme(
    primary = NovaColors.SignatureViolet,
    onPrimary = NovaColors.TextPrimary,
    primaryContainer = NovaColors.PurpleDeep,
    onPrimaryContainer = NovaColors.VioletTint,
    secondary = NovaColors.VioletSoft,
    onSecondary = NovaColors.Obsidian,
    secondaryContainer = NovaColors.IndigoElevated,
    onSecondaryContainer = NovaColors.TextPrimary,
    tertiary = NovaColors.SignaturePink,
    onTertiary = NovaColors.Obsidian,
    background = NovaColors.Obsidian,
    onBackground = NovaColors.TextPrimary,
    surface = NovaColors.IndigoSurface,
    onSurface = NovaColors.TextPrimary,
    surfaceVariant = NovaColors.IndigoElevated,
    onSurfaceVariant = NovaColors.TextSecondary,
    border = NovaColors.GlassBorderSubtle,
    borderVariant = NovaColors.GlassBorderBright
)

@Composable
fun NovaTvTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NovaDarkColorScheme,
        typography = NovaTypography,
        content = content
    )
}
