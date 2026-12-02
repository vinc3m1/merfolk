// The Gantt chart's time axis, as Mermaid 12.2.0 draws it with d3: d3-scale's time scale ticks
// (d3-time 3.1 intervals and their `every`, d3-array 3.2's tickStep) and d3-time-format 4.1's
// formatter with the en-US locale, on GanttDates' calendar (UTC as the local zone). Internal. Port
// changes line by line to GanttAxis.kt. Arithmetic, sqrt and floor only (tools/check-float-ops.sh):
// d3's floor of log10 of the step, and its 10 to the k, are worked out with exact powers of ten.
//
// d3 is Copyright 2010-2026 Mike Bostock, ISC licence; after obsidianmd/pele@3a2f075,
// src/diagrams/gantt/axis.ts (Copyright (c) 2026 kepano, MIT). See THIRD_PARTY_NOTICES.md.

enum GanttAxis {
    static let millisecond = 0
    static let second = 1
    static let minute = 2
    static let hour = 3
    static let day = 4
    static let week = 5
    static let month = 6
    static let year = 7

    private static let dSecond = 1000.0
    private static let dMinute = 60000.0
    private static let dHour = 3600000.0
    private static let dDay = 86400000.0
    private static let dWeek = 604800000.0
    private static let dMonth = 2592000000.0
    private static let dYear = 31536000000.0

    /// The most ticks one axis gets: more is a broken range, and the rest are left out.
    static let maxTicks = 20000

    /// One d3 time interval, `unit.every(step)`: `unit` one of the constants above, `step` at least 1,
    /// `weekStart` the first day of a week (0 Sunday … 6 Saturday).
    struct Interval {
        let unit: Int
        let step: Double
        let weekStart: Int

        private func floorBase(_ t: Double) -> Double {
            switch unit {
            case GanttAxis.millisecond: return t
            case GanttAxis.second: return t - Double(GanttDates.milliseconds(t))
            case GanttAxis.minute: return t - Double(GanttDates.milliseconds(t)) - Double(GanttDates.seconds(t)) * GanttAxis.dSecond
            case GanttAxis.hour:
                return t - Double(GanttDates.milliseconds(t)) - Double(GanttDates.seconds(t)) * GanttAxis.dSecond -
                    Double(GanttDates.minutes(t)) * GanttAxis.dMinute
            case GanttAxis.day: return GanttDates.startOfDay(t)
            case GanttAxis.week:
                return GanttDates.startOfDay(GanttDates.setDate(t, Double(GanttDates.dateOf(t) - (GanttDates.weekday(t) + 7 - weekStart) % 7)))
            case GanttAxis.month: return GanttDates.startOfDay(GanttDates.setDate(t, 1.0))
            default: return GanttDates.startOfDay(GanttDates.setDate(GanttDates.setMonth(t, 0.0), 1.0))
            }
        }

        private func offsetBase(_ t: Double, _ n: Double) -> Double {
            switch unit {
            case GanttAxis.millisecond: return GanttDates.timeClip(t + n)
            case GanttAxis.second: return GanttDates.timeClip(t + n * GanttAxis.dSecond)
            case GanttAxis.minute: return GanttDates.timeClip(t + n * GanttAxis.dMinute)
            case GanttAxis.hour: return GanttDates.timeClip(t + n * GanttAxis.dHour)
            case GanttAxis.day: return GanttDates.setDate(t, Double(GanttDates.dateOf(t)) + n)
            case GanttAxis.week: return GanttDates.setDate(t, Double(GanttDates.dateOf(t)) + n * 7.0)
            case GanttAxis.month: return GanttDates.setMonth(t, Double(GanttDates.month(t)) + n)
            default: return GanttDates.setFullYear(t, Double(GanttDates.year(t)) + n)
            }
        }

        /// d3's `field` (none for weeks and milliseconds), which `every` tests a multiple of the step against.
        private func field(_ t: Double) -> Double {
            switch unit {
            case GanttAxis.second: return Double(GanttDates.seconds(t))
            case GanttAxis.minute: return Double(GanttDates.minutes(t))
            case GanttAxis.hour: return Double(GanttDates.hours(t))
            case GanttAxis.day: return Double(GanttDates.dateOf(t) - 1)
            case GanttAxis.month: return Double(GanttDates.month(t))
            default: return Double(GanttDates.year(t))
            }
        }

        /// For weeks: `interval.count(0, d)`, whole weeks from the one 1970-01-01 is in.
        private func weeksFromEpoch(_ t: Double) -> Double { ((floorBase(t) - floorBase(0.0)) / GanttAxis.dWeek).rounded(.down) }

        private func test(_ t: Double) -> Bool {
            if unit == GanttAxis.week { return weeksFromEpoch(t).truncatingRemainder(dividingBy: step) == 0.0 }
            return field(t).truncatingRemainder(dividingBy: step) == 0.0
        }

        /// `work`, when given, is charged a unit for each step of the walk to a time the step's test passes.
        func floor(_ t0: Double, _ work: GanttWork? = nil) -> Double {
            var t = t0
            if t.isNaN { return t }
            if step <= 1.0 { return floorBase(t) }
            switch unit {
            case GanttAxis.millisecond: return (t / step).rounded(.down) * step
            case GanttAxis.year:
                t = GanttDates.setFullYear(t, (Double(GanttDates.year(t)) / step).rounded(.down) * step)
                return GanttDates.startOfDay(GanttDates.setDate(GanttDates.setMonth(t, 0.0), 1.0))
            // interval.filter's walk back a week at a time, in one step: weeks are not bounded by a
            // field, so the passing week can be any number of weeks back.
            case GanttAxis.week:
                t = floorBase(t)
                if t.isNaN { return t }
                return offsetBase(t, -weeksPastMultiple(t))
            default: break
            }
            // interval.filter: floor, then back a millisecond until the test passes. A field comes round
            // within a year, so the guard never gives up; if it did, there is no tick (d3 has no guard).
            var guardCount = 0
            while true {
                t = floorBase(t)
                if t.isNaN || test(t) { return t }
                if guardCount >= 100000 { return Double.nan }
                work?.charge(1)
                t -= 1.0
                guardCount += 1
            }
        }

        /// For weeks: how many weeks `t`'s week is past the last one whose count is a multiple of the step.
        private func weeksPastMultiple(_ t: Double) -> Double {
            let r = weeksFromEpoch(t).truncatingRemainder(dividingBy: step)
            return r < 0.0 ? r + step : r
        }

        func offset(_ t0: Double, _ n: Int, _ work: GanttWork? = nil) -> Double {
            var t = t0
            if t.isNaN { return t }
            if step <= 1.0 { return offsetBase(t, Double(n)) }
            switch unit {
            case GanttAxis.millisecond: return GanttDates.timeClip(t + Double(n) * step)
            case GanttAxis.year: return GanttDates.setFullYear(t, Double(GanttDates.year(t)) + Double(n) * step)
            // interval.filter's walk on a week at a time, in one step per tick.
            case GanttAxis.week:
                var k = 0
                while k < n {
                    if t.isNaN { return t }
                    t = offsetBase(t, step - weeksPastMultiple(t))
                    k += 1
                }
                return t
            default: break
            }
            var k = 0
            while k < n {
                var guardCount = 0
                repeat {
                    t = offsetBase(t, 1.0)
                    work?.charge(1)
                    guardCount += 1
                } while !t.isNaN && !test(t) && guardCount < 100000
                if !t.isNaN && !test(t) { return Double.nan }
                k += 1
            }
            return t
        }

        /// `interval.ceil`: d3 floors `new Date(t - 1)`, which is no date a millisecond before the first one there is, so that has no ceiling (and a range from it no ticks).
        func ceil(_ t: Double, _ work: GanttWork? = nil) -> Double { floor(offset(floor(GanttDates.timeClip(t - 1.0), work), 1, work), work) }

        /// `interval.range(start, stop)`: every tick from the first at or after `start` to before `stop`.
        /// `work`, when given, is charged a unit a tick and the walks' steps, and ends the ticks once it
        /// says stop.
        func range(_ start0: Double, _ stop: Double, _ limit: Int, _ work: GanttWork? = nil) -> [Double] {
            var out: [Double] = []
            var start = ceil(start0, work)
            if !(start < stop) { return [] }
            while true {
                if out.count >= limit { break }
                if let work, !work.charge(1) { break }
                let previous = start
                out.append(previous)
                start = floor(offset(start, 1, work), work)
                if !(previous < start && start < stop) { break }
            }
            return out
        }
    }

    /// `unit.every(step)`, or nil where d3 gives null (a step that is not a whole number above 0 after flooring).
    static func every(_ unit: Int, _ step0: Double, _ weekStart: Int) -> Interval? {
        let step = step0.rounded(.down)
        if step.isNaN || step.isInfinite || !(step > 0.0) { return nil }
        return Interval(unit: unit, step: step, weekStart: weekStart)
    }

    private static let autoUnits = [second, second, second, second, minute, minute, minute, minute, hour, hour, hour, hour, day, day, week, month, month, year]
    private static let autoSteps: [Double] = [1.0, 5.0, 15.0, 30.0, 1.0, 5.0, 15.0, 30.0, 1.0, 3.0, 6.0, 12.0, 1.0, 2.0, 1.0, 1.0, 3.0, 1.0]
    private static let autoDurations: [Double] = [
        dSecond, 5 * dSecond, 15 * dSecond, 30 * dSecond, dMinute, 5 * dMinute, 15 * dMinute, 30 * dMinute,
        dHour, 3 * dHour, 6 * dHour, 12 * dHour, dDay, 2 * dDay, dWeek, dMonth, 3 * dMonth, dYear,
    ]

    /// 10 to the `k`, exactly while it is representable (|k| up to 22), as repeated products.
    private static func pow10(_ k: Int) -> Double {
        var r = 1.0
        if k >= 0 {
            var i = 0
            while i < k {
                r *= 10.0
                i += 1
            }
            return r
        }
        var i = 0
        while i < -k {
            r *= 10.0
            i += 1
        }
        return 1.0 / r
    }

    /// The floor of log10 of a finite positive `x`, by exact powers of ten.
    private static func floorLog10(_ x: Double) -> Int {
        var k = 0
        if x >= 1.0 {
            while k < 400 && pow10(k + 1) <= x { k += 1 }
            return k
        }
        while k > -400 && pow10(k) > x { k -= 1 }
        return k
    }

    /// d3-array's tickStep for an increasing range: tickSpec's increment, which tickSpec works out again
    /// with twice the count when no tick of the first fits in the range and the count is from 0.5 to 2.
    private static func tickStep(_ start: Double, _ stop: Double, _ count0: Double) -> Double {
        var count = count0
        while true {
            let step = (stop - start) / (count > 0.0 ? count : 0.0)
            // An empty range: d3's log10 of 0 is -Infinity, which ends in a step of 0.
            if step == 0.0 { return 0.0 }
            if !(step > 0.0) || step.isInfinite { return .nan }
            let power = floorLog10(step)
            let error = step / pow10(power)
            let factor = error >= (50.0).squareRoot() ? 10.0 : (error >= (10.0).squareRoot() ? 5.0 : (error >= (2.0).squareRoot() ? 2.0 : 1.0))
            let inc: Double
            var i1: Double
            var i2: Double
            if power < 0 {
                inc = pow10(-power) / factor
                i1 = GanttDates.jsRound(start * inc)
                i2 = GanttDates.jsRound(stop * inc)
                if i1 / inc < start { i1 += 1.0 }
                if i2 / inc > stop { i2 -= 1.0 }
            } else {
                inc = pow10(power) * factor
                i1 = GanttDates.jsRound(start / inc)
                i2 = GanttDates.jsRound(stop / inc)
                if i1 * inc < start { i1 += 1.0 }
                if i2 * inc > stop { i2 -= 1.0 }
            }
            if i2 < i1 && 0.5 <= count && count < 2.0 {
                count *= 2.0
                continue
            }
            return power < 0 ? 1.0 / inc : inc
        }
    }

    /// d3's time scale `ticks(count)` from `start` to `stop` (increasing), with its choice of interval; `work` as `Interval.range`.
    static func autoTicks(_ start: Double, _ stop: Double, _ count: Double, _ work: GanttWork? = nil) -> [Double] {
        if start.isNaN || stop.isNaN { return [] }
        let target = (stop - start) / count
        // bisector.right on the durations.
        var i = 0
        if target.isNaN {
            i = autoDurations.count
        } else {
            while i < autoDurations.count && autoDurations[i] <= target { i += 1 }
        }
        let interval: Interval?
        if i == autoDurations.count {
            interval = every(year, tickStep(start / dYear, stop / dYear, count), 0)
        } else if i == 0 {
            let s = tickStep(start, stop, count)
            interval = every(millisecond, s.isNaN ? s : (s > 1.0 ? s : 1.0), 0)
        } else {
            let k = target / autoDurations[i - 1] < autoDurations[i] / target ? i - 1 : i
            interval = every(autoUnits[k], autoSteps[k], 0)
        }
        guard let chosen = interval else { return [] }
        return chosen.range(start, stop + 1.0, maxTicks, work)
    }

    /// The ticks of `interval.range(start, stop + 1)`, for Mermaid's `tickInterval`; `work` as `Interval.range`.
    static func ticks(_ interval: Interval, _ start: Double, _ stop: Double, _ work: GanttWork? = nil) -> [Double] {
        if start.isNaN || stop.isNaN { return [] }
        return interval.range(start, stop + 1.0, maxTicks, work)
    }

    /// dayjs's duration of `every` `unit`s in milliseconds (a month is a twelfth of 365 days), for Mermaid's tick count guard.
    static func durationMs(_ unit: Int, _ every: Double) -> Double {
        let ms: Double
        switch unit {
        case millisecond: ms = 1.0
        case second: ms = dSecond
        case minute: ms = dMinute
        case hour: ms = dHour
        case day: ms = dDay
        case week: ms = dWeek
        default: ms = 2628000000.0
        }
        return every * ms
    }

    // ---- d3-time-format, en-US ----

    private static let shortWeekdays = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"]
    private static let shortMonths = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]

    private static func item(_ a: [String], _ i: Int) -> String { i >= 0 && i < a.count ? a[i] : "" }

    /// d3's `pad(value, fill, width)`.
    private static func pad(_ value: Int, _ fill: String, _ width: Int) -> String {
        let sign = value < 0 ? "-" : ""
        // parity: value is an Int.
        let digits = String(value < 0 ? -Int64(value) : Int64(value))
        let count = digits.utf16.count
        if count >= width { return sign + digits }
        return sign + String(repeating: fill, count: width - count) + digits
    }

    private static let sunday = Interval(unit: week, step: 1.0, weekStart: 0)
    private static let monday = Interval(unit: week, step: 1.0, weekStart: 1)
    private static let thursday = Interval(unit: week, step: 1.0, weekStart: 4)
    private static let days = Interval(unit: day, step: 1.0, weekStart: 0)
    private static let years = Interval(unit: year, step: 1.0, weekStart: 0)

    /// `interval.count(start, end)`: whole intervals between the two after flooring both.
    private static func count(_ interval: Interval, _ start: Double, _ end: Double, _ length: Double) -> Int {
        kotlinInt(((interval.floor(end) - interval.floor(start)) / length).rounded(.down))
    }

    /// d3's dISO: the Thursday of the ISO week.
    private static func isoThursday(_ t: Double) -> Double {
        let d = GanttDates.weekday(t)
        return d >= 4 || d == 0 ? thursday.floor(t) : thursday.ceil(t)
    }

    /// `d3.timeFormat(specifier)(t)`, or, once it is longer than `limit` UTF-16 units, the part of it
    /// written so far (a label is cut to its limit, so the rest is never drawn or measured). `work`,
    /// when given, is charged a unit a directive, those of `%c`, `%x` and `%X` included.
    static func format(_ specifier: [UInt16], _ t: Double, _ limit: Int = Int.max, _ work: GanttWork? = nil) -> String {
        var out: [UInt16] = []
        var j = 0
        var i = 0
        let n = specifier.count
        func at(_ k: Int) -> UInt16 { k >= 0 && k < n ? specifier[k] : 0 }
        while i < n {
            if at(i) == ch("%") {
                out.append(contentsOf: specifier[min(j, i)..<i])
                i += 1
                var c = i < n ? at(i) : 0
                var pad: String?
                switch c {
                case ch("-"): pad = ""
                case ch("_"): pad = " "
                case ch("0"): pad = "0"
                default: pad = nil
                }
                if pad != nil {
                    i += 1
                    c = i < n ? at(i) : 0
                } else {
                    pad = c == ch("e") ? " " : "0"
                }
                if c != 0 {
                    if let d = directive(c, t, pad ?? "0", work) {
                        out.append(contentsOf: d.utf16)
                    } else {
                        out.append(c)
                    }
                }
                j = i + 1
                work?.charge(1)
                if out.count > limit { return utf16String(out) }
            }
            i += 1
        }
        if j < n { out.append(contentsOf: specifier[j..<n]) }
        return utf16String(out)
    }

    private static func directive(_ c: UInt16, _ t: Double, _ p: String, _ work: GanttWork?) -> String? {
        switch c {
        case ch("a"): return item(shortWeekdays, GanttDates.weekday(t))
        case ch("A"): return GanttDates.weekdayName(GanttDates.weekday(t))
        case ch("b"): return item(shortMonths, GanttDates.month(t))
        case ch("B"): return GanttDates.monthName(GanttDates.month(t))
        case ch("c"): return format(Array("%x, %X".utf16), t, Int.max, work)
        case ch("d"), ch("e"): return pad(GanttDates.dateOf(t), p, 2)
        case ch("f"): return pad(GanttDates.milliseconds(t), p, 3) + "000"
        case ch("g"): return pad(GanttDates.year(isoThursday(t)) % 100, p, 2)
        case ch("G"): return pad(GanttDates.year(isoThursday(t)) % 10000, p, 4)
        case ch("H"): return pad(GanttDates.hours(t), p, 2)
        case ch("I"): return pad(GanttDates.hours(t) % 12 == 0 ? 12 : GanttDates.hours(t) % 12, p, 2)
        case ch("j"): return pad(1 + count(days, years.floor(t), t, dDay), p, 3)
        case ch("L"): return pad(GanttDates.milliseconds(t), p, 3)
        case ch("m"): return pad(GanttDates.month(t) + 1, p, 2)
        case ch("M"): return pad(GanttDates.minutes(t), p, 2)
        case ch("p"): return GanttDates.hours(t) >= 12 ? "PM" : "AM"
        case ch("q"): return String(1 + GanttDates.month(t) / 3)
        case ch("Q"): return JsNumber.string(t)
        case ch("s"): return JsNumber.string((t / 1000.0).rounded(.down))
        case ch("S"): return pad(GanttDates.seconds(t), p, 2)
        case ch("u"): return String(GanttDates.weekday(t) == 0 ? 7 : GanttDates.weekday(t))
        case ch("U"): return pad(count(sunday, years.floor(t) - 1.0, t, dWeek), p, 2)
        case ch("V"):
            let d = isoThursday(t)
            let yearStart = years.floor(d)
            return pad(count(thursday, yearStart, d, dWeek) + (GanttDates.weekday(yearStart) == 4 ? 1 : 0), p, 2)
        case ch("w"): return String(GanttDates.weekday(t))
        case ch("W"): return pad(count(monday, years.floor(t) - 1.0, t, dWeek), p, 2)
        case ch("x"): return format(Array("%-m/%-d/%Y".utf16), t, Int.max, work)
        case ch("X"): return format(Array("%-I:%M:%S %p".utf16), t, Int.max, work)
        case ch("y"): return pad(GanttDates.year(t) % 100, p, 2)
        case ch("Y"): return pad(GanttDates.year(t) % 10000, p, 4)
        case ch("Z"): return "+0000"
        case ch("%"): return "%"
        default: return nil
        }
    }
}
