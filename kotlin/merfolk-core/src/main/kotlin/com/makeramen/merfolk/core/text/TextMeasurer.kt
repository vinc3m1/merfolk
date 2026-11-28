package com.makeramen.merfolk.core

// The text-measurement contract (native architecture doc, section 4): preview tier.
// Port changes line by line to TextMeasurer.swift.

/**
 * Measures label text for layout. The platform supplies one (StaticLayout on Android); tests and the
 * conformance corpus use [TestTextMeasurer].
 *
 * Implementations must be callable from any background thread.
 */
@MerfolkPreview
public interface TextMeasurer {
    /** Identifies everything that changes the numbers: font set, OS version, text-size setting, locale. */
    public val fingerprint: String

    /** Measures every request. The result has the same count and order as [batch]. */
    public fun measure(batch: List<TextRequest>): List<TextMeasurement>
}

/** Which font family a run of text uses. */
@MerfolkPreview
public enum class FontRole {
    /** The label font. */
    BODY,

    /** The platform's monospaced font, for code. */
    MONOSPACE,
}

/** The base direction of a request's paragraphs. */
@MerfolkPreview
public enum class TextDirection {
    /** Each paragraph from its first strong character; left to right when it has none. */
    AUTO,
    LTR,
    RTL,
}

/**
 * How a run of text is drawn. The size belongs to the request.
 *
 * @property weight 100 to 900; 400 is regular, 700 bold. The test measurer treats 600 and up as bold.
 *   Clamped to 1 to 1000 (CSS's range; Android's `Typeface.create` throws outside 0 to 1000).
 */
@MerfolkPreview
public class TextStyle(
    weight: Int = 400,
    public val italic: Boolean = false,
    public val role: FontRole = FontRole.BODY,
) {
    public val weight: Int = clampWeight(weight)

    override fun equals(other: Any?): Boolean =
        other is TextStyle && weight == other.weight && italic == other.italic && role == other.role

    override fun hashCode(): Int {
        var result = weight
        result = 31 * result + italic.hashCode()
        result = 31 * result + role.hashCode()
        return result
    }

    override fun toString(): String = "TextStyle(weight=$weight, italic=$italic, role=$role)"
}

/**
 * A styled range of a request's text, such as a bold word or a code span in a Markdown label.
 *
 * Offsets are UTF-16, end exclusive. A span sets the whole style of its range; where spans overlap,
 * the later one wins. Offsets are clamped to the text, and a scalar takes the style of its first
 * UTF-16 unit, so any list of spans is valid. [styleRuns] resolves a list into plain runs.
 */
@MerfolkPreview
public class TextSpan(
    public val start: Int,
    public val end: Int,
    public val style: TextStyle,
) {
    override fun equals(other: Any?): Boolean =
        other is TextSpan && start == other.start && end == other.end && style == other.style

    override fun hashCode(): Int {
        var result = start
        result = 31 * result + end
        result = 31 * result + style.hashCode()
        return result
    }

    override fun toString(): String = "TextSpan($start, $end, $style)"

    public companion object {
        /**
         * The style of every part of [text]: runs in order that cover it exactly, never empty, with
         * neighbours of different styles. Text outside every span is regular body text of [weight].
         * Empty text has no runs.
         */
        @JvmStatic
        public fun styleRuns(text: String, weight: Int, spans: List<TextSpan>): List<TextSpan> {
            val n = text.length
            val runs = ArrayList<TextSpan>()
            if (n == 0) return runs
            val base = TextStyle(weight)
            if (spans.isEmpty()) {
                runs.add(TextSpan(0, n, base))
                return runs
            }
            // The span that styles each UTF-16 unit, or -1 for the base style. Spans are applied
            // last first and each unit is set once, so the later span wins: next[i] is the first
            // unset unit at or after i (path halving keeps this near O(n + spans)).
            val owner = IntArray(n) { -1 }
            val next = IntArray(n + 1) { it }
            for (k in spans.indices.reversed()) {
                val s = clamp(spans[k].start, n)
                val e = clamp(spans[k].end, n)
                var i = firstUnset(next, s)
                while (i < e) {
                    owner[i] = k
                    next[i] = i + 1
                    i = firstUnset(next, i + 1)
                }
            }
            // A low surrogate after a high one belongs to the scalar that starts at the high one.
            for (i in 1 until n) {
                if (Character.isLowSurrogate(text[i]) && Character.isHighSurrogate(text[i - 1])) owner[i] = owner[i - 1]
            }
            var runStart = 0
            var runStyle = if (owner[0] < 0) base else spans[owner[0]].style
            for (i in 1..n) {
                val style = if (i == n) null else if (owner[i] < 0) base else spans[owner[i]].style
                if (style != runStyle) {
                    runs.add(TextSpan(runStart, i, runStyle))
                    runStart = i
                    if (style != null) runStyle = style
                }
            }
            return runs
        }

        private fun clamp(offset: Int, length: Int): Int = if (offset < 0) 0 else if (offset > length) length else offset

        /** The first unset unit at or after [i] in [next] (see [styleRuns]), halving the path it walks. */
        private fun firstUnset(next: IntArray, i: Int): Int {
            var x = i
            while (next[x] != x) {
                next[x] = next[next[x]]
                x = next[x]
            }
            return x
        }
    }
}

/**
 * One piece of text to measure.
 *
 * @property size font size in design points, before any font scaling.
 * @property maxWidth wrap width; [Double.POSITIVE_INFINITY] means no wrapping. Lines break only
 *   where a line may break (after spaces, and where the platform's line-break rules allow), never
 *   inside a word, except as [breakWords] says.
 * @property weight the weight of text outside [spans], clamped as [TextStyle.weight] is.
 * @property spans styled ranges of [text]; see [TextSpan].
 * @property direction the base direction of each paragraph (text between `\n`s).
 * @property reportBreaks asks for [TextMeasurement.breaks]. Off by default: platform measurers pay
 *   for them with one extra width measurement per break opportunity.
 * @property text the text, cut to its first 1,999 UTF-16 units and `…` when it is longer than 2,000
 *   (the label length limit, native architecture doc, section 10), never inside a surrogate pair.
 * @property breakWords what happens to a word (the text between two break opportunities, without
 *   its trailing spaces) wider than [maxWidth]. False: the text wraps at the widest such word
 *   instead, so no word is split, as a Mermaid HTML label's box (a CSS table) grows to its widest
 *   word. True: the word is broken as Mermaid's `wrapLabel` breaks it (`breakString`): characters
 *   are taken one at a time, a piece ends after the one that brings it to at least [maxWidth], and
 *   every piece but the last ends with a hyphen ([Line.hyphen]). Sequence diagrams use this.
 */
@MerfolkPreview
public class TextRequest(
    text: String,
    public val size: Double,
    public val maxWidth: Double = Double.POSITIVE_INFINITY,
    weight: Int = 400,
    public val spans: List<TextSpan> = emptyList(),
    public val direction: TextDirection = TextDirection.AUTO,
    public val reportBreaks: Boolean = false,
    public val breakWords: Boolean = false,
) {
    public val text: String = LabelLength.cut(text)

    public val weight: Int = clampWeight(weight)

    /** [TextSpan.styleRuns] of this request. */
    public fun styleRuns(): List<TextSpan> = TextSpan.styleRuns(text, weight, spans)

    override fun equals(other: Any?): Boolean =
        other is TextRequest && text == other.text && size.equals(other.size) && maxWidth.equals(other.maxWidth) &&
            weight == other.weight && spans == other.spans && direction == other.direction &&
            reportBreaks == other.reportBreaks && breakWords == other.breakWords

    override fun hashCode(): Int {
        var result = text.hashCode()
        result = 31 * result + size.hashCode()
        result = 31 * result + maxWidth.hashCode()
        result = 31 * result + weight
        result = 31 * result + spans.hashCode()
        result = 31 * result + direction.hashCode()
        result = 31 * result + reportBreaks.hashCode()
        result = 31 * result + breakWords.hashCode()
        return result
    }

    override fun toString(): String =
        "TextRequest(text=$text, size=$size, maxWidth=$maxWidth, weight=$weight, spans=$spans, " +
            "direction=$direction, reportBreaks=$reportBreaks, breakWords=$breakWords)"
}

/**
 * The label length limit (native architecture doc, section 10): a text longer than [MAX_LENGTH] UTF-16
 * units is drawn as its first [MAX_LENGTH] - 1 and [MARKER] (one unit fewer when that would split a
 * surrogate pair). Every [TextRequest] is cut so, and a Markdown label before it is lexed, so no label
 * costs the measurer, the layout or the lexer more than the limit. The model keeps the whole text, so
 * accessibility labels, ids and links do; the parse warns of each (`MF3011`).
 */
internal object LabelLength {
    const val MAX_LENGTH: Int = 2_000

    /** What ends a cut text. */
    const val MARKER: String = "\u2026"

    /** The part of [text] a cut keeps: all of it when it is within the limit. */
    fun head(text: String): String {
        if (text.length <= MAX_LENGTH) return text
        var keep = MAX_LENGTH - 1
        if (Character.isHighSurrogate(text[keep - 1]) && Character.isLowSurrogate(text[keep])) keep--
        return text.substring(0, keep)
    }

    /** [text] as drawn: cut, with [MARKER], when it is longer than the limit. */
    fun cut(text: String): String = if (text.length <= MAX_LENGTH) text else head(text) + MARKER
}

/**
 * The measured text: its lines, and the size of the box they fill.
 *
 * @property width the widest line.
 * @property overflowed true when some line is wider than the request's `maxWidth`.
 * @property breaks the break opportunities, when the request asked for them; otherwise null.
 */
@MerfolkPreview
public class TextMeasurement(
    public val width: Double,
    public val height: Double,
    public val lines: List<Line>,
    public val overflowed: Boolean,
    public val breaks: List<Break>? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is TextMeasurement && width.equals(other.width) && height.equals(other.height) &&
            lines == other.lines && overflowed == other.overflowed && breaks == other.breaks

    override fun hashCode(): Int {
        var result = width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + lines.hashCode()
        result = 31 * result + overflowed.hashCode()
        result = 31 * result + (breaks?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "TextMeasurement(width=$width, height=$height, lines=$lines, overflowed=$overflowed, breaks=$breaks)"
}

/**
 * One line of measured text.
 *
 * @property start UTF-16 offset of the first unit in the line.
 * @property end UTF-16 offset just past the line, including trailing spaces but not a `\n`.
 * @property width the line's width without trailing spaces.
 * @property baseline distance from the top of the text box to this line's baseline.
 * @property rtl true when the line's paragraph runs right to left. Renderers draw the line in that
 *   direction; its box is the same either way.
 * @property hyphen true when the line ends inside a word broken by [TextRequest.breakWords]:
 *   renderers draw a hyphen (U+002D) after the line's text, in the request's base weight, and
 *   [width] includes the hyphen.
 */
@MerfolkPreview
public class Line(
    public val start: Int,
    public val end: Int,
    public val width: Double,
    public val ascent: Double,
    public val descent: Double,
    public val baseline: Double,
    public val rtl: Boolean = false,
    public val hyphen: Boolean = false,
) {
    override fun equals(other: Any?): Boolean =
        other is Line && start == other.start && end == other.end && width.equals(other.width) &&
            ascent.equals(other.ascent) && descent.equals(other.descent) && baseline.equals(other.baseline) &&
            rtl == other.rtl && hyphen == other.hyphen

    override fun hashCode(): Int {
        var result = start
        result = 31 * result + end
        result = 31 * result + width.hashCode()
        result = 31 * result + ascent.hashCode()
        result = 31 * result + descent.hashCode()
        result = 31 * result + baseline.hashCode()
        result = 31 * result + rtl.hashCode()
        result = 31 * result + hyphen.hashCode()
        return result
    }

    override fun toString(): String =
        "Line(start=$start, end=$end, width=$width, ascent=$ascent, descent=$descent, baseline=$baseline, rtl=$rtl, hyphen=$hyphen)"
}

/**
 * A place where a line may end, so the planner can re-wrap a label to a narrower width by
 * arithmetic (native architecture doc, section 4). The re-wrapped width is then measured for real.
 *
 * Widths run from the start of the break's paragraph. A line from break `a` (or the paragraph
 * start) to break `b` is `b.widthBefore - (a.widthBefore + a.trailingSpace)` wide.
 *
 * @property offset UTF-16 offset where the line would end; the next line starts here, or after the
 *   `\n` when [forced].
 * @property widthBefore width from the paragraph start to [offset], without the spaces just before it.
 * @property trailingSpace width of the spaces just before [offset].
 * @property forced true at the end of each paragraph: before a `\n`, and at the end of the text.
 */
@MerfolkPreview
public class Break(
    public val offset: Int,
    public val widthBefore: Double,
    public val trailingSpace: Double,
    public val forced: Boolean,
) {
    override fun equals(other: Any?): Boolean =
        other is Break && offset == other.offset && widthBefore.equals(other.widthBefore) &&
            trailingSpace.equals(other.trailingSpace) && forced == other.forced

    override fun hashCode(): Int {
        var result = offset
        result = 31 * result + widthBefore.hashCode()
        result = 31 * result + trailingSpace.hashCode()
        result = 31 * result + forced.hashCode()
        return result
    }

    override fun toString(): String = "Break(offset=$offset, widthBefore=$widthBefore, trailingSpace=$trailingSpace, forced=$forced)"
}

/** A font weight in 1 to 1000, the range every platform accepts. */
internal fun clampWeight(weight: Int): Int = if (weight < 1) 1 else if (weight > 1000) 1000 else weight
