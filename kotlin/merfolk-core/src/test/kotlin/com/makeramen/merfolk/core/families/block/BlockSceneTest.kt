package com.makeramen.merfolk.core

import kotlin.math.abs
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

    @Test
    fun aReflowedRowHoldsItsBlocksAsDrawn() {
        // A label is drawn wrapped at its shape's width in its cell, onto more lines where the cell is
        // narrower than the label; its row grows to the block as drawn. The parallelogram spanning six
        // columns of a one-column group measured 18 points into the row below from its label on one
        // line; the cylinder wrapped a hair under its label's width measured a line short. And each block
        // keeps to its cell across: the cylinder whose id another took drew 200 points wide in a cell of
        // 120, over its neighbours; the double circle drew 56 points wider than its cell and the
        // parallelogram beside it, stretched to its row, 152 wider than its own; the right block arrow
        // sits 8.4 points right of its centre. A space's row, counted where the blocks are placed but not
        // where their group was sized, put the block after it below its group. A group holding a block
        // spanning seven columns, in a one-column group, grew by the gaps after its parent's column was set
        // and stuck out of it by 24 points; a group holding only spaces drew its label 9.5 points past its
        // cell, into its parent's padding. Blocks in a row share its centre: no two in a row overlap, no
        // block reaches into another row, and every block and group lies inside the padding of the group
        // it is in.
        val sources = listOf(
            "block-beta\n  columns 6\n  block:orders:2\n    columns 1\n" +
                "    events[/\"Every order event waits in this queue for payments\"/]:6\n    payments>\"Payments service\"]:5\n" +
                "    audit((\"Order audits\"))\n    archive((\"Archived orders older than a year, kept for audits\")):6\n  end\n",
            "block-beta\ncolumns 3\nb0{{\"orders orders\"}} b1[(\"inventory queue payments cache\")] b2{\"orders queue\"} b3{\"authentication x queue\"}\n",
            "block-beta\ncolumns 6\na[\"alpha alpha\"] b[(\"a tall cylinder here\")] c[\"gamma gamma\"] d[\"delta delta\"]" +
                " e[\"epsilon eps\"] f[\"zeta zeta\"]\nclass a, b foo\n",
            "block-beta\ncolumns 6\na[\"alpha alpha\"] b[(\"authenticationservice\")] c[\"gamma gamma\"] d[\"delta delta\"]" +
                " e[\"epsilon eps\"] f[\"zeta zeta\"]\nclass a, b foo\n",
            "block-beta\n  columns 3\n  a[\"Square\"] b(\"Round\") c((\"Circle\"))\n  d{\"Diamond\"} e{{\"Hexagon\"}} f([\"Stadium\"])\n" +
                "  g[[\"Subroutine\"]] h[(\"Cylinder\")] i(((\"Double\")))\n  j[/\"Lean right\"/] k[\\\"Lean left\"\\] l[/\"Trapezoid\"\\]\n" +
                "  m[\\\"Inverted\"/] n>\"Odd\"] o<[\"Arrow\"]>(right)\n",
            "block-beta\ncolumns auto\nb0[/\"Customer\"\\]\nspace\nb1<[\"the x Customer\"]>(right)\nb2\n",
            "block-beta\ncolumns 4\na[\"alpha alpha\"] b[\"beta beta\"] c[\"gamma gamma\"] d[\"delta delta\"]\nblock:g\n  space\n" +
                "  e[\"epsilon\"]\nend\nf[\"the zeta zeta zeta zeta\"]\nclass f, e foo\n",
            "block-beta\nblock:g6\ncolumns 1\nA{{\"1\"}} B[/\"iiii\"/] block:g9\nC[\"gateway inventoryservice a\"]:7\nend\nend\n",
            "block-beta\nb3[\"日本語のラベル inventoryreconciliationservice\"]:4 block:g4\nblock:4[\"Users\"]\nspace:3\nend\nend\n",
        )
        for (source in sources) {
            for (width in listOf(320.0, 358.0)) {
                val s = scene(source, width)
                assertEquals(listOf(Adaptations.REFLOW_COLUMNS), s.report.adaptations, "$width $source")
                val blocks = s.elements.filter { it.kind == ElementKind.NODE }
                for (p in blocks.indices) {
                    for (q in p + 1 until blocks.size) {
                        val a = blocks[p].bounds
                        val b = blocks[q].bounds
                        if (abs(centre(a).y - centre(b).y) < 1e-6) {
                            val beside = a.x + a.width <= b.x || b.x + b.width <= a.x
                            assertTrue(beside, "$width: ${blocks[p].id} $a overlaps ${blocks[q].id} $b in its row in $source")
                            continue
                        }
                        val apart = a.y + a.height <= b.y || b.y + b.height <= a.y
                        assertTrue(apart, "$width: ${blocks[p].id} $a reaches into the row of ${blocks[q].id} $b in $source")
                    }
                }
                // Inside the group's padding, within the wrapping code's point of slack.
                val model = assertNotNull(Merfolk().parse(source).model) as BlockModel
                val byId = s.elements.associateBy { it.id }
                val inset = BlockScene.PADDING - LabelWrap.SLACK
                for (group in model.nodes) {
                    val outer = byId[group.elementId]?.bounds ?: continue
                    for (k in group.children) {
                        val inner = byId[model.nodes[k].elementId]?.bounds ?: continue
                        val inside = inner.x >= outer.x + inset && inner.y >= outer.y + inset &&
                            inner.x + inner.width <= outer.x + outer.width - inset && inner.y + inner.height <= outer.y + outer.height - inset
                        assertTrue(inside, "$width: ${model.nodes[k].elementId} $inner is not inside its group ${group.elementId} $outer in $source")
                    }
                }
            }
        }
    }

    @Test
    fun aReflowedEmptyGroupWidensForItsLabel() {
        // A group with nothing in it (lenient mode, or a stream before its first block) has no grid to be
        // as wide as: reflowed, its label's long word drew 252 points wide in a cell of 154, over the
        // block beside it. It widens for its label as a block does.
        val source = "block-beta\nB0[\\\"zeta queue API\"\\]\nblock:g1[\"inventoryreconciliationservice gateway\"]:3\nend\n"
        for (width in listOf(320.0, 358.0, 390.0)) {
            val s = scene(source, width)
            assertEquals(listOf(Adaptations.REFLOW_COLUMNS), s.report.adaptations, "$width")
            val a = s.elements.first { it.id == "block:B0" }.bounds
            val b = s.elements.first { it.id == "block:g1" }.bounds
            val apart = a.x + a.width <= b.x || b.x + b.width <= a.x || a.y + a.height <= b.y || b.y + b.height <= a.y
            assertTrue(apart, "$width: block:B0 $a overlaps block:g1 $b")
        }
    }

    @Test
    fun aCircleIsHitAsTheCircleItsLinksEndOn() {
        // A circle sized by a long label: its link ends on the circle (Mermaid's intersect-circle), and the
        // hit shape is that circle, not its outline polygon, whose chords lie 1.1 inside it here.
        val s = scene("block-beta\n  columns 1\n  b7((\"a long-word Order iota kappa epsilon Cache a long-word epsilon\"))\n  g[\"delta Payment\"]\n  b7 ==> g\n", null)
        val circle = s.elements.first { it.id == "block:b7" }
        val hit = circle.hitShape as HitShape.Ellipse
        assertEquals(hit.radiusX, hit.radiusY)
        assertEquals(centre(circle.bounds).x, hit.centerX, 1e-9)
        val points = (s.elements.first { it.kind == ElementKind.EDGE }.hitShape as HitShape.Polyline).points
        val dx = points[0].x - hit.centerX
        val dy = points[0].y - hit.centerY
        assertEquals(hit.radiusX, kotlin.math.sqrt(dx * dx + dy * dy), 1e-9)
        assertEquals(0.0, HitTest.distance(hit, points[0].x, points[0].y), 1e-9)
    }

    @Test
    fun aReflowedSelfLinkKeepsItsLabelOnItsBlock() {
        // Reflowed, a link from a block to itself put its label halfway between its two cuts, on the
        // outline: across the block's right side, past the grid, 33.6 points of canvas for nothing.
        val source = "block-beta\n  space\n  b1\n  b2(\"iota\"):2\n  b3[\"Cache\"]\n  b4((\"Payment Customer beta alpha eta delta\"))\n  b5\n" +
            "  b3 -- \"Shipping\" --> b3\n"
        for (width in listOf(240.0, 320.0)) {
            val s = scene(source, width)
            assertEquals(listOf(Adaptations.REFLOW_COLUMNS), s.report.adaptations, "$width")
            val block = s.elements.first { it.id == "block:b3" }.bounds
            val label = assertNotNull(s.elements.first { it.kind == ElementKind.EDGE }.labelBounds)
            assertEquals(centre(block).x, centre(label).x, 1e-9, "$width")
            assertEquals(centre(block).y, centre(label).y, 1e-9, "$width")
            var right = 0.0
            for (e in s.elements) if (e.kind != ElementKind.EDGE && e.bounds.x + e.bounds.width > right) right = e.bounds.x + e.bounds.width
            assertEquals(right + 5.0, s.width, 1e-9, "$width: the canvas is the blocks and its margin")
        }
    }

    @Test
    fun aReflowedLinkToABlockAClassListTookRunsToTheBlockDrawn() {
        // `class b0, b0 foo` gives b0 a new database block, which no grid places. As authored the links to
        // b0 run to the grid's origin, as Mermaid draws them; reflowed they run to the block drawn as b0,
        // and the self-link's marker no longer widens the canvas by a padding at the left.
        val source = "block-beta\n  columns 3\n  b0[\"x Order\"] b1[\"mu Queue Customer\"]\n  b1 --> b0\n  b0 --> b0\n" +
            "  classDef foo fill:#f96\n  class b0, b0 foo\n"
        val authored = scene(source, null)
        val loop = authored.elements.first { it.id == "edge:1-b0-b0" }.bounds
        assertEquals(authored.elements.first { it.id == "block:b0" }.bounds.x, loop.x + loop.width, 1e-9, "as authored, left of b0")
        val s = scene(source, 240.0)
        assertEquals(listOf(Adaptations.REFLOW_COLUMNS), s.report.adaptations)
        val b0 = s.elements.first { it.id == "block:b0" }.bounds
        assertEquals(5.0, b0.x, 1e-9)
        for (id in listOf("edge:1-b1-b0", "edge:1-b0-b0")) {
            val points = (s.elements.first { it.id == id }.hitShape as HitShape.Polyline).points
            val tip = points[points.size - 1]
            val inside = tip.x >= b0.x - 4.5 && tip.x <= b0.x + b0.width + 4.5 && tip.y >= b0.y - 4.5 && tip.y <= b0.y + b0.height + 4.5
            assertTrue(inside, "$id ends at $tip, away from block:b0 $b0")
        }
    }
}
