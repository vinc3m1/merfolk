// Source configuration: YAML frontmatter and `%%{init: …}%%` directives, read as Mermaid 12.2.0 reads
// them (js-yaml's JSON schema for the frontmatter, JSON.parse for directives), and the settings merfolk
// takes from them. Port changes line by line to FlowConfig.kt. No recursion on input depth: both
// readers keep an explicit stack. Text is UTF-16 code units, so every offset is a UTF-16 offset.

/// One source `themeVariables` entry, for the theme resolver (theming doc, section 4, level 3).
@_spi(Preview)
public struct ThemeVariable: Hashable, Sendable, CustomStringConvertible {
    /// A Mermaid `themeVariables` name; a nested object's members are `object.member` and an array's
    /// items `name[i]`, as the resolver takes them.
    public let name: String
    /// The value as written (a number or `true` as its text).
    public let value: String
    /// Where the value is in the source.
    public let range: SourceRange

    public init(name: String, value: String, range: SourceRange) {
        self.name = name
        self.value = value
        self.range = range
    }

    public var description: String { "ThemeVariable(\(name)=\(value))" }
}

/// The settings merfolk takes from the source's frontmatter `config:` and `%%{init}%%` directives (later
/// ones win, directives over frontmatter, as in Mermaid). Every other key is ignored with an `MF2008` info
/// diagnostic.
@_spi(Preview)
public struct FlowConfig: Hashable, Sendable, CustomStringConvertible {
    /// `themeVariables`, in the order first written; a later value of the same name replaces the earlier.
    public let themeVariables: [ThemeVariable]
    /// `flowchart.curve`: the default edge curve, under `linkStyle … interpolate`.
    public let curve: String?
    /// `flowchart.nodeSpacing`, a number; nil for merfolk's default.
    public let nodeSpacing: Double?
    /// `flowchart.rankSpacing`, a number; nil for merfolk's default.
    public let rankSpacing: Double?
    /// `flowchart.wrappingWidth`: where node labels wrap; nil for merfolk's default.
    public let wrappingWidth: Double?
    /// `markdownAutoWrap`: false keeps Markdown labels on the lines they are written on.
    public let markdownAutoWrap: Bool
    /// `flowchart.inheritDir`: a subgraph without a `direction` takes the diagram's.
    public let inheritDir: Bool

    public init(
        themeVariables: [ThemeVariable] = [], curve: String? = nil, nodeSpacing: Double? = nil, rankSpacing: Double? = nil,
        wrappingWidth: Double? = nil, markdownAutoWrap: Bool = true, inheritDir: Bool = false
    ) {
        self.themeVariables = themeVariables
        self.curve = curve
        self.nodeSpacing = nodeSpacing
        self.rankSpacing = rankSpacing
        self.wrappingWidth = wrappingWidth
        self.markdownAutoWrap = markdownAutoWrap
        self.inheritDir = inheritDir
    }

    public static let `default` = FlowConfig()

    /// The curves merfolk draws as named (Pele's): every other name is drawn as the default smooth curve.
    public static let drawnCurves: [String] = ["basis", "linear", "step", "stepBefore", "stepAfter"]

    public var description: String {
        "FlowConfig(themeVariables=\(themeVariables), curve=\(curve ?? "nil"), nodeSpacing=\(nodeSpacing.map { "\($0)" } ?? "nil"), "
            + "rankSpacing=\(rankSpacing.map { "\($0)" } ?? "nil"), wrappingWidth=\(wrappingWidth.map { "\($0)" } ?? "nil"), "
            + "markdownAutoWrap=\(markdownAutoWrap), inheritDir=\(inheritDir))"
    }
}

/// A value read from YAML or JSON. Offsets are into the original source.
final class ConfigValue {
    let kind: Int
    let text: [UInt16]
    let start: Int
    var end: Int

    /// A map's keys, in order (a repeated key appears again: the last one wins).
    var keys: [[UInt16]] = []
    var keyStarts: [Int] = []
    var keyEnds: [Int] = []

    /// A map's values, by key index, or a list's items.
    var values: [ConfigValue] = []

    init(_ kind: Int, _ text: [UInt16], _ start: Int, _ end: Int) {
        self.kind = kind
        self.text = text
        self.start = start
        self.end = end
    }

    convenience init(_ kind: Int, _ text: String, _ start: Int, _ end: Int) {
        self.init(kind, Array(text.utf16), start, end)
    }

    /// The last value of `key` in a map, or nil.
    func get(_ key: String) -> ConfigValue? {
        let k = Array(key.utf16)
        var i = keys.count - 1
        while i >= 0 {
            if keys[i] == k && i < values.count { return values[i] }
            i -= 1
        }
        return nil
    }

    /// JavaScript truthiness: false, 0, "" and null are false.
    func truthy() -> Bool {
        switch kind {
        case ConfigValue.bool: return text == Array("true".utf16)
        case ConfigValue.null: return false
        case ConfigValue.string: return !text.isEmpty
        case ConfigValue.number:
            guard let d = Double(utf16String(text)) else { return false }
            return d != 0.0 && !d.isNaN
        default: return true
        }
    }

    static let map = 0
    static let list = 1
    static let string = 2
    static let number = 3
    static let bool = 4
    static let null = 5
}

/// A problem a reader found: an offset into the original source and a message.
struct ConfigProblem {
    let start: Int
    let end: Int
    let message: String
}

/// `units[i]`, or 0 out of range: the readers index the source with offsets they compute, all checked.
@inline(__always)
private func unit(_ s: [UInt16], _ i: Int) -> UInt16 { i >= 0 && i < s.count ? s[i] : 0 }

/// JSON.parse over `[begin, end)` of `s`, with `'` read as `"` (Mermaid replaces every single quote in
/// the text before it parses a directive). Iterative. `problem` is set when the text is not JSON.
final class JsonConfigReader {
    private let s: [UInt16]
    private let begin: Int
    private let end: Int
    private var pos: Int
    private(set) var problem: ConfigProblem?

    init(_ s: [UInt16], _ begin: Int, _ end: Int) {
        self.s = s
        self.begin = begin
        self.end = end
        self.pos = begin
    }

    private func at(_ i: Int) -> UInt16 {
        if i >= end { return 0 }
        let c = unit(s, i)
        return c == ch("'") ? ch("\"") : c
    }

    private func skipWhite() {
        while pos < end {
            let c = unit(s, pos)
            if c == ch(" ") || c == ch("\t") || c == ch("\n") || c == ch("\r") { pos += 1 } else { break }
        }
    }

    private func fail(_ message: String) -> ConfigValue? {
        note(message)
        return nil
    }

    private func note(_ message: String) {
        if problem == nil { problem = ConfigProblem(start: min(pos, end), end: min(pos + 1, end), message: message) }
    }

    func read() -> ConfigValue? {
        var stack: [ConfigValue] = []
        var pendingKey: [[UInt16]] = []
        var pendingKeyStart: [Int] = []
        var pendingKeyEnd: [Int] = []
        // 0: a value, 1: a key, 2: after a value inside a container.
        var state = 0
        while true {
            skipWhite()
            if state == 1 {
                if at(pos) != ch("\"") { return fail("expected a key in quotes") }
                let keyStart = pos
                guard let key = string() else { return nil }
                pendingKey[pendingKey.count - 1] = key
                pendingKeyStart[pendingKeyStart.count - 1] = keyStart
                pendingKeyEnd[pendingKeyEnd.count - 1] = pos
                skipWhite()
                if at(pos) != ch(":") { return fail("expected ':' after a key") }
                pos += 1
                state = 0
                continue
            }
            if state == 2 {
                guard let top = stack.last else { return fail("unexpected text") }
                let c = at(pos)
                if c == ch(",") {
                    pos += 1
                    state = top.kind == ConfigValue.map ? 1 : 0
                    continue
                }
                if (c == ch("}") && top.kind == ConfigValue.map) || (c == ch("]") && top.kind == ConfigValue.list) {
                    pos += 1
                    stack.removeLast()
                    pendingKey.removeLast()
                    pendingKeyStart.removeLast()
                    pendingKeyEnd.removeLast()
                    top.end = pos
                    if stack.isEmpty { return finish(top) }
                    add(stack, pendingKey, pendingKeyStart, pendingKeyEnd, top)
                    continue
                }
                return fail("expected ',' or the end of the object or array")
            }
            // A value.
            if pos >= end { return fail("unexpected end of the JSON") }
            let c = at(pos)
            let start = pos
            var value: ConfigValue
            if c == ch("{") || c == ch("[") {
                let container = ConfigValue(c == ch("{") ? ConfigValue.map : ConfigValue.list, [], start, start + 1)
                pos += 1
                skipWhite()
                let close = c == ch("{") ? ch("}") : ch("]")
                if at(pos) == close {
                    pos += 1
                    container.end = pos
                    value = container
                } else {
                    stack.append(container)
                    pendingKey.append([])
                    pendingKeyStart.append(0)
                    pendingKeyEnd.append(0)
                    state = c == ch("{") ? 1 : 0
                    continue
                }
            } else if c == ch("\"") {
                guard let text = string() else { return nil }
                value = ConfigValue(ConfigValue.string, text, start, pos)
            } else if startsWord("true") || startsWord("false") || startsWord("null") {
                let word = startsWord("true") ? "true" : startsWord("false") ? "false" : "null"
                pos += word.utf16.count
                value = ConfigValue(word == "null" ? ConfigValue.null : ConfigValue.bool, word, start, pos)
            } else if c == ch("-") || CharClasses.isDigit(c) {
                guard let text = number() else { return nil }
                value = ConfigValue(ConfigValue.number, text, start, pos)
            } else {
                return fail("unexpected character")
            }
            if stack.isEmpty { return finish(value) }
            add(stack, pendingKey, pendingKeyStart, pendingKeyEnd, value)
            state = 2
        }
    }

    private func startsWord(_ word: String) -> Bool {
        var k = 0
        for u in word.utf16 {
            if at(pos + k) != u { return false }
            k += 1
        }
        return true
    }

    private func add(_ stack: [ConfigValue], _ key: [[UInt16]], _ keyStart: [Int], _ keyEnd: [Int], _ value: ConfigValue) {
        guard let top = stack.last else { return }
        if top.kind == ConfigValue.map {
            top.keys.append(key.last ?? [])
            top.keyStarts.append(keyStart.last ?? 0)
            top.keyEnds.append(keyEnd.last ?? 0)
        }
        top.values.append(value)
    }

    private func finish(_ value: ConfigValue) -> ConfigValue? {
        skipWhite()
        if pos != end { return fail("unexpected text after the JSON") }
        return value
    }

    /// A string at `pos` (on its opening quote): its value, with `pos` after the closing quote.
    private func string() -> [UInt16]? {
        pos += 1
        var out: [UInt16] = []
        while true {
            if pos >= end {
                note("a string is not closed")
                return nil
            }
            let c = at(pos)
            if c == ch("\"") {
                pos += 1
                return out
            }
            if c < ch(" ") {
                note("a control character in a string")
                return nil
            }
            if c != ch("\\") {
                // The original unit: only quotes are read differently.
                out.append(unit(s, pos))
                pos += 1
                continue
            }
            let e = at(pos + 1)
            switch e {
            case ch("\""): out.append(ch("\""))
            case ch("\\"): out.append(ch("\\"))
            case ch("/"): out.append(ch("/"))
            case ch("b"): out.append(0x08)
            case ch("f"): out.append(0x0C)
            case ch("n"): out.append(ch("\n"))
            case ch("r"): out.append(ch("\r"))
            case ch("t"): out.append(ch("\t"))
            case ch("u"):
                var v = 0
                for k in 2...5 {
                    let d = JsonConfigReader.hexValue(at(pos + k))
                    if d < 0 {
                        pos += k
                        note("a bad \\u escape")
                        return nil
                    }
                    v = v * 16 + d
                }
                out.append(UInt16(truncatingIfNeeded: v))
                pos += 4
            default:
                pos += 1
                note("a bad escape in a string")
                return nil
            }
            pos += 2
        }
    }

    private func number() -> [UInt16]? {
        let start = pos
        if at(pos) == ch("-") { pos += 1 }
        if at(pos) == ch("0") {
            pos += 1
        } else if CharClasses.isDigit(at(pos)) {
            while CharClasses.isDigit(at(pos)) { pos += 1 }
        } else {
            note("a bad number")
            return nil
        }
        if at(pos) == ch(".") {
            pos += 1
            if !CharClasses.isDigit(at(pos)) {
                note("a bad number")
                return nil
            }
            while CharClasses.isDigit(at(pos)) { pos += 1 }
        }
        if at(pos) == ch("e") || at(pos) == ch("E") {
            pos += 1
            if at(pos) == ch("+") || at(pos) == ch("-") { pos += 1 }
            if !CharClasses.isDigit(at(pos)) {
                note("a bad number")
                return nil
            }
            while CharClasses.isDigit(at(pos)) { pos += 1 }
        }
        var out: [UInt16] = []
        var k = start
        while k < pos {
            out.append(unit(s, k))
            k += 1
        }
        return out
    }

    static func hexValue(_ c: UInt16) -> Int {
        if c >= ch("0") && c <= ch("9") { return Int(c - ch("0")) }
        if c >= ch("a") && c <= ch("f") { return Int(c - ch("a")) + 10 }
        if c >= ch("A") && c <= ch("F") { return Int(c - ch("A")) + 10 }
        return -1
    }
}

/// The subset of YAML that Mermaid frontmatter uses, read as js-yaml reads it with its JSON schema: block
/// mappings and sequences, flow `[ ]` and `{ }` collections (over several lines too), plain, single- and
/// double-quoted scalars, and comments. `problem` is set for what js-yaml rejects (so Mermaid rejects
/// the source); `unsupported` for what js-yaml reads but merfolk does not yet (anchors, aliases, tags,
/// block scalars, multi-line scalars, complex keys). Iterative.
///
/// `begin` to `end` are the lines between the fences; `indent` is the fence's indent, which is cut from
/// each line that starts with it (as Mermaid does before js-yaml reads it).
final class YamlConfigReader {
    private let s: [UInt16]
    private let begin: Int
    private let end: Int
    private let indent: [UInt16]
    private(set) var problem: ConfigProblem?
    private(set) var unsupported: ConfigProblem?

    // Lines: where each starts (after the fence indent) and ends (before its line break).
    private var lineStarts: [Int] = []
    private var lineEnds: [Int] = []

    /// A block collection being filled: `column` is where its entries start.
    private struct Frame {
        let value: ConfigValue
        let column: Int
        let compact: Bool
    }

    /// A map key or a sequence entry whose value starts on a later line.
    private struct Pending {
        let parent: ConfigValue
        let column: Int
        let key: [UInt16]
        let keyStart: Int
        let keyEnd: Int
        let at: Int
    }

    private var lastPending: Pending?
    private var lastNextLine = 0

    init(_ s: [UInt16], _ begin: Int, _ end: Int, _ indent: [UInt16]) {
        self.s = s
        self.begin = begin
        self.end = end
        self.indent = indent
        var i = begin
        while i <= end {
            var j = i
            while j < end && unit(s, j) != ch("\n") && unit(s, j) != ch("\r") { j += 1 }
            var start = i
            if !indent.isEmpty && FlowSource.startsWith(s, indent, i) && i + indent.count <= j { start = i + indent.count }
            lineStarts.append(start)
            lineEnds.append(j)
            if j >= end { break }
            i = unit(s, j) == ch("\r") && j + 1 < end && unit(s, j + 1) == ch("\n") ? j + 2 : j + 1
        }
    }

    private func c(_ i: Int) -> UInt16 { unit(s, i) }

    private func lineStart(_ l: Int) -> Int { l >= 0 && l < lineStarts.count ? lineStarts[l] : end }

    private func lineEnd(_ l: Int) -> Int { l >= 0 && l < lineEnds.count ? lineEnds[l] : end }

    @discardableResult
    private func fail(_ at: Int, _ message: String) -> ConfigValue? {
        if problem == nil && unsupported == nil { problem = ConfigProblem(start: at, end: at + 1, message: message) }
        return nil
    }

    @discardableResult
    private func notSupported(_ at: Int, _ what: String) -> ConfigValue? {
        if problem == nil && unsupported == nil { unsupported = ConfigProblem(start: at, end: at + 1, message: what) }
        return nil
    }

    private func isSpace(_ u: UInt16) -> Bool { u == ch(" ") || u == ch("\t") }

    func read() -> ConfigValue? {
        var stack: [Frame] = []
        var root: ConfigValue?
        var pending: Pending?
        var line = 0
        while line < lineStarts.count {
            let ls = lineStart(line)
            let le = lineEnd(line)
            var p = ls
            while p < le && c(p) == ch(" ") { p += 1 }
            if p < le && c(p) == ch("\t") {
                // A tab before any content: js-yaml takes no tabs in indentation.
                var q = p
                while q < le && isSpace(c(q)) { q += 1 }
                if q < le && c(q) != ch("#") { return fail(p, "tab characters must not be used in indentation") }
            }
            if p >= le || c(p) == ch("#") || isBlank(p, le) {
                line += 1
                continue
            }
            let column = p - ls
            let isItem = c(p) == ch("-") && (p + 1 >= le || isSpace(c(p + 1)))
            if let pend = pending {
                pending = nil
                if column > pend.column || (column == pend.column && isItem && pend.parent.kind == ConfigValue.map) {
                    let nested = ConfigValue(isItem ? ConfigValue.list : ConfigValue.map, [], p, le)
                    attach(pend.parent, pend.key, pend.keyStart, pend.keyEnd, nested)
                    stack.append(Frame(value: nested, column: column, compact: column == pend.column))
                } else {
                    attach(pend.parent, pend.key, pend.keyStart, pend.keyEnd, ConfigValue(ConfigValue.null, "null", pend.at, pend.at))
                }
            }
            while let top = stack.last {
                if top.column > column || (top.compact && top.column == column && !isItem) {
                    stack.removeLast()
                } else {
                    break
                }
            }
            if root == nil {
                if c(p) == ch("{") || c(p) == ch("[") {
                    // A flow collection as the document: a map is the metadata, as in Mermaid.
                    guard let doc = value(p, le, line) else { return nil }
                    return doc.kind == ConfigValue.map ? doc : ConfigValue(ConfigValue.null, "null", p, p)
                }
                if !isItem && entryColon(p, le) < 0 {
                    // A document that is one scalar: not an object, so Mermaid reads no metadata.
                    return scalarDocument(p)
                }
                let r = ConfigValue(isItem ? ConfigValue.list : ConfigValue.map, [], p, end)
                root = r
                stack.append(Frame(value: r, column: column, compact: false))
            }
            guard let top = stack.last else { return fail(p, "bad indentation of a mapping entry") }
            if column > top.column {
                // More indented than the entries, after a complete value: a continuation line.
                if entryColon(p, le) >= 0 { return fail(p, "bad indentation of a mapping entry") }
                return notSupported(p, "multi-line scalars")
            }
            if column != top.column { return fail(p, "bad indentation of a mapping entry") }
            var next = line + 1
            if top.value.kind == ConfigValue.list {
                if !isItem { return fail(p, "bad indentation of a sequence entry") }
                var q = p + 1
                while q < le && isSpace(c(q)) { q += 1 }
                if q >= le || c(q) == ch("#") {
                    pending = Pending(parent: top.value, column: column, key: [], keyStart: 0, keyEnd: 0, at: q)
                } else if c(q) == ch("-") && (q + 1 >= le || c(q + 1) == ch(" ")) {
                    return notSupported(q, "nested sequences on one line")
                } else if entryColon(q, le) >= 0 && c(q) != ch("[") && c(q) != ch("{") {
                    let map = ConfigValue(ConfigValue.map, [], q, le)
                    top.value.values.append(map)
                    stack.append(Frame(value: map, column: column + (q - p), compact: false))
                    let r = entry(map, q, le, line, column + (q - p))
                    if r < 0 { return nil }
                    if r == YamlConfigReader.pendingValue { pending = lastPending }
                    next = lastNextLine
                } else {
                    guard let r = value(q, le, line) else { return nil }
                    top.value.values.append(r)
                    next = lastNextLine
                }
            } else {
                if isItem { return fail(p, "bad indentation of a sequence entry") }
                let r = entry(top.value, p, le, line, column)
                if r < 0 { return nil }
                if r == YamlConfigReader.pendingValue { pending = lastPending }
                next = lastNextLine
            }
            line = next
        }
        if let pend = pending {
            attach(pend.parent, pend.key, pend.keyStart, pend.keyEnd, ConfigValue(ConfigValue.null, "null", pend.at, pend.at))
        }
        return root
    }

    private func isBlank(_ p: Int, _ le: Int) -> Bool {
        var q = p
        while q < le && isSpace(c(q)) { q += 1 }
        return q >= le
    }

    /// A document that is a lone scalar (or nothing usable): checks that it reads, and gives no map.
    private func scalarDocument(_ p: Int) -> ConfigValue? {
        let d = c(p)
        if d == ch("&") || d == ch("*") || d == ch("!") || d == ch("|") || d == ch(">") {
            return notSupported(p, "anchors, aliases, tags and block scalars")
        }
        if d == ch("[") || d == ch("{") || d == ch("\"") || d == ch("'") {
            guard value(p, lineEnd(0), lineIndexOf(p)) != nil else { return nil }
        }
        return ConfigValue(ConfigValue.null, "null", p, p)
    }

    private func lineIndexOf(_ p: Int) -> Int {
        for k in 0..<lineStarts.count where p >= lineStarts[k] && p <= lineEnd(k) {
            return k
        }
        return 0
    }

    /// Where the `:` of a block mapping entry is on the line from `p` (a `:` followed by a space or the
    /// line end, outside quotes and before a comment), or -1.
    private func entryColon(_ p: Int, _ le: Int) -> Int {
        var q = p
        let first = c(p)
        if first == ch("\"") || first == ch("'") {
            q = quotedEnd(p, le)
            if q < 0 { return -1 }
            while q < le && c(q) == ch(" ") { q += 1 }
            return q < le && c(q) == ch(":") && (q + 1 >= le || isSpace(c(q + 1))) ? q : -1
        }
        while q < le {
            let d = c(q)
            if d == ch("#") && q > p && isSpace(c(q - 1)) { return -1 }
            if d == ch(":") && (q + 1 >= le || isSpace(c(q + 1))) { return q }
            q += 1
        }
        return -1
    }

    /// The index after the closing quote of the quoted scalar at `p`, on this line, or -1.
    private func quotedEnd(_ p: Int, _ le: Int) -> Int {
        let quote = c(p)
        var q = p + 1
        while q < le {
            let d = c(q)
            if quote == ch("'") && d == ch("'") {
                if q + 1 < le && c(q + 1) == ch("'") {
                    q += 2
                    continue
                }
                return q + 1
            }
            if quote == ch("\"") && d == ch("\\") {
                q += 2
                continue
            }
            if quote == ch("\"") && d == ch("\"") { return q + 1 }
            q += 1
        }
        return -1
    }

    /// A block mapping entry at `p` into `map`. Returns 0 when the value was on the line, `pendingValue`
    /// when it starts on a later line (`lastPending`), or -1 on a problem. Sets `lastNextLine`.
    private func entry(_ map: ConfigValue, _ p: Int, _ le: Int, _ line: Int, _ column: Int) -> Int {
        lastNextLine = line + 1
        let d = c(p)
        if d == ch("?") {
            notSupported(p, "complex keys")
            return -1
        }
        if d == ch("&") || d == ch("*") || d == ch("!") {
            notSupported(p, "anchors, aliases and tags")
            return -1
        }
        if d == ch("[") || d == ch("{") {
            notSupported(p, "flow collections as keys")
            return -1
        }
        if d == ch("@") || d == ch("`") || d == ch("%") || d == ch("|") || d == ch(">") || d == ch(",") || d == ch("]") || d == ch("}") {
            fail(p, "a mapping key cannot start with '\(utf16String([d]))'")
            return -1
        }
        let colon = entryColon(p, le)
        if colon < 0 {
            fail(p, "can not read a block mapping entry; a multiline key may not be an implicit key")
            return -1
        }
        let key: [UInt16]
        let keyEnd: Int
        if d == ch("\"") || d == ch("'") {
            let qe = quotedEnd(p, le)
            guard let k = unquote(p, qe) else { return -1 }
            key = k
            keyEnd = qe
        } else {
            var e = colon
            while e > p && isSpace(c(e - 1)) { e -= 1 }
            key = slice(p, e)
            keyEnd = e
        }
        for existing in map.keys where existing == key {
            fail(p, "duplicated mapping key")
            return -1
        }
        var q = colon + 1
        while q < le && isSpace(c(q)) { q += 1 }
        if q >= le || c(q) == ch("#") {
            lastPending = Pending(parent: map, column: column, key: key, keyStart: p, keyEnd: keyEnd, at: q)
            return YamlConfigReader.pendingValue
        }
        guard let v = value(q, le, line) else { return -1 }
        attach(map, key, p, keyEnd, v)
        return 0
    }

    private func attach(_ parent: ConfigValue, _ key: [UInt16], _ keyStart: Int, _ keyEnd: Int, _ value: ConfigValue) {
        if parent.kind == ConfigValue.map {
            parent.keys.append(key)
            parent.keyStarts.append(keyStart)
            parent.keyEnds.append(keyEnd)
        }
        parent.values.append(value)
    }

    private func slice(_ start: Int, _ end: Int) -> [UInt16] {
        var out: [UInt16] = []
        var k = start
        while k < end {
            out.append(c(k))
            k += 1
        }
        return out
    }

    /// A value that starts at `p` on `line`. Sets `lastNextLine` (a flow collection can run on).
    private func value(_ p: Int, _ le: Int, _ line: Int) -> ConfigValue? {
        lastNextLine = line + 1
        let d = c(p)
        if d == ch("&") || d == ch("*") || d == ch("!") { return notSupported(p, "anchors, aliases and tags") }
        if d == ch("|") || d == ch(">") { return notSupported(p, "block scalars") }
        if d == ch("@") || d == ch("`") || d == ch("%") { return fail(p, "a plain scalar cannot start with '\(utf16String([d]))'") }
        if d == ch("[") || d == ch("{") { return flow(p, line) }
        if d == ch("\"") || d == ch("'") {
            let qe = quotedEnd(p, le)
            if qe < 0 { return notSupported(p, "multi-line scalars") }
            guard let text = unquote(p, qe) else { return nil }
            if !restIsComment(qe, le) { return fail(qe, "unexpected text after a quoted scalar") }
            return ConfigValue(ConfigValue.string, text, p, qe)
        }
        if d == ch("-") && (p + 1 >= le || c(p + 1) == ch(" ")) { return fail(p, "sequence entries are not allowed here") }
        // A plain scalar: to a comment or the line end.
        var e = p
        while e < le {
            if c(e) == ch("#") && isSpace(c(e - 1)) { break }
            if c(e) == ch(":") && (e + 1 >= le || isSpace(c(e + 1))) { return fail(p, "bad indentation of a mapping entry") }
            e += 1
        }
        while e > p && isSpace(c(e - 1)) { e -= 1 }
        return plain(slice(p, e), p, e)
    }

    private func restIsComment(_ q0: Int, _ le: Int) -> Bool {
        var q = q0
        while q < le && isSpace(c(q)) { q += 1 }
        return q >= le || (c(q) == ch("#") && q > q0)
    }

    /// The value of the quoted scalar from `p` to `qe` (after its closing quote).
    private func unquote(_ p: Int, _ qe: Int) -> [UInt16]? {
        var out: [UInt16] = []
        if c(p) == ch("'") {
            var q = p + 1
            while q < qe - 1 {
                if c(q) == ch("'") && c(q + 1) == ch("'") {
                    out.append(ch("'"))
                    q += 2
                } else {
                    out.append(c(q))
                    q += 1
                }
            }
            return out
        }
        var q = p + 1
        while q < qe - 1 {
            let d = c(q)
            if d != ch("\\") {
                out.append(d)
                q += 1
                continue
            }
            let e: UInt16 = q + 1 < qe - 1 ? c(q + 1) : 0
            var width = 0
            switch e {
            case ch("0"): out.append(0)
            case ch("a"): out.append(0x07)
            case ch("b"): out.append(0x08)
            case ch("t"), ch("\t"): out.append(ch("\t"))
            case ch("n"): out.append(ch("\n"))
            case ch("v"): out.append(0x0B)
            case ch("f"): out.append(0x0C)
            case ch("r"): out.append(ch("\r"))
            case ch("e"): out.append(0x1B)
            case ch(" "): out.append(ch(" "))
            case ch("\""): out.append(ch("\""))
            case ch("/"): out.append(ch("/"))
            case ch("\\"): out.append(ch("\\"))
            case ch("N"): out.append(0x85)
            case ch("_"): out.append(0xA0)
            case ch("L"): out.append(0x2028)
            case ch("P"): out.append(0x2029)
            case ch("x"): width = 2
            case ch("u"): width = 4
            case ch("U"): width = 8
            default:
                fail(q, "unknown escape sequence")
                return nil
            }
            if width > 0 {
                var v = 0
                for k in 0..<width {
                    let h = q + 2 + k < qe - 1 ? JsonConfigReader.hexValue(c(q + 2 + k)) : -1
                    if h < 0 {
                        fail(q, "expected hexadecimal character")
                        return nil
                    }
                    v = v * 16 + h
                }
                if v > 0x10FFFF {
                    fail(q, "expected a code point")
                    return nil
                }
                if v >= 0x10000 {
                    let u = v - 0x10000
                    out.append(UInt16(truncatingIfNeeded: 0xD800 + (u >> 10)))
                    out.append(UInt16(truncatingIfNeeded: 0xDC00 + (u & 0x3FF)))
                } else {
                    out.append(UInt16(truncatingIfNeeded: v))
                }
                q += 2 + width
            } else {
                q += 2
            }
        }
        return out
    }

    /// A flow collection from `p` on `line`, which may run over several lines. Sets `lastNextLine`.
    private func flow(_ p: Int, _ line: Int) -> ConfigValue? {
        var stack: [ConfigValue] = []
        var keys: [[UInt16]?] = []
        var keyStarts: [Int] = []
        var keyEnds: [Int] = []
        var l = line
        var q = p
        // 0: a value or key, 1: after a value (',' or a close), 2: after a key (':' or ',' or a close).
        var state = 0
        var result: ConfigValue?
        while result == nil {
            // Skip white space, comments and line breaks.
            while true {
                if q >= lineEnd(l) {
                    l += 1
                    if l >= lineStarts.count { return fail(min(q, end), "unexpected end of the stream within a flow collection") }
                    q = lineStart(l)
                    continue
                }
                let d = c(q)
                if isSpace(d) {
                    q += 1
                    continue
                }
                if d == ch("#") && q > p && isSpace(c(q - 1)) {
                    q = lineEnd(l)
                    continue
                }
                break
            }
            let le = lineEnd(l)
            let d = c(q)
            if state == 1 || state == 2 {
                guard let top = stack.last else { return fail(q, "unexpected text in a flow collection") }
                if state == 2 && d == ch(":") {
                    q += 1
                    state = 0
                    continue
                }
                if state == 2 {
                    // A key with no value.
                    top.values.append(ConfigValue(ConfigValue.null, "null", q, q))
                    if !keys.isEmpty { keys[keys.count - 1] = nil }
                }
                if d == ch(",") {
                    q += 1
                    state = 0
                    continue
                }
                if (d == ch("]") && top.kind == ConfigValue.list) || (d == ch("}") && top.kind == ConfigValue.map) {
                    q += 1
                    top.end = q
                    stack.removeLast()
                    keys.removeLast()
                    keyStarts.removeLast()
                    keyEnds.removeLast()
                    if stack.isEmpty {
                        result = top
                        break
                    }
                    flowAdd(stack, &keys, top)
                    state = 1
                    continue
                }
                return fail(q, "missed comma between flow collection entries")
            }
            // A value, or a key in a map.
            if d == ch("[") || d == ch("{") {
                stack.append(ConfigValue(d == ch("[") ? ConfigValue.list : ConfigValue.map, [], q, q + 1))
                keys.append(nil)
                keyStarts.append(0)
                keyEnds.append(0)
                q += 1
                continue
            }
            guard let top = stack.last else { return fail(q, "unexpected text in a flow collection") }
            if (d == ch("]") && top.kind == ConfigValue.list) || (d == ch("}") && top.kind == ConfigValue.map) {
                // Empty, or after a trailing comma.
                q += 1
                top.end = q
                stack.removeLast()
                keys.removeLast()
                keyStarts.removeLast()
                keyEnds.removeLast()
                if stack.isEmpty {
                    result = top
                    break
                }
                flowAdd(stack, &keys, top)
                state = 1
                continue
            }
            if d == ch("&") || d == ch("*") || d == ch("!") { return notSupported(q, "anchors, aliases and tags") }
            if d == ch(",") || d == ch("]") || d == ch("}") { return fail(q, "unexpected '\(utf16String([d]))' in a flow collection") }
            let start = q
            let scalar: ConfigValue
            if d == ch("\"") || d == ch("'") {
                let qe = quotedEnd(q, le)
                if qe < 0 { return notSupported(q, "multi-line scalars") }
                guard let text = unquote(q, qe) else { return nil }
                scalar = ConfigValue(ConfigValue.string, text, start, qe)
                q = qe
            } else {
                var e = q
                while e < le {
                    let f = c(e)
                    if f == ch(",") || f == ch("[") || f == ch("]") || f == ch("{") || f == ch("}") { break }
                    if f == ch(":") && (e + 1 >= le || c(e + 1) == ch(" ") || c(e + 1) == ch(",") || c(e + 1) == ch("]") || c(e + 1) == ch("}")) { break }
                    if f == ch("#") && e > q && isSpace(c(e - 1)) { break }
                    e += 1
                }
                var te = e
                while te > q && isSpace(c(te - 1)) { te -= 1 }
                scalar = plain(slice(q, te), q, te)
                q = e
            }
            if top.kind == ConfigValue.map && (keys.last ?? nil) == nil {
                // A key.
                keys[keys.count - 1] = scalar.text
                keyStarts[keyStarts.count - 1] = scalar.start
                keyEnds[keyEnds.count - 1] = scalar.end
                top.keys.append(scalar.text)
                top.keyStarts.append(scalar.start)
                top.keyEnds.append(scalar.end)
                state = 2
                continue
            }
            flowAdd(stack, &keys, scalar)
            state = 1
        }
        // The rest of the closing line must be empty or a comment.
        guard let done = result else { return nil }
        let close = done.end
        if !restIsComment(close, lineEnd(l)) { return fail(close, "unexpected text after a flow collection") }
        lastNextLine = l + 1
        return done
    }

    private func flowAdd(_ stack: [ConfigValue], _ keys: inout [[UInt16]?], _ value: ConfigValue) {
        guard let top = stack.last else { return }
        top.values.append(value)
        if top.kind == ConfigValue.map && !keys.isEmpty { keys[keys.count - 1] = nil }
        if top.kind == ConfigValue.map && top.keys.count < top.values.count {
            // A map entry with no key (`{a}` gave the key; `{: x}` gives none): an empty key.
            top.keys.append([])
            top.keyStarts.append(value.start)
            top.keyEnds.append(value.start)
        }
    }

    /// A plain scalar's type under js-yaml's JSON schema: null, a boolean, a number, or a string.
    private func plain(_ text: [UInt16], _ start: Int, _ e: Int) -> ConfigValue {
        let t = utf16String(text)
        let kind: Int
        if t == "null" || t == "Null" || t == "NULL" || t == "~" || text.isEmpty {
            kind = ConfigValue.null
        } else if t == "true" || t == "True" || t == "TRUE" || t == "false" || t == "False" || t == "FALSE" {
            kind = ConfigValue.bool
        } else if YamlConfigReader.isNumber(text) {
            kind = ConfigValue.number
        } else {
            kind = ConfigValue.string
        }
        let value: [UInt16]
        switch kind {
        case ConfigValue.bool: value = Array((text.first == ch("t") || text.first == ch("T") ? "true" : "false").utf16)
        case ConfigValue.null: value = Array("null".utf16)
        default: value = text
        }
        return ConfigValue(kind, value, start, e)
    }

    static let pendingValue = 1

    /// A decimal number: `[-+]? digits [. digits] [e [-+] digits]` (js-yaml's int and float, without the rarer forms).
    static func isNumber(_ text: [UInt16]) -> Bool {
        var i = 0
        let n = text.count
        if i < n && (text[i] == ch("-") || text[i] == ch("+")) { i += 1 }
        let digitsStart = i
        while i < n && CharClasses.isDigit(text[i]) { i += 1 }
        var digits = i - digitsStart
        if i < n && text[i] == ch(".") {
            i += 1
            let f = i
            while i < n && CharClasses.isDigit(text[i]) { i += 1 }
            digits += i - f
        }
        if digits == 0 { return false }
        if i < n && (text[i] == ch("e") || text[i] == ch("E")) {
            i += 1
            if i < n && (text[i] == ch("-") || text[i] == ch("+")) { i += 1 }
            let ex = i
            while i < n && CharClasses.isDigit(text[i]) { i += 1 }
            if i == ex { return false }
        }
        return i == n
    }
}

/// Reads a source's frontmatter and directives into a `FlowConfig` and the frontmatter `title`, and
/// reports what merfolk ignores (`MF2008`), what Mermaid rejects (`MF1006`) and the YAML merfolk cannot
/// read yet (`MF2004`).
final class ConfigReader {
    struct Problem {
        let code: DiagnosticCode
        let severity: Severity
        let message: String
        let start: Int
        let end: Int
    }

    private let source: [UInt16]
    private let src: FlowSource
    private(set) var problems: [Problem] = []
    private(set) var title: String?

    private var themeNames: [[UInt16]] = []
    private var themeValues: [[UInt16]] = []
    private var themeStarts: [Int] = []
    private var themeEnds: [Int] = []
    private var curve: String?
    private var nodeSpacing: Double?
    private var rankSpacing: Double?
    private var wrappingWidth: Double?
    private var markdownAutoWrap = true
    private var inheritDir = false

    init(_ source: [UInt16], _ src: FlowSource) {
        self.source = source
        self.src = src
    }

    private func c(_ i: Int) -> UInt16 { unit(source, i) }

    /// Reads everything. Returns false when the frontmatter is not YAML Mermaid reads (an `MF1006` or `MF2004` problem).
    @discardableResult
    func read() -> Bool {
        if let fm = src.frontmatter, fm.count == 2, !readFrontmatter(fm[0], fm[1]) { return false }
        readDirectives()
        return true
    }

    func config() -> FlowConfig {
        if themeNames.isEmpty && curve == nil && nodeSpacing == nil && rankSpacing == nil && wrappingWidth == nil &&
            markdownAutoWrap && !inheritDir {
            return .default
        }
        var variables: [ThemeVariable] = []
        for i in 0..<themeNames.count {
            variables.append(ThemeVariable(
                name: utf16String(themeNames[i]), value: utf16String(themeValues[i]), range: src.originalRange(themeStarts[i], themeEnds[i])
            ))
        }
        return FlowConfig(
            themeVariables: variables, curve: curve, nodeSpacing: nodeSpacing, rankSpacing: rankSpacing,
            wrappingWidth: wrappingWidth, markdownAutoWrap: markdownAutoWrap, inheritDir: inheritDir
        )
    }

    private func slice(_ start: Int, _ end: Int) -> [UInt16] {
        var out: [UInt16] = []
        var k = start
        while k < end {
            out.append(c(k))
            k += 1
        }
        return out
    }

    private func readFrontmatter(_ start: Int, _ end: Int) -> Bool {
        // The opening fence: indent, `---`, white space to the line end.
        var p = start
        while p < end && (c(p) == ch(" ") || c(p) == ch("\t")) { p += 1 }
        let indent = slice(start, p)
        while p < end && c(p) != ch("\n") && c(p) != ch("\r") { p += 1 }
        if p < end && c(p) == ch("\r") && p + 1 < end && c(p + 1) == ch("\n") { p += 1 }
        let bodyStart = min(p + 1, end)
        // The closing fence: the first later line that is the indent, `---` and white space.
        let fence = indent + Array("---".utf16)
        var lineStart = bodyStart
        var bodyEnd = bodyStart
        while lineStart < end {
            var e = lineStart
            while e < end && c(e) != ch("\n") && c(e) != ch("\r") { e += 1 }
            if FlowSource.startsWith(source, fence, lineStart) {
                var k = lineStart + fence.count
                while k < e && CharClasses.isJsSpace(c(k)) { k += 1 }
                if k >= e {
                    bodyEnd = lineStart > bodyStart ? lineBreakStart(lineStart) : bodyStart
                    break
                }
            }
            lineStart = e < end && c(e) == ch("\r") && e + 1 < end && c(e + 1) == ch("\n") ? e + 2 : e + 1
        }
        let reader = YamlConfigReader(source, bodyStart, bodyEnd, indent)
        let root = reader.read()
        if let problem = reader.problem {
            problems.append(Problem(
                code: .invalidFrontmatter, severity: .error, message: "Frontmatter is not valid YAML: \(problem.message)",
                start: problem.start, end: problem.end
            ))
            return false
        }
        if let unsupported = reader.unsupported {
            problems.append(Problem(
                code: .unsupportedSyntax, severity: .error,
                message: "Frontmatter with \(unsupported.message) is not supported yet; it is ignored", start: start, end: end
            ))
            return false
        }
        guard let root, root.kind == ConfigValue.map else { return true }
        for i in 0..<root.keys.count where i < root.values.count {
            let key = root.keys[i]
            let v = root.values[i]
            if key == Array("title".utf16) {
                // Mermaid's `if (parsed.title)`: a truthy scalar, as text.
                if v.kind != ConfigValue.map && v.kind != ConfigValue.list && v.truthy() { title = utf16String(v.text) }
            } else if key == Array("config".utf16) {
                if v.kind == ConfigValue.map {
                    sanitize(v, false, false)
                    readConfig(v, false, false)
                }
            }
        }
        return true
    }

    /// Where the line break before the line at `lineStart` begins.
    private func lineBreakStart(_ lineStart: Int) -> Int {
        var b = lineStart - 1
        if b > 0 && c(b) == ch("\n") && c(b - 1) == ch("\r") { b -= 1 }
        return b
    }

    /// `%%{init: …}%%` and `%%{initialize: …}%%`: JSON, read once all are known (one bad one drops them all, as in Mermaid).
    private func readDirectives() {
        var inits: [ConfigValue] = []
        var broken = false
        var initCount = 0
        for d in src.directives where d.count == 7 {
            let start = d[0]
            let end = d[1]
            let type = slice(d[2], d[3])
            // Mermaid's `JSON.parse(match[4].trim())`.
            var p = d[5]
            var argsEnd = d[6]
            while p < argsEnd && CharClasses.isJsSpace(c(p)) { p += 1 }
            while argsEnd > p && CharClasses.isJsSpace(c(argsEnd - 1)) { argsEnd -= 1 }
            if !isInit(type) {
                problems.append(Problem(
                    code: .ignoredConfig, severity: .info, message: "The '%%{" + utf16String(type) + "}%%' directive is ignored", start: start, end: end
                ))
                continue
            }
            initCount += 1
            if d[4] != FlowSource.argsBody || p >= argsEnd { continue }
            let reader = JsonConfigReader(source, p, argsEnd)
            guard let value = reader.read() else {
                broken = true
                problems.append(Problem(
                    code: .ignoredConfig, severity: .info,
                    message: "The directive is not valid JSON, so Mermaid ignores every init directive", start: start, end: end
                ))
                continue
            }
            if value.kind == ConfigValue.map { inits.append(value) }
        }
        if broken { return }
        // With two or more, Mermaid's detectInit sanitizes each before it moves `config` to `flowchart`,
        // so `config` (not a config key) is dropped; one directive keeps it.
        let single = initCount < 2
        for v in inits {
            sanitize(v, true, !single)
            readConfig(v, true, single)
        }
    }

    /// Mermaid's detectInit: a directive type that matches `init\b` or `initialize\b` anywhere.
    private func isInit(_ type: [UInt16]) -> Bool {
        var i = FlowSource.indexOf(type, "init", 0)
        while i >= 0 {
            let after = i + 4
            if after >= type.count || !CharClasses.isWord(unit(type, after)) { return true }
            if FlowSource.startsWith(type, "initialize", i) && (i + 10 >= type.count || !CharClasses.isWord(unit(type, i + 10))) { return true }
            i = FlowSource.indexOf(type, "init", i + 1)
        }
        return false
    }

    private func isKey(_ key: [UInt16], _ name: String) -> Bool { key == Array(name.utf16) }

    /// Mermaid's sanitizeDirective on one config object, which it runs on the frontmatter and directive
    /// config merged (and on each directive first when there are two or more): every key that starts with
    /// `__`, holds `proto` or `constr`, or is not one of Mermaid's config keys is dropped, at any depth
    /// (an `MF2008` info). Dictionary objects (`nodeColors`, `filenameIcons`, `extensionIcons`) are left
    /// alone: merfolk reads none of them. A directive's top-level `config` is kept when it is the only init
    /// directive (`inDirective` and not `multi`), as Mermaid moves it to `flowchart` before it sanitizes,
    /// and dropped when there are more. Null values are handled where they are read, and
    /// `themeVariables` strings by `sanitizedTheme`. Iterative.
    private func sanitize(_ root: ConfigValue, _ inDirective: Bool, _ multi: Bool) {
        var stack: [ConfigValue] = [root]
        var paths: [[UInt16]] = [[]]
        while let map = stack.popLast() {
            let path = paths.popLast() ?? []
            var keys: [[UInt16]] = []
            var values: [ConfigValue] = []
            var keyStarts: [Int] = []
            var keyEnds: [Int] = []
            for i in 0..<map.keys.count where i < map.values.count {
                let key = map.keys[i]
                let v = map.values[i]
                let name = path + key
                let known = !FlowSource.startsWith(key, "__", 0) && FlowSource.indexOf(key, "proto", 0) < 0 &&
                    FlowSource.indexOf(key, "constr", 0) < 0 && MermaidTables.isConfigKey(utf16String(key))
                let movedConfig = inDirective && path.isEmpty && isKey(key, "config")
                if !known && !(movedConfig && !multi) {
                    let why = movedConfig ? "with more than one init directive, Mermaid drops it" : "Mermaid does not know it"
                    problems.append(Problem(
                        code: .ignoredConfig, severity: .info, message: "The config key '\(utf16String(name))' is ignored: \(why)",
                        start: map.keyStarts.checkedValue(i), end: map.keyEnds.checkedValue(i)
                    ))
                    continue
                }
                keys.append(key)
                values.append(v)
                keyStarts.append(map.keyStarts.checkedValue(i))
                keyEnds.append(map.keyEnds.checkedValue(i))
                if v.kind == ConfigValue.map && !isKey(key, "nodeColors") && !isKey(key, "filenameIcons") && !isKey(key, "extensionIcons") {
                    stack.append(v)
                    paths.append(name + [ch(".")])
                }
            }
            map.keys = keys
            map.values = values
            map.keyStarts = keyStarts
            map.keyEnds = keyEnds
        }
    }

    /// One config object: frontmatter `config:` or a directive's (whose `config` key is the flowchart's,
    /// when it is the only init directive). With `clearOnNull` (the only init directive) a null value
    /// clears what the frontmatter set, as Mermaid's merge of the two does before sanitizeDirective
    /// drops the null; otherwise a null is dropped and changes nothing.
    private func readConfig(_ map: ConfigValue, _ directive: Bool, _ clearOnNull: Bool) {
        // A directive's `config` replaces its `flowchart` (Mermaid's detectInit moves it there).
        var flowchartIndex = -1
        for i in 0..<map.keys.count where isKey(map.keys[i], "flowchart") {
            flowchartIndex = i
        }
        if directive {
            for i in 0..<map.keys.count where isKey(map.keys[i], "config") {
                flowchartIndex = i
            }
        }
        for i in 0..<map.keys.count where i < map.values.count {
            let key = map.keys[i]
            let v = map.values[i]
            let ks = map.keyStarts.checkedValue(i)
            let ke = map.keyEnds.checkedValue(i)
            if isKey(key, "themeVariables") {
                if v.kind == ConfigValue.map { readThemeVariables(v, clearOnNull) }
                if v.kind == ConfigValue.null && clearOnNull { clearTheme([]) }
                continue
            }
            if isKey(key, "flowchart") || (directive && isKey(key, "config")) {
                if i == flowchartIndex && v.kind == ConfigValue.map { readFlowchart(v, clearOnNull) }
                if i == flowchartIndex && v.kind == ConfigValue.null && clearOnNull { clearFlowchart() }
                continue
            }
            if v.kind == ConfigValue.null {
                if isKey(key, "markdownAutoWrap") && clearOnNull { markdownAutoWrap = true }
                continue
            }
            if isKey(key, "markdownAutoWrap") {
                markdownAutoWrap = !(v.kind == ConfigValue.bool && v.text == Array("false".utf16))
                continue
            }
            // Other diagram types' settings (`sequence`, `gantt`, …) do not apply to a flowchart.
            if v.kind == ConfigValue.map && !isKey(key, "elk") { continue }
            problems.append(Problem(code: .ignoredConfig, severity: .info, message: ignoredMessage(utf16String(key)), start: ks, end: ke))
        }
    }

    private func clearFlowchart() {
        curve = nil
        nodeSpacing = nil
        rankSpacing = nil
        wrappingWidth = nil
        inheritDir = false
    }

    private func ignoredMessage(_ key: String) -> String {
        let why: String
        switch key {
        case "theme", "look", "handDrawnSeed": why = "merfolk draws one look, in light or dark"
        case "darkMode": why = "the colour scheme comes from the system or the host"
        case "layout", "elk": why = "merfolk lays out every flowchart itself"
        case "htmlLabels": why = "merfolk draws its own labels"
        case "fontFamily", "fontSize", "altFontFamily": why = "the host sets the font"
        case "themeCSS": why = "merfolk draws without CSS"
        case "securityLevel", "secure", "maxTextSize", "maxEdges", "startOnLoad": why = "only the host may set it"
        default: why = "merfolk does not use it"
        }
        return "The config key '\(key)' is ignored: \(why)"
    }

    private func readFlowchart(_ map: ConfigValue, _ clearOnNull: Bool) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                switch key {
                case "curve": curve = nil
                case "nodeSpacing": nodeSpacing = nil
                case "rankSpacing": rankSpacing = nil
                case "wrappingWidth": wrappingWidth = nil
                case "inheritDir": inheritDir = false
                default: break
                }
                continue
            }
            switch key {
            case "curve":
                if v.kind == ConfigValue.string {
                    let name = utf16String(v.text)
                    curve = name
                    if !FlowConfig.drawnCurves.contains(where: { $0.utf16.elementsEqual(v.text) }) {
                        problems.append(Problem(code: .ignoredConfig, severity: .info, message: ConfigReader.curveMessage(name), start: v.start, end: v.end))
                    }
                }
            case "nodeSpacing":
                if let d = number(v) { nodeSpacing = d }
            case "rankSpacing":
                if let d = number(v) { rankSpacing = d }
            case "wrappingWidth":
                if let d = number(v) { wrappingWidth = d }
            case "inheritDir":
                inheritDir = v.truthy()
            default:
                problems.append(Problem(
                    code: .ignoredConfig, severity: .info, message: "The config key 'flowchart.\(key)' is ignored: merfolk does not use it",
                    start: map.keyStarts.checkedValue(i), end: map.keyEnds.checkedValue(i)
                ))
            }
        }
    }

    /// A positive finite number, or nil. Mermaid's spacings and widths are numbers.
    private func number(_ v: ConfigValue) -> Double? {
        if v.kind != ConfigValue.number { return nil }
        guard let d = Double(utf16String(v.text)) else { return nil }
        if d.isNaN || d.isInfinite || d < 0.0 || d > LayoutValidation.maxSize { return nil }
        return d
    }

    /// `themeVariables`: each member, an object's members as `object.member` and an array's items as
    /// `name[i]` (one level, as the resolver takes them); deeper values are left out. A string member is
    /// as Mermaid's sanitizeDirective leaves it (`sanitizedTheme`). A null clears the member (and an
    /// object's members) when `clearOnNull`, and is dropped otherwise.
    private func readThemeVariables(_ map: ConfigValue, _ clearOnNull: Bool) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = map.keys[i]
            let v = map.values[i]
            switch v.kind {
            case ConfigValue.map:
                for k in 0..<v.keys.count where k < v.values.count {
                    let m = v.values[k]
                    if m.kind == ConfigValue.null && clearOnNull { clearTheme(key + [ch(".")] + v.keys[k]) }
                    if m.kind != ConfigValue.map && m.kind != ConfigValue.list && m.kind != ConfigValue.null {
                        addTheme(key + [ch(".")] + v.keys[k], m, m.text)
                    }
                }
            case ConfigValue.list:
                for k in 0..<v.values.count {
                    let m = v.values[k]
                    if m.kind != ConfigValue.map && m.kind != ConfigValue.list && m.kind != ConfigValue.null {
                        addTheme(key + Array("[\(k)]".utf16), m, m.text)
                    }
                }
            case ConfigValue.null:
                if clearOnNull { clearTheme(key) }
            case ConfigValue.string:
                addTheme(key, v, ConfigReader.sanitizedTheme(v.text))
            default:
                addTheme(key, v, v.text)
            }
        }
    }

    private func addTheme(_ name: [UInt16], _ v: ConfigValue, _ value: [UInt16]) {
        for i in 0..<themeNames.count where themeNames[i] == name {
            themeValues[i] = value
            themeStarts[i] = v.start
            themeEnds[i] = v.end
            return
        }
        themeNames.append(name)
        themeValues.append(value)
        themeStarts.append(v.start)
        themeEnds.append(v.end)
    }

    /// Removes the theme variable `name` and its members (`name.x`, `name[i]`); every one when `name` is empty.
    private func clearTheme(_ name: [UInt16]) {
        var names: [[UInt16]] = []
        var values: [[UInt16]] = []
        var starts: [Int] = []
        var ends: [Int] = []
        for i in 0..<themeNames.count where i < themeValues.count {
            let n = themeNames[i]
            let gone = name.isEmpty || n == name || FlowSource.startsWith(n, name + [ch(".")], 0) || FlowSource.startsWith(n, name + [ch("[")], 0)
            if gone { continue }
            names.append(n)
            values.append(themeValues[i])
            starts.append(themeStarts.checkedValue(i))
            ends.append(themeEnds.checkedValue(i))
        }
        themeNames = names
        themeValues = values
        themeStarts = starts
        themeEnds = ends
    }

    /// A `themeVariables` string as Mermaid's sanitizeDirective leaves it: unchanged when it matches
    /// `/^[\d "#%(),.;A-Za-z]+$/`, else empty.
    static func sanitizedTheme(_ value: [UInt16]) -> [UInt16] {
        if value.isEmpty { return value }
        for c in value {
            let ok = (c >= ch("0") && c <= ch("9")) || (c >= ch("a") && c <= ch("z")) || (c >= ch("A") && c <= ch("Z")) ||
                c == ch(" ") || c == ch("\"") || c == ch("#") || c == ch("%") || c == ch("(") || c == ch(")") || c == ch(",") ||
                c == ch(".") || c == ch(";")
            if !ok { return [] }
        }
        return value
    }

    static func curveMessage(_ name: String) -> String { "The curve '\(name)' is drawn as merfolk's default curve" }
}

extension Array where Element == Int {
    /// `self[i]`, or 0 out of range.
    func checkedValue(_ i: Int) -> Int { i >= 0 && i < count ? self[i] : 0 }
}
