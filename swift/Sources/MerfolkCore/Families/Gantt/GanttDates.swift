// Dates for Gantt charts, without a platform calendar: internal. Port changes line by line to
// GanttDates.kt.
//
// A time is a Double, milliseconds since 1970-01-01T00:00 on the wall clock, as JavaScript's Date
// holds it; NaN is JavaScript's Invalid Date. There is no time zone: merfolk reads every date as
// Mermaid does in a browser whose zone is UTC (no daylight saving, so a day is always 24 hours),
// which is how the oracle records Mermaid (tools/oracle, `TZ=UTC`). The arithmetic is ECMAScript's
// (MakeDay, MakeTime, MakeDate, TimeClip and the setters), in whole numbers held in doubles, with
// floor only (tools/check-float-ops.sh), so Kotlin and Swift give the same bits.
//
// On it: the parts of dayjs 1.11 that Mermaid's gantt code uses, with the plugins it loads (custom
// parse format, advanced format, ISO week) and the English locale: strict parsing against a format,
// formatting, and `add`; and V8's `Date.parse` (Mermaid's fallback for a start date that does not
// fit the format). After obsidianmd/pele@3a2f075, src/diagrams/gantt/dates.ts (Copyright (c) 2026
// kepano, MIT), which ports dayjs (Copyright (c) 2018-present iamkun, MIT); V8's
// src/date/dateparser-inl.h and dateparser.cc (Copyright 2011 the V8 project authors, BSD-3-Clause).
// See THIRD_PARTY_NOTICES.md. Text is UTF-16 code units, compared unit by unit as JavaScript does.

/// Where dayjs throws a TypeError inside Mermaid's scheduling (a week or zone name format token).
struct GanttDateError: Error {
    let message: String
}

enum GanttDates {
    static let msPerDay = 86400000.0
    static let msPerHour = 3600000.0
    static let msPerMinute = 60000.0
    static let msPerSecond = 1000.0

    /// JavaScript's largest time value, 8.64e15 ms.
    static let maxTime = 8.64e15

    static let months = [
        "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November",
        "December",
    ]
    static let weekdays = ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"]

    static func monthName(_ i: Int) -> String { i >= 0 && i < months.count ? months[i] : "" }

    static func weekdayName(_ i: Int) -> String { i >= 0 && i < weekdays.count ? weekdays[i] : "" }

    // ---- ECMAScript's date arithmetic ----

    /// ToIntegerOrInfinity on a finite double: truncation toward zero.
    static func trunc(_ x: Double) -> Double { x < 0.0 ? -(-x).rounded(.down) : x.rounded(.down) }

    /// TimeClip: NaN outside ±8.64e15, else the time truncated (never -0).
    static func timeClip(_ t: Double) -> Double {
        if t.isNaN || t.isInfinite { return .nan }
        if abs(t) > maxTime { return .nan }
        return trunc(t) + 0.0
    }

    /// Days from 1970-01-01 to `y`-`m`-`d` (proleptic Gregorian, `m` 1 to 12), Howard Hinnant's days_from_civil.
    static func daysFromCivil(_ y0: Int64, _ m: Int64, _ d: Int64) -> Int64 {
        let y = m <= 2 ? y0 - 1 : y0
        let era = (y >= 0 ? y : y - 399) / 400
        let yoe = y - era * 400
        let mp = (m + 9) % 12
        let doy = (153 * mp + 2) / 5 + d - 1
        let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    /// MakeDay, as V8 does it: NaN for a year outside ±1,000,000 or a month outside ±10,000,000.
    static func makeDay(_ year: Double, _ month: Double, _ date: Double) -> Double {
        if year.isNaN || year.isInfinite || month.isNaN || month.isInfinite || date.isNaN || date.isInfinite { return .nan }
        let y = trunc(year)
        let m = trunc(month)
        let dt = trunc(date)
        if y < -1000000.0 || y > 1000000.0 || m < -10000000.0 || m > 10000000.0 { return .nan }
        let mi = kotlinLong(m)
        var ym = kotlinLong(y) + mi / 12
        var mn = mi % 12
        if mn < 0 {
            mn += 12
            ym -= 1
        }
        return Double(daysFromCivil(ym, mn + 1, 1)) + dt - 1.0
    }

    /// MakeTime: `((h * 3600000 + m * 60000) + s * 1000) + ms`, each truncated first.
    static func makeTime(_ h: Double, _ m: Double, _ s: Double, _ ms: Double) -> Double {
        if h.isNaN || h.isInfinite || m.isNaN || m.isInfinite || s.isNaN || s.isInfinite || ms.isNaN || ms.isInfinite { return .nan }
        return trunc(h) * msPerHour + trunc(m) * msPerMinute + trunc(s) * msPerSecond + trunc(ms)
    }

    /// MakeDate.
    static func makeDate(_ day: Double, _ time: Double) -> Double {
        if day.isNaN || day.isInfinite || time.isNaN || time.isInfinite { return .nan }
        let tv = day * msPerDay + time
        if tv.isNaN || tv.isInfinite { return .nan }
        return tv
    }

    /// `new Date(y, M, d, h, m, s, ms)` (and `Date.UTC`, the same here): a year from 0 to 99 is 1900 plus it.
    static func date(_ y: Double, _ mo: Double, _ d: Double, _ h: Double, _ mi: Double, _ s: Double, _ ms: Double) -> Double {
        var yr = y
        if !y.isNaN {
            let yi = y.isInfinite ? y : trunc(y)
            if yi >= 0.0 && yi <= 99.0 { yr = 1900.0 + yi }
        }
        return timeClip(makeDate(makeDay(yr, mo, d), makeTime(h, mi, s, ms)))
    }

    /// The day number of `t` (finite).
    static func dayOf(_ t: Double) -> Double { (t / msPerDay).rounded(.down) }

    private static func timeInDay(_ t: Double) -> Double { t - dayOf(t) * msPerDay }

    /// [year, month 0-11, date 1-31] of the day `day`: Howard Hinnant's civil_from_days.
    static func civil(_ day: Int64) -> (Int64, Int64, Int64) {
        let z = day + 719468
        let era = (z >= 0 ? z : z - 146096) / 146097
        let doe = z - era * 146097
        let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        let y = yoe + era * 400
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        let mp = (5 * doy + 2) / 153
        let d = doy - (153 * mp + 2) / 5 + 1
        let m = mp < 10 ? mp + 3 : mp - 9
        return (m <= 2 ? y + 1 : y, m - 1, d)
    }

    // parity: civil's fields are Int64s.
    static func year(_ t: Double) -> Int { Int(civil(kotlinLong(dayOf(t))).0) }

    // parity: civil's fields are Int64s.
    static func month(_ t: Double) -> Int { Int(civil(kotlinLong(dayOf(t))).1) }

    // parity: civil's fields are Int64s.
    static func dateOf(_ t: Double) -> Int { Int(civil(kotlinLong(dayOf(t))).2) }

    /// 0 for Sunday to 6 for Saturday.
    static func weekday(_ t: Double) -> Int {
        let w = (kotlinLong(dayOf(t)) + 4) % 7
        // parity: w is an Int64.
        return Int(w < 0 ? w + 7 : w)
    }

    static func hours(_ t: Double) -> Int { kotlinInt((timeInDay(t) / msPerHour).rounded(.down)) }

    // parity: an Int64 from kotlinLong.
    static func minutes(_ t: Double) -> Int { Int(kotlinLong((timeInDay(t) / msPerMinute).rounded(.down)) % 60) }

    // parity: an Int64 from kotlinLong.
    static func seconds(_ t: Double) -> Int { Int(kotlinLong((timeInDay(t) / msPerSecond).rounded(.down)) % 60) }

    // parity: an Int64 from kotlinLong.
    static func milliseconds(_ t: Double) -> Int { Int(kotlinLong(timeInDay(t)) % 1000) }

    /// `Date.prototype.setDate`.
    static func setDate(_ t: Double, _ dt: Double) -> Double {
        if t.isNaN { return .nan }
        return timeClip(makeDate(makeDay(Double(year(t)), Double(month(t)), dt), timeInDay(t)))
    }

    /// `Date.prototype.setMonth`.
    static func setMonth(_ t: Double, _ mo: Double) -> Double {
        if t.isNaN { return .nan }
        return timeClip(makeDate(makeDay(Double(year(t)), mo, Double(dateOf(t))), timeInDay(t)))
    }

    /// `Date.prototype.setFullYear` (an invalid date counts as +0).
    static func setFullYear(_ t0: Double, _ y: Double) -> Double {
        let t = t0.isNaN ? 0.0 : t0
        return timeClip(makeDate(makeDay(y, Double(month(t)), Double(dateOf(t))), timeInDay(t)))
    }

    /// dayjs's `daysInMonth()`: `new Date(y, M + 1, 0)`'s date (a year from 0 to 99 is taken as 1900 plus it).
    private static func daysInMonth(_ t: Double) -> Double {
        if t.isNaN { return .nan }
        let last = date(Double(year(t)), Double(month(t)) + 1.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        if last.isNaN { return .nan }
        return Double(dateOf(last))
    }

    /// JavaScript's round, which takes halves up (towards +Infinity).
    static func jsRound(_ x: Double) -> Double {
        if x.isNaN || x.isInfinite { return x }
        let r = x.rounded(.down)
        return x - r >= 0.5 ? r + 1.0 : r
    }

    /// dayjs's `add(amount, unit)` for Mermaid's duration units (`ms`, `s`, `m`, `h`, `d`, `w`, `M`,
    /// `y`): days and weeks by the calendar (rounded to whole days), months and years by setting the
    /// field (keeping the day of the month unless the new month is shorter), the rest in milliseconds.
    static func add(_ t: Double, _ amount: Double, _ unit: String) -> Double {
        switch unit {
        case "M", "y":
            if t.isNaN { return .nan }
            let firstOf = setDate(t, 1.0)
            let moved = unit == "M" ? setMonth(firstOf, Double(month(t)) + amount) : setFullYear(firstOf, Double(year(t)) + amount)
            let keep = Double(dateOf(t))
            let days = daysInMonth(moved)
            let day = days.isNaN ? Double.nan : (keep < days ? keep : days)
            return setDate(moved, day)
        case "d":
            return t.isNaN ? .nan : setDate(t, Double(dateOf(t)) + jsRound(amount))
        case "w":
            return t.isNaN ? .nan : setDate(t, Double(dateOf(t)) + jsRound(7.0 * amount))
        default:
            break
        }
        let step: Double
        switch unit {
        case "m": step = msPerMinute
        case "h": step = msPerHour
        case "s": step = msPerSecond
        default: step = 1.0
        }
        return timeClip(t + amount * step)
    }

    /// `dayjs(t).startOf('day')`.
    static func startOfDay(_ t: Double) -> Double { t.isNaN ? .nan : dayOf(t) * msPerDay }

    /// `dayjs(t).endOf('day')`: 23:59:59.999 that day.
    static func endOfDay(_ t: Double) -> Double { t.isNaN ? .nan : dayOf(t) * msPerDay + (msPerDay - 1.0) }

    // ---- dayjs's format, with the advanced format and ISO week plugins ----

    /// `String(v).padStart(n, '0')`, as dayjs's `padStart`.
    private static func pad(_ v: Int, _ n: Int) -> String {
        let s = String(v)
        let count = s.utf16.count
        if count >= n { return s }
        return String(repeating: "0", count: n - count) + s
    }

    private static func ordinal(_ n: Int) -> String {
        let s = ["th", "st", "nd", "rd"]
        let v = n % 100
        let a = (v - 20) % 10
        let suffix = (a >= 0 && a <= 3) ? s[a] : ((v >= 0 && v <= 3) ? s[v] : s[0])
        return String(n) + suffix
    }

    /// ISO weekday: 1 for Monday to 7 for Sunday.
    static func isoWeekday(_ t: Double) -> Int {
        let w = weekday(t)
        return w == 0 ? 7 : w
    }

    private static func isoWeekThursday(_ t: Double) -> Double { add(t, Double(4 - isoWeekday(t)), "d") }

    /// dayjs's `isoWeek()`, counted from the first Thursday of the ISO year (as `new Date(year, 0, 1)` reads the year).
    private static func isoWeek(_ t: Double) -> Int {
        let thursday = isoWeekThursday(t)
        let yearStart = date(Double(year(thursday)), 0.0, 1.0, 0.0, 0.0, 0.0, 0.0)
        var addDays = 4 - isoWeekday(yearStart)
        if isoWeekday(yearStart) > 4 { addDays += 7 }
        let first = add(yearStart, Double(addDays), "d")
        let weeks = (thursday - first) / (7.0 * msPerDay)
        return kotlinInt(trunc(weeks)) + 1
    }

    @inline(__always)
    private static func at(_ s: [UInt16], _ i: Int) -> UInt16 { i >= 0 && i < s.count ? s[i] : 0 }

    /// The longest `[…]` at `i` whose inside has no `[` (`\[[^[]*\]`), or -1.
    private static func bracketEnd(_ s: [UInt16], _ i: Int) -> Int {
        if i >= s.count || at(s, i) != ch("[") { return -1 }
        var last = -1
        var k = i + 1
        while k < s.count && at(s, k) != ch("[") {
            if at(s, k) == ch("]") { last = k }
            k += 1
        }
        return last < 0 ? -1 : last + 1
    }

    /// For each index of `s` (and its length), where the first `]` at or after it is (`s`'s length for none): one pass, so no bracket is scanned for twice.
    private static func closes(_ s: [UInt16]) -> [Int] {
        var out = [Int](repeating: s.count, count: s.count + 1)
        var i = s.count - 1
        while i >= 0 {
            out[i] = s[i] == ch("]") ? i : out[i + 1]
            i -= 1
        }
        return out
    }

    /// `\[([^\]]+)]` at `i`: the end, or -1. `close` is `closes` of `s`.
    private static func formatBracketEnd(_ s: [UInt16], _ i: Int, _ close: [Int]) -> Int {
        if i >= s.count || at(s, i) != ch("[") { return -1 }
        let k = close[i + 1]
        if k >= s.count || k == i + 1 { return -1 }
        return k + 1
    }

    private static func run(_ s: [UInt16], _ i: Int, _ c: UInt16, _ most: Int) -> Int {
        var k = i
        while k < s.count && k - i < most && at(s, k) == c { k += 1 }
        return k - i
    }

    private static func startsAt(_ s: [UInt16], _ i: Int, _ w: String) -> Bool {
        var k = i
        for u in w.utf16 {
            if at(s, k) != u || k >= s.count { return false }
            k += 1
        }
        return true
    }

    private static func slice(_ s: [UInt16], _ a: Int, _ b: Int) -> [UInt16] {
        let lo = max(0, min(a, s.count))
        let hi = max(lo, min(b, s.count))
        return Array(s[lo..<hi])
    }

    /// `dayjs(t).format(template)`: "Invalid Date" for NaN. Throws `GanttDateError` where dayjs does,
    /// for a week or zone name token (`w`, `ww`, `wo`, `gggg`, `z`, `zzz`), whose plugins Mermaid does
    /// not load. The zone is always `+00:00`. `Format` holds a template worked out for many times.
    static func format(_ t: Double, _ template: [UInt16]) throws -> [UInt16] {
        if t.isNaN { return Array("Invalid Date".utf16) }
        return try Format(template).format(t)
    }

    /// dayjs's `format(template)` worked out once, to format many times with it (the excluded-day walk
    /// formats every day it walks): the advanced pass's text and fields, and, when that text does not
    /// depend on the time (no `Q`, `W`, `GGGG`, `Do`, `X`, `x` or `k` outside brackets), the core
    /// pass's too. Which part of the template each pass reads as a token or a bracket depends only on
    /// the template, so the parts are the same for every time.
    struct Format {
        /// A piece of the output: `text` as it is, or `field` written `count` wide.
        private struct Part {
            let text: [UInt16]?
            let field: UInt16
            let count: Int
        }

        /// What dayjs throws for every time but NaN (a week or zone name token), or nil.
        let error: String?

        /// The advanced pass's parts, when one is a field; nil when its text is the same for every time.
        private let advanced: [Part]?

        /// The core pass's parts over the advanced pass's text, when that is the same for every time.
        private let core: [Part]?

        /// The fewest UTF-16 units `format` writes for a time (0 when not worked out).
        let minLength: Int

        init(_ template: [UInt16]) {
            let str = template.isEmpty ? Array("YYYY-MM-DDTHH:mm:ssZ".utf16) : template
            // The advanced format pass: /\[([^\]]+)]|Q|wo|ww|w|WW|W|zzz|z|gggg|GGGG|Do|X|x|k{1,2}|S/g.
            var parts: [Part] = []
            var lit: [UInt16] = []
            var thrown: String?
            var fields = false
            let close = GanttDates.closes(str)
            var i = 0
            while i < str.count {
                let b = GanttDates.formatBracketEnd(str, i, close)
                if b >= 0 {
                    lit.append(contentsOf: GanttDates.slice(str, i, b))
                    i = b
                    continue
                }
                let c = GanttDates.at(str, i)
                var field = ch(" ")
                var count = 1
                if c == ch("Q") {
                    field = ch("Q")
                } else if GanttDates.startsAt(str, i, "wo") || c == ch("w") || GanttDates.startsAt(str, i, "zzz") || c == ch("z") ||
                    GanttDates.startsAt(str, i, "gggg")
                {
                    thrown = "dayjs cannot format '\(utf16String([c]))' without its week or time zone plugin"
                    break
                } else if GanttDates.startsAt(str, i, "WW") {
                    field = ch("W")
                    count = 2
                } else if c == ch("W") {
                    field = ch("W")
                } else if GanttDates.startsAt(str, i, "GGGG") {
                    field = ch("G")
                    count = 4
                } else if GanttDates.startsAt(str, i, "Do") {
                    field = ch("O")
                    count = 2
                } else if c == ch("X") {
                    field = ch("X")
                } else if c == ch("x") {
                    field = ch("x")
                } else if c == ch("k") {
                    field = ch("k")
                    count = GanttDates.run(str, i, ch("k"), 2)
                } else {
                    lit.append(c)
                }
                if field == ch(" ") {
                    i += 1
                    continue
                }
                if !lit.isEmpty { parts.append(Part(text: lit, field: ch(" "), count: 0)) }
                lit = []
                parts.append(Part(text: nil, field: field, count: count))
                fields = true
                // `WW`, `GGGG` and `Do` take their letters; `k` its run; the rest one.
                i += field == ch("W") || field == ch("k") ? count : (field == ch("G") ? 4 : (field == ch("O") ? 2 : 1))
            }
            if !lit.isEmpty { parts.append(Part(text: lit, field: ch(" "), count: 0)) }
            error = thrown
            if thrown != nil || fields {
                advanced = thrown != nil ? nil : parts
                core = nil
                minLength = 0
            } else {
                advanced = nil
                let constant = parts.isEmpty ? [] : (parts[0].text ?? [])
                let c = Format.corePass(constant)
                core = c
                var least = 0
                for p in c { least += p.text?.count ?? 1 }
                minLength = least
            }
        }

        /// `dayjs(t).format(template)`: "Invalid Date" for NaN; throws `GanttDateError` where dayjs does.
        func format(_ t: Double) throws -> [UInt16] {
            if t.isNaN { return Array("Invalid Date".utf16) }
            if let error { throw GanttDateError(message: error) }
            if let core { return Format.write(core, t) }
            var a: [UInt16] = []
            func append(_ s: String) { a.append(contentsOf: s.utf16) }
            for p in advanced ?? [] {
                if let text = p.text {
                    a.append(contentsOf: text)
                    continue
                }
                switch p.field {
                case ch("Q"): append(String((GanttDates.month(t) + 3) / 3))
                case ch("W"): append(p.count == 2 ? GanttDates.pad(GanttDates.isoWeek(t), 2) : String(GanttDates.isoWeek(t)))
                case ch("G"): append(String(GanttDates.year(GanttDates.isoWeekThursday(t))))
                case ch("O"): append("[" + GanttDates.ordinal(GanttDates.dateOf(t)) + "]")
                case ch("X"): append(JsNumber.string((t / 1000.0).rounded(.down)))
                case ch("x"): append(JsNumber.string(t))
                default:
                    let h = GanttDates.hours(t)
                    append(GanttDates.pad(h == 0 ? 24 : h, p.count))
                }
            }
            return Format.write(Format.corePass(a), t)
        }

        /// The core pass's parts over `s`: /\[([^\]]+)]|YYYY|YY|M{1,4}|D{1,2}|d{1,4}|H{1,2}|h{1,2}|a|A|m{1,2}|s{1,2}|Z{1,2}|SSS/g.
        private static func corePass(_ s: [UInt16]) -> [Part] {
            var parts: [Part] = []
            var lit: [UInt16] = []
            let close = GanttDates.closes(s)
            var i = 0
            while i < s.count {
                let b = GanttDates.formatBracketEnd(s, i, close)
                if b >= 0 {
                    lit.append(contentsOf: GanttDates.slice(s, i + 1, b - 1))
                    i = b
                    continue
                }
                let c = GanttDates.at(s, i)
                let count: Int
                switch c {
                case ch("Y"): count = GanttDates.startsAt(s, i, "YYYY") ? 4 : (GanttDates.startsAt(s, i, "YY") ? 2 : 0)
                case ch("M"): count = GanttDates.run(s, i, ch("M"), 4)
                case ch("D"), ch("H"), ch("h"), ch("m"), ch("s"), ch("Z"): count = GanttDates.run(s, i, c, 2)
                case ch("d"): count = GanttDates.run(s, i, ch("d"), 4)
                case ch("a"), ch("A"): count = 1
                case ch("S"): count = GanttDates.startsAt(s, i, "SSS") ? 3 : 0
                default: count = 0
                }
                if count == 0 {
                    lit.append(c)
                    i += 1
                    continue
                }
                if !lit.isEmpty { parts.append(Part(text: lit, field: ch(" "), count: 0)) }
                lit = []
                parts.append(Part(text: nil, field: c, count: count))
                i += count
            }
            if !lit.isEmpty { parts.append(Part(text: lit, field: ch(" "), count: 0)) }
            return parts
        }

        /// The core pass's `parts` written for `t`.
        private static func write(_ parts: [Part], _ t: Double) -> [UInt16] {
            if parts.count == 1, let text = parts[0].text { return text }
            var out: [UInt16] = []
            func put(_ x: String) { out.append(contentsOf: x.utf16) }
            let y = GanttDates.year(t)
            let mo = GanttDates.month(t)
            let d = GanttDates.dateOf(t)
            let w = GanttDates.weekday(t)
            let h = GanttDates.hours(t)
            let mi = GanttDates.minutes(t)
            let se = GanttDates.seconds(t)
            let ms = GanttDates.milliseconds(t)
            for p in parts {
                if let text = p.text {
                    out.append(contentsOf: text)
                    continue
                }
                let n = p.count
                switch p.field {
                case ch("Y"):
                    if n == 4 {
                        put(GanttDates.pad(y, 4))
                    } else {
                        let ys = Array(String(y).utf16)
                        out.append(contentsOf: ys.count > 2 ? GanttDates.slice(ys, ys.count - 2, ys.count) : ys)
                    }
                case ch("M"):
                    switch n {
                    case 1: put(String(mo + 1))
                    case 2: put(GanttDates.pad(mo + 1, 2))
                    case 3: put(String(GanttDates.monthName(mo).prefix(3)))
                    default: put(GanttDates.monthName(mo))
                    }
                case ch("D"): put(n == 1 ? String(d) : GanttDates.pad(d, 2))
                case ch("d"):
                    switch n {
                    case 1: put(String(w))
                    case 2: put(String(GanttDates.weekdayName(w).prefix(2)))
                    case 3: put(String(GanttDates.weekdayName(w).prefix(3)))
                    default: put(GanttDates.weekdayName(w))
                    }
                case ch("H"): put(n == 1 ? String(h) : GanttDates.pad(h, 2))
                case ch("h"):
                    let h12 = h % 12 == 0 ? 12 : h % 12
                    put(n == 1 ? String(h12) : GanttDates.pad(h12, 2))
                case ch("a"): put(h < 12 ? "am" : "pm")
                case ch("A"): put(h < 12 ? "AM" : "PM")
                case ch("m"): put(n == 1 ? String(mi) : GanttDates.pad(mi, 2))
                case ch("s"): put(n == 1 ? String(se) : GanttDates.pad(se, 2))
                case ch("Z"): put(n == 1 ? "+00:00" : "+0000")
                default: put(GanttDates.pad(ms, 3))
                }
            }
            return out
        }
    }

    /// `dayjs(t).format('YYYY-MM-DD')`.
    static func isoDate(_ t: Double) -> [UInt16] {
        if t.isNaN { return Array("Invalid Date".utf16) }
        return Array((pad(year(t), 4) + "-" + pad(month(t) + 1, 2) + "-" + pad(dateOf(t), 2)).utf16)
    }

    // ---- dayjs's custom parse format ----

    private static let rDigit1 = 0
    private static let rDigit2 = 1
    private static let rDigit3 = 2
    private static let rDigit4 = 3
    private static let rDigit1To2 = 4
    private static let rSigned = 5
    private static let rOffset = 6
    private static let rWord = 7

    /// One parse step: a literal, or a token with its pattern.
    private struct Step {
        let literal: [UInt16]?
        let token: String
        let pattern: Int
    }

    private static func tokenPattern(_ token: String) -> Int {
        switch token {
        case "A", "a", "Do", "MMM", "MMMM": return rWord
        case "Q", "S": return rDigit1
        case "SS", "DD", "ww", "MM", "YY": return rDigit2
        case "SSS": return rDigit3
        case "YYYY": return rDigit4
        case "s", "ss", "m", "mm", "H", "h", "HH", "hh", "D", "w", "M": return rDigit1To2
        case "Y": return rSigned
        case "Z", "ZZ": return rOffset
        default: return -1
        }
    }

    private static func isSeparator(_ c: UInt16) -> Bool {
        c == ch("-") || c == ch("_") || c == ch(":") || c == ch("/") || c == ch(".") || c == ch(",") || c == ch("(") || c == ch(")") ||
            CharClasses.isJsSpace(c)
    }

    /// The format's tokens, as `format.match(formattingTokens)` gives them, or nil when dayjs fails on
    /// it: no token at all, or a localized token (`L`, `l`) outside brackets, which the English locale
    /// cannot expand.
    private static func compile(_ template: [UInt16]) -> [Step]? {
        // The localized format expansion (`u`) fails on `LTS?|l{1,4}|L{1,4}` outside `[…]`.
        let close = closes(template)
        var i = 0
        while i < template.count {
            if at(template, i) == ch("[") {
                let k = close[i + 1]
                if k < template.count && k > i + 1 {
                    i = k + 1
                    continue
                }
            }
            if at(template, i) == ch("L") || at(template, i) == ch("l") { return nil }
            i += 1
        }
        var steps: [Step] = []
        i = 0
        let n = template.count
        while i < n {
            let b = bracketEnd(template, i)
            if b >= 0 {
                var lit = slice(template, i, b)
                if lit.first == ch("[") { lit.removeFirst() }
                if lit.last == ch("]") { lit.removeLast() }
                steps.append(Step(literal: lit, token: "", pattern: -1))
                i = b
                continue
            }
            if isSeparator(at(template, i)) {
                var k = i
                while k < n && isSeparator(at(template, k)) { k += 1 }
                steps.append(Step(literal: slice(template, i, k), token: "", pattern: -1))
                i = k
                continue
            }
            guard let token = tokenAt(template, i) else {
                i += 1
                continue
            }
            let p = tokenPattern(token)
            if p < 0 {
                steps.append(Step(literal: Array(token.utf16), token: "", pattern: -1))
            } else {
                steps.append(Step(literal: nil, token: token, pattern: p))
            }
            i += token.utf16.count
        }
        return steps.isEmpty ? nil : steps
    }

    /// The token of `A|a|Q|YYYY|YY?|ww?|MM?M?M?|Do|DD?|hh?|HH?|mm?|ss?|S{1,3}|z|ZZ?` at `i`, or nil.
    private static func tokenAt(_ s: [UInt16], _ i: Int) -> String? {
        let c = at(s, i)
        switch c {
        case ch("A"), ch("a"), ch("Q"), ch("z"): return utf16String([c])
        case ch("Y"): return startsAt(s, i, "YYYY") ? "YYYY" : (startsAt(s, i, "YY") ? "YY" : "Y")
        case ch("w"): return startsAt(s, i, "ww") ? "ww" : "w"
        case ch("M"): return String(repeating: "M", count: run(s, i, ch("M"), 4))
        case ch("D"): return startsAt(s, i, "Do") ? "Do" : (startsAt(s, i, "DD") ? "DD" : "D")
        case ch("h"): return String(repeating: "h", count: run(s, i, ch("h"), 2))
        case ch("H"): return String(repeating: "H", count: run(s, i, ch("H"), 2))
        case ch("m"): return String(repeating: "m", count: run(s, i, ch("m"), 2))
        case ch("s"): return String(repeating: "s", count: run(s, i, ch("s"), 2))
        case ch("S"): return String(repeating: "S", count: run(s, i, ch("S"), 3))
        case ch("Z"): return String(repeating: "Z", count: run(s, i, ch("Z"), 2))
        default: return nil
        }
    }

    private static func isAsciiDigit(_ c: UInt16) -> Bool { c >= ch("0") && c <= ch("9") }

    /// The first match of `pattern` in `s`, as (start, end), or nil (JavaScript's unanchored `exec`).
    private static func find(_ s: [UInt16], _ pattern: Int) -> (Int, Int)? {
        let n = s.count
        var i = 0
        while i < n {
            let e = matchAt(s, i, pattern)
            if e >= 0 { return (i, e) }
            if pattern == rWord {
                // Every offset in the digit run from here fails as this one did (the run ends at the same
                // place): go past it, so a long run is read once.
                var k = i
                while k < n && isAsciiDigit(at(s, k)) { k += 1 }
                i = k > i ? k : i + 1
            } else {
                i += 1
            }
        }
        return nil
    }

    private static func matchAt(_ s: [UInt16], _ i: Int, _ pattern: Int) -> Int {
        let n = s.count
        func digits(_ count: Int) -> Int {
            for k in 0..<count where i + k >= n || !isAsciiDigit(at(s, i + k)) { return -1 }
            return i + count
        }
        switch pattern {
        case rDigit1: return digits(1)
        case rDigit2: return digits(2)
        case rDigit3: return digits(3)
        case rDigit4: return digits(4)
        case rDigit1To2:
            if digits(1) < 0 { return -1 }
            return i + 1 < n && isAsciiDigit(at(s, i + 1)) ? i + 2 : i + 1
        case rSigned:
            var k = i
            if k < n && (at(s, k) == ch("+") || at(s, k) == ch("-")) && k + 1 < n && isAsciiDigit(at(s, k + 1)) { k += 1 }
            if k >= n || !isAsciiDigit(at(s, k)) { return -1 }
            while k < n && isAsciiDigit(at(s, k)) { k += 1 }
            return k
        case rOffset:
            if (at(s, i) == ch("+") || at(s, i) == ch("-")) && i + 2 < n && isAsciiDigit(at(s, i + 1)) && isAsciiDigit(at(s, i + 2)) {
                var k = i + 3
                if k < n && at(s, k) == ch(":") { k += 1 }
                if k + 1 < n && isAsciiDigit(at(s, k)) && isAsciiDigit(at(s, k + 1)) { k += 2 }
                return k
            } else if at(s, i) == ch("Z") {
                return i + 1
            }
            return -1
        default:
            // \d*[^-_:/,()\s\d]+
            var k = i
            while k < n && isAsciiDigit(at(s, k)) { k += 1 }
            if k >= n || isWordStop(at(s, k)) { return -1 }
            while k < n && !isWordStop(at(s, k)) { k += 1 }
            return k
        }
    }

    private static func isWordStop(_ c: UInt16) -> Bool {
        c == ch("-") || c == ch("_") || c == ch(":") || c == ch("/") || c == ch(",") || c == ch("(") || c == ch(")") ||
            CharClasses.isJsSpace(c) || isAsciiDigit(c)
    }

    private static func digitsValue(_ s: [UInt16]) -> Double {
        var v = 0.0
        for c in s { v = v * 10.0 + Double(Int(c) - Int(ch("0"))) }
        return v
    }

    /// dayjs's `+input` for a matched string: the signed decimal digits it holds.
    private static func numberOf(_ s: [UInt16]) -> Double {
        if s.first == ch("+") { return digitsValue(Array(s.dropFirst())) }
        if s.first == ch("-") { return -digitsValue(Array(s.dropFirst())) }
        return digitsValue(s)
    }

    /// `dayjs(input, template, true)`: the time, or NaN when dayjs's strict parse fails. `now` fills
    /// the fields the format leaves out (today's date, this year), as dayjs reads the clock. Throws
    /// `GanttDateError` where dayjs throws. `Parser` holds a template worked out for many inputs.
    static func parseStrict(_ input: [UInt16], _ template: [UInt16], _ now: Double) throws -> Double {
        try Parser(template).parseStrict(input, now)
    }

    private static func indexOf(_ s: [UInt16], _ v: [UInt16]) -> Int {
        if v.isEmpty { return 0 }
        if v.count > s.count { return -1 }
        var i = 0
        while i + v.count <= s.count {
            var k = 0
            while k < v.count && at(s, i + k) == at(v, k) { k += 1 }
            if k == v.count { return i }
            i += 1
        }
        return -1
    }

    /// The first index of `v` in `s`, or -1: `indexOf`, but linear in `s` for a long `v` (Knuth, Morris
    /// and Pratt), where a plain search can take |s| × |v|.
    private static func firstIndexOf(_ s: [UInt16], _ v: [UInt16]) -> Int {
        let m = v.count
        if m <= 16 { return indexOf(s, v) }
        var fail = [Int](repeating: 0, count: m)
        var k = 0
        var q = 1
        while q < m {
            while k > 0 && v[q] != v[k] { k = fail[k - 1] }
            if v[q] == v[k] { k += 1 }
            fail[q] = k
            q += 1
        }
        k = 0
        var i = 0
        while i < s.count {
            while k > 0 && s[i] != v[k] { k = fail[k - 1] }
            if s[i] == v[k] { k += 1 }
            if k == m { return i - m + 1 }
            i += 1
        }
        return -1
    }

    /// dayjs's strict parse with one template, worked out once to parse many dates with it (a schedule
    /// parses each task's dates in each of up to eleven passes): its steps and its `Format`. Each parse
    /// charges `work` as it goes: a unit, the input's text, a sixteenth of a unit a step and the text left
    /// at each token (dayjs copies and searches it), and the strict check's format and compare. A parse
    /// cut short once `work` says stop gives NaN.
    final class Parser {
        private let template: [UInt16]
        private let work: GanttWork
        private let timestamp: Bool
        private let steps: [Step]?
        private let format: Format

        init(_ template: [UInt16], _ work: GanttWork = GanttWork(nil)) {
            self.template = template
            self.work = work
            timestamp = template == Array("x".utf16) || template == Array("X".utf16)
            steps = timestamp ? nil : GanttDates.compile(template)
            format = Format(template)
        }

        /// `GanttDates.parseStrict` with this template.
        func parseStrict(_ input: [UInt16], _ now: Double) throws -> Double {
            let t = parseLoose(input, now)
            if t.isNaN { return .nan }
            if !work.charge(0, template.count + input.count) { return .nan }
            return try format.format(t) == input ? t : .nan
        }

        private func parseLoose(_ input: [UInt16], _ now: Double) -> Double {
            if !work.charge(1, input.count) { return .nan }
            if timestamp {
                let n = GanttDates.jsToNumber(input)
                return GanttDates.timeClip((template == Array("X".utf16) ? 1000.0 : 1.0) * n)
            }
            guard let compiled = steps else { return .nan }
            var rest = input
            var start = 0
            var year = Double.nan
            var month = Double.nan
            var day = Double.nan
            var dayGiven = false
            var hours = Double.nan
            var minutes = Double.nan
            var seconds = Double.nan
            var millis = Double.nan
            var offset = Double.nan
            var week = Double.nan
            var afternoon = 0 // 0 unset, 1 am, 2 pm
            for step in compiled {
                if !work.charge(0, 1 + (step.literal == nil ? rest.count : 0)) { return .nan }
                if let lit = step.literal {
                    start += lit.count
                    continue
                }
                let part = start <= rest.count ? GanttDates.slice(rest, start, rest.count) : []
                guard let m = GanttDates.find(part, step.pattern) else { return .nan }
                let value = GanttDates.slice(part, m.0, m.1)
                switch step.token {
                case "A": afternoon = value == Array("PM".utf16) ? 2 : 1
                case "a": afternoon = value == Array("pm".utf16) ? 2 : 1
                case "Q": month = (GanttDates.numberOf(value) - 1.0) * 3.0 + 1.0
                case "S": millis = GanttDates.numberOf(value) * 100.0
                case "SS": millis = GanttDates.numberOf(value) * 10.0
                case "SSS": millis = GanttDates.numberOf(value)
                case "s", "ss": seconds = GanttDates.numberOf(value)
                case "m", "mm": minutes = GanttDates.numberOf(value)
                case "H", "h", "HH", "hh": hours = GanttDates.numberOf(value)
                case "D", "DD": day = GanttDates.numberOf(value)
                case "Do":
                    var k = 0
                    while k < value.count && !GanttDates.isAsciiDigit(GanttDates.at(value, k)) { k += 1 }
                    if k >= value.count { return .nan }
                    var e = k
                    while e < value.count && GanttDates.isAsciiDigit(GanttDates.at(value, e)) { e += 1 }
                    // dayjs keeps the digits as text here, so even "0" counts as a day given.
                    day = GanttDates.digitsValue(GanttDates.slice(value, k, e))
                    dayGiven = true
                    for o in 1...31 where Array(GanttDates.ordinal(o).utf16) == value { day = Double(o) }
                case "w", "ww": week = GanttDates.numberOf(value)
                case "M", "MM": month = GanttDates.numberOf(value)
                case "MMM", "MMMM":
                    var index = 0
                    for k in 0..<GanttDates.months.count {
                        // parity: month names are fixed ASCII.
                        let name = step.token == "MMM" ? String(GanttDates.months[k].prefix(3)) : GanttDates.months[k]
                        if Array(name.utf16) == value {
                            index = k + 1
                            break
                        }
                    }
                    if index < 1 { return .nan }
                    month = Double(index % 12 == 0 ? index : index % 12)
                case "Y", "YYYY": year = GanttDates.numberOf(value)
                case "YY":
                    let v = GanttDates.numberOf(value)
                    year = v + (v > 68.0 ? 1900.0 : 2000.0)
                case "Z", "ZZ": offset = GanttDates.offsetOf(value)
                default: break
                }
                // dayjs drops the first occurrence of the matched text, wherever it is, and does not move `start`.
                let found = GanttDates.firstIndexOf(rest, value)
                if found >= 0 { rest = GanttDates.slice(rest, 0, found) + GanttDates.slice(rest, found + value.count, rest.count) }
            }
            if afternoon != 0 && !hours.isNaN {
                if afternoon == 2 {
                    if hours < 12.0 { hours += 12.0 }
                } else if hours == 12.0 {
                    hours = 0.0
                }
            }
            let truthyYear = !year.isNaN && year != 0.0
            let truthyMonth = !month.isNaN && month != 0.0
            let d = dayGiven || (!day.isNaN && day != 0.0) ? day : (!truthyYear && !truthyMonth ? Double(GanttDates.dateOf(now)) : 1.0)
            let y = truthyYear ? year : Double(GanttDates.year(now))
            var mo = 0.0
            if !(truthyYear && !truthyMonth) { mo = !month.isNaN && month > 0.0 ? month - 1.0 : Double(GanttDates.month(now)) }
            let h = hours.isNaN ? 0.0 : hours
            let mi = minutes.isNaN ? 0.0 : minutes
            let s = seconds.isNaN ? 0.0 : seconds
            let ms = millis.isNaN ? 0.0 : millis
            if !offset.isNaN { return GanttDates.date(y, mo, d, h, mi, s, ms + offset * 60.0 * 1000.0) }
            // Applying a week number needs a plugin Mermaid does not load: dayjs gives Invalid Date.
            if !week.isNaN && week != 0.0 { return .nan }
            return GanttDates.date(y, mo, d, h, mi, s, ms)
        }
    }

    /// dayjs's `offsetFromString`: minutes to add to reach UTC (`input.match(/([+-]|\d\d)/g)`).
    private static func offsetOf(_ s: [UInt16]) -> Double {
        if s == Array("Z".utf16) { return 0.0 }
        var parts: [[UInt16]] = []
        var i = 0
        while i < s.count {
            if at(s, i) == ch("+") || at(s, i) == ch("-") {
                parts.append([at(s, i)])
                i += 1
            } else if i + 1 < s.count && isAsciiDigit(at(s, i)) && isAsciiDigit(at(s, i + 1)) {
                parts.append(slice(s, i, i + 2))
                i += 2
            } else {
                i += 1
            }
        }
        let hh = parts.count > 1 ? digitsValue(parts[1]) : 0.0
        let mm = parts.count > 2 ? digitsValue(parts[2]) : 0.0
        let minutes = hh * 60.0 + mm
        if minutes == 0.0 { return 0.0 }
        return parts.first == [ch("+")] ? -minutes : minutes
    }

    // ---- JavaScript's ToNumber on a string ----

    /// `Number(s)`: white space trimmed, empty is 0, decimal literals, `Infinity`, and `0x`, `0o`, `0b` integers.
    static func jsToNumber(_ s0: [UInt16]) -> Double {
        var a = 0
        var b = s0.count
        while a < b && CharClasses.isJsSpace(at(s0, a)) { a += 1 }
        while b > a && CharClasses.isJsSpace(at(s0, b - 1)) { b -= 1 }
        if a == b { return 0.0 }
        let s = slice(s0, a, b)
        if s.count > 2 && at(s, 0) == ch("0") {
            var radix = 0
            switch at(s, 1) {
            case ch("x"), ch("X"): radix = 16
            case ch("o"), ch("O"): radix = 8
            case ch("b"), ch("B"): radix = 2
            default: radix = 0
            }
            if radix != 0 {
                var v = 0.0
                for k in 2..<s.count {
                    let d = digitIn(at(s, k), radix)
                    if d < 0 { return .nan }
                    v = v * Double(radix) + Double(d)
                }
                return v
            }
        }
        var k = 0
        var negative = false
        if at(s, k) == ch("+") || at(s, k) == ch("-") {
            negative = at(s, k) == ch("-")
            k += 1
        }
        if startsAt(s, k, "Infinity") && k + 8 == s.count { return negative ? -Double.infinity : Double.infinity }
        let intStart = k
        while k < s.count && isAsciiDigit(at(s, k)) { k += 1 }
        let intPart = slice(s, intStart, k)
        var fracPart: [UInt16] = []
        if k < s.count && at(s, k) == ch(".") {
            k += 1
            let f = k
            while k < s.count && isAsciiDigit(at(s, k)) { k += 1 }
            fracPart = slice(s, f, k)
        }
        if intPart.isEmpty && fracPart.isEmpty { return .nan }
        var exponent: [UInt16] = []
        if k < s.count && (at(s, k) == ch("e") || at(s, k) == ch("E")) {
            var j = k + 1
            if j < s.count && (at(s, j) == ch("+") || at(s, j) == ch("-")) { j += 1 }
            let expDigits = j
            while j < s.count && isAsciiDigit(at(s, j)) { j += 1 }
            if j == expDigits { return .nan }
            exponent = [ch("e")] + slice(s, k + 1, j)
            k = j
        }
        if k != s.count { return .nan }
        // A canonical decimal literal, which both platforms' correctly rounded parsers read the same.
        let literal = (intPart.isEmpty ? [ch("0")] : intPart) + [ch(".")] + (fracPart.isEmpty ? [ch("0")] : fracPart) + exponent
        let v = Double(utf16String(literal)) ?? .nan
        return negative ? -v : v
    }

    private static func digitIn(_ c: UInt16, _ radix: Int) -> Int {
        var d = -1
        if c >= ch("0") && c <= ch("9") {
            d = Int(c) - Int(ch("0"))
        } else if c >= ch("a") && c <= ch("z") {
            d = Int(c) - Int(ch("a")) + 10
        } else if c >= ch("A") && c <= ch("Z") {
            d = Int(c) - Int(ch("A")) + 10
        }
        return d >= 0 && d < radix ? d : -1
    }

    // ---- V8's Date.parse ----

    private static let none = Int(Int32.max)

    private static let tEnd = 0
    private static let tNumber = 1
    private static let tSymbol = 2
    private static let tWhite = 3
    private static let tKeyword = 4
    private static let tUnknown = 5
    private static let tInvalid = 6

    private static let kInvalid = 0
    private static let kMonth = 1
    private static let kAmPm = 2
    private static let kZone = 3
    private static let kTimeSeparator = 4

    private struct Token {
        let tag: Int
        let value: Int
        let length: Int
        var keyword: Int = 0

        func isNumber(_ length: Int = -1) -> Bool { tag == GanttDates.tNumber && (length < 0 || self.length == length) }

        func isSymbol(_ c: UInt16) -> Bool { tag == GanttDates.tSymbol && value == Int(c) }

        func isSign() -> Bool { tag == GanttDates.tSymbol && (value == Int(ch("+")) || value == Int(ch("-"))) }

        func isKeywordZ() -> Bool { tag == GanttDates.tKeyword && keyword == GanttDates.kZone && length == 1 && value == 0 }
    }

    private static let keywords: [[UInt16]] = [
        "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec",
        "am\u{0}", "pm\u{0}", "ut\u{0}", "utc", "z\u{0}\u{0}", "gmt", "cdt", "cst", "edt", "est", "mdt", "mst", "pdt", "pst",
        "t\u{0}\u{0}",
    ].map { Array($0.utf16) }
    private static let keywordTypes = [
        kMonth, kMonth, kMonth, kMonth, kMonth, kMonth, kMonth, kMonth, kMonth, kMonth, kMonth, kMonth,
        kAmPm, kAmPm, kZone, kZone, kZone, kZone, kZone, kZone, kZone, kZone, kZone, kZone, kZone, kZone,
        kTimeSeparator,
    ]
    private static let keywordValues = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 0, 12, 0, 0, 0, 0, -5, -6, -4, -5, -6, -7, -7, -8, 0]

    /// V8's DateStringTokenizer, with one token of lookahead.
    private struct Scanner {
        let s: [UInt16]
        var pos = 0
        var next = Token(tag: GanttDates.tEnd, value: 0, length: 0)

        init(_ s: [UInt16]) {
            self.s = s
            next = scan()
        }

        private func ch0() -> UInt16 { GanttDates.at(s, pos) }

        mutating func take() -> Token {
            let t = next
            next = scan()
            return t
        }

        mutating func skipSymbol(_ c: UInt16) -> Bool {
            if next.isSymbol(c) {
                _ = take()
                return true
            }
            return false
        }

        private mutating func scan() -> Token {
            let pre = pos
            if pos >= s.count { return Token(tag: GanttDates.tEnd, value: 0, length: 0) }
            let c = GanttDates.at(s, pos)
            if c >= ch("0") && c <= ch("9") {
                var n = 0
                var i = 0
                while pos < s.count && GanttDates.at(s, pos) == ch("0") { pos += 1 }
                while pos < s.count && GanttDates.at(s, pos) >= ch("0") && GanttDates.at(s, pos) <= ch("9") {
                    // parity: a UTF-16 unit.
                    if i < 9 { n = n * 10 + (Int(GanttDates.at(s, pos)) - Int(ch("0"))) }
                    i += 1
                    pos += 1
                }
                return Token(tag: GanttDates.tNumber, value: n, length: pos - pre)
            }
            if c == ch(":") || c == ch("-") || c == ch("+") || c == ch(".") || c == ch(")") {
                pos += 1
                return Token(tag: GanttDates.tSymbol, value: Int(c), length: 1)
            }
            if c >= ch("A") && !CharClasses.isJsSpace(c) {
                var prefix = [UInt16](repeating: 0, count: 3)
                var len = 0
                while pos < s.count && GanttDates.at(s, pos) >= ch("A") && !CharClasses.isJsSpace(GanttDates.at(s, pos)) {
                    if len < 3 { prefix[len] = GanttDates.at(s, pos) | 0x20 }
                    len += 1
                    pos += 1
                }
                var index = 0
                while index < GanttDates.keywords.count {
                    let k = GanttDates.keywords[index]
                    if prefix == k && (len <= 3 || GanttDates.keywordTypes[index] == GanttDates.kMonth) { break }
                    index += 1
                }
                if index == GanttDates.keywords.count { return Token(tag: GanttDates.tKeyword, value: 0, length: len, keyword: GanttDates.kInvalid) }
                return Token(tag: GanttDates.tKeyword, value: GanttDates.keywordValues[index], length: len, keyword: GanttDates.keywordTypes[index])
            }
            if CharClasses.isJsSpace(c) {
                while pos < s.count && CharClasses.isJsSpace(GanttDates.at(s, pos)) { pos += 1 }
                return Token(tag: GanttDates.tWhite, value: 0, length: pos - pre)
            }
            if c == ch("(") {
                var balance = 0
                repeat {
                    if ch0() == ch(")") {
                        balance -= 1
                    } else if ch0() == ch("(") {
                        balance += 1
                    }
                    pos += 1
                } while balance > 0 && ch0() != 0
                return Token(tag: GanttDates.tUnknown, value: 0, length: pos - pre)
            }
            pos += 1
            return Token(tag: GanttDates.tUnknown, value: 0, length: 1)
        }
    }

    private static func between(_ x: Int, _ lo: Int, _ hi: Int) -> Bool { x >= lo && x <= hi }

    private struct DayParts {
        var comp = [0, 0, 0]
        var index = 0
        var namedMonth = GanttDates.none
        var iso = false

        mutating func add(_ n: Int) -> Bool {
            if index < 3 {
                comp[index] = n
                index += 1
                return true
            }
            return false
        }
    }

    private struct TimeParts {
        var comp = [0, 0, 0, 0]
        var index = 0
        var hourOffset = GanttDates.none

        func isEmpty() -> Bool { index == 0 }

        func isExpecting(_ n: Int) -> Bool {
            (index == 1 && n >= 0 && n <= 59) || (index == 2 && n >= 0 && n <= 59) || (index == 3 && n >= 0 && n <= 999)
        }

        mutating func add(_ n: Int) -> Bool {
            if index < 4 {
                comp[index] = n
                index += 1
                return true
            }
            return false
        }

        mutating func addFinal(_ n: Int) -> Bool {
            if !add(n) { return false }
            while index < 4 {
                comp[index] = 0
                index += 1
            }
            return true
        }
    }

    private struct ZoneParts {
        var sign = GanttDates.none
        var hour = GanttDates.none
        var minute = GanttDates.none

        mutating func set(_ offsetHours: Int) {
            sign = offsetHours < 0 ? -1 : 1
            hour = offsetHours * sign
            minute = 0
        }

        func isExpecting(_ n: Int) -> Bool { hour != GanttDates.none && minute == GanttDates.none && n >= 0 && n <= 59 }

        func isUtc() -> Bool { hour == 0 && minute == 0 }

        func isEmpty() -> Bool { hour == GanttDates.none }
    }

    private static func readMilliseconds(_ t: Token) -> Int {
        var number = t.value
        var length = t.length
        if length == 1 {
            number *= 100
        } else if length == 2 {
            number *= 10
        } else if length > 3 {
            if length > 9 { length = 9 }
            var factor = 1
            repeat {
                factor *= 10
                length -= 1
            } while length > 3
            number /= factor
        }
        return number
    }

    /// V8's ParseES5DateTime: the first token it leaves to the legacy parser, or an end token.
    private static func parseEs5(_ sc: inout Scanner, _ day: inout DayParts, _ time: inout TimeParts, _ tz: inout ZoneParts) -> Token {
        let invalid = Token(tag: tInvalid, value: 0, length: 0)
        if sc.next.isSign() {
            let signToken = sc.take()
            if !sc.next.isNumber(6) { return signToken }
            let sign = signToken.value == Int(ch("-")) ? -1 : 1
            let year = sc.take().value
            if sign < 0 && year == 0 { return signToken }
            _ = day.add(sign * year)
        } else if sc.next.isNumber(4) {
            _ = day.add(sc.take().value)
        } else {
            return sc.take()
        }
        if sc.skipSymbol(ch("-")) {
            if !sc.next.isNumber(2) || !between(sc.next.value, 1, 12) { return sc.take() }
            _ = day.add(sc.take().value)
            if sc.skipSymbol(ch("-")) {
                if !sc.next.isNumber(2) || !between(sc.next.value, 1, 31) { return sc.take() }
                _ = day.add(sc.take().value)
            }
        }
        if !(sc.next.tag == tKeyword && sc.next.keyword == kTimeSeparator) {
            if sc.next.tag != tEnd { return sc.take() }
        } else {
            _ = sc.take()
            if !sc.next.isNumber(2) || !between(sc.next.value, 0, 24) { return invalid }
            let hourIs24 = sc.next.value == 24
            _ = time.add(sc.take().value)
            if !sc.skipSymbol(ch(":")) { return invalid }
            if !sc.next.isNumber(2) || !between(sc.next.value, 0, 59) || (hourIs24 && sc.next.value > 0) { return invalid }
            _ = time.add(sc.take().value)
            if sc.skipSymbol(ch(":")) {
                if !sc.next.isNumber(2) || !between(sc.next.value, 0, 59) || (hourIs24 && sc.next.value > 0) { return invalid }
                _ = time.add(sc.take().value)
                if sc.skipSymbol(ch(".")) {
                    if !sc.next.isNumber() || (hourIs24 && sc.next.value > 0) { return invalid }
                    _ = time.add(readMilliseconds(sc.take()))
                }
            }
            if sc.next.isKeywordZ() {
                _ = sc.take()
                tz.set(0)
            } else if sc.next.isSign() {
                tz.sign = sc.take().value == Int(ch("+")) ? 1 : -1
                if sc.next.isNumber(4) {
                    let hourMin = sc.take().value
                    let hour = hourMin / 100
                    let min = hourMin % 100
                    if !between(hour, 0, 23) || !between(min, 0, 59) { return invalid }
                    tz.hour = hour
                    tz.minute = min
                } else {
                    if !sc.next.isNumber(2) || !between(sc.next.value, 0, 23) { return invalid }
                    tz.hour = sc.take().value
                    if !sc.skipSymbol(ch(":")) { return invalid }
                    if !sc.next.isNumber(2) || !between(sc.next.value, 0, 59) { return invalid }
                    tz.minute = sc.take().value
                }
            }
            if sc.next.tag != tEnd { return invalid }
        }
        if tz.isEmpty() && time.isEmpty() { tz.set(0) }
        day.iso = true
        return Token(tag: tEnd, value: 0, length: 0)
    }

    /// `new Date(s).getTime()` in V8 with the zone at UTC: NaN when V8 cannot read it.
    static func jsDateParse(_ s: [UInt16]) -> Double {
        var sc = Scanner(s)
        var day = DayParts()
        var time = TimeParts()
        var tz = ZoneParts()
        var token = parseEs5(&sc, &day, &time, &tz)
        if token.tag == tInvalid { return .nan }
        var hasReadNumber = day.index != 0
        while token.tag != tEnd {
            if token.tag == tNumber {
                hasReadNumber = true
                let n = token.value
                if sc.skipSymbol(ch(":")) {
                    if sc.skipSymbol(ch(":")) {
                        if !time.isEmpty() { return .nan }
                        _ = time.add(n)
                        _ = time.add(0)
                    } else {
                        if !time.add(n) { return .nan }
                        if sc.next.isSymbol(ch(".")) { _ = sc.take() }
                    }
                } else if sc.skipSymbol(ch(".")) && time.isExpecting(n) {
                    _ = time.add(n)
                    if !sc.next.isNumber() { return .nan }
                    let value = readMilliseconds(sc.take())
                    if value < 0 { return .nan }
                    _ = time.addFinal(value)
                } else if tz.isExpecting(n) {
                    tz.minute = n
                } else if time.isExpecting(n) {
                    _ = time.addFinal(n)
                    let peek = sc.next
                    if peek.tag != tEnd && peek.tag != tWhite && !peek.isKeywordZ() && !peek.isSign() { return .nan }
                } else {
                    if !day.add(n) { return .nan }
                    _ = sc.skipSymbol(ch("-"))
                }
            } else if token.tag == tKeyword {
                if token.keyword == kAmPm && !time.isEmpty() {
                    time.hourOffset = token.value
                } else if token.keyword == kMonth {
                    day.namedMonth = token.value
                    _ = sc.skipSymbol(ch("-"))
                } else if token.keyword == kZone && hasReadNumber {
                    tz.set(token.value)
                } else {
                    if hasReadNumber { return .nan }
                    if sc.next.isNumber() { return .nan }
                }
            } else if token.isSign() && (tz.isUtc() || !time.isEmpty()) {
                tz.sign = token.value == Int(ch("-")) ? -1 : 1
                var n = 0
                var length = 0
                if sc.next.isNumber() {
                    let t = sc.take()
                    length = t.length
                    n = t.value
                }
                hasReadNumber = true
                if sc.next.isSymbol(ch(":")) {
                    tz.hour = n
                    tz.minute = none
                } else if length == 2 || length == 1 {
                    tz.hour = n
                    tz.minute = 0
                } else if length == 4 || length == 3 {
                    tz.hour = n / 100
                    tz.minute = n % 100
                } else {
                    return .nan
                }
            } else if (token.isSign() || token.isSymbol(ch(")"))) && hasReadNumber {
                return .nan
            }
            token = sc.take()
        }
        // DayComposer::Write.
        if day.index < 1 { return .nan }
        while day.index < 3 {
            day.comp[day.index] = 1
            day.index += 1
        }
        var year = 0
        let month: Int
        let dayOfMonth: Int
        if day.namedMonth == none {
            if day.iso || !between(day.comp[0], 1, 31) {
                year = day.comp[0]
                month = day.comp[1]
                dayOfMonth = day.comp[2]
            } else {
                month = day.comp[0]
                dayOfMonth = day.comp[1]
                year = day.comp[2]
            }
        } else {
            month = day.namedMonth
            if !between(day.comp[0], 1, 31) {
                year = day.comp[0]
                dayOfMonth = day.comp[1]
            } else {
                dayOfMonth = day.comp[0]
                year = day.comp[1]
            }
        }
        if !day.iso {
            if between(year, 0, 49) {
                year += 2000
            } else if between(year, 50, 99) {
                year += 1900
            }
        }
        if !between(month, 1, 12) || !between(dayOfMonth, 1, 31) { return .nan }
        // TimeComposer::Write.
        while time.index < 4 {
            time.comp[time.index] = 0
            time.index += 1
        }
        var hour = time.comp[0]
        let minute = time.comp[1]
        let second = time.comp[2]
        let milli = time.comp[3]
        if time.hourOffset != none {
            if !between(hour, 0, 12) { return .nan }
            hour %= 12
            hour += time.hourOffset
        }
        if !between(hour, 0, 23) || !between(minute, 0, 59) || !between(second, 0, 59) || !between(milli, 0, 999) {
            if hour != 24 || minute != 0 || second != 0 || milli != 0 { return .nan }
        }
        // TimeZoneComposer::Write.
        var offsetSeconds = Double.nan
        if tz.sign != none {
            // parity: Ints.
            let h = Int64(tz.hour == none ? 0 : tz.hour)
            // parity: Ints.
            let m = Int64(tz.minute == none ? 0 : tz.minute)
            let total = h * 3600 + m * 60
            if total > 1073741823 || total < 0 { return .nan }
            offsetSeconds = Double(tz.sign < 0 ? -total : total)
        }
        let dayNumber = makeDay(Double(year), Double(month - 1), Double(dayOfMonth))
        let timeOfDay = makeTime(Double(hour), Double(minute), Double(second), Double(milli))
        var date = makeDate(dayNumber, timeOfDay)
        if offsetSeconds.isNaN {
            if !(date < maxTime + 864000000.0) { return .nan }
        } else {
            date -= offsetSeconds * 1000.0
        }
        return timeClip(date)
    }
}
