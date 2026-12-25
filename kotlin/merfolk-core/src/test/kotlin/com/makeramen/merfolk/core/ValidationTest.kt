package com.makeramen.merfolk.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Merfolk.validate: the verdict, the strict verdict, Mermaid's diagram type, the merged diagnostics and
// their phases (docs/design/2026-11-29-validation.md). The JSON and text forms are pinned by the
// conformance corpus (conformance/fixtures/validate/). Port changes line by line to ValidationTests.swift.
class ValidationTest {
    private fun codes(v: Validation): List<String> = v.diagnostics.map { it.code.code }

    @Test
    fun theEightMistakes() {
        val parens = Merfolk().validate("flowchart TD\n  A[foo (bar)] --> B\n")
        assertEquals(Verdict.FAILS, parens.verdict)
        assertFalse(parens.mermaidAccepts)
        assertEquals("flowchart-v2", parens.mermaidDiagramType)
        assertEquals(listOf("MF1003"), codes(parens))
        // Mermaid rejects it: an error, though lenient mode reports a warning and skips the statement.
        assertEquals(Severity.ERROR, parens.diagnostics[0].severity)
        assertEquals(DiagnosticPhase.PARSE, parens.diagnostics[0].phase)

        val end = Merfolk().validate("flowchart TD\n  start --> end\n")
        assertEquals(Verdict.FAILS, end.verdict)
        assertEquals(listOf("MF1003"), codes(end))

        // The subgraph is drawn without its end; Mermaid rejects it, so an error, and the verdict is unchanged.
        val subgraph = Merfolk().validate("flowchart TD\n  subgraph S\n    A --> B\n")
        assertEquals(Verdict.DRAWS_WITH_WARNINGS, subgraph.verdict)
        assertFalse(subgraph.mermaidAccepts)
        assertEquals(listOf("MF1005"), codes(subgraph))
        assertEquals(Severity.ERROR, subgraph.diagnostics[0].severity)

        val colon = Merfolk().validate("sequenceDiagram\n  Alice->>Bob hello\n")
        assertEquals(Verdict.FAILS, colon.verdict)
        assertEquals("sequence", colon.mermaidDiagramType)

        val fence = Merfolk().validate("```mermaid\nflowchart TD\n  A --> B\n```\n")
        assertEquals(Verdict.FAILS, fence.verdict)
        assertNull(fence.mermaidDiagramType)
        assertEquals(listOf("MF1001"), codes(fence))
        assertEquals(Severity.ERROR, fence.diagnostics[0].severity)

        val misspelt = Merfolk().validate("flowchar TD\n  A --> B\n")
        assertEquals(Verdict.FAILS, misspelt.verdict)
        assertEquals(listOf("MF1001"), codes(misspelt))

        // Mermaid ignores the bad directive too: information only, so it draws.
        val init = Merfolk().validate("%%{init: {\"theme\": dark}}%%\nflowchart TD\n  A --> B\n")
        assertEquals(Verdict.DRAWS, init.verdict)
        assertTrue(init.mermaidAccepts)
        assertEquals(listOf("MF2008"), codes(init))
        assertEquals(Severity.INFO, init.diagnostics[0].severity)

        val smart = Merfolk().validate("flowchart TD\n  A[“foo (bar)”] --> B\n")
        assertEquals(Verdict.FAILS, smart.verdict)
        assertEquals(listOf("MF1003"), codes(smart))
    }

    @Test
    fun validDiagramsDraw() {
        for ((source, type) in listOf(
            "sequenceDiagram\n  Alice->>Bob: hi\n  Bob-->>Alice: hello\n" to "sequence",
            "flowchart LR\n  A[Start] --> B{Ok?}\n  B -->|yes| C[Done]\n  B -->|no| A\n" to "flowchart-v2",
            "pie title Pets\n  \"Dogs\" : 386\n  \"Cats\" : 85\n" to "pie",
            "graph TD\n  A --> B\n" to "flowchart-v2",
            "stateDiagram-v2\n  [*] --> A\n" to "stateDiagram",
        )) {
            val v = Merfolk().validate(source)
            assertEquals(Verdict.DRAWS, v.verdict, source)
            assertTrue(v.mermaidAccepts, source)
            assertEquals(type, v.mermaidDiagramType, source)
            assertEquals(emptyList(), codes(v), source)
        }
    }

    @Test
    fun blankAndHeaderOnlyFail() {
        val blank = Merfolk().validate("  \n")
        assertEquals(Verdict.FAILS, blank.verdict)
        assertEquals(listOf("MF1001"), codes(blank))
        assertNull(blank.mermaidDiagramType)

        // Mermaid accepts a header alone and draws an empty picture; the phone shows its placeholder.
        val header = Merfolk().validate("flowchart TD\n")
        assertEquals(Verdict.FAILS, header.verdict)
        assertTrue(header.mermaidAccepts)
        assertEquals(listOf("MF5002"), codes(header))
        assertEquals(Severity.ERROR, header.diagnostics[0].severity)
        assertEquals(0, header.diagnostics[0].range.start)
    }

    @Test
    fun lintsWarn() {
        // A closing fence alone is a node labelled ```, for Mermaid too.
        val closing = Merfolk().validate("flowchart TD\n  A --> B\n```\n")
        assertEquals(Verdict.DRAWS_WITH_WARNINGS, closing.verdict)
        assertTrue(closing.mermaidAccepts)
        assertEquals(listOf("MF5001"), codes(closing))
        assertEquals("The Markdown code fence '```' is drawn as a node labelled '```'", closing.diagnostics[0].message)
        assertEquals(3, closing.diagnostics[0].range.startLine)

        val icon = Merfolk().validate("flowchart TD\n  A@{ icon: \"fa:user\", label: \"User\" } --> B\n")
        assertEquals(Verdict.DRAWS_WITH_WARNINGS, icon.verdict)
        assertEquals(listOf("MF2009"), codes(icon))
        assertEquals(DiagnosticPhase.LAYOUT, icon.diagnostics[0].phase)
        assertEquals("The icon 'fa:user' is not drawn: merfolk draws a box with a cross in its place", icon.diagnostics[0].message)

        // Mermaid keeps a mindmap node's or a kanban card's icon and draws none either.
        val mindmap = Merfolk().validate("mindmap\n  root((Root))\n    A\n    ::icon(fa fa-book)\n")
        assertEquals(emptyList(), codes(mindmap))
        val kanban = Merfolk().validate("kanban\n  todo[Todo]\n    a[One]@{ icon: \"fa:user\" }\n")
        assertEquals(emptyList(), codes(kanban))

        // Mermaid draws a participant's icon on a box, not on a stick figure.
        val sequence = Merfolk().validate(
            "sequenceDiagram\n  participant A\n  actor B\n  A->>B: Hi\n  properties A: {\"icon\": \"@clock\"}\n  properties B: {\"icon\": \"@clock\"}\n",
        )
        assertEquals(listOf("The icon '@clock' is not drawn: merfolk draws the participant without it"), sequence.diagnostics.map { it.message })

        // Mermaid's five built-in architecture icons are drawn; a pack's is not.
        val architecture = Merfolk().validate("architecture-beta\n  service db(database)[DB]\n  service fn(logos:aws-lambda)[Fn]\n")
        assertEquals(listOf("MF2009"), codes(architecture))
        assertEquals(3, architecture.diagnostics[0].range.startLine)
    }

    @Test
    fun strictAndLenientTwinsAreOne() {
        // Lenient mode keeps the label with an MF2005 warning; strict mode's MF1004 is at the same character.
        val v = Merfolk().validate("flowchart TD\n  A -. v1.2 .-> B\n")
        assertFalse(v.mermaidAccepts)
        assertEquals(Verdict.DRAWS_WITH_WARNINGS, v.verdict)
        assertEquals(listOf("MF2005"), codes(v))
        assertEquals(Severity.ERROR, v.diagnostics[0].severity)
    }

    /** Severity says what Mermaid thinks, not what lenient mode did; the verdict is the phone's. */
    @Test
    fun severityIsMermaids() {
        // Mermaid's theme derivation throws on the value: strict mode's error, lenient mode's warning.
        val theme = Merfolk().validate("%%{init: {\"themeVariables\": {\"primaryColor\": \"rgb(255 0 0 / 50%)\"}}}%%\nflowchart TD\n  A --> B\n")
        assertEquals(Verdict.DRAWS_WITH_WARNINGS, theme.verdict)
        assertFalse(theme.mermaidAccepts)
        assertEquals(listOf("MF4001"), codes(theme))
        assertEquals(Severity.ERROR, theme.diagnostics[0].severity)

        // A colour Mermaid accepts (it empties the value) and merfolk cannot use stays a warning.
        val colour = Merfolk().validate("---\nconfig:\n  themeVariables:\n    lineColor: \"rgb(255 0 0 / 50%)\"\n---\nflowchart TD\n  A --> B\n")
        assertTrue(colour.mermaidAccepts)
        assertEquals(listOf("MF4001"), codes(colour))
        assertEquals(Severity.WARNING, colour.diagnostics[0].severity)

        // Not supported by merfolk: a warning, though strict mode stops there.
        val unsupported = Merfolk().validate("flowchart TB\n  K@{ label: \"x\" }@{ shape: card }\n")
        assertFalse(unsupported.mermaidAccepts)
        assertEquals(listOf("MF2004"), codes(unsupported))
        assertEquals(Severity.WARNING, unsupported.diagnostics[0].severity)

        // A statement skipped after the first: Mermaid rejects each, so each is an error.
        val two = Merfolk().validate("flowchart TD\n  A --> B\n  C[foo (bar)]\n  D[x (y)]\n")
        assertEquals(Verdict.DRAWS_WITH_WARNINGS, two.verdict)
        assertEquals(listOf("MF1003", "MF1003"), codes(two))
        for (d in two.diagnostics) assertEquals(Severity.ERROR, d.severity)
        assertTrue(two.toPromptText().startsWith("draws with warnings: the phone draws it, with the errors below; Mermaid 12.2.0 rejects it"))
    }

    /** The first line gives Mermaid's verdict only where merfolk knows it; `mermaidAccepts` is strict mode's. */
    @Test
    fun verdictLineSaysWhereMerfolkCannotTell() {
        fun line(v: Validation): String = v.toPromptText().substringBefore('\n')

        // A type Mermaid draws and merfolk does not read: a beta.
        val venn = Merfolk().validate("venn-beta\n  set Desirable\n  set Feasible\n")
        assertFalse(venn.mermaidAccepts)
        assertEquals(
            "fails: the phone draws nothing; merfolk does not read this type, which Mermaid 12.2.0 draws, so it cannot say whether Mermaid accepts it (venn)",
            line(venn),
        )
        // Mermaid's error diagram: its parse reads nothing, so Mermaid accepts it, frontmatter and all.
        val error = Merfolk().validate("error\n")
        assertFalse(error.mermaidAccepts)
        assertEquals("fails: the phone draws nothing; Mermaid 12.2.0 accepts it (error)", line(error))
        assertEquals("fails: the phone draws nothing; Mermaid 12.2.0 accepts it (error)", line(Merfolk().validate("---\ntitle: hi\n---\n  ERROR  \n")))
        // A theme Mermaid computes from a colour that is not one: Mermaid rejects it before the type.
        val themed = Merfolk().validate("%%{init: {\"theme\": \"forest\", \"themeVariables\": {\"primaryColor\": \"notacolor\"}}}%%\nerror\n")
        assertEquals("fails: the phone draws nothing; Mermaid 12.2.0 rejects it (error)", line(themed))
        // Mermaid's `---` type rejects every source: frontmatter not closed, or not at the start.
        for (dash in listOf("---\nflowchart TD\n  A --> B\n", "---\n", "---\ntitle: x\n---\n---\nflowchart TD\n")) {
            val v = Merfolk().validate(dash)
            assertFalse(v.mermaidAccepts)
            assertEquals("fails: the phone draws nothing; Mermaid 12.2.0 rejects it (---)", line(v), dash)
            assertTrue(v.diagnostics[0].message.startsWith("Diagrams that start with '---' are not valid: "), v.diagnostics[0].message)
        }
        // A misspelt type, or a header alone that is not one, is Mermaid's rejection too.
        assertEquals("fails: the phone draws nothing; Mermaid 12.2.0 rejects it (no diagram type detected)", line(Merfolk().validate("flowchat TD\n  A --> B\n")))
        // Bad frontmatter before a type merfolk does not read: Mermaid rejects it before the type.
        assertTrue(line(Merfolk().validate("---\ntitle: [\n---\nvenn-beta\n  set A\n")).endsWith("; Mermaid 12.2.0 rejects it (venn)"))

        val unsupported = Merfolk().validate("flowchart TB\n  K@{ label: \"x\" }@{ shape: card }\n")
        assertEquals(
            "fails: the phone draws nothing; merfolk does not read part of it yet, so it cannot say whether Mermaid 12.2.0 accepts it (flowchart-v2)",
            line(unsupported),
        )
        val limit = Merfolk(Limits(maxNodes = 1)).validate("flowchart TD\n  A --> B\n")
        assertEquals(
            "fails: the phone draws nothing; it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it (flowchart-v2)",
            line(limit),
        )
        val long = Merfolk(Limits(maxSourceLength = 10)).validate("flowchart TD\n  A --> B\n")
        assertEquals(
            "fails: the phone draws nothing; it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it (diagram type not read)",
            line(long),
        )
    }

    /** A `;` ends a statement in Mermaid: in a message's or a note's text it cuts the text short. */
    @Test
    fun semicolonHints() {
        val message = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: Fetch the data; then wait\n  Bob-->>Alice: Done\n")
        assertEquals(Verdict.DRAWS_WITH_WARNINGS, message.verdict)
        assertEquals(listOf("MF1003"), codes(message))
        assertEquals(
            "A ';' ends a statement in Mermaid, so the message's text stops there; write #59; for a semicolon in the text: " +
                "Alice->>Bob: Fetch the data#59; then wait",
            message.diagnostics[0].hint,
        )

        val note = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: hi\n  Note right of Bob: busy; try later\n")
        assertEquals(
            "A ';' ends a statement in Mermaid, so the note's text stops there; write #59; for a semicolon in the text: " +
                "Note right of Bob: busy#59; try later",
            note.diagnostics[0].hint,
        )

        // Each ';' more text follows; an entity code and the last ';' are kept.
        val several = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: one; two #35; three; four;\n")
        assertEquals(
            "A ';' ends a statement in Mermaid, so the message's text stops there; write #59; for a semicolon in the text: " +
                "Alice->>Bob: one#59; two #35; three#59; four;",
            several.diagnostics[0].hint,
        )
        // A line too long to give whole: the hint without it.
        val long = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: " + "x".repeat(250) + "; y\n")
        assertEquals("A ';' ends a statement in Mermaid, so the message's text stops there; write #59; for a semicolon in the text", long.diagnostics[0].hint)

        // The fix draws; a ';' that ends a line, or one in a flowchart label, is no mistake.
        val escaped = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: Fetch the data#59; then wait\n")
        assertEquals(Verdict.DRAWS, escaped.verdict)
        assertEquals(emptyList(), codes(escaped))
        val nextLine = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: hi;\n  Bob there\n")
        assertEquals(listOf("MF1003"), codes(nextLine))
        assertNull(nextLine.diagnostics[0].hint)
        val label = Merfolk().validate("flowchart TD\n  A[Fetch; then wait] -- yes; go --> B\n")
        assertEquals(Verdict.DRAWS, label.verdict)
        assertEquals(emptyList(), codes(label))
    }

    @Test
    fun phases() {
        val limit = Merfolk(Limits(maxNodes = 1)).validate("flowchart TD\n  A --> B\n")
        assertEquals(Verdict.FAILS, limit.verdict)
        assertEquals(listOf("MF3002"), codes(limit))
        assertEquals(DiagnosticPhase.LIMIT, limit.diagnostics[0].phase)

        val sankey = Merfolk().validate("sankey\nA,B,10\nB,C,5\nC,A,2\nC,C,1\n")
        assertEquals(Verdict.DRAWS_WITH_WARNINGS, sankey.verdict)
        assertTrue(sankey.mermaidAccepts)
        assertTrue(sankey.diagnostics.isNotEmpty())
        for (d in sankey.diagnostics) {
            assertEquals("MF2681", d.code.code)
            assertEquals(DiagnosticPhase.LAYOUT, d.phase)
        }
    }

    /** The units a view's render uses: the lenient parse and the phone's layout on one Control, as validate charges them. */
    @Test
    fun workUsedIsTheRendersUnits() {
        val source = "flowchart LR\n  A[Start] --> B{Ok?}\n  B -->|yes| C[Done]\n  B -->|no| A\n"
        val v = Merfolk().validate(source)
        val control = Control(Control.DEFAULT_WORK_BUDGET)
        val model = Merfolk().parse(source, ParseMode.LENIENT, control).model
        assertTrue(model != null)
        Merfolk().scene(model, TestTextMeasurer(), Theme.NEO_LITE, control, Validator.VIEWPORT, LayoutPolicy.ADAPTIVE)
        assertTrue(v.workUsed > 0)
        assertEquals(control.workUsed, v.workUsed)
        assertTrue(v.toJson().contains(",\"workUsed\":${v.workUsed},\"diagnostics\":"), v.toJson())
        assertEquals(0L, Validation("", Verdict.FAILS, false, MermaidCheck.REJECTS, null, emptyList()).workUsed)
    }

    /** Past a quarter of the budget, the diagram draws with an `MF5003` warning: a larger one may not. */
    @Test
    fun aRenderPastAQuarterOfTheBudgetWarns() {
        // One class declared by a budget's five-thousandth of ids at once, each adding its 1,000
        // declarations again: a unit per declaration stored and per declaration read, about two
        // fifths of the budget.
        val ids = (Control.DEFAULT_WORK_BUDGET / 5_000L).toInt()
        val source = "flowchart TD\nclassDef " + List(ids) { "a" }.joinToString(",") + " " + List(1_000) { "x:1" }.joinToString(",") + "\nA:::a\n"
        assertTrue(source.length <= 50_000, "${source.length}")
        val v = Merfolk().validate(source)
        assertTrue(v.workUsed > Control.DEFAULT_WORK_BUDGET / 4 && v.workUsed <= Control.DEFAULT_WORK_BUDGET, "${v.workUsed}")
        assertEquals(Verdict.DRAWS_WITH_WARNINGS, v.verdict)
        assertEquals(listOf("MF5003"), codes(v))
        val d = v.diagnostics.single()
        assertEquals(Severity.WARNING, d.severity)
        assertEquals(DiagnosticPhase.LIMIT, d.phase)
        assertEquals(0, d.range.start)
        assertEquals(
            "The diagram uses ${v.workUsed} work units, more than a quarter of the work budget of ${Control.DEFAULT_WORK_BUDGET}; a larger one like it may be too complex to draw",
            d.message,
        )
        assertEquals("Make the diagram smaller, or split it into several: fewer elements, links and statements, or shorter labels", d.hint)
        // Well under a quarter: no warning.
        assertEquals(emptyList(), codes(Merfolk().validate("flowchart TD\n  A --> B\n")))
    }

    @Test
    fun diagramTypes() {
        assertEquals("info", Merfolk().validate("info\n").mermaidDiagramType)
        assertEquals("classDiagram", Merfolk().validate("---\ntitle: T\n---\nclassDiagram\n  A <|-- B\n").mermaidDiagramType)
        assertNull(Merfolk(Limits(maxSourceLength = 4)).validate("flowchart TD\n  A --> B\n").mermaidDiagramType)
    }

    @Test
    fun neverThrows() {
        for (s in listOf("", "\uD800", "flowchart TD\n  A[\uDC00] --> B", "```", "\r\r\n", "graph", "%%{init: x}%%")) {
            val v = Merfolk().validate(s)
            assertEquals(s, v.source)
        }
    }

    /** The views' rule: a header alone while streaming is a placeholder; complete with diagnostics, a failure. */
    @Test
    fun drawStep() {
        val session = StreamingSession()
        val partial = (session.update("flowchart TD\n  A --> B\n  C --", false) as StreamStep.Render).request
        assertEquals(DrawStep.LAY_OUT, partial.drawStep)
        val blank = (StreamingSession().update(" \n", true) as StreamStep.Render).request
        assertEquals(DrawStep.PLACEHOLDER, blank.drawStep)
        val skipped = (StreamingSession().update("flowchart TD\n  A[foo (bar)]\n", true) as StreamStep.Render).request
        assertEquals(DrawStep.FAIL, skipped.drawStep)
        val header = (StreamingSession().update("flowchart TD\n", true) as StreamStep.Render).request
        assertEquals(DrawStep.PLACEHOLDER, header.drawStep)
    }

    /** The one place the Mermaid version is pinned is tools/oracle/provenance.json. */
    @Test
    fun mermaidVersionIsTheProvenanceManifest() {
        val dir = System.getProperty("merfolk.conformanceDir") ?: return
        val text = File(dir, "../tools/oracle/provenance.json").readText(Charsets.UTF_8)
        val m = Regex("\"mermaid\"\\s*:\\s*\\{[^}]*?\"version\"\\s*:\\s*\"([^\"]+)\"").find(text)
        assertEquals(m?.groupValues?.get(1), Merfolk.MERMAID_VERSION)
    }
}
