package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// The tick interval of whole weeks, against d3-time 3.1's `timeSunday.every(n)` under TZ=UTC. Same cases,
// in the same order, as swift/Tests/MerfolkCoreTests/Families/Gantt/GanttAxisTests.swift.
class GanttAxisTest {
    private fun d(y: Int, mo: Int, day: Int, h: Int = 0, mi: Int = 0): Double =
        GanttDates.date(y.toDouble(), mo.toDouble(), day.toDouble(), h.toDouble(), mi.toDouble(), 0.0, 0.0)

    private fun weeks(step: Double): GanttAxis.Interval = assertNotNull(GanttAxis.every(GanttAxis.WEEK, step, 0))

    @Test
    fun aStepOfWeeksFarFromAnyTaskGivesNoTick() {
        // tickInterval 200000week: the first tick after 2024-01-10 is in the year 5803, so none is drawn.
        val interval = weeks(200000.0)
        assertEquals(d(1969, 11, 28), interval.floor(d(2024, 0, 10)))
        assertEquals(d(5803, 0, 23), interval.ceil(d(2024, 0, 10)))
        assertEquals(0, interval.range(d(2024, 0, 10), d(2024, 0, 13) + 1.0, GanttAxis.MAX_TICKS).size)
    }

    @Test
    fun aTickMoreThanAHundredThousandWeeksAwayIsFound() {
        val interval = weeks(150000.0)
        assertEquals(d(1969, 11, 28), interval.floor(d(4000, 0, 1)))
        assertEquals(d(7719, 7, 10, 5, 6), interval.offset(d(1970, 0, 1, 5, 6), 2))
        assertContentEquals(doubleArrayOf(d(4844, 9, 16)), interval.range(d(1970, 0, 1), d(5000, 0, 1), GanttAxis.MAX_TICKS))
    }

    @Test
    fun aSmallStepBeforeTheEpoch() {
        val interval = weeks(3.0)
        assertEquals(d(1960, 4, 22), interval.floor(d(1960, 5, 1)))
        assertEquals(d(1960, 5, 15, 7), interval.offset(d(1960, 5, 1, 7), 1))
    }
}
