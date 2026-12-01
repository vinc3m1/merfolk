package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The block diagram scene, where a fixture alone would not say what is wrong. Same cases, in the
// same order, as swift/Tests/MerfolkCoreTests/Families/Block/BlockSceneTests.swift.
class BlockSceneTest {
    private fun scene(source: String, width: Double?): Scene {
        val model = assertNotNull(Merfolk().parse(source).model)
        val viewport = if (width == null) Viewport.UNBOUNDED else Viewport(WidthClass.of(width))
        return assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = viewport, policy = LayoutPolicy.ADAPTIVE).scene)
    }

    private fun centre(b: Box): Point = Point(b.x + b.width / 2.0, b.y + b.height / 2.0)

    /**
     * Every link's last piece runs towards its target, from outside the target's box: the arrowhead
     * points into the block it ends at, never back out of it.
     */
    private fun assertLinksPointIn(source: String, s: Scene, label: String) {
        val model = assertNotNull(Merfolk().parse(source).model) as BlockModel
        val byId = s.elements.associateBy { it.id }
        var links = 0
        for (link in model.edges) {
            val e = assertNotNull(byId[link.elementId], "$label: ${link.elementId}")
            val from = assertNotNull(byId["block:" + link.start], "$label: ${e.id}").bounds
            val to = assertNotNull(byId["block:" + link.end], "$label: ${e.id}").bounds
            val points = (e.hitShape as HitShape.Polyline).points
            val tip = points[points.size - 1]
            val before = points[points.size - 2]
            val a = centre(from)
            val b = centre(to)
            val dot = (tip.x - before.x) * (b.x - a.x) + (tip.y - before.y) * (b.y - a.y)
            assertTrue(dot > 0.0, "$label: ${e.id} ends from $before to $tip, away from its target")
            val inside = before.x > to.x + 0.5 && before.x < to.x + to.width - 0.5 && before.y > to.y + 0.5 && before.y < to.y + to.height - 0.5
            assertTrue(!inside, "$label: ${e.id}'s last piece starts at $before, inside its target $to")
            links++
        }
        assertTrue(links > 0, label)
    }

    @Test
    fun reflowedLinksPointIntoTheirTargets() {
        // A short stadium reflowed right above a taller hexagon: the point halfway between their
        // centres is inside the hexagon, where Mermaid's cut would turn the arrowhead back.
        val source = "block-beta\n  columns 3\n  Frontend[\"Web app\"]:2 Mobile([\"Mobile app\"])\n  space:3\n" +
            "  block:services:3\n    columns 3\n    Gateway{{\"API gateway\"}} Auth[\"Auth\"] Billing[\"Billing\"]\n  end\n" +
            "  Users[(\"Users\")] Orders[(\"Orders\")] Invoices[(\"Invoices\")]\n" +
            "  Frontend --> Gateway\n  Mobile --> Gateway\n  Gateway --> Auth\n  Billing --> Invoices\n"
        for (width in listOf(240.0, 320.0, 390.0)) {
            val s = scene(source, width)
            assertEquals(listOf(Adaptations.REFLOW_COLUMNS), s.report.adaptations, "$width")
            assertLinksPointIn(source, s, "$width")
        }
    }

    @Test
    fun aWhiteSpaceLabelTakesNoRoom() {
        // Mermaid's HTML label collapses `<p> </p>` to 0 × 0: its arrow down is the polygon
        // `12,0 0,-4 8,-4 8,-12 16,-12 16,-4 24,-4`, 24 by 12, with no text drawn.
        val s = scene("block-beta\n  a<[\" \"]>(down)\n  b[\" \"] -- \" \" --> c\n", null)
        val a = s.elements.first { it.id == "block:a" }.bounds
        assertEquals(24.0, a.width, 1e-9)
        assertEquals(12.0, a.height, 1e-9)
        val texts = ArrayList<String>()
        fun walk(ops: List<DrawOp>) {
            for (op in ops) {
                if (op is DrawOp.Group) walk(op.ops)
                if (op is DrawOp.Text) texts.add(op.text)
            }
        }
        walk(s.ops)
        assertEquals(listOf("c"), texts)
        assertEquals(null, s.elements.first { it.kind == ElementKind.EDGE }.labelBounds)
    }

    @Test
    fun aReflowedRowGrowsForABlockWhoseIdAnotherTook() {
        // `class a, b foo` (with the space) puts a new `b` in the database, so the drawn cylinder `b` is
        // another block than the one its id maps to. Reflowed, it draws taller than its cell, and its
        // own row grows: no block overlaps another.
        val s = scene(
            "block-beta\ncolumns 6\na[\"alpha alpha\"] b[(\"a tall cylinder here\")] c[\"gamma gamma\"] d[\"delta delta\"]" +
                " e[\"epsilon eps\"] f[\"zeta zeta\"]\nclass a, b foo\n",
            358.0,
        )
        assertEquals(listOf(Adaptations.REFLOW_COLUMNS), s.report.adaptations)
        val blocks = s.elements.filter { it.kind == ElementKind.NODE }
        assertEquals(6, blocks.size)
        for (p in blocks.indices) {
            for (q in p + 1 until blocks.size) {
                val a = blocks[p].bounds
                val b = blocks[q].bounds
                val apart = a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y
                assertTrue(apart, "${blocks[p].id} $a overlaps ${blocks[q].id} $b")
            }
        }
    }
}
