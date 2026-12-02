package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// The tick interval of whole weeks, against d3-time 3.1's `timeSunday.every(n)` under TZ=UTC, and the time
// scale's own ticks against d3-scale 4.0.3's `scaleTime().domain([a, b]).ticks(count)` (d3-array 3.2.5, d3-time
// 3.1.1, as Mermaid 12.2.0 installs them) under TZ=UTC. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/Gantt/GanttAxisTests.swift.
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

    private val y = 31536000000.0
    private val last = 8.64e15
    private val day = 86400000.0

    @Test
    fun aCountBelowTwoWithNoTickTriesTwiceTheCount() {
        // d3-array's tickSpec: with count 1 no multiple of 1000 lies in 1001..1999, so it takes count 2 (500).
        assertContentEquals(doubleArrayOf(1500.0), GanttAxis.autoTicks(1001.0, 1999.0, 1.0))
        assertContentEquals(doubleArrayOf(1500.0), GanttAxis.autoTicks(1001.0, 1999.0, 1.5))
        assertContentEquals(doubleArrayOf(1500.0), GanttAxis.autoTicks(1201.0, 1799.0, 1.0))
        assertContentEquals(doubleArrayOf(0.0, 1000.0), GanttAxis.autoTicks(0.0, 1600.0, 1.0))
        // Years 2071 to 2169: count 1's step of 100 years has no multiple in them, so count 2's step of 50.
        assertContentEquals(doubleArrayOf(4102444800000.0, 5680281600000.0), GanttAxis.autoTicks(y * 101.0, y * 199.0, 1.0))
        assertContentEquals(doubleArrayOf(4102444800000.0, 5680281600000.0), GanttAxis.autoTicks(y * 101.0, y * 199.0, 0.7))
        assertContentEquals(doubleArrayOf(946684800000.0), GanttAxis.autoTicks(y * 30.0, y * 39.0, 1.0))
        assertContentEquals(doubleArrayOf(-946771200000.0), GanttAxis.autoTicks(y * -39.0, y * -30.0, 1.0))
        // Count 0.5 picks the 2-second interval, which has no tick here; below 0.5 there is no second try.
        assertEquals(0, GanttAxis.autoTicks(1001.0, 1999.0, 0.5).size)
        assertEquals(0, GanttAxis.autoTicks(1001.0, 1999.0, 0.4).size)
    }

    @Test
    fun ticksAtTheEndsOfTime() {
        // The last date there is takes a tick; a range from the first has none (d3's ceiling floors the
        // invalid date a millisecond before it).
        assertContentEquals(doubleArrayOf(last), GanttAxis.autoTicks(last, last, 10.0))
        assertContentEquals(doubleArrayOf(last - 1.0, last), GanttAxis.autoTicks(last - 1.0, last, 10.0))
        assertContentEquals(DoubleArray(11) { last - 5000.0 + 500.0 * it }, GanttAxis.autoTicks(last - 5000.0, last, 10.0))
        assertContentEquals(DoubleArray(11) { last - 10.0 * day + day * it }, GanttAxis.autoTicks(last - 10.0 * day, last, 10.0))
        val days = assertNotNull(GanttAxis.every(GanttAxis.DAY, 1.0, 0))
        assertContentEquals(doubleArrayOf(last - 3.0 * day, last - 2.0 * day, last - day, last), GanttAxis.ticks(days, last - 3.0 * day, last))
        val hours = assertNotNull(GanttAxis.every(GanttAxis.HOUR, 1.0, 0))
        assertContentEquals(DoubleArray(25) { last - day + 3600000.0 * it }, GanttAxis.ticks(hours, last - day, last))
        assertEquals(0, GanttAxis.autoTicks(-last, -last + 5000.0, 10.0).size)
        assertEquals(0, GanttAxis.ticks(days, -last, -last + 3.0 * day).size)
        assertContentEquals(doubleArrayOf(-last + day, -last + 2.0 * day, -last + 3.0 * day), GanttAxis.ticks(days, -last + 1.0, -last + 3.0 * day))
        assertContentEquals(DoubleArray(10) { -last + 500.0 + 500.0 * it }, GanttAxis.autoTicks(-last + 1.0, -last + 5000.0, 10.0))
    }
}
