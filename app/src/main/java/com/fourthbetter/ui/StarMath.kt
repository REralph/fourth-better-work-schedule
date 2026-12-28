package com.fourthbetter.ui

import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

// Mimi's slow starry-snow background (a2's ui/theme/StarfieldBackground.kt), the same maths and the same seed, so the scanning cover's
// sky moves like Mimi's: small points of light drifting slowly downwards with a gentle sway and a soft twinkle. Plain maths of the time,
// so it can be tested. [clearFade] is Fourth Better's own: it keeps the stars out from behind the cover's words.

/** One drifting point of light. Positions and speeds are fractions of the screen; [radiusDp] is its size. */
data class Star(
    val x: Float,
    val y: Float,
    val radiusDp: Float,
    /** Its brightness at the brightest, 0..1. */
    val alpha: Float,
    /** How far it falls: screen heights a second. */
    val fall: Float,
    /** How far it sways sideways (a fraction of the width) and how fast (swings a second). */
    val sway: Float,
    val swayHz: Float,
    val twinkleHz: Float,
    val phase: Float,
)

const val STAR_MAX = 140
const val STAR_AREA_DP2 = 6000f
const val STAR_FPS = 24
const val STAR_HALO_SCALE = 2.6f
const val STAR_HALO_ALPHA = 0.2f

/** The pale, slightly cold white of Mimi's stars. */
const val STAR_SNOW = 0xFFE4EEFF.toInt()

fun makeStars(count: Int = STAR_MAX, seed: Int = 7): List<Star> {
    val random = Random(seed)
    fun between(from: Float, to: Float) = from + random.nextFloat() * (to - from)
    return List(count) {
        val snow = random.nextFloat() < 0.35f
        Star(
            x = random.nextFloat(),
            y = random.nextFloat(),
            radiusDp = if (snow) between(1.8f, 3.2f) else between(0.8f, 1.6f),
            alpha = if (snow) between(0.25f, 0.6f) else between(0.5f, 0.9f),
            fall = if (snow) between(0.012f, 0.03f) else between(0.003f, 0.01f),
            sway = if (snow) between(0.01f, 0.03f) else between(0.004f, 0.012f),
            swayHz = if (snow) between(0.04f, 0.1f) else between(0.02f, 0.06f),
            twinkleHz = if (snow) between(0.05f, 0.15f) else between(0.15f, 0.5f),
            phase = between(0f, (2 * PI).toFloat()),
        )
    }
}

fun starsFor(widthDp: Float, heightDp: Float): Int = (widthDp * heightDp / STAR_AREA_DP2).toInt().coerceIn(30, STAR_MAX)

private fun wrapped(value: Float): Float = ((value % 1f) + 1f) % 1f

fun starY(star: Star, seconds: Float): Float = wrapped(star.y + star.fall * seconds)

fun starX(star: Star, seconds: Float): Float = wrapped(star.x + star.sway * sin(2f * PI.toFloat() * star.swayHz * seconds + star.phase))

fun starAlpha(star: Star, seconds: Float): Float = star.alpha * (0.7f + 0.3f * sin(2f * PI.toFloat() * star.twinkleHz * seconds + star.phase * 1.7f))

/**
 * How much of a star at ([x], [y]) shows, 0..1, given the box the words sit in ([left], [top], [right], [bottom]): none inside the box,
 * fading back in over [fadePx] outside it, so no star ever passes behind the text.
 */
fun clearFade(x: Float, y: Float, left: Float, top: Float, right: Float, bottom: Float, fadePx: Float): Float {
    val dx = max(max(left - x, x - right), 0f)
    val dy = max(max(top - y, y - bottom), 0f)
    if (dx == 0f && dy == 0f) return 0f
    if (fadePx <= 0f) return 1f
    return (hypot(dx, dy) / fadePx).coerceIn(0f, 1f)
}
