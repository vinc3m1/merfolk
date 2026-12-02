// The requirement diagram's scene: internal. Port changes line by line to RequirementScene.kt.
// Arithmetic and abs only (tools/check-float-ops.sh).
//
// - Boxes are Mermaid 12.2.0's requirementBox shape (rendering-util/rendering-elements/shapes/
//   requirementBox.ts; MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md)
//   with HTML labels: one label per line, none wrapped (Mermaid gives each its own width plus 50),
//   all Markdown: `<<Requirement>>` (the kind) or `<<Element>>`, the name in bold, then 20 lower the
//   fields that are set, `ID: …`, `Text: …`, `Risk: …`, `Verification: …` (or `Type: …`, `Doc Ref: …`).
//   Each label is placed as Mermaid places it: its top at the lines above it, less half its own height,
//   20 below the box's top less half the box (so the kind sits 20 − h/2 below the top); the kind and
//   the name centred, the fields 10 from the left. The box is the labels' extent plus 20 each way, with
//   a divider under the name when an ID, text, risk or type is set. Colours: each node takes the redux-color palette
//   slot of its place (requirements, then elements: Mermaid's `data-color-id`), `bkgColorArray`
//   fill and `borderColorArray` outline, the shared neo shadow, text in `nodeTextColor`; its own
//   styles (`style`, `classDef`, `:::`, as the database copied them) over those.
// - The layout is the flowchart's (LayoutFlowchart: Pele's compound layout) with Pele's requirement
//   spacing (obsidianmd/pele@3a2f075, src/diagrams/requirement/render.ts: nodes 40 apart, ranks 56,
//   edges 16, ports 20). A relationship to a name that is neither a requirement nor an element is not
//   drawn (Mermaid's renderer fails on it); a name that is both is the requirement, as Mermaid's
//   getData() takes it.
// - Relationships are Pele's routes (`routePath`) as wide as the neo look's `strokeWidth` (2) in
//   `lineColor`; `contains` solid with Mermaid's `requirement_contains_neo` start marker (a circle with
//   a cross, 20 long, along the line from the node it leaves), the others dashed 10, 7 with
//   `requirement_arrow_neo` (an open arrowhead, its 0 0 25 20 viewBox at 20: 16 long) at their end. The
//   label `<<type>>` sits on `requirementEdgeLabelBackground` at the layout's label box.
//
// Adaptive, for a bounded width the diagram does not fit at readable size: a diagram running across is
// drawn running down instead when that is narrower (Adaptations.flipDirection; after that, `prior`
// keeps the turn or turns back by FlipPolicy's rule); then, if it still does not fit, the names and
// fields wrap at the width class less 60 (Adaptations.wrapLabels).

enum RequirementScene {
    // requirementBox's padding and the gap under the name.
    static let padding = 20.0
    static let gap = 20.0

    // Pele's requirement spacing.
    static let nodeSpacing = 40.0
    static let rankSpacing = 56.0
    static let edgeSpacing = 16.0
    static let portSpacing = 20.0

    // The neo relationship line, its dash and its markers' length along the line.
    static let lineWidth = 2.0
    static let containsLength = 20.0
    static let arrowLength = 16.0

    static let labelBackground = "requirementEdgeLabelBackground"

    /// Fitted, the narrowest wrap width.
    private static let minWrap = 120.0

    /// Declarations read a unit, as elements' styles are found: a declaration copied onto thousands of
    /// elements is read in each one's list, about 10 ns a declaration on the API 24 emulator and in the
    /// iOS Simulator, a thirtieth of the corpus's median unit (docs/design/2026-12-01-render-limits.md,
    /// "Sizing the budget"). Each was stored by the parse first, and charged there (`StoreCharge`); a
    /// list not seen before is then resolved at a unit per declaration unlike the one before it.
    private static let declarationsRead = 32

    /// What is drawn: the flowchart model the layout runs on, and each relationship's edge in it (-1 when an end does not exist).
    struct Drawn {
        let flow: FlowchartModel
        let edgeOf: [Int]
    }

    /// The layout's node id of a requirement or an element (both may have one name).
    private static func requirementId(_ name: String) -> String { "r:" + name }

    private static func elementId(_ name: String) -> String { "e:" + name }

    private static func key(_ s: String) -> [UInt16] { Array(s.utf16) }

    static func drawn(_ model: RequirementModel, _ direction: FlowDirection? = nil) -> Drawn {
        var nodes: [FlowNode] = []
        var requirementNames = Set<[UInt16]>() // lookup only, never iterated
        var elementNames = Set<[UInt16]>() // lookup only, never iterated
        for r in model.requirements {
            nodes.append(FlowNode(id: requirementId(r.name), elementId: r.elementId, label: r.name, shape: .rectangle, range: r.range, parent: nil))
            requirementNames.insert(key(r.name))
        }
        for e in model.elements {
            nodes.append(FlowNode(id: elementId(e.name), elementId: e.elementId, label: e.name, shape: .rectangle, range: e.range, parent: nil))
            elementNames.insert(key(e.name))
        }
        var edges: [FlowEdge] = []
        var edgeOf = [Int](repeating: -1, count: model.relationships.count)
        for k in model.relationships.indices {
            let r = model.relationships[k]
            let from =
                requirementNames.contains(key(r.source)) ? requirementId(r.source) : elementNames.contains(key(r.source)) ? elementId(r.source) : nil
            let to = requirementNames.contains(key(r.target)) ? requirementId(r.target) : elementNames.contains(key(r.target)) ? elementId(r.target) : nil
            guard let from, let to else {
                edgeOf[k] = -1
                continue
            }
            edgeOf[k] = edges.count
            let stroke: EdgeStroke = r.type == "contains" ? .solid : .dotted
            edges.append(
                FlowEdge(
                    elementId: r.elementId, from: from, to: to, stroke: stroke, head: .none, length: 1, label: "<<" + r.type + ">>", range: r.range,
                    mermaidId: r.elementId
                )
            )
        }
        return Drawn(flow: FlowchartModel(direction: direction ?? model.direction, nodes: nodes, edges: edges, clusters: []), edgeOf: edgeOf)
    }

    /// One node's lines: the kind, the name, then each field set, as Markdown; its style; and whether it
    /// has the divider under the name. requirementBox draws it when its running height passed the name and
    /// gap, which only the ID, text and risk (a requirement's) or the type (an element's) add to: a
    /// verification method or a doc ref alone has none.
    private struct NodeText {
        let lines: [MarkdownText]
        let style: ResolvedStyle
        let divided: Bool
    }

    private static func boxes(_ model: RequirementModel, _ sources: SourceFilter, _ control: Control) -> [NodeText] {
        var out: [NodeText] = []
        // The parser copies a class's declarations onto each of its elements, as Mermaid's database
        // does: each distinct list is resolved once, a unit per declaration unlike the one before it,
        // and every list is read to find it (checked; charged by `declarationsRead` in `scene`).
        let lists = StyleListCache(StyleChecks(control, chargeDistinct: true))
        for r in model.requirements {
            var lines: [MarkdownText] = []
            lines.append(MarkdownText(text: "<<" + r.type + ">>", spans: []))
            lines.append(display(r.name))
            if !r.requirementId.isEmpty { lines.append(display("ID: " + r.requirementId)) }
            if !r.text.isEmpty { lines.append(display("Text: " + r.text)) }
            if !r.risk.isEmpty { lines.append(display("Risk: " + r.risk)) }
            if !r.verifyMethod.isEmpty { lines.append(display("Verification: " + r.verifyMethod)) }
            let divided = !r.requirementId.isEmpty || !r.text.isEmpty || !r.risk.isEmpty
            out.append(NodeText(lines: lines, style: sources.style(lists.resolve(r.styles)), divided: divided))
        }
        for e in model.elements {
            var lines: [MarkdownText] = []
            lines.append(MarkdownText(text: "<<Element>>", spans: []))
            lines.append(display(e.name))
            if !e.type.isEmpty { lines.append(display("Type: " + e.type)) }
            if !e.docRef.isEmpty { lines.append(display("Doc Ref: " + e.docRef)) }
            out.append(NodeText(lines: lines, style: sources.style(lists.resolve(e.styles)), divided: !e.type.isEmpty))
        }
        return out
    }

    /// A line as drawn: Markdown, `<br>` a line break.
    private static func display(_ s: String) -> MarkdownText { MarkdownLabel.parse(MermaidLexing.breakLines(MermaidLexing.jsTrim(s))) }

    /// The measured box of a node: its size, and each label's top-left corner from the box's centre.
    private struct Placed {
        let width: Double
        let height: Double
        let lefts: [Double]
        let tops: [Double]
        let divider: Double
    }

    private static func place(_ measured: [TextMeasurement], _ at: Int, _ count: Int, divided: Bool) -> Placed {
        // requirementBox's labels: each moved down by the heights above it (and the gap under the
        // name). Mermaid centres each on its own offset, so a label taller than the kind's (one with a
        // line break, or wrapped to fit) would overlap the one above; merfolk stacks them from the
        // kind's place instead, which is Mermaid's placement when every label is one line.
        var offsets = [Double](repeating: 0.0, count: count)
        var acc = 0.0
        var widest = 0.0
        for k in 0..<count {
            offsets[k] = acc
            acc += measured[at + k].height
            if k == 1 && count > 2 { acc += gap }
            if measured[at + k].width > widest { widest = measured[at + k].width }
        }
        let width = widest + padding
        let height = acc + padding
        let first = measured[at].height
        var lefts = [Double](repeating: 0.0, count: count)
        var tops = [Double](repeating: 0.0, count: count)
        for k in 0..<count {
            let m = measured[at + k]
            tops[k] = -height / 2.0 + padding - first / 2.0 + offsets[k]
            lefts[k] = k < 2 ? -m.width / 2.0 : -width / 2.0 + padding / 2.0
        }
        let divider = count > 2 && divided ? -height / 2.0 + measured[at].height + measured[at + 1].height + gap : Double.nan
        return Placed(width: width, height: height, lefts: lefts, tops: tops, divider: divider)
    }

    /// The layout's theme: Pele's requirement spacing, no room for arrowheads (the markers are drawn on the line).
    private static func layoutTheme(_ theme: Theme) -> Theme {
        let m = theme.metrics
        let metrics = ThemeMetrics(
            fontSize: m.fontSize, nodeLabelMaxWidth: m.nodeLabelMaxWidth, nodeLabelMinWidth: m.nodeLabelMinWidth,
            edgeLabelMaxWidth: m.edgeLabelMaxWidth, rectPaddingX: m.rectPaddingX, rectPaddingY: m.rectPaddingY, roundPadding: m.roundPadding,
            stadiumPaddingX: m.stadiumPaddingX, stadiumPaddingY: m.stadiumPaddingY, diamondPadding: m.diamondPadding, circlePadding: m.circlePadding,
            nodeSpacing: nodeSpacing, rankSpacing: rankSpacing, edgeSpacing: edgeSpacing, portSpacing: portSpacing, clusterPadding: m.clusterPadding,
            diagramPadding: m.diagramPadding, selfLoopSize: m.selfLoopSize, nodePadding: m.nodePadding
        )
        return Theme(metrics: metrics, geometry: ThemeGeometry(arrowLength: 0.0), light: theme.light, dark: theme.dark, sources: theme.sources)
    }

    /// `theme`'s palette for `dark` with the requirement tokens added, resolved with `source` overrides.
    private static func palette(_ theme: Theme, _ dark: Bool, _ source: [ThemeOverride], _ control: Control) -> Palette {
        let base = dark ? theme.dark : theme.light
        let resolved = ThemeResolver.forScene(dark, source, control)
        let palette = source.isEmpty ? base : resolved.palette(base)
        var entries: [PaletteEntry] = []
        entries.append(contentsOf: palette.entries)
        entries.append(PaletteEntry(labelBackground, resolved.color(labelBackground) ?? Rgba(0xff, 0xff, 0xff, 0xff)))
        return Palette(entries)
    }

    /// One layout attempt: the measured texts, the layout, and how it was made.
    private struct Attempt {
        let drawn: Drawn
        let requests: [TextRequest]
        let measured: [TextMeasurement]
        let placed: [Placed]
        let lineAt: [Int]
        let layout: PositionedLayout
        let direction: FlowDirection
        let wrap: Double?
    }

    private struct Failed: Error {
        let result: SceneResult
    }

    /// How many names and fields `a` wrapped onto more lines than they have line breaks (0 when it wrapped none).
    private static func wrapped(_ a: Attempt) -> Int {
        if a.wrap == nil { return 0 }
        var n = 0
        for k in a.requests.indices where k < a.measured.count {
            let req = a.requests[k]
            if req.maxWidth == Double.infinity { continue }
            var breaks = 1
            for c in req.text.utf16 where c == ch("\n") { breaks += 1 }
            if a.measured[k].lines.count > breaks { n += 1 }
        }
        return n
    }

    static func scene(
        _ model: RequirementModel, _ measurer: any TextMeasurer, _ theme: Theme, _ control: Control, _ viewport: Viewport,
        _ policy: LayoutPolicy, _ prior: AdaptationDecision?
    ) -> SceneResult {
        let drawn = drawn(model)
        let items = drawn.flow.nodes.count + drawn.flow.edges.count
        if items > PeleLayout.maxItems {
            return SceneResult(nil, [Merfolk.tooLargeDiagnostic(drawn.flow, TooLarge(items, PeleLayout.maxItems))])
        }
        // Each requirement's and element's declarations are read to find its style (a class on many
        // elements copies its declarations to each): one unit per `declarationsRead`, or part of it.
        var styleWork = 0
        for r in model.requirements { styleWork += r.styles.count }
        for e in model.elements { styleWork += e.styles.count }
        if !control.charge((styleWork + declarationsRead - 1) / declarationsRead) { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        let boxes = boxes(model, theme.sources, control)
        if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
        var fallback = false
        var rounds = 0
        var layouts = 0
        func attempt(_ direction: FlowDirection, _ wrap: Double?) throws -> Attempt {
            let d = direction == model.direction ? drawn : Self.drawn(model, direction)
            var requests: [TextRequest] = []
            var lineAt = [Int](repeating: 0, count: boxes.count)
            let m = theme.metrics
            for i in boxes.indices {
                let b = boxes[i]
                lineAt[i] = requests.count
                let size = b.style.fontSize ?? m.fontSize
                let weight = b.style.fontWeight ?? SceneBuilder.labelWeight
                for k in b.lines.indices {
                    let line = b.lines[k]
                    let w = k == 1 ? 700 : weight
                    requests.append(TextRequest(line.text, size: size, maxWidth: k >= 1 && wrap != nil ? wrap ?? .infinity : .infinity, weight: w, spans: line.spans))
                }
            }
            let edgeAt = requests.count
            for e in d.flow.edges { requests.append(TextRequest(e.label ?? "", size: m.fontSize)) }
            if !control.charge(requests.count) { throw Failed(result: SceneResult(nil, [Merfolk.stopDiagnostic(control)])) }
            var measuredOrNil = Planner.measureOnce(measurer, requests)
            rounds += 1
            if !control.charge(0) { throw Failed(result: SceneResult(nil, [Merfolk.stopDiagnostic(control)])) }
            if measuredOrNil == nil {
                fallback = true
                measuredOrNil = TestTextMeasurer().measure(requests)
            }
            let measured = measuredOrNil ?? []
            if measured.count != requests.count {
                throw Failed(result: SceneResult(nil, [Merfolk.internalErrorDiagnostic("measured the wrong count")]))
            }
            var placed: [Placed] = []
            var shapes: [LayoutNodeInput] = []
            for i in boxes.indices {
                let p = place(measured, lineAt[i], boxes[i].lines.count, divided: boxes[i].divided)
                placed.append(p)
                shapes.append(LayoutNodeInput(p.width, p.height, .box, 0.0))
            }
            var edgeLabels: [TextMeasurement?] = []
            for k in d.flow.edges.indices { edgeLabels.append(measured[edgeAt + k]) }
            let lt = layoutTheme(theme)
            let outcome = LayoutFlowchart.layout(d.flow, shapes, edgeLabels, [], lt, control, spacing: LayoutSpacing.of(lt.metrics), direction: direction)
            layouts += 1
            if control.stopReason != nil { throw Failed(result: SceneResult(nil, [Merfolk.stopDiagnostic(control)])) }
            guard let layout = outcome.layout else {
                throw Failed(result: SceneResult(nil, [Merfolk.layoutFailedDiagnostic(outcome.error, Merfolk.diagramRange(d.flow))]))
            }
            return Attempt(drawn: d, requests: requests, measured: measured, placed: placed, lineAt: lineAt, layout: layout, direction: direction, wrap: wrap)
        }
        do {
            let budget = viewport.budget(theme.metrics.fontSize)
            let adaptive = policy == .adaptive && budget != Double.infinity
            let flip = FlipPolicy.of(canFlip: adaptive && RequirementFamily.canFlip(model), budget: budget, streaming: viewport.streaming, prior: prior)
            let turned: FlowDirection = model.direction == .rl ? .bt : .tb
            var adaptations: [String] = []
            var decision = AdaptationDecision.none
            // While a turn holds, across is not laid out at all.
            var best = try attempt(flip.holds ? turned : model.direction, nil)
            if best.direction != model.direction {
                adaptations.append(Adaptations.flipDirection)
                decision = AdaptationDecision(flipped: true)
            } else if flip.tries(best.layout.width) {
                let other = try attempt(turned, nil)
                if flip.narrower(other.layout.width, best.layout.width) {
                    best = other
                    adaptations.append(Adaptations.flipDirection)
                    decision = AdaptationDecision(flipped: true)
                }
            }
            if adaptive && best.layout.width > budget {
                var wrap = viewport.widthClass.floor - 60.0
                if wrap < minWrap { wrap = minWrap }
                let wrapped = try attempt(best.direction, wrap)
                if wrapped.layout.width < best.layout.width {
                    best = wrapped
                    adaptations.append(Adaptations.wrapLabels)
                }
            }
            let layout = best.layout
            let floor = viewport.widthClass.floor
            let fitSize =
                !viewport.widthClass.isBounded || !(layout.width > floor) ? theme.metrics.fontSize : theme.metrics.fontSize * (floor / layout.width)
            let report = AdaptationReport(
                adaptations, fallback, policy, viewport.widthClass, best.direction, best.wrap, wrapped(best), layout.width <= budget, fitSize, rounds, layouts,
                decision
            )
            let scene = build(model, boxes, best, theme, control, report)
            if control.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(control)]) }
            return SceneResult(scene, [])
        } catch let failed as Failed {
            return failed.result
        } catch {
            return SceneResult(nil, [Merfolk.internalErrorDiagnostic("layout failed")])
        }
    }

    private static func build(
        _ model: RequirementModel, _ boxes: [NodeText], _ a: Attempt, _ theme: Theme, _ control: Control, _ report: AdaptationReport
    ) -> Scene {
        let g = theme.geometry
        let flow = a.drawn.flow
        let layout = a.layout
        let nn = flow.nodes.count
        let lineColor: ColorRef = .token(Tokens.lineColor)
        let textColor: ColorRef = .token(Tokens.nodeTextColor)
        let background: ColorRef = .token(Tokens.mainBkg)
        let shadow: ColorRef = .token(Tokens.shadowColor)
        let reading = SceneBuilder.readingOrder(flow, layout, a.direction)

        // Relationships, under the boxes; their labels over the lines.
        var edgeOps: [DrawOp] = []
        var labelOps: [DrawOp] = []
        var edgeElements: [SceneElement] = []
        let edgeAt = boxes.isEmpty ? 0 : a.lineAt[boxes.count - 1] + boxes[boxes.count - 1].lines.count
        var names: [[UInt16]: String] = [:] // lookup only, never iterated
        for n in flow.nodes { names[key(n.id)] = n.label }
        for k in model.relationships.indices {
            let e = k < a.drawn.edgeOf.count ? a.drawn.edgeOf[k] : -1
            if e < 0 || e >= layout.edges.count || e >= flow.edges.count { continue }
            if !control.charge(1) { break }
            let r = model.relationships[k]
            let contains = r.type == "contains"
            let routed = layout.edges[e]
            let stroke = Stroke(lineColor, lineWidth, contains ? [] : [10.0, 7.0])
            var ops: [DrawOp] = []
            var hit: [Point] = []
            var bounds: [Point] = []
            var sx = 0.0
            var sy = 0.0
            var sdx = 0.0
            var sdy = 0.0
            var ex = 0.0
            var ey = 0.0
            var edx = 0.0
            var edy = 0.0
            var drawnLine = false
            if case .loop(let routed) = routed, routed.points.count == 4 {
                let p = routed.points
                let commands: [PathCommand] = [
                    .moveTo(x: p[0].x, y: p[0].y), .cubicTo(x1: p[1].x, y1: p[1].y, x2: p[2].x, y2: p[2].y, x: p[3].x, y: p[3].y),
                ]
                ops.append(.path(DrawOp.Path(commands, nil, stroke)))
                SceneEr.piecesOf(commands, &hit)
                bounds.append(contentsOf: hit)
                sx = p[0].x
                sy = p[0].y
                // As routePath's ends: the start's direction points back at the node it leaves.
                let su = SceneMarkers.unit(p[0].x - p[1].x, p[0].y - p[1].y)
                sdx = su.x
                sdy = su.y
                ex = p[3].x
                ey = p[3].y
                let eu = SceneMarkers.unit(p[3].x - p[2].x, p[3].y - p[2].y)
                edx = eu.x
                edy = eu.y
                drawnLine = true
            } else if case .route(let routed) = routed, routed.points.count >= 2 && routed.axes.count == routed.points.count {
                var route = [Double](repeating: 0.0, count: routed.points.count * 3)
                for q in routed.points.indices {
                    route[3 * q] = routed.points[q].x
                    route[3 * q + 1] = routed.points[q].y
                    route[3 * q + 2] = Double(routed.axes[q])
                }
                // A straight route needs no stub; any other runs straight under each marker first.
                let n = route.count
                let direct = n == 6 && (abs(route[n - 3] - route[0]) < 0.01 || abs(route[n - 2] - route[1]) < 0.01)
                let startStub = direct || !contains ? 0.0 : containsLength
                let endStub = direct || contains ? 0.0 : arrowLength
                let path = routePath(route, nil, startStub, endStub)
                var commands: [PathCommand] = []
                if startStub > 0.0 { commands.append(.moveTo(x: path.sx, y: path.sy)) }
                let curve = SceneEr.commandsOf(path, &hit)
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
                ops.append(.path(DrawOp.Path(commands, nil, stroke)))
                bounds.append(contentsOf: hit)
                sx = path.sx
                sy = path.sy
                sdx = path.sdx
                sdy = path.sdy
                ex = path.ex
                ey = path.ey
                edx = path.edx
                edy = path.edy
                drawnLine = true
            }
            if drawnLine {
                // requirement_contains at the start, along the line away from the node; the arrow at the end.
                let placed =
                    contains
                    ? SceneMarkers.place(.requirementContains, sx, sy, -sdx, -sdy, line: lineColor, background: background)
                    : SceneMarkers.place(.requirementArrow, ex, ey, edx, edy, line: lineColor, background: background)
                ops.append(contentsOf: SceneEr.widened(placed.ops, lineWidth))
                bounds.append(contentsOf: placed.points)
            }
            edgeOps.append(.group(DrawOp.Group(r.elementId, ops)))
            let m = a.measured[edgeAt + e]
            var labelBox: Box?
            if let label = routed.label {
                labelBox = label
                labelOps.append(
                    .group(
                        DrawOp.Group(
                            r.elementId,
                            [
                                .rect(DrawOp.Rect(label.x, label.y, label.width, label.height, 0.0, .token(labelBackground), nil)),
                                .text(
                                    SceneText.centered(a.requests[edgeAt + e], m, centerX: label.x + label.width / 2.0, centerY: label.y + label.height / 2.0, color: textColor)
                                ),
                            ]
                        )
                    )
                )
                bounds.append(Point(label.x, label.y))
                bounds.append(Point(label.x + label.width, label.y + label.height))
            }
            let edge = flow.edges[e]
            let spoken = speakable(names[key(edge.from)] ?? r.source) + " " + r.type + " " + speakable(names[key(edge.to)] ?? r.target)
            edgeElements.append(
                SceneElement(
                    r.elementId, .edge, Boxes.boundsOf(bounds), .polyline(HitShape.Polyline(hit, lineWidth / 2.0)), labelBox, spoken, reading[nn + e],
                    nil, r.range
                )
            )
        }

        var nodeOps: [DrawOp] = []
        var nodeElements: [SceneElement] = []
        for i in 0..<nn {
            if !control.charge(1) { break }
            if i >= boxes.count || i >= a.placed.count || i >= layout.nodes.count { break }
            let b = boxes[i]
            let p = a.placed[i]
            let positioned = layout.nodes[i]
            let style = b.style
            let s = i % Tokens.clusterSlots
            let fill = paint(style.fill, .token(Tokens.clusterFill(s)))
            let border = strokeOf(style, .token(Tokens.clusterBorder(s)), g.strokeWidth)
            let color: ColorRef = style.color.map { .literal($0) } ?? textColor
            let cx = positioned.centerX
            let cy = positioned.centerY
            let x = cx - p.width / 2.0
            let y = cy - p.height / 2.0
            var ops: [DrawOp] = []
            if fill != nil { ops.append(.rect(DrawOp.Rect(x + g.shadowOffsetX, y + g.shadowOffsetY, p.width, p.height, 0.0, shadow, nil))) }
            ops.append(.rect(DrawOp.Rect(x, y, p.width, p.height, 0.0, fill, border)))
            if let border, !p.divider.isNaN {
                ops.append(.path(DrawOp.Path([.moveTo(x: x, y: cy + p.divider), .lineTo(x: x + p.width, y: cy + p.divider)], nil, border)))
            }
            for k in b.lines.indices {
                let at = a.lineAt[i] + k
                let m = a.measured[at]
                ops.append(
                    .text(
                        SceneText.placed(
                            a.requests[at], m, left: cx + p.lefts[k], top: cy + p.tops[k], width: m.width, align: k < 2 ? .center : .left, color: color
                        )
                    )
                )
            }
            let node = flow.nodes[i]
            nodeOps.append(.group(DrawOp.Group(node.elementId, ops)))
            let box = Box(x, y, p.width, p.height)
            nodeElements.append(
                SceneElement(node.elementId, .node, box, .roundedRect(HitShape.RoundedRect(box, 0.0)), nil, spoken(b), reading[i], nil, node.range)
            )
        }

        var ops: [DrawOp] = []
        ops.append(contentsOf: edgeOps)
        ops.append(contentsOf: labelOps)
        ops.append(contentsOf: nodeOps)
        var elements: [SceneElement] = []
        elements.append(contentsOf: nodeElements)
        elements.append(contentsOf: edgeElements)
        var sourceTheme: [ThemeOverride] = []
        for v in theme.sources.variables(model.themeVariables) { sourceTheme.append(ThemeOverride(v.name, v.value, range: v.range)) }
        let light = palette(theme, false, sourceTheme, control)
        let dark = palette(theme, true, sourceTheme, control)
        // Self-relationships hang outside their box, and may reach past the layout.
        var right = layout.width
        var bottom = layout.height
        let pad = theme.metrics.diagramPadding
        for el in edgeElements {
            let bx = el.bounds
            if bx.x + bx.width + pad > right { right = bx.x + bx.width + pad }
            if bx.y + bx.height + pad > bottom { bottom = bx.y + bx.height + pad }
        }
        return Scene(
            right, bottom, light, dark, ops, elements, report, accessibilityTitle: model.accTitle ?? model.title,
            accessibilityDescription: model.accDescr, sourceTheme: sourceTheme
        )
    }

    /// What a node is read as: its kind and name, then its fields.
    private static func spoken(_ b: NodeText) -> String {
        guard b.lines.count >= 2 else { return "" }
        var kind = Array(b.lines[0].text.utf16)
        if kind.count >= 4 { kind = Array(kind[2..<(kind.count - 2)]) }
        var s = utf16String(kind) + " " + LabelText.oneLine(b.lines[1].text)
        for k in 2..<max(2, b.lines.count) {
            s += (k == 2 ? ": " : ", ") + LabelText.oneLine(b.lines[k].text)
        }
        return s
    }

    /// A name as read aloud: as drawn, on one line.
    private static func speakable(_ s: String) -> String { LabelText.oneLine(display(s).text) }

    private static func paint(_ color: Rgba?, _ token: ColorRef) -> ColorRef? {
        guard let color else { return token }
        if color.alpha == 0 { return nil }
        return .literal(color)
    }

    private static func strokeOf(_ style: ResolvedStyle, _ token: ColorRef, _ width: Double) -> Stroke? {
        guard let color = paint(style.stroke, token) else { return nil }
        let w = style.strokeWidth ?? width
        if w <= 0.0 { return nil }
        return Stroke(color, w, style.strokeDash ?? [])
    }

    /// The size guess for `model` before anything is measured (EstimatedSize): boxes of a typical
    /// width, as tall as their lines, in a grid of up to four across, with Pele's requirement spacing.
    static func estimate(_ model: RequirementModel, _ viewport: Viewport, _ policy: LayoutPolicy) -> EstimatedSize {
        let n = model.requirements.count + model.elements.count
        if n == 0 { return EstimatedSize.zero }
        let m = Theme.neoLite.metrics
        let line = m.fontSize * 1.5
        var lines = 0
        for r in model.requirements {
            lines += 2
            if !r.requirementId.isEmpty { lines += 1 }
            if !r.text.isEmpty { lines += 1 }
            if !r.risk.isEmpty { lines += 1 }
            if !r.verifyMethod.isEmpty { lines += 1 }
        }
        for e in model.elements {
            lines += 2
            if !e.type.isEmpty { lines += 1 }
            if !e.docRef.isEmpty { lines += 1 }
        }
        let boxHeight = Double(lines) / Double(n) * line + gap + padding
        let boxWidth = 180.0
        let breadth = 1 + (n - 1) / 4
        let ranks = (n + breadth - 1) / breadth
        var horizontal = model.direction == .lr || model.direction == .rl
        let budget = viewport.budget(m.fontSize)
        let pad = m.diagramPadding * 2.0
        let rankGap = rankSpacing + line
        let across = Double(breadth)
        let along = Double(ranks)
        if horizontal && policy == .adaptive && budget != Double.infinity && pad + along * boxWidth + (along - 1.0) * rankGap > budget {
            horizontal = false
        }
        if horizontal {
            return EstimatedSize(
                width: pad + along * boxWidth + (along - 1.0) * rankGap, height: pad + across * boxHeight + (across - 1.0) * nodeSpacing
            )
        }
        return EstimatedSize(width: pad + across * boxWidth + (across - 1.0) * nodeSpacing, height: pad + along * boxHeight + (along - 1.0) * rankGap)
    }
}
