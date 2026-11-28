package com.makeramen.merfolk.android

import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.MerfolkPreview
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import java.util.TimeZone

/**
 * Whether a view lays a diagram out for the width it has (the adaptive planner's first tier: layout
 * strategy doc, section 4.2). Mirrored by MerfolkUIKit's `MermaidAdaptation`.
 */
public enum class MermaidAdaptation {
    /**
     * Fits the view's width at readable size, and only as far as needed: Pele's tighter spacing,
     * long labels wrapped narrower, and a left-to-right (or right-to-left) flowchart drawn top to
     * bottom (or bottom to top) when that is what makes it fit; a sequence diagram without its
     * bottom row of participants (the top row stays in sight while it scrolls), wrapped and packed
     * closer; a Gantt chart on a phone with its task names in a column that stays in sight while the
     * timeline scrolls sideways. Node and edge sets, labels, shapes, subgraphs and the directions
     * written inside them never change. The default.
     */
    ADAPTIVE,

    /** As the source asks, at any width: a wide diagram pans ([MermaidFit.READABLE]) or shrinks ([MermaidFit.WIDTH]). */
    AS_AUTHORED,

    /**
     * A sequence diagram as a transcript: its participants, then one row per message (`Alice → Bob:
     * Hello`), notes in place and blocks as indented sections, wrapped to the view's width. Other
     * diagrams are drawn as with [ADAPTIVE].
     */
    TRANSCRIPT,
}

/**
 * One change the adaptive layout made to fit a view's width, in [MermaidDiagram.adaptations].
 * Mirrored by MerfolkUIKit's `MermaidAdaptationKind`; later tiers add more.
 *
 * @property id the core's name for it, as in the conformance fixtures' adaptation reports.
 */
public enum class MermaidAdaptationKind(public val id: String) {
    /** Pele's tighter spacing: nodes and ranks closer together, subgraphs padded less; sequence participants closer and narrower. */
    COMPACT_SPACING("compactSpacing"),

    /** Long node and edge labels (a sequence diagram's messages, notes and names) wrapped onto more, narrower lines. */
    WRAP_LABELS("wrapLabels"),

    /** Nodes narrower than Mermaid's 120-point minimum, down to the wrap width. */
    NARROW_NODES("narrowNodes"),

    /** A left-to-right flowchart drawn top to bottom, or right-to-left bottom to top. */
    FLIP_DIRECTION("flipDirection"),

    /** A sequence diagram without its bottom row of participants: the top row stays in sight instead. */
    HIDE_FOOTER("hideFooter"),

    /** A pie chart's legend below the pie instead of beside it; a radar chart's legend below the chart. */
    LEGEND_BELOW("legendBelow"),
    /** A Gantt chart's task names in a column that stays in sight while its timeline, wider than the view, scrolls sideways. */
    PINNED_COLUMN("pinnedColumn"),

    /** A user journey's tasks stacked as cards down the width, each with its face and people. */
    STACK_TASKS("stackTasks"),

    /**
     * A chart drawn as wide as the view: a quadrant chart with its plot square and its labels wrapped, an
     * XY chart with crowded x-axis labels turned, a radar chart with its radius fitted to its labels, a
     * Sankey diagram with its labels wrapped between the columns.
     */
    FIT_CHART("fitChart"),

    /** A block diagram's grids laid out fewer columns wide, down to one, so its blocks stack down the view. */
    REFLOW_COLUMNS("reflowColumns"),
    /** A packet diagram's fields in rows of fewer bits, so the rows fit the view. */
    SPLIT_ROWS("splitRows"),

    /** An architecture diagram's grid turned across its diagonal, so a row of services runs down. */
    TURN_GRID("turnGrid"),
    /** A kanban board's columns folded into rows as wide as the view: on a phone, one column after another. */
    STACK_COLUMNS("stackColumns"),
    /** A C4 diagram's elements wrapped into rows as wide as the view, its boundaries one to a row with tighter margins. */
    WRAP_ROWS("wrapRows"),
    ;

    public companion object {
        /** The kind named [id], or null for a name this version does not know. */
        @JvmStatic
        public fun of(id: String): MermaidAdaptationKind? = values().firstOrNull { it.id == id }
    }
}

/**
 * What a view's width asks of the layout: its width class, the adaptation and the readable fit's
 * smallest text size; and the host's clock, for a Gantt chart ([withClock]). Values for widths in one
 * class are equal, so a small resize renders nothing new (native architecture doc, section 9). Views
 * make one per render; hosts that hoist the Compose state pass one to `rememberMermaidState`.
 *
 * Preview tier (`@MerfolkPreview`): for hosts that hoist the Compose state; it may change in a minor release.
 */
@MerfolkPreview
public class MermaidLayoutTarget private constructor(
    internal val widthClass: WidthClass,
    internal val adaptive: Boolean,
    internal val minTextSize: Double,
    internal val transcript: Boolean = false,
    /** The core's clock: local wall-clock milliseconds since 1970-01-01T00:00, or null for none. */
    internal val now: Double? = null,
) {
    /** The width class planned for, such as `w320`, or `unbounded` (as authored). */
    public val widthClassName: String get() = widthClass.name

    /** The core's policy. */
    internal val policy: LayoutPolicy
        get() = when {
            transcript -> LayoutPolicy.TRANSCRIPT
            adaptive -> LayoutPolicy.ADAPTIVE
            else -> LayoutPolicy.AS_AUTHORED
        }

    /** The core's viewport; [streaming] holds a flip until the source is complete. */
    internal fun viewport(streaming: Boolean): Viewport = Viewport(widthClass, minTextSize, streaming)

    /**
     * This target with the host's clock, for a Gantt chart: the today line at [epochMillis] (as
     * `System.currentTimeMillis()` gives it) read in [zone], and that day for what Mermaid takes from
     * today (a task after an id that does not exist, date fields the `dateFormat` leaves out). Null,
     * the default, draws no today line and takes 1970-01-01. merfolk never reads the clock itself, so a
     * chart draws the same until the host passes a new time. Other diagrams ignore it.
     */
    @JvmOverloads
    public fun withClock(epochMillis: Long?, zone: TimeZone = TimeZone.getDefault()): MermaidLayoutTarget {
        val local = epochMillis?.let { (it + zone.getOffset(it)).toDouble() }
        return if (local == now) this else MermaidLayoutTarget(widthClass, adaptive, minTextSize, transcript, local)
    }

    /** This target without the clock: the key for a diagram that does not read it. */
    internal fun withoutClock(): MermaidLayoutTarget = if (now == null) this else MermaidLayoutTarget(widthClass, adaptive, minTextSize, transcript)

    override fun equals(other: Any?): Boolean =
        other is MermaidLayoutTarget && widthClass == other.widthClass && adaptive == other.adaptive && minTextSize == other.minTextSize &&
            transcript == other.transcript && now == other.now

    override fun hashCode(): Int {
        var result = widthClass.hashCode()
        result = 31 * result + adaptive.hashCode()
        result = 31 * result + minTextSize.hashCode()
        result = 31 * result + transcript.hashCode()
        result = 31 * result + now.hashCode()
        return result
    }

    override fun toString(): String {
        val base = when {
            transcript -> "transcript, $widthClassName"
            adaptive -> "$widthClassName, minTextSize=$minTextSize"
            else -> "asAuthored"
        }
        return if (now == null) "MermaidLayoutTarget($base)" else "MermaidLayoutTarget($base, now=${now.toLong()})"
    }

    public companion object {
        /** No width to fit: the layout the source asks for. */
        @JvmField
        public val AS_AUTHORED: MermaidLayoutTarget = MermaidLayoutTarget(WidthClass.UNBOUNDED, false, 0.0)

        /**
         * For a view whose content is [widthDp] dp wide (infinite when it can grow sideways), laid out
         * per [adaptation], readable when body text is at least [minTextSize] (`MermaidZoom.minTextSize`).
         * [AS_AUTHORED] when nothing could adapt: the adaptation is off, the width unbounded, or any
         * text size is readable. A transcript is laid out for the width class, or for a phone's width
         * when the width is unbounded.
         */
        @JvmStatic
        @JvmOverloads
        public fun of(widthDp: Double, adaptation: MermaidAdaptation, minTextSize: Double = Viewport.DEFAULT_MIN_TEXT_SIZE): MermaidLayoutTarget {
            if (adaptation == MermaidAdaptation.AS_AUTHORED) return AS_AUTHORED
            val widthClass = WidthClass.of(widthDp)
            if (adaptation == MermaidAdaptation.TRANSCRIPT) {
                val readable = if (minTextSize > 0.0) minTextSize else Viewport.DEFAULT_MIN_TEXT_SIZE
                return MermaidLayoutTarget(widthClass, widthClass.isBounded, readable, true)
            }
            if (!widthClass.isBounded || !(minTextSize > 0.0)) return AS_AUTHORED
            return MermaidLayoutTarget(widthClass, true, minTextSize)
        }
    }
}
