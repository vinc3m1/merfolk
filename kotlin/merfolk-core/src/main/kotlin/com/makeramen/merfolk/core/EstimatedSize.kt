package com.makeramen.merfolk.core

// The size guess for placeholders: stable tier (EstimatedSize, Merfolk.estimatedSize); the
// model-based entry point is preview. Port changes line by line to EstimatedSize.swift.
// Arithmetic only (+ - * /), so Kotlin and Swift agree to the bit.

/**
 * A guessed diagram size in points, before any text is measured (native architecture doc,
 * section 8, "Before layout"). Zero for nothing to draw.
 *
 * The guess uses only counts and the direction, with neo-lite's metrics: every node is a one-line
 * rectangle at its minimum width (152 × 41.5), nodes are packed into ranks of
 * `1 + (nodes - 1) / 6` (integer division) side by side, ranks are `rankSpacing` (48) apart plus
 * room for edge labels in proportion to the labelled edges (17.5 for TB and BT, 60 for LR and RL),
 * nodes in a rank `nodeSpacing` (40) apart, and `diagramPadding` (8) on every side.
 *
 * For a view that adapts the layout to its width ([LayoutPolicy.ADAPTIVE]), the guess follows the
 * planner's ladder without measuring anything, each rung only when the one before is wider than the
 * width class's budget: Pele's tight spacing (half the node spacing, three quarters of the rank
 * spacing); then nodes narrower, as wrapped labels make them, just enough to fit (2 points under the
 * budget, as wrap widths aim) but never below the planner's wrap floor of 5 ems; then, for a
 * top-level `LR` or `RL` flowchart the planner may turn, running down (`TB` or `BT`) with tight
 * spacing, and then narrower too. Otherwise the narrowest guess across: as the planner, the guess
 * turns only when that makes it fit. Nodes stay one line tall.
 */
public class EstimatedSize(public val width: Double, public val height: Double) {
    /**
     * This size fitted to [width] as views fit diagrams: scaled down to fit, never up. An infinite or
     * larger [width] keeps the size; a negative or NaN one gives zero.
     */
    public fun fitted(width: Double): EstimatedSize {
        if (!(width >= 0.0)) return ZERO
        if (this.width <= width) return this
        return EstimatedSize(width, height * width / this.width)
    }

    override fun equals(other: Any?): Boolean =
        other is EstimatedSize && width.equals(other.width) && height.equals(other.height)

    override fun hashCode(): Int = 31 * width.hashCode() + height.hashCode()

    override fun toString(): String = "EstimatedSize($width × $height)"

    public companion object {
        /** Nothing to draw. */
        public val ZERO: EstimatedSize = EstimatedSize(0.0, 0.0)

        /** The natural-size guess for [model] (no width limit, as authored); [ZERO] for none or no nodes. */
        @MerfolkPreview
        public fun of(model: DiagramModel?): EstimatedSize = of(model, Viewport.UNBOUNDED, LayoutPolicy.AS_AUTHORED)

        /**
         * The guess for [model] laid out for [viewport] under [policy], before it is fitted to a width:
         * as authored, or with [LayoutPolicy.ADAPTIVE] following the planner's spacing and flip rungs
         * (see the class). [ZERO] for none or no nodes.
         */
        @MerfolkInternal
        public fun of(model: DiagramModel?, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
            if (model == null) return ZERO
            return Families.estimate(model, viewport, policy)
        }

        /** [of] for a flowchart: the guess the class describes. */
        internal fun ofFlowchart(flowchart: FlowchartModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
            if (flowchart.nodes.isEmpty()) return ZERO
            val m = Theme.NEO_LITE.metrics
            val normal = LayoutSpacing.of(m)
            val authored = guess(flowchart, flowchart.direction, normal, m.nodeLabelMinWidth)
            // A transcript is a sequence diagram's; a flowchart asked for one draws adaptive.
            if (policy == LayoutPolicy.AS_AUTHORED) return authored
            val budget = viewport.budget(m.fontSize)
            if (authored.width <= budget) return authored
            val compact = normal.compact()
            val tight = guess(flowchart, flowchart.direction, compact, m.nodeLabelMinWidth)
            if (tight.width <= budget) return tight
            val narrow = narrowed(flowchart, flowchart.direction, compact, budget)
            if (narrow.width <= budget) return narrow
            val across = flowchart.direction == FlowDirection.LR || flowchart.direction == FlowDirection.RL
            if (!across || LayoutFlowchart.ownDirectionFollowsTop(flowchart)) return narrow
            val down = if (flowchart.direction == FlowDirection.RL) FlowDirection.BT else FlowDirection.TB
            val turned = guess(flowchart, down, compact, m.nodeLabelMinWidth)
            if (turned.width <= budget) return turned
            val turnedNarrow = narrowed(flowchart, down, compact, budget)
            return if (turnedNarrow.width <= budget) turnedNarrow else narrow
        }

        /**
         * The guess for [flowchart] in [direction] with [spacing] and node labels as wide as fits
         * 2 points under [budget], between the wrap floor (5 ems) and the minimum label width.
         */
        private fun narrowed(flowchart: FlowchartModel, direction: FlowDirection, spacing: LayoutSpacing, budget: Double): EstimatedSize {
            val m = Theme.NEO_LITE.metrics
            val floor = m.fontSize * PlannerAdapt.WRAP_FLOOR_EM
            val atFloor = guess(flowchart, direction, spacing, floor)
            val atMin = guess(flowchart, direction, spacing, m.nodeLabelMinWidth)
            // The width grows by the same amount for each point of label width: solve for the target.
            val perPoint = (atMin.width - atFloor.width) / (m.nodeLabelMinWidth - floor)
            var label = floor + (budget - PlannerAdapt.WRAP_MARGIN - atFloor.width) / perPoint
            if (label < floor) label = floor
            if (label > m.nodeLabelMinWidth) label = m.nodeLabelMinWidth
            return guess(flowchart, direction, spacing, label)
        }

        /** The guess for [flowchart] drawn in [direction] with [spacing] and node labels [labelWidth] wide. */
        private fun guess(flowchart: FlowchartModel, direction: FlowDirection, spacing: LayoutSpacing, labelWidth: Double): EstimatedSize {
            val n = flowchart.nodes.size
            val e = flowchart.edges.size
            var labelled = 0
            for (edge in flowchart.edges) if (edge.label != null) labelled++
            val m = Theme.NEO_LITE.metrics
            val nodeWidth = labelWidth + m.rectPaddingX * 2.0
            val lineHeight = m.fontSize * 1.25
            val nodeHeight = lineHeight + m.rectPaddingY * 2.0
            val breadth = 1 + (n - 1) / 6
            val ranks = (n + breadth - 1) / breadth
            val horizontal = direction == FlowDirection.LR || direction == FlowDirection.RL
            val labelRoom = if (horizontal) m.nodeLabelMinWidth / 2.0 else lineHeight
            val share = if (e == 0) 0.0 else labelled.toDouble() / e.toDouble()
            val rankGap = spacing.rankSpacing + labelRoom * share
            val pad = m.diagramPadding * 2.0
            val across = breadth.toDouble()
            val along = ranks.toDouble()
            return if (horizontal) {
                EstimatedSize(
                    pad + along * nodeWidth + (along - 1.0) * rankGap,
                    pad + across * nodeHeight + (across - 1.0) * spacing.nodeSpacing,
                )
            } else {
                EstimatedSize(
                    pad + across * nodeWidth + (across - 1.0) * spacing.nodeSpacing,
                    pad + along * nodeHeight + (along - 1.0) * rankGap,
                )
            }
        }
    }
}
