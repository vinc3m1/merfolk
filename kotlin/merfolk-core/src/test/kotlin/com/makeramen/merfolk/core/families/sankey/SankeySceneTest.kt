package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The Sankey diagram scene, where a fixture alone would not say what is wrong. Same cases, in the
// same order, as swift/Tests/MerfolkCoreTests/Families/Sankey/SankeySceneTests.swift.
class SankeySceneTest {
    private fun result(source: String, width: Double): SceneResult {
        val model = assertNotNull(Merfolk().parse(source).model)
        return Merfolk().scene(model, TestTextMeasurer(), viewport = Viewport(WidthClass.of(width)), policy = LayoutPolicy.ADAPTIVE)
    }

    private fun scene(source: String, width: Double): Scene = assertNotNull(result(source, width).scene)

    private fun texts(ops: List<DrawOp>, out: MutableList<Pair<String, Box>>) {
        for (op in ops) {
            when (op) {
                is DrawOp.Group -> texts(op.ops, out)
                is DrawOp.Text -> out.add(op.text to op.box)
                else -> {}
            }
        }
    }

    private val energy = "sankey-beta\n" +
        "Agricultural 'waste',Bio-conversion,124.729\nBio-conversion,Liquid,0.597\nBio-conversion,Losses,26.862\n" +
        "Bio-conversion,Solid,280.322\nBio-conversion,Gas,81.144\nBiofuel imports,Liquid,35\nBiomass imports,Solid,35\n" +
        "Coal imports,Coal,11.606\nCoal reserves,Coal,63.965\nCoal,Solid,75.571\nDistrict heating,Industry,10.639\n" +
        "District heating,Heating and cooling - commercial,22.505\nDistrict heating,Heating and cooling - homes,46.184\n" +
        "Electricity grid,Over generation / exports,104.453\nElectricity grid,Heating and cooling - homes,113.726\n" +
        "Electricity grid,H2 conversion,27.14\nGas,Electricity grid,40\n"

    private val budget = "sankey\nSalary,Budget,4000\nFreelance,Budget,1200\nBudget,Housing,1500\nBudget,Food,600\n" +
        "Budget,Transport,300\nBudget,Savings,1800\nBudget,Fun and games,1000\n"

    @Test
    fun fittedLabelsStayApartAndOnTheCanvas() {
        for (width in listOf(320.0, 360.0, 400.0)) {
            val s = scene(budget, width)
            assertEquals(listOf(Adaptations.FIT_CHART), s.report.adaptations, "$width")
            assertTrue(s.width <= width + 1e-9, "$width: ${s.width} wide")
            val boxes = ArrayList<Pair<String, Box>>()
            texts(s.ops, boxes)
            val e = 1e-9
            for ((text, b) in boxes) {
                assertTrue(b.x >= -e && b.y >= -e && b.x + b.width <= s.width + e && b.y + b.height <= s.height + e, "$width: '$text' $b off the canvas")
            }
            for (i in boxes.indices) {
                for (j in i + 1 until boxes.size) {
                    val (ta, a) = boxes[i]
                    val (tb, b) = boxes[j]
                    val apart = a.x + a.width <= b.x + e || b.x + b.width <= a.x + e || a.y + a.height <= b.y + e || b.y + b.height <= a.y + e
                    assertTrue(apart, "$width: '$ta' $a crosses '$tb' $b")
                }
            }
        }
    }

    @Test
    fun tooManyColumnsStayAsAuthored() {
        // Eight columns leave each label less than 40 points at 320: Mermaid's 600, for the view to pan.
        val chain = "sankey\n" + (0 until 7).joinToString("\n") { "Stage $it,Stage ${it + 1},${10 - it}" } + "\n"
        val s = scene(chain, 320.0)
        assertEquals(emptyList(), s.report.adaptations)
        assertTrue(!s.report.fits)
        assertEquals(1, s.report.measureRounds)
        assertTrue(s.width >= 600.0)
        // Five columns leave 43 points, and `Bio-conversion` is wider: measured again, kept as authored.
        val e = scene(energy, 320.0)
        assertEquals(emptyList(), e.report.adaptations)
        assertEquals(2, e.report.measureRounds)
    }

    @Test
    fun aLabelPicksItsNodeAndALinkItsLink() {
        val s = scene("sankey\nA,B,10\nA,C,5\n", 1000.0)
        val b = s.elements.first { it.id == "node:B" }
        val label = assertNotNull(b.labelBounds)
        assertEquals("node:B", s.hitTest(label.x + label.width / 2.0, label.y + label.height / 2.0, 0.0))
        val link = s.elements.first { it.id == "link:0" }
        val shape = link.hitShape as HitShape.Polyline
        val mid = shape.points[shape.points.size / 2]
        assertEquals("link:0", s.hitTest(mid.x, mid.y, 0.0))
        // Reading order: A, its links (to B above C), then B and C.
        assertEquals(listOf("node:A", "link:0", "link:1", "node:B", "node:C"), s.accessibilityOrder().map { it.id })
        assertEquals("A, 15", s.elements.first { it.id == "node:A" }.accessibilityLabel)
        assertEquals("A to C, 5", s.elements.first { it.id == "link:1" }.accessibilityLabel)
    }

    @Test
    fun aLinkThatClosesALoopIsLeftOut() {
        val r = result("sankey\nA,B,10\nB,C,5\nC,A,2\nC,C,1\n", 1000.0)
        val s = assertNotNull(r.scene)
        assertEquals(listOf("node:A", "node:B", "node:C", "link:0", "link:1"), s.elements.map { it.id })
        assertEquals(listOf("MF2681", "MF2681"), r.diagnostics.map { it.code.code })
        assertEquals("The link from 'C' to 'A' closes a loop, which Mermaid's layout (d3-sankey) cannot draw; merfolk leaves it out", r.diagnostics[0].message)
        assertEquals("The link from 'C' to itself closes a loop, which Mermaid's layout (d3-sankey) cannot draw; merfolk leaves it out", r.diagnostics[1].message)
    }

    @Test
    fun linksAreGradientsUnlessTheSourceSaysOtherwise() {
        fun strokes(source: String): List<Stroke> {
            val out = ArrayList<Stroke>()
            for (op in scene(source, 1000.0).ops) {
                if (op is DrawOp.Group && op.elementId.startsWith("link:")) out.add(assertNotNull((op.ops[0] as DrawOp.Path).stroke))
            }
            return out
        }
        val gradient = strokes("sankey\nA,B,10\n").single()
        val g = assertNotNull(gradient.gradient)
        assertEquals(ColorRef.Token("sankeyLink[0]"), g.from)
        assertEquals(ColorRef.Token("sankeyLink[1]"), g.to)
        val target = strokes("---\nconfig:\n  sankey:\n    linkColor: target\n---\nsankey\nA,B,10\n").single()
        assertNull(target.gradient)
        assertEquals(ColorRef.Token("sankeyLink[1]"), target.color)
        val custom = strokes("---\nconfig:\n  sankey:\n    linkColor: '#ff0000'\n    nodeColors:\n      B: '#00ff00'\n---\nsankey\nA,B,10\n").single()
        assertEquals(ColorRef.Literal(Rgba(0xff, 0, 0, 128)), custom.color)
    }

    @Test
    fun colourTextIsDrawnAsABrowserDrawsIt() {
        fun ops(source: String): Pair<List<DrawOp.Rect>, List<Stroke>> {
            val rects = ArrayList<DrawOp.Rect>()
            val strokes = ArrayList<Stroke>()
            for (op in scene(source, 1000.0).ops) {
                if (op !is DrawOp.Group) continue
                val inner = op.ops[0]
                if (op.elementId.startsWith("node:") && inner is DrawOp.Rect) rects.add(inner)
                if (op.elementId.startsWith("link:")) strokes.add(assertNotNull((inner as DrawOp.Path).stroke))
            }
            return rects to strokes
        }
        // CSS names khroma's table lacks are colours a browser paints.
        val (named, tomato) = ops("---\nconfig:\n  sankey:\n    linkColor: tomato\n    nodeColors:\n      A: steelblue\n---\nsankey\nA,B,10\n")
        assertEquals(ColorRef.Literal(Rgba(70, 130, 180, 0xff)), named[0].fill)
        assertEquals(ColorRef.Literal(Rgba(255, 99, 71, 128)), tomato.single().color)
        // Text that is not a colour: the node in the text colour and taking no slot, a gradient stop black.
        val (rects, strokes) = ops("---\nconfig:\n  sankey:\n    nodeColors:\n      A: nope\n---\nsankey\nA,B,10\n")
        assertEquals(listOf<ColorRef?>(ColorRef.Token("textColor"), ColorRef.Token("sankeyNode0")), rects.map { it.fill })
        val g = assertNotNull(strokes.single().gradient)
        assertEquals(ColorRef.Literal(Rgba(0, 0, 0, 128)), g.from)
        assertEquals(ColorRef.Token("sankeyLink[0]"), g.to)
        // A stroke SVG cannot paint is none.
        val (_, none) = ops("---\nconfig:\n  sankey:\n    linkColor: nope\n---\nsankey\nA,B,10\n")
        assertEquals(ColorRef.Literal(Rgba(0, 0, 0, 0)), none.single().color)
    }

    @Test
    fun theRelaxationIsChargedAndAWorkBudgetStopsIt() {
        // A star: d3 re-sorts the hub's 500 links after each leaf moves, work the links alone do not count.
        val source = StringBuilder("sankey\n")
        for (i in 0 until 500) source.append("Hub,T").append(i).append(',').append(i % 7 + 1).append('\n')
        val model = assertNotNull(Merfolk().parse(source.toString()).model)
        val whole = Control()
        assertNotNull(Merfolk().scene(model, TestTextMeasurer(), control = whole).scene)
        assertEquals(WHOLE_STAR_UNITS, whole.workUsed)
        val cut = Control(workBudget = 100_000)
        assertNull(Merfolk().scene(model, TestTextMeasurer(), control = cut).scene)
        assertEquals(StopReason.WORK_BUDGET, cut.stopReason)
    }

    @Test
    fun valuesThatAreNotNumbersStillDraw() {
        // Every value 0, NaN or infinite: d3's arithmetic gives no numbers; merfolk lays them out as 0.
        for (source in listOf("sankey\nA,B,0\n", "sankey\nA,B,abc\nB,C,1e400\n")) {
            val s = scene(source, 1000.0)
            assertTrue(s.width.isFinite() && s.height.isFinite() && s.width > 0.0, source)
            assertTrue(s.elements.isNotEmpty(), source)
        }
    }

    @Test
    fun aLayoutHasNoColumnsUntilItRuns() {
        // Read before `run`, the columns are none in both languages (not an exception in one).
        val layout = SankeyLayout(2, intArrayOf(0), intArrayOf(1), doubleArrayOf(1.0), SankeyAlignment.JUSTIFY, 10.0, 10.0, 0.0, 0.0, 100.0, 100.0)
        assertEquals(0, layout.columns.size)
        assertTrue(layout.run())
        assertEquals(listOf(listOf(0), listOf(1)), layout.columns.map { it.toList() })
    }

    private companion object {
        /** The star's units, the same in Swift. */
        const val WHOLE_STAR_UNITS = 1_519_031L
    }
}
