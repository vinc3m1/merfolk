package com.makeramen.merfolk.core

// JavaScript's JSON.parse, for the sequence diagram's `links` and `properties` statements, which
// Mermaid reads with it. Internal. Port changes line by line to SequenceJson.swift.

/** `JSON.parse(s)`, or null where it would throw. Iterative: nesting costs no stack. */
internal object JsJson {
    /**
     * The deepest nesting of arrays and objects merfolk keeps. JavaScript's JSON.parse has no limit,
     * but freeing or comparing a value walks its nesting, so a deeper value is not kept at all.
     */
    const val MAX_DEPTH: Int = 64

    /** Values read between two checks ([parse]'s `check`): a list of thousands of them is one statement. */
    const val CHECK_VALUES: Int = 64

    /** What [parse] read: [value], or null where JSON.parse throws or when [tooDeep] (nested past [MAX_DEPTH]). */
    class Parsed(val value: JsValue?, val tooDeep: Boolean)

    private class Open(val array: ArrayList<JsValue>?, val obj: JsObject?) {
        var key: String? = null
    }

    /**
     * Reads [s]. [check] is called after every [CHECK_VALUES] values read: when it returns false (the
     * parse's Control said stop), reading stops and the value is null.
     */
    fun parse(s: String, check: (() -> Boolean)? = null): Parsed {
        var tooDeep = false
        val value = read(s, check) { tooDeep = true }
        return Parsed(if (tooDeep) null else value, tooDeep)
    }

    private fun read(s: String, check: (() -> Boolean)?, deep: () -> Unit): JsValue? {
        var i = 0
        var values = 0
        val stack = ArrayList<Open>()
        // True right after a `,`: a container may not close here.
        var afterComma = false
        while (true) {
            i = skip(s, i)
            if (i >= s.length) return null
            val top = if (stack.isEmpty()) null else stack[stack.size - 1]
            var value: JsValue? = null
            if (top != null && top.obj != null && top.key == null) {
                if (s[i] == '}' && !afterComma) {
                    i++
                    stack.removeAt(stack.size - 1)
                    value = JsValue.Obj(top.obj)
                } else {
                    if (s[i] != '"') return null
                    val end = stringEnd(s, i)
                    if (end < 0) return null
                    top.key = stringValue(s, i, end) ?: return null
                    i = skip(s, end)
                    if (i >= s.length || s[i] != ':') return null
                    i++
                    afterComma = false
                    continue
                }
            } else if (top != null && top.array != null && s[i] == ']' && !afterComma && top.array.isEmpty()) {
                i++
                stack.removeAt(stack.size - 1)
                value = JsValue.Arr(top.array)
            } else {
                afterComma = false
                val c = s[i]
                when {
                    c == '{' -> {
                        i++
                        if (stack.size >= MAX_DEPTH) {
                            deep()
                            return null
                        }
                        stack.add(Open(null, JsObject()))
                        continue
                    }
                    c == '[' -> {
                        i++
                        if (stack.size >= MAX_DEPTH) {
                            deep()
                            return null
                        }
                        stack.add(Open(ArrayList(), null))
                        continue
                    }
                    c == '"' -> {
                        val end = stringEnd(s, i)
                        if (end < 0) return null
                        value = JsValue.Str(stringValue(s, i, end) ?: return null)
                        i = end
                    }
                    s.startsWith("true", i) -> {
                        i += 4
                        value = JsValue.Bool(true)
                    }
                    s.startsWith("false", i) -> {
                        i += 5
                        value = JsValue.Bool(false)
                    }
                    s.startsWith("null", i) -> {
                        i += 4
                        value = JsValue.Null
                    }
                    c == '-' || (c in '0'..'9') -> {
                        val end = numberEnd(s, i)
                        if (end < 0) return null
                        value = JsValue.Num(s.substring(i, end).toDouble())
                        i = end
                    }
                    else -> return null
                }
            }
            // A value is complete: put it in its container, then close every container that ends.
            var v: JsValue = value ?: return null
            if (++values % CHECK_VALUES == 0 && check != null && !check()) return null
            while (true) {
                if (stack.isEmpty()) {
                    i = skip(s, i)
                    return if (i == s.length) v else null
                }
                val open = stack[stack.size - 1]
                val obj = open.obj
                if (obj != null) {
                    obj.set(open.key ?: "", v)
                    open.key = null
                } else {
                    open.array?.add(v)
                }
                i = skip(s, i)
                if (i >= s.length) return null
                if (s[i] == ',') {
                    i++
                    afterComma = true
                    break
                }
                if (s[i] != (if (obj != null) '}' else ']')) return null
                i++
                stack.removeAt(stack.size - 1)
                v = if (obj != null) JsValue.Obj(obj) else JsValue.Arr(open.array ?: ArrayList())
            }
        }
    }

    private fun skip(s: String, from: Int): Int {
        var i = from
        while (i < s.length && (s[i] == ' ' || s[i] == '\t' || s[i] == '\n' || s[i] == '\r')) i++
        return i
    }

    /** The index after the string starting with the `"` at [start], or -1. */
    private fun stringEnd(s: String, start: Int): Int {
        var i = start + 1
        while (i < s.length) {
            val c = s[i]
            if (c == '"') return i + 1
            if (c == '\\') {
                i += 2
                continue
            }
            i++
        }
        return -1
    }

    /** The string's value, or null for a control character or a bad escape. */
    private fun stringValue(s: String, start: Int, end: Int): String? {
        val b = StringBuilder()
        var i = start + 1
        val last = end - 1
        while (i < last) {
            val c = s[i]
            if (c < ' ') return null
            if (c != '\\') {
                b.append(c)
                i++
                continue
            }
            if (i + 1 >= last) return null
            val e = s[i + 1]
            i += 2
            when (e) {
                '"' -> b.append('"')
                '\\' -> b.append('\\')
                '/' -> b.append('/')
                'b' -> b.append('\b')
                'f' -> b.append('\u000C')
                'n' -> b.append('\n')
                'r' -> b.append('\r')
                't' -> b.append('\t')
                'u' -> {
                    if (i + 4 > last) return null
                    var code = 0
                    for (k in 0 until 4) {
                        val d = hex(s[i + k])
                        if (d < 0) return null
                        code = code * 16 + d
                    }
                    b.append(code.toChar())
                    i += 4
                }
                else -> return null
            }
        }
        return b.toString()
    }

    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    /** The end of a JSON number at [start] (`-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?`), or -1. */
    private fun numberEnd(s: String, start: Int): Int {
        var i = start
        if (i < s.length && s[i] == '-') i++
        if (i >= s.length) return -1
        if (s[i] == '0') {
            i++
        } else if (s[i] in '1'..'9') {
            while (i < s.length && s[i] in '0'..'9') i++
        } else {
            return -1
        }
        if (i < s.length && s[i] == '.') {
            i++
            val f = i
            while (i < s.length && s[i] in '0'..'9') i++
            if (i == f) return -1
        }
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            val f = i
            while (i < s.length && s[i] in '0'..'9') i++
            if (i == f) return -1
        }
        return i
    }
}
