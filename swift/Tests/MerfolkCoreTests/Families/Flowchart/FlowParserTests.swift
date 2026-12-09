import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/flowchart/FlowParserTest.kt.
struct FlowParserTests {
    private struct NoModel: Error, CustomStringConvertible {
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
        throw NoModel(description: "expected a flowchart model, got nil (\(result.diagnostics))")
    }

    private func codes(_ result: ParseResult) -> [String] { result.diagnostics.map(\.code.code) }

    @Test func directions() throws {
        #expect(try model(strict("flowchart\nA")).direction == .tb)
        #expect(try model(strict("graph TD\nA")).direction == .tb)
        #expect(try model(strict("graph TB\nA")).direction == .tb)
        #expect(try model(strict("graph BT\nA")).direction == .bt)
        #expect(try model(strict("graph LR\nA")).direction == .lr)
        #expect(try model(strict("graph RL\nA")).direction == .rl)
        #expect(try model(strict("graph >\nA")).direction == .lr)
        #expect(try model(strict("graph <\nA")).direction == .rl)
        #expect(try model(strict("graph ^\nA")).direction == .bt)
        #expect(try model(strict("graph v\nA")).direction == .tb)
        #expect(try model(strict("graph LR")).direction == .lr)
    }

    @Test func headerErrors() throws {
        #expect(codes(strict("")) == ["MF1001"])
        #expect(codes(lenient("   \n")) == ["MF1001"])
        #expect(lenient("venn-beta").model == nil)
        #expect(codes(strict("graphs TD")) == ["MF1001"])
        #expect(codes(strict("graph td\nA")) == ["MF1002"])
        #expect(codes(strict("graph TD A-->B")) == ["MF1003"])
        #expect(codes(strict("graph TD ;")) == ["MF1003"])
        // Lenient keeps going after a bad header.
        let r = lenient("graph TD A-->B")
        #expect(try model(r).nodes.count == 2)
    }

    @Test func laterLabelAndShapeWin() throws {
        let m = try model(strict("graph TD\nA[one] --> B\nA\nA(two)\nB{b}"))
        #expect(m.nodes.map(\.id) == ["A", "B"])
        #expect(m.nodes[0].label == "two")
        #expect(m.nodes[0].shape == .round)
        #expect(m.nodes[1].shape == .diamond)
        #expect(m.nodes[0].elementId == "node:A")
        // A bare mention keeps the label and the range of the last definition.
        #expect(m.nodes[0].range.start == 24)
        #expect(m.nodes[0].range.end == 30)
    }

    @Test func edgeIdsCountEarlierEdgesBetweenTheSameEnds() throws {
        let m = try model(strict("graph TD\nA-->B\nA-->B\nB-->A\nA---B"))
        #expect(m.edges.map(\.elementId) == ["edge:A->B#0", "edge:A->B#1", "edge:B->A#0", "edge:A->B#2"])
    }

    @Test func edgeKindsAndLabels() throws {
        let m = try model(strict("graph LR\nA -->|yes| B\nA -- no --- C\nB -. maybe .-> D\nC == sure ==> D\nD --->|\" \"| E"))
        let e = m.edges
        #expect(e.map(\.label) == ["yes", "no", "maybe", "sure", nil])
        #expect(e.map(\.stroke) == [.solid, .solid, .dotted, .thick, .solid])
        #expect(e.map(\.head) == [.arrow, .none, .arrow, .arrow, .arrow])
        #expect(e.map(\.length) == [1, 1, 1, 1, 2])
    }

    @Test func aDotInADottedLabelOrAnEqualsSignInAThickLabelIsWhatMermaidRejects() throws {
        // Mermaid 12.2.0 rejects the first three sources and accepts the rest (checked with mermaid.parse).
        for source in ["graph LR\nA -. v1.2 .-> B", "graph LR\nA == x = y ==> B", "graph LR\nA -. a.b.c .- B"] {
            #expect(codes(strict(source)) == ["MF1004"], "\(source)")
            let r = lenient(source)
            #expect(codes(r) == ["MF2005"], "\(source)")
            #expect(r.diagnostics.first?.severity == .warning)
            #expect(try model(r).edges.count == 1)
        }
        #expect(try model(lenient("graph LR\nA -. a.b.c .- B")).edges.map(\.label) == ["a.b.c"])
        // One warning per label, at its first '.'.
        #expect(lenient("graph LR\nA -. a.b.c .- B").diagnostics.map(\.range.start) == [15])
        // Quoted labels, other strokes, pipe labels and the closing link itself are fine in both modes.
        for source in [
            "graph LR\nA -. \"v1.2\" .-> B", "graph LR\nA == \"x = y\" ==> B", "graph LR\nA -- v1.2 = x --> B",
            "graph LR\nA -.->|v1.2| B", "graph LR\nA ==>|x = y| B", "graph LR\nA -. a ..-> B", "graph LR\nA == a ===> B",
        ] {
            #expect(codes(strict(source)).isEmpty, "\(source)")
            #expect(codes(lenient(source)).isEmpty, "\(source)")
        }
    }

    @Test func linkLengthIsCappedAtTen() throws {
        #expect(try model(strict("graph LR\nA ---------------> B")).edges[0].length == 10)
    }

    @Test func labelsAreTrimmedAndBreaksBecomeNewlines() throws {
        let m = try model(strict("graph TD\nA[  a<br>b<BR/>c<br />d  ] --> B[\" quoted \"]"))
        #expect(m.nodes[0].label == "a\nb\nc\nd")
        #expect(m.nodes[1].label == "quoted")
    }

    @Test func rangesAreUtf16AndCountCrLfAsOneLineBreak() throws {
        let r = strict("graph TD\r\nA --> B\r\n")
        let b = try model(r).nodes[1]
        #expect(b.range.start == 16)
        #expect(b.range.end == 17)
        #expect(b.range.startLine == 2)
        #expect(b.range.startColumn == 7)
        let header = r.statements[0]
        #expect(header.range.start == 0)
        #expect(header.range.end == 10) // through the "\r\n"
        #expect(header.range.endLine == 2)
        #expect(header.range.endColumn == 1)
        // A surrogate pair counts as two units.
        let e = strict("graph TD\nA[👋] --> B")
        #expect(try model(e).nodes[1].range.start == 19)
    }

    @Test func commentsAreRemovedBeforeLexing() throws {
        let m = try model(strict("%% before\ngraph TD\n  %% inside\nA -->\n%% between\nB"))
        #expect(m.edges.count == 1)
        // A comment must start its line.
        #expect(codes(strict("graph TD\nA --> B %% note")) == ["MF1003"])
        // `%%` alone is not a comment, and Mermaid reads it as a node id.
        #expect(try model(strict("graph TD\n%%\nA")).nodes[0].id == "%%")
    }

    @Test func keywordsCannotBeNodeIds() throws {
        #expect(codes(strict("graph TD\nA --> end")) == ["MF1003"])
        #expect(codes(strict("graph TD\nA --> style")) == ["MF1003"])
        #expect(codes(strict("graph TD\nx-->y")) == ["MF1003"])
        #expect(try model(strict("graph TD\nA --> default")).nodes[1].id == "default")
    }

    @Test func unsupportedSyntaxIsAnErrorInStrictAndAWarningInLenient() throws {
        let source = "graph TD\nA --> B\nC@{a: [1]}\nD x-- t --> E"
        let s = strict(source)
        #expect(codes(s) == ["MF2004"])
        #expect(s.model == nil)
        let l = lenient(source)
        #expect(codes(l) == ["MF2004", "MF2003"])
        #expect(l.diagnostics.allSatisfy { $0.severity == .warning })
        #expect(try model(l).nodes.map(\.id) == ["A", "B"])
    }

    @Test func frontmatterAndDirectives() throws {
        // `theme` is ignored with an info diagnostic: merfolk draws one look.
        let source = "---\ntitle: x\n---\n%%{init: {\"theme\": \"dark\"}}%%\ngraph TD\nA"
        #expect(codes(lenient(source)) == ["MF2008"])
        #expect(lenient(source).diagnostics.map(\.severity) == [.info])
        #expect(try model(lenient(source)).nodes.count == 1)
        #expect(try model(strict(source)).title == "x")
        #expect(codes(strict(source)) == ["MF2008"])
        // YAML that js-yaml rejects, Mermaid rejects.
        #expect(codes(strict("---\ntitle: x: y\n---\ngraph TD\nA")) == ["MF1008"])
        #expect(strict("---\ntitle: x: y\n---\ngraph TD\nA").model == nil)
    }

    @Test func statementSpans() {
        let r = lenient("graph TD\nA --> B;C\nD[]\nE")
        let spans = r.statements
        #expect(spans.map(\.kind) == [.header, .graph, .graph, .skipped, .graph])
        #expect(spans.map(\.complete) == [true, true, true, true, false])
        #expect([spans[1].range.start, spans[1].range.end] == [9, 17])
        #expect([spans[2].range.start, spans[2].range.end] == [17, 19])
        // The header alone, without a newline yet, is not complete.
        #expect(lenient("graph TD").statements[0].complete == false)
    }

    @Test func anUnclosedLabelIsCutAtItsLineEndInLenientMode() throws {
        let r = lenient("graph TD\nA[foo\nB --> C\n")
        #expect(codes(r) == ["MF1005"])
        #expect(try model(r).nodes.map(\.id) == ["B", "C"])
        #expect(r.statements[1].kind == .skipped)
        #expect(r.statements[1].complete == false)
        // Strict mode reports the same thing and rejects.
        #expect(codes(strict("graph TD\nA[foo\nB --> C\n")) == ["MF1005"])
    }

    @Test func aMultiLineLabelIsOneStatement() throws {
        let r = strict("graph TD\nA[one\ntwo] --> B")
        #expect(try model(r).nodes[0].label == "one\ntwo")
        #expect(r.statements.count == 2)
    }

    @Test func limits() throws {
        let nodes = lenient("graph TD\nA --> B\nC --> D", try Limits(maxNodes: 3))
        #expect(codes(nodes) == ["MF3002"])
        #expect(nodes.diagnostics[0].severity == .error)
        #expect(try model(nodes).nodes.map(\.id) == ["A", "B"]) // the whole statement is dropped
        #expect(strict("graph TD\nA --> B\nC --> D", try Limits(maxNodes: 3)).model == nil)

        let edges = lenient("graph TD\nA --> B --> C --> D", try Limits(maxEdges: 2))
        #expect(codes(edges) == ["MF3003"])
        #expect(try model(edges).edges.count == 0)
        #expect(edges.diagnostics[0].range.start == 21) // the third edge, C --> D

        let long = strict("graph TD\nA --> B", try Limits(maxSourceLength: 10))
        #expect(codes(long) == ["MF3001"])
        #expect(long.diagnostics[0].range.start == 10)
        #expect(long.diagnostics[0].range.startLine == 2)
    }

    @Test func defaultEdgeLimitMatchesMermaid() {
        var ok = "graph TD\n"
        for i in 0..<500 { ok += "A\(i)-->A\(i + 1)\n" }
        #expect(!strict(ok).hasErrors)
        ok += "X-->Y\n"
        #expect(codes(strict(ok)) == ["MF3003"])
    }

    @Test func extremeLimitsGiveErrorsNotCrashes() throws {
        // Zero limits come back as the limit's own error diagnostic; the largest Int changes nothing.
        let source = "graph TD\nA --> B"
        #expect(codes(strict(source, try Limits(maxSourceLength: 0))) == ["MF3001"])
        #expect(codes(strict(source, try Limits(maxNodes: 0))) == ["MF3002"])
        #expect(codes(strict(source, try Limits(maxEdges: 0))) == ["MF3003"])
        for limits in [try Limits(maxSourceLength: 0), try Limits(maxNodes: 0), try Limits(maxEdges: 0)] {
            #expect(lenient(source, limits).hasErrors, "\(limits)")
        }
        #expect(!strict(source, try Limits(maxSourceLength: .max, maxNodes: .max, maxEdges: .max)).hasErrors)
    }

    @Test func negativeLimitsAreRejected() throws {
        // Construction validates: a negative limit never reaches the parser (it gave MF9001 before).
        for limit in [Int(Int32.min), -1] {
            #expect(throws: InvalidLimits("maxSourceLength must not be negative, was \(limit)")) { try Limits(maxSourceLength: limit) }
            #expect(throws: InvalidLimits("maxNodes must not be negative, was \(limit)")) { try Limits(maxNodes: limit) }
            #expect(throws: InvalidLimits("maxEdges must not be negative, was \(limit)")) { try Limits(maxEdges: limit) }
            #expect(throws: InvalidLimits("maxSubgraphDepth must not be negative, was \(limit)")) { try Limits(maxSubgraphDepth: limit) }
            #expect(throws: InvalidLimits("maxSubgraphs must not be negative, was \(limit)")) { try Limits(maxSubgraphs: limit) }
            #expect(throws: InvalidLimits("maxMessages must not be negative, was \(limit)")) { try Limits(maxMessages: limit) }
            #expect(throws: InvalidLimits("maxMembers must not be negative, was \(limit)")) { try Limits(maxMembers: limit) }
        }
        let zero = try Limits(maxSourceLength: 0, maxNodes: 0, maxEdges: 0, maxSubgraphDepth: 0, maxSubgraphs: 0, maxMessages: 0, maxMembers: 0)
        #expect(
            "\(zero)" == "Limits(maxSourceLength=0, maxNodes=0, maxEdges=0, maxSubgraphDepth=0, maxSubgraphs=0, maxMessages=0, maxMembers=0)"
        )
    }

    @Test func strictModelEqualsLenientModelWhenThereAreNoErrors() {
        let source = "graph LR\nA[a] -->|x| B((b)) -.- C([c])\nC ==> D{d}"
        #expect(strict(source).model == lenient(source).model)
    }

    @Test func messagesNeverCutASurrogatePair() {
        // Quoted text in a message is cut at 24 UTF-16 units; a pair across the cut is left out whole.
        let a23 = String(repeating: "a", count: 23)
        #expect(strict("graph \(a23)👋").diagnostics[0].message == "Unknown direction '\(a23)…'; use TB, TD, BT, LR or RL")
        // No detector matches, so it is an unknown diagram type.
        #expect(
            strict("\(a23)👋").diagnostics[0].message
                == "Unknown diagram type; a diagram starts with its type, such as 'flowchart' or 'sequenceDiagram'; found '\(a23)'"
        )
    }

    @Test func idsAreComparedByCodeUnits() throws {
        // Canonically equivalent but different ids are different nodes, as in Mermaid. Swift's String ==
        // would merge them, so the Swift parser keys nodes by UTF-16 code units. Compared as code units
        // here too, since [String] == would not tell them apart.
        let m = try model(strict("graph TD\n\u{F900} --> \u{8C48}\n\u{AC00} --> \u{1100}\u{1161}"))
        #expect(m.nodes.map { Array($0.id.utf16) } == [[0xF900], [0x8C48], [0xAC00], [0x1100, 0x1161]])
        #expect(m.edges.map { Array($0.elementId.utf16) } == [
            Array("edge:\u{F900}->\u{8C48}#0".utf16), Array("edge:\u{AC00}->\u{1100}\u{1161}#0".utf16),
        ])
    }

    @Test func nodeListsMakeEveryEdgeInMermaidsOrder() throws {
        let m = try model(strict("graph TD\nA & B --> C & D --> E"))
        #expect(m.edges.map { $0.from + "->" + $0.to } == ["A->C", "A->D", "B->C", "B->D", "C->E", "D->E"])
        #expect(m.edges.map(\.elementId) == ["edge:A->C#0", "edge:A->D#0", "edge:B->C#0", "edge:B->D#0", "edge:C->E#0", "edge:D->E#0"])
        #expect(codes(strict("graph TD\nA &B")) == ["MF1003"])
        #expect(codes(strict("graph TD\nA[a]& B")) == ["MF1003"])
        #expect(try model(strict("graph TD\nA&B")).nodes.map(\.id) == ["A&B"])
    }

    @Test func edgeIdsGoToOneEdge() throws {
        let m = try model(strict("graph TD\nA & B e1@--> C & D\nA e1@--> C\nX e2@-- t --> Y\nY e3@ ==>|p| Z"))
        #expect(m.edges.map(\.userId) == [nil, nil, "e1", nil, nil, "e2", "e3"])
        #expect(m.edges.map(\.mermaidId) == ["L_A_C_0", "L_A_D_0", "e1", "L_B_D_0", "L_A_C_2", "e2", "e3"])
        #expect(codes(strict("graph TD\nA e1@ B")) == ["MF1003"])
    }

    @Test func marksAtBothEnds() throws {
        let m = try model(strict("graph LR\nA <--> B\nA x-.-x C\nA o==o D\nA --x E\nA ~~~ F\nA o-- t --o G"))
        #expect(m.edges.map(\.startHead) == [.arrow, .cross, .circle, EdgeHead.none, EdgeHead.none, .circle])
        #expect(m.edges.map(\.head) == [.arrow, .cross, .circle, .cross, EdgeHead.none, .circle])
        #expect(m.edges[4].stroke == .invisible)
        #expect(codes(strict("graph LR\nA x-- t --> B")) == ["MF2003"])
    }

    @Test func edgeDataGoesToTheEdge() throws {
        let m = try model(strict("graph LR\nA e1@--> B\nB --> C\ne1@{ animate: true, animation: slow }\nL_B_C_0@{ curve: linear }"))
        #expect(m.nodes.map(\.id) == ["A", "B", "C"])
        #expect(m.edges[0].animate)
        #expect(m.edges[0].animation == "slow")
        #expect(m.edges[1].interpolate == "linear")
        // Not an edge's id: a node's shape data.
        #expect(try model(strict("graph LR\nA --> B\nB@{ shape: circle }")).nodes[1].shape == .circle)
        // The YAML is read as shape data's: a key given twice is rejected as there.
        #expect(codes(strict("graph LR\nA e1@--> B\ne1@{ a: 1, a: 2 }")) == ["MF1007"])
        // Edge data on a vertex that is not the statement's first: the edge's id makes no node.
        #expect(codes(strict("graph LR\nA e1@--> B\nC --> e1@{ animate: true }")) == ["MF2003"])
        #expect(codes(strict("graph LR\nA e1@--> B\ne1@{ a: 1")) == ["MF1005"])
        // Mermaid makes no node for an id an edge has, so an edge to it is not supported.
        #expect(try model(strict("graph LR\nA --> B\nL_A_B_0")).nodes.map(\.id) == ["A", "B"])
        #expect(codes(strict("graph LR\nA --> B\nL_A_B_0 --> C")) == ["MF2003"])
    }

    @Test func deepNestingAndLongLinesDoNotOverflowTheStack() throws {
        let deep = "graph TD\nA" + String(repeating: "[", count: 40_000)
        #expect(lenient(deep).model != nil)
        var chain = "graph TD\nN0"
        for i in 1..<450 { chain += "-->N\(i)" }
        #expect(try model(strict(chain)).edges.count == 449)
    }

    /// Sources that once took seconds to parse, each with the units its lenient and its strict parse
    /// charge, the same in Kotlin and Swift: work that grows too fast either charges more units (here) or
    /// takes more time per unit, which the performance gate's coverage check fails (these are its hostile
    /// inputs `flowchart parse 0` to `19`, tools/perf/budget/inputs.py).
    @Test func worstCaseInputsChargeTheirUnits() {
        let inputs = [
            "graph TD\n" + String(repeating: "\n ", count: 24_000),
            "graph TD\n" + String(repeating: "a@", count: 24_000),
            "graph TD\n" + String(repeating: "direction ", count: 4_900),
            "graph TD\nA -- " + String(repeating: "x", count: 49_000),
            "graph TD\n" + String(repeating: "-", count: 49_000),
            "graph TD\n" + String(repeating: "A-", count: 24_000),
            "graph TD\n" + String(repeating: "#a", count: 24_000),
            // Lenient recovery must not re-lex a long label or edge label once per line.
            "graph TD\n" + String(repeating: "A -- x\n", count: 7_000),
            "graph TD\n" + String(repeating: "A[x\n", count: 12_000),
            "graph TD\n" + String(repeating: "A[\"x\n", count: 9_000),
            "graph TD\n" + String(repeating: "A -. x\n", count: 7_000),
            "graph TD\nA[" + String(repeating: "x\n", count: 24_000),
            // ... nor an unclosed edge label that stops at a quote far ahead (found by fuzzing).
            "graph TD\n" + String(repeating: "A-.\n", count: 12_000) + "\"",
            // ... nor clean an edge label that runs over many lines to a link far ahead, once per line.
            "graph TD\n" + String(repeating: "A-.x\n", count: 9_900) + ".->",
            // ... nor parse a chain over many lines that fails at its end again from every line.
            "graph TD\n" + String(repeating: "G -->\n", count: 8_300),
            "graph TD\n" + String(repeating: "G --\nG -->\n", count: 4_100),
            // Node lists: a long one, a cross product far past the edge limit (counted, not made),
            // and lists over many lines that fail at their end.
            "graph TD\n" + String(repeating: "A & ", count: 12_000) + "B",
            "graph TD\n" + String(repeating: "A & ", count: 6_000) + "X --> " + String(repeating: "B & ", count: 6_000) + "C",
            "graph TD\n" + String(repeating: "A & B -->\n", count: 4_900),
            "graph TD\nA e1@--> B\n" + String(repeating: "e1@{ animate: true }\n", count: 2_000),
        ]
        let units = inputs.map { input in
            [ParseMode.lenient, .strict].map { mode in
                let control = Control()
                _ = Merfolk().parse(input, mode: mode, control: control)
                return control.workUsed
            }
        }
        #expect(units == Self.worstCaseUnits, "lenient and strict parse units: \(units)")
    }

    /// `worstCaseInputsChargeTheirUnits`'s units: each input's lenient parse's and strict parse's.
    private static let worstCaseUnits: [[Int]] = [
        [102_005, 102_005],
        [6008, 6005],
        [15_932, 6130],
        [6135, 6132],
        [6131, 0],
        [6008, 6008],
        [6009, 6009],
        [41_132, 8],
        [66_007, 5],
        [50_632, 5],
        [41_132, 8],
        [78_007, 5],
        [66_007, 7],
        [65_595, 7],
        [56_030, 16_605],
        [63_040, 16_403],
        [54_008, 54_008],
        [54_010, 54_010],
        [64_928, 29_406],
        [17_263, 17_263],
    ]

    @Test func randomInputNeverTrapsOrHangs() {
        // The same pieces, seed and generator as the Kotlin test, so both test the same 20,000 inputs. The
        // one difference: Kotlin's lone surrogate "\uD83D" cannot be in a Swift string; it is U+FFFD here,
        // which is what decoding that unit as UTF-16 gives. Both are one UTF-16 unit long.
        let pieces = [
            "graph", "flowchart", " TD", " LR", "\n", "\r\n", "\r", ";", " ", "\t", "A", "B1", "x", "o", "v", "-", "--", "-->", "---",
            "-.", ".->", "==", "==>", "~~~", "|", "[", "]", "(", ")", "{", "}", "((", "))", "([", "])", "\"", "`", "@", "@{", "&",
            ":::", "#", "#a;", "%%", "%%{", "}%%", "---", "end", "subgraph", "style", "click", "call ", "accTitle: ", "accDescr {",
            "direction TB", "<br>", "中", "👋", "\u{FFFD}", "\u{00A0}", "<", ">", "^", "\\", "/", "=",
        ]
        var random = KotlinRandom(seed: 1234)
        let merfolk = Merfolk()
        var totalLength = 0
        for _ in 0..<20_000 {
            var source = ""
            if random.nextInt(4) != 0 { source += "graph TD\n" }
            let count = random.nextInt(1, 30)
            for _ in 0..<count { source += pieces[Int(random.nextInt(Int32(pieces.count)))] }
            let length = source.utf16.count
            totalLength += length
            for mode in [ParseMode.strict, ParseMode.lenient] {
                let r = merfolk.parse(source, mode: mode)
                let shown = source.replacingNewlines()
                #expect(!r.diagnostics.contains { $0.code == .internalError }, "internal error on \(shown): \(r.diagnostics)")
                for d in r.diagnostics {
                    #expect((0...length).contains(d.range.start) && (d.range.start...length).contains(d.range.end), "bad range \(d.range) on \(shown)")
                }
                for s in r.statements {
                    #expect((0...length).contains(s.range.start) && (s.range.start...length).contains(s.range.end), "bad span \(s.range) on \(shown)")
                }
                if mode == .strict { #expect(r.hasErrors == (r.model == nil), "strict model and errors disagree on \(shown)") }
            }
        }
        // Pins the generator: the Kotlin test checks the same total.
        #expect(totalLength == FlowParserTests.randomInputTotalLength)
    }

    /// The total UTF-16 length of the 20,000 random inputs, the same in Kotlin's FlowParserTest.
    static let randomInputTotalLength = 895_148
}

private extension String {
    func replacingNewlines() -> String {
        var out = ""
        for scalar in unicodeScalars {
            if scalar == "\n" { out += "\\n" } else { out.unicodeScalars.append(scalar) }
        }
        return out
    }
}

/// Kotlin's `kotlin.random.Random(seed)`: Marsaglia's xorwow generator as `XorWowRandom` implements it,
/// with `nextInt(until)` and `nextInt(from, until)` as `kotlin.random.Random` defines them. Ported so the
/// random-input test generates the same inputs in both languages.
struct KotlinRandom {
    private var x: Int32
    private var y: Int32
    private var z: Int32
    private var w: Int32
    private var v: Int32
    private var addend: Int32

    init(seed: Int32) {
        let seed1 = seed
        let seed2 = seed >> 31
        x = seed1
        y = seed2
        z = 0
        w = 0
        v = ~seed1
        addend = (seed1 &<< 10) ^ Int32(bitPattern: UInt32(bitPattern: seed2) >> 4)
        // Kotlin discards the first 64 values.
        for _ in 0..<64 { _ = nextInt() }
    }

    mutating func nextInt() -> Int32 {
        var t = x
        t = t ^ Int32(bitPattern: UInt32(bitPattern: t) >> 2)
        x = y
        y = z
        z = w
        let v0 = v
        w = v0
        t = (t ^ (t &<< 1)) ^ v0 ^ (v0 &<< 4)
        v = t
        addend = addend &+ 362_437
        return t &+ addend
    }

    /// `nextInt().takeUpperBits(bitCount)`.
    private mutating func nextBits(_ bitCount: Int) -> Int32 {
        let r = nextInt()
        if bitCount == 0 { return 0 }
        return Int32(bitPattern: UInt32(bitPattern: r) >> UInt32(32 - bitCount)) & ((0 &- Int32(bitCount)) >> 31)
    }

    mutating func nextInt(_ until: Int32) -> Int32 { nextInt(0, until) }

    mutating func nextInt(_ from: Int32, _ until: Int32) -> Int32 {
        let n = until &- from
        if n > 0 || n == Int32.min {
            let rnd: Int32
            if n & (0 &- n) == n {
                let bitCount = 31 - n.leadingZeroBitCount
                rnd = nextBits(bitCount)
            } else {
                var v: Int32
                var bits: Int32
                repeat {
                    bits = Int32(bitPattern: UInt32(bitPattern: nextInt()) >> 1)
                    v = bits % n
                } while bits &- v &+ (n &- 1) < 0
                rnd = v
            }
            return from &+ rnd
        }
        while true {
            let rnd = nextInt()
            if rnd >= from && rnd < until { return rnd }
        }
    }
}
