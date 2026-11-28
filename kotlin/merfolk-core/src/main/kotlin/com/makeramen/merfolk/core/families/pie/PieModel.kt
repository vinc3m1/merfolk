package com.makeramen.merfolk.core

// The pie chart model: preview tier. Port changes line by line to PieModel.swift.
//
// The fields are Mermaid 12.2.0's PieDB (diagrams/pie/pieDb.ts) and the common database: the
// sections in insertion order (a label given twice keeps its first value), `showData`, the diagram
// title set by a `title` statement, `accTitle` and `accDescr`; and the renderer's `pie:` settings
// (`textPosition`, `donutHole`, `legendPosition`, `highlightSlice`) as the source's frontmatter or
// directives give them.

/** Where Mermaid's pie renderer puts the legend (`pie.legendPosition`; `right` by default). */
@MerfolkPreview
public enum class PieLegendPosition {
    TOP,
    BOTTOM,
    LEFT,
    RIGHT,
    CENTER,
    ;

    /** The config value: `top`, `bottom`, `left`, `right`, `center`. */
    public val configName: String get() = name.lowercase()
}

/**
 * One section: its [label] (the string's text after Langium's escapes: `\"` is `"`, `\n` a line
 * break), its [value] (JavaScript's `Number` of the source digits: `-0` stays negative zero, a
 * number past the largest double is infinite), [elementId] (`node:` + label) and the [range] of its
 * statement.
 */
@MerfolkPreview
public class PieSection internal constructor(
    public val label: String,
    public val value: Double,
    public val elementId: String,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is PieSection && label == other.label && value.toRawBits() == other.value.toRawBits() &&
            elementId == other.elementId && range == other.range

    override fun hashCode(): Int {
        var result = label.hashCode()
        result = 31 * result + value.toRawBits().hashCode()
        result = 31 * result + elementId.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "PieSection($elementId, ${JsNumber.string(value)}, $range)"
}

/**
 * A pie chart (`pie`): its [sections] as Mermaid 12.2.0's PieDB holds them, [showData] (`pie
 * showData`: the legend shows each value), the [title] of a `title` statement (the last one; null
 * for none or an empty one), `accTitle`, `accDescr`, the frontmatter title ([frontmatterTitle],
 * which Mermaid's render draws when no `title` statement gives one), the `pie:` settings and the
 * source's `themeVariables`. [textPosition] and [donutHole] are as written: the scene applies
 * Mermaid's rules (a hole only from above 0 to 0.9).
 */
@MerfolkPreview
public class PieModel internal constructor(
    public val sections: List<PieSection>,
    public val showData: Boolean = false,
    public val title: String? = null,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val frontmatterTitle: String? = null,
    public val textPosition: Double = DEFAULT_TEXT_POSITION,
    public val donutHole: Double = 0.0,
    public val legendPosition: PieLegendPosition = PieLegendPosition.RIGHT,
    public val highlightSlice: String = "",
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    /** Pie charts have no direction. */
    override val direction: FlowDirection? get() = null

    /** True with no section and no title: nothing but the empty circle to draw. */
    override val isEmpty: Boolean
        get() = sections.isEmpty() && title == null && frontmatterTitle == null

    /** The title the chart draws: the `title` statement's, else the frontmatter's. */
    public val drawnTitle: String?
        get() = title ?: frontmatterTitle

    override fun equals(other: Any?): Boolean =
        other is PieModel && sections == other.sections && showData == other.showData && title == other.title &&
            accTitle == other.accTitle && accDescr == other.accDescr && frontmatterTitle == other.frontmatterTitle &&
            textPosition.toRawBits() == other.textPosition.toRawBits() && donutHole.toRawBits() == other.donutHole.toRawBits() &&
            legendPosition == other.legendPosition && highlightSlice == other.highlightSlice && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = sections.hashCode()
        result = 31 * result + showData.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + textPosition.toRawBits().hashCode()
        result = 31 * result + donutHole.toRawBits().hashCode()
        result = 31 * result + legendPosition.hashCode()
        result = 31 * result + highlightSlice.hashCode()
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "PieModel(sections=$sections" + (if (showData) ", showData" else "") +
        (if (title == null) "" else ", title=$title") + ")"

    internal companion object {
        /** `pie.textPosition`'s default: the labels three quarters of the way out. */
        const val DEFAULT_TEXT_POSITION: Double = 0.75
    }
}
