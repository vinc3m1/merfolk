package com.makeramen.merfolk.core

// The git graph parser and database: internal. Port changes line by line to GitGraphParser.swift.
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

internal class GitGraphParser(private val ctx: ParseContext) {
    private val text = ctx.text
    private lateinit var tokens: GitTokens

    /** One parsed statement (pass 1), applied to the database in pass 2. */
    private class Stmt(val kind: Int, val start: Int, val end: Int, val spanEnd: Int, val complete: Boolean) {
        var id: String? = null
        var message: String? = null
        val tags = ArrayList<String>()
        var type = -1
        var name: String? = null
        var nameStart = 0
        var nameEnd = 0
        var order: Double? = null
        var parent: String? = null
        var value = ""
    }

    /** A syntax error (pass 1): the diagnostic, and the span lenient mode skips. */
    private class Bad(
        val code: DiagnosticCode,
        val message: String,
        val start: Int,
        val end: Int,
        val spanStart: Int,
        val spanEnd: Int,
        val complete: Boolean,
    )

    private val items = ArrayList<Any>()

    // The database, as gitGraphAst.ts keeps it.
    private class Commit(
        val id: String,
        val generated: Boolean,
        val message: String,
        val seq: Int,
        val type: GitCommitType,
        val customType: GitCommitType?,
        val customId: Boolean,
        val tags: List<String>,
        val parents: List<String>,
        val branch: String,
        val mergedBranch: String?,
        val picked: String?,
        val range: SourceRange,
    )

    private val commits = LinkedHashMap<String, Commit>()
    private var head: Commit? = null
    private val branchNames = ArrayList<String>()
    private val branchOrders = ArrayList<Double>()
    private val branchRanges = ArrayList<SourceRange?>()
    private val branchHeads = HashMap<String, String?>() // lookup only, never iterated
    private var currentBranch = "main"
    private var seq = 0
    private var edgeCount = 0
    private var direction = FlowDirection.LR
    private var title = ""
    private var accTitle = ""
    private var accDescr = ""
    private var titleSet = false
    private var accTitleSet = false
    private var accDescrSet = false

    fun parse(): ParseResult {
        val section = GitGraphConfigSection()
        val reader = ctx.readConfig(section)
        if (ctx.stopped) return ctx.result(null)
        val config = section.config()
        tokens = GitGraphLexer(text).tokenize()
        if (!readAll()) return ctx.result(null)
        if (ctx.mode == ParseMode.STRICT) {
            for (item in items) {
                if (item is Bad) {
                    ctx.problem(item.code, item.message, item.start, item.end)
                    return ctx.result(null)
                }
            }
        }
        currentBranch = config.mainBranchName
        branchNames.add(config.mainBranchName)
        branchOrders.add(config.mainBranchOrder)
        branchRanges.add(null)
        branchHeads[config.mainBranchName] = null
        for (item in items) {
            if (!ctx.charge(1)) return ctx.result(null)
            if (item is Bad) {
                ctx.problem(item.code, item.message, item.start, item.end)
                ctx.addStatement(item.spanStart, item.spanEnd, StatementKind.SKIPPED, item.complete)
                continue
            }
            val s = item as Stmt
            val applied = apply(s)
            if (ctx.stopped) break
            ctx.addStatement(s.start, s.spanEnd, if (applied) statementKind(s.kind) else StatementKind.SKIPPED, s.complete)
        }
        if (ctx.rejected) return ctx.result(null)
        return ctx.result(model(config, reader))
    }

    private fun statementKind(kind: Int): StatementKind = when (kind) {
        HEADER -> StatementKind.HEADER
        GitTok.COMMIT, GitTok.MERGE, GitTok.CHERRY_PICK -> StatementKind.GRAPH
        GitTok.BRANCH -> StatementKind.DECLARATION
        GitTok.CHECKOUT, GitTok.SWITCH -> StatementKind.SETTING
        GitTok.TITLE -> StatementKind.TITLE
        else -> StatementKind.ACCESSIBILITY
    }

    // ---- Pass 1: the grammar ----

    private fun kind(i: Int): Int = tokens.kinds[minOf(i, tokens.count - 1)]

    private fun start(i: Int): Int = tokens.starts[minOf(i, tokens.count - 1)]

    private fun end(i: Int): Int = tokens.ends[minOf(i, tokens.count - 1)]

    private fun tokenText(i: Int): String = text.substring(start(i), end(i))

    /** Where token [i]'s text starts, after the tabs and spaces ACC_DESCR, ACC_TITLE and TITLE take in front. */
    private fun visibleStart(i: Int): Int {
        var p = start(i)
        while (p < end(i) && (text[p] == ' ' || text[p] == '\t')) p++
        return p
    }

    /** What a message says was found at token [i]. */
    private fun found(i: Int): String = when (kind(i)) {
        GitTok.EOF -> "the end of the input"
        GitTok.NEWLINE -> "a line break"
        else -> "'" + ctx.quote(text.substring(visibleStart(i), end(i))) + "'"
    }

    /** Reads every statement into [items]. False when the parse must stop (a work budget). */
    private fun readAll(): Boolean {
        var i = 0
        while (kind(i) == GitTok.NEWLINE) i++
        i = header(i)
        while (true) {
            if (!ctx.charge(1)) return false
            when (val k = kind(i)) {
                GitTok.EOF -> return true
                GitTok.NEWLINE -> i++
                GitTok.ACC_DESCR, GitTok.ACC_TITLE, GitTok.TITLE -> {
                    val s = Stmt(k, start(i), end(i), 0, false)
                    s.value = tokenText(i)
                    i = endOfLine(i + 1, s, i)
                }
                GitTok.COMMIT, GitTok.BRANCH, GitTok.MERGE, GitTok.CHECKOUT, GitTok.SWITCH, GitTok.CHERRY_PICK -> i = statement(i)
                else -> i = bad(i, i, unexpected(i, "a statement"))
            }
        }
    }

    /** The header: `gitGraph`, `gitGraph:`, `gitGraph :` or `gitGraph LR:` (TB, BT). The index after it. */
    private fun header(first: Int): Int {
        var i = first
        val k = kind(i)
        if (k == GitTok.GIT_GRAPH_COLON) {
            i++
        } else if (k == GitTok.GIT_GRAPH) {
            i++
            val d = kind(i)
            if ((d == GitTok.LR || d == GitTok.TB || d == GitTok.BT) && kind(i + 1) == GitTok.COLON) {
                direction = when (d) {
                    GitTok.TB -> FlowDirection.TB
                    GitTok.BT -> FlowDirection.BT
                    else -> FlowDirection.LR
                }
                i += 2
            } else if (d == GitTok.COLON) {
                i++
            }
        } else {
            // Mermaid's detector takes `gitGraphX`; its grammar does not.
            return bad(first, first, "Expected 'gitGraph', found ${found(first)}")
        }
        val next = kind(i)
        val stmtStart = next == GitTok.COMMIT || next == GitTok.BRANCH || next == GitTok.MERGE || next == GitTok.CHECKOUT ||
            next == GitTok.SWITCH || next == GitTok.CHERRY_PICK || next == GitTok.ACC_DESCR || next == GitTok.ACC_TITLE ||
            next == GitTok.TITLE
        if (next != GitTok.NEWLINE && next != GitTok.EOF && !stmtStart) {
            val k2 = next
            val expected = if (k2 == GitTok.LR || k2 == GitTok.TB || k2 == GitTok.BT) "':' after the direction" else "a line break"
            return bad(first, i, unexpected(i, expected))
        }
        val s = Stmt(HEADER, start(first), end(i - 1), 0, false)
        val spanEnd: Int
        val complete: Boolean
        if (next == GitTok.NEWLINE) {
            spanEnd = end(i)
            complete = start(i) < ctx.virtualNewline && spanEnd <= tokens.unstableFrom
        } else {
            spanEnd = end(i - 1)
            complete = stmtStart && spanEnd <= tokens.unstableFrom
        }
        items.add(Stmt(HEADER, s.start, s.end, spanEnd, complete))
        return if (next == GitTok.NEWLINE) i + 1 else i
    }

    private fun unexpected(i: Int, expected: String): String {
        val k = kind(i)
        if (k == GitTok.ERROR) return "Unrecognized text '${ctx.quote(tokenText(i))}'"
        if (k == GitTok.UNCLOSED_STRING) return "A string (${text[start(i)]}) is not closed before the end of the input"
        return "Expected $expected, found ${found(i)}"
    }

    private fun codeAt(i: Int): DiagnosticCode = when (kind(i)) {
        GitTok.ERROR -> DiagnosticCode.UNRECOGNIZED_TEXT
        GitTok.UNCLOSED_STRING -> DiagnosticCode.UNTERMINATED
        else -> DiagnosticCode.UNEXPECTED_TOKEN
    }

    /**
     * A syntax error at token [at] in the statement that starts at token [first]: recorded with the
     * span to the end of the line (lenient mode skips it). The index after that line break.
     */
    private fun bad(first: Int, at: Int, message: String): Int {
        var j = at
        while (kind(j) != GitTok.NEWLINE && kind(j) != GitTok.EOF) j++
        val errEnd = if (kind(at) == GitTok.EOF || kind(at) == GitTok.NEWLINE) start(at) else end(at)
        val spanEnd = if (kind(j) == GitTok.NEWLINE) end(j) else start(j)
        // Cut short by the end of the input (an open string), or ended only by the appended line break.
        val complete = kind(j) == GitTok.NEWLINE && start(j) < ctx.virtualNewline && kind(at) != GitTok.UNCLOSED_STRING &&
            spanEnd <= tokens.unstableFrom
        val errStart = if (kind(at) == GitTok.EOF || kind(at) == GitTok.NEWLINE) start(at) else visibleStart(at)
        items.add(Bad(codeAt(at), message, errStart, errEnd, start(first), spanEnd, complete))
        return if (kind(j) == GitTok.NEWLINE) j + 1 else j
    }

    /** Langium's EOL after a statement: a line break (or the end). Adds [s]; the index after its line break. */
    private fun endOfLine(i: Int, s: Stmt, first: Int): Int {
        val k = kind(i)
        if (k != GitTok.NEWLINE && k != GitTok.EOF) return bad(first, i, unexpected(i, "a line break"))
        val last = end(i - 1)
        val spanEnd = if (k == GitTok.NEWLINE) end(i) else last
        val complete = k == GitTok.NEWLINE && start(i) < ctx.virtualNewline && spanEnd <= tokens.unstableFrom
        val done = Stmt(s.kind, s.start, last, spanEnd, complete)
        done.id = s.id
        done.message = s.message
        done.tags.addAll(s.tags)
        done.type = s.type
        done.name = s.name
        done.nameStart = s.nameStart
        done.nameEnd = s.nameEnd
        done.order = s.order
        done.parent = s.parent
        done.value = s.value
        items.add(done)
        return if (k == GitTok.NEWLINE) i + 1 else i
    }

    /** A commit, branch, merge, checkout or cherry-pick statement at token [first]. */
    private fun statement(first: Int): Int {
        val k = kind(first)
        val s = Stmt(k, start(first), end(first), 0, false)
        var i = first + 1
        when (k) {
            GitTok.COMMIT -> while (true) {
                when (kind(i)) {
                    GitTok.ID -> {
                        if (kind(i + 1) != GitTok.STRING) return bad(first, i + 1, unexpected(i + 1, "a string after 'id:'"))
                        s.id = stringValue(i + 1)
                        i += 2
                    }
                    GitTok.MSG -> {
                        if (kind(i + 1) != GitTok.STRING) return bad(first, i + 1, unexpected(i + 1, "a string after 'msg:'"))
                        s.message = stringValue(i + 1)
                        i += 2
                    }
                    GitTok.STRING -> {
                        s.message = stringValue(i)
                        i++
                    }
                    GitTok.TAG -> {
                        if (kind(i + 1) != GitTok.STRING) return bad(first, i + 1, unexpected(i + 1, "a string after 'tag:'"))
                        s.tags.add(stringValue(i + 1))
                        i += 2
                    }
                    GitTok.TYPE -> {
                        val t = commitType(kind(i + 1))
                        if (t < 0) return bad(first, i + 1, unexpected(i + 1, "NORMAL, REVERSE or HIGHLIGHT after 'type:'"))
                        s.type = t
                        i += 2
                    }
                    else -> break
                }
            }
            GitTok.BRANCH -> {
                if (!name(i, s)) return bad(first, i, unexpected(i, "a branch name"))
                i++
                if (kind(i) == GitTok.ORDER) {
                    if (kind(i + 1) != GitTok.INT) return bad(first, i + 1, unexpected(i + 1, "a whole number after 'order:'"))
                    s.order = tokenText(i + 1).toDouble()
                    i += 2
                }
            }
            GitTok.MERGE -> {
                if (!name(i, s)) return bad(first, i, unexpected(i, "a branch name"))
                i++
                while (true) {
                    when (kind(i)) {
                        GitTok.ID -> {
                            if (kind(i + 1) != GitTok.STRING) return bad(first, i + 1, unexpected(i + 1, "a string after 'id:'"))
                            s.id = stringValue(i + 1)
                            i += 2
                        }
                        GitTok.TAG -> {
                            if (kind(i + 1) != GitTok.STRING) return bad(first, i + 1, unexpected(i + 1, "a string after 'tag:'"))
                            s.tags.add(stringValue(i + 1))
                            i += 2
                        }
                        GitTok.TYPE -> {
                            val t = commitType(kind(i + 1))
                            if (t < 0) return bad(first, i + 1, unexpected(i + 1, "NORMAL, REVERSE or HIGHLIGHT after 'type:'"))
                            s.type = t
                            i += 2
                        }
                        else -> break
                    }
                }
            }
            GitTok.CHECKOUT, GitTok.SWITCH -> {
                if (!name(i, s)) return bad(first, i, unexpected(i, "a branch name"))
                i++
            }
            else -> while (true) {
                when (kind(i)) {
                    GitTok.ID -> {
                        if (kind(i + 1) != GitTok.STRING) return bad(first, i + 1, unexpected(i + 1, "a string after 'id:'"))
                        s.id = stringValue(i + 1)
                        i += 2
                    }
                    GitTok.TAG -> {
                        if (kind(i + 1) != GitTok.STRING) return bad(first, i + 1, unexpected(i + 1, "a string after 'tag:'"))
                        s.tags.add(stringValue(i + 1))
                        i += 2
                    }
                    GitTok.PARENT -> {
                        if (kind(i + 1) != GitTok.STRING) return bad(first, i + 1, unexpected(i + 1, "a string after 'parent:'"))
                        s.parent = stringValue(i + 1)
                        i += 2
                    }
                    else -> break
                }
            }
        }
        return endOfLine(i, s, first)
    }

    /** A branch name at token [i] (a REFERENCE or a string) into [s]; false when there is none. */
    private fun name(i: Int, s: Stmt): Boolean {
        val k = kind(i)
        if (k != GitTok.REFERENCE && k != GitTok.STRING) return false
        s.name = if (k == GitTok.STRING) stringValue(i) else tokenText(i)
        s.nameStart = start(i)
        s.nameEnd = end(i)
        return true
    }

    private fun commitType(k: Int): Int = when (k) {
        GitTok.NORMAL -> 0
        GitTok.REVERSE -> 1
        GitTok.HIGHLIGHT -> 2
        else -> -1
    }

    /** Langium's convertString: the quotes off, `\b \f \n \r \t \v \0` read, any other escaped character kept. */
    private fun stringValue(i: Int): String {
        val s = start(i)
        val e = end(i)
        val out = StringBuilder(e - s)
        var p = s + 1
        while (p < e - 1) {
            val c = text[p]
            if (c == '\\' && p + 1 < e - 1) {
                val d = text[p + 1]
                out.append(
                    when (d) {
                        'b' -> '\b'
                        'f' -> '\u000C'
                        'n' -> '\n'
                        'r' -> '\r'
                        't' -> '\t'
                        'v' -> '\u000B'
                        '0' -> '\u0000'
                        else -> d
                    },
                )
                p += 2
            } else {
                out.append(c)
                p++
            }
        }
        return out.toString()
    }

    // ---- Pass 2: the database ----

    /** Applies [s]; false (after a problem) when the database rejects it or a limit stops the parse. */
    private fun apply(s: Stmt): Boolean {
        when (s.kind) {
            HEADER -> return true
            GitTok.TITLE -> {
                title = GitGraphText.title(s.value)
                titleSet = true
            }
            GitTok.ACC_TITLE -> {
                accTitle = GitGraphText.accTitle(s.value)
                accTitleSet = true
            }
            GitTok.ACC_DESCR -> {
                accDescr = GitGraphText.accDescr(s.value)
                accDescrSet = true
            }
            GitTok.COMMIT -> return commit(s)
            GitTok.BRANCH -> return branch(s)
            GitTok.MERGE -> return merge(s)
            GitTok.CHECKOUT, GitTok.SWITCH -> return checkout(s, s.name ?: "")
            GitTok.CHERRY_PICK -> return cherryPick(s)
        }
        return true
    }

    private fun reject(s: Stmt, message: String): Boolean {
        ctx.problem(GitGraphFamily.REJECTED_BY_DATABASE, message, s.start, s.end)
        return false
    }

    private fun range(s: Stmt): SourceRange = ctx.range(s.start, s.end)

    /** A commit past the node limit, or parent links past the edge limit: stops the parse. */
    private fun overLimits(s: Stmt, links: Int): Boolean {
        if (ctx.overLimit(seq, ctx.limits.maxNodes, DiagnosticCode.TOO_MANY_NODES, "commits", s.start, s.end)) return true
        if (links > 0 && ctx.overLimit(edgeCount + links - 1, ctx.limits.maxEdges, DiagnosticCode.TOO_MANY_EDGES, "parent links", s.start, s.end)) {
            return true
        }
        return false
    }

    /** Mermaid's made-up id for the commit at [seq]: `<seq>-` and seven hex digits, here derived from [seq] (Pele's). */
    private fun nextId(): String {
        var salt = seq.toLong() + 1
        while (true) {
            val h = (salt.toInt() * GOLDEN).toLong() and 0xffffffffL
            val hex = h.toString(16)
            val padded = if (hex.length < 8) "0".repeat(8 - hex.length) + hex else hex
            val id = seq.toString() + "-" + padded.substring(0, 7)
            if (!commits.containsKey(id)) return id
            salt += GOLDEN_STEP
        }
    }

    private fun add(c: Commit, s: Stmt) {
        if (commits.containsKey(c.id)) {
            ctx.warning(GitGraphFamily.DUPLICATE_COMMIT_ID, "Commit ID ${c.id} already exists; Mermaid keeps only the later commit", s.start, s.end)
        }
        head = c
        commits[c.id] = c
        branchHeads[currentBranch] = c.id
        edgeCount += c.parents.size
    }

    private fun commit(s: Stmt): Boolean {
        val links = if (head == null) 0 else 1
        if (overLimits(s, links)) return false
        val custom = s.id
        val generated = custom.isNullOrEmpty()
        val id = if (custom.isNullOrEmpty()) nextId() else custom
        val type = when (s.type) {
            1 -> GitCommitType.REVERSE
            2 -> GitCommitType.HIGHLIGHT
            else -> GitCommitType.NORMAL
        }
        val h = head
        val c = Commit(
            id, generated, s.message ?: "", seq++, type, null, false, ArrayList(s.tags),
            if (h == null) emptyList() else listOf(h.id), currentBranch, null, null, range(s),
        )
        add(c, s)
        return true
    }

    private fun branch(s: Stmt): Boolean {
        val name = s.name ?: ""
        if (branchHeads.containsKey(name)) {
            return reject(
                s,
                "Trying to create an existing branch. (Help: Either use a new name if you want create a new branch or try using \"checkout $name\")",
            )
        }
        if (ctx.overLimit(branchNames.size, ctx.limits.maxSubgraphs, DiagnosticCode.TOO_MANY_SUBGRAPHS, "branches", s.start, s.end)) return false
        branchHeads[name] = head?.id
        branchNames.add(name)
        branchOrders.add(s.order ?: 0.0)
        branchRanges.add(range(s))
        return checkout(s, name)
    }

    private fun checkout(s: Stmt, name: String): Boolean {
        if (!branchHeads.containsKey(name)) {
            return reject(s, "Trying to checkout branch which is not yet created. (Help try using \"branch $name\")")
        }
        currentBranch = name
        val id = branchHeads[name]
        head = if (id.isNullOrEmpty()) null else commits[id]
        return true
    }

    private fun merge(s: Stmt): Boolean {
        val other = s.name ?: ""
        val customId = s.id ?: ""
        val currentCheck = branchHeads[currentBranch]
        val otherExists = branchHeads.containsKey(other)
        val otherCheck = branchHeads[other]
        val currentCommit = if (currentCheck.isNullOrEmpty()) null else commits[currentCheck]
        val otherCommit = if (otherCheck.isNullOrEmpty()) null else commits[otherCheck]
        if (currentCommit != null && otherCommit != null && currentCommit.branch == other) {
            return reject(s, "Cannot merge branch '$other' into itself.")
        }
        if (currentBranch == other) return reject(s, "Incorrect usage of \"merge\". Cannot merge a branch to itself")
        if (currentCommit == null) return reject(s, "Incorrect usage of \"merge\". Current branch ($currentBranch)has no commits")
        if (!otherExists) return reject(s, "Incorrect usage of \"merge\". Branch to be merged ($other) does not exist")
        if (otherCommit == null) return reject(s, "Incorrect usage of \"merge\". Branch to be merged ($other) has no commits")
        if (currentCommit === otherCommit) return reject(s, "Incorrect usage of \"merge\". Both branches have same head")
        if (customId.isNotEmpty() && commits.containsKey(customId)) {
            return reject(s, "Incorrect usage of \"merge\". Commit with id:$customId already exists, use different custom id")
        }
        val h = head
        if (overLimits(s, if (h == null) 0 else 2)) return false
        val generated = customId.isEmpty()
        val id = if (generated) nextId() else customId
        val customType = when (s.type) {
            0 -> GitCommitType.NORMAL
            1 -> GitCommitType.REVERSE
            2 -> GitCommitType.HIGHLIGHT
            else -> null
        }
        val c = Commit(
            id, generated, "merged branch $other into $currentBranch", seq++, GitCommitType.MERGE, customType, !generated,
            ArrayList(s.tags), if (h == null) emptyList() else listOf(h.id, otherCheck ?: ""), currentBranch, other, null, range(s),
        )
        add(c, s)
        return true
    }

    private fun cherryPick(s: Stmt): Boolean {
        val sourceId = s.id
        val parent = s.parent
        val source = if (sourceId.isNullOrEmpty()) null else commits[sourceId]
        if (source == null) return reject(s, "Incorrect usage of \"cherryPick\". Source commit id should exist and provided")
        if (!parent.isNullOrEmpty() && parent !in source.parents) {
            return reject(s, "Invalid operation: The specified parent commit is not an immediate parent of the cherry-picked commit.")
        }
        if (source.type == GitCommitType.MERGE && parent.isNullOrEmpty()) {
            return reject(s, "Incorrect usage of cherry-pick: If the source commit is a merge commit, an immediate parent commit must be specified.")
        }
        if (source.branch == currentBranch) return reject(s, "Incorrect usage of \"cherryPick\". Source commit is already on current branch")
        val currentId = branchHeads[currentBranch]
        if (currentId.isNullOrEmpty() || commits[currentId] == null) {
            return reject(s, "Incorrect usage of \"cherry-pick\". Current branch ($currentBranch)has no commits")
        }
        val h = head
        if (overLimits(s, if (h == null) 0 else 2)) return false
        val tags = ArrayList<String>()
        if (s.tags.isNotEmpty()) {
            for (t in s.tags) if (t.isNotEmpty()) tags.add(t)
        } else {
            tags.add("cherry-pick:" + source.id + if (source.type == GitCommitType.MERGE) "|parent:" + (parent ?: "undefined") else "")
        }
        val c = Commit(
            nextId(), true, "cherry-picked ${source.message} into $currentBranch", seq++, GitCommitType.CHERRY_PICK, null, false,
            tags, if (h == null) emptyList() else listOf(h.id, source.id), currentBranch, null, source.id, range(s),
        )
        add(c, s)
        return true
    }

    private fun model(config: GitGraphConfig, reader: ConfigReader?): GitGraphModel {
        val sorted = ArrayList(commits.values)
        sorted.sortBy { it.seq }
        val list = ArrayList<GitCommit>(sorted.size)
        for (c in sorted) {
            list.add(
                GitCommit(
                    c.id, "node:" + c.id, c.generated, c.message, c.seq, c.type, c.customType, c.customId, c.tags, c.parents,
                    c.branch, c.mergedBranch, c.picked, c.range,
                ),
            )
        }
        // getBranchesAsObjArray: by order, ties in creation order (a stable sort on `a.order - b.order`).
        val order = ArrayList<Int>(branchNames.size)
        for (k in branchNames.indices) order.add(k)
        val ranked = order.sortedWith(
            Comparator { a, b ->
                val d = branchOrders[a] - branchOrders[b]
                if (d < 0.0) -1 else if (d > 0.0) 1 else 0
            },
        )
        val branches = ArrayList<GitBranch>(ranked.size)
        for (k in ranked) {
            val name = branchNames[k]
            branches.add(GitBranch(name, "cluster:$name", branchOrders[k], branchHeads[name], branchRanges[k]))
        }
        return GitGraphModel(
            direction, list, branches, currentBranch, head?.id, config,
            if (accTitleSet && accTitle.isNotEmpty()) accTitle else null,
            if (accDescrSet && accDescr.isNotEmpty()) accDescr else null,
            if (titleSet && title.isNotEmpty()) title else null,
            reader?.title,
            reader?.themeVariables() ?: emptyList(),
        )
    }

    private companion object {
        /** The header's kind in [Stmt]: not a token kind. */
        const val HEADER = -2

        /** Pele's multiplier and step for made-up ids (2654435761, Knuth's golden ratio hash). */
        val GOLDEN: Int = 0x9e3779b1L.toInt()
        const val GOLDEN_STEP = 0x9e3779b1L
    }
}

/**
 * Mermaid's clean-ups of `title`, `accTitle` and `accDescr` (Mermaid's common value converter, then
 * commonDb's setters; DOMPurify is not ported).
 */
internal object GitGraphText {
    /** `title([\t ][^\n\r]*|)`, its value trimmed with runs of tabs and spaces made one space. */
    fun title(token: String): String {
        val at = token.indexOf("title")
        return single(token.substring(at + 5))
    }

    /** `accTitle[\t ]*:([^\n\r]*)`, trimmed and collapsed; setAccTitle then drops leading white space. */
    fun accTitle(token: String): String {
        val at = token.indexOf("accTitle")
        val colon = token.indexOf(':', at + 8)
        return MermaidLexing.accTitle(single(token.substring(colon + 1)))
    }

    /** `accDescr(?:[\t ]*:([^\n\r]*)|\s*{([^}]*)})`: the line form as [accTitle]; the block form's lines cleaned. */
    fun accDescr(token: String): String {
        val at = token.indexOf("accDescr")
        var p = at + 8
        while (p < token.length && (token[p] == ' ' || token[p] == '\t')) p++
        val value = if (p < token.length && token[p] == ':') {
            single(token.substring(p + 1))
        } else {
            val open = token.indexOf('{', at + 8)
            val close = token.indexOf('}', open + 1)
            block(token.substring(open + 1, close))
        }
        return MermaidLexing.accDescription(value)
    }

    /** `.trim().replace(/[\t ]{2,}/gm, ' ')`. */
    private fun single(s: String): String = collapseBlanks(MermaidLexing.jsTrim(s))

    /** The block form's clean-up: `/^\s*\/gm`, `/\s+$/gm` and `/[\t ]{2,}/gm` removed or made one space, `/[\n\r]{2,}/gm` one `\n`. */
    private fun block(s: String): String {
        // `^\s*` (multiline): white space right after a line terminator (or at the start) goes, with any line breaks in it.
        val a = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if ((i == 0 || isLineTerminator(s[i - 1])) && CharClasses.isJsSpace(s[i])) {
                while (i < s.length && CharClasses.isJsSpace(s[i])) i++
                continue
            }
            a.append(s[i])
            i++
        }
        // `\s+$` (multiline): in each run of white space, everything before its last line terminator
        // (after its first character), or the whole run at the end of the text.
        val t = a.toString()
        val b = StringBuilder(t.length)
        i = 0
        while (i < t.length) {
            if (!CharClasses.isJsSpace(t[i])) {
                b.append(t[i])
                i++
                continue
            }
            var e = i
            while (e < t.length && CharClasses.isJsSpace(t[e])) e++
            var cut = -1
            if (e == t.length) {
                cut = e
            } else {
                var j = e - 1
                while (j > i) {
                    if (isLineTerminator(t[j])) {
                        cut = j
                        break
                    }
                    j--
                }
            }
            if (cut < 0) b.append(t, i, e) else b.append(t, cut, e)
            i = e
        }
        val c = collapseBlanks(b.toString())
        // `[\n\r]{2,}` → `\n`.
        val d = StringBuilder(c.length)
        i = 0
        while (i < c.length) {
            if (c[i] == '\n' || c[i] == '\r') {
                var e = i
                while (e < c.length && (c[e] == '\n' || c[e] == '\r')) e++
                if (e - i >= 2) d.append('\n') else d.append(c[i])
                i = e
                continue
            }
            d.append(c[i])
            i++
        }
        return d.toString()
    }

    private fun isLineTerminator(c: Char): Boolean = c == '\n' || c == '\r' || c == ' ' || c == ' '

    /** `/[\t ]{2,}/g` → one space. */
    private fun collapseBlanks(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == ' ' || s[i] == '\t') {
                var e = i
                while (e < s.length && (s[e] == ' ' || s[e] == '\t')) e++
                if (e - i >= 2) out.append(' ') else out.append(s[i])
                i = e
                continue
            }
            out.append(s[i])
            i++
        }
        return out.toString()
    }
}

/** The `gitGraph:` settings: `mainBranchName`, `mainBranchOrder` and the four flags the renderer reads. */
internal class GitGraphConfigSection : ConfigSection() {
    override val key: String get() = "gitGraph"
    override val directiveConfigKey: String get() = "gitGraph"

    var mainBranchName = "main"
    var mainBranchOrder = 0.0
    var showBranches = true
    var showCommitLabel = true
    var rotateCommitLabel = true
    var parallelCommits = false

    override fun clear() {
        mainBranchName = "main"
        mainBranchOrder = 0.0
        showBranches = true
        showCommitLabel = true
        rotateCommitLabel = true
        parallelCommits = false
    }

    override fun read(map: ConfigValue, clearOnNull: Boolean, reader: ConfigReader) {
        for (i in map.keys.indices) {
            val key = map.keys[i]
            val v = map.values[i]
            if (v.kind == ConfigValue.NULL) {
                if (!clearOnNull) continue
                when (key) {
                    "mainBranchName" -> mainBranchName = "main"
                    "mainBranchOrder" -> mainBranchOrder = 0.0
                    "showBranches" -> showBranches = true
                    "showCommitLabel" -> showCommitLabel = true
                    "rotateCommitLabel" -> rotateCommitLabel = true
                    "parallelCommits" -> parallelCommits = false
                }
                continue
            }
            when (key) {
                "mainBranchName" -> if (v.kind == ConfigValue.STRING) {
                    mainBranchName = v.text
                } else {
                    reader.ignoredValue("gitGraph.$key", "it is not text", map.keyStarts[i], map.keyEnds[i])
                }
                "mainBranchOrder" -> {
                    // Mermaid sorts the branches on `a.order - b.order`, so JavaScript's Number() of the value.
                    val d = when (v.kind) {
                        ConfigValue.NUMBER, ConfigValue.STRING -> JsNumber.parse(v.text).let { if (it.isNaN()) null else it }
                        ConfigValue.BOOL -> if (v.text == "true") 1.0 else 0.0
                        else -> null
                    }
                    if (d != null) {
                        mainBranchOrder = d
                    } else {
                        reader.ignoredValue("gitGraph.$key", "it is not a number", map.keyStarts[i], map.keyEnds[i])
                    }
                }
                "showBranches" -> showBranches = v.truthy()
                "showCommitLabel" -> showCommitLabel = v.truthy()
                "rotateCommitLabel" -> rotateCommitLabel = v.truthy()
                "parallelCommits" -> parallelCommits = v.truthy()
                else -> reader.ignored("gitGraph.$key", map.keyStarts[i], map.keyEnds[i])
            }
        }
    }

    fun config(): GitGraphConfig {
        if (mainBranchName == "main" && mainBranchOrder == 0.0 && showBranches && showCommitLabel && rotateCommitLabel && !parallelCommits) {
            return GitGraphConfig.DEFAULT
        }
        return GitGraphConfig(mainBranchName, mainBranchOrder, showBranches, showCommitLabel, rotateCommitLabel, parallelCommits)
    }
}
