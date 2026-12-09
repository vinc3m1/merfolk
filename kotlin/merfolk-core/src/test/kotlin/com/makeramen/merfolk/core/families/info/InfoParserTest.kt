package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The info parser's edge cases, beside the info-parse fixtures (whose verdicts were checked with
// tools/oracle). Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/Info/InfoParserTests.swift.
class InfoParserTest {
    private fun strict(source: String): ParseResult = Merfolk().parse(source, ParseMode.STRICT)

    private fun lenient(source: String): ParseResult = Merfolk().parse(source, ParseMode.LENIENT)

    private fun model(source: String): InfoModel = assertNotNull(strict(source).model) as InfoModel

    private fun codes(result: ParseResult): List<String> = result.diagnostics.map { it.code.code }

    @Test
    fun theVersionIsTheOneMerfolkFollows() {
        val m = model("info\n")
        assertEquals(Merfolk.MERMAID_VERSION, m.version)
        assertEquals("node:version", m.elementId)
        assertEquals(0, m.range.start)
        assertEquals(4, m.range.end)
        assertEquals(DiagramType.INFO, m.diagramType)
        assertNull(m.direction)
        assertTrue(!m.isEmpty)
    }

    @Test
    fun showInfoOnTheHeaderLineOrItsOwn() {
        assertTrue(model("info showInfo").showInfo)
        assertTrue(model("info\n\n  showInfo\n").showInfo)
        assertTrue(!model("info\n").showInfo)
        // `showInfo` then a statement on its line.
        assertEquals("t", model("info\nshowInfo title t\n").title)
    }

    @Test
    fun keywordsNeedSpaceACommentOrTheEndAfterThem() {
        assertEquals(listOf("MF1004"), codes(strict("info;")))
        assertEquals(listOf("MF1004"), codes(strict("infox")))
        assertEquals(listOf(), codes(strict("info%%c\n")))
        assertTrue(model("info showInfo%%c\n").showInfo)
        assertEquals(listOf("MF1004"), codes(strict("info showInfos")))
    }

    @Test
    fun onlyTitlesAndAccessibilityFollow() {
        assertEquals(listOf("MF1003"), codes(strict("info\n  title a\n  showInfo\n")))
        assertEquals(listOf("MF1003"), codes(strict("info showInfo showInfo")))
        assertEquals(listOf("MF1003"), codes(strict("info info")))
        // No string, number or name rule: each is unrecognized text.
        assertEquals(listOf("MF1004"), codes(strict("info\n  \"a\"\n")))
        assertEquals(listOf("MF1004"), codes(strict("info\n  42\n")))
        assertEquals(listOf("MF1004"), codes(strict("info unsupported")))
        assertEquals("Unrecognized text 'unsupported'", strict("info unsupported").diagnostics[0].message)
    }

    @Test
    fun lastValuesWinAndAnEmptyOneLeavesNone() {
        val m = model("info\n  title a\n  accTitle: x\n  title b\n  accDescr: d\n  accTitle:\n")
        assertEquals("b", m.title)
        assertNull(m.accTitle)
        assertEquals("d", m.accDescr)
        assertEquals("The view", model("info\n  accTitle: The view\n").accessibilityTitle)
        assertEquals("Title", model("info\n  title Title\n").accessibilityTitle)
        assertEquals("Front", model("---\ntitle: Front\n---\ninfo\n").accessibilityTitle)
        assertNull(model("info\n").accessibilityTitle)
    }

    @Test
    fun aDescriptionBlockMustEndItsLine() {
        assertEquals(listOf("MF1003"), codes(strict("info\n  accDescr {x} title y\n")))
        assertEquals("x", model("info\n  accDescr {x}%%c\n").accDescr)
        assertEquals(listOf("MF1005"), codes(strict("info\n  accDescr {\n  open\n")))
    }

    @Test
    fun lenientModeSkipsBadLinesAndAlwaysDraws() {
        val r = lenient("info\n  showInfo\n  nonsense here\n  title Kept\n  showInfo\n  info\n")
        val m = assertNotNull(r.model) as InfoModel
        assertEquals("Kept", m.title)
        assertTrue(m.showInfo)
        assertEquals(listOf("MF1004", "MF1003", "MF1003"), codes(r))
        assertTrue(r.diagnostics.all { it.severity == Severity.WARNING })
        assertEquals(StatementKind.SKIPPED, r.statements[2].kind)
        // A header the lexer cannot read still draws the version in lenient mode.
        assertNotNull(lenient("infox\n").model)
        assertNull(strict("infox\n").model)
    }

    @Test
    fun statementsAreCompleteOnceTheirLineEnds() {
        val r = lenient("info\n  showInfo\n  title t")
        assertEquals(listOf(StatementKind.HEADER, StatementKind.SETTING, StatementKind.TITLE), r.statements.map { it.kind })
        assertEquals(listOf(true, true, false), r.statements.map { it.complete })
        // An open `accDescr {` holds back every statement after it.
        val held = lenient("info\n  accDescr {\n  title later\n")
        assertTrue(held.statements.none { it.complete && it.range.start > 5 })
    }

    @Test
    fun infoSettingsAreIgnored() {
        val r = strict("---\nconfig:\n  info:\n    showVersion: true\n---\ninfo\n")
        assertEquals(listOf("MF2008"), codes(r))
        assertEquals(Severity.INFO, r.diagnostics[0].severity)
        assertNotNull(r.model)
    }
}
