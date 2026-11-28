// The git graph parser and database: internal. Port changes line by line to GitGraphParser.kt.
//
// The grammar is Mermaid 12.2.0's gitGraph.langium (@mermaid-js/parser 2.0.1), the database its
// gitGraphAst.ts, gitGraphParser.ts and common/populateCommonDb.ts, and the value conversions
// Langium's and Mermaid's common value converter; MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist, see
// THIRD_PARTY_NOTICES.md. The made-up commit ids follow obsidianmd/pele@3a2f075's
// src/diagrams/git/db.ts (MIT, Copyright (c) 2026 kepano).
//
// Mermaid parses the whole text first and only then runs the statements through its database, which
// throws on the first one it cannot apply (a branch made twice, a checkout of a branch that does not
// exist, the merges and cherry-picks it turns away). So strict mode reports the first syntax error if
// there is one, and otherwise the first statement the database rejects (`MF1581`). Lenient mode skips
// each bad statement, to the end of its line, with a warning, and goes on.
//
// Names and ids are compared and looked up by UTF-16 code units, as in Kotlin.

final class GitGraphParser {
    private let ctx: ParseContext
    private let text: [UInt16]
    private var tokens = GitTokens(kinds: [], starts: [], ends: [], count: 0, unstableFrom: 0)

    /// One parsed statement (pass 1), applied to the database in pass 2.
    private final class Stmt {
        let kind: Int
        let start: Int
        let end: Int
        let spanEnd: Int
        let complete: Bool
        var id: String?
        var message: String?
        var tags: [String] = []
        var type = -1
        var name: String?
        var nameStart = 0
        var nameEnd = 0
        var order: Double?
        var parent: String?
        var value: [UInt16] = []

        init(_ kind: Int, _ start: Int, _ end: Int, _ spanEnd: Int, _ complete: Bool) {
            self.kind = kind
            self.start = start
            self.end = end
            self.spanEnd = spanEnd
            self.complete = complete
        }
    }

    /// A syntax error (pass 1): the diagnostic, and the span lenient mode skips.
    private struct Bad {
        let code: DiagnosticCode
        let message: String
        let start: Int
        let end: Int
        let spanStart: Int
        let spanEnd: Int
        let complete: Bool
    }

    private enum Item {
        case stmt(Stmt)
        case bad(Bad)
    }

    private var items: [Item] = []

    // The database, as gitGraphAst.ts keeps it.
    private final class Commit {
        let id: String
        let generated: Bool
        let message: String
        let seq: Int
        let type: GitCommitType
        let customType: GitCommitType?
        let customId: Bool
        let tags: [String]
        let parents: [String]
        let branch: String
        let mergedBranch: String?
        let picked: String?
        let range: SourceRange

        init(
            _ id: String, _ generated: Bool, _ message: String, _ seq: Int, _ type: GitCommitType, _ customType: GitCommitType?,
            _ customId: Bool, _ tags: [String], _ parents: [String], _ branch: String, _ mergedBranch: String?, _ picked: String?,
            _ range: SourceRange
        ) {
            self.id = id
            self.generated = generated
            self.message = message
            self.seq = seq
            self.type = type
            self.customType = customType
            self.customId = customId
            self.tags = tags
            self.parents = parents
            self.branch = branch
            self.mergedBranch = mergedBranch
            self.picked = picked
            self.range = range
        }
    }

    private var commits: [[UInt16]: Commit] = [:] // by id; values sorted by seq at the end
    private var head: Commit?
    private var branchNames: [String] = []
    private var branchOrders: [Double] = []
    private var branchRanges: [SourceRange?] = []
    private var branchHeads: [[UInt16]: String?] = [:] // lookup only, never iterated
    private var currentBranch = "main"
    private var seq = 0
    private var edgeCount = 0
    private var direction = FlowDirection.lr
    private var title = ""
    private var accTitle = ""
    private var accDescr = ""
    private var titleSet = false
    private var accTitleSet = false
    private var accDescrSet = false

    init(_ ctx: ParseContext) {
        self.ctx = ctx
        text = ctx.text
    }

    private static func key(_ s: String) -> [UInt16] { Array(s.utf16) }

    func parse() -> ParseResult {
        let section = GitGraphConfigSection()
        let reader = ctx.readConfig(section)
        if ctx.stopped { return ctx.result(nil) }
        let config = section.config()
        tokens = GitGraphLexer(text).tokenize()
        if !readAll() { return ctx.result(nil) }
        if ctx.mode == .strict {
            for item in items {
                if case .bad(let b) = item {
                    ctx.problem(b.code, b.message, b.start, b.end)
                    return ctx.result(nil)
                }
            }
        }
        currentBranch = config.mainBranchName
        branchNames.append(config.mainBranchName)
        branchOrders.append(config.mainBranchOrder)
        branchRanges.append(nil)
        branchHeads[GitGraphParser.key(config.mainBranchName)] = .some(nil)
        for item in items {
            if !ctx.charge(1) { return ctx.result(nil) }
            switch item {
            case .bad(let b):
                ctx.problem(b.code, b.message, b.start, b.end)
                ctx.addStatement(b.spanStart, b.spanEnd, .skipped, b.complete)
            case .stmt(let s):
                let applied = apply(s)
                if ctx.stopped { break }
                ctx.addStatement(s.start, s.spanEnd, applied ? statementKind(s.kind) : .skipped, s.complete)
            }
            if ctx.stopped { break }
        }
        if ctx.rejected { return ctx.result(nil) }
        return ctx.result(.gitGraph(model(config, reader)))
    }

    private func statementKind(_ kind: Int) -> StatementKind {
        switch kind {
        case GitGraphParser.header: return .header
        case GitTok.commit, GitTok.merge, GitTok.cherryPick: return .graph
        case GitTok.branch: return .declaration
        case GitTok.checkout, GitTok.switchKw: return .setting
        case GitTok.title: return .title
        default: return .accessibility
        }
    }

    // ---- Pass 1: the grammar ----

    private func kind(_ i: Int) -> Int { tokens.kinds.checked(min(i, tokens.count - 1), or: GitTok.eof, fault: &ctx.fault) }

    private func start(_ i: Int) -> Int { tokens.starts.checked(min(i, tokens.count - 1), or: 0, fault: &ctx.fault) }

    private func end(_ i: Int) -> Int { tokens.ends.checked(min(i, tokens.count - 1), or: 0, fault: &ctx.fault) }

    private func units(_ s: Int, _ e: Int) -> [UInt16] { text.checkedSlice(s, e, fault: &ctx.fault) }

    private func tokenText(_ i: Int) -> String { utf16String(units(start(i), end(i))) }

    /// Where token `i`'s text starts, after the tabs and spaces ACC_DESCR, ACC_TITLE and TITLE take in front.
    private func visibleStart(_ i: Int) -> Int {
        var p = start(i)
        while p < end(i) && (ctx.char(p) == ch(" ") || ctx.char(p) == ch("\t")) { p += 1 }
        return p
    }

    /// What a message says was found at token `i`.
    private func found(_ i: Int) -> String {
        switch kind(i) {
        case GitTok.eof: return "the end of the input"
        case GitTok.newline: return "a line break"
        default: return "'" + ctx.quote(units(visibleStart(i), end(i))) + "'"
        }
    }

    /// Reads every statement into `items`. False when the parse must stop (a work budget).
    private func readAll() -> Bool {
        var i = 0
        while kind(i) == GitTok.newline { i += 1 }
        i = header(i)
        while true {
            if !ctx.charge(1) { return false }
            if ctx.faulted { return false }
            let k = kind(i)
            switch k {
            case GitTok.eof:
                return true
            case GitTok.newline:
                i += 1
            case GitTok.accDescr, GitTok.accTitle, GitTok.title:
                let s = Stmt(k, start(i), end(i), 0, false)
                s.value = units(start(i), end(i))
                i = endOfLine(i + 1, s, i)
            case GitTok.commit, GitTok.branch, GitTok.merge, GitTok.checkout, GitTok.switchKw, GitTok.cherryPick:
                i = statement(i)
            default:
                i = bad(i, i, unexpected(i, "a statement"))
            }
        }
    }

    /// The header: `gitGraph`, `gitGraph:`, `gitGraph :` or `gitGraph LR:` (TB, BT). The index after it.
    private func header(_ first: Int) -> Int {
        var i = first
        let k = kind(i)
        if k == GitTok.gitGraphColon {
            i += 1
        } else if k == GitTok.gitGraph {
            i += 1
            let d = kind(i)
            if (d == GitTok.lr || d == GitTok.tb || d == GitTok.bt) && kind(i + 1) == GitTok.colon {
                switch d {
                case GitTok.tb: direction = .tb
                case GitTok.bt: direction = .bt
                default: direction = .lr
                }
                i += 2
            } else if d == GitTok.colon {
                i += 1
            }
        } else {
            // Mermaid's detector takes `gitGraphX`; its grammar does not.
            return bad(first, first, "Expected 'gitGraph', found \(found(first))")
        }
        let next = kind(i)
        let stmtStart = next == GitTok.commit || next == GitTok.branch || next == GitTok.merge || next == GitTok.checkout
            || next == GitTok.switchKw || next == GitTok.cherryPick || next == GitTok.accDescr || next == GitTok.accTitle
            || next == GitTok.title
        if next != GitTok.newline && next != GitTok.eof && !stmtStart {
            let expected = next == GitTok.lr || next == GitTok.tb || next == GitTok.bt ? "':' after the direction" : "a line break"
            return bad(first, i, unexpected(i, expected))
        }
        let spanEnd: Int
        let complete: Bool
        if next == GitTok.newline {
            spanEnd = end(i)
            complete = start(i) < ctx.virtualNewline && spanEnd <= tokens.unstableFrom
        } else {
            spanEnd = end(i - 1)
            complete = stmtStart && spanEnd <= tokens.unstableFrom
        }
        items.append(.stmt(Stmt(GitGraphParser.header, start(first), end(i - 1), spanEnd, complete)))
        return next == GitTok.newline ? i + 1 : i
    }

    private func unexpected(_ i: Int, _ expected: String) -> String {
        let k = kind(i)
        if k == GitTok.error { return "Unrecognized text '\(ctx.quote(units(start(i), end(i))))'" }
        if k == GitTok.unclosedString { return "A string (\(utf16String([ctx.char(start(i))]))) is not closed before the end of the input" }
        return "Expected \(expected), found \(found(i))"
    }

    private func codeAt(_ i: Int) -> DiagnosticCode {
        switch kind(i) {
        case GitTok.error: return .unrecognizedText
        case GitTok.unclosedString: return .unterminated
        default: return .unexpectedToken
        }
    }

    /// A syntax error at token `at` in the statement that starts at token `first`: recorded with the
    /// span to the end of the line (lenient mode skips it). The index after that line break.
    private func bad(_ first: Int, _ at: Int, _ message: String) -> Int {
        var j = at
        while kind(j) != GitTok.newline && kind(j) != GitTok.eof { j += 1 }
        let errEnd = kind(at) == GitTok.eof || kind(at) == GitTok.newline ? start(at) : end(at)
        let spanEnd = kind(j) == GitTok.newline ? end(j) : start(j)
        // Cut short by the end of the input (an open string), or ended only by the appended line break.
        let complete = kind(j) == GitTok.newline && start(j) < ctx.virtualNewline && kind(at) != GitTok.unclosedString
            && spanEnd <= tokens.unstableFrom
        let errStart = kind(at) == GitTok.eof || kind(at) == GitTok.newline ? start(at) : visibleStart(at)
        items.append(.bad(Bad(code: codeAt(at), message: message, start: errStart, end: errEnd, spanStart: start(first), spanEnd: spanEnd, complete: complete)))
        return kind(j) == GitTok.newline ? j + 1 : j
    }

    /// Langium's EOL after a statement: a line break (or the end). Adds `s`; the index after its line break.
    private func endOfLine(_ i: Int, _ s: Stmt, _ first: Int) -> Int {
        let k = kind(i)
        if k != GitTok.newline && k != GitTok.eof { return bad(first, i, unexpected(i, "a line break")) }
        let last = end(i - 1)
        let spanEnd = k == GitTok.newline ? end(i) : last
        let complete = k == GitTok.newline && start(i) < ctx.virtualNewline && spanEnd <= tokens.unstableFrom
        let done = Stmt(s.kind, s.start, last, spanEnd, complete)
        done.id = s.id
        done.message = s.message
        done.tags = s.tags
        done.type = s.type
        done.name = s.name
        done.nameStart = s.nameStart
        done.nameEnd = s.nameEnd
        done.order = s.order
        done.parent = s.parent
        done.value = s.value
        items.append(.stmt(done))
        return k == GitTok.newline ? i + 1 : i
    }

    /// A commit, branch, merge, checkout or cherry-pick statement at token `first`.
    private func statement(_ first: Int) -> Int {
        let k = kind(first)
        let s = Stmt(k, start(first), end(first), 0, false)
        var i = first + 1
        switch k {
        case GitTok.commit:
            loop: while true {
                switch kind(i) {
                case GitTok.id:
                    if kind(i + 1) != GitTok.string { return bad(first, i + 1, unexpected(i + 1, "a string after 'id:'")) }
                    s.id = stringValue(i + 1)
                    i += 2
                case GitTok.msg:
                    if kind(i + 1) != GitTok.string { return bad(first, i + 1, unexpected(i + 1, "a string after 'msg:'")) }
                    s.message = stringValue(i + 1)
                    i += 2
                case GitTok.string:
                    s.message = stringValue(i)
                    i += 1
                case GitTok.tag:
                    if kind(i + 1) != GitTok.string { return bad(first, i + 1, unexpected(i + 1, "a string after 'tag:'")) }
                    s.tags.append(stringValue(i + 1))
                    i += 2
                case GitTok.type:
                    let t = commitType(kind(i + 1))
                    if t < 0 { return bad(first, i + 1, unexpected(i + 1, "NORMAL, REVERSE or HIGHLIGHT after 'type:'")) }
                    s.type = t
                    i += 2
                default:
                    break loop
                }
            }
        case GitTok.branch:
            if !name(i, s) { return bad(first, i, unexpected(i, "a branch name")) }
            i += 1
            if kind(i) == GitTok.order {
                if kind(i + 1) != GitTok.int { return bad(first, i + 1, unexpected(i + 1, "a whole number after 'order:'")) }
                s.order = Double(tokenText(i + 1)) ?? 0.0
                i += 2
            }
        case GitTok.merge:
            if !name(i, s) { return bad(first, i, unexpected(i, "a branch name")) }
            i += 1
            loop: while true {
                switch kind(i) {
                case GitTok.id:
                    if kind(i + 1) != GitTok.string { return bad(first, i + 1, unexpected(i + 1, "a string after 'id:'")) }
                    s.id = stringValue(i + 1)
                    i += 2
                case GitTok.tag:
                    if kind(i + 1) != GitTok.string { return bad(first, i + 1, unexpected(i + 1, "a string after 'tag:'")) }
                    s.tags.append(stringValue(i + 1))
                    i += 2
                case GitTok.type:
                    let t = commitType(kind(i + 1))
                    if t < 0 { return bad(first, i + 1, unexpected(i + 1, "NORMAL, REVERSE or HIGHLIGHT after 'type:'")) }
                    s.type = t
                    i += 2
                default:
                    break loop
                }
            }
        case GitTok.checkout, GitTok.switchKw:
            if !name(i, s) { return bad(first, i, unexpected(i, "a branch name")) }
            i += 1
        default:
            loop: while true {
                switch kind(i) {
                case GitTok.id:
                    if kind(i + 1) != GitTok.string { return bad(first, i + 1, unexpected(i + 1, "a string after 'id:'")) }
                    s.id = stringValue(i + 1)
                    i += 2
                case GitTok.tag:
                    if kind(i + 1) != GitTok.string { return bad(first, i + 1, unexpected(i + 1, "a string after 'tag:'")) }
                    s.tags.append(stringValue(i + 1))
                    i += 2
                case GitTok.parent:
                    if kind(i + 1) != GitTok.string { return bad(first, i + 1, unexpected(i + 1, "a string after 'parent:'")) }
                    s.parent = stringValue(i + 1)
                    i += 2
                default:
                    break loop
                }
            }
        }
        return endOfLine(i, s, first)
    }

    /// A branch name at token `i` (a REFERENCE or a string) into `s`; false when there is none.
    private func name(_ i: Int, _ s: Stmt) -> Bool {
        let k = kind(i)
        if k != GitTok.reference && k != GitTok.string { return false }
        s.name = k == GitTok.string ? stringValue(i) : tokenText(i)
        s.nameStart = start(i)
        s.nameEnd = end(i)
        return true
    }

    private func commitType(_ k: Int) -> Int {
        switch k {
        case GitTok.normal: return 0
        case GitTok.reverse: return 1
        case GitTok.highlight: return 2
        default: return -1
        }
    }

    /// Langium's convertString: the quotes off, `\b \f \n \r \t \v \0` read, any other escaped character kept.
    private func stringValue(_ i: Int) -> String {
        let s = start(i)
        let e = end(i)
        var out: [UInt16] = []
        out.reserveCapacity(e - s)
        var p = s + 1
        while p < e - 1 {
            let c = ctx.char(p)
            if c == ch("\\") && p + 1 < e - 1 {
                let d = ctx.char(p + 1)
                switch d {
                case ch("b"): out.append(0x08)
                case ch("f"): out.append(0x0C)
                case ch("n"): out.append(0x0A)
                case ch("r"): out.append(0x0D)
                case ch("t"): out.append(0x09)
                case ch("v"): out.append(0x0B)
                case ch("0"): out.append(0x00)
                default: out.append(d)
                }
                p += 2
            } else {
                out.append(c)
                p += 1
            }
        }
        return utf16String(out)
    }

    // ---- Pass 2: the database ----

    /// Applies `s`; false (after a problem) when the database rejects it or a limit stops the parse.
    private func apply(_ s: Stmt) -> Bool {
        switch s.kind {
        case GitGraphParser.header:
            return true
        case GitTok.title:
            title = GitGraphText.title(s.value)
            titleSet = true
        case GitTok.accTitle:
            accTitle = GitGraphText.accTitle(s.value)
            accTitleSet = true
        case GitTok.accDescr:
            accDescr = GitGraphText.accDescr(s.value)
            accDescrSet = true
        case GitTok.commit:
            return commit(s)
        case GitTok.branch:
            return branch(s)
        case GitTok.merge:
            return merge(s)
        case GitTok.checkout, GitTok.switchKw:
            return checkout(s, s.name ?? "")
        case GitTok.cherryPick:
            return cherryPick(s)
        default:
            break
        }
        return true
    }

    private func reject(_ s: Stmt, _ message: String) -> Bool {
        ctx.problem(GitGraphFamily.rejectedByDatabase, message, s.start, s.end)
        return false
    }

    private func range(_ s: Stmt) -> SourceRange { ctx.range(s.start, s.end) }

    /// A commit past the node limit, or parent links past the edge limit: stops the parse.
    private func overLimits(_ s: Stmt, _ links: Int) -> Bool {
        if ctx.overLimit(seq, ctx.limits.maxNodes, .tooManyNodes, "commits", s.start, s.end) { return true }
        if links > 0 && ctx.overLimit(edgeCount + links - 1, ctx.limits.maxEdges, .tooManyEdges, "parent links", s.start, s.end) {
            return true
        }
        return false
    }

    /// Mermaid's made-up id for the commit at `seq`: `<seq>-` and seven hex digits, here derived from `seq` (Pele's).
    private func nextId() -> String {
        var salt = Int64(seq) + 1
        while true {
            let h = UInt32(truncatingIfNeeded: salt) &* GitGraphParser.golden
            var hex = String(h, radix: 16)
            if hex.utf16.count < 8 { hex = String(repeating: "0", count: 8 - hex.utf16.count) + hex }
            // parity: hex digits, ASCII.
            let id = String(seq) + "-" + String(hex.prefix(7))
            if commits[GitGraphParser.key(id)] == nil { return id }
            salt += GitGraphParser.goldenStep
        }
    }

    private func add(_ c: Commit, _ s: Stmt) {
        let k = GitGraphParser.key(c.id)
        if commits[k] != nil {
            ctx.warning(GitGraphFamily.duplicateCommitId, "Commit ID \(c.id) already exists; Mermaid keeps only the later commit", s.start, s.end)
        }
        head = c
        commits[k] = c
        branchHeads[GitGraphParser.key(currentBranch)] = .some(c.id)
        edgeCount += c.parents.count
    }

    /// The head id of branch `name`: nil when there is no such branch, `.some(nil)` while it has none.
    private func headOf(_ name: String) -> String?? { branchHeads[GitGraphParser.key(name)] }

    private func commit(_ s: Stmt) -> Bool {
        let links = head == nil ? 0 : 1
        if overLimits(s, links) { return false }
        let custom = s.id ?? ""
        let generated = custom.isEmpty
        let id = generated ? nextId() : custom
        let type: GitCommitType
        switch s.type {
        case 1: type = .reverse
        case 2: type = .highlight
        default: type = .normal
        }
        let parents: [String] = head.map { [$0.id] } ?? []
        let c = Commit(id, generated, s.message ?? "", seq, type, nil, false, s.tags, parents, currentBranch, nil, nil, range(s))
        seq += 1
        add(c, s)
        return true
    }

    private func branch(_ s: Stmt) -> Bool {
        let name = s.name ?? ""
        if headOf(name) != nil {
            return reject(
                s,
                "Trying to create an existing branch. (Help: Either use a new name if you want create a new branch or try using \"checkout \(name)\")"
            )
        }
        if ctx.overLimit(branchNames.count, ctx.limits.maxSubgraphs, .tooManySubgraphs, "branches", s.start, s.end) { return false }
        branchHeads[GitGraphParser.key(name)] = .some(head?.id)
        branchNames.append(name)
        branchOrders.append(s.order ?? 0.0)
        branchRanges.append(range(s))
        return checkout(s, name)
    }

    private func checkout(_ s: Stmt, _ name: String) -> Bool {
        guard let h = headOf(name) else {
            return reject(s, "Trying to checkout branch which is not yet created. (Help try using \"branch \(name)\")")
        }
        currentBranch = name
        if let id = h, !id.isEmpty {
            head = commits[GitGraphParser.key(id)]
        } else {
            head = nil
        }
        return true
    }

    private func merge(_ s: Stmt) -> Bool {
        let other = s.name ?? ""
        let customId = s.id ?? ""
        let currentCheck: String? = headOf(currentBranch) ?? nil
        let otherEntry = headOf(other)
        let otherExists = otherEntry != nil
        let otherCheck: String? = otherEntry ?? nil
        let currentCommit = currentCheck.flatMap { $0.isEmpty ? nil : commits[GitGraphParser.key($0)] }
        let otherCommit = otherCheck.flatMap { $0.isEmpty ? nil : commits[GitGraphParser.key($0)] }
        if let cc = currentCommit, otherCommit != nil, Array(cc.branch.utf16) == Array(other.utf16) {
            return reject(s, "Cannot merge branch '\(other)' into itself.")
        }
        if Array(currentBranch.utf16) == Array(other.utf16) { return reject(s, "Incorrect usage of \"merge\". Cannot merge a branch to itself") }
        guard let current = currentCommit else {
            return reject(s, "Incorrect usage of \"merge\". Current branch (\(currentBranch))has no commits")
        }
        if !otherExists { return reject(s, "Incorrect usage of \"merge\". Branch to be merged (\(other)) does not exist") }
        guard let otherHead = otherCommit else {
            return reject(s, "Incorrect usage of \"merge\". Branch to be merged (\(other)) has no commits")
        }
        if current === otherHead { return reject(s, "Incorrect usage of \"merge\". Both branches have same head") }
        if !customId.isEmpty && commits[GitGraphParser.key(customId)] != nil {
            return reject(s, "Incorrect usage of \"merge\". Commit with id:\(customId) already exists, use different custom id")
        }
        let h = head
        if overLimits(s, h == nil ? 0 : 2) { return false }
        let generated = customId.isEmpty
        let id = generated ? nextId() : customId
        let customType: GitCommitType?
        switch s.type {
        case 0: customType = .normal
        case 1: customType = .reverse
        case 2: customType = .highlight
        default: customType = nil
        }
        let parents: [String] = h.map { [$0.id, otherCheck ?? ""] } ?? []
        let c = Commit(
            id, generated, "merged branch \(other) into \(currentBranch)", seq, .merge, customType, !generated, s.tags, parents,
            currentBranch, other, nil, range(s)
        )
        seq += 1
        add(c, s)
        return true
    }

    private func cherryPick(_ s: Stmt) -> Bool {
        let sourceId = s.id ?? ""
        let parent = s.parent ?? ""
        guard !sourceId.isEmpty, let source = commits[GitGraphParser.key(sourceId)] else {
            return reject(s, "Incorrect usage of \"cherryPick\". Source commit id should exist and provided")
        }
        let parentUnits = Array(parent.utf16)
        if !parent.isEmpty && !source.parents.contains(where: { Array($0.utf16) == parentUnits }) {
            return reject(s, "Invalid operation: The specified parent commit is not an immediate parent of the cherry-picked commit.")
        }
        if source.type == .merge && parent.isEmpty {
            return reject(s, "Incorrect usage of cherry-pick: If the source commit is a merge commit, an immediate parent commit must be specified.")
        }
        if Array(source.branch.utf16) == Array(currentBranch.utf16) {
            return reject(s, "Incorrect usage of \"cherryPick\". Source commit is already on current branch")
        }
        let currentId: String? = headOf(currentBranch) ?? nil
        guard let cid = currentId, !cid.isEmpty, commits[GitGraphParser.key(cid)] != nil else {
            return reject(s, "Incorrect usage of \"cherry-pick\". Current branch (\(currentBranch))has no commits")
        }
        let h = head
        if overLimits(s, h == nil ? 0 : 2) { return false }
        var tags: [String] = []
        if !s.tags.isEmpty {
            for t in s.tags where !t.isEmpty { tags.append(t) }
        } else {
            tags.append("cherry-pick:" + source.id + (source.type == .merge ? "|parent:" + parent : ""))
        }
        let parents: [String] = h.map { [$0.id, source.id] } ?? []
        let c = Commit(
            nextId(), true, "cherry-picked \(source.message) into \(currentBranch)", seq, .cherryPick, nil, false, tags, parents,
            currentBranch, nil, source.id, range(s)
        )
        seq += 1
        add(c, s)
        return true
    }

    private func model(_ config: GitGraphConfig, _ reader: ConfigReader?) -> GitGraphModel {
        var sorted: [Commit] = []
        sorted.reserveCapacity(commits.count)
        for c in commits.values { sorted.append(c) }
        // parity: seq is unique per commit.
        sorted.sort { $0.seq < $1.seq }
        var list: [GitCommit] = []
        list.reserveCapacity(sorted.count)
        for c in sorted {
            list.append(
                GitCommit(
                    c.id, "node:" + c.id, c.generated, c.message, c.seq, c.type, c.customType, c.customId, c.tags, c.parents, c.branch,
                    c.mergedBranch, c.picked, c.range
                )
            )
        }
        // getBranchesAsObjArray: by order, ties in creation order (a stable sort on `a.order - b.order`).
        // The indices are 0..<count of the three parallel arrays, so they are in range.
        var ranked: [Int] = []
        for k in 0..<branchNames.count { ranked.append(k) }
        let orders = branchOrders
        ranked = GitGraphParser.stableSorted(ranked) { a, b in
            let d = orders[a] - orders[b]
            return d < 0.0 ? -1 : (d > 0.0 ? 1 : 0)
        }
        var branches: [GitBranch] = []
        branches.reserveCapacity(ranked.count)
        for k in ranked {
            let name = branchNames[k]
            let headId: String? = headOf(name) ?? nil
            branches.append(GitBranch(name, "cluster:" + name, branchOrders[k], headId, branchRanges[k]))
        }
        return GitGraphModel(
            direction, list, branches, currentBranch, head?.id, config: config,
            accTitle: accTitleSet && !accTitle.isEmpty ? accTitle : nil,
            accDescr: accDescrSet && !accDescr.isEmpty ? accDescr : nil,
            title: titleSet && !title.isEmpty ? title : nil,
            frontmatterTitle: reader?.title,
            themeVariables: reader?.themeVariables() ?? []
        )
    }

    /// A stable merge sort by `compare` (negative, zero or positive), as Kotlin's `sortedWith`.
    private static func stableSorted(_ items: [Int], _ compare: (Int, Int) -> Int) -> [Int] {
        if items.count < 2 { return items }
        var a = items
        var b = items
        var width = 1
        while width < a.count {
            var i = 0
            while i < a.count {
                let mid = min(i + width, a.count)
                let hi = min(i + 2 * width, a.count)
                var l = i
                var r = mid
                var k = i
                while l < mid && r < hi {
                    if compare(a[r], a[l]) < 0 {
                        b[k] = a[r]
                        r += 1
                    } else {
                        b[k] = a[l]
                        l += 1
                    }
                    k += 1
                }
                while l < mid {
                    b[k] = a[l]
                    l += 1
                    k += 1
                }
                while r < hi {
                    b[k] = a[r]
                    r += 1
                    k += 1
                }
                i += 2 * width
            }
            swap(&a, &b)
            width *= 2
        }
        return a
    }

    /// The header's kind in `Stmt`: not a token kind.
    private static let header = -2

    /// Pele's multiplier and step for made-up ids (2654435761, Knuth's golden ratio hash).
    private static let golden: UInt32 = 0x9e37_79b1
    private static let goldenStep: Int64 = 0x9e37_79b1
}

/// Mermaid's clean-ups of `title`, `accTitle` and `accDescr` (Mermaid's common value converter, then
/// commonDb's setters; DOMPurify is not ported).
enum GitGraphText {
    /// `title([\t ][^\n\r]*|)`, its value trimmed with runs of tabs and spaces made one space.
    static func title(_ token: [UInt16]) -> String {
        let at = MermaidSource.indexOf(token, "title", 0)
        return single(slice(token, at + 5, token.count))
    }

    /// `accTitle[\t ]*:([^\n\r]*)`, trimmed and collapsed; setAccTitle then drops leading white space.
    static func accTitle(_ token: [UInt16]) -> String {
        let at = MermaidSource.indexOf(token, "accTitle", 0)
        let colon = MermaidSource.indexOf(token, ch(":"), at + 8)
        return MermaidLexing.accTitle(single(slice(token, colon + 1, token.count)))
    }

    /// `accDescr(?:[\t ]*:([^\n\r]*)|\s*{([^}]*)})`: the line form as `accTitle`; the block form's lines cleaned.
    static func accDescr(_ token: [UInt16]) -> String {
        let at = MermaidSource.indexOf(token, "accDescr", 0)
        var p = at + 8
        while p < token.count && (token[p] == ch(" ") || token[p] == ch("\t")) { p += 1 }
        let value: String
        if p < token.count && token[p] == ch(":") {
            value = single(slice(token, p + 1, token.count))
        } else {
            let open = MermaidSource.indexOf(token, ch("{"), at + 8)
            let close = MermaidSource.indexOf(token, ch("}"), open + 1)
            value = block(slice(token, open + 1, close))
        }
        return MermaidLexing.accDescription(value)
    }

    private static func slice(_ s: [UInt16], _ from: Int, _ to: Int) -> [UInt16] {
        if from < 0 || to > s.count || from > to { return [] }
        return Array(s[from..<to])
    }

    /// `.trim().replace(/[\t ]{2,}/gm, ' ')`.
    private static func single(_ s: [UInt16]) -> String { utf16String(collapseBlanks(FlowParser.jsTrim(s))) }

    /// The block form's clean-up: `/^\s*\/gm`, `/\s+$/gm` and `/[\t ]{2,}/gm` removed or made one space, `/[\n\r]{2,}/gm` one `\n`.
    private static func block(_ s: [UInt16]) -> String {
        // `^\s*` (multiline): white space right after a line terminator (or at the start) goes, with any line breaks in it.
        var a: [UInt16] = []
        a.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            if (i == 0 || isLineTerminator(s[i - 1])) && CharClasses.isJsSpace(s[i]) {
                while i < s.count && CharClasses.isJsSpace(s[i]) { i += 1 }
                continue
            }
            a.append(s[i])
            i += 1
        }
        // `\s+$` (multiline): in each run of white space, everything before its last line terminator
        // (after its first character), or the whole run at the end of the text.
        var b: [UInt16] = []
        b.reserveCapacity(a.count)
        i = 0
        while i < a.count {
            if !CharClasses.isJsSpace(a[i]) {
                b.append(a[i])
                i += 1
                continue
            }
            var e = i
            while e < a.count && CharClasses.isJsSpace(a[e]) { e += 1 }
            var cut = -1
            if e == a.count {
                cut = e
            } else {
                var j = e - 1
                while j > i {
                    if isLineTerminator(a[j]) {
                        cut = j
                        break
                    }
                    j -= 1
                }
            }
            if cut < 0 {
                b.append(contentsOf: a[i..<e])
            } else {
                b.append(contentsOf: a[cut..<e])
            }
            i = e
        }
        let c = collapseBlanks(b)
        // `[\n\r]{2,}` → `\n`.
        var d: [UInt16] = []
        d.reserveCapacity(c.count)
        i = 0
        while i < c.count {
            if c[i] == ch("\n") || c[i] == ch("\r") {
                var e = i
                while e < c.count && (c[e] == ch("\n") || c[e] == ch("\r")) { e += 1 }
                d.append(e - i >= 2 ? ch("\n") : c[i])
                i = e
                continue
            }
            d.append(c[i])
            i += 1
        }
        return utf16String(d)
    }

    private static func isLineTerminator(_ c: UInt16) -> Bool { c == ch("\n") || c == ch("\r") || c == 0x2028 || c == 0x2029 }

    /// `/[\t ]{2,}/g` → one space.
    private static func collapseBlanks(_ s: [UInt16]) -> [UInt16] {
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            if s[i] == ch(" ") || s[i] == ch("\t") {
                var e = i
                while e < s.count && (s[e] == ch(" ") || s[e] == ch("\t")) { e += 1 }
                out.append(e - i >= 2 ? ch(" ") : s[i])
                i = e
                continue
            }
            out.append(s[i])
            i += 1
        }
        return out
    }
}

/// The `gitGraph:` settings: `mainBranchName`, `mainBranchOrder` and the four flags the renderer reads.
final class GitGraphConfigSection: ConfigSection {
    override var key: String { "gitGraph" }
    override var directiveConfigKey: String { "gitGraph" }

    var mainBranchName = "main"
    var mainBranchOrder = 0.0
    var showBranches = true
    var showCommitLabel = true
    var rotateCommitLabel = true
    var parallelCommits = false

    override func clear() {
        mainBranchName = "main"
        mainBranchOrder = 0.0
        showBranches = true
        showCommitLabel = true
        rotateCommitLabel = true
        parallelCommits = false
    }

    override func read(_ map: ConfigValue, _ clearOnNull: Bool, _ reader: ConfigReader) {
        for i in 0..<map.keys.count where i < map.values.count {
            let key = utf16String(map.keys[i])
            let v = map.values[i]
            if v.kind == ConfigValue.null {
                if !clearOnNull { continue }
                switch key {
                case "mainBranchName": mainBranchName = "main"
                case "mainBranchOrder": mainBranchOrder = 0.0
                case "showBranches": showBranches = true
                case "showCommitLabel": showCommitLabel = true
                case "rotateCommitLabel": rotateCommitLabel = true
                case "parallelCommits": parallelCommits = false
                default: break
                }
                continue
            }
            switch key {
            case "mainBranchName":
                if v.kind == ConfigValue.string {
                    mainBranchName = utf16String(v.text)
                } else {
                    reader.ignoredValue("gitGraph.\(key)", "it is not text", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
                }
            case "mainBranchOrder":
                // Mermaid sorts the branches on `a.order - b.order`, so JavaScript's Number() of the value.
                let d: Double?
                switch v.kind {
                case ConfigValue.number, ConfigValue.string:
                    let n = JsNumber.parse(utf16String(v.text))
                    d = n.isNaN ? nil : n
                case ConfigValue.bool: d = utf16String(v.text) == "true" ? 1.0 : 0.0
                default: d = nil
                }
                if let d {
                    mainBranchOrder = d
                } else {
                    reader.ignoredValue("gitGraph.\(key)", "it is not a number", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
                }
            case "showBranches": showBranches = v.truthy()
            case "showCommitLabel": showCommitLabel = v.truthy()
            case "rotateCommitLabel": rotateCommitLabel = v.truthy()
            case "parallelCommits": parallelCommits = v.truthy()
            default: reader.ignored("gitGraph.\(key)", map.keyStarts.checkedValue(i), map.keyEnds.checkedValue(i))
            }
        }
    }

    func config() -> GitGraphConfig {
        if mainBranchName == "main" && mainBranchOrder == 0.0 && showBranches && showCommitLabel && rotateCommitLabel && !parallelCommits {
            return .defaultConfig
        }
        return GitGraphConfig(
            mainBranchName: mainBranchName, mainBranchOrder: mainBranchOrder, showBranches: showBranches, showCommitLabel: showCommitLabel,
            rotateCommitLabel: rotateCommitLabel, parallelCommits: parallelCommits
        )
    }
}
