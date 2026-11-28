import Testing
@_spi(Preview) @testable import MerfolkCore

// Inputs under the source length limit that once took seconds (the 2026-11-27 design review): each is
// parsed in both modes and drawn as authored and fitted to a phone, in bounded time. Same cases, in
// the same order, as kotlin/merfolk-core/src/test/.../AdversarialInputTest.kt.
struct AdversarialInputTests {
    private static func md(_ body: String) -> String { "graph TD\nA[\"`\(body)`\"]" }

    private static func rep(_ s: String, _ n: Int) -> String { String(repeating: s, count: n) }

    private static func classDefs(_ header: String, _ node: (Int) -> String, _ nodes: Int) -> String {
        header + "\nclassDef c " + [String](repeating: "stroke-width:1px", count: 1_400).joined(separator: ",") + "\n"
            + (0..<nodes).map(node).joined()
    }

    private static let cases: [(String, String)] = [
        // Markdown labels: marked's rules scan ahead from every start on text that never closes.
        ("emphasis that never closes", md(rep("**a ", 12_000))),
        ("single emphasis", md(rep("*a ", 16_000))),
        ("underscores", md(rep("_a ", 16_000))),
        ("nested emphasis", md(rep("*", 20_000) + "a" + rep("*", 20_000))),
        ("HTML comments never closed", md(rep("<!--", 12_000))),
        ("processing instructions", md(rep("<?", 20_000))),
        ("strikethrough never closed", md(rep("~~a~ ", 9_000))),
        ("links never closed", md(rep("[a](", 12_000))),
        ("a link title of escaped quotes", md("[a](x \"" + rep("\\\"", 20_000))),
        ("code spans in link labels", md(rep("[`a", 15_000))),
        ("escapes", md(rep("\\!", 20_000))),
        ("URL trailing punctuation", md("www.a" + rep(")", 40_000))),
        ("an address domain", md("a@" + rep("a.-", 15_000))),
        ("autolink addresses", md(rep("<a@", 15_000))),
        ("address characters", md(rep("~", 45_000) + "a")),
        ("many long Markdown labels", "graph TD\n" + (0..<20).map { "n\($0)[\"`" + rep("**a ", 600) + "`\"]\n" }.joined()),
        ("a state label read as Markdown", "stateDiagram-v2\ns1: " + rep("**a ", 12_000)),
        ("a requirement text read as Markdown", "requirementDiagram\nrequirement r {\n  text: \"" + rep("**a ", 12_000) + "\"\n}"),
        // A label past the length limit is drawn cut.
        ("a long plain label", "graph TD\nA[\"" + rep("x ", 24_000) + "\"]"),
        // classDef with thousands of declarations on thousands of elements.
        ("flowchart classDef", classDefs("graph TD", { "n\($0):::c\n" }, 1_900)),
        ("class diagram classDef", classDefs("classDiagram", { "class n\($0):::c\n" }, 1_500)),
        ("state classDef", classDefs("stateDiagram-v2", { "n\($0):::c\n" }, 1_900)),
        ("ER classDef", classDefs("erDiagram", { "n\($0):::c\n" }, 1_900)),
        ("block classDef", classDefs("block-beta", { "n\($0)\nclass n\($0) c\n" }, 1_000)),
        ("requirement classDef", classDefs("requirementDiagram", { "element n\($0) {\n}\nclass n\($0) c\n" }, 700)),
        // Journeys with thousands of actors.
        ("a task with thousands of actors", "journey\nsection S\nTask: 5: " + (0..<7_000).map { "a\($0)" }.joined(separator: ",")),
        (
            "many tasks with many actors",
            "journey\nsection S\n" + (0..<300).map { t in "T\(t): 5: " + (0..<20).map { a in "a\(a)\(t)" }.joined(separator: ",") + "\n" }.joined()
        ),
        // Sequence diagrams with thousands of nested activations.
        ("nested activations", "sequenceDiagram\n" + rep("A->>+B: x\n", 4_900)),
        ("activations between messages", "sequenceDiagram\n" + rep("activate B\nA->>B: x\n", 2_400)),
        (
            "activations ended in the middle",
            "sequenceDiagram\nA->>B: x\n" + rep("activate A\nactivate B\n", 1_100) + "A->>B: y\n" + rep("deactivate A\n", 1_100)
        ),
        ("activations and deactivations", "sequenceDiagram\n" + rep("A->>+B: x\nB-->>-A: y\n", 2_300)),
    ]

    private func run(_ source: String) -> String? {
        let merfolk = Merfolk()
        var lenient: ParseResult?
        for mode in [ParseMode.strict, .lenient] {
            let parsed = merfolk.parse(source, mode: mode)
            if parsed.diagnostics.contains(where: { $0.code == .internalError }) { return "\(parsed.diagnostics)" }
            lenient = parsed
        }
        guard let model = lenient?.model else { return "no model" }
        for width in [Double.infinity, 358.0] {
            let result = merfolk.scene(model, TestTextMeasurer(), viewport: Viewport(WidthClass.of(width)), policy: .adaptive)
            if result.scene == nil { return "\(result.diagnostics)" }
        }
        return nil
    }

    @Test func adversarialInputsStayFast() {
        // Both parses and both scenes: in a release build each case takes 4 to 150 ms here, the most
        // for the 4,900-message sequence diagrams (their size, not their activations); in a debug
        // build up to 2 s.
        for (name, source) in Self.cases {
            #expect(source.utf16.count <= 50_000, "\(name): \(source.utf16.count) units")
            var problem: String?
            let ms = cpuMillis(5_000) { problem = run(source) }
            print("adversarial input: \(ms) ms for \(name)")
            #expect(problem == nil, "\(name): \(problem ?? "")")
            #expect(ms < 5_000, "took \(ms) ms on \(name)")
        }
    }

    private func texts(_ ops: [DrawOp]) -> [String] {
        var out: [String] = []
        var stack: [DrawOp] = ops.reversed()
        while let op = stack.popLast() {
            switch op {
            case .text(let t): out.append(t.text)
            case .group(let g): stack.append(contentsOf: g.ops.reversed())
            default: break
            }
        }
        return out
    }

    @Test func aLabelPastTheLimitIsDrawnCutWithAWarning() throws {
        let source = "graph TD\nA[\"" + Self.rep("x", 2_500) + "\"]\nB[\"" + Self.rep("y", 2_000) + "\"]"
        for mode in [ParseMode.strict, .lenient] {
            let parsed = Merfolk().parse(source, mode: mode)
            let warnings = parsed.diagnostics.filter { $0.code == .labelTooLong }
            #expect(warnings.count == 1, "\(parsed.diagnostics)")
            let w = try #require(warnings.first)
            #expect(w.severity == .warning)
            #expect(w.message == "A label is longer than the limit of 2000 characters; it is drawn cut, ending in …")
            #expect(w.range.start == 9)
        }
        guard case .flowchart(let model) = try #require(Merfolk().parse(source).model) else {
            Issue.record("not a flowchart")
            return
        }
        // The model keeps the whole text.
        #expect(model.nodes.first?.label.utf16.count == 2_500)
        let scene = try #require(Merfolk().scene(.flowchart(model), TestTextMeasurer()).scene)
        let drawn = texts(scene.ops)
        #expect(drawn.first { $0.utf16HasPrefix("x") } == Self.rep("x", 1_999) + "…")
        #expect(drawn.first { $0.utf16HasPrefix("y") } == Self.rep("y", 2_000))
        // A surrogate pair at the cut is kept whole or left out, never split.
        #expect(TextRequest(Self.rep("a", 1_998) + Self.rep("😀", 10), size: 16.0).text == Self.rep("a", 1_998) + "…")
        #expect(TextRequest(Self.rep("a", 1_997) + Self.rep("😀", 10), size: 16.0).text == Self.rep("a", 1_997) + "😀…")
    }

    @Test func aMarkdownLabelIsLexedOnlyToTheLimit() throws {
        let parsed = Merfolk().parse(Self.md("**bold** " + Self.rep("x", 3_000)))
        #expect(parsed.diagnostics.contains { $0.code == .labelTooLong })
        guard case .flowchart(let model) = try #require(parsed.model), let node = model.nodes.first else {
            Issue.record("no flowchart node")
            return
        }
        #expect(node.label.utf16.count == 2_000 - 4)
        #expect(node.label.utf16HasSuffix("x…"))
        #expect(node.labelSpans == [TextSpan(0, 4, TextStyle(weight: 700, italic: false))])
    }

    @Test func theLexerChargesTheWorkBudget() {
        // One unit per unit of a Markdown label's text, where the parser reads it: a budget that the
        // statements alone fit stops on the label.
        let source = Self.md(Self.rep("**a ", 500))
        let used = Control()
        _ = Merfolk().parse(source, control: used)
        let withoutLabel = Control()
        _ = Merfolk().parse("graph TD\nA[\"`a`\"]", control: withoutLabel)
        #expect(used.workUsed >= withoutLabel.workUsed + 1_900, "\(used.workUsed) and \(withoutLabel.workUsed)")
        let tight = Control(workBudget: withoutLabel.workUsed + 100)
        let stopped = Merfolk().parse(source, control: tight)
        #expect(stopped.diagnostics.map(\.code) == [.workBudgetExceeded])
    }

    @Test func anOversizedSourceIsRejectedReadingOnlyTheLimit() throws {
        let huge = "graph TD\n" + Self.rep("x", 20_000_000)
        var diagnostics: [Diagnostic] = []
        let ms = cpuMillis(200) { diagnostics = Merfolk().parse(huge).diagnostics }
        #expect(ms < 200, "took \(ms) ms")
        #expect(diagnostics.map(\.code) == [.sourceTooLong])
        let d = try #require(diagnostics.first)
        #expect(d.message == "The source is longer than the limit of 50000 characters")
        #expect(d.range == SourceRange(start: 50_000, end: 50_001, startLine: 2, startColumn: 49_992, endLine: 2, endColumn: 49_993))
        // A surrogate pair at the limit is the character past it, whole.
        let pair = Self.rep("x", 10) + "😀"
        let limits = try Limits(maxSourceLength: 10)
        #expect(Merfolk(limits: limits).parse(pair).diagnostics.first?.range == SourceRange(start: 10, end: 12, startLine: 1, startColumn: 11, endLine: 1, endColumn: 13))
    }
}
