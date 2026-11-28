// The requirement diagram lexer: internal. Port changes line by line to RequirementLexer.kt.
//
// Mermaid 12.2.0's requirementDiagram.jison lexer (diagrams/requirement/parser/, MIT License, Copyright
// (c) 2014 - 2022 Knut Sveidqvist), after obsidianmd/pele@3a2f075's hand-written port
// (src/diagrams/requirement/lexer.ts, MIT License, Copyright (c) 2026 kepano); see
// THIRD_PARTY_NOTICES.md. Jison tries the rules in their order and takes the first that matches, not
// the longest; the grammar is case-insensitive (ASCII letters only), and a rule that ends in a word
// character must end at a word boundary (`id\b`). What follows from that, kept because Mermaid accepts
// and rejects by it:
// - `title`, one white space character and text (to `#`, `;` or a line break) is one token anywhere a
//   token starts, which no grammar rule takes.
// - `.*direction\s+(TB|BT|RL|LR)[^\n]*`: a line holding a direction statement anywhere from where a
//   token starts is one direction token (TB before BT before RL before LR; the last such statement on
//   the line, which may run onto the next line, ends it).
// - A keyword is a whole word (`test`, `high`, `id`, `style`, …): `requirement test data {` has the
//   keyword `test` where a name should be. Any other run starting with a letter, digit or `_` is an
//   unquoted string up to `:`, `,`, a line break, `{`, `<`, `>`, `-` or `=`, trimmed.
// - `#` and `%` start comments to the line's end (Jison reads the rule `\%%[^\n]*` as one `%`); `*`, `(` or any other
//   token starts is a lexical error.
// - `style`, `classDef` and `class` switch to the style state until the next `\n`: words (`\w+`), `:`,
//   `;`, `%`, `-`, `#`, `,`, quoted strings, single spaces skipped; anything else (a tab, `.`) is an error.
// The lexer reads Mermaid's entity-encoded text (`ClassEntityText`): `#amp;` is no comment.

/// The requirement diagram's tokens, as Mermaid's grammar names them.
enum ReqTok {
    static let end = 0
    static let error = 1
    static let title = 2
    static let accTitle = 3
    static let accTitleValue = 4
    static let accDescr = 5
    static let accDescrValue = 6
    static let accDescrMultilineValue = 7
    static let directionTb = 8
    static let directionBt = 9
    static let directionRl = 10
    static let directionLr = 11
    static let newline = 12
    static let eof = 13
    static let rd = 14
    static let structStart = 15
    static let structStop = 16
    static let styleSeparator = 17
    static let colonSep = 18
    static let id = 19
    static let text = 20
    static let risk = 21
    static let verifyMethod = 22
    static let requirement = 23
    static let functionalRequirement = 24
    static let interfaceRequirement = 25
    static let performanceRequirement = 26
    static let physicalRequirement = 27
    static let designConstraint = 28
    static let lowRisk = 29
    static let medRisk = 30
    static let highRisk = 31
    static let verifyAnalysis = 32
    static let verifyDemonstration = 33
    static let verifyInspection = 34
    static let verifyTest = 35
    static let element = 36
    static let contains = 37
    static let copies = 38
    static let derives = 39
    static let satisfies = 40
    static let verifies = 41
    static let refines = 42
    static let traces = 43
    static let type = 44
    static let docRef = 45
    static let style = 46
    static let classDef = 47
    static let cssClass = 48
    static let alpha = 49
    static let colon = 50
    static let semicolon = 51
    static let percent = 52
    static let minus = 53
    static let brkt = 54
    static let endArrowL = 55
    static let endArrowR = 56
    static let line = 57
    static let qString = 58
    static let unqString = 59
    static let comma = 60
    /// merfolk's own: `accDescr {`, which Mermaid's lexer matches without a token.
    static let accDescrBlock = 61

    /// The keywords, lower case, by token: from `id` to `cssClass` (and `rd`).
    private static let keywords: [([UInt16], Int)] = [
        ("requirementdiagram", rd), ("id", id), ("text", text), ("risk", risk), ("verifymethod", verifyMethod),
        ("requirement", requirement), ("functionalrequirement", functionalRequirement),
        ("interfacerequirement", interfaceRequirement), ("performancerequirement", performanceRequirement),
        ("physicalrequirement", physicalRequirement), ("designconstraint", designConstraint), ("low", lowRisk),
        ("medium", medRisk), ("high", highRisk), ("analysis", verifyAnalysis), ("demonstration", verifyDemonstration),
        ("inspection", verifyInspection), ("test", verifyTest), ("element", element), ("contains", contains),
        ("copies", copies), ("derives", derives), ("satisfies", satisfies), ("verifies", verifies), ("refines", refines),
        ("traces", traces), ("type", type), ("docref", docRef), ("style", style), ("classdef", classDef), ("class", cssClass),
    ].map { (Array($0.0.utf16), $0.1) }

    /// The keyword token the word in `[start, end)` of `text` is (any case of ASCII letters), or -1.
    static func keyword(_ text: [UInt16], _ start: Int, _ end: Int) -> Int {
        let n = end - start
        if n > 22 || start < 0 || end > text.count { return -1 }
        for (k, t) in keywords where k.count == n {
            var same = true
            for i in 0..<n {
                var c = text[start + i]
                if c >= 128 {
                    same = false
                    break
                }
                if c >= ch("A") && c <= ch("Z") { c += 32 }
                if c != k[i] {
                    same = false
                    break
                }
            }
            if same { return t }
        }
        return -1
    }
}

/// The tokens of one text, in parallel: `types`, `starts`, `ends` (in the encoded text) and `texts` (an
/// unquoted string trimmed). `endState` is the lexer's state at the end of the input.
struct ReqTokens {
    let types: [Int]
    let starts: [Int]
    let ends: [Int]
    let texts: [[UInt16]?]
    let endState: Int

    var size: Int { types.count }
}

struct RequirementLexer {
    static let initial = 0
    static let string = 1
    static let style = 2
    static let accTitle = 3
    static let accDescr = 4
    static let accDescrMultiline = 5

    private let text: [UInt16]
    private let n: Int
    private var types: [Int] = []
    private var starts: [Int] = []
    private var ends: [Int] = []
    private var texts: [[UInt16]?] = []
    private var p = 0

    // The state stack (Jison's begin/popState).
    private var stack: [Int] = []
    private var state = 0

    // Where each kind of direction statement starts and where its keyword ends, found in one pass.
    private var dirStarts: [[Int]] = [[], [], [], []]
    private var dirEnds: [[Int]] = [[], [], [], []]
    private var dirSeen = [0, 0, 0, 0]
    private var lineEnd = -1
    private var anyDirection = false

    init(_ text: [UInt16]) {
        self.text = text
        n = text.count
    }

    private mutating func put(_ type: Int, _ start: Int, _ end: Int, _ value: [UInt16]? = nil) {
        types.append(type)
        starts.append(start)
        ends.append(end)
        texts.append(value)
        p = end
    }

    private mutating func push(_ s: Int) {
        stack.append(state)
        state = s
    }

    private mutating func pop() {
        if let last = stack.popLast() { state = last }
    }

    private func at(_ i: Int) -> Int { i >= 0 && i < n ? Int(text[i]) : -1 }

    /// `word` (lower case) at `q`, ASCII letters of any case.
    private func letters(_ q: Int, _ word: String) -> Bool {
        let w = Array(word.utf16)
        if q < 0 || q + w.count > n { return false }
        for k in 0..<w.count {
            var c = text[q + k]
            if c >= 128 { return false }
            if c >= ch("A") && c <= ch("Z") { c += 32 }
            if c != w[k] { return false }
        }
        return true
    }

    /// The end of a `\n` from `q` (the input's end when none).
    private func lineBreak(_ q: Int) -> Int {
        var e = q < 0 ? 0 : q
        while e < n && text[e] != ch("\n") { e += 1 }
        return e
    }

    /// `<keyword>\s*<mark>\s*` at `q`: its end, or -1.
    private func keyThen(_ q: Int, _ keyword: String, _ mark: UInt16) -> Int {
        if !letters(q, keyword) { return -1 }
        var e = q + keyword.utf16.count
        while e < n && CharClasses.isJsSpace(text[e]) { e += 1 }
        if e >= n || text[e] != mark { return -1 }
        e += 1
        while e < n && CharClasses.isJsSpace(text[e]) { e += 1 }
        return e
    }

    /// Finds every `direction\s+(TB|BT|RL|LR)` (any case of ASCII letters), as the four rules' regular
    /// expression finds them going through the text: each match ends after its two letters.
    private mutating func findDirections() {
        var i = 0
        while i + 9 <= n {
            let c = text[i]
            if (c == ch("d") || c == ch("D")) && letters(i, "direction") {
                var e = i + 9
                while e < n && CharClasses.isJsSpace(text[e]) { e += 1 }
                if e > i + 9 && e + 2 <= n {
                    var kind = -1
                    if letters(e, "tb") {
                        kind = 0
                    } else if letters(e, "bt") {
                        kind = 1
                    } else if letters(e, "rl") {
                        kind = 2
                    } else if letters(e, "lr") {
                        kind = 3
                    }
                    if kind >= 0 {
                        dirStarts[kind].append(i)
                        dirEnds[kind].append(e + 2)
                        i = e + 2
                        continue
                    }
                }
            }
            i += 1
        }
    }

    /// `.*direction\s+XX[^\n]*`: the first rule (TB, BT, RL, LR) with a statement on this line from p.
    private mutating func direction() -> Bool {
        if lineEnd < p {
            var e = p
            while e < n && !CharClasses.isDotLineEnd(text[e]) { e += 1 }
            lineEnd = e
            for k in 0..<4 {
                let list = dirStarts[k]
                var j = dirSeen[k]
                while j < list.count && list[j] <= lineEnd { j += 1 }
                dirSeen[k] = j
            }
        }
        for k in 0..<4 {
            let j = dirSeen[k] - 1
            if j >= 0 && j < dirStarts[k].count && dirStarts[k][j] >= p && j < dirEnds[k].count {
                put(ReqTok.directionTb + k, p, lineBreak(dirEnds[k][j]))
                return true
            }
        }
        return false
    }

    /// One token (or skipped text) in the INITIAL state; false when no rule matches.
    private mutating func initialToken(_ c: UInt16) -> Bool {
        // "title"\s[^#\n;]+
        if letters(p, "title") && p + 5 < n && CharClasses.isJsSpace(text[p + 5]) {
            var q = p + 6
            while q < n && text[q] != ch("#") && text[q] != ch("\n") && text[q] != ch(";") { q += 1 }
            if q > p + 6 {
                put(ReqTok.title, p, q)
                return true
            }
        }
        var e = keyThen(p, "acctitle", ch(":"))
        if e >= 0 {
            put(ReqTok.accTitle, p, e)
            push(RequirementLexer.accTitle)
            return true
        }
        e = keyThen(p, "accdescr", ch(":"))
        if e >= 0 {
            put(ReqTok.accDescr, p, e)
            push(RequirementLexer.accDescr)
            return true
        }
        e = keyThen(p, "accdescr", ch("{"))
        if e >= 0 {
            put(ReqTok.accDescrBlock, p, e)
            push(RequirementLexer.accDescrMultiline)
            return true
        }
        if anyDirection && !CharClasses.isDotLineEnd(c) && direction() { return true }
        // (\r?\n)+
        if c == ch("\n") || (c == ch("\r") && at(p + 1) == Int(ch("\n"))) {
            var q = p
            while q < n {
                if text[q] == ch("\n") {
                    q += 1
                } else if text[q] == ch("\r") && q + 1 < n && text[q + 1] == ch("\n") {
                    q += 2
                } else {
                    break
                }
            }
            put(ReqTok.newline, p, q)
            return true
        }
        if CharClasses.isJsSpace(c) {
            p += 1
            while p < n && CharClasses.isJsSpace(text[p]) { p += 1 }
            return true
        }
        // `\#[^\n]*` and `\%%[^\n]*`, which Jison reads as one `%` (Mermaid takes `% c` as a comment).
        if c == ch("#") || c == ch("%") {
            p = lineBreak(p)
            return true
        }
        if CharClasses.isWord(c) {
            var q = p + 1
            while q < n && CharClasses.isWord(text[q]) { q += 1 }
            let keyword = ReqTok.keyword(text, p, q)
            if keyword >= 0 {
                if keyword == ReqTok.style || keyword == ReqTok.classDef || keyword == ReqTok.cssClass { push(RequirementLexer.style) }
                put(keyword, p, q)
                return true
            }
            // [\w][^:,\r\n\{\<\>\-\=]*
            while q < n && !RequirementLexer.isStringStop(text[q]) { q += 1 }
            put(ReqTok.unqString, p, q, MermaidLexing.jsTrim(Array(text[p..<q])))
            return true
        }
        switch c {
        case ch("{"): put(ReqTok.structStart, p, p + 1)
        case ch("}"): put(ReqTok.structStop, p, p + 1)
        case ch(":"):
            if at(p + 1) == Int(ch(":")) && at(p + 2) == Int(ch(":")) {
                put(ReqTok.styleSeparator, p, p + 3)
            } else {
                put(ReqTok.colonSep, p, p + 1)
            }
        case ch("<"):
            if at(p + 1) != Int(ch("-")) { return false }
            put(ReqTok.endArrowL, p, p + 2)
        case ch("-"):
            if at(p + 1) == Int(ch(">")) { put(ReqTok.endArrowR, p, p + 2) } else { put(ReqTok.line, p, p + 1) }
        case ch("\""):
            p += 1
            push(RequirementLexer.string)
        case ch(","): put(ReqTok.comma, p, p + 1)
        default: return false
        }
        return true
    }

    /// One token (or a skipped space) in the style state; false when no rule matches.
    private mutating func styleToken(_ c: UInt16) -> Bool {
        if CharClasses.isWord(c) {
            var q = p + 1
            while q < n && CharClasses.isWord(text[q]) { q += 1 }
            put(ReqTok.alpha, p, q)
            return true
        }
        switch c {
        case ch(":"): put(ReqTok.colon, p, p + 1)
        case ch(";"): put(ReqTok.semicolon, p, p + 1)
        case ch("%"): put(ReqTok.percent, p, p + 1)
        case ch("-"): put(ReqTok.minus, p, p + 1)
        case ch("#"): put(ReqTok.brkt, p, p + 1)
        case ch(" "): p += 1
        case ch("\""):
            p += 1
            push(RequirementLexer.string)
        case ch("\n"):
            pop()
            p += 1
        case ch(","): put(ReqTok.comma, p, p + 1)
        default: return false
        }
        return true
    }

    mutating func tokenize() -> ReqTokens {
        findDirections()
        for k in 0..<4 where !dirStarts[k].isEmpty { anyDirection = true }
        while p < n {
            let c = text[p]
            var ok = true
            switch state {
            case RequirementLexer.initial: ok = initialToken(c)
            case RequirementLexer.style: ok = styleToken(c)
            case RequirementLexer.string:
                if c == ch("\"") {
                    pop()
                    p += 1
                } else {
                    var e = p
                    while e < n && text[e] != ch("\"") { e += 1 }
                    put(ReqTok.qString, p, e, Array(text[p..<e]))
                }
            case RequirementLexer.accTitle:
                pop()
                let e = lineBreak(p)
                put(ReqTok.accTitleValue, p, e, Array(text[p..<e]))
            case RequirementLexer.accDescr:
                pop()
                let e = lineBreak(p)
                put(ReqTok.accDescrValue, p, e, Array(text[p..<e]))
            default: // ACC_DESCR_MULTILINE
                if c == ch("}") {
                    pop()
                    p += 1
                } else {
                    var e = p
                    while e < n && text[e] != ch("}") { e += 1 }
                    put(ReqTok.accDescrMultilineValue, p, e, Array(text[p..<e]))
                }
            }
            if !ok {
                // Mermaid's lexer throws here: no rule matches. For lenient mode, lexing goes on at the
                // line break, in the INITIAL state (strict mode stops at the first problem).
                put(ReqTok.error, p, p + 1)
                p = lineBreak(p)
                stack.removeAll()
                state = RequirementLexer.initial
            }
        }
        // At the end of the input Jison still tries the rules that can match nothing, once.
        let endState = state
        switch state {
        case RequirementLexer.initial: put(ReqTok.eof, n, n)
        case RequirementLexer.string: put(ReqTok.qString, n, n, [])
        case RequirementLexer.accTitle: put(ReqTok.accTitleValue, n, n, [])
        case RequirementLexer.accDescr: put(ReqTok.accDescrValue, n, n, [])
        case RequirementLexer.accDescrMultiline: put(ReqTok.accDescrMultilineValue, n, n, [])
        default: break
        }
        put(ReqTok.end, n, n)
        return ReqTokens(types: types, starts: starts, ends: ends, texts: texts, endState: endState)
    }

    /// What ends an unquoted string: `:`, `,`, `\r`, `\n`, `{`, `<`, `>`, `-`, `=`.
    static func isStringStop(_ c: UInt16) -> Bool {
        c == ch(":") || c == ch(",") || c == ch("\r") || c == ch("\n") || c == ch("{") || c == ch("<") || c == ch(">") || c == ch("-")
            || c == ch("=")
    }
}
