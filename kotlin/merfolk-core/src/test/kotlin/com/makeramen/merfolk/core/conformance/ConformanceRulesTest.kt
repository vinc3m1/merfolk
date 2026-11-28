package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.BlockFamily
import com.makeramen.merfolk.core.ArchitectureFamily
import com.makeramen.merfolk.core.C4Family
import com.makeramen.merfolk.core.ClassFamily
import com.makeramen.merfolk.core.DiagnosticCode
import com.makeramen.merfolk.core.ErFamily
import com.makeramen.merfolk.core.GanttFamily
import com.makeramen.merfolk.core.GitGraphFamily
import com.makeramen.merfolk.core.JourneyFamily
import com.makeramen.merfolk.core.KanbanFamily
import com.makeramen.merfolk.core.MindmapFamily
import com.makeramen.merfolk.core.PieFamily
import com.makeramen.merfolk.core.PacketFamily
import com.makeramen.merfolk.core.QuadrantFamily
import com.makeramen.merfolk.core.RadarFamily
import com.makeramen.merfolk.core.XyChartFamily
import com.makeramen.merfolk.core.SankeyFamily
import com.makeramen.merfolk.core.RequirementFamily
import com.makeramen.merfolk.core.SequenceFamily
import com.makeramen.merfolk.core.StateFamily
import com.makeramen.merfolk.core.TimelineFamily
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

// The runner's own rules. Same cases, in the same order, as swift/Tests/MerfolkCoreTests/ConformanceRulesTests.swift.
class ConformanceRulesTest {
    @Test
    fun pendingRule() {
        assertEquals(Fixtures.Outcome.PASSED, Fixtures.outcome(passed = true, pending = false))
        assertEquals(Fixtures.Outcome.FAILED, Fixtures.outcome(passed = false, pending = false))
        assertEquals(Fixtures.Outcome.PENDING, Fixtures.outcome(passed = false, pending = true))
        assertEquals(Fixtures.Outcome.PENDING_BUT_PASSED, Fixtures.outcome(passed = true, pending = true))
    }

    @Test
    fun decimalRounding() {
        assertEquals("0.000", Json.formatDecimal(0.0))
        assertEquals("0.000", Json.formatDecimal(-0.0))
        assertEquals("0.000", Json.formatDecimal(-0.0004))
        assertEquals("0.125", Json.formatDecimal(0.125))
        assertEquals("0.063", Json.formatDecimal(0.0625))
        assertEquals("-0.063", Json.formatDecimal(-0.0625))
        assertEquals("11.200", Json.formatDecimal(0.8 * 14.0))
        assertEquals("17.500", Json.formatDecimal(17.5))
        assertEquals("-3.000", Json.formatDecimal(-3.0))
        assertEquals("1234.500", Json.formatDecimal(1234.5))
        assertEquals("1000000.000", Json.formatDecimal(1e6))
        assertFailsWith<JsonException> { Json.formatDecimal(Double.POSITIVE_INFINITY) }
        assertFailsWith<JsonException> { Json.formatDecimal(Double.NaN) }
        assertFailsWith<JsonException> { Json.formatDecimal(1e15) }
    }

    @Test
    fun canonicalWriter() {
        val value = JsonObject(
            mapOf(
                "b" to JsonArray(listOf(Json.integer(1), Json.decimal(-2.5), JsonArray(emptyList()), JsonObject(emptyMap()))),
                "a" to JsonString("q\"\\\n\u0001é"),
                "B" to JsonNull,
                "c" to JsonBool(false),
            ),
        )
        val expected = "{\n  \"B\": null,\n  \"a\": \"q\\\"\\\\\\n\\u0001é\",\n  \"b\": [\n    1,\n    -2.500,\n    [],\n    {}\n  ],\n  \"c\": false\n}\n"
        assertEquals(expected, Json.write(value))
        assertEquals(value, Json.parse(expected))
    }

    @Test
    fun parserReadsEscapesAndSurrogatePairs() {
        assertEquals(JsonString("a😀/\t"), Json.parse("\"a\\ud83d\\ude00\\/\\t\""))
        assertEquals(JsonString("中😀"), Json.parse("\"中😀\""))
        assertEquals(JsonNumber("-0.5e+3"), Json.parse(" -0.5e+3 "))
        assertFailsWith<JsonException> { Json.parse("{\"a\": 1,}") }
        assertFailsWith<JsonException> { Json.parse("{\"a\": 1, \"a\": 2}") }
        assertFailsWith<JsonException> { Json.parse("[1] x") }
    }

    private fun problems(expected: String, actual: String, tolerance: Long = Fixtures.GEOMETRY_TOLERANCE): List<String> {
        val problems = ArrayList<String>()
        Fixtures.compare(Json.parse(expected), Json.parse(actual), "$", tolerance, problems, LongArray(1))
        return problems
    }

    @Test
    fun comparisonRules() {
        // Geometry is exact: one thousandth off fails.
        assertEquals(listOf("$.w: expected 1.000, got 1.001"), problems("""{"w": 1.000}""", """{"w": 1.001}"""))
        // A tolerance, in thousandths, lets that many through and no more.
        assertEquals(emptyList(), problems("""{"w": 1.000}""", """{"w": 1.002}""", tolerance = 2))
        assertEquals(emptyList(), problems("""{"w": -1.000}""", """{"w": -0.998}""", tolerance = 2))
        assertEquals(listOf("$.w: expected 1.000, got 1.003"), problems("""{"w": 1.000}""", """{"w": 1.003}""", tolerance = 2))
        assertEquals(emptyList(), problems("""{"w": 1.5}""", """{"w": 1.500}"""))
        // Integers are exact, and an integer never matches a decimal.
        assertEquals(listOf("$.n: expected 3, got 4"), problems("""{"n": 3}""", """{"n": 4}"""))
        assertEquals(listOf("$.n: expected 3, got 3.000"), problems("""{"n": 3}""", """{"n": 3.000}"""))
        // Decimals outside the three-decimal form are rejected.
        assertEquals(1, problems("""{"w": 1.0004}""", """{"w": 1.000}""").size)
        // Structure is exact.
        assertEquals(listOf("$.a: missing", "$.b: unexpected"), problems("""{"a": true}""", """{"b": true}"""))
        assertEquals(listOf("$.l: expected 1 items, got 2"), problems("""{"l": [1]}""", """{"l": [1, 2]}"""))
        assertEquals(listOf("$.s: expected \"x\", got \"y\""), problems("""{"s": "x"}""", """{"s": "y"}"""))
        // The largest difference is recorded.
        val maxDiff = LongArray(1)
        Fixtures.compare(Json.parse("[1.000, 2.000]"), Json.parse("[1.001, 2.002]"), "$", 2, ArrayList(), maxDiff)
        assertEquals(2L, maxDiff[0])
    }

    @Test
    fun thousandths() {
        assertEquals(-12500L, Fixtures.thousandths("-12.5"))
        assertEquals(7L, Fixtures.thousandths("0.007"))
        assertEquals(null, Fixtures.thousandths("12"))
        assertEquals(null, Fixtures.thousandths("1.2345"))
        assertEquals(null, Fixtures.thousandths("1e3"))
        assertEquals(null, Fixtures.thousandths(".5"))
        assertEquals(null, Fixtures.thousandths("1234567890123456.0"))
    }

    /**
     * Every code is in conformance/diagnostics.md's table, once, and each family's own codes are in its
     * range there (sequence `MFx1xx`, state `MFx2xx`, class `MFx3xx`, ER `MFx4xx`, then blocks of 20:
     * pie `MFx500` to `MFx519`, Gantt `MFx520` to `MFx539`, and so on in merge order, each family's
     * first code in `families` below).
     */
    @Test
    fun everyCodeIsRegistered() {
        val dir = System.getProperty("merfolk.conformanceDir") ?: return
        val doc = File(dir, "diagnostics.md").readText(Charsets.UTF_8)
        val seen = HashSet<String>()
        for (code in DiagnosticCode.ALL) {
            assertTrue(seen.add(code.code), "${code.code} is in DiagnosticCode.ALL twice")
            assertTrue(doc.contains("| `${code.code}` |"), "${code.code} is not in conformance/diagnostics.md")
        }
        // Each family's block within every thousand: its first code and its size.
        val families = listOf(
            Triple(SequenceFamily.CODES, 100, 100),
            Triple(StateFamily.CODES, 200, 100),
            Triple(ClassFamily.CODES, 300, 100),
            Triple(ErFamily.CODES, 400, 100),
            Triple(PieFamily.CODES, 500, 20),
            Triple(GanttFamily.CODES, 520, 20),
            Triple(MindmapFamily.CODES, 540, 20),
            Triple(TimelineFamily.CODES, 560, 20),
            Triple(GitGraphFamily.CODES, 580, 20),
            Triple(QuadrantFamily.CODES, 600, 20),
            Triple(JourneyFamily.CODES, 620, 20),
            Triple(XyChartFamily.CODES, 640, 20),
            Triple(RadarFamily.CODES, 660, 20),
            Triple(SankeyFamily.CODES, 680, 20),
            Triple(BlockFamily.CODES, 700, 20),
            Triple(ArchitectureFamily.CODES, 720, 20),
            Triple(PacketFamily.CODES, 740, 20),
            Triple(KanbanFamily.CODES, 760, 20),
            Triple(RequirementFamily.CODES, 780, 20),
            Triple(C4Family.CODES, 800, 20),
        )
        for ((codes, first, size) in families) {
            for (code in codes) {
                val n = code.code.removePrefix("MF").toInt() % 1000
                assertTrue(n >= first && n < first + size, "${code.code} is outside its family's range")
            }
        }
    }

    @Test
    fun familyScope() {
        assertEquals(21, Fixtures.DIAGRAM_FAMILIES.size)
        assertEquals("pie", Fixtures.familyOf("pie-scene/legend"))
        assertEquals("pie", Fixtures.familyOf("mermaid-pie/docs-pie-1"))
        assertEquals("class", Fixtures.familyOf("class-diagram/generics"))
        assertEquals("flowchart", Fixtures.familyOf("flowchart-phone-fit/wide"))
        assertEquals("xychart", Fixtures.familyOf("xychart-parse/x"))
        assertEquals(null, Fixtures.familyOf("fuzz-regressions/radar-one-axis-curve"))
        assertEquals(null, Fixtures.familyOf("test-measurer/cjk-wrap"))
        assertEquals(null, Fixtures.familyOf("theme/dark"))
        assertEquals(null, Fixtures.familyOf("diagram-family/pie-after-frontmatter"))
        assertEquals(null, Fixtures.selectedFamilies(null))
        assertEquals(null, Fixtures.selectedFamilies(""))
        assertEquals(null, Fixtures.selectedFamilies("all"))
        assertEquals(emptySet(), Fixtures.selectedFamilies("none"))
        assertEquals(setOf("gantt", "pie"), Fixtures.selectedFamilies(" pie,gantt,,"))
        assertFailsWith<IllegalArgumentException> { Fixtures.selectedFamilies("pie,pies") }
        val names = listOf("gantt-scene/a", "mermaid-pie/b", "pie-parse/c", "test-measurer/d", "theme/e")
        assertEquals(listOf("mermaid-pie/b", "pie-parse/c", "test-measurer/d", "theme/e"), Fixtures.select(names, setOf("pie")))
        assertEquals(names, Fixtures.select(names, null))
        // Every corpus folder is a family's or one of the shared four, so a misnamed folder shows here (it would
        // run in every scoped run, which is safe, but tools/ci/affected.rb would not know whose it is).
        val dir = File(System.getProperty("merfolk.conformanceDir") ?: return, "fixtures")
        val shared = dir.listFiles().orEmpty().filter { it.isDirectory }.map { it.name }
            .filter { Fixtures.familyOf("$it/x") == null }.sorted()
        assertEquals(listOf("diagram-family", "fuzz-regressions", "test-measurer", "theme"), shared)
    }
}
