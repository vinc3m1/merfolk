package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

// Accessibility descriptions where the timeline lexer's end state decides the verdict. Same cases,
// in the same order, as swift/Tests/MerfolkCoreTests/Families/Timeline/TimelineParserTests.swift.
class TimelineParserTest {
    private fun strict(source: String): ParseResult = Merfolk().parse(source, ParseMode.STRICT)

    private fun model(source: String): TimelineModel {
        val r = strict(source)
        assertEquals(emptyList(), r.diagnostics.map { it.message })
        return assertIs<TimelineModel>(assertNotNull(r.model))
    }

    /** The strict parse's diagnostics as `code message`. */
    private fun problems(source: String): List<String> {
        val r = strict(source)
        assertNull(r.model)
        return r.diagnostics.map { "${it.code.code} ${it.message}" }
    }

    @Test
    fun descriptionAfterAClosedOneOnTheSameLineIsItsOwnStatement() {
        // Mermaid 12.2.0 takes both, the last one winning, at the end of the input or before more.
        assertEquals("b", model("timeline\naccDescr{a} accDescr{b}").accDescr)
        assertEquals("b", model("timeline\naccDescr{a}accDescr{b}").accDescr)
        val m = model("timeline\naccDescr{a} accDescr{b}\n2020 : x\n")
        assertEquals("b", m.accDescr)
        assertEquals(1, m.periods.size)
    }

    @Test
    fun otherAccessibilityAfterAClosedDescription() {
        val m = model("timeline\naccDescr{a} accTitle: t")
        assertEquals("a", m.accDescr)
        assertEquals("t", m.accTitle)
        assertEquals("d", model("timeline\naccDescr{a} accDescr: d").accDescr)
    }

    @Test
    fun unclosedDescriptionAfterAClosedOneIsNotClosed() {
        assertEquals(listOf("MF1005 An accessibility description is not closed with '}'"), problems("timeline\naccDescr{a} accDescr{b"))
        assertEquals(listOf("MF1005 The accessibility text is missing at the end of the input"), problems("timeline\naccDescr{a} accTitle:"))
    }
}
