// The user journey's layout and scene: internal. Port changes line by line to JourneyScene.kt.
// Arithmetic only (tools/check-float-ops.sh).
//
// As authored, the geometry is Mermaid 12.2.0's journey renderer (diagrams/user-journey/
// journeyRenderer.ts and svgDraw.js, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md) with its default `journey` settings: the actor legend at the left (names
// wrapped at 360 as its drawActorLegend wraps them, the left margin grown for a name wider than 75),
// each task a 150 × 50 box every 200 from the left margin at y 110, each run of tasks of one section
// under one section box at y 50, a dashed line down each task to 450 with a face on it at
// 300 + (5 − score) × 30, the people as dots along the box's top edge, the title at the left margin
// (baseline 25), the timeline arrow at y 200; everything 25 lower, as Mermaid's viewBox starts at −25.
// Colours are the redux themes' as Mermaid's styles apply them: `fillType<n>` for the boxes (n the run
// of sections, mod 7), `textColor` for texts, lines and the arrow; the actor colours, the face's
// cream and greys, and the box outlines are Mermaid's literal ones in both schemes.
//
// Adaptive, for a bounded width the authored layout does not fit at readable size: the tasks stacked
// as cards down the width (after obsidianmd/pele@3a2f075's verticalJourney, src/diagrams/journey/
// render.ts, MIT, Copyright (c) 2026 kepano), each with its face and score at the right and its people
// listed under it, a section's run under a section bar (Adaptations.stackTasks).
//
// Faces: d3's arc for the mouth is an annular half ring; its half circles are drawn as two cubic
// Bézier quarter arcs each with the fixed constant 0.5522847498307936 (4/3 × (√2 − 1)), the same in
// both languages, where Mermaid's path has SVG arcs.

enum JourneyScene {
    // Mermaid 12.2.0's `journey` defaults.
    private static let leftMargin = 150.0
    private static let taskWidth = 150.0
    private static let taskHeight = 50.0
    private static let taskMargin = 50.0
    private static let marginX = 50.0
    private static let marginY = 10.0
    private static let maxLabelWidth = 360.0
    private static let sectionFills = 7

    /// Mermaid's viewBox starts 25 above its y 0: the scene's y is Mermaid's plus this.
    private static let top = 25.0

    /// `titleFontSize` 4ex, about two body sizes.
    private static let titleSize = 28.0
    private static let faceRadius = 15.0
    private static let kappa = 0.5522847498307936

    /// The size guess's average advance, in ems: a legend name's, and the bold title's.
    private static let nameAdvance = 0.55
    private static let titleAdvance = 0.6

    // The vertical (stacked) layout.
    private static let pad = 8.0
    private static let cardPadX = 10.0
    private static let cardPadY = 8.0
    private static let faceColumn = 44.0
    private static let cardGap = 16.0
    private static let small = 12.0
    private static let stackTitleSize = 20.0

    /// The theme tokens a journey scene adds to the palettes.
    static let textColor = "textColor"

    static func fillType(_ n: Int) -> String { "fillType" + String(n) }

    private static let actorColours = [
        Rgba(0x8f, 0xbc, 0x8f, 0xff), Rgba(0x7c, 0xfc, 0x00, 0xff), Rgba(0x00, 0xff, 0xff, 0xff),
        Rgba(0x20, 0xb2, 0xaa, 0xff), Rgba(0xb0, 0xe0, 0xe6, 0xff), Rgba(0xff, 0xff, 0xe0, 0xff),
    ]
    private static let grey = ColorRef.literal(Rgba(0x66, 0x66, 0x66, 0xff))
    private static let faceFill = ColorRef.literal(Rgba(0xff, 0xf8, 0xdc, 0xff))
    private static let faceStroke = ColorRef.literal(Rgba(0x99, 0x99, 0x99, 0xff))
    private static let black = ColorRef.literal(Rgba(0x00, 0x00, 0x00, 0xff))

    private static func actorColour(_ a: Int) -> ColorRef { .literal(actorColours[a % actorColours.count]) }

    /// `theme`'s palette for `dark` with the journey tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        entries.append(PaletteEntry(textColor, resolved.color(textColor) ?? Rgba(0, 0, 0, 0xff)))
        for n in 0..<sectionFills { entries.append(PaletteEntry(fillType(n), resolved.color(fillType(n)) ?? Rgba(0xcc, 0xcc, 0xcc, 0xff))) }
        return Palette(entries)
    }

    private struct MeasurerFailed: Error {}

    /// Measures one request at a time, or a batch, with `measurer`; throws `MeasurerFailed` when it fails.
    private struct Measure {
        let measurer: any TextMeasurer
        let control: Control

        func all(_ requests: [TextRequest]) throws -> [TextMeasurement] {
            _ = control.charge(requests.count)
            guard let m = Planner.measureOnce(measurer, requests) else { throw MeasurerFailed() }
            return m
        }

        func one(_ request: TextRequest) throws -> TextMeasurement {
            guard let m = try all([request]).first else { throw MeasurerFailed() }
            return m
        }
    }

    static func scene(
        _ model: JourneyModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> SceneResult {
        var fallback = false
        var built: Scene?
        do {
            built = try build(model, Measure(measurer: measurer, control: control), theme, control, viewport, policy, false)
        } catch {
            fallback = true
            built = nil
        }
        if fallback && control.stopReason == nil {
            do {
                built = try build(model, Measure(measurer: TestTextMeasurer(), control: control), theme, control, viewport, policy, true)
            } catch {
                return SceneResult(nil, [Merfolk.tooLargeToLayOutDiagnostic()])
            }
        }
        guard control.stopReason == nil, let scene = built else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    private static func build(
        _ model: JourneyModel, _ measure: Measure, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy,
        _ fallback: Bool
    ) throws -> Scene? {
        let fontSize = theme.metrics.fontSize
        let budget = viewport.budget(fontSize)
        let adaptive = policy == .adaptive && budget != Double.infinity
        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        // The authored layout first; stacked when it is wider than the width allows at readable size.
        guard let authored = try authored(model, measure, fontSize, control) else { return nil }
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        if adaptive && authored.width > budget {
            guard let stacked = try stacked(model, measure, fontSize, viewport.widthClass.floor, control) else { return nil }
            let fitScale = stacked.width > viewport.widthClass.floor ? viewport.widthClass.floor / stacked.width : 1.0
            let report = AdaptationReport(
                [Adaptations.stackTasks], fallback, policy, widthClass, nil, nil, 0, stacked.width <= budget, fontSize * fitScale, 1, 2, .none
            )
            return Scene(
                stacked.width, stacked.height, light, dark, stacked.ops, stacked.elements, report, accessibilityTitle: accTitle(model),
                accessibilityDescription: model.accDescr, sourceTheme: source
            )
        }
        let fits = !viewport.widthClass.isBounded || authored.width <= budget
        let fitScale = viewport.widthClass.isBounded && authored.width > viewport.widthClass.floor ? viewport.widthClass.floor / authored.width : 1.0
        let report = AdaptationReport([], fallback, policy, widthClass, nil, nil, 0, fits, fontSize * fitScale, 1, 1, .none)
        return Scene(
            authored.width, authored.height, light, dark, authored.ops, authored.elements, report, accessibilityTitle: accTitle(model),
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    private static func accTitle(_ model: JourneyModel) -> String? { model.accTitle ?? model.drawnTitle }

    /// The title as SVG text shows it: each run of spaces, tabs and line breaks one space, none at
    /// either end; nil when nothing is left. The model keeps the source's text.
    private static func shownTitle(_ model: JourneyModel) -> String? {
        guard let title = model.drawnTitle else { return nil }
        var b: [UInt16] = []
        b.reserveCapacity(title.utf16.count)
        var space = false
        for c in title.utf16 {
            if c == 0x20 || c == 0x09 || c == 0x0A || c == 0x0D {
                space = !b.isEmpty
                continue
            }
            if space { b.append(0x20) }
            space = false
            b.append(c)
        }
        return b.isEmpty ? nil : String(decoding: b, as: UTF16.self)
    }

    private struct Built {
        let width: Double
        let height: Double
        let ops: [DrawOp]
        let elements: [SceneElement]
    }

    /// One run of consecutive tasks of one section, as Mermaid draws a section box over them. The tasks
    /// are read after their section but have no `parent`: they hang below it, not inside it.
    private struct Run {
        let first: Int
        let count: Int
        let section: String
        let number: Int
    }

    private static func same(_ a: String, _ b: String) -> Bool { a.utf16.elementsEqual(b.utf16) }

    /// Mermaid's runs: a new one wherever a task's section differs from the one before's (the first compared with "").
    private static func runs(_ model: JourneyModel) -> [Run] {
        var out: [Run] = []
        var last = ""
        var number = 0
        var i = 0
        let tasks = model.tasks
        while i < tasks.count {
            var end = i + 1
            while end < tasks.count && same(tasks[end].section, tasks[i].section) { end += 1 }
            if !same(tasks[i].section, last) {
                out.append(Run(first: i, count: end - i, section: tasks[i].section, number: number))
                number += 1
                last = tasks[i].section
            } else {
                // Tasks before the first section: no box, drawn with the first fill.
                out.append(Run(first: i, count: end - i, section: "", number: -1))
            }
            i = end
        }
        return out
    }

    /// The text drawn for `s`: Mermaid's legend replaces `<br>` with a space.
    private static func legendText(_ s: String) -> String { LabelText.oneLine(MermaidLexing.breakLines(s)) }

    /// drawActorLegend's lines for `person`: whole when it fits 360, else wrapped at spaces, long words cut with `-`.
    private static func legendLines(_ person: String, _ measure: Measure, _ size: Double) throws -> [String] {
        if try measure.one(TextRequest(person, size: size)).width <= maxLabelWidth { return [person] }
        var lines: [String] = []
        var current: [UInt16] = []
        // parity: splits an array of UTF-16 units, not a String.
        for word in Array(person.utf16).split(separator: ch(" "), omittingEmptySubsequences: false).map({ Array($0) }) {
            let test = current.isEmpty ? word : current + [ch(" ")] + word
            if try measure.one(TextRequest(utf16String(test), size: size)).width > maxLabelWidth {
                if !current.isEmpty { lines.append(utf16String(current)) }
                current = word
                if try measure.one(TextRequest(utf16String(word), size: size)).width > maxLabelWidth {
                    current = try breakWord(word, measure, size, &lines)
                }
            } else {
                current = test
            }
        }
        if !current.isEmpty { lines.append(utf16String(current)) }
        return lines
    }

    /// drawActorLegend's cut of a `word` wider than 360, a character (scalar) at a time: a line ends
    /// before the character that makes it, with `-` after it, wider than 360, and the next starts with
    /// that character. Adds the full lines to `lines` and returns the last, unfinished one.
    ///
    /// Mermaid measures each longer prefix in turn, which is quadratic in a line of zero-width marks;
    /// here each line's end is found by doubling the prefix until it is too wide, then halving the
    /// step, so a line of n characters takes about 2 log2 n measurements. The same lines, since a
    /// longer prefix is never narrower.
    private static func breakWord(_ word: [UInt16], _ measure: Measure, _ size: Double, _ lines: inout [String]) throws -> [UInt16] {
        // The UTF-16 offset where each character starts, and the end.
        var bounds: [Int] = []
        bounds.reserveCapacity(word.count + 1)
        var k = 0
        while k < word.count {
            bounds.append(k)
            k += UTF16.isLeadSurrogate(word[k]) && k + 1 < word.count && UTF16.isTrailSurrogate(word[k + 1]) ? 2 : 1
        }
        let n = bounds.count
        bounds.append(word.count)
        // Whether characters [start, end] with `-` after them are wider than 360.
        func over(_ start: Int, _ end: Int) throws -> Bool {
            try measure.one(TextRequest(utf16String(Array(word[bounds[start]..<bounds[end + 1]]) + [ch("-")]), size: size)).width > maxLabelWidth
        }
        var start = 0
        // Mermaid tries the first character on its own; after a cut, the line already holds one.
        var from = 0
        while true {
            // The first end at or after `from` that is too wide, or n for none.
            var cut = n
            var fits = from - 1
            var step = 1
            var end = from
            while end < n {
                if try over(start, end) {
                    cut = end
                    break
                }
                fits = end
                end = end + step < n ? end + step : end < n - 1 ? n - 1 : n
                step *= 2
            }
            while cut - fits > 1 {
                let mid = fits + (cut - fits) / 2
                if try over(start, mid) { cut = mid } else { fits = mid }
            }
            if cut == n { break }
            lines.append(utf16String(Array(word[bounds[start]..<bounds[cut]]) + [ch("-")]))
            start = cut
            from = cut + 1
        }
        return Array(word[bounds[start]..<bounds[n]])
    }

    private static func authored(_ model: JourneyModel, _ measure: Measure, _ fontSize: Double, _ control: Control) throws -> Built? {
        var ops: [DrawOp] = []
        let text = ColorRef.token(textColor)
        let actors = model.actors
        let slots = actorSlots(actors)
        var nodeElements: [SceneElement] = []
        var actorBoxes: [Box] = []
        var clusterElements: [SceneElement] = []
        var right = 0.0
        var bottom = 0.0

        // The actor legend: a circle and the name (wrapped), each 20 lower; the left margin grows for a wide name.
        var maxWidth = 0.0
        var yPos = 60.0
        var legendGroups: [DrawOp] = []
        let order = legendOrder(actors)
        for a in order {
            if !control.charge(1) { return nil }
            let person = actors[a]
            let lines = try legendLines(person, measure, fontSize)
            var groupOps: [DrawOp] = []
            let cy = yPos + top
            groupOps.append(.ellipse(DrawOp.Ellipse(20.0, cy, 7.0, 7.0, actorColour(a), Stroke(black, 1.0, []))))
            let left = 13.0
            var boxTop = cy - 7.0
            var r = 27.0
            var b = cy + 7.0
            for k in lines.indices {
                let req = TextRequest(legendText(lines[k]), size: fontSize)
                let m = try measure.one(req)
                let baseline = yPos + 7.0 + Double(k) * 20.0 + top
                let firstBaseline = m.lines.first?.baseline ?? m.height
                let op = SceneText.placed(req, m, left: 50.0, top: baseline - firstBaseline, width: m.width, align: .left, color: text)
                groupOps.append(.text(op))
                if m.width > maxWidth && m.width > leftMargin - m.width { maxWidth = m.width }
                if op.box.x + op.box.width > r { r = op.box.x + op.box.width }
                if op.box.y < boxTop { boxTop = op.box.y }
                if op.box.y + op.box.height > b { b = op.box.y + op.box.height }
            }
            actorBoxes.append(Box(left, boxTop, r - left, b - boxTop))
            legendGroups.append(.group(DrawOp.Group("actor:" + person, groupOps)))
            if r > right { right = r }
            if b > bottom { bottom = b }
            yPos += Double(lines.count) * 20.0 > 20.0 ? Double(lines.count) * 20.0 : 20.0
        }
        ops.append(contentsOf: legendGroups)
        let margin = leftMargin + maxWidth

        // The tasks, with each run's section box before its first task.
        let tasks = model.tasks
        let runs = runs(model)
        let taskY = taskHeight * 2.0 + marginY
        let lineBottom = 300.0 + 5.0 * 30.0
        var taskRequests: [TextRequest] = []
        for t in tasks { taskRequests.append(TextRequest(MermaidLexing.jsTrim(t.name), size: fontSize, maxWidth: taskWidth)) }
        var sectionRequests: [TextRequest] = []
        for run in runs {
            if run.number < 0 { continue }
            let w = taskWidth * Double(run.count) + marginX * Double(run.count - 1)
            sectionRequests.append(TextRequest(run.section, size: fontSize, maxWidth: w))
        }
        let measured = try measure.all(taskRequests + sectionRequests)
        if measured.count != taskRequests.count + sectionRequests.count { throw MeasurerFailed() }
        var readingOrder = 0
        var sectionAt = tasks.count
        for run in runs {
            if !control.charge(run.count) { return nil }
            let num = run.number < 0 ? 0 : run.number % sectionFills
            let fill = ColorRef.token(fillType(num))
            if run.number >= 0 {
                let x = Double(run.first) * (taskMargin + taskWidth) + margin
                let w = taskWidth * Double(run.count) + marginX * Double(run.count - 1)
                let box = Box(x, 50.0 + top, w, taskHeight)
                let id = "section:" + String(run.number)
                let label = measured[sectionAt]
                let labelOp = middle(sectionRequests[sectionAt - tasks.count], label, box, text)
                sectionAt += 1
                ops.append(
                    .group(DrawOp.Group(id, [.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 3.0, fill, Stroke(grey, 1.0, []))), .text(labelOp)]))
                )
                clusterElements.append(
                    SceneElement(
                        id, .cluster, box, .roundedRect(HitShape.RoundedRect(box, 3.0)), nil, "Section: " + run.section, readingOrder, nil,
                        tasks[run.first].range
                    )
                )
                readingOrder += 1
                if box.x + box.width > right { right = box.x + box.width }
            }
            for i in run.first..<(run.first + run.count) {
                let t = tasks[i]
                let x = Double(i) * (taskMargin + taskWidth) + margin
                let center = x + taskWidth / 2.0
                var groupOps: [DrawOp] = []
                groupOps.append(
                    .path(DrawOp.Path([.moveTo(x: center, y: taskY + top), .lineTo(x: center, y: lineBottom + top)], nil, Stroke(text, 1.0, [4.0, 2.0])))
                )
                groupOps.append(contentsOf: face(center, faceY(t.score) + top, t.score, faceRadius, text))
                let box = Box(x, taskY + top, taskWidth, taskHeight)
                groupOps.append(.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 3.0, fill, Stroke(grey, 1.0, []))))
                var dotX = x + 14.0
                for p in t.people {
                    let a = slots[Array(p.utf16)] ?? 0
                    groupOps.append(.ellipse(DrawOp.Ellipse(dotX, box.y, 7.0, 7.0, actorColour(a), Stroke(black, 1.0, []))))
                    dotX += 10.0
                }
                groupOps.append(.text(middle(taskRequests[i], measured[i], box, text)))
                ops.append(.group(DrawOp.Group(t.elementId, groupOps)))
                var b = lineBottom + top
                if !t.score.isNaN {
                    let fy = faceY(t.score) + top + faceRadius + 1.0
                    if fy > b { b = fy }
                }
                let boundsTop = box.y - 8.0
                let bounds = Box(x, boundsTop, taskWidth, b - boundsTop)
                nodeElements.append(
                    SceneElement(t.elementId, .node, bounds, .roundedRect(HitShape.RoundedRect(box, 3.0)), nil, spoken(t), readingOrder, nil, t.range)
                )
                readingOrder += 1
                if b > bottom { bottom = b }
                if x + taskWidth > right { right = x + taskWidth }
            }
        }
        // The legend is read after the tasks, in its own order.
        var actorElements: [SceneElement] = []
        let ranges = actorRanges(model)
        for slot in order.indices {
            let a = order[slot]
            let box = actorBoxes[slot]
            actorElements.append(
                SceneElement(
                    "actor:" + actors[a], .node, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, "Actor: " + actors[a], readingOrder, nil,
                    ranges[Array(actors[a].utf16)] ?? firstRange(model)
                )
            )
            readingOrder += 1
        }

        // The title at the left margin, baseline 25.
        if let title = shownTitle(model) {
            let req = TextRequest(title, size: titleSize, maxWidth: Double.infinity, weight: 700)
            let m = try measure.one(req)
            let firstBaseline = m.lines.first?.baseline ?? m.height
            let op = SceneText.placed(req, m, left: margin, top: 25.0 + top - firstBaseline, width: m.width, align: .left, color: text)
            ops.append(.text(op))
            if op.box.x + op.box.width > right { right = op.box.x + op.box.width }
        }

        // The timeline: a 4-wide line at y 200 with Mermaid's arrowhead marker (M0,0 V4 L6,2 Z, its
        // reference point 5, 2) drawn at the stroke's width.
        let n = tasks.count
        let stopX = n > 0 ? Double(n - 1) * (taskMargin + taskWidth) + margin + marginX + taskMargin : margin
        let mermaidWidth = margin + stopX + 2.0 * marginX
        let x1 = margin
        let x2 = mermaidWidth - margin - 4.0
        let y = taskHeight * 4.0 + top
        ops.append(.path(DrawOp.Path([.moveTo(x: x1, y: y), .lineTo(x: x2, y: y)], nil, Stroke(text, 4.0, []))))
        ops.append(
            .path(
                DrawOp.Path(
                    [.moveTo(x: x2 - 20.0, y: y - 8.0), .lineTo(x: x2 - 20.0, y: y + 8.0), .lineTo(x: x2 + 4.0, y: y), .close], text, nil
                )
            )
        )
        if x2 + 4.0 > right { right = x2 + 4.0 }
        if lineBottom + top > bottom { bottom = lineBottom + top }

        var elements: [SceneElement] = []
        elements.append(contentsOf: nodeElements)
        elements.append(contentsOf: actorElements)
        elements.append(contentsOf: clusterElements)
        return Built(width: right + marginY, height: bottom + marginY, ops: ops, elements: elements)
    }

    /// Each person's range: the first task that names them. One pass, so thousands of actors cost no more than their names.
    private static func actorRanges(_ model: JourneyModel) -> [[UInt16]: SourceRange] {
        var out: [[UInt16]: SourceRange] = [:] // lookup only, never iterated
        for t in model.tasks {
            for p in t.people {
                let key = Array(p.utf16)
                if out[key] == nil { out[key] = t.range }
            }
        }
        return out
    }

    /// The first task's range (an actor's when no task names it, which cannot happen).
    private static func firstRange(_ model: JourneyModel) -> SourceRange {
        model.tasks.first?.range ?? SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
    }

    /// The legend's order, as indices into the sorted `actors`: Mermaid colours the names in sorted order
    /// but draws the legend in `Object.keys` order of an object keyed by them, where names that are
    /// array indices (digits without a leading zero, below 2³² − 1) come first, by value, then the
    /// others as inserted, sorted; `__proto__` is not among them (`inLegend`).
    private static func legendOrder(_ actors: [String]) -> [Int] {
        var indices: [Int] = []
        for k in actors.indices where arrayIndex(actors[k]) >= 0 { indices.append(k) }
        // parity: a total order: the index breaks ties.
        let byValue = indices.sorted { a, b in arrayIndex(actors[a]) != arrayIndex(actors[b]) ? arrayIndex(actors[a]) < arrayIndex(actors[b]) : a < b }
        var out: [Int] = []
        out.reserveCapacity(actors.count)
        for k in byValue { out.append(k) }
        for k in actors.indices where arrayIndex(actors[k]) < 0 && inLegend(actors[k]) { out.append(k) }
        return out
    }

    /// Whether the actor `name` has a row in the legend: all but `__proto__`. Mermaid's `actors[name] = {…}`
    /// on a plain object sets the object's prototype for that name rather than a key, so `Object.keys`
    /// leaves it out of the legend; its dots on the tasks keep its colour, from its place among the sorted names.
    static func inLegend(_ name: String) -> Bool { name != "__proto__" }

    /// `name`'s value when JavaScript holds it as an array index (`0`, `7`, `10`; not `07`, `-1` or 2³² − 1), else −1.
    private static func arrayIndex(_ name: String) -> Int64 {
        let units = Array(name.utf16)
        if units.isEmpty || units.count > 10 || (units.count > 1 && units[0] == 0x30) { return -1 }
        var v: Int64 = 0
        for c in units {
            if c < 0x30 || c > 0x39 { return -1 }
            v = v * 10 + Int64(c - 0x30)
        }
        return v < 4_294_967_295 ? v : -1
    }

    /// Each name's place in the sorted `actors` (distinct names): its colour slot.
    private static func actorSlots(_ actors: [String]) -> [[UInt16]: Int] {
        var out: [[UInt16]: Int] = [:] // lookup only, never iterated
        for k in actors.indices { out[Array(actors[k].utf16)] = k }
        return out
    }

    /// A face's centre: Mermaid's 300 + (5 − score) × 30, the score kept to 0 to 5 (where the line runs).
    private static func faceY(_ score: Double) -> Double {
        var s = score
        if s.isNaN { s = 3.0 }
        if s > 5.0 { s = 5.0 }
        if s < 0.0 { s = 0.0 }
        return 300.0 + (5.0 - s) * 30.0
    }

    /// `measured` centred across `box` and in it from top to bottom (or from its top when taller), as Mermaid's table cell places it.
    private static func middle(_ request: TextRequest, _ measured: TextMeasurement, _ box: Box, _ color: ColorRef) -> DrawOp.Text {
        var y = box.y + (box.height - measured.height) / 2.0
        if y < box.y { y = box.y }
        return SceneText.placed(
            request, measured, left: box.x + (box.width - measured.width) / 2.0, top: y, width: measured.width, align: .center, color: color
        )
    }

    /// How a task is read: its name, its score and its people.
    private static func spoken(_ t: JourneyTask) -> String {
        let score = t.score.isNaN ? "no score" : "score " + JsNumber.string(t.score)
        var people = ""
        for p in t.people {
            if p.isEmpty { continue }
            people += (people.isEmpty ? ", " : " and ") + p
        }
        return MermaidLexing.jsTrim(t.name) + ", " + score + people
    }

    /// Mermaid's face at (`cx`, `cy`) for `score`, with radius `r` (15 as authored): a cream circle, two
    /// eyes, and a smile (above 3), a frown (below 3) or a flat mouth. None for a score that is not a number.
    private static func face(_ cx: Double, _ cy: Double, _ score: Double, _ r: Double, _ text: ColorRef) -> [DrawOp] {
        if score.isNaN { return [] }
        let k = r / faceRadius
        var ops: [DrawOp] = []
        ops.append(.ellipse(DrawOp.Ellipse(cx, cy, r, r, faceFill, Stroke(faceStroke, 2.0 * k, []))))
        let eye = r / 3.0
        ops.append(.ellipse(DrawOp.Ellipse(cx - eye, cy - eye, 1.5 * k, 1.5 * k, grey, Stroke(grey, 2.0 * k, []))))
        ops.append(.ellipse(DrawOp.Ellipse(cx + eye, cy - eye, 1.5 * k, 1.5 * k, grey, Stroke(grey, 2.0 * k, []))))
        let outer = r / 2.0
        let inner = r / 2.2
        if score > 3.0 {
            ops.append(.path(DrawOp.Path(halfRing(cx, cy + 2.0 * k, outer, inner, true), text, Stroke(grey, k, []))))
        } else if score < 3.0 {
            ops.append(.path(DrawOp.Path(halfRing(cx, cy + 7.0 * k, outer, inner, false), text, Stroke(grey, k, []))))
        } else {
            ops.append(
                .path(DrawOp.Path([.moveTo(x: cx - 5.0 * k, y: cy + 7.0 * k), .lineTo(x: cx + 5.0 * k, y: cy + 7.0 * k)], nil, Stroke(grey, k, [])))
            )
        }
        return ops
    }

    /// d3's arc from π/2 to 3π/2 (`lower`, a smile: right, bottom, left) or from 3π/2 to 5π/2 (a frown:
    /// left, top, right) with radii `outer` and `inner`, about (`cx`, `cy`): the outer half circle,
    /// across to the inner one, back along it, closed. Each half circle is two quarter Béziers.
    private static func halfRing(_ cx: Double, _ cy: Double, _ outer: Double, _ inner: Double, _ lower: Bool) -> [PathCommand] {
        let s = lower ? 1.0 : -1.0
        let ko = kappa * outer
        let ki = kappa * inner
        var out: [PathCommand] = []
        if lower {
            out.append(.moveTo(x: cx + outer, y: cy))
            out.append(.cubicTo(x1: cx + outer, y1: cy + s * ko, x2: cx + ko, y2: cy + s * outer, x: cx, y: cy + s * outer))
            out.append(.cubicTo(x1: cx - ko, y1: cy + s * outer, x2: cx - outer, y2: cy + s * ko, x: cx - outer, y: cy))
            out.append(.lineTo(x: cx - inner, y: cy))
            out.append(.cubicTo(x1: cx - inner, y1: cy + s * ki, x2: cx - ki, y2: cy + s * inner, x: cx, y: cy + s * inner))
            out.append(.cubicTo(x1: cx + ki, y1: cy + s * inner, x2: cx + inner, y2: cy + s * ki, x: cx + inner, y: cy))
        } else {
            out.append(.moveTo(x: cx - outer, y: cy))
            out.append(.cubicTo(x1: cx - outer, y1: cy + s * ko, x2: cx - ko, y2: cy + s * outer, x: cx, y: cy + s * outer))
            out.append(.cubicTo(x1: cx + ko, y1: cy + s * outer, x2: cx + outer, y2: cy + s * ko, x: cx + outer, y: cy))
            out.append(.lineTo(x: cx + inner, y: cy))
            out.append(.cubicTo(x1: cx + inner, y1: cy + s * ki, x2: cx + ki, y2: cy + s * inner, x: cx, y: cy + s * inner))
            out.append(.cubicTo(x1: cx - ki, y1: cy + s * inner, x2: cx - inner, y2: cy + s * ki, x: cx - inner, y: cy))
        }
        out.append(.close)
        return out
    }

    /// The stacked layout for a narrow width: cards down the width class's `floor`.
    private static func stacked(_ model: JourneyModel, _ measure: Measure, _ fontSize: Double, _ floor: Double, _ control: Control) throws -> Built? {
        let text = ColorRef.token(textColor)
        let room = floor - 2.0 * pad > 140.0 ? floor - 2.0 * pad : 140.0
        var ops: [DrawOp] = []
        var nodeElements: [SceneElement] = []
        var clusterElements: [SceneElement] = []
        var readingOrder = 0
        let slots = actorSlots(model.actors)
        var y = pad
        if let title = shownTitle(model) {
            let req = TextRequest(title, size: stackTitleSize, maxWidth: room, weight: 700)
            let m = try measure.one(req)
            ops.append(.text(SceneText.placed(req, m, left: pad, top: y, width: m.width, align: .left, color: text)))
            y += m.height + 12.0
        }
        let tasks = model.tasks
        let runs = runs(model)
        var scoreReq: [TextRequest] = []
        for t in tasks { scoreReq.append(TextRequest(t.score.isNaN ? "–" : JsNumber.string(t.score), size: small)) }
        let scores = try measure.all(scoreReq)
        if scores.count != scoreReq.count { throw MeasurerFailed() }
        for run in runs {
            if !control.charge(run.count) { return nil }
            let num = run.number < 0 ? 0 : run.number % sectionFills
            let fill = ColorRef.token(fillType(num))
            if run.number >= 0 {
                let req = TextRequest(run.section, size: fontSize, maxWidth: room - 2.0 * cardPadX, weight: 700)
                let m = try measure.one(req)
                let box = Box(pad, y, room, m.height + 12.0)
                let id = "section:" + String(run.number)
                ops.append(
                    .group(
                        DrawOp.Group(
                            id, [.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 3.0, fill, Stroke(grey, 1.0, []))), .text(middle(req, m, box, text))]
                        )
                    )
                )
                clusterElements.append(
                    SceneElement(
                        id, .cluster, box, .roundedRect(HitShape.RoundedRect(box, 3.0)), nil, "Section: " + run.section, readingOrder, nil,
                        tasks[run.first].range
                    )
                )
                readingOrder += 1
                y += box.height + 8.0
            }
            for i in run.first..<(run.first + run.count) {
                let t = tasks[i]
                let labelReq = TextRequest(MermaidLexing.jsTrim(t.name), size: fontSize, maxWidth: room - 2.0 * cardPadX - faceColumn)
                let label = try measure.one(labelReq)
                var names: [TextRequest] = []
                for p in t.people where !p.isEmpty { names.append(TextRequest(p, size: small, maxWidth: room - 2.0 * cardPadX - 20.0)) }
                let people = try measure.all(names)
                if people.count != names.count { throw MeasurerFailed() }
                let score = scores[i]
                let faceBlock = 2.0 * faceRadius + 4.0 + score.height
                let textH = label.height > faceBlock ? label.height : faceBlock
                var rowsH = 0.0
                for m in people { rowsH += (m.height > 16.0 ? m.height : 16.0) + 4.0 }
                let h = 2.0 * cardPadY + textH + rowsH
                let box = Box(pad, y, room, h)
                var groupOps: [DrawOp] = []
                groupOps.append(.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 3.0, fill, Stroke(grey, 1.0, []))))
                groupOps.append(.text(SceneText.placed(labelReq, label, left: pad + cardPadX, top: y + cardPadY, width: label.width, align: .left, color: text)))
                let cx = pad + room - cardPadX - faceColumn / 2.0
                let cy = y + cardPadY + faceRadius
                groupOps.append(contentsOf: face(cx, cy, t.score, faceRadius, text))
                groupOps.append(
                    .text(
                        SceneText.placed(
                            scoreReq[i], score, left: cx - score.width / 2.0, top: cy + faceRadius + 4.0, width: score.width, align: .center, color: text
                        )
                    )
                )
                var py = y + cardPadY + textH + 4.0
                var k = 0
                for p in t.people {
                    if p.isEmpty { continue }
                    let m = people[k]
                    let ph = m.height > 16.0 ? m.height : 16.0
                    let a = slots[Array(p.utf16)] ?? 0
                    groupOps.append(.ellipse(DrawOp.Ellipse(pad + cardPadX + 7.0, py + ph / 2.0, 7.0, 7.0, actorColour(a), Stroke(black, 1.0, []))))
                    groupOps.append(
                        .text(
                            SceneText.placed(
                                names[k], m, left: pad + cardPadX + 20.0, top: py + (ph - m.height) / 2.0, width: m.width, align: .left, color: text
                            )
                        )
                    )
                    py += ph + 4.0
                    k += 1
                }
                ops.append(.group(DrawOp.Group(t.elementId, groupOps)))
                nodeElements.append(
                    SceneElement(t.elementId, .node, box, .roundedRect(HitShape.RoundedRect(box, 3.0)), nil, spoken(t), readingOrder, nil, t.range)
                )
                readingOrder += 1
                y += h
                if i + 1 < tasks.count {
                    // The timeline, from card to card.
                    ops.append(
                        .path(DrawOp.Path([.moveTo(x: pad + room / 2.0, y: y), .lineTo(x: pad + room / 2.0, y: y + cardGap)], nil, Stroke(text, 2.0, [])))
                    )
                    y += cardGap
                }
            }
        }
        var elements: [SceneElement] = []
        elements.append(contentsOf: nodeElements)
        elements.append(contentsOf: clusterElements)
        return Built(width: room + 2.0 * pad, height: y + pad, ops: ops, elements: elements)
    }

    /// `EstimatedSize.of` for `model`: Mermaid's grid across (the left margin, 200 a task) and its fixed
    /// height; the stacked cards for a bounded width the grid does not fit.
    static func estimate(_ model: JourneyModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let n = model.tasks.count
        // The left margin grows for a legend name wider than 75, and the title may reach past the
        // tasks: guessed at nameAdvance and titleAdvance ems a UTF-16 unit, a name at most 360.
        var maxName = 0.0
        for a in model.actors {
            if !inLegend(a) { continue }
            var w = Double(a.utf16.count) * 14.0 * nameAdvance
            if w > maxLabelWidth { w = maxLabelWidth }
            if w > maxName && w > leftMargin - w { maxName = w }
        }
        let margin = leftMargin + maxName
        var width = margin + (n > 0 ? Double(n) * (taskMargin + taskWidth) : taskWidth - marginX) + marginY
        let title = shownTitle(model)
        if let title {
            let reach = margin + Double(title.utf16.count) * titleSize * titleAdvance + marginY
            if reach > width { width = reach }
        }
        var legend = 0.0
        for a in model.actors where inLegend(a) { legend += 20.0 }
        let height = top + (legend + 60.0 > 465.0 ? legend + 60.0 : 465.0) + marginY
        let budget = viewport.budget(14.0)
        if policy == .adaptive && budget != Double.infinity && width > budget {
            var h = 2.0 * pad + (title != nil ? 36.0 : 0.0)
            var last = ""
            for t in model.tasks {
                if !same(t.section, last) {
                    h += 30.0
                    last = t.section
                }
                h += 2.0 * cardPadY + 2.0 * faceRadius + 20.0 + Double(t.people.count) * 20.0 + cardGap
            }
            return EstimatedSize(width: viewport.widthClass.floor, height: h)
        }
        return EstimatedSize(width: width, height: height)
    }
}
