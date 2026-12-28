package com.fourthbetter.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.fourthbetter.source.ScanEstimate
import com.fourthbetter.source.ScanStep
import kotlin.math.min

/**
 * The screen that hides Fourth while a check reads it (SYNC-003, redone 2026-12-06). Black, with Mimi's slow star sky drifting behind,
 * but never behind the words: the stars fade out round the middle column. The column says which step the check is on and what that step
 * does, then a neon green spinner and a neon green bar that fills over the usual time a check takes ([ScanEstimate]), with the time left.
 *
 * A plain Android view, not Compose: it lives in a window the screen-reading service adds over Fourth, outside any activity.
 */
@SuppressLint("ViewConstructor")
class ScanCoverView(
    context: Context,
    private val startedAt: Long,
    private val estimateMs: Long,
    basis: String,
    private val automatic: Boolean,
    dev: Boolean,
) : FrameLayout(context) {

    private val dp = resources.displayMetrics.density
    private val animate = ValueAnimator.areAnimatorsEnabled()
    private val stars = StarsView(context)
    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }
    private val headline: TextView
    private val detail: TextView
    private val loader = LoaderView(context)
    private val timeLeft: TextView
    private var lastTimeText = ""

    /** When the check finished (0 while it runs), how full the bar was then, and how long it took. */
    private var doneAt = 0L
    private var doneFrom = 0f
    private var tookMs = 0L
    private var lastStarFrame = 0L

    init {
        setBackgroundColor(Color.BLACK)
        addView(stars, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        column.addView(text("FOURTH BETTER", 12f, 0xFF8FA3B5.toInt(), bold = true).apply { letterSpacing = 0.25f })
        column.addView(text(if (automatic) "Automatic check" else "Checking your schedule", 14f, 0xFFAEBBC7.toInt()), gap(4))
        headline = text("", 24f, 0xFFF2F5F8.toInt(), bold = true)
        column.addView(headline, gap(22))
        detail = text("", 15f, 0xFFB8C4CF.toInt())
        column.addView(detail, gap(8))
        column.addView(loader, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (104 * dp).toInt()).apply { topMargin = (26 * dp).toInt() })
        timeLeft = text("", 15f, 0xFFC4F2B8.toInt())
        column.addView(timeLeft, gap(6))
        column.addView(text(basis, 12.5f, 0xFF7F8C98.toInt()), gap(4))
        column.addView(text("This screen closes by itself, no need to touch anything.", 13f, 0xFF8F9BA6.toInt()), gap(26))
        if (dev) column.addView(text("[SYNC-003]", 11f, 0xFFFF3B3B.toInt()), gap(10))

        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            leftMargin = (28 * dp).toInt()
            rightMargin = (28 * dp).toInt()
        })
        setStep(ScanStep.OPENING)
        lastTimeText = ScanEstimate.timeLeftText(0, estimateMs)
        timeLeft.text = lastTimeText
        loader.fill = 0f
    }

    /** Shows which step the check is on. */
    fun setStep(step: ScanStep) {
        if (doneAt != 0L) return
        headline.text = step.headline
        detail.text = step.detail
    }

    /** The check finished: the bar fills the rest of the way and the words say what it found. */
    fun done(changes: Int) {
        if (doneAt != 0L) return
        val now = System.currentTimeMillis()
        doneFrom = ScanEstimate.progress(now - startedAt, estimateMs)
        doneAt = now
        tookMs = now - startedAt
        headline.text = ScanEstimate.doneHeadline(changes)
        detail.text = if (automatic) "Going back to the home screen…" else "Taking you back to Fourth Better…"
        timeLeft.text = ScanEstimate.tookText(tookMs)
    }

    /** How full the bar is right now. */
    private fun barFill(now: Long): Float {
        if (doneAt == 0L) return ScanEstimate.progress(now - startedAt, estimateMs)
        val t = ((now - doneAt) / FILL_MS.toFloat()).coerceIn(0f, 1f)
        val eased = 1f - (1f - t) * (1f - t)
        return doneFrom + (1f - doneFrom) * eased
    }

    private val ticker = Runnable { tick() }

    private fun tick() {
        val now = System.currentTimeMillis()
        loader.fill = barFill(now)
        loader.seconds = (now - startedAt) / 1000f
        loader.invalidate()
        if (doneAt == 0L) {
            val words = ScanEstimate.timeLeftText(now - startedAt, estimateMs)
            if (words != lastTimeText) { lastTimeText = words; timeLeft.text = words }
        }
        if (animate && now - lastStarFrame >= 1000L / STAR_FPS) {
            lastStarFrame = now
            stars.seconds = (now - startedAt) / 1000f
            stars.invalidate()
        }
        if (isAttachedToWindow) postOnAnimation(ticker)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(ticker)
        postOnAnimation(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    private fun text(words: String, sp: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = words
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setLineSpacing(0f, 1.15f)
    }

    private fun gap(topDp: Int) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = (topDp * dp).toInt() }

    /** Mimi's star sky, with the stars faded out round the words. */
    private inner class StarsView(context: Context) : View(context) {
        var seconds = 0f
        private val all = makeStars()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = STAR_SNOW }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val margin = 4f * dp
            val reach = 18f * dp
            val left = column.left - reach
            val top = column.top - reach
            val right = column.right + reach
            val bottom = column.bottom + reach
            val fade = 44f * dp
            val shown = starsFor(w / dp, h / dp)
            for (i in 0 until shown) {
                val star = all[i]
                val x = -margin + (w + 2 * margin) * starX(star, seconds)
                val y = -margin + (h + 2 * margin) * starY(star, seconds)
                val clear = clearFade(x, y, left, top, right, bottom, fade)
                if (clear <= 0f) continue
                val alpha = starAlpha(star, seconds).coerceIn(0f, 1f) * clear
                paint.alpha = (alpha * STAR_HALO_ALPHA * 255).toInt()
                canvas.drawCircle(x, y, star.radiusDp * dp * STAR_HALO_SCALE, paint)
                paint.alpha = (alpha * 255).toInt()
                canvas.drawCircle(x, y, star.radiusDp * dp, paint)
            }
        }
    }

    /** The neon green spinner and, under it, the neon green bar that fills from left to right. */
    private inner class LoaderView(context: Context) : View(context) {
        var fill = 0f
        var seconds = 0f
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GREEN
            maskFilter = BlurMaskFilter(7 * dp, BlurMaskFilter.Blur.NORMAL)
        }
        private val tube = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREEN }
        private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREEN_CORE }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GREEN }
        private val arc = RectF()
        private val bar = RectF()

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            // Spinner: a faint ring with a bright arc going round it.
            val r = 19 * dp
            val cy = 4 * dp + r + 6 * dp
            arc.set(cx - r, cy - r, cx + r, cy + r)
            val start = if (animate) (seconds * 330f) % 360f else -90f
            track.style = Paint.Style.STROKE; track.strokeWidth = 3 * dp; track.alpha = 30
            canvas.drawCircle(cx, cy, r, track)
            stroke(glow, 9 * dp, (GLOW_ALPHA * 255).toInt()); canvas.drawArc(arc, start, 110f, false, glow)
            stroke(tube, 3 * dp, 215); canvas.drawArc(arc, start, 110f, false, tube)
            stroke(core, 1.1f * dp, 235); canvas.drawArc(arc, start, 110f, false, core)

            // Bar: a dim channel, filled from the left with the neon tube.
            val h = 9 * dp
            val by = height - 12 * dp
            val left = 8 * dp
            val right = width - 8 * dp
            bar.set(left, by - h / 2, right, by + h / 2)
            track.style = Paint.Style.FILL; track.alpha = 22
            canvas.drawRoundRect(bar, h / 2, h / 2, track)
            track.style = Paint.Style.STROKE; track.strokeWidth = 1 * dp; track.alpha = 55
            canvas.drawRoundRect(bar, h / 2, h / 2, track)
            val end = left + (right - left) * fill.coerceIn(0f, 1f)
            if (end - left > h * 0.4f) {
                bar.set(left, by - h / 2, end, by + h / 2)
                glow.style = Paint.Style.FILL; glow.alpha = (GLOW_ALPHA * 255).toInt()
                canvas.drawRoundRect(bar, h / 2, h / 2, glow)
                tube.style = Paint.Style.FILL; tube.alpha = 205
                canvas.drawRoundRect(bar, h / 2, h / 2, tube)
                core.style = Paint.Style.STROKE; core.strokeWidth = 1.6f * dp; core.strokeCap = Paint.Cap.ROUND; core.alpha = 200
                canvas.drawLine(left + h / 2, by, end - h / 2, by, core)
                // The light at the front of the bar, breathing gently while the check runs.
                val pulse = if (animate) 0.75f + 0.25f * kotlin.math.sin(seconds * 5f) else 1f
                glow.alpha = (min(1f, GLOW_ALPHA * 1.8f) * pulse * 255).toInt()
                canvas.drawCircle(end - h / 2, by, h * 0.95f, glow)
            }
        }

        private fun stroke(p: Paint, width: Float, alpha: Int) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = width
            p.strokeCap = Paint.Cap.ROUND
            p.alpha = alpha
        }
    }

    private companion object {
        /** Mimi's neon green and the pale middle of its tube. */
        const val GREEN = 0xFF39FF14.toInt()
        const val GREEN_CORE = 0xFFD9FFD0.toInt()

        /** The glow is kept soft, not a bright wash (the user's wish for the ⏰ glow, 2026-12-05). */
        const val GLOW_ALPHA = 0.32f

        /** How long the bar takes to fill the rest of the way once the check is done. */
        const val FILL_MS = 450L
    }
}
