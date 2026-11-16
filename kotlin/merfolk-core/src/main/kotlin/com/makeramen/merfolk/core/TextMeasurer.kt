package com.makeramen.merfolk.core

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

/**
 * One piece of text to measure.
 *
 * @property size font size in design points, before any font scaling.
 * @property maxWidth wrap width; [Double.POSITIVE_INFINITY] means no wrapping.
 */
@MerfolkPreview
public class TextRequest(
    public val text: String,
    public val size: Double,
    public val maxWidth: Double = Double.POSITIVE_INFINITY,
) {
    override fun equals(other: Any?): Boolean =
        other is TextRequest && text == other.text && size.equals(other.size) && maxWidth.equals(other.maxWidth)

    override fun hashCode(): Int {
        var result = text.hashCode()
        result = 31 * result + size.hashCode()
        result = 31 * result + maxWidth.hashCode()
        return result
    }

    override fun toString(): String = "TextRequest(text=$text, size=$size, maxWidth=$maxWidth)"
}

/**
 * The measured text: its lines, and the size of the box they fill.
 *
 * @property width the widest line.
 * @property overflowed true when some line is wider than the request's `maxWidth`.
 */
@MerfolkPreview
public class TextMeasurement(
    public val width: Double,
    public val height: Double,
    public val lines: List<Line>,
    public val overflowed: Boolean,
) {
    override fun equals(other: Any?): Boolean =
        other is TextMeasurement && width.equals(other.width) && height.equals(other.height) &&
            lines == other.lines && overflowed == other.overflowed

    override fun hashCode(): Int {
        var result = width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + lines.hashCode()
        result = 31 * result + overflowed.hashCode()
        return result
    }

    override fun toString(): String =
        "TextMeasurement(width=$width, height=$height, lines=$lines, overflowed=$overflowed)"
}

/**
 * One line of measured text.
 *
 * @property start UTF-16 offset of the first unit in the line.
 * @property end UTF-16 offset just past the line, including trailing spaces but not a `\n`.
 * @property width the line's width without trailing spaces.
 * @property baseline distance from the top of the text box to this line's baseline.
 */
@MerfolkPreview
public class Line(
    public val start: Int,
    public val end: Int,
    public val width: Double,
    public val ascent: Double,
    public val descent: Double,
    public val baseline: Double,
) {
    override fun equals(other: Any?): Boolean =
        other is Line && start == other.start && end == other.end && width.equals(other.width) &&
            ascent.equals(other.ascent) && descent.equals(other.descent) && baseline.equals(other.baseline)

    override fun hashCode(): Int {
        var result = start
        result = 31 * result + end
        result = 31 * result + width.hashCode()
        result = 31 * result + ascent.hashCode()
        result = 31 * result + descent.hashCode()
        result = 31 * result + baseline.hashCode()
        return result
    }

    override fun toString(): String =
        "Line(start=$start, end=$end, width=$width, ascent=$ascent, descent=$descent, baseline=$baseline)"
}
