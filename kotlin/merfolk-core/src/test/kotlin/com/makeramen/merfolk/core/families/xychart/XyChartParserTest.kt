package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

// The XY chart database's axes as statements replace them. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/XyChart/XyChartParserTests.swift.
class XyChartParserTest {
    private fun model(source: String): XyChartModel = assertIs<XyChartModel>(assertNotNull(Merfolk().parse(source).model))

    /** An axis as `kind title [categories] min..max`. */
    private fun axis(a: XyChartAxis): String = "${a.kind} ${a.title} ${a.categories} ${a.min}..${a.max}"

    /** A series' `x=value` pairs. */
    private fun data(p: XyChartPlot): String = p.data.joinToString(" ") { "${it.x}=${it.value}" }

    @Test
    fun bandAxisAfterARangeKeepsNoNumbers() {
        val m = model("xychart-beta\n  x-axis \"X\" 0 --> 10\n  x-axis [a, b]\n  bar [1, 2, 3]\n")
        assertEquals("BAND  [a, b] 0.0..0.0", axis(m.xAxis))
        assertEquals("LINEAR  [] 1.0..2.0", axis(m.yAxis))
        assertEquals("a=1.0 b=2.0", data(m.plots[0]))
    }

    @Test
    fun rangeAfterABandAxisKeepsNoCategories() {
        val m = model("xychart-beta\n  x-axis [a]\n  x-axis 0 --> 4\n  line [1, 2, 3]\n")
        assertEquals("LINEAR  [] 0.0..4.0", axis(m.xAxis))
        assertEquals("0=1.0 2=2.0 4=3.0", data(m.plots[0]))
    }

    @Test
    fun yAxisRangeAfterASeriesStopsTheSeriesGrowingIt() {
        val m = model("xychart-beta\n  bar [1, 5]\n  y-axis \"Y\" 0 --> 3\n  line [9, -2]\n  y-axis \"Z\"\n")
        assertEquals("LINEAR  [] 1.0..2.0", axis(m.xAxis))
        assertEquals("LINEAR Z [] 0.0..3.0", axis(m.yAxis))
        assertEquals("1=9.0 2=-2.0", data(m.plots[1]))
    }

    @Test
    fun seriesGrowTheYAxisUntilARangeIsWritten() {
        assertEquals("LINEAR  [] Infinity..-Infinity", axis(model("xychart-beta\n  x-axis [a]\n").yAxis))
        assertEquals("LINEAR  [] -2.0..9.0", axis(model("xychart-beta\n  bar [1, 5]\n  line [9, -2]\n").yAxis))
    }
}
