// Source configuration: YAML frontmatter and `%%{init: …}%%` directives, read as Mermaid 12.2.0 reads
// them (js-yaml's JSON schema for the frontmatter, JSON.parse for directives), and the settings merfolk
// takes from them: the reader every family uses (`ConfigReader`, the JSON and YAML readers and the
// `ConfigSection` each family reads its own object with), and the flowchart's settings (`FlowConfig`,
// preview API, so it keeps its name). Port changes line by line to ConfigReader.kt. No recursion on
// input depth: both readers keep an explicit stack. Text is UTF-16 code units, so every offset is a
// UTF-16 offset.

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

/// What reading a source's configuration costs (docs/design/2026-12-01-render-limits.md): the text of
/// its frontmatter and of each directive, a unit per `TextCharge.units` UTF-16 units before it is read,
/// as a statement's (`ParseContext.step`); and a unit per item read (a JSON value, a YAML line or flow
/// entry, a theme variable kept), charged and checked every `checkItems` items, so a list or map of
/// thousands of items in one statement is paid for as it is read. `charge` is the parse's; once it has
/// said stop, every charge is false and the readers stop.
final class ConfigCharge {
    /// Items read between two checks.
    static let checkItems = 64

    /// For a reader no parse charges.
    static var none: ConfigCharge { ConfigCharge { _ in true } }

    private let charge: (Int) -> Bool

    /// The parse's Control said stop.
    private(set) var stopped = false

    private var items = 0

    init(_ charge: @escaping (Int) -> Bool) {
        self.charge = charge
    }

    /// Charges `length` UTF-16 units of text about to be read; false once stopped.
    func text(_ length: Int) -> Bool { units(length / TextCharge.units) }

    /// Counts one item read: a check, charged `checkItems` units, every `checkItems` items; false once stopped.
    func item() -> Bool {
        if stopped { return false }
        items += 1
        if items % Self.checkItems != 0 { return true }
        return units(Self.checkItems)
    }

    private func units(_ n: Int) -> Bool {
        if stopped { return false }
        if !charge(n) { stopped = true }
        return !stopped
    }
}

/// JSON.parse over `[begin, end)` of `s`, with `'` read as `"` (Mermaid replaces every single quote in
/// the text before it parses a directive). Iterative. `problem` is set when the text is not JSON. Each
/// value is an item of `charge`'s: when it says stop, reading ends with no value.
final class JsonConfigReader {
    private let s: [UInt16]
    private let begin: Int
    private let end: Int
    private let charge: ConfigCharge
    private var pos: Int
    private(set) var problem: ConfigProblem?

    init(_ s: [UInt16], _ begin: Int, _ end: Int, _ charge: ConfigCharge = .none) {
        self.s = s
        self.begin = begin
        self.end = end
        self.charge = charge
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
                    if !charge.item() { return nil }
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
            if !charge.item() { return nil }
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
/// double-quoted scalars (quoted ones over several lines too), and comments. `problem` is set for what
/// js-yaml rejects (so Mermaid rejects the source); `unsupported` for what js-yaml reads but merfolk does
/// not yet (anchors, aliases, tags, block scalars, multi-line plain scalars, complex keys). Iterative.
///
/// `begin` to `end` are the lines between the fences; `indent` is the fence's indent, which is cut from
/// each line that starts with it (as Mermaid does before js-yaml reads it).
final class YamlConfigReader {
    private let s: [UInt16]
    private let begin: Int
    private let end: Int
    private let indent: [UInt16]
    private let charge: ConfigCharge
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

    /// Each map's keys so far, by the map, for js-yaml's "duplicated mapping key" (a comparison with
    /// every earlier key, at every key, was quadratic in their number). The map is held with its keys,
    /// so its identifier is not reused while the reader runs.
    private var keySets: [ObjectIdentifier: (map: ConfigValue, keys: Set<[UInt16]>)] = [:] // lookup only, never iterated

    private func hasKey(_ map: ConfigValue, _ key: [UInt16]) -> Bool { keySets[ObjectIdentifier(map)]?.keys.contains(key) == true }

    private func addKey(_ map: ConfigValue, _ key: [UInt16]) {
        map.keys.append(key)
        let id = ObjectIdentifier(map)
        if keySets[id] == nil { keySets[id] = (map, []) }
        keySets[id]?.keys.insert(key)
    }

    private var lastPending: Pending?
    private var lastNextLine = 0

    init(_ s: [UInt16], _ begin: Int, _ end: Int, _ indent: [UInt16], _ charge: ConfigCharge = .none) {
        self.s = s
        self.begin = begin
        self.end = end
        self.indent = indent
        self.charge = charge
        var i = begin
        while i <= end {
            var j = i
            while j < end && unit(s, j) != ch("\n") && unit(s, j) != ch("\r") { j += 1 }
            var start = i
            if !indent.isEmpty && MermaidSource.startsWith(s, indent, i) && i + indent.count <= j { start = i + indent.count }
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
                // A tab before any content: js-yaml takes no tabs in the indentation of a block
                // collection's entries, but a document that is one scalar may start after one.
                var q = p
                while q < le && isSpace(c(q)) { q += 1 }
                if q < le && c(q) != ch("#") {
                    let item = c(q) == ch("-") && (q + 1 >= le || isSpace(c(q + 1)))
                    if root == nil && !item && entryColon(q, le) < 0 { return scalarDocument(q, line) }
                    return fail(p, "tab characters must not be used in indentation")
                }
            }
            if p >= le || c(p) == ch("#") || isBlank(p, le) {
                line += 1
                continue
            }
            // A line with content is an item of `charge`'s (a block entry, or a flow collection's start).
            if !charge.item() { return nil }
            if isDocumentEnd(ls, le) {
                // `...` ends the document; anything after it is a second document, which Mermaid rejects.
                if !restIsComment(ls + 3, le) || !restIsBlank(line + 1) { return fail(p, "expected a single document in the stream, but found more") }
                break
            }
            let column = p - ls
            let isItem = c(p) == ch("-") && (p + 1 >= le || isSpace(c(p + 1)))
            if let pend = pending {
                pending = nil
                if column > pend.column && !isItem && entryColon(p, le) < 0 && c(p) != ch("?") {
                    // The value is a scalar (or a flow collection) on the next line, more indented.
                    let context = pend.parent.kind == ConfigValue.list ? YamlConfigReader.inSequence : YamlConfigReader.inMapping
                    guard let v = value(p, le, line, context, pend.column + 1) else { return nil }
                    attach(pend.parent, pend.key, pend.keyStart, pend.keyEnd, v)
                    line = lastNextLine
                    continue
                }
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
                    guard let doc = value(p, le, line, YamlConfigReader.inDocument, column) else { return nil }
                    if !restIsBlank(lastNextLine) { return fail(p, YamlConfigReader.endOfStream) }
                    return doc.kind == ConfigValue.map ? doc : ConfigValue(ConfigValue.null, "null", p, p)
                }
                if !isItem && entryColon(p, le) < 0 {
                    // A document that is one scalar: not an object, so Mermaid reads no metadata.
                    return scalarDocument(p, line)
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
                    guard let r = value(q, le, line, YamlConfigReader.inSequence, column + 1) else { return nil }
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

    /// A document that is a lone scalar from `p` on `line`: checks that it reads as js-yaml reads it, and
    /// gives no map. A plain scalar runs on over the following lines (any indent) until a comment, and a
    /// `: ` on one of them ends it with text left over, which js-yaml rejects; after a comment, or a
    /// quoted scalar, nothing but blank and comment lines may follow.
    private func scalarDocument(_ p: Int, _ line: Int) -> ConfigValue? {
        let d = c(p)
        if d == ch("&") || d == ch("*") || d == ch("!") || d == ch("|") || d == ch(">") {
            return notSupported(p, "anchors, aliases, tags and block scalars")
        }
        if d == ch("?") && (p + 1 >= lineEnd(line) || isSpace(c(p + 1))) { return notSupported(p, "complex keys") }
        if d == ch(",") || d == ch("]") || d == ch("}") || d == ch("@") || d == ch("`") || d == ch("%") {
            return fail(p, YamlConfigReader.endOfStream)
        }
        if d == ch("[") || d == ch("{") || d == ch("\"") || d == ch("'") {
            guard value(p, lineEnd(line), line, YamlConfigReader.inDocument, spaces(lineStart(line), lineEnd(line))) != nil else { return nil }
            if !restIsBlank(lastNextLine) { return fail(p, YamlConfigReader.endOfStream) }
            return ConfigValue(ConfigValue.null, "null", p, p)
        }
        // A plain scalar: this line to a comment, then continuation lines indented at least as far
        // (in spaces) as this one.
        let indent = spaces(lineStart(line), lineEnd(line))
        var ended = plainStop(p + 1, lineEnd(line)) >= 0
        var l = line + 1
        while l < lineStarts.count {
            let ls = lineStart(l)
            let le = lineEnd(l)
            var q = ls
            while q < le && isSpace(c(q)) { q += 1 }
            if q >= le {
                l += 1
                continue
            }
            if c(q) == ch("#") {
                ended = true
                l += 1
                continue
            }
            if isDocumentEnd(ls, le) {
                if !restIsComment(ls + 3, le) || !restIsBlank(l + 1) { return fail(q, "expected a single document in the stream, but found more") }
                break
            }
            if ended || spaces(ls, le) < indent { return fail(q, YamlConfigReader.endOfStream) }
            let stop = plainStop(q, le)
            if stop >= 0 && c(stop) == ch(":") { return fail(stop, YamlConfigReader.endOfStream) }
            ended = stop >= 0
            l += 1
        }
        return ConfigValue(ConfigValue.null, "null", p, p)
    }

    /// Whether the line from `ls` is js-yaml's document end marker: `...` and then white space or the line end.
    private func isDocumentEnd(_ ls: Int, _ le: Int) -> Bool {
        MermaidSource.startsWith(s, "...", ls) && ls + 3 <= le && (ls + 3 == le || isSpace(c(ls + 3)))
    }

    /// The leading spaces (not tabs) of the line from `ls`, as js-yaml counts a line's indent.
    private func spaces(_ ls: Int, _ le: Int) -> Int {
        var q = ls
        while q < le && c(q) == ch(" ") { q += 1 }
        return q - ls
    }

    /// Where a block plain scalar's text from `p` stops on this line, as js-yaml's readPlainScalar reads
    /// it: at a `:` before white space or the line end, or a `#` after white space; -1 if it runs to the end.
    private func plainStop(_ p: Int, _ le: Int) -> Int {
        var q = p
        while q < le {
            let d = c(q)
            if d == ch(":") && (q + 1 >= le || isSpace(c(q + 1))) { return q }
            if d == ch("#") && q > 0 && isSpace(c(q - 1)) { return q }
            q += 1
        }
        return -1
    }

    /// Whether the lines from `line` on are blank or comments.
    private func restIsBlank(_ line: Int) -> Bool {
        var l = line
        while l < lineStarts.count {
            var q = lineStart(l)
            let le = lineEnd(l)
            while q < le && isSpace(c(q)) { q += 1 }
            if q < le && c(q) != ch("#") { return false }
            l += 1
        }
        return true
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
        if d == ch(":") && (p + 1 >= le || isSpace(c(p + 1))) {
            fail(p, "incomplete explicit mapping pair; a key node is missed")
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
            // A plain key is typed as a value is, and stored as JavaScript prints it.
            key = keyString(plain(slice(p, e), p, e))
            keyEnd = e
        }
        if hasKey(map, key) {
            fail(p, "duplicated mapping key")
            return -1
        }
        var q = colon + 1
        while q < le && isSpace(c(q)) { q += 1 }
        if q >= le || c(q) == ch("#") {
            lastPending = Pending(parent: map, column: column, key: key, keyStart: p, keyEnd: keyEnd, at: q)
            return YamlConfigReader.pendingValue
        }
        guard let v = value(q, le, line, YamlConfigReader.inMapping, column + 1) else { return -1 }
        attach(map, key, p, keyEnd, v)
        return 0
    }

    private func attach(_ parent: ConfigValue, _ key: [UInt16], _ keyStart: Int, _ keyEnd: Int, _ value: ConfigValue) {
        if parent.kind == ConfigValue.map {
            addKey(parent, key)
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

    /// A value that starts at `p` on `line`, as a mapping value, a sequence entry or the document
    /// (`context`: `inMapping`, `inSequence`, `inDocument`). A flow collection's plain scalars run on
    /// over lines indented at least `flowIndent` spaces. Sets `lastNextLine` (a flow collection can run
    /// on).
    private func value(_ p: Int, _ le: Int, _ line: Int, _ context: Int, _ flowIndent: Int) -> ConfigValue? {
        lastNextLine = line + 1
        let d = c(p)
        if d == ch("&") || d == ch("*") || d == ch("!") { return notSupported(p, "anchors, aliases and tags") }
        if d == ch("|") || d == ch(">") { return notSupported(p, "block scalars") }
        if d == ch("@") || d == ch("`") || d == ch("%") || d == ch(",") || d == ch("]") || d == ch("}") {
            return fail(p, "a plain scalar cannot start with '\(utf16String([d]))'")
        }
        if d == ch("?") && (p + 1 >= le || isSpace(c(p + 1))) {
            // An explicit key: a sequence entry can be a complex-key mapping, a mapping value cannot.
            return context != YamlConfigReader.inMapping ? notSupported(p, "complex keys") : fail(p, "bad indentation of a mapping entry")
        }
        if d == ch("[") || d == ch("{") { return flow(p, line, context != YamlConfigReader.inMapping, flowIndent) }
        if d == ch("\"") || d == ch("'") {
            guard let text = quotedScalar(p, line) else { return nil }
            let l = quotedLine
            let qe = quotedClose
            if !restIsComment(qe, lineEnd(l)) {
                if l == line { return fail(qe, "unexpected text after a quoted scalar") }
                if context == YamlConfigReader.inDocument { return fail(qe, YamlConfigReader.endOfStream) }
                // Over several lines, js-yaml goes on after the closing quote as after a key on that line:
                // text indented past the entries is bad indentation; anything else may be read as more
                // entries (`a: "x` newline `y" b: 1` is two), which this reader does not follow.
                if spaces(lineStart(l), lineEnd(l)) >= flowIndent {
                    return fail(qe, context == YamlConfigReader.inSequence ? "bad indentation of a sequence entry" : "bad indentation of a mapping entry")
                }
                return notSupported(qe, "text after a quoted scalar over several lines")
            }
            lastNextLine = l + 1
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

    /// Whether the rest of the line from `q0` is white space or a comment (after a quoted scalar or a flow collection a `#` needs no space before it).
    private func restIsComment(_ q0: Int, _ le: Int) -> Bool {
        var q = q0
        while q < le && isSpace(c(q)) { q += 1 }
        return q >= le || c(q) == ch("#")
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
            guard let next = escape(q, qe - 1, &out) else { return nil }
            q = next
        }
        return out
    }

    // Where `quotedScalar`'s closing quote is: its line, and the index after it.
    private var quotedLine = 0
    private var quotedClose = 0

    /// The quoted scalar from `p` on `line`, which may run over several lines, as js-yaml 4.3's
    /// readSingleQuotedScalar and readDoubleQuotedScalar read it (Mermaid 12.2.0 bundles js-yaml 4.3.0):
    /// at a line break the line's trailing spaces and tabs are dropped, and the break, any blank lines
    /// after it and the next line's leading white space fold to one space, or to a line break per blank
    /// line; a `\` at a line's end (double quotes) drops the break and the white space after it with no
    /// space; `''` is `'` and every escape is read as in `unquote`. Lines may be indented less than the
    /// entry (js-yaml only warns). `---` or `...` then white space or the line end at the start of a
    /// line, and a missing closing quote, are js-yaml's errors. Sets `quotedLine` and `quotedClose`.
    private func quotedScalar(_ p: Int, _ line: Int) -> [UInt16]? {
        let quote = c(p)
        var out: [UInt16] = []
        var l = line
        var le = lineEnd(l)
        var q = p + 1
        var captureStart = q
        var captureEnd = q
        let kind = quote == ch("\"") ? "double" : "single"
        while true {
            if q >= le {
                // A line break: the line to its last character that is not white space, then fold.
                out.append(contentsOf: slice(captureStart, captureEnd))
                var breaks = 0
                while true {
                    if l + 1 >= lineStarts.count {
                        fail(min(le, end), "unexpected end of the stream within a \(kind) quoted scalar")
                        return nil
                    }
                    l += 1
                    breaks += 1
                    le = lineEnd(l)
                    q = lineStart(l)
                    while q < le && isSpace(c(q)) { q += 1 }
                    if q < le { break }
                }
                if breaks == 1 {
                    out.append(ch(" "))
                } else {
                    for _ in 1..<breaks { out.append(ch("\n")) }
                }
                captureStart = q
                captureEnd = q
                continue
            }
            let d = c(q)
            if d == quote {
                if quote == ch("'") && q + 1 < le && c(q + 1) == ch("'") {
                    out.append(contentsOf: slice(captureStart, q))
                    out.append(ch("'"))
                    q += 2
                    captureStart = q
                    captureEnd = q
                    continue
                }
                out.append(contentsOf: slice(captureStart, q))
                quotedLine = l
                quotedClose = q + 1
                return out
            }
            if quote == ch("\"") && d == ch("\\") {
                out.append(contentsOf: slice(captureStart, q))
                if q + 1 >= le {
                    // An escaped line break: the break, blank lines and leading white space go, with no space.
                    while true {
                        if l + 1 >= lineStarts.count {
                            fail(min(le, end), "unexpected end of the stream within a double quoted scalar")
                            return nil
                        }
                        l += 1
                        le = lineEnd(l)
                        q = lineStart(l)
                        while q < le && isSpace(c(q)) { q += 1 }
                        if q < le { break }
                    }
                } else {
                    guard let next = escape(q, le, &out) else { return nil }
                    q = next
                }
                captureStart = q
                captureEnd = q
                continue
            }
            if q == lineStart(l) && (d == ch("-") || d == ch(".")) && q + 2 < le && c(q + 1) == d && c(q + 2) == d &&
                (q + 3 >= le || isSpace(c(q + 3)))
            {
                fail(q, "unexpected end of the document within a \(kind) quoted scalar")
                return nil
            }
            q += 1
            if !isSpace(d) { captureEnd = q }
        }
    }

    /// The escape whose `\` is at `q` in a double-quoted scalar, appended to `out`; `limit` is where the
    /// text it may read ends. The index after it, or nil on a problem.
    private func escape(_ q: Int, _ limit: Int, _ out: inout [UInt16]) -> Int? {
        let e: UInt16 = q + 1 < limit ? c(q + 1) : 0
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
        if width == 0 { return q + 2 }
        var v = 0
        for k in 0..<width {
            let h = q + 2 + k < limit ? JsonConfigReader.hexValue(c(q + 2 + k)) : -1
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
        return q + 2 + width
    }

    /// One open flow collection: what js-yaml's readFlowCollection holds while it reads entries.
    private final class FlowFrame {
        let value: ConfigValue
        var readNext = true
        var explicit = false
        var entryLine = 0
        var keyStart = 0
        var phase = YamlConfigReader.beforeEntry
        var key: ConfigValue?

        init(_ value: ConfigValue) { self.value = value }
    }

    // The flow reader's position: a line and an offset on it.
    private var fl = 0
    private var fq = 0

    /// js-yaml's skipSeparationSpace with comments, inside a flow collection: white space, comments and line breaks.
    private func flowSkip() {
        while true {
            if fq >= lineEnd(fl) {
                if fl + 1 >= lineStarts.count { return }
                fl += 1
                fq = lineStart(fl)
                continue
            }
            let d = c(fq)
            if isSpace(d) {
                fq += 1
                continue
            }
            if d == ch("#") {
                fq = lineEnd(fl)
                continue
            }
            return
        }
    }

    private func atFlowEnd() -> Bool { fl >= lineStarts.count - 1 && fq >= lineEnd(fl) }

    private func flowChar() -> UInt16 { fq < lineEnd(fl) ? c(fq) : ch("\n") }

    private func isFlowIndicator(_ d: UInt16) -> Bool { d == ch(",") || d == ch("[") || d == ch("]") || d == ch("{") || d == ch("}") }

    /// Whether offset `q` on the flow reader's line is white space or the line end.
    private func isWsOrEol(_ q: Int) -> Bool { q >= lineEnd(fl) || isSpace(c(q)) }

    /// A flow collection from `p` on `line`, which may run over several lines, as js-yaml's
    /// readFlowCollection reads it (iteratively): entries separated by commas (a trailing one allowed),
    /// `key: value` pairs (in a sequence too), `? ` explicit keys, empty keys and values as null, plain
    /// scalars that run on over lines indented at least `flowIndent` spaces, and comments between
    /// entries. Sets `lastNextLine`. When `mayBeKey` (a sequence entry or the document), a `: ` after it
    /// makes it a mapping key.
    private func flow(_ p: Int, _ line: Int, _ mayBeKey: Bool, _ flowIndent: Int) -> ConfigValue? {
        var stack: [FlowFrame] = []
        fl = line
        fq = p
        var result: ConfigValue?
        // A node that has just been read (nil: no content), for the frame on top.
        var node: ConfigValue?
        var haveNode = false
        var readNode = true
        while result == nil {
            if readNode {
                // A node at the position: a nested collection, or a scalar.
                readNode = false
                let d = flowChar()
                if d == ch("&") || d == ch("*") || d == ch("!") { return notSupported(fq, "anchors, aliases and tags") }
                if d == ch("[") || d == ch("{") {
                    stack.append(FlowFrame(ConfigValue(d == ch("[") ? ConfigValue.list : ConfigValue.map, [], fq, fq + 1)))
                    fq += 1
                    continue
                }
                node = flowScalar(flowIndent)
                if problem != nil || unsupported != nil { return nil }
                haveNode = true
            }
            guard let top = stack.last else { return fail(fq, "unexpected text in a flow collection") }
            if haveNode {
                haveNode = false
                if top.phase == YamlConfigReader.keyNode {
                    top.key = node
                    top.phase = YamlConfigReader.afterKey
                } else {
                    if !flowStore(top, top.key, node, true) { return nil }
                    top.phase = YamlConfigReader.afterEntry
                }
                continue
            }
            flowSkip()
            switch top.phase {
            case YamlConfigReader.beforeEntry:
                if atFlowEnd() { return fail(min(fq, end), "unexpected end of the stream within a flow collection") }
                let d = flowChar()
                let terminator = top.value.kind == ConfigValue.list ? ch("]") : ch("}")
                if d == terminator {
                    fq += 1
                    top.value.end = fq
                    stack.removeLast()
                    if stack.isEmpty {
                        result = top.value
                    } else {
                        node = top.value
                        haveNode = true
                    }
                    continue
                }
                if !top.readNext { return fail(fq, "missed comma between flow collection entries") }
                if d == ch(",") { return fail(fq, "expected the node content, but found ','") }
                top.explicit = false
                top.key = nil
                if d == ch("?") && isWsOrEol(fq + 1) {
                    top.explicit = true
                    fq += 1
                    flowSkip()
                }
                top.entryLine = fl
                top.keyStart = fq
                top.phase = YamlConfigReader.keyNode
                readNode = true
            case YamlConfigReader.afterKey:
                // A `:` on the key's line (or after `? `) makes a pair.
                if (top.explicit || fl == top.entryLine) && flowChar() == ch(":") {
                    fq += 1
                    flowSkip()
                    top.phase = YamlConfigReader.valueNode
                    readNode = true
                } else {
                    if !flowStore(top, top.key, nil, top.explicit) { return nil }
                    top.phase = YamlConfigReader.afterEntry
                }
            default:
                if flowChar() == ch(",") {
                    top.readNext = true
                    fq += 1
                } else {
                    top.readNext = false
                }
                top.phase = YamlConfigReader.beforeEntry
            }
        }
        // The rest of the closing line must be empty or a comment; a `:` after it makes the collection a key.
        guard let done = result else { return nil }
        let l = fl
        let close = done.end
        var after = close
        while after < lineEnd(l) && isSpace(c(after)) { after += 1 }
        if after < lineEnd(l) && c(after) == ch(":") && (after + 1 >= lineEnd(l) || isSpace(c(after + 1))) {
            return mayBeKey ? notSupported(p, "flow collections as keys") : fail(after, "bad indentation of a mapping entry")
        }
        if !restIsComment(close, lineEnd(l)) { return fail(close, "unexpected text after a flow collection") }
        lastNextLine = l + 1
        return done
    }

    /// Stores an entry in `frame`'s collection: a pair in a map (a repeated key is js-yaml's "duplicated
    /// mapping key"), a pair in a sequence (`pair`) as a one-entry map, or a lone node. A key that is a
    /// collection is not read (js-yaml turns it into text). Returns false on a problem.
    private func flowStore(_ frame: FlowFrame, _ key: ConfigValue?, _ value: ConfigValue?, _ pair: Bool) -> Bool {
        // Each entry of a flow collection is an item of `charge`'s.
        if !charge.item() { return false }
        if frame.value.kind == ConfigValue.list && !pair {
            frame.value.values.append(key ?? ConfigValue(ConfigValue.null, "null", frame.keyStart, frame.keyStart))
            return true
        }
        if let key, key.kind == ConfigValue.map || key.kind == ConfigValue.list {
            notSupported(key.start, "flow collections as keys")
            return false
        }
        let name = key.map { keyString($0) } ?? Array("null".utf16)
        let v = value ?? ConfigValue(ConfigValue.null, "null", fq, fq)
        let target: ConfigValue
        if frame.value.kind == ConfigValue.map {
            if hasKey(frame.value, name) {
                fail(key?.start ?? frame.keyStart, "duplicated mapping key")
                return false
            }
            target = frame.value
        } else {
            target = ConfigValue(ConfigValue.map, [], frame.keyStart, fq)
            frame.value.values.append(target)
        }
        addKey(target, name)
        target.keyStarts.append(key?.start ?? frame.keyStart)
        target.keyEnds.append(key?.end ?? frame.keyStart)
        target.values.append(v)
        return true
    }

    /// A scalar in a flow collection at the position: quoted (over lines too, `quotedScalar`), or plain as js-yaml's
    /// readPlainScalar reads it in a flow: it stops at a flow indicator, a `:` before white space, the
    /// line end or a flow indicator, and a `#` after white space, and runs on over lines indented at
    /// least `flowIndent` spaces (a line break folds to a space, blank lines to line breaks). Nil when
    /// there is no content. Moves the position past it.
    private func flowScalar(_ flowIndent: Int) -> ConfigValue? {
        let le0 = lineEnd(fl)
        let d0 = flowChar()
        if d0 == ch("\"") || d0 == ch("'") {
            guard let text = quotedScalar(fq, fl) else { return nil }
            let v = ConfigValue(ConfigValue.string, text, fq, quotedClose)
            fl = quotedLine
            fq = quotedClose
            return v
        }
        if fq >= le0 || isSpace(d0) || isFlowIndicator(d0) || d0 == ch("#") || d0 == ch("|") || d0 == ch(">") || d0 == ch("%") ||
            d0 == ch("@") || d0 == ch("`") {
            return nil
        }
        if (d0 == ch("?") || d0 == ch("-")) && (isWsOrEol(fq + 1) || isFlowIndicator(c(fq + 1))) { return nil }
        let start = fq
        var out: [UInt16] = []
        var captureStart = fq
        var captureEnd = fq
        var pendingBreaks = 0
        while true {
            if fq >= lineEnd(fl) {
                // A line break: run on to the next line with content if it is indented enough.
                var l = fl + 1
                while l < lineStarts.count && isBlank(lineStart(l), lineEnd(l)) { l += 1 }
                if l >= lineStarts.count || spaces(lineStart(l), lineEnd(l)) < flowIndent {
                    fq = captureEnd
                    break
                }
                if pendingBreaks == 0 { out.append(contentsOf: slice(captureStart, captureEnd)) }
                pendingBreaks = l - fl
                fl = l
                fq = lineStart(l)
                while fq < lineEnd(fl) && isSpace(c(fq)) { fq += 1 }
                continue
            }
            let d = c(fq)
            let le = lineEnd(fl)
            if d == ch(":") && (fq + 1 >= le || isSpace(c(fq + 1)) || isFlowIndicator(c(fq + 1))) { break }
            if d == ch("#") && (fq == 0 || isSpace(c(fq - 1)) || c(fq - 1) == ch("\n") || c(fq - 1) == ch("\r")) { break }
            if isFlowIndicator(d) { break }
            if pendingBreaks > 0 {
                if pendingBreaks == 1 {
                    out.append(ch(" "))
                } else {
                    for _ in 1..<pendingBreaks { out.append(ch("\n")) }
                }
                pendingBreaks = 0
                captureStart = fq
                captureEnd = fq
            }
            fq += 1
            if !isSpace(d) { captureEnd = fq }
        }
        if pendingBreaks == 0 { out.append(contentsOf: slice(captureStart, captureEnd)) }
        if out.isEmpty { return nil }
        return plain(out, start, captureEnd)
    }

    /// A key as js-yaml stores it in an object: a scalar's text, and a decimal number without an exponent
    /// as JavaScript prints it (`+01.50` is `1.5`, `-0` is `0`); other numbers as written.
    private func keyString(_ key: ConfigValue) -> [UInt16] {
        if key.kind != ConfigValue.number { return key.text }
        let t = key.text
        var i = 0
        var negative = false
        if i < t.count && (t[i] == ch("-") || t[i] == ch("+")) {
            negative = t[i] == ch("-")
            i += 1
        }
        var whole: [UInt16] = []
        while i < t.count && CharClasses.isDigit(t[i]) {
            if !whole.isEmpty || t[i] != ch("0") { whole.append(t[i]) }
            i += 1
        }
        var fraction: [UInt16] = []
        if i < t.count && t[i] == ch(".") {
            i += 1
            while i < t.count && CharClasses.isDigit(t[i]) {
                fraction.append(t[i])
                i += 1
            }
        }
        while let last = fraction.last, last == ch("0") { fraction.removeLast() }
        if i != t.count || whole.count + fraction.count > 15 { return t }
        var out: [UInt16] = []
        if negative && (!whole.isEmpty || !fraction.isEmpty) { out.append(ch("-")) }
        out.append(contentsOf: whole.isEmpty ? [ch("0")] : whole)
        if !fraction.isEmpty {
            out.append(ch("."))
            out.append(contentsOf: fraction)
        }
        return out
    }

    /// A plain scalar's type under js-yaml's JSON schema: null, a boolean, a number, or a string.
    private func plain(_ text: [UInt16], _ start: Int, _ e: Int) -> ConfigValue {
        let t = utf16String(text)
        var radix: String? = nil
        let kind: Int
        if t == "null" || t == "Null" || t == "NULL" || t == "~" || text.isEmpty {
            kind = ConfigValue.null
        } else if t == "true" || t == "True" || t == "TRUE" || t == "false" || t == "False" || t == "FALSE" {
            kind = ConfigValue.bool
        } else if YamlConfigReader.isNumber(text) {
            kind = ConfigValue.number
        } else if let r = YamlConfigReader.radixInteger(text) {
            radix = r
            kind = ConfigValue.number
        } else {
            kind = ConfigValue.string
        }
        let value: [UInt16]
        switch kind {
        case ConfigValue.bool: value = Array((text.first == ch("t") || text.first == ch("T") ? "true" : "false").utf16)
        case ConfigValue.null: value = Array("null".utf16)
        default: value = radix.map { Array($0.utf16) } ?? text
        }
        return ConfigValue(kind, value, start, e)
    }

    static let pendingValue = 1

    static let endOfStream = "end of the stream or a document separator is expected"

    static let inMapping = 0
    static let inSequence = 1
    static let inDocument = 2

    // A flow frame's phase.
    static let beforeEntry = 0
    static let keyNode = 1
    static let afterKey = 2
    static let valueNode = 3
    static let afterEntry = 4

    /// js-yaml's other integers: an optional sign, `0b`, `0o` or `0x` (lower case), then binary, octal
    /// or hexadecimal digits, as JavaScript writes the number it reads (`0x1F` is `31`, `-0o17` is
    /// `-15`); nil for anything else, or a number too large to be finite.
    static func radixInteger(_ text: [UInt16]) -> String? {
        var i = 0
        if i < text.count && (text[i] == ch("-") || text[i] == ch("+")) { i += 1 }
        if i + 2 >= text.count || text[i] != ch("0") || (text[i + 1] != ch("b") && text[i + 1] != ch("o") && text[i + 1] != ch("x")) { return nil }
        for k in (i + 2)..<text.count where CharClasses.isJsSpace(text[k]) { return nil }
        let v = JsNumber.parse(utf16String(Array(text[i...])))
        if v.isNaN || v.isInfinite { return nil }
        return JsNumber.string(text[0] == ch("-") ? -v : v)
    }

    /// A decimal number: `[-+]? digits [. digits] [e [-+] digits]` (js-yaml's int and float, without `.inf` and `.nan`).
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

/// One diagram family's own settings in the source configuration: the `flowchart:`, `sequence:`,
/// `state:`, `class:` or `er:` object of the frontmatter `config:` and of `%%{init}%%` directives. The
/// `ConfigReader` reads what every family shares (`themeVariables`, `markdownAutoWrap`, the frontmatter
/// `title`, Mermaid's sanitizeDirective) and hands the family's object to its section. Each family has
/// its section in its own files (`FlowchartConfigSection` for flowcharts); a family that reads none of
/// its settings yet uses `IgnoredConfigSection`.
class ConfigSection {
    /// The config key of this family's settings, such as `flowchart` or `sequence`.
    var key: String { "" }

    /// Where Mermaid's detectInit moves a directive's top-level `config`: the detected diagram's id
    /// (`flowchart` for `flowchart-v2`, `sequence`, `stateDiagram`, `classDiagram`, `er`). When that is
    /// not one of Mermaid's config keys (`stateDiagram`, `classDiagram`), Mermaid drops it.
    var directiveConfigKey: String { "" }

    /// Reads this family's object `map` (already sanitized). With `clearOnNull` (the only init
    /// directive) a nil value clears what the frontmatter set; otherwise a null changes nothing.
    /// Problems go to `reader`'s `problems` (`ignored` for keys merfolk does not use).
    func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {}

    /// A null for the whole object, in the only init directive: clears what the frontmatter set.
    func clear() {}

    /// A top-level config key other than the shared ones and the family objects, such as the sequence
    /// diagram's `wrap`. True when the family reads it; otherwise the reader reports it as ignored
    /// (`MF2008`). A null value is never passed.
    func readTopLevel(_ key: String, _ value: ConfigValue, _ reader: ConfigReader) -> Bool { false }

    /// A directive that is not `init` or `initialize`, such as `%%{wrap}%%`, in source order, with its
    /// original range. True when the family reads it; otherwise the reader reports it as ignored (`MF2008`).
    func readDirective(_ type: String, _ start: Int, _ end: Int, _ reader: ConfigReader) -> Bool { false }

    /// A top-level frontmatter key other than `title` and `config`, such as the Gantt chart's
    /// `displayMode` (Mermaid's frontmatter reads `title`, `displayMode` and `config` only), after the
    /// frontmatter's `config:`. True when the family reads it; otherwise it is ignored, as in Mermaid.
    @discardableResult
    func readFrontmatterKey(_ key: String, _ value: ConfigValue, _ reader: ConfigReader) -> Bool { false }
}

/// A family that reads none of its own settings yet: each key is an `MF2008` info, as merfolk does not use it.
final class IgnoredConfigSection: ConfigSection {
    private let sectionKey: String
    private let movedKey: String

    init(_ key: String, _ directiveConfigKey: String) {
        sectionKey = key
        movedKey = directiveConfigKey
    }

    override var key: String { sectionKey }
    override var directiveConfigKey: String { movedKey }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            if map.values[i].kind == ConfigValue.null { continue }
            reader.ignored(sectionKey + "." + utf16String(map.keys[i]), map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
        }
    }
}

/// The ranges merfolk takes a config number in (`ConfigReader.clamped`), shared by the families: a font
/// size (an element style's `font-size` has the same bound), a padding, margin or gap, a stroke, and the
/// width or height of a chart, a shape or a wrapped line.
enum ConfigLimits {
    static let minFont = 1.0
    static let maxFont = 200.0
    static let maxGap = 1000.0
    static let maxStroke = 100.0
    static let maxExtent = 10000.0
}

/// The `flowchart:` settings merfolk draws with: `FlowConfig`'s, apart from `themeVariables` and `markdownAutoWrap`.
final class FlowchartConfigSection: ConfigSection {
    /// Mermaid's `nodeSpacing` and `rankSpacing`, at most: as class diagrams take them.
    private static let maxSpacing = 2000.0
    override var key: String { "flowchart" }
    override var directiveConfigKey: String { "flowchart" }

    var curve: String?
    var nodeSpacing: Double?
    var rankSpacing: Double?
    var wrappingWidth: Double?
    var inheritDir = false

    override func clear() {
        curve = nil
        nodeSpacing = nil
        rankSpacing = nil
        wrappingWidth = nil
        inheritDir = false
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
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
                        reader.add(ConfigReader.Problem(
                            code: .ignoredConfig, severity: .info, message: ConfigReader.curveMessage(name), start: v.start, end: v.end
                        ))
                    }
                }
            case "nodeSpacing":
                if let d = reader.clamped("flowchart." + key, v, 0.0, FlowchartConfigSection.maxSpacing) { nodeSpacing = d }
            case "rankSpacing":
                if let d = reader.clamped("flowchart." + key, v, 0.0, FlowchartConfigSection.maxSpacing) { rankSpacing = d }
            case "wrappingWidth":
                if let d = reader.clamped("flowchart." + key, v, 0.0, ConfigLimits.maxExtent) { wrappingWidth = d }
            case "inheritDir":
                inheritDir = v.truthy()
            default:
                reader.ignored("flowchart.\(key)", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
            }
        }
    }

    /// The flowchart's `FlowConfig`: `reader`'s shared settings with these.
    func config(_ reader: ConfigReader) -> FlowConfig {
        let variables = reader.themeVariables()
        if variables.isEmpty && curve == nil && nodeSpacing == nil && rankSpacing == nil && wrappingWidth == nil &&
            reader.markdownAutoWrap && !inheritDir {
            return .default
        }
        return FlowConfig(
            themeVariables: variables, curve: curve, nodeSpacing: nodeSpacing, rankSpacing: rankSpacing,
            wrappingWidth: wrappingWidth, markdownAutoWrap: reader.markdownAutoWrap, inheritDir: inheritDir
        )
    }
}

/// Reads a source's frontmatter and directives: the frontmatter `title`, `themeVariables`,
/// `markdownAutoWrap` and, through `section`, the diagram family's own settings; and reports what
/// merfolk ignores (`MF2008`), what Mermaid rejects (`MF1008`) and the YAML merfolk cannot read yet
/// (`MF2004`). Parsers run it through `SourceConfig.read`.
final class ConfigReader {
    struct Problem {
        let code: DiagnosticCode
        let severity: Severity
        let message: String
        let start: Int
        let end: Int
    }

    private let source: [UInt16]
    private let src: MermaidSource
    let section: ConfigSection
    private let charge: ConfigCharge
    private(set) var problems: [Problem] = []
    private(set) var title: String?

    /// `markdownAutoWrap`: false keeps Markdown labels on the lines they are written on.
    private(set) var markdownAutoWrap = true

    private var themeNames: [[UInt16]] = []
    private var themeValues: [[UInt16]] = []
    private var themeStarts: [Int] = []
    private var themeEnds: [Int] = []

    /// Each theme variable's place in `themeNames`, so a list of thousands of items is read in linear time.
    private var themeIndex: [[UInt16]: Int] = [:] // lookup only, never iterated

    init(_ source: [UInt16], _ src: MermaidSource, _ section: ConfigSection, _ charge: ConfigCharge = .none) {
        self.source = source
        self.src = src
        self.section = section
        self.charge = charge
    }

    /// Adds `problem`, for a section.
    func add(_ problem: Problem) {
        problems.append(problem)
    }

    private func c(_ i: Int) -> UInt16 { unit(source, i) }

    /// Reads everything. Returns false when the frontmatter is not YAML Mermaid reads (an `MF1008` or
    /// `MF2004` problem), or the parse's Control said stop (`ConfigCharge`: then nothing more is read).
    @discardableResult
    func read() -> Bool {
        if let fm = src.frontmatter, fm.count == 2, !readFrontmatter(fm[0], fm[1]) { return false }
        if charge.stopped { return false }
        readDirectives()
        return !charge.stopped
    }

    /// `themeVariables` as last made; nil once a variable has changed since.
    private var themeList: [ThemeVariable]?

    /// `themeVariables`, in the order first written; a later value of the same name replaces the earlier.
    /// Made once (the parse's theme check and the family's model both ask, and a list can hold thousands).
    func themeVariables() -> [ThemeVariable] {
        if themeNames.isEmpty { return [] }
        if let themeList { return themeList }
        var variables: [ThemeVariable] = []
        for i in 0..<themeNames.count {
            variables.append(ThemeVariable(
                name: utf16String(themeNames[i]), value: utf16String(themeValues[i]), range: src.originalRange(themeStarts[i], themeEnds[i])
            ))
        }
        themeList = variables
        return variables
    }

    /// An `MF2008` info: merfolk ignores the value of the config key `name`, because `why`, between `start` and `end`.
    func ignoredValue(_ name: String, _ why: String, _ start: Int, _ end: Int) {
        problems.append(Problem(
            code: .ignoredConfig, severity: .info, message: "The value of '\(name)' is ignored: \(why)", start: start, end: end
        ))
    }

    /// `v`'s number when it is a number (infinite ones too), else nil, for the caller to report. A
    /// number outside `min` to `max` is the nearer end, with an `MF2008` warning on the value: no setting
    /// reaches the measurer or the layout as a size they cannot take (`titleFontSize: 1e9`, a negative
    /// padding).
    func clamped(_ name: String, _ v: ConfigValue, _ min: Double, _ max: Double) -> Double? {
        if v.kind != ConfigValue.number { return nil }
        guard let d = Double(utf16String(v.text)), !d.isNaN else { return nil }
        if d >= min && d <= max { return d }
        let c = d < min ? min : max
        problems.append(Problem(
            code: .ignoredConfig, severity: .warning,
            message: "The value of '\(name)' is outside \(ConfigReader.amount(min)) to \(ConfigReader.amount(max)); merfolk uses \(ConfigReader.amount(c))",
            start: v.start, end: v.end
        ))
        return c
    }

    /// An `MF2008` info: merfolk does not use the config key `name`, between `start` and `end`.
    func ignored(_ name: String, _ start: Int, _ end: Int) {
        problems.append(Problem(
            code: .ignoredConfig, severity: .info, message: "The config key '\(name)' is ignored: merfolk does not use it", start: start, end: end
        ))
    }

    /// An `MF2008` info: merfolk does not use the config key `name`, because `why`, between `start` and `end`.
    func ignoredKey(_ name: String, _ why: String, _ start: Int, _ end: Int) {
        problems.append(Problem(
            code: .ignoredConfig, severity: .info, message: "The config key '\(name)' is ignored: \(why)", start: start, end: end
        ))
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
            if MermaidSource.startsWith(source, fence, lineStart) {
                var k = lineStart + fence.count
                while k < e && CharClasses.isJsSpace(c(k)) { k += 1 }
                if k >= e {
                    bodyEnd = lineStart > bodyStart ? lineBreakStart(lineStart) : bodyStart
                    break
                }
            }
            lineStart = e < end && c(e) == ch("\r") && e + 1 < end && c(e + 1) == ch("\n") ? e + 2 : e + 1
        }
        if !charge.text(bodyEnd - bodyStart) { return false }
        let reader = YamlConfigReader(source, bodyStart, bodyEnd, indent, charge)
        let root = reader.read()
        if charge.stopped { return false }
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
            if charge.stopped { return false }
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
        for i in 0..<root.keys.count where i < root.values.count {
            let key = root.keys[i]
            if key != Array("title".utf16) && key != Array("config".utf16) {
                section.readFrontmatterKey(utf16String(key), root.values[i], self)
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
                if section.readDirective(utf16String(type), start, end, self) { continue }
                problems.append(Problem(
                    code: .ignoredConfig, severity: .info, message: "The '%%{" + utf16String(type) + "}%%' directive is ignored", start: start, end: end
                ))
                continue
            }
            initCount += 1
            if d[4] != MermaidSource.argsBody || p >= argsEnd { continue }
            if !charge.text(argsEnd - p) { return }
            let reader = JsonConfigReader(source, p, argsEnd, charge)
            let read = reader.read()
            if charge.stopped { return }
            guard let value = read else {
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
            if charge.stopped { return }
            sanitize(v, true, !single)
            readConfig(v, true, single)
        }
    }

    /// Mermaid's detectInit: a directive type that matches `init\b` or `initialize\b` anywhere.
    private func isInit(_ type: [UInt16]) -> Bool {
        var i = MermaidSource.indexOf(type, "init", 0)
        while i >= 0 {
            let after = i + 4
            if after >= type.count || !CharClasses.isWord(unit(type, after)) { return true }
            if MermaidSource.startsWith(type, "initialize", i) && (i + 10 >= type.count || !CharClasses.isWord(unit(type, i + 10))) { return true }
            i = MermaidSource.indexOf(type, "init", i + 1)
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
        let movedKey = section.directiveConfigKey
        let movedKnown = MermaidTables.isConfigKey(movedKey)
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
                let known = !MermaidSource.startsWith(key, "__", 0) && MermaidSource.indexOf(key, "proto", 0) < 0 &&
                    MermaidSource.indexOf(key, "constr", 0) < 0 && MermaidTables.isConfigKey(utf16String(key))
                let movedConfig = inDirective && path.isEmpty && isKey(key, "config")
                if !known && !(movedConfig && !multi && movedKnown) {
                    let why = movedConfig && multi
                        ? "with more than one init directive, Mermaid drops it"
                        : movedConfig ? "Mermaid moves it to '\(movedKey)', which is not a config key" : "Mermaid does not know it"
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
        // A directive's `config` replaces the family's object (Mermaid's detectInit moves it there;
        // sanitize has dropped it when it would go to a key that is not a config key).
        let sectionKey = section.key
        var sectionIndex = -1
        for i in 0..<map.keys.count where isKey(map.keys[i], sectionKey) {
            sectionIndex = i
        }
        if directive {
            for i in 0..<map.keys.count where isKey(map.keys[i], "config") {
                sectionIndex = i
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
            if isKey(key, sectionKey) || (directive && isKey(key, "config")) {
                if i == sectionIndex && v.kind == ConfigValue.map { section.read(v, clearOnNull, self) }
                if i == sectionIndex && v.kind == ConfigValue.null && clearOnNull { section.clear() }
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
            // Other diagram types' settings (`sequence`, `gantt`, …) do not apply to this one.
            if v.kind == ConfigValue.map && !isKey(key, "elk") { continue }
            if section.readTopLevel(utf16String(key), v, self) { continue }
            problems.append(Problem(code: .ignoredConfig, severity: .info, message: ignoredMessage(utf16String(key)), start: ks, end: ke))
        }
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

    /// A positive finite number, or nil. Mermaid's spacings and widths are numbers.
    static func number(_ v: ConfigValue) -> Double? {
        if v.kind != ConfigValue.number { return nil }
        guard let d = Double(utf16String(v.text)) else { return nil }
        if d.isNaN || d.isInfinite || d < 0.0 || d > LayoutValidation.maxSize { return nil }
        return d
    }

    /// `themeVariables`: each member, an object's members as `object.member` and an array's items as
    /// `name[i]` (one level, as the resolver takes them); deeper values are left out. A string member is
    /// as Mermaid's sanitizeDirective leaves it (`sanitizedTheme`). A null clears the member (and an
    /// object's members) when `clearOnNull`, and is dropped otherwise. Each member and item is an item of
    /// `charge`'s.
    private func readThemeVariables(_ map: ConfigValue, _ clearOnNull: Bool) {
        for i in 0..<map.keys.count where i < map.values.count {
            if !charge.item() { return }
            let key = map.keys[i]
            let v = map.values[i]
            switch v.kind {
            case ConfigValue.map:
                for k in 0..<v.keys.count where k < v.values.count {
                    if !charge.item() { return }
                    let m = v.values[k]
                    if m.kind == ConfigValue.null && clearOnNull { clearTheme(key + [ch(".")] + v.keys[k]) }
                    if m.kind != ConfigValue.map && m.kind != ConfigValue.list && m.kind != ConfigValue.null {
                        addTheme(key + [ch(".")] + v.keys[k], m, m.text)
                    }
                }
            case ConfigValue.list:
                for k in 0..<v.values.count {
                    if !charge.item() { return }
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
        themeList = nil
        if let i = themeIndex[name], i < themeValues.count, i < themeStarts.count, i < themeEnds.count {
            themeValues[i] = value
            themeStarts[i] = v.start
            themeEnds[i] = v.end
            return
        }
        themeIndex[name] = themeNames.count
        themeNames.append(name)
        themeValues.append(value)
        themeStarts.append(v.start)
        themeEnds.append(v.end)
    }

    /// Removes the theme variable `name` and its members (`name.x`, `name[i]`); every one when `name` is empty.
    private func clearTheme(_ name: [UInt16]) {
        themeList = nil
        var names: [[UInt16]] = []
        var values: [[UInt16]] = []
        var starts: [Int] = []
        var ends: [Int] = []
        for i in 0..<themeNames.count where i < themeValues.count {
            let n = themeNames[i]
            let gone = name.isEmpty || n == name || MermaidSource.startsWith(n, name + [ch(".")], 0) || MermaidSource.startsWith(n, name + [ch("[")], 0)
            if gone {
                themeIndex[n] = nil
                continue
            }
            themeIndex[n] = names.count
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

    /// `d` for a message: a whole number with its thousands grouped (`10,000`), else as JavaScript prints it.
    static func amount(_ d: Double) -> String {
        if d != d.rounded(.down) || d >= 1e15 || d <= -1e15 { return JsNumber.string(d) }
        let digits = Array(JsNumber.string(d < 0.0 ? -d : d).utf16)
        var out: [UInt16] = []
        if d < 0.0 { out.append(UInt16(UInt8(ascii: "-"))) }
        for k in 0..<digits.count {
            if k > 0 && (digits.count - k) % 3 == 0 { out.append(UInt16(UInt8(ascii: ","))) }
            out.append(digits[k])
        }
        return utf16String(out)
    }
}

extension Array where Element == Int {
    /// `self[i]`, or 0 out of range.
    func checkedValue(_ i: Int) -> Int { i >= 0 && i < count ? self[i] : 0 }
}
