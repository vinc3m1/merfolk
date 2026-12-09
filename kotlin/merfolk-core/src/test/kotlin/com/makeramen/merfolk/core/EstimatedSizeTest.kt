package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

// The placeholder size guess.
class EstimatedSizeTest {
    private val merfolk = Merfolk()

    @Test
    fun nothingToDrawIsZero() {
        assertEquals(EstimatedSize.ZERO, merfolk.estimatedSize(""))
        assertEquals(EstimatedSize.ZERO, merfolk.estimatedSize("flowchart TD\n"))
        assertEquals(EstimatedSize.ZERO, merfolk.estimatedSize("venn-beta\n"))
        assertEquals(EstimatedSize.ZERO, merfolk.estimatedSize("pie\n"))
    }

    @Test
    fun aChainIsOneColumnOfRanks() {
        // Three nodes, one column: 8 + 152 + 8 wide; 8 + 3 × 41.5 + 2 × 48 + 8 tall.
        assertEquals(EstimatedSize(168.0, 236.5), merfolk.estimatedSize("flowchart TD\n  A --> B --> C\n"))
        // LR swaps the axes.
        assertEquals(EstimatedSize(568.0, 57.5), merfolk.estimatedSize("flowchart LR\n  A --> B --> C\n"))
    }

    @Test
    fun labelledEdgesAddRoomBetweenRanks() {
        val plain = merfolk.estimatedSize("flowchart TD\n  A --> B\n")
        val labelled = merfolk.estimatedSize("flowchart TD\n  A -->|yes| B\n")
        assertEquals(17.5, labelled.height - plain.height)
        assertEquals(plain.width, labelled.width)
    }

    @Test
    fun manyNodesSpreadIntoColumns() {
        val text = StringBuilder("flowchart TD\n")
        for (i in 0 until 13) text.append("  n$i\n")
        // Thirteen nodes: three side by side, five ranks.
        val size = merfolk.estimatedSize(text.toString())
        assertEquals(8.0 + 3 * 152.0 + 2 * 40.0 + 8.0, size.width)
        assertEquals(8.0 + 5 * 41.5 + 4 * 48.0 + 8.0, size.height)
    }

    @Test
    fun fittingScalesDownNeverUp() {
        val natural = merfolk.estimatedSize("flowchart LR\n  A --> B --> C\n")
        assertSame(natural, natural.fitted(1000.0))
        assertSame(natural, natural.fitted(Double.POSITIVE_INFINITY))
        val half = natural.fitted(284.0)
        assertEquals(284.0, half.width)
        assertEquals(28.75, half.height)
        assertEquals(EstimatedSize.ZERO, natural.fitted(-1.0))
        assertEquals(EstimatedSize.ZERO, natural.fitted(Double.NaN))
        assertTrue(natural.fitted(0.0).height == 0.0)
        // A diagram that fits the width class as authored is only fitted: 168 wide fits w160's 203.6.
        val column = merfolk.estimatedSize("flowchart TD\n  A --> B --> C\n")
        assertEquals(column.fitted(100.0), merfolk.estimatedSize("flowchart TD\n  A --> B --> C\n", 100.0))
    }

    @Test
    fun aBoundedWidthFollowsThePlannersRungs() {
        val chain = "flowchart LR\n  A --> B --> C\n"
        // As authored 568 wide. At 440 (w440, budget 440 × 14 / 11 = 560) tight spacing fits: ranks
        // 36 apart, so 8 + 3 × 152 + 2 × 36 + 8 = 544, then fitted to 440.
        assertEquals(EstimatedSize(544.0, 57.5).fitted(440.0), merfolk.estimatedSize(chain, 440.0))
        // At 320 (w320, budget 407.3) nodes narrower than the minimum fit: labels 3.76 points over the
        // 70-point floor make it 2 points under the budget.
        val model = merfolk.parse(chain).model
        val narrow = EstimatedSize.of(model, Viewport(WidthClass.of(320.0)), LayoutPolicy.ADAPTIVE)
        assertEquals(320.0 * 14.0 / 11.0 - 2.0, narrow.width, 1e-9)
        assertEquals(57.5, narrow.height)
        // At 284 (w280, budget 356.4) even the floor (8 + 3 × 102 + 2 × 36 + 8 = 394) is too wide, so
        // only running down fits: TB with tight spacing.
        assertEquals(EstimatedSize(168.0, 8.0 + 3 * 41.5 + 2 * 36.0 + 8.0), merfolk.estimatedSize(chain, 284.0))
        // RL runs bottom to top, the same size.
        assertEquals(merfolk.estimatedSize(chain, 284.0), merfolk.estimatedSize("flowchart RL\n  A --> B --> C\n", 284.0))
        // Unbounded, or as authored: the natural guess.
        assertEquals(EstimatedSize(568.0, 57.5), EstimatedSize.of(model, Viewport.UNBOUNDED, LayoutPolicy.ADAPTIVE))
        assertEquals(EstimatedSize(568.0, 57.5), EstimatedSize.of(model, Viewport(WidthClass.of(284.0)), LayoutPolicy.AS_AUTHORED))
        // A smaller readable size leaves more room: at 284 with 6-point text (budget 653.3) it fits as authored.
        assertEquals(EstimatedSize(568.0, 57.5), EstimatedSize.of(model, Viewport(WidthClass.of(284.0), 6.0), LayoutPolicy.ADAPTIVE))
    }

    @Test
    fun aDiagramThePlannerWouldNotTurnKeepsItsDirection() {
        // A TB diagram never turns: 13 nodes three across, 536 wide as authored, 512 tight, 362 with
        // nodes at the floor, still too wide at 284, so that narrowest guess is kept.
        val text = StringBuilder("flowchart TD\n")
        for (i in 0 until 13) text.append("  n$i\n")
        assertEquals(EstimatedSize(8.0 + 3 * 102.0 + 2 * 20.0 + 8.0, 8.0 + 5 * 41.5 + 4 * 36.0 + 8.0).fitted(284.0), merfolk.estimatedSize(text.toString(), 284.0))
        // An edge into a subgraph with its own direction: the subgraph is drawn as the top level, so
        // the planner never turns the diagram; the guess stays across, as narrow as it gets.
        val crossed = "flowchart LR\n  subgraph S\n    direction TB\n    a --> b\n  end\n  x --> a\n"
        assertEquals(EstimatedSize(8.0 + 3 * 102.0 + 2 * 36.0 + 8.0, 57.5).fitted(284.0), merfolk.estimatedSize(crossed, 284.0))
    }

    // The guess from the text alone (list defaults design, section 1). The same values in
    // EstimatedSizeTests.swift: the two cores agree to the bit.

    @Test
    fun aTextWithNoStatementGuessesNothing() {
        assertEquals(EstimatedSize.ZERO, EstimatedSize.ofText(""))
        assertEquals(EstimatedSize.ZERO, EstimatedSize.ofText("flowchart TD\n"))
        assertEquals(EstimatedSize.ZERO, EstimatedSize.ofText("\n  \n%% a comment\nsequenceDiagram\n  %% only a comment\n"))
        assertEquals(EstimatedSize.ZERO, EstimatedSize.ofText("graph TD;"))
    }

    @Test
    fun theTextGuessIsTheTypesBasePlusSoMuchPerStatement() {
        // flowchart: 128 + 20 a statement; sequence: 112 + 34; pie: 352 + 11; any other word: 84 + 24.
        assertEquals(EstimatedSize(320.0, 168.0), EstimatedSize.ofText("flowchart TD\n  A --> B\n  B --> C\n"))
        assertEquals(EstimatedSize(320.0, 146.0), EstimatedSize.ofText("sequenceDiagram\n  A->>B: hi\n"))
        assertEquals(EstimatedSize(320.0, 363.0), EstimatedSize.ofText("pie\r\n  \"a\" : 1\r\n"))
        assertEquals(EstimatedSize(320.0, 108.0), EstimatedSize.ofText("zenuml\n  a\n"))
        // The header's word without regard to ASCII case, up to the first character that is not a letter, digit or '-'.
        assertEquals(EstimatedSize(320.0, 146.0), EstimatedSize.ofText("SEQUENCEDIAGRAM\n  A->>B: hi\n"))
        assertEquals(EstimatedSize(320.0, 116.0), EstimatedSize.ofText("stateDiagram-v2\n  [*] --> A\n  A --> [*]\n"))
        assertEquals(EstimatedSize(320.0, 108.0), EstimatedSize.ofText("stateDiagram-v3\n  [*] --> A\n"))
    }

    @Test
    fun theTextGuessSkipsFrontmatterDirectivesCommentsAndBlankLines() {
        val source = "\n---\ntitle: Hello\nconfig:\n  theme: dark\n---\n%%{init: {\"theme\": \"dark\"}}%%\n%% a comment\n" +
            "sequenceDiagram\n\n  A->>B: hi\n  %% a note to self\n\t B->>A: ok \n"
        assertEquals(EstimatedSize(320.0, 180.0), EstimatedSize.ofText(source))
        // A `---` that is not first is a statement, not frontmatter.
        assertEquals(EstimatedSize(320.0, 168.0), EstimatedSize.ofText("flowchart TD\n---\n  A --> B\n"))
    }

    @Test
    fun eachPartAfterASemicolonIsAStatement() {
        assertEquals(EstimatedSize(320.0, 168.0), EstimatedSize.ofText("graph TD; A-->B; B-->C;"))
        assertEquals(EstimatedSize(320.0, 168.0), EstimatedSize.ofText("flowchart TD\n  A-->B; B-->C ;  \n"))
        assertEquals(EstimatedSize(320.0, 188.0), EstimatedSize.ofText("flowchart TD\n  A-->B;; B-->C; C-->D\n"))
    }

    /**
     * What the guess costs a row's first frame on the main thread, counted rather than timed
     * (docs/testing.md, "Worst-case inputs"): the UTF-16 units it reads, each about twice (the line, then
     * its parts), of at most the scan's 8,192, so the core's longest source costs what one at the scan's
     * limit does. The sources of Android's `TextEstimateDeviceTest` and iOS's `RowHeightTests` (which
     * counts the UTF-8 bytes Swift reads).
     */
    @Test
    fun theGuessReadsAtMostTheScanWhateverTheSource() {
        fun lines(header: String, line: String, units: Int): String {
            val sb = StringBuilder(header)
            var i = 0
            while (sb.length < units) sb.append(line.replace("#", (i++).toString()))
            return sb.toString()
        }
        val sources = listOf(
            lines("flowchart TD\n", "  n#[Step #] --> n#b[Next #]\n", 360),
            lines("sequenceDiagram\n", "  Alice->>Bob: message number #\n", 8_192),
            lines("sequenceDiagram\n", "  Alice->>Bob: message number #\n", 50_000),
            lines("sequenceDiagram\n", "  Алиса->>Боб: сообщение номер #\n", 50_000),
        )
        assertEquals(listOf(774, 16_890, 16_890, 16_876), sources.map { EstimatedSize.textReads(it) })
    }

    @Test
    fun aLongTextIsReadOnlyInPartAndItsStatementsScaled() {
        // 16 units of header, then lines of 11: the scan of 8,192 units ends inside line 744.
        val text = StringBuilder("sequenceDiagram\n")
        repeat(2000) { text.append("  A->>B: m\n") }
        val length = text.length.toLong()
        assertEquals(22016L, length)
        assertEquals(EstimatedSize(320.0, 112.0 + 34.0 * (744L * length / 8192L)), EstimatedSize.ofText(text.toString()))
        // Past 100,000 units the length counts as 100,000: the core rejects the source anyway.
        repeat(10000) { text.append("  A->>B: m\n") }
        assertEquals(EstimatedSize(320.0, 112.0 + 34.0 * (744L * 100_000L / 8192L)), EstimatedSize.ofText(text.toString()))
        // Not ASCII, in UTF-16 units: 22 of header and comment, then lines of 12 (one Cyrillic letter each
        // side, an emoji of 2 units). The scan's last unit is the emoji's first, in line 681.
        val wide = StringBuilder("sequenceDiagram\n%% ab\n")
        repeat(2000) { wide.append("  А->>Б: 😀\n") }
        assertEquals(24022, wide.length)
        assertEquals(EstimatedSize(320.0, 112.0 + 34.0 * (681L * 24022L / 8192L)), EstimatedSize.ofText(wide.toString()))
    }
}
