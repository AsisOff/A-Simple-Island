package com.liquidcrystal.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Central visual tokens shared by the island and the main app (§8).
 * Geometry, charcoal glass base colors and spacing live here only;
 * per-instance alphas are derived from [com.liquidcrystal.app.data.Prefs] in the surface.
 */
object IslandTokens {
    // Compact capsule (Dynamic Island-like pill)
    val compactHeight = 40.dp
    val compactMinWidth = 132.dp
    val compactArtSize = 28.dp

    // Expanded panel
    val expandedMaxWidth = 360.dp
    val expandedArtSize = 56.dp
    val expandedRadius = 32.dp

    // Carbon glass base (always dark: island sits over any background)
    val glassTop = Color(0xFF34343C)
    val glassMid = Color(0xFF16161B)
    val glassBottom = Color(0xFF060608)

    // App chrome (neutral charcoal, Apple-like)
    val appBackgroundDark = Color(0xFF0A0A0C)
    val appSurfaceDark = Color(0xFF141419)
    val appSurfaceVariantDark = Color(0xFF1E1E26)
    val appOnSurfaceDark = Color(0xFFF5F5F7)
    val appBackgroundLight = Color(0xFFF2F2F5)
    val appSurfaceLight = Color(0xFFFFFFFF)
    val appSurfaceVariantLight = Color(0xFFE4E4E9)
    val appOnSurfaceLight = Color(0xFF101014)
}
