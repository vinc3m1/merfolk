package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.conformance.Json
import com.makeramen.merfolk.core.conformance.SceneJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Optional layout work stops at its share of the work budget, and the diagram still draws
// (docs/design/2026-12-01-render-limits.md; Control.kt). Port changes line by line to
// swift/Tests/MerfolkCoreTests/Layout/OptionalWorkTests.swift: the unit counts are the same in both,
// so a budget stops both cores at the same place.
class OptionalWorkTest {
    private val merfolk = Merfolk()

    /** A render as a view makes it: the parse and the scene on one [control]. */
    private fun render(source: String, control: Control, viewport: Viewport = Viewport.UNBOUNDED, policy: LayoutPolicy = LayoutPolicy.AS_AUTHORED): SceneResult {
        val model = assertNotNull(merfolk.parse(source, control = control).model)
        return merfolk.scene(model, TestTextMeasurer(), control = control, viewport = viewport, policy = policy)
    }

    private fun json(result: SceneResult): String = Json.write(SceneJson.scene(assertNotNull(result.scene)))

    private fun codes(result: SceneResult): List<String> = result.diagnostics.map { it.code.code }

    @Test
    fun aFlowchartOf480EdgesDrawsWithinTheViewsBudget() {
        // It reached the views' budget, then 50,000,000 units, in 9 ms before Pele's units were weighed
        // by their cost: the track assignment charged 256 units for every pair of pieces it looked at.
        val control = Control(Control.DEFAULT_WORK_BUDGET)
        val result = render(THREE_RANKS, control, Validator.VIEWPORT, LayoutPolicy.ADAPTIVE)
        assertNotNull(result.scene)
        assertEquals(emptyList(), codes(result))
        assertEquals(THREE_RANKS_VIEW_UNITS, control.workUsed)
        assertFalse(control.optionalCut)
        // Stable: the same layout every time, and the same as with no budget at all.
        val again = render(THREE_RANKS, Control(Control.DEFAULT_WORK_BUDGET), Validator.VIEWPORT, LayoutPolicy.ADAPTIVE)
        assertEquals(json(result), json(again))
        assertEquals(json(result), json(render(THREE_RANKS, Control(), Validator.VIEWPORT, LayoutPolicy.ADAPTIVE)))
    }

    @Test
    fun crossingReductionStopsAtItsShareAndTheDiagramStillDraws() {
        val full = Control()
        val unbounded = render(TWO_RANKS, full)
        assertEquals(emptyList(), codes(unbounded))
        assertEquals(TWO_RANKS_UNITS, full.workUsed)

        // 13,321 units: enough for the parse and the layout's mandatory work, not for all of its crossing
        // reduction.
        val control = Control(13_321)
        val cut = render(TWO_RANKS, control)
        assertNotNull(cut.scene)
        assertNull(control.stopReason)
        assertTrue(control.optionalCut)
        assertEquals(listOf("MF3013"), codes(cut))
        assertEquals(Severity.INFO, cut.diagnostics[0].severity)
        assertEquals(TWO_RANKS_CUT_UNITS, control.workUsed)
        // The order found before the share ran out: not the whole reduction's, the same every time.
        assertNotEquals(json(unbounded), json(cut))
        assertEquals(json(cut), json(render(TWO_RANKS, Control(13_321))))

        // Too small for the mandatory work as well: the budget's error alone.
        val over = render(TWO_RANKS, Control(5_000))
        assertNull(over.scene)
        assertEquals(listOf("MF3004"), codes(over))
    }

    @Test
    fun thePlannersRefitsStopAtTheirShare() {
        val phone = Viewport(WidthClass.of(358.0))
        val free = render(LEFT_TO_RIGHT, Control(), phone, LayoutPolicy.ADAPTIVE)
        val freeReport = assertNotNull(free.scene).report
        assertEquals(4, freeReport.layouts)
        assertEquals(listOf(Adaptations.COMPACT_SPACING, Adaptations.FLIP_DIRECTION), freeReport.adaptations)
        assertEquals(emptyList(), codes(free))

        // The first layout and one refit fit the share; the wrapped and flipped rungs do not.
        val control = Control(379)
        val capped = render(LEFT_TO_RIGHT, control, phone, LayoutPolicy.ADAPTIVE)
        val report = assertNotNull(capped.scene).report
        assertEquals(2, report.layouts)
        assertEquals(listOf(Adaptations.COMPACT_SPACING), report.adaptations)
        assertEquals(listOf("MF3013"), codes(capped))
        assertEquals(LEFT_TO_RIGHT_CUT_UNITS, control.workUsed)

        // Less: no refit at all, the diagram as authored.
        val authored = render(LEFT_TO_RIGHT, Control(229), phone, LayoutPolicy.ADAPTIVE)
        assertEquals(1, assertNotNull(authored.scene).report.layouts)
        assertEquals(emptyList(), authored.scene!!.report.adaptations)
        assertEquals(listOf("MF3013"), codes(authored))
    }

    @Test
    fun aShareIsHalfOfWhatIsLeftAndEndsOnlyItsOwnWork() {
        assertEquals(Control.UNLIMITED, Control().shareEnd())
        val control = Control(1_000)
        assertTrue(control.charge(200))
        assertEquals(600, control.shareEnd())
        val previous = control.openShare(control.shareEnd())
        // Inside the share a nested one gets half of the share's rest.
        assertEquals(400, control.shareEnd())
        assertTrue(control.charge(400))
        assertFalse(control.charge(1), "past the share's end")
        assertNull(control.stopReason)
        assertTrue(control.optionalCut)
        control.closeShare(previous)
        assertTrue(control.charge(1), "the render goes on")
        assertFalse(control.charge(1_000))
        assertEquals(StopReason.WORK_BUDGET, control.stopReason)
    }

    companion object {
        // The render-limits probe's "three ranks of crossings" (tools/perf/budget/inputs.py).
        val THREE_RANKS: String = "flowchart TD\n" +
            (0 until 16).joinToString("") { i -> (0 until 15).joinToString("") { j -> "a$i-->b${(i * 7 + j) % 16}\nb$i-->c${(i * 5 + j) % 16}\n" } }

        // conformance/fixtures/flowchart-layout/optional-work-share: two ranks of 60 nodes, 480 edges.
        val TWO_RANKS: String = run {
            val sb = StringBuilder("flowchart TD\n")
            var x = 12345L
            fun next(): Long {
                x = (x * 1103515245L + 12345L) and 0x7FFFFFFFL
                return x
            }
            for (e in 0 until 480) {
                next()
                val a = next() % 60
                val b = next() % 60
                sb.append("n0_$a-->n1_$b\n")
            }
            sb.toString()
        }

        // conformance/fixtures/flowchart-phone-fit/refits-share.
        const val LEFT_TO_RIGHT: String = "flowchart LR\n" +
            "  A[Collect the requirements] --> B[Write the design document] --> C[Review it with the team]\n" +
            "  C --> D[Build the first version] --> E[Test it on real phones] --> F[Ship it to the store]\n" +
            "  B --> G[Plan the release] --> F\n"

        // The same in Swift (OptionalWorkTests.swift).
        const val THREE_RANKS_VIEW_UNITS: Long = 48_516L
        const val TWO_RANKS_UNITS: Long = 16_545L
        const val TWO_RANKS_CUT_UNITS: Long = 13_229L
        const val LEFT_TO_RIGHT_CUT_UNITS: Long = 294L
    }
}
