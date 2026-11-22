package com.makeramen.merfolk.core

/**
 * Edge data: the text of `e1@{ … }` when `e1` is an edge's id, read as Mermaid 12.2.0's
 * `FlowDB.addVertex` reads it. Mermaid joins the `@{ }` text into one string and loads it with
 * js-yaml (`JSON_SCHEMA`), as it loads shape data, so this reads it with the shape data reader
 * ([ShapeDataYaml]): what that reader does not read is `MF2004`, what js-yaml surely rejects `MF1007`.
 * Only `animate`, `animation` and `curve` matter for an edge, and merfolk keeps them as Mermaid's
 * renderer reads them: `animate`'s JavaScript truthiness, and the others' `String()` when truthy.
 * A number's `String()` is worked out from its digits ([jsNumber]); a number in a form the reader
 * does not convert (hex, `.inf`, `1_000`) is `MF2004` for these keys, as its value is not known.
 *
 * Port changes line by line to `EdgeData.swift`.
 */
internal object EdgeData {
    /** A value: its text as JavaScript's `String()` would give it, and whether JavaScript counts it as true. */
    class Value(val text: String, val truthy: Boolean)

    /** The entries for `animate`, `animation` and `curve`, in order. */
    class Parsed(val keys: List<String>, val values: List<Value>)

    /** [parsed], or the diagnostic code and message for why there is none. */
    class Outcome(val parsed: Parsed?, val code: DiagnosticCode?, val message: String?)

    /**
     * The most significant digits a number's `String()` is worked out for: two decimals of at most
     * 15 significant digits are never the same double, so JavaScript writes such a number back with
     * exactly its own digits.
     */
    const val MAX_DIGITS: Int = 15

    fun read(metadata: String): Outcome {
        val loaded = ShapeDataYaml.load(metadata)
        val invalid = loaded.invalid
        if (invalid != null) return Outcome(null, DiagnosticCode.INVALID_SHAPE_DATA, "Mermaid cannot read this edge data: $invalid")
        val values = loaded.values
            ?: return Outcome(null, DiagnosticCode.UNSUPPORTED_SYNTAX, "Edge data with ${loaded.unsupported} is not supported yet")
        val keys = ArrayList<String>()
        val read = ArrayList<Value>()
        for ((key, v) in values) {
            if (key != "animate" && key != "animation" && key != "curve") continue
            val value = value(v, key == "animate")
                ?: return Outcome(null, DiagnosticCode.UNSUPPORTED_SYNTAX, "Edge data with a value for '$key' that merfolk cannot read is not supported yet")
            keys.add(key)
            read.add(value)
        }
        return Outcome(Parsed(keys, read), null, null)
    }

    /** [v] as merfolk keeps it; [truthOnly] when only its truthiness is used. Null when it is not known. */
    private fun value(v: YamlScalar, truthOnly: Boolean): Value? = when (v) {
        is YamlScalar.Text -> Value(v.value, v.value.isNotEmpty())
        is YamlScalar.Bool -> Value(if (v.value) "true" else "false", v.value)
        YamlScalar.Null -> Value("null", false)
        is YamlScalar.Number -> if (!v.truthy()) {
            Value("0", false)
        } else if (truthOnly) {
            Value("", true)
        } else {
            jsNumber(v.text)?.let { Value(it, true) }
        }
        YamlScalar.OtherNumber -> null
    }

    /**
     * JavaScript's `String()` of the decimal written as [text] (`-?(0|[1-9][0-9]*)(\.[0-9]+)?`), by
     * ECMAScript's Number::toString rules; null with more than [MAX_DIGITS] significant digits, or
     * far enough from 1 to come near a double's range.
     */
    fun jsNumber(text: String): String? {
        var i = 0
        val negative = text.isNotEmpty() && text[0] == '-'
        if (negative) i = 1
        val all = StringBuilder()
        var point = -1
        while (i < text.length) {
            val c = text[i]
            if (c == '.') point = all.length else all.append(c)
            i++
        }
        // The value is 0.d₁d₂…dₖ × 10ⁿ.
        var n = if (point < 0) all.length else point
        var a = 0
        while (a < all.length && all[a] == '0') {
            a++
            n--
        }
        var b = all.length
        while (b > a && all[b - 1] == '0') b--
        if (a == b) return "0"
        val d = all.substring(a, b)
        val k = d.length
        if (k > MAX_DIGITS || n > 300 || n < -300) return null
        val out = StringBuilder()
        if (negative) out.append('-')
        if (n in k..21) {
            out.append(d)
            for (z in 0 until n - k) out.append('0')
        } else if (n in 1..21) {
            out.append(d, 0, n).append('.').append(d, n, k)
        } else if (n in -5..0) {
            out.append("0.")
            for (z in 0 until -n) out.append('0')
            out.append(d)
        } else {
            val e = n - 1
            out.append(d[0])
            if (k > 1) out.append('.').append(d, 1, k)
            out.append('e').append(if (e >= 0) '+' else '-').append(if (e >= 0) e else -e)
        }
        return out.toString()
    }
}
