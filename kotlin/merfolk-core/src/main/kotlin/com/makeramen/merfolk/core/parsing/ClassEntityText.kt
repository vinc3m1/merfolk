package com.makeramen.merfolk.core

// Mermaid's entity encoding for the class grammar: internal. Port changes line by line to
// ClassEntityText.swift.
//
// Mermaid 12.2.0's encodeEntities (src/utils.ts, MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist)
// runs before every jison parser: each `#name;` (`/#\w+;/g`) becomes `ﬂ°name¶ß`, and `#123;` becomes
// `ﬂ°°123¶ß`. The class lexer reads the encoded text, so `#amp;` in a member line is part of the
// label (no `;` is left to end it) and `#x;` at the start of a member is not a `#` visibility. The
// database keeps the placeholders; merfolk's model holds what the oracle's projection turns them back
// into, `#name;` ([decode]). (MermaidSource has already dropped encodeEntities' style semicolons.)

internal class ClassEntityText(source: String) {
    /** The encoded text. */
    val text: String

    /** For each index of [text], the index of [source] it comes from (one past the end at the end). */
    private val origin: IntArray

    init {
        val out = StringBuilder(source.length + 16)
        val map = ArrayList<Int>(source.length + 16)
        var i = 0
        val n = source.length
        while (i < n) {
            val c = source[i]
            if (c == '#') {
                val w = MermaidLexing.wordEnd(source, i + 1)
                if (w > i + 1 && w < n && source[w] == ';') {
                    val inner = source.substring(i + 1, w)
                    var digits = true
                    var k = if (inner.startsWith("+")) 1 else 0
                    if (k >= inner.length) digits = false
                    while (k < inner.length) {
                        if (!CharClasses.isDigit(inner[k])) digits = false
                        k++
                    }
                    val head = if (digits) "ﬂ°°" else "ﬂ°"
                    for (h in head) {
                        out.append(h)
                        map.add(i)
                    }
                    for (j in inner.indices) {
                        out.append(inner[j])
                        map.add(i + 1 + j)
                    }
                    out.append('¶')
                    map.add(w)
                    out.append('ß')
                    map.add(w)
                    i = w + 1
                    continue
                }
            }
            out.append(c)
            map.add(i)
            i++
        }
        map.add(n)
        text = out.toString()
        origin = map.toIntArray()
    }

    /** The source index of encoded index [i]. */
    fun start(i: Int): Int = origin[if (i < 0) 0 else if (i >= origin.size) origin.size - 1 else i]

    /**
     * The first encoded index that comes from [sourceIndex] or later, or the length of [text]: an
     * encoded index is below it exactly when its [start] is below [sourceIndex].
     */
    fun firstFrom(sourceIndex: Int): Int {
        var i = 0
        while (i < origin.size - 1 && origin[i] < sourceIndex) i++
        return i
    }

    /** The source end of the encoded range `[s, e)`. */
    fun end(s: Int, e: Int): Int = if (e <= s) start(s) else start(e - 1) + 1

    companion object {
        /** The oracle's unencodeEntities: `ﬂ°°123¶ß` and `ﬂ°name¶ß` back to `#123;` and `#name;`. */
        fun decode(s: String): String {
            if (s.indexOf('ﬂ') < 0) return s
            val out = StringBuilder(s.length)
            var i = 0
            val n = s.length
            while (i < n) {
                if (s[i] == 'ﬂ' && i + 1 < n && s[i + 1] == '°') {
                    // ﬂ°°(\+?\d+)¶ß first, then ﬂ°(\w+)¶ß.
                    if (i + 2 < n && s[i + 2] == '°') {
                        var k = i + 3
                        if (k < n && s[k] == '+') k++
                        val d = k
                        while (k < n && CharClasses.isDigit(s[k])) k++
                        if (k > d && k + 1 < n && s[k] == '¶' && s[k + 1] == 'ß') {
                            out.append('#').append(s, i + 3, k).append(';')
                            i = k + 2
                            continue
                        }
                    }
                    val w = MermaidLexing.wordEnd(s, i + 2)
                    if (w > i + 2 && w + 1 < n && s[w] == '¶' && s[w + 1] == 'ß') {
                        out.append('#').append(s, i + 2, w).append(';')
                        i = w + 2
                        continue
                    }
                }
                out.append(s[i])
                i++
            }
            return out.toString()
        }
    }
}
