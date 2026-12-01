package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Where an unclosed multi-line accessibility description is reported. Same cases, in the same order,
// as swift/Tests/MerfolkCoreTests/Families/Journey/JourneyParserTests.swift.
class JourneyParserTest {
    /** The strict parse's diagnostics as `code start`. */
    private fun problems(source: String): List<String> {
        val r = Merfolk().parse(source, ParseMode.STRICT)
        assertNull(r.model)
        return r.diagnostics.map { "${it.code.code} ${it.range.start}" }
    }

    @Test
    fun anUnclosedDescriptionIsReportedFromItsKeyword() {
        assertEquals(listOf("MF1005 8"), problems("journey\naccDescr{"))
        assertEquals(listOf("MF1005 8"), problems("journey\naccDescr{ a b"))
    }

    @Test
    fun aBraceInsideAnUnclosedDescriptionIsNotItsStart() {
        // The scan back from the empty value at the end used to stop at the inner `{` (offset 11).
        assertEquals(listOf("MF1005 8"), problems("journey\naccDescr{ a { b"))
        assertEquals(listOf("MF1005 8"), problems("journey\naccDescr { a {\n b {\n"))
        // After a closed description on the same line: the second block's keyword.
        assertEquals(listOf("MF1005 20"), problems("journey\naccDescr{a} accDescr{ b { c"))
    }
}
