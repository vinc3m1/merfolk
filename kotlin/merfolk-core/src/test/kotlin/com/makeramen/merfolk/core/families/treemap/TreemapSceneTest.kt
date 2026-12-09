package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The treemap's layout and scene, where a fixture alone would not say what is wrong. Same cases, in
// the same order, as swift/Tests/MerfolkCoreTests/Families/Treemap/TreemapSceneTests.swift.
class TreemapSceneTest {
    private fun model(source: String): TreemapModel = assertNotNull(Merfolk().parse(source).model as? TreemapModel)

    private fun scene(source: String, width: Double = Double.POSITIVE_INFINITY, policy: LayoutPolicy = LayoutPolicy.ADAPTIVE): Scene =
        assertNotNull(Merfolk().scene(model(source), TestTextMeasurer(), viewport = Viewport(WidthClass.of(width)), policy = policy).scene)

    private fun rect(scene: Scene, id: String): DrawOp.Rect? {
        for (op in scene.ops) {
            if (op is DrawOp.Group && op.elementId == id) return op.ops.filterIsInstance<DrawOp.Rect>().firstOrNull()
        }
        return null
    }

    @Test
    fun d3sSquarifiedTiles() {
        // Mermaid's documentation example, as Mermaid 12.2.0 lays it out (the mermaid-treemap corpus
        // holds the same numbers): sections sorted by value, largest first.
        val m = model("treemap\n\"Section 1\"\n    \"Leaf 1.1\": 12\n    \"Section 1.2\"\n      \"Leaf 1.2.1\": 12\n\"Section 2\"\n    \"Leaf 2.1\": 20\n    \"Leaf 2.2\": 25\n")
        val l = TreemapLayout(m, 1000.0, 400.0, 10.0)
        // Section 2 (index 5 + 1) first, at the left.
        assertEquals(listOf(5, 1), l.children[0]?.toList())
        assertEquals(listOf(10.0, 35.0, 646.0, 390.0), listOf(l.x0[5], l.y0[5], l.x1[5], l.y1[5]))
        assertEquals(listOf(656.0, 35.0, 990.0, 390.0), listOf(l.x0[1], l.y0[1], l.x1[1], l.y1[1]))
        assertEquals(69.0, l.value[0])
    }

    @Test
    fun colourSlotsAreMermaidsOrdinalScales() {
        // The root's empty name takes the first slot (transparent), so the sections take cScale0 on;
        // the fourteenth name is transparent again; a leaf takes its section's slot.
        val source = buildString {
            append("treemap\n")
            for (k in 0 until 14) append("\"S$k\"\n  \"l$k\": ${100 - k}\n")
        }
        val s = scene(source, policy = LayoutPolicy.AS_AUTHORED)
        assertEquals(ColorRef.Token("treemapSectionFill0"), rect(s, "section:0")?.fill)
        assertEquals(ColorRef.Token("treemapSectionFill11"), rect(s, "section:22")?.fill)
        assertNull(rect(s, "section:24")?.fill)
        assertEquals(ColorRef.Token("treemapLeafFill0"), rect(s, "leaf:1")?.fill)
        assertNull(rect(s, "leaf:25")?.fill)
        // A leaf at the top is in the root: transparent.
        assertNull(rect(scene("treemap\n\"a\": 1\n\"b\": 2\n"), "leaf:0")?.fill)
    }

    @Test
    fun valueTexts() {
        // Sums in the headers, values under the names, and no text for 0.
        val s = scene("treemap\n\"S\"\n  \"big\": 1234.5\n  \"zero\": 0\n", policy = LayoutPolicy.AS_AUTHORED)
        val texts = s.ops.flatMap { op -> (op as? DrawOp.Group)?.ops?.filterIsInstance<DrawOp.Text>()?.map { it.text } ?: emptyList() }
        assertTrue("1,234.5" in texts, texts.toString())
        assertEquals(listOf("S, 1,234.5", "big, 1,234.5", "zero"), s.elements.map { it.accessibilityLabel })
        // A value past the largest double is Infinity, as d3-format writes it.
        val inf = scene("treemap\n\"x\": " + "9".repeat(400) + "\n", policy = LayoutPolicy.AS_AUTHORED)
        assertEquals("x, Infinity", inf.elements[0].accessibilityLabel)
    }

    @Test
    fun phoneFitKeepsTheArea() {
        val source = "treemap\n\"A\"\n  \"a1\": 40\n  \"a2\": 30\n\"B\"\n  \"b1\": 20\n  \"b2\": 10\n"
        val authored = scene(source, 358.0, LayoutPolicy.AS_AUTHORED)
        val fitted = scene(source, 358.0)
        assertEquals(emptyList(), authored.report.adaptations)
        assertEquals(listOf(Adaptations.FIT_CHART), fitted.report.adaptations)
        assertTrue(fitted.report.fits)
        assertTrue(fitted.width <= Viewport(WidthClass.of(358.0)).budget(12.0), "${fitted.width}")
        assertTrue(fitted.height > authored.height)
        // The estimate is the scene's size (no title: the tiles alone).
        for ((w, p) in listOf(358.0 to LayoutPolicy.ADAPTIVE, 358.0 to LayoutPolicy.AS_AUTHORED, Double.POSITIVE_INFINITY to LayoutPolicy.ADAPTIVE)) {
            val s = scene(source, w, p)
            val e = EstimatedSize.of(model(source), Viewport(WidthClass.of(w)), p)
            assertEquals(s.width, e.width, "$w $p")
            assertEquals(s.height, e.height, "$w $p")
        }
        // Small enough as authored: kept.
        val small = scene("---\nconfig:\n  treemap:\n    nodeWidth: 30\n---\ntreemap\n\"a\": 1\n\"b\": 2\n", 358.0)
        assertEquals(emptyList(), small.report.adaptations)
    }

    @Test
    fun tilesOfNoAreaStayInsideTheirSections() {
        // d3 puts the children of a section of no area where its paddings leave them, past it; their
        // elements are kept inside it.
        val s = scene("treemap\n\"Big\": 100\n\"Z\"\n  \"Y\"\n    \"x\": 0\n", policy = LayoutPolicy.AS_AUTHORED)
        val byId = s.elements.associateBy { it.id }
        val outer = assertNotNull(byId["section:1"]).bounds
        for (id in listOf("section:2", "leaf:3")) {
            val b = assertNotNull(byId[id]).bounds
            assertTrue(b.x >= outer.x && b.y >= outer.y && b.x + b.width <= outer.x + outer.width && b.y + b.height <= outer.y + outer.height, "$id $b in $outer")
        }
        // Nothing of them is drawn.
        assertNull(rect(s, "leaf:3"))
        // Element kinds follow the model, so a section stays one while its items stream in.
        assertEquals(ElementKind.CLUSTER, scene("treemap\n\"Empty\"\n").elements[0].kind)
    }
}
