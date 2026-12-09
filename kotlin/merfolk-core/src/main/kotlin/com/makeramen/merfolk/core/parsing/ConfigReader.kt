package com.makeramen.merfolk.core

// Source configuration: YAML frontmatter and `%%{init: …}%%` directives, read as Mermaid 12.2.0 reads
// them (js-yaml's JSON schema for the frontmatter, JSON.parse for directives), and the settings merfolk
// takes from them: the reader every family uses ([ConfigReader], the JSON and YAML readers and the
// [ConfigSection] each family reads its own object with), and the flowchart's settings ([FlowConfig],
// preview API, so it keeps its name). Port changes line by line to ConfigReader.swift. No recursion
// on input depth: both readers keep an explicit stack.

/**
 * One source `themeVariables` entry, for the theme resolver (theming doc, section 4, level 3).
 *
 * @property name a Mermaid `themeVariables` name; a nested object's members are `object.member` and an
 *   array's items `name[i]`, as the resolver takes them.
 * @property value the value as written (a number or `true` as its text).
 * @property range where the value is in the source.
 */
@MerfolkPreview
public class ThemeVariable(public val name: String, public val value: String, public val range: SourceRange) {
    override fun equals(other: Any?): Boolean =
        other is ThemeVariable && name == other.name && value == other.value && range == other.range

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + value.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "ThemeVariable($name=$value)"
}

/**
 * The settings merfolk takes from the source's frontmatter `config:` and `%%{init}%%` directives (later
 * ones win, directives over frontmatter, as in Mermaid). Every other key is ignored with an `MF2008` info
 * diagnostic.
 *
 * @property themeVariables `themeVariables`, in the order first written; a later value of the same name replaces the earlier.
 * @property curve `flowchart.curve`: the default edge curve, under `linkStyle … interpolate`.
 * @property nodeSpacing `flowchart.nodeSpacing`, a number; null for merfolk's default.
 * @property rankSpacing `flowchart.rankSpacing`, a number; null for merfolk's default.
 * @property wrappingWidth `flowchart.wrappingWidth`: where node labels wrap; null for merfolk's default.
 * @property markdownAutoWrap `markdownAutoWrap`: false keeps Markdown labels on the lines they are written on.
 * @property inheritDir `flowchart.inheritDir`: a subgraph without a `direction` takes the diagram's.
 */
@MerfolkPreview
public class FlowConfig(
    public val themeVariables: List<ThemeVariable> = emptyList(),
    public val curve: String? = null,
    public val nodeSpacing: Double? = null,
    public val rankSpacing: Double? = null,
    public val wrappingWidth: Double? = null,
    public val markdownAutoWrap: Boolean = true,
    public val inheritDir: Boolean = false,
) {
    override fun equals(other: Any?): Boolean =
        other is FlowConfig && themeVariables == other.themeVariables && curve == other.curve &&
            nodeSpacing == other.nodeSpacing && rankSpacing == other.rankSpacing && wrappingWidth == other.wrappingWidth &&
            markdownAutoWrap == other.markdownAutoWrap && inheritDir == other.inheritDir

    override fun hashCode(): Int {
        var result = themeVariables.hashCode()
        result = 31 * result + (curve?.hashCode() ?: 0)
        result = 31 * result + (nodeSpacing?.hashCode() ?: 0)
        result = 31 * result + (rankSpacing?.hashCode() ?: 0)
        result = 31 * result + (wrappingWidth?.hashCode() ?: 0)
        result = 31 * result + markdownAutoWrap.hashCode()
        result = 31 * result + inheritDir.hashCode()
        return result
    }

    override fun toString(): String =
        "FlowConfig(themeVariables=$themeVariables, curve=$curve, nodeSpacing=$nodeSpacing, rankSpacing=$rankSpacing, " +
            "wrappingWidth=$wrappingWidth, markdownAutoWrap=$markdownAutoWrap, inheritDir=$inheritDir)"

    public companion object {
        @JvmField
        public val DEFAULT: FlowConfig = FlowConfig()

        /** The curves merfolk draws as named (Pele's): every other name is drawn as the default smooth curve. */
        @JvmField
        public val DRAWN_CURVES: List<String> = listOf("basis", "linear", "step", "stepBefore", "stepAfter")
    }
}

/** A value read from YAML or JSON. Offsets are into the original source. */
internal class ConfigValue(val kind: Int, val text: String, val start: Int, var end: Int) {
    /** A map's keys, in order (a repeated key appears again: the last one wins). */
    val keys = ArrayList<String>()
    val keyStarts = ArrayList<Int>()
    val keyEnds = ArrayList<Int>()

    /** A map's values, by key index, or a list's items. */
    val values = ArrayList<ConfigValue>()

    /** The last value of [key] in a map, or null. */
    fun get(key: String): ConfigValue? {
        var i = keys.size - 1
        while (i >= 0) {
            if (keys[i] == key) return values[i]
            i--
        }
        return null
    }

    /** JavaScript truthiness: false, 0, "" and null are false. */
    fun truthy(): Boolean = when (kind) {
        BOOL -> text == "true"
        NULL -> false
        STRING -> text.isNotEmpty()
        NUMBER -> {
            val d = text.toDoubleOrNull()
            d != null && d != 0.0 && !d.isNaN()
        }
        else -> true
    }

    companion object {
        const val MAP = 0
        const val LIST = 1
        const val STRING = 2
        const val NUMBER = 3
        const val BOOL = 4
        const val NULL = 5
    }
}

/** A problem a reader found: an offset into the original source and a message. */
internal class ConfigProblem(val start: Int, val end: Int, val message: String)

/**
 * What reading a source's configuration costs (docs/design/2026-12-01-render-limits.md): the text of
 * its frontmatter and of each directive, a unit per [TextCharge.UNITS] UTF-16 units before it is read,
 * as a statement's ([ParseContext.step]); and a unit per item read (a JSON value, a YAML line or flow
 * entry, a theme variable kept), charged and checked every [CHECK_ITEMS] items, so a list or map of
 * thousands of items in one statement is paid for as it is read. [charge] is the parse's; once it has
 * said stop, every charge is false and the readers stop.
 */
internal class ConfigCharge(private val charge: (Long) -> Boolean) {
    /** The parse's Control said stop. */
    var stopped = false
        private set

    private var items = 0L

    /** Charges [length] UTF-16 units of text about to be read; false once stopped. */
    fun text(length: Int): Boolean = units(length.toLong() / TextCharge.UNITS)

    /** Counts one item read: a check, charged [CHECK_ITEMS] units, every [CHECK_ITEMS] items; false once stopped. */
    fun item(): Boolean {
        if (stopped) return false
        if (++items % CHECK_ITEMS != 0L) return true
        return units(CHECK_ITEMS)
    }

    private fun units(n: Long): Boolean {
        if (stopped) return false
        if (!charge(n)) stopped = true
        return !stopped
    }

    companion object {
        /** Items read between two checks. */
        const val CHECK_ITEMS = 64L

        /** For a reader no parse charges. */
        val NONE = ConfigCharge { true }
    }
}

/**
 * JSON.parse over `[begin, end)` of [s], with `'` read as `"` (Mermaid replaces every single quote in
 * the text before it parses a directive). Iterative. [problem] is set when the text is not JSON. Each
 * value is an item of [charge]'s: when it says stop, reading ends with no value.
 */
internal class JsonConfigReader(private val s: String, private val begin: Int, private val end: Int, private val charge: ConfigCharge = ConfigCharge.NONE) {
    private var pos = begin
    var problem: ConfigProblem? = null
        private set

    private fun at(i: Int): Char {
        if (i >= end) return '\u0000'
        val c = s[i]
        return if (c == '\'') '"' else c
    }

    private fun skipWhite() {
        while (pos < end) {
            val c = s[pos]
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++ else break
        }
    }

    private fun fail(message: String): ConfigValue? {
        note(message)
        return null
    }

    private fun note(message: String) {
        if (problem == null) problem = ConfigProblem(minOf(pos, end), minOf(pos + 1, end), message)
    }

    fun read(): ConfigValue? {
        val stack = ArrayList<ConfigValue>()
        val pendingKey = ArrayList<String>()
        val pendingKeyStart = ArrayList<Int>()
        val pendingKeyEnd = ArrayList<Int>()
        // 0: a value, 1: a key, 2: after a value inside a container.
        var state = 0
        while (true) {
            skipWhite()
            if (state == 1) {
                if (at(pos) != '"') return fail("expected a key in quotes")
                val keyStart = pos
                val key = string() ?: return null
                pendingKey[pendingKey.size - 1] = key
                pendingKeyStart[pendingKeyStart.size - 1] = keyStart
                pendingKeyEnd[pendingKeyEnd.size - 1] = pos
                skipWhite()
                if (at(pos) != ':') return fail("expected ':' after a key")
                pos++
                state = 0
                continue
            }
            if (state == 2) {
                val top = stack[stack.size - 1]
                val c = at(pos)
                if (c == ',') {
                    pos++
                    state = if (top.kind == ConfigValue.MAP) 1 else 0
                    continue
                }
                if ((c == '}' && top.kind == ConfigValue.MAP) || (c == ']' && top.kind == ConfigValue.LIST)) {
                    pos++
                    stack.removeAt(stack.size - 1)
                    pendingKey.removeAt(pendingKey.size - 1)
                    pendingKeyStart.removeAt(pendingKeyStart.size - 1)
                    pendingKeyEnd.removeAt(pendingKeyEnd.size - 1)
                    top.end = pos
                    if (stack.isEmpty()) return finish(top)
                    add(stack, pendingKey, pendingKeyStart, pendingKeyEnd, top)
                    if (!charge.item()) return null
                    continue
                }
                return fail("expected ',' or the end of the object or array")
            }
            // A value.
            if (pos >= end) return fail("unexpected end of the JSON")
            val c = at(pos)
            val start = pos
            var value: ConfigValue? = null
            if (c == '{' || c == '[') {
                val container = ConfigValue(if (c == '{') ConfigValue.MAP else ConfigValue.LIST, "", start, start + 1)
                pos++
                skipWhite()
                val close = if (c == '{') '}' else ']'
                if (at(pos) == close) {
                    pos++
                    container.end = pos
                    value = container
                } else {
                    stack.add(container)
                    pendingKey.add("")
                    pendingKeyStart.add(0)
                    pendingKeyEnd.add(0)
                    state = if (c == '{') 1 else 0
                    continue
                }
            } else if (c == '"') {
                val text = string() ?: return null
                value = ConfigValue(ConfigValue.STRING, text, start, pos)
            } else if (startsWord("true") || startsWord("false") || startsWord("null")) {
                val word = if (startsWord("true")) "true" else if (startsWord("false")) "false" else "null"
                pos += word.length
                value = ConfigValue(if (word == "null") ConfigValue.NULL else ConfigValue.BOOL, word, start, pos)
            } else if (c == '-' || CharClasses.isDigit(c)) {
                val text = number() ?: return null
                value = ConfigValue(ConfigValue.NUMBER, text, start, pos)
            } else {
                return fail("unexpected character")
            }
            if (stack.isEmpty()) return finish(value)
            add(stack, pendingKey, pendingKeyStart, pendingKeyEnd, value)
            if (!charge.item()) return null
            state = 2
        }
    }

    private fun startsWord(word: String): Boolean {
        for (k in word.indices) {
            if (at(pos + k) != word[k]) return false
        }
        return true
    }

    private fun add(stack: List<ConfigValue>, key: List<String>, keyStart: List<Int>, keyEnd: List<Int>, value: ConfigValue) {
        val top = stack[stack.size - 1]
        if (top.kind == ConfigValue.MAP) {
            top.keys.add(key[key.size - 1])
            top.keyStarts.add(keyStart[keyStart.size - 1])
            top.keyEnds.add(keyEnd[keyEnd.size - 1])
        }
        top.values.add(value)
    }

    private fun finish(value: ConfigValue): ConfigValue? {
        skipWhite()
        if (pos != end) return fail("unexpected text after the JSON")
        return value
    }

    /** A string at [pos] (on its opening quote): its value, with [pos] after the closing quote. */
    private fun string(): String? {
        pos++
        val out = StringBuilder()
        while (true) {
            if (pos >= end) {
                note("a string is not closed")
                return null
            }
            val c = at(pos)
            if (c == '"') {
                pos++
                return out.toString()
            }
            if (c < ' ') {
                note("a control character in a string")
                return null
            }
            if (c != '\\') {
                // The original unit: only quotes are read differently.
                out.append(s[pos])
                pos++
                continue
            }
            val e = at(pos + 1)
            when (e) {
                '"' -> out.append('"')
                '\\' -> out.append('\\')
                '/' -> out.append('/')
                'b' -> out.append('\b')
                'f' -> out.append('\u000c')
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'u' -> {
                    var v = 0
                    for (k in 2..5) {
                        val d = hexValue(at(pos + k))
                        if (d < 0) {
                            pos += k
                            note("a bad \\u escape")
                            return null
                        }
                        v = v * 16 + d
                    }
                    out.append(v.toChar())
                    pos += 4
                }
                else -> {
                    pos++
                    note("a bad escape in a string")
                    return null
                }
            }
            pos += 2
        }
    }

    private fun number(): String? {
        val start = pos
        if (at(pos) == '-') pos++
        if (at(pos) == '0') {
            pos++
        } else if (CharClasses.isDigit(at(pos))) {
            while (CharClasses.isDigit(at(pos))) pos++
        } else {
            note("a bad number")
            return null
        }
        if (at(pos) == '.') {
            pos++
            if (!CharClasses.isDigit(at(pos))) {
                note("a bad number")
                return null
            }
            while (CharClasses.isDigit(at(pos))) pos++
        }
        if (at(pos) == 'e' || at(pos) == 'E') {
            pos++
            if (at(pos) == '+' || at(pos) == '-') pos++
            if (!CharClasses.isDigit(at(pos))) {
                note("a bad number")
                return null
            }
            while (CharClasses.isDigit(at(pos))) pos++
        }
        return s.substring(start, pos)
    }

    companion object {
        fun hexValue(c: Char): Int = when (c) {
            in '0'..'9' -> c - '0'
            in 'a'..'f' -> c - 'a' + 10
            in 'A'..'F' -> c - 'A' + 10
            else -> -1
        }
    }
}

/**
 * The subset of YAML that Mermaid frontmatter uses, read as js-yaml reads it with its JSON schema: block
 * mappings and sequences, flow `[ ]` and `{ }` collections (over several lines too), plain, single- and
 * double-quoted scalars (quoted ones over several lines too), and comments. [problem] is set for what
 * js-yaml rejects (so Mermaid rejects the source); [unsupported] for what js-yaml reads but merfolk does
 * not yet (anchors, aliases, tags, block scalars, multi-line plain scalars, complex keys). Iterative.
 *
 * [begin] to [end] are the lines between the fences; [indent] is the fence's indent, which is cut from
 * each line that starts with it (as Mermaid does before js-yaml reads it).
 */
internal class YamlConfigReader(
    private val s: String,
    private val begin: Int,
    private val end: Int,
    private val indent: String,
    private val charge: ConfigCharge = ConfigCharge.NONE,
) {
    var problem: ConfigProblem? = null
        private set
    var unsupported: ConfigProblem? = null
        private set

    // Lines: where each starts (after the fence indent) and ends (before its line break).
    private val lineStarts = ArrayList<Int>()
    private val lineEnds = ArrayList<Int>()

    /** A block collection being filled: [column] is where its entries start. */
    private class Frame(val value: ConfigValue, val column: Int, val compact: Boolean)

    /** A map key or a sequence entry whose value starts on a later line. */
    private class Pending(val parent: ConfigValue, val column: Int, val key: String, val keyStart: Int, val keyEnd: Int, val at: Int)

    /**
     * Each map's keys so far, by the map, for js-yaml's "duplicated mapping key" (a comparison with
     * every earlier key, at every key, was quadratic in their number).
     */
    private val keySets = HashMap<ConfigValue, HashSet<String>>() // lookup only, never iterated

    private fun hasKey(map: ConfigValue, key: String): Boolean = keySets[map]?.contains(key) == true

    private fun addKey(map: ConfigValue, key: String) {
        map.keys.add(key)
        keySets.getOrPut(map) { HashSet() }.add(key)
    }

    init {
        var i = begin
        while (i <= end) {
            var j = i
            while (j < end && s[j] != '\n' && s[j] != '\r') j++
            var start = i
            if (indent.isNotEmpty() && MermaidSource.startsWith(s, indent, i) && i + indent.length <= j) start = i + indent.length
            lineStarts.add(start)
            lineEnds.add(j)
            if (j >= end) break
            i = if (s[j] == '\r' && j + 1 < end && s[j + 1] == '\n') j + 2 else j + 1
        }
    }

    private fun fail(at: Int, message: String): ConfigValue? {
        if (problem == null && unsupported == null) problem = ConfigProblem(at, at + 1, message)
        return null
    }

    private fun notSupported(at: Int, what: String): ConfigValue? {
        if (problem == null && unsupported == null) unsupported = ConfigProblem(at, at + 1, what)
        return null
    }

    fun read(): ConfigValue? {
        val stack = ArrayList<Frame>()
        var root: ConfigValue? = null
        var pending: Pending? = null
        var line = 0
        while (line < lineStarts.size) {
            val ls = lineStarts[line]
            val le = lineEnds[line]
            var p = ls
            while (p < le && s[p] == ' ') p++
            if (p < le && s[p] == '\t') {
                // A tab before any content: js-yaml takes no tabs in the indentation of a block
                // collection's entries, but a document that is one scalar may start after one.
                var q = p
                while (q < le && (s[q] == ' ' || s[q] == '\t')) q++
                if (q < le && s[q] != '#') {
                    val item = s[q] == '-' && (q + 1 >= le || s[q + 1] == ' ' || s[q + 1] == '\t')
                    if (root == null && !item && entryColon(q, le) < 0) return scalarDocument(q, line)
                    return fail(p, "tab characters must not be used in indentation")
                }
            }
            if (p >= le || s[p] == '#' || isBlank(p, le)) {
                line++
                continue
            }
            // A line with content is an item of [charge]'s (a block entry, or a flow collection's start).
            if (!charge.item()) return null
            if (isDocumentEnd(ls, le)) {
                // `...` ends the document; anything after it is a second document, which Mermaid rejects.
                if (!restIsComment(ls + 3, le) || !restIsBlank(line + 1)) return fail(p, "expected a single document in the stream, but found more")
                break
            }
            val column = p - ls
            val isItem = s[p] == '-' && (p + 1 >= le || s[p + 1] == ' ' || s[p + 1] == '\t')
            val pend = pending
            if (pend != null) {
                pending = null
                if (column > pend.column && !isItem && entryColon(p, le) < 0 && s[p] != '?') {
                    // The value is a scalar (or a flow collection) on the next line, more indented.
                    val v = value(p, le, line, if (pend.parent.kind == ConfigValue.LIST) IN_SEQUENCE else IN_MAPPING, pend.column + 1) ?: return null
                    attach(pend.parent, pend.key, pend.keyStart, pend.keyEnd, v)
                    line = lastNextLine
                    continue
                }
                if (column > pend.column || (column == pend.column && isItem && pend.parent.kind == ConfigValue.MAP)) {
                    val nested = ConfigValue(if (isItem) ConfigValue.LIST else ConfigValue.MAP, "", p, le)
                    attach(pend.parent, pend.key, pend.keyStart, pend.keyEnd, nested)
                    stack.add(Frame(nested, column, column == pend.column))
                } else {
                    attach(pend.parent, pend.key, pend.keyStart, pend.keyEnd, ConfigValue(ConfigValue.NULL, "null", pend.at, pend.at))
                }
            }
            while (stack.isNotEmpty()) {
                val top = stack[stack.size - 1]
                if (top.column > column || (top.compact && top.column == column && !isItem)) {
                    stack.removeAt(stack.size - 1)
                } else {
                    break
                }
            }
            if (root == null) {
                if (s[p] == '{' || s[p] == '[') {
                    // A flow collection as the document: a map is the metadata, as in Mermaid.
                    val doc = value(p, le, line, IN_DOCUMENT, column) ?: return null
                    if (!restIsBlank(lastNextLine)) return fail(p, END_OF_STREAM)
                    return if (doc.kind == ConfigValue.MAP) doc else ConfigValue(ConfigValue.NULL, "null", p, p)
                }
                if (!isItem && entryColon(p, le) < 0) {
                    // A document that is one scalar: not an object, so Mermaid reads no metadata.
                    return scalarDocument(p, line)
                }
                val r = ConfigValue(if (isItem) ConfigValue.LIST else ConfigValue.MAP, "", p, end)
                root = r
                stack.add(Frame(r, column, false))
            }
            if (stack.isEmpty()) return fail(p, "bad indentation of a mapping entry")
            val top = stack[stack.size - 1]
            if (column > top.column) {
                // More indented than the entries, after a complete value: a continuation line.
                if (entryColon(p, le) >= 0) return fail(p, "bad indentation of a mapping entry")
                return notSupported(p, "multi-line scalars")
            }
            if (column != top.column) return fail(p, "bad indentation of a mapping entry")
            var next = line + 1
            if (top.value.kind == ConfigValue.LIST) {
                if (!isItem) return fail(p, "bad indentation of a sequence entry")
                var q = p + 1
                while (q < le && (s[q] == ' ' || s[q] == '\t')) q++
                if (q >= le || s[q] == '#') {
                    pending = Pending(top.value, column, "", 0, 0, q)
                } else if (s[q] == '-' && (q + 1 >= le || s[q + 1] == ' ')) {
                    return notSupported(q, "nested sequences on one line")
                } else if (entryColon(q, le) >= 0 && s[q] != '[' && s[q] != '{') {
                    val map = ConfigValue(ConfigValue.MAP, "", q, le)
                    top.value.values.add(map)
                    stack.add(Frame(map, column + (q - p), false))
                    val r = entry(map, q, le, line, column + (q - p))
                    if (r < 0) return null
                    if (r == PENDING) pending = lastPending
                    next = lastNextLine
                } else {
                    val r = value(q, le, line, IN_SEQUENCE, column + 1)
                    if (r == null) return null
                    top.value.values.add(r)
                    next = lastNextLine
                }
            } else {
                if (isItem) return fail(p, "bad indentation of a sequence entry")
                val r = entry(top.value, p, le, line, column)
                if (r < 0) return null
                if (r == PENDING) pending = lastPending
                next = lastNextLine
            }
            line = next
        }
        val pend = pending
        if (pend != null) attach(pend.parent, pend.key, pend.keyStart, pend.keyEnd, ConfigValue(ConfigValue.NULL, "null", pend.at, pend.at))
        return root
    }

    private var lastPending: Pending? = null
    private var lastNextLine = 0

    private fun isBlank(p: Int, le: Int): Boolean {
        var q = p
        while (q < le && (s[q] == ' ' || s[q] == '\t')) q++
        return q >= le
    }

    /**
     * A document that is a lone scalar from [p] on [line]: checks that it reads as js-yaml reads it, and
     * gives no map. A plain scalar runs on over the following lines (any indent) until a comment, and a
     * `: ` on one of them ends it with text left over, which js-yaml rejects; after a comment, or a
     * quoted scalar, nothing but blank and comment lines may follow.
     */
    private fun scalarDocument(p: Int, line: Int): ConfigValue? {
        val c = s[p]
        if (c == '&' || c == '*' || c == '!' || c == '|' || c == '>') return notSupported(p, "anchors, aliases, tags and block scalars")
        if (c == '?' && (p + 1 >= lineEnds[line] || s[p + 1] == ' ' || s[p + 1] == '\t')) return notSupported(p, "complex keys")
        if (c == ',' || c == ']' || c == '}' || c == '@' || c == '`' || c == '%') return fail(p, END_OF_STREAM)
        if (c == '[' || c == '{' || c == '"' || c == '\'') {
            value(p, lineEnds[line], line, IN_DOCUMENT, spaces(lineStarts[line], lineEnds[line])) ?: return null
            if (!restIsBlank(lastNextLine)) return fail(p, END_OF_STREAM)
            return ConfigValue(ConfigValue.NULL, "null", p, p)
        }
        // A plain scalar: this line to a comment, then continuation lines indented at least as far
        // (in spaces) as this one.
        val indent = spaces(lineStarts[line], lineEnds[line])
        var ended = plainStop(p + 1, lineEnds[line]) >= 0
        var l = line + 1
        while (l < lineStarts.size) {
            val ls = lineStarts[l]
            val le = lineEnds[l]
            var q = ls
            while (q < le && (s[q] == ' ' || s[q] == '\t')) q++
            if (q >= le) {
                l++
                continue
            }
            if (s[q] == '#') {
                ended = true
                l++
                continue
            }
            if (isDocumentEnd(ls, le)) {
                if (!restIsComment(ls + 3, le) || !restIsBlank(l + 1)) return fail(q, "expected a single document in the stream, but found more")
                break
            }
            if (ended || spaces(ls, le) < indent) return fail(q, END_OF_STREAM)
            val stop = plainStop(q, le)
            if (stop >= 0 && s[stop] == ':') return fail(stop, END_OF_STREAM)
            ended = stop >= 0
            l++
        }
        return ConfigValue(ConfigValue.NULL, "null", p, p)
    }

    /** Whether the line from [ls] is js-yaml's document end marker: `...` and then white space or the line end. */
    private fun isDocumentEnd(ls: Int, le: Int): Boolean =
        MermaidSource.startsWith(s, "...", ls) && ls + 3 <= le && (ls + 3 == le || s[ls + 3] == ' ' || s[ls + 3] == '\t')

    /** The leading spaces (not tabs) of the line from [ls], as js-yaml counts a line's indent. */
    private fun spaces(ls: Int, le: Int): Int {
        var q = ls
        while (q < le && s[q] == ' ') q++
        return q - ls
    }

    /**
     * Where a block plain scalar's text from [p] stops on this line, as js-yaml's readPlainScalar reads
     * it: at a `:` before white space or the line end, or a `#` after white space; -1 if it runs to the end.
     */
    private fun plainStop(p: Int, le: Int): Int {
        var q = p
        while (q < le) {
            val c = s[q]
            if (c == ':' && (q + 1 >= le || s[q + 1] == ' ' || s[q + 1] == '\t')) return q
            if (c == '#' && q > 0 && (s[q - 1] == ' ' || s[q - 1] == '\t')) return q
            q++
        }
        return -1
    }

    /** Whether the lines from [line] on are blank or comments. */
    private fun restIsBlank(line: Int): Boolean {
        var l = line
        while (l < lineStarts.size) {
            var q = lineStarts[l]
            val le = lineEnds[l]
            while (q < le && (s[q] == ' ' || s[q] == '\t')) q++
            if (q < le && s[q] != '#') return false
            l++
        }
        return true
    }

    /**
     * Where the `:` of a block mapping entry is on the line from [p] (a `:` followed by a space or the
     * line end, outside quotes and before a comment), or -1.
     */
    private fun entryColon(p: Int, le: Int): Int {
        var q = p
        val c = s[p]
        if (c == '"' || c == '\'') {
            q = quotedEnd(p, le)
            if (q < 0) return -1
            while (q < le && s[q] == ' ') q++
            return if (q < le && s[q] == ':' && (q + 1 >= le || s[q + 1] == ' ' || s[q + 1] == '\t')) q else -1
        }
        while (q < le) {
            val d = s[q]
            if (d == '#' && q > p && (s[q - 1] == ' ' || s[q - 1] == '\t')) return -1
            if (d == ':' && (q + 1 >= le || s[q + 1] == ' ' || s[q + 1] == '\t')) return q
            q++
        }
        return -1
    }

    /** The index after the closing quote of the quoted scalar at [p], on this line, or -1. */
    private fun quotedEnd(p: Int, le: Int): Int {
        val quote = s[p]
        var q = p + 1
        while (q < le) {
            val d = s[q]
            if (quote == '\'' && d == '\'') {
                if (q + 1 < le && s[q + 1] == '\'') {
                    q += 2
                    continue
                }
                return q + 1
            }
            if (quote == '"' && d == '\\') {
                q += 2
                continue
            }
            if (quote == '"' && d == '"') return q + 1
            q++
        }
        return -1
    }

    /**
     * A block mapping entry at [p] into [map]. Returns 0 when the value was on the line, [PENDING] when it
     * starts on a later line ([lastPending]), or -1 on a problem. Sets [lastNextLine].
     */
    private fun entry(map: ConfigValue, p: Int, le: Int, line: Int, column: Int): Int {
        lastNextLine = line + 1
        val c = s[p]
        if (c == '?') {
            notSupported(p, "complex keys")
            return -1
        }
        if (c == '&' || c == '*' || c == '!') {
            notSupported(p, "anchors, aliases and tags")
            return -1
        }
        if (c == '[' || c == '{') {
            notSupported(p, "flow collections as keys")
            return -1
        }
        if (c == '@' || c == '`' || c == '%' || c == '|' || c == '>' || c == ',' || c == ']' || c == '}') {
            fail(p, "a mapping key cannot start with '$c'")
            return -1
        }
        if (c == ':' && (p + 1 >= le || s[p + 1] == ' ' || s[p + 1] == '\t')) {
            fail(p, "incomplete explicit mapping pair; a key node is missed")
            return -1
        }
        val colon = entryColon(p, le)
        if (colon < 0) {
            fail(p, "can not read a block mapping entry; a multiline key may not be an implicit key")
            return -1
        }
        val key: String
        val keyEnd: Int
        if (c == '"' || c == '\'') {
            val qe = quotedEnd(p, le)
            key = unquote(p, qe) ?: return -1
            keyEnd = qe
        } else {
            var e = colon
            while (e > p && (s[e - 1] == ' ' || s[e - 1] == '\t')) e--
            // A plain key is typed as a value is, and stored as JavaScript prints it.
            key = keyString(plain(s.substring(p, e), p, e))
            keyEnd = e
        }
        if (hasKey(map, key)) {
            fail(p, "duplicated mapping key")
            return -1
        }
        var q = colon + 1
        while (q < le && (s[q] == ' ' || s[q] == '\t')) q++
        if (q >= le || s[q] == '#') {
            lastPending = Pending(map, column, key, p, keyEnd, q)
            return PENDING
        }
        val v = value(q, le, line, IN_MAPPING, column + 1) ?: return -1
        attach(map, key, p, keyEnd, v)
        return 0
    }

    private fun attach(parent: ConfigValue, key: String, keyStart: Int, keyEnd: Int, value: ConfigValue) {
        if (parent.kind == ConfigValue.MAP) {
            addKey(parent, key)
            parent.keyStarts.add(keyStart)
            parent.keyEnds.add(keyEnd)
        }
        parent.values.add(value)
    }

    /**
     * A value that starts at [p] on [line], as a mapping value, a sequence entry or the document
     * ([context]: [IN_MAPPING], [IN_SEQUENCE], [IN_DOCUMENT]). A flow collection's plain scalars run on
     * over lines indented at least [flowIndent] spaces. Sets [lastNextLine] (a flow collection can run
     * on).
     */
    private fun value(p: Int, le: Int, line: Int, context: Int, flowIndent: Int): ConfigValue? {
        lastNextLine = line + 1
        val c = s[p]
        if (c == '&' || c == '*' || c == '!') return notSupported(p, "anchors, aliases and tags")
        if (c == '|' || c == '>') return notSupported(p, "block scalars")
        if (c == '@' || c == '`' || c == '%' || c == ',' || c == ']' || c == '}') return fail(p, "a plain scalar cannot start with '$c'")
        if (c == '?' && (p + 1 >= le || s[p + 1] == ' ' || s[p + 1] == '\t')) {
            // An explicit key: a sequence entry can be a complex-key mapping, a mapping value cannot.
            return if (context != IN_MAPPING) notSupported(p, "complex keys") else fail(p, "bad indentation of a mapping entry")
        }
        if (c == '[' || c == '{') return flow(p, line, context != IN_MAPPING, flowIndent)
        if (c == '"' || c == '\'') {
            val text = quotedScalar(p, line) ?: return null
            val l = quotedLine
            val qe = quotedClose
            if (!restIsComment(qe, lineEnds[l])) {
                if (l == line) return fail(qe, "unexpected text after a quoted scalar")
                if (context == IN_DOCUMENT) return fail(qe, END_OF_STREAM)
                // Over several lines, js-yaml goes on after the closing quote as after a key on that line:
                // text indented past the entries is bad indentation; anything else may be read as more
                // entries (`a: "x` newline `y" b: 1` is two), which this reader does not follow.
                if (spaces(lineStarts[l], lineEnds[l]) >= flowIndent) {
                    return fail(qe, if (context == IN_SEQUENCE) "bad indentation of a sequence entry" else "bad indentation of a mapping entry")
                }
                return notSupported(qe, "text after a quoted scalar over several lines")
            }
            lastNextLine = l + 1
            return ConfigValue(ConfigValue.STRING, text, p, qe)
        }
        if (c == '-' && (p + 1 >= le || s[p + 1] == ' ')) return fail(p, "sequence entries are not allowed here")
        // A plain scalar: to a comment or the line end.
        var e = p
        while (e < le) {
            if (s[e] == '#' && (s[e - 1] == ' ' || s[e - 1] == '\t')) break
            if (s[e] == ':' && (e + 1 >= le || s[e + 1] == ' ' || s[e + 1] == '\t')) return fail(p, "bad indentation of a mapping entry")
            e++
        }
        while (e > p && (s[e - 1] == ' ' || s[e - 1] == '\t')) e--
        return plain(s.substring(p, e), p, e)
    }

    /** Whether the rest of the line from [q0] is white space or a comment (after a quoted scalar or a flow collection a `#` needs no space before it). */
    private fun restIsComment(q0: Int, le: Int): Boolean {
        var q = q0
        while (q < le && (s[q] == ' ' || s[q] == '\t')) q++
        return q >= le || s[q] == '#'
    }

    /** The value of the quoted scalar from [p] to [qe] (after its closing quote). */
    private fun unquote(p: Int, qe: Int): String? {
        val out = StringBuilder()
        if (s[p] == '\'') {
            var q = p + 1
            while (q < qe - 1) {
                if (s[q] == '\'' && s[q + 1] == '\'') {
                    out.append('\'')
                    q += 2
                } else {
                    out.append(s[q])
                    q++
                }
            }
            return out.toString()
        }
        var q = p + 1
        while (q < qe - 1) {
            val d = s[q]
            if (d != '\\') {
                out.append(d)
                q++
                continue
            }
            q = escape(q, qe - 1, out)
            if (q < 0) return null
        }
        return out.toString()
    }

    // Where [quotedScalar]'s closing quote is: its line, and the index after it.
    private var quotedLine = 0
    private var quotedClose = 0

    /**
     * The quoted scalar from [p] on [line], which may run over several lines, as js-yaml 4.3's
     * readSingleQuotedScalar and readDoubleQuotedScalar read it (Mermaid 12.2.0 bundles js-yaml 4.3.0):
     * at a line break the line's trailing spaces and tabs are dropped, and the break, any blank lines
     * after it and the next line's leading white space fold to one space, or to a line break per blank
     * line; a `\` at a line's end (double quotes) drops the break and the white space after it with no
     * space; `''` is `'` and every escape is read as in [unquote]. Lines may be indented less than the
     * entry (js-yaml only warns). `---` or `...` then white space or the line end at the start of a
     * line, and a missing closing quote, are js-yaml's errors. Sets [quotedLine] and [quotedClose].
     */
    private fun quotedScalar(p: Int, line: Int): String? {
        val quote = s[p]
        val out = StringBuilder()
        var l = line
        var le = lineEnds[l]
        var q = p + 1
        var captureStart = q
        var captureEnd = q
        val kind = if (quote == '"') "double" else "single"
        while (true) {
            if (q >= le) {
                // A line break: the line to its last character that is not white space, then fold.
                out.append(s, captureStart, captureEnd)
                var breaks = 0
                while (true) {
                    if (l + 1 >= lineStarts.size) {
                        fail(minOf(le, end), "unexpected end of the stream within a $kind quoted scalar")
                        return null
                    }
                    l++
                    breaks++
                    le = lineEnds[l]
                    q = lineStarts[l]
                    while (q < le && (s[q] == ' ' || s[q] == '\t')) q++
                    if (q < le) break
                }
                if (breaks == 1) out.append(' ') else for (k in 1 until breaks) out.append('\n')
                captureStart = q
                captureEnd = q
                continue
            }
            val d = s[q]
            if (d == quote) {
                if (quote == '\'' && q + 1 < le && s[q + 1] == '\'') {
                    out.append(s, captureStart, q)
                    out.append('\'')
                    q += 2
                    captureStart = q
                    captureEnd = q
                    continue
                }
                out.append(s, captureStart, q)
                quotedLine = l
                quotedClose = q + 1
                return out.toString()
            }
            if (quote == '"' && d == '\\') {
                out.append(s, captureStart, q)
                if (q + 1 >= le) {
                    // An escaped line break: the break, blank lines and leading white space go, with no space.
                    while (true) {
                        if (l + 1 >= lineStarts.size) {
                            fail(minOf(le, end), "unexpected end of the stream within a double quoted scalar")
                            return null
                        }
                        l++
                        le = lineEnds[l]
                        q = lineStarts[l]
                        while (q < le && (s[q] == ' ' || s[q] == '\t')) q++
                        if (q < le) break
                    }
                } else {
                    q = escape(q, le, out)
                    if (q < 0) return null
                }
                captureStart = q
                captureEnd = q
                continue
            }
            if (q == lineStarts[l] && (d == '-' || d == '.') && q + 2 < le && s[q + 1] == d && s[q + 2] == d &&
                (q + 3 >= le || s[q + 3] == ' ' || s[q + 3] == '\t')
            ) {
                fail(q, "unexpected end of the document within a $kind quoted scalar")
                return null
            }
            q++
            if (d != ' ' && d != '\t') captureEnd = q
        }
    }

    /**
     * The escape whose `\` is at [q] in a double-quoted scalar, appended to [out]; [limit] is where the
     * text it may read ends. The index after it, or -1 on a problem.
     */
    private fun escape(q: Int, limit: Int, out: StringBuilder): Int {
        val e = if (q + 1 < limit) s[q + 1] else '\u0000'
        var width = 0
        when (e) {
            '0' -> out.append('\u0000')
            'a' -> out.append('\u0007')
            'b' -> out.append('\b')
            't', '\t' -> out.append('\t')
            'n' -> out.append('\n')
            'v' -> out.append('\u000b')
            'f' -> out.append('\u000c')
            'r' -> out.append('\r')
            'e' -> out.append('\u001b')
            ' ' -> out.append(' ')
            '"' -> out.append('"')
            '/' -> out.append('/')
            '\\' -> out.append('\\')
            'N' -> out.append('\u0085')
            '_' -> out.append('\u00a0')
            'L' -> out.append('\u2028')
            'P' -> out.append('\u2029')
            'x' -> width = 2
            'u' -> width = 4
            'U' -> width = 8
            else -> {
                fail(q, "unknown escape sequence")
                return -1
            }
        }
        if (width == 0) return q + 2
        var v = 0L
        for (k in 0 until width) {
            val h = if (q + 2 + k < limit) JsonConfigReader.hexValue(s[q + 2 + k]) else -1
            if (h < 0) {
                fail(q, "expected hexadecimal character")
                return -1
            }
            v = v * 16 + h
        }
        if (v > 0x10FFFF) {
            fail(q, "expected a code point")
            return -1
        }
        if (v >= 0x10000) {
            val u = v - 0x10000
            out.append((0xD800 + (u shr 10)).toInt().toChar())
            out.append((0xDC00 + (u and 0x3FF)).toInt().toChar())
        } else {
            out.append(v.toInt().toChar())
        }
        return q + 2 + width
    }

    /** One open flow collection: what js-yaml's readFlowCollection holds while it reads entries. */
    private class FlowFrame(val value: ConfigValue) {
        var readNext = true
        var explicit = false
        var entryLine = 0
        var keyStart = 0
        var phase = BEFORE_ENTRY
        var key: ConfigValue? = null
    }

    // The flow reader's position: a line and an offset on it.
    private var fl = 0
    private var fq = 0

    /** js-yaml's skipSeparationSpace with comments, inside a flow collection: white space, comments and line breaks. */
    private fun flowSkip() {
        while (true) {
            if (fq >= lineEnds[fl]) {
                if (fl + 1 >= lineStarts.size) return
                fl++
                fq = lineStarts[fl]
                continue
            }
            val d = s[fq]
            if (d == ' ' || d == '\t') {
                fq++
                continue
            }
            if (d == '#') {
                fq = lineEnds[fl]
                continue
            }
            return
        }
    }

    private fun atFlowEnd(): Boolean = fl >= lineStarts.size - 1 && fq >= lineEnds[fl]

    private fun flowChar(): Char = if (fq < lineEnds[fl]) s[fq] else '\n'

    private fun isFlowIndicator(c: Char): Boolean = c == ',' || c == '[' || c == ']' || c == '{' || c == '}'

    /** Whether offset [q] on the flow reader's line is white space or the line end. */
    private fun isWsOrEol(q: Int): Boolean = q >= lineEnds[fl] || s[q] == ' ' || s[q] == '\t'

    /**
     * A flow collection from [p] on [line], which may run over several lines, as js-yaml's
     * readFlowCollection reads it (iteratively): entries separated by commas (a trailing one allowed),
     * `key: value` pairs (in a sequence too), `? ` explicit keys, empty keys and values as null, plain
     * scalars that run on over lines indented at least [flowIndent] spaces, and comments between
     * entries. Sets [lastNextLine]. When [mayBeKey] (a sequence entry or the document), a `: ` after it
     * makes it a mapping key.
     */
    private fun flow(p: Int, line: Int, mayBeKey: Boolean, flowIndent: Int): ConfigValue? {
        val stack = ArrayList<FlowFrame>()
        fl = line
        fq = p
        var result: ConfigValue? = null
        // A node that has just been read (null: no content), for the frame on top.
        var node: ConfigValue? = null
        var haveNode = false
        var readNode = true
        while (result == null) {
            if (readNode) {
                // A node at the position: a nested collection, or a scalar.
                readNode = false
                val c = flowChar()
                if (c == '&' || c == '*' || c == '!') return notSupported(fq, "anchors, aliases and tags")
                if (c == '[' || c == '{') {
                    stack.add(FlowFrame(ConfigValue(if (c == '[') ConfigValue.LIST else ConfigValue.MAP, "", fq, fq + 1)))
                    fq++
                    continue
                }
                node = flowScalar(flowIndent)
                if (problem != null || unsupported != null) return null
                haveNode = true
            }
            val top = stack[stack.size - 1]
            if (haveNode) {
                haveNode = false
                if (top.phase == KEY_NODE) {
                    top.key = node
                    top.phase = AFTER_KEY
                } else {
                    if (!flowStore(top, top.key, node, true)) return null
                    top.phase = AFTER_ENTRY
                }
                continue
            }
            flowSkip()
            when (top.phase) {
                BEFORE_ENTRY -> {
                    if (atFlowEnd()) return fail(minOf(fq, end), "unexpected end of the stream within a flow collection")
                    val c = flowChar()
                    val terminator = if (top.value.kind == ConfigValue.LIST) ']' else '}'
                    if (c == terminator) {
                        fq++
                        top.value.end = fq
                        stack.removeAt(stack.size - 1)
                        if (stack.isEmpty()) {
                            result = top.value
                        } else {
                            node = top.value
                            haveNode = true
                        }
                        continue
                    }
                    if (!top.readNext) return fail(fq, "missed comma between flow collection entries")
                    if (c == ',') return fail(fq, "expected the node content, but found ','")
                    top.explicit = false
                    top.key = null
                    if (c == '?' && isWsOrEol(fq + 1)) {
                        top.explicit = true
                        fq++
                        flowSkip()
                    }
                    top.entryLine = fl
                    top.keyStart = fq
                    top.phase = KEY_NODE
                    readNode = true
                }
                AFTER_KEY -> {
                    // A `:` on the key's line (or after `? `) makes a pair.
                    if ((top.explicit || fl == top.entryLine) && flowChar() == ':') {
                        fq++
                        flowSkip()
                        top.phase = VALUE_NODE
                        readNode = true
                    } else {
                        if (!flowStore(top, top.key, null, top.explicit)) return null
                        top.phase = AFTER_ENTRY
                    }
                }
                else -> {
                    if (flowChar() == ',') {
                        top.readNext = true
                        fq++
                    } else {
                        top.readNext = false
                    }
                    top.phase = BEFORE_ENTRY
                }
            }
        }
        // The rest of the closing line must be empty or a comment; a `:` after it makes the collection a key.
        val done = result ?: return null
        val l = fl
        val close = done.end
        var after = close
        while (after < lineEnds[l] && (s[after] == ' ' || s[after] == '\t')) after++
        if (after < lineEnds[l] && s[after] == ':' && (after + 1 >= lineEnds[l] || s[after + 1] == ' ' || s[after + 1] == '\t')) {
            return if (mayBeKey) notSupported(p, "flow collections as keys") else fail(after, "bad indentation of a mapping entry")
        }
        if (!restIsComment(close, lineEnds[l])) return fail(close, "unexpected text after a flow collection")
        lastNextLine = l + 1
        return done
    }

    /**
     * Stores an entry in [frame]'s collection: a pair in a map (a repeated key is js-yaml's "duplicated
     * mapping key"), a pair in a sequence ([pair]) as a one-entry map, or a lone node. A key that is a
     * collection is not read (js-yaml turns it into text). Returns false on a problem.
     */
    private fun flowStore(frame: FlowFrame, key: ConfigValue?, value: ConfigValue?, pair: Boolean): Boolean {
        // Each entry of a flow collection is an item of [charge]'s.
        if (!charge.item()) return false
        if (frame.value.kind == ConfigValue.LIST && !pair) {
            frame.value.values.add(key ?: ConfigValue(ConfigValue.NULL, "null", frame.keyStart, frame.keyStart))
            return true
        }
        if (key != null && (key.kind == ConfigValue.MAP || key.kind == ConfigValue.LIST)) {
            notSupported(key.start, "flow collections as keys")
            return false
        }
        val name = if (key == null) "null" else keyString(key)
        val v = value ?: ConfigValue(ConfigValue.NULL, "null", fq, fq)
        val target: ConfigValue
        if (frame.value.kind == ConfigValue.MAP) {
            if (hasKey(frame.value, name)) {
                fail(key?.start ?: frame.keyStart, "duplicated mapping key")
                return false
            }
            target = frame.value
        } else {
            target = ConfigValue(ConfigValue.MAP, "", frame.keyStart, fq)
            frame.value.values.add(target)
        }
        addKey(target, name)
        target.keyStarts.add(key?.start ?: frame.keyStart)
        target.keyEnds.add(key?.end ?: frame.keyStart)
        target.values.add(v)
        return true
    }

    /**
     * A scalar in a flow collection at the position: quoted (over lines too, [quotedScalar]), or plain as js-yaml's
     * readPlainScalar reads it in a flow: it stops at a flow indicator, a `:` before white space, the
     * line end or a flow indicator, and a `#` after white space, and runs on over lines indented at
     * least [flowIndent] spaces (a line break folds to a space, blank lines to line breaks). Null when
     * there is no content. Moves the position past it.
     */
    private fun flowScalar(flowIndent: Int): ConfigValue? {
        val le0 = lineEnds[fl]
        val c = flowChar()
        if (c == '"' || c == '\'') {
            val text = quotedScalar(fq, fl) ?: return null
            val v = ConfigValue(ConfigValue.STRING, text, fq, quotedClose)
            fl = quotedLine
            fq = quotedClose
            return v
        }
        if (fq >= le0 || c == ' ' || c == '\t' || isFlowIndicator(c) || c == '#' || c == '|' || c == '>' || c == '%' || c == '@' || c == '`') {
            return null
        }
        if ((c == '?' || c == '-') && (isWsOrEol(fq + 1) || isFlowIndicator(s[fq + 1]))) return null
        val start = fq
        val out = StringBuilder()
        var captureStart = fq
        var captureEnd = fq
        var pendingBreaks = 0
        while (true) {
            if (fq >= lineEnds[fl]) {
                // A line break: run on to the next line with content if it is indented enough.
                var l = fl + 1
                while (l < lineStarts.size && isBlank(lineStarts[l], lineEnds[l])) l++
                if (l >= lineStarts.size || spaces(lineStarts[l], lineEnds[l]) < flowIndent) {
                    fq = captureEnd
                    break
                }
                if (pendingBreaks == 0) out.append(s, captureStart, captureEnd)
                pendingBreaks = l - fl
                fl = l
                fq = lineStarts[l]
                while (fq < lineEnds[fl] && (s[fq] == ' ' || s[fq] == '\t')) fq++
                continue
            }
            val d = s[fq]
            val le = lineEnds[fl]
            if (d == ':' && (fq + 1 >= le || s[fq + 1] == ' ' || s[fq + 1] == '\t' || isFlowIndicator(s[fq + 1]))) break
            if (d == '#' && (fq == 0 || s[fq - 1] == ' ' || s[fq - 1] == '\t' || s[fq - 1] == '\n' || s[fq - 1] == '\r')) break
            if (isFlowIndicator(d)) break
            if (pendingBreaks > 0) {
                if (pendingBreaks == 1) out.append(' ') else for (k in 1 until pendingBreaks) out.append('\n')
                pendingBreaks = 0
                captureStart = fq
                captureEnd = fq
            }
            fq++
            if (d != ' ' && d != '\t') captureEnd = fq
        }
        if (pendingBreaks == 0) out.append(s, captureStart, captureEnd)
        if (out.isEmpty()) return null
        return plain(out.toString(), start, captureEnd)
    }

    /**
     * A key as js-yaml stores it in an object: a scalar's text, and a decimal number without an exponent
     * as JavaScript prints it (`+01.50` is `1.5`, `-0` is `0`); other numbers as written.
     */
    private fun keyString(key: ConfigValue): String {
        if (key.kind != ConfigValue.NUMBER) return key.text
        val t = key.text
        var i = 0
        var negative = false
        if (i < t.length && (t[i] == '-' || t[i] == '+')) {
            negative = t[i] == '-'
            i++
        }
        val whole = StringBuilder()
        while (i < t.length && CharClasses.isDigit(t[i])) {
            if (whole.isNotEmpty() || t[i] != '0') whole.append(t[i])
            i++
        }
        val fraction = StringBuilder()
        if (i < t.length && t[i] == '.') {
            i++
            while (i < t.length && CharClasses.isDigit(t[i])) {
                fraction.append(t[i])
                i++
            }
        }
        var f = fraction.length
        while (f > 0 && fraction[f - 1] == '0') f--
        fraction.setLength(f)
        if (i != t.length || whole.length + fraction.length > 15) return t
        val out = StringBuilder()
        if (negative && (whole.isNotEmpty() || fraction.isNotEmpty())) out.append('-')
        out.append(if (whole.isEmpty()) "0" else whole)
        if (fraction.isNotEmpty()) out.append('.').append(fraction)
        return out.toString()
    }

    /** A plain scalar's type under js-yaml's JSON schema: null, a boolean, a number, or a string. */
    private fun plain(text: String, start: Int, e: Int): ConfigValue {
        var radix: String? = null
        val kind = when {
            text == "null" || text == "Null" || text == "NULL" || text == "~" || text.isEmpty() -> ConfigValue.NULL
            text == "true" || text == "True" || text == "TRUE" -> ConfigValue.BOOL
            text == "false" || text == "False" || text == "FALSE" -> ConfigValue.BOOL
            isNumber(text) -> ConfigValue.NUMBER
            radixInteger(text).also { radix = it } != null -> ConfigValue.NUMBER
            else -> ConfigValue.STRING
        }
        val value = when (kind) {
            ConfigValue.BOOL -> if (text[0] == 't' || text[0] == 'T') "true" else "false"
            ConfigValue.NULL -> "null"
            else -> radix ?: text
        }
        return ConfigValue(kind, value, start, e)
    }

    companion object {
        const val PENDING = 1

        const val END_OF_STREAM = "end of the stream or a document separator is expected"

        const val IN_MAPPING = 0
        const val IN_SEQUENCE = 1
        const val IN_DOCUMENT = 2

        // A flow frame's phase.
        const val BEFORE_ENTRY = 0
        const val KEY_NODE = 1
        const val AFTER_KEY = 2
        const val VALUE_NODE = 3
        const val AFTER_ENTRY = 4

        /**
         * js-yaml's other integers: an optional sign, `0b`, `0o` or `0x` (lower case), then binary, octal
         * or hexadecimal digits, as JavaScript writes the number it reads (`0x1F` is `31`, `-0o17` is
         * `-15`); null for anything else, or a number too large to be finite.
         */
        fun radixInteger(text: String): String? {
            var i = 0
            if (i < text.length && (text[i] == '-' || text[i] == '+')) i++
            if (i + 2 >= text.length || text[i] != '0' || (text[i + 1] != 'b' && text[i + 1] != 'o' && text[i + 1] != 'x')) return null
            for (k in i + 2 until text.length) if (CharClasses.isJsSpace(text[k])) return null
            val v = JsNumber.parse(text.substring(i))
            if (v.isNaN() || v.isInfinite()) return null
            return JsNumber.string(if (text[0] == '-') -v else v)
        }

        /** A decimal number: `[-+]? digits [. digits] [e [-+] digits]` (js-yaml's int and float, without `.inf` and `.nan`). */
        fun isNumber(text: String): Boolean {
            var i = 0
            val n = text.length
            if (i < n && (text[i] == '-' || text[i] == '+')) i++
            val digitsStart = i
            while (i < n && CharClasses.isDigit(text[i])) i++
            var digits = i - digitsStart
            if (i < n && text[i] == '.') {
                i++
                val f = i
                while (i < n && CharClasses.isDigit(text[i])) i++
                digits += i - f
            }
            if (digits == 0) return false
            if (i < n && (text[i] == 'e' || text[i] == 'E')) {
                i++
                if (i < n && (text[i] == '-' || text[i] == '+')) i++
                val ex = i
                while (i < n && CharClasses.isDigit(text[i])) i++
                if (i == ex) return false
            }
            return i == n
        }
    }
}

/**
 * One diagram family's own settings in the source configuration: the `flowchart:`, `sequence:`,
 * `state:`, `class:` or `er:` object of the frontmatter `config:` and of `%%{init}%%` directives. The
 * [ConfigReader] reads what every family shares (`themeVariables`, `markdownAutoWrap`, the frontmatter
 * `title`, Mermaid's sanitizeDirective) and hands the family's object to its section. Each family has
 * its section in its own files ([FlowchartConfigSection] for flowcharts); a family that reads none of
 * its settings yet uses [IgnoredConfigSection].
 */
internal abstract class ConfigSection {
    /** The config key of this family's settings, such as `flowchart` or `sequence`. */
    abstract val key: String

    /**
     * Where Mermaid's detectInit moves a directive's top-level `config`: the detected diagram's id
     * (`flowchart` for `flowchart-v2`, `sequence`, `stateDiagram`, `classDiagram`, `er`). When that is
     * not one of Mermaid's config keys (`stateDiagram`, `classDiagram`), Mermaid drops it.
     */
    abstract val directiveConfigKey: String

    /**
     * Reads this family's object [map] (already sanitized). With [clearOnNull] (the only init
     * directive) a null value clears what the frontmatter set; otherwise a null changes nothing.
     * Problems go to [reader]'s [ConfigReader.problems] ([ConfigReader.ignored] for keys merfolk does not use).
     */
    abstract fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader)

    /** A null for the whole object, in the only init directive: clears what the frontmatter set. */
    abstract fun clear()

    /**
     * A top-level config key other than the shared ones and the family objects, such as the sequence
     * diagram's `wrap`. True when the family reads it; otherwise the reader reports it as ignored
     * (`MF2008`). A null value is never passed.
     */
    open fun readTopLevel(key: String, value: ConfigValue, reader: ConfigReader): Boolean = false

    /**
     * A directive that is not `init` or `initialize`, such as `%%{wrap}%%`, in source order, with its
     * original range. True when the family reads it; otherwise the reader reports it as ignored (`MF2008`).
     */
    open fun readDirective(type: String, start: Int, end: Int, reader: ConfigReader): Boolean = false

    /**
     * A top-level frontmatter key other than `title` and `config`, such as the Gantt chart's
     * `displayMode` (Mermaid's frontmatter reads `title`, `displayMode` and `config` only), after the
     * frontmatter's `config:`. True when the family reads it; otherwise it is ignored, as in Mermaid.
     */
    open fun readFrontmatterKey(key: String, value: ConfigValue, reader: ConfigReader): Boolean = false
}

/** A family that reads none of its own settings yet: each key is an `MF2008` info, as merfolk does not use it. */
internal class IgnoredConfigSection(override val key: String, override val directiveConfigKey: String) : ConfigSection() {
    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            if (map.values[i].kind == ConfigValue.NULL) continue
            reader.ignored(key + "." + map.keys[i], map.keyStarts[i], map.keyEnds[i])
        }
    }

    override fun clear() {}
}

/** The `flowchart:` settings merfolk draws with: [FlowConfig]'s, apart from `themeVariables` and `markdownAutoWrap`. */
/**
 * The ranges merfolk takes a config number in ([ConfigReader.clamped]), shared by the families: a font
 * size (an element style's `font-size` has the same bound), a padding, margin or gap, a stroke, and the
 * width or height of a chart, a shape or a wrapped line.
 */
internal object ConfigLimits {
    const val MIN_FONT = 1.0
    const val MAX_FONT = 200.0
    const val MAX_GAP = 1000.0
    const val MAX_STROKE = 100.0
    const val MAX_EXTENT = 10000.0
}

internal class FlowchartConfigSection : ConfigSection() {
    private companion object {
        /** Mermaid's `nodeSpacing` and `rankSpacing`, at most: as class diagrams take them. */
        const val MAX_SPACING = 2000.0
    }

    override val key: String get() = "flowchart"
    override val directiveConfigKey: String get() = "flowchart"

    var curve: String? = null
    var nodeSpacing: Double? = null
    var rankSpacing: Double? = null
    var wrappingWidth: Double? = null
    var inheritDir = false

    override fun clear() {
        curve = null
        nodeSpacing = null
        rankSpacing = null
        wrappingWidth = null
        inheritDir = false
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "curve" -> curve = null
                    "nodeSpacing" -> nodeSpacing = null
                    "rankSpacing" -> rankSpacing = null
                    "wrappingWidth" -> wrappingWidth = null
                    "inheritDir" -> inheritDir = false
                }
                continue
            }
            when (key) {
                "curve" -> if (v.kind == ConfigValue.STRING) {
                    curve = v.text
                    if (v.text !in FlowConfig.DRAWN_CURVES) {
                        reader.problems.add(
                            ConfigReader.Problem(DiagnosticCode.IGNORED_CONFIG, Severity.INFO, ConfigReader.curveMessage(v.text), v.start, v.end),
                        )
                    }
                }
                "nodeSpacing" -> reader.clamped("flowchart.$key", v, 0.0, MAX_SPACING)?.let { nodeSpacing = it }
                "rankSpacing" -> reader.clamped("flowchart.$key", v, 0.0, MAX_SPACING)?.let { rankSpacing = it }
                "wrappingWidth" -> reader.clamped("flowchart.$key", v, 0.0, ConfigLimits.MAX_EXTENT)?.let { wrappingWidth = it }
                "inheritDir" -> inheritDir = v.truthy()
                else -> reader.ignored("flowchart.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }

    /** The flowchart's [FlowConfig]: [reader]'s shared settings with these. */
    fun config(reader: ConfigReader): FlowConfig {
        val variables = reader.themeVariables()
        if (variables.isEmpty() && curve == null && nodeSpacing == null && rankSpacing == null && wrappingWidth == null &&
            reader.markdownAutoWrap && !inheritDir
        ) {
            return FlowConfig.DEFAULT
        }
        return FlowConfig(variables, curve, nodeSpacing, rankSpacing, wrappingWidth, reader.markdownAutoWrap, inheritDir)
    }
}

/**
 * Reads a source's frontmatter and directives: the frontmatter `title`, `themeVariables`,
 * `markdownAutoWrap` and, through [section], the diagram family's own settings; and reports what
 * merfolk ignores (`MF2008`), what Mermaid rejects (`MF1008`) and the YAML merfolk cannot read yet
 * (`MF2004`). Parsers run it through [SourceConfig.read].
 */
internal class ConfigReader(
    private val source: String,
    private val src: MermaidSource,
    val section: ConfigSection,
    private val charge: ConfigCharge = ConfigCharge.NONE,
) {
    class Problem(val code: DiagnosticCode, val severity: Severity, val message: String, val start: Int, val end: Int)

    val problems = ArrayList<Problem>()
    var title: String? = null
        private set

    /** `markdownAutoWrap`: false keeps Markdown labels on the lines they are written on. */
    var markdownAutoWrap = true
        private set

    private val themeNames = ArrayList<String>()
    private val themeValues = ArrayList<String>()
    private val themeStarts = ArrayList<Int>()
    private val themeEnds = ArrayList<Int>()

    /** Each theme variable's place in [themeNames], so a list of thousands of items is read in linear time. */
    private val themeIndex = HashMap<String, Int>() // lookup only, never iterated

    /**
     * Reads everything. Returns false when the frontmatter is not YAML Mermaid reads (an `MF1008` or
     * `MF2004` problem), or the parse's Control said stop ([ConfigCharge]: then nothing more is read).
     */
    fun read(): Boolean {
        val fm = src.frontmatter
        if (fm != null && !readFrontmatter(fm[0], fm[1])) return false
        if (charge.stopped) return false
        readDirectives()
        return !charge.stopped
    }

    /** [themeVariables] as last made; null once a variable has changed since. */
    private var themeList: List<ThemeVariable>? = null

    /**
     * `themeVariables`, in the order first written; a later value of the same name replaces the earlier.
     * Made once (the parse's theme check and the family's model both ask, and a list can hold thousands).
     */
    fun themeVariables(): List<ThemeVariable> {
        if (themeNames.isEmpty()) return emptyList()
        themeList?.let { return it }
        val variables = ArrayList<ThemeVariable>(themeNames.size)
        for (i in themeNames.indices) variables.add(ThemeVariable(themeNames[i], themeValues[i], src.originalRange(themeStarts[i], themeEnds[i])))
        themeList = variables
        return variables
    }

    /** An `MF2008` info: merfolk ignores the value of the config key [name], because [why], between [start] and [end]. */
    fun ignoredValue(name: String, why: String, start: Int, end: Int) {
        problems.add(Problem(DiagnosticCode.IGNORED_CONFIG, Severity.INFO, "The value of '$name' is ignored: $why", start, end))
    }

    /**
     * [v]'s number when it is a number (infinite ones too), else null, for the caller to report. A
     * number outside [min] to [max] is the nearer end, with an `MF2008` warning on the value: no setting
     * reaches the measurer or the layout as a size they cannot take (`titleFontSize: 1e9`, a negative
     * padding).
     */
    fun clamped(name: String, v: ConfigValue, min: Double, max: Double): Double? {
        if (v.kind != ConfigValue.NUMBER) return null
        val d = v.text.toDoubleOrNull() ?: return null
        if (d.isNaN()) return null
        if (d >= min && d <= max) return d
        val c = if (d < min) min else max
        problems.add(
            Problem(
                DiagnosticCode.IGNORED_CONFIG, Severity.WARNING,
                "The value of '$name' is outside ${amount(min)} to ${amount(max)}; merfolk uses ${amount(c)}", v.start, v.end,
            ),
        )
        return c
    }

    /** An `MF2008` info: merfolk does not use the config key [name], between [start] and [end]. */
    fun ignored(name: String, start: Int, end: Int) {
        problems.add(Problem(DiagnosticCode.IGNORED_CONFIG, Severity.INFO, "The config key '$name' is ignored: merfolk does not use it", start, end))
    }

    /** An `MF2008` info: merfolk does not use the config key [name], because [why], between [start] and [end]. */
    fun ignoredKey(name: String, why: String, start: Int, end: Int) {
        problems.add(Problem(DiagnosticCode.IGNORED_CONFIG, Severity.INFO, "The config key '$name' is ignored: $why", start, end))
    }

    private fun readFrontmatter(start: Int, end: Int): Boolean {
        // The opening fence: indent, `---`, white space to the line end.
        var p = start
        while (p < end && (source[p] == ' ' || source[p] == '\t')) p++
        val indent = source.substring(start, p)
        while (p < end && source[p] != '\n' && source[p] != '\r') p++
        if (p < end && source[p] == '\r' && p + 1 < end && source[p + 1] == '\n') p++
        val bodyStart = minOf(p + 1, end)
        // The closing fence: the first later line that is the indent, `---` and white space.
        val fence = "$indent---"
        var lineStart = bodyStart
        var bodyEnd = bodyStart
        while (lineStart < end) {
            var e = lineStart
            while (e < end && source[e] != '\n' && source[e] != '\r') e++
            if (MermaidSource.startsWith(source, fence, lineStart)) {
                var k = lineStart + fence.length
                while (k < e && CharClasses.isJsSpace(source[k])) k++
                if (k >= e) {
                    bodyEnd = if (lineStart > bodyStart) lineBreakStart(lineStart) else bodyStart
                    break
                }
            }
            lineStart = if (e < end && source[e] == '\r' && e + 1 < end && source[e + 1] == '\n') e + 2 else e + 1
        }
        if (!charge.text(bodyEnd - bodyStart)) return false
        val reader = YamlConfigReader(source, bodyStart, bodyEnd, indent, charge)
        val root = reader.read()
        if (charge.stopped) return false
        val problem = reader.problem
        if (problem != null) {
            problems.add(Problem(DiagnosticCode.INVALID_FRONTMATTER, Severity.ERROR, "Frontmatter is not valid YAML: ${problem.message}", problem.start, problem.end))
            return false
        }
        val unsupported = reader.unsupported
        if (unsupported != null) {
            problems.add(
                Problem(DiagnosticCode.UNSUPPORTED_SYNTAX, Severity.ERROR, "Frontmatter with ${unsupported.message} is not supported yet; it is ignored", start, end),
            )
            return false
        }
        if (root == null || root.kind != ConfigValue.MAP) return true
        for (i in root.keys.indices) {
            if (charge.stopped) return false
            val key = root.keys[i]
            val v = root.values[i]
            if (key == "title") {
                // Mermaid's `if (parsed.title)`: a truthy scalar, as text.
                if (v.kind != ConfigValue.MAP && v.kind != ConfigValue.LIST && v.truthy()) title = v.text
            } else if (key == "config") {
                if (v.kind == ConfigValue.MAP) {
                    sanitize(v, false, false)
                    readConfig(v, false, false)
                }
            }
        }
        for (i in root.keys.indices) {
            val key = root.keys[i]
            if (key != "title" && key != "config") section.readFrontmatterKey(key, root.values[i], this)
        }
        return true
    }

    /** Where the line break before the line at [lineStart] begins. */
    private fun lineBreakStart(lineStart: Int): Int {
        var b = lineStart - 1
        if (b > 0 && source[b] == '\n' && source[b - 1] == '\r') b--
        return b
    }

    /** `%%{init: …}%%` and `%%{initialize: …}%%`: JSON, read once all are known (one bad one drops them all, as in Mermaid). */
    private fun readDirectives() {
        val inits = ArrayList<ConfigValue>()
        var broken = false
        var initCount = 0
        for (d in src.directives) {
            val start = d[0]
            val end = d[1]
            val type = source.substring(d[2], d[3])
            // Mermaid's `JSON.parse(match[4].trim())`.
            var p = d[5]
            var argsEnd = d[6]
            while (p < argsEnd && CharClasses.isJsSpace(source[p])) p++
            while (argsEnd > p && CharClasses.isJsSpace(source[argsEnd - 1])) argsEnd--
            if (!isInit(type)) {
                if (section.readDirective(type, start, end, this)) continue
                problems.add(Problem(DiagnosticCode.IGNORED_CONFIG, Severity.INFO, "The '%%{$type}%%' directive is ignored", start, end))
                continue
            }
            initCount++
            if (d[4] != MermaidSource.ARGS_BODY || p >= argsEnd) continue
            if (!charge.text(argsEnd - p)) return
            val reader = JsonConfigReader(source, p, argsEnd, charge)
            val value = reader.read()
            if (charge.stopped) return
            if (value == null) {
                broken = true
                problems.add(
                    Problem(DiagnosticCode.IGNORED_CONFIG, Severity.INFO, "The directive is not valid JSON, so Mermaid ignores every init directive", start, end),
                )
                continue
            }
            if (value.kind == ConfigValue.MAP) inits.add(value)
        }
        if (broken) return
        // With two or more, Mermaid's detectInit sanitizes each before it moves `config` to `flowchart`,
        // so `config` (not a config key) is dropped; one directive keeps it.
        val single = initCount < 2
        for (v in inits) {
            if (charge.stopped) return
            sanitize(v, true, !single)
            readConfig(v, true, single)
        }
    }

    /** Mermaid's detectInit: a directive type that matches `init\b` or `initialize\b` anywhere. */
    private fun isInit(type: String): Boolean {
        var i = type.indexOf("init")
        while (i >= 0) {
            val after = i + 4
            if (after >= type.length || !CharClasses.isWord(type[after])) return true
            if (MermaidSource.startsWith(type, "initialize", i) && (i + 10 >= type.length || !CharClasses.isWord(type[i + 10]))) return true
            i = type.indexOf("init", i + 1)
        }
        return false
    }

    /**
     * Mermaid's sanitizeDirective on one config object, which it runs on the frontmatter and directive
     * config merged (and on each directive first when there are two or more): every key that starts with
     * `__`, holds `proto` or `constr`, or is not one of Mermaid's config keys is dropped, at any depth
     * (an `MF2008` info). Dictionary objects (`nodeColors`, `filenameIcons`, `extensionIcons`) are left
     * alone: merfolk reads none of them. A directive's top-level `config` is kept when it is the only init
     * directive ([inDirective] and not [multi]), as Mermaid moves it to `flowchart` before it sanitizes,
     * and dropped when there are more. Null values are handled where they are read, and
     * `themeVariables` strings by [sanitizedTheme]. Iterative. The only directive's `config` is kept
     * when Mermaid moves it to a config key ([ConfigSection.directiveConfigKey]), else dropped.
     */
    private fun sanitize(root: ConfigValue, inDirective: Boolean, multi: Boolean) {
        val movedKey = section.directiveConfigKey
        val movedKnown = MermaidTables.isConfigKey(movedKey)
        val stack = ArrayList<ConfigValue>()
        val paths = ArrayList<String>()
        stack.add(root)
        paths.add("")
        while (stack.isNotEmpty()) {
            val map = stack.removeAt(stack.size - 1)
            val path = paths.removeAt(paths.size - 1)
            var w = 0
            for (i in map.keys.indices) {
                val key = map.keys[i]
                val v = map.values[i]
                val name = path + key
                val known = !key.startsWith("__") && !key.contains("proto") && !key.contains("constr") && MermaidTables.isConfigKey(key)
                val movedConfig = inDirective && path.isEmpty() && key == "config"
                if (!known && !(movedConfig && !multi && movedKnown)) {
                    val why = if (movedConfig && multi) {
                        "with more than one init directive, Mermaid drops it"
                    } else if (movedConfig) {
                        "Mermaid moves it to '$movedKey', which is not a config key"
                    } else {
                        "Mermaid does not know it"
                    }
                    problems.add(Problem(DiagnosticCode.IGNORED_CONFIG, Severity.INFO, "The config key '$name' is ignored: $why", map.keyStarts[i], map.keyEnds[i]))
                    continue
                }
                map.keys[w] = key
                map.values[w] = v
                map.keyStarts[w] = map.keyStarts[i]
                map.keyEnds[w] = map.keyEnds[i]
                w++
                if (v.kind == ConfigValue.MAP && key != "nodeColors" && key != "filenameIcons" && key != "extensionIcons") {
                    stack.add(v)
                    paths.add("$name.")
                }
            }
            while (map.keys.size > w) {
                map.keys.removeAt(map.keys.size - 1)
                map.values.removeAt(map.values.size - 1)
                map.keyStarts.removeAt(map.keyStarts.size - 1)
                map.keyEnds.removeAt(map.keyEnds.size - 1)
            }
        }
    }

    /**
     * One config object: frontmatter `config:` or a directive's (whose `config` key is the flowchart's,
     * when it is the only init directive). With [clearOnNull] (the only init directive) a null value
     * clears what the frontmatter set, as Mermaid's merge of the two does before sanitizeDirective
     * drops the null; otherwise a null is dropped and changes nothing.
     */
    private fun readConfig(map: ConfigValue, directive: Boolean, clearOnNull: Boolean) {
        // A directive's `config` replaces the family's object (Mermaid's detectInit moves it there;
        // sanitize has dropped it when it would go to a key that is not a config key).
        val sectionKey = section.key
        var sectionIndex = -1
        for (i in map.keys.indices) {
            if (map.keys[i] == sectionKey) sectionIndex = i
        }
        if (directive) {
            for (i in map.keys.indices) {
                if (map.keys[i] == "config") sectionIndex = i
            }
        }
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            val ks = map.keyStarts[i]
            val ke = map.keyEnds[i]
            if (key == "themeVariables") {
                if (v.kind == ConfigValue.MAP) readThemeVariables(v, clearOnNull)
                if (v.kind == ConfigValue.NULL && clearOnNull) clearTheme("")
                continue
            }
            if (key == sectionKey || (directive && key == "config")) {
                if (i == sectionIndex && v.kind == ConfigValue.MAP) section.read(v, clearOnNull, this)
                if (i == sectionIndex && v.kind == ConfigValue.NULL && clearOnNull) section.clear()
                continue
            }
            if (v.kind == ConfigValue.NULL) {
                if (key == "markdownAutoWrap" && clearOnNull) markdownAutoWrap = true
                continue
            }
            if (key == "markdownAutoWrap") {
                markdownAutoWrap = !(v.kind == ConfigValue.BOOL && v.text == "false")
                continue
            }
            // Other diagram types' settings (`sequence`, `gantt`, …) do not apply to this one.
            if (v.kind == ConfigValue.MAP && key != "elk") continue
            if (section.readTopLevel(key, v, this)) continue
            problems.add(Problem(DiagnosticCode.IGNORED_CONFIG, Severity.INFO, ignoredMessage(key), ks, ke))
        }
    }

    private fun ignoredMessage(key: String): String {
        val why = when (key) {
            "theme", "look", "handDrawnSeed" -> "merfolk draws one look, in light or dark"
            "darkMode" -> "the colour scheme comes from the system or the host"
            "layout", "elk" -> "merfolk lays out every flowchart itself"
            "htmlLabels" -> "merfolk draws its own labels"
            "fontFamily", "fontSize", "altFontFamily" -> "the host sets the font"
            "themeCSS" -> "merfolk draws without CSS"
            "securityLevel", "secure", "maxTextSize", "maxEdges", "startOnLoad" -> "only the host may set it"
            else -> "merfolk does not use it"
        }
        return "The config key '$key' is ignored: $why"
    }

    /**
     * `themeVariables`: each member, an object's members as `object.member` and an array's items as
     * `name[i]` (one level, as the resolver takes them); deeper values are left out. A string member is
     * as Mermaid's sanitizeDirective leaves it ([sanitizedTheme]). A null clears the member (and an
     * object's members) when [clearOnNull], and is dropped otherwise. Each member and item is an item of
     * [charge]'s.
     */
    private fun readThemeVariables(map: ConfigValue, clearOnNull: Boolean) {
        for (i in map.keys.indices) {
            if (!charge.item()) return
            val key = map.keys[i]
            val v = map.values[i]
            when (v.kind) {
                ConfigValue.MAP -> for (k in v.keys.indices) {
                    if (!charge.item()) return
                    val m = v.values[k]
                    if (m.kind == ConfigValue.NULL && clearOnNull) clearTheme("$key.${v.keys[k]}")
                    if (m.kind != ConfigValue.MAP && m.kind != ConfigValue.LIST && m.kind != ConfigValue.NULL) addTheme("$key.${v.keys[k]}", m, m.text)
                }
                ConfigValue.LIST -> for (k in v.values.indices) {
                    if (!charge.item()) return
                    val m = v.values[k]
                    if (m.kind != ConfigValue.MAP && m.kind != ConfigValue.LIST && m.kind != ConfigValue.NULL) addTheme("$key[$k]", m, m.text)
                }
                ConfigValue.NULL -> if (clearOnNull) clearTheme(key)
                ConfigValue.STRING -> addTheme(key, v, sanitizedTheme(v.text))
                else -> addTheme(key, v, v.text)
            }
        }
    }

    private fun addTheme(name: String, v: ConfigValue, value: String) {
        themeList = null
        val i = themeIndex[name]
        if (i != null) {
            themeValues[i] = value
            themeStarts[i] = v.start
            themeEnds[i] = v.end
            return
        }
        themeIndex[name] = themeNames.size
        themeNames.add(name)
        themeValues.add(value)
        themeStarts.add(v.start)
        themeEnds.add(v.end)
    }

    /** Removes the theme variable [name] and its members (`name.x`, `name[i]`); every one when [name] is empty. */
    private fun clearTheme(name: String) {
        themeList = null
        var w = 0
        for (i in themeNames.indices) {
            val n = themeNames[i]
            val gone = name.isEmpty() || n == name || n.startsWith("$name.") || n.startsWith("$name[")
            if (gone) {
                themeIndex.remove(n)
                continue
            }
            themeNames[w] = n
            themeValues[w] = themeValues[i]
            themeStarts[w] = themeStarts[i]
            themeEnds[w] = themeEnds[i]
            themeIndex[n] = w
            w++
        }
        while (themeNames.size > w) {
            themeNames.removeAt(themeNames.size - 1)
            themeValues.removeAt(themeValues.size - 1)
            themeStarts.removeAt(themeStarts.size - 1)
            themeEnds.removeAt(themeEnds.size - 1)
        }
    }

    companion object {
        fun curveMessage(name: String): String = "The curve '$name' is drawn as merfolk's default curve"

        /** [d] for a message: a whole number with its thousands grouped (`10,000`), else as JavaScript prints it. */
        fun amount(d: Double): String {
            if (d != kotlin.math.floor(d) || d >= 1e15 || d <= -1e15) return JsNumber.string(d)
            val digits = JsNumber.string(if (d < 0.0) -d else d)
            val out = StringBuilder()
            if (d < 0.0) out.append('-')
            for (k in digits.indices) {
                if (k > 0 && (digits.length - k) % 3 == 0) out.append(',')
                out.append(digits[k])
            }
            return out.toString()
        }

        /** A positive finite number, or null. Mermaid's spacings and widths are numbers. */
        fun number(v: ConfigValue): Double? {
            if (v.kind != ConfigValue.NUMBER) return null
            val d = v.text.toDoubleOrNull() ?: return null
            if (d.isNaN() || d.isInfinite() || d < 0.0 || d > LayoutValidation.MAX_SIZE) return null
            return d
        }

        /**
         * A `themeVariables` string as Mermaid's sanitizeDirective leaves it: unchanged when it matches
         * `/^[\d "#%(),.;A-Za-z]+$/`, else empty.
         */
        fun sanitizedTheme(value: String): String {
            if (value.isEmpty()) return value
            for (c in value) {
                val ok = (c in '0'..'9') || (c in 'a'..'z') || (c in 'A'..'Z') || c == ' ' || c == '"' || c == '#' ||
                    c == '%' || c == '(' || c == ')' || c == ',' || c == '.' || c == ';'
                if (!ok) return ""
            }
            return value
        }
    }
}
