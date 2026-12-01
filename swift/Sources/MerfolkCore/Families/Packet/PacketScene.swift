// The packet diagram's layout and scene: internal. Port changes line by line to PacketScene.kt.
// Arithmetic only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's packet renderer (diagrams/packet/renderer.ts, MIT, Copyright (c)
// 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md) with the `packet:` settings: rows
// `rowHeight` tall and `paddingY` apart (10 more with `showBits`, as PacketDB's getConfig adds), each
// bit `bitWidth` wide, a block `bits × bitWidth − paddingX` wide from `column × bitWidth + 1` (the row
// mirrored with `bitOrder: descending`), its label centred, its first and last bit numbers 2 above
// the row (one centred number for a single bit), the title centred below the last row, the canvas
// `bitWidth × bitsPerRow + 2` wide. Colours are merfolk's packet tokens: Mermaid's packet styles
// (black text and outlines on #efefef) in light mode, which no redux theme changes; in dark mode
// Mermaid's dark theme's choice (the text colour and the background); a source's `themeVariables`
// `packet.*` colours win, as in Mermaid.
//
// Adaptive, for a bounded width the rows do not fit at readable size: the fields are packed again into
// rows of fewer bits, the largest whole fraction of `bitsPerRow` that fits (Adaptations.splitRows),
// by Mermaid's own packing, so a field may split at the new row ends; bit numbers and sizes are kept.
// The narrower rows draw at most maxSplitLines label lines (twice Mermaid's row cap; a piece draws
// its field's whole label): past it, the narrowest whole fraction within it, rows wider than the
// width that are scaled down to it.

enum PacketScene {
    private static let labelSize = 12.0
    private static let byteSize = 10.0
    private static let titleSize = 14.0
    private static let bitNumberGap = 2.0
    private static let showBitsPadding = 10.0
    private static let maxStroke = 100.0

    static let blockFill = "packetBlockFill"
    static let blockStroke = "packetBlockStroke"
    static let labelToken = "packetLabel"
    static let startByte = "packetStartByte"
    static let endByte = "packetEndByte"
    static let titleToken = "packetTitle"

    /// Each token, the `themeVariables.packet` key that sets it, and Mermaid's light default.
    private static let tokens = [blockFill, blockStroke, labelToken, startByte, endByte, titleToken]
    private static let keys = ["blockFillColor", "blockStrokeColor", "labelColor", "startByteColor", "endByteColor", "titleColor"]
    private static let black = Rgba(0, 0, 0, 0xff)
    private static let lightFill = Rgba(0xef, 0xef, 0xef, 0xff)

    /// `theme`'s palette for `dark` with the packet tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        entries.append(contentsOf: derived(resolved, dark))
        return Palette(entries)
    }

    /// The packet tokens, from `resolved`: `themeVariables.packet`'s colour where the source (or host)
    /// sets one; else Mermaid's styles' defaults in light mode, and in dark mode Mermaid's dark theme's
    /// (`primaryTextColor` for text and outlines, `background` for the blocks).
    /// `ResolvedColors.scenePalette` derives them again when a view resolves host colours.
    static func derived(_ resolved: ResolvedColors, _ dark: Bool) -> [PaletteEntry] {
        let text = dark ? resolved.color("primaryTextColor") ?? black : black
        let fill = dark ? resolved.color("background") ?? lightFill : lightFill
        var entries: [PaletteEntry] = []
        for k in tokens.indices where k < keys.count {
            let set = resolved.color("packet." + keys[k])
            entries.append(PaletteEntry(tokens[k], set ?? (k == 0 ? fill : text)))
        }
        return entries
    }

    private struct MeasurerFailed: Error {}

    /// The text sizes and block outline width: Mermaid's, or `themeVariables.packet`'s.
    private struct Style {
        let label: Double
        let byte: Double
        let title: Double
        let stroke: Double
    }

    private static func style(_ variables: [ThemeVariable]) -> Style {
        var label = labelSize
        var byte = byteSize
        var title = titleSize
        var stroke = 1.0
        for v in variables {
            switch v.name {
            case "packet.labelFontSize": if let it = cssLength(v.value), it > 0.0 { label = it }
            case "packet.byteFontSize": if let it = cssLength(v.value), it > 0.0 { byte = it }
            case "packet.titleFontSize": if let it = cssLength(v.value), it > 0.0 { title = it }
            case "packet.blockStrokeWidth": if let it = cssLength(v.value) { stroke = it > maxStroke ? maxStroke : it }
            default: break
            }
        }
        return Style(label: label, byte: byte, title: title, stroke: stroke)
    }

    static func scene(
        _ model: PacketModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> SceneResult {
        var scene: Scene?
        do {
            scene = try build(model, measurer, false, theme, control, viewport, policy)
        } catch {
            do {
                scene = try build(model, TestTextMeasurer(), true, theme, control, viewport, policy)
            } catch {
                return SceneResult(nil, [Merfolk.tooLargeToLayOutDiagnostic()])
            }
        }
        guard control.stopReason == nil, let scene else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    /// The canvas width for rows of `bits` bits.
    private static func width(_ model: PacketModel, _ bits: Int) -> Double { model.bitWidth * Double(bits) + 2.0 }

    /// The bits a row holds as drawn: `bitsPerRow`, or adaptive at a bounded width those rows are too
    /// wide to read, the largest whole fraction of it (`bitsPerRow / k`) whose rows fit, at least 1;
    /// but never a fraction whose pieces draw more than `maxSplitLines` label lines: then the
    /// narrowest fraction within it, or `bitsPerRow` itself.
    private static func rowBits(_ model: PacketModel, _ viewport: Viewport, _ policy: LayoutPolicy, _ size: Double) -> Int {
        let budget = viewport.budget(size)
        let authored = model.bitsPerRow
        if policy != .adaptive || budget == Double.infinity || width(model, authored) <= budget { return authored }
        var k = 2
        while k <= authored {
            if authored % k == 0 && width(model, authored / k) <= budget { break }
            k += 1
        }
        // None fits: rows of one bit.
        if k > authored { k = authored }
        let lines = model.fields.map { labelLines($0.label) }
        while k > 1 && (authored % k != 0 || drawnLines(model, lines, authored / k) > maxSplitLines) { k -= 1 }
        return authored / k
    }

    /// The lines a field's `label` is drawn on: one more than its line breaks, as cut to the label limit.
    private static func labelLines(_ label: String) -> Int64 {
        var lines: Int64 = 1
        var i = 0
        for c in label.utf16 {
            if i == LabelLength.maxLength { break }
            if c == ch("\n") { lines += 1 }
            i += 1
        }
        return lines
    }

    /// The label lines `pack`'s pieces of `model`'s fields draw in rows of `bitsPerRow` bits, without
    /// making them: the fields run on from bit 0, so a field has a piece in each row it reaches, up to
    /// the scaled row cap (the bits of `maxRows` authored rows), and each piece draws its field's
    /// `lines`. Counted up to just past `maxSplitLines`.
    private static func drawnLines(_ model: PacketModel, _ lines: [Int64], _ bitsPerRow: Int) -> Int64 {
        // parity: Int counts widened to Int64, not Doubles.
        let per = Int64(bitsPerRow)
        // parity: Int counts widened to Int64, not Doubles.
        let limit = Int64(maxRows) * Int64(model.bitsPerRow)
        var n: Int64 = 0
        for k in model.fields.indices where k < lines.count {
            let f = model.fields[k]
            let start = kotlinLong(f.start)
            if start >= limit { break }
            let end = kotlinLong(f.end) < limit ? kotlinLong(f.end) : limit - 1
            n += (end / per - start / per + 1) * lines[k]
            if n > maxSplitLines { return n }
        }
        return n
    }

    /// Mermaid's populate packing of `model`'s fields into rows of `bitsPerRow` bits (the model's own
    /// rows when unchanged). `bitsPerRow` is a whole fraction of the authored rows' bits, so each
    /// authored row becomes `model.bitsPerRow / bitsPerRow` rows: Mermaid's 10,000-row cap, which the
    /// model's rows already obey, is scaled by that, and the narrower rows reach the same bits.
    private static func pack(_ model: PacketModel, _ bitsPerRow: Int, _ control: Control) -> [[PacketBlock]]? {
        if bitsPerRow == model.bitsPerRow { return model.rows }
        let per = Double(bitsPerRow)
        let maxRows = Double(PacketScene.maxRows) * Double(model.bitsPerRow / bitsPerRow)
        var rows: [[PacketBlock]] = []
        var word: [PacketBlock] = []
        var row = 1.0
        for k in model.fields.indices {
            let f = model.fields[k]
            var start = f.start
            let end = f.end
            var bits = end - start + 1.0
            while Double(word.count) <= per + 1.0 && Double(rows.count) < maxRows {
                if !control.charge(1) { return nil }
                if end + 1.0 <= row * per {
                    word.append(PacketBlock(start, end, bits, f.label, k))
                    if end + 1.0 == row * per {
                        rows.append(word)
                        word = []
                        row += 1.0
                    }
                    break
                }
                let rowEnd = row * per - 1.0
                word.append(PacketBlock(start, rowEnd, rowEnd - start, f.label, k))
                rows.append(word)
                word = []
                start = row * per
                bits = end - start
                row += 1.0
            }
        }
        if !word.isEmpty { rows.append(word) }
        return rows
    }

    private static func build(
        _ model: PacketModel, _ measurer: any TextMeasurer, _ fallback: Bool, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy
    ) throws -> Scene? {
        let st = style(theme.sources.variables(model.themeVariables))
        let bitsPerRow = rowBits(model, viewport, policy, st.label)
        let adapted = bitsPerRow != model.bitsPerRow
        guard let rows = pack(model, bitsPerRow, control) else { return nil }
        // A unit per piece and per line of its label past the first: each piece draws its field's label.
        var pieces = 0
        var drawn: Int64 = 0
        var lines = [Int64](repeating: -1, count: model.fields.count)
        for r in rows {
            pieces += r.count
            for b in r where b.field >= 0 && b.field < lines.count {
                if lines[b.field] < 0 { lines[b.field] = labelLines(b.label) }
                drawn += lines[b.field]
            }
        }
        // parity: an Int64 count to Int (64 bits), not a Double.
        if !control.charge(Int(drawn) + 4) { return nil }

        let rowHeight = model.rowHeight
        let paddingX = model.paddingX
        let paddingY = model.paddingY + (model.showBits ? showBitsPadding : 0.0)
        let bitWidth = model.bitWidth
        let per = Double(bitsPerRow)
        let title = model.drawnTitle ?? ""
        let totalRowHeight = rowHeight + paddingY
        let sceneHeight = totalRowHeight * (Double(rows.count) + 1.0) - (title.isEmpty ? rowHeight : 0.0)
        let sceneWidth = bitWidth * per + 2.0

        // The texts, measured in one batch: each field's label once (each of its pieces shows it), each
        // piece's bit numbers, then the title. `at` holds, in drawing order, the request each text is.
        var requests: [TextRequest] = []
        requests.reserveCapacity(pieces * 2 + 1)
        var at: [Int] = []
        at.reserveCapacity(pieces * 3 + 1)
        var labelAt = [Int](repeating: -1, count: model.fields.count)
        for r in rows {
            // A check a row, here and as they are drawn: their pieces and label lines were charged above.
            if !control.charge(0) { return nil }
            for b in r {
                guard b.field >= 0 && b.field < labelAt.count else { throw MeasurerFailed() }
                if labelAt[b.field] < 0 {
                    labelAt[b.field] = requests.count
                    requests.append(TextRequest(b.label, size: st.label))
                }
                at.append(labelAt[b.field])
                if model.showBits {
                    let single = b.end - b.start + 1.0 == 1.0
                    let leading = model.descending ? b.end : b.start
                    let trailing = model.descending ? b.start : b.end
                    at.append(requests.count)
                    requests.append(TextRequest(JsNumber.string(leading), size: st.byte))
                    if !single {
                        at.append(requests.count)
                        requests.append(TextRequest(JsNumber.string(trailing), size: st.byte))
                    }
                }
            }
        }
        let titleAt = requests.count
        requests.append(TextRequest(title, size: st.title))
        if !control.charge(requests.count) { return nil }
        guard let measured = Planner.measureOnce(measurer, requests), measured.count == requests.count else { throw MeasurerFailed() }

        // Each field's pieces' boxes, in order, for its group and its hit shape.
        var fieldOps = [[DrawOp]](repeating: [], count: model.fields.count)
        var fieldBoxes = [[Box]](repeating: [], count: model.fields.count)
        let outline = Stroke(.token(blockStroke), st.stroke, [])
        var q = 0
        for ri in rows.indices {
            if !control.charge(0) { return nil }
            let wordY = Double(ri) * (rowHeight + paddingY) + paddingY
            for b in rows[ri] {
                guard b.field >= 0 && b.field < model.fields.count, q < at.count else { throw MeasurerFailed() }
                let bits = b.end - b.start + 1.0
                // JavaScript's `%`: the exact remainder, as Kotlin's and Swift's are.
                let firstColumn = b.start.truncatingRemainder(dividingBy: per)
                let column = model.descending ? per - firstColumn - bits : firstColumn
                let blockX = column * bitWidth + 1.0
                let w = bits * bitWidth - paddingX
                fieldOps[b.field].append(.rect(DrawOp.Rect(blockX, wordY, w, rowHeight, 0.0, .token(blockFill), outline)))
                fieldBoxes[b.field].append(Box(blockX, wordY, w, rowHeight))
                fieldOps[b.field].append(
                    .text(
                        SceneText.centered(
                            requests[at[q]], measured[at[q]], centerX: blockX + w / 2.0, centerY: wordY + rowHeight / 2.0, color: .token(labelToken)
                        )
                    )
                )
                q += 1
                if model.showBits {
                    let single = bits == 1.0
                    let baseline = wordY - bitNumberGap
                    guard q < at.count else { throw MeasurerFailed() }
                    let lead = measured[at[q]]
                    let leadLeft = single ? blockX + w / 2.0 - lead.width / 2.0 : blockX
                    fieldOps[b.field].append(
                        .text(
                            SceneText.placed(
                                requests[at[q]], lead, left: leadLeft, top: baseline - firstBaseline(lead), width: lead.width, align: .left,
                                color: .token(startByte)
                            )
                        )
                    )
                    q += 1
                    if !single {
                        guard q < at.count else { throw MeasurerFailed() }
                        let trail = measured[at[q]]
                        fieldOps[b.field].append(
                            .text(
                                SceneText.placed(
                                    requests[at[q]], trail, left: blockX + w - trail.width, top: baseline - firstBaseline(trail), width: trail.width,
                                    align: .left, color: .token(endByte)
                                )
                            )
                        )
                        q += 1
                    }
                }
            }
        }

        var ops: [DrawOp] = []
        var elements: [SceneElement] = []
        for k in model.fields.indices {
            if !control.charge(0) { return nil }
            let f = model.fields[k]
            let boxes = fieldBoxes[k]
            guard let firstBox = boxes.first else { continue }
            ops.append(.group(DrawOp.Group(f.elementId, fieldOps[k])))
            var x0 = firstBox.x
            var y0 = firstBox.y
            var x1 = firstBox.x + firstBox.width
            var y1 = firstBox.y + firstBox.height
            for b in boxes {
                if b.x < x0 { x0 = b.x }
                if b.y < y0 { y0 = b.y }
                if b.x + b.width > x1 { x1 = b.x + b.width }
                if b.y + b.height > y1 { y1 = b.y + b.height }
            }
            let bounds = Box(x0, y0, x1 - x0, y1 - y0)
            let spoken = f.label
                + (f.start == f.end ? ", bit " + JsNumber.string(f.start) : ", bits " + JsNumber.string(f.start) + " to " + JsNumber.string(f.end))
            elements.append(SceneElement(f.elementId, .node, bounds, hitShape(boxes, model.descending), nil, spoken, k, nil, f.range))
        }
        if !title.isEmpty {
            ops.append(
                .text(
                    SceneText.centered(
                        requests[titleAt], measured[titleAt], centerX: sceneWidth / 2.0, centerY: sceneHeight - totalRowHeight / 2.0,
                        color: .token(titleToken)
                    )
                )
            )
        }

        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        let budget = viewport.budget(st.label)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || sceneWidth <= budget
        let fitScale = viewport.widthClass.isBounded && sceneWidth > viewport.widthClass.floor ? viewport.widthClass.floor / sceneWidth : 1.0
        let report = AdaptationReport(
            adapted ? [Adaptations.splitRows] : [], fallback, policy, widthClass, nil, nil, 0, fits, st.label * fitScale, 1, 1, .none
        )
        return Scene(
            sceneWidth, sceneHeight, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.drawnTitle,
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    /// The distance from a text box's top to its first baseline (none for no lines).
    private static func firstBaseline(_ m: TextMeasurement) -> Double { m.lines.first?.baseline ?? 0.0 }

    /// A field's hit shape: its block, or for a field split across rows the outline of its pieces with
    /// the gaps between their rows filled: the first piece runs to its row's end, the rows between are
    /// whole, the last starts at its row's start (mirrored with `bitOrder: descending`).
    private static func hitShape(_ boxes: [Box], _ descending: Bool) -> HitShape {
        guard let first = boxes.first, let last = boxes.last else { return .roundedRect(HitShape.RoundedRect(Box(0, 0, 0, 0), 0.0)) }
        if boxes.count == 1 { return .roundedRect(HitShape.RoundedRect(first, 0.0)) }
        let top = first.y
        let firstBottom = first.y + first.height
        let lastTop = last.y
        let bottom = last.y + last.height
        // Ascending: the first piece's outer edge is its right, the last's its left.
        let firstInner = descending ? first.x + first.width : first.x
        let firstOuter = descending ? first.x : first.x + first.width
        let lastInner = descending ? last.x : last.x + last.width
        let lastOuter = descending ? last.x + last.width : last.x
        let points = [
            Point(firstInner, top), Point(firstOuter, top), Point(firstOuter, lastTop), Point(lastInner, lastTop),
            Point(lastInner, bottom), Point(lastOuter, bottom), Point(lastOuter, firstBottom), Point(firstInner, firstBottom),
        ]
        return .polygon(HitShape.Polygon(points))
    }

    /// A CSS length as Mermaid's packet styles take one: a number with `px` or none, up to 200; else nil.
    private static func cssLength(_ value: String) -> Double? {
        let s = MermaidLexing.jsTrim(value)
        let body = s.utf16HasSuffix("px") ? s.utf16DropLast(2) : s
        if body.isEmpty { return nil }
        var dot = false
        var digits = 0
        for c in body.utf16 {
            if c == ch(".") && !dot {
                dot = true
            } else if c >= ch("0") && c <= ch("9") {
                digits += 1
            } else {
                return nil
            }
        }
        if digits == 0 { return nil }
        guard let d = Double(body) else { return nil }
        return d < 0.0 || d > 200.0 ? nil : d
    }

    /// Mermaid's maxPacketSize.
    private static let maxRows = 10_000

    /// The most label lines the pieces of the adaptive layout's narrower rows draw, a piece of a one-line
    /// label one: twice Mermaid's row cap, so a packet drawn for a phone is at most about 60,000 draw
    /// operations (a block, its label and bit numbers each); the corpus's largest split has 15,360
    /// pieces (`packet-phone-fit/past-row-cap`).
    // parity: an Int constant widened to Int64, not a Double.
    private static let maxSplitLines: Int64 = 2 * Int64(maxRows)

    /// `EstimatedSize.of` for `model`: the canvas for its rows as authored, or packed again into the
    /// narrower rows the adaptive layout draws at a bounded width.
    static func estimate(_ model: PacketModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let st = style(model.themeVariables)
        let bits = rowBits(model, viewport, policy, st.label)
        let rows = pack(model, bits, Control()) ?? model.rows
        let paddingY = model.paddingY + (model.showBits ? showBitsPadding : 0.0)
        let total = model.rowHeight + paddingY
        let height = total * (Double(rows.count) + 1.0) - (model.drawnTitle == nil ? model.rowHeight : 0.0)
        return EstimatedSize(width: width(model, bits), height: height)
    }
}
