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
 * `1 + (nodes - 1) / 6` (integer division) side by side, ranks are `rankSpacing` (50) apart plus
 * room for edge labels in proportion to the labelled edges (17.5 for TB and BT, 60 for LR and RL),
 * nodes in a rank `nodeSpacing` (50) apart, and `diagramPadding` (8) on every side.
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

        /** The natural-size guess for [model] (no width limit); [ZERO] for none or no nodes. */
        @MerfolkPreview
        public fun of(model: DiagramModel?): EstimatedSize {
            val flowchart = model as? FlowchartModel ?: return ZERO
            val n = flowchart.nodes.size
            if (n == 0) return ZERO
            val e = flowchart.edges.size
            var labelled = 0
            for (edge in flowchart.edges) if (edge.label != null) labelled++
            val m = Theme.NEO_LITE.metrics
            val nodeWidth = m.nodeLabelMinWidth + m.rectPaddingX * 2.0
            val lineHeight = m.fontSize * 1.25
            val nodeHeight = lineHeight + m.rectPaddingY * 2.0
            val breadth = 1 + (n - 1) / 6
            val ranks = (n + breadth - 1) / breadth
            val horizontal = flowchart.direction == FlowDirection.LR || flowchart.direction == FlowDirection.RL
            val labelRoom = if (horizontal) m.nodeLabelMinWidth / 2.0 else lineHeight
            val share = if (e == 0) 0.0 else labelled.toDouble() / e.toDouble()
            val rankGap = m.rankSpacing + labelRoom * share
            val pad = m.diagramPadding * 2.0
            val across = breadth.toDouble()
            val along = ranks.toDouble()
            return if (horizontal) {
                EstimatedSize(
                    pad + along * nodeWidth + (along - 1.0) * rankGap,
                    pad + across * nodeHeight + (across - 1.0) * m.nodeSpacing,
                )
            } else {
                EstimatedSize(
                    pad + across * nodeWidth + (across - 1.0) * m.nodeSpacing,
                    pad + along * nodeHeight + (along - 1.0) * rankGap,
                )
            }
        }
    }
}
