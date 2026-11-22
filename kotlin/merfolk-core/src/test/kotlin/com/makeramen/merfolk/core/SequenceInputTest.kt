package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Hostile sequence diagram input: one statement with many keys. Same cases, in
// the same order, as swift/Tests/MerfolkCoreTests/SequenceInputTests.swift.
class SequenceInputTest {
    private fun parseBoth(source: String): Pair<ParseResult, ParseResult> {
        val m = Merfolk()
        return m.parse(source, ParseMode.STRICT) to m.parse(source, ParseMode.LENIENT)
    }

    @Test
    fun oneStatementWithManyKeysIsLinear() {
        val m = Merfolk()
        // Warm up, so the timing is the parse's and not the first run's.
        m.parse("sequenceDiagram\nproperties A: \"xy\"\nproperties A: [1, 2]\n")
        val long = "sequenceDiagram\nproperties A: \"" + "x".repeat(49_000) + "\"\n"
        val wide = "sequenceDiagram\nproperties A: [" + "1,".repeat(24_900) + "1]\n"
        for (source in listOf(long, wide)) {
            val start = System.nanoTime()
            val (strict, lenient) = parseBoth(source)
            val lm = assertNotNull(lenient.model as? SequenceModel)
            assertEquals(strict.model, lm)
            assertNotNull(m.scene(lm, TestTextMeasurer()).scene)
            val ms = (System.nanoTime() - start) / 1_000_000
            assertTrue(ms < 1_000, "took $ms ms")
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
