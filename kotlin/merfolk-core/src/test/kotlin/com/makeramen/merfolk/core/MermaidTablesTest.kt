package com.makeramen.merfolk.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

// The generated tables match the data files both languages share (conformance/tables/, written by
// tools/oracle/tables.mjs). Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/MermaidTablesTests.swift.
class MermaidTablesTest {
    private fun table(name: String): List<String> {
        val dir = System.getProperty("merfolk.conformanceDir") ?: fail("merfolk.conformanceDir is not set; run the tests through Gradle")
        return File(File(dir, "tables"), name).readLines(Charsets.UTF_8).filter { it.isNotEmpty() && !it.startsWith("#") }
    }

    @Test
    fun configKeysMatchTheDataFile() {
        assertEquals(table("mermaid-config-keys.txt"), MermaidTables.configKeys())
        assertTrue(MermaidTables.isConfigKey("themeVariables"))
        assertTrue(MermaidTables.isConfigKey("curve"))
        assertFalse(MermaidTables.isConfigKey("config"))
        assertFalse(MermaidTables.isConfigKey("borderColorArray"))
    }

    @Test
    fun punctuationMatchesTheDataFile() {
        val ranges = ArrayList<Int>()
        for (line in table("unicode-punctuation.txt")) {
            val dots = line.indexOf("..")
            ranges.add(line.substring(0, dots).toInt(16))
            ranges.add(line.substring(dots + 2).toInt(16))
        }
        assertEquals(ranges, MermaidTables.punctuationRanges().toList())
        for (k in 0 until ranges.size / 2) {
            val first = ranges[2 * k]
            val last = ranges[2 * k + 1]
            assertTrue(MermaidTables.isPunctuationOrSymbol(first))
            assertTrue(MermaidTables.isPunctuationOrSymbol(last))
            assertFalse(MermaidTables.isPunctuationOrSymbol(first - 1))
            assertFalse(MermaidTables.isPunctuationOrSymbol(last + 1))
        }
        assertTrue(MermaidTables.isPunctuationOrSymbol(0x1F389)) // 🎉
        assertTrue(MermaidTables.isPunctuationOrSymbol(0x2192)) // →
        assertTrue(MermaidTables.isPunctuationOrSymbol(0x20AC)) // €
        assertFalse(MermaidTables.isPunctuationOrSymbol('a'.code))
    }

    @Test
    fun lettersAndNumbersMatchTheDataFile() {
        val ranges = ArrayList<Int>()
        for (line in table("unicode-letter-number.txt")) {
            val dots = line.indexOf("..")
            ranges.add(line.substring(0, dots).toInt(16))
            ranges.add(line.substring(dots + 2).toInt(16))
        }
        assertEquals(ranges, MermaidTables.letterNumberRanges().toList())
        assertTrue(MermaidTables.isLetterOrNumber('a'.code))
        assertTrue(MermaidTables.isLetterOrNumber('7'.code))
        assertTrue(MermaidTables.isLetterOrNumber(0x4E2D)) // 中
        assertFalse(MermaidTables.isLetterOrNumber('_'.code))
        assertFalse(MermaidTables.isLetterOrNumber(0xD83C)) // a surrogate
    }
}
