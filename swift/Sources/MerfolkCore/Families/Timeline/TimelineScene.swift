// The timeline's layout and scene: internal. Port changes line by line to TimelineScene.kt.
// Arithmetic, floor, ceil, min and max only (tools/check-float-ops.sh).
//
// The layout is obsidianmd/pele@3a2f075 (1.13.0), src/diagrams/timeline/render.ts (MIT License,
// Copyright (c) 2026 kepano; the full notice is in THIRD_PARTY_NOTICES.md). Across (`timeline`,
// `timeline LR`): section headers over their columns, a column per time period with its box above
// the axis and its events stacked below, a dot where it meets the axis, the axis ending in an arrow.
// Down (`timeline TD`, and the adaptive policy's turn for a narrow view, Pele's `turnToFit`): the
// periods in a column on the left, the axis to their right, each period's events in a column right
// of it on a spine, section headers across the whole width; in a view of bounded width the two
// columns share the width the view has at its smallest text, each narrowed to its widest label (at
// least 72), so the timeline fits a phone. Differences from Pele: a label too wide for its column
// widens the column instead of being cut between characters; texts are drawn at Mermaid's redux
// weight (600).
//
// Differences from Mermaid's own renderer, besides the geometry: Mermaid groups periods by section
// name (two sections of one name both draw every period of that name) and draws no period declared
// before the first section when there are sections; here each period is under the section it was
// declared in, and periods before the first section lead, in neutral colours, as in Pele.
//
// The colours are Mermaid's redux-color timeline (diagrams/timeline/styles.js): a section's header,
// periods and events take palette slot `k` (the section's index, or without sections each period's
// own index unless `timeline.disableMulticolor`, mod 12): filled with `borderColorArray[k]` in light
// (`mainBkg` in dark) and outlined with it; events drawn as Mermaid's `brightness(120%)` filter draws
// them, each channel times 1.2; text in `nodeBorder`, weight 600; the axis and the connectors in
// `nodeBorder`, 2 wide, the connectors dashed as Mermaid's; each box casting the shared 4,4
// `shadowColor` shadow, as the neo look's drop shadow (neo-lite is redux-color in the neo look).

enum TimelineScene {
    // Pele's measures.
    private static let padX = 12.0
    private static let padY = 8.0
    private static let minText = 152.0
    private static let maxText = 216.0
    private static let eventTextTD = 264.0
    private static let gap = 20.0
    private static let axisGap = 20.0
    private static let spine = 14.0
    private static let eventGap = 8.0
    private static let sectionGap = 8.0
    private static let tail = 12.0
    private static let arrowSize = 8.0
    private static let dotRadius = 4.0
    private static let minFit = 72.0

    /// Mermaid's redux `fontWeight`.
    private static let weight = 600
    private static let titleWeight = 700
    private static let lineWidth = 2.0
    private static let slots = 12

    /// A period's, section's and event's fill in palette slot `k`: `borderColorArray[k]` in light, `mainBkg` in dark.
    static func fillToken(_ k: Int) -> String { "timelineFill[\(k)]" }

    /// An event's fill in slot `k`: the period's fill through Mermaid's `brightness(120%)`.
    static func eventFillToken(_ k: Int) -> String { "timelineEventFill[\(k)]" }

    /// An event's outline in slot `k`: `borderColorArray[k]` through `brightness(120%)`.
    static func eventStrokeToken(_ k: Int) -> String { "timelineEventStroke[\(k)]" }

    /// Each channel times 1.2, rounded, at most 255: CSS `brightness(120%)`.
    private static func brighter(_ c: Rgba) -> Rgba { Rgba(bright(c.red), bright(c.green), bright(c.blue), c.alpha) }

    private static func bright(_ v: Int) -> Int {
        let b = (v * 12 + 5) / 10
        return b > 255 ? 255 : b
    }

    /// The tokens a timeline scene derives from other colours, from `resolved` for `dark`; so host
    /// colours reach them (`ResolvedColors.scenePalette`).
    static func derived(_ resolved: ResolvedColors, _ dark: Bool) -> [PaletteEntry] {
        var out: [PaletteEntry] = []
        let mainBkg = resolved.color(Tokens.mainBkg) ?? Rgba(0xff, 0xff, 0xff, 0xff)
        for k in 0..<slots {
            let border = resolved.color(Tokens.clusterBorder(k)) ?? mainBkg
            let fill = dark ? mainBkg : border
            out.append(PaletteEntry(fillToken(k), fill))
            out.append(PaletteEntry(eventFillToken(k), brighter(fill)))
            out.append(PaletteEntry(eventStrokeToken(k), brighter(border)))
        }
        return out
    }

    private static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        entries.append(contentsOf: derived(resolved, dark))
        return Palette(entries)
    }

    /// A group of periods: a section's (by index), or those before the first section (-1).
    private final class Group {
        let section: Int
        var periods: [Int] = []

        init(_ section: Int) { self.section = section }
    }

    /// Text placed by the layout: a request, its measurement, and the box it is centred in.
    private struct Placed {
        let request: TextRequest
        let measured: TextMeasurement
        let cx: Double
        let cy: Double
    }

    /// A box of the layout: its element, rectangle, colours, and text.
    private struct Item {
        let elementId: String
        let kind: ElementKind
        let box: Box
        let fill: String
        let stroke: String
        let text: Placed
        let parent: String?
        let range: SourceRange
        let spoken: String
        let extra: [DrawOp]
    }

    private final class Laid {
        var width = 0.0
        var height = 0.0
        var axis: [DrawOp] = []
        var items: [Item] = []
        var title: Placed?
        var rounds = 0
    }

    /// Measures a batch, or nil when the control says stop.
    private typealias Measure = ([TextRequest]) -> [TextMeasurement]?

    static func scene(
        _ model: TimelineModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport,
        policy: LayoutPolicy, prior: AdaptationDecision?
    ) -> SceneResult {
        let size = theme.metrics.fontSize
        let budget = viewport.budget(size)
        var fallback = false
        var stopped = false
        let measure: Measure = { requests in
            if stopped || !control.charge(requests.count) {
                stopped = true
                return nil
            }
            var m = Planner.measureOnce(measurer, requests)
            if !control.charge(0) {
                stopped = true
                return nil
            }
            if m == nil {
                fallback = true
                m = TestTextMeasurer().measure(requests)
            }
            return m
        }
        let authoredDown = model.direction == .tb
        guard var laid = layout(model, theme, measure, authoredDown, budget) else {
            return SceneResult(nil, [Merfolk.stopDiagnostic(control)])
        }
        var down = authoredDown
        var layouts = 1
        var rounds = laid.rounds
        var adaptations: [String] = []
        var decision = AdaptationDecision.none
        let adaptive = policy == .adaptive && budget != Double.infinity
        let flip = FlipPolicy.of(canFlip: adaptive && TimelineFamily.canFlip(model), budget: budget, streaming: viewport.streaming, prior: prior)
        if flip.tries(laid.width) {
            guard let turned = layout(model, theme, measure, true, budget) else {
                return SceneResult(nil, [Merfolk.stopDiagnostic(control)])
            }
            layouts += 1
            rounds += turned.rounds
            if flip.narrower(turned.width, laid.width) {
                laid = turned
                down = true
                adaptations.append(Adaptations.flipDirection)
                decision = AdaptationDecision.flippedDecision
            }
        }
        let floor = viewport.widthClass.floor
        let fitTextSize = !viewport.widthClass.isBounded || !(laid.width > floor) ? size : size * (floor / laid.width)
        let report = AdaptationReport(
            adaptations, fallback, policy, policy == .adaptive ? viewport.widthClass : WidthClass.unbounded,
            down ? .tb : .lr, nil, 0, !viewport.widthClass.isBounded || laid.width <= budget,
            fitTextSize, rounds, layouts, decision
        )
        return SceneResult(build(model, laid, theme, report, control), [])
    }

    /// The size guess for `model`: the layout run on texts guessed from their length (0.6 em a
    /// character, wrapped at the column, 1.25 em a line), turned down under `LayoutPolicy.adaptive` as
    /// the scene does when that is narrower.
    static func estimate(_ model: TimelineModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let theme = Theme.neoLite
        let budget = viewport.budget(theme.metrics.fontSize)
        let guess: Measure = { requests in
            var out: [TextMeasurement] = []
            for r in requests {
                var natural = 0.0
                var lines = 0.0
                // parity: splits an array of UTF-16 units, not a String.
                for line in Array(r.text.utf16).split(separator: ch("\n"), omittingEmptySubsequences: false) {
                    let w = Double(line.count) * 0.6 * r.size
                    let wraps = w > r.maxWidth ? (w / r.maxWidth).rounded(.up) : 1.0
                    lines += wraps
                    let lw = w > r.maxWidth ? r.maxWidth : w
                    if lw > natural { natural = lw }
                }
                out.append(TextMeasurement(width: natural, height: lines * 1.25 * r.size, lines: [], overflowed: false))
            }
            return out
        }
        let authoredDown = model.direction == .tb
        guard let laid = layout(model, theme, guess, authoredDown, budget) else { return EstimatedSize.zero }
        if policy == .adaptive && budget != Double.infinity && !authoredDown && laid.width > budget && !model.periods.isEmpty {
            guard let turned = layout(model, theme, guess, true, budget) else { return EstimatedSize(width: laid.width, height: laid.height) }
            if turned.width < laid.width { return EstimatedSize(width: turned.width, height: turned.height) }
        }
        return EstimatedSize(width: laid.width, height: laid.height)
    }

    /// What a time period, event, section or title shows: Mermaid draws them as plain text, breaking
    /// lines at `<br>` and at white space it collapses.
    static func display(_ text: String) -> String {
        let broken = Array(MermaidLexing.breakLines(text).utf16)
        var out: [UInt16] = []
        var lineStart = true
        var space = false
        for c in broken {
            if c == ch("\n") {
                out.append(c)
                lineStart = true
                space = false
                continue
            }
            if CharClasses.isJsSpace(c) {
                if !lineStart { space = true }
                continue
            }
            if space { out.append(ch(" ")) }
            space = false
            lineStart = false
            out.append(c)
        }
        return utf16String(out)
    }

    private static func request(_ text: String, _ size: Double, _ width: Double, _ weight: Int) -> TextRequest {
        TextRequest(display(text), size: size, maxWidth: width, weight: weight)
    }

    private static func round(_ v: Double) -> Double { (v + 0.5).rounded(.down) }

    private static func layout(_ model: TimelineModel, _ theme: Theme, _ measure: Measure, _ vertical: Bool, _ budget: Double) -> Laid? {
        let laid = Laid()
        let size = theme.metrics.fontSize
        let small = round(size * 0.875)
        let pad = theme.metrics.diagramPadding
        let multicolor = !model.disableMulticolor
        let periods = model.periods
        let hasSections = !model.sections.isEmpty

        var groups: [Group] = []
        for k in 0..<model.sections.count { groups.append(Group(k)) }
        let leading = Group(-1)
        for i in 0..<periods.count {
            if let s = periods[i].section, s >= 0, s < groups.count { groups[s].periods.append(i) } else { leading.periods.append(i) }
        }
        if !leading.periods.isEmpty { groups.insert(leading, at: 0) }

        // Columns widen, up to a point, for a word that would not fit. Running down, the two columns
        // share the width the view has, in whole points so that the rounded-up width stays in it.
        let room = vertical && budget != Double.infinity ? budget.rounded(.down) - 2.0 * pad : Double.infinity
        let taken = axisGap + spine * 2.0 + 4.0 * padX
        let periodText = mn(minText, mx(80.0, round((room - taken) * 0.38)))
        var eventText = mn(eventTextTD, mx(110.0, room - taken - periodText))
        var textW = periodText

        // Each measurement goes with the request it answers, and so with the widths it was taken at.
        var requested: [TextRequest] = []
        var requestedTextW = textW
        var requestedEventW = textW
        func measureTexts() -> [TextMeasurement]? {
            var requests: [TextRequest] = []
            for p in periods { requests.append(request(p.text, size, textW, weight)) }
            let eventW = vertical ? eventText : textW
            for p in periods { for e in p.events { requests.append(request(e.text, small, eventW, weight)) } }
            requested = requests
            requestedTextW = textW
            requestedEventW = eventW
            laid.rounds += 1
            return measure(requests)
        }

        guard var measured = measureTexts() else { return nil }
        var widest = 0.0
        var widestEvent = 0.0
        for k in 0..<periods.count where k < measured.count { widest = mx(widest, measured[k].width) }
        for k in periods.count..<max(measured.count, periods.count) { widestEvent = mx(widestEvent, measured[k].width) }
        if !vertical { widest = mx(widest, widestEvent) }
        var overflow = widest > textW
        if vertical && widestEvent > eventText { overflow = true }
        if overflow {
            textW = mn(mx(widest.rounded(.up), periodText), room == Double.infinity ? maxText : periodText)
            guard let again = measureTexts() else { return nil }
            measured = again
            // merfolk does not cut a word between characters, as Pele does: a column widens to its widest text.
            for k in 0..<periods.count where k < measured.count { textW = mx(textW, measured[k].width) }
            if !vertical { for k in periods.count..<max(measured.count, periods.count) { textW = mx(textW, measured[k].width) } }
            if vertical { for k in periods.count..<max(measured.count, periods.count) { eventText = mx(eventText, measured[k].width) } }
        }
        // Running down in a view of bounded width, each column narrows to its widest text (at least
        // 72), so short labels make a narrow timeline, measured again at the narrower widths.
        if room != Double.infinity {
            var longestPeriod = 0.0
            var longestEvent = 0.0
            for k in 0..<periods.count where k < measured.count { longestPeriod = mx(longestPeriod, measured[k].width) }
            for k in periods.count..<max(measured.count, periods.count) { longestEvent = mx(longestEvent, measured[k].width) }
            let narrowPeriod = mn(textW, mx(longestPeriod.rounded(.up), minFit))
            let narrowEvent = mn(eventText, mx(longestEvent.rounded(.up), minFit))
            if narrowPeriod < textW || narrowEvent < eventText {
                textW = narrowPeriod
                eventText = narrowEvent
                guard let again = measureTexts() else { return nil }
                measured = again
                for k in 0..<periods.count where k < measured.count { textW = mx(textW, measured[k].width) }
                for k in periods.count..<max(measured.count, periods.count) { eventText = mx(eventText, measured[k].width) }
            }
        }
        // A column that widened for a word after its last measurement: its texts are measured again at
        // the final width, so each breaks into the lines of the chip it is drawn in.
        let eventTextW = vertical ? eventText : textW
        if requestedTextW != textW || requestedEventW != eventTextW {
            guard let again = measureTexts() else { return nil }
            measured = again
        }
        let expected = periods.count + periods.reduce(0) { $0 + $1.events.count }
        if measured.count != expected || requested.count != expected { return nil }
        var periodMeasured: [TextMeasurement] = []
        var periodRequests: [TextRequest] = []
        var eventMeasured: [[TextMeasurement]] = []
        var eventRequests: [[TextRequest]] = []
        var at = periods.count
        for k in 0..<periods.count {
            periodMeasured.append(measured[k])
            periodRequests.append(requested[k])
        }
        for k in 0..<periods.count {
            var ms: [TextMeasurement] = []
            var rs: [TextRequest] = []
            for _ in periods[k].events {
                ms.append(measured[at])
                rs.append(requested[at])
                at += 1
            }
            eventMeasured.append(ms)
            eventRequests.append(rs)
        }

        let lineHeight = round(size * 1.5)
        let eventLine = round(small * 1.5)
        let colW = textW + 2.0 * padX
        let eventW = eventTextW + 2.0 * padX
        func chipHeight(_ m: TextMeasurement) -> Double { mx(m.height, lineHeight) + 2.0 * padY }
        func eventHeight(_ m: TextMeasurement) -> Double { mx(m.height, eventLine) + 2.0 * padY }

        // The palette slot of a period in a group, or -1 for the neutral colours.
        func slotOf(_ group: Group, _ period: Int) -> Int {
            if group.section >= 0 { return group.section % slots }
            if hasSections { return -1 }
            if multicolor { return period % slots }
            return 0
        }

        var hasEvents = false
        for p in periods where !p.events.isEmpty { hasEvents = true }
        var slotCount = 0
        for g in groups { slotCount += max(g.periods.count, 1) }
        let pitch = colW + gap
        let drawn = !periods.isEmpty
        let bodyW: Double
        if vertical {
            bodyW = colW + (hasEvents ? axisGap + spine * 2.0 + eventW : drawn ? axisGap + tail : 0.0)
        } else {
            bodyW = slotCount > 0 ? Double(slotCount) * pitch - gap + (drawn ? tail + arrowSize : 0.0) : 0.0
        }

        // Section headers and the title, measured once the columns are known.
        var sectionWidth = [Double](repeating: 0, count: groups.count)
        for g in 0..<groups.count {
            let span = max(groups[g].periods.count, 1)
            sectionWidth[g] = vertical ? bodyW : Double(span) * pitch - gap
        }
        var second: [TextRequest] = []
        var sectionAt = [Int](repeating: -1, count: groups.count)
        for g in 0..<groups.count {
            let s = groups[g].section
            if s < 0 { continue }
            sectionAt[g] = second.count
            second.append(request(model.sections[s].name, size, mx(sectionWidth[g] - 2.0 * padX, 1.0), weight))
        }
        var title: String?
        if let t = model.title {
            let d = display(t)
            if !d.isEmpty { title = d }
        }
        let titleAt = title != nil ? second.count : -1
        if let title { second.append(TextRequest(title, size: size, maxWidth: mx(bodyW, 320.0), weight: titleWeight)) }
        var secondMeasured: [TextMeasurement] = []
        if !second.isEmpty {
            laid.rounds += 1
            guard let m = measure(second), m.count == second.count else { return nil }
            secondMeasured = m
        }

        let titleH = titleAt >= 0 && secondMeasured[titleAt].height > 0.0 ? secondMeasured[titleAt].height + 16.0 : 0.0
        let titleW = titleAt >= 0 ? secondMeasured[titleAt].width : 0.0
        let width = mx(bodyW, titleW)
        let left = pad + (width - bodyW) / 2.0
        let top = pad + titleH

        func fill(_ k: Int) -> String { k < 0 ? Tokens.mainBkg : fillToken(k) }
        func stroke(_ k: Int) -> String { k < 0 ? Tokens.nodeBorder : Tokens.clusterBorder(k) }
        func eventFill(_ k: Int) -> String { k < 0 ? Tokens.mainBkg : eventFillToken(k) }
        func eventStroke(_ k: Int) -> String { k < 0 ? Tokens.nodeBorder : eventStrokeToken(k) }
        let line = Stroke(.token(Tokens.nodeBorder), lineWidth, [])
        let dashed = Stroke(.token(Tokens.nodeBorder), lineWidth, [5.0, 5.0])

        func header(_ g: Int, _ x: Double, _ y: Double, _ w: Double, _ h: Double) {
            let s = groups[g].section
            let k = s % slots
            let section = model.sections[s]
            let at = sectionAt[g]
            laid.items.append(
                Item(
                    elementId: section.elementId, kind: .cluster, box: Box(x, y, w, h), fill: fill(k), stroke: stroke(k),
                    text: Placed(request: second[at], measured: secondMeasured[at], cx: x + w / 2.0, cy: y + h / 2.0), parent: nil,
                    range: section.range, spoken: speakable(section.name), extra: []
                )
            )
        }

        func dot(_ x: Double, _ y: Double, _ k: Int) -> DrawOp {
            .ellipse(DrawOp.Ellipse(x, y, dotRadius, dotRadius, .token(stroke(k)), Stroke(.token(Tokens.background), 2.0, [])))
        }

        func sectionId(_ group: Group) -> String? { group.section >= 0 ? model.sections[group.section].elementId : nil }

        var height: Double
        if vertical {
            let axisX = left + colW + axisGap
            let spineX = axisX + spine
            let eventsX = spineX + spine
            var y = top
            for g in 0..<groups.count {
                let group = groups[g]
                if group.section >= 0 {
                    let h = chipHeight(secondMeasured[sectionAt[g]])
                    header(g, left, y, bodyW, h)
                    y += h + sectionGap + 4.0
                }
                for i in group.periods {
                    let k = slotOf(group, i)
                    let h = chipHeight(periodMeasured[i])
                    // A period and its first event share one centre line, so the line between them runs straight.
                    let first = eventMeasured[i].isEmpty ? h : eventHeight(eventMeasured[i][0])
                    let cy = y + mx(h, first) / 2.0
                    let pen = Pen()
                    pen.moveTo(left + colW, cy)
                    pen.lineTo(axisX, cy)
                    var ey = cy - first / 2.0
                    var last = cy
                    var cards: [Item] = []
                    for e in 0..<eventMeasured[i].count {
                        let eh = eventHeight(eventMeasured[i][e])
                        last = ey + eh / 2.0
                        pen.moveTo(spineX, last)
                        pen.lineTo(eventsX, last)
                        let event = periods[i].events[e]
                        cards.append(
                            Item(
                                elementId: event.elementId, kind: .node, box: Box(eventsX, ey, eventW, eh), fill: eventFill(k),
                                stroke: eventStroke(k),
                                text: Placed(request: eventRequests[i][e], measured: eventMeasured[i][e], cx: eventsX + eventW / 2.0, cy: ey + eh / 2.0),
                                parent: sectionId(group), range: event.range, spoken: speakable(event.text), extra: []
                            )
                        )
                        ey += eh + eventGap
                    }
                    if !cards.isEmpty {
                        pen.moveTo(axisX, cy)
                        pen.lineTo(spineX, cy)
                        pen.lineTo(spineX, last)
                    }
                    let p = periods[i]
                    laid.items.append(
                        Item(
                            elementId: p.elementId, kind: .node, box: Box(left, cy - h / 2.0, colW, h), fill: fill(k), stroke: stroke(k),
                            text: Placed(request: periodRequests[i], measured: periodMeasured[i], cx: left + colW / 2.0, cy: cy),
                            parent: sectionId(group), range: p.range, spoken: speakable(p.text),
                            extra: [.path(DrawOp.Path(pen.commands, nil, dashed)), dot(axisX, cy, k)]
                        )
                    )
                    laid.items.append(contentsOf: cards)
                    y = mx(cy + h / 2.0, ey - eventGap) + gap
                }
                if group.periods.isEmpty { y += gap - sectionGap - 4.0 }
            }
            if !groups.isEmpty { y -= gap }
            if drawn {
                let tip = y + tail + arrowSize
                let axis = Pen()
                axis.moveTo(axisX, top)
                axis.lineTo(axisX, tip - arrowSize + 1.0)
                laid.axis.append(.path(DrawOp.Path(axis.commands, nil, line)))
                laid.axis.append(arrow(axisX, tip, 0.0, 1.0))
                y = tip
            }
            height = y + pad
        } else {
            var headerH = 0.0
            for g in 0..<groups.count where sectionAt[g] >= 0 { headerH = mx(headerH, chipHeight(secondMeasured[sectionAt[g]])) }
            var chipH = 0.0
            for m in periodMeasured { chipH = mx(chipH, chipHeight(m)) }
            let periodsY = top + (hasSections ? headerH + sectionGap : 0.0)
            let axisY = periodsY + chipH + (chipH > 0.0 ? axisGap : 0.0)
            let eventsY = axisY + axisGap
            var bottom = drawn ? axisY + tail : top + headerH
            var slot = 0
            for g in 0..<groups.count {
                let group = groups[g]
                let span = max(group.periods.count, 1)
                let gx = left + Double(slot) * pitch
                if group.section >= 0 { header(g, gx, top, Double(span) * pitch - gap, headerH) }
                for kk in 0..<group.periods.count {
                    let i = group.periods[kk]
                    let k = slotOf(group, i)
                    let x = gx + Double(kk) * pitch
                    let cx = x + colW / 2.0
                    let pen = Pen()
                    pen.moveTo(cx, periodsY + chipH)
                    pen.lineTo(cx, eventMeasured[i].isEmpty ? axisY : eventsY)
                    var ey = eventsY
                    var cards: [Item] = []
                    for e in 0..<eventMeasured[i].count {
                        let eh = eventHeight(eventMeasured[i][e])
                        if ey > eventsY {
                            pen.moveTo(cx, ey - eventGap)
                            pen.lineTo(cx, ey)
                        }
                        let event = periods[i].events[e]
                        cards.append(
                            Item(
                                elementId: event.elementId, kind: .node, box: Box(x, ey, eventW, eh), fill: eventFill(k),
                                stroke: eventStroke(k),
                                text: Placed(request: eventRequests[i][e], measured: eventMeasured[i][e], cx: x + eventW / 2.0, cy: ey + eh / 2.0),
                                parent: sectionId(group), range: event.range, spoken: speakable(event.text), extra: []
                            )
                        )
                        ey += eh + eventGap
                    }
                    bottom = mx(bottom, ey - eventGap)
                    let p = periods[i]
                    laid.items.append(
                        Item(
                            elementId: p.elementId, kind: .node, box: Box(x, periodsY, colW, chipH), fill: fill(k), stroke: stroke(k),
                            text: Placed(request: periodRequests[i], measured: periodMeasured[i], cx: cx, cy: periodsY + chipH / 2.0),
                            parent: sectionId(group), range: p.range, spoken: speakable(p.text),
                            extra: [.path(DrawOp.Path(pen.commands, nil, dashed)), dot(cx, axisY, k)]
                        )
                    )
                    laid.items.append(contentsOf: cards)
                }
                slot += span
            }
            if drawn {
                let tip = left + bodyW
                let axis = Pen()
                axis.moveTo(left, axisY)
                axis.lineTo(tip - arrowSize + 1.0, axisY)
                laid.axis.append(.path(DrawOp.Path(axis.commands, nil, line)))
                laid.axis.append(arrow(tip, axisY, 1.0, 0.0))
            }
            height = bottom + pad
        }
        laid.width = (width + 2.0 * pad).rounded(.up)
        laid.height = mx(height, pad * 2.0).rounded(.up)
        if titleAt >= 0 {
            laid.title = Placed(request: second[titleAt], measured: secondMeasured[titleAt], cx: laid.width / 2.0, cy: pad + secondMeasured[titleAt].height / 2.0)
        }
        return laid
    }

    /// Pele's `arrow_point` marker: its tip at (`x`, `y`), pointing along (`dx`, `dy`).
    private static func arrow(_ x: Double, _ y: Double, _ dx: Double, _ dy: Double) -> DrawOp {
        let nx = -dy
        let bx = x - dx * arrowSize
        let by = y - dy * arrowSize
        let half = arrowSize * 0.42
        let pen = Pen()
        pen.moveTo(x, y)
        pen.lineTo(bx + nx * half, by + dx * half)
        pen.lineTo(bx - nx * half, by - dx * half)
        pen.close()
        return .path(DrawOp.Path(pen.commands, .token(Tokens.nodeBorder), nil))
    }

    private static func build(_ model: TimelineModel, _ laid: Laid, _ theme: Theme, _ report: AdaptationReport, _ control: Control) -> Scene {
        var ops: [DrawOp] = []
        if let title = laid.title {
            ops.append(.text(SceneText.centered(title.request, title.measured, centerX: title.cx, centerY: title.cy, color: .token(Tokens.titleColor))))
        }
        let text = ColorRef.token(Tokens.nodeBorder)
        // Reading order: as drawn (each section, then its periods, each followed by its events). The
        // axis is drawn first, in the first item's group, so every top-level op is an element's.
        // Each box casts the shared 4,4 `shadowColor` shadow, as Mermaid's neo look draws its drop shadow.
        let shadow = ColorRef.token(Tokens.shadowColor)
        let sx = theme.geometry.shadowOffsetX
        let sy = theme.geometry.shadowOffsetY
        // parity: generated element ids (section:<n>, period:<n>, event:<n>.<m>), ASCII.
        var order: [String: Int] = [:] // lookup only, never iterated
        // parity: generated element ids (section:<n>, period:<n>, event:<n>.<m>), ASCII.
        var byId: [String: Int] = [:] // lookup only, never iterated
        for k in 0..<laid.items.count {
            let item = laid.items[k]
            order[item.elementId] = k
            byId[item.elementId] = k
            var group: [DrawOp] = k == 0 ? laid.axis : []
            group.append(contentsOf: item.extra)
            group.append(.rect(DrawOp.Rect(item.box.x + sx, item.box.y + sy, item.box.width, item.box.height, 0.0, shadow, nil)))
            let s = Stroke(.token(item.stroke), lineWidth, [])
            group.append(.rect(DrawOp.Rect(item.box.x, item.box.y, item.box.width, item.box.height, 0.0, .token(item.fill), s)))
            group.append(.text(SceneText.centered(item.text.request, item.text.measured, centerX: item.text.cx, centerY: item.text.cy, color: text)))
            ops.append(.group(DrawOp.Group(item.elementId, group)))
        }
        // A section's extent: its header and everything in it (its hit shape is the header alone).
        // parity: generated element ids (section:<n>, period:<n>, event:<n>.<m>), ASCII.
        var extent: [String: Box] = [:] // lookup only, never iterated
        for item in laid.items {
            let key: String
            if item.kind == .cluster {
                key = item.elementId
            } else if let p = item.parent {
                key = p
            } else {
                continue
            }
            let b = item.box
            if let e = extent[key] {
                let x0 = mn(e.x, b.x)
                let y0 = mn(e.y, b.y)
                extent[key] = Box(x0, y0, mx(e.x + e.width, b.x + b.width) - x0, mx(e.y + e.height, b.y + b.height) - y0)
            } else {
                extent[key] = b
            }
        }
        // The element table: the periods, each followed by its events, then the sections.
        var elements: [SceneElement] = []
        for id in TimelineFamily.elementIds(model) {
            guard let k = byId[id] else { continue }
            let item = laid.items[k]
            let bounds = item.kind == .cluster ? extent[item.elementId] ?? item.box : item.box
            elements.append(
                SceneElement(
                    item.elementId, item.kind, bounds, .roundedRect(HitShape.RoundedRect(item.box, 0.0)), nil, item.spoken,
                    order[item.elementId] ?? 0, item.parent, item.range
                )
            )
        }
        let source = theme.sources.variables(model.themeVariables).map { ThemeOverride($0.name, $0.value, range: $0.range) }
        let label = model.accTitle ?? model.title.map { speakable($0) } ?? model.frontmatterTitle
        return Scene(
            laid.width, laid.height, palette(theme, false, source, control), palette(theme, true, source, control), ops, elements, report,
            accessibilityTitle: label, accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    private static func speakable(_ s: String) -> String { LabelText.oneLine(display(s)) }

    private static func mn(_ a: Double, _ b: Double) -> Double { a < b ? a : b }

    private static func mx(_ a: Double, _ b: Double) -> Double { a > b ? a : b }
}
