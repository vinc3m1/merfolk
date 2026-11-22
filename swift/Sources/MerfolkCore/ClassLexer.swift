// The class diagram lexer: internal. Port changes line by line to ClassLexer.kt.
//
// A port of the lexer in Mermaid 12.2.0's diagrams/class/parser/classDiagram.jison (MIT, Copyright
// (c) 2014 - 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md), as jison compiles it: 99 rules
// tried in order (the first that matches wins, not the longest), a stack of start conditions with
// the rules each one may use, and jison's `\b` after every rule that ends in a word character
// (`class\b`, `note\b`, `\s*o\b`, …). Rule numbers below are the compiled table's (from 0).
//
// End of input follows jison: the first call at the end sets `done` and still tries the rules on
// the empty rest, so a rule that matches nothing (`[^"]*` inside a string, `[^(]*` after `call`)
// returns its token there instead of `EOF`; every later call returns the end (`$end`). Only an
// `EOF` token can come before the end in an accepted source, so such a token always means the
// input ended inside something.

/// The class grammar's terminals.
enum ClassTok {
    case classDiagram, newline, eof, end, str, sqs, sqe, dot, genericType, bquoteStr, alpha, num, unicodeText, minus
    case label, namespace, structStart, structStop, class_, styleSeparator, annotationStart, annotationEnd, member
    case noteFor, note, classDef, comma, directionTB, directionBT, directionRL, directionLR, aggregation, extension_
    case composition, dependency, lollipop, line, dottedLine, callback, link, linkTarget, click, callbackName
    case callbackArgs, href, style, cssClass, colon, space, brkt, pct, accTitle, accTitleValue, accDescr
    case accDescrValue, accDescrMultilineValue, edgeState, plus, equals, punctuation, openInStruct, eofInStruct

    /// No rule matches here: jison's "Unrecognized text".
    case unrecognized
}

/// One token: `type`, `start` to `end` in the text, and `inside`, the start condition it was read
/// in. `atEnd` is true for a token read once the input was used up (jison's `done`).
struct ClassToken {
    let type: ClassTok
    let start: Int
    let end: Int
    let inside: Int
    let atEnd: Bool
}

final class ClassLexer {
    // Start conditions.
    static let initial = 0
    static let string = 1
    static let bqstring = 2
    static let generic = 3
    static let callbackName = 4
    static let callbackArgs = 5
    static let accTitle = 6
    static let accDescr = 7
    static let accDescrMultiline = 8
    static let class_ = 9
    static let classBody = 10
    static let namespace = 11
    static let namespaceBody = 12

    private static let punctuation: [UInt16] = Array("!\"#$%&'*+,-./`?\\".utf16)

    private let text: [UInt16]
    /// The start condition stack, as jison's `conditionStack`; never empty (INITIAL stays at the bottom).
    private var stack: [Int] = [ClassLexer.initial]
    private(set) var pos = 0
    private var done = false
    private let directions: DirectionRules

    /// Where the current string, generic, backquoted name or callback began, for messages.
    private(set) var openedAt = -1

    init(_ text: [UInt16]) {
        self.text = text
        directions = DirectionRules(text)
    }

    /// The current start condition.
    var state: Int { stack[stack.count - 1] }

    private func begin(_ s: Int) { stack.append(s) }

    /// jison's popState: never pops the bottom condition.
    private func pop() {
        if stack.count > 1 { stack.removeLast() }
    }

    /// The condition stack as it is now (INITIAL first), for `resetTo` to put back.
    func conditions() -> [Int] { stack }

    /// Lenient recovery: back to `conditions`, the condition stack the statement's namespace (or the
    /// top level) was read in, reading on at `at`. The stack is put back as it was, not cut to its
    /// depth: a `}` in a skipped statement may have popped the namespace's own condition since, and
    /// whatever was pushed after it must not stay (an unclosed string would then be read again from
    /// the same place for ever).
    func resetTo(_ conditions: [Int], _ at: Int) {
        if conditions.isEmpty {
            stack = [ClassLexer.initial]
        } else {
            stack = conditions
        }
        pos = at
        done = false
    }

    /// The next token (jison's `lex`: rules that read without a token are skipped).
    func next() -> ClassToken {
        while true {
            if done { return ClassToken(type: .end, start: pos, end: pos, inside: state, atEnd: true) }
            if pos >= text.count { done = true }
            if let t = step() { return t }
        }
    }

    /// One jison `next()`: the token of the first rule that matches, or nil for a rule without one.
    private func step() -> ClassToken? {
        let s = state
        let p = pos
        for rule in ClassLexer.rules[s] {
            let e = match(rule, p)
            if e < 0 { continue }
            pos = e
            let atEnd = done
            guard let type = action(rule, p) else { return nil }
            return ClassToken(type: type, start: p, end: e, inside: s, atEnd: atEnd)
        }
        if p >= text.count { return ClassToken(type: .end, start: p, end: p, inside: s, atEnd: true) }
        // jison's "Unrecognized text": the parse stops here.
        done = true
        return ClassToken(type: .unrecognized, start: p, end: p + 1, inside: s, atEnd: false)
    }

    private func at(_ p: Int, _ c: Unicode.Scalar) -> Bool { p < text.count && text[p] == ch(c) }

    private func word(_ w: String, _ p: Int) -> Int { MermaidLexing.keyword(text, w, p) ? p + w.utf16.count : -1 }

    private func lit(_ w: String, _ p: Int) -> Int { MermaidLexing.startsWith(text, w, p) ? p + w.utf16.count : -1 }

    /// The end of rule `rule`'s match at `p`, or -1.
    private func match(_ rule: Int, _ p: Int) -> Int {
        let n = text.count
        switch rule {
        case 0, 1, 2, 3:
            let e = directions.match(p)
            return e >= 0 && directions.rule == rule ? e : -1
        case 4, 5:
            if !MermaidLexing.startsWith(text, "%%", p) { return -1 }
            var i = MermaidLexing.lineEnd(text, p + 2)
            if rule == 4 {
                while i < n && (text[i] == ch("\r") || text[i] == ch("\n")) { i += 1 }
            }
            return i
        case 6: return MermaidLexing.accTitleStart(text, p)
        case 8: return MermaidLexing.accDescrStart(text, p)
        case 10: return MermaidLexing.accDescrBlockStart(text, p)
        case 7, 9: return MermaidLexing.lineEnd(text, p)
        case 11: return at(p, "}") ? p + 1 : -1
        case 12: return MermaidLexing.blockValueEnd(text, p)
        case 13, 30, 36, 40: return newline(p)
        case 14, 31, 37, 41:
            let e = MermaidLexing.skipSpaces(text, p)
            return e > p ? e : -1
        case 15: return word("classDiagram-v2", p)
        case 16: return word("classDiagram", p)
        case 17, 38, 46: return lit("[*]", p)
        case 18:
            if !MermaidLexing.startsWith(text, "call", p) { return -1 }
            let e = MermaidLexing.skipSpaces(text, p + 4)
            return e > p + 4 ? e : -1
        case 19:
            if !at(p, "(") { return -1 }
            let e = MermaidLexing.skipSpaces(text, p + 1)
            return e < n && text[e] == ch(")") ? e + 1 : -1
        case 20: return at(p, "(") ? p + 1 : -1
        case 21: return until(p, ch("("))
        case 22: return at(p, ")") ? p + 1 : -1
        case 23: return until(p, ch(")"))
        case 24, 26: return at(p, "\"") ? p + 1 : -1
        case 25: return until(p, ch("\""))
        case 27: return word("style", p)
        case 28: return word("classDef", p)
        case 29: return word("namespace", p)
        case 32, 43, 47: return at(p, "{") ? p + 1 : -1
        case 33, 34, 42, 44: return at(p, "}") ? p + 1 : -1
        case 35, 45, 98: return p >= n ? p : -1
        case 39: return word("class", p)
        case 48: return at(p, "\n") ? p + 1 : -1
        case 49:
            var i = p
            while i < n && text[i] != ch("{") && text[i] != ch("}") && text[i] != ch("\n") { i += 1 }
            return i
        case 50: return word("cssClass", p)
        case 51: return word("callback", p)
        case 52: return word("link", p)
        case 53: return word("click", p)
        case 54: return word("note for", p)
        case 55: return word("note", p)
        case 56: return lit("<<", p)
        case 57: return lit(">>", p)
        case 58: return word("href", p)
        case 59, 61: return at(p, "~") ? p + 1 : -1
        case 60: return until(p, ch("~"))
        case 62, 64: return at(p, "`") ? p + 1 : -1
        case 63:
            let e = until(p, ch("`"))
            return e > p ? e : -1
        case 65: return word("_self", p)
        case 66: return word("_blank", p)
        case 67: return word("_parent", p)
        case 68: return word("_top", p)
        case 69: return afterSpaces(p, "<|")
        case 70: return afterSpaces(p, "|>")
        case 71: return afterSpaces(p, ">")
        case 72: return afterSpaces(p, "<")
        case 73: return afterSpaces(p, "*")
        case 74:
            let q = MermaidLexing.skipSpaces(text, p)
            return q < n && text[q] == ch("o") && (q + 1 >= n || !CharClasses.isWord(text[q + 1])) ? q + 1 : -1
        case 75: return afterSpaces(p, "()")
        case 76: return lit("--", p)
        case 77: return lit("..", p)
        case 78:
            if !at(p, ":") { return -1 }
            var i = p + 1
            while i < n && text[i] != ch(":") && text[i] != ch("\n") && text[i] != ch(";") { i += 1 }
            return i > p + 1 ? i : -1
        case 79: return lit(":::", p)
        case 80: return at(p, "-") ? p + 1 : -1
        case 81: return at(p, ".") ? p + 1 : -1
        case 82: return at(p, "+") ? p + 1 : -1
        case 83: return at(p, ":") ? p + 1 : -1
        case 84: return at(p, ",") ? p + 1 : -1
        case 85, 86: return at(p, "#") ? p + 1 : -1
        case 87: return at(p, "%") ? p + 1 : -1
        case 88, 89: return at(p, "=") ? p + 1 : -1
        case 90:
            let e = MermaidLexing.wordEnd(text, p)
            return e > p ? e : -1
        case 91: return at(p, "[") ? p + 1 : -1
        case 92: return at(p, "]") ? p + 1 : -1
        case 93: return p < n && ClassLexer.punctuation.contains(text[p]) ? p + 1 : -1
        case 94:
            var i = p
            while i < n && CharClasses.isDigit(text[i]) { i += 1 }
            return i > p ? i : -1
        case 95: return p < n && CharClasses.isUnicodeText(text[p]) ? p + 1 : -1
        case 96, 97: return p < n && CharClasses.isJsSpace(text[p]) ? p + 1 : -1
        default: return -1
        }
    }

    /// `\s*(\r?\n)+`: through the last `\n` of the white space at `p`, or -1 when it has none.
    private func newline(_ p: Int) -> Int {
        let e = MermaidLexing.skipSpaces(text, p)
        var i = e - 1
        while i >= p && text[i] != ch("\n") { i -= 1 }
        return i >= p ? i + 1 : -1
    }

    /// `[^c]*` from `p`.
    private func until(_ p: Int, _ c: UInt16) -> Int {
        var i = p
        while i < text.count && text[i] != c { i += 1 }
        return i
    }

    /// `\s*` then `w` at `p`.
    private func afterSpaces(_ p: Int, _ w: String) -> Int {
        let q = MermaidLexing.skipSpaces(text, p)
        return MermaidLexing.startsWith(text, w, q) ? q + w.utf16.count : -1
    }

    /// Rule `rule`'s action, matched from `p`: its token, or nil for none.
    private func action(_ rule: Int, _ p: Int) -> ClassTok? {
        switch rule {
        case 0: return .directionTB
        case 1: return .directionBT
        case 2: return .directionRL
        case 3: return .directionLR
        case 4, 5, 14, 31, 37, 41, 48: return nil
        case 6:
            begin(ClassLexer.accTitle)
            return .accTitle
        case 7:
            pop()
            return .accTitleValue
        case 8:
            begin(ClassLexer.accDescr)
            return .accDescr
        case 9:
            pop()
            return .accDescrValue
        case 10:
            begin(ClassLexer.accDescrMultiline)
            openedAt = p
            return nil
        case 11:
            pop()
            return nil
        case 12: return .accDescrMultilineValue
        case 13, 36: return .newline
        case 15, 16: return .classDiagram
        case 17, 38, 46: return .edgeState
        case 18:
            begin(ClassLexer.callbackName)
            openedAt = p
            return nil
        case 19:
            pop()
            return nil
        case 20:
            pop()
            begin(ClassLexer.callbackArgs)
            return nil
        case 21: return .callbackName
        case 22:
            pop()
            return nil
        case 23: return .callbackArgs
        case 24:
            pop()
            return nil
        case 25: return .str
        case 26:
            begin(ClassLexer.string)
            openedAt = p
            return nil
        case 27: return .style
        case 28: return .classDef
        case 29:
            begin(ClassLexer.namespace)
            return .namespace
        case 30, 40:
            pop()
            return .newline
        case 32:
            begin(ClassLexer.namespaceBody)
            return .structStart
        case 33:
            // `this.less(0)`: the `}` is read again in the condition below.
            pop()
            pos = p
            return nil
        case 34, 44:
            pop()
            return .structStop
        case 35, 45: return .eofInStruct
        case 39:
            begin(ClassLexer.class_)
            return .class_
        case 42:
            pop()
            pop()
            return .structStop
        case 43:
            begin(ClassLexer.classBody)
            return .structStart
        case 47: return .openInStruct
        case 49: return .member
        case 50: return .cssClass
        case 51: return .callback
        case 52: return .link
        case 53: return .click
        case 54: return .noteFor
        case 55: return .note
        case 56: return .annotationStart
        case 57: return .annotationEnd
        case 58: return .href
        case 59, 62:
            pop()
            return nil
        case 60: return .genericType
        case 61:
            begin(ClassLexer.generic)
            openedAt = p
            return nil
        case 63: return .bquoteStr
        case 64:
            begin(ClassLexer.bqstring)
            openedAt = p
            return nil
        case 65, 66, 67, 68: return .linkTarget
        case 69, 70: return .extension_
        case 71, 72: return .dependency
        case 73: return .composition
        case 74: return .aggregation
        case 75: return .lollipop
        case 76: return .line
        case 77: return .dottedLine
        case 78: return .label
        case 79: return .styleSeparator
        case 80: return .minus
        case 81: return .dot
        case 82: return .plus
        case 83: return .colon
        case 84: return .comma
        case 85, 86: return .brkt
        case 87: return .pct
        case 88, 89: return .equals
        case 90: return .alpha
        case 91: return .sqs
        case 92: return .sqe
        case 93: return .punctuation
        case 94: return .num
        case 95: return .unicodeText
        case 96, 97: return .space
        case 98: return .eof
        default: return nil
        }
    }

    /// The rules every condition but INITIAL shares, after its own: `<*>` rules 50-58, 61, 64-82, 87-96, 98.
    private static func shared(_ head: [Int], generic: Bool = false, bq: Bool = false) -> [Int] {
        var out = head
        out.append(contentsOf: 50...58)
        if generic { out.append(contentsOf: [59, 60]) }
        out.append(61)
        if bq { out.append(contentsOf: [62, 63]) }
        out.append(contentsOf: 64...82)
        out.append(contentsOf: 87...96)
        out.append(98)
        return out
    }

    /// Each condition's rules, in the order jison tries them (its compiled `conditions` table).
    private static let rules: [[Int]] = [
        // INITIAL
        Array(0...6) + [8, 10] + Array(13...18) + Array(26...29) + [39] + Array(50...58) + [61] + Array(64...98),
        shared([24, 25, 26]), // string
        shared([26], bq: true), // bqstring
        shared([26], generic: true), // generic
        shared([19, 20, 21, 26]), // callback_name
        shared([22, 23, 26]), // callback_args
        shared([7, 26]), // acc_title
        shared([9, 26]), // acc_descr
        shared([11, 12, 26]), // acc_descr_multiline
        shared([26, 40, 41, 42, 43]), // class
        shared([26, 44, 45, 46, 47, 48, 49]), // class-body
        shared([26, 29, 30, 31, 32, 33]), // namespace
        shared([26, 29, 34, 35, 36, 37, 38, 39]), // namespace-body
    ]
}
