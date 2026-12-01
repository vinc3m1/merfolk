package com.makeramen.merfolk.core

// The quadrant chart parser: internal. Port changes line by line to QuadrantParser.swift.
//
// After Mermaid 12.2.0's quadrant.jison grammar and quadrantDb.ts (with utils.ts's style checks),
// MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist, ported from obsidianmd/pele@3a2f075's hand-written
// parser (src/diagrams/quadrant/parser.ts and db.ts, MIT, Copyright (c) 2026 kepano). See
// THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics, statement spans, limits and
// lenient mode, and each statement applied to the database only once it has parsed.
//
// Grammar quirks kept, because Mermaid has them:
// - Every statement ends with a line break, `;` or the end; the header line may hold one too
//   (`quadrantChart title T`).
// - `classDef` takes exactly one white space character on each side of its name, and a name of
//   letters, digits, `-`, `,`, `:`, `&`, `#` and `*` (no `_`, which is another token).
// - A text is the tokens a label may hold, joined: `x-axis`, `-->`, `quadrant-1`, `title` or
//   `classDef` inside one is a keyword, so the statement fails.
// - `x-axis Low -->` with nothing after the arrow gives the left label ` ⟶ ` at its end (trimmed away
//   to ` ⟶`).
// - A coordinate is `1`, `0`, or `0`, any character and digits, read with `Number()`: `0.5`, but
//   `0x5` is 5 and `0,5` NaN.

internal class QuadrantParser(private val ctx: ParseContext) {
    private val enc = ClassEntityText(ctx.text)
    private val t = enc.text
    private lateinit var tokens: QuadrantTokens

    private var title: String? = null
    private var accTitle: String? = null
    private var accDescr: String? = null
    private val quadrants = arrayOf("", "", "", "")
    private var xAxisLeft = ""
    private var xAxisRight = ""
    private var yAxisBottom = ""
    private var yAxisTop = ""
    private val points = ArrayList<QuadrantPoint>()
    private val classNames = ArrayList<String>()
    private val classStyles = ArrayList<QuadrantStyle>()
    private val classIndex = HashMap<String, Int>() // lookup only, never iterated

    private val lastNewline: Int
    private val heldFrom: Int

    init {
        var k = ctx.virtualNewline - 1
        while (k >= 0 && ctx.text[k] != '\n') k--
        lastNewline = k
        heldFrom = ctx.holdFrom(heldStart(ctx.text, ctx.virtualNewline))
    }

    fun parse(): ParseResult {
        val reader = ctx.readConfig(QuadrantFamily.configSection())
        if (ctx.stopped) return ctx.result(null)
        tokens = QuadrantLexer(t).tokenize()
        var i = 0
        // `start: eol start | SPACE start | QUADRANT document`
        while (QuadrantTok.isEol(type(i)) || type(i) == QuadrantTok.SPACE) {
            if (type(i) == QuadrantTok.EOF) break
            i++
        }
        if (type(i) == QuadrantTok.QUADRANT) {
            ctx.addStatement(start(i), end(i), StatementKind.HEADER, end(i) <= lastNewline && !(heldFrom >= 0 && end(i) > heldFrom))
            i++
        } else {
            problem(i, "Expected 'quadrantChart', found ${describe(i)}")
            if (ctx.stopped) return ctx.result(null)
            i = skip(i, i)
        }
        while (!ctx.stopped) {
            if (!ctx.step(start(i))) break
            if (type(i) == QuadrantTok.END) break
            var first = i
            while (type(first) == QuadrantTok.SPACE) first++
            if (QuadrantTok.isEol(type(first))) {
                // An empty statement: only the line break, `;` or the end.
                if (type(first) == QuadrantTok.EOF) {
                    if (type(first + 1) != QuadrantTok.END) {
                        problem(first + 1, "Expected the end of the input, found ${describe(first + 1)}")
                        break
                    }
                    break
                }
                i = first + 1
                continue
            }
            val after = statementAt(first)
            if (after < 0) {
                if (ctx.stopped) break
                i = skip(first, -after - 1)
                continue
            }
            if (!QuadrantTok.isEol(type(after))) {
                problem(after, "Expected a line break or ';' after the statement, found ${describe(after)}")
                if (ctx.stopped) break
                i = skip(first, after)
                continue
            }
            i = if (type(after) == QuadrantTok.EOF) after else after + 1
        }
        if (ctx.stopped && ctx.rejected) return ctx.result(null)
        val defs = ArrayList<QuadrantClassDef>(classNames.size)
        for (k in classNames.indices) defs.add(QuadrantClassDef(classNames[k], classStyles[k]))
        return ctx.result(
            QuadrantModel(
                title, quadrants.toList(), xAxisLeft, xAxisRight, yAxisBottom, yAxisTop, ArrayList(points), defs, accTitle,
                accDescr, reader?.title, reader?.themeVariables() ?: emptyList(),
            ),
        )
    }

    // ---- Tokens ----

    private fun type(i: Int): Int = if (i < tokens.size) tokens.types[i] else QuadrantTok.END

    private fun start(i: Int): Int = if (i < tokens.size) enc.start(tokens.starts[i]) else ctx.text.length

    private fun end(i: Int): Int = if (i < tokens.size) enc.end(tokens.starts[i], tokens.ends[i]) else ctx.text.length

    /** Token [i]'s text as Mermaid's database sees it (placeholders and all). */
    private fun raw(i: Int): String = t.substring(tokens.starts[i], tokens.ends[i])

    private fun describe(i: Int): String = when (type(i)) {
        QuadrantTok.NEWLINE -> "a line break"
        QuadrantTok.EOF, QuadrantTok.END -> "the end of the input"
        QuadrantTok.ERROR -> "'" + unrecognized(i) + "'"
        QuadrantTok.STR -> "'\"" + ctx.quote(ClassEntityText.decode(raw(i))) + "\"'"
        else -> "'" + ctx.quote(ClassEntityText.decode(if (spaced(type(i))) MermaidLexing.jsTrim(raw(i)) else raw(i))) + "'"
    }

    /** The keyword tokens whose rule takes the spaces around the word. */
    private fun spaced(ty: Int): Boolean =
        ty == QuadrantTok.X_AXIS || ty == QuadrantTok.Y_AXIS || ty == QuadrantTok.DELIMITER || ty == QuadrantTok.QUADRANT ||
            (ty >= QuadrantTok.QUADRANT_1 && ty <= QuadrantTok.QUADRANT_4)

    /** Token [i]'s range without the spaces a keyword token takes around its word (`x-axis`, `-->`). */
    private fun trimmedStart(i: Int): Int {
        var s = start(i)
        if (!spaced(type(i))) return s
        val e = end(i)
        while (s < e && ctx.text[s] == ' ') s++
        return s
    }

    private fun trimmedEnd(i: Int): Int {
        if (!spaced(type(i))) return end(i)
        val s = trimmedStart(i)
        var e = end(i)
        while (e > s && ctx.text[e - 1] == ' ') e--
        return e
    }

    /** The character no rule reads at error token [i] (a surrogate pair whole). */
    private fun unrecognized(i: Int): String {
        val s = start(i)
        val text = ctx.text
        if (s >= text.length) return ""
        val e = if (Character.isHighSurrogate(text[s]) && s + 1 < text.length && Character.isLowSurrogate(text[s + 1])) s + 2 else s + 1
        return text.substring(s, e)
    }

    // ---- Problems ----

    /** Reports what is wrong at token [i]: a lexical error, an unclosed quote at the end, or [message]. */
    private fun problem(i: Int, message: String) {
        val ty = type(i)
        if (ty == QuadrantTok.ERROR) {
            val s = start(i)
            ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text '${unrecognized(i)}'", s, s + unrecognized(i).length)
            return
        }
        // A string, a Markdown string or a multi-line accessibility description the input ended in: the
        // lexer ran it to the end (and Jison gave one more empty value there).
        val k = if (ty == QuadrantTok.END && i > 0) i - 1 else i
        val tk = type(k)
        if (tk == unclosed() && tokens.ends[k] >= t.length) {
            var f = k
            while (f > 0 && type(f - 1) == tk) f--
            when (tk) {
                QuadrantTok.STR -> ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted text is not closed with '\"'", openQuote(start(f)), ctx.virtualNewline)
                QuadrantTok.MD_STR -> ctx.problem(DiagnosticCode.UNTERMINATED, "A Markdown text is not closed with '`\"'", openQuote(start(f)), ctx.virtualNewline)
                else -> ctx.problem(DiagnosticCode.UNTERMINATED, "An accessibility description is not closed with '}'", accDescrKeyword(start(f)), ctx.virtualNewline)
            }
            return
        }
        if (ty == QuadrantTok.END) {
            ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, ctx.virtualNewline, ctx.virtualNewline)
            return
        }
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, trimmedStart(i), trimmedEnd(i))
    }

    /**
     * The token of the string, Markdown string or multi-line description the input ended in
     * ([QuadrantTokens.endState]), or -1: its value runs to the end of the input.
     */
    private fun unclosed(): Int = when (tokens.endState) {
        QuadrantLexer.STRING -> QuadrantTok.STR
        QuadrantLexer.MD_STRING -> QuadrantTok.MD_STR
        QuadrantLexer.ACC_DESCR_MULTILINE -> QuadrantTok.ACC_DESCR_MULTILINE_VALUE
        else -> -1
    }

    /** Where the `accDescr` keyword before a multi-line value at [valueStart] starts. */
    private fun accDescrKeyword(valueStart: Int): Int {
        var k = valueStart - 1
        while (k >= 0 && ctx.text[k] != '{') k--
        k--
        while (k >= 0 && CharClasses.isJsSpace(ctx.text[k])) k--
        return maxOf(0, k - 7)
    }

    /** The `"` (or `"` and a backtick) before a string's text starting at [s]. */
    private fun openQuote(s: Int): Int {
        var k = s - 1
        while (k > 0 && ctx.text[k] != '"') k--
        return maxOf(0, k)
    }

    private fun fail(at: Int, message: String): Int {
        problem(at, message)
        return -(at + 1)
    }

    /**
     * Lenient mode's skip over a statement that failed at token [at] and started at token [first]:
     * through the next line break or `;` (or to the end). Records the statement as skipped.
     */
    private fun skip(first: Int, at: Int): Int {
        var k = maxOf(at, first)
        while (!QuadrantTok.isEol(type(k)) && type(k) != QuadrantTok.END && type(k) != QuadrantTok.ERROR) k++
        if (type(k) == QuadrantTok.ERROR) {
            // The lexer stopped: nothing after it can be read.
            ctx.addStatement(start(first), ctx.virtualNewline, StatementKind.SKIPPED, false)
            return tokens.size
        }
        span(first, k, StatementKind.SKIPPED)
        return if (type(k) == QuadrantTok.NEWLINE || type(k) == QuadrantTok.SEMI) k + 1 else k
    }

    /** A statement span from token [first] through its separator, token [eol]. */
    private fun span(first: Int, eol: Int, kind: StatementKind) {
        val s = start(first)
        val sep = start(eol)
        val inSource = (type(eol) == QuadrantTok.NEWLINE || type(eol) == QuadrantTok.SEMI) && sep < ctx.virtualNewline
        val e = if (inSource) sep + 1 else maxOf(s, minOf(sep, ctx.virtualNewline))
        val complete = inSource && !(heldFrom >= 0 && sep >= heldFrom)
        ctx.addStatement(s, maxOf(s, e), kind, complete)
    }

    // ---- Statements ----

    /** The statement at token [i]: the eol token after it, or `-(k + 1)` for the token [k] it failed at. */
    private fun statementAt(i: Int): Int {
        val ty = type(i)
        when {
            ty == QuadrantTok.CLASSDEF -> {
                var k = i + 1
                if (type(k) != QuadrantTok.SPACE) return fail(k, "Expected one space after 'classDef', found ${describe(k)}")
                k++
                if (!QuadrantTok.isId(type(k))) return fail(k, "Expected a class name, found ${describe(k)}")
                val id = StringBuilder()
                while (QuadrantTok.isId(type(k))) id.append(raw(k++))
                if (type(k) != QuadrantTok.SPACE) return fail(k, "Expected one space after the class name, found ${describe(k)}")
                k++
                val styles = ArrayList<String>()
                k = styles(k, styles)
                if (k < 0) return k
                if (!QuadrantTok.isEol(type(k))) return k
                val style = parseStyles(styles, i, k) ?: return -(k + 1)
                val name = ClassEntityText.decode(id.toString())
                val at = classIndex[name]
                if (at != null) {
                    classStyles[at] = style
                } else {
                    classIndex[name] = classNames.size
                    classNames.add(name)
                    classStyles.add(style)
                }
                span(i, k, StatementKind.STYLE)
                return k
            }
            ty == QuadrantTok.X_AXIS || ty == QuadrantTok.Y_AXIS -> {
                val from = StringBuilder()
                var k = text(i + 1, from)
                if (k < 0) return k
                var to: StringBuilder? = null
                if (type(k) == QuadrantTok.DELIMITER) {
                    k++
                    if (isText(type(k))) {
                        to = StringBuilder()
                        k = text(k, to)
                        if (k < 0) return k
                    } else {
                        from.append(" ⟶ ")
                    }
                }
                if (!QuadrantTok.isEol(type(k))) return k
                if (ty == QuadrantTok.X_AXIS) {
                    xAxisLeft = clean(from)
                    if (to != null) xAxisRight = clean(to)
                } else {
                    yAxisBottom = clean(from)
                    if (to != null) yAxisTop = clean(to)
                }
                span(i, k, StatementKind.SETTING)
                return k
            }
            ty >= QuadrantTok.QUADRANT_1 && ty <= QuadrantTok.QUADRANT_4 -> {
                val label = StringBuilder()
                val k = text(i + 1, label)
                if (k < 0) return k
                if (!QuadrantTok.isEol(type(k))) return k
                quadrants[ty - QuadrantTok.QUADRANT_1] = clean(label)
                span(i, k, StatementKind.SETTING)
                return k
            }
            ty == QuadrantTok.TITLE -> {
                // The lexer always follows `title` with its value.
                val k = i + 2
                if (!QuadrantTok.isEol(type(k))) return k
                title = ClassEntityText.decode(MermaidLexing.jsTrim(raw(i + 1)))
                span(i, k, StatementKind.TITLE)
                return k
            }
            ty == QuadrantTok.ACC_TITLE || ty == QuadrantTok.ACC_DESCR -> {
                val k = i + 2
                if (!QuadrantTok.isEol(type(k))) return k
                val value = ClassEntityText.decode(MermaidLexing.jsTrim(raw(i + 1)))
                if (ty == QuadrantTok.ACC_TITLE) accTitle = MermaidLexing.accTitle(value) else accDescr = MermaidLexing.accDescription(value)
                span(i, k, StatementKind.ACCESSIBILITY)
                return k
            }
            ty == QuadrantTok.ACC_DESCR_MULTILINE_VALUE -> {
                if (unclosed() == ty && tokens.ends[i] >= t.length) return fail(i, "An accessibility description is not closed with '}'")
                val k = i + 1
                if (!QuadrantTok.isEol(type(k))) return k
                accDescr = MermaidLexing.accDescription(ClassEntityText.decode(MermaidLexing.jsTrim(raw(i))))
                span(i, k, StatementKind.ACCESSIBILITY)
                return k
            }
            isText(ty) -> return point(i)
            ty == QuadrantTok.QUADRANT -> return fail(i, "'quadrantChart' may only start the diagram")
            else -> return fail(i, "Expected a point, an axis, a quadrant label, a title, 'classDef' or an accessibility statement, found ${describe(i)}")
        }
    }

    /** `text class_name? point_start point_x point_y stylesOpt?` at token [i]. */
    private fun point(i: Int): Int {
        val label = StringBuilder()
        var k = text(i, label)
        if (k < 0) return k
        var className = ""
        if (type(k) == QuadrantTok.CLASS_NAME) className = raw(k++)
        if (type(k) != QuadrantTok.POINT_START) {
            val what = if (className.isEmpty()) "':' and '[' after the point's label" else "':' and '[' after the class"
            return fail(k, "Expected $what, found ${describe(k)}")
        }
        k++
        if (type(k) != QuadrantTok.POINT_X) return fail(k, "Expected an x coordinate (0 to 1), found ${describe(k)}")
        val x = JsNumber.parse(raw(k++))
        if (type(k) != QuadrantTok.POINT_Y) return fail(k, "Expected ',' and a y coordinate (0 to 1), found ${describe(k)}")
        val y = JsNumber.parse(raw(k++))
        val styles = ArrayList<String>()
        if (QuadrantTok.isStyle(type(k))) {
            k = styles(k, styles)
            if (k < 0) return k
        }
        if (!QuadrantTok.isEol(type(k))) return k
        val style = parseStyles(styles, i, k) ?: return -(k + 1)
        if (ctx.overLimit(points.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "points", start(i), start(k))) return -(k + 1)
        val s = start(i)
        points.add(
            QuadrantPoint(
                "point:" + points.size, clean(label), ClassEntityText.decode(className), x, y, style,
                ctx.range(s, maxOf(s, minOf(start(k), ctx.virtualNewline))),
            ),
        )
        span(i, k, StatementKind.DECLARATION)
        return k
    }

    private fun isText(ty: Int): Boolean = ty == QuadrantTok.STR || ty == QuadrantTok.MD_STR || QuadrantTok.isWord(ty)

    /** `text` at token [i] into [out] (Mermaid's joined token texts): the token after it, or a failure. */
    private fun text(i: Int, out: StringBuilder): Int {
        if (!isText(type(i))) return fail(i, "Expected a text, found ${describe(i)}")
        out.append(raw(i))
        var k = i + 1
        while (QuadrantTok.isWord(type(k)) || type(k) == QuadrantTok.SPACE || type(k) == QuadrantTok.MINUS) out.append(raw(k++))
        return k
    }

    /** `stylesOpt` at token [i] into [out], each style trimmed: the token after it, or a failure. */
    private fun styles(i: Int, out: MutableList<String>): Int {
        var k = i
        while (true) {
            if (!QuadrantTok.isStyle(type(k))) return fail(k, "Expected a style such as 'radius: 10', found ${describe(k)}")
            val s = StringBuilder()
            while (QuadrantTok.isStyle(type(k))) s.append(raw(k++))
            out.add(MermaidLexing.jsTrim(s.toString()))
            if (type(k) != QuadrantTok.COMMA) return k
            k++
        }
    }

    /** A text as the database keeps it: trimmed, with the entity placeholders turned back. */
    private fun clean(s: StringBuilder): String = ClassEntityText.decode(MermaidLexing.jsTrim(s.toString()))

    /**
     * Mermaid's parseStyles: each style `key: value`, with `radius` digits, `color` and
     * `stroke-color` hex colours (`#` optional), `stroke-width` digits and `px`. Null, after the
     * problem, for a value it rejects or another key (Mermaid throws, so the parse fails).
     */
    private fun parseStyles(styles: List<String>, first: Int, eol: Int): QuadrantStyle? {
        var radius: Double? = null
        var color: String? = null
        var strokeColor: String? = null
        var strokeWidth: String? = null
        for (style in styles) {
            val s = MermaidLexing.jsTrim(style)
            val colon = s.indexOf(':')
            val key: String
            val value: String
            if (colon < 0) {
                key = s
                value = "undefined"
            } else {
                key = trimEnd(s.substring(0, colon))
                val rest = trimStart(s.substring(colon + 1))
                val next = rest.indexOf(':')
                value = if (next < 0) rest else trimEnd(rest.substring(0, next))
            }
            val problem: String? = when (key) {
                "radius" -> if (digits(value, false)) null else invalid(key, value, "number")
                "color", "stroke-color" -> if (hexColor(value)) null else invalid(key, value, "hex code")
                "stroke-width" -> if (digits(value, true)) null else invalid(key, value, "number of pixels (eg. 10px)")
                else -> "style named ${ClassEntityText.decode(key)} is not supported."
            }
            if (problem != null) {
                ctx.problem(QuadrantFamily.INVALID_POINT_STYLE, problem, start(first), maxOf(start(first), minOf(start(eol), ctx.virtualNewline)))
                return null
            }
            when (key) {
                "radius" -> radius = parseInteger(value)
                "color" -> color = value
                "stroke-color" -> strokeColor = value
                else -> strokeWidth = value
            }
        }
        return QuadrantStyle(radius, color, strokeColor, strokeWidth)
    }

    private fun invalid(key: String, value: String, kind: String): String =
        "value for $key ${ClassEntityText.decode(value)} is invalid, please use a valid $kind"

    private fun trimEnd(s: String): String {
        var e = s.length
        while (e > 0 && CharClasses.isJsSpace(s[e - 1])) e--
        return s.substring(0, e)
    }

    private fun trimStart(s: String): String {
        var a = 0
        while (a < s.length && CharClasses.isJsSpace(s[a])) a++
        return s.substring(a)
    }

    /** `^\d+$`, or `^\d+px$` with [px]. */
    private fun digits(s: String, px: Boolean): Boolean {
        val end = if (px) s.length - 2 else s.length
        if (px && !s.endsWith("px")) return false
        if (end <= 0) return false
        for (k in 0 until end) if (!CharClasses.isDigit(s[k])) return false
        return true
    }

    /** `^#?([\dA-Fa-f]{6}|[\dA-Fa-f]{3})$`. */
    private fun hexColor(s: String): Boolean {
        val a = if (s.startsWith("#")) 1 else 0
        val n = s.length - a
        if (n != 6 && n != 3) return false
        for (k in a until s.length) {
            val c = s[k]
            if (!(CharClasses.isDigit(c) || c in 'a'..'f' || c in 'A'..'F')) return false
        }
        return true
    }

    /** `parseInt` of digits: exact below 2^53, then as JavaScript reads the decimal. */
    private fun parseInteger(s: String): Double = JsNumber.parse(s)

    private companion object {
        val HELD_WORDS = arrayOf("acctitle", "accdescr")

        /**
         * Where [text] before [end] ends with something later text may still join across a line
         * break: `accTitle` or `accDescr` and white space (perhaps with their `:` or `{`), a point's
         * label and white space before the line break (`\s*:\s*\[` takes line breaks), or a `:`.
         * -1 when not.
         */
        fun heldStart(text: String, end: Int): Int {
            var q = end - 1
            while (q >= 0 && CharClasses.isJsSpace(text[q])) q--
            if (q < 0) return -1
            var r = q
            val punct = text[r] == ':' || text[r] == '{'
            if (punct) {
                r--
                while (r >= 0 && CharClasses.isJsSpace(text[r])) r--
            }
            if (r >= 0) {
                for (w in HELD_WORDS) {
                    val s = r - w.length + 1
                    if (s < 0) continue
                    var ok = true
                    for (k in w.indices) {
                        val c = text[s + k]
                        if (c != w[k] && !(c in 'A'..'Z' && c + 32 == w[k])) ok = false
                    }
                    if (ok) return s
                }
            }
            val trailing = q + 1 < end && text[q + 1] != '\n' && CharClasses.isJsSpace(text[q + 1])
            if (text[q] == ':' || trailing) {
                var s = q
                while (s > 0 && text[s - 1] != '\n') s--
                return s
            }
            return -1
        }
    }
}
