// The Gantt chart parser: internal. Port changes line by line to GanttParser.kt.
//
// Mermaid 12.2.0's gantt.jison grammar and the parsing half of ganttDb.js (`addTask`, `addSection`,
// `setLink`, `setClickEvent`, the settings), after obsidianmd/pele@3a2f075, src/diagrams/gantt/
// parser.ts and db.ts (Copyright (c) 2026 kepano, MIT; Mermaid's grammar and database are (c) 2015
// Knut Sveidqvist, MIT); see THIRD_PARTY_NOTICES.md. merfolk's changes: merfolk's diagnostics,
// statement spans, limits and lenient mode; Mermaid's own failures kept (a task whose fields are all
// tags, `topAxis`), where Pele chose others; each statement applied once it has parsed.
//
// Grammar quirks kept, because Mermaid's lexer has them:
// - Statements need no separator, and a line break is one only because no rule but `\n` takes it.
// - A line that starts with `title `, `section `, `click `, `dateFormat ` and the like is that
//   statement, whatever follows (`Title of the task : 1d` is a title).
// - `#` and `;` end a task's data, but are not comments: what follows starts the next statement.
// - A `%` after any character but `}` (white space too) makes the rest of the line a comment.

final class GanttParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private var tokens = GanttTokens()

    // The database, as ganttDb keeps it.
    private var dateFormat = ""
    private var axisFormat = ""
    private var tickInterval: String?
    private var todayMarker = ""
    private var includes: [[UInt16]] = []
    private var excludes: [[UInt16]] = []
    private var includeSet = Set<[UInt16]>() // lookup only, never iterated
    private var excludeSet = Set<[UInt16]>() // lookup only, never iterated
    private var inclusiveEndDates = false
    private var topAxisStatement = false
    private var weekday = "sunday"
    private var weekend = "saturday"
    private var diagramTitle: String?
    private var accTitle: String?
    private var accDescr: String?
    private var sections: [String] = []
    private var sectionRanges: [SourceRange] = []
    private var currentSection = ""
    private var tasks: [TaskBuilder] = []
    private var taskIndex: [[UInt16]: Int] = [:] // lookup only, never iterated (UTF-16 keys: Swift's String equality is canonical, Kotlin's is not)
    private var elementIds = Set<[UInt16]>() // lookup only, never iterated
    private var linkIds: [[UInt16]] = []
    private var linkUrls: [String] = []
    private var linkIndex: [[UInt16]: Int] = [:] // lookup only, never iterated
    private var taskCount = 0
    private var lastOrder = 0
    private var lastTaskKey = Array(GanttParser.undefined.utf16)

    private final class TaskBuilder {
        let id: String?
        let elementId: String
        let label: String
        let section: String
        let tags: [Bool]
        let order: Int
        let start: String?
        let end: String?
        let fieldCount: Int
        let previousKey: String
        let range: SourceRange
        var classes: [String] = []
        var link: String?
        var callback: String?
        var callbackArgs: [String] = []

        init(
            _ id: String?, _ elementId: String, _ label: String, _ section: String, _ tags: [Bool], _ order: Int, _ start: String?,
            _ end: String?, _ fieldCount: Int, _ previousKey: String, _ range: SourceRange
        ) {
            self.id = id
            self.elementId = elementId
            self.label = label
            self.section = section
            self.tags = tags
            self.order = order
            self.start = start
            self.end = end
            self.fieldCount = fieldCount
            self.previousKey = previousKey
            self.range = range
        }
    }

    // The last `\n` of the source (not the appended one): a statement is complete when one comes after it.
    private let lastNewline: Int

    // The source's last character that is not white space: a skipped statement is over only when
    // something comes after it, since the next line can still make it one (`dateFormat` and a line
    // break take the next line as the format; `click a` takes the next line's `href`).
    private let lastContent: Int

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = ctx.text
        var k = ctx.virtualNewline - 1
        while k >= 0 && k < ctx.text.count && ctx.text[k] != ch("\n") { k -= 1 }
        lastNewline = k
        var c = ctx.virtualNewline - 1
        while c >= 0 && c < ctx.text.count && CharClasses.isJsSpace(ctx.text[c]) { c -= 1 }
        lastContent = c
    }

    func parse() -> ParseResult {
        let section = GanttConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        var lexer = GanttLexer(text)
        tokens = lexer.tokenize()
        if !ctx.charge(tokens.count) { return ctx.result(nil) }
        var i = 0
        if type(0) == GanttTok.gantt {
            statement(0, 1, .header)
            i = 1
        } else {
            // Mermaid's detector takes `ganttX`; its lexer does not.
            problem(0, "Expected 'gantt', found \(describe(0))")
            if ctx.stopped { return ctx.result(nil) }
            i = skip(0, 0)
        }
        while !ctx.stopped {
            if !ctx.step(start(i)) { break }
            let t = type(i)
            if t == GanttTok.nl {
                i += 1
                continue
            }
            if t == GanttTok.eof { break }
            if endedInState(i) {
                // The input ended inside a link, a callback or a description: Mermaid's grammar never sees its EOF.
                unterminated(i)
                break
            }
            let next = statementAt(i)
            if next < 0 {
                if ctx.stopped { break }
                i = skip(i, -next - 1)
            } else {
                i = next
            }
        }
        if ctx.stopped && ctx.rejected { return ctx.result(nil) }
        return ctx.result(.gantt(model(reader, section)))
    }

    // ---- Tokens ----

    private func type(_ i: Int) -> Int { i >= 0 && i < tokens.count ? tokens.types[i] : GanttTok.end }

    private func start(_ i: Int) -> Int { i >= 0 && i < tokens.count ? tokens.starts[i] : text.count }

    private func end(_ i: Int) -> Int { i >= 0 && i < tokens.count ? tokens.ends[i] : text.count }

    private func value(_ i: Int) -> Int { i >= 0 && i < tokens.count ? tokens.values[i] : 0 }

    private func units(_ s: Int, _ e: Int) -> [UInt16] { text.checkedSlice(s, e, fault: &ctx.fault) }

    private func tokenUnits(_ i: Int) -> [UInt16] { units(start(i), end(i)) }

    private func tokenText(_ i: Int) -> String { utf16String(tokenUnits(i)) }

    /// What a token is called in a message.
    private func describe(_ i: Int) -> String {
        switch type(i) {
        case GanttTok.nl: return "a line break"
        case GanttTok.eof, GanttTok.end: return "the end of the input"
        case GanttTok.date: return "the date '\(tokenText(i))'"
        default:
            let s = tokenUnits(i)
            var e = 0
            while e < s.count && s[e] != ch("\n") { e += 1 }
            return "'" + ctx.quote(Array(s[0..<e])) + "'"
        }
    }

    // ---- Problems ----

    private func problem(_ i: Int, _ message: String) {
        let t = type(i)
        switch t {
        case GanttTok.openDirective, GanttTok.invalid:
            ctx.problem(.unrecognizedText, "Unrecognized text \(describe(i))", start(i), min(max(start(i) + 1, end(i)), text.count))
        case GanttTok.end:
            unterminated(i)
        default:
            ctx.problem(.unexpectedToken, message, start(i), lineEndOf(i))
        }
    }

    /// The end of token `i` for a range, cut at its first line break.
    private func lineEndOf(_ i: Int) -> Int {
        let s = start(i)
        var e = end(i)
        var k = s
        while k < e && ctx.char(k) != ch("\n") { k += 1 }
        if k > s { e = k }
        return max(e, s)
    }

    /// Whether token `k` is the end, or the last token when the lexer used the input up in a state other
    /// than INITIAL (`GanttTokens.endState`: the empty link, callback or description jison gave there):
    /// Mermaid's grammar then never sees its EOF.
    private func endedInState(_ k: Int) -> Bool { type(k) == GanttTok.end || (k == tokens.count - 1 && tokens.endState != GanttLexer.initial) }

    /// The input ended in a lexer state other than INITIAL (`endedInState` at `i`): what it was in is not closed.
    private func unterminated(_ i: Int) {
        let k = type(i) == GanttTok.end && i > 0 ? i - 1 : i
        let t = type(k)
        let message: String
        switch t {
        case GanttTok.href: message = "A link is not closed with '\"' before the end of the input"
        case GanttTok.callbackArgs: message = "A click callback is not closed with ')' before the end of the input"
        case GanttTok.callbackName: message = "A click callback has no '(' before the end of the input"
        case GanttTok.accDescrMultilineValue: message = "An accessibility description is not closed with '}' before the end of the input"
        case GanttTok.click: message = "Expected 'href \"…\"' or 'call name()' after 'click', found the end of the input"
        default: message = "Expected a line break, found the end of the input"
        }
        let s: Int
        switch t {
        case GanttTok.click, GanttTok.href, GanttTok.callbackArgs, GanttTok.callbackName: s = clickStart(k)
        case GanttTok.accDescrMultilineValue: s = value(k)
        default: s = start(k)
        }
        ctx.problem(t == GanttTok.click ? .unexpectedToken : .unterminated, message, min(s, ctx.virtualNewline), ctx.virtualNewline)
    }

    /// Where the `click` statement that token `k` is part of starts: its `click`.
    private func clickStart(_ k: Int) -> Int {
        var j = k
        while j > 0 && type(j) != GanttTok.click { j -= 1 }
        return type(j) == GanttTok.click ? value(j) : start(k)
    }

    /// Where the statement that starts with token `i` starts in the text (a `click`'s or a description's keyword).
    private func statementStart(_ i: Int) -> Int {
        switch type(i) {
        case GanttTok.click, GanttTok.accDescrMultilineValue: return value(i)
        default: return start(i)
        }
    }

    /// A statement that failed at token `at`: `-(at + 1)`, after reporting `message` there.
    private func fail(_ at: Int, _ message: String) -> Int {
        problem(at, message)
        return -(at + 1)
    }

    /// Lenient mode's skip over a statement that failed at token `at` and started at `first`: through
    /// the next line break, stopping before the end of the input. Records the statement as skipped.
    private func skip(_ first: Int, _ at: Int) -> Int {
        var k = at
        var cutShort = false
        while true {
            let t = type(k)
            if t == GanttTok.end || t == GanttTok.eof {
                cutShort = true
                break
            }
            if t == GanttTok.nl { break }
            k += 1
        }
        let last = k > first ? k : first + 1
        statement(first, last, .skipped, !cutShort && contentEnd(last) <= lastContent)
        return last
    }

    /// Records the statement of tokens `first` until `last` (exclusive): through the line break after
    /// it when that is next, and complete when the source has a line break after it. `complete` false
    /// keeps it incomplete regardless.
    private func statement(_ first: Int, _ last: Int, _ kind: StatementKind, _ complete: Bool = true) {
        let s = statementStart(first)
        let contentEnd = max(s, contentEnd(last))
        var e = contentEnd
        if type(last) == GanttTok.nl && start(last) < ctx.virtualNewline && start(last) == contentEnd { e = start(last) + 1 }
        ctx.addStatement(s, max(s, e), kind, complete && contentEnd <= lastNewline)
    }

    /// Where the statement's text ends: its last token's end, or a closing quote or bracket the lexer took without a token.
    private func contentEnd(_ last: Int) -> Int {
        var e = end(last - 1)
        let t = type(last - 1)
        if (t == GanttTok.href || t == GanttTok.callbackArgs || t == GanttTok.accDescrMultilineValue) && e < text.count { e += 1 }
        if t == GanttTok.callbackName && e < text.count && ctx.char(e) == ch("(") {
            var q = e + 1
            while q < text.count && CharClasses.isJsSpace(ctx.char(q)) { q += 1 }
            if q < text.count && ctx.char(q) == ch(")") { e = q + 1 }
        }
        return e
    }

    // ---- Statements ----

    /// `units` from `from` on, as a string (Mermaid's `substr`).
    private func after(_ u: [UInt16], _ from: Int) -> String { from < u.count ? utf16String(u[from...]) : "" }

    /// Parses the statement at token `i`. Returns the token after it; or, when it fails, `-(k + 1)`
    /// for the token `k` it failed at, after reporting the problem.
    private func statementAt(_ i: Int) -> Int {
        let t = type(i)
        let raw = tokenUnits(i)
        switch t {
        case GanttTok.dateFormat:
            dateFormat = after(raw, 11)
            return setting(i)
        case GanttTok.inclusiveEndDates:
            inclusiveEndDates = true
            return setting(i)
        case GanttTok.topAxis:
            // `yy.TopAxis()`: Mermaid's database has no such function, so its parse fails.
            ctx.problem(
                GanttParser.topAxisStatement,
                "Mermaid's parser fails on 'topAxis' (its database has no 'TopAxis'); set 'gantt.topAxis' in the configuration instead",
                start(i), end(i)
            )
            if ctx.stopped { return -(i + 1) }
            topAxisStatement = true
            return setting(i)
        case GanttTok.axisFormat:
            axisFormat = after(raw, 11)
            return setting(i)
        case GanttTok.tickInterval:
            tickInterval = after(raw, 13)
            return setting(i)
        case GanttTok.excludes:
            mergeTokens(&excludes, &excludeSet, after(raw, 9))
            return setting(i)
        case GanttTok.includes:
            mergeTokens(&includes, &includeSet, after(raw, 9))
            return setting(i)
        case GanttTok.todayMarker:
            todayMarker = after(raw, 12)
            return setting(i)
        case GanttTok.weekday:
            let k = value(i)
            weekday = k >= 0 && k < GanttTok.weekdays.count ? GanttTok.weekdays[k] : "sunday"
            return setting(i)
        case GanttTok.weekend:
            weekend = value(i) == 0 ? "friday" : "saturday"
            return setting(i)
        case GanttTok.title:
            diagramTitle = after(raw, 6)
            statement(i, i + 1, .title)
            return i + 1
        case GanttTok.accTitle:
            if type(i + 1) != GanttTok.accTitleValue { return fail(i + 1, "Expected an accessibility title, found \(describe(i + 1))") }
            accTitle = MermaidLexing.accTitle(MermaidLexing.jsTrim(tokenText(i + 1)))
            statement(i, i + 2, .accessibility)
            return i + 2
        case GanttTok.accDescr:
            if type(i + 1) != GanttTok.accDescrValue { return fail(i + 1, "Expected an accessibility description, found \(describe(i + 1))") }
            accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(tokenText(i + 1)))
            statement(i, i + 2, .accessibility)
            return i + 2
        case GanttTok.accDescrMultilineValue:
            if endedInState(i + 1) {
                unterminated(i + 1)
                return -(i + 2)
            }
            accDescr = MermaidLexing.accDescription(MermaidLexing.jsTrim(utf16String(raw)))
            statement(i, i + 1, .accessibility)
            return i + 1
        case GanttTok.section:
            let name = after(raw, 8)
            currentSection = name
            sections.append(name)
            sectionRanges.append(ctx.range(start(i), end(i)))
            statement(i, i + 1, .subgraph)
            return i + 1
        case GanttTok.taskTxt:
            return task(i)
        case GanttTok.click:
            return click(i)
        case GanttTok.date:
            return fail(i, "A statement cannot start with a date: Mermaid reads \(describe(i)) as a date, not a task name")
        case GanttTok.accDescription:
            return fail(i, "'accDescription' is not a statement Mermaid's grammar has; use 'accDescr: …'")
        case GanttTok.colon, GanttTok.taskData:
            return fail(i, "A task needs a name before ':'")
        case GanttTok.gantt:
            return fail(i, "'gantt' can only start the diagram")
        default:
            return fail(i, "Unexpected \(describe(i))")
        }
    }

    private func setting(_ i: Int) -> Int {
        statement(i, i + 1, .setting)
        return i + 1
    }

    /// ganttDb's `mergeTokens`: lower case, split at white space and commas, empty ones dropped, no
    /// repeats (`seen` holds `into`'s tokens, so a list of thousands is not compared with every earlier one).
    private func mergeTokens(_ into: inout [[UInt16]], _ seen: inout Set<[UInt16]>, _ txt: String) {
        // parity: only compared with ASCII words, which no case mapping difference reaches.
        let lower = Array(txt.lowercased().utf16)
        var k = 0
        while k < lower.count {
            while k < lower.count && (CharClasses.isJsSpace(lower[k]) || lower[k] == ch(",")) { k += 1 }
            let s = k
            while k < lower.count && !CharClasses.isJsSpace(lower[k]) && lower[k] != ch(",") { k += 1 }
            if k > s {
                let token = Array(lower[s..<k])
                if seen.insert(token).inserted { into.append(token) }
            }
        }
    }

    /// `taskTxt taskData`: ganttDb's `addTask`.
    private func task(_ i: Int) -> Int {
        if type(i + 1) != GanttTok.taskData {
            return fail(i + 1, "Expected ':' and the task's data after '\(ctx.quote(Array(MermaidLexing.jsTrim(tokenText(i)).utf16)))', found \(describe(i + 1))")
        }
        let label = tokenText(i)
        let dataRaw = tokenUnits(i + 1)
        // `ds.split(',')`, after the `:`.
        var fields: [[UInt16]] = []
        var s = 1
        var k0 = 1
        while k0 <= dataRaw.count {
            if k0 == dataRaw.count || dataRaw[k0] == ch(",") {
                fields.append(s <= k0 ? Array(dataRaw[s..<k0]) : [])
                s = k0 + 1
            }
            k0 += 1
        }
        if fields.isEmpty { fields.append([]) }
        // getTaskTags: each tag at the front (`^\s*tag\s*$`), until none is; Mermaid's test of the next
        // field fails with a TypeError once there is none left.
        var tags = [false, false, false, false, false]
        var matched = true
        var first = 0
        while matched {
            matched = false
            for k in 0..<GanttParser.tags.count {
                if first >= fields.count {
                    ctx.problem(
                        GanttParser.onlyTags,
                        "The task '\(ctx.quote(Array(MermaidLexing.jsTrim(label).utf16)))' has only tags; Mermaid needs an end date or a duration after them",
                        start(i), end(i + 1)
                    )
                    return ctx.stopped ? -(i + 2) : skipTask(i)
                }
                if MermaidLexing.jsTrim(fields[first]) == Array(GanttParser.tags[k].utf16) {
                    tags[k] = true
                    first += 1
                    matched = true
                }
            }
        }
        var data: [String] = []
        var k = first
        while k < fields.count {
            data.append(utf16String(MermaidLexing.jsTrim(fields[k])))
            k += 1
        }
        let id: String?
        switch data.count {
        case 1, 2:
            taskCount += 1
            id = "task\(taskCount)"
        case 3: id = data[0]
        default: id = nil
        }
        let startData: String?
        switch data.count {
        case 2: startData = data[0]
        case 3: startData = data[1]
        default: startData = nil
        }
        let endData: String?
        switch data.count {
        case 1: endData = data[0]
        case 2: endData = data[1]
        case 3: endData = data[2]
        default: endData = nil
        }
        if ctx.overLimit(tasks.count, ctx.limits.maxNodes, .tooManyNodes, "tasks", start(i), end(i + 1)) { return -(i + 2) }
        let vert = tags[4]
        let order: Int
        if vert {
            order = -1
        } else {
            order = lastOrder
            lastOrder += 1
        }
        let key = Array((id ?? GanttParser.undefined).utf16)
        let elementId = uniqueElementId(id == nil ? "task:@\(tasks.count)" : "task:" + (id ?? ""))
        let builder = TaskBuilder(
            id, elementId, label, currentSection, tags, order, startData, endData, data.count, utf16String(lastTaskKey),
            ctx.range(start(i), end(i + 1))
        )
        tasks.append(builder)
        lastTaskKey = key
        // An own property named `__proto__` cannot be set on Mermaid's plain object.
        if key != Array("__proto__".utf16) { taskIndex[key] = tasks.count - 1 }
        statement(i, i + 2, .declaration)
        return i + 2
    }

    /// Lenient mode: a task Mermaid fails on is left out, its statement skipped.
    private func skipTask(_ i: Int) -> Int {
        statement(i, i + 2, .skipped)
        return i + 2
    }

    private func uniqueElementId(_ base: String) -> String {
        var id = base
        var n = 2
        while !elementIds.insert(Array(id.utf16)).inserted {
            id = "\(base)#\(n)"
            n += 1
        }
        return id
    }

    /// `s.split(',')`, as JavaScript splits it.
    private func splitCommas(_ s: [UInt16]) -> [[UInt16]] {
        var out: [[UInt16]] = []
        var from = 0
        var k = 0
        while k <= s.count {
            if k == s.count || s[k] == ch(",") {
                out.append(Array(s[from..<k]))
                from = k + 1
            }
            k += 1
        }
        return out
    }

    /// `click ids` with `href "…"` and `call name(args)` in either order: setClickEvent, then setLink.
    private func click(_ i: Int) -> Int {
        let ids = tokenUnits(i)
        var k = i + 1
        var name: [UInt16]?
        var args: [UInt16]?
        var href: [UInt16]?
        if type(k) == GanttTok.callbackName {
            name = tokenUnits(k)
            k += 1
            if type(k) == GanttTok.callbackArgs {
                args = tokenUnits(k)
                k += 1
            }
            if type(k) == GanttTok.href {
                href = tokenUnits(k)
                k += 1
            }
        } else if type(k) == GanttTok.href {
            href = tokenUnits(k)
            k += 1
            if type(k) == GanttTok.callbackName {
                name = tokenUnits(k)
                k += 1
                if type(k) == GanttTok.callbackArgs {
                    args = tokenUnits(k)
                    k += 1
                }
            }
        } else {
            return fail(k, "Expected 'href \"…\"' or 'call name()' after 'click \(ctx.quote(ids))', found \(describe(k))")
        }
        if endedInState(k) {
            unterminated(k)
            return -(k + 1)
        }
        // A unit for each id (each is looked up, and given the callback, the link and the class).
        var idCount = 1
        for c in ids where c == ch(",") { idCount += 1 }
        if !ctx.charge(idCount) { return -(k + 1) }
        if let name {
            // The arguments are the same for every id (an id stands in only when there are none): split once.
            let callback = utf16String(name)
            let split: [String]? = args != nil ? CallbackArgs.split(args, "") : nil
            for id in splitCommas(ids) {
                guard let t = find(id) else { continue }
                t.callback = callback
                t.callbackArgs = split ?? CallbackArgs.split(nil, utf16String(id))
            }
            setClass(ids)
        }
        if let href {
            let url = LinkUrl.sanitize(href)
            for id in splitCommas(ids) {
                guard let t = find(id) else { continue }
                t.link = url
                if let at = linkIndex[id], at < linkUrls.count {
                    linkUrls[at] = url
                } else {
                    linkIndex[id] = linkIds.count
                    linkIds.append(id)
                    linkUrls.append(url)
                }
            }
            setClass(ids)
        }
        statement(i, k, .click)
        return k
    }

    private func setClass(_ ids: [UInt16]) {
        for id in splitCommas(ids) { find(id)?.classes.append("clickable") }
    }

    /// ganttDb's findTaskById: the last task with `id` so far.
    private func find(_ id: [UInt16]) -> TaskBuilder? {
        guard let at = taskIndex[id], at >= 0, at < tasks.count else { return nil }
        return tasks[at]
    }

    private func model(_ reader: ConfigReader?, _ section: GanttConfigSection) -> GanttModel {
        var out: [GanttTask] = []
        for b in tasks {
            let click = b.link != nil || b.callback != nil ? GanttClick(link: b.link, callback: b.callback, callbackArgs: b.callbackArgs) : nil
            let tag = { (k: Int) -> Bool in k < b.tags.count ? b.tags[k] : false }
            out.append(GanttTask(
                b.id, b.elementId, b.label, b.section, tag(0), tag(1), tag(2), tag(3), tag(4), b.order, b.start, b.end, b.classes, click,
                b.range, b.previousKey, b.fieldCount
            ))
        }
        var links: [GanttLink] = []
        for k in 0..<linkIds.count where k < linkUrls.count { links.append(GanttLink(id: utf16String(linkIds[k]), url: linkUrls[k])) }
        return GanttModel(
            dateFormat, axisFormat, tickInterval, todayMarker, includes.map { utf16String($0) }, excludes.map { utf16String($0) },
            inclusiveEndDates, weekday, weekend, sections, out, links, diagramTitle, accTitle, accDescr, reader?.title,
            reader?.themeVariables() ?? [], section.settings(), topAxisStatement, sectionRanges
        )
    }

    /// How Mermaid's object looks up an id that no task has (`String(undefined)`).
    static let undefined = "undefined"

    /// The tags Mermaid reads at the front of a task's data, in its order.
    static let tags = ["active", "done", "crit", "milestone", "vert"]

    /// A task whose fields are all tags (`Task :done, crit`): Mermaid's `getTaskTags` then tests a
    /// field that is not there and fails with a TypeError. Lenient mode leaves the task out.
    static let onlyTags = DiagnosticCode.family("MF1521")

    /// `topAxis` as a statement: the grammar calls `yy.TopAxis()`, which Mermaid 12.2.0's database
    /// does not have, so its parse fails. Lenient mode draws the axis at the top too.
    static let topAxisStatement = DiagnosticCode.family("MF1522")

    static let codes: [DiagnosticCode] = [onlyTags, topAxisStatement]
}
