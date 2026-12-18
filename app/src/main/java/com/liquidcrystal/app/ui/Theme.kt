package com.liquidcrystal.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CrystalCyan = Color(0xFF22D3EE)
val CrystalBlue = Color(0xFF3B82F6)
val CrystalViolet = Color(0xFF8B5CF6)
val CrystalMagenta = Color(0xFFD946EF)
val CrystalPink = Color(0xFFF472B6)

/**
 * One theme for the whole process: the scheme, typography and accent come from
 * [Appearance], resolved once from [com.liquidcrystal.app.data.Prefs], so the
 * main interface and the floating island can never disagree.
 */
@Composable
fun LiquidTheme(
    appearance: Appearance,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = appearance.colorScheme,
        typography = appearance.typography,
        content = content,
    )
}
