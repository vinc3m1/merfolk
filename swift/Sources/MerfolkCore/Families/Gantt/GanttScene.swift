// The Gantt chart scene: `GanttGeometry` drawn as Mermaid 12.2.0's ganttRenderer.js and gantt
// styles.js draw it under the redux themes (section bands at 20% opacity, task bars by state, labels
// inside or beside them, the time axis, excluded days, `vert` markers, the today line), in merfolk's
// draw ops, and the element table. Internal. Port changes line by line to GanttScene.kt.
// Arithmetic and sqrt only (tools/check-float-ops.sh).
//
// ganttRenderer.js and styles.js are (c) 2014 - 2022 Knut Sveidqvist, MIT licence; see THIRD_PARTY_NOTICES.md.

enum GanttScene {
    // Theme tokens: Mermaid's own names, so host and source overrides of them apply.
    private static let exclude = "excludeBkgColor"
    private static let sectionBkg = "sectionBkgColor"
    private static let altSectionBkg = "altSectionBkgColor"
    private static let sectionBkg2 = "sectionBkgColor2"
    private static let textColor = "textColor"
    private static let todayLine = "todayLineColor"
    private static let taskBkg = "taskBkgColor"
    private static let taskBorder = "taskBorderColor"
    private static let taskText = "taskTextColor"
    private static let taskTextOutside = "taskTextOutsideColor"
    private static let taskTextDark = "taskTextDarkColor"
    private static let taskTextClickable = "taskTextClickableColor"
    private static let activeBkg = "activeTaskBkgColor"
    private static let activeBorder = "activeTaskBorderColor"
    private static let doneBkg = "doneTaskBkgColor"
    private static let doneBorder = "doneTaskBorderColor"
    private static let critBkg = "critBkgColor"
    private static let critBorder = "critBorderColor"
    private static let vertColor = "vertLineColor"

    /// A section band's fill, slot 0 to 3: `.section0` to `.section3` at Mermaid's 20% opacity.
    static func bandFill(_ slot: Int) -> String { "ganttSection[\(slot)]" }

    /// The grid lines and the axis text: `.grid .tick` at Mermaid's 80% opacity. d3 draws the lines in
    /// `currentColor` (the page's text colour), which the `gridColor` of the tick's group does not reach,
    /// so both are the theme's `textColor`.
    static let gridLine = "ganttGridLine"
    static let axisText = "ganttAxisText"

    private static let tokens = [
        exclude, sectionBkg, altSectionBkg, sectionBkg2, textColor, todayLine, taskBkg, taskBorder, taskText, taskTextOutside, taskTextDark,
        taskTextClickable, activeBkg, activeBorder, doneBkg, doneBorder, critBkg, critBorder, vertColor,
    ]

    /// A chart Mermaid cannot draw, because its `getTasks()` throws (an invalid date, a first task with
    /// no start, a task with more than three fields, excluded days without end): merfolk draws the
    /// tasks it can place. A warning from `Merfolk.scene`, with the scene.
    static let cannotSchedule = DiagnosticCode.family("MF2521")

    static let codes: [DiagnosticCode] = [cannotSchedule]

    /// `theme`'s palette for `dark` with the Gantt tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        for t in tokens { entries.append(PaletteEntry(t, resolved.color(t) ?? Rgba(0, 0, 0, 0xff))) }
        entries.append(contentsOf: derived(resolved))
        return Palette(entries)
    }

    private static func alpha(_ c: Rgba?, _ fraction: Double) -> Rgba {
        let base = c ?? Rgba(0, 0, 0, 0xff)
        let a = kotlinInt((Double(base.alpha) * fraction + 0.5).rounded(.down))
        return Rgba(base.red, base.green, base.blue, a)
    }

    /// The tokens a Gantt scene derives from others in `resolved`: the section bands' fills and the
    /// grid's colours, at Mermaid's opacities. `ResolvedColors.scenePalette` derives them again when a
    /// view resolves host colours onto the scene's palette.
    static func derived(_ resolved: ResolvedColors) -> [PaletteEntry] {
        [
            PaletteEntry(bandFill(0), alpha(resolved.color(sectionBkg), 0.2)),
            PaletteEntry(bandFill(1), alpha(resolved.color(altSectionBkg), 0.2)),
            PaletteEntry(bandFill(2), alpha(resolved.color(sectionBkg2), 0.2)),
            PaletteEntry(bandFill(3), alpha(resolved.color(altSectionBkg), 0.2)),
            PaletteEntry(gridLine, alpha(resolved.color(textColor), 0.8)),
            PaletteEntry(axisText, alpha(resolved.color(textColor), 0.8)),
        ]
    }

    private static func tok(_ name: String) -> ColorRef { .token(name) }

    /// The clock when the host gives none: 1970-01-01T00:00 (no today line is drawn then).
    private static let noClock = 0.0

    /// `Merfolk.scene` for `model`.
    static func scene(
        _ model: GanttModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport, policy: LayoutPolicy,
        now: Double?
    ) -> SceneResult {
        if !control.charge(model.tasks.count + 1) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let clock = now ?? noClock
        // The schedule, its walks, the axis and the measuring are charged as they go (GanttWork).
        let work = GanttWork(control)
        let strict = GanttSchedule.schedule(model, clock, tolerant: false, work: work)
        if !work.flush() { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let schedule = strict.error == nil ? strict : GanttSchedule.schedule(model, clock, tolerant: true, work: work)
        if !work.flush() { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        var diagnostics: [Diagnostic] = []
        if let error = strict.error {
            let why = error == GanttSchedule.tooMuchWork ? error : "Mermaid cannot draw this Gantt chart (\(error))"
            diagnostics.append(Diagnostic(
                code: cannotSchedule, severity: .warning,
                message: "\(why); merfolk draws the tasks it can place", range: chartRange(model)
            ))
        }
        let metrics = GanttMetrics(model, theme.metrics.fontSize)
        let pinned = policy == .adaptive && viewport.widthClass.isBounded && viewport.widthClass.floor < pinnedBelow
        let width: Double
        if let useWidth = model.settings.useWidth {
            width = useWidth
        } else if policy == .adaptive && viewport.widthClass.isBounded {
            width = viewport.widthClass.floor
        } else {
            width = GanttLayout.defaultWidth
        }
        var geometry: GanttGeometry
        do {
            geometry = try layout(model, schedule, GanttMeasure(measurer: measurer, fallback: false, work: work), metrics, pinned, width, viewport, now)
        } catch {
            if work.stopped { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
            do {
                geometry = try layout(model, schedule, GanttMeasure(measurer: TestTextMeasurer(), fallback: true, work: work), metrics, pinned, width, viewport, now)
            } catch {
                if work.stopped { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
                return SceneResult(nil, [Merfolk.tooLargeToLayOutDiagnostic()])
            }
        }
        if !work.flush() || control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let budget = viewport.budget(theme.metrics.fontSize)
        let fits = !viewport.widthClass.isBounded || geometry.width <= budget
        let floor = viewport.widthClass.floor
        let fitScale = viewport.widthClass.isBounded && geometry.width > floor ? floor / geometry.width : 1.0
        let report = AdaptationReport(
            geometry.pinned ? [Adaptations.pinnedColumn] : [], geometry.fallback, policy, policy == .adaptive ? viewport.widthClass : .unbounded,
            nil, nil, geometry.wrappedLabels, fits, theme.metrics.fontSize * fitScale, 1, 1, .none
        )
        guard let scene = build(model, schedule, geometry, metrics, theme, report, control) else {
            return SceneResult(nil, [Merfolk.stopDiagnostic(control)])
        }
        if !control.charge(model.tasks.count) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, diagnostics)
    }

    /// Width classes below this get the pinned column (a phone, or a narrow pane).
    static let pinnedBelow = 600.0

    private static func layout(
        _ model: GanttModel, _ schedule: GanttScheduleResult, _ measure: GanttMeasure, _ metrics: GanttMetrics, _ pinned: Bool, _ width: Double,
        _ viewport: Viewport, _ now: Double?
    ) throws -> GanttGeometry {
        if pinned { return try GanttLayout.pinned(model, schedule, measure, metrics, viewport.widthClass.floor, now) }
        return try GanttLayout.mermaid(model, schedule, measure, metrics, width, now)
    }

    /// The whole chart's range, for a diagnostic about all of it: from the first task to the last.
    private static func chartRange(_ model: GanttModel) -> SourceRange {
        guard let first = model.tasks.first?.range, let last = model.tasks.last?.range else {
            return SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
        }
        return SourceRange(start: first.start, end: last.end, startLine: first.startLine, startColumn: first.startColumn, endLine: last.endLine, endColumn: last.endColumn)
    }

    private static func text(_ t: GanttText, _ color: ColorRef) -> DrawOp.Text {
        SceneText.placed(t.request, t.measured, left: t.left, top: t.top, width: t.measured.width, align: .left, color: color)
    }

    /// A label as Mermaid's classes paint it: bold when clickable, italic for a milestone.
    private static func styled(_ t: GanttText, _ bold: Bool, _ italic: Bool) -> GanttText {
        if !bold && !italic { return t }
        let r = t.request
        let spans = italic ? [TextSpan(0, r.text.utf16.count, TextStyle(weight: bold ? 700 : r.weight, italic: true))] : []
        return GanttText(
            request: TextRequest(r.text, size: r.size, maxWidth: r.maxWidth, weight: bold ? 700 : r.weight, spans: spans, direction: r.direction),
            measured: t.measured, left: t.left, baseline: t.baseline
        )
    }

    /// Fill and stroke of a task, as styles.js's classes give them (`task0`, `active0`, `crit0`, `doneCrit0`, …).
    private static func paint(_ task: GanttTask, _ slot: Int) -> (ColorRef?, Stroke?) {
        if slot >= 4 { return (.literal(Rgba(0, 0, 0, 0xff)), nil) }
        let fill: String
        var stroke: String
        if task.active {
            fill = activeBkg
            stroke = task.crit ? critBorder : activeBorder
        } else if task.done {
            fill = doneBkg
            stroke = task.crit ? critBorder : doneBorder
        } else if task.crit {
            fill = critBkg
            stroke = critBorder
        } else {
            fill = taskBkg
            stroke = taskBorder
        }
        if task.vert { stroke = vertColor }
        return (tok(fill), Stroke(tok(stroke), 2.0, []))
    }

    /// A label's colour by where it is (inside the bar or beside it) and the task's classes.
    private static func labelColor(_ task: GanttTask, _ place: Int) -> String {
        let clickable = task.classes.contains("clickable")
        let outside = place != 0
        if clickable { return outside && task.done ? taskTextOutside : taskTextClickable }
        if task.vert { return vertColor }
        if !outside { return task.active || task.done ? taskTextDark : taskText }
        return task.active ? taskTextDark : taskTextOutside
    }

    /// The today line's stroke: Mermaid's `todayLineColor`, 2 wide, with the `todayMarker` style over it.
    private static func todayStroke(_ marker: String, _ sources: SourceFilter) -> Stroke {
        var color = tok(todayLine)
        var width = 2.0
        var dash: [Double] = []
        if !marker.isEmpty {
            let declarations = marker.utf16Split(ch(","))
            let style = sources.style(ElementStyles.resolve(declarations))
            if let s = style.stroke { color = .literal(s) }
            if let w = style.strokeWidth { width = w }
            if let d = style.strokeDash { dash = d }
            var opacity = 1.0
            // An opacity is paint: kept only with the source's colours.
            for d in sources.keepsElementColors ? declarations : [] {
                let u = Array(d.utf16)
                guard let at = u.firstIndex(of: ch(":")), at > 0 else { continue }
                let property = utf16String(asciiLower(MermaidLexing.jsTrim(Array(u[0..<at]))))
                if property != "opacity" && property != "stroke-opacity" { continue }
                let v = GanttDates.jsToNumber(MermaidLexing.jsTrim(Array(u[(at + 1)...])))
                if !v.isNaN { opacity *= v < 0.0 ? 0.0 : (v > 1.0 ? 1.0 : v) }
            }
            if opacity < 1.0 {
                if case .literal(let c) = color {
                    color = .literal(alpha(c, opacity))
                } else {
                    color = .literal(Rgba(0xff, 0, 0, kotlinInt((255.0 * opacity + 0.5).rounded(.down))))
                }
            }
        }
        return Stroke(color, width, dash)
    }

    /// Whether `t` is a midnight.
    private static func midnight(_ t: Double) -> Bool { t - GanttDates.dayOf(t) * GanttDates.msPerDay == 0.0 }

    /// `YYYY-MM-DD`, with `HH:mm` (and seconds, milliseconds) when the time is not midnight, or when
    /// `withTime`: how a date is read out.
    private static func spoken(_ t: Double, _ withTime: Bool = false) -> String {
        if t == GanttSchedule.unset || t.isNaN { return "?" }
        if midnight(t) && !withTime { return utf16String(GanttDates.isoDate(t)) }
        let withSeconds = GanttDates.seconds(t) != 0 || GanttDates.milliseconds(t) != 0
        let time = (try? GanttDates.format(t, Array((withSeconds ? "HH:mm:ss" : "HH:mm").utf16))) ?? []
        return utf16String(GanttDates.isoDate(t)) + " " + utf16String(time)
    }

    private static func taskLabel(_ task: GanttTask, _ s: GanttScheduled?) -> String {
        let name = MermaidLexing.jsTrim(task.label)
        var parts: [String] = []
        if task.milestone { parts.append("milestone") }
        if task.vert { parts.append("marker") }
        if task.active { parts.append("active") }
        if task.done { parts.append("done") }
        if task.crit { parts.append("critical") }
        let start = s?.start ?? GanttSchedule.unset
        let end: Double
        if let s {
            end = !s.renderEnd.isNaN ? s.renderEnd : s.end
        } else {
            end = GanttSchedule.unset
        }
        let scheduled = start != GanttSchedule.unset && !start.isNaN && end != GanttSchedule.unset && !end.isNaN
        let dates: String
        if !scheduled {
            dates = "not scheduled"
        } else if task.milestone || task.vert {
            dates = spoken(start)
        } else if midnight(start) && midnight(end) && end > start {
            // Mermaid's end is exclusive: a task of whole days is read out to its last day, not the day after.
            let last = end - GanttDates.msPerDay
            dates = last == start ? spoken(start) : spoken(start) + " to " + spoken(last)
        } else {
            dates = spoken(start) + " to " + spoken(end, !midnight(start))
        }
        let tags = parts.isEmpty ? "" : ", " + parts.joined(separator: ", ")
        return name + tags + ", " + dates
    }

    private static func union(_ a: Box, _ b: Box?) -> Box {
        guard let b else { return a }
        let x0 = min(a.x, b.x)
        let y0 = min(a.y, b.y)
        let x1 = max(a.x + a.width, b.x + b.width)
        let y1 = max(a.y + a.height, b.y + b.height)
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    private static func finite(_ b: Box) -> Bool { !b.x.isNaN && !b.y.isNaN && !b.width.isNaN && !b.height.isNaN }

    private static func build(
        _ model: GanttModel, _ schedule: GanttScheduleResult, _ g: GanttGeometry, _ metrics: GanttMetrics, _ theme: Theme, _ report: AdaptationReport,
        _ control: Control
    ) -> Scene? {
        let tasks = model.tasks
        var ops: [DrawOp] = []
        var columnOps: [DrawOp] = []
        var headerOps: [DrawOp] = []
        let sorted = GanttLayout.categories(tasks)
        let categories = sorted.names
        let categoryOf = sorted.of
        let sectionIds = categories.map { sectionElementId($0) }
        let slot = kotlinInt(metrics.sectionStyles)

        // Section bands (Mermaid draws them after the excluded days and the grid; pinned, under everything).
        var bandOps: [DrawOp] = []
        var bandsBySection = [[DrawOp]](repeating: [], count: categories.count)
        for b in g.bands {
            let fill: ColorRef = b.styleIndex < 4 ? tok(bandFill(b.styleIndex)) : .literal(Rgba(0, 0, 0, 51))
            if b.index >= 0 && b.index < bandsBySection.count { bandsBySection[b.index].append(.rect(DrawOp.Rect(b.x, b.y, b.width, b.height, 0.0, fill, nil))) }
            if g.pinned { columnOps.append(.rect(DrawOp.Rect(b.x, b.y, g.column, b.height, 0.0, fill, nil))) }
        }
        for c in 0..<categories.count where !bandsBySection[c].isEmpty {
            // Tasks before any `section` are in Mermaid's section '', which is no element: its bands are plain ops.
            if categories[c].isEmpty {
                bandOps.append(contentsOf: bandsBySection[c])
            } else {
                bandOps.append(.group(DrawOp.Group(sectionIds[c], bandsBySection[c])))
            }
        }

        var excludeOps: [DrawOp] = []
        for e in g.excludes where finite(e) && e.width > 0.0 { excludeOps.append(.rect(DrawOp.Rect(e.x, e.y, e.width, e.height, 0.0, tok(exclude), nil))) }

        var gridOps: [DrawOp] = []
        let gridStroke = Stroke(tok(gridLine), 1.0, [])
        for t in g.ticks where !t.x.isNaN {
            gridOps.append(.path(DrawOp.Path([.moveTo(x: t.x, y: g.gridBottom), .lineTo(x: t.x, y: g.gridTop)], nil, gridStroke)))
        }
        if !g.pinned && metrics.topAxis {
            for t in g.topTicks where !t.x.isNaN {
                gridOps.append(.path(DrawOp.Path(
                    [.moveTo(x: t.x, y: metrics.topPadding), .lineTo(x: t.x, y: g.chartHeight - metrics.gridLineStartPadding)], nil, gridStroke
                )))
            }
        }
        // The tick labels were measured and charged with the axis, each up to the label limit, and
        // there may be thousands: a check every `GanttLayout.ticksPerCheck` of them.
        var axisOps: [DrawOp] = []
        for (i, t) in g.ticks.enumerated() {
            if i % GanttLayout.ticksPerCheck == GanttLayout.ticksPerCheck - 1 && !control.charge(0) { return nil }
            if let l = t.label, !l.left.isNaN { axisOps.append(.text(text(l, tok(axisText)))) }
        }
        for (i, t) in g.topTicks.enumerated() {
            if i % GanttLayout.ticksPerCheck == GanttLayout.ticksPerCheck - 1 && !control.charge(0) { return nil }
            if let l = t.label, !l.left.isNaN { axisOps.append(.text(text(l, tok(axisText)))) }
        }
        if g.pinned {
            headerOps.append(.rect(DrawOp.Rect(0.0, g.headerTop, g.width, g.headerBottom - g.headerTop, 0.0, tok(Tokens.background), nil)))
            headerOps.append(contentsOf: axisOps)
            headerOps.append(.path(DrawOp.Path([.moveTo(x: 0.0, y: g.headerBottom), .lineTo(x: g.width, y: g.headerBottom)], nil, gridStroke)))
        }

        // Bars, then their labels (Mermaid appends every rect, then every text).
        var barOps = [[DrawOp]](repeating: [], count: tasks.count)
        var labelOps = [[DrawOp]](repeating: [], count: tasks.count)
        var barBox = [Box?](repeating: nil, count: tasks.count)
        var labelBox = [Box?](repeating: nil, count: tasks.count)
        var drawOrder: [Int] = []
        for bar in g.bars {
            let k = bar.task
            if k < 0 || k >= tasks.count { continue }
            let t = tasks[k]
            drawOrder.append(k)
            let category = t.vert ? 0 : categoryOf[k]
            let painted = paint(t, category < 0 || slot <= 0 ? 0 : category % slot)
            if !bar.x.isNaN && !bar.width.isNaN {
                if bar.vert {
                    barOps[k].append(.rect(DrawOp.Rect(bar.x, bar.y, bar.width, bar.height, 0.0, painted.0, painted.1)))
                    barBox[k] = Box(bar.x, bar.y, bar.width, bar.height)
                } else if bar.milestone {
                    // `.milestone { transform: rotate(45deg) scale(0.8, 0.8) }` about the square's centre.
                    let cx = bar.x + bar.width / 2.0
                    let cy = bar.y + bar.height / 2.0
                    let r = 0.8 * bar.height * (0.5).squareRoot()
                    barOps[k].append(.path(DrawOp.Path(
                        [.moveTo(x: cx, y: cy - r), .lineTo(x: cx + r, y: cy), .lineTo(x: cx, y: cy + r), .lineTo(x: cx - r, y: cy), .close],
                        painted.0, painted.1
                    )))
                    barBox[k] = Box(cx - r, cy - r, 2.0 * r, 2.0 * r)
                } else {
                    let w = bar.width < 0.0 ? 0.0 : bar.width
                    barOps[k].append(.rect(DrawOp.Rect(bar.x, bar.y, w, bar.height, 3.0, painted.0, painted.1)))
                    barBox[k] = Box(bar.x, bar.y, w, bar.height)
                }
            }
            if let label = bar.label, !label.left.isNaN {
                let clickable = t.classes.contains("clickable")
                let styledLabel = styled(label, clickable, t.milestone)
                let op = DrawOp.text(text(styledLabel, tok(g.pinned && !t.vert ? textColor : labelColor(t, bar.labelPlace))))
                labelOps[k].append(op)
                labelBox[k] = label.box
                if g.pinned && !t.vert { columnOps.append(op) }
            }
        }

        var sectionOps: [DrawOp] = []
        for c in 0..<categories.count {
            guard c < g.sectionLabels.count, let label = g.sectionLabels[c] else { continue }
            let op = DrawOp.text(text(label, tok(Tokens.titleColor)))
            if categories[c].isEmpty { continue }
            sectionOps.append(.group(DrawOp.Group(sectionIds[c], [op])))
            if g.pinned { columnOps.append(op) }
        }

        var todayOps: [DrawOp] = []
        if let today = g.today, today.count == 4 {
            todayOps.append(.path(DrawOp.Path([.moveTo(x: today[0], y: today[1]), .lineTo(x: today[2], y: today[3])], nil, todayStroke(model.todayMarker, theme.sources))))
        }
        var titleOps: [DrawOp] = []
        if let title = g.title { titleOps.append(.text(text(title, tok(Tokens.titleColor)))) }

        if g.pinned {
            ops.append(contentsOf: bandOps)
            ops.append(contentsOf: excludeOps)
            ops.append(contentsOf: gridOps)
            for k in drawOrder where !barOps[k].isEmpty { ops.append(.group(DrawOp.Group(tasks[k].elementId, barOps[k]))) }
            ops.append(contentsOf: todayOps)
            for k in drawOrder where !labelOps[k].isEmpty { ops.append(.group(DrawOp.Group(tasks[k].elementId, labelOps[k]))) }
            ops.append(contentsOf: sectionOps)
            ops.append(contentsOf: headerOps)
            ops.append(contentsOf: titleOps)
            let separator = DrawOp.path(DrawOp.Path([.moveTo(x: g.column, y: g.headerBottom), .lineTo(x: g.column, y: g.gridBottom)], nil, gridStroke))
            columnOps.append(separator)
            ops.append(separator)
        } else {
            ops.append(contentsOf: excludeOps)
            ops.append(contentsOf: gridOps)
            ops.append(contentsOf: axisOps)
            ops.append(contentsOf: bandOps)
            for k in drawOrder where !barOps[k].isEmpty { ops.append(.group(DrawOp.Group(tasks[k].elementId, barOps[k]))) }
            for k in drawOrder where !labelOps[k].isEmpty { ops.append(.group(DrawOp.Group(tasks[k].elementId, labelOps[k]))) }
            ops.append(contentsOf: sectionOps)
            ops.append(contentsOf: todayOps)
            ops.append(contentsOf: titleOps)
        }
        // The ops are put together from up to 20,000 tick labels and grid lines: a check once they are, and
        // another before the scene is made, so neither copying them nor freeing what they were made from
        // runs on for milliseconds without one; the tick labels' and grid lines' own lists, copied into the
        // ops, are freed between two checks.
        if !control.charge(0) { return nil }
        gridOps = []
        axisOps = []
        if !control.charge(0) { return nil }

        // The element table: tasks in model order, then sections; reading order by section, then markers.
        var elements: [SceneElement] = []
        var readingKeys: [Int] = []
        var rowOf: [Int: Box] = [:] // lookup only, never iterated
        for bar in g.bars { if let row = bar.row { rowOf[bar.task] = row } }
        var firstTaskOfSection = [Int](repeating: -1, count: categories.count)
        for k in 0..<tasks.count where !tasks[k].vert {
            let c = categoryOf[k]
            if c >= 0 && firstTaskOfSection[c] < 0 { firstTaskOfSection[c] = k }
        }
        for k in 0..<tasks.count {
            let t = tasks[k]
            let s = k < schedule.tasks.count ? schedule.tasks[k] : nil
            let row = rowOf[k]
            var bounds = union(barBox[k] ?? labelBox[k] ?? Box(0, 0, 0, 0), labelBox[k])
            if let row { bounds = union(row, barBox[k]) }
            let click = t.click.map { FlowClick(link: $0.link, target: nil, callback: $0.callback, callbackArgs: $0.callbackArgs) }
            let label = taskLabel(t, s)
            if t.vert {
                let hit: HitShape
                if let b = barBox[k] {
                    let cx = b.x + b.width / 2.0
                    hit = .polyline(HitShape.Polyline([Point(cx, b.y), Point(cx, b.y + b.height)], 4.0))
                } else {
                    hit = .roundedRect(HitShape.RoundedRect(bounds, 0.0))
                }
                elements.append(SceneElement(t.elementId, .edge, bounds, hit, labelBox[k], label, 0, nil, t.range, click: click))
                readingKeys.append(2 * tasks.count + k)
            } else {
                let c = categoryOf[k]
                elements.append(SceneElement(
                    t.elementId, .node, bounds, .roundedRect(HitShape.RoundedRect(bounds, row != nil ? 0.0 : 3.0)), nil, label, 0,
                    c < 0 || categories[c].isEmpty ? nil : sectionIds[c], t.range, click: click
                ))
                readingKeys.append(2 * k + 1)
            }
        }
        // Each section's bounds: its row, then its tasks' in task order.
        var sectionBounds = (0..<categories.count).map { c in c < g.sectionRows.count ? g.sectionRows[c] : Box(0, 0, 0, 0) }
        for k in 0..<tasks.count where k < elements.count && categoryOf[k] >= 0 {
            sectionBounds[categoryOf[k]] = union(sectionBounds[categoryOf[k]], elements[k].bounds)
        }
        var firstSection: [[UInt16]: Int] = [:] // lookup only, never iterated
        for i in 0..<model.sections.count {
            let key = Array(model.sections[i].utf16)
            if firstSection[key] == nil { firstSection[key] = i }
        }
        for c in 0..<categories.count where !categories[c].isEmpty {
            // Tapped on its own row; its bounds take in its tasks, which Mermaid can place away from that
            // row (bars go by task order, section bands by JavaScript's key order) and whose labels can
            // stand outside the band.
            let row = c < g.sectionRows.count ? g.sectionRows[c] : Box(0, 0, 0, 0)
            let b = sectionBounds[c]
            let name = MermaidLexing.jsTrim(LabelText.oneLine(MermaidLexing.breakLines(categories[c])))
            let index = firstSection[Array(categories[c].utf16)] ?? -1
            let first = max(firstTaskOfSection[c], 0)
            let range = index >= 0 && index < model.sectionRanges.count ? model.sectionRanges[index] : tasks[first].range
            elements.append(SceneElement(sectionIds[c], .cluster, b, .roundedRect(HitShape.RoundedRect(row, 0.0)), nil, "Section " + name, 0, nil, range))
            readingKeys.append(2 * first)
        }
        let orderedElements = ordered(elements, readingKeys)

        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        let sticky = g.pinned && g.headerBottom > g.headerTop ? StickyHeader(g.headerTop, g.headerBottom, headerOps) : nil
        var corner: [DrawOp] = []
        if sticky != nil {
            corner.append(.rect(DrawOp.Rect(0.0, g.headerTop, g.column, g.headerBottom - g.headerTop, 0.0, tok(Tokens.background), nil)))
            corner.append(.path(DrawOp.Path([.moveTo(x: 0.0, y: g.headerBottom), .lineTo(x: g.column, y: g.headerBottom)], nil, gridStroke)))
        }
        let column = g.pinned ? StickyColumn(0.0, g.column, columnOps, corner: corner) : nil
        var accTitle = model.accTitle
        if accTitle?.isEmpty ?? true {
            let t = model.diagramTitle.map { MermaidLexing.jsTrim($0) }
            accTitle = t?.isEmpty ?? true ? model.title : t
        }
        let accDescr = model.accDescr?.isEmpty ?? true ? nil : model.accDescr
        if !control.charge(0) { return nil }
        return Scene(
            g.width, g.height, light, dark, ops, orderedElements, report, accessibilityTitle: accTitle, accessibilityDescription: accDescr,
            sourceTheme: source, stickyHeader: sticky, stickyColumn: column
        )
    }

    /// The section's element id: `section:` and its name (Mermaid draws one title per name).
    static func sectionElementId(_ name: String) -> String { "section:" + name }

    /// The elements with their reading positions set from `keys` (ties in table order).
    private static func ordered(_ elements: [SceneElement], _ keys: [Int]) -> [SceneElement] {
        let idx = Array(0..<elements.count)
        // parity: a total order: the index breaks ties.
        let byReading = idx.sorted { a, b in keys[a] != keys[b] ? keys[a] < keys[b] : a < b }
        var reading = [Int](repeating: 0, count: elements.count)
        for (r, i) in byReading.enumerated() { reading[i] = r }
        var out: [SceneElement] = []
        for (i, e) in elements.enumerated() {
            out.append(SceneElement(
                e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, reading[i], e.parent, e.sourceRange, click: e.click,
                tooltip: e.tooltip
            ))
        }
        return out
    }

    /// `EstimatedSize.of` for `model`, before it is fitted to a width: counts only, no text measured.
    /// Mermaid's rows (a bar and a gap each) and paddings, 1200 wide as authored; the pinned layout's
    /// rows and a section row each for a bounded width below 600.
    static func estimate(_ model: GanttModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return .zero }
        let m = GanttMetrics(model, Theme.neoLite.metrics.fontSize)
        var rows = 0
        for t in model.tasks where !t.vert { rows += 1 }
        let sections = GanttLayout.categories(model.tasks).names
        let gap = m.barHeight + m.barGap
        let bounded = viewport.widthClass.isBounded
        if policy == .adaptive && bounded && viewport.widthClass.floor < pinnedBelow {
            var sectionRows = 0
            for s in sections where !s.isEmpty { sectionRows += 1 }
            let title = GanttLayout.shownTitle(model) == nil ? 0.0 : m.titleFont * 1.25 + 8.0
            return EstimatedSize(width: viewport.widthClass.floor, height: 8.0 + title + m.axisFont * 1.25 + 8.0 + Double(rows + sectionRows) * gap + 8.0)
        }
        let width = model.settings.useWidth ?? (policy == .adaptive && bounded ? viewport.widthClass.floor : GanttLayout.defaultWidth)
        var height = 2.0 * m.topPadding + Double(rows) * gap
        // A `vert` marker's label under its line, about a line's descent below its baseline.
        if model.tasks.contains(where: { $0.vert }) {
            height = max(height, m.gridLineStartPadding + Double(rows) * gap + m.barHeight * 2.0 + 20.0 * m.font / 11.0 + 0.25 * m.vertFont + 4.0)
        }
        return EstimatedSize(width: width, height: height)
    }

    /// The element ids in the table's order: the tasks (`vert` markers too), then the sections (not Mermaid's section '' before any).
    static func elementIds(_ model: GanttModel) -> [String] {
        var ids: [String] = []
        for t in model.tasks { ids.append(t.elementId) }
        for section in GanttLayout.categories(model.tasks).names where !section.isEmpty { ids.append(sectionElementId(section)) }
        return ids
    }
}
