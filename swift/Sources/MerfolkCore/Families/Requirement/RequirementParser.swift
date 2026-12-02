// The requirement diagram parser: internal. Port changes line by line to RequirementParser.kt.
//
// After Mermaid 12.2.0's requirementDiagram.jison grammar and RequirementDB (diagrams/requirement/,
// MIT License, Copyright (c) 2014 - 2022 Knut Sveidqvist), with obsidianmd/pele@3a2f075's hand-written
// parser and database (src/diagrams/requirement/parser.ts, db.ts; MIT License, Copyright (c) 2026
// kepano) as the guide; see THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics,
// statement spans, limits and lenient mode. What Mermaid does, kept:
// - Before `requirementDiagram` only `accTitle` and `accDescr`; the header needs a line break after it.
// - Statements need no separator between them; a requirement or element body needs a line break after
//   its `{` and after each field. A field given twice keeps its first value (the grammar is right
//   recursive, so the database sees the fields last to first). `risk` and `verifymethod` take their
//   keywords only (`high`, `test`, any case), the other fields a string.
// - A requirement or element declared again keeps its first fields (and gets the new `:::` classes).
// - `style a,b fill:red,stroke:blue` stops at the first name that is neither a requirement nor an
//   element; `class` and `:::` copy a class's styles when it is defined, `classDef` copies its styles
//   to every node that already has the class; `default` is every node's first class. A style is its
//   tokens joined without the spaces between them; `%` and `.` in one are errors.
// - A relationship may name what does not exist (Mermaid's renderer then fails; merfolk leaves the
//   line out of the drawing).

final class RequirementParser {
    private let ctx: ParseContext
    private let enc: ClassEntityText
    private let t: [UInt16]
    private var tokens = ReqTokens(types: [], starts: [], ends: [], texts: [], endState: 0)

    // The database.
    private var direction = FlowDirection.tb
    private var accTitle: String?
    private var accDescr: String?
    private var requirementNames: [[UInt16]] = []
    private var requirements: [[UInt16]: Node] = [:] // lookup only, never iterated
    private var elementNames: [[UInt16]] = []
    private var elements: [[UInt16]: Node] = [:] // lookup only, never iterated
    private var relationships: [RequirementRelationship] = []
    private var classIds: [[UInt16]] = []
    private var classes: [[UInt16]: ClassDef] = [:] // lookup only, never iterated

    /// A requirement or element as the database holds it, its classes and styles still growing.
    private final class Node {
        let name: String
        let type: String
        let fields: [String]
        let range: SourceRange
        var classes: [String] = ["default"]
        var styles: [String] = []

        /// `classes` as a set, for defineClass's `classes.includes(id)`.
        var classSet: Set<[UInt16]> = [Array("default".utf16)]

        init(_ name: String, _ type: String, _ fields: [String], _ range: SourceRange) {
            self.name = name
            self.type = type
            self.fields = fields
            self.range = range
        }
    }

    private final class ClassDef {
        let id: String
        var styles: [String] = []
        var textStyles: [String] = []

        init(_ id: String) { self.id = id }
    }

    // Where the appended line break is in the encoded text (its last character: anything from here on
    // is not in the source), and, in the parser's text, the line the next text may still turn into one
    // token (MermaidLexing.heldWordEnd: `direction`, `accTitle`, `accDescr`).
    private let sourceEnd: Int
    private let heldStart: Int
    private let heldEnd: Int

    // A problem already said that the input ended inside something.
    private var endReported = false

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        enc = ClassEntityText(ctx.text)
        t = enc.text
        sourceEnd = t.count - 1
        let held = ctx.heldWordEnd()
        heldEnd = held
        var h = held - 1
        while h >= 0 && ctx.char(h) != ch("\n") { h -= 1 }
        heldStart = h + 1
    }

    func parse() -> ParseResult {
        let reader = ctx.readConfig(RequirementFamily.configSection())
        if ctx.stopped { return ctx.result(nil) }
        var lexer = RequirementLexer(t)
        tokens = lexer.tokenize()
        var i = 0
        // `directive NEWLINE? …` before the header.
        while isDirective(type(i)) && !ctx.stopped {
            let next = statement(i)
            i = next < 0 ? skip(i, -next - 1) : next
            if type(i) == ReqTok.newline { i += 1 }
        }
        if ctx.stopped { return finish(reader) }
        if type(i) == ReqTok.rd && type(i + 1) == ReqTok.newline {
            ctx.addStatement(start(i), lineEnd(i + 1), .header, inSource(i + 1))
            i += 2
        } else {
            let at = type(i) == ReqTok.rd ? i + 1 : i
            // Mermaid's detector takes `requirement` and `requirementDiagramX`; its lexer does not.
            let message =
                type(i) == ReqTok.rd ? "Expected a line break after 'requirementDiagram', found \(describe(at))" : "Expected 'requirementDiagram', found \(describe(at))"
            problem(at, message)
            if ctx.stopped { return finish(reader) }
            i = skip(i, at)
        }
        // Tokens the work budget has been charged for: one unit per token passed, plus one per loop step.
        var charged = 0
        while !ctx.stopped {
            if !ctx.step(start(i), max(0, i - charged) + 1) { break }
            charged = max(charged, i)
            let k = type(i)
            if k == ReqTok.newline {
                i += 1
                continue
            }
            if k == ReqTok.eof || k == ReqTok.end {
                if k == ReqTok.end && !endReported {
                    // The input ended in the style state: Mermaid's grammar gets no EOF token.
                    problem(i, "Expected a line break, found the end of the input")
                }
                break
            }
            let next = statement(i)
            i = next < 0 ? skip(i, -next - 1) : next
        }
        return finish(reader)
    }

    private func finish(_ reader: ConfigReader?) -> ParseResult {
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        var reqs: [Requirement] = []
        for name in requirementNames {
            guard let n = requirements[name], n.fields.count == 4 else { continue }
            reqs.append(
                Requirement(
                    n.name, "requirement:" + n.name, n.type, n.fields[0], n.fields[1], n.fields[2], n.fields[3], n.classes, n.styles, n.range
                )
            )
        }
        var els: [RequirementElement] = []
        for name in elementNames {
            guard let n = elements[name], n.fields.count == 1 else { continue }
            els.append(RequirementElement(n.name, "element:" + n.name, n.type, n.fields[0], n.classes, n.styles, n.range))
        }
        var defs: [RequirementClassDef] = []
        for id in classIds {
            guard let c = classes[id] else { continue }
            defs.append(RequirementClassDef(c.id, c.styles, c.textStyles))
        }
        let model = RequirementModel(
            direction, reqs, els, relationships, classDefs: defs, accTitle: accTitle, accDescr: accDescr, title: reader?.title,
            themeVariables: reader?.themeVariables() ?? []
        )
        return ctx.result(.requirement(model))
    }

    // MARK: Tokens

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.types[i] : ReqTok.end }

    private func tokStart(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.starts[i] : t.count }

    private func tokEnd(_ i: Int) -> Int { i >= 0 && i < tokens.size ? tokens.ends[i] : t.count }

    /// Token `i`'s start in the parser's text.
    private func start(_ i: Int) -> Int { enc.start(tokStart(i)) }

    /// Token `i`'s end in the parser's text.
    private func end(_ i: Int) -> Int { enc.end(tokStart(i), tokEnd(i)) }

    /// `t[s..<e]`, checked.
    private func units(_ s: Int, _ e: Int) -> [UInt16] { t.checkedSlice(s, e, fault: &ctx.fault) }

    /// A string token's value, with Mermaid's entity placeholders turned back into `#name;`.
    private func value(_ i: Int) -> String {
        let raw: [UInt16]
        if i >= 0 && i < tokens.size, let v = tokens.texts[i] { raw = v } else { raw = units(tokStart(i), tokEnd(i)) }
        return utf16String(ClassEntityText.decode(raw))
    }

    private func isDirective(_ k: Int) -> Bool { k == ReqTok.accTitle || k == ReqTok.accDescr || k == ReqTok.accDescrBlock }

    private func isString(_ k: Int) -> Bool { k == ReqTok.unqString || k == ReqTok.qString }

    private func describe(_ i: Int) -> String {
        switch type(i) {
        case ReqTok.newline: return "a line break"
        case ReqTok.eof, ReqTok.end: return "the end of the input"
        case ReqTok.qString: return "\"" + ctx.quote(Array(value(i).utf16)) + "\""
        default: return "'" + ctx.quote(ClassEntityText.decode(units(tokStart(i), tokEnd(i)))) + "'"
        }
    }

    /// Whether the line break token `i` (or what ends the statement before it) is in the source.
    private func inSource(_ i: Int) -> Bool { type(i) == ReqTok.newline && tokStart(i) < sourceEnd }

    /// The end of the first line break of the NEWLINE token `i`, in the parser's text, or its start for another token.
    private func lineEnd(_ i: Int) -> Int {
        if type(i) != ReqTok.newline { return start(i) }
        let s = tokStart(i)
        var nl = s
        while nl < t.count && t[nl] != ch("\n") { nl += 1 }
        return enc.start(nl >= s && nl < tokEnd(i) ? nl + 1 : tokEnd(i))
    }

    /// Whether a statement whose last token is `last` is complete: the source holds what ends it, and its line is not held.
    private func completeAfter(_ last: Int) -> Bool {
        let e = end(last)
        if heldEnd >= 0 && e > heldStart && e <= heldEnd { return false }
        if type(last + 1) == ReqTok.end || type(last + 1) == ReqTok.eof { return false }
        // A string runs to what stops it: that must be in the source (not the appended line break).
        return tokStart(last + 1) < sourceEnd
    }

    /// Reports what is wrong at token `i`: a strict-mode error or a lenient warning.
    private func problem(_ i: Int, _ message: String) {
        let k = type(i)
        if k == ReqTok.error {
            let s = start(i)
            ctx.problem(.unrecognizedText, "Unrecognized text '" + utf16String(ctx.text.checkedSlice(s, end(i), fault: &ctx.fault)) + "'", s, end(i))
        } else if (k == ReqTok.end || k == ReqTok.eof || (k == ReqTok.qString && tokStart(i) >= sourceEnd))
            && tokens.endState == RequirementLexer.string
        {
            if endReported { return }
            endReported = true
            // The string the input ends inside: the last one that is not the empty one at the end.
            var s = i
            while s > 0 && (type(s) != ReqTok.qString || tokStart(s) >= t.count) { s -= 1 }
            let from = max(0, start(s) - 1)
            ctx.problem(.unterminated, "A quoted text is not closed with '\"'", from, max(from, ctx.virtualNewline))
        } else {
            if k == ReqTok.end || k == ReqTok.eof {
                if endReported { return }
                endReported = true
            }
            ctx.problem(.unexpectedToken, message, start(i), max(end(i), start(i)))
        }
    }

    /// After a problem at token `at` in the statement that starts at token `first`: in strict mode
    /// parsing has stopped; in lenient mode the rest of the line is skipped and recorded as a skipped
    /// statement. Returns the token to go on from.
    private func skip(_ first: Int, _ at: Int) -> Int {
        if ctx.stopped { return tokens.size }
        var k = at
        while type(k) != ReqTok.newline && type(k) != ReqTok.eof && type(k) != ReqTok.end { k += 1 }
        // A requirement or element whose header failed: its body goes with it, to its `}`.
        let head = type(first)
        if (head == ReqTok.element || (head >= ReqTok.requirement && head <= ReqTok.designConstraint)) && at < k {
            var opened = false
            for q in first..<k where type(q) == ReqTok.structStart { opened = true }
            if opened {
                var q = k
                while type(q) != ReqTok.structStop && type(q) != ReqTok.eof && type(q) != ReqTok.end { q += 1 }
                if type(q) == ReqTok.structStop {
                    ctx.addStatement(start(first), end(q), .skipped, tokStart(q) < sourceEnd)
                    return q + 1
                }
                k = q
            }
        }
        if type(k) != ReqTok.newline {
            ctx.addStatement(start(first), max(start(first), ctx.virtualNewline), .skipped, false)
            return k
        }
        ctx.addStatement(start(first), lineEnd(k), .skipped, inSource(k))
        return k + 1
    }

    // MARK: Statements

    /// One statement from token `i`: the index after it, or `-(at) - 1` for a problem at token `at`.
    private func statement(_ i: Int) -> Int {
        let k = type(i)
        if k == ReqTok.accTitle {
            let v = i + 1
            accTitle = MermaidLexing.accTitle(MermaidLexing.jsTrim(value(v)))
            ctx.addStatement(start(i), end(v), .accessibility, completeAfter(v))
            return v + 1
        }
        if k == ReqTok.accDescr {
            let v = i + 1
            accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(value(v)))
            ctx.addStatement(start(i), end(v), .accessibility, completeAfter(v))
            return v + 1
        }
        if k == ReqTok.accDescrBlock {
            // `accDescr {` (no token in Mermaid), its value (none when the block is empty), then `}`.
            var v = i + 1
            let hasValue = type(v) == ReqTok.accDescrMultilineValue
            let e = hasValue ? tokEnd(v) : tokEnd(i)
            if e >= t.count || t[e] != ch("}") {
                if !endReported {
                    endReported = true
                    ctx.problem(.unterminated, "An accessibility description is not closed with '}'", start(i), max(start(i), ctx.virtualNewline))
                }
                return -(i + 1) - 1
            }
            if hasValue {
                accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(value(v)))
                v += 1
            }
            ctx.addStatement(start(i), enc.start(e + 1), .accessibility, e < sourceEnd)
            return v
        }
        if k >= ReqTok.directionTb && k <= ReqTok.directionLr {
            switch k {
            case ReqTok.directionTb: direction = .tb
            case ReqTok.directionBt: direction = .bt
            case ReqTok.directionRl: direction = .rl
            default: direction = .lr
            }
            ctx.addStatement(start(i), end(i), .direction, completeAfter(i))
            return i + 1
        }
        if k >= ReqTok.requirement && k <= ReqTok.designConstraint { return block(i, true) }
        if k == ReqTok.element { return block(i, false) }
        if k == ReqTok.style || k == ReqTok.classDef || k == ReqTok.cssClass { return styleStatement(i) }
        if isString(k) { return relationship(i) }
        if k == ReqTok.title {
            problem(i, "Mermaid's requirement diagrams have no 'title' statement")
            return -i - 1
        }
        problem(i, "Expected a requirement, an element, a relationship or a style, found \(describe(i))")
        return -i - 1
    }

    /// A comma-separated list of names from token `i` (ALPHA, or a string): the index after them, or a problem.
    private func idList(_ i: Int, _ out: inout [String]) -> Int {
        var k = i
        while true {
            let tk = type(k)
            if tk != ReqTok.alpha && !isString(tk) {
                problem(k, "Expected a name, found \(describe(k))")
                return -k - 1
            }
            out.append(value(k))
            k += 1
            if type(k) != ReqTok.comma { return k }
            k += 1
        }
    }

    /// A requirement or element: its header, its body, then the database's addRequirement or addElement.
    private func block(_ first: Int, _ requirement: Bool) -> Int {
        var i = first
        let kind = type(i)
        i += 1
        if !isString(type(i)) {
            problem(i, "Expected the \(requirement ? "requirement" : "element")'s name, found \(describe(i))")
            return -i - 1
        }
        let name = value(i)
        let nameAt = i
        i += 1
        var classNames: [String] = []
        var hasClasses = false
        if type(i) == ReqTok.styleSeparator {
            hasClasses = true
            let next = idList(i + 1, &classNames)
            if next < 0 { return next }
            i = next
        }
        if type(i) != ReqTok.structStart {
            problem(i, "Expected '{' after the name, found \(describe(i))")
            return -i - 1
        }
        i += 1
        if type(i) != ReqTok.newline {
            problem(i, "Expected a line break after '{', found \(describe(i))")
            return -i - 1
        }
        i += 1
        // The body: fields, each on a line of its own, then `}`. The first of a repeated field wins.
        var fields = ["", "", "", ""]
        var given = [false, false, false, false]
        var closed = -1
        while !ctx.stopped {
            let k = type(i)
            if k == ReqTok.structStop {
                closed = i
                i += 1
                break
            }
            if k == ReqTok.newline {
                i += 1
                continue
            }
            if k == ReqTok.eof || k == ReqTok.end {
                if !endReported {
                    endReported = true
                    ctx.problem(
                        .unterminated, "The \(requirement ? "requirement" : "element") '\(ctx.quote(Array(name.utf16)))' is not closed with '}'",
                        start(first), max(start(first), ctx.virtualNewline)
                    )
                }
                if ctx.stopped { return tokens.size }
                break
            }
            let slot = field(k, requirement)
            var bad = -1
            if slot < 0 {
                let expected = requirement ? "'id', 'text', 'risk', 'verifymethod' or '}'" : "'type', 'docref' or '}'"
                problem(i, "Expected \(expected), found \(describe(i))")
                bad = i
            } else if type(i + 1) != ReqTok.colonSep {
                problem(i + 1, "Expected ':' after '\(ctx.quote(units(tokStart(i), tokEnd(i))))', found \(describe(i + 1))")
                bad = i + 1
            } else {
                let v = i + 2
                let vk = type(v)
                var text: String?
                if requirement && slot == 2 {
                    text = vk >= ReqTok.lowRisk && vk <= ReqTok.highRisk ? RequirementParser.risks[vk - ReqTok.lowRisk] : nil
                } else if requirement && slot == 3 {
                    text = vk >= ReqTok.verifyAnalysis && vk <= ReqTok.verifyTest ? RequirementParser.methods[vk - ReqTok.verifyAnalysis] : nil
                } else if isString(vk) {
                    text = value(v)
                }
                if let text {
                    if type(v + 1) != ReqTok.newline {
                        problem(v + 1, "Expected a line break after the field, found \(describe(v + 1))")
                        bad = v + 1
                    } else {
                        if slot < 4 && !given[slot] {
                            given[slot] = true
                            fields[slot] = text
                        }
                        i = v + 2
                    }
                } else {
                    let what: String
                    if requirement && slot == 2 {
                        what = "'low', 'medium' or 'high'"
                    } else if requirement && slot == 3 {
                        what = "'analysis', 'demonstration', 'inspection' or 'test'"
                    } else {
                        what = "a string"
                    }
                    problem(v, "Expected \(what), found \(describe(v))")
                    bad = v
                }
            }
            if bad >= 0 {
                if ctx.stopped { return tokens.size }
                // Lenient: the field's line is left out; the body goes on.
                var q = bad
                while type(q) != ReqTok.newline && type(q) != ReqTok.structStop && type(q) != ReqTok.eof && type(q) != ReqTok.end { q += 1 }
                i = q
            }
        }
        if ctx.stopped { return tokens.size }
        let endAt = closed >= 0 ? end(closed) : max(start(first), ctx.virtualNewline)
        let complete = closed >= 0 && tokStart(closed) < sourceEnd
        let range = ctx.range(start(first), end(nameAt))
        if closed < 0 {
            // Lenient: a body the input ends inside is left out.
            ctx.addStatement(start(first), endAt, .skipped, false)
            return i
        }
        let key = Array(name.utf16)
        if requirement {
            if requirements[key] == nil {
                if ctx.overLimit(requirements.count + elements.count, ctx.limits.maxNodes, .tooManyNodes, "requirements and elements", start(first), endAt) {
                    return tokens.size
                }
                let typeIndex = kind - ReqTok.requirement
                let typeName = typeIndex >= 0 && typeIndex < RequirementParser.types.count ? RequirementParser.types[typeIndex] : ""
                requirements[key] = Node(name, typeName, fields, range)
                requirementNames.append(key)
            }
        } else {
            if elements[key] == nil {
                if ctx.overLimit(requirements.count + elements.count, ctx.limits.maxNodes, .tooManyNodes, "requirements and elements", start(first), endAt) {
                    return tokens.size
                }
                elements[key] = Node(name, fields[0], [fields[1]], range)
                elementNames.append(key)
            }
        }
        if hasClasses { setClass([name], classNames) }
        ctx.addStatement(start(first), endAt, .declaration, complete)
        return i
    }

    /// The field a body token `k` names, by its place in the node's fields; -1 for none.
    private func field(_ k: Int, _ requirement: Bool) -> Int {
        if requirement {
            switch k {
            case ReqTok.id: return 0
            case ReqTok.text: return 1
            case ReqTok.risk: return 2
            case ReqTok.verifyMethod: return 3
            default: return -1
            }
        }
        switch k {
        case ReqTok.type: return 0
        case ReqTok.docRef: return 1
        default: return -1
        }
    }

    /// `style`, `classDef` or `class`, in the style state: names, then styles or class names.
    private func styleStatement(_ first: Int) -> Int {
        let k = type(first)
        var ids: [String] = []
        var i = idList(first + 1, &ids)
        if i < 0 { return i }
        if k == ReqTok.cssClass {
            var names: [String] = []
            i = idList(i, &names)
            if i < 0 { return i }
            setClass(ids, names)
        } else {
            // stylesOpt: styles separated by commas, each its tokens joined.
            var styles: [String] = []
            while true {
                if !isStylePart(type(i)) {
                    problem(i, "Expected a style such as 'fill:#f9f', found \(describe(i))")
                    return -i - 1
                }
                var b: [UInt16] = []
                while isStylePart(type(i)) {
                    b.append(contentsOf: units(tokStart(i), tokEnd(i)))
                    i += 1
                }
                styles.append(utf16String(ClassEntityText.decode(b)))
                if type(i) != ReqTok.comma { break }
                i += 1
            }
            if k == ReqTok.style { setCssStyle(ids, styles) } else { defineClass(ids, styles) }
        }
        // The statement ends at the line break that ends the style state, which no token stands for.
        let last = i - 1
        var q = tokEnd(last)
        while q < t.count && t[q] == ch(" ") { q += 1 }
        let ended = q < t.count && t[q] == ch("\n")
        let stmtEnd = ended ? enc.start(q + 1) : end(last)
        ctx.addStatement(start(first), stmtEnd, .style, ended && q < sourceEnd)
        if !ended && type(i) != ReqTok.end && type(i) != ReqTok.eof {
            problem(i, "Expected a line break after the styles, found \(describe(i))")
            return -i - 1
        }
        return i
    }

    private func isStylePart(_ k: Int) -> Bool {
        k == ReqTok.alpha || k == ReqTok.colon || k == ReqTok.brkt || k == ReqTok.minus || k == ReqTok.semicolon
    }

    /// A relationship (`a - satisfies -> b`, `b <- copies - a`) or `a:::cls`.
    private func relationship(_ first: Int) -> Int {
        let a = value(first)
        var i = first + 1
        if type(i) == ReqTok.styleSeparator {
            var names: [String] = []
            i = idList(i + 1, &names)
            if i < 0 { return i }
            setClass([a], names)
            ctx.addStatement(start(first), end(i - 1), .style, completeAfter(i - 1))
            return i
        }
        let arrow = type(i)
        if arrow != ReqTok.line && arrow != ReqTok.endArrowL {
            problem(i, "Expected '-', '<-' or ':::' after '\(ctx.quote(Array(a.utf16)))', found \(describe(i))")
            return -i - 1
        }
        i += 1
        let rk = type(i)
        if rk < ReqTok.contains || rk > ReqTok.traces {
            problem(i, "Expected a relationship (contains, copies, derives, satisfies, verifies, refines or traces), found \(describe(i))")
            return -i - 1
        }
        let rel = RequirementParser.relationshipNames[rk - ReqTok.contains]
        i += 1
        let close = arrow == ReqTok.line ? ReqTok.endArrowR : ReqTok.line
        if type(i) != close {
            problem(i, "Expected '\(close == ReqTok.line ? "-" : "->")' after '\(rel)', found \(describe(i))")
            return -i - 1
        }
        i += 1
        if !isString(type(i)) {
            problem(i, "Expected a name, found \(describe(i))")
            return -i - 1
        }
        let b = value(i)
        if ctx.overLimit(relationships.count, ctx.limits.maxEdges, .tooManyEdges, "relationships", start(first), end(i)) { return tokens.size }
        let src = arrow == ReqTok.line ? a : b
        let dst = arrow == ReqTok.line ? b : a
        relationships.append(RequirementRelationship(rel, src, dst, "relationship:" + String(relationships.count), ctx.range(start(first), end(i))))
        ctx.addStatement(start(first), end(i), .graph, completeAfter(i))
        return i + 1
    }

    // MARK: The database

    private func node(_ id: String) -> Node? {
        let key = Array(id.utf16)
        return requirements[key] ?? elements[key]
    }

    /// Copies `styles` onto `node`, charging the work budget (a class on many nodes copies many times):
    /// a store of references, charged by `StoreCharge`. A node with no styles yet takes the array
    /// itself, sharing its storage, so the scene's StyleListCache knows the elements of one class at
    /// once (Kotlin copies; its lists hash cheaply).
    private func copy(_ node: Node, _ styles: [String]) {
        if ctx.rejected || !ctx.charge(StoreCharge.units(styles.count)) { return }
        if node.styles.isEmpty {
            node.styles = styles
        } else {
            node.styles.append(contentsOf: styles)
        }
    }

    /// RequirementDB.setCssStyle: stops at the first name that is no node.
    private func setCssStyle(_ ids: [String], _ styles: [String]) {
        for id in ids {
            guard let n = node(id) else { return }
            copy(n, styles)
        }
    }

    /// RequirementDB.setClass: each class name added, and its styles when it is defined. Ids may repeat,
    /// and each adds every name again (ids × names, as Mermaid does): one unit per name added, the
    /// statement's charged before any is (one past the budget stops before it builds anything), and one
    /// per id, a check as it adds them.
    private func setClass(_ ids: [String], _ names: [String]) {
        var added = 0
        var named: [ObjectIdentifier: Int] = [:] // lookup only, never iterated
        for id in ids {
            guard let n = node(id) else { continue }
            added += names.count
            named[ObjectIdentifier(n), default: 0] += names.count
        }
        if ctx.rejected || !ctx.charge(added) { return }
        for id in ids {
            let n = node(id)
            if ctx.rejected || !ctx.charge(1) { return }
            guard let n else { continue }
            // A node's class list is made the size the statement leaves it before the first name is
            // added, so a node named thousands of times grows in one allocation (charged above), not in
            // copies of millions between two checks.
            if let more = named.removeValue(forKey: ObjectIdentifier(n)) { n.classes.reserveCapacity(n.classes.count + more) }
            for c in names {
                n.classes.append(c)
                let key = Array(c.utf16)
                n.classSet.insert(key)
                guard let def = classes[key] else { continue }
                copy(n, def.styles)
            }
        }
    }

    /// RequirementDB.defineClass: the class's styles, and a copy to every node that has it already. The
    /// nodes that have a class do not change within the statement, so a repeated id finds them once (one
    /// unit per node looked at). One unit per id and per declaration it stores.
    private func defineClass(_ ids: [String], _ styles: [String]) {
        var textStyles: [String] = []
        for s in styles {
            if RequirementParser.contains(s, "color") { textStyles.append(RequirementParser.replaceFirst(s, "fill", "bgFill")) }
        }
        var holders: [[UInt16]: [Node]] = [:] // lookup only, never iterated
        for id in ids {
            if ctx.rejected || !ctx.charge(1 + styles.count + textStyles.count) { return }
            let key = Array(id.utf16)
            let def: ClassDef
            if let existing = classes[key] {
                def = existing
            } else {
                def = ClassDef(id)
                classes[key] = def
                classIds.append(key)
            }
            def.textStyles.append(contentsOf: textStyles)
            def.styles.append(contentsOf: styles)
            let found: [Node]
            if let known = holders[key] {
                found = known
            } else {
                if !ctx.charge(requirementNames.count + elementNames.count) { return }
                var list: [Node] = []
                for name in requirementNames {
                    guard let n = requirements[name] else { continue }
                    if n.classSet.contains(key) { list.append(n) }
                }
                for name in elementNames {
                    guard let n = elements[name] else { continue }
                    if n.classSet.contains(key) { list.append(n) }
                }
                holders[key] = list
                found = list
            }
            for n in found { copy(n, styles) }
        }
    }

    /// Whether `s` holds `part` (UTF-16 units, as JavaScript compares).
    private static func contains(_ s: String, _ part: String) -> Bool { indexOf(Array(s.utf16), Array(part.utf16)) >= 0 }

    /// `s` with its first `a` replaced by `b`, as JavaScript's `String.replace` with a string does.
    private static func replaceFirst(_ s: String, _ a: String, _ b: String) -> String {
        let u = Array(s.utf16)
        let au = Array(a.utf16)
        let k = indexOf(u, au)
        if k < 0 { return s }
        return utf16String(Array(u[0..<k]) + Array(b.utf16) + Array(u[(k + au.count)...]))
    }

    private static func indexOf(_ s: [UInt16], _ part: [UInt16]) -> Int {
        if part.isEmpty { return 0 }
        var i = 0
        while i + part.count <= s.count {
            var same = true
            for k in 0..<part.count where s[i + k] != part[k] {
                same = false
                break
            }
            if same { return i }
            i += 1
        }
        return -1
    }

    private static let types = [
        "Requirement", "Functional Requirement", "Interface Requirement", "Performance Requirement", "Physical Requirement", "Design Constraint",
    ]
    private static let risks = ["Low", "Medium", "High"]
    private static let methods = ["Analysis", "Demonstration", "Inspection", "Test"]
    private static let relationshipNames = ["contains", "copies", "derives", "satisfies", "verifies", "refines", "traces"]
}
