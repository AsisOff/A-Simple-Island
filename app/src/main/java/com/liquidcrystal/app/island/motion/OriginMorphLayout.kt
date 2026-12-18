package com.liquidcrystal.app.island.motion

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Visual style snapshot; shader-safe values are rebuilt only when these change. */
@Immutable
data class GlassStyle(
    val accent: Int,
    val transparency: Float,
    val intensity: Float,
    val reflection: Float,
    val edge: Float,
    val expandedRadiusPx: Float,
    val sheenCompactPx: Float,
    val sheenExpandedPx: Float,
    val washHeightPx: Float,
    val strokePx: Float,
    val cameraMode: Boolean = false,
)

/** Flat surface used when intensity is 0: the crystal gradient is fully off. */
private const val FLAT_GLASS = 0xFF17171D.toInt()

/** Linear ARGB blend; 0 = [from], 1 = [to]. Kept pure for the JVM test. */
internal fun mixGlassColor(from: Int, to: Int, t: Float): Int {
    val f = t.coerceIn(0f, 1f)
    fun part(shift: Int): Int {
        val a = (from shr shift) and 0xFF
        val b = (to shr shift) and 0xFF
        return (a + ((b - a) * f).toInt()) shl shift
    }
    return (0xFF000000.toInt()) or part(16) or part(8) or part(0)
}

/**
 * Perceptual crystal intensity: the glass range is ~40 levels, so a linear
 * slider moves 1-2 RGB units in its first 10% and reads as dead. sqrt lifts
 * the low end (5% already visible, 10% clearly stronger) while keeping
 * 0 = flat and 1 = full range.
 */
internal fun crystalCurve(t: Float): Float = sqrt(t.coerceIn(0f, 1f))

/**
 * One continuous capsule<->panel object.
 *
 * Width, height and corner radius are derived from the controller channels.
 * The two content layers are measured independently (compact at its natural
 * size, expanded at the fixed panel width) and placed with uniform scale;
 * the same glass surface is drawn for both. During the morph only sizes and
 * layers change — children are not re-measured unless their content changes.
 */
@Composable
fun OriginMorphLayout(
    controller: OriginMotionController,
    style: GlassStyle,
    expandedWidth: Dp,
    maxExpandedHeightPx: Int,
    compactContent: @Composable () -> Unit,
    expandedContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val painter = remember(style) { GlassPainter(style) }
    // Compact capsule height sets the pill radius; updated only when the
    // compact content resizes (track/scale change), never per frame.
    val compactHeight = remember { mutableFloatStateOf(0f) }

    val glassModifier = modifier.drawWithContent {
        val w = size.width
        val h = size.height
        if (w < 1f || h < 1f) return@drawWithContent
        val e = controller.expansion.coerceIn(0f, 1f)
        val compactRadius = (compactHeight.floatValue / 2f).coerceAtLeast(1f)
        val radius = (compactRadius + (style.expandedRadiusPx - compactRadius) * e) *
            controller.appear * (1f + controller.pulse)
        val clamped = radius.coerceIn(0f, min(w, h) / 2f)
        val native = drawContext.canvas.nativeCanvas
        painter.drawBody(native, w, h, clamped, e, controller.alpha)
        native.save()
        native.clipPath(painter.path)
        drawContent()
        native.restore()
        painter.drawRim(native, w, h, clamped, controller.alpha)
    }

    Layout(
        content = {
            compactContent()
            expandedContent()
        },
        modifier = glassModifier,
    ) { measurables, _ ->
        val alpha = controller.alpha
        val appear = controller.appear
        val expansion = controller.expansion
        val reveal = controller.reveal
        val pulse = controller.pulse
        val visible = alpha > 0.001f || appear > 0.001f

        val expandedWidthPx = expandedWidth.roundToPx()
        val compactPlaceable = if (visible && measurables.isNotEmpty()) {
            measurables[0].measure(Constraints())
        } else null
        val expandedPlaceable = if (visible && measurables.size > 1) {
            measurables[1].measure(
                Constraints(
                    minWidth = expandedWidthPx,
                    maxWidth = expandedWidthPx,
                    minHeight = 0,
                    maxHeight = maxExpandedHeightPx,
                ),
            )
        } else null

        val cw = compactPlaceable?.width ?: 0
        val ch = compactPlaceable?.height ?: 0
        val ew = expandedPlaceable?.width ?: expandedWidthPx
        val eh = expandedPlaceable?.height ?: 0

        if (ch > 0 && abs(compactHeight.floatValue - ch) > 0.5f) compactHeight.floatValue = ch.toFloat()

        val baseW = cw + (ew - cw) * expansion
        val baseH = ch + (eh - ch) * expansion
        val sizeFactor = appear * (1f + pulse)
        val width = (baseW * sizeFactor).roundToInt().coerceAtLeast(0)
        val height = (baseH * sizeFactor).roundToInt().coerceAtLeast(0)

        layout(width, height) {
            if (width == 0 || height == 0) return@layout

            compactPlaceable?.let { p ->
                // Never scale content past the window: an overshoot would be
                // clipped by the overlay bounds instead of reading as motion.
                val scale = ((0.3f + 0.7f * alpha.coerceIn(0f, 1f)) * appear).coerceIn(0f, 1f)
                // Compact content withdraws within the first ~60 ms, pinned to
                // the capsule's original band so it never floats mid-panel.
                val layerAlpha = (alpha * 2f).coerceIn(0f, 1f) *
                    (1f - (expansion / 0.12f)).coerceIn(0f, 1f)
                // An unplaced layer cannot draw nor hit-test; alpha 0 alone
                // would still swallow taps (paused pill: play/pause button).
                if (layerAlpha > 0.001f) {
                    p.placeWithLayer(
                        x = ((width - p.width) / 2f).roundToInt(),
                        y = 0,
                        layerBlock = {
                            this.alpha = layerAlpha
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                        },
                    )
                }
            }

            expandedPlaceable?.let { p ->
                // Fit the fixed-width card inside the live surface so text is
                // never clipped horizontally while the panel is narrower.
                val fit = (width / p.width.toFloat()).coerceIn(0f, 1f)
                val scale = ((0.3f + 0.7f * reveal.coerceIn(0f, 1f)) * appear * fit)
                    .coerceIn(0f, 1f)
                val layerAlpha = (reveal * 2f).coerceIn(0f, 1f) * alpha.coerceIn(0f, 1f)
                if (layerAlpha > 0.001f) {
                    p.placeWithLayer(
                        x = ((width - p.width) / 2f).roundToInt(),
                        y = 0,
                        layerBlock = {
                            this.alpha = layerAlpha
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        },
                    )
                }
            }
        }
    }
}

/**
 * Reused native drawing primitives: no Paint/Path/Matrix/shader allocation
 * inside the draw pass. Unit-space shaders are mapped with a cached Matrix,
 * so only paint alpha changes per frame.
 */
private class GlassPainter(private val style: GlassStyle) {
    val path = Path()
    private val matrix = Matrix()

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val washPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = this@GlassPainter.style.strokePx
        strokeCap = Paint.Cap.ROUND
    }

    // Gradient contrast is the crystal intensity: 0 = flat, 1 = full range.
    // Rebuilt with the painter whenever GlassStyle changes (every slider tick).
    private val intensity = crystalCurve(style.intensity)
    private val bodyShader = LinearGradient(
        0f, 0f, 0f, 1f,
        intArrayOf(
            mixGlassColor(FLAT_GLASS, 0xFF45454F.toInt(), intensity),
            mixGlassColor(FLAT_GLASS, 0xFF121216.toInt(), intensity),
            mixGlassColor(FLAT_GLASS, 0xFF020203.toInt(), intensity),
        ),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val sheenShader = LinearGradient(
        0f, 0f, 0f, 1f,
        0xFFFFFFFF.toInt(), 0x00FFFFFF,
        Shader.TileMode.CLAMP,
    )
    private val washShader = LinearGradient(
        0f, 0f, 0f, 1f,
        intArrayOf(0x00000000, style.accent),
        null,
        Shader.TileMode.CLAMP,
    )
    private val rimShader = LinearGradient(
        0f, 0f, 1f, 1f,
        intArrayOf(
            withAlpha(0xFFFFFFFF.toInt(), 0.55f * style.edge),
            withAlpha(0xFFFFFFFF.toInt(), 0.10f * style.edge),
            withAlpha(style.accent, 0.18f * style.edge),
            withAlpha(0xFFFFFFFF.toInt(), 0.06f * style.edge),
        ),
        null,
        Shader.TileMode.CLAMP,
    )

    fun drawBody(canvas: Canvas, w: Float, h: Float, radius: Float, expansion: Float, alpha: Float) {
        path.rewind()
        path.addRoundRect(0f, 0f, w, h, radius, radius, Path.Direction.CW)
        if (alpha <= 0.001f) return

        if (style.cameraMode) {
            bodyPaint.shader = null
            bodyPaint.alpha = toAlphaByte(alpha)
            bodyPaint.color = 0xFF000000.toInt()
            canvas.drawRoundRect(0f, 0f, w, h, radius, radius, bodyPaint)
            return
        }

        matrix.reset()
        matrix.setScale(1f, h)
        bodyShader.setLocalMatrix(matrix)
        bodyPaint.shader = bodyShader
        val baseAlpha = 0.86f + (0.66f - 0.86f) * expansion.coerceIn(0f, 1f)
        bodyPaint.alpha = toAlphaByte(baseAlpha * style.transparency * alpha)
        canvas.drawRoundRect(0f, 0f, w, h, radius, radius, bodyPaint)

        canvas.save()
        canvas.clipPath(path)

        val sheenHeight = style.sheenCompactPx +
            (style.sheenExpandedPx - style.sheenCompactPx) * expansion.coerceIn(0f, 1f)
        matrix.reset()
        matrix.setScale(1f, sheenHeight)
        sheenShader.setLocalMatrix(matrix)
        sheenPaint.shader = sheenShader
        sheenPaint.alpha = toAlphaByte(0.35f * style.reflection * intensity * alpha)
        canvas.drawRect(0f, 0f, w, sheenHeight, sheenPaint)

        val washTop = h - style.washHeightPx
        matrix.reset()
        matrix.setScale(1f, style.washHeightPx)
        matrix.postTranslate(0f, washTop)
        washShader.setLocalMatrix(matrix)
        washPaint.shader = washShader
        washPaint.alpha = toAlphaByte(0.5f * intensity * alpha)
        canvas.drawRect(0f, washTop, w, h, washPaint)

        canvas.restore()
    }

    fun drawRim(canvas: Canvas, w: Float, h: Float, radius: Float, alpha: Float) {
        if (style.cameraMode || alpha <= 0.001f) return
        matrix.reset()
        matrix.setScale(w, h)
        rimShader.setLocalMatrix(matrix)
        rimPaint.shader = rimShader
        rimPaint.alpha = toAlphaByte(alpha)
        val inset = style.strokePx / 2f
        canvas.drawRoundRect(
            inset,
            inset,
            w - inset,
            h - inset,
            (radius - inset).coerceAtLeast(0f),
            (radius - inset).coerceAtLeast(0f),
            rimPaint,
        )
    }

    private fun toAlphaByte(value: Float): Int = (value.coerceIn(0f, 1f) * 255f).roundToInt()

    private fun withAlpha(color: Int, alpha: Float): Int =
        (color and 0x00FFFFFF) or (toAlphaByte(alpha) shl 24)
}
