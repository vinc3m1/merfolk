// The Gantt chart's geometry: Mermaid 12.2.0's ganttRenderer.js maths (`draw`, `makeGantt`,
// `drawRects`, `drawExcludeDays`, `makeGrid`, `vertLabels`, `drawToday`, `getMaxIntersections`) with
// d3's time scale (GanttAxis), in the order Mermaid's code runs it; and, for a phone, the same chart
// with a pinned task-name column and a timeline that scrolls sideways (layout strategy doc, section
// 4.4). Internal. Port changes line by line to GanttLayout.kt. Arithmetic, sqrt, floor and min/max
// only (tools/check-float-ops.sh).
//
// ganttRenderer.js is (c) 2014 - 2022 Knut Sveidqvist, MIT licence; see THIRD_PARTY_NOTICES.md.
//
// merfolk's choices, where Mermaid's renderer reads the browser: the chart is `useWidth` wide, else
// 1200 (the renderer's own fallback) as authored, else the width class's floor; text sizes follow
// the host's font (the task and section text at its size, the axis two points smaller, the title
// four larger) where Mermaid's CSS has 11, 10 and 18 pixels, and the bars are 20 × size / 11 high
// with gaps of 4 × size / 11 (Mermaid's 20 and 4 at 11 pixels) unless the source sets them; d3's
// half-pixel tick offset is left out, as d3 does on high-density screens.

/// One drawn text: the request, its measurement, where its box's left edge and baseline are.
struct GanttText {
    let request: TextRequest
    let measured: TextMeasurement
    let left: Double
    let baseline: Double

    var top: Double { baseline - (measured.lines.first?.baseline ?? 0.0) }

    var box: Box { Box(left, top, measured.width, measured.height) }
}

/// One task's bar (rect or milestone diamond, or a `vert` marker's line), or none when it is not scheduled.
struct GanttBar {
    let task: Int
    let x: Double
    let y: Double
    let width: Double
    let height: Double
    let milestone: Bool
    let vert: Bool
    let label: GanttText?
    /// Where the label sits: 0 inside, 1 outside right, 2 outside left (Mermaid's taskText classes).
    let labelPlace: Int
    /// The row's box, for the element's hit area in the pinned layout (nil in Mermaid's layout).
    let row: Box?
}

/// A section's band rows and its title.
struct GanttSectionBand {
    let index: Int
    let styleIndex: Int
    let y: Double
    let height: Double
    let x: Double
    let width: Double
}

struct GanttTick {
    let x: Double
    let label: GanttText?
}

/// Everything the scene draws, in diagram points. `column` is the pinned column's right edge (0 in
/// Mermaid's layout); `header` the axis band a view keeps in sight (`headerTop` to `headerBottom`),
/// or none when `headerBottom` is not above `headerTop`.
struct GanttGeometry {
    let width: Double
    let height: Double
    /// Mermaid's `h`, which the grid follows; `height` may be more, to take in the `vert` markers' labels.
    let chartHeight: Double
    let bands: [GanttSectionBand]
    let excludes: [Box]
    let gridTop: Double
    let gridBottom: Double
    let ticks: [GanttTick]
    let topTicks: [GanttTick]
    let bars: [GanttBar]
    let sectionLabels: [GanttText?]
    let sectionRows: [Box]
    let today: [Double]?
    let title: GanttText?
    let column: Double
    let headerTop: Double
    let headerBottom: Double
    let pinned: Bool
    let wrappedLabels: Int
    let fallback: Bool
}

/// The text sizes and Mermaid's spacings for one chart.
struct GanttMetrics {
    let font: Double
    let axisFont: Double
    let titleFont: Double
    /// Mermaid's `.vertText`, 15 px beside its 11 px task text.
    let vertFont: Double
    let barHeight: Double
    let barGap: Double
    let topPadding: Double
    let leftPadding: Double
    let rightPadding: Double
    let gridLineStartPadding: Double
    let titleTopMargin: Double
    let sectionStyles: Double
    let compact: Bool
    let topAxis: Bool

    init(_ model: GanttModel, _ fontSize: Double) {
        let s = model.settings
        font = fontSize
        axisFont = fontSize > 4.0 ? fontSize - 2.0 : fontSize
        titleFont = fontSize + 4.0
        vertFont = 15.0 * fontSize / 11.0
        barHeight = s.barHeight ?? GanttDates.jsRound(20.0 * fontSize / 11.0)
        barGap = s.barGap ?? GanttDates.jsRound(4.0 * fontSize / 11.0)
        topPadding = s.topPadding ?? 50.0
        leftPadding = s.leftPadding ?? 75.0
        rightPadding = s.rightPadding ?? 75.0
        gridLineStartPadding = s.gridLineStartPadding ?? 35.0
        titleTopMargin = s.titleTopMargin ?? 25.0
        let styles = s.numberSectionStyles ?? 4.0
        sectionStyles = styles < 1.0 ? 1.0 : styles
        compact = s.displayMode == "compact"
        topAxis = s.topAxis || model.topAxisStatement
    }
}

/// Text measuring for one layout: the host's measurer, checked, or the test measurer after it failed.
/// `work` is the layout's: the texts are measured in batches of at most `batchText` UTF-16 units (or
/// one text), each charged a unit a text before it is measured (the host's measurer, a
/// `ChargedMeasurer`, charges their text and checks), and measuring fails with `Failed` once `work`
/// says stop, which the scene reports as the stop.
struct GanttMeasure {
    struct Failed: Error {}

    let measurer: any TextMeasurer
    let fallback: Bool
    var work = GanttWork(nil)

    func measure(_ requests: [TextRequest]) throws -> [TextMeasurement] {
        // Stopped: the texts asked for may be cut short (the axis's labels end where the work stopped).
        if work.stopped { throw Failed() }
        if requests.isEmpty { return [] }
        var from = 0
        var out: [TextMeasurement] = []
        while from < requests.count {
            var to = from
            var text = 0
            while to < requests.count && (to == from || (to - from < GanttMeasure.batchCount && text + requests[to].text.utf16.count <= GanttMeasure.batchText)) {
                text += requests[to].text.utf16.count
                to += 1
            }
            if !work.charge(to - from) { throw Failed() }
            if from == 0 && to == requests.count { return try batch(requests) }
            out.append(contentsOf: try batch(Array(requests[from..<to])))
            from = to
        }
        return out
    }

    private func batch(_ requests: [TextRequest]) throws -> [TextMeasurement] {
        let out = measurer.measure(requests)
        if fallback {
            if out.count != requests.count { throw Failed() }
            return out
        }
        if out.count != requests.count { throw Failed() }
        for m in out where !(m.width >= 0.0) || !(m.height >= 0.0) || m.width.isInfinite || m.height.isInfinite { throw Failed() }
        return out
    }

    /// Most UTF-16 units of text in one batch, unless it is one text: under a millisecond of measuring here.
    private static let batchText = 8_192

    /// Most texts in one batch.
    private static let batchCount = 256
}

enum GanttLayout {
    /// Mermaid's renderer's width when the page gives none.
    static let defaultWidth = 1200.0

    /// A day in the pinned layout's timeline, at most: 12 points (layout strategy doc, section 4.4).
    static let pointsPerDay = 12.0

    /// The pinned layout's timeline is never wider than this.
    static let maxTimeline = 3000.0

    /// Ticks laid out or drawn between two checks: their labels were measured and charged, and an axis
    /// may have tens of thousands of them, each up to the label limit.
    static let ticksPerCheck = 256

    private static let pad = 8.0

    /// The title as Mermaid's SVG text shows it: each run of white space one space, none at either end
    /// (`title    Plan` is drawn as `Plan`); nil when nothing is left. The model keeps the source's text.
    static func shownTitle(_ model: GanttModel) -> String? {
        guard let title = model.diagramTitle else { return nil }
        let shown = LabelText.displayText(title)
        return shown.isEmpty ? nil : shown
    }

    private static func same(_ a: String, _ b: String) -> Bool { a.utf16.elementsEqual(b.utf16) }

    /// The sections of the tasks that take rows, first appearance first (`names`), and each task's among them (`of`; -1 for a `vert` marker).
    struct Categories {
        let names: [String]
        let of: [Int]
    }

    static func categories(_ tasks: [GanttTask]) -> Categories {
        var names: [String] = []
        var of = [Int](repeating: -1, count: tasks.count)
        var index: [[UInt16]: Int] = [:] // lookup only, never iterated
        for k in 0..<tasks.count where !tasks[k].vert {
            let key = Array(tasks[k].section.utf16)
            if let c = index[key] {
                of[k] = c
            } else {
                index[key] = names.count
                of[k] = names.count
                names.append(tasks[k].section)
            }
        }
        return Categories(names: names, of: of)
    }

    /// JavaScript's `Object.keys` order: array-index keys (canonical integers below 2^32 - 1) ascending, then the rest in insertion order.
    static func objectKeyOrder(_ keys: [String]) -> [Int] {
        var index: [Int] = []
        var other: [Int] = []
        var values: [Int64] = []
        for k in 0..<keys.count {
            if let v = arrayIndex(keys[k]) {
                index.append(k)
                values.append(v)
            } else {
                other.append(k)
            }
        }
        var order = Array(0..<index.count)
        StableSort.mergeSort(&order) { a, b in values[a] < values[b] ? -1 : (values[a] > values[b] ? 1 : 0) }
        return order.map { index[$0] } + other
    }

    private static func arrayIndex(_ s: String) -> Int64? {
        let u = Array(s.utf16)
        if u.isEmpty || u.count > 10 { return nil }
        if u.count > 1 && u[0] == ch("0") { return nil }
        var v: Int64 = 0
        for c in u {
            if !(c >= ch("0") && c <= ch("9")) { return nil }
            v = v * 10 + Int64(c - ch("0"))
        }
        return v < 4294967295 ? v : nil
    }

    /// d3.min of the valid times: NaN when there is none.
    private static func minTime(_ values: [Double]) -> Double {
        var m = Double.nan
        for v in values where v != GanttSchedule.unset && !v.isNaN && (m.isNaN || v < m) { m = v }
        return m
    }

    private static func maxTime(_ values: [Double]) -> Double {
        var m = Double.nan
        for v in values where v != GanttSchedule.unset && !v.isNaN && (m.isNaN || v > m) { m = v }
        return m
    }

    /// d3's time scale with `rangeRound([0, range])`: NaN outside the domain's reach (unset or invalid times).
    struct Scale {
        let d0: Double
        let d1: Double
        let range: Double

        func at(_ t: Double) -> Double {
            if t == GanttSchedule.unset || t.isNaN || d0.isNaN || d1.isNaN { return .nan }
            let span = d1 - d0
            let u = span != 0.0 ? (t - d0) / span : 0.5
            return GanttDates.jsRound(0.0 * (1.0 - u) + range * u)
        }
    }

    /// The tick values: `tickInterval` when it is one Mermaid reads and gives at most 10,000 ticks, else d3's ten; charged to `work`.
    private static func tickValues(_ model: GanttModel, _ start: Double, _ stop: Double, _ count: Double, _ work: GanttWork) -> [Double] {
        var text = model.tickInterval
        if text?.isEmpty ?? true { text = model.settings.tickInterval }
        if let text, !text.isEmpty, let parsed = parseTickInterval(text), !start.isNaN, !stop.isNaN {
            let every = parsed.0
            let unit = parsed.1
            let estimated = every <= 0.0 || start > stop ? Double.infinity : ((stop - start) / GanttAxis.durationMs(unit, every)).rounded(.up)
            if estimated <= 10000.0 {
                let weekStart: Int
                switch model.weekday {
                case "monday": weekStart = 1
                case "tuesday": weekStart = 2
                case "wednesday": weekStart = 3
                case "thursday": weekStart = 4
                case "friday": weekStart = 5
                case "saturday": weekStart = 6
                default: weekStart = 0
                }
                if let interval = GanttAxis.every(unit, every, weekStart) { return GanttAxis.ticks(interval, start, stop, work) }
            }
        }
        return GanttAxis.autoTicks(start, stop, count, work)
    }

    /// Each tick's label as Mermaid's axis writes it with `format` (at most a label's length of it: the
    /// rest is cut), each charged to `work` as it is written; fewer once `work` says stop.
    private static func tickLabels(_ ticks: [Double], _ format: [UInt16], _ size: Double, _ work: GanttWork) -> [TextRequest] {
        var out: [TextRequest] = []
        out.reserveCapacity(ticks.count)
        for t in ticks {
            let label = GanttAxis.format(format, t, LabelLength.maxLength, work)
            if !work.charge(1, label.utf16.count) { break }
            out.append(TextRequest(label, size: size))
        }
        // What is pending, charged and checked: an axis may have just written thousands of labels.
        _ = work.flush()
        return out
    }

    /// `/^([1-9]\d*)(millisecond|second|minute|hour|day|week|month)$/`: the count and the unit.
    static func parseTickInterval(_ s0: String) -> (Double, Int)? {
        let s = Array(s0.utf16)
        var k = 0
        if k >= s.count || !(s[k] >= ch("1") && s[k] <= ch("9")) { return nil }
        while k < s.count && s[k] >= ch("0") && s[k] <= ch("9") { k += 1 }
        let unit: Int
        switch utf16String(s[k...]) {
        case "millisecond": unit = GanttAxis.millisecond
        case "second": unit = GanttAxis.second
        case "minute": unit = GanttAxis.minute
        case "hour": unit = GanttAxis.hour
        case "day": unit = GanttAxis.day
        case "week": unit = GanttAxis.week
        case "month": unit = GanttAxis.month
        default: return nil
        }
        // parseInt of the digits: exact for any count that matters (past 2^53 the interval floors anyway).
        return (GanttDates.jsToNumber(Array(s[0..<k])), unit)
    }

    /// The axis format: the chart's, else `%d` for `dateFormat D`, else `gantt.axisFormat`, else `%Y-%m-%d`.
    static func axisFormat(_ model: GanttModel) -> String {
        if !model.axisFormat.isEmpty { return model.axisFormat }
        if same(model.dateFormat, "D") { return "%d" }
        return model.settings.axisFormat ?? "%Y-%m-%d"
    }

    /// `<br>`, `<br/>`, `<br />` (any case): common.lineBreakRegex, which section titles split at.
    static func splitBreaks(_ s0: String) -> [String] {
        let s = Array(s0.utf16)
        var out: [String] = []
        var from = 0
        var i = 0
        func lower(_ u: UInt16) -> UInt16 { u >= ch("A") && u <= ch("Z") ? u + 32 : u }
        while i < s.count {
            if s[i] == ch("<") && i + 3 <= s.count && lower(s[i + 1]) == ch("b") && lower(s[i + 2]) == ch("r") {
                var k = i + 3
                while k < s.count && CharClasses.isJsSpace(s[k]) { k += 1 }
                if k < s.count && s[k] == ch("/") { k += 1 }
                if k < s.count && s[k] == ch(">") {
                    out.append(utf16String(s[from..<i]))
                    from = k + 1
                    i = k + 1
                    continue
                }
            }
            i += 1
        }
        out.append(utf16String(s[min(from, s.count)...]))
        return out
    }

    private static func at<T>(_ a: [T], _ i: Int, _ fallback: T) -> T { i >= 0 && i < a.count ? a[i] : fallback }

    private static let emptyMeasurement = TextMeasurement(width: 0, height: 0, lines: [], overflowed: false)

    /// Mermaid's layout at `width`: the rows, bars and labels where its renderer puts them. `schedule`
    /// is the tolerant schedule; `now` the host's clock or nil.
    static func mermaid(
        _ model: GanttModel, _ schedule: GanttScheduleResult, _ measure: GanttMeasure, _ metrics: GanttMetrics, _ width: Double, _ now: Double?
    ) throws -> GanttGeometry {
        let m = metrics
        let tasks = model.tasks
        let n = tasks.count
        // At least as wide as the paddings (a `useWidth` below them would give the plot, the section
        // rows and the bars negative widths; Mermaid draws such a chart inside out).
        let w = max(width, m.leftPadding + m.rightPadding)
        // Not `at(schedule.tasks, …, nil)`, which converts the whole array to optionals for each task.
        let scheduled = schedule.tasks
        let starts = (0..<n).map { $0 < scheduled.count ? scheduled[$0].start : GanttSchedule.unset }
        let ends = (0..<n).map { $0 < scheduled.count ? scheduled[$0].end : GanttSchedule.unset }
        let renderEnds = (0..<n).map { $0 < scheduled.count ? scheduled[$0].renderEnd : .nan }
        var orders = tasks.map { $0.order }

        // Categories: the sections of the tasks that take rows, first appearance first.
        let sorted = categories(tasks)
        let categories = sorted.names
        let categoryOf = sorted.of
        // The rows the tasks take: one each, or fewer in compact mode.
        var rowCount = 0
        let gap = m.barHeight + m.barGap

        var h = 2.0 * m.topPadding
        var categoryHeights = [Int](repeating: 0, count: categories.count)
        if m.compact {
            var intersections = 0
            var membersOf = [[Int]](repeating: [], count: categories.count)
            for k in 0..<n where categoryOf[k] >= 0 { membersOf[categoryOf[k]].append(k) }
            for c in objectKeyOrder(categories) {
                let members = membersOf[c]
                let height = shareRows(members, starts, ends, &orders, intersections)
                intersections += height
                h += Double(height) * gap
                categoryHeights[c] = height
            }
            rowCount = intersections
        } else {
            for t in tasks where !t.vert { rowCount += 1 }
            h += Double(rowCount) * gap
            for k in 0..<n where !tasks[k].vert && categoryOf[k] >= 0 { categoryHeights[categoryOf[k]] += 1 }
        }

        let domainStart = minTime(starts)
        let domainEnd = maxTime(ends)
        let plot = w - m.leftPadding - m.rightPadding
        let scale = Scale(d0: domainStart, d1: domainEnd, range: plot)

        // Measure every label at once.
        let format = Array(axisFormat(model).utf16)
        let ticks = tickValues(model, domainStart, domainEnd, 10.0, measure.work)
        var requests: [TextRequest] = []
        var taskRequest = [Int](repeating: 0, count: n)
        for k in 0..<n {
            taskRequest[k] = requests.count
            requests.append(TextRequest(tasks[k].label, size: tasks[k].vert ? m.vertFont : m.font))
        }
        var sectionLines: [[String]] = []
        var sectionRequest = [Int](repeating: 0, count: categories.count)
        for c in 0..<categories.count {
            sectionRequest[c] = requests.count
            let rows = splitBreaks(categories[c])
            sectionLines.append(rows)
            for row in rows { requests.append(TextRequest(row, size: m.font)) }
        }
        let tickRequest = requests.count
        requests.append(contentsOf: tickLabels(ticks, format, m.axisFont, measure.work))
        let titleText = shownTitle(model)
        let titleRequest = requests.count
        if let titleText, !titleText.isEmpty { requests.append(TextRequest(titleText, size: m.titleFont)) }
        let measured = try measure.measure(requests)
        func meas(_ i: Int) -> TextMeasurement { at(measured, i, emptyMeasurement) }
        func req(_ i: Int) -> TextRequest { at(requests, i, TextRequest("", size: m.font)) }

        // makeGrid: the bottom axis, then the top one.
        let gridTop = m.topPadding + m.gridLineStartPadding - 50.0
        let gridBottom = h - 50.0
        var tickList: [GanttTick] = []
        var topTickList: [GanttTick] = []
        for i in 0..<ticks.count {
            if i % ticksPerCheck == ticksPerCheck - 1 && !measure.work.flush() { throw GanttMeasure.Failed() }
            let x = m.leftPadding + scale.at(ticks[i])
            let r = req(tickRequest + i)
            let mm = meas(tickRequest + i)
            tickList.append(GanttTick(x: x, label: GanttText(request: r, measured: mm, left: x - mm.width / 2.0, baseline: gridBottom + 3.0 + m.axisFont)))
            if m.topAxis {
                topTickList.append(GanttTick(x: x, label: GanttText(request: r, measured: mm, left: x - mm.width / 2.0, baseline: m.topPadding - 3.0)))
            }
        }

        var sceneHeight = h
        // drawRects: in Mermaid's order (sorted by start, `vert` markers last); the element table keeps model order.
        var drawOrder = Array(0..<n)
        StableSort.mergeSort(&drawOrder) { a, b in compareStart(starts[a], starts[b]) }
        // drawExcludeDays runs on the tasks sorted by start.
        let excludes = excludeRanges(model, drawOrder, starts, ends, scale, m.leftPadding, m.gridLineStartPadding, h - m.topPadding - m.gridLineStartPadding, measure.work)
        StableSort.mergeSort(&drawOrder) { a, b in (tasks[a].vert ? 1 : 0) - (tasks[b].vert ? 1 : 0) }
        var bands: [GanttSectionBand] = []
        var seenOrders = Set<Int>() // lookup only, never iterated
        let styles = kotlinInt(m.sectionStyles)
        for k in drawOrder where !tasks[k].vert {
            if !seenOrders.insert(orders[k]).inserted { continue }
            let c = categoryOf[k]
            bands.append(GanttSectionBand(
                index: c, styleIndex: styles > 0 ? c % styles : 0, y: Double(orders[k]) * gap + m.topPadding - 2.0, height: gap, x: 0.0,
                width: w - m.rightPadding / 2.0
            ))
        }
        var bars: [GanttBar] = []
        for k in drawOrder {
            let t = tasks[k]
            let s = scale.at(starts[k])
            let e = scale.at(ends[k])
            let re = scale.at(renderEnds[k].isNaN ? ends[k] : renderEnds[k])
            let r = req(taskRequest[k])
            let mm = meas(taskRequest[k])
            let textWidth = mm.width
            if t.vert {
                let x = s + m.leftPadding
                // Mermaid's 60 is its line's two bar heights and 20 more, at 11 px: kept apart from the line at any size.
                let baseline = m.gridLineStartPadding + Double(rowCount) * gap + m.barHeight * 2.0 + 20.0 * m.font / 11.0
                let label = x.isNaN ? nil : GanttText(request: r, measured: mm, left: x - textWidth / 2.0, baseline: baseline)
                if label != nil { sceneHeight = max(sceneHeight, baseline - (mm.lines.first?.baseline ?? 0.0) + mm.height + 4.0) }
                bars.append(GanttBar(
                    task: k, x: x, y: m.gridLineStartPadding, width: 0.08 * m.barHeight, height: Double(rowCount) * gap + m.barHeight * 2.0,
                    milestone: false, vert: true, label: label, labelPlace: 0, row: nil
                ))
                continue
            }
            let y = Double(orders[k]) * gap + m.topPadding
            let x = t.milestone ? s + m.leftPadding + 0.5 * (e - s) - 0.5 * m.barHeight : s + m.leftPadding
            let barWidth = t.milestone ? m.barHeight : re - s
            var startX = s
            var endX = re
            if t.milestone {
                startX += 0.5 * (e - s) - 0.5 * m.barHeight
                endX = startX + m.barHeight
            }
            let baseline = Double(orders[k]) * gap + m.barHeight / 2.0 + (m.font / 2.0 - 2.0) + m.topPadding
            // Mermaid works out the label's x and its class (which sets the anchor and colour) apart: the
            // class from the start and the end time (a milestone `barHeight` from its start), the x from
            // the render end and, for a milestone, the diamond's box. They can disagree.
            let anchorX: Double
            if textWidth > endX - startX {
                anchorX = endX + textWidth + 1.5 * m.leftPadding > w ? startX + m.leftPadding - 5.0 : endX + m.leftPadding + 5.0
            } else {
                anchorX = (endX - startX) / 2.0 + startX + m.leftPadding
            }
            let classEnd = t.milestone ? s + m.barHeight : e
            let place: Int
            if textWidth > classEnd - s {
                place = classEnd + textWidth + 1.5 * m.leftPadding > w ? 2 : 1
            } else {
                place = 0
            }
            var labelX: Double
            switch place {
            case 0: labelX = anchorX - textWidth / 2.0
            case 1: labelX = anchorX
            default: labelX = anchorX - textWidth
            }
            if startX.isNaN || endX.isNaN || labelX.isNaN {
                // Not scheduled: Mermaid draws nothing; merfolk keeps the label at the plot's left.
                labelX = m.leftPadding + 5.0
            }
            bars.append(GanttBar(
                task: k, x: x, y: y, width: barWidth, height: m.barHeight, milestone: t.milestone, vert: false,
                label: GanttText(request: r, measured: mm, left: labelX, baseline: baseline), labelPlace: place, row: nil
            ))
        }

        // vertLabels: section titles, in JavaScript's key order of the category heights.
        var sectionLabels = [GanttText?](repeating: nil, count: categories.count)
        var sectionRows = [Box](repeating: Box(0, 0, 0, 0), count: categories.count)
        var prevGap = 0
        let keyOrder = objectKeyOrder(categories)
        for i in 0..<keyOrder.count {
            let c = keyOrder[i]
            if i > 0 { prevGap += categoryHeights[keyOrder[i - 1]] }
            let y = Double(categoryHeights[c]) * gap / 2.0 + (i > 0 ? Double(prevGap) * gap : 0.0) + m.topPadding
            let rows = at(sectionLines, c, [])
            // One text per section, its rows a line each: `dy` of -(rows - 1) / 2 em, then 1 em per row,
            // each row centred on its line (`alignment-baseline: central`).
            let first = meas(sectionRequest[c])
            let half = first.lines.first.map { ($0.ascent - $0.descent) / 2.0 } ?? 0.0
            let top = y - Double(rows.count - 1) / 2.0 * m.font
            let text = rows.count == 1
                ? GanttText(request: req(sectionRequest[c]), measured: first, left: 10.0, baseline: top + half)
                : joined(rows, m.font, measured, sectionRequest[c], 10.0, top + half)
            sectionLabels[c] = text
            sectionRows[c] = Box(0.0, y - Double(categoryHeights[c]) * gap / 2.0 - 2.0, w - m.rightPadding / 2.0, Double(categoryHeights[c]) * gap)
        }

        // drawToday.
        var today: [Double]?
        if let now, model.todayMarker != "off" {
            let x = scale.at(now) + m.leftPadding
            if !x.isNaN && x >= 0.0 && x <= w { today = [x, m.titleTopMargin, x, h - m.titleTopMargin] }
        }

        // The title: centred at w / 2, its baseline at titleTopMargin.
        var title: GanttText?
        if let titleText, !titleText.isEmpty {
            let mm = meas(titleRequest)
            title = GanttText(request: req(titleRequest), measured: mm, left: w / 2.0 - mm.width / 2.0, baseline: m.titleTopMargin)
        }
        return GanttGeometry(
            width: w, height: sceneHeight, chartHeight: h, bands: bands, excludes: excludes, gridTop: gridTop, gridBottom: gridBottom, ticks: tickList,
            topTicks: topTickList, bars: bars, sectionLabels: sectionLabels, sectionRows: sectionRows, today: today, title: title, column: 0.0,
            headerTop: 0.0, headerBottom: 0.0, pinned: false, wrappedLabels: 0, fallback: measure.fallback
        )
    }

    /// A multi-line text from one measurement per row, one line each, `size` apart: the rows as one text op.
    private static func joined(_ rows: [String], _ size: Double, _ measured: [TextMeasurement], _ first: Int, _ left: Double, _ firstBaseline: Double) -> GanttText {
        var text: [UInt16] = []
        var lines: [Line] = []
        var width = 0.0
        let m0 = at(measured, first, emptyMeasurement)
        let base0 = m0.lines.first?.baseline ?? 0.0
        for r in 0..<rows.count {
            if r > 0 { text.append(ch("\n")) }
            let start = text.count
            text.append(contentsOf: rows[r].utf16)
            let mm = at(measured, first + r, emptyMeasurement)
            let l = mm.lines.first
            lines.append(Line(
                start: start, end: text.count, width: mm.width, ascent: l?.ascent ?? 0.0, descent: l?.descent ?? 0.0,
                baseline: base0 + Double(r) * size, rtl: l?.rtl ?? false
            ))
            width = max(width, mm.width)
        }
        let height = m0.height + Double(rows.count - 1) * size
        let request = TextRequest(utf16String(text), size: size)
        return GanttText(request: request, measured: TextMeasurement(width: width, height: height, lines: lines, overflowed: false), left: left, baseline: firstBaseline)
    }

    /// Mermaid's taskCompare on start times: an unset or invalid one compares equal to anything.
    private static func compareStart(_ a: Double, _ b: Double) -> Int {
        if a == GanttSchedule.unset || b == GanttSchedule.unset || a.isNaN || b.isNaN { return 0 }
        return a > b ? 1 : (a < b ? -1 : 0)
    }

    /// getMaxIntersections: compact mode's rows, a task on the first row free when it starts; sets
    /// `orders` and returns how many rows the section takes. A task without a start, whose chart Mermaid
    /// does not draw, takes a row of its own below them.
    private static func shareRows(_ members: [Int], _ starts: [Double], _ ends: [Double], _ orders: inout [Int], _ offset: Int) -> Int {
        // Mermaid's timeline starts at -Infinity, which is this code's unset time: `used` tells a row
        // nothing is on yet, which takes any task, from one whose last task has no end, which takes none.
        var timeline = [Double](repeating: 0.0, count: members.count)
        var used = 0
        var sorted = members
        let current = orders
        StableSort.mergeSort(&sorted) { a, b in
            let sa = starts[a]
            let sb = starts[b]
            let d = sa == GanttSchedule.unset || sb == GanttSchedule.unset ? Double.nan : sa - sb
            if d.isNaN || d == 0.0 { return current[a] - current[b] }
            return d < 0.0 ? -1 : 1
        }
        for k in sorted {
            let s = starts[k]
            if s == GanttSchedule.unset || s.isNaN { continue }
            var row = 0
            while row < used {
                // `element.startTime >= timeline[j]`: an unset end left there compares false.
                let end = timeline[row]
                if !end.isNaN && end != GanttSchedule.unset && s >= end { break }
                row += 1
            }
            if row == used { used += 1 }
            timeline[row] = ends[k]
            orders[k] = row + offset
        }
        for k in members where starts[k] == GanttSchedule.unset || starts[k].isNaN {
            orders[k] = used + offset
            used += 1
        }
        return used
    }

    /// drawExcludeDays: each run of excluded days between the first start and the last end (none when
    /// nothing is excluded or included, or the chart spans more than five years), as boxes. Each day is
    /// charged to `work`; the runs end where it says stop.
    private static func excludeRanges(
        _ model: GanttModel, _ order: [Int], _ starts: [Double], _ ends: [Double], _ scale: Scale, _ left: Double, _ top: Double, _ height: Double,
        _ work: GanttWork
    ) -> [Box] {
        var out: [Box] = []
        if model.excludes.isEmpty && model.includes.isEmpty { return out }
        // `minTime === undefined || startTime < minTime`, over the tasks in drawing order: an unset
        // time is taken while nothing is, and given up for the next one.
        var minTime = GanttSchedule.unset
        var maxTime = GanttSchedule.unset
        for k in order {
            let s = starts[k]
            let e = ends[k]
            if minTime == GanttSchedule.unset || (s != GanttSchedule.unset && s < minTime) { minTime = s }
            if maxTime == GanttSchedule.unset || (e != GanttSchedule.unset && e > maxTime) { maxTime = e }
        }
        if minTime == GanttSchedule.unset || maxTime == GanttSchedule.unset { return out }
        if minTime.isNaN || maxTime.isNaN { return out }
        if yearsBetween(minTime, maxTime) > 5.0 { return out }
        let dayTest = GanttDayTest(model, MermaidLexing.jsTrim(Array(model.dateFormat.utf16)))
        var rangeStart = Double.nan
        var rangeEnd = Double.nan
        var d = minTime
        var guardCount = 0
        while d <= maxTime && guardCount < 2200 {
            if !work.charge(1, dayTest.textPerDay) { break }
            let invalid = (try? dayTest.isInvalid(d)) ?? false
            if invalid {
                if rangeStart.isNaN { rangeStart = d }
                rangeEnd = d
            } else if !rangeStart.isNaN {
                out.append(box(rangeStart, rangeEnd, scale, left, top, height))
                rangeStart = .nan
            }
            d = GanttDates.add(d, 1.0, "d")
            guardCount += 1
        }
        return out
    }

    private static func box(_ start: Double, _ end: Double, _ scale: Scale, _ left: Double, _ top: Double, _ height: Double) -> Box {
        let x0 = scale.at(GanttDates.startOfDay(start))
        let x1 = scale.at(GanttDates.endOfDay(end))
        return Box(x0 + left, top, x1 - x0, height)
    }

    /// dayjs's `diff(…, 'year')`: whole years from `a` to `b`, by moment's month difference.
    private static func yearsBetween(_ a: Double, _ b: Double) -> Double {
        let months = monthDiff(b, a)
        let years = months / 12.0
        return years < 0.0 ? -(-years).rounded(.down) + 0.0 : years.rounded(.down)
    }

    /// dayjs's (moment's) `monthDiff(a, b)`: months from `a` to `b`, with a fraction.
    private static func monthDiff(_ a0: Double, _ b0: Double) -> Double {
        var a = a0
        var b = b0
        var sign = 1.0
        // moment's `-monthDiff(b, a)` when a's day of the month is the smaller, as one level of swap.
        if GanttDates.dateOf(a) < GanttDates.dateOf(b) {
            swap(&a, &b)
            sign = -1.0
        }
        let whole = Double(GanttDates.year(b) - GanttDates.year(a)) * 12.0 + Double(GanttDates.month(b) - GanttDates.month(a))
        let anchor = GanttDates.add(a, whole, "M")
        let c = b - anchor < 0.0
        let anchor2 = GanttDates.add(a, whole + (c ? -1.0 : 1.0), "M")
        let r = -(whole + (b - anchor) / (c ? anchor - anchor2 : anchor2 - anchor))
        let v = r.isNaN || r == 0.0 ? 0.0 : r
        return sign * v
    }

    /// Rounds of cutting a word for `breakLongWords`, at most.
    private static let breakRounds = 8

    /// `requests` (measured as `measured`) with each word wider than `wrap` cut into pieces that fit, on
    /// lines of their own (a forced break between them), and measured again. A word the measurer can
    /// break itself (at a hyphen, between CJK characters) is left alone. A piece is cut by its share of
    /// the word's width, and cut again while it is too wide; never inside a surrogate pair, before a
    /// combining mark or a variation selector, or beside a zero-width joiner.
    private static func breakLongWords(
        _ requests: [TextRequest],
        _ measured: [TextMeasurement],
        _ wrap: Double,
        _ measure: GanttMeasure
    ) throws -> ([TextRequest], [TextMeasurement]) {
        var over: [Int] = []
        for i in 0..<requests.count where at(measured, i, emptyMeasurement).width > wrap { over.append(i) }
        if over.isEmpty { return (requests, measured) }
        let space = UInt16(0x20)
        let newline = UInt16(0x0A)
        // Each word (a run without spaces or line breaks) of those texts, measured at the wrap width.
        var wordOf: [(Int, Int, Int)] = [] // request, start, end
        var wordRequests: [TextRequest] = []
        var wordUnits: [[UInt16]] = []
        for i in over {
            let r = requests[i]
            let u = Array(r.text.utf16)
            var k = 0
            while k < u.count {
                if u[k] == space || u[k] == newline {
                    k += 1
                    continue
                }
                let start = k
                while k < u.count && u[k] != space && u[k] != newline { k += 1 }
                wordOf.append((i, start, k))
                wordUnits.append(Array(u[start..<k]))
                wordRequests.append(TextRequest(utf16String(u[start..<k]), size: r.size, maxWidth: wrap, weight: r.weight))
            }
        }
        let wordMeasured = try measure.measure(wordRequests)
        // The pieces of each word, and their widths; a word that fits is one piece.
        var pieces: [[[UInt16]]] = []
        var widths: [[Double]] = []
        for w in 0..<wordRequests.count {
            pieces.append([wordUnits[w]])
            widths.append([at(wordMeasured, w, emptyMeasurement).width])
        }
        var round = 0
        while round < breakRounds {
            round += 1
            var cutRequests: [TextRequest] = []
            var cutAt: [(Int, Int)] = [] // word, piece
            for w in 0..<pieces.count {
                let list = pieces[w]
                var next: [[UInt16]] = []
                var nextWidths: [Double] = []
                var changed = false
                for p in 0..<list.count {
                    let t = list[p]
                    let width = widths[w][p]
                    let cut = width > wrap && t.count > 1
                        ? cutPieces(t, max(1, kotlinInt((Double(t.count) * wrap / width).rounded(.down))))
                        : nil
                    guard let cut, cut.count >= 2 else {
                        next.append(t)
                        nextWidths.append(width)
                        continue
                    }
                    changed = true
                    for c in cut {
                        cutAt.append((w, next.count))
                        cutRequests.append(TextRequest(utf16String(c), size: wordRequests[w].size, maxWidth: wrap, weight: wordRequests[w].weight))
                        next.append(c)
                        nextWidths.append(.nan)
                    }
                }
                if changed {
                    pieces[w] = next
                    widths[w] = nextWidths
                }
            }
            if cutRequests.isEmpty { break }
            let cutMeasured = try measure.measure(cutRequests)
            for j in 0..<cutAt.count { widths[cutAt[j].0][cutAt[j].1] = at(cutMeasured, j, emptyMeasurement).width }
        }
        // The texts again, each cut word's pieces joined by forced breaks.
        var out = requests
        var outMeasured = measured
        var again: [TextRequest] = []
        var w = 0
        for i in over {
            let r = requests[i]
            let u = Array(r.text.utf16)
            var text: [UInt16] = []
            var from = 0
            while w < wordOf.count && wordOf[w].0 == i {
                text.append(contentsOf: u[from..<wordOf[w].1])
                for (p, piece) in pieces[w].enumerated() {
                    if p > 0 { text.append(newline) }
                    text.append(contentsOf: piece)
                }
                from = wordOf[w].2
                w += 1
            }
            text.append(contentsOf: u[from..<u.count])
            again.append(TextRequest(utf16String(text), size: r.size, maxWidth: wrap, weight: r.weight))
        }
        let againMeasured = try measure.measure(again)
        for j in 0..<over.count {
            out[over[j]] = again[j]
            outMeasured[over[j]] = at(againMeasured, j, emptyMeasurement)
        }
        return (out, outMeasured)
    }

    /// `t` in pieces of about `per` UTF-16 units, each cut where `cuttable` allows; one piece when none does.
    private static func cutPieces(_ t: [UInt16], _ per: Int) -> [[UInt16]] {
        var out: [[UInt16]] = []
        var pos = 0
        while pos < t.count {
            let end = pos + per
            if end >= t.count {
                out.append(Array(t[pos...]))
                break
            }
            var k = end
            while k > pos + 1 && !cuttable(t, k) { k -= 1 }
            if !cuttable(t, k) {
                k = end + 1
                while k < t.count && !cuttable(t, k) { k += 1 }
            }
            out.append(Array(t[pos..<k]))
            pos = k
        }
        return out
    }

    /// Whether `t` may be cut before unit `k` (0 < k < count): not inside a surrogate pair, before a mark or a selector, or beside a joiner.
    private static func cuttable(_ t: [UInt16], _ k: Int) -> Bool {
        let c = t[k]
        let p = t[k - 1]
        if (c >= 0xDC00 && c <= 0xDFFF) || p == 0x200D || c == 0x200D { return false }
        if (c >= 0x0300 && c <= 0x036F) || (c >= 0xFE00 && c <= 0xFE0F) || (c >= 0x20D0 && c <= 0x20FF) { return false }
        return true
    }

    /// The pinned layout for a phone: a column of task names (with a row for each section's name) at the
    /// left that the view keeps in sight while the timeline scrolls sideways, the time axis at the top
    /// (kept in sight while the chart scrolls up), the timeline at up to `pointsPerDay` a day, and the
    /// `vert` markers' labels under the rows. `floor` is the width class's floor.
    static func pinned(
        _ model: GanttModel, _ schedule: GanttScheduleResult, _ measure: GanttMeasure, _ metrics: GanttMetrics, _ floor: Double, _ now: Double?
    ) throws -> GanttGeometry {
        let m = metrics
        let tasks = model.tasks
        let n = tasks.count
        // Not `at(schedule.tasks, …, nil)`, which converts the whole array to optionals for each task.
        let scheduled = schedule.tasks
        let starts = (0..<n).map { $0 < scheduled.count ? scheduled[$0].start : GanttSchedule.unset }
        let ends = (0..<n).map { $0 < scheduled.count ? scheduled[$0].end : GanttSchedule.unset }
        let renderEnds = (0..<n).map { $0 < scheduled.count ? scheduled[$0].renderEnd : .nan }

        let sorted = categories(tasks)
        let categories = sorted.names
        let categoryOf = sorted.of
        let showSections = categories.count > 1 || (categories.count == 1 && !(categories.first?.isEmpty ?? true))

        // The column: as wide as the widest name, but at most 40% of the width, or 96 points when that is less.
        var nameRequests: [TextRequest] = []
        for k in 0..<n where !tasks[k].vert { nameRequests.append(TextRequest(MermaidLexing.jsTrim(tasks[k].label), size: m.font)) }
        var sectionRequests: [TextRequest] = []
        for c in categories { sectionRequests.append(TextRequest(MermaidLexing.breakLines(c), size: m.font, maxWidth: .infinity, weight: 700)) }
        let natural = try measure.measure(nameRequests + sectionRequests)
        var widest = 0.0
        for mm in natural { widest = max(widest, mm.width) }
        let most = max(96.0, 0.4 * floor)
        let column = min(widest + 2.0 * pad, most)
        let wrap = column - 2.0 * pad
        var wrapped = 0
        var names: [TextMeasurement] = []
        var wrapRequests: [TextRequest] = []
        var wrapIndex = [Int](repeating: -1, count: natural.count)
        func requestAt(_ i: Int) -> TextRequest {
            i < nameRequests.count ? nameRequests[i] : at(sectionRequests, i - nameRequests.count, TextRequest("", size: m.font))
        }
        for i in 0..<natural.count where natural[i].width > wrap {
            let r = requestAt(i)
            wrapIndex[i] = wrapRequests.count
            wrapRequests.append(TextRequest(r.text, size: r.size, maxWidth: wrap, weight: r.weight))
        }
        // A word wider than the column is broken inside, so that no name runs out of the column over the bars.
        let broken = try breakLongWords(wrapRequests, try measure.measure(wrapRequests), wrap, measure)
        let rewrapped = broken.1
        for i in 0..<natural.count {
            if wrapIndex[i] >= 0 {
                names.append(at(rewrapped, wrapIndex[i], emptyMeasurement))
                if i < nameRequests.count { wrapped += 1 }
            } else {
                names.append(natural[i])
            }
        }
        var allRequests: [TextRequest] = []
        for i in 0..<natural.count { allRequests.append(wrapIndex[i] >= 0 ? at(broken.0, wrapIndex[i], requestAt(i)) : requestAt(i)) }
        func name(_ i: Int) -> TextMeasurement { at(names, i, emptyMeasurement) }
        func nameRequest(_ i: Int) -> TextRequest { at(allRequests, i, TextRequest("", size: m.font)) }

        // The timeline's span.
        let domainStart = minTime(starts)
        let domainEnd = maxTime(ends)
        let days = domainStart.isNaN || domainEnd.isNaN ? 0.0 : (domainEnd - domainStart) / GanttDates.msPerDay
        let x0 = column + pad
        let available = max(floor - x0 - pad, 120.0)
        let timeline = max(available, min(days * pointsPerDay, maxTimeline))
        let scale = Scale(d0: domainStart, d1: domainEnd, range: timeline)

        // The axis, at the top: d3's ticks, one per 90 points or so.
        let format = Array(axisFormat(model).utf16)
        let count = max(2.0, min((timeline / 90.0).rounded(.down), 50.0))
        let ticks = tickValues(model, domainStart, domainEnd, count, measure.work)
        let tickRequests = tickLabels(ticks, format, m.axisFont, measure.work)
        let titleText = shownTitle(model)
        var extra: [TextRequest] = []
        extra.append(contentsOf: tickRequests)
        let titleAt = extra.count
        if let titleText, !titleText.isEmpty { extra.append(TextRequest(titleText, size: m.titleFont, maxWidth: max(floor - 2.0 * pad, 80.0))) }
        let vertAt = extra.count
        var vertTasks: [Int] = []
        for k in 0..<n where tasks[k].vert {
            vertTasks.append(k)
            extra.append(TextRequest(MermaidLexing.jsTrim(tasks[k].label), size: m.font))
        }
        let extraMeasured = try measure.measure(extra)
        func ext(_ i: Int) -> TextMeasurement { at(extraMeasured, i, emptyMeasurement) }

        var y = pad
        var title: GanttText?
        if let titleText, !titleText.isEmpty {
            let mm = ext(titleAt)
            title = GanttText(request: at(extra, titleAt, TextRequest("", size: m.font)), measured: mm, left: pad, baseline: y + (mm.lines.first?.baseline ?? 0.0))
            y += mm.height + pad
        }
        let headerTop = y
        var axisHeight = 0.0
        for i in 0..<ticks.count { axisHeight = max(axisHeight, ext(i).height) }
        if axisHeight == 0.0 { axisHeight = m.axisFont * 1.25 }
        let headerBottom = headerTop + axisHeight + 2.0 * 4.0
        var tickList: [GanttTick] = []
        var lastRight = -Double.infinity
        var lastLabel = ""
        for i in 0..<ticks.count {
            if i % ticksPerCheck == ticksPerCheck - 1 && !measure.work.flush() { throw GanttMeasure.Failed() }
            let x = x0 + scale.at(ticks[i])
            let mm = ext(i)
            // A label that would run into the one before it, or only repeat it, is left out; its grid line stays.
            let text = at(tickRequests, i, TextRequest("", size: m.axisFont)).text
            var label: GanttText?
            if !(x - mm.width / 2.0 < lastRight + 6.0) && !same(text, lastLabel) && x - mm.width / 2.0 >= x0 - pad {
                label = GanttText(
                    request: at(tickRequests, i, TextRequest("", size: m.axisFont)), measured: mm, left: x - mm.width / 2.0,
                    baseline: headerTop + 4.0 + (mm.lines.first?.baseline ?? 0.0)
                )
                lastRight = x + mm.width / 2.0
                lastLabel = text
            }
            tickList.append(GanttTick(x: x, label: label))
        }

        // `vert` markers' labels: under the rows, on as many lines as keep them apart.
        var vertEnds: [Double] = []
        var vertCenter = [Double](repeating: .nan, count: vertTasks.count)
        var vertRow = [Int](repeating: 0, count: vertTasks.count)
        for (i, k) in vertTasks.enumerated() {
            let mm = ext(vertAt + i)
            let vx = x0 + scale.at(starts[k])
            if vx.isNaN { continue }
            let cx = max(pad + mm.width / 2.0, vx)
            var line = 0
            while line < vertEnds.count && cx - mm.width / 2.0 < vertEnds[line] + 8.0 { line += 1 }
            if line == vertEnds.count { vertEnds.append(0.0) }
            vertEnds[line] = cx + mm.width / 2.0
            vertCenter[i] = cx
            vertRow[i] = line
        }
        var width = x0 + timeline + pad
        for e in vertEnds { width = max(width, e + pad) }
        for t in tickList { if let l = t.label { width = max(width, l.left + l.measured.width + pad) } }
        if let title { width = max(width, title.left + title.measured.width + pad) }
        // The bars reach this far, and a milestone's diamond half its diagonal past its date.
        for k in 0..<n where !tasks[k].vert {
            let s = scale.at(starts[k])
            let e = scale.at(ends[k])
            let re = scale.at(renderEnds[k].isNaN ? ends[k] : renderEnds[k])
            let right: Double
            if tasks[k].milestone {
                right = x0 + s + 0.5 * (e - s) - 0.5 * m.barHeight + m.barHeight / 2.0 + 0.8 * m.barHeight * (0.5).squareRoot()
            } else {
                right = x0 + s + (re - s)
            }
            if !right.isNaN { width = max(width, right + pad) }
        }
        let width0 = width

        // The rows: a section's name on a row of its own, then its tasks, in source order.
        let rowsTop = headerBottom
        y = rowsTop
        var bands: [GanttSectionBand] = []
        var sectionLabels = [GanttText?](repeating: nil, count: categories.count)
        var sectionRows = [Box](repeating: Box(0, 0, 0, 0), count: categories.count)
        var barOf = [GanttBar?](repeating: nil, count: n)
        var nameIndex = 0
        var currentCategory = -1
        var nameOf = [Int](repeating: -1, count: n)
        for k in 0..<n where !tasks[k].vert {
            nameOf[k] = nameIndex
            nameIndex += 1
        }
        let styles = kotlinInt(m.sectionStyles)
        for k in 0..<n where !tasks[k].vert {
            let t = tasks[k]
            let c = categoryOf[k]
            if c != currentCategory {
                currentCategory = c
                if showSections && !at(categories, c, "").isEmpty && sectionLabels[c] == nil {
                    let mm = name(nameRequests.count + c)
                    let rowH = max(m.barHeight + m.barGap, mm.height + 8.0)
                    sectionLabels[c] = GanttText(
                        request: nameRequest(nameRequests.count + c), measured: mm, left: pad,
                        baseline: y + (rowH - mm.height) / 2.0 + (mm.lines.first?.baseline ?? 0.0)
                    )
                    sectionRows[c] = Box(0.0, y, width0, rowH)
                    bands.append(GanttSectionBand(index: c, styleIndex: styles > 0 ? c % styles : 0, y: y, height: rowH, x: 0.0, width: width0))
                    y += rowH
                }
            }
            let mm = name(nameOf[k])
            let rowH = max(m.barHeight + m.barGap, mm.height + 6.0)
            bands.append(GanttSectionBand(index: c, styleIndex: styles > 0 ? c % styles : 0, y: y, height: rowH, x: 0.0, width: width0))
            let s = scale.at(starts[k])
            let e = scale.at(ends[k])
            let re = scale.at(renderEnds[k].isNaN ? ends[k] : renderEnds[k])
            let barY = y + (rowH - m.barHeight) / 2.0
            let x = t.milestone ? x0 + s + 0.5 * (e - s) - 0.5 * m.barHeight : x0 + s
            let barWidth = t.milestone ? m.barHeight : re - s
            let label = GanttText(
                request: nameRequest(nameOf[k]), measured: mm, left: pad, baseline: y + (rowH - mm.height) / 2.0 + (mm.lines.first?.baseline ?? 0.0)
            )
            barOf[k] = GanttBar(
                task: k, x: x, y: barY, width: barWidth, height: m.barHeight, milestone: t.milestone, vert: false, label: label, labelPlace: 3,
                row: Box(0.0, y, width0, rowH)
            )
            y += rowH
        }
        let rowsBottom = y > rowsTop ? y : rowsTop + m.barHeight + m.barGap

        // `vert` markers: a line across the rows, the label under them.
        let vertLine = m.font * 1.25 + 4.0
        for (i, k) in vertTasks.enumerated() {
            let mm = ext(vertAt + i)
            let vx = x0 + scale.at(starts[k])
            let label = vertCenter[i].isNaN ? nil : GanttText(
                request: at(extra, vertAt + i, TextRequest("", size: m.font)), measured: mm, left: vertCenter[i] - mm.width / 2.0,
                baseline: rowsBottom + 4.0 + Double(vertRow[i]) * vertLine + (mm.lines.first?.baseline ?? 0.0)
            )
            barOf[k] = GanttBar(
                task: k, x: vx - 0.04 * m.barHeight, y: rowsTop, width: 0.08 * m.barHeight, height: rowsBottom - rowsTop, milestone: false,
                vert: true, label: label, labelPlace: 0, row: nil
            )
        }
        var bars: [GanttBar] = []
        for k in 0..<n { if let b = barOf[k] { bars.append(b) } }
        let height = rowsBottom + (vertEnds.isEmpty ? 0.0 : 4.0 + Double(vertEnds.count) * vertLine) + pad

        var order = Array(0..<n)
        StableSort.mergeSort(&order) { a, b in compareStart(starts[a], starts[b]) }
        let excludes = excludeRanges(model, order, starts, ends, scale, x0, rowsTop, rowsBottom - rowsTop, measure.work)
        var today: [Double]?
        if let now, model.todayMarker != "off" {
            let x = scale.at(now) + x0
            if !x.isNaN && x >= x0 && x <= x0 + timeline { today = [x, headerBottom, x, rowsBottom] }
        }
        return GanttGeometry(
            width: width, height: height, chartHeight: height, bands: bands, excludes: excludes, gridTop: headerBottom, gridBottom: rowsBottom, ticks: tickList,
            topTicks: [], bars: bars, sectionLabels: sectionLabels, sectionRows: sectionRows, today: today, title: title, column: column,
            headerTop: headerTop, headerBottom: headerBottom, pinned: true, wrappedLabels: wrapped, fallback: measure.fallback
        )
    }
}
