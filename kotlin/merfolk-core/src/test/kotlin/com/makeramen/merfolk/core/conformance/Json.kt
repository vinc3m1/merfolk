package com.makeramen.merfolk.core.conformance

import kotlin.math.abs
import kotlin.math.floor

// A small JSON reader and the canonical writer from conformance/README.md ("Serialisation").
// Numbers keep the token as written, so integers (exact) and decimals (toleranced) stay apart.
// Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/Json.swift.

internal sealed interface JsonValue

internal data class JsonObject(val members: Map<String, JsonValue>) : JsonValue

internal data class JsonArray(val items: List<JsonValue>) : JsonValue

internal data class JsonString(val value: String) : JsonValue

/** A number exactly as written: `12`, `-3.250`. */
internal data class JsonNumber(val token: String) : JsonValue

internal data class JsonBool(val value: Boolean) : JsonValue

internal data object JsonNull : JsonValue

internal class JsonException(message: String) : Exception(message)

internal object Json {
    /** A decimal, rounded to three decimals: `r = sign(x) * floor(abs(x) * 1000 + 0.5)`. */
    fun decimal(x: Double): JsonNumber = JsonNumber(formatDecimal(x))

    /**
     * [decimal], or `null` for a value the writer cannot write (not finite, or 1e15 or more): for numbers
     * a source sets, such as a shape's `w: 1e29`. Swift's writers do the same (`(try? Json.decimal(x)) ?? .null`).
     */
    fun decimalOrNull(x: Double): JsonValue = if (x.isFinite() && abs(x) < 1e15) decimal(x) else JsonNull

    /** An integer, written without a decimal point. */
    fun integer(n: Int): JsonNumber = JsonNumber(n.toString())

    fun formatDecimal(x: Double): String {
        if (!x.isFinite()) throw JsonException("cannot write a non-finite number: $x")
        if (abs(x) >= 1e15) throw JsonException("number too large to write: $x")
        val sign = if (x < 0.0) -1.0 else 1.0
        val r = (sign * floor(abs(x) * 1000.0 + 0.5)).toLong()
        if (r == 0L) return "0.000"
        val magnitude = abs(r)
        val fraction = (magnitude % 1000L).toString().padStart(3, '0')
        return (if (r < 0L) "-" else "") + (magnitude / 1000L).toString() + "." + fraction
    }

    /** Writes [value] canonically: keys sorted by UTF-16 code units, two-space indent, final newline. */
    fun write(value: JsonValue): String {
        val out = StringBuilder()
        write(value, 0, out)
        out.append('\n')
        return out.toString()
    }

    private fun write(value: JsonValue, indent: Int, out: StringBuilder) {
        when (value) {
            is JsonObject -> {
                if (value.members.isEmpty()) {
                    out.append("{}")
                    return
                }
                out.append("{\n")
                val keys = value.members.keys.sorted()
                for ((i, key) in keys.withIndex()) {
                    out.append(" ".repeat(indent + 2))
                    writeString(key, out)
                    out.append(": ")
                    write(value.members.getValue(key), indent + 2, out)
                    if (i < keys.size - 1) out.append(',')
                    out.append('\n')
                }
                out.append(" ".repeat(indent)).append('}')
            }
            is JsonArray -> {
                if (value.items.isEmpty()) {
                    out.append("[]")
                    return
                }
                out.append("[\n")
                for ((i, item) in value.items.withIndex()) {
                    out.append(" ".repeat(indent + 2))
                    write(item, indent + 2, out)
                    if (i < value.items.size - 1) out.append(',')
                    out.append('\n')
                }
                out.append(" ".repeat(indent)).append(']')
            }
            is JsonString -> writeString(value.value, out)
            is JsonNumber -> out.append(value.token)
            is JsonBool -> out.append(if (value.value) "true" else "false")
            JsonNull -> out.append("null")
        }
    }

    private fun writeString(s: String, out: StringBuilder) {
        out.append('"')
        for (c in s) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c == '\b' -> out.append("\\b")
                c == '\u000C' -> out.append("\\f")
                c.code < 0x20 -> out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> out.append(c)
            }
        }
        out.append('"')
    }

    fun parse(text: String): JsonValue {
        val parser = Parser(text)
        val value = parser.value()
        parser.skipWhitespace()
        if (!parser.atEnd()) throw parser.error("trailing characters")
        return value
    }

    private class Parser(private val text: String) {
        private var i = 0

        fun atEnd() = i >= text.length

        fun error(message: String) = JsonException("$message at offset $i")

        fun skipWhitespace() {
            while (i < text.length && (text[i] == ' ' || text[i] == '\n' || text[i] == '\r' || text[i] == '\t')) i++
        }

        fun value(): JsonValue {
            skipWhitespace()
            if (atEnd()) throw error("unexpected end")
            return when (val c = text[i]) {
                '{' -> obj()
                '[' -> array()
                '"' -> JsonString(string())
                't' -> literal("true", JsonBool(true))
                'f' -> literal("false", JsonBool(false))
                'n' -> literal("null", JsonNull)
                else -> if (c == '-' || c in '0'..'9') number() else throw error("unexpected '$c'")
            }
        }

        private fun literal(word: String, value: JsonValue): JsonValue {
            if (!text.startsWith(word, i)) throw error("expected $word")
            i += word.length
            return value
        }

        private fun obj(): JsonValue {
            i++ // {
            val members = LinkedHashMap<String, JsonValue>()
            skipWhitespace()
            if (i < text.length && text[i] == '}') {
                i++
                return JsonObject(members)
            }
            while (true) {
                skipWhitespace()
                if (atEnd() || text[i] != '"') throw error("expected a key")
                val key = string()
                if (members.containsKey(key)) throw error("duplicate key \"$key\"")
                skipWhitespace()
                if (atEnd() || text[i] != ':') throw error("expected ':'")
                i++
                members[key] = value()
                skipWhitespace()
                if (atEnd()) throw error("unexpected end")
                when (text[i]) {
                    ',' -> i++
                    '}' -> {
                        i++
                        return JsonObject(members)
                    }
                    else -> throw error("expected ',' or '}'")
                }
            }
        }

        private fun array(): JsonValue {
            i++ // [
            val items = ArrayList<JsonValue>()
            skipWhitespace()
            if (i < text.length && text[i] == ']') {
                i++
                return JsonArray(items)
            }
            while (true) {
                items.add(value())
                skipWhitespace()
                if (atEnd()) throw error("unexpected end")
                when (text[i]) {
                    ',' -> i++
                    ']' -> {
                        i++
                        return JsonArray(items)
                    }
                    else -> throw error("expected ',' or ']'")
                }
            }
        }

        private fun string(): String {
            i++ // "
            val out = StringBuilder()
            while (true) {
                if (atEnd()) throw error("unterminated string")
                val c = text[i++]
                when {
                    c == '"' -> return out.toString()
                    c == '\\' -> {
                        if (atEnd()) throw error("unterminated escape")
                        when (val e = text[i++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (i + 4 > text.length) throw error("short \\u escape")
                                val code = text.substring(i, i + 4).toIntOrNull(16) ?: throw error("bad \\u escape")
                                out.append(code.toChar())
                                i += 4
                            }
                            else -> throw error("bad escape '\\$e'")
                        }
                    }
                    c.code < 0x20 -> throw error("control character in string")
                    else -> out.append(c)
                }
            }
        }

        private fun number(): JsonValue {
            val start = i
            if (text[i] == '-') i++
            digits()
            if (i < text.length && text[i] == '.') {
                i++
                digits()
            }
            if (i < text.length && (text[i] == 'e' || text[i] == 'E')) {
                i++
                if (i < text.length && (text[i] == '+' || text[i] == '-')) i++
                digits()
            }
            return JsonNumber(text.substring(start, i))
        }

        private fun digits() {
            val start = i
            while (i < text.length && text[i] in '0'..'9') i++
            if (i == start) throw error("expected a digit")
        }
    }
}
