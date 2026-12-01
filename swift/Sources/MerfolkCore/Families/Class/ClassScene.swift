// A class diagram's layout and scene: internal. Port changes line by line to ClassScene.kt.
// Arithmetic, sqrt, abs, floor, ceil, min and max only (tools/check-float-ops.sh); min and max on
// doubles are JavaScript's (`Js.min`, `Js.max`), as Kotlin's are. Ids are looked up and compared by
// UTF-16 code units (`[UInt16]` keys), never by Swift's `String ==` (see ClassParser.swift).
//
// After Pele's class renderer (obsidianmd/pele@3a2f075, src/diagrams/class/render.ts and graph.ts,
// MIT, Copyright (c) 2026 kepano; see THIRD_PARTY_NOTICES.md): the graph it draws (namespaces,
// classes, notes, lollipop interfaces; note links and relations), the class box (title compartment
// with annotations, then attributes, then methods), the room it makes for edges and cardinalities,
// the spreading of edge ends along a side, cardinalities beside their ends, and wrapComponents for a
// diagram wider than the viewport. Text is measured with the host's measurer, once, in one batch.
// The markers are Mermaid's (SceneMarkers), and the colours neo-lite's: each class takes a colour
// slot in declaration order, as Mermaid 12.2.0's redux-color does (classBox.ts, styles.js).

enum ClassScene {
    private static let nodeSep = 40.0
    private static let edgeSep = 16.0
    private static let rankSep = 56.0
    private static let groupPad = 20.0
    private static let loop = 26.0

    /// How much further from the middle each later self-relation on a class starts and ends (Pele's 6, under a marker's 12).
    private static let loopStep = 12.0
    private static let padX = 12.0
    private static let titlePad = 8.0
    private static let sectionPad = 6.0
    private static let emptySection = 10.0
    private static let minWidth = 64.0
    private static let fold = 8.0

    /// Dashed and dotted lines: Mermaid 12.2.0's neo look draws both 2 on and 2 off (`generateDashArray`
    /// in `edges.js`), over the stylesheet's `.dashed-line` and `.dotted-line`.
    private static let dashed: [Double] = [2.0, 2.0]
    private static let dotted: [Double] = [2.0, 2.0]

    /// The report's name for moving a diagram's disconnected parts into rows (Pele's wrapComponents).
    static let wrapParts = "wrapParts"

    // Graph node kinds.
    static let namespaceKind = 0
    static let classKind = 1
    static let noteKind = 2
    static let interfaceKind = 3

    /// A node of the drawn graph (Pele's GraphNode): `index` into the model's list of its `kind`.
    final class GNode {
        let kind: Int
        let index: Int
        let elementId: String
        let label: String
        let parentId: String?
        var parent = -1
        var colorIndex = -1

        init(_ kind: Int, _ index: Int, _ elementId: String, _ label: String, _ parentId: String?) {
            self.kind = kind
            self.index = index
            self.elementId = elementId
            self.label = label
            self.parentId = parentId
        }
    }

    /// An edge of the drawn graph: a note's link (`relation` -1) or a relation.
    struct GEdge {
        let relation: Int
        let elementId: String
        let source: Int
        let target: Int
        let label: String?
        let start: MarkerKind?
        let end: MarkerKind?
        let startLabel: String
        let endLabel: String
        let dash: [Double]
    }

    struct Graph {
        let nodes: [GNode]
        let edges: [GEdge]
    }

    private static func marker(_ t: ClassRelationType) -> MarkerKind? {
        switch t {
        case .aggregation: .aggregation
        case .extension_: .extension
        case .composition: .composition
        case .dependency: .dependency
        case .lollipop: .lollipop
        case .none: nil
        }
    }

    /// Pele's buildClassGraph: what is drawn. With `hierarchicalNamespaces` off, only the namespaces
    /// the source declares are kept, each named in full, and what is in another goes to the nearest
    /// declared one around it.
    static func graph(_ model: ClassModel) -> Graph {
        let hierarchical = model.config.hierarchicalNamespaces
        var nodes: [GNode] = []
        var edges: [GEdge] = []
        var namespaceAt: [[UInt16]: Int] = [:] // lookup only, never iterated
        var classAt: [[UInt16]: Int] = [:] // lookup only, never iterated
        var interfaceAt: [[UInt16]: Int] = [:] // lookup only, never iterated
        var nsIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
        for i in 0..<model.namespaces.count { nsIndex[Array(model.namespaces[i].id.utf16)] = i }
        var declared: [[UInt16]: String?] = [:] // lookup only, never iterated
        func declaredAncestor(_ id: String?) -> String? {
            if hierarchical || id == nil { return id }
            var chain: [String] = []
            var current = id
            var found: String?
            var hops = 0
            while let cur = current, hops <= model.namespaces.count {
                hops += 1
                if let d = declared[Array(cur.utf16)] {
                    found = d
                    break
                }
                guard let k = nsIndex[Array(cur.utf16)] else { break }
                let ns = model.namespaces[k]
                if ns.explicit {
                    found = cur
                    break
                }
                chain.append(cur)
                current = ns.parent
            }
            for visited in chain { declared[Array(visited.utf16)] = .some(found) }
            return found
        }
        func group(_ id: String?) -> Int { id.flatMap { namespaceAt[Array($0.utf16)] } ?? -1 }

        for i in 0..<model.namespaces.count {
            let ns = model.namespaces[i]
            if !hierarchical && !ns.explicit { continue }
            namespaceAt[Array(ns.id.utf16)] = nodes.count
            nodes.append(GNode(namespaceKind, i, ns.elementId, hierarchical ? ns.label : ns.id, hierarchical ? ns.parent : nil))
        }
        for node in nodes { node.parent = group(node.parentId) }

        var colorIndex = 0
        for i in 0..<model.classes.count {
            let c = model.classes[i]
            let parentId = declaredAncestor(c.parent)
            classAt[Array(c.id.utf16)] = nodes.count
            let n = GNode(classKind, i, c.elementId, c.label, parentId)
            n.parent = group(parentId)
            n.colorIndex = colorIndex
            colorIndex += 1
            nodes.append(n)
        }
        for i in 0..<model.notes.count {
            let note = model.notes[i]
            let parentId = declaredAncestor(note.parent)
            if let forClass = note.forClass, let target = classAt[Array(forClass.utf16)] {
                edges.append(
                    GEdge(
                        relation: -1, elementId: "link:" + note.id, source: nodes.count, target: target, label: nil, start: nil, end: nil,
                        startLabel: "", endLabel: "", dash: dotted
                    )
                )
            }
            let n = GNode(noteKind, i, note.elementId, note.text, parentId)
            n.parent = group(parentId)
            nodes.append(n)
        }
        // Mermaid leaves every lollipop interface outside the namespaces. Here it stays beside its class.
        for i in 0..<model.interfaces.count {
            let item = model.interfaces[i]
            let owner = classAt[Array(item.classId.utf16)]
            interfaceAt[Array(item.id.utf16)] = nodes.count
            let n = GNode(interfaceKind, i, item.elementId, item.label, nil)
            n.parent = owner.map { nodes[$0].parent } ?? -1
            nodes.append(n)
        }
        for k in 0..<model.relations.count {
            let r = model.relations[k]
            // addRelation swaps in an interface for the lollipop end of a relation with no other marker.
            let startIsInterface = r.type1 == .lollipop && r.type2 == .none
            let endIsInterface = !startIsInterface && r.type2 == .lollipop && r.type1 == .none
            let source = (startIsInterface ? interfaceAt[Array(r.id1.utf16)] : classAt[Array(r.id1.utf16)]) ?? -1
            let target = (endIsInterface ? interfaceAt[Array(r.id2.utf16)] : classAt[Array(r.id2.utf16)]) ?? -1
            edges.append(
                GEdge(
                    relation: k, elementId: r.elementId, source: source, target: target, label: r.title, start: marker(r.type1),
                    end: marker(r.type2), startLabel: r.title1 == "none" ? "" : r.title1, endLabel: r.title2 == "none" ? "" : r.title2,
                    dash: r.dotted ? dashed : []
                )
            )
        }
        return Graph(nodes: nodes, edges: edges)
    }

    // ---- Measuring ----

    /// One line of a compartment: its request index and how it is marked.
    private struct Line {
        let request: Int
        let classifier: String
    }

    /// Everything measured for one graph node.
    private final class Texts {
        var label = -1
        var annotations: [Int] = []
        var attributes: [Line] = []
        var methods: [Line] = []
        var fontSize = 0.0
        var style = ResolvedStyle.none
    }

    /// The measured texts: requests in one batch, and each node's and edge's indices into it.
    private struct Measured {
        let requests: [TextRequest]
        let sizes: [TextMeasurement]
        let nodes: [Texts]
        let edgeLabel: [Int]
        let startCard: [Int]
        let endCard: [Int]
        let fallback: Bool

        func width(_ i: Int) -> Double { i < 0 ? 0.0 : sizes[i].width }

        func height(_ i: Int) -> Double { i < 0 ? 0.0 : sizes[i].height }
    }

    /// `<br>` and the two characters `\n` as line breaks, as Mermaid's labels draw them.
    private static func lines(_ s: String) -> String { MermaidLexing.breakLines(s.replacingAll("\\n", "\n")) }

    /// JavaScript's `s.split(c)`.
    private static func split(_ s: String, _ c: Unicode.Scalar) -> [String] {
        let u = Array(s.utf16)
        var out: [String] = []
        var from = 0
        for i in 0..<u.count where u[i] == ch(c) {
            out.append(utf16String(u[from..<i]))
            from = i + 1
        }
        out.append(utf16String(u[from..<u.count]))
        return out
    }

    /// Each CSS class's declarations: every classDef of that name's, split at commas.
    private static func classStyles(_ model: ClassModel, _ checks: StyleChecks) -> ClassStyleCache {
        var byName: [CodeUnitKey: [FlowClassDef]] = [:] // lookup only, never iterated
        for def in model.classDefs { byName[CodeUnitKey(def.id), default: []].append(def) }
        return ClassStyleCache { name in
            var declarations: [String] = []
            for def in byName[CodeUnitKey(name)] ?? [] {
                if !checks.read(def.styles.count) { break }
                for s in def.styles { declarations.append(contentsOf: split(s, ",")) }
            }
            return ElementStyles.resolve(declarations, checks)
        }
    }

    /// A class's element style: its classDefs' declarations, by its CSS classes (`classes`), then its own.
    /// The CSS class text (charged before, a unit per 16 UTF-16 units) is read a name at a time, each
    /// seen by `checks` as one declaration and one more per `nameText` UTF-16 units of it: a class may
    /// name thousands of long classes.
    private static func classStyle(_ c: ClassNodeModel, _ classes: ClassStyleCache, _ checks: StyleChecks) -> ResolvedStyle {
        var style = ResolvedStyle.none
        let bytes = c.cssClasses.utf8
        var start = bytes.startIndex
        while true {
            // A space is one byte in UTF-8, as one unit in UTF-16, and never part of another character's.
            let end = bytes[start...].firstIndex(of: 0x20) ?? bytes.endIndex
            let name = String(decoding: bytes[start..<end], as: UTF8.self)
            if !checks.read(1 + name.utf16.count / nameText) { return .none }
            style = ElementStyles.merge(style, classes.of(name))
            if end == bytes.endIndex { break }
            start = bytes.index(after: end)
        }
        return ElementStyles.merge(style, ElementStyles.resolve(c.styles, checks))
    }

    /// UTF-16 units of a CSS class name read as one declaration (`classStyle`).
    private static let nameText = 16

    private static func measure(_ model: ClassModel, _ graph: Graph, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control) -> Measured {
        let size = theme.metrics.fontSize
        let small = Js.round(size * 0.875)
        let tiny = Js.round(size * 0.8)
        var requests: [TextRequest] = []
        func add(_ r: TextRequest) -> Int {
            requests.append(r)
            return requests.count - 1
        }
        func memberLine(_ m: ClassMemberModel, _ memberSize: Double) -> Line {
            let text = MermaidLexing.jsTrim(m.displayText)
            let n = text.utf16.count
            let spans = m.classifier == "*" && n > 0 ? [TextSpan(0, n, TextStyle(weight: 400, italic: true))] : []
            return Line(request: add(TextRequest(text, size: memberSize, maxWidth: .infinity, weight: 400, spans: spans)), classifier: m.classifier)
        }
        var texts: [Texts] = []
        texts.reserveCapacity(graph.nodes.count)
        let checks = StyleChecks(control)
        let classes = classStyles(model, checks)
        for node in graph.nodes {
            let t = Texts()
            t.fontSize = size
            switch node.kind {
            case namespaceKind:
                if !node.label.isEmpty { t.label = add(TextRequest(node.label, size: size)) }
            case classKind:
                let c = model.classes[node.index]
                let style = theme.sources.style(classStyle(c, classes, checks))
                t.style = style
                let fontSize = style.fontSize ?? size
                t.fontSize = fontSize
                let memberSize = Js.round(fontSize * 0.875)
                let generic = c.type.isEmpty ? "" : "<" + ClassText.parseGenericTypes(c.type) + ">"
                let title = lines(c.label + generic)
                let italic = style.italic == true
                let n = title.utf16.count
                let spans = italic && n > 0 ? [TextSpan(0, n, TextStyle(weight: 700, italic: true))] : []
                t.label = add(TextRequest(title, size: fontSize, maxWidth: .infinity, weight: 700, spans: spans))
                for a in c.annotations { t.annotations.append(add(TextRequest("«" + MermaidLexing.jsTrim(a) + "»", size: tiny))) }
                for m in c.members { t.attributes.append(memberLine(m, memberSize)) }
                for m in c.methods { t.methods.append(memberLine(m, memberSize)) }
            case noteKind:
                let text = lines(node.label)
                if !text.isEmpty { t.label = add(TextRequest(text, size: small, maxWidth: 260.0)) }
                t.fontSize = small
            default:
                if !node.label.isEmpty { t.label = add(TextRequest(node.label, size: small, maxWidth: 200.0)) }
                t.fontSize = small
            }
            texts.append(t)
        }
        let n = graph.edges.count
        var edgeLabel = [Int](repeating: -1, count: n)
        var startCard = [Int](repeating: -1, count: n)
        var endCard = [Int](repeating: -1, count: n)
        for e in 0..<n {
            let edge = graph.edges[e]
            if let label = edge.label, !label.isEmpty { edgeLabel[e] = add(TextRequest(lines(label), size: small, maxWidth: 200.0)) }
            if !edge.startLabel.isEmpty { startCard[e] = add(TextRequest(edge.startLabel, size: tiny)) }
            if !edge.endLabel.isEmpty { endCard[e] = add(TextRequest(edge.endLabel, size: tiny)) }
        }
        var fallback = false
        var sizes = Planner.measureOnce(measurer, requests)
        if sizes == nil {
            fallback = true
            sizes = TestTextMeasurer().measure(requests)
        }
        return Measured(
            requests: requests, sizes: sizes ?? [], nodes: texts, edgeLabel: edgeLabel, startCard: startCard, endCard: endCard, fallback: fallback
        )
    }

    // ---- Layout: Pele's draw ----

    /// A node's drawn box and compartments (Pele's View).
    private final class View {
        let node: GNode
        var w = 0.0
        var h = 0.0
        var loops = 0
        var titleH = 0.0
        var attributesH = 0.0
        var lineHeight = 0.0
        var tinyHeight = 0.0

        init(_ node: GNode) { self.node = node }
    }

    /// An edge end on a side of a node (Pele's End).
    private struct End {
        let edge: Int
        let at: Int
        let toward: Double
        let order: Int
        let room: Double
        let side: Int
        let after: Bool
    }

    /// A cardinality placed beside an edge end.
    private final class Card {
        let request: Int
        let edge: String
        var x: Double
        var y: Double
        let w: Double
        let h: Double
        let parent: Int

        init(_ request: Int, _ edge: String, _ x: Double, _ y: Double, _ w: Double, _ h: Double, _ parent: Int) {
            self.request = request
            self.edge = edge
            self.x = x
            self.y = y
            self.w = w
            self.h = h
            self.parent = parent
        }
    }

    /// One drawing of the diagram: Pele's `draw(turned, tight)`, before the scene.
    private struct Drawn {
        let width: Double
        let height: Double
        let ox: Double
        let oy: Double
        let views: [View]
        let cnodes: [CNode]
        let cedges: [CEdge]
        let drawn: [Int]
        let loopAt: [Int]
        let cards: [Card]
        let direction: FlowDirection
        let wrapped: Bool
        let tight: Bool
    }

    /// What `draw` came to: a drawing, or why the layout stopped or failed ("stopped" when the `Control` said stop).
    private enum Drawing {
        case done(Drawn)
        case failed(String)
    }

    private static func numberOption(_ value: Double?, _ fallback: Double) -> Double {
        if let value, value > 0 { return Js.min(value, 2000.0) }
        return fallback
    }

    private static func dir(_ d: FlowDirection) -> Dir {
        switch d {
        case .tb: .TB
        case .bt: .BT
        case .lr: .LR
        case .rl: .RL
        }
    }

    /// Pele's `draw`: `turned` lays a diagram that runs across out running down; `tight` gives up the
    /// room that keeps a namespace's name clear of an edge coming in beside it. `maxWidth` (0 for
    /// none) moves disconnected parts into rows when the diagram is wider.
    private static func draw(
        _ model: ClassModel, _ graph: Graph, _ m: Measured, _ theme: Theme, _ control: Control, _ turned: Bool, _ tight: Bool,
        _ maxWidth: Double
    ) -> Drawing {
        let conf = model.config
        let hideEmpty = conf.hideEmptyMembersBox
        let size = theme.metrics.fontSize
        let tiny = Js.round(size * 0.8)
        let baseTinyHeight = Js.round(tiny * 1.4)
        let pad = theme.metrics.diagramPadding
        let rootDir: FlowDirection = turned ? .tb : model.dir
        let nodes = graph.nodes
        let count = nodes.count

        var children = [Int](repeating: 0, count: count)
        for node in nodes where node.parent >= 0 { children[node.parent] += 1 }

        // Namespaces that an edge may cross into are made wide enough for the title to sit beside it.
        var crossed = [Bool](repeating: false, count: count)
        for edge in graph.edges {
            if edge.source < 0 || edge.target < 0 { continue }
            let a = nodes[edge.source].parent
            let b = nodes[edge.target].parent
            if a == b { continue }
            var g = a
            var hops = 0
            while g >= 0 && !crossed[g] && hops <= count {
                crossed[g] = true
                g = nodes[g].parent
                hops += 1
            }
            g = b
            hops = 0
            while g >= 0 && !crossed[g] && hops <= count {
                crossed[g] = true
                g = nodes[g].parent
                hops += 1
            }
        }

        var views: [View] = []
        var cnodes: [CNode] = []
        views.reserveCapacity(count)
        cnodes.reserveCapacity(count)
        for i in 0..<count {
            if !control.charge(1) { return .failed("stopped") }
            let node = nodes[i]
            let t = m.nodes[i]
            let view = View(node)
            view.tinyHeight = baseTinyHeight
            let c: CNode
            let lw = m.width(t.label)
            let lh = m.height(t.label)
            switch node.kind {
            case namespaceKind:
                if children[i] > 0 {
                    c = cnode(0.0, 0.0)
                    c.isGroup = true
                    c.padX = groupPad
                    c.padTop = lh > 0 ? lh + 16 : groupPad
                    c.padBottom = groupPad
                    c.minW = lw + 2 * groupPad - 12 + (crossed[i] && !tight ? Js.min(lw + 24, 240.0) : 0.0)
                } else {
                    view.w = Js.max(lw + 2 * groupPad, 80.0)
                    view.h = lh + 2 * groupPad
                    c = cnode(view.w, view.h)
                }
            case classKind:
                classView(view, t, m, hideEmpty, baseTinyHeight)
                c = cnode(view.w, view.h)
            case noteKind:
                view.w = Js.max(lw + 2 * padX, 40.0)
                view.h = lh + 2 * titlePad
                c = cnode(view.w, view.h)
            default:
                view.w = Js.max(lw, 12.0) + 4
                view.h = Js.max(lh, 12.0)
                c = cnode(view.w, view.h)
            }
            c.parent = node.parent
            c.seq = Double(i)
            views.append(view)
            cnodes.append(c)
        }

        var cedges: [CEdge] = []
        var drawn: [Int] = []
        var startRoom: [Double] = []
        var endRoom: [Double] = []
        // Edges leave one side of a class and arrive at the other, so a class with many of them
        // is widened until they, and the text at their ends, fit side by side.
        var crowd = [Double](repeating: 0.0, count: count * 4)
        func meet(_ item: Int, _ slot: Int, _ room: Double) {
            crowd[item * 4 + slot] += 1
            if room > crowd[item * 4 + slot + 1] { crowd[item * 4 + slot + 1] = room }
        }
        for e in 0..<graph.edges.count {
            let edge = graph.edges[e]
            if edge.source < 0 || edge.target < 0 { continue }
            let lw = m.width(m.edgeLabel[e])
            let lh = m.height(m.edgeLabel[e])
            let startW = m.width(m.startCard[e])
            let endW = m.width(m.endCard[e])
            if edge.source == edge.target {
                views[edge.source].loops += 1
                cnodes[edge.source].w += 2 * (loop + (lw > 0 ? lw + 12 : 0.0))
            } else {
                meet(edge.source, 0, startW)
                meet(edge.target, 2, endW)
            }
            startRoom.append(startW)
            endRoom.append(endW)
            drawn.append(e)
            cedges.append(CEdge(edge.source, edge.target, 1, lw > 0 ? lw + 12 : 0.0, lh > 0 ? lh + 4 : 0.0))
        }

        let vertical = rootDir == .tb || rootDir == .bt
        if vertical {
            for i in 0..<views.count where views[i].node.kind == classKind {
                var need = 0.0
                var slot = 0
                while slot < 4 {
                    let n = crowd[i * 4 + slot]
                    let room = crowd[i * 4 + slot + 1]
                    if n > 1 { need = Js.max(need, (n - 1) * (room > 0 ? room + 24 : 14.0) + 24) }
                    slot += 2
                }
                need = Js.min(need, 480.0)
                if need > views[i].w {
                    cnodes[i].w += need - views[i].w
                    views[i].w = need
                }
            }
        }

        var lettered = false
        for i in 0..<drawn.count where startRoom[i] > 0 || endRoom[i] > 0 {
            lettered = true
            break
        }
        // Cardinalities at both ends of a vertical edge need room for their height between the ranks.
        var tallCards = 0.0
        if vertical {
            func cardHeight(_ k: Int) -> Double { k < 0 ? 0.0 : Js.max(baseTinyHeight, m.height(k)) }
            for e in drawn { tallCards = Js.max(tallCards, cardHeight(m.startCard[e]) + cardHeight(m.endCard[e]) - 2 * baseTinyHeight) }
        }
        let options = LayeredOptions(
            nodeSep: numberOption(conf.nodeSpacing, nodeSep), edgeSep: edgeSep,
            rankSep: numberOption(conf.rankSpacing, lettered ? rankSep + 16 : rankSep) + tallCards, portSep: 20.0, apart: true
        )
        let outcome = PeleLayout.layout(cnodes, cedges, dir(rootDir), options, control)
        guard let layout = outcome.result else { return .failed(outcome.error ?? "layout failed") }

        // Every edge reaches the middle of a side. Where several share a side they are spread along
        // it, in the order of where they come from. An end with text runs straight for the length of
        // the text, which sits beside it on the side the line then bends toward, away from the
        // neighbours that bend the other way. Neighbours are set apart far enough for the text between them.
        var sideKeys: [Int] = []
        var sides: [Int: [End]] = [:] // lookup only; iterated through sideKeys
        func attach(_ e: Int, _ at: Int, _ item: Int, _ room: Double, _ order: Int) -> End? {
            let c = cnodes[item]
            let side = endSide(cedges[e].route, at, c)
            if side < 0 { return nil }
            let slack = (c.w - views[item].w) / 2
            if side == 1 { cedges[e].route[at] -= slack } else if side == 3 { cedges[e].route[at] += slack }
            let route = cedges[e].route
            let across = side & 1
            let toward = route[(at == 0 ? 3 : at - 3) + across]
            let bend = toward - route[at + across]
            let end = End(edge: e, at: at, toward: toward, order: order, room: room, side: side, after: across == 1 ? bend > 0 : bend >= 0)
            let key = item * 4 + side
            if sides[key] != nil {
                sides[key]?.append(end)
            } else {
                sideKeys.append(key)
                sides[key] = [end]
            }
            return end
        }
        var starts = [End?](repeating: nil, count: cedges.count)
        var ends = [End?](repeating: nil, count: cedges.count)
        for i in 0..<cedges.count {
            let ce = cedges[i]
            let routed = ce.src != ce.dst && ce.route.count >= 6
            starts[i] = routed ? attach(i, 0, ce.src, startRoom[i], i) : nil
            ends[i] = routed ? attach(i, cedges[i].route.count - 3, ce.dst, endRoom[i], i) : nil
        }
        // Whether a point lies on the border of one of the namespaces around a class.
        func onBorder(_ item: Int, _ x: Double, _ y: Double) -> Bool {
            var g = cnodes[item].parent
            var hops = 0
            while g >= 0 && hops < 10000 {
                let c = cnodes[g]
                let dx = abs(x - c.x)
                let dy = abs(y - c.y)
                if (abs(dy - c.h / 2) < 0.5 && dx <= c.w / 2 + 0.5) || (abs(dx - c.w / 2) < 0.5 && dy <= c.h / 2 + 0.5) { return true }
                g = cnodes[g].parent
                hops += 1
            }
            return false
        }
        var gaps: [Double] = []
        for key in sideKeys {
            guard let list = sides[key], list.count >= 2 else { continue }
            let item = key >> 2
            let across = key & 1
            let length = across == 1 ? views[item].h : views[item].w
            var order = [Int](0..<list.count)
            StableSort.sort(&order, 0, order.count) { a, b in
                let d = list[a].toward - list[b].toward
                return d != 0.0 && !d.isNaN ? Js.order(d) : Js.order(Double(list[a].order - list[b].order))
            }
            let sorted = order.map { list[$0] }
            if gaps.count < sorted.count { gaps = [Double](repeating: 0.0, count: sorted.count) }
            var total = 0.0
            for j in 0..<(sorted.count - 1) {
                let a = sorted[j]
                let b = sorted[j + 1]
                var gap = across == 1 ? 20.0 : 24.0
                if a.room > 0 && a.after { gap += across == 1 ? baseTinyHeight + 6 : a.room }
                if b.room > 0 && !b.after { gap += across == 1 ? baseTinyHeight + 6 : b.room }
                gaps[j] = gap
                total += gap
            }
            let scale = Js.min(1.0, (length - 24) / total)
            if scale <= 0 { continue }
            var at = (across == 1 ? cnodes[item].y : cnodes[item].x) - (total * scale) / 2
            for j in 0..<sorted.count {
                let e = sorted[j].edge
                let route = cedges[e].route
                let end = sorted[j].at
                // An edge that crosses the border of the class's namespace close by runs straight to
                // it: the point where it crosses moves into line with its end.
                let step = end == 0 ? 3 : -3
                let first = end + step
                var border = -1
                var k = first
                while k >= 0 && k < route.count && abs(route[k + across] - route[first + across]) < 0.5 {
                    if onBorder(item, route[k], route[k + 1]) {
                        border = k
                        break
                    }
                    k += step
                }
                if border >= 0 && abs(route[first + across] - at) <= 24 {
                    k = first
                    while k != border + step {
                        cedges[e].route[k + across] = at
                        k += step
                    }
                }
                cedges[e].route[end + across] = at
                if j < sorted.count - 1 { at += gaps[j] * scale }
            }
        }

        func straighten(_ e: Int, _ end: End?, _ room: Double, _ first: Bool) {
            guard let end, room > 0 else { return }
            let route = cedges[e].route
            let across = end.side & 1
            let at = first ? 0 : route.count - 3
            let along = at + 1 - across
            let reach = abs(route[(first ? 3 : at - 3) + 1 - across] - route[along])
            let length = Js.min(across == 1 ? room + 10 : baseTinyHeight + 6, reach * 0.35)
            if length < 4 { return }
            var point = [route[at], route[at + 1], route[at + 2]]
            point[1 - across] += (end.side == 0 || end.side == 3 ? -1.0 : 1.0) * length
            let insert = first ? 3 : at
            var out = [Double](repeating: 0.0, count: route.count + 3)
            for k in 0..<insert { out[k] = route[k] }
            out[insert] = point[0]
            out[insert + 1] = point[1]
            out[insert + 2] = point[2]
            for k in insert..<route.count { out[k + 3] = route[k] }
            cedges[e].route = out
        }
        for i in 0..<cedges.count {
            straighten(i, starts[i], startRoom[i], true)
            straighten(i, ends[i], endRoom[i], false)
        }

        var minX = 0.0
        var minY = 0.0
        var maxX = layout.width
        var maxY = layout.height
        var cards: [Card] = []
        func card(_ edge: String, _ parent: Int, _ request: Int, _ width: Double, _ x: Double, _ y: Double, _ side: Int, _ after: Bool) {
            if request < 0 { return }
            let h = Js.max(baseTinyHeight, m.height(request))
            var cx = x
            var cy = y
            if (side & 1) == 1 {
                cx += (side == 3 ? -1.0 : 1.0) * (5 + width / 2)
                cy += (after ? 1.0 : -1.0) * (7 + h / 2)
            } else {
                cx += (after ? 1.0 : -1.0) * (9 + width / 2)
                cy += (side == 0 ? -1.0 : 1.0) * (3 + h / 2)
            }
            cards.append(Card(request, edge, cx, cy, width, h, parent))
            minX = Js.min(minX, cx - width / 2)
            maxX = Js.max(maxX, cx + width / 2)
            minY = Js.min(minY, cy - h / 2)
            maxY = Js.max(maxY, cy + h / 2)
        }
        var loopSeen = [Int](repeating: 0, count: count)
        var loopLabels = [Double](repeating: 0.0, count: count)
        var loopAt = [Int](repeating: 0, count: cedges.count)
        for i in 0..<cedges.count {
            let ce = cedges[i]
            let e = drawn[i]
            let route = ce.route
            if ce.src == ce.dst {
                let k = loopSeen[ce.src]
                loopSeen[ce.src] = k + 1
                loopAt[i] = k
                let c = cnodes[ce.src]
                let view = views[ce.src]
                let x = c.x + view.w / 2
                let spread = Js.min(view.h / 2 - 4, 8 + Double(k) * loopStep)
                let id = graph.edges[e].elementId
                card(id, ce.src, m.startCard[e], startRoom[i], x, c.y - spread, 1, false)
                card(id, ce.dst, m.endCard[e], endRoom[i], x, c.y + spread, 1, true)
                // Not Pele's `+ k * 8`, which drew the labels over each other: every label beyond the
                // outermost loop, side by side in loop order, inside the width the loops reserved.
                ce.labelX = c.x + view.w / 2 + loop + Double(view.loops - 1) * 8 + 4 + loopLabels[ce.src] + ce.labelW / 2
                loopLabels[ce.src] += ce.labelW
                ce.labelY = c.y
            } else if route.count >= 6 {
                let last = route.count - 3
                let from = starts[i]
                let to = ends[i]
                let id = graph.edges[e].elementId
                card(id, ce.src, m.startCard[e], startRoom[i], route[0], route[1], from?.side ?? 2, from?.after ?? true)
                card(id, ce.dst, m.endCard[e], endRoom[i], route[last], route[last + 1], to?.side ?? 0, to?.after ?? true)
            }
        }

        var wrapped = false
        if maxWidth > 0 && maxX - minX + 2 * pad > maxWidth {
            var cardNodes: [CNode] = []
            for item in cards {
                let c = cnode(item.w, item.h, item.parent)
                c.x = item.x
                c.y = item.y
                cardNodes.append(c)
            }
            if let result = wrapComponents(cnodes + cardNodes, cedges, Js.max(1.0, maxWidth - 2 * pad), numberOption(conf.nodeSpacing, nodeSep)) {
                for k in 0..<cards.count {
                    cards[k].x = cardNodes[k].x
                    cards[k].y = cardNodes[k].y
                }
                minX = 0.0
                minY = 0.0
                maxX = result.width
                maxY = result.height
                wrapped = true
            }
        }
        let ox = pad - minX
        let oy = pad - minY
        return .done(
            Drawn(
                width: (maxX - minX + 2 * pad).rounded(.up), height: (maxY - minY + 2 * pad).rounded(.up), ox: ox, oy: oy, views: views,
                cnodes: cnodes, cedges: cedges, drawn: drawn, loopAt: loopAt, cards: cards, direction: rootDir, wrapped: wrapped, tight: tight
            )
        )
    }

    /// Pele's classView: the box's size from its measured title, annotations and members.
    private static func classView(_ view: View, _ t: Texts, _ m: Measured, _ hideEmpty: Bool, _ baseTinyHeight: Double) {
        let fontSize = t.fontSize
        let memberSize = Js.round(fontSize * 0.875)
        var lineHeight = Js.round(memberSize * 1.5)
        // A measurer whose lines are taller than Pele's line height gets its own.
        for line in t.attributes { lineHeight = Js.max(lineHeight, m.height(line.request)) }
        for line in t.methods { lineHeight = Js.max(lineHeight, m.height(line.request)) }
        var tinyHeight = baseTinyHeight
        for a in t.annotations { tinyHeight = Js.max(tinyHeight, m.height(a)) }
        var inner = m.width(t.label)
        var annotationsH = 0.0
        for a in t.annotations {
            inner = Js.max(inner, m.width(a))
            annotationsH += tinyHeight
        }
        for line in t.attributes { inner = Js.max(inner, m.width(line.request)) }
        for line in t.methods { inner = Js.max(inner, m.width(line.request)) }
        let sections = !(hideEmpty && t.attributes.isEmpty && t.methods.isEmpty)
        func section(_ count: Int) -> Double { !sections ? 0.0 : count > 0 ? 2 * sectionPad + Double(count) * lineHeight : emptySection }
        let titleH = 2 * titlePad + annotationsH + Js.max(m.height(t.label), Js.round(fontSize * 1.5))
        view.titleH = titleH
        view.attributesH = section(t.attributes.count)
        view.lineHeight = lineHeight
        view.tinyHeight = tinyHeight
        view.w = Js.max(inner + 2 * padX, minWidth)
        view.h = titleH + view.attributesH + section(t.methods.count)
    }

    // ---- Entry points ----

    private static let noRange = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)

    /// `ClassFamily.scene`.
    /// From the start of the earliest class, relation or note to the end of the latest: an `MF3006`'s range.
    private static func diagramRange(_ model: ClassModel) -> SourceRange {
        var first: SourceRange?
        var last: SourceRange?
        func add(_ r: SourceRange) {
            if first == nil || r.start < (first?.start ?? 0) { first = r }
            if last == nil || r.end > (last?.end ?? 0) { last = r }
        }
        for c in model.classes { add(c.range) }
        for r in model.relations { add(r.range) }
        for n in model.notes { add(n.range) }
        guard let f = first, let l = last else { return noRange }
        return SourceRange(start: f.start, end: l.end, startLine: f.startLine, startColumn: f.startColumn, endLine: l.endLine, endColumn: l.endColumn)
    }

    static func scene(
        _ model: ClassModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, viewport: Viewport, policy: LayoutPolicy,
        prior: AdaptationDecision?
    ) -> SceneResult {
        let graph = graph(model)
        if graph.nodes.count + graph.edges.count > PeleLayout.maxItems {
            return SceneResult(
                nil,
                [
                    Diagnostic(
                        code: .tooLargeToLayOut, severity: .error,
                        message: "The diagram has \(graph.nodes.count + graph.edges.count) classes, notes, namespaces and relations to lay out; the limit is \(PeleLayout.maxItems)",
                        range: diagramRange(model)
                    )
                ]
            )
        }
        // The classes' styles read each class's CSS class text and declarations, and every classDef's
        // declarations once: one unit per 16 UTF-16 units of that text and one per declaration.
        var styleWork = 0
        for c in model.classes { styleWork += c.cssClasses.utf16.count / 16 + c.styles.count }
        for d in model.classDefs { styleWork += d.styles.count }
        if !control.charge(graph.nodes.count + graph.edges.count + styleWork) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let measured = measure(model, graph, measurer, theme, control)
        if !control.charge(0) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let budget = viewport.budget(theme.metrics.fontSize)
        let adaptive = policy == .adaptive && budget != Double.infinity
        let maxWidth = adaptive ? budget : 0.0
        var layouts = 0
        func attempt(_ turned: Bool, _ tight: Bool) -> Drawing {
            layouts += 1
            return draw(model, graph, measured, theme, control, turned, tight, maxWidth)
        }
        // Pele's tighten: loose, and tight instead when loose does not fit and tight is narrower.
        func fitted(_ turned: Bool) -> Drawing {
            let loose = attempt(turned, false)
            guard case .done(let l) = loose else { return loose }
            if !adaptive || l.width <= maxWidth { return loose }
            let tight = attempt(turned, true)
            guard case .done(let t) = tight else { return tight }
            return t.width < l.width ? tight : loose
        }
        let flip = FlipPolicy.of(canFlip: adaptive && ClassFamily.canFlip(model), budget: budget, streaming: viewport.streaming, prior: prior)
        var turned = false
        var chosen: Drawing
        if flip.holds {
            // While a turn holds, across is not laid out at all.
            chosen = fitted(true)
            if case .done = chosen { turned = true }
        } else {
            let first = fitted(false)
            chosen = first
            // Pele's turnToFit: down instead when across does not fit, the width is under its breakpoint
            // (640), and down is narrower. After a turn, FlipPolicy's rule says whether it stays (the
            // breakpoint is for a new turn only).
            if case .done(let across) = first, flip.tries(across.width) && (maxWidth < 640 || flip.priorFlipped) {
                let down = fitted(true)
                if case .done(let d) = down {
                    if flip.narrower(d.width, across.width) {
                        chosen = down
                        turned = true
                    }
                } else {
                    chosen = down
                }
            }
        }
        let drawn: Drawn
        switch chosen {
        case .done(let d): drawn = d
        case .failed(let error):
            if control.stopReason != nil || error == "stopped" { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
            return SceneResult(nil, [Merfolk.layoutFailedDiagnostic(error, diagramRange(model))])
        }
        var adaptations: [String] = []
        if drawn.tight { adaptations.append(Adaptations.compactSpacing) }
        if turned { adaptations.append(Adaptations.flipDirection) }
        if drawn.wrapped { adaptations.append(wrapParts) }
        let fits = drawn.width <= budget
        let floor = viewport.widthClass.floor
        let fitText = !viewport.widthClass.isBounded || !(drawn.width > floor) ? theme.metrics.fontSize : theme.metrics.fontSize * (floor / drawn.width)
        let report = AdaptationReport(
            adaptations, measured.fallback, policy, viewport.widthClass, drawn.direction, nil, 0, fits, fitText, 1, layouts,
            turned ? .flippedDecision : .none
        )
        let scene = build(model, graph, measured, drawn, theme, control, report)
        if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    // ---- The size guess ----

    /// `EstimatedSize.of` for a class diagram: counts only, no text measured. Boxes from their
    /// characters (7 points each), ranks from the relations (each relation's second class a rank
    /// below its first, the longest path, at most 32 rounds), Pele's spacing; turned to run down when
    /// the policy adapts and across does not fit, as the scene does.
    static func estimate(_ model: ClassModel, viewport: Viewport, policy: LayoutPolicy) -> EstimatedSize {
        if model.isEmpty { return .zero }
        let metrics = Theme.neoLite.metrics
        let n = model.classes.count + model.notes.count + model.interfaces.count
        var w = [Double](repeating: 0.0, count: n)
        var h = [Double](repeating: 0.0, count: n)
        var at: [[UInt16]: Int] = [:] // lookup only, never iterated
        var k = 0
        for c in model.classes {
            var chars = c.label.utf16.count + (c.type.isEmpty ? 0 : c.type.utf16.count + 2)
            for m in c.members { chars = max(chars, m.displayText.utf16.count) }
            for m in c.methods { chars = max(chars, m.displayText.utf16.count) }
            w[k] = Js.max(minWidth, 2 * padX + 7.0 * Double(chars))
            h[k] = 2 * titlePad + 21 + 15.0 * Double(c.annotations.count)
                + (c.members.isEmpty ? emptySection : 2 * sectionPad + 18.0 * Double(c.members.count))
                + (c.methods.isEmpty ? emptySection : 2 * sectionPad + 18.0 * Double(c.methods.count))
            at[Array(c.id.utf16)] = k
            k += 1
        }
        for note in model.notes {
            w[k] = Js.max(40.0, 2 * padX + 6.5 * Js.min(Double(note.text.utf16.count), 40.0))
            h[k] = 2 * titlePad + 17
            k += 1
        }
        for item in model.interfaces {
            w[k] = 6.5 * Double(item.label.utf16.count) + 4
            h[k] = 17.0
            at[Array(item.id.utf16)] = k
            k += 1
        }
        var rank = [Int](repeating: 0, count: n)
        var round = 0
        var changed = true
        while changed && round < 32 {
            changed = false
            round += 1
            for r in model.relations {
                guard let a = at[Array(r.id1.utf16)], let b = at[Array(r.id2.utf16)] else { continue }
                if a != b && rank[b] < rank[a] + 1 && rank[a] + 1 < n {
                    rank[b] = rank[a] + 1
                    changed = true
                }
            }
        }
        var ranks = 1
        for i in 0..<n { ranks = max(ranks, rank[i] + 1) }
        var sumW = [Double](repeating: 0.0, count: ranks)
        var sumH = [Double](repeating: 0.0, count: ranks)
        var maxW = [Double](repeating: 0.0, count: ranks)
        var maxH = [Double](repeating: 0.0, count: ranks)
        var count = [Int](repeating: 0, count: ranks)
        for i in 0..<n {
            let r = rank[i]
            sumW[r] += w[i]
            sumH[r] += h[i]
            maxW[r] = Js.max(maxW[r], w[i])
            maxH[r] = Js.max(maxH[r], h[i])
            count[r] += 1
        }
        let pad = 2 * metrics.diagramPadding
        func guess(_ across: Bool) -> EstimatedSize {
            var width = 0.0
            var height = 0.0
            for r in 0..<ranks {
                let gaps = nodeSep * Double(max(0, count[r] - 1))
                if across {
                    width += maxW[r]
                    height = Js.max(height, sumH[r] + gaps)
                } else {
                    width = Js.max(width, sumW[r] + gaps)
                    height += maxH[r]
                }
            }
            if across { width += rankSep * Double(ranks - 1) } else { height += rankSep * Double(ranks - 1) }
            return EstimatedSize(width: width + pad, height: height + pad)
        }
        let across = model.dir == .lr || model.dir == .rl
        let authored = guess(across)
        if policy != .adaptive || !across { return authored }
        let budget = viewport.budget(metrics.fontSize)
        if authored.width <= budget || budget >= 640 { return authored }
        let down = guess(false)
        return down.width < authored.width ? down : authored
    }

    // ---- The scene ----

    private static func literal(_ color: Rgba?) -> ColorRef? { color.map { .literal($0) } }

    private static func paint(_ color: Rgba?, _ token: ColorRef) -> ColorRef? {
        guard let color else { return token }
        if color.alpha == 0 { return nil }
        return .literal(color)
    }

    private static let transparent = ColorRef.literal(Rgba(0, 0, 0, 0))

    /// The padding of the patch behind an edge label.
    private static let labelPadX = 4.0
    private static let labelPadY = 1.0

    private static func build(
        _ model: ClassModel, _ graph: Graph, _ m: Measured, _ d: Drawn, _ theme: Theme, _ control: Control, _ report: AdaptationReport
    ) -> Scene {
        let g = theme.geometry
        let ox = d.ox
        let oy = d.oy
        let lineColor = ColorRef.token(Tokens.lineColor)
        let textColor = ColorRef.token(Tokens.nodeTextColor)
        let mainBkg = ColorRef.token(Tokens.mainBkg)
        // A namespace: Mermaid's `.cluster rect` (clusterBkg, clusterBorder) as the closest tokens neo-lite has.
        let nsFill = ColorRef.token(Tokens.mainBkg)
        let nsBorder = ColorRef.token(Tokens.edgeLabelBackground)
        // A note: Mermaid's noteBkgColor and noteBorderColor (#fff5ad, #FACC15), as palette slot 7 (yellow).
        let noteFill = ColorRef.token(Tokens.clusterFill(7))
        let noteBorder = ColorRef.token(Tokens.clusterBorder(7))
        let nodes = graph.nodes

        var clusterOps: [DrawOp] = []
        var edgeOps: [DrawOp] = []
        var titleOps: [DrawOp] = []
        var labelOps: [DrawOp] = []
        var cardOps: [DrawOp] = []
        var nodeOps: [DrawOp] = []
        var nodeElements: [SceneElement] = []
        var edgeElements: [SceneElement] = []
        var clusterElements: [SceneElement] = []

        let crossings = Crossings()
        if let first = nodes.first, first.kind == namespaceKind {
            for ce in d.cedges { markCrossings(crossings, ce.route) }
        }
        func text(_ i: Int, _ left: Double, _ top: Double, _ width: Double, _ align: TextAlign, _ color: ColorRef) -> DrawOp.Text {
            SceneText.placed(m.requests[i], m.sizes[i], left: left, top: top, width: width, align: align, color: color)
        }
        func centered(_ i: Int, _ cx: Double, _ cy: Double, _ color: ColorRef) -> DrawOp.Text {
            SceneText.centered(m.requests[i], m.sizes[i], centerX: cx, centerY: cy, color: color)
        }

        // Namespaces: outer before inner, as the graph lists them (a parent before its children).
        var order = ReadingOrder()
        var boxes = [Box?](repeating: nil, count: nodes.count)
        for i in 0..<nodes.count {
            let node = nodes[i]
            if node.kind != namespaceKind { continue }
            if !control.charge(1) { break }
            let ns = model.namespaces[node.index]
            let view = d.views[i]
            let c = d.cnodes[i]
            let w = c.isGroup ? c.w : view.w
            let h = c.isGroup ? c.h : view.h
            let x = c.x + ox
            let y = c.y + oy
            let box = Box(x - w / 2, y - h / 2, w, h)
            boxes[i] = box
            var ops: [DrawOp] = []
            ops.append(.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, nsFill, Stroke(nsBorder, g.clusterStrokeWidth, []))))
            let t = m.nodes[i].label
            if t >= 0 {
                let lw = m.width(t)
                let lh = m.height(t)
                let titleX = c.isGroup ? clusterTitleX(c, lw, crossings, groupPad) : c.x
                let titleY = y - h / 2 + 8 + lh / 2
                let title = centered(t, titleX + ox, titleY, .token(Tokens.titleColor))
                if c.isGroup && titleCrossed(c, lw, titleX, crossings) {
                    let b = title.box
                    titleOps.append(.group(DrawOp.Group(ns.elementId, [.rect(DrawOp.Rect(b.x - 2, b.y, b.width + 4, b.height, 0.0, nsFill, nil)), .text(title)])))
                } else {
                    ops.append(.text(title))
                }
            }
            clusterOps.append(.group(DrawOp.Group(ns.elementId, ops)))
        }

        // Edges.
        for k in 0..<d.cedges.count {
            if !control.charge(1) { break }
            let ce = d.cedges[k]
            let e = d.drawn[k]
            let edge = graph.edges[e]
            let startTrim = edge.start.map { SceneMarkers.lineOffset($0) } ?? 0.0
            let endTrim = edge.end.map { SceneMarkers.lineOffset($0) } ?? 0.0
            let path: EdgePath
            if ce.src == ce.dst {
                let c = d.cnodes[ce.src]
                let view = d.views[ce.src]
                let n = Double(d.loopAt[k])
                let x = c.x + ox + view.w / 2
                let y = c.y + oy
                let spread = Js.min(view.h / 2 - 4, 8 + n * loopStep)
                let reach = loop + n * 8
                path = EdgePath(
                    [PathOp.MOVE, PathOp.CUBIC],
                    [x + startTrim, y - spread, x + reach + startTrim, y - spread, x + reach + endTrim, y + spread, x + endTrim, y + spread],
                    x, y - spread, -1.0, 0.0, x, y + spread, -1.0, 0.0
                )
            } else {
                var r = 0
                while r < ce.route.count {
                    ce.route[r] += ox
                    ce.route[r + 1] += oy
                    r += 3
                }
                if ce.route.count < 6 {
                    // No route: centre to centre (an edge between a namespace and something in it).
                    let a = d.cnodes[ce.src]
                    let b = d.cnodes[ce.dst]
                    ce.route = [a.x + ox, a.y + oy, 0.0, b.x + ox, b.y + oy, 0.0]
                }
                path = routePath(ce.route, nil, startTrim, endTrim)
            }
            var ops: [DrawOp] = []
            var hit: [Point] = []
            ops.append(.path(DrawOp.Path(commands(path, &hit), nil, Stroke(lineColor, g.strokeWidth, edge.dash))))
            var bounds = hit
            if let start = edge.start {
                let placed = SceneMarkers.place(
                    start, path.sx, path.sy, path.sdx, path.sdy, line: lineColor, background: background(start, mainBkg), lineWidth: g.strokeWidth
                )
                ops.append(contentsOf: placed.ops)
                bounds.append(contentsOf: placed.points)
                hit.insert(Point(path.sx, path.sy), at: 0)
            }
            if let end = edge.end {
                let placed = SceneMarkers.place(
                    end, path.ex, path.ey, path.edx, path.edy, line: lineColor, background: background(end, mainBkg), lineWidth: g.strokeWidth
                )
                ops.append(contentsOf: placed.ops)
                bounds.append(contentsOf: placed.points)
                hit.append(Point(path.ex, path.ey))
            }
            edgeOps.append(.group(DrawOp.Group(edge.elementId, ops)))
            var labelBox: Box?
            let li = m.edgeLabel[e]
            if li >= 0 && m.width(li) > 0 {
                let t = centered(li, ce.labelX + ox, ce.labelY + oy, textColor)
                let group = SceneText.withBackground(t, fill: .token(Tokens.edgeLabelBackground), paddingX: labelPadX, paddingY: labelPadY)
                labelOps.append(.group(DrawOp.Group(edge.elementId, group)))
                let lb = SceneText.backgroundBox(t, paddingX: labelPadX, paddingY: labelPadY)
                labelBox = lb
                bounds.append(Point(lb.x, lb.y))
                bounds.append(Point(lb.x + lb.width, lb.y + lb.height))
            }
            edgeElements.append(
                SceneElement(
                    edge.elementId, .edge, boundsOf(bounds), .polyline(HitShape.Polyline(hit, g.strokeWidth / 2)), labelBox,
                    edgeWords(model, graph, edge), 0, nil, edgeRange(model, edge)
                )
            )
        }
        // Cardinalities, each with its edge.
        for item in d.cards {
            cardOps.append(.group(DrawOp.Group(item.edge, [.text(centered(item.request, item.x + ox, item.y + oy, textColor))])))
        }

        // Nodes.
        for i in 0..<nodes.count {
            let node = nodes[i]
            if node.kind == namespaceKind { continue }
            if !control.charge(1) { break }
            let view = d.views[i]
            let c = d.cnodes[i]
            let x = c.x + ox
            let y = c.y + oy
            let box = Box(x - view.w / 2, y - view.h / 2, view.w, view.h)
            boxes[i] = box
            var ops: [DrawOp] = []
            let parent = node.parent >= 0 ? nodes[node.parent].elementId : nil
            switch node.kind {
            case classKind:
                let cls = model.classes[node.index]
                classOps(cls, node, view, m.nodes[i], m, box, theme, &ops, text, centered)
                nodeOps.append(.group(DrawOp.Group(cls.elementId, ops)))
                let click =
                    cls.link != nil || cls.callback != nil
                    ? FlowClick(link: cls.link, target: cls.linkTarget, callback: cls.callback, callbackArgs: cls.callbackArgs) : nil
                nodeElements.append(
                    SceneElement(
                        cls.elementId, .node, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, classWords(cls), 0, parent, cls.range,
                        click: click, tooltip: cls.tooltip
                    )
                )
            case noteKind:
                let note = model.notes[node.index]
                let r = view.w / 2
                let t = -view.h / 2
                let outline: [PathCommand] = [
                    .moveTo(x: x - r, y: y + t), .lineTo(x: x + r - fold, y: y + t), .lineTo(x: x + r, y: y + t + fold),
                    .lineTo(x: x + r, y: y - t), .lineTo(x: x - r, y: y - t), .close,
                ]
                ops.append(.path(DrawOp.Path(outline, noteFill, Stroke(noteBorder, g.clusterStrokeWidth, []))))
                let foldPath: [PathCommand] = [
                    .moveTo(x: x + r - fold, y: y + t), .lineTo(x: x + r - fold, y: y + t + fold), .lineTo(x: x + r, y: y + t + fold),
                ]
                ops.append(.path(DrawOp.Path(foldPath, nil, Stroke(noteBorder, g.clusterStrokeWidth, []))))
                // Left aligned, as Mermaid's note style (`text-align: left`).
                let li = m.nodes[i].label
                if li >= 0 { ops.append(.text(text(li, x - r + padX, y - m.height(li) / 2, m.width(li), .left, textColor))) }
                nodeOps.append(.group(DrawOp.Group(note.elementId, ops)))
                nodeElements.append(
                    SceneElement(
                        note.elementId, .node, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, "Note: " + speakable(note.text), 0,
                        parent, note.range
                    )
                )
            default:
                let item = model.interfaces[node.index]
                let li = m.nodes[i].label
                if li >= 0 { ops.append(.text(centered(li, x, y, textColor))) }
                nodeOps.append(.group(DrawOp.Group(item.elementId, ops)))
                nodeElements.append(
                    SceneElement(
                        item.elementId, .node, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, "Interface " + speakable(item.label), 0,
                        parent, item.range
                    )
                )
            }
            order.add(nodeElements.count - 1, box, d.direction)
        }
        for i in 0..<nodes.count {
            let node = nodes[i]
            if node.kind != namespaceKind { continue }
            let ns = model.namespaces[node.index]
            guard let box = boxes[i] else { continue }
            let parent = node.parent >= 0 ? nodes[node.parent].elementId : nil
            clusterElements.append(
                SceneElement(
                    ns.elementId, .cluster, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, "Namespace " + speakable(node.label), 0,
                    parent, ns.range
                )
            )
        }

        // Reading order: namespaces first, then classes, notes and interfaces along the flow, then edges.
        var elements: [SceneElement] = []
        let nodeRank = order.ranks()
        var next = 0
        var clusterOrder = [Int](repeating: 0, count: clusterElements.count)
        for j in 0..<clusterElements.count {
            clusterOrder[j] = next
            next += 1
        }
        var nodeOrder = [Int](repeating: 0, count: nodeElements.count)
        for k in nodeRank {
            nodeOrder[k] = next
            next += 1
        }
        for k in 0..<nodeElements.count { elements.append(withOrder(nodeElements[k], nodeOrder[k])) }
        for k in 0..<edgeElements.count {
            elements.append(withOrder(edgeElements[k], next))
            next += 1
        }
        for j in 0..<clusterElements.count { elements.append(withOrder(clusterElements[j], clusterOrder[j])) }

        var ops: [DrawOp] = []
        ops.append(contentsOf: clusterOps)
        ops.append(contentsOf: edgeOps)
        ops.append(contentsOf: titleOps)
        ops.append(contentsOf: labelOps)
        ops.append(contentsOf: cardOps)
        ops.append(contentsOf: nodeOps)
        let sourceTheme = theme.sources.overrides(sourceTheme(model))
        var light = theme.light
        var dark = theme.dark
        if !sourceTheme.isEmpty {
            light = ThemeResolver.forScene(false, sourceTheme, control).palette(theme.light)
            dark = ThemeResolver.forScene(true, sourceTheme, control).palette(theme.dark)
        }
        return Scene(
            d.width, d.height, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.title,
            accessibilityDescription: model.accDescr, sourceTheme: sourceTheme
        )
    }

    /// What fills the inside of an open marker: transparent for Mermaid's triangle and diamond, the background for the lollipop.
    private static func background(_ kind: MarkerKind, _ mainBkg: ColorRef) -> ColorRef { kind == .lollipop ? mainBkg : transparent }

    /// The class box: shadow, box, compartment lines, annotations, title and members.
    private static func classOps(
        _ cls: ClassNodeModel, _ node: GNode, _ view: View, _ t: Texts, _ m: Measured, _ box: Box, _ theme: Theme, _ ops: inout [DrawOp],
        _ text: (Int, Double, Double, Double, TextAlign, ColorRef) -> DrawOp.Text, _ centered: (Int, Double, Double, ColorRef) -> DrawOp.Text
    ) {
        let g = theme.geometry
        let style = t.style
        let slot = node.colorIndex % Tokens.clusterSlots
        let fill = paint(style.fill, .token(Tokens.clusterFill(slot)))
        let borderColor = paint(style.stroke, .token(Tokens.clusterBorder(slot)))
        let width = style.strokeWidth ?? g.strokeWidth
        let border = borderColor.map { Stroke($0, width, style.strokeDash ?? []) }
        let color = literal(style.color) ?? .token(Tokens.nodeTextColor)
        if fill != nil {
            ops.append(.rect(DrawOp.Rect(box.x + g.shadowOffsetX, box.y + g.shadowOffsetY, box.width, box.height, 0.0, .token(Tokens.shadowColor), nil)))
        }
        ops.append(.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, fill, border)))
        let left = box.x
        let top = box.y
        let first = top + view.titleH
        let second = first + view.attributesH
        if view.h > view.titleH && border != nil {
            let dividers: [PathCommand] = [
                .moveTo(x: left, y: first), .lineTo(x: left + box.width, y: first), .moveTo(x: left, y: second), .lineTo(x: left + box.width, y: second),
            ]
            // As wide as the outline: Mermaid's `.divider` paths take the box's stroke width.
            ops.append(.path(DrawOp.Path(dividers, nil, Stroke(borderColor ?? .token(Tokens.nodeBorder), width, []))))
        }
        let cx = box.x + box.width / 2
        var y = top + titlePad
        for a in t.annotations {
            ops.append(.text(centered(a, cx, y + view.tinyHeight / 2, color)))
            y += view.tinyHeight
        }
        if t.label >= 0 && m.width(t.label) > 0 { ops.append(.text(centered(t.label, cx, (y + first - titlePad) / 2, color))) }
        func lines(_ list: [Line], _ from: Double) {
            var at = from + sectionPad
            for line in list {
                let h = m.height(line.request)
                let top2 = at + (view.lineHeight - h) / 2
                let op = text(line.request, left + padX, top2, m.width(line.request), .left, color)
                ops.append(.text(op))
                if line.classifier == "$" {
                    // Static: underlined, as Mermaid's `text-decoration: underline`.
                    for l in op.lines {
                        let uy = l.baseline + 1.5
                        ops.append(.path(DrawOp.Path([.moveTo(x: l.x, y: uy), .lineTo(x: l.x + l.width, y: uy)], nil, Stroke(color, 1.0, []))))
                    }
                }
                at += view.lineHeight
            }
        }
        lines(t.attributes, first)
        lines(t.methods, second)
    }

    /// The scene's commands for `path`, and its points for the hit shape (each curve in pieces).
    private static func commands(_ path: EdgePath, _ hit: inout [Point]) -> [PathCommand] {
        var out: [PathCommand] = []
        var a = 0
        var atX = 0.0
        var atY = 0.0
        for op in path.ops {
            if op == PathOp.MOVE || op == PathOp.LINE {
                let x = path.args[a]
                let y = path.args[a + 1]
                a += 2
                out.append(op == PathOp.MOVE ? .moveTo(x: x, y: y) : .lineTo(x: x, y: y))
                hit.append(Point(x, y))
                atX = x
                atY = y
                continue
            }
            let x1: Double
            let y1: Double
            let x2: Double
            let y2: Double
            let x: Double
            let y: Double
            if op == PathOp.CUBIC {
                x1 = path.args[a]
                y1 = path.args[a + 1]
                x2 = path.args[a + 2]
                y2 = path.args[a + 3]
                x = path.args[a + 4]
                y = path.args[a + 5]
                a += 6
            } else {
                let qx = path.args[a]
                let qy = path.args[a + 1]
                x = path.args[a + 2]
                y = path.args[a + 3]
                a += 4
                x1 = atX + (qx - atX) * 2.0 / 3.0
                y1 = atY + (qy - atY) * 2.0 / 3.0
                x2 = x + (qx - x) * 2.0 / 3.0
                y2 = y + (qy - y) * 2.0 / 3.0
            }
            out.append(.cubicTo(x1: x1, y1: y1, x2: x2, y2: y2, x: x, y: y))
            for k in 1...SceneBuilder.curvePieces {
                let s = Double(k) / Double(SceneBuilder.curvePieces)
                let u = 1.0 - s
                let b0 = u * u * u
                let b1 = 3.0 * u * u * s
                let b2 = 3.0 * u * s * s
                let b3 = s * s * s
                hit.append(Point(b0 * atX + b1 * x1 + b2 * x2 + b3 * x, b0 * atY + b1 * y1 + b2 * y2 + b3 * y))
            }
            atX = x
            atY = y
        }
        return out
    }

    private static func boundsOf(_ points: [Point]) -> Box {
        guard let p0 = points.first else { return Box(0.0, 0.0, 0.0, 0.0) }
        var minX = p0.x
        var minY = p0.y
        var maxX = minX
        var maxY = minY
        for p in points {
            minX = Js.min(minX, p.x)
            minY = Js.min(minY, p.y)
            maxX = Js.max(maxX, p.x)
            maxY = Js.max(maxY, p.y)
        }
        return Box(minX, minY, maxX - minX, maxY - minY)
    }

    private static func withOrder(_ e: SceneElement, _ order: Int) -> SceneElement {
        SceneElement(
            e.id, e.kind, e.bounds, e.hitShape, e.labelBounds, e.accessibilityLabel, order, e.parent, e.sourceRange, click: e.click, tooltip: e.tooltip
        )
    }

    private static func speakable(_ s: String) -> String { LabelText.oneLine(lines(s)) }

    /// A class read out: its annotations, name, attributes and methods.
    private static func classWords(_ c: ClassNodeModel) -> String {
        var sb = ""
        for a in c.annotations { sb += MermaidLexing.jsTrim(a) + " " }
        sb += "Class " + speakable(c.label)
        if !c.type.isEmpty { sb += " of " + ClassText.parseGenericTypes(c.type) }
        if !c.members.isEmpty { sb += ". Attributes: " + c.members.map { $0.displayText }.joined(separator: ", ") }
        if !c.methods.isEmpty { sb += ". Methods: " + c.methods.map { $0.displayText }.joined(separator: ", ") }
        return sb
    }

    private static func endName(_ model: ClassModel, _ graph: Graph, _ i: Int) -> String {
        if i < 0 { return "?" }
        let node = graph.nodes[i]
        switch node.kind {
        case classKind: return speakable(model.classes[node.index].label)
        case noteKind: return "note"
        default: return speakable(node.label)
        }
    }

    private static func relationWord(_ t: ClassRelationType) -> String {
        switch t {
        case .extension_: "inheritance"
        case .composition: "composition"
        case .aggregation: "aggregation"
        case .dependency: "dependency"
        case .lollipop: "interface"
        case .none: ""
        }
    }

    /// An edge read out: its ends, its kind and its label.
    private static func edgeWords(_ model: ClassModel, _ graph: Graph, _ edge: GEdge) -> String {
        if edge.relation < 0 { return "Note linked to " + endName(model, graph, edge.target) }
        let r = model.relations[edge.relation]
        var s = endName(model, graph, edge.source) + " to " + endName(model, graph, edge.target)
        let kind = r.type2 != .none ? relationWord(r.type2) : relationWord(r.type1)
        s += !kind.isEmpty ? ", \(kind)" : r.dotted ? ", dashed link" : ", link"
        if r.title1 != "none" || r.title2 != "none" {
            s += ", " + (r.title1 == "none" ? "" : r.title1) + " to " + (r.title2 == "none" ? "" : r.title2)
        }
        if let title = r.title, !title.isEmpty { s += ": " + speakable(title) }
        return s
    }

    private static func edgeRange(_ model: ClassModel, _ edge: GEdge) -> SourceRange {
        if edge.relation >= 0 { return model.relations[edge.relation].range }
        for n in model.notes where edge.elementId == "link:" + n.id { return n.range }
        return noRange
    }

    /// The source's `themeVariables` as theme overrides (theming doc, precedence level 3).
    static func sourceTheme(_ model: ClassModel) -> [ThemeOverride] {
        model.config.themeVariables.map { ThemeOverride($0.name, $0.value, range: $0.range) }
    }

    /// Ranks nodes for reading: by rows along the flow, then across.
    private struct ReadingOrder {
        private var along: [Double] = []
        private var acrossPos: [Double] = []
        private var ids: [Int] = []

        mutating func add(_ k: Int, _ box: Box, _ d: FlowDirection) {
            let cx = box.x + box.width / 2
            let cy = box.y + box.height / 2
            switch d {
            case .tb:
                along.append(cy)
                acrossPos.append(cx)
            case .bt:
                along.append(-cy)
                acrossPos.append(cx)
            case .lr:
                along.append(cx)
                acrossPos.append(cy)
            case .rl:
                along.append(-cx)
                acrossPos.append(cy)
            }
            ids.append(k)
        }

        /// The node indices in reading order.
        func ranks() -> [Int] {
            var order = [Int](0..<ids.count)
            StableSort.sort(&order, 0, order.count) { a, b in
                let d = along[a] - along[b]
                return abs(d) > 0.5 ? Js.order(d) : Js.order(acrossPos[a] - acrossPos[b])
            }
            return order.map { ids[$0] }
        }
    }
}
