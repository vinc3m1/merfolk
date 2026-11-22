// The entry point: stable tier. Port changes line by line to Merfolk.kt.

/// The merfolk entry point. Holds the limits (and, later, the scene cache). Safe to share between threads.
public struct Merfolk: Sendable {
    public let limits: Limits

    public init(limits: Limits = Limits()) {
        self.limits = limits
    }

    /// Parses `source`. Never traps: every problem, including a bug in merfolk, comes back as a diagnostic.
    ///
    /// `control` can stop the parse (cancelled or over its work budget); the result then has no model
    /// and one `MF3004` or `MF3005` error.
    ///
    /// Kotlin catches exceptions here. Swift cannot catch a trap, so the parser checks every index and
    /// reports an out-of-range one as a fault instead, which becomes the same MF9001 diagnostic.
    public func parse(_ source: String, mode: ParseMode = .lenient, control: Control? = nil) -> ParseResult {
        let parser = FlowParser(source, mode, limits, control ?? Control())
        let result = parser.parse()
        if parser.faulted { return internalError("index out of range") }
        return result
    }

    /// A cheap guess at the drawn size of `source` in points, at most `width` wide, before any text is
    /// measured: from the lenient parse only (node and edge counts and the direction). Deterministic.
    /// Views use it for placeholders, so list rows do not jump. See ``EstimatedSize``.
    public func estimatedSize(_ source: String, width: Double = .infinity) -> EstimatedSize {
        EstimatedSize.of(parse(source).model).fitted(width)
    }

    /// Measures, lays out and builds the scene for `model`: one render's stages 3 to 5 (native
    /// architecture doc, section 3). Never traps: a failure comes back as an internal-error diagnostic.
    /// `control` can stop it at any check (an `MF3004` or `MF3005` error, and no scene). A diagram too
    /// large to lay out is an `MF3006` error, before anything is measured.
    ///
    /// Clusters are not drawn yet: a model with clusters is laid out as its nodes and the edges between
    /// nodes alone, and the scene comes with one `MF2007` info diagnostic. The milestone 2 layout
    /// replaces this.
    ///
    /// Internal tier. Kotlin also catches exceptions here. Swift cannot catch a trap and needs no
    /// counterpart: the planner validates the layout graph before the layout runs, and every index the
    /// layout and scene builder use is built from that graph.
    package func scene(
        _ model: DiagramModel,
        _ measurer: any TextMeasurer,
        _ theme: Theme = .neoLite,
        control: Control? = nil
    ) -> SceneResult {
        let c = control ?? Control()
        switch model {
        case .flowchart(let full):
            let flowchart = Merfolk.withoutClusters(full)
            let notes = full.clusters.isEmpty ? [] : [Merfolk.clustersNotDrawn(full, flowchart)]
            let outcome = Planner(theme).run(flowchart, measurer, c)
            if c.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(c)]) }
            guard let planned = outcome.planned else {
                if let tooLarge = outcome.tooLarge {
                    return SceneResult(nil, [Merfolk.tooLargeDiagnostic(flowchart, tooLarge)])
                }
                return SceneResult(nil, [Merfolk.internalErrorDiagnostic(outcome.error ?? "layout failed")])
            }
            let scene = SceneBuilder.build(planned, theme, c)
            if c.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(c)]) }
            return SceneResult(scene, notes)
        }
    }

    private func internalError(_ detail: String) -> ParseResult {
        ParseResult(model: nil, diagnostics: [Merfolk.internalErrorDiagnostic(detail)], statements: [])
    }

    private static let noRange = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)

    static func internalErrorDiagnostic(_ detail: String) -> Diagnostic {
        Diagnostic(code: .internalError, severity: .error, message: "Internal error in merfolk: \(detail)", range: noRange)
    }

    /// `MF3006`: `model` needs more nodes plus bend points than the layout allows. Covers the whole diagram.
    static func tooLargeDiagnostic(_ model: FlowchartModel, _ tooLarge: TooLarge) -> Diagnostic {
        Diagnostic(
            code: .tooLargeToLayOut, severity: .error,
            message: "The diagram needs \(tooLarge.layerNodes) nodes and bend points to lay out; the limit is \(tooLarge.limit)",
            range: diagramRange(model)
        )
    }

    /// `model` as the milestone 1 layout can draw it: no clusters, and no edges to or from one. The
    /// same model when it has no clusters. Nodes keep their `parent`; the layout does not read it.
    /// Cluster ids are compared by UTF-16 code units.
    static func withoutClusters(_ model: FlowchartModel) -> FlowchartModel {
        if model.clusters.isEmpty { return model }
        var clusterIds = Set<[UInt16]>()
        for cluster in model.clusters { clusterIds.insert(Array(cluster.id.utf16)) }
        var edges: [FlowEdge] = []
        edges.reserveCapacity(model.edges.count)
        for edge in model.edges where !clusterIds.contains(Array(edge.from.utf16)) && !clusterIds.contains(Array(edge.to.utf16)) {
            edges.append(edge)
        }
        return FlowchartModel(direction: model.direction, nodes: model.nodes, edges: edges, clusters: [])
    }

    /// `MF2007`: what `withoutClusters` left out of `full` to get `drawn`. At the first cluster.
    static func clustersNotDrawn(_ full: FlowchartModel, _ drawn: FlowchartModel) -> Diagnostic {
        Diagnostic(
            code: .subgraphsNotDrawn, severity: .info,
            message: "Subgraphs are not drawn yet; left out: \(full.clusters.count) subgraphs, \(full.edges.count - drawn.edges.count) edges to or from them",
            range: full.clusters.first?.range ?? noRange
        )
    }

    /// From the start of the earliest node or edge range to the end of the latest one.
    static func diagramRange(_ model: FlowchartModel) -> SourceRange {
        var first: SourceRange?
        var last: SourceRange?
        func add(_ r: SourceRange) {
            if r.start < (first?.start ?? Int.max) { first = r }
            if r.end > (last?.end ?? Int.min) { last = r }
        }
        for node in model.nodes { add(node.range) }
        for edge in model.edges { add(edge.range) }
        guard let f = first, let l = last else { return noRange }
        return SourceRange(
            start: f.start, end: l.end, startLine: f.startLine, startColumn: f.startColumn,
            endLine: l.endLine, endColumn: l.endColumn
        )
    }

    /// The error for a `control` that stopped work.
    static func stopDiagnostic(_ control: Control) -> Diagnostic {
        switch control.stopReason {
        case .workBudget:
            return Diagnostic(
                code: .workBudgetExceeded, severity: .error,
                message: "Stopped after using the work budget of \(control.workBudget) units", range: noRange
            )
        default:
            return Diagnostic(code: .cancelled, severity: .error, message: "Cancelled by the host", range: noRange)
        }
    }
}

/// The result of ``Merfolk/scene(_:_:_:control:)``: a scene, or the diagnostics that explain why there is none.
package struct SceneResult: Sendable {
    package let scene: Scene?
    package let diagnostics: [Diagnostic]

    package init(_ scene: Scene?, _ diagnostics: [Diagnostic]) {
        self.scene = scene
        self.diagnostics = diagnostics
    }
}
