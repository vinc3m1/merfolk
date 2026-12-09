package com.makeramen.merfolk.core

// The size guess for placeholders: stable tier (EstimatedSize, Merfolk.estimatedSize); the
// model-based entry point is preview, the text-based one (ofText) internal. Port changes line by
// line to EstimatedSize.swift.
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

        /** The most of a source [ofText] reads, in UTF-16 code units. */
        internal const val TEXT_SCAN_UNITS: Int = 8_192

        /** The longest a source is counted when [ofText] scales its statements: twice the core's own limit. */
        internal const val TEXT_COUNT_UNITS: Int = 100_000

        /** The width of every [ofText] guess: views fit a guess to their width, so a phone row keeps its height. */
        internal const val TEXT_WIDTH: Double = 320.0

        /**
         * A guess at the height [source] is drawn at in a phone's list row, from its text alone, before
         * it is parsed: what a view's placeholder shows on its first frame (list defaults design,
         * section 1). No parse, no allocation; it reads at most [TEXT_SCAN_UNITS] code units, so it is
         * cheap on the main thread whatever the source.
         *
         * The header (the first line that is not blank, a `%%` comment or directive, or in a leading
         * `---` frontmatter block) picks the diagram type by its first word, without regard to ASCII
         * case. The statements are the lines after it that are not blank or `%%`, plus one for each
         * part after a `;` (on the header's line too). The height is the type's base plus so much per
         * statement ([TEXT_PROFILES], fitted to the Mermaid corpus); the width is [TEXT_WIDTH]. A source
         * longer than the scan has its statements scaled by its length (counted up to
         * [TEXT_COUNT_UNITS]) over the scan. No statement is [ZERO], as the parse gives for a header alone.
         */
        @MerfolkInternal
        @JvmStatic
        public fun ofText(source: String): EstimatedSize = scanText(source)

        /**
         * The UTF-16 units [ofText] reads of [source], each read counted: its cost on a row's first
         * frame, counted rather than timed (`EstimatedSizeTest`, and RowHeightTests in Swift).
         */
        internal fun textReads(source: String): Int {
            val counted = CountedText(source)
            scanText(counted)
            return counted.reads
        }

        /** A text that counts how many times a unit of it is read. */
        private class CountedText(private val text: String) : CharSequence {
            var reads = 0
            override val length: Int get() = text.length

            override fun get(index: Int): Char {
                reads++
                return text[index]
            }

            override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = text.subSequence(startIndex, endIndex)
        }

        /** [ofText] over any text, so [textReads] can count what it reads. */
        private fun scanText(source: CharSequence): EstimatedSize {
            val length = if (source.length < TEXT_COUNT_UNITS) source.length else TEXT_COUNT_UNITS
            val end = if (length < TEXT_SCAN_UNITS) length else TEXT_SCAN_UNITS
            var profile = TEXT_GENERAL
            var sawHeader = false
            // 0: a frontmatter block may start; 1: inside one; 2: none, or past it.
            var frontmatter = 0
            var statements = 0L
            var i = 0
            while (i < end) {
                var e = i
                while (e < end && source[e] != '\n') e++
                var s = i
                i = e + 1
                while (s < e && isTextBlank(source[s])) s++
                while (e > s && isTextBlank(source[e - 1])) e--
                if (s == e) continue
                if (!sawHeader) {
                    val dashes = e - s == 3 && source[s] == '-' && source[s + 1] == '-' && source[s + 2] == '-'
                    if (frontmatter == 1) {
                        if (dashes) frontmatter = 2
                        continue
                    }
                    if (frontmatter == 0 && dashes) {
                        frontmatter = 1
                        continue
                    }
                    frontmatter = 2
                    if (isTextComment(source, s, e)) continue
                    var k = s
                    while (k < e && isTextWordUnit(source[k])) k++
                    profile = textProfile(source, s, k)
                    sawHeader = true
                    statements += textParts(source, k, e)
                    continue
                }
                if (isTextComment(source, s, e)) continue
                statements += 1L + textParts(source, s, e)
            }
            if (statements == 0L) return ZERO
            if (end < length) statements = statements * length / end
            return EstimatedSize(TEXT_WIDTH, profile.base + profile.perStatement * statements.toDouble())
        }

        /** A diagram type's text guess: [base] points plus [perStatement] for each statement. */
        internal class TextProfile(val keywords: List<String>, val base: Double, val perStatement: Double)

        /** For a header word no type has. */
        internal val TEXT_GENERAL: TextProfile = TextProfile(emptyList(), 84.0, 24.0)

        /**
         * Each type's header words (lower case) and guess, fitted to the drawn heights of the 4,931
         * Mermaid corpus sources that lay out, in a 360-point row with the readable fit (list defaults
         * design, section 1).
         */
        internal val TEXT_PROFILES: List<TextProfile> = listOf(
            TextProfile(listOf("graph", "flowchart", "flowchart-elk"), 128.0, 20.0),
            TextProfile(listOf("sequencediagram"), 112.0, 34.0),
            TextProfile(listOf("statediagram", "statediagram-v2"), 64.0, 26.0),
            TextProfile(listOf("classdiagram", "classdiagram-v2"), 20.0, 27.0),
            TextProfile(listOf("erdiagram"), 68.0, 26.0),
            TextProfile(listOf("pie"), 352.0, 11.0),
            TextProfile(listOf("gantt"), 48.0, 18.0),
            TextProfile(listOf("mindmap"), 20.0, 41.0),
            TextProfile(listOf("timeline"), 0.0, 61.0),
            TextProfile(listOf("gitgraph"), 76.0, 16.0),
            TextProfile(listOf("journey"), 0.0, 64.0),
            TextProfile(listOf("quadrantchart"), 356.0, 6.0),
            TextProfile(listOf("xychart", "xychart-beta"), 500.0, 0.0),
            TextProfile(listOf("radar-beta"), 384.0, 0.0),
            TextProfile(listOf("sankey", "sankey-beta"), 400.0, 0.0),
            TextProfile(listOf("block", "block-beta"), 36.0, 14.0),
            TextProfile(listOf("packet", "packet-beta"), 16.0, 62.0),
            TextProfile(listOf("architecture-beta"), 108.0, 25.0),
            TextProfile(listOf("kanban"), 32.0, 38.0),
            TextProfile(listOf("requirementdiagram"), 0.0, 21.0),
            TextProfile(listOf("c4context", "c4container", "c4component", "c4dynamic", "c4deployment"), 100.0, 53.0),
            // Mermaid's 400 by 100 picture in the row, whatever follows the header.
            TextProfile(listOf("info"), 90.0, 0.0),
        )

        /** The profile whose header word is `source[from, to)`, without regard to ASCII case; [TEXT_GENERAL] for none. */
        private fun textProfile(source: CharSequence, from: Int, to: Int): TextProfile {
            for (p in TEXT_PROFILES) {
                for (k in p.keywords) {
                    if (k.length != to - from) continue
                    var j = 0
                    while (j < k.length && lowerAscii(source[from + j]) == k[j]) j++
                    if (j == k.length) return p
                }
            }
            return TEXT_GENERAL
        }

        /** The parts after a `;` in `source[from, to)`: each `;` followed, before the next one, by something not blank. */
        private fun textParts(source: CharSequence, from: Int, to: Int): Long {
            var parts = 0L
            var afterSemicolon = false
            for (p in from until to) {
                val c = source[p]
                if (c == ';') {
                    afterSemicolon = true
                } else if (afterSemicolon && !isTextBlank(c)) {
                    parts++
                    afterSemicolon = false
                }
            }
            return parts
        }

        /** True for a line `source[from, to)` (not blank) that starts with `%%`: a comment or a directive. */
        private fun isTextComment(source: CharSequence, from: Int, to: Int): Boolean =
            to - from >= 2 && source[from] == '%' && source[from + 1] == '%'

        private fun isTextBlank(c: Char): Boolean = c == ' ' || c == '\t' || c == '\r'

        private fun isTextWordUnit(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-'

        private fun lowerAscii(c: Char): Char = if (c in 'A'..'Z') c + ('a' - 'A') else c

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
