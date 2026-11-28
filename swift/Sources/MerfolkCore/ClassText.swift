// Class member parsing and generics: internal. Port changes line by line to ClassText.kt.
//
// Ported from Mermaid 12.2.0 (MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist): `ClassMember`'s
// parseMember (diagrams/class/classTypes.ts) and `parseGenericTypes` (diagrams/common/common.ts).
// The method pattern `/([#+~-])?(.+)\((.*)\)([\s$*])?(.*)([$*])?/` is matched in one pass, as Pele
// (obsidianmd/pele@3a2f075, src/diagrams/class/members.ts, MIT, Copyright (c) 2026 kepano) does;
// see THIRD_PARTY_NOTICES.md. Works on UTF-16 units, as the Kotlin twin's strings do.

enum ClassText {
    /// Whether `c` ends a line for JavaScript's `.`.
    private static func isLineEnd(_ c: UInt16) -> Bool { CharClasses.isDotLineEnd(c) }

    private static func isVisibility(_ c: UInt16) -> Bool { c == ch("#") || c == ch("+") || c == ch("~") || c == ch("-") }

    private static func slice(_ s: [UInt16], _ from: Int, _ to: Int) -> [UInt16] { from < to ? Array(s[from..<to]) : [] }

    private static func trim(_ s: [UInt16]) -> String { utf16String(MermaidLexing.jsTrim(s)) }

    /// Mermaid's `new ClassMember(input, memberType)`: the member, or nil where Mermaid's constructor
    /// throws (a method whose text has no `(` with something before it and a `)` after it on one line,
    /// such as `run)` or `(x)`).
    static func member(_ input: [UInt16], _ method: Bool) -> ClassMemberModel? {
        var visibility = ""
        var classifier = ""
        var id: [UInt16]
        var parameters: String?
        var returnType: String?
        if method {
            let n = input.count
            var found = false
            var start = 0
            id = []
            while start < n && !found {
                var end = start
                while end < n && !isLineEnd(input[end]) { end += 1 }
                var close = end - 1
                while close > start && input[close] != ch(")") { close -= 1 }
                var open = close - 1
                while open > start && input[open] != ch("(") { open -= 1 }
                if open > start {
                    found = true
                    let visible = isVisibility(input[start]) && open > start + 1
                    if visible { visibility = utf16String([input[start]]) }
                    id = slice(input, visible ? start + 1 : start, open)
                    parameters = trim(slice(input, open + 1, close))
                    var rest = close + 1
                    if rest < n {
                        let next = input[rest]
                        if next == ch("$") || next == ch("*") || CharClasses.isJsSpace(next) {
                            classifier = CharClasses.isJsSpace(next) ? "" : utf16String([next])
                            rest += 1
                        }
                    }
                    var stop = rest
                    while stop < n && !isLineEnd(input[stop]) { stop += 1 }
                    var r = MermaidLexing.jsTrim(slice(input, rest, stop))
                    if classifier.isEmpty, let last = r.last, last == ch("$") || last == ch("*") {
                        classifier = utf16String([last])
                        r.removeLast()
                    }
                    returnType = utf16String(r)
                } else {
                    start = end + 1
                }
            }
            if !found { return nil }
        } else {
            let length = input.count
            if length > 0 && isVisibility(input[0]) { visibility = utf16String([input[0]]) }
            if length > 0 && (input[length - 1] == ch("$") || input[length - 1] == ch("*")) { classifier = utf16String([input[length - 1]]) }
            let from = visibility.isEmpty ? 0 : 1
            let to = classifier.isEmpty ? length : length - 1
            // JavaScript's substring swaps its ends when the first is larger.
            id = from <= to ? slice(input, from, to) : slice(input, to, from)
        }
        // Mermaid keeps one leading space only.
        let idString = id.first == ch(" ") ? " " + trim(id) : trim(id)
        return ClassMemberModel(idString, method, visibility, classifier, parameters, returnType)
    }

    /// JavaScript's `s.split('~').length - 1`: how many `~` `s` has.
    private static func tildes(_ s: [UInt16]) -> Int {
        var count = 0
        for c in s where c == ch("~") { count += 1 }
        return count
    }

    /// Mermaid's processSet: pairs the tildes of one set from the outside in.
    private static func processSet(_ input: [UInt16]) -> [UInt16] {
        let count = tildes(input)
        if count <= 1 { return input }
        let lead = count % 2 != 0 && input.first == ch("~")
        var chars = input
        var at: [Int] = []
        var k = lead ? 1 : 0
        while k < chars.count {
            if chars[k] == ch("~") { at.append(k) }
            k += 1
        }
        var lo = 0
        var hi = at.count - 1
        while lo < hi {
            chars[at[lo]] = ch("<")
            chars[at[hi]] = ch(">")
            lo += 1
            hi -= 1
        }
        return chars
    }

    /// Mermaid's parseGenericTypes: `List~int~` becomes `List<int>`, with its rules around commas.
    static func parseGenericTypes(_ string: String) -> String {
        let input = Array(string.utf16)
        if !input.contains(ch("~")) { return string }
        // input.split(/(,)/): the pieces between commas, with each comma kept as a piece of its own.
        var sets: [[UInt16]] = []
        var from = 0
        for i in 0..<input.count where input[i] == ch(",") {
            sets.append(slice(input, from, i))
            sets.append([ch(",")])
            from = i + 1
        }
        sets.append(slice(input, from, input.count))
        var output: [[UInt16]] = []
        var i = 0
        while i < sets.count {
            var set = sets[i]
            if set == [ch(",")] && i > 0 && i + 1 < sets.count && tildes(sets[i - 1]) == 1 && tildes(sets[i + 1]) == 1 {
                set = sets[i - 1] + [ch(",")] + sets[i + 1]
                i += 1
                output.removeLast()
            }
            output.append(processSet(set))
            i += 1
        }
        var out: [UInt16] = []
        for s in output { out.append(contentsOf: s) }
        return utf16String(out)
    }
}
