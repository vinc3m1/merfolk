package com.makeramen.merfolk.core

// Element styles (`classDef`, `class`, `:::`, `style`, `linkStyle`): what merfolk draws from Mermaid's
// style declarations, and the values it reads in them. Internal tier. Port changes line by line to
// ElementStyles.swift.
//
// The declarations an element is drawn with are Mermaid 12.2.0's (`FlowDB.getData`): a node's are
// the `classDef`s `default`, `node` and its classes, in that order, then its `style` statements; an
// edge's are its classes', then `linkStyle default`, then its own `linkStyle`; a subgraph's are its
// classes', then its `style` statements. A later declaration of a property wins, as in CSS. Each is
// read as Pele reads them (`resolveStyle`): `property: value`, `!important` dropped, values that could
// escape a CSS declaration ignored.

/** What merfolk draws from an element's style declarations. Null means the theme's value. */
@MerfolkInternal
public class ResolvedStyle(
    /** The fill; alpha 0 for `none` (not drawn). */
    public val fill: Rgba? = null,
    /** The outline or line colour; alpha 0 for `none`. */
    public val stroke: Rgba? = null,
    public val strokeWidth: Double? = null,
    /** Dash and gap lengths; empty for solid (`none` or `0`). */
    public val strokeDash: List<Double>? = null,
    /** Label text colour (`color`). */
    public val color: Rgba? = null,
    /** Label weight (`font-weight`), 1 to 1000. */
    public val fontWeight: Int? = null,
    /** Label italic (`font-style`). */
    public val italic: Boolean? = null,
    /** Label size in points (`font-size` in px), above 0 and at most 200. */
    public val fontSize: Double? = null,
) {
    public val isEmpty: Boolean
        get() = fill == null && stroke == null && strokeWidth == null && strokeDash == null && color == null &&
            fontWeight == null && italic == null && fontSize == null

    public companion object {
        @JvmField
        public val NONE: ResolvedStyle = ResolvedStyle()
    }
}

/**
 * A check on a render's [control] every [EVERY] declarations read. A scene charges the declarations
 * its elements' styles read before it reads them (a unit each); a long list (a class named many
 * times, `classDef a,a,…`, one `linkStyle` on many edges, a class copied onto many elements) must
 * not then run long without a check. Without a control nothing stops.
 *
 * With [chargeDistinct], a scene that charges the declarations it reads by what finding a list in a
 * [StyleListCache] costs (a requirement diagram's, a fraction of a unit each) has the lists it then
 * resolves charged here: a unit per declaration unlike the one before it ([distinct]).
 */
internal class StyleChecks(private val control: Control?, private val chargeDistinct: Boolean = false) {
    private var pending = 0L

    /** Notes [n] more declarations read, and checks once [EVERY] are; false once the control says stop. */
    fun read(n: Int): Boolean {
        val c = control ?: return true
        if (c.stopReason != null) return false
        pending += n.toLong()
        if (pending < EVERY) return true
        pending = 0L
        c.charge(0)
        return c.stopReason == null
    }

    /**
     * Before a declaration unlike the one before it is read in a list being resolved (looked up in the
     * list's own map or parsed, [ElementStyles.resolve]): with [chargeDistinct], a unit, charged and
     * checked; false once the control says stop.
     */
    fun distinct(): Boolean {
        if (!chargeDistinct) return true
        val c = control ?: return true
        return c.charge(1)
    }

    companion object {
        /** Declarations read between two checks: a tenth of a millisecond or so on the JVM. */
        const val EVERY: Long = 4_096L
    }
}

/**
 * Classes' resolved declarations, each class resolved once, however many elements use it: a
 * `classDef` of thousands of declarations on thousands of elements costs its declarations once.
 * Exact: [ElementStyles.resolve] of an element's declarations is the [ElementStyles.merge] of its
 * parts' resolutions. [resolveClass] resolves a class's own.
 */
internal class ClassStyleCache(private val resolveClass: (String) -> ResolvedStyle) {
    private val resolved = HashMap<String, ResolvedStyle>() // lookup only, never iterated

    fun of(name: String): ResolvedStyle {
        val known = resolved[name]
        if (known != null) return known
        val style = resolveClass(name)
        resolved[name] = style
        return style
    }
}

/**
 * Elements' whole declaration lists, each distinct list resolved once (a requirement diagram copies a
 * class's declarations onto every element of it; one `linkStyle` names many edges). Lists are the
 * same when their code units are. [checks], when given, sees each list read (its lookup reads it).
 */
internal class StyleListCache(private val checks: StyleChecks? = null) {
    private val resolved = HashMap<List<String>, ResolvedStyle>() // lookup only, never iterated

    fun resolve(declarations: List<String>): ResolvedStyle {
        if (declarations.isEmpty()) return ResolvedStyle.NONE
        if (checks != null && !checks.read(declarations.size)) return ResolvedStyle.NONE
        val known = resolved[declarations]
        if (known != null) return known
        val style = ElementStyles.resolve(declarations, checks)
        resolved[declarations] = style
        return style
    }
}

@MerfolkInternal
public object ElementStyles {
    private val NONE_COLOR = Rgba(0, 0, 0, 0)

    /** A node's declarations, in the order they apply. */
    public fun node(model: FlowchartModel, node: FlowNode): List<String> {
        val out = ArrayList<String>()
        compile(model, DEFAULT_CLASS, out)
        compile(model, "node", out)
        for (c in node.classes) compile(model, c, out)
        out.addAll(node.styles)
        return out
    }

    /** An edge's declarations, in the order they apply. */
    public fun edge(model: FlowchartModel, edge: FlowEdge): List<String> {
        val out = ArrayList<String>()
        for (c in edge.classes) compile(model, c, out)
        out.addAll(model.defaultEdgeStyles)
        out.addAll(edge.styles)
        return out
    }

    /** A subgraph's declarations, in the order they apply. */
    public fun cluster(model: FlowchartModel, cluster: FlowCluster): List<String> {
        val out = ArrayList<String>()
        for (c in cluster.classes) compile(model, c, out)
        out.addAll(cluster.styles)
        return out
    }

    /** The class name every node takes. */
    public const val DEFAULT_CLASS: String = "default"

    /** Mermaid's getCompiledStyles for one class: its styles, then its text styles, trimmed. */
    private fun compile(model: FlowchartModel, name: String, out: MutableList<String>) {
        for (def in model.classDefs) {
            if (def.id != name) continue
            for (s in def.styles) out.add(MermaidLexing.jsTrim(s))
            for (s in def.textStyles) out.add(MermaidLexing.jsTrim(s))
            return
        }
    }

    /**
     * [under] with [over]'s values on top: what [resolve] gives for one list followed by another, from
     * the two lists' resolutions, since each property is its last readable value.
     */
    internal fun merge(under: ResolvedStyle, over: ResolvedStyle): ResolvedStyle {
        if (over.isEmpty) return under
        if (under.isEmpty) return over
        return ResolvedStyle(
            over.fill ?: under.fill, over.stroke ?: under.stroke, over.strokeWidth ?: under.strokeWidth,
            over.strokeDash ?: under.strokeDash, over.color ?: under.color, over.fontWeight ?: under.fontWeight,
            over.italic ?: under.italic, over.fontSize ?: under.fontSize,
        )
    }

    /**
     * The flowchart's classes, each resolved once ([ClassStyleCache]): its getCompiledStyles (its styles,
     * then its text styles, trimmed), found by name and read where it is (`classDef a,a,…` makes it
     * millions long); [checks], when given, sees them read.
     */
    internal fun classStyles(model: FlowchartModel, checks: StyleChecks? = null): ClassStyleCache {
        // The first classDef of each name, as [compile] finds it.
        val byName = HashMap<String, FlowClassDef>() // lookup only, never iterated
        for (def in model.classDefs) byName.putIfAbsent(def.id, def)
        return ClassStyleCache { name ->
            val def = byName[name]
            if (def == null) ResolvedStyle.NONE else merge(resolve(def.styles, checks, true), resolve(def.textStyles, checks, true))
        }
    }

    /** What [node] is drawn with: [node]'s declarations resolved, its classes' from [classes]. */
    internal fun nodeStyle(model: FlowchartModel, node: FlowNode, classes: ClassStyleCache): ResolvedStyle {
        var style = merge(classes.of(DEFAULT_CLASS), classes.of("node"))
        for (c in node.classes) style = merge(style, classes.of(c))
        return merge(style, resolve(node.styles))
    }

    /**
     * What [edge] is drawn with: [edge]'s declarations resolved, each distinct list once ([lists]: one
     * `linkStyle` names many edges); [defaults] is `linkStyle default`'s.
     */
    internal fun edgeStyle(edge: FlowEdge, classes: ClassStyleCache, defaults: ResolvedStyle, lists: StyleListCache): ResolvedStyle {
        var style = ResolvedStyle.NONE
        for (c in edge.classes) style = merge(style, classes.of(c))
        return merge(merge(style, defaults), lists.resolve(edge.styles))
    }

    /** What [cluster] is drawn with: [cluster]'s declarations resolved. */
    internal fun clusterStyle(cluster: FlowCluster, classes: ClassStyleCache): ResolvedStyle {
        var style = ResolvedStyle.NONE
        for (c in cluster.classes) style = merge(style, classes.of(c))
        return merge(style, resolve(cluster.styles))
    }

    /** What [declarations] draw: each property's last readable value. */
    public fun resolve(declarations: List<String>): ResolvedStyle = resolve(declarations, null)

    /**
     * [resolve], with [checks] seeing each declaration read (once they say stop, nothing: the render has
     * stopped), and each declaration trimmed first when [trim] is.
     */
    internal fun resolve(declarations: List<String>, checks: StyleChecks?, trim: Boolean = false): ResolvedStyle {
        if (declarations.isEmpty()) return ResolvedStyle.NONE
        var fill: Rgba? = null
        var stroke: Rgba? = null
        var strokeWidth: Double? = null
        var dash: List<Double>? = null
        var color: Rgba? = null
        var weight: Int? = null
        var italic: Boolean? = null
        var size: Double? = null
        // A declaration reads the same wherever it is, and a long list repeats them (a class named
        // many times, `classDef a,a,…`): there, each distinct one is read once.
        val read = if (declarations.size > REREAD) HashMap<String, ResolvedStyle>() else null // lookup only, never iterated
        var last: String? = null
        var lastOne = ResolvedStyle.NONE
        for (raw in declarations) {
            if (checks != null && !checks.read(1)) return ResolvedStyle.NONE
            // The same declaration again (a repeated class's list repeats them all): read already.
            val one = if (raw == last) {
                lastOne
            } else {
                if (checks != null && !checks.distinct()) return ResolvedStyle.NONE
                val d = if (trim) MermaidLexing.jsTrim(raw) else raw
                if (read == null) declaration(d) else read.getOrPut(d) { declaration(d) }
            }
            last = raw
            lastOne = one
            if (one.isEmpty) continue
            one.fill?.let { fill = it }
            one.stroke?.let { stroke = it }
            one.strokeWidth?.let { strokeWidth = it }
            one.strokeDash?.let { dash = it }
            one.color?.let { color = it }
            one.fontWeight?.let { weight = it }
            one.italic?.let { italic = it }
            one.fontSize?.let { size = it }
        }
        if (fill == null && stroke == null && strokeWidth == null && dash == null && color == null && weight == null &&
            italic == null && size == null
        ) {
            return ResolvedStyle.NONE
        }
        return ResolvedStyle(fill, stroke, strokeWidth, dash, color, weight, italic, size)
    }

    /** Lists longer than this read each distinct declaration once ([resolve]). */
    private const val REREAD = 16

    /** The one property [d] sets, or none: a declaration merfolk cannot read sets nothing. */
    private fun declaration(d: String): ResolvedStyle {
        val at = d.indexOf(':')
        if (at <= 0) return ResolvedStyle.NONE
        val property = MermaidLexing.jsTrim(d.substring(0, at)).asciiLower()
        val value = cleanValue(d.substring(at + 1)) ?: return ResolvedStyle.NONE
        val one = when (property) {
            "fill" -> paint(value)?.let { ResolvedStyle(fill = it) }
            "stroke" -> paint(value)?.let { ResolvedStyle(stroke = it) }
            "stroke-width" -> length(value)?.let { ResolvedStyle(strokeWidth = it) }
            "stroke-dasharray" -> dashArray(value)?.let { ResolvedStyle(strokeDash = it) }
            "color" -> color(value)?.let { ResolvedStyle(color = it) }
            "font-weight" -> fontWeight(value)?.let { ResolvedStyle(fontWeight = it) }
            "font-style" -> fontStyle(value)?.let { ResolvedStyle(italic = it) }
            "font-size" -> fontSize(value)?.let { ResolvedStyle(fontSize = it) }
            else -> null
        }
        return one ?: ResolvedStyle.NONE
    }

    /**
     * Why merfolk cannot draw the declaration [d] (one it reads, with a value it cannot), or null. For the
     * `MF4002` warning; declarations of other properties are ignored without one.
     */
    internal fun problem(d: String): String? {
        val at = d.indexOf(':')
        if (at <= 0) return null
        val property = MermaidLexing.jsTrim(d.substring(0, at)).asciiLower()
        val raw = MermaidLexing.jsTrim(d.substring(at + 1))
        val what = when (property) {
            "fill", "stroke", "color" -> "a colour"
            "stroke-width" -> "a width in px"
            "stroke-dasharray" -> "a list of dash lengths"
            "font-weight" -> "a font weight"
            "font-style" -> "a font style"
            "font-size" -> "a size in px up to 200"
            else -> return null
        }
        val value = cleanValue(d.substring(at + 1))
        val ok = value != null && when (property) {
            "fill", "stroke" -> paint(value) != null
            "color" -> color(value) != null
            "stroke-width" -> length(value) != null
            "stroke-dasharray" -> dashArray(value) != null
            "font-weight" -> fontWeight(value) != null
            "font-style" -> fontStyle(value) != null
            else -> fontSize(value) != null
        }
        if (ok) return null
        return "The $property value '${quote(raw)}' is not $what; it is ignored"
    }

    /** [s] cut at 24 UTF-16 units (not inside a surrogate pair), with `…` when cut, for messages. */
    private fun quote(s: String): String {
        if (s.length <= 24) return s
        var end = 24
        if (Character.isHighSurrogate(s[end - 1]) && Character.isLowSurrogate(s[end])) end--
        return s.substring(0, end) + "…"
    }

    /** The value without `!important`, trimmed; null when empty or when it could escape a CSS declaration (Pele's RE_UNSAFE). */
    private fun cleanValue(raw: String): String? {
        var v = raw
        while (true) {
            val i = indexOfIgnoreCase(v, "!important")
            if (i < 0) break
            v = v.substring(0, i) + v.substring(i + 10)
        }
        v = MermaidLexing.jsTrim(v)
        if (v.isEmpty()) return null
        val lower = v.asciiLower()
        if (lower.contains("url(") || lower.contains("url (") || lower.contains("expression(") || lower.contains("javascript:") ||
            lower.contains("@import") || lower.contains("image-set") || lower.contains("/*")
        ) {
            return null
        }
        for (c in v) {
            if (c == '<' || c == '>' || c == '{' || c == '}' || c == ';' || c == '\\') return null
        }
        return v
    }

    private fun indexOfIgnoreCase(s: String, needle: String): Int {
        var i = 0
        while (i + needle.length <= s.length) {
            var k = 0
            while (k < needle.length && asciiLower(s[i + k]) == needle[k]) k++
            if (k == needle.length) return i
            i++
        }
        return -1
    }

    /** A fill or stroke: a CSS colour, or `none`. */
    private fun paint(value: String): Rgba? {
        if (value.asciiLower() == "none") return NONE_COLOR
        return color(value)
    }

    /** A CSS colour, read as the browser reads it (ThemeColor's CSS reading). */
    private fun color(value: String): Rgba? = ThemeColor.parseOverride(value)?.toRgba()

    /** A length: a number, optionally with `px`. */
    private fun length(value: String): Double? {
        val t = if (value.asciiLower().endsWith("px")) value.substring(0, value.length - 2) else value
        if (!isDecimal(t)) return null
        val d = t.toDoubleOrNull() ?: return null
        if (d < 0.0 || d > MAX_STROKE) return null
        return d
    }

    /** Dash and gap lengths, separated by spaces or commas; an odd list repeats (as SVG does); `none` or all zeros is solid. */
    private fun dashArray(value: String): List<Double>? {
        if (value.asciiLower() == "none") return emptyList()
        val parts = ArrayList<Double>()
        var i = 0
        while (i < value.length) {
            while (i < value.length && (value[i] == ' ' || value[i] == ',' || value[i] == '\t')) i++
            if (i >= value.length) break
            var e = i
            while (e < value.length && value[e] != ' ' && value[e] != ',' && value[e] != '\t') e++
            val d = length(value.substring(i, e)) ?: return null
            parts.add(d)
            i = e
        }
        if (parts.isEmpty()) return null
        var sum = 0.0
        for (p in parts) sum += p
        if (sum <= 0.0) return emptyList()
        if (parts.size % 2 == 1) {
            val n = parts.size
            for (k in 0 until n) parts.add(parts[k])
        }
        return parts
    }

    private fun fontWeight(value: String): Int? {
        when (value.asciiLower()) {
            "bold", "bolder" -> return 700
            "normal", "lighter" -> return 400
        }
        if (!isDecimal(value)) return null
        val d = value.toDoubleOrNull() ?: return null
        if (d < 1.0 || d > 1000.0) return null
        return d.toInt()
    }

    private fun fontStyle(value: String): Boolean? = when (value.asciiLower()) {
        "italic", "oblique" -> true
        "normal" -> false
        else -> null
    }

    /** A size in px (or a bare number), above 0 and at most 200 (Pele's range). */
    private fun fontSize(value: String): Double? {
        val t = if (value.asciiLower().endsWith("px")) value.substring(0, value.length - 2) else value
        if (!isDecimal(t)) return null
        val d = t.toDoubleOrNull() ?: return null
        if (d <= 0.0 || d > 200.0) return null
        return d
    }

    /** Digits with at most one `.`: what Pele's `^[\d.]+(px)?$` takes, but a number. */
    private fun isDecimal(s: String): Boolean {
        if (s.isEmpty()) return false
        var dots = 0
        var digits = 0
        for (c in s) {
            if (c == '.') {
                dots++
            } else if (CharClasses.isDigit(c)) {
                digits++
            } else {
                return false
            }
        }
        return dots <= 1 && digits > 0
    }

    /** The widest stroke merfolk draws from a style. */
    private const val MAX_STROKE = 1000.0
}

/**
 * Mermaid's `formatUrl` under its default `securityLevel: 'strict'`: `@braintree/sanitize-url` 7.1.2,
 * which turns `javascript:`, `data:` and `vbscript:` links into `about:blank` and normalises `http:`
 * and `https:` ones as the WHATWG URL parser does (lowercase host, default port dropped, `/` for an
 * empty path, spaces and the like percent-encoded). Hosts get the result as data; merfolk never opens it.
 */
internal object LinkUrl {
    const val BLANK = "about:blank"

    /** Mermaid's formatUrl: the trimmed link, sanitized; null when it is empty. */
    fun format(link: String): String? {
        val url = MermaidLexing.jsTrim(link)
        if (url.isEmpty()) return null
        return sanitize(url)
    }

    /**
     * sanitize-url on [url] as Mermaid hands it over: after encodeEntities, which runs before every
     * diagram's parser, so each `#name;` is a placeholder sanitize-url leaves alone (`&#106;avascript:`
     * is no script link there, and `&#35;` no `#`). The placeholders left in the result are turned
     * back, as the oracle's projection does; an `http:` link has them percent-encoded, as Mermaid does.
     */
    fun sanitize(url: String): String {
        val encoded = ClassEntityText(url).text
        // Each placeholder is longer than the `#name;` it stands for.
        return if (encoded.length == url.length) sanitizeEncoded(url) else ClassEntityText.decode(sanitizeEncoded(encoded))
    }

    private fun sanitizeEncoded(url: String): String {
        if (url.isEmpty()) return BLANK
        var decoded = decodeUri(MermaidLexing.jsTrim(url))
        var guard = 0
        while (true) {
            decoded = MermaidLexing.jsTrim(removeWhitespaceEscapes(removeControl(removeCtrlEntities(decodeHtmlCharacters(decoded)))))
            decoded = decodeUri(decoded)
            guard++
            if (guard > 32 || !needsDecoding(decoded)) break
        }
        if (decoded.isEmpty()) return BLANK
        if (decoded[0] == '.' || decoded[0] == '/') return decoded
        val trimmed = trimStart(decoded)
        val scheme = schemeOf(trimmed) ?: return decoded
        val lower = MermaidLexing.jsTrim(scheme.asciiLower())
        if (isInvalidProtocol(lower)) return BLANK
        val back = trimmed.replace('\\', '/')
        if (lower == "mailto:" || lower.contains("://")) return back
        if (lower == "http:" || lower == "https:") return WhatwgUrl.serialize(back) ?: BLANK
        return back
    }

    /** `/^.+(:|&colon;)/m`'s first match: the first line up to its last `:` (or `&colon;`), or null. */
    private fun schemeOf(s: String): String? {
        var lineEnd = 0
        while (lineEnd < s.length && s[lineEnd] != '\n' && s[lineEnd] != '\r' && s[lineEnd] != '\u2028' && s[lineEnd] != '\u2029') lineEnd++
        var best = -1
        var i = 1
        while (i < lineEnd) {
            if (s[i] == ':') best = i + 1
            if (i + 7 <= lineEnd && MermaidSource.startsWith(s, "&colon;", i)) best = maxOf(best, i + 7)
            i++
        }
        return if (best < 0) null else s.substring(0, best)
    }

    /** `/^([^\w]*)(javascript|data|vbscript)/im`. */
    private fun isInvalidProtocol(scheme: String): Boolean {
        var lineStart = 0
        while (lineStart <= scheme.length) {
            var i = lineStart
            while (i < scheme.length && !CharClasses.isWord(scheme[i]) && scheme[i] != '\n' && scheme[i] != '\r') i++
            if (MermaidSource.startsWith(scheme, "javascript", i) || MermaidSource.startsWith(scheme, "data", i) ||
                MermaidSource.startsWith(scheme, "vbscript", i)
            ) {
                return true
            }
            val nl = scheme.indexOf('\n', lineStart)
            if (nl < 0) break
            lineStart = nl + 1
        }
        return false
    }

    private fun trimStart(s: String): String {
        var i = 0
        while (i < s.length && CharClasses.isJsSpace(s[i])) i++
        return s.substring(i)
    }

    private fun isControl(c: Char): Boolean =
        c <= '\u001f' || (c in '\u007f'..'\u009f') || (c in '\u2000'..'\u200d') || c == '\ufeff'

    private fun removeControl(s: String): String {
        val out = StringBuilder(s.length)
        for (c in s) {
            if (!isControl(c)) out.append(c)
        }
        return out.toString()
    }

    /** `&#(\w+)(^\w|;)?` becomes `String.fromCharCode(\1)` (a non-number gives U+0000, removed later). */
    private fun decodeHtmlCharacters(input: String): String {
        val s = removeControl(input)
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '&' && i + 2 < s.length && s[i + 1] == '#' && CharClasses.isWord(s[i + 2])) {
                var e = i + 2
                while (e < s.length && CharClasses.isWord(s[e])) e++
                out.append(fromCharCode(s.substring(i + 2, e)))
                if (e < s.length && s[e] == ';') e++
                i = e
                continue
            }
            out.append(s[i])
            i++
        }
        return out.toString()
    }

    /** JavaScript's String.fromCharCode(Number(text)): ToUint16 of the number, U+0000 for NaN. */
    private fun fromCharCode(text: String): Char {
        var v = 0L
        for (c in text) {
            if (!CharClasses.isDigit(c)) return '\u0000'
            v = (v * 10 + (c - '0')) % 65536
        }
        return v.toInt().toChar()
    }

    /** `&(newline|tab);`, any case. */
    private fun removeCtrlEntities(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '&') {
                val rest = s.substring(i + 1, minOf(s.length, i + 9)).asciiLower()
                if (rest.startsWith("newline;")) {
                    i += 9
                    continue
                }
                if (rest.startsWith("tab;")) {
                    i += 5
                    continue
                }
            }
            out.append(s[i])
            i++
        }
        return out.toString()
    }

    /** `(\\|%5[cC])((%(6[eE]|72|74))|[nrt])`. */
    private fun removeWhitespaceEscapes(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val lead = if (s[i] == '\\') 1 else if (i + 2 < s.length && s[i] == '%' && s[i + 1] == '5' && (s[i + 2] == 'c' || s[i + 2] == 'C')) 3 else 0
            if (lead > 0) {
                val j = i + lead
                if (j < s.length && (s[j] == 'n' || s[j] == 'r' || s[j] == 't')) {
                    i = j + 1
                    continue
                }
                if (j + 2 < s.length && s[j] == '%') {
                    val a = s[j + 1]
                    val b = s[j + 2]
                    if ((a == '6' && (b == 'e' || b == 'E')) || (a == '7' && (b == '2' || b == '4'))) {
                        i = j + 3
                        continue
                    }
                }
            }
            out.append(s[i])
            i++
        }
        return out.toString()
    }

    private fun needsDecoding(s: String): Boolean {
        for (c in s) {
            if (isControl(c)) return true
        }
        if (s != decodeHtmlCharacters(s)) return true
        if (s != removeCtrlEntities(s)) return true
        return s != removeWhitespaceEscapes(s)
    }

    /** decodeURIComponent, or the text as it is when that throws (a `%` that is not an escape). */
    fun decodeUri(s: String): String {
        if (s.indexOf('%') < 0) return s
        val bytes = ArrayList<Int>()
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '%') {
                out.append(c)
                i++
                continue
            }
            // A run of escapes: decode it as UTF-8, or fail.
            bytes.clear()
            while (i < s.length && s[i] == '%') {
                if (i + 2 >= s.length) return s
                val h = JsonConfigReader.hexValue(s[i + 1])
                val l = JsonConfigReader.hexValue(s[i + 2])
                if (h < 0 || l < 0) return s
                bytes.add(h * 16 + l)
                i += 3
            }
            if (!appendUtf8(bytes, out)) return s
        }
        return out.toString()
    }

    /** Strict UTF-8, as decodeURIComponent reads it; false on any bad sequence. */
    private fun appendUtf8(bytes: List<Int>, out: StringBuilder): Boolean {
        var k = 0
        while (k < bytes.size) {
            val b = bytes[k]
            val n: Int
            var cp: Int
            var min: Int
            when {
                b < 0x80 -> {
                    out.append(b.toChar())
                    k++
                    continue
                }
                b and 0xE0 == 0xC0 -> {
                    n = 1
                    cp = b and 0x1F
                    min = 0x80
                }
                b and 0xF0 == 0xE0 -> {
                    n = 2
                    cp = b and 0x0F
                    min = 0x800
                }
                b and 0xF8 == 0xF0 -> {
                    n = 3
                    cp = b and 0x07
                    min = 0x10000
                }
                else -> return false
            }
            if (k + n >= bytes.size) return false
            for (j in 1..n) {
                val c = bytes[k + j]
                if (c and 0xC0 != 0x80) return false
                cp = (cp shl 6) or (c and 0x3F)
            }
            if (cp < min || cp > 0x10FFFF || (cp in 0xD800..0xDFFF)) return false
            if (cp >= 0x10000) {
                val u = cp - 0x10000
                out.append((0xD800 + (u shr 10)).toChar())
                out.append((0xDC00 + (u and 0x3FF)).toChar())
            } else {
                out.append(cp.toChar())
            }
            k += n + 1
        }
        return true
    }
}

/**
 * The part of the WHATWG URL standard sanitize-url relies on for `http:` and `https:` links:
 * parse and serialise (`new URL(url).toString()`). Returns null where `URL.canParse` is false.
 * Hosts are lowercased ASCII; a host with other characters (which would need IDNA) is kept as
 * written, percent-encoded.
 */
internal object WhatwgUrl {
    fun serialize(input: String): String? {
        // Leading and trailing C0 controls and spaces go; tabs and newlines anywhere go.
        var start = 0
        var end = input.length
        while (start < end && input[start] <= ' ') start++
        while (end > start && input[end - 1] <= ' ') end--
        val sb = StringBuilder()
        for (i in start until end) {
            val c = input[i]
            if (c != '\t' && c != '\n' && c != '\r') sb.append(c)
        }
        val s = sb.toString()
        val colon = s.indexOf(':')
        if (colon <= 0) return null
        val scheme = s.substring(0, colon).asciiLower()
        if (scheme != "http" && scheme != "https") return null
        var i = colon + 1
        // Special schemes: any number of slashes (backslashes are already slashes).
        while (i < s.length && (s[i] == '/' || s[i] == '\\')) i++
        var authorityEnd = i
        while (authorityEnd < s.length && s[authorityEnd] != '/' && s[authorityEnd] != '\\' && s[authorityEnd] != '?' && s[authorityEnd] != '#') authorityEnd++
        var authority = s.substring(i, authorityEnd)
        var userinfo = ""
        val at = authority.lastIndexOf('@')
        if (at >= 0) {
            userinfo = authority.substring(0, at)
            authority = authority.substring(at + 1)
        }
        var host = authority
        var port = ""
        if (!host.startsWith("[")) {
            val pc = host.lastIndexOf(':')
            if (pc >= 0) {
                port = host.substring(pc + 1)
                host = host.substring(0, pc)
            }
        }
        if (host.isEmpty()) return null
        val hostOut = StringBuilder()
        val decodedHost = LinkUrl.decodeUri(host)
        for (c in decodedHost) {
            if (c <= ' ' || c == '#' || c == '%' || c == '/' || c == ':' || c == '<' || c == '>' || c == '?' || c == '@' ||
                c == '[' || c == '\\' || c == ']' || c == '^' || c == '|' || c == '\u007f'
            ) {
                if (!(host.startsWith("[") && (c == '[' || c == ']' || c == ':'))) return null
            }
            hostOut.append(if (c in 'A'..'Z') c + 32 else c)
        }
        for (c in port) {
            if (!CharClasses.isDigit(c)) return null
        }
        var portValue = -1
        if (port.isNotEmpty()) {
            var v = 0L
            for (c in port) {
                v = v * 10 + (c - '0')
                if (v > 65535) return null
            }
            portValue = v.toInt()
        }
        val defaultPort = if (scheme == "http") 80 else 443
        val out = StringBuilder()
        out.append(scheme).append("://")
        if (userinfo.isNotEmpty()) {
            val pc = userinfo.indexOf(':')
            val user = if (pc < 0) userinfo else userinfo.substring(0, pc)
            val pass = if (pc < 0) "" else userinfo.substring(pc + 1)
            encode(user, USERINFO, out)
            if (pass.isNotEmpty()) {
                out.append(':')
                encode(pass, USERINFO, out)
            }
            if (user.isNotEmpty() || pass.isNotEmpty()) out.append('@')
        }
        encode(hostOut.toString(), HOST, out)
        if (portValue >= 0 && portValue != defaultPort) out.append(':').append(portValue)
        // Path, query and fragment.
        var rest = s.substring(authorityEnd)
        var fragment: String? = null
        val hash = rest.indexOf('#')
        if (hash >= 0) {
            fragment = rest.substring(hash + 1)
            rest = rest.substring(0, hash)
        }
        var query: String? = null
        val q = rest.indexOf('?')
        if (q >= 0) {
            query = rest.substring(q + 1)
            rest = rest.substring(0, q)
        }
        // Segments, with `.` and `..` resolved.
        val segments = ArrayList<String>()
        val raw = rest.replace('\\', '/')
        val parts = ArrayList<String>()
        var from = if (raw.startsWith("/")) 1 else 0
        if (raw.isEmpty()) from = 0
        while (true) {
            val slash = raw.indexOf('/', from)
            if (slash < 0) {
                parts.add(raw.substring(from))
                break
            }
            parts.add(raw.substring(from, slash))
            from = slash + 1
        }
        for (k in parts.indices) {
            val p = parts[k]
            val lower = p.asciiLower()
            val last = k == parts.size - 1
            if (lower == ".." || lower == ".%2e" || lower == "%2e." || lower == "%2e%2e") {
                if (segments.isNotEmpty()) segments.removeAt(segments.size - 1)
                if (last) segments.add("")
            } else if (lower == "." || lower == "%2e") {
                if (last) segments.add("")
            } else {
                segments.add(p)
            }
        }
        if (segments.isEmpty()) segments.add("")
        for (seg in segments) {
            out.append('/')
            encode(seg, PATH, out)
        }
        if (query != null) {
            out.append('?')
            encode(query, QUERY, out)
        }
        if (fragment != null) {
            out.append('#')
            encode(fragment, FRAGMENT, out)
        }
        return out.toString()
    }

    private const val FRAGMENT = 0
    private const val QUERY = 1
    private const val PATH = 2
    private const val USERINFO = 3
    private const val HOST = 4

    private const val HEX = "0123456789ABCDEF"

    private fun encodes(c: Char, set: Int): Boolean {
        if (c < ' ' || c > '~') return true
        val fragment = c == ' ' || c == '"' || c == '<' || c == '>' || c == '`'
        return when (set) {
            FRAGMENT -> fragment
            QUERY -> c == ' ' || c == '"' || c == '#' || c == '<' || c == '>' || c == '\''
            PATH -> fragment || c == '#' || c == '?' || c == '{' || c == '}' || c == '^' || c == '|'
            USERINFO -> fragment || c == '#' || c == '?' || c == '{' || c == '}' || c == '/' || c == ':' || c == ';' ||
                c == '=' || c == '@' || c == '[' || c == '\\' || c == ']' || c == '^' || c == '|'
            else -> c == ' '
        }
    }

    /** [s] percent-encoded with the [set], as UTF-8 (a lone surrogate as U+FFFD). */
    private fun encode(s: String, set: Int, out: StringBuilder) {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (!encodes(c, set)) {
                out.append(c)
                i++
                continue
            }
            var cp = c.code
            if (Character.isHighSurrogate(c) && i + 1 < s.length && Character.isLowSurrogate(s[i + 1])) {
                cp = 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
                i++
            } else if (Character.isSurrogate(c)) {
                cp = 0xFFFD
            }
            i++
            if (cp < 0x80) {
                byte(cp, out)
            } else if (cp < 0x800) {
                byte(0xC0 or (cp shr 6), out)
                byte(0x80 or (cp and 0x3F), out)
            } else if (cp < 0x10000) {
                byte(0xE0 or (cp shr 12), out)
                byte(0x80 or ((cp shr 6) and 0x3F), out)
                byte(0x80 or (cp and 0x3F), out)
            } else {
                byte(0xF0 or (cp shr 18), out)
                byte(0x80 or ((cp shr 12) and 0x3F), out)
                byte(0x80 or ((cp shr 6) and 0x3F), out)
                byte(0x80 or (cp and 0x3F), out)
            }
        }
    }

    private fun byte(b: Int, out: StringBuilder) {
        out.append('%').append(HEX[b shr 4]).append(HEX[b and 15])
    }
}

/** Mermaid's callback argument list (`setClickFun`): split at commas outside double quotes, trimmed, outer quotes removed. */
internal object CallbackArgs {
    fun split(args: String?, id: String): List<String> {
        val out = ArrayList<String>()
        if (args != null) {
            // A comma splits where an even number of quotes follows it.
            val quotesAfter = IntArray(args.length + 1)
            var k = args.length - 1
            while (k >= 0) {
                quotesAfter[k] = quotesAfter[k + 1] + (if (args[k] == '"') 1 else 0)
                k--
            }
            var start = 0
            for (i in args.indices) {
                if (args[i] == ',' && quotesAfter[i + 1] % 2 == 0) {
                    out.add(item(args.substring(start, i)))
                    start = i + 1
                }
            }
            out.add(item(args.substring(start)))
        }
        if (out.isEmpty()) out.add(id)
        return out
    }

    private fun item(raw: String): String {
        val t = MermaidLexing.jsTrim(raw)
        if (t.length >= 2 && t.startsWith("\"") && t.endsWith("\"")) return t.substring(1, t.length - 1)
        if (t == "\"") return ""
        return t
    }
}

/** ASCII letters lowercased, everything else as it is (CSS keywords and URL schemes are ASCII). */
internal fun String.asciiLower(): String {
    var i = 0
    while (i < length && this[i] !in 'A'..'Z') i++
    if (i >= length) return this
    val out = StringBuilder(length)
    for (c in this) out.append(asciiLower(c))
    return out.toString()
}

internal fun asciiLower(c: Char): Char = if (c in 'A'..'Z') c + 32 else c
