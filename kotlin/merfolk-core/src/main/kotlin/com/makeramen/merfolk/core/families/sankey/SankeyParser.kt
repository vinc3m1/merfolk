package com.makeramen.merfolk.core

// The Sankey diagram parser: internal. Port changes line by line to SankeyParser.swift.
//
// After Mermaid 12.2.0's sankey.jison grammar, sankeyUtils.ts (prepareTextForParsing) and sankeyDB.ts,
// MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist (see THIRD_PARTY_NOTICES.md). Mermaid's text goes
// through its preprocessing ([MermaidSource]), its entity encoding ([ClassEntityText]) and then
// prepareTextForParsing, whose patterns are written without the `m` flag: `^[^\S\n\r]+|[^\S\n\r]+$`
// trims only the whole text's two ends (not each row, as its comment says), runs of line breaks become
// one `\n` (inside quoted fields too), and the text is trimmed. The lexer is Jison's, first rule wins:
//
// - `sankey-beta`, then `sankey`, ASCII case-insensitive, only at the start (the detector has already
//   asked for a lower-case `sankey`);
// - then, outside quotes: the end, `\n` (NEWLINE), `,`, `"` (opens a quoted field), and TEXTDATA*:
//   printable ASCII but `"` and `,` (`[ -!#-+--~]`), which matches the
//   empty string too, so at any other character (a tab, `é`, an entity Mermaid encoded) Jison hands the
//   parser the same empty token again and the parse fails;
// - inside quotes: `"` not followed by `"` closes, before anything else (so `""` right after the opening
//   quote is an empty field, which the grammar rejects), then TEXTDATA, `,`, line breaks and `""` pairs.
//
// The grammar is `SANKEY NEWLINE record (NEWLINE record)* EOF?`, a record three fields with two commas
// between them, so a sankey needs at least one record, a row of spaces between records fails, and
// white space around a field is part of it (`A , B` names `A ` and ` B`, which the database trims). A
// name is the field trimmed with each `""` read as `"`; the value is `parseFloat` of the field trimmed
// (`12abc` is 12, `abc` NaN). Nodes are made in the order records name them, source before target.
//
// merfolk's changes: merfolk's diagnostics, statement spans, limits and lenient mode (a bad record is
// skipped through its line break). Mermaid's sanitizeText (DOMPurify) on names is not ported.

internal class SankeyParser(private val ctx: ParseContext) {
    private val enc = ClassEntityText(ctx.text)

    /** prepareTextForParsing of the encoded text. */
    private val p: String

    /** For each index of [p] (and one past its end), the index of the encoded text it comes from. */
    private val pmap: IntArray

    private val nodeIds = ArrayList<String>()
    private val nodeRanges = ArrayList<SourceRange>()
    private val nodeIndex = HashMap<String, Int>() // lookup only, never iterated
    private val links = ArrayList<SankeyLink>()

    init {
        val t = enc.text
        val out = StringBuilder(t.length)
        val map = IntArray(t.length + 1)
        var i = 0
        // Runs of line breaks become one `\n`.
        while (i < t.length) {
            val c = t[i]
            if (c == '\n' || c == '\r') {
                map[out.length] = i
                out.append('\n')
                while (i < t.length && (t[i] == '\n' || t[i] == '\r')) i++
                continue
            }
            map[out.length] = i
            out.append(c)
            i++
        }
        // Then JavaScript's trim.
        var a = 0
        var b = out.length
        while (a < b && CharClasses.isJsSpace(out[a])) a++
        while (b > a && CharClasses.isJsSpace(out[b - 1])) b--
        p = out.substring(a, b)
        pmap = IntArray(p.length + 1)
        for (k in 0 until p.length) pmap[k] = map[a + k]
        pmap[p.length] = if (p.isEmpty()) 0 else map[a + p.length - 1] + 1
    }

    fun parse(): ParseResult {
        val section = SankeyConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        var i = header()
        while (i >= 0 && i < p.length && !ctx.stopped) {
            if (!ctx.step(pmap[i])) break
            i = record(i)
        }
        if (ctx.rejected) return ctx.result(null)
        val nodes = ArrayList<SankeyNode>(nodeIds.size)
        for (k in nodeIds.indices) nodes.add(SankeyNode(nodeIds[k], "node:" + nodeIds[k], nodeRanges[k]))
        return ctx.result(SankeyModel(nodes, ArrayList(links), section.settings(), reader?.title, reader?.themeVariables() ?: emptyList()))
    }

    // ---- Positions ----

    /** The cleaned text's index of [p] index [k]. */
    private fun at(k: Int): Int = if (k >= p.length) enc.start(pmap[p.length]) else enc.start(pmap[k])

    /** The cleaned text's end of the [p] range `[s, e)`. */
    private fun endAt(s: Int, e: Int): Int = if (e <= s) at(s) else enc.end(pmap[s], pmap[e - 1] + 1)

    /** Whether the source holds a line break after [p] index [k], which is the end of [p] or a `\n` there. */
    private fun lineBreakAfter(k: Int): Boolean {
        if (k < p.length) return p[k] == '\n'
        var q = endAt(0, p.length)
        while (q < ctx.virtualNewline) {
            if (ctx.text[q] == '\n') return true
            q++
        }
        return false
    }

    // ---- The header ----

    /** `sankey-beta` or `sankey` and its line break: the index of the first record, or -1. */
    private fun header(): Int {
        val len = if (asciiAt(0, "sankey-beta")) 11 else if (asciiAt(0, "sankey")) 6 else 0
        if (len == 0) {
            // The detector asks for `sankey`, so this does not happen; kept for safety.
            problem(0, minOf(1, p.length), "Expected 'sankey' or 'sankey-beta', found ${describe(0)}")
            return -1
        }
        val word = p.substring(0, len)
        if (len < p.length && p[len] == '\n') {
            ctx.addStatement(at(0), endAt(0, len + 1), StatementKind.HEADER, true)
            return len + 1
        }
        if (len >= p.length) {
            problem(len, len, "Expected a line break and a link such as 'A,B,10' after '$word', found the end of the input")
            ctx.addStatement(at(0), spanEnd(0, len), StatementKind.HEADER, lineBreakAfter(len))
            return -1
        }
        if (!textData(p[len]) && p[len] != ',' && p[len] != '"') {
            unrecognized(len)
        } else {
            problem(len, tokenEnd(len), "Expected a line break after '$word', found ${describe(len)}")
        }
        if (ctx.stopped) return -1
        // Lenient: skip the rest of the line.
        val e = lineEnd(len)
        ctx.addStatement(at(0), endAt(0, if (e < p.length) e + 1 else e), StatementKind.HEADER, lineBreakAfter(e))
        return if (e < p.length) e + 1 else -1
    }

    // ---- Records ----

    /** One record starting at [s] and its line break: the index after it, or -1 to stop. */
    private fun record(s: Int): Int {
        val fields = IntArray(6)
        var k = s
        for (f in 0 until 3) {
            val e = field(k, f)
            if (e < 0) return skip(s, -e - 1)
            fields[f * 2] = k
            fields[f * 2 + 1] = e
            k = e
            if (f < 2) {
                if (k < p.length && p[k] == ',') {
                    k++
                    continue
                }
                val what = if (f == 0) "',' and the target after the source" else "',' and the value after the target"
                return fail(s, k, what)
            }
        }
        if (k < p.length && p[k] != '\n') return fail(s, k, "a line break after the value")
        // The record parsed: Mermaid's action makes the source, then the target, then the link.
        val source = node(fields[0], fields[1], s, k) ?: return -1
        val target = node(fields[2], fields[3], s, k) ?: return -1
        if (ctx.overLimit(links.size, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "links", at(s), endAt(s, k))) return -1
        val value = JsNumber.parseFloat(MermaidLexing.jsTrim(fieldText(fields[4], fields[5])))
        links.add(SankeyLink("link:" + links.size, source, target, value, ctx.range(at(s), endAt(s, k))))
        val complete = lineBreakAfter(k)
        ctx.addStatement(at(s), if (k < p.length) endAt(s, k + 1) else spanEnd(s, k), StatementKind.GRAPH, complete)
        return if (k < p.length) k + 1 else -1
    }

    /** The end of a statement that runs to the end of [p]: through the source's line break after it, if any. */
    private fun spanEnd(s: Int, k: Int): Int {
        val e = endAt(s, k)
        var q = e
        while (q < ctx.virtualNewline) {
            if (ctx.text[q] == '\n') return q + 1
            q++
        }
        return e
    }

    /** The node a field names, made when it is new: its index, or null at a limit. */
    private fun node(fs: Int, fe: Int, s: Int, k: Int): Int? {
        val id = MermaidLexing.jsTrim(fieldText(fs, fe)).replace("\"\"", "\"")
        val known = nodeIndex[id]
        if (known != null) return known
        if (ctx.overLimit(nodeIds.size, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "nodes", at(s), endAt(s, k))) return null
        nodeIndex[id] = nodeIds.size
        nodeIds.add(id)
        nodeRanges.add(ctx.range(at(fs), endAt(fs, fe)))
        return nodeIds.size - 1
    }

    /** A field's text: a quoted field without its quotes (`""` still doubled), else as written. */
    private fun fieldText(fs: Int, fe: Int): String =
        if (fe > fs && p[fs] == '"') p.substring(fs + 1, fe - 1) else p.substring(fs, fe)

    /**
     * The field at [k] (number [f]: source, target, value): its end, or `-(at + 1)` after reporting the
     * problem at `at`.
     */
    private fun field(k: Int, f: Int): Int {
        val name = when (f) {
            0 -> "a source node"
            1 -> "a target node"
            else -> "a value"
        }
        if (k >= p.length || p[k] == '\n' || p[k] == ',') {
            problem(k, tokenEnd(k), "Expected $name, found ${describe(k)}")
            return -(k + 1)
        }
        if (p[k] == '"') return quoted(k)
        var e = k
        while (e < p.length && textData(p[e])) e++
        if (e == k) {
            unrecognized(k)
            return -(k + 1)
        }
        return e
    }

    /** A quoted field opening at [k]: its end after the closing quote, or `-(at + 1)` after the problem. */
    private fun quoted(k: Int): Int {
        val j = k + 1
        // `"` not followed by `"` closes before anything else is read: an empty field.
        if (j < p.length && p[j] == '"' && !(j + 1 < p.length && p[j + 1] == '"')) {
            problem(k, j + 1, "A quoted field needs text between its quotes")
            return -(k + 1)
        }
        var e = j
        while (e < p.length) {
            val c = p[e]
            if (textData(c) || c == ',' || c == '\n' || c == '\r') {
                e++
            } else if (c == '"' && e + 1 < p.length && p[e + 1] == '"') {
                e += 2
            } else {
                break
            }
        }
        if (e < p.length && p[e] == '"' && e > j) return e + 1
        if (e >= p.length) {
            ctx.problem(DiagnosticCode.UNTERMINATED, "A quoted field is not closed with '\"'", at(k), endAt(k, p.length))
            return -(p.length + 1)
        }
        unrecognized(e)
        return -(e + 1)
    }

    /** A problem at [k] where the parser wanted [what], after the record that started at [s]: skips it. */
    private fun fail(s: Int, k: Int, what: String): Int {
        if (k < p.length && !textData(p[k]) && p[k] != ',' && p[k] != '"' && p[k] != '\n') {
            unrecognized(k)
        } else {
            problem(k, tokenEnd(k), "Expected $what, found ${describe(k)}")
        }
        return skip(s, k)
    }

    /**
     * Lenient mode's skip over a record that started at [s] and failed at [k]: through the next line
     * break (to the end after an unclosed quote). Records the statement as skipped. -1 to stop.
     */
    private fun skip(s: Int, k: Int): Int {
        if (ctx.stopped) return -1
        val e = if (k >= p.length) p.length else lineEnd(k)
        ctx.addStatement(at(s), if (e < p.length) endAt(s, e + 1) else spanEnd(s, e), StatementKind.SKIPPED, e < p.length)
        return if (e < p.length) e + 1 else -1
    }

    /** The next `\n` of [p] at or after [k], or its end. */
    private fun lineEnd(k: Int): Int {
        var e = k
        while (e < p.length && p[e] != '\n') e++
        return e
    }

    // ---- Problems ----

    private fun problem(s: Int, e: Int, message: String) {
        if (s >= p.length) {
            val v = ctx.virtualNewline
            ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, v, v)
            return
        }
        ctx.problem(DiagnosticCode.UNEXPECTED_TOKEN, message, at(s), endAt(s, e))
    }

    /**
     * `MF1004` for the character at [k], which no rule of Mermaid's sankey lexer reads: Jison's empty
     * text token, given again, fails the parse there. An entity code Mermaid encoded is named as written.
     */
    private fun unrecognized(k: Int) {
        val ts = pmap[k]
        val s = enc.start(ts)
        if (enc.text[ts] == 'ﬂ' && s < ctx.text.length && ctx.text[s] == '#') {
            // The placeholder of `#name;`: back to the source's entity code.
            var e = s
            while (e < ctx.text.length && ctx.text[e] != ';') e++
            val code = ctx.text.substring(s, minOf(e + 1, ctx.text.length))
            ctx.problem(
                DiagnosticCode.UNRECOGNIZED_TEXT,
                "Unrecognized text '${ctx.quote(code)}': Mermaid encodes an entity code as characters a Sankey field cannot hold",
                s, minOf(e + 1, ctx.text.length),
            )
            return
        }
        val c = p[k]
        val e = if (Character.isHighSurrogate(c) && k + 1 < p.length && Character.isLowSurrogate(p[k + 1])) k + 2 else k + 1
        val shown = if (c == '\t') "a tab" else if (c.code < 0x20 || c.code == 0x7F) "U+" + hex4(c.code) else "'" + p.substring(k, e) + "'"
        ctx.problem(DiagnosticCode.UNRECOGNIZED_TEXT, "Unrecognized text $shown: a Sankey field holds printable ASCII only", s, endAt(k, e))
    }

    private fun hex4(v: Int): String {
        val digits = "0123456789ABCDEF"
        val sb = StringBuilder(4)
        for (shift in intArrayOf(12, 8, 4, 0)) sb.append(digits[(v shr shift) and 15])
        return sb.toString()
    }

    /** What the lexer would read at [k], for messages. */
    private fun describe(k: Int): String {
        if (k >= p.length) return "the end of the input"
        return when (p[k]) {
            '\n' -> "a line break"
            ',' -> "','"
            '"' -> "'\"'"
            else -> "'" + ctx.quote(p.substring(k, tokenEnd(k))) + "'"
        }
    }

    /** The end of the token at [k]: one character for a separator or quote, else the run of TEXTDATA. */
    private fun tokenEnd(k: Int): Int {
        if (k >= p.length) return k
        val c = p[k]
        if (c == '\n' || c == ',' || c == '"' || !textData(c)) return k + 1
        var e = k
        while (e < p.length && textData(p[e])) e++
        return e
    }

    /** [word] at [k] of [p], ASCII letters in either case (Jison's `case-insensitive`). */
    private fun asciiAt(k: Int, word: String): Boolean {
        if (k + word.length > p.length) return false
        for (i in word.indices) {
            var c = p[k + i]
            if (c in 'A'..'Z') c += 32
            if (c != word[i]) return false
        }
        return true
    }

    internal companion object {
        /** RFC 4180's TEXTDATA as the grammar writes it: printable ASCII but `"` and `,`. */
        fun textData(c: Char): Boolean = c.code in 0x20..0x7E && c != '"' && c != ','
    }
}

/**
 * The `sankey:` settings ([SankeySettings]), as the frontmatter's `config:` and directives give them,
 * a later one over an earlier one (`nodeColors` merged key by key, as Mermaid's deep merge does). A value
 * of the wrong kind, or one merfolk cannot draw with, is `MF2008` and keeps the default.
 */
internal class SankeyConfigSection : ConfigSection() {
    override val key: String get() = "sankey"
    override val directiveConfigKey: String get() = "sankey"

    private var width = 600.0
    private var height = 400.0
    private var nodeWidth = 10.0
    private var nodePadding = 12.0
    private var alignment = SankeyAlignment.JUSTIFY
    private var showValues = true
    private var prefix = ""
    private var suffix = ""
    private var labelStyle = SankeyLabelStyle.LEGACY
    private var linkColor = "gradient"
    private val colorIds = ArrayList<String>()
    private val colorValues = ArrayList<String>()

    override fun clear() {
        width = 600.0
        height = 400.0
        nodeWidth = 10.0
        nodePadding = 12.0
        alignment = SankeyAlignment.JUSTIFY
        showValues = true
        prefix = ""
        suffix = ""
        labelStyle = SankeyLabelStyle.LEGACY
        linkColor = "gradient"
        colorIds.clear()
        colorValues.clear()
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            val ks = map.keyStarts[i]
            val ke = map.keyEnds[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "width" -> width = 600.0
                    "height" -> height = 400.0
                    "nodeWidth" -> nodeWidth = 10.0
                    "nodePadding" -> nodePadding = 12.0
                    "nodeAlignment" -> alignment = SankeyAlignment.JUSTIFY
                    "showValues" -> showValues = true
                    "prefix" -> prefix = ""
                    "suffix" -> suffix = ""
                    "labelStyle" -> labelStyle = SankeyLabelStyle.LEGACY
                    "linkColor" -> linkColor = "gradient"
                    "nodeColors" -> {
                        colorIds.clear()
                        colorValues.clear()
                    }
                }
                continue
            }
            when (key) {
                "width", "height" -> {
                    val d = number(v)
                    if (d == null || !(d >= 1.0 && d <= MAX_EXTENT)) {
                        reader.ignoredValue("sankey.$key", "merfolk draws a chart from 1 to 10,000 points", ks, ke)
                    } else if (key == "width") {
                        width = d
                    } else {
                        height = d
                    }
                }
                "nodeWidth", "nodePadding" -> {
                    val d = number(v)
                    if (d == null || !(d >= 0.0 && d <= MAX_GAP)) {
                        reader.ignoredValue("sankey.$key", "merfolk takes a number from 0 to 1,000", ks, ke)
                    } else if (key == "nodeWidth") {
                        nodeWidth = d
                    } else {
                        nodePadding = d
                    }
                }
                "nodeAlignment" -> {
                    val a = if (v.kind == ConfigValue.STRING) ALIGNMENTS[v.text] else null
                    if (a == null) reader.ignoredValue("sankey.$key", "it is not justify, left, right or center", ks, ke) else alignment = a
                }
                "labelStyle" -> {
                    val s = if (v.kind != ConfigValue.STRING) null else if (v.text == "legacy") SankeyLabelStyle.LEGACY else if (v.text == "outlined") SankeyLabelStyle.OUTLINED else null
                    if (s == null) reader.ignoredValue("sankey.$key", "it is not legacy or outlined", ks, ke) else labelStyle = s
                }
                "showValues" -> {
                    if (v.kind == ConfigValue.BOOL) showValues = v.text == "true" else reader.ignoredValue("sankey.$key", "it is not true or false", ks, ke)
                }
                "prefix", "suffix" -> {
                    if (v.kind != ConfigValue.STRING) {
                        reader.ignoredValue("sankey.$key", "it is not text", ks, ke)
                    } else if (key == "prefix") {
                        prefix = v.text
                    } else {
                        suffix = v.text
                    }
                }
                "linkColor" -> {
                    // Mermaid hands any other text to SVG as the links' stroke: one SVG cannot paint
                    // leaves them unstroked, and merfolk keeps it to draw them so.
                    if (v.kind != ConfigValue.STRING) {
                        reader.ignoredValue("sankey.$key", "it is not gradient, source, target or a colour", ks, ke)
                    } else {
                        if (v.text != "gradient" && v.text != "source" && v.text != "target" && ThemeColor.parseOverride(v.text) == null) {
                            reader.ignoredValue("sankey.$key", "it is not gradient, source, target or a colour, so the links have no stroke, as in Mermaid", ks, ke)
                        }
                        linkColor = v.text
                    }
                }
                "nodeColors" -> {
                    if (v.kind != ConfigValue.MAP) {
                        reader.ignoredValue("sankey.$key", "it is not a map of node names to colours", ks, ke)
                    } else {
                        for (j in v.keys.indices) {
                            val c = v.values[j]
                            if (c.kind == ConfigValue.NULL) continue
                            if (c.kind != ConfigValue.STRING) {
                                reader.ignoredValue("sankey.nodeColors." + v.keys[j], "it is not a colour", v.keyStarts[j], v.keyEnds[j])
                                continue
                            }
                            // Text SVG cannot paint is kept, as Mermaid keeps it: the node takes no
                            // palette slot and is drawn in the colour SVG falls back to.
                            if (ThemeColor.parseOverride(c.text) == null) {
                                reader.ignoredValue("sankey.nodeColors." + v.keys[j], "it is not a colour, so the node is drawn in the text colour, as in Mermaid", v.keyStarts[j], v.keyEnds[j])
                            }
                            val at = colorIds.indexOf(v.keys[j])
                            if (at >= 0) {
                                colorValues[at] = c.text
                            } else {
                                colorIds.add(v.keys[j])
                                colorValues.add(c.text)
                            }
                        }
                    }
                }
                "useMaxWidth" -> reader.ignoredValue("sankey.$key", "the views fit the diagram to their width", ks, ke)
                else -> reader.ignored("sankey.$key", ks, ke)
            }
        }
    }

    /** A YAML or JSON number as JavaScript holds it, or null for another kind or one that is not finite. */
    private fun number(v: ConfigValue): Double? {
        if (v.kind != ConfigValue.NUMBER) return null
        val d = v.text.toDoubleOrNull() ?: return null
        return if (d.isNaN() || d.isInfinite()) null else d
    }

    fun settings(): SankeySettings {
        val colors = ArrayList<SankeyNodeColor>(colorIds.size)
        for (k in colorIds.indices) colors.add(SankeyNodeColor(colorIds[k], colorValues[k]))
        val s = SankeySettings(width, height, nodeWidth, nodePadding, alignment, showValues, prefix, suffix, labelStyle, linkColor, colors)
        return if (s == SankeySettings.DEFAULT) SankeySettings.DEFAULT else s
    }

    private companion object {
        const val MAX_EXTENT = 10000.0
        const val MAX_GAP = 1000.0
        val ALIGNMENTS: Map<String, SankeyAlignment> = mapOf(
            "justify" to SankeyAlignment.JUSTIFY,
            "left" to SankeyAlignment.LEFT,
            "right" to SankeyAlignment.RIGHT,
            "center" to SankeyAlignment.CENTER,
        )
    }
}
