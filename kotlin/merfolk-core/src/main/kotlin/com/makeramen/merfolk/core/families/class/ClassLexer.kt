package com.makeramen.merfolk.core

// The class diagram lexer: internal. Port changes line by line to ClassLexer.swift.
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

/** The class grammar's terminals. */
internal enum class ClassTok {
    CLASS_DIAGRAM, NEWLINE, EOF, END, STR, SQS, SQE, DOT, GENERICTYPE, BQUOTE_STR, ALPHA, NUM, UNICODE_TEXT, MINUS,
    LABEL, NAMESPACE, STRUCT_START, STRUCT_STOP, CLASS, STYLE_SEPARATOR, ANNOTATION_START, ANNOTATION_END, MEMBER,
    NOTE_FOR, NOTE, CLASSDEF, COMMA, DIRECTION_TB, DIRECTION_BT, DIRECTION_RL, DIRECTION_LR, AGGREGATION, EXTENSION,
    COMPOSITION, DEPENDENCY, LOLLIPOP, LINE, DOTTED_LINE, CALLBACK, LINK, LINK_TARGET, CLICK, CALLBACK_NAME,
    CALLBACK_ARGS, HREF, STYLE, CSSCLASS, COLON, SPACE, BRKT, PCT, ACC_TITLE, ACC_TITLE_VALUE, ACC_DESCR,
    ACC_DESCR_VALUE, ACC_DESCR_MULTILINE_VALUE, EDGE_STATE, PLUS, EQUALS, PUNCTUATION, OPEN_IN_STRUCT, EOF_IN_STRUCT,

    /** No rule matches here: jison's "Unrecognized text". */
    UNRECOGNIZED,
}

/**
 * One token: [type], [start] to [end] in the text, and [inside], the start condition it was read
 * in. [atEnd] is true for a token read once the input was used up (jison's `done`).
 */
internal class ClassToken(val type: ClassTok, val start: Int, val end: Int, val inside: Int, val atEnd: Boolean)

internal class ClassLexer(private val text: String) {
    /** The start condition stack, as jison's `conditionStack`; never empty (INITIAL stays at the bottom). */
    private var stack = IntArray(16)
    private var depth = 1
    var pos: Int = 0
        private set
    private var done = false
    private val directions = DirectionRules(text)

    /** The current start condition. */
    val state: Int
        get() = stack[depth - 1]

    /** Where the current string, generic, backquoted name or callback began, for messages. */
    var openedAt: Int = -1
        private set

    private fun begin(s: Int) {
        if (depth == stack.size) stack = stack.copyOf(depth * 2)
        stack[depth] = s
        depth++
    }

    /** jison's popState: never pops the bottom condition. */
    private fun pop() {
        if (depth > 1) depth--
    }

    /** The condition stack as it is now (INITIAL first), for [resetTo] to put back. */
    fun conditions(): IntArray = stack.copyOf(depth)

    /**
     * Lenient recovery: back to [conditions], the condition stack the statement's namespace (or the
     * top level) was read in, reading on at [at]. The stack is put back as it was, not cut to its
     * depth: a `}` in a skipped statement may have popped the namespace's own condition since, and
     * whatever was pushed after it must not stay (an unclosed string would then be read again from
     * the same place for ever).
     */
    fun resetTo(conditions: IntArray, at: Int) {
        if (conditions.isEmpty()) {
            stack[0] = INITIAL
            depth = 1
        } else {
            if (stack.size < conditions.size) stack = IntArray(conditions.size * 2)
            conditions.copyInto(stack)
            depth = conditions.size
        }
        pos = at
        done = false
    }

    /** The next token (jison's `lex`: rules that read without a token are skipped). */
    fun next(): ClassToken {
        while (true) {
            if (done) return ClassToken(ClassTok.END, pos, pos, state, true)
            if (pos >= text.length) done = true
            val t = step()
            if (t != null) return t
        }
    }

    /** One jison `next()`: the token of the first rule that matches, or null for a rule without one. */
    private fun step(): ClassToken? {
        val s = state
        val rules = RULES[s]
        val p = pos
        for (rule in rules) {
            val e = match(rule, p)
            if (e < 0) continue
            pos = e
            val inside = s
            val atEnd = done
            val type = action(rule, p) ?: return null
            return ClassToken(type, p, e, inside, atEnd)
        }
        if (p >= text.length) return ClassToken(ClassTok.END, p, p, s, true)
        // jison's "Unrecognized text": the parse stops here.
        done = true
        return ClassToken(ClassTok.UNRECOGNIZED, p, p + 1, s, false)
    }

    /** The end of rule [rule]'s match at [p], or -1. */
    private fun match(rule: Int, p: Int): Int {
        val n = text.length
        fun at(c: Char): Boolean = p < n && text[p] == c
        fun word(w: String): Int = if (MermaidLexing.keyword(text, w, p)) p + w.length else -1
        fun lit(w: String): Int = if (MermaidLexing.startsWith(text, w, p)) p + w.length else -1
        fun ws(): Int = MermaidLexing.skipSpaces(text, p)
        return when (rule) {
            0, 1, 2, 3 -> {
                val e = directions.match(p)
                if (e >= 0 && directions.rule == rule) e else -1
            }
            4, 5 -> {
                if (!MermaidLexing.startsWith(text, "%%", p)) return -1
                var i = MermaidLexing.lineEnd(text, p + 2)
                if (rule == 4) {
                    while (i < n && (text[i] == '\r' || text[i] == '\n')) i++
                }
                i
            }
            6 -> MermaidLexing.accTitleStart(text, p)
            8 -> MermaidLexing.accDescrStart(text, p)
            10 -> MermaidLexing.accDescrBlockStart(text, p)
            7, 9 -> MermaidLexing.lineEnd(text, p)
            11 -> if (at('}')) p + 1 else -1
            12 -> MermaidLexing.blockValueEnd(text, p)
            13, 30, 36, 40 -> newline(p)
            14, 31, 37, 41 -> {
                val e = ws()
                if (e > p) e else -1
            }
            15 -> word("classDiagram-v2")
            16 -> word("classDiagram")
            17, 38, 46 -> lit("[*]")
            18 -> {
                if (!MermaidLexing.startsWith(text, "call", p)) return -1
                val e = MermaidLexing.skipSpaces(text, p + 4)
                if (e > p + 4) e else -1
            }
            19 -> {
                if (!at('(')) return -1
                val e = MermaidLexing.skipSpaces(text, p + 1)
                if (e < n && text[e] == ')') e + 1 else -1
            }
            20 -> if (at('(')) p + 1 else -1
            21 -> until(p, '(')
            22 -> if (at(')')) p + 1 else -1
            23 -> until(p, ')')
            24, 26 -> if (at('"')) p + 1 else -1
            25 -> until(p, '"')
            27 -> word("style")
            28 -> word("classDef")
            29 -> word("namespace")
            32, 43, 47 -> if (at('{')) p + 1 else -1
            33, 34, 42, 44 -> if (at('}')) p + 1 else -1
            35, 45, 98 -> if (p >= n) p else -1
            39 -> word("class")
            48 -> if (at('\n')) p + 1 else -1
            49 -> {
                var i = p
                while (i < n && text[i] != '{' && text[i] != '}' && text[i] != '\n') i++
                i
            }
            50 -> word("cssClass")
            51 -> word("callback")
            52 -> word("link")
            53 -> word("click")
            54 -> word("note for")
            55 -> word("note")
            56 -> lit("<<")
            57 -> lit(">>")
            58 -> word("href")
            59, 61 -> if (at('~')) p + 1 else -1
            60 -> until(p, '~')
            62, 64 -> if (at('`')) p + 1 else -1
            63 -> {
                val e = until(p, '`')
                if (e > p) e else -1
            }
            65 -> word("_self")
            66 -> word("_blank")
            67 -> word("_parent")
            68 -> word("_top")
            69 -> afterSpaces(p, "<|")
            70 -> afterSpaces(p, "|>")
            71 -> afterSpaces(p, ">")
            72 -> afterSpaces(p, "<")
            73 -> afterSpaces(p, "*")
            74 -> {
                val q = ws()
                if (q < n && text[q] == 'o' && (q + 1 >= n || !CharClasses.isWord(text[q + 1]))) q + 1 else -1
            }
            75 -> afterSpaces(p, "()")
            76 -> lit("--")
            77 -> lit("..")
            78 -> {
                if (!at(':')) return -1
                var i = p + 1
                while (i < n && text[i] != ':' && text[i] != '\n' && text[i] != ';') i++
                if (i > p + 1) i else -1
            }
            79 -> lit(":::")
            80 -> if (at('-')) p + 1 else -1
            81 -> if (at('.')) p + 1 else -1
            82 -> if (at('+')) p + 1 else -1
            83 -> if (at(':')) p + 1 else -1
            84 -> if (at(',')) p + 1 else -1
            85, 86 -> if (at('#')) p + 1 else -1
            87 -> if (at('%')) p + 1 else -1
            88, 89 -> if (at('=')) p + 1 else -1
            90 -> {
                val e = MermaidLexing.wordEnd(text, p)
                if (e > p) e else -1
            }
            91 -> if (at('[')) p + 1 else -1
            92 -> if (at(']')) p + 1 else -1
            93 -> if (p < n && PUNCTUATION.indexOf(text[p]) >= 0) p + 1 else -1
            94 -> {
                var i = p
                while (i < n && CharClasses.isDigit(text[i])) i++
                if (i > p) i else -1
            }
            95 -> if (p < n && CharClasses.isUnicodeText(text[p])) p + 1 else -1
            96, 97 -> if (p < n && CharClasses.isJsSpace(text[p])) p + 1 else -1
            else -> -1
        }
    }

    /** `\s*(\r?\n)+`: through the last `\n` of the white space at [p], or -1 when it has none. */
    private fun newline(p: Int): Int {
        val e = MermaidLexing.skipSpaces(text, p)
        var i = e - 1
        while (i >= p && text[i] != '\n') i--
        return if (i >= p) i + 1 else -1
    }

    /** `[^c]*` from [p]. */
    private fun until(p: Int, c: Char): Int {
        var i = p
        while (i < text.length && text[i] != c) i++
        return i
    }

    /** `\s*` then [w] at [p]. */
    private fun afterSpaces(p: Int, w: String): Int {
        val q = MermaidLexing.skipSpaces(text, p)
        return if (MermaidLexing.startsWith(text, w, q)) q + w.length else -1
    }

    /** Rule [rule]'s action, matched from [p]: its token, or null for none. */
    private fun action(rule: Int, p: Int): ClassTok? = when (rule) {
        0 -> ClassTok.DIRECTION_TB
        1 -> ClassTok.DIRECTION_BT
        2 -> ClassTok.DIRECTION_RL
        3 -> ClassTok.DIRECTION_LR
        4, 5, 14, 31, 37, 41, 48 -> null
        6 -> {
            begin(ACC_TITLE)
            ClassTok.ACC_TITLE
        }
        7 -> {
            pop()
            ClassTok.ACC_TITLE_VALUE
        }
        8 -> {
            begin(ACC_DESCR)
            ClassTok.ACC_DESCR
        }
        9 -> {
            pop()
            ClassTok.ACC_DESCR_VALUE
        }
        10 -> {
            begin(ACC_DESCR_MULTILINE)
            openedAt = p
            null
        }
        11 -> {
            pop()
            null
        }
        12 -> ClassTok.ACC_DESCR_MULTILINE_VALUE
        13, 36 -> ClassTok.NEWLINE
        15, 16 -> ClassTok.CLASS_DIAGRAM
        17, 38, 46 -> ClassTok.EDGE_STATE
        18 -> {
            begin(CALLBACK_NAME)
            openedAt = p
            null
        }
        19 -> {
            pop()
            null
        }
        20 -> {
            pop()
            begin(CALLBACK_ARGS)
            null
        }
        21 -> ClassTok.CALLBACK_NAME
        22 -> {
            pop()
            null
        }
        23 -> ClassTok.CALLBACK_ARGS
        24 -> {
            pop()
            null
        }
        25 -> ClassTok.STR
        26 -> {
            begin(STRING)
            openedAt = p
            null
        }
        27 -> ClassTok.STYLE
        28 -> ClassTok.CLASSDEF
        29 -> {
            begin(NAMESPACE)
            ClassTok.NAMESPACE
        }
        30, 40 -> {
            pop()
            ClassTok.NEWLINE
        }
        32 -> {
            begin(NAMESPACE_BODY)
            ClassTok.STRUCT_START
        }
        33 -> {
            // `this.less(0)`: the `}` is read again in the condition below.
            pop()
            pos = p
            null
        }
        34, 44 -> {
            pop()
            ClassTok.STRUCT_STOP
        }
        35, 45 -> ClassTok.EOF_IN_STRUCT
        39 -> {
            begin(CLASS)
            ClassTok.CLASS
        }
        42 -> {
            pop()
            pop()
            ClassTok.STRUCT_STOP
        }
        43 -> {
            begin(CLASS_BODY)
            ClassTok.STRUCT_START
        }
        47 -> ClassTok.OPEN_IN_STRUCT
        49 -> ClassTok.MEMBER
        50 -> ClassTok.CSSCLASS
        51 -> ClassTok.CALLBACK
        52 -> ClassTok.LINK
        53 -> ClassTok.CLICK
        54 -> ClassTok.NOTE_FOR
        55 -> ClassTok.NOTE
        56 -> ClassTok.ANNOTATION_START
        57 -> ClassTok.ANNOTATION_END
        58 -> ClassTok.HREF
        59, 62 -> {
            pop()
            null
        }
        60 -> ClassTok.GENERICTYPE
        61 -> {
            begin(GENERIC)
            openedAt = p
            null
        }
        63 -> ClassTok.BQUOTE_STR
        64 -> {
            begin(BQSTRING)
            openedAt = p
            null
        }
        65, 66, 67, 68 -> ClassTok.LINK_TARGET
        69, 70 -> ClassTok.EXTENSION
        71, 72 -> ClassTok.DEPENDENCY
        73 -> ClassTok.COMPOSITION
        74 -> ClassTok.AGGREGATION
        75 -> ClassTok.LOLLIPOP
        76 -> ClassTok.LINE
        77 -> ClassTok.DOTTED_LINE
        78 -> ClassTok.LABEL
        79 -> ClassTok.STYLE_SEPARATOR
        80 -> ClassTok.MINUS
        81 -> ClassTok.DOT
        82 -> ClassTok.PLUS
        83 -> ClassTok.COLON
        84 -> ClassTok.COMMA
        85, 86 -> ClassTok.BRKT
        87 -> ClassTok.PCT
        88, 89 -> ClassTok.EQUALS
        90 -> ClassTok.ALPHA
        91 -> ClassTok.SQS
        92 -> ClassTok.SQE
        93 -> ClassTok.PUNCTUATION
        94 -> ClassTok.NUM
        95 -> ClassTok.UNICODE_TEXT
        96, 97 -> ClassTok.SPACE
        98 -> ClassTok.EOF
        else -> null
    }

    companion object {
        // Start conditions.
        const val INITIAL = 0
        const val STRING = 1
        const val BQSTRING = 2
        const val GENERIC = 3
        const val CALLBACK_NAME = 4
        const val CALLBACK_ARGS = 5
        const val ACC_TITLE = 6
        const val ACC_DESCR = 7
        const val ACC_DESCR_MULTILINE = 8
        const val CLASS = 9
        const val CLASS_BODY = 10
        const val NAMESPACE = 11
        const val NAMESPACE_BODY = 12

        private const val PUNCTUATION = "!\"#$%&'*+,-./`?\\"

        /** The rules every condition but INITIAL shares, after its own: `<*>` rules 50-58, 61, 64-82, 87-96, 98. */
        private fun shared(vararg head: Int, generic: Boolean = false, bq: Boolean = false): IntArray {
            val out = ArrayList<Int>()
            for (r in head) out.add(r)
            for (r in 50..58) out.add(r)
            if (generic) {
                out.add(59)
                out.add(60)
            }
            out.add(61)
            if (bq) {
                out.add(62)
                out.add(63)
            }
            for (r in 64..82) out.add(r)
            for (r in 87..96) out.add(r)
            out.add(98)
            return out.toIntArray()
        }

        /** Each condition's rules, in the order jison tries them (its compiled `conditions` table). */
        private val RULES: Array<IntArray> = arrayOf(
            // INITIAL
            run {
                val out = ArrayList<Int>()
                for (r in 0..6) out.add(r)
                out.add(8)
                out.add(10)
                for (r in 13..18) out.add(r)
                for (r in 26..29) out.add(r)
                out.add(39)
                for (r in 50..58) out.add(r)
                out.add(61)
                for (r in 64..98) out.add(r)
                out.toIntArray()
            },
            shared(24, 25, 26), // string
            shared(26, bq = true), // bqstring
            shared(26, generic = true), // generic
            shared(19, 20, 21, 26), // callback_name
            shared(22, 23, 26), // callback_args
            shared(7, 26), // acc_title
            shared(9, 26), // acc_descr
            shared(11, 12, 26), // acc_descr_multiline
            shared(26, 40, 41, 42, 43), // class
            shared(26, 44, 45, 46, 47, 48, 49), // class-body
            shared(26, 29, 30, 31, 32, 33), // namespace
            shared(26, 29, 34, 35, 36, 37, 38, 39), // namespace-body
        )
    }
}
