package com.liquidcrystal.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Hand-drawn transport glyphs: no icon font dependency, crisp at any size. */

@Composable
fun PlayGlyph(size: Dp = 28.dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        val p = Path().apply {
            moveTo(w * 0.28f, h * 0.18f)
            lineTo(w * 0.82f, h * 0.5f)
            lineTo(w * 0.28f, h * 0.82f)
            close()
        }
        drawPath(p, color)
    }
}

@Composable
fun PauseGlyph(size: Dp = 28.dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        drawRect(color, topLeft = androidx.compose.ui.geometry.Offset(w * 0.22f, h * 0.18f), size = androidx.compose.ui.geometry.Size(w * 0.18f, h * 0.64f))
        drawRect(color, topLeft = androidx.compose.ui.geometry.Offset(w * 0.60f, h * 0.18f), size = androidx.compose.ui.geometry.Size(w * 0.18f, h * 0.64f))
    }
}

@Composable
fun NextGlyph(size: Dp = 26.dp, color: Color = Color.White, previous: Boolean = false) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        if (!previous) {
            val p = Path().apply {
                moveTo(w * 0.12f, h * 0.18f); lineTo(w * 0.62f, h * 0.5f); lineTo(w * 0.12f, h * 0.82f); close()
            }
            drawPath(p, color)
            drawRect(color, topLeft = androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.18f), size = androidx.compose.ui.geometry.Size(w * 0.16f, h * 0.64f))
        } else {
            val p = Path().apply {
                moveTo(w * 0.88f, h * 0.18f); lineTo(w * 0.38f, h * 0.5f); lineTo(w * 0.88f, h * 0.82f); close()
            }
            drawPath(p, color)
            drawRect(color, topLeft = androidx.compose.ui.geometry.Offset(w * 0.16f, h * 0.18f), size = androidx.compose.ui.geometry.Size(w * 0.16f, h * 0.64f))
        }
    }
}
