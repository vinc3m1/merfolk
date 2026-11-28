// The streaming session: preview tier. Port changes line by line to StreamingSession.kt.
//
// Native architecture doc, section 7. Chat apps get Mermaid text a few tokens at a time; the view
// redraws as statements complete. The session decides what to draw for each new text; the view runs
// the render (one in flight, newest request wins).
//
// Swift notes: Kotlin compares, measures and cuts strings by UTF-16 code units. So does this file, on
// `[UInt16]` copies of the text: Swift's `String ==` treats canonically equivalent text as equal and
// `count` counts characters. The cut is always at a statement end, which the parser only puts after an
// ASCII separator or at the end of the text, so the cut text never splits a code point.

/// What ``StreamingSession/update(_:isFinal:)`` says to do.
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
    /// The text to draw: the whole source when `isFinal`, otherwise the source up to the end of the last
    /// statement before the first incomplete one (the streaming cut). Empty when no statement is
    /// complete yet.
    public let source: String
    public let isFinal: Bool
    /// The lenient parse of `source`. For an empty cut it is empty: no model, no diagnostics, no
    /// statements.
    public let parse: ParseResult
    /// What to draw: the parse's model, with the held direction while streaming. Nil, or a flowchart
    /// with no nodes, means there is nothing to draw yet (the view shows its placeholder), unless
    /// `isFinal` and `diagnostics` has errors (the view shows the error).
    public let model: DiagramModel?
    /// What the view may show: every diagnostic of the parse when `isFinal`, none while streaming.
    public let diagnostics: [Diagnostic]
    /// The parse's diagnostics while streaming (errors and warnings in the complete statements, held
    /// back until the final update); empty when `isFinal`.
    public let heldBack: [Diagnostic]
    /// True when `model`'s direction is the one this stream started with, not the source's (a direction
    /// flip while streaming holds until the final update).
    public let directionHeld: Bool

    /// `source` as UTF-16 code units, for the session's comparisons.
    let units: [UInt16]

    init(
        _ source: [UInt16], _ isFinal: Bool, _ parse: ParseResult, _ model: DiagramModel?, _ diagnostics: [Diagnostic],
        _ heldBack: [Diagnostic], _ directionHeld: Bool
    ) {
        self.source = utf16String(source)
        self.units = source
        self.isFinal = isFinal
        self.parse = parse
        self.model = model
        self.diagnostics = diagnostics
        self.heldBack = heldBack
        self.directionHeld = directionHeld
    }

    public var description: String {
        "StreamRequest(\(units.count) chars, isFinal=\(isFinal), \(parse.statements.count) statements, "
            + "heldBack=\(heldBack.count), directionHeld=\(directionHeld))"
    }
}

/// Turns successive texts of one diagram into render requests (native architecture doc, section 7).
/// Views own one each. Not thread-safe: call it from one thread (views use the main thread; it parses,
/// which is linear in the source and only happens when a statement may have completed).
///
/// Rules:
/// - **Streaming cut.** While `isFinal` is false, only the text up to the end of the last statement
///   before the first incomplete one is drawn (`StatementSpan.complete`). The incomplete tail is dropped,
///   not guessed at, and so are its diagnostics.
/// - **Nothing changed.** If the cut text equals the last request's, the step is ``StreamStep/unchanged``.
///   Text appended with no `\n`, `\r`, `;` or `}`, and no character that could end an `end`, cannot
///   complete a statement in any family, so it is answered without parsing.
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
///   so its error shows only with the final update.
/// - A stream ends at an update with `isFinal` true; the next update starts a new one.
///
/// `parse`, when given, parses in place of `merfolk`'s lenient parse: views pass one that caches parses
/// by source and charges their render's ``Control``. It must return what `merfolk.parse(source)` would,
/// or a result cut short by a ``Control`` (no model, an `MF3004` or `MF3005` error).
@_spi(Preview)
public final class StreamingSession {
    public let merfolk: Merfolk
    private let parser: ((String) -> ParseResult)?

    private var lastSource: [UInt16]?
    private var lastFinal = true
    private var heldDirection: FlowDirection?

    /// The last request returned, or nil before the first.
    public private(set) var current: StreamRequest?

    /// Turns off the no-parse answer for appended text without separators. For tests.
    var fastPath = true

    /// An index was out of range: a bug. Kotlin throws there and `update` reports MF9001.
    private var fault = false

    public init(merfolk: Merfolk = Merfolk(), parse: ((String) -> ParseResult)? = nil) {
        self.merfolk = merfolk
        self.parser = parse
    }

    /// The step for `source`. Never traps.
    public func update(_ source: String, isFinal: Bool) -> StreamStep {
        fault = false
        let units = Array(source.utf16)
        let step = step(units, isFinal)
        if fault { return failed(units, isFinal, Merfolk.internalErrorDiagnostic("index out of range")) }
        return step
    }

    /// Forgets everything, as a new session.
    public func reset() {
        lastSource = nil
        lastFinal = true
        heldDirection = nil
        current = nil
    }

    private func step(_ source: [UInt16], _ isFinal: Bool) -> StreamStep {
        let previous = lastSource
        if let previous, source == previous, isFinal == lastFinal, current != nil { return .unchanged }
        let newStream = lastFinal
        lastSource = source
        lastFinal = isFinal
        if newStream { heldDirection = nil }

        if !isFinal, !newStream, fastPath, let previous, source.count > previous.count,
           previous.last != Self.cr, source.starts(with: previous), !Self.mayComplete(source, previous.count) {
            return .unchanged
        }

        if isFinal {
            let full = parse(utf16String(source))
            heldDirection = nil
            return emit(StreamRequest(source, true, full, full.model, full.diagnostics, [], false))
        }

        // A trailing CR may be the first half of a CRLF: it is not a boundary until the next unit
        // arrives, so "A\r" and then "A\r\n" do not render the same statement twice.
        let visible = source.last == Self.cr ? source.checkedSlice(0, source.count - 1, fault: &fault) : source
        let full = parse(utf16String(visible))
        let cut = Self.cutEnd(full.statements)
        let text = cut == source.count ? source : source.checkedSlice(0, cut, fault: &fault)
        if let cur = current, !newStream, !cur.isFinal {
            if text == cur.units { return .unchanged }
            // A boundary was swallowed (or the source outgrew a limit): hold rather than draw less.
            if text.count < cur.units.count && source.starts(with: cur.units) { return .unchanged }
        }
        if cut == 0 {
            return emit(StreamRequest([], false, ParseResult(model: nil, diagnostics: [], statements: []), nil, [], [], false))
        }

        let parsed = cut == visible.count ? full : parse(utf16String(text))
        guard let model = parsed.model else { return .unchanged }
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
        return emit(StreamRequest(text, false, parsed, shown, [], parsed.diagnostics, held))
    }

    private func parse(_ source: String) -> ParseResult {
        if let parser { return parser(source) }
        return merfolk.parse(source)
    }

    private func emit(_ request: StreamRequest) -> StreamStep {
        current = request
        return .render(request)
    }

    private func failed(_ source: [UInt16], _ isFinal: Bool, _ d: Diagnostic) -> StreamStep {
        if !isFinal { return .unchanged }
        return emit(StreamRequest(source, true, ParseResult(model: nil, diagnostics: [d], statements: []), nil, [d], [], false))
    }

    private static let cr: UInt16 = 0x0D

    /// The original offset where the streaming cut ends: after the last statement before the first incomplete one.
    static func cutEnd(_ statements: [StatementSpan]) -> Int {
        var end = 0
        for s in statements {
            if !s.complete { break }
            end = s.range.end
        }
        return end
    }

    /// True if a statement may have completed at or after `from`: `source` has a `\n`, `\r`, `;` or
    /// `}` there (a `}` closes a class body, a composite state or an entity's attributes), or a
    /// character that is not a word character right after `end` (an `end` statement, in flowcharts
    /// and sequence diagrams, needs no separator: it is complete once the character after it is in
    /// the source).
    static func mayComplete(_ source: [UInt16], _ from: Int) -> Bool {
        for i in stride(from: max(from, 0), to: source.count, by: 1) {
            let c = source[i]
            if c == 0x0A || c == 0x0D || c == 0x3B || c == 0x7D { return true }
            if i >= 3 && !CharClasses.isWord(c) && source[i - 3] == ch("e") && source[i - 2] == ch("n") && source[i - 1] == ch("d") {
                return true
            }
        }
        return false
    }
}
