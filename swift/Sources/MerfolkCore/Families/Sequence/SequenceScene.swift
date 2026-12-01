// The sequence diagram scene: `SequenceGeometry` drawn as Mermaid 12.2.0's svgDraw.js draws it under
// the `neo` look and the redux themes (participant boxes and glyphs filled from the palette slots by
// participant index, the message lines and heads, notes, block frames with their label tabs,
// activations, boxes and `rect` backgrounds), in merfolk's draw ops. Internal. Port changes line by
// line to SequenceScene.kt. Arithmetic and sqrt only (tools/check-float-ops.sh).
//
// svgDraw.js and styles.js are (c) 2014 - 2022 Knut Sveidqvist, MIT licence; see THIRD_PARTY_NOTICES.md.

enum SequenceScene {
    // Theme tokens: Mermaid's own names, so host and source overrides of them apply.
    static let actorBorder = "actorBorder"
    static let actorText = "actorTextColor"
    static let actorLine = "actorLineColor"
    static let signal = "signalColor"
    static let signalText = "signalTextColor"
    static let labelBoxBkg = "labelBoxBkgColor"
    static let labelBoxBorder = "labelBoxBorderColor"
    static let labelText = "labelTextColor"
    static let loopText = "loopTextColor"
    static let noteBkg = "noteBkgColor"
    static let noteBorder = "noteBorderColor"
    static let noteText = "noteTextColor"
    static let sequenceNumber = "sequenceNumberColor"
    static let rectBkg = "rectBkgColor"

    /// A participant's fill: `bkgColorArray[k]` in light; `redux-dark-color` has none, so the stylesheet's `actorBkg`.
    static func actorFill(_ slot: Int) -> String { "actorFill[\(slot)]" }

    /// An activation's fill: `bkgColorArray[k]`, or `mainBkg` where the theme has none.
    static func activationFill(_ slot: Int) -> String { "activationFill[\(slot)]" }

    private static let tokens = [
        actorBorder, actorText, actorLine, signal, signalText, labelBoxBkg, labelBoxBorder, labelText, loopText, noteBkg, noteBorder,
        noteText, sequenceNumber,
    ]

    /// `theme`'s palette for `dark` with the sequence tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        for t in tokens { entries.append(PaletteEntry(t, resolved.color(t) ?? Rgba(0, 0, 0, 0xff))) }
        entries.append(contentsOf: derived(resolved, dark))
        return Palette(entries)
    }

    /// The tokens a sequence scene derives from other colours, from `resolved` for `dark`: `rect`'s
    /// default fill and each slot's participant and activation fills. `ResolvedColors.scenePalette`
    /// derives them again when a view resolves host colours onto the scene's palette.
    static func derived(_ resolved: ResolvedColors, _ dark: Bool) -> [PaletteEntry] {
        var entries: [PaletteEntry] = []
        entries.reserveCapacity(1 + 2 * Tokens.clusterSlots)
        // rect's default fill: Mermaid's `rectBkgColor || actorBkg || rgba(128, 128, 128, 0.5)`.
        entries.append(PaletteEntry(rectBkg, resolved.color(rectBkg) ?? resolved.color("actorBkg") ?? Rgba(128, 128, 128, 128)))
        let actorBkg = resolved.color("actorBkg") ?? Rgba(0xff, 0xff, 0xff, 0xff)
        let mainBkg = resolved.color(Tokens.mainBkg) ?? actorBkg
        for k in 0..<Tokens.clusterSlots {
            let slot = resolved.color(Tokens.clusterFill(k))
            entries.append(PaletteEntry(actorFill(k), dark ? actorBkg : slot ?? actorBkg))
            entries.append(PaletteEntry(activationFill(k), dark ? mainBkg : slot ?? mainBkg))
        }
        return entries
    }

    private static func tok(_ name: String) -> ColorRef { .token(name) }

    private struct Item {
        let at: Int
        let order: Int
        let op: DrawOp
    }

    static func build(_ model: SequenceModel, _ g: SequenceGeometry, _ theme: Theme, _ report: AdaptationReport, _ control: Control) -> Scene? {
        let conf = g.conf
        let ox = g.originX
        let oy = g.originY
        let ids = SequenceIds(model)
        func sx(_ x: Double) -> Double { x - ox }
        func sy(_ y: Double) -> Double { y - oy }
        let shadow = tok(Tokens.shadowColor)
        var back: [DrawOp] = []
        var middle: [DrawOp] = []
        var front: [DrawOp] = []
        var elements: [SceneElement] = []
        var orderKeys: [Int] = []
        var header: [DrawOp] = []

        // The participants' colour slots: their position among the drawn participants.
        var slot = [Int](repeating: 0, count: g.actors.count)
        var shownCount = 0
        for a in g.actors where a.shown && a.index < slot.count {
            slot[a.index] = shownCount % Tokens.clusterSlots
            shownCount += 1
        }

        // Boxes, behind everything.
        for b in g.boxes {
            if b.width == 0.0 && b.height == 0.0 { continue }
            let box = model.boxes[b.index]
            let fill: ColorRef? = box.fill == "transparent" ? nil : literalColor(box.fill, theme.sources)
            let r = Box(sx(b.startx), sy(b.starty), b.stopx - b.startx, b.stopy - b.starty)
            var ops: [DrawOp] = []
            ops.append(.rect(DrawOp.Rect(r.x, r.y, r.width, r.height, 0.0, fill, Stroke(.literal(Rgba(0, 0, 0, 128)), 1.0, []))))
            if let nr = b.nameRequest, let nm = b.name {
                ops.append(.text(SceneText.centered(
                    nr, nm, centerX: sx(b.x + b.width / 2.0), centerY: sy(b.y + conf.boxTextMargin + b.textMaxHeight / 2.0), color: tok(labelText)
                )))
            }
            back.append(.group(DrawOp.Group("box:\(b.index)", ops)))
            elements.append(SceneElement("box:\(b.index)", .cluster, r, .roundedRect(HitShape.RoundedRect(r, 0.0)), nil, box.name.map { speakable($0) } ?? "Box", 0, nil, box.range))
            orderKeys.append(Int.max)
        }
        // `rect` backgrounds, behind the participants. Mermaid lowers each behind the last, so the
        // one that ends last (the outer one) is at the back.
        for loop in g.loops.reversed() {
            if loop.kind != .rectStart { continue }
            guard let x0 = loop.startx, let y0 = loop.starty, let x1 = loop.stopx, let y1 = loop.stopy else { continue }
            let e = model.events[loop.event]
            let fill: ColorRef = (loop.fill ?? "").isEmpty ? tok(rectBkg) : literalColor(loop.fill ?? "", theme.sources) ?? tok(rectBkg)
            let r = Box(sx(x0), sy(y0), x1 - x0, y1 - y0)
            back.append(.group(DrawOp.Group(e.elementId ?? "", [.rect(DrawOp.Rect(r.x, r.y, r.width, r.height, 0.0, fill, nil))])))
        }

        // Participants: lifeline, header, footer.
        var actorOps: [DrawOp] = []
        for a in g.actors {
            if !a.shown { continue }
            if !control.charge(1) { return nil }
            let p = model.participants[a.index]
            let k = slot[a.index]
            var ops: [DrawOp] = []
            let center = sx(a.x + a.width / 2.0)
            let lifeTop = sy(a.starty + a.height)
            let lifeBottom = sy(a.lifelineEnd)
            if lifeBottom > lifeTop {
                ops.append(.path(DrawOp.Path([.moveTo(x: center, y: lifeTop), .lineTo(x: center, y: lifeBottom)], nil, Stroke(tok(actorLine), 2.0, []))))
            }
            let top = participant(p, a, g, sx(a.x), sy(a.starty), false, k, shadow)
            ops.append(contentsOf: top)
            if p.createdAt == nil { header.append(contentsOf: top) }
            if conf.mirrorActors, let fy = a.footerY { ops.append(contentsOf: participant(p, a, g, sx(a.x), sy(fy), true, k, shadow)) }
            actorOps.append(.group(DrawOp.Group(p.elementId, ops)))
            let r = Box(sx(a.x), sy(a.starty), a.width, a.height)
            elements.append(SceneElement(p.elementId, .node, r, .roundedRect(HitShape.RoundedRect(r, 6.0)), nil, speakable(p.label), 0, nil, p.range))
            orderKeys.append(-1_000_000 + a.index)
        }
        back.append(contentsOf: actorOps)

        // Notes, activations and block frames, in Mermaid's append order.
        var items: [Item] = []
        for n in g.notes {
            let e = model.events[n.event]
            var ops: [DrawOp] = []
            let r = Box(sx(n.startx), sy(n.starty), n.width, n.stopy - n.starty)
            // No offset shadow: Mermaid's `rect.note[data-look="neo"]` filter is the theme's unscoped
            // `url(#drop-shadow)`, which names no filter in the diagram's SVG, so no shadow is drawn.
            ops.append(.rect(DrawOp.Rect(r.x, r.y, r.width, r.height, 0.0, tok(noteBkg), Stroke(tok(noteBorder), 1.0, []))))
            if let req = n.textRequest, let m = n.text {
                let align = alignOf(conf.noteAlign)
                ops.append(.text(SceneText.placed(
                    req, m, left: r.x + conf.noteMargin, top: r.y + conf.noteMargin, width: r.width - 2.0 * conf.noteMargin, align: align,
                    color: tok(noteText)
                )))
            }
            items.append(Item(at: n.event, order: items.count, op: .group(DrawOp.Group(e.elementId ?? "", ops))))
            elements.append(SceneElement(e.elementId ?? "", .node, r, .roundedRect(HitShape.RoundedRect(r, 0.0)), nil, noteLabel(ids, e), 0, nil, e.range))
            orderKeys.append(n.event)
        }
        for act in g.activations {
            let p = model.participants[act.actor]
            guard let y0 = act.starty else { continue }
            let r = Box(sx(act.startx), sy(y0), act.stopx - act.startx, act.endY - y0)
            let k = slot[act.actor]
            items.append(Item(
                at: -1, order: items.count,
                op: .group(DrawOp.Group(
                    p.elementId,
                    [.rect(DrawOp.Rect(r.x, r.y, r.width, r.height, 0.0, tok(activationFill(k)), Stroke(tok(Tokens.clusterBorder(k)), 1.0, [])))]
                ))
            ))
        }
        for loop in g.loops {
            if loop.kind == .rectStart { continue }
            guard let x0 = loop.startx, let y0 = loop.starty, let x1 = loop.stopx, let y1 = loop.stopy else { continue }
            let e = model.events[loop.event]
            var ops: [DrawOp] = []
            let r = Box(sx(x0), sy(y0), x1 - x0, y1 - y0)
            let frame = Stroke(tok(labelBoxBorder), 2.0, [2.0, 2.0])
            ops.append(.rect(DrawOp.Rect(r.x, r.y, r.width, r.height, 0.0, nil, frame)))
            for y in loop.sectionY {
                let yy = sy(y)
                ops.append(.path(DrawOp.Path([.moveTo(x: r.x, y: yy), .lineTo(x: r.x + r.width, y: yy)], nil, Stroke(tok(labelBoxBorder), 2.0, [3.0, 3.0]))))
            }
            // The label tab: Mermaid's drawLabel polygon, cut 7 at its bottom right.
            let tabW = max(conf.labelBoxWidth, 50.0)
            let tabH = conf.labelBoxHeight + 15.0
            let cut = 7.0
            ops.append(.path(DrawOp.Path(
                [
                    .moveTo(x: r.x, y: r.y), .lineTo(x: r.x + tabW, y: r.y), .lineTo(x: r.x + tabW, y: r.y + tabH - cut),
                    .lineTo(x: r.x + tabW - cut * 1.2, y: r.y + tabH), .lineTo(x: r.x, y: r.y + tabH), .close,
                ],
                tok(labelBoxBkg), Stroke(tok(labelBoxBorder), 1.0, [])
            )))
            let kw = keyword(loop.kind)
            if let km = g.keywords[kw] {
                ops.append(.text(SceneText.centered(
                    TextRequest(kw, size: g.messageFontSize), km, centerX: r.x + tabW / 2.0, centerY: r.y + tabH / 2.0, color: tok(labelText)
                )))
            }
            if let tr = loop.titleRequest, let tm = loop.title {
                let cx = sx(x0 + conf.labelBoxWidth / 2.0 + (x1 - x0) / 2.0)
                ops.append(.text(SceneText.placed(tr, tm, left: cx - tm.width / 2.0, top: sy(y0 + conf.boxMargin), width: tm.width, align: .center, color: tok(loopText))))
            }
            for i in 0..<loop.sectionY.count {
                guard i < loop.sectionRequests.count, i < loop.sectionTitles.count, let sr = loop.sectionRequests[i], let sm = loop.sectionTitles[i] else { continue }
                let cx = sx(x0 + (x1 - x0) / 2.0)
                ops.append(.text(SceneText.placed(
                    sr, sm, left: cx - sm.width / 2.0, top: sy(loop.sectionY[i] + conf.boxMargin), width: sm.width, align: .center, color: tok(loopText)
                )))
            }
            let at = loop.endEvent >= 0 ? loop.endEvent : model.events.count
            items.append(Item(at: at, order: items.count, op: .group(DrawOp.Group(e.elementId ?? "", ops))))
            elements.append(SceneElement(e.elementId ?? "", .cluster, r, .roundedRect(HitShape.RoundedRect(r, 0.0)), nil, blockLabel(e), 0, nil, e.range))
            orderKeys.append(loop.event)
            // Each `else`, `and` and `option` is an element too, its section, so its condition is read.
            for i in 0..<loop.sectionEvents.count {
                let ev = loop.sectionEvents[i]
                guard ev >= 0, ev < model.events.count, i < loop.sectionY.count else { continue }
                let d = model.events[ev]
                let top = sy(loop.sectionY[i])
                let bottom = i + 1 < loop.sectionY.count ? sy(loop.sectionY[i + 1]) : r.y + r.height
                // An empty last section ends above its divider, as Mermaid draws it: no height, then.
                let dr = Box(r.x, top, r.width, max(0.0, bottom - top))
                elements.append(SceneElement(d.elementId ?? "", .cluster, dr, .roundedRect(HitShape.RoundedRect(dr, 0.0)), nil, blockLabel(d), 0, nil, d.range))
                orderKeys.append(d.index)
            }
        }
        // Notes at their event, activations after what they span, frames at their end (stable, as Kotlin's sort).
        // parity: a total order: the index breaks ties (order).
        let sortedItems = items.sorted { a, b in a.at != b.at ? a.at < b.at : a.order < b.order }
        for it in sortedItems { middle.append(it.op) }
        // `rect` blocks are elements too (after the frames), though only their fill is drawn.
        for loop in g.loops {
            if loop.kind != .rectStart { continue }
            guard let x0 = loop.startx, let y0 = loop.starty, let x1 = loop.stopx, let y1 = loop.stopy else { continue }
            let e = model.events[loop.event]
            let r = Box(sx(x0), sy(y0), x1 - x0, y1 - y0)
            elements.append(SceneElement(e.elementId ?? "", .cluster, r, .roundedRect(HitShape.RoundedRect(r, 0.0)), nil, blockLabel(e), 0, nil, e.range))
            orderKeys.append(loop.event)
        }

        // Messages, on top.
        for m in g.messages {
            if !control.charge(1) { return nil }
            let e = model.events[m.event]
            var ops: [DrawOp] = []
            var points: [Point] = []
            let labelBox = message(ids, e, m, g, sx, sy, &ops, &points)
            let bounds = boundsOf(points, labelBox)
            elements.append(SceneElement(
                e.elementId ?? "", .edge, bounds, .polyline(HitShape.Polyline(points, 6.0)), labelBox, messageLabel(model, ids, e, m), 0, nil, e.range
            ))
            orderKeys.append(m.event)
            front.append(.group(DrawOp.Group(e.elementId ?? "", ops)))
        }

        // The title (Mermaid's `title`), centred over the diagram.
        if let tr = g.titleRequest, let tm = g.title {
            let cx = sx((g.boundsStartX + g.boundsStopX) / 2.0)
            front.append(.text(SceneText.placed(
                tr, tm, left: cx - tm.width / 2.0, top: sy(g.titleY) - tm.height, width: tm.width, align: .center, color: tok(Tokens.titleColor)
            )))
        }

        // Elements in the table's order (participants, notes, messages, blocks, boxes), with reading order.
        let ordered = orderElements(elements, orderKeys)
        var ops: [DrawOp] = []
        ops.append(contentsOf: back)
        ops.append(contentsOf: middle)
        ops.append(contentsOf: front)
        let source = theme.sources.overrides(model.sourceTheme)
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        var stickyBottom = 0.0
        for a in g.actors where a.shown && model.participants[a.index].createdAt == nil { stickyBottom = max(stickyBottom, sy(a.starty + a.height)) }
        let sticky: StickyHeader? = header.isEmpty ? nil : StickyHeader(0.0, min(stickyBottom + conf.boxMargin, g.height), header)
        let title = model.accTitle ?? model.title ?? model.frontmatterTitle
        return Scene(
            g.width, g.height, light, dark, ops, ordered, report, accessibilityTitle: title, accessibilityDescription: model.accDescr,
            sourceTheme: source, stickyHeader: sticky
        )
    }

    /// The element table: participants, notes, messages, blocks, boxes; reading order participants, then source order.
    private static func orderElements(_ elements: [SceneElement], _ keys: [Int]) -> [SceneElement] {
        let idx = Array(0..<elements.count)
        // parity: a total order: the index breaks ties.
        let byReading = idx.sorted { a, b in keys[a] != keys[b] ? keys[a] < keys[b] : a < b }
        var reading = [Int](repeating: 0, count: elements.count)
        for (r, i) in byReading.enumerated() { reading[i] = r }
        func rank(_ e: SceneElement) -> Int {
            if e.id.utf16HasPrefix("participant:") { return 0 }
            if e.id.utf16HasPrefix("note:") { return 1 }
            if e.id.utf16HasPrefix("message:") { return 2 }
            if e.id.utf16HasPrefix("block:") { return 3 }
            return 4
        }
        // parity: a total order: the index breaks ties.
        let table = idx.sorted { a, b in
            let ra = rank(elements[a])
            let rb = rank(elements[b])
            return ra != rb ? ra < rb : a < b
        }
        var out: [SceneElement] = []
        for i in table {
            let e = elements[i]
            out.append(SceneElement(
                e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, reading[i], e.parent, e.sourceRange, click: e.click,
                tooltip: e.tooltip
            ))
        }
        // Blocks were added in end order; the table lists them by their start.
        let blockItems = out.enumerated().filter { $0.element.id.utf16HasPrefix("block:") }
        // parity: a total order: the index breaks ties (offset).
        let blocks = blockItems.sorted { a, b in
            let ia = blockIndex(a.element.id)
            let ib = blockIndex(b.element.id)
            return ia != ib ? ia < ib : a.offset < b.offset
        }.map { $0.element }
        var result: [SceneElement] = []
        for e in out where !e.id.utf16HasPrefix("block:") && !e.id.utf16HasPrefix("box:") { result.append(e) }
        result.append(contentsOf: blocks)
        for e in out where e.id.utf16HasPrefix("box:") { result.append(e) }
        return result
    }

    // parity: parses a String, not a Double.
    private static func blockIndex(_ id: String) -> Int { Int(id.utf16DropFirst(6)) ?? 0 }

    // MARK: participants

    private static let glyphBand = 44.0
    private static let gap = 6.0

    /// cos 172.5 degrees and sin 172.5 degrees (the control marker's orient), as -cos 7.5 and sin 7.5.
    private static let controlCos = -0.9914448613738104
    private static let controlSin = 0.13052619222005157

    /// One participant's header or footer (svgDraw.js drawActorType…), at (`x`, `y`) in scene points.
    private static func participant(
        _ p: SequenceParticipant, _ a: SeqActorGeo, _ g: SequenceGeometry, _ x: Double, _ y: Double, _ footer: Bool, _ k: Int, _ shadow: ColorRef
    ) -> [DrawOp] {
        var ops: [DrawOp] = []
        let w = a.width
        let h = a.height
        let fill = tok(actorFill(k))
        // Mermaid's `.actor` outline is the theme's strokeWidth (2 in redux-color).
        let stroke = Stroke(tok(Tokens.clusterBorder(k)), 2.0, [])
        // The `.actor-man circle, line` rule fills the actor, boundary and control circles with actorBkg.
        let manFill = tok(Tokens.mainBkg)
        let center = x + w / 2.0
        let textH = a.label?.height ?? 0.0
        // The band model (actorBands.ts): header bands from the row's datum, footer bands down from its top.
        let glyphBottom: Double
        let labelCenter: Double
        if footer {
            glyphBottom = y + gap + glyphBand
            labelCenter = glyphBottom + gap + textH / 2.0
        } else {
            let datum = y + h
            labelCenter = datum - gap - textH / 2.0
            glyphBottom = datum - gap - textH - gap
        }
        var boxLabel = true
        let sx = 4.0
        switch p.type {
        case "actor":
            boxLabel = false
            let scale = glyphBand / 65.0
            func gy(_ off: Double) -> Double { glyphBottom - (60.0 - off) * scale }
            func gx(_ off: Double) -> Double { center + off * scale }
            let s = Stroke(tok(Tokens.clusterBorder(k)), 2.0, [])
            ops.append(line(center, gy(25.0), center, gy(45.0), s))
            ops.append(line(gx(-18.0), gy(33.0), gx(18.0), gy(33.0), s))
            ops.append(line(gx(-18.0), gy(60.0), center, gy(45.0), s))
            ops.append(line(center, gy(45.0), gx(16.0), gy(60.0), s))
            let r = 15.0 * scale
            ops.append(.ellipse(DrawOp.Ellipse(center, gy(10.0), r, r, manFill, s)))
        case "boundary":
            boxLabel = false
            let r = 22.0
            let cy = glyphBottom - r
            ops.append(.ellipse(DrawOp.Ellipse(center + sx, cy + sx, r, r, shadow, nil)))
            ops.append(line(center - r * 2.5, cy, center - 15.0, cy, stroke))
            ops.append(line(center - r * 2.5, cy - 10.0, center - r * 2.5, cy + 10.0, stroke))
            ops.append(.ellipse(DrawOp.Ellipse(center, cy, r, r, manFill, stroke)))
        case "control":
            boxLabel = false
            let r = 22.0
            let cy = glyphBottom - r
            ops.append(.ellipse(DrawOp.Ellipse(center + sx, cy + sx, r, r, shadow, nil)))
            ops.append(.ellipse(DrawOp.Ellipse(center, cy, r, r, manFill, stroke)))
            // The arrowhead on the circle's top: Mermaid's `filled-head-control` marker on a zero-length
            // line at (center, cy - r). The line's stroke-width is 2 (the unscoped `line` rule), so the
            // marker (markerUnits strokeWidth) is scaled by 2, outline 1.2 -> 2.4, turned 172.5 degrees.
            let hx = center
            let hy = cy - r
            ops.append(.path(DrawOp.Path(
                [
                    .moveTo(x: hx + controlHeadX(14.4, 5.6), y: hy + controlHeadY(14.4, 5.6)),
                    .lineTo(x: hx + controlHeadX(7.2, 10.4), y: hy + controlHeadY(7.2, 10.4)),
                    .lineTo(x: hx + controlHeadX(8.8, 5.6), y: hy + controlHeadY(8.8, 5.6)),
                    .lineTo(x: hx + controlHeadX(7.2, 0.8), y: hy + controlHeadY(7.2, 0.8)),
                    .close,
                ],
                fill, Stroke(tok(Tokens.clusterBorder(k)), 2.4, [])
            )))
        case "entity":
            boxLabel = false
            let r = 22.0
            let cy = glyphBottom - r
            ops.append(.ellipse(DrawOp.Ellipse(center + sx, cy + sx, r, r, shadow, nil)))
            ops.append(.ellipse(DrawOp.Ellipse(center, cy, r, r, fill, stroke)))
            ops.append(line(center - r, cy + r, center + r, cy + r, stroke))
        case "database":
            boxLabel = false
            let cw = w / 3.0
            let rx = cw / 2.0
            let ry = rx / (2.5 + cw / 50.0)
            let left = x + cw
            let top = glyphBottom - glyphBand
            ops.append(cylinder(left + sx, top + sx, cw, glyphBand, rx, ry, shadow, nil, false))
            ops.append(cylinder(left, top, cw, glyphBand, rx, ry, fill, stroke, false))
            ops.append(.ellipse(DrawOp.Ellipse(left + rx, top + ry, rx, ry, nil, stroke)))
        case "collections":
            let offset = 6.0
            ops.append(.rect(DrawOp.Rect(x + sx, y + sx, w, h - offset, 0.0, shadow, nil)))
            ops.append(.rect(DrawOp.Rect(x, y, w, h - offset, 0.0, fill, stroke)))
            ops.append(.rect(DrawOp.Rect(x - offset, y + offset, w, h - offset, 0.0, fill, stroke)))
            label(a, x - offset, y + offset, w, h - offset, &ops)
            return ops
        case "queue":
            let ry = h / 2.0
            let rx = ry / (2.5 + h / 50.0)
            ops.append(cylinder(x + sx, y + sx, w, h, rx, ry, shadow, nil, true))
            ops.append(cylinder(x, y, w, h, rx, ry, fill, stroke, true))
            ops.append(.ellipse(DrawOp.Ellipse(x + w - rx, y + ry, rx, ry, nil, stroke)))
        default:
            ops.append(.rect(DrawOp.Rect(x + sx, y + sx, w, h, 6.0, shadow, nil)))
            ops.append(.rect(DrawOp.Rect(x, y, w, h, 6.0, fill, stroke)))
        }
        if boxLabel {
            label(a, x, y, w, h, &ops)
        } else if let req = a.labelRequest, let m = a.label {
            ops.append(.text(SceneText.centered(req, m, centerX: center, centerY: labelCenter, color: tok(actorText))))
        }
        return ops
    }

    private static func label(_ a: SeqActorGeo, _ x: Double, _ y: Double, _ w: Double, _ h: Double, _ ops: inout [DrawOp]) {
        guard let req = a.labelRequest, let m = a.label else { return }
        ops.append(.text(SceneText.centered(req, m, centerX: x + w / 2.0, centerY: y + h / 2.0, color: tok(actorText))))
    }

    /// A point of Mermaid's control marker path (marker coordinates) as an offset from the marker's anchor:
    /// minus the reference point (11, 5.8), scaled by the line's stroke-width 2, rotated by orient 172.5 degrees.
    /// The rotation uses precomputed constants (cos 172.5 = -cos 7.5, sin 172.5 = sin 7.5), no trigonometry.
    private static func controlHeadX(_ px: Double, _ py: Double) -> Double {
        controlCos * (2.0 * (px - 11.0)) - controlSin * (2.0 * (py - 5.8))
    }

    private static func controlHeadY(_ px: Double, _ py: Double) -> Double {
        controlSin * (2.0 * (px - 11.0)) + controlCos * (2.0 * (py - 5.8))
    }

    private static func line(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ s: Stroke) -> DrawOp {
        .path(DrawOp.Path([.moveTo(x: x1, y: y1), .lineTo(x: x2, y: y2)], nil, s))
    }

    /// The quarter-ellipse cubic's control distance.
    private static let kappa = 0.5522847498307936

    /// A cylinder: `horizontal` lies on its side (queue: elliptical caps left and right, `rx` across and
    /// `ry` high), otherwise stands up (database: caps on top and bottom, `rx` wide, `ry` high).
    private static func cylinder(
        _ x: Double, _ y: Double, _ w: Double, _ h: Double, _ rx: Double, _ ry: Double, _ fill: ColorRef?, _ stroke: Stroke?, _ horizontal: Bool
    ) -> DrawOp {
        var c: [PathCommand] = []
        let kx = rx * kappa
        let ky = ry * kappa
        if horizontal {
            let cy = y + h / 2.0
            let l = x + rx
            let r = x + w - rx
            c.append(.moveTo(x: l, y: y))
            c.append(.lineTo(x: r, y: y))
            c.append(.cubicTo(x1: r + kx, y1: y, x2: r + rx, y2: cy - ky, x: r + rx, y: cy))
            c.append(.cubicTo(x1: r + rx, y1: cy + ky, x2: r + kx, y2: y + h, x: r, y: y + h))
            c.append(.lineTo(x: l, y: y + h))
            c.append(.cubicTo(x1: l - kx, y1: y + h, x2: l - rx, y2: cy + ky, x: l - rx, y: cy))
            c.append(.cubicTo(x1: l - rx, y1: cy - ky, x2: l - kx, y2: y, x: l, y: y))
            c.append(.close)
        } else {
            let cx = x + w / 2.0
            let t = y + ry
            let b = y + h - ry
            c.append(.moveTo(x: x, y: t))
            c.append(.cubicTo(x1: x, y1: t - ky, x2: cx - kx, y2: y, x: cx, y: y))
            c.append(.cubicTo(x1: cx + kx, y1: y, x2: x + w, y2: t - ky, x: x + w, y: t))
            c.append(.lineTo(x: x + w, y: b))
            c.append(.cubicTo(x1: x + w, y1: b + ky, x2: cx + kx, y2: y + h, x: cx, y: y + h))
            c.append(.cubicTo(x1: cx - kx, y1: y + h, x2: x, y2: b + ky, x: x, y: b))
            c.append(.close)
        }
        return .path(DrawOp.Path(c, fill, stroke))
    }

    // MARK: messages

    /// Draws one message into `ops` (line, heads, circles, number, text); returns its text box.
    private static func message(
        _ ids: SequenceIds, _ e: SequenceEvent, _ m: SeqMessageGeo, _ g: SequenceGeometry, _ sx: (Double) -> Double, _ sy: (Double) -> Double,
        _ ops: inout [DrawOp], _ points: inout [Point]
    ) -> Box? {
        let conf = g.conf
        let kind = e.kind
        let dash: [Double] = SequenceKinds.isDotted(kind) ? [3.0, 3.0] : []
        let stroke = Stroke(tok(signal), 1.5, dash)
        let signalColor = tok(signal)
        let bg = tok(Tokens.background)
        let y = sy(m.lineStartY)
        let numbered = m.sequenceVisible || conf.showSequenceNumbers
        let reverse = SequenceKinds.isReverse(kind)
        let bidirectional = SequenceKinds.isBidirectional(kind)
        let endHead = endMarker(kind)
        let startHead = startMarker(kind)
        let textWidth = m.text?.width ?? 0.0
        if m.startx == m.stopx {
            let startx = sx(m.startx)
            let lineStartX = startx + (numbered && (reverse || bidirectional) ? 10.0 : 0.0)
            var commands: [PathCommand] = [.moveTo(x: lineStartX, y: y)]
            let dx: Double
            let dy: Double
            let endX = startx
            let endY: Double
            if conf.rightAngles {
                let far = startx + max(conf.width / 2.0, textWidth / 2.0)
                commands.append(.lineTo(x: far, y: y))
                commands.append(.lineTo(x: far, y: y + 25.0))
                commands.append(.lineTo(x: startx, y: y + 25.0))
                points.append(Point(lineStartX, y))
                points.append(Point(far, y))
                points.append(Point(far, y + 25.0))
                points.append(Point(startx, y + 25.0))
                endY = y + 25.0
                dx = -1.0
                dy = 0.0
            } else {
                commands.append(.cubicTo(x1: lineStartX + 60.0, y1: y - 10.0, x2: startx + 60.0, y2: y + 30.0, x: startx, y: y + 20.0))
                points.append(Point(lineStartX, y))
                points.append(Point(lineStartX + 45.0, y + 2.0))
                points.append(Point(startx + 45.0, y + 18.0))
                points.append(Point(startx, y + 20.0))
                endY = y + 20.0
                let l = (60.0 * 60.0 + 10.0 * 10.0).squareRoot()
                dx = -60.0 / l
                dy = -10.0 / l
            }
            ops.append(.path(DrawOp.Path(commands, nil, stroke)))
            if let endHead { ops.append(contentsOf: SceneMarkers.place(endHead, endX, endY, dx, dy, line: signalColor, background: bg, lineWidth: 1.5).ops) }
            if let startHead {
                // The head at the start points back along the first segment.
                ops.append(contentsOf: SceneMarkers.place(startHead, lineStartX, y, -1.0, 0.0, line: signalColor, background: bg, lineWidth: 1.5).ops)
            }
            centralCircles(ids, e, m, g, sx, y, numbered, &ops)
        } else {
            var x1 = sx(m.startx)
            var x2 = sx(m.stopx)
            if numbered {
                // drawMessage's autonumber offsets: the line starts after the number's circle.
                let radius = 6.0
                let central = e.centralConnection != nil
                let dualOrReverse = e.centralConnection == .centralConnectionDual || e.centralConnection == .centralConnectionReverse
                if bidirectional {
                    if m.startx < m.stopx {
                        x1 = sx(m.startx + radius * 2.0)
                    } else {
                        x1 = sx(m.startx - radius + (central ? -5.0 : 0.0) + (dualOrReverse ? -7.5 : 0.0))
                    }
                } else if reverse {
                    var stop = m.stopx > m.startx ? m.stopx - 2.0 * radius : m.stopx - radius
                    var start = m.startx
                    if m.stopx <= m.startx && dualOrReverse { start += -7.5 }
                    stop += central ? 15.0 : 0.0
                    x2 = sx(stop)
                    x1 = sx(start)
                } else {
                    x1 = sx(m.startx + radius)
                }
            }
            let line = [Point(x1, y), Point(x2, y)]
            points.append(contentsOf: line)
            ops.append(contentsOf: lineWithHeads(line, stroke, startHead, endHead, signalColor, bg))
            centralCircles(ids, e, m, g, sx, y, numbered, &ops)
        }
        if numbered {
            let isSelf = m.startx == m.stopx
            let toRight = m.startx <= m.stopx
            let ax: Double
            if isSelf {
                ax = m.fromBounds + 1.0
            } else if reverse {
                ax = toRight ? m.toBounds - 1.0 : m.fromBounds + 1.0
            } else {
                ax = toRight ? m.fromBounds + 1.0 : m.toBounds - 1.0
            }
            let label = JsNumber.string(m.sequenceIndex)
            let size = numberSize(label)
            // The marker's circle (radius 6) scales with the line's stroke, 2 by the `.actor-man circle, line` rule.
            ops.append(.ellipse(DrawOp.Ellipse(sx(ax), y, 12.0, 12.0, signalColor, nil)))
            if let nm = g.numbers[label] {
                ops.append(.text(SceneText.centered(TextRequest(label, size: size), nm, centerX: sx(ax), centerY: y, color: tok(sequenceNumber))))
            }
        }
        // The text above the line: drawText puts its first line 15 below the message's top, and
        // drawMessage's dy of 1em moves it down one font size more (dominant-baseline middle).
        guard let req = m.textRequest, let tm = m.text else { return nil }
        let lines = tm.lines.isEmpty ? 1 : tm.lines.count
        let lineHeight = tm.height / Double(lines)
        let left = sx(min(m.startx, m.stopx))
        let width = abs(m.stopx - m.startx)
        let top = sy(m.starty + 15.0 + g.messageFontSize) - lineHeight / 2.0
        let text: DrawOp.Text
        switch alignOf(conf.messageAlign) {
        case .center:
            text = SceneText.placed(req, tm, left: left + width / 2.0 - tm.width / 2.0, top: top, width: tm.width, align: .center, color: tok(signalText))
        case .left:
            text = SceneText.placed(req, tm, left: left + conf.wrapPadding, top: top, width: tm.width, align: .left, color: tok(signalText))
        case .right:
            text = SceneText.placed(req, tm, left: left + width - conf.wrapPadding - tm.width, top: top, width: tm.width, align: .right, color: tok(signalText))
        }
        ops.append(.text(text))
        return text.box
    }

    /// A straight message line with its heads; a head at the start points back along the line.
    private static func lineWithHeads(_ points: [Point], _ stroke: Stroke, _ start: MarkerKind?, _ end: MarkerKind?, _ line: ColorRef, _ bg: ColorRef) -> [DrawOp] {
        guard let a = points.first, let b = points.last else { return [] }
        var ops: [DrawOp] = [.path(DrawOp.Path([.moveTo(x: a.x, y: a.y), .lineTo(x: b.x, y: b.y)], nil, stroke))]
        let dx = b.x >= a.x ? 1.0 : -1.0
        if let end { ops.append(contentsOf: SceneMarkers.place(end, b.x, b.y, dx, 0.0, line: line, background: bg, lineWidth: 1.5).ops) }
        if let start { ops.append(contentsOf: SceneMarkers.place(start, a.x, a.y, -dx, 0.0, line: line, background: bg, lineWidth: 1.5).ops) }
        return ops
    }

    /// drawCentralConnection: the circles at a central connection's ends.
    private static func centralCircles(
        _ ids: SequenceIds, _ e: SequenceEvent, _ m: SeqMessageGeo, _ g: SequenceGeometry, _ sx: (Double) -> Double, _ y: Double,
        _ numbered: Bool, _ ops: inout [DrawOp]
    ) {
        guard let cc = e.centralConnection else { return }
        let fi = ids.indexOf(e.from)
        let ti = ids.indexOf(e.to)
        guard fi >= 0, fi < g.actors.count, ti >= 0, ti < g.actors.count else { return }
        let from = g.actors[fi]
        let to = g.actors[ti]
        var fromCenter = from.x + from.width / 2.0
        var toCenter = to.x + to.width / 2.0
        let toRight = fromCenter <= toCenter
        let reverse = SequenceKinds.isReverse(e.kind)
        func offset(_ right: Bool, _ rev: Bool) -> Double {
            let base = right ? 16.5 : -16.5
            return rev ? -base : base
        }
        if numbered {
            switch cc {
            case .centralConnection:
                if reverse { toCenter += offset(toRight, true) }
            case .centralConnectionReverse:
                if !reverse { fromCenter += offset(toRight, false) }
            default:
                if reverse { toCenter += offset(toRight, true) } else { fromCenter += offset(toRight, false) }
            }
        }
        let stroke = Stroke(tok(signal), 1.5, [])
        let bg = tok(Tokens.background)
        if cc != .centralConnectionReverse { ops.append(.ellipse(DrawOp.Ellipse(sx(toCenter), y, 5.0, 5.0, bg, stroke))) }
        if cc != .centralConnection { ops.append(.ellipse(DrawOp.Ellipse(sx(fromCenter), y, 5.0, 5.0, bg, stroke))) }
    }

    private static func endMarker(_ k: SequenceEventKind) -> MarkerKind? {
        switch k {
        case .solid, .dotted, .bidirectionalSolid, .bidirectionalDotted: return .sequenceArrow
        case .solidPoint, .dottedPoint: return .sequenceAsync
        case .solidCross, .dottedCross: return .sequenceCross
        case .solidTop, .solidTopDotted: return .sequenceHalfTop
        case .solidBottom, .solidBottomDotted: return .sequenceHalfBottom
        case .stickTop, .stickTopDotted: return .sequenceStickTop
        case .stickBottom, .stickBottomDotted: return .sequenceStickBottom
        default: return nil
        }
    }

    private static func startMarker(_ k: SequenceEventKind) -> MarkerKind? {
        switch k {
        case .bidirectionalSolid, .bidirectionalDotted: return .sequenceArrow
        case .solidArrowTopReverse, .solidArrowTopReverseDotted: return .sequenceHalfBottom
        case .solidArrowBottomReverse, .solidArrowBottomReverseDotted: return .sequenceHalfTop
        case .stickArrowTopReverse, .stickArrowTopReverseDotted: return .sequenceStickBottom
        case .stickArrowBottomReverse, .stickArrowBottomReverseDotted: return .sequenceStickTop
        default: return nil
        }
    }

    // MARK: text helpers

    /// The size Mermaid draws an autonumber in: 12, or smaller for a long one.
    static func numberSize(_ label: String) -> Double {
        let n = label.utf16.count
        return n > 5 ? 7.0 : n > 3 ? 9.0 : 12.0
    }

    static func keyword(_ kind: SequenceEventKind) -> String {
        switch kind {
        case .loopStart: return "loop"
        case .altStart: return "alt"
        case .optStart: return "opt"
        case .parStart, .parOverStart: return "par"
        case .criticalStart: return "critical"
        case .breakStart: return "break"
        case .altElse: return "else"
        case .parAnd: return "and"
        case .criticalOption: return "option"
        default: return "rect"
        }
    }

    private static func alignOf(_ s: String) -> TextAlign {
        switch s {
        case "left": return .left
        case "right": return .right
        default: return .center
        }
    }

    /// A `box` or `rect` colour as written, or nil when it is none or `sources` drop the source's colours.
    private static func literalColor(_ css: String, _ sources: SourceFilter) -> ColorRef? {
        guard let c = ThemeColor.parseOverride(css), let kept = sources.color(c.toRgba()) else { return nil }
        return .literal(kept)
    }

    private static func boundsOf(_ points: [Point], _ label: Box?) -> Box {
        var x0 = Double.infinity
        var y0 = Double.infinity
        var x1 = -Double.infinity
        var y1 = -Double.infinity
        for p in points {
            x0 = min(x0, p.x)
            y0 = min(y0, p.y)
            x1 = max(x1, p.x)
            y1 = max(y1, p.y)
        }
        if let label {
            x0 = min(x0, label.x)
            y0 = min(y0, label.y)
            x1 = max(x1, label.x + label.width)
            y1 = max(y1, label.y + label.height)
        }
        if x0 > x1 { return Box(0.0, 0.0, 0.0, 0.0) }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    // MARK: accessibility

    static func speakable(_ s: String) -> String { LabelText.oneLine(MermaidLexing.breakLines(s)) }

    /// "Alice to Bob: Hello", with its number when numbered.
    static func messageLabel(_ model: SequenceModel, _ ids: SequenceIds, _ e: SequenceEvent, _ m: SeqMessageGeo?) -> String {
        let text = speakable(e.text ?? "")
        let base = ids.name(e.from) + " to " + ids.name(e.to)
        var prefix = ""
        if let m, m.sequenceVisible || model.config.showSequenceNumbers { prefix = JsNumber.string(m.sequenceIndex) + ". " }
        return prefix + (text.isEmpty ? base : base + ": " + text)
    }

    /// "Note over Alice and Bob: text".
    static func noteLabel(_ ids: SequenceIds, _ e: SequenceEvent) -> String {
        let place: String
        switch e.placement {
        case .leftOf: place = "left of"
        case .rightOf: place = "right of"
        default: place = "over"
        }
        let differ = !(e.from ?? "").utf16.elementsEqual((e.to ?? "").utf16)
        let who = differ ? ids.name(e.from) + " and " + ids.name(e.to) : ids.name(e.from)
        let text = speakable(e.text ?? "")
        return "Note " + place + " " + who + (text.isEmpty ? "" : ": " + text)
    }

    /// "loop: Every minute", "else: bad".
    static func blockLabel(_ e: SequenceEvent) -> String {
        let text = speakable(e.text ?? "")
        let kw = keyword(e.kind)
        return text.isEmpty || e.kind == .rectStart ? kw : kw + ": " + text
    }
}

/// A sequence diagram's participants by id, made once per scene: every message and note names its
/// participants, and a scan of them for each was quadratic in a diagram with thousands of both.
final class SequenceIds {
    private let model: SequenceModel
    private var index: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var spoken: [String?]

    init(_ model: SequenceModel) {
        self.model = model
        spoken = [String?](repeating: nil, count: model.participants.count)
        for i in model.participants.indices {
            let id = Array(model.participants[i].id.utf16)
            if index[id] == nil { index[id] = i }
        }
    }

    /// The index of the first participant with `id` (`SequenceModel.participant`'s), or -1.
    func indexOf(_ id: String?) -> Int {
        guard let id else { return -1 }
        return index[Array(id.utf16)] ?? -1
    }

    /// `id` as a screen reader hears it: its participant's label on one line, else `id` itself; "" for none.
    func name(_ id: String?) -> String {
        guard let id else { return "" }
        guard let i = index[Array(id.utf16)], i < spoken.count else { return id }
        if let known = spoken[i] { return known }
        let name = SequenceScene.speakable(model.participants[i].label)
        spoken[i] = name
        return name
    }
}
