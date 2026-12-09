@_spi(Preview) @testable import MerfolkCore

// A model of what Mermaid 12.2.0's sanitizeText (DOMPurify 3.5.1 under jsdom 25, strict security
// level) does to a label: the equivalence the `mermaidDb` comparison applies to merfolk's side before
// it calls a string different (conformance/README.md, "The Mermaid oracle"). merfolk draws labels as
// text and does not port DOMPurify; this is test code only. Port changes line by line to
// kotlin/merfolk-core/src/test/.../conformance/DomPurify.kt, which documents the model.

/// DOMPurify as Mermaid runs it on a label, for the strings this model reaches (DomPurify.kt lists the
/// rules). `sanitize` gives the string DOMPurify writes back, or nil when the label holds HTML outside
/// the model. Works on UTF-16 code units, as JavaScript does.
enum DomPurify {
    /// What DOMPurify writes back for `s`, or nil when `s` holds HTML outside the model.
    static func sanitize(_ s: String) -> String? { sanitize(s, false) }

    /// As `sanitize(_:)`; with `sawTag` true, DOMPurify's shortcut for a string without a `<` is not
    /// taken (the label merfolk compares had a `<br>` that merfolk turned into a line break).
    static func sanitize(_ s: String, _ sawTag: Bool) -> String? {
        let u = Array(s.utf16)
        if !sawTag && !u.contains(ch("<")) { return s }
        var parser = Parser(u)
        guard let out = parser.run() else { return nil }
        return String(decoding: out, as: UTF16.self)
    }

    /// Elements kept, with their attributes (DOMPurify's allowlist, ordinary tree construction).
    private static let kept: Set<String> = [
        "a", "abbr", "b", "bdi", "bdo", "big", "br", "cite", "code", "data", "del", "dfn", "div", "em", "font", "hr", "i",
        "img", "ins", "kbd", "mark", "q", "s", "samp", "small", "span", "strike", "strong", "sub", "sup", "time", "tt",
        "u", "var", "wbr",
    ]

    /// The kept elements with no end tag.
    private static let void: Set<String> = ["br", "hr", "img", "wbr"]

    /// DOMPurify's default HTML attributes, less `id` and `name` (its DOM-clobbering check) and `target`.
    private static let htmlAttrs: Set<String> = [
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
    ]

    /// DOMPurify's attributes whose value is never checked as a URI.
    private static let uriSafe: Set<String> = [
        "alt", "class", "for", "id", "label", "name", "pattern", "placeholder", "role", "summary", "title", "value",
        "style", "xmlns",
    ]

    /// `ATTR_VALUE_BREAKOUT`: `/((--!?|])>)|<\/(style|script|title|xmp|textarea|noscript|iframe|noembed|noframes)/i`.
    static func breakout(_ v: String) -> Bool {
        let u = Array(v.utf16)
        if contains(u, "-->") || contains(u, "--!>") || contains(u, "]>") { return true }
        let lower = asciiLower(u)
        for t in breakoutTags where contains(lower, "</" + t) { return true }
        return false
    }

    private static let breakoutTags = ["style", "script", "title", "xmp", "textarea", "noscript", "iframe", "noembed", "noframes"]

    /// `IS_ALLOWED_URI` on the value without its white space and controls:
    /// `^(?:(?:(?:f|ht)tps?|mailto|tel|callto|sms|cid|xmpp|matrix):|[^a-z]|[a-z+.\-]+(?:[^a-z+.\-:]|$))`,
    /// ignoring case.
    static func allowedUri(_ value: String) -> Bool {
        var v: [UInt16] = []
        for c in value.utf16 {
            if c <= 0x20 || c == 0xA0 || c == 0x1680 || c == 0x180E || (c >= 0x2000 && c <= 0x2029) || c == 0x205F || c == 0x3000 { continue }
            v.append(c)
        }
        let s = asciiLower(v)
        for scheme in schemes where startsWith(s, scheme + ":", 0) { return true }
        if s.isEmpty { return false }
        if !(s[0] >= ch("a") && s[0] <= ch("z")) { return true }
        var i = 0
        while i < s.count && ((s[i] >= ch("a") && s[i] <= ch("z")) || s[i] == ch("+") || s[i] == ch(".") || s[i] == ch("-")) { i += 1 }
        return i == s.count || s[i] != ch(":")
    }

    private static let schemes = ["ftp", "ftps", "http", "https", "mailto", "tel", "callto", "sms", "cid", "xmpp", "matrix"]

    private struct Attr {
        let name: String
        let value: [UInt16]
    }

    /// The tokenizer, tree and serializer in one pass: the string is consumed, the output written.
    private struct Parser {
        private let s: [UInt16]
        private var out: [UInt16] = []

        /// Open elements, innermost last; a removed (custom) element is open but not written.
        private var open: [String] = []
        private var written: [Bool] = []
        private var i = 0

        init(_ input: [UInt16]) {
            // The white space DOMPurify puts back at the start, as it was; the rest as the parser reads it.
            var lead = 0
            while lead < input.count && (input[lead] == ch(" ") || input[lead] == ch("\t") || input[lead] == ch("\n") || input[lead] == ch("\r")) { lead += 1 }
            out.append(contentsOf: input[0..<lead])
            var rest: [UInt16] = []
            var k = lead
            while k < input.count {
                if input[k] == ch("\r") {
                    rest.append(ch("\n"))
                    k += (k + 1 < input.count && input[k + 1] == ch("\n")) ? 2 : 1
                    continue
                }
                rest.append(input[k])
                k += 1
            }
            s = rest
        }

        mutating func run() -> [UInt16]? {
            while i < s.count {
                let c = s[i]
                if c == ch("<") {
                    if !tag() { return nil }
                } else if c == ch("&") {
                    guard let d = reference() else { return nil }
                    text(d)
                } else if c == 0 {
                    return nil
                } else {
                    text([c])
                    i += 1
                }
            }
            for k in open.indices.reversed() { close(k) }
            return out
        }

        private mutating func text(_ t: [UInt16]) {
            for c in t {
                switch c {
                case ch("&"): out.append(contentsOf: "&amp;".utf16)
                case 0xA0: out.append(contentsOf: "&nbsp;".utf16)
                case ch("<"): out.append(contentsOf: "&lt;".utf16)
                case ch(">"): out.append(contentsOf: "&gt;".utf16)
                default: out.append(c)
                }
            }
        }

        /// A character reference at `i` (on `&`): its text, or nil outside the model. Moves past it.
        private mutating func reference() -> [UInt16]? {
            for (name, value) in references where startsWith(s, name, i) {
                i += name.utf16.count
                return Array(value.utf16)
            }
            let n = i + 1 < s.count ? s[i + 1] : ch(" ")
            if isAsciiLetter(n) || (n >= ch("0") && n <= ch("9")) || n == ch("#") { return nil }
            i += 1
            return [ch("&")]
        }

        /// A `<` at `i`: a tag, a comment or text. False outside the model.
        private mutating func tag() -> Bool {
            let n = i + 1 < s.count ? s[i + 1] : ch(" ")
            if isAsciiLetter(n) { return startTag() }
            if n == ch("/") {
                let m = i + 2 < s.count ? s[i + 2] : ch(" ")
                if isAsciiLetter(m) { return endTag() }
                // `</>` is dropped; `</` and anything else is a bogus comment to the next `>`.
                skipPast(ch(">"), i + 2)
                return true
            }
            if n == ch("?") {
                skipPast(ch(">"), i + 2)
                return true
            }
            if n == ch("!") {
                if !startsWith(s, "<!--", i) { return false }
                comment()
                return true
            }
            text([ch("<")])
            i += 1
            return true
        }

        private mutating func skipPast(_ c: UInt16, _ from: Int) {
            var p = from
            while p < s.count && s[p] != c { p += 1 }
            i = p < s.count ? p + 1 : s.count
        }

        /// `<!--` at `i`: to `-->` or `--!>` (or `>` and `->` right after the opening), or the end.
        private mutating func comment() {
            let body = i + 4
            if startsWith(s, ">", body) {
                i = body + 1
                return
            }
            if startsWith(s, "->", body) {
                i = body + 2
                return
            }
            var p = body
            while p < s.count {
                if startsWith(s, "-->", p) {
                    i = p + 3
                    return
                }
                if startsWith(s, "--!>", p) {
                    i = p + 4
                    return
                }
                p += 1
            }
            i = s.count
        }

        /// The tag at `i` (after `<` or `</`): its name and attributes, or nil when the string ends inside it.
        private mutating func readTag(_ nameStart: Int) -> (String, [Attr])? {
            var p = nameStart
            var name: [UInt16] = []
            while p < s.count && !isTagSpace(s[p]) && s[p] != ch("/") && s[p] != ch(">") {
                if s[p] == 0 { return nil }
                name.append(asciiLower(s[p]))
                p += 1
            }
            var attrs: [Attr] = []
            while true {
                while p < s.count && (isTagSpace(s[p]) || s[p] == ch("/")) { p += 1 }
                if p >= s.count { return nil }
                if s[p] == ch(">") {
                    i = p + 1
                    return (String(decoding: name, as: UTF16.self), attrs)
                }
                // An attribute name: a leading `=` is part of it.
                var an: [UInt16] = [asciiLower(s[p])]
                p += 1
                while p < s.count && !isTagSpace(s[p]) && s[p] != ch("/") && s[p] != ch(">") && s[p] != ch("=") {
                    an.append(asciiLower(s[p]))
                    p += 1
                }
                while p < s.count && isTagSpace(s[p]) { p += 1 }
                var value: [UInt16] = []
                if p < s.count && s[p] == ch("=") {
                    p += 1
                    while p < s.count && isTagSpace(s[p]) { p += 1 }
                    if p >= s.count { return nil }
                    let q = s[p]
                    var v: [UInt16] = []
                    if q == ch("\"") || q == ch("'") {
                        var close = p + 1
                        while close < s.count && s[close] != q { close += 1 }
                        if close >= s.count { return nil }
                        v.append(contentsOf: s[(p + 1)..<close])
                        p = close + 1
                    } else if q != ch(">") {
                        while p < s.count && !isTagSpace(s[p]) && s[p] != ch(">") {
                            v.append(s[p])
                            p += 1
                        }
                    }
                    guard let read = attributeValue(v) else { return nil }
                    value = read
                }
                let n = String(decoding: an, as: UTF16.self)
                if !attrs.contains(where: { $0.name == n }) { attrs.append(Attr(name: n, value: value)) }
            }
        }

        /// An attribute value with its character references read, or nil outside the model.
        private func attributeValue(_ v: [UInt16]) -> [UInt16]? {
            if !v.contains(ch("&")) { return v.contains(0) ? nil : v }
            var b: [UInt16] = []
            var p = 0
            outer: while p < v.count {
                if v[p] == ch("&") {
                    for (name, value) in references where startsWith(v, name, p) {
                        b.append(contentsOf: value.utf16)
                        p += name.utf16.count
                        continue outer
                    }
                    let n = p + 1 < v.count ? v[p + 1] : ch(" ")
                    if isAsciiLetter(n) || (n >= ch("0") && n <= ch("9")) || n == ch("#") { return nil }
                }
                if v[p] == 0 { return nil }
                b.append(v[p])
                p += 1
            }
            return b
        }

        private mutating func startTag() -> Bool {
            guard let (name, attrs) = readTag(i + 1) else {
                i = s.count
                return true
            }
            let custom = isCustom(name)
            if !custom && !kept.contains(name) { return false }
            if name == "a" && open.contains("a") { return false }
            if custom {
                open.append(name)
                written.append(false)
                return true
            }
            out.append(ch("<"))
            out.append(contentsOf: name.utf16)
            for a in attrs {
                guard let keptAttr = keep(name, a) else { return false }
                if !keptAttr { continue }
                let v = a.name == "value" ? a.value : jsTrim(a.value)
                out.append(ch(" "))
                out.append(contentsOf: a.name.utf16)
                out.append(contentsOf: "=\"".utf16)
                for c in v {
                    switch c {
                    case ch("&"): out.append(contentsOf: "&amp;".utf16)
                    case 0xA0: out.append(contentsOf: "&nbsp;".utf16)
                    case ch("\""): out.append(contentsOf: "&quot;".utf16)
                    default: out.append(c)
                    }
                }
                out.append(ch("\""))
            }
            out.append(ch(">"))
            if !void.contains(name) {
                open.append(name)
                written.append(true)
            }
            return true
        }

        /// Whether DOMPurify keeps `a` on a `tag` element, or nil outside the model.
        private func keep(_ tag: String, _ a: Attr) -> Bool? {
            let name = a.name
            let value = name == "value" ? a.value : jsTrim(a.value)
            let text = String(decoding: value, as: UTF16.self)
            if breakout(text) { return false }
            if name == "for" { return tag == "label" || tag == "output" }
            if isData(name) || isAria(name) { return true }
            if name.hasPrefix("on") || name.hasPrefix("data-") || name.hasPrefix("aria-") { return false }
            if !htmlAttrs.contains(name) { return nil }
            if uriSafe.contains(name) { return true }
            if allowedUri(text) { return true }
            if (name == "src" || name == "href") && startsWith(value, "data:", 0) && tag == "img" { return true }
            return value.isEmpty
        }

        private mutating func endTag() -> Bool {
            guard let (name, _) = readTag(i + 2) else {
                i = s.count
                return true
            }
            if name == "br" {
                out.append(contentsOf: "<br>".utf16)
                return true
            }
            if !isCustom(name) && !kept.contains(name) { return false }
            guard let at = open.lastIndex(of: name) else { return true }
            if at != open.count - 1 { return false }
            close(at)
            return true
        }

        private mutating func close(_ k: Int) {
            if written[k] {
                out.append(contentsOf: "</".utf16)
                out.append(contentsOf: open[k].utf16)
                out.append(ch(">"))
            }
            open.remove(at: k)
            written.remove(at: k)
        }
    }

    private static let references: [(String, String)] = [
        ("&amp;", "&"), ("&lt;", "<"), ("&gt;", ">"), ("&quot;", "\""), ("&apos;", "'"), ("&nbsp;", "\u{00A0}"),
    ]

    /// A custom element (`-`) or one with a prefix (`:`): on none of DOMPurify's allowlists.
    private static func isCustom(_ name: String) -> Bool {
        (name.utf16.contains(ch("-")) || name.utf16.contains(ch(":"))) && name != "annotation-xml"
    }

    /// `DATA_ATTR`: `^data-[\-\w.·-￿]+$`.
    private static func isData(_ n: String) -> Bool {
        let u = Array(n.utf16)
        if !startsWith(u, "data-", 0) || u.count == 5 { return false }
        for k in 5..<u.count {
            let c = u[k]
            if !(c == ch("-") || c == ch(".") || CharClasses.isWord(c) || c >= 0xB7) { return false }
        }
        return true
    }

    /// `ARIA_ATTR`: `^aria-[\-\w]+$`.
    private static func isAria(_ n: String) -> Bool {
        let u = Array(n.utf16)
        if !startsWith(u, "aria-", 0) || u.count == 5 { return false }
        for k in 5..<u.count {
            let c = u[k]
            if !(c == ch("-") || CharClasses.isWord(c)) { return false }
        }
        return true
    }

    private static func isAsciiLetter(_ c: UInt16) -> Bool { (c >= ch("a") && c <= ch("z")) || (c >= ch("A") && c <= ch("Z")) }

    private static func isTagSpace(_ c: UInt16) -> Bool { c == ch(" ") || c == ch("\t") || c == ch("\n") || c == 0x0C }

    private static func asciiLower(_ c: UInt16) -> UInt16 { c >= ch("A") && c <= ch("Z") ? c + 32 : c }

    private static func asciiLower(_ v: [UInt16]) -> [UInt16] { v.map { asciiLower($0) } }

    private static func startsWith(_ s: [UInt16], _ prefix: String, _ at: Int) -> Bool {
        let p = Array(prefix.utf16)
        if at < 0 || at + p.count > s.count { return false }
        for k in 0..<p.count where s[at + k] != p[k] { return false }
        return true
    }

    private static func contains(_ s: [UInt16], _ needle: String) -> Bool {
        let n = needle.utf16.count
        if n > s.count { return false }
        for at in 0...(s.count - n) where startsWith(s, needle, at) { return true }
        return false
    }

    /// JavaScript's trim().
    private static func jsTrim(_ v: [UInt16]) -> [UInt16] {
        var a = 0
        var b = v.count
        while a < b && CharClasses.isJsSpace(v[a]) { a += 1 }
        while b > a && CharClasses.isJsSpace(v[b - 1]) { b -= 1 }
        return Array(v[a..<b])
    }
}
