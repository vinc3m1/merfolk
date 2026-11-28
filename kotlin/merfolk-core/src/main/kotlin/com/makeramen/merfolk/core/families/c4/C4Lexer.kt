package com.makeramen.merfolk.core

// The C4 diagram lexer: internal. Port changes line by line to C4Lexer.swift.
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

internal object C4Tok {
    const val END = 0 // Jison's $end
    const val ERROR = 1 // no rule matches: Mermaid's lexical error
    const val NEWLINE = 2
    const val EOF = 3
    const val EOF_IN_STRUCT = 4
    const val DIRECTION = 5
    const val TITLE = 6
    const val ACC_DESCRIPTION = 7
    const val ACC_TITLE = 8
    const val ACC_TITLE_VALUE = 9
    const val ACC_DESCR = 10
    const val ACC_DESCR_VALUE = 11
    const val ACC_DESCR_MULTILINE_VALUE = 12
    const val HEADER = 13 // aux: the index into HEADERS
    const val KEYWORD = 14 // aux: the index into KEYWORDS
    const val LBRACE = 15
    const val RBRACE = 16
    const val ATTRIBUTE_EMPTY = 17
    const val STR = 18
    const val STR_KEY = 19
    const val STR_VALUE = 20

    /** The header words, `C4Context` first. */
    val HEADERS = arrayOf("C4Context", "C4Container", "C4Component", "C4Dynamic", "C4Deployment")

    // What a keyword does in the grammar.
    const val PERSON_OR_SYSTEM = 0 // addPersonOrSystem(kind, ...)
    const val CONTAINER = 1 // addContainer(kind, ...)
    const val COMPONENT = 2 // addComponent(kind, ...)
    const val BOUNDARY = 3 // addPersonOrSystemBoundary, with `kind` spliced in at 2 when not empty
    const val CONTAINER_BOUNDARY = 4 // addContainerBoundary, `CONTAINER` spliced in
    const val NODE = 5 // addDeploymentNode(kind, ...)
    const val REL = 6 // addRel(kind, ...)
    const val REL_INDEX = 7 // addRel('rel', ...) without its first argument
    const val UPDATE_ELEMENT_STYLE = 8
    const val UPDATE_REL_STYLE = 9
    const val UPDATE_LAYOUT_CONFIG = 10

    /** One keyword: its word, what it does ([action]) and its kind (`typeC4Shape`, a node or relationship type, a boundary's type). */
    class Keyword(val word: String, val action: Int, val kind: String)

    /** The keywords, in the grammar's rule order (each ends at `\b`, so the order does not change what matches). */
    val KEYWORDS = arrayOf(
        Keyword("Person_Ext", PERSON_OR_SYSTEM, "external_person"),
        Keyword("Person", PERSON_OR_SYSTEM, "person"),
        Keyword("SystemQueue_Ext", PERSON_OR_SYSTEM, "external_system_queue"),
        Keyword("SystemDb_Ext", PERSON_OR_SYSTEM, "external_system_db"),
        Keyword("System_Ext", PERSON_OR_SYSTEM, "external_system"),
        Keyword("SystemQueue", PERSON_OR_SYSTEM, "system_queue"),
        Keyword("SystemDb", PERSON_OR_SYSTEM, "system_db"),
        Keyword("System", PERSON_OR_SYSTEM, "system"),
        Keyword("Boundary", BOUNDARY, ""),
        Keyword("Enterprise_Boundary", BOUNDARY, "ENTERPRISE"),
        Keyword("System_Boundary", BOUNDARY, "SYSTEM"),
        Keyword("ContainerQueue_Ext", CONTAINER, "external_container_queue"),
        Keyword("ContainerDb_Ext", CONTAINER, "external_container_db"),
        Keyword("Container_Ext", CONTAINER, "external_container"),
        Keyword("ContainerQueue", CONTAINER, "container_queue"),
        Keyword("ContainerDb", CONTAINER, "container_db"),
        Keyword("Container", CONTAINER, "container"),
        Keyword("Container_Boundary", CONTAINER_BOUNDARY, "CONTAINER"),
        Keyword("ComponentQueue_Ext", COMPONENT, "external_component_queue"),
        Keyword("ComponentDb_Ext", COMPONENT, "external_component_db"),
        Keyword("Component_Ext", COMPONENT, "external_component"),
        Keyword("ComponentQueue", COMPONENT, "component_queue"),
        Keyword("ComponentDb", COMPONENT, "component_db"),
        Keyword("Component", COMPONENT, "component"),
        Keyword("Deployment_Node", NODE, "node"),
        Keyword("Node", NODE, "node"),
        Keyword("Node_L", NODE, "nodeL"),
        Keyword("Node_R", NODE, "nodeR"),
        Keyword("Rel", REL, "rel"),
        Keyword("BiRel", REL, "birel"),
        Keyword("Rel_Up", REL, "rel_u"),
        Keyword("Rel_U", REL, "rel_u"),
        Keyword("Rel_Down", REL, "rel_d"),
        Keyword("Rel_D", REL, "rel_d"),
        Keyword("Rel_Left", REL, "rel_l"),
        Keyword("Rel_L", REL, "rel_l"),
        Keyword("Rel_Right", REL, "rel_r"),
        Keyword("Rel_R", REL, "rel_r"),
        Keyword("Rel_Back", REL, "rel_b"),
        Keyword("RelIndex", REL_INDEX, "rel"),
        Keyword("UpdateElementStyle", UPDATE_ELEMENT_STYLE, "update_el_style"),
        Keyword("UpdateRelStyle", UPDATE_REL_STYLE, "update_rel_style"),
        Keyword("UpdateLayoutConfig", UPDATE_LAYOUT_CONFIG, "update_layout_config"),
    )

    /** Whether keyword [aux] opens a boundary (`{` follows its arguments). */
    fun opensBoundary(aux: Int): Boolean {
        val a = KEYWORDS[aux].action
        return a == BOUNDARY || a == CONTAINER_BOUNDARY || a == NODE
    }

    /** An attribute token: one argument, or the key of `$key="value"`. */
    fun isAttribute(t: Int): Boolean = t == STR || t == STR_KEY || t == ATTRIBUTE_EMPTY
}

internal class C4Tokens(val types: IntArray, val starts: IntArray, val ends: IntArray, val aux: IntArray, val size: Int)

internal class C4Lexer(private val t: String) {
    private val n = t.length
    private var types = IntArray(64)
    private var starts = IntArray(64)
    private var ends = IntArray(64)
    private var aux = IntArray(64)
    private var size = 0
    private var stack = IntArray(8)
    private var depth = 0
    private var state = INITIAL
    private var p = 0
    private var done = false
    private val direction = DirectionRules(t)

    private fun emit(type: Int, s: Int, e: Int, a: Int = 0) {
        if (size == types.size) {
            types = types.copyOf(size * 2)
            starts = starts.copyOf(size * 2)
            ends = ends.copyOf(size * 2)
            aux = aux.copyOf(size * 2)
        }
        types[size] = type
        starts[size] = s
        ends[size] = e
        aux[size] = a
        size++
        p = e
    }

    private fun push(s: Int) {
        if (depth == stack.size) stack = stack.copyOf(depth * 2)
        stack[depth++] = state
        state = s
    }

    /** Jison's popState: the outermost state stays. */
    private fun pop() {
        if (depth > 0) state = stack[--depth]
    }

    /** The end of a run of spaces (` ` only, as `[ ]*`) from [q]. */
    private fun spaces(q: Int): Int {
        var e = q
        while (e < n && t[e] == ' ') e++
        return e
    }

    /** Every token, through Jison's end. */
    fun tokenize(): C4Tokens {
        while (true) {
            if (done) {
                emit(C4Tok.END, n, n)
                break
            }
            if (p >= n) done = true
            if (!step()) {
                // A lexical error: start again at the next line, outside any element.
                val at = p
                emit(C4Tok.ERROR, at, at)
                var q = at
                while (q < n && t[q] != '\n') q++
                p = q
                depth = 0
                state = INITIAL
                done = false
            }
        }
        return C4Tokens(types, starts, ends, aux, size)
    }

    /** One rule at [p] in the current state: false when none matches (a lexical error, or Jison's end when at the end). */
    private fun step(): Boolean {
        when (state) {
            INITIAL -> return initial()
            ELEMENT -> {
                // <<EOF>> EOF_IN_STRUCT, `[(][ ]*[,]`, `[(]`, `[)]`.
                if (p >= n) {
                    emit(C4Tok.EOF_IN_STRUCT, n, n)
                    return true
                }
                if (t[p] == '(') {
                    val s = spaces(p + 1)
                    if (s < n && t[s] == ',') {
                        push(ATTRIBUTE)
                        emit(C4Tok.ATTRIBUTE_EMPTY, p, s + 1)
                        return true
                    }
                    push(ATTRIBUTE)
                    p++
                    return true
                }
                if (t[p] == ')') {
                    pop()
                    pop()
                    p++
                    return true
                }
                return false
            }
            ATTRIBUTE -> {
                if (p >= n) return endOfInput()
                val c = t[p]
                if (c == ')') {
                    pop()
                    pop()
                    p++
                    return true
                }
                if (c == ',') {
                    if (p + 1 < n && t[p + 1] == ',') {
                        emit(C4Tok.ATTRIBUTE_EMPTY, p, p + 2)
                        return true
                    }
                    p++
                    return true
                }
                val s = spaces(p)
                if (s < n && t[s] == '"') {
                    if (s + 1 < n && t[s + 1] == '"') {
                        emit(C4Tok.ATTRIBUTE_EMPTY, p, s + 2)
                        return true
                    }
                    push(STRING)
                    p = s + 1
                    return true
                }
                if (s < n && t[s] == '$') {
                    push(STRING_KV)
                    p = s + 1
                    return true
                }
                // `[^,]+`.
                var e = p
                while (e < n && t[e] != ',') e++
                emit(C4Tok.STR, p, e)
                return true
            }
            STRING -> {
                if (p < n && t[p] == '"') {
                    pop()
                    p++
                    return true
                }
                var e = p
                while (e < n && t[e] != '"') e++
                emit(C4Tok.STR, p, e)
                return true
            }
            STRING_KV -> {
                // `[^=]*`, which may be empty.
                var e = p
                while (e < n && t[e] != '=') e++
                push(STRING_KV_KEY)
                emit(C4Tok.STR_KEY, p, e)
                return true
            }
            STRING_KV_KEY -> {
                if (p >= n) return endOfInput()
                if (t[p] != '=') return false
                val s = spaces(p + 1)
                if (s >= n || t[s] != '"') return false
                pop()
                push(STRING_KV_VALUE)
                p = s + 1
                return true
            }
            STRING_KV_VALUE -> {
                if (p >= n) return endOfInput()
                if (t[p] == '"') {
                    pop()
                    pop()
                    p++
                    return true
                }
                var e = p
                while (e < n && t[e] != '"') e++
                emit(C4Tok.STR_VALUE, p, e)
                return true
            }
            ACC_TITLE, ACC_DESCR -> {
                // `(?!\n|;|#)*[^\n]*`, which may be empty.
                val e = MermaidLexing.lineEnd(t, p)
                val type = if (state == ACC_TITLE) C4Tok.ACC_TITLE_VALUE else C4Tok.ACC_DESCR_VALUE
                pop()
                emit(type, p, e)
                return true
            }
            else -> {
                // acc_descr_multiline: `[\}]` pops, `[^\}]*` is the value (empty at the end).
                if (p < n && t[p] == '}') {
                    pop()
                    p++
                    return true
                }
                val e = MermaidLexing.blockValueEnd(t, p)
                emit(C4Tok.ACC_DESCR_MULTILINE_VALUE, p, e)
                return true
            }
        }
    }

    /** No rule reads the end in this state: Jison's own end, which [tokenize] emits next. */
    private fun endOfInput(): Boolean = true

    private fun initial(): Boolean {
        if (p >= n) {
            emit(C4Tok.EOF, n, n)
            return true
        }
        // `.*direction\s+(TB|BT|RL|LR)[^\n]*`.
        val d = direction.match(p)
        if (d >= 0) {
            emit(C4Tok.DIRECTION, p, d)
            return true
        }
        // `title\s[^#\n;]+` and `accDescription\s[^#\n;]+`.
        if (MermaidLexing.startsWith(t, "title", p)) {
            val e = valueAfter(p + 5)
            if (e >= 0) {
                emit(C4Tok.TITLE, p, e)
                return true
            }
        }
        if (MermaidLexing.startsWith(t, "accDescription", p)) {
            val e = valueAfter(p + 14)
            if (e >= 0) {
                emit(C4Tok.ACC_DESCRIPTION, p, e)
                return true
            }
        }
        val title = MermaidLexing.accTitleStart(t, p)
        if (title >= 0) {
            push(ACC_TITLE)
            emit(C4Tok.ACC_TITLE, p, title)
            return true
        }
        val descr = MermaidLexing.accDescrStart(t, p)
        if (descr >= 0) {
            push(ACC_DESCR)
            emit(C4Tok.ACC_DESCR, p, descr)
            return true
        }
        val block = MermaidLexing.accDescrBlockStart(t, p)
        if (block >= 0) {
            push(ACC_DESCR_MULTILINE)
            p = block
            return true
        }
        // `%%[^\n]*(\r?\n?)+`: the rest of the line and every line break after it.
        if (MermaidLexing.startsWith(t, "%%", p)) {
            var e = MermaidLexing.lineEnd(t, p + 2)
            while (e < n && (t[e] == '\n' || t[e] == '\r')) e++
            p = e
            return true
        }
        // `\s*(\r?\n)+` (through the last line break of the white space here), else `\s+`.
        if (CharClasses.isJsSpace(t[p])) {
            var e = p
            var lastBreak = -1
            while (e < n && CharClasses.isJsSpace(t[e])) {
                if (t[e] == '\n') lastBreak = e
                e++
            }
            if (lastBreak >= 0) {
                emit(C4Tok.NEWLINE, p, lastBreak + 1)
                return true
            }
            p = e
            return true
        }
        // The keywords, each ending at `\b`.
        val w = MermaidLexing.wordEnd(t, p)
        if (w > p) {
            for (k in C4Tok.HEADERS.indices) {
                if (w - p == C4Tok.HEADERS[k].length && MermaidLexing.startsWith(t, C4Tok.HEADERS[k], p)) {
                    emit(C4Tok.HEADER, p, w, k)
                    return true
                }
            }
            for (k in C4Tok.KEYWORDS.indices) {
                val word = C4Tok.KEYWORDS[k].word
                if (w - p == word.length && MermaidLexing.startsWith(t, word, p)) {
                    push(ELEMENT)
                    emit(C4Tok.KEYWORD, p, w, k)
                    return true
                }
            }
        }
        if (t[p] == '{') {
            emit(C4Tok.LBRACE, p, p + 1)
            return true
        }
        if (t[p] == '}') {
            emit(C4Tok.RBRACE, p, p + 1)
            return true
        }
        return false
    }

    /** After `title` or `accDescription` at [q]: one white space character and `[^#\n;]+`; the end, or -1. */
    private fun valueAfter(q: Int): Int {
        if (q >= n || !CharClasses.isJsSpace(t[q])) return -1
        var e = q + 1
        while (e < n && t[e] != '#' && t[e] != '\n' && t[e] != ';') e++
        return if (e > q + 1) e else -1
    }

    private companion object {
        const val INITIAL = 0
        const val ELEMENT = 1
        const val ATTRIBUTE = 2
        const val STRING = 3
        const val STRING_KV = 4
        const val STRING_KV_KEY = 5
        const val STRING_KV_VALUE = 6
        const val ACC_TITLE = 7
        const val ACC_DESCR = 8
        const val ACC_DESCR_MULTILINE = 9
    }
}
