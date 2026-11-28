package com.makeramen.merfolk.core

// The requirement diagram lexer: internal. Port changes line by line to RequirementLexer.swift.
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
// The lexer reads Mermaid's entity-encoded text ([ClassEntityText]): `#amp;` is no comment.

/** The requirement diagram's tokens, as Mermaid's grammar names them. */
internal object ReqTok {
    const val END = 0
    const val ERROR = 1
    const val TITLE = 2
    const val ACC_TITLE = 3
    const val ACC_TITLE_VALUE = 4
    const val ACC_DESCR = 5
    const val ACC_DESCR_VALUE = 6
    const val ACC_DESCR_MULTILINE_VALUE = 7
    const val DIRECTION_TB = 8
    const val DIRECTION_BT = 9
    const val DIRECTION_RL = 10
    const val DIRECTION_LR = 11
    const val NEWLINE = 12
    const val EOF = 13
    const val RD = 14
    const val STRUCT_START = 15
    const val STRUCT_STOP = 16
    const val STYLE_SEPARATOR = 17
    const val COLONSEP = 18
    const val ID = 19
    const val TEXT = 20
    const val RISK = 21
    const val VERIFYMTHD = 22
    const val REQUIREMENT = 23
    const val FUNCTIONAL_REQUIREMENT = 24
    const val INTERFACE_REQUIREMENT = 25
    const val PERFORMANCE_REQUIREMENT = 26
    const val PHYSICAL_REQUIREMENT = 27
    const val DESIGN_CONSTRAINT = 28
    const val LOW_RISK = 29
    const val MED_RISK = 30
    const val HIGH_RISK = 31
    const val VERIFY_ANALYSIS = 32
    const val VERIFY_DEMONSTRATION = 33
    const val VERIFY_INSPECTION = 34
    const val VERIFY_TEST = 35
    const val ELEMENT = 36
    const val CONTAINS = 37
    const val COPIES = 38
    const val DERIVES = 39
    const val SATISFIES = 40
    const val VERIFIES = 41
    const val REFINES = 42
    const val TRACES = 43
    const val TYPE = 44
    const val DOCREF = 45
    const val STYLE = 46
    const val CLASSDEF = 47
    const val CLASS = 48
    const val ALPHA = 49
    const val COLON = 50
    const val SEMICOLON = 51
    const val PERCENT = 52
    const val MINUS = 53
    const val BRKT = 54
    const val END_ARROW_L = 55
    const val END_ARROW_R = 56
    const val LINE = 57
    const val QSTRING = 58
    const val UNQSTRING = 59
    const val COMMA = 60

    /** merfolk's own: `accDescr {`, which Mermaid's lexer matches without a token. */
    const val ACC_DESCR_BLOCK = 61

    /** The keywords, lower case, by token: from [ID] to [CLASS] (and [RD]). */
    private val KEYWORDS: Array<Pair<String, Int>> = arrayOf(
        "requirementdiagram" to RD, "id" to ID, "text" to TEXT, "risk" to RISK, "verifymethod" to VERIFYMTHD,
        "requirement" to REQUIREMENT, "functionalrequirement" to FUNCTIONAL_REQUIREMENT,
        "interfacerequirement" to INTERFACE_REQUIREMENT, "performancerequirement" to PERFORMANCE_REQUIREMENT,
        "physicalrequirement" to PHYSICAL_REQUIREMENT, "designconstraint" to DESIGN_CONSTRAINT, "low" to LOW_RISK,
        "medium" to MED_RISK, "high" to HIGH_RISK, "analysis" to VERIFY_ANALYSIS, "demonstration" to VERIFY_DEMONSTRATION,
        "inspection" to VERIFY_INSPECTION, "test" to VERIFY_TEST, "element" to ELEMENT, "contains" to CONTAINS,
        "copies" to COPIES, "derives" to DERIVES, "satisfies" to SATISFIES, "verifies" to VERIFIES, "refines" to REFINES,
        "traces" to TRACES, "type" to TYPE, "docref" to DOCREF, "style" to STYLE, "classdef" to CLASSDEF, "class" to CLASS,
    )

    /** The keyword token [word] is (any case of ASCII letters), or -1. */
    fun keyword(text: String, start: Int, end: Int): Int {
        val n = end - start
        if (n > 22) return -1
        for ((k, t) in KEYWORDS) {
            if (k.length != n) continue
            var same = true
            for (i in 0 until n) {
                val c = text[start + i]
                if (c.code >= 128 || c.lowercaseChar() != k[i]) {
                    same = false
                    break
                }
            }
            if (same) return t
        }
        return -1
    }
}

/**
 * The tokens of one text, in parallel: [types], [starts], [ends] (in the encoded text) and [texts]
 * (an unquoted string trimmed). [endState] is the lexer's state at the end of the input.
 */
internal class ReqTokens(
    val types: IntArray,
    val starts: IntArray,
    val ends: IntArray,
    val texts: Array<String?>,
    val size: Int,
    val endState: Int,
)

internal class RequirementLexer(private val text: String) {
    private val n = text.length
    private var types = IntArray(64)
    private var starts = IntArray(64)
    private var ends = IntArray(64)
    private var texts = arrayOfNulls<String>(64)
    private var size = 0
    private var p = 0

    // The state stack (Jison's begin/popState).
    private val stack = ArrayList<Int>()
    private var state = INITIAL

    // Where each kind of direction statement starts and where its keyword ends, found in one pass.
    private val dirStarts = arrayOf(ArrayList<Int>(), ArrayList(), ArrayList(), ArrayList())
    private val dirEnds = arrayOf(ArrayList<Int>(), ArrayList(), ArrayList(), ArrayList())
    private val dirSeen = IntArray(4)
    private var lineEnd = -1

    private fun put(type: Int, start: Int, end: Int, value: String? = null) {
        if (size == types.size) {
            types = types.copyOf(size * 2)
            starts = starts.copyOf(size * 2)
            ends = ends.copyOf(size * 2)
            texts = texts.copyOf(size * 2)
        }
        types[size] = type
        starts[size] = start
        ends[size] = end
        texts[size] = value
        size++
        p = end
    }

    private fun push(s: Int) {
        stack.add(state)
        state = s
    }

    private fun pop() {
        if (stack.isNotEmpty()) state = stack.removeAt(stack.size - 1)
    }

    private fun at(i: Int): Int = if (i < n) text[i].code else -1

    /** [word] (lower case) at [q], ASCII letters of any case. */
    private fun letters(q: Int, word: String): Boolean {
        if (q + word.length > n) return false
        for (k in word.indices) {
            val c = text[q + k]
            if (c.code >= 128 || c.lowercaseChar() != word[k]) return false
        }
        return true
    }

    /** The end of a `\n` from [q] (the input's end when none). */
    private fun lineBreak(q: Int): Int {
        val e = text.indexOf('\n', q)
        return if (e < 0) n else e
    }

    /** `<keyword>\s*<mark>\s*` at [q]: its end, or -1. */
    private fun keyThen(q: Int, keyword: String, mark: Char): Int {
        if (!letters(q, keyword)) return -1
        var e = q + keyword.length
        while (e < n && CharClasses.isJsSpace(text[e])) e++
        if (e >= n || text[e] != mark) return -1
        e++
        while (e < n && CharClasses.isJsSpace(text[e])) e++
        return e
    }

    /**
     * Finds every `direction\s+(TB|BT|RL|LR)` (any case of ASCII letters), as the four rules' regular
     * expression finds them going through the text: each match ends after its two letters.
     */
    private fun findDirections() {
        var i = 0
        while (i + 9 <= n) {
            val c = text[i]
            if ((c == 'd' || c == 'D') && letters(i, "direction")) {
                var e = i + 9
                val spaces = e
                while (e < n && CharClasses.isJsSpace(text[e])) e++
                if (e > spaces && e + 2 <= n) {
                    val kind = when {
                        letters(e, "tb") -> 0
                        letters(e, "bt") -> 1
                        letters(e, "rl") -> 2
                        letters(e, "lr") -> 3
                        else -> -1
                    }
                    if (kind >= 0) {
                        dirStarts[kind].add(i)
                        dirEnds[kind].add(e + 2)
                        i = e + 2
                        continue
                    }
                }
            }
            i++
        }
    }

    /** `.*direction\s+XX[^\n]*`: the first rule (TB, BT, RL, LR) with a statement on this line from p. */
    private fun direction(): Boolean {
        if (lineEnd < p) {
            var e = p
            while (e < n && !CharClasses.isDotLineEnd(text[e])) e++
            lineEnd = e
            for (k in 0 until 4) {
                val list = dirStarts[k]
                var j = dirSeen[k]
                while (j < list.size && list[j] <= lineEnd) j++
                dirSeen[k] = j
            }
        }
        for (k in 0 until 4) {
            val j = dirSeen[k] - 1
            if (j >= 0 && dirStarts[k][j] >= p) {
                put(ReqTok.DIRECTION_TB + k, p, lineBreak(dirEnds[k][j]))
                return true
            }
        }
        return false
    }

    /** One token (or skipped text) in the INITIAL state; false when no rule matches. */
    private fun initial(c: Char): Boolean {
        // "title"\s[^#\n;]+
        if (letters(p, "title") && p + 5 < n && CharClasses.isJsSpace(text[p + 5])) {
            var q = p + 6
            while (q < n && text[q] != '#' && text[q] != '\n' && text[q] != ';') q++
            if (q > p + 6) {
                put(ReqTok.TITLE, p, q)
                return true
            }
        }
        var e = keyThen(p, "acctitle", ':')
        if (e >= 0) {
            put(ReqTok.ACC_TITLE, p, e)
            push(ACC_TITLE)
            return true
        }
        e = keyThen(p, "accdescr", ':')
        if (e >= 0) {
            put(ReqTok.ACC_DESCR, p, e)
            push(ACC_DESCR)
            return true
        }
        e = keyThen(p, "accdescr", '{')
        if (e >= 0) {
            put(ReqTok.ACC_DESCR_BLOCK, p, e)
            push(ACC_DESCR_MULTILINE)
            return true
        }
        if (anyDirection && !CharClasses.isDotLineEnd(c) && direction()) return true
        // (\r?\n)+
        if (c == '\n' || (c == '\r' && at(p + 1) == '\n'.code)) {
            var q = p
            while (q < n) {
                if (text[q] == '\n') {
                    q++
                } else if (text[q] == '\r' && q + 1 < n && text[q + 1] == '\n') {
                    q += 2
                } else {
                    break
                }
            }
            put(ReqTok.NEWLINE, p, q)
            return true
        }
        if (CharClasses.isJsSpace(c)) {
            p++
            while (p < n && CharClasses.isJsSpace(text[p])) p++
            return true
        }
        // `\#[^\n]*` and `\%%[^\n]*`, which Jison reads as one `%` (Mermaid takes `% c` as a comment).
        if (c == '#' || c == '%') {
            p = lineBreak(p)
            return true
        }
        if (CharClasses.isWord(c)) {
            var q = p + 1
            while (q < n && CharClasses.isWord(text[q])) q++
            val keyword = ReqTok.keyword(text, p, q)
            if (keyword >= 0) {
                if (keyword == ReqTok.STYLE || keyword == ReqTok.CLASSDEF || keyword == ReqTok.CLASS) push(STYLE)
                put(keyword, p, q)
                return true
            }
            // [\w][^:,\r\n\{\<\>\-\=]*
            while (q < n && !isStringStop(text[q])) q++
            put(ReqTok.UNQSTRING, p, q, MermaidLexing.jsTrim(text.substring(p, q)))
            return true
        }
        when (c) {
            '{' -> put(ReqTok.STRUCT_START, p, p + 1)
            '}' -> put(ReqTok.STRUCT_STOP, p, p + 1)
            ':' -> if (at(p + 1) == ':'.code && at(p + 2) == ':'.code) put(ReqTok.STYLE_SEPARATOR, p, p + 3) else put(ReqTok.COLONSEP, p, p + 1)
            '<' -> {
                if (at(p + 1) != '-'.code) return false
                put(ReqTok.END_ARROW_L, p, p + 2)
            }
            '-' -> if (at(p + 1) == '>'.code) put(ReqTok.END_ARROW_R, p, p + 2) else put(ReqTok.LINE, p, p + 1)
            '"' -> {
                p++
                push(STRING)
            }
            ',' -> put(ReqTok.COMMA, p, p + 1)
            else -> return false
        }
        return true
    }

    /** One token (or a skipped space) in the style state; false when no rule matches. */
    private fun style(c: Char): Boolean {
        if (CharClasses.isWord(c)) {
            var q = p + 1
            while (q < n && CharClasses.isWord(text[q])) q++
            put(ReqTok.ALPHA, p, q)
            return true
        }
        when (c) {
            ':' -> put(ReqTok.COLON, p, p + 1)
            ';' -> put(ReqTok.SEMICOLON, p, p + 1)
            '%' -> put(ReqTok.PERCENT, p, p + 1)
            '-' -> put(ReqTok.MINUS, p, p + 1)
            '#' -> put(ReqTok.BRKT, p, p + 1)
            ' ' -> p++
            '"' -> {
                p++
                push(STRING)
            }
            '\n' -> {
                pop()
                p++
            }
            ',' -> put(ReqTok.COMMA, p, p + 1)
            else -> return false
        }
        return true
    }

    private var anyDirection = false

    fun tokenize(): ReqTokens {
        findDirections()
        for (k in 0 until 4) if (dirStarts[k].isNotEmpty()) anyDirection = true
        while (p < n) {
            val c = text[p]
            var ok = true
            when (state) {
                INITIAL -> ok = initial(c)
                STYLE -> ok = style(c)
                STRING -> {
                    if (c == '"') {
                        pop()
                        p++
                    } else {
                        val e = text.indexOf('"', p)
                        val end = if (e < 0) n else e
                        put(ReqTok.QSTRING, p, end, text.substring(p, end))
                    }
                }
                ACC_TITLE -> {
                    pop()
                    val e = lineBreak(p)
                    put(ReqTok.ACC_TITLE_VALUE, p, e, text.substring(p, e))
                }
                ACC_DESCR -> {
                    pop()
                    val e = lineBreak(p)
                    put(ReqTok.ACC_DESCR_VALUE, p, e, text.substring(p, e))
                }
                else -> { // ACC_DESCR_MULTILINE
                    if (c == '}') {
                        pop()
                        p++
                    } else {
                        val e = text.indexOf('}', p)
                        val end = if (e < 0) n else e
                        put(ReqTok.ACC_DESCR_MULTILINE_VALUE, p, end, text.substring(p, end))
                    }
                }
            }
            if (!ok) {
                // Mermaid's lexer throws here: no rule matches. For lenient mode, lexing goes on at the
                // line break, in the INITIAL state (strict mode stops at the first problem).
                put(ReqTok.ERROR, p, p + 1)
                p = lineBreak(p)
                stack.clear()
                state = INITIAL
            }
        }
        // At the end of the input Jison still tries the rules that can match nothing, once.
        val endState = state
        when (state) {
            INITIAL -> put(ReqTok.EOF, n, n)
            STRING -> put(ReqTok.QSTRING, n, n, "")
            ACC_TITLE -> put(ReqTok.ACC_TITLE_VALUE, n, n, "")
            ACC_DESCR -> put(ReqTok.ACC_DESCR_VALUE, n, n, "")
            ACC_DESCR_MULTILINE -> put(ReqTok.ACC_DESCR_MULTILINE_VALUE, n, n, "")
        }
        put(ReqTok.END, n, n)
        return ReqTokens(types, starts, ends, texts, size, endState)
    }

    companion object {
        const val INITIAL = 0
        const val STRING = 1
        const val STYLE = 2
        const val ACC_TITLE = 3
        const val ACC_DESCR = 4
        const val ACC_DESCR_MULTILINE = 5

        /** What ends an unquoted string: `:`, `,`, `\r`, `\n`, `{`, `<`, `>`, `-`, `=`. */
        fun isStringStop(c: Char): Boolean =
            c == ':' || c == ',' || c == '\r' || c == '\n' || c == '{' || c == '<' || c == '>' || c == '-' || c == '='
    }
}
