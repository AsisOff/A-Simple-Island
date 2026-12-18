package com.liquidcrystal.app.ui

import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.liquidcrystal.app.R
import com.liquidcrystal.app.data.ColorSource
import com.liquidcrystal.app.data.Prefs
import com.liquidcrystal.app.data.TypographySource
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Effective appearance shared by MainActivity and the island service: one
 * resolution of background mode, color source and typography source.
 */
@Immutable
data class Appearance(
    val accent: Color,
    val colorScheme: ColorScheme,
    val typography: Typography,
    val systemColorsAvailable: Boolean,
    val wallpaperSeeds: IntArray?,
    /** Path of the selected custom image, "" = none. */
    val imagePath: String,
    /** Changes when the image file is replaced at the same path. */
    val imageStamp: Long,
    val imageAsBackground: Boolean,
    val bgOpacity: Float,
    val bgDarken: Float,
    val bgBlurDp: Float,
    val bgFit: Boolean,
)

// ---------------------------------------------------------------------------
// Pure color math (JVM-testable, no Android dependencies)
// ---------------------------------------------------------------------------

internal fun channel(c: Int, shift: Int): Int = (c shr shift) and 0xFF

/** Linear ARGB blend; t=0 -> from, t=1 -> to. */
internal fun blendArgb(from: Int, to: Int, t: Float): Int {
    val f = t.coerceIn(0f, 1f)
    fun part(shift: Int): Int {
        val a = channel(from, shift)
        val b = channel(to, shift)
        return (a + (b - a) * f).roundToInt() shl shift
    }
    return (0xFF shl 24) or part(16) or part(8) or part(0)
}

/** Perceived brightness 0..1 (Rec. 709 weights). */
internal fun luma(c: Int): Float =
    (0.2126f * channel(c, 16) + 0.7152f * channel(c, 8) + 0.0722f * channel(c, 0)) / 255f

/**
 * Keeps an accent usable on the chosen background: dark accents are lifted on
 * dark surfaces and bright accents are deepened on light surfaces.
 */
internal fun readableAccent(accent: Int, dark: Boolean): Int {
    var c = accent
    if (dark) {
        var i = 0
        while (luma(c) < 0.45f && i++ < 12) c = blendArgb(c, 0xFFFFFFFF.toInt(), 0.12f)
    } else {
        var i = 0
        while (luma(c) > 0.55f && i++ < 12) c = blendArgb(c, 0xFF000000.toInt(), 0.12f)
    }
    return c
}

internal data class CrystalScheme(
    val primary: Int,
    val secondary: Int,
    val tertiary: Int,
    val background: Int,
    val surface: Int,
    val surfaceVariant: Int,
    val onBackground: Int,
    val onSurface: Int,
    val onPrimary: Int,
)

/**
 * Foreground for a filled accent surface: whichever of near-black/near-white
 * gives the higher WCAG contrast ratio.
 */
internal fun onColor(background: Int): Int {
    val l = luma(background)
    val black = (l + 0.05f) / 0.05f
    val white = 1.05f / (l + 0.05f)
    return if (black >= white) 0xFF0A0A0C.toInt() else 0xFFFFFFFF.toInt()
}

/**
 * Builds a coherent scheme from up to three seed colors. Surfaces are the
 * neutral base slightly tinted by the seed; the accent stays the readable
 * primary. Pure black keeps the background at exact #000000 (AMOLED).
 */
internal fun crystalScheme(
    seeds: IntArray?,
    fallbackAccent: Int,
    dark: Boolean,
    pureBlack: Boolean,
): CrystalScheme {
    val seed = seeds?.getOrNull(0) ?: fallbackAccent
    val primary = readableAccent(seed, dark)
    val secondary = seeds?.getOrNull(1) ?: if (dark) 0xFF8E8E96.toInt() else 0xFF6B6B74.toInt()
    val tertiary = seeds?.getOrNull(2) ?: if (dark) 0xFF5C5C66.toInt() else 0xFF9A9AA3.toInt()
    val onPrimary = onColor(primary)

    if (dark) {
        val baseSurface = if (pureBlack) 0xFF050505.toInt() else 0xFF141419.toInt()
        val baseVariant = if (pureBlack) 0xFF0C0C0C.toInt() else 0xFF1E1E26.toInt()
        return CrystalScheme(
            primary = primary,
            secondary = secondary,
            tertiary = tertiary,
            background = if (pureBlack) 0xFF000000.toInt() else 0xFF0A0A0C.toInt(),
            surface = blendArgb(baseSurface, primary, 0.04f),
            surfaceVariant = blendArgb(baseVariant, primary, 0.06f),
            onBackground = 0xFFF5F5F7.toInt(),
            onSurface = 0xFFF5F5F7.toInt(),
            onPrimary = onPrimary,
        )
    }
    return CrystalScheme(
        primary = primary,
        secondary = secondary,
        tertiary = tertiary,
        background = 0xFFF2F2F5.toInt(),
        surface = blendArgb(0xFFFFFFFF.toInt(), primary, 0.03f),
        surfaceVariant = blendArgb(0xFFE4E4E9.toInt(), primary, 0.05f),
        onBackground = 0xFF101014.toInt(),
        onSurface = 0xFF101014.toInt(),
        onPrimary = onPrimary,
    )
}

// ---------------------------------------------------------------------------
// Platform palette sources
// ---------------------------------------------------------------------------

internal fun systemColorsAvailable(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 31 &&
        context.resources.getIdentifier("system_accent1_500", "color", "android") != 0

@Suppress("NewApi")
internal fun systemSeeds(context: Context): IntArray? {
    if (!systemColorsAvailable(context)) return null
    return intArrayOf(
        context.getColor(android.R.color.system_accent1_500),
        context.getColor(android.R.color.system_accent2_500),
        context.getColor(android.R.color.system_accent3_500),
    )
}

/** In-memory wallpaper palette cache (no bitmap is retained). */
internal object WallpaperCache {
    var seeds: IntArray? = null
    var tick: Int = -1
}

/** Must run off the main thread: may cross a binder into the wallpaper service. */
internal fun readWallpaperSeeds(context: Context): IntArray? {
    if (Build.VERSION.SDK_INT < 27) return null
    return runCatching {
        val wc = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            ?: return@runCatching null
        val primary = wc.primaryColor.toArgb()
        intArrayOf(
            primary,
            wc.secondaryColor?.toArgb() ?: primary,
            wc.tertiaryColor?.toArgb() ?: primary,
        )
    }.getOrNull()
}

// ---------------------------------------------------------------------------
// Composable resolution
// ---------------------------------------------------------------------------

/**
 * The app's own typeface (SIL OFL, license in assets/licenses). "Sistema"
 * deliberately uses the platform family so OEM font configuration is
 * inherited wherever the platform exposes it.
 */
private val AppFontFamily = FontFamily(
    Font(R.font.gabarito_regular, FontWeight.Normal),
    Font(R.font.gabarito_medium, FontWeight.Medium),
    Font(R.font.gabarito_semibold, FontWeight.SemiBold),
    Font(R.font.gabarito_bold, FontWeight.Bold),
)

private fun Typography.withFamily(family: FontFamily): Typography = copy(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

private fun typographyFor(source: TypographySource): Typography {
    val family = if (source == TypographySource.APP) AppFontFamily else FontFamily.Default
    return Typography().withFamily(family)
}

@Composable
fun rememberAppearance(prefs: Prefs): Appearance {
    prefs.changeTick.value
    val context = LocalContext.current
    val mode = prefs.backgroundMode
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        com.liquidcrystal.app.data.BackgroundMode.LIGHT -> false
        com.liquidcrystal.app.data.BackgroundMode.DARK,
        com.liquidcrystal.app.data.BackgroundMode.PURE_BLACK -> true
        com.liquidcrystal.app.data.BackgroundMode.SYSTEM -> systemDark
    }
    val pureBlack = mode == com.liquidcrystal.app.data.BackgroundMode.PURE_BLACK
    val source = prefs.colorSource
    val accentPref = prefs.accentColor
    val systemAvailable = remember(context) { systemColorsAvailable(context) }
    val wallTick = prefs.wallpaperTick.intValue

    // Wallpaper palette: read off the main thread, cached until the wallpaper changes.
    val wallpaperSeeds by produceState<IntArray?>(
        initialValue = WallpaperCache.seeds,
        wallTick,
        source,
    ) {
        if (source != ColorSource.WALLPAPER) return@produceState
        if (WallpaperCache.tick == wallTick && WallpaperCache.seeds != null) {
            value = WallpaperCache.seeds
            return@produceState
        }
        val read = withContext(Dispatchers.IO) { readWallpaperSeeds(context) }
        WallpaperCache.seeds = read
        WallpaperCache.tick = wallTick
        value = read
    }

    val seeds = when (source) {
        ColorSource.SYSTEM -> remember(systemAvailable) { if (systemAvailable) systemSeeds(context) else null }
        ColorSource.WALLPAPER -> wallpaperSeeds
        ColorSource.IMAGE -> prefs.imagePalette
        ColorSource.APP -> null
    }
    val scheme = remember(seeds, accentPref, dark, pureBlack) {
        crystalScheme(seeds, accentPref, dark, pureBlack)
    }

    val spec = tween<androidx.compose.ui.graphics.Color>(260, easing = androidx.compose.animation.core.FastOutSlowInEasing)
    val primary by animateColorAsState(Color(scheme.primary), spec, label = "primary")
    val secondary by animateColorAsState(Color(scheme.secondary), spec, label = "secondary")
    val tertiary by animateColorAsState(Color(scheme.tertiary), spec, label = "tertiary")
    val background by animateColorAsState(Color(scheme.background), spec, label = "background")
    val surface by animateColorAsState(Color(scheme.surface), spec, label = "surface")
    val surfaceVariant by animateColorAsState(Color(scheme.surfaceVariant), spec, label = "surfaceVariant")
    val onPrimary by animateColorAsState(Color(scheme.onPrimary), spec, label = "onPrimary")
    val onBackground by animateColorAsState(Color(scheme.onBackground), spec, label = "onBackground")
    val onSurface by animateColorAsState(Color(scheme.onSurface), spec, label = "onSurface")
    val onSurfaceVariant by animateColorAsState(
        Color(scheme.onSurface).copy(alpha = if (prefs.customImageAsBackground) 0.9f else 0.72f),
        spec, label = "onSurfaceVariant",
    )
    val outline by animateColorAsState(Color(scheme.onSurface).copy(alpha = 0.35f), spec, label = "outline")

    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colorScheme = base.copy(
        primary = primary,
        secondary = secondary,
        tertiary = tertiary,
        background = background,
        surface = surface,
        surfaceVariant = surfaceVariant,
        onPrimary = onPrimary,
        onBackground = onBackground,
        onSurface = onSurface,
        onSurfaceVariant = onSurfaceVariant,
        outline = outline,
    )

    return Appearance(
        accent = primary,
        colorScheme = colorScheme,
        typography = remember(prefs.typographySource) { typographyFor(prefs.typographySource) },
        systemColorsAvailable = systemAvailable,
        wallpaperSeeds = wallpaperSeeds,
        imagePath = prefs.customImage,
        imageStamp = prefs.customImageStamp,
        imageAsBackground = prefs.customImageAsBackground,
        bgOpacity = prefs.customBgOpacity,
        bgDarken = prefs.customBgDarken,
        bgBlurDp = prefs.customBgBlur,
        bgFit = prefs.customBgFit,
    )
}
