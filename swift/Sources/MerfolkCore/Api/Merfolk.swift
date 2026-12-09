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
        guard let result = Families.parse(source, mode, limits, control ?? Control()) else {
            return internalError("index out of range")
        }
        return result
    }

    /// A cheap guess at the drawn size of `source` in points, at most `width` wide, before any text is
    /// measured: from the lenient parse only (counts and the direction, by family). Deterministic.
    /// Views use it for placeholders, so list rows do not jump. A bounded `width` is planned for as the
    /// views do by default, for its width class and readable at 11 points: a diagram too wide for it
    /// is guessed with tight spacing, and turned to run down when that makes it fit (see
    /// ``EstimatedSize``). The guess is then scaled down to `width`, never up.
    public func estimatedSize(_ source: String, width: Double = .infinity) -> EstimatedSize {
        EstimatedSize.of(parse(source).model, viewport: Viewport(WidthClass.of(width)), policy: .adaptive).fitted(width)
    }

    /// Measures, lays out and builds the scene for `model`: one render's stages 3 to 5 (native
    /// architecture doc, section 3). Never traps: a failure comes back as an internal-error diagnostic.
    /// `control` can stop it at any check (an `MF3004` or `MF3005` error, and no scene). A diagram too
    /// large to lay out is an `MF3006` error, before anything is measured.
    ///
    /// `policy` ``LayoutPolicy/adaptive`` fits the diagram to `viewport` (tier 1 of the planner); the
    /// scene's report says what changed and holds the decision to pass back as `prior` next time.
    ///
    /// `now` is the host's clock for a Gantt chart: its local wall-clock time, in milliseconds since
    /// 1970-01-01T00:00 in the host's time zone (the instant plus the zone's offset). The core never
    /// reads a clock: with nil, the chart has no today line, and what Mermaid takes from today (a task
    /// after an id that does not exist, date fields a `dateFormat` leaves out) is 1970-01-01.
    ///
    /// Internal tier. Kotlin also catches exceptions here. Swift cannot catch a trap and needs no
    /// counterpart: the Pele port validates its graph before it runs, and every index the layout and
    /// scene builder use is built from the model or from that graph.
    package func scene(
        _ model: DiagramModel,
        _ measurer: any TextMeasurer,
        _ theme: Theme = .neoLite,
        control: Control? = nil,
        viewport: Viewport = .unbounded,
        policy: LayoutPolicy = .asAuthored,
        prior: AdaptationDecision? = nil,
        now: Double? = nil
    ) -> SceneResult {
        Families.scene(model, measurer, theme, control ?? Control(), viewport: viewport, policy: policy, prior: prior, now: now)
    }

    /// What the phone will do with `source`, in one call: its ``Verdict`` (draws, draws with warnings, or
    /// fails, as the views decide it), whether the strict parse accepts it (as Mermaid
    /// ``mermaidVersion`` does, on the corpus), Mermaid's diagram type id, and every diagnostic with the
    /// phase it came from and a fix hint for the common mistakes. Never traps on input.
    ///
    /// It runs the strict parse, the lenient parse the views run, the views' rule, and the layout with
    /// the deterministic ``TestTextMeasurer`` and the views' work budget (``Control/defaultWorkBudget``),
    /// the one limit that fails a diagram in a view too, laid out as a phone view does by default
    /// (adaptive, at the 360-point width class); ``Validation/workUsed`` is the units it used. See
    /// docs/design/2026-11-29-validation.md.
    ///
    /// Kotlin catches exceptions here. Swift cannot catch a trap and needs no counterpart: `parse` and
    /// `scene` already report a fault as an internal-error diagnostic.
    public func validate(_ source: String) -> Validation {
        Validator.validate(self, source)
    }

    /// The Mermaid version merfolk follows: what strict mode accepts and rejects as, and what
    /// ``Validation/mermaidAccepts`` was checked against. The pinned version is in
    /// tools/oracle/provenance.json; the tests check that this is it.
    public static let mermaidVersion = "12.2.0"

    private func internalError(_ detail: String) -> ParseResult {
        ParseResult(model: nil, diagnostics: [Merfolk.internalErrorDiagnostic(detail)], statements: [])
    }

    private static let noRange = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)

    static func internalErrorDiagnostic(_ detail: String) -> Diagnostic {
        Diagnostic(code: .internalError, severity: .error, message: "Internal error in merfolk: \(detail)", range: noRange)
    }

    /// `MF3006`: `model` has more nodes, clusters and edges than the layout takes. Covers the whole diagram.
    static func tooLargeDiagnostic(_ model: FlowchartModel, _ tooLarge: TooLarge) -> Diagnostic {
        Diagnostic(
            code: .tooLargeToLayOut, severity: .error,
            message: "The diagram has \(tooLarge.items) nodes, subgraphs and edges to lay out; the limit is \(tooLarge.limit)",
            range: diagramRange(model)
        )
    }

    /// `MF3006` for a diagram whose text measures, or whose layout would be, larger than the layout
    /// takes (a size or a position past ``LayoutValidation/maxSize`` points), over `range`.
    static func tooLargeToLayOutDiagnostic(_ range: SourceRange? = nil) -> Diagnostic {
        Diagnostic(
            code: .tooLargeToLayOut, severity: .error,
            message: "The diagram is too large to lay out: a label or a size in it is more than 1,000,000 points",
            range: range ?? noRange
        )
    }

    /// The error for a layout that failed with `error`: `MF3006` over `range` when its input was only
    /// too large (``LayoutValidation/isTooLarge(_:)``), saying so when its groups were nested too deep
    /// (``LayoutValidation/tooDeep``), else an internal error.
    static func layoutFailedDiagnostic(_ error: String?, _ range: SourceRange? = nil) -> Diagnostic {
        if error == LayoutValidation.tooDeep {
            return Diagnostic(
                code: .tooLargeToLayOut, severity: .error,
                message: "The diagram is too large to lay out: its groups are nested more than \(PeleLayout.maxNesting) deep",
                range: range ?? noRange
            )
        }
        return LayoutValidation.isTooLarge(error) ? tooLargeToLayOutDiagnostic(range) : internalErrorDiagnostic(error ?? "layout failed")
    }

    /// From the start of the earliest node, edge or cluster range to the end of the latest one.
    static func diagramRange(_ model: FlowchartModel) -> SourceRange {
        var first: SourceRange?
        var last: SourceRange?
        func add(_ r: SourceRange) {
            if r.start < (first?.start ?? Int.max) { first = r }
            if r.end > (last?.end ?? Int.min) { last = r }
        }
        for node in model.nodes { add(node.range) }
        for edge in model.edges { add(edge.range) }
        for cluster in model.clusters { add(cluster.range) }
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
                message: "This diagram is too complex to draw: it needs more than the work budget of \(control.workBudget) units", range: noRange
            )
        default:
            return Diagnostic(code: .cancelled, severity: .error, message: "Cancelled by the host", range: noRange)
        }
    }

    /// The note for a scene drawn after `control`'s optional layout work stopped at its share.
    static func cutShortDiagnostic(_ control: Control) -> Diagnostic {
        Diagnostic(
            code: .layoutCutShort, severity: .info,
            message: "The layout stopped tidying at its share of the work budget of \(control.workBudget) units; "
                + "the diagram is drawn with the best layout found by then",
            range: noRange
        )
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
