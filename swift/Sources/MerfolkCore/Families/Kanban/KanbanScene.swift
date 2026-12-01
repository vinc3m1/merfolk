// The kanban board's layout and scene: internal. Port changes line by line to KanbanScene.kt.
// Arithmetic and floor only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's kanban renderer (diagrams/kanban/kanbanRenderer.ts) with its
// kanbanSection cluster and kanbanItem shape (rendering-util/rendering-elements/clusters.js and
// shapes/kanbanItem.ts; MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md), with its fixed padding of 10:
// - Columns are `kanban.sectionWidth` (W, 200) wide, side by side 5 apart, their tops level. A
//   column's title is at its top, centred and wrapped at W; the cards start below the tallest title
//   (at least 25). A column is as tall as its cards plus 30 (at least 50), plus what the tallest
//   title has over 25.
// - Cards are W − 15 wide, 5 apart, their text wrapped at W − 25: the label (Markdown) at the top
//   left, 10 in, then on one row the ticket at the left and the assignee ending 10 from the right. A
//   card is its label's height plus 20, plus half the taller of the ticket and the assignee; the label
//   sits half that row above the middle, so the padding above and below is 10 less a quarter of the row.
//   Where the ticket and the assignee do not fit side by side (8 apart), Mermaid draws them over each
//   other; merfolk puts the assignee under the ticket, and the row is as tall as both.
// - A priority `Very High`, `High`, `Low` or `Very Low` (as written) is a line 4 wide, 2 in from the
//   left edge, in red, orange, blue or light blue; `Medium` and other values have none.
// - With `kanban.ticketBaseUrl` a ticket is a link (`#TICKET#` replaced by the ticket), underlined; the
//   card's tap carries it (`SceneElement.click`).
// - The canvas is the board with 10 around it (Mermaid's viewBox padding).
// Colours are the redux themes' as Mermaid's kanban styles apply them: column `n` (from 0) is Mermaid's
// `section-<n + 1>`, filled with `lighten(cScale<n + 2>, 10)` (merfolk's `kanbanSectionFill<n>`
// tokens; the eleventh column and later have no rule in Mermaid, which fills them black: merfolk takes
// the colours round again), its title in `cScaleLabel<n + 2>` (the rule for its SVG text: Mermaid's HTML
// title takes `textColor`, which is unreadable on the pale fill in the dark theme); cards filled with
// `background`, outlined 1 wide in `nodeBorder`, their text in `textColor`. Icons are data only.
//
// Adaptive, for a bounded width the row of columns does not fit at readable size: the columns are
// folded into rows of as many as fit the width class, 10 apart, each column as wide as the row allows
// (up to 2 W), so a phone shows one full-width column after another (Adaptations.stackColumns).

enum KanbanScene {
    private static let padding = 10.0
    private static let gap = 5.0
    private static let rowGap = 10.0
    private static let minTitle = 25.0
    private static let minColumn = 50.0
    private static let corner = 5.0
    private static let priorityWidth = 4.0
    private static let minWidth = 80.0

    /// The columns' colours cycle through Mermaid's ten `section-1` to `section-10` rules.
    static let slots = 10

    static func sectionFill(_ k: Int) -> String { "kanbanSectionFill" + String(k % slots) }

    static func sectionLabel(_ k: Int) -> String { "cScaleLabel" + String(k % slots + 2) }

    static let textColor = "textColor"

    private static let red = Rgba(0xff, 0x00, 0x00, 0xff)
    private static let orange = Rgba(0xff, 0xa5, 0x00, 0xff)
    private static let blue = Rgba(0x00, 0x00, 0xff, 0xff)
    private static let lightBlue = Rgba(0xad, 0xd8, 0xe6, 0xff)

    /// kanbanItem's colorFromPriority: Mermaid's four names, as written; nil for none.
    static func priorityColor(_ priority: String?) -> Rgba? {
        switch priority {
        case "Very High": return red
        case "High": return orange
        case "Low": return blue
        case "Very Low": return lightBlue
        default: return nil
        }
    }

    /// The tokens a kanban scene derives from other colours: each column slot's fill, Mermaid's
    /// `lighten(cScale<k + 2>, 10)` (neither redux theme sets `darkMode`, so both lighten).
    /// `ResolvedColors.scenePalette` derives them again when a view resolves host colours.
    static func derived(_ resolved: ResolvedColors) -> [PaletteEntry] {
        var out: [PaletteEntry] = []
        for k in 0..<slots {
            let c = resolved.color("cScale" + String(k + 2)) ?? Rgba(0xff, 0xff, 0xff, 0xff)
            let lighter = ThemeColor.lighten(ThemeColor.rgba(Double(c.red), Double(c.green), Double(c.blue), Double(c.alpha) / 255.0), 10.0)
            out.append(PaletteEntry(sectionFill(k), lighter.toRgba()))
        }
        return out
    }

    /// `theme`'s palette for `dark` with the kanban tokens added, resolved with `source` overrides.
    private static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        entries.append(PaletteEntry(textColor, resolved.color(textColor) ?? Rgba(0, 0, 0, 0xff)))
        for k in 0..<slots { entries.append(PaletteEntry(sectionLabel(k), resolved.color(sectionLabel(k)) ?? Rgba(0, 0, 0, 0xff))) }
        entries.append(contentsOf: derived(resolved))
        return Palette(entries)
    }

    /// The column width a model is drawn with: `kanban.sectionWidth` (80 to 2000).
    private static func ownWidth(_ model: KanbanModel) -> Double { model.sectionWidth }

    /// Mermaid's row of columns: `n` columns `w` wide, 5 apart, with the padding around.
    private static func authoredWidth(_ n: Int, _ w: Double) -> Double { Double(n) * (w + gap) - gap + padding * 2.0 }

    /// How the columns are placed: `perRow` to a row, each `width` wide; `stacked` when folded into rows.
    private struct Plan {
        let width: Double
        let perRow: Int
        let stacked: Bool
    }

    private static func plan(_ model: KanbanModel, _ viewport: Viewport, _ policy: LayoutPolicy, _ fontSize: Double) -> Plan {
        let n = model.columns.count
        let own = ownWidth(model)
        let budget = viewport.budget(fontSize)
        if policy != .adaptive || budget == Double.infinity || n < 2 || !(authoredWidth(n, own) > budget) {
            return Plan(width: own, perRow: n < 1 ? 1 : n, stacked: false)
        }
        let room = viewport.widthClass.floor - padding * 2.0
        let fit = ((room + gap) / (own + gap)).rounded(.down)
        // parity: fit is from 1 to 1,000,000 here.
        var perRow = fit < 1.0 ? 0 : fit >= 1_000_000.0 ? 1_000_000 : Int(fit)
        if perRow < 1 { perRow = 1 }
        if perRow >= n { return Plan(width: own, perRow: n, stacked: false) }
        var w = ((room + gap) / Double(perRow)).rounded(.down) - gap
        if w > own * 2.0 { w = own * 2.0 }
        if w < minWidth { w = minWidth }
        return Plan(width: w, perRow: perRow, stacked: true)
    }

    private struct MeasurerFailed: Error {}

    static func scene(
        _ model: KanbanModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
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

    /// One card's texts: indices into the requests, -1 for none.
    private struct CardTexts {
        let label: Int
        let ticket: Int
        let assigned: Int
    }

    /// A ticket's link (`KanbanModel.ticketLink`) and the tap that carries it, sanitised.
    private struct TicketLink {
        let link: String?
        let click: FlowClick?
    }

    private static func build(
        _ model: KanbanModel, _ measurer: any TextMeasurer, _ fallback: Bool, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy
    ) throws -> Scene? {
        let fontSize = theme.metrics.fontSize
        let plan = plan(model, viewport, policy, fontSize)
        let w = plan.width
        let cardWidth = w - padding * 1.5
        let textWidth = cardWidth - padding
        var count = 0
        for c in model.columns { count += 1 + c.cards.count }
        if !control.charge(count + 1) { return nil }

        // The texts, measured in a batch: per column its title, then per card its label, ticket and assignee.
        var requests: [TextRequest] = []
        var titleAt = [Int](repeating: 0, count: model.columns.count)
        var cardTexts: [[CardTexts]] = []
        for k in model.columns.indices {
            let column = model.columns[k]
            titleAt[k] = requests.count
            requests.append(TextRequest(column.item.text, size: fontSize, maxWidth: w, weight: 400, spans: column.item.spans))
            var list: [CardTexts] = []
            for card in column.cards {
                let label = requests.count
                requests.append(TextRequest(card.text, size: fontSize, maxWidth: textWidth, weight: 400, spans: card.spans))
                var ticket = -1
                if let t = card.ticket, !t.isEmpty {
                    ticket = requests.count
                    requests.append(TextRequest(t, size: fontSize, maxWidth: textWidth))
                }
                var assigned = -1
                if let a = card.assigned, !a.isEmpty {
                    assigned = requests.count
                    requests.append(TextRequest(a, size: fontSize, maxWidth: textWidth))
                }
                list.append(CardTexts(label: label, ticket: ticket, assigned: assigned))
            }
            cardTexts.append(list)
        }
        guard let measured = Planner.measureOnce(measurer, requests), measured.count == requests.count else { throw MeasurerFailed() }

        // The tallest title sets where every column's cards start.
        var titleHeight = minTitle
        for k in model.columns.indices {
            let h = measured[titleAt[k]].height
            if h > titleHeight { titleHeight = h }
        }

        // Each column's cards from the top of its column, and its height.
        var cardTop: [[Double]] = []
        var cardHeight: [[Double]] = []
        var columnHeight = [Double](repeating: 0.0, count: model.columns.count)
        for k in model.columns.indices {
            let list = cardTexts[k]
            var tops = [Double](repeating: 0.0, count: list.count)
            var heights = [Double](repeating: 0.0, count: list.count)
            var y = titleHeight
            for j in list.indices {
                let t = list[j]
                let m = row(measured, t, textWidth)
                let h = measured[t.label].height + padding * 2.0 + m / 2.0
                tops[j] = y
                heights[j] = h
                y = y + h + gap
            }
            var height = y - titleHeight + padding * 3.0
            if height < minColumn { height = minColumn }
            columnHeight[k] = height + (titleHeight - minTitle)
            cardTop.append(tops)
            cardHeight.append(heights)
        }

        // Columns in rows of plan.perRow, the rows 10 apart.
        var left = [Double](repeating: 0.0, count: model.columns.count)
        var top = [Double](repeating: 0.0, count: model.columns.count)
        var rowTop = padding
        var k0 = 0
        var right = padding
        while k0 < model.columns.count {
            var k1 = k0 + plan.perRow
            if k1 > model.columns.count { k1 = model.columns.count }
            var tallest = 0.0
            for k in k0..<k1 {
                left[k] = padding + Double(k - k0) * (w + gap)
                top[k] = rowTop
                if columnHeight[k] > tallest { tallest = columnHeight[k] }
                if left[k] + w > right { right = left[k] + w }
            }
            rowTop = rowTop + tallest + rowGap
            k0 = k1
        }
        let boardBottom = model.columns.isEmpty ? padding : rowTop - rowGap

        var columnOps: [DrawOp] = []
        var cardOps: [DrawOp] = []
        var elements: [SceneElement] = []
        var order = 0
        let text: ColorRef = .token(textColor)
        let border = Stroke(.token(Tokens.nodeBorder), 1.0, [])
        // Each ticket's link and tap, made and sanitised once, by the ticket, and charged one unit a UTF-16
        // unit of the link: every card's link repeats the base URL, which may be as long as the source.
        var ticketLinks: [[UInt16]: TicketLink] = [:] // lookup only, never iterated
        for k in model.columns.indices {
            if !control.charge(1) { return nil }
            let column = model.columns[k]
            let x = left[k]
            let y = top[k]
            let box = Box(x, y, w, columnHeight[k])
            let title = measured[titleAt[k]]
            let titleOp = SceneText.placed(
                requests[titleAt[k]], title, left: x + w / 2.0 - title.width / 2.0, top: y, width: title.width, align: .center,
                color: .token(sectionLabel(k))
            )
            // In the neo look `[data-look="neo"].cluster rect` (nodeBorder) outranks `.section-N rect`'s stroke.
            columnOps.append(
                .group(
                    DrawOp.Group(column.item.elementId, [.rect(DrawOp.Rect(x, y, w, columnHeight[k], corner, .token(sectionFill(k)), border)), .text(titleOp)])
                )
            )
            let n = column.cards.count
            let spoken = "Column: " + spokenText(column.item) + ", " + String(n) + (n == 1 ? " card" : " cards")
            elements.append(
                SceneElement(column.item.elementId, .cluster, box, .roundedRect(HitShape.RoundedRect(box, corner)), nil, spoken, order, nil, column.item.range)
            )
            order += 1
            let cx = x + w / 2.0
            for j in column.cards.indices {
                let card = column.cards[j]
                let t = cardTexts[k][j]
                let h = cardHeight[k][j]
                let cy = y + cardTop[k][j] + h / 2.0
                let m = row(measured, t, textWidth)
                let cardLeft = cx - cardWidth / 2.0
                let cardBox = Box(cardLeft, cy - h / 2.0, cardWidth, h)
                var ops: [DrawOp] = []
                ops.append(.rect(DrawOp.Rect(cardBox.x, cardBox.y, cardBox.width, cardBox.height, corner, .token(Tokens.background), border)))
                if let priority = priorityColor(card.priority) {
                    let lx = cardBox.x + 2.0
                    ops.append(
                        .path(
                            DrawOp.Path(
                                [.moveTo(x: lx, y: cardBox.y + 2.0), .lineTo(x: lx, y: cardBox.y + h - 2.0)], nil,
                                Stroke(.literal(priority), priorityWidth, [])
                            )
                        )
                    )
                }
                let label = measured[t.label]
                let textLeft = cardLeft + padding
                ops.append(
                    .text(
                        SceneText.placed(
                            requests[t.label], label, left: textLeft, top: cy - m / 2.0 - label.height / 2.0, width: label.width, align: .left,
                            color: text
                        )
                    )
                )
                let rowY = cy - m / 2.0 + label.height / 2.0
                var tl: TicketLink?
                if let ticket = card.ticket {
                    let key = Array(ticket.utf16)
                    tl = ticketLinks[key]
                    if tl == nil {
                        let made = model.ticketLink(card)
                        if let made, !control.charge(made.utf16.count) { return nil }
                        // The tap carries the link after Mermaid's URL sanitising, as every family's does: Mermaid
                        // writes the raw link as the anchor's href, and DOMPurify drops a javascript:, data: or
                        // vbscript: one.
                        let click: FlowClick? = made.flatMap { l in
                            LinkUrl.format(Array(l.utf16)).map { FlowClick(link: $0, target: "_blank", callback: nil, callbackArgs: []) }
                        }
                        tl = TicketLink(link: made, click: click)
                        ticketLinks[key] = tl
                    }
                }
                let link = tl?.link
                if t.ticket >= 0 {
                    let tm = measured[t.ticket]
                    let op = SceneText.placed(requests[t.ticket], tm, left: textLeft, top: rowY, width: tm.width, align: .left, color: text)
                    ops.append(.text(op))
                    if link != nil { ops.append(underline(op, text)) }
                }
                if t.assigned >= 0 {
                    let am = measured[t.assigned]
                    let below = stacked(measured, t, textWidth) && t.ticket >= 0 ? measured[t.ticket].height : 0.0
                    ops.append(
                        .text(
                            SceneText.placed(
                                requests[t.assigned], am, left: cardLeft + cardWidth - padding - am.width, top: rowY + below, width: am.width,
                                align: .left, color: text
                            )
                        )
                    )
                }
                cardOps.append(.group(DrawOp.Group(card.elementId, ops)))
                let click = tl?.click
                elements.append(
                    SceneElement(
                        card.elementId, .node, cardBox, .roundedRect(HitShape.RoundedRect(cardBox, corner)), nil, spokenCard(card), order,
                        column.item.elementId, card.range, click: click
                    )
                )
                order += 1
            }
        }

        var ops: [DrawOp] = []
        ops.append(contentsOf: columnOps)
        ops.append(contentsOf: cardOps)
        let width = right + padding
        let height = boardBottom + padding
        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        let budget = viewport.budget(fontSize)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || width <= budget
        let fitScale = viewport.widthClass.isBounded && width > viewport.widthClass.floor ? viewport.widthClass.floor / width : 1.0
        let report = AdaptationReport(
            plan.stacked ? [Adaptations.stackColumns] : [], fallback, policy, widthClass, nil, nil, 0, fits, fontSize * fitScale, 1, 1,
            AdaptationDecision.none
        )
        return Scene(width, height, light, dark, ops, elements, report, accessibilityTitle: model.title, accessibilityDescription: nil, sourceTheme: source)
    }

    /// Whether a card's ticket and assignee are too wide to share a row at `textWidth` (8 apart).
    private static func stacked(_ measured: [TextMeasurement], _ t: CardTexts, _ textWidth: Double) -> Bool {
        t.ticket >= 0 && t.assigned >= 0 && measured[t.ticket].width + measured[t.assigned].width + 8.0 > textWidth
    }

    /// The height of a card's ticket and assignee row: the taller of the two (0 for neither), or both when stacked.
    private static func row(_ measured: [TextMeasurement], _ t: CardTexts, _ textWidth: Double) -> Double {
        let a = t.ticket >= 0 ? measured[t.ticket].height : 0.0
        let b = t.assigned >= 0 ? measured[t.assigned].height : 0.0
        if stacked(measured, t, textWidth) { return a + b }
        return a > b ? a : b
    }

    /// A link's underline: under each line, a tenth of the size below its baseline, a fourteenth of the size thick.
    private static func underline(_ op: DrawOp.Text, _ color: ColorRef) -> DrawOp {
        var commands: [PathCommand] = []
        for line in op.lines {
            let y = line.baseline + op.size / 10.0
            commands.append(.moveTo(x: line.x, y: y))
            commands.append(.lineTo(x: line.x + line.width, y: y))
        }
        return .path(DrawOp.Path(commands, nil, Stroke(color, op.size / 14.0, [])))
    }

    /// What a node's text is read as: as drawn, on one line.
    private static func spokenText(_ item: KanbanItem) -> String { LabelText.oneLine(item.text) }

    /// What a card is read as: its text, then its ticket, assignee and priority.
    private static func spokenCard(_ card: KanbanItem) -> String {
        var b = spokenText(card)
        if let t = card.ticket, !t.isEmpty { b += ", ticket " + t }
        if let a = card.assigned, !a.isEmpty { b += ", assigned to " + a }
        if let p = card.priority, !p.isEmpty { b += ", priority " + p }
        return b
    }

    /// `EstimatedSize.of` for `model`: Mermaid's row of columns, each as tall as its cards at one line
    /// each; folded into rows of columns as wide as the width class when adaptive and it does not fit.
    static func estimate(_ model: KanbanModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let fontSize = Theme.neoLite.metrics.fontSize
        let plan = plan(model, viewport, policy, fontSize)
        let line = fontSize * 1.5
        let card = line + padding * 2.0 + gap
        var width = padding
        var height = padding
        var k0 = 0
        while k0 < model.columns.count {
            var k1 = k0 + plan.perRow
            if k1 > model.columns.count { k1 = model.columns.count }
            var tallest = 0.0
            for k in k0..<k1 {
                var h = Double(model.columns[k].cards.count) * card + padding * 3.0
                if h < minColumn { h = minColumn }
                if h > tallest { tallest = h }
            }
            let rowWidth = padding + Double(k1 - k0) * (plan.width + gap) - gap
            if rowWidth > width { width = rowWidth }
            height = height + tallest + rowGap
            k0 = k1
        }
        return EstimatedSize(width: width + padding, height: height - rowGap + padding)
    }
}
