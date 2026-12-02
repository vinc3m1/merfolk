import Testing
@testable import MerfolkCore

// The tick interval of whole weeks, against d3-time 3.1's `timeSunday.every(n)` under TZ=UTC, and the time
// scale's own ticks against d3-scale 4.0.3's `scaleTime().domain([a, b]).ticks(count)` (d3-array 3.2.5, d3-time
// 3.1.1, as Mermaid 12.2.0 installs them) under TZ=UTC. Same cases, in the same order, as
// kotlin/merfolk-core/src/test/.../families/gantt/GanttAxisTest.kt.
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

    private let y = 31536000000.0
    private let last = 8.64e15
    private let day = 86400000.0

    @Test func aCountBelowTwoWithNoTickTriesTwiceTheCount() {
        // d3-array's tickSpec: with count 1 no multiple of 1000 lies in 1001..1999, so it takes count 2 (500).
        #expect(GanttAxis.autoTicks(1001.0, 1999.0, 1.0) == [1500.0])
        #expect(GanttAxis.autoTicks(1001.0, 1999.0, 1.5) == [1500.0])
        #expect(GanttAxis.autoTicks(1201.0, 1799.0, 1.0) == [1500.0])
        #expect(GanttAxis.autoTicks(0.0, 1600.0, 1.0) == [0.0, 1000.0])
        // Years 2071 to 2169: count 1's step of 100 years has no multiple in them, so count 2's step of 50.
        #expect(GanttAxis.autoTicks(y * 101.0, y * 199.0, 1.0) == [4102444800000.0, 5680281600000.0])
        #expect(GanttAxis.autoTicks(y * 101.0, y * 199.0, 0.7) == [4102444800000.0, 5680281600000.0])
        #expect(GanttAxis.autoTicks(y * 30.0, y * 39.0, 1.0) == [946684800000.0])
        #expect(GanttAxis.autoTicks(y * -39.0, y * -30.0, 1.0) == [-946771200000.0])
        // Count 0.5 picks the 2-second interval, which has no tick here; below 0.5 there is no second try.
        #expect(GanttAxis.autoTicks(1001.0, 1999.0, 0.5).isEmpty)
        #expect(GanttAxis.autoTicks(1001.0, 1999.0, 0.4).isEmpty)
    }

    @Test func ticksAtTheEndsOfTime() throws {
        // The last date there is takes a tick; a range from the first has none (d3's ceiling floors the
        // invalid date a millisecond before it).
        #expect(GanttAxis.autoTicks(last, last, 10.0) == [last])
        #expect(GanttAxis.autoTicks(last - 1.0, last, 10.0) == [last - 1.0, last])
        #expect(GanttAxis.autoTicks(last - 5000.0, last, 10.0) == (0..<11).map { last - 5000.0 + 500.0 * Double($0) })
        #expect(GanttAxis.autoTicks(last - 10.0 * day, last, 10.0) == (0..<11).map { last - 10.0 * day + day * Double($0) })
        let days = try #require(GanttAxis.every(GanttAxis.day, 1.0, 0))
        #expect(GanttAxis.ticks(days, last - 3.0 * day, last) == [last - 3.0 * day, last - 2.0 * day, last - day, last])
        let hours = try #require(GanttAxis.every(GanttAxis.hour, 1.0, 0))
        #expect(GanttAxis.ticks(hours, last - day, last) == (0..<25).map { last - day + 3600000.0 * Double($0) })
        #expect(GanttAxis.autoTicks(-last, -last + 5000.0, 10.0).isEmpty)
        #expect(GanttAxis.ticks(days, -last, -last + 3.0 * day).isEmpty)
        #expect(GanttAxis.ticks(days, -last + 1.0, -last + 3.0 * day) == [-last + day, -last + 2.0 * day, -last + 3.0 * day])
        #expect(GanttAxis.autoTicks(-last + 1.0, -last + 5000.0, 10.0) == (0..<10).map { -last + 500.0 + 500.0 * Double($0) })
    }
}
