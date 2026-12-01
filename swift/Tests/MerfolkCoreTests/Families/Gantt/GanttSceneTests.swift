import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../families/gantt/GanttSceneTest.kt.
// Gantt charts that cost the most to schedule and draw.
struct GanttSceneTests {
    private func render(_ source: String) -> Bool {
        let merfolk = Merfolk()
        guard let model = merfolk.parse(source).model else { return false }
        for width in [Double.infinity, 358.0] {
            if merfolk.scene(model, TestTextMeasurer(), viewport: Viewport(WidthClass.of(width)), policy: .adaptive).scene == nil { return false }
        }
        return true
    }

    @Test func worstCaseInputsStayFast() {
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
        // A debug build: the slowest takes about 0.9 s here (a release build: under 60 ms a scene).
        for input in inputs {
            var drawn = true
            let (ms, bound) = cpuTime(bound: 5000) { drawn = render(input) }
            let start = (String(input.utf16.prefix(60)) ?? "").split(separator: "\n", omittingEmptySubsequences: false).joined(separator: " ")
            print("gantt worst case: \(ms) ms for \(start)")
            #expect(drawn, "no scene for input starting \(start)")
            #expect(ms < bound, "took \(ms) ms on input starting \(start), bound \(bound)")
        }
    }
}
