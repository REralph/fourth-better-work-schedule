package com.fourthbetter.ui

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The red neon frame today wears — copied from Mimi (a2's ui/theme/NeonFrame.kt) so both apps mark today
// identically: a soft halo that spills a little outside the box, and a thin crisp red tube along the edge
// with a paler line inside it.

/** How bright the whole neon frame is, 0 (gone) to 1. Same as Mimi. */
const val NEON_BRIGHTNESS = 0.45f

/** The red of the neon tube: strong and a little pink, like a red neon sign. */
val NeonRed = Color(0xFFFF1F2E)

/** What a neon tube looks like at its hottest, in the middle of the line: a very pale pink. */
val NeonCore = Color(0xFFFFD2CC)

/** The halo behind a framed thing, spilling outside its edges as well as inside (so put it before any `clip`). With [enabled] false it does nothing. */
fun Modifier.neonGlow(corner: Dp, enabled: Boolean = true): Modifier = if (!enabled) this else drawBehind {
    val radius = corner.toPx()
    val reach = 40.dp.toPx()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        val layer = native.saveLayerAlpha(-reach, -reach, size.width + reach, size.height + reach, (NEON_BRIGHTNESS * 255).toInt())
        listOf(Triple(12.dp, 11.dp, 0.80f), Triple(6.dp, 4.dp, 0.95f)).forEach { (width, spread, strength) ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = width.toPx()
                color = NeonRed.copy(alpha = strength).toArgb()
                maskFilter = BlurMaskFilter(spread.toPx(), BlurMaskFilter.Blur.NORMAL)
            }
            native.drawRoundRect(RectF(0f, 0f, size.width, size.height), radius, radius, paint)
        }
        native.restoreToCount(layer)
    }
}

/** The tube: a thin crisp red line along the edge with a paler, hotter line inside it, drawn over the content (inside the `clip`). With [enabled] false it does nothing. */
fun Modifier.neonLine(corner: Dp, enabled: Boolean = true): Modifier = if (!enabled) this else drawWithContent {
    drawContent()
    val radius = corner.toPx()
    val outer = 3.dp.toPx()
    val inner = 1.4.dp.toPx()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        val layer = native.saveLayerAlpha(0f, 0f, size.width, size.height, (NEON_BRIGHTNESS * 255).toInt())
        drawRoundRect(
            NeonRed, topLeft = Offset(outer / 2, outer / 2), size = Size(size.width - outer, size.height - outer),
            cornerRadius = CornerRadius(radius - outer / 2), style = Stroke(outer),
        )
        drawRoundRect(
            NeonCore, topLeft = Offset(outer / 2, outer / 2), size = Size(size.width - outer, size.height - outer),
            cornerRadius = CornerRadius(radius - outer / 2), style = Stroke(inner),
        )
        native.restoreToCount(layer)
    }
}

/**
 * The same neon frame (halo + tube) drawn at any rectangle in a DrawScope, in any colours — for a light that
 * moves between squares (the white light following the schedule, see DayLight.kt).
 */
fun DrawScope.drawNeonFrame(rect: Rect, corner: Dp, tube: Color, core: Color, brightness: Float) {
    if (rect.width <= 0f || rect.height <= 0f) return
    val radius = corner.toPx()
    val reach = 40.dp.toPx()
    val alpha = (brightness * 255).toInt()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        var layer = native.saveLayerAlpha(rect.left - reach, rect.top - reach, rect.right + reach, rect.bottom + reach, alpha)
        listOf(Triple(12.dp, 11.dp, 0.80f), Triple(6.dp, 4.dp, 0.95f)).forEach { (width, spread, strength) ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = width.toPx()
                color = tube.copy(alpha = strength).toArgb()
                maskFilter = BlurMaskFilter(spread.toPx(), BlurMaskFilter.Blur.NORMAL)
            }
            native.drawRoundRect(RectF(rect.left, rect.top, rect.right, rect.bottom), radius, radius, paint)
        }
        native.restoreToCount(layer)

        val outer = 3.dp.toPx()
        val inner = 1.4.dp.toPx()
        layer = native.saveLayerAlpha(rect.left, rect.top, rect.right, rect.bottom, alpha)
        val topLeft = Offset(rect.left + outer / 2, rect.top + outer / 2)
        val tubeSize = Size(rect.width - outer, rect.height - outer)
        val r = CornerRadius((radius - outer / 2).coerceAtLeast(0f))
        drawRoundRect(tube, topLeft = topLeft, size = tubeSize, cornerRadius = r, style = Stroke(outer))
        drawRoundRect(core, topLeft = topLeft, size = tubeSize, cornerRadius = r, style = Stroke(inner))
        native.restoreToCount(layer)
    }
}

/** A straight vertical neon tube from [top] to [bottom] at [x] — halo + tube + hot core, like the frame. */
fun DrawScope.drawNeonBar(x: Float, top: Float, bottom: Float, tube: Color, core: Color, brightness: Float) {
    if (bottom - top < 1f) return
    val reach = 40.dp.toPx()
    val alpha = (brightness * 255).toInt()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        var layer = native.saveLayerAlpha(x - reach, top - reach, x + reach, bottom + reach, alpha)
        listOf(Triple(12.dp, 11.dp, 0.80f), Triple(6.dp, 4.dp, 0.95f)).forEach { (width, spread, strength) ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = width.toPx()
                strokeCap = Paint.Cap.ROUND
                color = tube.copy(alpha = strength).toArgb()
                maskFilter = BlurMaskFilter(spread.toPx(), BlurMaskFilter.Blur.NORMAL)
            }
            native.drawLine(x, top, x, bottom, paint)
        }
        native.restoreToCount(layer)
        val pad = 4.dp.toPx()
        layer = native.saveLayerAlpha(x - pad, top - pad, x + pad, bottom + pad, alpha)
        drawLine(tube, Offset(x, top), Offset(x, bottom), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        drawLine(core, Offset(x, top), Offset(x, bottom), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
        native.restoreToCount(layer)
    }
}

