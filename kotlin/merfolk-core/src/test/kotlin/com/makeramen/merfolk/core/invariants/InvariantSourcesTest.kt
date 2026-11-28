package com.makeramen.merfolk.core.invariants

import kotlin.test.Test
import kotlin.test.assertEquals

// Pins the invariant tests' generators (InvariantSources.kt): each family's sources, at its default
// count, add up to the UTF-16 length below, the same in the Swift twin
// (swift/Tests/MerfolkCoreTests/InvariantSourcesTests.swift), so both languages test the same sources.
// A change to a generator changes its total here and there alike; the failure lists every total.
class InvariantSourcesTest {
    @Test
    fun theGeneratorsArePinned() {
        val actual = InvariantSources.families.associate { f -> f.name to f.sources(f.count).sumOf { it.length } }
        assertEquals(TOTAL_LENGTHS, actual, "actual totals:\n" + actual.entries.joinToString("\n") { "\"${it.key}\" to ${it.value}," })
    }

    @Test
    fun aLongerRunStartsWithTheSameSources() {
        for (f in InvariantSources.families) assertEquals(f.sources(f.count).take(5), f.sources(5), f.name)
    }

    private companion object {
        val TOTAL_LENGTHS = mapOf(
            "flowchart" to 15859,
            "sequence" to 13559,
            "state" to 11549,
            "class" to 13562,
            "er" to 13649,
            "pie" to 7854,
            "gantt" to 17164,
            "mindmap" to 9463,
            "timeline" to 9587,
            "gitGraph" to 9051,
            "journey" to 10633,
            "quadrant" to 10885,
            "xychart" to 7226,
            "radar" to 9466,
            "sankey" to 2313,
            "block" to 7923,
            "packet" to 5955,
            "architecture" to 9768,
            "kanban" to 12233,
            "requirement" to 15850,
            "c4" to 14216,
        )
    }
}
