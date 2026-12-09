package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The treemap parser's edge cases, where a fixture alone would not say what is wrong. Same cases, in
// the same order, as swift/Tests/MerfolkCoreTests/Families/Treemap/TreemapParserTests.swift.
class TreemapParserTest {
    private fun model(source: String, mode: ParseMode = ParseMode.STRICT): TreemapModel? = Merfolk().parse(source, mode).model as? TreemapModel

    private fun names(m: TreemapModel?): List<String> = m?.nodes?.map { it.name } ?: emptyList()

    @Test
    fun theLexerTakesTheGrammarsOrder() {
        // A title with spaces before it is one token, not an indentation and a title.
        val a = assertNotNull(model("treemap\n\"A\"\n   title  Indented   title\n  \"b\": 1\n"))
        assertEquals("Indented title", a.title)
        assertEquals(listOf(-1, 0), a.nodes.map { it.parent })
        // `title` takes the start of a longer word; then a word no rule takes.
        assertNull(model("treemap\ntitles\n"))
        // The header is `treemap` with no word boundary, and again later a token no row takes.
        assertNull(model("treemapX\n\"A\": 1\n"))
        assertNull(model("treemap\n\"A\": 1\ntreemap\n"))
        assertNotNull(model("treemap\"A\": 1\n"))
        // A class name is two word characters or more: `classDef a` is no classDef.
        assertNull(model("treemap\nclassDef a fill:red\n"))
        assertEquals(listOf("ab"), assertNotNull(model("treemap\nclassDef ab fill:red\n")).classDefs.map { it.id })
        // `:::` before `:`, and a `:` then `::` is a separator and a class separator with nothing after.
        assertEquals("c", assertNotNull(model("treemap\n\"A\":::c\n")).nodes[0].classSelector)
        assertNull(model("treemap\n\"A\"::::c\n"))
    }

    @Test
    fun valuesAsLangiumConvertsThem() {
        val m = assertNotNull(model("treemap\n\"a\": 1,000.5\n\"b\": 1_000\n\"c\": .\n\"d\": 12.5.3\n\"e\": " + "9".repeat(400) + "\n"))
        val values = m.nodes.map { it.value ?: -1.0 }
        assertEquals(1000.5, values[0])
        assertEquals(1.0, values[1])
        assertTrue(values[2].isNaN())
        assertEquals(12.5, values[3])
        assertEquals(Double.POSITIVE_INFINITY, values[4])
    }

    @Test
    fun indentationPlacesItems() {
        // An item goes under the last section indented less; a leaf holds nothing; going back up.
        val m = assertNotNull(model("treemap\n  \"A\"\n      \"b\": 1\n    \"C\"\n      \"d\": 2\n  \"e\": 3\n\"F\"\n"))
        assertEquals(listOf(-1, 0, 0, 2, -1, -1), m.nodes.map { it.parent })
        assertEquals(listOf(0, 1, 1, 2, 0, 0), m.nodes.map { it.depth })
        assertEquals(listOf(0, 4, 5), m.roots)
        // White space at a line's end indents the next row.
        val t = assertNotNull(model("treemap\n\"A\"  \n\"b\": 1\n"))
        assertEquals(listOf(-1, 0), t.nodes.map { it.parent })
        // Items on one line: the space between is an indentation of 1.
        val s = assertNotNull(model("treemap\n\"A\" \"b\": 1\n"))
        assertEquals(listOf(0, 1), s.nodes.map { it.indent })
    }

    @Test
    fun trailingWhiteSpace() {
        for (source in listOf("treemap\n\"A\": 1  ", "treemap\n\"A\": 1\n  \n", "treemap\n\"A\"  \n  \"b\": 1\n", "treemap\n\"A\": 1 \ntitle T\n")) {
            val strict = Merfolk().parse(source, ParseMode.STRICT)
            assertNull(strict.model, source)
            assertEquals(listOf("MF1841"), strict.diagnostics.map { it.code.code }, source)
            val lenient = Merfolk().parse(source, ParseMode.LENIENT)
            assertNotNull(lenient.model, source)
        }
        // Lenient: the row's own line's indentation.
        val m = assertNotNull(model("treemap\n\"A\"  \n  \"b\": 1\n", ParseMode.LENIENT))
        assertEquals(listOf(0, 2), m.nodes.map { it.indent })
    }

    @Test
    fun classDefsAsAddClassSplitsThem() {
        val m = assertNotNull(model("treemap\n\"a\": 1:::kk\nclassDef kk fill:#f00,stroke:#000\nclassDef kk color:#fff;\nclassDef ee a\\,b,c\nclassDef zz\n"))
        assertEquals(listOf("fill:#f00", "stroke:#000", "color:#fff"), m.nodes[0].styles)
        assertEquals(listOf("a,b", "c"), m.classDefs[1].styles)
        // No styles: one empty declaration, as Mermaid's split gives.
        assertEquals(listOf(""), m.classDefs[2].styles)
        // A classDef with nothing after its name takes the next line.
        val r = Merfolk().parse("treemap\nclassDef foo\n\"Lost\": 1\n\"Kept\": 2\n", ParseMode.STRICT)
        val spans = assertNotNull(r.model as? TreemapModel)
        assertEquals(listOf("Kept"), names(spans))
        assertEquals(listOf("\"Lost\": 1"), spans.classDefs[0].styles)
        assertEquals(listOf("MF2841"), r.diagnostics.map { it.code.code })
    }

    @Test
    fun statementsCompleteOnceTheNextTokenComes() {
        fun complete(source: String): List<Boolean> = Merfolk().parse(source, ParseMode.LENIENT).statements.map { it.complete }
        // The header may still become `treemap-beta`.
        assertEquals(listOf(false), complete("treemap"))
        // A section may still become a leaf; a number may grow.
        assertEquals(listOf(true, false), complete("treemap\n\"A\""))
        assertEquals(listOf(true, false), complete("treemap\n\"A\"\n"))
        assertEquals(listOf(true, false), complete("treemap\n\"A\": 1"))
        // White space at the end is a statement of its own (MF1841), cut short.
        assertEquals(listOf(true, false, false), complete("treemap\n\"A\" "))
        assertEquals(listOf(true, true, false), complete("treemap\n\"A\" \"B\""))
        // A title runs to its line's end; a classDef too, or to its `;`.
        assertEquals(listOf(true, false), complete("treemap\ntitle T"))
        assertEquals(listOf(true, true), complete("treemap\ntitle T\n"))
        assertEquals(listOf(true, true), complete("treemap\nclassDef kk fill:red;"))
        assertEquals(listOf(true, false), complete("treemap\nclassDef kk fill:red"))
        // A row the end of the input leaves undecided holds the parse: the next token on its line may
        // still complete it.
        assertTrue(Merfolk().parse("treemap\n\"A\" ", ParseMode.LENIENT).held)
        assertFalse(Merfolk().parse("treemap\n\"A\" \"B\" ", ParseMode.LENIENT).statements[1].complete.not())
    }

    @Test
    fun lenientRecoveryGoesOnFromTheNextLine() {
        // A row that ran onto the next line before failing: that line is read again.
        val m = assertNotNull(model("treemap\n\"A\":\n  \"B\": 2\n\"C\": 3\n", ParseMode.LENIENT))
        assertEquals(listOf("B", "C"), names(m))
        // A bad first token of a line is reported once, and its line skipped.
        val r = Merfolk().parse("treemap\n\"a\": 1:::\n- \"b\": 2\n\"c\": 3\n", ParseMode.LENIENT)
        assertEquals(listOf("MF1004"), r.diagnostics.map { it.code.code })
        assertEquals(listOf("c"), names(r.model as? TreemapModel))
    }

    @Test
    fun limits() {
        val many = Merfolk(Limits(maxNodes = 2)).parse("treemap\n\"a\": 1\n\"b\": 2\n\"c\": 3\n", ParseMode.LENIENT)
        assertEquals(listOf("MF3002"), many.diagnostics.map { it.code.code })
        val deep = Merfolk(Limits(maxSubgraphDepth = 2)).parse("treemap\n\"A\"\n \"B\"\n  \"C\"\n   \"d\": 1\n", ParseMode.LENIENT)
        assertEquals(listOf("MF3007"), deep.diagnostics.map { it.code.code })
        assertNull(deep.model)
    }
}
