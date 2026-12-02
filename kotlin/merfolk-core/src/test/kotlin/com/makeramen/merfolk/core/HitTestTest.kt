package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

// Same cases, in the same order, as swift/Tests/MerfolkCoreTests/HitTestTests.swift.
class HitTestTest {
    private fun scene(source: String): Scene {
        val model = Merfolk().parse(source, ParseMode.LENIENT).model ?: fail("no model")
        return Merfolk().scene(model, TestTextMeasurer()).scene ?: fail("no scene")
    }

    private fun element(scene: Scene, id: String): SceneElement = scene.elements.first { it.id == id }

    @Test
    fun nodesEdgeLabelsAndEdges() {
        val s = scene("flowchart TD\n  A -->|label| B")
        val a = element(s, "node:A").bounds
        assertEquals("node:A", s.hitTest(a.x + a.width / 2.0, a.y + a.height / 2.0, 0.0))
        val edge = element(s, "edge:A->B#0")
        val label = edge.labelBounds ?: fail("no label")
        assertEquals("edge:A->B#0", s.hitTest(label.x + 1.0, label.y + 1.0, 0.0))
        val line = (edge.hitShape as HitShape.Polyline).points
        val start = line[0]
        // The edge starts on A's outline: the node wins.
        assertEquals("node:A", s.hitTest(start.x, start.y, 4.0))
        // Just below A, on the line, outside A's tolerance band.
        assertEquals("edge:A->B#0", s.hitTest(start.x + 0.5, start.y + 8.0, 4.0))
        assertNull(s.hitTest(-100.0, -100.0, 10.0))
        assertNull(s.hitTest(s.width - 1.0, 1.0, 0.0))
    }

    @Test
    fun marksAndInvisibleLinks() {
        val s = scene("flowchart TD\n  A x--o B\n  A x--x C\n  A ~~~ D\n  A ~~~|hidden| E")
        // A mark at each end: the hit shape reaches both ends, past where the line stops.
        val line = (element(s, "edge:A->C#0").hitShape as HitShape.Polyline).points
        val a = element(s, "node:A").bounds
        val c = element(s, "node:C").bounds
        assertTrue(line.first().y <= a.y + a.height + 0.001, "starts at A: ${line.first()}")
        assertTrue(line.last().y >= c.y - 0.001, "ends at C: ${line.last()}")
        assertEquals("A to C, crosses at both ends", element(s, "edge:A->C#0").accessibilityLabel)
        // An invisible link without a label has no element and draws nothing: nothing to hit or read out.
        assertTrue(s.elements.none { it.id == "edge:A->D#0" })
        assertTrue(s.ops.none { it is DrawOp.Group && it.elementId == "edge:A->D#0" })
        assertEquals("edge:A->E#0", s.accessibilityOrder().last().id)
        assertEquals(3, s.elements.count { it.kind == ElementKind.EDGE })
        // One with a label is hit only on its label, which is drawn.
        val labelled = element(s, "edge:A->E#0")
        assertTrue((labelled.hitShape as HitShape.Polyline).points.isEmpty())
        val label = labelled.labelBounds ?: fail("no label")
        assertEquals("edge:A->E#0", s.hitTest(label.x + 1.0, label.y + 1.0, 0.0))
        assertEquals("A to E, invisible link: hidden", labelled.accessibilityLabel)
    }

    @Test
    fun toleranceWidensTheTarget() {
        val s = scene("flowchart TD\n  A")
        val a = element(s, "node:A").bounds
        val x = a.x + a.width + 3.0
        val y = a.y + a.height / 2.0
        assertNull(s.hitTest(x, y, 2.0))
        assertEquals("node:A", s.hitTest(x, y, 3.5))
        assertNull(s.hitTest(x, y, -5.0))
    }

    @Test
    fun shapesHitTheirOutlineNotTheirBox() {
        val s = scene("flowchart LR\n  r(Round) --- d{Diamond} --- c((Circle))")
        val r = element(s, "node:r").bounds
        // The very corner of a rounded box is outside its outline.
        assertNull(s.hitTest(r.x + 1.0, r.y + 1.0, 0.0))
        assertEquals("node:r", s.hitTest(r.x + 12.0, r.y + 1.0, 0.0))
        val d = element(s, "node:d").bounds
        assertNull(s.hitTest(d.x + 2.0, d.y + 2.0, 0.0))
        assertEquals("node:d", s.hitTest(d.x + d.width / 2.0, d.y + 2.0, 0.0))
        val c = element(s, "node:c").bounds
        assertNull(s.hitTest(c.x + 2.0, c.y + 2.0, 0.0))
        assertEquals("node:c", s.hitTest(c.x + c.width / 2.0, c.y + 1.0, 0.0))
    }

    @Test
    fun everyShapeIsHitAtItsCentre() {
        // A short label and one 40 lines tall, which once pushed the odd shape's notch past its centre.
        val tall = (1..40).joinToString("<br>") { "line" }
        val covered = SHAPE_NAMES.map { if (it == "ellipse") NodeShape.ELLIPSE else NodeShape.forName(it) }.toSet()
        assertEquals(NodeShape.entries.toSet(), covered)
        for (name in SHAPE_NAMES) {
            for (label in listOf("x", tall)) {
                val node = if (name == "ellipse") "A(-$label-)" else "A@{ shape: $name, label: \"$label\" }"
                val s = scene("flowchart TD\n  $node")
                val a = element(s, "node:A").bounds
                assertEquals("node:A", s.hitTest(a.x + a.width / 2.0, a.y + a.height / 2.0, 0.0), "$name, ${label.length} characters")
            }
        }
    }

    @Test
    fun anHourglassIsHitAtItsCentreWhereverItIs() {
        // Planned for a phone, the hourglass sits at x = 498.137…, where its centre worked out from
        // its bounds is an ulp off the point its triangles meet at (a Swift fuzzer finding): it is hit
        // in its box, not on its outline.
        val model = Merfolk().parse("flowchart LR\nA1@{ shape: bang, label: bang }\nA2@{ shape: notch-rect, label: notch-rect }\nA3@{ shape: cloud, label: cloud }\nA4@{ shape: hourglass, label: hourglass }\nA5@{ shape: bolt, label: bolt }\nA6@{ shape: brace, label: brace }\n", ParseMode.LENIENT).model as? FlowchartModel ?: fail("no model")
        val phone = Viewport(WidthClass.of(358.0))
        val planned = Planner(Theme.NEO_LITE).run(model, TestTextMeasurer(), viewport = phone, policy = LayoutPolicy.ADAPTIVE).planned
            ?: fail("no plan")
        val s = SceneBuilder.build(planned, Theme.NEO_LITE)
        for (el in s.elements) {
            val b = el.bounds
            assertEquals(el.id, s.hitTest(b.x + b.width / 2.0, b.y + b.height / 2.0, 0.0))
        }
        assertTrue(element(s, "node:A4").hitShape is HitShape.RoundedRect)
    }

    @Test
    fun theNearestEdgeWins() {
        val s = scene("flowchart TD\n  A --> B\n  A --> C")
        val first = (element(s, "edge:A->B#0").hitShape as HitShape.Polyline).points
        val second = (element(s, "edge:A->C#0").hitShape as HitShape.Polyline).points
        val p = first[first.size - 2]
        val q = second[second.size - 2]
        assertEquals("edge:A->B#0", s.hitTest(p.x, p.y, 1.0))
        assertEquals("edge:A->C#0", s.hitTest(q.x, q.y, 1.0))
    }

    @Test
    fun distancesAreSigned() {
        val box = HitShape.RoundedRect(Box(0.0, 0.0, 10.0, 10.0), 0.0)
        assertEquals(-5.0, HitTest.distance(box, 5.0, 5.0))
        assertEquals(2.0, HitTest.distance(box, 12.0, 5.0))
        val circle = HitShape.Ellipse(0.0, 0.0, 5.0, 5.0)
        assertEquals(0.0, HitTest.distance(circle, 3.0, 4.0))
        val diamond = HitShape.Polygon(listOf(Point(0.0, -5.0), Point(5.0, 0.0), Point(0.0, 5.0), Point(-5.0, 0.0)))
        assertTrue(HitTest.distance(diamond, 0.0, 0.0) < 0.0)
        assertTrue(HitTest.distance(diamond, 4.0, 4.0) > 0.0)
        val line = HitShape.Polyline(listOf(Point(0.0, 0.0), Point(10.0, 0.0)), 1.0)
        assertEquals(2.0, HitTest.distance(line, 5.0, 3.0))
        assertEquals(4.0, HitTest.distance(line, 15.0, 0.0))
    }

    @Test
    fun clustersComeLastAndTheInnermostWins() {
        val s = scene("flowchart TD\n  subgraph outer\n    subgraph inner\n      a --> b\n    end\n  end\n  b --> c")
        val inner = element(s, "cluster:inner").bounds
        val outer = element(s, "cluster:outer").bounds
        val a = element(s, "node:a").bounds
        // A node inside a cluster wins over the cluster.
        assertEquals("node:a", s.hitTest(a.x + a.width / 2.0, a.y + a.height / 2.0, 0.0))
        // Inside both clusters, away from nodes and edges: the inner one.
        assertEquals("cluster:inner", s.hitTest(inner.x + 2.0, inner.y + 2.0, 0.0))
        // Inside the outer one only.
        assertEquals("cluster:outer", s.hitTest(outer.x + 2.0, outer.y + 2.0, 0.0))
        // Near the inner one's border from outside but inside the outer: inside beats near.
        assertEquals("cluster:outer", s.hitTest(inner.x - 1.0, inner.y + 2.0, 2.0))
        // An edge inside a cluster wins over the cluster.
        val line = (element(s, "edge:a->b#0").hitShape as HitShape.Polyline).points
        val mid = line[line.size / 2]
        assertEquals("edge:a->b#0", s.hitTest(mid.x, mid.y, 1.0))
        assertNull(s.hitTest(outer.x - 6.0, outer.y - 6.0, 2.0))
    }

    @Test
    fun aPieLegendRowOverTheSlicesHitsItsSection() {
        // The legend in the middle of a pie with no hole: every row lies over a slice, mostly Big's.
        val s = scene("%%{init: {\"pie\": {\"legendPosition\": \"center\"}}}%%\npie\n  \"Big\" : 9\n  \"Small\" : 1")
        val big = element(s, "node:Big")
        val small = element(s, "node:Small")
        val row = small.labelBounds ?: fail("no legend row")
        val cx = row.x + row.width / 2.0
        val cy = row.y + row.height / 2.0
        assertTrue(HitTest.distance(big.hitShape, cx, cy) < 0.0, "the row is over Big's slice")
        assertEquals("node:Small", s.hitTest(cx, cy, 0.0))
        assertEquals("node:Small", s.hitTest(cx, cy, 12.0))
        // Inside Big's slice, just below the last row: the slice it is inside beats the row it is near.
        assertEquals("node:Big", s.hitTest(cx, row.y + row.height + 2.0, 4.0))
        // Big's own row.
        val bigRow = big.labelBounds ?: fail("no legend row")
        assertEquals("node:Big", s.hitTest(bigRow.x + 1.0, bigRow.y + bigRow.height / 2.0, 0.0))
    }

    @Test
    fun theNearestOfASliceAndALegendRowWins() {
        // The legend at the right: a point outside both, nearer the row than the pie.
        val s = scene("pie\n  \"A\" : 1\n  \"B\" : 1")
        val b = element(s, "node:B")
        val row = b.labelBounds ?: fail("no legend row")
        val y = row.y + row.height / 2.0
        val x = row.x - 3.0
        val toSlice = HitTest.distance(element(s, "node:A").hitShape, x, y)
        assertTrue(toSlice > 3.0, "outside A's slice by more than 3: $toSlice")
        assertEquals("node:B", s.hitTest(x, y, toSlice + 1.0))
    }

    @Test
    fun aPointOnABoxSideIsOnIt() {
        // A C4 relationship's label starts at its vertical line, x 674; measured from the box's centre
        // (674 + 21.6 − 674 − 21.6) its left side was 2e-14 away, so a tap there missed the label for the
        // line under it of another relationship.
        val label = Box(674.0, 886.7396627565982, 43.2, 15.0)
        assertEquals(0.0, HitTest.distance(HitShape.RoundedRect(label, 0.0), 674.0, 900.4896627565984))
        assertEquals(0.0, HitTest.distance(HitShape.RoundedRect(label, 0.0), label.x + label.width, 890.0))
        assertEquals(0.0, HitTest.distance(HitShape.RoundedRect(label, 0.0), 690.0, label.y + label.height))
        assertEquals(0.0, HitTest.distance(HitShape.RoundedRect(label, 4.0), 674.0, 894.0))
        assertEquals(-2.5, HitTest.distance(HitShape.RoundedRect(Box(0.0, 0.0, 10.0, 5.0), 0.0), 5.0, 2.5))
        // The invariant tests' C4 source (#205 at offset 34): rel:3 and rel:4 run up one line from e4; a tap on
        // that line at rel:4's label is rel:4's (a label before a line).
        val s = scene(
            "C4Context\n  title epsilon\n  Enterprise_Boundary(b0, \"Login epsilon lambda\") {\n" +
                "  Component(e0, \"lambda delta Login eta Login Queue iota alpha Order\", \"Payment Shipping a long-word\")\n  }\n" +
                "  System(e1, \"kappa Payment\", \"theta Customer\")\n  Boundary(b1, \"Payment beta zeta\") {\n  SystemDb(e2, \"Order\")\n" +
                "  SystemDb(e3, \"kappa Customer\")\n  ContainerDb(e4, \"Queue alpha x\")\n  SystemDb(e5, \"a long-word kappa\")\n  }\n" +
                "  Rel_R(e1, e1, \"gamma Payment x\")\n  Rel_U(e1, e0, \"beta alpha\")\n" +
                "  Rel(e3, e0, \"kappa beta gamma Order delta lambda delta a long-word alpha\")\n" +
                "  Rel_D(e4, e2, \"lambda Login\")\n  Rel_U(e4, e3, \"lambda\")\n",
        )
        val rel = element(s, "rel:4").labelBounds ?: fail("no label")
        assertEquals(674.0, rel.x)
        assertEquals("rel:4", s.hitTest(rel.x, 900.4896627565984, 0.0))
    }

    private companion object {
        /** One shape data name per shape (the ellipse has none: it is written `(- -)`). */
        val SHAPE_NAMES = listOf(
            "rect", "rounded", "stadium", "diamond", "circle", "subroutine", "cylinder", "doublecircle", "odd", "hexagon",
            "lean-right", "lean-left", "trapezoid", "inv-trapezoid", "ellipse", "datastore", "folder", "bucket", "console",
            "browser", "person", "bang", "cloud", "text", "card", "lin-rect", "sm-circ", "fr-circ", "fork", "hourglass",
            "brace", "brace-r", "braces", "bolt", "doc", "delay", "h-cyl", "lin-cyl", "curv-trap", "div-rect", "tri",
            "win-pane", "f-circ", "notch-pent", "flip-tri", "sl-rect", "docs", "st-rect", "bow-rect", "cross-circ",
            "tag-doc", "tag-rect", "flag", "lin-doc", "state", "choice", "note", "composite", "anchor", "icon",
        )
    }
}
