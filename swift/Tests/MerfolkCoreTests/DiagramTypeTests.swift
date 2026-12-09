import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../DiagramTypeTest.kt.
// DiagramType, ElementRole and DiagramSummary: one source of each family.
struct DiagramTypeTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func model(_ source: String) throws -> DiagramModel {
        guard let model = Merfolk().parse(source, mode: .lenient).model else { throw Failure(description: "no model: \(source)") }
        return model
    }

    private func scene(_ model: DiagramModel) throws -> Scene {
        guard let scene = Merfolk().scene(model, TestTextMeasurer()).scene else { throw Failure(description: "no scene") }
        return scene
    }

    @Test func everyFamilyHasItsTypeRolesAndSummary() throws {
        var failures: [String] = []
        for c in SummaryCases.cases {
            let m = try model(c.source)
            let type = m.diagramType
            if type.name != c.type { failures.append("\(c.type): type \(type.name)") }
            let s = try scene(m)
            var roles: [String] = []
            for e in s.accessibilityOrder() {
                let name = ElementRole.of(type, e.kind, e.id).name
                if !roles.contains(where: { $0.utf16.elementsEqual(name.utf16) }) { roles.append(name) }
            }
            if roles.joined(separator: " ") != c.roles { failures.append("\(c.type): roles '\(roles.joined(separator: " "))'") }
            let summary = DiagramSummary.of(type, s).text
            if summary != c.summary { failures.append("\(c.type): summary '\(summary)'") }
        }
        #expect(failures == [])
        // One case for each family of the registry.
        #expect(Set(SummaryCases.cases.map { Array($0.type.utf16) }) == Set(Families.all.map { Array($0.diagramType.name.utf16) }))
    }

    @Test func unknownNamesStayOpen() {
        let t = DiagramType("not-a-family")
        #expect(t.displayName == "Diagram")
        #expect(DiagramType("not-a-family") == t)
        #expect(ElementRole.of(t, .node, "circle:a") == ElementRole("circle"))
        #expect(ElementRole.of(t, .node, "node:a") == .node)
        #expect(ElementRole.of(t, .cluster, "cluster:a") == .subgraph)
        // An id with no colon is all prefix.
        #expect(ElementRole.of(t, .node, "plain") == ElementRole("plain"))
        #expect(ElementRole("circle").displayName == "circle")
        #expect(
            [ElementRole.edge, .subgraph, .compositeState, .rel, .slice].map(\.displayName)
                == ["connection", "group", "composite state", "relationship", "slice"]
        )
    }

    @Test func countsUseSingularAndPluralAndSkipZeros() throws {
        let s = try scene(try model("flowchart TD\n  A\n"))
        let summary = DiagramSummary.of(.flowchart, s)
        #expect(summary.text == "Flowchart, 1 node")
        #expect(summary.counts.map(\.role) == [.node])
        #expect(summary.counts.first?.count == 1)
    }
}

/// One source of each family and what it gives: its type, its roles in reading order, its summary.
enum SummaryCases {
    struct Case {
        let type: String
        let source: String
        let roles: String
        let summary: String

        init(_ type: String, _ source: String, _ roles: String, _ summary: String) {
            self.type = type
            self.source = source
            self.roles = roles
            self.summary = summary
        }
    }

    static let cases: [Case] = [
        Case("flowchart", "flowchart TD\n  A --> B\n  subgraph S\n    C\n  end\n", "node subgraph edge", "Flowchart, 3 nodes, 1 connection, 1 group"),
        Case("sequence", "sequenceDiagram\n  Alice->>Bob: Hi\n  Bob-->>Alice: Hello\n  Note over Alice: thinks\n", "participant message note", "Sequence diagram, 2 participants, 2 messages, 1 note"),
        Case("state", "stateDiagram-v2\n  [*] --> Idle\n  Idle --> Busy\n  state Busy {\n    Work\n  }\n", "state transition compositeState", "State diagram, 3 states, 2 transitions, 1 composite state"),
        Case("class", "classDiagram\n  Animal <|-- Dog\n  class Dog\n  note for Dog \"loyal\"\n", "class note link relation", "Class diagram, 2 classes, 1 relation, 1 note"),
        Case("er", "erDiagram\n  CUSTOMER ||--o{ ORDER : places\n", "entity relationship", "Entity relationship diagram, 2 entities, 1 relationship"),
        Case("pie", "pie\n  \"Dogs\" : 3\n  \"Cats\" : 2\n  \"Fish\" : 1\n", "slice", "Pie chart, 3 slices"),
        Case("gantt", "gantt\n  dateFormat YYYY-MM-DD\n  section One\n  A : a, 2024-01-01, 2d\n  B : b, after a, 1d\n", "section task", "Gantt chart, 2 tasks, 1 section"),
        Case("mindmap", "mindmap\n  root\n    a\n    b\n", "node edge", "Mindmap, 3 nodes"),
        Case("timeline", "timeline\n  section S\n  2020 : one : two\n  2021 : three\n", "section period event", "Timeline, 2 periods, 3 events, 1 section"),
        Case("gitGraph", "gitGraph\n  commit\n  branch dev\n  commit\n  checkout main\n  merge dev\n", "branch commit edge", "Git graph, 3 commits, 2 branches"),
        Case("journey", "journey\n  section Morning\n    Wake up: 3: Me\n    Coffee: 5: Me, Cat\n", "section task actor", "User journey, 2 tasks, 1 section"),
        Case("quadrant", "quadrantChart\n  x-axis Low --> High\n  y-axis Low --> High\n  A: [0.3, 0.6]\n  B: [0.7, 0.2]\n", "axis quadrant point", "Quadrant chart, 2 points"),
        Case("xychart", "xychart\n  x-axis [a, b, c]\n  bar [1, 2, 3]\n  line [3, 2, 1]\n", "axis value line", "XY chart, 3 values, 1 line"),
        Case("radar", "radar-beta\n  axis a, b, c\n  curve one{1, 2, 3}\n", "axis curve", "Radar chart, 3 axes, 1 curve"),
        Case("sankey", "sankey\n\nA,B,10\nA,C,5\n", "node link", "Sankey diagram, 3 nodes, 2 flows"),
        Case("block", "block\n  a b\n  a --> b\n", "block edge", "Block diagram, 2 blocks, 1 connection"),
        Case("packet", "packet\n  0-15: \"Source\"\n  16-31: \"Destination\"\n", "field", "Packet diagram, 2 fields"),
        Case("architecture", "architecture-beta\n  group api(cloud)[API]\n  service db(database)[DB] in api\n  service web(server)[Web] in api\n  db:L -- R:web\n", "group service edge", "Architecture diagram, 2 services, 1 connection, 1 group"),
        Case("kanban", "kanban\n  todo[To do]\n    t1[Write]\n  done[Done]\n    t2[Read]\n", "column card", "Kanban board, 2 columns, 2 cards"),
        Case("requirement", "requirementDiagram\n  requirement r1 {\n    id: 1\n    text: works\n  }\n  element e1 {\n    type: code\n  }\n  e1 - satisfies -> r1\n", "element requirement relationship", "Requirement diagram, 1 requirement, 1 element, 1 relationship"),
        Case("c4", "C4Context\n  Person(u, \"User\")\n  System_Boundary(b, \"Shop\") {\n    System(s, \"Store\")\n  }\n  Rel(u, s, \"Uses\")\n", "element boundary rel", "C4 diagram, 2 elements, 1 relationship, 1 boundary"),
        Case("info", "info\n  showInfo\n", "node", "Info diagram"),
        Case("ishikawa", "ishikawa\n  Late\n  People\n    Overslept\n  Traffic\n", "effect cause", "Ishikawa diagram, 3 causes"),
        Case(
            "eventmodeling", "eventmodeling\n  tf 01 ui CartScreen\n  tf 02 cmd AddItem\n  tf 03 evt ItemAdded\n", "swimlane frame relation",
            "Event modeling diagram, 3 frames, 3 swimlanes, 2 relations"
        ),
        Case("treemap", "treemap\n  \"Pets\"\n    \"Dogs\": 3\n    \"Cats\": 2\n", "section leaf", "Treemap, 1 section, 2 leaves"),
    ]
}
