package com.fourthbetter.ui

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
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

// The red neon frame today wears — copied from Mimi (a2's ui/theme/NeonFrame.kt): a soft halo that spills a little outside
// the box, and a thin crisp red tube along the edge with a paler line inside it. Since 2026-12-08 Fourth Better's is thinner
// than Mimi's ([TODAY_NEON_THICKNESS]).

/**
 * How bright the whole neon frame is, 0 (gone) to 1. Mimi's is 0.45; the user asked for Fourth Better's red neon (and the
 * white light, which is half of this) to be 10% less (2026-12-01): 0.45 × 0.9.
 */
const val NEON_BRIGHTNESS = 0.405f

/**
 * How thick today's red neon is, as a part of Mimi's (1 = Mimi's 3 dp tube and 12 dp halo). The user found it too thick and asked
 * for thinner lines (2026-12-08), so half: a 1.5 dp tube and a 6 dp halo. The white light keeps Mimi's thickness.
 */
const val TODAY_NEON_THICKNESS = 0.5f

/** The red of the neon tube: strong and a little pink, like a red neon sign. */
val NeonRed = Color(0xFFFF1F2E)

/** What a neon tube looks like at its hottest, in the middle of the line: a very pale pink. */
val NeonCore = Color(0xFFFFD2CC)

/** Mimi's neon green (its ✓), and the pale middle of a green tube. */
val NeonGreen = Color(0xFF39FF14)
val NeonGreenCore = Color(0xFFD9FFD0)

/** How bright the glow round the ⏰ button is: softer than the frames' [NEON_BRIGHTNESS], as the user asked (2026-12-05). */
const val ALARM_GLOW_BRIGHTNESS = 0.30f

/** The halo behind a framed thing, spilling outside its edges as well as inside (so put it before any `clip`). With [enabled] false it does nothing. */
fun Modifier.neonGlow(corner: Dp, enabled: Boolean = true): Modifier = if (!enabled) this else drawBehind {
    val radius = corner.toPx()
    val reach = 40.dp.toPx()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        val layer = native.saveLayerAlpha(-reach, -reach, size.width + reach, size.height + reach, (NEON_BRIGHTNESS * 255).toInt())
        HALO.forEach { (width, spread, strength) ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = width.toPx() * TODAY_NEON_THICKNESS
                color = NeonRed.copy(alpha = strength).toArgb()
                maskFilter = BlurMaskFilter(spread.toPx() * TODAY_NEON_THICKNESS, BlurMaskFilter.Blur.NORMAL)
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
    val outer = TUBE.toPx() * TODAY_NEON_THICKNESS
    val inner = TUBE_CORE.toPx() * TODAY_NEON_THICKNESS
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
 * moves between squares (the white light following the schedule, see DayLight.kt). Mimi's thickness.
 */
fun DrawScope.drawNeonFrame(rect: Rect, corner: Dp, tube: Color, core: Color, brightness: Float) {
    if (rect.width <= 0f || rect.height <= 0f) return
    val radius = corner.toPx()
    val reach = 40.dp.toPx()
    val alpha = (brightness * 255).toInt()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        var layer = native.saveLayerAlpha(rect.left - reach, rect.top - reach, rect.right + reach, rect.bottom + reach, alpha)
        HALO.forEach { (width, spread, strength) ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = width.toPx()
                color = tube.copy(alpha = strength).toArgb()
                maskFilter = BlurMaskFilter(spread.toPx(), BlurMaskFilter.Blur.NORMAL)
            }
            native.drawRoundRect(RectF(rect.left, rect.top, rect.right, rect.bottom), radius, radius, paint)
        }
        native.restoreToCount(layer)

        val outer = TUBE.toPx()
        val inner = TUBE_CORE.toPx()
        layer = native.saveLayerAlpha(rect.left, rect.top, rect.right, rect.bottom, alpha)
        val topLeft = Offset(rect.left + outer / 2, rect.top + outer / 2)
        val tubeSize = Size(rect.width - outer, rect.height - outer)
        val r = CornerRadius((radius - outer / 2).coerceAtLeast(0f))
        drawRoundRect(tube, topLeft = topLeft, size = tubeSize, cornerRadius = r, style = Stroke(outer))
        drawRoundRect(core, topLeft = topLeft, size = tubeSize, cornerRadius = r, style = Stroke(inner))
        native.restoreToCount(layer)
    }
}

/** Mimi's frame sizes: the halo's strokes (width, blur, strength) and the tube with its paler middle. */
private val HALO = listOf(Triple(12.dp, 11.dp, 0.80f), Triple(6.dp, 4.dp, 0.95f))
private val TUBE = 3.dp
private val TUBE_CORE = 1.4.dp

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

/**
 * The red neon marks on a day (2026-12-06), with nothing behind them — drawn the way Mimi draws its neon ✓ (a2-desktop VitaminsCard.kt,
 * NeonCheck): the shape in a few wider and fainter strokes for the glow, then the bright line on top. Drawn as strokes, so they look the
 * same whatever fonts the phone has. Mimi's stroke widths are for a 15 dp ✓; other sizes scale them.
 *  - "C"  [changed]: the shift was changed.
 *  - "!"  [earlier]: the shift starts earlier than the day before's, so less time to sleep.
 *  - "C!" both.
 * [size] is the height; the width is just what the marks shown need. Shows nothing when neither is true.
 */
@Composable
fun NeonMarks(changed: Boolean, earlier: Boolean, size: Dp, modifier: Modifier = Modifier, alpha: Float = 1f) {
    if (!changed && !earlier) return
    val cWidth = size * C_WIDTH
    val bangWidth = size * BANG_WIDTH
    val width = (if (changed) cWidth else 0.dp) + (if (earlier) bangWidth else 0.dp)
    Canvas(modifier.size(width, size)) {
        val h = this.size.height
        val scale = size.value / 15f
        val strokes = listOf(8f to 0.10f, 5.5f to 0.18f, 3.8f to 0.32f, 2.2f to 1f)
        var left = 0f
        if (changed) {
            // A "C": a ring open on the right, as tall as the "!".
            val r = h * 0.40f
            val cx = cWidth.toPx() / 2f
            val c = Path().apply { arcTo(Rect(cx - r, h / 2f - r, cx + r, h / 2f + r), 45f, 270f, true) }
            strokes.forEach { (width, strength) ->
                drawPath(c, NeonRed.copy(alpha = strength * alpha), style = Stroke(width = width.dp.toPx() * scale, cap = StrokeCap.Round))
            }
            left += cWidth.toPx()
        }
        if (earlier) {
            val x = left + bangWidth.toPx() / 2f
            val bar = Path().apply { moveTo(x, h * 0.08f); lineTo(x, h * 0.60f) }
            val dot = Offset(x, h * 0.88f)
            strokes.forEach { (width, strength) ->
                val px = width.dp.toPx() * scale
                val color = NeonRed.copy(alpha = strength * alpha)
                drawPath(bar, color, style = Stroke(width = px, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawCircle(color, radius = px / 2f, center = dot)
            }
        }
    }
}

/** How wide the "C" and the "!" of [NeonMarks] are, as parts of its height. */
private const val C_WIDTH = 0.95f
private const val BANG_WIDTH = 0.55f

/**
 * A soft round neon ring behind something round (the ⏰ button): a blurred halo, a barely-there tint inside, and a thin tube with
 * a paler middle — all at [brightness]. Draws behind the content, so the emoji sits on top.
 */
fun Modifier.ringGlow(tube: Color, core: Color, brightness: Float): Modifier = drawBehind {
    val r = size.minDimension / 2f - 2.dp.toPx()
    val reach = 12.dp.toPx()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        val layer = native.saveLayerAlpha(-reach, -reach, size.width + reach, size.height + reach, (brightness * 255).toInt())
        listOf(Triple(7.dp, 5.dp, 0.80f), Triple(4.dp, 2.dp, 0.95f)).forEach { (width, spread, strength) ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = width.toPx()
                color = tube.copy(alpha = strength).toArgb()
                maskFilter = BlurMaskFilter(spread.toPx(), BlurMaskFilter.Blur.NORMAL)
            }
            native.drawCircle(center.x, center.y, r, paint)
        }
        drawCircle(tube.copy(alpha = 0.10f), radius = r)
        drawCircle(tube, radius = r, style = Stroke(2.dp.toPx()))
        drawCircle(core, radius = r, style = Stroke(0.8.dp.toPx()))
        native.restoreToCount(layer)
    }
}
