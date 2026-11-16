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
    /// `control` can stop it at any check (an `MF3004` or `MF3005` error, and no scene).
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
        case .flowchart(let flowchart):
            let outcome = Planner(theme).run(flowchart, measurer, c)
            if c.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(c)]) }
            guard let planned = outcome.planned else {
                return SceneResult(nil, [Merfolk.internalErrorDiagnostic(outcome.error ?? "layout failed")])
            }
            let scene = SceneBuilder.build(planned, theme, c)
            if c.stopReason != nil { return SceneResult(nil, [Merfolk.stopDiagnostic(c)]) }
            return SceneResult(scene, [])
        }
    }

    private func internalError(_ detail: String) -> ParseResult {
        ParseResult(model: nil, diagnostics: [Merfolk.internalErrorDiagnostic(detail)], statements: [])
    }

    private static let noRange = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)

    static func internalErrorDiagnostic(_ detail: String) -> Diagnostic {
        Diagnostic(code: .internalError, severity: .error, message: "Internal error in merfolk: \(detail)", range: noRange)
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
