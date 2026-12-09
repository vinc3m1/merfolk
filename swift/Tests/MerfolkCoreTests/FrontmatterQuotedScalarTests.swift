import Testing
@testable import MerfolkCore

/// Frontmatter quoted scalars over several lines, as js-yaml 4.3.0 (the version Mermaid 12.2.0 bundles)
/// reads them. Each case is a frontmatter body and what `yaml.load` gives with the JSON schema, as
/// `JSON.stringify` writes it, or `ERR` and js-yaml's reason. `UNSUPPORTED` marks what merfolk's reader
/// leaves to `MF2004` although js-yaml reads it, and `null` a document that is not a mapping (Mermaid
/// reads no metadata from it). Same cases, in the same order, as
/// kotlin/merfolk-core/src/test/.../FrontmatterQuotedScalarTest.kt.
struct FrontmatterQuotedScalarTests {
    private let cases: [(String, String)] = [
        // Folding: trailing and leading white space go, a break is a space, each blank line a break.
        ("a: \"x   \n   y\"", "{\"a\":\"x y\"}"),
        ("a: 'x   \n   y'", "{\"a\":\"x y\"}"),
        ("a: \"x\n\n  y\"", "{\"a\":\"x\\ny\"}"),
        ("a: \"x\n \n\t\n  y\"", "{\"a\":\"x\\n\\ny\"}"),
        // An escaped line break: no space, blank lines dropped; white space before the `\` kept.
        ("a: \"x\\\n   y\"", "{\"a\":\"xy\"}"),
        ("a: \"x \\\n   y\"", "{\"a\":\"x y\"}"),
        ("a: \"x\\\n\n   y\"", "{\"a\":\"xy\"}"),
        ("a: \"x\\ \n y\"", "{\"a\":\"x  y\"}"),
        ("a: 'it''s\n  ok'", "{\"a\":\"it's ok\"}"),
        // Less indented than the entry: js-yaml only warns.
        ("a: \"x\ny\"", "{\"a\":\"x y\"}"),
        ("b:\n  a: \"x\ny\"", "{\"b\":{\"a\":\"x y\"}}"),
        // A document marker at a line's start ends the document inside the scalar.
        ("a: \"x\n...y\"", "{\"a\":\"x ...y\"}"),
        ("a: \"x\n... y\"", "ERR unexpected end of the document within a double quoted scalar"),
        ("a: 'x\n---'", "{\"a\":\"x ---\"}"),
        ("a: 'x\n--- y'", "ERR unexpected end of the document within a single quoted scalar"),
        // No comments inside; after the closing quote, a comment or bad indentation.
        ("a: \"x\n#c\n y\"", "{\"a\":\"x #c y\"}"),
        ("a: \"x\n y\" z", "ERR bad indentation of a mapping entry"),
        ("a: \"x\n y\" #c\nb: 1", "{\"a\":\"x y\",\"b\":1}"),
        ("a: \"x\n y\"\n  b: 1", "ERR bad indentation of a mapping entry"),
        ("a: \"x\ty\t\n\t z\"", "{\"a\":\"x\\ty z\"}"),
        ("a: \"\n  y\"", "{\"a\":\" y\"}"),
        ("a: \"x\n\"", "{\"a\":\"x \"}"),
        ("a: \"x \n \"", "{\"a\":\"x \"}"),
        ("- \"a\n b\"\n- c", "[\"a b\",\"c\"]"),
        ("\"a\n b\"", "null"),
        ("\"a\n b\": 1", "ERR end of the stream or a document separator is expected"),
        ("a: [\"x\n y\", z]", "{\"a\":[\"x y\",\"z\"]}"),
        ("a: \"\\t\n  y\"", "{\"a\":\"\\t y\"}"),
        ("a: \"x\\n\n  y\"", "{\"a\":\"x\\n y\"}"),
        ("a: \"x\n y\" z: 1", "ERR bad indentation of a mapping entry"),
        // js-yaml reads these as more entries after the closing quote; merfolk does not follow.
        ("a:\n  b: \"x\n  y\" c: 1", "UNSUPPORTED text after a quoted scalar over several lines"),
        ("- \"a\n  b\" c", "ERR bad indentation of a sequence entry"),
        ("- \"a\nb\" - c", "UNSUPPORTED text after a quoted scalar over several lines"),
        ("a: {k: \"x\n y\", m: 1}", "{\"a\":{\"k\":\"x y\",\"m\":1}}"),
        ("a: \"x\"\nb: \"\n\"", "{\"a\":\"x\",\"b\":\" \"}"),
        ("a: \"x", "ERR unexpected end of the stream within a double quoted scalar"),
        ("a: 'x\n y", "ERR unexpected end of the stream within a single quoted scalar"),
        ("a: \"x\\\n\"", "{\"a\":\"x\"}"),
        ("a: \"\\x41\n B\"", "{\"a\":\"A B\"}"),
        ("a: \"x\n\n\"", "{\"a\":\"x\\n\"}"),
        ("a:\n  \"x\n y\"", "{\"a\":\"x y\"}"),
        ("{\"a\n b\": 1}", "ERR missed comma between flow collection entries"),
        ("a: \"x\n y\"\nb: \"p\n\n\n q\"", "{\"a\":\"x y\",\"b\":\"p\\n\\nq\"}"),
        ("a: \"x\\\n  \\ y\"", "{\"a\":\"x y\"}"),
        ("a: \"x\\\n\\\n y\"", "{\"a\":\"xy\"}"),
        ("a: 'x''\n y'", "{\"a\":\"x' y\"}"),
        ("a: 'x '' \n y'", "{\"a\":\"x ' y\"}"),
        ("a: \"x\\\"\n y\"", "{\"a\":\"x\\\" y\"}"),
        ("a: \"x\n  \\\"y\"", "{\"a\":\"x \\\"y\"}"),
        ("a: [ \"x\n y\" ]\nb: 1", "{\"a\":[\"x y\"],\"b\":1}"),
        ("- a\n- \"b\nc\"", "[\"a\",\"b c\"]"),
        ("a: \"x\n\\q\"", "ERR unknown escape sequence"),
        ("a: \"x\n---\"", "{\"a\":\"x ---\"}"),
        ("a: [\"x\n\n y\"]", "{\"a\":[\"x\\ny\"]}"),
        ("\"a\": \"b\n c\"", "{\"a\":\"b c\"}"),
        ("a:\n  - \"x\n    y\"\n  - z", "{\"a\":[\"x y\",\"z\"]}"),
        ("a: \"x\n\n\n\"", "{\"a\":\"x\\n\\n\"}"),
        ("a: '\n\n'", "{\"a\":\"\\n\"}"),
        ("a: \"x\\u00e9\n y\"", "{\"a\":\"x\u{e9} y\"}"),
    ]

    private func read(_ body: String) -> String {
        let units = Array(body.utf16)
        let reader = YamlConfigReader(units, 0, units.count, [])
        let root = reader.read()
        if let problem = reader.problem { return "ERR " + problem.message }
        if let unsupported = reader.unsupported { return "UNSUPPORTED " + unsupported.message }
        guard let root else { return "null" }
        return json(root)
    }

    private func json(_ v: ConfigValue) -> String {
        switch v.kind {
        case ConfigValue.map:
            return "{" + v.keys.indices.map { string(v.keys[$0]) + ":" + json(v.values[$0]) }.joined(separator: ",") + "}"
        case ConfigValue.list:
            return "[" + v.values.map { json($0) }.joined(separator: ",") + "]"
        case ConfigValue.string:
            return string(v.text)
        default:
            return utf16String(v.text)
        }
    }

    /// `units` as `JSON.stringify` writes them, for the characters these cases hold.
    private func string(_ units: [UInt16]) -> String {
        var out = "\""
        for ch in utf16String(units) {
            switch ch {
            case "\"": out += "\\\""
            case "\\": out += "\\\\"
            case "\n": out += "\\n"
            case "\t": out += "\\t"
            default: out.append(ch)
            }
        }
        return out + "\""
    }

    @Test func readsAsJsYamlDoes() {
        for (body, expected) in cases {
            #expect(read(body) == expected, "\(body)")
        }
    }
}
