import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// The mermaidDb stage's own rules. Same cases, in the same order, as kotlin/.../conformance/MermaidOracleTest.kt.
struct MermaidOracleTests {
    @Test func lineBreaks() {
        #expect(MermaidOracle.lineBreaks("a<br>b<BR/>c<br \t/>d") == "a\nb\nc\nd")
        #expect(MermaidOracle.lineBreaks("a<br x>b<b>") == "a<br x>b<b>")
        #expect(MermaidOracle.lineBreaks("plain") == "plain")
    }

    private let vertices =
        #"[{"id": "A", "label": "x<br>y", "labelType": "text", "shape": "square"}, {"id": "B", "label": "B", "labelType": "text", "shape": "circle"}]"#
    private let edge =
        #"{"end": "B", "id": "L_A_B_0", "label": "go", "labelType": "text", "length": 1, "start": "A", "stroke": "normal", "type": "arrow_point"}"#
    private var base: String {
        #"{"classDefs": [], "diagramType": "flowchart-v2", "direction": "LR", "edges": ["# + edge + #"], "subgraphs": [], "vertices": "# + vertices + "}"
    }

    private func compare(_ db: String) throws -> MermaidOracle.Comparison {
        guard case .flowchart(let model) = Merfolk().parse("graph LR\nA[x<br>y] -- go --> B((B))\n", mode: .strict).model else {
            throw JsonError("no flowchart model")
        }
        guard case .object(let members) = try Json.parse(db) else { throw JsonError("not an object") }
        var c = MermaidOracle.Comparison()
        try MermaidOracle.compareModel(members, model, &c)
        return c
    }

    @Test func comparesTheModelMerfolkHas() throws {
        #expect(try compare(base).problems == [])
        #expect(try compare(base.replacingOccurrences(of: "\"LR\"", with: "\"TB\"")).problems == ["direction: Mermaid TB, merfolk LR"])
        #expect(
            try compare(base.replacingOccurrences(of: "\"circle\"", with: "\"doublecircle\"")).problems
                == ["vertices[1].shape: Mermaid doublecircle, merfolk circle"]
        )
        #expect(
            try compare(base.replacingOccurrences(of: "arrow_point", with: "arrow_cross")).problems
                == ["edges[0].type: Mermaid arrow_cross, merfolk head arrow"]
        )
        #expect(try compare(base.replacingOccurrences(of: "\"length\": 1", with: "\"length\": 2")).problems == ["edges[0].length: Mermaid 2, merfolk 1"])
        #expect(try compare(base.replacingOccurrences(of: "\"go\"", with: "\"\"")).problems == ["edges[0].label: Mermaid none, merfolk \"go\""])
    }

    @Test func anythingElseMermaidRecordedIsADifference() throws {
        #expect(
            try compare(base.replacingOccurrences(of: "\"shape\": \"square\"", with: "\"shape\": \"square\", \"classes\": [\"c\"]")).problems
                == ["vertices[0].classes: not modelled by merfolk"]
        )
        #expect(
            try compare(base.replacingOccurrences(of: "\"subgraphs\": []", with: "\"subgraphs\": [{}]")).problems
                == ["subgraphs: Mermaid has 1, merfolk models none"]
        )
        #expect(
            try compare(base.replacingOccurrences(of: "{\"classDefs\"", with: "{\"accTitle\": \"t\", \"classDefs\"")).problems
                == ["accTitle: not modelled by merfolk"]
        )
    }

    @Test func labelsThatDifferAroundHtmlAreHtmlLabels() throws {
        let html = try compare(base.replacingOccurrences(of: "x<br>y", with: "x&lt;br&gt;y"))
        #expect(html.problems == ["vertices[0].label: Mermaid \"x&lt;br&gt;y\", merfolk \"x\\ny\""])
        #expect(html.htmlOnly)
        let other = try compare(base.replacingOccurrences(of: "\"label\": \"B\"", with: "\"label\": \"C\""))
        #expect(other.problems == ["vertices[1].label: Mermaid \"C\", merfolk \"B\""])
        #expect(other.htmlOnly == false)
    }

    private func category(_ source: String) -> String {
        MermaidOracle.rejectCategory(source, Merfolk().parse(source, mode: .strict).diagnostics)
    }

    @Test func rejectCategories() {
        #expect(category("graph TD\nclassDef c fill:#f00\n") == "unsupported-classDef")
        #expect(category("graph TD\nA\nstyle A fill:#f00\n") == "unsupported-style")
        #expect(category("graph TD\nA[[x]]\n") == "unsupported-shape")
        #expect(category("graph TD\nA --x B\n") == "unsupported-edge")
        #expect(category("graph TD\nA & B --> C\n") == "unsupported-node-list")
        #expect(category("graph TD\nA:::c\n") == "unsupported-class")
        #expect(category("graph TD\nA@{ shape: rect }\n") == "unsupported-shape-data")
        #expect(category("---\ntitle: t\n---\ngraph TD\nA\n") == "unsupported-frontmatter")
        #expect(category("%%{init: {}}%%\ngraph TD\nA\n") == "unsupported-directive")
        #expect(category("graph TD\nA[]\n") == "bug-rejects-valid")
    }

    private func fixture(_ pendingIn: [String], _ pendingReason: [String: String]) -> Fixtures.Fixture {
        Fixtures.Fixture(
            name: "f", dir: URL(fileURLWithPath: "."), stages: [MermaidOracle.stage], pendingIn: pendingIn, mermaid: "accept",
            mermaidException: nil, limits: Limits(), pendingReason: pendingReason
        )
    }

    @Test func aPendingFixtureRecordsItsCategoryPerLanguage() {
        let both = ["kotlin", "swift"]
        #expect(MermaidOracle.staleReason(fixture(both, ["kotlin": "unsupported-edge", "swift": "unsupported-edge"]), category: "unsupported-edge") == nil)
        #expect(MermaidOracle.staleReason(fixture(["kotlin"], ["kotlin": "unsupported-edge"]), category: "bug-model-differs") == nil)
        let other = Fixtures.language == "kotlin" ? "swift" : "kotlin"
        let ahead = fixture(both, [Fixtures.language: "unsupported-subgraph", other: "unsupported-subgraph"])
        #expect(
            MermaidOracle.staleReason(ahead, category: "bug-model-differs")
                == "pendingReason.\(Fixtures.language) is unsupported-subgraph but the category is now bug-model-differs; "
                + "run the \(Fixtures.language) regenerator and review the change"
        )
    }
}
