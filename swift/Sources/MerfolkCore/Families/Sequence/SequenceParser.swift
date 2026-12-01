// The sequence diagram parser: Mermaid 12.2.0's sequenceDiagram.jison grammar over `SequenceLexer`'s
// tokens, and what its SequenceDB does with each statement (sequenceDb.ts: addActor, addSignal,
// addNote, the links and properties statements, boxes, `create` and `destroy`). Internal. Port changes
// line by line to SequenceParser.kt.
//
// Mermaid parses the whole document and then applies it to its database, which throws for a few
// things the grammar allows (deactivating a participant that is not active, a created participant
// whose next message is not to it, a participant in two boxes). This parser applies each statement as
// it is read: strict mode rejects the same sources, lenient mode reports a warning and goes on.
// Blocks nest on an explicit stack, never by recursion. Ids are UTF-16 code units, compared as
// JavaScript compares them.

final class SequenceParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private var lexer: SequenceLexer
    private var buffer: [SeqToken] = []
    private let section = SequenceConfigSection()
    private var config = SequenceConfig.defaults
    private var frontmatterTitle: String?
    private var sourceTheme: [ThemeOverride] = []

    // MARK: Mermaid's SequenceDB

    private final class Actor {
        let id: [UInt16]
        var range: SourceRange
        var name: [UInt16]
        var description: [UInt16]
        var wrap = false
        var type = "participant"
        var box: Box?
        var prevActor: [UInt16]?
        var nextActor: [UInt16]?
        var links = JsObject()
        var properties = JsObject()

        init(_ id: [UInt16], _ range: SourceRange) {
            self.id = id
            self.range = range
            name = id
            description = id
        }
    }

    private final class Box {
        let name: [UInt16]?
        let fill: [UInt16]
        let wrap: Bool
        let range: SourceRange
        var actorKeys: [[UInt16]] = []
        var index = 0

        init(_ name: [UInt16]?, _ fill: [UInt16], _ wrap: Bool, _ range: SourceRange) {
            self.name = name
            self.fill = fill
            self.wrap = wrap
            self.range = range
        }
    }

    private final class Event {
        let kind: SequenceEventKind
        let from: [UInt16]?
        let to: [UInt16]?
        let text: [UInt16]?
        let wrap: Bool
        let range: SourceRange
        var activate = false
        var placement: SequenceNotePlacement?
        var central: SequenceEventKind?
        var start: Double?
        var step: Double?
        var visible = false
        var implicit = false

        init(_ kind: SequenceEventKind, _ from: [UInt16]?, _ to: [UInt16]?, _ text: [UInt16]?, _ wrap: Bool, _ range: SourceRange) {
            self.kind = kind
            self.from = from
            self.to = to
            self.text = text
            self.wrap = wrap
            self.range = range
        }
    }

    private var actors: [Actor] = []
    private var actorIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var boxes: [Box] = []
    private var events: [Event] = []
    private var created: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var destroyed: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var prevActor: [UInt16]?
    private var currentBox: Box?
    private var lastCreated: [UInt16]?
    private var lastDestroyed: [UInt16]?
    private var messageCount = 0
    private var title: String?
    private var accTitle: String?
    private var accDescr: String?

    // MARK: blocks

    private struct Frame {
        let kind: SeqTok
        let start: Int
        let range: SourceRange
    }

    private var frames: [Frame] = []
    private var blockDepth = 0
    private var blockCount = 0

    // MARK: the statement being read

    private var stmtStart = 0
    private var lastEnd = 0
    private var lastNewlineStart = -1
    private var lastNewlineEnd = -1

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = ctx.text
        lexer = SequenceLexer(ctx.text)
    }

    func parse() -> ParseResult {
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        if let reader {
            config = section.config()
            frontmatterTitle = reader.title
            for v in reader.themeVariables() { sourceTheme.append(ThemeOverride(v.name, v.value, range: v.range)) }
        }
        if !header() { return ctx.result(nil) }
        statements()
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        return ctx.result(.sequence(build()))
    }

    // MARK: tokens

    private func peek(_ k: Int = 0) -> SeqToken {
        while buffer.count <= k { buffer.append(lexer.next()) }
        return buffer[k]
    }

    @discardableResult
    private func take() -> SeqToken {
        let t = peek()
        buffer.removeFirst()
        if t.kind != .eof { lastEnd = t.end }
        if t.kind == .newline {
            lastNewlineStart = t.start
            lastNewlineEnd = t.end
        }
        return t
    }

    /// Where the statement read so far ends: after the first character of the NEWLINE token it ended
    /// with (a `\n` or `;`; an empty NEWLINE has none), else after its last token.
    private func statementEnd() -> Int {
        if lastNewlineStart >= stmtStart && lastNewlineEnd == lastEnd {
            return min(lastNewlineStart + (lastNewlineEnd > lastNewlineStart ? 1 : 0), ctx.virtualNewline)
        }
        return min(lastEnd, ctx.virtualNewline)
    }

    private func raw(_ t: SeqToken) -> [UInt16] {
        var fault = false
        let s = text.checkedSlice(t.start, min(t.end, text.count), fault: &fault)
        if fault { ctx.fault = true }
        return s
    }

    private func trimmed(_ t: SeqToken) -> [UInt16] { MermaidLexing.jsTrim(raw(t)) }

    private func char(_ i: Int) -> UInt16 { ctx.char(i) }

    // MARK: the header: start: NEWLINE* SD document

    private func header() -> Bool {
        while peek().kind == .newline { take() }
        let t = peek()
        if t.kind != .sd {
            ctx.fatal(.unexpectedToken, "Expected 'sequenceDiagram'; found \(describe(t))", t.start, max(t.end, t.start), true)
            return false
        }
        take()
        stmtStart = t.start
        endStatement(.header, true)
        return true
    }

    // MARK: the document

    private func statements() {
        while !ctx.stopped {
            if !ctx.step(lexer.pos) { return }
            if ctx.faulted { return }
            let t = peek()
            stmtStart = t.start
            lastEnd = t.start
            lastNewlineStart = -1
            lastNewlineEnd = -1
            let box = frames.last?.kind == .box
            switch t.kind {
            case .newline:
                take()
            case .eof:
                unclosed()
                return
            case .invalid:
                if box {
                    fail(t, "Only participants can be declared inside a box; found \(describe(t))")
                } else {
                    take()
                    ctx.warning(SequenceParser.skippedText, "Mermaid skips '\(ctx.quote(raw(t)))' here", t.start, t.end)
                    ctx.addStatement(t.start, t.end, .skipped, t.end <= ctx.virtualNewline)
                    // Complete with no separator: the next character may be one more.
                    ctx.holdIfLast(t.end)
                }
            case .end:
                end(t)
            case .else, .and, .option:
                divider(t)
            case .participant, .participantActor, .destroy:
                participantStatement(false)
            default:
                if box {
                    fail(t, "Only participants can be declared inside a box; found \(describe(t))")
                } else {
                    statement(t)
                }
            }
        }
    }

    private func statement(_ t: SeqToken) {
        switch t.kind {
        case .create:
            take()
            let k = peek().kind
            if k != .participant && k != .participantActor && k != .destroy {
                fail(peek(), "Expected 'participant' or 'actor' after 'create'; found \(describe(peek()))")
                return
            }
            participantStatement(true)
        case .box:
            box()
        case .autonumber:
            autonumber()
        case .activate, .deactivate:
            activation()
        case .note:
            note()
        case .links, .properties, .details:
            menu()
        case .link:
            // `link` is an actor where a message's arrow follows it.
            let k = peek(1).kind
            if k == .arrow || k == .central { signal() } else { menu() }
        case .title, .legacyTitle:
            take()
            let skip = t.kind == .title ? 6 : 7
            var fault = false
            title = utf16String(text.checkedSlice(t.start + skip, t.end, fault: &fault))
            if fault { ctx.fault = true }
            endStatement(.title, true)
        case .accTitle:
            take()
            guard let v = expect(.accTitleValue, "the accessibility title") else { return }
            accTitle = MermaidLexing.accTitle(utf16String(trimmed(v)))
            endStatement(.accessibility, true)
        case .accDescr:
            take()
            guard let v = expect(.accDescrValue, "the accessibility description") else { return }
            accDescr = MermaidLexing.accDescription(utf16String(trimmed(v)))
            endStatement(.accessibility, true)
        case .accDescrMultilineValue:
            take()
            accDescr = MermaidLexing.accDescription(utf16String(trimmed(t)))
            // The block's `}` is taken by the lexer; the statement ends after it.
            let closed = t.end < text.count && char(t.end) == ch("}")
            if closed { lastEnd = t.end + 1 }
            ctx.addStatement(stmtStart, lastEnd, .accessibility, closed && lastEnd <= ctx.virtualNewline)
        case .loop, .rect, .opt, .alt, .par, .parOver, .critical, .break:
            block(t)
        case .actor:
            signal()
        case .lexError:
            fail(t, "Unrecognized text \(describe(t))", .unrecognizedText)
        default:
            fail(t, "Unexpected \(describe(t))")
        }
    }

    // MARK: participant_statement

    private func participantStatement(_ create: Bool) {
        let kw = take()
        guard let actor = expect(.actor, "a participant id") else { return }
        let id = trimmed(actor)
        if kw.kind == .destroy {
            guard expect(.newline, "the end of the line") != nil else { return }
            let r = ctx.range(stmtStart, statementEnd())
            if create {
                applyCreate(id, nil, nil, nil, actor, r)
            } else {
                lastDestroyed = id
                destroyed[id] = events.count
            }
            endStatement(.declaration, false)
            return
        }
        var metadata: [UInt16]?
        var metaStart = 0
        var metaEnd = 0
        if peek().kind == .configStart {
            metaStart = take().start
            guard let c = expect(.configContent, "participant data") else { return }
            guard let close = expect(.configEnd, "'}'") else { return }
            metadata = MermaidLexing.jsTrim(raw(c))
            metaEnd = close.end
        }
        var description: Message?
        if peek().kind == .as {
            take()
            guard let r = expect(.restOfLine, "an alias") else { return }
            description = parseMessage(raw(r))
        }
        guard expect(.newline, "the end of the line") != nil else { return }
        let draw = kw.kind == .participant ? "participant" : "actor"
        let r = ctx.range(stmtStart, statementEnd())
        var meta: Meta?
        if let metadata {
            guard let m = readMetadata(metadata, metaStart, metaEnd) else { return }
            meta = m
        }
        if create {
            applyCreate(id, description, draw, meta, actor, r)
        } else {
            _ = addActor(id, description, draw, meta, actor, r)
        }
        endStatement(.declaration, false)
    }

    /// What participant metadata gives: its `type` and `alias` as Mermaid reads them (`doc?.type`, `doc?.alias`).
    private struct Meta {
        let type: String?
        let alias: [UInt16]?
    }

    private func readMetadata(_ metadata: [UInt16], _ start: Int, _ end: Int) -> Meta? {
        let outcome = ShapeDataYaml.load(metadata)
        if let invalid = outcome.invalid {
            problemAndSkip(SequenceParser.invalidParticipantData, "Mermaid cannot read this participant data: \(invalid)", start, end)
            return nil
        }
        guard let values = outcome.values else {
            problemAndSkip(.unsupportedSyntax, "Participant data with \(outcome.unsupported ?? "") is not supported yet", start, end)
            return nil
        }
        var type: String?
        var alias: [UInt16]?
        for k in values.keys {
            guard let v = values[utf16String(k)] else { continue }
            if k == Array("type".utf16) {
                if v.isNull {
                    type = nil
                } else {
                    guard let t = scalarText(v, "type", start, end) else { return nil }
                    type = utf16String(t)
                }
            }
            if k == Array("alias".utf16) {
                // `doc?.alias` is tested for truthiness and used as the text.
                if v.truthy() {
                    guard let a = scalarText(v, "alias", start, end) else { return nil }
                    alias = a
                }
            }
        }
        return Meta(type: type, alias: alias)
    }

    // A value as JavaScript's String() gives it, or nil (and a problem) for one merfolk cannot write.
    private func scalarText(_ v: YamlScalar, _ key: String, _ start: Int, _ end: Int) -> [UInt16]? {
        switch v {
        case .text(let t): return t
        case .bool(let b): return Array((b ? "true" : "false").utf16)
        case .number(_, let t): return t
        case .null: return nil
        case .otherNumber:
            problemAndSkip(
                .unsupportedSyntax, "Participant data with a value for '\(key)' that merfolk cannot read is not supported yet", start, end
            )
            return nil
        }
    }

    private func applyCreate(_ id: [UInt16], _ description: Message?, _ draw: String?, _ meta: Meta?, _ at: SeqToken, _ r: SourceRange) {
        if actorIndex[id] != nil {
            ctx.problem(
                SequenceParser.createExisting,
                "'\(ctx.quote(id))' is already a participant; Mermaid cannot create it again (use 'as' aliases)",
                at.start, at.end
            )
            return
        }
        lastCreated = id
        if !addActor(id, description, draw, meta, at, r) { return }
        created[id] = events.count
    }

    /// Mermaid's addActor(id, id, description, type, metadata). False when it stopped the parse.
    private func addActor(_ id: [UInt16], _ description: Message?, _ draw: String?, _ meta: Meta?, _ at: SeqToken, _ r: SourceRange) -> Bool {
        var desc = description
        var assignedBox = currentBox
        let type = meta?.type ?? draw
        if let alias = meta?.alias, desc == nil || desc?.text == id { desc = Message(text: alias, wrap: desc?.wrap) }
        let old = actorIndex[id].flatMap { $0 < actors.count ? actors[$0] : nil }
        if let old {
            let cb = currentBox
            let ob = old.box
            if let cb, let ob, cb !== ob {
                ctx.problem(
                    SequenceParser.participantInTwoBoxes,
                    "A participant can only be in one box: '\(ctx.quote(old.name))' is in '\(ctx.quote(ob.name ?? []))' and in '\(ctx.quote(cb.name ?? []))'",
                    at.start, at.end
                )
                return !ctx.stopped
            }
            assignedBox = ob ?? cb
            old.box = assignedBox
            if id == old.name && desc == nil { return true }
        }
        if desc == nil || type == nil { desc = Message(text: id, wrap: nil) }
        let d = desc ?? Message(text: id, wrap: nil)
        let actor: Actor
        if let old {
            actor = old
        } else {
            if ctx.overLimit(actors.count, ctx.limits.maxNodes, .tooManyNodes, "participants", at.start, at.end) { return false }
            actor = Actor(id, r)
            actorIndex[id] = actors.count
            actors.append(actor)
        }
        actor.box = assignedBox
        actor.name = id
        actor.description = d.text
        actor.wrap = d.wrap ?? config.wrap
        actor.prevActor = prevActor
        actor.nextActor = nil
        actor.links = JsObject()
        actor.properties = JsObject()
        actor.type = type ?? "participant"
        if let p = prevActor, let pi = actorIndex[p], pi < actors.count { actors[pi].nextActor = id }
        currentBox?.actorKeys.append(id)
        prevActor = id
        return true
    }

    /// A participant a message, note or menu names (`{type: 'addParticipant', actor}`, no description).
    private func mention(_ t: SeqToken, _ r: SourceRange) -> [UInt16]? {
        let id = actorText(t)
        if !addActor(id, nil, nil, nil, t, r) { return nil }
        return id
    }

    private func actorText(_ t: SeqToken) -> [UInt16] { t.kind == .link ? raw(t) : trimmed(t) }

    private func isActor(_ t: SeqToken) -> Bool { t.kind == .actor || t.kind == .link }

    private func expectActor() -> SeqToken? {
        let t = peek()
        if isActor(t) { return take() }
        fail(t, "Expected a participant; found \(describe(t))")
        return nil
    }

    // MARK: box

    private func box() {
        let t = take()
        guard let r = expect(.restOfLine, "the box's colour and title") else { return }
        if !openFrame(t, false) { return }
        let data = parseBoxData(raw(r))
        let b = Box(data.text, data.color, data.wrap ?? config.wrap, ctx.range(t.start, r.end))
        b.index = boxes.count
        boxes.append(b)
        currentBox = b
        endStatement(.subgraph, true)
    }

    private struct BoxData {
        let text: [UInt16]?
        let color: [UInt16]
        let wrap: Bool?
    }

    /// SequenceDB.parseBoxData: `/^((?:rgba?|hsla?)\s*\(.*\)|\w*)(.*)$/`, the first part kept as the
    /// colour when CSS reads it as one (`SequenceColors.isCssColor`), else the whole text is the title.
    private func parseBoxData(_ str: [UInt16]) -> BoxData {
        var color: [UInt16]
        var title: [UInt16]?
        // `.` does not match a line terminator, so the pattern fails on one.
        var lineTerminator = false
        for c in str where c == 0x2028 || c == 0x2029 || c == ch("\r") || c == ch("\n") { lineTerminator = true }
        if lineTerminator {
            color = Array("transparent".utf16)
            title = nil
        } else {
            var split = -1
            for fn in SequenceParser.boxFunctions {
                if split >= 0 { break }
                if str.count >= fn.count && Array(str[0..<fn.count]) == fn {
                    var i = fn.count
                    while i < str.count && CharClasses.isJsSpace(str[i]) { i += 1 }
                    if i < str.count && str[i] == ch("("), let close = str.lastIndex(of: ch(")")), close > i { split = close + 1 }
                }
            }
            if split < 0 {
                var i = 0
                while i < str.count && CharClasses.isWord(str[i]) { i += 1 }
                split = i
            }
            let first = Array(str[0..<split])
            let rest = Array(str[split...])
            color = first.isEmpty ? Array("transparent".utf16) : MermaidLexing.jsTrim(first)
            title = rest.isEmpty ? nil : MermaidLexing.jsTrim(rest)
        }
        if !SequenceColors.isCssColor(color) {
            color = Array("transparent".utf16)
            title = MermaidLexing.jsTrim(str)
        }
        let m = title.map { extractWrap($0) }
        let cleaned = m?.text
        return BoxData(text: (cleaned?.isEmpty ?? true) ? nil : cleaned, color: color, wrap: m?.wrap)
    }

    // MARK: signal

    private func signal() {
        guard let a = expectActor() else { return }
        var reverse = false
        if peek().kind == .central {
            take()
            reverse = true
        }
        guard let arrow = expect(.arrow, "an arrow such as '->>'") else { return }
        var modifier: SeqTok?
        let m = peek().kind
        if m == .central || (!reverse && (m == .plus || m == .minus)) {
            take()
            modifier = m
        }
        guard let b = expectActor() else { return }
        guard let txt = expect(.txt, "':' and the message") else { return }
        guard expect(.newline, "the end of the line") != nil else { return }
        let r = ctx.range(stmtStart, statementEnd())
        guard let from = mention(a, r) else { return }
        guard let to = mention(b, r) else { return }
        let msg = text2(txt)
        let kind = arrow.arrow ?? .solid
        // The created or destroyed participant's message must come next.
        if let lc = lastCreated {
            lastCreated = nil
            if to != lc {
                ctx.problem(
                    SequenceParser.createWithoutMessage, "The created participant '\(ctx.quote(lc))' must receive the next message", stmtStart, lastEnd
                )
                if ctx.stopped { return }
            }
        } else if let ld = lastDestroyed {
            lastDestroyed = nil
            if to != ld && from != ld {
                ctx.problem(
                    SequenceParser.createWithoutMessage, "The destroyed participant '\(ctx.quote(ld))' must send or receive the next message",
                    stmtStart, lastEnd
                )
                if ctx.stopped { return }
            }
        }
        if ctx.overLimit(messageCount, ctx.limits.maxMessages, .tooManyMessages, "messages", stmtStart, lastEnd) { return }
        messageCount += 1
        let e = Event(kind, from, to, msg.text, msg.wrap ?? config.wrap, r)
        if reverse && modifier == .central {
            e.activate = true
            e.central = .centralConnectionDual
        } else if reverse {
            e.central = .centralConnectionReverse
        } else if modifier == .central {
            e.activate = true
            e.central = .centralConnection
        } else if modifier == .plus {
            e.activate = true
        }
        events.append(e)
        if reverse && modifier == .central {
            addMarker(.centralConnection, to, r)
            addMarker(.centralConnectionReverse, from, r)
        } else if reverse {
            addMarker(.centralConnectionReverse, from, r)
        } else if modifier == .central {
            addMarker(.centralConnection, to, r)
        } else if modifier == .plus {
            addMarker(.activeStart, to, r)
        } else if modifier == .minus {
            if activationCount(from) < 1 {
                ctx.problem(SequenceParser.inactiveParticipant, "'\(ctx.quote(from))' is not active, so it cannot be deactivated", stmtStart, lastEnd)
                if ctx.stopped { return }
            } else {
                addMarker(.activeEnd, from, r)
            }
        }
        endStatement(.message, false)
    }

    private func addMarker(_ kind: SequenceEventKind, _ actor: [UInt16]?, _ r: SourceRange) {
        events.append(Event(kind, actor, nil, [], config.wrap, r))
        if let actor, kind == .activeStart { active[actor, default: 0] += 1 }
        if let actor, kind == .activeEnd { active[actor, default: 0] -= 1 }
    }

    /// Each participant's activations started less those ended, kept as the markers are added (only they start or end one).
    private var active: [[UInt16]: Int] = [:] // lookup only, never iterated

    /// SequenceDB.activationCount: activations started on `part` less those ended.
    private func activationCount(_ part: [UInt16]) -> Int {
        if part.isEmpty { return 0 }
        return active[part] ?? 0
    }

    // MARK: autonumber

    private func autonumber() {
        take()
        var start: Double?
        var step: Double?
        var visible = false
        let t = peek()
        switch t.kind {
        case .num:
            take()
            start = Double(utf16String(raw(t)))
            visible = true
            step = 1.0
            if peek().kind == .num { step = Double(utf16String(raw(take()))) }
        case .off:
            take()
        case .newline:
            visible = true
        default:
            fail(t, "Expected a number, 'off' or the end of the line after 'autonumber'; found \(describe(t))")
            return
        }
        if t.kind == .newline { visible = true }
        guard expect(.newline, "the end of the line") != nil else { return }
        let r = ctx.range(stmtStart, statementEnd())
        let ev = Event(.autonumber, nil, nil, nil, false, r)
        ev.start = start
        ev.step = step
        ev.visible = visible
        events.append(ev)
        endStatement(.setting, false)
    }

    // MARK: activate / deactivate

    private func activation() {
        let kw = take()
        guard let a = expect(.actor, "a participant id") else { return }
        guard expect(.newline, "the end of the line") != nil else { return }
        let id = trimmed(a)
        let r = ctx.range(stmtStart, statementEnd())
        if kw.kind == .activate {
            addMarker(.activeStart, id, r)
        } else if activationCount(id) < 1 {
            ctx.problem(SequenceParser.inactiveParticipant, "'\(ctx.quote(id))' is not active, so it cannot be deactivated", a.start, a.end)
            if ctx.stopped { return }
        } else {
            addMarker(.activeEnd, id, r)
        }
        endStatement(.activation, false)
    }

    // MARK: note

    private func note() {
        take()
        let p = peek()
        let placement: SequenceNotePlacement
        switch p.kind {
        case .leftOf: placement = .leftOf
        case .rightOf: placement = .rightOf
        case .over: placement = .over
        default:
            fail(p, "Expected 'left of', 'right of' or 'over' after 'note'; found \(describe(p))")
            return
        }
        take()
        guard let a = expectActor() else { return }
        var b: SeqToken?
        if placement == .over && peek().kind == .comma {
            take()
            guard let second = expectActor() else { return }
            b = second
        }
        guard let txt = expect(.txt, "':' and the note") else { return }
        guard expect(.newline, "the end of the line") != nil else { return }
        let r = ctx.range(stmtStart, statementEnd())
        guard let first = mention(a, r) else { return }
        var second = first
        if let b {
            guard let s = mention(b, r) else { return }
            second = s
        }
        if ctx.overLimit(messageCount, ctx.limits.maxMessages, .tooManyMessages, "messages", stmtStart, lastEnd) { return }
        messageCount += 1
        let msg = text2(txt)
        let e = Event(.note, first, second, msg.text, msg.wrap ?? config.wrap, r)
        e.placement = placement
        events.append(e)
        endStatement(.note, false)
    }

    // MARK: links, link, properties, details

    private func menu() {
        let kw = take()
        guard let a = expectActor() else { return }
        guard let txt = expect(.txt, "':' and the value") else { return }
        guard expect(.newline, "the end of the line") != nil else { return }
        let r = ctx.range(stmtStart, statementEnd())
        guard let id = mention(a, r) else { return }
        let value = text2(txt).text
        guard let index = actorIndex[id], index < actors.count else { return }
        let actor = actors[index]
        switch kw.kind {
        case .link:
            // addALink: label before '@' (Mermaid cuts one character early), link after.
            let s = menuText(value, true)
            let sep = s.firstIndex(of: ch("@")) ?? -1
            let label = MermaidLexing.jsTrim(SequenceParser.jsSlice(s, 0, sep - 1))
            let link = MermaidLexing.jsTrim(SequenceParser.jsSlice(s, sep + 1, s.count))
            actor.links.set(label, .str(link))
        case .links:
            let parsed = JsJson.parse(menuText(value, true)) { self.ctx.charge(1) }
            if ctx.stopped { return }
            if parsed.tooDeep { reportDeepJson(kw) }
            if let v = parsed.value { SequenceParser.insert(&actor.links, v) }
        case .properties:
            let parsed = JsJson.parse(menuText(value, false)) { self.ctx.charge(1) }
            if ctx.stopped { return }
            if parsed.tooDeep { reportDeepJson(kw) }
            if let v = parsed.value { SequenceParser.insert(&actor.properties, v) }
        default:
            // `details` reads an element of the page Mermaid renders in; there is none here.
            ctx.info(SequenceParser.ignoredDetails, "'details' reads its menu from the web page, so merfolk ignores it", kw.start, lastEnd)
        }
        endStatement(.click, false)
    }

    private func reportDeepJson(_ kw: SeqToken) {
        let what = kw.kind == .links ? "links" : "properties"
        ctx.warning(SequenceParser.deepJson, "This '\(what)' value is nested more than \(JsJson.maxDepth) levels deep, so merfolk ignores it", kw.start, lastEnd)
    }

    /// The text as Mermaid's sanitizeText leaves it (DOMPurify escapes `&`), then `&equals;` and `&amp;` put back for links.
    private func menuText(_ s: [UInt16], _ link: Bool) -> [UInt16] {
        if link { return SequenceParser.replace(SequenceParser.replace(s, "&equals;", "="), "&amp;", "&") }
        return SequenceParser.replace(s, "&", "&amp;")
    }

    /// Every `find` in `s` replaced by `with`, left to right without overlap (Kotlin's `replace`).
    private static func replace(_ s: [UInt16], _ find: String, _ with: String) -> [UInt16] {
        let f = Array(find.utf16)
        let w = Array(with.utf16)
        if f.isEmpty || s.count < f.count { return s }
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            if i + f.count <= s.count && Array(s[i..<(i + f.count)]) == f {
                out.append(contentsOf: w)
                i += f.count
            } else {
                out.append(s[i])
                i += 1
            }
        }
        return out
    }

    /// JavaScript's `slice(start, end)`.
    private static func jsSlice(_ s: [UInt16], _ start: Int, _ end: Int) -> [UInt16] {
        let n = s.count
        let a = start < 0 ? max(0, n + start) : min(start, n)
        let b = end < 0 ? max(0, n + end) : min(end, n)
        return a >= b ? [] : Array(s[a..<b])
    }

    /// `for (const key in value) target[key] = value[key]`.
    private static func insert(_ target: inout JsObject, _ value: JsValue) {
        switch value {
        case .obj(let o):
            for i in 0..<o.count { target.set(o.key(i), o.value(i)) }
        case .arr(let items):
            for i in 0..<items.count { target.set(Array(String(i).utf16), items[i]) }
        case .str(let units):
            for i in 0..<units.count { target.set(Array(String(i).utf16), .str([units[i]])) }
        default:
            break
        }
    }

    // MARK: blocks

    private func block(_ t: SeqToken) {
        take()
        guard let r = expect(.restOfLine, "the block's label") else { return }
        if !openFrame(t, true) { return }
        let kind: SequenceEventKind
        switch t.kind {
        case .loop: kind = .loopStart
        case .rect: kind = .rectStart
        case .opt: kind = .optStart
        case .alt: kind = .altStart
        case .par: kind = .parStart
        case .parOver: kind = .parOverStart
        case .critical: kind = .criticalStart
        default: kind = .breakStart
        }
        let msg = parseMessage(raw(r))
        events.append(Event(kind, nil, nil, msg.text, msg.wrap ?? config.wrap, ctx.range(t.start, r.end)))
        endStatement(.subgraph, true)
    }

    private func openFrame(_ t: SeqToken, _ isBlock: Bool) -> Bool {
        if isBlock && ctx.overLimit(blockDepth, ctx.limits.maxSubgraphDepth, .subgraphsTooDeep, "nested blocks", t.start, lastEnd) {
            return false
        }
        if ctx.overLimit(blockCount, ctx.limits.maxSubgraphs, .tooManySubgraphs, "blocks and boxes", t.start, lastEnd) { return false }
        blockCount += 1
        if isBlock { blockDepth += 1 }
        frames.append(Frame(kind: t.kind, start: events.count, range: ctx.range(t.start, lastEnd)))
        return true
    }

    private func divider(_ t: SeqToken) {
        let top = frames.last
        let wanted: SeqTok
        switch t.kind {
        case .else: wanted = .alt
        case .and: wanted = .par
        default: wanted = .critical
        }
        let ok = top.map { $0.kind == wanted || (wanted == .par && $0.kind == .parOver) } ?? false
        if !ok {
            let where_: String
            switch t.kind {
            case .else: where_ = "'else' only belongs in an 'alt' block"
            case .and: where_ = "'and' only belongs in a 'par' block"
            default: where_ = "'option' only belongs in a 'critical' block"
            }
            fail(t, where_)
            return
        }
        take()
        guard let r = expect(.restOfLine, "the label") else { return }
        let kind: SequenceEventKind
        switch t.kind {
        case .else: kind = .altElse
        case .and: kind = .parAnd
        default: kind = .criticalOption
        }
        let msg = parseMessage(raw(r))
        events.append(Event(kind, nil, nil, msg.text, msg.wrap ?? config.wrap, ctx.range(t.start, r.end)))
        endStatement(.divider, true)
    }

    private func end(_ t: SeqToken) {
        guard let f = frames.last else {
            fail(t, "'end' does not close a block or a box")
            return
        }
        take()
        frames.removeLast()
        closeFrame(f, ctx.range(t.start, t.end), false)
        endStatement(.end, true)
    }

    private func closeFrame(_ f: Frame, _ r: SourceRange, _ implicit: Bool) {
        if f.kind == .box {
            currentBox = nil
            return
        }
        blockDepth -= 1
        let kind: SequenceEventKind
        switch f.kind {
        case .loop: kind = .loopEnd
        case .rect: kind = .rectEnd
        case .opt: kind = .optEnd
        case .alt: kind = .altEnd
        case .par, .parOver: kind = .parEnd
        case .critical: kind = .criticalEnd
        default: kind = .breakEnd
        }
        let e = Event(kind, nil, nil, [], config.wrap, r)
        e.implicit = implicit
        events.append(e)
    }

    /// The end of the input inside blocks: an error in strict mode; lenient mode closes them, outermost first in the warnings.
    private func unclosed() {
        if frames.isEmpty { return }
        for f in frames {
            let what = blockName(f.kind)
            ctx.problemAt(.unterminated, "'\(what)' is not closed with 'end' before the end of the input", f.range)
            if ctx.stopped { return }
        }
        let at = ctx.range(ctx.virtualNewline, ctx.virtualNewline)
        while let f = frames.popLast() { closeFrame(f, at, true) }
    }

    private func blockName(_ k: SeqTok) -> String {
        switch k {
        case .box: return "box"
        case .loop: return "loop"
        case .rect: return "rect"
        case .opt: return "opt"
        case .alt: return "alt"
        case .par: return "par"
        case .parOver: return "par_over"
        case .critical: return "critical"
        default: return "break"
        }
    }

    // MARK: text

    private struct Message {
        let text: [UInt16]
        let wrap: Bool?
    }

    /// text2: `$1.trim().substring(1)`, then parseMessage.
    private func text2(_ t: SeqToken) -> Message {
        let s = trimmed(t)
        return parseMessage(s.isEmpty ? [] : Array(s[1...]))
    }

    /// SequenceDB.parseMessage: trimmed, with a leading `wrap:` or `nowrap:` (after an optional `:`) read and removed.
    private func parseMessage(_ s: [UInt16]) -> Message { extractWrap(MermaidLexing.jsTrim(s)) }

    private func extractWrap(_ raw: [UInt16]) -> Message {
        let s = MermaidLexing.jsTrim(raw)
        let p = s.first == ch(":") ? 1 : 0
        if SequenceParser.startsWith(s, "wrap:", p) { return Message(text: MermaidLexing.jsTrim(Array(s[(p + 5)...])), wrap: true) }
        if SequenceParser.startsWith(s, "nowrap:", p) { return Message(text: MermaidLexing.jsTrim(Array(s[(p + 7)...])), wrap: false) }
        return Message(text: s, wrap: nil)
    }

    private static func startsWith(_ s: [UInt16], _ word: String, _ at: Int) -> Bool {
        let w = Array(word.utf16)
        if at < 0 || at + w.count > s.count { return false }
        for k in 0..<w.count where s[at + k] != w[k] { return false }
        return true
    }

    // MARK: statements and problems

    private func expect(_ kind: SeqTok, _ what: String) -> SeqToken? {
        let t = peek()
        if t.kind == kind { return take() }
        if t.kind == .lexError {
            fail(t, "Unrecognized text \(describe(t))", .unrecognizedText)
        } else {
            fail(t, "Expected \(what); found \(describe(t))")
        }
        return nil
    }

    /// Records the statement from `stmtStart`. A statement that ends with a NEWLINE token ends after
    /// its first character; `takeNewline` also takes a NEWLINE token that follows (block lines, `end`,
    /// `title`). Complete when the source holds that character, or for one without, the character after.
    private func endStatement(_ kind: StatementKind, _ takeNewline: Bool) {
        let vn = ctx.virtualNewline
        if takeNewline && peek().kind == .newline && peek().start == lastEnd { take() }
        let endsWithNewline = lastNewlineStart >= stmtStart && lastNewlineEnd == lastEnd
        // An empty NEWLINE (after `participant A` when `as` does not follow) stands before a character of the source.
        let complete = endsWithNewline ? lastNewlineStart < vn : lastEnd < vn
        ctx.addStatement(stmtStart, statementEnd(), kind, complete)
    }

    /// A syntax problem at `t`: strict mode stops; lenient mode skips the statement to the next line.
    private func fail(_ t: SeqToken, _ message: String, _ code: DiagnosticCode = .unexpectedToken) {
        ctx.problem(code, message, t.start, max(t.end, min(t.start + 1, text.count)))
        if ctx.stopped { return }
        skipStatement(t)
    }

    /// A problem that drops the statement being read (participant data).
    private func problemAndSkip(_ code: DiagnosticCode, _ message: String, _ start: Int, _ end: Int) {
        ctx.problem(code, message, start, end)
        if ctx.stopped { return }
        ctx.addStatement(stmtStart, min(lastEnd, ctx.virtualNewline), .skipped, lastEnd < ctx.virtualNewline)
    }

    private func skipStatement(_ t: SeqToken) {
        // Resume after the first line break at or after the last token the statement took (a token
        // the statement had not taken may start lines later, past white space or a comment).
        var nl = min(max(lastEnd, stmtStart), t.start)
        while nl < text.count && char(nl) != ch("\n") { nl += 1 }
        let resume = nl < text.count ? nl + 1 : text.count
        buffer.removeAll()
        lexer.resetAt(resume)
        let end = min(resume, ctx.virtualNewline)
        ctx.addStatement(stmtStart, max(end, stmtStart), .skipped, nl < ctx.virtualNewline)
    }

    private func describe(_ t: SeqToken) -> String {
        switch t.kind {
        case .eof: return "the end of the input"
        case .newline: return t.end > t.start && char(t.start) == ch(";") ? "';'" : "the end of the line"
        default: return "'" + ctx.quote(MermaidLexing.jsTrim(raw(t))) + "'"
        }
    }

    // MARK: the model

    private func build() -> SequenceModel {
        var participants: [SequenceParticipant] = []
        participants.reserveCapacity(actors.count)
        for a in actors {
            var links: [SequenceLink] = []
            for i in 0..<a.links.count {
                if case .str(let v) = a.links.value(i) { links.append(SequenceLink(utf16String(a.links.key(i)), utf16String(v))) }
            }
            participants.append(SequenceParticipant(
                utf16String(a.id), utf16String(a.description), a.type, a.wrap, links, a.box?.index, created[a.id], destroyed[a.id], a.range,
                a.links, a.properties, a.prevActor.map { utf16String($0) }, a.nextActor.map { utf16String($0) }
            ))
        }
        var boxList: [SequenceBox] = []
        for b in boxes {
            boxList.append(SequenceBox(b.name.map { utf16String($0) }, utf16String(b.fill), b.wrap, b.actorKeys.map { utf16String($0) }, b.range))
        }
        var list: [SequenceEvent] = []
        list.reserveCapacity(events.count)
        for (i, e) in events.enumerated() {
            list.append(SequenceEvent(
                i, e.kind, e.from.map { utf16String($0) }, e.to.map { utf16String($0) }, e.text.map { utf16String($0) }, e.wrap, e.activate,
                e.placement, e.central, e.start, e.step, e.visible, e.range, implicit: e.implicit
            ))
        }
        return SequenceModel(participants, boxList, list, title, accTitle, accDescr, frontmatterTitle, config, sourceTheme)
    }

    private static let boxFunctions: [[UInt16]] = ["rgba", "rgb", "hsla", "hsl"].map { Array($0.utf16) }

    static let skippedText = DiagnosticCode.family("MF2101")
    static let inactiveParticipant = DiagnosticCode.family("MF1101")
    static let createExisting = DiagnosticCode.family("MF1102")
    static let createWithoutMessage = DiagnosticCode.family("MF1103")
    static let participantInTwoBoxes = DiagnosticCode.family("MF1104")
    static let invalidParticipantData = DiagnosticCode.family("MF1105")
    static let ignoredDetails = DiagnosticCode.family("MF2102")
    static let deepJson = DiagnosticCode.family("MF2103")

    static let codes: [DiagnosticCode] = [
        inactiveParticipant, createExisting, createWithoutMessage, participantInTwoBoxes, invalidParticipantData, skippedText, ignoredDetails,
        deepJson,
    ]
}
