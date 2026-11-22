import Testing
@testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../EdgeDataTest.kt.
struct EdgeDataTests {
    private func entries(_ raw: String) -> [String] {
        let o = EdgeData.read(Array(raw.utf16))
        guard let p = o.parsed else {
            Issue.record("not read: \(raw): \(o.message ?? "")")
            return []
        }
        return p.keys.indices.map { p.keys[$0] + "=" + p.values[$0].text + (p.values[$0].truthy ? "" : "?") }
    }

    private func code(_ raw: String) -> DiagnosticCode? { EdgeData.read(Array(raw.utf16)).code }

    @Test func oneLineAndManyLines() {
        #expect(
            entries(" animate: true, curve: 'linear', label: x, animation: two words, n: 0 ") == ["animate=true", "curve=linear", "animation=two words"]
        )
        #expect(entries("animate: Null, animation: FALSE, curve: \"x, y\"") == ["animate=null?", "animation=false?", "curve=x, y"])
        #expect(entries("\n  animate: true\n\n  curve: stepAfter\n") == ["animate=true", "curve=stepAfter"])
        #expect(entries("") == [])
        #expect(entries("   ") == [])
        #expect(entries("animate:") == ["animate=null?"])
        // js-yaml's JSON schema reads `yes` as a string, which JavaScript counts as true.
        #expect(entries("animate: yes, animation: 0, curve: false") == ["animate=yes", "animation=0?", "curve=false?"])
        #expect(entries("animation: 123456789012345") == ["animation=123456789012345"])
    }

    @Test func whatTheShapeDataReaderReadsToo() {
        // Quoted keys, escapes, single quotes doubled, comments, and block scalars.
        #expect(entries("\"animate\": true, animation: \"x\\\\y\", curve: 'it''s'") == ["animate=true", "animation=x\\y", "curve=it's"])
        #expect(entries("\n  animation: x # a comment\n") == ["animation=x"])
        #expect(entries("\n  animation: |\n    two\n    lines\n") == ["animation=two\nlines\n"])
        // Other keys are read and ignored, whatever their value.
        #expect(entries("a: 01, b: -1, c: 0x1f") == [])
    }

    @Test func numbersAsJavaScriptWritesThem() {
        #expect(entries("animation: 1.50, curve: -2.5") == ["animation=1.5", "curve=-2.5"])
        #expect(entries("animation: 0.000001") == ["animation=0.000001"])
        #expect(entries("animation: 0.0000001") == ["animation=1e-7"])
        #expect(entries("animation: 100000000000000000000") == ["animation=100000000000000000000"])
        #expect(entries("animation: 1000000000000000000000") == ["animation=1e+21"])
        #expect(entries("animation: 1250000000000000000000.0") == ["animation=1.25e+21"])
        #expect(entries("animate: 2.5, animation: 0.0") == ["animate=", "animation=0?"])
        #expect(EdgeData.jsNumber(Array("1.0".utf16)) == "1")
        #expect(EdgeData.jsNumber(Array("0.5".utf16)) == "0.5")
        #expect(EdgeData.jsNumber(Array("123.456".utf16)) == "123.456")
        #expect(EdgeData.jsNumber(Array("1234567890123456".utf16)) == nil)
    }

    @Test func outsideWhatIsRead() {
        // More digits than JavaScript writes back as they are; numbers in other forms; collections.
        for raw in ["animation: 1234567890123456", "animation: 99999999999999999999", "animate: 0x0", "curve: .inf", "curve: [a]", "animation: {a: 1}", "animate: &a x"] {
            #expect(code(raw) == .unsupportedSyntax, "should be unsupported: \(raw)")
        }
    }

    @Test func whatJsYamlRejects() {
        #expect(code("animate: 1, b: 2, animate: 3") == .invalidShapeData)
        #expect(code("a: 1, b: 2, a: 3") == .invalidShapeData)
        #expect(code("\n b: 1\n b: 2\n") == .invalidShapeData)
        #expect(code("a: 1, b: 2") == nil)
    }
}
