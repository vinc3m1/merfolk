package com.makeramen.merfolk.core

// Whether a diagram turned to fit stays turned: internal tier. Port changes line by line to
// FlipPolicy.swift. Arithmetic only (tools/check-float-ops.sh).
//
// The one rule every family that turns a wide diagram follows (flowcharts; state, class,
// requirement, gitGraph and architecture diagrams; mindmaps and timelines), across the renders of
// one diagram: a resize, or more of a streaming source, passes the last render's AdaptationDecision
// back as the prior. With the budget B (the widest layout readable at the width class):
//
//   no prior flip      the layout not turned is kept if it fits B; otherwise the turned one is
//                      worked out, and kept by the family's own test: it fits B (flowcharts), or it
//                      is narrower than the one not turned (the others)
//   after a flip       a layout not turned must fit B / 1.15 to turn back; a turned one stays while
//                      it fits B * 1.15, or while it is less than 1.15 times as wide as the one not
//                      turned. One that cannot stay turns back.
//   streaming after    the turn holds, whatever the widths, until the source is complete
//   a flip
//
// So a diagram turned on a phone turns back when the view is widened enough for it as authored
// (landscape, a tablet), and a small resize or one more streamed statement never turns it back and
// forth. A single render with no prior is planned exactly as each family did on its own.

/**
 * The flip rule for one render (see the file's header). The families' scenes build one with [of];
 * the views ask [canFlip] whether a diagram may turn at all, so they pass the prior decision back
 * (and key their cache on it) for exactly the diagrams that read it.
 */
@MerfolkInternal
public class FlipPolicy private constructor(
    /** The diagram may turn at this render: the family turns it, the layout adapts and the width is bounded. */
    internal val canFlip: Boolean,
    /** The viewport's budget: the widest layout that is readable at its width class. */
    internal val budget: Double,
    /** The last render was turned and this one may turn: the hysteresis applies. */
    internal val priorFlipped: Boolean,
    /** [priorFlipped] while streaming: the turn holds until the source is complete. */
    internal val holds: Boolean,
) {
    /** The widest a layout not turned may be and be kept: [budget], or [budget] / 1.15 after a flip. */
    internal val stayBar: Double = if (priorFlipped) budget / HYSTERESIS else budget

    /** The widest a turned layout may be and be kept, for a family that turns only to fit: [budget], or [budget] * 1.15 after a flip. */
    internal val turnBar: Double = if (priorFlipped) budget * HYSTERESIS else budget

    /**
     * Whether a layout not turned, [width] wide, is kept as it is: it fits [stayBar] and no turn
     * holds. A family with several layouts not turned (spacing, wrapping) asks for each in turn.
     */
    internal fun keeps(width: Double): Boolean = !holds && width <= stayBar

    /** Whether the turned layout is worked out after one not turned, [unturned] wide, that is not kept. */
    internal fun tries(unturned: Double): Boolean = canFlip && (holds || unturned > stayBar)

    /**
     * For a family that turns when that is narrower: whether the turned layout, [turned] wide, is
     * kept over the one not turned, [unturned] wide. Always while a turn holds.
     */
    internal fun narrower(turned: Double, unturned: Double): Boolean =
        holds || turned < (if (priorFlipped) unturned * HYSTERESIS else unturned)

    /** For a family that turns only to fit: whether a turned layout [turned] wide is kept. */
    internal fun fits(turned: Double): Boolean = turned <= turnBar

    /**
     * After a flip whose turned layouts could not stay: whether a layout not turned, [width] wide,
     * is kept because it fits at all.
     */
    internal fun turnsBack(width: Double): Boolean = priorFlipped && width <= budget

    override fun toString(): String = "FlipPolicy(canFlip=$canFlip, budget=$budget, priorFlipped=$priorFlipped, holds=$holds)"

    public companion object {
        /** How much narrower than the budget a layout not turned must be to turn a turned diagram back, and how much wider a turned one may be and stay. */
        internal const val HYSTERESIS: Double = 1.15

        /**
         * The rule for a render whose diagram the family may turn ([canFlip], with the layout adapting)
         * at [budget] (no turn when it is unbounded), [streaming] or not, after the [prior] decision.
         */
        internal fun of(canFlip: Boolean, budget: Double, streaming: Boolean, prior: AdaptationDecision?): FlipPolicy {
            val can = canFlip && budget != Double.POSITIVE_INFINITY
            val after = can && prior != null && prior.flipped
            return FlipPolicy(can, budget, after, after && streaming)
        }

        /**
         * Whether [model]'s family may turn it to fit a narrow width, so that a view passes the prior
         * decision back for it: a left-to-right or right-to-left flowchart (no cluster's own direction
         * drawn as the top level), state, class or requirement diagram, a left-to-right gitGraph or
         * timeline, an architecture diagram or mindmap of more than one node.
         */
        @JvmStatic
        public fun canFlip(model: DiagramModel): Boolean = Families.canFlip(model)
    }
}
