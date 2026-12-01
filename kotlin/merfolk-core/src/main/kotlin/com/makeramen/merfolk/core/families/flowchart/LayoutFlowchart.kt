package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.CEdge
import com.makeramen.merfolk.core.layout.pele.CNode
import com.makeramen.merfolk.core.layout.pele.Crossings
import com.makeramen.merfolk.core.layout.pele.Dir
import com.makeramen.merfolk.core.layout.pele.LayeredOptions
import com.makeramen.merfolk.core.layout.pele.PeleLayout
import com.makeramen.merfolk.core.layout.pele.clusterTitleX
import com.makeramen.merfolk.core.layout.pele.cnode
import com.makeramen.merfolk.core.layout.pele.endSide
import com.makeramen.merfolk.core.layout.pele.inheritCrossedDirections
import com.makeramen.merfolk.core.layout.pele.loopPath
import com.makeramen.merfolk.core.layout.pele.markCrossings
import com.makeramen.merfolk.core.layout.pele.shiftLayout
import com.makeramen.merfolk.core.layout.pele.titleCrossed
import kotlin.math.ceil

// A flowchart's layout with the Pele port: internal tier. merfolk's code, after the layout half of
// Pele's flowchart renderer (src/diagrams/flowchart/render.ts at 3a2f075): how it builds the
// layout's nodes and edges from a flowchart, grows a node for its self-loops, places cluster titles
// and moves route ends onto the shapes. Port changes line by line to LayoutFlowchart.swift.
// Arithmetic and sqrt only (tools/check-float-ops.sh).

/** A layout, or why there is none ("stopped" when the [Control] said stop). */
internal class FlowLayoutOutcome(val layout: PositionedLayout?, val error: String?)

/**
 * The spacing the layout uses: the theme's ([of]), or Pele's tight variant of it ([compact]) when
 * the planner tightens a diagram to fit a phone (layout strategy doc, section 4.2, tier 1).
 */
@MerfolkInternal
public class LayoutSpacing(
    public val nodeSpacing: Double,
    public val rankSpacing: Double,
    public val edgeSpacing: Double,
    public val portSpacing: Double,
    public val clusterPadding: Double,
) {
    /**
     * Pele's tight flowchart (`src/diagrams/flowchart/render.ts` at 3a2f075): half the node spacing,
     * three quarters of the rank spacing, and clusters padded 12 instead of 20. Edge and port
     * spacing stay.
     */
    public fun compact(): LayoutSpacing =
        LayoutSpacing(nodeSpacing * 0.5, rankSpacing * 0.75, edgeSpacing, portSpacing, COMPACT_CLUSTER_PADDING)

    public companion object {
        /** Pele's tight cluster padding. */
        public const val COMPACT_CLUSTER_PADDING: Double = 12.0

        /** The theme's spacing. */
        @JvmStatic
        public fun of(metrics: ThemeMetrics): LayoutSpacing =
            LayoutSpacing(metrics.nodeSpacing, metrics.rankSpacing, metrics.edgeSpacing, metrics.portSpacing, metrics.clusterPadding)
    }
}

internal object LayoutFlowchart {
    // Pele's flowchart renderer: the title's room above a cluster's contents is its height plus
    // this, and the title's centre sits this far below the cluster's top plus half its height.
    private const val TITLE_ROOM = 16.0
    private const val TITLE_TOP = 8.0

    // A cluster is at least as wide as its title plus its padding on both sides, less this.
    private const val TITLE_WIDTH_SLACK = 12.0

    // Pele's edge label room: the measured label plus 12 across and 4 along; the patch drawn
    // behind it is the label plus 8 across.
    private const val LABEL_ROOM_X = 12.0
    private const val LABEL_ROOM_Y = 4.0
    const val LABEL_PATCH_X: Double = 8.0

    // A self-loop's label: the node grows by this much beyond the label on each side, across the
    // flow (12) or along it (8).
    private const val LOOP_LABEL_ACROSS = 12.0
    private const val LOOP_LABEL_ALONG = 8.0

    // Of a straight side, this much at each end is kept clear of edges, for the corner.
    private const val CORNER = 12.0

    /**
     * Lays out [model]. [shapes], [nodeLabels], [edgeLabels] and [titles] are per node, edge and
     * cluster, in model order. Charges [control] at loop level; returns "stopped" when it says stop.
     * [spacing] and [direction] (the top level's; a cluster's own stays) are the theme's and the
     * model's unless the planner adapts them.
     */
    fun layout(
        model: FlowchartModel,
        shapes: List<LayoutNodeInput>,
        edgeLabels: List<TextMeasurement?>,
        titles: List<TextMeasurement?>,
        theme: Theme,
        control: Control,
        spacing: LayoutSpacing = LayoutSpacing.of(theme.metrics),
        direction: FlowDirection = model.direction,
    ): FlowLayoutOutcome {
        val m = theme.metrics
        val nc = model.clusters.size
        val nn = model.nodes.size
        val pad = spacing.clusterPadding

        // Layout nodes: the clusters, last closed first (Pele's order: outer before inner), then the
        // nodes. `seq` is that order; a cluster takes the smallest of its members' in the layout.
        val cnodes = ArrayList<CNode>(nc + nn)
        val clusterAt = IntArray(nc)
        val index = HashMap<String, Int>() // lookup only, never iterated
        for (j in nc - 1 downTo 0) {
            val cluster = model.clusters[j]
            val title = titles[j]
            val tw = title?.width ?: 0.0
            val th = title?.height ?: 0.0
            val c = cnode(0.0, 0.0)
            c.isGroup = true
            c.dir = cluster.direction?.let { dir(it) }
            c.padX = pad
            // Without a title, Pele keeps its untightened group padding above the contents.
            c.padTop = if (th > 0.0) th + TITLE_ROOM else m.clusterPadding
            c.padBottom = pad
            c.minW = tw + 2 * pad - TITLE_WIDTH_SLACK
            c.seq = cnodes.size.toDouble()
            clusterAt[j] = cnodes.size
            index[cluster.id] = cnodes.size
            cnodes.add(c)
        }
        val nodeAt = cnodes.size
        for (i in 0 until nn) {
            val c = cnode(shapes[i].width, shapes[i].height)
            c.seq = cnodes.size.toDouble()
            index[model.nodes[i].id] = cnodes.size
            cnodes.add(c)
        }
        for (j in 0 until nc) {
            val parent = model.clusters[j].parent
            cnodes[clusterAt[j]].parent = if (parent == null) -1 else (index[parent] ?: -1)
        }
        for (i in 0 until nn) {
            val parent = model.nodes[i].parent
            cnodes[nodeAt + i].parent = if (parent == null) -1 else (index[parent] ?: -1)
        }
        val ends = ArrayList<IntArray>(model.edges.size)
        for (edge in model.edges) ends.add(intArrayOf(index[edge.from] ?: -1, index[edge.to] ?: -1))
        inheritCrossedDirections(cnodes, ends)

        val rootDir = dir(direction)
        // The direction a node's or cluster's contents flow in: its own, else its nearest ancestor's.
        fun flowOf(i: Int): Dir {
            var d: Dir? = cnodes[i].dir
            var p = cnodes[i].parent
            var hops = 0
            while (d == null && p >= 0 && hops < 10000) {
                d = cnodes[p].dir
                p = cnodes[p].parent
                hops++
            }
            return d ?: rootDir
        }
        // Whether the flow around a node runs across: its first ancestor with a direction decides.
        fun flowsSideways(i: Int): Boolean = sideways(cnodes, i, rootDir)
        // How much of each side edges may spread along (Pele's shape spans, for merfolk's shapes).
        for (j in 0 until nc) cnodes[clusterAt[j]].span = Double.POSITIVE_INFINITY
        for (i in 0 until nn) {
            val s = shapes[i]
            val sideways = flowsSideways(nodeAt + i)
            val g = s.geometry
            cnodes[nodeAt + i].span = if (g == null) span(model.nodes[i].shape, s.width, s.height, sideways) else if (sideways) g.spanAcross else g.spanDown
        }

        val cedges = ArrayList<CEdge>(model.edges.size)
        for (e in model.edges.indices) {
            val edge = model.edges[e]
            val src = ends[e][0]
            val dst = ends[e][1]
            if (src < 0 || dst < 0) return FlowLayoutOutcome(null, "edge $e: an end is not in the model")
            val label = edgeLabels[e]
            val lw = label?.width ?: 0.0
            val lh = label?.height ?: 0.0
            if (src == dst && !cnodes[src].isGroup) {
                // A self-loop sits beside the node, across the flow, and the node's box grows to hold it.
                if (flowsSideways(src)) {
                    cnodes[src].h += 2 * (m.selfLoopSize + (if (lh > 0.0) lh + LOOP_LABEL_ALONG else 0.0))
                } else {
                    cnodes[src].w += 2 * (m.selfLoopSize + (if (lw > 0.0) lw + LOOP_LABEL_ACROSS else 0.0))
                }
            }
            val ce = CEdge(
                src, dst, edge.length,
                if (lw > 0.0) lw + LABEL_ROOM_X else 0.0,
                if (lh > 0.0) lh + LABEL_ROOM_Y else 0.0,
            )
            // A mark at the start gets a place of its own on its node's side (PeleLayered.kt).
            ce.startMark = edge.startHead != EdgeHead.NONE && edge.stroke != EdgeStroke.INVISIBLE
            cedges.add(ce)
        }

        val options = LayeredOptions(
            nodeSep = spacing.nodeSpacing,
            edgeSep = spacing.edgeSpacing,
            rankSep = spacing.rankSpacing,
            portSep = spacing.portSpacing,
            headRoom = theme.geometry.arrowLength,
        )
        val outcome = PeleLayout.layout(cnodes, cedges, rootDir, options, control)
        val result = outcome.result ?: return FlowLayoutOutcome(null, outcome.error ?: "layout failed")

        val margin = m.diagramPadding
        shiftLayout(cnodes, cedges, margin, margin)
        val width = ceil(result.width + 2 * margin)
        val height = ceil(result.height + 2 * margin)

        // Where edges cross the clusters' top borders, so that titles keep clear of them.
        val crossings = Crossings()
        if (nc > 0) {
            for (ce in cedges) markCrossings(crossings, ce.route)
        }
        val clusters = ArrayList<PositionedCluster>(nc)
        for (j in 0 until nc) {
            val c = cnodes[clusterAt[j]]
            val tw = titles[j]?.width ?: 0.0
            val th = titles[j]?.height ?: 0.0
            val titleX = clusterTitleX(c, tw, crossings, pad)
            val titleY = c.y - c.h / 2 + TITLE_TOP + th / 2
            clusters.add(
                PositionedCluster(
                    Box(c.x - c.w / 2, c.y - c.h / 2, c.w, c.h), titleX, titleY,
                    titleCrossed(c, tw, titleX, crossings), direction(flowOf(clusterAt[j])),
                ),
            )
        }
        val nodes = ArrayList<PositionedNode>(nn)
        for (i in 0 until nn) {
            val c = cnodes[nodeAt + i]
            nodes.add(PositionedNode(c.x, c.y, shapes[i].width, shapes[i].height))
        }

        val edges = ArrayList<PositionedEdge>(model.edges.size)
        // Edges between a cluster and something inside it, whose labels merfolk places (below).
        val inner = BooleanArray(cedges.size)
        val loopSeen = IntArray(cnodes.size)
        for (e in cedges.indices) {
            val ce = cedges[e]
            val label = edgeLabels[e]
            if (ce.src == ce.dst) {
                val c = cnodes[ce.src]
                val w = if (c.isGroup) c.w else shapes[ce.src - nodeAt].width
                val h = if (c.isGroup) c.h else shapes[ce.src - nodeAt].height
                val k = loopSeen[ce.src]
                loopSeen[ce.src] = k + 1
                val sideways = flowsSideways(ce.src)
                val path = loopPath(c, w, h, k, sideways, m.selfLoopSize, 0.0, ce)
                val points = ArrayList<Point>(4)
                var a = 0
                while (a < path.args.size) {
                    points.add(Point(path.args[a], path.args[a + 1]))
                    a += 2
                }
                edges.add(PositionedEdge.Loop(points, labelBox(ce, label), k, sideways))
                continue
            }
            var route = ce.route.copyOf()
            if (route.size < 6) {
                // No route (Pele leaves none only for self-loops, but a layout must not crash on it):
                // centre to centre, as Pele draws an edge to a cluster's own member.
                val a = cnodes[ce.src]
                val b = cnodes[ce.dst]
                route = doubleArrayOf(a.x, a.y, 0.0, b.x, b.y, 0.0)
            }
            val last = route.size - 3
            val startSide = endSide(route, 0, cnodes[ce.src])
            val endSide = endSide(route, last, cnodes[ce.dst])
            ontoOutline(route, 0, 3, startSide, ce.src, cnodes, nodeAt, shapes)
            ontoOutline(route, last, last - 3, endSide, ce.dst, cnodes, nodeAt, shapes)
            if (encloses(cnodes, ce.src, ce.dst) || encloses(cnodes, ce.dst, ce.src)) {
                // An edge between a cluster and something inside it: Pele draws it centre to centre
                // with the label halfway, which is inside the node. merfolk puts the label halfway
                // along the part that shows.
                ce.labelX = (route[0] + route[last]) / 2
                ce.labelY = (route[1] + route[last + 1]) / 2
                inner[e] = true
            }
            val points = ArrayList<Point>(route.size / 3)
            val axes = ArrayList<Int>(route.size / 3)
            var r = 0
            while (r < route.size) {
                points.add(Point(route[r], route[r + 1]))
                axes.add(if (route[r + 2] == 0.0) 0 else 1)
                r += 3
            }
            edges.add(PositionedEdge.Route(points, axes, labelBox(ce, label), startSide, endSide))
        }
        // A self-loop on a cluster reaches out of its box, which the layout did not grow for it
        // (Pele grows only nodes), and the label of a self-loop, or of an edge between a cluster and
        // its own member (placed above), can be wider or taller than the room the layout made for it:
        // the diagram grows to the right and down to hold them, and when one reaches past the left or
        // top edge, everything moves right or down to hold it, with the diagram's padding.
        var right = width
        var bottom = height
        var minX = 0.0
        var minY = 0.0
        for (e in edges.indices) {
            val edge = edges[e]
            if (edge is PositionedEdge.Loop) {
                for (p in edge.points) {
                    if (p.x + margin > right) right = ceil(p.x + margin)
                    if (p.y + margin > bottom) bottom = ceil(p.y + margin)
                    if (p.x < minX) minX = p.x
                    if (p.y < minY) minY = p.y
                }
            } else if (!inner[e]) {
                continue
            }
            val label = edge.label ?: continue
            if (label.x + label.width + margin > right) right = ceil(label.x + label.width + margin)
            if (label.y + label.height + margin > bottom) bottom = ceil(label.y + label.height + margin)
            if (label.x < minX) minX = label.x
            if (label.y < minY) minY = label.y
        }
        if (minX < 0.0 || minY < 0.0) {
            val dx = if (minX < 0.0) ceil(margin - minX) else 0.0
            val dy = if (minY < 0.0) ceil(margin - minY) else 0.0
            return FlowLayoutOutcome(moved(PositionedLayout(right + dx, bottom + dy, nodes, clusters, edges), dx, dy), null)
        }
        return FlowLayoutOutcome(PositionedLayout(right, bottom, nodes, clusters, edges), null)
    }

    /** [layout] moved right by [dx] and down by [dy]; its size is already the moved one. */
    private fun moved(layout: PositionedLayout, dx: Double, dy: Double): PositionedLayout {
        fun box(b: Box): Box = Box(b.x + dx, b.y + dy, b.width, b.height)
        val nodes = ArrayList<PositionedNode>(layout.nodes.size)
        for (n in layout.nodes) nodes.add(PositionedNode(n.centerX + dx, n.centerY + dy, n.width, n.height))
        val clusters = ArrayList<PositionedCluster>(layout.clusters.size)
        for (c in layout.clusters) clusters.add(PositionedCluster(box(c.box), c.titleX + dx, c.titleY + dy, c.titleOverEdges, c.direction))
        val edges = ArrayList<PositionedEdge>(layout.edges.size)
        for (e in layout.edges) {
            val points = ArrayList<Point>(e.points.size)
            for (p in e.points) points.add(Point(p.x + dx, p.y + dy))
            val label = e.label?.let { box(it) }
            when (e) {
                is PositionedEdge.Route -> edges.add(PositionedEdge.Route(points, e.axes, label, e.startSide, e.endSide))
                is PositionedEdge.Loop -> edges.add(PositionedEdge.Loop(points, label, e.index, e.sideways))
            }
        }
        return PositionedLayout(layout.width, layout.height, nodes, clusters, edges)
    }

    /** Whether the cluster [outer] holds [inner], directly or further down. */
    private fun encloses(cnodes: List<CNode>, outer: Int, inner: Int): Boolean {
        if (!cnodes[outer].isGroup) return false
        var p = cnodes[inner].parent
        var hops = 0
        while (p >= 0 && hops <= cnodes.size) {
            if (p == outer) return true
            p = cnodes[p].parent
            hops++
        }
        return false
    }

    /** The patch behind an edge's label, centred where the layout put it; null without a label. */
    private fun labelBox(ce: CEdge, label: TextMeasurement?): Box? {
        if (label == null || !(label.width > 0.0)) return null
        val w = label.width + LABEL_PATCH_X
        val h = label.height
        return Box(ce.labelX - w / 2, ce.labelY - h / 2, w, h)
    }

    /**
     * Moves the route end at [at] from its layout box onto the drawn outline: straight in from the
     * [side] it lies on (Pele's `insetRoute`, with merfolk's outlines), so the route keeps its
     * direction into the node. An end on no side (an edge between a node and a cluster it is in,
     * drawn centre to centre) is clipped along the ray from the centre towards the point at [toward].
     * A cluster end on a side stays where it is: the route meets the cluster's box there.
     */
    private fun ontoOutline(
        route: DoubleArray,
        at: Int,
        toward: Int,
        side: Int,
        i: Int,
        cnodes: List<CNode>,
        nodeAt: Int,
        shapes: List<LayoutNodeInput>,
    ) {
        val c = cnodes[i]
        if (c.isGroup) {
            if (side >= 0) return
            val p = Outline.clip(Boundary.BOX, 0.0, c.x, c.y, c.w / 2, c.h / 2, route[toward], route[toward + 1])
            route[at] = p.x
            route[at + 1] = p.y
            return
        }
        val shape = shapes[i - nodeAt]
        val hw = shape.width / 2
        val hh = shape.height / 2
        val polygon = shape.geometry?.outline
        if (side == 0 || side == 2) {
            val amount = Outline.inset(shape.boundary, shape.cornerRadius, hw, hh, side, route[at] - c.x, polygon) + (c.h - shape.height) / 2
            route[at + 1] += if (side == 0) amount else -amount
        } else if (side >= 0) {
            val amount = Outline.inset(shape.boundary, shape.cornerRadius, hw, hh, side, route[at + 1] - c.y, polygon) + (c.w - shape.width) / 2
            route[at] += if (side == 3) amount else -amount
        } else {
            val p = Outline.clip(shape.boundary, shape.cornerRadius, c.x, c.y, hw, hh, route[toward], route[toward + 1], polygon)
            route[at] = p.x
            route[at + 1] = p.y
        }
    }

    /**
     * How much of a side of a node edges may spread along, centred on its middle: Pele's shape
     * spans (`svg/shapes.ts`) for the shapes merfolk has, from its drawn size. [sideways] is true
     * when the flow runs across, so edges meet the left and right sides.
     */
    fun span(shape: NodeShape, w: Double, h: Double, sideways: Boolean): Double {
        val side = if (sideways) h else w
        val s = when (shape) {
            NodeShape.RECTANGLE, NodeShape.ROUND -> side - 2 * CORNER
            NodeShape.STADIUM -> if (sideways) h * 0.6 else w - h
            NodeShape.DIAMOND, NodeShape.CIRCLE -> side * 0.6
            // The other shapes carry their own spans (NodeGeometry).
            else -> side - 2 * CORNER
        }
        return if (s > 0.0) s else 0.0
    }

    /**
     * Whether a cluster's own `direction` is drawn as the top level's: an edge crosses the cluster
     * (one end inside, one outside), so the layout drops its direction (Mermaid's rule,
     * [inheritCrossedDirections], run on the graph [layout] builds), and no cluster around it keeps
     * one of its own. Turning the top level would then turn a direction the source wrote.
     */
    fun ownDirectionFollowsTop(model: FlowchartModel): Boolean {
        val nc = model.clusters.size
        val nn = model.nodes.size
        // The layout's graph, without sizes: cluster j at j, node i at nc + i. Ids map as in
        // [layout], clusters first and then nodes, so a node that shares a cluster's id wins.
        val cnodes = ArrayList<CNode>(nc + nn)
        val index = HashMap<String, Int>() // lookup only, never iterated
        for (j in 0 until nc) {
            val c = cnode(0.0, 0.0)
            c.isGroup = true
            c.dir = model.clusters[j].direction?.let { dir(it) }
            index[model.clusters[j].id] = j
            cnodes.add(c)
        }
        for (i in 0 until nn) {
            index[model.nodes[i].id] = nc + i
            cnodes.add(cnode(0.0, 0.0))
        }
        for (j in 0 until nc) {
            val parent = model.clusters[j].parent
            cnodes[j].parent = if (parent == null) -1 else (index[parent] ?: -1)
        }
        for (i in 0 until nn) {
            val parent = model.nodes[i].parent
            cnodes[nc + i].parent = if (parent == null) -1 else (index[parent] ?: -1)
        }
        val ends = ArrayList<IntArray>(model.edges.size)
        for (edge in model.edges) ends.add(intArrayOf(index[edge.from] ?: -1, index[edge.to] ?: -1))
        inheritCrossedDirections(cnodes, ends)
        for (j in 0 until nc) {
            if (model.clusters[j].direction == null) continue
            // Its own direction, else the nearest one kept around it; none is the top level's.
            var kept = cnodes[j].dir != null
            var p = cnodes[j].parent
            var hops = 0
            while (!kept && p >= 0 && hops < nc + nn) {
                kept = cnodes[p].dir != null
                p = cnodes[p].parent
                hops++
            }
            if (!kept) return true
        }
        return false
    }

    /**
     * Whether the flow around each node and cluster of [model] runs across, as [layout] decides it
     * with [direction] at the top level: node i at i, cluster j at the node count plus j. A
     * cluster's own direction counts unless an edge crosses it ([inheritCrossedDirections]); then
     * the nearest one kept around it does, else [direction]. A scene that sizes a node before layout
     * for what goes on one of its sides (ER's self-relationships) asks this, so its box and the
     * layout agree.
     */
    fun flowsSideways(model: FlowchartModel, direction: FlowDirection): BooleanArray {
        val nc = model.clusters.size
        val nn = model.nodes.size
        // The layout's graph, without sizes, built as [layout] builds it: the clusters last first,
        // then the nodes, ids mapped in that order.
        val cnodes = ArrayList<CNode>(nc + nn)
        val clusterAt = IntArray(nc)
        val index = HashMap<String, Int>() // lookup only, never iterated
        for (j in nc - 1 downTo 0) {
            val c = cnode(0.0, 0.0)
            c.isGroup = true
            c.dir = model.clusters[j].direction?.let { dir(it) }
            clusterAt[j] = cnodes.size
            index[model.clusters[j].id] = cnodes.size
            cnodes.add(c)
        }
        val nodeAt = cnodes.size
        for (i in 0 until nn) {
            index[model.nodes[i].id] = cnodes.size
            cnodes.add(cnode(0.0, 0.0))
        }
        for (j in 0 until nc) {
            val parent = model.clusters[j].parent
            cnodes[clusterAt[j]].parent = if (parent == null) -1 else (index[parent] ?: -1)
        }
        for (i in 0 until nn) {
            val parent = model.nodes[i].parent
            cnodes[nodeAt + i].parent = if (parent == null) -1 else (index[parent] ?: -1)
        }
        val ends = ArrayList<IntArray>(model.edges.size)
        for (edge in model.edges) ends.add(intArrayOf(index[edge.from] ?: -1, index[edge.to] ?: -1))
        inheritCrossedDirections(cnodes, ends)
        val rootDir = dir(direction)
        val out = BooleanArray(nn + nc)
        for (i in 0 until nn) out[i] = sideways(cnodes, nodeAt + i, rootDir)
        for (j in 0 until nc) out[nn + j] = sideways(cnodes, clusterAt[j], rootDir)
        return out
    }

    /** Whether the flow around layout node [i] runs across: its first ancestor with a direction decides, else [rootDir]. */
    private fun sideways(cnodes: List<CNode>, i: Int, rootDir: Dir): Boolean {
        var d: Dir? = null
        var p = cnodes[i].parent
        var hops = 0
        while (p >= 0 && d == null && hops < 10000) {
            d = cnodes[p].dir
            p = cnodes[p].parent
            hops++
        }
        val flow = d ?: rootDir
        return flow == Dir.LR || flow == Dir.RL
    }

    private fun dir(d: FlowDirection): Dir = when (d) {
        FlowDirection.TB -> Dir.TB
        FlowDirection.BT -> Dir.BT
        FlowDirection.LR -> Dir.LR
        FlowDirection.RL -> Dir.RL
    }

    private fun direction(d: Dir): FlowDirection = when (d) {
        Dir.TB -> FlowDirection.TB
        Dir.BT -> FlowDirection.BT
        Dir.LR -> FlowDirection.LR
        Dir.RL -> FlowDirection.RL
    }
}
