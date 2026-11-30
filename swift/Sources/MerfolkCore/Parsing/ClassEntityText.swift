// Mermaid's entity encoding for the class grammar: internal. Port changes line by line to
// ClassEntityText.kt.
//
// Mermaid 12.2.0's encodeEntities (src/utils.ts, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist)
// runs before every jison parser: each `#name;` (`/#\w+;/g`) becomes `ﬂ°name¶ß`, and `#123;` becomes
// `ﬂ°°123¶ß`. The class lexer reads the encoded text, so `#amp;` in a member line is part of the
// label (no `;` is left to end it) and `#x;` at the start of a member is not a `#` visibility. The
// database keeps the placeholders; merfolk's model holds what the oracle's projection turns them back
// into, `#name;` (`decode`). (MermaidSource has already dropped encodeEntities' style semicolons.)

final class ClassEntityText {
    /// The encoded text.
    let text: [UInt16]

    /// For each index of `text`, the index of the source it comes from (one past the end at the end).
    private let origin: [Int]

    private static let ligature: UInt16 = 0xFB02
    private static let degree: UInt16 = 0x00B0
    private static let pilcrow: UInt16 = 0x00B6
    private static let sharpS: UInt16 = 0x00DF

    init(_ source: [UInt16]) {
        var out: [UInt16] = []
        var map: [Int] = []
        out.reserveCapacity(source.count + 16)
        map.reserveCapacity(source.count + 16)
        var i = 0
        let n = source.count
        while i < n {
            let c = source[i]
            if c == ch("#") {
                let w = MermaidLexing.wordEnd(source, i + 1)
                if w > i + 1 && w < n && source[w] == ch(";") {
                    let inner = Array(source[(i + 1)..<w])
                    var digits = true
                    var k = inner.first == ch("+") ? 1 : 0
                    if k >= inner.count { digits = false }
                    while k < inner.count {
                        if !CharClasses.isDigit(inner[k]) { digits = false }
                        k += 1
                    }
                    let head: [UInt16] = digits ? [Self.ligature, Self.degree, Self.degree] : [Self.ligature, Self.degree]
                    for h in head {
                        out.append(h)
                        map.append(i)
                    }
                    for j in 0..<inner.count {
                        out.append(inner[j])
                        map.append(i + 1 + j)
                    }
                    out.append(Self.pilcrow)
                    map.append(w)
                    out.append(Self.sharpS)
                    map.append(w)
                    i = w + 1
                    continue
                }
            }
            out.append(c)
            map.append(i)
            i += 1
        }
        map.append(n)
        text = out
        origin = map
    }

    /// The source index of encoded index `i`.
    func start(_ i: Int) -> Int { origin[i < 0 ? 0 : i >= origin.count ? origin.count - 1 : i] }

    /// The first encoded index that comes from `sourceIndex` or later, or the length of `text`: an
    /// encoded index is below it exactly when its `start` is below `sourceIndex`.
    func firstFrom(_ sourceIndex: Int) -> Int {
        var i = 0
        while i < origin.count - 1 && origin[i] < sourceIndex { i += 1 }
        return i
    }

    /// The source end of the encoded range `[s, e)`.
    func end(_ s: Int, _ e: Int) -> Int { e <= s ? start(s) : start(e - 1) + 1 }

    /// The oracle's unencodeEntities: `ﬂ°°123¶ß` and `ﬂ°name¶ß` back to `#123;` and `#name;`.
    static func decode(_ string: String) -> String {
        let s = Array(string.utf16)
        if !s.contains(ligature) { return string }
        return utf16String(decode(s))
    }

    static func decode(_ s: [UInt16]) -> [UInt16] {
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        let n = s.count
        while i < n {
            if s[i] == ligature && i + 1 < n && s[i + 1] == degree {
                // ﬂ°°(\+?\d+)¶ß first, then ﬂ°(\w+)¶ß.
                if i + 2 < n && s[i + 2] == degree {
                    var k = i + 3
                    if k < n && s[k] == ch("+") { k += 1 }
                    let d = k
                    while k < n && CharClasses.isDigit(s[k]) { k += 1 }
                    if k > d && k + 1 < n && s[k] == pilcrow && s[k + 1] == sharpS {
                        out.append(ch("#"))
                        out.append(contentsOf: s[(i + 3)..<k])
                        out.append(ch(";"))
                        i = k + 2
                        continue
                    }
                }
                let w = MermaidLexing.wordEnd(s, i + 2)
                if w > i + 2 && w + 1 < n && s[w] == pilcrow && s[w + 1] == sharpS {
                    out.append(ch("#"))
                    out.append(contentsOf: s[(i + 2)..<w])
                    out.append(ch(";"))
                    i = w + 2
                    continue
                }
            }
            out.append(s[i])
            i += 1
        }
        return out
    }
}
