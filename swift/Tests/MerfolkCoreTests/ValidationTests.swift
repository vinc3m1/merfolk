import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../ValidationTest.kt.
// Merfolk.validate: the verdict, the strict verdict, Mermaid's diagram type, the merged diagnostics and
// their phases (docs/design/2026-11-29-validation.md). The JSON and text forms are pinned by the
// conformance corpus (conformance/fixtures/validate/).
struct ValidationTests {
    private func codes(_ v: Validation) -> [String] { v.diagnostics.map { $0.code.code } }

    @Test func theEightMistakes() {
        let parens = Merfolk().validate("flowchart TD\n  A[foo (bar)] --> B\n")
        #expect(parens.verdict == .fails)
        #expect(!parens.mermaidAccepts)
        #expect(parens.mermaidDiagramType == "flowchart-v2")
        #expect(codes(parens) == ["MF1003"])
        // Mermaid rejects it: an error, though lenient mode reports a warning and skips the statement.
        #expect(parens.diagnostics.first?.severity == .error)
        #expect(parens.diagnostics.first?.phase == .parse)

        let end = Merfolk().validate("flowchart TD\n  start --> end\n")
        #expect(end.verdict == .fails)
        #expect(codes(end) == ["MF1003"])

        // The subgraph is drawn without its end; Mermaid rejects it, so an error, and the verdict is unchanged.
        let subgraph = Merfolk().validate("flowchart TD\n  subgraph S\n    A --> B\n")
        #expect(subgraph.verdict == .drawsWithWarnings)
        #expect(!subgraph.mermaidAccepts)
        #expect(codes(subgraph) == ["MF1005"])
        #expect(subgraph.diagnostics.first?.severity == .error)

        let colon = Merfolk().validate("sequenceDiagram\n  Alice->>Bob hello\n")
        #expect(colon.verdict == .fails)
        #expect(colon.mermaidDiagramType == "sequence")

        let fence = Merfolk().validate("```mermaid\nflowchart TD\n  A --> B\n```\n")
        #expect(fence.verdict == .fails)
        #expect(fence.mermaidDiagramType == nil)
        #expect(codes(fence) == ["MF1001"])
        #expect(fence.diagnostics.first?.severity == .error)

        let misspelt = Merfolk().validate("flowchar TD\n  A --> B\n")
        #expect(misspelt.verdict == .fails)
        #expect(codes(misspelt) == ["MF1001"])

        // Mermaid ignores the bad directive too: information only, so it draws.
        let initDirective = Merfolk().validate("%%{init: {\"theme\": dark}}%%\nflowchart TD\n  A --> B\n")
        #expect(initDirective.verdict == .draws)
        #expect(initDirective.mermaidAccepts)
        #expect(codes(initDirective) == ["MF2008"])
        #expect(initDirective.diagnostics.first?.severity == .info)

        let smart = Merfolk().validate("flowchart TD\n  A[\u{201C}foo (bar)\u{201D}] --> B\n")
        #expect(smart.verdict == .fails)
        #expect(codes(smart) == ["MF1003"])
    }

    @Test func validDiagramsDraw() {
        for (source, type) in [
            ("sequenceDiagram\n  Alice->>Bob: hi\n  Bob-->>Alice: hello\n", "sequence"),
            ("flowchart LR\n  A[Start] --> B{Ok?}\n  B -->|yes| C[Done]\n  B -->|no| A\n", "flowchart-v2"),
            ("pie title Pets\n  \"Dogs\" : 386\n  \"Cats\" : 85\n", "pie"),
            ("graph TD\n  A --> B\n", "flowchart-v2"),
            ("stateDiagram-v2\n  [*] --> A\n", "stateDiagram"),
        ] {
            let v = Merfolk().validate(source)
            #expect(v.verdict == .draws, "\(source)")
            #expect(v.mermaidAccepts, "\(source)")
            #expect(v.mermaidDiagramType == type, "\(source)")
            #expect(codes(v) == [], "\(source)")
        }
    }

    @Test func blankAndHeaderOnlyFail() {
        let blank = Merfolk().validate("  \n")
        #expect(blank.verdict == .fails)
        #expect(codes(blank) == ["MF1001"])
        #expect(blank.mermaidDiagramType == nil)

        // Mermaid accepts a header alone and draws an empty picture; the phone shows its placeholder.
        let header = Merfolk().validate("flowchart TD\n")
        #expect(header.verdict == .fails)
        #expect(header.mermaidAccepts)
        #expect(codes(header) == ["MF5002"])
        #expect(header.diagnostics.first?.severity == .error)
        #expect(header.diagnostics.first?.range.start == 0)
    }

    @Test func lintsWarn() {
        // A closing fence alone is a node labelled ```, for Mermaid too.
        let closing = Merfolk().validate("flowchart TD\n  A --> B\n```\n")
        #expect(closing.verdict == .drawsWithWarnings)
        #expect(closing.mermaidAccepts)
        #expect(codes(closing) == ["MF5001"])
        #expect(closing.diagnostics.first?.message == "The Markdown code fence '```' is drawn as a node labelled '```'")
        #expect(closing.diagnostics.first?.range.startLine == 3)

        let icon = Merfolk().validate("flowchart TD\n  A@{ icon: \"fa:user\", label: \"User\" } --> B\n")
        #expect(icon.verdict == .drawsWithWarnings)
        #expect(codes(icon) == ["MF2009"])
        #expect(icon.diagnostics.first?.phase == .layout)
        #expect(icon.diagnostics.first?.message == "The icon 'fa:user' is not drawn: merfolk draws a box with a cross in its place")

        // Mermaid keeps a mindmap node's or a kanban card's icon and draws none either.
        let mindmap = Merfolk().validate("mindmap\n  root((Root))\n    A\n    ::icon(fa fa-book)\n")
        #expect(codes(mindmap).isEmpty)
        let kanban = Merfolk().validate("kanban\n  todo[Todo]\n    a[One]@{ icon: \"fa:user\" }\n")
        #expect(codes(kanban).isEmpty)

        // Mermaid draws a participant's icon on a box, not on a stick figure.
        let sequence = Merfolk().validate(
            "sequenceDiagram\n  participant A\n  actor B\n  A->>B: Hi\n  properties A: {\"icon\": \"@clock\"}\n  properties B: {\"icon\": \"@clock\"}\n"
        )
        #expect(sequence.diagnostics.map(\.message) == ["The icon '@clock' is not drawn: merfolk draws the participant without it"])

        // Mermaid's five built-in architecture icons are drawn; a pack's is not.
        let architecture = Merfolk().validate("architecture-beta\n  service db(database)[DB]\n  service fn(logos:aws-lambda)[Fn]\n")
        #expect(codes(architecture) == ["MF2009"])
        #expect(architecture.diagnostics.first?.range.startLine == 3)
    }

    @Test func strictAndLenientTwinsAreOne() {
        // Lenient mode keeps the label with an MF2005 warning; strict mode's MF1004 is at the same character.
        let v = Merfolk().validate("flowchart TD\n  A -. v1.2 .-> B\n")
        #expect(!v.mermaidAccepts)
        #expect(v.verdict == .drawsWithWarnings)
        #expect(codes(v) == ["MF2005"])
        #expect(v.diagnostics.first?.severity == .error)
    }

    /// Severity says what Mermaid thinks, not what lenient mode did; the verdict is the phone's.
    @Test func severityIsMermaids() {
        // Mermaid's theme derivation throws on the value: strict mode's error, lenient mode's warning.
        let theme = Merfolk().validate("%%{init: {\"themeVariables\": {\"primaryColor\": \"rgb(255 0 0 / 50%)\"}}}%%\nflowchart TD\n  A --> B\n")
        #expect(theme.verdict == .drawsWithWarnings)
        #expect(!theme.mermaidAccepts)
        #expect(codes(theme) == ["MF4001"])
        #expect(theme.diagnostics.first?.severity == .error)

        // A colour Mermaid accepts (it empties the value) and merfolk cannot use stays a warning.
        let colour = Merfolk().validate("---\nconfig:\n  themeVariables:\n    lineColor: \"rgb(255 0 0 / 50%)\"\n---\nflowchart TD\n  A --> B\n")
        #expect(colour.mermaidAccepts)
        #expect(codes(colour) == ["MF4001"])
        #expect(colour.diagnostics.first?.severity == .warning)

        // Not supported by merfolk: a warning, though strict mode stops there.
        let unsupported = Merfolk().validate("flowchart TB\n  K@{ label: \"x\" }@{ shape: card }\n")
        #expect(!unsupported.mermaidAccepts)
        #expect(codes(unsupported) == ["MF2004"])
        #expect(unsupported.diagnostics.first?.severity == .warning)

        // A statement skipped after the first: Mermaid rejects each, so each is an error.
        let two = Merfolk().validate("flowchart TD\n  A --> B\n  C[foo (bar)]\n  D[x (y)]\n")
        #expect(two.verdict == .drawsWithWarnings)
        #expect(codes(two) == ["MF1003", "MF1003"])
        for d in two.diagnostics { #expect(d.severity == .error) }
        #expect(two.toPromptText().hasPrefix("draws with warnings: the phone draws it, with the errors below; Mermaid 12.2.0 rejects it"))
    }

    /// The first line gives Mermaid's verdict only where merfolk knows it; `mermaidAccepts` is strict mode's.
    @Test func verdictLineSaysWhereMerfolkCannotTell() throws {
        func line(_ v: Validation) -> String { String(v.toPromptText().split(separator: "\n", omittingEmptySubsequences: false)[0]) }

        // A type Mermaid draws and merfolk does not read: a beta.
        let venn = Merfolk().validate("venn-beta\n  set Desirable\n  set Feasible\n")
        #expect(!venn.mermaidAccepts)
        #expect(
            line(venn)
                == "fails: the phone draws nothing; merfolk does not read this type, which Mermaid 12.2.0 draws, so it cannot say whether Mermaid accepts it (venn)"
        )
        // Mermaid's error diagram: its parse reads nothing, so Mermaid accepts it, frontmatter and all.
        let error = Merfolk().validate("error\n")
        #expect(!error.mermaidAccepts)
        #expect(line(error) == "fails: the phone draws nothing; Mermaid 12.2.0 accepts it (error)")
        #expect(line(Merfolk().validate("---\ntitle: hi\n---\n  ERROR  \n")) == "fails: the phone draws nothing; Mermaid 12.2.0 accepts it (error)")
        // A theme Mermaid computes from a colour that is not one: Mermaid rejects it before the type.
        let themed = Merfolk().validate("%%{init: {\"theme\": \"forest\", \"themeVariables\": {\"primaryColor\": \"notacolor\"}}}%%\nerror\n")
        #expect(line(themed) == "fails: the phone draws nothing; Mermaid 12.2.0 rejects it (error)")
        // Mermaid's `---` type rejects every source: frontmatter not closed, or not at the start.
        for dash in ["---\nflowchart TD\n  A --> B\n", "---\n", "---\ntitle: x\n---\n---\nflowchart TD\n"] {
            let v = Merfolk().validate(dash)
            #expect(!v.mermaidAccepts)
            #expect(line(v) == "fails: the phone draws nothing; Mermaid 12.2.0 rejects it (---)", "\(dash)")
            #expect(v.diagnostics[0].message.hasPrefix("Diagrams that start with '---' are not valid: "), "\(v.diagnostics[0].message)")
        }
        // A misspelt type, or a header alone that is not one, is Mermaid's rejection too.
        #expect(line(Merfolk().validate("flowchat TD\n  A --> B\n")) == "fails: the phone draws nothing; Mermaid 12.2.0 rejects it (no diagram type detected)")
        // Bad frontmatter before a type merfolk does not read: Mermaid rejects it before the type.
        #expect(line(Merfolk().validate("---\ntitle: [\n---\nvenn-beta\n  set A\n")).hasSuffix("; Mermaid 12.2.0 rejects it (venn)"))

        let unsupported = Merfolk().validate("flowchart TB\n  K@{ label: \"x\" }@{ shape: card }\n")
        #expect(
            line(unsupported)
                == "fails: the phone draws nothing; merfolk does not read part of it yet, so it cannot say whether Mermaid 12.2.0 accepts it (flowchart-v2)"
        )
        let limit = Merfolk(limits: try Limits(maxNodes: 1)).validate("flowchart TD\n  A --> B\n")
        #expect(
            line(limit)
                == "fails: the phone draws nothing; it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it (flowchart-v2)"
        )
        let long = Merfolk(limits: try Limits(maxSourceLength: 10)).validate("flowchart TD\n  A --> B\n")
        #expect(
            line(long)
                == "fails: the phone draws nothing; it is past merfolk's limits, so merfolk cannot say whether Mermaid 12.2.0 accepts it (diagram type not read)"
        )
    }

    /// A `;` ends a statement in Mermaid: in a message's or a note's text it cuts the text short.
    @Test func semicolonHints() {
        let message = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: Fetch the data; then wait\n  Bob-->>Alice: Done\n")
        #expect(message.verdict == .drawsWithWarnings)
        #expect(codes(message) == ["MF1003"])
        #expect(
            message.diagnostics.first?.hint
                == "A ';' ends a statement in Mermaid, so the message's text stops there; write #59; for a semicolon in the text: "
                + "Alice->>Bob: Fetch the data#59; then wait"
        )

        let note = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: hi\n  Note right of Bob: busy; try later\n")
        #expect(
            note.diagnostics.first?.hint
                == "A ';' ends a statement in Mermaid, so the note's text stops there; write #59; for a semicolon in the text: "
                + "Note right of Bob: busy#59; try later"
        )

        // Each ';' more text follows; an entity code and the last ';' are kept.
        let several = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: one; two #35; three; four;\n")
        #expect(
            several.diagnostics.first?.hint
                == "A ';' ends a statement in Mermaid, so the message's text stops there; write #59; for a semicolon in the text: "
                + "Alice->>Bob: one#59; two #35; three#59; four;"
        )
        // A line too long to give whole: the hint without it.
        let long = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: " + String(repeating: "x", count: 250) + "; y\n")
        #expect(long.diagnostics.first?.hint == "A ';' ends a statement in Mermaid, so the message's text stops there; write #59; for a semicolon in the text")

        // The fix draws; a ';' that ends a line, or one in a flowchart label, is no mistake.
        let escaped = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: Fetch the data#59; then wait\n")
        #expect(escaped.verdict == .draws)
        #expect(codes(escaped) == [])
        let nextLine = Merfolk().validate("sequenceDiagram\n  Alice->>Bob: hi;\n  Bob there\n")
        #expect(codes(nextLine) == ["MF1003"])
        #expect(nextLine.diagnostics.first?.hint == nil)
        let label = Merfolk().validate("flowchart TD\n  A[Fetch; then wait] -- yes; go --> B\n")
        #expect(label.verdict == .draws)
        #expect(codes(label) == [])
    }

    @Test func phases() throws {
        let limit = Merfolk(limits: try Limits(maxNodes: 1)).validate("flowchart TD\n  A --> B\n")
        #expect(limit.verdict == .fails)
        #expect(codes(limit) == ["MF3002"])
        #expect(limit.diagnostics.first?.phase == .limit)

        let sankey = Merfolk().validate("sankey\nA,B,10\nB,C,5\nC,A,2\nC,C,1\n")
        #expect(sankey.verdict == .drawsWithWarnings)
        #expect(sankey.mermaidAccepts)
        #expect(!sankey.diagnostics.isEmpty)
        for d in sankey.diagnostics {
            #expect(d.code.code == "MF2681")
            #expect(d.phase == .layout)
        }
    }

    /// The units a view's render uses: the lenient parse and the phone's layout on one Control, as validate charges them.
    @Test func workUsedIsTheRendersUnits() throws {
        let source = "flowchart LR\n  A[Start] --> B{Ok?}\n  B -->|yes| C[Done]\n  B -->|no| A\n"
        let v = Merfolk().validate(source)
        let control = Control(workBudget: Control.defaultWorkBudget)
        let model = try #require(Merfolk().parse(source, mode: .lenient, control: control).model)
        _ = Merfolk().scene(model, TestTextMeasurer(), .neoLite, control: control, viewport: Validator.viewport, policy: .adaptive)
        #expect(v.workUsed > 0)
        #expect(control.workUsed == v.workUsed)
        #expect(v.toJson().contains(",\"workUsed\":\(v.workUsed),\"diagnostics\":"))
        #expect(Validation("", .fails, false, .rejects, nil, []).workUsed == 0)
    }

    /// Past a quarter of the budget, the diagram draws with an `MF5003` warning: a larger one may not.
    @Test func aRenderPastAQuarterOfTheBudgetWarns() throws {
        // One class declared by a budget's five-thousandth of ids at once, each adding its 1,000
        // declarations again: a unit per declaration stored and per declaration read, about two
        // fifths of the budget.
        let ids = Control.defaultWorkBudget / 5_000
        let source =
            "flowchart TD\nclassDef " + Array(repeating: "a", count: ids).joined(separator: ",") + " "
            + Array(repeating: "x:1", count: 1_000).joined(separator: ",") + "\nA:::a\n"
        #expect(source.utf16.count <= 50_000, "\(source.utf16.count)")
        let v = Merfolk().validate(source)
        #expect(v.workUsed > Control.defaultWorkBudget / 4 && v.workUsed <= Control.defaultWorkBudget, "\(v.workUsed)")
        #expect(v.verdict == .drawsWithWarnings)
        #expect(codes(v) == ["MF5003"])
        let d = try #require(v.diagnostics.first)
        #expect(d.severity == .warning)
        #expect(d.phase == .limit)
        #expect(d.range.start == 0)
        #expect(
            d.message
                == "The diagram uses \(v.workUsed) work units, more than a quarter of the work budget of \(Control.defaultWorkBudget); a larger one like it may be too complex to draw"
        )
        #expect(d.hint == "Make the diagram smaller, or split it into several: fewer elements, links and statements, or shorter labels")
        // Well under a quarter: no warning.
        #expect(codes(Merfolk().validate("flowchart TD\n  A --> B\n")) == [])
    }

    @Test func diagramTypes() throws {
        #expect(Merfolk().validate("info\n").mermaidDiagramType == "info")
        #expect(Merfolk().validate("---\ntitle: T\n---\nclassDiagram\n  A <|-- B\n").mermaidDiagramType == "classDiagram")
        let short = try Limits(maxSourceLength: 4)
        #expect(Merfolk(limits: short).validate("flowchart TD\n  A --> B\n").mermaidDiagramType == nil)
    }

    @Test func neverTraps() {
        // Kotlin's case list has lone surrogates, which a Swift string cannot hold: U+FFFD stands in.
        for s in ["", "\u{FFFD}", "flowchart TD\n  A[\u{FFFD}] --> B", "```", "\r\r\n", "graph", "%%{init: x}%%"] {
            let v = Merfolk().validate(s)
            #expect(v.source == s)
        }
    }

    /// The views' rule: a header alone while streaming is a placeholder; complete with diagnostics, a failure.
    @Test func drawStep() throws {
        func request(_ step: StreamStep) -> StreamRequest? {
            if case .render(let r) = step { return r }
            return nil
        }
        let session = StreamingSession()
        #expect(request(session.update("flowchart TD\n  A --> B\n  C --", isComplete: false))?.drawStep == .layOut)
        #expect(request(StreamingSession().update(" \n", isComplete: true))?.drawStep == .placeholder)
        #expect(request(StreamingSession().update("flowchart TD\n  A[foo (bar)]\n", isComplete: true))?.drawStep == .fail)
        #expect(request(StreamingSession().update("flowchart TD\n", isComplete: true))?.drawStep == .placeholder)
    }

    /// The one place the Mermaid version is pinned is tools/oracle/provenance.json.
    @Test func mermaidVersionIsTheProvenanceManifest() throws {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // MerfolkCoreTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // swift
            .deletingLastPathComponent()
        let data = try Data(contentsOf: root.appendingPathComponent("tools/oracle/provenance.json"))
        let json = try JSONSerialization.jsonObject(with: data) as? [String: Any]
        let upstreams = json?["upstreams"] as? [String: Any]
        let mermaid = upstreams?["mermaid"] as? [String: Any]
        #expect(mermaid?["version"] as? String == Merfolk.mermaidVersion)
    }
}
