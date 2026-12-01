package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.CEdge
import com.makeramen.merfolk.core.layout.pele.CNode
import com.makeramen.merfolk.core.layout.pele.Crossings
import com.makeramen.merfolk.core.layout.pele.Dir
import com.makeramen.merfolk.core.layout.pele.DoubleList
import com.makeramen.merfolk.core.layout.pele.EdgePath
import com.makeramen.merfolk.core.layout.pele.IntList
import com.makeramen.merfolk.core.layout.pele.LayeredOptions
import com.makeramen.merfolk.core.layout.pele.PathOp
import com.makeramen.merfolk.core.layout.pele.PeleLayout
import com.makeramen.merfolk.core.layout.pele.cnode
import com.makeramen.merfolk.core.layout.pele.endSide
import com.makeramen.merfolk.core.layout.pele.markerTrim
import com.makeramen.merfolk.core.layout.pele.routePath
import com.makeramen.merfolk.core.layout.pele.shiftLayout
import com.makeramen.merfolk.core.layout.pele.sideReach
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

// A state diagram's measurement and layout: internal. Ported from obsidianmd/pele@3a2f075 (1.13.0),
// src/diagrams/state/render.ts, the layout half of `draw` (sizes, the unseen groups for notes and
// self-transitions, the anchors for transitions into a composite state, the order states are laid out
// in, then after the compound layout the route ends moved onto the drawn shapes and the loops).
// Copyright (c) 2026 kepano. MIT License; the full notice is in THIRD_PARTY_NOTICES.md. Text is measured
// by the host's measurer in one batch; Pele's SVG output is StateScene.kt's. Port changes line by line
// to StateLayout.swift. Arithmetic, sqrt, abs, floor, ceil, min and max only (tools/check-float-ops.sh).

/** What a view of the layout is: Pele's `K`. */
internal object StateKind {
    const val STATE = 0
    const val DESCRIBED = 1
    const val START = 2
    const val END = 3
    const val CHOICE = 4
    const val FORK = 5
    const val JOIN = 6
    const val NOTE = 7
    const val COMPOSITE = 8
    const val REGION = 9
    const val HIDDEN = 10
}

/** One measured text: the request and its measurement. */
internal class StateText(val request: TextRequest, val measured: TextMeasurement)

/** One thing in the layout: a node of the model ([node] its index), or an unseen helper ([node] -1). */
internal class StateView(val node: Int, val kind: Int) {
    var style: ResolvedStyle = ResolvedStyle.NONE
    var label: StateText? = null
    val lines = ArrayList<StateText>()
    var w = 0.0
    var h = 0.0
    var titleH = 0.0

    /** Where a composite state's title is centred, across. */
    var titleX = 0.0
}

/** A drawn edge: its path, its label centred at ([labelX], [labelY]), and the views it joins. */
internal class StateRoute(
    val edge: Int,
    val path: EdgePath,
    val label: StateText?,
    val labelX: Double,
    val labelY: Double,
    val src: Int,
    val dst: Int,
)

/** The dashed line between two regions of a composite state, or a region's outline when they overlap. */
internal class StateDivider(val owner: Int, val x1: Double, val y1: Double, val x2: Double, val y2: Double, val box: Box?)

internal class StateLaidOut(
    val width: Double,
    val height: Double,
    val views: List<StateView>,
    val nodes: List<CNode>,
    /** The view of each model node, or -1 (a note's group). */
    val viewOf: IntArray,
    val routes: List<StateRoute>,
    val dividers: List<StateDivider>,
    /** Views in drawing order: the top level, then each group's members, breadth first. */
    val order: IntArray,
    val measurerFallback: Boolean,
)

internal class StateLayoutOutcome(val laidOut: StateLaidOut?, val error: String?)

internal object StateLayout {
    private const val NODE_SEP = 40.0
    private const val EDGE_SEP = 16.0
    private const val RANK_SEP = 44.0
    private const val GROUP_PAD = 16.0
    private const val REGION_PAD = 10.0
    private const val PAD_X = 16.0
    private const val PAD_Y = 10.0
    const val LOOP = 26.0
    private const val NOTE_WRAP = 320.0
    const val BAR = 8.0
    const val WRAP_WIDTH = 200.0

    /**
     * A state's description lines read between two checks, here and in its spoken label: each is read
     * as Markdown, and a state may have thousands (they are charged as its label's lines).
     */
    const val DESCRIPTIONS_PER_CHECK = 256

    /** Pele's small text: notes, descriptions and transition labels, seven eighths of the body size. */
    fun smallSize(size: Double): Double = Js.round(size * 0.875)

    private fun vertical(dir: Dir?): Boolean = dir == Dir.TB || dir == Dir.BT

    private fun dirOf(d: FlowDirection?): Dir = when (d) {
        FlowDirection.BT -> Dir.BT
        FlowDirection.LR -> Dir.LR
        FlowDirection.RL -> Dir.RL
        else -> Dir.TB
    }

    private fun clamp(value: Double, lo: Double, hi: Double): Double = if (value < lo) lo else if (value > hi) hi else value

    private fun group(dir: Dir, padX: Double, padTop: Double, padBottom: Double): CNode {
        val c = cnode(0.0, 0.0)
        c.isGroup = true
        c.dir = dir
        c.padX = padX
        c.padTop = padTop
        c.padBottom = padBottom
        return c
    }

    /** Each class's declarations: every `classDef` of that name's, in order (looked up by name). */
    private fun classStyles(model: StateModel): ClassStyleCache {
        val byName = HashMap<String, ArrayList<String>>() // lookup only, never iterated
        for (d in model.classDefs) byName.getOrPut(d.id) { ArrayList() }.addAll(d.styles)
        return ClassStyleCache { name -> ElementStyles.resolve(byName[name] ?: emptyList()) }
    }

    /** Each node's style: its classes' `classDef`s (in class order, `statediagram-*` ones too, from [classes]), then its `style`s. */
    private fun styleOf(node: StateNode, classes: ClassStyleCache): ResolvedStyle {
        if (node.mermaidClasses.isEmpty() && node.styles.isEmpty()) return ResolvedStyle.NONE
        var style = ResolvedStyle.NONE
        for (c in node.mermaidClasses) style = ElementStyles.merge(style, classes.of(c))
        return ElementStyles.merge(style, ElementStyles.resolve(node.styles))
    }

    /** A label as a measure request: Markdown read, the element's size, weight and slant, wrapped at [wrap]. */
    private fun request(raw: String, size: Double, wrap: Double, style: ResolvedStyle, model: StateModel): TextRequest {
        val md = MarkdownLabel.parse(MermaidLexing.jsTrim(raw))
        val weight = style.fontWeight ?: SceneBuilder.LABEL_WEIGHT
        val spans = Planner.labelSpans(md.text, md.spans, weight, style.italic == true)
        return TextRequest(md.text, size, if (model.markdownAutoWrap) wrap else Double.POSITIVE_INFINITY, weight, spans)
    }

    /**
     * Measures and lays out [model] with its top level running in [direction]. [measurer] is called
     * once (the test measurer stands in when it fails). Charges [control] at loop level.
     */
    fun layout(model: StateModel, measurer: TextMeasurer, theme: Theme, control: Control, direction: FlowDirection): StateLayoutOutcome {
        val size = theme.metrics.fontSize
        val small = smallSize(size)
        val pad = theme.metrics.diagramPadding
        val rootDir = dirOf(direction)
        val nn = model.nodes.size

        // Views: every node but a note's group.
        val index = HashMap<String, Int>() // lookup only, never iterated
        val views = ArrayList<StateView>()
        val viewOf = IntArray(nn) { -1 }
        for (i in 0 until nn) {
            val node = model.nodes[i]
            if (node.shape == StateShape.NOTE_GROUP) continue
            val kind = if (node.isGroup) {
                if (node.shape == StateShape.DIVIDER) StateKind.REGION else StateKind.COMPOSITE
            } else {
                when (node.shape) {
                    StateShape.RECT_WITH_TITLE -> StateKind.DESCRIBED
                    StateShape.START -> StateKind.START
                    StateShape.END -> StateKind.END
                    StateShape.CHOICE -> StateKind.CHOICE
                    StateShape.FORK -> StateKind.FORK
                    StateShape.JOIN -> StateKind.JOIN
                    StateShape.NOTE -> StateKind.NOTE
                    StateShape.DIVIDER -> StateKind.HIDDEN
                    else -> StateKind.STATE
                }
            }
            viewOf[i] = views.size
            index[node.id] = views.size
            views.add(StateView(i, kind))
        }
        val states = views.size
        // Each node's style merges every class it has (`class a,a,…` gives a state many) and reads its
        // declarations, and every classDef is resolved once: one unit each.
        var styleWork = 0L
        for (node in model.nodes) styleWork += node.mermaidClasses.size.toLong() + node.styles.size
        for (d in model.classDefs) styleWork += d.styles.size
        if (!control.charge(states.toLong() + model.edges.size.toLong() + styleWork)) return StateLayoutOutcome(null, "stopped")

        // The group each view is in, with rings of composite states redeclared inside each other broken.
        val logical = IntArray(states)
        for (i in 0 until states) {
            val parentId = model.nodes[views[i].node].parent
            val parent = if (parentId == null) null else index[parentId]
            logical[i] = if (parent != null && parent != i && model.nodes[views[parent].node].isGroup) parent else -1
        }
        breakRings(logical, states)
        val owners = IntArray(states) { -1 }
        for (i in 0 until states) {
            val noteFor = model.nodes[views[i].node].noteFor ?: continue
            val owner = index[noteFor] ?: continue
            owners[i] = owner
            logical[i] = logical[owner]
        }
        fun innerDir(composite: Int): Dir = dirOf(model.nodes[views[composite].node].direction)
        // Whether the flow around a view runs top to bottom or bottom to top.
        fun across(i: Int): Boolean = vertical(if (logical[i] == -1) rootDir else innerDir(logical[i]))

        val degree = IntArray(states)
        val noted = BooleanArray(states)
        // When each view first takes part in a transition: the layout follows this order.
        val appear = DoubleList()
        for (i in 0 until states) appear.add(Double.POSITIVE_INFINITY)
        var appeared = 0
        val counts = IntArray(2 * states)
        for (edge in model.edges) {
            val src = index[edge.from] ?: continue
            val dst = index[edge.to] ?: continue
            if (edge.isNote) {
                noted[if (views[src].kind == StateKind.NOTE) dst else src] = true
                continue
            }
            counts[2 * src]++
            degree[src] = max(degree[src], counts[2 * src])
            counts[2 * dst + 1]++
            degree[dst] = max(degree[dst], counts[2 * dst + 1])
            if (appear[src] == Double.POSITIVE_INFINITY) {
                appear[src] = appeared.toDouble()
                appeared++
            }
            if (appear[dst] == Double.POSITIVE_INFINITY) {
                appear[dst] = appeared.toDouble()
                appeared++
            }
        }

        // Text, measured in one batch.
        val requests = ArrayList<TextRequest>()
        val labelAt = IntArray(states) { -1 }
        val lineAt = ArrayList<IntArray>(states)
        val classes = classStyles(model)
        for (i in 0 until states) {
            val view = views[i]
            val node = model.nodes[view.node]
            val style = theme.sources.style(styleOf(node, classes))
            view.style = style
            val fontSize = style.fontSize ?: size
            var lines = IntArray(0)
            when (view.kind) {
                StateKind.COMPOSITE -> if (node.label.isNotEmpty()) {
                    labelAt[i] = requests.size
                    requests.add(request(node.label, fontSize, 4000.0, style, model))
                }
                StateKind.NOTE -> if (node.label.isNotEmpty()) {
                    labelAt[i] = requests.size
                    requests.add(request(node.label, small, max(WRAP_WIDTH, NOTE_WRAP), ResolvedStyle.NONE, model))
                }
                StateKind.STATE, StateKind.DESCRIBED -> {
                    if (node.label.isNotEmpty()) {
                        labelAt[i] = requests.size
                        requests.add(request(node.label, fontSize, WRAP_WIDTH, style, model))
                    }
                    if (view.kind == StateKind.DESCRIBED) {
                        lines = IntArray(node.descriptions.size)
                        for (k in node.descriptions.indices) {
                            if (k % DESCRIPTIONS_PER_CHECK == DESCRIPTIONS_PER_CHECK - 1 && !control.charge(0)) {
                                return StateLayoutOutcome(null, "stopped")
                            }
                            val line = node.descriptions[k]
                            lines[k] = requests.size
                            requests.add(request(if (line.isEmpty()) " " else line, small, WRAP_WIDTH, style, model))
                        }
                    }
                }
                else -> {}
            }
            lineAt.add(lines)
        }
        val edgeLabelAt = IntArray(model.edges.size) { -1 }
        for (e in model.edges.indices) {
            val label = model.edges[e].label
            if (label.isNullOrEmpty()) continue
            edgeLabelAt[e] = requests.size
            requests.add(request(label, small, WRAP_WIDTH, ResolvedStyle.NONE, model))
        }
        if (!control.charge(requests.size.toLong())) return StateLayoutOutcome(null, "stopped")
        var fallback = false
        var measured = Planner.measureOnce(measurer, requests)
        if (!control.charge(0)) return StateLayoutOutcome(null, "stopped")
        if (measured == null) {
            fallback = true
            measured = TestTextMeasurer().measure(requests)
        }
        fun text(at: Int): StateText? = if (at < 0 || !(measured[at].width > 0.0)) null else StateText(requests[at], measured[at])

        // Sizes, as Pele draws each kind.
        val cnodes = ArrayList<CNode>()
        for (i in 0 until states) {
            val view = views[i]
            var c: CNode? = null
            when (view.kind) {
                StateKind.COMPOSITE -> {
                    val label = text(labelAt[i])
                    view.label = label
                    val lh = label?.measured?.height ?: 0.0
                    view.titleH = if (lh > 0.0) lh + 12.0 else 0.0
                    c = group(innerDir(i), GROUP_PAD, view.titleH + GROUP_PAD, GROUP_PAD)
                    c.minW = (label?.measured?.width ?: 0.0) + 2.0 * GROUP_PAD
                }
                StateKind.REGION -> c = group(innerDir(i), REGION_PAD, REGION_PAD, REGION_PAD)
                StateKind.START -> {
                    view.w = 14.0
                    view.h = 14.0
                }
                StateKind.END -> {
                    view.w = 18.0
                    view.h = 18.0
                }
                StateKind.CHOICE -> {
                    view.w = 30.0
                    view.h = 30.0
                }
                StateKind.FORK, StateKind.JOIN -> {
                    val length = clamp(40.0 * degree[i] + 16.0, 72.0, 320.0)
                    view.w = if (across(i)) length else BAR
                    view.h = if (across(i)) BAR else length
                }
                StateKind.HIDDEN -> {}
                StateKind.NOTE -> {
                    val label = text(labelAt[i])
                    view.label = label
                    view.w = (label?.measured?.width ?: 0.0) + 24.0
                    view.h = (label?.measured?.height ?: 0.0) + 16.0
                }
                else -> {
                    val label = text(labelAt[i])
                    view.label = label
                    var width = label?.measured?.width ?: 0.0
                    var height = (label?.measured?.height ?: 0.0) + 2.0 * PAD_Y
                    if (view.kind == StateKind.DESCRIBED) {
                        height += 14.0
                        for (at in lineAt[i]) {
                            val line = StateText(requests[at], measured[at])
                            view.lines.add(line)
                            if (line.measured.width > width) width = line.measured.width
                            height += line.measured.height
                        }
                    }
                    view.w = max(width + 2.0 * PAD_X, 56.0)
                    view.h = height
                }
            }
            val node = c ?: cnode(view.w, view.h)
            // The transitions on one side of a state's box spread along it, clear of its corners (none
            // for a box too short to have room: a label that measures nothing).
            if (view.kind == StateKind.STATE || view.kind == StateKind.DESCRIBED) node.span = max((if (across(i)) view.w else view.h) - 24.0, 0.0)
            cnodes.add(node)
        }

        fun add(kind: Int, c: CNode): Int {
            views.add(StateView(-1, kind))
            cnodes.add(c)
            return views.size - 1
        }

        val cedges = ArrayList<CEdge>()
        val drawn = ArrayList<Int>()
        val edgeLabels = ArrayList<StateText?>()
        val loopCount = IntArray(states)
        val loopWidth = DoubleArray(states)
        val loopHeight = DoubleArray(states)
        // A transition between a composite state and a state inside it runs between that state and a
        // point just inside the composite, and is then drawn on to the composite's border.
        val anchors = HashMap<Int, Int>() // lookup only, never iterated
        fun encloses(composite: Int, item: Int): Boolean {
            if (!cnodes[composite].isGroup) return false
            var p = logical[item]
            var hops = 0
            while (p != -1 && hops <= states) {
                if (p == composite) return true
                p = logical[p]
                hops++
            }
            return false
        }
        fun anchor(composite: Int, first: Boolean): Int {
            anchors[cedges.size] = composite
            appear.add(if (first) -1.0 else Double.POSITIVE_INFINITY)
            return add(StateKind.HIDDEN, cnode(0.0, 0.0, composite))
        }
        for (e in model.edges.indices) {
            val edge = model.edges[e]
            var src = index[edge.from] ?: continue
            var dst = index[edge.to] ?: continue
            val label = text(edgeLabelAt[e])
            val lw = label?.measured?.width ?: 0.0
            val lh = label?.measured?.height ?: 0.0
            val labelW = if (lw > 0.0) lw + 12.0 else 0.0
            if (src == dst) {
                loopCount[src]++
                loopWidth[src] = max(loopWidth[src], labelW)
                loopHeight[src] += lh
            } else if (encloses(src, dst)) {
                src = anchor(src, true)
            } else if (encloses(dst, src)) {
                dst = anchor(dst, false)
            }
            drawn.add(e)
            edgeLabels.add(label)
            cedges.add(CEdge(src, dst, 1, labelW, if (lh > 0.0) lh + 4.0 else 0.0))
        }

        // A state with notes, or a composite state with self-transitions, sits in an unseen group of
        // its own: the notes go beside the state, across the flow, without disturbing its transitions.
        for (i in 0 until states) {
            if (owners[i] != -1) continue
            val item = cnodes[i]
            // Loops hang off the right, or below when the flow is horizontal, with their labels beyond them.
            var room = 0.0
            if (loopCount[i] > 0) {
                val reach = LOOP + (loopCount[i] - 1) * 8.0
                room = if (across(i)) reach + loopWidth[i] else reach * 0.75 + 4.0 + loopHeight[i]
                if (!item.isGroup) {
                    if (across(i)) {
                        item.w += 2.0 * room
                        item.h = max(item.h, loopHeight[i])
                    } else {
                        item.h += 2.0 * room
                        item.w = max(item.w, loopWidth[i])
                    }
                    room = 0.0
                }
            }
            if (!noted[i] && room == 0.0) {
                item.parent = logical[i]
                continue
            }
            val c = if (across(i)) group(Dir.LR, room, 0.0, 0.0) else group(Dir.TB, 0.0, room, room)
            c.parent = logical[i]
            appear.add(appear[i])
            cnodes[i].parent = add(StateKind.HIDDEN, c)
        }
        for (i in 0 until states) if (owners[i] != -1) cnodes[i].parent = cnodes[owners[i]].parent
        capNesting(cnodes)

        // Numbers the tree so that, at every level, initial states come first and the rest follow in
        // the order the transitions introduce them.
        run {
            val total = cnodes.size
            val members = ArrayList<IntList>(total)
            for (i in 0 until total) members.add(IntList())
            val top = IntList()
            for (i in 0 until total) {
                val p = cnodes[i].parent
                if (p >= 0) members[p].add(i) else top.add(i)
            }
            fun initial(i: Int): Int = if (views[i].kind == StateKind.START) 0 else 1
            val byFlow = IntCompare { a, b ->
                val d = initial(a) - initial(b)
                if (d != 0) {
                    d
                } else if (appear[a] == appear[b]) {
                    a - b
                } else if (appear[a] < appear[b]) {
                    -1
                } else {
                    1
                }
            }
            var seq = 0
            val topArr = top.toArray()
            StableSort.sort(topArr, 0, topArr.size, byFlow)
            val pending = IntList()
            for (k in topArr.indices.reversed()) pending.add(topArr[k])
            while (pending.size > 0) {
                val i = pending.removeLast()
                cnodes[i].seq = seq.toDouble()
                seq++
                val inside = members[i].toArray()
                StableSort.sort(inside, 0, inside.size, byFlow)
                for (k in inside.indices.reversed()) pending.add(inside[k])
            }
        }

        // capNesting leaves no view deeper than the layout takes; this only guards against a cycle.
        if (!nestingFits(cnodes)) return StateLayoutOutcome(null, "groups nested more than ${PeleLayout.MAX_NESTING} deep")

        val options = LayeredOptions(
            nodeSep = NODE_SEP,
            edgeSep = EDGE_SEP,
            rankSep = RANK_SEP,
            portSep = 20.0,
            headRoom = markerTrim("arrow_point"),
        )
        val outcome = PeleLayout.layout(cnodes, cedges, rootDir, options, control)
        val result = outcome.result ?: return StateLayoutOutcome(null, outcome.error ?: "layout failed")
        shiftLayout(cnodes, cedges, pad, pad)
        val width = ceil(result.width + 2.0 * pad)
        val height = ceil(result.height + 2.0 * pad)

        // Route points by rounded y, to find the edges that cross a composite's title bar.
        val crossings = Crossings()
        for (e in cedges) {
            val route = e.route
            var k = 3
            while (k < route.size - 3) {
                crossings.add(Js.round(route[k + 1]), route[k])
                k += 3
            }
        }

        // Drawing order: the top level, then each group's members, breadth first.
        val total = cnodes.size
        val children = ArrayList<IntList>(total)
        for (i in 0 until total) children.add(IntList())
        val order = IntList()
        for (i in 0 until total) {
            val p = cnodes[i].parent
            if (p >= 0) children[p].add(i) else order.add(i)
        }
        var q = 0
        while (q < order.size) {
            val kids = children[order[q]]
            for (k in 0 until kids.size) order.add(kids[k])
            q++
        }

        // Composite titles, placed clear of the edges through their title bars; the lines between regions.
        val dividers = ArrayList<StateDivider>()
        for (k in 0 until order.size) {
            val i = order[k]
            val view = views[i]
            if (view.kind != StateKind.COMPOSITE) continue
            val c = cnodes[i]
            view.titleX = titleX(c, view.label?.measured?.width ?: 0.0, crossings)
            val left = c.x - c.w / 2.0
            val top = c.y - c.h / 2.0
            divide(i, children[i], views, cnodes, left, top + view.titleH, left + c.w, top + c.h, dividers)
        }

        // Route ends move from the layout box onto the drawn shape.
        val reach = sideReach()
        for (k in cedges.indices) {
            val ce = cedges[k]
            if (ce.src == ce.dst || ce.route.size < 6 || model.edges[drawn[k]].isNote) continue
            reach.add(ce.dst, endSide(ce.route, ce.route.size - 3, cnodes[ce.dst]), "arrow_point")
        }
        val routes = ArrayList<StateRoute>(cedges.size)
        val loopSeen = IntArray(states)
        val loopText = DoubleArray(states)
        for (k in cedges.indices) {
            if (!control.charge(1)) return StateLayoutOutcome(null, "stopped")
            val ce = cedges[k]
            val edge = model.edges[drawn[k]]
            val label = edgeLabels[k]
            val endType = if (edge.isNote) "none" else "arrow_point"
            val path: EdgePath
            if (ce.src == ce.dst) {
                val a = cnodes[ce.src]
                val view = views[ce.src]
                val n = loopSeen[ce.src]
                loopSeen[ce.src] = n + 1
                // The loop hangs off a side the flow does not use: the right, or below when the flow is horizontal.
                val side = across(ce.src)
                val w = if (a.isGroup) a.w else view.w
                val h = if (a.isGroup) a.h else view.h
                val out = (if (side) w else h) / 2.0
                val spread = max(min((if (side) h else w) / 2.0 - 4.0, 8.0 + n * 6.0), 2.0)
                val loopReach = LOOP + n * 8.0
                val trim = markerTrim(endType) / Js.or(Js.hypotOf(loopReach, spread), 1.0)
                path = loop(a, side, out, spread, loopReach, trim)
                // Labels stack beyond the outermost loop, in the order of their transitions.
                val furthest = LOOP + (loopCount[ce.src] - 1) * 8.0
                val lh = label?.measured?.height ?: 0.0
                val below = loopText[ce.src] + lh / 2.0
                loopText[ce.src] += lh
                ce.labelX = if (side) a.x + out + furthest + 4.0 + ce.labelW / 2.0 else a.x
                ce.labelY = if (side) a.y - loopHeight[ce.src] / 2.0 + below else a.y + out + furthest * 0.75 + 4.0 + below
            } else {
                var route = ce.route.copyOf()
                if (route.size < 6) {
                    val a = cnodes[ce.src]
                    val b = cnodes[ce.dst]
                    route = doubleArrayOf(a.x, a.y, 0.0, b.x, b.y, 0.0)
                }
                val leaves = reach.of(ce.src, endSide(route, 0, cnodes[ce.src]))
                val arrives = reach.of(ce.dst, endSide(route, route.size - 3, cnodes[ce.dst]))
                attach(route, 0, ce.src, cnodes, views)
                attach(route, route.size - 3, ce.dst, cnodes, views)
                val composite = anchors[k]
                if (composite != null) {
                    val g = cnodes[composite]
                    val inward = views[ce.src].kind == StateKind.HIDDEN
                    val at = if (inward) 0 else route.size - 3
                    val near = (g.dir == Dir.TB || g.dir == Dir.LR) == inward
                    val point = if (vertical(g.dir)) {
                        doubleArrayOf(route[at], g.y + (if (near) views[composite].titleH - g.h / 2.0 else g.h / 2.0), 0.0)
                    } else {
                        doubleArrayOf(g.x + (if (near) -g.w / 2.0 else g.w / 2.0), route[at + 1], 1.0)
                    }
                    route = if (inward) point + route else route + point
                }
                path = routePath(route, null, 0.0, markerTrim(endType), leaves, arrives)
            }
            routes.add(StateRoute(drawn[k], path, label, ce.labelX, ce.labelY, ce.src, ce.dst))
        }
        return StateLayoutOutcome(
            StateLaidOut(width, height, views, cnodes, viewOf, routes, dividers, order.toArray(), fallback),
            null,
        )
    }

    /** Pele's state loop: out of [a]'s side across the flow and back, [trim] left for the arrowhead. */
    private fun loop(a: CNode, side: Boolean, out: Double, spread: Double, reach: Double, trim: Double): EdgePath {
        // Offsets are given for a loop on the right and turned a quarter for one below.
        fun px(dx: Double, dy: Double): Double = a.x + (if (side) out + dx else -dy)
        fun py(dx: Double, dy: Double): Double = a.y + (if (side) dy else out + dx)
        val args = doubleArrayOf(
            px(0.0, -spread), py(0.0, -spread),
            px(reach, -2.0 * spread), py(reach, -2.0 * spread),
            px(reach, 2.0 * spread), py(reach, 2.0 * spread),
            px(reach * trim, spread + spread * trim), py(reach * trim, spread + spread * trim),
        )
        var edx = px(-reach, -spread) - px(0.0, 0.0)
        var edy = py(-reach, -spread) - py(0.0, 0.0)
        val len = Js.or(Js.hypotOf(edx, edy), 1.0)
        edx /= len
        edy /= len
        return EdgePath(intArrayOf(PathOp.MOVE, PathOp.CUBIC), args, 0.0, 0.0, 0.0, 0.0, px(0.0, spread), py(0.0, spread), edx, edy)
    }

    /** Moves a route end from the layout box onto the drawn shape, and spreads the ends along a bar. */
    private fun attach(route: DoubleArray, at: Int, i: Int, cnodes: List<CNode>, views: List<StateView>) {
        val c = cnodes[i]
        if (c.isGroup) return
        val view = views[i]
        val bar = view.kind == StateKind.FORK || view.kind == StateKind.JOIN
        val other = if (at == 0) 3 else at - 3
        // 0 is the x axis and 1 the y axis; the end sits on a side that faces along `axis`.
        for (axis in intArrayOf(1, 0)) {
            val extent = if (axis == 1) c.h else c.w
            val drawnExtent = if (axis == 1) view.h else view.w
            val breadth = if (axis == 1) view.w else view.h
            val center = if (axis == 1) c.y else c.x
            val cross = if (axis == 1) c.x else c.y
            val delta = route[at + axis] - center
            if (abs(abs(delta) - extent / 2.0) >= 0.5) continue
            route[at + axis] -= Js.sign(delta) * (extent - drawnExtent) / 2.0
            if (bar && breadth > drawnExtent) {
                route[at + 1 - axis] = clamp(route[other + 1 - axis], cross - breadth / 2.0 + 6.0, cross + breadth / 2.0 - 6.0)
            }
            return
        }
    }

    /** The lines between the regions among [items], in the box [left]..[bottom]: side by side or stacked, else outlines. */
    private fun divide(
        owner: Int,
        items: IntList,
        views: List<StateView>,
        cnodes: List<CNode>,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        out: MutableList<StateDivider>,
    ) {
        val regions = IntList()
        for (k in 0 until items.size) if (views[items[k]].kind == StateKind.REGION) regions.add(items[k])
        if (regions.size < 2) return
        fun lo(i: Int, x: Boolean): Double = if (x) cnodes[i].x - cnodes[i].w / 2.0 else cnodes[i].y - cnodes[i].h / 2.0
        fun hi(i: Int, x: Boolean): Double = if (x) cnodes[i].x + cnodes[i].w / 2.0 else cnodes[i].y + cnodes[i].h / 2.0
        for (x in booleanArrayOf(true, false)) {
            val sorted = regions.toArray()
            StableSort.sort(sorted, 0, sorted.size, IntCompare { a, b -> val d = lo(a, x) - lo(b, x); if (d < 0.0) -1 else if (d > 0.0) 1 else a - b })
            var apart = true
            for (k in 1 until sorted.size) if (hi(sorted[k - 1], x) > lo(sorted[k], x) + 0.5) apart = false
            if (!apart) continue
            for (k in 1 until sorted.size) {
                val at = (hi(sorted[k - 1], x) + lo(sorted[k], x)) / 2.0
                if (x) out.add(StateDivider(owner, at, top, at, bottom, null)) else out.add(StateDivider(owner, left, at, right, at, null))
            }
            return
        }
        // Regions that sit neither side by side nor in a stack each get an outline.
        for (k in 0 until regions.size) {
            val c = cnodes[regions[k]]
            out.add(StateDivider(owner, 0.0, 0.0, 0.0, 0.0, Box(c.x - c.w / 2.0, c.y - c.h / 2.0, c.w, c.h)))
        }
    }

    /** Picks where a composite state's title sits in its title bar so that edges entering from above do not cross it. */
    private fun titleX(c: CNode, width: Double, crossings: Crossings): Double {
        val xs = crossings.get(Js.round(c.y - c.h / 2.0))
        if (xs == null || width == 0.0) return c.x
        val left = c.x - c.w / 2.0
        val half = width / 2.0
        var best = c.x
        var bestGap = -1.0
        for (x in doubleArrayOf(c.x, left + GROUP_PAD + half, left + c.w - GROUP_PAD - half)) {
            var gap = Double.POSITIVE_INFINITY
            for (k in 0 until xs.size) {
                val cx = xs[k]
                if (cx > left && cx < left + c.w) gap = min(gap, abs(cx - x) - half)
            }
            if (gap >= 6.0) return x
            if (gap > bestGap + 0.5) {
                bestGap = gap
                best = x
            }
        }
        return best
    }

    /**
     * Composite states redeclared inside each other form a ring with no way in from the top level:
     * one member of each ring moves to the top level, which leaves a tree.
     */
    private fun breakRings(logical: IntArray, states: Int) {
        val kids = ArrayList<IntList>(states)
        for (i in 0 until states) kids.add(IntList())
        val queue = IntList()
        val placed = BooleanArray(states)
        for (i in 0 until states) {
            if (logical[i] == -1) {
                placed[i] = true
                queue.add(i)
            } else {
                kids[logical[i]].add(i)
            }
        }
        var done = 0
        fun settle() {
            while (done < queue.size) {
                val list = kids[queue[done]]
                for (k in 0 until list.size) {
                    val kid = list[k]
                    if (placed[kid]) continue
                    placed[kid] = true
                    queue.add(kid)
                }
                done++
            }
        }
        settle()
        val seen = IntArray(states) { -1 }
        for (i in 0 until states) {
            if (placed[i]) continue
            var ring = i
            while (seen[ring] != i) {
                seen[ring] = i
                ring = logical[ring]
            }
            logical[ring] = -1
            placed[ring] = true
            queue.add(ring)
            settle()
        }
    }

    /**
     * Keeps every view within the nesting the layout takes: what would sit more than
     * [PeleLayout.MAX_NESTING] groups deep goes into the deepest group that may still hold members, so
     * the groups past the cap are drawn empty with their contents beside them. The source alone does not
     * bound the nesting: Mermaid puts a state where it is first used, so composite states each used in
     * the one before nest one more each, and regions and the unseen groups for notes and
     * self-transitions add levels. Breadth first from the top level, no recursion.
     */
    private fun capNesting(cnodes: List<CNode>) {
        val total = cnodes.size
        val children = ArrayList<IntList>(total)
        for (i in 0 until total) children.add(IntList())
        val queue = IntList()
        for (i in 0 until total) {
            val p = cnodes[i].parent
            if (p >= 0) children[p].add(i) else queue.add(i)
        }
        // How many groups each view is in, and the group that takes its members: itself, or at the cap
        // the group it is in.
        val depth = IntArray(total)
        val host = IntArray(total)
        var q = 0
        while (q < queue.size) {
            val i = queue[q]
            q++
            host[i] = if (depth[i] < PeleLayout.MAX_NESTING) i else cnodes[i].parent
            val kids = children[i]
            for (k in 0 until kids.size) {
                val kid = kids[k]
                cnodes[kid].parent = host[i]
                depth[kid] = depth[host[i]] + 1
                queue.add(kid)
            }
        }
    }

    /** Whether no view is nested deeper than the layout takes. */
    private fun nestingFits(cnodes: List<CNode>): Boolean {
        for (i in cnodes.indices) {
            var p = cnodes[i].parent
            var depth = 0
            while (p >= 0) {
                depth++
                if (depth > PeleLayout.MAX_NESTING) return false
                p = cnodes[p].parent
            }
        }
        return true
    }
}
