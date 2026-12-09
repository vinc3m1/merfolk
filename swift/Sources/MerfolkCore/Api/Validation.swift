// Validation, what the phone will do with a source in one call (docs/design/2026-11-29-validation.md):
// stable tier, except DrawStep and StreamRequest.drawStep (package: the views' rule). Port changes line
// by line to Validation.kt.

/// What the phone will do with a source: ``Merfolk/validate(_:)``'s first answer.
public enum Verdict: Hashable, Sendable {
    /// The phone draws it, and every diagnostic is information (or there is none).
    case draws

    /// The phone draws it, and some warning or error says what is left out or changed (an error: Mermaid
    /// rejects the source), or probably not meant.
    case drawsWithWarnings

    /// The phone draws nothing: a view shows its failure, or for a blank or header-only source its empty
    /// placeholder.
    case fails
}

/// Where a ``ValidationDiagnostic`` came from.
public enum DiagnosticPhase: Hashable, Sendable {
    /// The parse, strict or lenient, or one of ``Merfolk/validate(_:)``'s own checks of the source (`MF5001`, `MF5002`).
    case parse

    /// The layout, and what merfolk does not draw (`MF2009`).
    case layout

    /// A limit or a host stop: every `MF3xxx`, from the parse or the layout, and `MF5003` (near the work budget).
    case limit
}

/// One problem ``Merfolk/validate(_:)`` found: a ``Diagnostic``'s `code`, `severity`, `message` and
/// `range`, with the `phase` it came from and a `hint` on how to fix the source, for the common mistakes.
public struct ValidationDiagnostic: Hashable, Sendable, CustomStringConvertible {
    public let code: DiagnosticCode
    /// What Mermaid thinks: an error where Mermaid ``Merfolk/mermaidVersion`` rejects the source (every
    /// `MF1xxx`, `MF2005`, strict mode's error), even where the phone skips the statement and draws the
    /// rest; a warning for what merfolk leaves out or changes and Mermaid accepts (`MF2xxx`, the layout's
    /// warnings, the lints); information for a note. Errors that stop the phone (a limit, `MF5002`) are
    /// errors too.
    public let severity: Severity
    /// The diagnostic's English sentence (``Diagnostic/message``).
    public let message: String
    public let range: SourceRange
    public let phase: DiagnosticPhase
    /// One English sentence on how to fix the source, often with the fixed text, or nil. Hints never
    /// change the verdict. Like messages they may be improved, and both languages say the same.
    public let hint: String?

    init(_ code: DiagnosticCode, _ severity: Severity, _ message: String, _ range: SourceRange, _ phase: DiagnosticPhase, _ hint: String?) {
        self.code = code
        self.severity = severity
        self.message = message
        self.range = range
        self.phase = phase
        self.hint = hint
    }

    public var description: String {
        "ValidationDiagnostic(\(code), \(severity), \(phase), \"\(message)\", \(range), hint=\(hint ?? "nil"))"
    }
}

/// The result of ``Merfolk/validate(_:)``: what the phone will do with `source`, and why.
public struct Validation: Sendable, CustomStringConvertible {
    /// The source checked.
    public let source: String
    /// What the phone will do with it.
    public let verdict: Verdict
    /// Whether the strict parse accepts it (no error). On the 4,863 sources harvested from Mermaid's own
    /// repository, this is never true where `mermaid.parse` in Mermaid ``Merfolk/mermaidVersion``
    /// rejects the source. It is not always Mermaid's verdict where it is false: it is false for
    /// Mermaid's `error` diagram, which Mermaid accepts, and where merfolk cannot tell, for a diagram
    /// type merfolk does not read (Mermaid's beta types), syntax merfolk does not support yet, and past
    /// merfolk's limits. ``toPromptText()``'s first line tells these apart.
    public let mermaidAccepts: Bool
    /// What merfolk can say of Mermaid's verdict, for ``toPromptText()``'s first line.
    let mermaidCheck: MermaidCheck
    /// What Mermaid's `detectType` says the source is, the `diagramType` of `mermaid.parse`'s result:
    /// `flowchart-v2`, `sequence`, `stateDiagram`, `classDiagram`, `er`, `pie`, … Given for a source
    /// Mermaid detects and then rejects too; nil when no detector matches, and for a source longer than
    /// ``Limits/maxSourceLength``.
    public let mermaidDiagramType: String?
    /// Every problem, sorted by where it starts.
    public let diagnostics: [ValidationDiagnostic]
    /// The work units the render used, the lenient parse and the layout together, as a view's render
    /// charges them (``Control/workUsed``): the same in Kotlin and Swift and on every device. A diagram
    /// over ``Control/defaultWorkBudget`` fails with `MF3004`; one over a quarter of it draws, with an
    /// `MF5003` warning. 0 when nothing was rendered (an internal error).
    public let workUsed: Int

    init(
        _ source: String, _ verdict: Verdict, _ mermaidAccepts: Bool, _ mermaidCheck: MermaidCheck, _ mermaidDiagramType: String?,
        _ diagnostics: [ValidationDiagnostic], _ workUsed: Int = 0
    ) {
        self.source = source
        self.verdict = verdict
        self.mermaidAccepts = mermaidAccepts
        self.mermaidCheck = mermaidCheck
        self.mermaidDiagramType = mermaidDiagramType
        self.diagnostics = diagnostics
        self.workUsed = workUsed
    }

    /// This validation as one line of JSON, the same bytes in Kotlin and Swift: `verdict`
    /// (`"draws"`, `"drawsWithWarnings"`, `"fails"`), `mermaidAccepts`, `diagramType` (Mermaid's id, or
    /// null), `mermaidVersion`, `workUsed` and `diagnostics`, each a Language Server Protocol `Diagnostic`: `range`
    /// (0-based `line`, UTF-16 `character`), `severity` (1 error, 2 warning, 3 information), `code`,
    /// `codeDescription.href` (the code's row in conformance/diagnostics.md on GitHub), `source`
    /// (`"merfolk"`), `message`, and `data` with `phase`, `hint` (or null) and merfolk's own 1-based
    /// `line`, `column`, `endLine`, `endColumn` and UTF-16 `offset` and `endOffset`.
    public func toJson() -> String { ValidationForms.json(self) }

    /// This validation as plain text for a model to read: the verdict on the first line, then for each
    /// diagnostic its severity, code, phase, place and message, the source line with a caret under the
    /// range, and the hint. Deterministic, the same in Kotlin and Swift; ends with a line break.
    public func toPromptText() -> String { ValidationForms.promptText(self) }

    public var description: String {
        "Validation(\(verdict), mermaidAccepts=\(mermaidAccepts), mermaidDiagramType=\(mermaidDiagramType ?? "nil"), workUsed=\(workUsed), \(diagnostics.count) diagnostics)"
    }
}

/// What merfolk can say of Mermaid's verdict on a source, from strict mode's first error. Strict mode
/// rejects what Mermaid rejects, but it also stops where merfolk cannot read on, and there Mermaid's
/// verdict is not known.
enum MermaidCheck: Sendable {
    /// The strict parse accepts it, as Mermaid does on the corpus, or it is Mermaid's `error` diagram, which Mermaid accepts.
    case accepts

    /// Strict mode's error is one Mermaid gives too.
    case rejects

    /// A diagram type Mermaid draws and merfolk does not read (`MF1001` naming it): Mermaid's beta types.
    case typeNotRead

    /// Strict mode stopped at what merfolk does not support yet (`MF2001` to `MF2004`), which Mermaid usually accepts.
    case partNotRead

    /// Strict mode stopped at one of merfolk's limits (an `MF3xxx`), which Mermaid does not have.
    case pastLimits

    /// An internal error in merfolk (`MF9001`).
    case internalError
}

/// What a view does with a render request before laying it out: the views' rule, which
/// ``Merfolk/validate(_:)`` shares.
package enum DrawStep: Sendable {
    /// Nothing to draw yet: a blank source, or a model with nothing in it and nothing to say. The view shows its placeholder.
    case placeholder

    /// The view shows its failure, with the request's diagnostics.
    case fail

    /// The view lays the model out.
    case layOut
}

extension StreamRequest {
    /// What a view does with this request before any layout. A blank source is a placeholder, never an
    /// error. A complete source with an error left over (not a diagram, a limit) fails: its model is
    /// missing or cut short (while streaming, the session has held errors back already). A model with
    /// nothing in it is a placeholder (a header only), or a failure once the source is complete and has
    /// diagnostics (every statement skipped). Anything else is laid out.
    package var drawStep: DrawStep {
        if Validator.isBlank(source) { return .placeholder }
        if isComplete && parse.hasErrors { return .fail }
        guard let m = model, !m.isEmpty else {
            return isComplete && !diagnostics.isEmpty ? .fail : .placeholder
        }
        return .layOut
    }
}

/// ``Merfolk/validate(_:)``'s work.
enum Validator {
    /// The views' default layout on a phone: adaptive, at the 360-point width class, readable at 11 points.
    static let viewport = Viewport(WidthClass.of(360.0))

    /// True when `source` is white space only, as JavaScript's `\s` reads it.
    static func isBlank(_ source: String) -> Bool {
        for c in source.utf16 where !CharClasses.isJsSpace(c) { return false }
        return true
    }

    /// One diagnostic found, with where it came from.
    private struct Found {
        let diagnostic: Diagnostic
        let phase: DiagnosticPhase
        let index: Int
    }

    static func validate(_ merfolk: Merfolk, _ source: String) -> Validation {
        let strict = merfolk.parse(source, mode: .strict)
        let control = Control(workBudget: Control.defaultWorkBudget)
        let lenient = merfolk.parse(source, mode: .lenient, control: control)
        var found: [Found] = []
        // Lenient's complete list, as the views would report it.
        for d in lenient.diagnostics { found.append(Found(diagnostic: d, phase: phaseOf(d.code, false), index: found.count)) }
        // Strict mode's error (it stops at its first), added where lenient mode says nothing: Mermaid rejects
        // the source there, so an error, or an `MF2xxx` merfolk does not support yet, so a warning.
        var strictErrors: [Diagnostic] = []
        for d in strict.diagnostics {
            if d.severity != .error { continue }
            strictErrors.append(d)
            if startsAtAny(lenient.diagnostics, d.range.start) { continue }
            let severity: Severity = d.code.code.utf16HasPrefix("MF2") ? .warning : .error
            found.append(
                Found(
                    diagnostic: Diagnostic(code: d.code, severity: severity, message: d.message, range: d.range), phase: phaseOf(d.code, false),
                    index: found.count
                )
            )
        }
        let request = StreamRequest(source, [], true, lenient, lenient.model, lenient.diagnostics, [], false)
        var drawn = false
        let model = lenient.model
        switch request.drawStep {
        case .placeholder:
            if lenient.diagnostics.isEmpty { found.append(Found(diagnostic: nothingToDraw(lenient), phase: .parse, index: found.count)) }
        case .fail:
            break
        case .layOut:
            if let model {
                let result = merfolk.scene(model, TestTextMeasurer(), .neoLite, control: control, viewport: viewport, policy: .adaptive)
                for d in result.diagnostics { found.append(Found(diagnostic: d, phase: phaseOf(d.code, true), index: found.count)) }
                drawn = result.scene != nil
            }
        }
        // Drawn, with less than three quarters of the budget to spare: a larger one like it may not draw.
        if drawn && control.workUsed > Control.defaultWorkBudget / 4 {
            found.append(Found(diagnostic: nearBudget(control.workUsed), phase: .limit, index: found.count))
        }
        if let model {
            for d in Families.notDrawn(model) { found.append(Found(diagnostic: d, phase: .layout, index: found.count)) }
            for d in codeFences(source, model, lenient.diagnostics) { found.append(Found(diagnostic: d, phase: .parse, index: found.count)) }
        }
        // By where each starts; equal starts keep the order above.
        // parity: a total order, with the index as the tie-break.
        let sorted = found.sorted { a, b in
            a.diagnostic.range.start != b.diagnostic.range.start ? a.diagnostic.range.start < b.diagnostic.range.start : a.index < b.index
        }
        let detected = detect(source, merfolk.limits)
        let type = detected?.mermaidId
        let units = Array(source.utf16)
        let statements = ValidationHints.Statements(lenient.statements)
        var out: [ValidationDiagnostic] = []
        out.reserveCapacity(sorted.count)
        var warned = false
        for f in sorted {
            let d = f.diagnostic
            if d.severity != .info { warned = true }
            let hint = ValidationHints.hint(d, units, type, statements)
            out.append(ValidationDiagnostic(d.code, severityOf(d, strictErrors), d.message, d.range, f.phase, hint))
        }
        let verdict: Verdict = !drawn ? .fails : warned ? .drawsWithWarnings : .draws
        return Validation(source, verdict, !strict.hasErrors, mermaidCheck(strict, detected), type, out, control.workUsed)
    }

    /// What `strict`'s first error says of Mermaid's verdict. An `MF1001` for a type `detected` merfolk
    /// has no family for, a limit, an internal error and an `MF2xxx` merfolk does not support say
    /// nothing of it; any other error is Mermaid's too. Two of Mermaid's types without a family are
    /// known: `---`, which Mermaid registers only to reject (frontmatter not closed, or not at the
    /// start), and its `error` diagram, whose parse reads nothing, so Mermaid accepts it once the
    /// frontmatter and directives, which strict mode reads before its `MF1001`, are accepted.
    private static func mermaidCheck(_ strict: ParseResult, _ detected: DetectedDiagram?) -> MermaidCheck {
        var first: Diagnostic? = nil
        for d in strict.diagnostics where d.severity == .error {
            first = d
            break
        }
        guard let code = first?.code else { return .accepts }
        if code == .unknownDiagramType, let detected, detected.family == nil {
            switch detected.mermaidId {
            case "---": return .rejects
            case "error": return .accepts
            default: return .typeNotRead
            }
        }
        if code == .internalError { return .internalError }
        if code.code.utf16HasPrefix("MF3") { return .pastLimits }
        if code.code.utf16HasPrefix("MF2") && code != .rejectedByMermaid { return .partNotRead }
        return .rejects
    }

    /// `MF5003`: the render used `used` units, more than a quarter of the views' budget. Over `0..0`, as `MF3004`.
    private static func nearBudget(_ used: Int) -> Diagnostic {
        Diagnostic(
            code: .nearWorkBudget, severity: .warning,
            message:
                "The diagram uses \(used) work units, more than a quarter of the work budget of \(Control.defaultWorkBudget); a larger one like it may be too complex to draw",
            range: SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
        )
    }

    /// `limit` for every `MF3xxx`; `layout` for the layout's others; `parse` for the rest.
    private static func phaseOf(_ code: DiagnosticCode, _ fromLayout: Bool) -> DiagnosticPhase {
        if code.code.utf16HasPrefix("MF3") { return .limit }
        if fromLayout { return .layout }
        return .parse
    }

    /// `d`'s severity in ``Validation/diagnostics``, which says what Mermaid thinks of the source, not what
    /// lenient mode did with the statement. A warning is an error where Mermaid rejects the source: every
    /// `MF1xxx` (what Mermaid's parse or database rejects; lenient mode skips or patches the statement), an
    /// `MF2005` (text Mermaid's lexer rejects, which lenient mode keeps), and strict mode's error itself,
    /// the same code at the same start in `strictErrors` (an `MF4001` on a theme value Mermaid's theme
    /// derivation throws on). Every other `MF2xxx` stays a warning, even where strict mode stops (`MF2001`
    /// to `MF2004`: merfolk does not support it yet, and Mermaid accepts it), and so does every other
    /// warning. Errors and information stay as they are.
    private static func severityOf(_ d: Diagnostic, _ strictErrors: [Diagnostic]) -> Severity {
        if d.severity != .warning { return d.severity }
        let code = d.code.code
        if code.utf16HasPrefix("MF1") || d.code == .rejectedByMermaid { return .error }
        if code.utf16HasPrefix("MF2") { return .warning }
        for s in strictErrors where s.code == d.code && s.range.start == d.range.start { return .error }
        return .warning
    }

    private static func startsAtAny(_ diagnostics: [Diagnostic], _ start: Int) -> Bool {
        for d in diagnostics where d.range.start == start { return true }
        return false
    }

    /// Mermaid's `detectType` for `source`, or nil (no detector matches, or the source is past the length limit and not read).
    private static func detect(_ source: String, _ limits: Limits) -> DetectedDiagram? {
        if source.utf16.count > limits.maxSourceLength { return nil }
        let src = MermaidSource(Array(source.utf16))
        return DiagramDetector.detect(src.detectionText, src.text)
    }

    /// `MF5002` over the header (the first statement), or `0..0` when there is none.
    private static func nothingToDraw(_ parse: ParseResult) -> Diagnostic {
        let header = parse.statements.first?.range ?? SourceRange(start: 0, end: 0, startLine: 1, startColumn: 1, endLine: 1, endColumn: 1)
        return Diagnostic(
            code: .nothingToDraw, severity: .error,
            message: "The diagram has nothing to draw, so the phone shows an empty placeholder", range: header
        )
    }

    /// `MF5001` for each line of `source` that is a Markdown code fence (three or more backticks or tildes
    /// after any white space) and that no diagnostic of `lenient` starts in: the parse took it in as
    /// part of the diagram. Over the line's text, without the white space around it.
    private static func codeFences(_ text: String, _ model: DiagramModel, _ lenient: [Diagnostic]) -> [Diagnostic] {
        let source = Array(text.utf16)
        var out: [Diagnostic] = []
        // Sorted, so each fence line is one search, not a walk over every diagnostic and node.
        // parity: integers, a total order.
        let starts = lenient.map { $0.range.start }.sorted()
        let nodes = nodeStarts(model)
        var lineStart = 0
        var line = 1
        while lineStart <= source.count {
            var lineEnd = lineStart
            while lineEnd < source.count && source[lineEnd] != 0x0A && source[lineEnd] != 0x0D { lineEnd += 1 }
            var s = lineStart
            while s < lineEnd && CharClasses.isJsSpace(source[s]) { s += 1 }
            var e = lineEnd
            while e > s && CharClasses.isJsSpace(source[e - 1]) { e -= 1 }
            if isFence(source, s, e) && !startsWithin(starts, lineStart, lineEnd) {
                let fence = utf16String(source[s..<e])
                let range = SourceRange(start: s, end: e, startLine: line, startColumn: s - lineStart + 1, endLine: line, endColumn: e - lineStart + 1)
                let message: String
                if let node = nodeOnLine(model, nodes, lineStart, lineEnd) {
                    message = "The Markdown code fence '\(fence)' is drawn as a node labelled '\(node)'"
                } else {
                    message = "The Markdown code fence '\(fence)' is read as part of the diagram"
                }
                out.append(Diagnostic(code: .codeFence, severity: .warning, message: message, range: range))
            }
            if lineEnd >= source.count { break }
            lineStart = source[lineEnd] == 0x0D && lineEnd + 1 < source.count && source[lineEnd + 1] == 0x0A ? lineEnd + 2 : lineEnd + 1
            line += 1
        }
        return out
    }

    /// Three or more of the same fence character, a backtick or a tilde, at `s`.
    private static func isFence(_ source: [UInt16], _ s: Int, _ e: Int) -> Bool {
        if e - s < 3 { return false }
        let c = source[s]
        if c != 0x60 && c != 0x7E { return false }
        return source[s + 1] == c && source[s + 2] == c
    }

    /// Whether one of `starts` (sorted) is in `start` to `end`, both included.
    private static func startsWithin(_ starts: [Int], _ start: Int, _ end: Int) -> Bool {
        let i = firstAtOrAfter(starts.count, { starts[$0] }, start)
        return i < starts.count && starts[i] <= end
    }

    /// The first index below `size` whose value (`at`, ascending) is `value` or more.
    private static func firstAtOrAfter(_ size: Int, _ at: (Int) -> Int, _ value: Int) -> Int {
        var lo = 0
        var hi = size
        while lo < hi {
            let mid = (lo + hi) / 2
            if at(mid) < value { lo = mid + 1 } else { hi = mid }
        }
        return lo
    }

    /// A flowchart's node indices by where each node starts (model order for equal starts); empty for another family.
    private static func nodeStarts(_ model: DiagramModel) -> [Int] {
        guard case .flowchart(let m) = model else { return [] }
        let nodes = m.nodes
        // parity: a total order, with the index as the tie-break.
        return Array(nodes.indices).sorted { a, b in
            nodes[a].range.start != nodes[b].range.start ? nodes[a].range.start < nodes[b].range.start : a < b
        }
    }

    /// The label of the flowchart node that starts first on the line `start` to `end`, or nil.
    private static func nodeOnLine(_ model: DiagramModel, _ order: [Int], _ start: Int, _ end: Int) -> String? {
        guard case .flowchart(let m) = model else { return nil }
        let nodes = m.nodes
        let i = firstAtOrAfter(order.count, { nodes[order[$0]].range.start }, start)
        if i < order.count && nodes[order[i]].range.start < end { return nodes[order[i]].label }
        return nil
    }
}
