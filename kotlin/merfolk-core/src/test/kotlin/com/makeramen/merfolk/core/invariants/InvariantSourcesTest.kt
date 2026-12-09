package com.makeramen.merfolk.core.invariants

import kotlin.test.Test
import kotlin.test.assertEquals

// Pins the invariant tests' generators (InvariantSources.kt): each family's sources, at its default
// count, add up to the UTF-16 length below and hash to the FNV-1a value beside it, the same in the
// Swift twin (swift/Tests/MerfolkCoreTests/Invariants/InvariantSourcesTests.swift), so both languages test the
// same sources. The hash catches a drift the length cannot (two words of one length swapped, a list
// reordered). A change to a generator changes its pin here and there alike; the failure lists every pin. The
// phone-fit invariants' extra generators (InvariantSources.phoneFitFamilies) are pinned with them.
class InvariantSourcesTest {
    @Test
    fun theGeneratorsArePinned() {
        val actual = (InvariantSources.families + InvariantSources.phoneFitFamilies).associate { f -> f.name to pin(f.sources(f.count, 0)) }
        assertEquals(PINS, actual, "actual pins:\n" + actual.entries.joinToString("\n") { "\"${it.key}\" to \"${it.value}\"," })
    }

    @Test
    fun aLongerRunStartsWithTheSameSources() {
        for (f in InvariantSources.families + InvariantSources.phoneFitFamilies) assertEquals(f.sources(f.count).take(5), f.sources(5), f.name)
    }

    private companion object {
        /**
         * "<total UTF-16 length> <hash>": the hash FNV-1a (32 bits) over the sources' UTF-16 code
         * units in order, each source followed by the unit 0xFFFF, in unpadded lower-case hex.
         */
        fun pin(sources: List<String>): String {
            var h = 0x811c9dc5.toInt()
            var length = 0
            for (s in sources) {
                length += s.length
                for (c in s) h = (h xor c.code) * 16777619
                h = (h xor 0xFFFF) * 16777619
            }
            return "$length ${Integer.toHexString(h)}"
        }

        val PINS = mapOf(
            "flowchart" to "12828 6e53d4e0",
            "sequence" to "13559 6a9a7e17",
            "state" to "12207 5f19e082",
            "class" to "13562 3561d97b",
            "er" to "13649 27b0a544",
            "pie" to "7854 1187cd12",
            "gantt" to "17164 1f4df322",
            "mindmap" to "9463 c0cac578",
            "timeline" to "9587 c8a2dcb6",
            "gitGraph" to "9051 4c352909",
            "journey" to "10633 d34c583c",
            "quadrant" to "10885 401095d0",
            "xychart" to "7226 555a575f",
            "radar" to "9466 71d00170",
            "sankey" to "2313 b00f9c5b",
            "block" to "7923 226cfe86",
            "packet" to "5955 2ba13f2",
            "architecture" to "9768 701e56e6",
            "kanban" to "12233 62860d03",
            "requirement" to "15850 c8bf413f",
            "c4" to "14216 debaf720",
            "info" to "1991 f5135054",
            "ishikawa" to "12814 ae139614",
            "eventmodeling" to "13745 75748dd8",
            "treemap" to "11307 1ba960cb",
            "block grids" to "13428 ed4f199c",
        )
    }
}
