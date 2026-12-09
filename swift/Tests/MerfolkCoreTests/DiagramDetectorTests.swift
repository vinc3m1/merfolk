@_spi(Preview) @testable import MerfolkCore
import Testing

// Mermaid 12.2.0's detectType, as DiagramDetector ports it. Each expectation was checked with
// tools/oracle (mermaid.parse's diagramType, or its UnknownDiagramError). Same cases, in the same
// order, as kotlin/merfolk-core/src/test/.../DiagramDetectorTest.kt.
struct DiagramDetectorTests {
    /// The Mermaid id, family and header word for `source`, after Mermaid's preprocessing.
    private func detect(_ source: String) -> String {
        let src = MermaidSource(Array(source.utf16))
        guard let d = DiagramDetector.detect(src.detectionText, src.text) else { return "none" }
        return d.mermaidId + " " + (d.family?.diagramType.name ?? "-") + " " + utf16String(src.text[d.keywordStart..<d.keywordEnd])
    }

    @Test func familiesByHeader() {
        #expect(detect("flowchart TD\nA") == "flowchart-v2 flowchart flowchart")
        #expect(detect("graph LR\nA") == "flowchart-v2 flowchart graph")
        #expect(detect("flowchart-elk TD\nA") == "flowchart-elk flowchart flowchart-elk")
        #expect(detect("sequenceDiagram\nA->>B: x") == "sequence sequence sequenceDiagram")
        #expect(detect("stateDiagram\ns1 --> s2") == "stateDiagram state stateDiagram")
        #expect(detect("stateDiagram-v2\ns1 --> s2") == "stateDiagram state stateDiagram-v2")
        #expect(detect("classDiagram\nclass A") == "classDiagram class classDiagram")
        #expect(detect("classDiagram-v2\nclass A") == "classDiagram class classDiagram-v2")
        #expect(detect("erDiagram\nA ||--o{ B : has") == "er er erDiagram")
    }

    @Test func prefixesMatchAsMermaidsPatternsDo() {
        // A detector tests a prefix: the family's parser then rejects the rest of the word.
        #expect(detect("sequenceDiagramX\nA->>B: x") == "sequence sequence sequenceDiagramX")
        #expect(detect("stateDiagramFoo\ns1 --> s2") == "stateDiagram state stateDiagramFoo")
        #expect(detect("information") == "info info information")
        #expect(detect("piex") == "pie pie piex")
        #expect(detect("requirementDiagram") == "requirement requirement requirementDiagram")
        // `\b` after the word, and case-insensitive patterns.
        #expect(detect("swimlane-beta2") == "none")
        #expect(detect("swimlane-beta") == "swimlane - swimlane-beta")
        #expect(detect("Ishikawa-beta") == "ishikawa ishikawa Ishikawa-beta")
        #expect(detect("RAILROAD-beta") == "railroad - RAILROAD-beta")
        #expect(detect("cynefin-beta:") == "cynefin - cynefin-beta:")
        #expect(detect("cynefin-betax") == "none")
        #expect(detect("usecase-beta") == "usecase - usecase-beta")
        #expect(detect("flow TD\nA") == "none")
        #expect(detect("") == "none")
    }

    @Test func whatComesBeforeTheHeader() {
        #expect(detect("---\ntitle: x\n---\n%%{init: {\"theme\": \"dark\"}}%%\n%% c\npie\n\"a\": 1") == "pie pie pie")
        #expect(detect("  \n%% c\nsequenceDiagram\nA->>B: x") == "sequence sequence sequenceDiagram")
        // A directive's body may run over lines: here it takes the header too.
        #expect(detect("%%{ \nflowchart TD\nA") == "none")
        // detectType removes a second frontmatter block, so a flowchart is found (its parser then rejects it).
        #expect(detect("---\ntitle: x\n---\n---\na: 1\n---\nflowchart TD\nA") == "flowchart-v2 flowchart ---")
        // An unclosed frontmatter is text: Mermaid's `---` diagram, which always fails.
        #expect(detect("---\nflowchart TD\nA") == "--- - ---")
    }

    @Test func cleanupTextRewritesAttributeQuotes() {
        // Mermaid's cleanupText, after the line endings and before anything else: in each `<tag …>`
        // (`<(\w+)([^>]*)>`), `="…"` becomes `='…'`, the frontmatter's too, every offset kept.
        // Each expectation was checked with Mermaid 12.2.0's regular expressions.
        func text(_ s: String) -> [UInt16] { MermaidSource(Array(s.utf16)).text }
        let src = MermaidSource(Array("---\r\ntitle: <b class=\"t\">T</b>\r\n---\r\nflowchart TD\r\nA[<img src=\"x\" alt=\"y\"> \"q\" <br>]\n".utf16))
        #expect(src.text == Array("flowchart TD\nA[<img src='x' alt='y'> \"q\" <br>]\n\n".utf16))
        #expect(src.quotedSource == Array("---\r\ntitle: <b class='t'>T</b>\r\n---\r\nflowchart TD\r\nA[<img src='x' alt='y'> \"q\" <br>]\n".utf16))
        // No closing quote before the tag's `>`: nothing changes. A digit or `_` is a word character;
        // `-` is not.
        #expect(text("a<b x=\"y>\"") == Array("a<b x=\"y>\"\n".utf16))
        #expect(text("<1 a=\"b\"> <_ c=\"\"d=\"e\"> <-x a=\"b\">") == Array("<1 a='b'> <_ c=''d='e'> <-x a=\"b\">\n".utf16))
        // The rewrite runs before comments are removed, so a tag may start in one and run on past it.
        #expect(text("%% <i\ngraph TD\nA[x=\"y\" >]") == Array("graph TD\nA[x='y' >]\n".utf16))
        #expect(text("graph TD\nA[\"<span style=\"color:red\">x</span>\"]") == Array("graph TD\nA[\"<span style='color:red'>x</span>\"]\n".utf16))
        let plain = Array("graph TD\nA[\"x\"]".utf16)
        #expect(MermaidSource(plain).quotedSource == plain)
    }

    @Test func mermaidsQuirks() {
        // C4's pattern anchors only its first word: C4Container anywhere makes a C4 diagram.
        #expect(detect("flowchart TD\n  A[C4Container]") == "c4 c4 flowchart")
        // stripAnyComments runs first, so one in a comment does not count.
        #expect(detect("flowchart TD\n %% C4Container\n A") == "flowchart-v2 flowchart flowchart")
        // `error` alone, any case, trimmed, is Mermaid's error diagram.
        #expect(detect("  Error  \n") == "error - Error")
        #expect(detect("errors") == "none")
    }

    @Test func unsupportedFamiliesAreNamed() throws {
        let result = Merfolk().parse("venn-beta\n", mode: .lenient)
        #expect(result.model == nil)
        #expect(result.diagnostics.count == 1)
        let d = try #require(result.diagnostics.first)
        #expect(d.code == .unknownDiagramType)
        #expect(d.severity == .error)
        #expect(d.message == "Venn diagrams are not supported yet (Mermaid diagram type 'venn')")
        #expect(d.range.start == 0)
        #expect(d.range.end == 9)
        // No detector: an unknown diagram type, or an empty source; neither is called a flowchart.
        #expect(
            Merfolk().parse("flow TD\nA").diagnostics.first?.message
                == "Unknown diagram type; a diagram starts with its type, such as 'flowchart' or 'sequenceDiagram'; found 'flow TD'"
        )
        #expect(
            Merfolk().parse("  \n").diagnostics.first?.message
                == "The source is empty; a diagram starts with its type, such as 'flowchart' or 'sequenceDiagram'"
        )
        // Mermaid reads `graphs` as a flowchart (a prefix), whose header is then malformed.
        #expect(Merfolk().parse("graphs TD\nA").diagnostics.first?.message == "Expected a 'flowchart' or 'graph' header; found 'graphs TD'")
    }

    @Test func everyMermaidDetectorHasAName() {
        #expect(DiagramDetector.mermaidIds.count == 39)
        for id in DiagramDetector.mermaidIds {
            #expect(!DiagramDetector.displayName(id).hasPrefix("'"), "\(id)")
        }
    }
}
