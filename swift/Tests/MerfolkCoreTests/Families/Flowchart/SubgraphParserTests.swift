import Testing
@_spi(Preview) @testable import MerfolkCore

// Subgraphs in the parser: Mermaid 12.2.0's FlowDB.addSubGraph rules. The conformance fixtures in
// flowchart-subgraph/ pin the same rules against Mermaid's own database; these cover the corners.
// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/flowchart/SubgraphParserTest.kt.
struct SubgraphParserTests {
    private struct Missing: Error, CustomStringConvertible {
        let description: String
    }

    private func lenient(_ source: String, _ limits: Limits = Limits()) -> ParseResult {
        Merfolk(limits: limits).parse(source, mode: .lenient)
    }

    private func strict(_ source: String, _ limits: Limits = Limits()) -> ParseResult {
        Merfolk(limits: limits).parse(source, mode: .strict)
    }

    private func model(_ result: ParseResult) throws -> FlowchartModel {
        if case .flowchart(let m) = result.model { return m }
        throw Missing(description: "expected a flowchart model, got nil (\(result.diagnostics))")
    }

    private func codes(_ result: ParseResult) -> [String] { result.diagnostics.map(\.code.code) }

    private func cluster(_ m: FlowchartModel, _ id: String) throws -> FlowCluster {
        if let c = m.clusters.first(where: { $0.id.utf16.elementsEqual(id.utf16) }) { return c }
        throw Missing(description: "no cluster \(id) in \(m.clusters)")
    }

    private func parentOf(_ m: FlowchartModel, _ nodeId: String) throws -> String? {
        if let n = m.nodes.first(where: { $0.id.utf16.elementsEqual(nodeId.utf16) }) { return n.parent }
        throw Missing(description: "no node \(nodeId)")
    }

    private struct Pair: Equatable {
        let from: String
        let to: String
    }

    private func ends(_ m: FlowchartModel) -> [Pair] { m.edges.map { Pair(from: $0.from, to: $0.to) } }

    @Test func idsAndTitles() throws {
        let m = try model(strict("graph TD\nsubgraph A\nend\nsubgraph B [Title b]\nend\nsubgraph C[\"Quoted\"]\nend\nsubgraph two words\nend\nsubgraph \"q\"\nend\nsubgraph D \nend"))
        #expect(m.clusters.map(\.id) == ["A", "B", "C", "subGraph3", "q", "subGraph5"])
        #expect(m.clusters.map(\.title) == ["A", "Title b", "Quoted", "two words", "q", "D"])
        #expect(m.clusters.prefix(2).map(\.elementId) == ["cluster:A", "cluster:B"])
        // The id before brackets keeps its inner white space.
        #expect(try model(strict("graph TD\nsubgraph A B[T]\nend")).clusters[0].id == "A B")
        // <br> in a title is a line break.
        #expect(try model(strict("graph TD\nsubgraph A[a<br/>b]\nend")).clusters[0].title == "a\nb")
        // Made-up ids count closed blocks, inner first.
        let nested = try model(strict("graph TD\nsubgraph \"o o\"\nsubgraph \"i i\"\nend\nend"))
        #expect(nested.clusters.map(\.id) == ["subGraph0", "subGraph1"])
        #expect(nested.clusters[0].parent == "subGraph1")
    }

    @Test func theInnermostSubgraphThatListsANodeOwnsIt() throws {
        let m = try model(strict("graph TD\na\nsubgraph P\na\nb\nsubgraph C\nb\nend\nend\nsubgraph Q\na\nq\nend"))
        #expect(try parentOf(m, "a") == "P")
        #expect(try parentOf(m, "b") == "C")
        #expect(try parentOf(m, "q") == "Q")
        #expect(try cluster(m, "P").children == ["node:a", "cluster:C"])
        #expect(try cluster(m, "Q").children == ["node:q"])
        #expect(m.clusters.map(\.id) == ["C", "P", "Q"])
    }

    @Test func childrenAreInOrderOfFirstMention() throws {
        let m = try model(strict("graph TD\nsubgraph S\na --> b\nb --> c\nsubgraph T\nt\nend\nd --> a\nend"))
        #expect(try cluster(m, "S").children == ["node:a", "node:b", "node:c", "cluster:T", "node:d"])
    }

    @Test func aNodeWithASubgraphsIdIsTheCluster() throws {
        let m = try model(strict("graph TD\nS[Hello] --> x\nsubgraph S\na\nend\ny --> S"))
        #expect(m.nodes.map(\.id) == ["x", "a", "y"])
        #expect(ends(m) == [Pair(from: "S", to: "x"), Pair(from: "y", to: "S")])
        #expect(try cluster(m, "S").title == "S")
        // A subgraph that lists its own id lists nothing.
        #expect(try model(strict("graph TD\nsubgraph S\nS\nend")).clusters[0].children == [])
    }

    @Test func aSubgraphListedByIdMovesInside() throws {
        let later = try model(strict("graph TD\nsubgraph P\nS\nend\nsubgraph S\nx\nend"))
        #expect(try cluster(later, "S").parent == "P")
        #expect(try cluster(later, "P").children == ["cluster:S"])
        let earlier = try model(strict("graph TD\nsubgraph A\nx\nend\nsubgraph B\nA\nend"))
        #expect(try cluster(earlier, "A").parent == "B")
        // Listed in a second block of an existing cluster: the same.
        let merged = try model(strict("graph TD\nsubgraph A\nx\nend\nsubgraph P\nsubgraph A\ny\nend\nend"))
        #expect(try cluster(merged, "A").parent == "P")
        #expect(try cluster(merged, "A").children == ["node:x", "node:y"])
    }

    @Test func aSecondBlockWithTheSameIdAddsToTheFirst() throws {
        let m = try model(strict("graph TD\nsubgraph A [First]\ndirection LR\na\nend\nsubgraph A [Second]\ndirection BT\nb\nend"))
        #expect(m.clusters.count == 1)
        #expect(m.clusters[0].title == "First")
        #expect(m.clusters[0].direction == .lr)
        #expect(m.clusters[0].children == ["node:a", "node:b"])
    }

    @Test func directionStatements() throws {
        let m = try model(strict("graph TD\ndirection LR\nsubgraph A\ndirection RL\na\ndirection BT\nend\nsubgraph B\ndirection TD\nend\nsubgraph C\nend"))
        #expect(m.direction == .tb)
        #expect(m.clusters.map(\.direction) == [.bt, .tb, nil])
        // Mermaid's lexer reads a line with `direction XX` anywhere in it as a direction statement.
        let swallowed = try model(strict("graph TD\nsubgraph A\na --> b direction LR\nend"))
        #expect(swallowed.nodes == [])
        #expect(swallowed.clusters[0].direction == .lr)
    }

    @Test func subgraphsThatListEachOtherWarnAndKeepTheFirstLink() throws {
        for mode in [ParseMode.strict, ParseMode.lenient] {
            let r = Merfolk().parse("graph TD\nsubgraph A\nB\nend\nsubgraph B\nA\nend", mode: mode)
            #expect(codes(r) == ["MF2006"])
            #expect(r.diagnostics[0].severity == .warning)
            let m = try model(r)
            #expect(try cluster(m, "A").parent == "B")
            #expect(try cluster(m, "B").parent == nil)
            #expect(try cluster(m, "A").children == [])
            #expect(try cluster(m, "B").children == ["cluster:A"])
        }
        let selfLoop = try model(lenient("graph TD\nsubgraph P\nsubgraph C\nP\nend\nend"))
        #expect(try cluster(selfLoop, "C").parent == "P")
        #expect(try cluster(selfLoop, "P").parent == nil)
    }

    @Test func anUnclosedSubgraphIsRejectedAndDrawsNoCluster() throws {
        let source = "graph TD\nsubgraph A\na --> b\nsubgraph B\nc\n"
        let s = strict(source)
        #expect(codes(s) == ["MF1005"])
        #expect(s.model == nil)
        let l = lenient(source)
        #expect(codes(l) == ["MF1005", "MF1005"])
        #expect(l.diagnostics[0].message == "Subgraph 'A' is not closed with 'end' before the end of the input")
        let m = try model(l)
        #expect(m.nodes.map(\.id) == ["a", "b", "c"])
        #expect(m.clusters == [])
        #expect(m.nodes.allSatisfy { $0.parent == nil })
        // An unclosed string in the title is an unclosed string.
        #expect(codes(strict("graph TD\nsubgraph \"abc")) == ["MF1005"])
    }

    @Test func aStrayEndIsSkipped() throws {
        let r = lenient("graph TD\na\nend\nb")
        #expect(codes(r) == ["MF1003"])
        #expect(r.diagnostics[0].message == "'end' has no subgraph to close")
        #expect(try model(r).nodes.map(\.id) == ["a", "b"])
        #expect(r.statements[2].kind == .skipped)
        #expect(r.statements[2].complete)
        #expect(codes(strict("graph TD\na\nend\nb")) == ["MF1003"])
    }

    @Test func aBadSubgraphLineStillPairsWithItsEnd() throws {
        let r = lenient("graph TD\nsubgraph outer\nsubgraph\na\nend\nsubgraph x[]\nb\nend\nc\nend")
        #expect(codes(r) == ["MF1003", "MF1003"])
        let m = try model(r)
        #expect(m.clusters.map(\.id) == ["outer"])
        #expect(m.clusters[0].children == ["node:a", "node:b", "node:c"])
        // Mermaid's addSubGraph throws on a bare `subgraph`, so strict mode rejects it.
        #expect(strict("graph TD\nsubgraph\na\nend").model == nil)
        // Forms Mermaid's grammar rejects.
        for bad in ["subgraph a,b", "subgraph default", "subgraph A-->B", "subgraph A [T] x", "subgraph A[]", "subgraph \"\"", "subgraph[x]", "subgraph x|y"] {
            #expect(strict("graph TD\n\(bad)\nend").hasErrors, "\(bad)")
        }
        // A Markdown title: its text is the id too, as in Mermaid.
        let md = try model(strict("graph TD\nsubgraph \"`**md**`\"\nend"))
        #expect(md.clusters[0].id == "**md**")
        #expect(md.clusters[0].title == "md")
        #expect(md.clusters[0].titleMarkdown == "**md**")
    }

    @Test func endNeedsNoSeparator() throws {
        let m = try model(strict("graph TD\nsubgraph A;x;end;subgraph B;y;end\nsubgraph C\nendpoint\nend A --> B"))
        #expect(m.clusters.map(\.id) == ["A", "B", "C"])
        #expect(ends(m) == [Pair(from: "A", to: "B")])
        #expect(try parentOf(m, "endpoint") == "C")
    }

    @Test func statementSpans() throws {
        let r = lenient("graph TD\nsubgraph A\n  direction LR\n  a\nend\nb")
        #expect(r.statements.map(\.kind) == [.header, .subgraph, .direction, .graph, .end, .graph])
        #expect(r.statements.map(\.complete) == [true, true, true, true, true, false])
        // `subgraph A\n` is 9..20; `direction LR\n` starts after its indentation.
        #expect([r.statements[1].range.start, r.statements[1].range.end] == [9, 20])
        #expect([r.statements[2].range.start, r.statements[2].range.end] == [22, 35])
        #expect([r.statements[4].range.start, r.statements[4].range.end] == [39, 43])
        // `end` is complete once anything follows it: it could still become a node id such as `endx`.
        #expect(lenient("graph TD\nsubgraph A\nend").statements.last?.complete == false)
        #expect(lenient("graph TD\nsubgraph A\nend ").statements.last?.complete == true)
        #expect(lenient("graph TD\nsubgraph A\ndirection LR").statements.last?.complete == false)
        #expect(lenient("graph TD\nsubgraph A").statements.last?.complete == false)
        // The cluster's range runs from `subgraph` to the end of `end`.
        let c = try model(lenient("graph TD\n  subgraph A\n  a\n  end\n")).clusters[0]
        #expect([c.range.start, c.range.end] == [11, 31])
    }

    @Test func limits() throws {
        let deep = "graph TD\nsubgraph a\nsubgraph b\nsubgraph c\nx\nend\nend\nend"
        #expect(codes(strict(deep, try Limits(maxSubgraphDepth: 2))) == ["MF3007"])
        #expect(strict(deep, try Limits(maxSubgraphDepth: 2)).model == nil)
        let l = lenient(deep, try Limits(maxSubgraphDepth: 2))
        #expect(codes(l) == ["MF3007"])
        #expect(l.diagnostics[0].severity == .error)
        #expect(l.diagnostics[0].message == "Subgraph 'c' would be nested more than 2 deep")
        #expect(try model(l).clusters == [])
        #expect(!strict(deep, try Limits(maxSubgraphDepth: 3)).hasErrors)
        // Nesting by id counts too.
        let byId = "graph TD\nsubgraph a\nx\nend\nsubgraph b\na\nend\nsubgraph c\nb\nend"
        #expect(codes(lenient(byId, try Limits(maxSubgraphDepth: 2))) == ["MF3007"])
        #expect(try model(lenient(byId, try Limits(maxSubgraphDepth: 2))).clusters.map(\.id) == ["a", "b"])
        #expect(!strict(byId, try Limits(maxSubgraphDepth: 3)).hasErrors)
        // A link that would put a deep subtree under a cluster.
        let subtree = "graph TD\nsubgraph p\nq\nend\nsubgraph a\nsubgraph b\nx\nend\nend\nsubgraph q\na\nend"
        #expect(codes(lenient(subtree, try Limits(maxSubgraphDepth: 3))) == ["MF3007"])
        #expect(!strict(subtree, try Limits(maxSubgraphDepth: 4)).hasErrors)
        // The count: a block with an existing id adds to it.
        let many = "graph TD\nsubgraph a\nend\nsubgraph a\nend\nsubgraph b\nend\nsubgraph c\nend"
        #expect(codes(strict(many, try Limits(maxSubgraphs: 2))) == ["MF3008"])
        #expect(try model(lenient(many, try Limits(maxSubgraphs: 2))).clusters.map(\.id) == ["a", "b"])
        #expect(!strict(many, try Limits(maxSubgraphs: 3)).hasErrors)
        // Zero: nothing fits; a diagram without subgraphs is fine.
        #expect(codes(strict("graph TD\nsubgraph a\nend", try Limits(maxSubgraphDepth: 0))) == ["MF3007"])
        #expect(codes(strict("graph TD\nsubgraph a\nend", try Limits(maxSubgraphs: 0))) == ["MF3008"])
        #expect(!strict("graph TD\na --> b", try Limits(maxSubgraphDepth: 0, maxSubgraphs: 0)).hasErrors)
    }

    /// Deep and wide nesting that once took seconds to parse, each with the units its lenient and its
    /// strict parse charge, the same in Kotlin and Swift: work that grows too fast either charges more
    /// units (here) or takes more time per unit, which the performance gate's coverage check fails (these
    /// are its hostile inputs `subgraph nesting 0` to `8`, tools/perf/budget/inputs.py).
    @Test func deepNestingIsBoundedAndChargesItsUnits() throws {
        let inputs = [
            "graph TD\n" + String(repeating: "subgraph a\n", count: 4_500),
            "graph TD\n" + String(repeating: "subgraph a\n", count: 60) + "x\n" + String(repeating: "end\n", count: 60),
            "graph TD\n" + String(repeating: "subgraph\n", count: 3_000) + "x\n" + String(repeating: "end\n", count: 3_000),
            "graph TD\n" + String(repeating: "subgraph a\nend\n", count: 3_000),
            "graph TD\n" + String(repeating: "subgraph \"a b\"\nend\n", count: 2_400),
            "graph TD\n" + String(repeating: "end\n", count: 12_000),
            "graph TD\n" + (0..<1_800).map { "subgraph s\($0)\ns\($0 + 1)\nend\n" }.joined(),
            "graph TD\n" + (0..<1_500).map { "subgraph s\($0)\n" }.joined() + (0..<1_500).map { "s\($0)\n" }.joined()
                + String(repeating: "end\n", count: 1_500),
            "graph TD\nsubgraph p\n" + (0..<900).map { "subgraph c\($0)\nend\n" }.joined() + "end\n"
                + (0..<900).map { "subgraph q\($0)\nc\($0)\nend\n" }.joined(),
        ]
        var units: [[Int]] = []
        for input in inputs {
            let shown = String(input.prefix(30))
            #expect(input.utf16.count <= Limits().maxSourceLength, "input starting \(shown) is too long")
            let lenientControl = Control()
            let r = Merfolk().parse(input, mode: .lenient, control: lenientControl)
            let strictControl = Control()
            _ = Merfolk().parse(input, mode: .strict, control: strictControl)
            units.append([lenientControl.workUsed, strictControl.workUsed])
            #expect(!r.diagnostics.contains { $0.code == .internalError }, "\(r.diagnostics)")
            let m = try model(r)
            checkClusters(m, Limits(), input)
        }
        #expect(units == Self.nestingUnits, "lenient and strict parse units: \(units)")
    }

    /// `deepNestingIsBoundedAndChargesItsUnits`'s units: each input's lenient parse's and strict parse's.
    private static let nestingUnits: [[Int]] = [
        [324, 324],
        [427, 427],
        [15_007, 4],
        [21_004, 21_004],
        [7_009, 7_009],
        [24_004, 4],
        [652, 652],
        [324, 324],
        [7_309, 7_309],
    ]

    @Test func strictModelEqualsLenientModelWhenThereAreNoErrors() {
        let source = "graph LR\nx --> A\nsubgraph A [Alpha]\ndirection TB\na1 --> a2\nsubgraph B\nb\nend\nend\nA --> B"
        let s = strict(source)
        #expect(!s.hasErrors)
        #expect(lenient(source).model == s.model)
    }

    @Test func randomSubgraphSourcesKeepTheModelConsistent() throws {
        // The same pieces, seed and generator as the Kotlin test, so both test the same 5,000 inputs.
        let pieces = [
            "subgraph A", "subgraph B", "subgraph C [T]", "subgraph \"t t\"", "subgraph", "subgraph A[x]", "end", "end", "end",
            "direction LR", "A", "B", "C", "a", "b", "a --> b", "A --> b", "b --> C", "x[X]", "\n", "\n", ";", " ", "-->", "[", "\"",
        ]
        var random = KotlinRandom(seed: 20_261_121)
        let tight = try Limits(maxSubgraphDepth: 2, maxSubgraphs: 3)
        for _ in 0..<5_000 {
            var source = "graph TD\n"
            let count = random.nextInt(1, 30)
            for _ in 0..<count {
                source += pieces[Int(random.nextInt(Int32(pieces.count)))]
                if random.nextInt(3) != 0 { source += "\n" }
            }
            for limits in [Limits(), tight] {
                for mode in [ParseMode.strict, ParseMode.lenient] {
                    let r = Merfolk(limits: limits).parse(source, mode: mode)
                    #expect(!r.diagnostics.contains { $0.code == .internalError }, "internal error on \(source): \(r.diagnostics)")
                    if mode == .strict { #expect(r.hasErrors == (r.model == nil), "\(source)") }
                    guard case .flowchart(let m) = r.model else { continue }
                    checkClusters(m, limits, source)
                }
            }
        }
    }

    /// The invariants the layout relies on. Ids are compared by UTF-16 code units.
    private func checkClusters(_ m: FlowchartModel, _ limits: Limits, _ source: String) {
        var clusters: [[UInt16]: FlowCluster] = [:]
        for c in m.clusters {
            let key = Array(c.id.utf16)
            #expect(clusters[key] == nil, "duplicate cluster \(c.id) in \(source)")
            clusters[key] = c
        }
        #expect(m.clusters.count <= limits.maxSubgraphs, "\(source)")
        var nodeIds = Set<[UInt16]>()
        var nodeParents: [[UInt16]: String?] = [:]
        for n in m.nodes {
            let key = Array(n.id.utf16)
            #expect(nodeIds.insert(key).inserted, "\(source)")
            #expect(clusters[key] == nil, "node and cluster \(n.id) in \(source)")
            nodeParents[Array(n.elementId.utf16)] = n.parent
            if let p = n.parent {
                #expect(clusters[Array(p.utf16)]?.children.contains { $0.utf16.elementsEqual(n.elementId.utf16) } == true, "\(source)")
            }
        }
        for e in m.edges {
            #expect(nodeIds.contains(Array(e.from.utf16)) || clusters[Array(e.from.utf16)] != nil, "\(source)")
            #expect(nodeIds.contains(Array(e.to.utf16)) || clusters[Array(e.to.utf16)] != nil, "\(source)")
        }
        for c in m.clusters {
            var depth = 1
            var p = c.parent
            while let parent = p {
                depth += 1
                if depth > limits.maxSubgraphDepth {
                    Issue.record("cluster \(c.id) deeper than the limit in \(source)")
                    break
                }
                p = clusters[Array(parent.utf16)]?.parent
            }
            if let p0 = c.parent {
                #expect(clusters[Array(p0.utf16)]?.children.contains { $0.utf16.elementsEqual(c.elementId.utf16) } == true, "\(source)")
            }
            for child in c.children {
                if child.hasPrefix("node:") {
                    #expect(nodeParents[Array(child.utf16)] == .some(c.id), "\(source)")
                } else {
                    let id = Array(child.utf16.dropFirst("cluster:".utf16.count))
                    #expect(clusters[id]?.parent == c.id, "\(source)")
                }
            }
        }
    }
}
