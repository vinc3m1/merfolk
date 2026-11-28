package com.makeramen.merfolk.core

// Shape data (`A@{ shape: cyl, label: "…" }`): the YAML subset merfolk reads, and what Mermaid 12.2.0's
// FlowDB.addVertex does with it. Internal. Port changes line by line to ShapeData.swift.
//
// Mermaid joins the block's text (flow.jison: a `"…"` string has each line break and the white space
// after it turned into `<br/>`) and loads it with js-yaml's JSON schema: `{` + newline + text +
// newline + `}` when the text has no line break, a block mapping (the text and a newline) when it has.
// merfolk reads the part of YAML that shape data uses: a flow mapping or a block mapping of plain,
// single-quoted and double-quoted scalars, and literal and folded block scalars. Anything else, and
// anything this reader cannot be sure js-yaml reads the same way, is [ShapeDataYaml.Outcome.unsupported]
// (`MF2004`); what js-yaml surely rejects (a key given twice, a bad escape, a non-printable
// character) is [ShapeDataYaml.Outcome.invalid] (`MF1007`). No recursion: nested collections are
// not supported.

/** A scalar value as js-yaml's JSON schema reads it. */
internal sealed class YamlScalar {
    class Text(val value: String) : YamlScalar()

    /** A decimal number, and the plain scalar it was written as (`-?(0|[1-9][0-9]*)(\.[0-9]+)?`). */
    class Number(val value: Double, val text: String) : YamlScalar()

    class Bool(val value: Boolean) : YamlScalar()

    object Null : YamlScalar()

    /** A plain scalar js-yaml reads as a number in a form merfolk does not convert (hex, `.inf`, `1_000`). */
    object OtherNumber : YamlScalar()

    /** JavaScript truthiness. */
    fun truthy(): Boolean = when (this) {
        is Text -> value.isNotEmpty()
        is Number -> value != 0.0 && !value.isNaN()
        is Bool -> value
        Null -> false
        OtherNumber -> true
    }
}

internal object ShapeDataYaml {
    /** The mapping, keys in order, or why there is none. */
    class Outcome(val values: LinkedHashMap<String, YamlScalar>?, val unsupported: String?, val invalid: String?)

    private fun ok(values: LinkedHashMap<String, YamlScalar>): Outcome = Outcome(values, null, null)

    private fun unsupported(why: String): Outcome = Outcome(null, why, null)

    private fun invalid(why: String): Outcome = Outcome(null, null, why)

    /** Loads Mermaid's joined shape data text as `FlowDB.addVertex` does. */
    fun load(metadata: String): Outcome {
        for (i in metadata.indices) {
            val c = metadata[i]
            val u = c.code
            if (u == 0x0D) return unsupported("a carriage return")
            if (nonPrintable(metadata, i)) return invalid("it holds a character YAML does not allow")
        }
        return if (metadata.indexOf('\n') < 0) flow(metadata) else block(metadata)
    }

    // js-yaml's PATTERN_NON_PRINTABLE.
    private fun nonPrintable(s: String, i: Int): Boolean {
        val u = s[i].code
        if (u <= 0x08 || u == 0x0B || u == 0x0C || (u in 0x0E..0x1F) || (u in 0x7F..0x84) || (u in 0x86..0x9F)) return true
        if (u == 0xFFFE || u == 0xFFFF) return true
        if (u in 0xD800..0xDBFF) return !(i + 1 < s.length && s[i + 1].code in 0xDC00..0xDFFF)
        if (u in 0xDC00..0xDFFF) return !(i > 0 && s[i - 1].code in 0xD800..0xDBFF)
        return false
    }

    private fun isBlank(c: Char): Boolean = c == ' ' || c == '\t'

    private fun isFlowIndicator(c: Char): Boolean = c == ',' || c == '[' || c == ']' || c == '{' || c == '}'

    // A plain key merfolk reads: a letter or `_`, then letters, digits, `_` and `-`. Other keys could
    // resolve to numbers or booleans, which js-yaml compares after resolving.
    private fun isKeyStart(c: Char): Boolean = (c in 'a'..'z') || (c in 'A'..'Z') || c == '_'

    private fun isKeyChar(c: Char): Boolean = isKeyStart(c) || (c in '0'..'9') || c == '-'

    // ---- The flow form: `{` newline text newline `}` ----

    private class Cursor(val s: String) {
        var i = 0
    }

    /** Skips spaces, tabs, line breaks and comments (`#` at a line start or after white space). */
    private fun skipFlowSpace(c: Cursor) {
        while (c.i < c.s.length) {
            val ch = c.s[c.i]
            if (isBlank(ch) || ch == '\n') {
                c.i++
                continue
            }
            if (ch == '#' && (c.i == 0 || isBlank(c.s[c.i - 1]) || c.s[c.i - 1] == '\n')) {
                while (c.i < c.s.length && c.s[c.i] != '\n') c.i++
                continue
            }
            break
        }
    }

    private fun flow(metadata: String): Outcome {
        val c = Cursor("{\n$metadata\n}")
        c.i = 1
        val values = LinkedHashMap<String, YamlScalar>()
        while (true) {
            skipFlowSpace(c)
            if (c.i >= c.s.length) return unsupported("an unclosed mapping")
            if (c.s[c.i] == '}') {
                c.i++
                break
            }
            // The key.
            val key: String
            val first = c.s[c.i]
            if (first == '"' || first == '\'') {
                val q = quoted(c, false)
                if (q.unsupported != null || q.invalid != null) return Outcome(null, q.unsupported, q.invalid)
                key = q.text ?: return unsupported("a key")
            } else {
                if (!isKeyStart(first)) return unsupported("a key that is not a name")
                val start = c.i
                while (c.i < c.s.length && isKeyChar(c.s[c.i])) c.i++
                key = c.s.substring(start, c.i)
            }
            while (c.i < c.s.length && isBlank(c.s[c.i])) c.i++
            if (c.i >= c.s.length || c.s[c.i] != ':') return unsupported("a key without a value")
            c.i++
            // A plain key needs white space or a flow indicator after its `:`; a quoted one may not.
            if (first != '"' && first != '\'' && c.i < c.s.length && !isBlank(c.s[c.i]) && c.s[c.i] != '\n' && !isFlowIndicator(c.s[c.i])) {
                return unsupported("a key without a value")
            }
            skipFlowSpace(c)
            if (c.i >= c.s.length) return unsupported("an unclosed mapping")
            val value: YamlScalar
            val v = c.s[c.i]
            if (v == ',' || v == '}') {
                value = YamlScalar.Null
            } else if (v == '"' || v == '\'') {
                val q = quoted(c, false)
                if (q.unsupported != null || q.invalid != null) return Outcome(null, q.unsupported, q.invalid)
                value = YamlScalar.Text(q.text ?: return unsupported("a value"))
            } else {
                val plain = flowPlain(c) ?: return unsupported("a value that is not plain text or a string")
                value = resolve(plain)
            }
            if (values.containsKey(key)) return invalid("the key '$key' is given twice")
            values[key] = value
            skipFlowSpace(c)
            if (c.i >= c.s.length) return unsupported("an unclosed mapping")
            if (c.s[c.i] == ',') {
                c.i++
                continue
            }
            if (c.s[c.i] == '}') {
                c.i++
                break
            }
            return unsupported("text after a value")
        }
        skipFlowSpace(c)
        if (c.i < c.s.length) return unsupported("text after the mapping")
        return ok(values)
    }

    /**
     * A plain scalar in flow context, on one line: up to `: `, a flow indicator, a comment or the line
     * end, trailing white space trimmed. Null when it starts with an indicator merfolk does not read.
     */
    private fun flowPlain(c: Cursor): String? {
        val s = c.s
        val first = s[c.i]
        if (!plainStart(s, c.i, true)) return null
        val start = c.i
        var end = c.i
        if (first == '-' || first == '?' || first == ':') c.i++
        while (c.i < s.length) {
            val ch = s[c.i]
            if (ch == '\n' || isFlowIndicator(ch)) break
            if (ch == ':' && (c.i + 1 >= s.length || isBlank(s[c.i + 1]) || s[c.i + 1] == '\n' || isFlowIndicator(s[c.i + 1]))) break
            if (ch == '#' && c.i > start && isBlank(s[c.i - 1])) break
            c.i++
            if (!isBlank(ch)) end = c.i
        }
        // A plain scalar may not go on to the next line here (merfolk does not fold them).
        if (c.i < s.length && s[c.i] == '\n') {
            var j = c.i
            while (j < s.length && (isBlank(s[j]) || s[j] == '\n')) j++
            if (j < s.length && s[j] != '}' && s[j] != ',' && s[j] != '#') return null
        }
        if (c.i < s.length && s[c.i] == ':') return null
        return s.substring(start, end)
    }

    /** Whether a plain scalar can start at [i]: not an indicator, or `-`, `?`, `:` before a safe character. */
    private fun plainStart(s: String, i: Int, flow: Boolean): Boolean {
        val ch = s[i]
        when (ch) {
            '-', '?', ':' -> {
                if (i + 1 >= s.length) return false
                val next = s[i + 1]
                return !(isBlank(next) || next == '\n' || (flow && isFlowIndicator(next)))
            }
            ',', '[', ']', '{', '}', '#', '&', '*', '!', '|', '>', '\'', '"', '%', '@', '`' -> return false
        }
        return !(isBlank(ch) || ch == '\n')
    }

    private class Quoted(val text: String?, val unsupported: String?, val invalid: String?)

    /**
     * A single- or double-quoted scalar starting at the cursor, which must close on the same line
     * ([block] form) or before the end ([block] false, where there is only one line anyway).
     */
    private fun quoted(c: Cursor, block: Boolean): Quoted {
        val s = c.s
        val q = s[c.i]
        c.i++
        val out = StringBuilder()
        while (true) {
            if (c.i >= s.length || s[c.i] == '\n') return Quoted(null, if (block) "a string over more than one line" else "an unclosed string", null)
            val ch = s[c.i]
            if (q == '\'') {
                if (ch == '\'') {
                    if (c.i + 1 < s.length && s[c.i + 1] == '\'') {
                        out.append('\'')
                        c.i += 2
                        continue
                    }
                    c.i++
                    return Quoted(withoutLoneSurrogates(out), null, null)
                }
                out.append(ch)
                c.i++
                continue
            }
            if (ch == '"') {
                c.i++
                return Quoted(withoutLoneSurrogates(out), null, null)
            }
            if (ch != '\\') {
                out.append(ch)
                c.i++
                continue
            }
            // An escape (YAML 1.2, as js-yaml reads them).
            if (c.i + 1 >= s.length || s[c.i + 1] == '\n') return Quoted(null, "a line break escaped in a string", null)
            val e = s[c.i + 1]
            c.i += 2
            val simple = when (e) {
                '0' -> "\u0000"
                'a' -> "\u0007"
                'b' -> "\b"
                't', '\t' -> "\t"
                'n' -> "\n"
                'v' -> "\u000B"
                'f' -> "\u000C"
                'r' -> "\r"
                'e' -> "\u001B"
                ' ' -> " "
                '"' -> "\""
                '/' -> "/"
                '\\' -> "\\"
                'N' -> "\u0085"
                '_' -> " "
                'L' -> " "
                'P' -> " "
                else -> null
            }
            if (simple != null) {
                out.append(simple)
                continue
            }
            val digits = when (e) {
                'x' -> 2
                'u' -> 4
                'U' -> 8
                else -> return Quoted(null, null, "it has an unknown escape '\\$e' in a string")
            }
            var code = 0L
            for (k in 0 until digits) {
                if (c.i >= s.length) return Quoted(null, null, "it has a bad escape in a string")
                val h = hexValue(s[c.i]) ?: return Quoted(null, null, "it has a bad escape in a string")
                code = code * 16 + h
                c.i++
            }
            if (code > 0x10FFFF) return Quoted(null, null, "it has a bad escape in a string")
            if (code >= 0x10000) {
                val v = code - 0x10000
                out.append((0xD800 + (v shr 10)).toInt().toChar())
                out.append((0xDC00 + (v and 0x3FF)).toInt().toChar())
            } else {
                out.append(code.toInt().toChar())
            }
        }
    }

    /**
     * The decoded string with each surrogate that is not half of a pair replaced by U+FFFD. js-yaml
     * keeps a lone surrogate that `\uD800` (or `\U0000DC00`) writes, but a Swift string cannot hold
     * one, so both languages replace it as Swift's UTF-16 decoding does: one U+FFFD per lone unit.
     */
    private fun withoutLoneSurrogates(b: StringBuilder): String {
        var i = 0
        while (i < b.length) {
            val u = b[i]
            if (u in '\uD800'..'\uDBFF' && i + 1 < b.length && b[i + 1] in '\uDC00'..'\uDFFF') {
                i += 2
                continue
            }
            if (u in '\uD800'..'\uDFFF') b.setCharAt(i, '\uFFFD')
            i++
        }
        return b.toString()
    }

    private fun hexValue(c: Char): Int? = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> null
    }

    /**
     * A plain scalar as js-yaml's JSON schema resolves it: null, a boolean, a number, or text. Only
     * the plain decimal number forms are converted; other forms js-yaml reads as numbers are
     * [YamlScalar.OtherNumber].
     */
    fun resolve(s: String): YamlScalar {
        when (s) {
            "", "~", "null", "Null", "NULL" -> return YamlScalar.Null
            "true", "True", "TRUE" -> return YamlScalar.Bool(true)
            "false", "False", "FALSE" -> return YamlScalar.Bool(false)
        }
        if (s.isEmpty()) return YamlScalar.Null
        val c0 = s[0]
        val numeric = c0 == '-' || c0 == '+' || c0 == '.' || (c0 in '0'..'9')
        if (!numeric) return YamlScalar.Text(s)
        // `-?(0|[1-9][0-9]*)(\.[0-9]+)?`: converted.
        var i = 0
        if (s[i] == '-') i++
        val intStart = i
        while (i < s.length && s[i] in '0'..'9') i++
        val intDigits = i - intStart
        var simple = intDigits > 0 && !(intDigits > 1 && s[intStart] == '0')
        if (simple && i < s.length && s[i] == '.') {
            i++
            val fracStart = i
            while (i < s.length && s[i] in '0'..'9') i++
            if (i == fracStart) simple = false
        }
        if (simple && i == s.length) return YamlScalar.Number(s.toDouble(), s)
        // Anything else that js-yaml might read as a number is not converted; the rest is text.
        if (mightBeNumber(s)) return YamlScalar.OtherNumber
        return YamlScalar.Text(s)
    }

    // A superset of js-yaml's int and float forms: only sign, digits, `_`, `.`, `e`, `x`, `o`, `b`,
    // hex digits, and `.inf` / `.nan` spellings.
    private fun mightBeNumber(s: String): Boolean {
        val lowered = StringBuilder(s.length)
        for (ch in s) lowered.append(if (ch in 'A'..'Z') ch + 32 else ch)
        val lower = lowered.toString()
        if (lower == ".inf" || lower == "-.inf" || lower == "+.inf" || lower == ".nan") return true
        var digit = false
        for (ch in s) {
            if (ch in '0'..'9') {
                digit = true
                continue
            }
            val ok = ch == '-' || ch == '+' || ch == '_' || ch == '.' || ch == 'x' || ch == 'X' || ch == 'o' || ch == 'O' ||
                (ch in 'a'..'f') || (ch in 'A'..'F')
            if (!ok) return false
        }
        return digit
    }

    // ---- The block form: the text and a newline ----

    private fun indentOf(line: String): Int {
        var k = 0
        while (k < line.length && line[k] == ' ') k++
        return k
    }

    /** Spaces and tabs only, or a comment after them. */
    private fun isEmptyLine(line: String): Boolean {
        var k = 0
        while (k < line.length && isBlank(line[k])) k++
        return k == line.length || line[k] == '#'
    }

    /**
     * The scalar a block (text with a line break) loads as when it holds no mapping but one scalar on
     * one line: a plain scalar (resolved as js-yaml's JSON schema does) or a quoted string, with at most
     * a comment after it; null when it holds anything else (a mapping, more lines, what merfolk cannot
     * read). js-yaml then returns that scalar as the document, not a mapping.
     */
    fun scalarDocument(metadata: String): YamlScalar? {
        if (metadata.indexOf('\n') < 0) return null
        for (i in metadata.indices) {
            if (metadata[i].code == 0x0D || nonPrintable(metadata, i)) return null
        }
        var only: String? = null
        for (line in metadata.split('\n')) {
            if (isEmptyLine(line)) continue
            if (only != null) return null
            only = line
        }
        val line = only ?: return null
        var start = 0
        while (start < line.length && line[start] == ' ') start++
        if (start >= line.length || line[start] == '\t') return null
        // `---` and `...` at the line start are document markers.
        if (start == 0 && (line.startsWith("---") || line.startsWith("..."))) return null
        val c = Cursor(line)
        c.i = start
        if (line[start] == '"' || line[start] == '\'') {
            val q = quoted(c, true)
            val text = q.text ?: return null
            val after = c.i
            while (c.i < line.length && isBlank(line[c.i])) c.i++
            if (c.i < line.length && (line[c.i] != '#' || c.i == after)) return null
            return YamlScalar.Text(text)
        }
        if (!plainStart(line, start, false)) return null
        var end = start
        while (c.i < line.length) {
            val ch = line[c.i]
            // `: ` (or a `:` ending the line) would make it a mapping.
            if (ch == ':' && (c.i + 1 >= line.length || isBlank(line[c.i + 1]))) return null
            if (ch == '#' && c.i > start && isBlank(line[c.i - 1])) break
            c.i++
            if (!isBlank(ch)) end = c.i
        }
        return resolve(line.substring(start, end))
    }

    private fun block(metadata: String): Outcome {
        val lines = (metadata + "\n").split('\n')
        val values = LinkedHashMap<String, YamlScalar>()
        var indent = -1
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (isEmptyLine(line)) {
                i++
                continue
            }
            val ind = indentOf(line)
            if (ind < line.length && line[ind] == '\t') return unsupported("a tab in the indentation")
            if (indent < 0) indent = ind
            if (ind != indent) return unsupported("an entry indented differently")
            val c = Cursor(line)
            c.i = ind
            // The key.
            val key: String
            val first = line[c.i]
            if (first == '"' || first == '\'') {
                val q = quoted(c, true)
                if (q.unsupported != null || q.invalid != null) return Outcome(null, q.unsupported, q.invalid)
                key = q.text ?: return unsupported("a key")
            } else {
                if (!isKeyStart(first)) return unsupported("a key that is not a name")
                val start = c.i
                while (c.i < line.length && isKeyChar(line[c.i])) c.i++
                key = line.substring(start, c.i)
            }
            while (c.i < line.length && isBlank(line[c.i])) c.i++
            if (c.i >= line.length || line[c.i] != ':') return unsupported("a key without a value")
            c.i++
            if (c.i < line.length && !isBlank(line[c.i])) return unsupported("a key without a value")
            while (c.i < line.length && isBlank(line[c.i])) c.i++
            var value: YamlScalar
            var next = i + 1
            if (c.i >= line.length || line[c.i] == '#') {
                // No value on the line: null, unless more indented lines follow (a nested collection).
                var j = i + 1
                while (j < lines.size && isEmptyLine(lines[j])) j++
                if (j < lines.size && indentOf(lines[j]) > indent) return unsupported("a nested collection")
                value = YamlScalar.Null
            } else {
                val v = line[c.i]
                if (v == '|' || v == '>') {
                    val scalar = blockScalar(lines, i, c, indent)
                    if (scalar.unsupported != null || scalar.invalid != null) return Outcome(null, scalar.unsupported, scalar.invalid)
                    value = YamlScalar.Text(scalar.text ?: return unsupported("a block scalar"))
                    next = scalar.next
                } else if (v == '"' || v == '\'') {
                    val q = quoted(c, true)
                    if (q.unsupported != null || q.invalid != null) return Outcome(null, q.unsupported, q.invalid)
                    value = YamlScalar.Text(q.text ?: return unsupported("a value"))
                    while (c.i < line.length && isBlank(line[c.i])) c.i++
                    if (c.i < line.length && line[c.i] != '#') return unsupported("text after a string")
                } else {
                    if (!plainStart(line, c.i, false)) return unsupported("a value that is not plain text or a string")
                    val start = c.i
                    var end = c.i
                    while (c.i < line.length) {
                        val ch = line[c.i]
                        if (ch == ':' && (c.i + 1 >= line.length || isBlank(line[c.i + 1]))) return unsupported("a nested mapping")
                        if (ch == '#' && c.i > start && isBlank(line[c.i - 1])) break
                        c.i++
                        if (!isBlank(ch)) end = c.i
                    }
                    value = resolve(line.substring(start, end))
                }
                if (next == i + 1) {
                    // A value may not go on to more indented lines (merfolk does not fold plain scalars).
                    var j = i + 1
                    while (j < lines.size && isEmptyLine(lines[j])) j++
                    if (j < lines.size && indentOf(lines[j]) > indent) return unsupported("a value over more than one line")
                }
            }
            if (values.containsKey(key)) return invalid("the key '$key' is given twice")
            values[key] = value
            i = next
        }
        return ok(values)
    }

    private class BlockScalar(val text: String?, val next: Int, val unsupported: String?, val invalid: String?)

    /**
     * A literal (`|`) or folded (`>`) block scalar whose header is at the cursor on line [at]:
     * its text after chomping, and the index of the first line after it.
     */
    private fun blockScalar(lines: List<String>, at: Int, c: Cursor, parent: Int): BlockScalar {
        val line = lines[at]
        val folded = line[c.i] == '>'
        c.i++
        var chomp = 0 // -1 strip, 0 clip, 1 keep
        var explicit = 0
        var k = 0
        while (k < 2 && c.i < line.length) {
            val ch = line[c.i]
            if ((ch == '-' || ch == '+') && chomp == 0) {
                chomp = if (ch == '-') -1 else 1
                c.i++
            } else if (ch in '1'..'9' && explicit == 0) {
                explicit = ch - '0'
                c.i++
            } else {
                break
            }
            k++
        }
        val header = c.i
        while (c.i < line.length && isBlank(line[c.i])) c.i++
        if (c.i < line.length && (line[c.i] != '#' || c.i == header)) return BlockScalar(null, at + 1, "text after a block scalar indicator", null)
        // Its lines: up to the first line with content at or left of the parent's indent.
        var end = at + 1
        while (end < lines.size) {
            val l = lines[end]
            if (l.isNotEmpty() && !isAllSpaces(l) && indentOf(l) <= parent) break
            end++
        }
        var blockIndent = if (explicit > 0) parent + explicit else -1
        val content = ArrayList<String>()
        for (j in at + 1 until end) {
            val l = lines[j]
            if (isAllSpaces(l)) {
                if (blockIndent >= 0 && l.length > blockIndent) return BlockScalar(null, end, "white space at the end of a block scalar line", null)
                content.add("")
                continue
            }
            val ind = indentOf(l)
            if (ind < l.length && l[ind] == '\t' && (blockIndent < 0 || ind < blockIndent)) return BlockScalar(null, end, "a tab in the indentation", null)
            if (blockIndent < 0) {
                blockIndent = ind
                // Leading empty lines may not be longer than the first line's indent.
                for (e in content.indices) {
                    if (lines[at + 1 + e].length > blockIndent) return BlockScalar(null, end, "white space at the end of a block scalar line", null)
                }
            }
            if (ind < blockIndent) return BlockScalar(null, end, "a block scalar line indented less than the first", null)
            val text = l.substring(blockIndent)
            if (folded && text.isNotEmpty() && isBlank(text[0])) return BlockScalar(null, end, "a more indented line in a folded block scalar", null)
            content.add(text)
        }
        // Trailing empty lines.
        var last = content.size - 1
        while (last >= 0 && content[last].isEmpty()) last--
        val trailing = content.size - 1 - last
        val sb = StringBuilder()
        if (folded) {
            var j = 0
            var pendingBreaks = 0
            var any = false
            while (j <= last) {
                val t = content[j]
                if (t.isEmpty()) {
                    pendingBreaks++
                } else {
                    if (any) {
                        if (pendingBreaks == 0) sb.append(' ') else for (b in 0 until pendingBreaks) sb.append('\n')
                    } else {
                        for (b in 0 until pendingBreaks) sb.append('\n')
                    }
                    sb.append(t)
                    any = true
                    pendingBreaks = 0
                }
                j++
            }
        } else {
            for (j in 0..last) {
                if (j > 0) sb.append('\n')
                sb.append(content[j])
            }
        }
        if (last >= 0) {
            if (chomp >= 0) sb.append('\n')
            if (chomp > 0) for (b in 0 until trailing) sb.append('\n')
        } else if (chomp > 0) {
            for (b in 0 until trailing) sb.append('\n')
        }
        return BlockScalar(sb.toString(), end, null, null)
    }

    private fun isAllSpaces(l: String): Boolean {
        for (ch in l) {
            if (ch != ' ') return false
        }
        return true
    }
}

/**
 * What one shape data block sets on its node, after Mermaid's checks: each field null when the block
 * does not set it (a missing or falsy value).
 *
 * @property label the label as given, kept as written; [markdown] is whether Mermaid reads it as Markdown.
 * @property labelBlank the given label is missing or only white space (Mermaid's `!doc.label?.trim()`),
 *   so an icon or image clears a label that is still the node's id.
 */
internal class ShapeFields(
    val shape: NodeShape?,
    val label: String?,
    val markdown: Boolean,
    val labelBlank: Boolean,
    val icon: String?,
    val image: String?,
    val form: String?,
    val pos: String?,
    val constraint: String?,
    val width: Double?,
    val height: Double?,
)

/** [ShapeData.read]'s answer: the fields, or a diagnostic code and message. */
internal class ShapeDataOutcome(val fields: ShapeFields?, val code: DiagnosticCode?, val message: String?)

internal object ShapeData {
    /**
     * Reads a shape data block's joined text, for a node ([forCluster] false) or for a subgraph that
     * is already closed (Mermaid keeps the data on the subgraph and checks nothing but the YAML).
     */
    fun read(metadata: String, forCluster: Boolean): ShapeDataOutcome {
        val loaded = ShapeDataYaml.load(metadata)
        if (loaded.invalid != null) {
            return ShapeDataOutcome(null, DiagnosticCode.INVALID_SHAPE_DATA, "Mermaid cannot read this shape data: ${loaded.invalid}")
        }
        val values = loaded.values
            ?: return ShapeDataOutcome(null, DiagnosticCode.UNSUPPORTED_SYNTAX, "Shape data with ${loaded.unsupported} is not supported yet")
        if (forCluster) return ShapeDataOutcome(null, null, null)
        var shape: NodeShape? = null
        val s = values["shape"]
        if (s != null && s.truthy()) {
            if (s !is YamlScalar.Text) return ShapeDataOutcome(null, DiagnosticCode.UNKNOWN_SHAPE, "No such shape: a shape name must be text")
            val name = s.value
            var upper = false
            for (ch in name) {
                if ((ch in 'A'..'Z') || ch == '_') upper = true
            }
            if (upper) return ShapeDataOutcome(null, DiagnosticCode.UNKNOWN_SHAPE, "No such shape: $name. Shape names should be lowercase.")
            shape = NodeShape.forName(name)
                ?: return ShapeDataOutcome(null, DiagnosticCode.UNKNOWN_SHAPE, "No such shape: $name.")
        }
        val label = text(values, "label")
        if (label.unsupported) return unsupportedValue("label")
        var markdown = false
        if (label.value != null) {
            val type = values["labelType"]
            val t = if (type is YamlScalar.Text) type.value else ""
            markdown = !(t == "text" || t == "string")
        }
        val raw = values["label"]
        val labelBlank = raw == null || raw is YamlScalar.Null || (raw is YamlScalar.Text && MermaidLexing.jsTrim(raw.value).isEmpty())
        val icon = text(values, "icon")
        if (icon.unsupported) return unsupportedValue("icon")
        val form = text(values, "form")
        if (form.unsupported) return unsupportedValue("form")
        val pos = text(values, "pos")
        if (pos.unsupported) return unsupportedValue("pos")
        val image = text(values, "img")
        if (image.unsupported) return unsupportedValue("img")
        // With an icon or image Mermaid calls `doc.label?.trim()`, which throws for `false` or `0`.
        if ((icon.value != null || image.value != null) && raw != null && raw !is YamlScalar.Null && raw !is YamlScalar.Text) {
            return unsupportedValue("label")
        }
        val constraint = text(values, "constraint")
        if (constraint.unsupported) return unsupportedValue("constraint")
        val width = number(values, "w")
        if (width.unsupported) return unsupportedValue("w")
        val height = number(values, "h")
        if (height.unsupported) return unsupportedValue("h")
        return ShapeDataOutcome(
            ShapeFields(shape, label.value, markdown, labelBlank, icon.value, image.value, form.value, pos.value, constraint.value, width.value, height.value),
            null,
            null,
        )
    }

    private fun unsupportedValue(key: String): ShapeDataOutcome =
        ShapeDataOutcome(null, DiagnosticCode.UNSUPPORTED_SYNTAX, "Shape data with a '$key' that merfolk cannot read is not supported yet")

    private class TextField(val value: String?, val unsupported: Boolean)

    private class NumberField(val value: Double?, val unsupported: Boolean)

    // A field Mermaid uses when truthy: text here (a number or `true` would reach Mermaid's code as one).
    private fun text(values: Map<String, YamlScalar>, key: String): TextField {
        val v = values[key] ?: return TextField(null, false)
        if (!v.truthy()) return TextField(null, false)
        if (v is YamlScalar.Text) return TextField(v.value, false)
        return TextField(null, true)
    }

    // `w` and `h`: Mermaid's `Number(doc.w)` when truthy. A plain number, or text that is one. A
    // number too large for a double (Infinity to Mermaid, `null` in its recorded database) is left
    // unset, so the model only holds finite sizes.
    private fun number(values: Map<String, YamlScalar>, key: String): NumberField {
        val v = values[key] ?: return NumberField(null, false)
        if (!v.truthy()) return NumberField(null, false)
        if (v is YamlScalar.Number) return NumberField(if (v.value.isFinite()) v.value else null, false)
        if (v is YamlScalar.Text) {
            val r = ShapeDataYaml.resolve(v.value)
            if (r is YamlScalar.Number && r.value != 0.0) return NumberField(if (r.value.isFinite()) r.value else null, false)
        }
        return NumberField(null, true)
    }
}
