package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// Gantt charts that cost the most to schedule and draw, each with the units its three stages charge as
// the performance gate runs them, the same in Kotlin and Swift: work that grows too fast either charges
// more units (here) or takes more time per unit, which the gate's coverage check fails (these are its
// hostile inputs `gantt scene 0` to `5`, tools/perf/budget/inputs.py). Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/Gantt/GanttSceneTests.swift.
class GanttSceneTest {
    /** The lenient parse, the scene as authored and the adaptive scene at 390 points: the units each charged. */
    private fun render(source: String): List<Long> {
        val merfolk = Merfolk()
        val parse = Control()
        val model = assertNotNull(merfolk.parse(source, control = parse).model, source.take(60))
        val scene = Control()
        assertNotNull(merfolk.scene(model, TestTextMeasurer(), control = scene).scene, source.take(60))
        val adaptive = Control()
        assertNotNull(
            merfolk.scene(model, TestTextMeasurer(), control = adaptive, viewport = Viewport(WidthClass.of(390.0)), policy = LayoutPolicy.ADAPTIVE).scene,
            source.take(60),
        )
        return listOf(parse.workUsed, scene.workUsed, adaptive.workUsed)
    }

    @Test
    fun worstCaseInputsChargeTheirUnits() {
        val manyDates = StringBuilder()
        var day = GanttDates.date(2014.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0)
        for (i in 0 until 4_000) {
            if (i > 0) manyDates.append(',')
            manyDates.append(GanttDates.isoDate(day))
            day = GanttDates.add(day, 1.0, "d")
        }
        val inputs = listOf(
            // The excluded-day walk of a task of millennia (found by fuzzing): it stops at its bound.
            "gantt\n    dateFormat YYYY-MM-DD\n    excludes not a date\n    section A\n    Long task :a1, 2014-01-06, 8000005d\n    Next :after a1, 5d\n",
            // ... with a format other than YYYY-MM-DD, which formats every day it walks.
            "gantt\n    dateFormat DD.MM.YYYY HH:mm\n    excludes weekends, not a date\n    section A\n    Long task :a1, 06.01.2014 10:30, 8000005d\n    Next :after a1, 5d\n",
            // Many tasks of decades: about 410,000 days of the walk, each charged to the budget.
            "gantt\n    dateFormat YYYY-MM-DD\n    excludes weekends\n    section A\n" + (0 until 21).joinToString("") { "    T$it :2014-01-06, 14000d\n" },
            // Thousands of excluded dates, each day of a long task looked up among them.
            "gantt\n    dateFormat YYYY-MM-DD\n    excludes $manyDates\n    section A\n    Long task :a1, 2014-01-06, 30000d\n    Next :after a1, 5d\n",
            // Many sections: each task's section looked up among them.
            "gantt\n    dateFormat YYYY-MM-DD\n" + (0 until 1_100).joinToString("") { "section S$it\nT$it :t$it, 2014-01-01, 1d\n" },
            // ... and in compact mode, which places each section's tasks on rows.
            "---\nconfig:\n  gantt:\n    displayMode: compact\n---\ngantt\n    dateFormat YYYY-MM-DD\n" +
                (0 until 1_100).joinToString("") { "section S${it % 40}\nT$it :t$it, 2014-01-01, ${it % 7 + 1}d\n" },
        )
        val expected = listOf(
            listOf(43L, 40_121L, 40_373L),
            listOf(46L, 40_132L, 40_384L),
            listOf(202L, 411_972L, 412_086L),
            listOf(5542L, 40_111L, 40_393L),
            listOf(15_409L, 14_197L, 14_175L),
            listOf(15_238L, 13_353L, 13_075L),
        )
        assertEquals(expected, inputs.map(::render))
    }
}
