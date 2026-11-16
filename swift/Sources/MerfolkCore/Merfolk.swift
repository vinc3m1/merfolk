// The entry point: stable tier. Port changes line by line to Merfolk.kt.

/// The merfolk entry point. Holds the limits (and, later, the scene cache). Safe to share between threads.
public struct Merfolk: Sendable {
    public let limits: Limits

    public init(limits: Limits = Limits()) {
        self.limits = limits
    }

    /// Parses `source`. Never traps: every problem, including a bug in merfolk, comes back as a diagnostic.
    ///
    /// Kotlin catches exceptions here. Swift cannot catch a trap, so the parser checks every index and
    /// reports an out-of-range one as a fault instead, which becomes the same MF9001 diagnostic.
    public func parse(_ source: String, mode: ParseMode = .lenient) -> ParseResult {
        let parser = FlowParser(source, mode, limits)
        let result = parser.parse()
        if parser.faulted { return internalError("index out of range") }
        return result
    }

    /// Measures, lays out and builds the scene for `model`: one render's stages 3 to 5 (native
    /// architecture doc, section 3). Never traps: a failure comes back as an internal-error diagnostic.
    ///
    /// Internal tier. Kotlin also catches exceptions here. Swift cannot catch a trap and needs no
    /// counterpart: the planner validates the layout graph before the layout runs, and every index the
    /// layout and scene builder use is built from that graph.
    package func scene(_ model: DiagramModel, _ measurer: any TextMeasurer, _ theme: Theme = .neoLite) -> SceneResult {
        switch model {
        case .flowchart(let flowchart):
            let outcome = Planner(theme).run(flowchart, measurer)
            guard let planned = outcome.planned else {
                return SceneResult(nil, [internalErrorDiagnostic(outcome.error ?? "layout failed")])
            }
            return SceneResult(SceneBuilder.build(planned, theme), [])
        }
    }

    private func internalError(_ detail: String) -> ParseResult {
        ParseResult(model: nil, diagnostics: [internalErrorDiagnostic(detail)], statements: [])
    }

    private func internalErrorDiagnostic(_ detail: String) -> Diagnostic {
        let range = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
        return Diagnostic(code: .internalError, severity: .error, message: "Internal error in merfolk: \(detail)", range: range)
    }
}

/// The result of ``Merfolk/scene(_:_:_:)``: a scene, or the diagnostics that explain why there is none.
package struct SceneResult: Sendable {
    package let scene: Scene?
    package let diagnostics: [Diagnostic]

    package init(_ scene: Scene?, _ diagnostics: [Diagnostic]) {
        self.scene = scene
        self.diagnostics = diagnostics
    }
}
