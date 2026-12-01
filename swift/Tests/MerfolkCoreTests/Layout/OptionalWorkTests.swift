import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../layout/OptionalWorkTest.kt.
// Layout within the work budget (docs/design/2026-12-01-render-limits.md; Control.swift). The unit
// counts are the same in both cores, so a budget stops both at the same place.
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
        // It reached the views' budget of 50,000,000 units in 9 ms before Pele's units were weighed by
        // their cost: the track assignment charged 256 units for every pair of pieces it looked at.
        let control = Control(workBudget: Validator.workBudget)
        let result = try render(Self.threeRanks, control, Validator.viewport, .adaptive)
        #expect(result.scene != nil)
        #expect(codes(result) == [])
        #expect(control.workUsed == Self.threeRanksViewUnits)
        // Stable: the same layout every time, and the same as with no budget at all.
        let again = try render(Self.threeRanks, Control(workBudget: Validator.workBudget), Validator.viewport, .adaptive)
        #expect(try json(result) == json(again))
        #expect(try json(result) == json(render(Self.threeRanks, Control(), Validator.viewport, .adaptive)))
    }

    // The render-limits probe's "three ranks of crossings" (tools/perf/budget/inputs.py).
    static let threeRanks: String = {
        var s = "flowchart TD\n"
        for i in 0..<16 {
            for j in 0..<15 { s += "a\(i)-->b\((i * 7 + j) % 16)\nb\(i)-->c\((i * 5 + j) % 16)\n" }
        }
        return s
    }()

    // The same in Kotlin (OptionalWorkTest.kt).
    static let threeRanksViewUnits = 47_990
}
