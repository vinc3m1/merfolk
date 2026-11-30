package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

// The geometry values a view gives back, from the core alone: bounds, an element's box, a tap event,
// the state's diagram and the viewport values. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/MermaidBoundsTests.swift.
class MermaidBoundsTest {
    private fun diagram(source: String): MermaidDiagram {
        val model = Merfolk().parse(source, ParseMode.LENIENT).model ?: fail("no model")
        val scene = Merfolk().scene(model, TestTextMeasurer()).scene ?: fail("no scene")
        return MermaidDiagram(scene, emptyList(), type = model.diagramType)
    }

    @Test
    fun boundsHaveARightAndABottomAndCompareByValue() {
        val b = MermaidBounds(10.0, 20.0, 30.0, 40.0)
        assertEquals(40.0, b.right)
        assertEquals(60.0, b.bottom)
        assertEquals(MermaidBounds(10.0, 20.0, 30.0, 40.0), b)
        assertEquals(MermaidBounds(10.0, 20.0, 30.0, 40.0).hashCode(), b.hashCode())
        assertNotEquals(MermaidBounds(10.0, 20.0, 30.0, 41.0), b)
        assertEquals("MermaidBounds(10.0, 20.0, 30.0 x 40.0)", b.toString())
        val empty = MermaidBounds(5.0, 5.0, 0.0, 0.0)
        assertEquals(5.0, empty.right)
        assertEquals(5.0, empty.bottom)
    }

    @Test
    fun anElementsBoundsAreItsSceneBox() {
        val d = diagram("flowchart TD\n  A -->|label| B")
        val scene = d.scene.accessibilityOrder()
        assertEquals(scene.map { it.id }, d.elements.map { it.id })
        for ((element, e) in d.elements.zip(scene)) {
            assertEquals(MermaidBounds(e.bounds.x, e.bounds.y, e.bounds.width, e.bounds.height), element.bounds)
            val label = e.labelBounds
            if (label == null) {
                assertNull(element.labelBounds)
            } else {
                assertEquals(MermaidBounds(label.x, label.y, label.width, label.height), element.labelBounds)
            }
        }
        val a = d.elements.first { it.id == "node:A" }
        assertEquals(MermaidElementKind.NODE, a.kind)
        assertSame(a, d.hitTest(a.bounds.left + a.bounds.width / 2.0, a.bounds.top + a.bounds.height / 2.0, 0.0))
        val edge = d.elements.first { it.kind == MermaidElementKind.EDGE }
        val label = edge.labelBounds ?: fail("no label box")
        assertTrue(label.left >= edge.bounds.left && label.right <= edge.bounds.right + 1e-9)
        assertNull(a.labelBounds)
    }

    @Test
    fun aTapEventCarriesTheElementsBoxesAndWhereItWas() {
        val d = diagram("flowchart TD\n  A -->|label| B")
        val edge = d.elements.first { it.kind == MermaidElementKind.EDGE }
        val onScreen = MermaidBounds(10.0, 20.0, 20.0, 40.0)
        val tap = MermaidTapEvent.of(edge, 15.0, 25.0, onScreen)
        assertSame(edge, tap.element)
        assertEquals(15.0, tap.x)
        assertEquals(25.0, tap.y)
        assertEquals(onScreen, tap.viewBounds)
        assertEquals(edge.bounds, tap.bounds)
        assertEquals(edge.labelBounds, tap.labelBounds)
        assertEquals(edge.id, tap.id)
        // A screen reader's click is at the centre of the box on screen.
        val click = MermaidTapEvent.centred(edge, onScreen)
        assertEquals(20.0, click.x)
        assertEquals(40.0, click.y)
        assertEquals(onScreen, click.viewBounds)
    }

    @Test
    fun theStatesDiagramIsTheOneOnScreen() {
        val d = diagram("pie\n  \"a\" : 1\n  \"b\" : 2\n")
        assertNull(MermaidState.Placeholder().diagram)
        assertSame(d, MermaidState.Ready(d).diagram)
        assertSame(d, MermaidState.Failed(emptyList(), d).diagram)
        assertNull(MermaidState.Failed(emptyList(), null).diagram)
    }

    @Test
    fun theAccessibilityLabelIsTheTitleElseTheSummaryInTheGivenWords() {
        val german = object : MermaidStrings() {
            override fun summary(summary: DiagramSummary): String = "Kuchendiagramm, ${summary.counts.size} Zahl"
        }
        val plain = diagram("pie\n  \"a\" : 1\n  \"b\" : 2\n")
        assertEquals(plain.summary.text, plain.accessibilityLabel(MermaidStrings()))
        assertEquals("Kuchendiagramm, ${plain.summary.counts.size} Zahl", plain.accessibilityLabel(german))
        val titled = diagram("pie\n  accTitle: Pets\n  \"a\" : 1\n")
        assertEquals("Pets", titled.accessibilityLabel(german))
        // The role description names a link first.
        val linked = diagram("flowchart TD\n  A --> B\n  click A href \"https://example.com\"\n")
        assertEquals("link", MermaidStrings().roleDescription(linked.elements.first { it.id == "node:A" }))
        assertEquals("node", MermaidStrings().roleDescription(linked.elements.first { it.id == "node:B" }))
    }

    @Test
    fun viewportValuesCompareByValueAndASnapshotKnowsWhenItIsValid() {
        val bounds = MermaidBounds(0.0, 0.0, 100.0, 50.0)
        assertEquals(MermaidViewport(2.0, bounds, 0.5, 4.0, true, false), MermaidViewport(2.0, bounds, 0.5, 4.0, true, false))
        assertNotEquals(MermaidViewport(2.0, bounds, 0.5, 4.0, true, false), MermaidViewport(2.0, bounds, 0.5, 4.0, false, false))
        val snapshot = MermaidViewportSnapshot(2.0, 30.0, 40.0)
        assertEquals(MermaidViewportSnapshot(2.0, 30.0, 40.0), snapshot)
        assertEquals(MermaidViewportSnapshot(2.0, 30.0, 40.0).hashCode(), snapshot.hashCode())
        assertTrue(snapshot.isValid)
        assertFalse(MermaidViewportSnapshot(0.0, 30.0, 40.0).isValid)
        assertFalse(MermaidViewportSnapshot(-1.0, 30.0, 40.0).isValid)
        assertFalse(MermaidViewportSnapshot(Double.NaN, 30.0, 40.0).isValid)
        assertFalse(MermaidViewportSnapshot(2.0, Double.POSITIVE_INFINITY, 40.0).isValid)
        assertFalse(MermaidViewportSnapshot(2.0, 30.0, Double.NaN).isValid)
    }
}
