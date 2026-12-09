package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The ER scene, where a fixture alone would not say what is wrong. Same cases, in the same order, as
// swift/Tests/MerfolkCoreTests/Families/Er/ErSceneTests.swift.
class ErSceneTest {
    private fun scene(source: String): Scene {
        val model = assertNotNull(Merfolk().parse(source).model)
        return assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = Viewport.UNBOUNDED, policy = LayoutPolicy.ADAPTIVE).scene)
    }

    @Test
    fun aDirectionTheLayoutDropsMovesNoSelfRelationship() {
        // A relationship crosses subgraph S's border, so the layout drops S's `direction LR` (Mermaid's
        // rule): NODE is sized for its self-relationships and they are drawn as if S had no direction,
        // out of NODE's side, one band each along its height.
        val body = "NODE ||--o{ NODE : \"a\"\nNODE ||--o{ NODE : \"b\"\nNODE ||--o{ NODE : \"c\"\nend\nNODE ||--|| OTHER : uses\n"
        val crossed = scene("erDiagram\nsubgraph S\ndirection LR\n$body")
        val plain = scene("erDiagram\nsubgraph S\n$body")
        assertEquals(plain.elements.map { it.id to it.bounds }, crossed.elements.map { it.id to it.bounds })
        assertEquals(plain.elements.map { it.id to it.labelBounds }, crossed.elements.map { it.id to it.labelBounds })
        val node = crossed.elements.first { it.id == "node:NODE" }.bounds
        val labels = crossed.elements.filter { it.id.startsWith("edge:NODE--NODE") }.map { assertNotNull(it.labelBounds) }
        assertEquals(3, labels.size)
        for (k in labels.indices) {
            val l = labels[k]
            assertTrue(l.x > node.x + node.width, "loop $k's label $l is not beside $node")
            assertTrue(l.y >= node.y && l.y + l.height <= node.y + node.height, "loop $k's label $l is not along $node")
            if (k > 0) assertTrue(labels[k - 1].y + labels[k - 1].height <= l.y, "loop $k's label $l overlaps ${labels[k - 1]}")
        }
    }

    @Test
    fun theErSettingsSizeTheBoxesAsErBoxDoes() {
        // `er.diagramPadding` pads a box without attributes on each side and 1.5 times that above and
        // below; `er.minEntityWidth` is its least width; `er.entityPadding`, times 1.25 for an entity with
        // attributes, is added to each row.
        val body = "erDiagram\n  A ||--o{ B : has\n  A {\n    string name\n  }\n"
        val plain = scene(body)
        val padded = scene("---\nconfig:\n  er:\n    diagramPadding: 30\n    entityPadding: 25\n    minEntityWidth: 0\n---\n$body")
        val b = plain.elements.first { it.id == "node:B" }.bounds
        val pb = padded.elements.first { it.id == "node:B" }.bounds
        // B is "B" alone: at least 100 wide by default; 0 lets it be its name plus twice 30.
        assertEquals(100.0, b.width)
        assertTrue(pb.width < b.width, "${pb.width} is not narrower than ${b.width}")
        assertEquals(b.height + 2.0 * 1.5 * 10.0, pb.height)
        val a = plain.elements.first { it.id == "node:A" }.bounds
        val pa = padded.elements.first { it.id == "node:A" }.bounds
        // A's header and its one row each 1.25 times 10 taller.
        assertEquals(a.height + 25.0, pa.height)
    }

    @Test
    fun theErSpacingIsMerfolksWhenZero() {
        // Mermaid's `er.nodeSpacing || 140` and `er.rankSpacing || 80`: 0 is unset, so merfolk's own.
        val body = "erDiagram\n  A ||--o{ B : has\n  A ||--o{ C : has\n"
        val plain = scene(body)
        val zero = scene("%%{init: {\"er\": {\"nodeSpacing\": 0, \"rankSpacing\": 0}}}%%\n$body")
        assertEquals(plain.elements.map { it.bounds }, zero.elements.map { it.bounds })
        val wide = scene("%%{init: {\"er\": {\"nodeSpacing\": 300, \"rankSpacing\": 200}}}%%\n$body")
        fun gap(s: Scene): Double {
            val b = s.elements.first { it.id == "node:B" }.bounds
            val c = s.elements.first { it.id == "node:C" }.bounds
            return if (b.x < c.x) c.x - (b.x + b.width) else b.x - (c.x + c.width)
        }
        assertTrue(gap(wide) >= 300.0, "B and C are ${gap(wide)} apart")
        val a = wide.elements.first { it.id == "node:A" }.bounds
        val b = wide.elements.first { it.id == "node:B" }.bounds
        assertTrue(b.y - (a.y + a.height) >= 200.0, "the ranks are ${b.y - (a.y + a.height)} apart")
    }

    @Test
    fun subgraphsThatListEachOtherNestNoDeeperThanTheLimit() {
        // A subgraph that lists another one holds it (fuzzing found 65 in a chain, which the layout
        // refused). Chains, rings, and a ring with a chain under it, around a limit of 4: the `end`
        // that would nest a chain deeper is MF3007, and what is drawn is nested no deeper. A ring may
        // stop sooner: its nesting is counted from the subgraphs that list each other, and the scene
        // breaks it where it comes to it.
        val limit = 4
        val merfolk = Merfolk(Limits(maxSubgraphDepth = limit))
        for (n in 1..limit + 2) {
            val chain = StringBuilder("erDiagram\nsubgraph s1\nx\nend\n")
            for (k in 2..n) chain.append("subgraph s$k\ns${k - 1}\nend\n")
            // s1 lists the last one, which is defined after it: the ring is n subgraphs long.
            val ring = StringBuilder("erDiagram\nsubgraph s1\nx\ns$n\nend\n")
            for (k in 2..n) ring.append("subgraph s$k\ns${k - 1}\nend\n")
            val tail = StringBuilder("erDiagram\nsubgraph t1\nx\nend\n")
            for (k in 2..n) tail.append("subgraph t$k\nt${k - 1}\nend\n")
            tail.append("subgraph r1\nt$n\nr2\nend\nsubgraph r2\nr1\nend\n")
            for ((source, deep) in listOf(chain.toString() to (n > limit), ring.toString() to null, tail.toString() to null)) {
                val parsed = merfolk.parse(source)
                val tooDeep = parsed.diagnostics.any { it.code == DiagnosticCode.SUBGRAPHS_TOO_DEEP }
                if (deep != null) assertEquals(deep, tooDeep, "$source: ${parsed.diagnostics.map { it.message }}")
                val result = merfolk.scene(assertNotNull(parsed.model), TestTextMeasurer())
                val scene = assertNotNull(result.scene, "$source: ${result.diagnostics.map { it.message }}")
                val parent = scene.elements.associate { it.id to it.parent }
                for (el in scene.elements) {
                    var depth = 0
                    var p = el.parent
                    while (p != null && depth <= limit) {
                        depth++
                        p = parent[p]
                    }
                    assertTrue(depth <= limit, "$source: ${el.id} is in more than $limit subgraphs")
                }
            }
        }
    }
}
