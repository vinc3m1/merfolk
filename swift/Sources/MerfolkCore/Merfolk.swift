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

    private func internalError(_ detail: String) -> ParseResult {
        let range = SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
        let diagnostic = Diagnostic(code: .internalError, severity: .error, message: "Internal error in merfolk: \(detail)", range: range)
        return ParseResult(model: nil, diagnostics: [diagnostic], statements: [])
    }
}
