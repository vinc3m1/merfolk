package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Hostile sequence diagram input: JSON nested deep, and one statement with many keys. Same cases, in
// the same order, as swift/Tests/MerfolkCoreTests/Families/Sequence/SequenceInputTests.swift.
class SequenceInputTest {
    private fun parseBoth(source: String): Pair<ParseResult, ParseResult> {
        val m = Merfolk()
        return m.parse(source, ParseMode.STRICT) to m.parse(source, ParseMode.LENIENT)
    }

    @Test
    fun jsonNestedPastTheLimitIsIgnoredWithAWarning() {
        val n = 12_000
        val source = "sequenceDiagram\nproperties A: " + "[".repeat(n) + "]".repeat(n) + "\nlinks A: {\"a\": " + "[".repeat(n) + "]".repeat(n) + "}\n"
        val (strict, lenient) = parseBoth(source)
        val sm = assertNotNull(strict.model as? SequenceModel)
        val lm = assertNotNull(lenient.model as? SequenceModel)
        // Comparing and hashing the models walks every value they keep.
        assertEquals(sm, lm)
        assertEquals(sm.hashCode(), lm.hashCode())
        assertEquals(listOf("MF2103", "MF2103"), lenient.diagnostics.map { it.code.code })
        assertEquals(0, sm.participants[0].properties.size)
        assertEquals(0, sm.participants[0].linkValues.size)
        assertNotNull(Merfolk().scene(lm, TestTextMeasurer()).scene)
    }

    @Test
    fun jsonAtTheLimitIsKept() {
        val ok = "[".repeat(JsJson.MAX_DEPTH) + "]".repeat(JsJson.MAX_DEPTH)
        val parsed = JsJson.parse(ok)
        assertTrue(!parsed.tooDeep && parsed.value != null)
        val deep = JsJson.parse("[$ok]")
        assertTrue(deep.tooDeep && deep.value == null)
    }

    @Test
    fun oneStatementWithManyKeys() {
        // The parse and the scene charge their units, the same in Kotlin and Swift; their time per unit is
        // the performance gate's coverage check's (its hostile inputs `sequence properties of one long
        // string` and `of a wide list`, tools/perf/budget/inputs.py). The parse charges the statement's text
        // (a unit per 8 UTF-16 units) and the list's 24,901 values a unit per 64, with a check each.
        val m = Merfolk()
        val long = "sequenceDiagram\nproperties A: \"" + "x".repeat(49_000) + "\"\n"
        val wide = "sequenceDiagram\nproperties A: [" + "1,".repeat(24_900) + "1]\n"
        for ((source, units) in listOf(long to 6132L, wide to 6621L)) {
            val (strict, lenient) = parseBoth(source)
            val lm = assertNotNull(lenient.model as? SequenceModel)
            assertEquals(strict.model, lm)
            val parse = Control()
            m.parse(source, control = parse)
            val scene = Control()
            assertNotNull(m.scene(lm, TestTextMeasurer(), control = scene).scene)
            assertEquals(listOf(units, 2L), listOf(parse.workUsed, scene.workUsed))
            assertTrue(lm.participants[0].properties.size > 24_000)
        }
        // Keys out of order still land in JavaScript's order.
        val o = JsObject()
        for (k in listOf("b", "2", "a", "0", "1", "b", "4294967295", "10")) o.set(k, JsValue.Str(k))
        assertEquals(listOf("0", "1", "2", "10", "b", "a", "4294967295"), (0 until o.size).map { o.key(it) })
        assertEquals(JsValue.Str("10"), o.get("10"))
        assertEquals(null, o.get("3"))
    }
}
