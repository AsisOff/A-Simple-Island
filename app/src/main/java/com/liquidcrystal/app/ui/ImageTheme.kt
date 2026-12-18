package com.liquidcrystal.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import java.io.File
import java.io.InputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Custom-image pipeline: everything is decoded downsampled, the palette is the
 * only thing kept, and the persistent copy is a capped JPEG in filesDir (no
 * original-resolution bitmap is ever retained).
 */
internal const val CUSTOM_BG_FILE = "custom_bg.jpg"

/** Decodes [open] downsampled, then hard-caps the width at [targetWidth]. */
internal fun decodeSampled(open: () -> InputStream?, targetWidth: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { open()?.use { BitmapFactory.decodeStream(it, null, bounds) } }
    val width = bounds.outWidth
    if (width <= 0) return null
    var sample = 1
    while (width / (sample * 2) >= targetWidth) sample *= 2
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    val decoded = runCatching { open()?.use { BitmapFactory.decodeStream(it, null, opts) } }.getOrNull()
        ?: return null
    // inSampleSize only halves, so a 1080px image stays 1080 for a 720px target;
    // scale once more so the retained bitmap never exceeds the target width.
    if (decoded.width <= targetWidth) return decoded
    val height = (decoded.height * targetWidth / decoded.width.toFloat()).roundToInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, height, true)
    if (scaled !== decoded) decoded.recycle()
    return scaled
}

/** Coherent seed colors from an image: primary, secondary, tertiary. */
internal fun extractSeeds(bitmap: Bitmap): IntArray? {
    val palette = runCatching { Palette.from(bitmap).generate() }.getOrNull() ?: return null
    val primary = palette.vibrantSwatch ?: palette.mutedSwatch ?: palette.dominantSwatch ?: return null
    val secondary = palette.mutedSwatch ?: palette.darkMutedSwatch ?: palette.dominantSwatch ?: primary
    val tertiary = palette.lightVibrantSwatch ?: palette.lightMutedSwatch ?: palette.darkVibrantSwatch ?: secondary
    return intArrayOf(primary.rgb, secondary.rgb, tertiary.rgb)
}

/** Copies the selected image (capped) into private storage so access survives. */
internal fun saveImageCopy(context: Context, uri: Uri, targetWidth: Int = 900): String? {
    val bitmap = decodeSampled({ context.contentResolver.openInputStream(uri) }, targetWidth) ?: return null
    val file = File(context.filesDir, CUSTOM_BG_FILE)
    val saved = runCatching {
        file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out) }
    }.getOrDefault(false)
    bitmap.recycle()
    return if (saved) file.absolutePath else null
}

internal fun deleteImageCopy(path: String) {
    if (path.isNotBlank()) runCatching { File(path).delete() }
}

// ---------------------------------------------------------------------------
// Adaptive readability over a custom photo (pure math, JVM-testable)
// ---------------------------------------------------------------------------

/** WCAG contrast ratio between two relative luminances (0..1). */
internal fun contrastRatio(a: Float, b: Float): Float {
    val hi = maxOf(a, b)
    val lo = minOf(a, b)
    return (hi + 0.05f) / (lo + 0.05f)
}

/**
 * Per-band luminance of an ARGB image (row-major pixels) at [percentile], so a
 * bright region inside an otherwise dark band is not averaged away.
 */
internal fun bandLuminance(
    pixels: IntArray,
    width: Int,
    height: Int,
    bands: Int,
    percentile: Float = 0.8f,
): FloatArray {
    if (width <= 0 || height <= 0 || bands <= 0) return FloatArray(bands.coerceAtLeast(0))
    val samples = Array(bands) { ArrayList<Float>() }
    for (y in 0 until height) {
        val band = (y * bands / height).coerceIn(0, bands - 1)
        for (x in 0 until width) samples[band].add(luma(pixels[y * width + x]))
    }
    return FloatArray(bands) { i ->
        val list = samples[i]
        if (list.isEmpty()) 0f else {
            list.sort()
            list[((list.size - 1) * percentile.coerceIn(0f, 1f)).toInt()]
        }
    }
}

/** Image luminance once drawn at [opacity] over [bgLuma] and darkened by a black [darken] overlay. */
internal fun effectiveImageLuma(imageLuma: Float, opacity: Float, darken: Float, bgLuma: Float): Float {
    val o = opacity.coerceIn(0f, 1f)
    return (imageLuma * o + bgLuma * (1f - o)) * (1f - darken.coerceIn(0f, 1f))
}

/**
 * Smallest scrim alpha (0..0.92) that brings text of [textLuma] drawn at
 * [textAlpha] over [bandLuma] up to [targetRatio]. The scrim uses the theme
 * background ([scrimLuma]), so it only shows where the photo falls short.
 */
internal fun requiredScrimAlpha(
    bandLuma: Float,
    textLuma: Float,
    scrimLuma: Float,
    textAlpha: Float = 0.9f,
    targetRatio: Float = 4.5f,
): Float {
    fun ratio(a: Float): Float {
        val backdrop = bandLuma + (scrimLuma - bandLuma) * a
        val text = textAlpha * textLuma + (1f - textAlpha) * backdrop
        return contrastRatio(text, backdrop)
    }
    var a = 0f
    while (a < 0.92f) {
        if (ratio(a) >= targetRatio) return a
        a += 0.02f
    }
    return 0.92f
}

private const val SCRIM_BANDS = 12

private class BackgroundSample(val bitmap: Bitmap, val brightBands: FloatArray, val darkBands: FloatArray)

/**
 * Band luminance from a small pixel grid of [bitmap] (cheap getPixel sampling).
 * Two percentiles per band: bright regions are hostile to light text (dark
 * theme, p80) and dark regions to dark text (light theme, p20).
 */
private fun sampleBands(bitmap: Bitmap, bands: Int): Pair<FloatArray, FloatArray> {
    val columns = 32
    val rows = 96
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return FloatArray(bands) to FloatArray(bands)
    val pixels = IntArray(columns * rows)
    for (ry in 0 until rows) {
        val y = (ry * h / rows).coerceIn(0, h - 1)
        for (rx in 0 until columns) {
            val x = (rx * w / columns).coerceIn(0, w - 1)
            pixels[ry * columns + rx] = bitmap.getPixel(x, y)
        }
    }
    return bandLuminance(pixels, columns, rows, bands, 0.8f) to
        bandLuminance(pixels, columns, rows, bands, 0.2f)
}

/**
 * Optional custom image behind the main application surface. The island is
 * never affected: it keeps its own shape, contrast and hierarchy.
 *
 * The photo stays visible; a per-band scrim of the theme background is applied
 * only where the effective image luminance cannot carry theme text at 4.5:1.
 */
@Composable
fun AppBackgroundImage(appearance: Appearance) {
    if (!appearance.imageAsBackground || appearance.imagePath.isBlank()) return
    val sample by produceState<BackgroundSample?>(initialValue = null, appearance.imagePath, appearance.imageStamp) {
        value = withContext(Dispatchers.IO) {
            // 720px wide RGB_565 (~2.3 MB full screen) keeps the overlay well inside the budget.
            val bmp = decodeSampled({ File(appearance.imagePath).inputStream() }, 720)
                ?: return@withContext null
            val (bright, dark) = sampleBands(bmp, SCRIM_BANDS)
            BackgroundSample(bmp, bright, dark)
        }
    }
    val s = sample ?: return
    val bgLuma = luma(appearance.colorScheme.background.toArgb())
    val textLuma = luma(appearance.colorScheme.onBackground.toArgb())
    // Light text needs the bright bands tamed; dark text the dark ones.
    val bands = if (textLuma > bgLuma) s.brightBands else s.darkBands
    val scrim = remember(bands, appearance.bgOpacity, appearance.bgDarken, bgLuma, textLuma) {
        FloatArray(bands.size) { i ->
            requiredScrimAlpha(
                effectiveImageLuma(bands[i], appearance.bgOpacity, appearance.bgDarken, bgLuma),
                textLuma,
                bgLuma,
            )
        }
    }
    Box(Modifier.fillMaxSize()) {
        Image(
            s.bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = if (appearance.bgFit) ContentScale.Fit else ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = appearance.bgOpacity.coerceIn(0f, 1f) }
                .then(
                    if (appearance.bgBlurDp > 0f && Build.VERSION.SDK_INT >= 31) {
                        Modifier.blur(appearance.bgBlurDp.dp)
                    } else {
                        Modifier
                    },
                ),
        )
        if (appearance.bgDarken > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = appearance.bgDarken.coerceIn(0f, 0.9f))),
            )
        }
        if (scrim.any { it > 0f }) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = scrim.map { appearance.colorScheme.background.copy(alpha = it) },
                        ),
                    ),
            )
        }
    }
}
