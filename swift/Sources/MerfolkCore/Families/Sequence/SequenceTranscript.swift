// The sequence diagram as a transcript (layout strategy doc, section 4.2, outline mode; mobile-tuned
// layout research, section 3.4): the participants as chips, then one row per message, `Alice → Bob:
// Hello`, notes in place on their own patch, and blocks as indented sections under their keyword and
// label, all wrapped to the viewport's width (a word too wide for it broken with hyphens, as a
// sequence diagram breaks one). It is an ordinary scene, so views draw, hit-test and
// read it as they do the diagram. Internal. Port changes line by line to SequenceTranscript.kt.
// Arithmetic only (tools/check-float-ops.sh).

enum SequenceTranscript {
    private static let pad = 12.0
    private static let indent = 16.0
    private static let rowGap = 8.0
    private static let chipPadX = 10.0
    private static let chipPadY = 6.0
    private static let chipGap = 8.0
    private static let notePad = 8.0
    private static let bold = 600

    /// The width a transcript is laid out for when the viewport has none.
    static let unboundedWidth = 360.0

    private static func tok(_ name: String) -> ColorRef { .token(name) }

    /// An open block: its event, where it starts, and its element's index in the table so far (`element`).
    private struct OpenBlock {
        let event: Int
        let top: Double
        let depth: Int
        let guideX: Double
        let guideTop: Double
        let element: Int
    }

    static func build(
        _ model: SequenceModel, _ measure: any SequenceMeasure, _ theme: Theme, _ viewport: Viewport, _ fallback: Bool, _ control: Control
    ) throws -> Scene? {
        let size = theme.metrics.fontSize
        let width = viewport.widthClass.isBounded ? viewport.widthClass.floor : unboundedWidth
        let inner = width - 2.0 * pad
        var ops: [DrawOp] = []
        var elements: [SceneElement] = []
        let ids = SequenceIds(model)
        var order = 0
        var y = pad

        if let title = model.title, !title.isEmpty {
            let r = TextRequest(MermaidLexing.breakLines(title), size: size * 8.0 / 7.0, maxWidth: max(inner, 1.0), weight: bold, breakWords: true)
            let m = try measure.measure(r)
            ops.append(.text(SceneText.placed(r, m, left: pad, top: y, width: inner, align: .left, color: tok(Tokens.titleColor))))
            y += m.height + rowGap
        }

        // The participants, as chips that wrap onto more rows.
        var x = pad
        var rowHeight = 0.0
        for i in 0..<model.participants.count {
            if !control.charge(1) { return nil }
            let p = model.participants[i]
            let k = i % Tokens.clusterSlots
            let r = TextRequest(MermaidLexing.breakLines(p.label), size: size, maxWidth: max(inner - 2.0 * chipPadX, 1.0), weight: bold, breakWords: true)
            let m = try measure.measure(r)
            let w = m.width + 2.0 * chipPadX
            let h = m.height + 2.0 * chipPadY
            if x > pad && x + w > pad + inner {
                x = pad
                y += rowHeight + chipGap
                rowHeight = 0.0
            }
            let box = Box(x, y, w, h)
            var chip: [DrawOp] = []
            chip.append(.rect(DrawOp.Rect(
                box.x, box.y, box.width, box.height, h / 2.0, tok(SequenceScene.actorFill(k)), Stroke(tok(Tokens.clusterBorder(k)), 1.0, [])
            )))
            chip.append(.text(SceneText.placed(r, m, left: x + chipPadX, top: y + chipPadY, width: m.width, align: .left, color: tok(SequenceScene.actorText))))
            ops.append(.group(DrawOp.Group(p.elementId, chip)))
            elements.append(SceneElement(p.elementId, .node, box, .roundedRect(HitShape.RoundedRect(box, h / 2.0)), nil, speakable(p.label), order, nil, p.range))
            order += 1
            x += w + chipGap
            rowHeight = max(rowHeight, h)
        }
        if !model.participants.isEmpty { y += rowHeight + 2.0 * rowGap }

        // The events.
        var open: [OpenBlock] = []
        var sequenceIndex = 1.0
        var sequenceStep = 1.0
        var numbered = false
        let conf = model.config
        for e in model.events {
            if !control.charge(1) { return nil }
            let depth = open.count
            let left = pad + Double(depth) * indent
            let avail = max(inner - Double(depth) * indent, 40.0)
            if e.kind == .autonumber {
                if let start = e.autonumberStart, start != 0.0 { sequenceIndex = start }
                if let step = e.autonumberStep, step != 0.0 { sequenceStep = step }
                numbered = e.autonumberVisible
            } else if e.kind.isMessage {
                let prefix = numbered || conf.showSequenceNumbers ? JsNumber.string(sequenceIndex) + ". " : ""
                let head = prefix + ids.name(e.from) + " " + arrow(e.kind) + " " + ids.name(e.to)
                let body = MermaidLexing.breakLines(e.text ?? "")
                let text = body.isEmpty ? head : head + ": " + body
                let r = TextRequest(text, size: size, maxWidth: avail, weight: 400, spans: [TextSpan(0, head.utf16.count, TextStyle(weight: bold))], breakWords: true)
                let m = try measure.measure(r)
                let op = SceneText.placed(r, m, left: left, top: y, width: avail, align: .left, color: tok(SequenceScene.signalText))
                let id = e.elementId ?? ""
                ops.append(.group(DrawOp.Group(id, [.text(op)])))
                let box = Box(left, y, avail, m.height)
                let mid = y + m.height / 2.0
                elements.append(SceneElement(
                    id, .edge, box, .polyline(HitShape.Polyline([Point(left, mid), Point(left + avail, mid)], m.height / 2.0)), box,
                    prefix + SequenceScene.messageLabel(model, ids, e, nil), order, nil, e.range
                ))
                order += 1
                y += m.height + rowGap
            } else if e.kind == .note {
                let label = SequenceScene.noteLabel(ids, e)
                let head = headOf(label)
                let r = TextRequest(
                    MermaidLexing.breakLines(label), size: size, maxWidth: max(avail - 2.0 * notePad, 1.0), weight: 400,
                    spans: [TextSpan(0, head, TextStyle(weight: bold))], breakWords: true
                )
                let m = try measure.measure(r)
                let box = Box(left, y, avail, m.height + 2.0 * notePad)
                let id = e.elementId ?? ""
                ops.append(.group(DrawOp.Group(id, [
                    .rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 6.0, tok(SequenceScene.noteBkg), Stroke(tok(SequenceScene.noteBorder), 1.0, []))),
                    .text(SceneText.placed(r, m, left: left + notePad, top: y + notePad, width: avail - 2.0 * notePad, align: .left, color: tok(SequenceScene.noteText))),
                ])))
                elements.append(SceneElement(id, .node, box, .roundedRect(HitShape.RoundedRect(box, 6.0)), nil, label, order, nil, e.range))
                order += 1
                y += box.height + rowGap
            } else if SequenceKinds.isBlockStart(e.kind) {
                let r = header(e, size, avail)
                let m = try measure.measure(r)
                let id = e.elementId ?? ""
                ops.append(.group(DrawOp.Group(id, [.text(SceneText.placed(r, m, left: left, top: y, width: avail, align: .left, color: tok(SequenceScene.loopText)))])))
                open.append(OpenBlock(event: e.index, top: y, depth: depth, guideX: left + 4.0, guideTop: y + m.height + 2.0, element: elements.count))
                let box = Box(left, y, avail, m.height)
                elements.append(SceneElement(id, .cluster, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, SequenceScene.blockLabel(e), order, nil, e.range))
                order += 1
                y += m.height + rowGap
            } else if SequenceKinds.isDivider(e.kind), let b = open.last {
                let dl = pad + Double(b.depth) * indent
                let dw = max(inner - Double(b.depth) * indent, 40.0)
                let r = header(e, size, dw)
                let m = try measure.measure(r)
                let id = e.elementId ?? ""
                ops.append(.group(DrawOp.Group(id, [.text(SceneText.placed(r, m, left: dl, top: y, width: dw, align: .left, color: tok(SequenceScene.loopText)))])))
                let box = Box(dl, y, dw, m.height)
                elements.append(SceneElement(id, .cluster, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, SequenceScene.blockLabel(e), order, nil, e.range))
                order += 1
                y += m.height + rowGap
            } else if SequenceKinds.isBlockEnd(e.kind), let b = open.popLast() {
                let bottom = y - rowGap / 2.0
                // A guide down the section's left edge.
                ops.append(.path(DrawOp.Path(
                    [.moveTo(x: b.guideX, y: b.guideTop), .lineTo(x: b.guideX, y: bottom)], nil, Stroke(tok(SequenceScene.labelBoxBorder), 2.0, [])
                )))
                let bl = pad + Double(b.depth) * indent
                let box = Box(bl, b.top, max(inner - Double(b.depth) * indent, 40.0), bottom - b.top)
                // Its element is where the block started (a scan of every element for it, at every
                // block's end, was quadratic in their number).
                let el = elements[b.element]
                if el.id == "block:\(b.event)" {
                    elements[b.element] = SceneElement(el.id, el.kind, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, el.accessibilityLabel, el.accessibilityOrder, nil, el.sourceRange)
                }
            }
            if e.kind.isMessage { sequenceIndex = ((sequenceIndex + sequenceStep) * 100.0 + 0.5).rounded(.down) / 100.0 }
        }
        let height = y - rowGap + pad
        let report = AdaptationReport([], fallback, .transcript, viewport.widthClass, nil, nil, 0, true, size, 1, 1, .none)
        let source = theme.sources.overrides(model.sourceTheme)
        let light = SequenceScene.palette(theme, false, source, control)
        let dark = SequenceScene.palette(theme, true, source, control)
        // The element table in the diagram's order: participants, notes, messages, blocks.
        var table: [SceneElement] = []
        for prefix in ["participant:", "note:", "message:", "block:"] {
            for el in elements where el.id.utf16HasPrefix(prefix) { table.append(el) }
        }
        let accTitle = model.accTitle ?? model.title ?? model.frontmatterTitle
        return Scene(
            width, max(height, 2.0 * pad), light, dark, ops, table, report, accessibilityTitle: accTitle, accessibilityDescription: model.accDescr,
            sourceTheme: source, stickyHeader: nil
        )
    }

    /// The UTF-16 length of `label` before its first `": "` (all of it when there is none).
    private static func headOf(_ label: String) -> Int {
        let u = Array(label.utf16)
        var i = 0
        while i + 1 < u.count {
            if u[i] == ch(":") && u[i + 1] == ch(" ") { return i }
            i += 1
        }
        return u.count
    }

    /// A block's or divider's row: the keyword in bold, then the label.
    private static func header(_ e: SequenceEvent, _ size: Double, _ avail: Double) -> TextRequest {
        let kw = SequenceScene.keyword(e.kind)
        let label = e.kind == .rectStart ? "" : MermaidLexing.breakLines(e.text ?? "")
        let text = label.isEmpty ? kw : kw + " " + label
        return TextRequest(text, size: size, maxWidth: avail, weight: 400, spans: [TextSpan(0, kw.utf16.count, TextStyle(weight: bold))], breakWords: true)
    }

    /// The arrow a row shows: dashed kinds a dashed arrow, the rest a plain one; both ways a double one.
    private static func arrow(_ k: SequenceEventKind) -> String {
        if SequenceKinds.isBidirectional(k) { return "\u{2194}" }
        if SequenceKinds.isDotted(k) { return "\u{21E2}" }
        return "\u{2192}"
    }

    private static func speakable(_ s: String) -> String { LabelText.oneLine(MermaidLexing.breakLines(s)) }
}
