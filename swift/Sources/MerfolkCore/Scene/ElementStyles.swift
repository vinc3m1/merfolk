// Element styles (`classDef`, `class`, `:::`, `style`, `linkStyle`): what merfolk draws from Mermaid's
// style declarations, and the values it reads in them. Internal tier (`package` access, Kotlin's
// @MerfolkInternal). Port changes line by line to ElementStyles.kt.
//
// The declarations an element is drawn with are Mermaid 12.2.0's (`FlowDB.getData`): a node's are
// the `classDef`s `default`, `node` and its classes, in that order, then its `style` statements; an
// edge's are its classes', then `linkStyle default`, then its own `linkStyle`; a subgraph's are its
// classes', then its `style` statements. A later declaration of a property wins, as in CSS. Each is
// read as Pele reads them (`resolveStyle`): `property: value`, `!important` dropped, values that could
// escape a CSS declaration ignored. Text is handled as UTF-16 code units, as in Kotlin.

/// What merfolk draws from an element's style declarations. Nil means the theme's value.
package struct ResolvedStyle: Hashable, Sendable {
    /// The fill; alpha 0 for `none` (not drawn).
    package let fill: Rgba?
    /// The outline or line colour; alpha 0 for `none`.
    package let stroke: Rgba?
    package let strokeWidth: Double?
    /// Dash and gap lengths; empty for solid (`none` or `0`).
    package let strokeDash: [Double]?
    /// Label text colour (`color`).
    package let color: Rgba?
    /// Label weight (`font-weight`), 1 to 1000.
    package let fontWeight: Int?
    /// Label italic (`font-style`).
    package let italic: Bool?
    /// Label size in points (`font-size` in px), above 0 and at most 200.
    package let fontSize: Double?

    package init(
        fill: Rgba? = nil, stroke: Rgba? = nil, strokeWidth: Double? = nil, strokeDash: [Double]? = nil, color: Rgba? = nil,
        fontWeight: Int? = nil, italic: Bool? = nil, fontSize: Double? = nil
    ) {
        self.fill = fill
        self.stroke = stroke
        self.strokeWidth = strokeWidth
        self.strokeDash = strokeDash
        self.color = color
        self.fontWeight = fontWeight
        self.italic = italic
        self.fontSize = fontSize
    }

    package var isEmpty: Bool {
        fill == nil && stroke == nil && strokeWidth == nil && strokeDash == nil && color == nil && fontWeight == nil &&
            italic == nil && fontSize == nil
    }

    package static let none = ResolvedStyle()
}

/// A check on a render's `control` every `every` declarations read. A scene charges the declarations
/// its elements' styles read before it reads them (a unit each); a long list (a class named many
/// times, `classDef a,a,…`, one `linkStyle` on many edges, a class copied onto many elements) must
/// not then run long without a check. Without a control nothing stops.
///
/// With `chargeDistinct`, a scene that charges the declarations it reads by what finding a list in a
/// `StyleListCache` costs (a requirement diagram's, a fraction of a unit each) has the lists it then
/// resolves charged here: a unit per declaration unlike the one before it (`distinct()`).
final class StyleChecks {
    private let control: Control?
    private let chargeDistinct: Bool
    private var pending = 0

    init(_ control: Control?, chargeDistinct: Bool = false) {
        self.control = control
        self.chargeDistinct = chargeDistinct
    }

    /// Notes `n` more declarations read, and checks once `every` are; false once the control says stop.
    func read(_ n: Int) -> Bool {
        guard let c = control else { return true }
        if c.stopReason != nil { return false }
        pending += n
        if pending < Self.every { return true }
        pending = 0
        _ = c.charge(0)
        return c.stopReason == nil
    }

    /// Before a declaration unlike the one before it is read in a list being resolved (looked up in the
    /// list's own map or parsed, `ElementStyles.resolve`): with `chargeDistinct`, a unit, charged and
    /// checked; false once the control says stop.
    func distinct() -> Bool {
        if !chargeDistinct { return true }
        guard let c = control else { return true }
        return c.charge(1)
    }

    /// Declarations read between two checks: a tenth of a millisecond or so on the JVM.
    static let every = 4_096
}

/// Classes' resolved declarations, each class resolved once, however many elements use it: a
/// `classDef` of thousands of declarations on thousands of elements costs its declarations once.
/// Exact: ``ElementStyles/resolve(_:)`` of an element's declarations is the ``ElementStyles/merge(_:_:)``
/// of its parts' resolutions. `resolveClass` resolves a class's own.
final class ClassStyleCache {
    private let resolveClass: (String) -> ResolvedStyle
    private var resolved: [CodeUnitKey: ResolvedStyle] = [:] // lookup only, never iterated

    init(_ resolveClass: @escaping (String) -> ResolvedStyle) { self.resolveClass = resolveClass }

    func of(_ name: String) -> ResolvedStyle {
        let key = CodeUnitKey(name)
        if let known = resolved[key] { return known }
        let style = resolveClass(name)
        resolved[key] = style
        return style
    }
}

/// Elements' whole declaration lists, each distinct list resolved once (a requirement diagram copies a
/// class's declarations onto every element of it; one `linkStyle` names many edges). Lists are the
/// same when their code units are. `checks`, when given, sees each list read (its lookup reads it).
final class StyleListCache {
    /// A list by its strings' UTF-8 bytes (equal bytes, equal code units). Hashed by `String`'s own hash,
    /// which equal bytes give equally (it hashes the canonical form); compared in place, and at once
    /// when the two share storage, as the edges of one `linkStyle` and the elements of one class do.
    private struct Key: Hashable {
        let list: [String]

        func hash(into hasher: inout Hasher) {
            hasher.combine(list.count)
            for s in list { hasher.combine(s) }
        }

        static func == (a: Key, b: Key) -> Bool {
            if a.list.count != b.list.count { return false }
            // Both are alive here, so the same storage address is the same storage.
            let shared = a.list.withUnsafeBufferPointer { x in b.list.withUnsafeBufferPointer { y in x.baseAddress == y.baseAddress } }
            if shared { return true }
            for k in a.list.indices where !sameCodeUnits(a.list[k], b.list[k]) { return false }
            return true
        }
    }

    private let checks: StyleChecks?
    private var resolved: [Key: ResolvedStyle] = [:] // lookup only, never iterated

    init(_ checks: StyleChecks? = nil) { self.checks = checks }

    func resolve(_ declarations: [String]) -> ResolvedStyle {
        if declarations.isEmpty { return .none }
        if let checks, !checks.read(declarations.count) { return .none }
        let key = Key(list: declarations)
        if let known = resolved[key] { return known }
        let style = ElementStyles.resolve(declarations, checks)
        resolved[key] = style
        return style
    }
}

package enum ElementStyles {
    private static let noneColor = Rgba(0, 0, 0, 0)

    /// `under` with `over`'s values on top: what ``resolve(_:)`` gives for one list followed by another,
    /// from the two lists' resolutions, since each property is its last readable value.
    static func merge(_ under: ResolvedStyle, _ over: ResolvedStyle) -> ResolvedStyle {
        if over.isEmpty { return under }
        if under.isEmpty { return over }
        return ResolvedStyle(
            fill: over.fill ?? under.fill, stroke: over.stroke ?? under.stroke, strokeWidth: over.strokeWidth ?? under.strokeWidth,
            strokeDash: over.strokeDash ?? under.strokeDash, color: over.color ?? under.color, fontWeight: over.fontWeight ?? under.fontWeight,
            italic: over.italic ?? under.italic, fontSize: over.fontSize ?? under.fontSize
        )
    }

    /// The flowchart's classes, each resolved once (``ClassStyleCache``): its getCompiledStyles (its styles,
    /// then its text styles, trimmed), found by name and read where it is (`classDef a,a,…` makes it
    /// millions long); `checks`, when given, sees them read.
    static func classStyles(_ model: FlowchartModel, _ checks: StyleChecks? = nil) -> ClassStyleCache {
        // The first classDef of each name, as `compile` finds it.
        var byName: [[UInt16]: FlowClassDef] = [:] // lookup only, never iterated
        for def in model.classDefs where byName[Array(def.id.utf16)] == nil { byName[Array(def.id.utf16)] = def }
        return ClassStyleCache { name in
            guard let def = byName[Array(name.utf16)] else { return .none }
            return merge(resolve(def.styles, checks, trim: true), resolve(def.textStyles, checks, trim: true))
        }
    }

    /// What `node` is drawn with: `node`'s declarations resolved, its classes' from `classes`.
    static func nodeStyle(_ model: FlowchartModel, _ node: FlowNode, _ classes: ClassStyleCache) -> ResolvedStyle {
        var style = merge(classes.of(defaultClass), classes.of("node"))
        for c in node.classes { style = merge(style, classes.of(c)) }
        return merge(style, resolve(node.styles))
    }

    /// What `edge` is drawn with: `edge`'s declarations resolved, each distinct list once (`lists`: one
    /// `linkStyle` names many edges); `defaults` is `linkStyle default`'s.
    static func edgeStyle(_ edge: FlowEdge, _ classes: ClassStyleCache, _ defaults: ResolvedStyle, _ lists: StyleListCache) -> ResolvedStyle {
        var style = ResolvedStyle.none
        for c in edge.classes { style = merge(style, classes.of(c)) }
        return merge(merge(style, defaults), lists.resolve(edge.styles))
    }

    /// What `cluster` is drawn with: `cluster`'s declarations resolved.
    static func clusterStyle(_ cluster: FlowCluster, _ classes: ClassStyleCache) -> ResolvedStyle {
        var style = ResolvedStyle.none
        for c in cluster.classes { style = merge(style, classes.of(c)) }
        return merge(style, resolve(cluster.styles))
    }

    /// A node's declarations, in the order they apply.
    package static func node(_ model: FlowchartModel, _ node: FlowNode) -> [String] {
        var out: [String] = []
        compile(model, defaultClass, &out)
        compile(model, "node", &out)
        for c in node.classes { compile(model, c, &out) }
        out.append(contentsOf: node.styles)
        return out
    }

    /// An edge's declarations, in the order they apply.
    package static func edge(_ model: FlowchartModel, _ edge: FlowEdge) -> [String] {
        var out: [String] = []
        for c in edge.classes { compile(model, c, &out) }
        out.append(contentsOf: model.defaultEdgeStyles)
        out.append(contentsOf: edge.styles)
        return out
    }

    /// A subgraph's declarations, in the order they apply.
    package static func cluster(_ model: FlowchartModel, _ cluster: FlowCluster) -> [String] {
        var out: [String] = []
        for c in cluster.classes { compile(model, c, &out) }
        out.append(contentsOf: cluster.styles)
        return out
    }

    /// The class name every node takes.
    package static let defaultClass = "default"

    /// Mermaid's getCompiledStyles for one class: its styles, then its text styles, trimmed.
    private static func compile(_ model: FlowchartModel, _ name: String, _ out: inout [String]) {
        for def in model.classDefs where def.id.utf16.elementsEqual(name.utf16) {
            for s in def.styles { out.append(MermaidLexing.jsTrim(s)) }
            for s in def.textStyles { out.append(MermaidLexing.jsTrim(s)) }
            return
        }
    }

    /// What `declarations` draw: each property's last readable value.
    package static func resolve(_ declarations: [String]) -> ResolvedStyle { resolve(declarations, nil) }

    /// `resolve`, with `checks` seeing each declaration read (once they say stop, nothing: the render has
    /// stopped), and each declaration trimmed first when `trim` is.
    static func resolve(_ declarations: [String], _ checks: StyleChecks?, trim: Bool = false) -> ResolvedStyle {
        if declarations.isEmpty { return .none }
        var fill: Rgba?
        var stroke: Rgba?
        var strokeWidth: Double?
        var dash: [Double]?
        var color: Rgba?
        var weight: Int?
        var italic: Bool?
        var size: Double?
        // A declaration reads the same wherever it is, and a long list repeats them (a class named
        // many times, `classDef a,a,…`): there, each distinct one is read once.
        var read: [CodeUnitKey: ResolvedStyle]? = declarations.count > reread ? [:] : nil // lookup only, never iterated
        var last: String?
        var lastOne = ResolvedStyle.none
        for raw in declarations {
            if let checks, !checks.read(1) { return .none }
            // The same declaration again (a repeated class's list repeats them all): read already.
            let one: ResolvedStyle
            if let last, sameCodeUnits(raw, last) {
                one = lastOne
            } else {
                if let checks, !checks.distinct() { return .none }
                let d = trim ? MermaidLexing.jsTrim(raw) : raw
                if read == nil {
                    one = declaration(d)
                } else {
                    let key = CodeUnitKey(d)
                    if let known = read?[key] {
                        one = known
                    } else {
                        one = declaration(d)
                        read?[key] = one
                    }
                }
            }
            last = raw
            lastOne = one
            if one.isEmpty { continue }
            if let p = one.fill { fill = p }
            if let p = one.stroke { stroke = p }
            if let w = one.strokeWidth { strokeWidth = w }
            if let a = one.strokeDash { dash = a }
            if let c = one.color { color = c }
            if let w = one.fontWeight { weight = w }
            if let s = one.italic { italic = s }
            if let s = one.fontSize { size = s }
        }
        if fill == nil && stroke == nil && strokeWidth == nil && dash == nil && color == nil && weight == nil && italic == nil && size == nil {
            return .none
        }
        return ResolvedStyle(
            fill: fill, stroke: stroke, strokeWidth: strokeWidth, strokeDash: dash, color: color, fontWeight: weight, italic: italic,
            fontSize: size
        )
    }

    /// Lists longer than this read each distinct declaration once (`resolve`).
    private static let reread = 16

    /// The one property `declaration` sets, or none: a declaration merfolk cannot read sets nothing.
    private static func declaration(_ declaration: String) -> ResolvedStyle {
        let d = Array(declaration.utf16)
        let at = MermaidSource.indexOf(d, ch(":"), 0)
        if at <= 0 { return .none }
        let property = utf16String(asciiLower(MermaidLexing.jsTrim(Array(d[0..<at]))))
        guard let value = cleanValue(Array(d[(at + 1)...])) else { return .none }
        var one: ResolvedStyle?
        switch property {
        case "fill": if let p = paint(value) { one = ResolvedStyle(fill: p) }
        case "stroke": if let p = paint(value) { one = ResolvedStyle(stroke: p) }
        case "stroke-width": if let w = length(value) { one = ResolvedStyle(strokeWidth: w) }
        case "stroke-dasharray": if let a = dashArray(value) { one = ResolvedStyle(strokeDash: a) }
        case "color": if let c = self.color(value) { one = ResolvedStyle(color: c) }
        case "font-weight": if let w = fontWeight(value) { one = ResolvedStyle(fontWeight: w) }
        case "font-style": if let s = fontStyle(value) { one = ResolvedStyle(italic: s) }
        case "font-size": if let s = fontSize(value) { one = ResolvedStyle(fontSize: s) }
        default: break
        }
        return one ?? .none
    }

    /// Why merfolk cannot draw the declaration `declaration` (one it reads, with a value it cannot), or
    /// nil. For the `MF4002` warning; declarations of other properties are ignored without one.
    static func problem(_ declaration: String) -> String? {
        let d = Array(declaration.utf16)
        let at = MermaidSource.indexOf(d, ch(":"), 0)
        if at <= 0 { return nil }
        let property = utf16String(asciiLower(MermaidLexing.jsTrim(Array(d[0..<at]))))
        let raw = MermaidLexing.jsTrim(Array(d[(at + 1)...]))
        let what: String
        switch property {
        case "fill", "stroke", "color": what = "a colour"
        case "stroke-width": what = "a width in px"
        case "stroke-dasharray": what = "a list of dash lengths"
        case "font-weight": what = "a font weight"
        case "font-style": what = "a font style"
        case "font-size": what = "a size in px up to 200"
        default: return nil
        }
        var ok = false
        if let value = cleanValue(Array(d[(at + 1)...])) {
            switch property {
            case "fill", "stroke": ok = paint(value) != nil
            case "color": ok = color(value) != nil
            case "stroke-width": ok = length(value) != nil
            case "stroke-dasharray": ok = dashArray(value) != nil
            case "font-weight": ok = fontWeight(value) != nil
            case "font-style": ok = fontStyle(value) != nil
            default: ok = fontSize(value) != nil
            }
        }
        if ok { return nil }
        return "The \(property) value '\(quote(raw))' is not \(what); it is ignored"
    }

    /// `s` cut at 24 UTF-16 units (not inside a surrogate pair), with `…` when cut, for messages.
    private static func quote(_ s: [UInt16]) -> String {
        if s.count <= 24 { return utf16String(s) }
        var end = 24
        if UTF16.isLeadSurrogate(s[end - 1]) && UTF16.isTrailSurrogate(s[end]) { end -= 1 }
        return utf16String(s[0..<end]) + "…"
    }

    /// The value without `!important`, trimmed; nil when empty or when it could escape a CSS declaration (Pele's RE_UNSAFE).
    private static func cleanValue(_ raw: [UInt16]) -> [UInt16]? {
        var v = raw
        while true {
            let i = indexOfIgnoreCase(v, "!important")
            if i < 0 { break }
            v = Array(v[0..<i]) + Array(v[(i + 10)...])
        }
        v = MermaidLexing.jsTrim(v)
        if v.isEmpty { return nil }
        let lower = asciiLower(v)
        for unsafe in ["url(", "url (", "expression(", "javascript:", "@import", "image-set", "/*"] where MermaidSource.indexOf(lower, unsafe, 0) >= 0 {
            return nil
        }
        for c in v where c == ch("<") || c == ch(">") || c == ch("{") || c == ch("}") || c == ch(";") || c == ch("\\") {
            return nil
        }
        return v
    }

    private static func indexOfIgnoreCase(_ s: [UInt16], _ needle: String) -> Int {
        let n = Array(needle.utf16)
        var i = 0
        while i + n.count <= s.count {
            var k = 0
            while k < n.count && asciiLower(s[i + k]) == n[k] { k += 1 }
            if k == n.count { return i }
            i += 1
        }
        return -1
    }

    private static func isText(_ s: [UInt16], _ text: String) -> Bool { s.elementsEqual(text.utf16) }

    /// A fill or stroke: a CSS colour, or `none`.
    private static func paint(_ value: [UInt16]) -> Rgba? {
        if isText(asciiLower(value), "none") { return noneColor }
        return color(value)
    }

    /// A CSS colour, read as the browser reads it (ThemeColor's CSS reading).
    private static func color(_ value: [UInt16]) -> Rgba? { ThemeColor.parseOverride(utf16String(value))?.toRgba() }

    /// Without a trailing `px`, any case.
    private static func withoutPx(_ value: [UInt16]) -> [UInt16] {
        let lower = asciiLower(value)
        if lower.count >= 2 && lower[lower.count - 2] == ch("p") && lower[lower.count - 1] == ch("x") { return Array(value[0..<(value.count - 2)]) }
        return value
    }

    /// A length: a number, optionally with `px`.
    private static func length(_ value: [UInt16]) -> Double? {
        let t = withoutPx(value)
        if !isDecimal(t) { return nil }
        guard let d = Double(utf16String(t)) else { return nil }
        if d < 0.0 || d > maxStroke { return nil }
        return d
    }

    /// Dash and gap lengths, separated by spaces or commas; an odd list repeats (as SVG does); `none` or all zeros is solid.
    private static func dashArray(_ value: [UInt16]) -> [Double]? {
        if isText(asciiLower(value), "none") { return [] }
        var parts: [Double] = []
        var i = 0
        func separator(_ c: UInt16) -> Bool { c == ch(" ") || c == ch(",") || c == ch("\t") }
        while i < value.count {
            while i < value.count && separator(value[i]) { i += 1 }
            if i >= value.count { break }
            var e = i
            while e < value.count && !separator(value[e]) { e += 1 }
            guard let d = length(Array(value[i..<e])) else { return nil }
            parts.append(d)
            i = e
        }
        if parts.isEmpty { return nil }
        var sum = 0.0
        for p in parts { sum += p }
        if sum <= 0.0 { return [] }
        if parts.count % 2 == 1 {
            let n = parts.count
            for k in 0..<n { parts.append(parts[k]) }
        }
        return parts
    }

    private static func fontWeight(_ value: [UInt16]) -> Int? {
        switch utf16String(asciiLower(value)) {
        case "bold", "bolder": return 700
        case "normal", "lighter": return 400
        default: break
        }
        if !isDecimal(value) { return nil }
        guard let d = Double(utf16String(value)) else { return nil }
        if d < 1.0 || d > 1000.0 { return nil }
        // parity: d is from 1 to 1000, checked above.
        return Int(d)
    }

    private static func fontStyle(_ value: [UInt16]) -> Bool? {
        switch utf16String(asciiLower(value)) {
        case "italic", "oblique": return true
        case "normal": return false
        default: return nil
        }
    }

    /// A size in px (or a bare number), above 0 and at most 200 (Pele's range).
    private static func fontSize(_ value: [UInt16]) -> Double? {
        let t = withoutPx(value)
        if !isDecimal(t) { return nil }
        guard let d = Double(utf16String(t)) else { return nil }
        if d <= 0.0 || d > 200.0 { return nil }
        return d
    }

    /// Digits with at most one `.`: what Pele's `^[\d.]+(px)?$` takes, but a number.
    private static func isDecimal(_ s: [UInt16]) -> Bool {
        if s.isEmpty { return false }
        var dots = 0
        var digits = 0
        for c in s {
            if c == ch(".") {
                dots += 1
            } else if CharClasses.isDigit(c) {
                digits += 1
            } else {
                return false
            }
        }
        return dots <= 1 && digits > 0
    }

    /// The widest stroke merfolk draws from a style.
    private static let maxStroke = 1000.0
}

/// ASCII letters lowercased, everything else as it is (CSS keywords and URL schemes are ASCII).
func asciiLower(_ s: [UInt16]) -> [UInt16] { s.map { asciiLower($0) } }

func asciiLower(_ c: UInt16) -> UInt16 { c >= ch("A") && c <= ch("Z") ? c + 32 : c }

/// Mermaid's `formatUrl` under its default `securityLevel: 'strict'`: `@braintree/sanitize-url` 7.1.2,
/// which turns `javascript:`, `data:` and `vbscript:` links into `about:blank` and normalises `http:`
/// and `https:` ones as the WHATWG URL parser does (lowercase host, default port dropped, `/` for an
/// empty path, spaces and the like percent-encoded). Hosts get the result as data; merfolk never opens it.
enum LinkUrl {
    static let blank = "about:blank"

    /// Mermaid's formatUrl: the trimmed link, sanitized; nil when it is empty.
    static func format(_ link: [UInt16]) -> String? {
        let url = MermaidLexing.jsTrim(link)
        if url.isEmpty { return nil }
        return sanitize(url)
    }

    /// sanitize-url on `url` as Mermaid hands it over: after encodeEntities, which runs before every
    /// diagram's parser, so each `#name;` is a placeholder sanitize-url leaves alone (`&#106;avascript:`
    /// is no script link there, and `&#35;` no `#`). The placeholders left in the result are turned
    /// back, as the oracle's projection does; an `http:` link has them percent-encoded, as Mermaid does.
    static func sanitize(_ url: [UInt16]) -> String {
        let encoded = ClassEntityText(url).text
        // Each placeholder is longer than the `#name;` it stands for.
        return encoded.count == url.count ? sanitizeEncoded(url) : ClassEntityText.decode(sanitizeEncoded(encoded))
    }

    private static func sanitizeEncoded(_ url: [UInt16]) -> String {
        if url.isEmpty { return blank }
        var decoded = decodeUri(MermaidLexing.jsTrim(url))
        var guardCount = 0
        while true {
            decoded = MermaidLexing.jsTrim(removeWhitespaceEscapes(removeControl(removeCtrlEntities(decodeHtmlCharacters(decoded)))))
            decoded = decodeUri(decoded)
            guardCount += 1
            if guardCount > 32 || !needsDecoding(decoded) { break }
        }
        if decoded.isEmpty { return blank }
        if decoded[0] == ch(".") || decoded[0] == ch("/") { return utf16String(decoded) }
        let trimmed = trimStart(decoded)
        guard let scheme = schemeOf(trimmed) else { return utf16String(decoded) }
        let lower = MermaidLexing.jsTrim(asciiLower(scheme))
        if isInvalidProtocol(lower) { return blank }
        let back = trimmed.map { $0 == ch("\\") ? ch("/") : $0 }
        if lower.elementsEqual("mailto:".utf16) || MermaidSource.indexOf(lower, "://", 0) >= 0 { return utf16String(back) }
        if lower.elementsEqual("http:".utf16) || lower.elementsEqual("https:".utf16) { return WhatwgUrl.serialize(back) ?? blank }
        return utf16String(back)
    }

    /// `/^.+(:|&colon;)/m`'s first match: the first line up to its last `:` (or `&colon;`), or nil.
    private static func schemeOf(_ s: [UInt16]) -> [UInt16]? {
        var lineEnd = 0
        while lineEnd < s.count && s[lineEnd] != ch("\n") && s[lineEnd] != ch("\r") && s[lineEnd] != 0x2028 && s[lineEnd] != 0x2029 { lineEnd += 1 }
        var best = -1
        var i = 1
        while i < lineEnd {
            if s[i] == ch(":") { best = i + 1 }
            if i + 7 <= lineEnd && MermaidSource.startsWith(s, "&colon;", i) { best = max(best, i + 7) }
            i += 1
        }
        return best < 0 ? nil : Array(s[0..<best])
    }

    /// `/^([^\w]*)(javascript|data|vbscript)/im`.
    private static func isInvalidProtocol(_ scheme: [UInt16]) -> Bool {
        var lineStart = 0
        while lineStart <= scheme.count {
            var i = lineStart
            while i < scheme.count && !CharClasses.isWord(scheme[i]) && scheme[i] != ch("\n") && scheme[i] != ch("\r") { i += 1 }
            if MermaidSource.startsWith(scheme, "javascript", i) || MermaidSource.startsWith(scheme, "data", i) ||
                MermaidSource.startsWith(scheme, "vbscript", i) {
                return true
            }
            let nl = MermaidSource.indexOf(scheme, ch("\n"), lineStart)
            if nl < 0 { break }
            lineStart = nl + 1
        }
        return false
    }

    private static func trimStart(_ s: [UInt16]) -> [UInt16] {
        var i = 0
        while i < s.count && CharClasses.isJsSpace(s[i]) { i += 1 }
        return Array(s[i...])
    }

    private static func isControl(_ c: UInt16) -> Bool {
        c <= 0x1F || (c >= 0x7F && c <= 0x9F) || (c >= 0x2000 && c <= 0x200D) || c == 0xFEFF
    }

    private static func removeControl(_ s: [UInt16]) -> [UInt16] { s.filter { !isControl($0) } }

    /// `&#(\w+)(^\w|;)?` becomes `String.fromCharCode(\1)` (a non-number gives U+0000, removed later).
    private static func decodeHtmlCharacters(_ input: [UInt16]) -> [UInt16] {
        let s = removeControl(input)
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            if s[i] == ch("&") && i + 2 < s.count && s[i + 1] == ch("#") && CharClasses.isWord(s[i + 2]) {
                var e = i + 2
                while e < s.count && CharClasses.isWord(s[e]) { e += 1 }
                out.append(fromCharCode(Array(s[(i + 2)..<e])))
                if e < s.count && s[e] == ch(";") { e += 1 }
                i = e
                continue
            }
            out.append(s[i])
            i += 1
        }
        return out
    }

    /// JavaScript's String.fromCharCode(Number(text)): ToUint16 of the number, U+0000 for NaN.
    private static func fromCharCode(_ text: [UInt16]) -> UInt16 {
        var v = 0
        for c in text {
            if !CharClasses.isDigit(c) { return 0 }
            v = (v * 10 + Int(c - ch("0"))) % 65536
        }
        return UInt16(v)
    }

    /// `&(newline|tab);`, any case.
    private static func removeCtrlEntities(_ s: [UInt16]) -> [UInt16] {
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            if s[i] == ch("&") {
                let rest = asciiLower(Array(s[(i + 1)..<min(s.count, i + 9)]))
                if MermaidSource.startsWith(rest, "newline;", 0) {
                    i += 9
                    continue
                }
                if MermaidSource.startsWith(rest, "tab;", 0) {
                    i += 5
                    continue
                }
            }
            out.append(s[i])
            i += 1
        }
        return out
    }

    /// `(\\|%5[cC])((%(6[eE]|72|74))|[nrt])`.
    private static func removeWhitespaceEscapes(_ s: [UInt16]) -> [UInt16] {
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            let lead = s[i] == ch("\\") ? 1 : (i + 2 < s.count && s[i] == ch("%") && s[i + 1] == ch("5") && (s[i + 2] == ch("c") || s[i + 2] == ch("C")) ? 3 : 0)
            if lead > 0 {
                let j = i + lead
                if j < s.count && (s[j] == ch("n") || s[j] == ch("r") || s[j] == ch("t")) {
                    i = j + 1
                    continue
                }
                if j + 2 < s.count && s[j] == ch("%") {
                    let a = s[j + 1]
                    let b = s[j + 2]
                    if (a == ch("6") && (b == ch("e") || b == ch("E"))) || (a == ch("7") && (b == ch("2") || b == ch("4"))) {
                        i = j + 3
                        continue
                    }
                }
            }
            out.append(s[i])
            i += 1
        }
        return out
    }

    private static func needsDecoding(_ s: [UInt16]) -> Bool {
        for c in s where isControl(c) {
            return true
        }
        if s != decodeHtmlCharacters(s) { return true }
        if s != removeCtrlEntities(s) { return true }
        return s != removeWhitespaceEscapes(s)
    }

    /// decodeURIComponent, or the text as it is when that throws (a `%` that is not an escape).
    static func decodeUri(_ s: [UInt16]) -> [UInt16] {
        if !s.contains(ch("%")) { return s }
        var bytes: [Int] = []
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            let c = s[i]
            if c != ch("%") {
                out.append(c)
                i += 1
                continue
            }
            // A run of escapes: decode it as UTF-8, or fail.
            bytes.removeAll()
            while i < s.count && s[i] == ch("%") {
                if i + 2 >= s.count { return s }
                let h = JsonConfigReader.hexValue(s[i + 1])
                let l = JsonConfigReader.hexValue(s[i + 2])
                if h < 0 || l < 0 { return s }
                bytes.append(h * 16 + l)
                i += 3
            }
            if !appendUtf8(bytes, &out) { return s }
        }
        return out
    }

    /// Strict UTF-8, as decodeURIComponent reads it; false on any bad sequence.
    private static func appendUtf8(_ bytes: [Int], _ out: inout [UInt16]) -> Bool {
        var k = 0
        while k < bytes.count {
            let b = bytes[k]
            let n: Int
            var cp: Int
            let minimum: Int
            if b < 0x80 {
                out.append(UInt16(b))
                k += 1
                continue
            } else if b & 0xE0 == 0xC0 {
                n = 1
                cp = b & 0x1F
                minimum = 0x80
            } else if b & 0xF0 == 0xE0 {
                n = 2
                cp = b & 0x0F
                minimum = 0x800
            } else if b & 0xF8 == 0xF0 {
                n = 3
                cp = b & 0x07
                minimum = 0x10000
            } else {
                return false
            }
            if k + n >= bytes.count { return false }
            for j in 1...n {
                let c = bytes[k + j]
                if c & 0xC0 != 0x80 { return false }
                cp = (cp << 6) | (c & 0x3F)
            }
            if cp < minimum || cp > 0x10FFFF || (cp >= 0xD800 && cp <= 0xDFFF) { return false }
            if cp >= 0x10000 {
                let u = cp - 0x10000
                out.append(UInt16(0xD800 + (u >> 10)))
                out.append(UInt16(0xDC00 + (u & 0x3FF)))
            } else {
                out.append(UInt16(cp))
            }
            k += n + 1
        }
        return true
    }
}

/// The part of the WHATWG URL standard sanitize-url relies on for `http:` and `https:` links: parse and
/// serialise (`new URL(url).toString()`). Returns nil where `URL.canParse` is false. Hosts are lowercased
/// ASCII; a host with other characters (which would need IDNA) is kept as written, percent-encoded.
enum WhatwgUrl {
    static func serialize(_ input: [UInt16]) -> String? {
        // Leading and trailing C0 controls and spaces go; tabs and newlines anywhere go.
        var start = 0
        var end = input.count
        while start < end && input[start] <= ch(" ") { start += 1 }
        while end > start && input[end - 1] <= ch(" ") { end -= 1 }
        var s: [UInt16] = []
        for i in start..<end {
            let c = input[i]
            if c != ch("\t") && c != ch("\n") && c != ch("\r") { s.append(c) }
        }
        let colon = MermaidSource.indexOf(s, ch(":"), 0)
        if colon <= 0 { return nil }
        let scheme = asciiLower(Array(s[0..<colon]))
        let isHttp = scheme.elementsEqual("http".utf16)
        if !isHttp && !scheme.elementsEqual("https".utf16) { return nil }
        var i = colon + 1
        // Special schemes: any number of slashes (backslashes are already slashes).
        while i < s.count && (s[i] == ch("/") || s[i] == ch("\\")) { i += 1 }
        var authorityEnd = i
        while authorityEnd < s.count && s[authorityEnd] != ch("/") && s[authorityEnd] != ch("\\") && s[authorityEnd] != ch("?") &&
            s[authorityEnd] != ch("#") { authorityEnd += 1 }
        var authority = Array(s[i..<authorityEnd])
        var userinfo: [UInt16] = []
        if let at = authority.lastIndex(of: ch("@")) {
            userinfo = Array(authority[0..<at])
            authority = Array(authority[(at + 1)...])
        }
        var host = authority
        var port: [UInt16] = []
        let bracketed = host.first == ch("[")
        if !bracketed, let pc = host.lastIndex(of: ch(":")) {
            port = Array(host[(pc + 1)...])
            host = Array(host[0..<pc])
        }
        if host.isEmpty { return nil }
        var hostOut: [UInt16] = []
        for c in LinkUrl.decodeUri(host) {
            if c <= ch(" ") || c == ch("#") || c == ch("%") || c == ch("/") || c == ch(":") || c == ch("<") || c == ch(">") ||
                c == ch("?") || c == ch("@") || c == ch("[") || c == ch("\\") || c == ch("]") || c == ch("^") || c == ch("|") || c == 0x7F {
                if !(bracketed && (c == ch("[") || c == ch("]") || c == ch(":"))) { return nil }
            }
            hostOut.append(asciiLower(c))
        }
        for c in port where !CharClasses.isDigit(c) {
            return nil
        }
        var portValue = -1
        if !port.isEmpty {
            var v = 0
            for c in port {
                v = v * 10 + Int(c - ch("0"))
                if v > 65535 { return nil }
            }
            portValue = v
        }
        let defaultPort = isHttp ? 80 : 443
        var out: [UInt16] = scheme + Array("://".utf16)
        if !userinfo.isEmpty {
            let pc = userinfo.firstIndex(of: ch(":"))
            let user = pc.map { Array(userinfo[0..<$0]) } ?? userinfo
            let pass = pc.map { Array(userinfo[($0 + 1)...]) } ?? []
            encode(user, userinfoSet, &out)
            if !pass.isEmpty {
                out.append(ch(":"))
                encode(pass, userinfoSet, &out)
            }
            if !user.isEmpty || !pass.isEmpty { out.append(ch("@")) }
        }
        encode(hostOut, hostSet, &out)
        if portValue >= 0 && portValue != defaultPort { out.append(contentsOf: Array(":\(portValue)".utf16)) }
        // Path, query and fragment.
        var rest = Array(s[authorityEnd...])
        var fragment: [UInt16]?
        if let hash = rest.firstIndex(of: ch("#")) {
            fragment = Array(rest[(hash + 1)...])
            rest = Array(rest[0..<hash])
        }
        var query: [UInt16]?
        if let q = rest.firstIndex(of: ch("?")) {
            query = Array(rest[(q + 1)...])
            rest = Array(rest[0..<q])
        }
        // Segments, with `.` and `..` resolved.
        var segments: [[UInt16]] = []
        let raw = rest.map { $0 == ch("\\") ? ch("/") : $0 }
        var parts: [[UInt16]] = []
        var from = raw.first == ch("/") ? 1 : 0
        if raw.isEmpty { from = 0 }
        while true {
            let slash = MermaidSource.indexOf(raw, ch("/"), from)
            if slash < 0 {
                parts.append(Array(raw[min(from, raw.count)...]))
                break
            }
            parts.append(Array(raw[from..<slash]))
            from = slash + 1
        }
        for k in 0..<parts.count {
            let p = parts[k]
            let lower = utf16String(asciiLower(p))
            let last = k == parts.count - 1
            if lower == ".." || lower == ".%2e" || lower == "%2e." || lower == "%2e%2e" {
                if !segments.isEmpty { segments.removeLast() }
                if last { segments.append([]) }
            } else if lower == "." || lower == "%2e" {
                if last { segments.append([]) }
            } else {
                segments.append(p)
            }
        }
        if segments.isEmpty { segments.append([]) }
        for seg in segments {
            out.append(ch("/"))
            encode(seg, pathSet, &out)
        }
        if let query {
            out.append(ch("?"))
            encode(query, querySet, &out)
        }
        if let fragment {
            out.append(ch("#"))
            encode(fragment, fragmentSet, &out)
        }
        return utf16String(out)
    }

    private static let fragmentSet = 0
    private static let querySet = 1
    private static let pathSet = 2
    private static let userinfoSet = 3
    private static let hostSet = 4

    private static let hex = Array("0123456789ABCDEF".utf16)

    private static func encodes(_ c: UInt16, _ set: Int) -> Bool {
        if c < ch(" ") || c > ch("~") { return true }
        let fragment = c == ch(" ") || c == ch("\"") || c == ch("<") || c == ch(">") || c == ch("`")
        switch set {
        case fragmentSet: return fragment
        case querySet: return c == ch(" ") || c == ch("\"") || c == ch("#") || c == ch("<") || c == ch(">") || c == ch("'")
        case pathSet: return fragment || c == ch("#") || c == ch("?") || c == ch("{") || c == ch("}") || c == ch("^") || c == ch("|")
        case userinfoSet:
            return fragment || c == ch("#") || c == ch("?") || c == ch("{") || c == ch("}") || c == ch("/") || c == ch(":") || c == ch(";") ||
                c == ch("=") || c == ch("@") || c == ch("[") || c == ch("\\") || c == ch("]") || c == ch("^") || c == ch("|")
        default: return c == ch(" ")
        }
    }

    /// `s` percent-encoded with the `set`, as UTF-8 (a lone surrogate as U+FFFD).
    private static func encode(_ s: [UInt16], _ set: Int, _ out: inout [UInt16]) {
        var i = 0
        while i < s.count {
            let c = s[i]
            if !encodes(c, set) {
                out.append(c)
                i += 1
                continue
            }
            var cp = Int(c)
            if UTF16.isLeadSurrogate(c) && i + 1 < s.count && UTF16.isTrailSurrogate(s[i + 1]) {
                cp = 0x10000 + ((Int(c) - 0xD800) << 10) + (Int(s[i + 1]) - 0xDC00)
                i += 1
            } else if UTF16.isLeadSurrogate(c) || UTF16.isTrailSurrogate(c) {
                cp = 0xFFFD
            }
            i += 1
            if cp < 0x80 {
                byte(cp, &out)
            } else if cp < 0x800 {
                byte(0xC0 | (cp >> 6), &out)
                byte(0x80 | (cp & 0x3F), &out)
            } else if cp < 0x10000 {
                byte(0xE0 | (cp >> 12), &out)
                byte(0x80 | ((cp >> 6) & 0x3F), &out)
                byte(0x80 | (cp & 0x3F), &out)
            } else {
                byte(0xF0 | (cp >> 18), &out)
                byte(0x80 | ((cp >> 12) & 0x3F), &out)
                byte(0x80 | ((cp >> 6) & 0x3F), &out)
                byte(0x80 | (cp & 0x3F), &out)
            }
        }
    }

    private static func byte(_ b: Int, _ out: inout [UInt16]) {
        out.append(ch("%"))
        out.append(hex[(b >> 4) & 15])
        out.append(hex[b & 15])
    }
}

/// Mermaid's callback argument list (`setClickFun`): split at commas outside double quotes, trimmed, outer quotes removed.
enum CallbackArgs {
    static func split(_ args: [UInt16]?, _ id: String) -> [String] {
        var out: [String] = []
        if let args {
            // A comma splits where an even number of quotes follows it.
            var quotesAfter = [Int](repeating: 0, count: args.count + 1)
            var k = args.count - 1
            while k >= 0 {
                quotesAfter[k] = quotesAfter[k + 1] + (args[k] == ch("\"") ? 1 : 0)
                k -= 1
            }
            var start = 0
            for i in 0..<args.count where args[i] == ch(",") && quotesAfter[i + 1] % 2 == 0 {
                out.append(item(Array(args[start..<i])))
                start = i + 1
            }
            out.append(item(Array(args[start...])))
        }
        if out.isEmpty { out.append(id) }
        return out
    }

    private static func item(_ raw: [UInt16]) -> String {
        let t = MermaidLexing.jsTrim(raw)
        if t.count >= 2 && t.first == ch("\"") && t.last == ch("\"") { return utf16String(t[1..<(t.count - 1)]) }
        if t.count == 1 && t[0] == ch("\"") { return "" }
        return utf16String(t)
    }
}
