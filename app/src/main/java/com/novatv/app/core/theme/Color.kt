package com.novatv.app.core.theme

import androidx.compose.ui.graphics.Color

/**
 * NOVA TV Premium Glass color tokens.
 * Built around deep obsidian black and midnight indigo atmosphere,
 * layered translucent frosted glass surfaces, fine low-opacity edges,
 * and restrained brand accents (#FF4FA3, #FF82C1, #D946A8, #8952E8).
 */
object NovaColors {
    // Deep Atmospheric Canvas
    val Obsidian = Color(0xFF05050A)
    val MidnightCanvas = Color(0xFF080914)
    val IndigoBase = Color(0xFF0B0D1C)
    val IndigoSurface = Color(0xFF101326)
    val IndigoElevated = Color(0xFF171B34)
    val IndigoBorder = Color(0x24FFFFFF)

    // Translucent Glass Surfaces
    val GlassSurface = Color(0xB80D1021)
    val GlassSurfaceElevated = Color(0xCC161A33)
    val GlassSurfaceSubtle = Color(0x8A0A0C1B)
    val GlassNavRail = Color(0xC7090B17)
    val GlassModal = Color(0xE20C0E1E)
    val GlassFocused = Color(0xE61B203D)

    // Specular Borders & Glass Refraction
    val GlassBorderBright = Color(0x47FFFFFF)
    val GlassBorderSubtle = Color(0x1EFFFFFF)
    val GlassBorderFocus = Color(0xCCF5F4FC)
    val GlassSheenTop = Color(0x1CFFFFFF)
    val GlassSheenBottom = Color(0x0A8952E8)

    // Restrained Brand Accents
    val SignatureRose = Color(0xFFFF4FA3)
    val SignaturePink = Color(0xFFFF82C1)
    val SignatureMagenta = Color(0xFFD946A8)
    val SignatureViolet = Color(0xFF8952E8)

    val PurplePrimary = Color(0xFF8952E8)
    val PurpleDeep = Color(0xFF4A2596)
    val VioletSoft = Color(0xFFA988FF)
    val VioletTint = Color(0xFFE0D6FF)

    // Typography & Contrast
    val TextPrimary = Color(0xFFF6F5FC)
    val TextSecondary = Color(0xFFB4B4CF)
    val TextMuted = Color(0xFF7B7B99)

    // Focus & Scrims
    val FocusBorder = Color(0xCCF6F5FC)
    val FocusRingGlow = Color(0x248952E8)
    val ScrimDark = Color(0xCF05050A)
}
