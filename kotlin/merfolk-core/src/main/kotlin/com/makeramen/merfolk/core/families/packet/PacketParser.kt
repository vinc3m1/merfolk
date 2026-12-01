package com.makeramen.merfolk.core

// The packet diagram lexer and parser: internal. Port changes line by line to PacketParser.swift.
//
// Mermaid 12.2.0 parses packet diagrams with a Langium grammar (packages/parser/src/language/packet/
// packet.langium and common/common.langium) and fills PacketDB from the tree (diagrams/packet/
// parser.ts, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md). Mermaid
// rejects the source on any lexer or parser error, and populate then throws on a field that is not
// contiguous, ends before it starts or has no bits, so strict mode stops at the first problem.
//
// The lexer is Chevrotain's as Langium builds it (the token table checked against Mermaid's
// generated lexer, as Pele's obsidianmd/pele@3a2f075 src/diagrams/packet/parser.ts lists it, MIT):
// white space, then `packet-beta` (no word boundary), `packet` (followed by white space, `%%` or the
// end), `-` (unless a hidden YAML block starts there), `+`, `:`, ACC_DESCR, ACC_TITLE, TITLE, INT
// (`0|[1-9][0-9]*(?!\.)`), STRING, NEWLINE, and the hidden YAML, DIRECTIVE and comment rules. Where
// none matches, characters are skipped until one does, and that run is a lexer error.
//
// The grammar: line breaks, the header, then any number of line breaks, `title`, `accTitle` and
// `accDescr` statements and fields (`start-end: "label"`, `start: "label"`, `+bits: "label"`), each
// followed by a line break or the end. A statement may follow the header on its line.

import kotlin.math.floor

internal class PacketParser(private val ctx: ParseContext) {
    private val text: String = MermaidLexing.attributeQuotes(ctx.text)
    private val n = text.length
    private val t = LangiumTerminals(text, ctx.virtualNewline)

    private var kind = EOF
    private var tokStart = 0
    private var tokEnd = 0
    private var pos = 0
    private var prevEnd = 0
    private var errorWhy = LangiumTerminals.PLAIN

    // The tree, as Langium builds it: the fields in order, with their statements' ranges.
    private val starts = ArrayList<Double?>()
    private val ends = ArrayList<Double?>()
    private val bitCounts = ArrayList<Double?>()
    private val labels = ArrayList<String>()
    private val fieldStarts = ArrayList<Int>()
    private val fieldEnds = ArrayList<Int>()
    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null

    fun parse(): ParseResult {
        val section = PacketConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        advance()
        while (kind == NEWLINE) advance()
        header()
        while (!ctx.stopped) {
            if (!ctx.step(tokStart)) break
            when (kind) {
                NEWLINE -> advance()
                EOF -> break
                TITLE, ACC_TITLE, ACC_DESCR -> textStatement()
                INT, PLUS -> field()
                else -> {
                    val s = tokStart
                    problem(statementMessage())
                    skip(s)
                }
            }
        }
        ctx.holdFrom(t.heldFrom)
        if (ctx.rejected) return ctx.result(null)
        val model = populate(reader, section) ?: return ctx.result(null)
        return ctx.result(model)
    }

    // ---- Statements ----

    private fun header() {
        val s = tokStart
        if (kind != PACKET && kind != PACKET_BETA) {
            problem("Expected 'packet' or 'packet-beta', found ${describe()}")
            if (ctx.stopped) return
            skip(s)
            return
        }
        advance()
        if (kind == NEWLINE) {
            val real = tokStart < ctx.virtualNewline
            val e = tokEnd
            advance()
            addStatement(s, e, StatementKind.HEADER, real)
        } else {
            // A statement on the header's line (`packet 0-7: "a"`), or the end.
            addStatement(s, prevEnd, StatementKind.HEADER, kind != EOF)
        }
    }

    /** `title`, `accTitle` or `accDescr`, then a line break or the end. */
    private fun textStatement() {
        val s = tokStart
        val k = kind
        val value = when (k) {
            TITLE -> t.titleValue(tokStart, tokEnd)
            ACC_TITLE -> t.accTitleValue(tokStart, tokEnd)
            else -> t.accDescrValue(tokStart, tokEnd)
        }
        advance()
        val what = when (k) {
            TITLE -> "the title"
            ACC_TITLE -> "the accessibility title"
            else -> "the accessibility description"
        }
        if (!lineEnd(s, if (k == TITLE) StatementKind.TITLE else StatementKind.ACCESSIBILITY, what)) return
        // Langium keeps the last value; populateCommonDb sets only a non-empty one.
        val v = if (value.isEmpty()) null else value
        when (k) {
            TITLE -> title = v
            ACC_TITLE -> accTitle = v
            else -> accDescr = v
        }
    }

    /** `start-end: "label"`, `start: "label"` or `+bits: "label"`, then a line break or the end. */
    private fun field() {
        val s = tokStart
        var start: Double? = null
        var end: Double? = null
        var bits: Double? = null
        if (kind == PLUS) {
            advance()
            if (kind != INT) {
                problem("Expected a number of bits after '+', found ${describe()}")
                skip(s)
                return
            }
            bits = number()
            advance()
        } else {
            start = number()
            advance()
            if (kind == DASH) {
                advance()
                if (kind != INT) {
                    problem("Expected the last bit after '-', found ${describe()}")
                    skip(s)
                    return
                }
                end = number()
                advance()
            }
        }
        if (kind != COLON) {
            problem("Expected ':' after the bits, found ${describe()}")
            skip(s)
            return
        }
        advance()
        if (kind != STRING) {
            problem("Expected a quoted label after ':', found ${describe()}")
            skip(s)
            return
        }
        val label = t.stringValue(tokStart, tokEnd)
        val labelEnd = tokEnd
        advance()
        if (!lineEnd(s, StatementKind.DECLARATION, "the field")) return
        starts.add(start)
        ends.add(end)
        bitCounts.add(bits)
        labels.add(label)
        fieldStarts.add(s)
        fieldEnds.add(labelEnd)
    }

    /** INT's value: JavaScript's Number() of the digits, as Langium converts it. */
    private fun number(): Double = text.substring(tokStart, tokEnd).toDouble()

    /**
     * The line break (or the end) after a statement that began at [s]: its span, as [statementKind].
     * False, with the problem reported and the statement skipped, when something else follows.
     */
    private fun lineEnd(s: Int, statementKind: StatementKind, what: String): Boolean {
        if (kind == NEWLINE) {
            val real = tokStart < ctx.virtualNewline
            val e = tokEnd
            advance()
            addStatement(s, e, statementKind, real)
            return true
        }
        if (kind == EOF) {
            addStatement(s, prevEnd, statementKind, false)
            return true
        }
        problem("Expected a line break after $what, found ${describe()}")
        skip(s)
        return false
    }

    private fun statementMessage(): String = when (kind) {
        PACKET, PACKET_BETA -> "'${text.substring(tokStart, tokEnd)}' only belongs at the start"
        else -> "Expected a field such as 0-15: \"label\", a title or an accessibility statement, found ${describe()}"
    }

    /** A statement span, held incomplete after a `%%{` or `---` that may still hide what follows. */
    private fun addStatement(s: Int, e: Int, statementKind: StatementKind, complete: Boolean) {
        ctx.addStatement(s, e, statementKind, complete && (t.heldFrom < 0 || e <= t.heldFrom))
    }

    // ---- PacketDB ----

    /**
     * Mermaid's populate: each field checked (an end before its start, a start that does not follow
     * the last bit, no bits), then cut into pieces at each row's end and packed into rows of
     * `bitsPerRow` bits, at most 10,000 rows. Null when strict mode rejects a field.
     */
    private fun populate(reader: ConfigReader?, section: PacketConfigSection): PacketModel? {
        val bitsPerRow = (section.bitsPerRow ?: PacketModel.DEFAULT_BITS_PER_ROW).toDouble()
        val fields = ArrayList<PacketField>()
        val rows = ArrayList<List<PacketBlock>>()
        var word = ArrayList<PacketBlock>()
        var lastBit = -1.0
        var row = 1.0
        var pieces = 0
        for (k in labels.indices) {
            if (!ctx.charge(1)) return null
            val s = fieldStarts[k]
            val e = fieldEnds[k]
            var start = starts[k]
            var end = ends[k]
            var bits = bitCounts[k]
            val label = labels[k]
            if (start != null && end != null && end < start) {
                ctx.problem(
                    INVALID_FIELD,
                    "Packet block ${JsNumber.string(start)} - ${JsNumber.string(end)} is invalid. End must be greater than start.",
                    s, e,
                )
                if (ctx.stopped) return null
                continue
            }
            if (start == null) start = lastBit + 1.0
            if (start != lastBit + 1.0) {
                ctx.problem(
                    INVALID_FIELD,
                    "Packet block ${JsNumber.string(start)} - ${JsNumber.string(end ?: start)} is not contiguous. " +
                        "It should start from ${JsNumber.string(lastBit + 1.0)}.",
                    s, e,
                )
                if (ctx.stopped) return null
                continue
            }
            if (bits == 0.0) {
                ctx.problem(INVALID_FIELD, "Packet block ${JsNumber.string(start)} is invalid. Cannot have a zero bit field.", s, e)
                if (ctx.stopped) return null
                continue
            }
            if (end == null) end = start + (bits ?: 1.0) - 1.0
            if (bits == null) bits = end - start + 1.0
            lastBit = end
            val index = fields.size
            fields.add(PacketField(start, end, label, "field:$index", ctx.range(s, e)))
            // getNextFittingBlock, piece by piece.
            var pStart: Double = start
            var pEnd: Double = end
            var pBits: Double = bits
            while (word.size.toDouble() <= bitsPerRow + 1.0 && rows.size < MAX_ROWS) {
                if (ctx.overLimit(pieces, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "packet fields and pieces", s, e)) return null
                if (!ctx.charge(1)) return null
                pieces++
                if (pEnd + 1.0 <= row * bitsPerRow) {
                    word.add(PacketBlock(pStart, pEnd, pBits, label, index))
                    if (pEnd + 1.0 == row * bitsPerRow) {
                        rows.add(word)
                        word = ArrayList()
                        row += 1.0
                    }
                    break
                }
                val rowEnd = row * bitsPerRow - 1.0
                val rowStart = row * bitsPerRow
                word.add(PacketBlock(pStart, rowEnd, rowEnd - pStart, label, index))
                if (rowEnd + 1.0 == row * bitsPerRow) {
                    rows.add(word)
                    word = ArrayList()
                    row += 1.0
                }
                val nextEnd = pEnd
                pStart = rowStart
                pEnd = nextEnd
                pBits = nextEnd - rowStart
            }
        }
        if (word.isNotEmpty()) rows.add(word)
        val fmTitle = reader?.title
        return PacketModel(
            fields, rows, title, accTitle, accDescr, if (fmTitle.isNullOrEmpty()) null else fmTitle,
            section.bitsPerRow ?: PacketModel.DEFAULT_BITS_PER_ROW, section.bitWidth ?: PacketModel.DEFAULT_BIT_WIDTH,
            section.rowHeight ?: PacketModel.DEFAULT_ROW_HEIGHT, section.paddingX ?: PacketModel.DEFAULT_PADDING,
            section.paddingY ?: PacketModel.DEFAULT_PADDING, section.showBits ?: true, section.descending ?: false,
            reader?.themeVariables() ?: emptyList(),
        )
    }

    // ---- Problems ----

    /** The problem at the current token: a lexer error as such, otherwise [message]. */
    private fun problem(message: String) {
        if (kind == ERROR) {
            when (errorWhy) {
                LangiumTerminals.UNCLOSED_DOUBLE ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with '\"'", tokStart, tokStart + 1)
                LangiumTerminals.UNCLOSED_SINGLE ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with \"'\"", tokStart, tokStart + 1)
                LangiumTerminals.UNCLOSED_DESCRIPTION ->
                    ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", tokStart, tokEnd)
                else -> ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe()}", tokStart, tokEnd)
            }
            return
        }
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, tokStart, tokEnd)
    }

    /**
     * Lenient mode's skip over a statement that began at [s] and failed at the current token: through
     * the next line break, recorded as skipped. It is incomplete when the input ended first or an
     * unterminated quote or block made it fail: more text may mend it.
     */
    private fun skip(s: Int) {
        if (ctx.stopped) return
        var cutShort = false
        while (kind != NEWLINE && kind != EOF) {
            if (kind == ERROR && errorWhy != LangiumTerminals.PLAIN) cutShort = true
            advance()
        }
        if (kind == NEWLINE) {
            val e = tokEnd
            val real = tokStart < ctx.virtualNewline
            advance()
            addStatement(s, e, StatementKind.SKIPPED, real && !cutShort)
        } else {
            addStatement(s, prevEnd, StatementKind.SKIPPED, false)
        }
    }

    private fun describe(): String = when (kind) {
        NEWLINE -> "a line break"
        EOF -> "the end of the input"
        else -> "'" + ctx.quote(text.substring(tokStart, tokEnd)) + "'"
    }

    // ---- Lexer ----

    /** Reads the next visible token into [kind], [tokStart] and [tokEnd], skipping hidden ones. */
    private fun advance() {
        prevEnd = tokEnd
        while (true) {
            if (pos >= n) {
                kind = EOF
                tokStart = n
                tokEnd = n
                return
            }
            val m = match(pos)
            if (m.matched) {
                if (matched == HIDDEN) {
                    pos = m.end
                    continue
                }
                kind = matched
                tokStart = pos
                tokEnd = m.end
                pos = m.end
                return
            }
            // A lexer error: skip characters until some rule matches again.
            val s = pos
            errorWhy = m.failure
            var p = pos + 1
            while (p < n && !match(p).matched) p++
            kind = ERROR
            tokStart = s
            tokEnd = p
            pos = p
            return
        }
    }

    /** What [match] matched: a token kind or [HIDDEN]. */
    private var matched = EOF

    /**
     * The end of the first rule that matches at [p] (its kind in [matched]), or why none does: the
     * reason of the last matcher tried that gave one (LangiumTerminals' rule).
     */
    private fun match(p: Int): TerminalMatch {
        var failed = TerminalMatch.NO_MATCH
        val c = text[p]
        if (c == ' ' || c == '\t') {
            matched = HIDDEN
            return TerminalMatch(t.whitespaceEnd(p))
        }
        if (c == '\n' || c == '\r') {
            val e = t.newlineEnd(p)
            if (e >= 0) {
                matched = NEWLINE
                return TerminalMatch(e)
            }
        }
        if (c == 'p') {
            if (MermaidSource.startsWith(text, PACKET_BETA_WORD, p)) {
                matched = PACKET_BETA
                return TerminalMatch(p + PACKET_BETA_WORD.length)
            }
            if (t.keywordAt(PACKET_WORD, p)) {
                matched = PACKET
                return TerminalMatch(p + PACKET_WORD.length)
            }
        }
        if (c == '-') {
            // `-`, unless the hidden YAML rule (its longer alternative) matches more.
            val y = t.yamlEnd(p)
            matched = if (y > p + 1) HIDDEN else DASH
            return TerminalMatch(if (y > p + 1) y else p + 1)
        }
        if (c == '+') {
            matched = PLUS
            return TerminalMatch(p + 1)
        }
        if (c == ':') {
            matched = COLON
            return TerminalMatch(p + 1)
        }
        if (c == 'a') {
            val d = t.accDescrEnd(p)
            if (d.matched) {
                matched = ACC_DESCR
                return d
            }
            failed = d
            val e = t.accTitleEnd(p)
            if (e >= 0) {
                matched = ACC_TITLE
                return TerminalMatch(e)
            }
        }
        if (c == 't') {
            val e = t.titleEnd(p)
            if (e >= 0) {
                matched = TITLE
                return TerminalMatch(e)
            }
        }
        if (c in '0'..'9') {
            val e = intEnd(p)
            if (e >= 0) {
                matched = INT
                return TerminalMatch(e)
            }
        }
        if (c == '"' || c == '\'') {
            val e = t.stringEnd(p)
            if (e.matched) {
                matched = STRING
                return e
            }
            failed = e
        }
        if (c == '%') {
            val e = t.commentEnd(p)
            if (e >= 0) {
                matched = HIDDEN
                return TerminalMatch(e)
            }
        }
        return failed
    }

    /** INT, `0|[1-9][0-9]*(?!\.)`, with a regular expression's backtracking: `12.` reads `1`. */
    private fun intEnd(p: Int): Int {
        if (text[p] == '0') return p + 1
        var e = p
        while (e < n && text[e] in '0'..'9') e++
        if (e < n && text[e] == '.') return if (e - p >= 2) e - 1 else -1
        return e
    }

    internal companion object {
        /**
         * A field Mermaid's populate throws on: its end before its start, its start not right after
         * the last bit, or no bits (`+0`).
         */
        val INVALID_FIELD: DiagnosticCode get() = DiagnosticCode.family("MF1741")

        /** Mermaid's maxPacketSize: populate packs at most this many rows. */
        private const val MAX_ROWS = 10_000

        private const val EOF = 0
        private const val NEWLINE = 1
        private const val PACKET_BETA = 2
        private const val PACKET = 3
        private const val DASH = 4
        private const val PLUS = 5
        private const val COLON = 6
        private const val ACC_DESCR = 7
        private const val ACC_TITLE = 8
        private const val TITLE = 9
        private const val INT = 10
        private const val STRING = 11
        private const val ERROR = 12
        private const val HIDDEN = 13

        private const val PACKET_WORD = "packet"
        private const val PACKET_BETA_WORD = "packet-beta"
    }
}

/**
 * The `packet:` settings Mermaid's renderer reads (`config.schema.yaml`, PacketDiagramConfig):
 * `bitsPerRow` (a whole number from 1 to 4096 here), `bitWidth` and `rowHeight` (from 1 to 1,000),
 * `paddingX` and `paddingY` (from 0 to 1,000), `showBits` (a boolean) and `bitOrder` (`ascending` or
 * `descending`). Any other key (`useMaxWidth`: the views fit anyway), and a value of the wrong kind
 * or out of range, is an `MF2008` information.
 */
internal class PacketConfigSection : ConfigSection() {
    override val key: String get() = "packet"
    override val directiveConfigKey: String get() = "packet"

    var bitsPerRow: Int? = null
    var bitWidth: Double? = null
    var rowHeight: Double? = null
    var paddingX: Double? = null
    var paddingY: Double? = null
    var showBits: Boolean? = null
    var descending: Boolean? = null

    override fun clear() {
        bitsPerRow = null
        bitWidth = null
        rowHeight = null
        paddingX = null
        paddingY = null
        showBits = null
        descending = null
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "bitsPerRow" -> bitsPerRow = null
                    "bitWidth" -> bitWidth = null
                    "rowHeight" -> rowHeight = null
                    "paddingX" -> paddingX = null
                    "paddingY" -> paddingY = null
                    "showBits" -> showBits = null
                    "bitOrder" -> descending = null
                }
                continue
            }
            val d = if (v.kind == ConfigValue.NUMBER) v.text.toDoubleOrNull() else null
            val ok = when (key) {
                "bitsPerRow" -> {
                    val good = d != null && d >= 1.0 && d <= 4096.0 && d == floor(d)
                    if (good && d != null) bitsPerRow = d.toInt()
                    good
                }
                "bitWidth", "rowHeight" -> {
                    val good = d != null && d >= 1.0 && d <= 1000.0
                    if (good && key == "bitWidth") bitWidth = d
                    if (good && key == "rowHeight") rowHeight = d
                    good
                }
                "paddingX", "paddingY" -> {
                    val good = d != null && d >= 0.0 && d <= 1000.0
                    if (good && key == "paddingX") paddingX = d
                    if (good && key == "paddingY") paddingY = d
                    good
                }
                "showBits" -> {
                    val good = v.kind == ConfigValue.BOOL
                    if (good) showBits = v.text == "true"
                    good
                }
                "bitOrder" -> {
                    val good = v.kind == ConfigValue.STRING && (v.text == "ascending" || v.text == "descending")
                    if (good) descending = v.text == "descending"
                    good
                }
                else -> false
            }
            if (!ok) reader.ignored("packet.$key", map.keyStarts[i], map.keyEnds[i])
        }
    }
}
