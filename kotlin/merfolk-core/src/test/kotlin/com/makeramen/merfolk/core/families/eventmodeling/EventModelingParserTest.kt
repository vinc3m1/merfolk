package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

// Event modeling parser edge cases, each as Mermaid 12.2.0's Langium lexer and database decide it.
// Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/EventModeling/EventModelingParserTests.swift.
class EventModelingParserTest {
    private fun parse(source: String, mode: ParseMode = ParseMode.STRICT): ParseResult = Merfolk().parse(source, mode)

    private fun model(source: String): EventModelingModel {
        val r = parse(source)
        assertEquals(emptyList(), r.diagnostics.map { it.message })
        return assertIs<EventModelingModel>(assertNotNull(r.model))
    }

    /** The strict parse's diagnostic codes. */
    private fun codes(source: String): List<String> {
        val r = parse(source)
        assertNull(r.model)
        return r.diagnostics.map { it.code.code }
    }

    @Test
    fun qualifiedNamesDropTheWhiteSpaceAndCommentsBetweenTheirParts() {
        assertEquals("a.B", model("eventmodeling\ntf 01 ui a . B").frames[0].identifier)
        assertEquals("a.B.c", model("eventmodeling\ntf 01 ui a /* x */ .\n B.c").frames[0].identifier)
    }

    @Test
    fun aKeywordGivesWayToALongerName() {
        val m = model("eventmodeling\ntf 01 evt events\ntf 02 cmd tf01")
        assertEquals(listOf("events", "tf01"), m.frames.map { it.identifier })
        assertEquals(listOf("evt", "cmd"), m.frames.map { it.entityType })
    }

    @Test
    fun aFrameNameHasAtMostThreeDigits() {
        assertEquals("123", model("eventmodeling\ntf 123 ui A").frames[0].name)
        assertEquals(listOf("MF1003"), codes("eventmodeling\ntf 1234 ui A"))
    }

    @Test
    fun anInlineValueRunsToTheLastClosingCharacterOnItsLine() {
        val f = model("eventmodeling\ntf 01 ui A `json` {a} {b}\ntf 02 ui B 'x' y'").frames
        assertEquals("{a} {b}", f[0].dataInline)
        assertEquals("json", f[0].dataType)
        assertEquals("'x' y'", f[1].dataInline)
    }

    @Test
    fun anEmptyBlockRunsOnToTheNextClosingLine() {
        val m = model("eventmodeling\ndata D {\n}\ntf 01 ui A\n}\ntf 02 ui B [[D]]")
        assertEquals(1, m.data.size)
        assertEquals(listOf("02"), m.frames.map { it.name })
        // With no later closing line, the empty block is the two lines and the frame follows it.
        assertEquals(listOf("01"), model("eventmodeling\ndata D {\n}\ntf 01 ui A").frames.map { it.name })
    }

    @Test
    fun aCommentLineInADataBlockIsPartOfIt() {
        val m = model("eventmodeling\ndata D {\n  a\n%% kept\n}\ntf 01 ui A [[D]]")
        assertEquals(true, "%% kept" in m.data[0].block, m.data[0].block)
    }

    @Test
    fun aFrameNameGivenTwiceIsRejectedAndLeftOutWhenLenient() {
        val source = "eventmodeling\ntf 01 ui A\nrf 01 cmd B\ntf 02 evt C"
        assertEquals(listOf("MF1881"), codes(source))
        val r = parse(source, ParseMode.LENIENT)
        val m = assertIs<EventModelingModel>(r.model)
        assertEquals(listOf("A", "C"), m.frames.map { it.identifier })
        assertEquals(listOf("MF1881"), r.diagnostics.map { it.code.code })
    }

    @Test
    fun titleAndAccessibilityAreReadOnlyAfterASpaceOrTab() {
        val m = model("eventmodeling title Cart\n  tf 01 ui A accTitle: Shop\n tf 02 ui B")
        assertEquals(" title Cart", m.title)
        assertEquals("accTitle: Shop", m.accTitle)
        assertEquals(2, m.frames.size)
        assertEquals(listOf("MF1003"), codes("eventmodeling\ntitle Cart"))
        assertEquals(listOf("MF1003"), codes("eventmodeling\n  accDescr: x"))
    }

    @Test
    fun referencesAreNeverResolved() {
        val m = model("eventmodeling\ntf 01 cmd A ->> 09 [[Missing]]\nnote 07 {\n}")
        assertEquals(listOf("09"), m.frames[0].sources)
        assertEquals("Missing", m.frames[0].dataReference)
        assertEquals("07", m.notes[0].frame)
    }

    @Test
    fun theHeaderMayBeFollowedByAComment() {
        assertEquals(1, model("eventmodeling%% c\ntf 01 ui A").frames.size)
    }
}
