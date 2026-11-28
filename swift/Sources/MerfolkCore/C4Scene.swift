// The C4 diagram's layout and scene: internal. Port changes line by line to C4Scene.kt.
// Arithmetic and square roots only (tools/check-float-ops.sh).
//
// As authored, the geometry is Mermaid 12.2.0's C4 renderer (diagrams/c4/c4Renderer.ts, svgDraw.ts and
// c4ShapeAdapter.ts, with the shared shapes it draws elements with: rendering-elements/shapes/
// roundedRect.ts, person.ts, cylinder.ts, tiltedCylinder.ts, subroutine.ts and c4LabelHelper.ts, and
// intersect/intersect-rect.js; MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see
// THIRD_PARTY_NOTICES.md), with its default `c4` settings:
// - The grid: each boundary's elements in rows (`Bounds.insert`: 50 apart, a new row past
//   `c4ShapeInRow` elements or past the width limit, which is the screen's width, 1920, at the top and
//   that over `min(c4BoundaryInRow, boundaries)` inside), then the boundaries inside it, `c4BoundaryInRow`
//   to a row, each pushed down by the height of its own name, type and description; every boundary,
//   the unnamed `global` one too, is measured that way.
// - Elements: Mermaid's shapes for each type (`resolveNodeShape`): a person (a head of 0.23 times the
//   width above a rounded body), a rounded box, a cylinder (databases), a cylinder on its side (queues)
//   or a framed box (`$shape="component"`), at least 216 wide, around a label of the name (bold), the
//   type line (`[Software System]`, `[Container: Node.js]`) and the description, wrapped at the width
//   less 20 each side, 3 apart.
// - Boundaries: a dashed rectangle (solid for deployment nodes) with the name, `[type]` and
//   description centred at its top.
// - Relationships: from where the line between the two centres leaves one shape to where it enters the
//   other (each shape's own intersection; a person's is its outline exactly, where Mermaid uses a
//   polygon of 24 and 12 points a curve, which needs trigonometry), the first straight and the others
//   Mermaid's quadratic curve, written as the cubic with the same points; an arrowhead at the end
//   (`Rel_Back` at the start instead, `BiRel` at both); the label from the middle rightwards, the
//   technology in brackets under it.
// - The canvas: Mermaid's viewBox, 60 taller with a title, which is drawn where Mermaid puts it, grown
//   on every side to hold what is drawn past it (a text wider than its box, a moved label), with
//   `$offsetX` and `$offsetY` at most the diagram's own width and height.
//
// Adaptive, for a bounded width the authored layout does not fit at readable size
// (Adaptations.wrapRows): the same grid with the width limit at the width class's floor less the
// margins each nesting level adds, one boundary to a row, the margins 12 instead of 50, each element at
// most as wide as its level leaves, boundary texts wrapped at their room and the elements below them
// (the box at least as wide as its texts), relationship labels centred on their lines, wrapped, on a
// patch of the page's colour and moved along the line to where they cover no element's or boundary's
// text. A layout that is still too wide (very deep nesting) is drawn anyway, for the view to pan.

enum C4Scene {
    // Mermaid 12.2.0's `c4` defaults and the fonts its styles give.
    private static let screen = 1920.0
    private static let nameSize = 14.0
    private static let typeSize = 10.5 // 0.75em
    private static let descrSize = 11.48 // 0.82em
    private static let sectionGap = 3.0
    private static let minWrap = 32.0
    private static let boundarySize = 16.0 // boundaryFontSize + 2, bold
    private static let boundaryTypeSize = 14.0
    private static let boundaryDescrSize = 12.0
    private static let messageSize = 12.0
    private static let titleSize = 16.0
    private static let titleRoom = 60.0
    private static let elementStroke = 2.0
    private static let corner = 12.0
    private static let boundaryCorner = 2.5
    private static let frame = 8.0
    private static let kappa = 0.5522847498307936

    // The adaptive layout's margins.
    private static let tight = 12.0
    private static let minElement = 120.0

    // Element forms.
    private static let rounded = 0
    private static let person = 1
    private static let cylinder = 2
    private static let queue = 3
    private static let framed = 4

    /// The theme tokens a C4 scene adds to the palettes.
    static let boundaryStroke = "c4BoundaryStroke"
    static let boundaryText = "c4BoundaryText"
    static let relLine = "c4RelLine"
    static let relText = "c4RelText"
    static let arrowToken = "c4Arrow"
    static let titleText = "c4TitleText"

    private static let grey = Rgba(0x44, 0x44, 0x44, 0xff)
    private static let black = Rgba(0x00, 0x00, 0x00, 0xff)
    private static let white = Rgba(0xff, 0xff, 0xff, 0xff)

    /// The C4 tokens: Mermaid's own colours in the light scheme (`#444444` for boundaries and
    /// relationships, black arrowheads, the title in `textColor`); in the dark scheme, where Mermaid draws
    /// the same `#444444` on the dark page, the dark theme's `lineColor` and `textColor`.
    /// `ResolvedColors.scenePalette` derives them again when a view resolves host colours.
    static func derived(_ resolved: ResolvedColors, _ dark: Bool) -> [PaletteEntry] {
        let text = resolved.color("textColor") ?? black
        if !dark {
            return [
                PaletteEntry(boundaryStroke, grey), PaletteEntry(boundaryText, grey), PaletteEntry(relLine, grey),
                PaletteEntry(relText, grey), PaletteEntry(arrowToken, black), PaletteEntry(titleText, text),
            ]
        }
        let line = resolved.color("lineColor") ?? grey
        return [
            PaletteEntry(boundaryStroke, line), PaletteEntry(boundaryText, text), PaletteEntry(relLine, line),
            PaletteEntry(relText, text), PaletteEntry(arrowToken, line), PaletteEntry(titleText, text),
        ]
    }

    /// `theme`'s palette for `dark` with the C4 tokens added, resolved with `source` overrides.
    static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride]) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.resolve(dark, [], source)
        var entries: [PaletteEntry] = []
        for e in base.entries { entries.append(PaletteEntry(e.name, resolved.color(e.name) ?? e.color)) }
        entries.append(contentsOf: derived(resolved, dark))
        return Palette(entries)
    }

    /// Mermaid's `<type>_bg_color` and `<type>_border_color` defaults, by `typeC4Shape`.
    private static func defaultColors(_ kind: String) -> [Rgba]? {
        switch kind {
        case "person": return [rgb(0x08427B), rgb(0x073B6F)]
        case "external_person": return [rgb(0x686868), rgb(0x8A8A8A)]
        case "system", "system_db", "system_queue": return [rgb(0x1168BD), rgb(0x3C7FC0)]
        case "external_system", "external_system_db", "external_system_queue": return [rgb(0x999999), rgb(0x8A8A8A)]
        case "container", "container_db", "container_queue": return [rgb(0x438DD5), rgb(0x3C7FC0)]
        case "external_container", "external_container_db", "external_container_queue": return [rgb(0xB3B3B3), rgb(0xA6A6A6)]
        case "component", "component_db", "component_queue": return [rgb(0x85BBF0), rgb(0x78A8D8)]
        case "external_component", "external_component_db", "external_component_queue": return [rgb(0xCCCCCC), rgb(0xBFBFBF)]
        default: return nil
        }
    }

    private static func rgb(_ v: Int) -> Rgba { Rgba((v >> 16) & 0xff, (v >> 8) & 0xff, v & 0xff, 0xff) }

    // MARK: What is drawn

    /// The boundaries and elements Mermaid's renderer reaches, in its order: from the boundaries whose
    /// parent is `''` (the `global` one), each boundary's elements, then the boundaries inside it. A
    /// boundary given again inside itself (c4Db finds it by its alias) becomes its own parent, and neither
    /// reaches it. Each boundary is visited once, which only guards: c4Db's aliases are unique, so no
    /// boundary list leads back to a boundary already reached. `boundaries` in drawing order, with
    /// each one's `depth` (the top 0) and `parentOf` (the drawn boundary it is inside, -1 at the top);
    /// `shapes` in drawing order, each with `shapeParent`, the boundary it is in.
    private struct Reach {
        let boundaries: [Int]
        let depth: [Int]
        let parentOf: [Int]
        let shapes: [Int]
        let shapeParent: [Int]
        let children: [[Int]]
        let members: [[Int]]
        let roots: [Int]
    }

    private static func reach(_ model: C4Model) -> Reach {
        let nb = model.boundaries.count
        var aliases: [C4Value?] = []
        var parents: [C4Value?] = []
        for k in 0..<nb {
            aliases.append(model.boundaries[k].field("alias"))
            parents.append(model.boundaries[k].field("parentBoundary"))
        }
        var members = [[Int]](repeating: [], count: nb)
        var children = [[Int]](repeating: [], count: nb)
        var visited = [Bool](repeating: false, count: nb)
        var order: [Int] = []
        var depth = [Int](repeating: 0, count: nb)
        var parentOf = [Int](repeating: -1, count: nb)
        var shapes: [Int] = []
        var shapeParent: [Int] = []
        var roots: [Int] = []
        let empty = C4Value.str("")
        for k in 0..<nb where empty.same(parents[k]) { roots.append(k) }
        // Depth first, in Mermaid's order: a stack of (boundary list, next index).
        var lists: [[Int]] = []
        var next: [Int] = []
        var owners: [Int] = []
        for r in roots { visited[r] = true }
        lists.append(roots)
        next.append(0)
        owners.append(-1)
        while let list = lists.last, let i = next.last, let owner = owners.last {
            let top = lists.count - 1
            if i >= list.count {
                lists.removeLast()
                next.removeLast()
                owners.removeLast()
                continue
            }
            next[top] = i + 1
            let b = list[i]
            order.append(b)
            depth[b] = top
            parentOf[b] = owner
            let alias = aliases[b]
            var mine: [Int] = []
            for s in model.elements.indices {
                if let alias, alias.same(model.elements[s].field("parentBoundary")) {
                    mine.append(s)
                    shapes.append(s)
                    shapeParent.append(b)
                }
            }
            members[b] = mine
            var kids: [Int] = []
            for c in 0..<nb {
                if !visited[c], let alias, alias.same(parents[c]) {
                    visited[c] = true
                    kids.append(c)
                }
            }
            children[b] = kids
            if !kids.isEmpty {
                lists.append(kids)
                next.append(0)
                owners.append(b)
            }
        }
        return Reach(
            boundaries: order, depth: depth, parentOf: parentOf, shapes: shapes, shapeParent: shapeParent, children: children,
            members: members, roots: roots
        )
    }

    /// Whether boundary `k` is Mermaid's `global` one, which is laid out but never drawn.
    private static func isGlobal(_ model: C4Model, _ k: Int) -> Bool { model.boundaries[k].field("alias")?.string == "global" }

    /// The element ids of `model`'s scene, in its element-table order: the elements drawn, the boundaries
    /// drawn (not `global`), then the relationships whose two ends are drawn.
    static func elementIds(_ model: C4Model) -> [String] {
        let r = reach(model)
        var ids: [String] = []
        for s in r.shapes { ids.append(model.elements[s].elementId) }
        for b in r.boundaries where !isGlobal(model, b) { ids.append(model.boundaries[b].elementId) }
        var drawnShapes = [Bool](repeating: false, count: model.elements.count)
        for s in r.shapes { drawnShapes[s] = true }
        var drawnBoundaries = [Bool](repeating: false, count: model.boundaries.count)
        for b in r.boundaries where !isGlobal(model, b) { drawnBoundaries[b] = true }
        for rel in model.rels
        where endIndex(model, rel.field("from"), drawnShapes, drawnBoundaries) != nil && endIndex(model, rel.field("to"), drawnShapes, drawnBoundaries) != nil {
            ids.append(rel.elementId)
        }
        return ids
    }

    /// getC4Shape(alias): the element with `alias`, else the boundary; as an index (elements first,
    /// boundaries after them), or nil when it is not drawn.
    private static func endIndex(_ model: C4Model, _ alias: C4Value?, _ drawnShapes: [Bool], _ drawnBoundaries: [Bool]) -> Int? {
        guard let alias else { return nil }
        for s in model.elements.indices where alias.same(model.elements[s].field("alias")) { return drawnShapes[s] ? s : nil }
        for b in model.boundaries.indices where alias.same(model.boundaries[b].field("alias")) {
            return drawnBoundaries[b] ? model.elements.count + b : nil
        }
        return nil
    }

    // MARK: Texts

    /// A text as Mermaid's SVG shows it: `<br>` breaks lines; a line break in the text is a space.
    private static func shown(_ s: String) -> String {
        var u = Array(s.utf16)
        for k in u.indices where u[k] == ch("\n") { u[k] = ch(" ") }
        return MermaidLexing.breakLines(utf16String(u))
    }

    /// An element's label lines: the name, the type line, the description (each only when not empty).
    private static func sections(_ e: C4Element) -> [String] {
        let kind = Array(e.kind.utf16)
        let ext = Array("external_".utf16)
        var base = kind.starts(with: ext) ? Array(kind[ext.count...]) : kind
        let db = Array("_db".utf16)
        let queue = Array("_queue".utf16)
        if base.count >= db.count && Array(base[(base.count - db.count)...]) == db {
            base = Array(base[..<(base.count - db.count)])
        } else if base.count >= queue.count && Array(base[(base.count - queue.count)...]) == queue {
            base = Array(base[..<(base.count - queue.count)])
        }
        let stereotype: String
        switch utf16String(base) {
        case "person": stereotype = "Person"
        case "system": stereotype = "Software System"
        case "container": stereotype = "Container"
        case "component": stereotype = "Component"
        default: stereotype = utf16String(base.map { $0 == ch("_") ? ch(" ") : $0 })
        }
        let techn = e.techn ?? ""
        let type = !techn.isEmpty ? "[" + stereotype + ": " + techn + "]" : "[" + stereotype + "]"
        return [e.label, type, e.descr ?? ""]
    }

    private static func stereotypeName(_ e: C4Element) -> String {
        let s = Array(sections(e)[1].utf16)
        if let colon = s.firstIndex(of: ch(":")) { return utf16String(s[1..<colon]) }
        return s.count >= 2 ? utf16String(s[1..<(s.count - 1)]) : ""
    }

    /// resolveNodeShape: an explicit `$shape` or `$sprite` keyword, then a `$tags` one, then the type.
    private static func form(_ e: C4Element) -> Int {
        if let f = keyword(e.string("shape")) { return f }
        if let f = keyword(e.string("sprite")) { return f }
        if let tags = e.string("tags") {
            for tag in splitCommas(tags) {
                if let f = keyword(MermaidLexing.jsTrim(tag)) { return f }
            }
        }
        let kind = e.kind
        if kind == "person" || kind == "external_person" { return person }
        if kind.utf16HasSuffix("_db") && defaultColors(kind) != nil { return cylinder }
        if kind.utf16HasSuffix("_queue") && defaultColors(kind) != nil { return queue }
        return rounded
    }

    /// JavaScript's `split(',')`.
    private static func splitCommas(_ s: String) -> [String] {
        var out: [String] = []
        var cur: [UInt16] = []
        for c in s.utf16 {
            if c == ch(",") {
                out.append(utf16String(cur))
                cur.removeAll()
            } else {
                cur.append(c)
            }
        }
        out.append(utf16String(cur))
        return out
    }

    /// Mermaid's Structurizr shape keywords, any case (ASCII only: no other letter lower-cases to these).
    private static func keyword(_ v: String?) -> Int? {
        guard let v else { return nil }
        var lower: [UInt16] = []
        for c in v.utf16 {
            if c >= 128 { return nil }
            lower.append(c >= ch("A") && c <= ch("Z") ? c + 32 : c)
        }
        switch utf16String(lower) {
        case "person": return person
        case "box", "rounded": return rounded
        case "cylinder", "database", "db": return cylinder
        case "queue", "pipe": return queue
        case "component": return framed
        default: return nil
        }
    }

    /// JavaScript truthiness of a recorded `wrap`.
    private static func truthy(_ v: C4Value?) -> Bool {
        guard let v else { return false }
        switch v.form {
        case .boolean: return v.text == "true"
        case .number: return v.number != 0.0 && !v.number.isNaN
        case .string: return !v.text.isEmpty
        default: return true
        }
    }

    // MARK: Layout

    /// One layout's settings: Mermaid's (as authored) or the adaptive ones.
    private struct Plan {
        let marginX: Double
        let marginY: Double
        let margin: Double
        let padding: Double
        let width: Double
        let nextLinePaddingX: Double
        let shapeInRow: Double
        let boundaryInRow: Double
        let wrapLabels: Bool
        /// Adaptive: the floor width it fits, else 0.
        let fit: Double
    }

    /// Mermaid's Bounds: the box drawn so far and the row being filled (`n…`), NaN for undefined.
    private final class Bounds {
        var startx = Double.nan
        var stopx = Double.nan
        var starty = Double.nan
        var stopy = Double.nan
        var widthLimit = Double.nan
        var nStartx = Double.nan
        var nStopx = Double.nan
        var nStarty = Double.nan
        var nStopy = Double.nan
        var cnt = 0

        func setData(_ sx: Double, _ ex: Double, _ sy: Double, _ ey: Double) {
            startx = sx
            nStartx = sx
            stopx = ex
            nStopx = ex
            starty = sy
            nStarty = sy
            stopy = ey
            nStopy = ey
        }
    }

    private static func minOr(_ old: Double, _ v: Double) -> Double { old.isNaN ? v : v < old ? v : old }

    private static func maxOr(_ old: Double, _ v: Double) -> Double { old.isNaN ? v : v > old ? v : old }

    /// One element's measured shape: its form, size, and its label's block and parts.
    private final class Shape {
        let form: Int
        let width: Double
        let height: Double
        let labelWidth: Double
        let labelHeight: Double
        var x = 0.0
        var y = 0.0

        // The person's head and body; a cylinder's or queue's radii.
        var headRadius = 0.0
        var bodyTop = 0.0
        var bodyHeight = 0.0
        var bodyRadius = 0.0
        var rx = 0.0
        var ry = 0.0

        /// The label block's centre, from the shape's centre.
        var labelDx = 0.0
        var labelDy = 0.0

        init(_ form: Int, _ width: Double, _ height: Double, _ labelWidth: Double, _ labelHeight: Double) {
            self.form = form
            self.width = width
            self.height = height
            self.labelWidth = labelWidth
            self.labelHeight = labelHeight
        }
    }

    private struct Layout {
        let requests: [TextRequest]
        let measured: [TextMeasurement]
        /// Each drawn element's first request (name, type, description), else -1.
        let elementReq: [Int]
        let shapes: [Shape?]
        let boxes: [Box?]
        let textY: [[Double]]
        let boundaryText: [[TextMeasurement]]
        let boundaryRequests: [[TextRequest]]
        let maxX: Double
        let maxY: Double
    }

    /// The element's shape at the measured label (`w` × `h`), as Mermaid's shape functions size it, with
    /// the c4 element width `width` and padding `padding`.
    private static func shapeOf(_ form: Int, _ w: Double, _ h: Double, _ width: Double, _ padding: Double) -> Shape {
        switch form {
        case person:
            var tw = w + padding * 2.0
            if width > tw { tw = width }
            if 100.0 > tw { tw = 100.0 }
            var r = tw * 0.23
            if r < 16.0 { r = 16.0 }
            if r > 56.0 { r = 56.0 }
            let overlap = r * 0.27
            var bodyHeight = h + padding * 2.0
            if 0.0 > bodyHeight { bodyHeight = 0.0 }
            var bodyRadius = tw * 0.177
            if bodyHeight * 0.45 < bodyRadius { bodyRadius = bodyHeight * 0.45 }
            let total = bodyHeight + 2.0 * r - overlap
            let s = Shape(person, tw, total, w, h)
            s.headRadius = r
            s.bodyTop = 2.0 * r - overlap
            s.bodyHeight = bodyHeight
            s.bodyRadius = bodyRadius
            s.labelDy = -total / 2.0 + s.bodyTop + bodyHeight / 2.0
            return s
        case cylinder:
            // classic look: the label padding is the node's.
            var nodeWidth = width - padding
            if nodeWidth < 8.0 { nodeWidth = 8.0 }
            let cw = (nodeWidth > w ? nodeWidth : w) + padding
            let rx = cw / 2.0
            let ry = rx / (2.5 + cw / 50.0)
            let chh = (0.0 > h ? 0.0 : h) + padding + ry
            let s = Shape(cylinder, cw, chh + 2.0 * ry, w, h)
            s.rx = rx
            s.ry = ry
            s.labelDy = padding / 1.5
            return s
        case queue:
            let lp = padding / 2.0
            var nodeWidth = width - lp
            if nodeWidth < 10.0 { nodeWidth = 10.0 }
            let qh = (0.0 > h ? 0.0 : h) + lp
            let ry = qh / 2.0
            let rx = ry / (2.5 + qh / 50.0)
            let qw = (nodeWidth > w ? nodeWidth : w) + rx + lp
            let s = Shape(queue, qw + 2.0 * rx, qh, w, h)
            s.rx = rx
            s.ry = ry
            s.labelDx = -rx
            return s
        case framed:
            var tw = w + 2.0 * frame + padding
            if width > tw { tw = width }
            let th = h + padding
            return Shape(framed, tw, th, w, h)
        default:
            var tw = w + padding * 2.0
            if width > tw { tw = width }
            let th = h + padding * 2.0
            return Shape(rounded, tw, th, w, h)
        }
    }

    /// The element width a nesting `depth` leaves in `plan` (Mermaid's 216 as authored).
    private static func elementWidth(_ plan: Plan, _ depth: Int) -> Double {
        if plan.fit <= 0.0 { return plan.width }
        let room = plan.fit - Double(depth + 3) * (plan.marginX + plan.margin)
        var w = plan.width
        if room < w { w = room }
        if w < minElement { w = minElement }
        return w
    }

    /// The wrap width of an element's label at element width `width`: c4LabelHelper's.
    private static func wrapWidth(_ plan: Plan, _ model: C4Model, _ width: Double, _ form: Int) -> Double {
        if !model.settings.wrap { return Double.infinity }
        // cylinder and tiltedCylinder narrow the node before the label is laid out.
        var node = width
        if form == cylinder {
            node = width - plan.padding
            if node < 8.0 { node = 8.0 }
        } else if form == queue {
            node = width - plan.padding / 2.0
            if node < 10.0 { node = 10.0 }
        }
        var w = node - 2.0 * plan.padding
        if w < minWrap { w = minWrap }
        return w
    }

    private struct MeasurerFailed: Error {}

    private final class Measure {
        private let measurer: any TextMeasurer
        private let control: Control
        var rounds = 0

        init(_ measurer: any TextMeasurer, _ control: Control) {
            self.measurer = measurer
            self.control = control
        }

        func all(_ requests: [TextRequest]) throws -> [TextMeasurement] {
            _ = control.charge(requests.count + 1)
            rounds += 1
            guard let m = Planner.measureOnce(measurer, requests) else { throw MeasurerFailed() }
            return m
        }
    }

    private static let emptyMeasurement = TextMeasurement(width: 0.0, height: 0.0, lines: [], overflowed: false)

    /// Mermaid's drawInsideBoundary, without recursion: each boundary's texts push it down, its elements
    /// go into rows, then the boundaries inside it, then its box is known.
    private static func layout(_ model: C4Model, _ r: Reach, _ plan: Plan, _ measure: Measure, _ control: Control) throws -> Layout? {
        let ne = model.elements.count
        let nb = model.boundaries.count
        // The element width and the boundary width limit depend only on where things are: work them out,
        // then measure everything at once.
        var limit = [Double](repeating: 0.0, count: nb)
        var listLimit: [Int: Double] = [:] // lookup only, never iterated: a child list's limit, by its owner (-1 for the top)
        let topLimit = plan.fit > 0.0 ? plan.fit : screen
        do {
            let n = r.roots.isEmpty ? 1 : r.roots.count
            listLimit[-1] = topLimit / minD(plan.boundaryInRow, Double(n))
        }
        for b in r.boundaries {
            let owner = r.parentOf[b]
            let base = listLimit[owner] ?? topLimit
            limit[b] = plan.fit > 0.0 ? plan.fit - plan.marginX - Double(r.depth[b] + 2) * plan.margin + 1.0 : base
            let kids = r.children[b].count
            if kids > 0 { listLimit[b] = (plan.fit > 0.0 ? plan.fit : base) / minD(plan.boundaryInRow, Double(kids)) }
        }
        var requests: [TextRequest] = []
        var elementReq = [Int](repeating: -1, count: ne)
        var depthOfShape = [Int](repeating: 0, count: ne)
        for k in r.shapes.indices { depthOfShape[r.shapes[k]] = r.depth[r.shapeParent[k]] }
        var forms = [Int](repeating: 0, count: ne)
        for s in r.shapes {
            let e = model.elements[s]
            forms[s] = form(e)
            let wrap = wrapWidth(plan, model, elementWidth(plan, depthOfShape[s]), forms[s])
            let parts = sections(e)
            elementReq[s] = requests.count
            requests.append(TextRequest(shown(parts[0]), size: nameSize, maxWidth: wrap, weight: 700))
            requests.append(TextRequest(shown(parts[1]), size: typeSize, maxWidth: wrap))
            requests.append(TextRequest(shown(parts[2]), size: descrSize, maxWidth: wrap))
        }
        var boundaryReq = [Int](repeating: -1, count: nb)
        for b in r.boundaries {
            let rec = model.boundaries[b]
            let wrap = plan.wrapLabels || (truthy(rec.field("wrap")) && model.settings.wrap)
            let room = !wrap ? Double.infinity : plan.fit > 0.0 ? boundaryRoom(plan, r.depth[b]) : limit[b]
            boundaryReq[b] = requests.count
            let type = rec.type ?? ""
            requests.append(TextRequest(shown(rec.label), size: boundarySize, maxWidth: room, weight: 700))
            requests.append(TextRequest(!type.isEmpty ? shown("[" + type + "]") : "", size: boundaryTypeSize, maxWidth: room))
            requests.append(TextRequest(shown(rec.descr ?? ""), size: boundaryDescrSize, maxWidth: room))
        }
        let measured = try measureSkippingEmpty(measure, requests)
        if control.stopReason != nil { return nil }

        var shapes = [Shape?](repeating: nil, count: ne)
        for s in r.shapes {
            let at = elementReq[s]
            var w = 0.0
            var h = 0.0
            var parts = 0
            for k in 0..<3 {
                let m = measured[at + k]
                if requests[at + k].text.isEmpty { continue }
                if m.width > w { w = m.width }
                h += m.height
                parts += 1
            }
            if parts > 1 { h += sectionGap * Double(parts - 1) }
            shapes[s] = shapeOf(forms[s], w, h, elementWidth(plan, depthOfShape[s]), plan.padding)
        }

        var boxes = [Box?](repeating: nil, count: nb)
        var textY = [[Double]](repeating: [0.0, 0.0, 0.0], count: nb)
        var boundaryText = [[TextMeasurement]](repeating: [], count: nb)
        var boundaryRequests = [[TextRequest]](repeating: [], count: nb)
        let screenBounds = Bounds()
        screenBounds.setData(plan.marginX, plan.marginX, plan.marginY, plan.marginY)
        screenBounds.widthLimit = topLimit
        var maxX = plan.marginX
        var maxY = plan.marginY

        // A frame per boundary list being laid out: its parent's bounds, the list, the next index, and its own bounds.
        var parentStack: [Bounds] = []
        var listStack: [[Int]] = []
        var indexStack: [Int] = []
        var boundsStack: [Bounds] = []
        var enteredStack: [Bool] = []
        do {
            let cb = Bounds()
            cb.widthLimit = listLimit[-1] ?? topLimit
            parentStack.append(screenBounds)
            listStack.append(r.roots)
            indexStack.append(0)
            boundsStack.append(cb)
            enteredStack.append(false)
        }
        while !listStack.isEmpty {
            if !control.charge(1) { return nil }
            let top = listStack.count - 1
            let list = listStack[top]
            let i = indexStack[top]
            if i >= list.count {
                parentStack.removeLast()
                listStack.removeLast()
                indexStack.removeLast()
                boundsStack.removeLast()
                enteredStack.removeLast()
                continue
            }
            let b = list[i]
            let parentBounds = parentStack[top]
            let current = boundsStack[top]
            if !enteredStack[top] {
                enteredStack[top] = true
                // The texts at its top: name 8 down, the type 5 under it, the description 20 under that.
                let at = boundaryReq[b]
                var tm: [TextMeasurement] = []
                var treq: [TextRequest] = []
                for k in 0..<3 {
                    tm.append(measured[at + k])
                    treq.append(requests[at + k])
                }
                boundaryText[b] = tm
                boundaryRequests[b] = treq
                var ys = [0.0, 0.0, 0.0]
                var y = 0.0
                if model.boundaries[b].string("sprite") != nil { y = 48.0 }
                let global = isGlobal(model, b)
                let skipTexts = plan.fit > 0.0 && global
                if !skipTexts {
                    ys[0] = y + 8.0
                    y = ys[0] + tm[0].height
                    if !treq[1].text.isEmpty {
                        ys[1] = y + 5.0
                        y = ys[1] + tm[1].height
                    }
                    if !treq[2].text.isEmpty {
                        ys[2] = y + 20.0
                        y = ys[2] + tm[2].height
                    }
                } else {
                    y = 0.0
                }
                textY[b] = ys
                current.widthLimit = limit[b]
                if i == 0 || Double(i).truncatingRemainder(dividingBy: plan.boundaryInRow) == 0.0 {
                    let x0 = parentBounds.startx + plan.marginX
                    let y0 = plan.fit > 0.0 ? parentBounds.stopy + plan.marginY : parentBounds.stopy + plan.marginY + y
                    current.setData(x0, x0, y0, y0)
                } else {
                    let x0 = current.stopx != current.startx ? current.stopx + plan.marginX : current.startx
                    let y0 = current.starty
                    current.setData(x0, x0, y0, y0)
                }
                if plan.fit > 0.0 {
                    // Adaptive: the texts inside the box's top, the elements below them.
                    current.stopy = current.starty + y
                    current.nStopy = current.stopy
                    current.nStarty = current.starty + y - plan.margin
                }
                // setData leaves the row count alone: a boundary's first row goes on from the last one's.
                let mine = r.members[b]
                if !mine.isEmpty {
                    for s in mine {
                        if let shape = shapes[s] { insert(current, shape, plan) }
                    }
                    current.stopx += plan.margin
                    current.stopy += plan.margin
                }
                let kids = r.children[b]
                if !kids.isEmpty {
                    let cb = Bounds()
                    cb.widthLimit = listLimit[b] ?? current.widthLimit
                    parentStack.append(current)
                    listStack.append(kids)
                    indexStack.append(0)
                    boundsStack.append(cb)
                    enteredStack.append(false)
                }
                continue
            }
            // Back from the boundaries inside it: its box, then its parent grows to hold it.
            if plan.fit > 0.0 && !isGlobal(model, b) {
                // Adaptive: at least as wide as its texts, which are centred on it, and the margins.
                var textWidth = 0.0
                for m in boundaryText[b] where m.width > textWidth { textWidth = m.width }
                if textWidth > 0.0 { current.stopx = maxD(current.stopx, current.startx + textWidth + 2.0 * plan.margin) }
            }
            if !isGlobal(model, b) {
                boxes[b] = Box(current.startx, current.starty, current.stopx - current.startx, current.stopy - current.starty)
            }
            parentBounds.stopy = maxD(current.stopy + plan.margin, parentBounds.stopy)
            parentBounds.stopx = maxD(current.stopx + plan.margin, parentBounds.stopx)
            maxX = maxD(maxX, parentBounds.stopx)
            maxY = maxD(maxY, parentBounds.stopy)
            indexStack[top] = i + 1
            enteredStack[top] = false
        }
        return Layout(
            requests: requests, measured: measured, elementReq: elementReq, shapes: shapes, boxes: boxes, textY: textY,
            boundaryText: boundaryText, boundaryRequests: boundaryRequests, maxX: maxX, maxY: maxY
        )
    }

    /// A boundary's texts' room when adaptive: the floor less its level's margins on both sides.
    private static func boundaryRoom(_ plan: Plan, _ depth: Int) -> Double {
        var room = plan.fit - 2.0 * Double(depth + 1) * plan.marginX - 2.0 * plan.margin
        if room < 80.0 { room = 80.0 }
        return room
    }

    private static func minD(_ a: Double, _ b: Double) -> Double { b < a ? b : a }

    private static func maxD(_ a: Double, _ b: Double) -> Double { b > a ? b : a }

    /// Mermaid's Bounds.insert: the next place in the row, or the start of the next row.
    private static func insert(_ bounds: Bounds, _ s: Shape, _ plan: Plan) {
        bounds.cnt += 1
        let m = plan.margin
        var sx = bounds.nStartx == bounds.nStopx ? bounds.nStopx + m : bounds.nStopx + m * 2.0
        var ex = sx + s.width
        var sy = bounds.nStarty + m * 2.0
        var ey = sy + s.height
        if sx >= bounds.widthLimit || ex >= bounds.widthLimit || Double(bounds.cnt) > plan.shapeInRow {
            sx = bounds.nStartx + m + plan.nextLinePaddingX
            sy = bounds.nStopy + m * 2.0
            ex = sx + s.width
            bounds.nStopx = ex
            bounds.nStarty = bounds.nStopy
            ey = sy + s.height
            bounds.nStopy = ey
            bounds.cnt = 1
        }
        s.x = sx
        s.y = sy
        bounds.startx = minOr(bounds.startx, sx)
        bounds.starty = minOr(bounds.starty, sy)
        bounds.stopx = maxOr(bounds.stopx, ex)
        bounds.stopy = maxOr(bounds.stopy, ey)
        bounds.nStartx = minOr(bounds.nStartx, sx)
        bounds.nStarty = minOr(bounds.nStarty, sy)
        bounds.nStopx = maxOr(bounds.nStopx, ex)
        bounds.nStopy = maxOr(bounds.nStopy, ey)
    }

    /// Measures `requests`, an empty text as nothing (Mermaid's text sizes are 0 for no text).
    private static func measureSkippingEmpty(_ measure: Measure, _ requests: [TextRequest]) throws -> [TextMeasurement] {
        var asked: [TextRequest] = []
        for q in requests where !q.text.isEmpty { asked.append(q) }
        let got = try measure.all(asked)
        var out: [TextMeasurement] = []
        var k = 0
        for q in requests {
            if q.text.isEmpty {
                out.append(emptyMeasurement)
            } else {
                out.append(k < got.count ? got[k] : emptyMeasurement)
                k += 1
            }
        }
        return out
    }

    // MARK: Intersections

    /// Where the line from shape `s`'s centre towards (`px`, `py`) leaves it, as its Mermaid shape's intersect does.
    private static func intersect(_ s: Shape, _ px: Double, _ py: Double) -> Point {
        let cx = s.x + s.width / 2.0
        let cy = s.y + s.height / 2.0
        switch s.form {
        case person:
            return personIntersect(s, cx, cy, px, py)
        case cylinder:
            let pos = rect(cx, cy, s.width, s.height, px, py)
            let x = pos.x - cx
            var y = pos.y
            if s.rx != 0.0 && (abs(x) < s.width / 2.0 || (abs(x) == s.width / 2.0 && abs(pos.y - cy) > s.height / 2.0 - s.ry)) {
                var d = s.ry * s.ry * (1.0 - (x * x) / (s.rx * s.rx))
                if d > 0.0 { d = d.squareRoot() }
                d = s.ry - d
                if py - cy > 0.0 { d = -d }
                y += d
            }
            return Point(pos.x, y)
        case queue:
            let pos = rect(cx, cy, s.width, s.height, px, py)
            let y = pos.y - cy
            var x = pos.x
            if s.ry != 0.0 && (abs(y) < s.height / 2.0 || (abs(y) == s.height / 2.0 && abs(pos.x - cx) > s.width / 2.0 - s.rx)) {
                var d = s.rx * s.rx * (1.0 - (y * y) / (s.ry * s.ry))
                if d != 0.0 { d = abs(d).squareRoot() }
                d = s.rx - d
                if px - cx > 0.0 { d = -d }
                x += d
            }
            return Point(x, pos.y)
        default:
            return rect(cx, cy, s.width, s.height, px, py)
        }
    }

    /// intersect-rect.js: the edge of a `w0` × `h0` box centred on (`x`, `y`) towards (`px`, `py`).
    private static func rect(_ x: Double, _ y: Double, _ w0: Double, _ h0: Double, _ px: Double, _ py: Double) -> Point {
        let dx = px - x
        let dy = py - y
        var w = w0 / 2.0
        var h = h0 / 2.0
        let sx: Double
        let sy: Double
        if abs(dy) * w > abs(dx) * h {
            if dy < 0.0 { h = -h }
            sx = dy == 0.0 ? 0.0 : (h * dx) / dy
            sy = h
        } else {
            if dx < 0.0 { w = -w }
            sx = w
            sy = dx == 0.0 ? 0.0 : (w * dy) / dx
        }
        return Point(x + sx, y + sy)
    }

    /// A person's outline (the head circle and the rounded body) crossed by the segment from its centre to
    /// (`px`, `py`): the crossing nearest that point, as Mermaid's polygon intersection picks, on the exact
    /// curves. The centre when the segment does not leave the outline.
    private static func personIntersect(_ s: Shape, _ cx: Double, _ cy: Double, _ px: Double, _ py: Double) -> Point {
        let dx = px - cx
        let dy = py - cy
        let top = s.y
        let r = s.headRadius
        let hx = cx
        let hy = top + r
        let left = s.x
        let right = s.x + s.width
        let bodyTop = top + s.bodyTop
        let bottom = top + s.height
        let br = s.bodyRadius
        var best: Point?
        var bestD = 0.0
        func consider(_ t: Double, _ onHead: Bool) {
            if !(t >= 0.0 && t <= 1.0) { return }
            let x = cx + t * dx
            let y = cy + t * dy
            if onHead {
                if insideBody(x, y, left, right, bodyTop, bottom, br) { return }
            } else {
                let ex = x - hx
                let ey = y - hy
                if ex * ex + ey * ey < r * r { return }
            }
            let ddx = x - px
            let ddy = y - py
            let d = ddx * ddx + ddy * ddy
            if best == nil || d < bestD {
                best = Point(x, y)
                bestD = d
            }
        }
        let a = dx * dx + dy * dy
        if a == 0.0 { return Point(cx, cy) }
        // The head.
        for t in circle(cx, cy, dx, dy, hx, hy, r) { consider(t, true) }
        // The body's straight edges.
        if dy != 0.0 {
            for ey in [bodyTop, bottom] {
                let t = (ey - cy) / dy
                let x = cx + t * dx
                if x >= left + br && x <= right - br { consider(t, false) }
            }
        }
        if dx != 0.0 {
            for ex in [left, right] {
                let t = (ex - cx) / dx
                let y = cy + t * dy
                if y >= bodyTop + br && y <= bottom - br { consider(t, false) }
            }
        }
        // Its corners.
        if br > 0.0 {
            let ccx = [left + br, right - br, right - br, left + br]
            let ccy = [bodyTop + br, bodyTop + br, bottom - br, bottom - br]
            for k in 0..<4 {
                for t in circle(cx, cy, dx, dy, ccx[k], ccy[k], br) {
                    let x = cx + t * dx
                    let y = cy + t * dy
                    let outX = k == 0 || k == 3 ? x <= ccx[k] : x >= ccx[k]
                    let outY = k < 2 ? y <= ccy[k] : y >= ccy[k]
                    if outX && outY { consider(t, false) }
                }
            }
        }
        return best ?? Point(cx, cy)
    }

    /// Whether (`x`, `y`) is strictly inside the rounded body.
    private static func insideBody(
        _ x: Double, _ y: Double, _ left: Double, _ right: Double, _ top: Double, _ bottom: Double, _ br: Double
    ) -> Bool {
        if !(x > left && x < right && y > top && y < bottom) { return false }
        let cxl = left + br
        let cxr = right - br
        let cyt = top + br
        let cyb = bottom - br
        let qx = x < cxl ? cxl : x > cxr ? cxr : x
        let qy = y < cyt ? cyt : y > cyb ? cyb : y
        let ex = x - qx
        let ey = y - qy
        return ex * ex + ey * ey < br * br
    }

    /// The parameters where the line (`cx`, `cy`) + t(`dx`, `dy`) meets the circle at (`ox`, `oy`) of radius `r`.
    private static func circle(_ cx: Double, _ cy: Double, _ dx: Double, _ dy: Double, _ ox: Double, _ oy: Double, _ r: Double) -> [Double] {
        let fx = cx - ox
        let fy = cy - oy
        let a = dx * dx + dy * dy
        let b = 2.0 * (fx * dx + fy * dy)
        let c = fx * fx + fy * fy - r * r
        let disc = b * b - 4.0 * a * c
        if disc < 0.0 { return [] }
        let root = disc.squareRoot()
        return [(-b - root) / (2.0 * a), (-b + root) / (2.0 * a)]
    }

    // MARK: The scene

    static func scene(
        _ model: C4Model, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> SceneResult {
        var built: Scene?
        do {
            built = try build(model, Measure(measurer, control), theme, control, viewport, policy, false)
        } catch {
            built = nil
            if control.stopReason == nil {
                do {
                    built = try build(model, Measure(TestTextMeasurer(), control), theme, control, viewport, policy, true)
                } catch {
                    return SceneResult(nil, [Merfolk.internalErrorDiagnostic("the test measurer failed")])
                }
            }
        }
        guard control.stopReason == nil, let built else { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(built, [])
    }

    private static func authoredPlan(_ model: C4Model) -> Plan {
        let s = model.settings
        return Plan(
            marginX: s.diagramMarginX, marginY: s.diagramMarginY, margin: s.shapeMargin, padding: s.shapePadding, width: s.width,
            nextLinePaddingX: s.nextLinePaddingX, shapeInRow: model.shapeInRow, boundaryInRow: model.boundaryInRow, wrapLabels: false, fit: 0.0
        )
    }

    private static func adaptivePlan(_ model: C4Model, _ floor: Double) -> Plan {
        let s = model.settings
        return Plan(
            marginX: tight, marginY: tight, margin: tight, padding: s.shapePadding, width: s.width, nextLinePaddingX: 0.0,
            shapeInRow: model.shapeInRow, boundaryInRow: 1.0, wrapLabels: true, fit: floor
        )
    }

    /// The drawn result of one layout: its ops, elements and size.
    private struct Drawn {
        let ops: [DrawOp]
        let elements: [SceneElement]
        let width: Double
        let height: Double
    }

    private static func build(
        _ model: C4Model, _ measure: Measure, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy,
        _ fallback: Bool
    ) throws -> Scene? {
        let fontSize = theme.metrics.fontSize
        let budget = viewport.budget(fontSize)
        let r = reach(model)
        if !control.charge(model.elements.count + model.boundaries.count + model.rels.count + 4) { return nil }
        var plan = authoredPlan(model)
        guard var drawn = try draw(model, r, plan, measure, control) else { return nil }
        var adapted = false
        if policy == .adaptive && budget != Double.infinity && drawn.width > budget {
            plan = adaptivePlan(model, viewport.widthClass.floor)
            guard let again = try draw(model, r, plan, measure, control) else { return nil }
            drawn = again
            adapted = true
        }
        var source: [ThemeOverride] = []
        for v in model.themeVariables { source.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, source)
        let dark = palette(theme, true, source)
        let widthClass = policy == .adaptive ? viewport.widthClass : WidthClass.unbounded
        let fits = !viewport.widthClass.isBounded || drawn.width <= budget
        let fitScale = viewport.widthClass.isBounded && drawn.width > viewport.widthClass.floor ? viewport.widthClass.floor / drawn.width : 1.0
        let report = AdaptationReport(
            adapted ? [Adaptations.wrapRows] : [], fallback, policy, widthClass, nil, nil, 0, fits, fontSize * fitScale, measure.rounds,
            adapted ? 2 : 1, .none
        )
        let title = (model.title ?? "").isEmpty ? nil : model.title
        let descr = (model.accDescr ?? "").isEmpty ? nil : model.accDescr
        return Scene(
            drawn.width, drawn.height, light, dark, drawn.ops, drawn.elements, report, accessibilityTitle: title ?? model.frontmatterTitle,
            accessibilityDescription: descr, sourceTheme: source
        )
    }

    /// What `draw` builds up: the ops in drawing order, the element tables, each drawn element's shape
    /// box, and the canvas so far, from (`minX`, `minY`) (0 or less) to (`width`, `height`).
    private final class Sheet {
        var ops: [DrawOp] = []
        var shapeElements: [SceneElement] = []
        var shapeBoxes: [Box] = []
        var boundaryElements: [SceneElement] = []
        var relElements: [SceneElement] = []
        var width: Double
        var height: Double
        var minX = 0.0
        var minY = 0.0

        init(_ width: Double, _ height: Double) {
            self.width = width
            self.height = height
        }

        /// Grows the canvas to hold `b`, on every side.
        func hold(_ b: Box) {
            if b.x + b.width > width { width = b.x + b.width }
            if b.y + b.height > height { height = b.y + b.height }
            if b.x < minX { minX = b.x }
            if b.y < minY { minY = b.y }
        }
    }

    /// Lays out and draws `model` with `plan`.
    private static func draw(_ model: C4Model, _ r: Reach, _ plan: Plan, _ measure: Measure, _ control: Control) throws -> Drawn? {
        guard let l = try layout(model, r, plan, measure, control) else { return nil }
        let adaptive = plan.fit > 0.0
        let title = model.title ?? ""
        // Relationship texts and the title, measured after the layout (their room is known now).
        let relRoom = adaptive ? maxD(80.0, plan.fit * 0.45) : Double.infinity
        var requests: [TextRequest] = []
        let dynamic = model.c4Type == "C4Dynamic"
        for k in model.rels.indices {
            let rel = model.rels[k]
            var label = rel.label
            if dynamic { label = String(k + 1) + ": " + label }
            let techn = rel.techn ?? ""
            requests.append(TextRequest(shown(label), size: messageSize, maxWidth: relRoom))
            requests.append(TextRequest(shown(techn), size: messageSize, maxWidth: relRoom))
            let bracketed = shown("[" + techn + "]")
            requests.append(
                TextRequest(
                    techn.isEmpty ? "" : bracketed, size: messageSize, maxWidth: relRoom, weight: 400,
                    spans: [TextSpan(0, bracketed.utf16.count, TextStyle(weight: 400, italic: true))]
                )
            )
        }
        let titleWidth = adaptive ? plan.fit - 2.0 * plan.marginX : Double.infinity
        requests.append(TextRequest(shown(title), size: titleSize, maxWidth: titleWidth))
        let measured = try measureSkippingEmpty(measure, requests)
        if control.stopReason != nil { return nil }
        let titleM = measured[requests.count - 1]

        // Mermaid's canvas: its viewBox starts at (0, -(marginY + 60 with a title)); the scene's origin is there.
        let titleBand = title.isEmpty ? 0.0 : adaptive ? titleM.height + plan.marginY : titleRoom
        let dy = plan.marginY + titleBand
        let sheet = Sheet(l.maxX + plan.marginX, l.maxY + plan.marginY + titleBand)

        // Reading order: each boundary, then what is in it, depth first; the relationships after.
        var order = 0
        var orderOfBoundary = [Int](repeating: 0, count: model.boundaries.count)
        var orderOfShape = [Int](repeating: 0, count: model.elements.count)
        var si = 0
        for b in r.boundaries {
            if !isGlobal(model, b) {
                orderOfBoundary[b] = order
                order += 1
            }
            while si < r.shapes.count && r.shapeParent[si] == b {
                orderOfShape[r.shapes[si]] = order
                order += 1
                si += 1
            }
        }
        drawBoundaries(model, r, l, dy, adaptive, orderOfBoundary, sheet)
        drawElements(model, r, l, dy, orderOfShape, sheet)
        enclose(model, r, sheet)
        drawRels(model, r, l, dy, adaptive, requests, measured, order, sheet, control)
        if control.stopReason != nil { return nil }
        drawTitle(title, plan, l, dy, adaptive, requests[requests.count - 1], titleM, sheet)
        var elements: [SceneElement] = []
        elements.append(contentsOf: sheet.shapeElements)
        elements.append(contentsOf: sheet.boundaryElements)
        elements.append(contentsOf: sheet.relElements)
        // Boundaries under elements, elements under relationships: in the op list as drawn.
        if sheet.minX < 0.0 || sheet.minY < 0.0 {
            // Something reaches past the top or left edge (a centred text wider than its box, a label
            // moved up or left): the whole drawing moves right and down, the canvas grows.
            let mx = -sheet.minX
            let my = -sheet.minY
            var ops: [DrawOp] = []
            for op in sheet.ops { ops.append(moved(op, mx, my)) }
            var els: [SceneElement] = []
            for e in elements {
                els.append(
                    SceneElement(
                        e.id, e.kind, movedBox(e.bounds, mx, my), movedShape(e.hitShape, mx, my), e.labelBounds.map { movedBox($0, mx, my) },
                        e.accessibilityLabel, e.accessibilityOrder, e.parent, e.sourceRange
                    )
                )
            }
            return Drawn(ops: ops, elements: els, width: sheet.width + mx, height: sheet.height + my)
        }
        return Drawn(ops: sheet.ops, elements: elements, width: sheet.width, height: sheet.height)
    }

    private static func movedBox(_ b: Box, _ dx: Double, _ dy: Double) -> Box { Box(b.x + dx, b.y + dy, b.width, b.height) }

    private static func movedShape(_ s: HitShape, _ dx: Double, _ dy: Double) -> HitShape {
        switch s {
        case .ellipse(let e): .ellipse(HitShape.Ellipse(e.centerX + dx, e.centerY + dy, e.radiusX, e.radiusY))
        case .polygon(let p): .polygon(HitShape.Polygon(p.points.map { Point($0.x + dx, $0.y + dy) }))
        case .roundedRect(let r): .roundedRect(HitShape.RoundedRect(movedBox(r.box, dx, dy), r.cornerRadius))
        case .polyline(let p): .polyline(HitShape.Polyline(p.points.map { Point($0.x + dx, $0.y + dy) }, p.halfWidth))
        }
    }

    private static func movedText(_ t: DrawOp.Text, _ dx: Double, _ dy: Double) -> DrawOp.Text {
        var lines: [TextLine] = []
        for line in t.lines { lines.append(TextLine(line.start, line.end, line.x + dx, line.baseline + dy, line.width, line.rtl, line.hyphen)) }
        let r = t.rotation.map { TextRotation($0.degrees, $0.pivotX + dx, $0.pivotY + dy) }
        return DrawOp.Text(t.text, t.size, t.weight, t.color, movedBox(t.box, dx, dy), lines, t.spans, t.direction, rotation: r)
    }

    /// `op` moved by (`dx`, `dy`); a group's ops one level down (a C4 scene's groups hold no groups).
    private static func moved(_ op: DrawOp, _ dx: Double, _ dy: Double) -> DrawOp {
        switch op {
        case .group(let g):
            var inner: [DrawOp] = []
            for o in g.ops {
                if case .group = o { inner.append(o) } else { inner.append(moved(o, dx, dy)) }
            }
            return .group(DrawOp.Group(g.elementId, inner))
        case .path(let p):
            var commands: [PathCommand] = []
            for c in p.commands {
                switch c {
                case .moveTo(let x, let y): commands.append(.moveTo(x: x + dx, y: y + dy))
                case .lineTo(let x, let y): commands.append(.lineTo(x: x + dx, y: y + dy))
                case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
                    commands.append(.cubicTo(x1: x1 + dx, y1: y1 + dy, x2: x2 + dx, y2: y2 + dy, x: x + dx, y: y + dy))
                case .close: commands.append(.close)
                }
            }
            return .path(DrawOp.Path(commands, p.fill, p.stroke))
        case .rect(let r):
            return .rect(DrawOp.Rect(r.x + dx, r.y + dy, r.width, r.height, r.cornerRadius, r.fill, r.stroke))
        case .ellipse(let e):
            return .ellipse(DrawOp.Ellipse(e.centerX + dx, e.centerY + dy, e.radiusX, e.radiusY, e.fill, e.stroke))
        case .text(let t):
            return .text(movedText(t, dx, dy))
        }
    }

    /// Boundaries first, under what is inside them (Mermaid draws a boundary's box after its contents,
    /// over them; with a fill, that hides them). Each text is centred on its line's `y` as Mermaid's
    /// byTspan centres it; adaptive, it hangs from it, inside the box's top.
    private static func drawBoundaries(
        _ model: C4Model, _ r: Reach, _ l: Layout, _ dy: Double, _ adaptive: Bool, _ orderOfBoundary: [Int], _ sheet: Sheet
    ) {
        for b in r.boundaries {
            guard let box = l.boxes[b] else { continue }
            let rec = model.boundaries[b]
            let moved = Box(box.x, box.y + dy, box.width, box.height)
            let fillColor = color(rec.string("bgColor"))
            let fill = fillColor.map { ColorRef.literal($0) }
            let strokeColor = color(rec.string("borderColor")).map { ColorRef.literal($0) } ?? ColorRef.token(boundaryStroke)
            // On a fill of its own, the same in both schemes, the texts are Mermaid's #444444 or white,
            // whichever stands out more from it; else the scheme's token.
            let textColor: ColorRef
            if let fillColor, fillColor.alpha > 0 { textColor = .literal(textOn(fillColor)) } else { textColor = .token(boundaryText) }
            let dash: [Double] = rec.field("nodeType") != nil ? [] : [7.0, 7.0]
            var group: [DrawOp] = []
            group.append(.rect(DrawOp.Rect(moved.x, moved.y, moved.width, moved.height, boundaryCorner, fill, Stroke(strokeColor, 1.0, dash))))
            let tm = l.boundaryText[b]
            let treq = l.boundaryRequests[b]
            let ys = l.textY[b]
            var textBounds: Box?
            for k in 0..<3 where k < treq.count && k < tm.count && !treq[k].text.isEmpty {
                let ty = adaptive ? moved.y + ys[k] + tm[k].height / 2.0 : moved.y + ys[k]
                let op = SceneText.centered(treq[k], tm[k], centerX: moved.x + moved.width / 2.0, centerY: ty, color: textColor)
                group.append(.text(op))
                textBounds = union(textBounds, op.box)
            }
            sheet.ops.append(.group(DrawOp.Group(rec.elementId, group)))
            let bounds = union(moved, textBounds)
            let parent = r.parentOf[b]
            let parentId = parent >= 0 && !isGlobal(model, parent) ? model.boundaries[parent].elementId : nil
            sheet.boundaryElements.append(
                SceneElement(
                    rec.elementId, .cluster, bounds, .roundedRect(HitShape.RoundedRect(moved, boundaryCorner)), textBounds,
                    boundarySpoken(rec), orderOfBoundary[b], parentId, rec.range
                )
            )
            sheet.hold(bounds)
        }
    }

    /// The elements, with the layout's measures.
    private static func drawElements(_ model: C4Model, _ r: Reach, _ l: Layout, _ dy: Double, _ orderOfShape: [Int], _ sheet: Sheet) {
        for k in r.shapes.indices {
            let s = r.shapes[k]
            let e = model.elements[s]
            guard let shape = l.shapes[s] else { continue }
            let x = shape.x
            let y = shape.y + dy
            // `$bgColor` and `$borderColor`, then the config's `<type>_bg_color` and `<type>_border_color`.
            let colors = defaultColors(e.kind)
            let fillColor = color(e.string("bgColor")) ?? model.settings.color(e.kind, false) ?? colors.map { $0[0] }
            let borderColor = color(e.string("borderColor")) ?? model.settings.color(e.kind, true) ?? colors.map { $0[1] }
            let fill: ColorRef? = fillColor.map { ColorRef.literal($0) }
            let strokeColor: ColorRef? = borderColor.map { ColorRef.literal($0) }
            let stroke = strokeColor.map { Stroke($0, elementStroke, []) }
            let text = ColorRef.literal(color(e.string("fontColor")) ?? white)
            var group: [DrawOp] = []
            shapeOps(shape, x, y, fill, stroke, &group)
            // The label block: the parts stacked 3 apart, each centred, the block centred where the shape puts it.
            let base = l.elementReq[s]
            let cx = x + shape.width / 2.0 + shape.labelDx
            let cy = y + shape.height / 2.0 + shape.labelDy
            var ty = cy - shape.labelHeight / 2.0
            var labelBounds: Box?
            for p in 0..<3 where base >= 0 && base + p < l.requests.count {
                let q = l.requests[base + p]
                if q.text.isEmpty { continue }
                let m = l.measured[base + p]
                let op = SceneText.placed(q, m, left: cx - m.width / 2.0, top: ty, width: m.width, align: .center, color: text)
                group.append(.text(op))
                labelBounds = union(labelBounds, op.box)
                ty += m.height + sectionGap
            }
            sheet.ops.append(.group(DrawOp.Group(e.elementId, group)))
            let box = Box(x, y, shape.width, shape.height)
            let parent = r.shapeParent[k]
            let parentId = !isGlobal(model, parent) ? model.boundaries[parent].elementId : nil
            let hit: HitShape = shape.form == rounded || shape.form == framed
                ? .roundedRect(HitShape.RoundedRect(box, shape.form == rounded ? corner : 0.0))
                : .roundedRect(HitShape.RoundedRect(box, 0.0))
            sheet.shapeElements.append(
                SceneElement(e.elementId, .node, union(box, labelBounds), hit, labelBounds, elementSpoken(e), orderOfShape[s], parentId, e.range)
            )
            sheet.shapeBoxes.append(box)
            sheet.hold(union(box, labelBounds))
        }
    }

    /// Each boundary's bounds grown to hold what is inside it: a name wider than its box (an empty
    /// boundary's box has no size, as in Mermaid) or an element's word wider than the element.
    private static func enclose(_ model: C4Model, _ r: Reach, _ sheet: Sheet) {
        // UTF-16 keys: Swift's String equality is canonical, Kotlin's is not (two boundaries `é` and `e\u{301}`).
        var bounds: [[UInt16]: Box] = [:] // lookup only, never iterated
        for e in sheet.shapeElements { bounds[Array(e.id.utf16)] = e.bounds }
        for e in sheet.boundaryElements { bounds[Array(e.id.utf16)] = e.bounds }
        for i in r.boundaries.indices.reversed() {
            let b = r.boundaries[i]
            let id = Array(model.boundaries[b].elementId.utf16)
            guard var box = bounds[id] else { continue }
            for s in r.members[b] {
                if let inner = bounds[Array(model.elements[s].elementId.utf16)] { box = union(box, inner) }
            }
            for c in r.children[b] {
                if let inner = bounds[Array(model.boundaries[c].elementId.utf16)] { box = union(box, inner) }
            }
            bounds[id] = box
        }
        for k in sheet.boundaryElements.indices {
            let e = sheet.boundaryElements[k]
            guard let box = bounds[Array(e.id.utf16)] else { continue }
            sheet.boundaryElements[k] = SceneElement(
                e.id, e.kind, box, e.hitShape, e.labelBounds, e.accessibilityLabel, e.accessibilityOrder, e.parent, e.sourceRange
            )
            sheet.hold(box)
        }
    }

    /// The relationships, over everything: the first straight, the others Mermaid's curve, the arrowheads,
    /// the label from the middle rightwards, the technology under it; adaptive, centred on the line where
    /// `placeLabel` finds room.
    private static func drawRels(
        _ model: C4Model, _ r: Reach, _ l: Layout, _ dy: Double, _ adaptive: Bool, _ requests: [TextRequest],
        _ measured: [TextMeasurement], _ firstOrder: Int, _ sheet: Sheet, _ control: Control
    ) {
        var drawnShapes = [Bool](repeating: false, count: model.elements.count)
        for s in r.shapes { drawnShapes[s] = true }
        var drawnBoundaries = [Bool](repeating: false, count: model.boundaries.count)
        for b in r.boundaries where !isGlobal(model, b) { drawnBoundaries[b] = true }
        var relOrder = firstOrder
        // Offsets reach at most the diagram's own size past where Mermaid puts the label.
        let reachX = sheet.width
        let reachY = sheet.height
        // Adaptive: the texts a label must not cover (each element's and boundary's, then the labels
        // placed), and the elements' shapes it had better miss too.
        var texts: [Box] = []
        if adaptive {
            for e in sheet.shapeElements { if let b = e.labelBounds { texts.append(b) } }
            for e in sheet.boundaryElements { if let b = e.labelBounds { texts.append(b) } }
        }
        for k in model.rels.indices {
            let rel = model.rels[k]
            let ends = relEnds(model, l, rel, dy, drawnShapes, drawnBoundaries)
            if ends.count != 2 { continue }
            let start = ends[0]
            let stop = ends[1]
            let lineColor = color(rel.string("lineColor")).map { ColorRef.literal($0) } ?? ColorRef.token(relLine)
            let textColor = color(rel.string("textColor")).map { ColorRef.literal($0) } ?? ColorRef.token(relText)
            var group: [DrawOp] = []
            var commands: [PathCommand] = []
            commands.append(.moveTo(x: start.x, y: start.y))
            var hitPoints: [Point] = []
            var startDir = Point(stop.x - start.x, stop.y - start.y)
            var endDir = startDir
            var qx = start.x + (stop.x - start.x) / 2.0
            var qy = start.y + (stop.y - start.y) / 2.0
            if k == 0 {
                commands.append(.lineTo(x: stop.x, y: stop.y))
                hitPoints.append(start)
                hitPoints.append(stop)
            } else {
                // Mermaid's `Q`: the control point a quarter back from the middle across, the middle down.
                qx = start.x + (stop.x - start.x) / 2.0 - (stop.x - start.x) / 4.0
                qy = start.y + (stop.y - start.y) / 2.0
                let c1x = start.x + 2.0 / 3.0 * (qx - start.x)
                let c1y = start.y + 2.0 / 3.0 * (qy - start.y)
                let c2x = stop.x + 2.0 / 3.0 * (qx - stop.x)
                let c2y = stop.y + 2.0 / 3.0 * (qy - stop.y)
                commands.append(.cubicTo(x1: c1x, y1: c1y, x2: c2x, y2: c2y, x: stop.x, y: stop.y))
                startDir = Point(qx - start.x, qy - start.y)
                endDir = Point(stop.x - qx, stop.y - qy)
                for step in 0...8 {
                    let t = Double(step) / 8.0
                    let u = 1.0 - t
                    hitPoints.append(Point(u * u * start.x + 2.0 * u * t * qx + t * t * stop.x, u * u * start.y + 2.0 * u * t * qy + t * t * stop.y))
                }
            }
            group.append(.path(DrawOp.Path(commands, nil, Stroke(lineColor, 1.0, []))))
            let type = rel.type
            if type != "rel_b" { arrow(stop, endDir, 9.0, &group) }
            if type == "birel" || type == "rel_b" { arrow(start, Point(-startDir.x, -startDir.y), 9.0, &group) }
            let offsetX = bounded(offset(rel.field("offsetX")), reachX)
            let offsetY = bounded(offset(rel.field("offsetY")), reachY)
            let lq = requests[k * 3]
            let lm = measured[k * 3]
            let technM = measured[k * 3 + 1]
            let tq = requests[k * 3 + 2]
            let tm = measured[k * 3 + 2]
            var labelBounds: Box?
            if adaptive {
                if !control.charge(texts.count + sheet.shapeBoxes.count + along.count + aside.count) { return }
                let placed = placeLabel(
                    start, Point(qx, qy), stop, offsetX, offsetY, lq, lm, tq, tm, textColor, sheet, texts
                )
                for op in placed {
                    group.append(contentsOf: SceneText.withBackground(op, fill: .token(Tokens.background), paddingX: 2.0, paddingY: 0.0, cornerRadius: 2.0))
                    labelBounds = union(labelBounds, op.box)
                    texts.append(SceneText.backgroundBox(op, paddingX: 2.0, paddingY: 0.0))
                }
            } else {
                let mx = minD(start.x, stop.x) + abs(stop.x - start.x) / 2.0 + offsetX
                let my = minD(start.y, stop.y) + abs(stop.y - start.y) / 2.0 + offsetY
                if !lq.text.isEmpty {
                    let op = SceneText.centered(lq, lm, centerX: mx + lm.width / 2.0, centerY: my, color: textColor)
                    group.append(.text(op))
                    labelBounds = op.box
                }
                if !tq.text.isEmpty {
                    let w = lm.width > technM.width ? lm.width : technM.width
                    let op = SceneText.centered(tq, tm, centerX: mx + w / 2.0, centerY: my + messageSize + 5.0, color: textColor)
                    group.append(.text(op))
                    labelBounds = union(labelBounds, op.box)
                }
            }
            sheet.ops.append(.group(DrawOp.Group(rel.elementId, group)))
            var bx0 = minD(start.x, stop.x)
            var by0 = minD(start.y, stop.y)
            var bx1 = maxD(start.x, stop.x)
            var by1 = maxD(start.y, stop.y)
            for p in hitPoints {
                bx0 = minD(bx0, p.x)
                by0 = minD(by0, p.y)
                bx1 = maxD(bx1, p.x)
                by1 = maxD(by1, p.y)
            }
            var bounds = Box(bx0 - 5.0, by0 - 5.0, bx1 - bx0 + 10.0, by1 - by0 + 10.0)
            if let labelBounds { bounds = union(bounds, labelBounds) }
            sheet.relElements.append(
                SceneElement(
                    rel.elementId, .edge, bounds, .polyline(HitShape.Polyline(hitPoints, 6.0)), labelBounds, relSpoken(model, rel, k), relOrder,
                    nil, rel.range
                )
            )
            relOrder += 1
            sheet.hold(bounds)
        }
    }

    /// The title: where Mermaid puts it (`x = width / 2 − 4 × marginX`, its baseline at 2 × marginY);
    /// centred at the top when adaptive.
    private static func drawTitle(
        _ title: String, _ plan: Plan, _ l: Layout, _ dy: Double, _ adaptive: Bool, _ request: TextRequest, _ titleM: TextMeasurement,
        _ sheet: Sheet
    ) {
        if title.isEmpty { return }
        let op: DrawOp.Text
        if adaptive {
            op = SceneText.placed(
                request, titleM, left: maxD(plan.marginX, sheet.width / 2.0 - titleM.width / 2.0), top: plan.marginY, width: titleM.width,
                align: .center, color: .token(titleText)
            )
        } else {
            let boxWidth = l.maxX - plan.marginX
            let baseline = 2.0 * plan.marginY + dy
            // Mermaid's x can be negative for a narrow diagram, where its viewBox cuts the title: kept at 0 or more.
            op = SceneText.placed(
                request, titleM, left: maxD(0.0, boxWidth / 2.0 - 4.0 * plan.marginX), top: baseline - titleSize * 0.8, width: titleM.width,
                align: .left, color: .token(titleText)
            )
        }
        sheet.ops.append(.text(op))
        sheet.hold(op.box)
    }

    /// Where relationship `rel` starts and stops (the line between its ends' centres, cut at each end's
    /// outline), or nothing when an end is not drawn.
    private static func relEnds(
        _ model: C4Model, _ l: Layout, _ rel: C4Rel, _ dy: Double, _ drawnShapes: [Bool], _ drawnBoundaries: [Bool]
    ) -> [Point] {
        guard let from = endIndex(model, rel.field("from"), drawnShapes, drawnBoundaries) else { return [] }
        guard let to = endIndex(model, rel.field("to"), drawnShapes, drawnBoundaries) else { return [] }
        guard let fromCenter = center(model, l, from, dy) else { return [] }
        guard let toCenter = center(model, l, to, dy) else { return [] }
        guard let start = intersectAt(model, l, from, dy, toCenter.x, toCenter.y) else { return [] }
        guard let stop = intersectAt(model, l, to, dy, fromCenter.x, fromCenter.y) else { return [] }
        return [start, stop]
    }

    /// Where along its line `placeLabel` tries a label: the middle, then 1/64 of the way further each
    /// side in turn, to 1/16 from either end; the first `nearMiddle` are within a quarter of the middle.
    private static let along: [Double] = {
        var out: [Double] = []
        for k in 0..<57 {
            let step: Double = Double((k + 1) / 2) / 64.0
            if k == 0 {
                out.append(0.5)
            } else if k % 2 == 1 {
                out.append(0.5 - step)
            } else {
                out.append(0.5 + Double(k / 2) / 64.0)
            }
        }
        return out
    }()
    private static let nearMiddle = 33

    /// How far `placeLabel` then moves a label down or up from the middle: 8 at a time, down first, to 128.
    private static let aside: [Double] = {
        var out: [Double] = []
        for k in 0..<32 {
            let sign: Double = k % 2 == 0 ? 1.0 : -1.0
            out.append(sign * Double(k / 2 + 1) * 8.0)
        }
        return out
    }()

    /// An adaptive relationship's label and technology (`lq`, `tq`, when not empty), centred on its line
    /// (from `start` through Mermaid's control point `q` to `stop`, moved by the offsets), each kept inside
    /// the canvas. On a phone the line often crosses elements, and the label sits on a patch of the page's
    /// colour: it goes to the first place in `along` near the middle that covers neither a text in `texts`
    /// nor an element's shape, else the first that covers no text, else the first of the middle moved
    /// `aside` that covers no text (a line between two elements side by side: the gap between rows),
    /// else the place that covers the least.
    private static func placeLabel(
        _ start: Point, _ q: Point, _ stop: Point, _ offsetX: Double, _ offsetY: Double, _ lq: TextRequest, _ lm: TextMeasurement,
        _ tq: TextRequest, _ tm: TextMeasurement, _ color: ColorRef, _ sheet: Sheet, _ texts: [Box]
    ) -> [DrawOp.Text] {
        if lq.text.isEmpty && tq.text.isEmpty { return [] }
        // Every place's ops and patches, and the texts and shapes any of them can reach.
        let count = along.count + aside.count
        var tries: [[DrawOp.Text]] = []
        var patches: [[Box]] = []
        var reach: Box?
        for c in 0..<count {
            let t = c < along.count ? along[c] : 0.5
            let u = 1.0 - t
            let ax: Double = u * u * start.x
            let bx: Double = 2.0 * u * t * q.x
            let cx: Double = t * t * stop.x
            let px: Double = ax + bx + cx + offsetX
            let ay: Double = u * u * start.y
            let by: Double = 2.0 * u * t * q.y
            let cy: Double = t * t * stop.y
            let shift: Double = c < along.count ? 0.0 : aside[c - along.count]
            let py: Double = ay + by + cy + offsetY + shift
            var ops: [DrawOp.Text] = []
            if !lq.text.isEmpty { ops.append(placeInside(SceneText.centered(lq, lm, centerX: px, centerY: py, color: color), sheet.width)) }
            if !tq.text.isEmpty {
                let ty = !lq.text.isEmpty ? py + lm.height / 2.0 + tm.height / 2.0 : py
                ops.append(placeInside(SceneText.centered(tq, tm, centerX: px, centerY: ty, color: color), sheet.width))
            }
            var boxes: [Box] = []
            for op in ops {
                let b = SceneText.backgroundBox(op, paddingX: 2.0, paddingY: 0.0)
                boxes.append(b)
                reach = union(reach, b)
            }
            tries.append(ops)
            patches.append(boxes)
        }
        guard let area = reach else { return tries[0] }
        var nearTexts: [Box] = []
        for o in texts where overlap(area, o) > 0.0 { nearTexts.append(o) }
        var nearShapes: [Box] = []
        for o in sheet.shapeBoxes where overlap(area, o) > 0.0 { nearShapes.append(o) }
        var clearOfText = -1
        var least = 0
        var leastCovered = Double.infinity
        for c in 0..<count {
            var covered = 0.0
            var onShape = false
            for b in patches[c] {
                for o in nearTexts { covered += overlap(b, o) }
                if !onShape {
                    for o in nearShapes where overlap(b, o) > 0.0 { onShape = true }
                }
            }
            if covered == 0.0 && !onShape && c < nearMiddle { return tries[c] }
            if covered == 0.0 && clearOfText < 0 { clearOfText = c }
            if covered < leastCovered {
                leastCovered = covered
                least = c
            }
        }
        return tries[clearOfText >= 0 ? clearOfText : least]
    }

    /// The area `a` and `b` share (0 when they only touch).
    private static func overlap(_ a: Box, _ b: Box) -> Double {
        let w = minD(a.x + a.width, b.x + b.width) - maxD(a.x, b.x)
        let h = minD(a.y + a.height, b.y + b.height) - maxD(a.y, b.y)
        return w > 0.0 && h > 0.0 ? w * h : 0.0
    }

    /// `v` kept within `reach` either way.
    private static func bounded(_ v: Double, _ reach: Double) -> Double { v > reach ? reach : v < -reach ? -reach : v }

    /// A centred text moved left or right to stay inside 0 to `limit` (infinite: not moved).
    private static func placeInside(_ op: DrawOp.Text, _ limit: Double) -> DrawOp.Text {
        if limit == Double.infinity { return op }
        var shift = 0.0
        if op.box.x + op.box.width > limit - 4.0 { shift = limit - 4.0 - (op.box.x + op.box.width) }
        if op.box.x + shift < 4.0 { shift = 4.0 - op.box.x }
        if shift == 0.0 { return op }
        let b = op.box
        var lines: [TextLine] = []
        for line in op.lines { lines.append(TextLine(line.start, line.end, line.x + shift, line.baseline, line.width, line.rtl, line.hyphen)) }
        return DrawOp.Text(op.text, op.size, op.weight, op.color, Box(b.x + shift, b.y, b.width, b.height), lines, op.spans, op.direction, rotation: op.rotation)
    }

    /// `offsetX`/`offsetY` as svgDraw reads them: `parseInt(String(v))` when truthy, else 0 (and 0 for NaN).
    private static func offset(_ v: C4Value?) -> Double {
        guard let v else { return 0.0 }
        let d: Double
        switch v.form {
        case .number: d = v.number
        case .string: d = v.text.isEmpty ? 0.0 : JsNumber.parseInt(v.text)
        default: d = 0.0
        }
        return d.isNaN ? 0.0 : d
    }

    /// A filled arrowhead 10 long and 10 wide whose reference point, `ref` along it, is at `at`, pointing along `dir`.
    private static func arrow(_ at: Point, _ dir: Point, _ ref: Double, _ out: inout [DrawOp]) {
        let len = (dir.x * dir.x + dir.y * dir.y).squareRoot()
        if len == 0.0 { return }
        let ux = dir.x / len
        let uy = dir.y / len
        let tipX = at.x + ux * (10.0 - ref)
        let tipY = at.y + uy * (10.0 - ref)
        let baseX = tipX - ux * 10.0
        let baseY = tipY - uy * 10.0
        out.append(
            .path(
                DrawOp.Path(
                    [
                        .moveTo(x: baseX - uy * 5.0, y: baseY + ux * 5.0), .lineTo(x: tipX, y: tipY),
                        .lineTo(x: baseX + uy * 5.0, y: baseY - ux * 5.0), .close,
                    ],
                    .token(arrowToken), nil
                )
            )
        )
    }

    private static func center(_ model: C4Model, _ l: Layout, _ end: Int, _ dy: Double) -> Point? {
        let ne = model.elements.count
        if end < ne {
            guard let s = l.shapes[end] else { return nil }
            return Point(s.x + s.width / 2.0, s.y + dy + s.height / 2.0)
        }
        guard end - ne < l.boxes.count, let b = l.boxes[end - ne] else { return nil }
        return Point(b.x + b.width / 2.0, b.y + dy + b.height / 2.0)
    }

    private static func intersectAt(_ model: C4Model, _ l: Layout, _ end: Int, _ dy: Double, _ px: Double, _ py: Double) -> Point? {
        let ne = model.elements.count
        if end < ne {
            guard let s = l.shapes[end] else { return nil }
            let p = intersect(s, px, py - dy)
            return Point(p.x, p.y + dy)
        }
        guard end - ne < l.boxes.count, let b = l.boxes[end - ne] else { return nil }
        return rect(b.x + b.width / 2.0, b.y + dy + b.height / 2.0, b.width, b.height, px, py)
    }

    /// The ops of shape `s` with its top-left at (`x`, `y`).
    private static func shapeOps(_ s: Shape, _ x: Double, _ y: Double, _ fill: ColorRef?, _ stroke: Stroke?, _ out: inout [DrawOp]) {
        switch s.form {
        case person:
            out.append(.rect(DrawOp.Rect(x, y + s.bodyTop, s.width, s.bodyHeight, s.bodyRadius, fill, stroke)))
            out.append(.ellipse(DrawOp.Ellipse(x + s.width / 2.0, y + s.headRadius, s.headRadius, s.headRadius, fill, stroke)))
        case cylinder:
            let rx = s.rx
            let ry = s.ry
            let left = x
            let right = x + s.width
            let cx = x + rx
            let bodyBottom = y + s.height - ry
            var c: [PathCommand] = []
            // The top ellipse's far half, the right side, the bottom's near half, the left side.
            c.append(.moveTo(x: left, y: y + ry))
            c.append(quarter(left, y + ry, cx, y, true))
            c.append(quarter(cx, y, right, y + ry, false))
            c.append(.lineTo(x: right, y: bodyBottom))
            c.append(quarter(right, bodyBottom, cx, bodyBottom + ry, true))
            c.append(quarter(cx, bodyBottom + ry, left, bodyBottom, false))
            c.append(.close)
            out.append(.path(DrawOp.Path(c, fill, stroke)))
            // The top ellipse's near half.
            var front: [PathCommand] = []
            front.append(.moveTo(x: left, y: y + ry))
            front.append(quarter(left, y + ry, cx, y + 2.0 * ry, true))
            front.append(quarter(cx, y + 2.0 * ry, right, y + ry, false))
            out.append(.path(DrawOp.Path(front, nil, stroke)))
        case queue:
            let rx = s.rx
            let ry = s.ry
            let bodyLeft = x + rx
            let bodyRight = x + s.width - rx
            let cy = y + ry
            let bottom = y + s.height
            var c: [PathCommand] = []
            c.append(.moveTo(x: bodyLeft, y: bottom))
            c.append(quarter(bodyLeft, bottom, x, cy, false))
            c.append(quarter(x, cy, bodyLeft, y, true))
            c.append(.lineTo(x: bodyRight, y: y))
            c.append(quarter(bodyRight, y, bodyRight + rx, cy, false))
            c.append(quarter(bodyRight + rx, cy, bodyRight, bottom, true))
            c.append(.close)
            out.append(.path(DrawOp.Path(c, fill, stroke)))
            var front: [PathCommand] = []
            front.append(.moveTo(x: bodyRight, y: y))
            front.append(quarter(bodyRight, y, bodyRight - rx, cy, false))
            front.append(quarter(bodyRight - rx, cy, bodyRight, bottom, true))
            out.append(.path(DrawOp.Path(front, nil, stroke)))
        case framed:
            out.append(.rect(DrawOp.Rect(x, y, s.width, s.height, 0.0, fill, stroke)))
            out.append(
                .path(
                    DrawOp.Path(
                        [
                            .moveTo(x: x + frame, y: y), .lineTo(x: x + frame, y: y + s.height),
                            .moveTo(x: x + s.width - frame, y: y), .lineTo(x: x + s.width - frame, y: y + s.height),
                        ],
                        nil, stroke
                    )
                )
            )
        default:
            out.append(.rect(DrawOp.Rect(x, y, s.width, s.height, corner, fill, stroke)))
        }
    }

    /// A quarter of an ellipse from (`x0`, `y0`) to (`x1`, `y1`) as one cubic Bézier (the 4/3 (√2 − 1)
    /// constant): `verticalFirst` when it leaves the start along y (the start is at the end of a
    /// horizontal axis), else along x.
    private static func quarter(_ x0: Double, _ y0: Double, _ x1: Double, _ y1: Double, _ verticalFirst: Bool) -> PathCommand {
        let dx = x1 - x0
        let dy = y1 - y0
        if verticalFirst { return .cubicTo(x1: x0, y1: y0 + dy * kappa, x2: x1 - dx * kappa, y2: y1, x: x1, y: y1) }
        return .cubicTo(x1: x0 + dx * kappa, y1: y0, x2: x1, y2: y1 - dy * kappa, x: x1, y: y1)
    }

    private static func union(_ a: Box?, _ b: Box?) -> Box {
        guard let a else { return b ?? Box(0.0, 0.0, 0.0, 0.0) }
        guard let b else { return a }
        let x0 = a.x < b.x ? a.x : b.x
        let y0 = a.y < b.y ? a.y : b.y
        let x1 = a.x + a.width > b.x + b.width ? a.x + a.width : b.x + b.width
        let y1 = a.y + a.height > b.y + b.height ? a.y + a.height : b.y + b.height
        return Box(x0, y0, x1 - x0, y1 - y0)
    }

    private static let greyLuminance = ThemeColor.luminance(grey)

    /// Mermaid's boundary text colour #444444 on `fill`, or white when that stands out more (WCAG contrast).
    private static func textOn(_ fill: Rgba) -> Rgba {
        let f = ThemeColor.luminance(fill)
        let g = f > greyLuminance ? (f + 0.05) / (greyLuminance + 0.05) : (greyLuminance + 0.05) / (f + 0.05)
        let w = 1.05 / (f + 0.05)
        return g >= w ? grey : white
    }

    /// A CSS colour Mermaid's style would draw, or nil when it is none merfolk reads (the default stays).
    private static func color(_ s: String?) -> Rgba? {
        guard let s, !s.isEmpty else { return nil }
        return ThemeColor.parseOverride(s)?.toRgba()
    }

    private static func elementSpoken(_ e: C4Element) -> String {
        let ext = e.kind.utf16HasPrefix("external_") ? "External " : ""
        var sb = ext + stereotypeName(e)
        if !e.label.isEmpty { sb += ": " + e.label }
        if let techn = e.techn, !techn.isEmpty { sb += " [" + techn + "]" }
        if let descr = e.descr, !descr.isEmpty { sb += ". " + descr }
        return spaced(MermaidLexing.breakLines(sb))
    }

    private static func boundarySpoken(_ b: C4Boundary) -> String {
        var sb = b.field("nodeType") != nil ? "Deployment node" : "Boundary"
        if !b.label.isEmpty { sb += ": " + b.label }
        if let type = b.type, !type.isEmpty { sb += " [" + type + "]" }
        if let descr = b.descr, !descr.isEmpty { sb += ". " + descr }
        return spaced(MermaidLexing.breakLines(sb))
    }

    private static func relSpoken(_ model: C4Model, _ rel: C4Rel, _ k: Int) -> String {
        // Rel_Back's arrowhead is at its first end (C4-PlantUML's `from <-- to`): read the way it points.
        let back = rel.type == "rel_b"
        let from = name(model, rel.field(back ? "to" : "from"))
        let to = name(model, rel.field(back ? "from" : "to"))
        var sb = ""
        if model.c4Type == "C4Dynamic" { sb += String(k + 1) + ": " }
        sb += from + (rel.type == "birel" ? " and " : " to ") + to
        if !rel.label.isEmpty { sb += ": " + rel.label }
        if let techn = rel.techn, !techn.isEmpty { sb += " [" + techn + "]" }
        return spaced(MermaidLexing.breakLines(sb))
    }

    /// Line breaks as spaces.
    private static func spaced(_ s: String) -> String {
        var u = Array(s.utf16)
        for k in u.indices where u[k] == ch("\n") { u[k] = ch(" ") }
        return utf16String(u)
    }

    /// What a relationship end is called: the element's or boundary's label, else its alias.
    private static func name(_ model: C4Model, _ alias: C4Value?) -> String {
        guard let alias else { return "" }
        for e in model.elements where alias.same(e.field("alias")) { return e.label.isEmpty ? alias.text : e.label }
        for b in model.boundaries where alias.same(b.field("alias")) { return b.label.isEmpty ? alias.text : b.label }
        return alias.text
    }

    // MARK: Size guess

    /// `EstimatedSize.of` for `model`: the layout run on `TestTextMeasurer`'s counted text, as authored or,
    /// when that is wider than the width class allows at readable size, adaptive.
    static func estimate(_ model: C4Model, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return EstimatedSize.zero }
        let result = scene(model, TestTextMeasurer(), Theme.neoLite, Control(), viewport, policy)
        guard let s = result.scene else { return EstimatedSize.zero }
        return EstimatedSize(width: s.width, height: s.height)
    }
}
