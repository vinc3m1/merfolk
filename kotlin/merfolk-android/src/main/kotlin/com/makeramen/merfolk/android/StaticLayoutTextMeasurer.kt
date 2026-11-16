package com.makeramen.merfolk.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.DisplayMetrics
import android.util.TypedValue
import com.makeramen.merfolk.core.Line
import com.makeramen.merfolk.core.TextMeasurement
import com.makeramen.merfolk.core.TextMeasurer
import com.makeramen.merfolk.core.TextRequest
import java.util.Locale
import kotlin.math.ceil

/**
 * Measures labels with [StaticLayout] (native architecture doc, section 4).
 *
 * Requests carry design sizes in points; this measurer applies the font scale the way `sp` text
 * does (non-linear from Android 14) and answers in dp, the diagram's unit. Text is laid out at the
 * real pixel size and divided by the density, so the numbers match what [SceneRenderer] draws with
 * [textPaint].
 *
 * Immutable and safe to call from any thread: every call builds its own [TextPaint]s.
 *
 * @param typeface the label font.
 * @param fontKey names [typeface] in the [fingerprint], for example `system` or `Inter`.
 * @param density pixels per dp.
 * @param fontScale the text-size setting, for the fingerprint.
 * @param locale the text locale, for line breaking and glyph choice.
 * @param spToPx turns a design size into pixels with the font scale applied.
 */
public class StaticLayoutTextMeasurer(
    private val typeface: Typeface,
    private val fontKey: String,
    public val density: Float,
    private val fontScale: Float,
    private val locale: Locale,
    private val spToPx: (Float) -> Float,
) : TextMeasurer {

    override val fingerprint: String =
        "staticlayout-1;sdk=${Build.VERSION.SDK_INT};font=$fontKey;fontScale=$fontScale;density=$density;" +
            "px14=${spToPx(14f)};locale=${locale.toLanguageTag()}"

    /**
     * A new paint for text of design [size] and [weight], at its pixel size. Measuring and drawing
     * both use this, so drawn lines have the measured widths.
     */
    public fun textPaint(size: Double, weight: Int): TextPaint {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        paint.typeface = styled(typeface, weight)
        paint.textSize = spToPx(size.toFloat())
        paint.textLocale = locale
        return paint
    }

    override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
        val paints = HashMap<Double, TextPaint>()
        val result = ArrayList<TextMeasurement>(batch.size)
        for (request in batch) {
            val paint = paints.getOrPut(request.size) { textPaint(request.size, LABEL_WEIGHT) }
            result.add(measure(request, paint))
        }
        return result
    }

    // Layout.BREAK_STRATEGY_SIMPLE equals LineBreaker.BREAK_STRATEGY_SIMPLE, which lint wants but
    // which only exists from API 29.
    @SuppressLint("WrongConstant")
    private fun measure(request: TextRequest, paint: TextPaint): TextMeasurement {
        val text = request.text
        val widthPx = if (request.maxWidth.isFinite()) {
            val px = ceil(request.maxWidth * density).toInt()
            if (px < 1) 1 else px
        } else {
            UNBOUNDED_WIDTH_PX
        }
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, 1f)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
        if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true)
        val layout = builder.build()

        val d = density.toDouble()
        val lines = ArrayList<Line>(layout.lineCount)
        var width = 0.0
        var overflowed = false
        for (i in 0 until layout.lineCount) {
            val start = layout.getLineStart(i)
            var end = layout.getLineEnd(i)
            if (end > start && text[end - 1] == '\n') end--
            // The contract's width leaves out trailing spaces. Layout.getLineWidth keeps them on
            // some API levels, so measure the visible run itself, as the renderer draws it.
            val visible = visibleEnd(text, start, end)
            val lineWidth = if (visible > start) Layout.getDesiredWidth(text, start, visible, paint) / d else 0.0
            if (lineWidth > width) width = lineWidth
            if (lineWidth > request.maxWidth) overflowed = true
            lines.add(
                Line(
                    start, end, lineWidth,
                    -layout.getLineAscent(i) / d,
                    layout.getLineDescent(i) / d,
                    layout.getLineBaseline(i) / d,
                ),
            )
        }
        return TextMeasurement(width, layout.height / d, lines, overflowed)
    }

    public companion object {
        /** The weight the core asks labels to be drawn in (its `SceneBuilder.LABEL_WEIGHT`). */
        private const val LABEL_WEIGHT = 400

        /** Wide enough that nothing wraps; StaticLayout only uses the width for breaking and alignment. */
        private const val UNBOUNDED_WIDTH_PX = 1 shl 20

        /** A measurer for [context]'s display, font scale and first locale. */
        @JvmStatic
        @JvmOverloads
        public fun create(context: Context, font: MermaidFont = MermaidFont.System): StaticLayoutTextMeasurer {
            val resources = context.resources
            val metrics = DisplayMetrics()
            metrics.setTo(resources.displayMetrics)
            val configuration = resources.configuration
            val locale = configuration.locales[0]
            return StaticLayoutTextMeasurer(
                font.typeface, font.key, metrics.density, configuration.fontScale, locale ?: Locale.getDefault(),
            ) { size -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, metrics) }
        }

        /** The end of [text]'s line [start]..[end] without trailing whitespace. Shared with the renderer. */
        internal fun visibleEnd(text: CharSequence, start: Int, end: Int): Int {
            var e = end
            while (e > start && Character.isWhitespace(text[e - 1])) e--
            return e
        }

        private fun styled(base: Typeface, weight: Int): Typeface {
            if (Build.VERSION.SDK_INT >= 28) return Typeface.create(base, weight, false)
            return Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
        }
    }
}
