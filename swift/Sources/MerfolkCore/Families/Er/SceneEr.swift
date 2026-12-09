// The entity relationship diagram's scene: internal. merfolk's code. Port changes line by line to
// SceneEr.kt. Arithmetic and squareRoot only (tools/check-float-ops.sh).
//
// - Entity boxes are measured as Mermaid 12.2.0's `erBox` shape measures them (HTML labels, root
//   `htmlLabels` unset): a header with the name (or alias), then one row per attribute with four
//   columns, type, name, keys and comment, each as wide as its widest cell plus 1.25 times
//   `er.diagramPadding` (25); the keys and comment columns only when some row has one; spare header
//   width shared between the columns. Rows and the header are their text plus 1.25 times
//   `er.entityPadding` (18.75) high (erBox's `if (!config.htmlLabels)`, which the default, unset,
//   takes; merfolk does not read `htmlLabels`). A box without attributes is
//   its name (wrapped at the node label width, 120, as drawRect's label wraps at
//   `flowchart.wrappingWidth`) padded `er.diagramPadding` across and 1.5 times that down, at least
//   `er.minEntityWidth` (100) wide. The `er:` settings are the model's (ErSettings). The colours are the
//   redux-color theme's for entities: each entity takes the palette slot of its index (Mermaid's
//   `data-color-id`), its outline `borderColorArray[i]` and its fill `bkgColorArray[i]`. Subgraphs
//   take no slot (Mermaid's ER styles: `clusterBkg` fill, `nodeBorder` outline under neo), and
//   relationship labels sit on `erEdgeLabelBackground`.
// - The layout is the flowchart's (LayoutFlowchart: Pele's compound layout, subgraphs as clusters, a
//   subgraph's own direction), on a flowchart model made from the diagram, with Mermaid's ER rank
//   spacing (80) and Pele's ER node, edge and port spacing (obsidianmd/pele@3a2f075,
//   src/diagrams/er/render.ts: 48, 20, 24); `er.nodeSpacing` and `er.rankSpacing` replace the first two. An entity whose name is a subgraph's id is the subgraph,
//   and so are the relationships to it, as Pele draws them (Mermaid draws no entity and leaves those
//   lines out).
// - Relationships are Pele's routes (`routePath`), straight for each end's marker, with Mermaid's ER
//   markers (SceneMarkers: erOnlyOne, erZeroOrOne, erOneOrMore, erZeroOrMore; none for
//   MD_PARENT, as in Mermaid's renderer) drawn as wide as the line; non-identifying ones dashed 2 and 2
//   (the neo look's `edge-pattern-dashed`). A relationship of an entity with itself loops out of its right
//   side (its bottom when the flow runs across) as Pele's ER renderer draws it, several stacked along
//   the side.
//
// Names are compared and looked up by their UTF-16 units, as Kotlin does (Swift's String equality is
// canonical equivalence).

enum SceneEr {
    // The layout: Mermaid's er.rankSpacing; Pele's ER node, edge and port spacing (er.nodeSpacing and
    // er.rankSpacing replace the first two when set and not 0, as Mermaid's `||` reads them).
    static let nodeSpacing = 48.0
    static let rankSpacing = 80.0
    static let edgeSpacing = 20.0
    static let portSpacing = 24.0
    static let clusterPadding = 20.0

    // Mermaid's default `er.minEntityWidth` and `er.diagramPadding`, which the size guess scales from.
    static let defaultEntityWidth = 100.0
    static let defaultPadding = 20.0

    // erBox's paddings for an entity with attributes: `er.diagramPadding` and `er.entityPadding` times
    // 1.25, as its `if (!config.htmlLabels)` does when the root `htmlLabels` is unset (its default).
    static let attributePaddingScale = 1.25

    // A dashed (non-identifying) relationship: 2 on, 2 off, as Mermaid 12.2.0's neo look draws dashed
    // edges (`generateDashArray` in `edges.js`), over the stylesheet's `stroke-dasharray: 8,8`.
    static let dash = 2.0

    // Self-relationships (Pele's ER renderer): how far the line runs out straight before it turns (the
    // longest marker), how far the turn reaches, the band each loop takes along the side, and the
    // room left beside the loop for its label.
    static let loopStraight = 36.0
    static let loop = 28.0
    static let loopBand = 52.0
    static let loopLabelGap = 6.0

    // How far apart a loop's two ends are from its band's middle: room for a marker on each.
    static let loopSpread = 14.0

    /// The room the layout leaves beside an entity for one self-relationship, before its label.
    static let loopRoom = loopStraight + loop * 0.75 + 10.0 - 12.0

    /// How many straight pieces each curve of a relationship becomes in its hit shape.
    static let curvePieces = 8

    /// How far back from a line's end each marker reaches.
    static func markerReach(_ c: ErCardinality) -> Double {
        switch c {
        case .onlyOne: 15.0
        case .zeroOrOne: 27.0
        case .oneOrMore: 24.0
        case .zeroOrMore: 36.0
        case .mdParent: 0.0
        }
    }

    static func marker(_ c: ErCardinality) -> MarkerKind? {
        switch c {
        case .onlyOne: .erOnlyOne
        case .zeroOrOne: .erZeroOrOne
        case .oneOrMore: .erOneOrMore
        case .zeroOrMore: .erZeroOrMore
        case .mdParent: nil
        }
    }

    /// What a cardinality is read as.
    static func words(_ c: ErCardinality) -> String {
        switch c {
        case .onlyOne: "exactly one"
        case .zeroOrOne: "zero or one"
        case .oneOrMore: "one or more"
        case .zeroOrMore: "zero or more"
        case .mdParent: "parent"
        }
    }

    /// One entity's box: its size, the header's height, and per row its top and height, per column its left.
    struct EntityBox {
        let width: Double
        let height: Double
        let headerHeight: Double
        let rowTops: [Double]
        let rowHeights: [Double]
        /// Left edges of the type, name, keys and comment columns; `keys` and `comment` false when not drawn.
        let columns: [Double]
        let keys: Bool
        let comment: Bool
    }

    /// What is drawn: the entities (those whose name no subgraph took), each subgraph once (its last
    /// definition), the flowchart model the layout runs on, and what each relationship links.
    struct Drawn {
        let entities: [ErEntity]
        let subgraphs: [ErSubgraph]
        let flow: FlowchartModel
        /// Per relationship, its edge in `flow`, or -1 when an end is not drawn.
        let edgeOf: [Int]
        /// The classes' declarations, each resolved once.
        let classes: ClassStyleCache
    }

    private static func key(_ s: String) -> [UInt16] { Array(s.utf16) }

    /// The diagram as the layout sees it.
    static func drawn(_ model: ErModel) -> Drawn {
        var subgraphIds = Set<[UInt16]>() // lookup only, never iterated
        for s in model.subgraphs { subgraphIds.insert(key(s.id)) }
        // Each subgraph id once: its last definition, as Mermaid's lookup keeps it.
        var lastOf: [[UInt16]: Int] = [:] // lookup only, never iterated
        for j in model.subgraphs.indices { lastOf[key(model.subgraphs[j].id)] = j }
        var subgraphs: [ErSubgraph] = []
        for j in model.subgraphs.indices where lastOf[key(model.subgraphs[j].id)] == j { subgraphs.append(model.subgraphs[j]) }
        // Mermaid's getData: a member's parent is the first subgraph that lists it.
        var parent: [[UInt16]: String] = [:] // lookup only, never iterated
        for j in model.subgraphs.indices.reversed() {
            for m in model.subgraphs[j].members { parent[key(m)] = model.subgraphs[j].id }
        }
        // A subgraph inside itself, directly or through others, is drawn at the top level.
        var clusterParent: [[UInt16]: String] = [:] // lookup only, never iterated
        for s in subgraphs { clusterParent[key(s.id)] = parent[key(s.id)] }
        for s in subgraphs {
            var p = clusterParent[key(s.id)]
            var hops = 0
            while let q = p, key(q) != key(s.id), hops <= subgraphs.count {
                p = clusterParent[key(q)]
                hops += 1
            }
            if p != nil { clusterParent[key(s.id)] = nil }
        }
        var entities: [ErEntity] = []
        for e in model.entities where !subgraphIds.contains(key(e.name)) { entities.append(e) }
        var nodes: [FlowNode] = []
        nodes.reserveCapacity(entities.count)
        for e in entities {
            nodes.append(FlowNode(id: e.name, elementId: e.elementId, label: e.label, shape: .rectangle, range: e.range, parent: parent[key(e.name)]))
        }
        var clusters: [FlowCluster] = []
        for s in subgraphs {
            clusters.append(
                FlowCluster(
                    id: s.id, elementId: s.elementId, title: s.title, parent: clusterParent[key(s.id)], direction: s.direction, children: [],
                    range: s.range
                )
            )
        }
        var ends = Set<[UInt16]>() // lookup only, never iterated
        for e in entities { ends.insert(key(e.name)) }
        for s in subgraphs { ends.insert(key(s.id)) }
        var edges: [FlowEdge] = []
        var edgeOf = [Int](repeating: -1, count: model.relationships.count)
        for k in model.relationships.indices {
            let r = model.relationships[k]
            if !ends.contains(key(r.entityA)) || !ends.contains(key(r.entityB)) {
                edgeOf[k] = -1
                continue
            }
            edgeOf[k] = edges.count
            let stroke: EdgeStroke = r.identifying ? .solid : .dotted
            edges.append(
                FlowEdge(
                    elementId: r.elementId, from: r.entityA, to: r.entityB, stroke: stroke, head: .none, length: 1,
                    label: r.role.isEmpty ? nil : r.role, range: r.range, mermaidId: r.elementId
                )
            )
        }
        let classes = ClassStyleCache { name in
            var out: [String] = []
            compile(model, name, &out)
            return ElementStyles.resolve(out)
        }
        return Drawn(
            entities: entities, subgraphs: subgraphs, flow: FlowchartModel(direction: model.direction, nodes: nodes, edges: edges, clusters: clusters),
            edgeOf: edgeOf, classes: classes
        )
    }

    /// An entity's declarations, in the order they apply: the `default` class's, its classes', its `style`s.
    static func declarations(_ model: ErModel, _ entity: ErEntity) -> [String] {
        var out: [String] = []
        compile(model, ElementStyles.defaultClass, &out)
        for c in entity.classes { compile(model, c, &out) }
        out.append(contentsOf: entity.styles)
        return out
    }

    /// What `entity` is drawn with: `declarations` resolved, the classes' from `classes`.
    static func style(_ entity: ErEntity, _ classes: ClassStyleCache) -> ResolvedStyle {
        var style = classes.of(ElementStyles.defaultClass)
        for c in entity.classes { style = ElementStyles.merge(style, classes.of(c)) }
        return ElementStyles.merge(style, ElementStyles.resolve(entity.styles))
    }

    /// What `subgraph` is drawn with: `declarations` resolved, the classes' from `classes`.
    static func style(_ subgraph: ErSubgraph, _ classes: ClassStyleCache) -> ResolvedStyle {
        var style = ResolvedStyle.none
        for c in subgraph.classes { style = ElementStyles.merge(style, classes.of(c)) }
        return ElementStyles.merge(style, ElementStyles.resolve(subgraph.styles))
    }

    /// A subgraph's declarations: its classes', then its `style`s.
    static func declarations(_ model: ErModel, _ subgraph: ErSubgraph) -> [String] {
        var out: [String] = []
        for c in subgraph.classes { compile(model, c, &out) }
        out.append(contentsOf: subgraph.styles)
        return out
    }

    private static func compile(_ model: ErModel, _ name: String, _ out: inout [String]) {
        let n = key(name)
        for def in model.classDefs where key(def.id) == n {
            for s in def.styles { out.append(MermaidLexing.jsTrim(s)) }
            for s in def.textStyles { out.append(MermaidLexing.jsTrim(s)) }
            return
        }
    }

    /// Text as drawn: Mermaid's `createText` reads every ER text as Markdown (marked: `**strong**`,
    /// `*em*`), `<br>` as a line break; with `generics` (attribute cells, and the name of an entity with
    /// attributes: erBox's `addText`), `~T~` as `<T>` first (Mermaid's parseGenericTypes). When that
    /// changes the text, addText's work-around sets the label's `textContent` after rendering, which
    /// leaves the text and drops the styles.
    static func display(_ s: String, _ generics: Bool) -> MarkdownText {
        let typed = generics ? genericTypes(s) : s
        let drawn = MarkdownLabel.parse(MermaidLexing.breakLines(MermaidLexing.jsTrim(typed)))
        return Array(typed.utf16) == Array(s.utf16) ? drawn : MarkdownText(text: drawn.text, spans: [])
    }

    private static func request(_ t: MarkdownText, _ size: Double, _ maxWidth: Double, _ weight: Int) -> TextRequest {
        TextRequest(t.text, size: size, maxWidth: maxWidth, weight: weight, spans: t.spans)
    }

    private static func tildes(_ s: [UInt16]) -> Int {
        var n = 0
        for c in s where c == ch("~") { n += 1 }
        return n
    }

    // Pairs tildes from the outside in: the first with the last, the second with the one before it.
    private static func pairTildes(_ s: [UInt16]) -> [UInt16] {
        let count = tildes(s)
        if count <= 1 { return s }
        let lead = count % 2 != 0 && s.first == ch("~")
        var chars = s
        var at: [Int] = []
        var i = lead ? 1 : 0
        while i < chars.count {
            if chars[i] == ch("~") { at.append(i) }
            i += 1
        }
        var lo = 0
        var hi = at.count - 1
        while lo < hi {
            chars[at[lo]] = ch("<")
            chars[at[hi]] = ch(">")
            lo += 1
            hi -= 1
        }
        return chars
    }

    /// `List~int~` as `List<int>`, with the quirks of Mermaid's parseGenericTypes around commas (Pele's generics.ts).
    static func genericTypes(_ text: String) -> String {
        let input = Array(text.utf16)
        if !input.contains(ch("~")) { return text }
        var sets: [[UInt16]] = []
        var from = 0
        for i in input.indices where input[i] == ch(",") {
            sets.append(Array(input[from..<i]))
            sets.append([ch(",")])
            from = i + 1
        }
        sets.append(Array(input[from...]))
        var output: [[UInt16]] = []
        var i = 0
        while i < sets.count {
            var set = sets[i]
            if set == [ch(",")] && i > 0 && i + 1 < sets.count && tildes(sets[i - 1]) == 1 && tildes(sets[i + 1]) == 1 {
                set = sets[i - 1] + [ch(",")] + sets[i + 1]
                i += 1
                output.removeLast()
            }
            output.append(pairTildes(set))
            i += 1
        }
        var b: [UInt16] = []
        for s in output { b.append(contentsOf: s) }
        return utf16String(b)
    }

    /// The text requests of `drawn`: per entity its name, then per attribute its type, name, keys and
    /// comment (an empty cell gets none); per edge its label; per cluster its title. `nodeAt`,
    /// `cellAt` (four per attribute, -1 for none), `edgeAt` and `titleAt` index into the list.
    struct Requests {
        let requests: [TextRequest]
        let nodeAt: [Int]
        let cellStart: [Int]
        let cellAt: [Int]
        let edgeAt: [Int]
        let titleAt: [Int]
    }

    static func requests(_ model: ErModel, _ drawn: Drawn, _ theme: Theme) -> Requests {
        let m = theme.metrics
        var requests: [TextRequest] = []
        var nodeAt = [Int](repeating: 0, count: drawn.entities.count)
        var cellStart = [Int](repeating: 0, count: drawn.entities.count)
        var cells: [Int] = []
        for i in drawn.entities.indices {
            let e = drawn.entities[i]
            let style = theme.sources.style(style(e, drawn.classes))
            let size = style.fontSize ?? m.fontSize
            let weight = style.fontWeight ?? SceneBuilder.labelWeight
            nodeAt[i] = requests.count
            // erBox draws a name without attributes with drawRect's label, which wraps at
            // `flowchart.wrappingWidth` (120 in 12.2.0); a header over attributes gets its own width
            // plus 100, so it never wraps.
            let nameWrap = e.attributes.isEmpty ? m.nodeLabelMaxWidth : Double.infinity
            requests.append(request(display(e.label, !e.attributes.isEmpty), size, nameWrap, weight))
            cellStart[i] = cells.count
            for a in e.attributes {
                let texts = [display(a.type, true), display(a.name, true), display(a.keys.joined(separator: ","), true), display(a.comment, true)]
                for t in texts {
                    if t.text.isEmpty {
                        cells.append(-1)
                    } else {
                        cells.append(requests.count)
                        requests.append(request(t, size, .infinity, weight))
                    }
                }
            }
        }
        var edgeAt = [Int](repeating: -1, count: drawn.flow.edges.count)
        for k in drawn.flow.edges.indices {
            if let label = drawn.flow.edges[k].label {
                edgeAt[k] = requests.count
                requests.append(request(display(label, false), m.fontSize, m.edgeLabelMaxWidth, SceneBuilder.labelWeight))
            } else {
                edgeAt[k] = -1
            }
        }
        var titleAt = [Int](repeating: -1, count: drawn.subgraphs.count)
        for j in drawn.subgraphs.indices {
            let title = drawn.subgraphs[j].title
            if title.isEmpty {
                titleAt[j] = -1
            } else {
                titleAt[j] = requests.count
                requests.append(request(display(title, false), m.fontSize, .infinity, SceneBuilder.labelWeight))
            }
        }
        return Requests(requests: requests, nodeAt: nodeAt, cellStart: cellStart, cellAt: cells, edgeAt: edgeAt, titleAt: titleAt)
    }

    /// `entity`'s box from its measured `name` and attribute `cells` (four per attribute, nil for an
    /// empty one). `loops` is the room its self-relationships take along the side they loop out of
    /// (0 for none), the bottom when `below`: the box is at least that long there, as Pele grows it
    /// (a box with attributes keeps its height).
    static func box(
        _ entity: ErEntity, _ name: TextMeasurement, _ cells: [TextMeasurement?], _ loops: Double, _ below: Bool, _ settings: ErSettings
    ) -> EntityBox {
        // Mermaid's erBox: er.diagramPadding beside the texts and er.minEntityWidth for a box without
        // attributes; for one with them, er.diagramPadding beside the texts and er.entityPadding above
        // and below them, both times 1.25 (attributePadding, attributeTextPadding).
        let minEntityWidth = settings.minEntityWidth
        let minWidth = below && loops > 0.0 && loops + 8.0 > minEntityWidth ? loops + 8.0 : minEntityWidth
        if entity.attributes.isEmpty {
            let p = settings.diagramPadding
            var w = name.width + p * 2.0
            if w < minWidth { w = minWidth }
            var h = name.height + p * 1.5 * 2.0
            if !below && loops > 0.0 && loops + 8.0 > h { h = loops + 8.0 }
            return EntityBox(width: w, height: h, headerHeight: h, rowTops: [], rowHeights: [], columns: [0, 0, 0, 0], keys: false, comment: false)
        }
        let padding = attributePadding(settings)
        let textPadding = attributeTextPadding(settings)
        let headerHeight = name.height + textPadding
        let n = entity.attributes.count
        var rowTops = [Double](repeating: 0.0, count: n)
        var rowHeights = [Double](repeating: 0.0, count: n)
        var widths = [Double](repeating: 0.0, count: 4)
        var widest = name.width
        var y = 0.0
        for r in 0..<n {
            var h = 0.0
            for c in 0..<4 {
                let cell = r * 4 + c < cells.count ? cells[r * 4 + c] : nil
                let cw = cell?.width ?? 0.0
                let chh = cell?.height ?? 0.0
                if cw + padding > widths[c] { widths[c] = cw + padding }
                if chh > h { h = chh }
                if cw > widest { widest = cw }
            }
            rowTops[r] = y
            rowHeights[r] = h + textPadding
            y += h + textPadding
        }
        let keys = widths[2] > padding
        let comment = widths[3] > padding
        if !keys { widths[2] = 0.0 }
        if !comment { widths[3] = 0.0 }
        var sections = 4
        if !keys { sections -= 1 }
        if !comment { sections -= 1 }
        let sum = widths[0] + widths[1] + widths[2] + widths[3]
        let difference = name.width + padding * 2.0 - sum
        if difference > 0.0 {
            widths[0] += difference / Double(sections)
            widths[1] += difference / Double(sections)
            if widths[2] > 0.0 { widths[2] += difference / Double(sections) }
            if widths[3] > 0.0 { widths[3] += difference / Double(sections) }
        }
        let columns = [0.0, widths[0], widths[0] + widths[1], widths[0] + widths[1] + widths[2]]
        let total = widths[0] + widths[1] + widths[2] + widths[3]
        var w = widest + padding * 2.0
        if total > w { w = total }
        if below && loops > 0.0 && loops + 8.0 > w { w = loops + 8.0 }
        return EntityBox(
            width: w, height: y + headerHeight, headerHeight: headerHeight, rowTops: rowTops, rowHeights: rowHeights, columns: columns, keys: keys,
            comment: comment
        )
    }

    /// The padding beside the texts of an entity with attributes: `er.diagramPadding` times 1.25.
    static func attributePadding(_ settings: ErSettings) -> Double { settings.diagramPadding * attributePaddingScale }

    /// The padding above and below the texts of an entity with attributes: `er.entityPadding` times 1.25.
    static func attributeTextPadding(_ settings: ErSettings) -> Double { settings.entityPadding * attributePaddingScale }

    /// `value` when it is set and not 0 (Mermaid's `||`), else `fallback`.
    private static func spacing(_ value: Double?, _ fallback: Double) -> Double {
        if let value, value > 0.0 { return value }
        return fallback
    }

    /// The node spacing `settings` give: `er.nodeSpacing`, else Pele's 48.
    static func layoutNodeSpacing(_ settings: ErSettings) -> Double { spacing(settings.nodeSpacing, nodeSpacing) }

    /// The rank spacing `settings` give: `er.rankSpacing`, else Mermaid's 80.
    static func layoutRankSpacing(_ settings: ErSettings) -> Double { spacing(settings.rankSpacing, rankSpacing) }

    /// The layout's theme: `theme` with the spacing `settings` give, room beside entities for
    /// self-relationships and no head room (Pele's ER layout).
    static func layoutTheme(_ theme: Theme, _ settings: ErSettings) -> Theme {
        let m = theme.metrics
        let metrics = ThemeMetrics(
            fontSize: m.fontSize, nodeLabelMaxWidth: m.nodeLabelMaxWidth, nodeLabelMinWidth: m.nodeLabelMinWidth,
            edgeLabelMaxWidth: m.edgeLabelMaxWidth, rectPaddingX: m.rectPaddingX, rectPaddingY: m.rectPaddingY, roundPadding: m.roundPadding,
            stadiumPaddingX: m.stadiumPaddingX, stadiumPaddingY: m.stadiumPaddingY, diamondPadding: m.diamondPadding, circlePadding: m.circlePadding,
            nodeSpacing: layoutNodeSpacing(settings), rankSpacing: layoutRankSpacing(settings), edgeSpacing: edgeSpacing, portSpacing: portSpacing, clusterPadding: clusterPadding,
            diagramPadding: m.diagramPadding, selfLoopSize: loopRoom, nodePadding: m.nodePadding
        )
        return Theme(metrics: metrics, geometry: ThemeGeometry(arrowLength: 0.0), light: theme.light, dark: theme.dark, sources: theme.sources)
    }

    /// `Merfolk.scene` for an ER diagram.
    static func scene(
        _ model: ErModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport, _ policy: LayoutPolicy
    ) -> SceneResult {
        let drawn = drawn(model)
        let items = drawn.flow.nodes.count + drawn.flow.clusters.count + drawn.flow.edges.count
        if items > PeleLayout.maxItems {
            return SceneResult(nil, [Merfolk.tooLargeDiagnostic(drawn.flow, TooLarge(items, PeleLayout.maxItems))])
        }
        // Each entity's and subgraph's style merges every class it names (a `class` statement may name
        // one many times) and reads its declarations, and every classDef is resolved once: one unit each.
        var styleWork = 0
        for e in model.entities { styleWork += e.classes.count + e.styles.count }
        for s in model.subgraphs { styleWork += s.classes.count + s.styles.count }
        for d in model.classDefs { styleWork += d.styles.count + d.textStyles.count }
        if !control.charge(styleWork) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let req = requests(model, drawn, theme)
        if !control.charge(req.requests.count) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        var fallback = false
        var measuredOrNil = Planner.measureOnce(measurer, req.requests)
        if !control.charge(0) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        if measuredOrNil == nil {
            fallback = true
            measuredOrNil = TestTextMeasurer().measure(req.requests)
        }
        let measured = measuredOrNil ?? []
        if measured.count != req.requests.count { return SceneResult(nil, [Merfolk.internalErrorDiagnostic("measured the wrong count")]) }
        // Whether each entity's and subgraph's self-relationships loop out of its bottom (the flow it
        // is laid out in runs across) or its side, worked out once by the layout's own rule, for the
        // box and the loops alike: entity i at i, subgraph j after the entities.
        let below = LayoutFlowchart.flowsSideways(drawn.flow, model.direction)
        // The room each entity's self-relationships take along its side: a band each.
        var loopRoom = [Double](repeating: 0.0, count: drawn.entities.count)
        var entityAt: [[UInt16]: Int] = [:] // lookup only, never iterated
        for i in drawn.entities.indices { entityAt[key(drawn.entities[i].name)] = i }
        for k in drawn.flow.edges.indices {
            let edge = drawn.flow.edges[k]
            if key(edge.from) != key(edge.to) { continue }
            guard let i = entityAt[key(edge.from)] else { continue }
            let at = req.edgeAt[k]
            var band = at < 0 ? 0.0 : below[i] ? measured[at].width + 12.0 : measured[at].height + 6.0
            if band < loopBand { band = loopBand }
            loopRoom[i] += band
        }
        var boxes: [EntityBox] = []
        var shapes: [LayoutNodeInput] = []
        for i in drawn.entities.indices {
            let e = drawn.entities[i]
            var cells: [TextMeasurement?] = []
            for k in 0..<(e.attributes.count * 4) {
                let at = req.cellAt[req.cellStart[i] + k]
                cells.append(at < 0 ? nil : measured[at])
            }
            let b = box(e, measured[req.nodeAt[i]], cells, loopRoom[i], below[i], model.settings)
            boxes.append(b)
            shapes.append(LayoutNodeInput(b.width, b.height, .box, 0.0))
        }
        var edgeLabels: [TextMeasurement?] = []
        for k in drawn.flow.edges.indices { edgeLabels.append(req.edgeAt[k] < 0 ? nil : measured[req.edgeAt[k]]) }
        var titles: [TextMeasurement?] = []
        for j in drawn.subgraphs.indices { titles.append(req.titleAt[j] < 0 ? nil : measured[req.titleAt[j]]) }
        let lt = layoutTheme(theme, model.settings)
        let outcome = LayoutFlowchart.layout(
            drawn.flow, shapes, edgeLabels, titles, lt, control, spacing: LayoutSpacing.of(lt.metrics), direction: model.direction
        )
        if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        guard let layout = outcome.layout else {
            return SceneResult(nil, [Merfolk.layoutFailedDiagnostic(outcome.error, Merfolk.diagramRange(drawn.flow))])
        }
        let budget = viewport.budget(theme.metrics.fontSize)
        let floor = viewport.widthClass.floor
        let fitSize = !viewport.widthClass.isBounded || !(layout.width > floor) ? theme.metrics.fontSize : theme.metrics.fontSize * (floor / layout.width)
        let report = AdaptationReport(
            [], fallback, policy, viewport.widthClass, model.direction, nil, 0, layout.width <= budget, fitSize, 1, 1, AdaptationDecision.none
        )
        let scene = build(model, drawn, req, measured, boxes, below, layout, theme, control, report)
        if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        return SceneResult(scene, [])
    }

    private static func build(
        _ model: ErModel, _ drawn: Drawn, _ req: Requests, _ measured: [TextMeasurement], _ boxes: [EntityBox], _ below: [Bool],
        _ layout: PositionedLayout, _ theme: Theme, _ control: Control, _ report: AdaptationReport
    ) -> Scene {
        let g = theme.geometry
        let settings = model.settings
        let flow = drawn.flow
        let nn = flow.nodes.count
        let nc = flow.clusters.count
        let lineColor = ColorRef.token(Tokens.lineColor)
        let textColor = ColorRef.token(Tokens.nodeTextColor)
        let background = ColorRef.token(Tokens.mainBkg)
        let shadow = ColorRef.token(Tokens.shadowColor)
        let reading = SceneBuilder.readingOrder(flow, layout, model.direction)

        var endIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
        for i in 0..<nn { endIndex[key(flow.nodes[i].id)] = i }
        for j in 0..<nc { endIndex[key(flow.clusters[j].id)] = nn + j }
        var clusterIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
        for j in 0..<nc { clusterIndex[key(flow.clusters[j].id)] = j }

        // Subgraphs, outer before inner, as the flowchart scene draws clusters. Mermaid's ER styles
        // stamp no palette slot on them: `clusterBkg` fill and, under neo, a `nodeBorder` outline.
        var clusterOps: [DrawOp] = []
        var titleOps: [DrawOp] = []
        var depth = [Int](repeating: 0, count: nc)
        for j in 0..<nc {
            var d = 0
            var p = flow.clusters[j].parent
            while let q = p, d <= nc {
                d += 1
                guard let k = clusterIndex[key(q)] else { break }
                p = flow.clusters[k].parent
            }
            depth[j] = d
        }
        var order: [Int] = []
        order.reserveCapacity(nc)
        for j in stride(from: nc - 1, through: 0, by: -1) { order.append(j) }
        StableSort.sort(&order, 0, order.count) { a, b in
            depth[a] != depth[b] ? (depth[a] < depth[b] ? -1 : 1) : (b < a ? -1 : b > a ? 1 : 0)
        }
        for j in order {
            if !control.charge(1) { break }
            let s = drawn.subgraphs[j]
            let placed = layout.clusters[j]
            let box = placed.box
            let style = theme.sources.style(style(s, drawn.classes))
            let fill = paint(style.fill, ColorRef.token(Tokens.clusterBkg))
            let border = stroke(style, ColorRef.token(Tokens.nodeBorder), g.clusterStrokeWidth)
            var ops: [DrawOp] = []
            if fill != nil { ops.append(.rect(DrawOp.Rect(box.x + g.shadowOffsetX, box.y + g.shadowOffsetY, box.width, box.height, 0.0, shadow, nil))) }
            ops.append(.rect(DrawOp.Rect(box.x, box.y, box.width, box.height, 0.0, fill, border)))
            let at = req.titleAt[j]
            if at >= 0 {
                let color = literal(style.color) ?? ColorRef.token(Tokens.titleColor)
                let text = SceneText.centered(req.requests[at], measured[at], centerX: placed.titleX, centerY: placed.titleY, color: color)
                if placed.titleOverEdges {
                    let b = text.box
                    let patch = DrawOp.rect(
                        DrawOp.Rect(b.x - SceneBuilder.titlePatch, b.y, b.width + 2 * SceneBuilder.titlePatch, b.height, 0.0, fill, nil)
                    )
                    titleOps.append(.group(DrawOp.Group(s.elementId, fill == nil ? [.text(text)] : [patch, .text(text)])))
                } else {
                    ops.append(.text(text))
                }
            }
            clusterOps.append(.group(DrawOp.Group(s.elementId, ops)))
        }

        // How far from each side of each entity and subgraph its relationships run straight: as far as
        // the longest marker there reaches, so that none turns sooner than its neighbour (Pele's ER
        // renderer draws a straight stub for the marker and the curve after it).
        var reach: [Int: Double] = [:] // lookup only, never iterated
        for k in model.relationships.indices {
            let e = drawn.edgeOf[k]
            if e < 0 { continue }
            guard case .route(let routed) = layout.edges[e] else { continue }
            if routed.points.count < 2 { continue }
            let r = model.relationships[k]
            let to = endIndex[key(r.entityB)] ?? -1
            let from = endIndex[key(r.entityA)] ?? -1
            if to >= 0 && routed.endSide >= 0 {
                let k2 = to * 4 + routed.endSide
                let v = markerReach(r.cardA)
                if v > (reach[k2] ?? 0.0) { reach[k2] = v }
            }
            if from >= 0 && routed.startSide >= 0 {
                let k2 = from * 4 + routed.startSide
                let v = markerReach(r.cardB)
                if v > (reach[k2] ?? 0.0) { reach[k2] = v }
            }
        }
        func reachOf(_ end: Int, _ side: Int) -> Double { side >= 0 && end >= 0 ? (reach[end * 4 + side] ?? 0.0) : 0.0 }

        // Self-relationships of each entity, in order: each takes a band along the side it loops out of.
        var loops: [Int: [Int]] = [:] // lookup only, never iterated
        for k in model.relationships.indices {
            let e = drawn.edgeOf[k]
            guard e >= 0, case .loop = layout.edges[e] else { continue }
            guard let end = endIndex[key(model.relationships[k].entityA)] else { continue }
            loops[end, default: []].append(k)
        }
        var loopAt = [Double](repeating: 0.0, count: model.relationships.count)
        var loopBands = [Double](repeating: 0.0, count: model.relationships.count)
        for end in 0..<(nn + nc) {
            guard let own = loops[end] else { continue }
            var total = 0.0
            for k in own {
                let at = req.edgeAt[drawn.edgeOf[k]]
                let lw = at < 0 ? 0.0 : measured[at].width
                let lh = at < 0 ? 0.0 : measured[at].height
                var band = below[end] ? lw + 12.0 : lh + 6.0
                if band < loopBand { band = loopBand }
                loopBands[k] = band
                total += band
            }
            let side: Double
            if end < nn {
                side = below[end] ? layout.nodes[end].width : layout.nodes[end].height
            } else {
                let b = layout.clusters[end - nn].box
                side = below[end] ? b.width : b.height
            }
            var room = side - 8.0
            if room < 0.0 { room = 0.0 }
            var scale = room / total
            if scale > 1.0 { scale = 1.0 }
            var at = -total * scale / 2.0
            for k in own {
                loopBands[k] = loopBands[k] * scale
                loopAt[k] = at + loopBands[k] / 2.0
                at += loopBands[k]
            }
        }

        var edgeOps: [DrawOp] = []
        var labelOps: [DrawOp] = []
        var edgeElements: [SceneElement] = []
        let width = g.strokeWidth
        for k in model.relationships.indices {
            let e = drawn.edgeOf[k]
            if e < 0 { continue }
            if !control.charge(1) { break }
            let r = model.relationships[k]
            let routed = layout.edges[e]
            let from = endIndex[key(r.entityA)] ?? -1
            let to = endIndex[key(r.entityB)] ?? -1
            let dashes: [Double] = r.identifying ? [] : [dash, dash]
            let lineStroke = Stroke(lineColor, width, dashes)
            var ops: [DrawOp] = []
            var hit: [Point] = []
            var bounds: [Point] = []
            let at = req.edgeAt[e]
            var labelBox: Box?
            var sx = 0.0
            var sy = 0.0
            var sdx = 0.0
            var sdy = 0.0
            var ex = 0.0
            var ey = 0.0
            var edx = 0.0
            var edy = 0.0
            var drawnLine = false
            if case .loop = routed, from >= 0 {
                // Pele's ER loop: out straight, a turn, and back, in the band this loop has on the side.
                let cx: Double
                let cy: Double
                let w: Double
                let h: Double
                if from < nn {
                    cx = layout.nodes[from].centerX
                    cy = layout.nodes[from].centerY
                    w = layout.nodes[from].width
                    h = layout.nodes[from].height
                } else {
                    let b = layout.clusters[from - nn].box
                    cx = b.x + b.width / 2.0
                    cy = b.y + b.height / 2.0
                    w = b.width
                    h = b.height
                }
                var spread = loopBands[k] / 2.0 - 6.0
                if spread > loopSpread { spread = loopSpread }
                if spread < 1.0 { spread = 1.0 }
                let far = loopStraight + loop * 0.75 + loopLabelGap
                var commands: [PathCommand] = []
                let lw = at < 0 ? 0.0 : measured[at].width
                let lh = at < 0 ? 0.0 : measured[at].height
                let lx: Double
                let ly: Double
                if below[from] {
                    let x = cx + loopAt[k]
                    let y = cy + h / 2.0
                    let turn = y + loopStraight
                    let out = turn + loop
                    commands.append(.moveTo(x: x - spread, y: y))
                    commands.append(.lineTo(x: x - spread, y: turn))
                    commands.append(.cubicTo(x1: x - spread, y1: out, x2: x + spread, y2: out, x: x + spread, y: turn))
                    commands.append(.lineTo(x: x + spread, y: y))
                    sx = x - spread
                    sy = y
                    sdx = 0.0
                    sdy = -1.0
                    ex = x + spread
                    ey = y
                    edx = 0.0
                    edy = -1.0
                    lx = x
                    ly = y + far + lh / 2.0
                } else {
                    let x = cx + w / 2.0
                    let y = cy + loopAt[k]
                    let turn = x + loopStraight
                    let out = turn + loop
                    commands.append(.moveTo(x: x, y: y - spread))
                    commands.append(.lineTo(x: turn, y: y - spread))
                    commands.append(.cubicTo(x1: out, y1: y - spread, x2: out, y2: y + spread, x: turn, y: y + spread))
                    commands.append(.lineTo(x: x, y: y + spread))
                    sx = x
                    sy = y - spread
                    sdx = -1.0
                    sdy = 0.0
                    ex = x
                    ey = y + spread
                    edx = -1.0
                    edy = 0.0
                    lx = x + far + lw / 2.0
                    ly = y
                }
                ops.append(.path(DrawOp.Path(commands, nil, lineStroke)))
                piecesOf(commands, &hit)
                bounds.append(contentsOf: hit)
                if at >= 0 {
                    labelBox = Box(lx - (lw + LayoutFlowchart.labelPatchX) / 2.0, ly - lh / 2.0, lw + LayoutFlowchart.labelPatchX, lh)
                }
                drawnLine = true
            } else if case .route(let routed) = routed, routed.points.count >= 2 && routed.axes.count == routed.points.count {
                var route = [Double](repeating: 0.0, count: routed.points.count * 3)
                for q in routed.points.indices {
                    route[3 * q] = routed.points[q].x
                    route[3 * q + 1] = routed.points[q].y
                    route[3 * q + 2] = Double(routed.axes[q])
                }
                // A straight route needs no stub; any other curves only past each end's stub.
                let n = route.count
                let dx = abs(route[n - 3] - route[0])
                let dy = abs(route[n - 2] - route[1])
                let direct = n == 6 && (dx < 0.01 || dy < 0.01)
                let startStub = direct ? 0.0 : reachOf(from, routed.startSide)
                let endStub = direct ? 0.0 : reachOf(to, routed.endSide)
                let path = routePath(route, nil, startStub, endStub)
                var commands: [PathCommand] = []
                if startStub > 0.0 { commands.append(.moveTo(x: path.sx, y: path.sy)) }
                let curve = commandsOf(path, &hit)
                for q in curve.indices {
                    let c = curve[q]
                    if q == 0, startStub > 0.0, case .moveTo(let x, let y) = c {
                        commands.append(.lineTo(x: x, y: y))
                    } else {
                        commands.append(c)
                    }
                }
                if endStub > 0.0 { commands.append(.lineTo(x: path.ex, y: path.ey)) }
                if startStub > 0.0 { hit.insert(Point(path.sx, path.sy), at: 0) }
                if endStub > 0.0 { hit.append(Point(path.ex, path.ey)) }
                ops.append(.path(DrawOp.Path(commands, nil, lineStroke)))
                bounds.append(contentsOf: hit)
                sx = path.sx
                sy = path.sy
                sdx = path.sdx
                sdy = path.sdy
                ex = path.ex
                ey = path.ey
                edx = path.edx
                edy = path.edy
                labelBox = routed.label
                drawnLine = true
            }
            if drawnLine {
                // cardB is at entityA's end (the start), cardA at entityB's (the end), as Mermaid draws them.
                if let startKind = marker(r.cardB) {
                    let placed = SceneMarkers.place(startKind, sx, sy, sdx, sdy, line: lineColor, background: background)
                    ops.append(contentsOf: widened(placed.ops, width))
                    bounds.append(contentsOf: placed.points)
                }
                if let endKind = marker(r.cardA) {
                    let placed = SceneMarkers.place(endKind, ex, ey, edx, edy, line: lineColor, background: background)
                    ops.append(contentsOf: widened(placed.ops, width))
                    bounds.append(contentsOf: placed.points)
                }
            }
            edgeOps.append(.group(DrawOp.Group(r.elementId, ops)))
            if let label = labelBox, at >= 0 {
                var group: [DrawOp] = []
                group.append(.rect(DrawOp.Rect(label.x, label.y, label.width, label.height, 0.0, ColorRef.token(Tokens.erEdgeLabelBackground), nil)))
                group.append(
                    .text(
                        SceneText.centered(
                            req.requests[at], measured[at], centerX: label.x + label.width / 2.0, centerY: label.y + label.height / 2.0, color: textColor
                        )
                    )
                )
                labelOps.append(.group(DrawOp.Group(r.elementId, group)))
                bounds.append(Point(label.x, label.y))
                bounds.append(Point(label.x + label.width, label.y + label.height))
            }
            var spoken = endLabel(drawn, from) + " to " + endLabel(drawn, to) + ", " + words(r.cardB) + " to " + words(r.cardA)
            if !r.identifying { spoken += ", non-identifying" }
            if !r.role.isEmpty { spoken += ": " + speakable(r.role, false) }
            edgeElements.append(
                SceneElement(
                    r.elementId, .edge, Boxes.boundsOf(bounds), .polyline(HitShape.Polyline(hit, width / 2.0)), labelBox, spoken,
                    reading[nn + nc + e], nil, r.range
                )
            )
        }

        var nodeOps: [DrawOp] = []
        var nodeElements: [SceneElement] = []
        for i in 0..<nn {
            if !control.charge(1) { break }
            let entity = drawn.entities[i]
            let b = boxes[i]
            let placed = layout.nodes[i]
            let style = theme.sources.style(style(entity, drawn.classes))
            let s = i % Tokens.clusterSlots
            let fill = paint(style.fill, ColorRef.token(Tokens.clusterFill(s)))
            let borderColor = paint(style.stroke, ColorRef.token(Tokens.clusterBorder(s)))
            let border = stroke(style, ColorRef.token(Tokens.clusterBorder(s)), g.strokeWidth)
            let color = literal(style.color) ?? textColor
            let x = placed.centerX - b.width / 2.0
            let y = placed.centerY - b.height / 2.0
            var ops: [DrawOp] = []
            if fill != nil { ops.append(.rect(DrawOp.Rect(x + g.shadowOffsetX, y + g.shadowOffsetY, b.width, b.height, 0.0, shadow, nil))) }
            ops.append(.rect(DrawOp.Rect(x, y, b.width, b.height, 0.0, fill, border)))
            let nameAt = req.nodeAt[i]
            let name = measured[nameAt]
            if entity.attributes.isEmpty {
                ops.append(.text(SceneText.centered(req.requests[nameAt], name, centerX: placed.centerX, centerY: placed.centerY, color: color)))
            } else {
                ops.append(
                    .text(
                        SceneText.placed(
                            req.requests[nameAt], name, left: placed.centerX - name.width / 2.0, top: y + attributeTextPadding(settings) / 2.0, width: name.width,
                            align: .center, color: color
                        )
                    )
                )
                // Dividers: under the header, between the rows (Mermaid outlines each row's rectangle,
                // `row-rect-odd` and `row-rect-even`) and between the columns drawn.
                if let borderColor {
                    // As wide as the outline: each row rectangle takes the entity's stroke width.
                    let divider = Stroke(borderColor, border?.width ?? g.strokeWidth, [])
                    let top = y + b.headerHeight
                    let bottom = y + b.height
                    var lines: [PathCommand] = []
                    lines.append(.moveTo(x: x, y: top))
                    lines.append(.lineTo(x: x + b.width, y: top))
                    for r in stride(from: 1, to: b.rowTops.count, by: 1) {
                        lines.append(.moveTo(x: x, y: top + b.rowTops[r]))
                        lines.append(.lineTo(x: x + b.width, y: top + b.rowTops[r]))
                    }
                    lines.append(.moveTo(x: x + b.columns[1], y: top))
                    lines.append(.lineTo(x: x + b.columns[1], y: bottom))
                    if b.keys {
                        lines.append(.moveTo(x: x + b.columns[2], y: top))
                        lines.append(.lineTo(x: x + b.columns[2], y: bottom))
                    }
                    if b.comment {
                        lines.append(.moveTo(x: x + b.columns[3], y: top))
                        lines.append(.lineTo(x: x + b.columns[3], y: bottom))
                    }
                    ops.append(.path(DrawOp.Path(lines, nil, divider)))
                }
                for r in entity.attributes.indices {
                    let top = y + b.headerHeight + b.rowTops[r] + attributeTextPadding(settings) / 2.0
                    for c in 0..<4 {
                        let cellAt = req.cellAt[req.cellStart[i] + r * 4 + c]
                        if cellAt < 0 { continue }
                        let m = measured[cellAt]
                        ops.append(
                            .text(
                                SceneText.placed(
                                    req.requests[cellAt], m, left: x + attributePadding(settings) / 2.0 + b.columns[c], top: top, width: m.width,
                                    align: .left, color: color
                                )
                            )
                        )
                    }
                }
            }
            nodeOps.append(.group(DrawOp.Group(entity.elementId, ops)))
            let box = Box(x, y, b.width, b.height)
            var parent: String?
            if let p = flow.nodes[i].parent, let j = clusterIndex[key(p)] { parent = flow.clusters[j].elementId }
            nodeElements.append(
                SceneElement(entity.elementId, .node, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, spokenEntity(entity), reading[i], parent, entity.range)
            )
        }

        var clusterElements: [SceneElement] = []
        for j in 0..<nc {
            if !control.charge(1) { break }
            let s = drawn.subgraphs[j]
            let box = layout.clusters[j].box
            var parent: String?
            if let p = flow.clusters[j].parent, let k = clusterIndex[key(p)] { parent = flow.clusters[k].elementId }
            clusterElements.append(
                SceneElement(s.elementId, .cluster, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, speakable(s.title, false), reading[nn + j], parent, s.range)
            )
        }

        var ops: [DrawOp] = []
        ops.reserveCapacity(clusterOps.count + edgeOps.count + titleOps.count + labelOps.count + nodeOps.count)
        ops.append(contentsOf: clusterOps)
        ops.append(contentsOf: edgeOps)
        ops.append(contentsOf: titleOps)
        ops.append(contentsOf: labelOps)
        ops.append(contentsOf: nodeOps)
        var elements: [SceneElement] = []
        elements.reserveCapacity(nodeElements.count + edgeElements.count + clusterElements.count)
        elements.append(contentsOf: nodeElements)
        elements.append(contentsOf: edgeElements)
        elements.append(contentsOf: clusterElements)
        var sourceTheme: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { sourceTheme.append(ThemeOverride(v.name, v.value, range: v.range)) }
        var light = theme.light
        var dark = theme.dark
        if !sourceTheme.isEmpty {
            light = ThemeResolver.forScene(false, sourceTheme, control).palette(theme.light)
            dark = ThemeResolver.forScene(true, sourceTheme, control).palette(theme.dark)
        }
        // Self-relationships of a subgraph hang outside its box, and may reach past the layout.
        var right = layout.width
        var bottom = layout.height
        for el in edgeElements {
            let bx = el.bounds
            if bx.x + bx.width + theme.metrics.diagramPadding > right { right = (bx.x + bx.width + theme.metrics.diagramPadding).rounded(.up) }
            if bx.y + bx.height + theme.metrics.diagramPadding > bottom { bottom = (bx.y + bx.height + theme.metrics.diagramPadding).rounded(.up) }
        }
        return Scene(
            right, bottom, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.title,
            accessibilityDescription: model.accDescr, sourceTheme: sourceTheme
        )
    }

    /// `ops` (a marker's) with their outlines `width` wide, as Mermaid's neo markers are as wide as the line.
    static func widened(_ ops: [DrawOp], _ width: Double) -> [DrawOp] {
        var out: [DrawOp] = []
        out.reserveCapacity(ops.count)
        for op in ops {
            switch op {
            case .path(let p):
                out.append(.path(DrawOp.Path(p.commands, p.fill, p.stroke.map { Stroke($0.color, width, $0.dash) })))
            case .ellipse(let e):
                out.append(.ellipse(DrawOp.Ellipse(e.centerX, e.centerY, e.radiusX, e.radiusY, e.fill, e.stroke.map { Stroke($0.color, width, $0.dash) })))
            default:
                out.append(op)
            }
        }
        return out
    }

    /// What an entity is read as: its name, then its attributes.
    private static func spokenEntity(_ e: ErEntity) -> String {
        var b = speakable(e.label, !e.attributes.isEmpty)
        for k in e.attributes.indices {
            let a = e.attributes[k]
            b += k == 0 ? ": " : ", "
            b += speakable(a.type, true) + " " + speakable(a.name, true)
            if !a.keys.isEmpty { b += " (" + a.keys.joined(separator: ", ") + ")" }
            if !a.comment.isEmpty { b += ", " + speakable(a.comment, true) }
        }
        return b
    }

    private static func endLabel(_ drawn: Drawn, _ end: Int) -> String {
        if end < 0 { return "" }
        if end < drawn.entities.count { return speakable(drawn.entities[end].label, !drawn.entities[end].attributes.isEmpty) }
        let j = end - drawn.entities.count
        return j < drawn.subgraphs.count ? speakable(drawn.subgraphs[j].title, false) : ""
    }

    /// `s` as read aloud: as drawn (``display(_:_:)``), on one line.
    private static func speakable(_ s: String, _ generics: Bool) -> String { LabelText.oneLine(display(s, generics).text) }

    private static func literal(_ color: Rgba?) -> ColorRef? { color.map { ColorRef.literal($0) } }

    private static func paint(_ color: Rgba?, _ token: ColorRef) -> ColorRef? {
        guard let color else { return token }
        if color.alpha == 0 { return nil }
        return .literal(color)
    }

    private static func stroke(_ style: ResolvedStyle, _ token: ColorRef, _ width: Double) -> Stroke? {
        guard let color = paint(style.stroke, token) else { return nil }
        let w = style.strokeWidth ?? width
        if w <= 0.0 { return nil }
        return Stroke(color, w, style.strokeDash ?? [])
    }

    /// The points of `commands` for a hit shape: each curve as `curvePieces` straight pieces.
    static func piecesOf(_ commands: [PathCommand], _ hit: inout [Point]) {
        var atX = 0.0
        var atY = 0.0
        for c in commands {
            switch c {
            case .moveTo(let x, let y), .lineTo(let x, let y):
                hit.append(Point(x, y))
                atX = x
                atY = y
            case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
                cubicPieces(atX, atY, x1, y1, x2, y2, x, y, &hit)
                atX = x
                atY = y
            case .close:
                break
            }
        }
    }

    private static func cubicPieces(
        _ x0: Double, _ y0: Double, _ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ x: Double, _ y: Double, _ hit: inout [Point]
    ) {
        for k in 1...curvePieces {
            let t = Double(k) / Double(curvePieces)
            let u = 1.0 - t
            let b0 = u * u * u
            let b1 = 3.0 * u * u * t
            let b2 = 3.0 * u * t * t
            let b3 = t * t * t
            hit.append(Point(b0 * x0 + b1 * x1 + b2 * x2 + b3 * x, b0 * y0 + b1 * y1 + b2 * y2 + b3 * y))
        }
    }

    /// `path` as scene commands, the points of its hit shape added to `hit` (SceneBuilder's, for Pele's paths).
    static func commandsOf(_ path: EdgePath, _ hit: inout [Point]) -> [PathCommand] {
        var out: [PathCommand] = []
        out.reserveCapacity(path.ops.count)
        let args = path.args
        var a = 0
        var atX = 0.0
        var atY = 0.0
        for op in path.ops {
            if op == PathOp.MOVE || op == PathOp.LINE {
                guard a + 2 <= args.count else { return out }
                let x = args[a]
                let y = args[a + 1]
                a += 2
                out.append(op == PathOp.MOVE ? .moveTo(x: x, y: y) : .lineTo(x: x, y: y))
                hit.append(Point(x, y))
                atX = x
                atY = y
            } else {
                let x1: Double
                let y1: Double
                let x2: Double
                let y2: Double
                let x: Double
                let y: Double
                if op == PathOp.CUBIC {
                    guard a + 6 <= args.count else { return out }
                    x1 = args[a]
                    y1 = args[a + 1]
                    x2 = args[a + 2]
                    y2 = args[a + 3]
                    x = args[a + 4]
                    y = args[a + 5]
                    a += 6
                } else {
                    guard a + 4 <= args.count else { return out }
                    let qx = args[a]
                    let qy = args[a + 1]
                    x = args[a + 2]
                    y = args[a + 3]
                    a += 4
                    x1 = atX + (qx - atX) * 2.0 / 3.0
                    y1 = atY + (qy - atY) * 2.0 / 3.0
                    x2 = x + (qx - x) * 2.0 / 3.0
                    y2 = y + (qy - y) * 2.0 / 3.0
                }
                out.append(.cubicTo(x1: x1, y1: y1, x2: x2, y2: y2, x: x, y: y))
                cubicPieces(atX, atY, x1, y1, x2, y2, x, y, &hit)
                atX = x
                atY = y
            }
        }
        return out
    }

    /// The size guess for `model` before anything is measured (EstimatedSize): entities as boxes of
    /// a typical width, as tall as their rows, in a grid of up to six across, with the ER spacing.
    static func estimate(_ model: ErModel) -> EstimatedSize {
        let n = model.entities.count
        if n == 0 { return .zero }
        let m = Theme.neoLite.metrics
        let line = m.fontSize * 1.25
        var rows = 0
        var withRows = 0
        for e in model.entities {
            rows += e.attributes.count
            if !e.attributes.isEmpty { withRows += 1 }
        }
        let plain = n - withRows
        // The average box: a header and its share of the rows, or a name alone.
        let s = model.settings
        let rowPadding = attributeTextPadding(s)
        let tallBox = line + rowPadding + (withRows == 0 ? 0.0 : Double(rows) / Double(withRows) * (line + rowPadding))
        let shortBox = line + s.diagramPadding * 3.0
        let boxHeight = (tallBox * Double(withRows) + shortBox * Double(plain)) / Double(n)
        // A box without attributes is about its minimum and its padding; one with them about 1.8 times
        // the default minimum, its three columns each as much wider as the padding is.
        let boxWidth = withRows == 0
            ? (s.minEntityWidth > defaultEntityWidth ? s.minEntityWidth : defaultEntityWidth) + s.diagramPadding
            : defaultEntityWidth * 1.8 + (attributePadding(s) - defaultPadding) * 3.0
        let e = model.relationships.count
        var labelled = 0
        for r in model.relationships where !r.role.isEmpty { labelled += 1 }
        let breadth = 1 + (n - 1) / 6
        let ranks = (n + breadth - 1) / breadth
        let horizontal = model.direction == .lr || model.direction == .rl
        let labelRoom = horizontal ? m.nodeLabelMinWidth / 2.0 : line
        let share = e == 0 ? 0.0 : Double(labelled) / Double(e)
        let rankGap = layoutRankSpacing(s) + labelRoom * share
        let nodeGap = layoutNodeSpacing(s)
        let pad = m.diagramPadding * 2.0
        let across = Double(breadth)
        let along = Double(ranks)
        if horizontal {
            return EstimatedSize(
                width: pad + along * boxWidth + (along - 1.0) * rankGap, height: pad + across * boxHeight + (across - 1.0) * nodeGap
            )
        }
        return EstimatedSize(width: pad + across * boxWidth + (across - 1.0) * nodeGap, height: pad + along * boxHeight + (along - 1.0) * rankGap)
    }
}
