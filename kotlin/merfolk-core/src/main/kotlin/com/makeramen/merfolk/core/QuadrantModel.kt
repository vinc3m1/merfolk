package com.makeramen.merfolk.core

// The quadrant chart model: preview tier. Port changes line by line to QuadrantModel.swift.
//
// The fields are what Mermaid 12.2.0's quadrant database (diagrams/quadrant-chart/quadrantDb.ts and
// its QuadrantBuilder) holds after a parse: the texts trimmed, points in source order (the builder
// holds them newest first, so Mermaid draws the first point on top), styles as parseStyles reads
// them, classDefs by name. Texts are as written, with Mermaid's entity placeholders turned back into
// the source's `#name;` (as the oracle's projection does).

/**
 * A point's styles (`radius: 10, color: #ff0000, stroke-color: #000, stroke-width: 2px`), as
 * Mermaid's parseStyles checks and keeps them: [radius] (`parseInt` of digits), [color] and
 * [strokeColor] (a hex colour, `#` optional, as written), [strokeWidth] (digits and `px`, as written);
 * null where not given.
 */
@MerfolkPreview
public class QuadrantStyle internal constructor(
    public val radius: Double?,
    public val color: String?,
    public val strokeColor: String?,
    public val strokeWidth: String?,
) {
    /** These styles over [base] (a class's): each one given here wins, as Mermaid merges them. */
    internal fun over(base: QuadrantStyle?): QuadrantStyle {
        if (base == null) return this
        return QuadrantStyle(radius ?: base.radius, color ?: base.color, strokeColor ?: base.strokeColor, strokeWidth ?: base.strokeWidth)
    }

    override fun equals(other: Any?): Boolean =
        other is QuadrantStyle && radius == other.radius && color == other.color && strokeColor == other.strokeColor &&
            strokeWidth == other.strokeWidth

    override fun hashCode(): Int {
        var result = radius?.hashCode() ?: 0
        result = 31 * result + (color?.hashCode() ?: 0)
        result = 31 * result + (strokeColor?.hashCode() ?: 0)
        result = 31 * result + (strokeWidth?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "QuadrantStyle(radius=$radius, color=$color, strokeColor=$strokeColor, strokeWidth=$strokeWidth)"

    internal companion object {
        val NONE = QuadrantStyle(null, null, null, null)
    }
}

/**
 * A point, `label:::class: [x, y] styles`: its [elementId] (`point:` + its index), [label] (trimmed),
 * [className] (empty for none), [x] and [y] (JavaScript's `Number()` of the coordinate written:
 * `0.5`, `1`, but `0x5` is 5 and `0,5` is NaN, as in Mermaid), its own [style], and the [range] of
 * the statement.
 */
@MerfolkPreview
public class QuadrantPoint internal constructor(
    public val elementId: String,
    public val label: String,
    public val className: String,
    public val x: Double,
    public val y: Double,
    public val style: QuadrantStyle,
    public val range: SourceRange,
) {
    override fun equals(other: Any?): Boolean =
        other is QuadrantPoint && elementId == other.elementId && label == other.label && className == other.className &&
            x.toBits() == other.x.toBits() && y.toBits() == other.y.toBits() && style == other.style && range == other.range

    override fun hashCode(): Int {
        var result = elementId.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + className.hashCode()
        result = 31 * result + x.toBits().hashCode()
        result = 31 * result + y.toBits().hashCode()
        result = 31 * result + style.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "QuadrantPoint($elementId, \"$label\", [$x, $y]" + (if (className.isEmpty()) "" else ", class=$className") + ")"
}

/** A `classDef name styles`: each name once, in first-definition order, with its last definition's [style]. */
@MerfolkPreview
public class QuadrantClassDef internal constructor(public val name: String, public val style: QuadrantStyle) {
    override fun equals(other: Any?): Boolean = other is QuadrantClassDef && name == other.name && style == other.style

    override fun hashCode(): Int = 31 * name.hashCode() + style.hashCode()

    override fun toString(): String = "QuadrantClassDef($name, $style)"
}

/**
 * A quadrant chart (`quadrantChart`): its `title` statement ([title]), the four quadrant labels
 * ([quadrants]: 1 top right, 2 top left, 3 bottom left, 4 bottom right; empty for none), the axis
 * labels (empty for none; `x-axis Low -->` leaves ` ⟶` on [xAxisLeft], as Mermaid does), the
 * [points] and [classDefs], `accTitle`, `accDescr`, the frontmatter `title` (drawn when there is no
 * `title` statement) and the source's `themeVariables`.
 */
@MerfolkPreview
public class QuadrantModel internal constructor(
    public val title: String?,
    public val quadrants: List<String>,
    public val xAxisLeft: String,
    public val xAxisRight: String,
    public val yAxisBottom: String,
    public val yAxisTop: String,
    public val points: List<QuadrantPoint>,
    public val classDefs: List<QuadrantClassDef>,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val frontmatterTitle: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    override val direction: FlowDirection?
        get() = null

    override val isEmpty: Boolean
        get() {
            if (points.isNotEmpty() || title != null || frontmatterTitle != null) return false
            if (xAxisLeft.isNotEmpty() || xAxisRight.isNotEmpty() || yAxisBottom.isNotEmpty() || yAxisTop.isNotEmpty()) return false
            for (q in quadrants) if (q.isNotEmpty()) return false
            return true
        }

    /** The title drawn: the `title` statement's, else the frontmatter's. */
    public val drawnTitle: String?
        get() = title ?: frontmatterTitle

    /** The class named [name], or null. */
    public fun classDef(name: String): QuadrantClassDef? {
        for (c in classDefs) if (c.name == name) return c
        return null
    }

    override fun equals(other: Any?): Boolean =
        other is QuadrantModel && title == other.title && quadrants == other.quadrants && xAxisLeft == other.xAxisLeft &&
            xAxisRight == other.xAxisRight && yAxisBottom == other.yAxisBottom && yAxisTop == other.yAxisTop &&
            points == other.points && classDefs == other.classDefs && accTitle == other.accTitle &&
            accDescr == other.accDescr && frontmatterTitle == other.frontmatterTitle && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = title?.hashCode() ?: 0
        result = 31 * result + quadrants.hashCode()
        result = 31 * result + xAxisLeft.hashCode()
        result = 31 * result + xAxisRight.hashCode()
        result = 31 * result + yAxisBottom.hashCode()
        result = 31 * result + yAxisTop.hashCode()
        result = 31 * result + points.hashCode()
        result = 31 * result + classDefs.hashCode()
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "QuadrantModel(title=$title, quadrants=$quadrants, points=$points)"
}
