// The class diagram parser: internal. Port changes line by line to ClassParser.kt.
//
// A hand-written port of the grammar in Mermaid 12.2.0's diagrams/class/parser/classDiagram.jison
// and of its database, diagrams/class/classDb.ts (MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist;
// see THIRD_PARTY_NOTICES.md). The grammar is LALR(1); this parser reads the same language with one
// token of look-ahead and calls the database in the same order jison's reductions do. Namespaces
// nest through an explicit stack of frames, never recursion.
//
// What jison's grammar comes to, since the lexer always gives `EOF` before the end:
//   classDiagram NEWLINE items EOF, items = item (NEWLINE item)* NEWLINE?
//   a namespace body = `{` NEWLINE? nsItems `}`, nsItems the same with class, note and namespace items only.
// Mermaid's DOMPurify (sanitizeText) is not ported (parser choice 3 of the flowchart, kept here).
// Kotlin's exceptions are typed throws here: `stop` ends the parse, `fail` a statement.
// Class, note, namespace and style ids are compared by UTF-16 code units (`[UInt16]` keys), as Kotlin and
// JavaScript compare strings, never by Swift's `String ==`, which treats canonically equivalent ids as equal.

enum ClassParseError: Error {
    /// Ends the parse: a strict-mode error, a limit or a stopped `Control`.
    case stop
    /// A statement is bad: in lenient mode it is skipped from `at` (the token where the problem is).
    case fail(Int)
}

final class ClassParser {
    /// Classes searched between two checks when a `classDef` id looks for the classes that have it.
    private static let checkClasses = 64

    /// `MF1301`: an annotation statement names a class not declared before it (Mermaid's database throws).
    static let classNotDeclared = DiagnosticCode.family("MF1301")

    /// `MF1302`: a member Mermaid takes for a method has no method shape (Mermaid's ClassMember throws).
    static let invalidMethod = DiagnosticCode.family("MF1302")

    private let ctx: ParseContext
    private let enc: ClassEntityText
    private let text: [UInt16]
    private let lexer: ClassLexer

    /// The encoded text's end (its last `\n`, which Mermaid appends).
    private let textEnd: Int
    private var la: ClassToken?
    private var lastEnd = 0
    private let strict: Bool
    private let limits: Limits

    // ---- The database (ClassDB's fields) ----

    private final class ClassEntry {
        let id: String
        let type: String
        let range: SourceRange
        var label: String
        var labelSet = false
        /// `cssClasses`: built up with `addCssClass`.
        private(set) var cssClasses = "default"
        var members: [ClassMemberModel] = []
        var methods: [ClassMemberModel] = []
        var annotations: [String] = []
        var styles: [String] = []
        var parent: String?
        var link: String?
        var linkTarget: String?
        var haveCallback = false
        var tooltip: String?
        var callback: String?
        var callbackArgs: [String] = []

        init(_ id: String, _ type: String, _ range: SourceRange) {
            self.id = id
            self.type = type
            self.range = range
            label = id
        }

        /// `cssClasses += ' ' + name`, appended in place: `a = a + b` would copy what is there already.
        func addCssClass(_ name: String) {
            cssClasses.append(" ")
            cssClasses.append(name)
        }
    }

    /// An ordered set of ids.
    private struct IdSet {
        var list: [String] = []
        private var seen = Set<[UInt16]>() // lookup only, never iterated

        mutating func add(_ id: String) {
            if seen.insert(Array(id.utf16)).inserted { list.append(id) }
        }
    }

    private final class NamespaceEntry {
        let id: String
        var label: String
        var parent: String?
        var explicit: Bool
        let range: SourceRange
        var classes = IdSet()
        var notes = IdSet()
        var children = IdSet()

        init(_ id: String, _ label: String, _ parent: String?, _ explicit: Bool, _ range: SourceRange) {
            self.id = id
            self.label = label
            self.parent = parent
            self.explicit = explicit
            self.range = range
        }
    }

    private final class NoteEntry {
        let id: String
        let forClass: String?
        let text: String
        let range: SourceRange
        var parent: String?

        init(_ id: String, _ forClass: String?, _ text: String, _ range: SourceRange) {
            self.id = id
            self.forClass = forClass
            self.text = text
            self.range = range
        }
    }

    private final class StyleClass {
        let id: String
        var styles: [String] = []
        var textStyles: [String] = []

        init(_ id: String) { self.id = id }
    }

    private var classes: [ClassEntry] = []
    private var classIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var relations: [ClassRelationModel] = []
    private var relationCount: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var notes: [NoteEntry] = []
    private var noteIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var namespaces: [NamespaceEntry] = []
    private var namespaceIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var interfaces: [ClassInterfaceModel] = []
    private var styleClasses: [StyleClass] = []
    private var styleClassIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var memberCount = 0
    private var direction = FlowDirection.tb
    private var accTitle: String?
    private var accDescr: String?
    private var config = ClassConfig.defaultConfig
    private var title: String?

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        enc = ClassEntityText(ctx.text)
        text = enc.text
        lexer = ClassLexer(enc.text)
        textEnd = max(0, enc.text.count - 1)
        strict = ctx.mode == .strict
        limits = ctx.limits
    }

    // ---- Offsets: the encoded text's, mapped back to the cleaned text for ranges ----

    private func range(_ s: Int, _ e: Int) -> SourceRange { ctx.range(enc.start(s), enc.end(s, e)) }

    private func problem(_ code: DiagnosticCode, _ message: String, _ s: Int, _ e: Int) {
        ctx.problem(code, message, enc.start(s), enc.end(s, e))
    }

    private func warning(_ code: DiagnosticCode, _ message: String, _ s: Int, _ e: Int) {
        ctx.warning(code, message, enc.start(s), enc.end(s, e))
    }

    private func fatal(_ code: DiagnosticCode, _ message: String, _ s: Int, _ e: Int, _ reject: Bool) {
        ctx.fatal(code, message, enc.start(s), enc.end(s, e), reject)
    }

    private func statement(_ s: Int, _ e: Int, _ kind: StatementKind, _ complete: Bool) {
        ctx.addStatement(enc.start(s), enc.end(s, e), kind, complete)
    }

    private func overLimit(_ count: Int, _ limit: Int, _ code: DiagnosticCode, _ noun: String, _ s: Int, _ e: Int) -> Bool {
        ctx.overLimit(count, limit, code, noun, enc.start(s), enc.end(s, e))
    }

    private func quote(_ s: String) -> String { ctx.quote(Array(s.utf16)) }

    // ---- Tokens ----

    private func peek() -> ClassToken {
        if let t = la { return t }
        let n = lexer.next()
        lexed += 1
        la = n
        return n
    }

    // Tokens lexed, and how many of them the work budget has been charged for.
    private var lexed = 0
    private var charged = 0

    /// One unit per token lexed since the last charge, plus one for the loop step, and the text read
    /// (`ParseContext.step`); stops when the budget says so.
    private func chargeStep() throws(ClassParseError) {
        if !ctx.step(enc.start(lexer.pos), lexed - charged + 1) { throw .stop }
        charged = lexed
    }

    private func take() throws(ClassParseError) -> ClassToken {
        let t = peek()
        // A token read at the end of the input inside a string, a callback or a description: jison's
        // end follows it, never the `EOF` an accepted source needs. Lenient mode keeps what it holds.
        if strict && !headerless && t.atEnd && t.type != .eof && t.type != .end { try unexpected(t, "the rest of the statement") }
        la = nil
        if t.end > t.start { lastEnd = t.end }
        return t
    }

    private func units(_ t: ClassToken) -> [UInt16] {
        t.start >= 0 && t.start <= t.end && t.end <= text.count ? Array(text[t.start..<t.end]) : []
    }

    /// A token's text with Mermaid's entity placeholders turned back (`ClassEntityText.decode`).
    private func str(_ t: ClassToken) -> String { utf16String(ClassEntityText.decode(units(t))) }

    /// A token's text as Mermaid's database sees it, placeholders and all.
    private func raw(_ t: ClassToken) -> [UInt16] { units(t) }

    private func isAlphaNum(_ t: ClassTok) -> Bool { t == .unicodeText || t == .num || t == .alpha || t == .minus }

    private func isRelationType(_ t: ClassTok) -> Bool {
        t == .aggregation || t == .extension_ || t == .composition || t == .dependency || t == .lollipop
    }

    private func isLineType(_ t: ClassTok) -> Bool { t == .line || t == .dottedLine }

    private func relationType(_ t: ClassTok) -> ClassRelationType {
        switch t {
        case .aggregation: .aggregation
        case .extension_: .extension_
        case .composition: .composition
        case .dependency: .dependency
        case .lollipop: .lollipop
        default: .none
        }
    }

    // ---- Problems ----

    /// The diagnostic for `t` where the grammar does not allow it: its code, message and range.
    private struct Problem {
        let code: DiagnosticCode
        let message: String
        let start: Int
        let end: Int
    }

    private func describe(_ t: ClassToken, _ expected: String) -> Problem {
        if t.type == .unrecognized {
            var end = t.start + 1
            if end < text.count && UTF16.isLeadSurrogate(text[t.start]) && UTF16.isTrailSurrogate(text[end]) { end += 1 }
            return Problem(code: .unrecognizedText, message: "Unrecognized text '\(utf16String(text[t.start..<end]))'", start: t.start, end: end)
        }
        if t.type == .eofInStruct || (t.atEnd && t.type != .eof && t.type != .end) {
            let from = t.type == .eofInStruct ? bodyStart(t) : max(lexer.openedAt, 0)
            return Problem(code: .unterminated, message: unterminatedMessage(t), start: min(from, textEnd), end: textEnd)
        }
        if t.type == .eof || t.type == .end {
            let at = min(t.start, textEnd)
            return Problem(code: .unexpectedToken, message: "Unexpected end of input; expected \(expected)", start: at, end: at)
        }
        return Problem(code: .unexpectedToken, message: "Unexpected '\(quote(str(t)))'; expected \(expected)", start: t.start, end: t.end)
    }

    /// Reports `t` where the grammar does not allow it, then fails the statement.
    private func unexpected(_ t: ClassToken, _ expected: String) throws(ClassParseError) -> Never {
        let p = describe(t, expected)
        problem(p.code, p.message, p.start, p.end)
        if ctx.stopped { throw .stop }
        throw .fail(t.start)
    }

    private var bodyOpenedAt = -1

    private func bodyStart(_ t: ClassToken) -> Int { bodyOpenedAt >= 0 ? bodyOpenedAt : t.start }

    private func unterminatedMessage(_ t: ClassToken) -> String {
        if t.type == .eofInStruct && t.inside == ClassLexer.classBody { return "A class body is not closed with '}' before the end of the input" }
        if t.type == .eofInStruct { return "A namespace is not closed with '}' before the end of the input" }
        if t.inside == ClassLexer.string { return "A string (\") is not closed before the end of the input" }
        if t.inside == ClassLexer.generic { return "A generic type (~) is not closed before the end of the input" }
        if t.inside == ClassLexer.bqstring { return "A backquoted name (`) is not closed before the end of the input" }
        if t.inside == ClassLexer.callbackName || t.inside == ClassLexer.callbackArgs { return "A click callback is not closed with ')'" }
        if t.inside == ClassLexer.accDescrMultiline { return "An accessibility description is not closed with '}'" }
        return "The input ended inside a statement"
    }

    /// A problem Mermaid's database throws on: the statement fails.
    private func dbProblem(_ code: DiagnosticCode, _ message: String, _ start: Int, _ end: Int) throws(ClassParseError) -> Never {
        problem(code, message, start, end)
        if ctx.stopped { throw .stop }
        throw .fail(start)
    }

    @discardableResult
    private func expect(_ type: ClassTok, _ expected: String) throws(ClassParseError) -> ClassToken {
        let t = peek()
        if t.type != type { try unexpected(t, expected) }
        return try take()
    }

    // ---- The parse ----

    /// Where a block is between its statements.
    private enum Phase {
        /// A namespace body has just opened: a line break may come first, then an item must.
        case opening

        /// An item must come.
        case expectItem

        /// After an item: a line break, or the block's end. The statement span, if one is open, ends here.
        case afterItem

        /// After a line break: an item, or the block's end.
        case afterSeparator
    }

    /// A block being read: the top level (`namespace` nil), or a namespace body, which owns its
    /// qualified id (the prefix of the namespaces nested in it, so the frames are ClassDB's namespace
    /// stack), the lexer's conditions it opened in, and the classes and notes it gives.
    private final class Frame {
        let namespace: String?
        let start: Int
        let conditions: [Int]
        var phase: Phase
        var classNames: [String] = []
        var noteIds: [String] = []

        init(_ namespace: String?, _ start: Int, _ conditions: [Int], _ phase: Phase) {
            self.namespace = namespace
            self.start = start
            self.conditions = conditions
            self.phase = phase
        }
    }

    /// The top level's condition stack, for recovery outside any namespace.
    private let topConditions = [ClassLexer.initial]

    /// The source has no `classDiagram` header (it starts with `classDiagramX`, a class name).
    private var headerless = false

    private var pendingStart = -1
    private var pendingKind = StatementKind.skipped

    /// Starts a statement span at `start`; `closePending` ends it.
    private func openPending(_ start: Int, _ kind: StatementKind) {
        pendingStart = start
        pendingKind = kind
    }

    /// Whether NEWLINE token `t` holds a line break of the source, not only the `\n` Mermaid appends:
    /// a statement is complete only when the source holds its separator.
    private func realNewline(_ t: ClassToken) -> Bool {
        var i = t.start
        while i < t.end && i < textEnd {
            if text[i] == ch("\n") { return true }
            i += 1
        }
        return false
    }

    /// Ends the open span with the token that follows it: a NEWLINE is its separator.
    private func closePending(_ next: ClassToken) {
        if pendingStart < 0 { return }
        let end: Int
        let complete: Bool
        switch next.type {
        case .newline:
            end = next.end
            complete = realNewline(next)
        case .structStop:
            end = lastEnd
            complete = true
        default:
            end = lastEnd
            complete = false
        }
        statement(pendingStart, max(end, pendingStart), pendingKind, complete)
        pendingStart = -1
    }

    func parse() -> ParseResult {
        let section = ClassConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        if let reader {
            config = section.config(reader)
            title = reader.title
        }
        do {
            try run()
        } catch {
            // Stopped: the diagnostics say why.
        }
        return ctx.result(.classDiagram(model()))
    }

    private func run() throws(ClassParseError) {
        let header = peek()
        headerless = header.type != .classDiagram
        if headerless {
            // jison's other start, `start: statements`: the statements with no header, then the end
            // itself, with no `EOF` token before it. The lexer gives `EOF` at the end of every
            // source but one that ends inside an accessibility description or a value, or right
            // after `call`, so Mermaid accepts `classDiagramX` (a class name) only there.
            if !strict { warning(.unexpectedToken, "A class diagram starts with 'classDiagram' and a line break", header.start, header.end) }
        } else {
            _ = try take()
            openPending(header.start, .header)
            let sep = peek()
            if sep.type != .newline {
                do {
                    try unexpected(sep, "a line break after 'classDiagram'")
                } catch {
                    guard case .fail(let at) = error else { throw error }
                    closePending(sep)
                    try recover(topConditions, at)
                }
            } else {
                closePending(sep)
                _ = try take()
            }
        }
        // After a bad header line (its span still open), a line break is due.
        var frames: [Frame] = [Frame(nil, 0, topConditions, pendingStart >= 0 ? .afterItem : .expectItem)]
        while true {
            try chargeStep()
            let frame = frames[frames.count - 1]
            let t = peek()
            let top = frame.namespace == nil
            // Without a header the statements end at the end itself; jison's `EOF` token is an error there.
            let ends: Bool
            if !top {
                ends = t.type == .structStop
            } else if headerless && strict {
                ends = t.type == .end
            } else {
                ends = t.type == .eof || t.type == .end
            }
            // The end of the input inside a namespace: in lenient mode the namespace closes there.
            let cutOff = !top && (t.type == .eof || t.type == .end || t.type == .eofInStruct)
            if frame.phase == .afterItem {
                closePending(t)
                if t.type == .newline {
                    _ = try take()
                    frame.phase = .afterSeparator
                    continue
                }
                if ends {
                    if top { return }
                    try closeNamespace(&frames)
                    continue
                }
                if cutOff {
                    try unclosedNamespace(&frames, t)
                    continue
                }
                do {
                    try unexpected(t, top ? "a line break" : "a line break or '}'")
                } catch {
                    guard case .fail(let at) = error else { throw error }
                    try recover(frame.conditions, at)
                    continue
                }
            }
            if frame.phase == .afterSeparator && ends {
                if top { return }
                try closeNamespace(&frames)
                continue
            }
            if frame.phase == .opening && t.type == .newline {
                // `namespace X {` and a line break: part of the opening.
                frame.phase = .expectItem
                _ = try take()
                continue
            }
            if cutOff {
                try unclosedNamespace(&frames, t)
                continue
            }
            if !top && t.type == .structStop {
                // `namespace X {}`: Mermaid's grammar wants something in it. Lenient mode closes it.
                problem(.unexpectedToken, "Unexpected '}'; expected a class, a note or a namespace", t.start, t.end)
                if ctx.stopped { throw .stop }
                try closeNamespace(&frames)
                continue
            }
            do {
                try item(&frames, frame)
            } catch {
                guard case .fail(let at) = error else { throw error }
                try recover(frame.conditions, at)
            }
        }
    }

    /// Lenient recovery after a bad statement: skip to the end of the line the problem is on, in the
    /// statement's own start condition, as a skipped statement; then a line break is due.
    private func recover(_ conditions: [Int], _ at: Int) throws(ClassParseError) {
        if ctx.stopped { throw .stop }
        let start = pendingStart >= 0 ? pendingStart : at
        pendingStart = -1
        var end = MermaidLexing.lineEnd(text, min(at, text.count))
        if end < at { end = at }
        la = nil
        lexer.resetTo(conditions, end)
        lastEnd = end
        openPending(start, .skipped)
        bodyOpenedAt = -1
    }

    /// Reads one statement of `frame`.
    private func item(_ frames: inout [Frame], _ frame: Frame) throws(ClassParseError) {
        let t = peek()
        let top = frame.namespace == nil
        frame.phase = .afterItem
        if !top && t.type != .class_ && t.type != .note && t.type != .noteFor && t.type != .namespace {
            openPending(t.start, .skipped)
            try unexpected(t, "a class, a note or a namespace")
        }
        switch t.type {
        case .namespace:
            openPending(t.start, .subgraph)
            try openNamespace(&frames, frame)
        case .class_:
            openPending(t.start, .declaration)
            let name = try classStatement()
            frame.classNames.append(name)
        case .note, .noteFor:
            openPending(t.start, .note)
            frame.noteIds.append(try noteStatement())
        case .annotationStart:
            openPending(t.start, .declaration)
            _ = try take()
            let a = peek()
            if !isAlphaNum(a.type) { try unexpected(a, "an annotation name") }
            _ = try take()
            try expect(.annotationEnd, "'>>'")
            let name = try className()
            try addAnnotation(name.text, str(a), name.start, name.end)
        case .callback, .link, .click:
            openPending(t.start, .click)
            try clickStatement()
        case .style:
            openPending(t.start, .style)
            _ = try take()
            let id = try expect(.alpha, "a class id after 'style'")
            setCssStyle(str(id), try styles())
        case .cssClass:
            openPending(t.start, .style)
            _ = try take()
            let ids = try expect(.str, "a quoted list of class ids after 'cssClass'")
            let name = try expect(.alpha, "a style class name")
            try setCssClass(str(ids), str(name))
        case .classDef:
            openPending(t.start, .style)
            _ = try take()
            var ids: [String] = []
            ids.append(str(try expect(.alpha, "a style class name after 'classDef'")))
            while peek().type == .comma {
                _ = try take()
                ids.append(str(try expect(.alpha, "a style class name after ','")))
            }
            try defineClass(ids, try styles())
        case .directionTB, .directionBT, .directionRL, .directionLR:
            openPending(t.start, .direction)
            _ = try take()
            switch t.type {
            case .directionBT: direction = .bt
            case .directionRL: direction = .rl
            case .directionLR: direction = .lr
            default: direction = .tb
            }
        case .accTitle:
            openPending(t.start, .accessibility)
            _ = try take()
            let v = try expect(.accTitleValue, "an accessibility title")
            accTitle = MermaidLexing.accTitle(MermaidLexing.jsTrim(str(v)))
        case .accDescr:
            openPending(t.start, .accessibility)
            _ = try take()
            let v = try expect(.accDescrValue, "an accessibility description")
            accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(str(v)))
        case .accDescrMultilineValue:
            openPending(t.start, .accessibility)
            _ = try take()
            accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(str(t)))
        case .member:
            // memberStatement: MEMBER, which does nothing.
            openPending(t.start, .declaration)
            _ = try take()
        default:
            if !isAlphaNum(t.type) && t.type != .bquoteStr {
                openPending(t.start, .skipped)
                try unexpected(t, "a statement")
            }
            openPending(t.start, .declaration)
            try classNameStatement()
        }
    }

    /// A class name and where it was: jison's `$$` for `className`.
    private struct Name {
        let text: String
        let start: Int
        let end: Int
    }

    /// `className`: alphanumeric tokens, optionally joined by `.`, or a backquoted name, then an
    /// optional generic (`~T~`), as one string (`A.B~T~`).
    private func className() throws(ClassParseError) -> Name {
        var sb = ""
        let start = peek().start
        while true {
            let t = peek()
            if isAlphaNum(t.type) {
                _ = try take()
                sb += str(t)
                let n = peek()
                if n.type == .dot {
                    _ = try take()
                    sb += "."
                    let m = peek()
                    if !isAlphaNum(m.type) && m.type != .bquoteStr { try unexpected(m, "a class name after '.'") }
                    continue
                }
                if n.type == .genericType {
                    _ = try take()
                    sb += "~" + str(n) + "~"
                    return Name(text: sb, start: start, end: lastEnd)
                }
                if isAlphaNum(n.type) || n.type == .bquoteStr { continue }
                return Name(text: sb, start: start, end: lastEnd)
            }
            if t.type == .bquoteStr {
                _ = try take()
                sb += str(t)
                let n = peek()
                if n.type == .genericType {
                    _ = try take()
                    sb += "~" + str(n) + "~"
                }
                return Name(text: sb, start: start, end: lastEnd)
            }
            try unexpected(t, "a class name")
        }
    }

    /// `namespaceName`: as `className` without the generic.
    private func namespaceName() throws(ClassParseError) -> Name {
        var sb = ""
        let start = peek().start
        while true {
            let t = peek()
            if isAlphaNum(t.type) {
                _ = try take()
                sb += str(t)
                let n = peek()
                if n.type == .dot {
                    _ = try take()
                    sb += "."
                    let m = peek()
                    if !isAlphaNum(m.type) && m.type != .bquoteStr { try unexpected(m, "a namespace name after '.'") }
                    continue
                }
                if isAlphaNum(n.type) || n.type == .bquoteStr { continue }
                return Name(text: sb, start: start, end: lastEnd)
            }
            if t.type == .bquoteStr {
                _ = try take()
                sb += str(t)
                return Name(text: sb, start: start, end: lastEnd)
            }
            try unexpected(t, "a namespace name")
        }
    }

    /// `classLabel`: `["text"]`.
    private func classLabel() throws(ClassParseError) -> String {
        try expect(.sqs, "'['")
        let s = try expect(.str, "a quoted label")
        try expect(.sqe, "']'")
        return str(s)
    }

    /// A statement that starts with a class name: a bare name, a member line or a relation.
    private func classNameStatement() throws(ClassParseError) {
        let first = try className()
        let t = peek()
        if t.type == .label {
            _ = try take()
            try addMember(first.text, cleanupLabel(raw(t)), first.start, first.end, t.start, t.end)
            return
        }
        if t.type != .str && !isRelationType(t.type) && !isLineType(t.type) {
            // memberStatement: className, which does nothing.
            return
        }
        // A relation: a `graph` statement.
        pendingKind = .graph
        var title1 = "none"
        if t.type == .str {
            _ = try take()
            title1 = str(t)
        }
        var type1 = ClassRelationType.none
        var type2 = ClassRelationType.none
        let r = peek()
        let dotted: Bool
        if isRelationType(r.type) {
            _ = try take()
            type1 = relationType(r.type)
            let l = peek()
            if !isLineType(l.type) { try unexpected(l, "'--' or '..'") }
            _ = try take()
            dotted = l.type == .dottedLine
        } else if isLineType(r.type) {
            _ = try take()
            dotted = r.type == .dottedLine
        } else {
            try unexpected(r, "a relation such as '<|--', '--' or '..>'")
        }
        if isRelationType(peek().type) { type2 = relationType(try take().type) }
        var title2 = "none"
        if peek().type == .str { title2 = str(try take()) }
        let second = try className()
        var label: String?
        if peek().type == .label { label = utf16String(cleanupLabel(Array(str(try take()).utf16))) }
        try addRelation(first, second, type1, type2, dotted, title1, title2, label)
    }

    /// `classStatement`; returns its class name as written (jison's `$$`).
    private func classStatement() throws(ClassParseError) -> String {
        _ = try take()
        let name = try className()
        var label: String?
        if peek().type == .sqs { label = try classLabel() }
        try addClass(name.text, name.start, name.end)
        if let label { setClassLabel(name.text, label) }
        let t = peek()
        switch t.type {
        case .styleSeparator:
            _ = try take()
            let css = peek()
            if !isAlphaNum(css.type) { try unexpected(css, "a style class name after ':::'") }
            _ = try take()
            if peek().type == .structStart {
                let members = try body(true)
                try setCssClass(name.text, str(css))
                try addMembers(name.text, members, name.start, name.end)
            } else {
                try setCssClass(name.text, str(css))
            }
        case .structStart:
            let members = try body(false)
            if !members.isEmpty { try addMembers(name.text, members, name.start, name.end) }
        case .annotationStart:
            _ = try take()
            let a = peek()
            if !isAlphaNum(a.type) { try unexpected(a, "an annotation name") }
            _ = try take()
            try expect(.annotationEnd, "'>>'")
            if peek().type == .structStart {
                let members = try body(false)
                try addAnnotation(name.text, str(a), name.start, name.end)
                if !members.isEmpty { try addMembers(name.text, members, name.start, name.end) }
            } else {
                try addAnnotation(name.text, str(a), name.start, name.end)
            }
        default:
            break
        }
        return name.text
    }

    /// A class body, `{` members `}`: the MEMBER tokens, each with its range. `needsMembers` is true
    /// where the grammar has no empty body (after `:::name`).
    private func body(_ needsMembers: Bool) throws(ClassParseError) -> [ClassToken] {
        let open = try take()
        bodyOpenedAt = open.start
        var members: [ClassToken] = []
        while peek().type == .member {
            try chargeStep()
            members.append(try take())
        }
        let t = peek()
        if t.type == .eofInStruct && !strict {
            // Lenient mode keeps what the unclosed body has.
            warning(.unterminated, unterminatedMessage(t), open.start, textEnd)
            _ = try take()
            bodyOpenedAt = -1
            return members
        }
        if needsMembers && members.isEmpty { try unexpected(t, "a member") }
        try expect(.structStop, "'}' or a member")
        bodyOpenedAt = -1
        return members
    }

    /// `noteStatement`; returns the note's id.
    private func noteStatement() throws(ClassParseError) -> String {
        let t = try take()
        var forClass: String?
        if t.type == .noteFor { forClass = try className().text }
        let s = try expect(.str, "a quoted note text")
        return try addNote(str(s), forClass, t.start, lastEnd)
    }

    /// `clickStatement`: `callback`, `link`, `click … call` or `click … href`.
    private func clickStatement() throws(ClassParseError) {
        let t = try take()
        let name = try className()
        switch t.type {
        case .callback:
            let fn = try expect(.str, "a quoted callback name")
            var tooltip: String?
            if peek().type == .str { tooltip = str(try take()) }
            try setClickEvent(name.text, str(fn), nil)
            if let tooltip { setTooltip(name.text, tooltip) }
        case .link:
            let url = try expect(.str, "a quoted link")
            try linkTail(name.text, url)
        default:
            let n = peek()
            if n.type == .callbackName {
                _ = try take()
                var args: [UInt16]?
                if peek().type == .callbackArgs { args = Array(str(try take()).utf16) }
                var tooltip: String?
                if peek().type == .str { tooltip = str(try take()) }
                try setClickEvent(name.text, str(n), args)
                if let tooltip { setTooltip(name.text, tooltip) }
            } else if n.type == .href {
                _ = try take()
                let url = try expect(.str, "a quoted link after 'href'")
                try linkTail(name.text, url)
            } else {
                try unexpected(n, "'call' or 'href'")
            }
        }
    }

    /// After a link: an optional tooltip, then an optional target.
    private func linkTail(_ ids: String, _ url: ClassToken) throws(ClassParseError) {
        var tooltip: String?
        var target: String?
        if peek().type == .str { tooltip = str(try take()) }
        if peek().type == .linkTarget { target = str(try take()) }
        try setLink(ids, ClassEntityText.decode(units(url)), target)
        if let tooltip { setTooltip(ids, tooltip) }
    }

    /// `stylesOpt`: styles split at COMMA tokens, each the text of its components.
    private func styles() throws(ClassParseError) -> [String] {
        var out: [String] = []
        while true {
            var sb = ""
            var any = false
            while true {
                let t = peek()
                if t.type == .alpha || t.type == .num || t.type == .colon || t.type == .space || t.type == .brkt || t.type == .style ||
                    t.type == .pct || t.type == .label
                {
                    _ = try take()
                    sb += str(t)
                    any = true
                } else {
                    break
                }
            }
            if !any { try unexpected(peek(), "a style") }
            out.append(sb)
            if peek().type != .comma { return out }
            _ = try take()
        }
    }

    /// `namespace X {` in `frame`: the namespace opens and a frame for its body starts.
    private func openNamespace(_ frames: inout [Frame], _ frame: Frame) throws(ClassParseError) {
        let t = try take()
        let name = try namespaceName()
        var label: String?
        if peek().type == .sqs { label = try classLabel() }
        let open = peek()
        if open.type != .structStart { try unexpected(open, "'{'") }
        if frames.count > limits.maxSubgraphDepth {
            fatal(
                .subgraphsTooDeep, "Namespace '\(quote(name.text))' would be nested more than \(limits.maxSubgraphDepth) deep",
                t.start, open.end, strict
            )
            throw .stop
        }
        _ = try take()
        let id = try addNamespace(frame.namespace, name.text, label, t.start, open.end)
        frames.append(Frame(id, t.start, lexer.conditions(), .opening))
        // The opening's span ends at its `{`, or the line break after it.
        let next = peek()
        if next.type == .newline {
            statement(pendingStart, next.end, .subgraph, realNewline(next))
        } else {
            statement(pendingStart, open.end, .subgraph, next.type != .eof && next.type != .end && !next.atEnd)
        }
        pendingStart = -1
    }

    /// The `}` of the innermost namespace.
    private func closeNamespace(_ frames: inout [Frame]) throws(ClassParseError) {
        let stop = try take()
        openPending(stop.start, .end)
        finishNamespace(&frames)
    }

    /// The input ends inside the innermost namespace: lenient mode closes it there, with a warning.
    private func unclosedNamespace(_ frames: inout [Frame], _ t: ClassToken) throws(ClassParseError) {
        let frame = frames[frames.count - 1]
        problem(.unterminated, "Namespace '\(quote(frame.namespace ?? ""))' is not closed with '}' before the end of the input", frame.start, textEnd)
        if ctx.stopped { throw .stop }
        if t.type == .eofInStruct { _ = try take() }
        finishNamespace(&frames)
        pendingStart = -1
    }

    private func finishNamespace(_ frames: inout [Frame]) {
        let frame = frames.removeLast()
        addClassesToNamespace(frame.namespace ?? "", frame.classNames, frame.noteIds)
        frames[frames.count - 1].phase = .afterItem
    }

    // ---- ClassDB ----

    /// `splitClassNameAndType`: the name before the first `~` (when it is not the first character), and the generic.
    private func splitName(_ id: String) -> String {
        let u = Array(id.utf16)
        guard let at = u.firstIndex(of: ch("~")), at > 0 else { return id }
        return utf16String(u[0..<at])
    }

    private func splitType(_ id: String) -> String {
        let u = Array(id.utf16)
        guard let at = u.firstIndex(of: ch("~")), at > 0 else { return "" }
        var next = at + 1
        while next < u.count && u[next] != ch("~") { next += 1 }
        return utf16String(u[(at + 1)..<next])
    }

    private func classOf(_ id: String) -> ClassEntry? {
        guard let i = classIndex[Array(id.utf16)] else { return nil }
        return classes[i]
    }

    private func nodeCount() -> Int { classes.count + notes.count + interfaces.count }

    private func addClass(_ id: String, _ start: Int, _ end: Int) throws(ClassParseError) {
        let name = splitName(id)
        if classIndex[Array(name.utf16)] != nil { return }
        if overLimit(nodeCount(), limits.maxNodes, .tooManyNodes, "classes, notes and interfaces", start, end) { throw .stop }
        classIndex[Array(name.utf16)] = classes.count
        classes.append(ClassEntry(name, splitType(id), range(start, end)))
    }

    private func setClassLabel(_ id: String, _ label: String) {
        guard let c = classOf(splitName(id)) else { return }
        c.label = label
        c.labelSet = true
    }

    private func addInterface(_ label: String, _ classId: String, _ start: Int, _ end: Int) throws(ClassParseError) -> String {
        if overLimit(nodeCount(), limits.maxNodes, .tooManyNodes, "classes, notes and interfaces", start, end) { throw .stop }
        let id = "interface\(interfaces.count)"
        interfaces.append(ClassInterfaceModel(id: id, elementId: "interface:" + id, label: label, classId: classId, range: range(start, end)))
        return id
    }

    private func addRelation(
        _ first: Name, _ second: Name, _ type1: ClassRelationType, _ type2: ClassRelationType, _ dotted: Bool, _ title1: String,
        _ title2: String, _ label: String?
    ) throws(ClassParseError) {
        let start = first.start
        let end = lastEnd
        if overLimit(relations.count, limits.maxEdges, .tooManyEdges, "relations", start, end) { throw .stop }
        var id1 = first.text
        var id2 = second.text
        if type1 == .lollipop && type2 == .none {
            try addClass(id2, second.start, second.end)
            id1 = try addInterface(id1, id2, first.start, first.end)
        } else if type2 == .lollipop && type1 == .none {
            try addClass(id1, first.start, first.end)
            id2 = try addInterface(id2, id1, second.start, second.end)
        } else {
            try addClass(id1, first.start, first.end)
            try addClass(id2, second.start, second.end)
        }
        id1 = splitName(id1)
        id2 = splitName(id2)
        let key = id1 + "\u{0}" + id2
        let n = relationCount[Array(key.utf16)] ?? 0
        relationCount[Array(key.utf16)] = n + 1
        relations.append(
            ClassRelationModel(
                id1: id1, id2: id2, elementId: "edge:\(id1)->\(id2)#\(n)", mermaidId: "id_\(id1)_\(id2)_\(relations.count + 1)",
                type1: type1, type2: type2, dotted: dotted, title1: MermaidLexing.jsTrim(title1), title2: MermaidLexing.jsTrim(title2),
                title: label, range: range(start, end)
            )
        )
    }

    private func addAnnotation(_ className: String, _ annotation: String, _ start: Int, _ end: Int) throws(ClassParseError) {
        guard let c = classOf(splitName(className)) else {
            try dbProblem(
                ClassParser.classNotDeclared,
                "The annotation <<\(quote(annotation))>> names class '\(quote(splitName(className)))', which is not declared before it", start, end
            )
        }
        c.annotations.append(annotation)
    }

    private func addMembers(_ className: String, _ members: [ClassToken], _ start: Int, _ end: Int) throws(ClassParseError) {
        for m in members { try addMember(className, raw(m), start, end, m.start, m.end) }
    }

    /// `addMember`: an annotation (`<<x>>`), a method (a `)` after the first character) or an attribute.
    private func addMember(_ className: String, _ member: [UInt16], _ start: Int, _ end: Int, _ memberStart: Int, _ memberEnd: Int)
        throws(ClassParseError)
    {
        try addClass(className, start, end)
        guard let c = classOf(splitName(className)) else { return }
        let m = MermaidLexing.jsTrim(member)
        if MermaidSource.startsWith(m, "<<", 0) && m.count >= 2 && m[m.count - 2] == ch(">") && m[m.count - 1] == ch(">") {
            c.annotations.append(utf16String(ClassEntityText.decode(m.count >= 4 ? Array(m[2..<(m.count - 2)]) : [])))
            return
        }
        let method = (m.firstIndex(of: ch(")")) ?? -1) > 0
        if !method && m.isEmpty { return }
        if overLimit(memberCount, limits.maxMembers, .tooManyMembers, "members and methods", memberStart, memberEnd) { throw .stop }
        guard let parsed = ClassText.member(m, method)?.decoded() else {
            let shown = utf16String(ClassEntityText.decode(m))
            problem(ClassParser.invalidMethod, "Mermaid cannot read the method '\(quote(shown))': it needs a name, then '(' and ')' on one line", memberStart, memberEnd)
            if ctx.stopped { throw .stop }
            return
        }
        memberCount += 1
        if method { c.methods.append(parsed) } else { c.members.append(parsed) }
    }

    /// `cleanupLabel`: the `:` and the white space around the text removed.
    private func cleanupLabel(_ label: [UInt16]) -> [UInt16] {
        let l = label.first == ch(":") ? Array(label.dropFirst()) : label
        return MermaidLexing.jsTrim(l)
    }

    private func addNote(_ text: String, _ forClass: String?, _ start: Int, _ end: Int) throws(ClassParseError) -> String {
        if overLimit(nodeCount(), limits.maxNodes, .tooManyNodes, "classes, notes and interfaces", start, end) { throw .stop }
        let id = "note\(notes.count)"
        noteIndex[Array(id.utf16)] = notes.count
        notes.append(NoteEntry(id, forClass, text, range(start, end)))
        return id
    }

    /// JavaScript's `s.split(c)`.
    private func split(_ s: String, _ c: Unicode.Scalar) -> [String] {
        let u = Array(s.utf16)
        var out: [String] = []
        var from = 0
        for i in 0..<u.count where u[i] == ch(c) {
            out.append(utf16String(u[from..<i]))
            from = i + 1
        }
        out.append(utf16String(u[from..<u.count]))
        return out
    }

    /// setCssClass's and setLink's id rule: an id starting with a digit is looked up as `classId-` + id.
    private func domIdRule(_ id: String) -> String {
        if let f = id.utf16.first, CharClasses.isDigit(f) { return "classId-" + id }
        return id
    }

    private func contains(_ s: String, _ part: String) -> Bool {
        // parity: both are well-formed, so `part` is in `s`'s UTF-8 bytes where it is in its UTF-16 units;
        // searched there with no copy of `s` (a class's `cssClasses` can run to thousands of units).
        var text = s
        var needle = part
        return text.withUTF8 { t in
            needle.withUTF8 { p -> Bool in
                if p.isEmpty { return true }
                if p.count > t.count { return false }
                var i = 0
                while i <= t.count - p.count {
                    if t[i] == p[0] {
                        var k = 1
                        while k < p.count && t[i + k] == p[k] { k += 1 }
                        if k == p.count { return true }
                    }
                    i += 1
                }
                return false
            }
        }
    }

    /// setCssClass: ` ` and `className` appended to each class's `cssClasses`. The ids are one token and
    /// may repeat: one unit per id, and the UTF-16 units appended as a store (`StoreCharge`), charged
    /// before they are.
    private func setCssClass(_ ids: String, _ className: String) throws(ClassParseError) {
        for raw in split(ids, ",") {
            let c = classOf(splitName(domIdRule(raw)))
            if !ctx.charge(c == nil ? 1 : 1 + StoreCharge.units(1 + className.utf16.count)) { throw .stop }
            c?.addCssClass(className)
        }
    }

    /// defineClass: for each id, the style class's declarations, and the split declarations for every
    /// class whose `cssClasses` holds the id (as text: `includes`). The classes an id matches do not
    /// change within the statement, so a repeated id is looked up once. Charged before the work: one
    /// unit per id and per declaration it stores, one per class looked at plus one per 16 UTF-16 units
    /// of its `cssClasses` searched, and one per declaration copied to a class.
    private func defineClass(_ ids: [String], _ style: [String]) throws(ClassParseError) {
        var textStyles: [String] = []
        for s in style {
            if contains(s, "color") { textStyles.append(replaceFirst(s, "fill", "bgFill")) }
        }
        var split: [String] = []
        for s in style { split.append(contentsOf: self.split(s, ",")) }
        var matches: [[UInt16]: [ClassEntry]] = [:] // lookup only, never iterated
        for id in ids {
            let key = Array(id.utf16)
            let found: [ClassEntry]
            if let known = matches[key] {
                found = known
            } else {
                // The classes searched `checkClasses` at a time, each batch charged before it is (a check
                // each: thousands of classes of long `cssClasses` are a long search).
                var list: [ClassEntry] = []
                var from = 0
                while from < classes.count {
                    let to = min(classes.count, from + ClassParser.checkClasses)
                    var scanned = 0
                    for j in from..<to { scanned += 1 + classes[j].cssClasses.utf16.count / 16 }
                    if !ctx.charge(scanned) { throw .stop }
                    for j in from..<to where contains(classes[j].cssClasses, id) { list.append(classes[j]) }
                    from = to
                }
                matches[key] = list
                found = list
            }
            if !ctx.charge(1 + style.count + textStyles.count + found.count * split.count) { throw .stop }
            var k = styleClassIndex[key]
            if k == nil {
                k = styleClasses.count
                styleClassIndex[key] = styleClasses.count
                styleClasses.append(StyleClass(id))
            }
            let sc = styleClasses[k ?? 0]
            sc.textStyles.append(contentsOf: textStyles)
            sc.styles.append(contentsOf: style)
            for c in found { c.styles.append(contentsOf: split) }
        }
    }

    /// JavaScript's `s.replace(a, b)` for a string `a`: the first one only.
    private func replaceFirst(_ s: String, _ a: String, _ b: String) -> String {
        let u = Array(s.utf16)
        let at = MermaidSource.indexOf(u, a, 0)
        if at < 0 { return s }
        return utf16String(u[0..<at]) + b + utf16String(u[(at + a.utf16.count)...])
    }

    private func setTooltip(_ ids: String, _ tooltip: String) {
        for id in split(ids, ",") {
            guard let c = classOf(splitName(id)) else { continue }
            c.tooltip = tooltip
        }
    }

    private func setLink(_ ids: String, _ link: [UInt16], _ target: String?) throws(ClassParseError) {
        for raw in split(ids, ",") {
            guard let c = classOf(splitName(domIdRule(raw))) else { continue }
            c.link = LinkUrl.format(link)
            c.linkTarget = target ?? "_blank"
        }
        try setCssClass(ids, "clickable")
    }

    private func setClickEvent(_ ids: String, _ functionName: String, _ functionArgs: [UInt16]?) throws(ClassParseError) {
        for id in split(ids, ",") {
            guard let c = classOf(splitName(id)) else { continue }
            c.haveCallback = true
            c.callback = functionName
            c.callbackArgs = CallbackArgs.split(functionArgs, splitName(id))
        }
        try setCssClass(ids, "clickable")
    }

    private func setCssStyle(_ id: String, _ styles: [String]) {
        guard let c = classOf(id) else { return }
        for s in styles {
            if contains(s, ",") { c.styles.append(contentsOf: split(s, ",")) } else { c.styles.append(s) }
        }
    }

    /// `addNamespace`, inside `prefix` (the enclosing namespace's id, nil at the top level): the
    /// parser's frames are ClassDB's namespace stack, so the two cannot disagree.
    private func addNamespace(_ prefix: String?, _ id: String, _ label: String?, _ start: Int, _ end: Int) throws(ClassParseError) -> String {
        let qualified = prefix.map { !$0.isEmpty ? $0 + "." + id : id } ?? id
        // A dotted name nests too: `a.b.c` is three deep, under its enclosing namespaces' prefix.
        let parts = split(qualified, ".")
        if parts.count > limits.maxSubgraphDepth {
            fatal(
                .subgraphsTooDeep, "Namespace '\(quote(qualified))' would be nested more than \(limits.maxSubgraphDepth) deep",
                start, end, strict
            )
            throw .stop
        }
        if let existing = namespaceIndex[Array(qualified.utf16)] {
            let ns = namespaces[existing]
            ns.explicit = true
            if let label, !label.isEmpty { ns.label = label }
            return qualified
        }
        var ancestor = ""
        var parentId: String?
        for i in 0..<parts.count {
            ancestor = i == 0 ? parts[0] : ancestor + "." + parts[i]
            let leaf = i == parts.count - 1
            let nodeLabel = leaf && label != nil && !(label ?? "").isEmpty ? (label ?? "") : parts[i]
            if let at = namespaceIndex[Array(ancestor.utf16)] {
                if leaf { namespaces[at].explicit = true }
            } else {
                if overLimit(namespaces.count, limits.maxSubgraphs, .tooManySubgraphs, "namespaces", start, end) { throw .stop }
                namespaceIndex[Array(ancestor.utf16)] = namespaces.count
                namespaces.append(NamespaceEntry(ancestor, nodeLabel, parentId, leaf, range(start, end)))
            }
            if let parentId, let pi = namespaceIndex[Array(parentId.utf16)], let ci = namespaceIndex[Array(ancestor.utf16)] {
                namespaces[pi].children.add(ancestor)
                if namespaces[ci].parent == nil { namespaces[ci].parent = parentId }
            }
            parentId = ancestor
        }
        return qualified
    }

    private func addClassesToNamespace(_ id: String, _ classNames: [String], _ noteIds: [String]) {
        guard let k = namespaceIndex[Array(id.utf16)] else { return }
        let ns = namespaces[k]
        for name in classNames {
            let className = splitName(name)
            guard let c = classOf(className) else { continue }
            c.parent = id
            ns.classes.add(className)
        }
        for noteId in noteIds {
            guard let n = noteIndex[Array(noteId.utf16)] else { continue }
            notes[n].parent = id
            ns.notes.add(noteId)
        }
    }

    // ---- The model ----

    private func model() -> ClassModel {
        var outClasses: [ClassNodeModel] = []
        outClasses.reserveCapacity(classes.count)
        for c in classes {
            outClasses.append(
                ClassNodeModel(
                    id: c.id, elementId: "class:" + c.id, type: c.type, label: c.label, cssClasses: c.cssClasses, members: c.members,
                    methods: c.methods, annotations: c.annotations, styles: c.styles, parent: c.parent, link: c.link, linkTarget: c.linkTarget,
                    haveCallback: c.haveCallback, tooltip: c.tooltip, callback: c.callback, callbackArgs: c.callbackArgs, range: c.range,
                    labelSet: c.labelSet
                )
            )
        }
        let outNotes = notes.map {
            ClassNoteModel(id: $0.id, elementId: "note:" + $0.id, forClass: $0.forClass, text: $0.text, parent: $0.parent, range: $0.range)
        }
        let outNamespaces = namespaces.map {
            ClassNamespaceModel(
                id: $0.id, elementId: "cluster:" + $0.id, label: $0.label, parent: $0.parent, explicit: $0.explicit, classes: $0.classes.list,
                notes: $0.notes.list, children: $0.children.list, range: $0.range
            )
        }
        let defs = styleClasses.map { FlowClassDef(id: $0.id, styles: $0.styles, textStyles: $0.textStyles) }
        return ClassModel(direction, outClasses, relations, outNotes, outNamespaces, interfaces, defs, accTitle, accDescr, title, config)
    }
}

/// The `class:` settings: `hideEmptyMembersBox`, `hierarchicalNamespaces`, `nodeSpacing`, `rankSpacing`.
final class ClassConfigSection: ConfigSection {
    override var key: String { "class" }
    override var directiveConfigKey: String { "classDiagram" }

    var hideEmptyMembersBox = false
    var hierarchicalNamespaces = true
    var nodeSpacing: Double?
    var rankSpacing: Double?

    override func clear() {
        hideEmptyMembersBox = false
        hierarchicalNamespaces = true
        nodeSpacing = nil
        rankSpacing = nil
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                switch key {
                case "hideEmptyMembersBox": hideEmptyMembersBox = false
                case "hierarchicalNamespaces": hierarchicalNamespaces = true
                case "nodeSpacing": nodeSpacing = nil
                case "rankSpacing": rankSpacing = nil
                default: break
                }
                continue
            }
            switch key {
            case "hideEmptyMembersBox": hideEmptyMembersBox = v.kind == ConfigValue.bool && v.truthy()
            case "hierarchicalNamespaces": hierarchicalNamespaces = !(v.kind == ConfigValue.bool && !v.truthy())
            // The scene takes up to 2,000 (and 0 as unset).
            case "nodeSpacing":
                if let d = reader.clamped("class.\(key)", v, 0.0, 2000.0) { nodeSpacing = d }
            case "rankSpacing":
                if let d = reader.clamped("class.\(key)", v, 0.0, 2000.0) { rankSpacing = d }
            default:
                reader.ignored("class.\(key)", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
            }
        }
    }

    /// The diagram's `ClassConfig`: `reader`'s theme variables with these settings.
    func config(_ reader: ConfigReader) -> ClassConfig {
        let variables = reader.themeVariables()
        if variables.isEmpty && !hideEmptyMembersBox && hierarchicalNamespaces && nodeSpacing == nil && rankSpacing == nil {
            return .defaultConfig
        }
        return ClassConfig(
            themeVariables: variables, hideEmptyMembersBox: hideEmptyMembersBox, hierarchicalNamespaces: hierarchicalNamespaces,
            nodeSpacing: nodeSpacing, rankSpacing: rankSpacing
        )
    }
}
