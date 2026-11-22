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

    private let subgraph = #"{"dir": "TD", "id": "s", "labelType": "text", "nodes": ["B", "A", "t"], "title": "x<br>y"}"#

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
                == ["edges[0].type: Mermaid arrow_cross, merfolk heads none and arrow"]
        )
        #expect(try compare(base.replacingOccurrences(of: "\"length\": 1", with: "\"length\": 2")).problems == ["edges[0].length: Mermaid 2, merfolk 1"])
        #expect(try compare(base.replacingOccurrences(of: "\"go\"", with: "\"\"")).problems == ["edges[0].label: Mermaid none, merfolk \"go\""])
        #expect(try compare(base.replacingOccurrences(of: "L_A_B_0", with: "L_A_B_2")).problems == ["edges[0].id: Mermaid \"L_A_B_2\", merfolk \"L_A_B_0\""])
        #expect(try compare(base.replacingOccurrences(of: "normal", with: "invisible")).problems == ["edges[0].stroke: Mermaid invisible, merfolk solid"])
    }

    private let markedDb = #"{"classDefs": [], "diagramType": "flowchart-v2", "direction": "LR", "edges": ["# +
        #"{"animate": true, "end": "B", "id": "e1", "interpolate": "linear", "isUserDefinedId": true, "label": "", "labelType": "text", "length": 1, "start": "A", "stroke": "dotted", "type": "double_arrow_point"}, "# +
        #"{"end": "B", "id": "L_A_B_2", "label": "", "labelType": "text", "length": 1, "start": "A", "stroke": "normal", "type": "double_arrow_cross"}, "# +
        #"{"end": "B", "id": "L_A_B_3", "label": "", "labelType": "text", "length": 1, "start": "A", "stroke": "normal", "type": "arrow_circle"}], "# +
        #""subgraphs": [], "vertices": [{"id": "A", "label": "A", "labelType": "text", "shape": null}, {"id": "B", "label": "B", "labelType": "text", "shape": null}]}"#

    private func compareMarked(_ db: String) throws -> [String] {
        let source = "graph LR\nA e1@<-.-> B\nA x--x B\nA --o B\ne1@{ animate: true, curve: linear }\n"
        guard case .flowchart(let model) = Merfolk().parse(source, mode: .strict).model else {
            throw JsonError("no flowchart model")
        }
        guard case .object(let members) = try Json.parse(db) else { throw JsonError("not an object") }
        var c = MermaidOracle.Comparison()
        try MermaidOracle.compareModel(members, model, &c)
        return c.problems
    }

    @Test func comparesEdgeMarksIdsAndData() throws {
        #expect(try compareMarked(markedDb) == [])
        #expect(
            try compareMarked(markedDb.replacingOccurrences(of: "double_arrow_cross", with: "double_arrow_circle"))
                == ["edges[1].type: Mermaid double_arrow_circle, merfolk heads cross and cross"]
        )
        #expect(
            try compareMarked(markedDb.replacingOccurrences(of: "\"isUserDefinedId\": true, ", with: ""))
                == ["edges[0].isUserDefinedId: Mermaid false, merfolk true"]
        )
        #expect(try compareMarked(markedDb.replacingOccurrences(of: "\"animate\": true, ", with: "")) == ["edges[0].animate: Mermaid false, merfolk true"])
        #expect(
            try compareMarked(markedDb.replacingOccurrences(of: "\"linear\"", with: "\"basis\""))
                == ["edges[0].interpolate: Mermaid basis, merfolk linear"]
        )
        #expect(
            try compareMarked(markedDb.replacingOccurrences(of: "\"id\": \"L_A_B_3\"", with: "\"animation\": \"fast\", \"id\": \"L_A_B_3\""))
                == ["edges[2].animation: Mermaid fast, merfolk null"]
        )
        // Values as FlowDB holds them: JavaScript's truthiness and String() decide.
        #expect(try compareMarked(markedDb.replacingOccurrences(of: "\"animate\": true", with: "\"animate\": \"yes\"")) == [])
        #expect(
            try compareMarked(markedDb.replacingOccurrences(of: "\"animate\": true", with: "\"animate\": 0"))
                == ["edges[0].animate: Mermaid false, merfolk true"]
        )
        for falsy in ["0", "false", "\"\"", "null"] {
            #expect(try compareMarked(markedDb.replacingOccurrences(of: "\"id\": \"L_A_B_3\"", with: "\"animation\": \(falsy), \"id\": \"L_A_B_3\"")) == [])
        }
        #expect(
            try compareMarked(markedDb.replacingOccurrences(of: "\"id\": \"L_A_B_3\"", with: "\"animation\": 1e+21, \"id\": \"L_A_B_3\""))
                == ["edges[2].animation: Mermaid 1e+21, merfolk null"]
        )
        #expect(
            try compareMarked(markedDb.replacingOccurrences(of: "\"linear\"", with: "[\"a\", null, \"b\"]"))
                == ["edges[0].interpolate: Mermaid a,,b, merfolk linear"]
        )
    }

    @Test func anythingElseMermaidRecordedIsADifference() throws {
        #expect(
            try compare(base.replacingOccurrences(of: "\"shape\": \"square\"", with: "\"shape\": \"square\", \"dir\": \"LR\"")).problems
                == ["vertices[0].dir: not modelled by merfolk"]
        )
        #expect(
            try compare(base.replacingOccurrences(of: "\"subgraphs\": []", with: "\"subgraphs\": [\(subgraph)]")).problems
                == ["subgraphs: Mermaid has 1, merfolk models none"]
        )
        #expect(
            try compare(base.replacingOccurrences(of: "{\"classDefs\"", with: "{\"title\": \"t\", \"classDefs\"")).problems
                == ["title: not modelled by merfolk"]
        )
    }

    @Test func comparesStylesClicksAndAccessibility() throws {
        // The model has none of them, so each one Mermaid recorded is a difference.
        #expect(
            try compare(base.replacingOccurrences(of: "\"shape\": \"square\"", with: "\"shape\": \"square\", \"classes\": [\"c\"]")).problems
                == ["vertices[0].classes: Mermaid [\"c\"], merfolk []"]
        )
        #expect(
            try compare(base.replacingOccurrences(of: "\"shape\": \"square\"", with: "\"shape\": \"square\", \"link\": \"x.html\"")).problems
                == ["vertices[0].link: Mermaid \"x.html\", merfolk none"]
        )
        #expect(
            try compare(
                base.replacingOccurrences(of: "\"type\": \"arrow_point\"", with: "\"type\": \"arrow_point\", \"style\": [\"stroke:red\", \"fill:none\"]")
            ).problems == ["edges[0].style: Mermaid [\"stroke:red\", \"fill:none\"], merfolk []"]
        )
        #expect(
            try compare(base.replacingOccurrences(of: "{\"classDefs\"", with: "{\"accTitle\": \"t\", \"classDefs\"")).problems
                == ["accTitle: Mermaid \"t\", merfolk none"]
        )
        #expect(
            try compare(
                base.replacingOccurrences(of: "\"classDefs\": []", with: "\"classDefs\": [{\"id\": \"c\", \"styles\": [\"fill:red\"], \"textStyles\": []}]")
            ).problems == ["classDefs: Mermaid has 1, merfolk 0"]
        )
        #expect(
            try compare(
                base.replacingOccurrences(of: "\"labelType\": \"text\", \"shape\": \"square\"", with: "\"labelType\": \"markdown\", \"shape\": \"square\"")
            ).problems == ["vertices[0].label: Mermaid has a Markdown string, merfolk plain text"]
        )
        // And a model that has them matches.
        guard case .flowchart(let styled) = Merfolk().parse(
            "graph LR\nA:::c --> B\nclassDef c fill:red\nstyle B stroke:blue\nlinkStyle 0 stroke:red\nclick A \"x.html\" \"tip\"\naccTitle: t\n",
            mode: .strict
        ).model else { throw JsonError("no flowchart model") }
        let db = #"""
            {"accTitle": "t", "classDefs": [{"id": "c", "styles": ["fill:red"], "textStyles": []}], "diagramType": "flowchart-v2",
            "direction": "LR", "edges": [{"end": "B", "id": "L_A_B_0", "label": "", "labelType": "text", "length": 1, "start": "A",
            "stroke": "normal", "style": ["stroke:red", "fill:none"], "type": "arrow_point"}], "subgraphs": [],
            "vertices": [{"classes": ["c", "clickable"], "id": "A", "label": "A", "labelType": "text", "link": "x.html", "shape": null,
            "tooltip": "tip"}, {"id": "B", "label": "B", "labelType": "text", "shape": null, "styles": ["stroke:blue"]}]}
            """#
        guard case .object(let members) = try Json.parse(db) else { throw JsonError("not an object") }
        var c = MermaidOracle.Comparison()
        try MermaidOracle.compareModel(members, styled, &c)
        #expect(c.problems == [])
    }

    private let cluster = MermaidOracle.Cluster(id: "s", title: "x\ny", direction: "TB", children: ["node:A", "node:B", "cluster:t"])

    private func subgraphs(_ json: String, _ clusters: [MermaidOracle.Cluster]) throws -> [String] {
        guard case .array(let items) = try Json.parse(json) else { throw JsonError("not an array") }
        var c = MermaidOracle.Comparison()
        try MermaidOracle.compareSubgraphs(items, clusters, &c)
        return c.problems
    }

    @Test func comparesSubgraphsWithClusters() throws {
        let one = "[\(subgraph)]"
        #expect(try subgraphs(one, [cluster]) == [])
        #expect(try subgraphs("[]", []) == [])
        #expect(try subgraphs(one, []) == ["subgraphs: Mermaid has 1, merfolk models none"])
        #expect(try subgraphs(one, [cluster, cluster]) == ["subgraphs: Mermaid has 1, merfolk 2"])
        #expect(try subgraphs(one.replacingOccurrences(of: "\"s\"", with: "\"r\""), [cluster]) == ["subgraphs[0].id: Mermaid \"r\", merfolk \"s\""])
        #expect(try subgraphs(one.replacingOccurrences(of: "x<br>y", with: "z"), [cluster]) == ["subgraphs[0].title: Mermaid \"z\", merfolk \"x\\ny\""])
        #expect(try subgraphs(one.replacingOccurrences(of: "\"TD\"", with: "\"LR\""), [cluster]) == ["subgraphs[0].dir: Mermaid LR, merfolk TB"])
        #expect(try subgraphs(one.replacingOccurrences(of: "\"TD\"", with: "null"), [cluster]) == ["subgraphs[0].dir: Mermaid null, merfolk TB"])
        #expect(
            try subgraphs(one.replacingOccurrences(of: "\"t\"]", with: "\"u\"]"), [cluster])
                == ["subgraphs[0].nodes: Mermaid [\"B\", \"A\", \"u\"], merfolk [\"A\", \"B\", \"t\"]"]
        )
        #expect(
            try subgraphs(one.replacingOccurrences(of: "{\"dir\"", with: "{\"classes\": [\"c\"], \"dir\""), [cluster])
                == ["subgraphs[0].classes: Mermaid [\"c\"], merfolk []"]
        )
        #expect(
            try subgraphs(one.replacingOccurrences(of: "\"text\"", with: "\"markdown\""), [cluster])
                == ["subgraphs[0].title: Mermaid has a Markdown string, merfolk plain text"]
        )
    }

    @Test func aVertexNamedLikeASubgraphIsTheCluster() throws {
        let sVertex = #"{"id": "s", "label": "s", "labelType": "text", "shape": null}"#
        let db = base.replacingOccurrences(of: "\"subgraphs\": []", with: "\"subgraphs\": [\(subgraph)]")
            .replacingOccurrences(of: "\"vertices\": [", with: "\"vertices\": [\(sVertex), ")
        #expect(try compare(db).problems == ["subgraphs: Mermaid has 1, merfolk models none"])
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
        #expect(category("graph TD\nA x-- t --> B\n") == "unsupported-edge")
        #expect(category("graph TD\nA@{ label: [x] }\n") == "unsupported-shape-data")
        #expect(category("---\ntitle: &t t\n---\ngraph TD\nA\n") == "unsupported-frontmatter")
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
