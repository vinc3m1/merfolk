package com.makeramen.merfolk.core

// The sequence diagram parser: Mermaid 12.2.0's sequenceDiagram.jison grammar over [SequenceLexer]'s
// tokens, and what its SequenceDB does with each statement (sequenceDb.ts: addActor, addSignal,
// addNote, the links and properties statements, boxes, `create` and `destroy`). Internal. Port changes
// line by line to SequenceParser.swift.
//
// Mermaid parses the whole document and then applies it to its database, which throws for a few
// things the grammar allows (deactivating a participant that is not active, a created participant
// whose next message is not to it, a participant in two boxes). This parser applies each statement as
// it is read: strict mode rejects the same sources, lenient mode reports a warning and goes on.
// Blocks nest on an explicit stack, never by recursion.

internal class SequenceParser(private val ctx: ParseContext) {
    private val text = ctx.text
    private val lexer = SequenceLexer(text)
    private val buffer = ArrayList<SeqToken>()
    private val section = SequenceConfigSection()
    private var config = SequenceConfig.DEFAULT
    private var frontmatterTitle: String? = null
    private val sourceTheme = ArrayList<ThemeOverride>()

    // ---- Mermaid's SequenceDB ----

    private class Actor(val id: String, var range: SourceRange) {
        var name = id
        var description = id
        var wrap = false
        var type = "participant"
        var box: Box? = null
        var prevActor: String? = null
        var nextActor: String? = null
        var links = JsObject()
        var properties = JsObject()
    }

    private class Box(val name: String?, val fill: String, val wrap: Boolean, val range: SourceRange) {
        val actorKeys = ArrayList<String>()
        var index = 0
    }

    private class Event(
        val kind: SequenceEventKind,
        val from: String?,
        val to: String?,
        val text: String?,
        val wrap: Boolean,
        val range: SourceRange,
    ) {
        var activate = false
        var placement: SequenceNotePlacement? = null
        var central: SequenceEventKind? = null
        var start: Double? = null
        var step: Double? = null
        var visible = false
        var implicit = false
    }

    private val actors = ArrayList<Actor>()
    private val actorIndex = HashMap<String, Int>() // lookup only, never iterated
    private val boxes = ArrayList<Box>()
    private val events = ArrayList<Event>()
    private val created = HashMap<String, Int>() // lookup only, never iterated
    private val destroyed = HashMap<String, Int>() // lookup only, never iterated
    private var prevActor: String? = null
    private var currentBox: Box? = null
    private var lastCreated: String? = null
    private var lastDestroyed: String? = null
    private var messageCount = 0
    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null

    // ---- blocks ----

    private class Frame(val kind: SeqTok, val start: Int, val range: SourceRange)

    private val frames = ArrayList<Frame>()
    private var blockDepth = 0
    private var blockCount = 0

    // ---- the statement being read ----

    private var stmtStart = 0
    private var lastEnd = 0

    fun parse(): ParseResult {
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        if (reader != null) {
            config = section.config()
            frontmatterTitle = reader.title
            for (v in reader.themeVariables()) sourceTheme.add(ThemeOverride(v.name, v.value, v.range))
        }
        if (!header()) return ctx.result(null)
        statements()
        if (ctx.stopped && ctx.rejected) return ctx.result(null)
        return ctx.result(build())
    }

    // ---- tokens ----

    private fun peek(k: Int = 0): SeqToken {
        while (buffer.size <= k) buffer.add(lexer.next())
        return buffer[k]
    }

    private fun take(): SeqToken {
        val t = peek()
        buffer.removeAt(0)
        if (t.kind != SeqTok.EOF) lastEnd = t.end
        if (t.kind == SeqTok.NEWLINE) {
            lastNewlineStart = t.start
            lastNewlineEnd = t.end
        }
        return t
    }

    /**
     * Where the statement read so far ends: after the first character of the NEWLINE token it ended
     * with (a `\n` or `;`; an empty NEWLINE has none), else after its last token.
     */
    private fun statementEnd(): Int {
        if (lastNewlineStart >= stmtStart && lastNewlineEnd == lastEnd) {
            return minOf(lastNewlineStart + (if (lastNewlineEnd > lastNewlineStart) 1 else 0), ctx.virtualNewline)
        }
        return minOf(lastEnd, ctx.virtualNewline)
    }

    private fun raw(t: SeqToken): String = text.substring(t.start, minOf(t.end, text.length))

    private fun trimmed(t: SeqToken): String = MermaidLexing.jsTrim(raw(t))

    // ---- the header: start: NEWLINE* SD document ----

    private fun header(): Boolean {
        while (peek().kind == SeqTok.NEWLINE) take()
        val t = peek()
        if (t.kind != SeqTok.SD) {
            ctx.fatal(DiagnosticCode.UNEXPECTED_TOKEN, "Expected 'sequenceDiagram'; found ${describe(t)}", t.start, maxOf(t.end, t.start), true)
            return false
        }
        take()
        stmtStart = t.start
        endStatement(StatementKind.HEADER, true)
        return true
    }

    // ---- the document ----

    private fun statements() {
        while (!ctx.stopped) {
            if (!ctx.step(lexer.pos)) return
            val t = peek()
            stmtStart = t.start
            lastEnd = t.start
            lastNewlineStart = -1
            lastNewlineEnd = -1
            val box =frames.isNotEmpty() && frames[frames.size - 1].kind == SeqTok.BOX
            when (t.kind) {
                SeqTok.NEWLINE -> take()
                SeqTok.EOF -> {
                    unclosed()
                    return
                }
                SeqTok.INVALID -> {
                    if (box) {
                        fail(t, "Only participants can be declared inside a box; found ${describe(t)}")
                    } else {
                        take()
                        ctx.warning(SKIPPED_TEXT, "Mermaid skips '${ctx.quote(raw(t))}' here", t.start, t.end)
                        ctx.addStatement(t.start, t.end, StatementKind.SKIPPED, t.end <= ctx.virtualNewline)
                        // Complete with no separator: the next character may be one more.
                        ctx.holdIfLast(t.end)
                    }
                }
                SeqTok.END -> end(t)
                SeqTok.ELSE, SeqTok.AND, SeqTok.OPTION -> divider(t)
                SeqTok.PARTICIPANT, SeqTok.PARTICIPANT_ACTOR, SeqTok.DESTROY -> participantStatement(false)
                else -> if (box) {
                    fail(t, "Only participants can be declared inside a box; found ${describe(t)}")
                } else {
                    statement(t)
                }
            }
        }
    }

    private fun statement(t: SeqToken) {
        when (t.kind) {
            SeqTok.CREATE -> {
                take()
                val k = peek().kind
                if (k != SeqTok.PARTICIPANT && k != SeqTok.PARTICIPANT_ACTOR && k != SeqTok.DESTROY) {
                    fail(peek(), "Expected 'participant' or 'actor' after 'create'; found ${describe(peek())}")
                    return
                }
                participantStatement(true)
            }
            SeqTok.BOX -> box()
            SeqTok.AUTONUMBER -> autonumber()
            SeqTok.ACTIVATE, SeqTok.DEACTIVATE -> activation()
            SeqTok.NOTE -> note()
            SeqTok.LINKS, SeqTok.PROPERTIES, SeqTok.DETAILS -> menu()
            SeqTok.LINK -> {
                // `link` is an actor where a message's arrow follows it.
                val k = peek(1).kind
                if (k == SeqTok.ARROW || k == SeqTok.CENTRAL) signal() else menu()
            }
            SeqTok.TITLE, SeqTok.LEGACY_TITLE -> {
                take()
                val skip = if (t.kind == SeqTok.TITLE) 6 else 7
                title = text.substring(t.start + skip, t.end)
                endStatement(StatementKind.TITLE, true)
            }
            SeqTok.ACC_TITLE -> {
                take()
                val v = expect(SeqTok.ACC_TITLE_VALUE, "the accessibility title") ?: return
                accTitle = MermaidLexing.accTitle(trimmed(v))
                endStatement(StatementKind.ACCESSIBILITY, true)
            }
            SeqTok.ACC_DESCR -> {
                take()
                val v = expect(SeqTok.ACC_DESCR_VALUE, "the accessibility description") ?: return
                accDescr = MermaidLexing.accDescription(trimmed(v))
                endStatement(StatementKind.ACCESSIBILITY, true)
            }
            SeqTok.ACC_DESCR_MULTILINE_VALUE -> {
                take()
                accDescr = MermaidLexing.accDescription(trimmed(t))
                // The block's `}` is taken by the lexer; the statement ends after it.
                val closed = t.end < text.length && text[t.end] == '}'
                if (closed) lastEnd = t.end + 1
                ctx.addStatement(stmtStart, lastEnd, StatementKind.ACCESSIBILITY, closed && lastEnd <= ctx.virtualNewline)
            }
            SeqTok.LOOP, SeqTok.RECT, SeqTok.OPT, SeqTok.ALT, SeqTok.PAR, SeqTok.PAR_OVER, SeqTok.CRITICAL, SeqTok.BREAK -> block(t)
            SeqTok.ACTOR -> signal()
            SeqTok.LEX_ERROR -> fail(t, "Unrecognized text ${describe(t)}", DiagnosticCode.UNRECOGNIZED_TEXT)
            else -> fail(t, "Unexpected ${describe(t)}")
        }
    }

    // ---- participant_statement ----

    private fun participantStatement(create: Boolean) {
        val kw = take()
        val actor = expect(SeqTok.ACTOR, "a participant id") ?: return
        val id = trimmed(actor)
        if (kw.kind == SeqTok.DESTROY) {
            expect(SeqTok.NEWLINE, "the end of the line") ?: return
            val r = ctx.range(stmtStart, statementEnd())
            if (create) {
                applyCreate(id, null, null, null, actor, r)
            } else {
                lastDestroyed = id
                destroyed[id] = events.size
            }
            endStatement(StatementKind.DECLARATION, false)
            return
        }
        var metadata: String? = null
        var metaStart = 0
        var metaEnd = 0
        if (peek().kind == SeqTok.CONFIG_START) {
            metaStart = take().start
            val c = expect(SeqTok.CONFIG_CONTENT, "participant data") ?: return
            val close = expect(SeqTok.CONFIG_END, "'}'") ?: return
            metadata = MermaidLexing.jsTrim(raw(c))
            metaEnd = close.end
        }
        var description: Message? = null
        if (peek().kind == SeqTok.AS) {
            take()
            val r = expect(SeqTok.REST_OF_LINE, "an alias") ?: return
            description = parseMessage(raw(r))
        }
        expect(SeqTok.NEWLINE, "the end of the line") ?: return
        val draw = if (kw.kind == SeqTok.PARTICIPANT) "participant" else "actor"
        val r = ctx.range(stmtStart, statementEnd())
        var meta: Meta? = null
        if (metadata != null) {
            meta = readMetadata(metadata, metaStart, metaEnd) ?: return
        }
        if (create) {
            applyCreate(id, description, draw, meta, actor, r)
        } else {
            addActor(id, description, draw, meta, actor, r)
        }
        endStatement(StatementKind.DECLARATION, false)
    }

    /** What participant metadata gives: its `type` and `alias` as Mermaid reads them (`doc?.type`, `doc?.alias`). */
    private class Meta(val type: String?, val alias: String?)

    private fun readMetadata(metadata: String, start: Int, end: Int): Meta? {
        val outcome = ShapeDataYaml.load(metadata)
        val invalid = outcome.invalid
        if (invalid != null) {
            problemAndSkip(INVALID_PARTICIPANT_DATA, "Mermaid cannot read this participant data: $invalid", start, end)
            return null
        }
        val values = outcome.values
        if (values == null) {
            problemAndSkip(DiagnosticCode.UNSUPPORTED_SYNTAX, "Participant data with ${outcome.unsupported} is not supported yet", start, end)
            return null
        }
        var type: String? = null
        var alias: String? = null
        for ((k, v) in values) {
            if (k == "type") type = scalarText(v, "type", start, end) ?: if (v is YamlScalar.Null) null else return null
            if (k == "alias") {
                // `doc?.alias` is tested for truthiness and used as the text.
                if (v.truthy()) alias = scalarText(v, "alias", start, end) ?: return null
            }
        }
        return Meta(type, alias)
    }

    // A value as JavaScript's String() gives it, or null (and a problem) for one merfolk cannot write.
    private fun scalarText(v: YamlScalar, key: String, start: Int, end: Int): String? = when (v) {
        is YamlScalar.Text -> v.value
        is YamlScalar.Bool -> if (v.value) "true" else "false"
        is YamlScalar.Number -> v.text
        YamlScalar.Null -> null
        YamlScalar.OtherNumber -> {
            problemAndSkip(DiagnosticCode.UNSUPPORTED_SYNTAX, "Participant data with a value for '$key' that merfolk cannot read is not supported yet", start, end)
            null
        }
    }

    private fun applyCreate(id: String, description: Message?, draw: String?, meta: Meta?, at: SeqToken, r: SourceRange) {
        if (actorIndex.containsKey(id)) {
            ctx.problem(
                CREATE_EXISTING,
                "'${ctx.quote(id)}' is already a participant; Mermaid cannot create it again (use 'as' aliases)",
                at.start, at.end,
            )
            return
        }
        lastCreated = id
        if (!addActor(id, description, draw, meta, at, r)) return
        created[id] = events.size
    }

    /** Mermaid's addActor(id, id, description, type, metadata). False when it stopped the parse. */
    private fun addActor(id: String, description: Message?, draw: String?, meta: Meta?, at: SeqToken, r: SourceRange): Boolean {
        var desc = description
        var assignedBox = currentBox
        var type = meta?.type ?: draw
        if (meta?.alias != null && (desc == null || desc.text == id)) desc = Message(meta.alias, desc?.wrap)
        val oldIndex = actorIndex[id]
        val old = if (oldIndex == null) null else actors[oldIndex]
        if (old != null) {
            val cb = currentBox
            val ob = old.box
            if (cb != null && ob != null && cb !== ob) {
                ctx.problem(
                    PARTICIPANT_IN_TWO_BOXES,
                    "A participant can only be in one box: '${ctx.quote(old.name)}' is in '${ctx.quote(ob.name ?: "")}' and in '${ctx.quote(cb.name ?: "")}'",
                    at.start, at.end,
                )
                return !ctx.stopped
            }
            assignedBox = ob ?: cb
            old.box = assignedBox
            if (id == old.name && desc == null) return true
        }
        if (desc == null || type == null) desc = Message(id, null)
        val actor: Actor
        if (old == null) {
            if (ctx.overLimit(actors.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "participants", at.start, at.end)) return false
            actor = Actor(id, r)
            actorIndex[id] = actors.size
            actors.add(actor)
        } else {
            actor = old
        }
        actor.box = assignedBox
        actor.name = id
        actor.description = desc.text
        actor.wrap = desc.wrap ?: config.wrap
        actor.prevActor = prevActor
        actor.nextActor = null
        actor.links = JsObject()
        actor.properties = JsObject()
        actor.type = type ?: "participant"
        val p = prevActor
        if (p != null) {
            val pi = actorIndex[p]
            if (pi != null) actors[pi].nextActor = id
        }
        currentBox?.actorKeys?.add(id)
        prevActor = id
        return true
    }

    /** A participant a message, note or menu names (`{type: 'addParticipant', actor}`, no description). */
    private fun mention(t: SeqToken, r: SourceRange): String? {
        val id = actorText(t)
        if (!addActor(id, null, null, null, t, r)) return null
        return id
    }

    private fun actorText(t: SeqToken): String = if (t.kind == SeqTok.LINK) raw(t) else trimmed(t)

    private fun isActor(t: SeqToken): Boolean = t.kind == SeqTok.ACTOR || t.kind == SeqTok.LINK

    private fun expectActor(): SeqToken? {
        val t = peek()
        if (isActor(t)) return take()
        fail(t, "Expected a participant; found ${describe(t)}")
        return null
    }

    // ---- box ----

    private fun box() {
        val t = take()
        val r = expect(SeqTok.REST_OF_LINE, "the box's colour and title") ?: return
        if (!openFrame(t, false)) return
        val data = parseBoxData(raw(r))
        val b = Box(data.text, data.color, data.wrap ?: config.wrap, ctx.range(t.start, r.end))
        b.index = boxes.size
        boxes.add(b)
        currentBox = b
        endStatement(StatementKind.SUBGRAPH, true)
    }

    private class BoxData(val text: String?, val color: String, val wrap: Boolean?)

    /**
     * SequenceDB.parseBoxData: `/^((?:rgba?|hsla?)\s*\(.*\)|\w*)(.*)$/`, the first part kept as the
     * colour when CSS reads it as one ([SequenceColors.isCssColor]), else the whole text is the title.
     */
    private fun parseBoxData(str: String): BoxData {
        var color: String
        var title: String?
        // `.` does not match a line terminator, so the pattern fails on one.
        var lineTerminator = false
        for (c in str) {
            if (c == '\u2028' || c == '\u2029' || c == '\r' || c == '\n') lineTerminator = true
        }
        if (lineTerminator) {
            color = "transparent"
            title = null
        } else {
            var split = -1
            for (fn in BOX_FUNCTIONS) {
                if (split >= 0) break
                if (str.startsWith(fn)) {
                    var i = fn.length
                    while (i < str.length && CharClasses.isJsSpace(str[i])) i++
                    if (i < str.length && str[i] == '(') {
                        val close = str.lastIndexOf(')')
                        if (close > i) split = close + 1
                    }
                }
            }
            if (split < 0) {
                var i = 0
                while (i < str.length && CharClasses.isWord(str[i])) i++
                split = i
            }
            val first = str.substring(0, split)
            val rest = str.substring(split)
            color = if (first.isNotEmpty()) MermaidLexing.jsTrim(first) else "transparent"
            title = if (rest.isNotEmpty()) MermaidLexing.jsTrim(rest) else null
        }
        if (!SequenceColors.isCssColor(color)) {
            color = "transparent"
            title = MermaidLexing.jsTrim(str)
        }
        val m = if (title == null) null else extractWrap(title)
        val cleaned = m?.text
        return BoxData(if (cleaned.isNullOrEmpty()) null else cleaned, color, m?.wrap)
    }

    // ---- signal ----

    private fun signal() {
        val a = expectActor() ?: return
        var reverse = false
        if (peek().kind == SeqTok.CENTRAL) {
            take()
            reverse = true
        }
        val arrow = expect(SeqTok.ARROW, "an arrow such as '->>'") ?: return
        var modifier: SeqTok? = null
        val m = peek().kind
        if (m == SeqTok.CENTRAL || (!reverse && (m == SeqTok.PLUS || m == SeqTok.MINUS))) {
            take()
            modifier = m
        }
        val b = expectActor() ?: return
        val txt = expect(SeqTok.TXT, "':' and the message") ?: return
        expect(SeqTok.NEWLINE, "the end of the line") ?: return
        val r = ctx.range(stmtStart, statementEnd())
        val from = mention(a, r) ?: return
        val to = mention(b, r) ?: return
        val msg = text2(txt)
        val kind = arrow.arrow ?: SequenceEventKind.SOLID
        // The created or destroyed participant's message must come next.
        val lc = lastCreated
        val ld = lastDestroyed
        if (lc != null) {
            lastCreated = null
            if (to != lc) {
                ctx.problem(
                    CREATE_WITHOUT_MESSAGE,
                    "The created participant '${ctx.quote(lc)}' must receive the next message",
                    stmtStart, lastEnd,
                )
                if (ctx.stopped) return
            }
        } else if (ld != null) {
            lastDestroyed = null
            if (to != ld && from != ld) {
                ctx.problem(
                    CREATE_WITHOUT_MESSAGE,
                    "The destroyed participant '${ctx.quote(ld)}' must send or receive the next message",
                    stmtStart, lastEnd,
                )
                if (ctx.stopped) return
            }
        }
        if (ctx.overLimit(messageCount, ctx.limits.maxMessages, DiagnosticCode.TOO_MANY_MESSAGES, "messages", stmtStart, lastEnd)) return
        messageCount++
        val e = Event(kind, from, to, msg.text, msg.wrap ?: config.wrap, r)
        when {
            reverse && modifier == SeqTok.CENTRAL -> {
                e.activate = true
                e.central = SequenceEventKind.CENTRAL_CONNECTION_DUAL
            }
            reverse -> e.central = SequenceEventKind.CENTRAL_CONNECTION_REVERSE
            modifier == SeqTok.CENTRAL -> {
                e.activate = true
                e.central = SequenceEventKind.CENTRAL_CONNECTION
            }
            modifier == SeqTok.PLUS -> e.activate = true
        }
        events.add(e)
        when {
            reverse && modifier == SeqTok.CENTRAL -> {
                addMarker(SequenceEventKind.CENTRAL_CONNECTION, to, r)
                addMarker(SequenceEventKind.CENTRAL_CONNECTION_REVERSE, from, r)
            }
            reverse -> addMarker(SequenceEventKind.CENTRAL_CONNECTION_REVERSE, from, r)
            modifier == SeqTok.CENTRAL -> addMarker(SequenceEventKind.CENTRAL_CONNECTION, to, r)
            modifier == SeqTok.PLUS -> addMarker(SequenceEventKind.ACTIVE_START, to, r)
            modifier == SeqTok.MINUS -> {
                if (activationCount(from) < 1) {
                    ctx.problem(
                        INACTIVE_PARTICIPANT,
                        "'${ctx.quote(from)}' is not active, so it cannot be deactivated",
                        stmtStart, lastEnd,
                    )
                    if (ctx.stopped) return
                } else {
                    addMarker(SequenceEventKind.ACTIVE_END, from, r)
                }
            }
        }
        endStatement(StatementKind.MESSAGE, false)
    }

    private fun addMarker(kind: SequenceEventKind, actor: String?, r: SourceRange) {
        events.add(Event(kind, actor, null, "", config.wrap, r))
        if (actor != null && kind == SequenceEventKind.ACTIVE_START) active[actor] = (active[actor] ?: 0) + 1
        if (actor != null && kind == SequenceEventKind.ACTIVE_END) active[actor] = (active[actor] ?: 0) - 1
    }

    /** Each participant's activations started less those ended, kept as the markers are added (only they start or end one). */
    private val active = HashMap<String, Int>() // lookup only, never iterated

    /** SequenceDB.activationCount: activations started on [part] less those ended. */
    private fun activationCount(part: String): Int {
        if (part.isEmpty()) return 0
        return active[part] ?: 0
    }

    // ---- autonumber ----

    private fun autonumber() {
        take()
        val e = Event(SequenceEventKind.AUTONUMBER, null, null, null, false, SOURCE_START)
        val t = peek()
        when (t.kind) {
            SeqTok.NUM -> {
                take()
                e.start = raw(t).toDouble()
                e.visible = true
                e.step = 1.0
                if (peek().kind == SeqTok.NUM) e.step = raw(take()).toDouble()
            }
            SeqTok.OFF -> take()
            SeqTok.NEWLINE -> e.visible = true
            else -> {
                fail(t, "Expected a number, 'off' or the end of the line after 'autonumber'; found ${describe(t)}")
                return
            }
        }
        if (t.kind == SeqTok.NEWLINE) e.visible = true
        expect(SeqTok.NEWLINE, "the end of the line") ?: return
        val r = ctx.range(stmtStart, statementEnd())
        val ev = Event(SequenceEventKind.AUTONUMBER, null, null, null, false, r)
        ev.start = e.start
        ev.step = e.step
        ev.visible = e.visible
        events.add(ev)
        endStatement(StatementKind.SETTING, false)
    }

    // ---- activate / deactivate ----

    private fun activation() {
        val kw = take()
        val a = expect(SeqTok.ACTOR, "a participant id") ?: return
        expect(SeqTok.NEWLINE, "the end of the line") ?: return
        val id = trimmed(a)
        val r = ctx.range(stmtStart, statementEnd())
        if (kw.kind == SeqTok.ACTIVATE) {
            addMarker(SequenceEventKind.ACTIVE_START, id, r)
        } else if (activationCount(id) < 1) {
            ctx.problem(INACTIVE_PARTICIPANT, "'${ctx.quote(id)}' is not active, so it cannot be deactivated", a.start, a.end)
            if (ctx.stopped) return
        } else {
            addMarker(SequenceEventKind.ACTIVE_END, id, r)
        }
        endStatement(StatementKind.ACTIVATION, false)
    }

    // ---- note ----

    private fun note() {
        take()
        val p = peek()
        val placement: SequenceNotePlacement
        when (p.kind) {
            SeqTok.LEFT_OF -> placement = SequenceNotePlacement.LEFT_OF
            SeqTok.RIGHT_OF -> placement = SequenceNotePlacement.RIGHT_OF
            SeqTok.OVER -> placement = SequenceNotePlacement.OVER
            else -> {
                fail(p, "Expected 'left of', 'right of' or 'over' after 'note'; found ${describe(p)}")
                return
            }
        }
        take()
        val a = expectActor() ?: return
        var b: SeqToken? = null
        if (placement == SequenceNotePlacement.OVER && peek().kind == SeqTok.COMMA) {
            take()
            b = expectActor() ?: return
        }
        val txt = expect(SeqTok.TXT, "':' and the note") ?: return
        expect(SeqTok.NEWLINE, "the end of the line") ?: return
        val r = ctx.range(stmtStart, statementEnd())
        val first = mention(a, r) ?: return
        var second = first
        if (b != null) second = mention(b, r) ?: return
        if (ctx.overLimit(messageCount, ctx.limits.maxMessages, DiagnosticCode.TOO_MANY_MESSAGES, "messages", stmtStart, lastEnd)) return
        messageCount++
        val msg = text2(txt)
        val e = Event(SequenceEventKind.NOTE, first, second, msg.text, msg.wrap ?: config.wrap, r)
        e.placement = placement
        events.add(e)
        endStatement(StatementKind.NOTE, false)
    }

    // ---- links, link, properties, details ----

    private fun menu() {
        val kw = take()
        val a = expectActor() ?: return
        val txt = expect(SeqTok.TXT, "':' and the value") ?: return
        expect(SeqTok.NEWLINE, "the end of the line") ?: return
        val r = ctx.range(stmtStart, statementEnd())
        val id = mention(a, r) ?: return
        val value = text2(txt).text
        val actor = actors[actorIndex[id] ?: 0]
        when (kw.kind) {
            SeqTok.LINK -> {
                // addALink: label before '@' (Mermaid cuts one character early), link after.
                val s = menuText(value, true)
                val sep = s.indexOf('@')
                val label = MermaidLexing.jsTrim(jsSlice(s, 0, sep - 1))
                val link = MermaidLexing.jsTrim(jsSlice(s, sep + 1, s.length))
                actor.links.set(label, JsValue.Str(link))
            }
            SeqTok.LINKS -> {
                val parsed = JsJson.parse(menuText(value, true)) { ctx.charge(1) }
                if (ctx.stopped) return
                if (parsed.tooDeep) reportDeepJson(kw)
                parsed.value?.let { insert(actor.links, it) }
            }
            SeqTok.PROPERTIES -> {
                val parsed = JsJson.parse(menuText(value, false)) { ctx.charge(1) }
                if (ctx.stopped) return
                if (parsed.tooDeep) reportDeepJson(kw)
                parsed.value?.let { insert(actor.properties, it) }
            }
            else -> {
                // `details` reads an element of the page Mermaid renders in; there is none here.
                ctx.info(IGNORED_DETAILS, "'details' reads its menu from the web page, so merfolk ignores it", kw.start, lastEnd)
            }
        }
        endStatement(StatementKind.CLICK, false)
    }

    private fun reportDeepJson(kw: SeqToken) {
        val what = if (kw.kind == SeqTok.LINKS) "links" else "properties"
        ctx.warning(DEEP_JSON, "This '$what' value is nested more than ${JsJson.MAX_DEPTH} levels deep, so merfolk ignores it", kw.start, lastEnd)
    }

    /** The text as Mermaid's sanitizeText leaves it (DOMPurify escapes `&`), then `&equals;` and `&amp;` put back for links. */
    private fun menuText(s: String, link: Boolean): String {
        if (link) return s.replace("&equals;", "=").replace("&amp;", "&")
        return s.replace("&", "&amp;")
    }

    /** JavaScript's `slice(start, end)`. */
    private fun jsSlice(s: String, start: Int, end: Int): String {
        val n = s.length
        val a = if (start < 0) maxOf(0, n + start) else minOf(start, n)
        val b = if (end < 0) maxOf(0, n + end) else minOf(end, n)
        return if (a >= b) "" else s.substring(a, b)
    }

    /** `for (const key in value) target[key] = value[key]`. */
    private fun insert(target: JsObject, value: JsValue) {
        when (value) {
            is JsValue.Obj -> for (i in 0 until value.value.size) target.set(value.value.key(i), value.value.value(i))
            is JsValue.Arr -> for (i in value.items.indices) target.set(i.toString(), value.items[i])
            is JsValue.Str -> for (i in value.value.indices) target.set(i.toString(), JsValue.Str(value.value[i].toString()))
            else -> {}
        }
    }

    // ---- blocks ----

    private fun block(t: SeqToken) {
        take()
        val r = expect(SeqTok.REST_OF_LINE, "the block's label") ?: return
        if (!openFrame(t, true)) return
        val kind = when (t.kind) {
            SeqTok.LOOP -> SequenceEventKind.LOOP_START
            SeqTok.RECT -> SequenceEventKind.RECT_START
            SeqTok.OPT -> SequenceEventKind.OPT_START
            SeqTok.ALT -> SequenceEventKind.ALT_START
            SeqTok.PAR -> SequenceEventKind.PAR_START
            SeqTok.PAR_OVER -> SequenceEventKind.PAR_OVER_START
            SeqTok.CRITICAL -> SequenceEventKind.CRITICAL_START
            else -> SequenceEventKind.BREAK_START
        }
        val msg = parseMessage(raw(r))
        events.add(Event(kind, null, null, msg.text, msg.wrap ?: config.wrap, ctx.range(t.start, r.end)))
        endStatement(StatementKind.SUBGRAPH, true)
    }

    private fun openFrame(t: SeqToken, isBlock: Boolean): Boolean {
        if (isBlock && ctx.overLimit(blockDepth, ctx.limits.maxSubgraphDepth, DiagnosticCode.SUBGRAPHS_TOO_DEEP, "nested blocks", t.start, lastEnd)) {
            return false
        }
        if (ctx.overLimit(blockCount, ctx.limits.maxSubgraphs, DiagnosticCode.TOO_MANY_SUBGRAPHS, "blocks and boxes", t.start, lastEnd)) return false
        blockCount++
        if (isBlock) blockDepth++
        frames.add(Frame(t.kind, events.size, ctx.range(t.start, lastEnd)))
        return true
    }

    private fun divider(t: SeqToken) {
        val top = if (frames.isEmpty()) null else frames[frames.size - 1]
        val wanted = when (t.kind) {
            SeqTok.ELSE -> SeqTok.ALT
            SeqTok.AND -> SeqTok.PAR
            else -> SeqTok.CRITICAL
        }
        val ok = top != null && (top.kind == wanted || (wanted == SeqTok.PAR && top.kind == SeqTok.PAR_OVER))
        if (!ok) {
            val where = when (t.kind) {
                SeqTok.ELSE -> "'else' only belongs in an 'alt' block"
                SeqTok.AND -> "'and' only belongs in a 'par' block"
                else -> "'option' only belongs in a 'critical' block"
            }
            fail(t, where)
            return
        }
        take()
        val r = expect(SeqTok.REST_OF_LINE, "the label") ?: return
        val kind = when (t.kind) {
            SeqTok.ELSE -> SequenceEventKind.ALT_ELSE
            SeqTok.AND -> SequenceEventKind.PAR_AND
            else -> SequenceEventKind.CRITICAL_OPTION
        }
        val msg = parseMessage(raw(r))
        events.add(Event(kind, null, null, msg.text, msg.wrap ?: config.wrap, ctx.range(t.start, r.end)))
        endStatement(StatementKind.DIVIDER, true)
    }

    private fun end(t: SeqToken) {
        if (frames.isEmpty()) {
            fail(t, "'end' does not close a block or a box")
            return
        }
        take()
        val f = frames.removeAt(frames.size - 1)
        closeFrame(f, ctx.range(t.start, t.end), false)
        endStatement(StatementKind.END, true)
    }

    private fun closeFrame(f: Frame, r: SourceRange, implicit: Boolean) {
        if (f.kind == SeqTok.BOX) {
            currentBox = null
            return
        }
        blockDepth--
        val kind = when (f.kind) {
            SeqTok.LOOP -> SequenceEventKind.LOOP_END
            SeqTok.RECT -> SequenceEventKind.RECT_END
            SeqTok.OPT -> SequenceEventKind.OPT_END
            SeqTok.ALT -> SequenceEventKind.ALT_END
            SeqTok.PAR, SeqTok.PAR_OVER -> SequenceEventKind.PAR_END
            SeqTok.CRITICAL -> SequenceEventKind.CRITICAL_END
            else -> SequenceEventKind.BREAK_END
        }
        val e = Event(kind, null, null, "", config.wrap, r)
        e.implicit = implicit
        events.add(e)
    }

    /** The end of the input inside blocks: an error in strict mode; lenient mode closes them, outermost first in the warnings. */
    private fun unclosed() {
        if (frames.isEmpty()) return
        for (f in frames) {
            val what = blockName(f.kind)
            ctx.problemAt(DiagnosticCode.UNTERMINATED, "'$what' is not closed with 'end' before the end of the input", f.range)
            if (ctx.stopped) return
        }
        val at = ctx.range(ctx.virtualNewline, ctx.virtualNewline)
        while (frames.isNotEmpty()) closeFrame(frames.removeAt(frames.size - 1), at, true)
    }

    private fun blockName(k: SeqTok): String = when (k) {
        SeqTok.BOX -> "box"
        SeqTok.LOOP -> "loop"
        SeqTok.RECT -> "rect"
        SeqTok.OPT -> "opt"
        SeqTok.ALT -> "alt"
        SeqTok.PAR -> "par"
        SeqTok.PAR_OVER -> "par_over"
        SeqTok.CRITICAL -> "critical"
        else -> "break"
    }

    // ---- text ----

    private class Message(val text: String, val wrap: Boolean?)

    /** text2: `$1.trim().substring(1)`, then parseMessage. */
    private fun text2(t: SeqToken): Message = parseMessage(trimmed(t).substring(1))

    /** SequenceDB.parseMessage: trimmed, with a leading `wrap:` or `nowrap:` (after an optional `:`) read and removed. */
    private fun parseMessage(s: String): Message = extractWrap(MermaidLexing.jsTrim(s))

    private fun extractWrap(raw: String): Message {
        val s = MermaidLexing.jsTrim(raw)
        val p = if (s.startsWith(":")) 1 else 0
        return when {
            s.startsWith("wrap:", p) -> Message(MermaidLexing.jsTrim(s.substring(p + 5)), true)
            s.startsWith("nowrap:", p) -> Message(MermaidLexing.jsTrim(s.substring(p + 7)), false)
            else -> Message(s, null)
        }
    }

    // ---- statements and problems ----

    private fun expect(kind: SeqTok, what: String): SeqToken? {
        val t = peek()
        if (t.kind == kind) return take()
        if (t.kind == SeqTok.LEX_ERROR) {
            fail(t, "Unrecognized text ${describe(t)}", DiagnosticCode.UNRECOGNIZED_TEXT)
        } else {
            fail(t, "Expected $what; found ${describe(t)}")
        }
        return null
    }

    /**
     * Records the statement from [stmtStart]. A statement that ends with a NEWLINE token ends after
     * its first character; [takeNewline] also takes a NEWLINE token that follows (block lines, `end`,
     * `title`). Complete when the source holds that character, or for one without, the character after.
     */
    private fun endStatement(kind: StatementKind, takeNewline: Boolean) {
        val vn = ctx.virtualNewline
        if (takeNewline && peek().kind == SeqTok.NEWLINE && peek().start == lastEnd) take()
        val endsWithNewline = lastNewlineStart >= stmtStart && lastNewlineEnd == lastEnd
        // An empty NEWLINE (after `participant A` when `as` does not follow) stands before a character of the source.
        val complete = if (endsWithNewline) lastNewlineStart < vn else lastEnd < vn
        ctx.addStatement(stmtStart, statementEnd(), kind, complete)
    }

    private var lastNewlineStart = -1
    private var lastNewlineEnd = -1

    /** A syntax problem at [t]: strict mode stops; lenient mode skips the statement to the next line. */
    private fun fail(t: SeqToken, message: String, code: DiagnosticCode = DiagnosticCode.UNEXPECTED_TOKEN) {
        ctx.problem(code, message, t.start, maxOf(t.end, minOf(t.start + 1, text.length)))
        if (ctx.stopped) return
        skipStatement(t)
    }

    /** A problem that drops the statement being read (participant data). */
    private fun problemAndSkip(code: DiagnosticCode, message: String, start: Int, end: Int) {
        ctx.problem(code, message, start, end)
        if (ctx.stopped) return
        ctx.addStatement(stmtStart, minOf(lastEnd, ctx.virtualNewline), StatementKind.SKIPPED, lastEnd < ctx.virtualNewline)
    }

    private fun skipStatement(t: SeqToken) {
        // Resume after the first line break at or after the last token the statement took (a token
        // the statement had not taken may start lines later, past white space or a comment).
        var nl = minOf(maxOf(lastEnd, stmtStart), t.start)
        while (nl < text.length && text[nl] != '\n') nl++
        val resume = if (nl < text.length) nl + 1 else text.length
        buffer.clear()
        lexer.resetAt(resume)
        val end = minOf(resume, ctx.virtualNewline)
        ctx.addStatement(stmtStart, maxOf(end, stmtStart), StatementKind.SKIPPED, nl < ctx.virtualNewline)
    }

    private fun describe(t: SeqToken): String = when (t.kind) {
        SeqTok.EOF -> "the end of the input"
        SeqTok.NEWLINE -> if (t.end > t.start && text[t.start] == ';') "';'" else "the end of the line"
        else -> "'" + ctx.quote(MermaidLexing.jsTrim(raw(t))) + "'"
    }

    // ---- the model ----

    private fun build(): SequenceModel {
        val participants = ArrayList<SequenceParticipant>(actors.size)
        for (a in actors) {
            val links = ArrayList<SequenceLink>()
            for (i in 0 until a.links.size) {
                val v = a.links.value(i)
                if (v is JsValue.Str) links.add(SequenceLink(a.links.key(i), v.value))
            }
            participants.add(
                SequenceParticipant(
                    a.id, a.description, a.type, a.wrap, links, a.box?.index, created[a.id], destroyed[a.id], a.range,
                    a.links, a.properties, a.prevActor, a.nextActor,
                ),
            )
        }
        val boxList = ArrayList<SequenceBox>(boxes.size)
        for (b in boxes) boxList.add(SequenceBox(b.name, b.fill, b.wrap, ArrayList(b.actorKeys), b.range))
        val list = ArrayList<SequenceEvent>(events.size)
        for (i in events.indices) {
            val e = events[i]
            list.add(
                SequenceEvent(
                    i, e.kind, e.from, e.to, e.text, e.wrap, e.activate, e.placement, e.central, e.start, e.step, e.visible,
                    e.range, e.implicit,
                ),
            )
        }
        return SequenceModel(participants, boxList, list, title, accTitle, accDescr, frontmatterTitle, config, sourceTheme)
    }

    companion object {
        private val BOX_FUNCTIONS = arrayOf("rgba", "rgb", "hsla", "hsl")
        private val SOURCE_START = SourceRange(0, 0, 1, 1, 1, 1)

        val SKIPPED_TEXT: DiagnosticCode = DiagnosticCode.family("MF2101")
        val INACTIVE_PARTICIPANT: DiagnosticCode = DiagnosticCode.family("MF1101")
        val CREATE_EXISTING: DiagnosticCode = DiagnosticCode.family("MF1102")
        val CREATE_WITHOUT_MESSAGE: DiagnosticCode = DiagnosticCode.family("MF1103")
        val PARTICIPANT_IN_TWO_BOXES: DiagnosticCode = DiagnosticCode.family("MF1104")
        val INVALID_PARTICIPANT_DATA: DiagnosticCode = DiagnosticCode.family("MF1105")
        val IGNORED_DETAILS: DiagnosticCode = DiagnosticCode.family("MF2102")
        val DEEP_JSON: DiagnosticCode = DiagnosticCode.family("MF2103")

        val CODES: List<DiagnosticCode> = listOf(
            INACTIVE_PARTICIPANT, CREATE_EXISTING, CREATE_WITHOUT_MESSAGE, PARTICIPANT_IN_TWO_BOXES, INVALID_PARTICIPANT_DATA,
            SKIPPED_TEXT, IGNORED_DETAILS, DEEP_JSON,
        )
    }
}

