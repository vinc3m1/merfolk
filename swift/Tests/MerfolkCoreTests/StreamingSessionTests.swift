import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../StreamingSessionTest.kt.
// The streaming session (native architecture doc, section 7).
//
// Kotlin's assertSame on a request becomes a check on the request's UTF-16 text and finality, since
// StreamRequest is a value type here.
/// Counts a streaming session's parses, each charged to one Control.
private final class ParseCounter: @unchecked Sendable {
    // @unchecked: one test's, used on one thread.
    var parses = 0
    let control = Control()

    func parse(_ source: String) -> ParseResult {
        parses += 1
        return Merfolk().parse(source, control: control)
    }
}

struct StreamingSessionTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private let samples = [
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
    ]

    private func render(_ step: StreamStep) throws -> StreamRequest {
        guard case .render(let request) = step else { throw Failure(description: "expected a render, got \(step)") }
        return request
    }

    private func isUnchanged(_ step: StreamStep) -> Bool {
        if case .unchanged = step { return true }
        return false
    }

    private func ids(_ request: StreamRequest) -> [String] {
        guard case .flowchart(let model) = request.model else { return [] }
        return model.nodes.map(\.elementId) + model.edges.map(\.elementId) + model.clusters.map(\.elementId)
    }

    @Test func aClusterAppearsWhenItsEndCompletes() throws {
        let source = "flowchart TD\nsubgraph S\na --> b\nend\nc\n"
        let session = StreamingSession()
        var renders: [StreamRequest] = []
        for (text, final) in prefixes(source) {
            if case .render(let r) = session.update(text, isComplete: final) { renders.append(r) }
        }
        // The empty cut; the header; the subgraph line (nothing new to draw, but a new cut); the edge
        // inside, with no cluster yet; `end` once the newline after it arrives; c; the final update.
        #expect(
            renders.map(\.source)
                == ["", "flowchart TD\n", "flowchart TD\nsubgraph S\n", "flowchart TD\nsubgraph S\na --> b\n", "flowchart TD\nsubgraph S\na --> b\nend\n", source, source]
        )
        guard renders.count == 7 else { return }
        #expect(ids(renders[3]) == ["node:a", "node:b", "edge:a->b#0"])
        #expect(renders[3].heldBack.map(\.code.code) == ["MF1005"])
        #expect(ids(renders[4]) == ["node:a", "node:b", "edge:a->b#0", "cluster:S"])
        guard case .flowchart(let m) = renders[4].model else { throw Failure(description: "no model") }
        #expect(m.nodes[0].parent == "S")
        #expect(renders[6].diagnostics == [])
    }

    @Test func aNodeWhoseIdASubgraphTakesBecomesTheCluster() throws {
        let session = StreamingSession()
        let first = try render(session.update("flowchart TD\nS --> x\nsubgraph S\na\n", isComplete: false))
        #expect(ids(first) == ["node:S", "node:x", "node:a", "edge:S->x#0"])
        let second = try render(session.update("flowchart TD\nS --> x\nsubgraph S\na\nend\n", isComplete: false))
        #expect(ids(second) == ["node:x", "node:a", "edge:S->x#0", "cluster:S"])
    }

    private func direction(_ model: DiagramModel?) -> FlowDirection? {
        guard case .flowchart(let flowchart) = model else { return nil }
        return flowchart.direction
    }

    private func same(_ a: StreamRequest?, _ b: StreamRequest?) -> Bool {
        guard let a, let b else { return a == nil && b == nil }
        return Array(a.source.utf16) == Array(b.source.utf16) && a.isComplete == b.isComplete
    }

    /// Every prefix that does not split a surrogate pair, then the whole source as final.
    private func prefixes(_ source: String) -> [(String, Bool)] {
        let units = Array(source.utf16)
        var out: [(String, Bool)] = []
        for end in 0...units.count {
            if end > 0 && end < units.count && UTF16.isLeadSurrogate(units[end - 1]) { continue }
            out.append((String(decoding: units[0..<end], as: UTF16.self), false))
        }
        out.append((source, true))
        return out
    }

    private func stream(_ source: String, fast: Bool = true) -> [StreamStep] {
        let session = StreamingSession()
        session.fastPath = fast
        return prefixes(source).map { session.update($0.0, isComplete: $0.1) }
    }

    @Test func charByCharRendersOnlyAtStatementBoundaries() {
        let source = "flowchart TD\nA-->B\nB-->C\n"
        let session = StreamingSession()
        var renders: [StreamRequest] = []
        for (text, final) in prefixes(source) {
            if case .render(let r) = session.update(text, isComplete: final) { renders.append(r) }
        }
        // The empty cut first; the header; each edge line; the final update.
        #expect(renders.map(\.source) == ["", "flowchart TD\n", "flowchart TD\nA-->B\n", source, source])
        #expect(renders.map(\.isComplete) == [false, false, false, false, true])
        guard renders.count == 5 else { return }
        #expect(renders[0].model == nil)
        #expect(ids(renders[1]) == [])
        #expect(ids(renders[2]) == ["node:A", "node:B", "edge:A->B#0"])
        #expect(ids(renders[3]) == ["node:A", "node:B", "node:C", "edge:A->B#0", "edge:B->C#0"])
    }

    @Test func theFastPathNeverChangesTheAnswer() {
        for source in samples {
            let fast = stream(source, fast: true)
            let slow = stream(source, fast: false)
            #expect(fast.count == slow.count)
            for i in fast.indices where i < slow.count {
                let a = fast[i]
                let b = slow[i]
                #expect(isUnchanged(a) == isUnchanged(b), "\(source) step \(i)")
                if case .render(let ra) = a, case .render(let rb) = b { #expect(Array(ra.source.utf16) == Array(rb.source.utf16)) }
            }
        }
    }

    /// Statements that a later character completes with no separator: held words, a header that needs
    /// its next token, a trailing newline or indent the next line's first token decides, blocks a space
    /// ends, a `{` the next token completes. The last update of each renders, with or without the
    /// no-parse answer.
    @Test func heldStatementsAreParsedAgain() {
        let cases: [[String]] = [
            ["block-beta\n  a", "block-beta\n  a ", "block-beta\n  a b"],
            ["stateDiagram-v2\nA\ndirection L\n", "stateDiagram-v2\nA\ndirection L\nx"],
            ["stateDiagram-v2\n    [*]", "stateDiagram-v2\n    [*] ", "stateDiagram-v2\n    [*] -"],
            ["erDiagram\nA\ndirection\n", "erDiagram\nA\ndirection\nx"],
            ["erDiagram\nA\nF direction\n    t", "erDiagram\nA\nF direction\n    tx"],
            ["stateDiagram-v2\nA\naccTitle\n", "stateDiagram-v2\nA\naccTitle\nx"],
            ["graph TD", "graph TD ", "graph TD A"],
            ["architecture-beta", "architecture-beta ", "architecture-beta s"],
            ["gitGraph:", "gitGraph: ", "gitGraph: commit"],
            ["pie showDat", "pie showData", "pie showData ", "pie showData t"],
            ["packet-beta", "packet-beta0"],
            ["classDiagram\n", "classDiagram\n "],
            ["classDiagram\n%", "classDiagram\n%%", "classDiagram\n%% "],
            ["classDiagram\nnamespace y", "classDiagram\nnamespace y{c"],
            ["mindmap\n", "mindmap\nr"],
            ["kanban\n  ", "kanban\n  T"],
            ["timeline\n  2020", "timeline\n  2020 ", "timeline\n  2020 :"],
            ["sequenceDiagram\nA->>B: hi\n<", "sequenceDiagram\nA->>B: hi\n</"],
            ["sequenceDiagram\nalt a\nA->>B: hi\nelse ,<>:-", "sequenceDiagram\nalt a\nA->>B: hi\nelse ,<>:-#"],
        ]
        for updates in cases {
            let fast = StreamingSession()
            let slow = StreamingSession()
            slow.fastPath = false
            var last: StreamStep?
            for text in updates {
                let a = fast.update(text, isComplete: false)
                let b = slow.update(text, isComplete: false)
                #expect(StreamingShortcutSweepTests.describe(a) == StreamingShortcutSweepTests.describe(b), "\(updates) at '\(text)'")
                last = a
            }
            if case .render = last {} else { Issue.record("\(updates): the last update renders") }
        }
    }

    @Test func aSessionWithTheNoParseAnswerStreamsLikeOneWithout() {
        for source in samples + ["flowchart TD\nA\n--> B\n", "stateDiagram-v2\n[*] --> A\nA --> B\n"] {
            let units = Array(source.utf16)
            for chunked in [false, true] {
                let updates = StreamingShortcutSweepTests.updates(units, chunked, units.count)
                #expect(StreamingShortcutSweepTests.firstDifference(units, updates) == nil, "\(source)")
            }
        }
    }

    @Test func whileStreamingIdsOnlyGrowAndNothingIsShownOrFailedEarly() {
        for source in samples {
            var last: [String] = []
            let session = StreamingSession()
            for (text, final) in prefixes(source) {
                guard case .render(let r) = session.update(text, isComplete: final) else { continue }
                if !final {
                    #expect(r.diagnostics.isEmpty, "\(source): diagnostics shown while streaming")
                    #expect(text.utf16.starts(with: r.source.utf16))
                    let now = ids(r)
                    #expect(last.allSatisfy(now.contains), "\(source): ids lost at '\(r.source)': \(last) -> \(now)")
                    last = now
                } else {
                    #expect(r.heldBack.isEmpty)
                    #expect(r.diagnostics == Merfolk().parse(source).diagnostics)
                }
            }
        }
    }

    @Test func theCutParseAgreesWithTheFullParseUpToTheCut() {
        for source in samples {
            let session = StreamingSession()
            for (text, final) in prefixes(source) {
                guard case .render(let r) = session.update(text, isComplete: final) else { continue }
                if final || r.source.isEmpty { continue }
                let full = Merfolk().parse(text).statements
                let cut = r.parse.statements
                #expect(cut.count <= full.count)
                for i in cut.indices where i < full.count { #expect(cut[i] == full[i], "\(source) at '\(r.source)'") }
            }
        }
    }

    @Test func aSwallowedBoundaryHoldsTheLastRender() throws {
        let session = StreamingSession()
        let a = try render(session.update("flowchart TD\nA\n", isComplete: false))
        #expect(ids(a) == ["node:A"])
        // "A" then a line starting with a link is one statement: the cut moves back, but A stays.
        #expect(isUnchanged(session.update("flowchart TD\nA\n-->", isComplete: false)))
        #expect(isUnchanged(session.update("flowchart TD\nA\n--> B", isComplete: false)))
        session.fastPath = false
        #expect(isUnchanged(session.update("flowchart TD\nA\n--> B ", isComplete: false)))
        let b = try render(session.update("flowchart TD\nA\n--> B\n", isComplete: false))
        #expect(ids(b) == ["node:A", "node:B", "edge:A->B#0"])
    }

    @Test func anEditThatRemovesTextDrawsLess() throws {
        let session = StreamingSession()
        _ = try render(session.update("flowchart TD\nA --> B\nB --> C\n", isComplete: false))
        let r = try render(session.update("flowchart TD\nA --> B\n", isComplete: false))
        #expect(ids(r) == ["node:A", "node:B", "edge:A->B#0"])
    }

    /// The element ids of each render while `source` streams in one prefix at a time, then as final.
    private func streamedIds(_ source: String, _ ids: (DiagramModel) -> [String]) -> [[String]] {
        let session = StreamingSession()
        var out: [[String]] = []
        for (text, final) in prefixes(source) {
            if case .render(let r) = session.update(text, isComplete: final) { out.append(r.model.map(ids) ?? []) }
        }
        return out
    }

    /// Until its `}` arrives, a line inside an `accDescr {` block reads as a statement of its own, and
    /// the `}` then makes it part of the block: nothing after the `{` is drawn before that, so the line
    /// never appears and then goes. In pie an open `accDescr {` is a lexer error that already cuts its
    /// line short, unless the word follows text the lexer skips (`•accDescr`); in radar it reads as a
    /// name and a brace.
    @Test func anOpenDescriptionHoldsBackWhatFollowsItInPieAndRadar() {
        let pie = "pie\n\"a\" : 1\n•accDescr {\n\"b\" : 2\n}\n\"c\" : 3\n"
        #expect(
            streamedIds(pie) { m in
                guard case .pie(let p) = m else { return [] }
                return p.sections.map(\.elementId)
            } == [[], [], ["node:a"], ["node:a"], ["node:a", "node:c"], ["node:a", "node:c"]]
        )
        let radar = "radar-beta\naxis a, b\naccDescr {\naxis c\n}\naxis d\n"
        #expect(
            streamedIds(radar) { m in
                guard case .radar(let r) = m else { return [] }
                return r.axes.map(\.elementId)
            } == [[], [], ["axis:0", "axis:1"], ["axis:0", "axis:1"], ["axis:0", "axis:1", "axis:2"], ["axis:0", "axis:1", "axis:2"]]
        )
        // The parse of an open block is held: text appended to it without a separator is parsed again,
        // since a `}` may close it.
        #expect(Merfolk().parse("pie\n\"a\" : 1\naccDescr { x").held)
        #expect(Merfolk().parse("radar-beta\naxis a\naccDescr { x").held)
    }

    @Test func theDirectionHoldsUntilTheFinalUpdate() throws {
        let session = StreamingSession()
        let first = try render(session.update("flowchart TD\nA --> B\n", isComplete: false))
        #expect(direction(first.model) == .tb)
        let rewritten = try render(session.update("flowchart LR\nA --> B\nB --> C\n", isComplete: false))
        #expect(direction(rewritten.model) == .tb)
        #expect(rewritten.directionHeld)
        #expect(direction(rewritten.parse.model) == .lr)
        let final = try render(session.update("flowchart LR\nA --> B\nB --> C\n", isComplete: true))
        #expect(direction(final.model) == .lr)
        #expect(!final.directionHeld)
        // A new stream starts with its own direction.
        let next = try render(session.update("flowchart BT\nX\n", isComplete: false))
        #expect(direction(next.model) == .bt)
        #expect(!next.directionHeld)
    }

    @Test func problemsAreHeldBackUntilFinal() throws {
        let session = StreamingSession()
        let streaming = try render(session.update("flowchart TD\nA@{x: [1]} --> B\nC --> D\n", isComplete: false))
        #expect(streaming.diagnostics.isEmpty)
        #expect(streaming.heldBack.map(\.code) == [.unsupportedSyntax])
        #expect(ids(streaming) == ["node:C", "node:D", "edge:C->D#0"])
        let final = try render(session.update("flowchart TD\nA@{x: [1]} --> B\nC --> D\n", isComplete: true))
        #expect(final.diagnostics.map(\.code) == [.unsupportedSyntax])
        #expect(final.heldBack.isEmpty)
    }

    @Test func anUnfinishedTailNeverShowsItsError() throws {
        let session = StreamingSession()
        let r = try render(session.update("flowchart TD\nA --> B\nC[unclosed", isComplete: false))
        #expect(ids(r) == ["node:A", "node:B", "edge:A->B#0"])
        #expect(r.heldBack.isEmpty)
        let fixed = try render(session.update("flowchart TD\nA --> B\nC[unclosed]\n", isComplete: false))
        #expect(ids(fixed) == ["node:A", "node:B", "node:C", "edge:A->B#0"])
    }

    @Test func anotherDiagramTypeFailsOnlyWhenFinal() throws {
        let session = StreamingSession()
        let r = try render(session.update("venn-beta\n", isComplete: false))
        #expect(r.model == nil)
        #expect(r.diagnostics.isEmpty && r.heldBack.isEmpty)
        let final = try render(session.update("venn-beta\n", isComplete: true))
        #expect(final.model == nil)
        #expect(final.diagnostics.map(\.code) == [.unknownDiagramType])
    }

    @Test func aRepeatIsUnchangedAndFinalAlwaysRendersOnce() throws {
        let session = StreamingSession()
        let text = "flowchart TD\nA --> B\n"
        _ = try render(session.update(text, isComplete: false))
        #expect(isUnchanged(session.update(text, isComplete: false)))
        let final = try render(session.update(text, isComplete: true))
        #expect(final.source == text)
        #expect(isUnchanged(session.update(text, isComplete: true)))
        #expect(same(final, session.current))
    }

    @Test func aStreamOverTheLengthLimitKeepsItsLastRender() throws {
        let session = StreamingSession(merfolk: Merfolk(limits: try Limits(maxSourceLength: 30)))
        let r = try render(session.update("flowchart TD\nA --> B\n", isComplete: false))
        #expect(isUnchanged(session.update("flowchart TD\nA --> B\nB --> C\nC --> D\n", isComplete: false)))
        #expect(same(r, session.current))
        let final = try render(session.update("flowchart TD\nA --> B\nB --> C\nC --> D\n", isComplete: true))
        #expect(final.diagnostics.map(\.code) == [.sourceTooLong])
    }

    @Test func anOversizedStreamCostsTheLimitNotItsLength() throws {
        // A megabyte streamed a line at a time, past a 50,000-unit limit: every update past the limit
        // holds the last render without parsing (else this is quadratic). The session's parses are counted
        // with their units: the first update's alone, whatever the stream's length. Past the limit it
        // reads nothing of the text but its length (the check before any other), so a count of what it
        // copies or compares needs none.
        let counter = ParseCounter()
        let session = StreamingSession(merfolk: Merfolk()) { counter.parse($0) }
        let line = "%% " + String(repeating: "x", count: 96) + "\n"
        var text = "flowchart TD\nA --> B\n" + String(repeating: line, count: 499)
        let r = try render(session.update(text, isComplete: false))
        var held = true
        while text.utf8.count < 1_000_000 {
            text += line
            let step = session.update(text, isComplete: false)
            if text.utf8.count > 50_000 && !isUnchanged(step) { held = false }
        }
        #expect(held)
        // The first update's two parses (its text, then its cut), and nothing after.
        let counted: [Int] = [counter.parses, counter.control.workUsed]
        #expect(counted == [2, 22])
        #expect(same(r, session.current))
        let final = try render(session.update(text, isComplete: true))
        #expect(final.diagnostics.map(\.code) == [.sourceTooLong])
        // An oversized stream from the start has nothing to draw, and draws its error at the end.
        let fresh = StreamingSession()
        let empty = try render(fresh.update(text, isComplete: false))
        #expect(empty.source.isEmpty)
        #expect(empty.model == nil)
        #expect(isUnchanged(fresh.update(text + "A --> C\n", isComplete: false)))
    }

    @Test func aTrailingCrIsNotCountedAgainstTheLimitWhileStreaming() throws {
        // The streaming step parses the text without a trailing CR (it may be half a CRLF), so a text
        // over the limit only by that CR is within it there, and draws its statements.
        let source = "graph TD\nA-->B\nC-->D\r"
        let session = StreamingSession(merfolk: Merfolk(limits: try Limits(maxSourceLength: source.utf16.count - 1)))
        let r = try render(session.update(source, isComplete: false))
        #expect(r.source == "graph TD\nA-->B\n")
        #expect(r.parse.statements.count == 2)
        // One more unit is past the limit, CR or not.
        let over = StreamingSession(merfolk: Merfolk(limits: try Limits(maxSourceLength: source.utf16.count - 2)))
        #expect(try render(over.update(source, isComplete: false)).source.isEmpty)
    }

    @Test func coloursComeFromTokensAndStayPutAsTheDiagramGrows() throws {
        let source = samples[0]
        let session = StreamingSession()
        var paints: [String: [String]] = [:]
        for (text, final) in prefixes(source) {
            guard case .render(let r) = session.update(text, isComplete: final) else { continue }
            guard let model = r.model, case .flowchart(let flowchart) = model, !flowchart.nodes.isEmpty else { continue }
            let scene = try #require(Merfolk().scene(model, TestTextMeasurer()).scene)
            var byElement: [String: [String]] = [:]
            var order: [String] = []
            for op in scene.ops {
                guard case .group(let group) = op else { throw Failure(description: "a top-level op that is not a group") }
                if byElement[group.elementId] == nil { order.append(group.elementId) }
                // A stack walk in draw order.
                var out = byElement[group.elementId] ?? []
                var stack: [DrawOp] = group.ops.reversed()
                while let next = stack.popLast() {
                    switch next {
                    case .group(let inner): stack.append(contentsOf: inner.ops.reversed())
                    case .path(let p): out.append("\(try paint(p.fill))/\(try paint(p.stroke?.color))")
                    case .rect(let p): out.append("\(try paint(p.fill))/\(try paint(p.stroke?.color))")
                    case .ellipse(let p): out.append("\(try paint(p.fill))/\(try paint(p.stroke?.color))")
                    case .text(let t): out.append(try paint(t.color))
                    }
                }
                byElement[group.elementId] = out
            }
            for id in order {
                let list = byElement[id] ?? []
                if let before = paints[id] { #expect(before == list, "\(id) changed colour at '\(r.source)'") }
                paints[id] = list
            }
        }
        #expect(!paints.isEmpty)
    }

    private func paint(_ c: ColorRef?) throws -> String {
        switch c {
        case nil: return "none"
        case .token(let name): return name
        case .literal: throw Failure(description: "a literal colour in a v1 scene")
        }
    }
}
