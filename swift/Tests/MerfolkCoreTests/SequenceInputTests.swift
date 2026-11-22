import Foundation
import Testing
@_spi(Preview) @testable import MerfolkCore

// Same cases, in the same order, as kotlin/merfolk-core/src/test/.../SequenceInputTest.kt.
// Hostile sequence diagram input: one statement with many keys.
struct SequenceInputTests {
    private struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    private func parseBoth(_ source: String) -> (ParseResult, ParseResult) {
        let m = Merfolk()
        return (m.parse(source, mode: .strict), m.parse(source, mode: .lenient))
    }

    private func sequence(_ r: ParseResult) -> SequenceModel? {
        if case .sequence(let m) = r.model { return m }
        return nil
    }

    @Test func oneStatementWithManyKeysIsLinear() throws {
        let m = Merfolk()
        // Warm up, so the timing is the parse's and not the first run's.
        _ = m.parse("sequenceDiagram\nproperties A: \"xy\"\nproperties A: [1, 2]\n")
        let long = "sequenceDiagram\nproperties A: \"" + String(repeating: "x", count: 49000) + "\"\n"
        let wide = "sequenceDiagram\nproperties A: [" + String(repeating: "1,", count: 24900) + "1]\n"
        for source in [long, wide] {
            let start = DispatchTime.now().uptimeNanoseconds
            let (strict, lenient) = parseBoth(source)
            guard let lm = sequence(lenient) else { throw Failure(description: "no model") }
            #expect(sequence(strict) == lm)
            #expect(m.scene(.sequence(lm), TestTextMeasurer()).scene != nil)
            let ms = (DispatchTime.now().uptimeNanoseconds - start) / 1_000_000
            // Debug builds are slower than Kotlin's JIT; quadratic work took over a minute here.
            #expect(ms < 10000, "took \(ms) ms")
            #expect(lm.participants[0].properties.count > 24000)
        }
        // Keys out of order still land in JavaScript's order.
        var o = JsObject()
        for k in ["b", "2", "a", "0", "1", "b", "4294967295", "10"] { o.set(Array(k.utf16), .str(Array(k.utf16))) }
        #expect((0..<o.count).map { utf16String(o.key($0)) } == ["0", "1", "2", "10", "b", "a", "4294967295"])
        #expect(o.get(Array("10".utf16)) == .str(Array("10".utf16)))
        #expect(o.get(Array("3".utf16)) == nil)
    }
}
