// The treemap's layout and scene: internal. Port changes line by line to TreemapScene.kt.
// Arithmetic only (tools/check-float-ops.sh).
//
// The geometry is Mermaid 12.2.0's treemap renderer (diagrams/treemap/renderer.ts, MIT, Copyright (c)
// 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md): d3's squarified treemap (TreemapLayout) of
// a box `nodeWidth × 10` by `nodeHeight × 10` (1000 by 400), below a title 30 tall when there is one;
// a node with children (a section) is padded 35 above (a 25-point header and 10) and 10 on its other
// sides, tiles `padding` (10) apart, every edge rounded to a whole point. Mermaid's view box then
// trims the drawing to what shows (the root's rectangle is hidden), with `diagramPadding` (8) around.
//
// A section is its rectangle (its colour slot's `cScale` at 0.6, outlined 2 wide in its `cScalePeer`
// at 0.4) with its name in bold 12 at its header's left, 6 in (cut with `...` to leave room for the
// value), and its value (`valueFormat`) in italic 10 at the header's right, 10 in. A leaf is its rectangle
// (its parent's slot's `cScale` at 0.3, outlined 3 wide in that colour) with its name centred, 38
// points tall at most (16 with more than 20 leaves), smaller until it fits the rectangle's width and,
// with its value below it at 0.6 of its size (room for it is kept with `showValues: false` too), its
// height; hidden when it cannot. Colour slots are
// Mermaid's d3 ordinal scales: names in the order the renderer first meets them (the sections breadth
// first, the root's empty name first, then the leaves), the fills cycling through `transparent` and
// the twelve `cScale` colours, the labels through the twelve `cScaleLabel` colours. A class's
// `classDef` styles apply over these (fill, stroke, width, dash; the colour, size, weight and style of
// its texts, though a leaf's label and value are still shrunk to fit, as Mermaid's are).
// A label on a tile with no fill is in `titleColor` (Mermaid: its `cScaleLabel`, unreadable on a dark
// canvas). The title is centred at the top, 14 points, in `titleColor`.
//
// Text is measured once at its starting size: a leaf's label shrinks in proportion (Mermaid measures
// again at each size, one point at a time), and a section's name is cut to the longest start that
// fits with `...`, found by halving.
//
// Adaptive, for a bounded width the drawing does not fit at readable size (section names 12 points):
// the treemap is laid out as wide as the width class allows, and as much taller as keeps its area
// (at most four times as tall as wide, at least Mermaid's height), so every tile keeps its size for
// its text (Adaptations.fitChart).

enum TreemapScene {
    /// The `cScale` colours Mermaid's scales cycle through.
    static let slots = 12

    private static let header = 25.0
    private static let titleHeightValue = 30.0
    private static let titleSize = 14.0
    private static let sectionLabelSize = 12.0
    private static let sectionValueSize = 10.0
    private static let sectionLabelX = 6.0
    private static let sectionValueRight = 10.0
    private static let sectionStroke = 2.0
    private static let leafStroke = 3.0
    private static let valueScale = 0.6
    private static let ellipsis = "..."

    /// The fill and outline opacities Mermaid draws with.
    private static let sectionFillAlpha = 153
    private static let sectionStrokeAlpha = 102
    private static let leafFillAlpha = 77

    /// The most a drawing is taller than wide when laid out for a width class.
    private static let maxAspect = 4.0

    static func sectionFill(_ k: Int) -> String { "treemapSectionFill" + String(k) }

    static func sectionStroke(_ k: Int) -> String { "treemapSectionStroke" + String(k) }

    static func leafFill(_ k: Int) -> String { "treemapLeafFill" + String(k) }

    static func leafStroke(_ k: Int) -> String { "cScale" + String(k) }

    static func label(_ k: Int) -> String { "cScaleLabel" + String(k) }

    /// The tokens a treemap scene derives from other colours: each slot's section fill (`cScale` at
    /// 0.6), section outline (`cScalePeer` at 0.4) and leaf fill (`cScale` at 0.3).
    /// `ResolvedColors.scenePalette` derives them again when a view resolves host colours.
    static func derived(_ resolved: ResolvedColors, _ base: Palette) -> [PaletteEntry] {
        var out: [PaletteEntry] = []
        out.reserveCapacity(slots * 3)
        for k in 0..<slots {
            let c = resolved.color("cScale" + String(k)) ?? base.color("cScale" + String(k)) ?? Rgba(0, 0, 0, 0xff)
            let peer = resolved.color("cScalePeer" + String(k)) ?? c
            out.append(PaletteEntry(sectionFill(k), faded(c, sectionFillAlpha)))
            out.append(PaletteEntry(sectionStroke(k), faded(peer, sectionStrokeAlpha)))
            out.append(PaletteEntry(leafFill(k), faded(c, leafFillAlpha)))
        }
        return out
    }

    private static func faded(_ c: Rgba, _ alpha: Int) -> Rgba { Rgba(c.red, c.green, c.blue, (c.alpha * alpha + 127) / 255) }

    /// `theme`'s palette for `dark` with the treemap tokens added, resolved with `source` overrides.
    private static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        var entries: [PaletteEntry] = []
        entries.reserveCapacity(base.entries.count + slots * 5)
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        for k in 0..<slots {
            entries.append(PaletteEntry(leafStroke(k), resolved.color(leafStroke(k)) ?? Rgba(0, 0, 0, 0xff)))
            entries.append(PaletteEntry(label(k), resolved.color(label(k)) ?? Rgba(0, 0, 0, 0xff)))
        }
        entries.append(contentsOf: derived(resolved, Palette(entries)))
        return Palette(entries)
    }

    private struct MeasurerFailed: Error {}

    static func scene(
        _ model: TreemapModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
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

    /// The box d3 lays the tiles out in: Mermaid's, or for a width class it does not fit, one as wide as the class.
    private struct Frame {
        let width: Double
        let height: Double
        let fitted: Bool
    }

    /// The box to lay out in and its layout: Mermaid's, unless adaptive at a bounded width that the
    /// tiles as authored (Mermaid's view box, without the title) do not fit at readable size: then as
    /// wide as the width class allows (the tiles' margins kept), as tall as keeps the area.
    private static func frame(_ model: TreemapModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> (Frame, TreemapLayout) {
        let s = model.settings
        let w = s.width
        let h = s.height
        let authored = TreemapLayout(model, w, h, s.padding)
        let budget = viewport.budget(sectionLabelSize)
        if policy != .adaptive || budget == Double.infinity { return (Frame(width: w, height: h, fitted: false), authored) }
        guard let b = tileBounds(authored, 0.0) else { return (Frame(width: w, height: h, fitted: false), authored) }
        let drawn = b[2] - b[0] + 2.0 * s.diagramPadding
        if !(drawn > budget) { return (Frame(width: w, height: h, fitted: false), authored) }
        var fitted = budget - drawn + w
        if fitted < minFitted { fitted = minFitted }
        var tall = w * h / fitted
        if tall > maxAspect * fitted { tall = maxAspect * fitted }
        if tall < h { tall = h }
        return (Frame(width: fitted, height: tall, fitted: true), TreemapLayout(model, fitted, tall, s.padding))
    }

    /// The extent of what `layout` draws with an area, as a browser's getBBox measures Mermaid's
    /// drawing (the hidden root and rectangles of no area left out), `titleHeight` lower: left, top,
    /// right, bottom; nil for none.
    private static func tileBounds(_ layout: TreemapLayout, _ titleHeight: Double) -> [Double]? {
        var minX = Double.infinity
        var minY = Double.infinity
        var maxX = -Double.infinity
        var maxY = -Double.infinity
        for i in 0..<layout.count {
            if i == 0 && layout.hasChildren(0) { continue }
            if !shows(layout, i) { continue }
            if layout.x0[i] < minX { minX = layout.x0[i] }
            if layout.x1[i] > maxX { maxX = layout.x1[i] }
            if layout.y0[i] + titleHeight < minY { minY = layout.y0[i] + titleHeight }
            if layout.y1[i] + titleHeight > maxY { maxY = layout.y1[i] + titleHeight }
        }
        return minX == Double.infinity ? nil : [minX, minY, maxX, maxY]
    }

    /// Whether tile `i` is drawn: it has an area, at a finite place. Values near the largest double, or
    /// past it (Infinity), overflow d3's arithmetic and leave tiles at infinite or NaN places, which
    /// Mermaid draws where nothing shows.
    private static func shows(_ layout: TreemapLayout, _ i: Int) -> Bool {
        layout.x1[i] > layout.x0[i] && layout.y1[i] > layout.y0[i] && layout.x0[i].isFinite && layout.x1[i].isFinite
            && layout.y0[i].isFinite && layout.y1[i].isFinite
    }

    /// The narrowest box the adaptive layout uses.
    private static let minFitted = 100.0

    /// The section and leaf sizes Mermaid picks by how many leaves there are.
    private struct LeafSizes {
        let label: Double
        let value: Double
        let minLabel: Double
        let minValue: Double
        let padding: Double
        let threshold: Double
        let spacing: Double
        let complex: Bool

        init(_ complex: Bool) {
            label = complex ? 16.0 : 38.0
            value = complex ? 14.0 : 28.0
            minLabel = complex ? 4.0 : 8.0
            minValue = complex ? 4.0 : 6.0
            padding = complex ? 2.0 : 4.0
            threshold = complex ? 8.0 : 10.0
            spacing = complex ? 1.0 : 2.0
            self.complex = complex
        }
    }

    private static func build(
        _ model: TreemapModel, _ measurer: any TextMeasurer, _ fallback: Bool, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy
    ) throws -> Scene? {
        let s = model.settings
        let count = model.nodes.count
        if !control.charge(count * 4 + 8) { return nil }
        let (frame, layout) = frame(model, viewport, policy)
        let values = TreemapValues.of(s.valueFormat)
        let title = model.drawnTitle ?? ""
        let titleHeight = title.isEmpty ? 0.0 : titleHeightValue

        let colors = TreemapColors(model, layout)
        let sections = colors.sections
        let leaves = colors.leaves
        let fillSlot = colors.fill
        let labelSlot = colors.label
        let sizes = LeafSizes(leaves.count > 20)

        var styles = [ResolvedStyle?](repeating: nil, count: layout.count)
        let checks = StyleChecks(control)
        let cache = StyleListCache(checks)
        for k in 0..<count {
            let list = model.nodes[k].styles
            if list.isEmpty { continue }
            if !checks.read(list.count) { return nil }
            styles[k + 1] = cache.resolve(list)
        }

        // The first batch: the title, each section's name and value, each leaf's label and value at its starting size.
        var requests: [TextRequest] = []
        let titleAt = requests.count
        requests.append(TextRequest(title, size: titleSize))
        var labelAt = [Int](repeating: -1, count: layout.count)
        var valueAt = [Int](repeating: -1, count: layout.count)
        var valueText = [String?](repeating: nil, count: layout.count)
        for i in sections {
            if i == 0 { continue }
            let st = styles[i]
            labelAt[i] = requests.count
            requests.append(styled(display(model, i), st?.fontSize ?? sectionLabelSize, st?.fontWeight ?? 700, st?.italic == true))
            if s.showValues {
                valueText[i] = valueOf(values, layout.value[i])
                valueAt[i] = requests.count
                // Italic, as Mermaid draws it; a class's size, weight and style apply over that.
                requests.append(styled(valueText[i] ?? "", st?.fontSize ?? sectionValueSize, st?.fontWeight ?? 400, st?.italic ?? true))
            }
        }
        for i in leaves {
            let st = styles[i]
            labelAt[i] = requests.count
            requests.append(styled(display(model, i), st?.fontSize ?? sizes.label, st?.fontWeight ?? 400, st?.italic == true))
            if s.showValues {
                valueText[i] = valueOf(values, layout.value[i])
                valueAt[i] = requests.count
                requests.append(styled(valueText[i] ?? "", sizes.value, st?.fontWeight ?? 400, st?.italic == true))
            }
        }
        if !control.charge(requests.count) { return nil }
        guard let first = Planner.measureOnce(measurer, requests), first.count == requests.count else { throw MeasurerFailed() }
        var rounds = 1

        // Sections: the name cut to fit beside the value, and within the header's clip (its width less
        // 12); nothing for a section shorter than its header, whose header Mermaid draws over the tiles
        // below it.
        var sectionText = [String?](repeating: nil, count: layout.count)
        var headerShown = [Bool](repeating: false, count: layout.count)
        var pending: [Int] = []
        var avail = [Double](repeating: 0.0, count: layout.count)
        for i in sections {
            if i == 0 { continue }
            let w = layout.x1[i] - layout.x0[i]
            if layout.y1[i] - layout.y0[i] < header || !shows(layout, i) { continue }
            headerShown[i] = true
            let space = s.showValues && layout.value[i] != 0.0 && !layout.value[i].isNaN
                ? w - sectionValueRight - 30.0 - 10.0 - sectionLabelX
                : w - sectionLabelX - 6.0
            var room = space > 15.0 ? space : 15.0
            if room > w - 2.0 * sectionLabelX { room = w - 2.0 * sectionLabelX }
            avail[i] = room
            let full = requests[labelAt[i]].text
            sectionText[i] = full
            if first[labelAt[i]].width > avail[i] { pending.append(i) }
        }
        if !pending.isEmpty {
            guard let r = try cutNames(pending, requests, labelAt, avail, &sectionText, measurer, control) else { return nil }
            rounds += r
        }

        // Leaves: Mermaid's sizes, from the first measurement in proportion.
        var leafSize = [Double](repeating: 0.0, count: layout.count)
        var leafShown = [Bool](repeating: false, count: layout.count)
        var valueSize = [Double](repeating: 0.0, count: layout.count)
        var valueShown = [Bool](repeating: false, count: layout.count)
        for i in leaves {
            let w = layout.x1[i] - layout.x0[i]
            let h = layout.y1[i] - layout.y0[i]
            let base = requests[labelAt[i]].size
            let measured = first[labelAt[i]].width
            // Heights are the text boxes' (the line height), where Mermaid's checks take the font size.
            let tall = first[labelAt[i]].height / base
            // Mermaid leaves room for a value below the label even with `showValues: false`, where none
            // is drawn: its line is then taken as tall as the label's, for its size.
            let valueBase = s.showValues ? requests[valueAt[i]].size : 1.0
            let valueTall = s.showValues ? first[valueAt[i]].height / valueBase : tall
            let availW = w - 2.0 * sizes.padding
            let availH = h - 2.0 * sizes.padding
            // A tile with no place has no label either (Mermaid draws it where nothing shows).
            if !shows(layout, i) || availW < sizes.threshold || availH < sizes.threshold { continue }
            // Width: a point smaller at a time while too wide.
            var size = base
            while measured * size / base > availW && size > sizes.minLabel { size -= 1.0 }
            // Height: the label and its value below it.
            var prospective = valueFontSize(size, sizes)
            var combined = size * tall + sizes.spacing + prospective * valueTall
            while combined > availH && size > sizes.minLabel {
                size -= 1.0
                prospective = valueFontSize(size, sizes)
                if prospective < sizes.minValue && size == sizes.minLabel { break }
                combined = size * tall + sizes.spacing + prospective * valueTall
            }
            let width = measured * size / base
            let shown = sizes.complex
                ? !(size < sizes.minLabel || availH < sizes.minLabel || availH < size * tall)
                : !(width > availW || size < sizes.minLabel || availH < size * tall)
            if !shown || display(model, i).isEmpty { continue }
            leafShown[i] = true
            leafSize[i] = size
            if !s.showValues { continue }
            let vs = valueFontSize(size, sizes)
            let top = h / 2.0 + size * tall / 2.0 + sizes.spacing
            let vw = first[valueAt[i]].width * vs / valueBase
            if vw > availW || top + vs * valueTall > h - 4.0 || vs < sizes.minValue || (valueText[i] ?? "").isEmpty { continue }
            valueShown[i] = true
            valueSize[i] = vs
        }

        // The second batch: what is drawn, at its size.
        var drawn: [TextRequest] = []
        var drawnLabel = [Int](repeating: -1, count: layout.count)
        var drawnValue = [Int](repeating: -1, count: layout.count)
        for i in sections {
            if i == 0 { continue }
            let text = sectionText[i] ?? ""
            if !text.isEmpty {
                drawnLabel[i] = drawn.count
                drawn.append(like(requests[labelAt[i]], text))
            }
            if s.showValues && headerShown[i] && !(valueText[i] ?? "").isEmpty {
                drawnValue[i] = drawn.count
                drawn.append(requests[valueAt[i]])
            }
        }
        for i in leaves {
            let st = styles[i]
            if leafShown[i] {
                drawnLabel[i] = drawn.count
                drawn.append(styled(display(model, i), leafSize[i], st?.fontWeight ?? 400, st?.italic == true))
            }
            if valueShown[i] {
                drawnValue[i] = drawn.count
                drawn.append(styled(valueText[i] ?? "", valueSize[i], st?.fontWeight ?? 400, st?.italic == true))
            }
        }
        if !control.charge(drawn.count) { return nil }
        guard let measured = Planner.measureOnce(measurer, drawn), measured.count == drawn.count else { throw MeasurerFailed() }
        rounds += 1

        // Mermaid's view box: the title and the tiles that show, with diagramPadding around.
        let titleMeasure = first[titleAt]
        let bounds = viewBox(layout, frame.width, title, titleMeasure.width, titleMeasure.height)
        let minX = bounds[0]
        let minY = bounds[1]
        let maxX = bounds[2]
        let maxY = bounds[3]
        let pad = s.diagramPadding
        let dx = pad - minX
        let dy = pad - minY + titleHeight
        let sceneWidth = maxX - minX + 2.0 * pad
        let sceneHeight = maxY - minY + 2.0 * pad

        var ops: [DrawOp] = []
        if !title.isEmpty {
            ops.append(
                .text(
                    SceneText.centered(
                        requests[titleAt], titleMeasure, centerX: frame.width / 2.0 + dx, centerY: titleHeightValue / 2.0 + pad - minY,
                        color: .token(Tokens.titleColor)
                    )
                )
            )
        }
        for i in sections {
            if i == 0 { continue }
            if !control.charge(0) { return nil }
            let k = i - 1
            let st = styles[i]
            let x = layout.x0[i] + dx
            let y = layout.y0[i] + dy
            let w = layout.x1[i] - layout.x0[i]
            let h = layout.y1[i] - layout.y0[i]
            let slot = fillSlot[i]
            let fill: ColorRef? = st?.fill.map { literal($0, sectionFillAlpha) } ?? (slot == 0 ? nil : .token(sectionFill(slot - 1)))
            let strokeColor: ColorRef? = st?.stroke.map { literal($0, sectionStrokeAlpha) } ?? (slot == 0 ? nil : .token(sectionStroke(slot - 1)))
            let stroke = strokeColor.map { Stroke($0, st?.strokeWidth ?? sectionStroke, st?.strokeDash ?? []) }
            var group: [DrawOp] = []
            if shows(layout, i) { group.append(.rect(DrawOp.Rect(x, y, w, h, 0.0, fill, stroke))) }
            let color: ColorRef = st?.color.map { .literal($0) } ?? labelColor(fill, labelSlot[i])
            if drawnLabel[i] >= 0 {
                let m = measured[drawnLabel[i]]
                group.append(
                    .text(
                        SceneText.placed(
                            drawn[drawnLabel[i]], m, left: x + sectionLabelX, top: y + header / 2.0 - m.height / 2.0, width: m.width, align: .left,
                            color: color
                        )
                    )
                )
            }
            if drawnValue[i] >= 0 {
                let m = measured[drawnValue[i]]
                group.append(
                    .text(
                        SceneText.placed(
                            drawn[drawnValue[i]], m, left: x + w - sectionValueRight - m.width, top: y + header / 2.0 - m.height / 2.0, width: m.width,
                            align: .right, color: color
                        )
                    )
                )
            }
            ops.append(.group(DrawOp.Group(model.nodes[k].elementId, group)))
        }
        for i in leaves {
            if !control.charge(0) { return nil }
            // The root itself, for a treemap with no items: Mermaid's empty, transparent rectangle,
            // which only sizes the drawing.
            if i == 0 { continue }
            let st = styles[i]
            let x = layout.x0[i] + dx
            let y = layout.y0[i] + dy
            let w = layout.x1[i] - layout.x0[i]
            let h = layout.y1[i] - layout.y0[i]
            let slot = fillSlot[i]
            let fill: ColorRef? = st?.fill.map { literal($0, leafFillAlpha) } ?? (slot == 0 ? nil : .token(leafFill(slot - 1)))
            let strokeColor: ColorRef? = st?.stroke.map { .literal($0) } ?? (slot == 0 ? nil : .token(leafStroke(slot - 1)))
            let stroke = strokeColor.map { Stroke($0, st?.strokeWidth ?? leafStroke, st?.strokeDash ?? []) }
            var group: [DrawOp] = []
            if shows(layout, i) { group.append(.rect(DrawOp.Rect(x, y, w, h, 0.0, fill, stroke))) }
            let color: ColorRef = st?.color.map { .literal($0) } ?? labelColor(fill, labelSlot[i])
            if drawnLabel[i] >= 0 {
                group.append(
                    .text(SceneText.centered(drawn[drawnLabel[i]], measured[drawnLabel[i]], centerX: x + w / 2.0, centerY: y + h / 2.0, color: color))
                )
            }
            if drawnValue[i] >= 0 {
                let m = measured[drawnValue[i]]
                let top = h / 2.0 + measured[drawnLabel[i]].height / 2.0 + sizes.spacing
                group.append(
                    .text(SceneText.placed(drawn[drawnValue[i]], m, left: x + w / 2.0 - m.width / 2.0, top: y + top, width: m.width, align: .center, color: color))
                )
            }
            ops.append(.group(DrawOp.Group(model.nodes[i - 1].elementId, group)))
        }

        // The elements, in source order. A tile of no area may lie where d3's paddings put it, past its
        // section: its box is kept inside its section's (and the drawing's).
        var elements: [SceneElement] = []
        elements.reserveCapacity(count)
        var boxes = [Box?](repeating: nil, count: count)
        let drawing = Box(pad, pad, maxX - minX, maxY - minY)
        for k in 0..<count {
            if !control.charge(0) { return nil }
            let i = k + 1
            let node = model.nodes[k]
            let outer = node.parent < 0 ? drawing : boxes[node.parent] ?? drawing
            let box = clamp(Box(layout.x0[i] + dx, layout.y0[i] + dy, layout.x1[i] - layout.x0[i], layout.y1[i] - layout.y0[i]), outer)
            boxes[k] = box
            let kind: ElementKind = node.isLeaf ? .node : .cluster
            let name = LabelText.oneLine(node.name)
            let v = valueText[i]
            let spoken = (v ?? "").isEmpty ? name : name + ", " + (v ?? "")
            let parent = node.parent < 0 ? nil : model.nodes[node.parent].elementId
            elements.append(SceneElement(node.elementId, kind, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, spoken, k, parent, node.range))
        }

        var source: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source, control)
        let dark = palette(theme, true, source, control)
        let budget = viewport.budget(sectionLabelSize)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || sceneWidth <= budget
        let fitScale = viewport.widthClass.isBounded && sceneWidth > viewport.widthClass.floor ? viewport.widthClass.floor / sceneWidth : 1.0
        let report = AdaptationReport(
            frame.fitted ? [Adaptations.fitChart] : [], fallback, policy, widthClass, nil, nil, 0, fits, sectionLabelSize * fitScale, rounds, 1, .none
        )
        return Scene(
            sceneWidth, sceneHeight, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.drawnTitle,
            accessibilityDescription: model.accDescr, sourceTheme: source
        )
    }

    /// `b` inside `outer`: each edge that lies past it moved onto it, and one that is NaN (a tile an
    /// infinite value left with no place) onto its near side.
    private static func clamp(_ b: Box, _ outer: Box) -> Box {
        let ox1 = outer.x + outer.width
        let oy1 = outer.y + outer.height
        var x0 = b.x
        var y0 = b.y
        var x1 = b.x + b.width
        var y1 = b.y + b.height
        if !(x0 >= outer.x) { x0 = outer.x }
        if x0 > ox1 { x0 = ox1 }
        if !(y0 >= outer.y) { y0 = outer.y }
        if y0 > oy1 { y0 = oy1 }
        if !(x1 >= x0) { x1 = x0 }
        if x1 > ox1 { x1 = ox1 }
        if !(y1 >= y0) { y1 = y0 }
        if y1 > oy1 { y1 = oy1 }
        if x0 == b.x && y0 == b.y && x1 == b.x + b.width && y1 == b.y + b.height { return b }
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    /// Mermaid's view box before its padding, in the layout's coordinates (the tiles below the title):
    /// the title (`titleWidth` by `titleHeight`, centred on `width`) and the tiles that show; left, top,
    /// right, bottom, all 0 for nothing.
    private static func viewBox(_ layout: TreemapLayout, _ width: Double, _ title: String, _ titleWidth: Double, _ titleHeight: Double) -> [Double] {
        let shift = title.isEmpty ? 0.0 : titleHeightValue
        let b = tileBounds(layout, shift)
        if title.isEmpty { return b ?? [0.0, 0.0, 0.0, 0.0] }
        let t = [
            width / 2.0 - titleWidth / 2.0, titleHeightValue / 2.0 - titleHeight / 2.0,
            width / 2.0 + titleWidth / 2.0, titleHeightValue / 2.0 + titleHeight / 2.0,
        ]
        guard let b else { return t }
        return [t[0] < b[0] ? t[0] : b[0], t[1] < b[1] ? t[1] : b[1], t[2] > b[2] ? t[2] : b[2], t[3] > b[3] ? t[3] : b[3]]
    }

    /// Mermaid's value text: `valueFormat` of a value that is not 0, else nothing.
    static func valueOf(_ values: TreemapValues, _ v: Double) -> String { v != 0.0 && !v.isNaN ? values.text(v) : "" }

    /// The size of a leaf's value below a label of `size`: 0.6 of it, rounded, within the value's sizes.
    private static func valueFontSize(_ size: Double, _ sizes: LeafSizes) -> Double {
        var v = Js.round(size * valueScale)
        if v > sizes.value { v = sizes.value }
        if v < sizes.minValue { v = sizes.minValue }
        return v
    }

    /// Node `i`'s name (`i` is the layout's index, 0 the root's empty one).
    static func nameOf(_ model: TreemapModel, _ i: Int) -> String { i == 0 ? "" : model.nodes[i - 1].name }

    /// Node `i`'s name as SVG shows it: runs of white space as one space.
    private static func display(_ model: TreemapModel, _ i: Int) -> String { LabelText.displayText(nameOf(model, i)) }

    /// `text` at `size` in `weight`, italic when `italic` (one span over it all).
    private static func styled(_ text: String, _ size: Double, _ weight: Int, _ italic: Bool) -> TextRequest {
        TextRequest(text, size: size, weight: weight, spans: Planner.labelSpans(text, [], weight, italic))
    }

    /// `text` in `full`'s size, weight and style.
    private static func like(_ full: TextRequest, _ text: String) -> TextRequest { styled(text, full.size, full.weight, !full.spans.isEmpty) }

    private static func literal(_ c: Rgba, _ alpha: Int) -> ColorRef { .literal(faded(c, alpha)) }

    /// A label's colour: its slot's `cScaleLabel`, or on a tile with no fill (the root's transparent
    /// slot: a top-level leaf, or a name the fill scale cycles back to) `titleColor`, the canvas's text
    /// colour, where Mermaid keeps `cScaleLabel` (dark ink on a dark canvas).
    private static func labelColor(_ fill: ColorRef?, _ slot: Int) -> ColorRef { fill == nil ? .token(Tokens.titleColor) : .token(label(slot)) }

    /// Each of `pending`'s names cut to the longest start that, with `...`, is no wider than its room
    /// (Mermaid's loop, found by halving: a batch a round), or `...` alone, or nothing. The measuring
    /// rounds, or nil when the control says stop.
    private static func cutNames(
        _ pending: [Int], _ requests: [TextRequest], _ labelAt: [Int], _ avail: [Double], _ out: inout [String?], _ measurer: any TextMeasurer,
        _ control: Control
    ) throws -> Int? {
        var lo = [Int](repeating: 0, count: pending.count)
        var hi = [Int](repeating: 0, count: pending.count)
        var texts: [[UInt16]] = []
        for j in pending.indices {
            let units = Array(requests[labelAt[pending[j]]].text.utf16)
            texts.append(units)
            lo[j] = 0
            hi[j] = units.count - 1
        }
        var rounds = 0
        while true {
            var batch: [TextRequest] = []
            var which: [Int] = []
            var mids: [Int] = []
            for j in pending.indices {
                if lo[j] >= hi[j] { continue }
                let full = requests[labelAt[pending[j]]]
                let mid = cutAt(texts[j], (lo[j] + hi[j] + 1) / 2)
                if mid <= lo[j] {
                    hi[j] = lo[j]
                    continue
                }
                batch.append(like(full, utf16String(texts[j][0..<mid]) + ellipsis))
                which.append(j)
                mids.append(mid)
            }
            if batch.isEmpty { break }
            if !control.charge(batch.count) { return nil }
            guard let m = Planner.measureOnce(measurer, batch), m.count == batch.count else { throw MeasurerFailed() }
            rounds += 1
            for b in batch.indices {
                let j = which[b]
                if m[b].width <= avail[pending[j]] { lo[j] = mids[b] } else { hi[j] = mids[b] - 1 }
            }
        }
        // `...` alone where no start fits: shown when it fits.
        var alone: [TextRequest] = []
        var aloneOf: [Int] = []
        for j in pending.indices {
            let full = requests[labelAt[pending[j]]]
            if lo[j] > 0 {
                out[pending[j]] = utf16String(texts[j][0..<lo[j]]) + ellipsis
            } else {
                alone.append(like(full, ellipsis))
                aloneOf.append(j)
            }
        }
        if !alone.isEmpty {
            if !control.charge(alone.count) { return nil }
            guard let m = Planner.measureOnce(measurer, alone), m.count == alone.count else { throw MeasurerFailed() }
            rounds += 1
            for b in alone.indices {
                let i = pending[aloneOf[b]]
                out[i] = m[b].width <= avail[i] ? ellipsis : ""
            }
        }
        return rounds
    }

    /// `k`, or one less where `k` would split a surrogate pair of `s`.
    private static func cutAt(_ s: [UInt16], _ k: Int) -> Int {
        k > 0 && k < s.count && UTF16.isLeadSurrogate(s[k - 1]) && UTF16.isTrailSurrogate(s[k]) ? k - 1 : k
    }

    /// `EstimatedSize.of` for `model`: Mermaid's view box for the tiles as laid out (as authored, or for
    /// the width class), with the title an average 0.6 em a character.
    static func estimate(_ model: TreemapModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let (frame, layout) = frame(model, viewport, policy)
        let title = model.drawnTitle ?? ""
        let b = viewBox(layout, frame.width, title, Double(title.utf16.count) * titleSize * 0.6, titleSize * 1.25)
        let pad = model.settings.diagramPadding
        return EstimatedSize(width: b[2] - b[0] + 2.0 * pad, height: b[3] - b[1] + 2.0 * pad)
    }
}

/// What Mermaid's treemap renderer draws in which order and colour slot, for `layout` of `model`: the
/// `sections` (nodes with children, breadth first, the hidden root first), the `leaves` (d3's order), and
/// each node's `fill` slot (0 for `transparent`, k + 1 for `cScale<k>`: a section's by its name, a leaf's
/// its parent's) and `label` slot (`cScaleLabel<k>`, by its own name). The slots are d3's ordinal
/// scales: a slot per name in the order first asked (the sections' fills, then the sections' labels, then
/// the leaves'), cycling.
struct TreemapColors {
    let sections: [Int]
    let leaves: [Int]
    let fill: [Int]
    let label: [Int]

    init(_ model: TreemapModel, _ layout: TreemapLayout) {
        leaves = layout.leaves()
        var sections: [Int] = []
        for i in layout.breadthFirst() where layout.hasChildren(i) { sections.append(i) }
        self.sections = sections
        var fill = [Int](repeating: 0, count: layout.count)
        var label = [Int](repeating: 0, count: layout.count)
        var fills = Slots(TreemapScene.slots + 1)
        for i in sections { fill[i] = fills.of(TreemapScene.nameOf(model, i)) }
        for i in leaves {
            let p = layout.parent[i]
            fill[i] = p >= 0 ? fill[p] : fills.of(TreemapScene.nameOf(model, i))
        }
        var labels = Slots(TreemapScene.slots)
        for i in sections where i != 0 { label[i] = labels.of(TreemapScene.nameOf(model, i)) }
        for i in leaves { label[i] = labels.of(TreemapScene.nameOf(model, i)) }
        self.fill = fill
        self.label = label
    }

    /// A d3 ordinal scale's domain: a slot per name, in the order first asked, modulo `size`.
    private struct Slots {
        private let size: Int
        private var seen: [[UInt16]: Int] = [:] // lookup only, never iterated

        init(_ size: Int) { self.size = size }

        mutating func of(_ name: String) -> Int {
            let key = Array(name.utf16)
            let k: Int
            if let found = seen[key] {
                k = found
            } else {
                k = seen.count
                seen[key] = k
            }
            return k % size
        }
    }
}

/// Mermaid's treemap value text: `valueFormat` (`,` when empty) as its renderer reads it: `$0,0` is `$`
/// then `,`; another that starts with `$` and holds a `,` is `$` then `,` with its first `.digits`; one
/// that starts with `$` is `$` then the rest; anything else d3's own. Where d3 cannot read the
/// specifier, Mermaid formats with `,`.
final class TreemapValues {
    private let dollar: Bool
    private let format: D3Format

    private init(_ dollar: Bool, _ format: D3Format) {
        self.dollar = dollar
        self.format = format
    }

    /// `value` as Mermaid writes it.
    func text(_ value: Double) -> String { (dollar ? "$" : "") + format.format(value) }

    static func of(_ spec: String) -> TreemapValues {
        if let v = read(spec) { return v }
        // parity: `,` is always a specifier d3 reads.
        return TreemapValues(false, D3Format.parse(",")!)
    }

    /// Why merfolk does not format with `spec` as written (d3 cannot read what Mermaid hands it), for
    /// an `MF2008` information; nil when it does. After a `$` the rest is formatted as each value is
    /// drawn, outside Mermaid's `try`, so its render fails there.
    static func problem(_ spec: String) -> String? {
        if read(spec) != nil { return nil }
        if spec.utf16HasPrefix("$") {
            return "d3 cannot read '\(spec.utf16DropFirst(1))' as a format, so Mermaid's render fails; merfolk formats the values with ','"
        }
        return "d3 cannot read '\(spec)' as a format, so Mermaid formats the values with ','"
    }

    private static func read(_ spec: String) -> TreemapValues? {
        let s = spec.isEmpty ? "," : spec
        let units = Array(s.utf16)
        if s.utf16Equal("$0,0") { return D3Format.parse(",").map { TreemapValues(true, $0) } }
        if s.utf16HasPrefix("$") && units.contains(ch(",")) {
            // `/\.\d+/`: the first point followed by digits, with all of them.
            var precision = ""
            var i = 0
            while i < units.count {
                if units[i] == ch(".") {
                    var e = i + 1
                    while e < units.count && units[e] >= ch("0") && units[e] <= ch("9") { e += 1 }
                    if e > i + 1 {
                        precision = utf16String(units[i..<e])
                        break
                    }
                }
                i += 1
            }
            return D3Format.parse("," + precision).map { TreemapValues(true, $0) }
        }
        if s.utf16HasPrefix("$") { return D3Format.parse(s.utf16DropFirst(1)).map { TreemapValues(true, $0) } }
        return D3Format.parse(s).map { TreemapValues(false, $0) }
    }
}
