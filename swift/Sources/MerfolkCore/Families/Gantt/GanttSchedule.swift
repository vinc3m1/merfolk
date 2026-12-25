// The scheduling half of Mermaid 12.2.0's ganttDb.js: `getTasks()` (compileTasks, up to eleven
// passes), getStartDate, getEndDate, parseDuration, checkTaskDates, fixTaskDates and isInvalidDate,
// on GanttDates' arithmetic. Internal. Port changes line by line to GanttSchedule.kt.
//
// After obsidianmd/pele@3a2f075, src/diagrams/gantt/db.ts (Copyright (c) 2026 kepano, MIT; Mermaid's
// database is (c) 2015 Knut Sveidqvist, MIT); see THIRD_PARTY_NOTICES.md. merfolk's changes:
// Mermaid's failures kept where Pele chose others (the first task with no start, a task with more
// than three fields, a week token in the date format), invalid dates kept apart from unset ones, the
// work charged to the render's Control (`GanttWork`), and the clock as an input.
//
// A time here is milliseconds (`GanttDates`); NaN is JavaScript's Invalid Date (a Date object, so
// still truthy), and `GanttSchedule.unset` is `undefined` (a task not scheduled yet).

/// One task as `getTasks()` leaves it: `start` and `end` may be `GanttSchedule.unset` or NaN; `renderEnd` is NaN for none.
struct GanttScheduled {
    let start: Double
    let end: Double
    let renderEnd: Double
    let processed: Bool
    let manualEndTime: Bool
}

/// The tasks scheduled, in source order; or `error`, what `getTasks()` throws (Mermaid draws nothing
/// then): `Invalid date:…`, the ten-thousand-day `excludes` failure, or a TypeError (`typeError`) for
/// a first task with no start, a task with more than three fields or a week token in the format.
struct GanttScheduleResult {
    let tasks: [GanttScheduled]
    let error: String?
    let typeError: Bool
}

/// Charges a `Control` for a Gantt chart's work that no other stage counts (scheduling, the excluded-day
/// walks, the axis, measuring), in proportion to its time: a unit for each step (a task compiled, a date
/// parsed, a day walked, a tick, a text measured) and one for every `textUnit` UTF-16 units of text read
/// or written. The units are charged `batch` or more at a time, each charge a check, so a work budget or a
/// cancellation stops the work part way; `stopped` once the control says stop, and the loops that charge
/// then end. Without a control (the conformance hooks) nothing stops. Units are deterministic: the same in
/// Kotlin and Swift.
final class GanttWork {
    private let control: Control?
    private var pending = 0
    private var text = 0

    /// True once the control has said stop.
    private(set) var stopped = false

    init(_ control: Control?) {
        self.control = control
    }

    /// Adds `units` and `textUnits` UTF-16 units of text; charges once `batch` are pending. False once stopped.
    @discardableResult
    func charge(_ units: Int, _ textUnits: Int = 0) -> Bool {
        text += textUnits
        pending += units + text / GanttWork.textUnit
        text %= GanttWork.textUnit
        if pending >= GanttWork.batch { return flush() }
        return !stopped
    }

    /// Charges what is pending (a check even when nothing is); false once stopped.
    @discardableResult
    func flush() -> Bool {
        if stopped { return false }
        let units = pending
        pending = 0
        if let c = control, !c.charge(units) { stopped = true }
        return !stopped
    }

    /// Units charged at once, at least: a check every few tens of microseconds of work.
    static let batch = 256

    /// UTF-16 units of text read or written for one unit.
    static let textUnit = 16
}

final class GanttSchedule {
    private let model: GanttModel
    private let now: Double
    private let tolerant: Bool
    private let work: GanttWork
    private let n: Int
    private var start: [Double]
    private var end: [Double]
    private var renderEnd: [Double]
    private var processed: [Bool]
    private var manual: [Bool]
    private var index: [[UInt16]: Int] = [:] // lookup only, never iterated
    private let template: [UInt16]
    private let dayTest: GanttDayTest
    private let parser: GanttDates.Parser
    private let endParser: GanttDates.Parser
    private var walked: Int64 = 0

    /// Thrown by the scheduling, as getTasks throws.
    private struct Failure: Error {
        let text: String
        let typeError: Bool
    }

    private init(_ model: GanttModel, _ now: Double, _ tolerant: Bool, _ work: GanttWork) {
        self.model = model
        self.now = now
        self.tolerant = tolerant
        self.work = work
        n = model.tasks.count
        start = [Double](repeating: GanttSchedule.unset, count: n)
        end = [Double](repeating: GanttSchedule.unset, count: n)
        renderEnd = [Double](repeating: .nan, count: n)
        processed = [Bool](repeating: false, count: n)
        manual = [Bool](repeating: false, count: n)
        template = MermaidLexing.jsTrim(Array(model.dateFormat.utf16))
        dayTest = GanttDayTest(model, template)
        parser = GanttDates.Parser(template, work)
        endParser = GanttDates.Parser(Array("YYYY-MM-DD".utf16), work)
        for k in 0..<n {
            let key = Array((model.tasks[k].id ?? GanttParser.undefined).utf16)
            if key != Array("__proto__".utf16) { index[key] = k }
        }
    }

    private func run() -> GanttScheduleResult {
        do {
            // Working the date format out: its parse steps, its format, the day test.
            try spend(1, template.count)
            var all = try compileTasks()
            var pass = 0
            while !all && pass < 10 {
                all = try compileTasks()
                pass += 1
            }
        } catch let f as Failure {
            if !tolerant { return GanttScheduleResult(tasks: [], error: f.text, typeError: f.typeError) }
        } catch let e as GanttDateError {
            if !tolerant { return GanttScheduleResult(tasks: [], error: e.message, typeError: true) }
        } catch {
            if !tolerant { return GanttScheduleResult(tasks: [], error: "TypeError", typeError: true) }
        }
        var out: [GanttScheduled] = []
        for k in 0..<n {
            out.append(GanttScheduled(start: start[k], end: end[k], renderEnd: renderEnd[k], processed: processed[k], manualEndTime: manual[k]))
        }
        return GanttScheduleResult(tasks: out, error: nil, typeError: false)
    }

    /// Charges `units` and `textUnits` UTF-16 units of text; stops the schedule once the control says stop.
    private func spend(_ units: Int, _ textUnits: Int = 0) throws {
        if !work.charge(units, textUnits) { throw Failure(text: GanttSchedule.stopped, typeError: false) }
    }

    /// Today at midnight, by the clock given: Mermaid's `new Date()` with `setHours(0, 0, 0, 0)`.
    private func today() -> Double { GanttDates.startOfDay(now) }

    private func find(_ id: [UInt16]) -> Int { index[id] ?? -1 }

    private func compileTasks() throws -> Bool {
        var all = true
        for k in 0..<n {
            try compileTask(k)
            all = all && processed[k]
        }
        return all
    }

    private func compileTask(_ k: Int) throws {
        let task = model.tasks[k]
        try spend(1, (task.start?.utf16.count ?? 0) + (task.end?.utf16.count ?? 0))
        // `rawTasks[pos].raw.startTime.type` on a task with more than three fields, which has none.
        if task.fieldCount > 3 {
            if tolerant { return }
            throw Failure(text: "Cannot read properties of undefined (reading 'type')", typeError: true)
        }
        if let startData = task.start {
            let s = try getStartDate(Array(startData.utf16))
            if s != GanttSchedule.unset { start[k] = s }
        } else {
            let prev = find(Array(task.previousKey.utf16))
            if prev < 0 {
                // Tolerant: the first task starts today, as Pele has it.
                if !tolerant { throw Failure(text: "Cannot read properties of undefined (reading 'endTime')", typeError: true) }
                start[k] = today()
            } else {
                start[k] = end[prev]
            }
        }
        if start[k] == GanttSchedule.unset { return }
        let endData = Array((task.end ?? "").utf16)
        let e = try getEndDate(start[k], endData)
        end[k] = e
        if e == GanttSchedule.unset { return }
        processed[k] = true
        manual[k] = !(try endParser.parseStrict(endData, now)).isNaN
        if work.stopped { throw Failure(text: GanttSchedule.stopped, typeError: false) }
        try checkTaskDates(k)
    }

    /// `str` read with the chart's format, NaN when it is not a date in it; the parser charges its work as it goes.
    private func parse(_ str: [UInt16]) throws -> Double {
        let t: Double
        if !tolerant {
            t = try parser.parseStrict(str, now)
        } else {
            do {
                t = try parser.parseStrict(str, now)
            } catch {
                t = .nan
            }
        }
        if work.stopped { throw Failure(text: GanttSchedule.stopped, typeError: false) }
        return t
    }

    /// `a > b` for JavaScript's Date and undefined: false when either is unset or invalid.
    private func after(_ a: Double, _ b: Double) -> Bool { a != GanttSchedule.unset && b != GanttSchedule.unset && a > b }

    /// getStartDate: a timestamp, `after ids`, a date in the format, else JavaScript's date parser.
    private func getStartDate(_ raw: [UInt16]) throws -> Double {
        let str = MermaidLexing.jsTrim(raw)
        if (template == Array("x".utf16) || template == Array("X".utf16)) && !str.isEmpty && allDigits(str) {
            return GanttDates.timeClip(GanttDates.jsToNumber(str))
        }
        if let ids = referenceIds(str, "after") {
            var latest = -1
            for id in ids {
                let t = find(id)
                if t < 0 { continue }
                if latest < 0 || after(end[t], end[latest]) { latest = t }
            }
            if latest >= 0 { return end[latest] }
            return today()
        }
        let parsed = try parse(str)
        if !parsed.isNaN { return parsed }
        try spend(1, str.count)
        let d = GanttDates.jsDateParse(str)
        let bad = d.isNaN || GanttDates.year(d) < -10000 || GanttDates.year(d) > 10000
        if bad {
            // Tolerant: the task is left unscheduled.
            if tolerant { return GanttSchedule.unset }
            throw Failure(text: "Invalid date:" + utf16String(str), typeError: false)
        }
        return d
    }

    /// `/^keyword\s+(?<ids>[\d\w- ]+)/`: the ids (the group split at single spaces, empty ones
    /// dropped), or nil when `str` does not start so.
    private func referenceIds(_ str: [UInt16], _ keyword: String) -> [[UInt16]]? {
        let kw = Array(keyword.utf16)
        if str.count < kw.count || Array(str[0..<kw.count]) != kw { return nil }
        var k = kw.count
        if k >= str.count || !CharClasses.isJsSpace(str[k]) { return nil }
        while k < str.count && CharClasses.isJsSpace(str[k]) { k += 1 }
        var groupStart = k
        if k >= str.count || !isIdChar(str[k]) {
            // `\s+` gives a space back to the group when it took more than one character and its last is a space.
            if k - 1 > kw.count && str[k - 1] == ch(" ") {
                groupStart = k - 1
            } else {
                return nil
            }
        }
        var e = groupStart
        while e < str.count && isIdChar(str[e]) { e += 1 }
        var out: [[UInt16]] = []
        var from = groupStart
        var i = groupStart
        while i <= e {
            if i == e || str[i] == ch(" ") {
                if i > from { out.append(Array(str[from..<i])) }
                from = i + 1
            }
            i += 1
        }
        return out
    }

    private func isIdChar(_ c: UInt16) -> Bool { CharClasses.isWord(c) || c == ch("-") || c == ch(" ") }

    private func allDigits(_ s: [UInt16]) -> Bool {
        for c in s where !(c >= ch("0") && c <= ch("9")) { return false }
        return true
    }

    /// parseDuration: `/^(\d+(?:\.\d+)?)([Mdhmswy]|ms)$/` on the trimmed text, or nil.
    private func duration(_ str: [UInt16]) -> (Double, String)? {
        var k = 0
        while k < str.count && str[k] >= ch("0") && str[k] <= ch("9") { k += 1 }
        if k == 0 { return nil }
        if k < str.count && str[k] == ch(".") {
            let f = k + 1
            var j = f
            while j < str.count && str[j] >= ch("0") && str[j] <= ch("9") { j += 1 }
            if j > f { k = j }
        }
        let unit = utf16String(str[k...])
        let units = ["M", "d", "h", "m", "s", "w", "y"]
        if unit != "ms" && !(unit.utf16.count == 1 && units.contains(unit)) { return nil }
        return (GanttDates.jsToNumber(Array(str[0..<k])), unit)
    }

    /// getEndDate: `until ids`, a date in the format (a day later with `inclusiveEndDates`), else a duration from `prevTime`.
    private func getEndDate(_ prevTime: Double, _ raw: [UInt16]) throws -> Double {
        let str = MermaidLexing.jsTrim(raw)
        if let ids = referenceIds(str, "until") {
            var earliest = -1
            for id in ids {
                let t = find(id)
                if t < 0 { continue }
                if earliest < 0 || after(start[earliest], start[t]) { earliest = t }
            }
            if earliest >= 0 { return start[earliest] }
            return today()
        }
        let parsed = try parse(str)
        if !parsed.isNaN { return model.inclusiveEndDates ? GanttDates.add(parsed, 1.0, "d") : parsed }
        // `dayjs(prevTime)`: an unset start cannot get here; an invalid one stays invalid.
        guard let d = duration(str) else { return prevTime }
        let next = GanttDates.add(prevTime, d.0, d.1)
        return next.isNaN ? prevTime : next
    }

    /// checkTaskDates and fixTaskDates: the end moved out by a day for each excluded day the task covers.
    private func checkTaskDates(_ k: Int) throws {
        if model.excludes.isEmpty || manual[k] { return }
        var cursor = GanttDates.add(start[k], 1.0, "d")
        var endTime = end[k]
        let maxEnd = GanttDates.add(endTime, 10000.0, "d")
        var invalid = false
        var render = Double.nan
        var days: Int64 = 0
        while cursor <= endTime {
            // Mermaid's walk is bounded only by the task's span and its 10,000 days past the end.
            if days >= GanttSchedule.taskWalkDays || (tolerant && walked >= GanttSchedule.tolerantWalkDays) {
                if tolerant { break }
                throw Failure(text: GanttSchedule.tooMuchWork, typeError: false)
            }
            try spend(1, dayTest.textPerDay)
            days += 1
            walked += 1
            if !invalid { render = endTime }
            invalid = tolerant ? isInvalidDateTolerant(cursor) : try dayTest.isInvalid(cursor)
            if invalid {
                endTime = GanttDates.add(endTime, 1.0, "d")
                if endTime > maxEnd {
                    if tolerant { break }
                    throw Failure(text: "Failed to find a valid date that was not excluded by `excludes` after 10,000 iterations.", typeError: false)
                }
            }
            cursor = GanttDates.add(cursor, 1.0, "d")
        }
        end[k] = endTime
        renderEnd[k] = render
    }

    private func isInvalidDateTolerant(_ date: Double) -> Bool {
        (try? dayTest.isInvalid(date)) ?? false
    }

    /// JavaScript's `undefined` for a time: a task not scheduled (yet). Never a real time, which is finite or NaN.
    static let unset = -Double.infinity

    /// The excluded-day walk's bound for one task: 20,000 days, about 55 years. Mermaid's own walk is
    /// bounded only by the task's span and its 10,000 days past the end, so a task of millennia takes
    /// it seconds. The whole chart's walk is bounded by the work budget instead: each day is charged.
    private static let taskWalkDays: Int64 = 20_000

    /// The bound when drawing a chart Mermaid cannot schedule (tolerant): the tasks after it are drawn
    /// without the days the walk would add.
    private static let tolerantWalkDays: Int64 = 50_000

    /// merfolk's own bound was reached (`taskWalkDays`): Mermaid may schedule the chart.
    static let tooMuchWork = "The Gantt chart takes too much work to schedule"

    /// Why a schedule ended when its work was stopped (the scene reports the stop instead).
    private static let stopped = "The Gantt chart's schedule was stopped"

    /// `getTasks()` for `model` with the clock at `now` (wall-clock milliseconds). `tolerant` goes on
    /// where Mermaid fails, for drawing: a first task with no start starts today, and a task Mermaid
    /// cannot schedule (an invalid date, more than three fields) is left unscheduled. The work is
    /// charged to `work`; once it says stop, the result is cut short and the caller reports the stop.
    static func schedule(_ model: GanttModel, _ now: Double, tolerant: Bool = false, work: GanttWork = GanttWork(nil)) -> GanttScheduleResult {
        GanttSchedule(model, now, tolerant, work).run()
    }

    /// Mermaid's `isInvalidDate(date, dateFormat, excludes, includes)`, with the chart's weekend; `template` is the trimmed format.
    static func isInvalidDate(_ model: GanttModel, _ template: [UInt16], _ date: Double) throws -> Bool {
        try isInvalidDate(template, model.includes.map { Array($0.utf16) }, model.excludes.map { Array($0.utf16) }, model.weekend, date)
    }

    static func isInvalidDate(_ template: [UInt16], _ includes: [[UInt16]], _ excludes: [[UInt16]], _ weekend: String, _ date: Double) throws -> Bool {
        let formatted = try GanttDates.format(date, template)
        let dateOnly = GanttDates.isoDate(date)
        if includes.contains(formatted) || includes.contains(dateOnly) { return false }
        let weekendStart = weekend == "friday" ? 5 : 6
        let iso = GanttDates.isoWeekday(date)
        if excludes.contains(Array("weekends".utf16)) && (iso == weekendStart || iso == weekendStart + 1) { return true }
        // parity: fixed ASCII weekday names.
        if excludes.contains(Array(GanttDates.weekdayName(GanttDates.weekday(date)).lowercased().utf16)) { return true }
        return excludes.contains(formatted) || excludes.contains(dateOnly)
    }
}

/// `GanttSchedule.isInvalidDate` for one chart, for walking many days: its `includes` and `excludes`
/// as sets, the entries that are dates (as `YYYY-MM-DD` prints them) as sets of day numbers, and the
/// weekdays it excludes as flags. With the format `YYYY-MM-DD` the formatted date is the date-only one
/// for every time, so no day is formatted; with any other format each day still is, as Mermaid does
/// (an entry may match a format's text in many ways), and a format dayjs cannot print still throws.
final class GanttDayTest {
    private let model: GanttModel
    private let template: [UInt16]
    private let includes: Set<[UInt16]> // lookup only, never iterated
    private let excludes: Set<[UInt16]> // lookup only, never iterated
    private let includeDays: Set<Int64> // lookup only, never iterated
    private let excludeDays: Set<Int64> // lookup only, never iterated
    private let weekends: Bool
    private let weekendStart: Int
    private let weekdays: [Bool]
    private let format: GanttDates.Format

    /// Whether each day is formatted: not with `YYYY-MM-DD` (its text is the date-only one), nor with a
    /// format whose text is always longer than every entry (it matches none), unless the format throws.
    private let formats: Bool

    /// The UTF-16 units of text a day's test reads and writes, to charge with the day.
    let textPerDay: Int

    init(_ model: GanttModel, _ template: [UInt16]) {
        self.model = model
        self.template = template
        includes = Set(model.includes.map { Array($0.utf16) })
        let excludeSet = Set(model.excludes.map { Array($0.utf16) })
        excludes = excludeSet
        includeDays = GanttDayTest.days(model.includes)
        excludeDays = GanttDayTest.days(model.excludes)
        weekends = excludeSet.contains(Array("weekends".utf16))
        weekendStart = model.weekend == "friday" ? 5 : 6
        // parity: fixed ASCII weekday names.
        weekdays = (0..<7).map { excludeSet.contains(Array(GanttDates.weekdayName($0).lowercased().utf16)) }
        format = GanttDates.Format(template)
        formats = template != Array("YYYY-MM-DD".utf16) &&
            (format.error != nil || format.minLength <= GanttDayTest.longest(model.includes, model.excludes))
        textPerDay = formats ? template.count : 0
    }

    /// Whether `date` is excluded; throws where the format does.
    func isInvalid(_ date: Double) throws -> Bool {
        if !date.isFinite { return try GanttSchedule.isInvalidDate(model, template, date) }
        let day = kotlinLong(GanttDates.dayOf(date))
        let formatted = !formats ? nil : try format.format(date)
        if includeDays.contains(day) || (formatted.map { includes.contains($0) } ?? false) { return false }
        let iso = GanttDates.isoWeekday(date)
        if weekends && (iso == weekendStart || iso == weekendStart + 1) { return true }
        if weekdays[GanttDates.weekday(date)] { return true }
        return excludeDays.contains(day) || (formatted.map { excludes.contains($0) } ?? false)
    }

    /// The longest entry of `a` and `b`, in UTF-16 units.
    private static func longest(_ a: [String], _ b: [String]) -> Int {
        var most = 0
        for e in a { most = max(most, e.utf16.count) }
        for e in b { most = max(most, e.utf16.count) }
        return most
    }

    /// The day numbers of the `entries` that `YYYY-MM-DD` prints for some day (only those match a date-only text).
    private static func days(_ entries: [String]) -> Set<Int64> {
        var out = Set<Int64>()
        for e in entries {
            if let d = isoDay(Array(e.utf16)) { out.insert(d) }
        }
        return out
    }

    /// The day `e` is the `YYYY-MM-DD` text of, or nil: its year as `padStart(4, '0')` writes one, then `-MM-DD`.
    private static func isoDay(_ e: [UInt16]) -> Int64? {
        let n = e.count
        let dash = UInt16(UInt8(ascii: "-"))
        if n < 7 || e[n - 6] != dash || e[n - 3] != dash { return nil }
        guard let month = twoDigits(e, n - 5), let date = twoDigits(e, n - 2) else { return nil }
        var prefix = Array(e[0..<(n - 6)])
        // A negative year shorter than four characters is padded with zeros before its sign: `00-5`.
        var z = 0
        while z < prefix.count && prefix[z] == UInt16(UInt8(ascii: "0")) { z += 1 }
        if z < prefix.count && prefix[z] == dash { prefix = Array(prefix[z...]) }
        guard let year = longValue(prefix) else { return nil }
        if year < -300_000 || year > 300_000 { return nil }
        // parity: integers, not doubles.
        let day = GanttDates.daysFromCivil(year, Int64(month), Int64(date))
        return GanttDates.isoDate(Double(day) * GanttDates.msPerDay) == e ? day : nil
    }

    /// Kotlin's `toLongOrNull` on ASCII text: an optional sign, then decimal digits (others fail the round trip anyway).
    private static func longValue(_ s: [UInt16]) -> Int64? {
        var i = 0
        var negative = false
        if i < s.count && (s[i] == UInt16(UInt8(ascii: "-")) || s[i] == UInt16(UInt8(ascii: "+"))) {
            negative = s[i] == UInt16(UInt8(ascii: "-"))
            i += 1
        }
        if i >= s.count || s.count - i > 18 { return nil }
        var v: Int64 = 0
        while i < s.count {
            let c = s[i]
            if c < 48 || c > 57 { return nil }
            v = v * 10 + Int64(c - 48)
            i += 1
        }
        return negative ? -v : v
    }

    private static func twoDigits(_ s: [UInt16], _ i: Int) -> Int? {
        let a = s[i]
        let b = s[i + 1]
        if a < 48 || a > 57 || b < 48 || b > 57 { return nil }
        // parity: UTF-16 units, not doubles.
        return Int(a - 48) * 10 + Int(b - 48)
    }
}
