package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

// The streaming session (native architecture doc, section 7).
class StreamingSessionTest {
    private val samples = listOf(
        "flowchart TD\n  A[Start] --> B{Ok?}\n  B -->|yes| C([Done])\n  B -- no --> D((Retry))\n  D --> A\n",
        "graph LR;A-->B;B-->C;C-.->A;",
        "flowchart TD\r\n  A --> B\r\n  %% a comment\r\n  B ==> C\r\n",
        "flowchart TD\n  A\n  --> B\n  B[\"two\nlines\"] --> C\n",
        "flowchart TD\n  A[[sub]] --> B\n  B --> C\n  C[open\n  D --> E\n",
        "sequenceDiagram\n  A->>B: hi\n",
        "flowchart TD\n  A -- a label\n  --> B\n  B --- C\n",
        "flowchart RL\n  é1 --> 字 --> 😀\n",
        "flowchart TD\r  A --> B\r  B --> C\r",
        "flowchart TD\r\n  A --> B\r  B --> C\r\n",
        "flowchart TD\n  subgraph one [One]\n    a --> b\n    subgraph two\n      c\n    end\n  end b --> c\n  subgraph \"x y\"\n  direction LR\n  d\n  end\n",
        "flowchart LR;subgraph A;x;end;subgraph B;y;end;A-->B;subgraph \"p q\";z;end",
        "flowchart TD\n  subgraph S\n    endpoint --> end2\n  end\n  end\n  subgraph T\n    t\n",
    )

    private fun render(step: StreamStep): StreamRequest = (step as? StreamStep.Render)?.request ?: fail("expected a render, got $step")

    private fun ids(request: StreamRequest): List<String> {
        val model = request.model as? FlowchartModel ?: return emptyList()
        return model.nodes.map { it.elementId } + model.edges.map { it.elementId } + model.clusters.map { it.elementId }
    }

    @Test
    fun aClusterAppearsWhenItsEndCompletes() {
        val source = "flowchart TD\nsubgraph S\na --> b\nend\nc\n"
        val session = StreamingSession()
        val renders = ArrayList<StreamRequest>()
        for ((text, final) in prefixes(source)) {
            val step = session.update(text, final)
            if (step is StreamStep.Render) renders.add(step.request)
        }
        // The empty cut; the header; the subgraph line (nothing new to draw, but a new cut); the edge
        // inside, with no cluster yet; `end` once the newline after it arrives; c; the final update.
        assertEquals(
            listOf("", "flowchart TD\n", "flowchart TD\nsubgraph S\n", "flowchart TD\nsubgraph S\na --> b\n", "flowchart TD\nsubgraph S\na --> b\nend\n", source, source),
            renders.map { it.source },
        )
        assertEquals(listOf("node:a", "node:b", "edge:a->b#0"), ids(renders[3]))
        assertEquals(listOf("MF1005"), renders[3].heldBack.map { it.code.code })
        assertEquals(listOf("node:a", "node:b", "edge:a->b#0", "cluster:S"), ids(renders[4]))
        assertEquals("S", (renders[4].model as FlowchartModel).nodes[0].parent)
        assertEquals(emptyList(), renders[6].diagnostics)
    }

    @Test
    fun aNodeWhoseIdASubgraphTakesBecomesTheCluster() {
        val session = StreamingSession()
        val first = render(session.update("flowchart TD\nS --> x\nsubgraph S\na\n", false))
        assertEquals(listOf("node:S", "node:x", "node:a", "edge:S->x#0"), ids(first))
        val second = render(session.update("flowchart TD\nS --> x\nsubgraph S\na\nend\n", false))
        assertEquals(listOf("node:x", "node:a", "edge:S->x#0", "cluster:S"), ids(second))
    }

    /** Every prefix that does not split a surrogate pair, then the whole source as final. */
    private fun prefixes(source: String): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()
        for (end in 0..source.length) {
            if (end > 0 && end < source.length && Character.isHighSurrogate(source[end - 1])) continue
            out.add(source.substring(0, end) to false)
        }
        out.add(source to true)
        return out
    }

    private fun stream(source: String, fast: Boolean = true): List<StreamStep> {
        val session = StreamingSession()
        session.fastPath = fast
        return prefixes(source).map { (text, final) -> session.update(text, final) }
    }

    @Test
    fun charByCharRendersOnlyAtStatementBoundaries() {
        val source = "flowchart TD\nA-->B\nB-->C\n"
        val session = StreamingSession()
        val renders = ArrayList<StreamRequest>()
        for ((text, final) in prefixes(source)) {
            val step = session.update(text, final)
            if (step is StreamStep.Render) renders.add(step.request)
        }
        // The empty cut first; the header; each edge line; the final update.
        assertEquals(listOf("", "flowchart TD\n", "flowchart TD\nA-->B\n", source, source), renders.map { it.source })
        assertEquals(listOf(false, false, false, false, true), renders.map { it.isComplete })
        assertNull(renders[0].model)
        assertEquals(emptyList(), ids(renders[1]))
        assertEquals(listOf("node:A", "node:B", "edge:A->B#0"), ids(renders[2]))
        assertEquals(listOf("node:A", "node:B", "node:C", "edge:A->B#0", "edge:B->C#0"), ids(renders[3]))
    }

    @Test
    fun theFastPathNeverChangesTheAnswer() {
        for (source in samples) {
            val fast = stream(source, fast = true)
            val slow = stream(source, fast = false)
            assertEquals(slow.size, fast.size)
            for (i in fast.indices) {
                val a = fast[i]
                val b = slow[i]
                assertEquals(b is StreamStep.Render, a is StreamStep.Render, "$source step $i")
                if (a is StreamStep.Render && b is StreamStep.Render) assertEquals(b.request.source, a.request.source)
            }
        }
    }

    /**
     * Statements that a later character completes with no separator: held words, a header that needs
     * its next token, a trailing newline or indent the next line's first token decides, blocks a space
     * ends, a `{` the next token completes. The last update of each renders, with or without the
     * no-parse answer.
     */
    @Test
    fun heldStatementsAreParsedAgain() {
        val cases = listOf(
            listOf("block-beta\n  a", "block-beta\n  a ", "block-beta\n  a b"),
            listOf("stateDiagram-v2\nA\ndirection L\n", "stateDiagram-v2\nA\ndirection L\nx"),
            listOf("stateDiagram-v2\n    [*]", "stateDiagram-v2\n    [*] ", "stateDiagram-v2\n    [*] -"),
            listOf("erDiagram\nA\ndirection\n", "erDiagram\nA\ndirection\nx"),
            listOf("erDiagram\nA\nF direction\n    t", "erDiagram\nA\nF direction\n    tx"),
            listOf("stateDiagram-v2\nA\naccTitle\n", "stateDiagram-v2\nA\naccTitle\nx"),
            listOf("graph TD", "graph TD ", "graph TD A"),
            listOf("architecture-beta", "architecture-beta ", "architecture-beta s"),
            listOf("gitGraph:", "gitGraph: ", "gitGraph: commit"),
            listOf("pie showDat", "pie showData", "pie showData ", "pie showData t"),
            listOf("packet-beta", "packet-beta0"),
            listOf("classDiagram\n", "classDiagram\n "),
            listOf("classDiagram\n%", "classDiagram\n%%", "classDiagram\n%% "),
            listOf("classDiagram\nnamespace y", "classDiagram\nnamespace y{c"),
            listOf("mindmap\n", "mindmap\nr"),
            listOf("kanban\n  ", "kanban\n  T"),
            listOf("timeline\n  2020", "timeline\n  2020 ", "timeline\n  2020 :"),
            listOf("sequenceDiagram\nA->>B: hi\n<", "sequenceDiagram\nA->>B: hi\n</"),
            listOf("sequenceDiagram\nalt a\nA->>B: hi\nelse ,<>:-", "sequenceDiagram\nalt a\nA->>B: hi\nelse ,<>:-#"),
        )
        for (updates in cases) {
            val fast = StreamingSession()
            val slow = StreamingSession()
            slow.fastPath = false
            var last: StreamStep? = null
            for (text in updates) {
                val a = fast.update(text, false)
                val b = slow.update(text, false)
                assertEquals(StreamingShortcutSweepTest.describe(b), StreamingShortcutSweepTest.describe(a), "$updates at '$text'")
                last = a
            }
            assertTrue(last is StreamStep.Render, "$updates: the last update renders")
        }
    }

    @Test
    fun aSessionWithTheNoParseAnswerStreamsLikeOneWithout() {
        for (source in samples + "flowchart TD\nA\n--> B\n" + "stateDiagram-v2\n[*] --> A\nA --> B\n") {
            for (chunked in booleanArrayOf(false, true)) {
                val updates = StreamingShortcutSweepTest.updates(source, chunked, source.length)
                assertNull(StreamingShortcutSweepTest.firstDifference(source, updates), source)
            }
        }
    }

    @Test
    fun whileStreamingIdsOnlyGrowAndNothingIsShownOrFailedEarly() {
        for (source in samples) {
            var last: List<String> = emptyList()
            val session = StreamingSession()
            for ((text, final) in prefixes(source)) {
                val step = session.update(text, final)
                if (step !is StreamStep.Render) continue
                val r = step.request
                if (!final) {
                    assertTrue(r.diagnostics.isEmpty(), "$source: diagnostics shown while streaming")
                    assertTrue(text.startsWith(r.source))
                    val now = ids(r)
                    assertTrue(now.containsAll(last), "$source: ids lost at '${r.source}': $last -> $now")
                    last = now
                } else {
                    assertTrue(r.heldBack.isEmpty())
                    assertEquals(Merfolk().parse(source).diagnostics, r.diagnostics)
                }
            }
        }
    }

    @Test
    fun theCutParseAgreesWithTheFullParseUpToTheCut() {
        for (source in samples) {
            val session = StreamingSession()
            for ((text, final) in prefixes(source)) {
                val r = (session.update(text, final) as? StreamStep.Render)?.request ?: continue
                if (final || r.source.isEmpty()) continue
                val full = Merfolk().parse(text).statements
                val cut = r.parse.statements
                assertTrue(cut.size <= full.size)
                for (i in cut.indices) assertEquals(full[i], cut[i], "$source at '${r.source}'")
            }
        }
    }

    @Test
    fun aSwallowedBoundaryHoldsTheLastRender() {
        val session = StreamingSession()
        val a = render(session.update("flowchart TD\nA\n", false))
        assertEquals(listOf("node:A"), ids(a))
        // "A" then a line starting with a link is one statement: the cut moves back, but A stays.
        assertSame(StreamStep.Unchanged, session.update("flowchart TD\nA\n-->", false))
        assertSame(StreamStep.Unchanged, session.update("flowchart TD\nA\n--> B", false))
        session.fastPath = false
        assertSame(StreamStep.Unchanged, session.update("flowchart TD\nA\n--> B ", false))
        val b = render(session.update("flowchart TD\nA\n--> B\n", false))
        assertEquals(listOf("node:A", "node:B", "edge:A->B#0"), ids(b))
    }

    @Test
    fun anEditThatRemovesTextDrawsLess() {
        val session = StreamingSession()
        render(session.update("flowchart TD\nA --> B\nB --> C\n", false))
        val r = render(session.update("flowchart TD\nA --> B\n", false))
        assertEquals(listOf("node:A", "node:B", "edge:A->B#0"), ids(r))
    }

    /** The element ids of each render while [source] streams in one prefix at a time, then as final. */
    private fun streamedIds(source: String, ids: (DiagramModel) -> List<String>): List<List<String>> {
        val session = StreamingSession()
        val out = ArrayList<List<String>>()
        for ((text, final) in prefixes(source)) {
            val step = session.update(text, final)
            if (step is StreamStep.Render) out.add(step.request.model?.let(ids) ?: emptyList())
        }
        return out
    }

    /**
     * Until its `}` arrives, a line inside an `accDescr {` block reads as a statement of its own, and
     * the `}` then makes it part of the block: nothing after the `{` is drawn before that, so the line
     * never appears and then goes. In pie an open `accDescr {` is a lexer error that already cuts its
     * line short, unless the word follows text the lexer skips (`•accDescr`); in radar it reads as a
     * name and a brace.
     */
    @Test
    fun anOpenDescriptionHoldsBackWhatFollowsItInPieAndRadar() {
        val pie = "pie\n\"a\" : 1\n•accDescr {\n\"b\" : 2\n}\n\"c\" : 3\n"
        assertEquals(
            listOf(emptyList(), emptyList(), listOf("node:a"), listOf("node:a"), listOf("node:a", "node:c"), listOf("node:a", "node:c")),
            streamedIds(pie) { m -> (m as PieModel).sections.map { it.elementId } },
        )
        val radar = "radar-beta\naxis a, b\naccDescr {\naxis c\n}\naxis d\n"
        assertEquals(
            listOf(emptyList(), emptyList(), listOf("axis:0", "axis:1"), listOf("axis:0", "axis:1"), listOf("axis:0", "axis:1", "axis:2"), listOf("axis:0", "axis:1", "axis:2")),
            streamedIds(radar) { m -> (m as RadarModel).axes.map { it.elementId } },
        )
        // The parse of an open block is held: text appended to it without a separator is parsed again,
        // since a `}` may close it.
        assertTrue(Merfolk().parse("pie\n\"a\" : 1\naccDescr { x").held)
        assertTrue(Merfolk().parse("radar-beta\naxis a\naccDescr { x").held)
    }

    @Test
    fun theDirectionHoldsUntilTheFinalUpdate() {
        val session = StreamingSession()
        val first = render(session.update("flowchart TD\nA --> B\n", false))
        assertEquals(FlowDirection.TB, (first.model as FlowchartModel).direction)
        val rewritten = render(session.update("flowchart LR\nA --> B\nB --> C\n", false))
        assertEquals(FlowDirection.TB, (rewritten.model as FlowchartModel).direction)
        assertTrue(rewritten.directionHeld)
        assertEquals(FlowDirection.LR, (rewritten.parse.model as FlowchartModel).direction)
        val final = render(session.update("flowchart LR\nA --> B\nB --> C\n", true))
        assertEquals(FlowDirection.LR, (final.model as FlowchartModel).direction)
        assertFalse(final.directionHeld)
        // A new stream starts with its own direction.
        val next = render(session.update("flowchart BT\nX\n", false))
        assertEquals(FlowDirection.BT, (next.model as FlowchartModel).direction)
        assertFalse(next.directionHeld)
    }

    @Test
    fun problemsAreHeldBackUntilFinal() {
        val session = StreamingSession()
        val streaming = render(session.update("flowchart TD\nA@{x: [1]} --> B\nC --> D\n", false))
        assertTrue(streaming.diagnostics.isEmpty())
        assertEquals(listOf(DiagnosticCode.UNSUPPORTED_SYNTAX), streaming.heldBack.map { it.code })
        assertEquals(listOf("node:C", "node:D", "edge:C->D#0"), ids(streaming))
        val final = render(session.update("flowchart TD\nA@{x: [1]} --> B\nC --> D\n", true))
        assertEquals(listOf(DiagnosticCode.UNSUPPORTED_SYNTAX), final.diagnostics.map { it.code })
        assertTrue(final.heldBack.isEmpty())
    }

    @Test
    fun anUnfinishedTailNeverShowsItsError() {
        val session = StreamingSession()
        val r = render(session.update("flowchart TD\nA --> B\nC[unclosed", false))
        assertEquals(listOf("node:A", "node:B", "edge:A->B#0"), ids(r))
        assertTrue(r.heldBack.isEmpty())
        val fixed = render(session.update("flowchart TD\nA --> B\nC[unclosed]\n", false))
        assertEquals(listOf("node:A", "node:B", "node:C", "edge:A->B#0"), ids(fixed))
    }

    @Test
    fun anotherDiagramTypeFailsOnlyWhenFinal() {
        val session = StreamingSession()
        val r = render(session.update("venn-beta\n", false))
        assertNull(r.model)
        assertTrue(r.diagnostics.isEmpty() && r.heldBack.isEmpty())
        val final = render(session.update("venn-beta\n", true))
        assertNull(final.model)
        assertEquals(listOf(DiagnosticCode.UNKNOWN_DIAGRAM_TYPE), final.diagnostics.map { it.code })
    }

    @Test
    fun aRepeatIsUnchangedAndFinalAlwaysRendersOnce() {
        val session = StreamingSession()
        val text = "flowchart TD\nA --> B\n"
        render(session.update(text, false))
        assertSame(StreamStep.Unchanged, session.update(text, false))
        val final = render(session.update(text, true))
        assertEquals(text, final.source)
        assertSame(StreamStep.Unchanged, session.update(text, true))
        assertSame(final, session.current)
    }

    @Test
    fun aStreamOverTheLengthLimitKeepsItsLastRender() {
        val session = StreamingSession(Merfolk(Limits(maxSourceLength = 30)))
        val r = render(session.update("flowchart TD\nA --> B\n", false))
        assertSame(StreamStep.Unchanged, session.update("flowchart TD\nA --> B\nB --> C\nC --> D\n", false))
        assertSame(r, session.current)
        val final = render(session.update("flowchart TD\nA --> B\nB --> C\nC --> D\n", true))
        assertEquals(listOf(DiagnosticCode.SOURCE_TOO_LONG), final.diagnostics.map { it.code })
    }

    @Test
    fun anOversizedStreamCostsTheLimitNotItsLength() {
        // A megabyte streamed a line at a time, past a 50,000-unit limit: every update past the limit
        // holds the last render without parsing (else this is quadratic). The session's parses are counted
        // with their units: the first update's alone, whatever the stream's length. Past the limit it
        // reads nothing of the text but its length (the check before any other), so a count of what it
        // compares needs none.
        var parses = 0
        val control = Control()
        val session = StreamingSession(Merfolk()) { source ->
            parses++
            Merfolk().parse(source, control = control)
        }
        val line = "%% " + "x".repeat(96) + "\n"
        val sb = StringBuilder("flowchart TD\nA --> B\n" + line.repeat(499))
        val r = render(session.update(sb.toString(), false))
        while (sb.length < 1_000_000) {
            sb.append(line)
            val step = session.update(sb.toString(), false)
            if (sb.length > 50_000) assertSame(StreamStep.Unchanged, step)
        }
        // The first update's two parses (its text, then its cut), and nothing after.
        assertEquals(listOf(2L, 22L), listOf(parses.toLong(), control.workUsed))
        assertSame(r, session.current)
        val final = render(session.update(sb.toString(), true))
        assertEquals(listOf(DiagnosticCode.SOURCE_TOO_LONG), final.diagnostics.map { it.code })
        // An oversized stream from the start has nothing to draw, and draws its error at the end.
        val fresh = StreamingSession()
        val empty = render(fresh.update(sb.toString(), false))
        assertEquals("", empty.source)
        assertNull(empty.model)
        assertSame(StreamStep.Unchanged, fresh.update(sb.toString() + "A --> C\n", false))
    }

    @Test
    fun aTrailingCrIsNotCountedAgainstTheLimitWhileStreaming() {
        // The streaming step parses the text without a trailing CR (it may be half a CRLF), so a text
        // over the limit only by that CR is within it there, and draws its statements.
        val source = "graph TD\nA-->B\nC-->D\r"
        val session = StreamingSession(Merfolk(Limits(maxSourceLength = source.length - 1)))
        val r = render(session.update(source, false))
        assertEquals("graph TD\nA-->B\n", r.source)
        assertEquals(2, r.parse.statements.size)
        // One more unit is past the limit, CR or not.
        val over = StreamingSession(Merfolk(Limits(maxSourceLength = source.length - 2)))
        assertEquals("", render(over.update(source, false)).source)
    }

    @Test
    fun coloursComeFromTokensAndStayPutAsTheDiagramGrows() {
        val source = samples[0]
        val session = StreamingSession()
        val paints = HashMap<String, List<String>>()
        for ((text, final) in prefixes(source)) {
            val r = (session.update(text, final) as? StreamStep.Render)?.request ?: continue
            val model = r.model as? FlowchartModel ?: continue
            if (model.nodes.isEmpty()) continue
            val scene = assertNotNull(Merfolk().scene(model, TestTextMeasurer()).scene)
            val byElement = HashMap<String, ArrayList<String>>()
            fun walk(op: DrawOp, out: ArrayList<String>) {
                when (op) {
                    is DrawOp.Group -> for (child in op.ops) walk(child, out)
                    is DrawOp.Path -> out.add("${paint(op.fill)}/${paint(op.stroke?.color)}")
                    is DrawOp.Rect -> out.add("${paint(op.fill)}/${paint(op.stroke?.color)}")
                    is DrawOp.Ellipse -> out.add("${paint(op.fill)}/${paint(op.stroke?.color)}")
                    is DrawOp.Text -> out.add(paint(op.color))
                }
            }
            for (op in scene.ops) {
                op as DrawOp.Group
                walk(op, byElement.getOrPut(op.elementId) { ArrayList() })
            }
            for ((id, list) in byElement) {
                val before = paints[id]
                if (before != null) assertEquals(before, list, "$id changed colour at '${r.source}'")
                paints[id] = list
            }
        }
        assertTrue(paints.isNotEmpty())
    }

    private fun paint(c: ColorRef?): String = when (c) {
        null -> "none"
        is ColorRef.Token -> c.name
        is ColorRef.Literal -> fail("a literal colour in a v1 scene")
    }
}
