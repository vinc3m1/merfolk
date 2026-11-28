// The C4 diagram lexer: internal. Port changes line by line to C4Lexer.kt.
//
// Mermaid 12.2.0's c4Diagram.jison (diagrams/c4/parser/, MIT, Copyright (c) 2022 mzhx.meng@gmail.com
// and Copyright (c) 2014 - 2022 Knut Sveidqvist) as its compiled lexer has the rules: first match
// wins, keywords end at `\b`, and the states it begins and pops. See THIRD_PARTY_NOTICES.md. Every
// element, relationship and update keyword begins a state of its own in the grammar, all with the same
// four rules, so they are one state here.
//
// Quirks kept, because Mermaid's verdict or database has them:
// - `.*direction\s+(TB|BT|RL|LR)[^\n]*` is tried first wherever a token starts outside an element: a
//   line with `direction TB` anywhere after that point is one direction token (the database has no
//   direction, so Mermaid rejects it).
// - In an argument list, a value without quotes is `[^,]+`: it runs past `)` and line breaks to the
//   next comma or the end. Spaces before a `"` or `$` are skipped, but not other white space.
// - `%%` skips the rest of its line and every line break after it.
// - Jison's end of input: `EOF` only where a rule reads it (outside elements, or `EOF_IN_STRUCT` just
//   after an element keyword); anywhere else the lexer gives Jison's own end, which the grammar never
//   accepts, so a string, an argument list or `accTitle:` left open at the end is a rejected source.
//
// It reads the entity-encoded text (Mermaid's encodeEntities: `#amp;` is `ﬂ°amp¶ß`). After a lexical
// error it starts again, outside any element, at the next line, so lenient mode can go on; strict mode
// stops at the error.

enum C4Tok {
    static let end = 0 // Jison's $end
    static let error = 1 // no rule matches: Mermaid's lexical error
    static let newline = 2
    static let eof = 3
    static let eofInStruct = 4
    static let direction = 5
    static let title = 6
    static let accDescription = 7
    static let accTitle = 8
    static let accTitleValue = 9
    static let accDescr = 10
    static let accDescrValue = 11
    static let accDescrMultilineValue = 12
    static let header = 13 // aux: the index into headers
    static let keyword = 14 // aux: the index into keywords
    static let lbrace = 15
    static let rbrace = 16
    static let attributeEmpty = 17
    static let str = 18
    static let strKey = 19
    static let strValue = 20

    /// The header words, `C4Context` first.
    static let headers = ["C4Context", "C4Container", "C4Component", "C4Dynamic", "C4Deployment"]

    // What a keyword does in the grammar.
    static let personOrSystem = 0 // addPersonOrSystem(kind, ...)
    static let container = 1 // addContainer(kind, ...)
    static let component = 2 // addComponent(kind, ...)
    static let boundary = 3 // addPersonOrSystemBoundary, with `kind` spliced in at 2 when not empty
    static let containerBoundary = 4 // addContainerBoundary, `CONTAINER` spliced in
    static let node = 5 // addDeploymentNode(kind, ...)
    static let rel = 6 // addRel(kind, ...)
    static let relIndex = 7 // addRel('rel', ...) without its first argument
    static let updateElementStyle = 8
    static let updateRelStyle = 9
    static let updateLayoutConfig = 10

    /// One keyword: its word, what it does (`action`) and its kind (`typeC4Shape`, a node or relationship type, a boundary's type).
    struct Keyword {
        let word: String
        let action: Int
        let kind: String
    }

    /// The keywords, in the grammar's rule order (each ends at `\b`, so the order does not change what matches).
    static let keywords: [Keyword] = [
        Keyword(word: "Person_Ext", action: personOrSystem, kind: "external_person"),
        Keyword(word: "Person", action: personOrSystem, kind: "person"),
        Keyword(word: "SystemQueue_Ext", action: personOrSystem, kind: "external_system_queue"),
        Keyword(word: "SystemDb_Ext", action: personOrSystem, kind: "external_system_db"),
        Keyword(word: "System_Ext", action: personOrSystem, kind: "external_system"),
        Keyword(word: "SystemQueue", action: personOrSystem, kind: "system_queue"),
        Keyword(word: "SystemDb", action: personOrSystem, kind: "system_db"),
        Keyword(word: "System", action: personOrSystem, kind: "system"),
        Keyword(word: "Boundary", action: boundary, kind: ""),
        Keyword(word: "Enterprise_Boundary", action: boundary, kind: "ENTERPRISE"),
        Keyword(word: "System_Boundary", action: boundary, kind: "SYSTEM"),
        Keyword(word: "ContainerQueue_Ext", action: container, kind: "external_container_queue"),
        Keyword(word: "ContainerDb_Ext", action: container, kind: "external_container_db"),
        Keyword(word: "Container_Ext", action: container, kind: "external_container"),
        Keyword(word: "ContainerQueue", action: container, kind: "container_queue"),
        Keyword(word: "ContainerDb", action: container, kind: "container_db"),
        Keyword(word: "Container", action: container, kind: "container"),
        Keyword(word: "Container_Boundary", action: containerBoundary, kind: "CONTAINER"),
        Keyword(word: "ComponentQueue_Ext", action: component, kind: "external_component_queue"),
        Keyword(word: "ComponentDb_Ext", action: component, kind: "external_component_db"),
        Keyword(word: "Component_Ext", action: component, kind: "external_component"),
        Keyword(word: "ComponentQueue", action: component, kind: "component_queue"),
        Keyword(word: "ComponentDb", action: component, kind: "component_db"),
        Keyword(word: "Component", action: component, kind: "component"),
        Keyword(word: "Deployment_Node", action: node, kind: "node"),
        Keyword(word: "Node", action: node, kind: "node"),
        Keyword(word: "Node_L", action: node, kind: "nodeL"),
        Keyword(word: "Node_R", action: node, kind: "nodeR"),
        Keyword(word: "Rel", action: rel, kind: "rel"),
        Keyword(word: "BiRel", action: rel, kind: "birel"),
        Keyword(word: "Rel_Up", action: rel, kind: "rel_u"),
        Keyword(word: "Rel_U", action: rel, kind: "rel_u"),
        Keyword(word: "Rel_Down", action: rel, kind: "rel_d"),
        Keyword(word: "Rel_D", action: rel, kind: "rel_d"),
        Keyword(word: "Rel_Left", action: rel, kind: "rel_l"),
        Keyword(word: "Rel_L", action: rel, kind: "rel_l"),
        Keyword(word: "Rel_Right", action: rel, kind: "rel_r"),
        Keyword(word: "Rel_R", action: rel, kind: "rel_r"),
        Keyword(word: "Rel_Back", action: rel, kind: "rel_b"),
        Keyword(word: "RelIndex", action: relIndex, kind: "rel"),
        Keyword(word: "UpdateElementStyle", action: updateElementStyle, kind: "update_el_style"),
        Keyword(word: "UpdateRelStyle", action: updateRelStyle, kind: "update_rel_style"),
        Keyword(word: "UpdateLayoutConfig", action: updateLayoutConfig, kind: "update_layout_config"),
    ]

    /// Whether keyword `aux` opens a boundary (`{` follows its arguments).
    static func opensBoundary(_ aux: Int) -> Bool {
        let a = keywords[aux].action
        return a == boundary || a == containerBoundary || a == node
    }

    /// An attribute token: one argument, or the key of `$key="value"`.
    static func isAttribute(_ t: Int) -> Bool { t == str || t == strKey || t == attributeEmpty }
}

struct C4Tokens {
    let types: [Int]
    let starts: [Int]
    let ends: [Int]
    let aux: [Int]
    var size: Int { types.count }
}

final class C4Lexer {
    private let t: [UInt16]
    private let n: Int
    private var types: [Int] = []
    private var starts: [Int] = []
    private var ends: [Int] = []
    private var aux: [Int] = []
    private var stack: [Int] = []
    private var state = C4Lexer.initialState
    private var p = 0
    private var done = false
    private let direction: DirectionRules

    init(_ t: [UInt16]) {
        self.t = t
        self.n = t.count
        direction = DirectionRules(t)
    }

    private func emit(_ type: Int, _ s: Int, _ e: Int, _ a: Int = 0) {
        types.append(type)
        starts.append(s)
        ends.append(e)
        aux.append(a)
        p = e
    }

    private func push(_ s: Int) {
        stack.append(state)
        state = s
    }

    /// Jison's popState: the outermost state stays.
    private func pop() {
        if let s = stack.popLast() { state = s }
    }

    /// The end of a run of spaces (` ` only, as `[ ]*`) from `q`.
    private func spaces(_ q: Int) -> Int {
        var e = q
        while e < n && t[e] == ch(" ") { e += 1 }
        return e
    }

    /// Every token, through Jison's end.
    func tokenize() -> C4Tokens {
        while true {
            if done {
                emit(C4Tok.end, n, n)
                break
            }
            if p >= n { done = true }
            if !step() {
                // A lexical error: start again at the next line, outside any element.
                let at = p
                emit(C4Tok.error, at, at)
                var q = at
                while q < n && t[q] != ch("\n") { q += 1 }
                p = q
                stack.removeAll()
                state = C4Lexer.initialState
                done = false
            }
        }
        return C4Tokens(types: types, starts: starts, ends: ends, aux: aux)
    }

    /// One rule at `p` in the current state: false when none matches (a lexical error, or Jison's end when at the end).
    private func step() -> Bool {
        switch state {
        case C4Lexer.initialState:
            return initial()
        case C4Lexer.element:
            // <<EOF>> EOF_IN_STRUCT, `[(][ ]*[,]`, `[(]`, `[)]`.
            if p >= n {
                emit(C4Tok.eofInStruct, n, n)
                return true
            }
            if t[p] == ch("(") {
                let s = spaces(p + 1)
                if s < n && t[s] == ch(",") {
                    push(C4Lexer.attribute)
                    emit(C4Tok.attributeEmpty, p, s + 1)
                    return true
                }
                push(C4Lexer.attribute)
                p += 1
                return true
            }
            if t[p] == ch(")") {
                pop()
                pop()
                p += 1
                return true
            }
            return false
        case C4Lexer.attribute:
            if p >= n { return endOfInput() }
            let c = t[p]
            if c == ch(")") {
                pop()
                pop()
                p += 1
                return true
            }
            if c == ch(",") {
                if p + 1 < n && t[p + 1] == ch(",") {
                    emit(C4Tok.attributeEmpty, p, p + 2)
                    return true
                }
                p += 1
                return true
            }
            let s = spaces(p)
            if s < n && t[s] == ch("\"") {
                if s + 1 < n && t[s + 1] == ch("\"") {
                    emit(C4Tok.attributeEmpty, p, s + 2)
                    return true
                }
                push(C4Lexer.string)
                p = s + 1
                return true
            }
            if s < n && t[s] == ch("$") {
                push(C4Lexer.stringKv)
                p = s + 1
                return true
            }
            // `[^,]+`.
            var e = p
            while e < n && t[e] != ch(",") { e += 1 }
            emit(C4Tok.str, p, e)
            return true
        case C4Lexer.string:
            if p < n && t[p] == ch("\"") {
                pop()
                p += 1
                return true
            }
            var e = p
            while e < n && t[e] != ch("\"") { e += 1 }
            emit(C4Tok.str, p, e)
            return true
        case C4Lexer.stringKv:
            // `[^=]*`, which may be empty.
            var e = p
            while e < n && t[e] != ch("=") { e += 1 }
            push(C4Lexer.stringKvKey)
            emit(C4Tok.strKey, p, e)
            return true
        case C4Lexer.stringKvKey:
            if p >= n { return endOfInput() }
            if t[p] != ch("=") { return false }
            let s = spaces(p + 1)
            if s >= n || t[s] != ch("\"") { return false }
            pop()
            push(C4Lexer.stringKvValue)
            p = s + 1
            return true
        case C4Lexer.stringKvValue:
            if p >= n { return endOfInput() }
            if t[p] == ch("\"") {
                pop()
                pop()
                p += 1
                return true
            }
            var e = p
            while e < n && t[e] != ch("\"") { e += 1 }
            emit(C4Tok.strValue, p, e)
            return true
        case C4Lexer.accTitleState, C4Lexer.accDescrState:
            // `(?!\n|;|#)*[^\n]*`, which may be empty.
            let e = MermaidLexing.lineEnd(t, p)
            let type = state == C4Lexer.accTitleState ? C4Tok.accTitleValue : C4Tok.accDescrValue
            pop()
            emit(type, p, e)
            return true
        default:
            // acc_descr_multiline: `[\}]` pops, `[^\}]*` is the value (empty at the end).
            if p < n && t[p] == ch("}") {
                pop()
                p += 1
                return true
            }
            let e = MermaidLexing.blockValueEnd(t, p)
            emit(C4Tok.accDescrMultilineValue, p, e)
            return true
        }
    }

    /// No rule reads the end in this state: Jison's own end, which `tokenize` emits next.
    private func endOfInput() -> Bool { true }

    private func initial() -> Bool {
        if p >= n {
            emit(C4Tok.eof, n, n)
            return true
        }
        // `.*direction\s+(TB|BT|RL|LR)[^\n]*`.
        let d = direction.match(p)
        if d >= 0 {
            emit(C4Tok.direction, p, d)
            return true
        }
        // `title\s[^#\n;]+` and `accDescription\s[^#\n;]+`.
        if MermaidLexing.startsWith(t, "title", p) {
            let e = valueAfter(p + 5)
            if e >= 0 {
                emit(C4Tok.title, p, e)
                return true
            }
        }
        if MermaidLexing.startsWith(t, "accDescription", p) {
            let e = valueAfter(p + 14)
            if e >= 0 {
                emit(C4Tok.accDescription, p, e)
                return true
            }
        }
        let title = MermaidLexing.accTitleStart(t, p)
        if title >= 0 {
            push(C4Lexer.accTitleState)
            emit(C4Tok.accTitle, p, title)
            return true
        }
        let descr = MermaidLexing.accDescrStart(t, p)
        if descr >= 0 {
            push(C4Lexer.accDescrState)
            emit(C4Tok.accDescr, p, descr)
            return true
        }
        let block = MermaidLexing.accDescrBlockStart(t, p)
        if block >= 0 {
            push(C4Lexer.accDescrMultiline)
            p = block
            return true
        }
        // `%%[^\n]*(\r?\n?)+`: the rest of the line and every line break after it.
        if MermaidLexing.startsWith(t, "%%", p) {
            var e = MermaidLexing.lineEnd(t, p + 2)
            while e < n && (t[e] == ch("\n") || t[e] == ch("\r")) { e += 1 }
            p = e
            return true
        }
        // `\s*(\r?\n)+` (through the last line break of the white space here), else `\s+`.
        if CharClasses.isJsSpace(t[p]) {
            var e = p
            var lastBreak = -1
            while e < n && CharClasses.isJsSpace(t[e]) {
                if t[e] == ch("\n") { lastBreak = e }
                e += 1
            }
            if lastBreak >= 0 {
                emit(C4Tok.newline, p, lastBreak + 1)
                return true
            }
            p = e
            return true
        }
        // The keywords, each ending at `\b`.
        let w = MermaidLexing.wordEnd(t, p)
        if w > p {
            for k in C4Tok.headers.indices where w - p == C4Tok.headers[k].utf16.count && MermaidLexing.startsWith(t, C4Tok.headers[k], p) {
                emit(C4Tok.header, p, w, k)
                return true
            }
            for k in C4Tok.keywords.indices {
                let word = C4Tok.keywords[k].word
                if w - p == word.utf16.count && MermaidLexing.startsWith(t, word, p) {
                    push(C4Lexer.element)
                    emit(C4Tok.keyword, p, w, k)
                    return true
                }
            }
        }
        if t[p] == ch("{") {
            emit(C4Tok.lbrace, p, p + 1)
            return true
        }
        if t[p] == ch("}") {
            emit(C4Tok.rbrace, p, p + 1)
            return true
        }
        return false
    }

    /// After `title` or `accDescription` at `q`: one white space character and `[^#\n;]+`; the end, or -1.
    private func valueAfter(_ q: Int) -> Int {
        if q >= n || !CharClasses.isJsSpace(t[q]) { return -1 }
        var e = q + 1
        while e < n && t[e] != ch("#") && t[e] != ch("\n") && t[e] != ch(";") { e += 1 }
        return e > q + 1 ? e : -1
    }

    private static let initialState = 0
    private static let element = 1
    private static let attribute = 2
    private static let string = 3
    private static let stringKv = 4
    private static let stringKvKey = 5
    private static let stringKvValue = 6
    private static let accTitleState = 7
    private static let accDescrState = 8
    private static let accDescrMultiline = 9
}
