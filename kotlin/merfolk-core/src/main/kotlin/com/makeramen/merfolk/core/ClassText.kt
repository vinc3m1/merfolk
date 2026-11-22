package com.makeramen.merfolk.core

// Class member parsing and generics: internal. Port changes line by line to ClassText.swift.
//
// Ported from Mermaid 12.2.0 (MIT, Copyright (c) 2014 - 2022 Knut Sveidqvist): `ClassMember`'s
// parseMember (diagrams/class/classTypes.ts) and `parseGenericTypes` (diagrams/common/common.ts).
// The method pattern `/([#+~-])?(.+)\((.*)\)([\s$*])?(.*)([$*])?/` is matched in one pass, as Pele
// (obsidianmd/pele@3a2f075, src/diagrams/class/members.ts, MIT, Copyright (c) 2026 kepano) does;
// see THIRD_PARTY_NOTICES.md.

internal object ClassText {
    /** Whether [c] ends a line for JavaScript's `.`. */
    private fun isLineEnd(c: Char): Boolean = CharClasses.isDotLineEnd(c)

    private fun isVisibility(c: Char): Boolean = c == '#' || c == '+' || c == '~' || c == '-'

    /**
     * Mermaid's `new ClassMember(input, memberType)`: the member, or null where Mermaid's constructor
     * throws (a method whose text has no `(` with something before it and a `)` after it on one line,
     * such as `run)` or `(x)`).
     */
    fun member(input: String, method: Boolean): ClassMemberModel? {
        var visibility = ""
        var classifier = ""
        var id: String
        var parameters: String? = null
        var returnType: String? = null
        if (method) {
            val n = input.length
            var found = false
            var start = 0
            id = ""
            while (start < n && !found) {
                var end = start
                while (end < n && !isLineEnd(input[end])) end++
                var close = end - 1
                while (close > start && input[close] != ')') close--
                var open = close - 1
                while (open > start && input[open] != '(') open--
                if (open > start) {
                    found = true
                    val visible = isVisibility(input[start]) && open > start + 1
                    if (visible) visibility = input[start].toString()
                    id = input.substring(if (visible) start + 1 else start, open)
                    parameters = MermaidLexing.jsTrim(input.substring(open + 1, close))
                    var rest = close + 1
                    if (rest < n) {
                        val next = input[rest]
                        if (next == '$' || next == '*' || CharClasses.isJsSpace(next)) {
                            classifier = if (CharClasses.isJsSpace(next)) "" else next.toString()
                            rest++
                        }
                    }
                    var stop = rest
                    while (stop < n && !isLineEnd(input[stop])) stop++
                    var r = MermaidLexing.jsTrim(input.substring(rest, stop))
                    if (classifier.isEmpty() && r.isNotEmpty()) {
                        val last = r[r.length - 1]
                        if (last == '$' || last == '*') {
                            classifier = last.toString()
                            r = r.substring(0, r.length - 1)
                        }
                    }
                    returnType = r
                } else {
                    start = end + 1
                }
            }
            if (!found) return null
        } else {
            val length = input.length
            if (length > 0 && isVisibility(input[0])) visibility = input[0].toString()
            if (length > 0 && (input[length - 1] == '$' || input[length - 1] == '*')) classifier = input[length - 1].toString()
            val from = if (visibility.isEmpty()) 0 else 1
            val to = if (classifier.isEmpty()) length else length - 1
            // JavaScript's substring swaps its ends when the first is larger.
            id = if (from <= to) input.substring(from, to) else input.substring(to, from)
        }
        // Mermaid keeps one leading space only.
        id = if (id.startsWith(" ")) " " + MermaidLexing.jsTrim(id) else MermaidLexing.jsTrim(id)
        return ClassMemberModel(id, method, visibility, classifier, parameters, returnType)
    }

    /** JavaScript's `s.split('~').length - 1`: how many `~` [s] has. */
    private fun tildes(s: String): Int {
        var count = 0
        for (c in s) if (c == '~') count++
        return count
    }

    /** Mermaid's processSet: pairs the tildes of one set from the outside in. */
    private fun processSet(input: String): String {
        val count = tildes(input)
        if (count <= 1) return input
        val lead = count % 2 != 0 && input.startsWith("~")
        val chars = input.toCharArray()
        val at = ArrayList<Int>()
        for (i in (if (lead) 1 else 0) until chars.size) if (chars[i] == '~') at.add(i)
        var lo = 0
        var hi = at.size - 1
        while (lo < hi) {
            chars[at[lo]] = '<'
            chars[at[hi]] = '>'
            lo++
            hi--
        }
        return String(chars)
    }

    /** Mermaid's parseGenericTypes: `List~int~` becomes `List<int>`, with its rules around commas. */
    fun parseGenericTypes(input: String): String {
        if (input.indexOf('~') < 0) return input
        // input.split(/(,)/): the pieces between commas, with each comma kept as a piece of its own.
        val sets = ArrayList<String>()
        var from = 0
        for (i in input.indices) {
            if (input[i] == ',') {
                sets.add(input.substring(from, i))
                sets.add(",")
                from = i + 1
            }
        }
        sets.add(input.substring(from))
        val output = ArrayList<String>()
        var i = 0
        while (i < sets.size) {
            var set = sets[i]
            if (set == "," && i > 0 && i + 1 < sets.size && tildes(sets[i - 1]) == 1 && tildes(sets[i + 1]) == 1) {
                set = sets[i - 1] + "," + sets[i + 1]
                i++
                output.removeAt(output.size - 1)
            }
            output.add(processSet(set))
            i++
        }
        val sb = StringBuilder()
        for (s in output) sb.append(s)
        return sb.toString()
    }
}
