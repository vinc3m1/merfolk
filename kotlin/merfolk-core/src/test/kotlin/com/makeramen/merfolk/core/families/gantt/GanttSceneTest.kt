package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Gantt charts that cost the most to schedule and draw. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/Gantt/GanttSceneTests.swift.
class GanttSceneTest {
    private fun render(source: String) {
        val merfolk = Merfolk()
        val model = assertNotNull(merfolk.parse(source).model, source.take(60))
        for (width in listOf(Double.POSITIVE_INFINITY, 358.0)) {
            assertNotNull(
                merfolk.scene(model, TestTextMeasurer(), viewport = Viewport(WidthClass.of(width)), policy = LayoutPolicy.ADAPTIVE).scene,
                source.take(60),
            )
        }
    }

    @Test
    fun worstCaseInputsStayFast() {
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
        // Each takes under 60 ms here, both scenes.
        for (input in inputs) {
            val bound = cpuBound(500)
            val ms = cpuMillis(bound) { render(input) }
            println("gantt worst case: $ms ms for ${input.take(60).replace('\n', ' ')}")
            assertTrue(ms < bound, "took $ms ms on input starting ${input.take(60)}, bound $bound")
        }
    }
}
