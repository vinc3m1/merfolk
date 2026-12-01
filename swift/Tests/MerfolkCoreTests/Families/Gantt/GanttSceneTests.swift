import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/gantt/GanttSceneTest.kt.
// Gantt charts that cost the most to schedule and draw, each with the units its three stages charge as
// the performance gate runs them, the same in Kotlin and Swift: work that grows too fast either charges
// more units (here) or takes more time per unit, which the gate's coverage check fails (these are its
// hostile inputs `gantt scene 0` to `5`, tools/perf/budget/inputs.py).
struct GanttSceneTests {
    /// The lenient parse, the scene as authored and the adaptive scene at 390 points: the units each
    /// charged, or nil for no scene.
    private func render(_ source: String) -> [Int]? {
        let merfolk = Merfolk()
        let parse = Control()
        guard let model = merfolk.parse(source, control: parse).model else { return nil }
        let scene = Control()
        if merfolk.scene(model, TestTextMeasurer(), control: scene).scene == nil { return nil }
        let adaptive = Control()
        if merfolk.scene(model, TestTextMeasurer(), control: adaptive, viewport: Viewport(WidthClass.of(390)), policy: .adaptive).scene == nil { return nil }
        return [parse.workUsed, scene.workUsed, adaptive.workUsed]
    }

    @Test func worstCaseInputsChargeTheirUnits() {
        var manyDates: [String] = []
        var day = GanttDates.date(2014.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0)
        for _ in 0..<4_000 {
            manyDates.append(String(decoding: GanttDates.isoDate(day), as: UTF16.self))
            day = GanttDates.add(day, 1.0, "d")
        }
        let inputs = [
            // The excluded-day walk of a task of millennia (found by fuzzing): it stops at its bound.
            "gantt\n    dateFormat YYYY-MM-DD\n    excludes not a date\n    section A\n    Long task :a1, 2014-01-06, 8000005d\n    Next :after a1, 5d\n",
            // ... with a format other than YYYY-MM-DD, which formats every day it walks.
            "gantt\n    dateFormat DD.MM.YYYY HH:mm\n    excludes weekends, not a date\n    section A\n    Long task :a1, 06.01.2014 10:30, 8000005d\n    Next :after a1, 5d\n",
            // Many tasks of decades: about 410,000 days of the walk, each charged to the budget.
            "gantt\n    dateFormat YYYY-MM-DD\n    excludes weekends\n    section A\n" + (0..<21).map { "    T\($0) :2014-01-06, 14000d\n" }.joined(),
            // Thousands of excluded dates, each day of a long task looked up among them.
            "gantt\n    dateFormat YYYY-MM-DD\n    excludes \(manyDates.joined(separator: ","))\n    section A\n    Long task :a1, 2014-01-06, 30000d\n    Next :after a1, 5d\n",
            // Many sections: each task's section looked up among them.
            "gantt\n    dateFormat YYYY-MM-DD\n" + (0..<1_100).map { "section S\($0)\nT\($0) :t\($0), 2014-01-01, 1d\n" }.joined(),
            // ... and in compact mode, which places each section's tasks on rows.
            "---\nconfig:\n  gantt:\n    displayMode: compact\n---\ngantt\n    dateFormat YYYY-MM-DD\n" +
                (0..<1_100).map { "section S\($0 % 40)\nT\($0) :t\($0), 2014-01-01, \($0 % 7 + 1)d\n" }.joined(),
        ]
        let expected: [[Int]?] = [
            [43, 40_121, 40_373],
            [46, 40_132, 40_384],
            [202, 411_972, 412_086],
            [5542, 40_111, 40_393],
            [15_409, 14_197, 14_175],
            [15_243, 13_353, 13_075],
        ]
        #expect(inputs.map(render) == expected)
    }
}
