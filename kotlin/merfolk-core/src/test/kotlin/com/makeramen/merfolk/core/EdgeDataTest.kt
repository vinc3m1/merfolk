package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Same cases, in the same order, as swift/Tests/MerfolkCoreTests/EdgeDataTests.swift.
class EdgeDataTest {
    private fun entries(raw: String): List<String> {
        val o = EdgeData.read(raw)
        val p = o.parsed ?: throw AssertionError("not read: $raw: ${o.message}")
        return p.keys.indices.map { p.keys[it] + "=" + p.values[it].text + (if (p.values[it].truthy) "" else "?") }
    }

    private fun code(raw: String): DiagnosticCode? = EdgeData.read(raw).code

    @Test
    fun oneLineAndManyLines() {
        assertEquals(listOf("animate=true", "curve=linear", "animation=two words"), entries(" animate: true, curve: 'linear', label: x, animation: two words, n: 0 "))
        assertEquals(listOf("animate=null?", "animation=false?", "curve=x, y"), entries("animate: Null, animation: FALSE, curve: \"x, y\""))
        assertEquals(listOf("animate=true", "curve=stepAfter"), entries("\n  animate: true\n\n  curve: stepAfter\n"))
        assertEquals(emptyList(), entries(""))
        assertEquals(emptyList(), entries("   "))
        assertEquals(listOf("animate=null?"), entries("animate:"))
        // js-yaml's JSON schema reads `yes` as a string, which JavaScript counts as true.
        assertEquals(listOf("animate=yes", "animation=0?", "curve=false?"), entries("animate: yes, animation: 0, curve: false"))
        assertEquals(listOf("animation=123456789012345"), entries("animation: 123456789012345"))
    }

    @Test
    fun whatTheShapeDataReaderReadsToo() {
        // Quoted keys, escapes, single quotes doubled, comments, and block scalars.
        assertEquals(listOf("animate=true", "animation=x\\y", "curve=it's"), entries("\"animate\": true, animation: \"x\\\\y\", curve: 'it''s'"))
        assertEquals(listOf("animation=x"), entries("\n  animation: x # a comment\n"))
        assertEquals(listOf("animation=two\nlines\n"), entries("\n  animation: |\n    two\n    lines\n"))
        // Other keys are read and ignored, whatever their value.
        assertEquals(emptyList(), entries("a: 01, b: -1, c: 0x1f"))
    }

    @Test
    fun numbersAsJavaScriptWritesThem() {
        assertEquals(listOf("animation=1.5", "curve=-2.5"), entries("animation: 1.50, curve: -2.5"))
        assertEquals(listOf("animation=0.000001"), entries("animation: 0.000001"))
        assertEquals(listOf("animation=1e-7"), entries("animation: 0.0000001"))
        assertEquals(listOf("animation=100000000000000000000"), entries("animation: 100000000000000000000"))
        assertEquals(listOf("animation=1e+21"), entries("animation: 1000000000000000000000"))
        assertEquals(listOf("animation=1.25e+21"), entries("animation: 1250000000000000000000.0"))
        assertEquals(listOf("animate=", "animation=0?"), entries("animate: 2.5, animation: 0.0"))
        assertEquals("1", EdgeData.jsNumber("1.0"))
        assertEquals("0.5", EdgeData.jsNumber("0.5"))
        assertEquals("123.456", EdgeData.jsNumber("123.456"))
        assertNull(EdgeData.jsNumber("1234567890123456"))
    }

    @Test
    fun outsideWhatIsRead() {
        // More digits than JavaScript writes back as they are; numbers in other forms; collections.
        for (raw in listOf("animation: 1234567890123456", "animation: 99999999999999999999", "animate: 0x0", "curve: .inf", "curve: [a]", "animation: {a: 1}", "animate: &a x")) {
            assertEquals(DiagnosticCode.UNSUPPORTED_SYNTAX, code(raw), "should be unsupported: $raw")
        }
    }

    @Test
    fun whatJsYamlRejects() {
        assertEquals(DiagnosticCode.INVALID_SHAPE_DATA, code("animate: 1, b: 2, animate: 3"))
        assertEquals(DiagnosticCode.INVALID_SHAPE_DATA, code("a: 1, b: 2, a: 3"))
        assertEquals(DiagnosticCode.INVALID_SHAPE_DATA, code("\n b: 1\n b: 2\n"))
        assertNull(code("a: 1, b: 2"))
    }
}
