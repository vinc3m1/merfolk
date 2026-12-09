package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Frontmatter quoted scalars over several lines, as js-yaml 4.3.0 (the version Mermaid 12.2.0 bundles)
 * reads them. Each case is a frontmatter body and what `yaml.load` gives with the JSON schema, as
 * `JSON.stringify` writes it, or `ERR` and js-yaml's reason. `UNSUPPORTED` marks what merfolk's reader
 * leaves to `MF2004` although js-yaml reads it, and `null` a document that is not a mapping (Mermaid
 * reads no metadata from it). Same cases, in the same order, as
 * swift/Tests/MerfolkCoreTests/FrontmatterQuotedScalarTests.swift.
 */
class FrontmatterQuotedScalarTest {
    private val cases = listOf(
        // Folding: trailing and leading white space go, a break is a space, each blank line a break.
        "a: \"x   \n   y\"" to "{\"a\":\"x y\"}",
        "a: 'x   \n   y'" to "{\"a\":\"x y\"}",
        "a: \"x\n\n  y\"" to "{\"a\":\"x\\ny\"}",
        "a: \"x\n \n\t\n  y\"" to "{\"a\":\"x\\n\\ny\"}",
        // An escaped line break: no space, blank lines dropped; white space before the `\` kept.
        "a: \"x\\\n   y\"" to "{\"a\":\"xy\"}",
        "a: \"x \\\n   y\"" to "{\"a\":\"x y\"}",
        "a: \"x\\\n\n   y\"" to "{\"a\":\"xy\"}",
        "a: \"x\\ \n y\"" to "{\"a\":\"x  y\"}",
        "a: 'it''s\n  ok'" to "{\"a\":\"it's ok\"}",
        // Less indented than the entry: js-yaml only warns.
        "a: \"x\ny\"" to "{\"a\":\"x y\"}",
        "b:\n  a: \"x\ny\"" to "{\"b\":{\"a\":\"x y\"}}",
        // A document marker at a line's start ends the document inside the scalar.
        "a: \"x\n...y\"" to "{\"a\":\"x ...y\"}",
        "a: \"x\n... y\"" to "ERR unexpected end of the document within a double quoted scalar",
        "a: 'x\n---'" to "{\"a\":\"x ---\"}",
        "a: 'x\n--- y'" to "ERR unexpected end of the document within a single quoted scalar",
        // No comments inside; after the closing quote, a comment or bad indentation.
        "a: \"x\n#c\n y\"" to "{\"a\":\"x #c y\"}",
        "a: \"x\n y\" z" to "ERR bad indentation of a mapping entry",
        "a: \"x\n y\" #c\nb: 1" to "{\"a\":\"x y\",\"b\":1}",
        "a: \"x\n y\"\n  b: 1" to "ERR bad indentation of a mapping entry",
        "a: \"x\ty\t\n\t z\"" to "{\"a\":\"x\\ty z\"}",
        "a: \"\n  y\"" to "{\"a\":\" y\"}",
        "a: \"x\n\"" to "{\"a\":\"x \"}",
        "a: \"x \n \"" to "{\"a\":\"x \"}",
        "- \"a\n b\"\n- c" to "[\"a b\",\"c\"]",
        "\"a\n b\"" to "null",
        "\"a\n b\": 1" to "ERR end of the stream or a document separator is expected",
        "a: [\"x\n y\", z]" to "{\"a\":[\"x y\",\"z\"]}",
        "a: \"\\t\n  y\"" to "{\"a\":\"\\t y\"}",
        "a: \"x\\n\n  y\"" to "{\"a\":\"x\\n y\"}",
        "a: \"x\n y\" z: 1" to "ERR bad indentation of a mapping entry",
        // js-yaml reads these as more entries after the closing quote; merfolk does not follow.
        "a:\n  b: \"x\n  y\" c: 1" to "UNSUPPORTED text after a quoted scalar over several lines",
        "- \"a\n  b\" c" to "ERR bad indentation of a sequence entry",
        "- \"a\nb\" - c" to "UNSUPPORTED text after a quoted scalar over several lines",
        "a: {k: \"x\n y\", m: 1}" to "{\"a\":{\"k\":\"x y\",\"m\":1}}",
        "a: \"x\"\nb: \"\n\"" to "{\"a\":\"x\",\"b\":\" \"}",
        "a: \"x" to "ERR unexpected end of the stream within a double quoted scalar",
        "a: 'x\n y" to "ERR unexpected end of the stream within a single quoted scalar",
        "a: \"x\\\n\"" to "{\"a\":\"x\"}",
        "a: \"\\x41\n B\"" to "{\"a\":\"A B\"}",
        "a: \"x\n\n\"" to "{\"a\":\"x\\n\"}",
        "a:\n  \"x\n y\"" to "{\"a\":\"x y\"}",
        "{\"a\n b\": 1}" to "ERR missed comma between flow collection entries",
        "a: \"x\n y\"\nb: \"p\n\n\n q\"" to "{\"a\":\"x y\",\"b\":\"p\\n\\nq\"}",
        "a: \"x\\\n  \\ y\"" to "{\"a\":\"x y\"}",
        "a: \"x\\\n\\\n y\"" to "{\"a\":\"xy\"}",
        "a: 'x''\n y'" to "{\"a\":\"x' y\"}",
        "a: 'x '' \n y'" to "{\"a\":\"x ' y\"}",
        "a: \"x\\\"\n y\"" to "{\"a\":\"x\\\" y\"}",
        "a: \"x\n  \\\"y\"" to "{\"a\":\"x \\\"y\"}",
        "a: [ \"x\n y\" ]\nb: 1" to "{\"a\":[\"x y\"],\"b\":1}",
        "- a\n- \"b\nc\"" to "[\"a\",\"b c\"]",
        "a: \"x\n\\q\"" to "ERR unknown escape sequence",
        "a: \"x\n---\"" to "{\"a\":\"x ---\"}",
        "a: [\"x\n\n y\"]" to "{\"a\":[\"x\\ny\"]}",
        "\"a\": \"b\n c\"" to "{\"a\":\"b c\"}",
        "a:\n  - \"x\n    y\"\n  - z" to "{\"a\":[\"x y\",\"z\"]}",
        "a: \"x\n\n\n\"" to "{\"a\":\"x\\n\\n\"}",
        "a: '\n\n'" to "{\"a\":\"\\n\"}",
        "a: \"x\\u00e9\n y\"" to "{\"a\":\"x\u00e9 y\"}",
    )

    private fun read(body: String): String {
        val reader = YamlConfigReader(body, 0, body.length, "")
        val root = reader.read()
        reader.problem?.let { return "ERR " + it.message }
        reader.unsupported?.let { return "UNSUPPORTED " + it.message }
        return if (root == null) "null" else json(root)
    }

    private fun json(v: ConfigValue): String = when (v.kind) {
        ConfigValue.MAP -> v.keys.indices.joinToString(",", "{", "}") { string(v.keys[it]) + ":" + json(v.values[it]) }
        ConfigValue.LIST -> v.values.joinToString(",", "[", "]") { json(it) }
        ConfigValue.STRING -> string(v.text)
        else -> v.text
    }

    /** [s] as `JSON.stringify` writes it, for the characters these cases hold. */
    private fun string(s: String): String {
        val out = StringBuilder("\"")
        for (c in s) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\t' -> out.append("\\t")
                else -> out.append(c)
            }
        }
        return out.append('"').toString()
    }

    @Test
    fun readsAsJsYamlDoes() {
        for ((body, expected) in cases) assertEquals(expected, read(body), body)
    }
}
