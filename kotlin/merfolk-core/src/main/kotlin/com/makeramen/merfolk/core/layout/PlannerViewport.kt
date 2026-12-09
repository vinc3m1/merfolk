package com.makeramen.merfolk.core

// The planner's inputs for phone fit: internal tier. Port changes line by line to PlannerViewport.swift.
//
// Layout strategy doc, section 4.2, and native architecture doc, sections 5 and 9: the adaptive
// planner is pure. It sees the view's width only as a width class, so a small resize is a cache hit,
// and its memory (hysteresis) is the prior decision the view passes back, an explicit cache-key part.

/** Whether the planner may adapt the layout to the viewport. */
@MerfolkInternal
public enum class LayoutPolicy {
    /** Lay out as the source asks, at any width. Editors, export and conformance. */
    AS_AUTHORED,

    /**
     * Tier 1 (layout strategy doc, section 4.2): tighter spacing, labels wrapped narrower, and a
     * top-level left-to-right or right-to-left flowchart turned to run down, each only when the
     * diagram does not fit at readable size otherwise. Every adaptation is in the report.
     */
    ADAPTIVE,

    /**
     * A sequence diagram as a transcript (layout strategy doc, section 4.2, outline mode): one row per
     * message, `Alice → Bob: Hello`, with the participants first, notes in place and blocks as
     * indented sections, wrapped to the viewport's width. Other families draw as [ADAPTIVE].
     */
    TRANSCRIPT,
}

/**
 * A band of view widths the planner treats alike. It plans for the band's [floor], the narrowest
 * width in it, so a diagram that fits there fits anywhere in the band, and resizing within a band
 * is only a scale (native architecture doc, section 9). Bands are about 10% apart: a phone's
 * content width of 358 points is in [of] (358) = `w320`.
 */
@MerfolkInternal
public class WidthClass private constructor(
    /** The width the planner plans for, in points; [Double.POSITIVE_INFINITY] for [UNBOUNDED]. */
    public val floor: Double,
) {
    /** False for [UNBOUNDED]: no width to fit, so nothing to adapt. */
    public val isBounded: Boolean get() = floor != Double.POSITIVE_INFINITY

    /** `w` and the floor in whole points (`w320`), or `unbounded`. */
    public val name: String get() = if (isBounded) "w" + floor.toInt() else "unbounded"

    override fun equals(other: Any?): Boolean = other is WidthClass && floor == other.floor

    override fun hashCode(): Int = floor.hashCode()

    override fun toString(): String = name

    public companion object {
        /** Each band's floor, in points, narrowest first. */
        private val FLOORS = doubleArrayOf(
            160.0, 200.0, 240.0, 280.0, 320.0, 360.0, 400.0, 440.0, 480.0, 540.0, 600.0, 660.0,
            720.0, 800.0, 900.0, 1000.0, 1120.0, 1280.0, 1440.0, 1600.0, 1800.0, 2048.0,
        )

        /** No width limit: a view that can grow sideways, or a width not known yet. */
        @JvmField
        public val UNBOUNDED: WidthClass = WidthClass(Double.POSITIVE_INFINITY)

        /** Every bounded class, narrowest first. */
        @JvmStatic
        public fun all(): List<WidthClass> {
            val result = ArrayList<WidthClass>(FLOORS.size)
            for (f in FLOORS) result.add(WidthClass(f))
            return result
        }

        /**
         * The class of a view [width] points wide: the band whose floor is the largest at or below
         * it. Narrower than the first floor is the first band; infinite or not a number is [UNBOUNDED].
         */
        @JvmStatic
        public fun of(width: Double): WidthClass {
            if (width.isNaN() || width == Double.POSITIVE_INFINITY) return UNBOUNDED
            var floor = FLOORS[0]
            for (f in FLOORS) {
                if (f <= width) floor = f
            }
            return WidthClass(floor)
        }
    }
}

/**
 * What the planner knows about the view: a plain value, no handles to earlier layouts.
 *
 * @property widthClass the class of the width the diagram may take.
 * @property minTextSize the readable fit's smallest body text, in points (11 by default, as the
 *   views' readable fit): the diagram fits when it is at most `floor * fontSize / minTextSize` wide,
 *   so fitting it to the width keeps text at least this size. 0 or less: any size fits.
 * @property streaming the source is still arriving. A direction flip, once made, then holds until
 *   the source is complete (layout strategy doc, section 4.5).
 */
@MerfolkInternal
public class Viewport(
    public val widthClass: WidthClass,
    public val minTextSize: Double = DEFAULT_MIN_TEXT_SIZE,
    public val streaming: Boolean = false,
) {
    /**
     * The widest layout that fits [widthClass] with body text of [fontSize] at least [minTextSize]:
     * the floor over the readable zoom (`minTextSize / fontSize`, at most 1). Infinite when the
     * class is unbounded or any size is readable.
     */
    public fun budget(fontSize: Double): Double {
        if (!widthClass.isBounded || !(minTextSize > 0.0) || !(fontSize > 0.0)) return Double.POSITIVE_INFINITY
        var zoom = minTextSize / fontSize
        if (zoom > 1.0) zoom = 1.0
        return widthClass.floor / zoom
    }

    override fun equals(other: Any?): Boolean =
        other is Viewport && widthClass == other.widthClass && minTextSize == other.minTextSize && streaming == other.streaming

    override fun hashCode(): Int {
        var result = widthClass.hashCode()
        result = 31 * result + minTextSize.hashCode()
        result = 31 * result + streaming.hashCode()
        return result
    }

    override fun toString(): String = "Viewport($widthClass, minTextSize=$minTextSize, streaming=$streaming)"

    public companion object {
        /** The readable fit's default: Apple's and Material's smallest text size. */
        public const val DEFAULT_MIN_TEXT_SIZE: Double = 11.0

        /** No width limit. */
        @JvmField
        public val UNBOUNDED: Viewport = Viewport(WidthClass.UNBOUNDED)
    }
}

/**
 * The planner's choice that the view keeps and passes back as the prior decision next time
 * (hysteresis: layout strategy doc, section 4.2). Only the flip needs it: once turned, a diagram
 * turns back only when it fits with room to spare, and never while streaming ([FlipPolicy], the
 * rule every family that turns follows).
 */
@MerfolkInternal
public class AdaptationDecision(
    /**
     * The diagram was turned to fit: drawn down instead of across (a mindmap as an outline), or an
     * architecture diagram's grid turned across its diagonal ([FlipPolicy.canFlip]).
     */
    public val flipped: Boolean,
) {
    override fun equals(other: Any?): Boolean = other is AdaptationDecision && flipped == other.flipped

    override fun hashCode(): Int = flipped.hashCode()

    override fun toString(): String = "AdaptationDecision(flipped=$flipped)"

    public companion object {
        @JvmField
        public val NONE: AdaptationDecision = AdaptationDecision(false)

        @JvmField
        public val FLIPPED: AdaptationDecision = AdaptationDecision(true)
    }
}

/** The names of the adaptations in [AdaptationReport.adaptations], in the order the planner tries them. */
@MerfolkInternal
public object Adaptations {
    /** Pele's tight spacing: half the node spacing, three quarters of the rank spacing, cluster padding 12. */
    public const val COMPACT_SPACING: String = "compactSpacing"

    /** Long node and edge labels wrapped narrower ([AdaptationReport.wrapWidth]), with balanced lines. */
    public const val WRAP_LABELS: String = "wrapLabels"

    /**
     * Nodes narrower than Mermaid's 120-point minimum width inside, down to the wrap width
     * ([AdaptationReport.wrapWidth]), whether or not their labels were wrapped.
     */
    public const val NARROW_NODES: String = "narrowNodes"

    /** A top-level LR flowchart drawn TB, or RL drawn BT ([AdaptationReport.direction]). */
    public const val FLIP_DIRECTION: String = "flipDirection"

    /**
     * A sequence diagram drawn without the participants' bottom row (Mermaid's `mirrorActors`): the
     * view keeps the top row in sight instead ([Scene.stickyHeader]).
     */
    public const val HIDE_FOOTER: String = "hideFooter"

    /**
     * A pie chart's legend drawn below the pie (Mermaid's `legendPosition: bottom`) where it was
     * authored beside it, so the chart is about as wide as the pie alone; a fitted radar chart's legend
     * below the chart instead of at its top right.
     */
    public const val LEGEND_BELOW: String = "legendBelow"

    /**
     * A Gantt chart drawn for a phone: the task names in a column at the left that the view keeps in
     * sight while the timeline scrolls sideways ([Scene.stickyColumn]), the time axis at the top
     * ([Scene.stickyHeader]) and a section's name on a row of its own.
     */
    public const val PINNED_COLUMN: String = "pinnedColumn"

    /** A user journey's tasks stacked as cards down the width, each with its face and people, instead of Mermaid's row. */
    public const val STACK_TASKS: String = "stackTasks"

    /**
     * A chart drawn as wide as the width class, its text sizes kept: a quadrant chart instead of Mermaid's
     * 500 points, an XY chart instead of its 700 (crowded x-axis labels turned), a radar chart instead of
     * its 700 (the radius as large as its labels leave room for), a Sankey diagram instead of its 600 (its
     * labels wrapped between the columns and the chart taller to hold them), an info diagram on the left
     * half of its 400 points, which holds its text, a treemap instead of its 1000 (taller, so its tiles
     * keep their area).
     */
    public const val FIT_CHART: String = "fitChart"

    /** A block diagram's grids laid out fewer columns wide, down to one, so the blocks stack down the width. */
    public const val REFLOW_COLUMNS: String = "reflowColumns"
    /** A packet diagram's fields packed into rows of fewer bits (a whole fraction of `bitsPerRow`), so the rows fit the width. */
    public const val SPLIT_ROWS: String = "splitRows"

    /**
     * An architecture diagram's grid turned across its diagonal, so a row of services runs down: each
     * edge keeps the sides it joins, turned with the grid (left and top swap, right and bottom).
     */
    public const val TURN_GRID: String = "turnGrid"
    /** A kanban board's columns folded into rows of as many as fit the width, each as wide as its row allows, instead of Mermaid's one row. */
    public const val STACK_COLUMNS: String = "stackColumns"
    /**
     * A C4 diagram laid out for the width class: Mermaid's rows of elements wrapped at its floor, one
     * boundary to a row, tighter margins, narrower elements where nesting needs it.
     */
    public const val WRAP_ROWS: String = "wrapRows"
}
