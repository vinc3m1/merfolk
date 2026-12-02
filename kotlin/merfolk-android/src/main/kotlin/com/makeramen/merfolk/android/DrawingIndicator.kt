package com.makeramen.merfolk.android

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import com.makeramen.merfolk.core.MerfolkInternal

/**
 * What `MermaidView` and Compose's `Mermaid()` draw while a render they asked for has not come back after a second
 * ([MermaidRenderLoop.isDrawing]; docs/design/2026-12-01-render-limits.md): a small spinning arc and
 * `MermaidConfiguration.strings.drawing` ("Drawing…"). In a placeholder it sits in the middle of the
 * content box, near its top when the box is tall; over a diagram (a stream's last good one, kept while
 * the next prefix renders) it is a small pill at the top end corner. The arc stands still while the
 * system's animations are off.
 *
 * Internal tier (`@MerfolkInternal`): for merfolk's own views and tests; it changes without notice.
 */
@MerfolkInternal
public class DrawingIndicator(private val view: View) {
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private val pill = RectF()

    /**
     * Draws the indicator inside [left], [top], [right], [bottom] (the view's content box), in the
     * colours of [dark]. [overDiagram]: as a pill over what is shown, else in a placeholder. [angle]: where
     * the arc starts, in degrees, or null to turn it with the clock. True while the arc turns with the
     * clock: the caller asks for the next frame.
     */
    public fun draw(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        dark: Boolean,
        overDiagram: Boolean,
        label: String,
        angle: Float? = null,
    ): Boolean {
        val metrics = view.resources.displayMetrics
        val dp = metrics.density
        val size = SPINNER_DP * dp
        val gap = GAP_DP * dp
        textPaint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, metrics)
        textPaint.color = if (dark) DARK_TEXT else LIGHT_TEXT
        arcPaint.color = textPaint.color
        arcPaint.strokeWidth = STROKE_DP * dp
        val textWidth = textPaint.measureText(label)
        val width = size + gap + textWidth
        val height = maxOf(size, textPaint.fontSpacing)
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val x: Float
        val y: Float
        if (overDiagram) {
            val padX = PILL_PAD_X_DP * dp
            val padY = PILL_PAD_Y_DP * dp
            val margin = MARGIN_DP * dp
            val pillWidth = width + 2 * padX
            val pillHeight = height + 2 * padY
            val pillLeft = if (rtl) left + margin else right - margin - pillWidth
            pill.set(pillLeft, top + margin, pillLeft + pillWidth, top + margin + pillHeight)
            pillPaint.color = if (dark) DARK_PILL else LIGHT_PILL
            canvas.drawRoundRect(pill, pillHeight / 2, pillHeight / 2, pillPaint)
            x = pillLeft + padX
            y = top + margin + padY
        } else {
            x = left + (right - left - width) / 2
            // In the middle of a short placeholder; near the top of a tall one, so it shows on screen.
            val middle = minOf((bottom - top) / 2, MAX_OFFSET_DP * dp)
            y = top + middle - height / 2
        }
        // The arc first in reading order: at the start, which is the right in a right-to-left layout.
        val arcLeft = if (rtl) x + textWidth + gap else x
        val textLeft = if (rtl) x else x + size + gap
        oval.set(arcLeft, y + (height - size) / 2, arcLeft + size, y + (height + size) / 2)
        val inset = arcPaint.strokeWidth / 2
        oval.inset(inset, inset)
        val animates = angle == null && animatorsEnabled()
        val start = angle ?: if (animates) (SystemClock.uptimeMillis() % TURN_MS) * 360f / TURN_MS else 0f
        canvas.drawArc(oval, start, SWEEP_DEGREES, false, arcPaint)
        val baseline = y + (height - (textPaint.descent() - textPaint.ascent())) / 2 - textPaint.ascent()
        canvas.drawText(label, textLeft, baseline, textPaint)
        return animates
    }

    private fun animatorsEnabled(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()

    @MerfolkInternal
    public companion object {
        /** One turn of the arc. */
        public const val TURN_MS: Long = 1_000L
        private const val SPINNER_DP = 16f
        private const val STROKE_DP = 2f
        private const val GAP_DP = 8f
        private const val TEXT_SP = 13f
        private const val PILL_PAD_X_DP = 10f
        private const val PILL_PAD_Y_DP = 6f
        private const val MARGIN_DP = 8f
        private const val MAX_OFFSET_DP = 48f
        private const val SWEEP_DEGREES = 270f
        private const val LIGHT_TEXT = 0xFF5F6368.toInt()
        private const val DARK_TEXT = 0xFFBDC1C6.toInt()
        private const val LIGHT_PILL = 0xEEFFFFFF.toInt()
        private const val DARK_PILL = 0xEE202124.toInt()
    }
}
