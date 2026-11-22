package com.makeramen.merfolk.core

// The sequence diagram lexer: Mermaid 12.2.0's sequenceDiagram.jison lexer, rule for rule, as jison
// compiles it (case-insensitive, `\b` after a keyword that ends in a word character, the first rule
// that matches wins, start conditions as a stack). Internal. Port changes line by line to
// SequenceLexer.swift.
//
// Mermaid's grammar is (c) 2014-2015 Knut Sveidqvist, MIT licence, based on js-sequence-diagrams'
// grammar (c) 2012-2013 Andrew Brampton, Simplified BSD licence; see THIRD_PARTY_NOTICES.md.
//
// Mermaid lexes the text after encodeEntities, which turns each `#name;` into a placeholder with no
// `#` or `;` in it. The lexer works on [SequenceLexer.view], the text with each such `#` and `;` replaced
// by a letter-free placeholder character, so it has the same length and offsets; token text is taken
// from the text itself, which is the source form Mermaid's database gives back.

internal enum class SeqTok {
    NEWLINE, NUM, CONFIG_START, CONFIG_CONTENT, CONFIG_END, ACTOR, INVALID,
    BOX, PARTICIPANT, PARTICIPANT_ACTOR, CREATE, DESTROY, AS,
    LOOP, RECT, OPT, ALT, ELSE, PAR, PAR_OVER, AND, CRITICAL, OPTION, BREAK, REST_OF_LINE, END,
    LEFT_OF, RIGHT_OF, LINKS, LINK, PROPERTIES, DETAILS, OVER, NOTE, ACTIVATE, DEACTIVATE,
    TITLE, LEGACY_TITLE, ACC_TITLE, ACC_TITLE_VALUE, ACC_DESCR, ACC_DESCR_VALUE, ACC_DESCR_MULTILINE_VALUE,
    SD, AUTONUMBER, OFF, COMMA, ARROW, TXT, PLUS, MINUS, CENTRAL, EOF,

    /** No rule matches (jison's lexical error). */
    LEX_ERROR,
}

/** One token: [start] to [end] in the text; [arrow] for an [SeqTok.ARROW]. */
internal class SeqToken(val kind: SeqTok, val start: Int, val end: Int, val arrow: SequenceEventKind? = null)

internal class SequenceLexer(private val text: String) {
    private val n = text.length

    /** The text as Mermaid's lexer sees it after encodeEntities (same length; see the file comment). */
    private val view: CharArray = encodedView(text)

    private val stack = ArrayList<Int>()

    /** Where the next token starts. */
    var pos = 0
        private set

    private var done = false

    init {
        stack.add(INITIAL)
    }

    /** Restarts at [at] in the initial state (lenient mode's recovery after a bad statement). */
    fun resetAt(at: Int) {
        pos = minOf(at, n)
        stack.clear()
        stack.add(INITIAL)
        done = false
    }

    private fun top(): Int = stack[stack.size - 1]

    private fun begin(state: Int) {
        stack.add(state)
    }

    // jison's popState: the initial state is never popped.
    private fun pop() {
        if (stack.size > 1) stack.removeAt(stack.size - 1)
    }

    private fun at(i: Int): Char = if (i >= 0 && i < n) view[i] else '\u0000'

    /** The next token. Skipped text (white space, comments) is consumed on the way. */
    fun next(): SeqToken {
        while (true) {
            if (done) return SeqToken(SeqTok.EOF, n, n)
            if (pos >= n) done = true
            val t = when (top()) {
                INITIAL -> initial()
                ID -> id()
                ALIAS -> alias()
                LINE -> line()
                CONFIG -> config()
                ACC_TITLE_STATE -> restOfLineValue(SeqTok.ACC_TITLE_VALUE)
                ACC_DESCR_STATE -> restOfLineValue(SeqTok.ACC_DESCR_VALUE)
                else -> descrBlock()
            }
            if (t != null) return t
        }
    }

    private fun tok(kind: SeqTok, start: Int, end: Int, arrow: SequenceEventKind? = null): SeqToken {
        pos = end
        return SeqToken(kind, start, end, arrow)
    }

    private fun noMatch(): SeqToken? {
        if (pos >= n) return SeqToken(SeqTok.EOF, n, n)
        return SeqToken(SeqTok.LEX_ERROR, pos, pos + 1)
    }

    // ---- INITIAL ----

    private fun initial(): SeqToken? {
        val p = pos
        val c = at(p)
        // 0: [\n]+
        if (p < n && c == '\n') {
            var e = p
            while (e < n && view[e] == '\n') e++
            return tok(SeqTok.NEWLINE, p, e)
        }
        // 1: \s+
        if (p < n && CharClasses.isJsSpace(c)) {
            pos = skipSpacesFrom(p)
            return null
        }
        // 3: #[^\n]*
        if (p < n && c == '#') {
            pos = lineEndFrom(p)
            return null
        }
        // 4: %(?!\{)[^\n]*
        if (p < n && c == '%' && at(p + 1) != '{') {
            pos = lineEndFrom(p)
            return null
        }
        // 5: [^\}]%%[^\n]*
        if (p < n && c != '}' && p + 2 < n && view[p + 1] == '%' && view[p + 2] == '%') {
            pos = lineEndFrom(p + 1)
            return null
        }
        // 6: NUM
        val num = numEnd(p)
        if (num >= 0) return tok(SeqTok.NUM, p, num)
        // 16-20
        if (keyword("box", p)) return beginTok(SeqTok.BOX, p, 3, LINE)
        if (keyword("participant", p)) return beginTok(SeqTok.PARTICIPANT, p, 11, ID)
        if (keyword("actor", p)) return beginTok(SeqTok.PARTICIPANT_ACTOR, p, 5, ID)
        if (keyword("create", p)) return tok(SeqTok.CREATE, p, p + 6)
        if (keyword("destroy", p)) return beginTok(SeqTok.DESTROY, p, 7, ID)
        // 23-33
        if (keyword("loop", p)) return beginTok(SeqTok.LOOP, p, 4, LINE)
        if (keyword("rect", p)) return beginTok(SeqTok.RECT, p, 4, LINE)
        if (keyword("opt", p)) return beginTok(SeqTok.OPT, p, 3, LINE)
        if (keyword("alt", p)) return beginTok(SeqTok.ALT, p, 3, LINE)
        if (keyword("else", p)) return beginTok(SeqTok.ELSE, p, 4, LINE)
        if (keyword("par", p)) return beginTok(SeqTok.PAR, p, 3, LINE)
        if (keyword("par_over", p)) return beginTok(SeqTok.PAR_OVER, p, 8, LINE)
        if (keyword("and", p)) return beginTok(SeqTok.AND, p, 3, LINE)
        if (keyword("critical", p)) return beginTok(SeqTok.CRITICAL, p, 8, LINE)
        if (keyword("option", p)) return beginTok(SeqTok.OPTION, p, 6, LINE)
        if (keyword("break", p)) return beginTok(SeqTok.BREAK, p, 5, LINE)
        // 35-37
        if (keyword("end", p)) return tok(SeqTok.END, p, p + 3)
        if (keyword("left of", p)) return tok(SeqTok.LEFT_OF, p, p + 7)
        if (keyword("right of", p)) return tok(SeqTok.RIGHT_OF, p, p + 8)
        // 38-41: the word, then [ \t]+ and a character an actor can start with.
        if (menuKeyword("links", p)) return tok(SeqTok.LINKS, p, p + 5)
        if (menuKeyword("link", p)) return tok(SeqTok.LINK, p, p + 4)
        if (menuKeyword("properties", p)) return tok(SeqTok.PROPERTIES, p, p + 10)
        if (menuKeyword("details", p)) return tok(SeqTok.DETAILS, p, p + 7)
        // 42-45
        if (keyword("over", p)) return tok(SeqTok.OVER, p, p + 4)
        if (keyword("note", p)) return tok(SeqTok.NOTE, p, p + 4)
        if (keyword("activate", p)) return beginTok(SeqTok.ACTIVATE, p, 8, ID)
        if (keyword("deactivate", p)) return beginTok(SeqTok.DEACTIVATE, p, 10, ID)
        // 46: title\s[^#\n;]+   47: title:\s[^#\n;]+
        val title = titleEnd(p, false)
        if (title >= 0) return tok(SeqTok.TITLE, p, title)
        val legacy = titleEnd(p, true)
        if (legacy >= 0) return tok(SeqTok.LEGACY_TITLE, p, legacy)
        // 48: accTitle\s*:\s*
        val accTitle = accStart("accTitle", ':', p)
        if (accTitle >= 0) {
            begin(ACC_TITLE_STATE)
            return tok(SeqTok.ACC_TITLE, p, accTitle)
        }
        // 50: accDescr\s*:\s*
        val accDescr = accStart("accDescr", ':', p)
        if (accDescr >= 0) {
            begin(ACC_DESCR_STATE)
            return tok(SeqTok.ACC_DESCR, p, accDescr)
        }
        // 52: accDescr\s*\{\s* (no token)
        val block = accStart("accDescr", '{', p)
        if (block >= 0) {
            begin(ACC_DESCR_BLOCK)
            pos = block
            return null
        }
        // 55-59
        if (keyword("sequenceDiagram", p)) return tok(SeqTok.SD, p, p + 15)
        if (keyword("autonumber", p)) return tok(SeqTok.AUTONUMBER, p, p + 10)
        if (keyword("off", p)) return tok(SeqTok.OFF, p, p + 3)
        if (p < n && c == ',') return tok(SeqTok.COMMA, p, p + 1)
        if (p < n && c == ';') return tok(SeqTok.NEWLINE, p, p + 1)
        // 60: ACTOR
        val actor = actorEnd(p)
        if (actor >= 0) return tok(SeqTok.ACTOR, p, actor)
        // 61-86: the arrows, in the grammar's order.
        for (i in ARROWS.indices) {
            if (literal(ARROWS[i], p)) return tok(SeqTok.ARROW, p, p + ARROWS[i].length, ARROW_KINDS[i])
        }
        // 87: ":"(?:(?:no)?wrap:)?[^#\n;]*, which compiles to ':' and then [^#\n;]*
        if (p < n && c == ':') {
            var e = p + 1
            while (e < n && view[e] != '#' && view[e] != '\n' && view[e] != ';') e++
            return tok(SeqTok.TXT, p, e)
        }
        // 89-91
        if (p < n && c == '+') return tok(SeqTok.PLUS, p, p + 1)
        if (p < n && c == '-') return tok(SeqTok.MINUS, p, p + 1)
        if (p < n && c == '(' && at(p + 1) == ')') return tok(SeqTok.CENTRAL, p, p + 2)
        // 92: <<EOF>>
        if (p >= n) return tok(SeqTok.NEWLINE, p, p)
        // 93: . (a line terminator is white space, taken by rule 1)
        return tok(SeqTok.INVALID, p, p + 1)
    }

    private fun beginTok(kind: SeqTok, p: Int, len: Int, state: Int): SeqToken {
        begin(state)
        return tok(kind, p, p + len)
    }

    private fun skipSpacesFrom(p: Int): Int {
        var i = p
        while (i < n && CharClasses.isJsSpace(view[i])) i++
        return i
    }

    private fun skipLineSpacesFrom(p: Int): Int {
        var i = p
        while (i < n && view[i] != '\n' && CharClasses.isJsSpace(view[i])) i++
        return i
    }

    private fun lineEndFrom(p: Int): Int {
        var i = p
        while (i < n && view[i] != '\n') i++
        return i
    }

    /** [word] at [p], ASCII letters in any case (JavaScript's `/i` without `u`). */
    private fun literal(word: String, p: Int): Boolean {
        if (p < 0 || p + word.length > n) return false
        for (i in word.indices) {
            if (lower(view[p + i]) != lower(word[i])) return false
        }
        return true
    }

    private fun lower(c: Char): Char = if (c in 'A'..'Z') c + 32 else c

    /** [word] at [p] (any case) and then `\b`. */
    private fun keyword(word: String, p: Int): Boolean {
        if (!literal(word, p)) return false
        val e = p + word.length
        return e >= n || !CharClasses.isWord(view[e])
    }

    // `links`, `link`, `properties`, `details`: (?=[ \t]+[^\/\\\+\(\)<>:\n,;\s\-])
    private fun menuKeyword(word: String, p: Int): Boolean {
        if (!literal(word, p)) return false
        var e = p + word.length
        val blanks = e
        while (e < n && (view[e] == ' ' || view[e] == '\t')) e++
        if (e == blanks || e >= n) return false
        val c = view[e]
        if (CharClasses.isJsSpace(c)) return false
        return when (c) {
            '/', '\\', '+', '(', ')', '<', '>', ':', '\n', ',', ';', '-' -> false
            else -> true
        }
    }

    // NUM: ([0-9]+(\.[0-9]{1,2})?|\.[0-9]{1,2})(?=[ \n]+)
    private fun numEnd(p: Int): Int {
        if (p >= n) return -1
        if (isDigit(at(p))) {
            var q = p
            while (q < n && isDigit(view[q])) q++
            if (at(q) == '.' && isDigit(at(q + 1))) {
                if (isDigit(at(q + 2)) && spaceOrNewline(q + 3)) return q + 3
                if (spaceOrNewline(q + 2)) return q + 2
            }
            return if (spaceOrNewline(q)) q else -1
        }
        if (at(p) == '.' && isDigit(at(p + 1))) {
            if (isDigit(at(p + 2)) && spaceOrNewline(p + 3)) return p + 3
            if (spaceOrNewline(p + 2)) return p + 2
        }
        return -1
    }

    private fun isDigit(c: Char): Boolean = c in '0'..'9'

    private fun spaceOrNewline(i: Int): Boolean = i < n && (view[i] == ' ' || view[i] == '\n')

    // title\s[^#\n;]+ (legacy: title:\s[^#\n;]+)
    private fun titleEnd(p: Int, legacy: Boolean): Int {
        val word = if (legacy) "title:" else "title"
        if (!literal(word, p)) return -1
        val s = p + word.length
        if (s >= n || !CharClasses.isJsSpace(view[s])) return -1
        var e = s + 1
        while (e < n && view[e] != '#' && view[e] != '\n' && view[e] != ';') e++
        return if (e > s + 1) e else -1
    }

    // word\s*<punct>\s*
    private fun accStart(word: String, punct: Char, p: Int): Int {
        if (!literal(word, p)) return -1
        val q = skipSpacesFrom(p + word.length)
        if (q >= n || view[q] != punct) return -1
        return skipSpacesFrom(q + 1)
    }

    // ---- ACTOR (rule 60) ----
    //
    // [^\/\\\+\()\+<\->\->:\n,;]+((?!(-x|--x|-\)|--\)|-\|\\|-\\|-\/|-\/\/|-\|\/|\/\|-|\\\|-|\/\/-|\\\\-|\/\|-|--\|\\|--|\(\)))[\-]*[^\+<\->\->:\n,;]+)*
    //
    // Nothing follows the repetition, so the first match JavaScript finds takes every quantifier as
    // far as it goes: the first run, then each round while the look-ahead allows it and a character
    // other than the second class follows the dashes.
    private fun actorEnd(p: Int): Int {
        var i = p
        while (i < n && !firstExcluded(view[i])) i++
        if (i == p) return -1
        while (true) {
            if (arrowAhead(i)) break
            var j = i
            while (j < n && view[j] == '-') j++
            if (j >= n || restExcluded(view[j])) break
            var k = j
            while (k < n && !restExcluded(view[k])) k++
            i = k
        }
        return i
    }

    private fun firstExcluded(c: Char): Boolean = when (c) {
        '/', '\\', '+', '(', ')', '<', '-', '>', ':', '\n', ',', ';' -> true
        else -> false
    }

    private fun restExcluded(c: Char): Boolean = when (c) {
        '+', '<', '-', '>', ':', '\n', ',', ';' -> true
        else -> false
    }

    // The look-ahead's alternatives, any case: -x, --x, -), --), -|\, -\, -/, -//, -|/, /|-, \|-, //-, \\-, --|\, --, ().
    private fun arrowAhead(i: Int): Boolean {
        val c = at(i)
        val d = at(i + 1)
        val e = at(i + 2)
        if (c == '-') {
            if (d == 'x' || d == 'X' || d == ')' || d == '\\' || d == '/' || d == '-') return true
            if (d == '|' && (e == '\\' || e == '/')) return true
            return false
        }
        if (c == '/' && d == '|' && e == '-') return true
        if (c == '\\' && d == '|' && e == '-') return true
        if (c == '/' && d == '/' && e == '-') return true
        if (c == '\\' && d == '\\' && e == '-') return true
        if (c == '(' && d == ')') return true
        return false
    }

    // ---- ID: participant, actor, destroy, activate, deactivate ----

    private fun id(): SeqToken? {
        val p = pos
        val c = at(p)
        // 2: ((?!\n)\s)+
        if (p < n && c != '\n' && CharClasses.isJsSpace(c)) {
            pos = skipLineSpacesFrom(p)
            return null
        }
        // 3: #[^\n]*
        if (p < n && c == '#') {
            pos = lineEndFrom(p)
            return null
        }
        // 7: \@\{
        if (p < n && c == '@' && at(p + 1) == '{') {
            begin(CONFIG)
            return tok(SeqTok.CONFIG_START, p, p + 2)
        }
        // 11: [^<>:\n,;@\s]+(?=\s*\@\{)   12: [^<>:\n,;@\s]+(?=\s+as\s)
        var r = p
        while (r < n && !idExcluded(view[r]) && !CharClasses.isJsSpace(view[r])) r++
        if (r > p) {
            val s = skipSpacesFrom(r)
            if (at(s) == '@' && at(s + 1) == '{') return tok(SeqTok.ACTOR, p, r)
            if (s > r && literal("as", s) && s + 2 < n && CharClasses.isJsSpace(view[s + 2])) {
                begin(ALIAS)
                return tok(SeqTok.ACTOR, p, r)
            }
        }
        // 13: [^<>:\n,;@]+(?=\s*[\n;#]|$): the longest run that the look-ahead allows.
        var e = p
        while (e < n && !idExcluded(view[e])) e++
        if (e > p) {
            // Walk back from the end; [next] is the first non-space at or after q, [newline] whether a
            // line feed lies between.
            var q = e
            var next = skipSpacesFrom(e)
            var newline = hasNewline(e, next)
            while (q > p) {
                val ok = q >= n || newline || (next < n && (view[next] == ';' || view[next] == '#'))
                if (ok) {
                    pop()
                    return tok(SeqTok.ACTOR, p, q)
                }
                q--
                if (CharClasses.isJsSpace(view[q])) {
                    if (view[q] == '\n') newline = true
                } else {
                    next = q
                    newline = false
                }
            }
        }
        // 14: [^<>:\n,;@]*\<[^\n]*
        if (at(e) == '<') {
            pop()
            return tok(SeqTok.INVALID, p, lineEndFrom(e))
        }
        // 15: [^\n]+
        if (p < n && c != '\n') {
            pop()
            return tok(SeqTok.INVALID, p, lineEndFrom(p))
        }
        return noMatch()
    }

    private fun hasNewline(from: Int, to: Int): Boolean {
        for (i in from until to) {
            if (view[i] == '\n') return true
        }
        return false
    }

    private fun idExcluded(c: Char): Boolean = when (c) {
        '<', '>', ':', '\n', ',', ';', '@' -> true
        else -> false
    }

    // ---- ALIAS: after an id followed by ` as ` ----

    private fun alias(): SeqToken? {
        val p = pos
        val c = at(p)
        if (p < n && c != '\n' && CharClasses.isJsSpace(c)) {
            pos = skipLineSpacesFrom(p)
            return null
        }
        if (p < n && c == '#') {
            pos = lineEndFrom(p)
            return null
        }
        // 21: as\b
        if (keyword("as", p)) {
            pop()
            pop()
            begin(LINE)
            return tok(SeqTok.AS, p, p + 2)
        }
        // 22: (?:) — an empty NEWLINE
        pop()
        pop()
        return tok(SeqTok.NEWLINE, p, p)
    }

    // ---- LINE: the rest of a line after `as`, a block keyword or `box` ----

    private fun line(): SeqToken? {
        val p = pos
        val c = at(p)
        if (p < n && c != '\n' && CharClasses.isJsSpace(c)) {
            pos = skipLineSpacesFrom(p)
            return null
        }
        if (p < n && c == '#') {
            pos = lineEndFrom(p)
            return null
        }
        // 34: (?:[:]?(?:no)?wrap:)?[^#\n;]*, which compiles to [^#\n;]* in effect
        var e = p
        while (e < n && view[e] != '#' && view[e] != '\n' && view[e] != ';') e++
        pop()
        return tok(SeqTok.REST_OF_LINE, p, e)
    }

    // ---- CONFIG: participant metadata `@{ … }` ----

    private fun config(): SeqToken? {
        val p = pos
        if (p >= n) return noMatch()
        if (view[p] != '}') {
            var e = p
            while (e < n && view[e] != '}') e++
            return tok(SeqTok.CONFIG_CONTENT, p, e)
        }
        // 9: \}(?=\s+as\s)
        val s = skipSpacesFrom(p + 1)
        if (s > p + 1 && literal("as", s) && s + 2 < n && CharClasses.isJsSpace(view[s + 2])) {
            pop()
            begin(ALIAS)
            return tok(SeqTok.CONFIG_END, p, p + 1)
        }
        // 10
        pop()
        pop()
        return tok(SeqTok.CONFIG_END, p, p + 1)
    }

    // ---- acc_title, acc_descr: (?!\n||)*[^\n]*, which is [^\n]* ----

    private fun restOfLineValue(kind: SeqTok): SeqToken {
        val p = pos
        pop()
        return tok(kind, p, lineEndFrom(p))
    }

    // ---- acc_descr_multiline ----

    private fun descrBlock(): SeqToken? {
        val p = pos
        // 53: [\}] (no token)
        if (p < n && view[p] == '}') {
            pop()
            pos = p + 1
            return null
        }
        // 54: [^\}]* (it matches empty at the end of the input, as in Mermaid)
        var e = p
        while (e < n && view[e] != '}') e++
        return tok(SeqTok.ACC_DESCR_MULTILINE_VALUE, p, e)
    }

    companion object {
        const val INITIAL = 0
        const val ID = 1
        const val ALIAS = 2
        const val LINE = 3
        const val CONFIG = 4
        const val ACC_TITLE_STATE = 5
        const val ACC_DESCR_STATE = 6
        const val ACC_DESCR_BLOCK = 7

        private val ARROWS = arrayOf(
            "->>", "<<->>", "-->>", "<<-->>", "->", "-->", "-x", "--x", "-)", "--)",
            "--|\\", "--|/", "--\\\\", "--//", "/|--", "\\|--", "//--", "\\\\--",
            "-|\\", "-|/", "-\\\\", "-//", "/|-", "\\|-", "//-", "\\\\-",
        )

        private val ARROW_KINDS = arrayOf(
            SequenceEventKind.SOLID, SequenceEventKind.BIDIRECTIONAL_SOLID, SequenceEventKind.DOTTED,
            SequenceEventKind.BIDIRECTIONAL_DOTTED, SequenceEventKind.SOLID_OPEN, SequenceEventKind.DOTTED_OPEN,
            SequenceEventKind.SOLID_CROSS, SequenceEventKind.DOTTED_CROSS, SequenceEventKind.SOLID_POINT,
            SequenceEventKind.DOTTED_POINT,
            SequenceEventKind.SOLID_TOP_DOTTED, SequenceEventKind.SOLID_BOTTOM_DOTTED, SequenceEventKind.STICK_TOP_DOTTED,
            SequenceEventKind.STICK_BOTTOM_DOTTED,
            SequenceEventKind.SOLID_ARROW_TOP_REVERSE_DOTTED, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE_DOTTED,
            SequenceEventKind.STICK_ARROW_TOP_REVERSE_DOTTED, SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE_DOTTED,
            SequenceEventKind.SOLID_TOP, SequenceEventKind.SOLID_BOTTOM, SequenceEventKind.STICK_TOP,
            SequenceEventKind.STICK_BOTTOM,
            SequenceEventKind.SOLID_ARROW_TOP_REVERSE, SequenceEventKind.SOLID_ARROW_BOTTOM_REVERSE,
            SequenceEventKind.STICK_ARROW_TOP_REVERSE, SequenceEventKind.STICK_ARROW_BOTTOM_REVERSE,
        )

        /** Placeholders for an entity's `#` and `;`: neither white space, nor a word character, nor in any rule's class. */
        private const val ENTITY_START = '\uFB02'
        private const val ENTITY_END = '\u00DF'

        /**
         * [text] with each `#\w+;` (Mermaid's encodeEntities pattern, found left to right without
         * overlap) having its `#` and `;` replaced by placeholders.
         */
        fun encodedView(text: String): CharArray {
            val v = text.toCharArray()
            var i = 0
            while (i < v.size) {
                if (v[i] == '#') {
                    var j = i + 1
                    while (j < v.size && CharClasses.isWord(v[j])) j++
                    if (j > i + 1 && j < v.size && v[j] == ';') {
                        v[i] = ENTITY_START
                        v[j] = ENTITY_END
                        i = j + 1
                        continue
                    }
                }
                i++
            }
            return v
        }
    }
}
