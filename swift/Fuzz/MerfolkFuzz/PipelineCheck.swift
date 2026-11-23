@_spi(Preview) import MerfolkCore

// The checks every fuzz input goes through. Port of kotlin/merfolk-core/src/fuzz/.../PipelineCheck.kt;
// port changes line by line.
//
// One input runs the whole pipeline: parse in strict and lenient mode, then (for each model) measure
// with the test measurer, lay out, build the scene, and hit test at a few points; the default model
// is also planned adaptively for a phone, and for a narrow width with a flip held while streaming
// (the planner's tier 1). It runs twice and
// the two runs must agree exactly. A broken invariant is returned as a finding; a trap ends the
// process, and the parent process saves the input (main.swift).

/// A broken invariant.
struct FuzzFinding: Error {
    let message: String
}

/// Everything one run produced, compared between the two runs.
private struct RunOutput: Equatable {
    var parses: [ParseOutput] = []
    var scenes: [Scene] = []
    var sceneDiagnostics: [Diagnostic] = []
    var hits: [String?] = []
}

private struct ParseOutput: Equatable {
    let model: DiagramModel?
    let diagnostics: [Diagnostic]
    let statements: [StatementSpan]
}

enum PipelineCheck {
    /// Generous: the slowest corpus input takes about 50 ms for a whole run in a release build.
    #if DEBUG
    static let maxMillisPerRun: UInt64 = 20_000
    #else
    static let maxMillisPerRun: UInt64 = 2_000
    #endif

    private static let defaultMerfolk = Merfolk()

    /// Small limits, so the node, edge, length and subgraph limits are reached by small inputs too.
    private static let tightMerfolk: Merfolk = {
        // The literal limits are valid, so this cannot throw; fall back to the defaults anyway.
        guard let limits = try? Limits(maxSourceLength: 400, maxNodes: 6, maxEdges: 4, maxSubgraphDepth: 2, maxSubgraphs: 3) else {
            return Merfolk()
        }
        return Merfolk(limits: limits)
    }()

    private static let points: [Double] = [-1.0, 0.0, 0.5, 1.0, 7.25, 40.0, 100.0]

    /// Runs `source` through the checks; nil when every check holds.
    static func check(_ source: String) -> FuzzFinding? {
        do {
            let start = nowNanos()
            let first = try run(source)
            let millis = (nowNanos() - start) / 1_000_000
            if millis > maxMillisPerRun { throw finding("one run took \(millis) ms (limit \(maxMillisPerRun))", source) }
            let second = try run(source)
            if first != second { throw finding("two runs differ", source) }
            return nil
        } catch let f as FuzzFinding {
            return f
        } catch {
            return FuzzFinding(message: "unexpected error \(error)")
        }
    }

    /// Prints how long each stage takes on `source`, with the default limits.
    static func profile(_ source: String) {
        var t = nowNanos()
        func lap(_ what: String) {
            let now = nowNanos()
            print("  \(what): \((now - t) / 1_000_000) ms")
            t = now
        }
        let strict = defaultMerfolk.parse(source, mode: .strict)
        lap("strict parse (\(strict.diagnostics.count) diagnostics)")
        let lenient = defaultMerfolk.parse(source, mode: .lenient)
        lap("lenient parse (\(lenient.diagnostics.count) diagnostics, \(lenient.statements.count) statements)")
        if case .flowchart(let f) = lenient.model {
            let result = defaultMerfolk.scene(.flowchart(f), TestTextMeasurer())
            lap("scene (\(f.nodes.count) nodes, \(f.edges.count) edges, \(result.scene?.ops.count ?? 0) groups)")
        }
    }

    private static func run(_ source: String) throws -> RunOutput {
        var out = RunOutput()
        let length = source.utf16.count
        let strict = defaultMerfolk.parse(source, mode: .strict)
        let lenient = defaultMerfolk.parse(source, mode: .lenient)
        try checkParse(source, length, strict, "strict", &out, defaultMerfolk.limits)
        try checkParse(source, length, lenient, "lenient", &out, defaultMerfolk.limits)
        if strict.hasErrors != (strict.model == nil) {
            throw finding("strict mode: hasErrors=\(strict.hasErrors) but model \(strict.model == nil ? "nil" : "present")", source)
        }
        if let strictModel = strict.model, strictModel != lenient.model {
            throw finding("strict model differs from the lenient model without errors", source)
        }
        if let model = lenient.model {
            let authored = try scene(source, defaultMerfolk, model, &out)
            let adapted = try scene(source, defaultMerfolk, model, &out, phone, .adaptive, nil, fuzzNow)
            if let authored, let adapted, case .flowchart(let f) = model { try checkAdapted(source, f, authored, adapted) }
            try scene(source, defaultMerfolk, model, &out, narrowStreaming, .adaptive, .flippedDecision)
        }

        let tight = tightMerfolk.parse(source, mode: .lenient)
        try checkParse(source, length, tight, "tight", &out, tightMerfolk.limits)
        if let model = tight.model {
            if case .flowchart(let f) = model {
                if f.nodes.count > tightMerfolk.limits.maxNodes { throw finding("tight: \(f.nodes.count) nodes over the limit", source) }
                if f.edges.count > tightMerfolk.limits.maxEdges { throw finding("tight: \(f.edges.count) edges over the limit", source) }
            }
            try scene(source, tightMerfolk, model, &out)
        }
        return out
    }

    private static func checkParse(
        _ source: String, _ length: Int, _ result: ParseResult, _ what: String, _ out: inout RunOutput, _ limits: Limits
    ) throws {
        for d in result.diagnostics {
            if d.code == .internalError { throw finding("\(what): internal error: \(d.message)", source) }
            try checkRange(source, length, d.range, "\(what): diagnostic \(d.code)")
        }
        for s in result.statements { try checkRange(source, length, s.range, "\(what): statement") }
        if case .flowchart(let model) = result.model {
            var ids = Set<[UInt16]>()
            for n in model.nodes {
                if !ids.insert(Array(n.elementId.utf16)).inserted { throw finding("\(what): duplicate node \(n.elementId)", source) }
                try checkRange(source, length, n.range, "\(what): node \(n.elementId)")
            }
            for e in model.edges {
                if !ids.insert(Array(e.elementId.utf16)).inserted { throw finding("\(what): duplicate edge \(e.elementId)", source) }
                if e.length < 1 || e.length > 10 { throw finding("\(what): edge \(e.elementId) has length \(e.length)", source) }
                try checkRange(source, length, e.range, "\(what): edge \(e.elementId)")
            }
            try checkClusters(source, length, model, what, limits)
        }
        out.parses.append(ParseOutput(model: result.model, diagnostics: result.diagnostics, statements: result.statements))
    }

    /// The cluster invariants the layout relies on: unique ids, no node with a cluster's id, edge ends
    /// that exist, parents that exist and agree with `children` both ways, parent chains no deeper than
    /// the limit (so no cycle), and no more clusters than the limit. Ids are compared by UTF-16 code units.
    private static func checkClusters(_ source: String, _ length: Int, _ model: FlowchartModel, _ what: String, _ limits: Limits) throws {
        var clusters: [[UInt16]: FlowCluster] = [:]
        for c in model.clusters {
            let key = Array(c.id.utf16)
            if clusters[key] != nil { throw finding("\(what): duplicate cluster \(c.id)", source) }
            clusters[key] = c
            if !c.elementId.utf16.elementsEqual(("cluster:" + c.id).utf16) {
                throw finding("\(what): cluster \(c.id) has element id \(c.elementId)", source)
            }
            try checkRange(source, length, c.range, "\(what): cluster \(c.id)")
        }
        if model.clusters.count > limits.maxSubgraphs { throw finding("\(what): \(model.clusters.count) clusters over the limit", source) }
        func listed(_ children: [String]?, _ elementId: String) -> Bool {
            children?.contains { $0.utf16.elementsEqual(elementId.utf16) } == true
        }
        func sameId(_ a: String?, _ b: String) -> Bool { a.map { $0.utf16.elementsEqual(b.utf16) } ?? false }
        var nodes: [[UInt16]: FlowNode] = [:]
        for n in model.nodes {
            let key = Array(n.id.utf16)
            nodes[key] = n
            if clusters[key] != nil { throw finding("\(what): node and cluster share the id \(n.id)", source) }
            if let p = n.parent, !listed(clusters[Array(p.utf16)]?.children, n.elementId) {
                throw finding("\(what): node \(n.id) is not among its parent's children", source)
            }
        }
        for e in model.edges {
            if nodes[Array(e.from.utf16)] == nil && clusters[Array(e.from.utf16)] == nil {
                throw finding("\(what): edge \(e.elementId) starts nowhere", source)
            }
            if nodes[Array(e.to.utf16)] == nil && clusters[Array(e.to.utf16)] == nil {
                throw finding("\(what): edge \(e.elementId) ends nowhere", source)
            }
        }
        for c in model.clusters {
            var depth = 1
            var p = c.parent
            while let id = p {
                depth += 1
                if depth > limits.maxSubgraphDepth {
                    throw finding("\(what): cluster \(c.id) is nested deeper than \(limits.maxSubgraphDepth)", source)
                }
                guard let parent = clusters[Array(id.utf16)] else {
                    throw finding("\(what): cluster \(c.id) has an unknown parent \(id)", source)
                }
                p = parent.parent
            }
            if let p0 = c.parent, !listed(clusters[Array(p0.utf16)]?.children, c.elementId) {
                throw finding("\(what): cluster \(c.id) is not among its parent's children", source)
            }
            for child in c.children {
                let units = Array(child.utf16)
                let parent: String?
                if child.hasPrefix("node:") {
                    parent = nodes[Array(units.dropFirst("node:".utf16.count))]?.parent
                } else {
                    parent = clusters[Array(units.dropFirst("cluster:".utf16.count))]?.parent
                }
                if !sameId(parent, c.id) { throw finding("\(what): child \(child) of \(c.id) has parent \(parent ?? "nil")", source) }
            }
        }
    }

    private static func checkRange(_ source: String, _ length: Int, _ r: SourceRange, _ what: String) throws {
        if r.start < 0 || r.end < r.start || r.end > length { throw finding("\(what): range \(r.start)..\(r.end) outside 0..\(length)", source) }
        if r.startLine < 1 || r.startColumn < 1 || r.endLine < r.startLine || r.endColumn < 1 { throw finding("\(what): bad line or column in \(r)", source) }
    }

    /// A phone's content width, and a narrow one while streaming (a flip held).
    private static let phone = Viewport(WidthClass.of(358.0))
    private static let narrowStreaming = Viewport(WidthClass.of(200.0), streaming: true)
    /// The host clock for the phone scene: 2024-05-16T12:34:56.789, as the Gantt fixtures record.
    private static let fuzzNow = 1715862896789.0

    /// What the adaptive plan for `phone` must keep, against the authored one.
    private static func checkAdapted(_ source: String, _ model: FlowchartModel, _ authored: Scene, _ adapted: Scene) throws {
        let r = adapted.report
        let budget = phone.budget(14.0)
        if r.fits != (adapted.width <= budget) { throw finding("adapted: report says fits=\(r.fits) at width \(adapted.width)", source) }
        if authored.width <= budget && !r.adaptations.isEmpty { throw finding("adapted: fits as authored but adapted \(r.adaptations)", source) }
        if adapted.width > authored.width + 1.0 { throw finding("adapted: \(adapted.width) wider than authored \(authored.width)", source) }
        let flips = r.adaptations.contains(Adaptations.flipDirection)
        if flips && !(model.direction == .lr || model.direction == .rl) { throw finding("adapted: flipped a \(model.direction) diagram", source) }
        if flips && !r.fits { throw finding("adapted: flipped but does not fit", source) }
        if r.measureRounds > 2 || r.layouts > 7 { throw finding("adapted: \(r.measureRounds) measure rounds, \(r.layouts) layouts", source) }
        if r.adaptations.contains(Adaptations.wrapLabels) != (r.wrappedLabels > 0) {
            throw finding("adapted: \(r.adaptations) with \(r.wrappedLabels) labels wrapped", source)
        }
        if r.adaptations.contains(Adaptations.narrowNodes) && !(r.wrapWidth.map { $0 < 120.0 } ?? false) {
            throw finding("adapted: narrowNodes with wrap width \(String(describing: r.wrapWidth))", source)
        }
        try checkOwnDirections(source, model)
    }

    /// Every cluster with its own `direction` is drawn in the same direction on `phone` as authored.
    private static func checkOwnDirections(_ source: String, _ model: FlowchartModel) throws {
        if !model.clusters.contains(where: { $0.direction != nil }) { return }
        let planner = Planner(Theme.neoLite)
        guard let authored = planner.run(model, TestTextMeasurer()).planned else { return }
        guard let adapted = planner.run(model, TestTextMeasurer(), viewport: phone, policy: .adaptive).planned else { return }
        for j in model.clusters.indices where model.clusters[j].direction != nil {
            let a = authored.layout.clusters[j].direction
            let b = adapted.layout.clusters[j].direction
            if a != b { throw finding("adapted: cluster \(model.clusters[j].id) drawn \(a) as authored but \(b) adapted", source) }
        }
    }

    private static func isGroup(_ op: DrawOp) -> Bool {
        if case .group = op { return true }
        return false
    }

    @discardableResult
    private static func scene(
        _ source: String, _ merfolk: Merfolk, _ model: DiagramModel, _ out: inout RunOutput, _ viewport: Viewport = .unbounded,
        _ policy: LayoutPolicy = .asAuthored, _ prior: AdaptationDecision? = nil, _ now: Double? = nil
    ) throws -> Scene? {
        // The flowchart's own checks below need its model; every family gets the rest.
        var flow: FlowchartModel?
        if case .flowchart(let f) = model { flow = f }
        let result = merfolk.scene(model, TestTextMeasurer(), viewport: viewport, policy: policy, prior: prior, now: now)
        for d in result.diagnostics where d.code == .internalError {
            throw finding("scene: internal error: \(d.message)", source)
        }
        // A scene comes with no diagnostics, but a Gantt chart Mermaid cannot schedule (MF2521, a warning)
        // and a Sankey link left out because it closes a loop (MF2681, a warning).
        if result.scene != nil && result.diagnostics.contains(where: { ($0.code.code != "MF2521" && $0.code.code != "MF2681") || $0.severity != .warning }) {
            throw finding("scene: diagnostics \(result.diagnostics) with a scene", source)
        }
        if result.scene != nil {
            for d in result.diagnostics { try checkRange(source, source.utf16.count, d.range, "scene: diagnostic \(d.code)") }
        }
        guard let scene = result.scene else {
            // A diagram too large to lay out is an MF3006 error, not a finding.
            guard result.diagnostics.count == 1, let d = result.diagnostics.first, d.code == .tooLargeToLayOut else {
                throw finding("scene: no scene and diagnostics \(result.diagnostics)", source)
            }
            try checkRange(source, source.utf16.count, d.range, "scene: diagnostic \(d.code)")
            out.sceneDiagnostics.append(d)
            return nil
        }
        let walk = Walk(source: source, invisible: Set((flow?.edges ?? []).filter { $0.stroke == .invisible }.map { Array($0.elementId.utf16) }))
        try walk.scene(scene)
        out.scenes.append(scene)

        // Element ids are compared by UTF-16 code units, as Kotlin compares them, never by `String ==`,
        // which takes canonically equivalent ids (`é` and `e` + U+0301) for one.
        var ids = Set<[UInt16]>()
        for el in scene.elements where !ids.insert(Array(el.id.utf16)).inserted {
            throw finding("scene: duplicate element id \(el.id)", source)
        }
        // A flowchart: one element per node, edge and cluster, in that order. Element ids are compared
        // by UTF-16 code units, as Kotlin compares them.
        if let flowchart = flow {
            var expectedIds: [[UInt16]] = []
            for n in flowchart.nodes { expectedIds.append(Array(n.elementId.utf16)) }
            // An invisible link without a label has no element (scene choice 12).
            for e in flowchart.edges where e.stroke != .invisible || e.label != nil { expectedIds.append(Array(e.elementId.utf16)) }
            for c in flowchart.clusters { expectedIds.append(Array(c.elementId.utf16)) }
            if scene.elements.map({ Array($0.id.utf16) }) != expectedIds {
                throw finding(
                    "scene: elements \(scene.elements.count) for \(flowchart.nodes.count) nodes, \(flowchart.edges.count) edges and \(flowchart.clusters.count) clusters",
                    source
                )
            }
        }
        // Reading positions are 0 until the table's size, each once.
        if scene.elements.map(\.accessibilityOrder).sorted() != Array(scene.elements.indices) {
            throw finding("scene: reading positions are not a permutation", source)
        }
        // Every node and cluster lies inside the cluster it is in.
        var boxes: [[UInt16]: Box] = [:]
        for el in scene.elements { boxes[Array(el.id.utf16)] = el.bounds }
        for el in scene.elements {
            guard let parent = el.parent else { continue }
            guard let outer = boxes[Array(parent.utf16)] else { throw finding("scene: \(el.id) has an unknown parent \(parent)", source) }
            let b = el.bounds
            let eps = 1e-6
            if b.x < outer.x - eps || b.y < outer.y - eps || b.x + b.width > outer.x + outer.width + eps
                || b.y + b.height > outer.y + outer.height + eps
            {
                throw finding("scene: \(el.id) is outside its cluster \(parent)", source)
            }
        }
        if case .c4 = model { try checkC4Texts(source, scene) }
        // Every top-level op is an element's group; outside flowcharts a text, an ellipse or a path may
        // stand alone (decoration with no element: a sequence diagram's, pie chart's title, a pie chart's
        // outer circle, a journey's timeline arrow, a quadrant chart's borders), and a Gantt chart's grid,
        // axis, excluded days, today line, title and the bands of Mermaid's section '' are decoration too.
        var gantt = false
        if case .gantt = model { gantt = true }
        for op in scene.ops {
            if flow == nil, case .text = op { continue }
            if flow == nil, case .ellipse = op { continue }
            if flow == nil, case .path = op { continue }
            if gantt, !isGroup(op) { continue }
            guard case .group(let group) = op else { throw finding("scene: top-level op is not a group", source) }
            if !ids.contains(Array(group.elementId.utf16)) { throw finding("scene: group for unknown element \(group.elementId)", source) }
        }

        // Hit testing: fixed points, each flowchart node's centre (which must hit that node: nodes do
        // not overlap), and points that are not numbers.
        for x in points {
            for y in points { out.hits.append(scene.hitTest(x * scene.width / 100.0, y * scene.height / 100.0, 4.0)) }
        }
        for el in scene.elements where flow != nil && el.kind == .node {
            let cx = el.bounds.x + el.bounds.width / 2.0
            let cy = el.bounds.y + el.bounds.height / 2.0
            let hit = scene.hitTest(cx, cy, 0.0)
            if hit.map({ Array($0.utf16) }) != Array(el.id.utf16) { throw finding("hit test at the centre of \(el.id) (\(cx), \(cy)) returned \(hit ?? "nil")", source) }
        }
        out.hits.append(scene.hitTest(Double.nan, 1.0, 4.0))
        out.hits.append(scene.hitTest(1.0, 1.0, Double.nan))
        out.hits.append(scene.hitTest(Double.infinity, -Double.infinity, Double.infinity))
        return scene
    }

    /// A C4 diagram's texts: every one on the canvas (which grows on every side to hold them); with rows
    /// wrapped for a phone, each boundary's texts inside its box.
    private static func checkC4Texts(_ source: String, _ scene: Scene) throws {
        let eps = 1e-6
        func inside(_ b: Box, _ x: Double, _ y: Double, _ w: Double, _ h: Double) -> Bool {
            b.x >= x - eps && b.y >= y - eps && b.x + b.width <= x + w + eps && b.y + b.height <= y + h + eps
        }
        for op in scene.ops {
            var inner: [DrawOp] = [op]
            if case .group(let g) = op { inner = g.ops }
            for o in inner {
                if case .text(let t) = o, !inside(t.box, 0.0, 0.0, scene.width, scene.height) {
                    throw finding("scene: C4 text '\(t.text)' \(t.box) is off the \(scene.width) × \(scene.height) canvas", source)
                }
            }
        }
        if !scene.report.adaptations.contains(Adaptations.wrapRows) { return }
        for el in scene.elements where el.kind == .cluster {
            guard let label = el.labelBounds, case .roundedRect(let r) = el.hitShape else { continue }
            if !inside(label, r.box.x, r.box.y, r.box.width, r.box.height) {
                throw finding("scene: the texts of \(el.id) \(label) reach out of its box \(r.box)", source)
            }
        }
    }

    static func finding(_ message: String, _ source: String) -> FuzzFinding {
        let shown = String(source.unicodeScalars.prefix(2_000))
        return FuzzFinding(message: "\(message)\n--- input (\(source.utf16.count) UTF-16 units): \(escape(shown))")
    }

    static func escape(_ s: String) -> String {
        var out = ""
        for u in s.unicodeScalars {
            switch u {
            case "\n": out += "\\n"
            case "\r": out += "\\r"
            case "\t": out += "\\t"
            default:
                if u.value < 0x20 || (u.value >= 0x7f && u.value <= 0x9f) {
                    out += "\\u" + String(repeating: "0", count: 4 - String(u.value, radix: 16).count) + String(u.value, radix: 16)
                } else {
                    out.unicodeScalars.append(u)
                }
            }
        }
        return out
    }

    /// Checks that every number in a scene is finite and every size is not negative.
    private struct Walk {
        let source: String
        var invisible: Set<[UInt16]> = []

        func num(_ v: Double, _ what: String) throws {
            if !v.isFinite { throw finding("scene: \(what) is \(v)", source) }
        }

        func scene(_ s: Scene) throws {
            try num(s.width, "width")
            try num(s.height, "height")
            if s.width < 0.0 || s.height < 0.0 { throw finding("scene: negative size \(s.width) x \(s.height)", source) }
            for op in s.ops { try self.op(op) }
            for el in s.elements {
                try box(el.bounds, "\(el.id) bounds")
                try hitShape(el.hitShape, el.id)
                if let label = el.labelBounds { try box(label, "\(el.id) label bounds") }
            }
        }

        func op(_ op: DrawOp) throws {
            switch op {
            case .group(let g):
                for child in g.ops { try self.op(child) }
            case .path(let p):
                for c in p.commands {
                    switch c {
                    case .moveTo(let x, let y), .lineTo(let x, let y):
                        try num(x, "path x")
                        try num(y, "path y")
                    case .cubicTo(let x1, let y1, let x2, let y2, let x, let y):
                        try num(x1, "path x")
                        try num(y1, "path y")
                        try num(x2, "path x")
                        try num(y2, "path y")
                        try num(x, "path x")
                        try num(y, "path y")
                    case .close:
                        break
                    }
                }
                try stroke(p.stroke)
            case .rect(let r):
                try num(r.x, "rect x")
                try num(r.y, "rect y")
                try num(r.width, "rect width")
                try num(r.height, "rect height")
                try num(r.cornerRadius, "rect corner radius")
                try stroke(r.stroke)
            case .ellipse(let e):
                try num(e.centerX, "ellipse x")
                try num(e.centerY, "ellipse y")
                try num(e.radiusX, "ellipse radius")
                try num(e.radiusY, "ellipse radius")
                try stroke(e.stroke)
            case .text(let t):
                try num(t.size, "text size")
                try box(t.box, "text box")
                let length = t.text.utf16.count
                for line in t.lines {
                    if line.start < 0 || line.end < line.start || line.end > length {
                        throw finding("scene: text line \(line.start)..\(line.end) outside the text", source)
                    }
                    try num(line.x, "line x")
                    try num(line.baseline, "line baseline")
                    try num(line.width, "line width")
                }
            }
        }

        func stroke(_ s: Stroke?) throws {
            guard let s else { return }
            try num(s.width, "stroke width")
            for d in s.dash { try num(d, "dash") }
            if let g = s.gradient {
                try num(g.x1, "gradient x1")
                try num(g.y1, "gradient y1")
                try num(g.x2, "gradient x2")
                try num(g.y2, "gradient y2")
            }
        }

        func box(_ b: Box, _ what: String) throws {
            try num(b.x, what)
            try num(b.y, what)
            try num(b.width, what)
            try num(b.height, what)
            if b.width < 0.0 || b.height < 0.0 { throw finding("scene: \(what) has a negative size", source) }
        }

        func points(_ list: [Point], _ what: String) throws {
            for p in list {
                try num(p.x, what)
                try num(p.y, what)
            }
        }

        func hitShape(_ h: HitShape, _ id: String) throws {
            switch h {
            case .roundedRect(let r):
                try box(r.box, "\(id) hit box")
                try num(r.cornerRadius, "\(id) hit radius")
            case .ellipse(let e):
                try num(e.centerX, id)
                try num(e.centerY, id)
                try num(e.radiusX, id)
                try num(e.radiusY, id)
            case .polygon(let p):
                try points(p.points, "\(id) hit polygon")
            case .polyline(let p):
                // An invisible link is hit only on its label: its polyline is empty.
                if invisible.contains(Array(id.utf16)) ? !p.points.isEmpty : p.points.count < 2 {
                    throw finding("scene: \(id) hit polyline has \(p.points.count) points", source)
                }
                try points(p.points, "\(id) hit polyline")
                try num(p.halfWidth, "\(id) hit half width")
            }
        }
    }
}
