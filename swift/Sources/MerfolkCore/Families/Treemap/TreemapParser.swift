// The treemap lexer and parser: internal. Port changes line by line to TreemapParser.kt.
//
// Mermaid 12.2.0 parses treemaps with a Langium grammar (packages/parser/src/language/treemap/
// treemap.langium, its value converter and token builder) and fills TreeMapDB from the tree
// (diagrams/treemap/parser.ts, db.ts and utils.ts' buildHierarchy; MIT, Copyright (c) 2014 - 2022 Knut
// Sveidqvist; see THIRD_PARTY_NOTICES.md). Mermaid rejects the source on any lexer or parser error;
// the grammar's validator (one root) is never run, and populate throws on nothing.
//
// The grammar does not import Mermaid's common terminals, and its lexer is Chevrotain's as Langium
// builds it, the token types tried in the grammar's order (checked against the generated lexer):
// ACC_DESCR, ACC_TITLE and TITLE (each with the spaces and tabs before it), TREEMAP_KEYWORD
// (`treemap-beta` or `treemap`, no word boundary), CLASS_DEF (`classDef`, white space, a name of two or
// more word characters, then optionally white space and anything to a `;` or the line's end, then an
// optional `;`; `\s` runs across line breaks), `:::`, `:`, `,`, INDENTATION (`[ \t]+`; the hidden
// white space rule after it never matches), the hidden comment (`%%` to the line's end) and line break
// (`\r?\n`), ID2 (`[a-zA-Z_][a-zA-Z0-9_]*`), NUMBER2 (`[0-9_.,]+`) and STRING2 (`"[^"]*"` or `'[^']*'`,
// across lines, no escapes). Where none matches, characters are skipped until one does, and that run is
// a lexer error.
//
// Line breaks are hidden, so a row is its tokens wherever the lines break: the header, then any number
// of `title`, `accTitle`, `accDescr` and rows. A row is INDENTATION (optional: its length is the row's
// level), then a `classDef` or an item: a leaf `"name" [ws] (':' | ',') [ws] number [':::' class]` or a
// section `"name" [':::' class]`. White space anywhere but before an item is a token too: white space at
// a line's end indents the next row, and before an indented row, or at the end of the source, it is a
// parse error. Mermaid's cleanupText has run first, in MermaidSource: inside an HTML tag, `="…"` is
// `='…'`.

final class TreemapParser {
    private let ctx: ParseContext
    // The text after Mermaid's cleanupText (MermaidSource rewrites attribute quotes in tags).
    private let text: [UInt16]
    private let n: Int
    private let t: LangiumTerminals

    // The current token, and whether a line break (or a comment) came before it.
    private var kind = TreemapParser.eof
    private var tokStart = 0
    private var tokEnd = 0
    private var lineBefore = false
    private var pos = 0
    private var prevEnd = 0
    private var errorWhy = LangiumTerminals.plain

    // The token after it, read ahead by `peek`.
    private var peeked = false
    private var peekKind = TreemapParser.eof
    private var peekStart = 0
    private var peekEnd = 0
    private var peekLine = false
    private var peekPos = 0
    private var peekWhy = LangiumTerminals.plain

    // The rows, as Langium builds them: the items in order, with their rows' ranges.
    private var names: [String] = []
    private var leaf: [Bool] = []
    private var values: [Double?] = []
    private var classes: [String?] = []
    private var levels: [Int] = []
    private var rowStarts: [Int] = []
    private var rowEnds: [Int] = []

    // The classDefs: names in the order first defined, their declarations as addClass splits them.
    private var classNames: [String] = []
    private var classStyles: [[String]] = []
    private var classIndex: [[UInt16]: Int] = [:] // lookup only, never iterated

    private var title: String?
    private var accTitle: String?
    private var accDescr: String?

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = ctx.text
        n = text.count
        t = LangiumTerminals(text, ctx.virtualNewline)
    }

    private var faulted: Bool { ctx.faulted || t.fault }

    private func at(_ i: Int) -> UInt16 { text.checked(i, or: 0, fault: &ctx.fault) }

    private func slice(_ s: Int, _ e: Int) -> [UInt16] { text.checkedSlice(s, e, fault: &ctx.fault) }

    func parse() -> ParseResult {
        let section = TreemapConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        advance()
        header()
        while !ctx.stopped && !faulted {
            if !ctx.step(tokStart) { break }
            switch kind {
            case TreemapParser.eof: return finish(reader, section)
            case TreemapParser.titleKind, TreemapParser.accTitleKind, TreemapParser.accDescrKind: textStatement()
            case TreemapParser.indent, TreemapParser.string, TreemapParser.classDefKind: row()
            default:
                let s = tokStart
                problem(statementMessage())
                skip(s)
            }
        }
        return finish(reader, section)
    }

    private func finish(_ reader: ConfigReader?, _ section: TreemapConfigSection) -> ParseResult {
        if t.fault { ctx.fault = true }
        ctx.holdFrom(t.heldFrom)
        if ctx.rejected || ctx.faulted { return ctx.result(nil) }
        guard let model = populate(reader, section) else { return ctx.result(nil) }
        return ctx.result(.treemap(model))
    }

    // ---- Statements ----

    private func header() {
        let s = tokStart
        if kind != TreemapParser.keyword {
            problem("Expected 'treemap' or 'treemap-beta', found \(describe())")
            if ctx.stopped { return }
            skip(s)
            return
        }
        let e = tokEnd
        advance()
        // `treemap` may still become `treemap-beta`: complete once something follows it.
        ctx.addStatement(s, e, .header, kind != TreemapParser.eof)
    }

    /// `title`, `accTitle` or `accDescr`: Langium keeps the last of each; populateCommonDb sets only a non-empty one.
    private func textStatement() {
        let s = tokStart
        let e = tokEnd
        let k = kind
        // The token holds the spaces and tabs before the word.
        var w = s
        while w < n && (text[w] == ch(" ") || text[w] == ch("\t")) { w += 1 }
        let value: String
        switch k {
        case TreemapParser.titleKind: value = t.titleValue(w, e)
        case TreemapParser.accTitleKind: value = t.accTitleValue(w, e)
        default: value = t.accDescrValue(w, e)
        }
        advance()
        // A line runs to its end, so it is complete once a real line break (or a `%%`) ends it; a block at its `}`.
        let complete = e < ctx.virtualNewline || (k == TreemapParser.accDescrKind && at(e - 1) == ch("}"))
        ctx.addStatement(w, e, k == TreemapParser.titleKind ? .title : .accessibility, complete)
        let v: String? = value.isEmpty ? nil : value
        switch k {
        case TreemapParser.titleKind: title = v
        case TreemapParser.accTitleKind: accTitle = v
        default: accDescr = v
        }
    }

    /// A row: its indentation, then a `classDef` or an item.
    private func row() {
        let s = tokStart
        var level = 0
        if kind == TreemapParser.indent {
            level = tokEnd - tokStart
            let first = tokStart
            let firstEnd = tokEnd
            advance()
            if kind == TreemapParser.eof || (lineBefore && kind != TreemapParser.string && kind != TreemapParser.classDefKind) {
                // White space at a line's end (or the source's) before more of it, a title or nothing:
                // Mermaid's grammar has no rule for an indentation there.
                let message: String
                switch kind {
                case TreemapParser.eof: message = "White space at the end of the source: Mermaid rejects it"
                case TreemapParser.indent:
                    message = "White space at the end of a line before an indented row: Mermaid reads it as more of the row's indentation and rejects it"
                default: message = "White space at the end of a line before \(describe()): Mermaid reads it as an indentation and rejects it"
                }
                ctx.problem(TreemapParser.trailingWhiteSpace, message, first, firstEnd)
                if ctx.stopped { return }
                if kind != TreemapParser.indent {
                    // Lenient: the white space is dropped; what follows is read on its own.
                    ctx.addStatement(s, firstEnd, .skipped, kind != TreemapParser.eof)
                    return
                }
                // Lenient: the row's own line's indentation.
                while kind == TreemapParser.indent && !faulted {
                    level = tokEnd - tokStart
                    advance()
                }
                if kind == TreemapParser.eof {
                    ctx.addStatement(s, firstEnd, .skipped, false)
                    return
                }
            }
        }
        switch kind {
        case TreemapParser.classDefKind: classDef(s)
        case TreemapParser.string: item(s, level)
        default:
            problem("Expected a quoted name or 'classDef' after the indentation, found \(describe())")
            skip(s)
        }
    }

    /// `"name"`, then for a leaf `: value` (or `, value`), then `:::class`.
    private func item(_ s: Int, _ level: Int) {
        let name = utf16String(slice(tokStart + 1, tokEnd - 1))
        advance()
        let isLeaf = kind == TreemapParser.sep || kind == TreemapParser.comma
            || (kind == TreemapParser.indent && (peek() == TreemapParser.sep || peekKind == TreemapParser.comma))
        var value: Double?
        if isLeaf {
            if kind == TreemapParser.indent { advance() }
            advance()
            if kind == TreemapParser.indent { advance() }
            if kind != TreemapParser.number {
                problem("Expected a number after the ':', found \(describe())")
                skip(s)
                return
            }
            // Langium's value converter: parseFloat of the digits without their commas.
            value = JsNumber.parseFloat(utf16String(slice(tokStart, tokEnd).filter { $0 != ch(",") }))
            advance()
        }
        var cls: String?
        if kind == TreemapParser.styleSep {
            advance()
            if kind != TreemapParser.id {
                problem("Expected a class name after ':::', found \(describe())")
                skip(s)
                return
            }
            cls = utf16String(slice(tokStart, tokEnd))
            advance()
        }
        let e = prevEnd
        // Complete once a token follows that cannot continue it (white space then nothing may still
        // turn a section into a leaf).
        let complete = kind != TreemapParser.eof && !(kind == TreemapParser.indent && peek() == TreemapParser.eof)
        ctx.addStatement(s, e, .declaration, complete)
        // The next token on its line may still complete it (`"a" "b"`: the second starts once its quote
        // comes), so the streaming session parses again however the text grows.
        if !complete { ctx.holdIfLast(e) }
        names.append(name)
        leaf.append(isLeaf)
        values.append(value)
        classes.append(cls)
        levels.append(level)
        rowStarts.append(s)
        rowEnds.append(e)
    }

    /// `classDef name styles;`: Mermaid's addClass, run before any item reads it.
    private func classDef(_ s: Int) {
        let ts = tokStart
        let te = tokEnd
        var i = ts + TreemapParser.classDefWord.utf16.count
        while i < te && CharClasses.isJsSpace(text[i]) { i += 1 }
        let nameStart = i
        while i < te && TreemapParser.isWordChar(text[i]) { i += 1 }
        let name = utf16String(slice(nameStart, i))
        var style: [UInt16] = []
        var styleStart = i
        if i < te && CharClasses.isJsSpace(text[i]) {
            while i < te && CharClasses.isJsSpace(text[i]) { i += 1 }
            styleStart = i
            while i < te && text[i] != ch(";") && text[i] != ch("\n") && text[i] != ch("\r") { i += 1 }
            style = slice(styleStart, i)
        }
        advance()
        // A line break inside the token: the name's line had no styles, so the next line became them.
        var lineBreak = false
        var b = styleStart - 1
        while b >= nameStart && b < n {
            if text[b] == ch("\n") {
                lineBreak = true
                break
            }
            b -= 1
        }
        if !style.isEmpty && lineBreak {
            ctx.warning(
                TreemapParser.classDefSpansLines,
                "'classDef \(name)' has no styles on its line, so Mermaid reads the next line as its styles; what is on that line is not drawn",
                ts, te
            )
        }
        // Complete at its `;`, or once its line has ended.
        ctx.addStatement(s, te, .style, te < ctx.virtualNewline || at(te - 1) == ch(";"))
        addClass(name, style, ts, te)
    }

    /// TreeMapDB.addClass: `\,` kept, every other `,` a `;`, split at `;`; the declarations added to the class's.
    private func addClass(_ name: String, _ style: [UInt16], _ start: Int, _ end: Int) {
        // `\,` as `§§§`, then `,` as `;`, then `§§§` back as `,`, as Mermaid's replaces run.
        let marker: [UInt16] = [0x00a7, 0x00a7, 0x00a7]
        var marked: [UInt16] = []
        var i = 0
        while i < style.count {
            if style[i] == ch("\\") && i + 1 < style.count && style[i + 1] == ch(",") {
                marked.append(contentsOf: marker)
                i += 2
                continue
            }
            marked.append(style[i] == ch(",") ? ch(";") : style[i])
            i += 1
        }
        var declarations: [String] = []
        var current: [UInt16] = []
        i = 0
        while i <= marked.count {
            if i == marked.count || marked[i] == ch(";") {
                declarations.append(utf16String(current))
                current = []
                i += 1
                continue
            }
            if i + 2 < marked.count && marked[i] == 0x00a7 && marked[i + 1] == 0x00a7 && marked[i + 2] == 0x00a7 {
                current.append(ch(","))
                i += 3
                continue
            }
            current.append(marked[i])
            i += 1
        }
        if !ctx.charge(StoreCharge.units(declarations.count)) { return }
        let key = Array(name.utf16)
        var k = classIndex[key] ?? -1
        if k < 0 {
            k = classNames.count
            classIndex[key] = k
            classNames.append(name)
            classStyles.append([])
        }
        for d in declarations {
            classStyles[k].append(d)
            if let problem = ElementStyles.problem(d) { ctx.warning(.invalidStyleValue, problem, start, end) }
        }
    }

    private func statementMessage() -> String {
        switch kind {
        case TreemapParser.keyword: return "'\(utf16String(slice(tokStart, tokEnd)))' only belongs at the start"
        default:
            return "Expected an item such as \"name\": 10, a section \"name\", 'classDef', a title or an accessibility statement, found \(describe())"
        }
    }

    // ---- TreeMapDB ----

    /// Mermaid's populate: the classDefs first, then each item's level (its indentation), name, value
    /// and class, and buildHierarchy's tree: an item goes under the last section before it with a lower
    /// level, else to the top; a leaf holds nothing. Nil when a limit stops the parse.
    private func populate(_ reader: ConfigReader?, _ section: TreemapConfigSection) -> TreemapModel? {
        let count = names.count
        var parents = [Int](repeating: 0, count: count)
        var depths = [Int](repeating: 0, count: count)
        var childLists: [[Int]] = []
        childLists.reserveCapacity(count)
        var roots: [Int] = []
        // The open sections, innermost last: node index and level.
        var stackNode = [Int](repeating: 0, count: count)
        var stackLevel = [Int](repeating: 0, count: count)
        var top = 0
        for k in 0..<count {
            if !ctx.charge(1) { return nil }
            let rs = rowStarts.checked(k, or: 0, fault: &ctx.fault)
            let re = rowEnds.checked(k, or: 0, fault: &ctx.fault)
            if ctx.overLimit(k, ctx.limits.maxNodes, .tooManyNodes, "treemap items", rs, re) { return nil }
            let level = levels.checked(k, or: 0, fault: &ctx.fault)
            while top > 0 && stackLevel[top - 1] >= level { top -= 1 }
            if ctx.overLimit(top, ctx.limits.maxSubgraphDepth, .subgraphsTooDeep, "levels of nested sections", rs, re) { return nil }
            childLists.append([])
            if top == 0 {
                parents[k] = -1
                roots.append(k)
            } else {
                parents[k] = stackNode[top - 1]
                childLists[stackNode[top - 1]].append(k)
            }
            depths[k] = top
            if !leaf.checked(k, or: true, fault: &ctx.fault) {
                stackNode[top] = k
                stackLevel[top] = level
                top += 1
            }
        }
        var nodes: [TreemapNode] = []
        nodes.reserveCapacity(count)
        for k in 0..<count {
            let cls = classes.checked(k, or: nil, fault: &ctx.fault)
            let styleIndex = cls.flatMap { classIndex[Array($0.utf16)] }
            let styles: [String] = styleIndex.map { classStyles[$0] } ?? []
            let isLeaf = leaf.checked(k, or: true, fault: &ctx.fault)
            let id = (isLeaf ? "leaf:" : "section:") + String(k)
            nodes.append(
                TreemapNode(
                    names[k], isLeaf, values.checked(k, or: nil, fault: &ctx.fault), cls, styles, parents[k], childLists[k], depths[k],
                    levels.checked(k, or: 0, fault: &ctx.fault), id,
                    ctx.range(rowStarts.checked(k, or: 0, fault: &ctx.fault), rowEnds.checked(k, or: 0, fault: &ctx.fault))
                )
            )
        }
        var defs: [TreemapClassDef] = []
        for k in classNames.indices where k < classStyles.count { defs.append(TreemapClassDef(classNames[k], classStyles[k])) }
        let fmTitle = reader?.title
        return TreemapModel(
            nodes, roots, classDefs: defs, title: title, accTitle: accTitle, accDescr: accDescr,
            frontmatterTitle: (fmTitle?.isEmpty ?? true) ? nil : fmTitle, settings: section.settings(), themeVariables: reader?.themeVariables() ?? []
        )
    }

    // ---- Problems ----

    /// The problem at the current token: a lexer error as such, otherwise `message`.
    private func problem(_ message: String) {
        if kind == TreemapParser.error {
            switch errorWhy {
            case LangiumTerminals.unclosedDouble:
                ctx.problem(.unterminated, "A quoted text is not closed with '\"'", tokStart, tokStart + 1)
            case LangiumTerminals.unclosedSingle:
                ctx.problem(.unterminated, "A quoted text is not closed with \"'\"", tokStart, tokStart + 1)
            case LangiumTerminals.unclosedDescription:
                ctx.problem(.unterminated, "An accessibility description is not closed with '}'", tokStart, tokEnd)
            default:
                ctx.problem(.unrecognizedText, "Unrecognized text \(describe())", tokStart, tokEnd)
            }
            return
        }
        ctx.problem(.unexpectedToken, message, tokStart, tokEnd)
    }

    /// Lenient mode's skip over a statement that began at `s` and failed at the current token: on from
    /// the first line that starts after `s`'s (read again from there when the statement ran past it),
    /// recorded as skipped. It is incomplete when the input ended first or an unterminated quote made it
    /// fail: more text may mend it. It is incomplete too when it ran past its line, as it is recorded only
    /// to its line's end: a streaming cut there would read that line alone as a row the whole text drops.
    private func skip(_ s: Int) {
        if ctx.stopped { return }
        var cutShort = kind == TreemapParser.error && errorWhy != LangiumTerminals.plain
        // The line the statement's first word is on (past an indentation that ends the line before).
        var q = s
        while q < n && (text[q] == ch(" ") || text[q] == ch("\t") || text[q] == ch("\n") || text[q] == ch("\r")) { q += 1 }
        var lineEnd = -1
        var j = q
        while j < n {
            if text[j] == ch("\n") {
                lineEnd = j
                break
            }
            j += 1
        }
        if kind != TreemapParser.eof && lineEnd >= 0 && lineEnd < tokStart {
            if lineBefore {
                // It failed at the first token of a later line: what starts a statement is read as one;
                // anything else has had its problem reported, and its line is skipped with it.
                if kind == TreemapParser.string || kind == TreemapParser.indent || kind == TreemapParser.classDefKind
                    || kind == TreemapParser.titleKind || kind == TreemapParser.accTitleKind || kind == TreemapParser.accDescrKind
                {
                    addStatementSkipped(s, prevEnd, true)
                    return
                }
            } else {
                // The statement ran onto later lines: go on from the first of them. Its span ends at its
                // line's end, where its line alone may read as a row, so the stream holds it to the end.
                addStatementSkipped(s, lineEnd, false)
                reset(lineEnd + 1)
                return
            }
        }
        // The rest of the statement's line.
        if kind != TreemapParser.eof { advance() }
        while kind != TreemapParser.eof && !lineBefore && !faulted {
            if kind == TreemapParser.error && errorWhy != LangiumTerminals.plain { cutShort = true }
            advance()
        }
        let complete = kind != TreemapParser.eof && !cutShort
        addStatementSkipped(s, prevEnd, complete)
        // More text on its line may still mend it (`"a":` then ` 1`, a quote closed), so the streaming
        // session parses again however the text grows.
        if !complete { ctx.holdIfLast(prevEnd) }
    }

    private func addStatementSkipped(_ s: Int, _ e: Int, _ complete: Bool) {
        ctx.addStatement(s, e > s ? e : s, .skipped, complete)
    }

    private func describe() -> String {
        switch kind {
        case TreemapParser.eof: return "the end of the input"
        case TreemapParser.indent: return "white space"
        default: return "'" + ctx.quote(slice(tokStart, tokEnd)) + "'"
        }
    }

    // ---- Lexer ----

    /// Reads the next visible token into `kind`, `tokStart` and `tokEnd`, skipping hidden ones.
    private func advance() {
        prevEnd = tokEnd
        if peeked {
            peeked = false
            kind = peekKind
            tokStart = peekStart
            tokEnd = peekEnd
            lineBefore = peekLine
            pos = peekPos
            errorWhy = peekWhy
            return
        }
        lex()
    }

    /// Lexing goes on from `p` (a line's start), as if the tokens before it had been read.
    private func reset(_ p: Int) {
        peeked = false
        pos = p
        tokEnd = p
        lex()
        lineBefore = true
    }

    /// The kind of the token after the current one, read ahead (its place in the peek fields).
    private func peek() -> Int {
        if peeked { return peekKind }
        let k = kind
        let s = tokStart
        let e = tokEnd
        let l = lineBefore
        let w = errorWhy
        let p = pos
        lex()
        peekKind = kind
        peekStart = tokStart
        peekEnd = tokEnd
        peekLine = lineBefore
        peekPos = pos
        peekWhy = errorWhy
        peeked = true
        kind = k
        tokStart = s
        tokEnd = e
        lineBefore = l
        errorWhy = w
        pos = p
        return peekKind
    }

    private func lex() {
        var line = false
        while true {
            if pos >= n || faulted {
                kind = TreemapParser.eof
                tokStart = n
                tokEnd = n
                lineBefore = line
                return
            }
            let m = match(pos)
            if m.matched {
                if matched == TreemapParser.hidden {
                    line = true
                    pos = m.end
                    continue
                }
                kind = matched
                tokStart = pos
                tokEnd = m.end
                lineBefore = line
                pos = m.end
                return
            }
            // A lexer error: skip characters until some rule matches again.
            let s = pos
            errorWhy = m.failure
            var p = pos + 1
            while p < n && !match(p).matched { p += 1 }
            kind = TreemapParser.error
            tokStart = s
            tokEnd = p
            lineBefore = line
            pos = p
            return
        }
    }

    /// What `match` matched: a token kind or `hidden`.
    private var matched = TreemapParser.eof

    /// The end of the first rule that matches at `p` (its kind in `matched`), or why none does: the
    /// reason of the last matcher tried that gave one (LangiumTerminals' rule).
    private func match(_ p: Int) -> TerminalMatch {
        var failed = TerminalMatch.noMatch
        let c = at(p)
        // ACC_DESCR, ACC_TITLE and TITLE, each with the spaces and tabs before its word.
        if c == ch(" ") || c == ch("\t") || c == ch("a") || c == ch("t") {
            var w = p
            while w < n && (text[w] == ch(" ") || text[w] == ch("\t")) { w += 1 }
            if w < n && text[w] == ch("a") {
                let d = t.accDescrEnd(w)
                if d.matched {
                    matched = TreemapParser.accDescrKind
                    return d
                }
                failed = d
                let e = t.accTitleEnd(w)
                if e >= 0 {
                    matched = TreemapParser.accTitleKind
                    return TerminalMatch(e)
                }
            }
            if w < n && text[w] == ch("t") {
                let e = t.titleEnd(w)
                if e >= 0 {
                    matched = TreemapParser.titleKind
                    return TerminalMatch(e)
                }
            }
        }
        if c == ch("t") {
            if MermaidSource.startsWith(text, TreemapParser.keywordBeta, p) {
                matched = TreemapParser.keyword
                return TerminalMatch(p + TreemapParser.keywordBeta.utf16.count)
            }
            if MermaidSource.startsWith(text, TreemapParser.keywordWord, p) {
                matched = TreemapParser.keyword
                return TerminalMatch(p + TreemapParser.keywordWord.utf16.count)
            }
        }
        if c == ch("c") {
            let e = classDefEnd(p)
            if e >= 0 {
                matched = TreemapParser.classDefKind
                return TerminalMatch(e)
            }
        }
        if c == ch(":") {
            if p + 2 < n && text[p + 1] == ch(":") && text[p + 2] == ch(":") {
                matched = TreemapParser.styleSep
                return TerminalMatch(p + 3)
            }
            matched = TreemapParser.sep
            return TerminalMatch(p + 1)
        }
        if c == ch(",") {
            matched = TreemapParser.comma
            return TerminalMatch(p + 1)
        }
        if c == ch(" ") || c == ch("\t") {
            matched = TreemapParser.indent
            return TerminalMatch(t.whitespaceEnd(p))
        }
        if c == ch("%") && p + 1 < n && text[p + 1] == ch("%") {
            // `%%[^\n]*`.
            var e = p + 2
            while e < n && text[e] != ch("\n") { e += 1 }
            matched = TreemapParser.hidden
            return TerminalMatch(e)
        }
        if c == ch("\n") || c == ch("\r") {
            let e = t.newlineEnd(p)
            if e >= 0 {
                matched = TreemapParser.hidden
                return TerminalMatch(e)
            }
        }
        if (c >= ch("a") && c <= ch("z")) || (c >= ch("A") && c <= ch("Z")) || c == ch("_") {
            var e = p + 1
            while e < n && TreemapParser.isWordChar(text[e]) { e += 1 }
            matched = TreemapParser.id
            return TerminalMatch(e)
        }
        if (c >= ch("0") && c <= ch("9")) || c == ch(".") {
            var e = p + 1
            while e < n && ((text[e] >= ch("0") && text[e] <= ch("9")) || text[e] == ch("_") || text[e] == ch(".") || text[e] == ch(",")) { e += 1 }
            matched = TreemapParser.number
            return TerminalMatch(e)
        }
        if c == ch("\"") || c == ch("'") {
            var close = -1
            var j = p + 1
            while j < n {
                if text[j] == c {
                    close = j
                    break
                }
                j += 1
            }
            if close >= 0 {
                matched = TreemapParser.string
                return TerminalMatch(close + 1)
            }
            failed = TerminalMatch.failed(c == ch("\"") ? LangiumTerminals.unclosedDouble : LangiumTerminals.unclosedSingle)
        }
        return failed
    }

    /// CLASS_DEF, `classDef\s+([a-zA-Z_][a-zA-Z0-9_]+)(?:\s+([^;\r\n]*))?(?:;)?`, at `p`, or -1. Every
    /// part after the name is optional and greedy, so the first match is the longest: all the white space
    /// after the name (line breaks too), then the rest of that line up to a `;`, then the `;`.
    private func classDefEnd(_ p: Int) -> Int {
        if !MermaidSource.startsWith(text, TreemapParser.classDefWord, p) { return -1 }
        var i = p + TreemapParser.classDefWord.utf16.count
        if i >= n || !CharClasses.isJsSpace(text[i]) { return -1 }
        while i < n && CharClasses.isJsSpace(text[i]) { i += 1 }
        if i >= n || !(TreemapParser.isWordChar(text[i]) && !(text[i] >= ch("0") && text[i] <= ch("9"))) { return -1 }
        let nameStart = i
        i += 1
        while i < n && TreemapParser.isWordChar(text[i]) { i += 1 }
        if i - nameStart < 2 { return -1 }
        if i < n && CharClasses.isJsSpace(text[i]) {
            while i < n && CharClasses.isJsSpace(text[i]) { i += 1 }
            while i < n && text[i] != ch(";") && text[i] != ch("\r") && text[i] != ch("\n") { i += 1 }
        }
        if i < n && text[i] == ch(";") { i += 1 }
        return i
    }

    private static func isWordChar(_ c: UInt16) -> Bool {
        (c >= ch("a") && c <= ch("z")) || (c >= ch("A") && c <= ch("Z")) || (c >= ch("0") && c <= ch("9")) || c == ch("_")
    }

    /// White space at the end of a line that Mermaid reads as an indentation no rule takes: before an
    /// indented row (two indentations in a row) or at the end of the source. Strict mode rejects the
    /// source, as Mermaid does; lenient mode warns and takes the row's own indentation.
    static var trailingWhiteSpace: DiagnosticCode { DiagnosticCode.family("MF1841") }

    /// A warning in both modes: a `classDef` with nothing after its name on its line, whose pattern's
    /// white space runs over the line break and takes the next line as its styles, as Mermaid reads it.
    static var classDefSpansLines: DiagnosticCode { DiagnosticCode.family("MF2841") }

    private static let eof = 0
    private static let keyword = 1
    private static let accDescrKind = 2
    private static let accTitleKind = 3
    private static let titleKind = 4
    private static let classDefKind = 5
    private static let styleSep = 6
    private static let sep = 7
    private static let comma = 8
    private static let indent = 9
    private static let id = 10
    private static let number = 11
    private static let string = 12
    private static let error = 13
    private static let hidden = 14

    private static let keywordWord = "treemap"
    private static let keywordBeta = "treemap-beta"
    private static let classDefWord = "classDef"
}

/// The `treemap:` settings Mermaid's renderer reads (`TreemapDiagramConfig`): `padding` (0 to 100 here),
/// `diagramPadding` (0 to 1,000), `nodeWidth` and `nodeHeight` (0 to 1,000; 0 is Mermaid's 960 by 500),
/// `showValues` (a boolean) and `valueFormat` (a string: a d3-format specifier, or Mermaid's `$` forms).
/// Any other key (`useMaxWidth`: the views fit anyway; `borderWidth`, `labelFontSize`, `valueFontSize`,
/// which Mermaid's renderer does not read), a value of the wrong kind or out of range, and a
/// `valueFormat` d3 cannot read (Mermaid formats with `,` then, or after a `$` fails to render; merfolk
/// formats with `,`), is an `MF2008` information.
final class TreemapConfigSection: ConfigSection {
    override var key: String { "treemap" }
    override var directiveConfigKey: String { "treemap" }

    var padding: Double?
    var diagramPadding: Double?
    var showValues: Bool?
    var nodeWidth: Double?
    var nodeHeight: Double?
    var valueFormat: String?

    override func clear() {
        padding = nil
        diagramPadding = nil
        showValues = nil
        nodeWidth = nil
        nodeHeight = nil
        valueFormat = nil
    }

    func settings() -> TreemapSettings {
        let d = TreemapSettings.defaults
        return TreemapSettings(
            padding: padding ?? d.padding, diagramPadding: diagramPadding ?? d.diagramPadding, showValues: showValues ?? d.showValues,
            nodeWidth: nodeWidth ?? d.nodeWidth, nodeHeight: nodeHeight ?? d.nodeHeight, valueFormat: valueFormat ?? d.valueFormat
        )
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                switch key {
                case "padding": padding = nil
                case "diagramPadding": diagramPadding = nil
                case "showValues": showValues = nil
                case "nodeWidth": nodeWidth = nil
                case "nodeHeight": nodeHeight = nil
                case "valueFormat": valueFormat = nil
                default: break
                }
                continue
            }
            readKey(key, "treemap." + key, v, reader, map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
        }
    }

    /// One key of the `treemap:` object.
    private func readKey(_ key: String, _ name: String, _ v: ConfigValue, _ reader: ConfigReader, _ keyStart: Int, _ keyEnd: Int) {
        // Why a value of a key merfolk reads is ignored, or nil when it is read.
        let why: String?
        switch key {
        case "padding":
            if let d = reader.clamped(name, v, 0.0, 100.0) {
                padding = d
                why = nil
            } else {
                why = TreemapConfigSection.notANumber
            }
        case "diagramPadding":
            if let d = reader.clamped(name, v, 0.0, 1000.0) {
                diagramPadding = d
                why = nil
            } else {
                why = TreemapConfigSection.notANumber
            }
        case "nodeWidth":
            if let d = reader.clamped(name, v, 0.0, 1000.0) {
                nodeWidth = d
                why = nil
            } else {
                why = TreemapConfigSection.notANumber
            }
        case "nodeHeight":
            if let d = reader.clamped(name, v, 0.0, 1000.0) {
                nodeHeight = d
                why = nil
            } else {
                why = TreemapConfigSection.notANumber
            }
        case "showValues":
            if v.kind == ConfigValue.bool { showValues = utf16String(v.text) == "true" }
            why = v.kind == ConfigValue.bool ? nil : "it is not true or false"
        case "valueFormat":
            if v.kind == ConfigValue.string {
                let text = utf16String(v.text)
                valueFormat = text
                if let problem = TreemapValues.problem(text) { reader.ignoredValue(name, problem, v.start, v.end) }
            }
            why = v.kind == ConfigValue.string ? nil : "it is not a string"
        default:
            reader.ignored(name, keyStart, keyEnd)
            why = nil
        }
        if let why { reader.ignoredValue(name, why, v.start, v.end) }
    }

    private static let notANumber = "it is not a number"
}
