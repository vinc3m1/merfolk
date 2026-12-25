package com.makeramen.merfolk.core

// The mindmap's layout and scene: internal. Port changes line by line to MindmapScene.swift.
// Arithmetic, sqrt, floor, ceil, min, max and abs only (tools/check-float-ops.sh).
//
// The layout is obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/mindmap/render.ts (MIT License,
// Copyright (c) 2026 kepano; the full notice is in THIRD_PARTY_NOTICES.md): a tidy tree, not
// Mermaid's. Mermaid 12.2.0 lays mindmaps out with cose-bilkent, a force-directed layout that
// starts from random positions; merfolk needs the same picture in both languages every time, so it
// takes Pele's deterministic layout instead: the root's branches split to its right and left where
// the two sides are closest in height, each subtree stacked in a band of its own, children one
// column further out, curves between a parent's side and its child's. For a narrow view (the
// adaptive policy, Pele's `turnToFit`) the same tree is drawn as an outline running down: each
// level set in under its parent, links dropping from under the parent and turning in.
//
// What is drawn is Mermaid's redux-color mindmap in the neo look (neo-lite's): each node in its shape
// (Mermaid's node type; a node without brackets is a rounded box, as the redux themes draw it),
// filled and outlined (2 wide) in its branch's colour `cScale<section + 1>` and labelled in
// `cScaleLabel<section + 1>`; the root filled with `mainBkg`, outlined in `cScale0` and labelled in
// `nodeBorder`; every node casting the shared 4,4 `shadowColor` shadow; each link in `nodeBorder`, as
// wide as Mermaid's neo `.edge-depth-<n>` rules make it (8 from the root down to 2). Shapes are sized as
// Pele sizes them, except the cloud and the bang, which are Mermaid's outlines (NodeShapes, its
// arcs as Bézier curves). Labels are Markdown, wrapped at `mindmap.maxNodeWidth` (200) unless
// `markdownAutoWrap` is false. Icons are data only: merfolk has no icon font, and Pele too gives an
// icon it has not got no room.

internal object MindmapScene {
    // Pele's spacing.
    private const val GAP_X = 36.0
    private const val GAP_Y = 8.0
    private const val GROUP_GAP = 18.0
    private const val BRANCH_GAP_X = 52.0
    private const val BRANCH_GAP_Y = 28.0
    private const val TEXT_PAD = 6.0
    private const val INDENT = 28.0
    private const val STEM = 12.0
    private const val BEND = 8.0
    private const val ROW_GAP = 10.0
    private const val PAD_X = 18.0
    private const val PAD_Y = 12.0
    private const val MIN_FIT = 72.0

    /** A node's shape as drawn. */
    private const val BOX = 0
    private const val ROUNDED = 1
    private const val CIRCLE = 2
    private const val HEXAGON = 3
    private const val OUTLINE = 4 // the cloud and the bang: NodeShapes' outline
    private const val STADIUM = 5

    /** The colour tokens a mindmap draws with, besides the base palette's. */
    fun fill(section: Int?): String = if (section == null) Tokens.MAIN_BKG else "cScale" + (section + 1)

    fun outline(section: Int?): String = if (section == null) "cScale0" else "cScale" + (section + 1)

    fun labelColor(section: Int?): String = if (section == null) Tokens.NODE_BORDER else "cScaleLabel" + (section + 1)

    private val EXTRA_TOKENS: List<String> by lazy {
        val out = ArrayList<String>()
        for (k in 0..11) out.add("cScale$k")
        for (k in 1..11) out.add("cScaleLabel$k")
        out
    }

    /**
     * Mermaid's `.edge-depth-<k>` stroke width for a link whose parent has [parentLevel]: `k` is the
     * level plus one; up to 10 the width is `max(10 - 2k, 2)`, past that the plain `.edge` rule's 3.
     */
    fun edgeWidth(parentLevel: Int): Double {
        val k = parentLevel + 1
        if (k > 10) return 3.0
        val w = 10.0 - 2.0 * k
        return if (w > 2.0) w else 2.0
    }

    /** One laid-out map: node boxes (centre x, top y), shapes, and the links. */
    private class Laid(n: Int) {
        val w = DoubleArray(n)
        val h = DoubleArray(n)
        val x = DoubleArray(n)
        val y = DoubleArray(n)
        val kind = IntArray(n)
        val outline = arrayOfNulls<NodeGeometry>(n)
        val edges = ArrayList<List<PathCommand>>()
        val edgePoints = ArrayList<List<Point>>()
        var minX = 0.0
        var minY = 0.0
        var width = 0.0
        var height = 0.0
    }

    /** Label sizes for a layout: measured, or guessed for the size estimate. */
    private class Labels(val width: DoubleArray, val height: DoubleArray)

    fun scene(
        model: MindmapModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult {
        val n = model.nodes.size
        val size = theme.metrics.fontSize
        val budget = viewport.budget(size)
        val adaptive = policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY
        var fallback = false

        fun measure(down: Boolean): Pair<List<TextRequest>, List<TextMeasurement>>? {
            val requests = requests(model, theme, down, budget)
            if (!control.charge(requests.size.toLong())) return null
            var measured = Planner.measureOnce(measurer, requests)
            if (!control.charge(0)) return null
            if (measured == null) {
                fallback = true
                measured = TestTextMeasurer().measure(requests)
            }
            return Pair(requests, measured)
        }

        var m = measure(false) ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        var laid = layout(model, theme, labelsOf(m.second), false)
        var down = false
        var layouts = 1
        var rounds = 1
        val adaptations = ArrayList<String>()
        var decision = AdaptationDecision.NONE
        val flip = FlipPolicy.of(adaptive && MindmapFamily.canFlip(model), budget, viewport.streaming, prior)
        if (flip.tries(laid.width)) {
            val m2 = measure(true) ?: return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
            rounds++
            val turned = layout(model, theme, labelsOf(m2.second), true)
            layouts++
            if (flip.narrower(turned.width, laid.width)) {
                laid = turned
                m = m2
                down = true
                adaptations.add(Adaptations.FLIP_DIRECTION)
                decision = AdaptationDecision.FLIPPED
            }
        }
        if (!control.charge(n.toLong())) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val floor = viewport.widthClass.floor
        val fitTextSize = if (!viewport.widthClass.isBounded || !(laid.width > floor)) size else size * (floor / laid.width)
        val report = AdaptationReport(
            adaptations, fallback, policy, if (policy == LayoutPolicy.ADAPTIVE) viewport.widthClass else WidthClass.UNBOUNDED,
            if (down) FlowDirection.TB else null, null, 0, !viewport.widthClass.isBounded || laid.width <= budget, fitTextSize,
            rounds, layouts, decision,
        )
        return SceneResult(build(model, laid, m.first, m.second, theme, report, control), emptyList())
    }

    /**
     * The size guess for [model]: the layout run on labels guessed from their length (0.6 em a
     * character, wrapped at the wrap width, 1.25 em a line), turned into an outline under
     * [LayoutPolicy.ADAPTIVE] as the scene does when that is narrower.
     */
    fun estimate(model: MindmapModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.nodes.isEmpty()) return EstimatedSize.ZERO
        val theme = Theme.NEO_LITE
        val budget = viewport.budget(theme.metrics.fontSize)
        val across = layout(model, theme, guess(model, theme, false, budget), false)
        var w = across.width
        var h = across.height
        if (policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY && w > budget && model.nodes.size > 1) {
            val turned = layout(model, theme, guess(model, theme, true, budget), true)
            if (turned.width < w) {
                w = turned.width
                h = turned.height
            }
        }
        return EstimatedSize(w, h)
    }

    // ---- Labels ----

    /** Each node's depth (the root's 0): parents come before their children. */
    private fun depths(model: MindmapModel): IntArray {
        val depth = IntArray(model.nodes.size)
        for (k in model.nodes.indices) {
            val p = model.nodes[k].parent ?: continue
            if (p < 0 || p >= k) continue
            depth[k] = depth[p] + 1
        }
        return depth
    }

    /**
     * Where each label wraps: the wrap width, or in an outline the room the view has less what the
     * node's level is set in (at least 72), as Pele fits its outline rows; nowhere when the config turns
     * `markdownAutoWrap` off, as in a flowchart.
     */
    private fun fit(model: MindmapModel, theme: Theme, down: Boolean, budget: Double, depth: Int): Double {
        if (!model.markdownAutoWrap) return Double.POSITIVE_INFINITY
        val wrap = model.maxNodeWidth
        if (!down || budget == Double.POSITIVE_INFINITY) return wrap
        val room = budget - 2.0 * theme.metrics.diagramPadding
        var f = room - depth * INDENT - 2.0 * TEXT_PAD
        if (f < MIN_FIT) f = MIN_FIT
        return if (f < wrap) f else wrap
    }

    private fun requests(model: MindmapModel, theme: Theme, down: Boolean, budget: Double): List<TextRequest> {
        val depth = depths(model)
        val out = ArrayList<TextRequest>(model.nodes.size)
        for (k in model.nodes.indices) {
            val node = model.nodes[k]
            out.add(TextRequest(node.text, theme.metrics.fontSize, fit(model, theme, down, budget, depth[k]), 400, node.spans))
        }
        return out
    }

    private fun labelsOf(measured: List<TextMeasurement>): Labels {
        val w = DoubleArray(measured.size)
        val h = DoubleArray(measured.size)
        for (k in measured.indices) {
            w[k] = measured[k].width
            h[k] = measured[k].height
        }
        return Labels(w, h)
    }

    private fun guess(model: MindmapModel, theme: Theme, down: Boolean, budget: Double): Labels {
        val size = theme.metrics.fontSize
        val depth = depths(model)
        val w = DoubleArray(model.nodes.size)
        val h = DoubleArray(model.nodes.size)
        for (k in model.nodes.indices) {
            val wrap = fit(model, theme, down, budget, depth[k])
            if (wrap == Double.POSITIVE_INFINITY) {
                // Kept on the lines written: as wide as the longest.
                val text = model.nodes[k].text
                var longest = 0
                var count = 1
                var length = 0
                for (u in text) {
                    if (u == '\n') {
                        count++
                        length = 0
                        continue
                    }
                    length++
                    if (length > longest) longest = length
                }
                w[k] = longest * 0.6 * size
                h[k] = count * 1.25 * size
                continue
            }
            val natural = model.nodes[k].text.length * 0.6 * size
            val lines = if (natural > wrap) ceil(natural / wrap) else 1.0
            w[k] = if (natural > wrap) wrap else natural
            h[k] = lines * 1.25 * size
        }
        return Labels(w, h)
    }

    // ---- Layout ----

    /** The node's drawn shape: its own, except an outline's root, which is a pill unless it is a box. */
    private fun kindOf(shape: MindmapShape, root: Boolean, down: Boolean): Int {
        if (down && root && shape != MindmapShape.RECT && shape != MindmapShape.ROUNDED_RECT && shape != MindmapShape.DEFAULT) return STADIUM
        return when (shape) {
            MindmapShape.RECT -> BOX
            MindmapShape.DEFAULT, MindmapShape.ROUNDED_RECT -> ROUNDED
            MindmapShape.CIRCLE -> CIRCLE
            MindmapShape.HEXAGON -> HEXAGON
            MindmapShape.CLOUD, MindmapShape.BANG -> OUTLINE
        }
    }

    /**
     * How far in from its box a link meets node [i] on [side] (1 right, 3 left) at its middle: 0 for
     * every shape Pele draws there, the outline's own distance for the cloud and the bang.
     */
    private fun inset(laid: Laid, i: Int, side: Int): Double {
        val g = laid.outline[i] ?: return 0.0
        val pts = g.outline
        var best = 0.0
        var found = false
        for (k in pts.indices) {
            val a = pts[k]
            val b = pts[if (k + 1 < pts.size) k + 1 else 0]
            if ((a.y <= 0.0 && b.y >= 0.0) || (a.y >= 0.0 && b.y <= 0.0)) {
                val x = if (a.y == b.y) (if (side == 1) max(a.x, b.x) else min(a.x, b.x)) else a.x + (b.x - a.x) * (0.0 - a.y) / (b.y - a.y)
                if (!found || (side == 1 && x > best) || (side == 3 && x < best)) best = x
                found = true
            }
        }
        if (!found) return 0.0
        val d = if (side == 1) laid.w[i] / 2.0 - best else best + laid.w[i] / 2.0
        return if (d > 0.0) d else 0.0
    }

    private fun layout(model: MindmapModel, theme: Theme, labels: Labels, down: Boolean): Laid {
        val nodes = model.nodes
        val n = nodes.size
        val laid = Laid(n)
        if (n == 0) {
            laid.width = 2.0 * theme.metrics.diagramPadding
            laid.height = laid.width
            return laid
        }
        val size = theme.metrics.fontSize
        val pad = theme.metrics.diagramPadding
        val lineFloor = floor(size * 1.5 + 0.5)
        // Children in order, as index ranges into one array (parents come before children).
        val parent = IntArray(n)
        val depth = IntArray(n)
        val childCount = IntArray(n)
        for (i in 1 until n) {
            var p = nodes[i].parent ?: 0
            if (p < 0 || p >= i) p = 0
            parent[i] = p
            depth[i] = depth[p] + 1
            childCount[p]++
        }
        val childStart = IntArray(n + 1)
        for (i in 0 until n) childStart[i + 1] = childStart[i] + childCount[i]
        val fillAt = IntArray(n)
        val children = IntArray(if (n > 0) n - 1 else 0)
        for (i in 1 until n) {
            val p = parent[i]
            children[childStart[p] + fillAt[p]] = i
            fillAt[p]++
        }

        val w = laid.w
        val h = laid.h
        val anchor = DoubleArray(n)
        for (i in 0 until n) {
            val tw = labels.width[i]
            val th = if (labels.height[i] > lineFloor) labels.height[i] else lineFloor
            val kind = kindOf(nodes[i].shape, i == 0, down)
            laid.kind[i] = kind
            when (kind) {
                BOX, ROUNDED -> {
                    w[i] = max(tw + 2.0 * PAD_X, 2.0 * PAD_X + 12.0)
                    h[i] = th + 2.0 * PAD_Y
                }
                STADIUM -> {
                    h[i] = th + 2.0 * PAD_Y
                    w[i] = tw + h[i] * 0.5 + 2.0 * PAD_X - 8.0
                }
                CIRCLE -> {
                    val d = max(sqrt(tw * tw + th * th) + 16.0, 44.0)
                    w[i] = d
                    h[i] = d
                }
                HEXAGON -> {
                    h[i] = th + 2.0 * PAD_Y
                    w[i] = tw + 2.0 * PAD_X + h[i] / 2.0
                }
                else -> {
                    val shape = if (nodes[i].shape == MindmapShape.BANG) NodeShape.BANG else NodeShape.CLOUD
                    val flow = FlowNode(nodes[i].id, nodes[i].elementId, nodes[i].text, shape, nodes[i].range)
                    val input = NodeShapes.input(flow, tw, labels.height[i], theme, false, 0.0)
                    if (input?.geometry != null) {
                        w[i] = input.width
                        h[i] = input.height
                        laid.outline[i] = input.geometry
                    } else {
                        w[i] = max(tw + 2.0 * PAD_X, 2.0 * PAD_X + 12.0)
                        h[i] = th + 2.0 * PAD_Y
                        laid.kind[i] = ROUNDED
                    }
                }
            }
            anchor[i] = h[i] / 2.0
        }

        // Each subtree takes a band of height `extent`. `rel` is a subtree's offset among its
        // siblings, `own` the node's offset inside its band, and `kids` the offset of its children's bands.
        val extent = DoubleArray(n)
        val rel = DoubleArray(n)
        val own = DoubleArray(n)
        val kids = DoubleArray(n)
        val stacked = DoubleArray(1)

        // Stacks the subtrees children[from, to) of a list top to bottom and returns the height at
        // which their parent's anchor belongs.
        fun stack(base: Int, from: Int, to: Int, gap: Double): Double {
            var y = 0.0
            var last = 0.0
            for (k in from until to) {
                val c = children[base + k]
                rel[c] = y
                val grouped = childCount[c] > 0 || (k + 1 < to && childCount[children[base + k + 1]] > 0)
                last = if (grouped) max(gap, GROUP_GAP) else gap
                y += extent[c] + last
            }
            stacked[0] = y - last
            val a = children[base + from]
            val b = children[base + to - 1]
            return (rel[a] + own[a] + anchor[a] + rel[b] + own[b] + anchor[b]) / 2.0
        }

        // Nodes are in depth-first order, so going backwards visits children before their parent.
        for (i in n - 1 downTo 1) {
            if (childCount[i] == 0) {
                extent[i] = h[i]
                continue
            }
            val top = stack(childStart[i], 0, childCount[i], GAP_Y) - anchor[i]
            val low = min(0.0, top)
            extent[i] = max(stacked[0], top + h[i]) - low
            own[i] = top - low
            kids[i] = -low
        }

        val x = laid.x
        val y = laid.y
        val band = DoubleArray(n)
        val side = IntArray(n)
        if (down) {
            var row = 0.0
            for (i in 0 until n) {
                if (i > 0 && parent[i] == 0) row += ROW_GAP
                x[i] = depth[i] * INDENT + w[i] / 2.0
                y[i] = row
                row += h[i] + ROW_GAP
            }
        } else {
            // The first branches go right and the rest left, split where the two sides are closest in height.
            val count = childCount[0]
            var total = 0.0
            for (k in 0 until count) total += extent[children[k]]
            var split = count
            var best = Double.POSITIVE_INFINITY
            var right = 0.0
            for (k in 1 until count) {
                right += extent[children[k - 1]]
                val diff = abs(2.0 * right - total + (2 * k - count) * BRANCH_GAP_Y)
                if (diff < best) {
                    best = diff
                    split = k
                }
            }
            var from = 0
            var to = split
            var dir = 1
            while (from < count) {
                val middle = stack(0, from, to, BRANCH_GAP_Y)
                for (k in from until to) {
                    val c = children[k]
                    band[c] = rel[c] - middle
                    side[c] = dir
                }
                from = to
                to = count
                dir = -1
            }
            y[0] = -h[0] / 2.0
            for (i in 0 until n) {
                if (i > 0) y[i] = band[i] + own[i]
                for (k in childStart[i] until childStart[i + 1]) {
                    val c = children[k]
                    if (i > 0) {
                        side[c] = side[i]
                        band[c] = band[i] + kids[i] + rel[c]
                    }
                    x[c] = x[i] + side[c] * (w[i] / 2.0 + (if (i > 0) GAP_X else BRANCH_GAP_X) + w[c] / 2.0)
                }
            }
        }

        // Links, in node order: from the parent's side to the child's, or, in an outline, down from
        // under the parent and in to the child's left.
        val trunk = DoubleArray(n)
        for (i in 1 until n) {
            val p = parent[i]
            val cx = x[i]
            val top = y[i]
            val pen = Pen()
            if (down) {
                // It starts where the link to the sibling above turned in, so a shared trunk has no gap.
                // Under the root's rounded end, the trunk starts where that end has come down to the bottom.
                val stem = if (p == 0) min(max(STEM, h[0] / 2.0), INDENT - BEND) else STEM
                val x1 = x[p] - w[p] / 2.0 + min(stem, w[p] / 2.0)
                val y1 = if (trunk[p] != 0.0) trunk[p] else y[p] + h[p]
                val left = cx - w[i] / 2.0
                val x2 = left + inset(laid, i, 3)
                val y2 = top + anchor[i]
                val bend = max(0.0, min(BEND, min(x2 - x1, y2 - y1)))
                trunk[p] = y2 - bend
                pen.moveTo(x1, y1)
                pen.lineTo(x1, y2 - bend)
                // Pele's quadratic `Q x1,y2 x1+bend,y2`, as a cubic.
                pen.cubicTo(x1, y2 - bend / 3.0, x1 + bend / 3.0, y2, x1 + bend, y2)
                pen.lineTo(x2, y2)
            } else {
                val dir = side[i]
                val from = if (dir > 0) 1 else 3
                val x1 = x[p] + dir * (w[p] / 2.0 - inset(laid, p, from))
                val y1 = y[p] + anchor[p]
                val near = cx - dir * w[i] / 2.0
                val x2 = near + dir * inset(laid, i, 4 - from)
                val y2 = top + anchor[i]
                val mid = (x1 + x2) / 2.0
                pen.moveTo(x1, y1)
                pen.cubicTo(mid, y1, mid, y2, x2, y2)
            }
            laid.edges.add(pen.commands)
            laid.edgePoints.add(pen.points)
        }

        var minX = 0.0
        var maxX = 0.0
        var minY = 0.0
        var maxY = 0.0
        for (i in 0 until n) {
            minX = min(minX, x[i] - w[i] / 2.0)
            maxX = max(maxX, x[i] + w[i] / 2.0)
            minY = min(minY, y[i])
            maxY = max(maxY, y[i] + h[i])
        }
        laid.minX = minX - pad
        laid.minY = minY - pad
        laid.width = ceil(maxX - minX + 2.0 * pad)
        laid.height = ceil(maxY - minY + 2.0 * pad)
        return laid
    }

    // ---- Scene ----

    /** [theme]'s palette for [dark] with the mindmap's tokens added, resolved with [source] overrides. */
    private fun palette(theme: Theme, dark: Boolean, source: List<ThemeOverride>, control: Control): Palette {
        val base = if (dark) theme.dark else theme.light
        val resolved = ThemeResolver.forScene(dark, source, control)
        val entries = ArrayList<PaletteEntry>(base.entries.size + EXTRA_TOKENS.size)
        for (e in base.entries) entries.add(PaletteEntry(e.name, resolved.color(e.name) ?: e.color))
        for (t in EXTRA_TOKENS) entries.add(PaletteEntry(t, resolved.color(t) ?: Rgba(0, 0, 0, 0xff)))
        return Palette(entries)
    }

    private fun build(
        model: MindmapModel,
        laid: Laid,
        requests: List<TextRequest>,
        measured: List<TextMeasurement>,
        theme: Theme,
        report: AdaptationReport,
        control: Control,
    ): Scene {
        val nodes = model.nodes
        val n = nodes.size
        val ox = -laid.minX
        val oy = -laid.minY
        val ops = ArrayList<DrawOp>()
        val nodeElements = ArrayList<SceneElement>(n)
        val edgeElements = ArrayList<SceneElement>()

        // Links first, under the nodes.
        for (k in 1 until n) {
            if (k - 1 >= laid.edges.size) break
            val child = nodes[k]
            var p = child.parent ?: 0
            if (p < 0 || p >= k) p = 0
            val width = edgeWidth(nodes[p].level)
            val stroke = Stroke(ColorRef.Token(Tokens.NODE_BORDER), width, emptyList())
            val commands = NodeShapes.shiftCommands(laid.edges[k - 1], ox, oy)
            ops.add(DrawOp.Group(edgeId(model, k), listOf(DrawOp.Path(commands, null, stroke))))
            val pts = ArrayList<Point>()
            var minX = Double.POSITIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            for (pt in laid.edgePoints[k - 1]) {
                val q = Point(pt.x + ox, pt.y + oy)
                pts.add(q)
                minX = min(minX, q.x)
                minY = min(minY, q.y)
                maxX = max(maxX, q.x)
                maxY = max(maxY, q.y)
            }
            val half = width / 2.0
            val bounds = Box(minX - half, minY - half, maxX - minX + width, maxY - minY + width)
            val spoken = LabelText.oneLine(nodes[p].text) + " to " + LabelText.oneLine(child.text)
            edgeElements.add(
                SceneElement(edgeId(model, k), ElementKind.EDGE, bounds, HitShape.Polyline(pts, max(half, 4.0)), null, spoken, n + k - 1, null, child.range),
            )
        }

        // Nodes, the root last so that it is on top of the links that leave it.
        val nodeOps = arrayOfNulls<DrawOp>(n)
        val shadow = ColorRef.Token(Tokens.SHADOW_COLOR)
        val sx = theme.geometry.shadowOffsetX
        val sy = theme.geometry.shadowOffsetY
        for (i in 0 until n) {
            val node = nodes[i]
            val cx = laid.x[i] + ox
            val top = laid.y[i] + oy
            val w = laid.w[i]
            val h = laid.h[i]
            val cy = top + h / 2.0
            val fillRef = ColorRef.Token(fill(node.section))
            val border = Stroke(ColorRef.Token(outline(node.section)), theme.geometry.strokeWidth, emptyList())
            val group = ArrayList<DrawOp>(3)
            val box = Box(cx - w / 2.0, top, w, h)
            val hit: HitShape
            // Each shape: its shadow (the outline offset by the theme's shadow offset), then itself.
            when (laid.kind[i]) {
                BOX -> {
                    group.add(DrawOp.Rect(box.x + sx, box.y + sy, w, h, 0.0, shadow, null))
                    group.add(DrawOp.Rect(box.x, box.y, w, h, 0.0, fillRef, border))
                    hit = HitShape.RoundedRect(box, 0.0)
                }
                ROUNDED -> {
                    val r = min(theme.geometry.cornerRadius, h / 2.0)
                    group.add(DrawOp.Rect(box.x + sx, box.y + sy, w, h, r, shadow, null))
                    group.add(DrawOp.Rect(box.x, box.y, w, h, r, fillRef, border))
                    hit = HitShape.RoundedRect(box, r)
                }
                STADIUM -> {
                    group.add(DrawOp.Rect(box.x + sx, box.y + sy, w, h, h / 2.0, shadow, null))
                    group.add(DrawOp.Rect(box.x, box.y, w, h, h / 2.0, fillRef, border))
                    hit = HitShape.RoundedRect(box, h / 2.0)
                }
                CIRCLE -> {
                    group.add(DrawOp.Ellipse(cx + sx, cy + sy, w / 2.0, w / 2.0, shadow, null))
                    group.add(DrawOp.Ellipse(cx, cy, w / 2.0, w / 2.0, fillRef, border))
                    hit = HitShape.Ellipse(cx, cy, w / 2.0, w / 2.0)
                }
                HEXAGON -> {
                    val mm = h / 4.0
                    val pen = Pen()
                    pen.moveTo(cx - w / 2.0 + mm, top)
                    pen.lineTo(cx + w / 2.0 - mm, top)
                    pen.lineTo(cx + w / 2.0, cy)
                    pen.lineTo(cx + w / 2.0 - mm, top + h)
                    pen.lineTo(cx - w / 2.0 + mm, top + h)
                    pen.lineTo(cx - w / 2.0, cy)
                    pen.close()
                    group.add(DrawOp.Path(NodeShapes.shiftCommands(pen.commands, sx, sy), shadow, null))
                    group.add(DrawOp.Path(pen.commands, fillRef, border))
                    hit = HitShape.Polygon(ArrayList(pen.points))
                }
                else -> {
                    val g = laid.outline[i]
                    val pts = ArrayList<Point>()
                    if (g != null) {
                        for (part in g.parts) {
                            if (part is ShapePart.Path) group.add(DrawOp.Path(NodeShapes.shiftCommands(part.commands, cx + sx, cy + sy), shadow, null))
                        }
                        for (part in g.parts) {
                            if (part is ShapePart.Path) group.add(DrawOp.Path(NodeShapes.shiftCommands(part.commands, cx, cy), fillRef, border))
                        }
                        for (pt in g.outline) pts.add(Point(pt.x + cx, pt.y + cy))
                    }
                    hit = HitShape.Polygon(pts)
                }
            }
            group.add(SceneText.centered(requests[i], measured[i], cx, cy, ColorRef.Token(labelColor(node.section))))
            nodeOps[i] = DrawOp.Group(node.elementId, group)
            nodeElements.add(SceneElement(node.elementId, ElementKind.NODE, box, hit, null, LabelText.oneLine(node.text), i, null, node.range))
        }
        for (i in 1 until n) ops.add(nodeOps[i] ?: continue)
        if (n > 0) nodeOps[0]?.let { ops.add(it) }

        val elements = ArrayList<SceneElement>(nodeElements.size + edgeElements.size)
        elements.addAll(nodeElements)
        elements.addAll(edgeElements)
        val source = theme.sources.overrides(sourceTheme(model))
        return Scene(
            laid.width, laid.height, palette(theme, false, source, control), palette(theme, true, source, control), ops, elements, report,
            model.title, null, source,
        )
    }

    /** The link to node [k]'s element id: `edge:` + node [k]'s, as [MindmapEdge.elementId]. */
    private fun edgeId(model: MindmapModel, k: Int): String = "edge:" + model.nodes[k].elementId.substring(5)

    private fun sourceTheme(model: MindmapModel): List<ThemeOverride> {
        val out = ArrayList<ThemeOverride>(model.themeVariables.size)
        for (v in model.themeVariables) out.add(ThemeOverride(v.name, v.value, v.range))
        return out
    }

    private fun min(a: Double, b: Double): Double = if (a < b) a else b

    private fun max(a: Double, b: Double): Double = if (a > b) a else b

    private fun abs(a: Double): Double = if (a < 0.0) -a else a

    private fun floor(a: Double): Double = kotlin.math.floor(a)

    private fun ceil(a: Double): Double = kotlin.math.ceil(a)

    private fun sqrt(a: Double): Double = kotlin.math.sqrt(a)
}
