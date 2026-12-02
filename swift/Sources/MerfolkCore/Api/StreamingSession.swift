// The streaming session: preview tier. Port changes line by line to StreamingSession.kt.
//
// Native architecture doc, section 7. Chat apps get Mermaid text a few tokens at a time; the view
// redraws as statements complete. The session decides what to draw for each new text; the view runs
// the render (one in flight, newest request wins).
//
// Swift notes: Kotlin compares, measures and cuts strings by UTF-16 code units. So does this file:
// Swift's `String ==` treats canonically equivalent text as equal and `count` counts characters. Text
// that may complete no statement is compared and searched in its UTF-8 bytes, which the string holds
// already (equal bytes are equal code units, a byte prefix a code-unit prefix, and every byte this
// looks for is ASCII); only text that will be parsed is copied to UTF-16 units. The cut is always at a
// statement end, which the parser only puts after an ASCII separator or at the end of the text, so the
// cut text never splits a code point.

/// What ``StreamingSession/update(_:isComplete:)`` says to do.
@_spi(Preview)
public enum StreamStep: Sendable, CustomStringConvertible {
    /// Keep what is on screen: nothing it shows would change. Free to ignore.
    case unchanged

    /// Render the request (it may be a cache hit).
    case render(StreamRequest)

    public var description: String {
        switch self {
        case .unchanged: return "Unchanged"
        case .render(let request): return "Render(\(request))"
        }
    }
}

/// One render the session asks for.
@_spi(Preview)
public struct StreamRequest: Sendable, CustomStringConvertible {
    /// The text to draw: the whole source when `isComplete`, otherwise the source up to the end of the last
    /// statement before the first incomplete one (the streaming cut). Empty when no statement is
    /// complete yet.
    public let source: String
    public let isComplete: Bool
    /// The lenient parse of `source`. For an empty cut it is empty: no model, no diagnostics, no
    /// statements.
    public let parse: ParseResult
    /// What to draw: the parse's model, with the held direction while streaming. Nil, or a flowchart
    /// with no nodes, means there is nothing to draw yet (the view shows its placeholder), unless
    /// `isComplete` and `diagnostics` has errors (the view shows the error).
    public let model: DiagramModel?
    /// What the view may show: every diagnostic of the parse when `isComplete`, none while streaming.
    public let diagnostics: [Diagnostic]
    /// The parse's diagnostics while streaming (errors and warnings in the complete statements, held
    /// back until the final update); empty when `isComplete`.
    public let heldBack: [Diagnostic]
    /// True when `model`'s direction is the one this stream started with, not the source's (a direction
    /// flip while streaming holds until the final update).
    public let directionHeld: Bool

    /// `source` as UTF-16 code units, for the session's comparisons; empty for a final request, which
    /// the session never compares.
    let units: [UInt16]

    init(
        _ source: String, _ units: [UInt16], _ isComplete: Bool, _ parse: ParseResult, _ model: DiagramModel?, _ diagnostics: [Diagnostic],
        _ heldBack: [Diagnostic], _ directionHeld: Bool
    ) {
        self.source = source
        self.units = units
        self.isComplete = isComplete
        self.parse = parse
        self.model = model
        self.diagnostics = diagnostics
        self.heldBack = heldBack
        self.directionHeld = directionHeld
    }

    public var description: String {
        "StreamRequest(\(source.utf16.count) chars, isComplete=\(isComplete), \(parse.statements.count) statements, "
            + "heldBack=\(heldBack.count), directionHeld=\(directionHeld))"
    }
}

/// Turns successive texts of one diagram into render requests (native architecture doc, section 7).
/// Views own one each. Not thread-safe: call it from one thread (views use the main thread; it parses,
/// which is linear in the source and only happens when a statement may have completed).
///
/// Rules:
/// - **Streaming cut.** While `isComplete` is false, only the text up to the end of the last statement
///   before the first incomplete one is drawn (`StatementSpan.complete`). The incomplete tail is dropped,
///   not guessed at, and so are its diagnostics.
/// - **Nothing changed.** If the cut text equals the last request's, the step is ``StreamStep/unchanged``.
///   Text appended with no separator (`mayComplete`) is answered without parsing when the last parse
///   was not held (`isHeld`): then no statement can complete before the next separator, so the parse
///   would give the same answer.
/// - **Subgraphs.** A `subgraph` line and the statements inside are drawn as they complete; the cluster
///   is drawn once its `end` is complete (until then the cut text has an unclosed subgraph, whose
///   warning is held back). Made-up `subGraph<n>` ids are numbered in closing order, which a stream
///   never changes, so no id is renumbered. One case does change: a node whose id a later subgraph
///   takes is drawn as that node until the subgraph's `end`, and then as the cluster.
/// - **Swallowed boundaries hold.** Mermaid lets a link take the newlines around it, so `A` and then a
///   line `--> B` are one statement and the cut can move back. While the text only grows, the session
///   keeps the last request instead of drawing less; ids never change, so nothing is renumbered.
/// - **Errors are held back** until the final update: requests carry them in `heldBack`, not
///   `diagnostics`, and a cut text without a model leaves the last request in place.
/// - **Direction holds.** The first request of a stream fixes the direction until the final update.
/// - A trailing `\r` is not a boundary until the next unit arrives (it may start a CRLF).
/// - A statement that would go over a ``Limits`` value is never in the cut (the parser stops before it),
///   so its error shows only with the final update. A text past ``Limits/maxSourceLength`` parses to
///   nothing, so while it streams the session keeps the last request (or asks for an empty one) without
///   parsing, copying or comparing more of the text than that request's.
/// - A stream ends at an update with `isComplete` true; the next update starts a new one.
///
/// `parse`, when given, parses in place of `merfolk`'s lenient parse: views pass one that caches parses
/// by source and charges their render's ``Control``. It must return what `merfolk.parse(source)` would,
/// or a result cut short by a ``Control`` (no model, an `MF3004` or `MF3005` error).
@_spi(Preview)
public final class StreamingSession {
    public let merfolk: Merfolk
    private let parser: ((String) -> ParseResult)?

    private var lastSource: String?
    private var lastFinal = true
    private var heldDirection: FlowDirection?

    /// True when `lastSource` was parsed, or answered without parsing from a text that was, and that
    /// parse was not held (`isHeld`) and drew nothing past `current`'s text: then text appended without
    /// a separator gets ``StreamStep/unchanged`` without parsing.
    private var settled = false

    /// The last request returned, or nil before the first.
    public private(set) var current: StreamRequest?

    /// Turns off the no-parse answer for appended text without separators. For tests.
    var fastPath = true

    /// An index was out of range: a bug. Kotlin throws there and `update` reports MF9001. The step
    /// stops where it is set, as Kotlin's throw does, so nothing after it (`current` above all) changes.
    private var fault = false

    public init(merfolk: Merfolk = Merfolk(), parse: ((String) -> ParseResult)? = nil) {
        self.merfolk = merfolk
        self.parser = parse
    }

    /// The step for `source`. Never traps.
    public func update(_ source: String, isComplete: Bool) -> StreamStep {
        fault = false
        let step = step(source, isComplete)
        if fault {
            fault = false
            return failed(source, isComplete, Merfolk.internalErrorDiagnostic("index out of range"))
        }
        return step
    }

    /// Forgets everything, as a new session.
    public func reset() {
        lastSource = nil
        lastFinal = true
        heldDirection = nil
        current = nil
        settled = false
    }

    private func step(_ input: String, _ isComplete: Bool) -> StreamStep {
        // The length the general step would parse: a trailing CR is left out of it (below).
        let limit = merfolk.limits.maxSourceLength
        let visibleLimit = input.utf8.last == Self.cr8 && limit < Int.max ? limit + 1 : limit
        if !isComplete && ParseContext.longer(input, than: visibleLimit) { return overLimit(input) }
        let previous = lastSource
        if let previous, Self.same(input, previous), isComplete == lastFinal, current != nil { return .unchanged }
        let newStream = lastFinal
        lastSource = input
        lastFinal = isComplete
        if newStream { heldDirection = nil }

        if !isComplete, !newStream, fastPath, settled, let previous, input.utf8.count > previous.utf8.count,
           previous.utf8.last != Self.cr8, Self.bytesStart(input, previous), !Self.mayComplete(input, previous.utf8.count) {
            return .unchanged
        }
        settled = false

        if isComplete {
            let full = parse(input)
            heldDirection = nil
            return emit(StreamRequest(input, [], true, full, full.model, full.diagnostics, [], false))
        }

        // The text will be parsed: from here on, UTF-16 units, as in Kotlin.
        let source = Array(input.utf16)
        // A trailing CR may be the first half of a CRLF: it is not a boundary until the next unit
        // arrives, so "A\r" and then "A\r\n" do not render the same statement twice.
        let visible = source.last == Self.cr ? source.checkedSlice(0, source.count - 1, fault: &fault) : source
        if fault { return .unchanged }
        let full = parse(utf16String(visible))
        let cut = Self.cutEnd(full.statements)
        // Whether text appended without a separator may be answered without parsing, once the
        // request for this text is what `current` shows (or more, for a swallowed boundary).
        let settles = source.last != Self.cr && !Self.isHeld(full, visible, cut)
        let text = cut == source.count ? source : source.checkedSlice(0, cut, fault: &fault)
        if fault { return .unchanged }
        if let cur = current, !newStream, !cur.isComplete {
            if text == cur.units {
                settled = settles
                return .unchanged
            }
            // A boundary was swallowed (or the source outgrew a limit): hold rather than draw less.
            if text.count < cur.units.count && source.starts(with: cur.units) {
                settled = settles
                return .unchanged
            }
        }
        if cut == 0 { return emit(Self.empty) }

        let parsed = cut == visible.count ? full : parse(utf16String(text))
        guard let model = parsed.model else { return .unchanged }
        settled = settles
        var shown = model
        var held = false
        if let direction = model.direction {
            if let d = heldDirection {
                if d != direction {
                    shown = Families.withDirection(model, d)
                    held = true
                }
            } else {
                heldDirection = direction
            }
        }
        return emit(StreamRequest(cut == source.count ? input : utf16String(text), text, false, parsed, shown, [], parsed.diagnostics, held))
    }

    /// The request for a streaming text with no complete statement: nothing to draw yet.
    private static let empty = StreamRequest("", [], false, ParseResult(model: nil, diagnostics: [], statements: []), nil, [], [], false)

    /// The step for a streaming `text` past the source length limit: what the general step gives (its
    /// parse has no statements, so its cut is empty), but with no parse, and reading no more of `text`
    /// than the last request's. The text is neither copied nor kept: an oversized stream would
    /// otherwise cost its whole length at every update.
    private func overLimit(_ text: String) -> StreamStep {
        let newStream = lastFinal
        lastSource = nil
        lastFinal = false
        settled = false
        if newStream { heldDirection = nil }
        if let cur = current, !newStream, !cur.isComplete, Self.bytesStart(text, cur.source) { return .unchanged }
        return emit(Self.empty)
    }

    private func parse(_ source: String) -> ParseResult {
        if let parser { return parser(source) }
        return merfolk.parse(source)
    }

    private func emit(_ request: StreamRequest) -> StreamStep {
        // A faulted step keeps `current`: `update` reports the fault instead.
        if fault { return .unchanged }
        current = request
        return .render(request)
    }

    private func failed(_ source: String, _ isComplete: Bool, _ d: Diagnostic) -> StreamStep {
        if !isComplete { return .unchanged }
        return emit(StreamRequest(source, [], true, ParseResult(model: nil, diagnostics: [d], statements: []), nil, [d], [], false))
    }

    private static let cr: UInt16 = 0x0D
    private static let cr8: UInt8 = 0x0D

    /// Whether `a` and `b` are the same code units: their UTF-8 bytes are the same.
    private static func same(_ a: String, _ b: String) -> Bool {
        a.utf8.count == b.utf8.count && bytesStart(a, b)
    }

    /// Whether `text` starts with `prefix`, in code units: in UTF-8 bytes, compared in place.
    private static func bytesStart(_ text: String, _ prefix: String) -> Bool {
        let n = prefix.utf8.count
        if text.utf8.count < n { return false }
        let fast = text.utf8.withContiguousStorageIfAvailable { t in
            prefix.utf8.withContiguousStorageIfAvailable { p in
                n == 0 || memcmpEqual(t, p, n)
            }
        }
        if let fast, let answer = fast { return answer }
        return text.utf8.starts(with: prefix.utf8)
    }

    /// Whether the first `n` bytes of `a` and `b` (both at least `n` long) are equal.
    private static func memcmpEqual(_ a: UnsafeBufferPointer<UInt8>, _ b: UnsafeBufferPointer<UInt8>, _ n: Int) -> Bool {
        var k = 0
        while k < n {
            if a[k] != b[k] { return false }
            k += 1
        }
        return true
    }

    /// The original offset where the streaming cut ends: after the last statement before the first incomplete one.
    static func cutEnd(_ statements: [StatementSpan]) -> Int {
        var end = 0
        for s in statements {
            if !s.complete { break }
            end = s.range.end
        }
        return end
    }

    /// True if `text` has a separator at or after `from`: a statement separator
    /// (`CharClasses.isStatementSeparator`: a line break, `;`, or a `}`, which closes a class body,
    /// a composite state or an entity's attributes); a `{` (the block it opens is complete once the
    /// next token arrives); a `#` (it ends a sequence diagram's line text); or a character that is
    /// not a word character right after `end` (an `end` statement, in flowcharts, sequence diagrams
    /// and block diagrams, needs no separator: it is complete once the character after it is in the
    /// source).
    ///
    /// Read in `text`'s UTF-8 bytes from byte `from`: every character it looks for is ASCII but
    /// `\u{2028}` and `\u{2029}` (the bytes E2 80 A8 and E2 80 A9), the first byte of any other
    /// character is not a word character, as its first UTF-16 unit is not, and the bytes after it
    /// follow no `end`.
    static func mayComplete(_ text: String, _ from: Int) -> Bool {
        if let answer = text.utf8.withContiguousStorageIfAvailable({ mayComplete($0, from) }) { return answer }
        return Array(text.utf8).withUnsafeBufferPointer { mayComplete($0, from) }
    }

    private static func mayComplete(_ bytes: UnsafeBufferPointer<UInt8>, _ from: Int) -> Bool {
        var i = max(from, 0)
        while i < bytes.count {
            let c = bytes[i]
            if c == 0x0A || c == 0x0D || c == 0x3B || c == 0x7D || c == 0x7B || c == 0x23 { return true }
            if c == 0xE2 && i + 2 < bytes.count && bytes[i + 1] == 0x80 && (bytes[i + 2] == 0xA8 || bytes[i + 2] == 0xA9) { return true }
            if i >= 3 && !CharClasses.isWord(UInt16(c)) && bytes[i - 3] == 0x65 && bytes[i - 2] == 0x6E && bytes[i - 1] == 0x64 { return true }
            i += 1
        }
        return false
    }

    /// True when text appended to `text` without a separator (`mayComplete`) may still complete a
    /// statement, so the session parses again. `parse` is `text`'s parse, cut at `cut`. Held: the
    /// parse says so (`ParseResult.held`: a held word, a statement that waits for the next token, a
    /// blank last line); no statement is complete yet, or `text` has no separator after the
    /// header's start (a header waits for its next token: `graph TD A`, `pie showData t`,
    /// `gitGraph: commit`); or the parse has no model or an error (a limit, a family not detected
    /// yet, a parse a ``Control`` stopped).
    static func isHeld(_ parse: ParseResult, _ text: [UInt16], _ cut: Int) -> Bool {
        if parse.held || cut == 0 || parse.model == nil || parse.hasErrors { return true }
        guard let first = parse.statements.first else { return true }
        var i = text.count - 1
        while i >= first.range.start {
            if CharClasses.isStatementSeparator(text[i]) { return false }
            i -= 1
        }
        return true
    }
}
