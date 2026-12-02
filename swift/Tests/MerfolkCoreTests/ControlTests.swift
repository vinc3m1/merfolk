import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../ControlTest.kt.
// Cancellation and work budgets in parse, layout and scene.
struct ControlTests {
    private struct Failure: Error {}

    private let merfolk = Merfolk()
    private let source = "flowchart TD\n  A[Start] --> B{Ok?}\n  B -->|yes| C([Done])\n  B -->|no| A\n  C --> D((End))\n"

    private func model() throws -> DiagramModel {
        guard let m = merfolk.parse(source).model else { throw Failure() }
        return m
    }

    /// Units one whole render (parse + scene) uses.
    private func renderWork() throws -> Int {
        let parse = Control()
        _ = merfolk.parse(source, control: parse)
        let scene = Control()
        #expect(merfolk.scene(try model(), TestTextMeasurer(), control: scene).scene != nil)
        return parse.workUsed + scene.workUsed
    }

    /// A counter a `@Sendable` cancellation check can bump.
    private final class Counter: @unchecked Sendable {
        var value = 0
    }

    @Test func aCancelledParseHasNoModelAndOneError() {
        let control = Control()
        control.cancel()
        let result = merfolk.parse(source, control: control)
        #expect(result.model == nil)
        #expect(result.diagnostics.map(\.code) == [.cancelled])
        #expect(control.stopReason == .cancelled)
    }

    @Test func theHostCheckStopsTheParseAtTheNextStatement() {
        // Only the render (this test's thread) calls the check.
        let checks = Counter()
        let control = Control(isCancelled: {
            checks.value += 1
            return checks.value > 2
        })
        let result = merfolk.parse(source, control: control)
        #expect(result.model == nil)
        #expect(result.diagnostics.count == 1)
        #expect(result.diagnostics.first?.code == .cancelled)
        #expect(checks.value == 3)
    }

    @Test func aBudgetCutIsAnErrorAndNoModel() throws {
        let result = merfolk.parse(source, control: Control(workBudget: 3))
        #expect(result.model == nil)
        #expect(result.diagnostics.count == 1)
        let d = try #require(result.diagnostics.first)
        #expect(d.code == .workBudgetExceeded)
        #expect(d.severity == .error)
        #expect(d.message == "This diagram is too complex to draw: it needs more than the work budget of 3 units")
    }

    @Test func workUnitsAreDeterministic() throws {
        let first = try renderWork()
        #expect(first > 0)
        #expect(first == (try renderWork()))
    }

    @Test func theBudgetIsExactlyTheWorkUsed() throws {
        let parse = Control()
        let parsed = merfolk.parse(source, control: parse)
        #expect(parsed.diagnostics == merfolk.parse(source, control: Control(workBudget: parse.workUsed)).diagnostics)
        #expect(merfolk.parse(source, control: Control(workBudget: parse.workUsed - 1)).diagnostics.map(\.code) == [.workBudgetExceeded])

        let scene = Control()
        _ = merfolk.scene(try model(), TestTextMeasurer(), control: scene)
        #expect(merfolk.scene(try model(), TestTextMeasurer(), control: Control(workBudget: scene.workUsed)).scene != nil)
        // Every budget below the full cost stops somewhere in plan, layout or scene, never with a scene.
        for budget in 0..<scene.workUsed {
            let control = Control(workBudget: budget)
            let result = merfolk.scene(try model(), TestTextMeasurer(), control: control)
            #expect(result.scene == nil, "budget \(budget)")
            #expect(result.diagnostics.map(\.code) == [.workBudgetExceeded], "budget \(budget)")
            #expect(control.stopReason == .workBudget)
        }
    }

    @Test func cancellingDuringMeasurementStopsBeforeLayout() throws {
        struct CancelOnMeasure: TextMeasurer {
            let control: Control
            var fingerprint: String { "cancel-on-measure" }

            func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
                control.cancel()
                return TestTextMeasurer().measure(batch)
            }
        }
        let control = Control()
        let result = merfolk.scene(try model(), CancelOnMeasure(control: control), control: control)
        #expect(result.scene == nil)
        #expect(result.diagnostics.map(\.code) == [.cancelled])
    }

    @Test func aLargeLayoutIsCutInsideTheCrossingCount() throws {
        // Ten nodes all wired to ten more: each crossing count costs 100 units for the one rank pair.
        var text = "flowchart TD\n"
        for a in 0..<10 { for b in 0..<10 { text += "  a\(a) --> b\(b)\n" } }
        guard let m = merfolk.parse(text).model else { throw Failure() }
        let full = Control()
        #expect(merfolk.scene(m, TestTextMeasurer(), control: full).scene != nil)
        let cut = Control(workBudget: full.workUsed / 2)
        #expect(merfolk.scene(m, TestTextMeasurer(), control: cut).scene == nil)
        #expect(cut.workUsed > cut.workBudget)
    }

    @Test func measuredTextIsChargedByItsLength() throws {
        // One unit per 8 UTF-16 units of each request's text, as cut to the 2,000-unit label limit.
        func units(_ label: String) throws -> Int {
            guard let m = merfolk.parse("flowchart TD\n  A[\"\(label)\"]\n").model else { throw Failure() }
            let control = Control()
            #expect(merfolk.scene(m, TestTextMeasurer(), control: control).scene != nil)
            return control.workUsed
        }
        let one = try units("a")
        #expect(try units("abcdefg") == one)
        #expect(try units("abcdefgh") == one + 1)
        #expect(try units(String(repeating: "x", count: 800)) == one + 100)
        #expect(try units(String(repeating: "x", count: 3_000)) == one + 250)
        #expect(ChargedMeasurer.textUnits([TextRequest(String(repeating: "x", count: 8), size: 16), TextRequest(String(repeating: "x", count: 17), size: 16)]) == 3)
        // A budget the request fits but its text does not stops the render.
        guard let m = merfolk.parse("flowchart TD\n  A[\"\(String(repeating: "x", count: 800))\"]\n").model else { throw Failure() }
        let cut = Control(workBudget: one + 99)
        let result = merfolk.scene(m, TestTextMeasurer(), control: cut)
        #expect(result.scene == nil)
        #expect(result.diagnostics.map(\.code) == [.workBudgetExceeded])
    }

    @Test func aLongBatchIsMeasuredInCheckedPieces() {
        // 200 requests of 100 units: pieces of at most 64 requests and 4,096 units of text (40 here),
        // each charged and checked before the host measures it, with the answers in order.
        let batch = [TextRequest](repeating: TextRequest(String(repeating: "x", count: 100), size: 16), count: 200)
        final class Host: TextMeasurer, @unchecked Sendable {
            var pieces: [Int] = []
            var fingerprint: String { "pieces" }
            func measure(_ batch: [TextRequest]) -> [TextMeasurement] {
                pieces.append(batch.count)
                return TestTextMeasurer().measure(batch)
            }
        }
        final class Counter: @unchecked Sendable { var checks = 0 }
        let host = Host()
        let counter = Counter()
        let control = Control { counter.checks += 1; return false }
        #expect(ChargedMeasurer(host, control).measure(batch) == TestTextMeasurer().measure(batch))
        #expect(host.pieces == [40, 40, 40, 40, 40])
        #expect(counter.checks == 5)
        #expect(control.workUsed == ChargedMeasurer.textUnits(batch))
        // Stopped part way, the rest is measured as empty text, in one piece.
        host.pieces = []
        let cut = Control(workBudget: 1_000)
        let measured = ChargedMeasurer(host, cut).measure(batch)
        #expect(cut.stopReason == .workBudget)
        #expect(host.pieces == [40, 40, 120])
        #expect(measured.count == batch.count)
        #expect(measured.last == TestTextMeasurer().measure([TextRequest("", size: 16)]).first)
    }

    @Test func parsingIsChargedByTheTextItReads() {
        // One unit per 8 UTF-16 units of the text, a line at a time as a statement step reaches it, in
        // every family, on top of its tokens and statements: a title 8,000 units longer costs 1,000 more.
        func units(_ source: String) -> Int {
            let control = Control()
            #expect(merfolk.parse(source, control: control).model != nil)
            return control.workUsed
        }
        let short = units("pie title T\n\"a\" : 1\n")
        #expect(units("pie title T" + String(repeating: "x", count: 8_000) + "\n\"a\" : 1\n") == short + 1_000)
        #expect(units("flowchart TD\n  A -->|y" + String(repeating: "x", count: 8_000) + "| B\n") == units("flowchart TD\n  A -->|y| B\n") + 1_000)
        // A line is charged once, through its line break, when a step first reaches it; the units add
        // up to the text's length over 8 however the steps fall.
        var text = TextCharge(Array("ab\ncdefgh\nijklmnopqrstuvw".utf16))
        #expect([text.through(1), text.through(2), text.through(5), text.through(9), text.through(100)] == [0, 0, 1, 0, 2])
    }

    @Test func aConfigListIsChargedByItsItems() {
        // A `themeVariables` list of thousands of items is one directive: its text is charged by length,
        // and each item read, each theme variable kept and each of its three derivations a unit (a check
        // every 64 items), so twice the items cost at least five units an item more.
        func source(_ n: Int) -> String {
            "%%{init: {\"themeVariables\": {\"pie1\": [" + [String](repeating: "\"x\"", count: n).joined(separator: ",") + "]}}}%%\npie\n\"a\" : 1\n"
        }
        func units(_ s: String) -> Int {
            let control = Control()
            #expect(merfolk.parse(s, control: control).model != nil)
            return control.workUsed
        }
        let fewer = units(source(1_280))
        let more = units(source(2_560))
        #expect(more - fewer >= 5 * 1_280)
        // A budget the list's reading passes stops the parse there, with no model.
        let result = merfolk.parse(source(2_560), control: Control(workBudget: 1_000))
        #expect(result.model == nil)
        #expect(result.diagnostics.map(\.code) == [.workBudgetExceeded])
    }

    @Test func aStatementPastTheBudgetStopsBeforeItsItems() {
        // An ER `class` of 300 ids by 300 names stores 90,000 names (ids × names, as Mermaid does), charged
        // before any is stored: a budget below that stops the parse at the statement, before its work.
        let source = "erDiagram\na\nclass " + [String](repeating: "a", count: 300).joined(separator: ",") + " "
            + [String](repeating: "x", count: 300).joined(separator: ",") + "\n"
        let full = Control()
        #expect(merfolk.parse(source, control: full).model != nil)
        let cut = Control(workBudget: 50_000)
        let result = merfolk.parse(source, control: cut)
        #expect(result.model == nil)
        #expect(result.diagnostics.map(\.code) == [.workBudgetExceeded])
        #expect(cut.workUsed >= 90_000 && cut.workUsed < full.workUsed)
    }

    @Test func onceStoppedAlwaysStopped() {
        let control = Control(workBudget: 1)
        #expect(control.charge(1))
        #expect(!control.charge(1))
        #expect(!control.charge(0))
        #expect(control.stopReason == .workBudget)
    }

    @Test func theWorkCounterSaturates() {
        let control = Control()
        #expect(control.charge(Int.max - 1))
        #expect(control.charge(Int.max))
        #expect(control.workUsed == Control.unlimited)
    }

    // Kotlin throws IllegalArgumentException; Swift traps on the precondition, so this is an exit test.
    #if os(macOS)
    @Test func aNegativeBudgetIsRejected() async {
        await #expect(processExitsWith: .failure) {
            _ = Control(workBudget: -1)
        }
    }
    #endif
}
