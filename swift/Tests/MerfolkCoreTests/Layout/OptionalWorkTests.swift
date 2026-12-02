import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../layout/OptionalWorkTest.kt.
// Optional layout work stops at its share of the work budget, and the diagram still draws
// (docs/design/2026-12-01-render-limits.md; Control.swift). The unit counts are the same in both
// cores, so a budget stops both at the same place.
struct OptionalWorkTests {
    private let merfolk = Merfolk()

    /// A render as a view makes it: the parse and the scene on one `control`.
    private func render(
        _ source: String, _ control: Control, _ viewport: Viewport = .unbounded, _ policy: LayoutPolicy = .asAuthored
    ) throws -> SceneResult {
        let model = try #require(merfolk.parse(source, control: control).model)
        return merfolk.scene(model, TestTextMeasurer(), control: control, viewport: viewport, policy: policy)
    }

    private func json(_ result: SceneResult) throws -> String { Json.write(try SceneJson.scene(try #require(result.scene))) }

    private func codes(_ result: SceneResult) -> [String] { result.diagnostics.map { $0.code.code } }

    @Test func aFlowchartOf480EdgesDrawsWithinTheViewsBudget() throws {
        // It reached the views' budget, then 50,000,000 units, in 9 ms before Pele's units were weighed
        // by their cost: the track assignment charged 256 units for every pair of pieces it looked at.
        let control = Control(workBudget: Control.defaultWorkBudget)
        let result = try render(Self.threeRanks, control, Validator.viewport, .adaptive)
        #expect(result.scene != nil)
        #expect(codes(result) == [])
        #expect(control.workUsed == Self.threeRanksViewUnits)
        #expect(!control.optionalCut)
        // Stable: the same layout every time, and the same as with no budget at all.
        let again = try render(Self.threeRanks, Control(workBudget: Control.defaultWorkBudget), Validator.viewport, .adaptive)
        #expect(try json(result) == json(again))
        #expect(try json(result) == json(render(Self.threeRanks, Control(), Validator.viewport, .adaptive)))
    }

    @Test func crossingReductionStopsAtItsShareAndTheDiagramStillDraws() throws {
        let full = Control()
        let unbounded = try render(Self.twoRanks, full)
        #expect(codes(unbounded) == [])
        #expect(full.workUsed == Self.twoRanksUnits)

        // 13,321 units: enough for the parse and the layout's mandatory work, not for all of its crossing
        // reduction.
        let control = Control(workBudget: 13_321)
        let cut = try render(Self.twoRanks, control)
        #expect(cut.scene != nil)
        #expect(control.stopReason == nil)
        #expect(control.optionalCut)
        #expect(codes(cut) == ["MF3013"])
        #expect(cut.diagnostics.first?.severity == .info)
        #expect(control.workUsed == Self.twoRanksCutUnits)
        // The order found before the share ran out: not the whole reduction's, the same every time.
        #expect(try json(unbounded) != json(cut))
        #expect(try json(cut) == json(render(Self.twoRanks, Control(workBudget: 13_321))))

        // Too small for the mandatory work as well: the budget's error alone.
        let over = try render(Self.twoRanks, Control(workBudget: 5_000))
        #expect(over.scene == nil)
        #expect(codes(over) == ["MF3004"])
    }

    @Test func thePlannersRefitsStopAtTheirShare() throws {
        let phone = Viewport(WidthClass.of(358.0))
        let free = try render(Self.leftToRight, Control(), phone, .adaptive)
        let freeReport = try #require(free.scene).report
        #expect(freeReport.layouts == 4)
        #expect(freeReport.adaptations == [Adaptations.compactSpacing, Adaptations.flipDirection])
        #expect(codes(free) == [])

        // The first layout and one refit fit the share; the wrapped and flipped rungs do not.
        let control = Control(workBudget: 379)
        let capped = try render(Self.leftToRight, control, phone, .adaptive)
        let report = try #require(capped.scene).report
        #expect(report.layouts == 2)
        #expect(report.adaptations == [Adaptations.compactSpacing])
        #expect(codes(capped) == ["MF3013"])
        #expect(control.workUsed == Self.leftToRightCutUnits)

        // Less: no refit at all, the diagram as authored.
        let authored = try render(Self.leftToRight, Control(workBudget: 229), phone, .adaptive)
        #expect(try #require(authored.scene).report.layouts == 1)
        #expect(try #require(authored.scene).report.adaptations == [])
        #expect(codes(authored) == ["MF3013"])
    }

    @Test func aShareIsHalfOfWhatIsLeftAndEndsOnlyItsOwnWork() {
        #expect(Control().shareEnd() == Control.unlimited)
        let control = Control(workBudget: 1_000)
        #expect(control.charge(200))
        #expect(control.shareEnd() == 600)
        let previous = control.openShare(control.shareEnd())
        // Inside the share a nested one gets half of the share's rest.
        #expect(control.shareEnd() == 400)
        #expect(control.charge(400))
        #expect(!control.charge(1), "past the share's end")
        #expect(control.stopReason == nil)
        #expect(control.optionalCut)
        control.closeShare(previous)
        #expect(control.charge(1), "the render goes on")
        #expect(!control.charge(1_000))
        #expect(control.stopReason == .workBudget)
    }

    // The render-limits probe's "three ranks of crossings" (tools/perf/budget/inputs.py).
    static let threeRanks: String = {
        var s = "flowchart TD\n"
        for i in 0..<16 {
            for j in 0..<15 { s += "a\(i)-->b\((i * 7 + j) % 16)\nb\(i)-->c\((i * 5 + j) % 16)\n" }
        }
        return s
    }()

    // conformance/fixtures/flowchart-layout/optional-work-share: two ranks of 60 nodes, 480 edges.
    static let twoRanks: String = {
        var s = "flowchart TD\n"
        var x = 12345
        func next() -> Int {
            x = (x * 1_103_515_245 + 12345) & 0x7FFF_FFFF
            return x
        }
        for _ in 0..<480 {
            _ = next()
            let a = next() % 60
            let b = next() % 60
            s += "n0_\(a)-->n1_\(b)\n"
        }
        return s
    }()

    // conformance/fixtures/flowchart-phone-fit/refits-share.
    static let leftToRight = "flowchart LR\n"
        + "  A[Collect the requirements] --> B[Write the design document] --> C[Review it with the team]\n"
        + "  C --> D[Build the first version] --> E[Test it on real phones] --> F[Ship it to the store]\n"
        + "  B --> G[Plan the release] --> F\n"

    // The same in Kotlin (OptionalWorkTest.kt).
    static let threeRanksViewUnits = 48_516
    static let twoRanksUnits = 16_545
    static let twoRanksCutUnits = 13_229
    static let leftToRightCutUnits = 294
}
