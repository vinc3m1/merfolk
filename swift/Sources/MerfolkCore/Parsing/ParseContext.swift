// Shared parser infrastructure for every diagram family: internal. Port changes line by line to
// ParseContext.kt.

/// Where a parser reports problems. `problemAt` is the mode-dependent kind: in strict mode an error
/// that stops the parse and drops the model, in lenient mode a warning. `report` adds a diagnostic
/// as it is. `isStopped` is true once the parse has ended.
protocol ProblemSink: AnyObject {
    func problemAt(_ code: DiagnosticCode, _ message: String, _ at: SourceRange)

    func report(_ diagnostic: Diagnostic)

    var isStopped: Bool { get }

    /// Charges `units` to the parse's Control; false, the parse stopped with its `MF3004` or `MF3005`, when it says stop.
    func charge(_ units: Int) -> Bool
}

/// The source's frontmatter and `%%{init}%%` directives, read for one family, with every problem
/// reported as the flowchart parser always has: errors (`MF1008`, `MF2004`) through
/// `ProblemSink.problemAt`, so strict mode stops; infos (`MF2008`) as they are; then the source theme
/// colours checked as the views will resolve them (`MF4001`: an error where Mermaid's own parse throws
/// on the value, otherwise a warning).
enum SourceConfig {
    /// A derivation's diagnostics handled between two checks.
    private static let checkDiagnostics = 64

    /// Reads `src`'s configuration for `section`. Returns the reader (its `title`, `themeVariables`
    /// and `markdownAutoWrap`, and `section` filled in), or nil when the source has neither
    /// frontmatter nor directives. Check `ProblemSink.isStopped` after.
    static func read(_ source: [UInt16], _ src: MermaidSource, _ section: ConfigSection, _ sink: ProblemSink) -> ConfigReader? {
        if src.frontmatter == nil && src.directives.isEmpty { return nil }
        // Mermaid reads them after cleanupText, as `MermaidSource.quotedSource` holds the source.
        let reader = ConfigReader(src.quotedSource, src, section, ConfigCharge { sink.charge($0) })
        reader.read()
        if sink.isStopped { return reader }
        for p in reader.problems {
            let r = src.originalRange(min(p.start, source.count), min(max(p.start, p.end), source.count))
            if p.severity == .error {
                sink.problemAt(p.code, p.message, r)
                if sink.isStopped { return reader }
            } else {
                sink.report(Diagnostic(code: p.code, severity: p.severity, message: p.message, range: r))
            }
        }
        let variables = reader.themeVariables()
        if variables.isEmpty { return reader }
        var overrides: [ThemeOverride] = []
        for v in variables { overrides.append(ThemeOverride(v.name, v.value, range: v.range)) }
        // Each variable is derived three times below (Mermaid's probe, then each scheme): a unit each
        // time, charged before each derivation (a list of thousands is thousands of overrides; each
        // scheme's derivation charges its own, and checks as it goes); and each diagnostic a derivation
        // gives a unit, a check every 64.
        if !sink.charge(overrides.count) { return reader }
        // Where Mermaid's parse throws on a value, strict mode rejects the source; otherwise a warning.
        var rejected = Set<SourceRange>() // lookup only, never iterated
        for i in ThemeResolver.rejectedByMermaid(overrides) where i < overrides.count { rejected.insert(overrides[i].range) }
        var seen = Set<Diagnostic>() // lookup only, never iterated
        for dark in [false, true] {
            guard let resolved = ThemeResolver.resolve(dark, [], overrides, charge: { sink.charge($0) }) else { return reader }
            let diagnostics = resolved.diagnostics
            for k in 0..<diagnostics.count {
                if k % checkDiagnostics == checkDiagnostics - 1 && !sink.charge(checkDiagnostics) { return reader }
                let d = diagnostics[k]
                if !seen.insert(d).inserted { continue }
                if rejected.contains(d.range) {
                    sink.problemAt(d.code, d.message, d.range)
                    if sink.isStopped { return reader }
                } else {
                    sink.report(d)
                }
            }
        }
        return reader
    }
}

/// What a parse charges for a store whose entries each cost far less time than the corpus's median
/// unit: a reference to a declaration copied onto an element, a UTF-16 unit of class text a statement
/// adds (docs/design/2026-12-01-render-limits.md, "Sizing the budget"). One unit per `entries` entries,
/// or part of `entries`, charged before the store grows, so a store's units follow the memory it holds:
/// at most about 64 bytes a unit in Swift (a `String` value is 16 bytes) and 32 on Android's runtime
/// (UTF-16 text in a growing builder), so 64 MB and 32 MB at a budget of 1,000,000. Its time
/// is a tenth to a hundredth of the median's a unit even so (a copy of references, an append).
enum StoreCharge {
    /// Entries stored a unit.
    static let entries = 4

    /// The units for storing `count` entries.
    static func units(_ count: Int) -> Int { (count + entries - 1) / entries }
}

/// Charges a parse for the text it reads (docs/design/2026-12-01-render-limits.md, "Parsing charged by
/// the text read"): one unit per `units` UTF-16 units of `text`, a line at a time, as a statement loop
/// step reaches the line, so a statement of thousands of units is paid for by its length, before it is
/// read, in every family. On top of the units a family charges for its tokens and statements.
///
/// Why 8: reading a long statement, as the hostile set's single statements of 40,000 to 50,000 UTF-16
/// units do (a plain label, a Markdown label, a list, a string never closed), takes 20 to 100 ns a
/// UTF-16 unit on the reference JVM (whole parse stages, so upper bounds), and Gantt's list of dates
/// about 400; the corpus's median unit takes about 470 ns there, so 8 units of text cost a third to
/// two thirds of a median unit, and up to seven for the dates. The same divisor as measured text
/// (`ChargedMeasurer`); a smaller one errs toward charging reading too much.
struct TextCharge {
    /// UTF-16 units of text a unit.
    static let units = 8

    private let text: [UInt16]

    /// `text` before here has been charged: always a line's start, or `text`'s end.
    private var charged = 0

    init(_ text: [UInt16]) {
        self.text = text
    }

    /// The units for the text from where the last charge ended through the end of `at`'s line, its line
    /// break included; 0 when that line has been charged. Each UTF-16 unit is read here at most once,
    /// and the units of a parse add up to `end / units` for the text charged through `end`, however
    /// its steps fall.
    mutating func through(_ at: Int) -> Int {
        if at < charged { return 0 }
        var end = min(at, text.count)
        while end < text.count && text[end] != ch("\n") { end += 1 }
        if end < text.count { end += 1 }
        let result = end / Self.units - charged / Self.units
        charged = end
        return result
    }
}

/// One parse of one source, shared by the family parsers (the flowchart parser predates it and keeps
/// its own copy of the same rules): the preprocessed text (`src`, Mermaid's preprocessing for every
/// family), the diagnostics and statement spans so far, the strict and lenient rules for problems, the
/// `Limits` errors, the `Control` checks, and the result.
///
/// Rules every family follows (conformance/README.md):
/// - Offsets are into `text` (the cleaned text); `range` maps them back to the original source.
/// - `problem` is the usual way to report: in strict mode the first one is an error that stops the
///   parse and drops the model (Mermaid rejects the source); in lenient mode it is a warning and the
///   parser skips the statement (`StatementKind.skipped`) and goes on.
/// - A `Limits` value is never exceeded: the statement that would go over it is not applied, and
///   `overLimit` reports the typed `MF3xxx` error, which stops the parse in both modes (strict mode
///   also drops the model).
/// - Charge `control` once per statement loop step (`step`, at the step's place in `text`, which also
///   charges the text read); when it says stop, return `result`.
/// - Each statement gets one `addStatement` span, from its first token through its separator, so the
///   streaming session can cut at statement boundaries.
/// - Read the text with `char` (checked: an index out of range sets `fault`, which `Families.parse`
///   turns into the same MF9001 that Kotlin's exception gives).
class ParseContext: ProblemSink {
    let source: [UInt16]
    let mode: ParseMode
    let limits: Limits
    let control: Control
    let src: MermaidSource
    let detected: DetectedDiagram

    /// The cleaned text, ending with the appended `\n` at `virtualNewline`.
    let text: [UInt16]
    let virtualNewline: Int

    private(set) var diagnostics: [Diagnostic] = []
    private(set) var statements: [StatementSpan] = []

    /// Parsing has ended: a strict-mode error, a limit, or a fatal error.
    private(set) var stopped = false

    /// The model is nil: a strict-mode error or a fatal error.
    private(set) var rejected = false

    /// An index was out of range: a bug, reported as MF9001.
    var fault = false

    init(_ source: [UInt16], _ mode: ParseMode, _ limits: Limits, _ control: Control, _ src: MermaidSource, _ detected: DetectedDiagram) {
        self.source = source
        self.mode = mode
        self.limits = limits
        self.control = control
        self.src = src
        self.detected = detected
        text = src.text
        virtualNewline = src.virtualNewline
        textCharge = TextCharge(src.text)
    }

    var isStopped: Bool { stopped }

    /// More text on the last line, with no separator, may complete a statement (`ParseResult.held`):
    /// set by `heldWordEnd`, `holdFrom`, `holdIfLast` and by the families whose statements a later
    /// token on the same line completes. `result` adds the cases of `endsHeld`.
    var held = false

    /// True when an index was out of range here or in the source.
    var faulted: Bool { fault || src.faulted }

    /// `text[i]`, checked.
    func char(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &fault) }

    /// `text` indices `[start, end)` as an original source range.
    func range(_ start: Int, _ end: Int) -> SourceRange { src.range(start, end) }

    func problemAt(_ code: DiagnosticCode, _ message: String, _ at: SourceRange) {
        if mode == .strict {
            diagnostics.append(Diagnostic(code: code, severity: .error, message: message, range: at))
            stopped = true
            rejected = true
        } else {
            diagnostics.append(Diagnostic(code: code, severity: .warning, message: message, range: at))
        }
    }

    func report(_ diagnostic: Diagnostic) {
        diagnostics.append(diagnostic)
    }

    /// A problem whose severity depends on the mode (see the class).
    func problem(_ code: DiagnosticCode, _ message: String, _ start: Int, _ end: Int) {
        problemAt(code, message, range(start, end))
    }

    /// A warning in both modes: something merfolk changed or left out that Mermaid also accepts.
    func warning(_ code: DiagnosticCode, _ message: String, _ start: Int, _ end: Int) {
        diagnostics.append(Diagnostic(code: code, severity: .warning, message: message, range: range(start, end)))
    }

    /// Information in both modes, such as `MF2008` for configuration merfolk ignores.
    func info(_ code: DiagnosticCode, _ message: String, _ start: Int, _ end: Int) {
        diagnostics.append(Diagnostic(code: code, severity: .info, message: message, range: range(start, end)))
    }

    /// An error in either mode that ends parsing. `reject` also drops the model.
    func fatal(_ code: DiagnosticCode, _ message: String, _ start: Int, _ end: Int, _ reject: Bool) {
        diagnostics.append(Diagnostic(code: code, severity: .error, message: message, range: range(start, end)))
        stopped = true
        if reject { rejected = true }
    }

    /// True when one more item would go over `limit` (`count` items so far): then the typed limit error
    /// `code` ("More than `limit` `noun`") is reported over `[start, end)` and parsing stops, dropping
    /// the model in strict mode, as the flowchart parser does for nodes and edges.
    func overLimit(_ count: Int, _ limit: Int, _ code: DiagnosticCode, _ noun: String, _ start: Int, _ end: Int) -> Bool {
        if count < limit { return false }
        fatal(code, "More than \(limit) \(noun)", start, end, mode == .strict)
        return true
    }

    /// Charges `units` to `control`; false (and an `MF3004` or `MF3005` error, no model) when it says stop.
    func charge(_ units: Int) -> Bool {
        if control.charge(units) { return true }
        diagnostics.append(Merfolk.stopDiagnostic(control))
        stopped = true
        rejected = true
        return false
    }

    private var textCharge: TextCharge

    /// One statement loop step at `at`, an index in `text`: `charge`s `units` (one for the step, and the
    /// tokens lexed since the last step where a family counts them) and the text from where the last
    /// step's charge ended through the end of `at`'s line (`TextCharge`), so a long line is paid for
    /// before it is read.
    func step(_ at: Int, _ units: Int = 1) -> Bool { charge(units + textCharge.through(at)) }

    /// A statement span: `start` to `end` in `text`, `complete` when the source holds its separator.
    func addStatement(_ start: Int, _ end: Int, _ kind: StatementKind, _ complete: Bool) {
        statements.append(StatementSpan(range: range(start, end), kind: kind, complete: complete))
    }

    /// `MermaidLexing.heldWordEnd` at the end of `text`; when there is one, the parse is `held` (the
    /// next character decides what the word joins).
    func heldWordEnd() -> Int {
        let end = MermaidLexing.heldWordEnd(self, virtualNewline)
        if end >= 0 { held = true }
        return end
    }

    /// Marks the parse `held` when only white space follows `end` before the end of the input: for a
    /// statement complete without a separator, which the next token on the line may follow as another.
    func holdIfLast(_ end: Int) {
        var i = end
        while i < virtualNewline && CharClasses.isJsSpace(char(i)) { i += 1 }
        if i >= virtualNewline { held = true }
    }

    /// Marks the parse `held` when `from` (a family's held word or unclosed block start) is not -1. Returns `from`.
    @discardableResult
    func holdFrom(_ from: Int) -> Int {
        if from >= 0 { held = true }
        return from
    }

    /// Reads the frontmatter and directives for `section` (`SourceConfig.read`); nil when there are none.
    @discardableResult
    func readConfig(_ section: ConfigSection) -> ConfigReader? { SourceConfig.read(source, src, section, self) }

    /// The result: `model` unless the parse was rejected. A parse that ran to its end is charged for
    /// the text no `step` reached first (a family that reads a block or its last lines in one step).
    func result(_ model: DiagramModel?) -> ParseResult {
        if !stopped { _ = charge(textCharge.through(text.count)) }
        return ParseResult(model: rejected ? nil : model, diagnostics: diagnostics, statements: statements, held: held || Self.endsHeld(source))
    }

    /// `MF1001` for a family merfolk does not draw yet, naming it, over the first line: an error in
    /// both modes, after the configuration's own problems, and no model. The four families stubbed in
    /// `Families` return this until they land.
    func unsupportedFamily(_ section: ConfigSection) -> ParseResult {
        readConfig(section)
        if stopped { return result(nil) }
        var end = 0
        while end < virtualNewline && char(end) != ch("\n") { end += 1 }
        let name = detected.displayName
        // Mermaid's `---` type is there only to reject the source: frontmatter not closed, or not first.
        let what = detected.mermaidId == "---"
            ? " are not valid: frontmatter starts the source and ends with a line '---'"
            : " are not supported yet"
        // parity: a family's display name, ASCII.
        let message = name.prefix(1).uppercased() + name.dropFirst() + what +
            " (Mermaid diagram type '" + detected.mermaidId + "')"
        fatal(.unknownDiagramType, message, 0, end, true)
        return result(nil)
    }

    /// `s` cut at 24 UTF-16 units (not inside a surrogate pair), with `…` when cut, for messages.
    func quote(_ s: [UInt16]) -> String {
        if s.count <= 24 { return utf16String(s) }
        var end = 24
        if UTF16.isLeadSurrogate(s.checked(end - 1, or: 0, fault: &fault)) && UTF16.isTrailSurrogate(s.checked(end, or: 0, fault: &fault)) {
            end -= 1
        }
        return utf16String(s.checkedSlice(0, end, fault: &fault)) + "…"
    }

    /// Whether `source` ends where the next token may complete a statement before it, for every
    /// family but flowcharts (whose statements are complete once their separator is in the
    /// source): after its last statement separator (`CharClasses.isStatementSeparator`) there is
    /// only white space (a statement may wait for the next line's first token: a class diagram's
    /// header, a sequence diagram's `autonumber`, a character no rule reads, which is a statement
    /// of its own); the last character that is not white space is `{` (the block it opens is
    /// complete once the next token arrives: C4's boundaries, a class diagram's `namespace x{`); or
    /// the last line starts with `%` (a comment or directive whose end some families read ahead for:
    /// `%%` then a space in a class diagram).
    static func endsHeld(_ source: [UInt16]) -> Bool {
        var i = source.count - 1
        var blank = true
        var lineStart = ch(" ")
        while i >= 0 {
            let c = source[i]
            if CharClasses.isStatementSeparator(c) { break }
            if !CharClasses.isJsSpace(c) {
                if blank && c == ch("{") { return true }
                blank = false
                lineStart = c
            }
            i -= 1
        }
        return blank || lineStart == ch("%")
    }

    /// `MF3001` when `text` is longer than `limits` allow, with no model: checked before anything
    /// else, for every family, and before the text is copied. Nil when it fits.
    static func sourceTooLong(_ text: String, _ limits: Limits) -> ParseResult? {
        guard let head = overLimitHead(text, limits.maxSourceLength) else { return nil }
        return ParseResult(model: nil, diagnostics: [sourceTooLongDiagnostic(head, limits.maxSourceLength)], statements: [])
    }

    /// The first `limit` + 2 UTF-16 units of `text` when it is longer than `limit` units, else nil.
    /// Reads no more of `text` than that: its UTF-8 length (which the string knows) is at least its
    /// UTF-16 length, so a text no longer than the limit in UTF-8 fits without being read at all.
    static func overLimitHead(_ text: String, _ limit: Int) -> [UInt16]? {
        if text.utf8.count <= limit { return nil }
        let head = Array(text.utf16.prefix(limit < Int.max - 2 ? limit + 2 : Int.max))
        return head.count > limit ? head : nil
    }

    /// Whether `text` is longer than `limit` UTF-16 units, reading at most `limit` + 1 of them.
    static func longer(_ text: String, than limit: Int) -> Bool {
        if text.utf8.count <= limit { return false }
        var n = 0
        for _ in text.utf16 {
            n += 1
            if n > limit { return true }
        }
        return false
    }

    /// `MF3001` for a source longer than `limit`, from its first units (`head`, at least `limit` + 1):
    /// over the first character past the limit. Its line and column are found reading no further than
    /// that character, so rejecting a source costs no more than the limit, however long the source.
    static func sourceTooLongDiagnostic(_ head: [UInt16], _ limit: Int) -> Diagnostic {
        var end = limit + 1
        // limit < end < head.count: both units are in range.
        if end < head.count && UTF16.isLeadSurrogate(head[limit]) && UTF16.isTrailSurrogate(head[end]) { end += 1 }
        let range = plainRange(head, limit, end)
        return Diagnostic(code: .sourceTooLong, severity: .error, message: "The source is longer than the limit of \(limit) characters", range: range)
    }

    /// A range of original offsets without building a `MermaidSource`, for sources over the length limit.
    private static func plainRange(_ source: [UInt16], _ start: Int, _ end: Int) -> SourceRange {
        var line = 1
        var lineStart = 0
        var startLine = 1
        var startColumn = 1
        var i = 0
        while true {
            if i == start {
                startLine = line
                startColumn = i - lineStart + 1
            }
            if i == end || i >= source.count { break }
            let c = source[i]
            if c == ch("\n") || (c == ch("\r") && !(i + 1 < source.count && source[i + 1] == ch("\n"))) {
                line += 1
                lineStart = i + 1
            }
            i += 1
        }
        return SourceRange(start: start, end: end, startLine: startLine, startColumn: startColumn, endLine: line, endColumn: end - lineStart + 1)
    }
}
