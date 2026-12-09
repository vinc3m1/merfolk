// The Ishikawa diagram's lexer: internal. Port changes line by line to IshikawaLexer.kt.
//
// After Mermaid 12.2.0's ishikawa.jison (diagrams/ishikawa/parser/; MIT License, Copyright (c) 2014 -
// 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md), as its compiled lexer has the rules:
//
//   /^(?:\s*%%.*)/i            SPACELINE   a comment, with all the white space before it
//   /^(?:ishikawa-beta\b)/i    ISHIKAWA
//   /^(?:ishikawa\b)/i         ISHIKAWA
//   /^(?:[\s]+[\n])/i          SPACELINE   white space that ends in a line break (`\n\n` is one too)
//   /^(?:[\n]+)/i              NL
//   /^(?:[\s]+)/i              SPACELIST   the indentation
//   /^(?:[^\n]+)/i             TEXT        the rest of the line, trailing white space included
//   /^(?:$)/i                  EOF
//
// The lexer tries them in this order at each position and takes the first that matches (Jison's
// default, not the longest). Quirks kept, because Mermaid accepts and rejects by them: `ishikawa` is
// the keyword (ASCII letters in any case, then a word boundary) wherever a token starts, so a line
// whose text starts with the word is the keyword, which the grammar does not take there; a `%%` after
// other text on a line is part of the text; `\s` in the comment rule runs across line breaks, so blank
// lines before a comment are part of its SPACELINE. Every character is some token's: there is no
// lexical error.

/// The Ishikawa tokens, as Mermaid's lexer names them.
enum IshikawaTok {
    static let spaceline = 0
    static let nl = 1
    static let eof = 2
    static let ishikawa = 3
    static let spacelist = 4
    static let text = 5

    /// Past the last token: Jison's end of input after the `EOF` token.
    static let end = 6
}

/// The tokens of one text: `types`, `starts` and `ends` in parallel.
struct IshikawaTokens {
    let types: [Int]
    let starts: [Int]
    let ends: [Int]

    var size: Int { types.count }
}

struct IshikawaLexer {
    private let text: [UInt16]
    private let n: Int
    private var types: [Int] = []
    private var starts: [Int] = []
    private var ends: [Int] = []

    init(_ text: [UInt16]) {
        self.text = text
        n = text.count
    }

    private mutating func put(_ type: Int, _ start: Int, _ end: Int) {
        types.append(type)
        starts.append(start)
        ends.append(end)
    }

    /// `word` (lower case) at `p` in ASCII letters of any case, then a word boundary (Jison's `\b` after a literal keyword).
    private func keyword(_ p: Int, _ word: String) -> Bool {
        let w = Array(word.utf16)
        if p < 0 || p + w.count > n { return false }
        for k in 0..<w.count {
            var c = text[p + k]
            if c >= 128 { return false }
            if c >= ch("A") && c <= ch("Z") { c += 32 }
            if c != w[k] { return false }
        }
        let after = p + w.count
        return after >= n || !CharClasses.isWord(text[after])
    }

    mutating func tokenize() -> IshikawaTokens {
        var p = 0
        while p < n {
            var w = p
            while w < n && CharClasses.isJsSpace(text[w]) { w += 1 }
            if w + 1 < n && text[w] == ch("%") && text[w + 1] == ch("%") {
                // `\s*%%.*`
                var e = w + 2
                while e < n && !CharClasses.isDotLineEnd(text[e]) { e += 1 }
                put(IshikawaTok.spaceline, p, e)
                p = e
            } else if keyword(p, "ishikawa-beta") {
                put(IshikawaTok.ishikawa, p, p + 13)
                p += 13
            } else if keyword(p, "ishikawa") {
                put(IshikawaTok.ishikawa, p, p + 8)
                p += 8
            } else if w > p {
                // `[\s]+[\n]` (to the last line break of the run, at least two characters), else
                // `[\n]+` (one: a second would have made the first rule match), else `[\s]+`.
                var last = -1
                var k = w - 1
                while k > p {
                    if text[k] == ch("\n") {
                        last = k
                        break
                    }
                    k -= 1
                }
                if last > p {
                    put(IshikawaTok.spaceline, p, last + 1)
                    p = last + 1
                } else if text[p] == ch("\n") {
                    put(IshikawaTok.nl, p, p + 1)
                    p += 1
                } else {
                    put(IshikawaTok.spacelist, p, w)
                    p = w
                }
            } else {
                // `[^\n]+`
                var e = p
                while e < n && text[e] != ch("\n") { e += 1 }
                put(IshikawaTok.text, p, e)
                p = e
            }
        }
        put(IshikawaTok.eof, n, n)
        put(IshikawaTok.end, n, n)
        return IshikawaTokens(types: types, starts: starts, ends: ends)
    }
}
