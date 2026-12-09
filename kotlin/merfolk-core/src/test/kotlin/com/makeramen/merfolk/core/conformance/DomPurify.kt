package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.CharClasses

// A model of what Mermaid 12.2.0's sanitizeText (DOMPurify 3.5.1 under jsdom 25, strict security
// level) does to a label: the equivalence the `mermaidDb` comparison applies to merfolk's side before
// it calls a string different (conformance/README.md, "The Mermaid oracle"). merfolk draws labels as
// text and does not port DOMPurify; this is test code only. Port changes line by line to
// swift/Tests/MerfolkCoreTests/Conformance/DomPurify.swift.

/**
 * DOMPurify as Mermaid runs it on a label, for the strings this model reaches. DOMPurify parses the
 * label as an HTML document, removes what its default allowlists do not hold, and writes the body back
 * out; Mermaid stores that string. [sanitize] gives the same string, or null when the label holds HTML
 * outside the model:
 *
 * - **No `<`**: DOMPurify returns the string as it is (its shortcut for a string without a `<`), so
 *   `a && b` stays `a && b`.
 * - **Text** is written back with `&` as `&amp;`, U+00A0 as `&nbsp;`, `<` as `&lt;` and `>` as `&gt;`
 *   (`< owns` becomes `&lt; owns`). The character references `&amp;`, `&lt;`, `&gt;`, `&quot;`,
 *   `&apos;` and `&nbsp;` are read first; any other `&` followed by a letter, digit or `#` is outside
 *   the model. A `\r\n` or `\r` becomes `\n`, as the HTML parser does; the white space DOMPurify
 *   puts back at the start is kept as it was.
 * - **Tags** are read as the HTML tokenizer reads them: `<` and an ASCII letter starts one, which runs
 *   to `>` (a tag the string ends inside is dropped); names are lowercased; a duplicate attribute is
 *   dropped. Comments (`<!--…-->`), `<?…>`, `</>` and `</` followed by anything but a letter are
 *   dropped. Any other `<` is text. `<!` not followed by `--` is outside the model.
 * - **Elements** in [KEPT] (phrasing elements on DOMPurify's default allowlist, with no special
 *   tree-construction rule that applies without a `p` or a table) are kept and written back as
 *   `<name attr="value">…</name>`; the void ones ([VOID]) have no end tag and lose a self-closing `/`, so
 *   `<br/>` becomes `<br>`. An element whose name holds `-` or `:` (a custom element, such as
 *   `<diagram-type>`) is on no allowlist: DOMPurify removes it and keeps its content. Any other element
 *   name is outside the model. Elements still open at the end are closed. An end tag closes the
 *   innermost element only: one for an element that is open further out (misnested tags, which the
 *   tree builder repairs), and `<a>` inside an open `<a>`, are outside the model; an end tag for an
 *   element that is not open is dropped, but `</br>` is a `<br>`.
 * - **Attributes** of a kept element are written back in order as `name="value"`, with `&` as `&amp;`,
 *   U+00A0 as `&nbsp;` and `"` as `&quot;`, so `<a href='u'>` becomes `<a href="u">`. DOMPurify trims
 *   each value (but `value`'s) and drops an attribute when: its value holds a markup breakout
 *   ([breakout]); its name starts with `on`, or `data-` or `aria-` without being a valid one; it is
 *   `for` (on these elements); or it is not one of the URI-safe names ([URI_SAFE]), nor `data-…` or
 *   `aria-…`, and its value is not empty and is not an allowed URI ([allowedUri]; a `data:` URI on an
 *   `img`'s `src` is allowed). Names in [HTML_ATTRS] are kept by those rules; `id`, `name`, `target`
 *   (Mermaid's hook on links) and any other name are outside the model.
 */
internal object DomPurify {
    /** What DOMPurify writes back for [s], or null when [s] holds HTML outside the model. */
    fun sanitize(s: String): String? = sanitize(s, false)

    /**
     * As [sanitize]; with [sawTag] true, DOMPurify's shortcut for a string without a `<` is not taken
     * (the label merfolk compares had a `<br>` that merfolk turned into a line break).
     */
    fun sanitize(s: String, sawTag: Boolean): String? {
        if (!sawTag && s.indexOf('<') < 0) return s
        return Parser(s).run()
    }

    /** Elements kept, with their attributes (DOMPurify's allowlist, ordinary tree construction). */
    private val KEPT = setOf(
        "a", "abbr", "b", "bdi", "bdo", "big", "br", "cite", "code", "data", "del", "dfn", "div", "em", "font", "hr", "i",
        "img", "ins", "kbd", "mark", "q", "s", "samp", "small", "span", "strike", "strong", "sub", "sup", "time", "tt",
        "u", "var", "wbr",
    )

    /** The kept elements with no end tag. */
    private val VOID = setOf("br", "hr", "img", "wbr")

    /** DOMPurify's default HTML attributes, less `id` and `name` (its DOM-clobbering check) and `target`. */
    private val HTML_ATTRS = setOf(
        "accept", "action", "align", "alt", "autocapitalize", "autocomplete", "autopictureinpicture", "autoplay",
        "background", "bgcolor", "border", "capture", "cellpadding", "cellspacing", "checked", "cite", "class", "clear",
        "color", "cols", "colspan", "command", "commandfor", "controls", "controlslist", "coords", "crossorigin",
        "datetime", "decoding", "default", "dir", "disabled", "disablepictureinpicture", "disableremoteplayback",
        "download", "draggable", "enctype", "enterkeyhint", "exportparts", "face", "headers", "height", "hidden",
        "high", "href", "hreflang", "inert", "inputmode", "integrity", "ismap", "kind", "label", "lang", "list",
        "loading", "loop", "low", "max", "maxlength", "media", "method", "min", "minlength", "multiple", "muted",
        "nonce", "noshade", "novalidate", "nowrap", "open", "optimum", "part", "pattern", "placeholder", "playsinline",
        "popover", "popovertarget", "popovertargetaction", "poster", "preload", "pubdate", "radiogroup", "readonly",
        "rel", "required", "rev", "reversed", "role", "rows", "rowspan", "spellcheck", "scope", "selected", "shape",
        "size", "sizes", "slot", "span", "srclang", "start", "src", "srcset", "step", "style", "summary", "tabindex",
        "title", "translate", "type", "usemap", "valign", "value", "width", "wrap", "xmlns",
    )

    /** DOMPurify's attributes whose value is never checked as a URI. */
    private val URI_SAFE = setOf(
        "alt", "class", "for", "id", "label", "name", "pattern", "placeholder", "role", "summary", "title", "value",
        "style", "xmlns",
    )

    /** `ATTR_VALUE_BREAKOUT`: `/((--!?|])>)|<\/(style|script|title|xmp|textarea|noscript|iframe|noembed|noframes)/i`. */
    fun breakout(v: String): Boolean {
        if (v.contains("-->") || v.contains("--!>") || v.contains("]>")) return true
        val lower = asciiLower(v)
        for (t in BREAKOUT_TAGS) {
            if (lower.contains("</$t")) return true
        }
        return false
    }

    private val BREAKOUT_TAGS = listOf("style", "script", "title", "xmp", "textarea", "noscript", "iframe", "noembed", "noframes")

    /**
     * `IS_ALLOWED_URI` on the value without its white space and controls:
     * `^(?:(?:(?:f|ht)tps?|mailto|tel|callto|sms|cid|xmpp|matrix):|[^a-z]|[a-z+.\-]+(?:[^a-z+.\-:]|$))`,
     * ignoring case.
     */
    fun allowedUri(value: String): Boolean {
        val v = StringBuilder()
        for (c in value) {
            val u = c.code
            if (u <= 0x20 || u == 0xA0 || u == 0x1680 || u == 0x180E || u in 0x2000..0x2029 || u == 0x205F || u == 0x3000) continue
            v.append(c)
        }
        val s = asciiLower(v.toString())
        for (scheme in SCHEMES) {
            if (s.startsWith("$scheme:")) return true
        }
        if (s.isEmpty()) return false
        if (s[0] !in 'a'..'z') return true
        var i = 0
        while (i < s.length && (s[i] in 'a'..'z' || s[i] == '+' || s[i] == '.' || s[i] == '-')) i++
        return i == s.length || s[i] != ':'
    }

    private val SCHEMES = listOf("ftp", "ftps", "http", "https", "mailto", "tel", "callto", "sms", "cid", "xmpp", "matrix")

    private class Attr(val name: String, val value: String)

    /** The tokenizer, tree and serializer in one pass: the string is consumed, the output written. */
    private class Parser(input: String) {
        private val s: String
        private val out = StringBuilder()

        /** Open elements, innermost last; a removed (custom) element is open but not written. */
        private val open = ArrayList<String>()
        private val written = ArrayList<Boolean>()
        private var i = 0

        init {
            // The white space DOMPurify puts back at the start, as it was; the rest as the parser reads it.
            var lead = 0
            while (lead < input.length && (input[lead] == ' ' || input[lead] == '\t' || input[lead] == '\n' || input[lead] == '\r')) lead++
            out.append(input, 0, lead)
            s = input.substring(lead).replace("\r\n", "\n").replace('\r', '\n')
        }

        fun run(): String? {
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '<' -> if (!tag()) return null
                    c == '&' -> {
                        val d = reference() ?: return null
                        text(d)
                    }
                    c == '\u0000' -> return null
                    else -> {
                        text(c.toString())
                        i++
                    }
                }
            }
            for (k in open.indices.reversed()) close(k)
            return out.toString()
        }

        private fun text(t: String) {
            for (c in t) {
                when (c) {
                    '&' -> out.append("&amp;")
                    ' ' -> out.append("&nbsp;")
                    '<' -> out.append("&lt;")
                    '>' -> out.append("&gt;")
                    else -> out.append(c)
                }
            }
        }

        /** A character reference at [i] (on `&`): its text, or null outside the model. Moves past it. */
        private fun reference(): String? {
            for ((name, value) in REFERENCES) {
                if (s.startsWith(name, i)) {
                    i += name.length
                    return value
                }
            }
            val n = if (i + 1 < s.length) s[i + 1] else ' '
            if (n in 'a'..'z' || n in 'A'..'Z' || n in '0'..'9' || n == '#') return null
            i++
            return "&"
        }

        /** A `<` at [i]: a tag, a comment or text. False outside the model. */
        private fun tag(): Boolean {
            val n = if (i + 1 < s.length) s[i + 1] else ' '
            if (isAsciiLetter(n)) return startTag()
            if (n == '/') {
                val m = if (i + 2 < s.length) s[i + 2] else ' '
                if (isAsciiLetter(m)) return endTag()
                // `</>` is dropped; `</` and anything else is a bogus comment to the next `>`.
                skipPast('>', i + 2)
                return true
            }
            if (n == '?') {
                skipPast('>', i + 2)
                return true
            }
            if (n == '!') {
                if (!s.startsWith("<!--", i)) return false
                comment()
                return true
            }
            text("<")
            i++
            return true
        }

        private fun skipPast(c: Char, from: Int) {
            val at = s.indexOf(c, from)
            i = if (at < 0) s.length else at + 1
        }

        /** `<!--` at [i]: to `-->` or `--!>` (or `>` and `->` right after the opening), or the end. */
        private fun comment() {
            val body = i + 4
            if (s.startsWith(">", body)) {
                i = body + 1
                return
            }
            if (s.startsWith("->", body)) {
                i = body + 2
                return
            }
            var p = body
            while (p < s.length) {
                if (s.startsWith("-->", p)) {
                    i = p + 3
                    return
                }
                if (s.startsWith("--!>", p)) {
                    i = p + 4
                    return
                }
                p++
            }
            i = s.length
        }

        /** The tag at [i] (after `<` or `</`): its name and attributes, or null when the string ends inside it. */
        private fun readTag(nameStart: Int): Pair<String, List<Attr>>? {
            var p = nameStart
            val name = StringBuilder()
            while (p < s.length && !isTagSpace(s[p]) && s[p] != '/' && s[p] != '>') {
                if (s[p] == '\u0000') return null
                name.append(asciiLower(s[p]))
                p++
            }
            val attrs = ArrayList<Attr>()
            while (true) {
                while (p < s.length && (isTagSpace(s[p]) || s[p] == '/')) p++
                if (p >= s.length) return null
                if (s[p] == '>') {
                    i = p + 1
                    return Pair(name.toString(), attrs)
                }
                // An attribute name: a leading `=` is part of it.
                val an = StringBuilder()
                an.append(asciiLower(s[p]))
                p++
                while (p < s.length && !isTagSpace(s[p]) && s[p] != '/' && s[p] != '>' && s[p] != '=') {
                    an.append(asciiLower(s[p]))
                    p++
                }
                while (p < s.length && isTagSpace(s[p])) p++
                var value = ""
                if (p < s.length && s[p] == '=') {
                    p++
                    while (p < s.length && isTagSpace(s[p])) p++
                    if (p >= s.length) return null
                    val q = s[p]
                    val v = StringBuilder()
                    if (q == '"' || q == '\'') {
                        val close = s.indexOf(q, p + 1)
                        if (close < 0) return null
                        v.append(s, p + 1, close)
                        p = close + 1
                    } else if (q != '>') {
                        while (p < s.length && !isTagSpace(s[p]) && s[p] != '>') {
                            v.append(s[p])
                            p++
                        }
                    }
                    value = attributeValue(v.toString()) ?: return null
                }
                val n = an.toString()
                if (attrs.none { it.name == n }) attrs.add(Attr(n, value))
            }
        }

        /** An attribute value with its character references read, or null outside the model. */
        private fun attributeValue(v: String): String? {
            if (v.indexOf('&') < 0) return if (v.indexOf('\u0000') >= 0) null else v
            val b = StringBuilder()
            var p = 0
            outer@ while (p < v.length) {
                if (v[p] == '&') {
                    for ((name, value) in REFERENCES) {
                        if (v.startsWith(name, p)) {
                            b.append(value)
                            p += name.length
                            continue@outer
                        }
                    }
                    val n = if (p + 1 < v.length) v[p + 1] else ' '
                    if (n in 'a'..'z' || n in 'A'..'Z' || n in '0'..'9' || n == '#') return null
                }
                if (v[p] == '\u0000') return null
                b.append(v[p])
                p++
            }
            return b.toString()
        }

        private fun startTag(): Boolean {
            val (name, attrs) = readTag(i + 1) ?: run {
                i = s.length
                return true
            }
            val custom = isCustom(name)
            if (!custom && name !in KEPT) return false
            if (name == "a" && open.contains("a")) return false
            if (custom) {
                open.add(name)
                written.add(false)
                return true
            }
            out.append('<').append(name)
            for (a in attrs) {
                val kept = keep(name, a) ?: return false
                if (!kept) continue
                val v = if (a.name == "value") a.value else jsTrim(a.value)
                out.append(' ').append(a.name).append("=\"")
                for (c in v) {
                    when (c) {
                        '&' -> out.append("&amp;")
                        ' ' -> out.append("&nbsp;")
                        '"' -> out.append("&quot;")
                        else -> out.append(c)
                    }
                }
                out.append('"')
            }
            out.append('>')
            if (name !in VOID) {
                open.add(name)
                written.add(true)
            }
            return true
        }

        /** Whether DOMPurify keeps [a] on a [tag] element, or null outside the model. */
        private fun keep(tag: String, a: Attr): Boolean? {
            val name = a.name
            val value = if (name == "value") a.value else jsTrim(a.value)
            if (breakout(value)) return false
            if (name == "for") return tag == "label" || tag == "output"
            if (isData(name) || isAria(name)) return true
            if (name.startsWith("on") || name.startsWith("data-") || name.startsWith("aria-")) return false
            if (name !in HTML_ATTRS) return null
            if (name in URI_SAFE) return true
            if (allowedUri(value)) return true
            if ((name == "src" || name == "href") && value.startsWith("data:") && tag == "img") return true
            return value.isEmpty()
        }

        private fun endTag(): Boolean {
            val (name, _) = readTag(i + 2) ?: run {
                i = s.length
                return true
            }
            if (name == "br") {
                out.append("<br>")
                return true
            }
            if (!isCustom(name) && name !in KEPT) return false
            val at = open.lastIndexOf(name)
            if (at < 0) return true
            if (at != open.size - 1) return false
            close(at)
            return true
        }

        private fun close(k: Int) {
            if (written[k]) out.append("</").append(open[k]).append('>')
            open.removeAt(k)
            written.removeAt(k)
        }
    }

    private val REFERENCES = listOf(
        "&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&apos;" to "'", "&nbsp;" to " ",
    )

    /** A custom element (`-`) or one with a prefix (`:`): on none of DOMPurify's allowlists. */
    private fun isCustom(name: String): Boolean = (name.indexOf('-') >= 0 || name.indexOf(':') >= 0) && name != "annotation-xml"

    /** `DATA_ATTR`: `^data-[\-\w.·-￿]+$`. */
    private fun isData(n: String): Boolean {
        if (!n.startsWith("data-") || n.length == 5) return false
        for (k in 5 until n.length) {
            val c = n[k]
            if (!(c == '-' || c == '.' || CharClasses.isWord(c) || c.code >= 0xB7)) return false
        }
        return true
    }

    /** `ARIA_ATTR`: `^aria-[\-\w]+$`. */
    private fun isAria(n: String): Boolean {
        if (!n.startsWith("aria-") || n.length == 5) return false
        for (k in 5 until n.length) {
            val c = n[k]
            if (!(c == '-' || CharClasses.isWord(c))) return false
        }
        return true
    }

    private fun isAsciiLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'

    private fun isTagSpace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\u000C'

    private fun asciiLower(c: Char): Char = if (c in 'A'..'Z') c + 32 else c

    private fun asciiLower(v: String): String {
        val b = StringBuilder(v.length)
        for (c in v) b.append(asciiLower(c))
        return b.toString()
    }

    /** JavaScript's trim(). */
    private fun jsTrim(v: String): String {
        var a = 0
        var b = v.length
        while (a < b && CharClasses.isJsSpace(v[a])) a++
        while (b > a && CharClasses.isJsSpace(v[b - 1])) b--
        return v.substring(a, b)
    }
}
