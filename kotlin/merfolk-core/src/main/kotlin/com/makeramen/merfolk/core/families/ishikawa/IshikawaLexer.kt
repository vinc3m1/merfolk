package com.makeramen.merfolk.core

// The Ishikawa diagram's lexer: internal. Port changes line by line to IshikawaLexer.swift.
//
// After Mermaid 12.2.0's ishikawa.jison (diagrams/ishikawa/parser/; MIT License, Copyright (c) 2014 -
// 2022 Knut Sveidqvist; see THIRD_PARTY_NOTICES.md), as its compiled lexer has the rules:
//
//   /^(?:\s*%%.*)/i            SPACELINE   a comment, with all the white space before it
//   /^(?:ishikawa-beta\b)/i    ISHIKAWA
//   /^(?:ishikawa\b)/i         ISHIKAWA
//   /^(?:[\s]+[\n])/i          SPACELINE   white space that ends in a line break (`\n\n` is one too)
//   /^(?:[\n]+)/i              NL
//   /^(?:[\s]+)/i              SPACELIST   the indentation
//   /^(?:[^\n]+)/i             TEXT        the rest of the line, trailing white space included
//   /^(?:$)/i                  EOF
//
// The lexer tries them in this order at each position and takes the first that matches (Jison's
// default, not the longest). Quirks kept, because Mermaid accepts and rejects by them: `ishikawa` is
// the keyword (ASCII letters in any case, then a word boundary) wherever a token starts, so a line
// whose text starts with the word is the keyword, which the grammar does not take there; a `%%` after
// other text on a line is part of the text; `\s` in the comment rule runs across line breaks, so blank
// lines before a comment are part of its SPACELINE. Every character is some token's: there is no
// lexical error.

/** The Ishikawa tokens, as Mermaid's lexer names them. */
internal object IshikawaTok {
    const val SPACELINE = 0
    const val NL = 1
    const val EOF = 2
    const val ISHIKAWA = 3
    const val SPACELIST = 4
    const val TEXT = 5

    /** Past the last token: Jison's end of input after the `EOF` token. */
    const val END = 6
}

/** The tokens of one text: [types], [starts] and [ends] in parallel. */
internal class IshikawaTokens(val types: IntArray, val starts: IntArray, val ends: IntArray, val size: Int)

internal class IshikawaLexer(private val text: String) {
    private val n = text.length
    private var types = IntArray(64)
    private var starts = IntArray(64)
    private var ends = IntArray(64)
    private var size = 0

    private fun put(type: Int, start: Int, end: Int) {
        if (size == types.size) {
            types = types.copyOf(size * 2)
            starts = starts.copyOf(size * 2)
            ends = ends.copyOf(size * 2)
        }
        types[size] = type
        starts[size] = start
        ends[size] = end
        size++
    }

    /** [word] (lower case) at [p] in ASCII letters of any case, then a word boundary (Jison's `\b` after a literal keyword). */
    private fun keyword(p: Int, word: String): Boolean {
        if (p + word.length > n) return false
        for (k in word.indices) {
            val c = text[p + k]
            if (c.code >= 128 || c.lowercaseChar() != word[k]) return false
        }
        val after = p + word.length
        return after >= n || !CharClasses.isWord(text[after])
    }

    fun tokenize(): IshikawaTokens {
        var p = 0
        while (p < n) {
            var w = p
            while (w < n && CharClasses.isJsSpace(text[w])) w++
            if (w + 1 < n && text[w] == '%' && text[w + 1] == '%') {
                // `\s*%%.*`
                var e = w + 2
                while (e < n && !CharClasses.isDotLineEnd(text[e])) e++
                put(IshikawaTok.SPACELINE, p, e)
                p = e
            } else if (keyword(p, "ishikawa-beta")) {
                put(IshikawaTok.ISHIKAWA, p, p + 13)
                p += 13
            } else if (keyword(p, "ishikawa")) {
                put(IshikawaTok.ISHIKAWA, p, p + 8)
                p += 8
            } else if (w > p) {
                // `[\s]+[\n]` (to the last line break of the run, at least two characters), else
                // `[\n]+` (one: a second would have made the first rule match), else `[\s]+`.
                var last = -1
                var k = w - 1
                while (k > p) {
                    if (text[k] == '\n') {
                        last = k
                        break
                    }
                    k--
                }
                if (last > p) {
                    put(IshikawaTok.SPACELINE, p, last + 1)
                    p = last + 1
                } else if (text[p] == '\n') {
                    put(IshikawaTok.NL, p, p + 1)
                    p++
                } else {
                    put(IshikawaTok.SPACELIST, p, w)
                    p = w
                }
            } else {
                // `[^\n]+`
                var e = text.indexOf('\n', p)
                if (e < 0) e = n
                put(IshikawaTok.TEXT, p, e)
                p = e
            }
        }
        put(IshikawaTok.EOF, n, n)
        put(IshikawaTok.END, n, n)
        return IshikawaTokens(types, starts, ends, size)
    }
}
