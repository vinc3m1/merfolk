package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Mermaid 12.2.0's detectType, as DiagramDetector ports it. Each expectation was checked with
// tools/oracle (mermaid.parse's diagramType, or its UnknownDiagramError). Same cases, in the same
// order, as swift/Tests/MerfolkCoreTests/DiagramDetectorTests.swift.
class DiagramDetectorTest {
    /** The Mermaid id, family and header word for [source], after Mermaid's preprocessing. */
    private fun detect(source: String): String {
        val src = MermaidSource(source)
        val d = DiagramDetector.detect(src.detectionText, src.text) ?: return "none"
        return d.mermaidId + " " + (d.family?.diagramType?.name ?: "-") + " " + src.text.substring(d.keywordStart, d.keywordEnd)
    }

    @Test
    fun familiesByHeader() {
        assertEquals("flowchart-v2 flowchart flowchart", detect("flowchart TD\nA"))
        assertEquals("flowchart-v2 flowchart graph", detect("graph LR\nA"))
        assertEquals("flowchart-elk flowchart flowchart-elk", detect("flowchart-elk TD\nA"))
        assertEquals("sequence sequence sequenceDiagram", detect("sequenceDiagram\nA->>B: x"))
        assertEquals("stateDiagram state stateDiagram", detect("stateDiagram\ns1 --> s2"))
        assertEquals("stateDiagram state stateDiagram-v2", detect("stateDiagram-v2\ns1 --> s2"))
        assertEquals("classDiagram class classDiagram", detect("classDiagram\nclass A"))
        assertEquals("classDiagram class classDiagram-v2", detect("classDiagram-v2\nclass A"))
        assertEquals("er er erDiagram", detect("erDiagram\nA ||--o{ B : has"))
    }

    @Test
    fun prefixesMatchAsMermaidsPatternsDo() {
        // A detector tests a prefix: the family's parser then rejects the rest of the word.
        assertEquals("sequence sequence sequenceDiagramX", detect("sequenceDiagramX\nA->>B: x"))
        assertEquals("stateDiagram state stateDiagramFoo", detect("stateDiagramFoo\ns1 --> s2"))
        assertEquals("info - information", detect("information"))
        assertEquals("pie pie piex", detect("piex"))
        assertEquals("requirement requirement requirementDiagram", detect("requirementDiagram"))
        // `\b` after the word, and case-insensitive patterns.
        assertEquals("none", detect("swimlane-beta2"))
        assertEquals("swimlane - swimlane-beta", detect("swimlane-beta"))
        assertEquals("ishikawa - Ishikawa-beta", detect("Ishikawa-beta"))
        assertEquals("railroad - RAILROAD-beta", detect("RAILROAD-beta"))
        assertEquals("cynefin - cynefin-beta:", detect("cynefin-beta:"))
        assertEquals("none", detect("cynefin-betax"))
        assertEquals("usecase - usecase-beta", detect("usecase-beta"))
        assertEquals("none", detect("flow TD\nA"))
        assertEquals("none", detect(""))
    }

    @Test
    fun whatComesBeforeTheHeader() {
        assertEquals("pie pie pie", detect("---\ntitle: x\n---\n%%{init: {\"theme\": \"dark\"}}%%\n%% c\npie\n\"a\": 1"))
        assertEquals("sequence sequence sequenceDiagram", detect("  \n%% c\nsequenceDiagram\nA->>B: x"))
        // A directive's body may run over lines: here it takes the header too.
        assertEquals("none", detect("%%{ \nflowchart TD\nA"))
        // detectType removes a second frontmatter block, so a flowchart is found (its parser then rejects it).
        assertEquals("flowchart-v2 flowchart ---", detect("---\ntitle: x\n---\n---\na: 1\n---\nflowchart TD\nA"))
        // An unclosed frontmatter is text: Mermaid's `---` diagram, which always fails.
        assertEquals("--- - ---", detect("---\nflowchart TD\nA"))
    }

    @Test
    fun mermaidsQuirks() {
        // C4's pattern anchors only its first word: C4Container anywhere makes a C4 diagram.
        assertEquals("c4 c4 flowchart", detect("flowchart TD\n  A[C4Container]"))
        // stripAnyComments runs first, so one in a comment does not count.
        assertEquals("flowchart-v2 flowchart flowchart", detect("flowchart TD\n %% C4Container\n A"))
        // `error` alone, any case, trimmed, is Mermaid's error diagram.
        assertEquals("error - Error", detect("  Error  \n"))
        assertEquals("none", detect("errors"))
    }

    @Test
    fun unsupportedFamiliesAreNamed() {
        val result = Merfolk().parse("info\n", ParseMode.LENIENT)
        assertNull(result.model)
        assertEquals(1, result.diagnostics.size)
        val d = result.diagnostics[0]
        assertEquals(DiagnosticCode.UNKNOWN_DIAGRAM_TYPE, d.code)
        assertEquals(Severity.ERROR, d.severity)
        assertEquals("Info diagrams are not supported yet (Mermaid diagram type 'info')", d.message)
        assertEquals(0, d.range.start)
        assertEquals(4, d.range.end)
        // No detector: an unknown diagram type, or an empty source; neither is called a flowchart.
        assertEquals(
            "Unknown diagram type; a diagram starts with its type, such as 'flowchart' or 'sequenceDiagram'; found 'flow TD'",
            Merfolk().parse("flow TD\nA").diagnostics[0].message,
        )
        assertEquals(
            "The source is empty; a diagram starts with its type, such as 'flowchart' or 'sequenceDiagram'",
            Merfolk().parse("  \n").diagnostics[0].message,
        )
        // Mermaid reads `graphs` as a flowchart (a prefix), whose header is then malformed.
        assertEquals("Expected a 'flowchart' or 'graph' header; found 'graphs TD'", Merfolk().parse("graphs TD\nA").diagnostics[0].message)
    }

    @Test
    fun everyMermaidDetectorHasAName() {
        assertEquals(39, DiagramDetector.MERMAID_IDS.size)
        for (id in DiagramDetector.MERMAID_IDS) {
            assertEquals(false, DiagramDetector.displayName(id).startsWith("'"), id)
        }
    }
}
