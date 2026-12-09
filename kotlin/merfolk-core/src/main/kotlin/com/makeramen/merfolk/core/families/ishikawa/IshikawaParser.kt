package com.makeramen.merfolk.core

// The Ishikawa diagram's parser: internal. Port changes line by line to IshikawaParser.swift. Its
// tokens are IshikawaLexer's (IshikawaLexer.kt).
//
// After Mermaid 12.2.0's ishikawa.jison (diagrams/ishikawa/parser/) and IshikawaDB (ishikawaDb.ts),
// MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md. merfolk's
// changes: merfolk's diagnostics, statement spans, limits and lenient mode.
//
// The grammar:
//
//   start     : ishikawa | spaceLines ishikawa
//   spaceLines: SPACELINE | spaceLines SPACELINE | spaceLines NL
//   ishikawa  : ISHIKAWA document | ISHIKAWA NL document
//   stop      : NL | EOF | SPACELINE | stop NL | stop EOF
//   document  : document statement stop | statement stop
//   statement : SPACELIST TEXT | TEXT | SPACELINE | SPACELIST
//
// so a diagram needs one statement after its header (`ishikawa` alone, with no line break after it,
// is rejected; `ishikawa` and a line break is an empty diagram), and a blank line or a comment as a
// statement needs a stop after it: a blank line right after the header, before an indented line, is
// rejected. `SPACELIST TEXT` and `TEXT` add a node with the indentation's length (0 for none) and the
// text trimmed, as IshikawaDB.addNode does.

/**
 * Parses an Ishikawa diagram as Mermaid's grammar does and applies each line as IshikawaDB.addNode
 * does: the first line is the effect, whatever its indentation; the first cause's indentation is the
 * base, so a cause's level is its indentation less the base, plus 1, and at least 1; a cause hangs
 * from the last node before it with a smaller level, or from the effect. The database never throws.
 */
internal class IshikawaParser(private val ctx: ParseContext) {
    private val text = ctx.text
    private lateinit var tokens: IshikawaTokens

    // The database, as IshikawaDB keeps it: the nodes, the first cause's indentation, and the stack
    // of nodes that can still take children (strictly increasing levels).
    private val nodes = ArrayList<IshikawaNode>()
    private var baseLevel = -1
    private val stackLevels = ArrayList<Int>()
    private val stackNodes = ArrayList<Int>()

    fun parse(): ParseResult {
        val section = IshikawaConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        tokens = IshikawaLexer(text).tokenize()
        var i = header()
        while (!ctx.stopped) {
            if (!ctx.step(start(i))) break
            if (type(i) == IshikawaTok.END) break
            i = statement(i)
        }
        if (ctx.stopped && ctx.rejected) return ctx.result(null)
        return ctx.result(model(reader, section))
    }

    // ---- Tokens ----

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else IshikawaTok.END

    private fun start(i: Int): Int = if (i < tokens.size) tokens.starts[i] else text.length

    private fun end(i: Int): Int = if (i < tokens.size) tokens.ends[i] else text.length

    private fun tokenText(i: Int): String = text.substring(start(i), end(i))

    private fun isStop(t: Int): Boolean = t == IshikawaTok.SPACELINE || t == IshikawaTok.NL || t == IshikawaTok.EOF

    /** Where [needle] first starts from [from] until [to], or -1: a scan that stops at [to]. */
    private fun find(needle: String, from: Int, to: Int): Int {
        var k = from
        while (k < to) {
            if (text.startsWith(needle, k)) return k
            k++
        }
        return -1
    }

    private fun hasComment(i: Int): Boolean = find("%%", start(i), end(i)) >= 0

    private fun hasNewline(i: Int): Boolean = find("\n", start(i), end(i)) >= 0

    /** Whether the SPACELINE [i] starts with white space on the line before it, not with a line break or a comment. */
    private fun endsHeaderLine(i: Int): Boolean =
        !hasComment(i) && find("\n", start(i), start(i) + 1) < 0 && find("\r", start(i), start(i) + 1) < 0

    private fun describe(i: Int): String = when (type(i)) {
        IshikawaTok.NL -> "a line break"
        IshikawaTok.SPACELINE -> if (hasComment(i)) "a comment" else "a blank line"
        IshikawaTok.EOF, IshikawaTok.END -> "the end of the input"
        IshikawaTok.SPACELIST -> "white space"
        else -> "'" + ctx.quote(tokenText(i)) + "'"
    }

    /** The stop (or the end) of the line token [i] is on: where lenient mode goes on after a problem. */
    private fun lineEndToken(i: Int): Int {
        var k = i
        while (true) {
            val t = type(k)
            if (t == IshikawaTok.END || t == IshikawaTok.EOF || t == IshikawaTok.NL) return k
            // A SPACELINE with a line break in it; a comment alone runs to the line break that follows.
            if (t == IshikawaTok.SPACELINE && hasNewline(k)) return k
            k++
        }
    }

    /**
     * After a problem at token [at] in the statement that starts at token [first]: in strict mode
     * parsing has stopped; in lenient mode the rest of the line is skipped and recorded as a skipped
     * statement. Returns the token to go on from.
     */
    private fun skip(first: Int, at: Int): Int {
        if (ctx.stopped) return tokens.size
        val e = lineEndToken(at)
        val t = type(e)
        if (t == IshikawaTok.END || t == IshikawaTok.EOF) {
            ctx.addStatement(start(first), maxOf(start(first), ctx.virtualNewline), StatementKind.SKIPPED, false)
            return after(e)
        }
        ctx.addStatement(start(first), separatorEnd(e, end(e)), StatementKind.SKIPPED, complete(e))
        return after(e)
    }

    /** Where a statement whose stop is token [i] ends: after the first line break of the stop. */
    private fun separatorEnd(i: Int, fallback: Int): Int {
        val nl = find("\n", start(i), end(i))
        return if (nl >= 0) nl + 1 else fallback
    }

    /** Whether the source holds the line break of the stop at token [i] (not the appended one). */
    private fun complete(i: Int): Boolean {
        val t = type(i)
        if (t == IshikawaTok.END || t == IshikawaTok.EOF) return false
        val nl = find("\n", start(i), end(i))
        return nl >= 0 && nl < ctx.virtualNewline
    }

    // ---- Grammar ----

    /** `spaceLines? ISHIKAWA NL?`: the index of the first statement token. */
    private fun header(): Int {
        var i = 0
        if (type(0) == IshikawaTok.SPACELINE) {
            i++
            while (type(i) == IshikawaTok.SPACELINE || type(i) == IshikawaTok.NL) i++
        }
        if (type(i) != IshikawaTok.ISHIKAWA) {
            ctx.problem(
                DiagnosticCode.UNEXPECTED_TOKEN, "Expected 'ishikawa' or 'ishikawa-beta', found ${describe(i)}",
                start(i), maxOf(end(i), start(i)),
            )
            return skip(i, i)
        }
        val keyword = i
        i++
        if (type(i) == IshikawaTok.NL) {
            ctx.addStatement(start(keyword), end(i), StatementKind.HEADER, start(i) < ctx.virtualNewline)
            return i + 1
        }
        ctx.addStatement(start(keyword), end(keyword), StatementKind.HEADER, false)
        return i
    }

    /**
     * One `statement stop`, then the stop's extra `NL` and `EOF` tokens: the index after them. The
     * statement is applied to the database once its stop has been read.
     */
    private fun statement(first: Int): Int {
        var i = first
        var level = 0
        val indented = type(i) == IshikawaTok.SPACELIST
        if (indented) {
            level = end(i) - start(i)
            i++
        }
        val t = type(i)
        if (t == IshikawaTok.TEXT) {
            // The text runs to its line break, so a stop always follows it.
            var s = start(i)
            var e = end(i)
            while (s < e && CharClasses.isJsSpace(text[s])) s++
            while (e > s && CharClasses.isJsSpace(text[e - 1])) e--
            i++
            if (!isStop(type(i))) {
                ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Expected a line break after the text, found ${describe(i)}", start(i), maxOf(end(i), start(i)))
                return skip(first, i)
            }
            if (!addNode(level, text.substring(s, e), s, e)) return skipStatement(first, i)
            return finish(first, i, StatementKind.DECLARATION)
        }
        if (t == IshikawaTok.ISHIKAWA) {
            // `ishikawa` where a token starts is the keyword, even as the first word of a line's text.
            val word = tokenText(i)
            ctx.problem(
                IshikawaFamily.KEYWORD_LINE,
                "A line cannot start with the word '$word': Mermaid reads it as the diagram's keyword",
                start(i), end(i),
            )
            return skip(first, i)
        }
        if (indented) {
            // White space alone before a stop: only at the very end of the input.
            if (!isStop(t)) {
                ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Expected a cause, found ${describe(i)}", start(i), maxOf(end(i), start(i)))
                return skip(first, i)
            }
            return after(i)
        }
        if (t == IshikawaTok.SPACELINE) {
            // A blank line (or a comment) as a statement needs a stop after it: so Mermaid rejects a
            // blank line right after `ishikawa` before an indented line. Lenient mode goes on.
            if (!isStop(type(i + 1))) {
                val message = if (i > 0 && type(i - 1) == IshikawaTok.ISHIKAWA && endsHeaderLine(i)) {
                    // White space after the header and the line break after it lex as one SPACELINE,
                    // which then needs a stop: the header line's trailing white space, not a blank line.
                    val nl = find("\n", start(i), end(i))
                    val blank = if (find("\n", nl + 1, end(i)) >= 0) ", nor a blank line after it" else ""
                    "Mermaid does not allow white space at the end of the line of '${ctx.quote(tokenText(i - 1))}'$blank"
                } else {
                    val afterHeader = i > 0 && (type(i - 1) == IshikawaTok.ISHIKAWA || type(i - 1) == IshikawaTok.NL)
                    val what = if (hasComment(i)) "a comment" else "a blank line"
                    val where = if (afterHeader) "right after 'ishikawa'" else "before ${describe(i + 1)}"
                    "Mermaid does not allow $what $where"
                }
                ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, start(i), end(i))
                return if (ctx.stopped) tokens.size else i + 1
            }
            return after(i + 1)
        }
        val what = if (nodes.isEmpty()) "the effect" else "a cause"
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, "Expected $what, found ${describe(i)}", start(i), maxOf(end(i), start(i)))
        // Nothing after the header but its line break: no statement to skip.
        if (t == IshikawaTok.EOF) return if (ctx.stopped) tokens.size else after(i)
        return skip(first, i)
    }

    /** The statement from [first] ends with the stop [stop]: its span, and the index after its stop. */
    private fun finish(first: Int, stop: Int, kind: StatementKind): Int {
        ctx.addStatement(start(first), separatorEnd(stop, end(stop - 1)), kind, complete(stop))
        return after(stop)
    }

    /** A statement lenient mode leaves out after a limit: skipped, and the index after its stop. */
    private fun skipStatement(first: Int, stop: Int): Int {
        if (ctx.stopped) return tokens.size
        ctx.addStatement(start(first), separatorEnd(stop, end(stop - 1)), StatementKind.SKIPPED, complete(stop))
        return after(stop)
    }

    /** After the stop [stop]: the `stop NL` and `stop EOF` tokens that extend it, then the next statement. */
    private fun after(stop: Int): Int {
        var i = stop + 1
        while (type(i) == IshikawaTok.NL || type(i) == IshikawaTok.EOF) i++
        return i
    }

    /**
     * IshikawaDB.addNode with the indentation [rawLevel] and the trimmed [label] at [s] to [e]: false
     * when a limit stops the parse.
     */
    private fun addNode(rawLevel: Int, label: String, s: Int, e: Int): Boolean {
        val isRoot = nodes.isEmpty()
        if (ctx.overLimit(nodes.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "nodes", s, e)) return false
        if (!isRoot && ctx.overLimit(nodes.size - 1, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "bones", s, e)) return false
        val index = nodes.size
        if (isRoot) {
            nodes.add(IshikawaNode(0, IshikawaFamily.EFFECT_ID, label, 0, null, ctx.range(s, e)))
            stackLevels.add(0)
            stackNodes.add(0)
            return true
        }
        // The first cause's indentation is the base, so the causes keep their relative indentation
        // even when the effect is indented more than they are.
        if (baseLevel < 0) baseLevel = rawLevel
        var level = rawLevel - baseLevel + 1
        if (level <= 0) level = 1
        // Pop until the top has a strictly lower level: the parent.
        while (stackLevels.size > 1 && stackLevels[stackLevels.size - 1] >= level) {
            stackLevels.removeAt(stackLevels.size - 1)
            stackNodes.removeAt(stackNodes.size - 1)
        }
        val parent = stackNodes[stackNodes.size - 1]
        nodes.add(IshikawaNode(index, IshikawaFamily.causeId(index), label, level, parent, ctx.range(s, e)))
        stackLevels.add(level)
        stackNodes.add(index)
        return true
    }

    private fun model(reader: ConfigReader?, section: IshikawaConfigSection): IshikawaModel =
        IshikawaModel(ArrayList(nodes), reader?.title, reader?.themeVariables() ?: emptyList(), section.diagramPadding ?: IshikawaModel.DEFAULT_PADDING)
}
