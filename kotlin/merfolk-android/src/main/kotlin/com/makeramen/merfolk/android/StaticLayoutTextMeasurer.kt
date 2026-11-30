package com.makeramen.merfolk.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
import android.icu.text.BreakIterator
import android.icu.util.ULocale
import android.os.Build
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristic
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.util.DisplayMetrics
import android.util.TypedValue
import com.makeramen.merfolk.core.Break
import com.makeramen.merfolk.core.FontRole
import com.makeramen.merfolk.core.Line
import com.makeramen.merfolk.core.MerfolkInternal
import com.makeramen.merfolk.core.MermaidFont
import com.makeramen.merfolk.core.TextDirection
import com.makeramen.merfolk.core.TextMeasurement
import com.makeramen.merfolk.core.TextMeasurer
import com.makeramen.merfolk.core.TextRequest
import com.makeramen.merfolk.core.TextSpan
import com.makeramen.merfolk.core.TextStyle
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil

/**
 * Measures labels with [StaticLayout] (native architecture doc, section 4).
 *
 * Requests carry design sizes in points; this measurer applies the font scale the way `sp` text
 * does (non-linear from Android 14) and answers in dp, the diagram's unit. Text is laid out at the
 * real pixel size and divided by the density, so the numbers match what [SceneRenderer] draws with
 * [textPaint].
 *
 * StaticLayout splits a word that is wider than the layout; this measurer never lets it. Without
 * [TextRequest.breakWords] the layout is as wide as the widest word when that is wider than the
 * request's width. With it, lines are filled between ICU line breaks here, and a word wider than the
 * width is broken as Mermaid's `breakString` breaks it, with a hyphen ([Line.hyphen]).
 *
 * Spans become a [SpannableString] with one font span per style run (the core's
 * [TextSpan.styleRuns]), so [SceneRenderer] draws exactly the runs measured here; monospace runs use
 * [Typeface.MONOSPACE]. Directions map to [TextDirectionHeuristics] (`AUTO` is first-strong,
 * left to right when there is none), and each line reports its paragraph's direction. Break widths
 * come from an ICU line-break iterator over each paragraph, measured with [Layout.getDesiredWidth]
 * on the same styled text.
 *
 * Immutable and safe to call from any thread: every call builds its own [TextPaint]s.
 *
 * @param typeface the label font.
 * @param fontKey names [typeface] in the [fingerprint], for example `system` or `Inter`.
 * @param density pixels per dp.
 * @param fontScale the text-size setting, for the fingerprint.
 * @param locale the text locale, for line breaking and glyph choice.
 * @param spToPx turns a design size into pixels with the font scale applied.
 * @param weightAdjustment added to every weight, capped at 1000, as `TextView` adds Bold Text's
 *   `Configuration.fontWeightAdjustment` (API 31+; 300 when on): text is measured and drawn bold.
 *
 * Internal tier (`@MerfolkInternal`): for merfolk's own views and tests; it changes without notice.
 */
@MerfolkInternal
public class StaticLayoutTextMeasurer(
    private val typeface: Typeface,
    private val fontKey: String,
    public val density: Float,
    private val fontScale: Float,
    private val locale: Locale,
    private val weightAdjustment: Int = 0,
    private val spToPx: (Float) -> Float,
) : TextMeasurer {

    override val fingerprint: String =
        "staticlayout-1;sdk=${Build.VERSION.SDK_INT};font=$fontKey;fontScale=$fontScale;density=$density;" +
            "px14=${spToPx(14f)};locale=${locale.toLanguageTag()}" + (if (weightAdjustment != 0) ";weight+=$weightAdjustment" else "")

    /** [weight] with [weightAdjustment] (Bold Text) added, from 1 to 1000. */
    private fun adjusted(weight: Int): Int {
        if (weightAdjustment == 0) return weight
        val w = weight + weightAdjustment
        return if (w < 1) 1 else if (w > 1000) 1000 else w
    }

    /** How many times the widest-word pass has run, for the device tests. */
    internal val wordPasses: AtomicInteger = AtomicInteger()

    /**
     * A new paint for text of design [size] and [weight], at its pixel size. Measuring and drawing
     * both use this, so drawn lines have the measured widths.
     */
    public fun textPaint(size: Double, weight: Int): TextPaint {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        applyFont(paint, TextStyle(weight))
        paint.textSize = spToPx(size.toFloat())
        paint.textLocale = locale
        return paint
    }

    /** The typeface for [style]: the label font, or [Typeface.MONOSPACE] for code, at its weight and slant. */
    public fun typeface(style: TextStyle): Typeface {
        val base = if (style.role == FontRole.MONOSPACE) Typeface.MONOSPACE else typeface
        if (Build.VERSION.SDK_INT >= 28) return Typeface.create(base, adjusted(style.weight), style.italic)
        return Typeface.create(base, legacyStyle(TextStyle(adjusted(style.weight), style.italic, style.role)))
    }

    /**
     * [text] with a font span on each style run that differs from regular body text of [weight] (the
     * paint's own font), or [text] itself when there are no spans. Measuring and drawing both use this.
     */
    public fun styledText(text: String, weight: Int, spans: List<TextSpan>): CharSequence {
        if (spans.isEmpty()) return text
        val base = TextStyle(weight)
        val styled = SpannableString(text)
        for (run in TextSpan.styleRuns(text, weight, spans)) {
            if (run.style != base) styled.setSpan(FontSpan(this, run.style), run.start, run.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return styled
    }

    /**
     * One line of [text] ([start] until [end], trailing spaces left out) as its own one-line layout in
     * [rtl]'s direction, for the renderer. Its left edge is `getLineLeft(0)`, its baseline `getLineBaseline(0)`.
     */
    @SuppressLint("WrongConstant")
    public fun lineLayout(text: CharSequence, start: Int, end: Int, paint: TextPaint, rtl: Boolean): StaticLayout {
        val px = ceil(Layout.getDesiredWidth(text, start, end, paint)).toInt() + 1
        return StaticLayout.Builder.obtain(text, start, end, paint, if (px < 1) 1 else px)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
            .setIncludePad(false)
            .setLineSpacing(0f, 1f)
            .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setMaxLines(1)
            .build()
    }

    override fun measure(batch: List<TextRequest>): List<TextMeasurement> {
        val paints = HashMap<Long, TextPaint>()
        val result = ArrayList<TextMeasurement>(batch.size)
        for (request in batch) {
            val key = (request.size.toBits() * 31) xor request.weight.toLong()
            val paint = paints.getOrPut(key) { textPaint(request.size, request.weight) }
            result.add(measure(request, paint))
        }
        return result
    }

    // Layout.BREAK_STRATEGY_SIMPLE equals LineBreaker.BREAK_STRATEGY_SIMPLE, which lint wants but
    // which only exists from API 29.
    @SuppressLint("WrongConstant")
    private fun measure(request: TextRequest, paint: TextPaint): TextMeasurement {
        val text = styledText(request.text, request.weight, request.spans)
        if (request.breakWords && request.maxWidth.isFinite()) return measureBreakingWords(request, text, paint)
        val widthPx = if (request.maxWidth.isFinite()) {
            // StaticLayout splits a word wider than the layout; no word is split, so the text wraps
            // at its widest word when that is wider (TextRequest.breakWords), a pixel to spare. Text
            // whose every paragraph fits on one line has no word wider than the width, so the word
            // pass (a break iterator and a width per word) runs only for text that wraps.
            val fits = Layout.getDesiredWidth(text, paint) / density.toDouble() <= request.maxWidth
            val widest = if (fits) 0.0 else widestWord(text, paint)
            val px = if (widest > request.maxWidth) ceil(widest * density).toInt() + 1 else ceil(request.maxWidth * density).toInt()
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
            .setTextDirection(heuristic(request.direction))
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
                    layout.getParagraphDirection(i) == Layout.DIR_RIGHT_TO_LEFT,
                ),
            )
        }
        val breaks = if (request.reportBreaks) breaks(text, paint) else null
        return TextMeasurement(width, layout.height / d, lines, overflowed, breaks)
    }

    /**
     * The break opportunities of each paragraph (text between `\n`s), from ICU's line-break rules for
     * [locale], with widths from the paragraph start ([com.makeramen.merfolk.core.Break]).
     */
    private fun breaks(text: CharSequence, paint: TextPaint): List<Break> {
        val d = density.toDouble()
        val result = ArrayList<Break>()
        val iterator = BreakIterator.getLineInstance(ULocale.forLocale(locale))
        var paragraphStart = 0
        while (true) {
            var paragraphEnd = paragraphStart
            while (paragraphEnd < text.length && text[paragraphEnd] != '\n') paragraphEnd++
            if (paragraphEnd == paragraphStart) {
                result.add(Break(paragraphStart, 0.0, 0.0, true))
            } else {
                iterator.setText(text.subSequence(paragraphStart, paragraphEnd).toString())
                var boundary = iterator.next()
                while (boundary != BreakIterator.DONE) {
                    val offset = paragraphStart + boundary
                    val visible = visibleEnd(text, paragraphStart, offset)
                    val before = if (visible > paragraphStart) Layout.getDesiredWidth(text, paragraphStart, visible, paint) / d else 0.0
                    val all = Layout.getDesiredWidth(text, paragraphStart, offset, paint) / d
                    val trailing = if (all > before) all - before else 0.0
                    result.add(Break(offset, before, trailing, offset == paragraphEnd))
                    boundary = iterator.next()
                }
            }
            if (paragraphEnd >= text.length) break
            paragraphStart = paragraphEnd + 1
        }
        return result
    }

    /** The paragraphs of [text] (between `\n`s), as start and end offsets. */
    private fun paragraphs(text: CharSequence): List<IntArray> {
        val result = ArrayList<IntArray>()
        var start = 0
        while (true) {
            var end = start
            while (end < text.length && text[end] != '\n') end++
            result.add(intArrayOf(start, end))
            if (end >= text.length) break
            start = end + 1
        }
        return result
    }

    /** The width in dp of [text]'s widest word: the text from one ICU line break to the next, without trailing spaces. */
    private fun widestWord(text: CharSequence, paint: TextPaint): Double {
        wordPasses.incrementAndGet()
        val d = density.toDouble()
        val iterator = BreakIterator.getLineInstance(ULocale.forLocale(locale))
        var widest = 0.0
        for (p in paragraphs(text)) {
            if (p[1] == p[0]) continue
            iterator.setText(text.subSequence(p[0], p[1]).toString())
            var last = p[0]
            var boundary = iterator.next()
            while (boundary != BreakIterator.DONE) {
                val offset = p[0] + boundary
                val visible = visibleEnd(text, last, offset)
                if (visible > last) {
                    val w = Layout.getDesiredWidth(text, last, visible, paint) / d
                    if (w > widest) widest = w
                }
                last = offset
                boundary = iterator.next()
            }
        }
        return widest
    }

    /**
     * [request] with [TextRequest.breakWords]: lines filled greedily between ICU line breaks, a word
     * wider than the width broken as Mermaid's `breakString` breaks it (grapheme clusters taken one
     * at a time, a piece ending at the one that reaches the width, every piece but the last with a
     * hyphen). Each line's metrics come from a one-line layout of it, as the renderer draws it.
     */
    @SuppressLint("WrongConstant")
    private fun measureBreakingWords(request: TextRequest, text: CharSequence, paint: TextPaint): TextMeasurement {
        val d = density.toDouble()
        val maxWidth = request.maxWidth
        val hyphenWidth = paint.measureText("-") / d
        val ranges = ArrayList<IntArray>() // start, end, hyphen (1 or 0), right to left (1 or 0)
        val iterator = BreakIterator.getLineInstance(ULocale.forLocale(locale))
        val clusters = BreakIterator.getCharacterInstance(ULocale.forLocale(locale))
        fun width(start: Int, end: Int): Double {
            val visible = visibleEnd(text, start, end)
            return if (visible > start) Layout.getDesiredWidth(text, start, visible, paint) / d else 0.0
        }
        for (p in paragraphs(text)) {
            val rtl = if (p[1] > p[0] && heuristic(request.direction).isRtl(text, p[0], p[1] - p[0])) 1 else 0
            var lineStart = p[0]
            var lineEnd = p[0]
            if (p[1] > p[0]) {
                val paragraph = text.subSequence(p[0], p[1]).toString()
                iterator.setText(paragraph)
                clusters.setText(paragraph)
                var last = p[0]
                var boundary = iterator.next()
                while (boundary != BreakIterator.DONE) {
                    val offset = p[0] + boundary
                    if (lineEnd > lineStart && width(lineStart, offset) > maxWidth) {
                        ranges.add(intArrayOf(lineStart, lineEnd, 0, rtl))
                        lineStart = lineEnd
                    }
                    val wordEnd = visibleEnd(text, last, offset)
                    if (lineStart == last && width(last, wordEnd) > maxWidth) {
                        var pieceStart = last
                        var c = clusters.following(last - p[0])
                        while (c != BreakIterator.DONE && p[0] + c < wordEnd) {
                            val end = p[0] + c
                            if (Layout.getDesiredWidth(text, pieceStart, end, paint) / d >= maxWidth) {
                                ranges.add(intArrayOf(pieceStart, end, 1, rtl))
                                pieceStart = end
                            }
                            c = clusters.next()
                        }
                        lineStart = pieceStart
                    }
                    lineEnd = offset
                    last = offset
                    boundary = iterator.next()
                }
            }
            ranges.add(intArrayOf(lineStart, p[1], 0, rtl))
        }
        val lines = ArrayList<Line>(ranges.size)
        var top = 0.0
        var width = 0.0
        var overflowed = false
        for (r in ranges) {
            val hyphen = r[2] == 1
            val lineWidth = width(r[0], r[1]) + if (hyphen) hyphenWidth else 0.0
            if (lineWidth > width) width = lineWidth
            if (lineWidth > maxWidth) overflowed = true
            val builder = StaticLayout.Builder.obtain(text, r[0], r[1], paint, UNBOUNDED_WIDTH_PX)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(0f, 1f)
                .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .setTextDirection(if (r[3] == 1) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
                .setMaxLines(1)
            if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true)
            val layout = builder.build()
            lines.add(
                Line(
                    r[0], r[1], lineWidth,
                    -layout.getLineAscent(0) / d,
                    layout.getLineDescent(0) / d,
                    top + layout.getLineBaseline(0) / d,
                    r[3] == 1,
                    hyphen,
                ),
            )
            top += layout.height / d
        }
        val breaks = if (request.reportBreaks) breaks(text, paint) else null
        return TextMeasurement(width, top, lines, overflowed, breaks)
    }

    /** Sets [style]'s font on [paint]: what [typeface] gives, made bold or slanted by hand where the font cannot be. */
    internal fun applyFont(paint: TextPaint, style: TextStyle) {
        val face = typeface(style)
        paint.typeface = face
        if (Build.VERSION.SDK_INT < 28) {
            // As StyleSpan does: fake what the chosen font lacks.
            val missing = legacyStyle(style) and face.style.inv()
            paint.isFakeBoldText = (missing and Typeface.BOLD) != 0
            paint.textSkewX = if ((missing and Typeface.ITALIC) != 0) -0.25f else 0f
        }
    }

    /** A style run's font: changes the measured and drawn typeface, never the size or colour. */
    private class FontSpan(private val measurer: StaticLayoutTextMeasurer, private val style: TextStyle) : MetricAffectingSpan() {
        override fun updateMeasureState(paint: TextPaint) = measurer.applyFont(paint, style)

        override fun updateDrawState(paint: TextPaint) = measurer.applyFont(paint, style)
    }

    public companion object {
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
                font.typeface, font.key, metrics.density, configuration.fontScale, locale ?: Locale.getDefault(), weightAdjustment(configuration),
            ) { size -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, metrics) }
        }

        /** Bold Text's weight adjustment in [configuration] (API 31+), else 0. */
        public fun weightAdjustment(configuration: Configuration): Int {
            if (Build.VERSION.SDK_INT < 31) return 0
            val a = configuration.fontWeightAdjustment
            return if (a == Configuration.FONT_WEIGHT_ADJUSTMENT_UNDEFINED) 0 else a
        }

        /** The end of [text]'s line [start]..[end] without trailing whitespace. Shared with the renderer. */
        internal fun visibleEnd(text: CharSequence, start: Int, end: Int): Int {
            var e = end
            while (e > start && Character.isWhitespace(text[e - 1])) e--
            return e
        }

        /** The four styles before API 28: bold from weight 600. */
        private fun legacyStyle(style: TextStyle): Int {
            val bold = style.weight >= 600
            return when {
                bold && style.italic -> Typeface.BOLD_ITALIC
                bold -> Typeface.BOLD
                style.italic -> Typeface.ITALIC
                else -> Typeface.NORMAL
            }
        }

        private fun heuristic(direction: TextDirection): TextDirectionHeuristic = when (direction) {
            TextDirection.AUTO -> TextDirectionHeuristics.FIRSTSTRONG_LTR
            TextDirection.LTR -> TextDirectionHeuristics.LTR
            TextDirection.RTL -> TextDirectionHeuristics.RTL
        }
    }
}
