import Testing
@testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../EdgeDataTest.kt.
struct EdgeDataTests {
    private func parse(_ raw: String) -> EdgeData.Parsed { EdgeData.parse(Array(raw.utf16)) }

    private func entries(_ raw: String) -> [String] {
        let p = parse(raw)
        #expect(!p.unsupported, "unsupported: \(raw)")
        return p.keys.indices.map { p.keys[$0] + "=" + p.values[$0].text + (p.values[$0].truthy ? "" : "?") }
    }

    @Test func oneLineAndManyLines() {
        #expect(
            entries(" animate: true, curve: 'linear', label: two words, n: 0, z: 1 ")
                == ["animate=true", "curve=linear", "label=two words", "n=0?", "z=1"]
        )
        #expect(entries("a: Null, b: FALSE, c: \"x, y\", d: ''") == ["a=null?", "b=false?", "c=x, y", "d=?"])
        #expect(entries("\n  animate: true\n\n  curve: stepAfter\n") == ["animate=true", "curve=stepAfter"])
        #expect(entries("") == [])
        #expect(entries("   ") == [])
        #expect(entries("\n \n") == [])
        #expect(entries("a:") == ["a=null?"])
        // js-yaml's JSON schema reads `yes` as a string, which JavaScript counts as true.
        #expect(entries("animate: yes, animation: 0, b: false") == ["animate=yes", "animation=0?", "b=false?"])
        #expect(entries("n: 123456789012345") == ["n=123456789012345"])
    }

    @Test func outsideWhatIsRead() {
        // More digits than JavaScript writes back as they are.
        #expect(parse("n: 1234567890123456").unsupported)
        #expect(parse("animation: 99999999999999999999").unsupported)
        for raw in [
            "curve: [a]", "a:b", "a: b:c", " a: 1\n   b: 2", "\ta: 1\n", "a: \"x\\y\"", "a: 01", "a: -1", "a: 1.5", "a: 1,", ",", "a: 'x",
            "\"a\": 1", "a: #b", "a: x # c",
        ] {
            #expect(parse(raw).unsupported, "should be unsupported: \(raw)")
        }
    }

    @Test func aKeyGivenTwice() {
        #expect(parse("a: 1, b: 2, a: 3").duplicate == "a")
        #expect(parse("\n b: 1\n b: 2\n").duplicate == "b")
        #expect(parse("a: 1, b: 2").duplicate == nil)
    }
}
