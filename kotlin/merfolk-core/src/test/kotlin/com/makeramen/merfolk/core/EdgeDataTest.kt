package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Same cases, in the same order, as swift/Tests/MerfolkCoreTests/EdgeDataTests.swift.
class EdgeDataTest {
    private fun entries(raw: String): List<String> {
        val p = EdgeData.parse(raw)
        assertFalse(p.unsupported, "unsupported: $raw")
        return p.keys.indices.map { p.keys[it] + "=" + p.values[it].text + (if (p.values[it].truthy) "" else "?") }
    }

    @Test
    fun oneLineAndManyLines() {
        assertEquals(listOf("animate=true", "curve=linear", "label=two words", "n=0?", "z=1"), entries(" animate: true, curve: 'linear', label: two words, n: 0, z: 1 "))
        assertEquals(listOf("a=null?", "b=false?", "c=x, y", "d=?"), entries("a: Null, b: FALSE, c: \"x, y\", d: ''"))
        assertEquals(listOf("animate=true", "curve=stepAfter"), entries("\n  animate: true\n\n  curve: stepAfter\n"))
        assertEquals(emptyList(), entries(""))
        assertEquals(emptyList(), entries("   "))
        assertEquals(emptyList(), entries("\n \n"))
        assertEquals(listOf("a=null?"), entries("a:"))
        // js-yaml's JSON schema reads `yes` as a string, which JavaScript counts as true.
        assertEquals(listOf("animate=yes", "animation=0?", "b=false?"), entries("animate: yes, animation: 0, b: false"))
        assertEquals(listOf("n=123456789012345"), entries("n: 123456789012345"))
    }

    @Test
    fun outsideWhatIsRead() {
        // More digits than JavaScript writes back as they are.
        assertTrue(EdgeData.parse("n: 1234567890123456").unsupported)
        assertTrue(EdgeData.parse("animation: 99999999999999999999").unsupported)
        for (raw in listOf("curve: [a]", "a:b", "a: b:c", " a: 1\n   b: 2", "\ta: 1\n", "a: \"x\\y\"", "a: 01", "a: -1", "a: 1.5", "a: 1,", ",", "a: 'x", "\"a\": 1", "a: #b", "a: x # c")) {
            assertTrue(EdgeData.parse(raw).unsupported, "should be unsupported: $raw")
        }
    }

    @Test
    fun aKeyGivenTwice() {
        assertEquals("a", EdgeData.parse("a: 1, b: 2, a: 3").duplicate)
        assertEquals("b", EdgeData.parse("\n b: 1\n b: 2\n").duplicate)
        assertEquals(null, EdgeData.parse("a: 1, b: 2").duplicate)
    }
}
