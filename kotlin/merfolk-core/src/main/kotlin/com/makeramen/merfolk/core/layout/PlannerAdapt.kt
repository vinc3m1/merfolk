package com.makeramen.merfolk.core

// Phone fit, tier 1 (layout strategy doc, section 4.2; decision record 0007): internal tier. Port
// changes line by line to PlannerAdapt.swift. Arithmetic only (tools/check-float-ops.sh).
//
// The ladder, given the width class's budget B (the widest layout that is readable when scaled to
// the class's floor) and the prior decision:
//
//   1. as authored                          kept if it fits
//   2. compact spacing                      kept if it fits
//   3. compact spacing + labels wrapped     kept if it fits; a second, narrower wrap if not
//   4. flipped + compact spacing            only an LR or RL top level whose clusters' own
//                                           directions all stay; kept if it fits
//   5. flipped + compact + labels wrapped   kept if it fits
//   otherwise the narrowest of 1 to 3: a flip is made only when it makes the diagram fit.
//
// Hysteresis (FlipPolicy.kt, the rule every family shares): after a flip (prior decision flipped),
// rungs 1 to 3 must fit B / 1.15 to turn back, and rungs 4 and 5 stay while they fit B * 1.15; while
// streaming, rungs 1 to 3 are not tried at all (the flip holds until the source is complete; the
// narrowest flipped layout is kept). Wrap widths
// always aim at B, whatever the prior, so the prior moves only the bar a rung must clear, never the
// rungs themselves. Wrapped labels are first sized by arithmetic from the break
// widths measured with the first batch, and measured once more only if the layout that wraps them
// is kept; that layout runs again only if the measurer disagrees with the arithmetic. At most two
// measure rounds, and six layouts plus that one.
//
// The first layout is the diagram's own; the rungs after it are refits, optional work (Control.kt):
// they are laid out within a share of what the first layout left of the budget, half of it, and a
// rung the share has no room for ends the climb. The rungs laid out by then are chosen from by the
// same rules, so the diagram is drawn, at worst as authored (render-limits design, 2026-12-01).

/** Labels re-wrapped narrower: the new request and its estimated size per node and edge, null where unchanged. */
internal class Wrap(
    /** The wrap width the labels were fitted to. */
    val width: Double,
    val nodeRequests: List<TextRequest?>,
    val edgeRequests: List<TextRequest?>,
    /** The labels with the estimates in place of the re-wrapped ones; for trying layouts only. */
    val estimated: LabelSet,
    /** How many labels were re-wrapped. */
    val count: Int,
)

/** The spacing and direction of a rung: rungs 1, 2 and 4; rungs 3 and 5 are 2 and 4 with labels wrapped. */
internal enum class Rung {
    AS_AUTHORED,
    COMPACT,
    FLIPPED,
    ;

    /** Turned to run down, always with compact spacing. */
    val flipped: Boolean get() = this == FLIPPED
    val compact: Boolean get() = this != AS_AUTHORED
}

/** One rung of the ladder that was laid out; [wrap] only on a compact one (rungs 3 and 5). */
internal class Candidate(
    val rung: Rung,
    val wrap: Wrap?,
    val attempt: Attempt,
)

internal class PlannerAdapt(
    private val planner: Planner,
    private val model: FlowchartModel,
    private val measurer: TextMeasurer,
    private val control: Control,
    private val viewport: Viewport,
    private val prior: AdaptationDecision?,
    private val styles: ResolvedStyles,
) {
    private val metrics = planner.theme.metrics
    private val normalSpacing = LayoutSpacing.of(metrics)
    private val compactSpacing = normalSpacing.compact()
    private var layouts = 0

    // Where the refits' share of the budget ends, set once the first layout is made (Control.shareEnd);
    // what the first layout cost, which a refit is expected to cost too; and whether a refit has
    // reached the end of the share: no rung is tried after that.
    private var refitEnd = Control.UNLIMITED
    private var firstCost = 0L
    private var cut = false

    /**
     * What [candidate] came to: the rung laid out, the layout stopped or failed (the plan ends), or a
     * refit the share has no room for ([Cut]: the climb ends, with the rungs laid out before it).
     */
    private sealed class Laid {
        class Done(val candidate: Candidate) : Laid()
        class Stopped(val error: String) : Laid()
        data object Cut : Laid()
    }

    /** What [wrapped] came to: the first wrapped rung that fits, none, or the work stopped or failed (the plan ends). */
    private sealed class Fit {
        class Fits(val candidate: Candidate) : Fit()
        data object DoesNotFit : Fit()
        class Stopped(val error: String) : Fit()
    }

    /**
     * What [wrap] came to: labels wrapped narrower, nothing that would change, [control] said stop, or
     * the refits' share has no room for it ([Cut]).
     */
    private sealed class Wrapping {
        class Wrapped(val wrap: Wrap) : Wrapping()
        data object Unchanged : Wrapping()
        class Stopped(val error: String) : Wrapping()
        data object Cut : Wrapping()
    }

    /** Plans [model] from its first measurement, [measured] (the answers to [batch], break widths included). */
    fun plan(batch: LabelBatch, measured: List<TextMeasurement>, fallback: Boolean): PlanOutcome {
        val budget = viewport.budget(metrics.fontSize)
        val natural = LabelSet.of(model, batch, measured)
        // The bars: an unflipped rung must clear `stayBar` to be kept, a flipped one `turnBar`.
        val flip = FlipPolicy.of(canFlip(model), budget, viewport.streaming, prior)

        var chosen: Candidate? = null
        val unflipped = ArrayList<Candidate>()
        if (!flip.holds) {
            val authored = when (val laid = candidate(Rung.AS_AUTHORED, null, natural)) {
                is Laid.Done -> laid.candidate
                is Laid.Stopped -> return failed(laid.error)
                Laid.Cut -> return failed("stopped") // the first layout is not a refit: never cut
            }
            unflipped.add(authored)
            if (flip.keeps(authored.attempt.layout.width)) chosen = authored
            if (chosen == null) {
                val tight = when (val laid = candidate(Rung.COMPACT, null, natural)) {
                    is Laid.Done -> laid.candidate
                    is Laid.Stopped -> return failed(laid.error)
                    Laid.Cut -> null
                }
                if (tight != null) {
                    unflipped.add(tight)
                    if (flip.keeps(tight.attempt.layout.width)) chosen = tight
                    if (chosen == null) {
                        when (val fit = wrapped(tight, UNFLIPPED_WRAPS, natural, batch, measured, budget, flip.stayBar, unflipped)) {
                            is Fit.Fits -> chosen = fit.candidate
                            Fit.DoesNotFit -> {}
                            is Fit.Stopped -> return failed(fit.error)
                        }
                    }
                }
            }
        }
        val flipped = ArrayList<Candidate>()
        if (chosen == null && flip.canFlip) {
            val turned = when (val laid = candidate(Rung.FLIPPED, null, natural)) {
                is Laid.Done -> laid.candidate
                is Laid.Stopped -> return failed(laid.error)
                Laid.Cut -> null
            }
            if (turned != null) {
                flipped.add(turned)
                if (flip.fits(turned.attempt.layout.width)) chosen = turned
                if (chosen == null) {
                    when (val fit = wrapped(turned, FLIPPED_WRAPS, natural, batch, measured, budget, flip.turnBar, flipped)) {
                        is Fit.Fits -> chosen = fit.candidate
                        Fit.DoesNotFit -> {}
                        is Fit.Stopped -> return failed(fit.error)
                    }
                }
            }
            if (chosen == null && flip.holds) chosen = narrowest(flipped)
        }
        // A flipped diagram that cannot stay flipped turns back as soon as it fits at all.
        if (chosen == null) {
            for (c in unflipped) {
                if (chosen == null && flip.turnsBack(c.attempt.layout.width)) chosen = c
            }
        }
        val kept = chosen ?: narrowest(unflipped) ?: return failed("stopped")
        return realize(kept, batch, measured, fallback, budget)
    }

    /**
     * Up to [tries] layouts of [from] with labels wrapped to fit [aim], each wrap narrower than the
     * one before and worked out from the last layout's overflow past [aim]; each is added to [tried].
     * The first no wider than [bar] ([Fit.Fits]); [Fit.DoesNotFit] when none is, nothing more would
     * wrap, or the refits' share has no room for the next one.
     */
    private fun wrapped(
        from: Candidate,
        tries: Int,
        natural: LabelSet,
        batch: LabelBatch,
        measured: List<TextMeasurement>,
        aim: Double,
        bar: Double,
        tried: MutableList<Candidate>,
    ): Fit {
        var last = from
        for (t in 0 until tries) {
            // Within the aim already: a narrower wrap is not worked out.
            if (last.attempt.layout.width <= aim) return Fit.DoesNotFit
            val wrap = when (val wrapping = wrap(last, natural, batch, measured, aim)) {
                is Wrapping.Wrapped -> wrapping.wrap
                Wrapping.Unchanged, Wrapping.Cut -> return Fit.DoesNotFit
                is Wrapping.Stopped -> return Fit.Stopped(wrapping.error)
            }
            val before = last.wrap
            if (before != null && !(wrap.width < before.width)) return Fit.DoesNotFit
            val c = when (val laid = candidate(from.rung, wrap, wrap.estimated)) {
                is Laid.Done -> laid.candidate
                is Laid.Stopped -> return Fit.Stopped(laid.error)
                Laid.Cut -> return Fit.DoesNotFit
            }
            tried.add(c)
            if (c.attempt.layout.width <= bar) return Fit.Fits(c)
            last = c
        }
        return Fit.DoesNotFit
    }

    /**
     * Lays out one rung, its labels wrapped by [wrap] if there is one. The first is the diagram's own
     * layout; every later one is a refit, laid out within the refits' share ([refitEnd]): [Laid.Cut],
     * without starting it, when the share has less room left than the first layout cost, or when the
     * share runs out before it is done, or ran out before.
     */
    private fun candidate(rung: Rung, wrap: Wrap?, labels: LabelSet): Laid {
        if (cut) return Laid.Cut
        val refit = layouts > 0
        if (refit && firstCost > refitEnd - control.workUsed) {
            cut = true
            control.noteCut()
            return Laid.Cut
        }
        layouts++
        val before = control.workUsed
        val previous = if (refit) control.openShare(refitEnd) else 0L
        val outcome = planner.attempt(model, labels, spacing(rung), minLabelWidth(wrap), direction(rung), control)
        if (refit) control.closeShare(previous)
        val attempt = outcome.attempt
        if (attempt == null) {
            if (refit && outcome.error == "stopped" && control.stopReason == null) {
                cut = true
                return Laid.Cut
            }
            return Laid.Stopped(outcome.error ?: "layout failed")
        }
        if (!refit) {
            firstCost = control.workUsed - before
            refitEnd = control.shareEnd()
        }
        return Laid.Done(Candidate(rung, wrap, attempt))
    }

    private fun failed(error: String): PlanOutcome = PlanOutcome(null, error)

    /** The theme's spacing, or its compact variant. */
    private fun spacing(rung: Rung): LayoutSpacing = if (rung.compact) compactSpacing else normalSpacing

    /** Nodes are at least Mermaid's minimum width inside, or the wrap width when that is narrower. */
    private fun minLabelWidth(wrap: Wrap?): Double {
        val min = metrics.nodeLabelMinWidth
        return if (wrap != null && wrap.width < min) wrap.width else min
    }

    /** The top-level direction of a rung: LR turns to TB and RL to BT. */
    private fun direction(rung: Rung): FlowDirection {
        if (!rung.flipped) return model.direction
        return if (model.direction == FlowDirection.RL) FlowDirection.BT else FlowDirection.TB
    }

    /** The narrowest of [list], the first of equals; null when it is empty. */
    private fun narrowest(list: List<Candidate>): Candidate? {
        var best: Candidate? = null
        for (c in list) {
            if (best == null || c.attempt.layout.width < best.attempt.layout.width) best = c
        }
        return best
    }

    /**
     * Labels wrapped so that [from], [budget] overflowed, would fit: a wrap width from the widest row
     * across it ([wrapWidth]), then each node and edge label wider than that re-wrapped from its break
     * widths; the others stay [natural]. [Wrapping.Unchanged] when nothing would change.
     */
    private fun wrap(from: Candidate, natural: LabelSet, batch: LabelBatch, measured: List<TextMeasurement>, budget: Double): Wrapping {
        val width = wrapWidth(from, budget)
        val nodeMax = metrics.nodeLabelMaxWidth
        val edgeMax = metrics.edgeLabelMaxWidth
        if (!(width < metrics.nodeLabelMinWidth) && !(width < nodeMax) && !(width < edgeMax)) return Wrapping.Unchanged
        // Re-wrapping is part of a refit: it has room in the refits' share, or it ends the climb.
        if (cut) return Wrapping.Cut
        if (batch.requests.size.toLong() > refitEnd - control.workUsed) {
            cut = true
            control.noteCut()
            return Wrapping.Cut
        }
        if (!control.charge(batch.requests.size.toLong())) return Wrapping.Stopped("stopped")
        var count = 0
        val nodeRequests = ArrayList<TextRequest?>(model.nodes.size)
        val nodes = ArrayList<TextMeasurement>(model.nodes.size)
        for (i in model.nodes.indices) {
            val r = batch.nodeRequest[i]
            val rewrapped = if (width < nodeMax) rewrap(batch.requests[r], measured[r], width) else null
            nodeRequests.add(rewrapped?.request)
            nodes.add(rewrapped?.estimate ?: natural.nodes[i])
            if (rewrapped != null) count++
        }
        val edgeRequests = ArrayList<TextRequest?>(model.edges.size)
        val edges = ArrayList<TextMeasurement?>(model.edges.size)
        for (e in model.edges.indices) {
            val r = batch.edgeRequest[e]
            val rewrapped = if (r >= 0 && width < edgeMax) rewrap(batch.requests[r], measured[r], width) else null
            edgeRequests.add(rewrapped?.request)
            edges.add(rewrapped?.estimate ?: natural.edges[e])
            if (rewrapped != null) count++
        }
        // Lowering the minimum node width alone changes the layout too, if a node is narrower for it.
        if (count == 0 && !(width < metrics.nodeLabelMinWidth && narrows(nodes, width))) return Wrapping.Unchanged
        return Wrapping.Wrapped(Wrap(width, nodeRequests, edgeRequests, LabelSet(nodes, edges, natural.titles), count))
    }

    /** Whether a node with [labels] is narrower when its minimum width inside is [min]: a box, its label narrower than Mermaid's minimum. */
    private fun narrows(labels: List<TextMeasurement>, min: Double): Boolean {
        if (!(min < metrics.nodeLabelMinWidth)) return false
        for (i in model.nodes.indices) {
            if (model.nodes[i].shape != NodeShape.CIRCLE && labels[i].width < metrics.nodeLabelMinWidth) return true
        }
        return false
    }

    /**
     * The wrap width that takes [from]'s overflow out of its widest row: the horizontal line through
     * the most label width (node label boxes, at least the minimum node width, and edge labels). The
     * row's widest boxes are cut down to a common width until their total shrinks by the overflow,
     * as water levels; at least [WRAP_FLOOR_EM] ems.
     */
    private fun wrapWidth(from: Candidate, budget: Double): Double {
        val layout = from.attempt.layout
        val labels = from.attempt.labels
        val min = minLabelWidth(from.wrap)
        val nn = model.nodes.size
        // Items: node i is i, the label of edge e is nn + e.
        val top = ArrayList<Double>()
        val bottom = ArrayList<Double>()
        val box = ArrayList<Double>()
        for (i in 0 until nn) {
            val n = layout.nodes[i]
            top.add(n.centerY - n.height / 2.0)
            bottom.add(n.centerY + n.height / 2.0)
            val w = labels.nodes[i].width
            box.add(if (model.nodes[i].shape != NodeShape.CIRCLE && w < min) min else w)
        }
        for (e in model.edges.indices) {
            val patch = layout.edges[e].label
            val label = labels.edges[e]
            if (patch == null || label == null) {
                top.add(0.0)
                bottom.add(-1.0) // never on a row
                box.add(0.0)
            } else {
                top.add(patch.y)
                bottom.add(patch.y + patch.height)
                box.add(label.width)
            }
        }
        val row = widestRow(top, bottom, box)
        val floor = metrics.fontSize * WRAP_FLOOR_EM
        // Widest first, the first of equals first.
        val sorted = row.sortedWith(Comparator { a, b -> if (box[a] != box[b]) box[b].compareTo(box[a]) else a.compareTo(b) })
        // A little more than the overflow, so a measurer that rounds up cannot tip it back over.
        val overflow = layout.width - budget + WRAP_MARGIN
        var sum = 0.0
        var width = floor
        for (k in sorted.indices) {
            sum += box[sorted[k]]
            val level = (sum - overflow) / (k + 1).toDouble()
            val next = if (k + 1 < sorted.size) box[sorted[k + 1]] else 0.0
            if (level >= next) {
                width = level
                break
            }
        }
        return if (width < floor) floor else width
    }

    /**
     * Rows of [top]..[bottom] intervals (an item with bottom < top is on none): the items a
     * horizontal line crosses where their [box] widths add up the most. Ties go to the higher line.
     */
    private fun widestRow(top: List<Double>, bottom: List<Double>, box: List<Double>): List<Int> {
        val n = top.size
        // Events: 2i enters at top[i], 2i + 1 leaves at bottom[i]; at one height entries come first.
        val events = ArrayList<Int>(2 * n)
        for (i in 0 until n) {
            if (bottom[i] < top[i]) continue
            events.add(2 * i)
            events.add(2 * i + 1)
        }
        fun at(ev: Int): Double = if (ev % 2 == 0) top[ev / 2] else bottom[ev / 2]
        val sorted = events.sortedWith(
            Comparator { a, b ->
                val ya = at(a)
                val yb = at(b)
                when {
                    ya != yb -> ya.compareTo(yb)
                    a % 2 != b % 2 -> (a % 2).compareTo(b % 2)
                    else -> a.compareTo(b)
                }
            },
        )
        var sum = 0.0
        var best = -1.0
        var bestY = 0.0
        for (ev in sorted) {
            if (ev % 2 == 0) {
                sum += box[ev / 2]
                if (sum > best) {
                    best = sum
                    bestY = at(ev)
                }
            } else {
                sum -= box[ev / 2]
            }
        }
        val row = ArrayList<Int>()
        if (best < 0.0) return row
        for (i in 0 until n) {
            if (!(bottom[i] < top[i]) && top[i] <= bestY && bestY <= bottom[i]) row.add(i)
        }
        return row
    }

    /** A label's new request and its estimated size. */
    private class Rewrapped(val request: TextRequest, val estimate: TextMeasurement)

    /**
     * [request] (measured as [m]) wrapped to at most [width], with balanced lines: by arithmetic on
     * its break widths, sized as [m]'s lines are spaced. Null when it is no wider than [width], has no
     * break widths, or would not get narrower.
     */
    private fun rewrap(request: TextRequest, m: TextMeasurement, width: Double): Rewrapped? {
        if (!(m.width > width)) return null
        val breaks = m.breaks ?: return null
        if (m.lines.isEmpty()) return null
        val wrapAt = LabelWrap.balanced(breaks, width)
        val lines = LabelWrap.lines(breaks, wrapAt)
        if (!(lines.width < m.width)) return null
        val pitch = m.height / m.lines.size.toDouble()
        val estimate = TextMeasurement(lines.width, lines.count.toDouble() * pitch, emptyList(), lines.overflowed)
        val rewrapped = TextRequest(request.text, request.size, wrapAt, request.weight, request.spans, request.direction, breakWords = request.breakWords)
        return Rewrapped(rewrapped, estimate)
    }

    /**
     * [kept] with its labels measured for real: as it is when nothing was re-wrapped, otherwise
     * after one more measure round for the re-wrapped labels and one more layout.
     */
    private fun realize(
        kept: Candidate,
        batch: LabelBatch,
        measured: List<TextMeasurement>,
        firstFallback: Boolean,
        budget: Double,
    ): PlanOutcome {
        var fallback = firstFallback
        var rounds = 1
        var finalBatch = batch
        var attempt = kept.attempt
        val wrap = kept.wrap
        if (wrap != null) {
            val requests = ArrayList<TextRequest>(batch.requests)
            val index = HashMap<TextRequest, Int>() // lookup only, never iterated
            val added = ArrayList<TextRequest>()
            fun add(request: TextRequest): Int {
                val existing = index[request]
                if (existing != null) return existing
                val i = requests.size
                requests.add(request)
                added.add(request)
                index[request] = i
                return i
            }
            val nodeRequest = ArrayList<Int>(model.nodes.size)
            for (i in model.nodes.indices) {
                val r = wrap.nodeRequests[i]
                nodeRequest.add(if (r == null) batch.nodeRequest[i] else add(r))
            }
            val edgeRequest = ArrayList<Int>(model.edges.size)
            for (e in model.edges.indices) {
                val r = wrap.edgeRequests[e]
                edgeRequest.add(if (r == null) batch.edgeRequest[e] else add(r))
            }
            finalBatch = LabelBatch(requests, nodeRequest, edgeRequest, batch.clusterRequest)
            if (!control.charge(added.size.toLong())) return PlanOutcome(null, "stopped")
            val all = ArrayList<TextMeasurement>(requests.size)
            all.addAll(measured)
            // Only narrower nodes, no label re-wrapped: nothing to measure.
            if (added.isNotEmpty()) {
                var second: List<TextMeasurement>? = null
                if (!fallback) {
                    rounds = 2
                    second = Planner.measureOnce(measurer, added)
                    if (!control.charge(0)) return PlanOutcome(null, "stopped")
                }
                if (second == null) {
                    // One metric system per layout: if the second round fails, the test measurer measures it all.
                    fallback = true
                    all.clear()
                    all.addAll(TestTextMeasurer().measure(requests))
                } else {
                    all.addAll(second)
                }
            }
            val real = LabelSet.of(model, finalBatch, all)
            if (sameSizes(real, kept.attempt.labels)) {
                // The arithmetic was exact: the layout tried is the layout of the real labels.
                attempt = Attempt(real, kept.attempt.shapes, kept.attempt.layout)
            } else {
                layouts++
                val outcome = planner.attempt(model, real, spacing(kept.rung), minLabelWidth(wrap), direction(kept.rung), control)
                attempt = outcome.attempt ?: return PlanOutcome(null, outcome.error ?: "layout failed")
            }
        }
        val wrapped = wrap != null && wrap.count > 0
        val narrowed = wrap != null && narrows(attempt.labels.nodes, wrap.width)
        val adaptations = ArrayList<String>()
        if (kept.rung.compact) adaptations.add(Adaptations.COMPACT_SPACING)
        if (wrapped) adaptations.add(Adaptations.WRAP_LABELS)
        if (narrowed) adaptations.add(Adaptations.NARROW_NODES)
        if (kept.rung.flipped) adaptations.add(Adaptations.FLIP_DIRECTION)
        val drawn = direction(kept.rung)
        val width = attempt.layout.width
        val report = AdaptationReport(
            adaptations, fallback, LayoutPolicy.ADAPTIVE, viewport.widthClass, drawn, if (wrapped || narrowed) wrap?.width else null, wrap?.count ?: 0,
            width <= budget, planner.fitTextSize(viewport, width), rounds, layouts, AdaptationDecision(kept.rung.flipped),
        )
        val labels = attempt.labels
        return PlanOutcome(
            PlannedLayout(
                model, labels.nodes, labels.edges, labels.titles, attempt.shapes, attempt.layout, report, finalBatch, drawn,
                styles.nodes, styles.edges, styles.clusters,
            ),
            null,
        )
    }

    /** Whether every label of [a] has the same width and height as in [b]: the layout would not change. */
    private fun sameSizes(a: LabelSet, b: LabelSet): Boolean {
        for (i in a.nodes.indices) {
            if (a.nodes[i].width != b.nodes[i].width || a.nodes[i].height != b.nodes[i].height) return false
        }
        for (e in a.edges.indices) {
            val x = a.edges[e]
            val y = b.edges[e]
            if (x == null || y == null) {
                if (x != null || y != null) return false
            } else if (x.width != y.width || x.height != y.height) {
                return false
            }
        }
        for (j in a.titles.indices) {
            val x = a.titles[j]
            val y = b.titles[j]
            if (x == null || y == null) {
                if (x != null || y != null) return false
            } else if (x.width != y.width || x.height != y.height) {
                return false
            }
        }
        return true
    }

    internal companion object {
        /**
         * Whether [model]'s top level may turn: it runs across (LR or RL), and no cluster's own
         * `direction` would turn with it (one an edge crosses is drawn as the top level, Mermaid's rule).
         */
        fun canFlip(model: FlowchartModel): Boolean {
            if (model.direction != FlowDirection.LR && model.direction != FlowDirection.RL) return false
            return !LayoutFlowchart.ownDirectionFollowsTop(model)
        }

        /** Labels never wrap narrower than this many ems (70 points at 14). */
        const val WRAP_FLOOR_EM: Double = 5.0

        /** Points a wrap width aims below the budget by. */
        const val WRAP_MARGIN: Double = 2.0

        /** Wrap widths tried before flipping, each narrower than the last; and after flipping. */
        const val UNFLIPPED_WRAPS: Int = 2
        const val FLIPPED_WRAPS: Int = 1
    }
}

/**
 * Line breaking by arithmetic on a measurement's break widths ([Break]): what the measurer would do
 * at another wrap width, greedily, as the test measurer and the platforms' line breakers fill lines.
 */
internal object LabelWrap {
    /** Room added to a balanced wrap width so the measurer's own rounding cannot add a line. */
    const val SLACK: Double = 1.0

    /** Halving steps when searching for the balanced width. */
    const val BALANCE_STEPS: Int = 16

    class Lines(val count: Int, val width: Double, val overflowed: Boolean)

    /**
     * The widest word in [breaks]: the widest run from one break (or a paragraph start) to the
     * next, without its trailing spaces.
     */
    fun widestWord(breaks: List<Break>): Double {
        var widest = 0.0
        var start = 0.0
        for (b in breaks) {
            val w = b.widthBefore - start
            if (w > widest) widest = w
            start = if (b.forced) 0.0 else b.widthBefore + b.trailingSpace
        }
        return widest
    }

    /**
     * The lines [breaks] fill at [maxWidth]: how many, the widest, and whether one is wider. As a
     * request that does not break words, they fill to the widest word when that is wider.
     */
    fun lines(breaks: List<Break>, maxWidth: Double): Lines {
        val longest = widestWord(breaks)
        val fill = if (longest > maxWidth) longest else maxWidth
        var count = 0
        var widest = 0.0
        var overflowed = false
        var start = 0.0 // where the line starts, from the paragraph start
        var open = false // the line has a break it may end at
        var endWidth = 0.0
        var nextStart = 0.0
        for (b in breaks) {
            if (open && b.widthBefore - start > fill) {
                val w = endWidth - start
                count++
                if (w > widest) widest = w
                if (w > maxWidth) overflowed = true
                start = nextStart
            }
            open = true
            endWidth = b.widthBefore
            nextStart = b.widthBefore + b.trailingSpace
            if (b.forced) {
                val w = b.widthBefore - start
                count++
                if (w > widest) widest = w
                if (w > maxWidth) overflowed = true
                start = 0.0
                open = false
            }
        }
        return Lines(count, widest, overflowed)
    }

    /**
     * The wrap width at most [target] that keeps the line count [breaks] fill at [target] with the
     * narrowest widest line (balanced lines, as CSS `text-wrap: balance`), plus [SLACK].
     */
    fun balanced(breaks: List<Break>, target: Double): Double {
        val count = lines(breaks, target).count
        var lo = 0.0
        var hi = target
        for (step in 0 until BALANCE_STEPS) {
            val mid = (lo + hi) / 2.0
            if (lines(breaks, mid).count <= count) hi = mid else lo = mid
        }
        val width = lines(breaks, hi).width + SLACK
        return if (width < target) width else target
    }
}
