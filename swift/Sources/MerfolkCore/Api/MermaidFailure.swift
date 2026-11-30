// Why a source could not be drawn, for hosts: stable tier. Port changes line by line to
// MermaidFailure.kt.

/// Why a source could not be drawn: its diagnostics (the first error first). The payload of a view's
/// failed state (`MermaidState.failure`), of the SwiftUI view's `error` slot, and the error a failed
/// `MermaidDiagram.render` throws.
public struct MermaidFailure: Error, Hashable, Sendable, CustomStringConvertible {
    public let diagnostics: [Diagnostic]

    public init(diagnostics: [Diagnostic]) {
        self.diagnostics = diagnostics
    }

    /// The first error as one line, `MF1001: … (line 1)`, for a developer; hosts that show their own
    /// words key them by code.
    public var message: String {
        guard let first = diagnostics.first else { return "Could not draw the diagram" }
        return "\(first.code): \(first.message) (line \(first.range.startLine))"
    }

    public var description: String { "MermaidFailure(\(message))" }

    /// True when the render was cancelled (its task was), not refused: the diagnostic is `MF3005`
    /// (`DiagnosticCode.cancelled`). A host usually shows nothing for it.
    public var isCancelled: Bool { diagnostics.first?.code == .cancelled }

    /// The failure of a cancelled render.
    package static let cancelled = MermaidFailure(diagnostics: [
        Diagnostic(
            code: .cancelled, severity: .error, message: "The render was cancelled",
            range: SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
        )
    ])
}
