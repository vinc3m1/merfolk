package com.makeramen.merfolk.core

// The info diagram lexer and parser: internal. Port changes line by line to InfoParser.swift.
//
// Mermaid 12.2.0 parses info diagrams with a Langium grammar (packages/parser/src/language/info/
// info.langium, tokenBuilder.ts and common/common.langium, MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md); its parser (diagrams/info/infoParser.ts) only checks the
// source, and its database (infoDb.ts) holds nothing but the version. Mermaid rejects the source on any
// lexer or parser error, so strict mode stops at the first problem. The lexer is Chevrotain's as
// Langium builds it, as for pie charts: at each position the token types are tried in order and the
// first that matches wins (white space and line breaks first, then the keywords `showInfo` and
// `info`, each followed by white space, `%%` or the end, then ACC_DESCR, ACC_TITLE, TITLE, and the
// hidden YAML, DIRECTIVE and comment rules); where none matches, characters are skipped one at a time
// until one does, and that run is a lexer error. The grammar uses no STRING, number or ID terminal,
// so its lexer has none: `info unsupported` is a lexer error.
//
// The grammar: line breaks, `info`, line breaks, an optional `showInfo` and line breaks, then any
// number of `title`, `accTitle` and `accDescr` statements, each followed by line breaks or the end.
// So `showInfo` may share the header's line or have its own, a statement may follow `info` or
// `showInfo` on its line, and nothing but those statements comes after the first of them.
//
// The common terminals are LangiumTerminals'.

internal class InfoParser(private val ctx: ParseContext) {
    // The text after Mermaid's cleanupText (MermaidSource rewrites attribute quotes in tags).
    private val text: String = ctx.text
    private val n = text.length
    private val t = LangiumTerminals(text, ctx.virtualNewline)

    // The current token.
    private var kind = EOF
    private var tokStart = 0
    private var tokEnd = 0

    /** Where the lexer reads the next token. */
    private var pos = 0

    /** End of the token before the current one. */
    private var prevEnd = 0

    /** Why the current error token failed: [LangiumTerminals.PLAIN], or an unterminated construct. */
    private var errorWhy = LangiumTerminals.PLAIN

    // What the grammar read, as Langium's tree keeps it.
    private var headerStart = 0
    private var headerEnd = 0
    private var showInfo = false

    /** Whether a title or accessibility statement was read: `showInfo` no longer belongs. */
    private var pastShowInfo = false
    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null

    fun parse(): ParseResult {
        val reader = ctx.readConfig(InfoFamily.configSection())
        if (ctx.stopped) return ctx.result(null)
        advance()
        while (kind == NEWLINE) advance()
        header()
        while (!ctx.stopped) {
            if (!ctx.step(tokStart)) break
            when (kind) {
                NEWLINE -> advance()
                EOF -> break
                SHOW_INFO -> if (showInfo || pastShowInfo) wrong() else showInfoStatement()
                TITLE, ACC_TITLE, ACC_DESCR -> textStatement()
                else -> wrong()
            }
        }
        ctx.holdFrom(t.heldFrom)
        if (ctx.rejected) return ctx.result(null)
        return ctx.result(model(reader))
    }

    // ---- Statements ----

    private fun header() {
        val s = tokStart
        headerStart = s
        headerEnd = s
        if (kind != INFO) {
            problem("Expected 'info', found ${describe()}")
            if (ctx.stopped) return
            skip(s)
            return
        }
        headerEnd = tokEnd
        advance()
        if (kind == SHOW_INFO) {
            showInfo = true
            advance()
        }
        if (kind == NEWLINE) {
            val real = tokStart < ctx.virtualNewline
            val e = tokEnd
            advance()
            addStatement(s, e, StatementKind.HEADER, real)
        } else {
            // A statement on the header's line (`info title Versions`), or the end.
            addStatement(s, prevEnd, StatementKind.HEADER, kind != EOF)
        }
    }

    /** `showInfo` on a line of its own (or before a statement on its line), before any title. */
    private fun showInfoStatement() {
        val s = tokStart
        showInfo = true
        advance()
        if (kind == NEWLINE) {
            val real = tokStart < ctx.virtualNewline
            val e = tokEnd
            // At the input's end, the next token on its line completes it (`showInfo` then `t`), so the
            // streaming session parses again however the text grows.
            if (!real) ctx.holdIfLast(prevEnd)
            advance()
            addStatement(s, e, StatementKind.SETTING, real)
        } else {
            addStatement(s, prevEnd, StatementKind.SETTING, kind != EOF)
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
        pastShowInfo = true
        // Langium keeps the last value; an empty one leaves none.
        val v = if (value.isEmpty()) null else value
        when (k) {
            TITLE -> title = v
            ACC_TITLE -> accTitle = v
            else -> accDescr = v
        }
    }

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

    /** A token that does not belong where it is: the problem, then the rest of its line skipped. */
    private fun wrong() {
        val s = tokStart
        problem(statementMessage())
        skip(s)
    }

    private fun statementMessage(): String = when (kind) {
        SHOW_INFO -> "'showInfo' only belongs once, right after 'info' and before any title or accessibility statement"
        INFO -> "'info' only belongs at the start"
        else -> "Expected a title or an accessibility statement, found ${describe()}"
    }

    /** A statement span, held incomplete after a `%%{`, `---` or `accDescr {` that later text may close. */
    private fun addStatement(s: Int, e: Int, statementKind: StatementKind, complete: Boolean) {
        ctx.addStatement(s, e, statementKind, complete && (t.heldFrom < 0 || e <= t.heldFrom))
    }

    // ---- Problems ----

    /** The problem at the current token: a lexer error as such, otherwise [message]. */
    private fun problem(message: String) {
        if (kind == ERROR) {
            if (errorWhy == LangiumTerminals.UNCLOSED_DESCRIPTION) {
                ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", tokStart, tokEnd)
            } else {
                ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text ${describe()}", tokStart, tokEnd)
            }
            return
        }
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, tokStart, tokEnd)
    }

    /**
     * Lenient mode's skip over a statement that began at [s] and failed at the current token: through
     * the next line break, recorded as skipped. It is incomplete when the input ended first or an
     * unterminated block or `accDescr` with nothing after it made it fail: more text may mend it.
     */
    private fun skip(s: Int) {
        if (ctx.stopped) return
        var cutShort = false
        while (kind != NEWLINE && kind != EOF) {
            if (kind == ERROR && errorWhy != LangiumTerminals.PLAIN) cutShort = true
            advance()
        }
        // At the input's end, more text on its line may still mend it (`showInf` then `o`), so the
        // streaming session parses again however the text grows.
        if (kind == NEWLINE) {
            val e = tokEnd
            val real = tokStart < ctx.virtualNewline
            if (!real) ctx.holdIfLast(prevEnd)
            advance()
            addStatement(s, e, StatementKind.SKIPPED, real && !cutShort)
        } else {
            ctx.holdIfLast(prevEnd)
            addStatement(s, prevEnd, StatementKind.SKIPPED, false)
        }
    }

    private fun describe(): String = when (kind) {
        NEWLINE -> "a line break"
        EOF -> "the end of the input"
        else -> "'" + ctx.quote(text.substring(tokStart, tokEnd)) + "'"
    }

    private fun model(reader: ConfigReader?): InfoModel {
        val fmTitle = reader?.title
        return InfoModel(
            Merfolk.MERMAID_VERSION, ctx.range(headerStart, headerEnd), showInfo, title, accTitle, accDescr,
            if (fmTitle.isNullOrEmpty()) null else fmTitle, reader?.themeVariables() ?: emptyList(),
        )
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
        if (c == '\n') {
            matched = NEWLINE
            return TerminalMatch(t.newlineEnd(p))
        }
        if (c == 's' && t.keywordAt(SHOW_INFO_WORD, p)) {
            matched = SHOW_INFO
            return TerminalMatch(p + SHOW_INFO_WORD.length)
        }
        if (c == 'i' && t.keywordAt(INFO_WORD, p)) {
            matched = INFO
            return TerminalMatch(p + INFO_WORD.length)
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
        if (c == '-') {
            val e = t.yamlEnd(p)
            if (e >= 0) {
                // A block closed on the input's last line (its closing `---` may take the added line
                // break): a `showInfo` later on that line is completed by the next token there, so the
                // streaming session parses again however the text grows.
                ctx.holdIfLast(e)
                matched = HIDDEN
                return TerminalMatch(e)
            }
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

    private companion object {
        const val EOF = 0
        const val NEWLINE = 1
        const val INFO = 2
        const val SHOW_INFO = 3
        const val ACC_DESCR = 4
        const val ACC_TITLE = 5
        const val TITLE = 6
        const val ERROR = 7
        const val HIDDEN = 8

        const val INFO_WORD = "info"
        const val SHOW_INFO_WORD = "showInfo"
    }
}

