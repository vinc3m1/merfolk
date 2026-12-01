import Testing
@testable import MerfolkCore

// The tick interval of whole weeks, against d3-time 3.1's `timeSunday.every(n)` under TZ=UTC. Same cases,
// in the same order, as kotlin/merfolk-core/src/test/.../families/gantt/GanttAxisTest.kt.
struct GanttAxisTests {
    private func d(_ y: Int, _ mo: Int, _ day: Int, _ h: Int = 0, _ mi: Int = 0) -> Double {
        GanttDates.date(Double(y), Double(mo), Double(day), Double(h), Double(mi), 0.0, 0.0)
    }

    private func weeks(_ step: Double) throws -> GanttAxis.Interval {
        try #require(GanttAxis.every(GanttAxis.week, step, 0))
    }

    @Test func aStepOfWeeksFarFromAnyTaskGivesNoTick() throws {
        // tickInterval 200000week: the first tick after 2024-01-10 is in the year 5803, so none is drawn.
        let interval = try weeks(200000.0)
        #expect(interval.floor(d(2024, 0, 10)) == d(1969, 11, 28))
        #expect(interval.ceil(d(2024, 0, 10)) == d(5803, 0, 23))
        #expect(interval.range(d(2024, 0, 10), d(2024, 0, 13) + 1.0, GanttAxis.maxTicks).isEmpty)
    }

    @Test func aTickMoreThanAHundredThousandWeeksAwayIsFound() throws {
        let interval = try weeks(150000.0)
        #expect(interval.floor(d(4000, 0, 1)) == d(1969, 11, 28))
        #expect(interval.offset(d(1970, 0, 1, 5, 6), 2) == d(7719, 7, 10, 5, 6))
        #expect(interval.range(d(1970, 0, 1), d(5000, 0, 1), GanttAxis.maxTicks) == [d(4844, 9, 16)])
    }

    @Test func aSmallStepBeforeTheEpoch() throws {
        let interval = try weeks(3.0)
        #expect(interval.floor(d(1960, 5, 1)) == d(1960, 4, 22))
        #expect(interval.offset(d(1960, 5, 1, 7), 1) == d(1960, 5, 15, 7))
    }
}
