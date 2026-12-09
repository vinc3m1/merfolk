package com.makeramen.merfolk.core.invariants

import com.makeramen.merfolk.core.Adaptations
import com.makeramen.merfolk.core.ArchitectureModel
import com.makeramen.merfolk.core.ArchitectureSide
import com.makeramen.merfolk.core.BlockModel
import com.makeramen.merfolk.core.Box
import com.makeramen.merfolk.core.C4Model
import com.makeramen.merfolk.core.ClassModel
import com.makeramen.merfolk.core.ClassRelationType
import com.makeramen.merfolk.core.DrawOp
import com.makeramen.merfolk.core.ElementKind
import com.makeramen.merfolk.core.ErModel
import com.makeramen.merfolk.core.EventModelingLayout
import com.makeramen.merfolk.core.EventModelingModel
import com.makeramen.merfolk.core.EventModelingScene
import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.GanttModel
import com.makeramen.merfolk.core.GanttSchedule
import com.makeramen.merfolk.core.GitGraphModel
import com.makeramen.merfolk.core.FlowDirection
import com.makeramen.merfolk.core.HitShape
import com.makeramen.merfolk.core.HitTest
import com.makeramen.merfolk.core.InfoModel
import com.makeramen.merfolk.core.JourneyModel
import com.makeramen.merfolk.core.IshikawaModel
import com.makeramen.merfolk.core.KanbanModel
import com.makeramen.merfolk.core.MindmapModel
import com.makeramen.merfolk.core.PacketModel
import com.makeramen.merfolk.core.PathCommand
import com.makeramen.merfolk.core.PieModel
import com.makeramen.merfolk.core.Point
import com.makeramen.merfolk.core.QuadrantModel
import com.makeramen.merfolk.core.RadarModel
import com.makeramen.merfolk.core.RequirementModel
import com.makeramen.merfolk.core.SankeyModel
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SceneElement
import com.makeramen.merfolk.core.SequenceKinds
import com.makeramen.merfolk.core.SequenceModel
import com.makeramen.merfolk.core.SequenceNotePlacement
import com.makeramen.merfolk.core.StateModel
import com.makeramen.merfolk.core.TimelineModel
import com.makeramen.merfolk.core.TreemapModel
import com.makeramen.merfolk.core.XyChartModel
import com.makeramen.merfolk.core.XyChartOrientation
import com.makeramen.merfolk.core.XyChartPlotKind
import com.makeramen.merfolk.core.invariants.InvariantChecks.EPS
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory

// Each diagram family's own invariants, on its seeded random sources (InvariantSources.kt): what its
// layout promises beyond the universal checks (UniversalInvariantsTest.kt). The Swift twin is
// swift/Tests/MerfolkCoreTests/Invariants/FamilyInvariantsTests.swift, with the same checks in the same order.
// Tolerances are in diagram points; where one is above 1e-6 its comment says why.
class FamilyInvariantsTest {
    @TestFactory
    fun everyFamily(): List<DynamicTest> = InvariantSources.families.map { family ->
        DynamicTest.dynamicTest("${family.name}: its own invariants") {
            val failures = Failures("${family.name}: its own invariants")
            val check = checks.getValue(family.name)
            for ((i, s) in family.sources().withIndex()) {
                val case = InvariantCase(family, i, s)
                val scene = case.authored ?: continue
                check(case, scene, failures)
            }
            failures.assertNone()
        }
    }

    internal val checks: Map<String, (InvariantCase, Scene, Failures) -> Unit> = mapOf(
        "flowchart" to ::flowchart,
        "sequence" to ::sequence,
        "state" to ::state,
        "class" to ::classDiagram,
        "er" to ::er,
        "pie" to ::pie,
        "gantt" to ::gantt,
        "mindmap" to ::mindmap,
        "timeline" to ::timeline,
        "gitGraph" to ::gitGraph,
        "journey" to ::journey,
        "quadrant" to ::quadrant,
        "xychart" to ::xyChart,
        "radar" to ::radar,
        "sankey" to ::sankey,
        "block" to ::block,
        "packet" to ::packet,
        "architecture" to ::architecture,
        "kanban" to ::kanban,
        "requirement" to ::requirement,
        "c4" to ::c4,
        "info" to ::info,
        "ishikawa" to ::ishikawa,
        "eventmodeling" to ::eventModeling,
        "treemap" to ::treemap,
    )

    // ---- shared checks ----

    private fun byId(scene: Scene): Map<String, SceneElement> = scene.elements.associateBy { it.id }

    /** No two of [els] overlap, by [box] (their hit shapes' boxes by default). */
    private fun noOverlap(case: InvariantCase, f: Failures, els: List<SceneElement>, what: String, box: (SceneElement) -> Box = { InvariantChecks.shapeBounds(it.hitShape) }) {
        for (i in els.indices) {
            for (j in i + 1 until els.size) {
                val a = box(els[i])
                val b = box(els[j])
                f.check(case, !InvariantChecks.overlap(a, b, 1e-6)) { "$what: ${els[i].id} $a overlaps ${els[j].id} $b" }
            }
        }
    }

    /**
     * Each edge in [ends] (edge id to its two ends' ids) starts on its first end's outline and ends on
     * its second's, within [tol]; self-loops are left out. With [drawn], an end on an outline the end's
     * draw group paints (a person's head, a cylinder's curved top) counts too.
     */
    private fun edgeEnds(case: InvariantCase, f: Failures, scene: Scene, ends: List<Triple<String, String, String>>, tol: Double, drawn: Boolean = false) {
        val els = byId(scene)
        for ((edgeId, from, to) in ends) {
            if (from == to) continue
            val edge = els[edgeId] ?: continue
            val (p, q) = InvariantChecks.ends(edge) ?: continue
            for ((endId, point) in listOf(from to p, to to q)) {
                val end = els[endId]
                if (end == null) {
                    f.add(case, "$edgeId ends at $endId, which is not in the scene")
                    continue
                }
                var d = InvariantChecks.outlineDistance(end, point)
                if (drawn && d > tol) d = minOf(d, InvariantChecks.drawnOutlineDistance(groupOps(scene, endId), point))
                f.check(case, d <= tol) { "$edgeId's end (${point.x}, ${point.y}) is $d from $endId's outline" }
            }
        }
    }

    /** Each edge's ends lie on the outline of some node or cluster, within [tol]. */
    private fun edgeEndsOnSomeOutline(case: InvariantCase, f: Failures, scene: Scene, tol: Double) {
        val shapes = scene.elements.filter { it.kind != ElementKind.EDGE }
        for (edge in scene.elements) {
            if (edge.kind != ElementKind.EDGE) continue
            val (p, q) = InvariantChecks.ends(edge) ?: continue
            for (point in listOf(p, q)) {
                var best = Double.POSITIVE_INFINITY
                for (s in shapes) best = minOf(best, InvariantChecks.outlineDistance(s, point))
                f.check(case, best <= tol) { "${edge.id}'s end (${point.x}, ${point.y}) is $best from every outline" }
            }
        }
    }

    /** The ops of [id]'s groups, opened. */
    private fun groupOps(scene: Scene, id: String): List<DrawOp> {
        val out = ArrayList<DrawOp>()
        fun walk(op: DrawOp, inGroup: Boolean) {
            if (op is DrawOp.Group) {
                for (child in op.ops) walk(child, inGroup || op.elementId == id)
            } else if (inGroup) {
                out.add(op)
            }
        }
        for (op in scene.ops) walk(op, false)
        return out
    }

    /** [values] map to [coords] by one increasing (or, with [decreasing], decreasing) straight line, within [tol]. */
    private fun linear(case: InvariantCase, f: Failures, values: List<Double>, coords: List<Double>, tol: Double, what: String, decreasing: Boolean = false) {
        // The line through the smallest and the largest value: rounding moves each end by at most half
        // of what it moves any point, so [tol] can be what the rounding allows.
        var a = -1
        var b = -1
        for (i in values.indices) {
            if (a < 0 || values[i] < values[a]) a = i
            if (b < 0 || values[i] > values[b]) b = i
        }
        if (a >= 0 && b >= 0 && values[a] == values[b]) b = -1
        for (i in values.indices) {
            for (j in values.indices) {
                if (values[i] < values[j]) {
                    val ok = if (decreasing) coords[i] >= coords[j] - tol else coords[i] <= coords[j] + tol
                    f.check(case, ok) { "$what: value ${values[i]} at ${coords[i]} but ${values[j]} at ${coords[j]}" }
                }
            }
        }
        if (a < 0 || b < 0) return
        val k = (coords[b] - coords[a]) / (values[b] - values[a])
        for (i in values.indices) {
            val expected = coords[a] + (values[i] - values[a]) * k
            f.check(case, abs(coords[i] - expected) <= tol) { "$what: value ${values[i]} at ${coords[i]}, off the line through the others by ${coords[i] - expected}" }
        }
    }

    private fun centerX(b: Box) = b.x + b.width / 2.0

    /** A screen reader reaches [ids] (those in the scene) in this order. */
    private fun readingOrder(case: InvariantCase, f: Failures, scene: Scene, ids: List<String>, what: String) {
        val els = byId(scene)
        val order = ids.mapNotNull { els[it] }
        for (i in 1 until order.size) {
            f.check(case, order[i].accessibilityOrder > order[i - 1].accessibilityOrder) { "$what: ${order[i].id} is read before ${order[i - 1].id}" }
        }
    }

    // ---- graphs ----

    private fun flowchart(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as FlowchartModel
        noOverlap(case, f, scene.elements.filter { it.kind == ElementKind.NODE }, "nodes", { it.bounds })
        val nodes = model.nodes.map { it.id }.toSet()
        fun element(id: String) = if (id in nodes) "node:$id" else "cluster:$id"
        // Ends are on the outline exactly (LayoutTest checks the layout's to 1e-6); 0.5 for the hit
        // shapes, which approximate curved outlines.
        edgeEnds(case, f, scene, model.edges.map { Triple(it.elementId, element(it.from), element(it.to)) }, 0.5)
    }

    private fun state(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as StateModel
        noOverlap(case, f, scene.elements.filter { it.kind == ElementKind.NODE }, "states")
        val ids = model.nodes.associate { it.id to it.elementId }
        edgeEnds(case, f, scene, model.edges.map { Triple(it.elementId, ids[it.from] ?: it.from, ids[it.to] ?: it.to) }, 0.5)
    }

    private fun classDiagram(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as ClassModel
        noOverlap(case, f, scene.elements.filter { it.kind == ElementKind.NODE }, "classes and notes")
        // A relation runs between its classes (or, at a lollipop end with no other marker, the
        // interface), as ClassScene's graph joins them; a note's link from the note to its class.
        val classes = model.classes.associate { it.id to it.elementId }
        val interfaces = model.interfaces.associate { it.id to it.elementId }
        val ends = ArrayList<Triple<String, String, String>>()
        for (n in model.notes) n.forClass?.let { c -> classes[c]?.let { ends.add(Triple("link:" + n.id, n.elementId, it)) } }
        for (r in model.relations) {
            val startIsInterface = r.type1 == ClassRelationType.LOLLIPOP && r.type2 == ClassRelationType.NONE
            val endIsInterface = !startIsInterface && r.type2 == ClassRelationType.LOLLIPOP && r.type1 == ClassRelationType.NONE
            val from = (if (startIsInterface) interfaces[r.id1] else classes[r.id1]) ?: r.id1
            val to = (if (endIsInterface) interfaces[r.id2] else classes[r.id2]) ?: r.id2
            ends.add(Triple(r.elementId, from, to))
        }
        edgeEnds(case, f, scene, ends, 0.5)
    }

    private fun er(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as ErModel
        noOverlap(case, f, scene.elements.filter { it.kind == ElementKind.NODE }, "entities")
        val ids = model.entities.associate { it.name to it.elementId }
        edgeEnds(case, f, scene, model.relationships.map { Triple(it.elementId, ids[it.entityA] ?: it.entityA, ids[it.entityB] ?: it.entityB) }, 0.5)
    }

    private fun requirement(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as RequirementModel
        noOverlap(case, f, scene.elements.filter { it.kind == ElementKind.NODE }, "requirements and elements")
        // A relationship runs from its source's outline to its target's (names, a requirement's first).
        val ids = HashMap<String, String>()
        for (e in model.elements) ids[e.name] = e.elementId
        for (r in model.requirements) ids[r.name] = r.elementId
        edgeEnds(case, f, scene, model.relationships.map { Triple(it.elementId, ids[it.source] ?: it.source, ids[it.target] ?: it.target) }, 0.5)
    }

    private fun block(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as BlockModel
        // Siblings (blocks with the same parent) never overlap; children are inside (universal).
        val byParent = scene.elements.filter { it.kind != ElementKind.EDGE }.groupBy { it.parent }
        for ((_, siblings) in byParent) noOverlap(case, f, siblings, "blocks")
        // An edge runs between its blocks' outlines (an edge from a block to itself has no extent, as in
        // Mermaid), within 1: the round and diamond outlines' hit shapes sit half a point off Mermaid's intersections.
        val ids = HashMap<String, String>()
        for (n in model.nodes) n.id?.let { ids[it] = n.elementId }
        edgeEnds(case, f, scene, model.edges.map { Triple(it.elementId, ids[it.start ?: ""] ?: "", ids[it.end ?: ""] ?: "") }, 1.0)
    }

    private fun architecture(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as ArchitectureModel
        val els = byId(scene)
        noOverlap(case, f, scene.elements.filter { it.kind == ElementKind.NODE }, "services")
        // Each edge leaves and enters a service at the side it names: the icon's left or right side at
        // its middle height, the middle of its top, or under its label (Pele's ports).
        val ids = model.nodes.associate { it.id to it.elementId }
        val size = model.iconSize
        for (e in model.edges) {
            val edge = els[e.elementId] ?: continue
            val (p, q) = InvariantChecks.ends(edge) ?: continue
            for ((id, side, point) in listOf(Triple(e.lhsId, e.lhsSide, p), Triple(e.rhsId, e.rhsSide, q))) {
                val box = els[ids[id] ?: ""]?.bounds ?: continue
                val cx = centerX(box)
                val ok = when (side) {
                    ArchitectureSide.LEFT -> abs(point.x - (cx - size / 2.0)) < EPS && abs(point.y - (box.y + size / 2.0)) < EPS
                    ArchitectureSide.RIGHT -> abs(point.x - (cx + size / 2.0)) < EPS && abs(point.y - (box.y + size / 2.0)) < EPS
                    ArchitectureSide.TOP -> abs(point.x - cx) < EPS && abs(point.y - box.y) < EPS
                    ArchitectureSide.BOTTOM -> abs(point.x - cx) < EPS && point.y >= box.y + size - EPS && point.y <= box.y + box.height + 2.0 + EPS
                }
                f.check(case, ok) { "${edge.id}'s end (${point.x}, ${point.y}) is not on $id's $side side (box $box)" }
            }
        }
    }

    private fun c4(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as C4Model
        noOverlap(case, f, scene.elements.filter { it.kind == ElementKind.NODE }, "elements")
        // A relationship runs from where the line between the centres leaves one shape to where it
        // enters the other: on each one's outline, its box's or (a person's head and body, a cylinder's
        // or a queue's curved end) one its group paints.
        val ids = HashMap<String, String>()
        for (el in model.elements) el.alias?.let { ids[it] = el.elementId }
        for (b in model.boundaries) b.alias?.let { ids[it] = b.elementId }
        edgeEnds(case, f, scene, model.rels.map { Triple(it.elementId, ids[it.string("from") ?: ""] ?: "", ids[it.string("to") ?: ""] ?: "") }, 0.5, drawn = true)
    }

    private fun eventModeling(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as EventModelingModel
        val els = byId(scene)
        // Time runs right: each frame's box starts right of the one before (Mermaid's 70 overlap still
        // moves it at least 30); turned for a phone, it runs down: each starts below the one before.
        val down = Adaptations.FLIP_DIRECTION in scene.report.adaptations
        var last: Box? = null
        for (fr in model.frames) {
            val el = els[fr.elementId] ?: continue
            last?.let {
                val after = if (down) el.bounds.y > it.y else el.bounds.x > it.x
                f.check(case, after) { "${el.id} ${el.bounds} does not start ${if (down) "below" else "right of"} the frame before it $it" }
            }
            last = el.bounds
        }
        // A relation runs from its source's box to its target's box.
        val s = EventModelingLayout.structure(model)
        for (r in 0 until s.relations) {
            val id = "relation:$r"
            val from = els[model.frames[s.source[r]].elementId]?.bounds ?: continue
            val to = els[model.frames[s.target[r]].elementId]?.bounds ?: continue
            val line = groupOps(scene, id).filterIsInstance<DrawOp.Path>().firstOrNull()
            if (line == null) {
                f.add(case, "$id draws no line")
                continue
            }
            val a = line.commands.first() as PathCommand.MoveTo
            val b = line.commands[1] as PathCommand.LineTo
            f.check(case, InvariantChecks.contains(from, Box(a.x, a.y, 0.0, 0.0), 1e-6)) { "$id starts at (${a.x}, ${a.y}), off its source $from" }
            f.check(case, InvariantChecks.contains(to, Box(b.x, b.y, 0.0, 0.0), 1e-6)) { "$id ends at (${b.x}, ${b.y}), off its target $to" }
        }
        // Read: the swimlanes, then each frame followed by the relations into it.
        val order = ArrayList<String>()
        for (k in 0 until s.lanes) order.add(EventModelingScene.laneId(s, k))
        for (i in model.frames.indices) {
            order.add(model.frames[i].elementId)
            for (r in 0 until s.relations) if (s.target[r] == i) order.add("relation:$r")
        }
        readingOrder(case, f, scene, order, "swimlanes, then frames each with the relations into it")
    }

    private fun treemap(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as TreemapModel
        val els = byId(scene)
        // d3's tiles: the leaves apart, each item inside its section, siblings apart.
        noOverlap(case, f, scene.elements.filter { it.kind == ElementKind.NODE }, "leaves")
        for (node in model.nodes) {
            val el = els[node.elementId] ?: continue
            val parent = if (node.parent < 0) null else els[model.nodes[node.parent].elementId]
            if (parent != null) {
                val a = el.bounds
                val b = parent.bounds
                f.check(case, a.x >= b.x - EPS && a.y >= b.y - EPS && a.x + a.width <= b.x + b.width + EPS && a.y + a.height <= b.y + b.height + EPS) {
                    "${node.elementId} $a is not inside ${parent.id} $b"
                }
            }
            f.check(case, el.parent == parent?.id) { "${node.elementId}'s parent is ${el.parent}, not ${parent?.id}" }
        }
        for (node in model.nodes) {
            val siblings = node.children.mapNotNull { els[model.nodes[it].elementId] }
            noOverlap(case, f, siblings, "${node.elementId}'s items")
        }
        noOverlap(case, f, model.roots.mapNotNull { els[model.nodes[it].elementId] }, "top-level items")
        readingOrder(case, f, scene, model.nodes.map { it.elementId }, "items")
    }

    private fun mindmap(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as MindmapModel
        noOverlap(case, f, scene.elements.filter { it.kind == ElementKind.NODE }, "nodes", { it.bounds })
        edgeEnds(case, f, scene, model.edges.map { Triple(it.elementId, it.from.elementId, it.to.elementId) }, 0.5)
        readingOrder(case, f, scene, model.nodes.map { it.elementId }, "nodes, depth first")
    }

    private fun gitGraph(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as GitGraphModel
        val els = byId(scene)
        val commits = model.commits.mapNotNull { c -> els[c.elementId]?.let { c to it } }
        noOverlap(case, f, commits.map { it.second }, "commit dots")
        // Along the flow, commits are in their order; across it, each branch keeps one lane.
        val down = model.direction == FlowDirection.TB || model.direction == FlowDirection.BT
        fun along(el: SceneElement): Double = InvariantChecks.interiorPoint(el.hitShape)!!.let { if (down) it.y else it.x }
        fun across(el: SceneElement): Double = InvariantChecks.interiorPoint(el.hitShape)!!.let { if (down) it.x else it.y }
        val sign = if (model.direction == FlowDirection.BT) -1.0 else 1.0
        for (i in 1 until commits.size) {
            val (a, ea) = commits[i - 1]
            val (b, eb) = commits[i]
            if (a.seq < b.seq) f.check(case, sign * (along(eb) - along(ea)) > EPS) { "commit ${b.id} is not after ${a.id} along the flow" }
        }
        val lanes = HashMap<String, Double>()
        for ((c, el) in commits) {
            val lane = lanes.getOrPut(c.branch) { across(el) }
            f.check(case, abs(across(el) - lane) <= EPS) { "commit ${c.id} is off its branch ${c.branch}'s lane" }
        }
        val laneOf = lanes.entries.sortedBy { it.value }.map { it.key }
        f.check(case, laneOf.toSet().size == laneOf.size) { "two branches share a lane" }
        // Lines run between commit dots (from centre to centre, as Mermaid draws them).
        edgeEndsOnSomeOutline(case, f, scene, 9.0 + EPS)
    }

    // ---- sequence diagrams ----

    private fun sequence(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as SequenceModel
        val els = byId(scene)
        val participants = model.participants.mapNotNull { els[it.elementId] }
        noOverlap(case, f, participants, "participants")
        for (i in 1 until participants.size) {
            f.check(case, participants[i].bounds.x > participants[i - 1].bounds.x) { "${participants[i].id} is not right of ${participants[i - 1].id}" }
        }
        val lifeline = HashMap<String, Double>()
        for (p in model.participants) els[p.elementId]?.let { lifeline[p.id] = centerX(it.bounds) }
        val headBottom = participants.maxOfOrNull { it.bounds.y + it.bounds.height } ?: 0.0
        // Messages run top to bottom in their order, below the participants, each from one lifeline to the
        // other (an end moved by at most the activation boxes it starts or ends on, 10 wide each, and
        // the arrowhead's room).
        var lastY = Double.NEGATIVE_INFINITY
        for (e in model.events) {
            if (!e.kind.isMessage) continue
            val el = els[e.elementId ?: ""] ?: continue
            val (p, q) = InvariantChecks.ends(el) ?: continue
            f.check(case, p.y > lastY) { "${el.id} at ${p.y} is not below the message before it ($lastY)" }
            f.check(case, p.y > headBottom) { "${el.id} at ${p.y} is above the participants' bottom $headBottom" }
            lastY = p.y
            val a = lifeline[e.from] ?: continue
            val b = lifeline[e.to] ?: continue
            if (e.from == e.to) continue
            f.check(case, abs(p.x - a) <= 40.0) { "${el.id} starts at ${p.x}, ${p.x - a} from ${e.from}'s lifeline" }
            f.check(case, abs(q.x - b) <= 40.0) { "${el.id} ends at ${q.x}, ${q.x - b} from ${e.to}'s lifeline" }
        }
        // Activations: each is its lifeline's box, shifted right by whole half widths for nesting, below the
        // head. Within 10: one opened before the first message starts 2 below Mermaid's vertical position,
        // which is 8 above a stick-figure actor's drawn bottom (as Mermaid draws it).
        for (p in model.participants) {
            val head = els[p.elementId] ?: continue
            val x = lifeline[p.id] ?: continue
            for (op in groupOps(scene, p.elementId)) {
                if (op !is DrawOp.Rect) continue
                val fill = op.fill as? com.makeramen.merfolk.core.ColorRef.Token ?: continue
                if (!fill.name.startsWith("activationFill")) continue
                val shift = (op.x - (x - op.width / 2.0)) / (op.width / 2.0)
                f.check(case, shift > -EPS && abs(shift - kotlin.math.round(shift)) < 1e-6) { "${p.id}'s activation at ${op.x} is not on its lifeline $x" }
                f.check(case, op.y >= head.bounds.y + head.bounds.height - 10.0 - EPS && op.height >= 0.0) { "${p.id}'s activation at ${op.y} starts above its lifeline" }
            }
        }
        // Notes sit where they say: left of, right of, or over their participants' lifelines.
        for (e in model.events) {
            val placement = e.placement ?: continue
            val el = els[e.elementId ?: ""] ?: continue
            val a = lifeline[e.from] ?: continue
            val b = lifeline[e.to ?: e.from] ?: a
            val box = el.bounds
            when (placement) {
                SequenceNotePlacement.LEFT_OF -> f.check(case, box.x + box.width <= a + EPS) { "${el.id} is not left of ${e.from}" }
                SequenceNotePlacement.RIGHT_OF -> f.check(case, box.x >= a - EPS) { "${el.id} is not right of ${e.from}" }
                SequenceNotePlacement.OVER -> f.check(case, box.x <= minOf(a, b) + EPS && box.x + box.width >= maxOf(a, b) - EPS) { "${el.id} is not over ${e.from}..${e.to}" }
            }
        }
        // A block's frame holds the messages inside it.
        val open = ArrayList<Int>()
        for (e in model.events) {
            if (SequenceKinds.isBlockStart(e.kind)) {
                open.add(e.index)
            } else if (SequenceKinds.isBlockEnd(e.kind)) {
                if (open.isNotEmpty()) open.removeAt(open.size - 1)
            } else if (e.kind.isMessage) {
                val el = els[e.elementId ?: ""] ?: continue
                val line = InvariantChecks.shapeBounds(el.hitShape)
                for (b in open) {
                    val frame = els["block:$b"] ?: continue
                    f.check(case, InvariantChecks.contains(frame.bounds, line, EPS)) { "${el.id} $line is outside its block block:$b ${frame.bounds}" }
                }
            }
        }
    }

    // ---- charts ----

    private fun pie(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as PieModel
        val els = byId(scene)
        val circle = scene.ops.firstOrNull { it is DrawOp.Ellipse } as? DrawOp.Ellipse
        if (circle == null) {
            f.add(case, "no outer circle")
            return
        }
        val cx = circle.centerX
        val cy = circle.centerY
        var sum = 0.0
        for (s in model.sections) sum += s.value
        var drawnSum = 0.0
        for (s in model.sections) if (s.value / sum * 100.0 >= 1.0) drawnSum += s.value
        var total = 0.0
        for (s in model.sections) {
            val el = els[s.elementId] ?: continue
            val shape = el.hitShape
            val span = when (shape) {
                is HitShape.Ellipse -> 2.0 * Math.PI
                is HitShape.Polygon -> sweep(shape.points, cx, cy)
                else -> 0.0
            }
            // Mermaid draws slices of at least 1% only; the rest have their legend row alone.
            if (s.value / sum * 100.0 < 1.0) {
                f.check(case, shape is HitShape.RoundedRect) { "${el.id} under 1% has a slice" }
                continue
            }
            val expected = 2.0 * Math.PI * s.value / drawnSum
            f.check(case, abs(span - expected) < 1e-6) { "${el.id}'s slice spans $span, not $expected" }
            total += span
        }
        f.check(case, drawnSum == 0.0 || abs(total - 2.0 * Math.PI) < 1e-6) { "the slices span $total, not a full turn" }
        // The legend lists the sections top to bottom in order.
        val legend = model.sections.mapNotNull { els[it.elementId]?.labelBounds }
        for (i in 1 until legend.size) f.check(case, legend[i].y > legend[i - 1].y) { "legend row $i is not below row ${i - 1}" }
    }

    /** The angle a slice's outline sweeps around ([cx], [cy]), its points at the centre left out. */
    private fun sweep(points: List<Point>, cx: Double, cy: Double): Double {
        val rim = points.filter { abs(it.x - cx) > 1e-9 || abs(it.y - cy) > 1e-9 }
        var total = 0.0
        for (i in 1 until rim.size) {
            val ax = rim[i - 1].x - cx
            val ay = rim[i - 1].y - cy
            val bx = rim[i].x - cx
            val by = rim[i].y - cy
            total += abs(atan2(ax * by - ay * bx, ax * bx + ay * by))
        }
        return total
    }

    private fun gantt(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as GanttModel
        val els = byId(scene)
        val schedule = GanttSchedule.schedule(model, 0.0).tasks
        // Rows run top to bottom in task order.
        val tasks = model.tasks.mapNotNull { t -> els[t.elementId]?.let { t to it } }
        for (i in 1 until tasks.size) {
            val a = InvariantChecks.shapeBounds(tasks[i - 1].second.hitShape)
            val b = InvariantChecks.shapeBounds(tasks[i].second.hitShape)
            f.check(case, b.y > a.y) { "${tasks[i].second.id} is not below ${tasks[i - 1].second.id}" }
        }
        // Bars map time to x by one line (d3's scale rounds to whole points: 1), and sit right of the
        // axis's start; a task after another starts where that one ends, or later.
        val starts = ArrayList<Double>()
        val xs = ArrayList<Double>()
        val bars = HashMap<String, Box>()
        for ((k, t) in model.tasks.withIndex()) {
            val el = els[t.elementId] ?: continue
            val bar = groupOps(scene, t.elementId).filterIsInstance<DrawOp.Rect>().firstOrNull() ?: continue
            val s = schedule.getOrNull(k) ?: continue
            if (t.milestone) continue
            starts.add(s.start)
            xs.add(bar.x)
            starts.add(s.renderEnd.takeIf { !it.isNaN() } ?: s.end)
            xs.add(bar.x + bar.width)
            t.id?.let { bars[it] = Box(bar.x, bar.y, bar.width, bar.height) }
            f.check(case, bar.x >= 0.0 && bar.width >= 0.0 && bar.x + bar.width <= scene.width + EPS) { "${el.id}'s bar ${bar.x}..${bar.x + bar.width} is off the axis" }
        }
        linear(case, f, starts, xs, 1.0 + EPS, "bars")
        val after = Regex("""t(\d+), after t(\d+)""")
        for (m in after.findAll(case.source)) {
            val task = bars["t" + m.groupValues[1]] ?: continue
            val before = bars["t" + m.groupValues[2]] ?: continue
            f.check(case, task.x >= before.x + before.width - 1.0 - EPS) { "t${m.groupValues[1]} starts at ${task.x}, before t${m.groupValues[2]} ends at ${before.x + before.width}" }
        }
    }

    private fun timeline(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as TimelineModel
        val els = byId(scene)
        noOverlap(case, f, scene.elements.filter { it.kind == ElementKind.NODE }, "periods and events", { it.bounds })
        var last: Box? = null
        for (p in model.periods) {
            val period = els[p.elementId]?.bounds ?: continue
            last?.let { f.check(case, period.x > it.x) { "${p.elementId} is not right of the period before it" } }
            last = period
            var above = period
            for (e in p.events) {
                val event = els[e.elementId]?.bounds ?: continue
                f.check(case, event.y >= above.y + above.height - EPS) { "${e.elementId} is not below what comes before it in ${p.elementId}" }
                f.check(case, abs(centerX(event) - centerX(period)) < EPS) { "${e.elementId} is not under ${p.elementId}" }
                above = event
            }
        }
        readingOrder(case, f, scene, model.periods.flatMap { p -> listOf(p.elementId) + p.events.map { it.elementId } }, "periods, each with its events")
    }

    private fun journey(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as JourneyModel
        val els = byId(scene)
        val tasks = model.tasks.mapNotNull { t -> els[t.elementId]?.let { t to it } }
        noOverlap(case, f, tasks.map { it.second }, "tasks")
        for (i in 1 until tasks.size) {
            val a = tasks[i - 1].second.hitShape
            val b = tasks[i].second.hitShape
            f.check(case, InvariantChecks.shapeBounds(b).x > InvariantChecks.shapeBounds(a).x) { "${tasks[i].second.id} is not right of the task before it" }
        }
        // The face sits higher for a higher score: one line, 30 points a score step (Mermaid's).
        val scores = ArrayList<Double>()
        val faces = ArrayList<Double>()
        for ((t, el) in tasks) {
            val face = groupOps(scene, el.id).filterIsInstance<DrawOp.Ellipse>().maxByOrNull { it.radiusX } ?: continue
            scores.add(t.score)
            faces.add(face.centerY)
        }
        linear(case, f, scores, faces, EPS, "faces", decreasing = true)
        readingOrder(case, f, scene, model.tasks.map { it.elementId }, "tasks")
    }

    private fun quadrant(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as QuadrantModel
        val els = byId(scene)
        val quadrants = (1..4).mapNotNull { els["quadrant:$it"]?.bounds }
        if (quadrants.size < 4) return
        val left = quadrants.minOf { it.x }
        val top = quadrants.minOf { it.y }
        val right = quadrants.maxOf { it.x + it.width }
        val bottom = quadrants.maxOf { it.y + it.height }
        // Each point's dot is where its x and y put it in the plot: x from the left, y from the bottom.
        for (p in model.points) {
            val dot = groupOps(scene, p.elementId).filterIsInstance<DrawOp.Ellipse>().firstOrNull() ?: continue
            val x = left + p.x * (right - left)
            val y = bottom - p.y * (bottom - top)
            f.check(case, abs(dot.centerX - x) < 1e-6 && abs(dot.centerY - y) < 1e-6) { "${p.elementId} (${p.x}, ${p.y}) is at (${dot.centerX}, ${dot.centerY}), not ($x, $y)" }
        }
    }

    private fun xyChart(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as XyChartModel
        val els = byId(scene)
        val horizontal = (model.orientation ?: model.settings.chartOrientation) == XyChartOrientation.HORIZONTAL
        // A bar's length and a line point's place follow its value by one line, for every series.
        val values = ArrayList<Double>()
        val lengths = ArrayList<Double>()
        val linePoints = ArrayList<Double>()
        val lineValues = ArrayList<Double>()
        for ((s, plot) in model.plots.withIndex()) {
            if (plot.kind == XyChartPlotKind.BAR) {
                for ((i, d) in plot.data.withIndex()) {
                    val v = d.value ?: continue
                    val bar = groupOps(scene, "plot:$s:$i").filterIsInstance<DrawOp.Rect>().firstOrNull() ?: continue
                    values.add(v)
                    lengths.add(if (horizontal) bar.width else bar.height)
                }
            } else {
                val line = els["plot:$s"]?.hitShape as? HitShape.Polyline ?: continue
                var k = 0
                for (d in plot.data) {
                    val v = d.value ?: continue
                    if (k >= line.points.size) break
                    lineValues.add(v)
                    linePoints.add(if (horizontal) line.points[k].x else line.points[k].y)
                    k++
                }
                // Categories run left to right (top to bottom when horizontal).
                for (j in 1 until line.points.size) {
                    val a = line.points[j - 1]
                    val b = line.points[j]
                    f.check(case, if (horizontal) b.y > a.y else b.x > a.x) { "plot:$s's points are not in category order" }
                }
            }
        }
        linear(case, f, values, lengths, 1e-6, "bars")
        linear(case, f, lineValues, linePoints, 1e-6, "line points", decreasing = !horizontal)
    }

    private fun radar(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as RadarModel
        val els = byId(scene)
        // Each curve's points sit on their axes, as far out as their values (one scale for all curves).
        val values = ArrayList<Double>()
        val radii = ArrayList<Double>()
        val polygons = model.curves.mapNotNull { c -> (els[c.elementId]?.hitShape as? HitShape.Polygon)?.let { c to it.points } }
        if (polygons.isEmpty()) return
        // The centre: where the axis lines start.
        val center = radarCenter(scene, model) ?: return
        for ((c, points) in polygons) {
            if (points.size != c.entries.size) {
                f.add(case, "${c.elementId} has ${points.size} points for ${c.entries.size} values")
                continue
            }
            for ((i, p) in points.withIndex()) {
                val v = c.entries[i]
                values.add(v)
                radii.add(sqrt((p.x - center.x) * (p.x - center.x) + (p.y - center.y) * (p.y - center.y)))
            }
        }
        linear(case, f, values, radii, 1e-6, "curve points")
    }

    /** Where the radar's axis lines start: the first point of the path in axis 0's group. */
    private fun radarCenter(scene: Scene, model: RadarModel): Point? {
        val axis = model.axes.firstOrNull() ?: return null
        for (op in groupOps(scene, axis.elementId)) {
            if (op is DrawOp.Path) {
                val first = op.commands.firstOrNull() as? com.makeramen.merfolk.core.PathCommand.MoveTo ?: continue
                return Point(first.x, first.y)
            }
        }
        return null
    }

    private fun sankey(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as SankeyModel
        val els = byId(scene)
        val inflow = DoubleArray(model.nodes.size)
        val outflow = DoubleArray(model.nodes.size)
        for (l in model.links) {
            outflow[l.source] += l.value
            inflow[l.target] += l.value
        }
        // A node is as tall as its larger flow, a link as wide as its value, on one scale.
        val values = ArrayList<Double>()
        val sizes = ArrayList<Double>()
        val boxes = HashMap<Int, Box>()
        for ((i, n) in model.nodes.withIndex()) {
            val el = els[n.elementId] ?: continue
            val box = InvariantChecks.shapeBounds(el.hitShape)
            boxes[i] = box
            values.add(maxOf(inflow[i], outflow[i]))
            sizes.add(box.height)
        }
        // Mermaid draws a link at least 1 wide (`Math.max(1, d.width)`): one drawn 1 wide is checked below to be
        // at most 1 on the scale, not on it (a small value on a phone's narrower scale).
        val thin = ArrayList<Double>()
        for (l in model.links) {
            val el = els[l.elementId] ?: continue
            val line = el.hitShape as? HitShape.Polyline ?: continue
            if (2.0 * line.halfWidth == 1.0) {
                thin.add(l.value)
            } else {
                values.add(l.value)
                sizes.add(2.0 * line.halfWidth)
            }
            // A link runs from its source's right side to its target's left side.
            val a = boxes[l.source] ?: continue
            val b = boxes[l.target] ?: continue
            val p = line.points.first()
            val q = line.points.last()
            f.check(case, abs(p.x - (a.x + a.width)) < 1e-6 && abs(q.x - b.x) < 1e-6) { "${el.id} runs from ${p.x} to ${q.x}, not ${a.x + a.width} to ${b.x}" }
            f.check(case, p.y >= a.y - 1e-6 && p.y <= a.y + a.height + 1e-6 && q.y >= b.y - 1e-6 && q.y <= b.y + b.height + 1e-6) { "${el.id} leaves or reaches its node outside it" }
        }
        // Proportional: a straight line through 0.
        values.add(0.0)
        sizes.add(0.0)
        linear(case, f, values, sizes, 1e-6, "node heights and link widths")
        var top = 0
        for (i in values.indices) if (values[i] > values[top]) top = i
        if (values[top] > 0.0) {
            val scale = sizes[top] / values[top]
            for (v in thin) f.check(case, v * scale <= 1.0 + 1e-6) { "node heights and link widths: value $v drawn 1 wide, ${v * scale} on the scale" }
        }
    }

    private fun packet(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as PacketModel
        val els = byId(scene)
        // Each row's pieces, in bit order, as drawn: one rectangle each in its field's group.
        val pieces = ArrayList<Pair<String, Double>>()
        for (row in model.rows) for (block in row) pieces.add(model.fields[block.field].elementId to block.end - block.start + 1.0)
        val rects = HashMap<String, MutableList<DrawOp.Rect>>()
        for (fl in model.fields) rects[fl.elementId] = groupOps(scene, fl.elementId).filterIsInstance<DrawOp.Rect>().toMutableList()
        val drawn = ArrayList<Pair<Box, Double>>()
        for ((id, bits) in pieces) {
            val list = rects[id] ?: continue
            if (list.isEmpty()) {
                f.add(case, "$id has fewer pieces drawn than its rows hold")
                break
            }
            val r = list.removeAt(0)
            drawn.add(Box(r.x, r.y, r.width, r.height) to bits)
        }
        for (i in drawn.indices) {
            for (j in i + 1 until drawn.size) f.check(case, !InvariantChecks.overlap(drawn[i].first, drawn[j].first)) { "pieces $i and $j overlap" }
        }
        // Bit order: each piece is right of the one before on its row (left of it, descending), or on a later row.
        val sign = if (model.descending) -1.0 else 1.0
        for (i in 1 until drawn.size) {
            val a = drawn[i - 1].first
            val b = drawn[i].first
            f.check(case, b.y > a.y + EPS || (abs(b.y - a.y) < EPS && sign * (b.x - a.x) > 0.0)) { "piece $i $b does not follow piece ${i - 1} $a" }
        }
        // A piece is as wide as its bits, on one scale.
        linear(case, f, drawn.map { it.second }, drawn.map { it.first.width }, 1e-6, "piece widths")
        readingOrder(case, f, scene, model.fields.map { it.elementId }, "fields")
    }

    private fun info(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as InfoModel
        // One element, the version, drawn whole inside the canvas as `v` and the version.
        f.check(case, scene.elements.size == 1 && scene.elements[0].id == model.elementId) { "the version is not the one element" }
        val texts = groupOps(scene, model.elementId).filterIsInstance<DrawOp.Text>()
        f.check(case, texts.size == 1 && texts[0].text == "v" + model.version) { "the version text is not drawn once" }
        for (t in texts) {
            f.check(case, t.box.x >= 0.0 && t.box.y >= 0.0 && t.box.x + t.box.width <= scene.width && t.box.y + t.box.height <= scene.height) {
                "the version text ${t.box} leaves the ${scene.width} by ${scene.height} canvas"
            }
        }
        readingOrder(case, f, scene, listOf(model.elementId), "the version")
    }

    private fun kanban(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as KanbanModel
        val els = byId(scene)
        var last: Box? = null
        for (c in model.columns) {
            val column = els[c.item.elementId] ?: continue
            last?.let { f.check(case, column.bounds.x >= it.x + it.width - EPS) { "${column.id} is not right of the column before it" } }
            last = column.bounds
            var above: Box? = null
            for (card in c.cards) {
                val el = els[card.elementId] ?: continue
                f.check(case, InvariantChecks.contains(column.bounds, el.bounds)) { "${el.id} is outside its column ${column.id}" }
                above?.let { f.check(case, el.bounds.y >= it.y + it.height - EPS) { "${el.id} is not below the card before it" } }
                above = el.bounds
            }
        }
        readingOrder(case, f, scene, model.columns.flatMap { c -> listOf(c.item.elementId) + c.cards.map { it.elementId } }, "columns, each with its cards")
    }

    private fun ishikawa(case: InvariantCase, scene: Scene, f: Failures) {
        val model = case.model as IshikawaModel
        val els = byId(scene)
        // Every node is drawn, inside the canvas, and read in source order: the effect, then its causes.
        for (n in model.nodes) {
            val el = els[n.elementId]
            f.check(case, el != null) { "${n.elementId} is not in the scene" }
            if (el == null) continue
            val b = el.bounds
            f.check(case, b.x >= -EPS && b.y >= -EPS && b.x + b.width <= scene.width + EPS && b.y + b.height <= scene.height + EPS) { "${el.id} $b is outside the canvas" }
        }
        readingOrder(case, f, scene, model.nodes.map { it.elementId }, "the effect, then the causes in source order")
    }
}
