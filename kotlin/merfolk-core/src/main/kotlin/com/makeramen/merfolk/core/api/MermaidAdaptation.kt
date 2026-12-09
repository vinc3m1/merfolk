package com.makeramen.merfolk.core

// Whether a view adapts a diagram's layout to its width, and what the adaptive layout changed: stable
// tier. Open values, so a new adaptation or a new kind of change is a new constant, never a breaking
// change. Port changes line by line to MermaidAdaptation.swift.

/**
 * Whether a view lays a diagram out for the width it has (the adaptive planner's first tier: layout
 * strategy doc, section 4.2).
 *
 * An open value, not an enum: a later version may add adaptations, so a `when` over it keeps an
 * `else` branch. Hosts use the constants; equal by [id].
 *
 * @property id the adaptation's name: `adaptive`, `asAuthored` or `transcript`.
 */
public class MermaidAdaptation private constructor(public val id: String) {
    override fun equals(other: Any?): Boolean = other is MermaidAdaptation && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = id

    public companion object {
        /**
         * Fits the view's width at readable size, and only as far as needed: Pele's tighter spacing,
         * long labels wrapped narrower, and a left-to-right (or right-to-left) flowchart drawn top to
         * bottom (or bottom to top) when that is what makes it fit; a sequence diagram without its
         * bottom row of participants (the top row stays in sight while it scrolls), wrapped and packed
         * closer; a Gantt chart on a phone with its task names in a column that stays in sight while the
         * timeline scrolls sideways. Node and edge sets, labels, shapes, subgraphs and the directions
         * written inside them never change. The default.
         */
        @JvmField
        public val ADAPTIVE: MermaidAdaptation = MermaidAdaptation("adaptive")

        /** As the source asks, at any width: a wide diagram pans ([MermaidFit.READABLE]) or shrinks ([MermaidFit.WIDTH]). */
        @JvmField
        public val AS_AUTHORED: MermaidAdaptation = MermaidAdaptation("asAuthored")

        /**
         * A sequence diagram as a transcript: its participants, then one row per message (`Alice → Bob:
         * Hello`), notes in place and blocks as indented sections, wrapped to the view's width. Other
         * diagrams are drawn as with [ADAPTIVE].
         */
        @JvmField
        public val TRANSCRIPT: MermaidAdaptation = MermaidAdaptation("transcript")
    }
}

/**
 * One change the adaptive layout made to fit a view's width, in a diagram's `adaptations`: an open
 * value, so a later planner tier adds kinds without breaking hosts (keep an `else` branch).
 *
 * @property id the core's name for it, as in the conformance fixtures' adaptation reports.
 */
public class MermaidAdaptationKind(public val id: String) {
    override fun equals(other: Any?): Boolean = other is MermaidAdaptationKind && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = id

    public companion object {
        /** Pele's tighter spacing: nodes and ranks closer together, subgraphs padded less; sequence participants closer and narrower. */
        @JvmField
        public val COMPACT_SPACING: MermaidAdaptationKind = MermaidAdaptationKind("compactSpacing")

        /** Long node and edge labels (a sequence diagram's messages, notes and names) wrapped onto more, narrower lines. */
        @JvmField
        public val WRAP_LABELS: MermaidAdaptationKind = MermaidAdaptationKind("wrapLabels")

        /** Nodes narrower than Mermaid's 120-point minimum, down to the wrap width. */
        @JvmField
        public val NARROW_NODES: MermaidAdaptationKind = MermaidAdaptationKind("narrowNodes")

        /** A left-to-right flowchart drawn top to bottom, or right-to-left bottom to top. */
        @JvmField
        public val FLIP_DIRECTION: MermaidAdaptationKind = MermaidAdaptationKind("flipDirection")

        /** A sequence diagram without its bottom row of participants: the top row stays in sight instead. */
        @JvmField
        public val HIDE_FOOTER: MermaidAdaptationKind = MermaidAdaptationKind("hideFooter")

        /** A pie chart's legend below the pie instead of beside it; a radar chart's legend below the chart. */
        @JvmField
        public val LEGEND_BELOW: MermaidAdaptationKind = MermaidAdaptationKind("legendBelow")

        /** A Gantt chart's task names in a column that stays in sight while its timeline, wider than the view, scrolls sideways. */
        @JvmField
        public val PINNED_COLUMN: MermaidAdaptationKind = MermaidAdaptationKind("pinnedColumn")

        /** A user journey's tasks stacked as cards down the width, each with its face and people. */
        @JvmField
        public val STACK_TASKS: MermaidAdaptationKind = MermaidAdaptationKind("stackTasks")

        /**
         * A chart drawn as wide as the view: a quadrant chart with its plot square and its labels wrapped, an
         * XY chart with crowded x-axis labels turned, a radar chart with its radius fitted to its labels, a
         * Sankey diagram with its labels wrapped between the columns, an info diagram on the half of its canvas
         * that holds its text, a treemap taller so its tiles keep their size.
         */
        @JvmField
        public val FIT_CHART: MermaidAdaptationKind = MermaidAdaptationKind("fitChart")

        /** A block diagram's grids laid out fewer columns wide, down to one, so its blocks stack down the view. */
        @JvmField
        public val REFLOW_COLUMNS: MermaidAdaptationKind = MermaidAdaptationKind("reflowColumns")

        /** A packet diagram's fields in rows of fewer bits, so the rows fit the view. */
        @JvmField
        public val SPLIT_ROWS: MermaidAdaptationKind = MermaidAdaptationKind("splitRows")

        /** An architecture diagram's grid turned across its diagonal, so a row of services runs down. */
        @JvmField
        public val TURN_GRID: MermaidAdaptationKind = MermaidAdaptationKind("turnGrid")

        /** A kanban board's columns folded into rows as wide as the view: on a phone, one column after another. */
        @JvmField
        public val STACK_COLUMNS: MermaidAdaptationKind = MermaidAdaptationKind("stackColumns")

        /** A C4 diagram's elements wrapped into rows as wide as the view, its boundaries one to a row with tighter margins. */
        @JvmField
        public val WRAP_ROWS: MermaidAdaptationKind = MermaidAdaptationKind("wrapRows")

        /** Every kind this version knows, in the order the planner tries them. */
        @JvmField
        public val KNOWN: List<MermaidAdaptationKind> = listOf(
            COMPACT_SPACING,
            WRAP_LABELS,
            NARROW_NODES,
            FLIP_DIRECTION,
            HIDE_FOOTER,
            LEGEND_BELOW,
            PINNED_COLUMN,
            STACK_TASKS,
            FIT_CHART,
            REFLOW_COLUMNS,
            SPLIT_ROWS,
            TURN_GRID,
            STACK_COLUMNS,
            WRAP_ROWS,
        )

        /** The kind named [id]: one of [KNOWN], or a new value for a name this version does not know. */
        @JvmStatic
        public fun of(id: String): MermaidAdaptationKind = KNOWN.firstOrNull { it.id == id } ?: MermaidAdaptationKind(id)
    }
}
