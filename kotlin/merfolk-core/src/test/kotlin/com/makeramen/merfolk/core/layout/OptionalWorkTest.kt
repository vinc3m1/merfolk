package com.makeramen.merfolk.core

import com.makeramen.merfolk.core.conformance.Json
import com.makeramen.merfolk.core.conformance.SceneJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// Layout within the work budget (docs/design/2026-12-01-render-limits.md; Control.kt). Port changes
// line by line to swift/Tests/MerfolkCoreTests/Layout/OptionalWorkTests.swift: the unit counts are
// the same in both, so a budget stops both cores at the same place.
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
        // It reached the views' budget of 50,000,000 units in 9 ms before Pele's units were weighed by
        // their cost: the track assignment charged 256 units for every pair of pieces it looked at.
        val control = Control(Validator.WORK_BUDGET)
        val result = render(THREE_RANKS, control, Validator.VIEWPORT, LayoutPolicy.ADAPTIVE)
        assertNotNull(result.scene)
        assertEquals(emptyList(), codes(result))
        assertEquals(THREE_RANKS_VIEW_UNITS, control.workUsed)
        // Stable: the same layout every time, and the same as with no budget at all.
        val again = render(THREE_RANKS, Control(Validator.WORK_BUDGET), Validator.VIEWPORT, LayoutPolicy.ADAPTIVE)
        assertEquals(json(result), json(again))
        assertEquals(json(result), json(render(THREE_RANKS, Control(), Validator.VIEWPORT, LayoutPolicy.ADAPTIVE)))
    }

    companion object {
        // The render-limits probe's "three ranks of crossings" (tools/perf/budget/inputs.py).
        val THREE_RANKS: String = "flowchart TD\n" +
            (0 until 16).joinToString("") { i -> (0 until 15).joinToString("") { j -> "a$i-->b${(i * 7 + j) % 16}\nb$i-->c${(i * 5 + j) % 16}\n" } }

        // The same in Swift (OptionalWorkTests.swift).
        const val THREE_RANKS_VIEW_UNITS: Long = 47_990L
    }
}
