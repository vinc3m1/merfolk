// The event modeling diagram's scene: internal. Port changes line by line to EventModelingScene.kt.
// Arithmetic and floor only (tools/check-float-ops.sh).
//
// The drawing is Mermaid 12.2.0's event modeling renderer (diagrams/eventmodeling/renderer.ts, with the
// sizes of db.ts's calculateTextProps and evolveFramePositioned; MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md) on EventModelingLayout's placement:
// - Lanes are rectangles with corners of 3, filled `emSwimlaneBackgroundOdd` and outlined 1 wide in
//   `emSwimlaneBackgroundStroke`, their label in bold with its baseline 30 in and 30 down (wrapped
//   before the first box, at 210).
// - A box is its text plus 20 each way, between 80 and 450 wide and 80 and 750 tall, plus 10 each side;
//   corners of 3, filled and outlined 1 wide in its kind's colours. Its text is centred in the box less
//   10 each side: the name in bold, wrapped at 430, and below a blank line the frame's data, its lines
//   as written in the monospaced font, the block on the left of the text; data lines past the box's
//   height are not drawn (Mermaid's foreignObject clips them).
// - A relation is a line 1 wide in `emRelationStroke` between EventModelingLayout's anchors, with a
//   filled `emArrowhead` arrowhead 10 long and 7 wide, its tip on the line's end.
// - The canvas is the lanes with `eventmodeling.padding` (30) around them.
// Colours are tokens named after Mermaid's theme variables, so `themeVariables` set them: light, the
// default theme's (the renderer's fallbacks); dark, Mermaid's dark theme's, on merfolk's background.
// Text is `textColor`.
//
// Adaptive, for a bounded width where Mermaid's layout is not readable: the timeline is turned to run
// down (Adaptations.flipDirection, by FlipPolicy's rule): EventModelingLayout.turned, each lane a
// column as wide as the width class allows (at least 80), its label at the top, the text wrapped at
// the box, the margins 8.

enum EventModelingScene {
    static let uiFill = "emUiFill"
    static let uiStroke = "emUiStroke"
    static let processorFill = "emProcessorFill"
    static let processorStroke = "emProcessorStroke"
    static let readModelFill = "emReadModelFill"
    static let readModelStroke = "emReadModelStroke"
    static let commandFill = "emCommandFill"
    static let commandStroke = "emCommandStroke"
    static let eventFill = "emEventFill"
    static let eventStroke = "emEventStroke"
    static let swimlaneFill = "emSwimlaneBackgroundOdd"
    static let swimlaneStroke = "emSwimlaneBackgroundStroke"
    static let arrowhead = "emArrowhead"
    static let relation = "emRelationStroke"
    static let textColor = "textColor"

    private static let tokens = [
        uiFill, uiStroke, processorFill, processorStroke, readModelFill, readModelStroke, commandFill, commandStroke,
        eventFill, eventStroke, swimlaneFill, swimlaneStroke, arrowhead, relation,
    ]

    /// The default theme's values (theme-default.js), which are also the renderer's fallbacks; the last two are `lineColor`'s.
    private static let light = [
        Rgba(0xff, 0xff, 0xff, 0xff), Rgba(0xdb, 0xda, 0xda, 0xff), Rgba(0xed, 0xb3, 0xf6, 0xff), Rgba(0xb8, 0x8c, 0xbf, 0xff),
        Rgba(0xd3, 0xf1, 0xa2, 0xff), Rgba(0xa3, 0xb7, 0x32, 0xff), Rgba(0xbc, 0xd6, 0xfe, 0xff), Rgba(0x67, 0x9a, 0xc3, 0xff),
        Rgba(0xff, 0xb7, 0x78, 0xff), Rgba(0xc1, 0x9a, 0x0f, 0xff), Rgba(0xfa, 0xfa, 0xfa, 0xff), Rgba(0xf0, 0xf0, 0xf0, 0xff),
    ]

    /// The dark theme's values (theme-dark.js), the fills to be lightened by 10 where `darkLighten` says;
    /// the lanes are its background lightened by 5 and 12, the arrows `lineColor`.
    private static let dark = [
        Rgba(0x2d, 0x2d, 0x2d, 0xff), Rgba(0x55, 0x55, 0x55, 0xff), Rgba(0x5a, 0x3d, 0x5c, 0xff), Rgba(0x8a, 0x6d, 0x8c, 0xff),
        Rgba(0x3d, 0x5a, 0x2d, 0xff), Rgba(0x6d, 0x8c, 0x5c, 0xff), Rgba(0x2d, 0x3d, 0x5a, 0xff), Rgba(0x5c, 0x6d, 0x8c, 0xff),
        Rgba(0x5a, 0x45, 0x2d, 0xff), Rgba(0x8c, 0x75, 0x5c, 0xff),
    ]
    private static let darkLighten = [false, false, true, false, true, false, true, false, true, false]
    private static let black = Rgba(0, 0, 0, 0xff)
    private static let darkBackground = Rgba(0x33, 0x33, 0x33, 0xff)

    private static let corner = 3.0
    private static let labelX = 30.0
    private static let labelBaseline = 30.0
    private static let labelWidth = EventModelingLayout.contentStartX - labelX - 10.0
    private static let arrowLength = 10.0
    private static let arrowHalfWidth = 3.5

    // The turned layout's own sizes.
    private static let turnedMargin = 8.0
    private static let turnedTextPadding = 6.0
    private static let turnedHeaderPadding = 8.0
    private static let turnedMinHeight = 40.0
    private static let minColumn = 80.0
    private static let maxColumn = EventModelingLayout.boxMaxWidth + 2.0 * EventModelingLayout.boxPadding + 2.0 * EventModelingLayout.turnedColumnPadding

    private static func lighten(_ c: Rgba, _ amount: Double) -> Rgba {
        ThemeColor.lighten(ThemeColor.rgba(Double(c.red), Double(c.green), Double(c.blue), Double(c.alpha) / 255.0), amount).toRgba()
    }

    /// The event modeling tokens, from `resolved`: a theme variable's colour where the source (or host)
    /// sets one; else, light, the default theme's values and `lineColor` for the arrows; dark, the dark
    /// theme's, its lanes lightened from `background`. `ResolvedColors.scenePalette` derives them again
    /// when a view resolves host colours.
    static func derived(_ resolved: ResolvedColors, _ isDark: Bool) -> [PaletteEntry] {
        let line = resolved.color(Tokens.lineColor) ?? black
        let background = resolved.color(Tokens.background) ?? darkBackground
        var out: [PaletteEntry] = []
        out.reserveCapacity(tokens.count)
        for k in tokens.indices {
            let set = resolved.color(tokens[k])
            let fallback: Rgba
            if k >= 12 {
                fallback = line
            } else if !isDark {
                fallback = light[k]
            } else if k == 10 {
                fallback = lighten(background, 5.0)
            } else if k == 11 {
                fallback = lighten(background, 12.0)
            } else if darkLighten[k] {
                fallback = lighten(dark[k], 10.0)
            } else {
                fallback = dark[k]
            }
            out.append(PaletteEntry(tokens[k], set ?? fallback))
        }
        return out
    }

    /// `theme`'s palette for `isDark` with the text colour and the event modeling tokens added, resolved with `source` overrides.
    private static func palette(_ theme: Theme, _ isDark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = isDark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(isDark, source, control)
        var entries: [PaletteEntry] = []
        entries.reserveCapacity(base.entries.count + tokens.count + 1)
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        entries.append(PaletteEntry(textColor, resolved.color(textColor) ?? black))
        entries.append(contentsOf: derived(resolved, isDark))
        return Palette(entries)
    }

    private static func fillToken(_ kind: Int) -> String {
        switch kind {
        case EventModelingLayout.ui: return uiFill
        case EventModelingLayout.processor: return processorFill
        case EventModelingLayout.readModel: return readModelFill
        case EventModelingLayout.command: return commandFill
        default: return eventFill
        }
    }

    private static func strokeToken(_ kind: Int) -> String {
        switch kind {
        case EventModelingLayout.ui: return uiStroke
        case EventModelingLayout.processor: return processorStroke
        case EventModelingLayout.readModel: return readModelStroke
        case EventModelingLayout.command: return commandStroke
        default: return eventStroke
        }
    }

    /// What a kind is read as.
    private static func kindWord(_ kind: Int) -> String {
        switch kind {
        case EventModelingLayout.ui: return "UI"
        case EventModelingLayout.processor: return "Processor"
        case EventModelingLayout.readModel: return "Read model"
        case EventModelingLayout.command: return "Command"
        default: return "Event"
        }
    }

    // MARK: The text a box shows

    /// The data a frame shows, or nil: the referenced data block's lines (the first block of that name),
    /// else its inline value's text, as Mermaid prefers the reference when the block exists.
    static func dataText(_ model: EventModelingModel, _ frame: EventModelingFrame) -> String? {
        if let ref = frame.dataReference {
            let r = Array(ref.utf16)
            for d in model.data where Array(d.name.utf16) == r { return nonEmpty(blockText(d.block)) }
        }
        guard let inline = frame.dataInline else { return nil }
        return nonEmpty(inlineText(inline))
    }

    private static func nonEmpty(_ s: String) -> String? { s.isEmpty ? nil : s }

    /// An inline value's text: what is between its delimiters (`{…}`, `"…"`, `'…'`), trimmed.
    static func inlineText(_ value: String) -> String {
        let u = Array(value.utf16)
        if u.count < 2 { return "" }
        return utf16String(MermaidLexing.jsTrim(Array(u[1..<(u.count - 1)])))
    }

    /// A block's text: its lines between the opening line and the closing `}`, without their common
    /// indentation (spaces and tabs) and without blank lines at either end.
    static func blockText(_ block: String) -> String {
        let u = Array(block.utf16)
        guard let open = u.firstIndex(of: ch("\n")) else { return "" }
        var close = -1
        var i = u.count - 2
        while i >= 0 {
            if u[i] == ch("\n") && u[i + 1] == ch("}") {
                close = i
                break
            }
            i -= 1
        }
        if close <= open { return "" }
        var lines: [[UInt16]] = [[]]
        for c in u[(open + 1)..<close] {
            if c == ch("\n") { lines.append([]) } else { lines[lines.count - 1].append(c) }
        }
        var first = 0
        while first < lines.count && isBlank(lines[first]) { first += 1 }
        var last = lines.count - 1
        while last >= first && isBlank(lines[last]) { last -= 1 }
        if first > last { return "" }
        var indent = Int.max
        for k in first...last {
            let line = lines[k]
            if isBlank(line) { continue }
            var j = 0
            while j < line.count && (line[j] == ch(" ") || line[j] == ch("\t")) { j += 1 }
            if j < indent { indent = j }
        }
        var b: [UInt16] = []
        for k in first...last {
            if k > first { b.append(ch("\n")) }
            let line = lines[k]
            if line.count >= indent { b.append(contentsOf: line[indent...]) }
        }
        return utf16String(b)
    }

    private static func isBlank(_ s: [UInt16]) -> Bool {
        for c in s where c != ch(" ") && c != ch("\t") { return false }
        return true
    }

    // MARK: Scene

    private struct MeasurerFailed: Error {}

    /// One layout's measured texts: per lane its label, per frame its name and its data (-1 for none).
    private struct Texts {
        let requests: [TextRequest]
        let measured: [TextMeasurement]
        let label: [Int]
        let name: [Int]
        let data: [Int]
    }

    /// A laid-out diagram: its texts, placement, box text inset and margin, and whether it is turned.
    private struct Drawn {
        let texts: Texts
        let placement: EventModelingLayout.Placement
        let inset: Double
        let margin: Double
        let turned: Bool
        let gap: Double
    }

    static func scene(
        _ model: EventModelingModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy, _ prior: AdaptationDecision?
    ) -> SceneResult {
        var scene: Scene?
        do {
            scene = try build(model, measurer, false, theme, control, viewport, policy, prior)
        } catch {
            do {
                scene = try build(model, TestTextMeasurer(), true, theme, control, viewport, policy, prior)
            } catch {
                return SceneResult(nil, [Merfolk.tooLargeToLayOutDiagnostic()])
            }
        }
        guard control.stopReason == nil, let scene else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    /// The text requests for `model` wrapped at `textWidth` (lane labels at `labelWidth`), measured. A
    /// text wider than its width all the same (a word longer than it) is measured again with its words
    /// broken as Mermaid's wrapLabel breaks them, a font size narrower: a broken word ends past the wrap
    /// width by up to a character and a hyphen, and so stays within the width.
    private static func measure(
        _ model: EventModelingModel, _ s: EventModelingLayout.Structure, _ measurer: any TextMeasurer, _ fontSize: Double, _ labelWidth: Double,
        _ textWidth: Double
    ) throws -> Texts {
        var requests: [TextRequest] = []
        requests.reserveCapacity(s.lanes + model.frames.count * 2)
        var label = [Int](repeating: 0, count: s.lanes)
        for k in 0..<s.lanes {
            label[k] = requests.count
            requests.append(TextRequest(s.laneLabel[k], size: fontSize, maxWidth: labelWidth, weight: 700))
        }
        var name = [Int](repeating: 0, count: model.frames.count)
        var data = [Int](repeating: 0, count: model.frames.count)
        for i in model.frames.indices {
            let f = model.frames[i]
            name[i] = requests.count
            requests.append(TextRequest(EventModelingLayout.displayName(f.identifier), size: fontSize, maxWidth: textWidth, weight: 700))
            guard let d = dataText(model, f) else {
                data[i] = -1
                continue
            }
            let cut = LabelLength.cut(d)
            data[i] = requests.count
            requests.append(TextRequest(cut, size: fontSize, maxWidth: textWidth, weight: 400, spans: monospace(cut)))
        }
        guard var measured = Planner.measureOnce(measurer, requests), measured.count == requests.count else { throw MeasurerFailed() }
        var again: [Int] = []
        for k in requests.indices where measured[k].width > requests[k].maxWidth { again.append(k) }
        if !again.isEmpty {
            var broken: [TextRequest] = []
            broken.reserveCapacity(again.count)
            for k in again {
                let r = requests[k]
                broken.append(TextRequest(r.text, size: r.size, maxWidth: r.maxWidth - fontSize, weight: r.weight, spans: r.spans, breakWords: true))
            }
            guard let remeasured = Planner.measureOnce(measurer, broken), remeasured.count == broken.count else { throw MeasurerFailed() }
            for j in again.indices {
                requests[again[j]] = broken[j]
                measured[again[j]] = remeasured[j]
            }
        }
        return Texts(requests: requests, measured: measured, label: label, name: name, data: data)
    }

    /// One span of the monospaced font over `text`.
    private static func monospace(_ text: String) -> [TextSpan] { [TextSpan(0, text.utf16.count, TextStyle(weight: 400, italic: false, role: .monospace))] }

    /// A frame's text block: its width and height (name, then a blank line and its data).
    private static func contentWidth(_ t: Texts, _ i: Int) -> Double {
        let nameWidth = t.measured[t.name[i]].width
        if t.data[i] < 0 { return nameWidth }
        let dataWidth = t.measured[t.data[i]].width
        return dataWidth > nameWidth ? dataWidth : nameWidth
    }

    private static func contentHeight(_ t: Texts, _ i: Int, _ gap: Double) -> Double {
        let nameHeight = t.measured[t.name[i]].height
        if t.data[i] < 0 { return nameHeight }
        return nameHeight + gap + t.measured[t.data[i]].height
    }

    private static func clamp(_ v: Double, _ lo: Double, _ hi: Double) -> Double { v < lo ? lo : (v > hi ? hi : v) }

    /// Mermaid's layout: boxes sized from their text as Mermaid sizes them.
    private static func authored(
        _ model: EventModelingModel, _ s: EventModelingLayout.Structure, _ measurer: any TextMeasurer, _ fontSize: Double
    ) throws -> Drawn {
        let t = try measure(model, s, measurer, fontSize, labelWidth, EventModelingLayout.textMaxWidth)
        let n = model.frames.count
        var w = [Double](repeating: 0.0, count: n)
        var h = [Double](repeating: 0.0, count: n)
        let pad = EventModelingLayout.boxTextPadding
        let box = EventModelingLayout.boxPadding
        for i in 0..<n {
            w[i] = clamp(contentWidth(t, i) + 2.0 * pad, EventModelingLayout.boxMinWidth, EventModelingLayout.boxMaxWidth) + 2.0 * box
            h[i] = clamp(contentHeight(t, i, fontSize) + 2.0 * pad, EventModelingLayout.boxMinHeight, EventModelingLayout.boxMaxHeight) + 2.0 * box
        }
        return Drawn(texts: t, placement: EventModelingLayout.authored(s, w, h), inset: box, margin: model.padding, turned: false, gap: fontSize)
    }

    /// The column width of the turned layout for `lanes` lanes at `floorWidth`: what the width allows, from 80 to Mermaid's widest box.
    private static func columnWidth(_ lanes: Int, _ floorWidth: Double) -> Double {
        let n = lanes < 1 ? 1 : lanes
        let room = floorWidth - 2.0 * turnedMargin - Double(n - 1) * EventModelingLayout.turnedGap
        return clamp((room / Double(n)).rounded(.down), minColumn, maxColumn)
    }

    /// merfolk's timeline running down, for `floorWidth`.
    private static func turned(
        _ model: EventModelingModel, _ s: EventModelingLayout.Structure, _ measurer: any TextMeasurer, _ fontSize: Double, _ floorWidth: Double
    ) throws -> Drawn {
        let column = columnWidth(s.lanes, floorWidth)
        let boxWidth = column - 2.0 * EventModelingLayout.turnedColumnPadding
        let t = try measure(model, s, measurer, fontSize, boxWidth, boxWidth - 2.0 * turnedTextPadding)
        var header = 0.0
        for k in 0..<s.lanes {
            let lh = t.measured[t.label[k]].height + 2.0 * turnedHeaderPadding
            if lh > header { header = lh }
        }
        let n = model.frames.count
        var h = [Double](repeating: 0.0, count: n)
        let maxHeight = EventModelingLayout.boxMaxHeight + 2.0 * EventModelingLayout.boxPadding
        for i in 0..<n { h[i] = clamp(contentHeight(t, i, fontSize) + 2.0 * turnedTextPadding, turnedMinHeight, maxHeight) }
        return Drawn(
            texts: t, placement: EventModelingLayout.turned(s, column, header, h), inset: turnedTextPadding, margin: turnedMargin, turned: true,
            gap: fontSize
        )
    }

    private static func build(
        _ model: EventModelingModel, _ measurer: any TextMeasurer, _ fallback: Bool, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy, _ prior: AdaptationDecision?
    ) throws -> Scene? {
        let fontSize = theme.metrics.fontSize
        let s = EventModelingLayout.structure(model)
        if !control.charge(model.frames.count * 2 + s.relations + s.lanes + 1) { return nil }
        let budget = viewport.budget(fontSize)
        let adaptive = policy == .adaptive && budget != Double.infinity
        let flip = FlipPolicy.of(canFlip: adaptive && EventModelingFamily.canFlip(model), budget: budget, streaming: viewport.streaming, prior: prior)
        var layouts = 1
        var d: Drawn
        if flip.holds {
            d = try turned(model, s, measurer, fontSize, viewport.widthClass.floor)
        } else {
            d = try authored(model, s, measurer, fontSize)
            if flip.tries(width(d)) {
                let other = try turned(model, s, measurer, fontSize, viewport.widthClass.floor)
                layouts += 1
                if flip.narrower(width(other), width(d)) { d = other }
            }
        }
        if !control.charge(0) { return nil }
        let p = d.placement
        let t = d.texts
        let ox = d.margin
        let oy = d.margin
        let text = ColorRef.token(textColor)

        // Lanes.
        var laneOps: [DrawOp] = []
        var laneElements: [SceneElement] = []
        var laneFrames = [Int](repeating: 0, count: s.lanes)
        var laneFirst = [Int](repeating: -1, count: s.lanes)
        for i in model.frames.indices {
            let k = s.laneOf[i]
            laneFrames[k] += 1
            if laneFirst[k] < 0 { laneFirst[k] = i }
        }
        let laneStroke = Stroke(.token(swimlaneStroke), 1.0, [])
        for k in 0..<s.lanes {
            let box = Box(ox + p.laneX[k], oy + p.laneY[k], p.laneWidth[k], p.laneHeight[k])
            let m = t.measured[t.label[k]]
            let label: DrawOp.Text
            if d.turned {
                label = SceneText.placed(
                    t.requests[t.label[k]], m, left: box.x + box.width / 2.0 - m.width / 2.0, top: box.y + turnedHeaderPadding, width: m.width,
                    align: .center, color: text
                )
            } else {
                label = SceneText.placed(
                    t.requests[t.label[k]], m, left: box.x + labelX, top: box.y + labelBaseline - firstBaseline(m), width: m.width, align: .left, color: text
                )
            }
            let id = laneId(s, k)
            laneOps.append(
                .group(
                    DrawOp.Group(id, [.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, corner, .token(swimlaneFill), laneStroke)), .text(label)])
                )
            )
            let count = laneFrames[k]
            let spoken = s.laneLabel[k] + " swimlane, " + String(count) + (count == 1 ? " frame" : " frames")
            // A lane is read where its first frame is written.
            laneElements.append(
                SceneElement(id, .cluster, box, .roundedRect(HitShape.RoundedRect(box, corner)), nil, spoken, 0, nil, model.frames[laneFirst[k]].range)
            )
        }

        // Boxes.
        var frameOps: [DrawOp] = []
        var frameElements: [SceneElement] = []
        for i in model.frames.indices {
            if !control.charge(1) { return nil }
            let f = model.frames[i]
            let kind = EventModelingLayout.kind(f.entityType)
            let box = Box(ox + p.x[i], oy + p.y[i], p.width[i], p.height[i])
            var ops: [DrawOp] = []
            ops.append(
                .rect(DrawOp.Rect(box.x, box.y, box.width, box.height, corner, .token(fillToken(kind)), Stroke(.token(strokeToken(kind)), 1.0, [])))
            )
            let areaTop = box.y + d.inset
            let areaBottom = box.y + box.height - d.inset
            let contentH = contentHeight(t, i, d.gap)
            let room = areaBottom - areaTop
            let top = contentH < room ? areaTop + (room - contentH) / 2.0 : areaTop
            let cx = box.x + box.width / 2.0
            let nameM = t.measured[t.name[i]]
            ops.append(
                .text(SceneText.placed(t.requests[t.name[i]], nameM, left: cx - nameM.width / 2.0, top: top, width: nameM.width, align: .center, color: text))
            )
            var data: String?
            if t.data[i] >= 0 {
                let dataM = t.measured[t.data[i]]
                let dataTop = top + nameM.height + d.gap
                if let kept = clipped(dataM, areaBottom - dataTop) {
                    let left = cx - contentWidth(t, i) / 2.0
                    ops.append(.text(SceneText.placed(t.requests[t.data[i]], kept, left: left, top: dataTop, width: kept.width, align: .left, color: text)))
                }
                data = t.requests[t.data[i]].text
            }
            frameOps.append(.group(DrawOp.Group(f.elementId, ops)))
            let spoken = CutText().add(kindWord(kind)).add(" ").add(EventModelingLayout.displayName(f.identifier))
                .add(f.reset ? ", reset frame " : ", frame ").add(f.name)
            if let data { spoken.add(", data: ").add(LabelText.oneLine(data)) }
            if !spoken.charge(control) { return nil }
            frameElements.append(
                SceneElement(
                    f.elementId, .node, box, .roundedRect(HitShape.RoundedRect(box, corner)), nil, spoken.text(), 0, laneId(s, s.laneOf[i]), f.range
                )
            )
        }

        // Relations.
        var relationOps: [DrawOp] = []
        var relationElements: [SceneElement] = []
        let lineStroke = Stroke(.token(relation), 1.0, [])
        for r in 0..<s.relations {
            if !control.charge(1) { return nil }
            let a = s.source[r]
            let b = s.target[r]
            let from = Point(ox + p.fromX[r], oy + p.fromY[r])
            let to = Point(ox + p.toX[r], oy + p.toY[r])
            var ops: [DrawOp] = []
            ops.append(.path(DrawOp.Path([.moveTo(x: from.x, y: from.y), .lineTo(x: to.x, y: to.y)], nil, lineStroke)))
            var points = [from, to]
            let dx = to.x - from.x
            let dy = to.y - from.y
            if dx != 0.0 || dy != 0.0 {
                let u = SceneMarkers.unit(dx, dy)
                let bx = to.x - u.x * arrowLength
                let by = to.y - u.y * arrowLength
                let left = Point(bx - u.y * arrowHalfWidth, by + u.x * arrowHalfWidth)
                let right = Point(bx + u.y * arrowHalfWidth, by - u.x * arrowHalfWidth)
                ops.append(
                    .path(DrawOp.Path([.moveTo(x: left.x, y: left.y), .lineTo(x: to.x, y: to.y), .lineTo(x: right.x, y: right.y), .close], .token(arrowhead), nil))
                )
                points.append(left)
                points.append(right)
            }
            let id = "relation:" + String(r)
            relationOps.append(.group(DrawOp.Group(id, ops)))
            let spoken = CutText().add(EventModelingLayout.displayName(model.frames[a].identifier)).add(" to ")
                .add(EventModelingLayout.displayName(model.frames[b].identifier))
            if !spoken.charge(control) { return nil }
            relationElements.append(
                SceneElement(
                    id, .edge, Boxes.boundsOf(points), .polyline(HitShape.Polyline([from, to], 0.5)), nil, spoken.text(), 0, nil, model.frames[b].range
                )
            )
        }

        // Reading order: the lanes, then each frame followed by the relations into it.
        var laneOrder = [Int](repeating: 0, count: s.lanes)
        var frameOrder = [Int](repeating: 0, count: model.frames.count)
        var relationOrder = [Int](repeating: 0, count: s.relations)
        var next = 0
        for k in 0..<s.lanes {
            laneOrder[k] = next
            next += 1
        }
        var into = [[Int]](repeating: [], count: model.frames.count)
        for r in 0..<s.relations { into[s.target[r]].append(r) }
        for i in model.frames.indices {
            frameOrder[i] = next
            next += 1
            for r in into[i] {
                relationOrder[r] = next
                next += 1
            }
        }
        var elements: [SceneElement] = []
        elements.reserveCapacity(frameElements.count + relationElements.count + laneElements.count)
        for i in frameElements.indices { elements.append(reordered(frameElements[i], frameOrder[i])) }
        for r in relationElements.indices { elements.append(reordered(relationElements[r], relationOrder[r])) }
        for k in laneElements.indices { elements.append(reordered(laneElements[k], laneOrder[k])) }
        var ops: [DrawOp] = []
        ops.reserveCapacity(laneOps.count + frameOps.count + relationOps.count)
        ops.append(contentsOf: laneOps)
        ops.append(contentsOf: frameOps)
        ops.append(contentsOf: relationOps)

        let width = p.totalWidth + 2.0 * d.margin
        let height = p.totalHeight + 2.0 * d.margin
        let source = theme.sources.variables(model.themeVariables).map { ThemeOverride($0.name, $0.value, range: $0.range) }
        let lightPalette = palette(theme, false, source, control)
        let darkPalette = palette(theme, true, source, control)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || width <= budget
        let fitScale = viewport.widthClass.isBounded && width > viewport.widthClass.floor ? viewport.widthClass.floor / width : 1.0
        let report = AdaptationReport(
            d.turned ? [Adaptations.flipDirection] : [], fallback, policy, widthClass, d.turned ? FlowDirection.tb : nil, nil, 0, fits, fontSize * fitScale, layouts,
            layouts, AdaptationDecision(flipped: d.turned)
        )
        return Scene(
            width, height, lightPalette, darkPalette, ops, elements, report, accessibilityTitle: model.accTitle ?? model.frontmatterTitle,
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    /// The drawing's width with its margins.
    private static func width(_ d: Drawn) -> Double { d.placement.totalWidth + 2.0 * d.margin }

    private static func reordered(_ e: SceneElement, _ order: Int) -> SceneElement {
        SceneElement(
            e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, order, e.parent, e.sourceRange, click: e.click, tooltip: e.tooltip
        )
    }

    /// A lane's element id: `swimlane:` and Mermaid's index.
    static func laneId(_ s: EventModelingLayout.Structure, _ k: Int) -> String { "swimlane:" + String(s.laneIndex[k]) }

    /// The distance from a text box's top to its first baseline (none for no lines).
    private static func firstBaseline(_ m: TextMeasurement) -> Double { m.lines.isEmpty ? 0.0 : m.lines[0].baseline }

    /// `m` with only the lines that end within `room` of its top; nil when none does.
    private static func clipped(_ m: TextMeasurement, _ room: Double) -> TextMeasurement? {
        if m.height <= room { return m }
        var kept: [Line] = []
        var width = 0.0
        var height = 0.0
        for line in m.lines {
            let bottom = line.baseline + line.descent
            if bottom > room { break }
            kept.append(line)
            if line.width > width { width = line.width }
            height = bottom
        }
        if kept.isEmpty { return nil }
        return TextMeasurement(width: width, height: height, lines: kept, overflowed: m.overflowed)
    }

    /// `EstimatedSize.of` for `model`, counting only: each box sized from its text's length (a name's
    /// characters at 0.6 of the font size, a data block's lines and longest line), Mermaid's layout; or,
    /// adaptive at a bounded width it does not fit, the timeline turned.
    static func estimate(_ model: EventModelingModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let fontSize = Theme.neoLite.metrics.fontSize
        let s = EventModelingLayout.structure(model)
        let n = model.frames.count
        let char = fontSize * 0.6
        let line = fontSize * 1.25
        var nameWidth = [Double](repeating: 0.0, count: n)
        var dataLines = [Int](repeating: 0, count: n)
        var dataWidth = [Double](repeating: 0.0, count: n)
        for i in 0..<n {
            let f = model.frames[i]
            nameWidth[i] = Double(EventModelingLayout.displayName(f.identifier).utf16.count) * char
            guard let d = dataText(model, f) else { continue }
            let u = Array(d.utf16)
            var lines = 1
            var longest = 0
            var run = 0
            let cut = u.count > LabelLength.maxLength ? LabelLength.maxLength : u.count
            for k in 0..<cut {
                if u[k] == ch("\n") {
                    lines += 1
                    run = 0
                } else {
                    run += 1
                    if run > longest { longest = run }
                }
            }
            dataLines[i] = lines
            dataWidth[i] = Double(longest) * char
        }
        let pad = EventModelingLayout.boxTextPadding
        let box = EventModelingLayout.boxPadding
        var w = [Double](repeating: 0.0, count: n)
        var h = [Double](repeating: 0.0, count: n)
        for i in 0..<n {
            var cw = dataWidth[i] > nameWidth[i] ? dataWidth[i] : nameWidth[i]
            if cw > EventModelingLayout.textMaxWidth { cw = EventModelingLayout.textMaxWidth }
            let textHeight = line + (dataLines[i] > 0 ? fontSize + Double(dataLines[i]) * line : 0.0)
            w[i] = clamp(cw + 2.0 * pad, EventModelingLayout.boxMinWidth, EventModelingLayout.boxMaxWidth) + 2.0 * box
            h[i] = clamp(textHeight + 2.0 * pad, EventModelingLayout.boxMinHeight, EventModelingLayout.boxMaxHeight) + 2.0 * box
        }
        let authored = EventModelingLayout.authored(s, w, h)
        let authoredWidth = authored.totalWidth + 2.0 * model.padding
        let budget = viewport.budget(fontSize)
        if policy != .adaptive || budget == Double.infinity || !(authoredWidth > budget) || !EventModelingFamily.canFlip(model) {
            return EstimatedSize(width: authoredWidth, height: authored.totalHeight + 2.0 * model.padding)
        }
        let column = columnWidth(s.lanes, viewport.widthClass.floor)
        let inner = column - 2.0 * EventModelingLayout.turnedColumnPadding - 2.0 * turnedTextPadding
        var th = [Double](repeating: 0.0, count: n)
        for i in 0..<n {
            let nameLines = 1.0 + (nameWidth[i] / inner).rounded(.down)
            let wraps = dataLines[i] > 0 ? Double(dataLines[i]) + (dataWidth[i] / inner).rounded(.down) : 0.0
            let textHeight = nameLines * line + (dataLines[i] > 0 ? fontSize + wraps * line : 0.0)
            th[i] = clamp(textHeight + 2.0 * turnedTextPadding, turnedMinHeight, EventModelingLayout.boxMaxHeight + 2.0 * box)
        }
        let turned = EventModelingLayout.turned(s, column, line + 2.0 * turnedHeaderPadding, th)
        return EstimatedSize(width: turned.totalWidth + 2.0 * turnedMargin, height: turned.totalHeight + 2.0 * turnedMargin)
    }
}
