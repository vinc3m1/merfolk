package com.makeramen.merfolk.core

/**
 * Edge data: the text of `e1@{ … }` when `e1` is an edge's id, read as Mermaid 12.2.0's
 * `FlowDB.addVertex` reads it. Mermaid joins the `@{ }` text into one string and loads it with
 * js-yaml (`JSON_SCHEMA`): as `{\n` + text + `\n}` (a flow mapping) when the text has no line break,
 * else as text + `\n` (a block mapping). Only `animate`, `animation` and `curve` matter for an edge.
 *
 * This reads a small part of YAML, enough for edge data as Mermaid's docs and tests write it:
 * `key: value` entries, separated by commas on one line, or one per line with the same indentation;
 * keys like `animate`; values that are plain words (`true`, `fast`, `stepAfter`, `two words`), a
 * whole number of at most [MAX_DIGITS] digits, or a string in double quotes (no `\`) or single quotes (no `'`). Anything else is
 * [Parsed.unsupported], which strict mode rejects as not supported yet, so it never accepts text
 * Mermaid rejects. A key given twice is [Parsed.duplicate]: js-yaml rejects that.
 *
 * Port changes line by line to `EdgeData.swift`.
 */
internal object EdgeData {
    /** A value: its text as JavaScript's `String()` would give it, and whether JavaScript counts it as true. */
    class Value(val text: String, val truthy: Boolean)

    /** The entries in order; or [unsupported]; or the first key given twice. */
    class Parsed(val keys: List<String>, val values: List<Value>, val unsupported: Boolean, val duplicate: String?)

    private val UNSUPPORTED = Parsed(emptyList(), emptyList(), true, null)

    /** The most digits a whole number may have: every 15-digit number is a double, and JavaScript writes it back the same. */
    const val MAX_DIGITS: Int = 15

    fun parse(raw: String): Parsed {
        val keys = ArrayList<String>()
        val values = ArrayList<Value>()
        if (raw.indexOf('\n') < 0) {
            // A flow mapping: entries split at commas outside quotes.
            if (isBlank(raw, 0, raw.length)) return Parsed(keys, values, false, null)
            var start = 0
            var quote = '\u0000'
            var i = 0
            while (i <= raw.length) {
                val c = if (i < raw.length) raw[i] else ','
                if (quote != '\u0000') {
                    if (c == quote) quote = '\u0000'
                } else if (c == '"' || c == '\'') {
                    quote = c
                } else if (c == ',') {
                    if (!entry(raw, start, i, keys, values)) return UNSUPPORTED
                    start = i + 1
                }
                i++
            }
            if (quote != '\u0000') return UNSUPPORTED
        } else {
            // A block mapping: one entry per line, every line indented the same.
            var indent = -1
            var start = 0
            while (start <= raw.length) {
                var end = raw.indexOf('\n', start)
                if (end < 0) end = raw.length
                if (!isBlank(raw, start, end)) {
                    var k = start
                    while (k < end && raw[k] == ' ') k++
                    if (k < end && raw[k] == '\t') return UNSUPPORTED
                    if (indent < 0) indent = k - start
                    if (k - start != indent) return UNSUPPORTED
                    if (!entry(raw, k, end, keys, values)) return UNSUPPORTED
                }
                start = end + 1
            }
        }
        for (a in keys.indices) {
            for (b in 0 until a) {
                if (keys[a] == keys[b]) return Parsed(keys, values, false, keys[a])
            }
        }
        return Parsed(keys, values, false, null)
    }

    private fun isSpace(c: Char): Boolean = c == ' ' || c == '\t'

    private fun isBlank(s: String, start: Int, end: Int): Boolean {
        for (i in start until end) {
            if (!isSpace(s[i])) return false
        }
        return true
    }

    private fun isWordStart(c: Char): Boolean = c in 'A'..'Z' || c in 'a'..'z' || c == '_'

    private fun isWordPart(c: Char): Boolean = isWordStart(c) || c in '0'..'9' || c == '-' || c == '.'

    /** `key: value` in [s] from [start] to [end], white space around it allowed. */
    private fun entry(s: String, start: Int, end: Int, keys: MutableList<String>, values: MutableList<Value>): Boolean {
        var a = start
        var b = end
        while (a < b && isSpace(s[a])) a++
        while (b > a && isSpace(s[b - 1])) b--
        if (a == b || !isWordStart(s[a])) return false
        var k = a + 1
        while (k < b && isWordPart(s[k]) && s[k] != '.') k++
        if (k >= b || s[k] != ':') return false
        val key = s.substring(a, k)
        if (k + 1 < b && !isSpace(s[k + 1])) return false
        var v = k + 1
        while (v < b && isSpace(s[v])) v++
        val value = value(s, v, b) ?: return false
        keys.add(key)
        values.add(value)
        return true
    }

    /** The value in [s] from [start] to [end], trimmed; null when it is outside the part of YAML read here. */
    private fun value(s: String, start: Int, end: Int): Value? {
        if (start == end) return Value("null", false)
        val first = s[start]
        if (first == '"' || first == '\'') {
            if (end - start < 2 || s[end - 1] != first) return null
            for (i in start + 1 until end - 1) {
                if (s[i] == first || (first == '"' && s[i] == '\\')) return null
            }
            val text = s.substring(start + 1, end - 1)
            return Value(text, text.isNotEmpty())
        }
        if (first in '0'..'9') {
            for (i in start until end) {
                if (s[i] !in '0'..'9') return null
            }
            if (first == '0' && end - start > 1) return null
            // JavaScript's String() writes a number of more digits than a double holds exactly in
            // other digits (99999999999999999999 is 100000000000000000000): not read here.
            if (end - start > MAX_DIGITS) return null
            return Value(s.substring(start, end), first != '0')
        }
        // Plain words, one space or tab apart.
        var i = start
        var words = 0
        while (i < end) {
            if (!isWordStart(s[i])) return null
            while (i < end && isWordPart(s[i])) i++
            words++
            if (i < end) {
                if (!isSpace(s[i])) return null
                while (i < end && isSpace(s[i])) i++
            }
        }
        val text = s.substring(start, end)
        if (words == 1) {
            when (text) {
                "null", "Null", "NULL" -> return Value("null", false)
                "true", "True", "TRUE" -> return Value("true", true)
                "false", "False", "FALSE" -> return Value("false", false)
            }
        }
        return Value(text, true)
    }
}
