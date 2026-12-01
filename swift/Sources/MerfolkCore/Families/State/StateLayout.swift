// A state diagram's measurement and layout: internal. Ported from obsidianmd/pele@3a2f075 (1.13.0),
// src/diagrams/state/render.ts, the layout half of `draw` (sizes, the unseen groups for notes and
// self-transitions, the anchors for transitions into a composite state, the order states are laid out
// in, then after the compound layout the route ends moved onto the drawn shapes and the loops).
// Copyright (c) 2026 kepano. MIT License; the full notice is in THIRD_PARTY_NOTICES.md. Text is measured
// by the host's measurer in one batch; Pele's SVG output is StateScene.swift's. Port changes line by line
// to StateLayout.kt. Arithmetic, sqrt, abs, floor, ceil, min and max only (tools/check-float-ops.sh).

/// What a view of the layout is: Pele's `K`.
enum StateKind {
    static let state = 0
    static let described = 1
    static let start = 2
    static let end = 3
    static let choice = 4
    static let fork = 5
    static let join = 6
    static let note = 7
    static let composite = 8
    static let region = 9
    static let hidden = 10
}

/// One measured text: the request and its measurement.
struct StateText {
    let request: TextRequest
    let measured: TextMeasurement
}

/// One thing in the layout: a node of the model (`node` its index), or an unseen helper (`node` -1).
final class StateView {
    let node: Int
    let kind: Int
    var style = ResolvedStyle.none
    var label: StateText?
    var lines: [StateText] = []
    var w = 0.0
    var h = 0.0
    var titleH = 0.0
    /// Where a composite state's title is centred, across.
    var titleX = 0.0

    init(_ node: Int, _ kind: Int) {
        self.node = node
        self.kind = kind
    }
}

/// A drawn edge: its path, its label centred at (`labelX`, `labelY`), and the views it joins.
struct StateRoute {
    let edge: Int
    let path: EdgePath
    let label: StateText?
    let labelX: Double
    let labelY: Double
    let src: Int
    let dst: Int
}

/// The dashed line between two regions of a composite state, or a region's outline when they overlap.
struct StateDivider {
    let owner: Int
    let x1: Double
    let y1: Double
    let x2: Double
    let y2: Double
    let box: Box?
}

struct StateLaidOut {
    let width: Double
    let height: Double
    let views: [StateView]
    let nodes: [CNode]
    /// The view of each model node, or -1 (a note's group).
    let viewOf: [Int]
    let routes: [StateRoute]
    let dividers: [StateDivider]
    /// Views in drawing order: the top level, then each group's members, breadth first.
    let order: [Int]
    let measurerFallback: Bool
}

struct StateLayoutOutcome {
    let laidOut: StateLaidOut?
    let error: String?
}

enum StateLayout {
    private static let nodeSep = 40.0
    private static let edgeSep = 16.0
    private static let rankSep = 44.0
    private static let groupPad = 16.0
    private static let regionPad = 10.0
    private static let padX = 16.0
    private static let padY = 10.0
    static let loop = 26.0
    private static let noteWrap = 320.0
    static let bar = 8.0
    static let wrapWidth = 200.0

    /// A state's description lines read between two checks, here and in its spoken label: each is read
    /// as Markdown, and a state may have thousands (they are charged as its label's lines).
    static let descriptionsPerCheck = 256

    /// Pele's small text: notes, descriptions and transition labels, seven eighths of the body size.
    static func smallSize(_ size: Double) -> Double { Js.round(size * 0.875) }

    private static func vertical(_ dir: Dir?) -> Bool { dir == .TB || dir == .BT }

    private static func dirOf(_ d: FlowDirection?) -> Dir {
        switch d {
        case .bt: return .BT
        case .lr: return .LR
        case .rl: return .RL
        default: return .TB
        }
    }

    private static func clamp(_ value: Double, _ lo: Double, _ hi: Double) -> Double { value < lo ? lo : value > hi ? hi : value }

    private static func group(_ dir: Dir, _ padX: Double, _ padTop: Double, _ padBottom: Double) -> CNode {
        let c = cnode(0.0, 0.0)
        c.isGroup = true
        c.dir = dir
        c.padX = padX
        c.padTop = padTop
        c.padBottom = padBottom
        return c
    }

    /// Each class's declarations: every `classDef` of that name's, in order.
    private static func classStyles(_ model: StateModel) -> ClassStyleCache {
        var byName: [[UInt16]: [String]] = [:] // lookup only, never iterated
        for d in model.classDefs { byName[Array(d.id.utf16), default: []].append(contentsOf: d.styles) }
        return ClassStyleCache { name in ElementStyles.resolve(byName[Array(name.utf16)] ?? []) }
    }

    /// Each node's style: its classes' `classDef`s (in class order, `statediagram-*` ones too, from `classes`), then its `style`s.
    private static func styleOf(_ node: StateNode, _ classes: ClassStyleCache) -> ResolvedStyle {
        if node.mermaidClasses.isEmpty && node.styles.isEmpty { return .none }
        var style = ResolvedStyle.none
        for c in node.mermaidClasses { style = ElementStyles.merge(style, classes.of(c)) }
        return ElementStyles.merge(style, ElementStyles.resolve(node.styles))
    }

    /// A label as a measure request: Markdown read, the element's size, weight and slant, wrapped at `wrap`.
    private static func request(_ raw: String, _ size: Double, _ wrap: Double, _ style: ResolvedStyle, _ model: StateModel) -> TextRequest {
        let md = MarkdownLabel.parse(MermaidLexing.jsTrim(raw))
        let weight = style.fontWeight ?? SceneBuilder.labelWeight
        let spans = Planner.labelSpans(md.text, md.spans, weight, style.italic == true)
        return TextRequest(md.text, size: size, maxWidth: model.markdownAutoWrap ? wrap : .infinity, weight: weight, spans: spans)
    }

    /// Measures and lays out `model` with its top level running in `direction`. `measurer` is called
    /// once (the test measurer stands in when it fails). Charges `control` at loop level.
    static func layout(_ model: StateModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ direction: FlowDirection) -> StateLayoutOutcome {
        let size = theme.metrics.fontSize
        let small = smallSize(size)
        let pad = theme.metrics.diagramPadding
        let rootDir = dirOf(direction)
        let nn = model.nodes.count

        // Views: every node but a note's group.
        var index: [[UInt16]: Int] = [:] // lookup only, never iterated
        var views: [StateView] = []
        var viewOf = [Int](repeating: -1, count: nn)
        for i in 0..<nn {
            let node = model.nodes[i]
            if node.shape == .noteGroup { continue }
            let kind: Int
            if node.isGroup {
                kind = node.shape == .divider ? StateKind.region : StateKind.composite
            } else {
                switch node.shape {
                case .rectWithTitle: kind = StateKind.described
                case .start: kind = StateKind.start
                case .end: kind = StateKind.end
                case .choice: kind = StateKind.choice
                case .fork: kind = StateKind.fork
                case .join: kind = StateKind.join
                case .note: kind = StateKind.note
                case .divider: kind = StateKind.hidden
                default: kind = StateKind.state
                }
            }
            viewOf[i] = views.count
            index[Array(node.id.utf16)] = views.count
            views.append(StateView(i, kind))
        }
        let states = views.count
        // Each node's style merges every class it has (`class a,a,…` gives a state many) and reads its
        // declarations, and every classDef is resolved once: one unit each.
        var styleWork = 0
        for node in model.nodes { styleWork += node.mermaidClasses.count + node.styles.count }
        for d in model.classDefs { styleWork += d.styles.count }
        if !control.charge(states + model.edges.count + styleWork) { return StateLayoutOutcome(laidOut: nil, error: "stopped") }

        // The group each view is in, with rings of composite states redeclared inside each other broken.
        var logical = [Int](repeating: -1, count: states)
        for i in 0..<states {
            let parentId = model.nodes[views[i].node].parent
            let parent = parentId.flatMap { index[Array($0.utf16)] }
            if let parent, parent != i, model.nodes[views[parent].node].isGroup { logical[i] = parent } else { logical[i] = -1 }
        }
        breakRings(&logical, states)
        var owners = [Int](repeating: -1, count: states)
        for i in 0..<states {
            guard let noteFor = model.nodes[views[i].node].noteFor, let owner = index[Array(noteFor.utf16)] else { continue }
            owners[i] = owner
            logical[i] = logical[owner]
        }
        func innerDir(_ composite: Int) -> Dir { dirOf(model.nodes[views[composite].node].direction) }
        // Whether the flow around a view runs top to bottom or bottom to top.
        func across(_ i: Int) -> Bool { vertical(logical[i] == -1 ? rootDir : innerDir(logical[i])) }

        var degree = [Int](repeating: 0, count: states)
        var noted = [Bool](repeating: false, count: states)
        // When each view first takes part in a transition: the layout follows this order.
        var appear = [Double](repeating: Double.infinity, count: states)
        var appeared = 0
        var counts = [Int](repeating: 0, count: 2 * states)
        for edge in model.edges {
            guard let src = index[Array(edge.from.utf16)], let dst = index[Array(edge.to.utf16)] else { continue }
            if edge.isNote {
                noted[views[src].kind == StateKind.note ? dst : src] = true
                continue
            }
            counts[2 * src] += 1
            degree[src] = max(degree[src], counts[2 * src])
            counts[2 * dst + 1] += 1
            degree[dst] = max(degree[dst], counts[2 * dst + 1])
            if appear[src] == Double.infinity {
                appear[src] = Double(appeared)
                appeared += 1
            }
            if appear[dst] == Double.infinity {
                appear[dst] = Double(appeared)
                appeared += 1
            }
        }

        // Text, measured in one batch.
        var requests: [TextRequest] = []
        var labelAt = [Int](repeating: -1, count: states)
        var lineAt: [[Int]] = []
        lineAt.reserveCapacity(states)
        let classes = classStyles(model)
        for i in 0..<states {
            let view = views[i]
            let node = model.nodes[view.node]
            let style = theme.sources.style(styleOf(node, classes))
            view.style = style
            let fontSize = style.fontSize ?? size
            var lines: [Int] = []
            switch view.kind {
            case StateKind.composite:
                if !node.label.isEmpty {
                    labelAt[i] = requests.count
                    requests.append(request(node.label, fontSize, 4000.0, style, model))
                }
            case StateKind.note:
                if !node.label.isEmpty {
                    labelAt[i] = requests.count
                    requests.append(request(node.label, small, max(wrapWidth, noteWrap), .none, model))
                }
            case StateKind.state, StateKind.described:
                if !node.label.isEmpty {
                    labelAt[i] = requests.count
                    requests.append(request(node.label, fontSize, wrapWidth, style, model))
                }
                if view.kind == StateKind.described {
                    for (k, line) in node.descriptions.enumerated() {
                        if k % descriptionsPerCheck == descriptionsPerCheck - 1 && !control.charge(0) {
                            return StateLayoutOutcome(laidOut: nil, error: "stopped")
                        }
                        lines.append(requests.count)
                        requests.append(request(line.isEmpty ? " " : line, small, wrapWidth, style, model))
                    }
                }
            default: break
            }
            lineAt.append(lines)
        }
        var edgeLabelAt = [Int](repeating: -1, count: model.edges.count)
        for e in 0..<model.edges.count {
            guard let label = model.edges[e].label, !label.isEmpty else { continue }
            edgeLabelAt[e] = requests.count
            requests.append(request(label, small, wrapWidth, .none, model))
        }
        if !control.charge(requests.count) { return StateLayoutOutcome(laidOut: nil, error: "stopped") }
        var fallback = false
        var measuredOnce = Planner.measureOnce(measurer, requests)
        if !control.charge(0) { return StateLayoutOutcome(laidOut: nil, error: "stopped") }
        if measuredOnce == nil {
            fallback = true
            measuredOnce = TestTextMeasurer().measure(requests)
        }
        let measured = measuredOnce ?? []
        func text(_ at: Int) -> StateText? {
            if at < 0 || at >= measured.count || !(measured[at].width > 0.0) { return nil }
            return StateText(request: requests[at], measured: measured[at])
        }

        // Sizes, as Pele draws each kind.
        var cnodes: [CNode] = []
        for i in 0..<states {
            let view = views[i]
            var c: CNode?
            switch view.kind {
            case StateKind.composite:
                let label = text(labelAt[i])
                view.label = label
                let lh = label?.measured.height ?? 0.0
                view.titleH = lh > 0.0 ? lh + 12.0 : 0.0
                let g = group(innerDir(i), groupPad, view.titleH + groupPad, groupPad)
                g.minW = (label?.measured.width ?? 0.0) + 2.0 * groupPad
                c = g
            case StateKind.region:
                c = group(innerDir(i), regionPad, regionPad, regionPad)
            case StateKind.start:
                view.w = 14.0
                view.h = 14.0
            case StateKind.end:
                view.w = 18.0
                view.h = 18.0
            case StateKind.choice:
                view.w = 30.0
                view.h = 30.0
            case StateKind.fork, StateKind.join:
                let length = clamp(40.0 * Double(degree[i]) + 16.0, 72.0, 320.0)
                view.w = across(i) ? length : bar
                view.h = across(i) ? bar : length
            case StateKind.hidden:
                break
            case StateKind.note:
                let label = text(labelAt[i])
                view.label = label
                view.w = (label?.measured.width ?? 0.0) + 24.0
                view.h = (label?.measured.height ?? 0.0) + 16.0
            default:
                let label = text(labelAt[i])
                view.label = label
                var width = label?.measured.width ?? 0.0
                var height = (label?.measured.height ?? 0.0) + 2.0 * padY
                if view.kind == StateKind.described {
                    height += 14.0
                    for at in lineAt[i] where at >= 0 && at < measured.count {
                        let line = StateText(request: requests[at], measured: measured[at])
                        view.lines.append(line)
                        if line.measured.width > width { width = line.measured.width }
                        height += line.measured.height
                    }
                }
                view.w = max(width + 2.0 * padX, 56.0)
                view.h = height
            }
            let node = c ?? cnode(view.w, view.h)
            // The transitions on one side of a state's box spread along it, clear of its corners (none
            // for a box too short to have room: a label that measures nothing).
            if view.kind == StateKind.state || view.kind == StateKind.described { node.span = max((across(i) ? view.w : view.h) - 24.0, 0.0) }
            cnodes.append(node)
        }

        func add(_ kind: Int, _ c: CNode) -> Int {
            views.append(StateView(-1, kind))
            cnodes.append(c)
            return views.count - 1
        }

        var cedges: [CEdge] = []
        var drawn: [Int] = []
        var edgeLabels: [StateText?] = []
        var loopCount = [Int](repeating: 0, count: states)
        var loopWidth = [Double](repeating: 0.0, count: states)
        var loopHeight = [Double](repeating: 0.0, count: states)
        // A transition between a composite state and a state inside it runs between that state and a
        // point just inside the composite, and is then drawn on to the composite's border.
        var anchors: [Int: Int] = [:] // lookup only, never iterated
        func encloses(_ composite: Int, _ item: Int) -> Bool {
            if !cnodes[composite].isGroup { return false }
            var p = logical[item]
            var hops = 0
            while p != -1 && hops <= states {
                if p == composite { return true }
                p = logical[p]
                hops += 1
            }
            return false
        }
        func anchor(_ composite: Int, _ first: Bool) -> Int {
            anchors[cedges.count] = composite
            appear.append(first ? -1.0 : Double.infinity)
            return add(StateKind.hidden, cnode(0.0, 0.0, composite))
        }
        for e in 0..<model.edges.count {
            let edge = model.edges[e]
            guard var src = index[Array(edge.from.utf16)], var dst = index[Array(edge.to.utf16)] else { continue }
            let label = text(edgeLabelAt[e])
            let lw = label?.measured.width ?? 0.0
            let lh = label?.measured.height ?? 0.0
            let labelW = lw > 0.0 ? lw + 12.0 : 0.0
            if src == dst {
                loopCount[src] += 1
                loopWidth[src] = max(loopWidth[src], labelW)
                loopHeight[src] += lh
            } else if encloses(src, dst) {
                src = anchor(src, true)
            } else if encloses(dst, src) {
                dst = anchor(dst, false)
            }
            drawn.append(e)
            edgeLabels.append(label)
            cedges.append(CEdge(src, dst, 1, labelW, lh > 0.0 ? lh + 4.0 : 0.0))
        }

        // A state with notes, or a composite state with self-transitions, sits in an unseen group of
        // its own: the notes go beside the state, across the flow, without disturbing its transitions.
        for i in 0..<states {
            if owners[i] != -1 { continue }
            let item = cnodes[i]
            // Loops hang off the right, or below when the flow is horizontal, with their labels beyond them.
            var room = 0.0
            if loopCount[i] > 0 {
                let reach = loop + Double(loopCount[i] - 1) * 8.0
                room = across(i) ? reach + loopWidth[i] : reach * 0.75 + 4.0 + loopHeight[i]
                if !item.isGroup {
                    if across(i) {
                        item.w += 2.0 * room
                        item.h = max(item.h, loopHeight[i])
                    } else {
                        item.h += 2.0 * room
                        item.w = max(item.w, loopWidth[i])
                    }
                    room = 0.0
                }
            }
            if !noted[i] && room == 0.0 {
                item.parent = logical[i]
                continue
            }
            let c = across(i) ? group(.LR, room, 0.0, 0.0) : group(.TB, 0.0, room, room)
            c.parent = logical[i]
            appear.append(appear[i])
            cnodes[i].parent = add(StateKind.hidden, c)
        }
        for i in 0..<states where owners[i] != -1 { cnodes[i].parent = cnodes[owners[i]].parent }
        capNesting(cnodes)

        // Numbers the tree so that, at every level, initial states come first and the rest follow in
        // the order the transitions introduce them.
        do {
            let total = cnodes.count
            var members = [[Int]](repeating: [], count: total)
            var top: [Int] = []
            for i in 0..<total {
                let p = cnodes[i].parent
                if p >= 0 { members[p].append(i) } else { top.append(i) }
            }
            let viewKinds = views.map { $0.kind }
            let appearAt = appear
            func initial(_ i: Int) -> Int { viewKinds[i] == StateKind.start ? 0 : 1 }
            let byFlow: (Int, Int) -> Int = { a, b in
                let d = initial(a) - initial(b)
                if d != 0 { return d }
                if appearAt[a] == appearAt[b] { return a - b }
                return appearAt[a] < appearAt[b] ? -1 : 1
            }
            var seq = 0
            StableSort.sort(&top, 0, top.count, byFlow)
            var pending: [Int] = []
            for k in stride(from: top.count - 1, through: 0, by: -1) { pending.append(top[k]) }
            while let i = pending.popLast() {
                cnodes[i].seq = Double(seq)
                seq += 1
                var inside = members[i]
                StableSort.sort(&inside, 0, inside.count, byFlow)
                for k in stride(from: inside.count - 1, through: 0, by: -1) { pending.append(inside[k]) }
            }
        }

        // capNesting leaves no view deeper than the layout takes; this only guards against a cycle.
        if !nestingFits(cnodes) { return StateLayoutOutcome(laidOut: nil, error: "groups nested more than \(PeleLayout.maxNesting) deep") }

        let options = LayeredOptions(nodeSep: nodeSep, edgeSep: edgeSep, rankSep: rankSep, portSep: 20.0, headRoom: markerTrim("arrow_point"))
        let outcome = PeleLayout.layout(cnodes, cedges, rootDir, options, control)
        guard let result = outcome.result else { return StateLayoutOutcome(laidOut: nil, error: outcome.error ?? "layout failed") }
        shiftLayout(cnodes, cedges, pad, pad)
        let width = (result.width + 2.0 * pad).rounded(.up)
        let height = (result.height + 2.0 * pad).rounded(.up)

        // Route points by rounded y, to find the edges that cross a composite's title bar.
        let crossings = Crossings()
        for e in cedges {
            let route = e.route
            var k = 3
            while k < route.count - 3 {
                crossings.add(Js.round(route[k + 1]), route[k])
                k += 3
            }
        }

        // Drawing order: the top level, then each group's members, breadth first.
        let total = cnodes.count
        var children = [[Int]](repeating: [], count: total)
        var order: [Int] = []
        for i in 0..<total {
            let p = cnodes[i].parent
            if p >= 0 { children[p].append(i) } else { order.append(i) }
        }
        var q = 0
        while q < order.count {
            order.append(contentsOf: children[order[q]])
            q += 1
        }

        // Composite titles, placed clear of the edges through their title bars; the lines between regions.
        var dividers: [StateDivider] = []
        for i in order {
            let view = views[i]
            if view.kind != StateKind.composite { continue }
            let c = cnodes[i]
            view.titleX = titleX(c, view.label?.measured.width ?? 0.0, crossings)
            let left = c.x - c.w / 2.0
            let top = c.y - c.h / 2.0
            divide(i, children[i], views, cnodes, left, top + view.titleH, left + c.w, top + c.h, &dividers)
        }

        // Route ends move from the layout box onto the drawn shape.
        let reach = sideReach()
        for k in 0..<cedges.count {
            let ce = cedges[k]
            if ce.src == ce.dst || ce.route.count < 6 || model.edges[drawn[k]].isNote { continue }
            reach.add(ce.dst, endSide(ce.route, ce.route.count - 3, cnodes[ce.dst]), "arrow_point")
        }
        var routes: [StateRoute] = []
        routes.reserveCapacity(cedges.count)
        var loopSeen = [Int](repeating: 0, count: states)
        var loopText = [Double](repeating: 0.0, count: states)
        for k in 0..<cedges.count {
            if !control.charge(1) { return StateLayoutOutcome(laidOut: nil, error: "stopped") }
            let ce = cedges[k]
            let edge = model.edges[drawn[k]]
            let label = edgeLabels[k]
            let endType = edge.isNote ? "none" : "arrow_point"
            let path: EdgePath
            if ce.src == ce.dst {
                let a = cnodes[ce.src]
                let view = views[ce.src]
                let n = loopSeen[ce.src]
                loopSeen[ce.src] = n + 1
                // The loop hangs off a side the flow does not use: the right, or below when the flow is horizontal.
                let side = across(ce.src)
                let w = a.isGroup ? a.w : view.w
                let h = a.isGroup ? a.h : view.h
                let out = (side ? w : h) / 2.0
                let spread = max(min((side ? h : w) / 2.0 - 4.0, 8.0 + Double(n) * 6.0), 2.0)
                let loopReach = loop + Double(n) * 8.0
                let trim = markerTrim(endType) / Js.or(Js.hypotOf(loopReach, spread), 1.0)
                path = loopPath(a, side, out, spread, loopReach, trim)
                // Labels stack beyond the outermost loop, in the order of their transitions.
                let furthest = loop + Double(loopCount[ce.src] - 1) * 8.0
                let lh = label?.measured.height ?? 0.0
                let below = loopText[ce.src] + lh / 2.0
                loopText[ce.src] += lh
                ce.labelX = side ? a.x + out + furthest + 4.0 + ce.labelW / 2.0 : a.x
                ce.labelY = side ? a.y - loopHeight[ce.src] / 2.0 + below : a.y + out + furthest * 0.75 + 4.0 + below
            } else {
                var route = ce.route
                if route.count < 6 {
                    let a = cnodes[ce.src]
                    let b = cnodes[ce.dst]
                    route = [a.x, a.y, 0.0, b.x, b.y, 0.0]
                }
                let leaves = reach.of(ce.src, endSide(route, 0, cnodes[ce.src]))
                let arrives = reach.of(ce.dst, endSide(route, route.count - 3, cnodes[ce.dst]))
                attach(&route, 0, ce.src, cnodes, views)
                attach(&route, route.count - 3, ce.dst, cnodes, views)
                if let composite = anchors[k] {
                    let g = cnodes[composite]
                    let inward = views[ce.src].kind == StateKind.hidden
                    let at = inward ? 0 : route.count - 3
                    let near = (g.dir == .TB || g.dir == .LR) == inward
                    let point: [Double]
                    if vertical(g.dir) {
                        point = [route[at], g.y + (near ? views[composite].titleH - g.h / 2.0 : g.h / 2.0), 0.0]
                    } else {
                        point = [g.x + (near ? -g.w / 2.0 : g.w / 2.0), route[at + 1], 1.0]
                    }
                    route = inward ? point + route : route + point
                }
                path = routePath(route, nil, 0.0, markerTrim(endType), startReach: leaves, endReach: arrives)
            }
            routes.append(StateRoute(edge: drawn[k], path: path, label: label, labelX: ce.labelX, labelY: ce.labelY, src: ce.src, dst: ce.dst))
        }
        return StateLayoutOutcome(
            laidOut: StateLaidOut(
                width: width, height: height, views: views, nodes: cnodes, viewOf: viewOf, routes: routes, dividers: dividers, order: order,
                measurerFallback: fallback
            ),
            error: nil
        )
    }

    /// Pele's state loop: out of `a`'s side across the flow and back, `trim` left for the arrowhead.
    private static func loopPath(_ a: CNode, _ side: Bool, _ out: Double, _ spread: Double, _ reach: Double, _ trim: Double) -> EdgePath {
        // Offsets are given for a loop on the right and turned a quarter for one below.
        func px(_ dx: Double, _ dy: Double) -> Double { a.x + (side ? out + dx : -dy) }
        func py(_ dx: Double, _ dy: Double) -> Double { a.y + (side ? dy : out + dx) }
        let args = [
            px(0.0, -spread), py(0.0, -spread),
            px(reach, -2.0 * spread), py(reach, -2.0 * spread),
            px(reach, 2.0 * spread), py(reach, 2.0 * spread),
            px(reach * trim, spread + spread * trim), py(reach * trim, spread + spread * trim),
        ]
        var edx = px(-reach, -spread) - px(0.0, 0.0)
        var edy = py(-reach, -spread) - py(0.0, 0.0)
        let len = Js.or(Js.hypotOf(edx, edy), 1.0)
        edx /= len
        edy /= len
        return EdgePath([PathOp.MOVE, PathOp.CUBIC], args, 0.0, 0.0, 0.0, 0.0, px(0.0, spread), py(0.0, spread), edx, edy)
    }

    /// Moves a route end from the layout box onto the drawn shape, and spreads the ends along a bar.
    private static func attach(_ route: inout [Double], _ at: Int, _ i: Int, _ cnodes: [CNode], _ views: [StateView]) {
        let c = cnodes[i]
        if c.isGroup { return }
        let view = views[i]
        let isBar = view.kind == StateKind.fork || view.kind == StateKind.join
        let other = at == 0 ? 3 : at - 3
        // 0 is the x axis and 1 the y axis; the end sits on a side that faces along `axis`.
        for axis in [1, 0] {
            let extent = axis == 1 ? c.h : c.w
            let drawnExtent = axis == 1 ? view.h : view.w
            let breadth = axis == 1 ? view.w : view.h
            let center = axis == 1 ? c.y : c.x
            let cross = axis == 1 ? c.x : c.y
            let delta = route[at + axis] - center
            if abs(abs(delta) - extent / 2.0) >= 0.5 { continue }
            route[at + axis] -= Js.sign(delta) * (extent - drawnExtent) / 2.0
            if isBar && breadth > drawnExtent {
                route[at + 1 - axis] = clamp(route[other + 1 - axis], cross - breadth / 2.0 + 6.0, cross + breadth / 2.0 - 6.0)
            }
            return
        }
    }

    /// The lines between the regions among `items`, in the box `left`..`bottom`: side by side or stacked, else outlines.
    private static func divide(
        _ owner: Int, _ items: [Int], _ views: [StateView], _ cnodes: [CNode], _ left: Double, _ top: Double, _ right: Double,
        _ bottom: Double, _ out: inout [StateDivider]
    ) {
        var regions: [Int] = []
        for item in items where views[item].kind == StateKind.region { regions.append(item) }
        if regions.count < 2 { return }
        func lo(_ i: Int, _ x: Bool) -> Double { x ? cnodes[i].x - cnodes[i].w / 2.0 : cnodes[i].y - cnodes[i].h / 2.0 }
        func hi(_ i: Int, _ x: Bool) -> Double { x ? cnodes[i].x + cnodes[i].w / 2.0 : cnodes[i].y + cnodes[i].h / 2.0 }
        for x in [true, false] {
            var sorted = regions
            StableSort.sort(&sorted, 0, sorted.count) { a, b in
                let d = lo(a, x) - lo(b, x)
                return d < 0.0 ? -1 : d > 0.0 ? 1 : a - b
            }
            var apart = true
            for k in 1..<sorted.count where hi(sorted[k - 1], x) > lo(sorted[k], x) + 0.5 { apart = false }
            if !apart { continue }
            for k in 1..<sorted.count {
                let at = (hi(sorted[k - 1], x) + lo(sorted[k], x)) / 2.0
                if x {
                    out.append(StateDivider(owner: owner, x1: at, y1: top, x2: at, y2: bottom, box: nil))
                } else {
                    out.append(StateDivider(owner: owner, x1: left, y1: at, x2: right, y2: at, box: nil))
                }
            }
            return
        }
        // Regions that sit neither side by side nor in a stack each get an outline.
        for r in regions {
            let c = cnodes[r]
            out.append(StateDivider(owner: owner, x1: 0.0, y1: 0.0, x2: 0.0, y2: 0.0, box: Box(c.x - c.w / 2.0, c.y - c.h / 2.0, c.w, c.h)))
        }
    }

    /// Picks where a composite state's title sits in its title bar so that edges entering from above do not cross it.
    private static func titleX(_ c: CNode, _ width: Double, _ crossings: Crossings) -> Double {
        guard let xs = crossings.get(Js.round(c.y - c.h / 2.0)), width != 0.0 else { return c.x }
        let left = c.x - c.w / 2.0
        let half = width / 2.0
        var best = c.x
        var bestGap = -1.0
        for x in [c.x, left + groupPad + half, left + c.w - groupPad - half] {
            var gap = Double.infinity
            for cx in xs where cx > left && cx < left + c.w { gap = min(gap, abs(cx - x) - half) }
            if gap >= 6.0 { return x }
            if gap > bestGap + 0.5 {
                bestGap = gap
                best = x
            }
        }
        return best
    }

    /// Composite states redeclared inside each other form a ring with no way in from the top level:
    /// one member of each ring moves to the top level, which leaves a tree.
    private static func breakRings(_ logical: inout [Int], _ states: Int) {
        var kids = [[Int]](repeating: [], count: states)
        var queue: [Int] = []
        var placed = [Bool](repeating: false, count: states)
        for i in 0..<states {
            if logical[i] == -1 {
                placed[i] = true
                queue.append(i)
            } else {
                kids[logical[i]].append(i)
            }
        }
        var done = 0
        func settle() {
            while done < queue.count {
                for kid in kids[queue[done]] where !placed[kid] {
                    placed[kid] = true
                    queue.append(kid)
                }
                done += 1
            }
        }
        settle()
        var seen = [Int](repeating: -1, count: states)
        for i in 0..<states {
            if placed[i] { continue }
            var ring = i
            while seen[ring] != i {
                seen[ring] = i
                ring = logical[ring]
            }
            logical[ring] = -1
            placed[ring] = true
            queue.append(ring)
            settle()
        }
    }

    /// Keeps every view within the nesting the layout takes: what would sit more than
    /// `PeleLayout.maxNesting` groups deep goes into the deepest group that may still hold members, so
    /// the groups past the cap are drawn empty with their contents beside them. The source alone does not
    /// bound the nesting: Mermaid puts a state where it is first used, so composite states each used in
    /// the one before nest one more each, and regions and the unseen groups for notes and
    /// self-transitions add levels. Breadth first from the top level, no recursion.
    private static func capNesting(_ cnodes: [CNode]) {
        let total = cnodes.count
        var children = [[Int]](repeating: [], count: total)
        var queue: [Int] = []
        for i in 0..<total {
            let p = cnodes[i].parent
            if p >= 0 { children[p].append(i) } else { queue.append(i) }
        }
        // How many groups each view is in, and the group that takes its members: itself, or at the cap
        // the group it is in.
        var depth = [Int](repeating: 0, count: total)
        var host = [Int](repeating: 0, count: total)
        var q = 0
        while q < queue.count {
            let i = queue[q]
            q += 1
            host[i] = depth[i] < PeleLayout.maxNesting ? i : cnodes[i].parent
            for kid in children[i] {
                cnodes[kid].parent = host[i]
                depth[kid] = depth[host[i]] + 1
                queue.append(kid)
            }
        }
    }

    /// Whether no view is nested deeper than the layout takes.
    private static func nestingFits(_ cnodes: [CNode]) -> Bool {
        for c in cnodes {
            var p = c.parent
            var depth = 0
            while p >= 0 {
                depth += 1
                if depth > PeleLayout.maxNesting { return false }
                p = cnodes[p].parent
            }
        }
        return true
    }
}
