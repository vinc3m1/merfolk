package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.layout.pele.CEdge
import com.makeramen.merfolk.core.layout.pele.CNode
import com.makeramen.merfolk.core.layout.pele.Crossings
import com.makeramen.merfolk.core.layout.pele.Dir
import com.makeramen.merfolk.core.layout.pele.EdgePath
import com.makeramen.merfolk.core.layout.pele.LayeredOptions
import com.makeramen.merfolk.core.layout.pele.PathOp
import com.makeramen.merfolk.core.layout.pele.PeleLayout
import com.makeramen.merfolk.core.layout.pele.clusterTitleX
import com.makeramen.merfolk.core.layout.pele.cnode
import com.makeramen.merfolk.core.layout.pele.endSide
import com.makeramen.merfolk.core.layout.pele.markCrossings
import com.makeramen.merfolk.core.layout.pele.routePath
import com.makeramen.merfolk.core.layout.pele.titleCrossed
import com.makeramen.merfolk.core.layout.pele.wrapComponents
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

// A class diagram's layout and scene: internal. Port changes line by line to ClassScene.swift.
// Arithmetic, sqrt, abs, floor, ceil, min and max only (tools/check-float-ops.sh).
//
// After Pele's class renderer (obsidianmd/pele@3a2f075, src/diagrams/class/render.ts and graph.ts,
// MIT, Copyright (c) 2026 kepano; see THIRD_PARTY_NOTICES.md): the graph it draws (namespaces,
// classes, notes, lollipop interfaces; note links and relations), the class box (title compartment
// with annotations, then attributes, then methods), the room it makes for edges and cardinalities,
// the spreading of edge ends along a side, cardinalities beside their ends, and wrapComponents for a
// diagram wider than the viewport. Text is measured with the host's measurer, once, in one batch.
// The markers are Mermaid's (SceneMarkers), and the colours neo-lite's: each class takes a colour
// slot in declaration order, as Mermaid 12.2.0's redux-color does (classBox.ts, styles.js).

internal object ClassScene {
    private const val NODE_SEP = 40.0
    private const val EDGE_SEP = 16.0
    private const val RANK_SEP = 56.0
    private const val GROUP_PAD = 20.0
    private const val LOOP = 26.0

    /** How much further from the middle each later self-relation on a class starts and ends (Pele's 6, under a marker's 12). */
    private const val LOOP_STEP = 12.0
    private const val PAD_X = 12.0
    private const val TITLE_PAD = 8.0
    private const val SECTION_PAD = 6.0
    private const val EMPTY_SECTION = 10.0
    private const val MIN_WIDTH = 64.0
    private const val FOLD = 8.0

    /**
     * Dashed and dotted lines: Mermaid 12.2.0's neo look draws both 2 on and 2 off (`generateDashArray`
     * in `edges.js`), over the stylesheet's `.dashed-line` and `.dotted-line`.
     */
    private val DASHED = listOf(2.0, 2.0)
    private val DOTTED = listOf(2.0, 2.0)

    /** The report's name for moving a diagram's disconnected parts into rows (Pele's wrapComponents). */
    const val WRAP_PARTS: String = "wrapParts"

    // Graph node kinds.
    const val NAMESPACE = 0
    const val CLASS = 1
    const val NOTE = 2
    const val INTERFACE = 3

    /** A node of the drawn graph (Pele's GraphNode): [index] into the model's list of its [kind]. */
    internal class GNode(val kind: Int, val index: Int, val elementId: String, val label: String, val parentId: String?) {
        var parent = -1
        var colorIndex = -1
    }

    /** An edge of the drawn graph: a note's link ([relation] -1) or a relation. */
    internal class GEdge(
        val relation: Int,
        val elementId: String,
        val source: Int,
        val target: Int,
        val label: String?,
        val start: MarkerKind?,
        val end: MarkerKind?,
        val startLabel: String,
        val endLabel: String,
        val dash: List<Double>,
    )

    internal class Graph(val nodes: List<GNode>, val edges: List<GEdge>)

    private fun marker(t: ClassRelationType): MarkerKind? = when (t) {
        ClassRelationType.AGGREGATION -> MarkerKind.AGGREGATION
        ClassRelationType.EXTENSION -> MarkerKind.EXTENSION
        ClassRelationType.COMPOSITION -> MarkerKind.COMPOSITION
        ClassRelationType.DEPENDENCY -> MarkerKind.DEPENDENCY
        ClassRelationType.LOLLIPOP -> MarkerKind.LOLLIPOP
        ClassRelationType.NONE -> null
    }

    /**
     * Pele's buildClassGraph: what is drawn. With `hierarchicalNamespaces` off, only the namespaces
     * the source declares are kept, each named in full, and what is in another goes to the nearest
     * declared one around it.
     */
    fun graph(model: ClassModel): Graph {
        val hierarchical = model.config.hierarchicalNamespaces
        val nodes = ArrayList<GNode>()
        val edges = ArrayList<GEdge>()
        val namespaceAt = HashMap<String, Int>() // lookup only, never iterated
        val classAt = HashMap<String, Int>() // lookup only, never iterated
        val interfaceAt = HashMap<String, Int>() // lookup only, never iterated
        val nsIndex = HashMap<String, Int>() // lookup only, never iterated
        for (i in model.namespaces.indices) nsIndex[model.namespaces[i].id] = i
        val declared = HashMap<String, String?>() // lookup only, never iterated
        fun declaredAncestor(id: String?): String? {
            if (hierarchical || id == null) return id
            val chain = ArrayList<String>()
            var current: String? = id
            var found: String? = null
            var hops = 0
            while (current != null && hops <= model.namespaces.size) {
                hops++
                if (declared.containsKey(current)) {
                    found = declared[current]
                    break
                }
                val k = nsIndex[current] ?: break
                val ns = model.namespaces[k]
                if (ns.explicit) {
                    found = current
                    break
                }
                chain.add(current)
                current = ns.parent
            }
            for (visited in chain) declared[visited] = found
            return found
        }
        fun group(id: String?): Int = if (id == null) -1 else (namespaceAt[id] ?: -1)

        for (i in model.namespaces.indices) {
            val ns = model.namespaces[i]
            if (!hierarchical && !ns.explicit) continue
            namespaceAt[ns.id] = nodes.size
            nodes.add(GNode(NAMESPACE, i, ns.elementId, if (hierarchical) ns.label else ns.id, if (hierarchical) ns.parent else null))
        }
        for (node in nodes) node.parent = group(node.parentId)

        var colorIndex = 0
        for (i in model.classes.indices) {
            val c = model.classes[i]
            val parentId = declaredAncestor(c.parent)
            classAt[c.id] = nodes.size
            val n = GNode(CLASS, i, c.elementId, c.label, parentId)
            n.parent = group(parentId)
            n.colorIndex = colorIndex++
            nodes.add(n)
        }
        for (i in model.notes.indices) {
            val note = model.notes[i]
            val parentId = declaredAncestor(note.parent)
            val forClass = note.forClass
            val target = if (forClass == null) null else classAt[forClass]
            if (target != null) {
                edges.add(GEdge(-1, "link:" + note.id, nodes.size, target, null, null, null, "", "", DOTTED))
            }
            val n = GNode(NOTE, i, note.elementId, note.text, parentId)
            n.parent = group(parentId)
            nodes.add(n)
        }
        // Mermaid leaves every lollipop interface outside the namespaces. Here it stays beside its class.
        for (i in model.interfaces.indices) {
            val item = model.interfaces[i]
            val owner = classAt[item.classId]
            interfaceAt[item.id] = nodes.size
            val n = GNode(INTERFACE, i, item.elementId, item.label, null)
            n.parent = if (owner == null) -1 else nodes[owner].parent
            nodes.add(n)
        }
        for (k in model.relations.indices) {
            val r = model.relations[k]
            // addRelation swaps in an interface for the lollipop end of a relation with no other marker.
            val startIsInterface = r.type1 == ClassRelationType.LOLLIPOP && r.type2 == ClassRelationType.NONE
            val endIsInterface = !startIsInterface && r.type2 == ClassRelationType.LOLLIPOP && r.type1 == ClassRelationType.NONE
            val source = (if (startIsInterface) interfaceAt[r.id1] else classAt[r.id1]) ?: -1
            val target = (if (endIsInterface) interfaceAt[r.id2] else classAt[r.id2]) ?: -1
            edges.add(
                GEdge(
                    k, r.elementId, source, target, r.title, marker(r.type1), marker(r.type2),
                    if (r.title1 == "none") "" else r.title1, if (r.title2 == "none") "" else r.title2,
                    if (r.dotted) DASHED else emptyList(),
                ),
            )
        }
        return Graph(nodes, edges)
    }

    // ---- Measuring ----

    /** One line of a compartment: its request index and how it is marked. */
    private class Line(val request: Int, val classifier: String)

    /** Everything measured for one graph node. */
    private class Texts {
        var label = -1
        val annotations = ArrayList<Int>()
        val attributes = ArrayList<Line>()
        val methods = ArrayList<Line>()
        var fontSize = 0.0
        var style: ResolvedStyle = ResolvedStyle.NONE
    }

    /** The measured texts: requests in one batch, and each node's and edge's indices into it. */
    private class Measured(
        val requests: List<TextRequest>,
        val sizes: List<TextMeasurement>,
        val nodes: List<Texts>,
        val edgeLabel: IntArray,
        val startCard: IntArray,
        val endCard: IntArray,
        val fallback: Boolean,
    ) {
        fun width(i: Int): Double = if (i < 0) 0.0 else sizes[i].width

        fun height(i: Int): Double = if (i < 0) 0.0 else sizes[i].height
    }

    /** `<br>` and the two characters `\n` as line breaks, as Mermaid's labels draw them. */
    private fun lines(s: String): String = MermaidLexing.breakLines(s.replace("\\n", "\n"))

    /** Each CSS class's declarations: every classDef of that name's, split at commas (looked up by name). */
    private fun classStyles(model: ClassModel, checks: StyleChecks): ClassStyleCache {
        val byName = HashMap<String, ArrayList<FlowClassDef>>() // lookup only, never iterated
        for (def in model.classDefs) byName.getOrPut(def.id) { ArrayList() }.add(def)
        return ClassStyleCache { name ->
            val declarations = ArrayList<String>()
            for (def in byName[name].orEmpty()) {
                if (!checks.read(def.styles.size)) break
                for (s in def.styles) for (part in s.split(',')) declarations.add(part)
            }
            ElementStyles.resolve(declarations, checks)
        }
    }

    /**
     * A class's element style: its classDefs' declarations, by its CSS classes ([classes]), then its own.
     * The CSS class text (charged before, a unit per 16 UTF-16 units) is read a name at a time, each
     * seen by [checks] as one declaration and one more per [NAME_TEXT] UTF-16 units of it: a class may
     * name thousands of long classes.
     */
    private fun classStyle(c: ClassNodeModel, classes: ClassStyleCache, checks: StyleChecks): ResolvedStyle {
        var style = ResolvedStyle.NONE
        val text = c.cssClasses
        var start = 0
        while (true) {
            var end = text.indexOf(' ', start)
            if (end < 0) end = text.length
            val name = text.substring(start, end)
            if (!checks.read(1 + name.length / NAME_TEXT)) return ResolvedStyle.NONE
            style = ElementStyles.merge(style, classes.of(name))
            if (end == text.length) break
            start = end + 1
        }
        return ElementStyles.merge(style, ElementStyles.resolve(c.styles, checks))
    }

    /** UTF-16 units of a CSS class name read as one declaration ([classStyle]). */
    private const val NAME_TEXT = 16

    private fun measure(model: ClassModel, graph: Graph, measurer: TextMeasurer, theme: Theme, control: Control): Measured {
        val size = theme.metrics.fontSize
        val small = Js.round(size * 0.875)
        val tiny = Js.round(size * 0.8)
        val requests = ArrayList<TextRequest>()
        fun add(r: TextRequest): Int {
            requests.add(r)
            return requests.size - 1
        }
        val texts = ArrayList<Texts>(graph.nodes.size)
        val checks = StyleChecks(control)
        val classes = classStyles(model, checks)
        for (node in graph.nodes) {
            val t = Texts()
            t.fontSize = size
            when (node.kind) {
                NAMESPACE -> if (node.label.isNotEmpty()) t.label = add(TextRequest(node.label, size))
                CLASS -> {
                    val c = model.classes[node.index]
                    val style = theme.sources.style(classStyle(c, classes, checks))
                    t.style = style
                    val fontSize = style.fontSize ?: size
                    t.fontSize = fontSize
                    val memberSize = Js.round(fontSize * 0.875)
                    val generic = if (c.type.isNotEmpty()) "<" + ClassText.parseGenericTypes(c.type) + ">" else ""
                    val title = lines(c.label + generic)
                    val italic = style.italic == true
                    val spans = if (italic && title.isNotEmpty()) listOf(TextSpan(0, title.length, TextStyle(700, true))) else emptyList()
                    t.label = add(TextRequest(title, fontSize, Double.POSITIVE_INFINITY, 700, spans))
                    for (a in c.annotations) t.annotations.add(add(TextRequest("«" + MermaidLexing.jsTrim(a) + "»", tiny)))
                    for (m in c.members) t.attributes.add(memberLine(m, memberSize, ::add))
                    for (m in c.methods) t.methods.add(memberLine(m, memberSize, ::add))
                }
                NOTE -> {
                    val text = lines(node.label)
                    if (text.isNotEmpty()) t.label = add(TextRequest(text, small, 260.0))
                    t.fontSize = small
                }
                else -> {
                    if (node.label.isNotEmpty()) t.label = add(TextRequest(node.label, small, 200.0))
                    t.fontSize = small
                }
            }
            texts.add(t)
        }
        val n = graph.edges.size
        val edgeLabel = IntArray(n) { -1 }
        val startCard = IntArray(n) { -1 }
        val endCard = IntArray(n) { -1 }
        for (e in graph.edges.indices) {
            val edge = graph.edges[e]
            val label = edge.label
            if (label != null && label.isNotEmpty()) edgeLabel[e] = add(TextRequest(lines(label), small, 200.0))
            if (edge.startLabel.isNotEmpty()) startCard[e] = add(TextRequest(edge.startLabel, tiny))
            if (edge.endLabel.isNotEmpty()) endCard[e] = add(TextRequest(edge.endLabel, tiny))
        }
        var fallback = false
        var sizes = Planner.measureOnce(measurer, requests)
        if (sizes == null) {
            fallback = true
            sizes = TestTextMeasurer().measure(requests)
        }
        return Measured(requests, sizes, texts, edgeLabel, startCard, endCard, fallback)
    }

    private fun memberLine(m: ClassMemberModel, memberSize: Double, add: (TextRequest) -> Int): Line {
        val text = MermaidLexing.jsTrim(m.displayText)
        val spans = if (m.classifier == "*" && text.isNotEmpty()) listOf(TextSpan(0, text.length, TextStyle(400, true))) else emptyList()
        return Line(add(TextRequest(text, memberSize, Double.POSITIVE_INFINITY, 400, spans)), m.classifier)
    }

    // ---- Layout: Pele's draw ----

    /** A node's drawn box and compartments (Pele's View). */
    private class View(val node: GNode) {
        var w = 0.0
        var h = 0.0
        var loops = 0
        var titleH = 0.0
        var attributesH = 0.0
        var lineHeight = 0.0
        var tinyHeight = 0.0
    }

    /** An edge end on a side of a node (Pele's End). */
    private class End(val edge: Int, val at: Int, val toward: Double, val order: Int, val room: Double, val side: Int, val after: Boolean)

    /** A cardinality placed beside an edge end. */
    class Card(val request: Int, val edge: String, var x: Double, var y: Double, val w: Double, val h: Double, val parent: Int)

    /** One drawing of the diagram: Pele's `draw(turned, tight)`, before the scene. */
    private class Drawn(
        val width: Double,
        val height: Double,
        val ox: Double,
        val oy: Double,
        val views: List<View>,
        val cnodes: List<CNode>,
        val cedges: List<CEdge>,
        val drawn: List<Int>,
        val loopAt: IntArray,
        val cards: List<Card>,
        val direction: FlowDirection,
        val wrapped: Boolean,
        val tight: Boolean,
    )

    /** What [draw] came to: a drawing, or why the layout stopped or failed ("stopped" when the [Control] said stop). */
    private sealed class Drawing {
        class Done(val drawn: Drawn) : Drawing()
        class Failed(val error: String) : Drawing()
    }

    private fun numberOption(value: Double?, fallback: Double): Double = if (value != null && value > 0) min(value, 2000.0) else fallback

    private fun dir(d: FlowDirection): Dir = when (d) {
        FlowDirection.TB -> Dir.TB
        FlowDirection.BT -> Dir.BT
        FlowDirection.LR -> Dir.LR
        FlowDirection.RL -> Dir.RL
    }

    /**
     * Pele's `draw`: [turned] lays a diagram that runs across out running down; [tight] gives up the
     * room that keeps a namespace's name clear of an edge coming in beside it. [maxWidth] (0 for
     * none) moves disconnected parts into rows when the diagram is wider.
     */
    private fun draw(
        model: ClassModel,
        graph: Graph,
        m: Measured,
        theme: Theme,
        control: Control,
        turned: Boolean,
        tight: Boolean,
        maxWidth: Double,
    ): Drawing {
        val conf = model.config
        val hideEmpty = conf.hideEmptyMembersBox
        val size = theme.metrics.fontSize
        val tiny = Js.round(size * 0.8)
        val baseTinyHeight = Js.round(tiny * 1.4)
        val pad = theme.metrics.diagramPadding
        val rootDir = if (turned) FlowDirection.TB else model.direction
        val nodes = graph.nodes
        val count = nodes.size

        val children = IntArray(count)
        for (node in nodes) if (node.parent >= 0) children[node.parent]++

        // Namespaces that an edge may cross into are made wide enough for the title to sit beside it.
        val crossed = BooleanArray(count)
        for (edge in graph.edges) {
            if (edge.source < 0 || edge.target < 0) continue
            val a = nodes[edge.source].parent
            val b = nodes[edge.target].parent
            if (a == b) continue
            var g = a
            var hops = 0
            while (g >= 0 && !crossed[g] && hops <= count) {
                crossed[g] = true
                g = nodes[g].parent
                hops++
            }
            g = b
            hops = 0
            while (g >= 0 && !crossed[g] && hops <= count) {
                crossed[g] = true
                g = nodes[g].parent
                hops++
            }
        }

        val views = ArrayList<View>(count)
        val cnodes = ArrayList<CNode>(count)
        for (i in nodes.indices) {
            if (!control.charge(1)) return Drawing.Failed("stopped")
            val node = nodes[i]
            val t = m.nodes[i]
            val view = View(node)
            view.tinyHeight = baseTinyHeight
            val c: CNode
            val lw = m.width(t.label)
            val lh = m.height(t.label)
            when (node.kind) {
                NAMESPACE -> {
                    if (children[i] > 0) {
                        c = cnode(0.0, 0.0)
                        c.isGroup = true
                        c.padX = GROUP_PAD
                        c.padTop = if (lh > 0) lh + 16 else GROUP_PAD
                        c.padBottom = GROUP_PAD
                        c.minW = lw + 2 * GROUP_PAD - 12 + (if (crossed[i] && !tight) min(lw + 24, 240.0) else 0.0)
                    } else {
                        view.w = max(lw + 2 * GROUP_PAD, 80.0)
                        view.h = lh + 2 * GROUP_PAD
                        c = cnode(view.w, view.h)
                    }
                }
                CLASS -> {
                    classView(view, t, m, hideEmpty, baseTinyHeight)
                    c = cnode(view.w, view.h)
                }
                NOTE -> {
                    view.w = max(lw + 2 * PAD_X, 40.0)
                    view.h = lh + 2 * TITLE_PAD
                    c = cnode(view.w, view.h)
                }
                else -> {
                    view.w = max(lw, 12.0) + 4
                    view.h = max(lh, 12.0)
                    c = cnode(view.w, view.h)
                }
            }
            c.parent = node.parent
            c.seq = i.toDouble()
            views.add(view)
            cnodes.add(c)
        }

        val cedges = ArrayList<CEdge>()
        val drawn = ArrayList<Int>()
        val startRoom = ArrayList<Double>()
        val endRoom = ArrayList<Double>()
        // Edges leave one side of a class and arrive at the other, so a class with many of them
        // is widened until they, and the text at their ends, fit side by side.
        val crowd = DoubleArray(count * 4)
        fun meet(item: Int, slot: Int, room: Double) {
            crowd[item * 4 + slot]++
            if (room > crowd[item * 4 + slot + 1]) crowd[item * 4 + slot + 1] = room
        }
        for (e in graph.edges.indices) {
            val edge = graph.edges[e]
            if (edge.source < 0 || edge.target < 0) continue
            val lw = m.width(m.edgeLabel[e])
            val lh = m.height(m.edgeLabel[e])
            val startW = m.width(m.startCard[e])
            val endW = m.width(m.endCard[e])
            if (edge.source == edge.target) {
                views[edge.source].loops++
                cnodes[edge.source].w += 2 * (LOOP + (if (lw > 0) lw + 12 else 0.0))
            } else {
                meet(edge.source, 0, startW)
                meet(edge.target, 2, endW)
            }
            startRoom.add(startW)
            endRoom.add(endW)
            drawn.add(e)
            cedges.add(CEdge(edge.source, edge.target, 1, if (lw > 0) lw + 12 else 0.0, if (lh > 0) lh + 4 else 0.0))
        }

        val vertical = rootDir == FlowDirection.TB || rootDir == FlowDirection.BT
        if (vertical) {
            for (i in views.indices) {
                if (views[i].node.kind != CLASS) continue
                var need = 0.0
                var slot = 0
                while (slot < 4) {
                    val n = crowd[i * 4 + slot]
                    val room = crowd[i * 4 + slot + 1]
                    if (n > 1) need = max(need, (n - 1) * (if (room > 0) room + 24 else 14.0) + 24)
                    slot += 2
                }
                need = min(need, 480.0)
                if (need > views[i].w) {
                    cnodes[i].w += need - views[i].w
                    views[i].w = need
                }
            }
        }

        var lettered = false
        for (i in drawn.indices) {
            if (startRoom[i] > 0 || endRoom[i] > 0) {
                lettered = true
                break
            }
        }
        // Cardinalities at both ends of a vertical edge need room for their height between the ranks.
        var tallCards = 0.0
        if (vertical) {
            fun cardHeight(k: Int): Double = if (k < 0) 0.0 else max(baseTinyHeight, m.height(k))
            for (e in drawn) tallCards = max(tallCards, cardHeight(m.startCard[e]) + cardHeight(m.endCard[e]) - 2 * baseTinyHeight)
        }
        val options = LayeredOptions(
            nodeSep = numberOption(conf.nodeSpacing, NODE_SEP),
            edgeSep = EDGE_SEP,
            rankSep = numberOption(conf.rankSpacing, if (lettered) RANK_SEP + 16 else RANK_SEP) + tallCards,
            portSep = 20.0,
            apart = true,
        )
        val outcome = PeleLayout.layout(cnodes, cedges, dir(rootDir), options, control)
        val layout = outcome.result ?: return Drawing.Failed(outcome.error ?: "layout failed")

        // Every edge reaches the middle of a side. Where several share a side they are spread along
        // it, in the order of where they come from. An end with text runs straight for the length of
        // the text, which sits beside it on the side the line then bends toward, away from the
        // neighbours that bend the other way. Neighbours are set apart far enough for the text between them.
        val sideKeys = ArrayList<Int>()
        val sides = HashMap<Int, ArrayList<End>>() // lookup only; iterated through sideKeys
        fun attach(e: Int, at: Int, item: Int, room: Double, order: Int): End? {
            val route = cedges[e].route
            val c = cnodes[item]
            val side = endSide(route, at, c)
            if (side < 0) return null
            val slack = (c.w - views[item].w) / 2
            if (side == 1) route[at] -= slack else if (side == 3) route[at] += slack
            val across = side and 1
            val toward = route[(if (at == 0) 3 else at - 3) + across]
            val bend = toward - route[at + across]
            val end = End(e, at, toward, order, room, side, if (across == 1) bend > 0 else bend >= 0)
            val key = item * 4 + side
            val list = sides[key]
            if (list != null) {
                list.add(end)
            } else {
                sideKeys.add(key)
                val fresh = ArrayList<End>()
                fresh.add(end)
                sides[key] = fresh
            }
            return end
        }
        val starts = arrayOfNulls<End>(cedges.size)
        val ends = arrayOfNulls<End>(cedges.size)
        for (i in cedges.indices) {
            val ce = cedges[i]
            val routed = ce.src != ce.dst && ce.route.size >= 6
            starts[i] = if (routed) attach(i, 0, ce.src, startRoom[i], i) else null
            ends[i] = if (routed) attach(i, ce.route.size - 3, ce.dst, endRoom[i], i) else null
        }
        // Whether a point lies on the border of one of the namespaces around a class.
        fun onBorder(item: Int, x: Double, y: Double): Boolean {
            var g = cnodes[item].parent
            var hops = 0
            while (g >= 0 && hops < 10000) {
                val c = cnodes[g]
                val dx = abs(x - c.x)
                val dy = abs(y - c.y)
                if ((abs(dy - c.h / 2) < 0.5 && dx <= c.w / 2 + 0.5) || (abs(dx - c.w / 2) < 0.5 && dy <= c.h / 2 + 0.5)) return true
                g = cnodes[g].parent
                hops++
            }
            return false
        }
        var gaps = DoubleArray(0)
        for (key in sideKeys) {
            val list = sides[key] ?: continue
            if (list.size < 2) continue
            val item = key shr 2
            val across = key and 1
            val length = if (across == 1) views[item].h else views[item].w
            val order = IntArray(list.size) { it }
            StableSort.sort(
                order, 0, order.size,
                IntCompare { a, b ->
                    val d = list[a].toward - list[b].toward
                    if (d != 0.0 && !d.isNaN()) Js.order(d) else Js.order((list[a].order - list[b].order).toDouble())
                },
            )
            val sorted = ArrayList<End>(list.size)
            for (k in order) sorted.add(list[k])
            if (gaps.size < sorted.size) gaps = DoubleArray(sorted.size)
            var total = 0.0
            for (j in 0 until sorted.size - 1) {
                val a = sorted[j]
                val b = sorted[j + 1]
                var gap = if (across == 1) 20.0 else 24.0
                if (a.room > 0 && a.after) gap += if (across == 1) baseTinyHeight + 6 else a.room
                if (b.room > 0 && !b.after) gap += if (across == 1) baseTinyHeight + 6 else b.room
                gaps[j] = gap
                total += gap
            }
            val scale = min(1.0, (length - 24) / total)
            if (scale <= 0) continue
            var at = (if (across == 1) cnodes[item].y else cnodes[item].x) - (total * scale) / 2
            for (j in sorted.indices) {
                val route = cedges[sorted[j].edge].route
                val end = sorted[j].at
                // An edge that crosses the border of the class's namespace close by runs straight to
                // it: the point where it crosses moves into line with its end.
                val step = if (end == 0) 3 else -3
                val first = end + step
                var border = -1
                var k = first
                while (k >= 0 && k < route.size && abs(route[k + across] - route[first + across]) < 0.5) {
                    if (onBorder(item, route[k], route[k + 1])) {
                        border = k
                        break
                    }
                    k += step
                }
                if (border >= 0 && abs(route[first + across] - at) <= 24) {
                    k = first
                    while (k != border + step) {
                        route[k + across] = at
                        k += step
                    }
                }
                route[end + across] = at
                if (j < sorted.size - 1) at += gaps[j] * scale
            }
        }

        fun straighten(e: Int, end: End?, room: Double, first: Boolean) {
            if (end == null || room <= 0) return
            val route = cedges[e].route
            val across = end.side and 1
            val at = if (first) 0 else route.size - 3
            val along = at + 1 - across
            val reach = abs(route[(if (first) 3 else at - 3) + 1 - across] - route[along])
            val length = min(if (across == 1) room + 10 else baseTinyHeight + 6, reach * 0.35)
            if (length < 4) return
            val point = doubleArrayOf(route[at], route[at + 1], route[at + 2])
            point[1 - across] += (if (end.side == 0 || end.side == 3) -1.0 else 1.0) * length
            val insert = if (first) 3 else at
            val out = DoubleArray(route.size + 3)
            for (k in 0 until insert) out[k] = route[k]
            out[insert] = point[0]
            out[insert + 1] = point[1]
            out[insert + 2] = point[2]
            for (k in insert until route.size) out[k + 3] = route[k]
            cedges[e].route = out
        }
        for (i in cedges.indices) {
            straighten(i, starts[i], startRoom[i], true)
            straighten(i, ends[i], endRoom[i], false)
        }

        var minX = 0.0
        var minY = 0.0
        var maxX = layout.width
        var maxY = layout.height
        val cards = ArrayList<Card>()
        fun card(edge: String, parent: Int, request: Int, width: Double, x: Double, y: Double, side: Int, after: Boolean) {
            if (request < 0) return
            val h = max(baseTinyHeight, m.height(request))
            var cx = x
            var cy = y
            if ((side and 1) == 1) {
                cx += (if (side == 3) -1.0 else 1.0) * (5 + width / 2)
                cy += (if (after) 1.0 else -1.0) * (7 + h / 2)
            } else {
                cx += (if (after) 1.0 else -1.0) * (9 + width / 2)
                cy += (if (side == 0) -1.0 else 1.0) * (3 + h / 2)
            }
            cards.add(Card(request, edge, cx, cy, width, h, parent))
            minX = min(minX, cx - width / 2)
            maxX = max(maxX, cx + width / 2)
            minY = min(minY, cy - h / 2)
            maxY = max(maxY, cy + h / 2)
        }
        val loopSeen = IntArray(count)
        val loopLabels = DoubleArray(count)
        val loopAt = IntArray(cedges.size)
        for (i in cedges.indices) {
            val ce = cedges[i]
            val e = drawn[i]
            val route = ce.route
            if (ce.src == ce.dst) {
                val k = loopSeen[ce.src]
                loopSeen[ce.src] = k + 1
                loopAt[i] = k
                val c = cnodes[ce.src]
                val view = views[ce.src]
                val x = c.x + view.w / 2
                val spread = min(view.h / 2 - 4, 8 + k * LOOP_STEP)
                val id = graph.edges[e].elementId
                card(id, ce.src, m.startCard[e], startRoom[i], x, c.y - spread, 1, false)
                card(id, ce.dst, m.endCard[e], endRoom[i], x, c.y + spread, 1, true)
                // Not Pele's `+ k * 8`, which drew the labels over each other: every label beyond the
                // outermost loop, side by side in loop order, inside the width the loops reserved.
                ce.labelX = c.x + view.w / 2 + LOOP + (view.loops - 1) * 8 + 4 + loopLabels[ce.src] + ce.labelW / 2
                loopLabels[ce.src] += ce.labelW
                ce.labelY = c.y
            } else if (route.size >= 6) {
                val last = route.size - 3
                val from = starts[i]
                val to = ends[i]
                val id = graph.edges[e].elementId
                card(id, ce.src, m.startCard[e], startRoom[i], route[0], route[1], from?.side ?: 2, from?.after ?: true)
                card(id, ce.dst, m.endCard[e], endRoom[i], route[last], route[last + 1], to?.side ?: 0, to?.after ?: true)
            }
        }

        var wrapped = false
        if (maxWidth > 0 && maxX - minX + 2 * pad > maxWidth) {
            val cardNodes = ArrayList<CNode>(cards.size)
            for (item in cards) {
                val c = cnode(item.w, item.h, item.parent)
                c.x = item.x
                c.y = item.y
                cardNodes.add(c)
            }
            val all = ArrayList<CNode>(cnodes.size + cardNodes.size)
            all.addAll(cnodes)
            all.addAll(cardNodes)
            val result = wrapComponents(all, cedges, max(1.0, maxWidth - 2 * pad), numberOption(conf.nodeSpacing, NODE_SEP))
            if (result != null) {
                for (k in cards.indices) {
                    cards[k].x = cardNodes[k].x
                    cards[k].y = cardNodes[k].y
                }
                minX = 0.0
                minY = 0.0
                maxX = result.width
                maxY = result.height
                wrapped = true
            }
        }
        val ox = pad - minX
        val oy = pad - minY
        return Drawing.Done(
            Drawn(ceil(maxX - minX + 2 * pad), ceil(maxY - minY + 2 * pad), ox, oy, views, cnodes, cedges, drawn, loopAt, cards, rootDir, wrapped, tight),
        )
    }

    /** Pele's classView: the box's size from its measured title, annotations and members. */
    private fun classView(view: View, t: Texts, m: Measured, hideEmpty: Boolean, baseTinyHeight: Double) {
        val fontSize = t.fontSize
        val memberSize = Js.round(fontSize * 0.875)
        var lineHeight = Js.round(memberSize * 1.5)
        // A measurer whose lines are taller than Pele's line height gets its own.
        for (line in t.attributes) lineHeight = max(lineHeight, m.height(line.request))
        for (line in t.methods) lineHeight = max(lineHeight, m.height(line.request))
        var tinyHeight = baseTinyHeight
        for (a in t.annotations) tinyHeight = max(tinyHeight, m.height(a))
        var inner = m.width(t.label)
        var annotationsH = 0.0
        for (a in t.annotations) {
            inner = max(inner, m.width(a))
            annotationsH += tinyHeight
        }
        for (line in t.attributes) inner = max(inner, m.width(line.request))
        for (line in t.methods) inner = max(inner, m.width(line.request))
        val sections = !(hideEmpty && t.attributes.isEmpty() && t.methods.isEmpty())
        fun section(count: Int): Double = if (!sections) 0.0 else if (count > 0) 2 * SECTION_PAD + count * lineHeight else EMPTY_SECTION
        val titleH = 2 * TITLE_PAD + annotationsH + max(m.height(t.label), Js.round(fontSize * 1.5))
        view.titleH = titleH
        view.attributesH = section(t.attributes.size)
        view.lineHeight = lineHeight
        view.tinyHeight = tinyHeight
        view.w = max(inner + 2 * PAD_X, MIN_WIDTH)
        view.h = titleH + view.attributesH + section(t.methods.size)
    }

    // ---- Entry points ----

    /** From the start of the earliest class, relation or note to the end of the latest: an `MF3006`'s range. */
    private fun diagramRange(model: ClassModel): SourceRange {
        var first: SourceRange? = null
        var last: SourceRange? = null
        fun add(r: SourceRange) {
            val f = first
            if (f == null || r.start < f.start) first = r
            val l = last
            if (l == null || r.end > l.end) last = r
        }
        for (c in model.classes) add(c.range)
        for (r in model.relations) add(r.range)
        for (n in model.notes) add(n.range)
        val f = first ?: return NO_RANGE
        val l = last ?: return NO_RANGE
        return SourceRange(f.start, l.end, f.startLine, f.startColumn, l.endLine, l.endColumn)
    }

    /** [ClassFamily.scene]. */
    fun scene(
        model: ClassModel,
        measurer: TextMeasurer,
        theme: Theme,
        control: Control,
        viewport: Viewport,
        policy: LayoutPolicy,
        prior: AdaptationDecision?,
    ): SceneResult {
        val graph = graph(model)
        if (graph.nodes.size + graph.edges.size > PeleLayout.MAX_ITEMS) {
            return SceneResult(
                null,
                listOf(
                    Diagnostic(
                        DiagnosticCode.TOO_LARGE_TO_LAY_OUT, Severity.ERROR,
                        "The diagram has ${graph.nodes.size + graph.edges.size} classes, notes, namespaces and relations to lay out; the limit is ${PeleLayout.MAX_ITEMS}",
                        diagramRange(model),
                    ),
                ),
            )
        }
        // The classes' styles read each class's CSS class text and declarations, and every classDef's
        // declarations once: one unit per 16 UTF-16 units of that text and one per declaration.
        var styleWork = 0L
        for (c in model.classes) styleWork += c.cssClasses.length / 16 + c.styles.size
        for (d in model.classDefs) styleWork += d.styles.size
        if (!control.charge(graph.nodes.size.toLong() + graph.edges.size.toLong() + styleWork)) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val measured = measure(model, graph, measurer, theme, control)
        if (!control.charge(0)) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        val budget = viewport.budget(theme.metrics.fontSize)
        val adaptive = policy == LayoutPolicy.ADAPTIVE && budget != Double.POSITIVE_INFINITY
        val maxWidth = if (adaptive) budget else 0.0
        var layouts = 0
        fun attempt(turned: Boolean, tight: Boolean): Drawing {
            layouts++
            return draw(model, graph, measured, theme, control, turned, tight, maxWidth)
        }
        // Pele's tighten: loose, and tight instead when loose does not fit and tight is narrower.
        fun fitted(turned: Boolean): Drawing {
            val loose = attempt(turned, false)
            if (loose !is Drawing.Done) return loose
            if (!adaptive || loose.drawn.width <= maxWidth) return loose
            val tight = attempt(turned, true)
            if (tight !is Drawing.Done) return tight
            return if (tight.drawn.width < loose.drawn.width) tight else loose
        }
        val flip = FlipPolicy.of(adaptive && ClassFamily.canFlip(model), budget, viewport.streaming, prior)
        var turned = false
        var chosen: Drawing
        if (flip.holds) {
            // While a turn holds, across is not laid out at all.
            chosen = fitted(true)
            turned = chosen is Drawing.Done
        } else {
            val first = fitted(false)
            chosen = first
            // Pele's turnToFit: down instead when across does not fit, the width is under its breakpoint
            // (640), and down is narrower. After a turn, FlipPolicy's rule says whether it stays (the
            // breakpoint is for a new turn only).
            if (first is Drawing.Done && flip.tries(first.drawn.width) && (maxWidth < 640 || flip.priorFlipped)) {
                val down = fitted(true)
                if (down is Drawing.Done) {
                    if (flip.narrower(down.drawn.width, first.drawn.width)) {
                        chosen = down
                        turned = true
                    }
                } else {
                    chosen = down
                }
            }
        }
        val drawn = when (val c = chosen) {
            is Drawing.Done -> c.drawn
            is Drawing.Failed -> {
                if (control.stopReason != null || c.error == "stopped") return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
                return SceneResult(null, listOf(Merfolk.layoutFailedDiagnostic(c.error, diagramRange(model))))
            }
        }
        val adaptations = ArrayList<String>()
        if (drawn.tight) adaptations.add(Adaptations.COMPACT_SPACING)
        if (turned) adaptations.add(Adaptations.FLIP_DIRECTION)
        if (drawn.wrapped) adaptations.add(WRAP_PARTS)
        val fits = drawn.width <= budget
        val floor = viewport.widthClass.floor
        val fitText = if (!viewport.widthClass.isBounded || !(drawn.width > floor)) theme.metrics.fontSize else theme.metrics.fontSize * (floor / drawn.width)
        val report = AdaptationReport(
            adaptations, measured.fallback, policy, viewport.widthClass, drawn.direction, null, 0, fits, fitText, 1, layouts,
            if (turned) AdaptationDecision.FLIPPED else AdaptationDecision.NONE,
        )
        val scene = build(model, graph, measured, drawn, theme, control, report)
        if (control.stopReason != null) return SceneResult(null, listOf(Merfolk.stopDiagnostic(control)))
        return SceneResult(scene, emptyList())
    }

    // ---- The size guess ----

    /**
     * [EstimatedSize.of] for a class diagram: counts only, no text measured. Boxes from their
     * characters (7 points each), ranks from the relations (each relation's second class a rank
     * below its first, the longest path, at most 32 rounds), Pele's spacing; turned to run down when
     * the policy adapts and across does not fit, as the scene does.
     */
    fun estimate(model: ClassModel, viewport: Viewport, policy: LayoutPolicy): EstimatedSize {
        if (model.isEmpty) return EstimatedSize.ZERO
        val metrics = Theme.NEO_LITE.metrics
        val n = model.classes.size + model.notes.size + model.interfaces.size
        val w = DoubleArray(n)
        val h = DoubleArray(n)
        val at = HashMap<String, Int>() // lookup only, never iterated
        var k = 0
        for (c in model.classes) {
            var chars = c.label.length + (if (c.type.isNotEmpty()) c.type.length + 2 else 0)
            for (m in c.members) chars = max(chars, m.displayText.length)
            for (m in c.methods) chars = max(chars, m.displayText.length)
            w[k] = max(MIN_WIDTH, 2 * PAD_X + 7.0 * chars)
            h[k] = 2 * TITLE_PAD + 21 + 15.0 * c.annotations.size +
                (if (c.members.isEmpty()) EMPTY_SECTION else 2 * SECTION_PAD + 18.0 * c.members.size) +
                (if (c.methods.isEmpty()) EMPTY_SECTION else 2 * SECTION_PAD + 18.0 * c.methods.size)
            at[c.id] = k
            k++
        }
        for (note in model.notes) {
            w[k] = max(40.0, 2 * PAD_X + 6.5 * min(note.text.length.toDouble(), 40.0))
            h[k] = 2 * TITLE_PAD + 17
            k++
        }
        for (item in model.interfaces) {
            w[k] = 6.5 * item.label.length + 4
            h[k] = 17.0
            at[item.id] = k
            k++
        }
        val rank = IntArray(n)
        var round = 0
        var changed = true
        while (changed && round < 32) {
            changed = false
            round++
            for (r in model.relations) {
                val a = at[r.id1] ?: continue
                val b = at[r.id2] ?: continue
                if (a != b && rank[b] < rank[a] + 1 && rank[a] + 1 < n) {
                    rank[b] = rank[a] + 1
                    changed = true
                }
            }
        }
        var ranks = 1
        for (i in 0 until n) ranks = max(ranks, rank[i] + 1)
        val sumW = DoubleArray(ranks)
        val sumH = DoubleArray(ranks)
        val maxW = DoubleArray(ranks)
        val maxH = DoubleArray(ranks)
        val count = IntArray(ranks)
        for (i in 0 until n) {
            val r = rank[i]
            sumW[r] += w[i]
            sumH[r] += h[i]
            maxW[r] = max(maxW[r], w[i])
            maxH[r] = max(maxH[r], h[i])
            count[r]++
        }
        val pad = 2 * metrics.diagramPadding
        fun guess(across: Boolean): EstimatedSize {
            var width = 0.0
            var height = 0.0
            for (r in 0 until ranks) {
                val gaps = NODE_SEP * max(0, count[r] - 1)
                if (across) {
                    width += maxW[r]
                    height = max(height, sumH[r] + gaps)
                } else {
                    width = max(width, sumW[r] + gaps)
                    height += maxH[r]
                }
            }
            if (across) width += RANK_SEP * (ranks - 1) else height += RANK_SEP * (ranks - 1)
            return EstimatedSize(width + pad, height + pad)
        }
        val across = model.direction == FlowDirection.LR || model.direction == FlowDirection.RL
        val authored = guess(across)
        if (policy != LayoutPolicy.ADAPTIVE || !across) return authored
        val budget = viewport.budget(metrics.fontSize)
        if (authored.width <= budget || budget >= 640) return authored
        val down = guess(false)
        return if (down.width < authored.width) down else authored
    }

    // ---- The scene ----

    private fun literal(color: Rgba?): ColorRef? = if (color == null) null else ColorRef.Literal(color)

    private fun paint(color: Rgba?, token: ColorRef): ColorRef? {
        if (color == null) return token
        if (color.alpha == 0) return null
        return ColorRef.Literal(color)
    }

    private val TRANSPARENT = ColorRef.Literal(Rgba(0, 0, 0, 0))

    private val NO_RANGE = SourceRange(0, 0, 1, 1, 1, 1)

    private fun build(model: ClassModel, graph: Graph, m: Measured, d: Drawn, theme: Theme, control: Control, report: AdaptationReport): Scene {
        val g = theme.geometry
        val size = theme.metrics.fontSize
        val tiny = Js.round(size * 0.8)
        val ox = d.ox
        val oy = d.oy
        val lineColor = ColorRef.Token(Tokens.LINE_COLOR)
        val textColor = ColorRef.Token(Tokens.NODE_TEXT_COLOR)
        val shadow = ColorRef.Token(Tokens.SHADOW_COLOR)
        val mainBkg = ColorRef.Token(Tokens.MAIN_BKG)
        // A namespace: Mermaid's `.cluster rect` (clusterBkg, clusterBorder) as the closest tokens neo-lite has.
        val nsFill = ColorRef.Token(Tokens.MAIN_BKG)
        val nsBorder = ColorRef.Token(Tokens.EDGE_LABEL_BACKGROUND)
        // A note: Mermaid's noteBkgColor and noteBorderColor (#fff5ad, #FACC15), as palette slot 7 (yellow).
        val noteFill = ColorRef.Token(Tokens.clusterFill(7))
        val noteBorder = ColorRef.Token(Tokens.clusterBorder(7))
        val nodes = graph.nodes

        val clusterOps = ArrayList<DrawOp>()
        val edgeOps = ArrayList<DrawOp>()
        val titleOps = ArrayList<DrawOp>()
        val labelOps = ArrayList<DrawOp>()
        val cardOps = ArrayList<DrawOp>()
        val nodeOps = ArrayList<DrawOp>()
        val nodeElements = ArrayList<SceneElement>()
        val edgeElements = ArrayList<SceneElement>()
        val clusterElements = ArrayList<SceneElement>()

        val crossings = Crossings()
        if (nodes.isNotEmpty() && nodes[0].kind == NAMESPACE) {
            for (ce in d.cedges) markCrossings(crossings, ce.route)
        }
        fun text(i: Int, left: Double, top: Double, width: Double, align: TextAlign, color: ColorRef): DrawOp.Text =
            SceneText.placed(m.requests[i], m.sizes[i], left, top, width, align, color)
        fun centered(i: Int, cx: Double, cy: Double, color: ColorRef): DrawOp.Text = SceneText.centered(m.requests[i], m.sizes[i], cx, cy, color)

        // Namespaces: outer before inner, as the graph lists them (a parent before its children).
        val order = ReadingOrder(nodes.size + graph.edges.size)
        val boxes = arrayOfNulls<Box>(nodes.size)
        for (i in nodes.indices) {
            val node = nodes[i]
            if (node.kind != NAMESPACE) continue
            if (!control.charge(1)) break
            val ns = model.namespaces[node.index]
            val view = d.views[i]
            val c = d.cnodes[i]
            val w = if (c.isGroup) c.w else view.w
            val h = if (c.isGroup) c.h else view.h
            val x = c.x + ox
            val y = c.y + oy
            val box = Box(x - w / 2, y - h / 2, w, h)
            boxes[i] = box
            val ops = ArrayList<DrawOp>(3)
            ops.add(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, nsFill, Stroke(nsBorder, g.clusterStrokeWidth, emptyList())))
            val t = m.nodes[i].label
            if (t >= 0) {
                val lw = m.width(t)
                val lh = m.height(t)
                val titleX = if (c.isGroup) clusterTitleX(c, lw, crossings, GROUP_PAD) else c.x
                val titleY = y - h / 2 + 8 + lh / 2
                val title = centered(t, titleX + ox, titleY, ColorRef.Token(Tokens.TITLE_COLOR))
                if (c.isGroup && titleCrossed(c, lw, titleX, crossings)) {
                    val b = title.box
                    titleOps.add(DrawOp.Group(ns.elementId, listOf(DrawOp.Rect(b.x - 2, b.y, b.width + 4, b.height, 0.0, nsFill, null), title)))
                } else {
                    ops.add(title)
                }
            }
            clusterOps.add(DrawOp.Group(ns.elementId, ops))
        }

        // Edges.
        for (k in d.cedges.indices) {
            if (!control.charge(1)) break
            val ce = d.cedges[k]
            val e = d.drawn[k]
            val edge = graph.edges[e]
            val startTrim = if (edge.start == null) 0.0 else SceneMarkers.lineOffset(edge.start)
            val endTrim = if (edge.end == null) 0.0 else SceneMarkers.lineOffset(edge.end)
            val path: EdgePath
            if (ce.src == ce.dst) {
                val c = d.cnodes[ce.src]
                val view = d.views[ce.src]
                val n = d.loopAt[k]
                val x = c.x + ox + view.w / 2
                val y = c.y + oy
                val spread = min(view.h / 2 - 4, 8 + n * LOOP_STEP)
                val reach = LOOP + n * 8
                path = EdgePath(
                    intArrayOf(PathOp.MOVE, PathOp.CUBIC),
                    doubleArrayOf(x + startTrim, y - spread, x + reach + startTrim, y - spread, x + reach + endTrim, y + spread, x + endTrim, y + spread),
                    x, y - spread, -1.0, 0.0, x, y + spread, -1.0, 0.0,
                )
            } else {
                val route = ce.route
                var r = 0
                while (r < route.size) {
                    route[r] += ox
                    route[r + 1] += oy
                    r += 3
                }
                if (route.size < 6) {
                    // No route: centre to centre (an edge between a namespace and something in it).
                    val a = d.cnodes[ce.src]
                    val b = d.cnodes[ce.dst]
                    ce.route = doubleArrayOf(a.x + ox, a.y + oy, 0.0, b.x + ox, b.y + oy, 0.0)
                }
                path = routePath(ce.route, null, startTrim, endTrim)
            }
            val ops = ArrayList<DrawOp>(3)
            val hit = ArrayList<Point>()
            ops.add(DrawOp.Path(commands(path, hit), null, Stroke(lineColor, g.strokeWidth, edge.dash)))
            val bounds = ArrayList<Point>(hit)
            val start = edge.start
            if (start != null) {
                val placed = SceneMarkers.place(start, path.sx, path.sy, path.sdx, path.sdy, lineColor, background(start, mainBkg), g.strokeWidth)
                ops.addAll(placed.ops)
                bounds.addAll(placed.points)
                hit.add(0, Point(path.sx, path.sy))
            }
            val end = edge.end
            if (end != null) {
                val placed = SceneMarkers.place(end, path.ex, path.ey, path.edx, path.edy, lineColor, background(end, mainBkg), g.strokeWidth)
                ops.addAll(placed.ops)
                bounds.addAll(placed.points)
                hit.add(Point(path.ex, path.ey))
            }
            edgeOps.add(DrawOp.Group(edge.elementId, ops))
            var labelBox: Box? = null
            val li = m.edgeLabel[e]
            if (li >= 0 && m.width(li) > 0) {
                val t = centered(li, ce.labelX + ox, ce.labelY + oy, textColor)
                val group = SceneText.withBackground(t, ColorRef.Token(Tokens.EDGE_LABEL_BACKGROUND), LABEL_PAD_X, LABEL_PAD_Y)
                labelOps.add(DrawOp.Group(edge.elementId, group))
                labelBox = SceneText.backgroundBox(t, LABEL_PAD_X, LABEL_PAD_Y)
                bounds.add(Point(labelBox.x, labelBox.y))
                bounds.add(Point(labelBox.x + labelBox.width, labelBox.y + labelBox.height))
            }
            edgeElements.add(
                SceneElement(
                    edge.elementId, ElementKind.EDGE, boundsOf(bounds), HitShape.Polyline(hit, g.strokeWidth / 2), labelBox,
                    edgeWords(model, graph, edge), 0, null, edgeRange(model, edge),
                ),
            )
        }
        // Cardinalities, each with its edge.
        for (item in d.cards) cardOps.add(DrawOp.Group(item.edge, listOf(centered(item.request, item.x + ox, item.y + oy, textColor))))

        // Nodes.
        for (i in nodes.indices) {
            val node = nodes[i]
            if (node.kind == NAMESPACE) continue
            if (!control.charge(1)) break
            val view = d.views[i]
            val c = d.cnodes[i]
            val x = c.x + ox
            val y = c.y + oy
            val box = Box(x - view.w / 2, y - view.h / 2, view.w, view.h)
            boxes[i] = box
            val ops = ArrayList<DrawOp>()
            val parent = if (node.parent >= 0) nodes[node.parent].elementId else null
            when (node.kind) {
                CLASS -> {
                    val cls = model.classes[node.index]
                    classOps(cls, node, view, m.nodes[i], m, box, theme, ops, ::text, ::centered, tiny)
                    nodeOps.add(DrawOp.Group(cls.elementId, ops))
                    val click = if (cls.link != null || cls.callback != null) FlowClick(cls.link, cls.linkTarget, cls.callback, cls.callbackArgs) else null
                    nodeElements.add(
                        SceneElement(
                            cls.elementId, ElementKind.NODE, box, HitShape.RoundedRect(box, 0.0), null, classWords(cls), 0, parent, cls.range,
                            click, cls.tooltip,
                        ),
                    )
                }
                NOTE -> {
                    val note = model.notes[node.index]
                    val r = view.w / 2
                    val t = -view.h / 2
                    val outline = listOf(
                        PathCommand.MoveTo(x - r, y + t), PathCommand.LineTo(x + r - FOLD, y + t), PathCommand.LineTo(x + r, y + t + FOLD),
                        PathCommand.LineTo(x + r, y - t), PathCommand.LineTo(x - r, y - t), PathCommand.Close,
                    )
                    ops.add(DrawOp.Path(outline, noteFill, Stroke(noteBorder, g.clusterStrokeWidth, emptyList())))
                    val fold = listOf(PathCommand.MoveTo(x + r - FOLD, y + t), PathCommand.LineTo(x + r - FOLD, y + t + FOLD), PathCommand.LineTo(x + r, y + t + FOLD))
                    ops.add(DrawOp.Path(fold, null, Stroke(noteBorder, g.clusterStrokeWidth, emptyList())))
                    // Left aligned, as Mermaid's note style (`text-align: left`).
                    val li = m.nodes[i].label
                    if (li >= 0) ops.add(text(li, x - r + PAD_X, y - m.height(li) / 2, m.width(li), TextAlign.LEFT, textColor))
                    nodeOps.add(DrawOp.Group(note.elementId, ops))
                    nodeElements.add(
                        SceneElement(note.elementId, ElementKind.NODE, box, HitShape.RoundedRect(box, 0.0), null, "Note: " + speakable(note.text), 0, parent, note.range),
                    )
                }
                else -> {
                    val item = model.interfaces[node.index]
                    val li = m.nodes[i].label
                    if (li >= 0) ops.add(centered(li, x, y, textColor))
                    nodeOps.add(DrawOp.Group(item.elementId, ops))
                    nodeElements.add(
                        SceneElement(item.elementId, ElementKind.NODE, box, HitShape.RoundedRect(box, 0.0), null, "Interface " + speakable(item.label), 0, parent, item.range),
                    )
                }
            }
            order.add(nodeElements.size - 1, box, d.direction)
        }
        for (i in nodes.indices) {
            val node = nodes[i]
            if (node.kind != NAMESPACE) continue
            val ns = model.namespaces[node.index]
            val box = boxes[i] ?: continue
            val parent = if (node.parent >= 0) nodes[node.parent].elementId else null
            clusterElements.add(
                SceneElement(ns.elementId, ElementKind.CLUSTER, box, HitShape.RoundedRect(box, 0.0), null, "Namespace " + speakable(node.label), 0, parent, ns.range),
            )
        }

        // Reading order: namespaces first, then classes, notes and interfaces along the flow, then edges.
        val elements = ArrayList<SceneElement>(nodeElements.size + edgeElements.size + clusterElements.size)
        val nodeRank = order.ranks()
        var next = 0
        val clusterOrder = IntArray(clusterElements.size)
        for (j in clusterElements.indices) clusterOrder[j] = next++
        val nodeOrder = IntArray(nodeElements.size)
        for (k in nodeRank) nodeOrder[k] = next++
        for (k in nodeElements.indices) elements.add(withOrder(nodeElements[k], nodeOrder[k]))
        for (k in edgeElements.indices) elements.add(withOrder(edgeElements[k], next++))
        for (j in clusterElements.indices) elements.add(withOrder(clusterElements[j], clusterOrder[j]))

        val ops = ArrayList<DrawOp>()
        ops.addAll(clusterOps)
        ops.addAll(edgeOps)
        ops.addAll(titleOps)
        ops.addAll(labelOps)
        ops.addAll(cardOps)
        ops.addAll(nodeOps)
        val sourceTheme = theme.sources.overrides(sourceTheme(model))
        var light = theme.light
        var dark = theme.dark
        if (sourceTheme.isNotEmpty()) {
            light = ThemeResolver.resolve(false, emptyList(), sourceTheme).palette(theme.light)
            dark = ThemeResolver.resolve(true, emptyList(), sourceTheme).palette(theme.dark)
        }
        return Scene(d.width, d.height, light, dark, ops, elements, report, model.accTitle ?: model.title, model.accDescr, sourceTheme)
    }

    /** The padding of the patch behind an edge label. */
    private const val LABEL_PAD_X = 4.0
    private const val LABEL_PAD_Y = 1.0

    /** What fills the inside of an open marker: transparent for Mermaid's triangle and diamond, the background for the lollipop. */
    private fun background(kind: MarkerKind, mainBkg: ColorRef): ColorRef = if (kind == MarkerKind.LOLLIPOP) mainBkg else TRANSPARENT

    /** The class box: shadow, box, compartment lines, annotations, title and members. */
    private fun classOps(
        cls: ClassNodeModel,
        node: GNode,
        view: View,
        t: Texts,
        m: Measured,
        box: Box,
        theme: Theme,
        ops: MutableList<DrawOp>,
        text: (Int, Double, Double, Double, TextAlign, ColorRef) -> DrawOp.Text,
        centered: (Int, Double, Double, ColorRef) -> DrawOp.Text,
        tiny: Double,
    ) {
        val g = theme.geometry
        val style = t.style
        val slot = node.colorIndex % Tokens.CLUSTER_SLOTS
        val fill = paint(style.fill, ColorRef.Token(Tokens.clusterFill(slot)))
        val borderColor = paint(style.stroke, ColorRef.Token(Tokens.clusterBorder(slot)))
        val width = style.strokeWidth ?: g.strokeWidth
        val border = if (borderColor == null) null else Stroke(borderColor, width, style.strokeDash ?: emptyList())
        val color = literal(style.color) ?: ColorRef.Token(Tokens.NODE_TEXT_COLOR)
        if (fill != null) ops.add(DrawOp.Rect(box.x + g.shadowOffsetX, box.y + g.shadowOffsetY, box.width, box.height, 0.0, ColorRef.Token(Tokens.SHADOW_COLOR), null))
        ops.add(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, fill, border))
        val left = box.x
        val top = box.y
        val first = top + view.titleH
        val second = first + view.attributesH
        if (view.h > view.titleH && border != null) {
            val dividers = listOf(
                PathCommand.MoveTo(left, first), PathCommand.LineTo(left + box.width, first),
                PathCommand.MoveTo(left, second), PathCommand.LineTo(left + box.width, second),
            )
            // As wide as the outline: Mermaid's `.divider` paths take the box's stroke width.
            ops.add(DrawOp.Path(dividers, null, Stroke(borderColor ?: ColorRef.Token(Tokens.NODE_BORDER), width, emptyList())))
        }
        val cx = box.x + box.width / 2
        var y = top + TITLE_PAD
        for (a in t.annotations) {
            ops.add(centered(a, cx, y + view.tinyHeight / 2, color))
            y += view.tinyHeight
        }
        if (t.label >= 0 && m.width(t.label) > 0) ops.add(centered(t.label, cx, (y + first - TITLE_PAD) / 2, color))
        fun lines(list: List<Line>, from: Double) {
            var at = from + SECTION_PAD
            for (line in list) {
                val h = m.height(line.request)
                val top2 = at + (view.lineHeight - h) / 2
                val op = text(line.request, left + PAD_X, top2, m.width(line.request), TextAlign.LEFT, color)
                ops.add(op)
                if (line.classifier == "$") {
                    // Static: underlined, as Mermaid's `text-decoration: underline`.
                    for (l in op.lines) {
                        val uy = l.baseline + 1.5
                        ops.add(DrawOp.Path(listOf(PathCommand.MoveTo(l.x, uy), PathCommand.LineTo(l.x + l.width, uy)), null, Stroke(color, 1.0, emptyList())))
                    }
                }
                at += view.lineHeight
            }
        }
        lines(t.attributes, first)
        lines(t.methods, second)
    }

    /** The scene's commands for [path], and its points for the hit shape (each curve in pieces). */
    private fun commands(path: EdgePath, hit: MutableList<Point>): List<PathCommand> {
        val out = ArrayList<PathCommand>(path.ops.size)
        var a = 0
        var atX = 0.0
        var atY = 0.0
        for (op in path.ops) {
            if (op == PathOp.MOVE || op == PathOp.LINE) {
                val x = path.args[a]
                val y = path.args[a + 1]
                a += 2
                out.add(if (op == PathOp.MOVE) PathCommand.MoveTo(x, y) else PathCommand.LineTo(x, y))
                hit.add(Point(x, y))
                atX = x
                atY = y
                continue
            }
            val x1: Double
            val y1: Double
            val x2: Double
            val y2: Double
            val x: Double
            val y: Double
            if (op == PathOp.CUBIC) {
                x1 = path.args[a]
                y1 = path.args[a + 1]
                x2 = path.args[a + 2]
                y2 = path.args[a + 3]
                x = path.args[a + 4]
                y = path.args[a + 5]
                a += 6
            } else {
                val qx = path.args[a]
                val qy = path.args[a + 1]
                x = path.args[a + 2]
                y = path.args[a + 3]
                a += 4
                x1 = atX + (qx - atX) * 2.0 / 3.0
                y1 = atY + (qy - atY) * 2.0 / 3.0
                x2 = x + (qx - x) * 2.0 / 3.0
                y2 = y + (qy - y) * 2.0 / 3.0
            }
            out.add(PathCommand.CubicTo(x1, y1, x2, y2, x, y))
            for (k in 1..SceneBuilder.CURVE_PIECES) {
                val s = k.toDouble() / SceneBuilder.CURVE_PIECES
                val u = 1.0 - s
                val b0 = u * u * u
                val b1 = 3.0 * u * u * s
                val b2 = 3.0 * u * s * s
                val b3 = s * s * s
                hit.add(Point(b0 * atX + b1 * x1 + b2 * x2 + b3 * x, b0 * atY + b1 * y1 + b2 * y2 + b3 * y))
            }
            atX = x
            atY = y
        }
        return out
    }

    private fun boundsOf(points: List<Point>): Box {
        if (points.isEmpty()) return Box(0.0, 0.0, 0.0, 0.0)
        var minX = points[0].x
        var minY = points[0].y
        var maxX = minX
        var maxY = minY
        for (p in points) {
            minX = min(minX, p.x)
            minY = min(minY, p.y)
            maxX = max(maxX, p.x)
            maxY = max(maxY, p.y)
        }
        return Box(minX, minY, maxX - minX, maxY - minY)
    }

    private fun withOrder(e: SceneElement, order: Int): SceneElement = SceneElement(
        e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, order, e.parent, e.sourceRange, e.click, e.tooltip,
    )

    private fun speakable(s: String): String = LabelText.oneLine(lines(s))

    /** A class read out: its annotations, name, attributes and methods. */
    private fun classWords(c: ClassNodeModel): String {
        val sb = StringBuilder()
        for (a in c.annotations) sb.append(MermaidLexing.jsTrim(a)).append(' ')
        sb.append("Class ").append(speakable(c.label))
        if (c.type.isNotEmpty()) sb.append(" of ").append(ClassText.parseGenericTypes(c.type))
        if (c.members.isNotEmpty()) {
            sb.append(". Attributes: ")
            for (k in c.members.indices) {
                if (k > 0) sb.append(", ")
                sb.append(c.members[k].displayText)
            }
        }
        if (c.methods.isNotEmpty()) {
            sb.append(". Methods: ")
            for (k in c.methods.indices) {
                if (k > 0) sb.append(", ")
                sb.append(c.methods[k].displayText)
            }
        }
        return sb.toString()
    }

    private fun endName(model: ClassModel, graph: Graph, i: Int): String {
        if (i < 0) return "?"
        val node = graph.nodes[i]
        return when (node.kind) {
            CLASS -> speakable(model.classes[node.index].label)
            NOTE -> "note"
            else -> speakable(node.label)
        }
    }

    private fun relationWord(t: ClassRelationType): String = when (t) {
        ClassRelationType.EXTENSION -> "inheritance"
        ClassRelationType.COMPOSITION -> "composition"
        ClassRelationType.AGGREGATION -> "aggregation"
        ClassRelationType.DEPENDENCY -> "dependency"
        ClassRelationType.LOLLIPOP -> "interface"
        ClassRelationType.NONE -> ""
    }

    /** An edge read out: its ends, its kind and its label. */
    private fun edgeWords(model: ClassModel, graph: Graph, edge: GEdge): String {
        if (edge.relation < 0) return "Note linked to " + endName(model, graph, edge.target)
        val r = model.relations[edge.relation]
        var s = endName(model, graph, edge.source) + " to " + endName(model, graph, edge.target)
        val kind = if (r.type2 != ClassRelationType.NONE) relationWord(r.type2) else relationWord(r.type1)
        s += if (kind.isNotEmpty()) ", $kind" else if (r.dotted) ", dashed link" else ", link"
        if (r.title1 != "none" || r.title2 != "none") {
            s += ", " + (if (r.title1 == "none") "" else r.title1) + " to " + (if (r.title2 == "none") "" else r.title2)
        }
        val title = r.title
        if (title != null && title.isNotEmpty()) s += ": " + speakable(title)
        return s
    }

    private fun edgeRange(model: ClassModel, edge: GEdge): SourceRange {
        if (edge.relation >= 0) return model.relations[edge.relation].range
        for (n in model.notes) if (edge.elementId == "link:" + n.id) return n.range
        return NO_RANGE
    }

    /** The source's `themeVariables` as theme overrides (theming doc, precedence level 3). */
    fun sourceTheme(model: ClassModel): List<ThemeOverride> {
        val variables = model.config.themeVariables
        if (variables.isEmpty()) return emptyList()
        val out = ArrayList<ThemeOverride>(variables.size)
        for (v in variables) out.add(ThemeOverride(v.name, v.value, v.range))
        return out
    }

    /** Ranks nodes for reading: by rows along the flow, then across. */
    private class ReadingOrder(capacity: Int) {
        private val along = ArrayList<Double>(capacity)
        private val acrossPos = ArrayList<Double>(capacity)
        private val ids = ArrayList<Int>(capacity)

        fun add(k: Int, box: Box, d: FlowDirection) {
            val cx = box.x + box.width / 2
            val cy = box.y + box.height / 2
            when (d) {
                FlowDirection.TB -> {
                    along.add(cy)
                    acrossPos.add(cx)
                }
                FlowDirection.BT -> {
                    along.add(-cy)
                    acrossPos.add(cx)
                }
                FlowDirection.LR -> {
                    along.add(cx)
                    acrossPos.add(cy)
                }
                FlowDirection.RL -> {
                    along.add(-cx)
                    acrossPos.add(cy)
                }
            }
            ids.add(k)
        }

        /** The node indices in reading order. */
        fun ranks(): IntArray {
            val order = IntArray(ids.size) { it }
            StableSort.sort(
                order, 0, order.size,
                IntCompare { a, b ->
                    val d = along[a] - along[b]
                    if (abs(d) > 0.5) Js.order(d) else Js.order(acrossPos[a] - acrossPos[b])
                },
            )
            val out = IntArray(order.size)
            for (k in order.indices) out[k] = ids[order[k]]
            return out
        }
    }
}
