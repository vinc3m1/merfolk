package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

// The Ishikawa parser's edge cases, where a fixture alone would not say what is wrong. Same cases, in the
// same order, as swift/Tests/MerfolkCoreTests/Families/Ishikawa/IshikawaParserTests.swift.
class IshikawaParserTest {
    private fun model(source: String): IshikawaModel {
        val r = Merfolk().parse(source, ParseMode.STRICT)
        assertEquals(emptyList(), r.diagnostics.map { it.code.code })
        return assertNotNull(r.model as? IshikawaModel)
    }

    /** Each node as `label<parent` (`-` for the effect), in source order. */
    private fun tree(source: String): List<String> = model(source).nodes.map { "${it.label}<${it.parent ?: "-"}" }

    /** The strict parse's diagnostics as `code start`. */
    private fun problems(source: String): List<String> {
        val r = Merfolk().parse(source, ParseMode.STRICT)
        assertNull(r.model)
        return r.diagnostics.map { "${it.code.code} ${it.range.start}" }
    }

    @Test
    fun theFirstCauseSetsTheBaseIndentation() {
        // The effect indented more than the causes, as Mermaid's spec has it.
        assertEquals(listOf("Problem<-", "Cause A<0", "Subcause A1<1", "Cause B<0"), tree("ishikawa-beta\n    Problem\nCause A\n  Subcause A1\nCause B\n"))
        // A cause less indented than the first is level 1 all the same, under the effect.
        assertEquals(listOf(1, 3, 1, 1), model("ishikawa\n  P\n    A\n      A1\n  B\n    C\n").nodes.drop(1).map { it.level })
    }

    @Test
    fun aDeepJumpIsOneChildAndGoingBackPopsToASmallerLevel() {
        assertEquals(listOf("P<-", "A<0", "A1<1", "B<1"), tree("ishikawa\n  P\n  A\n          A1\n    B\n"))
    }

    @Test
    fun theKeywordIsAWordWhereverATokenStarts() {
        // `ishikawa` then a letter, a digit or `_` is no keyword; after other text it is text.
        assertEquals(listOf("P<-", "ishikawas<0", "ishikawa_x<0", "a ishikawa<0"), tree("ishikawa\nP\nishikawas\nishikawa_x\na ishikawa\n"))
        // Then anything else ends the word: `-`, `'`, a space.
        assertEquals(listOf("MF1861 11"), problems("ishikawa\nP\nIshikawa's\n"))
        assertEquals(listOf("MF1861 13"), problems("ishikawa\nP\n  ISHIKAWA-BETA\n"))
    }

    @Test
    fun aCommentRunsAcrossTheBlankLinesBeforeIt() {
        // `\s*%%.*` from the line break after P: the blank lines and the comment are one stop.
        assertEquals(listOf("P<-", "C<0"), tree("ishikawa\n  P\n\n\n  %% note\n  C\n"))
        // A `%%` after a line's text is part of the text.
        assertEquals(listOf("P %% not a comment<-"), tree("ishikawa\n  P %% not a comment\n"))
    }

    @Test
    fun theHeaderNeedsAStatementAfterIt() {
        assertEquals(listOf("MF1003 8"), problems("ishikawa"))
        assertEquals(emptyList(), model("ishikawa\n").nodes)
        assertEquals(listOf("MF1003 8"), problems("ishikawa   \n  P\n"))
    }

    @Test
    fun wrapTextKeepsWordsWhole() {
        assertEquals("Out of focus", IshikawaScene.wrapText("Out of focus", 15))
        assertEquals("Shutter speed\ntoo slow", IshikawaScene.wrapText("Shutter speed too slow", 15))
        assertEquals("Supercalifragilistic\nword", IshikawaScene.wrapText("Supercalifragilistic word", 15))
        // White space runs between words become one space; text at most the count is left as it is.
        assertEquals("a  b", IshikawaScene.wrapText("a  b", 15))
        assertEquals("aaaa bbbb\ncccc", IshikawaScene.wrapText("aaaa \t bbbb cccc", 9))
    }

    @Test
    fun displayLinesBreaksAtBrAndCollapsesWhiteSpace() {
        assertEquals("a\nb\nc\nd", IshikawaScene.displayLines("a<br>b<br/>c<br  />d"))
        // Only lower-case `br`, as Mermaid's splitLines.
        assertEquals("a<BR>b", IshikawaScene.displayLines("a<BR>b"))
        assertEquals("x y\nz", IshikawaScene.displayLines("  x   y \nz"))
        assertEquals("\n", IshikawaScene.displayLines("<br>"))
    }
}
