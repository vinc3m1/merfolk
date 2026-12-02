// Diagnostics: stable tier. The code registry is conformance/diagnostics.md.
// Port changes line by line to Diagnostics.kt.

/// How serious a diagnostic is.
public enum Severity: Hashable, Sendable {
    /// The source was rejected (strict mode), or nothing could be drawn.
    case error

    /// Lenient mode skipped or changed something; the rest was still parsed.
    case warning

    /// Nothing was lost; the host may show it or not.
    case info
}

/// A stable diagnostic code such as `MF1003`. Codes never change meaning; new ones may be added.
/// `MF1xxx` are syntax errors, `MF2xxx` where merfolk and Mermaid differ (syntax merfolk does not
/// support yet, and syntax lenient mode keeps that Mermaid rejects), `MF3xxx` limits and
/// host stops (work budget, cancellation), `MF4xxx` theme and style values, `MF5xxx` what only
/// ``Merfolk/validate(_:)`` reports (lints: a source Mermaid and merfolk both read that is probably not
/// what was meant), and `MF9xxx` internal errors. The codes below are shared by every diagram family; each family's own codes are in a range of its
/// own (`MF11xx`, `MF21xx`, … for sequence diagrams; conformance/diagnostics.md) and in `all` too.
public struct DiagnosticCode: Hashable, Sendable, CustomStringConvertible {
    /// The code as written in docs and fixtures, for example `MF1003`.
    public let code: String

    private init(_ code: String) {
        self.code = code
    }

    public var description: String { code }

    /// The source is not a diagram merfolk draws: an empty source, no Mermaid diagram type at all
    /// (`Unknown diagram type; …; found 'foo'`), a malformed flowchart header (`graphs TD`), or the
    /// header of a diagram type merfolk does not support yet, which the message names (`Info diagrams
    /// are not supported yet (Mermaid diagram type 'info')`).
    public static let unknownDiagramType = DiagnosticCode("MF1001")

    /// The header's direction is not one Mermaid knows.
    public static let invalidDirection = DiagnosticCode("MF1002")

    /// A token appeared where the grammar does not allow it.
    public static let unexpectedToken = DiagnosticCode("MF1003")

    /// Text no lexer rule matches, such as a stray `)` or an emoji in a node id.
    public static let unrecognizedText = DiagnosticCode("MF1004")

    /// The input ended inside a label, string, edge label or subgraph (a `subgraph` with no `end`).
    public static let unterminated = DiagnosticCode("MF1005")

    /// Shape data names a shape Mermaid does not have, such as `A@{ shape: nope }`.
    public static let unknownShape = DiagnosticCode("MF1006")

    /// Shape data Mermaid's YAML reader rejects, such as a key given twice.
    public static let invalidShapeData = DiagnosticCode("MF1007")

    /// The frontmatter is not YAML that Mermaid reads (js-yaml rejects it, so Mermaid rejects the source).
    public static let invalidFrontmatter = DiagnosticCode("MF1008")

    /// `linkStyle` names an edge index the diagram does not have (yet). Mermaid rejects the source.
    public static let linkStyleOutOfRange = DiagnosticCode("MF1009")

    /// A statement merfolk does not support yet. None is left in flowcharts; kept for other diagram types.
    public static let unsupportedStatement = DiagnosticCode("MF2001")

    /// Was a node shape merfolk did not support. No longer reported: every Mermaid 12.2.0 shape is drawn.
    public static let unsupportedShape = DiagnosticCode("MF2002")

    /// An edge merfolk does not support yet: an edge label whose ends do not match (`x-- a -->`), or an edge to an id only an edge has.
    public static let unsupportedEdge = DiagnosticCode("MF2003")

    /// Other syntax merfolk does not support yet, such as shape data YAML merfolk does not read or frontmatter YAML anchors.
    public static let unsupportedSyntax = DiagnosticCode("MF2004")

    /// Syntax Mermaid 12.2.0 rejects but lenient mode keeps: a `.` in an unquoted dotted edge label,
    /// an `=` in a thick one. A lenient warning only; strict mode reports `unrecognizedText`, as Mermaid does.
    public static let rejectedByMermaid = DiagnosticCode("MF2005")

    /// Two subgraphs list each other (by id), so each would be inside the other. Mermaid 12.2.0 parses
    /// this but cannot draw it; merfolk leaves the link that closes the loop out. A warning in both modes.
    public static let subgraphCycle = DiagnosticCode("MF2006")

    /// Configuration merfolk does not use: a frontmatter or `%%{init}%%` key such as `theme` or `look`, a
    /// curve it draws as its default one, a directive other than `init`. Information only, in both modes.
    public static let ignoredConfig = DiagnosticCode("MF2008")

    /// Part of the source merfolk reads and Mermaid draws but merfolk does not: an icon or an image
    /// (shape data `icon` and `img`, `::icon(…)`, an architecture icon other than the built-in ones).
    /// A warning from ``Merfolk/validate(_:)`` only, over the element.
    public static let notDrawn = DiagnosticCode("MF2009")

    /// The source is longer than ``Limits/maxSourceLength``.
    public static let sourceTooLong = DiagnosticCode("MF3001")

    /// The diagram has more nodes than ``Limits/maxNodes``.
    public static let tooManyNodes = DiagnosticCode("MF3002")

    /// The diagram has more edges than ``Limits/maxEdges``.
    public static let tooManyEdges = DiagnosticCode("MF3003")

    /// The render used more than its ``Control/workBudget``: the diagram is too complex to draw, on any
    /// device. Nothing is drawn; the views remember the failure for that budget, so the same source is
    /// not worked on again.
    public static let workBudgetExceeded = DiagnosticCode("MF3004")

    /// The host cancelled the render through its ``Control``. Nothing is drawn and nothing is cached.
    public static let cancelled = DiagnosticCode("MF3005")

    /// The diagram needs more nodes plus bend points than the layout allows (100,000): long links
    /// across many ranks. Comes from `Merfolk.scene`; nothing is drawn and nothing is cached.
    public static let tooLargeToLayOut = DiagnosticCode("MF3006")

    /// A cluster would be nested deeper than ``Limits/maxSubgraphDepth``.
    public static let subgraphsTooDeep = DiagnosticCode("MF3007")

    /// The diagram has more clusters than ``Limits/maxSubgraphs``.
    public static let tooManySubgraphs = DiagnosticCode("MF3008")

    /// A sequence diagram has more messages and notes than ``Limits/maxMessages``.
    public static let tooManyMessages = DiagnosticCode("MF3009")

    /// A class or entity relationship diagram has more attributes and methods than ``Limits/maxMembers``.
    public static let tooManyMembers = DiagnosticCode("MF3010")

    /// A label is longer than the label length limit (2,000 UTF-16 units); it is drawn cut to its first
    /// 1,999 and `…`. A warning, in both modes; the model keeps the whole text.
    public static let labelTooLong = DiagnosticCode("MF3011")

    /// A view stopped a render after 30 seconds of its thread's CPU time: work the ``Control/workBudget``
    /// did not see, a bug in merfolk (the core never reads a clock; the views make this code). Nothing is
    /// drawn and nothing is cached; the next attach or restart tries again.
    public static let tookTooLong = DiagnosticCode("MF3014")

    /// Optional layout work (crossing reduction, the phone fit's later layouts) stopped at its share of
    /// the ``Control/workBudget``, and the diagram is drawn with the best layout found by then.
    /// Information, from `Merfolk.scene`, with the scene.
    public static let layoutCutShort = DiagnosticCode("MF3013")

    /// A theme colour override (host or source `themeVariables`) that is not a colour. It is ignored.
    public static let invalidThemeColor = DiagnosticCode("MF4001")

    /// A `style`, `classDef` or `linkStyle` value merfolk cannot draw, such as `fill:notacolor`. It is ignored.
    public static let invalidStyleValue = DiagnosticCode("MF4002")

    /// A line that is a Markdown code fence (```` ``` ````, ```` ```mermaid ````) which the parse took in
    /// without a diagnostic: in a flowchart it is a node labelled ```` ``` ````. A warning from
    /// ``Merfolk/validate(_:)`` only.
    public static let codeFence = DiagnosticCode("MF5001")

    /// The source has a header and nothing to draw, so the phone shows an empty placeholder (Mermaid
    /// draws an empty picture). An error from ``Merfolk/validate(_:)`` only, over the header.
    public static let nothingToDraw = DiagnosticCode("MF5002")

    /// The render used more than a quarter of ``Control/defaultWorkBudget``, the views' budget: it
    /// draws, but a larger diagram like it may not. A warning from ``Merfolk/validate(_:)`` only.
    public static let nearWorkBudget = DiagnosticCode("MF5003")

    /// A bug in merfolk. The source may be fine.
    public static let internalError = DiagnosticCode("MF9001")

    /// Every code: the shared ones in registry order, then each family's own.
    public static let all: [DiagnosticCode] = [
        unknownDiagramType, invalidDirection, unexpectedToken, unrecognizedText, unterminated,
        unknownShape, invalidShapeData, invalidFrontmatter, linkStyleOutOfRange,
        unsupportedStatement, unsupportedShape, unsupportedEdge, unsupportedSyntax, rejectedByMermaid,
        subgraphCycle, ignoredConfig, notDrawn, sourceTooLong, tooManyNodes, tooManyEdges, workBudgetExceeded,
        cancelled, tooLargeToLayOut, subgraphsTooDeep, tooManySubgraphs, tooManyMessages, tooManyMembers, labelTooLong,
        layoutCutShort, tookTooLong,
        invalidThemeColor, invalidStyleValue, codeFence, nothingToDraw, nearWorkBudget, internalError,
    ] + Families.familyCodes

    /// A family's own code, such as `MF1101`, for the `codes` list in its `<Family>Family.swift` (and a
    /// public constant, in an extension of `DiagnosticCode` in the family's file, when hosts may test
    /// for it). It must be in the family's range in conformance/diagnostics.md.
    static func family(_ code: String) -> DiagnosticCode { DiagnosticCode(code) }
}

/// A span of the source. Offsets are UTF-16 code units, the same units as iOS's `NSRange` and
/// Android's `CharSequence`; `end` is exclusive. Lines and columns are 1-based, columns in UTF-16 units.
/// `\n`, `\r\n` and a lone `\r` each end a line.
public struct SourceRange: Hashable, Sendable, CustomStringConvertible {
    public let start: Int
    public let end: Int
    public let startLine: Int
    public let startColumn: Int
    public let endLine: Int
    public let endColumn: Int

    public init(start: Int, end: Int, startLine: Int, startColumn: Int, endLine: Int, endColumn: Int) {
        self.start = start
        self.end = end
        self.startLine = startLine
        self.startColumn = startColumn
        self.endLine = endLine
        self.endColumn = endColumn
    }

    /// This range as indices into `source`, the string that was parsed. Nil if the offsets do not fit
    /// `source` or fall inside a surrogate pair.
    public func range(in source: String) -> Range<String.Index>? {
        let utf16 = source.utf16
        guard start >= 0, start <= end,
              let lower = utf16.index(utf16.startIndex, offsetBy: start, limitedBy: utf16.endIndex),
              let upper = utf16.index(lower, offsetBy: end - start, limitedBy: utf16.endIndex),
              let lowerIndex = lower.samePosition(in: source.unicodeScalars),
              let upperIndex = upper.samePosition(in: source.unicodeScalars)
        else { return nil }
        return lowerIndex..<upperIndex
    }

    public var description: String { "SourceRange(\(start)..\(end), \(startLine):\(startColumn)-\(endLine):\(endColumn))" }
}

/// One problem found in the source.
public struct Diagnostic: Hashable, Sendable, CustomStringConvertible {
    public let code: DiagnosticCode
    public let severity: Severity
    /// A short English sentence for developers. Hosts may show their own text keyed by `code`.
    public let message: String
    public let range: SourceRange

    public init(code: DiagnosticCode, severity: Severity, message: String, range: SourceRange) {
        self.code = code
        self.severity = severity
        self.message = message
        self.range = range
    }

    public var description: String { "Diagnostic(\(code), \(severity), \"\(message)\", \(range))" }
}
