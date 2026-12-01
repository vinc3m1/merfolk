// JavaScript's JSON.parse, for the sequence diagram's `links` and `properties` statements, which
// Mermaid reads with it. Internal. Port changes line by line to SequenceJson.kt.

/// `JSON.parse(s)`, or nil where it would throw. Iterative: nesting costs no stack.
enum JsJson {
    /// The deepest nesting of arrays and objects merfolk keeps. JavaScript's JSON.parse has no limit,
    /// but freeing or comparing a value walks its nesting, so a deeper value is not kept at all.
    static let maxDepth = 64

    /// Values read between two checks (`parse`'s `check`): a list of thousands of them is one statement.
    static let checkValues = 64

    /// What `parse` read: `value`, or nil where JSON.parse throws or when `tooDeep` (nested past `maxDepth`).
    struct Parsed {
        let value: JsValue?
        let tooDeep: Bool
    }

    private final class Open {
        var array: [JsValue]?
        var obj: JsObject?
        var key: [UInt16]?

        init(array: [JsValue]?, obj: JsObject?) {
            self.array = array
            self.obj = obj
        }
    }

    /// Reads `s`. `check` is called after every `checkValues` values read: when it returns false (the
    /// parse's Control said stop), reading stops and the value is nil.
    static func parse(_ s: [UInt16], _ check: (() -> Bool)? = nil) -> Parsed {
        var tooDeep = false
        let value = read(s, &tooDeep, check)
        return Parsed(value: tooDeep ? nil : value, tooDeep: tooDeep)
    }

    private static func read(_ s: [UInt16], _ deep: inout Bool, _ check: (() -> Bool)?) -> JsValue? {
        var i = 0
        var values = 0
        var stack: [Open] = []
        // True right after a `,`: a container may not close here.
        var afterComma = false
        while true {
            i = skip(s, i)
            if i >= s.count { return nil }
            let top = stack.last
            var value: JsValue?
            if let top, let obj = top.obj, top.key == nil {
                if s[i] == ch("}") && !afterComma {
                    i += 1
                    stack.removeLast()
                    value = .obj(obj)
                } else {
                    if s[i] != ch("\"") { return nil }
                    let end = stringEnd(s, i)
                    if end < 0 { return nil }
                    guard let key = stringValue(s, i, end) else { return nil }
                    top.key = key
                    i = skip(s, end)
                    if i >= s.count || s[i] != ch(":") { return nil }
                    i += 1
                    afterComma = false
                    continue
                }
            } else if let top, let array = top.array, s[i] == ch("]"), !afterComma, array.isEmpty {
                i += 1
                stack.removeLast()
                value = .arr(array)
            } else {
                afterComma = false
                let c = s[i]
                if c == ch("{") {
                    i += 1
                    if stack.count >= maxDepth {
                        deep = true
                        return nil
                    }
                    stack.append(Open(array: nil, obj: JsObject()))
                    continue
                } else if c == ch("[") {
                    i += 1
                    if stack.count >= maxDepth {
                        deep = true
                        return nil
                    }
                    stack.append(Open(array: [], obj: nil))
                    continue
                } else if c == ch("\"") {
                    let end = stringEnd(s, i)
                    if end < 0 { return nil }
                    guard let v = stringValue(s, i, end) else { return nil }
                    value = .str(v)
                    i = end
                } else if startsWith(s, "true", i) {
                    i += 4
                    value = .bool(true)
                } else if startsWith(s, "false", i) {
                    i += 5
                    value = .bool(false)
                } else if startsWith(s, "null", i) {
                    i += 4
                    value = .null
                } else if c == ch("-") || (c >= ch("0") && c <= ch("9")) {
                    let end = numberEnd(s, i)
                    if end < 0 { return nil }
                    guard let d = Double(utf16String(s[i..<end])) else { return nil }
                    value = .num(d)
                    i = end
                } else {
                    return nil
                }
            }
            // A value is complete: put it in its container, then close every container that ends.
            guard var v = value else { return nil }
            values += 1
            if values % checkValues == 0, let check, !check() { return nil }
            while true {
                guard let open = stack.last else {
                    i = skip(s, i)
                    return i == s.count ? v : nil
                }
                if open.obj != nil {
                    open.obj?.set(open.key ?? [], v)
                    open.key = nil
                } else {
                    open.array?.append(v)
                }
                i = skip(s, i)
                if i >= s.count { return nil }
                if s[i] == ch(",") {
                    i += 1
                    afterComma = true
                    break
                }
                if s[i] != (open.obj != nil ? ch("}") : ch("]")) { return nil }
                i += 1
                stack.removeLast()
                if let obj = open.obj {
                    v = .obj(obj)
                } else {
                    v = .arr(open.array ?? [])
                }
            }
        }
    }

    private static func startsWith(_ s: [UInt16], _ word: String, _ at: Int) -> Bool {
        // No copy of `word`'s UTF-16 units at every value (MermaidSource.startsWith reads an ASCII word
        // from its UTF-8 storage).
        MermaidSource.startsWith(s, word, at)
    }

    private static func skip(_ s: [UInt16], _ from: Int) -> Int {
        var i = from
        while i < s.count && (s[i] == ch(" ") || s[i] == ch("\t") || s[i] == ch("\n") || s[i] == ch("\r")) { i += 1 }
        return i
    }

    /// The index after the string starting with the `"` at `start`, or -1.
    private static func stringEnd(_ s: [UInt16], _ start: Int) -> Int {
        var i = start + 1
        while i < s.count {
            let c = s[i]
            if c == ch("\"") { return i + 1 }
            if c == ch("\\") {
                i += 2
                continue
            }
            i += 1
        }
        return -1
    }

    /// The string's value, or nil for a control character or a bad escape.
    private static func stringValue(_ s: [UInt16], _ start: Int, _ end: Int) -> [UInt16]? {
        var b: [UInt16] = []
        var i = start + 1
        let last = end - 1
        while i < last {
            let c = s[i]
            if c < 0x20 { return nil }
            if c != ch("\\") {
                b.append(c)
                i += 1
                continue
            }
            if i + 1 >= last { return nil }
            let e = s[i + 1]
            i += 2
            switch e {
            case ch("\""): b.append(ch("\""))
            case ch("\\"): b.append(ch("\\"))
            case ch("/"): b.append(ch("/"))
            case ch("b"): b.append(0x08)
            case ch("f"): b.append(0x0C)
            case ch("n"): b.append(0x0A)
            case ch("r"): b.append(0x0D)
            case ch("t"): b.append(0x09)
            case ch("u"):
                if i + 4 > last { return nil }
                var code: UInt16 = 0
                for k in 0..<4 {
                    let d = hex(s[i + k])
                    if d < 0 { return nil }
                    code = code * 16 + UInt16(d)
                }
                b.append(code)
                i += 4
            default:
                return nil
            }
        }
        return b
    }

    private static func hex(_ c: UInt16) -> Int {
        if c >= ch("0") && c <= ch("9") { return Int(c - ch("0")) }
        if c >= ch("a") && c <= ch("f") { return Int(c - ch("a")) + 10 }
        if c >= ch("A") && c <= ch("F") { return Int(c - ch("A")) + 10 }
        return -1
    }

    /// The end of a JSON number at `start` (`-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?`), or -1.
    private static func numberEnd(_ s: [UInt16], _ start: Int) -> Int {
        var i = start
        func digit(_ k: Int) -> Bool { k < s.count && s[k] >= ch("0") && s[k] <= ch("9") }
        if i < s.count && s[i] == ch("-") { i += 1 }
        if i >= s.count { return -1 }
        if s[i] == ch("0") {
            i += 1
        } else if s[i] >= ch("1") && s[i] <= ch("9") {
            while digit(i) { i += 1 }
        } else {
            return -1
        }
        if i < s.count && s[i] == ch(".") {
            i += 1
            let f = i
            while digit(i) { i += 1 }
            if i == f { return -1 }
        }
        if i < s.count && (s[i] == ch("e") || s[i] == ch("E")) {
            i += 1
            if i < s.count && (s[i] == ch("+") || s[i] == ch("-")) { i += 1 }
            let f = i
            while digit(i) { i += 1 }
            if i == f { return -1 }
        }
        return i
    }
}
